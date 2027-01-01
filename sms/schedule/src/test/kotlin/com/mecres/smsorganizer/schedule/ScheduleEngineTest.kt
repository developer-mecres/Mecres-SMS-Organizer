package com.mecres.smsorganizer.schedule

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.ErrorReport
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test

class ScheduleEngineTest {
    private class MemoryStore(var text: String? = null) : ScheduleStore {
        val writes = AtomicInteger()
        var failWrites = false
        override fun read(): String? = text
        override fun write(text: String) {
            if (failWrites) throw java.io.IOException("disk full")
            writes.incrementAndGet(); this.text = text
        }
    }

    private val t0 = 1_798_600_000_000L
    private var now = t0
    private val store = MemoryStore()
    private var ids = 0
    private fun engine(s: ScheduleStore = store) = ScheduleEngine(s, { now }, { "id${ids++}" }, Dispatchers.Unconfined)
    private val hour = 3_600_000L
    private val minute = 60_000L

    private fun ok(engine: ScheduleEngine, to: List<String> = listOf("+919800000001"), at: Long = t0 + hour, body: String = "Happy New Year", subId: Int? = 1) =
        runBlocking { engine.schedule(NewSchedule(to, body, at, subId, attachment = null, threadId = null, exact = true)) as ScheduleResult.Scheduled }

    private val up = Conditions(serviceUp = { true }, simPresent = { true }, lateRule = LateRule.SEND_IF_UNDER_HOUR)

    @After fun tearDown() { ErrorReport.setSink {} }

    @Test fun `several people become one item each, in one batch, saved`() = runTest {
        val e = engine()
        val r = ok(e, to = listOf("+919800000001", "+919800000002", "+919800000001", "+919800000003"))
        assertThat(r.items).hasSize(3)
        assertThat(r.items.map { it.batchId }.toSet()).containsExactly(r.batchId)
        assertThat(r.items.all { it.state == ScheduleState.PENDING }).isTrue()
        assertThat(r.items.first().batch).containsExactly("+919800000001", "+919800000002", "+919800000003").inOrder()
        val again = engine(MemoryStore(store.text)).also { it.load() }
        assertThat(again.items.value).isEqualTo(e.items.value)
    }

    @Test fun `refuses a time too soon or too far, an empty message, nobody, too long a text`() = runTest {
        val e = engine()
        fun req(to: List<String> = listOf("+1"), body: String = "hi", at: Long = t0 + hour, att: String? = null) = NewSchedule(to, body, at, null, att, null, true)
        assertThat(e.schedule(req(at = t0 + minute))).isEqualTo(ScheduleResult.Invalid(TimeCheck.TOO_SOON))
        assertThat(e.schedule(req(at = t0 + 400L * 24 * hour))).isEqualTo(ScheduleResult.Invalid(TimeCheck.TOO_FAR))
        assertThat(e.schedule(req(body = "  "))).isEqualTo(ScheduleResult.Empty)
        assertThat(e.schedule(req(body = " ", att = "/photo.jpg"))).isInstanceOf(ScheduleResult.Scheduled::class.java)
        assertThat(e.schedule(req(to = listOf(" ", "")))).isEqualTo(ScheduleResult.NoRecipients)
        assertThat(e.schedule(req(body = "x".repeat(ScheduleRules.MAX_BODY_CHARS + 1)))).isEqualTo(ScheduleResult.TooLong)
    }

    @Test fun `refuses past the cap on scheduled texts`() = runTest {
        val e = engine()
        val many = (1..ScheduleRules.MAX_ITEMS).map { "+91980000$it" }
        assertThat(e.schedule(NewSchedule(many, "hi", t0 + hour, null, null, null, true))).isInstanceOf(ScheduleResult.Scheduled::class.java)
        assertThat(e.schedule(NewSchedule(listOf("+1"), "hi", t0 + hour, null, null, null, true))).isEqualTo(ScheduleResult.TooMany)
    }

    @Test fun `nothing happens before the time, at the time it is claimed once and removed when handed over`() = runTest {
        val e = engine()
        val item = ok(e).items.single()
        now = t0 + hour - 1
        assertThat(e.due(up)).isEmpty()
        now = t0 + hour
        val steps = e.due(up)
        assertThat(steps).containsExactly(Step.Send(item.copy(state = ScheduleState.SENDING, claimedAt = now)))
        assertThat(e.due(up)).isEmpty() // already claimed
        assertThat(e.handedOver(item.id)?.id).isEqualTo(item.id)
        assertThat(e.items.value).isEmpty()
        assertThat(e.nextWake()).isNull()
    }

