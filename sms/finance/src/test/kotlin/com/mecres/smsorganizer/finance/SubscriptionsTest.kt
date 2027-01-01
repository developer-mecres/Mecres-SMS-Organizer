package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionsTest {
    private val zone = ZoneId.of("UTC")
    private fun at(date: String) = LocalDate.parse(date).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
    private val now = at("2027-01-01")
    private fun day(date: String) = LocalDate.parse(date).toEpochDay()
    private fun read(body: String, home: String = "US", date: String = "2026-12-28", sender: String = "BANK") =
        SubscriptionText.read(sender, body, at(date), home, zone)

    private fun check(home: String, body: String, name: String, amount: Long, currency: String, kind: NoticeKind) {
        val n = read(body, home) ?: throw AssertionError(body)
        assertEquals(body, name, n.name)
        assertEquals(body, Money(amount, currency), n.money)
        assertEquals(body, kind, n.kind)
    }

    @Test fun readsManyCountries() {
        check("US", "Your card was charged $15.49 at NETFLIX.COM", "Netflix", 1549, "USD", NoticeKind.CHARGE)
        check("IN", "Autopay: Rs.649.00 will be debited on 04-01-27 for Netflix", "Netflix", 64900, "INR", NoticeKind.UPCOMING)
        check("IN", "INR 119 debited from A/c XX1234 for Spotify. Avl bal INR 5,000", "Spotify", 11900, "INR", NoticeKind.CHARGE)
        check("GB", "£10.99 paid to Spotify by direct debit", "Spotify", 1099, "GBP", NoticeKind.CHARGE)
        check("DE", "Dein Netflix Abo: 13,99 € wird am 5. Januar abgebucht", "Netflix", 1399, "EUR", NoticeKind.UPCOMING)
        check("FR", "Spotify : 10,99 € prélevé sur votre carte", "Spotify", 1099, "EUR", NoticeKind.CHARGE)
        check("ES", "Tu suscripción a Netflix se renovará el 5 de enero por 12,99 €", "Netflix", 1299, "EUR", NoticeKind.UPCOMING)
        check("BR", "Compra aprovada e debitada: Netflix R$ 39,90", "Netflix", 3990, "BRL", NoticeKind.CHARGE)
        check("JP", "Netflix 支払 ¥1,490", "Netflix", 1490, "JPY", NoticeKind.CHARGE)
        check("AE", "AED 39.00 was debited for Netflix", "Netflix", 3900, "AED", NoticeKind.CHARGE)
        check("CA", "You paid $16.99 to Netflix", "Netflix", 1699, "CAD", NoticeKind.CHARGE)
        check("AU", "Payment of A$18.99 to Netflix was processed", "Netflix", 1899, "AUD", NoticeKind.CHARGE)
        check("ID", "Rp 65.000 telah dibayar untuk Netflix", "Netflix", 6500000, "IDR", NoticeKind.CHARGE)
        check("KR", "Netflix 13,500원 결제", "Netflix", 13500, "KRW", NoticeKind.CHARGE)
        check("SE", "Netflix 149 kr debited", "Netflix", 14900, "SEK", NoticeKind.CHARGE)
    }

    @Test fun anUnknownVendorNeedsRecurringWording() {
        check("IN", "Your FitGym membership of Rs 999 was debited", "FitGym", 99900, "INR", NoticeKind.CHARGE)
        assertTrue(Subscriptions.find(listOfNotNull(read("You paid $9.00 to Joe")), now, zone).isEmpty())
    }

    @Test fun offersLoansFailuresAndOtpsGiveNothing() {
        for (body in listOf(
            "Get Netflix at just $6.99! Subscribe now", "EMI of Rs 5,000 for your loan will be debited on 5 Jan by autopay",
            "Netflix payment of $15.49 declined", "123456 is your OTP for Netflix $15.49", "Your insurance premium of Rs 900 is due, autopay set",
            "Refund of $15.49 from Netflix", "Netflix: watch tonight", "",
        )) assertNull(body, read(body))
    }

    @Test fun readsTheDueDate() {
        assertEquals(day("2027-01-04"), read("Autopay $15.49 for Netflix will be debited on 4 Jan")!!.dueDay)
        assertEquals(day("2027-01-04"), read("Netflix renews on 01/04/2027 for $15.49", "US")!!.dueDay)
        assertEquals(day("2027-04-01"), read("Netflix renews on 01/04/2027 for €15", "FR")!!.dueDay)
        assertEquals(day("2027-01-04"), read("Autopay Rs.649 for Netflix will be debited on 04-01-27", "US")!!.dueDay)
        assertEquals(day("2027-03-04"), read("Your iCloud plan renews on Mar 4 for $12.00 yearly")!!.dueDay)
    }

    private fun charge(date: String, body: String = "$7.99 spent at MediaBox") =
        SubNotice("n:mediabox", "MediaBox", Money(799, "USD"), NoticeKind.CHARGE, at(date))

    @Test fun twoEqualChargesAMonthApartAreAQuestionThreeAreSure() {
        val two = Subscriptions.find(listOf(charge("2026-11-20"), charge("2026-12-20")), now, zone).single()
        assertTrue(!two.sure)
        assertEquals(day("2027-01-20"), two.nextDay)
        assertTrue(Subscriptions.find(listOf(charge("2026-10-20"), charge("2026-11-20"), charge("2026-12-20")), now, zone).single().sure)
        val confirmed = SubscriptionChoices(confirmed = setOf(two.key))
        assertTrue(Subscriptions.find(listOf(charge("2026-11-20"), charge("2026-12-20")), now, zone, confirmed).single().sure)
        assertTrue(Subscriptions.find(listOf(charge("2026-11-20"), charge("2026-12-20")), now, zone, SubscriptionChoices(ignored = setOf(two.key))).isEmpty())
    }

    @Test fun aRepeatedChargeAtAnUnknownShopIsAsked() {
        val list = listOfNotNull(read("Rs.199 spent at MediaBox", "IN", "2026-11-27"), read("Rs.199 spent at MediaBox", "IN", "2026-12-27"))
        val one = Subscriptions.find(list, now, zone).single()
        assertEquals("MediaBox", one.name)
        assertTrue(!one.sure)
    }

    @Test fun irregularShoppingAndEndedPlansAreLeftOut() {
        assertTrue(Subscriptions.find(listOf(charge("2026-12-01"), charge("2026-12-03"), charge("2026-12-20")), now, zone).isEmpty())
        assertTrue(Subscriptions.find(listOf(charge("2026-07-20"), charge("2026-08-20")), now, zone).isEmpty())
    }

    @Test fun cancellingEndsItAndALaterChargeBringsItBack() {
        val paid = read("Charged $15.49 at Netflix", date = "2026-12-10")!!
        val off = read("Your Netflix subscription was cancelled", date = "2026-12-15")!!
        assertTrue(Subscriptions.find(listOf(paid, off), now, zone).isEmpty())
        val again = read("Charged $15.49 at Netflix", date = "2026-12-20")!!
        assertEquals(1, Subscriptions.find(listOf(paid, off, again), now, zone).size)
    }

    @Test fun totalsAverageYearlyPlansPerCurrency() {
        val list = Subscriptions.find(
            listOf(read("Charged $15.49 at Netflix")!!, read("Your iCloud plan renews on Mar 4 for $12.00 yearly")!!), now, zone,
        )
        assertEquals(listOf(Money(1649, "USD")), Subscriptions.monthlyTotals(list))
    }

    @Test fun cadences() {
        assertEquals(Cadence.MONTHLY, Cadence.of(listOf(61, 0, 30, 30)))
        assertEquals(Cadence.WEEKLY, Cadence.of(listOf(0, 7, 14)))
        assertEquals(Cadence.YEARLY, Cadence.of(listOf(0, 365)))
        assertNull(Cadence.of(listOf(0, 30, 75)))
        assertNull(Cadence.of(listOf(5)))
    }

    @Test fun hostileTextIsReadQuickly() {
        val start = System.nanoTime()
        repeat(200) { read("Netflix " + "1,".repeat(5000) + " charged " + "A ".repeat(5000)) }
        assertTrue(System.nanoTime() - start < 20_000_000_000)
    }
}
