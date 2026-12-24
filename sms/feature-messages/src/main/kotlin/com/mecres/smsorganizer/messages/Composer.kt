package com.mecres.smsorganizer.messages

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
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

/**
 * Photo, text box and Send in one row. The text scrolls inside the box; Send stays beside it. A chosen photo takes
 * the place of the photo button (tap it to remove), so it adds no height.
 */
@Composable
fun Composer(
    text: String,
    onText: (String) -> Unit,
    enabled: Boolean,
    onSend: () -> Unit,
    photo: ImageBitmap? = null,
    onAttach: () -> Unit = {},
    onRemovePhoto: () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
        if (photo == null) {
            IconButton(onClick = onAttach, modifier = Modifier.size(48.dp).testTag("attach")) { Icon(Icons.Filled.Add, contentDescription = str("mms_attach")) }
        } else {
            Image(
                photo, contentDescription = str("mms_remove_photo"), contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clickable(role = Role.Button, onClick = onRemovePhoto).testTag("remove_photo"),
            )
        }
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
