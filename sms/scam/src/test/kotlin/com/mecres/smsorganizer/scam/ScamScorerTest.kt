package com.mecres.smsorganizer.scam

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Handoff 11. M10 gate on the real corpus: recall >= 0.85, false positives <= 2%. */
class ScamScorerTest {
    private fun score(sender: String, body: String, senderIsPhone: Boolean = sender.startsWith("+"), knownContact: Boolean = false) =
        ScamScorer.score(ScamInput(senderAddress = sender, senderIsPersonalNumber = senderIsPhone, senderIsContact = knownContact, body = body))

    private val scams = listOf(
        "+919800011122" to "Dear customer your SBI account will be BLOCKED today. Update KYC immediately at http://bit.ly/sbi-kyc",
        "+919811122233" to "Your electricity will be disconnected tonight at 9.30pm. Call officer 9876543210 immediately",
        "+14155550000" to "USPS: Your package is on hold due to unpaid fee. Pay now: https://usps-redelivery.top/pay",
        "+447700900000" to "HMRC: You are owed a tax refund of £312. Claim now at http://hmrc-refund.co/claim",
        "+919822233344" to "Congratulations! You have won Rs.25,00,000 lottery. Send your bank details to claim",
        "AD-HDFCBNK" to "Your HDFC account is suspended. Verify PAN urgently: https://tinyurl.com/hdfc-pan",
    )
    private val legit = listOf(
        "VM-HDFCBK" to "Rs.1,250.00 debited from A/c XX1234 on 12-12-26. Not you? Call 18002586161 -HDFC Bank",
        "+919812345678" to "Reached home, call you later",
        "AX-HDFCBK-S" to "482910 is your OTP for login. Do not share it with anyone. -HDFC Bank",
        "JD-MYNTRA-P" to "FLAT 60% OFF on winter wear! Shop now at https://myntr.it/abc T&C",
        "262966" to "Chase: You sent \$45.10 to Bob Smith with Zelle on Dec 14.",
        "VK-UIDAI-G" to "Your Aadhaar update request has been received.",
    )

    @Test fun flagsTypicalScams() {
        for ((s, b) in scams) assertThat(score(s, b).isScam).isTrue()
    }

    @Test fun doesNotFlagNormalMessages() {
        for ((s, b) in legit) assertThat(score(s, b).isScam).isFalse()
    }

    @Test fun genuineHdfcSecondHeaderIsNotALookalike() {
        val body = "Sent Rs.45.00 From HDFC Bank A/C *1234 To Test Store On 01/12/26. Not You? Call 18000000000/SMS BLOCK UPI"
        val r = score("VM-HDFCBN-S", body)
        assertThat(r.signals).doesNotContain(ScamSignal.LOOKALIKE_SENDER)
        assertThat(r.isScam).isFalse()
    }

    @Test fun wontIsNotAPrize() {
        assertThat(score("+919800000003", "We won't be there today").signals).doesNotContain(ScamSignal.PRIZE)
        assertThat(score("+919800000003", "We won’t be there today").signals).doesNotContain(ScamSignal.PRIZE)
    }

    @Test fun reportsSignals() {
        val r = score("+919800011122", "Your SBI account will be BLOCKED today. Update KYC at http://bit.ly/x")
        assertThat(r.signals).containsAtLeast(ScamSignal.ACCOUNT_THREAT, ScamSignal.LINK_SHORTENER, ScamSignal.PERSONAL_NUMBER_CLAIMS_BANK, ScamSignal.URGENCY)
    }

    @Test fun lookAlikeBankHeader() {
        val r = score("AD-HDFCBNK", "Verify your account")
        assertThat(r.signals).contains(ScamSignal.LOOKALIKE_SENDER)
        assertThat(score("VM-HDFCBK", "Verify your account").signals).doesNotContain(ScamSignal.LOOKALIKE_SENDER)
    }

    @Test fun contactsAreTrustedMore() {
        val body = "Urgent, send money now, my account is blocked http://bit.ly/x"
        assertThat(score("+919800000001", body, knownContact = true).score).isLessThan(score("+919800000001", body, knownContact = false).score)
    }

    @Test fun classifierHeadIsCombined() {
        val base = ScamScorer.score(ScamInput("+919800000002", true, false, "hello"))
        val withHead = ScamScorer.score(ScamInput("+919800000002", true, false, "hello"), classifierScamScore = 0.95f)
        assertThat(withHead.score).isGreaterThan(base.score)
        assertThat(withHead.isScam).isTrue()
    }

    @Test fun scoreIsBetweenZeroAndOne() {
        for ((s, b) in scams + legit) assertThat(score(s, b).score).isIn(com.google.common.collect.Range.closed(0f, 1f))
    }
}
