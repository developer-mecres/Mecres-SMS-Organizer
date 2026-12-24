package com.mecres.smsorganizer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.ui.LocalStrings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class LockScreenTest {
    @get:Rule val compose = createComposeRule()

    /** Asks by itself once; after a cancel the button, visible even on a small screen with large text, asks again. */
    @Test @Config(qualifiers = "w320dp-h480dp", fontScale = 2f) fun asksOnceThenWaitsForTheButton() {
        var asked = 0
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        compose.setContent { CompositionLocalProvider(LocalStrings provides strings) { LockScreen("Messages are locked") { asked++ } } }
        compose.waitForIdle()
        assertThat(asked).isEqualTo(1)
        compose.onNodeWithTag("unlock").assertIsDisplayed().performClick()
        assertThat(asked).isEqualTo(2)
    }
}
