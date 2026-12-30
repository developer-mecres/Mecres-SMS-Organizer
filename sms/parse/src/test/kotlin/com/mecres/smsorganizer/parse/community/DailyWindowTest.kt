package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test

/** Once a day, at a time of day each phone picks at random (Arif, 29 Dec 2026). */
class DailyWindowTest {
    private val day = DailyWindow.DAY

    @Test fun eachPhoneKeepsOneRandomTimeOfDay() {
        val kv = MemoryKeyValue()
        val first = DailyWindow.offsetOf(kv, Random(1))
        assertThat(first).isAtLeast(0L)
        assertThat(first).isLessThan(day)
        assertThat(DailyWindow.offsetOf(kv, Random(2))).isEqualTo(first) // kept, also after a restart
    }

    @Test fun phonesPickDifferentTimes() {
        val offsets = (1..50).map { DailyWindow.offsetOf(MemoryKeyValue(), Random(it.toLong())) }.toSet()
        assertThat(offsets.size).isGreaterThan(45)
    }

    @Test fun aDamagedOrOutOfRangeTimeIsPickedAgain() {
        for (bad in listOf("x", "-1", day.toString(), "")) {
            val kv = MemoryKeyValue().apply { put("daily_offset", bad) }
            val o = DailyWindow.offsetOf(kv, Random(3))
            assertThat(o).isAtLeast(0L)
            assertThat(o).isLessThan(day)
        }
    }

    @Test fun theNextRunIsWithinADayAndAtThePhonesTime() {
        val offset = 5 * 3_600_000L + 17 * 60_000L
        for (now in listOf(0L, 1L, offset - 1, offset, offset + 1, 1_800_000_000_000L, 1_800_000_000_000L + day - 7)) {
            val next = DailyWindow.nextRun(now, offset)
            assertThat(next).isGreaterThan(now)
            assertThat(next).isAtMost(now + day)
            assertThat(Math.floorMod(next - offset, day)).isEqualTo(0L)
        }
    }

    // Arif, 30 Dec 2026: every 4 hours, keeping each phone's random time within each window.
    @Test fun withAShorterPeriodTheNextRunIsWithinThatPeriodAtThePhonesTimeInIt() {
        val period = 4 * 3_600_000L
        val offset = 5 * 3_600_000L + 17 * 60_000L // 05:17 UTC: so 01:17, 05:17, 09:17 ...
        for (now in listOf(0L, 1L, offset - 1, offset, offset + 1, 1_800_000_000_000L, 1_800_000_000_000L + day - 7)) {
            val next = DailyWindow.nextRun(now, offset, period)
            assertThat(next).isGreaterThan(now)
            assertThat(next).isAtMost(now + period)
            assertThat(Math.floorMod(next - offset, period)).isEqualTo(0L)
        }
        // Phones still spread out within each window.
        val times = (1..50).map { Math.floorMod(DailyWindow.offsetOf(MemoryKeyValue(), Random(it.toLong())), period) }.toSet()
        assertThat(times.size).isGreaterThan(45)
    }

    @Test fun manyThreadsAskingAtOnceAgreeOnOneTime() {
        val kv = MemoryKeyValue()
        val seen = ConcurrentHashMap.newKeySet<Long>()
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        repeat(32) { i -> pool.execute { start.await(); seen += DailyWindow.offsetOf(kv, Random(i.toLong())) } }
        start.countDown()
        pool.shutdown()
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
        assertThat(seen).hasSize(1)
    }
}
