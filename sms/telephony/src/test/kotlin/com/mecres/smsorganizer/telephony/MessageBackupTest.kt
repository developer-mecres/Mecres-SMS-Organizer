package com.mecres.smsorganizer.telephony

import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Sms
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.backup.Argon2idKdf
import com.mecres.smsorganizer.backup.BackupException
import com.mecres.smsorganizer.data.AppDatabase
import com.mecres.smsorganizer.data.BudgetEntity
import com.mecres.smsorganizer.data.ReminderEntity
import com.mecres.smsorganizer.data.SmsDatabase
import java.io.ByteArrayOutputStream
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
class MessageBackupTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, SmsDatabase::class.java).allowMainThreadQueries().build()
    private val backup = MessageBackup(ctx, AppDatabase({ db }, {})).apply { kdf = Argon2idKdf(memoryKiB = 8 * 1024, iterations = 1) }
    private lateinit var provider: FakeSmsProvider

    @Before fun setUp() {
        provider = Robolectric.buildContentProvider(FakeSmsProvider::class.java).create("sms").get()
        shadowOf(ctx.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_SMS)
    }
    @After fun close() = db.close()

    private fun add(id: Long, body: String, type: Int = 1) {
        provider.insert(Uri.parse("content://sms"), ContentValues().apply {
            put("_id", id); put("address", "+15550100"); put("body", body); put("date", id * 1000); put("type", type)
        })
    }
    private fun count() = ctx.contentResolver.query(Sms.CONTENT_URI, arrayOf("_id"), null, null, null)!!.use { it.count }
    private fun export() = ByteArrayOutputStream().also { out -> runBlocking { backup.export(out, "correct horse".toCharArray()) } }.toByteArray()
    private fun restore(bytes: ByteArray, pass: String = "correct horse") = runBlocking { backup.restore(bytes.inputStream(), pass.toCharArray()) }

    @Test fun restoreBringsBackOnlyWhatIsMissingAndNeverQueuesASend() {
        add(1, "hello"); add(2, "reply", type = 2); add(3, "waiting to send", type = 6)
        runBlocking { db.reminderDao().insert(ReminderEntity(kind = "CUSTOM", title = "Fees", dueDay = 20000, amountMinor = null, currency = null, status = "DONE", sourceMessageRef = null, sourceKey = null)) }
        runBlocking { db.financeDao().upsertBudget(BudgetEntity(scope = "OVERALL", categoryId = null, monthlyLimitMinor = 500, currency = "USD", alert80SentMonth = null, alert100SentMonth = null)) }
        val file = export()
        runBlocking { db.financeDao().deleteBudget("USD", 0) }
        assertThat(String(file, Charsets.ISO_8859_1)).doesNotContain("hello")
        assertThat(restore(file)).isEqualTo(0)
        ctx.contentResolver.delete(Sms.CONTENT_URI, null, null)
        provider.clear()
        assertThat(restore(file)).isEqualTo(2)
        assertThat(restore(file)).isEqualTo(0)
        assertThat(count()).isEqualTo(2)
        assertThat(runBlocking { db.reminderDao().all().first() }).hasSize(1)
        assertThat(runBlocking { db.financeDao().budgets().first() }).hasSize(1)
    }

    @Test fun aWrongPassphraseOrDamagedFileWritesNothing() {
        add(1, "hello")
        val file = export()
        provider.clear()
        assertThat(runCatching { restore(file, "wrong one") }.exceptionOrNull()).isInstanceOf(BackupException.WrongPassphrase::class.java)
        assertThat(runCatching { restore(file.copyOf(file.size - 5)) }.exceptionOrNull()).isInstanceOf(BackupException.Corrupt::class.java)
        assertThat(count()).isEqualTo(0)
    }
}
