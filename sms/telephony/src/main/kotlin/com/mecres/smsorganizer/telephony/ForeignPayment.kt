package com.mecres.smsorganizer.telephony

import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.model.Lexicon
import com.mecres.smsorganizer.model.MoneyText
import com.mecres.smsorganizer.model.WordSignal
import com.mecres.smsorganizer.parse.NormalizedSender
import com.mecres.smsorganizer.parse.SenderKind
import java.util.Currency
import java.util.Locale

/**
 * A payment in a language other than English, for which there is no bank rule. As strict as the rest of
 * [FactExtractor]: one clear direction, an amount, an account number or a balance, nothing failed or advertised.
 * The account is named after the sender. Pure, so thread-safe.
 */
internal object ForeignPayment {
    private val MASKED = Regex("""(?:[*•●xX＊]{1,8}|\.{3}|…|尾号|尾號|末尾)[\s-]{0,2}(\d{3,4})(?!\d)""")
    /** How far after a balance word its amount may start. */
    private const val BALANCE_REACH = 25

    fun read(body: String, sender: NormalizedSender, knownBank: String?, country: String, postedAt: Long): MessageFacts? {
        val text = MoneyText.asciiDigits(body)
        val hits = Lexicon.find(text)
        val words = hits.mapTo(HashSet()) { it.signal }
        if (WordSignal.FAILED in words || WordSignal.PROMO in words) return null
        val out = WordSignal.DEBIT in words
        if (out == (WordSignal.CREDIT in words)) return null // neither, or both: not clear which way the money went
        val institution = knownBank ?: sender.addressNorm.takeIf { sender.kind == SenderKind.ALPHANUMERIC || WordSignal.BANK in words } ?: return null
        val home = runCatching { Currency.getInstance(Locale("", country)).currencyCode }.getOrNull() ?: "USD"
        val amounts = MoneyText.findAll(text, home)
        val balanceAt = hits.filter { it.signal == WordSignal.BALANCE }
        val balance = amounts.firstOrNull { a -> balanceAt.any { a.start >= it.end - 1 && a.start - it.end <= BALANCE_REACH } }
        val amount = amounts.firstOrNull { it !== balance } ?: return null
        val last4 = MASKED.find(text)?.groupValues?.get(1).orEmpty()
        if (last4.isEmpty() && balance == null) return null
        val currency = amount.money.currency
        return MessageFacts(
            account = AccountFact(institution, last4, AccountType.OTHER, currency, country),
            txn = TxnFact(amount.money, if (out) Direction.OUT else Direction.IN, postedAt, null, null, null),
            balance = balance?.takeIf { it.money.currency == currency }?.let { BalanceFact(postedAt, it.money, null) },
            category = "TRANSACTIONS",
        )
    }
}
