package com.mecres.smsorganizer.finance

/**
 * The fixed categories. [id] is what the database stores and [key] is the string resource suffix and the community
 * key, so neither ever changes (TRAVEL is shown as "Holiday/Vacation" since 29 Dec 2026, same id and key).
 * [TRANSFER] is money moved between your own accounts (or a card bill paid); [IGNORE] is one transaction the user
 * left out; [INCOME] is for money in. None of these three is spending. The order is the order shown.
 */
enum class SpendCategory(val id: Long, val key: String) {
    FOOD(1, "food_dining"), GROCERIES(2, "groceries"), SHOPPING(3, "shopping"), TRANSPORT(4, "transport"),
    BILLS(5, "bills"), HOUSING(12, "housing"), LOANS_EMI(13, "loans_emi"), INSURANCE(14, "insurance"),
    HEALTH(7, "health"), PERSONAL_CARE(20, "personal_care"), FITNESS(21, "fitness"), EDUCATION(15, "education"),
    CHILDREN(16, "children"), PETS(22, "pets"), ENTERTAINMENT(6, "entertainment"), TRAVEL(8, "travel"),
    GIFTS_DONATIONS(17, "gifts_donations"), TAXES_FEES(18, "taxes_fees"), CASH_ATM(19, "cash_atm"),
    INVESTMENT(24, "investment"), BUSINESS(23, "business"), OTHER(9, "other"),
    INCOME(11, "income"), TRANSFER(10, "transfer"), IGNORE(99, "ignore");

    companion object {
        fun of(id: Long?): SpendCategory? = entries.firstOrNull { it.id == id }

        /** Real spending: what budgets and the spending chart use. */
        val spendingCategories: List<SpendCategory> = entries.filter { it != INCOME && it != TRANSFER && it != IGNORE }

        /** What money out can be filed under: spending, then Transfer and Ignore. */
        val debitChoices: List<SpendCategory> = spendingCategories + TRANSFER + IGNORE

        /** What money in can be filed under; [OTHER] means plain money in. */
        val creditChoices: List<SpendCategory> = listOf(INCOME, TRANSFER, IGNORE, OTHER)
    }
}

/** Left out by the user: counted nowhere. */
val Txn.isIgnored: Boolean get() = categoryId == SpendCategory.IGNORE.id

/** Tagged Transfer (money between the user's own accounts, or a card bill paid): neither money in nor money out. */
val Txn.isTransfer: Boolean get() = categoryId == SpendCategory.TRANSFER.id

/**
 * Which category a transaction belongs to, first match wins:
 * 1. the user's choice for that one payment: Ignore, then Transfer or Income ([PER_PAYMENT]), then any choice kept for a
 *    payment that names nobody;
 * 2. their newest spending choice for that vendor, however the bank wrote the name (see [VendorKey]), also when the
 *    bank cut the name short;
 * 3. the category the payment already carries, what other users agreed on, a known merchant name, else Other.
 *
 * Transfer and Income are never applied to a whole vendor (one person can send both transfers and real income): the
 * vendor only suggests them, see [hintOf] and [TransferSuggestions]. Immutable once built, so one instance is safe to
 * share between threads; build a new one when the choices change.
 *
 * [choices] are the stored choices in the order they were made (oldest first): when two old choices mean the same
 * vendor, the newer one wins.
 */
class Categorizer(choices: Map<String, Long> = emptyMap(), private val shared: Map<String, Long> = emptyMap()) {
    /** A stored choice and when it was made, relative to the others (higher is newer). */
    private class Pick(val category: Long, val order: Int)

