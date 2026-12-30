package com.mecres.smsorganizer.legacy

import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/**
 * docs/legacy-android-8-9.md: the library modules keep minSdk 29, so the compiler does not stop them from using a
 * class Android 8 or 9 lacks. This scan does, for the framework classes most likely to slip in. A file may use one only
 * when it is listed in [allowed] and checks the version in the same file. CI's legacy lint (NewApi across all modules)
 * covers methods on older classes, which a source scan cannot see.
 */
class LegacyApiScanTest {
    private val root = File("../..").canonicalFile

    /** Framework classes that Android 8.0 (API 26) to 9 (API 28) lack, with the API level that added them. */
    private val missing = mapOf(
        "android.app.role.RoleManager" to 29,
        "android.app.LocaleManager" to 33,
        "android.os.FileUtils" to 29,
        "android.os.VibratorManager" to 31,
        "android.os.ext.SdkExtensions" to 30,
        "android.view.WindowInsetsController" to 30,
        "android.window." to 31,
        "android.app.blob." to 30,
        "android.app.ForegroundServiceStartNotAllowedException" to 31,
        "android.app.ApplicationExitInfo" to 30,
        "android.app.GameManager" to 31,
        "android.telephony.TelephonyCallback" to 31,
        "android.graphics.Insets" to 29,
        "android.graphics.RenderNode" to 29,
        "android.graphics.text.LineBreaker" to 29,
        "android.provider.MediaStore.Downloads" to 29,
        "android.hardware.biometrics.BiometricManager" to 29,
        "android.net.ConnectivityDiagnosticsManager" to 30,
        "android.media.AudioPresentation" to 29,
        "android.util.CloseGuard" to 30,
        // Android 9 has these, Android 8.0 and 8.1 do not.
        "android.hardware.biometrics.BiometricPrompt" to 28,
        "android.graphics.ImageDecoder" to 28,
        "android.text.PrecomputedText" to 28,
        "android.app.Person" to 28,
        "android.view.DisplayCutout" to 28,
        "android.security.keystore.StrongBoxUnavailableException" to 28,
        "android.os.SharedMemory" to 27,
        "android.app.WallpaperColors" to 27,
    )

    /** Files that use one of them, the classes they may use and the version check each must keep. */
    private data class Allowed(val classes: Set<String>, val check: String)
    private val allowed = mapOf(
        "sms/telephony/src/main/kotlin/com/mecres/smsorganizer/telephony/Receivers.kt" to
            Allowed(setOf("android.app.role.RoleManager"), "Build.VERSION.SDK_INT < Build.VERSION_CODES.Q"),
        "sms/feature-onboarding/src/main/kotlin/com/mecres/smsorganizer/onboarding/AndroidPermissions.kt" to
            Allowed(setOf("android.app.role.RoleManager"), "Build.VERSION.SDK_INT < Build.VERSION_CODES.Q"),
        "sms/telephony/src/main/kotlin/com/mecres/smsorganizer/telephony/MmsImages.kt" to
            Allowed(setOf("android.graphics.ImageDecoder"), "Build.VERSION.SDK_INT < Build.VERSION_CODES.P"),
    )

    private fun sources(): List<File> = listOf("app", "core", "sms").flatMap { top ->
        File(root, top).walkTopDown().onEnter { it.name != "build" && it.name != "test" && it.name != "testLegacy" && it.name != "androidTest" }
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") && it.path.contains("${File.separator}src${File.separator}") }
            .toList()
    }

    @Test fun theScanFindsTheSources() {
        val found = sources().map { it.relativeTo(root).invariantSeparatorsPath }
        assertWithMessage("scan looked in the wrong place").that(found.size).isGreaterThan(150)
        assertWithMessage("scan misses the files it allows").that(found).containsAtLeastElementsIn(allowed.keys)
    }

    @Test fun noSourceUsesAClassAndroid8Or9LacksWithoutAVersionCheck() {
        val problems = mutableListOf<String>()
        for (file in sources()) {
            val path = file.relativeTo(root).invariantSeparatorsPath
            val text = file.readText()
            for ((cls, api) in missing) {
                if (!text.contains(cls)) continue
                if (cls in allowed[path]?.classes.orEmpty()) continue
                problems += "$path uses $cls (Android API $api)"
            }
        }
        assertWithMessage("Wrap these in a version check and list the file in LegacyApiScanTest.allowed").that(problems).isEmpty()
    }

    /** The legacy Robolectric tests (SDK 26 to 28, where these classes are missing) prove each check works. */
    @Test fun everyAllowedFileStillChecksTheVersion() {
        for ((path, rule) in allowed) {
            assertWithMessage("$path no longer has its Android version check").that(File(root, path).readText()).contains(rule.check)
        }
    }
}
