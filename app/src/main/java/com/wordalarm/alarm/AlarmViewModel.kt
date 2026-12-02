package com.wordalarm.alarm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wordalarm.SyncJob
import com.wordalarm.audio.OpusWriter
import com.wordalarm.data.SessionRepository
import com.wordalarm.data.WordRepository
import com.wordalarm.speech.AudioRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

data class AlarmUiState(
    /** Yesterday's word. Blank until loaded from the word database. */
    val keyword: String = "",
    val meaning: String = "",
    val tier: Int = 1,
    val recording: Boolean = false,
    val recordSeconds: Float = 0f,
    val level: Float = 0f,
    val lastMessage: String? = null,
    val done: Boolean = false,
) {
    companion object {
        const val MAX_RECORD_SECONDS = 30

        /** Used only if the word database can't be read, so the alarm always has a word to show. */
        const val FALLBACK_WORD = "ephemeral"
        const val FALLBACK_MEANING = "lasting for a very short time"
    }
}

/**
 * Any recording stops the alarm. The sentence is saved and reviewed by Gemini later
 * (when online), which scores it and adds points to the day.
 */
class AlarmViewModel(app: Application) : AndroidViewModel(app) {
    private val recorder = AudioRecorder()

    private val _state = MutableStateFlow(AlarmUiState())
    val state: StateFlow<AlarmUiState> = _state

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val word = runCatching { WordRepository(app).alarmWord(LocalDate.now()) }.getOrNull()
            _state.update {
                if (word != null) it.copy(keyword = word.word, meaning = word.meaning, tier = word.tier)
                else it.copy(keyword = AlarmUiState.FALLBACK_WORD, meaning = AlarmUiState.FALLBACK_MEANING)
            }
        }
    }

    fun startRecording() {
        val s = _state.value
        if (s.recording || s.done || s.keyword.isBlank()) return
        AlarmService.send(getApplication(), AlarmService.ACTION_PAUSE_SOUND)
        _state.update { it.copy(recording = true, recordSeconds = 0f, level = 0f, lastMessage = null) }
        viewModelScope.launch {
            val samples = try {
                withContext(Dispatchers.IO) {
                    recorder.record(AlarmUiState.MAX_RECORD_SECONDS) { sec, level ->
                        _state.update { it.copy(recordSeconds = sec, level = level) }
                    }
                }
            } catch (t: Throwable) {
                _state.update { it.copy(recording = false, lastMessage = "Recording failed: ${t.message}") }
                AlarmService.send(getApplication(), AlarmService.ACTION_RESUME_SOUND)
                return@launch
            }
            val day = LocalDate.now()
            withContext(Dispatchers.IO) {
                runCatching {
                    saveAlarmClip(getApplication(), samples, day)
                    alarmClip(getApplication(), day)?.let {
                        SessionRepository(getApplication()).saveAlarmClip(day, s.keyword, s.tier, it.path)
                    }
                }
            }
            SyncJob.runNow(getApplication())
            finishAlarm()
        }
    }

    fun stopRecording() = recorder.stop()

    fun emergencyDismiss() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { SessionRepository(getApplication()).recordBreak() } }
            finishAlarm()
        }
    }

    private fun finishAlarm() {
        AlarmService.send(getApplication(), AlarmService.ACTION_STOP)
        _state.update { it.copy(done = true) }
    }

    override fun onCleared() {
        recorder.stop()
    }

    companion object {
        private fun base(context: android.content.Context, day: LocalDate) = File(context.filesDir, "recordings/alarm-$day")

        /** Saves this morning's alarm sentence as Opus (WAV if the phone can't encode Opus). */
        fun saveAlarmClip(context: android.content.Context, samples: FloatArray, day: LocalDate = LocalDate.now()) {
            val b = base(context, day)
            val pcm = ShortArray(samples.size) { (samples[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
            if (OpusWriter.write(File("$b.ogg"), pcm, AudioRecorder.SAMPLE_RATE)) {
                File("$b.wav").delete()
            } else {
                AudioRecorder.writeWav(File("$b.wav"), samples)
            }
        }

        /** The alarm sentence saved on [day], or null. */
        fun alarmClip(context: android.content.Context, day: LocalDate): File? =
            listOf("ogg", "wav").map { File("${base(context, day)}.$it") }.firstOrNull { it.exists() }
    }
}
