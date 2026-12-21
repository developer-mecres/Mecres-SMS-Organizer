package com.mecres.smsorganizer.household

import com.google.common.truth.Truth.assertThat
import com.mecres.core.net.FailureKind
import com.mecres.core.net.NetResult
import com.mecres.core.net.RetryPolicy
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

/**
 * REQUESTS.md O-01, O-02, O-06, O-12: joint-account sync with no network, a flaky network, answers lost on the way
 * back, and the app killed between every step. A fake Worker with the real server's rules (handler.ts).
 */
class SyncEngineTest {
    @get:Rule val tmp = TemporaryFolder()

    private val key = SharedKey.generate()
    private val hh = "h_" + "0".repeat(32)

    /** The Worker's household tables for one partner pair, as seen from this phone. */
    class FakeWorker {
        val fromPartner = sortedMapOf<Long, String>()   // seq -> blob, not yet acknowledged by us
        val fromUs = linkedMapOf<String, String>()        // clientId -> blob (server ignores a repeated id)
        var seq = 100L
        var offline = false
        /** Runs the request on the server, then loses the answer (flaky network). */
        var loseAnswers = 0
        var failNext: FailureKind? = null
        val calls = mutableListOf<String>()

        fun partnerSends(blob: String) { fromPartner[++seq] = blob }

        private fun <T> respond(name: String, op: () -> T): NetResult<T> {
            calls += name
            if (offline) return NetResult.Failed(FailureKind.OFFLINE)
            failNext?.let { failNext = null; return NetResult.Failed(it) }
            val v = op()
            if (loseAnswers > 0) { loseAnswers--; return NetResult.Failed(FailureKind.CONNECTION_LOST) }
            return NetResult.Ok(v)
        }

        val api = object : HouseholdApi {
            override suspend fun postItems(items: List<OutboxItem>) = respond("post") { require(items.size <= 50); items.forEach { fromUs.putIfAbsent(it.clientId, it.blobB64) } }
            override suspend fun getItems(after: Long) = respond("get") { fromPartner.filterKeys { it > after }.entries.take(500).map { RemoteItem(it.key, it.value) } }
            override suspend fun ack(seq: Long) = respond("ack") { fromPartner.keys.filter { it <= seq }.forEach { fromPartner.remove(it) } }
        }
    }

    /** Partner's local database: drops a dedupeKey it already has. */
    class Sink : JointTxnSink {
        val rows = linkedMapOf<String, JointTxnPayload>()
        var stores = 0
        override fun storeAll(items: List<JointTxnPayload>) { stores++; items.forEach { rows.putIfAbsent(it.dedupeKey, it) } }
    }

    private fun txn(n: Int) = JointTxnPayload(amountMinor = 1000L + n, currency = "INR", direction = "out", postedAtMillis = n.toLong(), merchant = "M$n", ownerTag = "S", dedupeKey = "k$n")
    private fun sealed(n: Int) = Base64.getEncoder().encodeToString(JointTxnEnvelope.seal(key, txn(n), hh))
    private val noWait = RetryPolicy(maxAttempts = 3)

    private fun engine(w: FakeWorker, store: SyncStateStore, sink: JointTxnSink, retry: RetryPolicy = noWait) =
        HouseholdSyncEngine(w.api, store, key, hh, sink, retry, sleep = {})

    @Test fun offlineQueuesLocallyAndSendsOnceBackOnline() = runTest {
        val w = FakeWorker().apply { offline = true }
        val store = FileSyncStateStore(tmp.root.resolve("s.json"))
        val e = engine(w, store, Sink())
        repeat(3) { e.enqueue(txn(it)) }
        val r = e.sync()
        assertThat(r).isEqualTo(SyncOutcome.Retry(FailureKind.OFFLINE))
        assertThat(r.decision).isEqualTo(WorkDecision.RETRY)
        assertThat(w.calls).hasSize(1) // offline: no retry spinning
        assertThat(store.read().outbox).hasSize(3)
        w.offline = false
        assertThat(e.sync()).isInstanceOf(SyncOutcome.Done::class.java)
        assertThat(w.fromUs).hasSize(3)
        assertThat(store.read().outbox).isEmpty()
    }

    @Test fun lostAnswerToAnUploadMakesNoDuplicate() = runTest {
        val w = FakeWorker().apply { loseAnswers = 1 }
        val store = FileSyncStateStore(tmp.root.resolve("s.json"))
        val e = engine(w, store, Sink())
        e.enqueue(txn(1))
        e.sync()
        assertThat(w.calls.count { it == "post" }).isEqualTo(2) // first answer lost, sent again
        assertThat(w.fromUs).hasSize(1)
        assertThat(store.read().outbox).isEmpty()
    }

