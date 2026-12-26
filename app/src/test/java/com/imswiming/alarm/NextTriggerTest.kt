package com.imswiming.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class NextTriggerTest {
    private val zone = ZoneId.of("Pacific/Auckland")

    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun next(alarm: Alarm, now: String) = alarm.nextTrigger(at(now), zone)

    // 2026-12-28 is a Monday.
    @Test fun laterToday() = assertEquals(at("2026-12-28T07:00"), next(Alarm(1, 7, 0), "2026-12-28T06:00"))

    @Test fun passedSoTomorrow() = assertEquals(at("2026-12-29T07:00"), next(Alarm(1, 7, 0), "2026-12-28T07:00"))

    @Test fun nextChosenDay() = assertEquals(
        at("2027-01-01T07:00"),
        next(Alarm(1, 7, 0, days = setOf(DayOfWeek.FRIDAY)), "2026-12-28T08:00"),
    )

    @Test fun sameDayNextWeek() = assertEquals(
        at("2027-01-04T07:00"),
        next(Alarm(1, 7, 0, days = setOf(DayOfWeek.MONDAY)), "2026-12-28T08:00"),
    )

    @Test fun snoozeWins() = assertEquals(
        at("2026-12-28T07:10"),
        next(Alarm(1, 7, 0, snoozeUntil = at("2026-12-28T07:10")), "2026-12-28T07:01"),
    )

    // Clocks jump from 2:00 to 3:00 on 2027-09-26 in New Zealand.
    @Test fun skippedHourStillRings() = assertEquals(
        at("2027-09-26T03:30"),
        next(Alarm(1, 2, 30), "2027-09-26T01:00"),
    )

    @Test fun datedAlarmWaitsForItsDate() = assertEquals(
        at("2027-03-15T07:00"),
        next(Alarm(1, 7, 0, date = LocalDate.parse("2027-03-15")), "2026-12-28T06:00"),
    )

    @Test fun pastDateNeverRings() =
        assertNull(next(Alarm(1, 7, 0, date = LocalDate.parse("2026-12-28")), "2026-12-28T07:00"))

    private fun reminder(alarm: Alarm, now: String) = alarm.nextReminder(at(now), zone)?.time

    @Test fun earliestReminderComesFirst() {
        val alarm = Alarm(
            1, 7, 0, date = LocalDate.parse("2027-03-15"),
            reminders = listOf(Reminder(0, 6, 0), Reminder(1, 18, 0), Reminder(5, 9, 30)),
        )
        assertEquals(at("2027-03-10T09:30"), reminder(alarm, "2026-12-28T06:00"))
        assertEquals(at("2027-03-14T18:00"), reminder(alarm, "2027-03-10T09:30"))
        assertEquals(at("2027-03-15T06:00"), reminder(alarm, "2027-03-14T18:00"))
        assertNull(reminder(alarm, "2027-03-15T06:00"))
    }

    @Test fun weeklyAlarmRemindsBeforeEveryOccurrence() {
        val alarm = Alarm(1, 7, 0, days = setOf(DayOfWeek.FRIDAY), reminders = listOf(Reminder(1, 18, 0)))
        assertEquals(at("2026-12-31T18:00"), reminder(alarm, "2026-12-28T06:00"))
        assertEquals(at("2027-01-07T18:00"), reminder(alarm, "2026-12-31T18:00"))
    }

    @Test fun reminderLongerThanAWeekOnAWeeklyAlarm() = assertEquals(
        at("2026-12-29T08:00"),
        reminder(
            Alarm(1, 7, 0, days = setOf(DayOfWeek.FRIDAY), reminders = listOf(Reminder(10, 8, 0))),
            "2026-12-28T09:00",
        ),
    )

    @Test fun listShowsSoonestThenOffThenDone() {
        val alarms = listOf(
            Alarm(1, 7, 0, enabled = false, doneAt = at("2026-12-27T07:00")),
            Alarm(2, 7, 0, date = LocalDate.parse("2027-03-15")),
            Alarm(3, 5, 0, enabled = false),
            Alarm(4, 9, 0, date = LocalDate.parse("2026-12-30")),
            Alarm(5, 7, 0, enabled = false, doneAt = at("2026-12-28T05:00")),
            Alarm(6, 8, 0),
        )
        assertEquals(listOf(6, 4, 2, 3, 5, 1), alarms.sortedForList(at("2026-12-28T06:00"), zone).map { it.id })
    }

    private val fortnightly = Alarm(
        1, 7, 0, days = setOf(DayOfWeek.FRIDAY), everyWeeks = 2, date = LocalDate.parse("2026-12-28"),
    )

    @Test fun everyTwoWeeksSkipsTheWeekBetween() {
        assertEquals(at("2027-01-01T07:00"), next(fortnightly, "2026-12-28T06:00"))
        assertEquals(at("2027-01-15T07:00"), next(fortnightly, "2027-01-01T07:00"))
    }

    @Test fun waitsForItsStartDate() = assertEquals(
        at("2027-03-05T07:00"),
        next(fortnightly.copy(everyWeeks = 3, date = LocalDate.parse("2027-03-01")), "2026-12-28T06:00"),
    )

    @Test fun reminderFollowsTheSkippedWeeks() = assertEquals(
        at("2027-01-14T18:00"),
        reminder(fortnightly.copy(reminders = listOf(Reminder(1, 18, 0))), "2027-01-01T07:00"),
    )
}
