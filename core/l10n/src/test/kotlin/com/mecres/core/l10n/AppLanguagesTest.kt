package com.mecres.core.l10n

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class AppLanguagesTest {
    /** The 120 languages, in the same order as Mecres Resource Monitor (Arif, Dec 30 2026). The 35 of Dec 19 are all kept. */
    @Test fun exactlyThe120Languages() {
        assertThat(AppLanguages.all.map { it.tag }).containsExactly(
            "en", "es", "es-419", "pt-BR", "pt-PT", "fr", "fr-CA", "en-GB", "de", "it", "nl", "pl", "uk", "ru",
            "be", "ro", "el", "cs", "sk", "hu", "sv", "da", "nb", "fi", "is", "et", "lv", "lt",
            "sl", "hr", "bs", "sr-Latn", "sr-Cyrl", "mk", "bg", "sq", "ca", "eu", "gl", "ga", "cy", "gd",
            "br", "mt", "lb", "fy", "tr", "az", "kk", "uz", "ky", "tk", "tg", "tt", "mn", "hy",
            "ka", "ar", "he", "fa", "ur", "ps", "sd", "ckb", "ug", "kmr", "hi", "bn", "pa", "mr",
            "gu", "ta", "te", "kn", "ml", "or", "as", "ne", "si", "kok", "mai", "id", "ms", "jv",
            "su", "vi", "th", "lo", "km", "my", "fil", "ceb", "ja", "ko", "zh-Hans", "zh-Hant", "mi", "sw",
            "am", "ti", "om", "so", "ha", "yo", "ig", "zu", "xh", "af", "st", "tn", "nso", "rw",
            "sn", "ny", "mg", "ln", "wo", "qu", "gn", "ht",
        ).inOrder()
    }

    @Test fun theOriginal35AreStillThere() {
        assertThat(AppLanguages.all.map { it.tag }).containsAtLeast(
            "en", "es", "pt-BR", "fr", "de", "ru", "ar", "it", "nl", "pl", "uk", "tr", "ro", "el",
            "hi", "bn", "ur", "ta", "te", "mr", "gu", "kn", "pa", "id", "ms", "vi", "th", "fil",
            "ja", "ko", "zh-Hans", "zh-Hant", "fa", "he", "sw",
        )
    }

    @Test fun noDuplicates() {
        assertThat(AppLanguages.all.map { it.tag }.toSet()).hasSize(120)
        assertThat(AppLanguages.all.map { it.resourceQualifier }.toSet()).hasSize(120)
    }

    @Test fun rightToLeftLanguages() {
        assertThat(AppLanguages.all.filter { it.isRtl }.map { it.tag }).containsExactly("ar", "he", "fa", "ur", "ps", "sd", "ckb", "ug")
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
        assertThat(AppLanguages.byTag("pt-PT")!!.resourceQualifier).isEqualTo("pt-rPT")
        assertThat(AppLanguages.byTag("en-GB")!!.resourceQualifier).isEqualTo("en-rGB")
        assertThat(AppLanguages.byTag("fr-CA")!!.resourceQualifier).isEqualTo("fr-rCA")
        assertThat(AppLanguages.byTag("es-419")!!.resourceQualifier).isEqualTo("b+es+419")
        assertThat(AppLanguages.byTag("sr-Latn")!!.resourceQualifier).isEqualTo("b+sr+Latn")
        assertThat(AppLanguages.byTag("sr-Cyrl")!!.resourceQualifier).isEqualTo("sr") // Cyrillic is Android's default for sr
        assertThat(AppLanguages.byTag("ckb")!!.resourceQualifier).isEqualTo("ckb")
    }

    @Test fun pseudoLocalesForLayoutTests() {
        assertThat(AppLanguages.pseudoLocales).containsExactly("en-XA", "ar-XB")
    }

    @Test fun pullRequestScreenshotSubset() {
        assertThat(AppLanguages.prScreenshotLocales).containsExactly("en", "ar", "hi", "de", "en-XA", "ar-XB")
    }

    @Test fun localesConfigXmlListsExactlyThe120() {
        val xml = AppLanguages.localesConfigXml()
        for (lang in AppLanguages.all) assertThat(xml).contains("android:name=\"${lang.tag}\"")
        assertThat(Regex("<locale ").findAll(xml).count()).isEqualTo(120)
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

    /** app/sms/build.gradle.kts keeps exactly these languages' resources (localeFilters), so none is dropped from the APK. */
    @Test fun buildKeepsEveryLanguage() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() && File(it, "app").exists() }
        val gradle = File(root, "app/sms/build.gradle.kts").readText()
        val block = Regex("localeFilters \\+= listOf\\((.*?)\\)", RegexOption.DOT_MATCHES_ALL).find(gradle)!!.groupValues[1]
        val filters = Regex("\"([^\"]+)\"").findAll(block).map { it.groupValues[1] }.toList()
        assertThat(filters).containsExactlyElementsIn(AppLanguages.all.map { it.resourceQualifier.ifEmpty { "en" } })
    }
}
