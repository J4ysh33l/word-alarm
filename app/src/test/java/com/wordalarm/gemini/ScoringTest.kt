package com.wordalarm.gemini

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ScoringTest {
    private fun wrap(inner: JSONObject) = JSONObject().put(
        "candidates",
        JSONArray().put(
            JSONObject().put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", inner.toString())))),
        ),
    )

    private fun valid() = JSONObject()
        .put("transcript", "Her zeal was obvious.")
        .put("usage", 31)
        .put("fluency", 15)
        .put("confidence", 7)
        .put("feedback", JSONObject().apply { Scoring.FEEDBACK_KEYS.forEach { put(it, "note on $it") } })

    @Test fun parsesValidResponse() {
        val r = Scoring.parse(wrap(valid().put("alarm_feedback", "Good.")))!!
        assertEquals(31, r.usage)
        assertEquals(15, r.fluency)
        assertEquals(7, r.confidence)
        assertEquals("Good.", r.alarmFeedback)
        assertEquals("note on accent", r.feedback["accent"])
    }

    @Test fun structuredFeedbackBecomesNumberedParts() {
        val parts = JSONObject().put("observed", "Said 'a entirely'.").put("why", "It distracts.").put("improve", "Drill a/an.")
        val r = Scoring.parse(wrap(valid().put("feedback", valid().getJSONObject("feedback").put("usage", parts))))!!
        assertEquals(
            "(1) What was observed: Said 'a entirely'. (2) Why it matters: It distracts. (3) How to improve: Drill a/an.",
            r.feedback["usage"],
        )
        assertEquals("note on phrasings", r.feedback["phrasings"])
    }

    @Test fun alarmFeedbackIsOptional() {
        assertNull(Scoring.parse(wrap(valid()))!!.alarmFeedback)
    }

    @Test fun rejectsOutOfRangeScores() {
        assertNull(Scoring.parse(wrap(valid().put("usage", 41))))
        assertNull(Scoring.parse(wrap(valid().put("fluency", -1))))
        assertNull(Scoring.parse(wrap(valid().put("confidence", 7.5))))
        assertNull(Scoring.parse(wrap(valid().put("usage", "30"))))
    }

    @Test fun rejectsMissingFieldsAndJunk() {
        assertNull(Scoring.parse(wrap(valid().apply { remove("transcript") })))
        assertNull(Scoring.parse(wrap(valid().put("feedback", JSONObject().put("usage", "x")))))
        assertNull(Scoring.parse(JSONObject().put("candidates", JSONArray())))
        val notJson = JSONObject().put(
            "candidates",
            JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "sorry")))))
        )
        assertNull(Scoring.parse(notJson))
    }

    @Test fun requestHasSchemaAndBothAudios() {
        val req = Scoring.request(listOf("zeal"), "audio/ogg" to "AAA", "audio/wav" to "BBB")
        val parts = req.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
        assertEquals(3, parts.length())
        assertNotNull(req.getJSONObject("generationConfig").getJSONObject("responseSchema"))
    }
}
