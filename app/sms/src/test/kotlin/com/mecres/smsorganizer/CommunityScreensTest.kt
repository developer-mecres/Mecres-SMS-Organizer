package com.mecres.smsorganizer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.model.Category
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The change-category picker and the community onboarding (Arif, 29 Dec 2026). */
@RunWith(RobolectricTestRunner::class)
class CommunityScreensTest {
    @get:Rule val compose = createComposeRule()
    private val strings = ResourceStrings(ApplicationProvider.getApplicationContext())

    private fun dialog(current: Category = Category.PROMOTIONS, shares: Boolean = true, onMove: (Category, Boolean) -> Unit = { _, _ -> }) =
        compose.setContent { CompositionLocalProvider(LocalStrings provides strings) { MessageCategoryDialog("HDFCBK", current, shares, onMove, onDismiss = {}) } }

    @Test fun pickerTicksTheCurrentCategoryAndMovesOnlyOnAChange() {
        var moved: Pair<Category, Boolean>? = null
        dialog { c, all -> moved = c to all }
        compose.onNodeWithTag("cat_move").assertIsNotEnabled()
        compose.onNodeWithTag("cat_transactions").performClick()
        compose.onNodeWithTag("cat_move").assertIsEnabled().performClick()
        assertThat(moved).isEqualTo(Category.TRANSACTIONS to false)
    }

    @Test fun allFromSenderIsOffUntilTicked() {
        var moved: Pair<Category, Boolean>? = null
        dialog { c, all -> moved = c to all }
        compose.onNodeWithTag("cat_services").performClick()
        compose.onNodeWithTag("cat_all_from_sender").performScrollTo().performClick()
        compose.onNodeWithTag("cat_move").performClick()
        assertThat(moved).isEqualTo(Category.SERVICES to true)
    }

    @Test fun everyCategoryIsOfferedAndTheShareLineOnlyWhenSharing() {
        dialog(shares = false)
        for (c in MOVABLE) compose.onNodeWithTag("cat_${c.name.lowercase()}").assertExists()
        compose.onNodeWithTag("cat_note_shared").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w320dp-h480dp") fun moveStaysVisibleOnASmallScreen() {
        dialog()
        compose.onNodeWithTag("cat_move").assertIsDisplayed()
    }

    private fun onboarding(askFirst: Boolean, onChoice: (Boolean) -> Unit) =
        compose.setContent { CompositionLocalProvider(LocalStrings provides strings) { CommunityOnboarding(askFirst, onChoice, onPrivacyPolicy = {}) } }

    private fun toLastPage() = repeat(2) { compose.onNodeWithTag("comm_next").performClick() }

    @Test fun whereAYesIsNeededTheSwitchStartsOff() {
        val choices = mutableListOf<Boolean>()
        onboarding(askFirst = true) { choices += it }
        toLastPage()
        compose.onNodeWithTag("comm_toggle").assertIsOff()
        assertThat(choices).isEmpty()
        compose.onNodeWithTag("comm_continue").assertIsDisplayed().performClick()
        assertThat(choices).containsExactly(false)
    }

    @Test fun whereAYesIsNeededTurningTheSwitchOnShares() {
        val choices = mutableListOf<Boolean>()
        onboarding(askFirst = true) { choices += it }
        toLastPage()
        compose.onNodeWithTag("comm_toggle").performClick().assertIsOn()
        compose.onNodeWithTag("comm_continue").performClick()
        assertThat(choices).containsExactly(true)
    }

    @Test fun elsewhereTheSwitchStartsOnAndCanBeTurnedOff() {
        val choices = mutableListOf<Boolean>()
        onboarding(askFirst = false) { choices += it }
        toLastPage()
        compose.onNodeWithTag("comm_toggle").assertIsOn().performClick().assertIsOff()
        compose.onNodeWithTag("comm_continue").performClick()
        assertThat(choices).containsExactly(false)
    }

    @Test @Config(qualifiers = "w320dp-h480dp") fun continueStaysVisibleOnASmallScreen() {
        onboarding(askFirst = true) {}
        compose.onNodeWithTag("comm_next").assertIsDisplayed()
        toLastPage()
        compose.onNodeWithTag("comm_continue").assertIsDisplayed()
    }

    @Test fun whichRegionsStartWithSharingOff() {
        val off = { r: String? -> com.mecres.smsorganizer.parse.community.CommunityJurisdiction.of(r).askFirst }
        for (r in listOf("DE", "FR", "GB", "CH", "CA", "CN", null, "")) assertThat(off(r)).isTrue()
        for (r in listOf("US", "IN", "BR", "AU", "NG")) assertThat(off(r)).isFalse()
    }
}
