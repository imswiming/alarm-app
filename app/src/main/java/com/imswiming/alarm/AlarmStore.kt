package com.imswiming.alarm

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Alarms are kept in device-protected storage so they can still ring after a
 * restart, before the phone has been unlocked.
 */
class AlarmStore(context: Context) {
    val prefs: SharedPreferences = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("alarms", Context.MODE_PRIVATE)

    fun all(): List<Alarm> {
        val array = JSONArray(prefs.getString("alarms", "[]"))
        return List(array.length()) { fromJson(array.getJSONObject(it)) }
            .sortedBy { it.hour * 60 + it.minute }
    }

    fun get(id: Int): Alarm? = all().find { it.id == id }

    var defaultSnooze: Int
        get() = prefs.getInt("defaultSnooze", 10)
        set(value) = prefs.edit().putInt("defaultSnooze", value).apply()

    /** The calendar chosen in settings, or -1 to pick one automatically. */
    var calendarId: Long
        get() = prefs.getLong("calendarId", -1)
        set(value) = prefs.edit().putLong("calendarId", value).apply()

    /** Calendar events of deleted alarms that still need removing. */
    var orphanEvents: Set<Long>
        get() = prefs.getStringSet("orphanEvents", emptySet()).orEmpty().map { it.toLong() }.toSet()
        set(value) = prefs.edit().putStringSet("orphanEvents", value.map { it.toString() }.toSet()).apply()

    /** When the running timer rings (epoch millis), or 0 if none is running. */
    var timerEndsAt: Long
        get() = prefs.getLong("timerEndsAt", 0)
        set(value) = prefs.edit().putLong("timerEndsAt", value).apply()

    fun snoozeFor(alarm: Alarm) = if (alarm.snoozeMinutes > 0) alarm.snoozeMinutes else defaultSnooze

    fun save(alarm: Alarm) = write(all().filter { it.id != alarm.id } + alarm)

    fun delete(id: Int) = write(all().filter { it.id != id })

    /** Deletes one-off alarms that finished more than a day ago. */
    fun purgeDone(now: Long) {
        val alarms = all()
        val kept = alarms.filterNot { it.isDone && now - it.doneAt >= KEEP_DONE_MS }
        if (kept.size == alarms.size) return
        // Their calendar events go too; remember them until that has been done.
        orphanEvents = orphanEvents + (alarms - kept.toSet()).map { it.eventId }.filter { it != 0L }
        write(kept)
    }

    fun newId(): Int = (all().maxOfOrNull { it.id } ?: 0) + 1

    private fun write(alarms: List<Alarm>) {
        val array = JSONArray()
        alarms.forEach { array.put(toJson(it)) }
        prefs.edit().putString("alarms", array.toString()).commit()
    }

    private fun toJson(a: Alarm) = JSONObject()
        .put("id", a.id)
        .put("hour", a.hour)
        .put("minute", a.minute)
        .put("days", a.days.sumOf { 1 shl it.ordinal })
        .put("date", a.date?.toString() ?: "")
        .put("label", a.label)
        .put("sound", a.sound)
        .put("vibrate", a.vibrate)
        .put("snoozeMinutes", a.snoozeMinutes)
        .put("enabled", a.enabled)
        .put("snoozeUntil", a.snoozeUntil)
        .put("doneAt", a.doneAt)
        .put("everyWeeks", a.everyWeeks)
        .put("showInCalendar", a.showInCalendar)
        .put("eventId", a.eventId)
        .put("eventKey", a.eventKey)
        .put(
            "reminders",
            JSONArray(a.reminders.map { JSONObject().put("days", it.daysBefore).put("hour", it.hour).put("minute", it.minute) }),
        )

    // Use opt* with defaults for any field added later, so updates keep old alarms.
    private fun fromJson(o: JSONObject) = Alarm(
        id = o.getInt("id"),
        hour = o.getInt("hour"),
        minute = o.getInt("minute"),
        days = DayOfWeek.entries.filter { o.optInt("days") and (1 shl it.ordinal) != 0 }.toSet(),
        date = o.optString("date").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
        label = o.optString("label"),
        sound = o.optString("sound"),
        vibrate = o.optBoolean("vibrate", true),
        snoozeMinutes = o.optInt("snoozeMinutes"),
        enabled = o.optBoolean("enabled", true),
        snoozeUntil = o.optLong("snoozeUntil"),
        doneAt = o.optLong("doneAt"),
        everyWeeks = o.optInt("everyWeeks", 1),
        showInCalendar = o.optBoolean("showInCalendar", true),
        eventId = o.optLong("eventId"),
        eventKey = o.optString("eventKey"),
        reminders = o.optJSONArray("reminders")?.let { array ->
            List(array.length()) {
                val r = array.getJSONObject(it)
                Reminder(r.getInt("days"), r.getInt("hour"), r.getInt("minute"))
            }
        } ?: emptyList(),
    )
}
