package com.mecres.core.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WelcomeScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun slide(title: String?) = WelcomeSlide(title, listOf(WelcomeCard(Icons.Filled.Lock, "Private $title", "b")))

    @Test fun slidesEndInPrivacyLinkAndGetStarted() {
        var started = 0; var privacy = 0; var language = 0
        compose.setContent {
            WelcomeScreen(
                appName = "SMS Organizer", tagline = "Ad-free", slides = listOf(slide(null), slide("Money")),
                nextLabel = "Next", onLanguage = { language++ }, onPrivacyPolicy = { privacy++ }, onGetStarted = { started++ },
            )
        }
        compose.onNodeWithText("SMS Organizer").assertExists()
        compose.onNodeWithTag("welcome_card_0_0").assertExists()
        compose.onNodeWithTag("get_started").assertDoesNotExist()
        compose.onNodeWithTag("language_pill").performClick()
        compose.onNodeWithTag("welcome_next").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("privacy_link").performClick()
        compose.onNodeWithTag("get_started").performClick()
        assertThat(listOf(language, privacy, started)).containsExactly(1, 1, 1)
    }
}
