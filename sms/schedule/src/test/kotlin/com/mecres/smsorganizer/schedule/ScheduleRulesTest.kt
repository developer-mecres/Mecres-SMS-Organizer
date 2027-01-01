package com.mecres.smsorganizer.schedule

import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Test

class ScheduleRulesTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int, zone: ZoneId = kolkata) =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant().toEpochMilli()
    private val wed1040 = at(2026, 12, 30, 10, 40) // a Wednesday

    @Test fun `a time two minutes or more ahead is fine`() {
        assertThat(ScheduleRules.check(wed1040 + 2 * 60_000, wed1040)).isEqualTo(TimeCheck.OK)
    }

    @Test fun `a time under two minutes ahead, or in the past, is too soon`() {
        assertThat(ScheduleRules.check(wed1040 + 119_999, wed1040)).isEqualTo(TimeCheck.TOO_SOON)
        assertThat(ScheduleRules.check(wed1040 - 1, wed1040)).isEqualTo(TimeCheck.TOO_SOON)
    }

    @Test fun `a time over a year ahead is too far`() {
        assertThat(ScheduleRules.check(wed1040 + ScheduleRules.MAX_AHEAD_MILLIS, wed1040)).isEqualTo(TimeCheck.OK)
        assertThat(ScheduleRules.check(wed1040 + ScheduleRules.MAX_AHEAD_MILLIS + 1, wed1040)).isEqualTo(TimeCheck.TOO_FAR)
    }

    @Test fun `quick picks on a weekday morning are the five of the mockup`() {
        val picks = ScheduleRules.quickPicks(wed1040, kolkata)
        assertThat(picks.map { it.kind }).containsExactly(
            QuickPickKind.LATER_TODAY, QuickPickKind.TONIGHT, QuickPickKind.TOMORROW_MORNING, QuickPickKind.TOMORROW_EVENING, QuickPickKind.NEXT_MONDAY,
        ).inOrder()
        assertThat(picks.map { it.at }).containsExactly(
            at(2026, 12, 30, 18, 0), at(2026, 12, 30, 21, 0), at(2026, 12, 31, 9, 0), at(2026, 12, 31, 18, 0), at(2027, 1, 4, 9, 0),
        ).inOrder()
    }

    @Test fun `later today and tonight drop out when less than an hour away`() {
        val picks = ScheduleRules.quickPicks(at(2026, 12, 30, 17, 30), kolkata).map { it.kind }
        assertThat(picks).doesNotContain(QuickPickKind.LATER_TODAY)
        assertThat(picks).contains(QuickPickKind.TONIGHT)
        val late = ScheduleRules.quickPicks(at(2026, 12, 30, 20, 30), kolkata).map { it.kind }
        assertThat(late).containsNoneOf(QuickPickKind.LATER_TODAY, QuickPickKind.TONIGHT)
    }

    @Test fun `on a Sunday next Monday is tomorrow morning, so it is not offered twice`() {
        val sunday = at(2027, 1, 3, 10, 0)
        assertThat(Instant.ofEpochMilli(sunday).atZone(kolkata).dayOfWeek).isEqualTo(DayOfWeek.SUNDAY)
        val picks = ScheduleRules.quickPicks(sunday, kolkata)
        assertThat(picks.map { it.kind }).doesNotContain(QuickPickKind.NEXT_MONDAY)
        assertThat(picks.map { it.at }.toSet()).hasSize(picks.size)
    }

    @Test fun `on a Monday next Monday is a week away`() {
        val monday = at(2027, 1, 4, 8, 0)
        val next = ScheduleRules.quickPicks(monday, kolkata).first { it.kind == QuickPickKind.NEXT_MONDAY }
        assertThat(next.at).isEqualTo(at(2027, 1, 11, 9, 0))
    }

    @Test fun `every quick pick passes the time check`() {
        for (h in 0..23) for (min in listOf(0, 59)) {
            val now = at(2026, 12, 30, h, min)
            ScheduleRules.quickPicks(now, kolkata).forEach { assertThat(ScheduleRules.check(it.at, now)).isEqualTo(TimeCheck.OK) }
        }
    }

    @Test fun `a picked time in a daylight saving gap moves forward, never back`() {
        val ny = ZoneId.of("America/New_York")
        // 8 Mar 2026, 2:30 AM does not exist in New York.
        val t = ScheduleRules.atLocal(LocalDate.of(2026, 3, 8), LocalTime.of(2, 30), ny)
        assertThat(Instant.ofEpochMilli(t).atZone(ny).toLocalTime()).isEqualTo(LocalTime.of(3, 30))
    }

    @Test fun `quick picks across a daylight saving change keep 9 AM local`() {
        val ny = ZoneId.of("America/New_York")
        val sat = at(2026, 3, 7, 10, 0, ny)
        val tomorrow = ScheduleRules.quickPicks(sat, ny).first { it.kind == QuickPickKind.TOMORROW_MORNING }
        assertThat(Instant.ofEpochMilli(tomorrow.at).atZone(ny).toLocalTime()).isEqualTo(LocalTime.of(9, 0))
    }

    @Test fun `late rule - under an hour sends, over an hour asks`() {
        assertThat(ScheduleRules.late(lateByMillis = 59 * 60_000, LateRule.SEND_IF_UNDER_HOUR)).isEqualTo(LateAction.SEND)
        assertThat(ScheduleRules.late(lateByMillis = 60 * 60_000, LateRule.SEND_IF_UNDER_HOUR)).isEqualTo(LateAction.SEND)
        assertThat(ScheduleRules.late(lateByMillis = 60 * 60_000 + 1, LateRule.SEND_IF_UNDER_HOUR)).isEqualTo(LateAction.ASK)
    }

    @Test fun `late rule - always send never asks, always ask allows the normal few minutes of an inexact alarm`() {
        assertThat(ScheduleRules.late(30L * 24 * 3600_000, LateRule.ALWAYS_SEND)).isEqualTo(LateAction.SEND)
        assertThat(ScheduleRules.late(ScheduleRules.ON_TIME_GRACE_MILLIS, LateRule.ALWAYS_ASK)).isEqualTo(LateAction.SEND)
        assertThat(ScheduleRules.late(ScheduleRules.ON_TIME_GRACE_MILLIS + 1, LateRule.ALWAYS_ASK)).isEqualTo(LateAction.ASK)
    }

    @Test fun `a negative lateness, from a clock moved back, counts as on time`() {
        LateRule.entries.forEach { assertThat(ScheduleRules.late(-3_600_000, it)).isEqualTo(LateAction.SEND) }
    }
}
