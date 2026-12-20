package com.mecres.smsorganizer.parse

import java.security.MessageDigest

enum class PlaceholderType { URL, UPI, AMT, DATE, TIME, ACCT, NUM }

data class Placeholder(val type: PlaceholderType, val value: String, val start: Int, val end: Int)

/**
 * Template fingerprint (handoff 8.2): values become placeholders, the rest is the template; its SHA-256 is the
 * template_hash. Expensive models run once per template.
 */
object TemplateFingerprint {
    private val ic = RegexOption.IGNORE_CASE
    private val patterns: List<Pair<PlaceholderType, Regex>> = listOf(
        PlaceholderType.URL to Regex("""\b(?:https?://|www\.)\S+?(?=[,;)]?(?:\s|$))|\b[a-z0-9-]+\.(?:ly|co|in|io|me|gl|to|it|top|xyz|link)/\S+?(?=[,;)]?(?:\s|$))""", ic),
        PlaceholderType.UPI to Regex("""\b[a-z0-9][a-z0-9.\-_]{1,}@[a-z][a-z0-9]{1,}\b""", ic),
        PlaceholderType.AMT to AmountParser.pattern,
        PlaceholderType.DATE to Regex("""\b\d{1,4}[-/.]\d{1,2}[-/.]\d{1,4}\b|\b\d{1,2}[- ]?(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[- ]?\d{2,4}\b""", ic),
        PlaceholderType.TIME to Regex("""\b\d{1,2}:\d{2}(?::\d{2})?(?:\s?[ap]m)?\b""", ic),
        PlaceholderType.ACCT to Regex("""(?<![a-z0-9])[x*]+(\d{3,6})\b|(?<=\bending |\bending in )(\d{3,6})\b""", ic),
        PlaceholderType.NUM to Regex("""\d+(?:[.,]\d+)*"""),
    )

    fun placeholders(text: String): List<Placeholder> {
        val taken = BooleanArray(text.length)
        val out = mutableListOf<Placeholder>()
        for ((type, regex) in patterns) {
            for (m in regex.findAll(text)) {
                val r = m.range
                if (r.isEmpty() || (r.first..r.last).any { taken[it] }) continue
                for (i in r) taken[i] = true
                val value = when (type) {
                    PlaceholderType.ACCT -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: m.value
                    else -> m.value
                }
                out += Placeholder(type, value, r.first, r.last + 1)
            }
        }
        return out.sortedBy { it.start }
    }

    fun normalize(text: String): String {
        val sb = StringBuilder()
        var i = 0
        for (p in placeholders(text)) {
            sb.append(text, i, p.start).append('<').append(p.type.name).append('>')
            i = p.end
        }
        sb.append(text.substring(i))
        return lowerKeepingPlaceholders(sb.toString()).replace(spaces, " ").trim()
    }

    private val tag = Regex("<[A-Z]+>")
    private val spaces = Regex("\\s+")

    private fun lowerKeepingPlaceholders(s: String): String =
        tag.split(s).let { parts ->
            val tags = tag.findAll(s).map { it.value }.toList()
            buildString { parts.forEachIndexed { idx, part -> append(part.lowercase()); if (idx < tags.size) append(tags[idx]) } }
        }

    fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(normalize(text).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
