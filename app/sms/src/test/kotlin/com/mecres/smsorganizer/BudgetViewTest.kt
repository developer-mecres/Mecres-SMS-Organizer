package com.mecres.smsorganizer

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.finance.Budget
import com.mecres.smsorganizer.finance.BudgetScope
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BudgetViewTest {
    @get:Rule val compose = createComposeRule()

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        compose.setContent { CompositionLocalProvider(LocalStrings provides strings) { content() } }
    }

    @Test fun showsSpendingAgainstTheLimitAndOpensARow() {
        var edited: SpendCategory? = SpendCategory.OTHER
        val month = YearMonth.of(1970, 1)
        val spending = listOf(Txn(1, 1, 0, Money(15_000, "USD"), Direction.OUT, "uber", categoryId = SpendCategory.TRANSPORT.id))
        val budgets = listOf(Budget(1, BudgetScope.OVERALL, null, Money(10_000, "USD")))
        show { LazyColumn { budgetRows(spending, budgets, "USD", month, ZoneOffset.UTC) { edited = it } } }
        compose.onNodeWithText("over limit").assertIsDisplayed()
        compose.onNodeWithTag("budget_overall").performClick()
        assertThat(edited).isNull()
        compose.onNodeWithTag("budget_transport").assertIsDisplayed()
    }

    @Test fun aLimitMustBeAboveZero() {
        var saved: Long? = -1
        show { LimitDialog(null, "USD", null, { saved = it }, {}) }
        compose.onNodeWithTag("limit_save").assertIsNotEnabled()
        compose.onNodeWithTag("limit_amount").performTextInput("250")
        compose.onNodeWithTag("limit_save").performClick()
        assertThat(saved).isEqualTo(25_000)
    }
}
