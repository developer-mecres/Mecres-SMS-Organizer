package com.mecres.smsorganizer

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mecres.core.ui.FeedbackTexts
import com.mecres.core.ui.str

@Composable
fun feedbackTexts() = FeedbackTexts(
    productName = stringResource(R.string.app_name),
    howLike = str("sup_how_like"),
    categoryLabel = stringResource(R.string.fb_top_label),
    categories = listOf(
        R.string.fb_top_broken, R.string.fb_top_speed, R.string.fb_top_feature,
        R.string.fb_top_design, R.string.fb_top_general,
        // People can ask for a spending category we don't have yet (Arif, 29 Dec 2026).
        R.string.fb_top_new_category, R.string.fb_top_other,
    ).map { stringResource(it) },
    messageLabel = str("sup_your_feedback"),
    messageHint = str("fb_hint"),
    note = null,
    send = str("common_send_feedback"),
)
