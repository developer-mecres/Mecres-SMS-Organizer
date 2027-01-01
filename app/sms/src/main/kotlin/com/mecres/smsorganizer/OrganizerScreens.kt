package com.mecres.smsorganizer

import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.CategorySuggestion
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.finance.TxnOrder
import com.mecres.smsorganizer.finance.TxnSort
import androidx.compose.foundation.lazy.rememberLazyListState
import java.time.YearMonth
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import com.mecres.core.designsystem.LocalMecresColors
import androidx.compose.foundation.horizontalScroll
import com.mecres.core.common.reporting
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mecres.core.common.Money
import com.mecres.core.ui.StringLookup
import com.mecres.core.ui.str
import com.mecres.smsorganizer.data.DbState
import com.mecres.smsorganizer.finance.RangeKind
import com.mecres.smsorganizer.finance.RecentTransactions
import com.mecres.smsorganizer.finance.SpendBreakdown
import com.mecres.smsorganizer.parse.AmountParser
import com.mecres.smsorganizer.reminders.Reminder
import com.mecres.smsorganizer.reminders.ReminderKind
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import kotlinx.coroutines.launch

fun moneyText(amountMinor: Long?, currency: String?): String? = if (amountMinor == null || currency == null) null else text(Money(amountMinor, currency))

private fun text(m: Money): String = reporting("OrganizerScreens.1") {
    NumberFormat.getCurrencyInstance().apply { this.currency = Currency.getInstance(m.currency) }.format(BigDecimal(m.toDecimalString()))
}.getOrDefault("${m.currency} ${m.toDecimalString()}")

fun dayText(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
internal fun dateOf(millis: Long) = dayText(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay())

fun reminderTitle(strings: StringLookup, kind: String, title: String): String = when (kind) {
    ReminderKind.TRAIN.name -> strings.get("rem_train", title)
    ReminderKind.FLIGHT.name -> strings.get("rem_flight", title)
    else -> title
}

/**
 * Shown above either tab when its data is missing or cannot update. The buttons do not scroll.
 * [onRestoreBackup] opens the backup screen; restoring needs a working database, so it is offered only together with
 * starting fresh (for example after a reinstall whose kept data cannot be opened, docs/keep-app-data.md).
 */
@Composable
private fun Problems(state: OrganizerState, onMakeDefault: () -> Unit, onRetry: () -> Unit, onRebuild: () -> Unit, onRestoreBackup: (() -> Unit)? = null) {
    var confirm by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    if (!state.isDefault) TextButton(onClick = onMakeDefault, modifier = Modifier.padding(horizontal = 8.dp)) { Text(str("perm_set_default")) }
    if (state.db == DbState.KeyLost || state.db == DbState.Failed) {
        Column(Modifier.padding(16.dp)) {
            Text(str("db_error"))
            Row {
                TextButton(onClick = onRetry, modifier = Modifier.testTag("db_retry")) { Text(str("db_retry")) }
                if (state.db == DbState.KeyLost) TextButton(onClick = { confirm = true }, modifier = Modifier.testTag("db_rebuild")) { Text(str("db_rebuild")) }
            }
            // Its own line: three buttons in one row do not fit small phones or large text.
            if (state.db == DbState.KeyLost && onRestoreBackup != null) {
                TextButton(onClick = { confirmRestore = true }, modifier = Modifier.testTag("db_restore")) { Text(str("db_restore")) }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(str("db_rebuild")) },
        text = { Text(str("db_rebuild_confirm")) },
        confirmButton = { TextButton(onClick = { confirm = false; onRebuild() }, modifier = Modifier.testTag("db_rebuild_confirm")) { Text(str("common_ok")) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(str("common_cancel")) } },
    )
    if (confirmRestore && onRestoreBackup != null) AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text(str("db_restore")) },
        // Scrolls on small screens and large text, so the buttons stay in view.
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(str("db_restore_body")) } },
        confirmButton = {
            TextButton(onClick = { confirmRestore = false; onRebuild(); onRestoreBackup() }, modifier = Modifier.testTag("db_restore_confirm")) { Text(str("common_ok")) }
        },
        dismissButton = { TextButton(onClick = { confirmRestore = false }, modifier = Modifier.testTag("db_restore_cancel")) { Text(str("common_cancel")) } },
    )
}

