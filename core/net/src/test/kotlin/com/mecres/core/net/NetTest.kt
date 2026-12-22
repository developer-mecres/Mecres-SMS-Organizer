package com.mecres.core.net

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import kotlin.random.Random

/** REQUESTS.md O-01 to O-05: no network, flaky network, airplane mode, captive portal, timeouts and backoff. */
class NetTest {
    private val server = MockWebServer()
    @After fun stop() = server.shutdown()

    private fun failureOf(client: okhttp3.OkHttpClient, url: String): FailureKind =
        try { client.newCall(Request.Builder().url(url).build()).execute().use { FailureClassifier.ofStatus(it.code) } }
        catch (e: IOException) { FailureClassifier.of(e) }

    @Test fun airplaneModeDnsFailureIsOffline() {
        val noDns = HttpClients.create(okhttp3.OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).dns(object : Dns { override fun lookup(hostname: String): List<java.net.InetAddress> = throw UnknownHostException("airplane mode") }))
        assertThat(failureOf(noDns, "https://api.mecres.example/x")).isEqualTo(FailureKind.OFFLINE)
    }

    @Test fun nothingListeningIsOffline() {
        val port = ServerSocket(0).use { it.localPort } // free port, then closed: connection refused
        assertThat(failureOf(HttpClients.create(), "http://127.0.0.1:$port/x")).isEqualTo(FailureKind.OFFLINE)
    }

    @Test fun serverThatNeverAnswersTimesOut() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val client = HttpClients.create(okhttp3.OkHttpClient.Builder()).newBuilder().readTimeout(300, TimeUnit.MILLISECONDS).build()
        assertThat(failureOf(client, server.url("/x").toString())).isEqualTo(FailureKind.TIMEOUT)
    }

    @Test fun slowTrickleIsCutByTheWholeCallTimeout() {
        server.enqueue(MockResponse().setBody("x".repeat(10_000)).throttleBody(10, 100, TimeUnit.MILLISECONDS))
        val client = HttpClients.create().newBuilder().callTimeout(500, TimeUnit.MILLISECONDS).build()
        val kind = try {
            client.newCall(Request.Builder().url(server.url("/x")).build()).execute().use { it.body!!.string(); null }
        } catch (e: IOException) { FailureClassifier.of(e) }
        assertThat(kind).isEqualTo(FailureKind.TIMEOUT)
    }

    @Test fun connectionDroppedMidBodyIsConnectionLost() {
        server.enqueue(MockResponse().setBody("x".repeat(100_000)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        val kind = try {
            HttpClients.create().newCall(Request.Builder().url(server.url("/x")).build()).execute().use { it.body!!.string(); null }
        } catch (e: IOException) { FailureClassifier.of(e) }
        assertThat(kind).isEqualTo(FailureKind.CONNECTION_LOST)
    }

    @Test fun captivePortalRedirectIsNotFollowed() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://portal.hotel.example/login"))
        val client = HttpClients.create()
        client.newCall(Request.Builder().url(server.url("/v1/x")).header("x-signature", "secret").build()).execute().use {
            assertThat(it.code).isEqualTo(302)
            assertThat(FailureClassifier.ofStatus(it.code)).isEqualTo(FailureKind.CAPTIVE_PORTAL)
        }
        assertThat(server.requestCount).isEqualTo(1) // the signed request never went to the portal
    }

    @Test fun captivePortalHtmlWith200IsDetected() {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>Sign in to Wi-Fi</html>"))
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json; charset=utf-8").setBody("{}"))
        server.enqueue(MockResponse().setBody("{}").removeHeader("Content-Type"))
        val c = HttpClients.create()
        repeat(3) { i ->
            c.newCall(Request.Builder().url(server.url("/x")).build()).execute().use {
                assertThat(CaptivePortal.looksLikePortal(it, expectJson = true)).isEqualTo(i != 1)
            }
        }
    }

    @Test fun exceptionTypesMapAsExpected() {
        assertThat(FailureClassifier.of(SSLHandshakeException("portal cert"))).isEqualTo(FailureKind.CAPTIVE_PORTAL)
        assertThat(FailureClassifier.of(ConnectException())).isEqualTo(FailureKind.OFFLINE)
        assertThat(FailureClassifier.of(SocketTimeoutException())).isEqualTo(FailureKind.TIMEOUT)
        assertThat(FailureClassifier.of(InterruptedIOException("timeout"))).isEqualTo(FailureKind.TIMEOUT)
        assertThat(FailureClassifier.of(EOFException())).isEqualTo(FailureKind.CONNECTION_LOST)
        assertThat(FailureClassifier.of(SocketException("reset"))).isEqualTo(FailureKind.CONNECTION_LOST)
        assertThat(FailureClassifier.of(IllegalStateException())).isEqualTo(FailureKind.PROTOCOL)
    }

    @Test fun statusCodesMapAsExpected() {
        assertThat(FailureClassifier.ofStatus(429)).isEqualTo(FailureKind.SERVER_BUSY)
        assertThat(FailureClassifier.ofStatus(503)).isEqualTo(FailureKind.SERVER_BUSY)
        assertThat(FailureClassifier.ofStatus(511)).isEqualTo(FailureKind.CAPTIVE_PORTAL)
        assertThat(FailureClassifier.ofStatus(401)).isEqualTo(FailureKind.AUTH)
        assertThat(FailureClassifier.ofStatus(400).transient).isFalse()
        assertThat(FailureClassifier.ofStatus(404).transient).isFalse()
    }

    @Test fun retryAfterSecondsAndDate() {
        assertThat(FailureClassifier.retryAfterMillis("120", 0)).isEqualTo(120_000)
        assertThat(FailureClassifier.retryAfterMillis("Wed, 21 Oct 2026 07:28:00 GMT", java.time.Instant.parse("2026-10-21T07:27:00Z").toEpochMilli())).isEqualTo(60_000)
        assertThat(FailureClassifier.retryAfterMillis("soon", 0)).isNull()
        assertThat(FailureClassifier.retryAfterMillis("-5", 0)).isEqualTo(0)
        assertThat(FailureClassifier.retryAfterMillis("99999999", 0)).isEqualTo(86_400_000)
    }

    @Test fun backoffGrowsIsCappedAndNeverOverflows() {
        val b = Backoff(30_000, 6 * 3_600_000L, Random(1))
        assertThat(b.ceiling(1)).isEqualTo(30_000)
        assertThat(b.ceiling(2)).isEqualTo(60_000)
        assertThat(b.ceiling(5)).isEqualTo(480_000)
        assertThat(b.ceiling(10_000)).isEqualTo(6 * 3_600_000L)
        repeat(200) { a ->
            val d = b.delayMillis(a + 1)
            assertThat(d).isAtLeast(b.ceiling(a + 1) / 2)
            assertThat(d).isAtMost(b.ceiling(a + 1))
        }
    }

    @Test fun backoffRespectsALongerRetryAfter() {
        val b = Backoff(1_000, 8_000, Random(2))
        assertThat(b.delayMillis(1, retryAfterMillis = 60_000)).isEqualTo(60_000)
        assertThat(b.delayMillis(4, retryAfterMillis = 10)).isAtLeast(4_000)
    }

    @Test fun jitterSpreadsPhonesComingBackOnline() {
        val delays = (1..50).map { Backoff(30_000, 3_600_000, Random(it)).delayMillis(4) }.toSet()
        assertThat(delays.size).isGreaterThan(40)
    }

    @Test fun retryPolicyRetriesTransientThenSucceeds() = runTest {
        val waits = mutableListOf<Long>()
        var calls = 0
        val r = RetryPolicy(maxAttempts = 3).run(sleep = { waits += it }) {
            calls++
            if (calls < 3) NetResult.Failed(FailureKind.CONNECTION_LOST) else NetResult.Ok("done")
        }
        assertThat(r).isEqualTo(NetResult.Ok("done"))
        assertThat(waits).hasSize(2)
    }

    @Test fun retryPolicyDoesNotSpinWhenOfflineOrBehindAPortal() = runTest {
        for (k in listOf(FailureKind.OFFLINE, FailureKind.CAPTIVE_PORTAL)) {
            var calls = 0
            val r = RetryPolicy().run(sleep = { error("must not wait") }) { calls++; NetResult.Failed(k) }
            assertThat(calls).isEqualTo(1)
            assertThat((r as NetResult.Failed).kind).isEqualTo(k)
        }
    }

    @Test fun retryPolicyStopsOnPermanentErrorsAndHandsLongWaitsToTheScheduler() = runTest {
        var calls = 0
        RetryPolicy().run(sleep = {}) { calls++; NetResult.Failed(FailureKind.CLIENT_ERROR, 400) }
        assertThat(calls).isEqualTo(1)
        calls = 0
        RetryPolicy().run(sleep = { error("must not wait an hour in-process") }) { calls++; NetResult.Failed(FailureKind.SERVER_BUSY, 429, retryAfterMillis = 3_600_000) }
        assertThat(calls).isEqualTo(1)
    }

    @Test fun clockOffsetLearnsFromServerAndIgnoresNonsense() {
        var local = 1_766_000_000_000L
        val c = ClockOffset { local }
        assertThat(c.learn(local + 7 * 60_000)).isTrue()
        assertThat(c.now()).isEqualTo(local + 7 * 60_000)
        local += 1_000
        assertThat(c.now()).isEqualTo(local + 7 * 60_000)
        assertThat(c.learn(null)).isFalse()
        assertThat(c.learn(5)).isFalse()
        assertThat(c.learn(local + 400L * 86_400_000)).isFalse()
        assertThat(c.offsetMillis).isEqualTo(7 * 60_000)
    }
}
