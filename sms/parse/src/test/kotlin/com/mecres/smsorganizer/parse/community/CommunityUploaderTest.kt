package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/**
 * The daily send (Arif, 30 Dec 2026): all of a phone's waiting votes and format reports go together in one request to
 * /v1/contributions, at most [CommunityUploader.MAX_BATCH_ITEMS] in it, at most [CommunityUploader.DAILY_REQUESTS]
 * requests a UTC day. Nothing here leaves the test: [post] is a fake.
 */
class CommunityUploaderTest {
    private companion object { const val DAY = 86_400_000L }
    private var now = 10_000_000L
    private val log = ShareLog(File(Files.createTempDirectory("up").toFile(), "log.jsonl")) { now }
    private val id = ContributorId(MemoryKeyValue())
    private val counter = MemoryKeyValue()
    private val sent = mutableListOf<Pair<String, String>>()
    private var reply: (String) -> Posted? = { Posted(202, """{"v":1,"ok":true,"accepted":{"votes":0,"reports":0},"rejected":{"votes":[],"reports":[]}}""") }
    private val uploader = CommunityUploader(log, id, clock = { now }, counter = counter) { path, body -> sent += path to body; reply(body) }

    private val message = """{"sender":"HDFCBK","template":"<AMT> debited from a/c <ACCT> on <DATE>","from":"promotions","to":"transactions"}"""
    private fun spend(name: String = "cafe noir") = """{"vendor":"$name","rail":"CARD","category":"food_dining"}"""
    private fun body(i: Int = 0) = Json.parseToJsonElement(sent[i].second).jsonObject
    private fun status(code: Int?) { reply = { code?.let { Posted(it, null) } } }

    @Test fun votesAndReportsGoTogetherInOneVersionedRequestWithConsentAndDeviceHash() {
        log.enqueue(ShareKind.MESSAGE, "m", message, 0)
        log.enqueue(ShareKind.SPEND, "s", spend(), 0)
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(sent.map { it.first }).containsExactly("/v1/contributions")
        val b = body()
        assertThat(b["v"]!!.jsonPrimitive.int).isEqualTo(1)
        assertThat(b["reports"]!!.jsonArray.single().toString()).isEqualTo(message)
        assertThat(b["votes"]!!.jsonArray.single().toString()).isEqualTo(spend())
        assertThat(b["consent"]!!.jsonPrimitive.content).isEqualTo(CommunityConsent.POLICY_VERSION)
        assertThat(b["device"]!!.jsonPrimitive.content).isEqualTo(id.hash())
        assertThat(sent.single().second).doesNotContain(id.secret())
        assertThat(log.entries().map { it.status }.toSet()).containsExactly(ShareStatus.SENT)
    }

    @Test fun nothingWaitingSendsNothing() {
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(sent).isEmpty()
    }

    @Test fun aBatchHoldsAtMost50AndAFullQueueTakesMoreRequestsTheSameDay() {
        assertThat(CommunityUploader.MAX_BATCH_ITEMS).isEqualTo(50)
        // The log takes at most 50 new entries a day, so a backlog builds over days (offline, say).
        repeat(120) {
            if (it > 0 && it % ShareLog.DAILY_CAP == 0) now += DAY
            log.enqueue(ShareKind.SPEND, "s$it", spend("cafe ${"abcdefghij"[it % 10]}${"klmnopqrst"[it / 10 % 10]}${"uvwxyz"[it / 100]}"), 0)
        }
        uploader.run()
        assertThat(sent.map { body(sent.indexOf(it))["votes"]!!.jsonArray.size }).containsExactly(50, 50, 20).inOrder()
        assertThat(log.entries().map { it.status }.toSet()).containsExactly(ShareStatus.SENT)
    }

    // Arif, 30 Dec 2026: a limit per phone (8 a day at the 4-hour interval). The rest waits in the queue, nothing is lost.
    @Test fun atMostTheDaysRequestsAndTheRestWaitsForTheNextDay() {
        assertThat(CommunityUploader.DAILY_REQUESTS).isEqualTo(8)
        // The limit the Worker set (here 5, as with a 6-hour interval) is what the uploader keeps to.
        val uploader = CommunityUploader(log, id, clock = { now }, counter = counter, dailyRequests = { 5 }) { path, body -> sent += path to body; reply(body) }
        repeat(300) {
            if (it > 0 && it % ShareLog.DAILY_CAP == 0) now += DAY
            log.enqueue(ShareKind.MESSAGE, "m$it", message, 0)
        }
        uploader.run()
        assertThat(sent).hasSize(5)
        assertThat(log.entries().count { it.status == ShareStatus.WAITING }).isEqualTo(50)
        // Another run the same day sends nothing more.
        uploader.run()
        assertThat(sent).hasSize(5)
        now = dayAfter(now)
        uploader.run()
        assertThat(sent).hasSize(6)
        assertThat(log.entries().map { it.status }.toSet()).containsExactly(ShareStatus.SENT)
    }

