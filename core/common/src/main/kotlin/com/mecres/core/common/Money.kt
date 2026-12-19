package com.mecres.core.common

import java.math.BigDecimal
import java.util.Currency

/** Money as Long minor units + ISO 4217 code. Never Double (handoff 5). */
data class Money(val amountMinor: Long, val currency: String) : Comparable<Money> {
    init {
        require(currency.length == 3 && currency.all { it in 'A'..'Z' }) { "not an ISO 4217 code: $currency" }
    }

    val isZero get() = amountMinor == 0L
    val isNegative get() = amountMinor < 0L

    operator fun plus(o: Money): Money { same(o); return Money(Math.addExact(amountMinor, o.amountMinor), currency) }
    operator fun minus(o: Money): Money { same(o); return Money(Math.subtractExact(amountMinor, o.amountMinor), currency) }
    operator fun unaryMinus() = Money(Math.negateExact(amountMinor), currency)
    override fun compareTo(other: Money): Int { same(other); return amountMinor.compareTo(other.amountMinor) }

    /** Whole percent of [of], rounded down; 0 when [of] is zero. */
    fun percentOf(of: Money): Int { same(of); return if (of.amountMinor == 0L) 0 else (amountMinor * 100 / of.amountMinor).toInt() }

    fun toDecimalString(): String = BigDecimal.valueOf(amountMinor, fractionDigits(currency)).toPlainString()

    private fun same(o: Money) = require(o.currency == currency) { "currency mismatch: $currency vs ${o.currency}" }

    companion object {
        fun zero(currency: String) = Money(0, currency)

        fun fractionDigits(currency: String): Int =
            runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0)

        /** "1234.5" -> 123450 for INR. Rejects more decimals than the currency has. */
        fun fromDecimal(text: String, currency: String): Money {
            val digits = fractionDigits(currency)
            val bd = BigDecimal(text.trim())
            require(bd.scale() <= digits) { "too many decimals for $currency: $text" }
            return Money(bd.movePointRight(digits).longValueExact(), currency)
        }
    }
}

fun Iterable<Money>.sum(currency: String): Money = fold(Money.zero(currency)) { acc, m -> acc + m }
