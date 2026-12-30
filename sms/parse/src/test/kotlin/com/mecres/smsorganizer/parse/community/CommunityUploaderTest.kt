package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class CommunityUploaderTest {
    private companion object { const val DAY = 86_400_000L }
    private var now = 10_000_000L
    private val log = ShareLog(File(Files.createTempDirectory("up").toFile(), "log.jsonl")) { now }
    private val id = ContributorId(MemoryKeyValue())
    private val sent = mutableListOf<Pair<String, String>>()
    private var status: Int? = 202
    private val uploader = CommunityUploader(log, id, clock = { now }) { path, body -> sent += path to body; status }

    private val message = """{"sender":"HDFCBK","template":"<AMT> debited from a/c <ACCT> on <DATE>","from":"promotions","to":"transactions"}"""
    private val spend = """{"vendor":"cafe noir","rail":"CARD","category":"food_dining"}"""

    @Test fun eachKindGoesToItsOwnEndpointWithConsentVersionAndDeviceHash() {
        log.enqueue(ShareKind.MESSAGE, "m", message, 0)
        log.enqueue(ShareKind.SPEND, "s", spend, 0)
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(sent.map { it.first }).containsExactly("/v1/message-categories", "/v1/votes")
        val body = Json.parseToJsonElement(sent.first { it.first == "/v1/message-categories" }.second).jsonObject
        assertThat(body["reports"]!!.jsonArray.single().toString()).isEqualTo(message)
        assertThat(body["consent"]!!.jsonPrimitive.content).isEqualTo(CommunityConsent.POLICY_VERSION)
        assertThat(body["device"]!!.jsonPrimitive.content).isEqualTo(id.hash())
        assertThat(sent.joinToString { it.second }).doesNotContain(id.secret())
        assertThat(log.entries().map { it.status }.toSet()).containsExactly(ShareStatus.SENT)
    }

    @Test fun nothingWaitingSendsNothing() {
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(sent).isEmpty()
    }

    @Test fun offlineOrBusyServerKeepsItForLater() {
        log.enqueue(ShareKind.MESSAGE, "m", message, 0)
        for (s in listOf(null, 500, 503)) {
            status = s
            now += ShareLog.MAX_RETRY_MILLIS + 1
            assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.RETRY)
        }
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.WAITING)
        status = 202
        now += ShareLog.MAX_RETRY_MILLIS + 1
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.SENT)
    }

    /** A new app can reach phones before the new Worker is live: the old one answers 404 to the new endpoints. */
    @Test fun anEndpointTheServerDoesNotHaveYetIsRetriedNotDropped() {
        log.enqueue(ShareKind.MESSAGE, "m", message, 0)
        status = 404
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.RETRY)
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.WAITING)
        status = 202
        now += ShareLog.MAX_RETRY_MILLIS + 1
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.SENT)
    }

    @Test fun refusedAsInvalidIsNeverRetried() {
        log.enqueue(ShareKind.MESSAGE, "m", message, 0)
        status = 400
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.REJECTED)
    }

    @Test fun aPayloadThatNoLongerPassesTheMaskCheckIsNeverSent() {
        log.enqueue(ShareKind.MESSAGE, "m", message.replace("<ACCT>", "1234"), 0)
        uploader.run()
        assertThat(sent).isEmpty()
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.REJECTED)
    }

    // Arif, 30 Dec 2026: at most 5 contributions a day per phone. The rest waits in the queue, nothing is lost.
    @Test fun atMostFiveGoInADayAndTheRestWaitsForTheNextDay() {
        assertThat(CommunityUploader.DAILY_LIMIT).isEqualTo(5)
        repeat(12) { log.enqueue(if (it % 2 == 0) ShareKind.MESSAGE else ShareKind.SPEND, "k$it", if (it % 2 == 0) message else spend, 0) }
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(sent).hasSize(5)
        // One contribution per request, so the server's answer is exact for each.
        for ((path, body) in sent) {
            val o = Json.parseToJsonElement(body).jsonObject
            assertThat(o[if (path.endsWith("votes")) "votes" else "reports"]!!.jsonArray.size).isEqualTo(1)
        }
        // A second run the same day sends nothing more.
        uploader.run()
        assertThat(sent).hasSize(5)
        assertThat(log.entries().count { it.status == ShareStatus.WAITING }).isEqualTo(7)
        now = dayAfter(now)
        uploader.run()
        assertThat(sent).hasSize(10)
        now = dayAfter(now)
        uploader.run()
        assertThat(sent).hasSize(12)
        assertThat(log.entries().map { it.status }.toSet()).containsExactly(ShareStatus.SENT)
    }

    @Test fun oldestGoFirst() {
        for (name in listOf("cafe a", "cafe b", "cafe c", "cafe d", "cafe e", "cafe f", "cafe g")) { log.enqueue(ShareKind.SPEND, name, spend.replace("cafe noir", name), 0); now += 1 }
        uploader.run()
        assertThat(sent.map { it.second }.joinToString()).contains("cafe a")
        assertThat(sent.map { it.second }.joinToString()).doesNotContain("cafe f")
    }

    @Test fun theServersDailyLimitKeepsTheRestForTomorrowWithoutCountingAFailure() {
        repeat(3) { log.enqueue(ShareKind.MESSAGE, "m$it", message, 0) }
        status = 429
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(sent).hasSize(1)
        assertThat(log.entries().all { it.status == ShareStatus.WAITING && it.attempts == 0 }).isTrue()
        status = 202
        now = dayAfter(now)
        uploader.run()
        assertThat(log.entries().map { it.status }.toSet()).containsExactly(ShareStatus.SENT)
    }

    @Test fun refusedAndCheckFailedEntriesDoNotUseTheDailyLimit() {
        repeat(3) { log.enqueue(ShareKind.MESSAGE, "bad$it", message.replace("<ACCT>", "1234"), 0) }
        repeat(5) { log.enqueue(ShareKind.MESSAGE, "m$it", message, 0) }
        uploader.run()
        assertThat(sent).hasSize(5)
        assertThat(log.entries().count { it.status == ShareStatus.REJECTED }).isEqualTo(3)
    }

    private fun dayAfter(t: Long) = (t / DAY + 1) * DAY + 3_600_000

    @Test fun forgetAndMineSendTheSecretOnlyThere() {
        assertThat(CommunityUploader.secretBody(id.secret())).isEqualTo("""{"secret":"${id.secret()}"}""")
    }
}
