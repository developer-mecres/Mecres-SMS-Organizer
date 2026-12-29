package com.mecres.smsorganizer.finance

/** One remembered choice, as the merchant table holds it. [key] is a [VendorKey] or a [Categorizer.paymentKey]. */
data class StoredChoice(val id: Long, val key: String, val display: String, val categoryId: Long?)

/**
 * How to take a change back. [expected] is what each touched key must still hold for the undo to be safe (null: no row),
 * so an old undo never wipes a newer choice. [restore] are the rows exactly as they were, ids included.
 */
data class ChoiceUndo(val expected: Map<String, Long?>, val restore: List<StoredChoice>)

/** The writes for one change, to apply in one database transaction. [vendorWide] is false for a payment that names nobody. */
data class ChoiceChange(val put: List<StoredChoice>, val delete: List<String>, val undo: ChoiceUndo, val vendorWide: Boolean)

/**
 * The user picks a category on one payment. A spending category applies to every payment to that vendor, past and
 * future, under every key that names the vendor (its name and its UPI ID), so a later payment that shows only one of them
 * inherits it; a payment that names nobody is changed alone. Ignore, Transfer and Income are for that one payment only
 * (see [Categorizer.writesFor]). Nothing here touches payment rows: the category is worked out when payments are shown,
 * so one tiny write recategorises any number of them at once, and a text parsed at the same moment cannot race it.
 */
object VendorChoice {
    private const val MAX_DISPLAY = 120

    /** The keys whose rows [plan] needs to see and may change. */
    fun keysTouched(t: Txn): List<String> = (
        VendorKey.of(t) + Categorizer.paymentKey(t) + Categorizer.ignoreKey(t) + Categorizer.pickKey(t) + listOfNotNull(Categorizer.hintKey(t))
    ).distinct()

    /** [current] are the stored rows for [keysTouched] (others are ignored); [shown] is what the payment shows now. */
    fun plan(t: Txn, category: SpendCategory, current: List<StoredChoice>, shown: SpendCategory = SpendCategory.OTHER): ChoiceChange {
        val touchable = keysTouched(t).toSet()
        val rows = current.filter { it.key in touchable }
        // Every row present counts, also one with no category (-1 is only a marker here, never stored).
        val stored = rows.associate { r -> r.key to (r.categoryId ?: -1L) }
        val writes = Categorizer.writesFor(t, category, shown, stored)
            // A delete of a row that is not there changes nothing, so it is left out of the change and its undo.
            .filter { (key, id) -> id != null || rows.any { it.key == key } }
        val display = (t.merchantRaw?.trim()?.takeIf { it.isNotEmpty() } ?: t.upiId?.trim() ?: "").take(MAX_DISPLAY)
        val put = writes.mapNotNull { (key, id) -> id?.let { StoredChoice(0, key, display.ifEmpty { key.take(MAX_DISPLAY) }, it) } }
        val delete = writes.filter { it.second == null }.map { it.first }
        val touched = writes.map { it.first }.toSet()
        return ChoiceChange(
            put = put,
            delete = delete,
            undo = ChoiceUndo(writes.associate { it.first to it.second }, rows.filter { it.key in touched }),
            vendorWide = category !in Categorizer.PER_PAYMENT && VendorKey.of(t).isNotEmpty(),
        )
    }

    /** True while every key touched by the change still holds what the change wrote. */
    fun canUndo(undo: ChoiceUndo, current: List<StoredChoice>): Boolean = undo.expected.all { (key, category) ->
        val rows = current.filter { it.key == key }
        if (category == null) rows.isEmpty() else rows.size == 1 && rows[0].categoryId == category
    }
}
