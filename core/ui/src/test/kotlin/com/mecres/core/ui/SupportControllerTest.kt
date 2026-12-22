package com.mecres.core.ui

import com.google.common.truth.Truth.assertThat
import com.mecres.core.telemetry.HttpReply
import com.mecres.core.telemetry.RelayHttp
import com.mecres.core.telemetry.SupportRelay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Robolectric for org.json. The bodies match the relay's test fixtures. */
@RunWith(RobolectricTestRunner::class)
class SupportControllerTest {
    private class MemoryBlob(var text: String? = null) : BlobStore {
        override fun read() = text
        override fun write(text: String) { this.text = text }
        override fun clear() { text = null }
    }

    private val created = """{"ok":true,"ticket_id":"3f2b","number":123,"token":"0b80","created_at":"2026-12-22T10:00:00Z"}"""
    private val blob = MemoryBlob()
    private val sent = mutableListOf<Pair<String, String>>()
    private var reply: HttpReply? = HttpReply(200, created)
    private var time = 1_000L
    private var ids = 0

    private fun controller() = SupportController(
        "sms", "1", blob, RelayHttp { path, body -> sent += path to body; reply },
        CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { time }, { "id${++ids}" },
    )

    private fun SupportController.fill(text: String = "Help me") = apply { message = text; email = "me@example.com" }

    @Test fun successSavesTheTicketAndStartsTheCooldown() {
        val c = controller().fill()
        c.send()
        assertThat(c.sentNumber).isEqualTo(123)
        assertThat(c.message).isEmpty()
        assertThat(c.waitSeconds()).isEqualTo(120)
        val again = controller()
        assertThat(again.email).isEqualTo("me@example.com")
        assertThat(again.data.tickets.single().preview).isEqualTo("Help me")
        c.fill().send()
        assertThat(sent).hasSize(1)
    }

    @Test fun retryKeepsTheRequestIdUntilTheTextChanges() {
        val c = controller().fill()
        reply = null
        c.send()
        c.send()
        assertThat(c.failed).isTrue()
        assertThat(c.message).isEqualTo("Help me")
        c.fill("Other").send()
        assertThat(sent.map { it.second.substringAfter("request_id\":\"").substringBefore('"') }).containsExactly("id1", "id1", "id2").inOrder()
    }

    @Test fun rateLimitAndBadInput() {
        val c = controller().fill("x")
        c.email = "nope"
        c.send()
        assertThat(c.problem).isEqualTo(SupportRelay.Problem.BAD_EMAIL)
        assertThat(sent).isEmpty()
        reply = HttpReply(429, """{"ok":false,"error":"slow_down","retry_after":300}""")
        c.fill().send()
        assertThat(c.waitSeconds()).isEqualTo(300)
        time += 300_000
        assertThat(c.waitSeconds()).isEqualTo(0)
    }

    @Test fun refreshOpenAndClear() {
        controller().fill().send()
        val c = controller()
        reply = HttpReply(200, """{"ok":true,"tickets":[{"id":"3f2b","ok":true,"number":123,"status":"waiting","last_reply_at":"2026-12-22T11:00:00Z"},{"id":"3f2b","ok":false,"error":"invalid"}]}""")
        c.refresh()
        assertThat(c.data.unreadCount).isEqualTo(1)
        reply = HttpReply(200, """{"ok":true,"messages":[{"id":"m1","from":"you","text":"my words","at":"2026-12-22T10:00:00Z"},{"id":"m4","from":"support","text":"Fixed.","at":"x"}],"more":false}""")
        c.open("3f2b")
        assertThat(c.data.unreadCount).isEqualTo(0)
        assertThat(c.messages!!.map { it.fromYou }).containsExactly(true, false).inOrder()
        c.clear()
        assertThat(blob.text).isNull()
        assertThat(c.data.tickets).isEmpty()
        sent.clear()
        c.refresh()
        assertThat(sent).isEmpty()
    }

    @Test fun corruptOrForeignDataStartsEmpty() {
        listOf("{", "[]", """{"schema":2}""", """{"schema":1,"owner":"member:3","email":"a@b.co"}""").forEach {
            blob.text = it
            assertThat(controller().email).isEmpty()
        }
    }
}
