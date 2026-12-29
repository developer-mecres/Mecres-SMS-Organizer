package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The masked template is the only thing from a message that ever leaves the phone. Every test here is about one way a
 * personal detail could slip through. All texts are made up.
 */
class TemplateMaskerTest {
    private fun mask(s: String) = TemplateMasker.mask(s)

    private fun assertNoneLeak(text: String, vararg secrets: String) {
        val out = mask(text)
        for (s in secrets) assertThat(out.lowercase()).doesNotContain(s.lowercase())
        assertThat(out).doesNotContainMatch("\\p{N}")
        assertThat(out).doesNotContain("@")
    }

    @Test fun bankDebitKeepsFormatAndBankWordsDropsValues() {
        val out = mask("Rs.1,250.00 debited from A/c XX1234 on 12-12-26 to VPA rahul.sharma@okaxis. Avl Bal Rs.5,000.50. Not you? Call 18002586161 - HDFC Bank")
        assertThat(out).isEqualTo("<AMT> debited from a/c <ACCT> on <DATE> to vpa <UPI>. avl bal <AMT>. not you? call <NUM> - hdfc bank")
    }

    @Test fun sameFormatDifferentValuesGivesSameTemplateAndHash() {
        val a = mask("INR 75.00 spent on card XX9876 at AMAZON on 01-01-27. Avl limit INR 12,000")
        val b = mask("INR 2,340.10 spent on card XX1111 at FLIPKART INTERNET on 03-02-27. Avl limit INR 900")
        assertThat(a).isEqualTo(b)
        assertThat(TemplateMasker.hash(a)).isEqualTo(TemplateMasker.hash(b))
        assertThat(TemplateMasker.hash(a)).matches("[0-9a-f]{64}")
    }

    @Test fun personNamesAreRemoved() {
        assertNoneLeak("Dear Arif Syed, Rs 500 received from PRIYA MEHTA in your account", "arif", "syed", "priya", "mehta")
        assertNoneLeak("Hi Neha, your order is shipped", "neha")
        assertNoneLeak("Money sent to Ramesh Kumar Gupta successfully", "ramesh", "kumar", "gupta")
    }

    @Test fun namesThatAreAlsoWordsAreRemovedWhereTheyActAsNames() {
        assertNoneLeak("Dear Grace, your bill is ready", "grace")
        assertNoneLeak("Payment received from Will Smith", "will", "smith")
        assertNoneLeak("Hello Mark, your appointment is confirmed", "mark")
        assertNoneLeak("Mr. Bill Jones, your card is blocked", "jones")
        assertThat(mask("Mr. Bill Jones, your card is blocked")).doesNotContain("bill")
    }

    @Test fun ordinaryWordsAfterNameTriggersStay() {
        assertThat(mask("Rs 500 credited to your account")).isEqualTo("<AMT> credited to your account")
        assertThat(mask("Dear Customer, your card is blocked")).isEqualTo("dear customer, your card is blocked")
    }

    @Test fun phoneNumbersEmailsAndLinksAreRemoved() {
        assertNoneLeak("Call +91 98765 43210 or mail help.me@example.com or visit https://bit.ly/abc123 now", "98765", "example", "bit.ly", "abc")
        assertNoneLeak("Your verification link: www.secure-login.example/reset?u=arif", "secure", "arif", "reset")
    }

    @Test fun codesAndOtpsAreRemoved() {
        assertNoneLeak("123456 is your OTP for login. Do not share it with anyone.", "123456")
        assertNoneLeak("Your code is AB12CD. Valid for 10 minutes", "ab12cd", "ab", "cd")
        assertNoneLeak("[CODE:XY9988] use it to sign in", "xy9988", "xy")
    }

    @Test fun accountCardAndIdNumbersInAnyShapeAreRemoved() {
        assertNoneLeak("Card 4111 1111 1111 1111 charged", "4111", "1111")
        assertNoneLeak("A/C#11111**5555 debited", "5555", "11111")
        assertNoneLeak("PAN ABCDE1234F linked. Aadhaar xxxx xxxx 9012", "abcde", "9012")
        assertNoneLeak("Ref no. UTR123456789012 for your payment", "utr123", "123456789012")
    }

