package com.mecres.smsorganizer.telephony

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Review 2026-12-19: the radio can redeliver an SMS; the copy must not show twice. */
class DuplicateDeliveryTest {
    private val now = 1_766_163_420_000L
    private val r = DuplicateDelivery.Recent("+919800000000", "Your OTP is 4821", sentAtMillis = now - 2_000, receivedAtMillis = now - 1_000)

    @Test fun sameSenderBodyAndSentTimeIsACopy() {
        assertThat(DuplicateDelivery.isDuplicate("+919800000000", "Your OTP is 4821", now - 2_000, now, listOf(r))).isTrue()
    }

    @Test fun aNewMessageWithTheSameTextIsNotACopy() {
        assertThat(DuplicateDelivery.isDuplicate("+919800000000", "Your OTP is 4821", now - 500, now, listOf(r))).isFalse()
        assertThat(DuplicateDelivery.isDuplicate("+919811111111", "Your OTP is 4821", now - 2_000, now, listOf(r))).isFalse()
    }

    @Test fun oldRowsAndMissingSentTimesNeverCount() {
        assertThat(DuplicateDelivery.isDuplicate(r.address, r.body, r.sentAtMillis, now + DuplicateDelivery.WINDOW_MILLIS + 5_000, listOf(r))).isFalse()
        assertThat(DuplicateDelivery.isDuplicate(r.address, r.body, 0, now, listOf(r.copy(sentAtMillis = 0)))).isFalse()
    }
}
