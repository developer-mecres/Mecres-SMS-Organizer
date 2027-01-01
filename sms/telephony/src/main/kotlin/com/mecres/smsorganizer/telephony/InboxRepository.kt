package com.mecres.smsorganizer.telephony

import com.mecres.core.common.reporting
import android.content.ContentValues
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.SystemClock
import android.provider.Telephony.Sms
import android.util.Log
import com.mecres.smsorganizer.parse.MachineText
import com.mecres.smsorganizer.parse.NormalizedSender
import com.mecres.smsorganizer.parse.SenderNormalizer
import com.mecres.smsorganizer.parse.community.CategoryCorrections
import com.mecres.smsorganizer.parse.community.CommunityFormats
import com.mecres.smsorganizer.parse.community.CommunityState
import com.mecres.smsorganizer.parse.community.CorrectionTarget
import com.mecres.smsorganizer.model.Attachment
import com.mecres.smsorganizer.model.DownloadState
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.CategoryOrigin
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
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

/** A message the user is moving to another category, with what the change and its report need. */
class CategoryTarget(
    val correction: CorrectionTarget, val sender: NormalizedSender, val isContact: Boolean, val current: Category,
    val title: String, val messageId: Long,
    val origin: CategoryOrigin = CategoryOrigin.NONE,
)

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
        if (quickFirst && DefaultSmsRole.canRead(context)) {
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

    private fun smsRows(where: String, args: Array<String>?, limit: Int = Int.MAX_VALUE, withBody: Boolean = true): List<Row> {
        val newestFirst = "${Sms.DATE} DESC"
        // Without LIMIT the provider walks every message to count them, however few are read here.
        val cursor = if (limit == Int.MAX_VALUE) smsCursor(where, args, newestFirst, withBody) else {
            // A phone maker's provider may refuse LIMIT.
            reporting("InboxRepository.12") { smsCursor(where, args, "$newestFirst LIMIT $limit", withBody) }.getOrElse { smsCursor(where, args, newestFirst, withBody) }
        }
        return cursor?.use { c ->
            buildList {
                while (size < limit && c.moveToNext()) {
                    val incoming = c.getInt(4) == Sms.MESSAGE_TYPE_INBOX
                    add(Row(c.getLong(0), c.getLong(1), c.getString(2).orEmpty(), if (withBody) c.getString(7).orEmpty() else "", c.getLong(3), incoming, incoming && c.getInt(5) == 0, sendState(c.getInt(4), c.getInt(6))))
                }
            }
        }.orEmpty()
    }

    private fun smsCursor(where: String, args: Array<String>?, order: String, withBody: Boolean): Cursor? {
        val columns = listOf(Sms._ID, Sms.THREAD_ID, Sms.ADDRESS, Sms.DATE, Sms.TYPE, Sms.READ, Sms.STATUS) + if (withBody) listOf(Sms.BODY) else emptyList()
        return context.contentResolver.query(Sms.CONTENT_URI, columns.toTypedArray(), where, args, order)
    }

    private fun smsBodies(ids: List<Long>): Map<Long, String> {
        val bodies = HashMap<Long, String>()
        for (chunk in ids.chunked(500)) {
            context.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.BODY), "${Sms._ID} IN (${chunk.joinToString(",")})", null, null)
                ?.use { c -> while (c.moveToNext()) bodies[c.getLong(0)] = c.getString(1).orEmpty() }
        }
        return bodies
    }

    /** MMS rows without sender address. */
    private fun mmsRows(and: String, args: Array<String>?): List<Row> = withParts(mmsHeaders(and, args))

    /** MMS rows without text or attachments. A phone without an MMS table still shows its texts. */
    private fun mmsHeaders(and: String, args: Array<String>?, limit: Int = Int.MAX_VALUE): List<Row> = reporting("InboxRepository.4") {
        val where = "msg_box <> ${Mms.DRAFT} AND m_type IN (${Mms.SEND_REQ}, ${Mms.NOTIFICATION}, ${Mms.RETRIEVE_CONF})$and"
        context.contentResolver.query(Mms.URI, arrayOf("_id", "thread_id", "date", "msg_box", "read", "m_type", "st"), where, args, "date DESC")?.use { c ->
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
    }.getOrDefault(emptyList())

    private fun withParts(rows: List<Row>): List<Row> = reporting("InboxRepository.13") {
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
    }.getOrDefault(rows)

    /** The other people in each conversation. */
    private fun recipients(): Map<Long, List<String>> = reporting("InboxRepository.5") {
        val addresses = HashMap<String, String>()
        context.contentResolver.query(Uri.parse("content://mms-sms/canonical-addresses"), null, null, null, null)?.use { c ->
            while (c.moveToNext()) addresses["${c.getLong(c.getColumnIndexOrThrow("_id"))}"] = c.getString(c.getColumnIndexOrThrow("address")).orEmpty()
        }
        val result = HashMap<Long, List<String>>()
        context.contentResolver.query(Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("_id", "recipient_ids"), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val members = c.getString(1).orEmpty().split(' ').mapNotNull { addresses[it] }
                if (members.isNotEmpty()) result[c.getLong(0)] = members
            }
        }
        result
    }.getOrDefault(emptyMap())

    private fun mmsSender(id: Long): String =
        reporting("InboxRepository.6") { MmsStore(context).addresses(-id).firstOrNull { it.second == Mms.FROM || it.second == Mms.TO }?.first }.getOrNull().orEmpty()

    /**
     * One conversation: its [newest] message is shown, and its newest [incoming] one decides the category. When that
     * one is a picture or voice message without text, the newest received SMS ([earlierText]) decides instead.
     */
    private class ThreadRows(val id: Long, val messages: List<Row>, val newest: Row, val incoming: Row?) {
        val earlierText: Row? = if (incoming != null && incoming.id < 0) messages.firstOrNull { it.incoming && it.id > 0 } else null
    }

    /**
     * The different sources are read side by side. In a full reading only two messages of each conversation need their
     * text and picture parts, so the rest are read without them.
     */
    private suspend fun loadInbox(limit: Int): Inbox = coroutineScope {
        val started = SystemClock.elapsedRealtime()
        val quick = limit != Int.MAX_VALUE
        val reading = async { smsRows("${Sms.TYPE} <> ${Sms.MESSAGE_TYPE_DRAFT}", null, limit, withBody = quick) }
        val readingPictures = async { mmsHeaders("", null, limit) }
        val readingRecipients = async { recipients() }
        val readingBlocked = async { BlockedNumbersIndex(Blocking(context).list()) }
        launch { contacts.preload() }
        launch { sorter.prepare() }
        val texts = reading.await()
        val pictures = readingPictures.await()
        val rows = (texts + pictures).sortedByDescending { it.date }.take(limit)
        val complete = !quick || texts.size + pictures.size < limit
        val threads = rows.groupBy { it.threadId }.map { (id, messages) -> ThreadRows(id, messages, messages.first(), messages.firstOrNull { it.incoming && it.download == null }) }
        val needed = threads.flatMap { listOfNotNull(it.newest, it.incoming, it.earlierText) }.distinct()
        val readingBodies = async { if (quick) emptyMap<Long, String>() else smsBodies(needed.filter { it.id > 0 }.map { it.id }) }
        val pictureParts = withParts(needed.filter { it.id < 0 }).associateBy { it.id }
        val bodies = readingBodies.await()
        // Null when the message was deleted meanwhile; that change starts another reading.
        fun textOf(row: Row): String? = if (row.id < 0) pictureParts[row.id]?.body else if (quick) row.body else bodies[row.id]
        val recipients = readingRecipients.await()
        val blocked = readingBlocked.await()
        val read = SystemClock.elapsedRealtime()
        val names = HashMap<String, String>()
        val stars = Stars(context).all()
        val chosen = SenderCategories(context)
        val corrected = MessageCategories.store(context)
        val community = CommunityState.formats
        val home = homeCountry(context)
        var finished = false
        val items = try {
            threads.map { thread ->
                ensureActive()
                val newest = thread.newest
                val members = recipients[thread.id]?.takeIf { it.size > 1 }
                // An SMS row knows its address; for an MMS-only conversation it comes from the conversation.
                val address = members?.joinToString(", ") ?: thread.messages.firstOrNull { it.address.isNotEmpty() }?.address
                    ?: recipients[thread.id]?.singleOrNull()?.ifEmpty { null } ?: mmsSender(newest.id)
                val name = if (members != null) {
                    members.joinToString(", ") { contacts.nameFor(it) ?: it }.also { names[address] = it }
                } else {
                    contacts.nameFor(address)?.also { names[address] = it }
                }
                // Category, scam and OTP come from the newest incoming message; a thread we only wrote to is personal,
                // unless an app wrote it (device checks sent to a bank).
                val deciding = thread.earlierText?.takeIf { textOf(thread.incoming!!).isNullOrBlank() } ?: thread.incoming
                val decidingText = deciding?.let { textOf(it) }
                val sorted = deciding?.let { row -> decidingText?.let { sorter.sort(row.id, address, it, name != null) } }
                val unanswered = if (name == null && MachineText.matches(textOf(newest).orEmpty())) Category.SERVICES else Category.PERSONAL
                val category = decide(corrected, community, address, decidingText, name != null, sorted, chosen.of(address), unanswered, home)
                val attachments = pictureParts[newest.id]?.attachments.orEmpty()
                MessageSummary(
                    MessageId(if (newest.id < 0) MessageKind.MMS else MessageKind.SMS, abs(newest.id)), thread.id, address, category.category,
                    isStarred = thread.messages.any { it.id in stars }, participantCount = members?.size ?: 1, isScam = sorted?.isScam == true, senderBlocked = members == null && address in blocked, isOtp = category.isOtp, categoryOrigin = category.origin,
                    dateMillis = newest.date, snippet = textOf(newest).orEmpty().ifEmpty { if (attachments.any { it.isAudio }) VOICE else if (attachments.any { it.isVideo }) "\uD83C\uDFA5" else if (attachments.isNotEmpty() || newest.download != null) PICTURE else "" }.take(SNIPPET),
                    unread = thread.messages.any { it.unread },
                )
            }.also { finished = true }
        } finally {
            // Also when stopped half way, so the next reading continues from there.
            sorter.save(complete = finished && !quick)
        }
        // Counts and times only, for measuring on a phone: adb logcat -s InboxLoad
        Log.i("InboxLoad", "${if (quick) "first" else "full"}: ${rows.size} messages, ${items.size} conversations, read ${read - started} ms, sorted ${SystemClock.elapsedRealtime() - read} ms")
        Inbox(latestPerThread(items), names, complete)
    }

    /** The category a conversation is shown under, and whether it counts as a code. */
    private class Decided(val category: Category, val isOtp: Boolean, val origin: CategoryOrigin = CategoryOrigin.NONE)

    /**
     * Who decides, most specific first: the user's choice for this message or its format, their choice for the
     * sender, the community's agreement on the format (never over a detected code), then the rules.
     */
    private fun decide(
        corrected: CategoryCorrections, community: CommunityFormats, address: String, text: String?, isContact: Boolean,
        sorted: Sorted?, senderChoice: Category?, unanswered: Category, home: String,
    ): Decided {
        if (text != null) {
            val senderKey = SenderNormalizer.normalize(address, home).addressNorm
            corrected.lookupChoice(address, senderKey, text)?.let {
                return Decided(it.category, it.category == Category.OTP, if (it.shared) CategoryOrigin.SHARED else CategoryOrigin.NONE)
            }
        }
        senderChoice?.let { return Decided(it, sorted?.isOtp == true) }
        if (text != null && sorted?.isOtp != true) {
            community.lookup(SenderNormalizer.normalize(address, home), isContact, text)?.let { return Decided(it, it == Category.OTP, CategoryOrigin.COMMUNITY) }
        }
        return Decided(sorted?.category ?: unanswered, sorted?.isOtp == true)
    }

    /**
     * What the user is re-filing: [messageId] in [threadId], or when null the message that decides the conversation's
     * category (its newest received one, or the newest received SMS when that one is a picture or voice message without
     * text). Null when there is no such text (a thread we only wrote to, photos only).
     */
    suspend fun categoryTarget(threadId: Long, messageId: Long?): CategoryTarget? = withContext(Dispatchers.IO) {
        reporting("InboxRepository.12") {
            val c = loadConversation(threadId)
            // Newest first.
            val received = c.messages.filter { it.incoming && it.download == null }
            val deciding = received.firstOrNull()?.takeIf { it.body.isNotBlank() } ?: received.firstOrNull { it.id > 0 && it.body.isNotBlank() }
            val m = (if (messageId != null) c.messages.firstOrNull { it.id == messageId } else deciding)
                ?.takeIf { it.incoming && it.body.isNotBlank() } ?: return@reporting null
            val home = homeCountry(context)
            val isContact = contacts.nameFor(c.address) != null
            val sender = SenderNormalizer.normalize(c.address, home)
            val sorted = sorter.sort(m.id, c.address, m.body, isContact)
            val unanswered = if (!isContact && MachineText.matches(m.body)) Category.SERVICES else Category.PERSONAL
            val current = decide(MessageCategories.store(context), CommunityState.formats, c.address, m.body, isContact, sorted, SenderCategories(context).of(c.address), unanswered, home)
            CategoryTarget(CorrectionTarget.of(c.address, sender.addressNorm, m.body), sender, isContact, current.category, c.title, m.id, current.origin)
        }.getOrNull()
    }

    /** Texts and picture-message texts containing [query], or from an address or contact containing it. Newest first. */
    suspend fun search(query: String): List<SearchHit> = withContext(Dispatchers.IO) {
        val text = query.trim()
        if (text.length < 2 || !DefaultSmsRole.canRead(context)) return@withContext emptyList()
        reporting("InboxRepository.7") {
            val like = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            val contactNumbers = contacts.suggest(text).map { it.number }
            val sms = smsRows("${Sms.TYPE} <> ${Sms.MESSAGE_TYPE_DRAFT} AND (${Sms.BODY} LIKE ? ESCAPE '\\' OR ${Sms.ADDRESS} LIKE ? ESCAPE '\\')", arrayOf(like, like)).take(LIMIT)
            val fromContacts = contactNumbers.take(3).flatMap { number -> smsRows("${Sms.ADDRESS} = ?", arrayOf(number)).take(20) }
            val partIds = context.contentResolver.query(Mms.PARTS, arrayOf("mid"), "ct = 'text/plain' AND text LIKE ? ESCAPE '\\'", arrayOf(like), null)
                ?.use { c -> buildList { while (c.moveToNext() && size < LIMIT) add(c.getLong(0)) } }.orEmpty()
            val mms = if (partIds.isEmpty()) emptyList() else mmsRows(" AND _id IN (${partIds.joinToString(",")})", null)
            val recipients = recipients()
            (sms + fromContacts + mms).distinctBy { it.id }.sortedByDescending { it.date }.take(LIMIT).map { row ->
                val members = recipients[row.threadId]?.takeIf { it.size > 1 } ?: listOf(row.address.ifEmpty { mmsSender(row.id) })
                SearchHit(row.id, row.threadId, members.joinToString(", ") { contacts.nameFor(it) ?: it }, row.body.take(SNIPPET), row.date)
            }
        }.getOrDefault(emptyList())
    }

    /**
     * A group text sent to each person is one row each; it is shown once, with the worst state among them, so a
     * failed one can still be retried.
     */
    private fun oneBubblePerGroupText(messages: List<ConversationMessage>): List<ConversationMessage> {
        val shown = ArrayList<ConversationMessage>(messages.size)
        for (m in messages) {
            val last = shown.lastOrNull()
            val copy = last != null && !m.incoming && !last.incoming && m.id > 0 && last.id > 0 && m.body == last.body && abs(last.dateMillis - m.dateMillis) < 3_000
            if (!copy) shown.add(m) else if (worse(m.sendState) > worse(last!!.sendState)) shown[shown.lastIndex] = m
        }
        return shown
    }

    private fun worse(state: SendState?) = when (state) {
        SendState.FAILED -> 3
        SendState.SENDING -> 2
        SendState.SENT -> 1
        else -> 0
    }

    private fun loadConversation(threadId: Long): Conversation {
        val inThread = arrayOf("$threadId")
        val rows = (smsRows("${Sms.THREAD_ID} = ? AND ${Sms.TYPE} <> ${Sms.MESSAGE_TYPE_DRAFT}", inThread) + mmsRows(" AND thread_id = ?", inThread))
            .sortedByDescending { it.date }
        val members = recipients()[threadId]?.takeIf { it.size > 1 }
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
        return Conversation(threadId, address, name ?: address, if (members != null) oneBubblePerGroupText(messages) else messages)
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
        // Registering an observer without read access can throw, so without read access there is nothing to watch.
        if (!DefaultSmsRole.canRead(context)) return flow { emit(empty) }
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
        /** Enough to fill the first screen or two; the rest follows. */
        const val FIRST_ROWS = 100
        /** Snippet of a message that is only a picture or file. */
        const val VOICE = "\uD83C\uDFA4"
        const val PICTURE = "\uD83D\uDCF7"
    }
}
