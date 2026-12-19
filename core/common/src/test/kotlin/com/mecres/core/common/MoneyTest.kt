package com.mecres.core.common

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class MoneyTest {
    @Test fun addsAndSubtractsInMinorUnits() {
        val a = Money(12_345, "INR")
        val b = Money(655, "INR")
        assertThat(a + b).isEqualTo(Money(13_000, "INR"))
        assertThat(a - b).isEqualTo(Money(11_690, "INR"))
    }

    @Test fun refusesMixingCurrencies() {
        assertThrows(IllegalArgumentException::class.java) { Money(1, "INR") + Money(1, "USD") }
    }

    @Test fun currencyCodeMustBeIso4217() {
        assertThrows(IllegalArgumentException::class.java) { Money(1, "RUPEES") }
        assertThrows(IllegalArgumentException::class.java) { Money(1, "inr") }
    }

    @Test fun zeroAndSign() {
        assertThat(Money.zero("GBP").isZero).isTrue()
        assertThat(Money(-5, "GBP").isNegative).isTrue()
        assertThat(-Money(5, "GBP")).isEqualTo(Money(-5, "GBP"))
    }

    @Test fun fromDecimalString_usesCurrencyFractionDigits() {
        assertThat(Money.fromDecimal("1234.5", "INR")).isEqualTo(Money(123_450, "INR"))
        assertThat(Money.fromDecimal("1234", "USD")).isEqualTo(Money(123_400, "USD"))
        // Japanese yen has no minor unit.
        assertThat(Money.fromDecimal("500", "JPY")).isEqualTo(Money(500, "JPY"))
    }

    @Test fun fromDecimalString_rejectsTooManyDecimals() {
        assertThrows(IllegalArgumentException::class.java) { Money.fromDecimal("1.234", "USD") }
    }

    @Test fun toDecimalString() {
        assertThat(Money(123_450, "INR").toDecimalString()).isEqualTo("1234.50")
        assertThat(Money(-5, "USD").toDecimalString()).isEqualTo("-0.05")
        assertThat(Money(500, "JPY").toDecimalString()).isEqualTo("500")
    }

    @Test fun sumOfEmptyListIsZero() {
        assertThat(emptyList<Money>().sum("EUR")).isEqualTo(Money.zero("EUR"))
        assertThat(listOf(Money(1, "EUR"), Money(2, "EUR")).sum("EUR")).isEqualTo(Money(3, "EUR"))
    }

    @Test fun percentOf() {
        assertThat(Money(800, "INR").percentOf(Money(1000, "INR"))).isEqualTo(80)
        assertThat(Money(1, "INR").percentOf(Money(0, "INR"))).isEqualTo(0)
    }
}
