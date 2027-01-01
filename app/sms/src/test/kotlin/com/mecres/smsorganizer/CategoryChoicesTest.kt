package com.mecres.smsorganizer

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import com.mecres.smsorganizer.data.AccountEntity
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.data.TxnEntity
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Owner bug, 2026-12-29: one category change must reach every payment to that vendor at once, in the real database. */
@RunWith(RobolectricTestRunner::class)
class CategoryChoicesTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, SmsDatabase::class.java).build()

    @After fun close() = db.close()

    private suspend fun seed(vararg names: String): List<Txn> {
        val account = db.financeDao().insertAccount(AccountEntity(institution = "HDFC", type = "CHECKING", last4 = "1234", currency = "INR", country = "IN", isJoint = false, owner = "ME", manual = false))
        return names.mapIndexed { i, name ->
            val at = 1_000L * (i + 1)
            val id = db.financeDao().insertTxn(TxnEntity(accountId = account, messageRef = "sms:$i:$at", postedAt = at, amountMinor = 100L + i, currency = "INR", direction = "OUT", merchantRaw = name, dedupeKey = "k$i"))
            Txn(id, account, at, Money(100L + i, "INR"), Direction.OUT, name)
        }
    }

    private suspend fun shown(txns: List<Txn>) = CategoryChoices.categorizer(db).let { c -> txns.map { c.categoryOf(it) } }

    @Test fun oneChangeReachesEveryPaymentToThatVendorAndUndoTakesItBack() = runBlocking<Unit> {
        val txns = seed("SWIGGY*ORDER 1", "Swiggy", "SWIGGY INDIA", "Corner Store")
        val change = CategoryChoices.apply(db, txns[0], SpendCategory.GROCERIES)
        assertThat(change.vendorWide).isTrue()
        assertThat(shown(txns)).containsExactly(SpendCategory.GROCERIES, SpendCategory.GROCERIES, SpendCategory.GROCERIES, SpendCategory.OTHER).inOrder()
        assertThat(CategoryChoices.undo(db, change.undo)).isTrue()
        assertThat(shown(txns).take(3).distinct()).containsExactly(SpendCategory.FOOD)
        assertThat(db.financeDao().merchants().first()).isEmpty()
    }

    @Test fun theMerchantTableTellsFinanceAtOnce() = runBlocking<Unit> {
        val txns = seed("BLOCK A GROCERY", "Block A Grocery")
        val next = async { withTimeout(5_000) { db.financeDao().merchants().map { it.size }.first { it > 0 } } }
        CategoryChoices.apply(db, txns[1], SpendCategory.HEALTH)
        assertThat(next.await()).isEqualTo(1)
        assertThat(shown(txns).distinct()).containsExactly(SpendCategory.HEALTH)
    }

    @Test fun manyChangesAtOnceLeaveOneConsistentChoice() = runBlocking<Unit> {
        val txns = seed("GAME ON", "Game On")
        (1..40).map { i -> async { CategoryChoices.apply(db, txns[i % 2], if (i % 2 == 0) SpendCategory.SHOPPING else SpendCategory.ENTERTAINMENT) } }.awaitAll()
        assertThat(db.financeDao().merchants().first()).hasSize(1)
        assertThat(shown(txns).distinct()).hasSize(1)
    }

    @Test fun anOldUndoKeepsTheNewerChoice() = runBlocking<Unit> {
        val txns = seed("GAME ON")
        val first = CategoryChoices.apply(db, txns[0], SpendCategory.SHOPPING)
        CategoryChoices.apply(db, txns[0], SpendCategory.TRAVEL)
        assertThat(CategoryChoices.undo(db, first.undo)).isFalse()
        assertThat(shown(txns)).containsExactly(SpendCategory.TRAVEL)
    }

    @Test fun anAlreadyChosenVendorIsNotAskedAboutAgain() = runBlocking<Unit> {
        val txns = seed("Amazon Pa", "AMAZON PAY INDIA PRIVA")
        assertThat(CategoryChoices.isChosen(db, txns[1])).isFalse()
        CategoryChoices.apply(db, txns[0], SpendCategory.SHOPPING)
        assertThat(CategoryChoices.isChosen(db, txns[1])).isTrue()
    }
}
