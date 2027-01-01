package com.mecres.smsorganizer

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.mecres.core.common.Money
import com.mecres.smsorganizer.finance.Cadence
import com.mecres.smsorganizer.finance.Subscription
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h480dp", fontScale = 1.5f)
class SubscriptionScreensTest {
    @get:Rule val compose = createComposeRule()

    private fun sub(sure: Boolean) = Subscription("n:x|USD", "Netflix", Money(1549, "USD"), Cadence.MONTHLY, 21000, sure, emptyList(), emptyList())

    @Test fun cardOpensTheList() {
        var opened = 0
        compose.setContent { SubscriptionsCard(listOf(sub(true))) { opened++ } }
        compose.onNodeWithTag("subs_card").performClick()
        assertEquals(1, opened)
    }

    @Test fun anUnsureOneAsksAndBothAnswersStayInViewOnASmallScreen() {
        var confirmed: String? = null
        var ignored: String? = null
        var back = 0
        compose.setContent { SubscriptionDetail(sub(false), true, SubscriptionActions(ignore = { ignored = it }, confirm = { confirmed = it }), { back++ }) }
        compose.onNodeWithTag("sub_confirm").assertIsDisplayed().performClick()
        compose.onNodeWithTag("sub_ignore").assertIsDisplayed().performClick()
        assertEquals("n:x|USD", confirmed)
        assertEquals("n:x|USD", ignored)
        assertEquals(1, back)
    }

    @Test fun theReminderSwitchTurnsOff() {
        var on: Boolean? = null
        compose.setContent { SubscriptionDetail(sub(true), true, SubscriptionActions(setReminder = { _, v -> on = v }), {}) }
        compose.onNodeWithTag("sub_remind").performClick()
        assertEquals(false, on)
        compose.onNodeWithTag("sub_ignore").assertIsDisplayed()
    }

    @Test fun answersAreKept() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val before = SubscriptionStore.version.value
        SubscriptionStore.setReminder(context, "k", false)
        SubscriptionStore.ignore(context, "k")
        val prefs = context.getSharedPreferences("subscriptions", Context.MODE_PRIVATE)
        assertEquals(setOf("k"), prefs.getStringSet("reminders_off", null))
        assertEquals(setOf("k"), prefs.getStringSet("ignored", null))
        assertEquals(before + 2, SubscriptionStore.version.value)
    }
}
