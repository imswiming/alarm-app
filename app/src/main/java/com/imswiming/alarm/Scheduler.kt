package com.imswiming.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

const val EXTRA_ID = "alarm_id"
const val TEST_ID = -1

object Scheduler {
    /** Sets or cancels the system alarm to match [alarm]. */
    fun apply(context: Context, alarm: Alarm) {
        val time = if (alarm.enabled) alarm.nextTrigger(System.currentTimeMillis()) else null
        if (time != null) setAt(context, alarm.id, time) else cancel(context, alarm.id)
    }

    fun rescheduleAll(context: Context) {
        val store = AlarmStore(context)
        val now = System.currentTimeMillis()
        store.all().forEach {
            var alarm = if (it.snoozeUntil in 1..now) it.copy(snoozeUntil = 0, enabled = it.days.isNotEmpty()) else it
            // A dated alarm that passed while the phone was off is finished.
            if (alarm.enabled && alarm.nextTrigger(now) == null) alarm = alarm.copy(enabled = false)
            if (alarm != it) store.save(alarm)
            apply(context, alarm)
        }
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
        context.getSystemService(AlarmManager::class.java).cancel(operation(context, id))
    }

    private fun operation(context: Context, id: Int) = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, AlarmReceiver::class.java).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