    @Test fun oldestGoFirst() {
        for (n in listOf("cafe a", "cafe b", "cafe c")) { log.enqueue(ShareKind.SPEND, n, spend(n), 0); now += 1 }
        uploader.run()
        assertThat(body()["votes"]!!.jsonArray.map { it.jsonObject["vendor"]!!.jsonPrimitive.content }).containsExactly("cafe a", "cafe b", "cafe c").inOrder()
    }

    @Test fun itemsTheServerRefusesAreMarkedRefusedAndTheRestSent() {
        log.enqueue(ShareKind.SPEND, "a", spend("cafe a"), 0); now += 1
        log.enqueue(ShareKind.SPEND, "b", spend("cafe b"), 0); now += 1
        log.enqueue(ShareKind.MESSAGE, "m", message, 0)
        reply = { Posted(202, """{"v":1,"ok":true,"accepted":{"votes":1,"reports":0},"rejected":{"votes":[1],"reports":[0]}}""") }
        uploader.run()
        val byKey = log.entries().associate { it.key to it.status }
        assertThat(byKey).containsExactly("a", ShareStatus.SENT, "b", ShareStatus.REJECTED, "m", ShareStatus.REJECTED)
    }

    @Test fun anAnswerWithNoBodyOrAnOddOneCountsEverythingAsSent() {
        log.enqueue(ShareKind.SPEND, "a", spend(), 0)
        for (text in listOf(null, "", "not json", """{"rejected":{"votes":[99,-1,"x"]}}""")) {
            reply = { Posted(202, text) }
            log.enqueue(ShareKind.SPEND, "a", spend(), 0)
            uploader.run()
            assertThat(log.entries().count { it.status == ShareStatus.WAITING }).isEqualTo(0)
            counter.put("requests_n", null)
        }
    }

    @Test fun offlineOrBusyServerKeepsItForLater() {
        log.enqueue(ShareKind.MESSAGE, "m", message, 0)
        for (s in listOf(null, 500, 503)) {
            status(s)
            now += ShareLog.MAX_RETRY_MILLIS + 1
            assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.RETRY)
        }
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.WAITING)
        status(202)
        now += ShareLog.MAX_RETRY_MILLIS + 1
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.SENT)
    }

    /** The app can reach a phone before the Worker that knows /v1/contributions is deployed: it waits, not lost. */
    @Test fun anEndpointTheServerDoesNotHaveYetIsRetriedNotDropped() {
        log.enqueue(ShareKind.MESSAGE, "m", message, 0)
        status(404)
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.RETRY)
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.WAITING)
    }

    @Test fun theServersDailyLimitKeepsTheRestForTomorrowWithoutCountingAFailure() {
        repeat(3) { log.enqueue(ShareKind.MESSAGE, "m$it", message, 0) }
        status(429)
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(sent).hasSize(1)
        assertThat(log.entries().all { it.status == ShareStatus.WAITING && it.attempts == 0 }).isTrue()
        status(202)
        now = dayAfter(now)
        uploader.run()
        assertThat(log.entries().map { it.status }.toSet()).containsExactly(ShareStatus.SENT)
    }

    @Test fun aRequestRefusedAsInvalidIsNeverRetried() {
        log.enqueue(ShareKind.MESSAGE, "m", message, 0)
        reply = { Posted(400, """{"v":1,"error":"invalid"}""") }
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.DONE)
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.REJECTED)
    }

    /** A server that speaks another payload version must not make the phone throw its queue away. */
    @Test fun aVersionTheServerDoesNotSpeakKeepsEverythingWaiting() {
        log.enqueue(ShareKind.MESSAGE, "m", message, 0)
        reply = { Posted(400, """{"v":2,"error":"version"}""") }
        assertThat(uploader.run()).isEqualTo(CommunityUploader.Outcome.RETRY)
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.WAITING)
    }

    @Test fun aPayloadThatNoLongerPassesTheMaskCheckIsNeverSent() {
        log.enqueue(ShareKind.MESSAGE, "m", message.replace("<ACCT>", "1234"), 0)
        uploader.run()
        assertThat(sent).isEmpty()
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.REJECTED)
    }

    @Test fun forgetAndMineSendTheSecretOnlyThere() {
        assertThat(CommunityUploader.secretBody(id.secret())).isEqualTo("""{"secret":"${id.secret()}"}""")
    }

    private fun dayAfter(t: Long) = (t / DAY + 1) * DAY + 3_600_000
}