@Composable
private fun Heading(text: String, overdue: Boolean = false) =
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold,
        color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(22.dp, 14.dp, 22.dp, 6.dp))

@Composable
fun RemindersScreen(
    state: OrganizerState,
    onDone: (Reminder, Boolean) -> Unit,
    onAdd: () -> Unit,
    onMakeDefault: () -> Unit,
    onRetry: () -> Unit,
    onRebuild: () -> Unit,
    /** Start fresh, then open the backup screen (unreadable data only). */
    onRestoreBackup: (() -> Unit)? = null,
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val paid = str("rem_paid")
    val done = str("rem_done")
    val undo = str("common_undo")
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Text(str("nav_reminders"), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(18.dp, 14.dp, 16.dp, 8.dp))
            Problems(state, onMakeDefault, onRetry, onRebuild, onRestoreBackup)
            val sections = listOf("rem_overdue" to state.reminders.overdue, "rem_today" to state.reminders.today, "rem_upcoming" to state.reminders.upcoming)
            if (state.db is DbState.Ready && sections.all { it.second.isEmpty() }) Text(str("rem_empty"), Modifier.padding(16.dp))
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 96.dp)) {
                for ((key, list) in sections) {
                    if (list.isEmpty()) continue
                    item(key) { Heading(str("rem_section_count", str(key), list.size), overdue = key == "rem_overdue") }
                    items(list, key = { it.id }) { r ->
                        val title = when (r.kind) {
                            ReminderKind.TRAIN -> str("rem_train", r.title)
                            ReminderKind.FLIGHT -> str("rem_flight", r.title)
                            else -> r.title
                        }
                        val late = key == "rem_overdue"
                        ListItem(
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).clip(MaterialTheme.shapes.medium)
                                .then(if (late) Modifier.border(1.5.dp, MaterialTheme.colorScheme.error, MaterialTheme.shapes.medium) else Modifier),
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                            leadingContent = { ReminderIcon(r.kind, late) },
                            headlineContent = { Text(title, fontWeight = FontWeight.Bold) },
                            supportingContent = {
                                Text(listOfNotNull(dayText(r.dueDate.toEpochDay()), r.amount?.let(::text)).joinToString(" · "),
                                    color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            trailingContent = {
                                OutlinedButton(
                                    onClick = {
                                        onDone(r, true)
                                        scope.launch {
                                            val result = snackbar.showSnackbar(if (r.kind == ReminderKind.BILL) paid else done, undo, duration = SnackbarDuration.Long)
                                            if (result == SnackbarResult.ActionPerformed) onDone(r, false)
                                        }
                                    },
                                    modifier = Modifier.testTag("done_${r.id}"),
                                ) { Text(str(if (r.kind == ReminderKind.BILL) "rem_mark_paid" else "rem_done")) }
                            },
                        )
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalAlignment = Alignment.End) {
            if (state.db is DbState.Ready) ExtendedFloatingActionButton(
                containerColor = LocalMecresColors.current.fab, contentColor = LocalMecresColors.current.fabInk,
                onClick = onAdd, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(str("rem_add")) }, modifier = Modifier.testTag("add_reminder"),
            )
            SnackbarHost(snackbar)
        }
    }
}

/** The rounded icon tile at the start of a reminder card. */
@Composable
private fun ReminderIcon(kind: ReminderKind, late: Boolean) {
    val c = LocalMecresColors.current
    val icon = when (kind) {
        ReminderKind.TRAIN -> Icons.Filled.Train
        ReminderKind.FLIGHT -> Icons.Filled.Flight
        ReminderKind.BILL -> Icons.Filled.Receipt
        else -> Icons.Filled.Event
    }
    Box(Modifier.size(44.dp).background(if (late) c.dangerBg else c.tint, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (late) c.danger else c.primary)
    }
}

