package com.wordalarm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wordalarm.alarm.AlarmScheduler
import com.wordalarm.data.DayTime
import com.wordalarm.data.Prefs
import com.wordalarm.data.Schedule
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/** Per-weekday alarm and evening reminder times, plus one-off alarm changes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleEditor(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by prefs.schedule.collectAsState(initial = null)
    var draft by remember { mutableStateOf<Schedule?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    // Which time is being edited: ("alarm"|"evening"|"override", weekday index or epoch day).
    var editing by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var pickingDate by remember { mutableStateOf(false) }
    LaunchedEffect(saved) { if (draft == null) draft = saved }

    val s = draft ?: run { Text("Loading…"); return }
    val days = DayOfWeek.entries.map { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }

    SectionTitle("Morning alarm")
    Group(spacing = 0.dp, padding = 8.dp) {
        s.alarm.forEachIndexed { i, t ->
            DayRow(days[i], t, onToggle = { draft = s.copy(alarm = s.alarm.replace(i, t.copy(enabled = it))) }) {
                editing = "alarm" to i.toLong()
            }
        }
    }

    SectionTitle("One-off changes")
    Group(spacing = 4.dp, padding = 12.dp) {
        s.overrides.toSortedMap().forEach { (date, t) ->
            Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(date.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM")), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (t.enabled) "%02d:%02d".format(t.hour, t.minute) else "No alarm",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { editing = "override" to date.toEpochDay() }) { Text("Edit") }
                TextButton(onClick = { draft = s.copy(overrides = s.overrides - date) }) { Text("Remove") }
            }
        }
        OutlinedButton(onClick = { pickingDate = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Change the alarm for one date")
        }
    }

    SectionTitle("Evening reminder")
    Text(
        "The session is due by 2 a.m.",
        Modifier.padding(start = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Group(spacing = 0.dp, padding = 8.dp) {
        s.evening.forEachIndexed { i, t ->
            DayRow(days[i], t, onToggle = { draft = s.copy(evening = s.evening.replace(i, t.copy(enabled = it))) }) {
                editing = "evening" to i.toLong()
            }
        }
    }

    Button(
        onClick = {
            scope.launch {
                prefs.setSchedule(s)
                AlarmScheduler.rearmAll(context)
                val next = AlarmScheduler.nextScheduled(context)
                message = next?.let {
                    "Saved. Next alarm: " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
                } ?: "Saved. No alarm is on."
            }
        },
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) { Text("Save schedule") }
    message?.let { Text(it, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium) }

    if (pickingDate) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickingDate = false
                    state.selectedDateMillis?.let {
                        val date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        if (!date.isBefore(LocalDate.now())) {
                            draft = s.copy(overrides = s.overrides + (date to s.alarmOn(date)))
                            editing = "override" to date.toEpochDay()
                        }
                    }
                }) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }

    editing?.let { (kind, key) ->
        val current = when (kind) {
            "alarm" -> s.alarm[key.toInt()]
            "evening" -> s.evening[key.toInt()]
            else -> s.overrides[LocalDate.ofEpochDay(key)] ?: DayTime(true, 7, 0)
        }
        val picker = rememberTimePickerState(current.hour, current.minute, is24Hour = true)
        fun set(t: DayTime) {
            draft = when (kind) {
                "alarm" -> s.copy(alarm = s.alarm.replace(key.toInt(), t))
                "evening" -> s.copy(evening = s.evening.replace(key.toInt(), t))
                else -> s.copy(overrides = s.overrides + (LocalDate.ofEpochDay(key) to t))
            }
            editing = null
        }
        AlertDialog(
            onDismissRequest = { editing = null },
            text = { TimePicker(state = picker) },
            confirmButton = { TextButton(onClick = { set(DayTime(true, picker.hour, picker.minute)) }) { Text("Set") } },
            dismissButton = {
                Row {
                    if (kind == "override") TextButton(onClick = { set(current.copy(enabled = false)) }) { Text("No alarm") }
                    TextButton(onClick = { editing = null }) { Text("Cancel") }
                }
            },
        )
    }
}

@Composable
private fun DayRow(label: String, t: DayTime, onToggle: (Boolean) -> Unit, onEdit: () -> Unit) {
    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(56.dp), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onEdit, enabled = t.enabled, modifier = Modifier.weight(1f).height(56.dp)) {
            Text(
                "%02d:%02d".format(t.hour, t.minute),
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        Switch(checked = t.enabled, onCheckedChange = onToggle)
    }
}

private fun <T> List<T>.replace(i: Int, v: T) = toMutableList().also { it[i] = v }
