package com.mecres.core.l10n

enum class TextRole(val minSp: Float) { BODY(12f), LABEL(11f) }

data class HealingSpec(
    val baseLines: Int,
    val maxLines: Int,
    val hasShortString: Boolean,
    val sideBySide: Boolean,
    val baseSp: Float,
    val role: TextRole,
)

sealed interface HealingAttempt {
    data object AsDesigned : HealingAttempt
    data class MoreLines(val lines: Int) : HealingAttempt
    data object ShortString : HealingAttempt
    data class Shrink(val sp: Float) : HealingAttempt
    data object Stack : HealingAttempt
    data object EllipsizeWithLongPress : HealingAttempt
}

data class HealingPlan(val attempt: HealingAttempt, val report: Boolean)

/**
 * Self-healing order (handoff S6.4, approved by Arif): more lines, then the `_short` string, then shrink by at
 * most 10% (never below 12 sp body / 11 sp label), then stack side-by-side items. Otherwise ellipsize, show the
 * full text on long press and report to Sentry. [fits] measures one attempt; the composable supplies it.
 */
object SelfHealing {
    const val MAX_SHRINK = 0.10f

    fun plan(spec: HealingSpec, fits: (HealingAttempt) -> Boolean): HealingPlan {
        for (attempt in attempts(spec)) if (fits(attempt)) return HealingPlan(attempt, report = false)
        return HealingPlan(HealingAttempt.EllipsizeWithLongPress, report = true)
    }

    fun attempts(spec: HealingSpec): List<HealingAttempt> = buildList {
        add(HealingAttempt.AsDesigned)
        if (spec.maxLines > spec.baseLines) add(HealingAttempt.MoreLines(spec.maxLines))
        if (spec.hasShortString) add(HealingAttempt.ShortString)
        val shrunk = maxOf(spec.baseSp * (1 - MAX_SHRINK), spec.role.minSp)
        if (shrunk < spec.baseSp) add(HealingAttempt.Shrink(shrunk))
        if (spec.sideBySide) add(HealingAttempt.Stack)
    }
}

/** What goes to Sentry when text overflows: never the text itself. */
data class OverflowReport(val screen: String, val stringKey: String, val locale: String, val fontScale: Float, val widthDp: Int) {
    fun toTags(): Map<String, String> = mapOf(
        "screen" to screen, "string_key" to stringKey, "locale" to locale,
        "font_scale" to fontScale.toString(), "width_dp" to widthDp.toString(),
    )
}

/** One report per key per app version per install. Persist [seen] across runs in the app. */
class OverflowReportLimiter(private val seen: MutableSet<String> = mutableSetOf()) {
    @Synchronized
    fun shouldReport(appVersion: String, stringKey: String): Boolean = seen.add("$appVersion|$stringKey")
}
