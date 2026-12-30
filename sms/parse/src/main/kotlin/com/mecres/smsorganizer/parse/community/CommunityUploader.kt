package com.mecres.smsorganizer.parse.community

import com.mecres.core.common.reporting
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Sends what [ShareLog] holds, oldest first, at most [DAILY_LIMIT] a UTC day (Arif, 30 Dec 2026: "Max 5 a day per
 * device"; the server enforces the same limit), one contribution per request so the server's answer is exact for each.
 * What is over the limit stays waiting for the next day's run: nothing is dropped. [post] takes a path and a body
 * and returns the HTTP status, or null when there was no answer; it is swapped in tests, so nothing leaves a test.
 * Blocking: run it on a background thread (the app's worker does).
 *
 * Every message payload is checked again with [TemplateMasker.isShareable] right before it goes, so a damaged or
 * altered log entry can never send more than a template.
 */
class CommunityUploader(
    private val log: ShareLog,
    private val contributor: ContributorId,
    private val consentVersion: String = CommunityConsent.POLICY_VERSION,
    private val clock: () -> Long = System::currentTimeMillis,
    private val post: (path: String, body: String) -> Int?,
) {
    enum class Outcome { DONE, RETRY }

    fun run(): Outcome {
        var retry = false
        var budget = DAILY_LIMIT - sentToday()
        while (budget > 0) {
            // A few more than the budget, so entries that fail the check below do not leave room unused.
            val due = log.due(max = budget + CHECK_SLACK)
            if (due.isEmpty()) break
            var progressed = false
            for (e in due) {
                if (budget <= 0) break
                if (!safe(e)) { log.markRejected(listOf(e.id)); progressed = true; continue }
                val (path, field) = when (e.kind) {
                    ShareKind.MESSAGE -> "/v1/message-categories" to "reports"
                    ShareKind.SPEND -> "/v1/votes" to "votes"
                }
                val status = post(path, CommunityPayloads.batch(field, listOf(e.payload), consentVersion, contributor.hash()))
                when {
                    status != null && status in 200..299 -> { log.markSent(listOf(e.id)); budget--; progressed = true }
                    // The server's daily limit (or a flood guard) is reached: the rest waits for tomorrow's run.
                    status == 429 -> return if (retry) Outcome.RETRY else Outcome.DONE
                    status != null && status in REFUSED -> { log.markRejected(listOf(e.id)); progressed = true }
                    else -> { log.markFailed(listOf(e.id)); retry = true }
                }
            }
            if (!progressed) break
        }
        return if (retry) Outcome.RETRY else Outcome.DONE
    }

    /** Contributions that went today (UTC), as the server counts them. */
    private fun sentToday(): Int {
        val today = Math.floorDiv(clock(), DAY)
        return log.entries().count { it.status == ShareStatus.SENT && it.sentAt?.let { t -> Math.floorDiv(t, DAY) } == today }
    }

    private fun safe(e: ShareEntry): Boolean = reporting("CommunityUploader.safe") {
        when (e.kind) {
            ShareKind.MESSAGE -> {
                val o = Json.parseToJsonElement(e.payload).jsonObject
                val template = o["template"]?.jsonPrimitive?.content ?: return false
                TemplateMasker.isShareable(template) && o.keys.all { it in MESSAGE_FIELDS }
            }
            ShareKind.SPEND -> Json.parseToJsonElement(e.payload).jsonObject.keys.all { it in SPEND_FIELDS }
        }
    }.getOrDefault(false)

    companion object {
        /** Contributions one phone sends per UTC day; the Worker's DEVICE_DAILY is the same. */
        const val DAILY_LIMIT = 5
        private const val CHECK_SLACK = 5
        private const val DAY = 86_400_000L
        /**
         * The server said the request itself is wrong: sending it again would not help. Not 404: an app can reach
         * phones before the Worker that knows its new endpoints is deployed, and those reports must wait, not be lost.
         */
        private val REFUSED = setOf(400, 405, 413, 415, 422)
        private val MESSAGE_FIELDS = setOf("sender", "template", "from", "to", "country", "locale", "app")
        private val SPEND_FIELDS = setOf("vendor", "sellerId", "rail", "category")

        /** The body of a request to see ("/v1/mine") or delete ("/v1/forget") this phone's contributions. */
        fun secretBody(secret: String): String = JsonObject(mapOf("secret" to JsonPrimitive(secret))).toString()
    }
}
