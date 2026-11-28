package com.wordalarm.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Big round record/stop button; while recording it breathes with the mic level. */
@Composable
fun RecordButton(recording: Boolean, level: Float, onClick: () -> Unit, label: String, size: Dp = 104.dp, enabled: Boolean = true) {
    val c = MaterialTheme.colorScheme
    val lvl = if (recording) loudness(level) else 0f
    val halo by animateFloatAsState(1f + lvl * 0.45f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "halo")
    val press by animateFloatAsState(if (recording) 0.92f else 1f, spring(Spring.DampingRatioMediumBouncy), label = "press")
    val tint = if (recording) c.error else c.primary
    Box(Modifier.size(size * 1.5f), contentAlignment = Alignment.Center) {
        if (recording) Box(Modifier.size(size).scale(halo).background(tint.copy(alpha = 0.18f), CircleShape))
        FilledIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(size).scale(press),
            shape = if (recording) MaterialTheme.shapes.large else CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = tint,
                contentColor = if (recording) c.onError else c.onPrimary,
            ),
        ) { Icon(if (recording) AppIcons.Stop else AppIcons.Mic, label, Modifier.size(size * 0.4f)) }
    }
}

/**
 * Mic peak (0..1, linear) to a 0..1 display value on a -40..-6 dB scale. Normal speech peaks
 * sit around -30..-10 dB, so this range fills most of the bar height.
 */
fun loudness(peak: Float): Float =
    if (peak <= 0f) 0f else ((20 * kotlin.math.log10(peak) + 40f) / 34f).coerceIn(0f, 1f)

/** Rolling bar waveform of the recent mic levels. */
@Composable
fun LevelWave(level: Float, active: Boolean, modifier: Modifier = Modifier, bars: Int = 48) {
    val levels = remember { mutableStateListOf<Float>() }
    LaunchedEffect(level, active) {
        if (!active) return@LaunchedEffect
        levels.add(loudness(level))
        if (levels.size > bars) levels.removeAt(0)
    }
    LaunchedEffect(active) { if (active) levels.clear() }
    val color = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(96.dp)) {
        val slot = size.width / bars
        val w = slot * 0.55f
        for (i in 0 until bars) {
            val v = levels.getOrNull(i - (bars - levels.size)) ?: 0f
            val h = (v * size.height).coerceAtLeast(w)
            drawRoundRect(
                if (levels.isEmpty() || i < bars - levels.size) rest else color,
                Offset(i * slot + (slot - w) / 2, (size.height - h) / 2),
                Size(w, h),
                CornerRadius(w / 2),
            )
        }
    }
}
