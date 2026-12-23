package com.mecres.smsorganizer.telephony

import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.provider.Telephony.Sms
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.SendState
import com.mecres.smsorganizer.model.ConversationMessage
import com.mecres.smsorganizer.model.MessageId
import com.mecres.smsorganizer.model.MessageKind
import com.mecres.smsorganizer.model.MessageSummary
import com.mecres.smsorganizer.model.latestPerThread
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class Inbox(val items: List<MessageSummary> = emptyList(), val senderNames: Map<String, String> = emptyMap())

/** Reads the Telephony provider (the source of truth). Nothing is read without the default-SMS role. */
@Singleton
class InboxRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sorter: MessageSorter,
    private val contacts: ContactNames,
) {
    fun inbox(): Flow<Inbox> = onChanges(Inbox()) { loadInbox() }

    fun conversation(threadId: Long): Flow<Conversation?> = onChanges<Conversation?>(null) { loadConversation(threadId) }

    /** Marks the thread read up to [upToId], so a newer message the user has not seen stays unread. */
    suspend fun markRead(threadId: Long, upToId: Long): Int = withContext(Dispatchers.IO) {
        if (!DefaultSmsRole.isHeld(context)) return@withContext 0
        val values = ContentValues().apply { put(Sms.READ, 1); put(Sms.SEEN, 1) }
        runCatching {
            context.contentResolver.update(Sms.CONTENT_URI, values, "${Sms.THREAD_ID} = ? AND ${Sms.READ} = 0 AND ${Sms._ID} <= ?", arrayOf("$threadId", "$upToId"))
        }.getOrDefault(0)
    }

    fun threadIdOf(providerId: Long): Long? = runCatching {
        context.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms.THREAD_ID), "${Sms._ID} = ?", arrayOf("$providerId"), null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else null }
    }.getOrNull()

    private class Thread(val newestId: Long, val address: String, val body: String, val date: Long) {
        var incomingId: Long? = null
        var incomingBody = ""
        var unread = false
    }

    private suspend fun loadInbox(): Inbox {
        val threads = LinkedHashMap<Long, Thread>()
        query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.THREAD_ID, Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.READ, Sms.TYPE), "${Sms.TYPE} <> ${Sms.MESSAGE_TYPE_DRAFT}", null)?.use { c ->
            while (c.moveToNext()) {
                val thread = threads.getOrPut(c.getLong(1)) { Thread(c.getLong(0), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4)) }
                if (c.getInt(6) != Sms.MESSAGE_TYPE_INBOX) continue
                if (c.getInt(5) == 0) thread.unread = true
                if (thread.incomingId == null) {
                    thread.incomingId = c.getLong(0)
                    thread.incomingBody = c.getString(3).orEmpty()
                }
            }
        }
        val names = HashMap<String, String>()
        val items = threads.map { (threadId, t) ->
            val name = contacts.nameFor(t.address)?.also { names[t.address] = it }
            // Category, scam and OTP come from the newest incoming message; a thread we only wrote to is personal.
            val sorted = t.incomingId?.let { sorter.sort(it, t.address, t.incomingBody, name != null) }
            MessageSummary(
                MessageId(MessageKind.SMS, t.newestId), threadId, t.address, sorted?.category ?: Category.PERSONAL, isStarred = false,
                participantCount = 1, isScam = sorted?.isScam == true, senderBlocked = false, isOtp = sorted?.otpCode != null,
                dateMillis = t.date, snippet = t.body.take(SNIPPET), unread = t.unread,
            )
        }
        return Inbox(latestPerThread(items), names)
    }

    private fun loadConversation(threadId: Long): Conversation {
        var address = ""
        var name: String? = null
        val messages = ArrayList<ConversationMessage>()
        query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.TYPE, Sms.READ, Sms.STATUS), "${Sms.THREAD_ID} = ? AND ${Sms.TYPE} <> ${Sms.MESSAGE_TYPE_DRAFT}", arrayOf("$threadId"))?.use { c ->
            while (c.moveToNext()) {
                if (address.isEmpty()) {
                    address = c.getString(1).orEmpty()
                    name = contacts.nameFor(address)
                }
                val body = c.getString(2).orEmpty()
                val incoming = c.getInt(4) == Sms.MESSAGE_TYPE_INBOX
                messages += ConversationMessage(c.getLong(0), body, c.getLong(3), incoming, incoming && c.getInt(5) == 0, incoming && sorter.isScam(address, body, name != null), sendState(c.getInt(4), c.getInt(6)))
            }
        }
        return Conversation(threadId, address, name ?: address, messages)
    }

    private fun sendState(type: Int, status: Int): SendState? = when (type) {
        Sms.MESSAGE_TYPE_OUTBOX, Sms.MESSAGE_TYPE_QUEUED -> SendState.SENDING
        Sms.MESSAGE_TYPE_FAILED -> SendState.FAILED
        Sms.MESSAGE_TYPE_SENT -> if (status == Sms.STATUS_COMPLETE) SendState.DELIVERED else SendState.SENT
        else -> null
    }

    private fun query(uri: android.net.Uri, columns: Array<String>, where: String?, args: Array<String>?): Cursor? =
        context.contentResolver.query(uri, columns, where, args, "${Sms.DATE} DESC")

    private fun <T> onChanges(empty: T, load: suspend () -> T): Flow<T> {
        // Registering an observer without read access can throw, so without the role there is nothing to watch.
        if (!DefaultSmsRole.isHeld(context)) return flow { emit(empty) }
        return changes().map { runCatching { load() }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else empty } }
            .flowOn(Dispatchers.IO)
    }

    private fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        context.contentResolver.registerContentObserver(Sms.CONTENT_URI, true, observer)
        trySend(Unit)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }.conflate()

    private companion object { const val SNIPPET = 160 }
}
