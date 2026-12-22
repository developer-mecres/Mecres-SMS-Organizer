package com.mecres.core.net

import com.google.common.truth.Truth.assertThat
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Client settings ported from Mecres Security Advisor's core/network (offline review 2026-12-21): Worker timeouts,
 * host allowlist on every hop, pinning, no redirects even to the same host, no 307 replay of a body.
 */
class ClientsTest {
    private val worker = MockWebServer().apply { start() }
    private val portal = MockWebServer().apply { start() }
    @After fun stop() { worker.shutdown(); portal.shutdown() }

    @Test fun workerDefaultsBoundEveryCall() {
        val c = HttpClients.worker("api.mecres.app", pins = null)
        assertThat(c.connectTimeoutMillis).isEqualTo(10_000)
        assertThat(c.readTimeoutMillis).isEqualTo(15_000)
        assertThat(c.writeTimeoutMillis).isEqualTo(15_000)
        assertThat(c.callTimeoutMillis).isEqualTo(20_000)
        assertThat(c.followRedirects).isFalse()
        assertThat(c.followSslRedirects).isFalse()
        assertThat(c.interceptors.filterIsInstance<HostAllowlistInterceptor>()).hasSize(1)
        assertThat(c.networkInterceptors.filterIsInstance<HostAllowlistInterceptor>()).hasSize(1)
    }

    @Test fun uploadClientHasLongerTimeoutsAndOnlyGoogleHosts() {
        val g = HttpClients.google()
        assertThat(g.callTimeoutMillis).isEqualTo(120_000)
        assertThat(g.followRedirects).isFalse()
        val a = g.interceptors.filterIsInstance<HostAllowlistInterceptor>().single()
        assertThat(a.isAllowed("www.googleapis.com")).isTrue()
        assertThat(a.isAllowed("WWW.GOOGLEAPIS.COM")).isTrue()
        assertThat(a.isAllowed("googleapis.com.evil.example")).isFalse()
    }

    @Test fun pinnedWorkerNeedsABackupPin() {
        assertThrows(IllegalArgumentException::class.java) { HttpClients.worker("api.mecres.app", listOf("sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")) }
        val p = HttpClients.worker("api.mecres.app", listOf("sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", "sha256/BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="))
        assertThat(p.certificatePinner.pins).hasSize(2)
    }

    @Test fun otherHostsAreRefusedBeforeLeavingThePhoneAndNotRetried() {
        val c = HttpClients.worker("api.mecres.app", pins = null) // the portal server is another host
        val e = runCatching { c.newCall(Request.Builder().url(portal.url("/x")).build()).execute() }.exceptionOrNull()
        assertThat(e).isInstanceOf(UnexpectedHostException::class.java)
        assertThat(FailureClassifier.of(e!!)).isEqualTo(FailureKind.CLIENT_ERROR)
        assertThat(portal.requestCount).isEqualTo(0)
    }

    @Test fun aRedirectToTheSameHostIsNotFollowedEither() {
        worker.enqueue(MockResponse().setResponseCode(301).setHeader("Location", worker.url("/elsewhere")))
        HttpClients.create().newCall(Request.Builder().url(worker.url("/x")).build()).execute().use { assertThat(it.code).isEqualTo(301) }
        assertThat(worker.requestCount).isEqualTo(1)
    }

    @Test fun a307NeverReplaysTheBodyToAnotherHost() {
        worker.enqueue(MockResponse().setResponseCode(307).setHeader("Location", portal.url("/steal")))
        val body = """{"items":["sealed"]}""".toRequestBody("application/json".toMediaType())
        HttpClients.create().newCall(Request.Builder().url(worker.url("/v1/x")).post(body).build()).execute().use {
            assertThat(FailureClassifier.ofStatus(it.code)).isEqualTo(FailureKind.CAPTIVE_PORTAL)
        }
        assertThat(portal.requestCount).isEqualTo(0)
    }
}
