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
}
