package com.mecres.smsorganizer.notifications

import com.mecres.core.telemetry.TelemetryEvent
import com.mecres.smsorganizer.Analytics
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import com.mecres.smsorganizer.R

/** "Copy code" on an OTP notification. */
class OtpCopyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = intent.getStringExtra(EXTRA_CODE) ?: return
        val clip = ClipData.newPlainText("code", code)
        // Keeps the code out of the clipboard preview (ClipDescription.EXTRA_IS_SENSITIVE, API 33).
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        Analytics.track(TelemetryEvent.OTP_COPIED, mapOf("via" to "notification"))
        context.getSystemService(NotificationManager::class.java).cancel(intent.getStringExtra(EXTRA_TAG), intent.getIntExtra(EXTRA_ID, 0))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.otp_copied, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_TAG = "tag"
        const val EXTRA_ID = "id"
    }
}
