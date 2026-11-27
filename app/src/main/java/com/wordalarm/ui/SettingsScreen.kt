package com.wordalarm.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.wordalarm.alarm.AlarmScheduler
import com.wordalarm.data.AlarmSettings
import com.wordalarm.audio.WordAudio
import com.wordalarm.audio.WordAudioJob
import com.wordalarm.data.Prefs
import com.wordalarm.gemini.GeminiClient
import com.wordalarm.gemini.GeminiModels
import com.wordalarm.gemini.GeminiOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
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

    ScreenScaffold(title = "Settings", onBack = onBack) {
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

        Text("Testing", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(
            onClick = {
                AlarmScheduler.scheduleAt(context, System.currentTimeMillis() + 30_000)
                message = "Test alarm in 30 seconds. Lock the phone to try the lock-screen takeover. " +
                    "This replaces the daily alarm until it fires, then the daily alarm is re-armed."
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Ring a test alarm in 30 seconds") }

        GeminiKeySection(prefs)
    }
}

@Composable
private fun GeminiKeySection(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasKey by prefs.hasGeminiKey.collectAsState(initial = false)
    var input by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }

    Text("Gemini", style = MaterialTheme.typography.titleMedium)
    Text(
        if (hasKey) "API key saved (encrypted on this phone). Evening scoring and word audio use it."
        else "No API key yet. Evening clips are recorded but not scored until you add one.",
        style = MaterialTheme.typography.bodyMedium,
    )
    OutlinedTextField(
        value = input,
        onValueChange = { input = it },
        label = { Text(if (hasKey) "Replace API key" else "Gemini API key") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    Row {
        Button(
            onClick = {
                scope.launch {
                    prefs.setGeminiKey(input)
                    input = ""
                    WordAudioJob.runNow(context)
                    status = "Key saved. Word audio for the next ${WordAudio.BATCH} words will be made when online."
                }
            },
            enabled = input.isNotBlank(),
            modifier = Modifier.weight(1f),
        ) { Text("Save key") }
        OutlinedButton(
            onClick = { scope.launch { prefs.setGeminiKey(""); status = "Key removed." } },
            enabled = hasKey,
            modifier = Modifier.weight(1f),
        ) { Text("Remove") }
    }
    OutlinedButton(
        onClick = {
            status = "Testing…"
            scope.launch {
                status = withContext(Dispatchers.IO) { testKey(prefs) }
            }
        },
        enabled = hasKey,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Test key") }
    OutlinedButton(
        onClick = {
            WordAudioJob.runNow(context)
            status = "Making word audio for the next ${WordAudio.BATCH} words in the background (needs a network)."
        },
        enabled = hasKey,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Make word audio now") }
    status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
}

/** One tiny text call through the scoring model list. */
private suspend fun testKey(prefs: Prefs): String {
    val key = prefs.geminiKey() ?: return "Couldn't read the saved key. Save it again."
    val request = JSONObject().put("contents", GeminiClient.userContent("Reply with the single word OK."))
    return when (val r = GeminiClient(key).generate(GeminiModels.SCORING, request, GeminiClient::firstText)) {
        is GeminiOutcome.Ok -> "Works. ${r.model} answered."
        is GeminiOutcome.Failed -> "Failed:\n" + r.errors.joinToString("\n")
    }
}
