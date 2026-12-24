package com.mecres.smsorganizer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.messages.ConversationScreen
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.ConversationMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LinkAndConsentTest {
    @get:Rule val compose = createComposeRule()

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        compose.setContent { CompositionLocalProvider(LocalStrings provides strings) { content() } }
    }

    @Test fun aScamLinkOpensOnlyAfterTheWarning() {
        val opened = mutableListOf<Pair<String, Boolean>>()
        val message = ConversationMessage(7, "Your account is blocked. Update KYC at bit.ly/abc", 0, incoming = true, unread = false, isScam = true)
        show { ConversationScreen(Conversation(1, "5550100", "5550100", listOf(message)), onBack = {}, onOpenLink = { u, s -> opened.add(u to s) }) }
        compose.onNodeWithTag("open_anyway_7").performClick()
        compose.onNodeWithTag("keep_safe").performClick()
        assertThat(opened).isEmpty()
        compose.onNodeWithTag("open_anyway_7").performClick()
        compose.onNodeWithTag("open_confirm").performClick()
        assertThat(opened).containsExactly("https://bit.ly/abc" to true)
    }

    @Test fun theConsentCardTakesEitherAnswer() {
        val answers = mutableListOf<Boolean>()
        show { ConsentCard({ answers.add(it) }, {}) }
        compose.onNodeWithTag("consent_yes").assertIsDisplayed().performClick()
        compose.onNodeWithTag("consent_no").assertIsDisplayed().performClick()
        assertThat(answers).containsExactly(true, false).inOrder()
    }
}
