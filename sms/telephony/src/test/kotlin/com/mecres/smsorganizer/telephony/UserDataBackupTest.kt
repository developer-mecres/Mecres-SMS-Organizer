package com.mecres.smsorganizer.telephony

import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.data.AppDatabase
import com.mecres.smsorganizer.data.BudgetEntity
import com.mecres.smsorganizer.data.DatabaseKeyUnavailableException
import com.mecres.smsorganizer.data.MerchantEntity
import com.mecres.smsorganizer.data.ReminderEntity
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.model.Category
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Google (Android) backup of what the user typed or chose (Arif, 29 Dec 2026; REQUESTS.md G-01 to G-12). The encrypted
 * database cannot move phones (its key never leaves the phone), so a small record of the user's own choices is what
 * Android backs up. Messages and transactions are never in it: they are read again from the texts.
 */
class MessageKeyTest {
    @Test fun sameMessageSameKeyAndNoReadableParts() {
        val a = MessageKey.of("+15550100", 1_700_000_000_000, "Your parcel is out for delivery")
        assertThat(MessageKey.of("+15550100", 1_700_000_000_000, "Your parcel is out for delivery")).isEqualTo(a)
        assertThat(a).doesNotContain("5550100")
        assertThat(a).doesNotContain("parcel")
        assertThat(a).matches("[0-9a-f]{32}")
    }

    @Test fun anyDifferenceGivesAnotherKey() {
        val a = MessageKey.of("+15550100", 1000, "hi")
        assertThat(MessageKey.of("+15550101", 1000, "hi")).isNotEqualTo(a)
        assertThat(MessageKey.of("+15550100", 1001, "hi")).isNotEqualTo(a)
        assertThat(MessageKey.of("+15550100", 1000, "hi!")).isNotEqualTo(a)
        // Fields cannot run into each other.
        assertThat(MessageKey.of("ab", 1, "c")).isNotEqualTo(MessageKey.of("a", 1, "bc"))
    }
}

@RunWith(RobolectricTestRunner::class)
class UserDataCodecTest {
    private val sample = UserData(
        prefs = mapOf("settings" to mapOf("theme" to "DARK", "app_lock" to true), "txn_sort" to mapOf("recent" to "AMOUNT_DESC")),
        senders = mapOf("VM-HDFCBK" to "TRANSACTIONS"),
        merchants = listOf(UserMerchant("swiggy", "Swiggy", 3)),
        budgets = listOf(UserBudget("OVERALL", null, 2_000_000, "INR"), UserBudget("CATEGORY", 3, 500_000, "INR")),
        reminders = listOf(UserReminder("BILL", "Electricity", 20_000, 150_000, "INR", "PAID", "k1"), UserReminder("CUSTOM", "Call bank", 20_010, null, null, "OPEN", null)),
        stars = setOf(MessageKey.of("+15550100", 1000, "hi")),
        reactions = mapOf(MessageKey.of("+15550100", 2000, "yo") to "👍"),
    )

    @Test fun roundTripKeepsEverything() {
        assertThat(UserDataCodec.decode(UserDataCodec.encode(sample))).isEqualTo(sample)
    }

    @Test fun emptyRecordRoundTrips() {
        val empty = UserData()
        assertThat(UserDataCodec.decode(UserDataCodec.encode(empty))).isEqualTo(empty)
    }

    @Test fun damagedFileIsATypedError() {
        assertThrows(UserDataException.Damaged::class.java) { UserDataCodec.decode("{not json".toByteArray()) }
        assertThrows(UserDataException.Damaged::class.java) { UserDataCodec.decode(ByteArray(0)) }
        assertThrows(UserDataException.Damaged::class.java) { UserDataCodec.decode("""{"v":1,"budgets":"x"}""".toByteArray()) }
    }

    /** An older app after a restore from a newer one: it must not guess at fields it does not know. */
    @Test fun newerFormatIsATypedError() {
        assertThrows(UserDataException.TooNew::class.java) { UserDataCodec.decode("""{"v":99}""".toByteArray()) }
    }

    @Test fun unknownFieldsAreIgnored() {
        val json = String(UserDataCodec.encode(sample)).replaceFirst("{", """{"future":[1,2,3],""")
        assertThat(UserDataCodec.decode(json.toByteArray())).isEqualTo(sample)
    }

    @Test fun oversizedFileIsRefusedBeforeParsing() {
        assertThrows(UserDataException.Damaged::class.java) { UserDataCodec.decode(ByteArray(UserDataCodec.MAX_BYTES + 1) { ' '.code.toByte() }) }
    }

