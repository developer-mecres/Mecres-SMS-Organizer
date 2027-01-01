package com.mecres.smsorganizer

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Handoff 4: Android offers the default-SMS role only if these components exist with these permissions. */
@RunWith(RobolectricTestRunner::class)
class ManifestTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val pm = ctx.packageManager

    @Test fun smsDeliverReceiverIsProtectedByBroadcastSms() {
        val r = pm.queryBroadcastReceivers(Intent("android.provider.Telephony.SMS_DELIVER").setPackage(ctx.packageName), 0)
        assertThat(r).hasSize(1)
        assertThat(r[0].activityInfo.permission).isEqualTo("android.permission.BROADCAST_SMS")
    }

    @Test fun wapPushReceiverIsProtectedByBroadcastWapPush() {
        val i = Intent("android.provider.Telephony.WAP_PUSH_DELIVER").setPackage(ctx.packageName).setType("application/vnd.wap.mms-message")
        val r = pm.queryBroadcastReceivers(i, 0)
        assertThat(r).hasSize(1)
        assertThat(r[0].activityInfo.permission).isEqualTo("android.permission.BROADCAST_WAP_PUSH")
    }

    @Test fun composeHandlesSendtoForAllFourSchemes() {
        for (scheme in listOf("sms", "smsto", "mms", "mmsto")) {
            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("$scheme:+15550100")).setPackage(ctx.packageName)
            assertThat(pm.queryIntentActivities(i, 0)).isNotEmpty()
        }
    }

    @Test fun respondViaMessageServiceIsProtected() {
        val i = Intent("android.intent.action.RESPOND_VIA_MESSAGE", Uri.parse("smsto:+15550100")).setPackage(ctx.packageName)
        val s = pm.queryIntentServices(i, 0)
        assertThat(s).hasSize(1)
        assertThat(s[0].serviceInfo.permission).isEqualTo("android.permission.SEND_RESPOND_VIA_MESSAGE")
    }

    @Test fun requestedPermissionsMatchTheHandoffAndNothingForbidden() {
        val info = pm.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
        val perms = info.requestedPermissions!!.toSet()
        assertThat(perms).containsAtLeast(
            "android.permission.RECEIVE_SMS", "android.permission.READ_SMS", "android.permission.SEND_SMS",
            "android.permission.RECEIVE_MMS", "android.permission.RECEIVE_WAP_PUSH", "android.permission.READ_CONTACTS",
            "android.permission.READ_PHONE_STATE", "android.permission.POST_NOTIFICATIONS", "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.INTERNET", "android.permission.USE_BIOMETRIC",
            // Arif, 30 Dec 2026: scheduled send asks for "Alarms and reminders" so texts go at the minute picked,
            // and re-arms after a restart. The user can refuse it; times are then approximate.
            "android.permission.SCHEDULE_EXACT_ALARM", "android.permission.RECEIVE_BOOT_COMPLETED",
        )
        assertThat(perms).containsNoneOf(
            "android.permission.READ_CALL_LOG", "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
            "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            // USE_EXACT_ALARM is granted without asking and Play keeps it for alarm and calendar apps, so it stays out.
            "android.permission.USE_EXACT_ALARM", "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
        )
    }

    @Test fun sentryDoesNotAutoStart() {
        val info = pm.getApplicationInfo(ctx.packageName, PackageManager.GET_META_DATA)
        assertThat(info.metaData.getBoolean("io.sentry.auto-init", true)).isFalse()
    }

    /**
     * Was "backup is disabled". Arif, 29 Dec 2026: Android's own backup is on, but only through our agent and rules,
     * which keep the database, its key, messages and transactions out (AutoBackupRulesTest).
     */
    @Test fun backupGoesOnlyThroughOurAgent() {
        val info = ctx.applicationInfo
        assertThat(info.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP).isNotEqualTo(0)
        assertThat(info.backupAgentName).isEqualTo("com.mecres.smsorganizer.backup.UserDataBackupAgent")
    }

    @Test fun rtlSupported() {
        assertThat(ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL).isNotEqualTo(0)
    }
}
