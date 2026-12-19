package com.mecres.core.telemetry

/**
 * Last line of defence for Sentry beforeSend / beforeBreadcrumb (handoff S9). Removes phone numbers, emails,
 * URLs, digit runs (OTPs, accounts, references), amounts and other apps' package names.
 */
object PiiScrubber {
    private const val OWN_PACKAGE = "com.mecres."
    private val email = Regex("""[\w.+-]+@[\w-]+(\.[\w-]+)+""")
    /** UPI IDs (name@okaxis) have no dot after the @. */
    private val upi = Regex("""[\w.-]+@[A-Za-z][A-Za-z0-9]+\b""")
    private val url = Regex("""\b(?:https?://|www\.)\S+|\b[\w-]+\.(?:ly|co|in|io|me|gl|to|top|xyz|link)/\S*""", RegexOption.IGNORE_CASE)
    private val amount = Regex("""(?:[₹$£€]|\b(?:rs\.?|inr|usd|gbp|eur)\s?)\s?\d[\d,]*(?:\.\d+)?""", RegexOption.IGNORE_CASE)
    private val phone = Regex("""\+?\(?\d[\d\s().-]{6,}\d""")
    private val digits = Regex("""\d{4,}""")
    private val masked = Regex("""\b[xX*]{1,}\d+""")
    private val pkg = Regex("""\b(?:com|org|net|in|io|app)\.[a-z0-9_]+(?:\.[A-Za-z0-9_$]+)*""")

    private val sensitiveKeys = setOf("body", "text", "sender", "address", "number", "phone", "url", "link", "amount", "account", "otp", "email", "package", "contact")

    fun scrub(input: String): String {
        var s = input
        s = pkg.replace(s) { if (it.value.startsWith(OWN_PACKAGE)) it.value else "[pkg]" }
        s = email.replace(s, "[email]")
        s = upi.replace(s, "[upi]")
        s = url.replace(s, "[url]")
        s = amount.replace(s, "[amount]")
        s = masked.replace(s, "[acct]")
        s = phone.replace(s) { if (it.value.count(Char::isDigit) >= 7) "[phone]" else it.value }
        s = digits.replace(s, "[n]")
        return s
    }

    fun scrubData(data: Map<String, String>): Map<String, String> =
        data.filterKeys { k -> sensitiveKeys.none { k.lowercase().contains(it) } }.mapValues { scrub(it.value) }
}
