package com.mecres.smsorganizer

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.backup.UserDataBackupAgent
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.model.DefaultSim
import com.mecres.smsorganizer.telephony.MarksLeft
import com.mecres.smsorganizer.telephony.UserData
import com.mecres.smsorganizer.telephony.UserDataCodec
import com.mecres.smsorganizer.telephony.UserDataException
import com.mecres.smsorganizer.telephony.UserDataPrefs
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParser

/**
 * Google (Android) backup of the user's own choices (REQUESTS.md G-01 to G-12). The record exists only while Android
 * backs up (written, backed up, deleted) and after a restore until the app has read it back.
 */
@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val record = UserData(prefs = mapOf("settings" to mapOf("theme" to "DARK")))
    private val bytes = UserDataCodec.encode(record)

    @Test fun backupWritesTheRecordOnlyWhileAndroidBacksUp() {
        var seen = false
        val ran = AutoBackup.runBackup(ctx, build = { bytes }) {
            seen = AutoBackup.recordFile(ctx).readBytes().contentEquals(bytes)
        }
        assertThat(ran).isTrue()
        assertThat(seen).isTrue()
        assertThat(AutoBackup.recordFile(ctx).exists()).isFalse()
    }

    @Test fun theRecordIsDeletedEvenWhenTheBackupFails() {
        assertThrows(IllegalStateException::class.java) { AutoBackup.runBackup(ctx, build = { bytes }) { error("transport gone") } }
        assertThat(AutoBackup.recordFile(ctx).exists()).isFalse()
    }

    @Test fun switchedOffBacksUpNothing() {
        AutoBackup.setOn(ctx, false)
        val builds = AtomicInteger()
        var backedUp = false
        assertThat(AutoBackup.runBackup(ctx, build = { builds.incrementAndGet(); bytes }) { backedUp = true }).isFalse()
        assertThat(builds.get()).isEqualTo(0)
        assertThat(backedUp).isFalse()
    }

    @Test fun onByDefault() {
        assertThat(AutoBackup.isOn(ctx)).isTrue()
        AutoBackup.setOn(ctx, false)
        assertThat(AutoBackup.isOn(ctx)).isFalse()
        AutoBackup.setOn(ctx, true)
        assertThat(AutoBackup.isOn(ctx)).isTrue()
    }

    /** A passing database error fails this backup, so Android keeps the previous one instead of an empty one. */
    @Test fun aRecordThatCannotBeBuiltFailsTheBackup() {
        var backedUp = false
        assertThrows(IOException::class.java) { AutoBackup.runBackup(ctx, build = { throw UserDataException.NotReady(null) }) { backedUp = true } }
        assertThat(backedUp).isFalse()
        assertThat(AutoBackup.recordFile(ctx).exists()).isFalse()
    }

    @Test fun anOversizedRecordFailsTheBackup() {
        assertThrows(IOException::class.java) { AutoBackup.runBackup(ctx, build = { ByteArray(UserDataCodec.MAX_BYTES + 1) }) {} }
        assertThat(AutoBackup.recordFile(ctx).exists()).isFalse()
    }

    private fun restored() = AutoBackup.recordFile(ctx).apply { parentFile!!.mkdirs(); writeBytes(bytes) }

    @Test fun settingsComeBackBeforeAnythingElseAndTheRecordStaysForTheData() {
        restored()
        var applied: UserData? = null
        AutoBackup.applyRestoredSettings(ctx) { applied = it }
        assertThat(applied).isEqualTo(record)
        assertThat(AutoBackup.recordFile(ctx).exists()).isTrue()
    }

    @Test fun noRecordMeansNoRestore() = runBlocking<Unit> {
        var calls = 0
        AutoBackup.applyRestoredSettings(ctx) { calls++ }
        assertThat(AutoBackup.finishRestore(ctx, { calls++; MarksLeft() }) { calls++ }).isFalse()
        assertThat(calls).isEqualTo(0)
    }

    @Test fun aDamagedRecordIsDroppedNotRetriedForever() {
        AutoBackup.recordFile(ctx).apply { parentFile!!.mkdirs(); writeText("{broken") }
        var calls = 0
        AutoBackup.applyRestoredSettings(ctx) { calls++ }
        assertThat(calls).isEqualTo(0)
        assertThat(AutoBackup.recordFile(ctx).exists()).isFalse()
    }

    @Test fun restoreImportsTheDataThenRescansThenDeletesTheRecord() = runBlocking<Unit> {
        restored()
        val order = mutableListOf<String>()
        assertThat(AutoBackup.finishRestore(ctx, { order += "import"; MarksLeft() }) { order += "rescan" }).isTrue()
        assertThat(order).containsExactly("import", "rescan").inOrder()
        assertThat(AutoBackup.recordFile(ctx).exists()).isFalse()
    }

    @Test fun databaseNotReadyKeepsTheRecordForTheNextStart() = runBlocking<Unit> {
        restored()
        var rescans = 0
        assertThat(AutoBackup.finishRestore(ctx, { throw UserDataException.NotReady(null) }) { rescans++ }).isFalse()
        assertThat(rescans).isEqualTo(0)
        assertThat(AutoBackup.recordFile(ctx).exists()).isTrue()
    }

    @Test fun restoreRunsOnceWhenStartedTwiceAtOnce() = runBlocking<Unit> {
        restored()
        val imports = AtomicInteger()
        val results = (1..5).map { async { AutoBackup.finishRestore(ctx, { imports.incrementAndGet(); delay(20); MarksLeft() }) {} } }.awaitAll()
        assertThat(imports.get()).isEqualTo(1)
        assertThat(results.count { it }).isEqualTo(1)
    }

    @Test fun marksForTextsNotYetBackAreRetriedThenDroppedAfter30Days() = runBlocking<Unit> {
        restored()
        val waiting = MarksLeft(setOf("star-key"), mapOf("reaction-key" to "👍"))
        AutoBackup.finishRestore(ctx, { waiting }) {}
        var asked: MarksLeft? = null
        AutoBackup.retryPendingMarks(ctx, now = System.currentTimeMillis()) { stars, reactions -> asked = MarksLeft(stars, reactions); MarksLeft(emptySet(), reactions) }
        assertThat(asked).isEqualTo(waiting)
        var later: MarksLeft? = null
        AutoBackup.retryPendingMarks(ctx, now = System.currentTimeMillis()) { s, r -> later = MarksLeft(s, r); MarksLeft(s, r) }
        assertThat(later).isEqualTo(MarksLeft(emptySet(), mapOf("reaction-key" to "👍")))
        var tooLate = false
        AutoBackup.retryPendingMarks(ctx, now = System.currentTimeMillis() + 31L * 24 * 3_600_000) { s, r -> tooLate = true; MarksLeft(s, r) }
        assertThat(tooLate).isFalse()
        var after = false
        AutoBackup.retryPendingMarks(ctx) { s, r -> after = true; MarksLeft(s, r) }
        assertThat(after).isFalse()
    }
}

