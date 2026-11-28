package com.wordalarm.evening

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wordalarm.SyncJob
import com.wordalarm.alarm.AlarmViewModel
import com.wordalarm.audio.OpusWriter
import com.wordalarm.audio.Pitch
import com.wordalarm.data.EveningPlan
import com.wordalarm.data.SessionDay
import com.wordalarm.data.SessionRepository
import com.wordalarm.speech.AudioRecorder
import kotlinx.coroutines.Dispatchers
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
    /** Set once the clip is saved: open its result screen. */
    val savedDay: LocalDate? = null,
) {
    companion object {
        const val MAX_SECONDS = 60
        const val MIN_SECONDS = 10
        val SAVE_STEPS = listOf("Analysing pitch", "Compressing audio (Opus)", "Saving the session")
    }
}

class EveningViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SessionRepository(app)
    private val recorder = AudioRecorder()
    private val _state = MutableStateFlow(EveningUiState())
    val state: StateFlow<EveningUiState> = _state

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val day = SessionDay.of(LocalDateTime.now())
            runCatching { (repo.get(day) != null) to repo.plan(day) }
                .onSuccess { (done, plan) -> _state.update { it.copy(plan = plan, alreadyDone = done) } }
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
            _state.update { it.copy(recording = false, saving = true, saveStep = 0, savedSeconds = seconds) }
            try {
                withContext(Dispatchers.Default) { save(plan, samples) }
                SyncJob.runNow(getApplication())
                _state.update { it.copy(saving = false, savedDay = plan.day) }
            } catch (t: Throwable) {
                _state.update { it.copy(saving = false, message = "Couldn't save the recording: ${t.message}") }
            }
        }
    }

    fun stop() = recorder.stop()

    private fun save(plan: EveningPlan, samples: FloatArray) {
        val app = getApplication<Application>()
        val rate = AudioRecorder.SAMPLE_RATE
        val pitch = Pitch.contour(samples, rate)
        val mono = Pitch.monotone(pitch)
        _state.update { it.copy(saveStep = 1) }
        val dir = File(app.filesDir, "recordings")
        val ogg = File(dir, "evening-${plan.day}.ogg")
        val pcm = ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
        val clip = if (OpusWriter.write(ogg, pcm, rate)) ogg else File(dir, "evening-${plan.day}.wav").also {
            AudioRecorder.writeWav(it, samples, rate) // this phone can't encode Opus
        }
        _state.update { it.copy(saveStep = 2) }
        val alarm = AlarmViewModel.alarmClip(app, plan.day)
        SessionRepository(app).saveRecording(plan, clip.path, alarm?.path, pitch, mono)
    }

    override fun onCleared() = recorder.stop()
}
