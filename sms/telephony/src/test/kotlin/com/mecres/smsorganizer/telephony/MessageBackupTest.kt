package com.mecres.smsorganizer.telephony

import android.app.role.RoleManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Sms
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.backup.Argon2idKdf
import com.mecres.smsorganizer.backup.BackupArchive
import com.mecres.smsorganizer.backup.BackupException
import com.mecres.smsorganizer.mms.MmsPart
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
    private lateinit var mms: FakeMmsProvider

    @Before fun setUp() {
        provider = Robolectric.buildContentProvider(FakeSmsProvider::class.java).create("sms").get()
        mms = Robolectric.buildContentProvider(FakeMmsProvider::class.java).create("mms").get()
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("mms-sms", mms)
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
    private fun restore(bytes: ByteArray, pass: String = "correct horse") = runBlocking { backup.restore({ bytes.inputStream() }, pass.toCharArray()) }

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

    private val store get() = MmsStore(ctx)
    private val picture = ByteArray(5_000) { (it % 251).toByte() }

    private fun addPicture(box: Int, date: Long) = store.restore(
        box, if (box == Mms.INBOX) Mms.RETRIEVE_CONF else Mms.SEND_REQ, setOf("+15550100"), date,
        listOf(MmsPart("text/plain", "look".toByteArray(), charset = 106), MmsPart("image/jpeg", picture, name = "cat.jpg")),
        listOf("+15550100" to if (box == Mms.INBOX) Mms.FROM else Mms.TO),
    )!!

    private fun pictures() = store.rows("m_type IN (128, 132)", emptyArray())
    private fun bytesOf(message: Long) = ctx.contentResolver.query(Mms.PARTS, arrayOf("_id"), "mid = ? AND ct = 'image/jpeg'", arrayOf("$message"), null)!!
        .use { c -> c.moveToFirst(); ctx.contentResolver.openInputStream(ContentUris.withAppendedId(Mms.PARTS, c.getLong(0)))!!.use { it.readBytes() } }

    @Test fun pictureMessagesComeBackOnceWithTheirPhotoStarAndNothingToSend() {
        val received = addPicture(Mms.INBOX, 100)
        val sent = addPicture(Mms.SENT, 200)
        addPicture(Mms.OUTBOX, 300) // still waiting to be sent
        Stars(ctx).toggle(-received)
        val file = export()
        assertThat(restore(file)).isEqualTo(0)
        pictures().forEach { store.delete(it.id) }
        Stars(ctx).toggle(-received)
        assertThat(restore(file)).isEqualTo(2)
        assertThat(restore(file)).isEqualTo(0)
        val back = pictures().sortedBy { it.dateSeconds }
        assertThat(back.map { it.box }).containsExactly(Mms.INBOX, Mms.SENT).inOrder()
        assertThat(bytesOf(back[0].id)).isEqualTo(picture)
        assertThat(Stars(ctx).all()).contains(-back[0].id)
        assertThat(sent).isNotEqualTo(received)
    }

    @Test fun aFileFromBeforePicturesStillRestores() {
        val json = """{"messages":[{"a":"+15550100","b":"old","d":5,"s":0,"t":1,"star":false}],"reminders":[]}"""
        val out = ByteArrayOutputStream()
        BackupArchive.write(json.byteInputStream(), out, "correct horse".toCharArray(), backup.kdf)
        assertThat(restore(out.toByteArray())).isEqualTo(1)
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
