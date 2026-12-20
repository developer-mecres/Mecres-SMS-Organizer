package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

class BudgetTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(ym: YearMonth, day: Int = 10) = ZonedDateTime.of(ym.year, ym.monthValue, day, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
    private fun out(ym: YearMonth, amount: Long, cat: Long? = null) = Txn(0, 1, at(ym), Money(amount, "INR"), Direction.OUT, categoryId = cat)

    private val dec = YearMonth.of(2026, 12)

    @Test fun monthlySpendSeriesGoesBackAsFarAsDataUpToEighteenMonths() {
        val txns = (0 until 24).map { out(dec.minusMonths(it.toLong()), 10_000L * (it + 1)) }
        val series = BudgetEngine.monthlySpend(txns, current = dec, zone = zone, currency = "INR")
        assertThat(series).hasSize(18)
        assertThat(series.last().month).isEqualTo(dec)
        assertThat(series.first().month).isEqualTo(dec.minusMonths(17))
        assertThat(series.last().spent).isEqualTo(Money(10_000, "INR"))
    }

    @Test fun shortHistoryShowsOnlyWhatExistsButAtLeastTheCurrentMonth() {
        val series = BudgetEngine.monthlySpend(listOf(out(dec.minusMonths(2), 500)), dec, zone, "INR")
        assertThat(series.map { it.month }).containsExactly(dec.minusMonths(2), dec.minusMonths(1), dec).inOrder()
        assertThat(series[1].spent).isEqualTo(Money.zero("INR"))
        assertThat(BudgetEngine.monthlySpend(emptyList(), dec, zone, "INR").map { it.month }).containsExactly(dec)
    }

    @Test fun moneyInIsNotSpend() {
        val txns = listOf(out(dec, 1_000), Txn(0, 1, at(dec), Money(99_999, "INR"), Direction.IN))
        assertThat(BudgetEngine.monthlySpend(txns, dec, zone, "INR").last().spent).isEqualTo(Money(1_000, "INR"))
    }

    @Test fun progressPercent() {
        val b = Budget(id = 1, scope = BudgetScope.OVERALL, categoryId = null, monthlyLimit = Money(1_000_000, "INR"))
        assertThat(BudgetEngine.progress(b, Money(250_000, "INR")).percent).isEqualTo(25)
        assertThat(BudgetEngine.progress(b, Money(1_200_000, "INR")).percent).isEqualTo(120)
        assertThat(BudgetEngine.progress(b, Money(1_200_000, "INR")).over).isTrue()
    }

    @Test fun categoryBudgetCountsOnlyItsCategory() {
        val b = Budget(2, BudgetScope.CATEGORY, categoryId = 7, monthlyLimit = Money(100_000, "INR"))
        val txns = listOf(out(dec, 30_000, cat = 7), out(dec, 50_000, cat = 8))
        assertThat(BudgetEngine.spentThisMonth(b, txns, dec, zone)).isEqualTo(Money(30_000, "INR"))
    }

    @Test fun alertsFireOnceAt80AndOnceAt100PerMonth() {
        var b = Budget(1, BudgetScope.OVERALL, null, Money(100_000, "INR"))
        assertThat(BudgetEngine.alertsDue(b, Money(79_000, "INR"), dec)).isEmpty()
        assertThat(BudgetEngine.alertsDue(b, Money(80_000, "INR"), dec)).containsExactly(BudgetAlert.EIGHTY)
        b = BudgetEngine.markSent(b, listOf(BudgetAlert.EIGHTY), dec)
        assertThat(BudgetEngine.alertsDue(b, Money(90_000, "INR"), dec)).isEmpty()
        assertThat(BudgetEngine.alertsDue(b, Money(100_000, "INR"), dec)).containsExactly(BudgetAlert.HUNDRED)
        b = BudgetEngine.markSent(b, listOf(BudgetAlert.HUNDRED), dec)
        assertThat(BudgetEngine.alertsDue(b, Money(150_000, "INR"), dec)).isEmpty()
    }

    @Test fun jumpingStraightPastHundredSendsOnlyTheHundredAlert() {
        val b = Budget(1, BudgetScope.OVERALL, null, Money(100_000, "INR"))
        assertThat(BudgetEngine.alertsDue(b, Money(130_000, "INR"), dec)).containsExactly(BudgetAlert.HUNDRED)
    }

    @Test fun alertsResetNextMonth() {
        var b = Budget(1, BudgetScope.OVERALL, null, Money(100_000, "INR"))
        b = BudgetEngine.markSent(b, listOf(BudgetAlert.EIGHTY, BudgetAlert.HUNDRED), dec)
        assertThat(BudgetEngine.alertsDue(b, Money(85_000, "INR"), dec.plusMonths(1))).containsExactly(BudgetAlert.EIGHTY)
    }
}
