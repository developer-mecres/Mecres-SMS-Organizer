package com.mecres.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Every other message row is tinted: visibly different from the page, and its text still easy to read. */
class RowTintTest {
    private fun contrast(a: Color, b: Color): Float = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)

    @Test fun rowsDifferAndStayReadable() {
        for (t in listOf(MecresColors.Dark, MecresColors.Light)) {
            assertThat(t.rowAlt).isNotEqualTo(t.background)
            for (text in listOf(t.ink, t.ink2, t.dangerInk)) assertThat(contrast(text, t.rowAlt)).isAtLeast(4.5f)
        }
        assertThat(contrast(MecresColors.Dark.rowAlt, MecresColors.Dark.background)).isAtLeast(1.25f)
    }
}
