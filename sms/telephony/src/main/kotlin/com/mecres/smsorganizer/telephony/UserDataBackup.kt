package com.mecres.smsorganizer.telephony

import android.content.Context
import android.content.SharedPreferences
import android.provider.Telephony.Sms
import com.mecres.core.common.ErrorReport
import com.mecres.core.common.SelfHealingLock
import com.mecres.smsorganizer.data.AppDatabase
import com.mecres.smsorganizer.data.BudgetEntity
import com.mecres.smsorganizer.data.DbState
import com.mecres.smsorganizer.data.MerchantEntity
import com.mecres.smsorganizer.data.ReminderEntity
import com.mecres.smsorganizer.data.SmsDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/*
 * Android's own (Google) backup of what the user typed or chose (Arif, 29 Dec 2026; docs/auto-backup.md).
 *
 * The app database is SQLCipher with a key wrapped by this phone's Keystore, so it can never be read on another phone.
 * Instead a small record of the user's own choices is made while Android backs up, and read back after a restore.
 * Messages, transactions and balances read from texts are never in it: the app reads them again from the texts.
 */

sealed class UserDataException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** Not a record, cut short, or a field of the wrong type. */
    class Damaged(cause: Throwable? = null) : UserDataException("backup record is damaged", cause)
    /** Made by a newer version of the app; this one does not guess at fields it does not know. */
    class TooNew(val version: Int) : UserDataException("backup record version $version is newer than ${UserDataCodec.VERSION}")
    /** The database cannot be read just now (a passing error): try again later rather than lose its part. */
    class NotReady(cause: Throwable?) : UserDataException("database not ready", cause)
}

data class UserMerchant(val nameNorm: String, val display: String, val categoryId: Long?)
data class UserBudget(val scope: String, val categoryId: Long?, val monthlyLimitMinor: Long, val currency: String)
data class UserReminder(
    val kind: String, val title: String, val dueDay: Long, val amountMinor: Long?, val currency: String?, val status: String, val sourceKey: String?,
)

/** The record. [prefs] is preference file name to key to value (String or Boolean only). Marks are by [MessageKey]. */
data class UserData(
    val version: Int = UserDataCodec.VERSION,
    val prefs: Map<String, Map<String, Any>> = emptyMap(),
    val senders: Map<String, String> = emptyMap(),
    val merchants: List<UserMerchant> = emptyList(),
    val budgets: List<UserBudget> = emptyList(),
    val reminders: List<UserReminder> = emptyList(),
    val stars: Set<String> = emptySet(),
    val reactions: Map<String, String> = emptyMap(),
)

/** Stars and reactions whose texts are not on the phone yet (the phone's own message restore may still be running). */
data class MarksLeft(val pendingStars: Set<String> = emptySet(), val pendingReactions: Map<String, String> = emptyMap()) {
    val isEmpty get() = pendingStars.isEmpty() && pendingReactions.isEmpty()
}

/**
 * A one-way key for a text: the same on the old and the new phone (message ids are not), and neither the number nor
 * the words can be read back from it. 128 bits of SHA-256 over the sender, the time and the words.
 */
object MessageKey {
    fun of(address: String, dateMillis: Long, body: String): String {
        val d = MessageDigest.getInstance("SHA-256")
        // Lengths first, so fields cannot run into each other ("ab"+"c" is not "a"+"bc").
        for (part in listOf(address, dateMillis.toString(), body)) {
            val bytes = part.toByteArray(Charsets.UTF_8)
            d.update("${bytes.size}:".toByteArray()); d.update(bytes)
        }
        return d.digest().copyOf(16).joinToString("") { "%02x".format(it) }
    }
}

