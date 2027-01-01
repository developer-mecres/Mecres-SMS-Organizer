package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test

/**
 * How often the community sync runs (Arif, 30 Dec 2026): every 4 hours for now, back to 24 when adoption grows. The
 * Worker sets it in its signed formats list, so changing it needs no app update; the app keeps it within 1 to 24 hours.
 */
class SyncIntervalTest {
    @Test fun startsAtFourHoursAndEightRequestsADay() {
        assertThat(SyncInterval.DEFAULT_HOURS).isEqualTo(4)
        assertThat(SyncInterval.hoursOf(MemoryKeyValue())).isEqualTo(4)
        assertThat(SyncInterval.dailyRequests(4)).isEqualTo(8)
        assertThat(SyncInterval.dailyRequests(24)).isEqualTo(3)
        assertThat(SyncInterval.dailyRequests(1)).isEqualTo(26)
        assertThat(SyncInterval.dailyRequests(5)).isEqualTo(7) // a part window still counts, as on the Worker
        assertThat(CommunityUploader.DAILY_REQUESTS).isEqualTo(SyncInterval.dailyRequests(SyncInterval.DEFAULT_HOURS))
    }

    @Test fun keepsWhatTheWorkerSaysWithinOneToTwentyFourHours() {
        val kv = MemoryKeyValue()
        assertThat(SyncInterval.remember(kv, 24)).isTrue()
        assertThat(SyncInterval.hoursOf(kv)).isEqualTo(24)
        assertThat(SyncInterval.remember(kv, 24)).isFalse() // no change, so no new schedule
        assertThat(SyncInterval.remember(kv, 0)).isTrue()
        assertThat(SyncInterval.hoursOf(kv)).isEqualTo(1)
        SyncInterval.remember(kv, 10_000)
        assertThat(SyncInterval.hoursOf(kv)).isEqualTo(24)
        assertThat(SyncInterval.periodMillis(4)).isEqualTo(4 * 3_600_000L)
    }

    @Test fun aDamagedStoredValueFallsBackToTheDefault() {
        for (bad in listOf("x", "", "-3", "99", "4.5")) {
            val kv = MemoryKeyValue().apply { put("sync_hours", bad) }
            assertThat(SyncInterval.hoursOf(kv)).isIn(listOf(4, 1, 24))
            assertThat(SyncInterval.hoursOf(kv)).isAtLeast(1)
            assertThat(SyncInterval.hoursOf(kv)).isAtMost(24)
        }
        assertThat(SyncInterval.hoursOf(MemoryKeyValue().apply { put("sync_hours", "x") })).isEqualTo(4)
    }

    @Test fun manyThreadsRememberingAtOnceReportOneChange() {
        val kv = MemoryKeyValue()
        val changes = java.util.concurrent.atomic.AtomicInteger()
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        repeat(32) { pool.execute { start.await(); if (SyncInterval.remember(kv, 6)) changes.incrementAndGet() } }
        start.countDown()
        pool.shutdown()
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
        assertThat(changes.get()).isEqualTo(1)
        assertThat(SyncInterval.hoursOf(kv)).isEqualTo(6)
    }
}
