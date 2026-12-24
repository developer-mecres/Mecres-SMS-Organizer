package com.mecres.core.ui

import com.mecres.core.common.reporting
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.mecres.core.telemetry.StoredTicket
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun date(iso: String): String = reporting("SupportTicketScreens.1") {
    OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}.getOrDefault("")

private fun status(t: StoredTicket, texts: SupportTexts) = when (t.status) {
    "waiting" -> texts.statusWaiting
    "resolved" -> texts.statusResolved
    else -> texts.statusOpen
}

/** My tickets: number, preview, status, date, unread badge, and clearing this device's support data. */
@Composable
fun MyTicketsList(controller: SupportController, texts: SupportTexts, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    var confirm by remember { mutableStateOf(false) }
    val data = controller.data
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        if (data.tickets.isEmpty()) Text(texts.empty, Modifier.padding(16.dp).testTag("tickets_empty"))
        data.tickets.forEach { t ->
            ListItem(
                headlineContent = { Text(t.preview, maxLines = 2) },
                overlineContent = { Text(texts.number(t.number)) },
                supportingContent = { Text("${status(t, texts)} · ${date(t.createdAt)}") },
                trailingContent = if (t.unread) ({ Badge(containerColor = MaterialTheme.colorScheme.primary) { Text(texts.unread) } }) else null,
                modifier = Modifier.testTag("ticket_${t.number}").clickable { onOpen(t.id) },
            )
            HorizontalDivider()
        }
        if (data.tickets.isNotEmpty() || data.email.isNotEmpty()) {
            TextButton(onClick = { confirm = true }, modifier = Modifier.padding(8.dp).testTag("support_clear")) { Text(texts.clear) }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(texts.clear) },
            text = { Text(texts.clearConfirm) },
            confirmButton = {
                TextButton(onClick = { confirm = false; controller.clear() }, modifier = Modifier.testTag("support_clear_yes")) { Text(texts.clear) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(texts.cancel) } },
        )
    }
}

/** The conversation of the open ticket. Answers go by email. */
@Composable
fun TicketConversation(controller: SupportController, texts: SupportTexts, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val ticket = controller.openTicket ?: return@Column
        Text(texts.number(ticket.number), style = MaterialTheme.typography.titleMedium)
        Text(status(ticket, texts), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        val messages = controller.messages
        when {
            controller.messagesFailed -> Text(texts.loadFailed, color = colors.error)
            messages == null -> Text(texts.loading)
            else -> messages.forEach { m ->
                Column {
                    Text(
                        (if (m.fromYou) texts.you else texts.sender) + " · " + date(m.at),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (m.fromYou) colors.onSurfaceVariant else colors.primary,
                    )
                    SelectionContainer { Text(m.text) }
                }
            }
        }
        HorizontalDivider()
        Text(texts.replyByEmail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}
