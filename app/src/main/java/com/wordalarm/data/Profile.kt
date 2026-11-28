package com.wordalarm.data

import com.wordalarm.audio.Pitch
import java.time.LocalDate
import kotlin.math.ln

/** Measured speaking habits of one evening clip, computed on the phone from the transcript and pitch. */
data class ClipMetrics(
    val day: LocalDate,
    val seconds: Int,
    val words: Int,
    /** Words per minute over the whole clip. */
    val wpm: Int,
    val fillers: Int,
    val fillersPerMin: Double,
    /** Share of the clip with voiced speech (the rest is pauses and unvoiced sounds), 0..1. */
    val voicedShare: Double,
    /** Typical pitch range in semitones (5th-95th percentile); under ~4 sounds flat. */
    val pitchRangeSemitones: Double,
    val monotoneSeconds: Int,
    val usage: Int?, val fluency: Int?, val confidence: Int?, val base: Int?,
)

/** Averages of [ClipMetrics] over a period. */
data class ProfileSummary(
    val sessions: Int,
    val wpm: Double,
    val fillersPerMin: Double,
    val voicedShare: Double,
    val pitchRangeSemitones: Double,
    val fluency: Double?,
    val confidence: Double?,
    val usage: Double?,
    val base: Double?,
)

object Profile {
    private val FILLER_WORDS = setOf("um", "umm", "uh", "uhh", "er", "erm", "ah", "hmm", "like", "basically", "actually", "literally")
    private val FILLER_PHRASES = listOf("you know", "i mean", "sort of", "kind of")

    /** Filler words and phrases in [transcript]. "like" counts every time; it is a rough habit gauge, not grammar. */
    fun fillerCount(transcript: String): Int {
        val t = transcript.lowercase()
        val words = Regex("[a-z']+").findAll(t).map { it.value }.toList()
        return words.count { it in FILLER_WORDS } + FILLER_PHRASES.sumOf { p -> Regex("\\b$p\\b").findAll(t).count() }
    }

    fun metrics(day: LocalDate, transcript: String, pitch: FloatArray, monotone: List<Pair<Int, Int>>,
                usage: Int? = null, fluency: Int? = null, confidence: Int? = null, base: Int? = null): ClipMetrics {
        val seconds = (pitch.size / Pitch.POINTS_PER_SEC).coerceAtLeast(1)
        val words = Regex("[A-Za-z']+").findAll(transcript).count()
        val fillers = fillerCount(transcript)
        val d = Pitch.display(pitch)
        val range = if (d == null) 0.0 else 12 * ln(d.highHz.toDouble() / d.lowHz) / ln(2.0)
        return ClipMetrics(
            day = day,
            seconds = seconds,
            words = words,
            wpm = (words * 60.0 / seconds).toInt(),
            fillers = fillers,
            fillersPerMin = fillers * 60.0 / seconds,
            voicedShare = if (pitch.isEmpty()) 0.0 else pitch.count { it > 0f }.toDouble() / pitch.size,
            pitchRangeSemitones = range,
            monotoneSeconds = monotone.sumOf { it.second - it.first },
            usage = usage, fluency = fluency, confidence = confidence, base = base,
        )
    }

    fun of(s: Session): ClipMetrics? {
        val t = s.transcript ?: return null
        return metrics(s.day, t, s.pitch, s.monotone, s.usage, s.fluency, s.confidence, s.base)
    }

    fun summary(list: List<ClipMetrics>): ProfileSummary? {
        if (list.isEmpty()) return null
        fun avg(f: (ClipMetrics) -> Int?) = list.mapNotNull(f).takeIf { it.isNotEmpty() }?.average()
        return ProfileSummary(
            sessions = list.size,
            wpm = list.map { it.wpm }.average(),
            fillersPerMin = list.map { it.fillersPerMin }.average(),
            voicedShare = list.map { it.voicedShare }.average(),
            pitchRangeSemitones = list.map { it.pitchRangeSemitones }.average(),
            fluency = avg { it.fluency }, confidence = avg { it.confidence }, usage = avg { it.usage }, base = avg { it.base },
        )
    }
}
