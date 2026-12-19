package com.mecres.smsorganizer.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Review 2026-12-19. */
class SearchEdgeCasesTest {
    @Test fun blankQueryGivesNoFtsQuery() {
        assertThat(SearchQuery("").toFtsMatchOrNull()).isNull()
        assertThat(SearchQuery("   ").toFtsMatchOrNull()).isNull()
        assertThat(SearchQuery(" otp ").toFtsMatchOrNull()).isEqualTo("\"otp\"")
    }

    @Test fun emojiAndSurrogatePairsKeepRangesAligned() {
        val body = "😀 Café 😀 cafe"
        val r = SearchHighlighter.ranges(body, "cafe")
        assertThat(r.map { body.substring(it) }).containsExactly("Café", "cafe").inOrder()
    }

    @Test fun overlongQueryMatchesNothing() {
        assertThat(SearchHighlighter.ranges("abc", "abcd")).isEmpty()
    }
}
