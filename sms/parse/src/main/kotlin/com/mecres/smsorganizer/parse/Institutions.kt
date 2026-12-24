package com.mecres.smsorganizer.parse

/**
 * The banks whose texts may create money entries. One bank uses many sender ids, so accounts are keyed by the bank,
 * not the sender. CHECK BEFORE RELEASE: compare these with real headers (the rule corpus is synthetic, D-011).
 */
object Institutions {
    /** India: DLT entity names. */
    private val india = mapOf(
        "HDFC Bank" to listOf("HDFCBK", "HDFCCC", "HDFCBN"), "ICICI Bank" to listOf("ICICIB", "ICICIT"),
        "SBI" to listOf("SBIINB", "SBIPSG", "SBIUPI", "CBSSBI", "ATMSBI", "SBICRD", "SBIBNK"), "Axis Bank" to listOf("AXISBK"),
        "Kotak" to listOf("KOTAKB"), "IDFC FIRST" to listOf("IDFCFB"), "PNB" to listOf("PNBSMS"), "Bank of Baroda" to listOf("BOBTXN", "BOBSMS"),
        "Canara Bank" to listOf("CANBNK"), "Union Bank" to listOf("UNIONB"), "IndusInd" to listOf("INDUSB"), "Yes Bank" to listOf("YESBNK"),
        "Federal Bank" to listOf("FEDBNK"), "EPFO" to listOf("EPFOHO"),
    ).flatMap { (name, ids) -> ids.map { it to name } }.toMap()

    /** US short codes are shared, so the text must start with the bank's name. */
    private val unitedStates = listOf("Chase", "Bank of America", "BofA", "Wells Fargo", "Citi", "Fidelity Investments", "Capital One", "Discover", "American Express", "Amex", "U.S. Bank", "PNC", "TD Bank")

    private val britain = listOf("HSBC", "Barclays", "Lloyds", "NatWest", "Santander", "Monzo", "Nationwide", "Halifax", "Starling", "TSB")

    fun find(sender: NormalizedSender, body: String): String? = when {
        sender.kind == SenderKind.PHONE || sender.kind == SenderKind.EMAIL -> null
        sender.kind == SenderKind.DLT_HEADER -> india[sender.addressNorm]
        // A US bank texting a phone with a foreign SIM still comes from a short code.
        sender.country == "IN" && sender.kind != SenderKind.SHORT_CODE -> null
        sender.country == "GB" -> britain.firstOrNull { sender.addressNorm.equals(it, true) || (sender.kind == SenderKind.SHORT_CODE && startsWithName(body, it)) }
        else -> american(body)
    }

    fun american(body: String): String? = unitedStates.firstOrNull { startsWithName(body, it) }
        ?.let { if (it == "BofA") "Bank of America" else if (it == "Amex") "American Express" else it }

    private fun startsWithName(body: String, name: String) = body.startsWith(name, true) && body.getOrNull(name.length)?.isLetterOrDigit() != true
}

object BankReference {
    private val pattern = Regex("""(?i)\b(?:upi|rrn|utr|ref(?:erence)?)(?:\s*(?:no|number|id))?[\s.:#-]*(\d{9,})""")
    fun find(body: String): String? = pattern.find(body)?.groupValues?.get(1)
}
