package com.mecres.smsorganizer

import com.mecres.core.common.reporting
import android.content.Context
import android.provider.Telephony.Sms
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.mecres.smsorganizer.model.OtpAutoDelete
import com.mecres.smsorganizer.otp.OtpDetector
import com.mecres.smsorganizer.telephony.DefaultSmsRole
import com.mecres.smsorganizer.telephony.Stars
import com.mecres.smsorganizer.telephony.MessageCategories
import com.mecres.smsorganizer.parse.community.CorrectionTarget
import java.util.concurrent.TimeUnit

/**
 * Deletes a one-time-code text some time after it arrived. Only texts received while this app was the SMS app are
 * ever scheduled, so messages that were already on the phone are never touched.
 */
object OtpCleanup {
    fun schedule(context: Context, id: Long, code: String, setting: OtpAutoDelete) {
        val delay = setting.durationMillis ?: return
        if (id <= 0) return
        val work = OneTimeWorkRequestBuilder<OtpCleanupWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("id" to id, "code" to code.hashCode())).build()
        WorkManager.getInstance(context).enqueueUniqueWork("otp-delete-$id", ExistingWorkPolicy.KEEP, work)
    }

    /** True when the row was deleted. A starred, changed or reused row stays, and so does everything when turned off. */
    fun delete(context: Context, id: Long, codeHash: Int): Boolean {
        if (SettingsStore(context).settings.value.otpAutoDelete == OtpAutoDelete.OFF) return false
        if (!DefaultSmsRole.isHeld(context) || id in Stars(context).all()) return false
        val (body, address) = context.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms.BODY, Sms.ADDRESS), "${Sms._ID} = ? AND ${Sms.TYPE} = ${Sms.MESSAGE_TYPE_INBOX}", arrayOf("$id"), null)
            ?.use { if (it.moveToFirst()) (it.getString(0) ?: return false) to it.getString(1).orEmpty() else null } ?: return false
        if (OtpDetector.detect(body)?.code?.hashCode() != codeHash) return false
        // The user moved it out of OTP: they said it is not a throw-away code, so it stays.
        if (MessageCategories.store(context).keepsFromOtpCleanup(CorrectionTarget.messageKeyOf(address, body))) return false
        return context.contentResolver.delete(Sms.CONTENT_URI, "${Sms._ID} = ?", arrayOf("$id")) == 1
    }
}

class OtpCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        reporting("OtpCleanup.1") { OtpCleanup.delete(applicationContext, inputData.getLong("id", 0), inputData.getInt("code", 0)) }
        return Result.success()
    }
}
