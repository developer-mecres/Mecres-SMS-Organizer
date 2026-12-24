package com.mecres.smsorganizer.telephony

import com.mecres.core.common.reporting
import android.content.ContentValues
import android.content.Context
import android.provider.Telephony
import com.mecres.smsorganizer.otp.OtpDetector

/**
 * Receiver-side part of the pipeline (handoff 6): write the provider row, run the fast OTP check, then hand the
 * full parse to ParseWorker. The provider is the source of truth for messages.
 */
object IngestPipelineEntry {
    /** Set by the app (Hilt) so this module does not depend on notifications/WorkManager wiring. */
    @Volatile var onStored: (context: Context, providerId: Long, address: String, body: String, otpCode: String?) -> Unit = { _, _, _, _, _ -> }

    fun ingest(context: Context, address: String, body: String, sentAtMillis: Long, subId: Int?) {
        val now = System.currentTimeMillis()
        if (DuplicateDelivery.isDuplicate(address, body, sentAtMillis, now, recentInbox(context, now))) return
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, now)
            put(Telephony.Sms.DATE_SENT, sentAtMillis)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            if (subId != null) put(Telephony.Sms.SUBSCRIPTION_ID, subId)
        }
        // If the message cannot be stored it is still announced (id 0), never dropped silently.
        val id = reporting("IngestPipelineEntry.1") { context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)?.lastPathSegment?.toLongOrNull() }.getOrNull() ?: 0L
        onStored(context, id, address, body, OtpDetector.detect(body)?.code)
    }

    private fun recentInbox(context: Context, now: Long): List<DuplicateDelivery.Recent> = reporting("IngestPipelineEntry.2") {
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE_SENT, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} >= ?", arrayOf((now - DuplicateDelivery.WINDOW_MILLIS).toString()), null,
        )?.use { c ->
            buildList { while (c.moveToNext()) add(DuplicateDelivery.Recent(c.getString(0) ?: "", c.getString(1) ?: "", c.getLong(2), c.getLong(3))) }
        }.orEmpty()
    }.getOrDefault(emptyList())
}
