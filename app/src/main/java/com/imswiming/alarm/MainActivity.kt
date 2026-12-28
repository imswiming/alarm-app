package com.imswiming.alarm

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.time.DayOfWeek

class MainActivity : ComponentActivity() {
    private var needsNotifications by mutableStateOf(false)
    private var needsFullScreen by mutableStateOf(false)
    private var needsCalendar by mutableStateOf(false)
    private var needsOverlay by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Scheduler.rescheduleAll(this)
        val wanted = CalendarSync.PERMISSIONS +
            if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
        requestPermissions(wanted, 0)

        val store = AlarmStore(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var alarms by remember { mutableStateOf(store.all()) }
                var editing by remember { mutableStateOf<Alarm?>(null) }
                var tab by remember { mutableIntStateOf(0) }
                var timerEnd by remember { mutableLongStateOf(store.timerEndsAt) }
                var defaultSnooze by remember { mutableIntStateOf(store.defaultSnooze) }
                DisposableEffect(Unit) {
                    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                        alarms = store.all()
                        timerEnd = store.timerEndsAt
                    }
                    store.prefs.registerOnSharedPreferenceChangeListener(listener)
                    alarms = store.all()
                    onDispose { store.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
                }

                fun save(alarm: Alarm) {
                    store.save(alarm)
                    Scheduler.apply(this, alarm)
                    CalendarSync.sync(this)
                }

                val current = editing
                if (current == null) {
                    AlarmListScreen(
                        alarms = alarms,
                        warning = when {
                            needsNotifications -> "Notifications are off, so alarms can't show. Tap to fix."
                            needsFullScreen -> "Full-screen alarms are off. Tap to fix."
                            needsOverlay ->
                                "To fill the screen while you're using the phone, allow Display over other apps. Tap to fix."
                            needsCalendar && alarms.any { it.showInCalendar } ->
                                "Calendar access is off, so alarms aren't added to your calendar. Tap to fix."
                            else -> null
                        },
                        onFix = ::openPermissionSettings,
                        defaultSnooze = defaultSnooze,
                        onDefaultSnooze = {
                            store.defaultSnooze = it
                            defaultSnooze = it
                        },
                        calendars = { CalendarSync.calendars(this) },
                        calendarId = store.calendarId,
                        onCalendar = {
                            store.calendarId = it
                            CalendarSync.sync(this)
                        },
                        timerEndsAt = timerEnd,
                        onStartTimer = { millis ->
                            Scheduler.startTimer(this, millis)
                            timerEnd = store.timerEndsAt
                        },
                        onCancelTimer = {
                            Scheduler.cancelTimer(this)
                            timerEnd = 0
                        },
                        tab = tab,
                        onTab = { tab = it },
                        onAdd = {
                            val days = if (tab == 0) DayOfWeek.entries.toSet() else emptySet()
                            editing = Alarm(store.newId(), 7, 0, days = days)
                        },
                        onEdit = { editing = it },
                        onToggle = { alarm, on ->
                            val changed = alarm.copy(enabled = on, snoozeUntil = 0, doneAt = 0)
                            if (on && changed.nextTrigger(System.currentTimeMillis()) == null) {
                                toast("That date has passed. Pick a new one.")
                                editing = changed
                            } else {
                                save(changed)
                                if (on) announce(changed)
                            }
                        },
                        onTest = {
                            Scheduler.setAt(this, TEST_ID, System.currentTimeMillis() + 10_000)
                            toast("Test alarm in 10 seconds. You can lock the phone now.")
                        },
                    )
                } else {
                    EditScreen(
                        initial = current,
                        defaultSnooze = defaultSnooze,
                        isNew = alarms.none { it.id == current.id },
                        onCancel = { editing = null },
                        onDelete = {
                            Scheduler.cancel(this, current.id)
                            store.get(current.id)?.let { CalendarSync.remove(this, it) }
                            store.delete(current.id)
                            editing = null
                        },
                        onSave = {
                            // The calendar may have been updated while the editor was open.
                            val stored = store.get(it.id)
                            val alarm = it.copy(
                                enabled = true,
                                snoozeUntil = 0,
                                doneAt = 0,
                                eventId = stored?.eventId ?: 0,
                                eventKey = stored?.eventKey ?: "",
                            )
                            if (alarm.nextTrigger(System.currentTimeMillis()) == null) {
                                toast("That time has already passed.")
                            } else if (alarm.reminders.any { r ->
                                    r.daysBefore == 0 && r.hour * 60 + r.minute >= alarm.hour * 60 + alarm.minute
                                }
                            ) {
                                toast("A reminder on the day must be earlier than the alarm.")
                            } else {
                                save(alarm)
                                announce(alarm)
                                // Show the list the alarm landed in.
                                tab = if (alarm.days.isEmpty()) 1 else 0
                                editing = null
                            }
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Scheduler.cleanUp(this)
        CalendarSync.sync(this)
        checkPermissions()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        checkPermissions()
        CalendarSync.sync(this)
    }

    private fun checkPermissions() {
        val manager = getSystemService(NotificationManager::class.java)
        needsNotifications = !manager.areNotificationsEnabled() ||
            (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
        needsFullScreen = Build.VERSION.SDK_INT >= 34 && !manager.canUseFullScreenIntent()
        needsCalendar = !CalendarSync.allowed(this)
        needsOverlay = !Settings.canDrawOverlays(this)
    }

    /** Opens the settings page for whichever problem the warning is showing. */
    private fun openPermissionSettings() {
        val app = Uri.parse("package:$packageName")
        val intent = when {
            needsNotifications ->
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            needsFullScreen && Build.VERSION.SDK_INT >= 34 ->
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app)
            needsOverlay -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)
        }
        startActivity(intent)
    }

    private fun announce(alarm: Alarm) {
        val now = System.currentTimeMillis()
        val next = alarm.nextTrigger(now) ?: return
        val minutes = (next - now + 59_999) / 60_000
        val days = minutes / 1440
        val hours = minutes % 1440 / 60
        val parts = listOfNotNull(
            "$days d".takeIf { days > 0 },
            "$hours h".takeIf { hours > 0 },
            "${minutes % 60} min".takeIf { minutes % 60 > 0 },
        )
        toast("Alarm in ${parts.joinToString(" ")}")
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
