package com.mecres.buildlogic

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/** The Android 8 and 9 build (docs/legacy-android-8-9.md, L-19). */
class LegacyVersionTest {
    @Test fun legacyCodeIsOneBelowTheModernCode() {
        assertThat(AppVersion.legacyCode(10)).isEqualTo(9)
        assertThat(AppVersion.legacyCode(11)).isEqualTo(10)
        assertThat(AppVersion.legacyCode(AppVersion.MAX_CODE)).isEqualTo(AppVersion.MAX_CODE - 1)
    }

    @Test fun legacyCodeIsAlwaysLowerSoPlayGivesNewPhonesTheModernBuild() {
        for (code in AppVersion.FIRST_CODE..AppVersion.FIRST_CODE + 500) assertThat(AppVersion.legacyCode(code)).isLessThan(code)
    }

    @Test fun legacyCodeStaysAPlayVersionCode() {
        assertThat(AppVersion.legacyCode(AppVersion.FIRST_CODE)).isAtLeast(1)
        assertThrows(IllegalArgumentException::class.java) { AppVersion.legacyCode(AppVersion.FIRST_CODE - 1) }
        assertThrows(IllegalArgumentException::class.java) { AppVersion.legacyCode(AppVersion.MAX_CODE + 1) }
    }
}
