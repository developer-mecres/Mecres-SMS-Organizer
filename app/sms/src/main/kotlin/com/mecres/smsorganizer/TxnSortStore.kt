package com.mecres.smsorganizer

import android.content.Context
import com.mecres.core.common.reporting
import com.mecres.smsorganizer.finance.TxnOrder
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The lists of transactions that each remember their own sort order. [key] is stored: never change one. */
enum class TxnListView(val key: String) {
    /** Finance > Recent Transactions. */
    RECENT("sort_recent"),
    /** One account's payments (every account shares this choice). */
    ACCOUNT("sort_account"),
    /** The payments under a spending bar on the Finance overview. */
    CATEGORY("sort_category"),
}

/**
 * Keeps the sort order chosen for each [TxnListView] across restarts, in its own small preferences file (apart from
 * the settings, so the two never overwrite each other). Thread safe: [set] is serialised, so [orders] always equals
 * what is stored. A missing or damaged value reads as [TxnOrder.DEFAULT].
 */
@Singleton
class TxnSortStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val orders: StateFlow<Map<TxnListView, TxnOrder>> = state

    fun order(view: TxnListView): TxnOrder = state.value[view] ?: TxnOrder.DEFAULT

    @Synchronized fun set(view: TxnListView, order: TxnOrder) {
        if (state.value[view] == order) return
        prefs.edit().putString(view.key, order.name).apply()
        state.value = state.value + (view to order)
    }

    private fun read(): Map<TxnListView, TxnOrder> = TxnListView.entries.associateWith { view ->
        // A value of the wrong type (a damaged file) throws ClassCastException: report it and use the default.
        TxnOrder.fromName(reporting("TxnSortStore.read") { prefs.getString(view.key, null) }.getOrNull())
    }

    companion object { const val FILE = "txn_sort" }
}
