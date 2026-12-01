package com.wordalarm.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class PitchTest {
    private val rate = 16_000

    private fun tone(sec: Double, hz: (Double) -> Double): FloatArray {
        var phase = 0.0
        return FloatArray((sec * rate).toInt()) { i ->
            phase += 2 * PI * hz(i.toDouble() / rate) / rate
            // A few harmonics, like a voice, so the octave check is exercised.
            (0.3 * sin(phase) + 0.15 * sin(2 * phase) + 0.08 * sin(3 * phase)).toFloat()
        }
    }

    @Test fun findsSteadyPitch() {
        val c = Pitch.contour(tone(2.0) { 180.0 }, rate)
        val voiced = c.filter { it > 0 }
        assertTrue(voiced.size > c.size * 0.8)
        voiced.forEach { assertEquals(180.0, it.toDouble(), 6.0) }
    }

    @Test fun findsQuietSpeech() {
        // About -52 dBFS RMS: what this phone's ungained mic gives for normal speech.
        val quiet = tone(2.0) { 160.0 }.map { it * 0.01f }.toFloatArray()
        val voiced = Pitch.contour(quiet, rate).filter { it > 0 }
        assertTrue(voiced.size > 15)
        voiced.forEach { assertEquals(160.0, it.toDouble(), 6.0) }
    }

    @Test fun rumbleIsNotReadAsTheTopPitch() {
        // Breath or handling rumble: correlation just falls off from the shortest lag, which used to count as a peak (400 Hz).
        val rnd = java.util.Random(1)
        var v = 0.0
        val rumble = FloatArray(rate * 2) { v = 0.995 * v + 0.01 * rnd.nextGaussian(); v.toFloat() }
        assertTrue(Pitch.contour(rumble, rate).none { it > 390f })
    }

    @Test fun silenceIsUnvoiced() {
        assertTrue(Pitch.contour(FloatArray(rate * 2), rate).all { it == 0f })
    }

    @Test fun flatToneIsMonotoneButAGlideIsNot() {
        val flat = Pitch.monotone(Pitch.contour(tone(5.0) { 150.0 }, rate))
        assertEquals(1, flat.size)
        assertTrue(flat[0].second - flat[0].first >= 3)
        // Pitch swinging 120..240 Hz once a second: lively intonation.
        val lively = Pitch.monotone(Pitch.contour(tone(5.0) { t -> 180 + 60 * sin(2 * PI * t) }, rate))
        assertTrue(lively.isEmpty())
    }

    @Test fun weakFundamentalIsNotReadAnOctaveUp() {
        // Low male voice on a mic that cuts lows: the 2nd harmonic dominates. Used to read as 240 Hz.
        var phase = 0.0
        val x = FloatArray(rate * 2) {
            phase += 2 * PI * 120 / rate
            (0.05 * sin(phase) + 0.5 * sin(2 * phase) + 0.05 * sin(3 * phase)).toFloat()
        }
        val voiced = Pitch.contour(x, rate).filter { it > 0 }
        assertTrue(voiced.size > 15)
        voiced.forEach { assertEquals(120.0, it.toDouble(), 6.0) }
    }

    @Test fun briefOctaveJumpsAreDropped() {
        // 125 Hz speech with a 0.4 s run tracked at 2-3x: those points go, real rises stay.
        val c = FloatArray(60) { 125f + (it % 10) }
        for (i in 20 until 24) c[i] = 250f
        c[40] = 348f
        val out = Pitch.dropJumps(c)
        assertTrue((20 until 24).all { out[it] == 0f } && out[40] == 0f)
        assertEquals(59 - 5 + 1, out.count { it > 0f })
    }
}