/** What of the preferences goes into the record. Everything else stays on the phone. */
object UserDataPrefs {
    const val SETTINGS = "settings"
    /** Settings that mean the same on any phone. */
    val SETTINGS_KEPT = setOf(
        "theme", "density", "filter", "voice_speed", "otp", "lock", "app_lock", "finance_lock", "ask_spend", "show_balance",
    )
    /** "sim" is a subscription id, different on another phone; "share_categories" is a consent, asked again there. */
    val SETTINGS_LEFT_OUT = setOf("sim", "share_categories")
    /** Whole files kept (string values only), besides [SETTINGS]. "txn_sort" = TxnSortStore.FILE. */
    val KEPT_FILES = setOf("txn_sort")
    private const val MAX_KEY = 64
    private const val MAX_VALUE = 64

    internal fun read(context: Context): Map<String, Map<String, Any>> = buildMap {
        put(SETTINGS, prefs(context, SETTINGS).all.filter { (k, v) -> k in SETTINGS_KEPT && ok(k, v) }.mapValues { it.value!! })
        for (f in KEPT_FILES) put(f, prefs(context, f).all.filter { (k, v) -> v is String && ok(k, v) }.mapValues { it.value!! })
    }.filterValues { it.isNotEmpty() }

    /** Only known files and keys, only sane values; a value already on this phone is newer and stays. */
    internal fun apply(context: Context, restored: Map<String, Map<String, Any>>) {
        for ((file, values) in restored) {
            val allowed: (String, Any) -> Boolean = when (file) {
                SETTINGS -> { k, v -> k in SETTINGS_KEPT && ok(k, v) }
                in KEPT_FILES -> { k, v -> v is String && ok(k, v) }
                else -> continue
            }
            val p = prefs(context, file)
            val e = p.edit()
            var changed = false
            for ((k, v) in values) {
                if (!allowed(k, v) || p.contains(k)) continue
                when (v) { is String -> e.putString(k, v); is Boolean -> e.putBoolean(k, v); else -> continue }
                changed = true
            }
            if (changed) e.commit()
        }
    }

    private fun ok(key: String, value: Any?) = key.length in 1..MAX_KEY && (value is Boolean || value is String && value.length <= MAX_VALUE)
    private fun prefs(context: Context, name: String): SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
}

/**
 * The parts of a restored record that live in preferences. Synchronous and needs no database, so the app can run it
 * before anything reads the settings (before Hilt builds the settings store).
 */
fun importUserSettings(context: Context, d: UserData) {
    UserDataPrefs.apply(context, d.prefs)
    val chosen = SenderCategories(context)
    for ((sender, category) in d.senders) if (sender.length <= 64) chosen.restore(sender, category)
}

/** JSON, versioned. Decoding is strict about types and tolerant of unknown fields (newer minor additions). */
object UserDataCodec {
    const val VERSION = 1
    /** Android keeps at most 25 MB per app; far below that, and a record this size is not ours. */
    const val MAX_BYTES = 8 * 1024 * 1024

