package com.wordalarm.gemini

import org.json.JSONArray
import org.json.JSONObject

/** Gemini's review of the morning alarm sentence, already range-checked. */
data class AlarmScoringResult(val transcript: String, val score: Int, val feedback: String)

/** The alarm sentence review: one sentence said just after waking, scored 0..[MAX]. Points = score x tier. */
object AlarmScoring {
    const val MAX = 20

    private val responseSchema: JSONObject by lazy {
        fun str() = JSONObject().put("type", "STRING")
        JSONObject().put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("transcript", str())
                    .put("score", JSONObject().put("type", "INTEGER").put("minimum", 0).put("maximum", MAX))
                    .put("feedback", str()),
            )
            .put("required", JSONArray(listOf("transcript", "score", "feedback")))
    }

    /** [audio] is (mime type, base64). */
    fun request(word: String, meaning: String?, audio: Pair<String, String>): JSONObject {
        val prompt = buildString {
            appendLine("You are an English speaking coach. The audio is one sentence said just after waking up.")
            appendLine("The speaker had to use the word \"$word\"${meaning?.let { " (meaning: $it)" } ?: ""}, or one of its forms.")
            appendLine("Transcribe it verbatim. Expect the word \"$word\"; write it as said if the speaker used it, even if pronounced imperfectly.")
            appendLine("Score 0-$MAX:")
            appendLine("- 0 if nothing meaningful was said, or the word (or a form of it) is missing.")
            appendLine("- up to 8 if the word is there but misused or the sentence makes little sense.")
            appendLine("- 9-15 for correct use in a clear, grammatical sentence.")
            appendLine("- 16-$MAX only when the sentence also shows the word's meaning well and sounds natural.")
            appendLine("In feedback, write 2-3 short sentences: whether the word was used correctly, one thing to improve,")
            append("and a better version of the sentence. Be strict but fair.")
        }
        return JSONObject()
            .put("contents", GeminiClient.userContent(prompt, listOf(audio)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("responseSchema", responseSchema))
    }

    /** Parses and validates a `generateContent` response. Null if anything is missing or out of range. */
    fun parse(response: JSONObject): AlarmScoringResult? {
        val o = GeminiClient.firstText(response)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val score = (o.opt("score") as? Number)?.toDouble()?.takeIf { it in 0.0..MAX.toDouble() && it == Math.floor(it) } ?: return null
        val feedback = o.optString("feedback").trim().ifEmpty { return null }
        return AlarmScoringResult(o.optString("transcript").trim(), score.toInt(), feedback)
    }
}