    @Test fun `no signal waits and sends when service is back within two hours`() = runTest {
        val e = engine()
        val item = ok(e).items.single()
        now = t0 + hour
        val down = up.copy(serviceUp = { false })
        assertThat(e.due(down)).isEmpty()
        assertThat(e.items.value.single().state).isEqualTo(ScheduleState.WAITING_SERVICE)
        assertThat(e.nextWake()).isEqualTo(now + ScheduleRules.SERVICE_RECHECK_MILLIS)
        now += 90 * minute
        val steps = e.due(up)
        assertThat(steps.single()).isInstanceOf(Step.Send::class.java)
        assertThat((steps.single() as Step.Send).item.lateByMillis(now)).isEqualTo(90 * minute)
        assertThat(item.id).isEqualTo((steps.single() as Step.Send).item.id)
    }

    @Test fun `no signal for two hours fails with a notice, and Retry claims it`() = runTest {
        val e = engine()
        val item = ok(e).items.single()
        val down = up.copy(serviceUp = { false })
        now = t0 + hour; e.due(down)
        now = t0 + hour + ScheduleRules.SERVICE_WAIT_MILLIS - 1
        assertThat(e.nextWake()).isEqualTo(t0 + hour + ScheduleRules.SERVICE_WAIT_MILLIS)
        assertThat(e.due(down)).isEmpty()
        now = t0 + hour + ScheduleRules.SERVICE_WAIT_MILLIS
        val steps = e.due(down)
        assertThat(steps).containsExactly(Step.Notice(NoticeKind.NOT_SENT_NO_SERVICE, listOf(e.items.value.single())))
        assertThat(e.items.value.single().state).isEqualTo(ScheduleState.FAILED)
        assertThat(e.nextWake()).isNull()
        assertThat(e.sendNow(listOf(item.id)).map { it.id }).containsExactly(item.id)
        assertThat(e.items.value.single().state).isEqualTo(ScheduleState.SENDING)
    }

    @Test fun `phone was off - under an hour late it sends, over an hour it asks first`() = runTest {
        val e = engine()
        val a = ok(e, at = t0 + hour).items.single()
        val b = ok(e, to = listOf("+919800000009"), at = t0 + 2 * hour).items.single()
        now = t0 + 3 * hour + 30 * minute // a is 2.5 h late, b 1.5 h late
        val steps = e.due(up)
        assertThat(steps).containsExactly(Step.Notice(NoticeKind.LATE_ASK, listOf(e.items.value.first { it.id == a.id })),
            Step.Notice(NoticeKind.LATE_ASK, listOf(e.items.value.first { it.id == b.id })))
        now = t0
        val e2 = engine(MemoryStore()).also { ok(it, at = t0 + 2 * hour) }
        now = t0 + 2 * hour + 30 * minute
        assertThat(e2.due(up).single()).isInstanceOf(Step.Send::class.java)
    }

    @Test fun `a late item waits for an answer - no wake, no send, Don't send removes it`() = runTest {
        val e = engine()
        val a = ok(e).items.single()
        now = t0 + 4 * hour
        e.due(up)
        assertThat(e.due(up)).isEmpty()
        assertThat(e.nextWake()).isNull()
        assertThat(e.cancel(listOf(a.id))).isEqualTo(1)
        assertThat(e.items.value).isEmpty()
    }

    @Test fun `always ask asks even twenty minutes late, always send never asks`() = runTest {
        val e = engine()
        ok(e)
        now = t0 + hour + 20 * minute
        assertThat(e.due(up.copy(lateRule = LateRule.ALWAYS_ASK)).single()).isInstanceOf(Step.Notice::class.java)
        now = t0
        val e2 = engine(MemoryStore()).also { ok(it) }
        now = t0 + 30 * hour
        assertThat(e2.due(up.copy(lateRule = LateRule.ALWAYS_SEND)).single()).isInstanceOf(Step.Send::class.java)
    }

    @Test fun `several items late at once give one notice for the batch`() = runTest {
        val e = engine()
        ok(e, to = listOf("+1", "+2", "+3"))
        now = t0 + 5 * hour
        val steps = e.due(up)
        assertThat(steps).hasSize(1)
        assertThat((steps.single() as Step.Notice).items).hasSize(3)
    }

