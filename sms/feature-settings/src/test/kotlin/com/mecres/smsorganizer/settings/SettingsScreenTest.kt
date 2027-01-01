package com.mecres.smsorganizer.settings

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsDisplayed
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

    @Test fun unbuiltFeaturesShowNoRow() {
        compose.setContent { SettingsScreen(AppSettings(), false, {}, {}, hidden = setOf("app_lock", "backup", "household")) }
        for (tag in listOf("app_lock", "backup", "household")) compose.onNodeWithTag("settings_$tag").assertDoesNotExist()
        compose.onNodeWithTag("settings_theme").assertExists()
    }

    @Test fun hasTheCoreRows() {
        compose.setContent { SettingsScreen(AppSettings(), false, {}, {}) }
        for (tag in listOf("theme", "density", "language", "default_filter", "default_sim", "otp_auto_delete", "lock_screen", "app_lock", "finance_lock", "backup", "share_usage", "help_and_support", "privacy_policy")) {
            compose.onNodeWithTag("settings_$tag").assertExists()
        }
    }
}

/** Review 2026-12-19: rows showed the wrong value, and switches only reacted on the small switch. */
@RunWith(RobolectricTestRunner::class)
class SettingsReviewTest {
    @get:Rule val compose = createComposeRule()
    private val strings = com.mecres.core.ui.StringLookup { key, args -> if (args.isEmpty()) key else "$key:${args.joinToString()}" }

    private fun show(settings: AppSettings, simSlots: Map<Int, Int> = emptyMap(), onChange: (AppSettings) -> Unit = {}) = compose.setContent {
        androidx.compose.runtime.CompositionLocalProvider(com.mecres.core.ui.LocalStrings provides strings) {
            SettingsScreen(settings, isXiaomiFamily = false, onChange = onChange, onOpen = {}, simSlots = simSlots)
        }
    }

    @Test fun fixedSimShowsItsSlot() {
        show(AppSettings(defaultSim = com.mecres.smsorganizer.model.DefaultSim.Fixed(7)), simSlots = mapOf(7 to 1))
        compose.onNodeWithTag("settings_default_sim_value", useUnmergedTree = true).assertTextEquals("set_sim_n:2")
    }

    @Test fun removedFixedSimShowsAskEveryTime() {
        show(AppSettings(defaultSim = com.mecres.smsorganizer.model.DefaultSim.Fixed(7)), simSlots = emptyMap())
        compose.onNodeWithTag("settings_default_sim_value", useUnmergedTree = true).assertTextEquals("set_sim_ask")
    }

    @Test fun chosenLanguageShowsItsOwnName() {
        show(AppSettings(languageTag = "hi"))
        compose.onNodeWithTag("settings_language_value", useUnmergedTree = true).assertTextEquals("हिन्दी")
    }

    @Test fun theThreeDayNoteShowsOnlyWhileSharing() {
        var on by mutableStateOf(true)
        compose.setContent { SettingsScreen(AppSettings(), false, {}, {}, shareCategories = on) }
        compose.onNodeWithTag("settings_share_wait").performScrollTo().assertIsDisplayed()
        on = false
        compose.onNodeWithTag("settings_share_wait").assertDoesNotExist()
    }

    @Test fun tappingTheWholeRowTogglesTheSwitch() {
        var changed: AppSettings? = null
        show(AppSettings(appLock = false), onChange = { changed = it })
        compose.onNodeWithTag("settings_app_lock").performScrollTo().performClick()
        com.google.common.truth.Truth.assertThat(changed?.appLock).isTrue()
    }

    @Test fun communityHasOneSwitchAndWhatIveSharedStaysWhenOff() {
        var opened: SettingsTarget? = null
        compose.setContent { SettingsScreen(AppSettings(), false, {}, { opened = it }, shareCategories = false) }
        compose.onNodeWithTag("settings_share_categories").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("settings_shared_data").performScrollTo().assertIsDisplayed().performClick()
        com.google.common.truth.Truth.assertThat(opened).isEqualTo(SettingsTarget.SHARED_DATA)
    }
}
