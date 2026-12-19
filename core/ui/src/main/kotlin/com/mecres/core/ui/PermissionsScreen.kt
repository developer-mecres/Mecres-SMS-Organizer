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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.mecres.core.designsystem.LocalMecresColors

enum class PermissionRowState { Allow, ConfirmTurnedOn, Done }

data class PermissionRowUi(val id: String, val title: String, val description: String, val needed: Boolean, val state: PermissionRowState, val selfConfirmed: Boolean = false)

/** Battery Doctor style permissions (handoff S7): Needed and Optional groups; Allow turns into a green Done. */
@Composable
fun PermissionsScreen(
    rows: List<PermissionRowUi>,
    onAllow: (String) -> Unit,
    onConfirmTurnedOn: (String) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canFinish = rows.filter { it.needed }.all { it.state == PermissionRowState.Done }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((needed, tag, label) in listOf(Triple(true, "group_needed", "perm_needed"), Triple(false, "group_optional", "perm_optional"))) {
            val group = rows.filter { it.needed == needed }
            if (group.isEmpty()) continue
            Text(str(label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag(tag))
            group.forEach { PermissionRowView(it, onAllow, onConfirmTurnedOn) }
        }
        Button(onClick = onFinish, enabled = canFinish, modifier = Modifier.fillMaxWidth().testTag("finish")) {
            Text(str("perm_finish"))
        }
    }
}

@Composable
private fun PermissionRowView(row: PermissionRowUi, onAllow: (String) -> Unit, onConfirm: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("row_${row.id}"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SelfHealingText(row.title, stringKey = "permission_${row.id}_title", style = MaterialTheme.typography.bodyLarge)
            Text(row.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        when (row.state) {
            PermissionRowState.Allow -> FilledTonalButton(onClick = { onAllow(row.id) }, modifier = Modifier.testTag("allow_${row.id}")) {
                Text(str("common_allow"))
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
}
