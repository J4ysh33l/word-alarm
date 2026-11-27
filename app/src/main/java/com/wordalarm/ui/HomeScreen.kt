package com.wordalarm.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.wordalarm.PlaceholderWord
import com.wordalarm.Screen
import com.wordalarm.alarm.AlarmScheduler
import com.wordalarm.data.Prefs
import com.wordalarm.speech.ModelStore
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun HomeScreen(onNavigate: (Screen) -> Unit) {
    val context = LocalContext.current
    val prefs = Prefs(context)
    val alarm by prefs.alarm.collectAsState(initial = null)
    val streakBroken by prefs.streakBroken.collectAsState(initial = false)
    val lastEmergency by prefs.lastEmergencyDismiss.collectAsState(initial = 0L)
    val models = ModelStore(context).completeModels()
    val perms = rememberPermissionStatus()
    val scope = rememberCoroutineScope()

    ScreenScaffold(title = "Word Alarm", onBack = null) {
        Text("Today's word (placeholder): ${PlaceholderWord.WORD}", style = MaterialTheme.typography.titleMedium)

        val a = alarm
        val alarmText = when {
            a == null -> "…"
            !a.enabled -> "Alarm off"
            else -> {
                val next = AlarmScheduler.nextScheduled(context)
                "Alarm at %02d:%02d".format(a.hour, a.minute) +
                    (next?.let { "\nNext: " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) } ?: "")
            }
        }
        Text(alarmText)
        Text(
            if (models.isEmpty()) "Speech models: none imported (alarm will use typed sentence)"
            else "Speech models: " + models.joinToString { it.label },
        )
        if (!perms.allOk) {
            Text("Setup incomplete: some permissions are missing.", color = MaterialTheme.colorScheme.error)
        }
        if (streakBroken) {
            Text(
                "Streak broken by emergency dismiss on " +
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(lastEmergency)),
                color = MaterialTheme.colorScheme.error,
            )
            OutlinedButton(onClick = { scope.launch { prefs.clearStreakBroken() } }) {
                Text("Reset streak_broken flag (debug)")
            }
        }

        Button(onClick = { onNavigate(Screen.ONBOARDING) }, Modifier.fillMaxWidth()) { Text("Setup & permissions") }
        Button(onClick = { onNavigate(Screen.SETTINGS) }, Modifier.fillMaxWidth()) { Text("Alarm settings") }
        Button(onClick = { onNavigate(Screen.IMPORT) }, Modifier.fillMaxWidth()) { Text("Import model") }
        Button(onClick = { onNavigate(Screen.BENCHMARK) }, Modifier.fillMaxWidth()) { Text("Benchmark (debug)") }
    }
}
