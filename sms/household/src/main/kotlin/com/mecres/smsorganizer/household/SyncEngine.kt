package com.mecres.smsorganizer.household

import com.mecres.core.net.FailureKind
import com.mecres.core.net.NetResult
import com.mecres.core.net.RetryPolicy
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.GeneralSecurityException
import java.util.Base64
import java.util.UUID

/** One sealed joint transaction waiting to be uploaded. [clientId] makes the upload idempotent on the server. */
@Serializable
data class OutboxItem(val clientId: String, val blobB64: String)

data class RemoteItem(val seq: Long, val blobB64: String)

/** The Cloudflare Worker household API (handoff 15). Implementations never throw for network problems. */
interface HouseholdApi {
    suspend fun postItems(items: List<OutboxItem>): NetResult<Unit>
    suspend fun getItems(after: Long): NetResult<List<RemoteItem>>
    suspend fun ack(seq: Long): NetResult<Unit>
}

/** Partner transactions arrive here. Must ignore a payload whose dedupeKey it already has (a pull can repeat). */
fun interface JointTxnSink { fun storeAll(items: List<JointTxnPayload>) }

/**
 * What survives the app being killed and the phone restarting: pull cursor, last acknowledged seq, outbox.
 * Every change is written to disk before the call returns.
 */
interface SyncStateStore {
    fun read(): SyncState
    fun update(change: (SyncState) -> SyncState): SyncState
}

@Serializable
data class SyncState(
    val cursor: Long = 0,
    val lastAcked: Long = 0,
    val outbox: List<OutboxItem> = emptyList(),
    /** Items that could not be opened (wrong key or tampered). Counted, skipped, never retried forever. */
    val unreadable: Long = 0,
)

/**
 * JSON file, replaced atomically (write to a temp file, fsync, rename), so a kill or power loss mid-write leaves the
 * old state or the new state, never half of one. A damaged file reads as "nothing synced yet": the next pull
 * fetches again and the sink drops what it already has.
 */
class FileSyncStateStore(private val file: File) : SyncStateStore {
    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized override fun read(): SyncState =
        runCatching { if (file.exists()) json.decodeFromString(SyncState.serializer(), file.readText()) else null }.getOrNull() ?: SyncState()

    @Synchronized override fun update(change: (SyncState) -> SyncState): SyncState {
        val next = change(read())
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        java.io.FileOutputStream(tmp).use { out ->
            out.write(json.encodeToString(SyncState.serializer(), next).toByteArray())
            out.fd.sync()
        }
        if (!tmp.renameTo(file)) { file.delete(); check(tmp.renameTo(file)) { "could not save sync state" } }
        return next
    }
}

/** How a WorkManager worker should end: success, retry (WorkManager's own backoff) or failure. */
enum class WorkDecision { SUCCESS, RETRY, FAILURE }

sealed interface SyncOutcome {
    val decision: WorkDecision
    data class Done(val pushed: Int, val pulled: Int, val unreadable: Int) : SyncOutcome { override val decision = WorkDecision.SUCCESS }
    data class Retry(val kind: FailureKind) : SyncOutcome { override val decision = WorkDecision.RETRY }
    /** A request the server will never accept (for example the household was deleted). Needs the user, not a retry. */
    data class Stopped(val httpStatus: Int?) : SyncOutcome { override val decision = WorkDecision.FAILURE }
}

/**
 * Household push + pull (handoff 15), safe on a flaky network and across app kills (REQUESTS.md O-06, O-12).
 *
 * Order of every pull page: fetch -> decrypt -> store in the sink -> save cursor -> acknowledge. A kill between
 * any two steps loses nothing: before the cursor is saved the page is fetched again and the sink drops repeats;
 * after it, only the acknowledgement is repeated. The server keeps rows until acknowledged (max 30 days).
 *
 * Push: an item stays in the outbox until the server answered 2xx; the server ignores a clientId it already has,
 * so a request whose answer was lost can be sent again without making a duplicate.
 *
 * One sync at a time per engine (the 15-minute worker and the app-open refresh can overlap).
 */
