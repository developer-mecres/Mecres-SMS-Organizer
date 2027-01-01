package com.mecres.smsorganizer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.telemetry.FeedbackSurvey
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.finance.Account
import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.CategorySuggestion
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.FinanceOverview
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.SuggestionReason
import com.mecres.smsorganizer.finance.Txn
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Transfer suggestions on screen, Transfer on money out, and "Suggest one" in the category picker
 * (REQUESTS.md T-07 to T-09, F-02).
 */
@RunWith(RobolectricTestRunner::class)
class TransferSuggestionUiTest {
    @get:Rule val compose = createComposeRule()
    private val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
    private val now = System.currentTimeMillis()
    private val accounts = listOf(Account(1, "HDFC", AccountType.SAVINGS, "2083", "INR", "IN"), Account(2, "ICICI", AccountType.SAVINGS, "1111", "INR", "IN"))
    private val names = mapOf(1L to "HDFC ··2083", 2L to "ICICI ··1111")
    private val out = Txn(1, 1, now, Money(25_000_00, "INR"), Direction.OUT, "TO SELF")
    private val inn = Txn(2, 2, now + 60_000, Money(25_000_00, "INR"), Direction.IN, "FROM SELF")
    private val pair = CategorySuggestion(SuggestionReason.OWN_ACCOUNTS, SpendCategory.TRANSFER, listOf(1, 2), "pair:x")

    private fun show(
        suggestions: List<CategorySuggestion>, txns: List<Txn> = listOf(out, inn),
        accepted: MutableList<CategorySuggestion> = mutableListOf(), dismissed: MutableList<CategorySuggestion> = mutableListOf(),
        picked: MutableList<SpendCategory> = mutableListOf(), suggest: () -> Unit = {},
    ) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides strings) {
            MecresTheme {
                FinanceScreen(
                    OrganizerState(finance = FinanceState(FinanceOverview.compute(accounts, emptyList()), txns, names, suggestions = suggestions)), {}, {}, {},
                    onSetCategory = { _, c -> picked += c }, onAcceptSuggestion = { accepted += it }, onDismissSuggestion = { dismissed += it },
                    onSuggestCategory = suggest,
                )
            }
        }
    }

    @Test fun aPairIsShownAsAQuestionAndChangesNothingUntilAccepted() {
        val accepted = mutableListOf<CategorySuggestion>(); val picked = mutableListOf<SpendCategory>()
        show(listOf(pair), accepted = accepted, picked = picked)
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("suggestion_0").assertIsDisplayed()
        compose.onNodeWithText("Transfer between your accounts?").assertIsDisplayed()
        assertThat(picked).isEmpty()
        compose.onNodeWithTag("suggestion_accept_0").performClick()
        assertThat(accepted).containsExactly(pair)
    }

    @Test fun noMeansNotATransfer() {
        val dismissed = mutableListOf<CategorySuggestion>()
        show(listOf(pair), dismissed = dismissed)
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("suggestion_dismiss_0").performClick()
        assertThat(dismissed).containsExactly(pair)
    }

    @Test fun cardBillsAndSendersHaveTheirOwnQuestion() {
        show(listOf(
            CategorySuggestion(SuggestionReason.CARD_BILL, SpendCategory.TRANSFER, listOf(1), "card:x"),
            CategorySuggestion(SuggestionReason.SAME_SENDER, SpendCategory.INCOME, listOf(2), "sender:x"),
        ))
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithText("Credit card bill paid?").assertIsDisplayed()
        compose.onNodeWithText("Income from this sender?").performScrollTo().assertIsDisplayed()
    }

    @Test fun aSuggestionForPaymentsOutsideThePeriodIsNotShown() {
        val old = listOf(out.copy(postedAtMillis = 0), inn.copy(postedAtMillis = 60_000))
        show(listOf(pair), txns = old)
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("suggestion_0").assertDoesNotExist()
    }

    @Test fun moneyOutCanBeTaggedAsATransfer() {
        val picked = mutableListOf<SpendCategory>()
        show(emptyList(), picked = picked)
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("txn_1").performClick()
        compose.onNodeWithText("Transfer (not counted)").performScrollTo().performClick()
        assertThat(picked).containsExactly(SpendCategory.TRANSFER)
    }

    @Test fun theCategoryPickerOffersToSuggestOne() {
        var asked = 0
        show(emptyList(), suggest = { asked++ })
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("txn_1").performClick()
        compose.onNodeWithTag("suggest_category_link").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Don't see your category? Suggest one").assertExists()
        compose.onNodeWithTag("suggest_category_link").performClick()
        assertThat(asked).isEqualTo(1)
    }

    // Primary action always visible (CLAUDE.md): Cancel stays on screen while the long list scrolls.
    @Config(qualifiers = "w320dp-h480dp")
    @Test fun onASmallPhoneCancelStaysVisible() {
        show(emptyList())
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("txn_1").performClick()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test fun theFeedbackTopicIsSentByItsOwnName() {
        var texts: com.mecres.core.ui.FeedbackTexts? = null
        compose.setContent { CompositionLocalProvider(LocalStrings provides strings) { texts = feedbackTexts() } }
        val t = texts!!
        assertThat(t.sentCategories).hasSize(t.categories.size)
        assertThat(t.sentCategories[t.categories.indexOf("Suggest a new category")]).isEqualTo(FeedbackSurvey.NEW_CATEGORY)
        assertThat(t.sentCategories[t.categories.indexOf("Other")]).isEqualTo("Other")
        assertThat(t.sentCategories.take(5)).containsExactlyElementsIn(FeedbackSurvey.CATEGORIES.take(5)).inOrder()
        assertThat(NEW_CATEGORY_TOPIC).isEqualTo(t.categories.indexOf("Suggest a new category"))
    }
}
