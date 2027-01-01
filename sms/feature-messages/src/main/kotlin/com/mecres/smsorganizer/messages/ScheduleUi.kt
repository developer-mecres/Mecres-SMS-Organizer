package com.mecres.smsorganizer.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mecres.core.designsystem.LocalMecresColors
import com.mecres.core.ui.str
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * Scheduled send in the composer (owner request, 30 Dec 2026; mockup "Scheduled send"). [picked] is the chosen time,
 * already written out ("Tomorrow, 9:00 AM"), or null. [onOpen] opens the time sheet; holding Send does the same.
 */
data class ScheduleControls(val picked: String?, val onOpen: () -> Unit, val onClear: () -> Unit)

/** One quick pick on the sheet: its name ("Tomorrow morning") and when ("Thu 9:00 AM"). */
data class QuickPickUi(val label: String, val time: String)

enum class ScheduledTone { WAITING, NEEDS_YOU, FAILED }

/** A scheduled text in a conversation, or one batch in the Scheduled messages list. Texts are written by the app. */
data class ScheduledUi(
    val key: String,
    val ids: List<String>,
    val title: String,
    val body: String,
    val status: String,
    val tone: ScheduledTone,
    val hasPhoto: Boolean,
    /** "Also going to Imran and Sara as separate texts", or per-person states in the list. */
    val detail: String?,
)

/** The chosen time above the typing box: tap to change it, the cross to send normally again. */
@Composable
fun ScheduledChip(schedule: ScheduleControls) {
    val picked = schedule.picked ?: return
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        AssistChip(
            onClick = schedule.onOpen, label = { Text(picked, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Schedule, contentDescription = null, Modifier.size(18.dp)) },
            modifier = Modifier.weight(1f, fill = false).testTag("schedule_chip"),
        )
        IconButton(onClick = schedule.onClear, modifier = Modifier.size(48.dp).testTag("schedule_clear")) {
            Icon(Icons.Filled.Close, contentDescription = str("sched_clear"))
        }
    }
}

/** Quick picks, then Pick date and time. The rows are the buttons, so nothing is out of reach on a small screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleSheet(title: String, picks: List<QuickPickUi>, note: String?, onPick: (Int) -> Unit, onCustom: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.testTag("schedule_sheet")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(title, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
            picks.forEachIndexed { index, pick ->
                ListItem(
                    leadingContent = { Icon(Icons.Filled.Schedule, contentDescription = null) },
                    headlineContent = { Text(pick.label) },
                    trailingContent = { Text(pick.time, style = MaterialTheme.typography.labelLarge) },
                    modifier = Modifier.clickable(role = Role.Button) { onPick(index) }.testTag("quick_pick_$index"),
                )
            }
            ListItem(
                leadingContent = { Icon(Icons.Filled.Edit, contentDescription = null) },
                headlineContent = { Text(str("sched_pick_custom")) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                modifier = Modifier.clickable(role = Role.Button, onClick = onCustom).testTag("quick_pick_custom"),
            )
            if (note != null) Text(note, Modifier.padding(horizontal = 24.dp, vertical = 8.dp).testTag("schedule_note"), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Pick date and time: a calendar from today to a year ahead, then the time. [check] returns an error to show (too
 * soon, too far) or null; Set is off while there is one. Both steps keep their buttons visible (dialog buttons).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomTimeDialog(initial: Long, zone: ZoneId, check: (Long) -> String?, onSet: (Long) -> Unit, onDismiss: () -> Unit) {
    val start = Instant.ofEpochMilli(initial).atZone(zone)
    val today = Instant.now().atZone(zone).toLocalDate()
    var choosingTime by rememberSaveable { mutableStateOf(false) }
    val dates = rememberDatePickerState(
        initialSelectedDateMillis = start.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val day = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()
                return !day.isBefore(today) && !day.isAfter(today.plusDays(365))
            }
            override fun isSelectableYear(year: Int): Boolean = year in today.year..today.year + 1
        },
    )
    val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    val times = rememberTimePickerState(start.hour, start.minute, is24)
    val day = dates.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() } ?: start.toLocalDate()
    val chosen = ZonedDateTime.of(day, LocalTime.of(times.hour, times.minute), zone).toInstant().toEpochMilli()
    val error = check(chosen)
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("custom_time"),
        title = { Text(str("sched_pick_custom")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!choosingTime) DatePicker(dates, title = null, headline = null, showModeToggle = false, modifier = Modifier.testTag("date_picker"))
                else {
                    TimePicker(times, Modifier.testTag("time_picker"))
                    Text(error ?: "", Modifier.padding(top = 8.dp).testTag("time_error"), color = LocalMecresColors.current.dangerInk)
                }
            }
        },
        confirmButton = {
            if (!choosingTime) TextButton(onClick = { choosingTime = true }, enabled = dates.selectedDateMillis != null, modifier = Modifier.testTag("date_next")) { Text(str("sched_next")) }
            else TextButton(onClick = { onSet(chosen) }, enabled = error == null, modifier = Modifier.testTag("time_set")) { Text(str("sched_set_time")) }
        },
        dismissButton = {
            if (choosingTime) TextButton(onClick = { choosingTime = false }) { Text(str("sched_back")) }
            else TextButton(onClick = onDismiss) { Text(str("common_cancel")) }
        },
    )
}

/** Asked once, the first time someone schedules, when the phone needs the user's OK for exact timing. */
@Composable
fun ExactTimingDialog(onAllow: () -> Unit, onNotNow: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNotNow,
        modifier = Modifier.testTag("exact_dialog"),
        title = { Text(str("sched_exact_title")) },
        text = { Text(str("sched_exact_body"), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = onAllow, modifier = Modifier.testTag("exact_allow")) { Text(str("sched_exact_allow")) } },
        dismissButton = { TextButton(onClick = onNotNow, modifier = Modifier.testTag("exact_not_now")) { Text(str("sched_not_now")) } },
    )
}

