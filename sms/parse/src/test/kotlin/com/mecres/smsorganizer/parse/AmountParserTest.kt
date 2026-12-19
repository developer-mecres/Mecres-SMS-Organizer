package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test

class AmountParserTest {
    private fun first(t: String) = AmountParser.findAll(t).firstOrNull()?.money

    @Test fun indianRupeeForms() {
        assertThat(first("Rs.1,250.00 debited")).isEqualTo(Money(125_000, "INR"))
        assertThat(first("Rs 1250 debited")).isEqualTo(Money(125_000, "INR"))
        assertThat(first("INR 1,23,456.78 credited")).isEqualTo(Money(12_345_678, "INR"))
        assertThat(first("₹499 spent")).isEqualTo(Money(49_900, "INR"))
        assertThat(first("spent ₹ 2,000.5 at")).isEqualTo(Money(200_050, "INR"))
    }

    @Test fun dollarsAndPounds() {
        assertThat(first("You sent \$45.10 to Bob")).isEqualTo(Money(4_510, "USD"))
        assertThat(first("USD 1,000.00 deposit")).isEqualTo(Money(100_000, "USD"))
        assertThat(first("£3.50 paid")).isEqualTo(Money(350, "GBP"))
        assertThat(first("GBP 12 direct debit")).isEqualTo(Money(1_200, "GBP"))
    }

    @Test fun defaultCurrencyForBareAmountsIsNotGuessed() {
        assertThat(AmountParser.findAll("Order 12345 shipped")).isEmpty()
    }

    @Test fun findsSeveralAmountsInOrderWithPositions() {
        val all = AmountParser.findAll("Rs.500 debited. Avl bal Rs.10,000.00")
        assertThat(all.map { it.money }).containsExactly(Money(50_000, "INR"), Money(1_000_000, "INR")).inOrder()
        assertThat(all[0].raw).isEqualTo("Rs.500")
        assertThat("Rs.500 debited. Avl bal Rs.10,000.00".substring(all[1].start, all[1].end)).isEqualTo("Rs.10,000.00")
    }

    @Test fun parseNumberHandlesIndianAndWesternGrouping() {
        assertThat(AmountParser.parseNumber("1,23,456.78", "INR")).isEqualTo(Money(12_345_678, "INR"))
        assertThat(AmountParser.parseNumber("123,456.78", "USD")).isEqualTo(Money(12_345_678, "USD"))
        assertThat(AmountParser.parseNumber("100", "GBP")).isEqualTo(Money(10_000, "GBP"))
        assertThat(AmountParser.parseNumber("abc", "GBP")).isNull()
    }

    @Test fun amountAppearsInText() {
        assertThat(AmountParser.appearsIn("1250.00", "Rs.1,250.00 debited")).isTrue()
        assertThat(AmountParser.appearsIn("1250", "Rs.1,250.00 debited")).isTrue()
        assertThat(AmountParser.appearsIn("9999", "Rs.1,250.00 debited")).isFalse()
    }
}
