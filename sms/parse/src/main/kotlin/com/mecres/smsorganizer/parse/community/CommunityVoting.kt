package com.mecres.smsorganizer.parse.community

import com.mecres.smsorganizer.model.Category

/**
 * One question from the community list (Arif, 29 Dec 2026): a format or shop that still needs answers.
 * An open question ([disputed] false) has no [counts], so nobody is nudged towards the first answers. A dispute carries
 * how many networks chose each category, most first, as the server sent them.
 */
data class CommunityQuestion(val disputed: Boolean, val counts: List<Pair<String, Int>>) {
    /** [counts] as message categories; names the app does not know are left out. */
    fun messageCounts(): List<Pair<Category, Int>> = counts.mapNotNull { (name, n) -> CategoryWire.parse(name)?.let { it to n } }
}

/** Who may be asked about a message: the rules that do not depend on how many questions were asked today. */
object CommunityAsk {
    /**
     * Only contributors, only about a format the community still needs answers for, never about a one-time code or a
     * personal message, never for a contact's text, and never once the user chose a category for it themselves
     * (their own choice always wins on their phone).
     */
    fun mayAskAboutMessage(question: CommunityQuestion?, current: Category, isContact: Boolean, chose: Boolean, contributing: Boolean): Boolean =
        question != null && contributing && !isContact && !chose && current != Category.OTP && current != Category.PERSONAL
}

/**
 * How often the app may ask community questions: at most [MAX_PER_DAY] a day, by the phone's own day, and never the
 * same question twice. Thread safe: [tryAsk] checks and records in one step, so two screens opening at once cannot
 * both take the last question of the day. The record keeps the newest [MAX_REMEMBERED] questions.
 *
 * Stored in [kv] (the app passes its preferences) as "asked" = "key=time;key=time", "ask_day" and "ask_count".
 * A damaged record is read as far as it makes sense; the rest is dropped.
 */
class AskLimiter(
    private val kv: KeyValue,
    private val zoneOffsetMillis: (Long) -> Long = { 0L },
) {
    private val lock = Any()

    /** True, and recorded, when the question [key] may be asked now; false when it was asked before or today is full. */
    fun tryAsk(key: String, now: Long): Boolean = synchronized(lock) {
        if (!KEY.matches(key)) return false
        val asked = load()
        if (key in asked) return false
        val today = Math.floorDiv(now + zoneOffsetMillis(now), DAY)
        val storedDay = kv.get(DAY_KEY)?.toLongOrNull()
        // A clock set back stays on the stored day, so it cannot open up more questions.
        val count = if (storedDay != null && today <= storedDay) kv.get(COUNT_KEY)?.toIntOrNull()?.coerceAtLeast(0) ?: 0 else 0
        if (count >= MAX_PER_DAY) return false
        asked[key] = now
        while (asked.size > MAX_REMEMBERED) asked.remove(asked.entries.minByOrNull { it.value }!!.key)
        kv.put(ASKED, asked.entries.joinToString(";") { "${it.key}=${it.value}" })
        if (storedDay == null || today > storedDay) kv.put(DAY_KEY, today.toString())
        kv.put(COUNT_KEY, (count + 1).toString())
        true
    }

    fun wasAsked(key: String): Boolean = synchronized(lock) { key in load() }

    fun rememberedCount(): Int = synchronized(lock) { load().size }

    /** Forgets every question asked, for when the user stops contributing or deletes what they shared. */
    fun clear() = synchronized(lock) {
        kv.put(ASKED, null); kv.put(DAY_KEY, null); kv.put(COUNT_KEY, null)
    }

    private fun load(): LinkedHashMap<String, Long> {
        val out = LinkedHashMap<String, Long>()
        for (entry in kv.get(ASKED).orEmpty().split(';')) {
            val key = entry.substringBefore('=', "")
            val time = entry.substringAfter('=', "").toLongOrNull() ?: continue
            if (KEY.matches(key)) out[key] = time
        }
        return out
    }

    companion object {
        const val MAX_PER_DAY = 3
        const val MAX_REMEMBERED = 500
        private const val DAY = 86_400_000L
        private const val ASKED = "asked"
        private const val DAY_KEY = "ask_day"
        private const val COUNT_KEY = "ask_count"
        private val KEY = Regex("^[A-Za-z0-9:_-]{1,200}$")
    }
}