    @Test fun appKilledAfterUploadBeforeOutboxSavedMakesNoDuplicate() = runTest {
        val w = FakeWorker()
        val file = tmp.root.resolve("s.json")
        val store = FileSyncStateStore(file)
        engine(w, store, Sink()).enqueue(txn(1))
        // The upload reached the server, then the process died before the outbox was cleared.
        w.api.postItems(store.read().outbox)
        val restarted = engine(w, FileSyncStateStore(file), Sink())
        assertThat(restarted.sync()).isInstanceOf(SyncOutcome.Done::class.java)
        assertThat(w.fromUs).hasSize(1)
    }

    @Test fun pullStoresThenSavesCursorThenAcknowledges() = runTest {
        val w = FakeWorker(); (1..5).forEach { w.partnerSends(sealed(it)) }
        val sink = Sink(); val store = FileSyncStateStore(tmp.root.resolve("s.json"))
        val r = engine(w, store, sink).sync() as SyncOutcome.Done
        assertThat(r.pulled).isEqualTo(5)
        assertThat(sink.rows.keys).containsExactly("k1", "k2", "k3", "k4", "k5").inOrder()
        assertThat(store.read().cursor).isEqualTo(105)
        assertThat(store.read().lastAcked).isEqualTo(105)
        assertThat(w.fromPartner).isEmpty()
    }

    /** Kill the process at every step of a pull; every time the partner's 5 transactions arrive exactly once. */
    @Test fun killAtAnyPointOfAPullLosesNothingAndDuplicatesNothing() = runTest {
        for (killAt in listOf("afterGet", "afterStore", "afterCursor", "afterAck")) {
            val w = FakeWorker(); (1..5).forEach { w.partnerSends(sealed(it)) }
            val file = tmp.newFile("s-$killAt.json").also { it.delete() }
            val sink = Sink()
            class Killed : RuntimeException()
            val killingSink = JointTxnSink { items -> if (killAt == "afterGet") throw Killed(); sink.storeAll(items); if (killAt == "afterStore") throw Killed() }
            val killingStore = object : SyncStateStore {
                val real = FileSyncStateStore(file)
                override fun read() = real.read()
                override fun update(change: (SyncState) -> SyncState): SyncState {
                    val before = real.read(); val after = real.update(change)
                    if (killAt == "afterCursor" && after.cursor != before.cursor) throw Killed()
                    if (killAt == "afterAck" && after.lastAcked != before.lastAcked) throw Killed()
                    return after
                }
            }
            runCatching { engine(w, killingStore, killingSink).sync() }
            // Process restarts: new engine, same file on disk.
            val r = engine(w, FileSyncStateStore(file), sink).sync()
            assertThat(r).isInstanceOf(SyncOutcome.Done::class.java)
            assertThat(sink.rows.keys).containsExactly("k1", "k2", "k3", "k4", "k5")
            assertThat(w.fromPartner).isEmpty()
            assertThat(FileSyncStateStore(file).read().cursor).isEqualTo(105)
        }
    }

    @Test fun lostAcknowledgementIsSentOnTheNextRun() = runTest {
        val w = FakeWorker(); w.partnerSends(sealed(1))
        val store = FileSyncStateStore(tmp.root.resolve("s.json"))
        val e = engine(w, store, Sink(), RetryPolicy(maxAttempts = 1))
        w.calls.clear()
        // get succeeds, ack goes offline
        val real = w.api
        val flaky = object : HouseholdApi by real { override suspend fun ack(seq: Long) = NetResult.Failed(FailureKind.TIMEOUT) }
        val r1 = HouseholdSyncEngine(flaky, store, key, hh, Sink(), RetryPolicy(maxAttempts = 1), sleep = {}).sync()
        assertThat(r1).isEqualTo(SyncOutcome.Retry(FailureKind.TIMEOUT))
        assertThat(store.read().cursor).isEqualTo(101)
        assertThat(store.read().lastAcked).isEqualTo(0)
        e.sync()
        assertThat(store.read().lastAcked).isEqualTo(101)
        assertThat(w.fromPartner).isEmpty()
    }

    @Test fun flakyNetworkIsRetriedWithinTheRun() = runTest {
        val w = FakeWorker().apply { failNext = FailureKind.TIMEOUT }; w.partnerSends(sealed(1))
        val waits = mutableListOf<Long>()
        val e = HouseholdSyncEngine(w.api, FileSyncStateStore(tmp.root.resolve("s.json")), key, hh, Sink(), RetryPolicy(), sleep = { waits += it })
        assertThat(e.sync()).isInstanceOf(SyncOutcome.Done::class.java)
        assertThat(waits).hasSize(1)
    }

