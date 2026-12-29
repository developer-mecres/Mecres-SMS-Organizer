package com.mecres.smsorganizer.parse.community

import com.mecres.core.common.reporting
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Sends what [ShareLog] holds, in batches of at most [BATCH], one endpoint per kind. [post] takes a path and a body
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
    private val post: (path: String, body: String) -> Int?,
) {
    enum class Outcome { DONE, RETRY }

    fun run(): Outcome {
        var retry = false
        repeat(MAX_BATCHES) {
            val due = log.due(max = BATCH * 4)
            if (due.isEmpty()) return if (retry) Outcome.RETRY else Outcome.DONE
            var progressed = false
            for ((kind, entries) in due.groupBy { it.kind }) {
                val (good, bad) = entries.take(BATCH).partition { safe(it) }
                if (bad.isNotEmpty()) { log.markRejected(bad.map { it.id }); progressed = true }
                if (good.isEmpty()) continue
                val (path, field) = when (kind) {
                    ShareKind.MESSAGE -> "/v1/message-categories" to "reports"
                    ShareKind.SPEND -> "/v1/votes" to "votes"
                }
                val body = CommunityPayloads.batch(field, good.map { it.payload }, consentVersion, contributor.hash())
                val status = post(path, body)
                when {
                    status != null && status in 200..299 -> { log.markSent(good.map { it.id }); progressed = true }
                    status != null && status in REFUSED -> { log.markRejected(good.map { it.id }); progressed = true }
                    else -> { log.markFailed(good.map { it.id }); retry = true }
                }
            }
            if (!progressed) return Outcome.RETRY
        }
        return if (retry) Outcome.RETRY else Outcome.DONE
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
        const val BATCH = 20
        private const val MAX_BATCHES = 10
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
