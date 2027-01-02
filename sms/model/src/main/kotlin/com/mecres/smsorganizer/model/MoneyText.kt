package com.mecres.smsorganizer.model

import com.mecres.core.common.Money

data class MoneyHit(val money: Money, val start: Int, val end: Int)

/**
 * Finds amounts that carry a currency mark, in any country's way of writing them: mark before or after, decimal
 * comma or point, and digits of any script. Bare numbers are never taken for money. Pure, so thread-safe.
 */
object MoneyText {
    private val MARKS: Map<String, String> = mapOf(
        "₹" to "INR", "rs" to "INR", "rs." to "INR", "रु" to "INR", "रु." to "INR", "रुपये" to "INR", "रुपए" to "INR",
        "ரூ" to "INR", "ரூ." to "INR", "రూ" to "INR", "రూ." to "INR", "ರೂ" to "INR", "ರೂ." to "INR", "രൂപ" to "INR",
        "रू" to "NPR", "रू." to "NPR", "৳" to "BDT", "টাকা" to "BDT", "රු" to "LKR", "රු." to "LKR",
        "£" to "GBP", "€" to "EUR", "r$" to "BRL", "c$" to "CAD", "a$" to "AUD", "nz$" to "NZD", "s$" to "SGD",
        "hk$" to "HKD", "nt$" to "TWD", "us$" to "USD", "mx$" to "MXN", "円" to "JPY", "元" to "CNY", "₩" to "KRW",
        "원" to "KRW", "zł" to "PLN", "zl" to "PLN", "₺" to "TRY", "tl" to "TRY", "rp" to "IDR", "rm" to "MYR",
        "₱" to "PHP", "php" to "PHP", "฿" to "THB", "บาท" to "THB", "₫" to "VND", "đ" to "VND", "vnđ" to "VND",
        "₦" to "NGN", "ksh" to "KES", "tsh" to "TZS", "₽" to "RUB", "руб" to "RUB", "руб." to "RUB", "р." to "RUB",
        "₴" to "UAH", "грн" to "UAH", "₪" to "ILS", "ש\"ח" to "ILS", "лв" to "BGN", "лв." to "BGN", "lei" to "RON",
        "kč" to "CZK", "ft" to "HUF", "дин" to "RSD", "din" to "RSD", "ден" to "MKD", "chf" to "CHF", "fr." to "CHF",
        "ريال" to "SAR", "ر.س" to "SAR", "درهم" to "AED", "د.إ" to "AED", "جنيه" to "EGP", "ج.م" to "EGP",
        "دينار" to "KWD", "تومان" to "IRR", "ریال" to "IRR", "روپے" to "PKR", "ብር" to "ETB", "៛" to "KHR", "ကျပ်" to "MMK",
        "₾" to "GEL", "ლარი" to "GEL", "֏" to "AMD", "դրամ" to "AMD", "₼" to "AZN", "manat" to "AZN", "₮" to "MNT", "төг" to "MNT",
        "₭" to "LAK", "ກີບ" to "LAK", "₸" to "KZT", "тг" to "KZT", "теңге" to "KZT", "so'm" to "UZS", "сўм" to "UZS", "сом" to "KGS",
        "сомонӣ" to "TJS", "ман." to "TMT", "lekë" to "ALL",
    )
    private val CODES = listOf(
        "INR", "USD", "GBP", "EUR", "AED", "SAR", "QAR", "KWD", "BHD", "OMR", "JOD", "IQD", "CAD", "AUD", "NZD", "SGD",
        "HKD", "TWD", "JPY", "CNY", "KRW", "CHF", "SEK", "NOK", "DKK", "ISK", "PLN", "CZK", "HUF", "RON", "BGN", "RSD",
        "TRY", "IDR", "MYR", "PHP", "THB", "VND", "NGN", "KES", "TZS", "UGX", "GHS", "ETB", "ZAR", "EGP", "MAD", "DZD",
        "TND", "PKR", "BDT", "LKR", "NPR", "BRL", "MXN", "ARS", "CLP", "COP", "PEN", "RUB", "UAH", "KZT", "ILS", "IRR",
        "ALL", "GEL", "AMD", "AZN", "MNT", "LAK", "UZS", "KGS", "TJS", "TMT", "BYN", "MKD", "BAM", "MZN", "SOS",
    )
    private val DOLLARS = setOf("USD", "CAD", "AUD", "NZD", "SGD", "HKD", "MXN", "ARS", "CLP", "COP", "TWD")
    private val KRONE = setOf("SEK", "NOK", "DKK", "ISK")
    /** Codes that are also ordinary words ("all 5", "gel 2"): money only in capitals. */
    private val WORDLIKE = setOf("ALL", "GEL", "SOS", "BAM")
    private val MASKED = Regex("""(?:[*•●xX＊]{1,8}|\.{3}|…|尾号|尾號|末尾)[\s-]{0,2}(\d{3,4})(?!\d)""")

