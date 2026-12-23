package com.mecres.smsorganizer.messages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str

/** Text box and Send. The text scrolls inside the box; Send stays beside it. */
@Composable
fun Composer(text: String, onText: (String) -> Unit, enabled: Boolean, onSend: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
        OutlinedTextField(
            text, onText, Modifier.weight(1f).heightIn(max = 140.dp).testTag("compose_text"),
            placeholder = { Text(str("msg_text_hint")) }, maxLines = 4,
        )
        IconButton(onClick = onSend, enabled = enabled, modifier = Modifier.size(48.dp).testTag("send")) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = str("msg_send"))
        }
    }
}

/** Shown on each send when two or more SIMs are active. [sims] are (subscription id, label). */
@Composable
fun SimDialog(sims: List<Pair<Int, String>>, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("sim_which")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((id, label) in sims) TextButton(onClick = { onPick(id) }, modifier = Modifier.fillMaxWidth().testTag("sim_$id")) { Text(label) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(str("common_cancel")) } },
    )
}
