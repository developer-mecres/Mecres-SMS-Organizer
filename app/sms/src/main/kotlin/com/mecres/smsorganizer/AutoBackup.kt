package com.mecres.smsorganizer

import com.mecres.core.common.AtomicFiles
import android.app.backup.BackupManager
import android.content.Context
import com.mecres.core.common.ErrorReport
import com.mecres.core.common.SelfHealingLock
import com.mecres.smsorganizer.telephony.MarksLeft
import com.mecres.smsorganizer.telephony.UserData
import com.mecres.smsorganizer.telephony.UserDataCodec
import com.mecres.smsorganizer.telephony.UserDataException
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/**
 * The life of the record that Android's own (Google) backup carries (docs/auto-backup.md).
 *
 * - Backup: [runBackup] writes the record, lets Android back up (rules: `res/xml/data_extraction_rules.xml`,
 *   `res/xml/backup_rules.xml`), then deletes it. No lasting plain copy of the user's data sits beside the encrypted
 *   database.
 * - Restore: Android puts the record back before the app first runs. [applyRestoredSettings] applies its settings before
 *   anything reads them; [finishRestore] adds the rest to the database, then the texts are read again; the record is
 *   then deleted. Stars and reactions for texts not back yet wait ([retryPendingMarks]) for up to [PENDING_DAYS] days.
 *
 * A record left behind by a backup that was cut short is this phone's own data: restoring it is a harmless merge.
 */
object AutoBackup {
    private const val DIR = "auto_backup"
    private const val FILE = "user_data.json"
    /** Its own preferences file: not in the backup rules, so the choice is never restored onto another phone. */
    private const val CHOICE = "auto_backup_choice"
    private const val PENDING = "auto_backup_pending.json"
    const val PENDING_DAYS = 30
    private const val DAY_MS = 24L * 3_600_000

    private val restoreLock = SelfHealingLock("auto-backup-restore", limitMillis = 120_000)
    private val pendingLock = SelfHealingLock("auto-backup-marks", limitMillis = 120_000)

    fun recordFile(context: Context) = File(File(context.filesDir, DIR), FILE)
    private fun pendingFile(context: Context) = File(context.noBackupFilesDir, PENDING)

    /** On unless the user switched it off in Settings > Backup. */
    fun isOn(context: Context) = context.getSharedPreferences(CHOICE, Context.MODE_PRIVATE).getBoolean("on", true)

    fun setOn(context: Context, on: Boolean) {
        context.getSharedPreferences(CHOICE, Context.MODE_PRIVATE).edit().putBoolean("on", on).commit()
        BackupManager(context).dataChanged() // so the next backup reflects the choice
    }

    /**
     * Called by the backup agent. Returns false when switched off (nothing is backed up). A record that cannot be built
     * or is too large fails this backup with [IOException], so Android keeps the previous one rather than an empty one.
     */
    fun runBackup(context: Context, build: () -> ByteArray, backup: () -> Unit): Boolean {
        if (!isOn(context)) return false
        val bytes = try { build() } catch (e: Exception) {
            ErrorReport.report("AutoBackup.1", e)
            throw IOException("backup record could not be made", e)
        }
        if (bytes.size > UserDataCodec.MAX_BYTES) throw IOException("backup record too large: ${bytes.size}").also { ErrorReport.report("AutoBackup.2", it) }
        val record = recordFile(context)
        // Written next to the folder, never inside it, so a half-written file is never backed up.
        val tmp = File(context.filesDir, "$DIR.tmp")
        try {
            record.parentFile!!.mkdirs()
            tmp.writeBytes(bytes)
            AtomicFiles.replace(tmp, record)
            backup()
        } finally {
            tmp.delete()
            record.delete()
        }
        return true
    }

    private fun readRecord(context: Context): UserData? {
        val f = recordFile(context)
        if (!f.exists()) return null
        return try {
            UserDataCodec.decode(f.readBytes())
        } catch (e: UserDataException) {
            // Damaged, or from a newer version of the app: drop it rather than try on every start.
            ErrorReport.report("AutoBackup.3", e)
            f.delete()
            null
        } catch (e: IOException) {
            ErrorReport.report("AutoBackup.4", e)
            null
        }
    }

    /** First step of a restore. Runs before the settings are read; leaves the record for [finishRestore]. */
    fun applyRestoredSettings(context: Context, apply: (UserData) -> Unit) {
        val d = readRecord(context) ?: return
        try { apply(d) } catch (e: Exception) { ErrorReport.report("AutoBackup.5", e) }
    }

    /**
     * Second step: the database part and the marks, then [rescan] reads the texts again. True when a restore was done.
     * A database that is not ready keeps the record for the next start. Several calls at once restore once.
     */
    suspend fun finishRestore(context: Context, importData: suspend (UserData) -> MarksLeft, rescan: () -> Unit): Boolean = restoreLock.withLock {
        val d = readRecord(context) ?: return@withLock false
        val left = try {
            importData(d)
        } catch (e: UserDataException.NotReady) {
            ErrorReport.report("AutoBackup.6", e)
            return@withLock false
        }
        savePending(context, left, System.currentTimeMillis())
        recordFile(context).delete()
        rescan()
        true
    }

    /** Matches waiting stars and reactions again; drops them after [PENDING_DAYS] days. */
    suspend fun retryPendingMarks(context: Context, now: Long = System.currentTimeMillis(), match: suspend (Set<String>, Map<String, String>) -> MarksLeft) = pendingLock.withLock {
        val f = pendingFile(context)
        if (!f.exists()) return@withLock
        val (since, waiting) = try {
            val o = JSONObject(f.readText())
            val stars = o.getJSONArray("stars").let { a -> (0 until a.length()).mapTo(LinkedHashSet()) { a.getString(it) } }
            val reactions = o.getJSONObject("reactions").let { r -> r.keys().asSequence().associateWith { r.getString(it) } }
            o.getLong("at") to MarksLeft(stars, reactions)
        } catch (e: Exception) {
            ErrorReport.report("AutoBackup.7", e); f.delete(); return@withLock
        }
        if (now - since > PENDING_DAYS * DAY_MS) { f.delete(); return@withLock }
        savePending(context, match(waiting.pendingStars, waiting.pendingReactions), since)
    }

    private fun savePending(context: Context, left: MarksLeft, since: Long) {
        val f = pendingFile(context)
        if (left.isEmpty) { f.delete(); return }
        val json = JSONObject().put("at", since).put("stars", JSONArray(left.pendingStars.toList()))
            .put("reactions", JSONObject(left.pendingReactions as Map<*, *>))
        val tmp = File(f.parentFile, "$PENDING.tmp")
        tmp.writeText(json.toString())
        // Replaces the earlier list in one step (a plain rename fails on Windows when the file exists).
        try { AtomicFiles.replace(tmp, f) } catch (e: IOException) { ErrorReport.report("AutoBackup.8", e) }
    }
}
