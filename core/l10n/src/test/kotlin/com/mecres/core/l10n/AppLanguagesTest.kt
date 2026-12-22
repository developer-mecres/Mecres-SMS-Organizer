package com.mecres.core.l10n

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class AppLanguagesTest {
    @Test fun exactlyThe35ApprovedLanguages() {
        assertThat(AppLanguages.all.map { it.tag }).containsExactly(
            "en", "es", "pt-BR", "fr", "de", "ru", "ar", "it", "nl", "pl", "uk", "tr", "ro", "el",
            "hi", "bn", "ur", "ta", "te", "mr", "gu", "kn", "pa", "id", "ms", "vi", "th", "fil",
            "ja", "ko", "zh-Hans", "zh-Hant", "fa", "he", "sw",
        ).inOrder()
    }

    @Test fun noDuplicates() {
        assertThat(AppLanguages.all.map { it.tag }.toSet()).hasSize(35)
    }

    @Test fun rtlLanguagesAreArabicUrduPersianHebrew() {
        assertThat(AppLanguages.all.filter { it.isRtl }.map { it.tag }).containsExactly("ar", "ur", "fa", "he")
    }

    @Test fun everyLanguageHasItsOwnScriptName() {
        for (lang in AppLanguages.all) assertThat(lang.nativeName).isNotEmpty()
        assertThat(AppLanguages.byTag("hi")!!.nativeName).isEqualTo("हिन्दी")
        assertThat(AppLanguages.byTag("ur")!!.nativeName).isEqualTo("اردو")
        assertThat(AppLanguages.byTag("ja")!!.nativeName).isEqualTo("日本語")
    }

    /** Folder names of the supplied translations (D-008: legacy iw/in, as the translation README explains). */
    @Test fun resourceQualifiersMatchTheSuppliedFolders() {
        assertThat(AppLanguages.byTag("en")!!.resourceQualifier).isEqualTo("") // default values/
        assertThat(AppLanguages.byTag("zh-Hans")!!.resourceQualifier).isEqualTo("b+zh+Hans")
        assertThat(AppLanguages.byTag("zh-Hant")!!.resourceQualifier).isEqualTo("b+zh+Hant")
        assertThat(AppLanguages.byTag("pt-BR")!!.resourceQualifier).isEqualTo("pt-rBR")
        assertThat(AppLanguages.byTag("fil")!!.resourceQualifier).isEqualTo("fil")
        assertThat(AppLanguages.byTag("he")!!.resourceQualifier).isEqualTo("iw")
        assertThat(AppLanguages.byTag("id")!!.resourceQualifier).isEqualTo("in")
        assertThat(AppLanguages.byTag("hi")!!.resourceQualifier).isEqualTo("hi")
    }

    @Test fun pseudoLocalesForLayoutTests() {
        assertThat(AppLanguages.pseudoLocales).containsExactly("en-XA", "ar-XB")
    }

    @Test fun pullRequestScreenshotSubset() {
        assertThat(AppLanguages.prScreenshotLocales).containsExactly("en", "ar", "hi", "de", "en-XA", "ar-XB")
    }

    @Test fun localesConfigXmlListsExactlyThe35() {
        val xml = AppLanguages.localesConfigXml()
        for (lang in AppLanguages.all) assertThat(xml).contains("android:name=\"${lang.tag}\"")
        assertThat(Regex("<locale ").findAll(xml).count()).isEqualTo(35)
    }

    @Test fun committedLocalesConfigMatchesTheList() {
        // The app's res/xml/locales_config.xml must be exactly what AppLanguages generates.
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() && File(it, "app").exists() }
        val committed = File(root, "app/sms/src/main/res/xml/locales_config.xml").readText().replace("\r\n", "\n") // CRLF on Windows checkouts
        assertThat(committed.trim()).isEqualTo(AppLanguages.localesConfigXml().trim())
    }

    @Test fun everyNonEnglishLanguageHasItsTranslationFolder() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() && File(it, "app").exists() }
        for (l in AppLanguages.all.filter { it.tag != "en" }) {
            assertThat(File(root, "app/sms/src/main/res/values-${l.resourceQualifier}/strings.xml").exists()).isTrue()
        }
    }
}
