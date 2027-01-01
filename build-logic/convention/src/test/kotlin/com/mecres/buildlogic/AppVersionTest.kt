package com.mecres.buildlogic

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate

class AppVersionTest {
    private val day = LocalDate.of(2026, 12, 29)

    @Test fun versionName_isBuildDateWithDots() {
        assertThat(AppVersion.versionName(day)).isEqualTo("2026.12.29")
        assertThat(AppVersion.versionName(LocalDate.of(2027, 1, 5))).isEqualTo("2027.01.05")
    }

    // Two since 30 Dec 2026 (Arif), so the legacy build's code (one lower) is never a code already used.
    @Test fun codeGoesUpByTwo_onTheSameDayAndLater() {
        assertThat(VersionState(day, 10).next(day)).isEqualTo(VersionState(day, 12))
        assertThat(VersionState(day, 12).next(day.plusDays(3))).isEqualTo(VersionState(day.plusDays(3), 14))
        assertThat(VersionState(day, 11).next(day)).isEqualTo(VersionState(day, 13)) // an odd code still moves by two
    }

    @Test fun codeOutsidePlayLimits_isRefused() {
        assertThrows(IllegalArgumentException::class.java) { VersionState(day, 9) }
        assertThrows(IllegalArgumentException::class.java) { VersionState(day, AppVersion.MAX_CODE).next(day) }
    }

    @Test fun goingBackInTime_isRefused() {
        assertThrows(IllegalStateException::class.java) { VersionState(day, 10).next(day.minusDays(1)) }
    }

    @Test fun properties_roundTrip() {
        val state = VersionState(day, 14)
        assertThat(state.toProperties()).contains("code=14")
        assertThat(VersionState.parse(state.toProperties())).isEqualTo(state)
    }

    @Test fun properties_missingFileMeansFirstBuild() {
        assertThat(VersionState.parse("")).isNull()
    }
}
