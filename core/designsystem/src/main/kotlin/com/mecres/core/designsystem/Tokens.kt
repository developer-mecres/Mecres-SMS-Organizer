package com.mecres.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colour tokens copied from the approved mockup (proto/index.html, classes .dark and .light). */
data class MecresColorTokens(
    val background: Color, val surface: Color, val surface2: Color, val ink: Color, val ink2: Color,
    val primary: Color, val onPrimary: Color, val chipSelected: Color, val chipSelectedInk: Color, val line: Color,
    val nav: Color, val navPill: Color, val danger: Color, val dangerBg: Color, val dangerInk: Color, val warn: Color,
    val ok: Color, val fab: Color, val fabInk: Color, val tint: Color, val bar: Color, val track: Color, val menu: Color,
    val bubbleIn: Color, val bubbleOut: Color, val bubbleOutInk: Color, val band1: Color, val band2: Color, val unreadDot: Color,
    /** Background of every other row in the Messages list. */
    val rowAlt: Color,
)

object MecresColors {
    /** Midnight Plum. */
    val Dark = MecresColorTokens(
        background = Color(0xFF0F0B16), surface = Color(0xFF1B1526), surface2 = Color(0xFF231A33), ink = Color(0xFFF3EEFB),
        ink2 = Color(0xFFB9AECB), primary = Color(0xFFB79CFF), onPrimary = Color(0xFF1E0F45), chipSelected = Color(0xFF6550B0),
        chipSelectedInk = Color(0xFFFFFFFF), line = Color(0xFF4A3F5C), nav = Color(0xFF17111F), navPill = Color(0xFF3B2A66),
        danger = Color(0xFFFF8A80), dangerBg = Color(0xFF2A1216), dangerInk = Color(0xFFFFB4AB), warn = Color(0xFFFFC870),
        ok = Color(0xFF7FD99A), fab = Color(0xFF7C5CE0), fabInk = Color(0xFFFFFFFF), tint = Color(0xFF2A2238), bar = Color(0xFF4D3E73),
        track = Color(0xFF2E2640), menu = Color(0xFF2A2238), bubbleIn = Color(0xFF2A2238), bubbleOut = Color(0xFF5B3FA8),
        bubbleOutInk = Color(0xFFFFFFFF), band1 = Color(0xFF231A33), band2 = Color(0xFF17111F), unreadDot = Color(0xFFF28B82),
        rowAlt = Color(0xFF231C36),
    )

    /** Lavender Day. */
    val Light = MecresColorTokens(
        background = Color(0xFFFBF8FF), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFEFE7FF), ink = Color(0xFF1C1726),
        ink2 = Color(0xFF5E5670), primary = Color(0xFF5B2DB8), onPrimary = Color(0xFFFFFFFF), chipSelected = Color(0xFFE6DAFF),
        chipSelectedInk = Color(0xFF2E1270), line = Color(0xFFCFC6DD), nav = Color(0xFFF3EDFC), navPill = Color(0xFFDCCBFF),
        danger = Color(0xFFB3261E), dangerBg = Color(0xFFFCE8E6), dangerInk = Color(0xFF8C1D18), warn = Color(0xFF8A5300),
        ok = Color(0xFF1E6B3A), fab = Color(0xFF5B2DB8), fabInk = Color(0xFFFFFFFF), tint = Color(0xFFEFE7FF), bar = Color(0xFFC9B3FF),
        track = Color(0xFFECE6F5), menu = Color(0xFFFFFFFF), bubbleIn = Color(0xFFEFE7FF), bubbleOut = Color(0xFF5B2DB8),
        bubbleOutInk = Color(0xFFFFFFFF), band1 = Color(0xFFEFE7FF), band2 = Color(0xFFFFFFFF), unreadDot = Color(0xFFC5221F),
        rowAlt = Color(0xFFF3EDFC),
    )
}

/** Comfortable (default) and Compact; no other density levels (handoff S3). */
data class MecresDensityTokens(
    val bodySize: TextUnit, val secondarySize: TextUnit, val captionSize: TextUnit, val titleSize: TextUnit,
    val chipHeight: Dp, val chipTextSize: TextUnit, val rowPadding: Dp, val avatar: Dp, val navHeight: Dp, val minTouchTarget: Dp,
)

object MecresDensity {
    val Comfortable = MecresDensityTokens(16.sp, 14.sp, 12.sp, 34.sp, 40.dp, 15.sp, 12.dp, 44.dp, 80.dp, 48.dp)
    /** Mockup --tap is 44px; kept at 48dp for Android accessibility checks (docs/decisions.md D-006). */
    val Compact = MecresDensityTokens(14.sp, 12.5.sp, 11.sp, 26.sp, 32.dp, 13.sp, 7.dp, 36.dp, 64.dp, 48.dp)
}
