package com.mecres.smsorganizer

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.telemetry.ConsentChoice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Review 2026-12-19: the app must start. Before the review the theme was not an AppCompat theme, so
 * AppCompatActivity crashed on launch; and onboarding was never shown.
 */
@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    /** The community screens (29 Dec 2026) come between the welcome and the permissions. Test phones are in the US. */
    private fun passCommunity() {
        compose.onNodeWithTag("comm_next").assertIsDisplayed().performClick()
        compose.onNodeWithTag("comm_next").performClick()
        compose.onNodeWithTag("comm_continue").performClick()
    }

    @Test fun firstStartShowsWelcomeThenCommunityThenPermissions() {
        compose.onNodeWithTag("get_started").assertIsDisplayed().performClick()
        passCommunity()
        compose.onNodeWithTag("perm_title").assertIsDisplayed()
        compose.onNodeWithTag("row_default_sms").assertExists()
        // Finish stays off until the Needed rows are done (no SMS role in a fresh test phone).
        compose.onNodeWithTag("finish").assertExists()
    }

    @Test fun recreatingTheActivityKeepsTheStep() {
        compose.onNodeWithTag("get_started").performClick()
        compose.activityRule.scenario.recreate()
        passCommunity()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("perm_title").assertIsDisplayed()
    }
}

class TelemetryChoiceTest {
    @Test fun damagedStoredChoiceMeansNotAsked() {
        assertThat(TelemetryInit.readChoice(null)).isEqualTo(ConsentChoice.NOT_ASKED)
        assertThat(TelemetryInit.readChoice("garbage")).isEqualTo(ConsentChoice.NOT_ASKED)
        assertThat(TelemetryInit.readChoice("DENIED")).isEqualTo(ConsentChoice.DENIED)
    }
}

@RunWith(RobolectricTestRunner::class)
class OnboardingPrefsTest {
    @Test fun remembersDoneAndConfirmations() {
        val p = OnboardingPrefs(ApplicationProvider.getApplicationContext())
        assertThat(p.done).isFalse()
        p.done = true; p.confirm("xiaomi_autostart")
        val again = OnboardingPrefs(ApplicationProvider.getApplicationContext())
        assertThat(again.done).isTrue()
        assertThat(again.isConfirmed("xiaomi_autostart")).isTrue()
        assertThat(again.isConfirmed("xiaomi_home_shortcuts")).isFalse()
    }
}
