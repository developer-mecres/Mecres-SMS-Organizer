package com.mecres.smsorganizer.model

enum class ThemeMode { FOLLOW_PHONE, DARK, LIGHT }
enum class Density { COMFORTABLE, COMPACT }

enum class OtpAutoDelete(val durationMillis: Long?) {
    OFF(null), HOUR_1(3_600_000L), HOURS_24(86_400_000L), DAYS_7(604_800_000L)
}

/** How fast voice messages play. */
enum class VoiceSpeed(val factor: Float, val label: String) { NORMAL(1f, "1x"), FASTER(1.5f, "1.5x"), DOUBLE(2f, "2x") }

enum class LockScreenPreview { SHOW_ALL, HIDE_OTPS, HIDE_ALL }

sealed interface DefaultSim {
    data object AskEveryTime : DefaultSim
    data class Fixed(val subscriptionId: Int) : DefaultSim
}

enum class BackupSchedule { DAILY, WEEKLY, MANUAL }

data class BackupSettings(
    val enabled: Boolean = false,
    val schedule: BackupSchedule = BackupSchedule.DAILY,
    val wifiOnly: Boolean = true,
) {
    fun turnOn() = copy(enabled = true, schedule = BackupSchedule.DAILY)
}

/** All defaults are Arif's decisions (handoff + channel memory, Dec 19 2026). Stored in Proto DataStore. */
data class AppSettings(
    val theme: ThemeMode = ThemeMode.FOLLOW_PHONE,
    val density: Density = Density.COMFORTABLE,
    val languageTag: String? = null,
    val defaultFilter: MessageFilter = MessageFilter.DEFAULT,
    val defaultSim: DefaultSim = DefaultSim.AskEveryTime,
    val otpAutoDelete: OtpAutoDelete = OtpAutoDelete.HOURS_24,
    val lockScreenPreview: LockScreenPreview = LockScreenPreview.HIDE_OTPS,
    val mmsAutoDownloadWhenRoaming: Boolean = false,
    val appLock: Boolean = false,
    val financeLock: Boolean = false,
    val voiceSpeed: VoiceSpeed = VoiceSpeed.FASTER,
    /** Ask for a category, over whatever is on screen, when a text says money was spent. */
    val askSpendCategory: Boolean = true,
    /** Whether Finance shows account balances or stars. */
    val showBalance: Boolean = false,
    /** Share shop name, payment type and category with other users. Null until chosen: off in the EU, EEA and UK, else on. */
    val shareCategories: Boolean? = null,
    val backup: BackupSettings = BackupSettings(),
    val householdSyncEnabled: Boolean = false,
)
