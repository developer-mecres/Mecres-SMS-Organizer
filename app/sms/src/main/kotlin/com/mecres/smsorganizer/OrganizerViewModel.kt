package com.mecres.smsorganizer

import com.mecres.smsorganizer.finance.Budget
import com.mecres.smsorganizer.finance.BudgetEngine
import com.mecres.smsorganizer.finance.BudgetScope
import com.mecres.smsorganizer.finance.Categorizer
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [txns] carry their category; [spending] is what counts against budgets. */
data class FinanceState(
    val overview: Overview,
    val txns: List<Txn>,
    val accountNames: Map<Long, String>,
    val spending: List<Txn> = emptyList(),
    val budgets: List<Budget> = emptyList(),
)

data class OrganizerState(
    val db: DbState? = null,
    val isDefault: Boolean = true,
    val reminders: ReminderSectionsResult = ReminderSectionsResult(emptyList(), emptyList(), emptyList()),
    val finance: FinanceState = FinanceState(FinanceOverview.compute(emptyList(), emptyList()), emptyList(), emptyMap()),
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
            val base = OrganizerState(db, DefaultSmsRole.isHeld(context))
            if (db is DbState.Ready) content(db.db, base) else flowOf(base)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OrganizerState())

    /** Also moves "today" on, and tries a database that failed again. */
    fun onResume() {
        refresh.value++
        viewModelScope.launch { database.open() }
        OrganizerWork.read(context)
    }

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

    /** Remembered for every payment to the same name; a payment that names nobody is changed alone. */
    fun setCategory(txn: Txn, category: SpendCategory) = write { db ->
        val key = Categorizer.merchantKey(txn)
        if (key == null) db.financeDao().setTxnCategory(txn.id, category.id)
        else db.financeDao().putMerchant(MerchantEntity(nameNorm = key, display = txn.merchantRaw ?: key, categoryId = category.id))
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
        val since = YearMonth.now(zone).minusMonths((BudgetEngine.MAX_MONTHS - 1).toLong()).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val choices = combine(db.financeDao().budgets(), db.financeDao().merchants()) { b, m -> b to m }
        val data = combine(db.reminderDao().open(), db.financeDao().accounts(), db.financeDao().balances(), db.financeDao().txns(since, Long.MAX_VALUE)) { reminders, accounts, balances, txns ->
            val items = reminders.map { r ->
                Reminder(r.id, ReminderKind.valueOf(r.kind), r.title, LocalDate.ofEpochDay(r.dueDay), r.amountMinor?.let { a -> r.currency?.let { Money(a, it) } }, sourceMessageRef = r.sourceMessageRef)
            }
            val snapshots = balances.map { BalanceSnapshot(it.accountId, it.asOf, it.availableMinor?.let { a -> Money(a, it.currency) }, it.limitRemainingMinor?.let { a -> Money(a, it.currency) }) }
            val withBalance = snapshots.mapTo(HashSet()) { it.accountId }
            val shown = accounts.filter { it.id in withBalance }
                .map { Account(it.id, it.institution, AccountType.valueOf(it.type), it.last4.ifEmpty { null }, it.currency, it.country) }
            base.copy(
                reminders = ReminderSections.group(items, System.currentTimeMillis(), zone),
                finance = FinanceState(
                    FinanceOverview.compute(shown, snapshots),
                    txns.map { Txn(it.id, it.accountId, it.postedAt, Money(it.amountMinor, it.currency), Direction.valueOf(it.direction), it.merchantRaw, upiId = it.upiId, categoryId = it.categoryId) },
                    accounts.associate { it.id to if (it.last4.isEmpty()) it.institution else "${it.institution} ··${it.last4}" },
                ),
            )
        }
        return combine(data, choices) { state, (budgets, merchants) ->
            val categorizer = Categorizer(merchants.mapNotNull { m -> m.categoryId?.let { m.nameNorm to it } }.toMap())
            val txns = state.finance.txns.map { it.copy(categoryId = categorizer.categoryOf(it).id) }
            state.copy(
                finance = state.finance.copy(
                    txns = txns,
                    spending = categorizer.spending(txns),
                    budgets = budgets.map { Budget(it.id, BudgetScope.valueOf(it.scope), it.categoryId, Money(it.monthlyLimitMinor, it.currency), it.alert80SentMonth?.let(YearMonth::parse), it.alert100SentMonth?.let(YearMonth::parse)) },
                ),
            )
        }
    }
}
