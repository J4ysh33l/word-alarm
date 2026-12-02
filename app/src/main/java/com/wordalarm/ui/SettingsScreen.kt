package com.wordalarm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import com.wordalarm.evening.PerfectVoice
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import com.wordalarm.gemini.GeminiOutcome
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.produceState
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenSetup: () -> Unit, onOpenTokens: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var message by remember { mutableStateOf<String?>(null) }

    ScreenScaffold(title = "Settings", onBack = onBack) {
        ScheduleEditor(prefs)

        SectionTitle("Appearance")
        val theme by prefs.theme.collectAsState(initial = "system")
        val scope = rememberCoroutineScope()
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val modes = listOf("system" to "System", "light" to "Light", "dark" to "Dark")
            modes.forEachIndexed { i, (mode, label) ->
                SegmentedButton(
                    selected = theme == mode,
                    onClick = { scope.launch { prefs.setTheme(mode) } },
                    shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                ) { Text(label) }
            }
        }

        SectionTitle("Setup")
        LinkRow(
            icon = Icons.Filled.Build,
            title = "Setup & permissions",
            detail = "Microphone, lock-screen alarm, battery, offline speech",
            onClick = onOpenSetup,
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

        GeminiKeySection(prefs)
        LinkRow(
            icon = AppIcons.Chart,
            title = "Token usage",
            detail = "Time and tokens per call, last 7 or 30 days, export",
            onClick = onOpenTokens,
        )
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
    val masked by produceState<String?>(null, hasKey) { value = if (hasKey) prefs.geminiKey()?.let(::mask) else null }

    SectionTitle("Model API")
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
        // With a key saved, the masked key is the placeholder (a label would hide it until focus).
        label = if (masked == null) ({ Text("API key") }) else null,
        placeholder = { Text(masked ?: "", fontFamily = FontFamily.Monospace) },
        supportingText = if (masked != null) ({ Text("Type a new key to replace it") }) else null,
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
            status = "Sending “hi” to Gemini…"
            scope.launch {
                status = withContext(Dispatchers.IO) { runCatching { testKey(context, prefs) }.getOrElse { "Failed: ${it.message}" } }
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
    PerfectVoicePicker(prefs)
}

/** Which preset voice reads "Perfect voice": a dropdown plus a demo button. Each demo is made once on first play, then plays offline. */
@Composable
private fun PerfectVoicePicker(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chosen by prefs.perfectVoice.collectAsState(initial = PerfectVoice.DEFAULT_VOICE)
    val player = rememberAudioPlayer()
    var open by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun label(v: String) = "$v · " + (PerfectVoice.VOICES.toMap()[v] ?: "")

    SectionTitle("Perfect voice")
    Group {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth().height(52.dp), shape = MaterialTheme.shapes.medium) {
                    Text(label(chosen), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Icon(androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown, "Choose voice")
                }
                androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    PerfectVoice.VOICES.forEach { (voice, _) ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(label(voice)) },
                            leadingIcon = if (voice == chosen) ({ Icon(Icons.Filled.CheckCircle, null) }) else null,
                            onClick = {
                                open = false
                                player.stop()
                                scope.launch { prefs.setPerfectVoice(voice) }
                            },
                        )
                    }
                }
            }
            if (loading) {
                CircularProgressIndicator(Modifier.padding(12.dp).size(32.dp), strokeWidth = 2.5.dp)
            } else {
                PlayButton(
                    onClick = {
                        if (player.playing != null) return@PlayButton player.stop()
                        loading = true
                        error = null
                        scope.launch {
                            withContext(Dispatchers.IO) { PerfectVoice.demo(context, chosen) }
                                .onSuccess { player.toggleFile("demo:$chosen", it.path) }
                                .onFailure { error = "Couldn't make the $chosen demo: ${it.message}" }
                            loading = false
                        }
                    },
                    description = "Play $chosen demo",
                    size = 52.dp,
                    playing = player.playing == "demo:$chosen",
                )
            }
        }
        Text(
            "Reads your clip back, corrected. The first play of each demo downloads it once; after that it plays offline.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    }
}

/** Sends "hi" to the fast lite models in order; the first HTTP 200 means the key works. */
private suspend fun testKey(context: android.content.Context, prefs: Prefs): String {
    val key = prefs.geminiKey() ?: return "Couldn't read the saved key. Save it again."
    val request = JSONObject()
        .put("contents", GeminiClient.userContent("hi"))
        .put("generationConfig", JSONObject().put("maxOutputTokens", 8))
    return when (val r = com.wordalarm.data.ApiLog.client(context, key, "key test").generate(GeminiModels.PING, request) { it }) {
        is GeminiOutcome.Ok -> "Works. ${r.model} answered (HTTP 200)."
        is GeminiOutcome.Failed -> "Failed:\n" + r.errors.joinToString("\n")
    }
}

/** First 6 and last 4 characters, the rest hidden. */
fun mask(key: String): String =
    if (key.length <= 12) "•".repeat(key.length) else key.take(6) + "•".repeat(key.length - 10) + key.takeLast(4)
