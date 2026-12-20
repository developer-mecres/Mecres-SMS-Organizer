package com.mecres.smsorganizer.otp

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.LockScreenPreview
import com.mecres.smsorganizer.model.OtpAutoDelete
import org.junit.Test

class OtpPolicyTest {
    private val hour = 3_600_000L

    @Test fun expiryFollowsTheSetting() {
        assertThat(OtpExpiry.expiresAt(detectedAtMillis = 0, setting = OtpAutoDelete.OFF)).isNull()
        assertThat(OtpExpiry.expiresAt(0, OtpAutoDelete.HOUR_1)).isEqualTo(hour)
        assertThat(OtpExpiry.expiresAt(0, OtpAutoDelete.HOURS_24)).isEqualTo(24 * hour)
        assertThat(OtpExpiry.expiresAt(0, OtpAutoDelete.DAYS_7)).isEqualTo(7 * 24 * hour)
    }

    @Test fun cleanupDeletesOnlyExpiredUnstarred() {
        val items = listOf(
            OtpRecord(id = 1, expiresAtMillis = 10, starred = false),
            OtpRecord(id = 2, expiresAtMillis = 10, starred = true),
            OtpRecord(id = 3, expiresAtMillis = 100, starred = false),
            OtpRecord(id = 4, expiresAtMillis = null, starred = false),
        )
        assertThat(OtpCleanupPlanner.toDelete(items, nowMillis = 50).map { it.id }).containsExactly(1L)
    }

    @Test fun nextRunIsTheNearestFutureExpiry() {
        val items = listOf(OtpRecord(1, 300, false), OtpRecord(2, 120, false), OtpRecord(3, 90, true), OtpRecord(4, 40, false))
        assertThat(OtpCleanupPlanner.nextRunAt(items, nowMillis = 50)).isEqualTo(120L)
        assertThat(OtpCleanupPlanner.nextRunAt(emptyList(), 50)).isNull()
    }

    @Test fun readAloudDigitByDigit() {
        assertThat(DigitSpeech.spaced("4829")).isEqualTo("4 , 8 , 2 , 9")
        assertThat(DigitSpeech.spaced("AB12")).isEqualTo("A , B , 1 , 2")
    }

    @Test fun lockScreenPreview() {
        // Hide OTPs only (default): an OTP shows "Code from <sender>" on the lock screen.
        assertThat(LockScreenText.publicVersion(isOtp = true, senderDisplay = "HDFC Bank", setting = LockScreenPreview.HIDE_OTPS))
            .isEqualTo(PublicText.CodeFrom("HDFC Bank"))
        assertThat(LockScreenText.publicVersion(isOtp = false, senderDisplay = "Mom", setting = LockScreenPreview.HIDE_OTPS))
            .isEqualTo(PublicText.ShowFull)
        assertThat(LockScreenText.publicVersion(true, "HDFC Bank", LockScreenPreview.SHOW_ALL)).isEqualTo(PublicText.ShowFull)
        assertThat(LockScreenText.publicVersion(false, "Mom", LockScreenPreview.HIDE_ALL)).isEqualTo(PublicText.NewMessage)
        assertThat(LockScreenText.publicVersion(true, "HDFC Bank", LockScreenPreview.HIDE_ALL)).isEqualTo(PublicText.NewMessage)
    }

    @Test fun overlayOnlyWhenUnlockedAndAllowed() {
        assertThat(OtpPresentation.choose(canDrawOverlays = true, keyguardLocked = false, foregroundServiceAllowed = true))
            .isEqualTo(OtpSurface.OVERLAY)
        assertThat(OtpPresentation.choose(true, keyguardLocked = true, foregroundServiceAllowed = true)).isEqualTo(OtpSurface.HEADS_UP)
        assertThat(OtpPresentation.choose(false, false, true)).isEqualTo(OtpSurface.HEADS_UP)
        assertThat(OtpPresentation.choose(true, false, foregroundServiceAllowed = false)).isEqualTo(OtpSurface.HEADS_UP)
    }

    @Test fun overlayStaysThirtySeconds() {
        assertThat(OtpPresentation.OVERLAY_TIMEOUT_MILLIS).isEqualTo(30_000L)
    }

    @Test fun clipboardIsClearedAfterSixtySecondsIfStillOurs() {
        assertThat(ClipboardPolicy.shouldClear(copiedAtMillis = 0, nowMillis = 59_999, clipIsStillOurs = true)).isFalse()
        assertThat(ClipboardPolicy.shouldClear(0, 60_000, true)).isTrue()
        assertThat(ClipboardPolicy.shouldClear(0, 60_000, clipIsStillOurs = false)).isFalse()
        assertThat(ClipboardPolicy.SENSITIVE_FLAG_MIN_SDK).isEqualTo(33)
    }
}
