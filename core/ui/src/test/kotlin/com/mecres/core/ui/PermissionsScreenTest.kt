package com.mecres.core.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PermissionsScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun row(id: String, needed: Boolean, state: PermissionRowState) =
        PermissionRowUi(id = id, title = "Title $id", description = "Why $id", needed = needed, state = state)

    @Test fun showsNeededAndOptionalGroups() {
        compose.setContent {
            PermissionsScreen(
                rows = listOf(row("sms", true, PermissionRowState.Allow), row("battery", false, PermissionRowState.Allow)),
                onAllow = {}, onConfirmTurnedOn = {}, onFinish = {},
            )
        }
        compose.onNodeWithTag("group_needed").assertExists()
        compose.onNodeWithTag("group_optional").assertExists()
        compose.onNodeWithTag("row_sms").assertExists()
        compose.onNodeWithTag("row_battery").assertExists()
    }

    @Test fun finishIsDisabledUntilNeededRowsAreDone() {
        compose.setContent {
            PermissionsScreen(listOf(row("sms", true, PermissionRowState.Allow)), {}, {}, {})
        }
        compose.onNodeWithTag("finish").assertIsNotEnabled()
    }

    @Test fun finishIsEnabledWhenNeededRowsAreDoneEvenIfOptionalAreNot() {
        compose.setContent {
            PermissionsScreen(listOf(row("sms", true, PermissionRowState.Done), row("phone", false, PermissionRowState.Allow)), {}, {}, {})
        }
        compose.onNodeWithTag("finish").assertIsEnabled()
    }

    @Test fun allowCallsBackWithTheRowId() {
        var allowed: String? = null
        compose.setContent { PermissionsScreen(listOf(row("contacts", true, PermissionRowState.Allow)), { allowed = it }, {}, {}) }
        compose.onNodeWithTag("allow_contacts").performClick()
        assertThat(allowed).isEqualTo("contacts")
    }

    @Test fun doneRowShowsTickAndNoAllowButton() {
        compose.setContent { PermissionsScreen(listOf(row("contacts", true, PermissionRowState.Done)), {}, {}, {}) }
        compose.onNodeWithTag("done_contacts").assertExists()
        compose.onNodeWithTag("allow_contacts").assertDoesNotExist()
    }

    @Test fun selfConfirmRowsOfferIveTurnedItOn() {
        var confirmed: String? = null
        compose.setContent {
            PermissionsScreen(listOf(row("xiaomi_autostart", false, PermissionRowState.ConfirmTurnedOn)), {}, { confirmed = it }, {})
        }
        compose.onNodeWithTag("confirm_xiaomi_autostart").performClick()
        assertThat(confirmed).isEqualTo("xiaomi_autostart")
    }
}
