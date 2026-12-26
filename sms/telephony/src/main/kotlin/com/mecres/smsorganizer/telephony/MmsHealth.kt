package com.mecres.smsorganizer.telephony

import android.content.Context
import android.telephony.SmsManager
import com.mecres.core.common.reporting

/**
 * Whether picture and group (MMS) messages have been getting through on a SIM. A carrier can have switched MMS off
 * without saying so, so this goes by what happened, forgets after a week, and clears on the first success.
 */
class MmsHealth(private val context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private val prefs get() = context.getSharedPreferences("mms_health", Context.MODE_PRIVATE)

    private fun key(subId: Int?) = "failed_${subId ?: SmsManager.getDefaultSmsSubscriptionId()}"

    fun failed(subId: Int?) = prefs.edit().putLong(key(subId), now()).apply()

    fun worked(subId: Int?) = prefs.edit().remove(key(subId)).apply()

    fun notWorking(subId: Int?): Boolean {
        val at = prefs.getLong(key(subId), 0)
        if (at > 0 && now() - at in 0 until WEEK_MILLIS) return true
        // The carrier's own settings on this phone say no.
        return reporting("MmsHealth.1") {
            val manager = if (subId != null) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
            !manager.carrierConfigValues.getBoolean(SmsManager.MMS_CONFIG_MMS_ENABLED, true)
        }.getOrDefault(false)
    }

    private companion object { const val WEEK_MILLIS = 7 * 24 * 3600_000L }
}