    fun encode(d: UserData): ByteArray = JSONObject().apply {
        put("v", d.version)
        put("prefs", JSONObject().apply { d.prefs.forEach { (f, kv) -> put(f, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } }) } })
        put("senders", JSONObject().apply { d.senders.forEach { (k, v) -> put(k, v) } })
        put("merchants", JSONArray().apply { d.merchants.forEach { put(JSONObject().put("n", it.nameNorm).put("d", it.display).putOpt("c", it.categoryId)) } })
        put("budgets", JSONArray().apply { d.budgets.forEach { put(JSONObject().put("s", it.scope).putOpt("c", it.categoryId).put("l", it.monthlyLimitMinor).put("cur", it.currency)) } })
        put("reminders", JSONArray().apply {
            d.reminders.forEach {
                put(JSONObject().put("k", it.kind).put("t", it.title).put("d", it.dueDay).putOpt("a", it.amountMinor).putOpt("cur", it.currency).put("st", it.status).putOpt("key", it.sourceKey))
            }
        })
        put("stars", JSONArray().apply { d.stars.forEach { put(it) } })
        put("reactions", JSONObject().apply { d.reactions.forEach { (k, v) -> put(k, v) } })
    }.toString().toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): UserData {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) throw UserDataException.Damaged()
        try {
            val o = JSONObject(String(bytes, Charsets.UTF_8))
            val v = o.getInt("v")
            if (v > VERSION) throw UserDataException.TooNew(v)
            if (v < 1) throw UserDataException.Damaged()
            return UserData(
                version = v,
                prefs = o.optObject("prefs").entries { f, kv -> f to (kv as JSONObject).entries { k, value -> if (value is String || value is Boolean) k to value else null }.toMap() }.toMap(),
                senders = o.optObject("senders").entries { k, value -> (value as? String)?.let { k to it } }.toMap(),
                merchants = o.optArray("merchants").objects { UserMerchant(it.getString("n"), it.getString("d"), it.optLongOrNull("c")) },
                budgets = o.optArray("budgets").objects { UserBudget(it.getString("s"), it.optLongOrNull("c"), it.getLong("l"), it.getString("cur")) },
                reminders = o.optArray("reminders").objects {
                    UserReminder(it.getString("k"), it.getString("t"), it.getLong("d"), it.optLongOrNull("a"), it.optStringOrNull("cur"), it.getString("st"), it.optStringOrNull("key"))
                },
                stars = o.optArray("stars").let { a -> (0 until a.length()).mapTo(LinkedHashSet()) { a.getString(it) } },
                reactions = o.optObject("reactions").entries { k, value -> (value as? String)?.let { k to it } }.toMap(),
            )
        } catch (e: JSONException) {
            throw UserDataException.Damaged(e)
        } catch (e: ClassCastException) {
            throw UserDataException.Damaged(e)
        }
    }

    private fun JSONObject.optObject(name: String): JSONObject = if (has(name)) getJSONObject(name) else JSONObject()
    private fun JSONObject.optArray(name: String): JSONArray = if (has(name)) getJSONArray(name) else JSONArray()
    private fun JSONObject.optLongOrNull(name: String): Long? = if (has(name) && !isNull(name)) getLong(name) else null
    private fun JSONObject.optStringOrNull(name: String): String? = if (has(name) && !isNull(name)) getString(name) else null
    private fun <T> JSONArray.objects(f: (JSONObject) -> T): List<T> = (0 until length()).map { f(getJSONObject(it)) }
    private fun <T> JSONObject.entries(f: (String, Any) -> T?): List<T> = keys().asSequence().mapNotNull { k -> f(k, get(k)) }.toList()
}

/**
 * Builds the record from this phone and adds a restored record to it. Imports are serialised process-wide and are
 * merges: what is already on the phone wins, and importing the same record twice adds nothing.
 */
