package com.mecres.smsorganizer.telephony

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MmsHealthTest {
    private var now = 1_000_000L
    private val health = MmsHealth(ApplicationProvider.getApplicationContext<Context>()) { now }

    @Test fun aFailureCountsForAWeekOrUntilOneWorks() {
        assertThat(health.notWorking(1)).isFalse()
        health.failed(1)
        assertThat(health.notWorking(1)).isTrue()
        assertThat(health.notWorking(2)).isFalse() // the other SIM
        health.worked(1)
        assertThat(health.notWorking(1)).isFalse()
        health.failed(1)
        now += 8 * 24 * 3600_000L
        assertThat(health.notWorking(1)).isFalse()
    }
}
