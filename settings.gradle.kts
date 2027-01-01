pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "mecres-sms-organizer"

/*
 * Two kinds of module:
 *  - JVM modules: plain Kotlin, no Android SDK needed. All domain logic lives here so that the
 *    largest part of the test suite runs anywhere (`./gradlew -Pmecres.jvmOnly=true jvmTests`).
 *  - Android modules: platform integration and UI. Need the Android SDK.
 * See docs/decisions.md, "D-001 Pure Kotlin domain modules".
 */
val jvmModules = listOf(
    ":core:common",
    ":core:l10n",
    ":core:telemetry",
    ":core:config",
    ":core:net",
    ":sms:model",
    ":sms:mms",
    ":sms:parse",
    ":sms:otp",
    ":sms:scam",
    ":sms:finance",
    ":sms:reminders",
    ":sms:household",
    ":sms:backup",
    ":sms:schedule",
)
val androidModules = listOf(
    ":app:sms",
    ":core:designsystem",
    ":core:ui",
    ":core:testing",
    ":sms:telephony",
    ":sms:data",
    ":sms:feature-onboarding",
    ":sms:feature-messages",
    ":sms:feature-settings",
)

val jvmOnly = providers.gradleProperty("mecres.jvmOnly").orNull == "true"
include(jvmModules)
if (!jvmOnly) include(androidModules)
