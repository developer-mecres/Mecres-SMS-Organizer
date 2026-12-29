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

/** Tagged Transfer (money between the user's own accounts, or a card bill paid): neither money in nor money out. */
val Txn.isTransfer: Boolean get() = categoryId == SpendCategory.TRANSFER.id

/**
 * Which category a transaction belongs to: the user's choice for that merchant, else their choice for that one
 * payment, else a known merchant name, else Other. Immutable, so safe to share between threads.
 */
class Categorizer(private val choices: Map<String, Long> = emptyMap(), private val shared: Map<String, Long> = emptyMap()) {
    fun categoryOf(t: Txn): SpendCategory =
        SpendCategory.of(merchantKey(t)?.let(choices::get) ?: choices[paymentKey(t)].takeIf { merchantKey(t) == null })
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

    companion object {
        /**
         * What a choice for one payment that names nobody is remembered under. Built from the bank's own facts, not the
         * row id, so it still fits after the database is rebuilt or restored on another phone.
         */
        fun paymentKey(t: Txn): String = "txn:${t.postedAtMillis}|${t.money.amountMinor}|${t.money.currency}"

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
