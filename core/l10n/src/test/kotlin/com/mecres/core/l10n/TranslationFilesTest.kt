package com.mecres.core.l10n

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File

/**
 * The 120-language layout (Dec 30 2026), which Weblate relies on: every language folder has the same files as
 * values/ (one Weblate component per file), each with exactly the translatable keys of its English file, plurals
 * with every quantity the language needs, no copy of a translatable="false" string, and the legal text kept English.
 */
class TranslationFilesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() && File(it, "app").exists() }
    private val res = File(root, "app/sms/src/main/res")
    private val entry = Regex("<(string|plurals) name=\"([a-z0-9_]+)\"([^>]*)>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL)

    private data class Entry(val kind: String, val translatable: Boolean, val body: String)
    private fun entries(f: File): Map<String, Entry> = entry.findAll(f.readText()).associate {
        it.groupValues[2] to Entry(it.groupValues[1], !it.groupValues[3].contains("translatable=\"false\""), it.groupValues[4])
    }

    private val englishFiles = File(res, "values").listFiles()!!.filter { it.name.startsWith("strings") && it.extension == "xml" }
    private val english = englishFiles.associate { it.name to entries(it) }

    /**
     * English-only files: the legal text, and any file marked tools:ignore="MissingTranslation" (new strings waiting for
     * translation, see WEBLATE.md). Every other file with a translatable string must exist in every language.
     */
    private val englishOnly = englishFiles.filter { it.name == "strings_legal.xml" || it.readText().contains("tools:ignore=\"MissingTranslation\"") }.map { it.name }.toSet()
    private val translatableFiles = english.filter { (name, e) -> name !in englishOnly && e.values.any { it.translatable } }

    /** One line per language in scripts/i18n/languages.json: qualifier and plural quantities. */
    private val table: Map<String, List<String>> = File(root, "scripts/i18n/languages.json").readLines()
        .mapNotNull { line ->
            val q = Regex("\"qualifier\": \"([^\"]+)\"").find(line)?.groupValues?.get(1) ?: return@mapNotNull null
            val p = Regex("\"plurals\": \\[([^\\]]*)\\]").find(line)!!.groupValues[1]
            q to Regex("\"(\\w+)\"").findAll(p).map { it.groupValues[1] }.toList()
        }.toMap()

    @Test fun languageTableMatchesAppLanguages() {
        assertThat(table.keys).containsExactlyElementsIn(AppLanguages.all.map { it.resourceQualifier.ifEmpty { "en" } })
    }

    @Test fun everyLanguageMirrorsTheEnglishFiles() {
        val problems = mutableListOf<String>()
        for (lang in AppLanguages.all.filter { it.tag != "en" }) {
            val dir = File(res, "values-${lang.resourceQualifier}")
            val files = dir.listFiles()!!.map { it.name }.toSet() - englishOnly
            if (files != translatableFiles.keys) problems += "${dir.name}: files $files, expected ${translatableFiles.keys}"
            for ((name, en) in translatableFiles) {
                val f = File(dir, name)
                if (!f.exists()) continue
                val tr = entries(f)
                val want = en.filterValues { it.translatable }.keys
                if (tr.keys != want) problems += "${dir.name}/$name: missing ${want - tr.keys}, extra ${tr.keys - want}"
                for ((k, e) in tr) if (e.kind != en[k]?.kind) problems += "${dir.name}/$name: $k is a ${e.kind}, English has ${en[k]?.kind}"
            }
        }
        assertWithMessage("translation files").that(problems).isEmpty()
    }

    @Test fun pluralsHaveEveryQuantityTheLanguageNeeds() {
        val valid = setOf("zero", "one", "two", "few", "many", "other")
        val problems = mutableListOf<String>()
        for (lang in AppLanguages.all.filter { it.tag != "en" }) {
            val need = table.getValue(lang.resourceQualifier)
            File(res, "values-${lang.resourceQualifier}").listFiles()!!.forEach { f ->
                Regex("<plurals name=\"([a-z0-9_]+)\">(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL).findAll(f.readText()).forEach { m ->
                    val q = Regex("quantity=\"(\\w+)\"").findAll(m.groupValues[2]).map { it.groupValues[1] }.toSet()
                    if (!q.containsAll(need) || !valid.containsAll(q)) problems += "${lang.tag} ${m.groupValues[1]}: $q, needs $need"
                }
            }
        }
        assertWithMessage("plural quantities").that(problems).isEmpty()
    }

    @Test fun legalTextStaysEnglishUntilTheLawyerApproves() {
        val copies = res.listFiles()!!.filter { it.name.startsWith("values-") && File(it, "strings_legal.xml").exists() }
        assertThat(copies).isEmpty()
    }

    @Test fun noTranslationIsEmpty() {
        val problems = mutableListOf<String>()
        res.listFiles()!!.filter { it.name.startsWith("values-") }.forEach { d ->
            d.listFiles()!!.forEach { f ->
                Regex("<string name=\"([a-z0-9_]+)\">\\s*</string>").findAll(f.readText()).forEach { problems += "${d.name}/${it.groupValues[1]}" }
                Regex("<item quantity=\"\\w+\">\\s*</item>").findAll(f.readText()).forEach { problems += "${d.name}/${f.name}: empty plural form" }
            }
        }
        assertThat(problems).isEmpty()
    }
}
