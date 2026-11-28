package com.wordalarm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import java.time.format.DateTimeFormatter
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
    // What the time dialog edits: kind + key (weekday bitmask for groups, epoch day for overrides).
    var editing by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var pickingDate by remember { mutableStateOf(false) }
    // Times added with "Add another time" that no day uses yet.
    val extraAlarm = remember { mutableStateListOf<DayTime>() }
    val extraEvening = remember { mutableStateListOf<DayTime>() }
    LaunchedEffect(saved) { if (draft == null) draft = saved }

    val s = draft ?: run { Text("Loading…"); return }

    SectionTitle("Morning alarm")
    TimeCards(
        times = s.alarm,
        extra = extraAlarm,
        onChange = { draft = s.copy(alarm = it) },
        onEdit = { mask -> editing = "alarm" to mask.toLong() },
        onAdd = { editing = "alarm-new" to 0L },
    )

    SectionTitle("One-off changes")
    Group(spacing = 4.dp, padding = 12.dp) {
        s.overrides.toSortedMap().forEach { (date, t) ->
            Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(date.format(DateTimeFormatter.ofPattern("EEE d MMM")), style = MaterialTheme.typography.titleMedium)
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
    TimeCards(
        times = s.evening,
        extra = extraEvening,
        onChange = { draft = s.copy(evening = it) },
        onEdit = { mask -> editing = "evening" to mask.toLong() },
        onAdd = { editing = "evening-new" to 0L },
    )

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
        val mask = key.toInt()
        fun firstIn(list: List<DayTime>) = list[Integer.numberOfTrailingZeros(mask)]
        val current = when (kind) {
            "alarm" -> firstIn(s.alarm)
            "evening" -> firstIn(s.evening)
            "alarm-new", "evening-new" -> DayTime(true, 7, 0)
            else -> s.overrides[LocalDate.ofEpochDay(key)] ?: DayTime(true, 7, 0)
        }
        val picker = rememberTimePickerState(current.hour, current.minute, is24Hour = true)
        fun retime(list: List<DayTime>, t: DayTime) =
            list.mapIndexed { i, d -> if (mask and (1 shl i) != 0) d.copy(hour = t.hour, minute = t.minute) else d }
        fun set(t: DayTime) {
            when (kind) {
                "alarm" -> draft = s.copy(alarm = retime(s.alarm, t))
                "evening" -> draft = s.copy(evening = retime(s.evening, t))
                "alarm-new" -> extraAlarm += t
                "evening-new" -> extraEvening += t
                else -> draft = s.copy(overrides = s.overrides + (LocalDate.ofEpochDay(key) to t))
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

/**
 * Google Clock-style cards: one per distinct time, each with seven day chips. Tap a chip in the
 * card to switch that day on or off; tap a faded chip (a day set to another time) to move it here.
 */
@Composable
private fun TimeCards(
    times: List<DayTime>,
    extra: MutableList<DayTime>,
    onChange: (List<DayTime>) -> Unit,
    onEdit: (mask: Int) -> Unit,
    onAdd: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val groups = timeGroups(times)
    val pending = extra.filter { e -> groups.none { it.first == e.hour to e.minute } }
    val cards = groups + pending.map { (it.hour to it.minute) to emptyList<Int>() }
    cards.forEach { (hm, days) ->
        val on = days.any { times[it].enabled }
        Group(padding = 16.dp, spacing = 8.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.small)
                        .clickable(enabled = days.isNotEmpty()) { onEdit(days.fold(0) { m, i -> m or (1 shl i) }) }
                        .padding(4.dp),
                ) {
                    Text(
                        "%02d:%02d".format(hm.first, hm.second),
                        style = MaterialTheme.typography.displaySmall,
                        color = if (on) c.onSurface else c.onSurfaceVariant,
                    )
                    Text(
                        daySummary(days.filter { times[it].enabled }),
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = on,
                    enabled = days.isNotEmpty(),
                    onCheckedChange = { v -> onChange(times.mapIndexed { i, d -> if (i in days) d.copy(enabled = v) else d }) },
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                DayOfWeek.entries.forEachIndexed { i, dow ->
                    val mine = i in days
                    val active = mine && times[i].enabled
                    Surface(
                        onClick = {
                            val next = if (mine) times[i].copy(enabled = !times[i].enabled) else DayTime(true, hm.first, hm.second)
                            onChange(times.mapIndexed { j, d -> if (j == i) next else d })
                        },
                        modifier = Modifier.size(44.dp).semantics {
                            contentDescription = dow.getDisplayName(TextStyle.FULL, Locale.getDefault()) +
                                when { active -> ", on"; mine -> ", off"; else -> ", set to another time" }
                        },
                        shape = CircleShape,
                        color = if (active) c.primary else Color.Transparent,
                        contentColor = when { active -> c.onPrimary; mine -> c.onSurface; else -> c.outline },
                        border = if (mine && !active) BorderStroke(1.dp, c.outline) else null,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(dow.getDisplayName(TextStyle.NARROW, Locale.getDefault()), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            if (days.isEmpty()) {
                Text("Tap the days that should use this time.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        }
    }
    TextButton(onClick = onAdd) { Text("+ Add another time") }
}

/** Distinct times in [times], earliest first, each with its weekday indices (0 = Monday). */
internal fun timeGroups(times: List<DayTime>): List<Pair<Pair<Int, Int>, List<Int>>> =
    times.indices.groupBy { times[it].hour to times[it].minute }.toList()
        .sortedBy { (hm, _) -> hm.first * 60 + hm.second }

/** "Every day", "Mon–Fri", "Sat, Sun", or "Off" for weekday indices (0 = Monday). */
internal fun daySummary(days: List<Int>): String {
    val names = DayOfWeek.entries.map { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
    val d = days.sorted()
    return when {
        d.isEmpty() -> "Off"
        d.size == 7 -> "Every day"
        d.size >= 3 && d.last() - d.first() == d.size - 1 -> "${names[d.first()]}–${names[d.last()]}"
        else -> d.joinToString { names[it] }
    }
}
