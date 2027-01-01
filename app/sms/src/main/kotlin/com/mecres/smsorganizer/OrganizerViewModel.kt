package com.mecres.smsorganizer

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.mecres.smsorganizer.finance.Budget
import com.mecres.smsorganizer.finance.BudgetScope
import com.mecres.smsorganizer.finance.Categorizer
import com.mecres.smsorganizer.finance.SpendOrigin
import com.mecres.smsorganizer.finance.ChoiceUndo
import com.mecres.smsorganizer.finance.CategorySuggestion
import com.mecres.smsorganizer.finance.TransferSuggestions
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.data.BudgetEntity
import com.mecres.smsorganizer.data.MerchantEntity
import com.mecres.smsorganizer.data.inTransaction
import java.time.YearMonth
import com.mecres.core.telemetry.TelemetryEvent
import com.mecres.core.common.reporting
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mecres.core.common.Money
import com.mecres.smsorganizer.data.AppDatabase
import com.mecres.smsorganizer.data.DbState
import com.mecres.smsorganizer.data.ReminderEntity
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.finance.Account
import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.BalanceSnapshot
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.FinanceOverview
import com.mecres.smsorganizer.finance.Overview
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.reminders.Reminder
import com.mecres.smsorganizer.reminders.ReminderKind
import com.mecres.smsorganizer.reminders.ReminderSections
import com.mecres.smsorganizer.reminders.ReminderSectionsResult
import com.mecres.smsorganizer.telephony.DefaultSmsRole
import com.mecres.smsorganizer.telephony.homeCountry
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch

/** [txns] carry their category; [spending] is what counts against budgets. */
data class FinanceState(
    val overview: Overview,
    val txns: List<Txn>,
    val accountNames: Map<Long, String>,
    val spending: List<Txn> = emptyList(),
    val budgets: List<Budget> = emptyList(),
    /** Payments that look like transfers or that a sender tagged before: questions only, never applied by themselves. */
    val suggestions: List<CategorySuggestion> = emptyList(),
)

/** The last category change, shown with an Undo. [vendorWide] when it reached every payment to [name]. */
data class CategoryChanged(val token: Long, val name: String, val category: SpendCategory, val vendorWide: Boolean, val undo: ChoiceUndo)

