package com.wordalarm.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ScalesTest {
    @Test
    fun partTiersUseCutPoints() {
        assertEquals(ScoreBand.POOR, Scales.USAGE.of(15))
        assertEquals(ScoreBand.AVERAGE, Scales.USAGE.of(16))
        assertEquals(ScoreBand.GOOD, Scales.USAGE.of(35))
        assertEquals(ScoreBand.ELITE, Scales.USAGE.of(40))
        assertEquals(ScoreBand.TRAINING, Scales.KEYWORDS.of(20))
        assertEquals(ScoreBand.ELITE, Scales.KEYWORDS.of(30))
        assertEquals("30–35", Scales.USAGE.range(ScoreBand.GOOD))
        assertEquals("30", Scales.KEYWORDS.range(ScoreBand.ELITE))
        assertEquals("0–39", Scales.OVERALL.range(ScoreBand.POOR))
    }

    @Test
    fun habitTiers() {
        assertEquals(ScoreBand.ELITE, Scales.PACE.of(150.0))
        assertEquals(ScoreBand.GOOD, Scales.PACE.of(175.0))
        assertEquals(ScoreBand.POOR, Scales.PACE.of(220.0))
        assertEquals(ScoreBand.ELITE, Scales.FILLERS.of(0.5))
        assertEquals(ScoreBand.POOR, Scales.FILLERS.of(5.0))
        assertEquals(ScoreBand.POOR, Scales.PITCH.of(2.0))
        assertEquals(ScoreBand.GOOD, Scales.PITCH.of(7.0))
        assertEquals(ScoreBand.ELITE, Scales.VOICED.of(0.6))
    }

    @Test
    fun maskHidesMiddle() {
        assertEquals("AIzaSy" + "•".repeat(29) + "abcd", mask("AIzaSy" + "x".repeat(29) + "abcd"))
        assertEquals("•••", mask("abc"))
    }
}
