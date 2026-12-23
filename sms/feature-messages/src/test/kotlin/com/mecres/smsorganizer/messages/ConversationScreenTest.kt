package com.mecres.smsorganizer.messages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.ConversationMessage
import com.mecres.smsorganizer.model.SendState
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
        compose.setContent { ConversationScreen(conversation(scam = false), onBack = { back++ }) }
        compose.onNodeWithTag("bubble_40").assertIsDisplayed()
        compose.onNodeWithTag("conversation_back").assertIsDisplayed().performClick()
        compose.onNodeWithTag("scam_banner").assertDoesNotExist()
        assertThat(back).isEqualTo(1)
    }

    @Test fun scamThreadShowsTheWarning() {
        compose.setContent { ConversationScreen(conversation(scam = true), onBack = {}) }
        compose.onNodeWithTag("scam_banner").assertIsDisplayed()
    }

    @Test fun sendStaysVisibleInAShortWindowWithALongDraftAndAScamBanner() {
        var sent = 0
        compose.setContent {
            Box(Modifier.requiredSize(360.dp, 260.dp).testTag("window")) {
                ConversationScreen(conversation(scam = true), {}, reply = "line\n".repeat(10), onSend = { sent++ })
            }
        }
        compose.onNodeWithTag("send").assertIsDisplayed().performClick()
        val window = compose.onNodeWithTag("window").fetchSemanticsNode().boundsInRoot
        assertThat(compose.onNodeWithTag("send").fetchSemanticsNode().boundsInRoot.bottom).isAtMost(window.bottom)
        assertThat(sent).isEqualTo(1)
    }

    @Test fun aFailedMessageOffersRetryAndASenderNameCannotBeAnswered() {
        var retried = 0L
        val failed = Conversation(7, "VM-HDFCBK", "Bank", listOf(ConversationMessage(3, "x", 1_000, false, false, false, SendState.FAILED)))
        compose.setContent { ConversationScreen(failed, {}, canReply = false, onRetry = { retried = it }) }
        compose.onNodeWithTag("retry_3").performClick()
        compose.onNodeWithTag("cant_reply").assertExists()
        compose.onNodeWithTag("send").assertDoesNotExist()
        assertThat(retried).isEqualTo(3L)
    }
}
