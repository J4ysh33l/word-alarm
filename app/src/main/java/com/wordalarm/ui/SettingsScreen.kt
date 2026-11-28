package com.wordalarm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.wordalarm.alarm.AlarmScheduler
import com.wordalarm.audio.WordAudio
import com.wordalarm.SyncJob
import com.wordalarm.data.Prefs
import com.wordalarm.gemini.GeminiClient
import com.wordalarm.gemini.GeminiModels
import com.wordalarm.gemini.GeminiOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenSetup: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var message by remember { mutableStateOf<String?>(null) }

    ScreenScaffold(title = "Settings", onBack = onBack) {
        GeminiKeySection(prefs)

        ScheduleEditor(prefs)

        SectionTitle("Setup")
        LinkRow(
            icon = Icons.Filled.Build,
            title = "Setup & permissions",
            detail = "Microphone, lock-screen alarm, battery, offline speech",
            onClick = onOpenSetup,
        )

        SectionTitle("Learn")
        val openGlossary = LocalOpenGlossary.current
        LinkRow(
            icon = Icons.Filled.Info,
            title = "Grammar cheat sheet",
            detail = "Inflections, derivations, tense, stress and more, in one line each",
            onClick = { openGlossary(null) },
        )

        SectionTitle("Testing")
        OutlinedButton(
            onClick = {
                AlarmScheduler.scheduleAt(context, System.currentTimeMillis() + 30_000)
                message = "Test alarm in 30 seconds. Lock the phone to try the lock-screen takeover. " +
                    "This replaces the next scheduled alarm until it fires, then the schedule is re-armed."
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Icon(AppIcons.Alarm, null, Modifier.size(18.dp))
            Text("Ring a test alarm in 30 seconds", Modifier.padding(start = 8.dp))
        }
        message?.let { Text(it, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun GeminiKeySection(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasKey by prefs.hasGeminiKey.collectAsState(initial = false)
    var input by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    SectionTitle("Gemini")
    Group {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            if (hasKey) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            null,
            tint = if (hasKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Text(
            if (hasKey) "API key saved, encrypted on this phone. Evening scoring and word audio use it."
            else "No API key yet. Evening clips are recorded but not scored until you add one.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    OutlinedTextField(
        value = input,
        onValueChange = { input = it },
        label = { Text(if (hasKey) "Replace API key" else "Gemini API key") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                scope.launch {
                    prefs.setGeminiKey(input)
                    input = ""
                    SyncJob.runNow(context, forceAudio = true)
                    status = "Key saved. Word audio for the next ${WordAudio.BATCH} words will be made when online."
                }
            },
            enabled = input.isNotBlank(),
            modifier = Modifier.weight(1f).height(52.dp),
        ) { Text("Save key") }
        OutlinedButton(
            onClick = { scope.launch { prefs.setGeminiKey(""); status = "Key removed." } },
            enabled = hasKey,
            modifier = Modifier.weight(1f).height(52.dp),
        ) { Text("Remove") }
    }
    FilledTonalButton(
        onClick = {
            busy = true
            status = "Testing the key… a thinking model can take up to a minute."
            scope.launch {
                status = withContext(Dispatchers.IO) { runCatching { testKey(prefs) }.getOrElse { "Failed: ${it.message}" } }
                busy = false
            }
        },
        enabled = hasKey && !busy,
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { Text("Test key") }
    FilledTonalButton(
        onClick = {
            busy = true
            status = "Making audio for the next ${WordAudio.BATCH} words… this takes about a minute."
            scope.launch {
                // Run here, not in the background job, so the result shows on screen.
                status = withContext(Dispatchers.IO) {
                    when (val r = runCatching { WordAudio.sync(context, force = true) }
                        .getOrElse { WordAudio.SyncResult.Failed(listOf(it.toString()), true) }) {
                        is WordAudio.SyncResult.Made -> "Done. ${r.model} made audio for: ${r.words.joinToString()}."
                        WordAudio.SyncResult.NotNeeded -> "All ${WordAudio.BATCH} upcoming words already have audio."
                        WordAudio.SyncResult.NoKey -> "Couldn't read the saved key. Save it again."
                        is WordAudio.SyncResult.Failed -> "Failed:\n" + r.errors.joinToString("\n")
                    }
                }
                busy = false
            }
        },
        enabled = hasKey && !busy,
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { Text("Make word audio now") }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    status?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) } }
    }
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
