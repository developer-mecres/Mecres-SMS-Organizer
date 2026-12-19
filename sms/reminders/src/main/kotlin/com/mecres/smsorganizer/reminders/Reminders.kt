package com.mecres.smsorganizer.reminders

import com.mecres.core.common.Money
import com.mecres.smsorganizer.parse.AmountParser
import com.mecres.smsorganizer.parse.Extraction
import com.mecres.smsorganizer.parse.ExtractionType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

enum class ReminderKind { BILL, TRAIN, FLIGHT, CUSTOM }
enum class ReminderStatus { OPEN, DONE, PAID }

data class Reminder(
    val id: Long,
    val kind: ReminderKind,
    val title: String,
    val dueDate: LocalDate,
    val amount: Money?,
    val status: ReminderStatus = ReminderStatus.OPEN,
    val sourceMessageRef: String? = null,
)

data class ReminderSectionsResult(val today: List<Reminder>, val upcoming: List<Reminder>, val overdue: List<Reminder>)

/** Today / Upcoming / Overdue in the user's time zone; open reminders only (handoff 10). */
object ReminderSections {
    fun group(all: List<Reminder>, nowMillis: Long, zone: ZoneId): ReminderSectionsResult {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val open = all.filter { it.status == ReminderStatus.OPEN }.sortedBy { it.dueDate }
        return ReminderSectionsResult(
            today = open.filter { it.dueDate == today },
            upcoming = open.filter { it.dueDate.isAfter(today) },
            overdue = open.filter { it.dueDate.isBefore(today) },
        )
    }
}

/** Day before and on the day, 09:00 local; daily run at 09:00. No exact alarms. */
object ReminderSchedule {
    const val USES_EXACT_ALARMS = false
    val NOTIFY_TIME: LocalTime = LocalTime.of(9, 0)

    fun notifyTimes(dueDate: LocalDate, nowMillis: Long, zone: ZoneId): List<Long> =
        listOf(dueDate.minusDays(1), dueDate).map { it.atTime(NOTIFY_TIME).atZone(zone).toInstant().toEpochMilli() }.filter { it > nowMillis }

    fun nextDailyRun(nowMillis: Long, zone: ZoneId): Long {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val todayAt = now.toLocalDate().atTime(NOTIFY_TIME).atZone(zone)
        return (if (todayAt.isAfter(now)) todayAt else todayAt.plusDays(1)).toInstant().toEpochMilli()
    }
}

object Reminders {
    /** One tap: Paid for bills, Done for the rest. */
    fun complete(r: Reminder): Reminder = r.copy(status = if (r.kind == ReminderKind.BILL) ReminderStatus.PAID else ReminderStatus.DONE)
}

object ReminderFactory {
    fun fromExtraction(e: Extraction, title: String, messageRef: String): Reminder? {
        val (kind, dateText) = when (e.type) {
            ExtractionType.BILL_DUE -> ReminderKind.BILL to e.dueDate
            ExtractionType.BOOKING_TRAIN -> ReminderKind.TRAIN to e.travelDate
            ExtractionType.BOOKING_FLIGHT -> ReminderKind.FLIGHT to e.travelDate
            else -> return null
        }
        val date = dateText?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val amt = e.amount; val cur = e.currency
        val amount = if (amt != null && cur != null) AmountParser.parseNumber(amt, cur) else null
        return Reminder(0, kind, title, date, amount, ReminderStatus.OPEN, messageRef)
    }
}
