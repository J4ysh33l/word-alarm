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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wordalarm.audio.ClipDecoder
import com.wordalarm.audio.Pitch
import com.wordalarm.data.Points
import com.wordalarm.data.Prefs
import com.wordalarm.data.Session
import com.wordalarm.data.SessionRepository
import com.wordalarm.evening.ScoringSync
import com.wordalarm.gemini.Scoring
import com.wordalarm.evening.PerfectVoice
import com.wordalarm.evening.Practice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun ResultScreen(day: LocalDate, onBack: () -> Unit, onPractice: () -> Unit = {}) {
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

        var pitchHelp by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Pitch", Modifier.weight(1f))
            androidx.compose.material3.IconButton(onClick = { pitchHelp = true }, Modifier.padding(top = 16.dp)) {
                Icon(AppIcons.Help, "How the pitch graph works")
            }
        }
        if (pitchHelp) PitchHelp { pitchHelp = false }
        Group {
            Text(
                "How your voice rose and fell. Rises and falls tell the listener which words matter; " +
                    "shaded stretches stayed flat for a while, which can sound bored or unsure.",
                style = MaterialTheme.typography.bodyMedium,
            )
            PitchGraph(s.pitch, s.monotone, s.clip.takeIf { clipExists })
        }

        if (clipExists) {
            // Free and on the phone: only the pitch graph.
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    busy = true
                    note = "Recalculating pitch…"
                    scope.launch {
                        note = withContext(Dispatchers.IO) {
                            runCatching {
                                val (samples, rate) = ClipDecoder.decode(java.io.File(s.clip))
                                val pitch = Pitch.contour(samples, rate)
                                SessionRepository(context).updatePitch(day, pitch, Pitch.monotone(pitch))
                                "Pitch recalculated."
                            }.getOrElse { "Failed: ${it.message}" }
                        }
                        busy = false
                        reload++
                    }
                },
                enabled = !busy,
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                Text("Redo pitch", Modifier.padding(start = 8.dp))
            }
            // Sends the clip to Gemini again, so it costs about as much as the first scoring.
            OutlinedButton(
                onClick = {
                    busy = true
                    note = "Scoring again with Gemini… up to a minute."
                    scope.launch {
                        val before = s
                        note = withContext(Dispatchers.IO) {
                            runCatching {
                                val err = ScoringSync.rescore(context, day)
                                val after = SessionRepository(context).get(day)
                                when {
                                    err != null -> "Scoring failed:\n$err"
                                    after == null -> null
                                    else -> "Before → now\n" +
                                        "Overall ${before.base} → ${after.base}\n" +
                                        "Usage ${before.usage} → ${after.usage}\n" +
                                        "Keywords ${before.keywords} → ${after.keywords}\n" +
                                        "Fluency ${before.fluency} → ${after.fluency}\n" +
                                        "Confidence ${before.confidence} → ${after.confidence}\n" +
                                        "Points ${before.total} → ${after.total}"
                                }
                            }.getOrElse { "Failed: ${it.message}" }
                        }
                        busy = false
                        reload++
                    }
                },
                enabled = !busy,
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                Text("Rescore", Modifier.padding(start = 8.dp))
            }
            }
        }
        // Runs in the background job, so it carries on after leaving this screen.
        val perfectDone by PerfectVoice.finished.collectAsState()
        val perfect by produceState<PerfectVoice.Made?>(null, reload, perfectDone) { value = withContext(Dispatchers.IO) { PerfectVoice.find(s) } }
        val perfectPending by produceState<String?>(null, perfectDone) { value = withContext(Dispatchers.IO) { PerfectVoice.pending(context, day) } }
        val perfectError by produceState<String?>(null, perfectDone) { value = withContext(Dispatchers.IO) { PerfectVoice.error(context, day) } }
        if (s.scored) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Two Gemini calls: rewrite the transcript, then a voice reads it.
                OutlinedButton(
                    onClick = { scope.launch(Dispatchers.IO) { PerfectVoice.request(context, day, withVoice = true) } },
                    enabled = perfectPending == null,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(AppIcons.Mic, null, Modifier.size(18.dp))
                    Text("Perfect voice", Modifier.padding(start = 8.dp))
                }
                // One call: the same rewritten script, no voice.
                OutlinedButton(
                    onClick = { scope.launch(Dispatchers.IO) { PerfectVoice.request(context, day, withVoice = false) } },
                    enabled = perfectPending == null,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Text("Perfect transcribe")
                }
            }
            perfectPending?.let { kind ->
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    if (kind == "voice") "Writing the improved script, then recording it� up to two minutes. You can leave this screen."
                    else "Writing the improved script� You can leave this screen.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            perfectError?.takeIf { perfectPending == null }?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) } }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        note?.takeIf { s.scored }?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) } }

        perfect?.let { p ->
            SectionTitle("Perfect version")
            Group {
                Text(
                    if (p.audio != null) "Your clip rewritten with the feedback applied, read by a model voice. Listen for where it rises, falls and pauses."
                    else "Your clip rewritten with the feedback applied.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.onSurfaceVariant,
                )
                p.audio?.let { ClipPlayer(it.path, "Perfect version � ${s.word}") }
                SelectionContainer { Text(p.script, style = MaterialTheme.typography.bodyMedium) }
            }
        }

        val practice by produceState(emptyList<Practice.Attempt>(), reload) { value = withContext(Dispatchers.IO) { Practice.attempts(context, day) } }
        practice.forEach { a ->
            SectionTitle("Practice ${a.n} · no points")
            Group {
                Text(
                    "Usage ${a.result.usage}/${Scoring.USAGE_MAX} · Fluency ${a.result.fluency}/${Scoring.FLUENCY_MAX} · Confidence ${a.result.confidence}/${Scoring.CONFIDENCE_MAX}",
                    style = MaterialTheme.typography.titleMedium,
                )
                ClipPlayer(a.clip.path, "Practice ${a.n} · ${s.word}")
            }
            Feedback(s.copy(transcript = a.result.transcript, feedback = a.result.feedback, alarmFeedback = null))
        }
        // Practice is only for tonight's word, until the day rolls over at 2 a.m.
        val left = Practice.MAX_PER_DAY - practice.size
        if (day == com.wordalarm.data.SessionDay.of(java.time.LocalDateTime.now())) {
            Button(onClick = onPractice, enabled = left > 0, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp)) {
                Icon(AppIcons.Mic, null, Modifier.size(18.dp))
                Text(if (left > 0) "Practice again ($left left today)" else "No practice left today", Modifier.padding(start = 8.dp))
            }
        }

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

    Group(color = c.primaryContainer, padding = 20.dp, spacing = 4.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Points tonight", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = c.onPrimaryContainer)
            BasicText(
                shown.value.toInt().toString(),
                style = MaterialTheme.typography.displayMedium.copy(color = c.onPrimaryContainer),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 32.sp, maxFontSize = 52.sp),
            )
        }
        Text(
            "${s.base} / 100  ×  tier ${s.tier}  ×  ${"%.1f".format(mult)} streak (day ${s.streak})" +
                if (reviewBonus > 0) "  +  $reviewBonus review bonus" else "",
            style = MaterialTheme.typography.bodyMedium,
            color = c.onPrimaryContainer,
        )
    }
    // The overall score sums the four parts below, so it gets its own box.
    Group(color = c.secondaryContainer, padding = 16.dp) {
        Part("Overall", s.base, Scales.OVERALL)
    }
    Group(padding = 16.dp, spacing = 14.dp) {
        Part("Usage + grammar", s.usage, Scales.USAGE)
        Part("Keywords", s.keywords, Scales.KEYWORDS)
        Part("Fluency", s.fluency, Scales.FLUENCY)
        Part("Confidence", s.confidence, Scales.CONFIDENCE)
    }
}

