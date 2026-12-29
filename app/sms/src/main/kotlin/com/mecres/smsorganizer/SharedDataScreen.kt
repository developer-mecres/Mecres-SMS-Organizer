package com.mecres.smsorganizer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.SubHeader
import com.mecres.core.ui.str
import com.mecres.smsorganizer.messages.CommunityMark
import com.mecres.smsorganizer.messages.communityMarkColor
import com.mecres.smsorganizer.model.CategoryOrigin
import com.mecres.smsorganizer.parse.community.ShareEntry
import com.mecres.smsorganizer.parse.community.ShareKind
import com.mecres.smsorganizer.parse.community.ShareLog
import com.mecres.smsorganizer.parse.community.ShareStatus
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "What I've shared" (Arif, 29 Dec 2026): every item this phone shared with the community, or is about to, exactly as
 * it goes out, so anyone can check that no name, number or message text is in it. Export and Delete stay pinned
 * under the list.
 */
@Composable
fun SharedDataScreen(log: ShareLog, contributing: Boolean, onBack: () -> Unit, onExport: () -> Unit, onDelete: suspend () -> Boolean, onPrivacyPolicy: () -> Unit) {
    var entries by remember { mutableStateOf<List<ShareEntry>?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(reload) { entries = withContext(Dispatchers.IO) { log.entries() } }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val deletedText = str("shared_deleted")
    val failedText = str("shared_delete_failed")
    Column(Modifier.fillMaxSize()) {
        SubHeader(str("set_shared_data"), onBack)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                    CommunityMark(CategoryOrigin.SHARED, Modifier.padding(end = 8.dp), size = 20.dp, decorative = true)
                    Text(str("mark_you_shared"), style = MaterialTheme.typography.labelLarge, color = communityMarkColor(CategoryOrigin.SHARED))
                }
                Text(str("shared_intro"), style = MaterialTheme.typography.bodyMedium)
                Text(str(if (contributing) "shared_on" else "shared_off"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp).testTag("shared_state"))
                Text(str("community_daily_note"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp).testTag("shared_daily_note"))
                TextButton(onClick = onPrivacyPolicy) { Text(str("common_privacy_policy")) }
            }
            val list = entries
            if (list != null && list.isEmpty()) item { Text(str("shared_empty"), modifier = Modifier.testTag("shared_empty")) }
            items(list.orEmpty(), key = { it.id }) { e -> SharedItem(e) }
        }
        result?.let { Text(it, Modifier.padding(horizontal = 16.dp).testTag("shared_result"), style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f).testTag("shared_export")) { Text(str("shared_export")) }
            OutlinedButton(onClick = { confirm = true }, enabled = !busy, modifier = Modifier.weight(1f).testTag("shared_delete")) { Text(str("shared_delete")) }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(str("shared_delete_title")) },
        text = { Text(str("shared_delete_body")) },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                busy = true
                scope.launch {
                    val ok = onDelete()
                    busy = false
                    result = if (ok) deletedText else failedText
                    reload++
                }
            }, modifier = Modifier.testTag("shared_delete_confirm")) { Text(str("shared_delete")) }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(str("common_cancel")) } },
    )
}

@Composable
private fun SharedItem(e: ShareEntry) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(c.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp).testTag("shared_${e.id}")) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            // Teal once it has gone (or is waiting to); a refused item never reached the community, so it has no mark.
            if (e.status != ShareStatus.REJECTED) CommunityMark(CategoryOrigin.SHARED, Modifier.padding(end = 6.dp), decorative = true)
            Text(str(if (e.kind == ShareKind.MESSAGE) "shared_kind_message" else "shared_kind_spend"), style = MaterialTheme.typography.titleSmall)
        }
        val whenText = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.sentAt ?: e.createdAt))
        Text(
            when (e.status) {
                ShareStatus.SENT -> str("shared_status_sent", whenText)
                ShareStatus.WAITING -> str("shared_status_waiting")
                ShareStatus.REJECTED -> str("shared_status_rejected")
            },
            style = MaterialTheme.typography.labelSmall,
        )
        // The payload as it is sent, one field a line, so it can be read and checked.
        val fields = remember(e.payload) {
            runCatching { org.json.JSONObject(e.payload).let { o -> o.keys().asSequence().map { k -> k to o.get(k).toString() }.toList() } }.getOrDefault(emptyList())
        }
        for ((k, v) in fields) Text("$k: $v", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    }
}
