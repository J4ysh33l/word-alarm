package com.wordalarm.evening

import android.content.Context
import com.wordalarm.audio.OpusWriter
import com.wordalarm.data.ApiLog
import com.wordalarm.data.Prefs
import com.wordalarm.data.Session
import com.wordalarm.gemini.GeminiModels
import com.wordalarm.gemini.GeminiOutcome
import com.wordalarm.gemini.Scoring
import com.wordalarm.gemini.ScoringResult
import com.wordalarm.speech.AudioRecorder
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.Base64

/**
 * Practice attempts after the day's clip is sent: scored by Gemini for feedback only. They never
 * touch points, streak or review words, and live in files/practice/<day>-<n>.{ogg|wav,json}.
 */
object Practice {
    const val MAX_PER_DAY = 2

    data class Attempt(val n: Int, val clip: File, val model: String, val result: ScoringResult)

    private fun dir(context: Context) = File(context.filesDir, "practice").apply { mkdirs() }

    fun attempts(context: Context, day: LocalDate): List<Attempt> =
        (1..MAX_PER_DAY).mapNotNull { n ->
            val json = File(dir(context), "$day-$n.json").takeIf { it.exists() } ?: return@mapNotNull null
            val clip = listOf("ogg", "wav").map { File(dir(context), "$day-$n.$it") }.firstOrNull { it.exists() } ?: return@mapNotNull null
            runCatching { fromJson(JSONObject(json.readText())) }.getOrNull()?.let { (model, r) -> Attempt(n, clip, model, r) }
        }

    fun left(context: Context, day: LocalDate) = MAX_PER_DAY - attempts(context, day).size

    /** Saves and scores one attempt. Returns the error text, or null on success. A failed attempt doesn't count. */
    suspend fun score(context: Context, s: Session, samples: FloatArray): String? {
        val n = attempts(context, s.day).size + 1
        if (n > MAX_PER_DAY) return "No practice attempts left today."
        val key = Prefs(context).geminiKey() ?: return "Add your Gemini API key in Settings first."
        val rate = AudioRecorder.SAMPLE_RATE
        val base = File(dir(context), "${s.day}-$n")
        val pcm = ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
        val clip = File("$base.ogg").takeIf { OpusWriter.write(it, pcm, rate) }
            ?: File("$base.wav").also { AudioRecorder.writeWav(it, samples, rate) } // phone can't encode Opus
        val audio = (if (clip.name.endsWith(".wav")) "audio/wav" else "audio/ogg") to Base64.getEncoder().encodeToString(clip.readBytes())
        val request = Scoring.request(listOf(s.word) + s.reviews, audio, null)
        return when (val r = ApiLog.client(context, key, "practice").generate(GeminiModels.SCORING, request, Scoring::parse)) {
            is GeminiOutcome.Ok -> { File("$base.json").writeText(toJson(r.model, r.value).toString()); null }
            is GeminiOutcome.Failed -> { clip.delete(); r.errors.joinToString("\n") }
        }
    }

    fun toJson(model: String, r: ScoringResult): JSONObject = JSONObject()
        .put("model", model).put("transcript", r.transcript)
        .put("usage", r.usage).put("fluency", r.fluency).put("confidence", r.confidence)
        .put("feedback", JSONObject(r.feedback))

    fun fromJson(o: JSONObject): Pair<String, ScoringResult> {
        val fb = o.getJSONObject("feedback")
        return o.getString("model") to ScoringResult(
            transcript = o.getString("transcript"),
            usage = o.getInt("usage"), fluency = o.getInt("fluency"), confidence = o.getInt("confidence"),
            feedback = fb.keys().asSequence().associateWith { fb.getString(it) },
            alarmFeedback = null,
        )
    }
}
