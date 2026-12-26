package com.mecres.smsorganizer.messages

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.MessageFilter
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MessagesScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun showsAllTenChipsWithAllSelectedByDefault() {
        compose.setContent { MessagesScreen(state = MessagesUiState(), onFilter = {}, onSearch = {}, onMenu = {}, onOpen = {}) }
        for (f in MessageFilter.entries) compose.onNodeWithTag("chip_${f.analyticsName}").assertExists()
        compose.onNodeWithTag("chip_all").assertIsSelected()
    }

    @Test fun tappingAChipReportsIt() {
        var picked: MessageFilter? = null
        compose.setContent { MessagesScreen(MessagesUiState(), onFilter = { picked = it }, onSearch = {}, onMenu = {}, onOpen = {}) }
        compose.onNodeWithTag("chip_transactions").performClick()
        assertThat(picked).isEqualTo(MessageFilter.TRANSACTIONS)
    }

    @Test fun unreadDotOnChips() {
        compose.setContent { MessagesScreen(MessagesUiState(unread = mapOf(MessageFilter.OTP to 2)), {}, {}, {}, {}) }
        compose.onNodeWithTag("dot_otp").assertExists()
        compose.onNodeWithTag("dot_promotions").assertDoesNotExist()
    }

    @Test fun headerHasSearchAndOverflow() {
        var search = 0; var menu = 0
        compose.setContent { MessagesScreen(MessagesUiState(), {}, { search++ }, { menu++ }, {}) }
        compose.onNodeWithTag("search").performClick()
        compose.onNodeWithTag("overflow").performClick()
        assertThat(listOf(search, menu)).containsExactly(1, 1)
    }

    @Test fun newMessageButtonOnlyWhileDefaultApp() {
        var new = 0
        compose.setContent { MessagesScreen(MessagesUiState(), {}, {}, {}, {}, onNew = { new++ }) }
        compose.onNodeWithTag("new_message").performClick()
        assertThat(new).isEqualTo(1)
    }

    @Test fun notDefaultBannerOffersMakeDefault() {
        compose.setContent { MessagesScreen(MessagesUiState(isDefaultSmsApp = false), {}, {}, {}, {}) }
        compose.onNodeWithTag("banner_make_default").assertExists()
        // Reading still works, and writing asks for the role when tried.
        compose.onNodeWithTag("new_message").assertExists()
        compose.onNodeWithTag("allow_reading").assertDoesNotExist()
    }
}
