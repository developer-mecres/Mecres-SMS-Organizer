package com.mecres.core.l10n

/**
 * One of the 120 app languages (35 from Arif, Dec 19 2026; 120 on Dec 30 2026, the same list and order as Mecres
 * Resource Monitor). [nativeName] is the name in its own script.
 */
data class AppLanguage(val tag: String, val nativeName: String, val englishName: String, val isRtl: Boolean = false) {
    /**
     * Android resource folder qualifier; "" means the default values/ folder (English). Legacy codes iw (Hebrew) and
     * in (Indonesian), which Android resolves most reliably; -rXX for a country (pt-rBR, pt-rPT, en-rGB, fr-rCA);
     * b+ for a script or region number (b+zh+Hans, b+zh+Hant, b+sr+Latn, b+es+419); plain sr is Serbian Cyrillic,
     * Android's default script for Serbian (docs/decisions.md D-008).
     */
    val resourceQualifier: String
        get() = when (tag) {
            "en" -> ""
            "es-419" -> "b+es+419"
            "pt-BR" -> "pt-rBR"
            "pt-PT" -> "pt-rPT"
            "fr-CA" -> "fr-rCA"
            "en-GB" -> "en-rGB"
            "sr-Latn" -> "b+sr+Latn"
            "sr-Cyrl" -> "sr"
            "he" -> "iw"
            "id" -> "in"
            "zh-Hans" -> "b+zh+Hans"
            "zh-Hant" -> "b+zh+Hant"
            else -> tag
        }
}