@RunWith(RobolectricTestRunner::class)
class AutoBackupRulesTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val info = ctx.packageManager.getApplicationInfo(ctx.packageName, 0)

    @Test fun backupIsOnThroughOurAgentWithFullBackupRules() {
        assertThat(info.flags and ApplicationInfo.FLAG_ALLOW_BACKUP).isNotEqualTo(0)
        assertThat(info.flags and ApplicationInfo.FLAG_FULL_BACKUP_ONLY).isNotEqualTo(0)
        assertThat(info.backupAgentName).isEqualTo(UserDataBackupAgent::class.java.name)
    }

    private data class Rule(val section: String, val tag: String, val domain: String?, val path: String?, val attrs: Map<String, String>)

    private fun rules(id: Int): List<Rule> {
        val p = ctx.resources.getXml(id)
        val out = mutableListOf<Rule>()
        var section = ""
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            val attrs = (0 until p.attributeCount).associate { p.getAttributeName(it) to p.getAttributeValue(it) }
            when (p.name) {
                "cloud-backup", "device-transfer" -> { section = p.name; out += Rule(section, p.name, null, null, attrs) }
                "include", "exclude" -> out += Rule(section, p.name, attrs["domain"], attrs["path"], attrs)
            }
        }
        return out
    }

    private val allowed = setOf("file" to "auto_backup/", "sharedpref" to "community_id.xml")

    /** Android 12+: only the record and the community code; never the database, keys, messages or other settings. */
    @Test fun android12RulesIncludeOnlyTheRecordAndTheCommunityCode() {
        val r = rules(R.xml.data_extraction_rules)
        for (section in listOf("cloud-backup", "device-transfer")) {
            val includes = r.filter { it.section == section && it.tag == "include" }.map { it.domain to it.path }.toSet()
            assertThat(includes).isEqualTo(allowed)
        }
        // Cloud backup only when Android can encrypt it with the screen lock.
        assertThat(r.single { it.tag == "cloud-backup" }.attrs["disableIfNoEncryptionCapabilities"]).isEqualTo("true")
    }

    @Test fun android10And11RulesIncludeOnlyTheRecordAndTheCommunityCodeEncrypted() {
        val r = rules(R.xml.backup_rules)
        val includes = r.filter { it.tag == "include" }
        assertThat(includes.map { it.domain to it.path }.toSet()).isEqualTo(allowed)
        assertThat(includes.all { it.attrs["requireFlags"] == "clientSideEncryption" }).isTrue()
    }
}

/** Every setting the app stores is either in the record or left out on purpose; a new one cannot slip by. */
@RunWith(RobolectricTestRunner::class)
class AutoBackupSettingsCoverageTest {
    @Test fun everyStoredSettingIsDecidedFor() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        SettingsStore(ctx).save(AppSettings(defaultSim = DefaultSim.Fixed(2), shareCategories = true))
        val stored = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).all.keys
        assertThat(UserDataPrefs.SETTINGS_KEPT + UserDataPrefs.SETTINGS_LEFT_OUT).containsAtLeastElementsIn(stored)
        assertThat(UserDataPrefs.SETTINGS_LEFT_OUT).containsExactly("sim", "share_categories")
    }

    @Test fun sortChoicesAreKept() {
        assertThat(UserDataPrefs.KEPT_FILES).contains(TxnSortStore.FILE)
    }
}

@RunWith(RobolectricTestRunner::class)
class AutoBackupSwitchTest {
    @get:Rule val compose = createComposeRule()
    private val strings = ResourceStrings(ApplicationProvider.getApplicationContext())

    @Test fun backupScreenHasTheGoogleBackupSwitchOnByDefault() {
        var on by mutableStateOf(true)
        val changes = mutableListOf<Boolean>()
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                BackupScreen(BackupStatus(), isDefault = true, onBack = {}, onBackUp = {}, onRestore = {}, googleBackupOn = on, onGoogleBackup = { changes += it; on = it })
            }
        }
        compose.onNodeWithTag("google_backup_switch").performScrollTo().assertIsOn().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("google_backup_switch").assertIsOff()
        assertThat(changes).containsExactly(false)
        compose.onNodeWithTag("google_backup_body").assertExists()
    }
}
