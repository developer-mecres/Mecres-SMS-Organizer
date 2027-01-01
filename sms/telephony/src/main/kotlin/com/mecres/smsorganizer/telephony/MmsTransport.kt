package com.mecres.smsorganizer.telephony

import com.mecres.core.common.ErrorReport
import com.mecres.core.common.reporting
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.BlockedNumberContract
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.FileProvider
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.mecres.core.common.AppScope
import com.mecres.smsorganizer.mms.ContentLocation
import com.mecres.smsorganizer.mms.NotificationInd
import com.mecres.smsorganizer.mms.PduComposer
import com.mecres.smsorganizer.mms.PduLimits
import com.mecres.smsorganizer.mms.PduParser
import com.mecres.smsorganizer.mms.RetrieveConf
import com.mecres.smsorganizer.mms.SendConf
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MmsFileProvider : FileProvider()

/**
 * Downloads and sends MMS through the system MMS service. Each attempt has its own file, `<id>-<token>.pdu`; a
 * callback counts only if it can claim that file, so a late or repeated one does nothing.
 */
class MmsTransport @Inject constructor(@ApplicationContext private val context: Context) {
    private val store = MmsStore(context)
    private val directory get() = File(context.filesDir, "mms")

    // ---- receiving

    suspend fun onPush(data: ByteArray, subId: Int?) = withContext(Dispatchers.IO) {
        if (!DefaultSmsRole.isHeld(context)) return@withContext
        val now = System.currentTimeMillis() / 1000
        val push = PduParser.parse(data, now) as? NotificationInd ?: return@withContext
        if (push.from != null && reporting("MmsTransport.1") { BlockedNumberContract.isBlocked(context, push.from) }.getOrDefault(false)) return@withContext
        val url = ContentLocation.sanitize(push.contentLocation) ?: return@withContext
        // Matching the address as well as the id: an id alone would let one sender suppress another's message.
        val seen = store.rows("ct_l = ? AND tr_id = ? AND date > ?", arrayOf(url, push.transactionId, "${now - WEEK}")).firstOrNull()
        if (seen != null) {
            if (seen.type == Mms.NOTIFICATION && seen.status == Mms.DOWNLOAD_FAILED) startDownload(seen, seen.status, Mms.AUTO_DOWNLOAD, 1)
            return@withContext
        }
        val id = store.insertNotification(push, url, subId) ?: return@withContext
        val row = store.row(id) ?: return@withContext
        if (roaming(subId)) {
            store.update(id, status(Mms.WAITING)) // waits for a tap
            announce(id, failed = true)
        } else {
            startDownload(row, Mms.AUTO_DOWNLOAD, Mms.AUTO_DOWNLOAD, 1)
        }
    }

