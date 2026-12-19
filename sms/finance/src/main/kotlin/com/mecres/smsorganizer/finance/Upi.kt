package com.mecres.smsorganizer.finance

object UpiId {
    private val shape = Regex("^[a-z0-9][a-z0-9.\\-_]{0,255}@[a-z][a-z0-9]{1,63}$")
    fun normalize(raw: String): String = raw.trim().lowercase()
    fun isValid(raw: String): Boolean = shape.matches(normalize(raw))
}

data class UpiTag(val upiId: String, val label: String, val categoryId: Long)

/**
 * UPI tagging (handoff 9): a user tag on a UPI ID wins; then the merchant-name map (from the rule packs).
 * Tagging re-tags every past payment with that UPI ID; future payments inherit it.
 */
class UpiTagger(private val merchantCategories: Map<String, Long> = emptyMap()) {
    private val tags = HashMap<String, UpiTag>()

    /** Returns the past transactions that changed. */
    fun tag(tag: UpiTag, past: List<Txn>): List<Txn> {
        val norm = tag.copy(upiId = UpiId.normalize(tag.upiId))
        tags[norm.upiId] = norm
        return past.filter { it.upiId?.let(UpiId::normalize) == norm.upiId }.map { it.copy(categoryId = norm.categoryId, merchantDisplay = norm.label) }
    }

    fun resolve(t: Txn): Txn {
        t.upiId?.let(UpiId::normalize)?.let { tags[it] }?.let { return t.copy(categoryId = it.categoryId, merchantDisplay = it.label) }
        val hay = listOfNotNull(t.merchantRaw, t.upiId?.substringBefore('@')).joinToString(" ").lowercase()
        val cat = merchantCategories.entries.firstOrNull { (name, _) -> hay.contains(name) }?.value
        return t.copy(categoryId = cat ?: t.categoryId)
    }
}
