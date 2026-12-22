package com.mecres.core.telemetry

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FeedbackSurveyTest {
    @Test fun `text goes to the feedback survey and a mood to the rating survey`() {
        val b = FeedbackSurvey.bodies("Happy", "Nice \"app\"\nthanks", "1.0", "fb-1")
        assertThat(b).hasSize(2)
        assertThat(b[0]).contains("\"survey sent\"")
        assertThat(b[0]).contains(FeedbackSurvey.FEEDBACK_SURVEY)
        assertThat(b[0]).contains("Nice \\\"app\\\"\\nthanks")
        assertThat(b[1]).contains(FeedbackSurvey.RATING_SURVEY)
        assertThat(b[1]).contains("Happy")
    }

    @Test fun `angry and no mood`() {
        assertThat(FeedbackSurvey.bodies("Angry", "", "1.0", "x").single()).contains("Angry")
        assertThat(FeedbackSurvey.bodies(null, "", "1.0", "x")).isEmpty()
        assertThat(FeedbackSurvey.bodies(null, "hi", "1.0", "x")).hasSize(1)
    }

    @Test fun `no person profile and no geoip`() {
        val b = FeedbackSurvey.bodies("Happy", "hi", "1.0", "x").joinToString()
        assertThat(b).contains("\"\$process_person_profile\":false")
        assertThat(b).contains("\"\$geoip_disable\":true")
    }
}
