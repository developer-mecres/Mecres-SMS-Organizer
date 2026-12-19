package com.mecres.smsorganizer.settings

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.mecres.smsorganizer.model.AppSettings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun permissionsSectionRepeatsTheBackgroundRows() {
        compose.setContent { SettingsScreen(AppSettings(), isXiaomiFamily = true, onChange = {}, onOpen = {}) }
        compose.onNodeWithTag("settings_permission_unrestricted_battery").assertExists()
        compose.onNodeWithTag("settings_permission_xiaomi_autostart").assertExists()
        compose.onNodeWithTag("settings_permission_xiaomi_home_shortcuts").assertExists()
    }

    @Test fun xiaomiRowsHiddenOnOtherPhones() {
        compose.setContent { SettingsScreen(AppSettings(), isXiaomiFamily = false, onChange = {}, onOpen = {}) }
        compose.onNodeWithTag("settings_permission_unrestricted_battery").assertExists()
        compose.onNodeWithTag("settings_permission_xiaomi_autostart").assertDoesNotExist()
    }

    @Test fun hasTheCoreRows() {
        compose.setContent { SettingsScreen(AppSettings(), false, {}, {}) }
        for (tag in listOf("theme", "density", "language", "default_filter", "default_sim", "otp_auto_delete", "lock_screen", "app_lock", "finance_lock", "backup", "share_usage", "help_and_support", "privacy_policy")) {
            compose.onNodeWithTag("settings_$tag").assertExists()
        }
    }
}
