package com.mecres.core.telemetry

import java.net.HttpURLConnection
import java.net.URL

/**
 * Sends feedback to the PostHog surveys of the SMS Organizer project (411083) as headless
 * "survey sent" events. It is the person's own Send, so it does not depend on
 * the share-data setting. Scrub the text with [PiiScrubber] before calling [bodies]. Random distinct id,
 * no person profile, no geoip.
 */
object FeedbackSurvey {
    const val TOKEN = "phc_zDNMNRiMc5xHq2z6t62nFToATzNAHMY8rTkVFbUcsUMo"
    const val URL_CAPTURE = "https://eu.i.posthog.com/capture/"
    const val FEEDBACK_SURVEY = "01a29a63-faaa-0000-45b6-062d7e0ecd68"
    const val RATING_SURVEY = "01a29a63-fd25-0000-dd40-bb1b2606f647"
    const val Q_RATING = "1281fb14-d38d-4e91-836c-cd95cc186442"
    const val Q_MESSAGE = "7db2e846-2fab-426e-a593-cc825af1a5f2"

    /** The request bodies to post: a feedback event when there is text, a rating event when a mood (Happy or Angry) was chosen. */
    fun bodies(mood: String?, text: String, version: String, id: String): List<String> {
        val out = ArrayList<String>(2)
        if (text.isNotBlank()) {
            out += event(
                FEEDBACK_SURVEY, "$id-f", version,
                questions = """[{"id":"$Q_MESSAGE","question":"What would you like to tell us?"}]""",
                responseKey = Q_MESSAGE, response = text.trim(),
            )
        }
        mood?.let {
            out += event(
                RATING_SURVEY, "$id-r", version,
                questions = """[{"id":"$Q_RATING","question":"How is SMS Organizer working for you?"}]""",
                responseKey = Q_RATING, response = it,
            )
        }
        return out
    }

    private fun event(survey: String, submission: String, version: String, questions: String, responseKey: String, response: String) =
        """{"api_key":"$TOKEN","event":"survey sent","distinct_id":"${esc(submission)}","properties":{""" +
            """"${'$'}survey_id":"$survey","${'$'}survey_submission_id":"${esc(submission)}","${'$'}survey_completed":true,""" +
            """"${'$'}survey_questions":$questions,"${'$'}survey_response_$responseKey":"${esc(response)}",""" +
            """"app_version":"${esc(version)}","platform":"android","${'$'}process_person_profile":false,"${'$'}geoip_disable":true}}"""

    internal fun esc(s: String): String = buildString {
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
    }

    /** Blocking; call off the main thread. True when PostHog accepted it. */
    fun post(body: String): Boolean =
        runCatching {
            val c = URL(URL_CAPTURE).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                c.responseCode == 200
            } finally {
                c.disconnect()
            }
        }.getOrDefault(false)
}
