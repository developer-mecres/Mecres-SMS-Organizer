package com.mecres.buildlogic

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate

class AppVersionTest {

    @Test fun versionName_isBuildDateWithDots() {
        assertThat(AppVersion.versionName(LocalDate.of(2026, 12, 19))).isEqualTo("2026.12.19")
    }

    @Test fun versionName_padsMonthAndDay() {
        assertThat(AppVersion.versionName(LocalDate.of(2027, 1, 5))).isEqualTo("2027.01.05")
    }

    @Test fun versionCode_isDatePlusTwoDigitCounter() {
        assertThat(AppVersion.versionCode(LocalDate.of(2026, 12, 19), 1)).isEqualTo(2026121901)
        assertThat(AppVersion.versionCode(LocalDate.of(2026, 12, 19), 12)).isEqualTo(2026121912)
    }

    @Test fun versionCode_fitsInPlayLimit() {
        // Google Play's maximum versionCode is 2100000000.
        assertThat(AppVersion.versionCode(LocalDate.of(2099, 12, 31), 99)).isLessThan(2_100_000_000)
    }

    @Test fun versionCode_rejectsCounterOutOfRange() {
        assertThrows(IllegalArgumentException::class.java) { AppVersion.versionCode(LocalDate.of(2026, 12, 19), 0) }
        assertThrows(IllegalArgumentException::class.java) { AppVersion.versionCode(LocalDate.of(2026, 12, 19), 100) }
    }

    @Test fun counter_startsAtOneOnANewDay() {
        val state = VersionState(LocalDate.of(2026, 12, 18), 7)
        assertThat(state.next(LocalDate.of(2026, 12, 19))).isEqualTo(VersionState(LocalDate.of(2026, 12, 19), 1))
    }

    @Test fun counter_increasesOnTheSameDay() {
        val state = VersionState(LocalDate.of(2026, 12, 19), 3)
        assertThat(state.next(LocalDate.of(2026, 12, 19))).isEqualTo(VersionState(LocalDate.of(2026, 12, 19), 4))
    }

    @Test fun counter_refusesAHundredthBuildInADay() {
        val state = VersionState(LocalDate.of(2026, 12, 19), 99)
        assertThrows(IllegalStateException::class.java) { state.next(LocalDate.of(2026, 12, 19)) }
    }

    @Test fun counter_refusesGoingBackInTime() {
        val state = VersionState(LocalDate.of(2026, 12, 19), 2)
        assertThrows(IllegalStateException::class.java) { state.next(LocalDate.of(2026, 12, 18)) }
    }

    @Test fun properties_roundTrip() {
        val state = VersionState(LocalDate.of(2026, 12, 19), 4)
        val text = state.toProperties()
        assertThat(text).contains("date=2026-12-19")
        assertThat(text).contains("counter=4")
        assertThat(VersionState.parse(text)).isEqualTo(state)
    }

    @Test fun properties_missingFileMeansFirstBuild() {
        assertThat(VersionState.parse("")).isNull()
    }

    @Test fun versionCodes_increaseAcrossDays() {
        val a = AppVersion.versionCode(LocalDate.of(2026, 12, 19), 99)
        val b = AppVersion.versionCode(LocalDate.of(2026, 12, 20), 1)
        assertThat(b).isGreaterThan(a)
    }
}
