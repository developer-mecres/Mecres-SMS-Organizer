package com.mecres.smsorganizer.parse

import com.mecres.core.common.Money
import java.math.BigDecimal

data class FoundAmount(val money: Money, val start: Int, val end: Int, val raw: String)

/** Finds currency-marked amounts. Bare numbers are never guessed to be money. */
object AmountParser {
    internal val pattern = Regex("""(?:(₹|\$|£|€|(?<![\p{L}])(?:rs\.?|inr|usd|gbp|eur))\s?)(\d[\d,]*(?:\.\d{1,2})?)(?![\d]|[.,]\d)""", RegexOption.IGNORE_CASE)

    private val plainNumber = Regex("""\d+(\.\d+)?""")
    private val anyNumber = Regex("""\d[\d,]*(?:\.\d+)?""")

    fun currencyOf(marker: String): String = when (marker.lowercase().trimEnd('.')) {
        "₹", "rs", "inr" -> "INR"
        "$", "usd" -> "USD"
        "£", "gbp" -> "GBP"
        "€", "eur" -> "EUR"
        else -> throw IllegalArgumentException(marker)
    }

    fun findAll(text: String): List<FoundAmount> = pattern.findAll(text).mapNotNull { m ->
        val cur = currencyOf(m.groupValues[1])
        parseNumber(m.groupValues[2], cur)?.let { FoundAmount(it, m.range.first, m.range.last + 1, m.value) }
    }.toList()

    /** "1,23,456.78" or "123,456.78" -> Money. Null when it is not a number. */
    fun parseNumber(text: String, currency: String): Money? {
        val cleaned = text.trim().replace(",", "")
        if (!cleaned.matches(plainNumber)) return null
        return runCatching { Money.fromDecimal(cleaned, currency) }.getOrNull()
    }

    /** Normalized decimal string ("1250.00") for an amount text in [currency]. */
    fun normalized(text: String, currency: String): String? = parseNumber(text, currency)?.toDecimalString()

    /** True when [amount] equals a number written in [text] (commas and trailing zeros ignored). */
    fun appearsIn(amount: String, text: String): Boolean {
        val target = runCatching { BigDecimal(amount.replace(",", "")) }.getOrNull() ?: return false
        return anyNumber.findAll(text).any { m ->
            runCatching { BigDecimal(m.value.replace(",", "").trimEnd('.')) }.getOrNull()?.compareTo(target) == 0
        }
    }
}
