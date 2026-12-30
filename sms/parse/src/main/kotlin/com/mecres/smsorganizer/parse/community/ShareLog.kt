package com.mecres.smsorganizer.parse.community

import com.mecres.core.common.AtomicFiles
import com.mecres.core.common.reporting
import java.io.File
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull

enum class ShareKind { MESSAGE, SPEND }
enum class ShareStatus { WAITING, SENT, REJECTED }

/** One thing shared, or waiting to be: [payload] is the exact JSON that goes (or went) out. */
data class ShareEntry(
    val id: String, val kind: ShareKind, val key: String, val payload: String,
    val createdAt: Long, val dueAt: Long, val sentAt: Long?, val attempts: Int, val status: ShareStatus,
)

/**
 * Everything this phone shares with the community, before and after it goes: the outbox that the upload works through
 * and the record shown in "What I've shared". One file, rewritten whole and atomically (temporary file then rename),
 * so a kill mid-write keeps the old version. Thread safe; the lock is never held during network work.
 *
 * Bounded: at most [DAILY_CAP] new entries a day (a flood of corrections from one phone stops here, before the
 * server's limits) and [MAX_ENTRIES] kept in all, oldest finished ones dropped first.
 */
class ShareLog(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = ReentrantLock()
    private var cache: MutableList<ShareEntry>? = null
    /** The waiting entry each new one replaced, so its Undo can bring it back. Memory only and bounded: an Undo lasts seconds. */
    private val replaced = LinkedHashMap<String, ShareEntry>()

    /** Adds [payload], replacing a waiting entry with the same [key]. Null when today's cap is reached. */
    fun enqueue(kind: ShareKind, key: String, payload: String, holdMillis: Long): String? = lock.withLock {
        val list = load()
        val now = clock()
        val waiting = list.indexOfFirst { it.key == key && it.status == ShareStatus.WAITING }
        if (waiting < 0 && list.count { it.createdAt > now - DAY } >= DAILY_CAP) return null
        val entry = ShareEntry(UUID.randomUUID().toString(), kind, key, payload, now, now + holdMillis, null, 0, ShareStatus.WAITING)
        if (waiting >= 0) {
            replaced[entry.id] = list[waiting]
            while (replaced.size > MAX_REPLACED) replaced.remove(replaced.keys.first())
            list[waiting] = entry
        } else {
            list += entry
        }
        trim(list)
        save(list)
        entry.id
    }

    /**
     * Takes back an entry that has not gone yet (the undo of a change). When it had replaced a waiting entry for the same
     * thing, that one comes back as it was, so undoing the second of two quick changes leaves the first one queued.
     */
    fun cancel(id: String): Boolean = lock.withLock {
        val list = load()
        val at = list.indexOfFirst { it.id == id && it.status == ShareStatus.WAITING }
        val earlier = replaced.remove(id)
        if (at < 0) return false
        if (earlier != null && list.none { it.key == earlier.key && it.status == ShareStatus.WAITING && it.id != id }) list[at] = earlier else list.removeAt(at)
        save(list)
        true
    }

    /** Entries ready to go, oldest first. */
    fun due(max: Int): List<ShareEntry> = lock.withLock {
        val now = clock()
        load().filter { it.status == ShareStatus.WAITING && it.dueAt <= now }.sortedBy { it.createdAt }.take(max)
    }

    fun markSent(ids: Collection<String>) = update(ids) { it.copy(status = ShareStatus.SENT, sentAt = clock()) }

    /** The network failed: try again later, waiting longer each time (at most [MAX_RETRY_MILLIS]). */
    fun markFailed(ids: Collection<String>) = update(ids) {
        val wait = (RETRY_MILLIS shl it.attempts.coerceAtMost(5)).coerceAtMost(MAX_RETRY_MILLIS)
        it.copy(attempts = it.attempts + 1, dueAt = clock() + wait)
    }

    /** The server refused it as invalid: never sent again, still shown. */
    fun markRejected(ids: Collection<String>) = update(ids) { it.copy(status = ShareStatus.REJECTED) }

    /** Newest first, as shown in "What I've shared". */
    fun entries(): List<ShareEntry> = lock.withLock { load().sortedByDescending { it.createdAt } }

    /** Sharing was switched off: what has not gone never will. */
    fun dropPending() = lock.withLock {
        val list = load()
        if (list.removeAll { it.status == ShareStatus.WAITING }) save(list)
    }

    /** "Delete my shared data": the record goes too. */
    fun clear() = lock.withLock {
        cache = mutableListOf()
        file.delete()
        File(file.path + ".tmp").delete()
    }

    /** The whole record as a JSON array, for "Export what I shared". */
    fun export(): String = JsonArray(entries().map(::toJson)).toString()

    private fun update(ids: Collection<String>, change: (ShareEntry) -> ShareEntry) = lock.withLock {
        val wanted = ids.toSet()
        val list = load()
        var changed = false
        list.replaceAll { if (it.id in wanted && it.status == ShareStatus.WAITING) { changed = true; change(it) } else it }
        if (changed) save(list)
    }

    private fun trim(list: MutableList<ShareEntry>) {
        if (list.size <= MAX_ENTRIES) return
        // Finished entries go first, oldest first; waiting ones only if there is nothing else.
        val order = list.sortedWith(compareBy<ShareEntry> { it.status == ShareStatus.WAITING }.thenBy { it.createdAt })
        val drop = order.take(list.size - MAX_ENTRIES).map { it.id }.toSet()
        list.removeAll { it.id in drop }
    }

    private fun load(): MutableList<ShareEntry> {
        cache?.let { return it }
        val read = if (!file.exists()) mutableListOf() else file.readLines().mapNotNullTo(mutableListOf()) { line ->
            reporting("ShareLog.load") { fromJson(Json.parseToJsonElement(line).jsonObject) }.getOrNull()
        }
        cache = read
        return read
    }

    private fun save(list: List<ShareEntry>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(list.joinToString("") { toJson(it).toString() + "\n" })
        AtomicFiles.replace(tmp, file)
    }

    private fun toJson(e: ShareEntry) = JsonObject(
        buildMap {
            put("id", JsonPrimitive(e.id)); put("kind", JsonPrimitive(e.kind.name)); put("key", JsonPrimitive(e.key))
            put("payload", Json.parseToJsonElement(e.payload)); put("created", JsonPrimitive(e.createdAt)); put("due", JsonPrimitive(e.dueAt))
            e.sentAt?.let { put("sent", JsonPrimitive(it)) }; put("attempts", JsonPrimitive(e.attempts)); put("status", JsonPrimitive(e.status.name))
        },
    )

    private fun fromJson(o: JsonObject) = ShareEntry(
        o["id"]!!.jsonPrimitive.content, ShareKind.valueOf(o["kind"]!!.jsonPrimitive.content), o["key"]!!.jsonPrimitive.content,
        o["payload"]!!.jsonObject.toString(), o["created"]!!.jsonPrimitive.long, o["due"]!!.jsonPrimitive.long,
        o["sent"]?.jsonPrimitive?.longOrNull, o["attempts"]!!.jsonPrimitive.int, ShareStatus.valueOf(o["status"]!!.jsonPrimitive.content),
    )

    companion object {
        const val DAILY_CAP = 50
        private const val MAX_REPLACED = 64
        const val MAX_ENTRIES = 300
        const val RETRY_MILLIS = 15 * 60_000L
        const val MAX_RETRY_MILLIS = 6 * 3_600_000L
        private const val DAY = 24 * 3_600_000L
    }
}
