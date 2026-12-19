package com.mecres.smsorganizer.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.mecres.core.ui.PermissionsScreen
import com.mecres.core.ui.WelcomeCard
import com.mecres.core.ui.WelcomeScreen
import com.mecres.core.ui.str

/** Welcome (Battery Doctor style, Arif): three cards, ad-free text from the approved wording. */
@Composable
fun OnboardingWelcome(onGetStarted: () -> Unit, onLanguage: () -> Unit, onPrivacyPolicy: () -> Unit) {
    WelcomeScreen(
        appName = str("app_name"),
        tagline = str("onb_tagline"),
        cards = listOf(
            WelcomeCard(str("common_no_ads_title"), str("onb_card_noads")),
            WelcomeCard(str("onb_card_phone"), str("onb_card_phone_body")),
            WelcomeCard(str("onb_card_help"), str("onb_card_help_body")),
        ),
        adFreeNote = str("common_ad_free_full"),
        onLanguage = onLanguage, onPrivacyPolicy = onPrivacyPolicy, onGetStarted = onGetStarted,
    )
}

@Composable
fun OnboardingPermissions(vm: OnboardingViewModel, onRequest: (SystemRequest) -> Unit, onFinish: () -> Unit) {
    val state by vm.state.collectAsState()
    PermissionsScreen(
        rows = state.rows.map { it.copy(title = str(it.title), description = str(it.description)) },
        onAllow = { onRequest(vm.onAllow(it)) },
        onConfirmTurnedOn = vm::onConfirmTurnedOn,
        onFinish = onFinish,
    )
}