    private val mark = (CODES + MARKS.keys + listOf("$", "¥", "kr", "r", "km")).sortedByDescending { it.length }
        .joinToString("|") { Regex.escape(it) }
    private const val NUMBER = """\d(?:[\d]|[.,'’](?=\d)|[   ](?=\d{3}(?!\d)))*"""
    // Bounded repeats only: anyone can send this phone any text. A mark followed by a number belongs to that number
    // ("card **1234 EUR 5.00"), not to the one before it.
    private val pattern = Regex(
        """(?:(?<![\p{IsLatin}\p{IsCyrillic}])($mark)[  .:]{0,2}($NUMBER))|(?:(?<![\d.,])($NUMBER)[  ]{0,2}($mark)(?![a-z])(?![  .:]{0,2}\d))""",
        RegexOption.IGNORE_CASE,
    )

    /** Digits of any script as 0-9. Every other character keeps its place. */
    fun asciiDigits(text: String): String = String(CharArray(text.length) { i ->
        val c = text[i]
        if (c > '9' && c.isDigit()) '0' + Character.digit(c, 10) else if (c == '٫') '.' else if (c == '٬') ',' else c
    })

    /** The last digits of a masked account or card number ("**1234"), or null. */
    fun maskedAccount(text: String): String? = MASKED.find(text)?.groupValues?.get(1)

    /** [homeCurrency] decides what a bare "$", "¥" or "kr" means. */
    fun findAll(text: String, homeCurrency: String = "USD"): List<MoneyHit> = pattern.findAll(asciiDigits(text)).mapNotNull { m ->
        val before = m.groupValues[1]
        val symbol = before.ifEmpty { m.groupValues[4] }
        val number = if (before.isEmpty()) m.groupValues[3] else m.groupValues[2]
        val currency = currencyOf(symbol, homeCurrency) ?: return@mapNotNull null
        val value = decimal(number) ?: return@mapNotNull null
        runCatching { Money.fromDecimal(value, currency) }.getOrNull()?.let { MoneyHit(it, m.range.first, m.range.last + 1) }
    }.toList()

    private fun currencyOf(symbol: String, home: String): String? {
        val s = symbol.lowercase()
        return when (s) {
            "$" -> if (home in DOLLARS) home else "USD"
            "¥" -> if (home == "CNY") "CNY" else "JPY"
            "kr" -> if (home in KRONE) home else "SEK"
            // A rand and a Bosnian mark are too short to trust elsewhere.
            "r" -> "ZAR".takeIf { home == "ZAR" && symbol == "R" }
            "km" -> "BAM".takeIf { home == "BAM" && symbol == "KM" }
            else -> MARKS[s] ?: symbol.uppercase().takeIf { it in CODES && (it !in WORDLIKE || symbol == it) }
        }
    }

    /** "1.234,56", "1,23,456.78", "1 234,5" and "1,500" as a plain decimal. The last separator before 1 or 2 digits is the decimal one. */
    private fun decimal(number: String): String? {
        val last = number.lastIndexOfAny(charArrayOf('.', ','))
        val decimals = if (last >= 0 && number.length - last - 1 in 1..2) number.substring(last + 1) else ""
        val whole = (if (decimals.isEmpty()) number else number.substring(0, last)).filter { it.isDigit() }
        if (whole.isEmpty() || whole.length > 12) return null
        return if (decimals.isEmpty()) whole else "$whole.$decimals"
    }
}
