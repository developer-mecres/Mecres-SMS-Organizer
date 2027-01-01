package com.mecres.smsorganizer

import com.mecres.core.common.reporting
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mecres.smsorganizer.data.AppDatabase
import com.mecres.smsorganizer.data.DbState
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.reminders.ReminderSchedule
import com.mecres.smsorganizer.telephony.Ingest
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface OrganizerEntry {
    fun ingest(): Ingest
    fun database(): AppDatabase
}

private fun entry(context: Context) = EntryPointAccessors.fromApplication(context.applicationContext, OrganizerEntry::class.java)

/** Background reading of texts, and the 09:00 reminder notices. No exact alarms, so Doze may delay them. */
object OrganizerWork {
    /** [newMessage]: a text may land while a run is under way, so another run is queued behind it. */
    fun read(context: Context, newMessage: Boolean = false) {
        reporting("OrganizerWork.1") {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "ingest", if (newMessage) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<IngestWorker>().build(),
            )
        }
    }

    fun scheduleDaily(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        reporting("OrganizerWork.2") {
            val now = System.currentTimeMillis()
            val delay = ReminderSchedule.nextDailyRun(now, ZoneId.systemDefault()) - now
            WorkManager.getInstance(context).enqueueUniqueWork("reminders", policy, OneTimeWorkRequestBuilder<DailyReminderWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build())
        }
    }

    /** Notifies open reminders due today (and, on the daily run, tomorrow), once per day each. */
    @SuppressLint("MissingPermission")
    suspend fun notifyDue(context: Context, db: SmsDatabase, includeTomorrow: Boolean, now: Long = System.currentTimeMillis()) {
        val zone = ZoneId.systemDefault()
        val time = Instant.ofEpochMilli(now).atZone(zone)
        if (!includeTomorrow && time.toLocalTime() < ReminderSchedule.NOTIFY_TIME) return
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        val today = time.toLocalDate().toEpochDay()
        val due = db.reminderDao().toNotify(today, if (includeTomorrow) today + 1 else today, today)
        if (due.isEmpty()) return
        val strings = ResourceStrings(context)
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, strings.get("nav_reminders"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_TAB, "reminders").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun base() = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_message).setContentIntent(open).setAutoCancel(true)
        for (r in due) {
            val text = listOfNotNull(dayText(r.dueDay), moneyText(r.amountMinor, r.currency)).joinToString(" · ")
            manager.notify(
                "reminder", r.id.toInt(),
                base().setContentTitle(reminderTitle(strings, r.kind, r.title)).setContentText(text)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(base().setContentTitle(strings.get("rem_add")).build())
                    .build(),
            )
        }
        db.reminderDao().markNotified(due.map { it.id }, today)
    }

    const val CHANNEL = "reminders"
    const val EXTRA_TAB = "com.mecres.smsorganizer.TAB"
}

class IngestWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        reporting("OrganizerWork.3") {
            val entry = entry(applicationContext)
            entry.ingest().run()
            (entry.database().open() as? DbState.Ready)?.let { SubscriptionStore.refresh(applicationContext, it.db); OrganizerWork.notifyDue(applicationContext, it.db, includeTomorrow = false); BudgetAlerts.check(applicationContext, it.db) }
        }
        return Result.success() // the next new text or app start tries again
    }
}

class DailyReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        reporting("OrganizerWork.4") {
            val entry = entry(applicationContext)
            entry.ingest().run()
            (entry.database().open() as? DbState.Ready)?.let { SubscriptionStore.refresh(applicationContext, it.db); OrganizerWork.notifyDue(applicationContext, it.db, includeTomorrow = true); BudgetAlerts.check(applicationContext, it.db) }
        }
        OrganizerWork.scheduleDaily(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }
}
