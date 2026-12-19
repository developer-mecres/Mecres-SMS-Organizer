package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class RecentTransactionsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = ZonedDateTime.of(y, m, d, h, 0, 0, 0, zone).toInstant().toEpochMilli()
    private fun txn(id: Long, at: Long, amount: Long, dir: Direction) =
        Txn(id = id, accountId = 1, postedAtMillis = at, money = Money(amount, "INR"), direction = dir)

    private val list = listOf(
        txn(1, at(2026, 12, 1), 50_000, Direction.OUT),
        txn(2, at(2026, 12, 15), 500_000, Direction.IN),
        txn(3, at(2026, 12, 18), 20_000, Direction.OUT),
        txn(4, at(2026, 11, 30, 23), 99_900, Direction.OUT),
    )
    private val today = LocalDate.of(2026, 12, 19)

    @Test fun defaultRangeIsThisMonth() {
        assertThat(DateRange.DEFAULT).isEqualTo(RangeKind.THIS_MONTH)
        val s = RecentTransactions.summarize(list, RecentTransactions.range(RangeKind.THIS_MONTH, today, zone), "INR")
        assertThat(s.count).isEqualTo(3)
        assertThat(s.moneyIn).isEqualTo(Money(500_000, "INR"))
        assertThat(s.moneyOut).isEqualTo(Money(70_000, "INR"))
    }

    @Test fun listIsNewestFirst() {
        val s = RecentTransactions.summarize(list, RecentTransactions.range(RangeKind.THIS_MONTH, today, zone), "INR")
        assertThat(s.items.map { it.id }).containsExactly(3L, 2L, 1L).inOrder()
    }

    @Test fun thisWeekStartsOnMonday() {
        // 2026-12-19 is a Saturday; week = Mon 14th to Sun 20th.
        val r = RecentTransactions.range(RangeKind.THIS_WEEK, today, zone)
        val s = RecentTransactions.summarize(list, r, "INR")
        assertThat(s.items.map { it.id }).containsExactly(3L, 2L).inOrder()
    }

    @Test fun customRangeIsInclusiveOfBothDays() {
        val r = RecentTransactions.custom(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 1), zone)
        assertThat(RecentTransactions.summarize(list, r, "INR").items.map { it.id }).containsExactly(1L, 4L).inOrder()
    }

    @Test fun monthBoundaryUsesLocalTime() {
        // 23:00 IST on Nov 30 belongs to November.
        val nov = RecentTransactions.custom(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), zone)
        assertThat(RecentTransactions.summarize(list, nov, "INR").items.map { it.id }).containsExactly(4L)
    }

    @Test fun otherCurrenciesAreCountedSeparately() {
        val mixed = list + Txn(9, 1, at(2026, 12, 10), Money(1_000, "USD"), Direction.OUT)
        val s = RecentTransactions.summarize(mixed, RecentTransactions.range(RangeKind.THIS_MONTH, today, zone), "INR")
        assertThat(s.moneyOut).isEqualTo(Money(70_000, "INR"))
        assertThat(s.otherCurrencyCount).isEqualTo(1)
    }
}
