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

    /** Play refuses a code it has seen: across many releases, no build ever gets a code another build already had. */
    @Test fun releaseAfterReleaseTheTwoBuildsNeverShareOrReuseACode() {
        val used = mutableSetOf<Int>()
        var state = VersionState(java.time.LocalDate.of(2026, 12, 29), 10)
        repeat(1_000) {
            val modern = state.code
            val legacy = AppVersion.legacyCode(modern)
            assertThat(legacy).isLessThan(modern)
            assertThat(used.add(modern)).isTrue()
            assertThat(used.add(legacy)).isTrue()
            state = state.next(state.date.plusDays(1))
        }
    }

    @Test fun theCodeOnFileTodayLeavesTheLegacyCodeFree() {
        // version.properties says 10; the first legacy build gets 9, which no build has had (codes started at 10).
        assertThat(AppVersion.legacyCode(10)).isLessThan(AppVersion.FIRST_CODE)
        assertThat(AppVersion.legacyCode(VersionState(java.time.LocalDate.of(2026, 12, 29), 10).next(java.time.LocalDate.of(2026, 12, 30)).code)).isEqualTo(11)
    }

    @Test fun legacyCodeStaysAPlayVersionCode() {
        assertThat(AppVersion.legacyCode(AppVersion.FIRST_CODE)).isAtLeast(1)
        assertThrows(IllegalArgumentException::class.java) { AppVersion.legacyCode(AppVersion.FIRST_CODE - 1) }
        assertThrows(IllegalArgumentException::class.java) { AppVersion.legacyCode(AppVersion.MAX_CODE + 1) }
    }
}
