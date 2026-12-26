package com.imswiming.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

private const val CHANNEL_REMINDERS = "reminders"

/** Shows the ordinary notification for a reminder ahead of an alarm. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarm = AlarmStore(context).get(intent.getIntExtra(EXTRA_ID, 0)) ?: return
        if (!alarm.enabled) return
        val time = intent.getLongExtra(EXTRA_TIME, 0)
        val due = alarm.nextReminder(time - 1)
        if (due != null && due.time == time) show(context, alarm, due.alarmDate)
        Scheduler.applyReminder(context, alarm, maxOf(time, System.currentTimeMillis()))
    }

    private fun show(context: Context, alarm: Alarm, date: LocalDate) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH),
        )
        val today = Instant.ofEpochMilli(System.currentTimeMillis()).atZone(ZoneId.systemDefault()).toLocalDate()
        val away = ChronoUnit.DAYS.between(today, date)
        val day = when (away) {
            0L -> "Today"
            1L -> "Tomorrow"
            else -> "In $away days"
        }
        val clock = date.atTime(alarm.hour, alarm.minute).atZone(ZoneId.systemDefault()).toInstant()
        val timeText = DateFormat.getTimeFormat(context).format(java.util.Date.from(clock))
        val dateText = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
        val text = listOf(alarm.label, dateText).filter { it.isNotEmpty() }.joinToString("\n")
        val open = PendingIntent.getActivity(
            context, 4, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            2000 + alarm.id,
            Notification.Builder(context, CHANNEL_REMINDERS)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle("$day at $timeText")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }
}
