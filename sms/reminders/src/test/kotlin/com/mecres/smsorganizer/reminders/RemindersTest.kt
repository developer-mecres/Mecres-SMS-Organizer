package com.mecres.smsorganizer.reminders

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import com.mecres.smsorganizer.parse.Extraction
import com.mecres.smsorganizer.parse.ExtractionType
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class RemindersTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private fun ms(d: LocalDate, t: LocalTime = LocalTime.NOON, z: ZoneId = ist) = ZonedDateTime.of(d, t, z).toInstant().toEpochMilli()
    private val today = LocalDate.of(2026, 12, 19)
    private val now = ms(today, LocalTime.of(10, 0))

    private fun r(id: Long, due: LocalDate, status: ReminderStatus = ReminderStatus.OPEN, kind: ReminderKind = ReminderKind.BILL) =
        Reminder(id, kind, "t$id", dueDate = due, amount = null, status = status)

    @Test fun sectionsTodayUpcomingOverdue() {
        val s = ReminderSections.group(
            listOf(r(1, today), r(2, today.plusDays(3)), r(3, today.minusDays(1)), r(4, today.minusDays(5), ReminderStatus.PAID)),
            nowMillis = now, zone = ist,
        )
        assertThat(s.today.map { it.id }).containsExactly(1L)
        assertThat(s.upcoming.map { it.id }).containsExactly(2L)
        assertThat(s.overdue.map { it.id }).containsExactly(3L)
    }

    @Test fun sectionsAreSortedByDueDate() {
        val s = ReminderSections.group(listOf(r(1, today.plusDays(9)), r(2, today.plusDays(2)), r(3, today.minusDays(1)), r(4, today.minusDays(7))), now, ist)
        assertThat(s.upcoming.map { it.id }).containsExactly(2L, 1L).inOrder()
        assertThat(s.overdue.map { it.id }).containsExactly(4L, 3L).inOrder()
    }

    @Test fun todayDependsOnTheUsersTimeZone() {
        // 20:00 UTC on Dec 18 is already Dec 19 in India.
        val utcEvening = ZonedDateTime.of(LocalDate.of(2026, 12, 18), LocalTime.of(20, 0), ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertThat(ReminderSections.group(listOf(r(1, today)), utcEvening, ist).today).hasSize(1)
        assertThat(ReminderSections.group(listOf(r(1, today)), utcEvening, ZoneId.of("America/New_York")).upcoming).hasSize(1)
    }

    @Test fun notifyDayBeforeAndOnTheDayAtNine() {
        val times = ReminderSchedule.notifyTimes(today.plusDays(2), nowMillis = now, zone = ist)
        assertThat(times).containsExactly(ms(today.plusDays(1), LocalTime.of(9, 0)), ms(today.plusDays(2), LocalTime.of(9, 0))).inOrder()
    }

    @Test fun pastNotifyTimesAreSkipped() {
        // It is 10:00 on the due date: both 09:00 slots have passed.
        assertThat(ReminderSchedule.notifyTimes(today, now, ist)).isEmpty()
        assertThat(ReminderSchedule.notifyTimes(today.plusDays(1), now, ist)).containsExactly(ms(today.plusDays(1), LocalTime.of(9, 0)))
    }

    @Test fun dailyRunIsAtNineLocal() {
        assertThat(ReminderSchedule.nextDailyRun(now, ist)).isEqualTo(ms(today.plusDays(1), LocalTime.of(9, 0)))
        assertThat(ReminderSchedule.nextDailyRun(ms(today, LocalTime.of(8, 0)), ist)).isEqualTo(ms(today, LocalTime.of(9, 0)))
    }

    @Test fun oneTapMarksBillsPaidAndOthersDone() {
        assertThat(Reminders.complete(r(1, today, kind = ReminderKind.BILL)).status).isEqualTo(ReminderStatus.PAID)
        assertThat(Reminders.complete(r(1, today, kind = ReminderKind.TRAIN)).status).isEqualTo(ReminderStatus.DONE)
        assertThat(Reminders.complete(r(1, today, kind = ReminderKind.CUSTOM)).status).isEqualTo(ReminderStatus.DONE)
    }

    @Test fun billExtractionBecomesAReminder() {
        val e = Extraction(type = ExtractionType.BILL_DUE, amount = "599.00", currency = "INR", dueDate = "2027-01-05")
        val rem = ReminderFactory.fromExtraction(e, title = "Airtel", messageRef = "sms:42")!!
        assertThat(rem.kind).isEqualTo(ReminderKind.BILL)
        assertThat(rem.dueDate).isEqualTo(LocalDate.of(2027, 1, 5))
        assertThat(rem.amount).isEqualTo(Money(59_900, "INR"))
        assertThat(rem.sourceMessageRef).isEqualTo("sms:42")
    }

    @Test fun bookingsBecomeReminders() {
        val train = ReminderFactory.fromExtraction(Extraction(type = ExtractionType.BOOKING_TRAIN, pnr = "4521367890", travelDate = "2027-01-12"), "IRCTC", "sms:1")!!
        assertThat(train.kind).isEqualTo(ReminderKind.TRAIN)
        assertThat(train.dueDate).isEqualTo(LocalDate.of(2027, 1, 12))
        val flight = ReminderFactory.fromExtraction(Extraction(type = ExtractionType.BOOKING_FLIGHT, pnr = "AB3XYZ", travelDate = "2027-01-15"), "IndiGo", "sms:2")!!
        assertThat(flight.kind).isEqualTo(ReminderKind.FLIGHT)
    }

    @Test fun nothingWithoutADate() {
        assertThat(ReminderFactory.fromExtraction(Extraction(type = ExtractionType.BILL_DUE, amount = "1.00"), "x", "sms:3")).isNull()
        assertThat(ReminderFactory.fromExtraction(Extraction(type = ExtractionType.DEBIT, amount = "1.00", dueDate = "2027-01-01"), "x", "sms:3")).isNull()
    }

    @Test fun noExactAlarms() {
        assertThat(ReminderSchedule.USES_EXACT_ALARMS).isFalse()
    }
}
