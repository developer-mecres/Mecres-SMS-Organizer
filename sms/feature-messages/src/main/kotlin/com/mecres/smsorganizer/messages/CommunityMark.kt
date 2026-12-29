package com.mecres.smsorganizer.messages

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.Handshake
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mecres.core.designsystem.LocalMecresColors
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.CategoryOrigin

/** Teal of the "you shared this" mark (Arif, 29 Dec 2026): dark on light backgrounds, light on dark ones. */
private val TEAL_ON_LIGHT = Color(0xFF0F6E56)
private val TEAL_ON_DARK = Color(0xFF5DCAA5)

/** The colour of the mark for [origin] on the current theme. */
@Composable
fun communityMarkColor(origin: CategoryOrigin): Color = when (origin) {
    CategoryOrigin.SHARED -> if (MaterialTheme.colorScheme.background.luminance() < 0.5f) TEAL_ON_DARK else TEAL_ON_LIGHT
    else -> LocalMecresColors.current.ink2
}

/** What the mark says, read aloud and shown when it is tapped; null when there is no mark. */
@Composable
fun communityMarkText(origin: CategoryOrigin): String? = when (origin) {
    CategoryOrigin.COMMUNITY -> str("mark_from_community")
    CategoryOrigin.SHARED -> str("mark_you_shared")
    CategoryOrigin.NONE -> null
}

/**
 * The handshake beside a category (Arif, 29 Dec 2026). Grey: the community suggested it. Teal with a small up
 * arrow: the user chose it and shared it with the community (the arrow tells the two apart without colour).
 * Nothing for the rules or a choice that was not shared.
 *
 * [decorative] when the text next to it already says the same, so a screen reader does not say it twice.
 */
@Composable
fun CommunityMark(origin: CategoryOrigin, modifier: Modifier = Modifier, size: Dp = 14.dp, decorative: Boolean = false) {
    if (origin == CategoryOrigin.NONE) return
    val tint = communityMarkColor(origin)
    val spoken = communityMarkText(origin).orEmpty()
    // The tag goes first, so tests still find a decorative mark whose own semantics are cleared.
    val tagged = modifier.testTag("mark_${origin.name.lowercase()}")
    val described = if (decorative) tagged.clearAndSetSemantics {} else tagged.semantics { contentDescription = spoken }
    Row(described, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Handshake, contentDescription = null, tint = tint, modifier = Modifier.size(size))
        if (origin == CategoryOrigin.SHARED) Icon(Icons.Filled.ArrowUpward, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.7f))
    }
}