    /** Android's backup keeps at most 25 MB per app. A heavy user stays far below it. */
    @Test fun heavyUserStaysSmall() {
        val heavy = UserData(
            prefs = mapOf("settings" to (1..12).associate { "k$it" to "VALUE_$it" }),
            senders = (1..2_000).associate { "+9198765${it.toString().padStart(5, '0')}" to "PERSONAL" },
            merchants = (1..5_000).map { UserMerchant("merchant name number $it", "Merchant Name Number $it", (it % 12).toLong()) },
            budgets = (1..200).map { UserBudget("CATEGORY", it.toLong(), 100_000L * it, "INR") },
            reminders = (1..10_000).map { UserReminder("BILL", "Electricity bill for flat $it", 20_000L + it, 150_000, "INR", "PAID", "bill-key-$it") },
            stars = (1..20_000).map { MessageKey.of("+15550100", it.toLong(), "m$it") }.toSet(),
            reactions = (1..5_000).associate { MessageKey.of("+15550100", it.toLong(), "r$it") to "❤️" },
        )
        val size = UserDataCodec.encode(heavy).size
        println("Heavy user's record: ${size / 1024} KiB")
        assertThat(size).isLessThan(5 * 1024 * 1024)
        assertThat(size).isLessThan(UserDataCodec.MAX_BYTES)
    }

    @Test fun typicalUserIsTiny() {
        val typical = sample.copy(
            senders = (1..40).associate { "+9198765${it.toString().padStart(5, '0')}" to "PERSONAL" },
            merchants = (1..60).map { UserMerchant("m$it", "Merchant $it", 1) },
            reminders = (1..80).map { UserReminder("BILL", "Bill $it", 20_000L + it, 1_000, "INR", "PAID", "k$it") },
            stars = (1..100).map { MessageKey.of("a", it.toLong(), "b") }.toSet(),
        )
        val size = UserDataCodec.encode(typical).size
        println("Typical user's record: ${size / 1024} KiB")
        assertThat(size).isLessThan(64 * 1024)
    }
}

