package com.mecres.core.common

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppLockPolicyTest {
    private val policy = AppLockPolicy(backgroundTimeoutMillis = 60_000)

    @Test fun offNeverLocks() {
        assertThat(policy.shouldLock(enabled = false, coldStart = true, backgroundedAtMillis = 0, nowMillis = 999_999)).isFalse()
    }

    @Test fun locksOnColdStartWhenOn() {
        assertThat(policy.shouldLock(enabled = true, coldStart = true, backgroundedAtMillis = null, nowMillis = 0)).isTrue()
    }

    @Test fun doesNotLockAfterShortBackground() {
        assertThat(policy.shouldLock(true, false, backgroundedAtMillis = 1_000, nowMillis = 60_000)).isFalse()
    }

    @Test fun locksAfterMoreThanOneMinuteInBackground() {
        assertThat(policy.shouldLock(true, false, backgroundedAtMillis = 1_000, nowMillis = 61_001)).isTrue()
    }

    @Test fun neverBackgroundedAndNotColdStartDoesNotLock() {
        assertThat(policy.shouldLock(true, false, backgroundedAtMillis = null, nowMillis = 100_000)).isFalse()
    }

    @Test fun clockGoingBackwardsLocksToBeSafe() {
        assertThat(policy.shouldLock(true, false, backgroundedAtMillis = 50_000, nowMillis = 10_000)).isTrue()
    }

    @Test fun defaultTimeoutIsOneMinute() {
        assertThat(AppLockPolicy().backgroundTimeoutMillis).isEqualTo(60_000)
    }
}
