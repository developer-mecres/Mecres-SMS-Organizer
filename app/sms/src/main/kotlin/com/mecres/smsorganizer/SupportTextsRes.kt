package com.mecres.smsorganizer

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mecres.core.telemetry.SupportRelay
import com.mecres.core.ui.SupportTexts

@Composable
fun supportTexts(): SupportTexts {
    val context = LocalContext.current
    return SupportTexts(
        messageLabel = stringResource(R.string.sup_describe_problem),
        emailLabel = stringResource(R.string.sup_reply_email),
        emailHint = stringResource(R.string.sup_email_hint),
        emailReason = stringResource(R.string.support_email_reason),
        privacyLine = stringResource(R.string.support_privacy_line),
        send = stringResource(R.string.sup_send_to_support),
        failed = stringResource(R.string.support_failed),
        loadFailed = stringResource(R.string.support_load_failed),
        sent = { context.getString(R.string.support_sent, it) },
        wait = { context.getString(R.string.support_wait, it) },
        problem = {
            context.getString(
                when (it) {
                    SupportRelay.Problem.EMPTY -> R.string.support_need_message
                    SupportRelay.Problem.TOO_LONG -> R.string.support_too_long
                    SupportRelay.Problem.NEED_EMAIL -> R.string.support_need_email
                    SupportRelay.Problem.BAD_EMAIL -> R.string.support_bad_email
                },
            )
        },
        number = { context.getString(R.string.support_number, it) },
        statusOpen = stringResource(R.string.support_open),
        statusWaiting = stringResource(R.string.support_waiting),
        statusResolved = stringResource(R.string.support_resolved),
        unread = stringResource(R.string.support_new),
        empty = stringResource(R.string.support_tickets_empty),
        clear = stringResource(R.string.support_clear),
        clearConfirm = stringResource(R.string.support_clear_confirm),
        cancel = stringResource(R.string.common_cancel),
        you = stringResource(R.string.support_you),
        sender = stringResource(R.string.support_sender),
        replyByEmail = stringResource(R.string.support_reply_by_email),
        loading = stringResource(R.string.support_loading),
    )
}
