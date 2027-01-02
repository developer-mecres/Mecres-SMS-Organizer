package com.mecres.smsorganizer.telephony

import com.mecres.core.common.Money
import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.otp.OtpDetector
import com.mecres.smsorganizer.parse.AmountParser
import com.mecres.smsorganizer.parse.BankReference
import com.mecres.smsorganizer.parse.DltType
import com.mecres.smsorganizer.parse.Extraction
import com.mecres.smsorganizer.parse.ExtractionType
import com.mecres.smsorganizer.parse.ForeignIntent
import com.mecres.smsorganizer.parse.Institutions
import com.mecres.smsorganizer.parse.ParsePipeline
import com.mecres.smsorganizer.parse.RulePackSet
import com.mecres.smsorganizer.parse.SenderKind
import com.mecres.smsorganizer.parse.SenderNormalizer
import com.mecres.smsorganizer.reminders.ReminderKind
import com.mecres.smsorganizer.scam.ScamInput
import com.mecres.smsorganizer.scam.ScamScorer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

data class AccountFact(val institution: String, val last4: String, val type: AccountType, val currency: String, val country: String)
data class TxnFact(val money: Money, val direction: Direction, val postedAt: Long, val merchant: String?, val upiId: String?, val reference: String?)
data class BalanceFact(val asOf: Long, val available: Money?, val limitRemaining: Money?)
data class ReminderFact(val kind: ReminderKind, val title: String, val dueDay: Long, val amount: Money?, val sourceKey: String)

data class MessageFacts(
    val account: AccountFact? = null,
    val txn: TxnFact? = null,
    /** Further payments listed in the same text. */
    val moreTxns: List<TxnFact> = emptyList(),
    val balance: BalanceFact? = null,
    val reminder: ReminderFact? = null,
    /** A booking that was cancelled: its open reminder is closed. */
    val cancelledKey: String? = null,
    val category: String = "OTHER",
    val isOtp: Boolean = false,
)

/**
 * What one received text says about money and dates. Deliberately strict: showing nothing is better than showing a
 * wrong balance or a bill that does not exist.
 */