object AppLanguages {
    val all: List<AppLanguage> = listOf(
        AppLanguage("en", "English", "English"),
        AppLanguage("es", "Español (España)", "Spanish (Spain)"),
        AppLanguage("es-419", "Español (Latinoamérica)", "Spanish (Latin America)"),
        AppLanguage("pt-BR", "Português (Brasil)", "Portuguese (Brazil)"),
        AppLanguage("pt-PT", "Português (Portugal)", "Portuguese (Portugal)"),
        AppLanguage("fr", "Français (France)", "French (France)"),
        AppLanguage("fr-CA", "Français (Canada)", "French (Canada)"),
        AppLanguage("en-GB", "English (UK)", "English (UK)"),
        AppLanguage("de", "Deutsch", "German"),
        AppLanguage("it", "Italiano", "Italian"),
        AppLanguage("nl", "Nederlands", "Dutch"),
        AppLanguage("pl", "Polski", "Polish"),
        AppLanguage("uk", "Українська", "Ukrainian"),
        AppLanguage("ru", "Русский", "Russian"),
        AppLanguage("be", "Беларуская", "Belarusian"),
        AppLanguage("ro", "Română", "Romanian"),
        AppLanguage("el", "Ελληνικά", "Greek"),
        AppLanguage("cs", "Čeština", "Czech"),
        AppLanguage("sk", "Slovenčina", "Slovak"),
        AppLanguage("hu", "Magyar", "Hungarian"),
        AppLanguage("sv", "Svenska", "Swedish"),
        AppLanguage("da", "Dansk", "Danish"),
        AppLanguage("nb", "Norsk bokmål", "Norwegian (Bokmål)"),
        AppLanguage("fi", "Suomi", "Finnish"),
        AppLanguage("is", "Íslenska", "Icelandic"),
        AppLanguage("et", "Eesti", "Estonian"),
        AppLanguage("lv", "Latviešu", "Latvian"),
        AppLanguage("lt", "Lietuvių", "Lithuanian"),
        AppLanguage("sl", "Slovenščina", "Slovenian"),
        AppLanguage("hr", "Hrvatski", "Croatian"),
        AppLanguage("bs", "Bosanski", "Bosnian"),
        AppLanguage("sr-Latn", "Srpski (latinica)", "Serbian (Latin)"),
        AppLanguage("sr-Cyrl", "Српски (ћирилица)", "Serbian (Cyrillic)"),
        AppLanguage("mk", "Македонски", "Macedonian"),
        AppLanguage("bg", "Български", "Bulgarian"),
        AppLanguage("sq", "Shqip", "Albanian"),
        AppLanguage("ca", "Català", "Catalan"),
        AppLanguage("eu", "Euskara", "Basque"),
        AppLanguage("gl", "Galego", "Galician"),
        AppLanguage("ga", "Gaeilge", "Irish"),
        AppLanguage("cy", "Cymraeg", "Welsh"),
        AppLanguage("gd", "Gàidhlig", "Scottish Gaelic"),
        AppLanguage("br", "Brezhoneg", "Breton"),
        AppLanguage("mt", "Malti", "Maltese"),
        AppLanguage("lb", "Lëtzebuergesch", "Luxembourgish"),
        AppLanguage("fy", "Frysk", "Western Frisian"),
        AppLanguage("tr", "Türkçe", "Turkish"),
        AppLanguage("az", "Azərbaycan dili", "Azerbaijani"),
        AppLanguage("kk", "Қазақ тілі", "Kazakh"),
        AppLanguage("uz", "Oʻzbekcha", "Uzbek"),
        AppLanguage("ky", "Кыргызча", "Kyrgyz"),
        AppLanguage("tk", "Türkmençe", "Turkmen"),
        AppLanguage("tg", "Тоҷикӣ", "Tajik"),
        AppLanguage("tt", "Татарча", "Tatar"),
        AppLanguage("mn", "Монгол", "Mongolian"),
        AppLanguage("hy", "Հայերեն", "Armenian"),
        AppLanguage("ka", "ქართული", "Georgian"),
        AppLanguage("ar", "العربية", "Arabic", isRtl = true),
        AppLanguage("he", "עברית", "Hebrew", isRtl = true),
        AppLanguage("fa", "فارسی", "Persian", isRtl = true),
        AppLanguage("ur", "اردو", "Urdu", isRtl = true),
        AppLanguage("ps", "پښتو", "Pashto", isRtl = true),
        AppLanguage("sd", "سنڌي", "Sindhi", isRtl = true),
        AppLanguage("ckb", "کوردیی ناوەندی", "Central Kurdish", isRtl = true),
        AppLanguage("ug", "ئۇيغۇرچە", "Uyghur", isRtl = true),
        AppLanguage("kmr", "Kurdî (Kurmancî)", "Kurdish (Kurmanji)"),
        AppLanguage("hi", "हिन्दी", "Hindi"),
        AppLanguage("bn", "বাংলা", "Bengali"),
        AppLanguage("pa", "ਪੰਜਾਬੀ", "Punjabi (Gurmukhi)"),
        AppLanguage("mr", "मराठी", "Marathi"),
        AppLanguage("gu", "ગુજરાતી", "Gujarati"),
        AppLanguage("ta", "தமிழ்", "Tamil"),
        AppLanguage("te", "తెలుగు", "Telugu"),
        AppLanguage("kn", "ಕನ್ನಡ", "Kannada"),
        AppLanguage("ml", "മലയാളം", "Malayalam"),
        AppLanguage("or", "ଓଡ଼ିଆ", "Odia"),
        AppLanguage("as", "অসমীয়া", "Assamese"),
        AppLanguage("ne", "नेपाली", "Nepali"),
        AppLanguage("si", "සිංහල", "Sinhala"),
        AppLanguage("kok", "कोंकणी", "Konkani"),
        AppLanguage("mai", "मैथिली", "Maithili"),
        AppLanguage("id", "Bahasa Indonesia", "Indonesian"),
        AppLanguage("ms", "Bahasa Melayu", "Malay"),
        AppLanguage("jv", "Basa Jawa", "Javanese"),
        AppLanguage("su", "Basa Sunda", "Sundanese"),
        AppLanguage("vi", "Tiếng Việt", "Vietnamese"),
        AppLanguage("th", "ไทย", "Thai"),
        AppLanguage("lo", "ລາວ", "Lao"),
        AppLanguage("km", "ខ្មែរ", "Khmer"),
        AppLanguage("my", "မြန်မာ", "Burmese"),
        AppLanguage("fil", "Filipino", "Filipino"),
        AppLanguage("ceb", "Cebuano", "Cebuano"),
        AppLanguage("ja", "日本語", "Japanese"),
        AppLanguage("ko", "한국어", "Korean"),
        AppLanguage("zh-Hans", "简体中文", "Chinese (Simplified)"),
        AppLanguage("zh-Hant", "繁體中文", "Chinese (Traditional)"),
        AppLanguage("mi", "Te Reo Māori", "Māori"),
        AppLanguage("sw", "Kiswahili", "Swahili"),
        AppLanguage("am", "አማርኛ", "Amharic"),
        AppLanguage("ti", "ትግርኛ", "Tigrinya"),
        AppLanguage("om", "Afaan Oromoo", "Oromo"),
        AppLanguage("so", "Soomaali", "Somali"),
        AppLanguage("ha", "Hausa", "Hausa"),
        AppLanguage("yo", "Yorùbá", "Yoruba"),
        AppLanguage("ig", "Igbo", "Igbo"),
        AppLanguage("zu", "isiZulu", "Zulu"),
        AppLanguage("xh", "isiXhosa", "Xhosa"),
        AppLanguage("af", "Afrikaans", "Afrikaans"),
        AppLanguage("st", "Sesotho", "Southern Sotho"),
        AppLanguage("tn", "Setswana", "Setswana"),
        AppLanguage("nso", "Sesotho sa Leboa", "Northern Sotho"),
        AppLanguage("rw", "Ikinyarwanda", "Kinyarwanda"),
        AppLanguage("sn", "chiShona", "Shona"),
        AppLanguage("ny", "Chichewa", "Chichewa"),
        AppLanguage("mg", "Malagasy", "Malagasy"),
        AppLanguage("ln", "Lingála", "Lingala"),
        AppLanguage("wo", "Wolof", "Wolof"),
        AppLanguage("qu", "Runasimi", "Quechua"),
        AppLanguage("gn", "Avañe'ẽ", "Guarani"),
        AppLanguage("ht", "Kreyòl ayisyen", "Haitian Creole"),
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
