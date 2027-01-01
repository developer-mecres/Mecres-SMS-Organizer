package com.mecres.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.google.common.truth.Truth.assertThat
import com.mecres.core.telemetry.FeedbackSurvey
import com.mecres.core.telemetry.SurveyProduct
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Nothing is sent over the network: post is replaced by a list. */
@RunWith(RobolectricTestRunner::class)
class FeedbackFormTest {
    @get:Rule val compose = createComposeRule()
    private val sent = mutableListOf<String>()
    private var shown by mutableStateOf(true)
    private var result: Boolean? = null

    private fun show() = compose.setContent {
        if (shown) FeedbackForm(
            SurveyProduct.SmsOrganizer, "1.0",
            FeedbackTexts("Mecres Product", "How?", "About?", FeedbackSurvey.CATEGORIES, "Your feedback", "", null, "Send"),
            onResult = { result = it }, os = "Android 15", post = { sent.add(it) }, io = Dispatchers.Unconfined, background = { it() },
        )
    }

    private fun close() {
        shown = false
        compose.waitForIdle()
    }

    @Test fun showsTheProductNameAndAllCategories() {
        show()
        compose.onNodeWithText("Mecres Product").assertExists()
        FeedbackSurvey.CATEGORIES.indices.forEach { compose.onNodeWithTag("category_$it").assertExists() }
    }

    @Test fun closingAfterAFaceSendsOnlyTheRating() {
        show()
        compose.onNodeWithTag("mood_1").performClick()
        assertThat(sent).isEmpty()
        close()
        assertThat(sent.single()).contains("Angry")
    }

    @Test fun closingWithoutAFaceSendsNothing() {
        show()
        close()
        assertThat(sent).isEmpty()
    }

    @Test fun submitSendsBothAndClosingAddsNothing() {
        show()
        compose.onNodeWithTag("mood_0").performClick()
        compose.onNodeWithTag("category_2").performClick()
        compose.onNodeWithTag("feedback_text").performScrollTo().performTextInput("more please")
        compose.onNodeWithTag("feedback_send").performScrollTo().performClick()
        compose.waitForIdle()
        close()
        assertThat(sent).hasSize(2)
        assertThat(sent[1]).contains("Happy")
        assertThat(sent[1]).contains("more please")
        assertThat(result).isTrue()
    }

    // An app can show its own topics and open the form with one chosen (SMS Organizer's "Suggest one", 29 Dec 2026).
    @Test fun aChosenTopicIsSentByItsOwnName() {
        compose.setContent {
            FeedbackForm(
                SurveyProduct.SmsOrganizer, "1.0",
                FeedbackTexts("Mecres Product", "How?", "About?", listOf("Broken", "New topic", "Other"), "Your feedback", "", null, "Send",
                    sentCategories = listOf("Something isn't working", FeedbackSurvey.NEW_CATEGORY, "Other")),
                onResult = { result = it }, os = "Android 15", post = { sent.add(it) }, io = Dispatchers.Unconfined, background = { it() },
                initialCategory = 1,
            )
        }
        compose.onNodeWithTag("feedback_text").performScrollTo().performTextInput("a category for rent")
        compose.onNodeWithTag("feedback_send").performScrollTo().performClick()
        compose.waitForIdle()
        assertThat(sent.single()).contains("\"${FeedbackSurvey.NEW_CATEGORY}\"")
    }

    @Test fun withoutAChosenTopicNoneIsSelected() {
        show()
        compose.onNodeWithTag("feedback_text").performScrollTo().performTextInput("hello")
        compose.onNodeWithTag("feedback_send").performScrollTo().performClick()
        compose.waitForIdle()
        assertThat(sent.single()).doesNotContain("survey_response_${FeedbackSurvey.Q_CATEGORY}")
    }
}
