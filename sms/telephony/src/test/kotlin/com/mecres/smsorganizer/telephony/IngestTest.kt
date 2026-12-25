package com.mecres.smsorganizer.telephony

import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.data.AppDatabase
import com.mecres.smsorganizer.data.SmsDatabase
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class IngestTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, SmsDatabase::class.java).allowMainThreadQueries().build()
    private val ingest = Ingest(ctx, AppDatabase({ db }, {}), ContactNames(ctx))
    private lateinit var provider: FakeSmsProvider
    private val now = LocalDate.of(2026, 12, 24).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Before fun setUp() {
        provider = Robolectric.buildContentProvider(FakeSmsProvider::class.java).create("sms").get()
        shadowOf(ctx.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_SMS)
        shadowOf(ctx.getSystemService(android.telephony.TelephonyManager::class.java)).setSimCountryIso("in")
    }
    @After fun close() = db.close()

    private fun add(id: Long, sender: String, body: String, date: Long = now - 1_000_000 + id) {
        provider.insert(Uri.parse("content://sms"), ContentValues().apply {
            put("_id", id); put("thread_id", 1); put("address", sender); put("body", body); put("date", date); put("type", 1)
        })
    }

    private fun run() = runBlocking { ingest.run(now, ZoneOffset.UTC) }
    private fun txns() = runBlocking { db.financeDao().txns(0, Long.MAX_VALUE).first() }
    private fun accounts() = runBlocking { db.financeDao().accounts().first() }
    private fun open() = runBlocking { db.reminderDao().open().first() }

    private val debit = "Rs.45.00 debited from A/c XX1234 on 01/12/26. Avl Bal Rs. 900.00"
    private val bill = "Your bill of Rs.599 is due on 05-01-2027."

    @Test fun asecondRunChangesNothingAndPaidStaysPaid() {
        add(1, "VM-HDFCBK-T", debit); add(2, "VM-AIRTEL-S", bill)
        assertThat(run()).isTrue()
        assertThat(txns()).hasSize(1)
        runBlocking { db.reminderDao().setStatus(open().single().id, "PAID") }
        add(3, "VM-AIRTEL-S", bill) // the same bill, nagging again
        run(); run()
        assertThat(txns()).hasSize(1)
        assertThat(accounts()).hasSize(1)
        assertThat(open()).isEmpty()
    }

    @Test fun theSamePaymentReportedByTwoHeadersCountsOnce() {
        add(1, "VM-HDFCBK-T", debit); add(2, "VM-HDFCCC", debit)
        run()
        assertThat(txns()).hasSize(1)
        assertThat(accounts()).hasSize(1)
    }

    @Test fun severalPaymentsInOneTextAreEachCounted() {
        add(1, "692632", "BofA: Debit card - 4321 charges made online, by phone or mail on March 05, 2026 for $12.00 and $12.00.")
        run(); run()
        assertThat(txns().map { it.amountMinor }).containsExactly(1200L, 1200L)
    }

    @Test fun aDeletedTextKeepsItsMoneyAndLeavesTheIndex() {
        add(1, "VM-HDFCBK-T", debit)
        run()
        provider.update(Uri.parse("content://sms"), ContentValues().apply { put("type", 2) }, "_id = 1", null)
        run()
        assertThat(txns()).hasSize(1)
        assertThat(runBlocking { db.messageIndexDao().count() }).isEqualTo(0)
    }

    @Test fun nothingIsReadWhenNotTheSmsApp() {
        shadowOf(ctx.getSystemService(RoleManager::class.java)).removeHeldRole(RoleManager.ROLE_SMS)
        add(1, "VM-HDFCBK-T", debit)
        assertThat(run()).isFalse()
        assertThat(txns()).isEmpty()
    }

    @Test fun anAccountIsKeptEvenWithoutAPayment() {
        add(1, "VM-CBSSBI-S", "Your a/c no. XXXXX654321 is made operative as per your request.")
        run(); run()
        assertThat(accounts().map { it.institution to it.last4 }).containsExactly("SBI" to "4321")
        assertThat(txns()).isEmpty()
    }

    @Test fun aCardNoticeAddsNothingWhenTheBankIsKnown() {
        add(1, "VM-HDFCBK-T", debit); add(2, "VM-HDFCBK-S", "Your HDFC Bank Debit Card 9876 was issued and will reach you soon.")
        run()
        assertThat(accounts().map { it.last4 }).containsExactly("1234")
    }
}
