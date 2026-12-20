package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money

data class HouseholdItem(val txn: Txn, val initial: String)
data class HouseholdSummary(val items: List<HouseholdItem>, val spentByMe: Money, val spentByPartner: Money) {
    val totalSpent: Money get() = spentByMe + spentByPartner
}

/** Joint account combined view (handoff 15): per-person totals, initial on each row, newest first. */
object HouseholdView {
    /** First letter (a whole code point, so emoji and non-Latin scripts work), upper-cased; "?" when blank. */
    fun initialOf(name: String): String {
        val t = name.trim()
        if (t.isEmpty()) return "?"
        return String(Character.toChars(t.codePointAt(0))).uppercase()
    }

    /** Row tags for the two people. Same first letter (Arif, Ayesha) -> two letters; same name -> numbered. */
    fun distinctInitials(me: String, partner: String): Pair<String, String> {
        val a = initialOf(me); val b = initialOf(partner)
        if (a != b) return a to b
        fun two(n: String): String = n.trim().codePoints().limit(2).toArray().joinToString("") { String(Character.toChars(it)) }.uppercase()
        val a2 = two(me); val b2 = two(partner)
        return if (a2 != b2 && a2.length > a.length && b2.length > b.length) a2 to b2 else "${a}1" to "${b}2"
    }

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
