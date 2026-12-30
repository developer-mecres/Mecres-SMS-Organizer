package com.mecres.smsorganizer.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.mecres.core.common.ErrorReport

/**
 * The one alarm that wakes the app for scheduled texts, set for the soonest one. Exact
 * (setExactAndAllowWhileIdle) when "Alarms and reminders" is allowed, which the app asks for the first time someone
 * schedules (owner decision, 30 Dec 2026); otherwise inexact (setAndAllowWhileIdle), which Android may fire some
 * minutes late while the phone is idle. Android lets an idle app fire such alarms only about once every 9 minutes, so
 * one alarm sends everything due and the next is set from what is left. Alarms are cleared at restart:
 * [ScheduleBootReceiver] sets it again.
 */
object ScheduleAlarm {
    private const val REQUEST = 7301

    fun canBeExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    /** Opens "Alarms and reminders" for this app (Android 12+). Null where there is nothing to ask. */
    fun permissionIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT < 31) null
        else Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null))

    /** Sets the alarm for [at], or cancels it when [at] is null. A time in the past fires at once. */
    fun set(context: Context, at: Long?) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(
            context, REQUEST, Intent(context, ScheduleAlarmReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) { manager.cancel(pending); return }
        try {
            if (canBeExact(context)) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } catch (e: SecurityException) {
            // The permission was taken back between the check and the call.
            ErrorReport.report("ScheduleAlarm.exact", e)
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }
}
