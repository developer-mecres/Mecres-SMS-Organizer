package com.mecres.smsorganizer.telephony

import com.mecres.core.common.ErrorReport
import com.mecres.core.common.reporting
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony.Sms
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.mecres.smsorganizer.parse.SenderKind
import com.mecres.smsorganizer.parse.SenderNormalizer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** SIM country, then network, then locale; upper case, as the rule packs and number plans expect. */
fun homeCountry(context: Context): String {
    val tm = context.getSystemService(android.telephony.TelephonyManager::class.java)
    return listOf(tm?.simCountryIso, tm?.networkCountryIso, Locale.getDefault().country)
        .firstOrNull { !it.isNullOrBlank() }.orEmpty().uppercase(Locale.ROOT)
}

object Recipients {
    /** The address to text, or null when [raw] cannot be texted (a name, a header sender, several numbers). */
    fun sendable(raw: String, home: String): String? {
        val trimmed = raw.trim()
        val sender = SenderNormalizer.normalize(trimmed, home)
        if (sender.kind != SenderKind.PHONE && sender.kind != SenderKind.SHORT_CODE) return null
        val digits = trimmed.filter(Char::isDigit).map { Character.getNumericValue(it) }.joinToString("")
        return if (trimmed.startsWith("+")) sender.addressNorm else digits.ifEmpty { null }
    }
}

/**
 * Sends texts. The Telephony provider row is the queue (type and status); its DATE is the token of the current
 * attempt, so a late callback from an older attempt matches nothing.
 */
class SmsSender @Inject constructor(@ApplicationContext private val context: Context) {
    private val resolver get() = context.contentResolver

