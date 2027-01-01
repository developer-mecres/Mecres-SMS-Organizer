package com.mecres.smsorganizer.schedule

import com.mecres.core.common.ErrorReport
import com.mecres.core.common.SelfHealingLock
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Where the schedule is kept: one private, encrypted text. [write] replaces it whole, or throws and keeps the old one. */
interface ScheduleStore {
    fun read(): String?
    fun write(text: String)
}

/**
 * The scheduled texts and every change to them. Each change runs under one [SelfHealingLock] and is saved before it
 * is shown, so two alarms, a tap and a boot at the same moment cannot send a text twice or lose an edit, and a failed
 * save changes nothing. A stuck holder is cancelled by the lock (reported) so the schedule never stays locked.
 *
 * The engine never sends: [due] claims what is due and returns [Step]s; the caller hands each text to the phone's
 * sender and reports back with [handedOver] or [notHandedOver]. A claim cut off by the app stopping is settled by
 * [recoverStale] on the next start, checking the Sent box so nothing goes twice.
 */
class ScheduleEngine(
    private val store: ScheduleStore,
    private val clock: () -> Long,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val lock = SelfHealingLock("schedule", limitMillis = 20_000)
    private val state = MutableStateFlow<List<ScheduledMessage>>(emptyList())
    /** Every scheduled text, soonest first. */
    val items: StateFlow<List<ScheduledMessage>> = state
    @Volatile private var loaded = false

    /** Reads the saved schedule. Safe to call more than once; later calls keep what is in memory. */
    suspend fun load() = lock.withLock { ensureLoaded() }

    suspend fun schedule(request: NewSchedule): ScheduleResult = change { list ->
        val now = clock()
        val people = request.to.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val reason = when {
            people.isEmpty() -> ScheduleResult.NoRecipients
            request.body.isBlank() && request.attachment == null -> ScheduleResult.Empty
            request.body.length > ScheduleRules.MAX_BODY_CHARS -> ScheduleResult.TooLong
            ScheduleRules.check(request.at, now) != TimeCheck.OK -> ScheduleResult.Invalid(ScheduleRules.check(request.at, now))
            list.size + people.size > ScheduleRules.MAX_ITEMS -> ScheduleResult.TooMany
            else -> null
        }
        if (reason != null) return@change null to reason
        val batch = newId()
        val added = people.map { person ->
            ScheduledMessage(
                id = newId(), batchId = batch, address = person, batch = people, body = request.body.trim(), attachment = request.attachment,
                subId = request.subId, threadId = request.threadId, dueAt = request.at, createdAt = now, exact = request.exact,
            )
        }
        (list + added) to ScheduleResult.Scheduled(batch, added)
    } ?: ScheduleResult.SaveFailed

    /**
     * Claims what is due under [conditions] and returns what to do. Items that are not yet due, wait for the user, or
     * are being sent are left alone, so calling this again at once does nothing.
     */
    suspend fun due(conditions: Conditions): List<Step> = change { list ->
        val now = clock()
        val steps = mutableListOf<Step>()
        val notices = linkedMapOf<Pair<NoticeKind, String>, MutableList<ScheduledMessage>>()
        var changed = false
        val next = list.map { item ->
            if (item.dueAt > now || (item.state != ScheduleState.PENDING && item.state != ScheduleState.WAITING_SERVICE)) return@map item
            val updated = when {
                item.subId != null && !conditions.simPresent(item.subId) -> item.copy(state = ScheduleState.SIM_MISSING)
                item.state == ScheduleState.PENDING && ScheduleRules.late(item.lateByMillis(now), conditions.lateRule) == LateAction.ASK ->
                    item.copy(state = ScheduleState.LATE_ASK)
                !conditions.serviceUp(item.subId) ->
                    if (now - item.dueAt >= ScheduleRules.SERVICE_WAIT_MILLIS) item.copy(state = ScheduleState.FAILED, failReason = FailReason.NO_SERVICE)
                    else item.copy(state = ScheduleState.WAITING_SERVICE, waitingSince = item.waitingSince ?: now)
                else -> item.copy(state = ScheduleState.SENDING, claimedAt = now).also { steps += Step.Send(it) }
            }
            when (updated.state) {
                ScheduleState.SIM_MISSING -> NoticeKind.SIM_MISSING
                ScheduleState.LATE_ASK -> NoticeKind.LATE_ASK
                ScheduleState.FAILED -> NoticeKind.NOT_SENT_NO_SERVICE
                else -> null
            }?.let { notices.getOrPut(it to updated.batchId) { mutableListOf() } += updated }
            if (updated != item) changed = true
            updated
        }
        steps += notices.map { (key, items) -> Step.Notice(key.first, items) }
        (if (changed) next else null) to steps
    } ?: emptyList()

    /** The text reached the phone's sender (it is in the Sent box or Outbox now): it leaves the schedule. */
    suspend fun handedOver(id: String): ScheduledMessage? = change { list ->
        val item = list.firstOrNull { it.id == id && it.state == ScheduleState.SENDING } ?: return@change null to null
        list.filterNot { it.id == id } to item
    }

    /** The sender stored nothing (no default SMS role, an address it cannot text): Not sent, for the user to Retry. */
    suspend fun notHandedOver(id: String, reason: FailReason = FailReason.NOT_STORED): ScheduledMessage? = change { list ->
        val item = list.firstOrNull { it.id == id && it.state == ScheduleState.SENDING } ?: return@change null to null
        val failed = item.copy(state = ScheduleState.FAILED, failReason = reason, claimedAt = null)
        list.map { if (it.id == id) failed else it } to failed
    }

    /** Send now, Retry, or Send now on a late text. Returns the claimed items to hand to the sender. */
    suspend fun sendNow(ids: Collection<String>): List<ScheduledMessage> = change { list ->
        val now = clock()
        val claimed = mutableListOf<ScheduledMessage>()
        val next = list.map { item ->
            if (item.id in ids && item.editable) item.copy(state = ScheduleState.SENDING, claimedAt = now, failReason = null).also { claimed += it } else item
        }
        (if (claimed.isEmpty()) null else next) to claimed
    } ?: emptyList()

    /** Delete, or Don't send. Returns how many were removed. */
    suspend fun cancel(ids: Collection<String>): Int = change { list ->
        val gone = list.filter { it.id in ids && it.editable }
        (if (gone.isEmpty()) null else list - gone.toSet()) to gone.size
    } ?: 0

    suspend fun edit(ids: Collection<String>, body: String): Int {
        val text = body.trim()
        if (text.isEmpty() || text.length > ScheduleRules.MAX_BODY_CHARS) return 0
        return update(ids) { it.copy(body = text) }
    }

    suspend fun changeSim(ids: Collection<String>, subId: Int?): Int =
        update(ids) { it.copy(subId = subId, state = if (it.state == ScheduleState.SIM_MISSING) ScheduleState.PENDING else it.state) }

    /** Change time. A late, failed or SIM-missing text goes back to waiting for the new time. */
    suspend fun reschedule(ids: Collection<String>, at: Long): ScheduleResult = change { list ->
        val check = ScheduleRules.check(at, clock())
        if (check != TimeCheck.OK) return@change null to ScheduleResult.Invalid(check)
        val chosen = list.filter { it.id in ids }
        if (chosen.isEmpty()) return@change null to ScheduleResult.NotFound
        if (chosen.any { !it.editable }) return@change null to ScheduleResult.Busy
        val moved = chosen.map { it.copy(dueAt = at, state = ScheduleState.PENDING, waitingSince = null, failReason = null, claimedAt = null) }
        val byId = moved.associateBy { it.id }
        list.map { byId[it.id] ?: it } to ScheduleResult.Scheduled(moved.first().batchId, moved)
    } ?: ScheduleResult.SaveFailed

    /**
     * After a restart: a text claimed more than [ScheduleRules.STALE_SEND_MILLIS] ago never reported back. If
     * [alreadySent] finds it in the Sent box or Outbox (true) it is dropped; if it surely is not there (false) it goes
     * back to waiting (its time has passed, so the late rule decides at the next [due]); if it cannot tell (null) it
     * becomes Not sent, so the user decides and nothing goes twice. Returns how many were settled.
     */
    suspend fun recoverStale(alreadySent: (ScheduledMessage) -> Boolean?): Int = change { list ->
        val now = clock()
        var settled = 0
        val next = list.mapNotNull { item ->
            if (item.state != ScheduleState.SENDING || now - (item.claimedAt ?: 0) < ScheduleRules.STALE_SEND_MILLIS) return@mapNotNull item
            settled++
            when (alreadySent(item)) {
                true -> null
                false -> item.copy(state = ScheduleState.PENDING, claimedAt = null)
                null -> item.copy(state = ScheduleState.FAILED, failReason = FailReason.NOT_STORED, claimedAt = null)
            }
        }
        (if (settled == 0) null else next) to settled
    } ?: 0

    /** When the next alarm should fire, or null when nothing waits for a time. */
    fun nextWake(): Long? {
        val now = clock()
        return state.value.mapNotNull { item ->
            when (item.state) {
                ScheduleState.PENDING -> item.dueAt
                ScheduleState.WAITING_SERVICE -> minOf(now + ScheduleRules.SERVICE_RECHECK_MILLIS, item.dueAt + ScheduleRules.SERVICE_WAIT_MILLIS)
                else -> null
            }
        }.minOrNull()
    }

    private suspend fun update(ids: Collection<String>, transform: (ScheduledMessage) -> ScheduledMessage): Int = change { list ->
        var n = 0
        val next = list.map { if (it.id in ids && it.editable) { n++; transform(it) } else it }
        (if (n == 0) null else next) to n
    } ?: 0

    /**
     * Runs [block] on the current list under the lock. It returns the new list (null: unchanged) and a result. The new
     * list is saved first; when saving fails nothing changes and the result is null.
     */
    private suspend fun <R> change(block: (List<ScheduledMessage>) -> Pair<List<ScheduledMessage>?, R>): R? = lock.withLock {
        ensureLoaded()
        val (next, result) = block(state.value)
        if (next != null) {
            val sorted = next.sortedWith(compareBy({ it.dueAt }, { it.batchId }, { it.address }))
            val saved = withContext(io) {
                try { store.write(ScheduleCodec.encode(sorted)); true } catch (e: Exception) { ErrorReport.report("ScheduleEngine.save", e); false }
            }
            if (!saved) return@withLock null
            state.value = sorted
        }
        result
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        val text = withContext(io) { try { store.read() } catch (e: Exception) { ErrorReport.report("ScheduleEngine.load", e); null } }
        state.value = ScheduleCodec.decode(text).sortedWith(compareBy({ it.dueAt }, { it.batchId }, { it.address }))
        loaded = true
    }
}
