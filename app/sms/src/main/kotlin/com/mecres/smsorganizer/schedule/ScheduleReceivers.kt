package com.mecres.smsorganizer.schedule

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mecres.core.common.AppScope
import com.mecres.core.common.ErrorReport
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val scope = AppScope.create(Dispatchers.IO) { ErrorReport.report("ScheduleReceivers", it) }

/** Runs [block] off the main thread within the time Android gives a receiver, then lets the receiver finish. */
private fun BroadcastReceiver.async(where: String, block: suspend () -> Unit) {
    val pending = goAsync()
    scope.launch {
        try {
            if (withTimeoutOrNull(9_000) { block() } == null) ErrorReport.report(where, IllegalStateException("timed out"))
        } finally {
            pending.finish()
        }
    }
}

/** The scheduled-texts alarm. */
@AndroidEntryPoint
class ScheduleAlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var scheduled: ScheduledSends
    override fun onReceive(context: Context, intent: Intent) = async("ScheduleAlarmReceiver") { scheduled.run() }
}

/**
 * Sets the alarm again where Android dropped or moved it: after a restart (delivered after the first unlock, when the
 * encrypted schedule can be read), a clock or time zone change, an app update, and when "Alarms and reminders" is
 * turned on or off. Only the system sends these.
 */
@AndroidEntryPoint
class ScheduleBootReceiver : BroadcastReceiver() {
    @Inject lateinit var scheduled: ScheduledSends
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        async("ScheduleBootReceiver") { scheduled.run() }
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}

/** Buttons on the scheduled-text notifications. Not exported: only this app's own notifications reach it. */
@AndroidEntryPoint
class ScheduleActionReceiver : BroadcastReceiver() {
    @Inject lateinit var scheduled: ScheduledSends
    @Inject lateinit var notices: ScheduleNotices

    override fun onReceive(context: Context, intent: Intent) {
        val ids = intent.getStringArrayExtra(IDS)?.toList().orEmpty()
        val batch = intent.getStringExtra(BATCH)
        if (ids.isEmpty()) return
        async("ScheduleActionReceiver") {
            batch?.let(notices::cancel)
            when (intent.action) {
                SEND_NOW -> scheduled.sendNow(ids)
                DROP -> scheduled.cancel(ids)
                OTHER_SIM -> if (intent.hasExtra(SUB_ID)) { scheduled.changeSim(ids, intent.getIntExtra(SUB_ID, -1)); scheduled.sendNow(ids) }
            }
        }
    }

    companion object {
        const val SEND_NOW = "com.mecres.smsorganizer.schedule.SEND_NOW"
        const val DROP = "com.mecres.smsorganizer.schedule.DROP"
        const val OTHER_SIM = "com.mecres.smsorganizer.schedule.OTHER_SIM"
        const val IDS = "ids"
        const val BATCH = "batch"
        const val SUB_ID = "sub_id"
    }
}
