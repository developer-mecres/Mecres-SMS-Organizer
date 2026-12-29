package com.mecres.smsorganizer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.finance.Account
import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.BalanceSnapshot
import com.mecres.smsorganizer.finance.FinanceOverview
import com.mecres.smsorganizer.finance.RangeKind
import com.mecres.smsorganizer.finance.Txn
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AccountScreenTest {
    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.of(2026, 3, 18)
    private fun at(month: Int, day: Int) = LocalDate.of(2026, month, day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun txn(id: Long, account: Long, time: Long, minor: Long, direction: Direction) = Txn(id, account, time, Money(minor, "USD"), direction, "shop$id")

    private val finance = FinanceState(
        FinanceOverview.compute(listOf(Account(1, "Bank", AccountType.SAVINGS, "1234", "USD", "US")), emptyList()),
        listOf(
            txn(1, 1, at(3, 17), 5_000, Direction.IN), txn(2, 1, at(3, 16), 2_000, Direction.OUT),
            txn(3, 1, at(3, 2), 700, Direction.OUT), txn(4, 2, at(3, 17), 9_900, Direction.OUT),
        ),
        mapOf(1L to "Bank ··1234"),
    )

    private var backs = 0

    private fun show() {
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        compose.setContent {
            var range by androidx.compose.runtime.remember { mutableStateOf(RangeKind.THIS_MONTH) }
            CompositionLocalProvider(LocalStrings provides strings) {
                AccountScreen(1, finance, range, { range = it }, { backs++ }, {}, today = today, zone = ZoneOffset.UTC)
            }
        }
    }

    private fun totals(credit: Long, debit: Long) {
        compose.onNodeWithTag("total_credit_USD", useUnmergedTree = false).assertIsDisplayed()
        compose.onNodeWithTag("total_credit_USD", useUnmergedTree = true).onChildAt(1).assertTextContains(moneyText(credit, "USD")!!)
        compose.onNodeWithTag("total_debit_USD", useUnmergedTree = true).onChildAt(1).assertTextContains(moneyText(debit, "USD")!!)
    }

    // A popular phone size: the default test screen (320x470dp) is smaller than any phone in the size list, and the
    // amounts note now sits above the list.
    @Test @org.robolectric.annotation.Config(qualifiers = "w411dp-h891dp") fun showsOnlyThisAccountWithTotalsAndTabs() {
        show()
        totals(5_000, 2_700)
        for (id in 1..3) compose.onNodeWithTag("txn_$id").assertIsDisplayed()
        compose.onNodeWithTag("txn_4").assertDoesNotExist()
        compose.onNodeWithTag("account_credit").performClick()
        compose.onNodeWithTag("txn_1").assertIsDisplayed()
        compose.onNodeWithTag("txn_2").assertDoesNotExist()
        compose.onNodeWithTag("account_debit").performClick()
        compose.onNodeWithTag("txn_1").assertDoesNotExist()
        compose.onNodeWithTag("txn_3").assertIsDisplayed()
    }

    @Test fun thePeriodChangesTheListAndTheTotals() {
        show()
        compose.onNodeWithTag("period_THIS_WEEK").performClick()
        totals(5_000, 2_000)
        compose.onNodeWithTag("txn_3").assertDoesNotExist()
    }

    @Test fun theOverviewTotalsEveryAccount() {
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        val now = System.currentTimeMillis()
        val txns = listOf(txn(1, 1, now, 5_000, Direction.IN), txn(2, 2, now, 2_000, Direction.OUT), txn(3, 1, now, 700, Direction.OUT))
        val rows = FinanceOverview.compute(listOf(Account(1, "Bank", AccountType.SAVINGS, "1234", "USD", "US")), emptyList())
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                FinanceScreen(OrganizerState(finance = FinanceState(rows, txns, mapOf(1L to "Bank ··1234"))), {}, {}, {})
            }
        }
        totals(5_000, 2_700)
    }

    @Test @org.robolectric.annotation.Config(qualifiers = "w411dp-h891dp") fun overviewListsBanksThenCardsWithWhatWasSpent() {
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        val accounts = listOf(
            Account(9, "Bank", AccountType.CHECKING, null, "USD", "US"), Account(1, "Bank", AccountType.SAVINGS, "1234", "USD", "US"),
            Account(2, "Bank", AccountType.CREDIT, "9999", "USD", "US"),
        )
        val txns = listOf(txn(1, 2, System.currentTimeMillis(), 4_200, Direction.OUT))
        val names = mapOf(9L to "Bank", 1L to "Bank ··1234", 2L to "Bank ··9999")
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                FinanceScreen(OrganizerState(finance = FinanceState(FinanceOverview.compute(accounts, emptyList()), txns, names)), {}, {}, {})
            }
        }
        compose.onNodeWithTag("head_fin_accounts").assertIsDisplayed()
        compose.onNodeWithTag("head_fin_credit_cards").assertIsDisplayed()
        compose.onNodeWithTag("account_9").assertDoesNotExist()
        compose.onNodeWithTag("account_2", useUnmergedTree = false).assertTextContains(moneyText(4_200, "USD")!!)
    }

    @Test @org.robolectric.annotation.Config(qualifiers = "w411dp-h891dp") fun balancesStayHiddenUntilSwitchedOn() {
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        val account = Account(1, "Bank", AccountType.SAVINGS, "1234", "USD", "US")
        val fact = BalanceSnapshot(1, System.currentTimeMillis(), Money(123_400, "USD"), null)
        val state = OrganizerState(finance = FinanceState(FinanceOverview.compute(listOf(account), listOf(fact)), emptyList(), mapOf(1L to "Bank ··1234")))
        compose.setContent {
            var shown by androidx.compose.runtime.remember { mutableStateOf(false) }
            CompositionLocalProvider(LocalStrings provides strings) {
                FinanceScreen(state, {}, {}, {}, showBalance = shown, onShowBalance = { shown = it })
            }
        }
        compose.onNodeWithTag("account_1").assertTextContains(HIDDEN)
        compose.onNodeWithTag("show_balance").performClick()
        compose.onNodeWithTag("account_1").assertTextContains(moneyText(123_400, "USD")!!)
        compose.onNodeWithTag("privacy_footer").assertIsDisplayed()
    }

    @Test fun theDateIsDayAndMonthOnly() {
        val noon = LocalDate.of(2026, 12, 29).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertThat(shortDate(noon, java.util.Locale.UK)).doesNotContain("2026")
        assertThat(shortDate(noon, java.util.Locale.UK)).contains("29")
    }

    @Test fun financeHasTheThreeDotMenu() {
        val strings = ResourceStrings(ApplicationProvider.getApplicationContext())
        var opened = 0
        compose.setContent { CompositionLocalProvider(LocalStrings provides strings) { FinanceScreen(OrganizerState(), {}, {}, {}, onMenu = { opened++ }) } }
        compose.onNodeWithTag("finance_overflow").assertIsDisplayed().performClick()
        // The three dots open a menu (sorting, 29 Dec 2026); Settings is its last item.
        assertThat(opened).isEqualTo(0)
        compose.onNodeWithTag("menu_settings").assertIsDisplayed().performClick()
        assertThat(opened).isEqualTo(1)
    }

    @Test fun backReturns() {
        show()
        compose.onNodeWithTag("account_back").performClick()
        assertThat(backs).isEqualTo(1)
    }
}
