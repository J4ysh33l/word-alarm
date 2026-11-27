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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wordalarm.audio.Pitch
import com.wordalarm.data.WeekStat
import java.time.format.DateTimeFormatter
import kotlin.math.ln

/** Pitch contour over time (log scale), with monotone stretches shaded. */
@Composable
fun PitchGraph(contour: FloatArray, monotone: List<Pair<Int, Int>>) {
    val voiced = contour.filter { it > 0 }
    if (voiced.size < 5) {
        Text("Not enough voiced speech to draw a pitch graph.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val lo = voiced.min().toDouble()
    val hi = maxOf(voiced.max().toDouble(), lo * 1.5)
    val line = MaterialTheme.colorScheme.primary
    val shade = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
    Column {
        Canvas(Modifier.fillMaxWidth().height(160.dp)) {
            val dx = size.width / contour.size
            fun y(hz: Float) = (size.height * (1 - (ln(hz / lo) / ln(hi / lo)))).toFloat()
            monotone.forEach { (s, e) ->
                val x0 = s * Pitch.POINTS_PER_SEC * dx
                drawRect(shade, Offset(x0, 0f), Size((e - s) * Pitch.POINTS_PER_SEC * dx, size.height))
            }
            for (i in 1 until contour.size) {
                val a = contour[i - 1]; val b = contour[i]
                if (a > 0 && b > 0) drawLine(line, Offset((i - 1) * dx, y(a)), Offset(i * dx, y(b)), strokeWidth = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                else if (b > 0) drawCircle(line, 1.5.dp.toPx(), Offset(i * dx, y(b)))
            }
        }
        Text(
            modifier = Modifier.padding(top = 8.dp),
            text = "%.0f–%.0f Hz over %d s".format(lo, hi, contour.size / Pitch.POINTS_PER_SEC) +
                if (monotone.isEmpty()) ". No long monotone stretches." else ". Shaded: monotone stretches (${monotone.size}).",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Bars of the weekly average score, with words per week underneath. */
@Composable
fun WeeklyChart(weeks: List<WeekStat>) {
    val max = weeks.mapNotNull { it.avgTotal }.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    val bar = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.outlineVariant
    Column {
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            val slot = size.width / weeks.size
            weeks.forEachIndexed { i, w ->
                val h = ((w.avgTotal ?: 0.0) / max * size.height).toFloat().coerceAtLeast(2f)
                drawRoundRect(
                    if (w.avgTotal == null) empty else bar,
                    Offset(i * slot + slot * 0.2f, size.height - h),
                    Size(slot * 0.6f, h),
                    androidx.compose.ui.geometry.CornerRadius(slot * 0.15f),
                )
            }
        }
        val fmt = DateTimeFormatter.ofPattern("d MMM")
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            weeks.forEach { w ->
                Text(
                    "${w.weekStart.format(fmt)}\n${w.avgTotal?.let { "%.0f".format(it) } ?: "–"} pts\n${w.words} w",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
