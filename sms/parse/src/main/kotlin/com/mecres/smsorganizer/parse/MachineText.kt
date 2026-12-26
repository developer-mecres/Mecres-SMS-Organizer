package com.mecres.smsorganizer.parse

/**
 * Texts written by apps, not people: UPI and bank apps send (or receive) a code word and one long token to prove which
 * SIM is in the phone, e.g. "HDFCUPI XtXIxBiQ…". They belong with service messages, never with personal ones.
 */
object MachineText {
    private val SHAPE = Regex("""[A-Z][A-Z0-9]{1,15}\s+(\S{24,})""")

    fun matches(body: String): Boolean {
        val token = SHAPE.matchEntire(body.trim())?.groupValues?.get(1) ?: return false
        // A dot or "://" means a web or mail address, which people do send.
        return '.' !in token && "://" !in token && token.any { it.isDigit() } && token.any { it.isLetter() }
    }
}