class HouseholdSyncEngine(
    private val api: HouseholdApi,
    private val store: SyncStateStore,
    private val key: SharedKey,
    private val householdId: String,
    private val sink: JointTxnSink,
    private val retry: RetryPolicy = RetryPolicy(),
    private val sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
) {
    private val mutex = Mutex()

    /** Seals and queues a new joint transaction. Saved to disk before it returns, so it is never lost offline. */
    fun enqueue(payload: JointTxnPayload): OutboxItem {
        require(payload.isValid()) { "invalid joint transaction" }
        val item = OutboxItem(UUID.randomUUID().toString(), B64E.encodeToString(JointTxnEnvelope.seal(key, payload, householdId)))
        store.update { it.copy(outbox = it.outbox + item) }
        return item
    }

    /** Cancellation (WorkManager lost its constraints) just stops: the state on disk is consistent at every step. */
    suspend fun sync(): SyncOutcome = mutex.withLock {
        val (pushed, failed) = push()
        if (failed != null) return@withLock failed
        when (val r = pull()) { is SyncOutcome.Done -> r.copy(pushed = pushed); else -> r }
    }

    private suspend fun push(): Pair<Int, SyncOutcome?> {
        var pushed = 0
        while (true) {
            val batch = store.read().outbox.take(MAX_BATCH)
            if (batch.isEmpty()) return pushed to null
            when (val r = retry.run(sleep) { api.postItems(batch) }) {
                is NetResult.Ok -> {
                    val sent = batch.map { it.clientId }.toSet()
                    store.update { s -> s.copy(outbox = s.outbox.filterNot { it.clientId in sent }) }
                    pushed += batch.size
                }
                is NetResult.Failed -> return pushed to outcomeOf(r)
            }
        }
    }

    private suspend fun pull(): SyncOutcome {
        var pulled = 0; var unreadable = 0
        var state = store.read()
        // A previous run saved the cursor but was killed (or lost the network) before the acknowledgement.
        if (state.cursor > state.lastAcked) { ack(state.cursor)?.let { return it } }
        for (page in 0 until MAX_PAGES) {
            state = store.read()
            val items = when (val r = retry.run(sleep) { api.getItems(state.cursor) }) {
                is NetResult.Ok -> r.value
                is NetResult.Failed -> return outcomeOf(r)
            }
            val fresh = items.filter { it.seq > state.cursor }.sortedBy { it.seq }
            if (fresh.isEmpty()) return SyncOutcome.Done(0, pulled, unreadable)
            val opened = ArrayList<JointTxnPayload>(fresh.size)
            var bad = 0
            for (it in fresh) {
                val blob = runCatching { Base64.getDecoder().decode(it.blobB64) }.getOrNull()
                val p = blob?.let { b -> try { JointTxnEnvelope.open(key, b, householdId) } catch (e: GeneralSecurityException) { null } }
                if (p == null) bad++ else opened += p
            }
            sink.storeAll(opened)
            val maxSeq = fresh.last().seq
            store.update { it.copy(cursor = maxOf(it.cursor, maxSeq), unreadable = it.unreadable + bad) }
            pulled += opened.size; unreadable += bad
            ack(maxSeq)?.let { return it }
            if (items.size < PAGE_SIZE) return SyncOutcome.Done(0, pulled, unreadable)
        }
        return SyncOutcome.Done(0, pulled, unreadable) // more next run; the cursor is saved
    }

    /** Returns null when acknowledged. A failed acknowledgement is retried on the next run (cursor > lastAcked). */
    private suspend fun ack(seq: Long): SyncOutcome? = when (val r = retry.run(sleep) { api.ack(seq) }) {
        is NetResult.Ok -> { store.update { it.copy(lastAcked = maxOf(it.lastAcked, seq)) }; null }
        is NetResult.Failed -> outcomeOf(r)
    }

    private fun outcomeOf(f: NetResult.Failed): SyncOutcome = if (f.kind.transient) SyncOutcome.Retry(f.kind) else SyncOutcome.Stopped(f.httpStatus)

    companion object {
        /** Worker's MAX_ITEMS_PER_POST. */
        const val MAX_BATCH = 50
        /** Worker's LIMIT on GET items. */
        const val PAGE_SIZE = 500
        /** At most 10,000 items per run, so one run cannot keep the phone awake for long. */
        const val MAX_PAGES = 20
        private val B64E = Base64.getEncoder()
    }
}

/**
 * WorkManager settings for the household workers (handoff 17). The Android worker classes read these, so the
 * values are tested here. Unique periodic work with KEEP: an app restart does not add a second chain; WorkManager
 * keeps the chain in its own database across app kill and phone restart.
 */
object HouseholdWorkSpec {
    const val PULL_UNIQUE_NAME = "household-pull"
    const val PUSH_UNIQUE_NAME = "household-push"
    const val PULL_INTERVAL_MINUTES = 15L
    const val BACKOFF_INITIAL_SECONDS = 30L
    const val REQUIRES_NETWORK = true
}
