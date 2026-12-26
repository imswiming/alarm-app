package com.imswiming.alarm

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    /** Days it repeats on. Empty means it rings once. */
    val days: Set<DayOfWeek> = emptySet(),
    /** Calendar date of a one-off alarm. Null means the next time the clock reaches it. */
    val date: LocalDate? = null,
    val label: String = "",
    /** Sound URI, or empty for the phone's default alarm sound. */
    val sound: String = "",
    val vibrate: Boolean = true,
    val snoozeMinutes: Int = 10,
    val enabled: Boolean = true,
    /** Epoch millis of a pending snooze, or 0. */
    val snoozeUntil: Long = 0,
)

/**
 * The next time (epoch millis) this alarm should ring after [now], ignoring whether
 * it is enabled. Null if it is a one-off whose date and time have passed.
 */
fun Alarm.nextTrigger(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
    if (snoozeUntil > now) return snoozeUntil
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val candidates = if (days.isEmpty() && date != null) {
        sequenceOf(date)
    } else {
        // Eight days covers "same weekday next week".
        (0L..7L).asSequence()
            .map { today.plusDays(it) }
            .filter { days.isEmpty() || it.dayOfWeek in days }
    }
    return candidates
        .map { ZonedDateTime.of(it.atTime(hour, minute), zone).toInstant().toEpochMilli() }
        .firstOrNull { it > now }
}
