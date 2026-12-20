package com.mecres.smsorganizer.scam

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LinkPolicyTest {
    @Test fun findsLinks() {
        val links = LinkExtractor.find("Go to https://a.example/x?y=1 or www.b.example or bit.ly/abc now.")
        assertThat(links.map { it.url }).containsExactly("https://a.example/x?y=1", "www.b.example", "bit.ly/abc").inOrder()
    }

    @Test fun scamMessagesRenderLinksAsPlainText() {
        val segs = LinkPolicy.segments("Pay at https://bad.example/p today", isScam = true)
        assertThat(segs.filterIsInstance<TextSegment.Link>()).isEmpty()
        assertThat(segs.joinToString("") { it.text }).isEqualTo("Pay at https://bad.example/p today")
        assertThat(segs.filterIsInstance<TextSegment.BlockedLink>().single().text).isEqualTo("https://bad.example/p")
    }

    @Test fun normalMessagesKeepLinks() {
        val segs = LinkPolicy.segments("See https://good.example", isScam = false)
        assertThat(segs.filterIsInstance<TextSegment.Link>().single().text).isEqualTo("https://good.example")
    }

    @Test fun openAnywayNeedsConfirmationAndUsesTheBrowser() {
        assertThat(LinkPolicy.openAction(isScam = true, confirmed = false)).isEqualTo(LinkAction.ASK_CONFIRMATION)
        assertThat(LinkPolicy.openAction(isScam = true, confirmed = true)).isEqualTo(LinkAction.OPEN_IN_BROWSER)
        assertThat(LinkPolicy.openAction(isScam = false, confirmed = false)).isEqualTo(LinkAction.OPEN_IN_BROWSER)
        assertThat(LinkAction.entries.map { it.name }).doesNotContain("OPEN_IN_WEBVIEW")
    }

    @Test fun schemeIsAddedForBareDomains() {
        assertThat(LinkPolicy.browserUrl("www.b.example")).isEqualTo("https://www.b.example")
        assertThat(LinkPolicy.browserUrl("http://x.example")).isEqualTo("http://x.example")
        assertThat(LinkPolicy.browserUrl("javascript:alert(1)")).isNull()
    }
}
