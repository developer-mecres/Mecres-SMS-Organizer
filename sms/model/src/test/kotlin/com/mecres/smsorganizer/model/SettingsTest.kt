package com.mecres.smsorganizer.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Defaults from the handoff and memory (Arif's decisions, Dec 19 2026). */
class SettingsTest {
    private val d = AppSettings()

    @Test fun appearanceDefaults() {
        assertThat(d.theme).isEqualTo(ThemeMode.FOLLOW_PHONE)
        assertThat(d.density).isEqualTo(Density.COMFORTABLE)
        assertThat(d.languageTag).isNull() // Follow phone
    }

    @Test fun messagingDefaults() {
        assertThat(d.defaultFilter).isEqualTo(MessageFilter.ALL)
        assertThat(d.defaultSim).isEqualTo(DefaultSim.AskEveryTime)
        assertThat(d.otpAutoDelete).isEqualTo(OtpAutoDelete.HOURS_24)
        assertThat(d.lockScreenPreview).isEqualTo(LockScreenPreview.HIDE_OTPS)
        assertThat(d.mmsAutoDownloadWhenRoaming).isFalse()
    }

    @Test fun privacyAndSecurityDefaults() {
        assertThat(d.appLock).isFalse()
        assertThat(d.financeLock).isFalse()
        assertThat(d.backup.enabled).isFalse()
        assertThat(d.backup.wifiOnly).isTrue()
        assertThat(d.householdSyncEnabled).isFalse()
    }

    @Test fun backupScheduleIsDailyWhenTurnedOn() {
        assertThat(d.backup.turnOn().schedule).isEqualTo(BackupSchedule.DAILY)
        assertThat(d.backup.turnOn().enabled).isTrue()
    }

    @Test fun otpAutoDeleteChoices() {
        assertThat(OtpAutoDelete.entries.map { it.durationMillis }).containsExactly(
            null, 3_600_000L, 86_400_000L, 604_800_000L,
        ).inOrder()
    }

    @Test fun densityHasOnlyTwoLevels() {
        assertThat(Density.entries).hasSize(2)
        assertThat(ThemeMode.entries).containsExactly(ThemeMode.FOLLOW_PHONE, ThemeMode.DARK, ThemeMode.LIGHT)
    }
}
