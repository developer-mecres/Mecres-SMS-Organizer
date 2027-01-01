package com.mecres.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.mecres.core.designsystem.LocalMecresColors

enum class PermissionRowState { Allow, ConfirmTurnedOn, Done }

data class PermissionRowUi(val id: String, val title: String, val description: String, val needed: Boolean, val state: PermissionRowState, val selfConfirmed: Boolean = false)

/**
 * Battery Doctor style permissions (handoff S7): Skip, the title, then Needed and Optional rows; Allow turns into a
 * green Done. Allow is filled for needed rows and outlined for optional ones. Finish stays pinned under the list.
 */
@Composable
fun PermissionsScreen(
    rows: List<PermissionRowUi>,
    onAllow: (String) -> Unit,
    onConfirmTurnedOn: (String) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    onSkip: (() -> Unit)? = null,
    skipLabel: String = "",
    footer: String = "",
    header: @Composable () -> Unit = {},
) {
    val canFinish = rows.filter { it.needed }.all { it.state == PermissionRowState.Done }
    Column(modifier) {
        if (onSkip != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onSkip, modifier = Modifier.testTag("skip")) { Text(skipLabel) }
            }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            header()
            for ((needed, tag, label) in listOf(Triple(true, "group_needed", "perm_needed"), Triple(false, "group_optional", "perm_optional"))) {
                val group = rows.filter { it.needed == needed }
                if (group.isEmpty()) continue
                Text(str(label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(tag).semantics { heading() })
                group.forEach { PermissionRowView(it, onAllow, onConfirmTurnedOn) }
            }
            if (footer.isNotEmpty()) {
                Text(footer, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
        Button(onClick = onFinish, enabled = canFinish, modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, 16.dp).testTag("finish")) {
            Text(str("perm_finish"))
        }
    }
}

private fun iconOf(id: String): ImageVector = when (id) {
    "default_sms" -> Icons.Filled.Email
    "notifications" -> Icons.Filled.Notifications
    "contacts" -> Icons.Filled.Person
    "phone" -> Icons.Filled.Call
    "overlay" -> Icons.Filled.Share
    "unrestricted_battery", "xiaomi_autostart" -> Icons.Filled.Refresh
    "shortcuts", "xiaomi_shortcuts" -> Icons.Filled.Home
    else -> Icons.Filled.Settings
}

/**
 * Text and button side by side; when the title cannot fit beside the button even on two lines (long
 * translations on small phones, e.g. Tamil at 360dp), the button moves under the text (self-healing "stack").
 */
@Composable
private fun PermissionRowView(row: PermissionRowUi, onAllow: (String) -> Unit, onConfirm: (String) -> Unit) {
    var stacked by remember(row.id, row.title) { mutableStateOf(false) }
    val texts: @Composable () -> Unit = {
        SelfHealingText(row.title, stringKey = "permission_${row.id}_title", style = MaterialTheme.typography.bodyLarge, stacked = stacked, onStack = { stacked = true })
        Text(row.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val card = Modifier.fillMaxWidth().background(LocalMecresColors.current.rowAlt, RoundedCornerShape(16.dp)).padding(16.dp).testTag("row_${row.id}")
    val icon: @Composable () -> Unit = { Icon(iconOf(row.id), contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
    if (stacked) {
        Column(card) {
            icon()
            Spacer(Modifier.height(8.dp))
            texts()
            Spacer(Modifier.height(8.dp))
            RowAction(row, onAllow, onConfirm)
        }
    } else {
        Row(card, verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { texts() }
            Spacer(Modifier.width(12.dp))
            RowAction(row, onAllow, onConfirm)
        }
    }
}

@Composable
private fun RowAction(row: PermissionRowUi, onAllow: (String) -> Unit, onConfirm: (String) -> Unit) {
    when (row.state) {
        PermissionRowState.Allow -> if (row.needed) {
            Button(onClick = { onAllow(row.id) }, modifier = Modifier.testTag("allow_${row.id}")) { Text(str("common_allow")) }
        } else {
            OutlinedButton(onClick = { onAllow(row.id) }, border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary), modifier = Modifier.testTag("allow_${row.id}")) { Text(str("common_allow")) }
        }
        PermissionRowState.ConfirmTurnedOn -> OutlinedButton(onClick = { onConfirm(row.id) }, modifier = Modifier.testTag("confirm_${row.id}")) {
            Text(str("perm_selfconf_yes"))
        }
        PermissionRowState.Done -> Row(Modifier.testTag("done_${row.id}"), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = LocalMecresColors.current.ok)
            Spacer(Modifier.width(4.dp))
            Text(str(if (row.selfConfirmed) "perm_said_on" else "common_done"), color = LocalMecresColors.current.ok)
        }
    }
}
