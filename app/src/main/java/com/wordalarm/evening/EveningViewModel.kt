package com.wordalarm.evening

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wordalarm.SyncJob
import com.wordalarm.WordAlarmApp
import com.wordalarm.alarm.AlarmViewModel
import com.wordalarm.audio.OpusWriter
import com.wordalarm.audio.Pitch
import com.wordalarm.data.EveningPlan
import com.wordalarm.data.SessionDay
import com.wordalarm.data.SessionRepository
import com.wordalarm.speech.AudioRecorder
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

data class EveningUiState(
    val plan: EveningPlan? = null,
    val loadError: String? = null,
    val alreadyDone: Boolean = false,
    /** Practice attempts left today, once the day's clip is sent (feedback only, no points). */
    val practiceLeft: Int = 0,
    val recording: Boolean = false,
    val seconds: Float = 0f,
    val level: Float = 0f,
    val saving: Boolean = false,
    /** While saving: index into [SAVE_STEPS] of the step in progress. */
    val saveStep: Int = 0,
    /** Length of the clip being saved, for the time estimate. */
    val savedSeconds: Float = 0f,
    val message: String? = null,
    /** True once the + button found no more past words to add. */
    val noMoreReviews: Boolean = false,
    /** A finished recording waiting for Send or Record again; a WAV in the cache for listening back. */
    val draftPath: String? = null,
    /** Set once the clip is saved: open its result screen. */
    val savedDay: LocalDate? = null,
) {
    companion object {
        const val MAX_SECONDS = 120
        const val MIN_SECONDS = 10
        val SAVE_STEPS = listOf("Saving the clip", "Queuing upload", "Analysing pitch")
    }
}

class EveningViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SessionRepository(app)
    private val recorder = AudioRecorder()
    private val _state = MutableStateFlow(EveningUiState())
    private var draft: FloatArray? = null
    // Started the moment recording stops, so they run while the speaker listens back. App scope: they
    // must finish even if this screen closes right after Send.
    private var encoded: Deferred<File?>? = null
    private var pitched: Deferred<FloatArray>? = null
    private val draftFile = File(app.cacheDir, "evening-draft.wav")
    val state: StateFlow<EveningUiState> = _state

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val day = SessionDay.of(LocalDateTime.now())
            runCatching {
                val sent = repo.get(day)
                val plan = repo.plan(day)
                // Practice uses the words of the clip that was sent, including any added with +.
                val words = com.wordalarm.data.WordRepository(app)
                (sent != null) to (sent?.let { plan.copy(reviews = it.reviews.mapNotNull(words::load)) } ?: plan)
            }
                .onSuccess { (done, plan) -> _state.update { it.copy(plan = plan, alreadyDone = done, practiceLeft = Practice.left(app, day)) } }
                .onFailure { e -> _state.update { it.copy(loadError = e.message ?: e.toString()) } }
        }
    }

    /** Adds one more past word for revision (before recording). Its points count like any review word. */
    fun addReview() {
        val plan = _state.value.plan ?: return
        if (_state.value.recording || _state.value.saving || plan.reviews.size >= com.wordalarm.data.Review.MAX_REVIEWS) return
        viewModelScope.launch(Dispatchers.IO) {
            val w = runCatching { repo.extraReview(plan) }.getOrNull()
            _state.update { s ->
                if (w == null) s.copy(noMoreReviews = true)
                else s.copy(plan = s.plan?.let { it.copy(reviews = it.reviews + w) })
            }
        }
    }

    fun record() {
        val plan = _state.value.plan ?: return
        if (_state.value.recording || _state.value.saving) return
        discardDraft()
        _state.update { it.copy(recording = true, seconds = 0f, level = 0f, message = null) }
        viewModelScope.launch {
            val samples = try {
                withContext(Dispatchers.IO) {
                    recorder.record(EveningUiState.MAX_SECONDS) { sec, level -> _state.update { it.copy(seconds = sec, level = level) } }
                }
            } catch (t: Throwable) {
                _state.update { it.copy(recording = false, message = "Recording failed: ${t.message}") }
                return@launch
            }
            val seconds = samples.size.toFloat() / AudioRecorder.SAMPLE_RATE
            if (seconds < EveningUiState.MIN_SECONDS) {
                _state.update { it.copy(recording = false, message = "Too short (%.0f s). Speak for at least %d seconds.".format(seconds, EveningUiState.MIN_SECONDS)) }
                return@launch
            }
            // Hold it as a draft: the speaker listens back, then sends it or records again.
            draft = samples
            val app = getApplication<Application>()
            val ogg = File(app.cacheDir, "evening-draft-${System.nanoTime()}.ogg")
            encoded = WordAlarmApp.scope.async { runCatching { encode(ogg, samples) }.getOrNull() }
            pitched = WordAlarmApp.scope.async { runCatching { Pitch.contour(samples, AudioRecorder.SAMPLE_RATE) }.getOrDefault(FloatArray(0)) }
            try {
                withContext(Dispatchers.IO) { AudioRecorder.writeWav(draftFile, samples) }
            } catch (t: Throwable) {
                // Playback only: the clip can still be sent without listening back.
                _state.update { it.copy(message = "Can't play it back (${t.message}), but you can still send it.") }
            }
            _state.update { it.copy(recording = false, draftPath = draftFile.path) }
        }
    }

    /** Saves the draft and queues it for scoring; after the day's clip, scores it as practice instead. */
    fun send() {
        val plan = _state.value.plan ?: return
        val samples = draft ?: return
        val enc = encoded ?: return
        val pit = pitched ?: return
        if (_state.value.saving) return
        if (_state.value.alreadyDone) return sendPractice(plan.day, samples)
        val seconds = samples.size.toFloat() / AudioRecorder.SAMPLE_RATE
        _state.update { it.copy(saving = true, saveStep = 0, savedSeconds = seconds) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.Default) { save(plan, samples, enc, pit) }
                encoded = null // save() owns the Opus file now; discardDraft must not delete it
                discardDraft()
                _state.update { it.copy(saving = false, savedDay = plan.day, alreadyDone = true, practiceLeft = Practice.MAX_PER_DAY) }
            } catch (t: Throwable) {
                _state.update { it.copy(saving = false, message = "Couldn't save the recording: ${t.message}") }
            }
        }
    }

    private fun sendPractice(day: LocalDate, samples: FloatArray) {
        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching {
                    val s = repo.get(day) ?: return@runCatching "Tonight's session is missing."
                    Practice.score(getApplication(), s, samples)
                }.getOrElse { it.message ?: it.toString() }
            }
            if (err == null) {
                discardDraft()
                _state.update { it.copy(saving = false, practiceLeft = it.practiceLeft - 1, savedDay = day) }
            } else {
                // Keep the draft so it can be sent again.
                _state.update { it.copy(saving = false, message = "Practice not scored: $err") }
            }
        }
    }

    /** Called once the result screen opened, so coming back here doesn't jump there again. */
    fun resultShown() = _state.update { it.copy(savedDay = null) }

    private fun discardDraft() {
        draft = null
        pitched = null
        // An encode can't be stopped mid-way: let it finish, then delete its file (a no-op once Send moved it).
        encoded?.let { e -> WordAlarmApp.scope.launch { runCatching { e.await()?.delete() } } }
        encoded = null
        draftFile.delete()
        _state.update { it.copy(draftPath = null) }
    }

    fun stop() = recorder.stop()

    /** Opus-encodes [samples] into [out]; null if this phone can't encode Opus. */
    private fun encode(out: File, samples: FloatArray): File? {
        val start = System.currentTimeMillis()
        val pcm = ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
        return out.takeIf { OpusWriter.write(it, pcm, AudioRecorder.SAMPLE_RATE) }
            .also { Log.i("Evening", "Opus: %.0f s of audio in %d ms".format(samples.size.toFloat() / AudioRecorder.SAMPLE_RATE, System.currentTimeMillis() - start)) }
    }

    /**
     * Saves the clip and queues the upload first, then the pitch graph, so analysis never delays scoring.
     * If compression isn't done yet, the WAV is saved and uploaded instead, and swapped for the Opus file once ready.
     */
    private suspend fun save(plan: EveningPlan, samples: FloatArray, encoded: Deferred<File?>, pitched: Deferred<FloatArray>) {
        val app = getApplication<Application>()
        val repo = SessionRepository(app)
        val dir = File(app.filesDir, "recordings").apply { mkdirs() }
        val compressed = encoded.isCompleted
        val draftOgg = if (compressed) encoded.await() else null
        val clip = if (draftOgg != null) {
            File(dir, "evening-${plan.day}.ogg").also { draftOgg.copyTo(it, overwrite = true); draftOgg.delete() }
        } else {
            // Still compressing, or this phone can't encode Opus.
            File(dir, "evening-${plan.day}.wav").also { AudioRecorder.writeWav(it, samples, AudioRecorder.SAMPLE_RATE) }
        }
        _state.update { it.copy(saveStep = 1) }
        val alarm = AlarmViewModel.alarmClip(app, plan.day)
        // Usually done by now (it started when recording stopped); if not, save without it and fill it in below.
        val early = if (pitched.isCompleted) pitched.await() else FloatArray(0)
        repo.saveRecording(plan, clip.path, alarm?.path, early, Pitch.monotone(early))
        SyncJob.runNow(app)
        if (!compressed) WordAlarmApp.scope.launch { runCatching { encoded.await()?.let { ScoringSync.replaceClip(app, plan.day, clip, it) } } }
        _state.update { it.copy(saveStep = 2) }
        if (early.isEmpty()) {
            // shortcut: if the app dies here the clip keeps an empty pitch graph until "Recalculate pitch" on its result.
            val pitch = pitched.await()
            repo.updatePitch(plan.day, pitch, Pitch.monotone(pitch))
        }
    }

    override fun onCleared() {
        recorder.stop()
        draftFile.delete()
    }
}