@RunWith(RobolectricTestRunner::class)
class UserDataBackupTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(ctx, SmsDatabase::class.java).allowMainThreadQueries().build()
    private val backup = UserDataBackup(ctx, AppDatabase({ db }, {}))
    private lateinit var provider: FakeSmsProvider

    @Before fun setUp() {
        provider = Robolectric.buildContentProvider(FakeSmsProvider::class.java).create("sms").get()
        shadowOf(ctx.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_SMS)
    }
    @After fun close() = db.close()

    private fun sms(id: Long, body: String, address: String = "+15550100") {
        provider.insert(Uri.parse("content://sms"), ContentValues().apply { put("_id", id); put("address", address); put("body", body); put("date", id * 1000); put("type", 1) })
    }
    private fun prefs(name: String) = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun fillPhone() = runBlocking<Unit> {
        prefs("settings").edit().putString("theme", "DARK").putBoolean("app_lock", true).putInt("sim", 3)
            .putBoolean("share_categories", true).putString("filter", "TRANSACTIONS").commit()
        prefs("txn_sort").edit().putString("recent", "AMOUNT_DESC").commit()
        SenderCategories(ctx).set("VM-HDFCBK", Category.TRANSACTIONS)
        db.financeDao().putMerchant(MerchantEntity(nameNorm = "swiggy", display = "Swiggy", categoryId = 3))
        db.financeDao().upsertBudget(BudgetEntity(scope = "OVERALL", categoryId = null, monthlyLimitMinor = 2_000_000, currency = "INR", alert80SentMonth = "2026-12", alert100SentMonth = null))
        db.reminderDao().insert(ReminderEntity(kind = "BILL", title = "Electricity", dueDay = 20_000, amountMinor = 150_000, currency = "INR", status = "PAID", sourceMessageRef = "sms:7", sourceKey = "k1"))
        db.reminderDao().insert(ReminderEntity(kind = "CUSTOM", title = "Call bank", dueDay = 20_010, amountMinor = null, currency = null, status = "OPEN", sourceMessageRef = null, sourceKey = null))
        sms(7, "Your electricity bill is due"); sms(8, "Lunch at 1?")
        Stars(ctx).toggle(8)
        Reactions(ctx).set(7, "👍")
    }

    @Test fun recordHoldsTheUsersOwnChoices() = runBlocking<Unit> {
        fillPhone()
        val d = backup.build()
        assertThat(d.prefs["settings"]).containsExactly("theme", "DARK", "app_lock", true, "filter", "TRANSACTIONS")
        assertThat(d.prefs["txn_sort"]).containsExactly("recent", "AMOUNT_DESC")
        assertThat(d.senders.values).containsExactly("TRANSACTIONS")
        assertThat(d.merchants).containsExactly(UserMerchant("swiggy", "Swiggy", 3))
        assertThat(d.budgets).containsExactly(UserBudget("OVERALL", null, 2_000_000, "INR"))
        assertThat(d.reminders.map { it.title }).containsExactly("Electricity", "Call bank")
        assertThat(d.stars).containsExactly(MessageKey.of("+15550100", 8000, "Lunch at 1?"))
        assertThat(d.reactions).containsExactly(MessageKey.of("+15550100", 7000, "Your electricity bill is due"), "👍")
    }

    /** The SIM id differs on another phone; the sharing choice is a consent, asked again on the new phone. */
    @Test fun phoneSpecificAndConsentSettingsAreLeftOut() = runBlocking<Unit> {
        fillPhone()
        val settings = backup.build().prefs["settings"].orEmpty()
        assertThat(settings).doesNotContainKey("sim")
        assertThat(settings).doesNotContainKey("share_categories")
    }

    @Test fun noMessageTextOrPhoneNumbersInTheRecordBeyondSenderChoices() = runBlocking<Unit> {
        fillPhone()
        val text = String(UserDataCodec.encode(backup.build()))
        assertThat(text).doesNotContain("Lunch at 1?")
        assertThat(text).doesNotContain("electricity bill is due")
        assertThat(text).doesNotContain("+15550100")
        assertThat(text).doesNotContain("sms:7")
    }

    @Test fun withoutTheDatabaseTheRestIsStillRecorded() = runBlocking<Unit> {
        fillPhone()
        val broken = UserDataBackup(ctx, AppDatabase({ throw DatabaseKeyUnavailableException(null) }, {}))
        val d = broken.build()
        assertThat(d.prefs["settings"]).containsKey("theme")
        assertThat(d.merchants).isEmpty()
        assertThat(d.reminders).isEmpty()
    }

    /** A passing database error must not replace a good backup with an empty one. */
    @Test fun aPassingDatabaseErrorFailsTheBackup() {
        val failing = UserDataBackup(ctx, AppDatabase({ throw java.io.IOException("disk I/O error") }, {}))
        assertThrows(UserDataException.NotReady::class.java) { runBlocking { failing.build() } }
    }

    @Test fun restoreOnANewPhoneBringsEverythingBack() = runBlocking<Unit> {
        fillPhone()
        val record = backup.build()
        // The new phone: nothing of ours, the same texts restored by the phone's own message backup, new ids.
        listOf("settings", "txn_sort", "sender_categories", "stars", "reactions").forEach { prefs(it).edit().clear().commit() }
        db.clearAllTables()
        provider.clear()
        provider.insert(Uri.parse("content://sms"), ContentValues().apply { put("_id", 101); put("address", "+15550100"); put("body", "Your electricity bill is due"); put("date", 7000); put("type", 1) })
        provider.insert(Uri.parse("content://sms"), ContentValues().apply { put("_id", 102); put("address", "+15550100"); put("body", "Lunch at 1?"); put("date", 8000); put("type", 1) })

        backup.importSettings(record)
        val result = backup.importData(record)

        assertThat(prefs("settings").getString("theme", null)).isEqualTo("DARK")
        assertThat(prefs("settings").getBoolean("app_lock", false)).isTrue()
        assertThat(prefs("settings").contains("sim")).isFalse()
        assertThat(prefs("txn_sort").getString("recent", null)).isEqualTo("AMOUNT_DESC")
        assertThat(SenderCategories(ctx).of("VM-HDFCBK")).isEqualTo(Category.TRANSACTIONS)
        assertThat(db.financeDao().merchants().first().map { it.display }).containsExactly("Swiggy")
        assertThat(db.financeDao().budgets().first().map { it.monthlyLimitMinor }).containsExactly(2_000_000L)
        val reminders = db.reminderDao().all().first()
        assertThat(reminders.map { it.title to it.status }).containsExactly("Electricity" to "PAID", "Call bank" to "OPEN")
        assertThat(reminders.all { it.sourceMessageRef == null }).isTrue()
        assertThat(Stars(ctx).all()).containsExactly(102L)
        assertThat(Reactions(ctx).all()).containsExactly(101L, "👍")
        assertThat(result.pendingStars).isEmpty()
        assertThat(result.pendingReactions).isEmpty()
    }

    /** What the user already set on the new phone is newer than the backup and stays. */
    @Test fun choicesAlreadyOnThePhoneWin() = runBlocking<Unit> {
        fillPhone()
        val record = backup.build()
        prefs("settings").edit().putString("theme", "LIGHT").commit()
        db.financeDao().putMerchant(MerchantEntity(nameNorm = "swiggy", display = "Swiggy", categoryId = 9))
        backup.importSettings(record)
        backup.importData(record)
        assertThat(prefs("settings").getString("theme", null)).isEqualTo("LIGHT")
        assertThat(db.financeDao().merchants().first().single().categoryId).isEqualTo(9L)
    }

    @Test fun importingTwiceAddsNothingTheSecondTime() = runBlocking<Unit> {
        fillPhone()
        val record = backup.build()
        db.clearAllTables()
        backup.importData(record)
        backup.importData(record)
        assertThat(db.reminderDao().all().first()).hasSize(2)
        assertThat(db.financeDao().budgets().first()).hasSize(1)
        assertThat(db.financeDao().merchants().first()).hasSize(1)
        assertThat(Stars(ctx).all()).containsExactly(8L) // still starred once, not toggled off
    }

    /** The phone's own message restore may still be running: stars for texts not there yet wait. */
    @Test fun starsForTextsNotYetRestoredAreReturnedAsPending() = runBlocking<Unit> {
        fillPhone()
        val record = backup.build()
        prefs("stars").edit().clear().commit(); prefs("reactions").edit().clear().commit()
        provider.clear()
        val first = backup.importData(record)
        assertThat(first.pendingStars).hasSize(1)
        assertThat(first.pendingReactions).hasSize(1)
        provider.insert(Uri.parse("content://sms"), ContentValues().apply { put("_id", 200); put("address", "+15550100"); put("body", "Lunch at 1?"); put("date", 8000); put("type", 1) })
        val left = backup.matchMarks(first.pendingStars, first.pendingReactions)
        assertThat(Stars(ctx).all()).containsExactly(200L)
        assertThat(left.pendingStars).isEmpty()
        assertThat(left.pendingReactions).hasSize(1)
    }

    @Test fun withoutSmsAccessMarksWaitAndTheRestIsImported() = runBlocking<Unit> {
        fillPhone()
        val record = backup.build()
        db.clearAllTables()
        shadowOf(ctx.getSystemService(RoleManager::class.java)).removeHeldRole(RoleManager.ROLE_SMS)
        val result = backup.importData(record)
        assertThat(db.reminderDao().all().first()).hasSize(2)
        assertThat(result.pendingStars).hasSize(1)
    }

    /** A record from someone else's hands: only known settings, valid categories and sane sizes get in. */
    @Test fun hostileRecordCannotWriteAnythingElse() = runBlocking<Unit> {
        val hostile = UserData(
            prefs = mapOf(
                "settings" to mapOf("theme" to "DARK", "share_categories" to true, "sim" to 1, "telemetry_choice" to "GRANTED"),
                "onboarding" to mapOf("done" to true),
                "txn_sort" to mapOf("recent" to "x".repeat(10_000)),
            ),
            senders = mapOf("VM-X" to "NOT_A_CATEGORY"),
            budgets = listOf(UserBudget("OVERALL", 5, -1, "INR"), UserBudget("WHATEVER", null, 100, "INR")),
            reminders = listOf(UserReminder("BILL", "t".repeat(100_000), 1, null, null, "OPEN", null)),
        )
        backup.importSettings(hostile)
        backup.importData(hostile)
        assertThat(prefs("settings").all.keys).containsExactly("theme")
        assertThat(prefs("onboarding").all).isEmpty()
        assertThat(prefs("txn_sort").all).isEmpty()
        assertThat(SenderCategories(ctx).all()).isEmpty()
        assertThat(db.financeDao().budgets().first()).isEmpty()
        assertThat(db.reminderDao().all().first()).isEmpty()
    }

    @Test fun parallelImportsDoNotDoubleAnything() = runBlocking<Unit> {
        fillPhone()
        val record = backup.build()
        db.clearAllTables()
        (1..6).map { async { backup.importData(record) } }.awaitAll()
        assertThat(db.reminderDao().all().first()).hasSize(2)
        assertThat(db.financeDao().budgets().first()).hasSize(1)
    }
}
