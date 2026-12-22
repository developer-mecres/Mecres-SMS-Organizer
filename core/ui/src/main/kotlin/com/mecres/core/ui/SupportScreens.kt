package com.mecres.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mecres.core.telemetry.SupportRelay
import kotlinx.coroutines.delay

/** Every word on the support screens, so each app uses its own string resources. */
class SupportTexts(
    val messageLabel: String,
    val emailLabel: String,
    val emailHint: String,
    val emailReason: String,
    val privacyLine: String,
    val send: String,
    val failed: String,
    val loadFailed: String,
    val sent: (Long) -> String,
    val wait: (Long) -> String,
    val problem: (SupportRelay.Problem) -> String,
    val number: (Long) -> String,
    val statusOpen: String,
    val statusWaiting: String,
    val statusResolved: String,
    val unread: String,
    val empty: String,
    val clear: String,
    val clearConfirm: String,
    val cancel: String,
    val you: String,
    val sender: String,
    val replyByEmail: String,
    val loading: String,
)

/** The app's own primary button: label, enabled, click, modifier. */
typealias SupportButton = @Composable (String, Boolean, () -> Unit, Modifier) -> Unit

/** Material's filled button, in the theme's primary colour. */
val DefaultSupportButton: SupportButton = { label, enabled, onClick, modifier ->
    Button(onClick = onClick, modifier = modifier, enabled = enabled) { Text(label) }
}

/** Contact support: message, email, why we need it, privacy line, Send. */
@Composable
fun ContactSupportForm(
    controller: SupportController,
    texts: SupportTexts,
    modifier: Modifier = Modifier,
    button: SupportButton = DefaultSupportButton,
    compose: (String) -> String = { it },
    header: @Composable () -> Unit = {},
    extra: @Composable () -> Unit = {},
) {
    var wait by remember { mutableStateOf(controller.waitSeconds()) }
    LaunchedEffect(Unit) { controller.formOpened() }
    LaunchedEffect(controller.sending) {
        do {
            wait = controller.waitSeconds()
            if (wait > 0) delay(1000)
        } while (wait > 0)
    }
    val colors = MaterialTheme.colorScheme
    val small = MaterialTheme.typography.bodySmall
    val problem = controller.problem
    val emailProblem = problem == SupportRelay.Problem.NEED_EMAIL || problem == SupportRelay.Problem.BAD_EMAIL
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        header()
        OutlinedTextField(
            controller.message, { controller.message = it },
            Modifier.fillMaxWidth().heightIn(min = 120.dp).testTag("support_message"),
            label = { Text(texts.messageLabel) }, isError = problem != null && !emailProblem,
        )
        OutlinedTextField(
            controller.email, { controller.email = it }, Modifier.fillMaxWidth().testTag("support_email"),
            label = { Text(texts.emailLabel) }, placeholder = { Text(texts.emailHint) }, singleLine = true,
            isError = emailProblem, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        Text(texts.emailReason, style = small, color = colors.onSurfaceVariant)
        extra()
        Text(texts.privacyLine, style = small, color = colors.onSurfaceVariant)
        if (problem != null) Text(texts.problem(problem), color = colors.error, modifier = Modifier.testTag("support_problem"))
        if (controller.failed) Text(texts.failed, color = colors.error, modifier = Modifier.testTag("support_failed"))
        controller.sentNumber?.let { Text(texts.sent(it), color = colors.primary, modifier = Modifier.testTag("support_sent")) }
        if (wait > 0) Text(texts.wait((wait + 59) / 60), style = small, color = colors.onSurfaceVariant)
        button(
            texts.send, !controller.sending && wait == 0L && controller.message.isNotBlank(),
            { controller.send(compose) }, Modifier.fillMaxWidth().testTag("support_send"),
        )
    }
}
