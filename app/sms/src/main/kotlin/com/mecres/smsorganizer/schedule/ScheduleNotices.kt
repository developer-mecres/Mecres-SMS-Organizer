package com.mecres.smsorganizer.schedule

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mecres.core.common.reporting
import com.mecres.smsorganizer.MainActivity
import com.mecres.smsorganizer.R
import com.mecres.smsorganizer.telephony.ContactNames
import com.mecres.smsorganizer.telephony.Sims
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Notifications for scheduled texts: late (Send now / Don't send), SIM missing (Send from the other SIM), not sent
 * (Retry), and, when the user wants it, a quiet "sent". The message text is never shown on the lock screen.
 * Tapping opens Scheduled messages.
 */
@Singleton
class ScheduleNotices @Inject constructor(@ApplicationContext private val context: Context, private val contacts: ContactNames) {

    fun show(step: Step.Notice, notStored: Boolean = false) {
        val items = step.items
        val first = items.firstOrNull() ?: return
        val who = people(items)
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(first.dueAt))
        val ids = items.map { it.id }
        val (title, text) = when (step.kind) {
            NoticeKind.LATE_ASK -> context.getString(R.string.sched_late_title, who) to context.getString(R.string.sched_late_text, time)
            NoticeKind.SIM_MISSING -> context.getString(R.string.sched_sim_missing_title) to context.getString(R.string.sched_sim_missing_text, who)
            NoticeKind.NOT_SENT_NO_SERVICE -> context.getString(R.string.sched_not_sent_title, who) to
                context.getString(if (notStored) R.string.sched_not_sent_other else R.string.sched_not_sent_no_signal, time)
        }
        val builder = base(first.batchId, title, text, NotificationCompat.PRIORITY_HIGH)
        when (step.kind) {
            NoticeKind.LATE_ASK -> {
                builder.addAction(action(ScheduleActionReceiver.SEND_NOW, ids, R.string.sched_send_now, first.batchId))
                builder.addAction(action(ScheduleActionReceiver.DROP, ids, R.string.sched_dont_send, first.batchId))
            }
            NoticeKind.SIM_MISSING -> Sims.active(context).filter { it.subId != first.subId }.singleOrNull()?.let { other ->
                builder.addAction(action(ScheduleActionReceiver.OTHER_SIM, ids, R.string.sched_send_from_other, first.batchId, other.subId, other.slot + 1))
            }
            NoticeKind.NOT_SENT_NO_SERVICE -> builder.addAction(action(ScheduleActionReceiver.SEND_NOW, ids, R.string.sched_retry, first.batchId))
        }
        post(first.batchId, builder.build())
    }

    fun sent(item: ScheduledMessage, late: Boolean) {
        val title = context.getString(if (late) R.string.sched_sent_late_title else R.string.sched_sent_title)
        post(item.batchId + ":" + item.id, base(item.batchId, title, people(listOf(item)), NotificationCompat.PRIORITY_LOW).setSilent(true).build())
    }

    fun cancel(batchId: String) = reporting("ScheduleNotices.cancel") { NotificationManagerCompat.from(context).cancel(TAG, batchId.hashCode()) }

    private fun people(items: List<ScheduledMessage>): String =
        items.map { contacts.nameFor(it.address) ?: it.address }.distinct().joinToString(", ")

    private fun base(batchId: String, title: String, text: String, priority: Int): NotificationCompat.Builder {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.sched_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN_SCHEDULED, true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val public = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(context.getString(R.string.sched_channel)).build()
        return NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_message)
            .setCategory(Notification.CATEGORY_STATUS).setPriority(priority)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
            .setContentIntent(PendingIntent.getActivity(context, batchId.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true)
    }

    private fun action(what: String, ids: List<String>, label: Int, batchId: String, subId: Int? = null, slot: Int? = null): NotificationCompat.Action {
        val intent = Intent(context, ScheduleActionReceiver::class.java).setAction(what)
            .putExtra(ScheduleActionReceiver.IDS, ids.toTypedArray()).putExtra(ScheduleActionReceiver.BATCH, batchId)
        if (subId != null) intent.putExtra(ScheduleActionReceiver.SUB_ID, subId)
        val pending = PendingIntent.getBroadcast(context, (what + batchId).hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = if (slot != null) context.getString(label, slot) else context.getString(label)
        return NotificationCompat.Action.Builder(R.drawable.ic_stat_message, text, pending).setAuthenticationRequired(true).build()
    }

    @SuppressLint("MissingPermission") // areNotificationsEnabled() is false without POST_NOTIFICATIONS
    private fun post(key: String, notification: Notification) {
        val manager = NotificationManagerCompat.from(context)
        if (manager.areNotificationsEnabled()) reporting("ScheduleNotices.post") { manager.notify(TAG, key.hashCode(), notification) }
    }

    companion object {
        const val CHANNEL = "scheduled"
        const val TAG = "scheduled"
        const val EXTRA_OPEN_SCHEDULED = "com.mecres.smsorganizer.OPEN_SCHEDULED"
    }
}
