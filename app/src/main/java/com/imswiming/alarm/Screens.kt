@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.imswiming.alarm

import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.TimeInput
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.Tab
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.Card
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale

private fun DayOfWeek.shortName() = getDisplayName(TextStyle.SHORT, Locale.getDefault())

private fun formatDate(date: LocalDate) =
    date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))

private fun describeWhen(alarm: Alarm) = when {
    alarm.days.isNotEmpty() && alarm.everyWeeks > 1 ->
        "Every ${alarm.everyWeeks} weeks: " + alarm.days.sorted().joinToString(" ") { it.shortName() } +
            (alarm.date?.let { ", from ${formatDate(it)}" } ?: "")
    alarm.days.isNotEmpty() -> describeDays(alarm.days)
    alarm.date != null -> formatDate(alarm.date)
    else -> "Next time"
}

private fun describeDays(days: Set<DayOfWeek>) = when {
    days.isEmpty() -> "No days chosen"
    days.size == 7 -> "Every day"
    else -> days.sorted().joinToString(" ") { it.shortName() }
}

@Composable
fun AlarmListScreen(
    alarms: List<Alarm>,
    warning: String?,
    onFix: () -> Unit,
    defaultSnooze: Int,
    onDefaultSnooze: (Int) -> Unit,
    calendars: () -> List<DeviceCalendar>,
    calendarId: Long,
    onCalendar: (Long) -> Unit,
    timerEndsAt: Long,
    onStartTimer: (Long) -> Unit,
    onCancelTimer: () -> Unit,
    tab: Int,
    onTab: (Int) -> Unit,
    onAdd: () -> Unit,
    onEdit: (Alarm) -> Unit,
    onToggle: (Alarm, Boolean) -> Unit,
    onTest: () -> Unit,
) {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(false) }
    if (settings) {
        SettingsDialog(defaultSnooze, calendars(), calendarId, onDismiss = { settings = false }) { minutes, calendar ->
            onDefaultSnooze(minutes)
            if (calendar != calendarId) onCalendar(calendar)
            settings = false
        }
    }
    val shown = alarms.filter { it.days.isNotEmpty() == (tab == 0) }.sortedForList(System.currentTimeMillis())
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Alarms") },
                    actions = {
                        TextButton(onClick = { settings = true }) { Text("Settings") }
                        TextButton(onClick = onTest) { Text("Test") }
                    },
                )
                SecondaryTabRow(selectedTabIndex = tab) {
                    listOf("Repeating", "One-off", "Timer").forEachIndexed { index, name ->
                        Tab(selected = tab == index, onClick = { onTab(index) }, text = { Text(name) })
                    }
                }
            }
        },
        floatingActionButton = { if (tab != 2) FloatingActionButton(onClick = onAdd) { Text("+", fontSize = 28.sp) } },
    ) { padding ->
        if (tab == 2) {
            TimerPanel(Modifier.padding(padding), timerEndsAt, onStartTimer, onCancelTimer)
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (warning != null) item {
                Text(
                    warning,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onFix).padding(vertical = 12.dp),
                )
            }
            if (shown.isEmpty()) item { Text("No alarms here yet. Tap + to add one.", Modifier.padding(vertical = 24.dp)) }
            items(shown, key = { it.id }) { alarm ->
                Card(onClick = { onEdit(alarm) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            val time = Calendar.getInstance().apply {
                                set(Calendar.HOUR_OF_DAY, alarm.hour)
                                set(Calendar.MINUTE, alarm.minute)
                            }.time
                            Text(DateFormat.getTimeFormat(context).format(time), fontSize = 36.sp)
                            // No line limit: long descriptions are shown in full.
                            if (alarm.label.isNotEmpty()) Text(alarm.label, style = MaterialTheme.typography.bodyLarge)
                            val state = when {
                                alarm.isDone -> "Done · "
                                alarm.snoozeUntil > System.currentTimeMillis() -> "Snoozed · "
                                else -> ""
                            }
                            val on = if (alarm.isDone && alarm.date == null) "Rang once" else describeWhen(alarm)
                            Text(state + on, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = alarm.enabled, onCheckedChange = { onToggle(alarm, it) })
                    }
                }
            }
            item { Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall) }
        }
    }
}