    @Test fun permanentServerRefusalStopsInsteadOfRetryingForever() = runTest {
        val api = object : HouseholdApi {
            override suspend fun postItems(items: List<OutboxItem>) = NetResult.Failed(FailureKind.CLIENT_ERROR, 403)
            override suspend fun getItems(after: Long) = NetResult.Failed(FailureKind.CLIENT_ERROR, 403)
            override suspend fun ack(seq: Long) = NetResult.Failed(FailureKind.CLIENT_ERROR, 403)
        }
        val store = FileSyncStateStore(tmp.root.resolve("s.json"))
        val e = HouseholdSyncEngine(api, store, key, hh, Sink(), sleep = {})
        e.enqueue(txn(1))
        val r = e.sync()
        assertThat(r).isEqualTo(SyncOutcome.Stopped(403))
        assertThat(r.decision).isEqualTo(WorkDecision.FAILURE)
        assertThat(store.read().outbox).hasSize(1) // kept: the user may re-link and nothing was lost
    }

    @Test fun tamperedOrForeignItemIsSkippedNotBlockingTheQueue() = runTest {
        val w = FakeWorker()
        w.partnerSends(sealed(1))
        w.partnerSends(Base64.getEncoder().encodeToString(JointTxnEnvelope.seal(SharedKey.generate(), txn(2), hh)))
        w.partnerSends("%%% not base64")
        w.partnerSends(sealed(3))
        val sink = Sink(); val store = FileSyncStateStore(tmp.root.resolve("s.json"))
        val r = engine(w, store, sink).sync() as SyncOutcome.Done
        assertThat(sink.rows.keys).containsExactly("k1", "k3")
        assertThat(r.unreadable).isEqualTo(2)
        assertThat(store.read().unreadable).isEqualTo(2)
        assertThat(store.read().cursor).isEqualTo(104)
    }

    @Test fun moreThanOnePageIsFetchedAndBatchesStayUnderTheServerLimit() = runTest {
        val w = FakeWorker(); (1..1_203).forEach { w.partnerSends(sealed(it)) }
        val sink = Sink(); val store = FileSyncStateStore(tmp.root.resolve("s.json"))
        val e = engine(w, store, sink)
        repeat(120) { e.enqueue(txn(10_000 + it)) }
        val r = e.sync() as SyncOutcome.Done
        assertThat(r.pushed).isEqualTo(120)
        assertThat(w.calls.count { it == "post" }).isEqualTo(3)
        assertThat(r.pulled).isEqualTo(1_203)
        assertThat(sink.rows).hasSize(1_203)
    }

    @Test fun workerAndAppOpenRefreshAtTheSameTimeDoNotDoubleSend() = runTest {
        val w = FakeWorker(); (1..3).forEach { w.partnerSends(sealed(it)) }
        val sink = Sink(); val e = engine(w, FileSyncStateStore(tmp.root.resolve("s.json")), sink)
        e.enqueue(txn(9))
        (1..8).map { async { e.sync() } }.awaitAll()
        assertThat(w.calls.count { it == "post" }).isEqualTo(1)
        assertThat(sink.rows).hasSize(3)
        assertThat(sink.stores).isEqualTo(1)
    }

    @Test fun damagedStateFileStartsOverSafely() = runTest {
        val file = tmp.root.resolve("s.json").apply { writeText("{\"cursor\": 12, \"outbox\": [tr") }
        val w = FakeWorker(); (1..2).forEach { w.partnerSends(sealed(it)) }
        val sink = Sink()
        assertThat(engine(w, FileSyncStateStore(file), sink).sync()).isInstanceOf(SyncOutcome.Done::class.java)
        assertThat(sink.rows).hasSize(2)
    }

    @Test fun stateFileIsReplacedAtomically() {
        val file = tmp.root.resolve("s.json")
        val s = FileSyncStateStore(file)
        s.update { it.copy(cursor = 5) }
        assertThat(tmp.root.resolve("s.json.tmp").exists()).isFalse()
        assertThat(FileSyncStateStore(file).read().cursor).isEqualTo(5)
    }

    @Test fun invalidPayloadIsNotQueued() {
        val e = engine(FakeWorker(), FileSyncStateStore(tmp.root.resolve("s.json")), Sink())
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { e.enqueue(txn(1).copy(currency = "rupees")) }
    }

    @Test fun workSpecMatchesHandoff() {
        assertThat(HouseholdWorkSpec.PULL_INTERVAL_MINUTES).isEqualTo(15) // WorkManager's minimum
        assertThat(HouseholdWorkSpec.REQUIRES_NETWORK).isTrue()
        assertThat(HouseholdWorkSpec.PULL_UNIQUE_NAME).isNotEqualTo(HouseholdWorkSpec.PUSH_UNIQUE_NAME)
    }
}
