package com.mecres.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable

/** Help and support (handoff S8): Contact support, Send feedback, divider, Mecres logo, version, © Mecres. */
@Composable
fun HelpAndSupportScreen(
    versionName: String, onContactSupport: () -> Unit, onSendFeedback: () -> Unit, modifier: Modifier = Modifier,
    copyrightYear: Int = java.time.Year.now().value,
    /** The Mecres logo, shown above the version line. */
    logo: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        ListItem(headlineContent = { Text(str("common_contact_support")) },
            modifier = Modifier.testTag("contact_support").clickable(onClick = onContactSupport))
        ListItem(headlineContent = { Text(str("common_send_feedback")) },
            modifier = Modifier.testTag("send_feedback").clickable(onClick = onSendFeedback))
        HorizontalDivider(Modifier.testTag("divider"))
        if (logo != null) Box(Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp).testTag("mecres_logo")) { logo() }
        Text(str("common_version", versionName), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp))
        Text(str("common_copyright", copyrightYear), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp, 4.dp))
    }
}

/** Body of the Contact support email: app, version, Android version and phone model; nothing else. */
object SupportEmail {
    fun body(appName: String, versionName: String, androidRelease: String, model: String): String =
        "\n\nApp: $appName\nVersion: $versionName\nAndroid: $androidRelease\nPhone: $model\n"
}
