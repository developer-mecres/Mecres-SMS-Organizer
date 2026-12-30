package com.mecres.smsorganizer.schedule

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import com.mecres.core.common.reporting
import com.mecres.core.ui.str
import com.mecres.smsorganizer.ResourceStrings
import com.mecres.smsorganizer.SimGate
import com.mecres.smsorganizer.messages.CustomTimeDialog
import com.mecres.smsorganizer.messages.EditScheduledDialog
import com.mecres.smsorganizer.messages.ExactTimingDialog
import com.mecres.smsorganizer.messages.QuickPickUi
import com.mecres.smsorganizer.messages.ScheduleControls
import com.mecres.smsorganizer.messages.ScheduleSheet
import com.mecres.smsorganizer.messages.ScheduledActionsSheet
import com.mecres.smsorganizer.messages.ScheduledTone
import com.mecres.smsorganizer.messages.ScheduledUi
import com.mecres.smsorganizer.messages.SimDialog
import com.mecres.smsorganizer.telephony.ContactNames
import com.mecres.smsorganizer.telephony.Sims
import java.io.File
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** A chosen time waiting in a composer, and whether it came from a quick pick (for analytics). */
data class SchedulePick(val at: Long, val quick: Boolean)

/**
 * The screen side of scheduled send, shared by a conversation, New message and Scheduled messages: the chosen time
 * per composer ([draftKey]), the sheets and dialogs that are open, and the actions on scheduled texts. Lives with
 * the activity; the chosen times live in [picks], so they survive rotation.
 */
