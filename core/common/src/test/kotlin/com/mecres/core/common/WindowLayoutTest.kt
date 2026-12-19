package com.mecres.core.common

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Breakpoints from the approved clickable mockup (handoff S4). */
class WindowLayoutTest {
    @Test fun phoneWidthsUseBottomBarAndOnePane() {
        for (w in listOf(320, 360, 393, 412, 599)) {
            val l = WindowLayout.forWidthDp(w)
            assertThat(l.navigation).isEqualTo(NavigationKind.BOTTOM_BAR)
            assertThat(l.panes).isEqualTo(1)
        }
    }

    @Test fun from600UseRailOnePane() {
        assertThat(WindowLayout.forWidthDp(600)).isEqualTo(WindowLayout(NavigationKind.RAIL, 1))
        assertThat(WindowLayout.forWidthDp(699)).isEqualTo(WindowLayout(NavigationKind.RAIL, 1))
    }

    @Test fun from700UseRailTwoPanes() {
        assertThat(WindowLayout.forWidthDp(700)).isEqualTo(WindowLayout(NavigationKind.RAIL, 2))
        assertThat(WindowLayout.forWidthDp(840)).isEqualTo(WindowLayout(NavigationKind.RAIL, 2))
        assertThat(WindowLayout.forWidthDp(1199)).isEqualTo(WindowLayout(NavigationKind.RAIL, 2))
    }

    @Test fun from1200UsePermanentDrawer() {
        assertThat(WindowLayout.forWidthDp(1200)).isEqualTo(WindowLayout(NavigationKind.DRAWER, 2))
        assertThat(WindowLayout.forWidthDp(1600)).isEqualTo(WindowLayout(NavigationKind.DRAWER, 2))
    }

    @Test fun negativeWidthIsTreatedAsPhone() {
        assertThat(WindowLayout.forWidthDp(-1)).isEqualTo(WindowLayout(NavigationKind.BOTTOM_BAR, 1))
    }
}