    @Test fun `missing SIM asks, changing the SIM puts it back to waiting for its time`() = runTest {
        val e = engine()
        val a = ok(e, subId = 2).items.single()
        now = t0 + hour
        val steps = e.due(up.copy(simPresent = { it != 2 }))
        assertThat((steps.single() as Step.Notice).kind).isEqualTo(NoticeKind.SIM_MISSING)
        assertThat(e.due(up.copy(simPresent = { it != 2 }))).isEmpty()
        assertThat(e.changeSim(listOf(a.id), 1)).isEqualTo(1)
        val send = e.due(up).single() as Step.Send
        assertThat(send.item.subId).isEqualTo(1)
    }

    @Test fun `no SIM chosen (system default) is never missing`() = runTest {
        val e = engine()
        ok(e, subId = null)
        now = t0 + hour
        assertThat(e.due(up.copy(simPresent = { it == null })).single()).isInstanceOf(Step.Send::class.java)
    }

    @Test fun `one person in a batch fails, the others are sent`() = runTest {
        val e = engine()
        val r = ok(e, to = listOf("+1", "+2", "+3"))
        now = t0 + hour
        val sends = e.due(up).filterIsInstance<Step.Send>()
        assertThat(sends).hasSize(3)
        e.handedOver(sends[0].item.id); e.handedOver(sends[1].item.id)
        e.notHandedOver(sends[2].item.id)
        assertThat(e.items.value.map { it.id to it.state }).containsExactly(sends[2].item.id to ScheduleState.FAILED)
        assertThat(e.items.value.single().batchId).isEqualTo(r.batchId)
    }

    @Test fun `edit, move, change SIM and delete leave a text that is being sent alone`() = runTest {
        val e = engine()
        val a = ok(e).items.single()
        now = t0 + hour
        e.due(up)
        assertThat(e.edit(listOf(a.id), "changed")).isEqualTo(0)
        assertThat(e.reschedule(listOf(a.id), now + hour)).isEqualTo(ScheduleResult.Busy)
        assertThat(e.changeSim(listOf(a.id), 2)).isEqualTo(0)
        assertThat(e.cancel(listOf(a.id))).isEqualTo(0)
        assertThat(e.sendNow(listOf(a.id))).isEmpty()
        assertThat(e.items.value.single().body).isEqualTo("Happy New Year")
    }

    @Test fun `edit and move change only the chosen person of a batch`() = runTest {
        val e = engine()
        val r = ok(e, to = listOf("+1", "+2"))
        val first = r.items[0]
        assertThat(e.edit(listOf(first.id), "Only for you")).isEqualTo(1)
        assertThat(e.reschedule(listOf(first.id), t0 + 3 * hour)).isInstanceOf(ScheduleResult.Scheduled::class.java)
        val (one, two) = e.items.value.sortedBy { it.address }
        assertThat(one.body).isEqualTo("Only for you"); assertThat(one.dueAt).isEqualTo(t0 + 3 * hour)
        assertThat(two.body).isEqualTo("Happy New Year"); assertThat(two.dueAt).isEqualTo(t0 + hour)
    }

    @Test fun `move checks the new time and puts a failed or late text back to waiting`() = runTest {
        val e = engine()
        val a = ok(e).items.single()
        now = t0 + 4 * hour
        e.due(up) // late, asks
        assertThat(e.reschedule(listOf(a.id), now)).isEqualTo(ScheduleResult.Invalid(TimeCheck.TOO_SOON))
        assertThat(e.reschedule(listOf(a.id), now + hour)).isInstanceOf(ScheduleResult.Scheduled::class.java)
        assertThat(e.items.value.single().state).isEqualTo(ScheduleState.PENDING)
        assertThat(e.nextWake()).isEqualTo(now + hour)
    }

    @Test fun `editing to an empty text is refused`() = runTest {
        val e = engine()
        val a = ok(e).items.single()
        assertThat(e.edit(listOf(a.id), "   ")).isEqualTo(0)
        assertThat(e.edit(listOf(a.id), "x".repeat(ScheduleRules.MAX_BODY_CHARS + 1))).isEqualTo(0)
    }

    @Test fun `send now on a pending text claims it`() = runTest {
        val e = engine()
        val a = ok(e).items.single()
        assertThat(e.sendNow(listOf(a.id)).single().state).isEqualTo(ScheduleState.SENDING)
        assertThat(e.sendNow(listOf(a.id))).isEmpty()
    }

