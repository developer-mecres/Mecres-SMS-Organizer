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
    private var now = 10_000_000L
    private val log = ShareLog(File(Files.createTempDirectory("up").toFile(), "log.jsonl")) { now }
    private val id = ContributorId(MemoryKeyValue())
    private val sent = mutableListOf<Pair<String, String>>()
    private var status: Int? = 202
    private val uploader = CommunityUploader(log, id) { path, body -> sent += path to body; status }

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
        for (s in listOf(null, 429, 500, 503)) {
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

    @Test fun largeQueuesGoInBoundedBatches() {
        repeat(45) { log.enqueue(ShareKind.MESSAGE, "m$it", message, 0) }
        uploader.run()
        assertThat(sent.size).isEqualTo(3)
        for ((_, body) in sent) assertThat(Json.parseToJsonElement(body).jsonObject["reports"]!!.jsonArray.size).isAtMost(CommunityUploader.BATCH)
    }

    @Test fun forgetAndMineSendTheSecretOnlyThere() {
        assertThat(CommunityUploader.secretBody(id.secret())).isEqualTo("""{"secret":"${id.secret()}"}""")
    }
}
