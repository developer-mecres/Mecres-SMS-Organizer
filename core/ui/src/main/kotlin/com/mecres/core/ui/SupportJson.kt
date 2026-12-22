package com.mecres.core.ui

import com.mecres.core.telemetry.StoredTicket
import com.mecres.core.telemetry.SupportData
import com.mecres.core.telemetry.TicketMessage
import com.mecres.core.telemetry.TicketUpdate
import org.json.JSONArray
import org.json.JSONObject

/** Reads the relay's answers and the stored blob. Anything unreadable is null or empty, never a crash. */
internal object SupportJson {
    private const val OWNER = "local"
    private val statuses = setOf("open", "waiting", "resolved")

    private fun JSONObject.text(key: String): String? = opt(key) as? String

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun ok(body: String): JSONObject? = runCatching { JSONObject(body) }.getOrNull()?.takeIf { it.opt("ok") == true }

    /** The new ticket from `POST /v1/support`. */
    fun created(body: String): StoredTicket? {
        val o = ok(body) ?: return null
        val id = o.text("ticket_id")?.takeIf { it.isNotEmpty() } ?: return null
        val token = o.text("token")?.takeIf { it.isNotEmpty() } ?: return null
        val number = o.optLong("number", -1).takeIf { it >= 0 } ?: return null
        return StoredTicket(id, token, number, o.text("created_at").orEmpty())
    }

    /** Seconds to wait after a 429: at least one, at most a day. */
    fun retryAfter(body: String): Long =
        (runCatching { JSONObject(body).optLong("retry_after", 120) }.getOrDefault(120L)).coerceIn(1, 86_400)

    fun error(body: String): String? = runCatching { JSONObject(body).text("error") }.getOrNull()

    /** Only the items that succeeded. */
    fun updates(body: String): List<TicketUpdate>? {
        val list = ok(body)?.optJSONArray("tickets") ?: return null
        return list.objects().mapNotNull { t ->
            val id = t.text("id")
            val status = t.text("status")?.takeIf { it in statuses }
            if (t.opt("ok") != true || id == null || status == null) null
            else TicketUpdate(id, status, t.text("last_reply_at"))
        }
    }

    fun messages(body: String): List<TicketMessage>? {
        val list = ok(body)?.optJSONArray("messages") ?: return null
        return list.objects().mapNotNull { m ->
            m.text("text")?.let { TicketMessage(m.text("from") == "you", it, m.text("at").orEmpty()) }
        }
    }

    fun encode(data: SupportData): String {
        val tickets = JSONArray()
        data.tickets.forEach { t ->
            tickets.put(
                JSONObject().put("id", t.id).put("token", t.token).put("number", t.number)
                    .put("created_at", t.createdAt).put("preview", t.preview)
                    .put("last_reply_at", t.lastReplyAt ?: JSONObject.NULL).put("seen_at", t.seenAt ?: JSONObject.NULL)
                    .put("status", t.status).put("synced", true),
            )
        }
        return JSONObject().put("schema", 1).put("email", data.email).put("owner", OWNER).put("tickets", tickets).toString()
    }

    fun decode(text: String?): SupportData {
        val o = text?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (o == null || o.opt("schema") != 1 || o.text("owner") != OWNER) return SupportData()
        val tickets = o.optJSONArray("tickets").objects().mapNotNull { t ->
            val id = t.text("id") ?: return@mapNotNull null
            val token = t.text("token") ?: return@mapNotNull null
            val number = t.optLong("number", -1).takeIf { it >= 0 } ?: return@mapNotNull null
            StoredTicket(
                id, token, number, t.text("created_at").orEmpty(), t.text("preview").orEmpty().take(80),
                t.text("last_reply_at"), t.text("seen_at"), t.text("status")?.takeIf { it in statuses } ?: "open",
            )
        }
        return SupportData(o.text("email").orEmpty(), tickets.take(SupportData.MAX_TICKETS))
    }
}
