package com.wordalarm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

enum class ScoreBand(val label: String, private val light: Long, private val dark: Long) {
    POOR("Poor", 0xFFC62828, 0xFFFF8A80),
    AVERAGE("Average", 0xFFE65100, 0xFFFFAB66),
    TRAINING("Training", 0xFFB58900, 0xFFFFD54F),
    GOOD("Good", 0xFF2E7D32, 0xFF81C784),
    ELITE("Elite", 0xFF3A5BA9, 0xFFB1C5FF);

    @Composable
    fun color(): Color = Color(if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) dark else light)
}

/**
 * A scored part tiered the way a speaking coach grades it: fixed cut points, not equal shares.
 * [cuts] are the lowest scores of Average, Training, Good and Elite; [meanings] describe Poor..Elite.
 */
class PartScale(val max: Int, val cuts: List<Int>, val meanings: List<String>) {
    fun of(value: Int): ScoreBand = ScoreBand.entries[cuts.count { value >= it }]

    /** "30–35" for [b]. */
    fun range(b: ScoreBand): String {
        val lo = if (b.ordinal == 0) 0 else cuts[b.ordinal - 1]
        val hi = if (b.ordinal == 4) max else cuts[b.ordinal] - 1
        return if (lo == hi) "$lo" else "$lo–$hi"
    }

    /** Text the scoring prompt uses, so Gemini scores on the same scale the app shows. */
    fun rubric(): String = ScoreBand.entries.joinToString("; ") { "${range(it)} ${meanings[it.ordinal].lowercase()}" }
}

/** A measured speaking habit: what it means, the tier table and where a value falls. */
class HabitScale(val name: String, val means: String, val rows: List<String>, val of: (Double) -> ScoreBand)

object Scales {
    val OVERALL = PartScale(
        100, listOf(40, 60, 75, 88), listOf(
            "The basics aren't there yet",
            "Understandable, but the listener works for it",
            "Clear, with habits still to fix",
            "A confident everyday speaker",
            "Polished, ready to present",
        ),
    )
    val USAGE = PartScale(
        40, listOf(16, 24, 30, 36), listOf(
            "Keyword missing or misused; grammar errors block meaning",
            "Keyword used but stiff or slightly off; frequent grammar slips",
            "Keyword correct; a few grammar slips a listener notices",
            "Natural keyword use; rare small slips",
            "Precise, idiomatic use; essentially error-free",
        ),
    )
    val KEYWORDS = PartScale(
        30, listOf(10, 20, 25, 30), listOf(
            "Today's word not said",
            "Only review words said",
            "Today's word said, no review words",
            "Today's word and one review word",
            "Today's word and both review words",
        ),
    )
    val FLUENCY = PartScale(
        20, listOf(8, 12, 15, 18), listOf(
            "Long stalls and restarts; hard to follow",
            "Frequent fillers and mid-phrase pauses",
            "Steady, but fillers or uneven pace stand out",
            "Smooth; pauses fall between ideas, few fillers",
            "Effortless, well paced, lively intonation",
        ),
    )
    val CONFIDENCE = PartScale(
        10, listOf(4, 6, 8, 9), listOf(
            "Quiet and hesitant; sentences trail off",
            "Audible, but hedging and unsteady",
            "Steady most of the time; some endings fade",
            "Firm volume; sentence endings land",
            "Relaxed and commanding throughout",
        ),
    )

    private fun up(vararg cuts: Double): (Double) -> ScoreBand = { v -> ScoreBand.entries[cuts.count { v >= it }] }
    private fun down(vararg cuts: Double): (Double) -> ScoreBand = { v -> ScoreBand.entries[cuts.count { v < it }] }

    val PACE = HabitScale(
        "Pace", "Words per minute over the whole clip, pauses included. Too fast blurs words; too slow loses the listener.",
        listOf("Under 95 or over 210", "95–109 or 196–210", "110–124 or 181–195", "125–134 or 166–180", "135–165"),
    ) { v ->
        when {
            v in 135.0..165.0 -> ScoreBand.ELITE
            v in 125.0..180.0 -> ScoreBand.GOOD
            v in 110.0..195.0 -> ScoreBand.TRAINING
            v in 95.0..210.0 -> ScoreBand.AVERAGE
            else -> ScoreBand.POOR
        }
    }
    val FILLERS = HabitScale(
        "Fillers", "Um, uh, like, you know… per minute. A few are natural; many make you sound unsure.",
        listOf("5 or more a minute", "3.5–5", "2–3.5", "1–2", "Under 1"), down(5.0, 3.5, 2.0, 1.0),
    )
    val PITCH = HabitScale(
        "Pitch range",
        "How far your voice rises and falls, in semitones (a piano key each). A flat voice sounds bored or unsure; " +
            "rising and falling shows which words matter. The graph on each result shades the flat stretches.",
        listOf("Under 3 (monotone)", "3–4.5", "4.5–6", "6–9", "9 or more"), up(3.0, 4.5, 6.0, 9.0),
    )
    val VOICED = HabitScale(
        "Speaking time", "Share of the clip where your voice sounds. The rest is pauses and breath. Too high means no pauses; too low means long gaps.",
        listOf("Under 35% or over 80%", "35–40% or 75–80%", "40–45% or 70–75%", "45–50% or 65–70%", "50–65%"),
    ) { v ->
        when {
            v in 0.50..0.65 -> ScoreBand.ELITE
            v in 0.45..0.70 -> ScoreBand.GOOD
            v in 0.40..0.75 -> ScoreBand.TRAINING
            v in 0.35..0.80 -> ScoreBand.AVERAGE
            else -> ScoreBand.POOR
        }
    }
}
