package com.mecres.smsorganizer.finance

import java.util.concurrent.TimeUnit

/** Why a suggestion was made, which sets its question on screen. */
enum class SuggestionReason {
    /** Money out of one of the user's accounts and the same amount into another. */
    OWN_ACCOUNTS,

    /** A credit card bill paid: from a bank account into a card, or a payment that names a card bill. */
    CARD_BILL,

    /** A sender the user tagged Transfer or Income before. */
    SAME_SENDER,
}

/**
 * A suggestion to file [txnIds] under [category]. Never applied until the user says yes. [key] is built from the
 * bank's own facts, not row ids, so a "No" still holds after the database is rebuilt or restored.
 */
data class CategorySuggestion(val reason: SuggestionReason, val category: SpendCategory, val txnIds: List<Long>, val key: String)

/**
 * Finds payments that look like transfers between the user's own accounts, card bills paid, and payments from a sender
 * the user tagged before (Arif, 29 Dec 2026; REQUESTS.md T-07, T-08). Pure and stateless, so safe from any thread.
 *
 * Cost: payments are grouped by amount and sorted by time once (n log n); each payment out looks only at the
 * [CANDIDATES] nearest payments in of the same amount on each side, so many equal amounts cannot make it quadratic.
 */
object TransferSuggestions {
    /** How far apart the two halves of a transfer may be: banks and card issuers can text a day or two late. */
    val WINDOW_MILLIS: Long = TimeUnit.DAYS.toMillis(3)

    /** The category id stored for a "No": no real category has it, so it changes nothing else. */
    const val DISMISSED = 0L

    private const val CANDIDATES = 8

    /** Wording a bank uses for paying a credit card bill. "CRED" is a common Indian card bill app. */
    private val CARD_PAYMENT = Regex("""(?i)\bcredit ?card\b|\bcc ?(?:bill|payment|pmt)\b|\bcard ?(?:bill|payment|pmt|dues)\b|\bcred\b|cred\.club""")

    /** The rows a "No" writes, one per payment for a sender (new payments from it are asked about again). */
    fun dismissals(s: CategorySuggestion, txns: List<Txn>): List<Pair<String, Long>> =
        if (s.reason == SuggestionReason.SAME_SENDER) txns.filter { it.id in s.txnIds }.map { dismissKey(senderKey(it)) to DISMISSED }
        else listOf(dismissKey(s.key) to DISMISSED)

    const val DISMISS = "dismiss:"

    fun dismissKey(key: String) = "$DISMISS$key"

    /**
     * [txns] carry their category as the user sees it; [accountTypes] says which accounts are cards; [choices] are the
     * stored choices (for one-payment picks, hints and earlier "No" answers). Each payment is in at most one suggestion.
     */
    fun find(txns: List<Txn>, accountTypes: Map<Long, AccountType>, choices: Map<String, Long>): List<CategorySuggestion> {
        if (txns.isEmpty()) return emptyList()
        val c = Categorizer(choices)
        fun open(t: Txn) = t.owner == Owner.ME && !t.isTransfer && !t.isIgnored && !c.hasPaymentChoice(t)
        val used = HashSet<Long>()
        val out = ArrayList<CategorySuggestion>()

        // 1. Pairs: nearest first across all candidates, so one payment never ends up in two pairs.
        val ins = txns.filter { it.direction == Direction.IN && open(it) }.groupBy { it.money }.mapValues { (_, v) -> v.sortedBy { it.postedAtMillis } }
        data class Candidate(val debit: Txn, val credit: Txn, val gap: Long)
        val candidates = ArrayList<Candidate>()
        for (d in txns) {
            if (d.direction != Direction.OUT || !open(d)) continue
            val list = ins[d.money] ?: continue
            val at = lowerBound(list, d.postedAtMillis)
            var added = 0
            var i = at - 1
            while (i >= 0 && added < CANDIDATES && d.postedAtMillis - list[i].postedAtMillis <= WINDOW_MILLIS) {
                if (list[i].accountId != d.accountId) { candidates += Candidate(d, list[i], d.postedAtMillis - list[i].postedAtMillis); added++ }
                i--
            }
            added = 0; i = at
            while (i < list.size && added < CANDIDATES && list[i].postedAtMillis - d.postedAtMillis <= WINDOW_MILLIS) {
                if (list[i].accountId != d.accountId) { candidates += Candidate(d, list[i], list[i].postedAtMillis - d.postedAtMillis); added++ }
                i++
            }
        }
        candidates.sortWith(compareBy<Candidate>({ it.gap }, { it.debit.postedAtMillis }, { it.debit.id }, { it.credit.id }))
        for (p in candidates) {
            if (p.debit.id in used || p.credit.id in used) continue
            val key = "pair:${Categorizer.pickKey(p.debit)}+${Categorizer.pickKey(p.credit)}"
            if (dismissKey(key) in choices) continue
            used += p.debit.id; used += p.credit.id
            val reason = if (accountTypes[p.credit.accountId]?.isCredit == true) SuggestionReason.CARD_BILL else SuggestionReason.OWN_ACCOUNTS
            out += CategorySuggestion(reason, SpendCategory.TRANSFER, listOf(p.debit.id, p.credit.id), key)
        }

        // 2. A card bill seen from one side only.
        for (t in txns.sortedBy { it.postedAtMillis }) {
            if (t.id in used || !open(t)) continue
            val type = accountTypes[t.accountId]
            val name = listOfNotNull(t.merchantRaw, t.upiId).joinToString(" ")
            val single = when (t.direction) {
                Direction.OUT -> type?.isCredit != true && CARD_PAYMENT.containsMatchIn(name)
                // Money into a card with no shop named is a bill paid; a refund names the shop.
                Direction.IN -> type?.isCredit == true && (name.isBlank() || CARD_PAYMENT.containsMatchIn(name))
            }
            if (!single) continue
            val key = "card:${Categorizer.pickKey(t)}"
            if (dismissKey(key) in choices) continue
            used += t.id
            out += CategorySuggestion(SuggestionReason.CARD_BILL, SpendCategory.TRANSFER, listOf(t.id), key)
        }

        // 3. Senders tagged before: one suggestion per sender and choice, for all its payments not yet decided.
        val bySender = LinkedHashMap<Pair<String, SpendCategory>, MutableList<Txn>>()
        for (t in txns.sortedBy { it.postedAtMillis }) {
            if (t.id in used || !open(t) || c.hasSenderChoice(t)) continue
            val hint = c.hintOf(t) ?: continue
            if (t.categoryId == hint.id) continue
            if (dismissKey(senderKey(t)) in choices) continue
            val sender = Categorizer.hintKey(t) ?: continue
            bySender.getOrPut(sender to hint) { ArrayList() } += t
        }
        for ((k, list) in bySender) {
            out += CategorySuggestion(SuggestionReason.SAME_SENDER, k.second, list.map { it.id }, "sender:${k.first}")
        }
        return out
    }

    private fun senderKey(t: Txn) = "sender:${Categorizer.pickKey(t)}"

    /** First index whose time is at or after [at]. */
    private fun lowerBound(list: List<Txn>, at: Long): Int {
        var lo = 0; var hi = list.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (list[mid].postedAtMillis < at) lo = mid + 1 else hi = mid }
        return lo
    }
}
