package com.mecres.smsorganizer.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.PermissionsScreen
import com.mecres.core.ui.WelcomeCard
import com.mecres.core.ui.WelcomeScreen
import com.mecres.core.ui.str

/** Welcome (Battery Doctor style, Arif): three cards, ad-free text from the approved wording. */
@Composable
fun OnboardingWelcome(onGetStarted: () -> Unit, onLanguage: () -> Unit, onPrivacyPolicy: () -> Unit, logo: @Composable () -> Unit = {}) {
    WelcomeScreen(
        appName = str("product_name"),
        tagline = str("onb_tagline"),
        cards = listOf(
            WelcomeCard(str("common_no_ads_title"), str("onb_card_noads")),
            WelcomeCard(str("onb_card_phone"), str("onb_card_phone_body")),
            WelcomeCard(str("onb_card_help"), str("onb_card_help_body")),
        ),
        adFreeNote = str("common_ad_free_full"),
        onLanguage = onLanguage, onPrivacyPolicy = onPrivacyPolicy, onGetStarted = onGetStarted,
        logo = logo,
    )
}

@Composable
fun OnboardingPermissions(vm: OnboardingViewModel, onRequest: (SystemRequest) -> Unit, onFinish: () -> Unit) {
    val state by vm.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp, 16.dp, 16.dp, 0.dp)) {
            Text(str("perm_title"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("perm_title"))
            Text(str("perm_body"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PermissionsScreen(
            rows = state.rows.map { it.copy(title = str(it.title), description = str(it.description)) },
            onAllow = { onRequest(vm.onAllow(it)) },
            onConfirmTurnedOn = vm::onConfirmTurnedOn,
            onFinish = onFinish,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Shown when the default-SMS role is declined or unavailable (handoff 4): what won't work, then Try again. */
@Composable
fun OnboardingCantWorkYet(onRetry: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(str("declined_title"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("declined_title"))
            Text(str("declined_body"), style = MaterialTheme.typography.bodyLarge)
            for (k in listOf("declined_read", "declined_otp", "declined_reminders")) Text("• " + str(k), style = MaterialTheme.typography.bodyLarge)
        }
        Column(Modifier.fillMaxWidth().padding(20.dp, 0.dp, 20.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().testTag("declined_retry")) { Text(str("declined_retry")) }
            OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth().testTag("declined_close")) { Text(str("declined_close")) }
        }
    }
}
