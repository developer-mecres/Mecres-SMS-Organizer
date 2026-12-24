package com.mecres.smsorganizer.telephony

import android.content.ContentUris
import android.content.Context
import com.mecres.smsorganizer.mms.GroupMembers
import com.mecres.smsorganizer.mms.MmsPart
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * The picture and group messages of a backup. Their description goes in the backup's JSON; each attachment is its own
 * zip entry, written and read one at a time, so memory holds one message however many photos there are.
 *
 * Kept: received, sent and failed messages. Never a draft or anything still waiting to be sent, and not a message
 * that was announced but never downloaded.
 */
internal class MmsBackup(private val context: Context) {
    private val resolver get() = context.contentResolver
    private val store = MmsStore(context)

    /** Where one attachment comes from: a part row, to be written under [entry]. */
    class Attached(val entry: String, val partId: Long)

    class Listing(val messages: JSONArray, val attachments: List<Attached>)

    fun list(starred: Set<Long>, ownNumber: (Int?) -> String?): Listing {
        val messages = JSONArray()
        val attachments = ArrayList<Attached>()
        for (row in kept()) {
            val addresses = store.addresses(row.id).filter { it.first != SELF }
            val from = addresses.firstOrNull { it.second == Mms.FROM }?.first
            val to = addresses.filter { it.second == Mms.TO }.map { it.first }
            val cc = addresses.filter { it.second == CC }.map { it.first }
            val members = if (row.box == Mms.INBOX) GroupMembers.of(from ?: MmsStore.UNKNOWN, to, cc, ownNumber(row.subId), MmsStore::sameNumber) else to.toSet()
            val parts = JSONArray()
            for (part in parts(row.id)) {
                val json = JSONObject().put("ct", part.mime).put("name", part.name)
                if (part.mime == TEXT) json.put("text", part.text) else {
                    val entry = "parts/${attachments.size}"
                    attachments += Attached(entry, part.id)
                    json.put("entry", entry)
                }
                parts.put(json)
            }
            messages.put(
                JSONObject().put("box", row.box).put("d", row.dateSeconds).put("star", -row.id in starred)
                    .put("members", JSONArray(members)).put("parts", parts)
                    .put("addresses", JSONArray(addresses.map { JSONObject().put("a", it.first).put("t", it.second) })),
            )
        }
        return Listing(messages, attachments)
    }

    /** Throws if any attachment cannot be read: a backup with pictures missing must not look complete. */
    fun write(zip: ZipOutputStream, attachments: List<Attached>) {
        for (a in attachments) {
            zip.putNextEntry(ZipEntry(a.entry))
            val input = resolver.openInputStream(ContentUris.withAppendedId(Mms.PARTS, a.partId)) ?: throw IOException("a picture could not be read")
            input.use { copy(it, zip) }
            zip.closeEntry()
        }
    }

    /**
     * Adds the messages not already on the phone; returns how many. [zip] is positioned after the JSON entry, with the
     * attachments following in the order the messages name them. [onStored] gets each message's id and star.
     */
    fun restore(messages: JSONArray, zip: ZipInputStream?, onStored: (id: Long, starred: Boolean) -> Unit): Int {
        val present = kept().groupByTo(HashMap()) { it.box to it.dateSeconds }
        val keys = HashMap<Long, String>()
        var added = 0
        for (i in 0 until messages.length()) {
            val m = messages.getJSONObject(i)
            val list = m.getJSONArray("parts")
            val parts = (0 until list.length()).map { n ->
                val p = list.getJSONObject(n)
                val data = if (p.has("entry")) next(zip, p.getString("entry")) else p.optString("text").toByteArray()
                MmsPart(p.getString("ct"), data, name = p.optString("name").ifEmpty { null }, charset = UTF_8.takeIf { p.getString("ct") == TEXT })
            }
            val box = m.getInt("box")
            // Never anything that would be sent.
            if (box != Mms.INBOX && box != Mms.SENT && box != Mms.FAILED) continue
            val date = m.getLong("d")
            val members = m.getJSONArray("members").let { a -> (0 until a.length()).mapTo(LinkedHashSet()) { a.getString(it) } }
            val addresses = m.getJSONArray("addresses").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("a") to a.getJSONObject(it).getInt("t") } }
            val wanted = key(parts.map { it.contentType to it.data })
            val same = present[box to date].orEmpty().firstOrNull { row -> keys.getOrPut(row.id) { key(stored(row.id)) } == wanted }
            val id = same?.id ?: run {
                val type = if (box == Mms.INBOX) Mms.RETRIEVE_CONF else Mms.SEND_REQ
                val new = store.restore(box, type, members, date, parts, addresses) ?: throw IOException("a picture message could not be saved")
                added++
                keys[new] = wanted
                present.getOrPut(box to date) { mutableListOf() }.add(MmsStore.Row(new, 0, box, type, 0, null, "", "", date, 0))
                new
            }
            onStored(id, m.optBoolean("star"))
        }
        return added
    }

    private fun kept(): List<MmsStore.Row> = store.rows(
        "msg_box IN (${Mms.INBOX}, ${Mms.SENT}, ${Mms.FAILED}) AND m_type IN (${Mms.SEND_REQ}, ${Mms.RETRIEVE_CONF})", emptyArray(),
    ).sortedBy { it.dateSeconds }

    private class Part(val id: Long, val mime: String, val name: String, val text: String)

    /** Without the SMIL layout part, which the phone makes up itself and we do not show. */
    private fun parts(id: Long): List<Part> = resolver.query(Mms.PARTS, arrayOf("_id", "ct", "name", "text"), "mid = ?", arrayOf("$id"), "seq")
        .let { it ?: throw IOException("picture messages could not be read") }.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val mime = c.getString(1).orEmpty()
                    if (mime != SMIL) add(Part(c.getLong(0), mime, c.getString(2).orEmpty(), c.getString(3).orEmpty()))
                }
            }
        }

    private fun stored(id: Long): List<Pair<String, ByteArray>> = parts(id).map { p ->
        p.mime to if (p.mime == TEXT) p.text.toByteArray()
        else resolver.openInputStream(ContentUris.withAppendedId(Mms.PARTS, p.id))?.use { ByteArrayOutputStream().also { out -> copy(it, out) }.toByteArray() } ?: ByteArray(0)
    }

    /** Two messages with the same box, second and content are the same message. */
    private fun key(parts: List<Pair<String, ByteArray>>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        for ((mime, data) in parts) {
            digest.update("$mime:${data.size}:".toByteArray())
            digest.update(data)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun next(zip: ZipInputStream?, name: String): ByteArray {
        val entry = zip?.nextEntry
        if (zip == null || entry?.name != name) throw IOException("the backup is missing a picture")
        return ByteArrayOutputStream().also { copy(zip, it) }.toByteArray()
    }

    /** Refuses an attachment far larger than any picture message, rather than running out of memory. */
    private fun copy(from: InputStream, to: java.io.OutputStream) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = from.read(buffer)
            if (n < 0) return
            total += n
            if (total > MAX_PART_BYTES) throw IOException("an attachment is too large")
            to.write(buffer, 0, n)
        }
    }

    private companion object {
        const val MAX_PART_BYTES = 20L * 1024 * 1024
        const val TEXT = "text/plain"
        const val SMIL = "application/smil"
        /** What the phone stores instead of our own number on a sent message. */
        const val SELF = "insert-address-token"
        const val CC = 130
        const val UTF_8 = 106
    }
}