    /** Returns the stored row id, or null when nothing was stored or sent. */
    suspend fun send(address: String, body: String, subId: Int?, threadId: Long? = null): Long? = withContext(NonCancellable + Dispatchers.IO) {
        val to = Recipients.sendable(address, homeCountry(context))
        if (to == null || body.isBlank() || !DefaultSmsRole.isHeld(context)) return@withContext null
        val token = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(Sms.ADDRESS, to)
            put(Sms.BODY, body)
            put(Sms.DATE, token)
            put(Sms.TYPE, Sms.MESSAGE_TYPE_OUTBOX)
            put(Sms.READ, 1)
            put(Sms.SEEN, 1)
            put(Sms.STATUS, Sms.STATUS_NONE)
            if (subId != null) put(Sms.SUBSCRIPTION_ID, subId)
            if (threadId != null && threadId > 0) put(Sms.THREAD_ID, threadId)
        }
        val id = reporting("SmsSender.1") { resolver.insert(Sms.CONTENT_URI, values)?.let(ContentUris::parseId) }.getOrNull() ?: return@withContext null
        transmit(id, to, body, subId, token, attempt = 1)
        id
    }

    /**
     * One text to each person, all kept in the group's conversation. Nothing is sent when any address cannot be
     * texted. Null when nothing was stored.
     */
    suspend fun sendToEach(to: List<String>, body: String, subId: Int?, threadId: Long?): Long? = withContext(NonCancellable + Dispatchers.IO) {
        val home = homeCountry(context)
        val numbers = to.map { Recipients.sendable(it, home) ?: return@withContext null }.distinct()
        if (numbers.isEmpty() || body.isBlank() || !DefaultSmsRole.isHeld(context)) return@withContext null
        val thread = threadId?.takeIf { it > 0 }
            ?: reporting("SmsSender.7") { android.provider.Telephony.Threads.getOrCreateThreadId(context, numbers.toSet()) }.getOrNull()
        numbers.mapNotNull { send(it, body, subId, thread) }.lastOrNull()
    }

    /** "Not sent, tap to retry". Only one of two racing calls claims the row. */
    suspend fun retry(id: Long, subId: Int?): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        DefaultSmsRole.isHeld(context) && resend(id, Sms.MESSAGE_TYPE_FAILED, subId, attempt = 1)
    }

    internal fun autoRetry(id: Long, attempt: Int): Boolean =
        DefaultSmsRole.isHeld(context) && resend(id, Sms.MESSAGE_TYPE_QUEUED, null, attempt)

    private fun resend(id: Long, expectedType: Int, subId: Int?, attempt: Int): Boolean {
        val row = reporting("SmsSender.2") {
            resolver.query(Sms.CONTENT_URI, arrayOf(Sms.ADDRESS, Sms.BODY, Sms.SUBSCRIPTION_ID), "${Sms._ID} = ?", arrayOf("$id"), null)
                ?.use { c -> if (c.moveToFirst()) Triple(c.getString(0).orEmpty(), c.getString(1).orEmpty(), if (c.isNull(2)) null else c.getInt(2)) else null }
        }.getOrNull() ?: return false
        val token = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(Sms.TYPE, Sms.MESSAGE_TYPE_OUTBOX)
            put(Sms.DATE, token)
            put(Sms.STATUS, Sms.STATUS_NONE)
            if (subId != null) put(Sms.SUBSCRIPTION_ID, subId)
        }
        if (resolver.update(Sms.CONTENT_URI, values, "${Sms._ID} = ? AND ${Sms.TYPE} = ?", arrayOf("$id", "$expectedType")) != 1) return false
        transmit(id, row.first, row.second, subId ?: row.third?.takeIf { it >= 0 }, token, attempt)
        return true
    }

    private fun transmit(id: Long, to: String, body: String, subId: Int?, token: Long, attempt: Int) {
        try {
            @Suppress("DEPRECATION")
            val manager = if (subId != null) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
            val parts = manager.divideMessage(body)
            val single = parts.size == 1
            val sent = ArrayList(parts.indices.map { pending(id, token, it, false, it == parts.lastIndex, single, attempt) })
            // A delivery report is asked for the last part only.
            val delivered = ArrayList<PendingIntent?>(parts.indices.map { if (it == parts.lastIndex) pending(id, token, it, true, true, single, attempt) else null })
            manager.sendMultipartTextMessage(to, null, parts, sent, delivered)
        } catch (e: Exception) { ErrorReport.report("SmsSender.3", e);
            Log.e(TAG, "send failed: ${e.javaClass.simpleName}")
            update(id, token, ContentValues().apply { put(Sms.TYPE, Sms.MESSAGE_TYPE_FAILED) })
        }
    }

    private fun pending(id: Long, token: Long, part: Int, delivery: Boolean, last: Boolean, single: Boolean, attempt: Int): PendingIntent {
        val intent = Intent(context, SmsResultReceiver::class.java)
            .setData(Uri.parse("sms-result://$id/$token/$part/${if (delivery) "delivered" else "sent"}"))
            .putExtra(SmsResultReceiver.LAST, last).putExtra(SmsResultReceiver.SINGLE, single).putExtra(SmsResultReceiver.ATTEMPT, attempt)
        // The system adds the report PDU to the delivery intent, so that one must be mutable (the target is explicit).
        val mutability = if (delivery && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else if (delivery) 0 else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, 0, intent, mutability or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    internal fun onSent(id: Long, token: Long, last: Boolean, single: Boolean, attempt: Int, resultCode: Int) {
        if (resultCode == android.app.Activity.RESULT_OK) {
            // Only from OUTBOX, so the last part's success cannot hide an earlier part's failure.
            if (last) update(id, token, ContentValues().apply { put(Sms.TYPE, Sms.MESSAGE_TYPE_SENT) }, "${Sms.TYPE} = ${Sms.MESSAGE_TYPE_OUTBOX}")
            return
        }
        val transient = resultCode == SmsManager.RESULT_ERROR_GENERIC_FAILURE || resultCode == SmsManager.RESULT_ERROR_NO_SERVICE ||
            resultCode == SmsManager.RESULT_ERROR_RADIO_OFF
        // A partly sent long message is never resent by itself.
        val queue = single && transient && SendRetry.shouldRetry(attempt)
        val values = ContentValues().apply {
            put(Sms.TYPE, if (queue) Sms.MESSAGE_TYPE_QUEUED else Sms.MESSAGE_TYPE_FAILED)
            put(Sms.ERROR_CODE, resultCode)
        }
        if (update(id, token, values) == 1 && queue) {
            val work = OneTimeWorkRequestBuilder<SendRetryWorker>()
                .setInitialDelay(SendRetry.backoffMillis(attempt), TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(SendRetryWorker.ID to id, SendRetryWorker.ATTEMPT to attempt + 1)).build()
            reporting("SmsSender.4") { WorkManager.getInstance(context).enqueueUniqueWork("send-retry-$id", ExistingWorkPolicy.REPLACE, work) }
                .onFailure { update(id, token, ContentValues().apply { put(Sms.TYPE, Sms.MESSAGE_TYPE_FAILED) }) }
        }
    }

    internal fun onDelivered(id: Long, token: Long, pdu: ByteArray?, format: String?) {
        val status = pdu?.let { runCatching { SmsMessage.createFromPdu(it, format)?.status }.getOrNull() } ?: return
        val values = ContentValues()
        when (DeliveryStatus.of(status, format == "3gpp2")) {
            DeliveryStatus.DELIVERED -> values.put(Sms.STATUS, Sms.STATUS_COMPLETE)
            DeliveryStatus.FAILED -> { values.put(Sms.STATUS, Sms.STATUS_FAILED); values.put(Sms.TYPE, Sms.MESSAGE_TYPE_FAILED) }
            DeliveryStatus.PENDING -> return
        }
        update(id, token, values)
    }

    /** A send that never reported back (the phone restarted) is shown as not sent. */
    suspend fun failStale(): Unit = withContext(Dispatchers.IO) {
        if (!DefaultSmsRole.isHeld(context)) return@withContext
        reporting("SmsSender.5") {
            resolver.update(
                Sms.CONTENT_URI, ContentValues().apply { put(Sms.TYPE, Sms.MESSAGE_TYPE_FAILED) },
                "${Sms.TYPE} = ${Sms.MESSAGE_TYPE_OUTBOX} AND ${Sms.DATE} < ?", arrayOf("${System.currentTimeMillis() - STALE_MILLIS}"),
            )
        }
    }

    private fun update(id: Long, token: Long, values: ContentValues, and: String? = null): Int = reporting("SmsSender.6") {
        resolver.update(Sms.CONTENT_URI, values, "${Sms._ID} = ? AND ${Sms.DATE} = ?" + (and?.let { " AND $it" } ?: ""), arrayOf("$id", "$token"))
    }.getOrDefault(0)

    private companion object {
        const val TAG = "SmsSender"
        const val STALE_MILLIS = 10 * 60_000L
    }
}

enum class DeliveryStatus {
    DELIVERED, PENDING, FAILED;

    companion object {
        fun of(status: Int, cdma: Boolean): DeliveryStatus = if (cdma) {
            when ((status shr 24) and 3) { 0 -> DELIVERED; 2 -> PENDING; else -> FAILED }
        } else {
            if (status < 0x20) DELIVERED else if (status < 0x40) PENDING else FAILED
        }
    }
}
