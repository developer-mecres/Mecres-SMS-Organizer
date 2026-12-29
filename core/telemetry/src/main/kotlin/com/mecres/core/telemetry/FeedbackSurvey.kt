package com.mecres.core.telemetry

import com.mecres.core.common.reporting
import java.net.HttpURLConnection
import java.net.URL

/** One product's PostHog surveys. The token is a public, write-only client key. */
class SurveyProduct(val name: String, val token: String, val feedbackSurvey: String, val ratingSurvey: String) {
    companion object {
        val SmsOrganizer = SurveyProduct(
            "SMS Organizer", "phc_zDNMNRiMc5xHq2z6t62nFToATzNAHMY8rTkVFbUcsUMo",
            "01a29a63-faaa-0000-45b6-062d7e0ecd68", "01a29a63-fd25-0000-dd40-bb1b2606f647",
        )
        val SecurityAdvisor = SurveyProduct(
            "Security Advisor", "phc_w9zCwQXgMoNWKWizM2EJtmCHfiWr9MttMb2W7LAzQVeH",
            "01a29a64-00f1-0000-bf58-1408b65a63d0", "01a29a64-0382-0000-8e20-cd51a4690bf9",
        )
    }
}

/**
 * Feedback and ratings as headless PostHog "survey sent" events (docs/FEEDBACK.md in the support
 * relay). It is the person's own action, so it does not depend on the share-data setting. Scrub the
 * message before passing it in. Random distinct id, no person profile, no geoip. No email is asked for.
 */
object FeedbackSurvey {
    const val URL_CAPTURE = "https://eu.i.posthog.com/capture/"
    const val Q_RATING = "1281fb14-d38d-4e91-836c-cd95cc186442"
    const val Q_CATEGORY = "5a0c7b3e-8f1d-4c62-9b7a-2e4d6f8a1c35"
    const val Q_MESSAGE = "7db2e846-2fab-426e-a593-cc825af1a5f2"
    const val Q_EMAIL = "3f7f4b89-abd5-4965-b1dd-285aa74c2fa0"
    const val MAX_MESSAGE = 2000

    /** Sent exactly as written, whatever language the screen shows. */
    val CATEGORIES = listOf(
        "Something isn't working", "Speed or battery", "Feature request", "Design or ease of use", "General comment", "Other",
    )

    /** An app's own extra topic (SMS Organizer, 29 Dec 2026): someone asking for a spending category we don't have. */
    const val NEW_CATEGORY = "Suggest a new category"

    /** Mood index 0 happy, 1 angry: the same two faces in every Mecres app. */
    fun mood(mood: Int): String? = when (mood) { 0 -> "Happy"; 1 -> "Angry"; else -> null }

    /**
     * Submit: the feedback response, then, if a face was tapped, the rating response with rating,
     * category and message. Empty when there is no message. [category] is an index into [CATEGORIES].
     */
    fun submit(p: SurveyProduct, mood: Int, category: Int, message: String, version: String, os: String, id: String): List<String> =
        submitNamed(p, mood, CATEGORIES.getOrNull(category), message, version, os, id)

    /** As [submit], with the topic sent exactly as given (null for none), for an app that shows its own topics. */
    fun submitNamed(p: SurveyProduct, mood: Int, category: String?, message: String, version: String, os: String, id: String): List<String> {
        val text = message.trim().take(MAX_MESSAGE)
        if (text.isEmpty()) return emptyList()
        val cat = category?.takeIf { it.isNotBlank() }
        val feedback = event(
            p, p.feedbackSurvey, "$id-f", listOf(categoryQ, messageQ, emailQ),
            listOfNotNull(cat?.let { Q_CATEGORY to it }, Q_MESSAGE to text), listOf("message" to text), version, os,
        )
        val rating = mood(mood)?.let { rating(p, it, cat, text, version, os, id) }
        return listOfNotNull(feedback, rating)
    }

    /** The form was closed without submitting: the rating alone, or null if no face was tapped. */
    fun ratingOnly(p: SurveyProduct, mood: Int, version: String, os: String, id: String): String? =
        mood(mood)?.let { rating(p, it, null, null, version, os, id) }

    private val categoryQ = Q_CATEGORY to "What is your feedback about?"
    private val messageQ = Q_MESSAGE to "What would you like to tell us?"
    private val emailQ = Q_EMAIL to "Your email (optional, only if you want a reply)"

    private fun rating(p: SurveyProduct, rating: String, category: String?, text: String?, version: String, os: String, id: String) = event(
        p, p.ratingSurvey, "$id-r", listOf(Q_RATING to "How is ${p.name} working for you?", categoryQ, messageQ),
        listOfNotNull(Q_RATING to rating, category?.let { Q_CATEGORY to it }, text?.let { Q_MESSAGE to it }), emptyList(), version, os,
    )

    private fun event(
        p: SurveyProduct, survey: String, submission: String, questions: List<Pair<String, String>>,
        responses: List<Pair<String, String>>, extra: List<Pair<String, String>>, version: String, os: String,
    ): String = buildString {
        append("""{"api_key":"${p.token}","event":"survey sent","distinct_id":"${esc(submission)}","properties":{""")
        append(""""${'$'}survey_id":"$survey","${'$'}survey_submission_id":"${esc(submission)}","${'$'}survey_completed":true,""")
        append(""""${'$'}survey_questions":[""")
        append(questions.joinToString(",") { (q, title) -> """{"id":"$q","question":"${esc(title)}"}""" })
        append("],")
        responses.forEach { (q, v) -> append(""""${'$'}survey_response_$q":"${esc(v)}",""") }
        extra.forEach { (k, v) -> append(""""$k":"${esc(v)}",""") }
        if (InternalDevice.marked) append(""""is_internal":true,"environment":"internal",""")
        append(""""app_version":"${esc(version)}","os_version":"${esc(os)}","platform":"android",""")
        append(""""${'$'}process_person_profile":false,"${'$'}geoip_disable":true}}""")
    }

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
        reporting("FeedbackSurvey.1") {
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
