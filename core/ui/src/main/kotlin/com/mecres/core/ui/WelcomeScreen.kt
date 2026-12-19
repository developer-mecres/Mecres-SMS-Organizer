package com.mecres.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

data class WelcomeCard(val title: String, val body: String)

/** Welcome (handoff S7): language pill, logo, app name, one line, Ad-free badge, three cards, privacy link, Get started. */
@Composable
fun WelcomeScreen(
    appName: String,
    tagline: String,
    cards: List<WelcomeCard>,
    adFreeNote: String,
    onLanguage: () -> Unit,
    onPrivacyPolicy: () -> Unit,
    onGetStarted: () -> Unit,
    modifier: Modifier = Modifier,
    logo: @Composable () -> Unit = {},
) {
    // The cards scroll; the privacy link and Get started stay pinned at the bottom so they are always reachable.
    Column(modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AssistChip(onClick = onLanguage, label = { Text(str("common_change_language")) },
                leadingIcon = { Icon(Icons.Filled.Language, contentDescription = null) }, modifier = Modifier.align(Alignment.End).testTag("language_pill"))
            logo()
            Text(appName, style = MaterialTheme.typography.headlineMedium)
            Text(tagline, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AssistChip(onClick = {}, label = { Text(str("common_ad_free_badge")) })
            cards.forEachIndexed { i, c ->
                Card(Modifier.fillMaxWidth().testTag("welcome_card_$i")) {
                    Column(Modifier.padding(16.dp)) {
                        Text(c.title, style = MaterialTheme.typography.titleMedium)
                        Text(c.body, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Text(adFreeNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.fillMaxWidth().padding(20.dp, 0.dp, 20.dp, 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            TextButton(onClick = onPrivacyPolicy, modifier = Modifier.testTag("privacy_link")) { Text(str("common_privacy_policy")) }
            Button(onClick = onGetStarted, modifier = Modifier.fillMaxWidth().testTag("get_started")) { Text(str("common_get_started")) }
        }
    }
}
