package com.mecres.smsorganizer.schedule

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/** Whether a chosen send time can be used. */
enum class TimeCheck { OK, TOO_SOON, TOO_FAR }

/** What to do with a text whose time passed while the phone could not send it (it was off, or the alarm was late). */
enum class LateAction { SEND, ASK }

/**
 * The user's choice in Settings, "If a scheduled text is late". The default sends a text under an hour late and asks
 * about a later one (owner decision, 30 Dec 2026): a New Year wish three hours late may be worse than none.
 */
enum class LateRule { SEND_IF_UNDER_HOUR, ALWAYS_SEND, ALWAYS_ASK }

enum class QuickPickKind { LATER_TODAY, TONIGHT, TOMORROW_MORNING, TOMORROW_EVENING, NEXT_MONDAY }

/** One ready-made time on the schedule sheet. [at] is in epoch milliseconds. */
data class QuickPick(val kind: QuickPickKind, val at: Long)

/** The fixed rules of scheduled sending, shared by the app and its tests. Pure and thread safe. */
object ScheduleRules {
    /** A text must be at least this far ahead, so it can still be edited or cancelled before it goes. */
    const val MIN_LEAD_MILLIS = 2 * 60_000L
    const val MAX_AHEAD_MILLIS = 365L * 24 * 3_600_000
    /** With no signal at the time, the app keeps waiting for service this long, then marks the text Not sent. */
    const val SERVICE_WAIT_MILLIS = 2 * 3_600_000L
    /** How often to look again for service while waiting. */
    const val SERVICE_RECHECK_MILLIS = 5 * 60_000L
    const val LATE_LIMIT_MILLIS = 3_600_000L
    /** An inexact alarm (no exact timing allowed) can fire some minutes late; that still counts as on time. */
    const val ON_TIME_GRACE_MILLIS = 15 * 60_000L
    /** A claimed text that did not reach the Sent box in this time was cut off by the app stopping. */
    const val STALE_SEND_MILLIS = 2 * 60_000L
    /** About 30 SMS parts: enough for any real message, and a bound on what one alarm has to send. */
    const val MAX_BODY_CHARS = 5_000
    /** Scheduled texts kept at once (one per person). Bounds the file and the work at each alarm. */
    const val MAX_ITEMS = 500

    private val MORNING: LocalTime = LocalTime.of(9, 0)
    private val EVENING: LocalTime = LocalTime.of(18, 0)
    private val NIGHT: LocalTime = LocalTime.of(21, 0)
    /** Later today and Tonight are offered only when at least this far away. */
    private const val SAME_DAY_LEAD_MILLIS = 3_600_000L

    fun check(at: Long, now: Long): TimeCheck = when {
        at - now < MIN_LEAD_MILLIS -> TimeCheck.TOO_SOON
        at - now > MAX_AHEAD_MILLIS -> TimeCheck.TOO_FAR
        else -> TimeCheck.OK
    }

    /** A wall-clock time in [zone]. A time skipped by a daylight saving change moves forward to the first that exists. */
    fun atLocal(date: LocalDate, time: LocalTime, zone: ZoneId): Long = ZonedDateTime.of(date, time, zone).toInstant().toEpochMilli()

    /** The quick picks for [now] in [zone], in the order shown, without two at the same moment. */
    fun quickPicks(now: Long, zone: ZoneId): List<QuickPick> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val tomorrow = today.plusDays(1)
        val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        val all = listOf(
            QuickPick(QuickPickKind.LATER_TODAY, atLocal(today, EVENING, zone)),
            QuickPick(QuickPickKind.TONIGHT, atLocal(today, NIGHT, zone)),
            QuickPick(QuickPickKind.TOMORROW_MORNING, atLocal(tomorrow, MORNING, zone)),
            QuickPick(QuickPickKind.TOMORROW_EVENING, atLocal(tomorrow, EVENING, zone)),
            QuickPick(QuickPickKind.NEXT_MONDAY, atLocal(monday, MORNING, zone)),
        )
        return all.filter { it.at - now >= if (it.kind == QuickPickKind.LATER_TODAY || it.kind == QuickPickKind.TONIGHT) SAME_DAY_LEAD_MILLIS else MIN_LEAD_MILLIS }
            .distinctBy { it.at }
    }

    /** Whether a text [lateByMillis] past its time goes now or asks first, under [rule]. */
    fun late(lateByMillis: Long, rule: LateRule): LateAction = when (rule) {
        LateRule.ALWAYS_SEND -> LateAction.SEND
        LateRule.SEND_IF_UNDER_HOUR -> if (lateByMillis > LATE_LIMIT_MILLIS) LateAction.ASK else LateAction.SEND
        LateRule.ALWAYS_ASK -> if (lateByMillis > ON_TIME_GRACE_MILLIS) LateAction.ASK else LateAction.SEND
    }
}
