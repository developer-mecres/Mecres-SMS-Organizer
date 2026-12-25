package com.mecres.smsorganizer.messages

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.ContactNumber
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ContactPickerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun severalPeopleCanBeTickedAndDoneReturnsThem() {
        var done: List<String>? = null
        val all = listOf(ContactNumber("Asha", "111"), ContactNumber("Ben", "222"))
        compose.setContent { ContactPicker(all, listOf("111"), onDone = { done = it }, onCancel = {}) }
        compose.onNodeWithTag("pick_111").assertIsOn()
        compose.onNodeWithTag("pick_222").assertIsOff().performClick()
        compose.onNodeWithTag("picker_done").assertIsDisplayed().performClick()
        assertThat(done).containsExactly("111", "222").inOrder()
    }

    @Test fun removingAChipReportsTheNewText() {
        var to = "111,222,"
        compose.setContent { ComposeScreen(ComposeUiState(to = to), {}, { to = it }, {}, {}, {}, {}) }
        compose.onNodeWithTag("to_chip_111").performClick()
        assertThat(to).isEqualTo("222,")
    }
}
