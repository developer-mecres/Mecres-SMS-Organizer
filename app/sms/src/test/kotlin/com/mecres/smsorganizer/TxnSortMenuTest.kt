package com.mecres.smsorganizer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.finance.Account
import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.FinanceOverview
import com.mecres.smsorganizer.finance.RangeKind
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.finance.TxnOrder
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Arif's request (29 Dec 2026): the top-right three dots of every list of transactions offer four orders.
 * Written before the menu. A tall screen so every row of the short lists is on screen at once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class TxnSortMenuTest {
    @get:Rule val compose = createComposeRule()

    private val strings by lazy { ResourceStrings(ApplicationProvider.getApplicationContext()) }
    private val day = 86_400_000L
    private val now = System.currentTimeMillis()
    private val grocery = SpendCategory.GROCERIES.id

    private fun txn(id: Long, daysAgo: Long, minor: Long, dir: Direction = Direction.OUT, account: Long = 1, currency: String = "USD") =
        Txn(id, account, now - daysAgo * day, Money(minor, currency), dir, "shop$id", categoryId = grocery.takeIf { dir == Direction.OUT })

    // Newest first by default: 1, 2, 3, 4. By size: 3 < 1 < 4 < 2.
    private val txns = listOf(txn(1, 1, 5_000), txn(2, 2, 90_000, Direction.IN), txn(3, 3, 700), txn(4, 4, 25_000))
    private val finance = FinanceState(
        FinanceOverview.compute(listOf(Account(1, "Bank", AccountType.SAVINGS, "1234", "USD", "US")), emptyList()),
        txns, mapOf(1L to "Bank ··1234"), spending = txns.filter { it.direction == Direction.OUT },
    )

    private var settingsOpened = 0
    private val sorted = mutableListOf<Pair<TxnListView, TxnOrder>>()

    private fun showFinance(start: Map<TxnListView, TxnOrder> = emptyMap()) = compose.setContent {
        var orders by remember { mutableStateOf(start) }
        CompositionLocalProvider(LocalStrings provides strings) {
            FinanceScreen(
                OrganizerState(finance = finance), {}, {}, {},
                onMenu = { settingsOpened++ },
                sortOrders = orders, onSort = { v, o -> sorted += v to o; orders = orders + (v to o) },
            )
        }
    }

    /** The ids of the transaction rows on screen, top to bottom. */
    private fun shown(): List<Long> = compose.onAllNodes(SemanticsMatcher("a transaction row") { n ->
        n.config.getOrNull(SemanticsProperties.TestTag)?.let { Regex("txn_\\d+").matches(it) } == true
    }).fetchSemanticsNodes().sortedBy { it.boundsInRoot.top }.map { it.config[SemanticsProperties.TestTag].removePrefix("txn_").toLong() }

    private fun pick(order: TxnOrder, overflow: String = "finance_overflow") {
        compose.onNodeWithTag(overflow).performClick()
        compose.onNodeWithTag("sort_${order.name}").assertIsDisplayed().performClick()
        compose.waitForIdle()
        // The menu closes after a choice.
        compose.onNodeWithTag("sort_${order.name}").assertDoesNotExist()
    }

    private fun openRecent() {
        compose.onNodeWithTag("fin_txns").performClick()
        compose.onNodeWithTag("period_ALL_TIME").performClick()
    }

    @Test fun recentTransactionsOffersAllFourOrdersWithTheActiveOneTicked() {
        showFinance()
        openRecent()
        compose.onNodeWithTag("finance_overflow").assertIsDisplayed().performClick()
        compose.onNodeWithTag("sort_title").assertIsDisplayed()
        compose.onNodeWithTag("sort_DATE_NEWEST").assertIsDisplayed().assertIsSelected()
        for (o in listOf(TxnOrder.DATE_OLDEST, TxnOrder.AMOUNT_LOW_HIGH, TxnOrder.AMOUNT_HIGH_LOW)) compose.onNodeWithTag("sort_${o.name}").assertIsDisplayed().assertIsNotSelected()
        compose.onNodeWithTag("sort_label_DATE_NEWEST", useUnmergedTree = true).assertTextEquals(strings.get("sort_date_newest"))
        compose.onNodeWithTag("sort_label_DATE_OLDEST", useUnmergedTree = true).assertTextEquals(strings.get("sort_date_oldest"))
        compose.onNodeWithTag("sort_label_AMOUNT_LOW_HIGH", useUnmergedTree = true).assertTextEquals(strings.get("sort_amount_low_high"))
        compose.onNodeWithTag("sort_label_AMOUNT_HIGH_LOW", useUnmergedTree = true).assertTextEquals(strings.get("sort_amount_high_low"))
    }

    @Test fun recentTransactionsReordersForEveryChoice() {
        showFinance()
        openRecent()
        assertThat(shown()).containsExactly(1L, 2L, 3L, 4L).inOrder()
        pick(TxnOrder.DATE_OLDEST); assertThat(shown()).containsExactly(4L, 3L, 2L, 1L).inOrder()
        pick(TxnOrder.AMOUNT_LOW_HIGH); assertThat(shown()).containsExactly(3L, 1L, 4L, 2L).inOrder()
        pick(TxnOrder.AMOUNT_HIGH_LOW); assertThat(shown()).containsExactly(2L, 4L, 1L, 3L).inOrder()
        pick(TxnOrder.DATE_NEWEST); assertThat(shown()).containsExactly(1L, 2L, 3L, 4L).inOrder()
        assertThat(sorted.map { it.first }.distinct()).containsExactly(TxnListView.RECENT)
    }

    @Test fun aSavedOrderIsUsedWhenTheScreenOpens() {
        showFinance(mapOf(TxnListView.RECENT to TxnOrder.AMOUNT_HIGH_LOW))
        openRecent()
        assertThat(shown()).containsExactly(2L, 4L, 1L, 3L).inOrder()
        compose.onNodeWithTag("finance_overflow").performClick()
        compose.onNodeWithTag("sort_AMOUNT_HIGH_LOW").assertIsSelected()
    }

    @Test fun theCategoryListOnTheOverviewHasItsOwnOrder() {
        showFinance(mapOf(TxnListView.RECENT to TxnOrder.AMOUNT_HIGH_LOW))
        compose.onNodeWithTag("period_ALL_TIME").performClick()
        compose.onNodeWithTag("bar_${SpendCategory.GROCERIES.key}").performClick()
        // Only money out counts as spending: 1, 3, 4, newest first, whatever Recent Transactions uses.
        assertThat(shown()).containsExactly(1L, 3L, 4L).inOrder()
        pick(TxnOrder.AMOUNT_HIGH_LOW)
        assertThat(shown()).containsExactly(4L, 1L, 3L).inOrder()
        assertThat(sorted.last()).isEqualTo(TxnListView.CATEGORY to TxnOrder.AMOUNT_HIGH_LOW)
    }

    @Test fun settingsStaysInTheMenuOnEveryFinanceView() {
        showFinance()
        for (view in listOf("fin_txns", "fin_budget")) {
            compose.onNodeWithTag(view).performClick()
            compose.onNodeWithTag("finance_overflow").performClick()
            compose.onNodeWithTag("menu_settings").assertIsDisplayed().performClick()
        }
        assertThat(settingsOpened).isEqualTo(2)
    }

    @Test fun theBudgetViewListsNoTransactionsSoItOffersNoSorting() {
        showFinance()
        compose.onNodeWithTag("fin_budget").performClick()
        compose.onNodeWithTag("finance_overflow").performClick()
        compose.onNodeWithTag("menu_settings").assertIsDisplayed()
        compose.onNodeWithTag("sort_DATE_NEWEST").assertDoesNotExist()
    }

    @Test fun anEmptyListStillOffersTheMenu() {
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) { FinanceScreen(OrganizerState(), {}, {}, {}) }
        }
        openRecent()
        compose.onNodeWithTag("finance_overflow").performClick()
        compose.onNodeWithTag("sort_AMOUNT_LOW_HIGH").assertIsDisplayed().performClick()
        assertThat(shown()).isEmpty()
    }

    @Test fun theAccountScreenHasTheMenuAndKeepsTheTabFilter() {
        val today = LocalDate.now(ZoneOffset.UTC)
        compose.setContent {
            var order by remember { mutableStateOf(TxnOrder.DATE_NEWEST) }
            CompositionLocalProvider(LocalStrings provides strings) {
                AccountScreen(1, finance, RangeKind.ALL_TIME, {}, {}, {}, order = order, onOrder = { sorted += TxnListView.ACCOUNT to it; order = it }, today = today, zone = ZoneOffset.UTC)
            }
        }
        assertThat(shown()).containsExactly(1L, 2L, 3L, 4L).inOrder()
        pick(TxnOrder.AMOUNT_LOW_HIGH, "account_overflow")
        assertThat(shown()).containsExactly(3L, 1L, 4L, 2L).inOrder()
        compose.onNodeWithTag("account_debit").performClick()
        assertThat(shown()).containsExactly(3L, 1L, 4L).inOrder()
        compose.onNodeWithTag("account_overflow").performClick()
        compose.onNodeWithTag("sort_AMOUNT_LOW_HIGH").assertIsSelected()
        compose.onNodeWithTag("menu_settings").assertDoesNotExist() // no Settings is passed here
    }

    @Test fun theAccountScreenGroupsCurrenciesWhenSortingByAmount() {
        val mixed = finance.copy(txns = listOf(txn(1, 1, 500, currency = "INR"), txn(2, 2, 900), txn(3, 3, 100), txn(4, 4, 50_000, currency = "INR")))
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                AccountScreen(1, mixed, RangeKind.ALL_TIME, {}, {}, {}, order = TxnOrder.AMOUNT_HIGH_LOW, today = LocalDate.now(ZoneOffset.UTC), zone = ZoneOffset.UTC)
            }
        }
        // The account's own currency (USD) first, then rupees; never 50,000 paise above 900 cents as if comparable.
        assertThat(shown()).containsExactly(2L, 3L, 4L, 1L).inOrder()
    }
}
