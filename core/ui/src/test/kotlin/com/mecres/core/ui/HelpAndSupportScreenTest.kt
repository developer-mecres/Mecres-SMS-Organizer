package com.mecres.core.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HelpAndSupportScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun showsContactFeedbackDividerVersionAndCopyright() {
        compose.setContent { HelpAndSupportScreen(versionName = "2026.12.19", onContactSupport = {}, onSendFeedback = {}, copyrightYear = 2026) }
        compose.onNodeWithTag("contact_support").assertExists()
        compose.onNodeWithTag("send_feedback").assertExists()
        compose.onNodeWithTag("divider").assertExists()
        compose.onNodeWithText("Version 2026.12.19").assertExists()
        // Approved wording from the supplied strings: "© %1$s Mecres".
        compose.onNodeWithText("© 2026 Mecres").assertExists()
    }

    @Test fun buttonsCallBack() {
        var contact = 0; var feedback = 0
        compose.setContent { HelpAndSupportScreen("2026.12.19", { contact++ }, { feedback++ }) }
        compose.onNodeWithTag("contact_support").performClick()
        compose.onNodeWithTag("send_feedback").performClick()
        assertThat(contact).isEqualTo(1); assertThat(feedback).isEqualTo(1)
    }

    @Test fun myTicketsRowShowsTheUnreadBadge() {
        var opened = 0
        compose.setContent { HelpAndSupportScreen("2026.12.19", {}, {}, myTickets = "My tickets", onMyTickets = { opened++ }, unread = 2) }
        compose.onNodeWithText("2", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("help_my_tickets").performClick()
        assertThat(opened).isEqualTo(1)
    }
}
