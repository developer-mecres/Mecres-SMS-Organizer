package com.mecres.smsorganizer.messages

/**
 * The "To" text: one comma separated string. Everything before the last separator is a chosen person (shown as a
 * chip); what follows it is still being typed. Pure functions, so they are safe from any thread.
 */
object ToField {
    private val SEPARATORS = charArrayOf(',', ';')

    fun chosen(to: String): List<String> = entries(to.substring(0, to.lastIndexOfAny(SEPARATORS) + 1))

    fun draft(to: String): String = to.substring(to.lastIndexOfAny(SEPARATORS) + 1).trimStart()

    /** Every entry, the one being typed included. */
    fun entries(to: String): List<String> = to.split(*SEPARATORS).map { it.trim() }.filter { it.isNotEmpty() }

    /** The same number however it is written: the last nine digits; short numbers must match in full. */
    fun key(number: String): String {
        val digits = number.filter(Char::isDigit)
        return if (digits.length >= 9) digits.takeLast(9) else digits.ifEmpty { number.trim() }
    }

    fun withDraft(to: String, draft: String): String = join(chosen(to)) + draft

    fun remove(to: String, index: Int): String = join(chosen(to).filterIndexed { i, _ -> i != index }) + draft(to)

    /** A suggestion was tapped: it takes the place of what was being typed, after the people already chosen. */
    fun add(to: String, number: String): String = join((chosen(to) + clean(number)).distinctBy(::key))

    /**
     * The picker's Done. [listed] are the numbers it offered and [picked] the ticked ones: unticking removes a
     * person, and numbers typed by hand (not in [listed]) stay. A half typed name is dropped.
     */
    fun select(to: String, listed: List<String>, picked: List<String>): String {
        val offered = listed.map(::key).toSet()
        val wanted = picked.map(::key).toSet()
        val typed = draft(to).trim().takeIf { d -> d.none(Char::isLetter) && d.count(Char::isDigit) >= 3 }
        val kept = (chosen(to) + listOfNotNull(typed)).filter { key(it) !in offered || key(it) in wanted }
        return join((kept + picked.map(::clean)).distinctBy(::key))
    }

    /** A saved contact number may carry dialling pauses after a comma, which would read as another person. */
    private fun clean(number: String): String = number.substringBefore(',').substringBefore(';').trim()

    private fun join(people: List<String>): String = people.filter { it.isNotEmpty() }.joinToString("") { "$it," }
}
