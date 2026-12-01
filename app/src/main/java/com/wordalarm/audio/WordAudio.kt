package com.wordalarm.audio

import android.content.Context
import com.wordalarm.data.Prefs
import com.wordalarm.data.SessionDay
import com.wordalarm.data.WordRepository
import com.wordalarm.gemini.GeminiClient
import com.wordalarm.gemini.GeminiModels
import com.wordalarm.gemini.GeminiOutcome
import com.wordalarm.gemini.WordAudioTts
import com.wordalarm.speech.AudioRecorder
import java.io.File
import java.time.LocalDateTime

/** Pre-generated pronunciation audio for words: word, short pause, example sentence. */
object WordAudio {
    /** How many upcoming words get audio in one call. */
    const val BATCH = 7
    /** Make a new batch when fewer than this many upcoming words have audio. */
    private const val LOW_WATER = 2
    /** Clips made from here (commit 63e0f31) to the text-only prompt may have the style cue read aloud. */
    private const val CUE_PROMPT_SINCE_MS = 1_795_855_676_000L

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
     * Tops up the upcoming-word queue and, if today's word or the queue lacks audio (or [force]), makes audio
     * for every such word that lacks it, one TTS call per word. A word that fails is skipped
     * until the next sync; only a network or key problem stops the rest. Blocking: background thread.
     */
    suspend fun sync(context: Context, force: Boolean = false): SyncResult {
        dropCueClips(context)
        val repo = WordRepository(context)
        val today = repo.wordForDay(SessionDay.of(LocalDateTime.now()))
        val upcoming = repo.upcoming(BATCH)
        val missing = (listOf(today) + upcoming).distinctBy { it.word }.filter { find(context, it.word) == null }
        val ready = upcoming.count { find(context, it.word) != null }
        if (missing.isEmpty() || (!force && ready >= LOW_WATER && find(context, today.word) != null)) return SyncResult.NotNeeded
        val key = Prefs(context).geminiKey() ?: return SyncResult.NoKey

        val client = com.wordalarm.data.ApiLog.client(context, key, "word audio")
        val made = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var model = ""
        for (w in missing) {
            when (val r = client.generate(GeminiModels.TTS, WordAudioTts.request(w.word, w.example), WordAudioTts::parse)) {
                is GeminiOutcome.Ok -> { save(context, w.word, r.value.clips.single(), r.value.rate); made += w.word; model = r.model }
                is GeminiOutcome.Failed -> {
                    errors += r.errors
                    // Network or key trouble hits every word alike; a bad clip for one word does not.
                    if (r.errors.any { "network" in it || "API key" in it }) break
                }
            }
        }
        // No retry loop: a word that failed waits for the next daily sync instead of burning tokens again now.
        return if (made.isNotEmpty()) SyncResult.Made(model, made) else SyncResult.Failed(errors, retryLater = false)
    }

    /** Once: deletes clips made with the spoken style cue, so the next sync remakes them. */
    private fun dropCueClips(context: Context) {
        val marker = File(dir(context), ".text-only-prompt")
        if (marker.exists()) return
        dir(context).listFiles()?.filter { it.lastModified() >= CUE_PROMPT_SINCE_MS }?.forEach { it.delete() }
        dir(context).mkdirs()
        marker.createNewFile()
    }

    private fun save(context: Context, word: String, pcm: ShortArray, rate: Int) {
        val base = File(dir(context), safeName(word))
        if (OpusWriter.write(File("$base.ogg"), pcm, rate)) return
        // shortcut: WAV is ~10x bigger than Opus; only used if this phone can't encode Opus.
        AudioRecorder.writeWav(File("$base.wav"), FloatArray(pcm.size) { pcm[it] / 32768f }, rate)
    }
}