    /** Choices for one payment that names nobody ("txn:"). */
    private val payments = HashMap<String, Long>()
    /** Ignore, Transfer and Income for one payment ("ignore:", "pick:"). */
    private val onePayment = HashMap<String, Long>()
    /** The last Transfer or Income for a vendor, a suggestion only ("hint:"). */
    private val hints = HashMap<String, Long>()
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
            when {
                stored.startsWith(PAYMENT) -> { payments[stored] = category; continue }
                stored.startsWith(IGNORE) || stored.startsWith(PICK) -> { onePayment[stored] = category; continue }
                stored.startsWith(HINT) -> { hints[stored] = category; continue }
                // A "No" to a suggestion; read by TransferSuggestions, never a category.
                stored.startsWith(TransferSuggestions.DISMISS) -> continue
            }
            val key = VendorKey.ofStored(stored)
            if (key == null) { legacy[stored] = category; continue }
            val pick = Pick(category, order)
            vendors[key] = pick
            if (isCuttable(key)) cuttable[key] = pick
        }
        cutLengths = cuttable.keys.map { it.length }.distinct().sorted().toIntArray()
    }

    /**
     * The category the user picked that applies to [t], or null when they never picked one for it: Ignore, Transfer or
     * Income for that one payment, a choice for that one payment, else the newest spending choice that names this vendor
     * in any way, so picking again on any spelling changes all of them.
     */
    fun userChoice(t: Txn): SpendCategory? =
        SpendCategory.IGNORE.takeIf { onePayment[ignoreKey(t)] == SpendCategory.IGNORE.id }
            ?: SpendCategory.of(onePayment[pickKey(t)])?.takeIf { it in PER_PAYMENT }
            ?: SpendCategory.of(payments[paymentKey(t)])
            ?: vendorChoice(t)?.takeUnless { it in PER_PAYMENT }

    /** The newest choice stored for any key of [t]'s vendor, of any kind (old versions also kept Transfer here). */
    private fun vendorChoice(t: Txn): SpendCategory? {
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

    /** What the user chose last time for this vendor and direction, if that was Transfer or Income: a suggestion only. */
    fun hintOf(t: Txn): SpendCategory? {
        val fromHint = SpendCategory.of(hintKey(t)?.let(hints::get))
        // Before 29 Dec 2026 a Transfer or Income choice covered the whole vendor; it now only suggests.
        val legacy = vendorChoice(t)?.takeIf { it in PER_PAYMENT }
        return (fromHint ?: legacy)?.takeIf { it == SpendCategory.TRANSFER || (it == SpendCategory.INCOME && t.direction == Direction.IN) }
    }

    /** The user chose a spending (or plain money-in) category for this vendor, so no hint applies. */
    fun hasSenderChoice(t: Txn): Boolean = vendorChoice(t)?.let { it !in PER_PAYMENT } == true

    /** The user made a choice for this one payment (Ignore, Transfer or Income). */
    fun hasPaymentChoice(t: Txn): Boolean =
        onePayment[ignoreKey(t)] == SpendCategory.IGNORE.id || SpendCategory.of(onePayment[pickKey(t)]) in PER_PAYMENT

    /**
     * Spending only, each payment carrying its category. Transfers and ignored payments are left out; money out with an
     * Income choice (a wrong old choice for its sender) still counts, under Other.
     */
    fun spending(txns: List<Txn>): List<Txn> = txns.mapNotNull { t ->
        val c = categoryOf(t)
        when {
            t.direction != Direction.OUT || c == SpendCategory.TRANSFER || c == SpendCategory.IGNORE -> null
            c == SpendCategory.INCOME -> t.copy(categoryId = SpendCategory.OTHER.id)
            else -> t.copy(categoryId = c.id)
        }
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

        /** Chosen for one payment, never for a whole vendor. */
        val PER_PAYMENT = setOf(SpendCategory.TRANSFER, SpendCategory.INCOME, SpendCategory.IGNORE)

        private const val PAYMENT = "txn:"
        private const val IGNORE = "ignore:"
        private const val PICK = "pick:"
        private const val HINT = "hint:"

        /**
         * What a choice for one payment is remembered under. Built from the bank's own facts, not the row id, so it
         * still fits after the database is rebuilt or restored on another phone.
         */
        fun paymentKey(t: Txn): String = "$PAYMENT${t.postedAtMillis}|${t.money.amountMinor}|${t.money.currency}"

        /** Where an Ignore for this one transaction is remembered (with the other choices, so it is in the backup). */
        fun ignoreKey(t: Txn): String = "$IGNORE${paymentKey(t)}"

        /**
         * Where a Transfer or Income for this one payment is remembered. The direction and the name keep apart a debit and
         * a credit at the same moment, and two payments of the same amount at the same moment to different people.
         */
        fun pickKey(t: Txn): String = "$PICK${t.direction}|${merchantKey(t).orEmpty()}|${paymentKey(t)}"

        /**
         * Where the last Transfer or Income for a vendor is remembered, to suggest it next time. Built from the vendor key,
         * so every spelling of the name shares it; null when the text names nobody (a bare "UPI Payment" names nobody, so
         * one such payment tagged Transfer never suggests it for all the others).
         */
        fun hintKey(t: Txn): String? = VendorKey.of(t).firstOrNull()?.let { "$HINT${t.direction}|$it" }

        /**
         * The rows that choosing [category] for [t] writes, as key to category id; null removes the row. [current] is what
         * [t] shows now and [choices] what is stored. Ignore, Transfer and Income are kept for this one payment (and
         * Transfer or Income also as a hint for the vendor); any other category covers every key of the vendor, or this
         * one payment when it names nobody. Pure; [VendorChoice.plan] turns it into one undoable change.
         */
        fun writesFor(t: Txn, category: SpendCategory, current: SpendCategory, choices: Map<String, Long> = emptyMap()): List<Pair<String, Long?>> {
            val w = mutableListOf<Pair<String, Long?>>()
            val hadIgnore = current == SpendCategory.IGNORE || ignoreKey(t) in choices
            val hadPick = current == SpendCategory.TRANSFER || current == SpendCategory.INCOME || pickKey(t) in choices
            if (hadIgnore && category != SpendCategory.IGNORE) w += ignoreKey(t) to null
            if (hadPick && category !in PER_PAYMENT) w += pickKey(t) to null
            when (category) {
                SpendCategory.IGNORE -> w += ignoreKey(t) to category.id
                SpendCategory.TRANSFER, SpendCategory.INCOME -> {
                    w += pickKey(t) to category.id
                    hintKey(t)?.let { w += it to category.id }
                }
                else -> {
                    val vendor = VendorKey.of(t)
                    if (vendor.isEmpty()) {
                        w += paymentKey(t) to category.id
                    } else {
                        vendor.forEach { w += it to category.id }
                        // Picking on this very payment again means it follows the vendor from now on.
                        if (paymentKey(t) in choices) w += paymentKey(t) to null
                    }
                    // The suggestion follows the latest choice for the vendor.
                    hintKey(t)?.takeIf { hadPick || it in choices }?.let { w += it to null }
                }
            }
            return w.distinctBy { it.first }
        }

        /** How versions before the vendor-key fix saved a choice: the bank's text, lower-cased. Null when it names nobody. */
        fun merchantKey(t: Txn): String? = (t.merchantRaw?.takeIf { it.isNotBlank() } ?: t.upiId)
            ?.trim()?.lowercase()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }

        private val NAMES = mapOf(
            SpendCategory.FOOD to "swiggy zomato dominos mcdonald's mcdonalds kfc starbucks subway pizza restaurant cafe doordash grubhub chipotle dunkin",
            SpendCategory.GROCERIES to "bigbasket blinkit zepto dmart instamart grofers walmart costco kroger safeway aldi grocery supermarket",
            SpendCategory.SHOPPING to "amazon flipkart myntra ajio meesho nykaa target ebay ikea",
            SpendCategory.TRANSPORT to "uber ola rapido lyft metro fastag petrol fuel shell chevron parking irctc",
            SpendCategory.BILLS to "electricity bescom airtel jio vodafone verizon at&t comcast xfinity t-mobile broadband recharge",
            // Housing and Insurance are categories of their own since 29 Dec 2026 (PR 10).
            SpendCategory.HOUSING to "rent",
            SpendCategory.INSURANCE to "insurance lic",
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
