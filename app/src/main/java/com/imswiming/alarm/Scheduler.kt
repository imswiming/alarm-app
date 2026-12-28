package com.imswiming.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

const val EXTRA_ID = "alarm_id"
const val TEST_ID = -1
const val TIMER_ID = -2
const val EXTRA_TIME = "reminder_time"

object Scheduler {
    /** Sets or cancels the system alarm to match [alarm]. */
    fun apply(context: Context, alarm: Alarm) {
        val time = if (alarm.enabled) alarm.nextTrigger(System.currentTimeMillis()) else null
        if (time == null) return cancel(context, alarm.id)
        setAt(context, alarm.id, time)
        applyReminder(context, alarm, System.currentTimeMillis())
    }

    fun rescheduleAll(context: Context) {
        val store = AlarmStore(context)
        val now = System.currentTimeMillis()
        store.all().forEach {
            var alarm = it
            if (alarm.snoozeUntil in 1..now) {
                val repeats = alarm.days.isNotEmpty()
                alarm = alarm.copy(snoozeUntil = 0, enabled = repeats, doneAt = if (repeats) 0 else now)
            }
            // A dated alarm that passed while the phone was off is finished.
            if (alarm.enabled && alarm.nextTrigger(now) == null) alarm = alarm.copy(enabled = false, doneAt = now)
            if (alarm != it) store.save(alarm)
            apply(context, alarm)
        }
        val endsAt = store.timerEndsAt
        if (endsAt > now) setAt(context, TIMER_ID, endsAt) else if (endsAt > 0) store.timerEndsAt = 0
        cleanUp(context)
    }

    fun startTimer(context: Context, millis: Long) {
        val endsAt = System.currentTimeMillis() + millis
        AlarmStore(context).timerEndsAt = endsAt
        setAt(context, TIMER_ID, endsAt)
    }

    fun cancelTimer(context: Context) {
        AlarmStore(context).timerEndsAt = 0
        cancel(context, TIMER_ID)
    }

    fun cleanUp(context: Context) {
        AlarmStore(context).purgeDone(System.currentTimeMillis())
        CalendarSync.removeOrphans(context)
        scheduleCleanup(context)
    }

    /** Wakes the app (not the screen) when the oldest finished alarm is due for deletion. */
    fun scheduleCleanup(context: Context) {
        val oldest = AlarmStore(context).all().filter { it.isDone }.minOfOrNull { it.doneAt } ?: return
        val operation = PendingIntent.getBroadcast(
            context, 0, Intent(context, CleanupReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, oldest + KEEP_DONE_MS, operation)
    }

    fun setAt(context: Context, id: Int, time: Long) {
        val manager = context.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT >= 31 && !manager.canScheduleExactAlarms()) return
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        manager.setAlarmClock(AlarmManager.AlarmClockInfo(time, show), operation(context, id))
    }

    fun cancel(context: Context, id: Int) {
        val manager = context.getSystemService(AlarmManager::class.java)
        manager.cancel(operation(context, id))
        manager.cancel(reminderOperation(context, id, 0))
    }

    /** Only the next reminder is set; when it fires, the one after is lined up. */
    fun applyReminder(context: Context, alarm: Alarm, after: Long) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val due = if (alarm.enabled) alarm.nextReminder(after) else null
        if (due == null) {
            manager.cancel(reminderOperation(context, alarm.id, 0))
        } else if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) {
            manager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, due.time, reminderOperation(context, alarm.id, due.time),
            )
        }
    }

    private fun reminderOperation(context: Context, id: Int, time: Long) = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_TIME, time),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun operation(context: Context, id: Int) = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, AlarmReceiver::class.java).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
