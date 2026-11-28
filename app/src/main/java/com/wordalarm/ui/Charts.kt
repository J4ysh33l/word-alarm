package com.wordalarm.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
fun PitchGraph(contour: FloatArray, monotone: List<Pair<Int, Int>>) {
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
    Column {
        Canvas(Modifier.fillMaxWidth().height(160.dp)) {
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
        }
        Text(
            modifier = Modifier.padding(top = 8.dp),
            text = "Typical range %.0f–%.0f Hz, middle %.0f Hz (dashed), over %d s.".format(
                d.lowHz, d.highHz, d.medianHz, contour.size / Pitch.POINTS_PER_SEC,
            ) + if (monotone.isEmpty()) " No long monotone stretches." else " Shaded: ${monotone.size} monotone stretch(es).",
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
