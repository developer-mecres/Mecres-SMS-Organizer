package com.mecres.smsorganizer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str
import com.mecres.smsorganizer.finance.NoticeKind
import com.mecres.smsorganizer.finance.Subscription
import com.mecres.smsorganizer.finance.Subscriptions
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What the user can answer about a subscription. */
data class SubscriptionActions(
    val ignore: (String) -> Unit = {},
    val confirm: (String) -> Unit = {},
    val setReminder: (String, Boolean) -> Unit = { _, _ -> },
)

private fun price(s: Subscription) = moneyText(s.amount.amountMinor, s.amount.currency).orEmpty()

@Composable
private fun cadence(s: Subscription) = str("subs_${s.cadence.name.lowercase()}")

@Composable
private fun monthly(list: List<Subscription>) =
    Subscriptions.monthlyTotals(list).joinToString(" + ") { moneyText(it.amountMinor, it.currency).orEmpty() }

/** The row on the Finance overview that opens the list. */
@Composable
internal fun SubscriptionsCard(list: List<Subscription>, onOpen: () -> Unit) {
    val sure = list.filter { it.sure }
    Card(Modifier.fillMaxWidth().padding(16.dp, 8.dp).testTag("subs_card").clickable(onClick = onOpen)) {
        Row(Modifier.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Autorenew, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(str("subs_title"), style = MaterialTheme.typography.titleMedium)
                val next = sure.firstOrNull()
                Text(
                    if (next == null) str("subs_check_count", list.size) else str("subs_card_line", sure.size, next.name, dayText(next.nextDay)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (sure.isNotEmpty()) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(monthly(sure), fontWeight = FontWeight.Bold)
                    Text(str("subs_a_month"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun Header(title: String, onBack: () -> Unit) {
    val back = str("common_back")
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("subs_back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, back) }
        Text(title, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun Row(s: Subscription, onOpen: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(16.dp, 4.dp).testTag("sub_${s.name}").clickable(onClick = onOpen)) {
        Row(Modifier.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, fontWeight = FontWeight.Bold)
                Text(str("subs_next", dayText(s.nextDay)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(price(s), fontWeight = FontWeight.Bold)
                Text(cadence(s), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Label(key: String) =
    Text(str(key), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp))

/** Monthly total, what is coming up, and what the user is asked to check. */
@Composable
internal fun SubscriptionsScreen(list: List<Subscription>, onBack: () -> Unit, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.testTag("subs_screen")) {
        Header(str("subs_title"), onBack)
        val sure = list.filter { it.sure }
        val unsure = list.filter { !it.sure }
        LazyColumn(Modifier.weight(1f)) {
            if (list.isEmpty()) item { Text(str("subs_empty"), Modifier.padding(16.dp)) }
            if (sure.isNotEmpty()) {
                item("total") {
                    Column(Modifier.padding(16.dp, 4.dp)) {
                        Text(monthly(sure), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("subs_total"))
                        Text(str("subs_total_note", sure.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item("coming") { Label("subs_coming") }
                items(sure, key = { it.key }) { s -> Row(s) { onOpen(s.key) } }
            }
            if (unsure.isNotEmpty()) {
                item("check") { Label("subs_check") }
                items(unsure, key = { it.key }) { s -> Row(s) { onOpen(s.key) } }
            }
            item("note") { Text(str("subs_note"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
        }
    }
}

/** One subscription. Its answer buttons stay at the bottom while the texts above scroll. */
@Composable
internal fun SubscriptionDetail(s: Subscription, reminderOn: Boolean, actions: SubscriptionActions, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val year = LocalDate.now().year
    val zone = ZoneId.systemDefault()
    val paid = s.charges.filter { Instant.ofEpochMilli(it.atMillis).atZone(zone).year == year && it.money?.currency == s.amount.currency }
        .sumOf { it.money!!.amountMinor }
    Column(modifier.testTag("sub_detail")) {
        Header(s.name, onBack)
        LazyColumn(Modifier.weight(1f)) {
            item("facts") {
                Column(Modifier.padding(16.dp, 4.dp)) {
                    Text("${price(s)} · ${cadence(s)}", style = MaterialTheme.typography.headlineSmall)
                    Text(str("subs_next", dayText(s.nextDay)))
                    if (paid > 0) Text(str("subs_paid_year", moneyText(paid, s.amount.currency).orEmpty()), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (s.sure) item("remind") {
                Row(
                    Modifier.fillMaxWidth().toggleable(reminderOn, role = Role.Switch) { actions.setReminder(s.key, it) }.testTag("sub_remind").padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(str("subs_remind"), Modifier.weight(1f))
                    Switch(reminderOn, onCheckedChange = null)
                }
            }
            item("found") { Label("subs_found") }
            items(s.evidence.take(12)) { n ->
                Card(Modifier.fillMaxWidth().padding(16.dp, 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(n.body)
                        Text(
                            listOf(n.sender, dateOf(n.atMillis)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (s.evidence.any { it.kind != NoticeKind.CANCELLED }) item("cancel") {
                Text(str("subs_cancel_how"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
        }
        if (s.sure) {
            OutlinedButton(onClick = { actions.ignore(s.key); onBack() }, modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp).testTag("sub_ignore")) { Text(str("subs_not")) }
        } else {
            Button(onClick = { actions.confirm(s.key) }, modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, 0.dp).testTag("sub_confirm")) { Text(str("subs_yes")) }
            TextButton(onClick = { actions.ignore(s.key); onBack() }, modifier = Modifier.fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 4.dp).testTag("sub_ignore")) { Text(str("subs_not")) }
        }
    }
}
