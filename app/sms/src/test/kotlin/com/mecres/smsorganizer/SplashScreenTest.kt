package com.mecres.smsorganizer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.messages.MessagesUiState
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.MessageId
import com.mecres.smsorganizer.model.MessageKind
import com.mecres.smsorganizer.model.MessageSummary
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class SplashScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun show() {
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        // The endless progress ring never lets the test clock settle by itself.
        compose.mainClock.autoAdvance = false
        compose.setContent { CompositionLocalProvider(LocalStrings provides strings) { SplashScreen() } }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("splash_logo").assertIsDisplayed()
        compose.onNodeWithTag("splash_name").assertIsDisplayed().assertTextEquals("SMS Organizer")
    }

    @Test fun showsTheLogoAndTheAppName() = show()

    @Test @Config(qualifiers = "w320dp-h480dp", fontScale = 2f) fun fitsASmallScreenWithLargeText() = show()

    @Test fun onlyWhileThereIsNothingToShow() {
        val row = MessageSummary(MessageId(MessageKind.SMS, 1), 1, "a", Category.PERSONAL, false, 1, false, false, false, 1, "t", false)
        assertThat(showSplash(MessagesUiState(loading = true))).isTrue()
        assertThat(showSplash(MessagesUiState(loading = true, items = listOf(row)))).isFalse() // the first conversations are here
        assertThat(showSplash(MessagesUiState(loading = false))).isFalse() // an empty phone
        assertThat(showSplash(MessagesUiState(loading = true, canRead = false))).isFalse() // nothing can be read: the list offers to allow it
    }
}