@Composable
private fun TimerPanel(modifier: Modifier, endsAt: Long, onStart: (Long) -> Unit, onCancel: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endsAt) {
        while (endsAt > 0) {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    var hours by remember { mutableStateOf("0") }
    var minutes by remember { mutableStateOf("5") }
    var seconds by remember { mutableStateOf("0") }
    Column(
        modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (endsAt > 0) {
            val left = ((endsAt - now + 999) / 1000).coerceAtLeast(0)
            Text("%d:%02d:%02d".format(left / 3600, left % 3600 / 60, left % 60), fontSize = 64.sp)
            OutlinedButton(onClick = onCancel, modifier = Modifier.padding(top = 24.dp)) { Text("Cancel timer") }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple("Hours", hours, { v: String -> hours = v }),
                    Triple("Min", minutes, { v: String -> minutes = v }),
                    Triple("Sec", seconds, { v: String -> seconds = v })).forEach { (name, value, set) ->
                    OutlinedTextField(
                        value = value,
                        onValueChange = { v -> set(v.filter(Char::isDigit).take(2)) },
                        label = { Text(name) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            val total = ((hours.toIntOrNull() ?: 0) * 3600L + (minutes.toIntOrNull() ?: 0) * 60L +
                (seconds.toIntOrNull() ?: 0)) * 1000
            Button(onClick = { onStart(total) }, enabled = total > 0, modifier = Modifier.padding(top = 24.dp)) {
                Text("Start")
            }
        }
    }
}

@Composable
fun EditScreen(
    initial: Alarm,
    defaultSnooze: Int,
    isNew: Boolean,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSave: (Alarm) -> Unit,
) {
    val context = LocalContext.current
    val time = rememberTimePickerState(initial.hour, initial.minute, DateFormat.is24HourFormat(context))
    var repeating by remember { mutableStateOf(initial.days.isNotEmpty()) }
    var days by remember { mutableStateOf(initial.days) }
    var date by remember { mutableStateOf(initial.date.takeIf { initial.days.isEmpty() }) }
    var everyWeeks by remember { mutableIntStateOf(initial.everyWeeks) }
    var startDate by remember { mutableStateOf(initial.date.takeIf { initial.days.isNotEmpty() } ?: LocalDate.now()) }
    var showInCalendar by remember { mutableStateOf(initial.showInCalendar) }
    var pickingStart by remember { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }
    var reminders by remember { mutableStateOf(initial.reminders) }
    var addingReminder by remember { mutableStateOf(false) }
    var label by remember { mutableStateOf(initial.label) }
    var sound by remember { mutableStateOf(initial.sound) }
    var vibrate by remember { mutableStateOf(initial.vibrate) }
    var snooze by remember { mutableIntStateOf(initial.snoozeMinutes) }

    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        @Suppress("DEPRECATION")
        val picked = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (picked != null) {
            sound = if (picked == Settings.System.DEFAULT_ALARM_ALERT_URI) "" else picked.toString()
        }
    }
    val soundName = remember(sound) {
        if (sound.isEmpty()) "Default"
        else runCatching { RingtoneManager.getRingtone(context, Uri.parse(sound)).getTitle(context) }.getOrDefault("Custom")
    }

    if (pickingDate) {
        DateDialog(date, onDismiss = { pickingDate = false }) {
            date = it
            pickingDate = false
        }
    }

    if (pickingStart) {
        DateDialog(startDate, onDismiss = { pickingStart = false }) {
            startDate = it
            pickingStart = false
        }
    }

    if (addingReminder) {
        ReminderDialog(onDismiss = { addingReminder = false }) {
            reminders = (reminders + it).distinct().sortedByDescending { r -> r.daysBefore }
            addingReminder = false
        }
    }

    BackHandler(onBack = onCancel)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "New alarm" else "Edit alarm") },
                navigationIcon = { TextButton(onClick = onCancel) { Text("Cancel") } },
                actions = {
                    Button(
                        enabled = !repeating || days.isNotEmpty(),
                        onClick = {
                            onSave(
                                initial.copy(
                                    hour = time.hour,
                                    minute = time.minute,
                                    days = if (repeating) days else emptySet(),
                                    // Only alarms that skip weeks need to know which week is first.
                                    date = if (!repeating) date else startDate.takeIf { everyWeeks > 1 },
                                    everyWeeks = if (repeating) everyWeeks else 1,
                                    showInCalendar = showInCalendar,
                                    label = label.trim(),
                                    sound = sound,
                                    vibrate = vibrate,
                                    snoozeMinutes = snooze,
                                    reminders = reminders,
                                ),
                            )
                        },
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text("Save") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TimePicker(time)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = repeating, onClick = { repeating = true }, label = { Text("Repeating") })
                FilterChip(selected = !repeating, onClick = { repeating = false }, label = { Text("One-off") })
            }
            if (repeating) {
                Text(describeDays(days))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DayOfWeek.entries.forEach { day ->
                        FilterChip(
                            selected = day in days,
                            onClick = { days = if (day in days) days - day else days + day },
                            label = { Text(day.shortName()) },
                        )
                    }
                }
                Text("Repeat every")
                Stepper(everyWeeks, 1..52, if (everyWeeks == 1) "week" else "weeks") { everyWeeks = it }
                if (everyWeeks > 1) {
                    OutlinedButton(onClick = { pickingStart = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Starting: ${formatDate(startDate)}")
                    }
                }
            } else {
                OutlinedButton(onClick = { pickingDate = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Date: ${date?.let(::formatDate) ?: "Next time"}")
                }
                if (date != null) TextButton(onClick = { date = null }) { Text("Clear date") }
            }
            OutlinedTextField(label, { label = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(
                onClick = {
                    pickSound.launch(
                        Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, Settings.System.DEFAULT_ALARM_ALERT_URI)
                            .putExtra(
                                RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                                if (sound.isEmpty()) Settings.System.DEFAULT_ALARM_ALERT_URI else Uri.parse(sound),
                            ),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Sound: $soundName") }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Vibrate", Modifier.weight(1f))
                Switch(vibrate, { vibrate = it })
            }
            Row(
                Modifier.fillMaxWidth().clickable { showInCalendar = !showInCalendar },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Show in Google Calendar", Modifier.weight(1f))
                Checkbox(showInCalendar, { showInCalendar = it })
            }
            Text("Reminders")
            reminders.forEach { reminder ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(describeReminder(context, reminder), Modifier.weight(1f))
                    TextButton(onClick = { reminders = reminders - reminder }) { Text("Remove") }
                }
            }
            OutlinedButton(onClick = { addingReminder = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Add reminder")
            }
            Text("Snooze")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = snooze == 0,
                    onClick = { snooze = 0 },
                    label = { Text("Default ($defaultSnooze min)") },
                )
                FilterChip(
                    selected = snooze != 0,
                    onClick = { if (snooze == 0) snooze = defaultSnooze },
                    label = { Text("Custom") },
                )
            }
            if (snooze != 0) Stepper(snooze, 1..60, "min") { snooze = it }
            if (!isNew) TextButton(onClick = onDelete) { Text("Delete alarm", color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun DateDialog(initial: LocalDate?, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    // The picker works in UTC midnights.
    fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val today = LocalDate.now()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = (initial?.takeIf { it >= today } ?: today).utcMillis(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.utcMillis()
            override fun isSelectableYear(year: Int) = year >= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                },
            ) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DatePicker(state) }
}

private fun describeReminder(context: Context, reminder: Reminder): String {
    val day = when (reminder.daysBefore) {
        0 -> "On the day"
        1 -> "The day before"
        else -> "${reminder.daysBefore} days before"
    }
    val time = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, reminder.hour)
        set(Calendar.MINUTE, reminder.minute)
    }.time
    return "$day at ${DateFormat.getTimeFormat(context).format(time)}"
}

