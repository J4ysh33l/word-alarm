package com.wordalarm.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PitchDisplayTest {
    @Test fun outlierDoesNotSetTheRange() {
        // Speech around 150 Hz with one stray 390 Hz detection.
        val c = FloatArray(200) { if (it % 7 == 0) 0f else 140f + (it % 20) }
        c[100] = 390f
        val d = Pitch.display(c)!!
        assertTrue(d.spanHighHz < 200f)
        assertTrue(d.contour[100] < 200f) // median filter replaced the spike with a neighbour value
    }

    @Test fun flatVoiceIsDrawnOnAnOctaveButMeasuredAsFlat() {
        val d = Pitch.display(FloatArray(50) { 150f })!!
        assertTrue(d.highHz / d.lowHz >= 1.99f)
        assertEquals(0.0, d.semitones, 0.01)
    }

    @Test fun tooLittleVoiceIsNull() {
        assertNull(Pitch.display(FloatArray(50) { if (it < 3) 150f else 0f }))
    }
}
