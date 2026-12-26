package com.imswiming.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_ID, 0)
        if (id != TEST_ID) {
            val store = AlarmStore(context)
            val alarm = store.get(id) ?: return
            if (!alarm.enabled) return
            // Line up the next repeat now, in case this ring is never dismissed.
            val next = alarm.copy(snoozeUntil = 0, enabled = alarm.days.isNotEmpty())
            store.save(next)
            Scheduler.apply(context, next)
        }
        context.startForegroundService(Intent(context, AlarmService::class.java).putExtra(EXTRA_ID, id))
    }
}

class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Scheduler.rescheduleAll(context)
}
