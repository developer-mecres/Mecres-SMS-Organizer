package com.mecres.smsorganizer.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mecres.core.designsystem.LocalMecresColors
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.SendState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clipToBounds
import java.text.DateFormat
import java.util.Date

/**
 * One thread, newest at the bottom, with the reply box. Plain text (no tappable links). Send is measured first, so
 * the banner and messages shrink, never the button (also with the keyboard open and large text).
 */
@Composable
fun ConversationScreen(
    state: Conversation?,
    onBack: () -> Unit,
    reply: String = "",
    onReply: (String) -> Unit = {},
    canReply: Boolean = true,
    onSend: () -> Unit = {},
    onRetry: (Long) -> Unit = {},
) {
    val colors = LocalMecresColors.current
    val list = rememberLazyListState()
    // A keyed reverse list keeps the old position, which would hide a message just sent.
    val newest = state?.messages?.firstOrNull()
    LaunchedEffect(newest?.id) { if (newest != null && !newest.incoming) list.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).clipToBounds()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, modifier = Modifier.testTag("conversation_back")) { Text(str("common_back")) }
            Text(state?.title.orEmpty(), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (state?.messages?.any { it.isScam } == true) {
            Text(str("scam_warning"), Modifier.fillMaxWidth().background(colors.dangerBg).padding(12.dp).testTag("scam_banner"), color = colors.dangerInk)
        }
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state = list, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
                items(state?.messages.orEmpty(), key = { it.id }) { m ->
                    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = if (m.incoming) Alignment.CenterStart else Alignment.CenterEnd) {
                        Column(
                            Modifier.widthIn(max = 480.dp)
                                .background(if (m.incoming) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp))
                                .padding(12.dp).testTag("bubble_${m.id}"),
                        ) {
                            Text(m.body)
                            Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(m.dateMillis)), style = MaterialTheme.typography.labelSmall)
                            when (m.sendState) {
                                SendState.SENDING -> Text(str("msg_sending"), style = MaterialTheme.typography.labelSmall)
                                SendState.SENT -> Text(str("msg_sent"), style = MaterialTheme.typography.labelSmall)
                                SendState.DELIVERED -> Text(str("msg_delivered"), style = MaterialTheme.typography.labelSmall)
                                SendState.FAILED -> TextButton(onClick = { onRetry(m.id) }, modifier = Modifier.testTag("retry_${m.id}")) { Text(str("msg_not_sent"), color = colors.dangerInk) }
                                null -> Unit
                            }
                        }
                    }
                }
            }
        }
        }
        if (canReply) Composer(reply, onReply, enabled = reply.isNotBlank(), onSend = onSend)
        else if (state != null) Text(str("msg_cant_reply"), Modifier.fillMaxWidth().padding(16.dp).testTag("cant_reply"))
    }
}
