package com.wordalarm.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.wordalarm.Screen
import com.wordalarm.alarm.AlarmScheduler
import com.wordalarm.data.Prefs
import com.wordalarm.data.Word
import com.wordalarm.data.WordRepository
import com.wordalarm.speech.ModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.time.LocalDate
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
    // Opening the app gives today's word; tomorrow morning's alarm asks for it.
    val today by produceState<Result<Word>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { WordRepository(context).wordForDay(LocalDate.now()) } }
    }

    ScreenScaffold(title = "Word Alarm", onBack = null) {
        val w = today?.getOrNull()
        when {
            today == null -> Text("Loading today's word…")
            w == null -> Text("Couldn't load the word list: ${today?.exceptionOrNull()?.message}", color = MaterialTheme.colorScheme.error)
            else -> {
                Text("Today's word · tier ${w.tier}", style = MaterialTheme.typography.labelLarge)
                Text(w.word, style = MaterialTheme.typography.headlineMedium)
                Text(listOfNotNull(w.pos, w.ipa).joinToString("  "), style = MaterialTheme.typography.bodyMedium)
                Text(w.meaning, style = MaterialTheme.typography.bodyLarge)
                Text("“${w.example}”", style = MaterialTheme.typography.bodyMedium)
                Text("Synonyms: " + w.synonyms.joinToString(), style = MaterialTheme.typography.bodyMedium)
                Text("Origin: " + w.etymology, style = MaterialTheme.typography.bodySmall)
                Text("Tomorrow's alarm will ask for a sentence using this word.", style = MaterialTheme.typography.bodySmall)
            }
        }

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
