package com.mecres.smsorganizer.parse

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

@Serializable
enum class ExtractionType {
    DEBIT, CREDIT, UPI_DEBIT, UPI_CREDIT, CARD_SPEND, BALANCE, EPF_BALANCE,
    BILL_DUE, BOOKING_TRAIN, BOOKING_FLIGHT, DELIVERY, GOVERNMENT, PROMOTION, OTP, OTHER,
}

/** ExtractionSchema (handoff 8.6) + limit_remaining for card texts (docs/decisions.md D-005). */
@Serializable
data class Extraction(
    val type: ExtractionType,
    val amount: String? = null,
    val currency: String? = null,
    @SerialName("account_last4") val accountLast4: String? = null,
    val merchant: String? = null,
    @SerialName("upi_id") val upiId: String? = null,
    val balance: String? = null,
    @SerialName("limit_remaining") val limitRemaining: String? = null,
    @SerialName("due_date") val dueDate: String? = null,
    val pnr: String? = null,
    @SerialName("travel_date") val travelDate: String? = null,
) {
    fun field(name: String): String? = when (name) {
        "amount" -> amount; "currency" -> currency; "account_last4" -> accountLast4; "merchant" -> merchant
        "upi_id" -> upiId; "balance" -> balance; "limit_remaining" -> limitRemaining; "due_date" -> dueDate
        "pnr" -> pnr; "travel_date" -> travelDate; else -> null
    }

    companion object {
        val FIELDS = listOf("amount", "account_last4", "merchant", "upi_id", "balance", "limit_remaining", "due_date", "pnr", "travel_date")

        fun of(type: ExtractionType, currency: String?, fields: Map<String, String>) = Extraction(
            type = type, amount = fields["amount"], currency = currency, accountLast4 = fields["account_last4"],
            merchant = fields["merchant"], upiId = fields["upi_id"], balance = fields["balance"],
            limitRemaining = fields["limit_remaining"], dueDate = fields["due_date"], pnr = fields["pnr"], travelDate = fields["travel_date"],
        )
    }
}

/** Every LLM output is checked against the schema and against the message. Invalid -> discarded (handoff 8.6). */
object ExtractionValidator {
    private val json = Json { ignoreUnknownKeys = false; isLenient = false }
    private val upi = Regex("^[a-z0-9][a-z0-9.\\-_]*@[a-z][a-z0-9]+$")
    private val iso = Regex("^[A-Z]{3}$")
    private val last4 = Regex("^\\d{3,4}$")

    fun validate(raw: String, message: String): Extraction? {
        val e = runCatching { json.decodeFromString(Extraction.serializer(), raw.trim()) }.getOrNull() ?: return null
        val lower = message.lowercase()
        // Empty or blank strings from the model are not values ("".contains is always true).
        if (Extraction.FIELDS.any { f -> e.field(f)?.isBlank() == true } || e.currency?.isBlank() == true) return null
        if (e.currency != null && !e.currency.matches(iso)) return null
        for (amt in listOfNotNull(e.amount, e.balance, e.limitRemaining)) if (!AmountParser.appearsIn(amt, message)) return null
        if (e.accountLast4 != null && (!e.accountLast4.matches(last4) || !message.contains(e.accountLast4))) return null
        if (e.upiId != null && (!upi.matches(e.upiId.lowercase()) || !lower.contains(e.upiId.lowercase()))) return null
        if (e.merchant != null && !lower.contains(e.merchant.lowercase())) return null
        if (e.pnr != null && !message.contains(e.pnr, ignoreCase = true)) return null
        for (d in listOfNotNull(e.dueDate, e.travelDate)) if (runCatching { LocalDate.parse(d) }.isFailure) return null
        return e
    }
}
