package com.mecres.smsorganizer.messages

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mecres.core.ui.str

/** The chosen photo, full screen, with a caption box and Send pinned below it. Closing removes the photo. */
@Composable
internal fun PhotoPreviewDialog(
    photo: ImageBitmap,
    size: String?,
    caption: String,
    onCaption: (String) -> Unit,
    enabled: Boolean,
    onSend: () -> Unit,
    onClose: () -> Unit,
    note: String? = null,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose, modifier = Modifier.size(48.dp).testTag("remove_photo")) {
                        Icon(Icons.Filled.Close, contentDescription = str("mms_remove_photo"))
                    }
                    if (size != null) Text(size, Modifier.testTag("photo_size"), style = MaterialTheme.typography.labelMedium)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Image(photo, contentDescription = str("msg_photo"), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
                if (note != null) Text(note, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
                    OutlinedTextField(caption, onCaption, Modifier.weight(1f).testTag("caption"), placeholder = { Text(str("msg_text_hint")) }, maxLines = 4)
                    FilledIconButton(onClick = onSend, enabled = enabled, modifier = Modifier.padding(start = 8.dp).size(52.dp).testTag("send")) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = str("msg_send"))
                    }
                }
            }
        }
    }
}
