package com.mecres.smsorganizer.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.model.Density
import com.mecres.smsorganizer.model.LockScreenPreview
import com.mecres.smsorganizer.model.OtpAutoDelete
import com.mecres.smsorganizer.model.ThemeMode

/** Things a row can open (pickers, sub-screens, system settings). */
enum class SettingsTarget {
    THEME, DENSITY, LANGUAGE, DEFAULT_FILTER, DEFAULT_SIM, BLOCKED, OTP_AUTO_DELETE, LOCK_SCREEN, HOUSEHOLD, BACKUP,
    HELP_AND_SUPPORT, PRIVACY_POLICY, PERMISSION_BATTERY, PERMISSION_XIAOMI_AUTOSTART, PERMISSION_XIAOMI_SHORTCUTS,
}

/**
 * Settings from the three-dot menu (approved Settings board). Permissions repeats the optional background rows
 * (handoff 4); the two Xiaomi rows only on Xiaomi, Redmi and Poco phones.
 */
@Composable
fun SettingsScreen(settings: AppSettings, isXiaomiFamily: Boolean, onChange: (AppSettings) -> Unit, onOpen: (SettingsTarget) -> Unit, shareUsage: Boolean = true, onShareUsage: (Boolean) -> Unit = {}) {
    // A plain scrolling Column (not lazy) so every row exists for tests and accessibility scanners.
    Column(Modifier.verticalScroll(rememberScrollState())) {
        section("set_appearance")
        row("theme", "set_theme", themeKey(settings.theme)) { onOpen(SettingsTarget.THEME) }
        row("density", "set_display_size", if (settings.density == Density.COMFORTABLE) "set_comfortable" else "set_compact") { onOpen(SettingsTarget.DENSITY) }
        row("language", "set_language", if (settings.languageTag == null) "set_lang_follow" else null) { onOpen(SettingsTarget.LANGUAGE) }

        section("set_messages")
        row("default_filter", "set_default_filter", "chip_" + settings.defaultFilter.analyticsName) { onOpen(SettingsTarget.DEFAULT_FILTER) }
        row("default_sim", "set_sim_sending", "set_sim_ask") { onOpen(SettingsTarget.DEFAULT_SIM) }
        row("blocked", "set_blocked", null) { onOpen(SettingsTarget.BLOCKED) }

        section("set_otp")
        row("otp_auto_delete", "set_otp_delete", otpKey(settings.otpAutoDelete)) { onOpen(SettingsTarget.OTP_AUTO_DELETE) }

        section("set_privacy_security")
        row("lock_screen", "set_lock_previews", previewKey(settings.lockScreenPreview)) { onOpen(SettingsTarget.LOCK_SCREEN) }
        toggle("app_lock", "set_app_lock", "set_app_lock_sub", settings.appLock) { onChange(settings.copy(appLock = it)) }
        toggle("finance_lock", "set_fin_lock", "set_fin_lock_sub", settings.financeLock) { onChange(settings.copy(financeLock = it)) }

        section("set_permissions")
        row("permission_unrestricted_battery", "perm_battery", "perm_battery_why") { onOpen(SettingsTarget.PERMISSION_BATTERY) }
        if (isXiaomiFamily) {
            row("permission_xiaomi_autostart", "perm_autostart", "perm_autostart_why") { onOpen(SettingsTarget.PERMISSION_XIAOMI_AUTOSTART) }
            row("permission_xiaomi_home_shortcuts", "perm_shortcuts", "perm_shortcuts_why") { onOpen(SettingsTarget.PERMISSION_XIAOMI_SHORTCUTS) }
        }

        section("set_finance")
        row("household", "set_household", if (settings.householdSyncEnabled) null else "set_household_off") { onOpen(SettingsTarget.HOUSEHOLD) }
        section("set_backup")
        row("backup", "set_drive_backup", if (settings.backup.enabled) null else "set_drive_backup_off") { onOpen(SettingsTarget.BACKUP) }

        section("set_privacy")
        toggle("share_usage", "set_share_data", "set_share_data_sub", shareUsage, onShareUsage)
        row("privacy_policy", "common_privacy_policy", "set_privacy_policy_sub") { onOpen(SettingsTarget.PRIVACY_POLICY) }
        section("set_about")
        row("help_and_support", "common_help_support", "sup_help_sub") { onOpen(SettingsTarget.HELP_AND_SUPPORT) }
    }
}

private fun themeKey(t: ThemeMode) = when (t) { ThemeMode.FOLLOW_PHONE -> "set_theme_follow"; ThemeMode.DARK -> "set_theme_dark"; ThemeMode.LIGHT -> "set_theme_light" }
private fun otpKey(o: OtpAutoDelete) = when (o) { OtpAutoDelete.OFF -> "common_off"; OtpAutoDelete.HOUR_1 -> "set_otp_delete_1h"; OtpAutoDelete.HOURS_24 -> "set_otp_delete_24h"; OtpAutoDelete.DAYS_7 -> "set_otp_delete_7d" }
private fun previewKey(p: LockScreenPreview) = when (p) { LockScreenPreview.SHOW_ALL -> "set_prev_all"; LockScreenPreview.HIDE_OTPS -> "set_prev_otp"; LockScreenPreview.HIDE_ALL -> "set_prev_none" }

@Composable
private fun section(key: String) {
    Text(str(key), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(16.dp, 20.dp, 16.dp, 4.dp))
}

@Composable
private fun row(tag: String, title: String, sub: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(str(title)) },
        supportingContent = sub?.let { { Text(str(it)) } },
        modifier = Modifier.testTag("settings_$tag").clickable(onClick = onClick),
    )
}

@Composable
private fun toggle(tag: String, title: String, sub: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(str(title)) },
        supportingContent = { Text(str(sub)) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChecked) },
        modifier = Modifier.testTag("settings_$tag"),
    )
}
