package com.wordalarm.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Score guidance bands as a share of a part's maximum. On the 40-point usage part they are
 * 0–10 poor, 10–20 average, 20–30 training, 30–35 good, 35+ elite; other parts scale the same.
 */
enum class ScoreBand(val label: String, val from: Float, val upTo: Float, private val light: Long, private val dark: Long) {
    POOR("Poor", 0f, 0.25f, 0xFFC62828, 0xFFFF8A80),
    AVERAGE("Average", 0.25f, 0.5f, 0xFFE65100, 0xFFFFAB66),
    TRAINING("Training", 0.5f, 0.75f, 0xFFB58900, 0xFFFFD54F),
    GOOD("Good", 0.75f, 0.875f, 0xFF2E7D32, 0xFF81C784),
    ELITE("Elite", 0.875f, 1f, 0xFF3A5BA9, 0xFFB1C5FF);

    @Composable
    fun color(): Color = Color(if (isSystemInDarkTheme()) dark else light)

    companion object {
        fun of(value: Int, max: Int): ScoreBand {
            val f = if (max <= 0) 0f else value.toFloat() / max
            return entries.last { f >= it.from }
        }
    }
}
