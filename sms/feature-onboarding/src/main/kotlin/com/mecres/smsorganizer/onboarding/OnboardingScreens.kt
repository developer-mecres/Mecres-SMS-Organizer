package com.mecres.smsorganizer.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Warning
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
import com.mecres.core.ui.WelcomeSlide
import com.mecres.core.ui.str

/** Welcome in three slides (approved 1 Jan 2027): sorting and OTPs, money, safety and privacy. */
@Composable
fun OnboardingWelcome(onGetStarted: () -> Unit, onLanguage: () -> Unit, onPrivacyPolicy: () -> Unit, logo: @Composable () -> Unit = {}) {
    WelcomeScreen(
        appName = str("product_name"),
        tagline = str("onb_adfree_line"),
        slides = listOf(
            WelcomeSlide(null, listOf(
                WelcomeCard(Icons.Filled.Email, str("onb_sorted_title"), str("onb_sorted_body")),
                WelcomeCard(Icons.Filled.Delete, str("onb_otp_title"), str("onb_otp_body")),
            )),
            WelcomeSlide(str("onb_money_slide"), listOf(
                WelcomeCard(Icons.Filled.ShoppingCart, str("onb_spend_title"), str("onb_spend_body")),
                WelcomeCard(Icons.Filled.Notifications, str("onb_bills_title"), str("onb_bills_body")),
            )),
            WelcomeSlide(str("onb_safety_slide"), listOf(
                WelcomeCard(Icons.Filled.Warning, str("onb_scam_title"), str("onb_scam_body")),
                WelcomeCard(Icons.Filled.Lock, str("onb_private_title"), str("onb_private_body")),
            )),
        ),
        nextLabel = str("comm_next"),
        onLanguage = onLanguage, onPrivacyPolicy = onPrivacyPolicy, onGetStarted = onGetStarted,
        logo = logo,
    )
}

@Composable
fun OnboardingPermissions(vm: OnboardingViewModel, onRequest: (SystemRequest) -> Unit, onFinish: () -> Unit, onSkip: () -> Unit) {
    val state by vm.state.collectAsState()
    PermissionsScreen(
        rows = state.rows.map { it.copy(title = str(it.title), description = str(it.description)) },
        onAllow = { onRequest(vm.onAllow(it)) },
        onConfirmTurnedOn = vm::onConfirmTurnedOn,
        onFinish = onFinish,
        modifier = Modifier.fillMaxSize(),
        onSkip = onSkip,
        skipLabel = str("onb_skip"),
        footer = str("perm_change_anytime"),
        header = {
            Text(str("perm_title"), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("perm_title"))
            Text(str("perm_body"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
    )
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
