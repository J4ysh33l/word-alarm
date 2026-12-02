package com.wordalarm.audio

import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Test-only speech-like audio with a known pitch: a glottal pulse train (Rosenberg) with jitter and shimmer,
 * shaped by vowel formants that change every syllable, high-passed like a phone mic (weak or missing
 * fundamental), with fricative noise and pauses between syllables, background noise and a quiet level.
 */
class SyntheticSpeech(
    val rate: Int,
    seconds: Double,
    /** True F0 in Hz at time t (s). */
    val f0: (Double) -> Double,
    seed: Long = 1,
    highPassHz: Double = 250.0,
    /** Background noise, dB below the speech RMS. */
    snrDb: Double = 40.0,
    /** If set, the background noise rings at this frequency (room or fan resonance, 100 Hz wide) instead of being white. */
    noiseHz: Double = 0.0,
    /** If set, a steady hum at this frequency (fan, mains), [humDb] below the speech RMS. */
    humHz: Double = 0.0,
    humDb: Double = 20.0,
    gain: Double = 0.15,
    syllableSec: Double = 0.3,
    pauseEvery: Int = 6,
    /** Ends each phrase with 0.25 s of creak (vocal fry): sparse irregular pulses with no clear pitch. */
    creak: Boolean = false,
    /** Harmonics-to-noise ratio of the voice in dB: about 20 is a clear voice, 5-10 breathy. */
    hnrDb: Double = 30.0,
    /** Period jitter (standard deviation, fraction). */
    jitter: Double = 0.01,
) {
    val samples = FloatArray((seconds * rate).toInt())
    /** True when the sample is voiced. */
    val voiced = BooleanArray(samples.size)
    /** True where the voice is creaky: no defined pitch, so tests only check nothing is read high there. */
    val creaky = BooleanArray(samples.size)

    init {
        val rnd = Random(seed)
        // Peterson & Barney style formants: i, u, a, eh, aw, er, ae.
        val vowels = listOf(
            doubleArrayOf(270.0, 2290.0, 3010.0), doubleArrayOf(300.0, 870.0, 2240.0), doubleArrayOf(730.0, 1090.0, 2440.0),
            doubleArrayOf(530.0, 1840.0, 2480.0), doubleArrayOf(570.0, 840.0, 2410.0), doubleArrayOf(490.0, 1350.0, 1690.0),
            doubleArrayOf(660.0, 1720.0, 2410.0),
        )
        // Lay out syllables: voiced vowel, then a fricative or a short gap; every few syllables a pause.
        val src = DoubleArray(samples.size)
        val vowelAt = IntArray(samples.size) { -1 }
        var t = 0.1
        var syl = 0
        while (t < seconds) {
            val len = syllableSec * (0.7 + 0.6 * rnd.nextDouble())
            val v = rnd.nextInt(vowels.size)
            val a = (t * rate).toInt()
            val b = minOf(samples.size, ((t + len) * rate).toInt())
            // Glottal pulses: one Rosenberg pulse per period, its length from the true F0 at its start.
            var p = a.toDouble()
            while (p < b) {
                val hz = f0(p / rate) * (1 + jitter * rnd.nextGaussian())
                val period = rate / hz
                val amp = 1 + 0.05 * rnd.nextGaussian() // shimmer
                val open = 0.4 * period
                val close = 0.16 * period
                var k = 0
                while (k < open + close && p + k < b) {
                    // Flow derivative (what radiates from the lips): smooth rise, sharp close.
                    val g = if (k < open) 0.5 * (1 - cos(PI * k / open)) else cos(PI / 2 * (k - open) / close)
                    src[(p + k).toInt()] += amp * g
                    k++
                }
                p += period
            }
            for (i in a until b) { voiced[i] = true; vowelAt[i] = v }
            t += len
            syl++
            if (creak && syl % pauseEvery == 0) {
                val e = minOf(samples.size, b + rate / 4)
                var q = b + rate / 100
                while (q < e) {
                    val open = rate / 400 // short sharp pulses
                    for (k in 0 until open + open / 2) if (q + k < e) src[q + k] += 0.8 * (if (k < open) 0.5 * (1 - cos(PI * k / open)) else cos(PI * (k - open) / open))
                    q += (rate / (30 + 40 * rnd.nextDouble())).toInt()
                }
                for (i in b until e) { vowelAt[i] = v; creaky[i] = true }
                t += 0.25
            }
            val gap = when {
                syl % pauseEvery == 0 -> 0.4 + 0.3 * rnd.nextDouble()
                rnd.nextBoolean() -> 0.08 // fricative
                else -> 0.04
            }
            t += gap
        }
        // Lip radiation (first difference), plus aspiration noise at the given HNR, then formants per vowel.
        val rad = DoubleArray(src.size) { if (it == 0) 0.0 else src[it] - src[it - 1] }
        val radRms = sqrt(rad.indices.filter { voiced[it] }.sumOf { rad[it] * rad[it] } / maxOf(1, voiced.count { it }))
        val breath = radRms * 10.0.pow(-hnrDb / 20)
        for (i in rad.indices) if (voiced[i]) rad[i] += breath * rnd.nextGaussian()
        var out = DoubleArray(src.size)
        for (f in 0 until 3) {
            val y = DoubleArray(src.size)
            val bw = doubleArrayOf(80.0, 100.0, 150.0)[f]
            var y1 = 0.0; var y2 = 0.0
            var last = 0
            for (i in src.indices) {
                val v = vowelAt[i]
                val x = if (f == 0) rad[i] else out[i]
                if (v >= 0) last = v // between syllables the tract keeps its shape and rings out
                val fc = vowels[last][f]
                val r = exp(-PI * bw / rate)
                val c1 = 2 * r * cos(2 * PI * fc / rate)
                val c2 = -r * r
                val g = 1 - c1 - c2 // unity gain at DC keeps the level sane
                y[i] = g * x + c1 * y1 + c2 * y2
                y2 = y1; y1 = y[i]
            }
            out = y
        }
        val vPeak = out.maxOf { kotlin.math.abs(it) }
        for (i in out.indices) out[i] /= vPeak
        // Fricatives: noise in the short gaps after syllables, a third of the vowel peak.
        var prevVoiced = false
        var fric = 0
        for (i in out.indices) {
            if (voiced[i]) { prevVoiced = true; fric = 0 } else if (prevVoiced) {
                fric++
                if (fric < 0.08 * rate && (i / (rate / 10)) % 2 == 0) out[i] += 0.1 * rnd.nextGaussian() * (if (i % 2 == 0) 1 else -1)
                else if (fric >= 0.08 * rate) prevVoiced = false
            }
        }
        // Phone mic: two 2nd-order high-pass sections.
        repeat(2) { out = highPass(out, highPassHz) }
        val peak = out.maxOf { kotlin.math.abs(it) }
        val speechRms = gain / peak * sqrt(out.indices.filter { voiced[it] }.sumOf { out[it] * out[it] } / maxOf(1, voiced.count { it }))
        val noise = speechRms * 10.0.pow(-snrDb / 20)
        val bg = DoubleArray(out.size) { rnd.nextGaussian() }.let { w ->
            if (noiseHz <= 0) w else {
                val r = exp(-PI * 100 / rate); val c1 = 2 * r * cos(2 * PI * noiseHz / rate); val c2 = -r * r
                val y = DoubleArray(w.size)
                for (i in w.indices) y[i] = w[i] + c1 * (if (i > 0) y[i - 1] else 0.0) + c2 * (if (i > 1) y[i - 2] else 0.0)
                val rms = sqrt(y.sumOf { it * it } / y.size)
                DoubleArray(y.size) { y[it] / rms }
            }
        }
        val hum = speechRms * 10.0.pow(-humDb / 20) * sqrt(2.0)
        for (i in out.indices) {
            samples[i] = (gain * out[i] / peak + noise * bg[i] + (if (humHz > 0) hum * sin(2 * PI * humHz * i / rate) else 0.0)).toFloat()
        }
    }

    private fun highPass(x: DoubleArray, hz: Double): DoubleArray {
        val w = 2 * PI * hz / rate
        val alpha = sin(w) / (2 * sqrt(0.5))
        val cw = cos(w)
        val a0 = 1 + alpha
        val b0 = (1 + cw) / 2 / a0; val b1 = -(1 + cw) / a0; val b2 = b0
        val a1 = -2 * cw / a0; val a2 = (1 - alpha) / a0
        val y = DoubleArray(x.size)
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in x.indices) {
            y[i] = b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x[i]; y2 = y1; y1 = y[i]
        }
        return y
    }

    /** True F0 for each contour point whose whole 0.1 s block is voiced, else null (don't judge). */
    fun truth(points: Int): List<Double?> = List(points) { i ->
        val a = i * rate / Pitch.POINTS_PER_SEC
        val b = minOf(samples.size, (i + 1) * rate / Pitch.POINTS_PER_SEC)
        if (b <= a || (a until b).any { !voiced[it] }) null else f0((i + 0.5) / Pitch.POINTS_PER_SEC)
    }

    /** True for each contour point whose 0.1 s block, and the blocks either side, have no voice at all (a pause). */
    fun silent(points: Int): List<Boolean> = List(points) { i ->
        val a = maxOf(0, (i - 1) * rate / Pitch.POINTS_PER_SEC)
        val b = minOf(samples.size, (i + 2) * rate / Pitch.POINTS_PER_SEC)
        (a until b).none { voiced[it] || creaky[it] }
    }

    companion object {
        /** Intonation like speech: a slow declination plus rises and falls of a few semitones. */
        fun intonation(medianHz: Double, semitones: Double): (Double) -> Double = { t ->
            medianHz * 2.0.pow((semitones / 2 * sin(2 * PI * t / 1.7) * cos(2 * PI * t / 5.3) - 0.3 * ((t % 6) / 6 - 0.5)) / 12)
        }
    }
}
