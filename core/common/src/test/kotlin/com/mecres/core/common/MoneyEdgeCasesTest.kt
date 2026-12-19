package com.mecres.core.common

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/** Review 2026-12-19: edge cases found in the functionality review. */
class MoneyEdgeCasesTest {
    @Test fun trailingZerosBeyondTheCurrencyDecimalsAreAccepted() {
        assertThat(Money.fromDecimal("1250.500", "INR").amountMinor).isEqualTo(125050)
        assertThat(Money.fromDecimal("100.000", "JPY").amountMinor).isEqualTo(100)
    }

    @Test fun realExtraDecimalsAreStillRejected() {
        assertThrows(IllegalArgumentException::class.java) { Money.fromDecimal("12.345", "INR") }
    }

    @Test fun percentOfDoesNotOverflowOnHugeAmounts() {
        val big = Money(Long.MAX_VALUE / 10, "INR")
        assertThat(big.percentOf(big)).isEqualTo(100)
        assertThat(Money(Long.MAX_VALUE / 20, "INR").percentOf(big)).isEqualTo(50)
    }

    @Test fun percentOfZeroBaseWithSpendingIsOverOneHundred() {
        assertThat(Money(1, "INR").percentOf(Money.zero("INR"))).isAtLeast(101)
        assertThat(Money.zero("INR").percentOf(Money.zero("INR"))).isEqualTo(0)
    }
}
