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
 * Which category a transaction belongs to: the user's choice for that merchant, else their choice for that one
 * payment, else a known merchant name, else Other. Immutable, so safe to share between threads.
 */
class Categorizer(private val choices: Map<String, Long> = emptyMap(), private val shared: Map<String, Long> = emptyMap()) {
    fun categoryOf(t: Txn): SpendCategory =
        // Ignore is chosen for one transaction and wins over the sender's category.
        SpendCategory.IGNORE.takeIf { choices[ignoreKey(t)] == SpendCategory.IGNORE.id }
            ?: SpendCategory.of(merchantKey(t)?.let(choices::get) ?: choices[paymentKey(t)].takeIf { merchantKey(t) == null })
            ?: SpendCategory.of(t.categoryId)
            // What other users agreed on for this payee.
            ?: SpendCategory.of(merchantKey(t)?.let(shared::get) ?: t.upiId?.lowercase()?.let(shared::get))
            ?: SpendCategory.of(known.resolve(t.copy(categoryId = null)).categoryId)
            ?: SpendCategory.OTHER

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

    companion object {
        /**
         * What a choice for one payment that names nobody is remembered under. Built from the bank's own facts, not the
         * row id, so it still fits after the database is rebuilt or restored on another phone.
         */
        fun paymentKey(t: Txn): String = "txn:${t.postedAtMillis}|${t.money.amountMinor}|${t.money.currency}"

        /** Where an Ignore for this one transaction is remembered (with the other choices, so it is in the backup). */
        fun ignoreKey(t: Txn): String = "ignore:${paymentKey(t)}"

        /** What a choice is remembered under; null when the bank text names nobody. */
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
        private val known = UpiTagger(NAMES.entries.flatMap { (c, names) -> names.split(' ').map { it to c.id } }.toMap())
    }
}