@Composable
private fun Stepper(value: Int, range: IntRange, unit: String, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        OutlinedButton(onClick = { onChange(value - 1) }, enabled = value > range.first) { Text("−") }
        Text("$value $unit", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { onChange(value + 1) }, enabled = value < range.last) { Text("+") }
    }
}

@Composable
private fun SettingsDialog(
    snooze: Int,
    calendars: List<DeviceCalendar>,
    calendarId: Long,
    onDismiss: () -> Unit,
    onSave: (Int, Long) -> Unit,
) {
    var minutes by remember { mutableIntStateOf(snooze) }
    var chosen by remember { mutableStateOf(calendarId) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Default snooze")
                Stepper(minutes, 1..60, "min") { minutes = it }
                Text("Calendar", Modifier.padding(top = 16.dp))
                if (calendars.isEmpty()) Text("None available. Check calendar access.")
                // With nothing chosen yet, the first one is in use.
                val selected = calendars.find { it.id == chosen } ?: calendars.firstOrNull()
                calendars.forEach { calendar ->
                    Row(
                        Modifier.fillMaxWidth().clickable { chosen = calendar.id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = calendar == selected, onClick = { chosen = calendar.id })
                        Column {
                            Text(calendar.name)
                            Text(calendar.account, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(minutes, chosen) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ReminderDialog(onDismiss: () -> Unit, onAdd: (Reminder) -> Unit) {
    // 0 is on the day, 1 the day before, 2 means "more days".
    var choice by remember { mutableIntStateOf(1) }
    var more by remember { mutableIntStateOf(3) }
    val time = rememberTimePickerState(18, 0, DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New reminder") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("On the day", "Day before", "Days before").forEachIndexed { index, name ->
                        FilterChip(selected = choice == index, onClick = { choice = index }, label = { Text(name) })
                    }
                }
                if (choice == 2) Stepper(more, 2..365, "days before") { more = it }
                TimeInput(time)
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(Reminder(if (choice == 2) more else choice, time.hour, time.minute)) }) {
                Text("Add")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