    @Test fun addressesAndPlacesAreRemoved() {
        assertNoneLeak("Your parcel will reach 42 Baker Street, Koramangala, Bengaluru today", "baker", "koramangala", "bengaluru")
    }

    @Test fun nonLatinScriptsKeepNothingOfTheText() {
        val out = mask("प्रिय अरिफ, आपके खाते में 500 रुपये जमा हुए")
        assertThat(out).doesNotContainMatch("[\\u0900-\\u097F]")
        assertThat(TemplateMasker.isShareable(out)).isFalse()
    }

    @Test fun runsOfUnknownWordsCollapseSoNameLengthIsNotShown() {
        assertThat(mask("Paid to ALPHA BETA GAMMA DELTA via UPI")).isEqualTo("paid to <W> via upi")
    }

    @Test fun outputOnlyHasAllowedCharacters() {
        val out = mask("Hëllo 😀 \u0000 ₹500 spent; balance: ₹1,000 <script>alert(1)</script>")
        assertThat(out).matches(TemplateMasker.ALLOWED.pattern)
        assertThat(out).doesNotContain("script")
    }

    @Test fun placeholderLookalikesInTheTextAreNotTrusted() {
        // A sender cannot smuggle text past the masker by writing it as a placeholder.
        val out = mask("<ARIF> <W> <SYED> credited")
        assertThat(out).doesNotContain("ARIF")
        assertThat(out).doesNotContain("SYED")
    }

    @Test fun veryLongTextIsCutAndFast() {
        val long = "debited from account ".repeat(5_000) + "X".repeat(100_000)
        val started = System.nanoTime()
        val out = mask(long)
        assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(1_000)
        assertThat(out.length).isAtMost(TemplateMasker.MAX_OUTPUT)
    }

    @Test fun emptyAndBlankInputsAreSafe() {
        assertThat(mask("")).isEmpty()
        assertThat(mask("   \n\t ")).isEmpty()
        assertThat(TemplateMasker.isShareable("")).isFalse()
    }

    @Test fun shareableNeedsEnoughKeptWordsAndNoDigitsOrAt() {
        assertThat(TemplateMasker.isShareable("<AMT> debited from a/c <ACCT> on <DATE>")).isTrue()
        assertThat(TemplateMasker.isShareable("<W> <AMT>")).isFalse()
        assertThat(TemplateMasker.isShareable("debited from a/c 1234")).isFalse()
        assertThat(TemplateMasker.isShareable("debited from a/c x@y")).isFalse()
        assertThat(TemplateMasker.isShareable("debited from a/c ARIF")).isFalse()
    }

    @Test fun maskingIsStableUnderCaseAndSpacing() {
        assertThat(mask("RS 500 DEBITED FROM A/C XX1234")).isEqualTo(mask("Rs 77   debited from a/c xx9999"))
    }

    @Test fun threadSafe() {
        val texts = (1..200).map { "Rs.$it debited from A/c XX${1000 + it} to VPA person$it@okaxis" }
        val expected = mask(texts[0])
        val results = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val threads = (1..8).map { Thread { texts.forEach { results += mask(it) } } }
        threads.forEach(Thread::start); threads.forEach(Thread::join)
        assertThat(results.toSet()).containsExactly(expected)
    }

    /** The worked example in the privacy policy (backend/category-worker/src/core/privacy.js) must be what the app really sends. */
    @Test fun privacyPolicyExampleIsTrue() {
        val text = "Rs.1,250.00 debited from A/c XX4821 on 12-12-26 to VPA asha.rao@okaxis. Avl Bal Rs.5,000.50. Not you? Call 18001234567 - HDFC Bank"
        assertThat(mask(text)).isEqualTo("<AMT> debited from a/c <ACCT> on <DATE> to vpa <UPI>. avl bal <AMT>. not you? call <NUM> - hdfc bank")
    }

    /** The example on the onboarding screen (strings_community_pending.xml) too. */
    @Test fun onboardingExampleIsTrue() {
        val text = "Rs.1,250.00 debited from A/c XX4821 on 12-12-26 to VPA asha.rao@okaxis. Avl Bal Rs.5,000.50 - HDFC Bank"
        assertThat(mask(text)).isEqualTo("<AMT> debited from a/c <ACCT> on <DATE> to vpa <UPI>. avl bal <AMT> - hdfc bank")
    }
}
