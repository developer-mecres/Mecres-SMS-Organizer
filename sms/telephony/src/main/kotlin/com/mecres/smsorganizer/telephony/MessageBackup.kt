package com.mecres.smsorganizer.telephony

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony.Sms
import com.mecres.smsorganizer.backup.Argon2idKdf
import com.mecres.smsorganizer.backup.BackupArchive
import com.mecres.smsorganizer.backup.RestoreKey
import com.mecres.smsorganizer.data.AppDatabase
import com.mecres.smsorganizer.data.BudgetEntity
import com.mecres.smsorganizer.data.MerchantEntity
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.data.DbState
import com.mecres.smsorganizer.data.ReminderEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import com.mecres.smsorganizer.backup.BackupException
import java.io.BufferedInputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import com.mecres.core.common.SelfHealingLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Text and picture messages, stars, reminders and budgets in one passphrase-encrypted file. Inside it is a zip: first
 * the JSON description, then one entry per attachment. Older files hold the JSON alone and still restore.
 */
@Singleton
class MessageBackup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
) {
    /** Tests use a small one; the settings used are stored in the file. */
    var kdf = Argon2idKdf()

    /** One export or restore at a time: two restores together would add every message twice. */
    private val running = SelfHealingLock("backup", limitMillis = 600_000)

    /** Returns how many messages were written. Throws rather than writing a file with parts missing. */
    suspend fun export(output: OutputStream, passphrase: CharArray): Int = running.withLock { withContext(Dispatchers.IO) {
        check(DefaultSmsRole.isHeld(context)) { "only the SMS app can read every message" }
        val stars = Stars(context).all()
        val messages = JSONArray()
        context.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.DATE_SENT, Sms.TYPE), KEPT_TYPES, null, "${Sms.DATE} ASC")
            .let { it ?: throw IOException("messages could not be read") }.use { c ->
                while (c.moveToNext()) {
                    messages.put(
                        JSONObject().put("a", c.getString(1).orEmpty()).put("b", c.getString(2).orEmpty()).put("d", c.getLong(3))
                            .put("s", c.getLong(4)).put("t", c.getInt(5)).put("star", c.getLong(0) in stars),
                    )
                }
            }
        val db = (database.open() as? DbState.Ready)?.db ?: throw IOException("reminders could not be read")
        val reminders = JSONArray()
        db.reminderDao().all().first().forEach { r ->
            reminders.put(
                JSONObject().put("kind", r.kind).put("title", r.title).put("day", r.dueDay).put("amount", r.amountMinor)
                    .put("currency", r.currency).put("status", r.status).put("ref", r.sourceMessageRef).put("key", r.sourceKey),
            )
        }
        val budgets = JSONArray()
        db.financeDao().budgets().first().forEach { b ->
            budgets.put(JSONObject().put("scope", b.scope).put("category", b.categoryId).put("limit", b.monthlyLimitMinor).put("currency", b.currency))
        }
        val merchants = JSONArray()
        db.financeDao().merchants().first().forEach { m ->
            merchants.put(JSONObject().put("name", m.nameNorm).put("display", m.display).put("category", m.categoryId))
        }
        val senders = JSONObject()
        SenderCategories(context).all().forEach { (sender, category) -> senders.put(sender, category.name) }
        val pictures = MmsBackup(context)
        val mms = pictures.list(stars, MmsStore(context)::ownNumberOf)
        val json = JSONObject().put("messages", messages).put("mms", mms.messages).put("reminders", reminders).put("budgets", budgets).put("merchants", merchants).put("senders", senders).toString().toByteArray()
        BackupArchive.write(output, passphrase, kdf) { plain ->
            ZipOutputStream(plain).use { zip ->
                zip.setLevel(Deflater.BEST_SPEED)
                zip.putNextEntry(ZipEntry(DATA))
                zip.write(json)
                zip.closeEntry()
                pictures.write(zip, mms.attachments)
            }
        }
        messages.length() + mms.messages.length()
    } }

    /**
     * Adds what is in the file and not already on the phone; returns the number of messages added. The whole file is
     * decrypted and checked before anything is written, so [open] is called twice.
     */
    suspend fun restore(open: () -> InputStream, passphrase: CharArray): Int = running.withLock { withContext(Dispatchers.IO) {
        check(DefaultSmsRole.isHeld(context)) { "only the SMS app can write messages" }
        BufferedInputStream(BackupArchive.verified(open, passphrase)()).use { plain -> restoreFrom(plain) }
    } }

    private suspend fun restoreFrom(plain: BufferedInputStream): Int {
        plain.mark(1)
        val zipped = plain.read() == 'P'.code
        plain.reset()
        val zip = if (zipped) ZipInputStream(plain) else null
        if (zip != null && zip.nextEntry?.name != DATA) throw BackupException.Corrupt()
        val root = JSONObject((zip ?: plain).readBytes().toString(Charsets.UTF_8))

        val present = HashMap<RestoreKey, Long>()
        context.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.ADDRESS, Sms.BODY, Sms.DATE), null, null, null)
            .let { it ?: throw IOException("messages could not be read") }.use { c ->
                while (c.moveToNext()) present[RestoreKey.of(c.getString(1).orEmpty(), c.getLong(3), c.getString(2).orEmpty())] = c.getLong(0)
            }
        val stars = Stars(context)
        val starred = stars.all().toMutableSet()
        var added = 0
        val messages = root.getJSONArray("messages")
        for (i in 0 until messages.length()) {
            val m = messages.getJSONObject(i)
            val type = m.getInt("t")
            // Never anything that would be sent.
            if (type != Sms.MESSAGE_TYPE_INBOX && type != Sms.MESSAGE_TYPE_SENT && type != Sms.MESSAGE_TYPE_FAILED) continue
            val key = RestoreKey.of(m.getString("a"), m.getLong("d"), m.getString("b"))
            val id = present[key] ?: run {
                val values = ContentValues().apply {
                    put(Sms.ADDRESS, m.getString("a")); put(Sms.BODY, m.getString("b")); put(Sms.DATE, m.getLong("d"))
                    put(Sms.DATE_SENT, m.getLong("s")); put(Sms.TYPE, type); put(Sms.READ, 1); put(Sms.SEEN, 1)
                }
                val uri = context.contentResolver.insert(Sms.CONTENT_URI, values) ?: throw IOException("a message could not be saved")
                added++
                uri.lastPathSegment!!.toLong().also { present[key] = it }
            }
            if (m.optBoolean("star") && starred.add(id)) stars.toggle(id)
        }
        added += MmsBackup(context).restore(root.optJSONArray("mms") ?: JSONArray(), zip) { id, star ->
            if (star && starred.add(-id)) stars.toggle(-id)
        }

        val db = (database.open() as? DbState.Ready)?.db ?: throw IOException("reminders could not be saved")
        val existing = db.reminderDao().all().first()
        val list = root.getJSONArray("reminders")
        for (i in 0 until list.length()) {
            val r = list.getJSONObject(i)
            val sourceKey = r.optString("key").takeIf { r.has("key") }
            val entity = ReminderEntity(
                kind = r.getString("kind"), title = r.getString("title"), dueDay = r.getLong("day"),
                amountMinor = if (r.has("amount")) r.getLong("amount") else null,
                currency = if (r.has("currency")) r.getString("currency") else null,
                // Message ids differ on the restored phone, so the old reference is not kept.
                status = r.getString("status"), sourceMessageRef = null, sourceKey = sourceKey,
            )
            val same = existing.firstOrNull { if (sourceKey != null) it.sourceKey == sourceKey else it.sourceKey == null && it.kind == entity.kind && it.title == entity.title && it.dueDay == entity.dueDay }
            when {
                same == null -> db.reminderDao().insert(entity)
                same.status == "OPEN" && entity.status != "OPEN" -> db.reminderDao().setStatus(same.id, entity.status)
            }
        }
        restoreBudgets(db, root)
        // Files made before sender choices existed have none.
        root.optJSONObject("senders")?.let { senders ->
            val chosen = SenderCategories(context)
            senders.keys().forEach { chosen.restore(it, senders.optString(it)) }
        }
        return added
    }

    /** Adds only what is missing: a limit or category chosen on this phone is newer than the file. */
    private suspend fun restoreBudgets(db: SmsDatabase, root: JSONObject) {
        // Files made before budgets existed have neither list.
        val budgets = root.optJSONArray("budgets") ?: JSONArray()
        val have = db.financeDao().budgets().first().mapTo(HashSet()) { it.currency to it.categoryId }
        for (i in 0 until budgets.length()) {
            val b = budgets.getJSONObject(i)
            val category = if (b.has("category")) b.getLong("category") else null
            val limit = b.getLong("limit")
            val scope = b.getString("scope")
            val valid = limit > 0 && (scope == "OVERALL" && category == null || scope == "CATEGORY" && category != null)
            if (valid && have.add(b.getString("currency") to category)) {
                db.financeDao().upsertBudget(BudgetEntity(scope = scope, categoryId = category, monthlyLimitMinor = limit, currency = b.getString("currency"), alert80SentMonth = null, alert100SentMonth = null))
            }
        }
        val merchants = root.optJSONArray("merchants") ?: JSONArray()
        val known = db.financeDao().merchants().first().mapTo(HashSet()) { it.nameNorm }
        for (i in 0 until merchants.length()) {
            val m = merchants.getJSONObject(i)
            if (m.has("category") && known.add(m.getString("name"))) {
                db.financeDao().putMerchant(MerchantEntity(nameNorm = m.getString("name"), display = m.getString("display"), categoryId = m.getLong("category")))
            }
        }
    }

    private companion object {
        const val DATA = "data.json"
        val KEPT_TYPES = "${Sms.TYPE} IN (${Sms.MESSAGE_TYPE_INBOX}, ${Sms.MESSAGE_TYPE_SENT}, ${Sms.MESSAGE_TYPE_FAILED})"
    }
}