    @Test fun `after a crash mid-send - a text already in the Sent box is dropped, else it goes back`() = runTest {
        val e = engine()
        val r = ok(e, to = listOf("+1", "+2"))
        now = t0 + hour
        e.due(up)
        val restarted = engine(MemoryStore(store.text)).also { it.load() }
        now += ScheduleRules.STALE_SEND_MILLIS - 1
        assertThat(restarted.recoverStale { true }).isEqualTo(0) // not stale yet
        now += 1
        assertThat(restarted.recoverStale { it.address == "+1" }).isEqualTo(2)
        assertThat(restarted.items.value.map { it.address to it.state }).containsExactly("+2" to ScheduleState.PENDING)
        assertThat(r.items).hasSize(2)
    }

    @Test fun `after a crash, a text that cannot be checked becomes Not sent rather than going twice`() = runTest {
        val e = engine()
        ok(e)
        now = t0 + hour
        e.due(up)
        now += ScheduleRules.STALE_SEND_MILLIS
        assertThat(e.recoverStale { null }).isEqualTo(1)
        assertThat(e.items.value.single().state).isEqualTo(ScheduleState.FAILED)
        assertThat(e.items.value.single().failReason).isEqualTo(FailReason.NOT_STORED)
    }

    @Test fun `next wake is the earliest pending time`() = runTest {
        val e = engine()
        ok(e, at = t0 + 3 * hour); ok(e, to = listOf("+2"), at = t0 + 2 * hour)
        assertThat(e.nextWake()).isEqualTo(t0 + 2 * hour)
    }

    @Test fun `a failed save changes nothing and says so`() = runTest {
        val s = MemoryStore()
        val e = engine(s)
        val a = ok(e).items.single()
        s.failWrites = true
        val caught = CopyOnWriteArrayList<String>()
        ErrorReport.setSink { caught.add(it.where) }
        assertThat(e.schedule(NewSchedule(listOf("+2"), "hi", t0 + hour, null, null, null, true))).isEqualTo(ScheduleResult.SaveFailed)
        assertThat(e.cancel(listOf(a.id))).isEqualTo(0)
        assertThat(e.items.value.map { it.id }).containsExactly(a.id)
        assertThat(caught).contains("ScheduleEngine.save")
    }

    @Test fun `a damaged file loads as empty and is reported, a damaged entry is skipped`() = runTest {
        val caught = CopyOnWriteArrayList<String>()
        ErrorReport.setSink { caught.add(it.where) }
        val bad = engine(MemoryStore("{not json")).also { it.load() }
        assertThat(bad.items.value).isEmpty()
        assertThat(caught).contains("ScheduleCodec.decode")
        val good = engine().also { ok(it) }
        val mixed = store.text!!.replaceFirst("[", "[{\"id\":5},{\"id\":\"x\",\"state\":\"FROM_THE_FUTURE\"},")
        val e = engine(MemoryStore(mixed)).also { it.load() }
        assertThat(e.items.value).isEqualTo(good.items.value)
    }

    @Test fun `nothing changed means nothing written`() = runTest {
        val e = engine()
        ok(e)
        val before = store.writes.get()
        repeat(20) { e.due(up) }
        assertThat(store.writes.get()).isEqualTo(before)
    }

    @Test fun `many callers at once claim each text exactly once`() = runBlocking {
        val e = ScheduleEngine(store, { now }, { "id${ids++}" }, Dispatchers.Default)
        ok(e, to = (1..50).map { "+9198$it" })
        now = t0 + hour
        val sends = (1..64).map { async(Dispatchers.Default) { e.due(up) } }.awaitAll().flatten().filterIsInstance<Step.Send>()
        assertThat(sends.map { it.item.id }.toSet()).hasSize(50)
        assertThat(sends).hasSize(50)
        val handed = sends.map { async(Dispatchers.Default) { e.handedOver(it.item.id) } }.awaitAll()
        assertThat(handed.filterNotNull()).hasSize(50)
        assertThat(e.items.value).isEmpty()
    }

    @Test fun `a full list is checked fast`() = runTest {
        val e = engine()
        e.schedule(NewSchedule((1..ScheduleRules.MAX_ITEMS).map { "+9198$it" }, "hi", t0 + hour, null, null, null, true))
        val start = System.nanoTime()
        repeat(100) { e.due(up); e.nextWake() }
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_000)
    }
}
