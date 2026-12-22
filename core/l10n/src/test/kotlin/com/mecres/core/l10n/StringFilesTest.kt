package com.mecres.core.l10n

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File

/**
 * Guards the "Claude Code does not translate" rule (handoff S5): English lives in values/,
 * other languages come only from the supplied translation files. When a language folder
 * exists it must contain every key of the English file; missing keys fail the build.
 */
class StringFilesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() && File(it, "app").exists() }

    private fun keys(f: File) = Regex("<string name=\"([a-z0-9_]+)\"").findAll(f.readText()).map { it.groupValues[1] }.toSet()

    /** Every module's English strings file (app, core/ui, features). */
    private val englishFiles: List<File> = root.walkTopDown()
        .onEnter { it.name != "build" && it.name != "node_modules" && !it.name.startsWith(".") }
        .filter { it.name == "strings.xml" && it.parentFile.name == "values" && it.invariantSeparatorsPath.contains("src/main/res") }
        .toList()

    @Test fun englishFilesExistAndKeysAreSnakeCaseAndUnique() {
        assertThat(File(root, "app/sms/src/main/res/values/strings.xml").exists()).isTrue()
        val all = englishFiles.flatMap { f -> Regex("<string name=\"([^\"]+)\"").findAll(f.readText()).map { it.groupValues[1] }.toList() }
        assertThat(all).isNotEmpty()
        all.forEach { assertThat(it).matches("[a-z0-9_]+") }
        // Unique across modules too, so the translation files can be one flat list per language.
        assertThat(all.toSet()).hasSize(all.size)
    }

    @Test fun everySuppliedLanguageHasEveryKey() {
        for (en in englishFiles) {
            val res = en.parentFile.parentFile
            for (lang in AppLanguages.all.filter { it.resourceQualifier.isNotEmpty() }) {
                val f = File(res, "values-${lang.resourceQualifier}/strings.xml")
                if (!f.exists()) continue // translations not imported yet: see docs/translations-todo.md
                val missing = keys(en) - keys(f)
                assertWithMessage("missing keys in ${lang.tag} for ${en.path}").that(missing).isEmpty()
            }
        }
    }

    @Test fun brandWordsStayInEnglish() {
        val en = englishFiles.joinToString("\n") { it.readText() }
        assertThat(en).contains("Mecres SMS Organizer")
        assertThat(en).doesNotContain("Microsoft")
    }

    /** Every string key the code asks for exists in the app's English files (supplied or pending translation). */
    @Test fun everyKeyUsedInCodeExists() {
        val appValues = File(root, "app/sms/src/main/res/values")
        val known = appValues.listFiles()!!.filter { it.extension == "xml" }
            .flatMap { Regex("<(?:string|plurals) name=\"([a-z0-9_]+)\"").findAll(it.readText()).map { m -> m.groupValues[1] }.toList() }.toSet()
        val used = mutableSetOf<String>()
        val patterns = listOf(
            Regex("\\b(?:str|section)\\(\"([a-z0-9_]+)\""),                                   // str("key"), section("key")
            Regex("\\b(?:row|rowText|toggle)\\(\"[a-z0-9_]+\", \"([a-z0-9_]+)\"(?:, \"([a-z0-9_]+)\")?"), // row(tag, title, sub)
            Regex("\\bto \"(perm_[a-z0-9_]+)\""),                                               // onboarding row titles
            Regex("\"(set_[a-z0-9_]+|common_[a-z0-9_]+|chip_[a-z0-9_]+)\"(?= else| ->|\\))"), // keys chosen in when/if
        )
        root.walkTopDown().onEnter { it.name != "build" && !it.name.startsWith(".") && it.name != "node_modules" }
            .filter { it.extension == "kt" && it.invariantSeparatorsPath.let { p -> p.contains("/src/main/") && (p.contains("/sms/") || p.contains("/app/") || p.contains("/core/ui/")) } }
            .forEach { f -> val t = f.readText(); patterns.forEach { r -> r.findAll(t).forEach { m -> m.groupValues.drop(1).filter { it.isNotEmpty() && !it.endsWith("_") }.forEach { used += it } } } }
        // Keys built at runtime: chip labels and permission descriptions.
        used += listOf("all", "personal", "transactions", "promotions", "otp", "starred", "services", "government", "groups", "scam").map { "chip_$it" }
        used += listOf("perm_default_sms", "perm_notif", "perm_contacts", "perm_phone", "perm_overlay", "perm_battery", "perm_autostart", "perm_shortcuts").map { it + "_why" }
        val ignore = emptySet<String>()
        assertWithMessage("keys used in code but missing from the string files").that(used - known - ignore).isEmpty()
    }
}
