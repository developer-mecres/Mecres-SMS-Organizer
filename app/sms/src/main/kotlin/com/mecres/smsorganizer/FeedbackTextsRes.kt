package com.mecres.smsorganizer

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mecres.core.telemetry.FeedbackSurvey
import com.mecres.core.ui.FeedbackTexts
import com.mecres.core.ui.str

/** Where "Suggest a new category" is in the feedback topics, so the category picker can open the form on it. */
const val NEW_CATEGORY_TOPIC = 5

/**
 * The feedback form's words. The shared six topics plus this app's own "Suggest a new category" (Arif, 29 Dec 2026),
 * each sent by its English name whatever language the screen shows.
 */
@Composable
fun feedbackTexts() = FeedbackTexts(
    productName = stringResource(R.string.app_name),
    howLike = str("sup_how_like"),
    categoryLabel = stringResource(R.string.fb_top_label),
    categories = listOf(
        R.string.fb_top_broken, R.string.fb_top_speed, R.string.fb_top_feature,
        R.string.fb_top_design, R.string.fb_top_general,
        R.string.fb_top_new_category, R.string.fb_top_other,
    ).map { stringResource(it) },
    messageLabel = str("sup_your_feedback"),
    messageHint = str("fb_hint"),
    note = null,
    send = str("common_send_feedback"),
    sentCategories = FeedbackSurvey.CATEGORIES.take(5) + FeedbackSurvey.NEW_CATEGORY + FeedbackSurvey.CATEGORIES[5],
)
