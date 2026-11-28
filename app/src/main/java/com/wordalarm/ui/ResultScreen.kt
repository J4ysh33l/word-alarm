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
import androidx.compose.foundation.background
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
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
                ClipPlayer(s.clip, "${s.word} · ${day.format(DateTimeFormatter.ofPattern("d MMM"))}")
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
        Part("Overall (before multipliers)", s.base, 100)
        Part("Usage + grammar", s.usage, Scoring.USAGE_MAX)
        Part("Keywords", s.keywords, 30)
        Part("Fluency", s.fluency, Scoring.FLUENCY_MAX)
        Part("Confidence", s.confidence, Scoring.CONFIDENCE_MAX)
        BandLegend()
    }
}

@Composable
private fun Part(label: String, value: Int?, max: Int) {
    val v = value ?: 0
    val band = ScoreBand.of(v, max)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Pill(band.label, band.color().copy(alpha = 0.22f), MaterialTheme.colorScheme.onSurface)
            Text("  $v", style = MaterialTheme.typography.headlineSmall)
            Text(" / $max", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        BandBar(v.toFloat() / max)
    }
}

/** Five coloured band segments with a marker at [fraction] of the maximum. */
@Composable
fun BandBar(fraction: Float) {
    val colors = ScoreBand.entries.map { it.color() }
    val marker = MaterialTheme.colorScheme.onSurface
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val h = 8.dp.toPx()
        val top = (size.height - h) / 2
        var start = 0f
        ScoreBand.entries.forEachIndexed { i, b ->
            val end = b.upTo * size.width
            val active = fraction >= b.from
            drawRoundRect(
                if (active) colors[i] else track,
                androidx.compose.ui.geometry.Offset(start + 1.dp.toPx(), top),
                androidx.compose.ui.geometry.Size(end - start - 2.dp.toPx(), h),
                androidx.compose.ui.geometry.CornerRadius(h / 2),
            )
            start = end
        }
        val x = (fraction.coerceIn(0f, 1f) * size.width).coerceIn(2.dp.toPx(), size.width - 2.dp.toPx())
        drawLine(marker, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), 3.dp.toPx(), StrokeCap.Round)
    }
}

/** Legend for the bands, as share of each part's maximum. */
@Composable
private fun BandLegend() {
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ScoreBand.entries.forEach { b ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(
                    Modifier.size(10.dp).background(b.color(), androidx.compose.foundation.shape.CircleShape),
                )
                Text(
                    " ${b.label} ${(b.from * 100).toInt()}–${(b.upTo * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
@Composable
private fun Feedback(s: Session) {
    val c = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val all = buildString {
        Scoring.FEEDBACK_KEYS.forEach { k -> s.feedback[k]?.let { appendLine(k.replaceFirstChar(Char::uppercase)); appendLine(it); appendLine() } }
        s.alarmFeedback?.let { appendLine("This morning's alarm sentence"); appendLine(it); appendLine() }
        appendLine("Transcript"); append(s.transcript.orEmpty())
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionTitle("Feedback", Modifier.weight(1f))
        TextButton(onClick = { clipboard.setText(AnnotatedString(all)) }, Modifier.padding(top = 16.dp)) {
            Icon(AppIcons.Copy, null, Modifier.size(18.dp))
            Text("Copy all", Modifier.padding(start = 8.dp))
        }
    }
    // Long-press any text to select and copy part of it.
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
            Group { Text(s.transcript.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
        }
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
