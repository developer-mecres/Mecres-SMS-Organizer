package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Handoff 8.2: the expensive models run once per template, not once per message. */
class TemplateFingerprintTest {
    private val a = "Rs.1,250.00 debited from A/c XX1234 on 12-12-26 at 10:15. Ref 998877665544. Not you? Call 18002586161"
    private val b = "Rs.75.00 debited from A/c XX9876 on 01-01-27 at 22:01. Ref 112233445566. Not you? Call 18002586161"

    @Test fun sameTemplateDifferentValuesSameHash() {
        assertThat(TemplateFingerprint.hash(a)).isEqualTo(TemplateFingerprint.hash(b))
    }

    @Test fun differentWordsDifferentHash() {
        val c = a.replace("debited from", "credited to")
        assertThat(TemplateFingerprint.hash(c)).isNotEqualTo(TemplateFingerprint.hash(a))
    }

    @Test fun normalizedFormUsesPlaceholders() {
        val t = TemplateFingerprint.normalize("Rs.500 sent to shop@okaxis on 12/12/2026 from XX4321, see https://x.co/a")
        assertThat(t).isEqualTo("<AMT> sent to <UPI> on <DATE> from <ACCT>, see <URL>")
    }

    @Test fun hashIsLowercaseSha256Hex() {
        assertThat(TemplateFingerprint.hash(a)).matches("[0-9a-f]{64}")
    }

    @Test fun whitespaceAndCaseDoNotChangeTheTemplate() {
        assertThat(TemplateFingerprint.hash("Your  OTP is 1234")).isEqualTo(TemplateFingerprint.hash("your otp is 5678"))
    }

    @Test fun placeholderValuesInOrder() {
        val values = TemplateFingerprint.placeholders("Rs.500 sent to shop@okaxis from XX4321. Bal Rs.900")
        assertThat(values.map { it.type to it.value }).containsExactly(
            PlaceholderType.AMT to "Rs.500",
            PlaceholderType.UPI to "shop@okaxis",
            PlaceholderType.ACCT to "4321",
            PlaceholderType.AMT to "Rs.900",
        ).inOrder()
    }
}
