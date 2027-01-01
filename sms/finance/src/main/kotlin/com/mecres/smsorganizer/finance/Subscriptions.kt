package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** How often a payment repeats. [days] bound the gap between two charges; [grace] is how late one may be. */
enum class Cadence(val days: LongRange, val grace: Long, private val perYear: Int) {
    WEEKLY(6L..8L, 3, 52), MONTHLY(26L..35L, 10, 12), QUARTERLY(85L..96L, 20, 4), YEARLY(350L..380L, 30, 1);

    fun next(from: LocalDate): LocalDate = when (this) {
        WEEKLY -> from.plusWeeks(1)
        MONTHLY -> from.plusMonths(1)
        QUARTERLY -> from.plusMonths(3)
        YEARLY -> from.plusYears(1)
    }

    /** [amount] of one charge, as its share of a month. */
    fun monthly(amount: Money): Money = Money(amount.amountMinor * perYear / 12, amount.currency)

    companion object {
        /** The cadence every gap between the distinct days fits, or null (also with fewer than two days). */
        fun of(epochDays: List<Long>): Cadence? {
            val days = epochDays.distinct().sorted()
            if (days.size < 2) return null
            val gaps = days.zipWithNext { a, b -> b - a }
            return entries.firstOrNull { c -> gaps.all { it in c.days } }
        }
    }
}

data class Subscription(
    /** Vendor and currency: stable, so the user's answers stay with it. */
    val key: String,
    val name: String,
    val amount: Money,
    val cadence: Cadence,
    val nextDay: Long,
    /** False: only two equal charges so far, so the user is asked. */
    val sure: Boolean,
    /** Charges seen, newest first. */
    val charges: List<SubNotice>,
    /** Texts it was found in, newest first. */
    val evidence: List<SubNotice>,
)

/** What the user answered about the subscriptions found. */
data class SubscriptionChoices(val ignored: Set<String> = emptySet(), val confirmed: Set<String> = emptySet())

/** Turns what texts say into the list of live subscriptions. Pure and stateless, so thread-safe. */
object Subscriptions {
    /** Amounts this close (5%) are the same plan: exchange rates and small price changes. */
    private fun close(a: Long, b: Long) = abs(a - b) * 20 <= maxOf(a, b)

    fun find(notices: List<SubNotice>, nowMillis: Long, zone: ZoneId, choices: SubscriptionChoices = SubscriptionChoices()): List<Subscription> {
        val today = day(nowMillis, zone)
        return notices.groupBy { it.vendor }.flatMap { (vendor, all) ->
            val cancelled = all.filter { it.kind == NoticeKind.CANCELLED }.maxOfOrNull { it.atMillis } ?: Long.MIN_VALUE
            // Only what came after the last cancellation counts.
            all.filter { it.kind != NoticeKind.CANCELLED && it.money != null && it.atMillis > cancelled }
                .groupBy { it.money!!.currency }
                .flatMap { (currency, list) -> plans(list).mapNotNull { plan("$vendor|$currency", it, today, zone, choices) } }
                // One row per key: the plan charged most recently.
                .groupBy { it.key }.map { (_, same) -> same.maxBy { it.evidence.first().atMillis } }
        }.sortedWith(compareBy<Subscription> { it.nextDay }.thenBy { it.name })
    }

    /** Splits one vendor's texts by price, so a one-off purchase does not hide the plan. */
    private fun plans(list: List<SubNotice>): List<List<SubNotice>> {
        val groups = ArrayList<MutableList<SubNotice>>()
        for (n in list.sortedByDescending { it.atMillis }) {
            val amount = n.money!!.amountMinor
            val group = groups.firstOrNull { close(it.first().money!!.amountMinor, amount) }
                // A price rise keeps the plan when the text itself says it is a subscription.
                ?: groups.firstOrNull { g -> (n.recurring || n.subscriptionBrand) && g.any { it.recurring || it.subscriptionBrand } }
            if (group != null) group.add(n) else groups.add(mutableListOf(n))
        }
        return groups
    }

    private fun plan(key: String, texts: List<SubNotice>, today: Long, zone: ZoneId, choices: SubscriptionChoices): Subscription? {
        if (key in choices.ignored) return null
        // Two texts about one payment (the bank and the shop) on the same day are one charge.
        val charges = texts.filter { it.kind == NoticeKind.CHARGE }.sortedByDescending { it.atMillis }.distinctBy { day(it.atMillis, zone) }
        val said = texts.any { it.recurring || it.subscriptionBrand }
        val days = charges.map { day(it.atMillis, zone) }
        val measured = Cadence.of(days)
        // Without a word about subscriptions, only a steady rhythm counts.
        if (!said && measured == null) return null
        val cadence = measured ?: if (texts.any { it.yearly }) Cadence.YEARLY else Cadence.MONTHLY
        val newest = texts.maxBy { it.atMillis }
        val told = texts.filter { it.dueDay != null && it.dueDay!! >= today }.maxByOrNull { it.atMillis }?.dueDay
        var next = told
        if (next == null) {
            val last = LocalDate.ofEpochDay(days.maxOrNull() ?: day(newest.atMillis, zone))
            var due = cadence.next(last)
            // A charge a few days late is still expected; one long overdue means it has ended.
            if (due.toEpochDay() + cadence.grace < today) return null
            if (due.toEpochDay() < today) due = LocalDate.ofEpochDay(today)
            next = due.toEpochDay()
        }
        val sure = said || days.size >= 3 || key in choices.confirmed
        return Subscription(key, newest.name, newest.money!!, cadence, next, sure, charges, texts.sortedByDescending { it.atMillis })
    }

    /** What the sure ones cost in a month, per currency. */
    fun monthlyTotals(list: List<Subscription>): List<Money> = list.filter { it.sure }
        .groupBy { it.amount.currency }
        .map { (currency, subs) -> subs.fold(Money.zero(currency)) { t, s -> t + s.cadence.monthly(s.amount) } }

    private fun day(millis: Long, zone: ZoneId) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()
}
