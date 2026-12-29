package com.mecres.smsorganizer.finance

import java.text.Normalizer

/**
 * Who a payment went to, as one stable key, so a category chosen once reaches every payment to that vendor even when
 * the bank writes the name differently each time ("Amazon Pa", "AMAZON", "Amazon In"; "SWIGGY*ORDER 12345";
 * "Carnatic Cafe Gurgaon In"; a name cut short). Pure and stateless, so safe from any thread.
 *
 * Keys carry their kind: `b:` a known brand, `n:` any other name, `u:` a UPI ID. Payments that name nobody (or only a
 * label such as "UPI Payment") have no vendor key and are remembered one at a time, see [Categorizer.paymentKey].
 */
object VendorKey {
    /** Longer names are cut here, so a hostile text cannot make matching slow. */
    const val MAX_LENGTH = 80

    /** Names repeat across payments, so each is worked out once. Thread-safe; "" stands for "names nobody". */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private const val CACHE_MAX = 4096

    /** The key for the name the bank wrote, or null when it names nobody. A UPI ID written as the name is a UPI key. */
    fun name(raw: String?): String? {
        if (raw == null) return null
        cache[raw]?.let { return it.ifEmpty { null } }
        return compute(raw).also { key ->
            // Bounded: a flood of distinct names only costs recomputing them.
            if (cache.size >= CACHE_MAX) cache.clear()
            cache[raw] = key ?: ""
        }
    }

    private fun compute(raw: String): String? {
        val text = clean(raw) ?: return null
        upi(text)?.let { return it }
        val tokens = tokens(text)
        if (tokens.isEmpty()) return null
        brand(tokens)?.let { return "b:" + (ALIASES[it] ?: it) }
        return "n:" + tokens.joinToString(" ").take(MAX_LENGTH)
    }

    /** The key for a UPI ID, or null when [raw] is not one. */
    fun upi(raw: String?): String? {
        val v = clean(raw)?.replace(" ", "") ?: return null
        return if (UPI.matches(v)) "u:" + v.take(MAX_LENGTH) else null
    }

    /** Every vendor key of [t], the name's first. */
    fun of(t: Txn): List<String> = listOfNotNull(name(t.merchantRaw), upi(t.upiId)).distinct()

    /**
     * The key a stored choice stands for. Choices saved by this version are already keys; earlier versions saved the
     * bank's text lower-cased, which is read the same way as a new payment's name. Null for a key of no vendor.
     */
    fun ofStored(stored: String): String? = when {
        stored.startsWith("b:") || stored.startsWith("n:") || stored.startsWith("u:") -> stored.takeIf { it.length > 2 }
        stored.startsWith("txn:") -> null
        else -> name(stored)
    }

    /** Lower case, one script form, no invisible or control characters, single spaces. */
    private fun clean(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cut = if (raw.length > 4 * MAX_LENGTH) raw.substring(0, 4 * MAX_LENGTH) else raw
        val v = Normalizer.normalize(cut, Normalizer.Form.NFKC).lowercase()
            .filter { !Character.isISOControl(it) && Character.getType(it) != Character.FORMAT.toInt() }
            .replace(SPACES, " ").trim()
        return v.ifEmpty { null }
    }

    /**
     * The words that name the vendor: order and reference numbers, payment-rail labels, titles, legal suffixes (also
     * when cut short, "pri", "limi") and a trailing city or country are dropped.
     */
    private fun tokens(text: String): List<String> {
        val words = WORD.findAll(text.replace("m/s", " ")).map { it.value.trim('\'', '&', '.') }.filter { it.isNotEmpty() }
            .filterNot { w -> w.count(Char::isDigit) >= 3 || (w.all(Char::isDigit) && w.length >= 2) }
            .filterNot { it in NOISE }
            .toMutableList()
        // From the end: a legal suffix (whole or cut short) and where the shop is.
        while (words.size > 1 && (words.last() in PLACES || isLegal(words.last()))) words.removeAt(words.lastIndex)
        // A name made only of rail labels and the like names nobody.
        return words.takeUnless { it.size == 1 && (it[0] in LEGAL || it[0].length < 2) } ?: emptyList()
    }

    private fun isLegal(w: String) = w in LEGAL || (w.length >= 3 && LEGAL_CUT.any { it.startsWith(w) })

    /** The longest known brand the name starts with, word for word. */
    private fun brand(tokens: List<String>): String? {
        val joined = tokens.joinToString(" ")
        BRANDS.firstOrNull { b -> joined == b || joined.startsWith("$b ") }?.let { return it }
        // "amazon.in", "swiggy*order": the brand glued to something.
        val first = tokens.first()
        return BRANDS.firstOrNull { b -> ' ' !in b && first.startsWith(b) && first.length > b.length && !first[b.length].isLetterOrDigit() }
    }

    private val SPACES = Regex("\\s+")
    private val UPI = Regex("^[a-z0-9][a-z0-9.\\-_]{0,255}@[a-z][a-z0-9]{1,63}$")
    private val WORD = Regex("[\\p{L}\\p{N}'&.]+")

    private val NOISE = setOf(
        "upi", "imps", "neft", "rtgs", "pos", "ecom", "txn", "ref", "refno", "no", "order", "orders", "trip", "payment",
        "payments", "pymt", "transaction", "via", "e", "mandate", "emandate", "id", "mr", "mrs", "ms",
        "shri", "smt", "debit", "credit", "card", "vpa", "to", "at", "by", "for", "the",
    )
    private val LEGAL = setOf("pvt", "private", "ltd", "limited", "llp", "llc", "inc", "co", "corp", "corporation", "company", "plc", "pte", "gmbh")
    /** Cut-short legal words seen in bank texts ("PRIVATE LIMI", "MEDIA PRI"). */
    private val LEGAL_CUT = listOf("private", "limited", "corporation", "company")
    private val PLACES = setOf(
        "in", "ind", "india", "us", "usa", "uk", "gb", "ae", "uae",
        "bangalore", "bengaluru", "blr", "mumbai", "bombay", "delhi", "new", "gurgaon", "gurugram", "noida", "pune", "hyderabad",
        "chennai", "kolkata", "ahmedabad", "bhopal", "indore", "jaipur", "lucknow", "kochi", "chandigarh", "surat", "nagpur",
        "dubai", "london", "singapore",
    )

    private val ALIASES = mapOf("amzn" to "amazon", "mcdonald's" to "mcdonalds", "grofers" to "blinkit")

    /** Distinctive brand names, longest first, so "uber eats" is not "uber" and "swiggy instamart" is not "swiggy". */
    private val BRANDS = listOf(
        "swiggy instamart", "uber eats", "amazon fresh", "amazon prime", "google play", "flipkart minutes",
        "swiggy", "zomato", "dominos", "mcdonalds", "mcdonald's", "starbucks", "bigbasket", "blinkit", "zepto", "dmart",
        "instamart", "grofers", "flipkart", "myntra", "ajio", "meesho", "nykaa", "amazon", "amzn", "uber", "ola", "rapido",
        "lyft", "irctc", "airtel", "jio", "vodafone", "netflix", "spotify", "hotstar", "bookmyshow", "makemytrip",
        "goibibo", "cleartrip", "indigo", "airbnb", "oyo", "pharmeasy", "netmeds", "paytm", "phonepe", "doordash",
        "grubhub", "walmart", "costco", "telegram",
    ).sortedByDescending { it.length }
}
