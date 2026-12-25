package com.mecres.smsorganizer.telephony

import com.mecres.smsorganizer.finance.AccountType

/**
 * The account a bank's own text is about when it reports no payment or balance: "Your A/c XX4321 is dormant",
 * "Debit card activated, Account # ...4321". Only texts from a recognised bank may be passed in. A text without the
 * number gives nothing, because a nameless account could not be told from the numbered one that appears later.
 */
internal object AccountMention {
    private const val SHOWN_DIGITS = 4
    /** Longer runs are phone numbers or references; a run that goes on with "-555" is a phone number too. */
    private const val NUMBER = """[\s#:*x\u2026.-]{0,20}(\d{3,18})(?![\d/]|[.,-]\d)"""
    private val account = Regex("""(?i)(?<!\bto |beneficiary |payee )\b(?:a/c|acct|account)\b(?:\s{0,2}(?:no\b\.?|number|ending(?: in| with)?))?""" + NUMBER)
    private val creditCard = Regex("""(?i)\bcredit card(?:\s{0,2}(?:no\b\.?|number|ending(?: in| with)?))?""" + NUMBER)
    private val otherCard = Regex("""(?i)\b(?:with|debit) card(?:\s{0,2}(?:no\b\.?|number|ending(?: in| with)?))?""" + NUMBER)

    fun find(body: String, bank: String, country: String): AccountFact? {
        val currency = when (country) { "IN" -> "INR"; "US" -> "USD"; "GB" -> "GBP"; else -> return null }
        fun last4(pattern: Regex) = pattern.find(body)?.groupValues?.get(1)?.takeLast(SHOWN_DIGITS)
        last4(account)?.let { return AccountFact(bank, it, AccountType.CHECKING, currency, country) }
        last4(creditCard)?.let { return AccountFact(bank, it, AccountType.CREDIT, currency, country) }
        return last4(otherCard)?.let { AccountFact(bank, it, AccountType.OTHER, currency, country) }
    }
}
