package com.mecres.smsorganizer.messages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.ConversationMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Scheduled send in the conversation: clock, hold Send, the chosen time, and the scheduled bubble (30 Dec 2026). */
@RunWith(RobolectricTestRunner::class)
class ScheduleUiTest {
    @get:Rule val compose = createComposeRule()

    private val conversation = Conversation(7, "+15550100", "Asha", List(3) { ConversationMessage(3L - it, "message ${3 - it}", 1_000, true, false, false) })

    private fun waiting(key: String) = ScheduledUi(key, listOf(key), "Thu 9:00 AM", "Happy birthday", "Scheduled", ScheduledTone.WAITING, false, null)

    @Test fun clockAndHoldingSendBothOpenTheSchedule() {
        var opened = 0
        var sent = 0
        compose.setContent {
            ConversationScreen(conversation, reply = "hi", onSend = { sent++ }, schedule = ScheduleControls(null, onOpen = { opened++ }, onClear = {}))
        }
        compose.onNodeWithTag("schedule").assertIsDisplayed().performClick()
        compose.onNodeWithTag("send").performTouchInput { longClick() }
        assertThat(opened).isEqualTo(2)
        assertThat(sent).isEqualTo(0)
        compose.onNodeWithTag("send").performClick()
        assertThat(sent).isEqualTo(1)
    }

    @Test fun emptyTextKeepsSendOffEvenWhenHeld() {
        var opened = 0
        compose.setContent {
            ConversationScreen(conversation, reply = "", schedule = ScheduleControls(null, onOpen = { opened++ }, onClear = {}))
        }
        compose.onNodeWithTag("send").assertIsNotEnabled().performTouchInput { longClick() }
        assertThat(opened).isEqualTo(0)
    }

    @Test fun chosenTimeShowsAboveTheBoxAndCanBeCleared() {
        compose.setContent {
            var picked by remember { mutableStateOf<String?>("Tomorrow 9:00 AM") }
            ConversationScreen(conversation, reply = "hi", schedule = ScheduleControls(picked, onOpen = {}, onClear = { picked = null }))
        }
        compose.onNodeWithText("Tomorrow 9:00 AM").assertIsDisplayed()
        compose.onNodeWithContentDescription("sched_send_scheduled").assertIsDisplayed()
        compose.onNodeWithTag("send").assertIsEnabled()
        compose.onNodeWithTag("schedule_clear").performClick()
        compose.onNodeWithTag("schedule_chip").assertDoesNotExist()
        compose.onNodeWithContentDescription("msg_send").assertIsDisplayed()
    }

    @Test fun scheduledTextShowsInTheConversationAndOpensItsActions() {
        val tapped = mutableListOf<String>()
        compose.setContent {
            ConversationScreen(conversation, scheduled = listOf(waiting("b1")), onScheduledTap = { tapped += it.key })
        }
        // The bubble is one button; its text, time and state are read out together.
        compose.onNodeWithTag("scheduled_b1").assertIsDisplayed()
            .assertTextContains("Happy birthday").assertTextContains("Scheduled").performClick()
        assertThat(tapped).containsExactly("b1")
    }

    @Test fun listPutsEachBatchOnItsOwnRowAndSaysWhenEmpty() {
        val tapped = mutableListOf<String>()
        compose.setContent { ScheduledMessagesScreen(listOf(waiting("a"), waiting("b")), onBack = {}, onTap = { tapped += it.key }) }
        compose.onNodeWithTag("sched_item_b").performClick()
        assertThat(tapped).containsExactly("b")
    }

    @Test fun emptyListSaysSo() {
        compose.setContent { ScheduledMessagesScreen(emptyList(), onBack = {}, onTap = {}) }
        compose.onNodeWithTag("sched_empty").assertIsDisplayed()
    }
}
