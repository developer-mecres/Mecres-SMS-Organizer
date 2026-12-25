package com.mecres.smsorganizer.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReactionsTest {
    @Test fun theMessageIsQuotedOnOneLine() {
        assertThat(reactionText("+1", "see\n  you")).isEqualTo("+1 \u201Csee you\u201D")
    }

    @Test fun itAlwaysFitsOneTextAndNeverCutsAnEmojiInHalf() {
        for (emoji in REACTIONS) {
            for (message in listOf("a".repeat(500), "\uD83D\uDE00".repeat(60), "x" + "\uD83D\uDE00".repeat(60))) {
                val text = reactionText(emoji, message)
                assertThat(text.length).isAtMost(70)
                assertThat(text).endsWith("\u2026\u201D")
                assertThat(String(text.toByteArray(), Charsets.UTF_8)).isEqualTo(text)
            }
        }
    }
}
