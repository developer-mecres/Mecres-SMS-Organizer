package com.mecres.smsorganizer.notifications

import com.mecres.core.common.reporting
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mecres.smsorganizer.MainActivity
import com.mecres.smsorganizer.R
import com.mecres.smsorganizer.OrganizerWork
import com.mecres.smsorganizer.OtpCleanup
import com.mecres.smsorganizer.SettingsStore
import com.mecres.smsorganizer.otp.LockScreenText
import com.mecres.smsorganizer.otp.PublicText
import com.mecres.smsorganizer.telephony.ContactNames
import com.mecres.smsorganizer.telephony.InboxRepository
import com.mecres.smsorganizer.telephony.IngestPipelineEntry
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Announces stored incoming messages. */
@Singleton
class SmsNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: InboxRepository,
    private val contacts: ContactNames,
    private val settings: SettingsStore,
) {
    /** The conversation on screen, which is not notified. */
    @Volatile var visibleThreadId: Long? = null

    fun install() {
        IngestPipelineEntry.onStored = { _, providerId, address, body, otp ->
            // Scheduled first: it must not depend on notifications being allowed.
            if (otp != null) reporting("SmsNotifier.1") { OtpCleanup.schedule(context, providerId, otp, settings.settings.value.otpAutoDelete) }
            if (providerId > 0) OrganizerWork.read(context, newMessage = true)
            onStored(providerId, address, body, otp)
        }
    }

    @SuppressLint("MissingPermission") // areNotificationsEnabled() is false without POST_NOTIFICATIONS
    fun onStored(providerId: Long, address: String, body: String, otpCode: String?) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        val threadId = repo.threadIdOf(providerId) ?: 0L
        // A message that could not be stored has no row id; its text keeps notifications apart.
        val notificationId = if (providerId != 0L) providerId.toInt() else (address + body).hashCode()
        // A picture message may have no text, or not be downloaded yet.
        val text = body.ifEmpty { context.getString(if (repo.isAwaitingDownload(providerId)) R.string.mms_not_downloaded else R.string.msg_photo) }
        if (threadId != 0L && threadId == visibleThreadId) return
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.new_message), NotificationManager.IMPORTANCE_HIGH))
        val sender = contacts.nameFor(address) ?: address
        val open = Intent(context, MainActivity::class.java).putExtra(EXTRA_THREAD, threadId)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val builder = base().setContentTitle(sender).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(context, threadId.toInt(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true)
        // No settings screen yet, so this is the default (hide OTPs on the lock screen).
        when (val public = LockScreenText.publicVersion(otpCode != null, sender, settings.settings.value.lockScreenPreview)) {
            PublicText.ShowFull -> builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            is PublicText.CodeFrom -> builder.hidden(context.getString(R.string.otp_lock_hidden, public.sender))
            PublicText.NewMessage -> builder.hidden(context.getString(R.string.new_message))
        }
        if (otpCode != null) {
            val copy = Intent(context, OtpCopyReceiver::class.java).putExtra(OtpCopyReceiver.EXTRA_CODE, otpCode)
                .putExtra(OtpCopyReceiver.EXTRA_TAG, tag(threadId)).putExtra(OtpCopyReceiver.EXTRA_ID, notificationId)
            val pending = PendingIntent.getBroadcast(context, notificationId, copy, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_stat_message, context.getString(R.string.otp_copy), pending)
                    .setAuthenticationRequired(true).build(),
            )
        }
        manager.notify(tag(threadId), notificationId, builder.build())
    }

    fun cancelThread(threadId: Long) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag == tag(threadId) }.forEach { manager.cancel(it.tag, it.id) }
    }

    private fun base() = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_message)
        .setCategory(Notification.CATEGORY_MESSAGE)

    private fun NotificationCompat.Builder.hidden(title: String) =
        setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(base().setContentTitle(title).build())

    companion object {
        const val CHANNEL = "messages"
        const val EXTRA_THREAD = "com.mecres.smsorganizer.THREAD"
        fun tag(threadId: Long) = "thread:$threadId"
    }
}