@Composable
private fun Part(label: String, value: Int?, scale: PartScale) {
    val v = value ?: 0
    val band = scale.of(v)
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.CircleShape, color = band.color().copy(alpha = 0.22f), contentColor = c.onSurface) {
                Text(band.label, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
            }
            Text("  $v", style = MaterialTheme.typography.titleLarge)
            Text(" / ${scale.max}", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        BandBar(v.toFloat() / scale.max, scale.cuts.map { it.toFloat() / scale.max } + 1f)
        val next = ScoreBand.entries.getOrNull(band.ordinal + 1)
        Text(
            "${band.label} ${scale.range(band)}: ${scale.meanings[band.ordinal]}." +
                (next?.let { " ${it.label} from ${scale.cuts[band.ordinal]}." } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = c.onSurfaceVariant,
        )
    }
}

/** Five coloured band segments ending at [ends] (fractions of the maximum), with a marker at [fraction]. */
@Composable
fun BandBar(fraction: Float, ends: List<Float>) {
    val colors = ScoreBand.entries.map { it.color() }
    val marker = MaterialTheme.colorScheme.onSurface
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val h = 8.dp.toPx()
        val top = (size.height - h) / 2
        var start = 0f
        ends.forEachIndexed { i, e ->
            val end = e * size.width
            if (end - start < 1f) return@forEachIndexed // empty band, e.g. Elite when it is only the max score
            val active = i == 0 || fraction >= ends[i - 1]
            drawRoundRect(
                if (active) colors[i] else track,
                androidx.compose.ui.geometry.Offset(start + 1.dp.toPx(), top),
                androidx.compose.ui.geometry.Size((end - start - 2.dp.toPx()).coerceAtLeast(h), h),
                androidx.compose.ui.geometry.CornerRadius(h / 2),
            )
            start = end
        }
        val x = (fraction.coerceIn(0f, 1f) * size.width).coerceIn(2.dp.toPx(), size.width - 2.dp.toPx())
        drawLine(marker, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), 3.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
private fun Feedback(s: Session) {
    val c = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val all = buildString {
        Scoring.FEEDBACK_KEYS.forEach { k ->
            s.feedback[k]?.let {
                appendLine(k.replaceFirstChar(Char::uppercase))
                feedbackParts(it).forEach { (h, b) -> appendLine(if (h == null) b else "$h: $b") }
                appendLine()
            }
        }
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
            var openTopic by androidx.compose.runtime.saveable.rememberSaveable(s.day) { mutableStateOf<String?>(null) }
            Group(spacing = 0.dp, padding = 8.dp) {
                Scoring.FEEDBACK_KEYS.forEach { k ->
                    s.feedback[k]?.let {
                        FeedbackTopic(k.replaceFirstChar(Char::uppercase), it, open = openTopic == k) { openTopic = if (openTopic == k) null else k }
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

/** One feedback topic: a tappable title row that unfolds its parts. Only one topic is open at a time. */
@Composable
private fun FeedbackTopic(title: String, text: String, open: Boolean, onToggle: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onToggle).padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(
                if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                if (open) "Hide $title" else "Show $title",
                tint = c.onSurfaceVariant,
            )
        }
        if (open) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                feedbackParts(text).forEach { (head, body) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        head?.let { h -> Text(h, style = MaterialTheme.typography.labelLarge, color = c.primary) }
                        Text(body, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

/**
 * Splits Gemini's "(1) What was observed: … (2) Why it matters: … (3) How to improve: …" into
 * (heading, text) parts. Text without numbered parts comes back as one part with no heading.
 */
fun feedbackParts(text: String): List<Pair<String?, String>> =
    text.split(Regex("""\s*\(\d\)\s*""")).map { it.trim() }.filter { it.isNotEmpty() }.map { part ->
        val colon = part.indexOf(':')
        if (colon in 1..40) part.substring(0, colon).trim() to part.substring(colon + 1).trim() else null to part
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
