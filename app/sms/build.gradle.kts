plugins {
    id("mecres.android.application")
    id("mecres.android.compose")
    id("mecres.hilt")
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "com.mecres.smsorganizer"
    // PROVISIONAL applicationId: Arif has not decided it yet and it can never change after the first
    // Play upload. CHECK AT BUILD: match the package root Mecres Battery Doctor uses on Play.
    defaultConfig.applicationId = "com.mecres.smsorganizer"
    androidResources.localeFilters += listOf(
        "en", "es", "pt-rBR", "fr", "de", "ru", "ar", "it", "nl", "pl", "uk", "tr", "ro", "el", "hi", "bn", "ur",
        "ta", "te", "mr", "gu", "kn", "pa", "in", "ms", "vi", "th", "fil", "ja", "ko", "b+zh+Hans", "b+zh+Hant", "fa", "iw", "sw",
    )
    androidResources.generateLocaleConfig = false
    // CHECK AT BUILD: real DSN from Mecres's Sentry project (public by design, handoff S11). Empty = Sentry off.
    defaultConfig.buildConfigField("String", "SENTRY_DSN", "\"\"") // we ship res/xml/locales_config.xml, checked by AppLanguagesTest
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:ui"))
    implementation(project(":core:l10n"))
    implementation(project(":core:telemetry"))
    implementation(project(":core:common"))
    implementation(project(":sms:model"))
    implementation(project(":sms:telephony"))
    implementation(project(":sms:data"))
    implementation(project(":sms:feature-onboarding"))
    implementation(project(":sms:feature-messages"))
    implementation(project(":sms:feature-settings"))
    implementation(project(":sms:parse"))
    implementation(project(":sms:otp"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.ktx)
    implementation(libs.hilt.work)
    implementation(libs.sentry.android)
    implementation(libs.posthog.android)
    testImplementation(project(":core:testing"))
}
