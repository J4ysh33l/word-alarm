package com.wordalarm.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** Local pitch contour and monotone detection for the evening clip (feedback only). Pure. */
object Pitch {
    const val POINTS_PER_SEC = 10

    /**
     * Pitch in Hz, [POINTS_PER_SEC] values per second, 0 where unvoiced.
     *
     * Boersma's (1993) autocorrelation method as in Praat: per 10 ms frame, peaks of the windowed
     * autocorrelation divided by the window's own autocorrelation are pitch candidates, and a Viterbi
     * path through them (costs for octave jumps and voicing changes) picks one per frame, so a single
     * frame can't jump to a formant or a stray noise. Two passes, after De Looze & Hirst (2008): the
     * first over 60-500 Hz finds this speaker's median pitch, the second only looks from 9 semitones
     * below it to 10 above, so a man's voice can't read at 350 Hz or a woman's at half her pitch.
     * (Hirst uses 0.75 x Q1 .. 1.5 x Q3, but noisy frames can push Q3 up an octave; the median holds.)
     */
    fun contour(samples: FloatArray, rate: Int): FloatArray {
        val (d, r) = downsample(samples, rate)
        val x = removeHum(d, r)
        val points = (samples.size.toLong() * POINTS_PER_SEC / rate).toInt()
        val wide = track(x, r, 60.0, 500.0)
        val first = wide.filter { it > 0f }.sorted()
        val f0 = if (first.size < 20) wide else {
            val median = first[first.size / 2].toDouble()
            track(x, r, maxOf(50.0, 0.6 * median), 1.8 * median)
        }
        // A point is the median of its ten 10 ms frames when at least half of them are voiced.
        val per = FRAMES_PER_SEC / POINTS_PER_SEC
        return FloatArray(points) { i ->
            val v = (i * per until minOf(f0.size, (i + 1) * per)).map { f0[it] }.filter { it > 0f }.sorted()
            if (v.size * 2 < per) 0f else v[v.size / 2]
        }
    }

    private const val FRAMES_PER_SEC = 100
    // Praat's defaults for Sound: To Pitch (ac), except voicing: at Praat's 0.45, breath and whisper
    // noise ringing in the vocal tract passed as 300-500 Hz pitch. The transition costs are per 10 ms frame.
    private const val VOICING_THRESHOLD = 0.6
    private const val SILENCE_THRESHOLD = 0.03
    private const val OCTAVE_COST = 0.01
    private const val OCTAVE_JUMP_COST = 0.35
    private const val VOICED_UNVOICED_COST = 0.14
    private const val MAX_CANDIDATES = 15

    /** Low-passes and decimates to about 8 kHz: plenty for pitch, and 2-6x less work than 16 or 48 kHz. */
    private fun downsample(samples: FloatArray, rate: Int): Pair<FloatArray, Int> {
        val factor = maxOf(1, rate / 8000)
        if (factor == 1) return samples to rate
        val cut = 0.4 * rate / factor
        val y = lowPass(lowPass(samples, rate, cut), rate, cut)
        return FloatArray(y.size / factor) { y[it * factor] } to rate / factor
    }

    /** 2nd-order Butterworth low-pass (RBJ cookbook biquad). */
    private fun lowPass(x: FloatArray, rate: Int, hz: Double): FloatArray {
        val w = 2 * PI * hz / rate
        val alpha = sin(w) / sqrt(2.0)
        return biquad(x, (1 - cos(w)) / 2, 1 - cos(w), (1 - cos(w)) / 2, 1 + alpha, -2 * cos(w), 1 - alpha)
    }

