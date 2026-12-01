package com.wordalarm.gemini

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmScoringTest {
    private fun wrap(inner: JSONObject) = JSONObject().put(
        "candidates",
        JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", inner.toString()))))),
    )

    private fun valid() = JSONObject().put("transcript", "His face stayed impassive.").put("score", 14).put("feedback", "Correct use.")

    @Test fun parsesValidResponse() {
        val r = AlarmScoring.parse(wrap(valid()))!!
        assertEquals(14, r.score)
        assertEquals("His face stayed impassive.", r.transcript)
        assertEquals("Correct use.", r.feedback)
    }

    @Test fun emptyTranscriptIsAllowed() = assertEquals(0, AlarmScoring.parse(wrap(valid().put("transcript", "").put("score", 0)))!!.score)

    @Test fun scoreOutOfRangeRejected() = assertNull(AlarmScoring.parse(wrap(valid().put("score", AlarmScoring.MAX + 1))))

    @Test fun fractionalScoreRejected() = assertNull(AlarmScoring.parse(wrap(valid().put("score", 12.5))))

    @Test fun missingFeedbackRejected() = assertNull(AlarmScoring.parse(wrap(valid().put("feedback", " "))))

    @Test fun notJsonRejected() = assertNull(
        AlarmScoring.parse(JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "oops"))))))),
    )

    @Test fun requestCarriesWordAndAudio() {
        val req = AlarmScoring.request("impassive", "showing no emotion", "audio/ogg" to "AAAA").toString()
        assertTrue("impassive" in req && "showing no emotion" in req && "AAAA" in req)
    }
}
