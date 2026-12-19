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
class UpiTagger(merchantCategories: Map<String, Long> = emptyMap()) {
    /** Safe to call from the parse worker and the UI at the same time. */
    private val tags = java.util.concurrent.ConcurrentHashMap<String, UpiTag>()

    /** Whole-word, case-insensitive merchant names, longest first ("amazon pay" before "amazon"; "ola" never in "cola"). */
    private val merchants: List<Pair<Regex, Long>> = merchantCategories.entries
        .map { (name, cat) -> name.trim().lowercase() to cat }.filter { it.first.isNotEmpty() }
        .sortedByDescending { it.first.length }
        .map { (name, cat) -> Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(name) + "(?![\\p{L}\\p{N}])") to cat }

    /** Returns the past transactions that changed. */
    fun tag(tag: UpiTag, past: List<Txn>): List<Txn> {
        require(UpiId.isValid(tag.upiId)) { "not a UPI ID" }
        val norm = tag.copy(upiId = UpiId.normalize(tag.upiId))
        tags[norm.upiId] = norm
        return past.filter { it.upiId?.let(UpiId::normalize) == norm.upiId }.map { it.copy(categoryId = norm.categoryId, merchantDisplay = norm.label) }
    }

    fun resolve(t: Txn): Txn {
        t.upiId?.let(UpiId::normalize)?.let { tags[it] }?.let { return t.copy(categoryId = it.categoryId, merchantDisplay = it.label) }
        val hay = listOfNotNull(t.merchantRaw, t.upiId?.substringBefore('@')).joinToString(" ").lowercase()
        val cat = merchants.firstOrNull { (re, _) -> re.containsMatchIn(hay) }?.second
        return t.copy(categoryId = cat ?: t.categoryId)
    }
}
