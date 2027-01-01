package com.mecres.smsorganizer.parse.community

import com.mecres.core.common.reporting
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A POST's answer: its status and, when the server sent one, its text (cut at a few kilobytes). */
data class Posted(val status: Int, val body: String?)

/**
 * Sends what [ShareLog] holds, oldest first (Arif, 30 Dec 2026): all of a phone's waiting votes and format reports
 * together in one request to /v1/contributions, at most [MAX_BATCH_ITEMS] in it, at most [DAILY_REQUESTS] requests a
 * UTC day (the Worker enforces the same). What does not fit waits for the next day's run: nothing is dropped. [post]
 * takes a path and a body and returns the answer, or null when there was none; it is swapped in tests, so nothing
 * leaves a test. [counter] keeps how many requests went today. Blocking: run it on a background thread.
 *
 * Every message payload is checked again with [TemplateMasker.isShareable] right before it goes, so a damaged or
 * altered log entry can never send more than a template.
 */
class CommunityUploader(
    private val log: ShareLog,
    private val contributor: ContributorId,
    private val consentVersion: String = CommunityConsent.POLICY_VERSION,
    private val clock: () -> Long = System::currentTimeMillis,
    private val counter: KeyValue = MemoryKeyValue(),
    /** Requests allowed today: [SyncInterval.dailyRequests] of the interval the Worker set, so both count alike. */
    private val dailyRequests: () -> Int = { DAILY_REQUESTS },
    private val post: (path: String, body: String) -> Posted?,
) {
    enum class Outcome { DONE, RETRY }

    fun run(): Outcome {
        val limit = dailyRequests().coerceIn(1, SyncInterval.dailyRequests(SyncInterval.MIN_HOURS))
        while (requestsToday() < limit) {
            // A few more than a batch, so entries that fail the check below do not leave room unused.
            val due = log.due(max = MAX_BATCH_ITEMS + CHECK_SLACK)
            if (due.isEmpty()) return Outcome.DONE
            val (good, bad) = due.partition { safe(it) }
            if (bad.isNotEmpty()) log.markRejected(bad.map { it.id })
            val batch = good.take(MAX_BATCH_ITEMS)
            if (batch.isEmpty()) continue
            val votes = batch.filter { it.kind == ShareKind.SPEND }
            val reports = batch.filter { it.kind == ShareKind.MESSAGE }
            val body = CommunityPayloads.contribution(votes.map { it.payload }, reports.map { it.payload }, consentVersion, contributor.hash())
            val answer = post(PATH, body)
            val status = answer?.status
            when {
                status != null && status in 200..299 -> {
                    countRequest()
                    val refused = refusedOf(answer.body)
                    val rejected = refused.votes.mapNotNull { votes.getOrNull(it)?.id } + refused.reports.mapNotNull { reports.getOrNull(it)?.id }
                    if (rejected.isNotEmpty()) log.markRejected(rejected)
                    log.markSent(batch.map { it.id } - rejected.toSet())
                }
                // Today's limit (the phone's or its network's) is reached: everything waits for tomorrow's run.
                status == 429 -> return Outcome.DONE
                // A payload version this server does not speak: keep everything for an app or server update.
                status == 400 && isVersionError(answer.body) -> return Outcome.RETRY
                status != null && status in REFUSED -> log.markRejected(batch.map { it.id })
                else -> { log.markFailed(batch.map { it.id }); return Outcome.RETRY }
            }
        }
        return Outcome.DONE
    }

    private class Refused(val votes: List<Int>, val reports: List<Int>)
    private val NONE = Refused(emptyList(), emptyList())

    /** The places of refused items in the answer; none when the answer is missing or odd (then all count as sent). */
    private fun refusedOf(text: String?): Refused {
        if (text.isNullOrBlank()) return NONE
        return reporting("CommunityUploader.answer") {
            val rejected = Json.parseToJsonElement(text).jsonObject["rejected"]?.jsonObject
            fun places(name: String) = (rejected?.get(name) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull?.takeIf { i -> i >= 0 } }
            Refused(places("votes"), places("reports"))
        }.getOrDefault(NONE)
    }

    private fun isVersionError(text: String?): Boolean = runCatching {
        Json.parseToJsonElement(text ?: return false).jsonObject["error"]?.jsonPrimitive?.content == "version"
    }.getOrDefault(false)

    private fun today(): Long = Math.floorDiv(clock(), DAY)

    private fun requestsToday(): Int =
        if (counter.get(KEY_DAY)?.toLongOrNull() == today()) counter.get(KEY_N)?.toIntOrNull() ?: 0 else 0

    private fun countRequest() {
        val n = requestsToday() + 1
        counter.put(KEY_DAY, today().toString())
        counter.put(KEY_N, n.toString())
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
        /** Requests one phone sends per UTC day; the Worker's DEVICE_DAILY is the same. */
        /** At the default 4-hour interval: 6 sends a day plus 2 retries (Arif, 30 Dec 2026). */
        val DAILY_REQUESTS = SyncInterval.dailyRequests(SyncInterval.DEFAULT_HOURS)
        /** Votes and format reports together in one request; the Worker's MAX_BATCH_ITEMS is the same. */
        const val MAX_BATCH_ITEMS = 50
        const val PATH = "/v1/contributions"
        private const val CHECK_SLACK = 10
        private const val DAY = 86_400_000L
        private const val KEY_DAY = "requests_day"
        private const val KEY_N = "requests_n"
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
