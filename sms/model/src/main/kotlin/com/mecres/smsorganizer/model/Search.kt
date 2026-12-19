package com.mecres.smsorganizer.model

import java.text.Normalizer

/** Search covers every message whatever chip is selected (Arif). */
data class SearchQuery(val text: String, val activeFilter: MessageFilter = MessageFilter.ALL) {
    val effectiveFilter: MessageFilter get() = MessageFilter.ALL

    fun matches(body: String, senderDisplay: String): Boolean =
        SearchHighlighter.ranges(body, text).isNotEmpty() || SearchHighlighter.ranges(senderDisplay, text).isNotEmpty()

    /** FTS5 phrase query with quotes escaped. */
    fun toFtsMatch(): String = "\"" + text.replace("\"", "\"\"") + "\""

    /** The query to run, or null for a blank search box (an empty FTS phrase is an error, and matches nothing useful). */
    fun toFtsMatchOrNull(): String? = text.trim().takeIf { it.isNotEmpty() }?.let { "\"" + it.replace("\"", "\"\"") + "\"" }
}

object SearchHighlighter {
    private val marks = Regex("\\p{Mn}+")

    /** Folds case and removes accents, keeping one output char per input char so ranges map back. */
    private fun fold(s: String): String = buildString(s.length) {
        for (ch in s) {
            val base = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD).replace(marks, "")
            append(if (base.length == 1) base.lowercase().firstOrNull() ?: ch else ch.lowercaseChar())
        }
    }

    fun ranges(text: String, query: String): List<IntRange> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val hay = fold(text); val needle = fold(q)
        val out = mutableListOf<IntRange>()
        var i = hay.indexOf(needle)
        while (i >= 0) { out += i until i + needle.length; i = hay.indexOf(needle, i + needle.length) }
        return out
    }
}
