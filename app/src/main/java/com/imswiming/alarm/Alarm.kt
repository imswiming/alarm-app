package com.imswiming.alarm

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    /** Days it repeats on. Empty means it rings once. */
    val days: Set<DayOfWeek> = emptySet(),
    /**
     * One-off: its calendar date, null meaning the next time the clock reaches it.
     * Repeating: the date it starts from, or null to start straight away.
     */
    val date: LocalDate? = null,
    val label: String = "",
    /** Sound URI, or empty for the phone's default alarm sound. */
    val sound: String = "",
    val vibrate: Boolean = true,
    /** 0 means use the default from settings. */
    val snoozeMinutes: Int = 0,
    val enabled: Boolean = true,
    /** Epoch millis of a pending snooze, or 0. */
    val snoozeUntil: Long = 0,
    val reminders: List<Reminder> = emptyList(),
    /** When a one-off alarm finished (epoch millis), or 0. It is deleted a day later. */
    val doneAt: Long = 0,
    /** Repeating alarms ring every this many weeks, counted from the week of [date]. */
    val everyWeeks: Int = 1,
    val showInCalendar: Boolean = true,
    /** The calendar event made for this alarm (0 for none), and what it was made from. */
    val eventId: Long = 0,
    val eventKey: String = "",
)

/** A notification [daysBefore] days ahead of the alarm (0 is the day itself). */
data class Reminder(val daysBefore: Int, val hour: Int, val minute: Int)

/** When the next reminder is due, and the date of the alarm it is about. */
data class DueReminder(val time: Long, val alarmDate: LocalDate)

private fun LocalDate.monday() = minusDays(dayOfWeek.ordinal.toLong())

/** The dates a repeating alarm falls on, looking [span] days past [from] or its start date. */
fun Alarm.repeatDates(from: LocalDate, span: Long = 7L * everyWeeks + 7): Sequence<LocalDate> {
    val first = maxOf(from, date ?: from)
    return (0L..span).asSequence()
        .map { first.plusDays(it) }
        .filter { it.dayOfWeek in days }
        .filter { date == null || ChronoUnit.WEEKS.between(date.monday(), it.monday()) % everyWeeks == 0L }
}

/**
 * The next time (epoch millis) this alarm should ring after [now], ignoring whether
 * it is enabled. Null if it is a one-off whose date and time have passed.
 */
fun Alarm.nextTrigger(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
    if (snoozeUntil > now) return snoozeUntil
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val candidates = when {
        days.isNotEmpty() -> repeatDates(today)
        date != null -> sequenceOf(date)
        else -> sequenceOf(today, today.plusDays(1))
    }
    return candidates
        .map { ZonedDateTime.of(it.atTime(hour, minute), zone).toInstant().toEpochMilli() }
        .firstOrNull { it > now }
}

/** The earliest reminder due after [now], or null if there are none left. Ignores whether it is enabled. */
fun Alarm.nextReminder(now: Long, zone: ZoneId = ZoneId.systemDefault()): DueReminder? {
    // A snoozed one-off has already had its day.
    if (reminders.isEmpty() || (days.isEmpty() && snoozeUntil > now)) return null
    fun LocalDate.millisAt(h: Int, m: Int) = ZonedDateTime.of(atTime(h, m), zone).toInstant().toEpochMilli()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return reminders.mapNotNull { reminder ->
        val dates = if (days.isNotEmpty()) {
            // Far enough ahead that the next reminder is always found.
            repeatDates(today, reminder.daysBefore + 7L * everyWeeks + 8)
        } else {
            val only = date ?: nextTrigger(now, zone)?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            listOfNotNull(only).asSequence()
        }
        dates.map { DueReminder(it.minusDays(reminder.daysBefore.toLong()).millisAt(reminder.hour, reminder.minute), it) }
            .firstOrNull { it.time > now }
    }.minByOrNull { it.time }
}

const val KEEP_DONE_MS = 24 * 60 * 60 * 1000L

val Alarm.isDone: Boolean get() = days.isEmpty() && !enabled && doneAt > 0

/** Upcoming alarms soonest first, then switched-off ones, then finished ones (latest first). */
fun List<Alarm>.sortedForList(now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Alarm> = sortedWith(
    compareBy<Alarm> { if (it.isDone) 2 else if (it.enabled) 0 else 1 }
        .thenBy { if (it.isDone) -it.doneAt else it.nextTrigger(now, zone) ?: Long.MAX_VALUE },
)
