package com.wordalarm.audio

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/** Local pitch contour and monotone detection for the evening clip (feedback only). Pure. */
object Pitch {
    const val POINTS_PER_SEC = 10
    private const val MIN_HZ = 60.0
    private const val MAX_HZ = 400.0

    /**
     * Pitch in Hz, [POINTS_PER_SEC] values per second, 0 where unvoiced.
     * Normalised autocorrelation on audio decimated to half [rate].
     */
    fun contour(samples: FloatArray, rate: Int): FloatArray {
        val r = rate / 2
        val x = FloatArray(samples.size / 2) { (samples[2 * it] + samples[2 * it + 1]) / 2 }
        val hop = r / POINTS_PER_SEC
        val frame = (r * 0.04).toInt()
        val minLag = (r / MAX_HZ).toInt()
        val maxLag = (r / MIN_HZ).toInt()
        val n = x.size / hop
        val rms = DoubleArray(n) { i -> if (i * hop + frame > x.size) 0.0 else rms(x, i * hop, frame) }
        // The mic has no auto gain, so speech level varies a lot by phone: gate relative to this clip's loud frames.
        val gate = maxOf(MIN_RMS, 0.1 * (rms.sorted().getOrNull((n * 0.95).toInt()) ?: 0.0))
        return dropJumps(
            FloatArray(n) { i ->
                val start = i * hop
                if (start + frame + maxLag > x.size || rms[i] < gate) 0f else pitchAt(x, start, frame, minLag, maxLag, r)
            },
        )
    }

    /**
     * Unvoices points more than [maxSemitones] from the median of voiced points within [windowSec]
     * either side. Speech glides; a point an octave off its neighbourhood is a tracking error.
     */
    fun dropJumps(contour: FloatArray, maxSemitones: Double = 9.0, windowSec: Double = 1.0): FloatArray {
        val w = (windowSec * POINTS_PER_SEC).toInt()
        return FloatArray(contour.size) { i ->
            val v = contour[i]
            if (v <= 0f) return@FloatArray 0f
            val near = (maxOf(0, i - w)..minOf(contour.size - 1, i + w)).map { contour[it] }.filter { it > 0f }.sorted()
            val med = near[near.size / 2]
            if (abs(12 * ln(v.toDouble() / med) / ln(2.0)) > maxSemitones) 0f else v
        }
    }

    private const val OCTAVE_COST = 0.01

    /** Below this a frame is silence on any phone. */
    private const val MIN_RMS = 0.0005

    private fun rms(x: FloatArray, start: Int, frame: Int): Double {
        var mean = 0.0
        for (i in start until start + frame) mean += x[i]
        mean /= frame
        var energy = 0.0
        for (i in start until start + frame) energy += (x[i] - mean) * (x[i] - mean)
        return sqrt(energy / frame)
    }

    private fun pitchAt(x: FloatArray, start: Int, frame: Int, minLag: Int, maxLag: Int, rate: Int): Float {
        var mean = 0.0
        for (i in start until start + frame) mean += x[i]
        mean /= frame
        val corr = DoubleArray(maxLag + 1)
        for (lag in minLag..maxLag) {
            var xy = 0.0; var xx = 0.0; var yy = 0.0
            for (i in start until start + frame) {
                val a = x[i] - mean; val b = x[i + lag] - mean
                xy += a * b; xx += a * a; yy += b * b
            }
            corr[lag] = if (xx > 0 && yy > 0) xy / sqrt(xx * yy) else 0.0
        }
        // Only real peaks inside the range count: a slope at the edge is rumble, not a pitch at 60 or 400 Hz.
        val peaks = (minLag + 1 until maxLag).filter { corr[it] >= corr[it - 1] && corr[it] >= corr[it + 1] }
        if ((peaks.maxOfOrNull { corr[it] } ?: return 0f) < 0.6) return 0f // not periodic: unvoiced
        // Strongest peak, with Praat's small octave cost favouring shorter lags (higher pitch) between near-ties.
        // The old "shortest peak within 90%" rule took vowel resonances at 1/2 or 1/3 of the period: 2-3x the real pitch.
        val lag = peaks.maxBy { corr[it] - OCTAVE_COST * ln(it.toDouble() / minLag) / ln(2.0) }
        return (rate.toDouble() / lag).toFloat()
    }

    /** A contour cleaned for drawing, and the range to draw it in. */
    /**
     * [lowHz]..[highHz] is the drawing range (at least an octave); [spanLowHz]..[spanHighHz] is the
     * speaker's real 5th-95th percentile range, which [semitones] measures.
     */
    data class Display(
        val contour: FloatArray, val lowHz: Float, val highHz: Float, val medianHz: Float,
        val spanLowHz: Float, val spanHighHz: Float,
    ) {
        val semitones: Double get() = 12 * ln(spanHighHz.toDouble() / spanLowHz) / ln(2.0)
    }

    /**
     * Cleans [contour] for display: a 5-point median filter over voiced points drops octave
     * jumps and stray detections, and the range is the 5th-95th percentile, so one outlier no longer
     * squashes the rest of the line. The drawing range is at least an octave, so a 2-semitone wobble
     * looks as small as it sounds instead of filling the graph. Null if too little voice.
     */
    fun display(contour: FloatArray): Display? {
        val smooth = FloatArray(contour.size) { i ->
            if (contour[i] <= 0f) 0f
            else {
                val w = (maxOf(0, i - 2)..minOf(contour.size - 1, i + 2)).map { contour[it] }.filter { it > 0f }.sorted()
                if (w.size < 3) 0f else w[w.size / 2]
            }
        }
        val voiced = smooth.filter { it > 0f }.sorted()
        if (voiced.size < 5) return null
        fun pct(p: Double) = voiced[((voiced.size - 1) * p).toInt()]
        val med = pct(0.5)
        val spanLo = pct(0.05)
        val spanHi = pct(0.95)
        var lo = spanLo
        var hi = spanHi
        if (hi / lo < 2f) { // widen around the median to at least an octave
            lo = minOf(lo, med / 1.414f)
            hi = maxOf(hi, med * 1.414f)
        }
        return Display(smooth, lo, hi, med, spanLo, spanHi)
    }

    /**
     * Monotone stretches as (start sec, end sec): runs of at least [minSec] one-second blocks
     * that are mostly voiced and whose pitch varies less than [maxSemitones] (standard deviation).
     */
    fun monotone(contour: FloatArray, minSec: Int = 3, maxSemitones: Double = 1.0): List<Pair<Int, Int>> {
        val blocks = contour.size / POINTS_PER_SEC
        val flat = BooleanArray(blocks) { b ->
            val voiced = (b * POINTS_PER_SEC until (b + 1) * POINTS_PER_SEC).map { contour[it] }.filter { it > 0 }
            if (voiced.size < POINTS_PER_SEC * 0.4) {
                false
            } else {
                val semis = voiced.map { 12 * ln(it.toDouble()) / ln(2.0) }
                val m = semis.average()
                sqrt(semis.sumOf { (it - m) * (it - m) } / semis.size) < maxSemitones
            }
        }
        val out = mutableListOf<Pair<Int, Int>>()
        var b = 0
        while (b < blocks) {
            if (!flat[b]) { b++; continue }
            val s = b
            while (b < blocks && flat[b]) b++
            if (b - s >= minSec) out += s to b
        }
        return out
    }
}
