package com.wordalarm.gemini

import com.wordalarm.data.ClipMetrics
import com.wordalarm.data.ProfileSummary
import org.json.JSONArray
import org.json.JSONObject

/** A weekly coach report: a progress overview and an improvement plan built from the speaker profile. */
data class CoachReport(
    val summary: String,
    val trend: String,
    val strengths: List<String>,
    val focus: List<Focus>,
    val plan: List<String>,
) {
    data class Focus(val area: String, val observation: String, val drill: String)

    fun toJson(): JSONObject = JSONObject()
        .put("summary", summary).put("trend", trend)
        .put("strengths", JSONArray(strengths))
        .put("focus", JSONArray(focus.map { JSONObject().put("area", it.area).put("observation", it.observation).put("drill", it.drill) }))
        .put("plan", JSONArray(plan))
}

object WeeklyReport {
    private val schema: JSONObject by lazy {
        fun str() = JSONObject().put("type", "STRING")
        fun strs() = JSONObject().put("type", "ARRAY").put("items", str())
        val focus = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject().put("area", str()).put("observation", str()).put("drill", str()))
            .put("required", JSONArray(listOf("area", "observation", "drill")))
        JSONObject().put("type", "OBJECT")
            .put(
                "properties",
                JSONObject().put("summary", str()).put("trend", str()).put("strengths", strs())
                    .put("focus", JSONObject().put("type", "ARRAY").put("items", focus)).put("plan", strs()),
            )
            .put("required", JSONArray(listOf("summary", "trend", "strengths", "focus", "plan")))
    }

    /**
     * [clips]: this period's sessions, oldest first. [feedback]: per day, the coach's written notes.
     * [previous]: the period before, for trends (null when there is none).
     */
    fun request(clips: List<ClipMetrics>, feedback: Map<String, Map<String, String>>, now: ProfileSummary, previous: ProfileSummary?): JSONObject {
        val prompt = buildString {
            appendLine("You are an English speaking coach writing a weekly progress report for one learner.")
            appendLine("Each day they record a one-minute talk using a new vocabulary word. Below is their speaker profile:")
            appendLine("measurements made on the phone (pace, fillers, voiced share, pitch range) plus your earlier daily scores and notes.")
            appendLine("Guides: conversational pace is about 130-170 words per minute; under 2 fillers per minute is good;")
            appendLine("a pitch range under 4 semitones sounds flat, 6-12 sounds lively; voiced share near 0.5-0.65 means natural pausing.")
            appendLine()
            appendLine("THIS WEEK (averages): ${line(now)}")
            previous?.let { appendLine("PREVIOUS WEEK (averages): ${line(it)}") } ?: appendLine("PREVIOUS WEEK: no data.")
            appendLine()
            appendLine("DAILY SESSIONS:")
            clips.forEach { m ->
                appendLine(
                    "${m.day}: ${m.seconds}s, ${m.wpm} wpm, ${m.fillers} fillers (%.1f/min), voiced %.2f, pitch range %.1f st, monotone ${m.monotoneSeconds}s, "
                        .format(m.fillersPerMin, m.voicedShare, m.pitchRangeSemitones) +
                        "usage ${m.usage}/40, fluency ${m.fluency}/20, confidence ${m.confidence}/10, base ${m.base}/100",
                )
                feedback[m.day.toString()]?.forEach { (k, v) -> appendLine("  $k: ${v.take(400)}") }
            }
            appendLine()
            appendLine("Write: summary (3-4 sentences on overall progress, citing numbers); trend (what improved, what slipped, versus last week);")
            appendLine("strengths (2-4 items); focus (the 3 most valuable areas, each with the observation behind it and one specific drill);")
            append("plan (a 7-day practice plan, one line per day, 5-10 minutes each, building on the focus areas). Be concrete and encouraging, never vague.")
        }
        return JSONObject()
            .put("contents", GeminiClient.userContent(prompt))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("responseSchema", schema))
    }

    private fun line(p: ProfileSummary) =
        "sessions ${p.sessions}, pace %.0f wpm, fillers %.1f/min, voiced %.2f, pitch range %.1f st, fluency %s/20, confidence %s/10, usage %s/40, base %s/100".format(
            p.wpm, p.fillersPerMin, p.voicedShare, p.pitchRangeSemitones,
            p.fluency?.let { "%.1f".format(it) } ?: "-", p.confidence?.let { "%.1f".format(it) } ?: "-",
            p.usage?.let { "%.1f".format(it) } ?: "-", p.base?.let { "%.0f".format(it) } ?: "-",
        )

    fun parse(response: JSONObject): CoachReport? {
        val text = GeminiClient.firstText(response) ?: return null
        return fromJson(runCatching { JSONObject(text) }.getOrNull() ?: return null)
    }

    /** Validates a stored or returned report; null if anything required is missing. */
    fun fromJson(o: JSONObject): CoachReport? {
        fun strs(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() } }
        val summary = o.optString("summary").trim().ifEmpty { return null }
        val focusArr = o.optJSONArray("focus") ?: return null
        val focus = (0 until focusArr.length()).mapNotNull { i ->
            val f = focusArr.optJSONObject(i) ?: return@mapNotNull null
            CoachReport.Focus(f.optString("area").trim(), f.optString("observation").trim(), f.optString("drill").trim())
                .takeIf { it.area.isNotEmpty() && it.drill.isNotEmpty() }
        }
        val plan = strs("plan") ?: return null
        if (focus.isEmpty() || plan.isEmpty()) return null
        return CoachReport(summary, o.optString("trend").trim(), strs("strengths").orEmpty(), focus, plan)
    }
}
