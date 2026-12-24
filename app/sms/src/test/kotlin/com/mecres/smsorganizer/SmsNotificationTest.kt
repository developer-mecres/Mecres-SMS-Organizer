package com.mecres.smsorganizer

import android.app.Notification
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.notifications.OtpCopyReceiver
import com.mecres.smsorganizer.notifications.SmsNotifier
import com.mecres.smsorganizer.telephony.IngestPipelineEntry
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SmsNotificationTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val manager = app.getSystemService(NotificationManager::class.java)

    @Before fun allowNotifications() {
        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
    }

    private fun arrive(body: String, otp: String?): Notification {
        // The hook Application.onCreate installed, exactly as the receiver calls it.
        IngestPipelineEntry.onStored(app, 5L, "+15550100", body, otp)
        return shadowOf(manager).allNotifications.single()
    }

    @Test fun plainMessageIsAnnouncedWithoutCopyAction() {
        val n = arrive("Lunch at one?", null)
        assertThat(n.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("+15550100")
        assertThat(n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()).isEqualTo("Lunch at one?")
        assertThat(n.actions.orEmpty()).isEmpty()
    }

    @Test fun otpHasCopyActionAndAPublicVersionWithoutTheCode() {
        val n = arrive("123456 is your OTP", "123456")
        assertThat(n.actions).hasLength(1)
        assertThat(n.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        val public = n.publicVersion.extras
        assertThat(public.keySet().joinToString { "${public.get(it)}" }).doesNotContain("123456")
    }

    @Test fun cancelThreadRemovesItsNotification() {
        arrive("hi", null)
        SmsNotifier(app, InboxFakes.repo(app), InboxFakes.contacts(app), SettingsStore(app)).cancelThread(0L)
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test fun copyReceiverPutsTheCodeOnTheClipboardAsSensitive() {
        OtpCopyReceiver().onReceive(app, Intent().putExtra(OtpCopyReceiver.EXTRA_CODE, "123456"))
        val clip = app.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertThat(clip.getItemAt(0).text.toString()).isEqualTo("123456")
        assertThat(clip.description.extras.getBoolean("android.content.extra.IS_SENSITIVE")).isTrue()
    }

    @Test fun copyReceiverIsNotExported() {
        val info = app.packageManager.getReceiverInfo(android.content.ComponentName(app, OtpCopyReceiver::class.java), 0)
        assertThat(info.exported).isFalse()
    }
}

private object InboxFakes {
    fun contacts(c: Context) = com.mecres.smsorganizer.telephony.ContactNames(c)
    fun repo(c: Context) = com.mecres.smsorganizer.telephony.InboxRepository(c, com.mecres.smsorganizer.telephony.MessageSorter(c), contacts(c))
}
