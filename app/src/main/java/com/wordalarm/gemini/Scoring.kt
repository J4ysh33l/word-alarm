package com.wordalarm.gemini

import org.json.JSONArray
import org.json.JSONObject

/** What the evening Gemini call returns, already range-checked. Keywords (30) are scored locally. */
data class ScoringResult(
    val transcript: String,
    val usage: Int,        // 0..40
    val fluency: Int,      // 0..20
    val confidence: Int,   // 0..10
    val feedback: Map<String, String>,
    /** Feedback on the morning alarm sentence, or null if none was sent. */
    val alarmFeedback: String?,
)

object Scoring {
    const val USAGE_MAX = 40
    const val FLUENCY_MAX = 20
    const val CONFIDENCE_MAX = 10

    /** Written feedback topics (no points). */
    val FEEDBACK_KEYS = listOf("usage", "fluency", "confidence", "clarity", "consistency", "accent", "phrasings")

    /** Gemini `responseSchema` (OpenAPI subset) so the model returns exactly this shape. */
    val responseSchema: JSONObject by lazy {
        fun str() = JSONObject().put("type", "STRING")
        fun int(max: Int) = JSONObject().put("type", "INTEGER").put("minimum", 0).put("maximum", max)
        val feedback = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject().apply { FEEDBACK_KEYS.forEach { put(it, str()) } })
            .put("required", JSONArray(FEEDBACK_KEYS))
        JSONObject().put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("transcript", str())
                    .put("usage", int(USAGE_MAX))
                    .put("fluency", int(FLUENCY_MAX))
                    .put("confidence", int(CONFIDENCE_MAX))
                    .put("feedback", feedback)
                    .put("alarm_feedback", str()),
            )
            .put("required", JSONArray(listOf("transcript", "usage", "fluency", "confidence", "feedback")))
    }

    /**
     * Request for one evening. [evening] and [alarm] are (mime type, base64 audio).
     * [keywords] are today's word plus review words.
     */
    fun request(keywords: List<String>, evening: Pair<String, String>, alarm: Pair<String, String>?): JSONObject {
        val prompt = buildString {
            appendLine("You are an English speaking coach. Audio 1 is a one-minute practice clip.")
            appendLine("The speaker had to use these keywords: ${keywords.joinToString()}.")
            appendLine("Transcribe audio 1 verbatim, including filler words.")
            appendLine("Score audio 1:")
            appendLine("- usage 0-$USAGE_MAX: correct, natural use of each keyword, and grammar of the whole clip.")
            appendLine("- fluency 0-$FLUENCY_MAX: pace, pauses, filler words, pronunciation of the keywords, intonation.")
            appendLine("- confidence 0-$CONFIDENCE_MAX: volume, steadiness, hesitation.")
            appendLine("Give short, specific feedback for: ${FEEDBACK_KEYS.joinToString()}. In 'phrasings', suggest better ways to say 1-3 of the sentences.")
            if (alarm != null) {
                appendLine("Audio 2 is a single sentence said just after waking up. Give brief feedback on it in alarm_feedback (no score).")
            }
            append("Be strict but fair; most learners should not get full marks.")
        }
        return JSONObject()
            .put("contents", GeminiClient.userContent(prompt, listOfNotNull(evening, alarm)))
            .put(
                "generationConfig",
                JSONObject().put("responseMimeType", "application/json").put("responseSchema", responseSchema),
            )
    }

    /** Parses and validates a `generateContent` response. Null if anything is missing or out of range. */
    fun parse(response: JSONObject): ScoringResult? {
        val text = GeminiClient.firstText(response) ?: return null
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        fun score(key: String, max: Int): Int? {
            if (!o.has(key)) return null
            val v = o.get(key) as? Number ?: return null
            val d = v.toDouble()
            return if (d < 0 || d > max || d != Math.floor(d)) null else d.toInt()
        }
        val transcript = o.optString("transcript").trim().ifEmpty { return null }
        val usage = score("usage", USAGE_MAX) ?: return null
        val fluency = score("fluency", FLUENCY_MAX) ?: return null
        val confidence = score("confidence", CONFIDENCE_MAX) ?: return null
        val fb = o.optJSONObject("feedback") ?: return null
        val feedback = FEEDBACK_KEYS.associateWith { fb.optString(it).trim() }
        if (feedback.values.any { it.isEmpty() }) return null
        return ScoringResult(
            transcript = transcript,
            usage = usage,
            fluency = fluency,
            confidence = confidence,
            feedback = feedback,
            alarmFeedback = o.optString("alarm_feedback").trim().ifEmpty { null },
        )
    }
}
