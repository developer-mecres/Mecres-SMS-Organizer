package com.mecres.smsorganizer.telephony

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mecres.core.common.AppScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Sent and delivery reports. Not exported; only our own PendingIntents reach it. */
class SmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val path = intent.data?.pathSegments ?: return
        val id = intent.data?.host?.toLongOrNull() ?: return
        val token = path.getOrNull(0)?.toLongOrNull() ?: return
        val result = resultCode
        val pending = goAsync()
        scope.launch {
            try {
                val sender = SmsSender(context.applicationContext)
                if (path.getOrNull(2) == "delivered") {
                    sender.onDelivered(id, token, intent.getByteArrayExtra("pdu"), intent.getStringExtra("format"))
                } else {
                    sender.onSent(id, token, intent.getBooleanExtra(LAST, true), intent.getBooleanExtra(SINGLE, true), intent.getIntExtra(ATTEMPT, 1), result)
                }
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        const val LAST = "last"
        const val SINGLE = "single"
        const val ATTEMPT = "attempt"
        private val scope = AppScope.create(Dispatchers.IO) { e -> Log.e("SmsResultReceiver", "report failed: ${e.javaClass.simpleName}") }
    }
}

class SendRetryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        SmsSender(applicationContext).autoRetry(inputData.getLong(ID, -1), inputData.getInt(ATTEMPT, SendRetry.MAX_ATTEMPTS))
        return Result.success()
    }

    companion object {
        const val ID = "id"
        const val ATTEMPT = "attempt"
    }
}
