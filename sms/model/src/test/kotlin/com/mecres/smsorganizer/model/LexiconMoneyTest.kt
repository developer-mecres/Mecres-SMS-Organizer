package com.mecres.smsorganizer.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.concurrent.Executors

class LexiconMoneyTest {
    private fun one(text: String, home: String = "USD") = MoneyText.findAll(text, home).single().money.let { it.currency to it.amountMinor }

    @Test
    fun amountsInAnyCountrysWriting() {
        assertThat(one("1.234,56 EUR")).isEqualTo("EUR" to 123456L)
        assertThat(one("₹1,23,456.78")).isEqualTo("INR" to 12345678L)
        assertThat(one("8 000,50 руб.")).isEqualTo("RUB" to 800050L)
        assertThat(one("१,२५० रुपये")).isEqualTo("INR" to 125000L)
        assertThat(one("$5", "CAD")).isEqualTo("CAD" to 500L)
        assertThat(one("100 kr", "NOK")).isEqualTo("NOK" to 10000L)
    }

    @Test
    fun aCardNumberBeforeTheCurrencyIsNotTheAmount() {
        assertThat(one("card **1234 EUR 5.00")).isEqualTo("EUR" to 500L)
        assertThat(one("XX1234 ₹1,250.00 debited")).isEqualTo("INR" to 125000L)
        assertThat(one("支出CNY 1250.00")).isEqualTo("CNY" to 125000L)
    }

    @Test
    fun bareAndAbsurdNumbersAreNotMoney() {
        assertThat(MoneyText.findAll("Call 1234567890 about order 55")).isEmpty()
        assertThat(MoneyText.findAll("EUR 99999999999999999999")).isEmpty()
        assertThat(MoneyText.findAll("")).isEmpty()
    }

    @Test
    fun wholeWordsAndEndings() {
        // "sold" (balance) must not be found inside "soldier"; stems still take endings.
        assertThat(Lexicon.signals("The soldier came home")).doesNotContain(WordSignal.THREAT)
        assertThat(Lexicon.signals("Su cuenta fue bloqueada")).contains(WordSignal.THREAT)
        assertThat(Lexicon.signals("see you at lunch")).isEmpty()
    }

    @Test(timeout = 10_000)
    fun longHostileTextIsQuick() {
        val text = "a1,".repeat(100_000) + "списан".repeat(20_000)
        Lexicon.find(text)
        MoneyText.findAll(text.take(2_000))
    }

    @Test(timeout = 20_000)
    fun manyThreadsGetTheSameAnswer() {
        val pool = Executors.newFixedThreadPool(8)
        try {
            val all = (1..200).map { pool.submit<Set<WordSignal>> { Lexicon.signals("Su cuenta fue bloqueada, urgente") } }.map { it.get() }
            assertThat(all.toSet()).containsExactly(setOf(WordSignal.ACCOUNT, WordSignal.THREAT, WordSignal.URGENT))
        } finally { pool.shutdownNow() }
    }
}
