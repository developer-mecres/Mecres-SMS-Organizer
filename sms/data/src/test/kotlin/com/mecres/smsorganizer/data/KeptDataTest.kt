package com.mecres.smsorganizer.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Keep app data on uninstall (REQUESTS.md K-02 to K-04). With "Keep app data" ticked, Android keeps the app's files and
 * its Keystore entries (the app keeps its user id), so a reinstall finds db.key, its wrapping key and sms.db again.
 * When any part is gone, the app must say so and offer recovery, never make a new key over old data.
 */
class DatabaseKeyPlanTest {
    @Test fun freshInstallMakesAKey() {
        assertThat(DatabaseKey.plan(keyFileExists = false, wrapKeyExists = false, databaseExists = false)).isEqualTo(DatabaseKey.Plan.CREATE)
    }

    /** Kept data: everything is still there, so the old key is opened, not replaced. */
    @Test fun keptDataOpensTheOldKey() {
        assertThat(DatabaseKey.plan(keyFileExists = true, wrapKeyExists = true, databaseExists = true)).isEqualTo(DatabaseKey.Plan.UNWRAP)
    }

    /** Android 11 to 14 clear the Keystore when the app stays installed for another user or profile, even with kept data. */
    @Test fun keptFilesButKeystoreClearedIsLost() {
        assertThat(DatabaseKey.plan(keyFileExists = true, wrapKeyExists = false, databaseExists = true)).isEqualTo(DatabaseKey.Plan.LOST)
        assertThat(DatabaseKey.plan(keyFileExists = true, wrapKeyExists = false, databaseExists = false)).isEqualTo(DatabaseKey.Plan.LOST)
    }

    @Test fun databaseWithoutItsKeyFileIsLost() {
        assertThat(DatabaseKey.plan(keyFileExists = false, wrapKeyExists = true, databaseExists = true)).isEqualTo(DatabaseKey.Plan.LOST)
        assertThat(DatabaseKey.plan(keyFileExists = false, wrapKeyExists = false, databaseExists = true)).isEqualTo(DatabaseKey.Plan.LOST)
    }

    /** "Clear storage" can leave the Keystore entry behind with no files: a new database key is safe then. */
    @Test fun wrapKeyLeftWithoutFilesMakesANewKey() {
        assertThat(DatabaseKey.plan(keyFileExists = false, wrapKeyExists = true, databaseExists = false)).isEqualTo(DatabaseKey.Plan.CREATE)
    }
}

@RunWith(RobolectricTestRunner::class)
class OpenFailureTest {

    @Test fun keyProblemsAreLost() {
        assertThat(AppDatabase.classify(DatabaseKeyUnavailableException(null))).isEqualTo(DbState.KeyLost)
        assertThat(AppDatabase.classify(RuntimeException("file is not a database: , while compiling: select count(*) from sqlite_master"))).isEqualTo(DbState.KeyLost)
    }

    /** Kept data from a version this build cannot read: Try again can never work, so offer recovery. */
    @Test fun missingMigrationIsLostNotRetried() {
        val e = IllegalStateException("A migration from 1 to 2 was required but not found. Please provide the necessary Migration path via RoomDatabase.Builder.addMigration(...)")
        assertThat(AppDatabase.classify(e)).isEqualTo(DbState.KeyLost)
    }

    @Test fun olderAppOverNewerDataIsLost() {
        val e = IllegalStateException("A migration from 3 to 1 was required but not found. Please provide the necessary Migration path")
        assertThat(AppDatabase.classify(e)).isEqualTo(DbState.KeyLost)
    }

    @Test fun schemaChangedWithoutAVersionIsLost() {
        val e = IllegalStateException("Room cannot verify the data integrity. Looks like you've changed schema but forgot to update the version number.")
        assertThat(AppDatabase.classify(e)).isEqualTo(DbState.KeyLost)
    }

    @Test fun passingProblemsAreRetried() {
        assertThat(AppDatabase.classify(IOException("disk I/O error"))).isEqualTo(DbState.Failed)
        assertThat(AppDatabase.classify(IllegalStateException("database is locked"))).isEqualTo(DbState.Failed)
        assertThat(AppDatabase.classify(UnsatisfiedLinkError("sqlcipher"))).isEqualTo(DbState.Failed)
        assertThat(AppDatabase.classify(IllegalStateException(null as String?))).isEqualTo(DbState.Failed)
    }

    // runBlocking, not runTest: the database lock times out on real time, and runTest's virtual clock jumps ahead
    // while the open runs on Dispatchers.IO, so the lock would report a stuck holder at once.
    @Test fun openUsesTheSameRules() = runBlocking {
        val db = AppDatabase({ throw IllegalStateException("A migration from 1 to 2 was required but not found.") }, {})
        assertThat(db.open()).isEqualTo(DbState.KeyLost)
        assertThat(db.state.value).isEqualTo(DbState.KeyLost)
    }

    /** Many screens open the database at once after a reinstall: every one gets the same answer, none crashes. */
    @Test fun concurrentOpensAllGetTheSameAnswer() = runBlocking {
        val tries = AtomicInteger()
        val db = AppDatabase({ tries.incrementAndGet(); throw DatabaseKeyUnavailableException(null) }, {})
        val states = (1..8).map { async { db.open() } }.awaitAll()
        assertThat(states.toSet()).containsExactly(DbState.KeyLost)
        assertThat(tries.get()).isAtLeast(1)
    }

    @Test fun startingFreshWipesThenOpens() = runBlocking {
        val wiped = AtomicInteger()
        var broken = true
        val fresh = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SmsDatabase::class.java).build()
        try {
            val db = AppDatabase({ if (broken) throw DatabaseKeyUnavailableException(null) else fresh }, { wiped.incrementAndGet(); broken = false })
            assertThat(db.open()).isEqualTo(DbState.KeyLost)
            assertThat(db.reset()).isInstanceOf(DbState.Ready::class.java)
            assertThat(wiped.get()).isEqualTo(1)
        } finally { fresh.close() }
    }
}

/** What a kept-data reinstall looks like to Room: the same file opened by a new process. */
@RunWith(RobolectricTestRunner::class)
class KeptDatabaseFileTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val name = "kept-test.db"

    @After fun clean() { ctx.deleteDatabase(name) }

    private fun open() = Room.databaseBuilder(ctx, SmsDatabase::class.java, name).allowMainThreadQueries().build()

    @Test fun remindersAndBudgetsSurviveCloseAndReopen() = runTest {
        open().apply {
            reminderDao().insert(ReminderEntity(kind = "BILL", title = "Electricity", dueDay = 20_000, amountMinor = 150_000, currency = "INR", status = "OPEN", sourceMessageRef = null, sourceKey = "k1"))
            financeDao().upsertBudget(BudgetEntity(scope = "OVERALL", categoryId = null, monthlyLimitMinor = 2_000_000, currency = "INR", alert80SentMonth = null, alert100SentMonth = null))
            close()
        }
        val again = open()
        try {
            assertThat(again.reminderDao().all().first().map { it.title }).containsExactly("Electricity")
            assertThat(again.financeDao().budgets().first().map { it.monthlyLimitMinor }).containsExactly(2_000_000L)
        } finally { again.close() }
    }
}
