package com.wordalarm.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import java.time.format.DateTimeFormatter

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
    val c = MaterialTheme.colorScheme

    ScreenScaffold(title = day.format(DateTimeFormatter.ofPattern("EEEE d MMM")), onBack = onBack) {
        val s = session ?: run { Text("Loading…", color = c.onSurfaceVariant); return@ScreenScaffold }
        val clipExists = java.io.File(s.clip).exists()

        if (s.scored) {
            ScoreHero(s)
        } else {
            Group(color = c.surfaceContainer, padding = 24.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (hasKey && s.error == null || busy) CircularProgressIndicator(Modifier.size(32.dp), strokeCap = StrokeCap.Round)
                    Text(
                        when {
                            !hasKey -> "Not scored yet. Add your Gemini API key in Settings; your clip is saved."
                            s.error != null -> "Not scored yet. Last try: ${s.error}"
                            else -> "Scoring with Gemini. It needs a connection and retries by itself."
                        },
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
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
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                    Text("Score now", Modifier.padding(start = 8.dp))
                }
            }
            note?.let { Notice(it) }
        }

        // Words and clip.
        Group {
            Text(
                s.word + if (s.reviews.isEmpty()) "" else "  +  " + s.reviews.joinToString("  ·  "),
                style = MaterialTheme.typography.titleLarge,
            )
            if (clipExists) {
                FilledTonalButton(onClick = { playClip(s.clip) }, Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Filled.PlayArrow, null)
                    Text("Play my clip", Modifier.padding(start = 8.dp))
                }
            } else {
                Text("Recording deleted.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            }
        }

        if (s.scored) Feedback(s)

        SectionTitle("Pitch")
        Group { PitchGraph(s.pitch, s.monotone) }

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

/** Total points counting up, the formula behind it, and the four part scores. */
@Composable
private fun ScoreHero(s: Session) {
    val c = MaterialTheme.colorScheme
    val total = s.total ?: 0
    val shown = remember(s.day) { Animatable(0f) }
    LaunchedEffect(total) { shown.animateTo(total.toFloat(), tween(900, easing = FastOutSlowInEasing)) }
    val mult = Points.streakMultiplier(s.streak ?: 1)
    val reviewBonus = total - Math.round((s.base ?: 0) * s.tier * mult).toInt()

    Group(color = c.primaryContainer, padding = 24.dp, spacing = 6.dp) {
        Text("Points tonight", style = MaterialTheme.typography.titleMedium, color = c.onPrimaryContainer)
        BasicText(
            shown.value.toInt().toString(),
            style = MaterialTheme.typography.displayLarge.copy(color = c.onPrimaryContainer),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 40.sp, maxFontSize = 88.sp),
        )
        Text(
            "${s.base} / 100  ×  tier ${s.tier}  ×  ${"%.1f".format(mult)} streak (day ${s.streak})" +
                if (reviewBonus > 0) "  +  $reviewBonus review bonus" else "",
            style = MaterialTheme.typography.bodyMedium,
            color = c.onPrimaryContainer,
        )
    }
    Group(spacing = 16.dp) {
        Part("Usage + grammar", s.usage, Scoring.USAGE_MAX)
        Part("Keywords", s.keywords, 30)
        Part("Fluency", s.fluency, Scoring.FLUENCY_MAX)
        Part("Confidence", s.confidence, Scoring.CONFIDENCE_MAX)
    }
}

@Composable
private fun Part(label: String, value: Int?, max: Int) {
    val v = value ?: 0
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text("$v", style = MaterialTheme.typography.headlineSmall)
            Text(" / $max", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(
            progress = { v.toFloat() / max },
            modifier = Modifier.fillMaxWidth().height(10.dp),
            strokeCap = StrokeCap.Round,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    }
}

@Composable
private fun Feedback(s: Session) {
    val c = MaterialTheme.colorScheme
    SectionTitle("Feedback")
    Group(spacing = 16.dp) {
        Scoring.FEEDBACK_KEYS.forEach { k ->
            s.feedback[k]?.let {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(k.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.titleSmall, color = c.primary)
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    s.alarmFeedback?.let {
        SectionTitle("This morning's alarm sentence")
        Group { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
    SectionTitle("Transcript")
    Group {
        Text(s.transcript.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        s.model?.let { Text("Scored by $it", style = MaterialTheme.typography.labelMedium, color = c.outline) }
    }
}

/** An outlined error-coloured button that asks before doing [onConfirm]. */
@Composable
fun ConfirmButton(label: String, question: String, onConfirm: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { asking = true },
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Icon(Icons.Filled.Delete, null, Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 8.dp))
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            icon = { Icon(Icons.Filled.Delete, null) },
            title = { Text(label) },
            text = { Text(question) },
            confirmButton = { TextButton(onClick = { asking = false; onConfirm() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
        )
    }
}
