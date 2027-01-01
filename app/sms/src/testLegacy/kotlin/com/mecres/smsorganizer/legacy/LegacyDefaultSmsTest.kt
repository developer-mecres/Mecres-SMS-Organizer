package com.mecres.smsorganizer.legacy

import android.Manifest
import android.app.Application
import android.app.role.RoleManager
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.PermissionId
import com.mecres.smsorganizer.onboarding.AndroidPermissionChecker
import com.mecres.smsorganizer.onboarding.SystemIntents
import com.mecres.smsorganizer.onboarding.SystemRequest
import com.mecres.smsorganizer.telephony.DefaultSmsRole
import com.mecres.smsorganizer.telephony.LegacyDefaultSms
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTelephony

/**
 * docs/legacy-android-8-9.md, L-01 and L-02: Android 8 and 9 have no RoleManager. The robolectric runtimes for SDK 26
 * to 28 do not have the class either, so a call to it here fails exactly as it would crash a real Android 8 or 9 phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 27, 28])
class LegacyDefaultSmsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val checker = AndroidPermissionChecker(app)

    @Before @After fun noDefaultApp() = ShadowTelephony.ShadowSms.setDefaultSmsPackage(null)

    private fun becomeDefault(pkg: String = app.packageName) = ShadowTelephony.ShadowSms.setDefaultSmsPackage(pkg)

    @Test fun aFreshPhoneHasNotMadeUsTheDefault() {
        assertThat(DefaultSmsRole.isHeld(app)).isFalse()
        assertThat(LegacyDefaultSms.isDefault(app)).isFalse()
        assertThat(checker.isGranted(PermissionId.DEFAULT_SMS)).isFalse()
    }

    @Test fun becomingTheDefaultIsSeenEverywhere() {
        becomeDefault()
        assertThat(DefaultSmsRole.isHeld(app)).isTrue()
        assertThat(checker.isGranted(PermissionId.DEFAULT_SMS)).isTrue()
        assertThat(DefaultSmsRole.canRead(app)).isTrue()
    }

    @Test fun anotherSmsAppBeingTheDefaultIsNotUs() {
        becomeDefault("com.android.messaging")
        assertThat(DefaultSmsRole.isHeld(app)).isFalse()
        assertThat(checker.isGranted(PermissionId.DEFAULT_SMS)).isFalse()
    }

    @Test fun losingTheDefaultIsSeenAtTheNextCheck() {
        becomeDefault()
        assertThat(DefaultSmsRole.isHeld(app)).isTrue()
        becomeDefault("com.android.messaging")
        assertThat(DefaultSmsRole.isHeld(app)).isFalse()
        assertThat(checker.isGranted(PermissionId.DEFAULT_SMS)).isFalse()
    }

    @Test fun bothChecksAlwaysAgree() {
        for (pkg in listOf(null, "com.android.messaging", app.packageName, "")) {
            ShadowTelephony.ShadowSms.setDefaultSmsPackage(pkg)
            assertThat(checker.isGranted(PermissionId.DEFAULT_SMS)).isEqualTo(DefaultSmsRole.isHeld(app))
        }
    }

    @Test fun readingWithoutBeingTheDefaultNeedsTheReadPermission() {
        assertThat(DefaultSmsRole.canRead(app)).isFalse()
        shadowOf(app).grantPermissions(Manifest.permission.READ_SMS)
        assertThat(DefaultSmsRole.canRead(app)).isTrue()
        assertThat(DefaultSmsRole.isHeld(app)).isFalse() // reading never allows sending
    }

    @Test fun askingOpensTheSystemsChangeSmsAppDialogForThisApp() {
        val fromTelephony = DefaultSmsRole.requestIntent(app)!!
        val fromOnboarding = SystemIntents.forRequest(app, SystemRequest.SmsRole)!!
        for (intent in listOf(fromTelephony, fromOnboarding)) {
            assertThat(intent.action).isEqualTo(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
            assertThat(intent.getStringExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME)).isEqualTo(app.packageName)
            assertThat(intent.component).isNull() // the system picks its own dialog
        }
    }

    @Test fun askingAgainWhenAlreadyTheDefaultIsHarmless() {
        becomeDefault()
        assertThat(DefaultSmsRole.requestIntent(app)!!.action).isEqualTo(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
    }

    @Test fun notificationsNeedNoRuntimePermissionBeforeAndroid13() {
        assertThat(checker.isGranted(PermissionId.NOTIFICATIONS)).isTrue()
    }

    @Test fun theRuntimePermissionsAskedForStayTheSame() {
        assertThat(SystemIntents.runtimePermission(SystemRequest.Contacts)).isEqualTo(Manifest.permission.READ_CONTACTS)
        assertThat(SystemIntents.runtimePermission(SystemRequest.Phone)).isEqualTo(Manifest.permission.READ_PHONE_STATE)
        assertThat(SystemIntents.forRequest(app, SystemRequest.OverlaySettings)).isNotNull()
        assertThat(SystemIntents.forRequest(app, SystemRequest.BatteryOptimizationList)).isNotNull()
    }
}

/** On Android 10+ the legacy build takes the modern path: the role decides, and the legacy setting alone does not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, Config.NEWEST_SDK])
class LegacyBuildOnAndroid10AndLaterTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val roles get() = shadowOf(app.getSystemService(RoleManager::class.java))

    @After fun reset() = ShadowTelephony.ShadowSms.setDefaultSmsPackage(null)

    @Test fun theRoleDecides() {
        ShadowTelephony.ShadowSms.setDefaultSmsPackage(app.packageName)
        assertThat(DefaultSmsRole.isHeld(app)).isFalse()
        roles.addHeldRole(RoleManager.ROLE_SMS)
        assertThat(DefaultSmsRole.isHeld(app)).isTrue()
        assertThat(AndroidPermissionChecker(app).isGranted(PermissionId.DEFAULT_SMS)).isTrue()
    }

    @Test fun askingUsesTheRoleRequest() {
        assertThat(DefaultSmsRole.requestIntent(app)?.action).isNotEqualTo(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
        assertThat(SystemIntents.forRequest(app, SystemRequest.SmsRole)?.action).isNotEqualTo(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
    }
}
