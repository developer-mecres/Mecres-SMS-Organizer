package com.mecres.core.l10n

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Handoff S6.4: wrap -> _short string -> shrink up to 10% (min 12sp body / 11sp label) -> stack -> ellipsize + report. */
class SelfHealingTextTest {
    private fun spec(
        hasShort: Boolean = true, sideBySide: Boolean = false, base: Float = 16f,
        role: TextRole = TextRole.BODY, baseLines: Int = 1, maxLines: Int = 2,
    ) = HealingSpec(baseLines, maxLines, hasShort, sideBySide, base, role)

    @Test fun firstAttemptIsAsDesigned() {
        val plan = SelfHealing.plan(spec()) { true }
        assertThat(plan.attempt).isEqualTo(HealingAttempt.AsDesigned)
        assertThat(plan.report).isFalse()
    }

    @Test fun moreLinesComesFirst() {
        val plan = SelfHealing.plan(spec()) { it is HealingAttempt.MoreLines }
        assertThat(plan.attempt).isEqualTo(HealingAttempt.MoreLines(2))
    }

    @Test fun thenShortString() {
        val plan = SelfHealing.plan(spec()) { it is HealingAttempt.ShortString }
        assertThat(plan.attempt).isEqualTo(HealingAttempt.ShortString)
    }

    @Test fun shortStringSkippedWhenNoneExists() {
        val tried = mutableListOf<HealingAttempt>()
        SelfHealing.plan(spec(hasShort = false)) { tried += it; false }
        assertThat(tried.none { it is HealingAttempt.ShortString }).isTrue()
    }

    @Test fun shrinkNeverMoreThanTenPercent() {
        val plan = SelfHealing.plan(spec(base = 16f)) { it is HealingAttempt.Shrink }
        val shrink = plan.attempt as HealingAttempt.Shrink
        assertThat(shrink.sp).isAtLeast(14.4f)
    }

    @Test fun shrinkNeverBelowMinimum() {
        val tried = mutableListOf<HealingAttempt>()
        SelfHealing.plan(spec(base = 12.5f, role = TextRole.BODY)) { tried += it; false }
        tried.filterIsInstance<HealingAttempt.Shrink>().forEach { assertThat(it.sp).isAtLeast(12f) }
        val label = mutableListOf<HealingAttempt>()
        SelfHealing.plan(spec(base = 11.5f, role = TextRole.LABEL)) { label += it; false }
        label.filterIsInstance<HealingAttempt.Shrink>().forEach { assertThat(it.sp).isAtLeast(11f) }
    }

    @Test fun noShrinkWhenAlreadyAtMinimum() {
        val tried = mutableListOf<HealingAttempt>()
        SelfHealing.plan(spec(base = 12f, role = TextRole.BODY)) { tried += it; false }
        assertThat(tried.none { it is HealingAttempt.Shrink }).isTrue()
    }

    @Test fun stackOnlyForSideBySideItems() {
        val tried = mutableListOf<HealingAttempt>()
        SelfHealing.plan(spec(sideBySide = false)) { tried += it; false }
        assertThat(tried.none { it is HealingAttempt.Stack }).isTrue()
        val plan = SelfHealing.plan(spec(sideBySide = true)) { it is HealingAttempt.Stack }
        assertThat(plan.attempt).isEqualTo(HealingAttempt.Stack)
    }

    @Test fun lastResortEllipsizesAndReports() {
        val plan = SelfHealing.plan(spec(sideBySide = true)) { false }
        assertThat(plan.attempt).isEqualTo(HealingAttempt.EllipsizeWithLongPress)
        assertThat(plan.report).isTrue()
    }

    @Test fun orderIsFixed() {
        val tried = mutableListOf<HealingAttempt>()
        SelfHealing.plan(spec(sideBySide = true)) { tried += it; false }
        assertThat(tried.map { it::class.simpleName }).containsExactly(
            "AsDesigned", "MoreLines", "ShortString", "Shrink", "Stack",
        ).inOrder()
    }

    @Test fun moreLinesSkippedWhenAlreadyAtMax() {
        val tried = mutableListOf<HealingAttempt>()
        SelfHealing.plan(spec(baseLines = 2, maxLines = 2)) { tried += it; false }
        assertThat(tried.none { it is HealingAttempt.MoreLines }).isTrue()
    }

    @Test fun overflowReportCarriesNoText() {
        val report = OverflowReport(screen = "settings", stringKey = "settings_backup_title", locale = "de", fontScale = 2.0f, widthDp = 360)
        assertThat(report.toTags().keys).containsExactly("screen", "string_key", "locale", "font_scale", "width_dp")
    }

    @Test fun overflowReportIsRateLimitedPerKeyPerVersion() {
        val limiter = OverflowReportLimiter()
        assertThat(limiter.shouldReport("2026.12.19", "settings_backup_title")).isTrue()
        assertThat(limiter.shouldReport("2026.12.19", "settings_backup_title")).isFalse()
        assertThat(limiter.shouldReport("2026.12.19", "other_key")).isTrue()
        assertThat(limiter.shouldReport("2026.12.20", "settings_backup_title")).isTrue()
    }
}
