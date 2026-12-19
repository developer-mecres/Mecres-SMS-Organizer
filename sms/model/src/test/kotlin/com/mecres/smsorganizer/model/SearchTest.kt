package com.mecres.smsorganizer.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SearchTest {
    @Test fun highlightsEveryHitIgnoringCase() {
        val hits = SearchHighlighter.ranges("Your HDFC card. hdfc thanks you", "hdfc")
        assertThat(hits).containsExactly(5 until 9, 16 until 20).inOrder()
    }

    @Test fun emptyOrBlankQueryHasNoHits() {
        assertThat(SearchHighlighter.ranges("abc", "")).isEmpty()
        assertThat(SearchHighlighter.ranges("abc", "  ")).isEmpty()
    }

    @Test fun matchesWithoutAccents() {
        assertThat(SearchHighlighter.ranges("Café ouvert", "cafe")).containsExactly(0 until 4)
    }

    @Test fun nonLatinScripts() {
        assertThat(SearchHighlighter.ranges("आपका ओटीपी 1234 है", "ओटीपी")).hasSize(1)
        assertThat(SearchHighlighter.ranges("你的验证码是1234", "验证码")).containsExactly(2 until 5)
    }

    @Test fun searchIgnoresTheSelectedFilter() {
        val q = SearchQuery(text = "rent", activeFilter = MessageFilter.PROMOTIONS)
        assertThat(q.effectiveFilter).isEqualTo(MessageFilter.ALL)
    }

    @Test fun searchCoversBodyAndSender() {
        val q = SearchQuery("mom")
        assertThat(q.matches(body = "see you", senderDisplay = "Mom")).isTrue()
        assertThat(q.matches(body = "call mom", senderDisplay = "Dad")).isTrue()
        assertThat(q.matches(body = "hello", senderDisplay = "Dad")).isFalse()
    }

    @Test fun ftsQueryEscapesQuotes() {
        assertThat(SearchQuery("he said \"hi\"").toFtsMatch()).isEqualTo("\"he said \"\"hi\"\"\"")
    }
}
