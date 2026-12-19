package com.mecres.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.mecres.core.l10n.HealingAttempt
import com.mecres.core.l10n.HealingSpec
import com.mecres.core.l10n.SelfHealing
import com.mecres.core.l10n.TextRole

/** Reports go to Sentry through this hook (set by the app); only screen, key, locale, font scale, width. */
object OverflowReporter { @Volatile var report: (stringKey: String) -> Unit = {} }

/**
 * Self-healing text (handoff S6.4). Tries each step of [SelfHealing.attempts] until the text no longer overflows:
 * more lines, the `_short` string, up to 10% smaller, then ellipsis with the full text on long press + a report.
 * Stacking side-by-side items is done by the parent: pass [onStack], and the parent lays its items out one
 * under the other (then passes [stacked] = true so the text starts again at full width).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SelfHealingText(
    text: String,
    stringKey: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    shortText: String? = null,
    baseLines: Int = 1,
    maxLines: Int = 2,
    role: TextRole = TextRole.BODY,
    stacked: Boolean = false,
    onStack: (() -> Unit)? = null,
) {
    val spec = HealingSpec(baseLines, maxLines, shortText != null, sideBySide = onStack != null && !stacked, baseSp = style.fontSize.value.takeIf { it > 0 } ?: 16f, role = role)
    val attempts = remember(spec) { SelfHealing.attempts(spec) + HealingAttempt.EllipsizeWithLongPress }
    // Start again from "as designed" when the text, the width (rotation, fold, split screen) or the font size change:
    // a wider screen may not need the shorter text or the smaller size any more.
    val widthDp = LocalConfiguration.current.screenWidthDp
    val fontScale = LocalDensity.current.fontScale
    var step by remember(text, spec, widthDp, fontScale) { mutableStateOf(0) }
    var showFull by remember { mutableStateOf(false) }
    val attempt = attempts[step.coerceAtMost(attempts.lastIndex)]
    val shortActive = shortText != null && attempts.take(step + 1).any { it is HealingAttempt.ShortString }
    val shown = if (shortActive) shortText!! else text
    val lines = when (attempt) { is HealingAttempt.AsDesigned -> baseLines; else -> maxLines }
    val size = (attempt as? HealingAttempt.Shrink)?.sp?.sp ?: style.fontSize
    Text(
        text = if (showFull) text else shown,
        style = style.copy(fontSize = size),
        maxLines = if (showFull) Int.MAX_VALUE else lines,
        overflow = TextOverflow.Ellipsis,
        modifier = if (attempt == HealingAttempt.EllipsizeWithLongPress) modifier.combinedClickable(onClick = {}, onLongClick = { showFull = !showFull }) else modifier,
        onTextLayout = { r ->
            if ((r.hasVisualOverflow || r.didOverflowHeight) && step < attempts.lastIndex) {
                if (attempts[step + 1] == HealingAttempt.Stack && onStack != null) {
                    onStack() // the parent re-lays out; `stacked` changes the spec, which starts this text again
                } else {
                    step++
                    if (step == attempts.lastIndex) OverflowReporter.report(stringKey)
                }
            }
        },
    )
}
