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
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.io.File

/**
 * "Perfect voice": Gemini rewrites the speaker's transcript with every fix from the feedback,
 * then a TTS voice reads it confidently. Two calls, only when the speaker taps the button.
 * Saved next to the clip as perfect-<day>.ogg (or .wav) plus perfect-<day>.txt.
 */
object PerfectVoice {
    /** Preset voices offered in Settings: name to Google's one-word style. Deeper male voices first. */
    val VOICES = listOf("Orus" to "Firm", "Charon" to "Informative", "Iapetus" to "Clear", "Algenib" to "Gravelly", "Puck" to "Upbeat")
    const val DEFAULT_VOICE = "Orus"
    private const val DEMO_LINE = "Here is how your practice could sound: clear, confident, and easy to follow."

    /** How the perfect voice (and its demo) is delivered. Sent beside the text, never in it; Google's docs say keep it short. */
    const val STYLE = "confident and engaging, with lively intonation"

    // New folder: older demos had the style cue spoken ("voice-demos") or no style at all ("voice-demos-text"), so they are dropped.
    private fun demoFile(context: Context, voice: String, ext: String): File {
        listOf("voice-demos", "voice-demos-text").map { File(context.filesDir, it) }.filter { it.exists() }.forEach { it.deleteRecursively() }
        return File(File(context.filesDir, "voice-demos-styled").apply { mkdirs() }, "$voice.$ext")
    }

    /**
     * The voice's demo clip. Made once with one short TTS call the first time it's played, then
     * kept on the phone, so later plays cost nothing. Returns the file, or the error text.
     */
    suspend fun demo(context: Context, voice: String): Result<File> {
        listOf("ogg", "wav").map { demoFile(context, voice, it) }.firstOrNull { it.exists() }?.let { return Result.success(it) }
        val key = Prefs(context).geminiKey() ?: return Result.failure(Exception("Add your Gemini API key first."))
        return when (val r = WordAudioTts.speak(ApiLog.client(context, key, "voice demo"), DEMO_LINE, STYLE, voice)) {
            is GeminiOutcome.Ok -> Result.success(save(demoFile(context, voice, "ogg"), r.value))
            is GeminiOutcome.Failed -> Result.failure(Exception(r.errors.joinToString("\n")))
        }
    }

    /** Writes [clips] as Opus at [ogg], or WAV next to it if this phone can't encode Opus. */
    private fun save(ogg: File, clips: WordAudioTts.Clips): File {
        val pcm = clips.clips.single()
        if (OpusWriter.write(ogg, pcm, clips.rate)) return ogg
        return File(ogg.path.removeSuffix(".ogg") + ".wav").also {
            AudioRecorder.writeWav(it, FloatArray(pcm.size) { i -> pcm[i] / 32768f }, clips.rate)
        }
    }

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
        appendLine("Reply with the rewritten script only: no title, notes, quotation marks, stage directions, or anything in brackets.")
        appendLine("It is read aloud word for word, so write only words to be spoken.")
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

        val voice = Prefs(context).perfectVoice.first()
        val clips = when (val r = WordAudioTts.speak(ApiLog.client(context, key, "perfect voice"), script, STYLE, voice)) {
            is GeminiOutcome.Ok -> r.value
            is GeminiOutcome.Failed -> return "Couldn't make the voice:\n" + r.errors.joinToString("\n")
        }

        val base = base(s)
        listOf("ogg", "wav").forEach { File("$base.$it").delete() }
        save(File("$base.ogg"), clips)
        File("$base.txt").writeText(script)
        return null
    }
}