data class OrganizerState(
    val db: DbState? = null,
    val isDefault: Boolean = true,
    val reminders: ReminderSectionsResult = ReminderSectionsResult(emptyList(), emptyList(), emptyList()),
    val finance: FinanceState = FinanceState(FinanceOverview.compute(emptyList(), emptyList()), emptyList(), emptyMap()),
    val subscriptions: SubscriptionList = SubscriptionList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class OrganizerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
) : ViewModel() {
    private val refresh = MutableStateFlow(0L)

    val state: StateFlow<OrganizerState> = combine(database.state, refresh) { db, _ -> db }
        .flatMapLatest { db ->
            val base = OrganizerState(db, DefaultSmsRole.canRead(context))
            if (db is DbState.Ready) withSubscriptions(db.db, content(db.db, base)) else flowOf(base)
        }
        // Sorting every payment into its category is real work on a long history: never on the main thread.
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OrganizerState())

    /** Also moves "today" on, and tries a database that failed again. */
    fun onResume() {
        refresh.value++
        viewModelScope.launch { database.open() }
        OrganizerWork.read(context)
    }

    /** Looked for again when a payment arrives, the screen returns or an answer changes, not on every edit. */
    private fun withSubscriptions(db: SmsDatabase, content: Flow<OrganizerState>): Flow<OrganizerState> {
        val found = combine(content.map { it.finance.txns.size }.distinctUntilChanged(), refresh, SubscriptionStore.version) { _, _, _ -> }
            .mapLatest { reporting("OrganizerViewModel.4") { SubscriptionStore.refresh(context, db) }.getOrNull() ?: SubscriptionList() }
            .onStart { emit(SubscriptionList()) }
        return combine(content, found) { state, subs -> state.copy(subscriptions = subs) }
    }

    val subscriptionActions = SubscriptionActions(
        ignore = { SubscriptionStore.ignore(context, it) },
        confirm = { SubscriptionStore.confirm(context, it) },
        setReminder = { key, on -> SubscriptionStore.setReminder(context, key, on) },
    )

    fun rebuild() {
        viewModelScope.launch { database.reset(); OrganizerWork.read(context, newMessage = true) }
    }

    fun setDone(id: Long, kind: ReminderKind, done: Boolean) = write { db ->
        db.reminderDao().setStatus(id, if (!done) "OPEN" else if (kind == ReminderKind.BILL) "PAID" else "DONE")
        if (done) Analytics.track(TelemetryEvent.REMINDER_MARKED_DONE)
    }

    fun add(title: String, date: LocalDate, amountMinor: Long?) = write { db ->
        db.reminderDao().insert(
            ReminderEntity(
                kind = ReminderKind.CUSTOM.name, title = title.trim(), dueDay = date.toEpochDay(), amountMinor = amountMinor,
                currency = amountMinor?.let { currency }, status = "OPEN", sourceMessageRef = null, sourceKey = null,
            ),
        )
        OrganizerWork.notifyDue(context, db, includeTomorrow = false)
    }

    /** A monthly limit for one category, or for everything when [category] is null. A null or zero amount removes it. */
    fun setLimit(category: SpendCategory?, currency: String, amountMinor: Long?) = write { db ->
        db.inTransaction {
            db.financeDao().deleteBudget(currency, category?.id ?: 0)
            if (amountMinor != null && amountMinor > 0) {
                db.financeDao().upsertBudget(
                    BudgetEntity(
                        scope = (if (category == null) BudgetScope.OVERALL else BudgetScope.CATEGORY).name, categoryId = category?.id,
                        monthlyLimitMinor = amountMinor, currency = currency, alert80SentMonth = null, alert100SentMonth = null,
                    ),
                )
            }
        }
        if (amountMinor != null) Analytics.track(TelemetryEvent.BUDGET_SET)
        BudgetAlerts.check(context, db)
    }

    /**
     * Applies at once to every payment to the same vendor, past and future, however the bank wrote the name; a payment
     * that names nobody is changed alone. Kept in the merchant table, which the encrypted backup carries to another
     * phone. [changed] then offers an Undo.
     */
    fun setCategory(txn: Txn, category: SpendCategory) = write { db -> store(db, txn, category, offerUndo = true) }

    /**
     * One choice in the picker. Ignore, Transfer and Income are for this one payment (the vendor only suggests them
     * next time); a spending category covers the vendor. Rows are planned by [com.mecres.smsorganizer.finance.VendorChoice]
     * and written in one database transaction by [CategoryChoices], so two quick taps cannot both work from the same
     * old choices.
     */
    private suspend fun store(db: SmsDatabase, txn: Txn, category: SpendCategory, offerUndo: Boolean) {
        val change = CategoryChoices.apply(db, txn, category)
        BudgetAlerts.check(context, db)
        // Money in, transfers and ignored payments stay on the phone (and in the user's own backup); only spending is
        // ever shared. Queued before the Undo shows, so an Undo always finds the vote to take back.
        val vote = if (shareableChoice(txn, category)) {
            val rail = Community.rail(withContext(Dispatchers.IO) { textOf(refs[txn.id]) }, txn.upiId)
            Community.submit(context, SettingsStore(context).settings.value, txn.merchantRaw, txn.upiId, rail, category)
        } else null
        if (offerUndo) {
            // Shown in one short line, whatever the bank wrote.
            val name = (txn.merchantRaw ?: txn.upiId).orEmpty()
                // No direction overrides or other invisible characters from the bank's text.
                .filter { !Character.isISOControl(it) && Character.getType(it) != Character.FORMAT.toInt() }.trim()
                .let { if (it.length > 40) it.take(39) + "…" else it }
            val token = tokens.incrementAndGet()
            vote?.let { votes[token] = it }
            val previous = _changed.getAndUpdate { CategoryChanged(token, name, category, change.vendorWide && name.isNotEmpty(), change.undo) }
            // The older change can no longer be undone from the screen; its vote stays queued.
            previous?.let { votes.remove(it.token) }
        }
    }

    /** Yes to a suggestion: each of its payments gets its category, one by one, exactly as if picked by hand. */
    fun acceptSuggestion(s: CategorySuggestion) = write { db ->
        val byId = state.value.finance.txns.associateBy { it.id }
        // Only payments still shown: one deleted or rebuilt since is skipped, never guessed.
        for (id in s.txnIds) byId[id]?.let { store(db, it, s.category, offerUndo = false) }
    }

    /** No to a suggestion: it is never asked again (for a sender, not for these payments; new ones are asked). */
    fun dismissSuggestion(s: CategorySuggestion) = write { db ->
        val rows = TransferSuggestions.dismissals(s, state.value.finance.txns)
        db.inTransaction { rows.forEach { (key, id) -> db.financeDao().putMerchant(MerchantEntity(nameNorm = key, display = key, categoryId = id)) } }
    }

    /** Takes back the change named by [token], unless the user changed that vendor again since. */
    fun undoCategory(token: Long) = write { db ->
        val change = _changed.value?.takeIf { it.token == token } ?: return@write
        _changed.compareAndSet(change, null)
        val vote = votes.remove(token)
        // The vote is taken back only when the choice itself was (a newer choice for the vendor keeps its own vote).
        if (CategoryChoices.undo(db, change.undo)) vote?.let { Community.cancelVote(context, it) }
    }

    /** The Undo for [token] is gone from the screen. */
    fun categoryChangeShown(token: Long) {
        _changed.update { if (it?.token == token) null else it }
        votes.remove(token)
    }

    /** The queued community vote of each change still offered for Undo, by token. */
    private val votes = java.util.concurrent.ConcurrentHashMap<Long, Community.QueuedVote>()

    private val _changed = MutableStateFlow<CategoryChanged?>(null)
    val changed: StateFlow<CategoryChanged?> = _changed
    private val tokens = java.util.concurrent.atomic.AtomicLong()

    /** The message each shown payment came from, "sms:id:date". */
    private val refs = java.util.concurrent.ConcurrentHashMap<Long, String>()

    private fun textOf(ref: String?): String? {
        val id = ref?.split(':')?.getOrNull(1)?.toLongOrNull() ?: return null
        return reporting("OrganizerViewModel.2") {
            context.contentResolver.query(android.provider.Telephony.Sms.CONTENT_URI, arrayOf(android.provider.Telephony.Sms.BODY), "_id = ?", arrayOf("$id"), null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
    }

    /** The currency of an amount the user types. */
    val currency: String by lazy {
        runCatching { Currency.getInstance(Locale.Builder().setRegion(homeCountry(context)).build()).currencyCode }.getOrDefault("USD")
    }

    private fun write(block: suspend (SmsDatabase) -> Unit) {
        viewModelScope.launch { (database.open() as? DbState.Ready)?.let { reporting("OrganizerViewModel.1") { block(it.db) } } }
    }

    private fun content(db: SmsDatabase, base: OrganizerState): Flow<OrganizerState> {
        val zone = ZoneId.systemDefault()
        val since = 0L // "All time" needs every payment; budgets cut their own months
        val choices = combine(db.financeDao().budgets(), db.financeDao().merchants()) { b, m -> b to m }
        val data = combine(db.reminderDao().open(), db.financeDao().accounts(), db.financeDao().balances(), db.financeDao().txns(since, Long.MAX_VALUE)) { reminders, accounts, balances, txns ->
            val items = reminders.map { r ->
                Reminder(r.id, ReminderKind.valueOf(r.kind), r.title, LocalDate.ofEpochDay(r.dueDay), r.amountMinor?.let { a -> r.currency?.let { Money(a, it) } }, sourceMessageRef = r.sourceMessageRef)
            }
            val snapshots = balances.map { BalanceSnapshot(it.accountId, it.asOf, it.availableMinor?.let { a -> Money(a, it.currency) }, it.limitRemainingMinor?.let { a -> Money(a, it.currency) }) }
            val shown = accounts
                .map { Account(it.id, it.institution, AccountType.valueOf(it.type), it.last4.ifEmpty { null }, it.currency, it.country) }
            base.copy(
                reminders = ReminderSections.group(items, System.currentTimeMillis(), zone),
                finance = FinanceState(
                    FinanceOverview.compute(shown, snapshots),
                    txns.onEach { it.messageRef?.let { ref -> refs[it.id] = ref } }.map { Txn(it.id, it.accountId, it.postedAt, Money(it.amountMinor, it.currency), Direction.valueOf(it.direction), it.merchantRaw, upiId = it.upiId, categoryId = it.categoryId) },
                    accounts.associate { it.id to if (it.last4.isEmpty()) it.institution else "${it.institution} ··${it.last4}" },
                ),
            )
        }
        return combine(data, choices, Community.categories(context), Community.sharedVendors(context)) { state, (budgets, merchants), shared, mine ->
            val chosen = merchants.mapNotNull { m -> m.categoryId?.let { m.nameNorm to it } }.toMap()
            val categorizer = Categorizer(chosen, shared.orEmpty())
            val txns = state.finance.txns.map { it.copy(categoryId = categorizer.categoryOf(it).id, categoryOrigin = SpendOrigin.of(it, categorizer, shared.orEmpty(), mine)) }
            val choiceMap = chosen
            state.copy(
                finance = state.finance.copy(
                    txns = txns,
                    suggestions = reporting("OrganizerViewModel.3") { TransferSuggestions.find(txns, state.finance.overview.rows.associate { it.account.id to it.account.type }, choiceMap) }.getOrDefault(emptyList()),
                    spending = categorizer.spending(txns),
                    budgets = budgets.map { Budget(it.id, BudgetScope.valueOf(it.scope), it.categoryId, Money(it.monthlyLimitMinor, it.currency), it.alert80SentMonth?.let(YearMonth::parse), it.alert100SentMonth?.let(YearMonth::parse)) },
                ),
            )
        }
    }
}
