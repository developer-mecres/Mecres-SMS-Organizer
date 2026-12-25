package com.mecres.smsorganizer.telephony

import com.mecres.core.common.reporting
import android.content.ContentValues
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.provider.Telephony.Sms
import com.mecres.smsorganizer.model.Attachment
import com.mecres.smsorganizer.model.DownloadState
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.SendState
import com.mecres.smsorganizer.model.ConversationMessage
import com.mecres.smsorganizer.model.MessageId
import com.mecres.smsorganizer.model.MessageKind
import com.mecres.smsorganizer.model.MessageSummary
import com.mecres.smsorganizer.model.SearchHit
import com.mecres.smsorganizer.model.latestPerThread
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** [complete] is false while only the newest conversations have been read. */
data class Inbox(val items: List<MessageSummary> = emptyList(), val senderNames: Map<String, String> = emptyMap(), val complete: Boolean = false)

/** Reads the Telephony provider (the source of truth). Nothing is read without the default-SMS role. */
@Singleton
class InboxRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sorter: MessageSorter,
    private val contacts: ContactNames,
) {
    /**
     * The conversations, kept up to date. With [quickFirst], the newest ones come at once, built from the last
     * [FIRST_ROWS] messages, and the rest follow when the whole inbox has been read.
     */
    fun inbox(quickFirst: Boolean = true): Flow<Inbox> = flow {
        if (quickFirst && DefaultSmsRole.isHeld(context)) {
            reporting("InboxRepository.10") { loadInbox(FIRST_ROWS) }.getOrNull()?.let { emit(it) }
        }
        emitAll(onChanges(Inbox()) { loadInbox(Int.MAX_VALUE) })
    }.flowOn(Dispatchers.IO)

    fun conversation(threadId: Long): Flow<Conversation?> = onChanges<Conversation?>(null) { loadConversation(threadId) }

    /**
     * Marks the thread read up to the newest message the user has seen: [upToId] is an SMS row id, or minus an MMS
     * row id. A newer message stays unread.
     */
    suspend fun markRead(threadId: Long, upToId: Long): Int = withContext(Dispatchers.IO) {
        if (!DefaultSmsRole.isHeld(context)) return@withContext 0
        val values = ContentValues().apply { put(Sms.READ, 1); put(Sms.SEEN, 1) }
        val uri = if (upToId < 0) Mms.URI else Sms.CONTENT_URI
        reporting("InboxRepository.1") {
            context.contentResolver.update(uri, values, "${Sms.THREAD_ID} = ? AND ${Sms.READ} = 0 AND ${Sms._ID} <= ?", arrayOf("$threadId", "${abs(upToId)}"))
        }.getOrDefault(0)
    }

    /** [providerId] is negative for MMS. */
    fun threadIdOf(providerId: Long): Long? = reporting("InboxRepository.2") {
        val uri = if (providerId < 0) Mms.URI else Sms.CONTENT_URI
        context.contentResolver.query(uri, arrayOf(Sms.THREAD_ID), "${Sms._ID} = ?", arrayOf("${abs(providerId)}"), null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else null }
    }.getOrNull()

    fun isAwaitingDownload(providerId: Long): Boolean =
        providerId < 0 && reporting("InboxRepository.3") { MmsStore(context).row(-providerId)?.type == Mms.NOTIFICATION }.getOrDefault(false)

    private class Row(
        val id: Long, val threadId: Long, val address: String, val body: String, val date: Long, val incoming: Boolean, val unread: Boolean,
        val sendState: SendState?, val attachments: List<Attachment> = emptyList(), val download: DownloadState? = null,
    )

    private fun smsRows(where: String, args: Array<String>?, limit: Int = Int.MAX_VALUE): List<Row> = context.contentResolver.query(
        Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.THREAD_ID, Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.TYPE, Sms.READ, Sms.STATUS), where, args, "${Sms.DATE} DESC",
    )?.use { c ->
        buildList {
            while (size < limit && c.moveToNext()) {
                val incoming = c.getInt(5) == Sms.MESSAGE_TYPE_INBOX
                add(Row(c.getLong(0), c.getLong(1), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4), incoming, incoming && c.getInt(6) == 0, sendState(c.getInt(5), c.getInt(7))))
            }
        }
    }.orEmpty()

    /** MMS rows without sender address. A phone without an MMS table still shows its texts. */
    private fun mmsRows(and: String, args: Array<String>?, limit: Int = Int.MAX_VALUE): List<Row> = reporting("InboxRepository.4") {
        val where = "msg_box <> ${Mms.DRAFT} AND m_type IN (${Mms.SEND_REQ}, ${Mms.NOTIFICATION}, ${Mms.RETRIEVE_CONF})$and"
        val rows = context.contentResolver.query(Mms.URI, arrayOf("_id", "thread_id", "date", "msg_box", "read", "m_type", "st"), where, args, "date DESC")?.use { c ->
            buildList {
                while (size < limit && c.moveToNext()) {
                    val download = if (c.getInt(5) != Mms.NOTIFICATION) null else when (c.getInt(6)) {
                        Mms.AUTO_DOWNLOAD -> continue // hidden until it succeeds or fails: its conversation is not known yet
                        Mms.USER_DOWNLOAD -> DownloadState.DOWNLOADING
                        Mms.DOWNLOAD_FAILED -> DownloadState.FAILED
                        Mms.DOWNLOAD_EXPIRED -> DownloadState.EXPIRED
                        else -> DownloadState.WAITING
                    }
                    val incoming = c.getInt(3) == Mms.INBOX
                    val state = when (c.getInt(3)) { Mms.OUTBOX -> SendState.SENDING; Mms.SENT -> SendState.SENT; Mms.FAILED -> SendState.FAILED; else -> null }
                    add(Row(-c.getLong(0), c.getLong(1), "", "", c.getLong(2) * 1000, incoming, incoming && c.getInt(4) == 0, state, download = download))
                }
            }
        }.orEmpty()
        val texts = HashMap<Long, StringBuilder>()
        val files = HashMap<Long, MutableList<Attachment>>()
        for (chunk in rows.map { -it.id }.chunked(500)) {
            context.contentResolver.query(Mms.PARTS, arrayOf("_id", "mid", "ct", "text", "name"), "mid IN (${chunk.joinToString(",")})", null, "seq")?.use { c ->
                while (c.moveToNext()) {
                    val id = -c.getLong(1)
                    when (val mime = c.getString(2).orEmpty()) {
                        "application/smil" -> Unit
                        "text/plain" -> texts.getOrPut(id) { StringBuilder() }.apply { if (isNotEmpty()) append('\n'); append(c.getString(3).orEmpty()) }
                        else -> files.getOrPut(id) { mutableListOf() } += Attachment(c.getLong(0), mime, c.getString(4) ?: "attachment")
                    }
                }
            }
        }
        rows.map { Row(it.id, it.threadId, "", texts[it.id]?.toString().orEmpty(), it.date, it.incoming, it.unread, it.sendState, files[it.id].orEmpty(), it.download) }
    }.getOrDefault(emptyList())

    /** Who is in each conversation that has more than one other person. */
    private fun groups(): Map<Long, List<String>> = reporting("InboxRepository.5") {
        val addresses = HashMap<String, String>()
        context.contentResolver.query(Uri.parse("content://mms-sms/canonical-addresses"), null, null, null, null)?.use { c ->
            while (c.moveToNext()) addresses["${c.getLong(c.getColumnIndexOrThrow("_id"))}"] = c.getString(c.getColumnIndexOrThrow("address")).orEmpty()
        }
        val result = HashMap<Long, List<String>>()
        context.contentResolver.query(Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("_id", "recipient_ids"), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val members = c.getString(1).orEmpty().split(' ').mapNotNull { addresses[it] }
                if (members.size > 1) result[c.getLong(0)] = members
            }
        }
        result
    }.getOrDefault(emptyMap())

    private fun mmsSender(id: Long): String =
        reporting("InboxRepository.6") { MmsStore(context).addresses(-id).firstOrNull { it.second == Mms.FROM || it.second == Mms.TO }?.first }.getOrNull().orEmpty()

    private suspend fun loadInbox(limit: Int): Inbox {
        val texts = smsRows("${Sms.TYPE} <> ${Sms.MESSAGE_TYPE_DRAFT}", null, limit)
        val pictures = mmsRows("", null, limit)
        val rows = (texts + pictures).sortedByDescending { it.date }.take(limit)
        val complete = texts.size + pictures.size < limit || limit == Int.MAX_VALUE
        val groups = groups()
        val names = HashMap<String, String>()
        val stars = Stars(context).all()
        val blocked = Blocking(context).list()
        val chosen = SenderCategories(context)
        val items = rows.groupBy { it.threadId }.map { (threadId, messages) ->
            val newest = messages.first()
            val members = groups[threadId]
            // An SMS row knows its address; for an MMS-only conversation it is looked up.
            val address = members?.joinToString(", ") ?: messages.firstOrNull { it.address.isNotEmpty() }?.address ?: mmsSender(newest.id)
            val name = if (members != null) {
                members.joinToString(", ") { contacts.nameFor(it) ?: it }.also { names[address] = it }
            } else {
                contacts.nameFor(address)?.also { names[address] = it }
            }
            // Category, scam and OTP come from the newest incoming message; a thread we only wrote to is personal.
            val incoming = messages.firstOrNull { it.incoming && it.download == null }
            val sorted = incoming?.let { sorter.sort(it.id, address, it.body, name != null) }
            MessageSummary(
                MessageId(if (newest.id < 0) MessageKind.MMS else MessageKind.SMS, abs(newest.id)), threadId, address, chosen.of(address) ?: sorted?.category ?: Category.PERSONAL,
                isStarred = messages.any { it.id in stars }, participantCount = members?.size ?: 1, isScam = sorted?.isScam == true, senderBlocked = members == null && blocked.any { MmsStore.sameNumber(it, address) }, isOtp = sorted?.otpCode != null,
                dateMillis = newest.date, snippet = newest.body.ifEmpty { if (newest.attachments.any { it.isAudio }) VOICE else if (newest.attachments.isNotEmpty() || newest.download != null) PICTURE else "" }.take(SNIPPET),
                unread = messages.any { it.unread },
            )
        }
        return Inbox(latestPerThread(items), names, complete)
    }

    /** Texts and picture-message texts containing [query], or from an address or contact containing it. Newest first. */
    suspend fun search(query: String): List<SearchHit> = withContext(Dispatchers.IO) {
        val text = query.trim()
        if (text.length < 2 || !DefaultSmsRole.isHeld(context)) return@withContext emptyList()
        reporting("InboxRepository.7") {
            val like = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            val contactNumbers = contacts.suggest(text).map { it.number }
            val sms = smsRows("${Sms.TYPE} <> ${Sms.MESSAGE_TYPE_DRAFT} AND (${Sms.BODY} LIKE ? ESCAPE '\\' OR ${Sms.ADDRESS} LIKE ? ESCAPE '\\')", arrayOf(like, like)).take(LIMIT)
            val fromContacts = contactNumbers.take(3).flatMap { number -> smsRows("${Sms.ADDRESS} = ?", arrayOf(number)).take(20) }
            val partIds = context.contentResolver.query(Mms.PARTS, arrayOf("mid"), "ct = 'text/plain' AND text LIKE ? ESCAPE '\\'", arrayOf(like), null)
                ?.use { c -> buildList { while (c.moveToNext() && size < LIMIT) add(c.getLong(0)) } }.orEmpty()
            val mms = if (partIds.isEmpty()) emptyList() else mmsRows(" AND _id IN (${partIds.joinToString(",")})", null)
            val groups = groups()
            (sms + fromContacts + mms).distinctBy { it.id }.sortedByDescending { it.date }.take(LIMIT).map { row ->
                val members = groups[row.threadId] ?: listOf(row.address.ifEmpty { mmsSender(row.id) })
                SearchHit(row.id, row.threadId, members.joinToString(", ") { contacts.nameFor(it) ?: it }, row.body.take(SNIPPET), row.date)
            }
        }.getOrDefault(emptyList())
    }

    private fun loadConversation(threadId: Long): Conversation {
        val inThread = arrayOf("$threadId")
        val rows = (smsRows("${Sms.THREAD_ID} = ? AND ${Sms.TYPE} <> ${Sms.MESSAGE_TYPE_DRAFT}", inThread) + mmsRows(" AND thread_id = ?", inThread))
            .sortedByDescending { it.date }
        val members = groups()[threadId]
        val address = members?.joinToString(", ") ?: rows.firstOrNull { it.address.isNotEmpty() }?.address ?: rows.firstOrNull()?.let { mmsSender(it.id) }.orEmpty()
        val name = if (members != null) members.joinToString(", ") { contacts.nameFor(it) ?: it } else contacts.nameFor(address)
        val known = members != null || name != null || rows.any { !it.incoming }
        val stars = Stars(context).all()
        val reactions = Reactions(context).all()
        val messages = rows.map { row ->
            val sender = if (members != null && row.incoming) (if (row.id < 0) mmsSender(row.id) else row.address) else null
            ConversationMessage(
                row.id, row.body, row.date, row.incoming, row.unread, row.incoming && sorter.isScam(sender ?: address, row.body, name != null), row.sendState,
                sender?.let { contacts.nameFor(it) ?: it }, if (row.sendState == SendState.SENDING) sized(row.attachments) else row.attachments, row.download, hidePhotos = row.incoming && !known, starred = row.id in stars, reaction = reactions[row.id],
            )
        }
        return Conversation(threadId, address, name ?: address, messages)
    }

    private fun sized(attachments: List<Attachment>) = attachments.map { a ->
        val bytes = reporting("InboxRepository.11") {
            context.contentResolver.openAssetFileDescriptor(ContentUris.withAppendedId(Mms.PARTS, a.partId), "r")?.use { it.length }
        }.getOrNull()
        a.copy(sizeBytes = bytes?.coerceAtLeast(0) ?: 0)
    }

    private fun sendState(type: Int, status: Int): SendState? = when (type) {
        Sms.MESSAGE_TYPE_OUTBOX, Sms.MESSAGE_TYPE_QUEUED -> SendState.SENDING
        Sms.MESSAGE_TYPE_FAILED -> SendState.FAILED
        Sms.MESSAGE_TYPE_SENT -> if (status == Sms.STATUS_COMPLETE) SendState.DELIVERED else SendState.SENT
        else -> null
    }

    private fun <T> onChanges(empty: T, load: suspend () -> T): Flow<T> {
        // Registering an observer without read access can throw, so without the role there is nothing to watch.
        if (!DefaultSmsRole.isHeld(context)) return flow { emit(empty) }
        return combine(changes(), marksChanged) { _, _ -> }.conflate().map { reporting("InboxRepository.8") { load() }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else empty } }
            .flowOn(Dispatchers.IO)
    }

    private fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        context.contentResolver.registerContentObserver(Sms.CONTENT_URI, true, observer)
        // The MMS provider reports its changes here.
        reporting("InboxRepository.9") { context.contentResolver.registerContentObserver(Uri.parse("content://mms-sms/"), true, observer) }
        trySend(Unit)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }.conflate()

    companion object {
        private const val SNIPPET = 160
        private const val LIMIT = 100
        /** Enough for the first few screens. */
        const val FIRST_ROWS = 300
        /** Snippet of a message that is only a picture or file. */
        const val VOICE = "\uD83C\uDFA4"
        const val PICTURE = "\uD83D\uDCF7"
    }
}