    /** The user tapped "download". */
    suspend fun download(id: Long, subId: Int?): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        val row = store.row(id) ?: return@withContext false
        if (!DefaultSmsRole.isHeld(context) || row.type != Mms.NOTIFICATION || row.status == Mms.AUTO_DOWNLOAD || row.status == Mms.USER_DOWNLOAD) return@withContext false
        startDownload(row.copy(subId = row.subId ?: subId), row.status, Mms.USER_DOWNLOAD, 1)
    }

    internal fun autoRetry(id: Long, attempt: Int) {
        val row = store.row(id) ?: return
        if (!DefaultSmsRole.isHeld(context)) return
        if (row.box == Mms.OUTBOX) transmit(row, attempt) else if (row.type == Mms.NOTIFICATION) startDownload(row, row.status, row.status, attempt)
    }

    private fun startDownload(row: MmsStore.Row, from: Int, to: Int, attempt: Int): Boolean {
        if (row.expiry > 0 && row.expiry < System.currentTimeMillis() / 1000) {
            store.update(row.id, status(Mms.DOWNLOAD_EXPIRED))
            return false
        }
        if (store.update(row.id, status(to), "st = $from") != 1) return false
        try {
            val (file, uri, token) = newFile(row.id)
            manager(row.subId).downloadMultimediaMessage(context, row.url, uri, null, pending(row.id, token, DOWNLOAD, attempt))
            return file.exists()
        } catch (e: Exception) { ErrorReport.report("MmsTransport.2", e);
            Log.e(TAG, "download failed: ${e.javaClass.simpleName}")
            downloadFailed(row.id, Mms.DOWNLOAD_FAILED)
            return false
        }
    }

    internal fun onDownloaded(id: Long, token: String, attempt: Int, resultCode: Int, httpStatus: Int) {
        val file = claim(id, token) ?: return
        try {
            val row = store.row(id)?.takeIf { it.type == Mms.NOTIFICATION } ?: return
            if (resultCode == Activity.RESULT_OK) {
                val bytes = if (file.length() in 1..PduLimits().maxBytes.toLong()) file.readBytes() else null
                val message = bytes?.let { PduParser.parse(it, System.currentTimeMillis() / 1000) } as? RetrieveConf
                val stored = message?.takeIf { (it.retrieveStatus ?: 0x80) == 0x80 }?.let { store.insertRetrieved(it, row) }
                if (stored == null) {
                    downloadFailed(id, if ((message?.retrieveStatus ?: 0) >= 0xE0) Mms.DOWNLOAD_EXPIRED else Mms.DOWNLOAD_FAILED)
                    return
                }
                val text = message.parts.filter { it.contentType == "text/plain" }.joinToString("\n") { it.text() }
                IngestPipelineEntry.onStored(context, -stored, message.from ?: MmsStore.UNKNOWN, text, com.mecres.smsorganizer.otp.OtpDetector.detect(text)?.code)
                acknowledge(row)
            } else if (httpStatus == 404 || httpStatus == 410) {
                downloadFailed(id, Mms.DOWNLOAD_EXPIRED)
            } else if (transient(resultCode) && SendRetry.shouldRetry(attempt)) {
                schedule(id, attempt)
            } else {
                downloadFailed(id, Mms.DOWNLOAD_FAILED)
            }
        } finally {
            file.delete()
        }
    }

    private fun downloadFailed(id: Long, state: Int) {
        store.update(id, status(state))
        announce(id, failed = true)
    }

    private fun announce(id: Long, failed: Boolean) {
        val from = store.addresses(id).firstOrNull { it.second == Mms.FROM }?.first ?: MmsStore.UNKNOWN
        if (failed) IngestPipelineEntry.onStored(context, -id, from, "", null)
    }

    /** Tells the carrier the message arrived. Best effort. */
    private fun acknowledge(row: MmsStore.Row) {
        reporting("MmsTransport.3") {
            val (file, uri, token) = newFile(0)
            file.writeBytes(PduComposer.acknowledge(row.transactionId))
            manager(row.subId).sendMultimediaMessage(context, uri, null, null, pending(0, token, SEND, 1))
        }
    }

    // ---- sending

    /** Returns the stored row id, or null when nothing was stored or sent. [image] is an already shrunk JPEG, [voice] an MP4 audio note, [video] an MP4 video note. */
    suspend fun send(to: List<String>, text: String, image: ByteArray?, subId: Int?, threadId: Long? = null, voice: ByteArray? = null, video: ByteArray? = null): Long? = withContext(NonCancellable + Dispatchers.IO) {
        val home = homeCountry(context)
        val numbers = to.map { Recipients.sendable(it, home) ?: return@withContext null }.distinct()
        if (numbers.isEmpty() || (text.isBlank() && image == null && voice == null && video == null) || !DefaultSmsRole.isHeld(context)) return@withContext null
        val id = store.insertOutgoing(numbers, text, image, subId, threadId, voice, video) ?: return@withContext null
        store.row(id)?.let { transmit(it.copy(subId = subId), 1) }
        id
    }

    /**
     * A photo, voice or video message to a group goes to each person as their own picture message, all kept in the
     * group's conversation (owner decision, 30 Dec 2026: group messages go one by one). Nothing is sent when any address
     * cannot be messaged. Returns the last stored row id, null when nothing was stored.
     */
    suspend fun sendToEach(to: List<String>, text: String, image: ByteArray?, subId: Int?, threadId: Long? = null, voice: ByteArray? = null, video: ByteArray? = null): Long? = withContext(NonCancellable + Dispatchers.IO) {
        val home = homeCountry(context)
        val numbers = to.map { Recipients.sendable(it, home) ?: return@withContext null }.distinct()
        if (numbers.isEmpty() || (text.isBlank() && image == null && voice == null && video == null) || !DefaultSmsRole.isHeld(context)) return@withContext null
        val thread = threadId?.takeIf { it > 0 } ?: store.threadId(numbers.toSet()).takeIf { it > 0 }
        numbers.mapNotNull { number ->
            store.insertOutgoing(listOf(number), text, image, subId, thread, voice, video)?.also { id -> store.row(id)?.let { transmit(it.copy(subId = subId), 1) } }
        }.lastOrNull()
    }

    suspend fun retry(id: Long, subId: Int?): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        if (!DefaultSmsRole.isHeld(context)) return@withContext false
        // Only one of two racing calls moves the row out of "failed".
        if (store.update(id, ContentValues().apply { put("msg_box", Mms.OUTBOX) }, "msg_box = ${Mms.FAILED}") != 1) return@withContext false
        store.row(id)?.let { transmit(it.copy(subId = subId ?: it.subId), 1) }
        true
    }

    private fun transmit(row: MmsStore.Row, attempt: Int) {
        try {
            val request = store.loadOutgoing(row.id) ?: error("nothing to send")
            val (file, uri, token) = newFile(row.id)
            file.writeBytes(PduComposer.compose(request))
            manager(row.subId).sendMultimediaMessage(context, uri, null, null, pending(row.id, token, SEND, attempt))
        } catch (e: Exception) { ErrorReport.report("MmsTransport.4", e);
            Log.e(TAG, "send failed: ${e.javaClass.simpleName}")
            sendFailed(row.id)
        }
    }

    /** A group text that could not go as one message, to be sent to each person instead. */
    internal data class Separately(val id: Long, val to: List<String>, val text: String, val subId: Int?, val threadId: Long)

    internal fun onSent(id: Long, token: String, attempt: Int, resultCode: Int, response: ByteArray?, httpStatus: Int = 0): Separately? {
        val file = claim(id, token) ?: return null
        file.delete()
        if (id == 0L) return null // an acknowledgement
        if (resultCode == Activity.RESULT_OK) {
            val conf = response?.let { PduParser.parse(it, 0) } as? SendConf
            if (conf != null && !conf.accepted) {
                Log.w(TAG, "send refused by the carrier")
                sendFailed(id)
            } else {
                MmsHealth(context).worked(store.row(id)?.subId)
                store.update(id, ContentValues().apply {
                    put("msg_box", Mms.SENT)
                    conf?.messageId?.let { put("m_id", it) }
                }, "msg_box = ${Mms.OUTBOX}")
            }
        } else if (transient(resultCode) && SendRetry.shouldRetry(attempt)) {
            schedule(id, attempt)
        } else {
            sendFailed(id)
            // The carrier never answered, so it is sent another way. A carrier that does not answer reports either "could
            // not connect" or an HTTP failure with no status.
            val unanswered = resultCode == SmsManager.MMS_ERROR_HTTP_FAILURE && httpStatus == 0
            if (transient(resultCode) || unanswered || resultCode == MMS_DISABLED_BY_CARRIER) {
                val row = store.row(id) ?: return null
                MmsHealth(context).failed(row.subId)
                return separately(row)
            }
        }
        return null
    }

    private fun separately(row: MmsStore.Row): Separately? = reporting("MmsTransport.8") {
        val request = store.loadOutgoing(row.id) ?: return@reporting null
        if (request.to.size < 2 || request.parts.any { it.contentType != "text/plain" && it.contentType != "application/smil" }) return@reporting null
        val text = request.parts.filter { it.contentType == "text/plain" }.joinToString("\n") { it.text() }
        Separately(row.id, request.to, text, row.subId, row.threadId).takeIf { text.isNotBlank() }
    }.getOrNull()

    /** Sends the group text to each person and drops the failed group message, which the new ones replace. */
    internal suspend fun sendSeparately(message: Separately, sms: SmsSender) {
        if (sms.sendToEach(message.to, message.text, message.subId, message.threadId) != null) store.delete(message.id)
    }

    private fun sendFailed(id: Long) {
        store.update(id, ContentValues().apply { put("msg_box", Mms.FAILED) })
    }

    /** Attempts that never reported back (the phone restarted). */
    suspend fun failStale(): Unit = withContext(Dispatchers.IO) {
        if (!DefaultSmsRole.isHeld(context)) return@withContext
        reporting("MmsTransport.5") {
            val before = "${System.currentTimeMillis() / 1000 - STALE_SECONDS}"
            store.rows("msg_box = ${Mms.OUTBOX} AND date < ?", arrayOf(before)).forEach { if (!inFlight(it.id)) sendFailed(it.id) }
            store.rows("m_type = ${Mms.NOTIFICATION} AND st IN (${Mms.AUTO_DOWNLOAD}, ${Mms.USER_DOWNLOAD}) AND date < ?", arrayOf(before))
                .forEach { if (!inFlight(it.id)) store.update(it.id, status(Mms.DOWNLOAD_FAILED)) }
        }
    }

    // ---- shared

    private fun inFlight(id: Long): Boolean = directory.listFiles().orEmpty()
        .any { it.name.startsWith("$id-") && System.currentTimeMillis() - it.lastModified() < STALE_SECONDS * 1000 }

    private fun newFile(id: Long): Triple<File, Uri, String> {
        directory.mkdirs()
        directory.listFiles().orEmpty().filter { id != 0L && it.name.startsWith("$id-") }.forEach { it.delete() }
        val token = UUID.randomUUID().toString().replace("-", "")
        val file = File(directory, "$id-$token.pdu").apply { createNewFile() }
        return Triple(file, share(context, file), token)
    }

    private fun claim(id: Long, token: String): File? {
        if (!token.all(Char::isLetterOrDigit)) return null
        val done = File(directory, "$id-$token.done")
        return done.takeIf { File(directory, "$id-$token.pdu").renameTo(it) }
    }

    private fun manager(subId: Int?): SmsManager {
        @Suppress("DEPRECATION")
        return if (subId != null) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
    }

    private fun pending(id: Long, token: String, kind: String, attempt: Int): PendingIntent {
        val intent = Intent(context, MmsResultReceiver::class.java).setData(Uri.parse("mms-result://$id/$token/$kind"))
            .putExtra(SmsResultReceiver.ATTEMPT, attempt)
        // The system adds the server's answer to the intent, so it is mutable (the target is explicit).
        val mutability = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(context, 0, intent, mutability or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun schedule(id: Long, attempt: Int) {
        val work = OneTimeWorkRequestBuilder<MmsRetryWorker>().setInitialDelay(SendRetry.backoffMillis(attempt), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(SendRetryWorker.ID to id, SendRetryWorker.ATTEMPT to attempt + 1)).build()
        reporting("MmsTransport.6") { WorkManager.getInstance(context).enqueueUniqueWork("mms-retry-$id", ExistingWorkPolicy.REPLACE, work) }
    }

    /** Only failures where nothing can have reached the other side. */
    private fun transient(code: Int) =
        code == SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS || code == SmsManager.MMS_ERROR_NO_DATA_NETWORK || code == SmsManager.MMS_ERROR_RETRY

    private fun roaming(subId: Int?): Boolean = reporting("MmsTransport.7") {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        (if (subId != null) telephony?.createForSubscriptionId(subId) else telephony)?.isNetworkRoaming == true
    }.getOrDefault(false)

    private fun status(value: Int) = ContentValues().apply { put("st", value) }

    internal companion object {
        /** Replaced in tests: FileProvider cannot match Windows paths under Robolectric. */
        var share: (Context, File) -> Uri = { context, file -> FileProvider.getUriForFile(context, "${context.packageName}.mms", file) }
        const val TAG = "MmsTransport"
        const val SEND = "send"
        const val DOWNLOAD = "download"
        const val MMS_DISABLED_BY_CARRIER = 12 // SmsManager.MMS_ERROR_MMS_DISABLED_BY_CARRIER, API 35
        const val WEEK = 7 * 24 * 3600L
        const val STALE_SECONDS = 15 * 60L
    }
}

/** Not exported; only our own PendingIntents reach it. */
class MmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val data = intent.data ?: return
        val id = data.host?.toLongOrNull() ?: return
        val token = data.pathSegments.getOrNull(0) ?: return
        val result = resultCode
        val attempt = intent.getIntExtra(SmsResultReceiver.ATTEMPT, 1)
        // The only trace of why a send or download failed. Numbers and codes, never an address or any content.
        Log.w(MmsTransport.TAG, "${data.pathSegments.getOrNull(1)} result=$result http=${intent.getIntExtra("android.telephony.extra.MMS_HTTP_STATUS", 0)} attempt=$attempt")
        val pending = goAsync()
        scope.launch {
            try {
                val transport = MmsTransport(context.applicationContext)
                if (data.pathSegments.getOrNull(1) == MmsTransport.DOWNLOAD) {
                    transport.onDownloaded(id, token, attempt, result, intent.getIntExtra("android.telephony.extra.MMS_HTTP_STATUS", 0))
                } else {
                    transport.onSent(id, token, attempt, result, intent.getByteArrayExtra(SmsManager.EXTRA_MMS_DATA), intent.getIntExtra("android.telephony.extra.MMS_HTTP_STATUS", 0))
                        ?.let { transport.sendSeparately(it, SmsSender(context.applicationContext)) }
                }
            } finally {
                pending?.finish()
            }
        }
    }

    private companion object { val scope = AppScope.create(Dispatchers.IO) { e -> Log.e("MmsResultReceiver", "report failed: ${e.javaClass.simpleName}") } }
}

class MmsRetryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        MmsTransport(applicationContext).autoRetry(inputData.getLong(SendRetryWorker.ID, -1), inputData.getInt(SendRetryWorker.ATTEMPT, SendRetry.MAX_ATTEMPTS))
        return Result.success()
    }
}
