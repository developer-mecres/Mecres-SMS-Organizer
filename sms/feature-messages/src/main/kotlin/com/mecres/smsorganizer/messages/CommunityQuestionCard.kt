package com.mecres.smsorganizer.messages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.Category

/**
 * A community question about a message (Arif, 29 Dec 2026). Open: the choices with no counts, so the first answers
 * are not nudged. Disputed: the categories people chose with how many chose each, and "Something else".
 */
data class CommunityQuestionUi(val disputed: Boolean, val options: List<Pair<Category, Int?>>)

/** The question card shown above a conversation's messages. "Not now" is always on it and as easy to reach. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommunityQuestionCard(question: CommunityQuestionUi, onAnswer: (Category) -> Unit, onOther: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth().testTag("community_question")) {
        Column(Modifier.padding(12.dp)) {
            Row {
                CommunityMark(com.mecres.smsorganizer.model.CategoryOrigin.COMMUNITY, Modifier.padding(end = 8.dp, top = 2.dp), size = 18.dp, decorative = true)
                Text(str(if (question.disputed) "q_dispute" else "q_msg_open"), style = MaterialTheme.typography.titleSmall)
            }
            if (!question.disputed) Text(str("q_msg_why"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((category, votes) in question.options) {
                    val name = str("chip_${category.name.lowercase()}")
                    val label = if (votes != null) str("q_votes", name, votes) else name
                    val spoken = if (votes != null) str("q_votes_a11y", name, votes) else name
                    OutlinedButton(
                        onClick = { onAnswer(category) },
                        modifier = Modifier.semantics { contentDescription = spoken }.testTag("q_option_${category.name.lowercase()}"),
                    ) { Text(label) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                if (question.disputed) TextButton(onClick = onOther, modifier = Modifier.testTag("q_other")) { Text(str("q_other")) }
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("q_not_now")) { Text(str("q_not_now")) }
            }
        }
    }
}
