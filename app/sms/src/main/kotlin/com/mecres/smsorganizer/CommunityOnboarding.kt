package com.mecres.smsorganizer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.mecres.core.designsystem.LocalMecresColors
import com.mecres.core.ui.PageDots
import com.mecres.core.ui.str

/**
 * Community sharing, shown after the permissions (approved 1 Jan 2027): expense categories, message types, then the
 * history and the switch. The switch starts off where the law wants a yes first ([askFirst], e.g. EU and UK) and on
 * elsewhere; nothing is sent before Continue. The button is pinned under the scrolling text.
 */
@Composable
fun CommunityOnboarding(askFirst: Boolean, onChoice: (share: Boolean) -> Unit, onPrivacyPolicy: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    var share by rememberSaveable { mutableStateOf(!askFirst) }
    BackHandler(enabled = page > 0) { page-- }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (page) {
                0 -> SharedThing("comm_spend_title", "comm_spend_body", "comm_spend_privacy")
                1 -> SharedThing("comm_type_title", "comm_type_body", "comm_type_privacy")
                else -> {
                    Title("comm_history_title")
                    Body("comm_history_body")
                    Row(
                        Modifier.fillMaxWidth().background(LocalMecresColors.current.rowAlt, RoundedCornerShape(16.dp))
                            .toggleable(share, role = Role.Switch) { share = it }.padding(16.dp).testTag("comm_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(str("comm_toggle"), style = MaterialTheme.typography.titleSmall)
                            Text(str(if (share) "comm_toggle_on" else "comm_toggle_off"), style = MaterialTheme.typography.bodyMedium)
                        }
                        Switch(checked = share, onCheckedChange = null)
                    }
                    Text(str("comm_toggle_note"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PageDots(page, 3)
            if (page < 2) {
                Button(onClick = { page++ }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("comm_next")) { Text(str("comm_next")) }
            } else {
                TextButton(onClick = onPrivacyPolicy, modifier = Modifier.testTag("comm_privacy")) { Text(str("common_privacy_policy")) }
                Button(onClick = { onChoice(share) }, modifier = Modifier.fillMaxWidth().testTag("comm_continue")) { Text(str("comm_continue")) }
            }
        }
    }
}

@Composable
private fun SharedThing(title: String, body: String, privacy: String) {
    Text(str("comm_title"), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).semantics { heading() })
    Text(str("comm_subtitle"), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp))
    Text(str(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
    Body(body)
    Text(str(privacy), style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.fillMaxWidth().background(LocalMecresColors.current.rowAlt, RoundedCornerShape(12.dp)).padding(12.dp))
}

@Composable private fun Title(key: String) = Text(str(key), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp).semantics { heading() })
@Composable private fun Body(key: String) = Text(str(key), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 10.dp))
