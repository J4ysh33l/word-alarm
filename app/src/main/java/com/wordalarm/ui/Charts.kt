package com.wordalarm.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import android.media.MediaPlayer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wordalarm.audio.Pitch
import com.wordalarm.data.WeekStat
import java.time.format.DateTimeFormatter
import kotlin.math.ln

/** Smoothed pitch line (log scale, robust range), your median as a dashed guide, monotone stretches shaded. */
@Composable
fun PitchGraph(contour: FloatArray, monotone: List<Pair<Int, Int>>, clip: String? = null) {
    val d = Pitch.display(contour)
    if (d == null) {
        Text("Not enough voiced speech to draw a pitch graph.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val c = MaterialTheme.colorScheme
    val line = c.primary
    val guide = c.outline
    val shade = c.tertiary.copy(alpha = 0.18f)
    val lo = d.lowHz.toDouble()
    val hi = d.highHz.toDouble()
    val totalSec = contour.size.toFloat() / Pitch.POINTS_PER_SEC
    // Tap the graph: play from 5 s before to 5 s after that point, with a moving playhead.
    val player = remember(clip) { clip?.let { runCatching { MediaPlayer().apply { setDataSource(it); prepare() } }.getOrNull() } }
    DisposableEffect(player) { onDispose { player?.release() } }
    var window by remember(clip) { mutableStateOf<Pair<Float, Float>?>(null) }
    var head by remember(clip) { mutableFloatStateOf(-1f) }
    LaunchedEffect(window) {
        val (from, to) = window ?: return@LaunchedEffect
        val p = player ?: return@LaunchedEffect
        p.seekTo((from * 1000).toInt())
        p.start()
        while (p.isPlaying && p.currentPosition < to * 1000) {
            head = p.currentPosition / 1000f
            delay(40)
        }
        if (p.isPlaying) p.pause()
        head = -1f
        window = null
    }
    val playing = c.secondary
    Column {
        Canvas(
            Modifier.fillMaxWidth().height(160.dp).pointerInput(player) {
                if (player == null) return@pointerInput
                detectTapGestures { o ->
                    val t = o.x / size.width * totalSec
                    window = (t - 5f).coerceAtLeast(0f) to (t + 5f).coerceAtMost(totalSec)
                }
            },
        ) {
            val pad = 8.dp.toPx()
            val h = size.height - 2 * pad
            val dx = size.width / d.contour.size
            fun y(hz: Float) = pad + (h * (1 - (ln(hz.coerceIn(d.lowHz, d.highHz) / lo) / ln(hi / lo)))).toFloat()
            monotone.forEach { (s, e) ->
                drawRect(shade, Offset(s * Pitch.POINTS_PER_SEC * dx, 0f), Size((e - s) * Pitch.POINTS_PER_SEC * dx, size.height))
            }
            drawLine(guide, Offset(0f, y(d.medianHz)), Offset(size.width, y(d.medianHz)), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())))
            // One path per phrase; gaps of up to 0.3 s (short unvoiced consonants) are bridged.
            val path = Path()
            var last = -100
            d.contour.forEachIndexed { i, hz ->
                if (hz <= 0f) return@forEachIndexed
                if (i - last > 3) path.moveTo(i * dx, y(hz)) else path.lineTo(i * dx, y(hz))
                last = i
            }
            drawPath(path, line, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            window?.let { (a, b) ->
                val sx = size.width / totalSec
                drawRect(playing.copy(alpha = 0.12f), Offset(a * sx, 0f), Size((b - a) * sx, size.height))
                if (head >= 0f) drawLine(playing, Offset(head * sx, 0f), Offset(head * sx, size.height), 2.dp.toPx())
            }
        }
        Text(
            modifier = Modifier.padding(top = 8.dp),
            text = "Your range %.1f semitones (%.0f–%.0f Hz), middle %.0f Hz (dashed), over %d s. The graph spans an octave.".format(
                d.semitones, d.spanLowHz, d.spanHighHz, d.medianHz, contour.size / Pitch.POINTS_PER_SEC,
            ) + (if (monotone.isEmpty()) " No long monotone stretches." else " Shaded: ${monotone.size} monotone stretch(es).") +
                (if (player != null) " Tap the graph to hear 5 s either side." else ""),
            style = MaterialTheme.typography.bodyMedium,
            color = c.onSurfaceVariant,
        )
    }
}

/** Bars of the weekly average score with the value above each bar and the week's start date below. */
@Composable
fun WeeklyChart(weeks: List<WeekStat>) {
    val max = weeks.mapNotNull { it.avgTotal }.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    val bar = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val fmt = DateTimeFormatter.ofPattern("d/M")
    Column {
        Row(Modifier.fillMaxWidth()) {
            weeks.forEach { w ->
                Text(
                    w.avgTotal?.let { "%.0f".format(it) } ?: "",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Canvas(Modifier.fillMaxWidth().height(120.dp).padding(vertical = 4.dp)) {
            val slot = size.width / weeks.size
            weeks.forEachIndexed { i, w ->
                val h = ((w.avgTotal ?: 0.0) / max * size.height).toFloat().coerceAtLeast(4.dp.toPx())
                drawRoundRect(
                    if (w.avgTotal == null) empty else bar,
                    Offset(i * slot + slot * 0.22f, size.height - h),
                    Size(slot * 0.56f, h),
                    CornerRadius(slot * 0.14f),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            weeks.forEach { w ->
                Text(
                    w.weekStart.format(fmt),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/** What the pitch graph shows, what a semitone is, and what a good range looks like. */
@Composable
fun PitchHelp(onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    @Composable
    fun Part(title: String, body: String) {
        Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.primary)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("The pitch graph") },
        text = {
            Column(
                Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
            ) {
                Part(
                    "How it's made",
                    "Your phone measures how fast your vocal cords vibrate, 10 times a second, straight from the recording (no Gemini). " +
                        "The line is that pitch over the minute. Gaps are pauses and sounds like s, t or f that have no pitch. " +
                        "The dashed line is your middle pitch. The graph always spans an octave, so a small wobble looks small.",
                )
                Part(
                    "Semitones",
                    "A semitone is one step on a piano, and 12 semitones make an octave. Pitch is measured in semitones rather than Hz " +
                        "because the ear hears ratios: a 10 Hz rise is big for a deep voice and small for a high one, but 2 semitones sound the same on both.",
                )
                Part(
                    "Your range",
                    "The spread between your low and high pitch, ignoring the lowest and highest 5% of moments. " +
                        "Shaded stretches are 3 seconds or more where your pitch moved less than about 1 semitone.",
                )
                Part(
                    "What's good",
                    "Your range in semitones:\n" +
                        ScoreBand.entries.reversed().joinToString("\n") { "${it.label}: ${Scales.PITCH.rows[it.ordinal]}" } +
                        "\nRise on the words that matter and fall at the end of a statement. Far beyond 16 semitones can sound sing-song.",
                )
                Text("Tap the graph to hear 5 s either side of any point.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        },
    )
}