class ScheduleController(
    val context: Context,
    val scheduled: ScheduledSends,
    private val contacts: ContactNames,
    private val scope: CoroutineScope,
    val openExactSettings: () -> Unit,
) {
    private val strings = ResourceStrings(context)
    val format = ScheduleFormat(context)

    /** What a sheet or dialog is for: a composer's draft, or scheduled texts already saved. */
    sealed interface Target {
        data class Draft(val key: String) : Target
        data class Items(val ids: List<String>) : Target
    }

    var sheet by mutableStateOf<Target?>(null)
    var custom by mutableStateOf<Target?>(null)
    var exactThen by mutableStateOf<(() -> Unit)?>(null)
    /** The scheduled text whose actions are open, and whether they apply to its whole batch (from the list). */
    var actions by mutableStateOf<Pair<ScheduledUi, Boolean>?>(null)
    var editing by mutableStateOf<ScheduledUi?>(null)
    var simFor by mutableStateOf<ScheduledUi?>(null)

    fun controls(key: String, current: Map<String, SchedulePick>): ScheduleControls =
        ScheduleControls(current[key]?.let { format.whenText(it.at) }, onOpen = { sheet = Target.Draft(key) }, onClear = { picks.value = picks.value - key })

    /**
     * Schedules a composer's draft at its chosen time: asks for exact timing first when needed, then the SIM (as Send
     * does). [onScheduled] clears the composer; nothing is cleared when it could not be scheduled.
     */
    fun schedule(key: String, people: List<String>, text: String, photo: File?, threadId: Long?, sims: SimGate, onScheduled: () -> Unit) {
        val pick = picks.value[key] ?: return
        val go = {
            sims.run { subId ->
                scope.launch {
                    val result = scheduled.schedule(people, text, pick.at, subId, photo, threadId, pick.quick)
                    if (result is ScheduleResult.Scheduled) {
                        picks.value = picks.value - key
                        onScheduled()
                    }
                    toast(result)
                }
            }
        }
        if (scheduled.shouldAskExact()) exactThen = go else go()
    }

    fun onExactAllow() {
        val then = exactThen ?: return
        exactThen = null
        scheduled.exactAsked = true
        reporting("ScheduleController.exact") { openExactSettings() }
        then()
    }

    fun onExactNotNow() {
        val then = exactThen ?: return
        exactThen = null
        scheduled.exactAsked = true
        then()
    }

    fun pick(target: Target, at: Long, quick: Boolean) {
        sheet = null
        custom = null
        when (target) {
            is Target.Draft -> picks.value = picks.value + (target.key to SchedulePick(at, quick))
            is Target.Items -> scope.launch { toast(scheduled.reschedule(target.ids, at), moved = true) }
        }
    }

    fun sendNow(item: ScheduledUi) { actions = null; scope.launch { scheduled.sendNow(item.ids) } }
    fun delete(item: ScheduledUi) {
        actions = null
        scope.launch { if (scheduled.cancel(item.ids) > 0) show(strings.get("sched_deleted")) }
    }
    fun saveEdit(item: ScheduledUi, text: String) {
        editing = null
        scope.launch { if (scheduled.edit(item.ids, text) > 0) show(strings.get("sched_updated")) }
    }
    fun changeSim(item: ScheduledUi, subId: Int) {
        simFor = null
        scope.launch { scheduled.changeSim(item.ids, subId); scheduled.run() }
    }

    private fun toast(result: ScheduleResult, moved: Boolean = false) {
        val text = when (result) {
            is ScheduleResult.Scheduled -> {
                val at = format.whenText(result.items.first().dueAt)
                when {
                    moved -> strings.get("sched_moved", at)
                    result.items.size > 1 -> strings.get("sched_done_several", result.items.size, at)
                    else -> strings.get("sched_done", at)
                }
            }
            is ScheduleResult.Invalid -> strings.get(if (result.check == TimeCheck.TOO_FAR) "sched_too_far" else "sched_too_soon")
            ScheduleResult.Empty -> strings.get("sched_empty")
            ScheduleResult.TooMany -> strings.get("sched_too_many")
            ScheduleResult.NoRecipients -> strings.get("sched_no_recipients")
            ScheduleResult.TooLong, ScheduleResult.Busy, ScheduleResult.NotFound, ScheduleResult.SaveFailed -> strings.get("sched_failed")
        }
        show(text)
    }

    private fun show(text: String) = reporting("ScheduleController.toast") { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }

    /** A contact's name, else the number (the address book is read once and kept by [ContactNames]). */
    fun name(address: String): String = reporting("ScheduleController.name") { contacts.nameFor(address) }.getOrNull() ?: address

    /** One [ScheduledUi] per batch, for a conversation ([wholeBatch] false: per person) or the list (true). */
    fun ui(batch: List<ScheduledMessage>, wholeBatch: Boolean, now: Long = System.currentTimeMillis()): ScheduledUi {
        val first = batch.first()
        val people = first.batch.map(::name)
        val worst = batch.firstOrNull { it.state == ScheduleState.FAILED } ?: batch.firstOrNull { it.needsUser } ?: first
        val tone = when {
            worst.state == ScheduleState.FAILED -> ScheduledTone.FAILED
            worst.needsUser -> ScheduledTone.NEEDS_YOU
            else -> ScheduledTone.WAITING
        }
        val detail = when {
            wholeBatch && batch.size > 1 -> batch.joinToString("\n") { "${name(it.address)}: ${status(it, now)}" }
            people.size > 1 -> strings.get("sched_separate", people.size)
            else -> null
        }
        return ScheduledUi(
            key = if (wholeBatch) first.batchId else batch.joinToString("|") { it.id },
            ids = batch.map { it.id },
            title = people.joinToString(", "),
            body = first.body,
            status = status(worst, now),
            tone = tone,
            hasPhoto = first.attachment != null,
            detail = detail,
        )
    }

    fun status(item: ScheduledMessage, now: Long = System.currentTimeMillis()): String = when (item.state) {
        ScheduleState.PENDING -> {
            val sims = Sims.active(context)
            val sim = sims.takeIf { it.size > 1 }?.firstOrNull { it.subId == item.subId }?.let { strings.get("set_sim_n", it.slot + 1) }
            val base = if (sim != null) strings.get("sched_status_pending_sim", format.whenText(item.dueAt, now), sim) else strings.get("sched_status_pending", format.whenText(item.dueAt, now))
            if (!ScheduleAlarm.canBeExact(context)) base + " · " + strings.get("sched_may_be_late") else base
        }
        ScheduleState.SENDING -> strings.get("sched_status_sending")
        ScheduleState.WAITING_SERVICE -> strings.get("sched_status_waiting", format.time(item.dueAt), format.time(item.dueAt + ScheduleRules.SERVICE_WAIT_MILLIS))
        ScheduleState.LATE_ASK -> strings.get("sched_status_late")
        ScheduleState.SIM_MISSING -> strings.get("sched_status_sim")
        ScheduleState.FAILED -> strings.get("sched_status_failed")
    }

    fun quickPicks(now: Long = System.currentTimeMillis()): List<Pair<QuickPickUi, Long>> =
        ScheduleRules.quickPicks(now, ZoneId.systemDefault()).map { pick ->
            val label = strings.get(
                when (pick.kind) {
                    QuickPickKind.LATER_TODAY -> "sched_quick_later"
                    QuickPickKind.TONIGHT -> "sched_quick_tonight"
                    QuickPickKind.TOMORROW_MORNING -> "sched_quick_tomorrow_morning"
                    QuickPickKind.TOMORROW_EVENING -> "sched_quick_tomorrow_evening"
                    QuickPickKind.NEXT_MONDAY -> "sched_quick_monday"
                },
            )
            QuickPickUi(label, format.pickTime(pick.at, now)) to pick.at
        }

    fun check(at: Long): String? = when (ScheduleRules.check(at, System.currentTimeMillis())) {
        TimeCheck.OK -> null
        TimeCheck.TOO_SOON -> strings.get("sched_too_soon")
        TimeCheck.TOO_FAR -> strings.get("sched_too_far")
    }

    companion object {
        /** The chosen times of every composer, kept for the life of the process so a rotation keeps them. */
        val picks = MutableStateFlow<Map<String, SchedulePick>>(emptyMap())
        fun draftKey(threadId: Long?) = if (threadId == null) "compose" else "thread:$threadId"
    }
}

