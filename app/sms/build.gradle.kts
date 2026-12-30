import java.util.Properties

plugins {
    id("mecres.android.application")
    id("mecres.android.compose")
    id("mecres.hilt")
    alias(libs.plugins.roborazzi)
}

// The Mecres Play upload key (shared with Battery Doctor). The Gradle property `mecresUploadKeyFile` names a properties
// file outside this repository that holds its path and passwords. Without it the release build is simply unsigned.
val uploadKey = Properties().apply {
    providers.gradleProperty("mecresUploadKeyFile").orNull?.let(::file)?.takeIf { it.isFile }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.mecres.smsorganizer"
    // Fixed: registered on Play (2026-12-29), so it can never change.
    defaultConfig.applicationId = "com.mecres.smsorganizer"
    uploadKey.getProperty("batteryDoctor.uploadStoreFile")?.takeIf { it.isNotBlank() }?.let { path ->
        val upload = signingConfigs.create("upload") {
            storeFile = file(path)
            storePassword = uploadKey.getProperty("batteryDoctor.uploadStorePassword", "")
            keyAlias = uploadKey.getProperty("batteryDoctor.uploadKeyAlias", "upload")
            keyPassword = uploadKey.getProperty("batteryDoctor.uploadKeyPassword", "")
        }
        buildTypes.getByName("release").signingConfig = upload
    }
    // The 120 app languages (core/l10n AppLanguages; AppLanguagesTest checks this list against it).
    androidResources.localeFilters += listOf(
        "en", "es", "b+es+419", "pt-rBR", "pt-rPT", "fr", "fr-rCA", "en-rGB", "de", "it", "nl", "pl", "uk", "ru",
        "be", "ro", "el", "cs", "sk", "hu", "sv", "da", "nb", "fi", "is", "et", "lv", "lt",
        "sl", "hr", "bs", "b+sr+Latn", "sr", "mk", "bg", "sq", "ca", "eu", "gl", "ga", "cy", "gd",
        "br", "mt", "lb", "fy", "tr", "az", "kk", "uz", "ky", "tk", "tg", "tt", "mn", "hy",
        "ka", "ar", "iw", "fa", "ur", "ps", "sd", "ckb", "ug", "kmr", "hi", "bn", "pa", "mr",
        "gu", "ta", "te", "kn", "ml", "or", "as", "ne", "si", "kok", "mai", "in", "ms", "jv",
        "su", "vi", "th", "lo", "km", "my", "fil", "ceb", "ja", "ko", "b+zh+Hans", "b+zh+Hant", "mi", "sw",
        "am", "ti", "om", "so", "ha", "yo", "ig", "zu", "xh", "af", "st", "tn", "nso", "rw",
        "sn", "ny", "mg", "ln", "wo", "qu", "gn", "ht",
    )
    androidResources.generateLocaleConfig = false
    // Keys come from Gradle properties (CI: ORG_GRADLE_PROJECT_mecresSmsSentryDsn / mecresSmsPosthogKey; locally:
    // ~/.gradle/gradle.properties). Public by design. Empty = that half is off. PostHog is EU Cloud.
    defaultConfig.buildConfigField("String", "SENTRY_DSN", "\"${providers.gradleProperty("mecresSmsSentryDsn").getOrElse("")}\"")
    defaultConfig.buildConfigField("String", "POSTHOG_KEY", "\"${providers.gradleProperty("mecresSmsPosthogKey").getOrElse("")}\"")
    defaultConfig.buildConfigField("String", "POSTHOG_HOST", "\"https://eu.i.posthog.com\"")
    // The public half of the key that signs the community lists (backend/category-worker/scripts/make-signing-key.js).
    // Empty: community updates are ignored, because an unsigned list could re-file messages.
    defaultConfig.buildConfigField("String", "COMMUNITY_PUBLIC_KEY", "\"${providers.gradleProperty("mecresSmsCommunityPublicKey").getOrElse("")}\"")
    buildFeatures.buildConfig = true // we ship res/xml/locales_config.xml, checked by AppLanguagesTest

    // Two builds from the same code (docs/legacy-android-8-9.md): "modern" is the app as it was, minSdk 29;
    // "legacy" is for Android 8 and 9 (minSdk 26). Library modules keep minSdk 29; src/legacy/AndroidManifest.xml
    // overrides it for our own modules only, and CI's legacy lint, LegacyApiScanTest and the emulator job make up for
    // the check that this turns off.
    flavorDimensions += "os"
    productFlavors {
        create("modern") {
            dimension = "os"
            isDefault = true
        }
        create("legacy") {
            dimension = "os"
            minSdk = 26 // Android 8.0; library modules stay at 29 (see above)
            versionCode = project.extensions.extraProperties["mecresLegacyVersionCode"] as Int
        }
    }
    // -Pmecres.lintDependencies=true (CI, legacy lint only): lint every module's code against this variant's minSdk.
    // The text report goes to the CI log, so its NewApi and InlinedApi findings can be read without the HTML.
    if (providers.gradleProperty("mecres.lintDependencies").orNull == "true") {
        lint.checkDependencies = true
        lint.textReport = true
        lint.textOutput = layout.buildDirectory.file("reports/lint-legacy.txt").get().asFile
    }
}

// The legacy test task runs only the legacy tests (src/testLegacy, package ...legacy), at the SDKs they name.
// Everything in src/test runs, unchanged, in the modern test task.
tasks.withType<Test>().configureEach {
    if (name.contains("Legacy")) filter.includeTestsMatching("com.mecres.smsorganizer.legacy.*")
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
    testImplementation(project(":sms:scam"))
    implementation(project(":sms:otp"))
    implementation(project(":sms:finance"))
    implementation(project(":sms:reminders"))
    implementation(project(":sms:schedule"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtimeCompose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.ktx)
    implementation(libs.hilt.work)
    implementation(libs.sentry.android)
    implementation(libs.posthog.android)
    testImplementation(project(":core:testing"))
    testImplementation(libs.androidx.work.testing)
}
