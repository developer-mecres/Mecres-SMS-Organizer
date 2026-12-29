package com.mecres.smsorganizer.telephony

import com.mecres.core.common.reporting
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.parse.SenderNormalizer
import android.content.ContentValues
import android.content.Context
import android.provider.BlockedNumberContract.BlockedNumbers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Bumped when a star or a block changes, so open lists reload (the message providers do not change then). */
internal val marksChanged = MutableStateFlow(0)

/** Starred messages, by the ids used in the app (negative for MMS). Ids only, no message content. */
class Stars(context: Context) {
    private val prefs = context.getSharedPreferences("stars", Context.MODE_PRIVATE)

    fun all(): Set<Long> = prefs.getStringSet("ids", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

    fun toggle(id: Long) {
        // Read and write as one step, for every instance: two quick taps must not lose a star.
        synchronized(Stars::class.java) {
            val ids = all()
            prefs.edit().putStringSet("ids", (if (id in ids) ids - id else ids + id).map(Long::toString).toSet()).apply()
        }
        marksChanged.update { it + 1 }
    }
}

/** The emoji put on messages, by the ids used in the app. Kept on this phone; the message itself is not changed. */
class Reactions(context: Context) {
    private val prefs = context.getSharedPreferences("reactions", Context.MODE_PRIVATE)

    fun all(): Map<Long, String> = prefs.all.mapNotNull { (id, emoji) -> id.toLongOrNull()?.let { it to (emoji as? String ?: return@mapNotNull null) } }.toMap()

    /** A null [emoji] removes it. */
    fun set(id: Long, emoji: String?) {
        prefs.edit().apply { if (emoji == null) remove("$id") else putString("$id", emoji) }.apply()
        marksChanged.update { it + 1 }
    }
}

/** Blocked numbers prepared for many look-ups; matches the same numbers as [MmsStore.sameNumber]. */
internal class BlockedNumbersIndex(numbers: List<String>) {
    private val exact = numbers.toHashSet()
    private val endings = numbers.mapNotNullTo(HashSet<String>()) { ending(it) }

    operator fun contains(address: String): Boolean = exact.isNotEmpty() && (address in exact || ending(address)?.let(endings::contains) == true)

    private fun ending(number: String): String? = number.filter(Char::isDigit).takeIf { it.length >= 7 }?.takeLast(10)
}

/**
 * The category the user chose for a sender, which wins over the automatic sorting. Kept on this phone; the encrypted
 * backup carries it to another one. A bank that writes from several headers of one name counts as one sender.
 */
class SenderCategories(context: Context) {
    private val prefs = context.getSharedPreferences("sender_categories", Context.MODE_PRIVATE)
    private val home by lazy { homeCountry(context) }

    private fun key(address: String) = SenderNormalizer.normalize(address, home).addressNorm

    fun of(address: String): Category? = prefs.getString(key(address), null)?.let(::named)

    /** Everything chosen, by sender key; what a backup holds. */
    fun all(): Map<String, Category> = prefs.all.mapNotNull { (key, name) -> (name as? String)?.let(::named)?.let { key to it } }.toMap()

    /** A null [category] removes the choice. */
    fun set(address: String, category: Category?) {
        prefs.edit().apply { if (category == null) remove(key(address)) else putString(key(address), category.name) }.apply()
        marksChanged.update { it + 1 }
    }

    /** A choice from a backup; one already made on this phone is newer and stays. */
    fun restore(senderKey: String, name: String) {
        val category = named(name) ?: return
        if (senderKey.isBlank() || prefs.contains(senderKey)) return
        prefs.edit().putString(senderKey, category.name).apply()
        marksChanged.update { it + 1 }
    }

    private fun named(name: String) = Category.entries.firstOrNull { it.name == name }
}

/** The system's blocked-number list, which the default SMS app may edit. Calls and texts share it. */
class Blocking(private val context: Context) {
    fun list(): List<String> = reporting("LocalMarks.1") {
        context.contentResolver.query(BlockedNumbers.CONTENT_URI, arrayOf(BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null)
            ?.use { c -> buildList { while (c.moveToNext()) add(c.getString(0).orEmpty()) } }.orEmpty()
    }.getOrDefault(emptyList())

    fun block(address: String): Boolean = reporting("LocalMarks.2") {
        val values = ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, address) }
        context.contentResolver.insert(BlockedNumbers.CONTENT_URI, values) != null
    }.getOrDefault(false).also { marksChanged.update { it + 1 } }

    fun unblock(address: String): Boolean = reporting("LocalMarks.3") {
        context.contentResolver.delete(BlockedNumbers.CONTENT_URI, "${BlockedNumbers.COLUMN_ORIGINAL_NUMBER} = ?", arrayOf(address)) > 0
    }.getOrDefault(false).also { marksChanged.update { it + 1 } }
}

/** [com.mecres.smsorganizer.parse.community.KeyValue] on SharedPreferences (thread safe; writes are applied in the background). */
class PrefsKeyValue(context: Context, name: String) : com.mecres.smsorganizer.parse.community.KeyValue {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String?) { prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply() }
    override fun keys(prefix: String): Set<String> = prefs.all.keys.filterTo(HashSet()) { it.startsWith(prefix) }
}

/**
 * The categories the user chose for single messages (and so for their formats). One store per process, so the cache
 * of senders with rules is shared. Changes bump [marksChanged], so open lists move the message at once.
 */
object MessageCategories {
    @Volatile private var store: com.mecres.smsorganizer.parse.community.CategoryCorrections? = null

    fun store(context: Context): com.mecres.smsorganizer.parse.community.CategoryCorrections =
        store ?: synchronized(this) {
            store ?: com.mecres.smsorganizer.parse.community.CategoryCorrections(PrefsKeyValue(context.applicationContext, "message_categories")).also { store = it }
        }

    fun changed() = marksChanged.update { it + 1 }
}
