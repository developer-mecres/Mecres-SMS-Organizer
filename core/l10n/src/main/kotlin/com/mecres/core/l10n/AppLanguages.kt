package com.mecres.core.l10n

/** One of the 35 app languages (Arif, Dec 19 2026). [nativeName] is the name in its own script. */
data class AppLanguage(val tag: String, val nativeName: String, val englishName: String, val isRtl: Boolean = false) {
    /**
     * Android resource folder qualifier; "" means the default values/ folder (English). Matches the supplied
     * translation folders: legacy codes iw (Hebrew) and in (Indonesian), which Android resolves most reliably,
     * fil for Filipino, b+zh+Hans/Hant for Chinese, pt-rBR for Brazilian Portuguese (docs/decisions.md D-008).
     */
    val resourceQualifier: String
        get() = when (tag) {
            "en" -> ""
            "he" -> "iw"
            "id" -> "in"
            "pt-BR" -> "pt-rBR"
            "zh-Hans" -> "b+zh+Hans"
            "zh-Hant" -> "b+zh+Hant"
            else -> tag
        }
}

object AppLanguages {
    val all: List<AppLanguage> = listOf(
        AppLanguage("en", "English", "English"),
        AppLanguage("es", "Español", "Spanish"),
        AppLanguage("pt-BR", "Português (Brasil)", "Portuguese (Brazil)"),
        AppLanguage("fr", "Français", "French"),
        AppLanguage("de", "Deutsch", "German"),
        AppLanguage("ru", "Русский", "Russian"),
        AppLanguage("ar", "العربية", "Arabic", isRtl = true),
        AppLanguage("it", "Italiano", "Italian"),
        AppLanguage("nl", "Nederlands", "Dutch"),
        AppLanguage("pl", "Polski", "Polish"),
        AppLanguage("uk", "Українська", "Ukrainian"),
        AppLanguage("tr", "Türkçe", "Turkish"),
        AppLanguage("ro", "Română", "Romanian"),
        AppLanguage("el", "Ελληνικά", "Greek"),
        AppLanguage("hi", "हिन्दी", "Hindi"),
        AppLanguage("bn", "বাংলা", "Bengali"),
        AppLanguage("ur", "اردو", "Urdu", isRtl = true),
        AppLanguage("ta", "தமிழ்", "Tamil"),
        AppLanguage("te", "తెలుగు", "Telugu"),
        AppLanguage("mr", "मराठी", "Marathi"),
        AppLanguage("gu", "ગુજરાતી", "Gujarati"),
        AppLanguage("kn", "ಕನ್ನಡ", "Kannada"),
        AppLanguage("pa", "ਪੰਜਾਬੀ", "Punjabi"),
        AppLanguage("id", "Bahasa Indonesia", "Indonesian"),
        AppLanguage("ms", "Bahasa Melayu", "Malay"),
        AppLanguage("vi", "Tiếng Việt", "Vietnamese"),
        AppLanguage("th", "ไทย", "Thai"),
        AppLanguage("fil", "Filipino", "Filipino"),
        AppLanguage("ja", "日本語", "Japanese"),
        AppLanguage("ko", "한국어", "Korean"),
        AppLanguage("zh-Hans", "简体中文", "Chinese (Simplified)"),
        AppLanguage("zh-Hant", "繁體中文", "Chinese (Traditional)"),
        AppLanguage("fa", "فارسی", "Persian", isRtl = true),
        AppLanguage("he", "עברית", "Hebrew", isRtl = true),
        AppLanguage("sw", "Kiswahili", "Swahili"),
    )

    val pseudoLocales = listOf("en-XA", "ar-XB")
    val prScreenshotLocales = listOf("en", "ar", "hi", "de") + pseudoLocales

    fun byTag(tag: String): AppLanguage? = all.firstOrNull { it.tag == tag }

    fun isRtl(tag: String): Boolean = byTag(tag)?.isRtl ?: (tag == "ar-XB")

    /** Content of res/xml/locales_config.xml (per-app language, Android 13+). */
    fun localesConfigXml(): String = buildString {
        appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
        appendLine("""<!-- Generated from core/l10n AppLanguages; AppLanguagesTest fails if this file drifts. -->""")
        appendLine("""<locale-config xmlns:android="http://schemas.android.com/apk/res/android">""")
        for (l in all) appendLine("""    <locale android:name="${l.tag}" />""")
        appendLine("""</locale-config>""")
    }
}