class FactExtractor(private val packs: RulePackSet, private val home: String) {
    fun extract(address: String, fullBody: String, receivedAt: Long, sentAt: Long, now: Long, zone: ZoneId, isContact: Boolean): MessageFacts {
        val body = fullBody.take(RULES_READ_CHARS)
        if (OtpDetector.detect(body) != null) return MessageFacts(category = "OTP", isOtp = true)
        val sender = SenderNormalizer.normalize(address, home)
        // People, however they word it, never create bills or balances.
        if (sender.kind == SenderKind.PHONE || sender.kind == SenderKind.EMAIL) return MessageFacts()
        val american = sender.kind == SenderKind.SHORT_CODE && Institutions.american(body) != null
        val country = if (american) "US" else sender.country ?: home
        if (country == "IN" && (sender.kind != SenderKind.DLT_HEADER || sender.dlt?.type == DltType.PROMOTIONAL)) return MessageFacts()
        val bank = if (american) Institutions.american(body) else Institutions.find(sender, body)
        // A real bank header is skipped by the scorer: "HDFCCC" looks like a misspelt "HDFCBK" to it.
        val trusted = bank != null && sender.kind == SenderKind.DLT_HEADER
        if (!trusted && ScamScorer.score(ScamInput(address, false, isContact, fullBody)).isScam) return MessageFacts()

        if (CANCELLED.containsMatchIn(body)) {
            val pnr = PNR.find(body)?.groupValues?.get(1)?.uppercase()
            if (pnr != null) return MessageFacts(cancelledKey = bookingKey(pnr))
        }
        if (bank != null) severalCharges(body, bank, country, receivedAt, sentAt)?.let { return it }
        if (bank != null && trusted) cardBillPaid(body, bank, country, receivedAt, sentAt)?.let { return it }
        val match = (packs.forCountry(country) ?: packs.forCountry(home))?.firstMatch(body)
        val held = bank?.let { AccountMention.find(body, it, country) }
        if (match == null) {
            return ForeignPayment.read(body, sender, bank, country, postedAt(receivedAt, sentAt)) ?: MessageFacts(account = held)
        }
        // A one-word English rule ("sale") can match a foreign word: read such a text as foreign first.
        if (match.rule.kind in ParsePipeline.WEAK_KINDS && !ForeignIntent.looksEnglish(body)) {
            ForeignPayment.read(body, sender, bank, country, postedAt(receivedAt, sentAt))?.let { return it }
        }
        val e = match.extraction()
        val facts = MessageFacts(account = held, category = match.rule.category.name)
        val currency = e.currency ?: return facts
        fun money(text: String?) = text?.let { AmountParser.parseNumber(it, currency) }

        if (e.type == ExtractionType.BILL_DUE || e.type == ExtractionType.BOOKING_TRAIN || e.type == ExtractionType.BOOKING_FLIGHT) {
            return facts.copy(reminder = reminder(e, bank ?: sender.addressNorm, money(e.amount), body, receivedAt, now, zone))
        }
        if (bank == null) return facts
        val direction = when (e.type) {
            ExtractionType.DEBIT, ExtractionType.UPI_DEBIT, ExtractionType.CARD_SPEND -> Direction.OUT
            ExtractionType.CREDIT, ExtractionType.UPI_CREDIT -> Direction.IN
            else -> null
        }
        if (direction != null && NOT_DONE.containsMatchIn(body)) return facts

        val posted = postedAt(receivedAt, sentAt)
        val asOf = if (AS_ON_YESTERDAY.containsMatchIn(body)) {
            Instant.ofEpochMilli(posted).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli() - 1
        } else posted
        val amount = money(e.amount)
        val isBalanceText = e.type == ExtractionType.BALANCE || e.type == ExtractionType.EPF_BALANCE
        val available = if (isBalanceText) amount else money(e.balance)
        val limit = money(e.limitRemaining)
        val type = when {
            e.type == ExtractionType.EPF_BALANCE -> AccountType.PF
            limit != null || (e.type == ExtractionType.CARD_SPEND && CREDIT_CARD.containsMatchIn(body)) -> AccountType.CREDIT
            e.type == ExtractionType.CARD_SPEND -> AccountType.OTHER // may be a debit card
            else -> AccountType.CHECKING
        }
        return facts.copy(
            account = AccountFact(bank, e.accountLast4.orEmpty(), type, currency, country),
            txn = if (direction != null && amount != null) TxnFact(amount, direction, posted, e.merchant, e.upiId, BankReference.find(body)) else null,
            balance = if (available != null || limit != null) BalanceFact(asOf, available, limit) else null,
        )
    }

    private fun postedAt(receivedAt: Long, sentAt: Long) = if (sentAt in (receivedAt - TimeUnit.DAYS.toMillis(30))..receivedAt) sentAt else receivedAt

    /** "Debit card - 1234 charges made ... for $5.00 and $7.50": every amount is a payment of its own. */
    private fun severalCharges(body: String, bank: String, country: String, receivedAt: Long, sentAt: Long): MessageFacts? {
        val m = CHARGES.find(body) ?: return null
        val posted = postedAt(receivedAt, sentAt)
        // Numbered, so two equal amounts in one text are not taken for one payment reported twice.
        val txns = DOLLARS.findAll(m.groupValues[2]).mapNotNull { AmountParser.parseNumber(it.groupValues[1], "USD") }
            .mapIndexed { i, money -> TxnFact(money, Direction.OUT, posted, null, null, "$receivedAt-$i") }.toList()
        if (txns.isEmpty()) return null
        return MessageFacts(
            account = AccountFact(bank, m.groupValues[1], AccountType.OTHER, "USD", country),
            txn = txns.first(), moreTxns = txns.drop(1), category = "TRANSACTIONS",
        )
    }

