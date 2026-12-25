package com.mecres.smsorganizer.telephony

import com.mecres.core.common.ErrorReport
import com.mecres.core.common.reporting
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony
import android.telephony.TelephonyManager
import com.mecres.smsorganizer.mms.GroupMembers
import com.mecres.smsorganizer.mms.MmsPart
import com.mecres.smsorganizer.mms.NotificationInd
import com.mecres.smsorganizer.mms.RetrieveConf
import com.mecres.smsorganizer.mms.SafeNames
import com.mecres.smsorganizer.mms.SendReq
import java.util.UUID

/** Column values of the MMS provider and our own download states (kept in its status column). */
internal object Mms {
    val URI: Uri = Uri.parse("content://mms")
    val PARTS: Uri = Uri.parse("content://mms/part")
    const val INBOX = 1
    const val SENT = 2
    const val DRAFT = 3
    const val OUTBOX = 4
    const val FAILED = 5
    const val SEND_REQ = 128
    const val NOTIFICATION = 130
    const val RETRIEVE_CONF = 132
    const val FROM = 137
    const val TO = 151
    const val WAITING = 0
    const val AUTO_DOWNLOAD = 1000
    const val USER_DOWNLOAD = 1001
    const val DOWNLOAD_FAILED = 1002
    const val DOWNLOAD_EXPIRED = 1003

    fun message(id: Long): Uri = ContentUris.withAppendedId(URI, id)
}

/** All writes to the MMS provider. The platform stores nothing by itself for the default SMS app. */
internal class MmsStore(private val context: Context) {
    private val resolver get() = context.contentResolver

    data class Row(val id: Long, val threadId: Long, val box: Int, val type: Int, val status: Int, val subId: Int?, val url: String, val transactionId: String, val dateSeconds: Long, val expiry: Long)

    fun row(id: Long): Row? = rows("_id = ?", arrayOf("$id")).firstOrNull()

