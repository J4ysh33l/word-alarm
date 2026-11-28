package com.wordalarm.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ProfileTest {
    @Test fun countsFillerWordsAndPhrases() {
        assertEquals(4, Profile.fillerCount("Um, I mean it was, like, uh, fine."))
    }

    @Test fun paceFromTranscriptAndLength() {
        val pitch = FloatArray(30 * 10) { if (it % 2 == 0) 150f else 0f } // 30 s
        val m = Profile.metrics(LocalDate.of(2026, 11, 27), (1..60).joinToString(" ") { "word" }, pitch, listOf(3 to 6))
        assertEquals(120, m.wpm)
        assertEquals(0.5, m.voicedShare, 0.01)
        assertEquals(3, m.monotoneSeconds)
    }

    @Test fun summaryAveragesOnlyKnownScores() {
        val day = LocalDate.of(2026, 11, 27)
        val a = Profile.metrics(day, "a b", FloatArray(100), emptyList(), fluency = 10)
        val b = Profile.metrics(day, "a b", FloatArray(100), emptyList(), fluency = null)
        assertEquals(10.0, Profile.summary(listOf(a, b))!!.fluency!!, 0.0)
    }
}
