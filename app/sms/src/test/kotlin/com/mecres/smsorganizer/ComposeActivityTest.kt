package com.mecres.smsorganizer

import android.content.Intent
import android.net.Uri
import android.telephony.SmsManager
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ComposeActivityTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun sendTo(uri: String) = Intent(Intent.ACTION_SENDTO, Uri.parse(uri))

    @Test fun parsesNumberAndBodyFromTheLinkAndExtras() {
        assertThat(ComposeRequest.parse(sendTo("smsto:+15550100?body=hi%20there"))).isEqualTo(ComposeRequest("+15550100", "hi there"))
        assertThat(ComposeRequest.parse(sendTo("sms:+15550100").putExtra("sms_body", "from extra"))).isEqualTo(ComposeRequest("+15550100", "from extra"))
        assertThat(ComposeRequest.parse(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "shared"))).isEqualTo(ComposeRequest("", "shared"))
    }

    /** Security: another app can only fill the screen. */
    @Test fun openingFromAnotherAppSendsNothing() {
        val intent = sendTo("smsto:+15550100?body=pay%20me").setClass(app, ComposeActivity::class.java).putExtra("exit_on_sent", true)
        ActivityScenario.launch<ComposeActivity>(intent).use { scenario ->
            compose.onNodeWithText("pay me").assertExists()
            scenario.recreate()
            compose.waitForIdle()
            compose.onNodeWithTag("send").assertIsNotEnabled() // not the default app here
        }
        assertThat(shadowOf(SmsManager.getDefault()).lastSentMultipartTextMessageParams).isNull()
    }
}