    private fun biquad(x: FloatArray, b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double): FloatArray {
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        return FloatArray(x.size) { i ->
            val y = (b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0
            x2 = x1; x1 = x[i].toDouble(); y2 = y1; y1 = y
            y.toFloat()
        }
    }

    /**
     * Notches out steady background tones (a fan or appliance whine, mains hum): spectral lines that stand
     * 13 dB over their surroundings ±10 Hz in every quarter of the clip. Otherwise they read as pitch in
     * every pause; a ~350 Hz whine is what turned one 125 Hz voice into "119-348 Hz". A voice glides, so
     * its harmonics smear over minutes and never form such a line. Short clips can't tell, so are left alone.
     */
    private fun removeHum(x: FloatArray, rate: Int): FloatArray {
        val n = 4096 // ~2 Hz bins at 8 kHz
        val quarter = x.size / 4
        if (quarter < 2 * n) return x
        val hann = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        val lo = (40.0 * n / rate).toInt()
        val hi = (1200.0 * n / rate).toInt()
        val lineIn = Array(4) { q ->
            val power = DoubleArray(n / 2)
            val re = DoubleArray(n); val im = DoubleArray(n)
            var start = q * quarter
            while (start + n <= (q + 1) * quarter) {
                for (i in 0 until n) { re[i] = x[start + i] * hann[i]; im[i] = 0.0 }
                fft(re, im)
                for (k in power.indices) power[k] += re[k] * re[k] + im[k] * im[k]
                start += n / 2
            }
            BooleanArray(n / 2) { k ->
                k in lo..hi && power[k] >= power[k - 1] && power[k] >= power[k + 1] &&
                    power[k] > 20 * maxOf(power[k - 5], power[k + 5])
            }
        }
        // A line in every quarter, allowing a fan's slight drift of a bin or two.
        val lines = (lo..hi).filter { k -> lineIn[0][k] && (1..3).all { q -> (k - 2..k + 2).any { lineIn[q][it] } } }
        var y = x
        for (k in lines.take(12)) {
            val w = 2 * PI * k / n
            val alpha = sin(w) / (2 * (k.toDouble() * rate / n) / 8.0) // 8 Hz wide at any frequency
            y = biquad(y, 1.0, -2 * cos(w), 1.0, 1 + alpha, -2 * cos(w), 1 - alpha)
        }
        return y
    }

    /** In-place radix-2 FFT; the size must be a power of two. */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            for (i in 0 until n step len) for (k in 0 until len / 2) {
                val c = cos(ang * k); val s = sin(ang * k)
                val a = i + k; val b = a + len / 2
                val tr = re[b] * c - im[b] * s; val ti = re[b] * s + im[b] * c
                re[b] = re[a] - tr; im[b] = im[a] - ti
                re[a] += tr; im[a] += ti
            }
            len = len shl 1
        }
    }

    /** Pitch per 10 ms frame (0 = unvoiced) between [floor] and [ceiling] Hz. */
    private fun track(x: FloatArray, rate: Int, floor: Double, ceiling: Double): FloatArray {
        val hop = rate / FRAMES_PER_SEC
        val win = (3 * rate / floor).toInt() // three periods of the lowest pitch
        val minLag = maxOf(2, (rate / ceiling).toInt())
        val maxLag = minOf(win / 2, (rate / floor).toInt() + 1)
        val n = maxOf(0, (x.size - win) / hop + 1)
        val hann = DoubleArray(win) { 0.5 - 0.5 * cos(2 * PI * (it + 0.5) / win) }
        // The window's own normalised autocorrelation, which each frame's is divided by (Boersma 1993).
        val rw = DoubleArray(maxLag + 2) { lag -> (0 until win - lag).sumOf { hann[it] * hann[it + lag] } }
            .let { a -> DoubleArray(a.size) { a[it] / a[0] } }
        val peak = DoubleArray(n) { f -> (f * hop until f * hop + win).maxOf { abs(x[it].toDouble()) } }
        val global = maxOf(1e-9, peak.maxOrNull() ?: 0.0)
        val frame = DoubleArray(win)
        val r = DoubleArray(maxLag + 2)
        // Per frame: candidate pitches (index 0 = unvoiced, 0 Hz) and their strengths.
        val hz = arrayOfNulls<DoubleArray>(n)
        val strength = arrayOfNulls<DoubleArray>(n)
        for (f in 0 until n) {
            val start = f * hop
            var mean = 0.0
            for (i in 0 until win) mean += x[start + i]
            mean /= win
            for (i in 0 until win) frame[i] = (x[start + i] - mean) * hann[i]
            for (lag in 0..maxLag + 1) {
                var s = 0.0
                for (i in 0 until win - lag) s += frame[i] * frame[i + lag]
                r[lag] = s
            }
            val cands = mutableListOf<Pair<Double, Double>>()
            if (r[0] > 0) {
                val r0 = r[0]
                for (lag in 0..maxLag + 1) r[lag] = r[lag] / r0 / rw[lag]
                for (lag in minLag..maxLag) {
                    if (r[lag] < 0.5 * VOICING_THRESHOLD || r[lag] < r[lag - 1] || r[lag] < r[lag + 1]) continue
                    // Parabolic interpolation of the peak's position and height.
                    val d = r[lag - 1] - 2 * r[lag] + r[lag + 1]
                    val off = if (d < 0) 0.5 * (r[lag - 1] - r[lag + 1]) / d else 0.0
                    val height = minOf(1.0, r[lag] - 0.25 * (r[lag - 1] - r[lag + 1]) * off)
                    val pitch = rate / (lag + off)
                    if (pitch < floor || pitch > ceiling) continue
                    // Praat: R - OctaveCost * log2(floor * lag), slightly favouring the higher of near-equal peaks.
                    cands += pitch to height + OCTAVE_COST * ln(pitch / floor) / ln(2.0)
                }
            }
            val best = cands.sortedByDescending { it.second }.take(MAX_CANDIDATES)
            val unvoiced = VOICING_THRESHOLD +
                maxOf(0.0, 2 - (peak[f] / global) / (SILENCE_THRESHOLD / (1 + VOICING_THRESHOLD)))
            hz[f] = DoubleArray(best.size + 1) { if (it == 0) 0.0 else best[it - 1].first }
            strength[f] = DoubleArray(best.size + 1) { if (it == 0) unvoiced else best[it - 1].second }
        }
        return viterbi(hz.requireNoNulls(), strength.requireNoNulls())
    }

    /** The path through the candidates with the highest total strength minus transition costs. */
    private fun viterbi(hz: Array<DoubleArray>, strength: Array<DoubleArray>): FloatArray {
        val n = hz.size
        if (n == 0) return FloatArray(0)
        var score = strength[0].copyOf()
        val back = Array(n) { IntArray(hz[it].size) }
        for (f in 1 until n) {
            val h = hz[f]; val ph = hz[f - 1]
            score = DoubleArray(h.size) { j ->
                var best = Double.NEGATIVE_INFINITY
                for (k in ph.indices) {
                    val cost = when {
                        h[j] == 0.0 && ph[k] == 0.0 -> 0.0
                        h[j] == 0.0 || ph[k] == 0.0 -> VOICED_UNVOICED_COST
                        else -> OCTAVE_JUMP_COST * abs(ln(h[j] / ph[k])) / ln(2.0)
                    }
                    if (score[k] - cost > best) { best = score[k] - cost; back[f][j] = k }
                }
                best + strength[f][j]
            }
        }
        val out = FloatArray(n)
        var j = score.indices.maxBy { score[it] }
        for (f in n - 1 downTo 0) {
            out[f] = hz[f][j].toFloat()
            j = back[f][j]
        }
        return out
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
