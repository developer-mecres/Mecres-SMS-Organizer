package com.mecres.smsorganizer

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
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

    @Test fun whereAYesIsNeededShareAndNotNowAreEquallyProminentAndNothingIsChosen() {
        val choices = mutableListOf<Boolean>()
        onboarding(askFirst = true) { choices += it }
        compose.onNodeWithTag("sample_comm_p2_example_before").assertDoesNotExist()
        compose.onNodeWithTag("comm_next").performClick()
        compose.onNodeWithTag("sample_comm_p2_example_after").assertIsDisplayed()
        compose.onNodeWithTag("comm_next").performClick()
        val share = compose.onNodeWithTag("comm_share").assertIsDisplayed().getBoundsInRoot()
        val notNow = compose.onNodeWithTag("comm_not_now").assertIsDisplayed().getBoundsInRoot()
        assertThat(share.right - share.left).isEqualTo(notNow.right - notNow.left)
        assertThat(share.bottom - share.top).isEqualTo(notNow.bottom - notNow.top)
        assertThat(choices).isEmpty()
        compose.onNodeWithTag("comm_not_now").performClick()
        assertThat(choices).containsExactly(false)
    }

    @Test fun elsewhereTheNoticeOffersTurnOffJustAsProminently() {
        val choices = mutableListOf<Boolean>()
        onboarding(askFirst = false) { choices += it }
        toLastPage()
        compose.onNodeWithTag("comm_share").assertDoesNotExist()
        compose.onNodeWithTag("comm_turn_off").assertIsDisplayed().performClick()
        assertThat(choices).containsExactly(false)
    }

    @Test fun theExampleInTheOnboardingIsWhatTheMaskerReallySends() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val before = ctx.getString(R.string.comm_p2_example_before)
        val after = ctx.getString(R.string.comm_p2_example_after).removePrefix("HDFCBK: ")
        assertThat(com.mecres.smsorganizer.parse.community.TemplateMasker.mask(before)).isEqualTo(after)
    }
}
