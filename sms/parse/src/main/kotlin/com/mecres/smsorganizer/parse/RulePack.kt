package com.mecres.smsorganizer.parse

import com.mecres.smsorganizer.model.Category
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.util.Locale

enum class RuleKind {
    DEBIT, CREDIT, UPI_DEBIT, CARD_SPEND, BALANCE, EPF_BALANCE, ZELLE, ACH, FASTER_PAYMENT, DIRECT_DEBIT,
    BILL_DUE, BOOKING_TRAIN, BOOKING_FLIGHT, GOVERNMENT, DELIVERY, PROMOTION,
}

@Serializable
data class RuleExample(val text: String, val expect: Map<String, String> = emptyMap())

@Serializable
data class RuleSpec(
    val id: String,
    val kind: RuleKind,
    val type: ExtractionType,
    val category: Category,
    val pattern: String,
    val currency: String? = null,
    val dateFormats: List<String> = emptyList(),
    val examples: List<RuleExample> = emptyList(),
)

@Serializable
data class RulePackSpec(val country: String, val version: Int, val currency: String, val rules: List<RuleSpec>)

data class RuleMatch(val rule: Rule, val fields: Map<String, String>) {
    fun extraction(): Extraction = Extraction.of(rule.type, rule.currency, fields)
}

/** One rule: a regex with named groups amount, last4, merchant, upi, balance, limit, due, pnr, travel. */
class Rule(spec: RuleSpec, packCurrency: String) {
    val id = spec.id
    val kind = spec.kind
    val type = spec.type
    val category = spec.category
    val currency: String = spec.currency ?: packCurrency
    val examples = spec.examples
    private val regex = Regex(spec.pattern)
    private val dateFormats: List<DateTimeFormatter> = spec.dateFormats.map { p ->
        val b = DateTimeFormatterBuilder().parseCaseInsensitive()
        if (p.endsWith("yy") && !p.endsWith("yyyy")) b.appendPattern(p.dropLast(2)).appendValueReduced(ChronoField.YEAR, 2, 2, 2000)
        else b.appendPattern(p)
        b.toFormatter(Locale.ENGLISH)
    }

    private val groups = mapOf(
        "amount" to "amount", "last4" to "account_last4", "merchant" to "merchant", "upi" to "upi_id",
        "balance" to "balance", "limit" to "limit_remaining", "due" to "due_date", "pnr" to "pnr", "travel" to "travel_date",
    )
    private val presentGroups = groups.keys.filter { spec.pattern.contains("(?<$it>") }

    fun match(text: String): RuleMatch? {
        val m = regex.find(text) ?: return null
        val fields = LinkedHashMap<String, String>()
        for (g in presentGroups) {
            val v = m.groups[g]?.value?.trim() ?: continue
            if (v.isEmpty()) continue
            val field = groups.getValue(g)
            fields[field] = when (field) {
                "amount", "balance", "limit_remaining" -> AmountParser.normalized(v, currency) ?: continue
                "due_date", "travel_date" -> parseDate(v) ?: continue
                "upi_id" -> v.lowercase()
                else -> v
            }
        }
        return RuleMatch(this, fields)
    }

    private fun parseDate(v: String): String? =
        dateFormats.firstNotNullOfOrNull { f -> runCatching { LocalDate.parse(v, f).toString() }.getOrNull() }
}

class RulePack(spec: RulePackSpec) {
    val country = spec.country
    val version = spec.version
    val rules: List<Rule> = spec.rules.map { Rule(it, spec.currency) }
    fun firstMatch(text: String): RuleMatch? = rules.firstNotNullOfOrNull { it.match(text) }
}

/** Packs shipped inside the app under resources rules/<country>/<version>.json; updated only by app updates. */
class RulePackSet(val all: List<RulePack>) {
    val countries: List<String> get() = all.map { it.country }
    fun forCountry(country: String): RulePack? = all.firstOrNull { it.country == country }

    companion object {
        private val json = Json { ignoreUnknownKeys = false }
        val BUNDLED = listOf("IN" to 1, "US" to 1, "GB" to 1)

        fun loadBundled(): RulePackSet = RulePackSet(BUNDLED.map { (c, v) ->
            val text = RulePackSet::class.java.getResourceAsStream("/rules/$c/$v.json")!!.bufferedReader().readText()
            RulePack(json.decodeFromString(RulePackSpec.serializer(), text))
        })
    }
}
