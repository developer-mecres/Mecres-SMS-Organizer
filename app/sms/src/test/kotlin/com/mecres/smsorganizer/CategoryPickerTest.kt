package com.mecres.smsorganizer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.core.common.Money
import com.mecres.core.designsystem.MecresTheme
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.finance.Account
import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.FinanceOverview
import com.mecres.smsorganizer.finance.RangeKind
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The new category list, Ignore, and suggesting a category in feedback (REQUESTS.md C2-01 to C2-09, F-01). */
@RunWith(RobolectricTestRunner::class)
class CategoryPickerTest {
    @get:Rule val compose = createComposeRule()
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val strings = ResourceStrings(ctx)
    private val now = System.currentTimeMillis()

    private fun state(vararg t: Txn) = OrganizerState(
        finance = FinanceState(FinanceOverview.compute(listOf(Account(1, "HDFC", AccountType.SAVINGS, "2083", "INR", "IN")), emptyList()), t.toList(), mapOf(1L to "HDFC ··2083")),
    )

    private fun finance(t: Txn, onPick: (SpendCategory) -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides strings) {
            MecresTheme { FinanceScreen(state(t), {}, {}, {}, onSetCategory = { _, c -> onPick(c) }) }
        }
    }

    @Test fun moneyOutOffersTheNewCategoriesTransferAndIgnoreButNotIncome() {
        val picked = mutableListOf<SpendCategory>()
        finance(Txn(1, 1, now, Money(950_00, "INR"), Direction.OUT, "SHOP")) { picked += it }
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("txn_1").performClick()
        compose.onNodeWithText("Housing (Rent/maintenance)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Holiday/Vacation").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Income").assertDoesNotExist()
        compose.onNodeWithText("Ignore").performScrollTo().performClick()
        assertThat(picked).containsExactly(SpendCategory.IGNORE)
    }

    @Test fun moneyInOffersIncomeTransferIgnoreAndMoneyIn() {
        val picked = mutableListOf<SpendCategory>()
        finance(Txn(1, 1, now, Money(90_000_00, "INR"), Direction.IN, "ACME PAYROLL")) { picked += it }
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("txn_1").performClick()
        for (tag in listOf("credit_choice_income", "credit_choice_transfer", "credit_choice_ignore", "credit_choice_money_in")) compose.onNodeWithTag(tag).assertExists()
        compose.onNodeWithTag("credit_choice_income").performClick()
        assertThat(picked).containsExactly(SpendCategory.INCOME)
    }

    @Test fun anIgnoredTransactionIsMutedAndLabelled() {
        val t = Txn(1, 1, now, Money(500_00, "INR"), Direction.OUT, "AMAZON", categoryId = SpendCategory.IGNORE.id)
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                MecresTheme { AccountScreen(1, state(t).finance, RangeKind.ALL_TIME, {}, {}, {}, today = LocalDate.now(ZoneOffset.UTC), zone = ZoneOffset.UTC) }
            }
        }
        val amount = compose.onNodeWithTag("amount_1", useUnmergedTree = true).fetchSemanticsNode()
        assertThat(amount.config[AmountToneKey]).isEqualTo("ignored")
        assertThat(amount.config[SemanticsProperties.Text].joinToString()).doesNotContain("−")
        assertThat(compose.onNodeWithTag("ignored_icon_1", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()).isEqualTo("Ignored")
        val credit = compose.onNodeWithTag("total_amount_debit_INR", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()
        assertThat(credit).isEqualTo(moneyText(0, "INR"))
    }

    @Test fun incomeAndIgnoreAreNeverShared() {
        val out = Txn(1, 1, now, Money(1, "INR"), Direction.OUT, "X")
        assertThat(shareableChoice(out, SpendCategory.IGNORE)).isFalse()
        assertThat(shareableChoice(out, SpendCategory.INCOME)).isFalse()
        assertThat(shareableChoice(out, SpendCategory.HOUSING)).isTrue()
    }

    @Test fun feedbackHasASuggestANewCategoryTopic() {
        var topics: List<String> = emptyList()
        compose.setContent { CompositionLocalProvider(LocalStrings provides strings) { topics = feedbackTexts().categories } }
        compose.waitForIdle()
        assertThat(topics).contains("Suggest a new category")
    }

    /** Every category name has a natural translation in every app language (no English fallback on screen). */
    @Test fun everyCategoryIsTranslatedEverywhere() {
        val res = File("src/main/res")
        val keys = SpendCategory.entries.map { "fin_cat_${it.key}" }
        val dirs = res.listFiles { f -> f.isDirectory && f.name.startsWith("values-") && File(f, "strings.xml").exists() }!!
        assertThat(dirs.size).isEqualTo(119) // 120 app languages minus English (Dec 30 2026)
        fun names(dir: File): Map<String, String> = dir.listFiles { f -> f.name.endsWith(".xml") }!!.flatMap { f ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
            val list = doc.getElementsByTagName("string")
            (0 until list.length).map { list.item(it) }.map { it.attributes.getNamedItem("name").nodeValue to it.textContent }
        }.toMap()
        val english = names(File(res, "values"))
        for (k in keys) assertWithMessage("English $k").that(english[k]).isNotEmpty()
        assertThat(english["fin_cat_travel"]).isEqualTo("Holiday/Vacation")
        assertThat(english["fin_cat_housing"]).isEqualTo("Housing (Rent/maintenance)")
        for (d in dirs) {
            val n = names(d)
            for (k in keys) assertWithMessage("${d.name} $k").that(n[k].orEmpty()).isNotEmpty()
        }
    }
}
