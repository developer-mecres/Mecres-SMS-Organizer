package com.mecres.smsorganizer

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.SubHeader
import com.mecres.core.ui.str
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.RangeKind
import com.mecres.smsorganizer.finance.RecentTransactions
import com.mecres.smsorganizer.finance.TimeRange
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.finance.TxnOrder
import com.mecres.smsorganizer.finance.TxnSort
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import java.time.LocalDate
import java.time.ZoneId

/** This week, month, year or everything. Shared by the Finance tab and the account screen. */
@Composable
internal fun PeriodChips(range: RangeKind, onRange: (RangeKind) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        val periods = listOf(RangeKind.THIS_WEEK to "fin_this_week", RangeKind.THIS_MONTH to "fin_this_month", RangeKind.THIS_YEAR to "fin_this_year", RangeKind.ALL_TIME to "fin_all_time")
        for ((kind, key) in periods) {
            FilterChip(range == kind, { onRange(kind) }, { Text(str(key)) }, modifier = Modifier.testTag("period_${kind.name}"))
            Spacer(Modifier.width(8.dp))
        }
    }
}

/** All, money in only, money out only. The order is the order of the tabs. */
private val TABS = listOf("account_all" to null, "account_credit" to Direction.IN, "account_debit" to Direction.OUT)

/**
 * The payments of one account. The period, its total credit and debit and the tabs stay at the top; only the list
 * scrolls. The totals cover the whole period, whichever tab is open. The top-right three dots sort the list
 * ([order], newest first by default); amounts sort with the account's own currency first.
 */
@Composable
internal fun AccountScreen(
    accountId: Long,
    finance: FinanceState,
    range: RangeKind,
    onRange: (RangeKind) -> Unit,
    onBack: () -> Unit,
    onCategorize: (Txn) -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    order: TxnOrder = TxnOrder.DEFAULT,
    onOrder: (TxnOrder) -> Unit = {},
    /** Adds Settings to the three dots' menu when given. */
    onSettings: (() -> Unit)? = null,
) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val period = RecentTransactions.range(range, today, zone)
    val mine = finance.txns.filter { it.accountId == accountId }
    val inPeriod = mine.filter { it.postedAtMillis in period }
    // The account's own currency when the period is empty, so the totals read zero instead of disappearing.
    val own = finance.overview.rows.firstOrNull { it.account.id == accountId }?.account?.currency
    // Sorted once per change of data, tab, period or order, not on every recomposition.
    val shown = remember(finance.txns, accountId, period, tab, order, own) {
        val wanted = TABS[tab].second
        TxnSort.sort(if (wanted == null) inPeriod else inPeriod.filter { it.direction == wanted }, order, own)
    }
    val currencies = inPeriod.map { it.money.currency }.distinct().ifEmpty { listOfNotNull(own) }
    Column(modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SubHeader(finance.accountNames[accountId].orEmpty(), onBack, Modifier.testTag("account_back")) }
            TxnOverflowMenu(order, onOrder, onSettings, "account_overflow")
        }
        SmsDisclaimer()
        PeriodChips(range, onRange)
        PeriodTotals(inPeriod, period, currencies)
        TabRow(tab) {
            TABS.forEachIndexed { index, (key, _) ->
                Tab(tab == index, { tab = index }, text = { Text(str(key)) }, modifier = Modifier.testTag(key))
            }
        }
        if (shown.isEmpty()) Text(str("fin_empty"), Modifier.padding(16.dp).testTag("account_empty"))
        // A new list per tab, period and order, so each starts at its top.
        androidx.compose.runtime.key(tab, range, order) {
            LazyColumn(Modifier.weight(1f), state = rememberLazyListState()) {
                itemsIndexed(shown, key = { _, t -> t.id }) { i, t -> TxnRow(t, finance.accountNames, i) { onCategorize(t) } }
            }
        }
    }
}

/** Total credit and debit of [period], one card for each of [currencies]. */
@Composable
internal fun PeriodTotals(txns: List<Txn>, period: TimeRange, currencies: List<String>) {
    for (code in currencies) {
        val summary = RecentTransactions.summarize(txns, period, code)
        Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
            Row(Modifier.padding(12.dp)) {
                Total("account_credit", moneyText(summary.moneyIn.amountMinor, code).orEmpty(), AmountTone.CREDIT, "credit_$code", Modifier.weight(1f).testTag("total_credit_$code"))
                Total("account_debit", moneyText(summary.moneyOut.amountMinor, code).orEmpty(), AmountTone.DEBIT, "debit_$code", Modifier.weight(1f).testTag("total_debit_$code"))
            }
        }
    }
}

@Composable
private fun Total(label: String, amount: String, tone: AmountTone, tag: String, modifier: Modifier) {
    Column(modifier) {
        Text(str(label), style = MaterialTheme.typography.labelMedium)
        // The label says credit or debit, so the colour is not the only cue.
        Text(amount, style = MaterialTheme.typography.titleLarge, color = toneColor(tone),
            modifier = Modifier.testTag("total_amount_$tag").semantics { amountTone = tone.label })
    }
}
