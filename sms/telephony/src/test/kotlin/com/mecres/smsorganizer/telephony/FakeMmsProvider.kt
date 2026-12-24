package com.mecres.smsorganizer.telephony

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Enough of the platform MMS and mms-sms providers: message, address and part tables, part files, thread ids, and
 * the quirk that only message rows are announced, on content://mms-sms/.
 */
class FakeMmsProvider : ContentProvider() {
    private lateinit var db: SQLiteDatabase
    private val threads = mutableListOf<Set<String>>()

    override fun onCreate(): Boolean {
        db = SQLiteDatabase.create(null)
        db.execSQL("CREATE TABLE pdu(_id INTEGER PRIMARY KEY AUTOINCREMENT, thread_id INTEGER, msg_box INTEGER, m_type INTEGER, date INTEGER, date_sent INTEGER, read INTEGER, seen INTEGER, st INTEGER, sub_id INTEGER, ct_l TEXT, tr_id TEXT, m_id TEXT, exp INTEGER, m_size INTEGER, v INTEGER, ct_t TEXT)")
        db.execSQL("CREATE TABLE addr(_id INTEGER PRIMARY KEY, msg_id INTEGER, address TEXT, type INTEGER, charset INTEGER)")
        db.execSQL("CREATE TABLE part(_id INTEGER PRIMARY KEY, mid INTEGER, seq INTEGER, ct TEXT, chset INTEGER, name TEXT, cl TEXT, cid TEXT, text TEXT)")
        return true
    }

    private fun announce() = context!!.contentResolver.notifyChange(Uri.parse("content://mms-sms/"), null)

    /** Which table and which extra condition a URI stands for. */
    private fun target(uri: Uri): Pair<String, String?> {
        val path = uri.pathSegments
        require(path.none { it.startsWith("-") }) { "the real provider matches digits only" }
        return when {
            path.isEmpty() -> "pdu" to null
            path[0] == "part" -> "part" to path.getOrNull(1)?.let { "_id = $it" }
            path.getOrNull(1) == "part" -> "part" to "mid = ${path[0]}"
            path.getOrNull(1) == "addr" -> "addr" to "msg_id = ${path[0]}"
            else -> "pdu" to "_id = ${path[0]}"
        }
    }

    private fun join(a: String?, b: String?) = listOfNotNull(a, b).joinToString(" AND ") { "($it)" }.ifEmpty { null }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        if (uri.authority == "mms-sms") {
            return when (uri.pathSegments.firstOrNull()) {
                "threadID" -> {
                    val members = uri.getQueryParameters("recipient").toSet()
                    var index = threads.indexOf(members)
                    if (index < 0) { threads += members; index = threads.lastIndex }
                    MatrixCursor(arrayOf("_id")).apply { addRow(arrayOf<Any>(index + 1L)) }
                }
                "canonical-addresses" -> MatrixCursor(arrayOf("_id", "address")).apply {
                    threads.flatten().distinct().forEachIndexed { i, a -> addRow(arrayOf<Any>(i + 1L, a)) }
                }
                else -> MatrixCursor(arrayOf("_id", "recipient_ids")).apply {
                    val all = threads.flatten().distinct()
                    threads.forEachIndexed { i, members -> addRow(arrayOf<Any>(i + 1L, members.joinToString(" ") { "${all.indexOf(it) + 1}" })) }
                }
            }
        }
        val (table, where) = target(uri)
        return db.query(table, projection, join(where, selection), args, null, null, sort)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        val (table, _) = target(uri)
        val row = ContentValues(values)
        if (table == "part") row.put("mid", uri.pathSegments[0].toLong())
        if (table == "addr") row.put("msg_id", uri.pathSegments[0].toLong())
        val id = db.insert(table, null, row)
        if (table == "pdu") announce()
        return if (table == "part") Uri.parse("content://mms/part/$id") else Uri.parse("content://mms/$id")
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
        val (table, where) = target(uri)
        return db.update(table, values, join(where, selection), args).also { if (table == "pdu" && it > 0) announce() }
    }

    override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int {
        val (table, where) = target(uri)
        return db.delete(table, join(where, selection), args)
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = File(context!!.cacheDir, "part-${uri.lastPathSegment}")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode) or ParcelFileDescriptor.MODE_CREATE)
    }

    override fun getType(uri: Uri): String? = null
}
