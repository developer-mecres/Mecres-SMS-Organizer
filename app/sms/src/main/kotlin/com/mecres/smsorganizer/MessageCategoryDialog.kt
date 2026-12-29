package com.mecres.smsorganizer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.CategoryOrigin
import com.mecres.smsorganizer.messages.CommunityMark
import com.mecres.smsorganizer.messages.communityMarkColor
import com.mecres.smsorganizer.messages.communityMarkText

/** The categories a message can be moved to, in the order of the filter chips. */
internal val MOVABLE = listOf(Category.PERSONAL, Category.TRANSACTIONS, Category.PROMOTIONS, Category.OTP, Category.SERVICES, Category.GOVERNMENT)

/**
 * "Change category" for one message, from a long press, the conversation's three-dot menu or its category label.
 * The current category is ticked; Move stays pinned under the list (it scrolls on small screens and large text).
 * [shares] adds the line that only the format is shared with the community.
 */
@Composable
fun MessageCategoryDialog(
    sender: String, current: Category, shares: Boolean, onMove: (Category, allFromSender: Boolean) -> Unit, onDismiss: () -> Unit,
    origin: CategoryOrigin = CategoryOrigin.NONE,
) {
    var picked by rememberSaveable { mutableStateOf(current.takeIf { it in MOVABLE } ?: Category.PERSONAL) }
    var allFromSender by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("category_dialog"),
        title = { Text(str("cat_change_title")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(sender, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 4.dp))
                communityMarkText(origin)?.let { text ->
                    Row(Modifier.padding(bottom = 6.dp).testTag("cat_origin"), verticalAlignment = Alignment.CenterVertically) {
                        CommunityMark(origin, Modifier.padding(end = 6.dp))
                        Text(text, style = MaterialTheme.typography.bodySmall, color = communityMarkColor(origin))
                    }
                }
                for (c in MOVABLE) {
                    Row(
                        Modifier.fillMaxWidth().selectable(picked == c, role = Role.RadioButton) { picked = c }.padding(vertical = 10.dp).testTag("cat_${c.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(picked == c, onClick = null)
                        Text(str("chip_${c.name.lowercase()}"), Modifier.padding(start = 12.dp).weight(1f))
                        if (c == current) Text(str("cat_now"), style = MaterialTheme.typography.labelSmall)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(
                    Modifier.fillMaxWidth().toggleable(allFromSender, role = Role.Checkbox) { allFromSender = it }.padding(vertical = 8.dp).testTag("cat_all_from_sender"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(allFromSender, onCheckedChange = null)
                    Text(str("cat_all_from_sender"), Modifier.padding(start = 12.dp))
                }
                Text(str(if (allFromSender) "cat_note_sender" else "cat_note_format"), style = MaterialTheme.typography.bodySmall)
                if (shares) Text(str("cat_note_shared"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp).testTag("cat_note_shared"))
            }
        },
        confirmButton = {
            TextButton(onClick = { onMove(picked, allFromSender) }, enabled = picked != current || allFromSender || origin == CategoryOrigin.COMMUNITY, modifier = Modifier.testTag("cat_move")) { Text(str("cat_move")) }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("cat_cancel")) { Text(str("common_cancel")) } },
    )
}
