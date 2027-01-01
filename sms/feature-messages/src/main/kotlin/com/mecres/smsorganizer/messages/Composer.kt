package com.mecres.smsorganizer.messages

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.Surface
import androidx.compose.material3.FilledIconButton
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str

/**
 * The typing box, tall where the screen allows, with the paperclip and camera inside it and the microphone or Send
 * beside it, as in WhatsApp. A chosen photo opens full screen with a caption ([fullPreview]); where it cannot be sent
 * yet, it shows as a thumbnail in the box instead. A voice message is sent when the microphone is let go, unless
 * recording was locked or [sendOnRelease] is false.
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
    photoSize: String? = null,
    onCamera: () -> Unit = {},
    voice: VoiceControls? = null,
    fullPreview: Boolean = true,
    sendOnRelease: Boolean = true,
    note: String? = null,
    /** Scheduled send: the clock button, holding Send, and the chosen time above the box. Null hides it. */
    schedule: ScheduleControls? = null,
) {
    val recording = voice?.state?.recordingSeconds
    val draft = voice?.state?.draft
    var choosing by rememberSaveable { mutableStateOf(false) }
    var locked by rememberSaveable { mutableStateOf(false) }
    if (recording == null) locked = false
    if (choosing) AttachPanel(onCamera, onAttach) { choosing = false }
    // With a time chosen, Send in the photo preview schedules too, so the preview says when it goes.
    val previewNote = listOfNotNull(note, schedule?.picked?.let { str("sched_goes", it) }).joinToString("\n").ifEmpty { null }
    if (photo != null && fullPreview) PhotoPreviewDialog(photo, photoSize, text, onText, enabled, onSend, onRemovePhoto, previewNote)
    val fits = voice?.state?.videoFits
    if (voice != null && recording != null && fits != null) VideoRecording(voice, fits)
    if (voice != null && draft != null && draft.video) VideoDraftPreview(draft, voice)
    if (photo != null && fullPreview) return
    val configuration = LocalConfiguration.current
    val tall = configuration.screenHeightDp >= 640 && LocalDensity.current.fontScale <= 1.3f
    Column(Modifier.fillMaxWidth()) {
    if (schedule != null && recording == null) ScheduledChip(schedule)
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f)) {
            when {
                recording != null -> Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Text("\u25CF ${clock(recording)}", Modifier.testTag("recording"), style = MaterialTheme.typography.titleMedium)
                    if (!locked) Text("\u25C0 ${str("common_cancel")}    \u25B2 \uD83D\uDD12", style = MaterialTheme.typography.labelMedium)
                }
                voice != null && draft != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!draft.video) AudioRow(VoiceState.DRAFT, voice)
                    Text("${clock(draft.seconds)}\n${megabytes(draft.bytes)}", Modifier.weight(1f).testTag("voice_size"), style = MaterialTheme.typography.labelSmall)
                    TextButton(onClick = voice.onDiscard, modifier = Modifier.testTag("voice_discard")) { Text(str("voice_discard")) }
                }
                else -> Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column {
                        TextField(
                            text, onText, Modifier.fillMaxWidth().testTag("compose_text"),
                            placeholder = { Text(str("msg_text_hint")) }, minLines = if (tall) 6 else 1, maxLines = 8,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            ),
                        )
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (photo != null) Image(
                                photo, contentDescription = str("mms_remove_photo"), contentScale = ContentScale.Crop,
                                modifier = Modifier.padding(start = 12.dp).size(48.dp).clickable(role = Role.Button, onClick = onRemovePhoto).testTag("remove_photo"),
                            )
                            if (photo != null && photoSize != null) Text(photoSize, Modifier.padding(start = 8.dp).testTag("photo_size"), style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.weight(1f))
                            if (photo == null) {
                                IconButton(onClick = { choosing = true }, modifier = Modifier.size(48.dp).testTag("attach")) { Icon(Icons.Filled.AttachFile, contentDescription = str("mms_attach")) }
                                IconButton(onClick = onCamera, modifier = Modifier.size(48.dp).testTag("compose_camera")) { Icon(Icons.Filled.PhotoCamera, contentDescription = str("mms_camera")) }
                            }
                        }
                    }
                }
            }
        }
        when {
            voice != null && recording != null && locked -> {
                IconButton(onClick = { voice.onStop(false) }, modifier = Modifier.size(48.dp).testTag("voice_discard")) { Icon(Icons.Filled.Delete, contentDescription = str("voice_discard")) }
                FilledIconButton(onClick = { voice.onStop(true); if (sendOnRelease) onSend() }, modifier = Modifier.padding(start = 4.dp).size(52.dp).testTag("record_send")) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = str("msg_send"))
                }
            }
            voice != null && draft == null && text.isBlank() && photo == null ->
                Box(Modifier.padding(start = 8.dp)) { MicButton(voice, onLock = { locked = true }, onReleased = { if (sendOnRelease) onSend() }) }
            else -> Row(verticalAlignment = Alignment.Bottom) {
                if (schedule != null) IconButton(onClick = schedule.onOpen, modifier = Modifier.size(48.dp).testTag("schedule")) {
                    Icon(Icons.Filled.Schedule, contentDescription = str("sched_button"))
                }
                SendButton(enabled, scheduled = schedule?.picked != null, onSend = onSend, onLongPress = schedule?.onOpen)
            }
        }
    }
    }
}

/**
 * Send, or with a time chosen, Schedule (a clock). Holding it opens the time sheet, as in Google Messages; a screen
 * reader offers that as the long-press action. Without [onLongPress] it behaves exactly like the plain Send button.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SendButton(enabled: Boolean, scheduled: Boolean, onSend: () -> Unit, onLongPress: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    val background = if (enabled) scheme.primary else scheme.onSurface.copy(alpha = 0.12f)
    val tint = if (enabled) scheme.onPrimary else scheme.onSurface.copy(alpha = 0.38f)
    Box(
        Modifier.padding(start = 8.dp).size(52.dp).clip(CircleShape).background(background)
            .combinedClickable(
                // Holding Send schedules, so it is off whenever sending is off (empty text, or not the default SMS app).
                enabled = enabled, role = Role.Button,
                onLongClickLabel = onLongPress?.let { str("sched_button") }, onLongClick = onLongPress,
                onClick = onSend,
            )
            .testTag("send"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (scheduled) Icons.Filled.Schedule else Icons.AutoMirrored.Filled.Send,
            contentDescription = str(if (scheduled) "sched_send_scheduled" else "msg_send"), tint = tint,
        )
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
