package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money

data class HouseholdItem(val txn: Txn, val initial: String)
data class HouseholdSummary(val items: List<HouseholdItem>, val spentByMe: Money, val spentByPartner: Money) {
    val totalSpent: Money get() = spentByMe + spentByPartner
}

/** Joint account combined view (handoff 15): per-person totals, initial on each row, newest first. */
object HouseholdView {
    fun initialOf(name: String): String = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"

    fun combine(mine: List<Txn>, partner: List<Txn>, myInitial: String, partnerInitial: String, currency: String): HouseholdSummary {
        val seen = HashSet<String>()
        val all = (mine + partner).sortedByDescending { it.postedAtMillis }.filter { t -> t.dedupeKey == null || seen.add(t.dedupeKey) }
        fun spent(o: Owner) = all.filter { it.owner == o && it.direction == Direction.OUT && it.money.currency == currency }
            .fold(Money.zero(currency)) { a, t -> a + t.money }
        return HouseholdSummary(
            all.map { HouseholdItem(it, if (it.owner == Owner.ME) myInitial else partnerInitial) },
            spent(Owner.ME), spent(Owner.PARTNER),
        )
    }
}
