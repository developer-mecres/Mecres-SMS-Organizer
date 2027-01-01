package com.mecres.smsorganizer.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.mecres.core.l10n.AppLanguages
import com.mecres.smsorganizer.model.DefaultSim
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.model.Density
import com.mecres.smsorganizer.model.LockScreenPreview
import com.mecres.smsorganizer.model.OtpAutoDelete
import com.mecres.smsorganizer.model.ThemeMode

/** Things a row can open (pickers, sub-screens, system settings). */
enum class SettingsTarget {
    THEME, DENSITY, LANGUAGE, DEFAULT_FILTER, DEFAULT_SIM, VOICE_SPEED, BLOCKED, OTP_AUTO_DELETE, LOCK_SCREEN, HOUSEHOLD, BACKUP,
    HELP_AND_SUPPORT, PRIVACY_POLICY, PERMISSION_BATTERY, PERMISSION_XIAOMI_AUTOSTART, PERMISSION_XIAOMI_SHORTCUTS, SHARED_DATA,
}

/**
 * Settings from the three-dot menu (approved Settings board). Permissions repeats the optional background rows
 * (handoff 4); the two Xiaomi rows only on Xiaomi, Redmi and Poco phones.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    isXiaomiFamily: Boolean,
    onChange: (AppSettings) -> Unit,
    onOpen: (SettingsTarget) -> Unit,
    shareUsage: Boolean = true,
    onShareUsage: (Boolean) -> Unit = {},
    /** Active SIMs: subscription id -> slot index (0-based), from SubscriptionManager. */
    simSlots: Map<Int, Int> = emptyMap(),
    /** Row tags of features this build does not have yet, so no row or switch does nothing. */
    hidden: Set<String> = emptySet(),
    shareCategories: Boolean = settings.shareCategories == true,
    /** Shown under the sharing switch while it is on. */
    community: @Composable () -> Unit = {},
    /** The "you shared" handshake, shown on the What I've shared row (the app supplies it). */
    sharedMark: (@Composable () -> Unit)? = null,
    /** The Scheduled messages rows (the app supplies them), under Messages. */
    scheduled: (@Composable () -> Unit)? = null,
) {
    // A plain scrolling Column (not lazy) so every row exists for tests and accessibility scanners.
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
        section("set_appearance")
        Group {
            if ("theme" !in hidden) row("theme", "set_theme", themeKey(settings.theme)) { onOpen(SettingsTarget.THEME) }
            if ("density" !in hidden) row("density", "set_display_size", if (settings.density == Density.COMFORTABLE) "set_comfortable" else "set_compact") { onOpen(SettingsTarget.DENSITY) }
            val lang = settings.languageTag?.let { AppLanguages.byTag(it) }
            if ("language" !in hidden) rowText("language", "set_language", lang?.nativeName ?: str("set_lang_follow")) { onOpen(SettingsTarget.LANGUAGE) }
        }

        section("set_messages")
        Group {
            if ("default_filter" !in hidden) row("default_filter", "set_default_filter", "chip_" + settings.defaultFilter.analyticsName) { onOpen(SettingsTarget.DEFAULT_FILTER) }
            // A fixed SIM that is no longer in the phone falls back to asking (SimChooser), so the row says so too.
            val slot = (settings.defaultSim as? DefaultSim.Fixed)?.let { simSlots[it.subscriptionId] }
            if ("default_sim" !in hidden) rowText("default_sim", "set_sim_sending", if (slot != null) str("set_sim_n", slot + 1) else str("set_sim_ask")) { onOpen(SettingsTarget.DEFAULT_SIM) }
            if ("voice_speed" !in hidden) rowText("voice_speed", "set_voice_speed", settings.voiceSpeed.label) { onOpen(SettingsTarget.VOICE_SPEED) }
            if ("blocked" !in hidden) row("blocked", "set_blocked", null) { onOpen(SettingsTarget.BLOCKED) }
        }

        if (scheduled != null) {
            section("sched_list_title")
            Group { scheduled() }
        }

        section("set_otp")
        Group {
            if ("otp_auto_delete" !in hidden) row("otp_auto_delete", "set_otp_delete", otpKey(settings.otpAutoDelete)) { onOpen(SettingsTarget.OTP_AUTO_DELETE) }
        }

        section("set_privacy_security")
        Group {
            if ("lock_screen" !in hidden) row("lock_screen", "set_lock_previews", previewKey(settings.lockScreenPreview)) { onOpen(SettingsTarget.LOCK_SCREEN) }
            if ("app_lock" !in hidden) toggle("app_lock", "set_app_lock", "set_app_lock_sub", settings.appLock) { onChange(settings.copy(appLock = it)) }
            if ("finance_lock" !in hidden) toggle("finance_lock", "set_fin_lock", "set_fin_lock_sub", settings.financeLock) { onChange(settings.copy(financeLock = it)) }
        }

        section("set_permissions")
        Group {
            if ("permission_unrestricted_battery" !in hidden) row("permission_unrestricted_battery", "perm_battery", "perm_battery_why") { onOpen(SettingsTarget.PERMISSION_BATTERY) }
            if (isXiaomiFamily) {
                if ("permission_xiaomi_autostart" !in hidden) row("permission_xiaomi_autostart", "perm_autostart", "perm_autostart_why") { onOpen(SettingsTarget.PERMISSION_XIAOMI_AUTOSTART) }
                if ("permission_xiaomi_home_shortcuts" !in hidden) row("permission_xiaomi_home_shortcuts", "perm_shortcuts", "perm_shortcuts_why") { onOpen(SettingsTarget.PERMISSION_XIAOMI_SHORTCUTS) }
            }
        }

        section("set_finance")
        Group {
            if ("ask_spend" !in hidden) toggle("ask_spend", "set_ask_category", "set_ask_category_sub", settings.askSpendCategory) { onChange(settings.copy(askSpendCategory = it)) }
        }

        // One switch for both kinds of contribution (spending and message categories) and for the community's updates.
        section("set_community")
        Group {
            if ("share_categories" !in hidden) {
                toggle("share_categories", "set_contribute", "set_contribute_sub", shareCategories) { onChange(settings.copy(shareCategories = it)) }
                if (shareCategories) {
                    // A new phone's picks on mobile data wait 3 days on the server (CODE_RAMP in the Worker's rules.js).
                    Text(str("set_contribute_wait"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp).testTag("settings_share_wait"))
                    community()
                }
            }
            // Always there, so what was shared can be seen, exported and deleted after the switch is off too.
            if ("shared_data" !in hidden) ListItem(
                leadingContent = sharedMark,
                headlineContent = { Text(str("set_shared_data")) },
                supportingContent = { Text(str("set_shared_data_sub"), modifier = Modifier.testTag("settings_shared_data_value")) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                modifier = Modifier.testTag("settings_shared_data").clickable { onOpen(SettingsTarget.SHARED_DATA) },
            )
        }
        if ("household" !in hidden) Group {
            row("household", "set_household", if (settings.householdSyncEnabled) null else "set_household_off") { onOpen(SettingsTarget.HOUSEHOLD) }
        }

        if ("backup" !in hidden) section("set_backup")
        if ("backup" !in hidden) Group {
            row("backup", "backup_title", null) { onOpen(SettingsTarget.BACKUP) }
        }

        section("set_privacy")
        Group {
            if ("share_usage" !in hidden) toggle("share_usage", "set_share_data", "set_share_data_sub", shareUsage, onShareUsage)
            if ("privacy_policy" !in hidden) row("privacy_policy", "common_privacy_policy", "set_privacy_policy_sub") { onOpen(SettingsTarget.PRIVACY_POLICY) }
        }

        section("set_about")
        Group {
            if ("help_and_support" !in hidden) row("help_and_support", "common_help_support", "sup_help_sub") { onOpen(SettingsTarget.HELP_AND_SUPPORT) }
        }
    }
}

