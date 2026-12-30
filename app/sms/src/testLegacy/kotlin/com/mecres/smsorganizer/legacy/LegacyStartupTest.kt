package com.mecres.smsorganizer.legacy

import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.ComposeActivity
import com.mecres.smsorganizer.MainActivity
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTelephony

/**
 * The app starts and onboarding works on Android 8.0, 8.1 and 9 (docs/legacy-android-8-9.md). Anything on the start-up
 * path that needs Android 10 (RoleManager and the like) fails here, because those classes are missing at SDK 26 to 28.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 27, 28])
class LegacyStartupTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @After fun reset() = ShadowTelephony.ShadowSms.setDefaultSmsPackage(null)

    private fun toPermissions() {
        compose.onNodeWithTag("get_started").assertIsDisplayed().performClick()
        // The community screens (29 Dec 2026); test phones are in the US.
        compose.onNodeWithTag("comm_next").assertIsDisplayed().performClick()
        compose.onNodeWithTag("comm_next").performClick()
        compose.onNodeWithTag("comm_continue").performClick()
        compose.onNodeWithTag("perm_title").assertIsDisplayed()
    }

    @Test fun firstStartShowsWelcomeThenPermissions() {
        toPermissions()
        compose.onNodeWithTag("row_default_sms").assertExists()
    }

    @Test fun defaultSmsRowOpensTheSystemsChangeSmsAppDialog() {
        toPermissions()
        compose.onNodeWithTag("allow_default_sms").performScrollTo().performClick()
        compose.waitForIdle()
        val started = shadowOf(compose.activity).nextStartedActivityForResult
        assertThat(started).isNotNull()
        assertThat(started.intent.action).isEqualTo(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
        assertThat(started.intent.getStringExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME)).isEqualTo(compose.activity.packageName)
    }

    @Test fun recreatingTheActivityKeepsTheStep() {
        toPermissions()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("perm_title").assertIsDisplayed()
    }
}

/** Other apps open New message through SENDTO; it must open on Android 8 and 9 and send nothing by itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 27, 28])
class LegacyComposeTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    @After fun reset() = ShadowTelephony.ShadowSms.setDefaultSmsPackage(null)

    private fun open() = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:+15550100?body=hello")).setClass(app, ComposeActivity::class.java)

    @Test fun opensAndSendsNothingWhenNotTheDefault() {
        ActivityScenario.launch<ComposeActivity>(open()).use { scenario ->
            compose.onNodeWithText("hello").assertExists()
            scenario.recreate()
            compose.waitForIdle()
            compose.onNodeWithTag("send").assertIsNotEnabled()
        }
        assertThat(shadowOf(SmsManager.getDefault()).lastSentMultipartTextMessageParams).isNull()
    }

    @Test fun opensWhenTheDefault() {
        ShadowTelephony.ShadowSms.setDefaultSmsPackage(app.packageName)
        ActivityScenario.launch<ComposeActivity>(open()).use {
            compose.onNodeWithText("hello").assertExists()
        }
        assertThat(shadowOf(SmsManager.getDefault()).lastSentMultipartTextMessageParams).isNull()
    }
}
