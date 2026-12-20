package com.mecres.core.l10n

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BidiTest {
    @Test fun wrapsInLeftToRightIsolate() {
        assertThat(Bidi.ltr("482910")).isEqualTo("\u2066482910\u2069")
    }

    @Test fun doesNotDoubleWrap() {
        assertThat(Bidi.ltr(Bidi.ltr("+91 98765 43210"))).isEqualTo("\u2066+91 98765 43210\u2069")
    }

    @Test fun emptyStaysEmpty() {
        assertThat(Bidi.ltr("")).isEqualTo("")
    }
}
