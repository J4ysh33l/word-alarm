package com.wordalarm.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ln

/** The tracker on speech-like audio with a known pitch ([SyntheticSpeech]): contour accuracy and the range shown. */
class PitchSpeechTest {
    private fun semis(a: Double, b: Double) = 12 * ln(a / b) / ln(2.0)

    /**
     * Checks that at least [minCovered] of the clearly voiced points are within 5% of the true pitch, that at
     * most [maxWrong] of the line drawn is more than [maxOff] off (no spikes; the bad clip had over 5% at ~350 Hz),
     * and that the range shown is the true 5th-95th percentile range within [rangeTol] semitones.
     */
    private fun check(sp: SyntheticSpeech, rate: Int, minCovered: Double, rangeTol: Double = 1.0, maxOff: Double = 0.2,
                      maxWrong: Double = 0.01) {
        val c = Pitch.contour(sp.samples, rate)
        val truth = sp.truth(c.size)
        val judged = truth.indices.filter { truth[it] != null }
        val close = judged.count { c[it] > 0f && abs(c[it] / truth[it]!! - 1) < 0.05 }
        assertTrue("only $close of ${judged.size} points within 5%", close >= minCovered * judged.size)
        val d = Pitch.display(c)!!
        val drawn = d.contour
        val wrong = judged.filter { drawn[it] > 0f && abs(drawn[it] / truth[it]!! - 1) > maxOff }
        assertTrue("${wrong.size} drawn points far off, e.g. ${wrong.take(5).map { drawn[it] to truth[it] }}", wrong.size <= maxWrong * judged.size)
        // Nowhere, pauses and creak included, may the line go far above the speaker's real top,
        // and pauses must stay empty.
        val tv = judged.map { truth[it]!! }.sorted()
        assertTrue("draws up to ${drawn.max()} Hz", drawn.max() < 1.25 * tv.last())
        val silent = sp.silent(c.size).withIndex().filter { it.value }.map { it.index }
        val inPauses = silent.filter { drawn[it] > 0f }
        assertTrue("draws in ${inPauses.size} of ${silent.size} pause points: ${inPauses.take(5).map { drawn[it] }}", inPauses.size <= 0.02 * silent.size)
        val lo = tv[(tv.size * 0.05).toInt()]
        val hi = tv[(tv.size * 0.95).toInt()]
        assertEquals(semis(hi, lo), d.semitones, rangeTol)
        assertEquals(0.0, semis(d.spanHighHz.toDouble(), hi), rangeTol)
        assertEquals(0.0, semis(d.spanLowHz.toDouble(), lo), rangeTol)
    }

    @Test fun maleVoiceOnAPhoneMic() {
        // 125 Hz man, fundamental and 2nd harmonic cut by the mic's high-pass, quiet (no AGC), room noise, creaky phrase ends.
        val sp = SyntheticSpeech(16_000, 30.0, SyntheticSpeech.intonation(125.0, 8.0), seed = 3,
            highPassHz = 300.0, gain = 0.01, snrDb = 20.0, hnrDb = 15.0, jitter = 0.02, creak = true)
        check(sp, 16_000, minCovered = 0.95)
    }

    @Test fun femaleVoiceOnAPhoneMic() {
        val sp = SyntheticSpeech(16_000, 30.0, SyntheticSpeech.intonation(210.0, 8.0), seed = 4,
            gain = 0.03, snrDb = 20.0, hnrDb = 15.0, jitter = 0.02, creak = true)
        check(sp, 16_000, minCovered = 0.95)
    }

    @Test fun livelyLowVoice() {
        // 14 semitones of swing around 100 Hz: the speaker-adaptive range must not cut the real highs and lows.
        val sp = SyntheticSpeech(16_000, 30.0, SyntheticSpeech.intonation(100.0, 14.0), seed = 5, hnrDb = 20.0)
        check(sp, 16_000, minCovered = 0.95)
    }

    @Test fun breathyNoisyVoiceIsNotReadAsHighPitch() {
        // Whisper-like voice and noise ringing at a room/vowel resonance: periodic-looking noise at 300-500 Hz.
        // The old tracker read these as 300+ Hz and reported a 15+ semitone range for a 7 semitone voice.
        // Barely a voice, so a stray point or two (2%) is allowed; the bad clip had over 5% at ~350 Hz.
        val sp = SyntheticSpeech(16_000, 30.0, SyntheticSpeech.intonation(125.0, 8.0), seed = 6, hnrDb = -5.0)
        check(sp, 16_000, minCovered = 0.15, rangeTol = 2.0, maxOff = 0.45, maxWrong = 0.02)
        val room = SyntheticSpeech(16_000, 30.0, SyntheticSpeech.intonation(125.0, 8.0), seed = 7,
            snrDb = 8.0, noiseHz = 350.0, hnrDb = 10.0, jitter = 0.02, creak = true)
        check(room, 16_000, minCovered = 0.8, rangeTol = 1.5, maxWrong = 0.02)
    }

    @Test fun steadyHumIsNotReadAsPitch() {
        // A fan or appliance whining at 350 Hz, 3 dB under a 125 Hz man's voice. The old tracker read it in every
        // pause and reported "24 semitones (87-348 Hz), middle 119 Hz", like the bad clip's "18.5 (119-348), 125".
        val whine = SyntheticSpeech(16_000, 30.0, SyntheticSpeech.intonation(125.0, 8.0), seed = 8, humHz = 350.0, humDb = 3.0)
        check(whine, 16_000, minCovered = 0.95)
        // Mains hum at 100 Hz sits inside a man's range: it must not draw a flat line through the pauses.
        val mains = SyntheticSpeech(16_000, 30.0, SyntheticSpeech.intonation(125.0, 8.0), seed = 10, humHz = 100.0, humDb = 10.0)
        check(mains, 16_000, minCovered = 0.95)
    }

    @Test fun decodedOpusRateGivesTheSamePitch() {
        // Opus clips decode at 48 kHz; the contour must match the 16 kHz original point for point.
        val f0 = SyntheticSpeech.intonation(125.0, 8.0)
        val at16 = SyntheticSpeech(16_000, 10.0, f0, seed = 9)
        val at48 = SyntheticSpeech(48_000, 10.0, f0, seed = 9)
        val a = Pitch.contour(at16.samples, 16_000)
        val b = Pitch.contour(at48.samples, 48_000)
        assertEquals(a.size, b.size)
        val both = a.indices.filter { a[it] > 0f && b[it] > 0f }
        assertTrue(both.size > 0.8 * a.count { it > 0f })
        both.forEach { assertEquals(1.0, (a[it] / b[it]).toDouble(), 0.03) }
        check(at48, 48_000, minCovered = 0.95)
    }
}
