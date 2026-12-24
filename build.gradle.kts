// Plugins are put on the classpath by build-logic (see build-logic/convention).

val jvmModulePaths = listOf(
    ":core:common", ":core:l10n", ":core:telemetry", ":core:config", ":core:net",
    ":sms:model", ":sms:mms", ":sms:parse", ":sms:otp", ":sms:scam", ":sms:finance",
    ":sms:reminders", ":sms:household", ":sms:backup",
)

// One task that runs every JVM test suite: `./gradlew -Pmecres.jvmOnly=true jvmTests`
tasks.register("jvmTests") {
    group = "verification"
    description = "Runs the unit tests of every pure Kotlin module (no Android SDK needed)."
    dependsOn(jvmModulePaths.map { "$it:test" })
    dependsOn(gradle.includedBuild("build-logic").task(":convention:test"))
}
