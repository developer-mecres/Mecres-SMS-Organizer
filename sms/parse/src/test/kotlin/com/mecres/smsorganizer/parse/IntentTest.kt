package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.smsorganizer.model.Category
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** The wording is invented; the situations are those the first rules got wrong on real phones. */
class IntentTest {
    private fun pipeline(home: String) = ParsePipeline(
        RulePackSet.loadBundled(), InMemoryTemplateRuleStore(), InMemoryUserRuleStore(), null, null, InMemoryAskedSenderStore(), home,
    )

    private fun category(sender: String, body: String, home: String = "US", isContact: Boolean = false) = runBlocking {
        pipeline(home).parse(IncomingText(SenderNormalizer.normalize(sender, home), body, null, isContact)).category
    }

    private fun check(expected: Category, sender: String, vararg bodies: String) {
        for (body in bodies) assertWithMessage(body).that(category(sender, body)).isEqualTo(expected)
    }

    @Test fun oneBankSendsBothKinds() {
        check(
            Category.TRANSACTIONS, "55001",
            "Mercury: Your Mercury application for Sample Co has been approved. Get started: https://m.example/a Reply STOP to unsubscribe.",
            "Mercury: Your application for Sample Co is on hold. Reply STOP to unsubscribe. HELP for help.",
            "Bluevine: Your payment to Sample Co was declined. Text STOP to stop",
            "FreeMsg: TD Bank Fraud Dept. Did you attempt \$20.00 at SAMPLE SHOP with card x4321? Reply YES or NO. To Opt Out reply STOP",
        )
        check(
            Category.PROMOTIONS, "55001",
            "Mercury: Enjoy 3 months free on bookkeeping. Learn more: https://m.example/b Reply STOP to unsubscribe.",
            "Bluevine: Simplify your books! Get started today https://b.example/c",
        )
    }

    @Test fun fundraisingIsPromotionalWithOrWithoutAnOptOutLine() = check(
        Category.PROMOTIONS, "+14155550100",
        "Your donation will be matched today. Give now: https://charity.example/x",
        "Defend civil rights with us. Will you make a gift before midnight? https://charity.example/y",
        "Sample Relief: Time to give your zakat: https://relief.example/z Reply STOP to opt out",
    )

    @Test fun eventsWithAnOptOutLineAreNotAdverts() = check(
        Category.SERVICES, "+14155550100",
        "UPS: Delivered your SAMPLE package on 05/11/2026 at 9:15 AM. Reply STOP to cancel msgs",
        "Clinic: You have an appt on 05/11/2026 at 9:15 AM. To confirm reply 1. Reply STOP to opt out of txt reminders.",
        "Your claim has been approved. Reply STOP to unsubscribe",
        "You're subscribed to dental reminders. Msg&Data Rates May Apply. Reply STOP to unsubscribe.",
    )

    @Test fun offersWithoutAnOptOutLineAreAdverts() = check(
        Category.PROMOTIONS, "+14155550100",
        "Last chance! Register for our free webinar: https://learn.example/w",
        "I can cover your vehicle at 79.50 a month: https://auto.example/q",
    )

    @Test fun peopleStayPersonal() {
        check(
            Category.PERSONAL, "+14155550100",
            "Did you sign up for the class?", "The house is for sale again", "My appointment is tomorrow at 9", "Got the refund, payment received!",
        )
        assertThat(category("+14155550100", "Look, 20% off: https://shop.example/a", isContact = true)).isEqualTo(Category.PERSONAL)
        assertThat(category("+14155550100", "Look, 20% off: https://shop.example/a Reply STOP to opt out", isContact = true)).isEqualTo(Category.PROMOTIONS)
    }

    @Test fun aWordFromTheTaxOfficeInAnAdvertIsNotGovernment() {
        check(Category.PROMOTIONS, "55002", "TaxApp: The IRS changed its rules. See where you land: https://tax.example/a Reply STOP to opt out.")
        check(Category.GOVERNMENT, "55003", "USCIS Message: We have taken an action on your case.")
    }

    @Test fun indianBankNoticesAndOffers() {
        assertThat(category("VM-HDFCBK-S", "Login Alert! There was a login to your NetBanking. Not you? Call 18000000000", "IN")).isEqualTo(Category.TRANSACTIONS)
        assertThat(category("VM-HDFCBK-S", "Service Update: Lifetime FREE Credit Card service available. Details: https://b.example/c T&C", "IN")).isEqualTo(Category.PROMOTIONS)
        assertThat(category("VM-SHOPIN-P", "Your order has been shipped", "IN")).isEqualTo(Category.PROMOTIONS)
    }

    @Test fun aUsBankOnAnIndianSimUsesTheUsRules() =
        assertThat(category("692632", "BofA: Available balance is \$1,250.00 on 11/05/2026 for account - 4321. STOP to end account texts", "IN")).isEqualTo(Category.TRANSACTIONS)

    @Test fun emptyTextIsUnclear() = assertThat(IntentScorer.score("").intent).isEqualTo(Intent.UNCLEAR)

    @Test fun hostileTextStaysFast() {
        val inputs = listOf("your account ", "a-", "a.", "your a ", "payment ", "sale ", "\$1 ", "policy at ", "reply stop ").map { it.repeat(2_000 / it.length) }
        IntentScorer.score("warm up")
        for (text in inputs) {
            val start = System.nanoTime()
            IntentScorer.score(text); IntentScorer.looksAutomatic(text)
            assertWithMessage(text.take(12)).that((System.nanoTime() - start) / 1_000_000).isLessThan(1_000L)
        }
    }

    @Test fun manyThreadsGetTheSameAnswer() = runBlocking {
        val body = "Your claim has been approved. Reply STOP to unsubscribe"
        val answers = (1..200).map { async(Dispatchers.Default) { IntentScorer.score(body) } }.awaitAll()
        assertThat(answers.toSet()).hasSize(1)
    }

    @Test fun bankNamesThatAreOrdinaryWordsNeedALabel() {
        assertThat(Institutions.american("Mercury: Your application is on hold")).isEqualTo("Mercury")
        assertThat(Institutions.american("Mercury Systems Alerts: new job alerts")).isNull()
        assertThat(Institutions.american("Wise words for today")).isNull()
        assertThat(Institutions.american("FreeMsg: TD Bank Fraud Dept: Thank you")).isEqualTo("TD Bank")
        assertThat(Institutions.american("<#>BofA: hello")).isEqualTo("Bank of America")
    }

    @Test fun aLongAccountNumberGivesItsLastDigits() {
        val m = RulePackSet.loadBundled().forCountry("IN")!!.firstMatch("Dear Customer, INR 900.00 credited to your A/c No XXXXX654321 on 05/11/2026")
        assertThat(m!!.fields["account_last4"]).isEqualTo("4321")
    }
}
