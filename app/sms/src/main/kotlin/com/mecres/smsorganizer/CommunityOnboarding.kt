package com.mecres.smsorganizer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str

/**
 * Community sharing explained before anything is shared (Arif, 29 Dec 2026): why it helps, what exactly is sent (a
 * made-up message before and after masking), and that everything sent can be seen and deleted.
 *
 * Where the law wants a yes first ([askFirst], e.g. EU and UK), the last page asks, with "Share" and "Not now" the
 * same size and weight and nothing chosen beforehand, so the choice is freely given. Elsewhere it tells the user that
 * sharing is on and offers "Turn off" just as prominently. Buttons are pinned under the scrolling text.
 */
@Composable
fun CommunityOnboarding(askFirst: Boolean, onChoice: (share: Boolean) -> Unit, onPrivacyPolicy: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = page > 0) { page-- }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Dots(page)
            when (page) {
                0 -> {
                    Title("comm_p1_title")
                    Body("comm_p1_body")
                    Body("comm_p1_body2")
                }
                1 -> {
                    Title("comm_p2_title")
                    Body("comm_p2_body")
                    Label("comm_p2_before")
                    Sample("comm_p2_example_before")
                    Label("comm_p2_after")
                    Sample("comm_p2_example_after")
                    Body("comm_p2_never")
                }
                else -> {
                    Title("comm_p3_title")
                    Body("comm_p3_body")
                    Body(if (askFirst) "comm_p3_ask" else "comm_p3_on")
                    TextButton(onClick = onPrivacyPolicy, modifier = Modifier.testTag("comm_privacy")) { Text(str("common_privacy_policy")) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (page < 2) {
                OutlinedButton(onClick = { page++ }, modifier = Modifier.weight(1f).testTag("comm_next")) { Text(str("comm_next")) }
            } else if (askFirst) {
                // Same kind of button, same size, side by side: neither answer is pushed.
                OutlinedButton(onClick = { onChoice(false) }, modifier = Modifier.weight(1f).testTag("comm_not_now")) { Text(str("comm_not_now")) }
                OutlinedButton(onClick = { onChoice(true) }, modifier = Modifier.weight(1f).testTag("comm_share")) { Text(str("comm_share")) }
            } else {
                OutlinedButton(onClick = { onChoice(false) }, modifier = Modifier.weight(1f).testTag("comm_turn_off")) { Text(str("comm_turn_off")) }
                OutlinedButton(onClick = { onChoice(true) }, modifier = Modifier.weight(1f).testTag("comm_continue")) { Text(str("comm_continue")) }
            }
        }
    }
}

@Composable private fun Title(key: String) = Text(str(key), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
@Composable private fun Body(key: String) = Text(str(key), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 10.dp))
@Composable private fun Label(key: String) = Text(str(key), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))

@Composable
private fun Sample(key: String) = Text(
    str(key), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)).padding(10.dp).testTag("sample_$key"),
)

@Composable
private fun Dots(page: Int) {
    Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(3) { i ->
            Box(Modifier.size(8.dp).background(if (i == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
        }
    }
}
