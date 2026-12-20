package com.mecres.core.l10n

import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File

/**
 * Review 2026-12-19: a translation whose %1$s / %2$d placeholders differ from English crashes String.format
 * at run time. Every translated string must use exactly the English placeholders.
 */
class PlaceholderConsistencyTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() && File(it, "app").exists() }
    private val entry = Regex("<string name=\"([a-z0-9_]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
    private val placeholder = Regex("%(\\d+\\$)?[sdf]")

    private fun strings(f: File) = entry.findAll(f.readText()).associate { it.groupValues[1] to it.groupValues[2] }
    private fun ph(s: String) = placeholder.findAll(s).map { it.value }.sorted().toList()

    @Test fun everyTranslationUsesTheEnglishPlaceholders() {
        val problems = mutableListOf<String>()
        root.walkTopDown().onEnter { it.name != "build" && it.name != "node_modules" && !it.name.startsWith(".") }
            .filter { it.name == "strings.xml" && it.parentFile.name == "values" && it.invariantSeparatorsPath.contains("src/main/res") }
            .forEach { en ->
                val english = strings(en)
                en.parentFile.parentFile.listFiles()!!.filter { it.name.startsWith("values-") }.forEach { dir ->
                    val f = File(dir, "strings.xml")
                    if (!f.exists()) return@forEach
                    for ((k, v) in strings(f)) {
                        val e = english[k] ?: continue
                        if (ph(e) != ph(v)) problems += "${dir.name}/$k: ${ph(v)} vs English ${ph(e)}"
                    }
                }
            }
        assertWithMessage("placeholders differ from English").that(problems).isEmpty()
    }
}
