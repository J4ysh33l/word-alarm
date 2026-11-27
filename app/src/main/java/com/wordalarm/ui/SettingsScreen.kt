package com.wordalarm.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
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
import com.wordalarm.alarm.AlarmScheduler
import com.wordalarm.data.AlarmSettings
import com.wordalarm.data.Prefs
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()
    val saved by prefs.alarm.collectAsState(initial = null)
    val preferWhisper by prefs.preferWhisper.collectAsState(initial = false)

    ScreenScaffold(title = "Alarm settings", onBack = onBack) {
        val current = saved
        if (current == null) {
            Text("Loading…")
            return@ScreenScaffold
        }
        val picker = rememberTimePickerState(initialHour = current.hour, initialMinute = current.minute, is24Hour = true)
        var enabled by remember { mutableStateOf(current.enabled) }
        var message by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(current) { enabled = current.enabled }

        Text("One time for every day. Per-weekday schedules come later.", style = MaterialTheme.typography.bodyMedium)
        TimePicker(state = picker)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Alarm on", Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = { enabled = it })
        }
        Button(
            onClick = {
                scope.launch {
                    prefs.setAlarm(enabled, picker.hour, picker.minute)
                    val at = AlarmScheduler.apply(context, AlarmSettings(enabled, picker.hour, picker.minute))
                    message = at?.let {
                        "Alarm set for " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
                    } ?: "Alarm off"
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save") }
        message?.let { Text(it) }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Use Whisper base.en for the alarm instead of Parakeet", Modifier.weight(1f))
            Switch(checked = preferWhisper, onCheckedChange = { scope.launch { prefs.setPreferWhisper(it) } })
        }

        Text("Testing", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(
            onClick = {
                AlarmScheduler.scheduleAt(context, System.currentTimeMillis() + 30_000)
                message = "Test alarm in 30 seconds. Lock the phone to try the lock-screen takeover. " +
                    "This replaces the daily alarm until it fires, then the daily alarm is re-armed."
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Ring a test alarm in 30 seconds") }
    }
}
