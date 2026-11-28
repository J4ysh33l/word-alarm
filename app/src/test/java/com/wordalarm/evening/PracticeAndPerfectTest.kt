package com.wordalarm.evening

import com.wordalarm.data.Session
import com.wordalarm.gemini.ScoringResult
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PracticeAndPerfectTest {
    @Test fun practiceResultSurvivesSaving() {
        val r = ScoringResult("I was impassive.", 30, 14, 7, mapOf("usage" to "(1) What was observed: fine", "accent" to "ok"), null)
        val (model, back) = Practice.fromJson(JSONObject(Practice.toJson("m", r).toString()))
        assertEquals("m", model)
        assertEquals(r, back)
    }

    @Test fun perfectPromptCarriesWordsLengthAndFeedback() {
        val s = Session(
            LocalDate.of(2026, 11, 28), "underwhelming", 3, listOf("impassive"), "c.ogg", null, 0L,
            FloatArray(0), emptyList(), true, null, "m", "It was um really underwhelming honestly", 30, 20, 14, 7, 71, 1, 213,
            mapOf("fluency" to "(1) What was observed: fillers (3) How to improve: pause instead"), null,
        )
        val p = PerfectVoice.scriptPrompt(s)
        assertTrue("underwhelming, impassive" in p)
        assertTrue("about 6 words" in p)
        assertTrue("How to improve: pause instead" in p)
        assertTrue(p.endsWith("It was um really underwhelming honestly"))
    }
}
