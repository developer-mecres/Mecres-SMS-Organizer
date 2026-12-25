package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money

/** The payments of one category in one currency, newest first. */
data class CategorySpend(val category: SpendCategory, val total: Money, val items: List<Txn>)

object SpendBreakdown {
    /** [spending] must already carry categories (see [Categorizer.spending]). Biggest category first. */
    fun byCategory(spending: List<Txn>, range: TimeRange, currency: String): List<CategorySpend> =
        spending.filter { it.postedAtMillis in range && it.money.currency == currency }
            .groupBy { SpendCategory.of(it.categoryId) ?: SpendCategory.OTHER }
            .map { (category, items) ->
                CategorySpend(category, items.fold(Money.zero(currency)) { a, t -> a + t.money }, items.sortedByDescending { it.postedAtMillis })
            }
            .sortedWith(compareByDescending<CategorySpend> { it.total.amountMinor }.thenBy { it.category.id })
}
