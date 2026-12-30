package com.mecres.smsorganizer.schedule

import android.content.Context
import com.mecres.smsorganizer.ResourceStrings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Times as the app writes them: "Today, 6:00 PM", "Tomorrow, 9:00 AM", "Fri 1 Jan, 12:00 AM", in the phone's clock style. */
class ScheduleFormat(private val context: Context, private val zone: () -> ZoneId = ZoneId::systemDefault) {
    private val strings = ResourceStrings(context)
    private val locale: Locale get() = context.resources.configuration.locales[0] ?: Locale.getDefault()

    fun time(at: Long): String = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(at))

    /** The day and date part, without "Today"/"Tomorrow". */
    fun day(at: Long): String {
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEdMMM")
        return DateTimeFormatter.ofPattern(pattern, locale).format(Instant.ofEpochMilli(at).atZone(zone()))
    }

    fun whenText(at: Long, now: Long = System.currentTimeMillis()): String {
        val z = zone()
        val days = java.time.temporal.ChronoUnit.DAYS.between(Instant.ofEpochMilli(now).atZone(z).toLocalDate(), Instant.ofEpochMilli(at).atZone(z).toLocalDate())
        return when (days) {
            0L -> strings.get("sched_today_at", time(at))
            1L -> strings.get("sched_tomorrow_at", time(at))
            else -> "${day(at)}, ${time(at)}"
        }
    }

    /** For a quick pick's right-hand side: the time alone today, else the short day and time. */
    fun pickTime(at: Long, now: Long = System.currentTimeMillis()): String {
        val z = zone()
        val same = Instant.ofEpochMilli(now).atZone(z).toLocalDate() == Instant.ofEpochMilli(at).atZone(z).toLocalDate()
        return if (same) time(at) else "${DateTimeFormatter.ofPattern("EEE", locale).format(Instant.ofEpochMilli(at).atZone(z))} ${time(at)}"
    }
}
