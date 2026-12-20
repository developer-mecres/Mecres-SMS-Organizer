package com.mecres.smsorganizer.reminders

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Review 2026-12-19: a bill that arrives on its due day after 09:00 still gets one notice. */
class ReminderEdgeCasesTest {
    private val z = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, 19, h, m, 0, 0, z).toInstant().toEpochMilli()

    @Test fun dueTodayAfterNineNotifiesNow() {
        assertThat(ReminderSchedule.notifyTimesForNew(LocalDate.of(2026, 12, 19), at(14), z)).containsExactly(at(14))
        // Recomputing later (reboot, daily run) never repeats the "now" notice.
        assertThat(ReminderSchedule.notifyTimes(LocalDate.of(2026, 12, 19), at(15), z)).isEmpty()
    }

    @Test fun dueTodayBeforeNineNotifiesAtNine() {
        assertThat(ReminderSchedule.notifyTimesForNew(LocalDate.of(2026, 12, 19), at(7), z)).containsExactly(at(9))
    }

    @Test fun alreadyPastDueGetsNothingNew() {
        assertThat(ReminderSchedule.notifyTimesForNew(LocalDate.of(2026, 12, 18), at(14), z)).isEmpty()
    }

    @Test fun dueTomorrowArrivingAfterNineGetsOnlyTomorrowsNotice() {
        assertThat(ReminderSchedule.notifyTimesForNew(LocalDate.of(2026, 12, 20), at(14), z))
            .containsExactly(ZonedDateTime.of(2026, 12, 20, 9, 0, 0, 0, z).toInstant().toEpochMilli())
    }
}
