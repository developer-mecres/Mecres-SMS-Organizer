package com.mecres.core.telemetry

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PiiScrubberTest {
    @Test fun removesPhoneNumbers() {
        assertThat(PiiScrubber.scrub("send failed to +91 98765 43210")).doesNotContain("98765")
        assertThat(PiiScrubber.scrub("send failed to (415) 555-0134")).doesNotContain("555")
    }

    @Test fun removesEmailsAndUrls() {
        val s = PiiScrubber.scrub("user a.b@example.com opened https://bit.ly/abc?x=1")
        assertThat(s).doesNotContain("example.com")
        assertThat(s).doesNotContain("bit.ly")
    }

    @Test fun removesLongDigitRunsSuchAsOtpsAndAccounts() {
        val s = PiiScrubber.scrub("otp 482910 acct XX1234 ref 998877665544")
        assertThat(s).doesNotContain("482910")
        assertThat(s).doesNotContain("1234")
        assertThat(s).doesNotContain("998877665544")
    }

    @Test fun removesAmounts() {
        val s = PiiScrubber.scrub("debited Rs.1,250.00 and \$45.10 and £3")
        assertThat(s).doesNotContain("1,250")
        assertThat(s).doesNotContain("45.10")
        assertThat(s).doesNotContain("£3")
    }

    @Test fun removesOtherAppsPackageNames() {
        assertThat(PiiScrubber.scrub("crash in com.whatsapp.Foo")).doesNotContain("com.whatsapp")
    }

    @Test fun keepsOwnPackageAndPlainWords() {
        assertThat(PiiScrubber.scrub("NullPointerException in com.mecres.smsorganizer.parse.Foo")).contains("com.mecres.smsorganizer.parse.Foo")
        assertThat(PiiScrubber.scrub("IllegalStateException: index out of range")).isEqualTo("IllegalStateException: index out of range")
    }

    @Test fun breadcrumbDataKeysWithMessageContentAreDropped() {
        val data = mapOf("screen" to "thread", "body" to "hello", "sender" to "Mom", "address" to "+1", "count" to "3")
        assertThat(PiiScrubber.scrubData(data)).containsExactly("screen", "thread", "count", "3")
    }
}
