package com.mecres.smsorganizer

import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.data.BudgetEntity
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.data.TxnEntity
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class BudgetAlertsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, SmsDatabase::class.java).allowMainThreadQueries().build()
    private val now = LocalDate.of(2026, 6, 15).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @After fun close() = db.close()

    private suspend fun spend(amount: Long, key: String) =
        db.financeDao().insertTxn(TxnEntity(accountId = 1, messageRef = null, postedAt = now, amountMinor = amount, currency = "USD", direction = "OUT", dedupeKey = key))

    private fun notices() = shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications

    @Test fun eachThresholdIsSentOnceEvenWhenTwoChecksRunTogether() = runBlocking {
        db.financeDao().upsertBudget(BudgetEntity(scope = "OVERALL", categoryId = null, monthlyLimitMinor = 1000, currency = "USD", alert80SentMonth = null, alert100SentMonth = null))
        spend(850, "a")
        List(4) { launch { BudgetAlerts.check(ctx, db, now) } }.forEach { it.join() }
        assertThat(db.financeDao().budgets().first().single().alert80SentMonth).isEqualTo("2026-06")
        assertThat(notices()).hasSize(1)
        spend(500, "b")
        BudgetAlerts.check(ctx, db, now)
        BudgetAlerts.check(ctx, db, now)
        assertThat(db.financeDao().budgets().first().single().alert100SentMonth).isEqualTo("2026-06")
    }
}
