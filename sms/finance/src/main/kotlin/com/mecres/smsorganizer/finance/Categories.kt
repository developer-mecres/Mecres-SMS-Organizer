package com.mecres.smsorganizer.finance

/**
 * The fixed spending categories. [id] is what the database stores, so it never changes; [key] is the string resource
 * suffix. [TRANSFER] is money moved between your own accounts (or a card bill paid), which is not spending.
 */
enum class SpendCategory(val id: Long, val key: String) {
    FOOD(1, "food_dining"), GROCERIES(2, "groceries"), SHOPPING(3, "shopping"), TRANSPORT(4, "transport"),
    BILLS(5, "bills"), ENTERTAINMENT(6, "entertainment"), HEALTH(7, "health"), TRAVEL(8, "travel"),
    OTHER(9, "other"), TRANSFER(10, "transfer");

    companion object {
        fun of(id: Long?): SpendCategory? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Which category a transaction belongs to: the user's choice for that one payment, else their choice for that vendor
 * (however the bank wrote the name, see [VendorKey]), else a known merchant name, else Other. Immutable once built, so
 * one instance is safe to share between threads; build a new one when the choices change.
 *
 * [choices] are the stored choices in the order they were made (oldest first): when two old choices mean the same
 * vendor, the newer one wins.
 */
class Categorizer(choices: Map<String, Long> = emptyMap(), private val shared: Map<String, Long> = emptyMap()) {
    /** A stored choice and when it was made, relative to the others (higher is newer). */
    private class Pick(val category: Long, val order: Int)

    private val payments = HashMap<String, Long>()
    private val vendors = HashMap<String, Pick>()
    /** Keys saved by earlier versions that name no vendor today ("upi payment"); matched as they were then. */
    private val legacy = HashMap<String, Long>()
    /** Names and UPI IDs long enough to be found when the bank cut them short, and their lengths. */
    private val cuttable = java.util.TreeMap<String, Pick>()
    private val cutLengths: IntArray

    init {
        var order = 0
        for ((stored, category) in choices) {
            order++
            if (stored.startsWith("txn:")) { payments[stored] = category; continue }
            val key = VendorKey.ofStored(stored)
            if (key == null) { legacy[stored] = category; continue }
            val pick = Pick(category, order)
            vendors[key] = pick
            if (isCuttable(key)) cuttable[key] = pick
        }
        cutLengths = cuttable.keys.map { it.length }.distinct().sorted().toIntArray()
    }

    /**
     * The category the user picked that applies to [t], or null when they never picked one for it. A choice for that
     * one payment wins; otherwise the newest choice that names this vendor in any way, so picking again on any spelling
     * changes all of them.
     */
    fun userChoice(t: Txn): SpendCategory? {
        payments[paymentKey(t)]?.let { return SpendCategory.of(it) }
        var best: Pick? = null
        for (k in VendorKey.of(t)) {
            for (p in listOfNotNull(vendors[k]) + cutMatches(k)) if (best == null || p.order > best.order) best = p
        }
        best?.let { return SpendCategory.of(it.category) }
        return merchantKey(t)?.let(legacy::get)?.let(SpendCategory::of)
    }

    fun categoryOf(t: Txn): SpendCategory =
        userChoice(t)
            ?: SpendCategory.of(t.categoryId)
            // What other users agreed on for this payee.
            ?: SpendCategory.of(merchantKey(t)?.let(shared::get) ?: t.upiId?.lowercase()?.let(shared::get))
            ?: SpendCategory.of(known.resolve(t.copy(categoryId = null)).categoryId)
            ?: SpendCategory.OTHER

    /** Spending only, each payment carrying its category. */
    fun spending(txns: List<Txn>): List<Txn> = txns.mapNotNull { t ->
        val c = categoryOf(t)
        if (t.direction == Direction.OUT && c != SpendCategory.TRANSFER) t.copy(categoryId = c.id) else null
    }

    /**
     * Choices whose name is the start of [key], or that start with [key]: banks cut long names short ("SAMPLE CAFE
     * HOU"). Only for names of [MIN_CUT] characters or more, so "uber" never reaches "uber eats".
     */
    private fun cutMatches(key: String): List<Pick> {
        if (!isCuttable(key) || cuttable.isEmpty()) return emptyList()
        val found = ArrayList<Pick>(2)
        for (len in cutLengths) {
            if (len >= key.length) break
            cuttable[key.substring(0, len)]?.let(found::add)
        }
        // Longer names that start with this one sort right after it.
        for ((longer, pick) in cuttable.tailMap(key, false)) {
            if (!longer.startsWith(key) || found.size > 64) break
            found += pick
        }
        return found
    }

    private fun isCuttable(key: String) = (key.startsWith("n:") || key.startsWith("u:")) && key.length - 2 >= MIN_CUT

    companion object {
        /** The shortest name that is taken as cut short when it is the start of another. */
        const val MIN_CUT = 10

        /**
         * What a choice for one payment is remembered under. Built from the bank's own facts, not the row id, so it
         * still fits after the database is rebuilt or restored on another phone.
         */
        fun paymentKey(t: Txn): String = "txn:${t.postedAtMillis}|${t.money.amountMinor}|${t.money.currency}"

        /** How versions before the vendor-key fix saved a choice: the bank's text, lower-cased. Null when it names nobody. */
        fun merchantKey(t: Txn): String? = (t.merchantRaw?.takeIf { it.isNotBlank() } ?: t.upiId)
            ?.trim()?.lowercase()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }

        private val NAMES = mapOf(
            SpendCategory.FOOD to "swiggy zomato dominos mcdonald's mcdonalds kfc starbucks subway pizza restaurant cafe doordash grubhub chipotle dunkin",
            SpendCategory.GROCERIES to "bigbasket blinkit zepto dmart instamart grofers walmart costco kroger safeway aldi grocery supermarket",
            SpendCategory.SHOPPING to "amazon flipkart myntra ajio meesho nykaa target ebay ikea",
            SpendCategory.TRANSPORT to "uber ola rapido lyft metro fastag petrol fuel shell chevron parking irctc",
            SpendCategory.BILLS to "electricity bescom airtel jio vodafone verizon at&t comcast xfinity t-mobile broadband recharge insurance rent",
            SpendCategory.ENTERTAINMENT to "netflix spotify hotstar prime bookmyshow pvr inox youtube steam hulu disney",
            SpendCategory.HEALTH to "pharmacy apollo pharmeasy 1mg netmeds cvs walgreens hospital clinic",
            SpendCategory.TRAVEL to "makemytrip goibibo cleartrip indigo airlines airbnb expedia hotel oyo delta united",
        )
        /** Names of more than one word, which the lists above cannot hold. */
        private val PHRASES = mapOf("uber eats" to SpendCategory.FOOD, "amazon fresh" to SpendCategory.GROCERIES, "swiggy instamart" to SpendCategory.GROCERIES)
        private val known = UpiTagger(
            NAMES.entries.flatMap { (c, names) -> names.split(' ').map { it to c.id } }.toMap() + PHRASES.mapValues { it.value.id },
        )
    }
}
