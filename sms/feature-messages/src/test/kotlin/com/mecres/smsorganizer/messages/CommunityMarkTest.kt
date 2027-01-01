package com.mecres.smsorganizer.messages

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.google.common.truth.Truth.assertThat
import com.mecres.core.designsystem.MecresTheme
import com.mecres.smsorganizer.model.CategoryOrigin
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.ConversationMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The handshake mark (Arif, 29 Dec 2026): grey for a community suggestion, teal with an up arrow for what the
 * user shared, nothing otherwise. Tests use the key names as text (no app resources in this module).
 */
@RunWith(RobolectricTestRunner::class)
class CommunityMarkTest {
    @get:Rule val compose = createComposeRule()

    private val conversation = Conversation(
        3, "VM-HDFCBK", "HDFCBK",
        listOf(ConversationMessage(2, "Rs.500 debited from A/c XX1234", 2_000, incoming = true, unread = false, isScam = false)),
    )

    private fun description(tag: String) =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)

    @Test fun noOriginShowsNoMark() {
        compose.setContent { MecresTheme(dark = false) { CommunityMark(CategoryOrigin.NONE) } }
        compose.onNodeWithTag("mark_none").assertDoesNotExist()
    }

    @Test fun aCommunitySuggestionSaysWhereItCameFrom() {
        compose.setContent { MecresTheme(dark = false) { CommunityMark(CategoryOrigin.COMMUNITY) } }
        compose.onNodeWithTag("mark_community").assertIsDisplayed()
        assertThat(description("mark_community")).containsExactly("mark_from_community")
    }

    @Test fun whatTheUserSharedSaysSo() {
        compose.setContent { MecresTheme(dark = false) { CommunityMark(CategoryOrigin.SHARED) } }
        compose.onNodeWithTag("mark_shared").assertIsDisplayed()
        assertThat(description("mark_shared")).containsExactly("mark_you_shared")
    }

    @Test fun aDecorativeMarkIsShownButNotReadTwice() {
        compose.setContent { MecresTheme(dark = false) { CommunityMark(CategoryOrigin.SHARED, decorative = true) } }
        compose.onNodeWithTag("mark_shared", useUnmergedTree = true).assertExists()
        assertThat(description("mark_shared")).isNull()
    }

    @Test fun tealIsDarkOnLightAndLightOnDarkAndGreyFollowsTheTheme() {
        var light = Color.Unspecified; var dark = Color.Unspecified
        var greyLight = Color.Unspecified; var greyDark = Color.Unspecified
        var inkLight = Color.Unspecified; var inkDark = Color.Unspecified
        compose.setContent {
            MecresTheme(dark = false) {
                light = communityMarkColor(CategoryOrigin.SHARED); greyLight = communityMarkColor(CategoryOrigin.COMMUNITY)
                inkLight = MaterialTheme.colorScheme.onSurfaceVariant
            }
            MecresTheme(dark = true) {
                dark = communityMarkColor(CategoryOrigin.SHARED); greyDark = communityMarkColor(CategoryOrigin.COMMUNITY)
                inkDark = MaterialTheme.colorScheme.onSurfaceVariant
            }
        }
        compose.waitForIdle()
        assertThat(light).isEqualTo(Color(0xFF0F6E56))
        assertThat(dark).isEqualTo(Color(0xFF5DCAA5))
        // Grey is the theme's secondary ink, so the two states never look alike in either theme.
        assertThat(greyLight).isEqualTo(inkLight)
        assertThat(greyDark).isEqualTo(inkDark)
        assertThat(greyLight).isNotEqualTo(light)
        assertThat(greyDark).isNotEqualTo(dark)
    }

    @Test fun theCategoryLabelCarriesTheMarkAndReadsItOnce() {
        compose.setContent {
            MecresTheme(dark = false) { ConversationScreen(conversation, category = Category.TRANSACTIONS, categoryOrigin = CategoryOrigin.COMMUNITY, onChangeCategory = {}) }
        }
        compose.onNodeWithTag("mark_community", useUnmergedTree = true).assertExists()
        val spoken = compose.onNodeWithTag("category_label").fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        assertThat(spoken.joinToString(" ").split("mark_from_community").size - 1).isEqualTo(1)
    }

    @Test fun theLabelHasNoMarkForTheUsersOwnUnsharedChoice() {
        compose.setContent {
            MecresTheme(dark = false) { ConversationScreen(conversation, category = Category.TRANSACTIONS, categoryOrigin = CategoryOrigin.NONE, onChangeCategory = {}) }
        }
        compose.onNodeWithTag("category_label").assertIsDisplayed()
        compose.onNodeWithTag("mark_community", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("mark_shared", useUnmergedTree = true).assertDoesNotExist()
    }
}
