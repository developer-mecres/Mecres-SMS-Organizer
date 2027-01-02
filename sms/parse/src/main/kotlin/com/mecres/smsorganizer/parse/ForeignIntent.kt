package com.mecres.smsorganizer.parse

import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.Lexicon
import com.mecres.smsorganizer.model.MoneyText
import com.mecres.smsorganizer.model.WordSignal
import java.util.Currency
import java.util.Locale

/**
 * Sorts a text that is not in English, from the words of `lang/words.txt`. One-time codes are found earlier
 * ([com.mecres.smsorganizer.otp.OtpDetector]). Null leaves the decision to the English rules. Pure, so thread-safe.
 */
object ForeignIntent {
    private const val READ = 2_000
    private val ENGLISH = setOf("the", "your", "you", "is", "has", "been", "with", "for", "this", "please")
    private val word = Regex("[a-z]+")

    /** English letters only, and at least three different common English words. */
    fun looksEnglish(body: String): Boolean {
        val text = body.take(READ)
        if (text.any { it.code > 127 && it.isLetter() }) return false
        return word.findAll(text.lowercase()).map { it.value }.filter { it in ENGLISH }.distinct().take(3).count() == 3
    }

    /** [fromPhone]: one word is then not enough, because a friend may send a link and use it. */
    fun categoryOf(body: String, fromPhone: Boolean, optOut: Boolean, country: String): Category? {
        val text = body.take(READ)
        val hits = Lexicon.find(text)
        if (hits.isEmpty()) return null
        val words = hits.mapTo(HashSet()) { it.signal }
        val home = runCatching { Currency.getInstance(Locale("", country)).currencyCode }.getOrNull() ?: "USD"
        val amount by lazy { MoneyText.findAll(text, home).isNotEmpty() }
        val mask by lazy { MoneyText.maskedAccount(MoneyText.asciiDigits(text)) != null }
        val enough = !fromPhone || words.size >= 2

        if (WordSignal.DUE in words && enough && amount) return Category.SERVICES
        val moved = WordSignal.DEBIT in words || WordSignal.CREDIT in words || WordSignal.BALANCE in words
        val held = WordSignal.ACCOUNT in words || WordSignal.BALANCE in words || WordSignal.BANK in words
        // An advert also says "pay" and "card": it must show a card number or a balance to count as money moving.
        val advert = WordSignal.PROMO in words
        if (moved && (held || mask) && (!advert || mask || WordSignal.BALANCE in words) && amount) return Category.TRANSACTIONS
        if (WordSignal.GOV in words && !optOut && enough) return Category.GOVERNMENT
        if (advert) {
            val distinct = hits.filter { it.signal == WordSignal.PROMO }.map { text.substring(it.start, it.end).lowercase() }.distinct().size
            if (distinct >= 2 || WordSignal.SERVICE !in words) return Category.PROMOTIONS
        }
        return Category.SERVICES.takeIf { WordSignal.SERVICE in words && enough }
    }
}