@Singleton
class UserDataBackup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
) {
    /** The database part needs the database; [UserDataException.NotReady] when it is only passing trouble. */
    private suspend fun dbOrNull(): SmsDatabase? = when (val s = database.open()) {
        is DbState.Ready -> s.db
        DbState.KeyLost -> null // gone for good: the rest of the record is still worth keeping
        else -> throw UserDataException.NotReady(null)
    }

    suspend fun build(): UserData = withContext(Dispatchers.IO) {
        val db = dbOrNull()
        val (stars, reactions) = marksNow()
        UserData(
            prefs = UserDataPrefs.read(context),
            senders = SenderCategories(context).all().mapValues { it.value.name },
            merchants = db?.financeDao()?.merchants()?.first().orEmpty().filter { it.categoryId != null }.map { UserMerchant(it.nameNorm, it.display, it.categoryId) },
            budgets = db?.financeDao()?.budgets()?.first().orEmpty().map { UserBudget(it.scope, it.categoryId, it.monthlyLimitMinor, it.currency) },
            reminders = db?.reminderDao()?.all()?.first().orEmpty().map { UserReminder(it.kind, it.title, it.dueDay, it.amountMinor, it.currency, it.status, it.sourceKey) },
            stars = stars,
            reactions = reactions,
        )
    }

    /** The parts that live in preferences. See [importUserSettings]. */
    fun importSettings(d: UserData) = importUserSettings(context, d)

    /** The database part and the marks. Returns the marks whose texts are not on the phone yet. */
    suspend fun importData(d: UserData): MarksLeft = lock.withLock {
        withContext(Dispatchers.IO) {
            val db = when (val s = database.open()) { is DbState.Ready -> s.db; else -> throw UserDataException.NotReady(null) }
            RestoreMerge.merchants(db, d.merchants.map { MerchantEntity(nameNorm = it.nameNorm, display = it.display, categoryId = it.categoryId) })
            RestoreMerge.budgets(db, d.budgets.map { BudgetEntity(scope = it.scope, categoryId = it.categoryId, monthlyLimitMinor = it.monthlyLimitMinor, currency = it.currency, alert80SentMonth = null, alert100SentMonth = null) })
            RestoreMerge.reminders(db, d.reminders.map {
                ReminderEntity(kind = it.kind, title = it.title, dueDay = it.dueDay, amountMinor = it.amountMinor, currency = it.currency, status = it.status, sourceMessageRef = null, sourceKey = it.sourceKey)
            })
            matchLocked(d.stars, d.reactions)
        }
    }

    /** Tries waiting marks again (after more texts came back). */
    suspend fun matchMarks(stars: Set<String>, reactions: Map<String, String>): MarksLeft = lock.withLock { withContext(Dispatchers.IO) { matchLocked(stars, reactions) } }

    private fun matchLocked(stars: Set<String>, reactions: Map<String, String>): MarksLeft {
        if (stars.isEmpty() && reactions.isEmpty()) return MarksLeft()
        if (!DefaultSmsRole.canRead(context)) return MarksLeft(stars, reactions)
        val byKey = HashMap<String, Long>()
        val wanted = stars + reactions.keys
        eachSms(null) { id, key -> if (key in wanted) byKey[key] = id }
        val starred = Stars(context)
        val have = starred.all()
        for (k in stars) byKey[k]?.let { id -> if (id !in have) starred.toggle(id) }
        val reacted = Reactions(context)
        val existing = reacted.all()
        for ((k, emoji) in reactions) byKey[k]?.let { id -> if (id !in existing && emoji.length <= 16) reacted.set(id, emoji) }
        return MarksLeft(stars.filterTo(HashSet()) { it !in byKey }, reactions.filterKeys { it !in byKey })
    }

    /** Stars and reactions of texts on this phone, as [MessageKey]s. Picture messages are left out (no stable key). */
    private fun marksNow(): Pair<Set<String>, Map<String, String>> {
        if (!DefaultSmsRole.canRead(context)) return emptySet<String>() to emptyMap()
        val stars = Stars(context).all().filter { it > 0 }.toSet()
        val reactions = Reactions(context).all().filterKeys { it > 0 }
        val ids = stars + reactions.keys
        if (ids.isEmpty()) return emptySet<String>() to emptyMap()
        val keyOf = HashMap<Long, String>()
        ids.chunked(500).forEach { chunk -> eachSms("${Sms._ID} IN (${chunk.joinToString(",")})") { id, key -> keyOf[id] = key } }
        return stars.mapNotNullTo(LinkedHashSet()) { keyOf[it] } to reactions.mapNotNull { (id, e) -> keyOf[id]?.let { it to e } }.toMap()
    }

    private fun eachSms(selection: String?, f: (Long, String) -> Unit) {
        try {
            context.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.ADDRESS, Sms.DATE, Sms.BODY), selection, null, null)?.use { c ->
                while (c.moveToNext()) f(c.getLong(0), MessageKey.of(c.getString(1).orEmpty(), c.getLong(2), c.getString(3).orEmpty()))
            }
        } catch (e: SecurityException) {
            ErrorReport.report("UserDataBackup.1", e) // read access taken away meanwhile: the marks wait
        }
    }

    private companion object {
        /** Process-wide: two imports at once would both see an item missing and add it twice. */
        val lock = SelfHealingLock("user-data", limitMillis = 120_000)
    }
}
