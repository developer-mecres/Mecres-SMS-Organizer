package com.mecres.smsorganizer.messages

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.ConversationMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Change category can be found three ways in a conversation: the label, the three-dot menu, a long press. */
@RunWith(RobolectricTestRunner::class)
class ChangeCategoryEntryPointsTest {
    @get:Rule val compose = createComposeRule()

    private val conversation = Conversation(
        3, "VM-HDFCBK", "HDFCBK",
        listOf(
            ConversationMessage(2, "Rs.500 debited from A/c XX1234", 2_000, incoming = true, unread = false, isScam = false),
            ConversationMessage(1, "thanks", 1_000, incoming = false, unread = false, isScam = false),
        ),
    )

    @Test fun theVisibleLabelOpensTheChangeForTheConversation() {
        val asked = mutableListOf<Long?>()
        compose.setContent { ConversationScreen(conversation, category = Category.PROMOTIONS, onChangeCategory = { asked += it }) }
        compose.onNodeWithTag("category_label").assertIsDisplayed().performClick()
        assertThat(asked).containsExactly(null)
    }

    @Test fun theThreeDotMenuHasChangeCategoryEvenWithoutBlock() {
        val asked = mutableListOf<Long?>()
        compose.setContent { ConversationScreen(conversation, category = Category.PROMOTIONS, onBlock = null, onChangeCategory = { asked += it }) }
        compose.onNodeWithTag("conversation_more").performClick()
        compose.onNodeWithTag("menu_change_category").performClick()
        assertThat(asked).containsExactly(null)
    }

    @Test fun longPressOnAReceivedMessageChangesThatMessageOnly() {
        val asked = mutableListOf<Long?>()
        compose.setContent { ConversationScreen(conversation, category = Category.PROMOTIONS, onChangeCategory = { asked += it }) }
        compose.onNodeWithTag("bubble_2").performTouchInput { longClick(Offset(centerX, 20f)) }
        compose.onNodeWithTag("bubble_change_category").performClick()
        assertThat(asked).containsExactly(2L)
    }

    @Test fun aConversationWithNoReceivedTextOffersNoCategoryChange() {
        val none = Conversation(
            4, "+15550100", "Asha",
            listOf(
                ConversationMessage(-6, "", 2_000, incoming = true, unread = false, isScam = false),
                ConversationMessage(5, "on my way", 1_000, incoming = false, unread = false, isScam = false),
            ),
        )
        compose.setContent { ConversationScreen(none, category = Category.PERSONAL, onBlock = null, onChangeCategory = {}) }
        compose.onNodeWithTag("category_label").assertDoesNotExist()
        compose.onNodeWithTag("conversation_more").assertDoesNotExist()
    }

    @Test fun sentMessagesAndScreensWithoutTheFeatureShowNoEntry() {
        compose.setContent { ConversationScreen(conversation, category = Category.PROMOTIONS, onChangeCategory = {}) }
        compose.onNodeWithTag("bubble_1").performTouchInput { longClick(Offset(centerX, 20f)) }
        compose.onNodeWithTag("bubble_change_category").assertDoesNotExist()
    }

    @Test fun withoutTheCallbackNothingIsShown() {
        compose.setContent { ConversationScreen(conversation, category = Category.PROMOTIONS) }
        compose.onNodeWithTag("category_label").assertDoesNotExist()
        compose.onNodeWithTag("conversation_more").assertDoesNotExist()
    }
}
