package com.mecres.smsorganizer

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.mecres.core.ui.str

/** Asked once in the EU, EEA and UK, before anything is shared. Back leaves it unanswered, to ask next time. */
@Composable
fun ConsentCard(onChoice: (share: Boolean) -> Unit, onLater: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text(str("pp_consent_title")) },
        text = { Text(str("pp_consent_body")) },
        confirmButton = { TextButton(onClick = { onChoice(true) }, modifier = Modifier.testTag("consent_yes")) { Text(str("consent_allow")) } },
        dismissButton = { TextButton(onClick = { onChoice(false) }, modifier = Modifier.testTag("consent_no")) { Text(str("consent_deny")) } },
    )
}
