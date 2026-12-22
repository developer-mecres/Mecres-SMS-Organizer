package com.mecres.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** The mood of the two smileys, the same in every Mecres app. Index 0 is happy, 1 is angry. */
object Mood {
    val faces = listOf("\uD83D\uDE0A", "\uD83D\uDE20")
    val answers = listOf("Happy", "Angry")
    fun answer(mood: Int): String? = answers.getOrNull(mood)

    /** Send is allowed with a mood, with text, or both. */
    fun canSend(mood: Int, text: String) = mood in answers.indices || text.isNotBlank()
}

/** Send feedback: two smileys (happy or angry) and an optional message. */
@Composable
fun FeedbackScreen(sending: Boolean, onSend: (mood: Int, text: String) -> Unit, modifier: Modifier = Modifier) {
    var mood by rememberSaveable { mutableStateOf(-1) }
    var text by rememberSaveable { mutableStateOf("") }
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(str("sup_how_like"), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Mood.faces.forEachIndexed { i, face ->
                FilterChip(
                    selected = mood == i, onClick = { mood = if (mood == i) -1 else i },
                    label = { Text(face, style = MaterialTheme.typography.headlineSmall) },
                    modifier = Modifier.testTag("mood_$i"),
                )
            }
        }
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp).testTag("feedback_text"),
            placeholder = { Text(str("fb_hint")) }, label = { Text(str("sup_your_feedback")) },
        )
        Button(onClick = { onSend(mood, text) }, enabled = !sending && Mood.canSend(mood, text), modifier = Modifier.fillMaxWidth().testTag("feedback_send")) {
            Text(str("common_send_feedback"))
        }
    }
}
