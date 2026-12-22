package com.mecres.core.telemetry

import com.google.common.truth.Truth.assertThat
import java.time.Instant
import org.junit.Test

class SupportRelayTest {
    @Test fun messageAndEmailRules() {
        assertThat(SupportRelay.check("  hi  ", " me@example.com ")).isNull()
        assertThat(SupportRelay.check(" \n ", "me@example.com")).isEqualTo(SupportRelay.Problem.EMPTY)
        assertThat(SupportRelay.check("a".repeat(2001), "me@example.com")).isEqualTo(SupportRelay.Problem.TOO_LONG)
        assertThat(SupportRelay.check("a".repeat(2000), "me@example.com")).isNull()
        assertThat(SupportRelay.check("hi", " ")).isEqualTo(SupportRelay.Problem.NEED_EMAIL)
        listOf("me", "me@", "@b.co", "me@example", "a b@b.co", "me@@b.co", "me@.com", "me@b.", "a..b@b.co").forEach {
            assertThat(SupportRelay.isPlausibleEmail(it)).isFalse()
        }
        assertThat(SupportRelay.isPlausibleEmail("a".repeat(195) + "@b.co")).isTrue()
        assertThat(SupportRelay.isPlausibleEmail("a".repeat(196) + "@b.co")).isFalse()
    }

    @Test fun createBodyHasTheContractFieldsAndEscapes() {
        assertThat(SupportRelay.createBody("sms", " It \"breaks\"\nnow\\ ", "me@example.com", "2026.12.22", "rid", "Android 15")).isEqualTo(
            """{"app":"sms","message":"It \"breaks\"\nnow\\","email":"me@example.com","version":"2026.12.22","os":"Android 15","platform":"android","request_id":"rid"}""",
        )
    }

    @Test fun osIsCappedAtEighty() {
        val body = SupportRelay.createBody("sms", "hi", "me@example.com", "1", "rid", "x".repeat(100))
        assertThat(body).contains("\"os\":\"${"x".repeat(80)}\"")
    }

    @Test fun listBodyIsCappedAtTwenty() {
        val body = SupportRelay.listBody(List(30) { StoredTicket("id$it", "t", it.toLong(), "") })
        assertThat(body.split("\"id\"").size - 1).isEqualTo(20)
    }

    private val now = Instant.parse("2026-12-22T10:00:00Z")
    private fun ticket(status: String = "open", created: String = "2026-12-20T10:00:00Z", reply: String? = null, seen: String? = null) =
        StoredTicket("i", "t", 1, created, lastReplyAt = reply, seenAt = seen, status = status)

    @Test fun unreadRule() {
        val r = "2026-12-21T08:00:00Z"
        assertThat(ticket().unread).isFalse()
        assertThat(ticket(reply = r).unread).isTrue()
        assertThat(ticket(reply = r, seen = "2026-12-20T08:00:00Z").unread).isTrue()
        assertThat(ticket(reply = r, seen = "2026-12-21T08:00:00.000Z").unread).isFalse()
    }

    @Test fun refreshRule() {
        assertThat(ticket().shouldRefresh(now)).isTrue()
        assertThat(ticket(created = "2026-09-01T00:00:00Z").shouldRefresh(now)).isFalse()
        assertThat(ticket("resolved", reply = "2026-12-20T00:00:00Z").shouldRefresh(now)).isTrue()
        assertThat(ticket("resolved", "2026-11-01T00:00:00Z", "2026-12-01T00:00:00Z").shouldRefresh(now)).isFalse()
        assertThat(ticket(created = "junk").shouldRefresh(now)).isTrue()
    }

    @Test fun newestFiftyApplyAndSeen() {
        var data = SupportData()
        repeat(60) { data = data.add(StoredTicket("id$it", "t", it.toLong(), ""), "a@b.co") }
        assertThat(data.tickets).hasSize(50)
        assertThat(data.tickets.first().number).isEqualTo(59)
        data = data.apply(listOf(TicketUpdate("id59", "waiting", "2026-12-22T11:00:00Z")))
        assertThat(data.unreadCount).isEqualTo(1)
        assertThat(data.markSeen("id59").unreadCount).isEqualTo(0)
        assertThat(SupportData.preview("  a\n\n b  ")).isEqualTo("a b")
    }
}
