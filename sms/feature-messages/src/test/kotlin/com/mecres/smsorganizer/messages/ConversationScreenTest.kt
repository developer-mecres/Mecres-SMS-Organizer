package com.mecres.smsorganizer.messages

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.ConversationMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConversationScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun conversation(scam: Boolean) = Conversation(
        7, "+15550100", "Asha", List(40) { ConversationMessage(40L - it, "message ${40 - it}", 1_000, true, false, scam && it == 0) },
    )

    @Test fun backStaysVisibleOverALongThreadWithTheNewestShown() {
        var back = 0
        compose.setContent { ConversationScreen(conversation(scam = false)) { back++ } }
        compose.onNodeWithTag("bubble_40").assertIsDisplayed()
        compose.onNodeWithTag("conversation_back").assertIsDisplayed().performClick()
        compose.onNodeWithTag("scam_banner").assertDoesNotExist()
        assertThat(back).isEqualTo(1)
    }

    @Test fun scamThreadShowsTheWarning() {
        compose.setContent { ConversationScreen(conversation(scam = true)) {} }
        compose.onNodeWithTag("scam_banner").assertIsDisplayed()
    }
}
