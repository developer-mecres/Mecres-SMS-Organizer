package com.mecres.core.testing

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Handoff S6.1: every app language (120 since Dec 30 2026) + en-XA + ar-XB, 4 sizes, font 1.0 and 2.0, dark and light. PR runs a subset. */
class ScreenshotMatrixTest {
    @Test fun fullMatrix() {
        val m = ScreenshotMatrix.full()
        assertThat(m.map { it.locale }.toSet()).hasSize(122)
        assertThat(m.map { it.size }.toSet()).containsExactly(DeviceSize(360, 800), DeviceSize(412, 915), DeviceSize(840, 1280), DeviceSize(1280, 800))
        assertThat(m.map { it.fontScale }.toSet()).containsExactly(1.0f, 2.0f)
        assertThat(m.map { it.dark }.toSet()).containsExactly(true, false)
        assertThat(m).hasSize(122 * 4 * 2 * 2)
    }

    @Test fun pullRequestSubset() {
        assertThat(ScreenshotMatrix.pullRequest().map { it.locale }.toSet()).containsExactly("en", "ar", "hi", "de", "en-XA", "ar-XB")
    }

    @Test fun qualifiersForRobolectric() {
        val c = ScreenshotConfig("ar", DeviceSize(360, 800), 2.0f, dark = true)
        assertThat(c.qualifiers).isEqualTo("ar-w360dp-h800dp-night")
        assertThat(ScreenshotConfig("zh-Hans", DeviceSize(412, 915), 1f, false).qualifiers).isEqualTo("b+zh+Hans-w412dp-h915dp-notnight")
    }

    @Test fun fileNamesAreStable() {
        assertThat(ScreenshotConfig("en-XA", DeviceSize(1280, 800), 1f, false).fileName("welcome"))
            .isEqualTo("welcome__en-XA__1280x800__font1.0__light.png")
    }
}
