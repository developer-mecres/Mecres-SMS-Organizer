package com.mecres.smsorganizer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.messages.MessagesScreen
import com.mecres.smsorganizer.messages.MessagesUiState
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.MessageId
import com.mecres.smsorganizer.model.MessageKind
import com.mecres.smsorganizer.model.MessageSummary
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NewMessageVisibleTest {
    @get:Rule val compose = createComposeRule()

    private fun message(n: Long) = MessageSummary(
        id = MessageId(MessageKind.SMS, n), threadId = n, address = "sender $n", category = Category.PERSONAL, isStarred = false,
        participantCount = 1, isScam = false, senderBlocked = false, isOtp = false, unread = true, snippet = "text $n", dateMillis = n,
    )

    /** Seen on the emulator: the keyed list kept its place, so an arriving text sat just above the screen. */
    @Test fun aNewMessageShowsWhenTheListIsAtTheTop() {
        var state by mutableStateOf(MessagesUiState(items = (20L downTo 1L).map(::message)))
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        compose.setContent { CompositionLocalProvider(LocalStrings provides strings) { MessagesScreen(state, onFilter = {}, onSearch = {}, onMenu = {}, onOpen = {}) } }
        compose.waitForIdle()
        state = state.copy(items = listOf(message(21)) + state.items)
        compose.onNodeWithText("sender 21").assertIsDisplayed()
    }
}
