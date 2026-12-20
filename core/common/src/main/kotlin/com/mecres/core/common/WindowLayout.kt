package com.mecres.core.common

enum class NavigationKind { BOTTOM_BAR, RAIL, DRAWER }

/** Custom breakpoints from the approved mockup (handoff S4); differ from Google's 600/840 on purpose. */
data class WindowLayout(val navigation: NavigationKind, val panes: Int) {
    companion object {
        fun forWidthDp(widthDp: Int): WindowLayout = when {
            widthDp >= 1200 -> WindowLayout(NavigationKind.DRAWER, 2)
            widthDp >= 700 -> WindowLayout(NavigationKind.RAIL, 2)
            widthDp >= 600 -> WindowLayout(NavigationKind.RAIL, 1)
            else -> WindowLayout(NavigationKind.BOTTOM_BAR, 1)
        }
    }
}