    fun rows(where: String, args: Array<String>): List<Row> = resolver.query(
        Mms.URI, arrayOf("_id", "thread_id", "msg_box", "m_type", "st", "sub_id", "ct_l", "tr_id", "date", "exp"), where, args, null,
    )?.use { c ->
        buildList {
            while (c.moveToNext()) add(
                Row(c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3), c.getInt(4), if (c.isNull(5)) null else c.getInt(5).takeIf { it >= 0 },
                    c.getString(6).orEmpty(), c.getString(7).orEmpty(), c.getLong(8), c.getLong(9)),
            )
        }
    }.orEmpty()

    fun threadId(members: Set<String>): Long = reporting("MmsStore.1") { Telephony.Threads.getOrCreateThreadId(context, members) }.getOrDefault(0L)

    fun update(id: Long, values: ContentValues, where: String? = null): Int =
        reporting("MmsStore.2") { resolver.update(Mms.message(id), values, where, null) }.getOrDefault(0)

    fun delete(id: Long) {
        reporting("MmsStore.3") { resolver.delete(Mms.message(id), null, null) }
    }

    fun insertNotification(n: NotificationInd, url: String, subId: Int?): Long? {
        val values = base(Mms.INBOX, Mms.NOTIFICATION, threadId(setOf(n.from ?: UNKNOWN)), System.currentTimeMillis() / 1000, subId, read = false).apply {
            put("ct_l", url)
            put("tr_id", n.transactionId)
            put("st", Mms.AUTO_DOWNLOAD)
            put("m_size", n.sizeBytes)
            n.expirySeconds?.let { put("exp", it) }
        }
        val id = resolver.insert(Mms.URI, values)?.let(ContentUris::parseId) ?: return null
        n.from?.let { address(id, it, Mms.FROM) }
        return id
    }

    /** Stores the downloaded message in the conversation of everyone on it, then drops the notification row. */
    fun insertRetrieved(c: RetrieveConf, notification: Row): Long? {
        val from = c.from ?: UNKNOWN
        val members = GroupMembers.of(from, c.to, c.cc, ownNumber(notification.subId), ::sameNumber)
        val values = base(Mms.INBOX, Mms.RETRIEVE_CONF, threadId(members), notification.dateSeconds, notification.subId, read = false).apply {
            put("ct_l", notification.url)
            put("tr_id", notification.transactionId)
            c.messageId?.let { put("m_id", it) }
            c.dateSeconds?.let { put("date_sent", it) }
        }
        val id = insert(values, c.parts, listOf(from to Mms.FROM) + c.to.map { it to Mms.TO } + c.cc.map { it to 130 }) ?: return null
        delete(notification.id)
        return id
    }

    fun insertOutgoing(to: List<String>, text: String, image: ByteArray?, subId: Int?, threadId: Long?, voice: ByteArray? = null, video: ByteArray? = null): Long? {
        val values = base(Mms.OUTBOX, Mms.SEND_REQ, threadId?.takeIf { it > 0 } ?: threadId(to.toSet()), System.currentTimeMillis() / 1000, subId, read = true).apply {
            put("tr_id", "T" + UUID.randomUUID().toString().replace("-", "").take(20))
        }
        val parts = buildList {
            if (text.isNotBlank()) add(MmsPart("text/plain", text.toByteArray(), name = "text_0.txt", charset = UTF_8))
            if (image != null) add(MmsPart("image/jpeg", image, name = "image_1.jpg"))
            if (voice != null) add(MmsPart("audio/mp4", voice, name = "voice_2.m4a"))
            if (video != null) add(MmsPart("video/mp4", video, name = "video_3.mp4"))
        }
        return insert(values, parts, to.map { it to Mms.TO })
    }

    /** A message from a backup, already read and never sent again. */
    fun restore(box: Int, type: Int, members: Set<String>, dateSeconds: Long, parts: List<MmsPart>, addresses: List<Pair<String, Int>>): Long? =
        insert(base(box, type, threadId(members.ifEmpty { setOf(UNKNOWN) }), dateSeconds, null, read = true), parts, addresses)

    /** Our number on that SIM, if the phone knows it. */
    fun ownNumberOf(subId: Int?): String? = ownNumber(subId)

    /** Rebuilt from the provider for the first send and every retry. */
    fun loadOutgoing(id: Long): SendReq? {
        val row = row(id) ?: return null
        val to = addresses(id).filter { it.second == Mms.TO }.map { it.first }
        val parts = ArrayList<MmsPart>()
        resolver.query(Mms.PARTS, arrayOf("_id", "ct", "text"), "mid = ?", arrayOf("$id"), "seq")?.use { c ->
            while (c.moveToNext()) {
                when (val mime = c.getString(1).orEmpty()) {
                    "application/smil" -> Unit
                    "text/plain" -> parts += MmsPart(mime, c.getString(2).orEmpty().toByteArray(), name = "text_${parts.size}.txt", charset = UTF_8)
                    else -> {
                        val data = resolver.openInputStream(ContentUris.withAppendedId(Mms.PARTS, c.getLong(0)))?.use { it.readBytes() } ?: return null
                        parts += MmsPart(mime, data, name = when {
                            mime.startsWith("audio/") -> "voice_${parts.size}.m4a"
                            mime.startsWith("video/") -> "video_${parts.size}.mp4"
                            else -> "image_${parts.size}.jpg"
                        })
                    }
                }
            }
        }
        return if (to.isEmpty() || parts.isEmpty()) null else SendReq(row.transactionId, to, parts)
    }

    fun addresses(id: Long): List<Pair<String, Int>> = resolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address", "type"), null, null, null)
        ?.use { c -> buildList { while (c.moveToNext()) add(c.getString(0).orEmpty() to c.getInt(1)) } }.orEmpty()

    private fun base(box: Int, type: Int, thread: Long, dateSeconds: Long, subId: Int?, read: Boolean) = ContentValues().apply {
        put("thread_id", thread)
        put("msg_box", box)
        put("m_type", type)
        put("date", dateSeconds)
        put("read", if (read) 1 else 0)
        put("seen", if (read) 1 else 0)
        put("v", 18)
        put("ct_t", "application/vnd.wap.multipart.related")
        if (subId != null) put("sub_id", subId)
    }

    private fun address(id: Long, value: String, type: Int) {
        resolver.insert(Uri.parse("content://mms/$id/addr"), ContentValues().apply { put("address", value); put("type", type); put("charset", UTF_8) })
    }

    /** Parts first (under a temporary id), so the message never shows up empty. All or nothing. */
    private fun insert(values: ContentValues, parts: List<MmsPart>, addresses: List<Pair<String, Int>>): Long? {
        val temporary = System.currentTimeMillis() // digits only: the provider does not match a minus sign
        val partsOfTemporary = Uri.parse("content://mms/$temporary/part")
        var id: Long? = null
        try {
            parts.forEachIndexed { index, part -> part(partsOfTemporary, index, part) }
            id = resolver.insert(Mms.URI, values)?.let(ContentUris::parseId) ?: error("message not stored")
            resolver.update(partsOfTemporary, ContentValues().apply { put("mid", id) }, null, null)
            for ((value, type) in addresses) address(id, value, type)
            // Only a write to the message row tells observers; this one comes after the parts and addresses.
            update(id, ContentValues().apply { put("thread_id", values.getAsLong("thread_id")) })
            return id
        } catch (e: Exception) { ErrorReport.report("MmsStore.4", e);
            android.util.Log.e("MmsStore", "store failed: ${e.javaClass.simpleName}")
            id?.let(::delete)
            reporting("MmsStore.5") { resolver.delete(partsOfTemporary, null, null) }
            return null
        }
    }

    private fun part(uri: Uri, index: Int, part: MmsPart) {
        val values = ContentValues().apply {
            put("seq", if (part.contentType == "application/smil") -1 else index)
            put("ct", part.contentType)
            // The provider names files after "cl" and reuses an existing one, so ours is unique, never the sender's.
            put("cl", "${index}_${UUID.randomUUID()}")
            if (part.name != null) put("name", SafeNames.forDisplay(part.name, part.contentType, index))
            part.contentId?.let { put("cid", it) }
            if (part.contentType == "text/plain") { put("chset", UTF_8); put("text", part.text()) }
        }
        val row = resolver.insert(uri, values) ?: error("part not stored")
        if (part.contentType != "text/plain" && part.contentType != "application/smil") {
            resolver.openOutputStream(ContentUris.withAppendedId(Mms.PARTS, ContentUris.parseId(row)))?.use { it.write(part.data) } ?: error("part data not stored")
        }
    }

    private fun ownNumber(subId: Int?): String? = reporting("MmsStore.6") {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        @Suppress("DEPRECATION", "MissingPermission", "HardwareIds")
        (if (subId != null) telephony?.createForSubscriptionId(subId) else telephony)?.line1Number
    }.getOrNull()?.ifBlank { null }

    companion object {
        const val UNKNOWN = "Unknown"
        private const val UTF_8 = 106

        fun sameNumber(a: String, b: String): Boolean {
            val x = a.filter(Char::isDigit)
            val y = b.filter(Char::isDigit)
            return if (x.length < 7 || y.length < 7) a == b else x.takeLast(10) == y.takeLast(10)
        }
    }
}
