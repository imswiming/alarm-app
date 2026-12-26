@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.imswiming.alarm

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
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.Tab
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.Card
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
import androidx.compose.runtime.mutableIntStateOf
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
    tab: Int,
    onTab: (Int) -> Unit,
    onAdd: () -> Unit,
    onEdit: (Alarm) -> Unit,
    onToggle: (Alarm, Boolean) -> Unit,
    onTest: () -> Unit,
) {
    val context = LocalContext.current
    val shown = if (tab == 0) {
        alarms.filter { it.days.isNotEmpty() }
    } else {
        // Soonest date first.
        alarms.filter { it.days.isEmpty() }.sortedBy { it.date ?: LocalDate.now() }
    }
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Alarms") },
                    actions = { TextButton(onClick = onTest) { Text("Test") } },
                )
                SecondaryTabRow(selectedTabIndex = tab) {
                    listOf("Repeating", "One-off").forEachIndexed { index, name ->
                        Tab(selected = tab == index, onClick = { onTab(index) }, text = { Text(name) })
                    }
                }
            }
        },
        floatingActionButton = { FloatingActionButton(onClick = onAdd) { Text("+", fontSize = 28.sp) } },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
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
                            val snoozed = if (alarm.snoozeUntil > System.currentTimeMillis()) " · Snoozed" else ""
                            Text(describeWhen(alarm) + snoozed, style = MaterialTheme.typography.bodySmall)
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
fun EditScreen(
    initial: Alarm,
    isNew: Boolean,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSave: (Alarm) -> Unit,
) {
    val context = LocalContext.current
    val time = rememberTimePickerState(initial.hour, initial.minute, DateFormat.is24HourFormat(context))
    var repeating by remember { mutableStateOf(initial.days.isNotEmpty()) }
    var days by remember { mutableStateOf(initial.days) }
    var date by remember { mutableStateOf(initial.date) }
    var pickingDate by remember { mutableStateOf(false) }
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
                                    date = if (repeating) null else date,
                                    label = label.trim(),
                                    sound = sound,
                                    vibrate = vibrate,
                                    snoozeMinutes = snooze,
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
            Text("Snooze")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 15, 30).forEach {
                    FilterChip(selected = snooze == it, onClick = { snooze = it }, label = { Text("$it min") })
                }
            }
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
