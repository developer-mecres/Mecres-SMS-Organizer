package com.mecres.core.ui

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mecres.core.telemetry.RelayHttp
import com.mecres.core.telemetry.StoredTicket
import com.mecres.core.telemetry.SupportData
import com.mecres.core.telemetry.SupportRelay
import com.mecres.core.telemetry.TicketMessage
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * State of the support screens. One per process, so the draft and the cooldown survive moving
 * between screens, and a send still finishes when the form is closed.
 */
class SupportController(
    private val app: String,
    private val version: String,
    private val blob: BlobStore,
    private val http: RelayHttp = SupportRelay.http,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val os: String = androidOs(),
) {
    var data by mutableStateOf(SupportJson.decode(blob.read()))
        private set
    var message by mutableStateOf("")
    var email by mutableStateOf(data.email)
    var sending by mutableStateOf(false)
        private set
    var problem by mutableStateOf<SupportRelay.Problem?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    var sentNumber by mutableStateOf<Long?>(null)
        private set
    private var waitUntil by mutableStateOf(0L)

    var openId by mutableStateOf<String?>(null)
        private set
    var messages by mutableStateOf<List<TicketMessage>?>(null)
        private set
    var messagesFailed by mutableStateOf(false)
        private set

    private var request: Pair<String, String>? = null
    private var refreshing = false

    val openTicket: StoredTicket? get() = data.tickets.firstOrNull { it.id == openId }

    /** Seconds until Send is allowed again. */
    fun waitSeconds(): Long = ((waitUntil - clock() + 999) / 1000).coerceAtLeast(0)

    /** Forgets the outcome of an earlier send; the draft stays. */
    fun formOpened() {
        if (sending) return
        problem = null
        failed = false
        sentNumber = null
    }

    /** [compose] adds the app's own lines (topic, phone details) around the person's words. */
    fun send(compose: (String) -> String = { it }) {
        if (sending || waitSeconds() > 0) return
        val full = if (message.isBlank()) "" else compose(message).trim()
        val address = email.trim()
        failed = false
        sentNumber = null
        problem = SupportRelay.check(full, address)
        if (problem != null) return
        // The same words to the same address keep their request id, so a retry creates nothing twice.
        val key = "$address\n$full"
        val id = request?.takeIf { it.first == key }?.second ?: newId()
        request = key to id
        sending = true
        scope.launch {
            val reply = withContext(io) { http.post("/v1/support", SupportRelay.createBody(app, full, address, version, id, os)) }
            sending = false
            val ticket = reply?.takeIf { it.status == 200 || it.status == 201 }?.let { SupportJson.created(it.body) }
            when {
                ticket != null -> {
                    save(data.add(ticket.copy(preview = SupportData.preview(full)), address))
                    message = ""
                    request = null
                    sentNumber = ticket.number
                    waitUntil = clock() + COOLDOWN_MS
                }
                reply?.status == 429 -> waitUntil = clock() + SupportJson.retryAfter(reply.body) * 1000
                reply?.status == 400 && SupportJson.error(reply.body) == "bad_email" -> problem = SupportRelay.Problem.BAD_EMAIL
                else -> failed = true
            }
        }
    }

    /** Asks for new replies. Failures are silent. */
    fun refresh() {
        val ask = data.refreshSet(Instant.now())
        if (refreshing || ask.isEmpty()) return
        refreshing = true
        scope.launch {
            val reply = withContext(io) { http.post("/v1/tickets", SupportRelay.listBody(ask)) }
            refreshing = false
            val updates = reply?.takeIf { it.status == 200 }?.let { SupportJson.updates(it.body) }
            if (!updates.isNullOrEmpty()) save(data.apply(updates))
        }
    }

    /** Opening a ticket marks its latest reply as seen and fetches the conversation. */
    fun open(id: String) {
        openId = id
        messages = null
        messagesFailed = false
        val ticket = openTicket ?: return
        save(data.markSeen(id))
        scope.launch {
            val reply = withContext(io) { http.post("/v1/tickets/messages", SupportRelay.messagesBody(ticket.id, ticket.token)) }
            if (openId != id) return@launch
            messages = reply?.takeIf { it.status == 200 }?.let { SupportJson.messages(it.body) }
            messagesFailed = messages == null
        }
    }

    /** Removes the email and every ticket from this device. */
    fun clear() {
        data = SupportData()
        blob.clear()
        email = ""
        message = ""
        request = null
        openId = null
        messages = null
        formOpened()
    }

    private fun save(next: SupportData) {
        data = next
        blob.write(SupportJson.encode(next))
    }

    companion object {
        private const val COOLDOWN_MS = 120_000L
        const val REFRESH_MS = 15 * 60_000L
        private var shared: SupportController? = null

        /** Call on the main thread. */
        fun get(context: Context, app: String, version: String): SupportController =
            shared ?: SupportController(app, version, SupportBlobStore(context)).also { shared = it }
    }
}
