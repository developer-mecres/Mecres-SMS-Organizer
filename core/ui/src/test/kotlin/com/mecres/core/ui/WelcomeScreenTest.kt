package com.mecres.core.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WelcomeScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun hasLanguagePillLogoNameThreeCardsPrivacyLinkAndGetStarted() {
        var started = 0; var privacy = 0; var language = 0
        compose.setContent {
            WelcomeScreen(
                appName = "Mecres SMS Organizer", tagline = "Your texts, sorted",
                cards = listOf(WelcomeCard("No ads", "a"), WelcomeCard("Stays on your phone", "b"), WelcomeCard("Help us improve", "c")),
                adFreeNote = "This app is ad-free and will remain ad-free.",
                onLanguage = { language++ }, onPrivacyPolicy = { privacy++ }, onGetStarted = { started++ },
            )
        }
        compose.onNodeWithText("Mecres SMS Organizer").assertExists()
        compose.onNodeWithTag("welcome_card_0").assertExists()
        compose.onNodeWithTag("welcome_card_2").assertExists()
        compose.onNodeWithTag("language_pill").performClick()
        compose.onNodeWithTag("privacy_link").performClick()
        compose.onNodeWithTag("get_started").performClick()
        assertThat(listOf(language, privacy, started)).containsExactly(1, 1, 1)
    }
}
