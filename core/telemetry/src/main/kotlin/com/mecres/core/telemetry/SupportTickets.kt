package com.mecres.core.telemetry

import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/** A ticket kept on this device. */
data class StoredTicket(
    val id: String,
    val token: String,
    val number: Long,
    val createdAt: String,
    val preview: String = "",
    val lastReplyAt: String? = null,
    val seenAt: String? = null,
    /** "open", "waiting" or "resolved". */
    val status: String = "open",
) {
    /** A reply the person hasn't opened yet. */
    val unread: Boolean
        get() = lastReplyAt != null && (seenAt == null || later(lastReplyAt, seenAt))

    /** Created in the last 90 days, and not resolved or active in the last 7 days. */
    fun shouldRefresh(now: Instant): Boolean {
        fun age(iso: String?) = instant(iso)?.let { Duration.between(it, now).toDays() }
        val created = age(createdAt)
        if (created != null && created >= 90) return false
        if (status != "resolved") return true
        val last = age(lastReplyAt) ?: created
        return last != null && last < 7
    }

    private companion object {
        fun instant(iso: String?): Instant? = iso?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

        fun later(a: String, b: String): Boolean {
            val x = instant(a)
            val y = instant(b)
            return if (x != null && y != null) x.isAfter(y) else a > b
        }
    }

    /** Never prints the token or the message. */
    override fun toString() = "StoredTicket"
}

/** A status answer for one ticket. */
class TicketUpdate(val id: String, val status: String, val lastReplyAt: String?)

/** One line of a conversation. */
class TicketMessage(val fromYou: Boolean, val text: String, val at: String)

/** What is kept: the email and the newest 50 tickets. */
class SupportData(val email: String = "", val tickets: List<StoredTicket> = emptyList()) {
    val unreadCount: Int get() = tickets.count { it.unread }

    /** A new ticket goes first. */
    fun add(t: StoredTicket, email: String) =
        SupportData(email, (listOf(t) + tickets.filter { it.id != t.id }).take(MAX_TICKETS))

    /** Tickets without an update stay as they were. */
    fun apply(updates: List<TicketUpdate>): SupportData {
        val byId = updates.associateBy { it.id }
        return SupportData(email, tickets.map { t ->
            byId[t.id]?.let { t.copy(status = it.status, lastReplyAt = it.lastReplyAt) } ?: t
        })
    }

    fun markSeen(id: String) = SupportData(email, tickets.map { if (it.id == id) it.copy(seenAt = it.lastReplyAt) else it })

    /** The tickets to ask about now. Empty means no network call. */
    fun refreshSet(now: Instant): List<StoredTicket> = tickets.filter { it.shouldRefresh(now) }.take(MAX_LIST)

    companion object {
        const val MAX_TICKETS = 50
        const val MAX_LIST = 20

        /** The first 80 characters of the message, on one line. */
        fun preview(message: String): String = message.trim().replace(Regex("\\s+"), " ").take(80)
    }
}
