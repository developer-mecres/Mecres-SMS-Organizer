package com.mecres.smsorganizer.legacy

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.BuildConfig
import com.mecres.smsorganizer.notifications.OtpCopyReceiver
import com.mecres.smsorganizer.schedule.ScheduleAlarm
import com.mecres.smsorganizer.telephony.IngestPipelineEntry
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** Platform features that behave differently on Android 8 and 9 (docs/legacy-android-8-9.md). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 27, 28])
class LegacyPlatformTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun runsOnTheSdkItSays() {
        assertThat(Build.VERSION.SDK_INT).isIn(26..28)
    }

    // L-06: exact alarms need no permission before Android 12.
    @Test fun scheduledTextsAreAlwaysExactAndNeverAskForAlarmsAndReminders() {
        assertThat(ScheduleAlarm.canBeExact(app)).isTrue()
        assertThat(ScheduleAlarm.permissionIntent(app)).isNull()
    }

    @Test fun theScheduleAlarmIsSetExactlyAndCanBeCancelled() {
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        val at = System.currentTimeMillis() + 60 * 60_000L
        ScheduleAlarm.set(app, at)
        val next = alarms.nextScheduledAlarm!!
        assertThat(next.triggerAtTime).isEqualTo(at)
        assertThat(next.type).isEqualTo(AlarmManager.RTC_WAKEUP)
        ScheduleAlarm.set(app, null)
        assertThat(alarms.nextScheduledAlarm).isNull()
    }

    // L-04, L-05: channels exist from Android 8; no notification permission before 13.
    @Test fun anIncomingTextIsAnnouncedOnItsChannel() {
        val manager = app.getSystemService(NotificationManager::class.java)
        IngestPipelineEntry.onStored(app, 5L, "+15550100", "Lunch at one?", null)
        val n: Notification = shadowOf(manager).allNotifications.single()
        assertThat(n.channelId).isNotEmpty()
        assertThat(manager.getNotificationChannel(n.channelId)).isNotNull()
    }

    @Test fun aCodeGetsItsCopyActionAndStaysOffTheLockScreen() {
        val manager = app.getSystemService(NotificationManager::class.java)
        IngestPipelineEntry.onStored(app, 6L, "VM-HDFCBK", "482913 is your OTP", "482913")
        val n = shadowOf(manager).allNotifications.single()
        assertThat(n.actions).hasLength(1)
        assertThat(n.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        val public = n.publicVersion.extras
        assertThat(public.keySet().joinToString { "${public.get(it)}" }).doesNotContain("482913")
    }

    // L-15: Android before 13 shows no clipboard confirmation, so the app shows a toast.
    @Test fun copyingACodeConfirmsWithAToast() {
        OtpCopyReceiver().onReceive(app, Intent().putExtra(OtpCopyReceiver.EXTRA_CODE, "482913"))
        assertThat(app.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()).isEqualTo("482913")
        assertThat(ShadowToast.getTextOfLatestToast()).isNotNull()
    }
}

/** The build itself (L-19). Plain JUnit: no Android runtime needed. */
class LegacyBuildTest {
    @Test fun thisIsTheLegacyFlavorWithTheSamePackage() {
        assertThat(BuildConfig.FLAVOR).isEqualTo("legacy")
        assertThat(BuildConfig.APPLICATION_ID).isEqualTo("com.mecres.smsorganizer")
    }

    @Test fun itsVersionCodeIsOneBelowTheModernBuildsSoPlayGivesNewPhonesTheModernBuild() {
        val modern = java.io.File("../../version.properties").readLines().first { it.startsWith("code=") }.substringAfter("=").trim().toInt()
        assertThat(BuildConfig.VERSION_CODE).isEqualTo(modern - 1)
    }
}

/** The installed app says minSdk 26 (Robolectric reads the merged manifest). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LegacyManifestTest {
    @Test fun installsFromAndroid8() {
        val info = ApplicationProvider.getApplicationContext<Application>().applicationInfo
        assertThat(info.minSdkVersion).isEqualTo(26)
        assertThat(info.targetSdkVersion).isAtLeast(35)
    }
}
