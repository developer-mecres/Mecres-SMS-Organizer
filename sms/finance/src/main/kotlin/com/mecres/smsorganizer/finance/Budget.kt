package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

enum class BudgetScope { OVERALL, CATEGORY }
enum class BudgetAlert(val percent: Int) { EIGHTY(80), HUNDRED(100) }

data class Budget(
    val id: Long,
    val scope: BudgetScope,
    val categoryId: Long?,
    val monthlyLimit: Money,
    val alert80SentMonth: YearMonth? = null,
    val alert100SentMonth: YearMonth? = null,
) {
    init {
        require(monthlyLimit.amountMinor > 0) { "a budget limit must be above zero" }
        require((scope == BudgetScope.CATEGORY) == (categoryId != null)) { "a category budget needs a category, an overall one none" }
    }
}

data class MonthSpend(val month: YearMonth, val spent: Money)
data class BudgetProgress(val percent: Int, val over: Boolean)

/** Budget (handoff 9): 12 to 18 months or as far as SMS goes; alerts at 80% and 100% once per month each. */
object BudgetEngine {
    const val MAX_MONTHS = 18

    private fun monthOf(t: Txn, zone: ZoneId) = YearMonth.from(Instant.ofEpochMilli(t.postedAtMillis).atZone(zone))

    fun monthlySpend(txns: List<Txn>, current: YearMonth, zone: ZoneId, currency: String): List<MonthSpend> {
        val spend = txns.filter { it.direction == Direction.OUT && it.money.currency == currency }
        val earliestData = spend.minOfOrNull { monthOf(it, zone) } ?: current
        val first = maxOf(earliestData, current.minusMonths((MAX_MONTHS - 1).toLong()))
        val byMonth = spend.groupBy { monthOf(it, zone) }
        return generateSequence(first) { it.plusMonths(1) }.takeWhile { !it.isAfter(current) }.map { m ->
            MonthSpend(m, byMonth[m].orEmpty().fold(Money.zero(currency)) { a, t -> a + t.money })
        }.toList()
    }

    fun spentThisMonth(b: Budget, txns: List<Txn>, month: YearMonth, zone: ZoneId): Money =
        txns.filter { it.direction == Direction.OUT && it.money.currency == b.monthlyLimit.currency && monthOf(it, zone) == month }
            .filter { b.scope == BudgetScope.OVERALL || it.categoryId == b.categoryId }
            .fold(Money.zero(b.monthlyLimit.currency)) { a, t -> a + t.money }

    fun progress(b: Budget, spent: Money): BudgetProgress {
        val p = spent.percentOf(b.monthlyLimit)
        return BudgetProgress(p, p > 100)
    }

    /** Crossing both thresholds at once sends only the 100% alert. */
    fun alertsDue(b: Budget, spent: Money, month: YearMonth): List<BudgetAlert> {
        val p = spent.percentOf(b.monthlyLimit)
        return when {
            p >= 100 && b.alert100SentMonth != month -> listOf(BudgetAlert.HUNDRED)
            p in 80..99 && b.alert80SentMonth != month -> listOf(BudgetAlert.EIGHTY)
            else -> emptyList()
        }
    }

    fun markSent(b: Budget, alerts: List<BudgetAlert>, month: YearMonth): Budget = alerts.fold(b) { acc, a ->
        when (a) {
            BudgetAlert.EIGHTY -> acc.copy(alert80SentMonth = month)
            BudgetAlert.HUNDRED -> acc.copy(alert100SentMonth = month, alert80SentMonth = month)
        }
    }
}