private fun themeKey(t: ThemeMode) = when (t) { ThemeMode.FOLLOW_PHONE -> "set_theme_follow"; ThemeMode.DARK -> "set_theme_dark"; ThemeMode.LIGHT -> "set_theme_light" }
private fun otpKey(o: OtpAutoDelete) = when (o) { OtpAutoDelete.OFF -> "common_off"; OtpAutoDelete.HOUR_1 -> "set_otp_delete_1h"; OtpAutoDelete.HOURS_24 -> "set_otp_delete_24h"; OtpAutoDelete.DAYS_7 -> "set_otp_delete_7d" }
private fun previewKey(p: LockScreenPreview) = when (p) { LockScreenPreview.SHOW_ALL -> "set_prev_all"; LockScreenPreview.HIDE_OTPS -> "set_prev_otp"; LockScreenPreview.HIDE_ALL -> "set_prev_none" }

@Composable
private fun section(key: String) {
    Text(str(key).uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(22.dp, 14.dp, 22.dp, 6.dp))
}

/** The rows of one section, on a rounded card. */
@Composable
private fun Group(rows: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = 12.dp).clip(MaterialTheme.shapes.medium)) { rows() }
}

@Composable
private fun row(tag: String, title: String, sub: String?, onClick: () -> Unit) = rowText(tag, title, sub?.let { str(it) }, onClick)

@Composable
private fun rowText(tag: String, title: String, subText: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(str(title)) },
        supportingContent = subText?.let { { Text(it, modifier = Modifier.testTag("settings_${tag}_value")) } },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.testTag("settings_$tag").clickable(onClick = onClick),
    )
}

@Composable
private fun toggle(tag: String, title: String, sub: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(str(title)) },
        supportingContent = { Text(str(sub)) },
        // The whole row toggles (bigger target, one TalkBack item announced as a switch).
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.testTag("settings_$tag").toggleable(value = checked, role = Role.Switch, onValueChange = onChecked),
    )
}
