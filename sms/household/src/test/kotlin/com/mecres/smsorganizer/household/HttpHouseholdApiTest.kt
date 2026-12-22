package com.mecres.smsorganizer.household

import com.google.common.truth.Truth.assertThat
import com.google.crypto.tink.subtle.Ed25519Verify
import com.mecres.core.net.ClockOffset
import com.mecres.core.net.FailureKind
import com.mecres.core.net.HttpClients
import com.mecres.core.net.NetResult
import com.mecres.core.net.RetryPolicy
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64
import java.util.concurrent.TimeUnit

/** REQUESTS.md O-01 to O-05 against a real HTTP stack: the household client on a bad network. */
class HttpHouseholdApiTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer().apply { start() }
    @After fun stop() = server.shutdown()

    private val device = DeviceSigningKey.generate()
    private val hh = "h_" + "a".repeat(32)
    private var localNow = 1_766_163_420_000L
    private val clock = ClockOffset { localNow }
    private val client = HttpClients.create().newBuilder().readTimeout(500, TimeUnit.MILLISECONDS).build()
    private val api = HttpHouseholdApi(client, server.url("/"), "dev_1", hh, RequestSigner(device), clock)

    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test fun requestsAreSignedOverPathQueryTimeAndBody() = runTest {
        server.enqueue(json("""{"items":[]}"""))
        server.enqueue(json("""{"ok":true}""", 201))
        api.getItems(after = 7)
        api.postItems(listOf(OutboxItem("c0ffee00-0001", "AAEC")))
        val get = server.takeRequest(); val post = server.takeRequest()
        assertThat(get.path).isEqualTo("/v1/household/$hh/items?after=7")
        val body = post.body.readUtf8()
        assertThat(body).isEqualTo("""{"items":[{"id":"c0ffee00-0001","blob":"AAEC"}]}""")
        for ((req, path, raw) in listOf(Triple(get, "/v1/household/$hh/items?after=7", ""), Triple(post, "/v1/household/$hh/items", body))) {
            val ts = req.getHeader("x-timestamp")!!.toLong()
            assertThat(ts).isEqualTo(localNow)
            val canonical = RequestSigner.canonical(req.method!!, path, ts, raw.toByteArray())
            Ed25519Verify(device.publicKey).verify(Base64.getDecoder().decode(req.getHeader("x-signature")), canonical.toByteArray())
        }
    }

    @Test fun parsesItems() = runTest {
        server.enqueue(json("""{"items":[{"seq":5,"blob":"AAEC","created_at":1},{"seq":6,"blob":"AwQF","created_at":2}]}"""))
        assertThat(api.getItems(0)).isEqualTo(NetResult.Ok(listOf(RemoteItem(5, "AAEC"), RemoteItem(6, "AwQF"))))
    }

    @Test fun captivePortalPagesAreNeverTakenAsData() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>Hotel Wi-Fi: accept terms</html>"))
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://captive.example/"))
        server.enqueue(MockResponse().setResponseCode(511))
        server.enqueue(json("<html>lies about its type</html>"))
        repeat(4) { assertThat((api.getItems(0) as NetResult.Failed).kind).isEqualTo(FailureKind.CAPTIVE_PORTAL) }
    }

    @Test fun malformedJsonFromOurServerIsAProtocolError() = runTest {
        server.enqueue(json("""{"items":[{"seq":"x"}]}"""))
        assertThat((api.getItems(0) as NetResult.Failed).kind).isEqualTo(FailureKind.PROTOCOL)
    }

    @Test fun timeoutsAndDropsBecomeRetryableFailures() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertThat((api.getItems(0) as NetResult.Failed).kind).isEqualTo(FailureKind.TIMEOUT)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertThat((api.getItems(0) as NetResult.Failed).kind.transient).isTrue()
        server.enqueue(json("""{"items":[{"seq":1,"blob":"${"A".repeat(40_000)}"}]}""").setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        assertThat((api.getItems(0) as NetResult.Failed).kind).isEqualTo(FailureKind.CONNECTION_LOST)
    }

    @Test fun serverBusyCarriesRetryAfter() = runTest {
        server.enqueue(json("""{"error":"rate_limited"}""", 429).setHeader("Retry-After", "30"))
        val f = api.getItems(0) as NetResult.Failed
        assertThat(f.kind).isEqualTo(FailureKind.SERVER_BUSY)
        assertThat(f.retryAfterMillis).isEqualTo(30_000)
    }

    @Test fun phoneClockDriftedWhileOfflineIsCorrectedAndTheRetryWorks() = runTest {
        val serverTime = localNow + 20 * 60_000
        server.enqueue(json("""{"error":"stale"}""", 401).setHeader("x-server-time", serverTime.toString()))
        server.enqueue(json("""{"items":[]}"""))
        val r = RetryPolicy().run(sleep = {}) { api.getItems(0) }
        assertThat(r).isEqualTo(NetResult.Ok(emptyList<RemoteItem>()))
        server.takeRequest()
        assertThat(server.takeRequest().getHeader("x-timestamp")!!.toLong()).isEqualTo(serverTime)
    }

    @Test fun otherUnauthorizedAnswersAreNotRetried() = runTest {
        server.enqueue(json("""{"error":"bad_signature"}""", 401))
        assertThat((api.getItems(0) as NetResult.Failed).kind).isEqualTo(FailureKind.CLIENT_ERROR)
        server.enqueue(json("""{"error":"stale"}""", 401)) // no server time: cannot fix, do not loop
        assertThat((api.getItems(0) as NetResult.Failed).kind).isEqualTo(FailureKind.CLIENT_ERROR)
        server.enqueue(json("""{"error":"forbidden"}""", 403))
        assertThat((api.getItems(0) as NetResult.Failed).kind.transient).isFalse()
    }

    @Test fun replayAnswerMeansResendWithANewSignature() = runTest {
        server.enqueue(json("""{"error":"replay"}""", 401))
        assertThat((api.postItems(listOf(OutboxItem("c0ffee00-0001", "AAEC"))) as NetResult.Failed).kind.transient).isTrue()
    }

    @Test fun engineOverHttpRecoversFromAFlakyHalfHour() = runTest {
        val key = SharedKey.generate()
        val blob = Base64.getEncoder().encodeToString(JointTxnEnvelope.seal(key, JointTxnPayload(500, "INR", "in", 1, null, "S", "k1"), hh))
        // The upload's answer is cut off mid-body (lost answer), then resent. A refused connection is "offline" and
        // is left to WorkManager instead (on Linux CI DISCONNECT_AT_START can surface as a refused connection).
        server.enqueue(json("""{"ok":true,"pad":"${"x".repeat(50_000)}"}""", 201).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        server.enqueue(json("""{"ok":true}""", 201))
        server.enqueue(json("""{"items":[{"seq":9,"blob":"$blob"}]}"""))
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(json("""{"ok":true}"""))
        val got = mutableListOf<JointTxnPayload>()
        val store = FileSyncStateStore(tmp.root.resolve("s.json"))
        val e = HouseholdSyncEngine(api, store, key, hh, { got += it }, RetryPolicy(), sleep = {})
        e.enqueue(JointTxnPayload(700, "INR", "out", 2, "Shop", "A", "k2"))
        assertThat(e.sync()).isInstanceOf(SyncOutcome.Done::class.java)
        assertThat(got.map { it.dedupeKey }).containsExactly("k1")
        assertThat(store.read()).isEqualTo(SyncState(cursor = 9, lastAcked = 9))
    }

    @Test fun networkCallsNeverRunOnTheCallingThread() = runTest {
        server.enqueue(json("""{"items":[]}"""))
        val caller = Thread.currentThread()
        var callThread: Thread? = null
        val spy = HttpHouseholdApi(client.newBuilder().addInterceptor { callThread = Thread.currentThread(); it.proceed(it.request()) }.build(),
            server.url("/"), "dev_1", hh, RequestSigner(device), clock)
        spy.getItems(0)
        assertThat(callThread).isNotSameInstanceAs(caller)
    }
}
