package com.mecres.smsorganizer.scam

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Review 2026-12-19: what is shown must be exactly what opens. */
class LinkEdgeCasesTest {
    @Test fun subdomainsStayPartOfTheLink() {
        assertThat(LinkExtractor.find("Verify at login.hdfc-bank.com/verify now").single().url).isEqualTo("login.hdfc-bank.com/verify")
    }

    @Test fun shownTextAndOpenedLinkAreTheSame() {
        val text = "Update KYC: secure.sbi-kyc.top/a?b=1."
        val segs = LinkPolicy.segments(text, isScam = false)
        assertThat(segs.joinToString("") { it.text }).isEqualTo(text)
        val link = segs.filterIsInstance<TextSegment.Link>().single().text
        assertThat(LinkPolicy.browserUrl(link)).isEqualTo("https://$link")
    }

    @Test fun linksWithAHiddenUserNameAreRefused() {
        assertThat(LinkPolicy.browserUrl("https://hdfcbank.com@evil.top/login")).isNull()
        assertThat(LinkPolicy.browserUrl("hdfcbank.com@evil.top/login")).isNull()
        assertThat(LinkPolicy.browserUrl("https://example.com/path?email=a@b.com")).isEqualTo("https://example.com/path?email=a@b.com")
    }

    @Test fun otherSchemesStayRefused() {
        for (u in listOf("javascript:alert(1)", "intent://x#Intent;end", "file:///sdcard/a", "content://x")) assertThat(LinkPolicy.browserUrl(u)).isNull()
    }

    @Test fun emptyText() {
        assertThat(LinkPolicy.segments("", isScam = true)).isEmpty()
    }
}
