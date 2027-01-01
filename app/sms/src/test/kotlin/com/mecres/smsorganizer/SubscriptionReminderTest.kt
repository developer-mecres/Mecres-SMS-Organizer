package com.mecres.smsorganizer

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import com.mecres.smsorganizer.data.ReminderEntity
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.finance.Cadence
import com.mecres.smsorganizer.finance.Subscription
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SubscriptionReminderTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, SmsDatabase::class.java).allowMainThreadQueries().build()
    private val zone = ZoneId.systemDefault()
    private val day = LocalDate.of(2027, 1, 1)
    private val now = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    @After fun close() = db.close()

    private fun sub(inDays: Long, name: String = "Netflix") =
        Subscription("b:$name|USD", name, Money(1549, "USD"), Cadence.MONTHLY, day.toEpochDay() + inDays, true, emptyList(), emptyList())

    private suspend fun open() = db.reminderDao().open().first()

    @Test fun oneReminderPerComingChargeAndItGoesWhenNoLongerWanted() = runBlocking<Unit> {
        val wanted = listOf(sub(3), sub(90, "iCloud"))
        SubscriptionStore.remind(db, wanted, now, zone)
        SubscriptionStore.remind(db, wanted, now, zone)
        assertThat(open().map { it.title }).containsExactly("Netflix")
        SubscriptionStore.remind(db, emptyList(), now, zone)
        assertThat(open()).isEmpty()
    }

    @Test fun oneMarkedPaidIsNotMadeAgain() = runBlocking<Unit> {
        SubscriptionStore.remind(db, listOf(sub(3)), now, zone)
        db.reminderDao().setStatus(open().single().id, "PAID")
        SubscriptionStore.remind(db, listOf(sub(3)), now, zone)
        assertThat(open()).isEmpty()
    }

    @Test fun theBanksOwnDueReminderIsNotDoubled() = runBlocking<Unit> {
        db.reminderDao().insert(
            ReminderEntity(kind = "BILL", title = "Card", dueDay = day.toEpochDay() + 3, amountMinor = 1549, currency = "USD", status = "OPEN", sourceMessageRef = null, sourceKey = "BILL|x"),
        )
        SubscriptionStore.remind(db, listOf(sub(3)), now, zone)
        assertThat(open().map { it.title }).containsExactly("Card")
    }
}