    /**
     * "Payment of Rs 12,340.00 received on your ... Credit Card ending 4321": money into the card account, so it can be
     * paired with the bank payment that paid it (REQUESTS.md T-07). Only from a bank's own header; a failed payment is not one.
     */
    private fun cardBillPaid(body: String, bank: String, country: String, receivedAt: Long, sentAt: Long): MessageFacts? {
        if (NOT_DONE.containsMatchIn(body) || CARD_FAILED.containsMatchIn(body)) return null
        val m = CARD_PAID_A.find(body) ?: CARD_PAID_B.find(body) ?: return null
        val currency = when (m.groups["cur"]!!.value.lowercase().trimEnd('.')) { "rs", "inr", "₹" -> "INR"; "usd", "$" -> "USD"; else -> return null }
        val money = AmountParser.parseNumber(m.groups["amt"]!!.value, currency) ?: return null
        val last4 = LAST4.find(body.substring(m.range.first))?.groupValues?.get(1).orEmpty()
        return MessageFacts(
            account = AccountFact(bank, last4, AccountType.CREDIT, currency, country),
            txn = TxnFact(money, Direction.IN, postedAt(receivedAt, sentAt), null, null, BankReference.find(body)),
            category = "TRANSACTIONS",
        )
    }

    private fun reminder(e: Extraction, biller: String, amount: Money?, body: String, receivedAt: Long, now: Long, zone: ZoneId): ReminderFact? {
        val bill = e.type == ExtractionType.BILL_DUE
        if (bill && ALREADY_PAID.containsMatchIn(body)) return null
        val date = (if (bill) e.dueDate else e.travelDate)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        // The first scan must not fill "Overdue" with bills from months ago.
        if (date.isBefore(today) && now - receivedAt > TimeUnit.DAYS.toMillis(3)) return null
        if (date.isAfter(today.plusDays(400))) return null
        if (bill) {
            val shown = amount.takeUnless { MINIMUM.containsMatchIn(body) } // the minimum is not the bill
            val last4 = e.accountLast4.orEmpty()
            val title = if (last4.isEmpty()) biller else "$biller ··$last4"
            return ReminderFact(ReminderKind.BILL, title, date.toEpochDay(), shown, "BILL|$biller|$last4|${date.toEpochDay()}|${shown?.amountMinor}")
        }
        val kind = if (e.type == ExtractionType.BOOKING_TRAIN) ReminderKind.TRAIN else ReminderKind.FLIGHT
        val pnr = e.pnr?.uppercase() ?: return null
        return ReminderFact(kind, pnr, date.toEpochDay(), null, bookingKey(pnr))
    }

    private fun bookingKey(pnr: String) = "PNR|$pnr"

    private companion object {
        val NOT_DONE = Regex("""(?i)\b(?:declined|failed|unsuccessful|reversed|will be (?:debited|deducted|taken))\b""")
        val ALREADY_PAID = Regex("""(?i)\b(?:(?:is|been) paid|payment received|successfully paid)\b""")
        val MINIMUM = Regex("""(?i)\bminimum (?:payment|amount|due)\b""")
        val CREDIT_CARD = Regex("""(?i)\bcredit card\b""")
        private const val AMOUNT = """(?<cur>rs\.?|inr|₹|usd|\$)\s*(?<amt>\d[\d,]*(?:\.\d{1,2})?)"""
        val CARD_PAID_A = Regex("""(?i)\bpayment of\s*$AMOUNT\s+(?:has been |is )?received\b.{0,40}?\b(?:for|on|towards) your\b.{0,40}?\bcredit ?card\b""")
        val CARD_PAID_B = Regex("""(?i)\breceived your payment of\s*$AMOUNT\s+(?:for|on|towards) your\b.{0,40}?\bcredit ?card\b""")
        val CARD_FAILED = Regex("""(?i)\b(?:failed|unsuccessful|not received|bounced|dishonou?red)\b""")
        val LAST4 = Regex("""(?i)\b(?:credit ?card|card)\b\s*(?:ending(?: in| with)?|no\.?|xx+|x+|\*+)?\s*(\d{4})\b""")
        val CANCELLED = Regex("""(?i)\bcancel(?:led|ed)\b""")
        val CHARGES = Regex("""(?i)\bdebit card - (\d{4}) charges made .*? for ((?:\$[\d,]+(?:\.\d{2})?(?:,\s*|\s+and\s+)?)+)""")
        val DOLLARS = Regex("""\$([\d,]+(?:\.\d{2})?)""")
        val PNR = Regex("""(?i)\b(?:pnr|booking reference|confirmation)[\s.:#-]*(?=[a-z0-9]*\d)([a-z0-9]{6,10})\b""")
        val AS_ON_YESTERDAY = Regex("""(?i)\bas on yesterday\b|\byesterday's bal\b""")
    }
}
