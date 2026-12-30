package com.mecres.smsorganizer.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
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
    /** Contact names of the chosen numbers, for the chips. */
    val names: Map<String, String> = emptyMap(),
    /** The user refused access to contacts, so the picker cannot open. */
    val contactsDenied: Boolean = false,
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
    /** Every contact with a phone number while the picker is open, else null. */
    picker: List<ContactNumber>? = null,
    onOpenPicker: () -> Unit = {},
    onPicked: (List<String>) -> Unit = {},
    onClosePicker: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /** Scheduled send; null hides it. */
    schedule: ScheduleControls? = null,
) {
    if (picker != null) {
        ContactPicker(picker, ToField.entries(state.to), onDone = onPicked, onCancel = onClosePicker)
        return
    }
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
            RecipientChips(ToField.chosen(state.to), state.names) { onTo(ToField.remove(state.to, it)) }
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    ToField.draft(state.to), { onTo(ToField.withDraft(state.to, it)) }, Modifier.weight(1f).testTag("compose_to"),
                    label = { Text(str("compose_to_label")) }, placeholder = { Text(str("compose_to")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                )
                IconButton(onClick = onOpenPicker, modifier = Modifier.size(48.dp).testTag("compose_pick")) {
                    Icon(Icons.Filled.Person, contentDescription = str("compose_pick_contacts"))
                }
            }
            if (state.contactsDenied) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(str("compose_contacts_denied"), Modifier.weight(1f).testTag("contacts_denied"), color = colors.dangerInk)
                    TextButton(onClick = onOpenSettings) { Text(str("common_open_settings")) }
                }
            }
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
            photo = photo, onAttach = onAttach, onRemovePhoto = onRemovePhoto, photoSize = photoSize, onCamera = onCamera, voice = voice, note = notice,
            fullPreview = state.toIsValid, sendOnRelease = state.isDefaultSmsApp && state.toIsValid, schedule = schedule,
        )
    }
}

/** The people already chosen; tapping a chip removes that one. Scrolls when there are many. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun RecipientChips(chosen: List<String>, names: Map<String, String>, onRemove: (Int) -> Unit) {
    if (chosen.isEmpty()) return
    FlowRow(
        Modifier.fillMaxWidth().heightIn(max = 112.dp).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        chosen.forEachIndexed { index, number ->
            val label = names[number] ?: number
            InputChip(
                selected = false, onClick = { onRemove(index) }, label = { Text(label) }, modifier = Modifier.testTag("to_chip_$number"),
                trailingIcon = { Icon(Icons.Filled.Close, contentDescription = str("compose_remove", label), Modifier.size(18.dp)) },
            )
        }
    }
}
