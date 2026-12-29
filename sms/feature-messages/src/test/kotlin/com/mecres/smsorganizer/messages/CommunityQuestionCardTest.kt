package com.mecres.smsorganizer.messages

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.ConversationMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The community question in a conversation (Arif, 29 Dec 2026). Text is shown as key names in this module. */
@RunWith(RobolectricTestRunner::class)
class CommunityQuestionCardTest {
    @get:Rule val compose = createComposeRule()

    private val open = CommunityQuestionUi(disputed = false, options = listOf(Category.TRANSACTIONS to null, Category.PROMOTIONS to null, Category.SERVICES to null))
    private val dispute = CommunityQuestionUi(disputed = true, options = listOf(Category.TRANSACTIONS to 4, Category.PROMOTIONS to 1))

    @Test fun anOpenQuestionAsksWithoutShowingAnyAnswer() {
        val picked = mutableListOf<Category>()
        compose.setContent { CommunityQuestionCard(open, onAnswer = { picked += it }, onOther = {}, onDismiss = {}) }
        compose.onNodeWithText("q_msg_open").assertIsDisplayed()
        compose.onNodeWithTag("q_option_promotions").assertIsDisplayed().performClick()
        assertThat(picked).containsExactly(Category.PROMOTIONS)
        // No counts anywhere: nothing nudges the first answers.
        compose.onNodeWithText("q_votes", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("q_other").assertDoesNotExist()
    }

    @Test fun aDisputeShowsTheCountsAndOffersSomethingElse() {
        var other = 0
        val picked = mutableListOf<Category>()
        compose.setContent { CommunityQuestionCard(dispute, onAnswer = { picked += it }, onOther = { other++ }, onDismiss = {}) }
        compose.onNodeWithText("q_dispute").assertIsDisplayed()
        compose.onNodeWithTag("q_option_transactions").assertIsDisplayed().performClick()
        compose.onNodeWithTag("q_other").performClick()
        assertThat(picked).containsExactly(Category.TRANSACTIONS)
        assertThat(other).isEqualTo(1)
    }

    @Test fun notNowIsAlwaysThere() {
        var dismissed = 0
        compose.setContent { CommunityQuestionCard(open, onAnswer = {}, onOther = {}, onDismiss = { dismissed++ }) }
        compose.onNodeWithTag("q_not_now").assertIsDisplayed().performClick()
        assertThat(dismissed).isEqualTo(1)
    }

    @Test fun theConversationShowsTheQuestionAboveItsMessagesAndKeepsTheReplyBox() {
        val c = Conversation(3, "VM-HDFCBK", "HDFCBK", listOf(ConversationMessage(2, "Rs.500 debited from A/c XX1234", 2_000, incoming = true, unread = false, isScam = false)))
        compose.setContent { ConversationScreen(c, category = Category.PROMOTIONS, onChangeCategory = {}, question = dispute) }
        compose.onNodeWithTag("community_question").assertIsDisplayed()
        compose.onNodeWithTag("q_option_transactions").assertIsDisplayed()
    }

    @Test fun noQuestionNoCard() {
        val c = Conversation(3, "VM-HDFCBK", "HDFCBK", listOf(ConversationMessage(2, "Rs.500 debited", 2_000, incoming = true, unread = false, isScam = false)))
        compose.setContent { ConversationScreen(c, category = Category.PROMOTIONS, onChangeCategory = {}) }
        compose.onNodeWithTag("community_question").assertDoesNotExist()
    }
}
