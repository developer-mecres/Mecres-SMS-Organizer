package com.mecres.smsorganizer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.finance.TxnOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The chosen sort order is kept for each kind of list and survives a restart. Written before [TxnSortStore]. */
@RunWith(RobolectricTestRunner::class)
class TxnSortStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun clean() { context.getSharedPreferences(TxnSortStore.FILE, Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun everyListStartsNewestFirst() {
        val store = TxnSortStore(context)
        for (v in TxnListView.entries) assertThat(store.order(v)).isEqualTo(TxnOrder.DATE_NEWEST)
    }

    @Test fun eachListKeepsItsOwnOrderAcrossARestart() {
        val store = TxnSortStore(context)
        store.set(TxnListView.RECENT, TxnOrder.AMOUNT_HIGH_LOW)
        store.set(TxnListView.ACCOUNT, TxnOrder.DATE_OLDEST)
        assertThat(store.orders.value[TxnListView.RECENT]).isEqualTo(TxnOrder.AMOUNT_HIGH_LOW)
        val again = TxnSortStore(context) // as after the app is closed and opened
        assertThat(again.order(TxnListView.RECENT)).isEqualTo(TxnOrder.AMOUNT_HIGH_LOW)
        assertThat(again.order(TxnListView.ACCOUNT)).isEqualTo(TxnOrder.DATE_OLDEST)
        assertThat(again.order(TxnListView.CATEGORY)).isEqualTo(TxnOrder.DATE_NEWEST)
    }

    @Test fun aDamagedOrUnknownStoredValueMeansNewestFirst() {
        context.getSharedPreferences(TxnSortStore.FILE, Context.MODE_PRIVATE).edit()
            .putString(TxnListView.RECENT.key, "SIDEWAYS").putInt(TxnListView.ACCOUNT.key, 3).commit()
        val store = TxnSortStore(context)
        assertThat(store.order(TxnListView.RECENT)).isEqualTo(TxnOrder.DATE_NEWEST)
        assertThat(store.order(TxnListView.ACCOUNT)).isEqualTo(TxnOrder.DATE_NEWEST)
    }

    @Test fun parallelChangesNeverLoseTheStateAndTheStoredValue() {
        val store = TxnSortStore(context)
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        repeat(8) { t ->
            pool.execute {
                start.await()
                repeat(100) { i -> store.set(TxnListView.entries[(t + i) % 3], TxnOrder.entries[(t * 7 + i) % 4]) }
            }
        }
        start.countDown()
        pool.shutdown()
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue()
        // What the screen shows is exactly what was saved.
        val reread = TxnSortStore(context)
        for (v in TxnListView.entries) assertThat(reread.order(v)).isEqualTo(store.order(v))
        assertThat(store.orders.value.keys).containsExactlyElementsIn(TxnListView.entries)
    }

    @Test fun keysAreStable() {
        // Renaming a key would silently forget everyone's choice.
        assertThat(TxnListView.entries.map { it.key }).containsExactly("sort_recent", "sort_account", "sort_category").inOrder()
    }
}
