package com.mecres.smsorganizer.parse

enum class SenderKind { PHONE, SHORT_CODE, ALPHANUMERIC, DLT_HEADER, EMAIL }

/** India DLT header type suffix. CHECK AT BUILD: current TRAI suffix rules. */
enum class DltType(val suffix: Char) { PROMOTIONAL('P'), SERVICE('S'), TRANSACTIONAL('T'), GOVERNMENT('G') }

data class DltHeader(val operatorPrefix: String, val entity: String, val type: DltType?)

data class NormalizedSender(val addressNorm: String, val kind: SenderKind, val country: String?, val dlt: DltHeader? = null)

/** Handoff 8.1: E.164 for numbers; DLT headers split; short codes and alphanumeric senders kept. */
object SenderNormalizer {
    private val dlt = Regex("^([A-Z]{2})-([A-Z0-9]{3,9})(?:-([PSTG]))?$")
    private val email = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

    private data class Plan(val code: String, val nationalLength: Int, val trunkPrefix: String?)
    private val plans = mapOf(
        "IN" to Plan("91", 10, "0"),
        "US" to Plan("1", 10, "1"),
        "CA" to Plan("1", 10, "1"),
        "GB" to Plan("44", 10, "0"),
    )

    fun normalize(raw: String, homeCountry: String): NormalizedSender {
        val s = raw.trim()
        val upper = s.uppercase()
        dlt.matchEntire(upper)?.let { m ->
            val type = m.groupValues[3].firstOrNull()?.let { c -> DltType.entries.first { it.suffix == c } }
            return NormalizedSender(m.groupValues[2], SenderKind.DLT_HEADER, "IN", DltHeader(m.groupValues[1], m.groupValues[2], type))
        }
        if (email.matches(s)) return NormalizedSender(s.lowercase(), SenderKind.EMAIL, null)

        val digitsOnly = s.filter(Char::isDigit)
        val looksNumeric = s.isNotEmpty() && s.all { it.isDigit() || it in "+-(). " } && digitsOnly.isNotEmpty()
        if (!looksNumeric) return NormalizedSender(upper.replace(" ", ""), SenderKind.ALPHANUMERIC, homeCountry)

        if (s.startsWith("+")) {
            // "+44 (0)7700 900123": the national trunk 0 written after the country code is dropped.
            val trunkAfterCode = Regex("^\\+\\s*(\\d{1,3})\\s*\\(0\\)").find(s)
            if (trunkAfterCode != null) {
                val code = trunkAfterCode.groupValues[1]
                val rest = s.substring(trunkAfterCode.range.last + 1).filter(Char::isDigit)
                return normalize("+$code$rest", homeCountry)
            }
            val country = plans.entries.filter { digitsOnly.startsWith(it.value.code) && digitsOnly.length == it.value.code.length + it.value.nationalLength }
                .map { it.key }.let { list -> if ("US" in list && homeCountry == "CA") "CA" else list.firstOrNull() }
            return NormalizedSender("+$digitsOnly", SenderKind.PHONE, country)
        }
        if (digitsOnly.length in 3..6) return NormalizedSender(digitsOnly, SenderKind.SHORT_CODE, homeCountry)

        val plan = plans[homeCountry]
        if (plan != null) {
            val national = when {
                digitsOnly.length == plan.nationalLength -> digitsOnly
                plan.trunkPrefix != null && digitsOnly.length == plan.nationalLength + plan.trunkPrefix.length && digitsOnly.startsWith(plan.trunkPrefix) -> digitsOnly.drop(plan.trunkPrefix.length)
                digitsOnly.length == plan.code.length + plan.nationalLength && digitsOnly.startsWith(plan.code) -> digitsOnly.drop(plan.code.length)
                else -> null
            }
            if (national != null) return NormalizedSender("+${plan.code}$national", SenderKind.PHONE, homeCountry)
        }
        return NormalizedSender(digitsOnly, SenderKind.PHONE, null)
    }
}
