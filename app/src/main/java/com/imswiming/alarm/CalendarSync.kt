package com.imswiming.alarm

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.util.Log
import java.time.ZoneId

data class DeviceCalendar(val id: Long, val name: String, val account: String, val google: Boolean, val primary: Boolean)

/**
 * Copies alarms into a calendar on the phone, which Android then syncs to Google Calendar.
 * One way only: changes made in the calendar don't change alarms.
 */
object CalendarSync {
    val PERMISSIONS = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    fun allowed(context: Context) =
        PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Calendars that events can be added to, the likeliest choice first. */
    fun calendars(context: Context): List<DeviceCalendar> {
        if (!allowed(context)) return emptyList()
        val columns = arrayOf(
            Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME,
            Calendars.ACCOUNT_TYPE, Calendars.OWNER_ACCOUNT,
        )
        val found = mutableListOf<DeviceCalendar>()
        context.contentResolver.query(
            Calendars.CONTENT_URI, columns,
            "${Calendars.CALENDAR_ACCESS_LEVEL} >= ${Calendars.CAL_ACCESS_CONTRIBUTOR}", null, null,
        )?.use {
            while (it.moveToNext()) {
                val google = it.getString(3) == "com.google"
                found += DeviceCalendar(
                    it.getLong(0), it.getString(1).orEmpty(), it.getString(2).orEmpty(),
                    google, google && it.getString(2) == it.getString(4),
                )
            }
        }
        return found.sortedWith(compareByDescending<DeviceCalendar> { it.primary }.thenByDescending { it.google })
    }

    /** Makes the calendar match the alarms. Safe to call as often as needed. */
    fun sync(context: Context) {
        if (!allowed(context)) return
        removeOrphans(context)
        runCatching {
            val store = AlarmStore(context)
            val calendars = calendars(context)
            val calendar = calendars.find { it.id == store.calendarId } ?: calendars.firstOrNull() ?: return
            store.all().forEach { alarm ->
                val updated = syncOne(context, alarm, calendar.id)
                if (updated != alarm) store.save(updated)
            }
        }.onFailure { Log.w("CalendarSync", "Couldn't update the calendar", it) }
    }

    fun remove(context: Context, alarm: Alarm) {
        if (alarm.eventId != 0L) delete(context, alarm.eventId)
    }

    /** Removes the events of alarms the app has deleted itself. Retried until it works. */
    fun removeOrphans(context: Context) {
        val store = AlarmStore(context)
        store.orphanEvents.forEach { if (delete(context, it)) store.orphanEvents = store.orphanEvents - it }
    }

    private fun delete(context: Context, eventId: Long): Boolean {
        if (!allowed(context)) return false
        return runCatching {
            context.contentResolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, eventId), null, null)
        }.onFailure { Log.w("CalendarSync", "Couldn't remove an event", it) }.isSuccess
    }

    private fun syncOne(context: Context, alarm: Alarm, calendarId: Long): Alarm {
        // A finished alarm keeps its event until the app deletes the alarm.
        if (!alarm.showInCalendar || (!alarm.enabled && !alarm.isDone)) {
            remove(context, alarm)
            return alarm.copy(eventId = 0, eventKey = "")
        }
        if (alarm.isDone || alarm.snoozeUntil > System.currentTimeMillis()) return alarm

        val zone = ZoneId.systemDefault()
        val start = alarm.nextTrigger(System.currentTimeMillis(), zone) ?: return alarm
        // A repeating event's start moves on every week, so it is not part of the key.
        val once = if (alarm.days.isEmpty()) start else 0L
        val key = listOf(
            calendarId, alarm.label, alarm.hour, alarm.minute, alarm.days.sorted(),
            alarm.everyWeeks, alarm.date, once, zone,
        ).joinToString("|")
        if (alarm.eventId != 0L && alarm.eventKey == key && exists(context, alarm.eventId)) return alarm

        remove(context, alarm)
        val values = ContentValues().apply {
            put(Events.CALENDAR_ID, calendarId)
            put(Events.TITLE, alarm.label.lineSequence().first().ifEmpty { "Alarm" })
            put(Events.DESCRIPTION, alarm.label)
            put(Events.DTSTART, start)
            put(Events.EVENT_TIMEZONE, zone.id)
            // The app sends its own reminders.
            put(Events.HAS_ALARM, 0)
            if (alarm.days.isEmpty()) {
                put(Events.DTEND, start + 15 * 60_000L)
            } else {
                put(Events.DURATION, "PT15M")
                put(Events.RRULE, repeatRule(alarm))
            }
        }
        val uri = context.contentResolver.insert(Events.CONTENT_URI, values) ?: return alarm.copy(eventId = 0)
        return alarm.copy(eventId = ContentUris.parseId(uri), eventKey = key)
    }

    private fun exists(context: Context, eventId: Long) = context.contentResolver.query(
        ContentUris.withAppendedId(Events.CONTENT_URI, eventId),
        arrayOf(Events._ID), "${Events.DELETED} = 0", null, null,
    )?.use { it.moveToFirst() } == true

    private fun repeatRule(alarm: Alarm): String {
        val days = alarm.days.sorted().joinToString(",") { it.name.take(2) }
        return "FREQ=WEEKLY;INTERVAL=${alarm.everyWeeks};WKST=MO;BYDAY=$days"
    }
}
