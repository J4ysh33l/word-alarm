package com.wordalarm.audio

import android.content.Context
import com.wordalarm.data.Prefs
import com.wordalarm.data.WordRepository
import com.wordalarm.gemini.GeminiClient
import com.wordalarm.gemini.GeminiModels
import com.wordalarm.gemini.GeminiOutcome
import com.wordalarm.gemini.WordAudioTts
import com.wordalarm.speech.AudioRecorder
import java.io.File

/** Pre-generated pronunciation audio for words: word, short pause, example sentence. */
object WordAudio {
    /** How many upcoming words get audio in one call. */
    const val BATCH = 7
    /** Make a new batch when fewer than this many upcoming words have audio. */
    private const val LOW_WATER = 2

    private fun dir(context: Context) = File(context.filesDir, "word-audio")

    /** Saved audio for [word] (Opus, or WAV if the phone couldn't encode Opus), or null. */
    fun find(context: Context, word: String): File? =
        listOf("ogg", "wav").map { File(dir(context), "${safeName(word)}.$it") }.firstOrNull { it.exists() }

    private fun safeName(word: String) = word.lowercase().replace(Regex("[^a-z0-9'-]"), "_")

    sealed interface SyncResult {
        data object NotNeeded : SyncResult
        data object NoKey : SyncResult
        data class Made(val model: String, val words: List<String>) : SyncResult
        data class Failed(val errors: List<String>, val retryLater: Boolean) : SyncResult
    }

    /**
     * Tops up the upcoming-word queue and, if it is running low on audio (or [force]), makes audio
     * for every upcoming word that lacks it, in one TTS call. Blocking: run on a background thread.
     */
    suspend fun sync(context: Context, force: Boolean = false): SyncResult {
        val upcoming = WordRepository(context).upcoming(BATCH)
        val missing = upcoming.filter { find(context, it.word) == null }
        val ready = upcoming.size - missing.size
        if (missing.isEmpty() || (!force && ready >= LOW_WATER)) return SyncResult.NotNeeded
        val key = Prefs(context).geminiKey() ?: return SyncResult.NoKey

        val request = WordAudioTts.request(missing.map { it.word to it.example })
        return when (val r = com.wordalarm.data.ApiLog.client(context, key, "word audio").generate(GeminiModels.TTS, request) { WordAudioTts.parse(it, missing.size) }) {
            is GeminiOutcome.Ok -> {
                missing.zip(r.value.clips).forEach { (w, clip) -> save(context, w.word, clip, r.value.rate) }
                SyncResult.Made(r.model, missing.map { it.word })
            }
            is GeminiOutcome.Failed -> SyncResult.Failed(r.errors, r.retryLater)
        }
    }

    private fun save(context: Context, word: String, pcm: ShortArray, rate: Int) {
        val base = File(dir(context), safeName(word))
        if (OpusWriter.write(File("$base.ogg"), pcm, rate)) return
        // shortcut: WAV is ~10x bigger than Opus; only used if this phone can't encode Opus.
        AudioRecorder.writeWav(File("$base.wav"), FloatArray(pcm.size) { pcm[it] / 32768f }, rate)
    }
}
