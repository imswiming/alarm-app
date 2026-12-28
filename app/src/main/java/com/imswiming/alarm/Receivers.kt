package com.imswiming.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_ID, 0)
        if (id == TIMER_ID) AlarmStore(context).timerEndsAt = 0
        if (id != TEST_ID && id != TIMER_ID) {
            val store = AlarmStore(context)
            val alarm = store.get(id) ?: return
            if (!alarm.enabled) return
            // Line up the next repeat now, in case this ring is never dismissed.
            // A one-off counts as finished from now; snoozing it undoes that.
            val repeats = alarm.days.isNotEmpty()
            val next = alarm.copy(
                snoozeUntil = 0,
                enabled = repeats,
                doneAt = if (repeats) 0 else System.currentTimeMillis(),
            )
            store.save(next)
            Scheduler.apply(context, next)
            Scheduler.scheduleCleanup(context)
        }
        context.startForegroundService(Intent(context, AlarmService::class.java).putExtra(EXTRA_ID, id))
    }
}

class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Scheduler.rescheduleAll(context)
}

/** Removes finished alarms once they have been kept for a day. */
class CleanupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Scheduler.cleanUp(context)
}
