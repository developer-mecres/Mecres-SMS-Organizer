package com.mecres.smsorganizer.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mecres.core.designsystem.LocalMecresColors
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.ContactNumber

data class ComposeUiState(
    val to: String = "",
    val body: String = "",
    val suggestions: List<ContactNumber> = emptyList(),
    val toIsValid: Boolean = false,
    val isDefaultSmsApp: Boolean = true,
    /** How many people the message goes to. */
    val recipients: Int = 0,
)

@Composable
fun ComposeScreen(
    state: ComposeUiState,
    onBack: () -> Unit,
    onTo: (String) -> Unit,
    onPick: (ContactNumber) -> Unit,
    onBody: (String) -> Unit,
    onSend: () -> Unit,
    onMakeDefault: () -> Unit,
    photo: ImageBitmap? = null,
    photoSize: String? = null,
    onCamera: () -> Unit = {},
    voice: VoiceControls? = null,
    onAttach: () -> Unit = {},
    onRemovePhoto: () -> Unit = {},
    notice: String? = null,
) {
    val colors = LocalMecresColors.current
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).clipToBounds()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, modifier = Modifier.testTag("compose_back")) { Text(str("common_back")) }
                Text(str("new_message"), style = MaterialTheme.typography.titleLarge)
            }
            if (!state.isDefaultSmsApp) {
                Row(Modifier.fillMaxWidth().background(colors.dangerBg).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(str("perm_set_default"), Modifier.weight(1f), color = colors.dangerInk)
                    TextButton(onClick = onMakeDefault) { Text(str("role_set")) }
                }
            }
            OutlinedTextField(
                state.to, onTo, Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag("compose_to"), label = { Text(str("compose_to_label")) },
                placeholder = { Text(str("compose_to")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            )
            if (state.recipients > 1) Text(str("mms_group_to", state.recipients), Modifier.padding(horizontal = 16.dp).testTag("group_to"))
            LazyColumn(Modifier.weight(1f)) {
                items(state.suggestions) { c ->
                    ListItem(
                        headlineContent = { Text(c.name) }, supportingContent = { Text(c.number) },
                        modifier = Modifier.clickable(role = Role.Button) { onPick(c) }.testTag("suggestion_${c.number}"),
                    )
                }
            }
        }
        if (notice != null) Text(notice, Modifier.padding(horizontal = 16.dp).testTag("notice"), color = colors.dangerInk)
        Composer(
            state.body, onBody, enabled = state.isDefaultSmsApp && state.toIsValid && (state.body.isNotBlank() || photo != null || voice?.state?.draft != null), onSend = onSend,
            photo = photo, onAttach = onAttach, onRemovePhoto = onRemovePhoto, photoSize = photoSize, onCamera = onCamera, voice = voice,
        )
    }
}
