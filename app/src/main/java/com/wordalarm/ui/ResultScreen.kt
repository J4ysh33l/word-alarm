package com.wordalarm.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.wordalarm.data.Points
import com.wordalarm.data.Prefs
import com.wordalarm.data.Session
import com.wordalarm.data.SessionRepository
import com.wordalarm.evening.ScoringSync
import com.wordalarm.gemini.Scoring
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun ResultScreen(day: LocalDate, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val session by produceState<Session?>(null, reload) {
        value = withContext(Dispatchers.IO) { SessionRepository(context).get(day) }
    }
    val hasKey by produceState(true) { value = withContext(Dispatchers.IO) { Prefs(context).geminiKey() != null } }
    val playClip = rememberClipPlayer()
    // While waiting for the background job, look again every few seconds.
    LaunchedEffect(session?.scored) {
        while (session != null && session?.scored == false) {
            delay(5_000)
            reload++
        }
    }

    ScreenScaffold(title = "Results · $day", onBack = onBack) {
        val s = session ?: run { Text("Loading…"); return@ScreenScaffold }
        Text("${s.word} (tier ${s.tier})" + if (s.reviews.isEmpty()) "" else " + ${s.reviews.joinToString()}",
            style = MaterialTheme.typography.titleMedium)
        val clipExists = java.io.File(s.clip).exists()
        if (clipExists) {
            OutlinedButton(onClick = { playClip(s.clip) }) { Text("▶ Play my clip") }
        } else {
            Text("Recording deleted.", style = MaterialTheme.typography.bodySmall)
        }

        if (!s.scored) {
            Text(
                when {
                    !hasKey -> "Not scored yet: add your Gemini API key in Settings. Your clip is saved."
                    s.error != null -> "Not scored yet. Last try: ${s.error}"
                    else -> "Scoring with Gemini… This needs an internet connection; it will retry by itself."
                },
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(
                onClick = {
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { ScoringSync.run(context) }.getOrElse { e -> e } }
                        note = when (r) {
                            is ScoringSync.Result.NoKey -> "Add your Gemini API key in Settings first."
                            is ScoringSync.Result.Done -> if (r.failed.isEmpty()) null else r.failed.joinToString("\n")
                            is Throwable -> r.message
                            else -> null
                        }
                        busy = false
                        reload++
                    }
                },
                enabled = !busy && hasKey,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Score now") }
            note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } else {
            Scored(s)
        }

        Text("Pitch", style = MaterialTheme.typography.titleMedium)
        PitchGraph(s.pitch, s.monotone)

        if (s.scored && clipExists) {
            ConfirmButton(
                label = "Delete this recording",
                question = "Delete the audio of this clip? The score and feedback stay. This can't be undone.",
            ) {
                scope.launch {
                    withContext(Dispatchers.IO) { SessionRepository(context).deleteRecording(day) }
                    reload++
                }
            }
        }
    }
}

/** A red outlined button that asks before doing [onConfirm]. */
@Composable
fun ConfirmButton(label: String, question: String, onConfirm: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { asking = true },
        modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) { Text(label) }
    if (asking) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = false },
            text = { Text(question) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { asking = false; onConfirm() }) { Text("Delete") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { asking = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Scored(s: Session) {
    Text("${s.total} points", style = MaterialTheme.typography.displaySmall)
    val reviewBonus = (s.total ?: 0) - Math.round((s.base ?: 0) * s.tier * Points.streakMultiplier(s.streak ?: 1)).toInt()
    Text(
        "${s.base}/100 × tier ${s.tier} × streak ${"%.1f".format(Points.streakMultiplier(s.streak ?: 1))}× (day ${s.streak})" +
            if (reviewBonus > 0) " + $reviewBonus review bonus" else "",
        style = MaterialTheme.typography.bodyMedium,
    )
    Part("Usage + grammar", s.usage, Scoring.USAGE_MAX)
    Part("Keywords", s.keywords, 30)
    Part("Fluency", s.fluency, Scoring.FLUENCY_MAX)
    Part("Confidence", s.confidence, Scoring.CONFIDENCE_MAX)

    Text("Feedback", style = MaterialTheme.typography.titleMedium)
    Scoring.FEEDBACK_KEYS.forEach { k ->
        s.feedback[k]?.let {
            Text(k.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.titleSmall)
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
    }
    s.alarmFeedback?.let {
        Text("This morning's alarm sentence", style = MaterialTheme.typography.titleSmall)
        Text(it, style = MaterialTheme.typography.bodyMedium)
    }
    Text("Transcript", style = MaterialTheme.typography.titleSmall)
    Text(s.transcript.orEmpty(), style = MaterialTheme.typography.bodySmall)
    s.model?.let { Text("Scored by $it", style = MaterialTheme.typography.labelSmall) }
}

@Composable
private fun Part(label: String, value: Int?, max: Int) {
    Text("$label: ${value ?: 0} / $max", style = MaterialTheme.typography.bodyMedium)
    LinearProgressIndicator(progress = { (value ?: 0).toFloat() / max }, Modifier.fillMaxWidth())
}
