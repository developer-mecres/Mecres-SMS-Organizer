package com.mecres.smsorganizer

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.finance.Direction
import com.mecres.core.common.Money
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.telephony.SpendDetector
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.unit.dp

@RunWith(RobolectricTestRunner::class)
class SpendPromptTest {
    @get:Rule val compose = createComposeRule()
    private val txn = Txn(0, 0, 1_000, Money(25_000, "INR"), Direction.OUT, "CAFE NOIR")

    @Test fun pickingACategoryAndPuttingItOff() {
        var picked: SpendCategory? = null
        var later = false
        compose.setContent { SpendQuestion(txn, onPick = { picked = it }, onLater = { later = true }) }
        compose.onNodeWithTag("spend_${SpendCategory.FOOD.key}").performScrollTo().performClick()
        compose.onNodeWithTag("spend_later").assertIsDisplayed().performClick()
        assertThat(picked).isEqualTo(SpendCategory.FOOD)
        assertThat(later).isTrue()
    }

    @Test @Config(qualifiers = "w320dp-h480dp", fontScale = 1.5f)
    fun onASmallScreenWithLargeTextNotNowStaysAndEveryTileIsReachable() {
        compose.setContent { SpendQuestion(txn, onPick = {}, onLater = {}, shares = true) }
        compose.onNodeWithTag("spend_later").assertIsDisplayed()
        // Every money-out choice (Income is for money in, so it is not asked here).
        for (category in SpendCategory.debitChoices) compose.onNodeWithTag("spend_${category.key}").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(76.dp)
    }

    // ---- Community questions about a shop (Arif, 29 Dec 2026) ----

    private val open = "v:a" to com.mecres.smsorganizer.parse.community.CommunityQuestion(false, emptyList())
    private val disputed = "v:b" to com.mecres.smsorganizer.parse.community.CommunityQuestion(true, listOf("groceries" to 4, "shopping" to 1))

    @Test fun whenToAskAboutAPayment() {
        val yes: (String) -> Boolean = { true }
        val full: (String) -> Boolean = { false }
        assertThat(SpendAsk.decide(known = false, question = null, tryAsk = yes)).isEqualTo(SpendAsk.Decision.ASK)
        assertThat(SpendAsk.decide(known = true, question = null, tryAsk = yes)).isEqualTo(SpendAsk.Decision.SKIP)
        assertThat(SpendAsk.decide(known = false, question = open, tryAsk = yes)).isEqualTo(SpendAsk.Decision.ASK)
        assertThat(SpendAsk.decide(known = true, question = disputed, tryAsk = yes)).isEqualTo(SpendAsk.Decision.DISPUTE)
        // Today's questions used up, or asked before: as if there were no dispute.
        assertThat(SpendAsk.decide(known = true, question = disputed, tryAsk = full)).isEqualTo(SpendAsk.Decision.SKIP)
        assertThat(SpendAsk.decide(known = false, question = disputed, tryAsk = full)).isEqualTo(SpendAsk.Decision.ASK)
    }

    @Test fun anOpenQuestionDoesNotUseUpTodaysQuestions() {
        var used = 0
        SpendAsk.decide(known = false, question = open, tryAsk = { used++; true })
        assertThat(used).isEqualTo(0)
    }

    @Test fun aDisputePutsTheContestedChoicesFirstWithTheirCounts() {
        compose.setContent {
            SpendQuestion(txn, onPick = {}, onLater = {}, shares = true, dispute = listOf(SpendCategory.GROCERIES to 4, SpendCategory.SHOPPING to 1))
        }
        compose.onNodeWithTag("spend_question").assertIsDisplayed()
        compose.onNodeWithTag("spend_votes_${SpendCategory.GROCERIES.key}", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("spend_votes_${SpendCategory.SHOPPING.key}", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("spend_votes_${SpendCategory.FOOD.key}", useUnmergedTree = true).assertDoesNotExist()
        val groceries = compose.onNodeWithTag("spend_${SpendCategory.GROCERIES.key}").fetchSemanticsNode().boundsInRoot
        val food = compose.onNodeWithTag("spend_${SpendCategory.FOOD.key}").fetchSemanticsNode().boundsInRoot
        assertThat(groceries.top).isLessThan(food.top)
        compose.onNodeWithTag("spend_later").assertIsDisplayed()
    }

    @Test fun withoutADisputeNoCountIsShown() {
        compose.setContent { SpendQuestion(txn, onPick = {}, onLater = {}) }
        compose.onNodeWithTag("spend_votes_${SpendCategory.GROCERIES.key}", useUnmergedTree = true).assertDoesNotExist()
    }

    /** A made-up bank text. Money received or ordinary talk must not raise the question. */
    @Test fun onlySpendingIsAsked() {
        val detector = SpendDetector(RuntimeEnvironment.getApplication())
        val now = System.currentTimeMillis()
        val spent = detector.detect("VM-HDFCBK", "Rs.250.00 debited from a/c XX1234 to CAFE NOIR on 01-01-26. UPI Ref 123456789012", now, now)
        assertThat(spent?.money?.amountMinor).isEqualTo(25_000)
        assertThat(detector.detect("VM-HDFCBK", "Rs.250.00 credited to a/c XX1234. UPI Ref 123456789012", now, now)).isNull()
        assertThat(detector.detect("+15550100", "see you at 5", now, now)).isNull()
    }
}