/** The fields scroll; Save stays above the keyboard. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewReminderScreen(currency: String, onBack: () -> Unit, onSave: (String, LocalDate, Long?) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toEpochDay()) }
    var amount by rememberSaveable { mutableStateOf("") }
    var picking by rememberSaveable { mutableStateOf(false) }
    val money = AmountParser.parseNumber(amount, currency)
    Column(Modifier.fillMaxSize().imePadding()) {
        TextButton(onClick = onBack) { Text(str("common_back")) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(str("rem_new"), style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth().padding(top = 12.dp).testTag("rem_what"), label = { Text(str("rem_what")) }, placeholder = { Text(str("rem_what_hint")) })
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(str("rem_when"))
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = { picking = true }) { Text(dayText(day)) }
            }
            OutlinedTextField(
                amount, { amount = it }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text(str("rem_amount")) },
                prefix = { Text("$currency ") }, isError = amount.isNotBlank() && money == null, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
        Button(
            onClick = { onSave(title, LocalDate.ofEpochDay(day), money?.amountMinor) },
            enabled = title.isNotBlank() && (amount.isBlank() || money != null),
            modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("rem_save"),
        ) { Text(str("common_save")) }
    }
    if (picking) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = LocalDate.ofEpochDay(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }
                    picking = false
                }) { Text(str("common_ok")) }
            },
        ) { DatePicker(picker) }
    }
}

@Composable
fun FinanceScreen(
    state: OrganizerState,
    onMakeDefault: () -> Unit,
    onRetry: () -> Unit,
    onRebuild: () -> Unit,
    currency: String = "USD",
    onSetLimit: (SpendCategory?, String, Long?) -> Unit = { _, _, _ -> },
    onSetCategory: (Txn, SpendCategory) -> Unit = { _, _ -> },
    /** The three dots, which open Settings as on the Messages tab. */
    onMenu: () -> Unit = {},
    /** Balances show as stars until the user switches them on. */
    showBalance: Boolean = false,
    onShowBalance: (Boolean) -> Unit = {},
    /** Whether shop names and categories are shared, so the footer says what really happens. */
    shares: Boolean = false,
    /** The saved sort order of each list of transactions; a missing one is newest first. */
    sortOrders: Map<TxnListView, TxnOrder> = emptyMap(),
    onSort: (TxnListView, TxnOrder) -> Unit = { _, _ -> },
    /** Start fresh, then open the backup screen (unreadable data only). */
    onRestoreBackup: (() -> Unit)? = null,
    /** Yes or No to a transfer suggestion; nothing changes without one of them. */
    onAcceptSuggestion: (CategorySuggestion) -> Unit = {},
    onDismissSuggestion: (CategorySuggestion) -> Unit = {},
    /** "Don't see your category? Suggest one": opens Send feedback on Suggest a new category. Hidden when null. */
    onSuggestCategory: (() -> Unit)? = null,
    /** The category change just made, shown once with an Undo. */
    changed: CategoryChanged? = null,
    onUndoCategory: (Long) -> Unit = {},
    onCategoryChangeShown: (Long) -> Unit = {},
    subscriptionActions: SubscriptionActions = SubscriptionActions(),
) {
    fun orderOf(v: TxnListView) = sortOrders[v] ?: TxnOrder.DEFAULT
    val snackbar = remember { SnackbarHostState() }
    changed?.let { c ->
        val message = if (c.vendorWide) str("fin_cat_vendor_changed", c.name, str("fin_cat_${c.category.key}")) else str("fin_cat_payment_changed", str("fin_cat_${c.category.key}"))
        val undo = str("common_undo")
        LaunchedEffect(c.token) {
            // A newer change cancels this one, which dismisses it.
            if (snackbar.showSnackbar(message, undo, withDismissAction = true, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) onUndoCategory(c.token)
            onCategoryChangeShown(c.token)
        }
    }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var categorizing by rememberSaveable { mutableStateOf<Long?>(null) }
    var openBar by rememberSaveable { mutableStateOf<String?>(null) }
    var view by rememberSaveable { mutableStateOf("overview") }
    var range by rememberSaveable { mutableStateOf(RangeKind.THIS_MONTH) }
    var account by rememberSaveable { mutableStateOf<Long?>(null) }
    var subsOpen by rememberSaveable { mutableStateOf(false) }
    var subKey by rememberSaveable { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        // An account that is gone (for example after a database rebuild) falls back to the overview.
        val opened = account?.takeIf { it in state.finance.accountNames }
        if (opened != null) {
            BackHandler { account = null }
            AccountScreen(
                opened, state.finance, range, { range = it }, { account = null }, { categorizing = it.id }, Modifier.weight(1f),
                order = orderOf(TxnListView.ACCOUNT), onOrder = { onSort(TxnListView.ACCOUNT, it) }, onSettings = onMenu,
            )
        } else if (subsOpen) {
            val subs = state.subscriptions
            // One that is gone (ignored, or cancelled meanwhile) falls back to the list.
            val one = subs.items.firstOrNull { it.key == subKey }
            if (one != null) {
                BackHandler { subKey = null }
                SubscriptionDetail(one, one.key !in subs.remindersOff, subscriptionActions, { subKey = null }, Modifier.weight(1f))
            } else {
                BackHandler { subsOpen = false }
                SubscriptionsScreen(subs.items, { subsOpen = false }, { subKey = it }, Modifier.weight(1f))
            }
        } else {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(str("nav_finance"), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
            // Sorting where the view lists transactions (Recent Transactions; the payments under a spending bar on the
            // overview); the budget view lists none, so its menu has only Settings.
            val sortView = when (view) { "txns" -> TxnListView.RECENT; "overview" -> TxnListView.CATEGORY; else -> null }
            TxnOverflowMenu(sortView?.let(::orderOf), { o -> sortView?.let { onSort(it, o) } }, onMenu, "finance_overflow")
        }
        Row(Modifier.padding(horizontal = 16.dp)) {
            FilterChip(view == "overview", { view = "overview" }, { Text(str("fin_overview")) })
            Spacer(Modifier.width(8.dp))
            FilterChip(view == "txns", { view = "txns" }, { Text(str("fin_recent_short")) }, modifier = Modifier.testTag("fin_txns"))
            Spacer(Modifier.width(8.dp))
            FilterChip(view == "budget", { view = "budget" }, { Text(str("fin_budget")) }, modifier = Modifier.testTag("fin_budget"))
        }
        // Budgets are per currency: the phone's own first, then any other the bank texts use.
        val currencies = (listOf(currency) + state.finance.spending.map { it.money.currency } + state.finance.budgets.map { it.monthlyLimit.currency }).distinct()
        val shownCurrency = picked?.takeIf { it in currencies } ?: currencies.first()
        if (view == "budget" && currencies.size > 1) Row(Modifier.padding(horizontal = 16.dp)) {
            currencies.forEach { c ->
                FilterChip(c == shownCurrency, { picked = c }, { Text(c) })
                Spacer(Modifier.width(8.dp))
            }
        }
        if (view != "budget") PeriodChips(range) { range = it }
        Problems(state, onMakeDefault, onRetry, onRebuild, onRestoreBackup)
        val finance = state.finance
        val recentOrder = orderOf(TxnListView.RECENT)
        val period = RecentTransactions.range(range, LocalDate.now(), ZoneId.systemDefault())
        // Filtered and sorted once per change, not on every recomposition, and only while that view is open.
        val recent = remember(view, finance.txns, period, recentOrder, currency) {
            if (view == "txns") TxnSort.sort(finance.txns.filter { it.postedAtMillis in period }, recentOrder, currency) else emptyList()
        }
        // Questions about payments shown in this period; answering one is the only way it changes anything.
        val asked = remember(recent, finance.suggestions) {
            val shown = recent.mapTo(HashSet()) { it.id }
            finance.suggestions.filter { s -> s.txnIds.any { it in shown } }
        }
        val listState = rememberLazyListState()
        ScrollToTopOnOrderChange(listState, recentOrder)
        LazyColumn(Modifier.weight(1f), state = listState) {
            if (view == "budget") {
                budgetRows(finance.spending, finance.budgets, shownCurrency, YearMonth.now(), ZoneId.systemDefault()) { editing = it?.id ?: 0L }
            } else if (view == "overview") {
                val o = finance.overview
                if (state.db is DbState.Ready && o.rows.isEmpty()) item { Text(str("fin_empty"), Modifier.padding(16.dp)) }
                if (o.rows.isNotEmpty()) {
                    item("sms_disclaimer") { SmsDisclaimer() }
                    item("balance_switch") { BalanceSwitch(showBalance, onShowBalance) }
                    if (state.db is DbState.Ready) item("updated") { RecentlyUpdated() }
                    // Every account's credit and debit for the chosen period.
                    item("period_totals") {
                        val codes = finance.txns.filter { it.postedAtMillis in period }.map { it.money.currency }.distinct()
                        PeriodTotals(finance.txns, period, codes.ifEmpty { listOf(currency) })
                    }
                }
                if (state.subscriptions.items.isNotEmpty()) item("subscriptions") { SubscriptionsCard(state.subscriptions.items) { subKey = null; subsOpen = true } }
                accountSections(o.rows, finance, period, showBalance) { account = it }
                for (code in finance.spending.filter { it.postedAtMillis in period }.map { it.money.currency }.distinct()) {
                    spendBars(SpendBreakdown.byCategory(finance.spending, period, code), code, finance.accountNames, openBar, { openBar = it }, orderOf(TxnListView.CATEGORY)) { categorizing = it }
                }
            } else {
                val inRange = recent
                if (inRange.isNotEmpty()) item("sms_disclaimer") { SmsDisclaimer() }
                asked.forEachIndexed { i, s ->
                    item("suggestion_${s.key}") { SuggestionCard(s, finance.txns, finance.accountNames, i, { onAcceptSuggestion(s) }, { onDismissSuggestion(s) }) }
                }
                if (state.db is DbState.Ready && inRange.isEmpty()) item { Text(str("fin_empty"), Modifier.padding(16.dp)) }
                for (currency in inRange.map { it.money.currency }.distinct()) {
                    val summary = RecentTransactions.summarize(inRange, period, currency)
                    item("sum_$currency") {
                        ListItem(
                            overlineContent = { Text("${str("fin_transactions")}: ${summary.count}") },
                            headlineContent = { Text("${str("fin_money_in")} ${text(summary.moneyIn)}") },
                            supportingContent = { Text("${str("fin_money_out")} ${text(summary.moneyOut)}") },
                        )
                    }
                }
                itemsIndexed(inRange, key = { _, t -> t.id }) { i, t -> TxnRow(t, finance.accountNames, i) { categorizing = t.id } }
            }
        }
        if (view == "budget") {
            Button(onClick = { editing = 0L }, modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("edit_limits")) { Text(str("fin_edit_limits")) }
        }
        if (view == "overview") PrivacyFooter(shares)
        }
    }
    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(8.dp).testTag("fin_snackbar"))
    }
    editing?.let { id ->
        val category = SpendCategory.of(id)
        val current = state.finance.budgets.firstOrNull { it.categoryId == category?.id && it.monthlyLimit.currency == (picked ?: currency) }?.monthlyLimit
        LimitDialog(category, picked ?: currency, current, onSave = { onSetLimit(category, picked ?: currency, it); editing = null }, onDismiss = { editing = null })
    }
    categorizing?.let { id ->
        val txn = state.finance.txns.firstOrNull { it.id == id }
        // Money in: only "is this a transfer between my accounts?"; money out: its spending category (Transfer included).
        if (txn != null && txn.direction == Direction.IN) CreditKindDialog(
            current = SpendCategory.of(txn.categoryId),
            onPick = { onSetCategory(txn, it); categorizing = null }, onDismiss = { categorizing = null },
        ) else if (txn != null) ChoiceDialog(
            str("budget_category"), SpendCategory.debitChoices.map { str("fin_cat_${it.key}") to (it.id == txn.categoryId) },
            onPick = { onSetCategory(txn, SpendCategory.debitChoices[it]); categorizing = null }, onDismiss = { categorizing = null },
            note = str("choice_stays_note"),
            footer = onSuggestCategory?.let { open -> { SuggestCategoryLink { categorizing = null; open() } } },
        )
    }
}
