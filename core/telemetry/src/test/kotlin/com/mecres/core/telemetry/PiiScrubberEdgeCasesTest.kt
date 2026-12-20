package com.mecres.core.telemetry

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Review 2026-12-19: UPI IDs have no dot after the @, so the email rule missed them. */
class PiiScrubberEdgeCasesTest {
    @Test fun upiIdsAreRemoved() {
        val s = PiiScrubber.scrub("paid to ravi.k@okaxis and shop-12@ybl")
        assertThat(s).doesNotContain("ravi")
        assertThat(s).doesNotContain("shop-12")
        assertThat(s).doesNotContain("okaxis")
    }

    @Test fun ownPackageAndPlainWordsStay() {
        assertThat(PiiScrubber.scrub("crash in com.mecres.smsorganizer.Main at line")).contains("com.mecres.smsorganizer.Main")
    }

    @Test fun emptyInput() {
        assertThat(PiiScrubber.scrub("")).isEmpty()
    }
}
