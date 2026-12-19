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

    @Test fun englishFileExistsAndKeysAreSnakeCase() {
        val en = File(root, "app/sms/src/main/res/values/strings.xml")
        assertThat(en.exists()).isTrue()
        val all = Regex("<string name=\"([^\"]+)\"").findAll(en.readText()).map { it.groupValues[1] }.toList()
        assertThat(all).isNotEmpty()
        all.forEach { assertThat(it).matches("[a-z0-9_]+") }
        assertThat(all.toSet()).hasSize(all.size)
    }

    @Test fun everySuppliedLanguageHasEveryKey() {
        val en = keys(File(root, "app/sms/src/main/res/values/strings.xml"))
        for (lang in AppLanguages.all.filter { it.resourceQualifier.isNotEmpty() }) {
            val f = File(root, "app/sms/src/main/res/values-${lang.resourceQualifier}/strings.xml")
            if (!f.exists()) continue // translations not imported yet: see docs/translations-todo.md
            val missing = en - keys(f)
            assertWithMessage("missing keys in ${lang.tag}").that(missing).isEmpty()
        }
    }

    @Test fun brandWordsStayInEnglish() {
        val en = File(root, "app/sms/src/main/res/values/strings.xml").readText()
        assertThat(en).contains("Mecres SMS Organizer")
        assertThat(en).doesNotContain("Microsoft")
    }
}