/** The dashed-outline bubble at the bottom of a conversation. Tap for Send now, Edit, Change time, Change SIM, Delete. */
@Composable
fun ScheduledBubble(item: ScheduledUi, onTap: () -> Unit) {
    val colors = LocalMecresColors.current
    val edge = when (item.tone) { ScheduledTone.WAITING -> MaterialTheme.colorScheme.primary; ScheduledTone.NEEDS_YOU -> colors.warn; ScheduledTone.FAILED -> colors.dangerInk }
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.widthIn(max = 480.dp)
                .background(if (item.tone == ScheduledTone.FAILED) colors.dangerBg else Color.Transparent, RoundedCornerShape(16.dp))
                .border(2.dp, edge, RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = onTap)
                .padding(12.dp).testTag("scheduled_${item.key}"),
        ) {
            if (item.hasPhoto) Text(str("sched_photo_beta"), style = MaterialTheme.typography.labelMedium)
            if (item.body.isNotEmpty()) Text(item.body)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(toneIcon(item.tone), contentDescription = null, tint = edge, modifier = Modifier.size(16.dp))
                Text(item.status, Modifier.padding(start = 6.dp).testTag("scheduled_status_${item.key}"), color = edge, style = MaterialTheme.typography.labelMedium)
            }
            item.detail?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall) }
        }
    }
}

private fun toneIcon(tone: ScheduledTone): ImageVector = when (tone) { ScheduledTone.WAITING -> Icons.Filled.Schedule; else -> Icons.Filled.Warning }

/** What can be done with a scheduled text. Each row is a button, so the sheet scrolls and nothing is cut off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduledActionsSheet(
    item: ScheduledUi, note: String?, retry: Boolean, canChangeSim: Boolean,
    onSendNow: () -> Unit, onEdit: () -> Unit, onTime: () -> Unit, onSim: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.testTag("scheduled_actions")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(item.title, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.status, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
            if (note != null) Text(note, Modifier.padding(horizontal = 24.dp, vertical = 4.dp).testTag("scheduled_actions_note"), style = MaterialTheme.typography.bodySmall)
            action(if (retry) Icons.Filled.Refresh else Icons.AutoMirrored.Filled.Send, str(if (retry) "sched_retry" else "sched_send_now"), "sched_act_now", onSendNow)
            action(Icons.Filled.Edit, str("sched_edit"), "sched_act_edit", onEdit)
            action(Icons.Filled.Schedule, str("sched_change_time"), "sched_act_time", onTime)
            if (canChangeSim) action(Icons.Filled.SimCard, str("sched_change_sim"), "sched_act_sim", onSim)
            action(Icons.Filled.Delete, str("sched_delete"), "sched_act_delete", onDelete, LocalMecresColors.current.dangerInk)
        }
    }
}

@Composable
private fun action(icon: ImageVector, label: String, tag: String, onClick: () -> Unit, tint: Color = Color.Unspecified) {
    ListItem(
        leadingContent = { Icon(icon, contentDescription = null, tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else tint) },
        headlineContent = { Text(label, color = if (tint == Color.Unspecified) Color.Unspecified else tint) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).testTag(tag),
    )
}

@Composable
fun EditScheduledDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("sched_edit")) },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(max = 240.dp).testTag("sched_edit_text"), minLines = 3) },
        confirmButton = { TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank(), modifier = Modifier.testTag("sched_edit_save")) { Text(str("common_save")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("common_cancel")) } },
    )
}

/** All scheduled texts, one card per batch, those that need the user first. */
@Composable
fun ScheduledMessagesScreen(items: List<ScheduledUi>, onBack: () -> Unit, onTap: (ScheduledUi) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str("common_back")) }
            Text(str("sched_list_title"), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (items.isEmpty()) {
            Text(str("sched_list_empty"), Modifier.padding(24.dp).testTag("sched_empty"))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.key }) { item ->
                val colors = LocalMecresColors.current
                Surface(
                    shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).clickable(role = Role.Button) { onTap(item) }.testTag("sched_item_${item.key}"),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text((if (item.hasPhoto) str("sched_photo_beta") + " · " else "") + item.body, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        val tint = when (item.tone) { ScheduledTone.WAITING -> MaterialTheme.colorScheme.primary; ScheduledTone.NEEDS_YOU -> colors.warn; ScheduledTone.FAILED -> colors.dangerInk }
                        Text(item.status, Modifier.padding(top = 4.dp), color = tint, style = MaterialTheme.typography.labelLarge)
                        item.detail?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium) }
                    }
                }
            }
            item { Spacer(Modifier.heightIn(min = 24.dp)) }
        }
    }
}

/** The card at the top of Messages while texts are scheduled. */
@Composable
fun ScheduledCard(title: String, subtitle: String, needsYou: Boolean, onOpen: () -> Unit) {
    ListItem(
        leadingContent = { Icon(if (needsYou) Icons.Filled.Warning else Icons.Filled.Schedule, contentDescription = null, tint = if (needsYou) LocalMecresColors.current.warn else MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.padding(horizontal = 12.dp).clickable(role = Role.Button, onClick = onOpen).testTag("scheduled_card"),
    )
}
