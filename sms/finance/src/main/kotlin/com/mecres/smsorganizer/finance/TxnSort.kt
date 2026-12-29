package com.mecres.smsorganizer.finance

/**
 * The four orders a list of transactions can be shown in (Arif, 29 Dec 2026). The names are stored on the phone, so
 * never rename one; add new orders at the end.
 */
enum class TxnOrder {
    DATE_NEWEST, DATE_OLDEST, AMOUNT_LOW_HIGH, AMOUNT_HIGH_LOW;

    val byAmount get() = this == AMOUNT_LOW_HIGH || this == AMOUNT_HIGH_LOW

    companion object {
        val DEFAULT = DATE_NEWEST

        /** A stored name back to its order; anything unknown or damaged means [DEFAULT]. */
        fun fromName(name: String?): TxnOrder = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Sorts transactions for display. Pure and thread safe; never changes its input.
 *
 * - Date orders sort by the time posted alone, whatever the currency. The same time is decided by id (the one
 *   recorded later counts as newer), so the order never jumps between two refreshes.
 * - Amount orders sort by size, money in and money out together, because the row shows the size with a + or −.
 *   Amounts in different currencies cannot be compared (1,000 JPY is not 10.00 of anything), so each currency is
 *   its own block: [firstCurrency] (the phone's or the account's) first, then the others by currency code. Equal
 *   amounts are newest first.
 */
object TxnSort {
    private val newest: Comparator<Txn> = compareByDescending<Txn> { it.postedAtMillis }.thenByDescending { it.id }
    private val oldest: Comparator<Txn> = compareBy<Txn> { it.postedAtMillis }.thenBy { it.id }

    fun sort(txns: List<Txn>, order: TxnOrder, firstCurrency: String? = null): List<Txn> {
        if (txns.size < 2) return txns.toList()
        val comparator = when (order) {
            TxnOrder.DATE_NEWEST -> newest
            TxnOrder.DATE_OLDEST -> oldest
            TxnOrder.AMOUNT_LOW_HIGH -> currencyBlocks(firstCurrency).thenBy { size(it) }.then(newest)
            TxnOrder.AMOUNT_HIGH_LOW -> currencyBlocks(firstCurrency).thenByDescending { size(it) }.then(newest)
        }
        return txns.sortedWith(comparator)
    }

    private fun currencyBlocks(first: String?): Comparator<Txn> =
        compareBy<Txn> { if (it.money.currency == first) 0 else 1 }.thenBy { it.money.currency }

    /** The size of an amount. Amounts are stored positive; a negative one counts by its size, without overflow. */
    private fun size(t: Txn): Long = t.money.amountMinor.let { if (it == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(it) }
}
