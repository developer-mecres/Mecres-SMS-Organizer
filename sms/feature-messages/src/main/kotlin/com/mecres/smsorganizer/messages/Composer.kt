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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
 * Attach button, text box and Send in one row. The text scrolls inside the box; Send stays beside it. Attach opens a
 * sheet (camera or gallery). A chosen photo takes the button's place (tap it to remove), with its size above the row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Composer(
    text: String,
    onText: (String) -> Unit,
    enabled: Boolean,
    onSend: () -> Unit,
    photo: ImageBitmap? = null,
    onAttach: () -> Unit = {},
    onRemovePhoto: () -> Unit = {},
    photoSize: String? = null,
    onCamera: () -> Unit = {},
    voice: VoiceControls? = null,
) {
    val recording = voice?.state?.recordingSeconds
    val note = voice?.state?.draft
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (choosing) ModalBottomSheet(onDismissRequest = { choosing = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            for ((tag, key, action) in listOf(Triple("attach_camera", "mms_camera", onCamera), Triple("attach_gallery", "mms_gallery", onAttach))) {
                TextButton(onClick = { choosing = false; action() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag)) { Text(str(key)) }
            }
        }
    }
    if (photo != null && photoSize != null) {
        Text(photoSize, Modifier.padding(start = 16.dp).testTag("photo_size"), style = MaterialTheme.typography.labelMedium)
    }
    val fits = voice?.state?.videoFits
    if (voice != null && recording != null && fits != null) VideoRecording(voice, fits)
    if (voice != null && note != null && note.video) VideoDraftPreview(note, voice)
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
        if (recording != null || note != null) {
            // One thing at a time: no photo can be added to a voice message.
        } else if (photo == null) {
            IconButton(onClick = { choosing = true }, modifier = Modifier.size(48.dp).testTag("attach")) { Icon(Icons.Filled.Add, contentDescription = str("mms_attach")) }
        } else {
            Image(
                photo, contentDescription = str("mms_remove_photo"), contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clickable(role = Role.Button, onClick = onRemovePhoto).testTag("remove_photo"),
            )
        }
        when {
            recording != null -> Text(
                "\u25CF ${clock(recording)} · ${str("voice_release")}",
                Modifier.weight(1f).align(Alignment.CenterVertically).padding(horizontal = 12.dp).testTag("recording"),
            )
            voice != null && note != null -> Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (!note.video) AudioRow(VoiceState.DRAFT, voice)
                Text("${clock(note.seconds)}\n${megabytes(note.bytes)}", Modifier.weight(1f).testTag("voice_size"), style = MaterialTheme.typography.labelSmall)
                TextButton(onClick = voice.onDiscard, modifier = Modifier.testTag("voice_discard")) { Text(str("voice_discard")) }
            }
            else -> OutlinedTextField(
                text, onText, Modifier.weight(1f).heightIn(max = 140.dp).testTag("compose_text"),
                placeholder = { Text(str("msg_text_hint")) }, maxLines = 4,
            )
        }
        if (voice != null && note == null && text.isBlank() && photo == null) {
            MicButton(voice)
        } else {
            IconButton(onClick = onSend, enabled = enabled, modifier = Modifier.size(48.dp).testTag("send")) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = str("msg_send"))
            }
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
