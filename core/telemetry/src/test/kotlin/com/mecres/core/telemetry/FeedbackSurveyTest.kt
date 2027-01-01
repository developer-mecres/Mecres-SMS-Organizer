package com.mecres.core.telemetry

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FeedbackSurveyTest {
    private val p = SurveyProduct.SmsOrganizer
    private fun submit(mood: Int, category: Int, text: String) = FeedbackSurvey.submit(p, mood, category, text, "1.0", "Android 15", "fb-1")

    @Test fun `submit with a face sends feedback and a rating with category and message`() {
        val b = submit(0, 2, " Nice \"app\"\nthanks ")
        assertThat(b).hasSize(2)
        assertThat(b[0]).contains(p.feedbackSurvey)
        assertThat(b[1]).contains(p.ratingSurvey)
        assertThat(b[1]).contains("\"\$survey_response_${FeedbackSurvey.Q_RATING}\":\"Happy\"")
        b.forEach {
            assertThat(it).contains("\"\$survey_response_${FeedbackSurvey.Q_CATEGORY}\":\"Feature request\"")
            assertThat(it).contains("\"\$survey_response_${FeedbackSurvey.Q_MESSAGE}\":\"Nice \\\"app\\\"\\nthanks\"")
        }
    }

    @Test fun `without a face only feedback, without text nothing`() {
        assertThat(submit(-1, -1, "hi").single()).contains(p.feedbackSurvey)
        assertThat(submit(-1, -1, "hi").single()).doesNotContain("\$survey_response_${FeedbackSurvey.Q_CATEGORY}")
        assertThat(submit(0, 0, "  ")).isEmpty()
    }

    @Test fun `closing sends the rating alone`() {
        val b = FeedbackSurvey.ratingOnly(p, 1, "1.0", "Android 15", "x")!!
        assertThat(b).contains("\"Angry\"")
        assertThat(b).doesNotContain("\$survey_response_${FeedbackSurvey.Q_MESSAGE}")
        assertThat(b).doesNotContain("\$survey_response_${FeedbackSurvey.Q_CATEGORY}")
        assertThat(FeedbackSurvey.ratingOnly(p, -1, "1.0", "Android 15", "x")).isNull()
    }

    @Test fun `every response has versions and no person profile, geoip or email`() {
        (submit(0, 5, "hi") + FeedbackSurvey.ratingOnly(p, 0, "1.0", "Android 15", "x")!!).forEach {
            assertThat(it).contains("\"app_version\":\"1.0\"")
            assertThat(it).contains("\"os_version\":\"Android 15\"")
            assertThat(it).contains("\"\$process_person_profile\":false")
            assertThat(it).contains("\"\$geoip_disable\":true")
            assertThat(it).doesNotContain("\"email\"")
            assertThat(it).doesNotContain("\$survey_response_${FeedbackSurvey.Q_EMAIL}")
        }
    }

    @Test fun `the message is capped`() {
        assertThat(submit(-1, -1, "a".repeat(2100)).single()).doesNotContain("a".repeat(2001))
    }

    @Test fun `the six categories`() {
        assertThat(FeedbackSurvey.CATEGORIES).containsExactly(
            "Something isn't working", "Speed or battery", "Feature request", "Design or ease of use", "General comment", "Other",
        ).inOrder()
    }

    @Test fun `a topic can be sent by name`() {
        val b = FeedbackSurvey.submitNamed(p, -1, FeedbackSurvey.NEW_CATEGORY, "rent", "1.0", "Android 15", "fb-2").single()
        assertThat(b).contains("\"\$survey_response_${FeedbackSurvey.Q_CATEGORY}\":\"Suggest a new category\"")
        assertThat(FeedbackSurvey.submitNamed(p, -1, null, "rent", "1.0", "Android 15", "fb-3").single()).doesNotContain("\$survey_response_${FeedbackSurvey.Q_CATEGORY}")
    }
}
