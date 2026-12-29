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
 * The user picks a category on one payment: it applies to every payment to that vendor, past and future, under every key
 * that names the vendor (its name and its UPI ID), so a later payment that shows only one of them inherits it. A payment
 * that names nobody is changed alone. Nothing here touches payment rows: the category is worked out when payments are
 * shown, so one tiny write recategorises any number of them at once, and a text parsed at the same moment cannot race it.
 */
object VendorChoice {
    private const val MAX_DISPLAY = 120

    /** The keys whose rows [plan] needs to see and may change. */
    fun keysTouched(t: Txn): List<String> = (VendorKey.of(t) + Categorizer.paymentKey(t)).distinct()

    /** [current] are the stored rows for [keysTouched] (others are ignored). */
    fun plan(t: Txn, category: SpendCategory, current: List<StoredChoice>): ChoiceChange {
        val vendor = VendorKey.of(t)
        val payment = Categorizer.paymentKey(t)
        val writeTo = vendor.ifEmpty { listOf(payment) }
        val display = (t.merchantRaw?.trim()?.takeIf { it.isNotEmpty() } ?: t.upiId?.trim() ?: "").take(MAX_DISPLAY).ifEmpty { writeTo.first() }
        // Picking on this very payment again means it follows the vendor from now on.
        val delete = if (vendor.isEmpty()) emptyList() else listOf(payment).filter { k -> current.any { it.key == k } }
        val touched = writeTo + delete
        return ChoiceChange(
            put = writeTo.map { StoredChoice(0, it, display, category.id) },
            delete = delete,
            undo = ChoiceUndo(touched.associateWith { if (it in writeTo) category.id else null }, current.filter { it.key in touched }),
            vendorWide = vendor.isNotEmpty(),
        )
    }

    /** True while every key touched by the change still holds what the change wrote. */
    fun canUndo(undo: ChoiceUndo, current: List<StoredChoice>): Boolean = undo.expected.all { (key, category) ->
        val rows = current.filter { it.key == key }
        if (category == null) rows.isEmpty() else rows.size == 1 && rows[0].categoryId == category
    }
}
