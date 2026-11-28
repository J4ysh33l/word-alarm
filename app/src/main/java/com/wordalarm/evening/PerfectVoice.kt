package com.wordalarm.evening

import android.content.Context
import com.wordalarm.audio.OpusWriter
import com.wordalarm.data.ApiLog
import com.wordalarm.data.Prefs
import com.wordalarm.data.Session
import com.wordalarm.gemini.GeminiClient
import com.wordalarm.gemini.GeminiModels
import com.wordalarm.gemini.GeminiOutcome
import com.wordalarm.gemini.Scoring
import com.wordalarm.gemini.WordAudioTts
import com.wordalarm.speech.AudioRecorder
import com.wordalarm.ui.feedbackParts
import org.json.JSONObject
import java.io.File

/**
 * "Perfect voice": Gemini rewrites the speaker's transcript with every fix from the feedback,
 * then a TTS voice reads it confidently. Two calls, only when the speaker taps the button.
 * Saved next to the clip as perfect-<day>.ogg (or .wav) plus perfect-<day>.txt.
 */
object PerfectVoice {
    /** A firm, deeper male preset: closer to the speaker's ~120-130 Hz range than the word-audio voice. */
    const val VOICE = "Orus"

    data class Made(val audio: File, val script: String)

    private fun base(s: Session) = File(File(s.clip).parentFile, "perfect-${s.day}")

    fun find(s: Session): Made? {
        val text = File("${base(s)}.txt").takeIf { it.exists() } ?: return null
        val audio = listOf("ogg", "wav").map { File("${base(s)}.$it") }.firstOrNull { it.exists() } ?: return null
        return Made(audio, text.readText())
    }

    /** The rewrite prompt. Pure, so it is unit-tested. */
    fun scriptPrompt(s: Session): String = buildString {
        val words = (s.transcript ?: "").split(Regex("\\s+")).count { it.isNotBlank() }
        appendLine("Below is a transcript of an English learner's spoken practice clip and a coach's feedback on it.")
        appendLine("Rewrite it as the speaker should have said it: fix every grammar slip, filler, repetition and awkward")
        appendLine("phrasing the feedback points out, apply its suggested phrasings, keep the speaker's story, meaning and voice,")
        appendLine("use the words ${(listOf(s.word) + s.reviews).joinToString(", ")} naturally, and keep about the same length (about $words words).")
        appendLine("Reply with the rewritten script only: no title, notes or quotation marks.")
        appendLine()
        appendLine("Feedback:")
        Scoring.FEEDBACK_KEYS.forEach { k ->
            s.feedback[k]?.let { f -> appendLine("- $k: " + feedbackParts(f).joinToString(" ") { (h, b) -> if (h == null) b else "$h: $b" }) }
        }
        appendLine()
        appendLine("Transcript:")
        append(s.transcript.orEmpty())
    }

    /** Makes (or remakes) the perfect version. Returns the error text, or null on success. Blocking: background thread. */
    suspend fun make(context: Context, s: Session): String? {
        if (s.transcript.isNullOrBlank()) return "This clip has no transcript yet."
        val key = Prefs(context).geminiKey() ?: return "Add your Gemini API key in Settings first."

        val scriptRequest = JSONObject().put("contents", GeminiClient.userContent(scriptPrompt(s)))
        val script = when (val r = ApiLog.client(context, key, "perfect script").generate(GeminiModels.SCORING, scriptRequest) {
            GeminiClient.firstText(it)?.trim()?.takeIf { t -> t.length > 20 }
        }) {
            is GeminiOutcome.Ok -> r.value
            is GeminiOutcome.Failed -> return "Couldn't write the script:\n" + r.errors.joinToString("\n")
        }

        val cue = "Say this like a confident, engaging speaker, with clear articulation, a steady unhurried pace, " +
            "and natural rises and falls in pitch that stress the key words: $script"
        val clips = when (val r = ApiLog.client(context, key, "perfect voice").generate(GeminiModels.TTS, WordAudioTts.speech(cue, VOICE), WordAudioTts::parse)) {
            is GeminiOutcome.Ok -> r.value
            is GeminiOutcome.Failed -> return "Couldn't make the voice:\n" + r.errors.joinToString("\n")
        }

        val base = base(s)
        listOf("ogg", "wav").forEach { File("$base.$it").delete() }
        val pcm = clips.clips.single()
        if (!OpusWriter.write(File("$base.ogg"), pcm, clips.rate)) {
            AudioRecorder.writeWav(File("$base.wav"), FloatArray(pcm.size) { pcm[it] / 32768f }, clips.rate) // phone can't encode Opus
        }
        File("$base.txt").writeText(script)
        return null
    }
}
