package com.mecres.smsorganizer.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str

/**
 * The sheet behind the paperclip: a round button for each kind of attachment, as in WhatsApp. Anything attached goes
 * as a picture message (MMS), which is in beta, so the sheet says so above the buttons (owner decision, 30 Dec 2026).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachPanel(onCamera: () -> Unit, onGallery: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp, top = 8.dp)) {
            MmsBetaNote(Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Choice("attach_camera", str("mms_camera"), Icons.Filled.PhotoCamera) { onDismiss(); onCamera() }
                Choice("attach_gallery", str("mms_gallery"), Icons.Filled.Image) { onDismiss(); onGallery() }
            }
        }
    }
}

/** A "Beta" badge and the line that picture messages may not work with some carriers. Wraps on narrow screens and large text. */
@Composable
internal fun MmsBetaNote(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().testTag("mms_beta"), verticalAlignment = Alignment.Top) {
        Text(
            str("mms_beta"),
            Modifier.background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp).testTag("mms_beta_badge"),
            color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.labelMedium,
        )
        Text(str("mms_beta_note"), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Choice(tag: String, label: String, icon: ImageVector, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(12.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(label, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
    }
}
