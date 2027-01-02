package com.mecres.smsorganizer.model

import com.mecres.core.common.reporting

/** What a word or phrase in a text message stands for. The name in lower case is the key in `lang/words.txt`. */
enum class WordSignal { DEBIT, CREDIT, ACCOUNT, BALANCE, FAILED, PROMO, URGENT, THREAT, VERIFY, PRIZE, FEE, BANK,
    /** A one-time code. */ OTP,
    /** A bill or payment that is still to be made. */ DUE,
    /** An order, delivery, appointment or application event. */ SERVICE,
    /** A named government body. */ GOV,
}

/** [start] and [end] are positions in the searched text. */
data class WordHit(val signal: WordSignal, val start: Int, val end: Int)

/**
 * Finds the words of bank, payment and scam texts in the languages other than English listed in `lang/words.txt`
 * (English has its own, finer rules). All languages are searched at once, so no language has to be guessed.
 *
 * One pass over the text whatever the number of words (Aho-Corasick), so a long or hostile text cannot make it slow.
 * The table is built once and never changed afterwards, so any number of threads may search it.
 */
object Lexicon {
    private class Term(val signal: WordSignal, val length: Int, val leftBound: Boolean, val rightBound: Boolean)
    private class Node {
        val next = HashMap<Char, Node>()
        var fail: Node? = null
        val out = ArrayList<Term>(0)
    }

    /** Language code to its words, as written in the file. */
    val languages: Map<String, Map<WordSignal, List<String>>> by lazy {
        reporting("Lexicon.load") { parse(Lexicon::class.java.getResourceAsStream("/lang/words.txt")!!.bufferedReader().use { it.readText() }) }
            .getOrDefault(emptyMap())
    }

    private val root: Node by lazy { build() }

    fun find(text: String): List<WordHit> {
        val lower = lowered(text)
        val hits = ArrayList<WordHit>()
        var node = root
        for (i in lower.indices) {
            val c = lower[i]
            while (node !== root && c !in node.next) node = node.fail!!
            node = node.next[c] ?: root
            for (t in node.out) {
                val start = i + 1 - t.length
                if (t.leftBound && start > 0 && partOfWord(lower[start - 1])) continue
                if (t.rightBound && i + 1 < lower.length && partOfWord(lower[i + 1])) continue
                hits += WordHit(t.signal, start, i + 1)
            }
        }
        return hits
    }

    fun signals(text: String): Set<WordSignal> = find(text).mapTo(HashSet()) { it.signal }

    /** Lower case one character at a time, so positions stay those of [text]. */
    private fun lowered(text: String) = String(CharArray(text.length) { fold(text[it].lowercaseChar()) })

    /** Turkish and Azeri write a dotless i that an upper-case I does not lower to. */
    private fun fold(c: Char) = if (c == 'ı') 'i' else c

    private fun partOfWord(c: Char) = c.isLetter() || c.category == CharCategory.NON_SPACING_MARK || c.category == CharCategory.COMBINING_SPACING_MARK

    /** Scripts written without spaces, or with words joined to their neighbours, are matched anywhere. */
    private fun joined(c: Char) = when (Character.UnicodeScript.of(c.code)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL, Character.UnicodeScript.THAI, Character.UnicodeScript.KHMER,
        Character.UnicodeScript.MYANMAR, Character.UnicodeScript.ARABIC, Character.UnicodeScript.HEBREW,
        Character.UnicodeScript.ETHIOPIC, Character.UnicodeScript.LAO -> true
        else -> false
    }

    private fun parse(file: String): Map<String, Map<WordSignal, List<String>>> {
        val out = LinkedHashMap<String, MutableMap<WordSignal, List<String>>>()
        var lang = ""
        for (raw in file.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("//")) continue
            if (line.startsWith("##")) { lang = line.removePrefix("##").trim(); continue }
            val signal = WordSignal.valueOf(line.substringBefore('=').uppercase())
            // A language may have several lines, or blocks, for one signal.
            val words = out.getOrPut(lang) { LinkedHashMap() }
            words[signal] = words[signal].orEmpty() + line.substringAfter('=').split('|').filter { it.isNotBlank() }
        }
        return out
    }

    private fun build(): Node {
        val top = Node()
        for (words in languages.values) for ((signal, list) in words) for (word in list) {
            // A trailing "=" means the whole word only; otherwise endings may follow (stems).
            val whole = word.endsWith("=")
            val term = lowered(word.removeSuffix("="))
            if (term.isEmpty()) continue
            var node = top
            for (c in term) node = node.next.getOrPut(c) { Node() }
            val free = joined(term.first())
            // Two languages may share a term: the looser one (a stem) wins, whichever comes first.
            val old = node.out.indexOfFirst { it.signal == signal }
            val added = Term(signal, term.length, !free, whole && !free)
            if (old < 0) node.out += added else if (node.out[old].rightBound && !added.rightBound) node.out[old] = added
        }
        val queue = ArrayDeque<Node>()
        for (child in top.next.values) { child.fail = top; queue.add(child) }
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            for ((c, child) in node.next) {
                var f = node.fail!!
                while (f !== top && c !in f.next) f = f.fail!!
                child.fail = f.next[c] ?: top
                child.out.addAll(child.fail!!.out)
                queue.add(child)
            }
        }
        return top
    }
}
