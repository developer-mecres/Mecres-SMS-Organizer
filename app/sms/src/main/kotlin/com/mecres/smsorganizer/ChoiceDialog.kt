package com.mecres.smsorganizer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.ThemeMode

@Composable
fun isDark(theme: ThemeMode): Boolean = when (theme) {
    ThemeMode.FOLLOW_PHONE -> isSystemInDarkTheme()
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
}

/** Status and navigation bar icons must contrast with the app's theme, which may differ from the phone's. */
@Composable
fun SystemBarIcons(window: android.view.Window, dark: Boolean) {
    androidx.compose.runtime.SideEffect {
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

/** One choice from a list. The rows scroll; Cancel stays pinned. */
@Composable
fun ChoiceDialog(
    title: String, options: List<Pair<String, Boolean>>, onPick: (Int) -> Unit, onDismiss: () -> Unit, note: String? = null,
    /** Shown under the last option, inside the scrolling list, so Cancel stays in view. */
    footer: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (note != null) Text(note, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                options.forEachIndexed { index, (label, selected) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { onPick(index) }.padding(vertical = 12.dp).testTag("choice_$index"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected, onClick = null)
                        Text(label, Modifier.padding(start = 12.dp))
                    }
                }
                footer?.invoke()
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(str("common_cancel")) } },
    )
}