/** Every sheet and dialog of scheduled send, drawn over the current screen. */
@Composable
fun ScheduleOverlays(c: ScheduleController) {
    c.sheet?.let { target ->
        val picks = remember(target) { c.quickPicks() }
        val retiming = target is ScheduleController.Target.Items
        ScheduleSheet(
            title = str(if (retiming) "sched_change_time" else "sched_title"),
            picks = picks.map { it.first },
            note = if (ScheduleAlarm.canBeExact(c.context)) null else str("sched_note_inexact"),
            onPick = { i -> c.pick(target, picks[i].second, quick = true) },
            onCustom = { c.sheet = null; c.custom = target },
            onDismiss = { c.sheet = null },
        )
    }
    c.custom?.let { target ->
        val initial = remember(target) {
            when (target) {
                is ScheduleController.Target.Draft -> ScheduleController.picks.value[target.key]?.at
                is ScheduleController.Target.Items -> c.scheduled.items.value.firstOrNull { it.id in target.ids }?.dueAt
            } ?: c.quickPicks().firstOrNull { it.first.label.isNotEmpty() }?.second ?: (System.currentTimeMillis() + 3_600_000)
        }
        CustomTimeDialog(initial, ZoneId.systemDefault(), check = c::check, onSet = { c.pick(target, it, quick = false) }, onDismiss = { c.custom = null })
    }
    if (c.exactThen != null) ExactTimingDialog(onAllow = c::onExactAllow, onNotNow = c::onExactNotNow)
    c.actions?.let { (item, _) ->
        val note = if (item.ids.size > 1) str("sched_everyone", item.ids.size) else null
        ScheduledActionsSheet(
            item, note, retry = item.tone == ScheduledTone.FAILED, canChangeSim = remember { Sims.active(c.context).size > 1 },
            onSendNow = { c.sendNow(item) },
            onEdit = { c.actions = null; c.editing = item },
            onTime = { c.actions = null; c.sheet = ScheduleController.Target.Items(item.ids) },
            onSim = { c.actions = null; c.simFor = item },
            onDelete = { c.delete(item) },
            onDismiss = { c.actions = null },
        )
    }
    c.editing?.let { item -> EditScheduledDialog(item.body, onSave = { c.saveEdit(item, it) }, onDismiss = { c.editing = null }) }
    c.simFor?.let { item ->
        val sims = remember { Sims.active(c.context) }
        SimDialog(sims.map { it.subId to "${str("set_sim_n", it.slot + 1)} · ${it.name}" }, onPick = { c.changeSim(item, it) }, onDismiss = { c.simFor = null })
    }
}

/** The Scheduled messages rows in Settings. */
@Composable
fun ScheduleSettingsRows(c: ScheduleController, count: Int, onOpenList: () -> Unit) {
    val context = c.context
    var late by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(c.scheduled.lateRule.name) }
    var notify by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(c.scheduled.notifySent) }
    var choosing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val exact = ScheduleAlarm.canBeExact(context)
    ListItem(
        headlineContent = { Text(str("sched_list_title")) },
        supportingContent = { Text(str("sched_card_title", count)) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.testTag("settings_scheduled").clickable(onClick = onOpenList),
    )
    ListItem(
        headlineContent = { Text(str("sched_exact_row")) },
        supportingContent = { Text(str(if (exact) "sched_exact_on" else "sched_exact_off")) },
        trailingContent = if (exact || ScheduleAlarm.permissionIntent(context) == null) null else ({ TextButton(onClick = { c.scheduled.exactAsked = true; c.openExactSettings() }) { Text(str("sched_exact_allow_short")) } }),
        modifier = Modifier.testTag("settings_exact"),
    )
    val lateKey = when (LateRule.valueOf(late)) { LateRule.SEND_IF_UNDER_HOUR -> "sched_late_hour"; LateRule.ALWAYS_SEND -> "sched_late_send"; LateRule.ALWAYS_ASK -> "sched_late_ask" }
    ListItem(
        headlineContent = { Text(str("sched_late_row")) },
        supportingContent = { Text(str(lateKey), Modifier.testTag("settings_late_value")) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.testTag("settings_late").clickable { choosing = true },
    )
    ListItem(
        headlineContent = { Text(str("sched_notify_row")) },
        supportingContent = { Text(str("sched_notify_sub")) },
        trailingContent = { Switch(checked = notify, onCheckedChange = null) },
        modifier = Modifier.testTag("settings_notify_sent").toggleable(value = notify, role = Role.Switch) { notify = it; c.scheduled.notifySent = it },
    )
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(str("sched_late_row")) },
        text = {
            androidx.compose.foundation.layout.Column {
                for (rule in LateRule.entries) {
                    val key = when (rule) { LateRule.SEND_IF_UNDER_HOUR -> "sched_late_hour"; LateRule.ALWAYS_SEND -> "sched_late_send"; LateRule.ALWAYS_ASK -> "sched_late_ask" }
                    TextButton(onClick = { late = rule.name; c.scheduled.lateRule = rule; choosing = false }, modifier = Modifier.testTag("late_${rule.name}")) {
                        Text((if (rule.name == late) "\u2713 " else "") + str(key))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text(str("common_cancel")) } },
    )
}
