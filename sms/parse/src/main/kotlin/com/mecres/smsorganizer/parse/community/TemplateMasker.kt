package com.mecres.smsorganizer.parse.community

import com.mecres.smsorganizer.parse.TemplateFingerprint
import java.security.MessageDigest
import java.text.Normalizer

/**
 * Turns a message into the only form of it that may ever leave the phone: its format.
 *
 * Safety comes from an allow list, not a block list: a word is kept only if it is one of the common message words in
 * [Vocabulary]. Every other word (names, places, shops, words in other scripts) becomes `<W>`, and every value
 * (amounts, dates, times, account and card digits, numbers, codes, links, UPI ids and email addresses) becomes its
 * placeholder. A word right after a name cue ("dear", "to", "from", "mr" ...) is kept only if it is one of a few
 * words that are never names ("your", "account", "customer" ...), so a name that is also a word ("Grace", "Will")
 * does not slip through. Runs of `<W>` and `<NUM>` collapse into one, so the length of a name or number is not
 * shown either.
 *
 * Pure, no I/O, thread safe (no shared mutable state). Input is cut at [MAX_INPUT] characters, so a crafted text
 * cannot make it slow.
 */
object TemplateMasker {
    const val MAX_INPUT = 1_000
    const val MAX_OUTPUT = 600
    /** Fewer kept words than this and the template says too little to be worth sharing (or to learn from). */
    const val MIN_KEPT_WORDS = 3

    const val W = "<W>"
    private const val NUM = "<NUM>"
    private const val ID = "<ID>"

    /** Every placeholder the masker can write. Anything else in angle brackets is never produced. */
    val PLACEHOLDERS = setOf("<W>", "<NUM>", "<ID>", "<URL>", "<UPI>", "<AMT>", "<DATE>", "<TIME>", "<ACCT>")

    /** What a masked template may consist of: placeholders, lower-case letters a-z, a few joiners, punctuation, spaces. */
    val ALLOWED = Regex("""^(?:<(?:W|NUM|ID|URL|UPI|AMT|DATE|TIME|ACCT)>|[a-z]|[ '/.&,:;!?()+%*#"₹$£€-])*$""")

    private const val PUNCTUATION = "'/.&,:;!?()+%*#\"₹$£€-"
    /** Ends a name phrase: "Dear Grace, your ..." */
    private const val PHRASE_END = ",.;:!?()-"

    private val word = Regex("""\p{L}[\p{L}\p{M}]*(?:['’/.&-]\p{L}[\p{L}\p{M}]*)*""")
    private val digits = Regex("""\p{N}+""")
    private val idChunk = Regex("""[^\s@]*@[^\s@]+""")
    private val space = Regex("""\s+""")

    private data class Span(val start: Int, val end: Int, val token: String)

    fun mask(body: String): String {
        val text = Normalizer.normalize(body.take(MAX_INPUT), Normalizer.Form.NFKC)
        if (text.isBlank()) return ""
        val taken = BooleanArray(text.length)
        val spans = ArrayList<Span>()
        fun take(start: Int, end: Int, token: String) {
            if (start >= end || (start until end).any { taken[it] }) return
            for (i in start until end) taken[i] = true
            spans += Span(start, end, token)
        }
        // Anything with an @ is an id of some kind; trailing punctuation stays punctuation.
        for (m in idChunk.findAll(text)) {
            var end = m.range.last + 1
            while (end > m.range.first && text[end - 1] in ".,;:!?)") end--
            take(m.range.first, end, if (UPI_HANDLE.matches(text.substring(m.range.first, end))) "<UPI>" else ID)
        }
        for (p in TemplateFingerprint.placeholders(text)) take(p.start, p.end, "<${p.type.name}>")

        val out = ArrayList<String>()
        var trigger = false // the last kept word was a name cue and no phrase end came since
        var lastWord: String? = null
        fun emit(token: String) {
            val last = out.lastOrNull()
            if ((token == W || token == NUM) && last == token) return
            // "<W> <W>" with only a space between: drop the space and the second one.
            if ((token == W || token == NUM) && last == " " && out.getOrNull(out.size - 2) == token) { out.removeAt(out.size - 1); return }
            out += token
        }
        fun gap(from: Int, to: Int) {
            val seg = text.substring(from, to)
            var i = 0
            while (i < seg.length) {
                val c = seg[i]
                when {
                    c.isWhitespace() -> {
                        if (out.isNotEmpty() && out.last() != " ") out += " "
                        i++
                    }
                    c.isLetter() -> {
                        val m = word.find(seg, i)?.takeIf { it.range.first == i }
                        if (m == null) { i++; continue }
                        val w = m.value.lowercase()
                        val keep = if (trigger) w in Vocabulary.NEVER_NAMES else w in Vocabulary.WORDS
                        emit(if (keep) w else W)
                        // A cue starts a name phrase; a never-name word ("your") ends it; an unknown word continues it.
                        trigger = when {
                            w in Vocabulary.NAME_CUES -> true
                            keep -> false
                            else -> trigger
                        }
                        lastWord = w
                        i += m.value.length
                    }
                    c.isDigit() -> {
                        val m = digits.find(seg, i)!!
                        emit(NUM)
                        trigger = false // "to 98765 ...": what follows a value is not that person's name
                        i = m.range.last + 1
                    }
                    c in PUNCTUATION -> {
                        // "Mr. Bill": the dot of a title does not end the name that follows it.
                        if (c in PHRASE_END && !(c == '.' && lastWord in Vocabulary.TITLES)) trigger = false
                        out += c.toString()
                        i++
                    }
                    else -> i++ // symbols, emoji, control characters: dropped
                }
            }
        }
        var at = 0
        for (s in spans.sortedBy { it.start }) {
            gap(at, s.start)
            emit(s.token)
            trigger = false
            at = s.end
        }
        gap(at, text.length)
        val joined = out.joinToString("").replace(space, " ").trim()
        return cut(joined)
    }

    /** Cuts at the last whole token that fits, so a placeholder is never split. */
    private fun cut(s: String): String {
        if (s.length <= MAX_OUTPUT) return s
        val head = s.substring(0, MAX_OUTPUT)
        val open = head.lastIndexOf('<')
        val safe = if (open > head.lastIndexOf('>')) head.substring(0, open) else head
        return safe.substring(0, safe.lastIndexOf(' ').takeIf { it > 0 } ?: safe.length).trim()
    }

    /** Lower-case SHA-256 hex of the masked template, as the server computes it. */
    fun hash(masked: String): String =
        MessageDigest.getInstance("SHA-256").digest(masked.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** True when [masked] is fit to share or to learn from: allowed characters only and enough kept words. */
    fun isShareable(masked: String): Boolean {
        if (masked.isBlank() || masked.length > MAX_OUTPUT || !ALLOWED.matches(masked)) return false
        if (masked.any { it.isDigit() } || '@' in masked) return false
        return keptWords(masked) >= MIN_KEPT_WORDS
    }

    private val placeholder = Regex("""<[A-Z]+>""")
    private val keptWord = Regex("""[a-z]+(?:['/.&-][a-z]+)*""")

    fun keptWords(masked: String): Int = keptWord.findAll(masked.replace(placeholder, " ")).count()

    /** A UPI handle: something@bank, with no dot after the @ (an email address has one). */
    private val UPI_HANDLE = Regex("""^[A-Za-z0-9][A-Za-z0-9._-]*@[A-Za-z][A-Za-z0-9]*$""")
}
