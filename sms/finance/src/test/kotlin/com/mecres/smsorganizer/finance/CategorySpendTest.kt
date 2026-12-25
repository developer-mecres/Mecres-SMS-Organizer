package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Test

class CategorySpendTest {
    private fun txn(id: Long, at: Long, amount: Long, category: SpendCategory, currency: String = "INR") =
        Txn(id, 1, at, Money(amount, currency), Direction.OUT, categoryId = category.id)

    private fun day(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test fun biggestCategoryFirstAndOneCurrencyOnly() {
        val list = listOf(
            txn(1, 10, 100, SpendCategory.FOOD), txn(2, 20, 500, SpendCategory.BILLS), txn(3, 30, 200, SpendCategory.FOOD),
            txn(4, 40, 900, SpendCategory.TRAVEL, "USD"),
        )
        val result = SpendBreakdown.byCategory(list, TimeRange(0, 100), "INR")
        assertThat(result.map { it.category }).containsExactly(SpendCategory.BILLS, SpendCategory.FOOD).inOrder()
        assertThat(result[1].total).isEqualTo(Money(300, "INR"))
        assertThat(result[1].items.map { it.id }).containsExactly(3L, 1L).inOrder()
    }

    @Test fun nothingSpentGivesNoBars() {
        assertThat(SpendBreakdown.byCategory(emptyList(), TimeRange(0, 100), "INR")).isEmpty()
    }

    @Test fun thisYearStartsOnNewYearsDayAndAllTimeTakesEverything() {
        val today = LocalDate.of(2026, 6, 15)
        val year = RecentTransactions.range(RangeKind.THIS_YEAR, today, ZoneOffset.UTC)
        assertThat(day(LocalDate.of(2026, 1, 1)) in year).isTrue()
        assertThat(day(LocalDate.of(2026, 12, 31)) in year).isTrue()
        assertThat(day(LocalDate.of(2025, 12, 31)) in year).isFalse()
        assertThat(day(LocalDate.of(2001, 1, 1)) in RecentTransactions.range(RangeKind.ALL_TIME, today, ZoneOffset.UTC)).isTrue()
    }

    @Test fun aChoiceForAPaymentNamingNobodySurvivesANewRowId() {
        val before = txn(1, 10, 100, SpendCategory.OTHER).copy(categoryId = null)
        val c = Categorizer(mapOf(Categorizer.paymentKey(before) to SpendCategory.HEALTH.id))
        assertThat(c.categoryOf(before.copy(id = 99))).isEqualTo(SpendCategory.HEALTH)
        assertThat(c.categoryOf(before.copy(postedAtMillis = 11))).isEqualTo(SpendCategory.OTHER)
    }
}
