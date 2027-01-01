package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class RangeKind { THIS_WEEK, THIS_MONTH, THIS_YEAR, ALL_TIME, CUSTOM }

object DateRange { val DEFAULT = RangeKind.THIS_MONTH }

/** Half-open [startMillis, endMillis). */
data class TimeRange(val startMillis: Long, val endMillis: Long) {
    operator fun contains(t: Long) = t >= startMillis && t < endMillis
}

data class TxnSummary(val count: Int, val moneyIn: Money, val moneyOut: Money, val items: List<Txn>, val otherCurrencyCount: Int)

/** "Recent Transactions" (Arif's name): count + money in/out, newest first; default this month. */
object RecentTransactions {
    fun range(kind: RangeKind, today: LocalDate, zone: ZoneId): TimeRange = when (kind) {
        RangeKind.THIS_WEEK -> custom(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)), zone)
        RangeKind.THIS_MONTH -> custom(today.withDayOfMonth(1), today.with(TemporalAdjusters.lastDayOfMonth()), zone)
        RangeKind.THIS_YEAR -> custom(today.withDayOfYear(1), today.with(TemporalAdjusters.lastDayOfYear()), zone)
        RangeKind.ALL_TIME -> TimeRange(Long.MIN_VALUE, Long.MAX_VALUE)
        RangeKind.CUSTOM -> throw IllegalArgumentException("use custom(from, to, zone)")
    }

    /** Both days included, in the user's local time. Days picked in the wrong order are swapped. */
    fun custom(from: LocalDate, to: LocalDate, zone: ZoneId): TimeRange {
        val (a, b) = if (to.isBefore(from)) to to from else from to to
        return TimeRange(a.atStartOfDay(zone).toInstant().toEpochMilli(), b.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
    }

    fun summarize(txns: List<Txn>, range: TimeRange, currency: String): TxnSummary {
        val inRange = txns.filter { it.postedAtMillis in range }.sortedByDescending { it.postedAtMillis }
        val same = inRange.filter { it.money.currency == currency }
        // Transfers and ignored items stay in the list but are neither money in nor money out.
        fun sum(d: Direction) = same.filter { it.direction == d && !it.isTransfer && !it.isIgnored }.fold(Money.zero(currency)) { a, t -> a + t.money }
        return TxnSummary(same.size, sum(Direction.IN), sum(Direction.OUT), same, inRange.size - same.size)
    }
}
