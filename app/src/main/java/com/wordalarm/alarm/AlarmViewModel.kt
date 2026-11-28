package com.wordalarm.alarm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wordalarm.audio.OpusWriter
import com.wordalarm.data.Prefs
import com.wordalarm.data.SessionRepository
import com.wordalarm.data.WordRepository
import com.wordalarm.rule.SentenceRule
import com.wordalarm.speech.AudioRecorder
import com.wordalarm.speech.OnDeviceRecognizer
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
    /** Dataset inflections of the keyword (irregular forms included). */
    val forms: List<String> = emptyList(),
    val recognizerStatus: String = "",
    /** True when the on-device recognizer can't be used, so typing is the only path. */
    val noRecognizer: Boolean = false,
    val recording: Boolean = false,
    val recordSeconds: Float = 0f,
    val level: Float = 0f,
    val transcribing: Boolean = false,
    val failedAttempts: Int = 0,
    val lastTranscript: String? = null,
    val lastMessage: String? = null,
    val done: Boolean = false,
) {
    val typingAllowed: Boolean get() = noRecognizer || failedAttempts >= MAX_SPOKEN_ATTEMPTS

    companion object {
        const val MAX_SPOKEN_ATTEMPTS = 3
        const val MAX_RECORD_SECONDS = 30

        /** Used only if the word database can't be read, so the alarm is never impossible to pass. */
        const val FALLBACK_WORD = "ephemeral"
        const val FALLBACK_MEANING = "lasting for a very short time"
    }
}

class AlarmViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val recorder = AudioRecorder()

    private val _state = MutableStateFlow(AlarmUiState())
    val state: StateFlow<AlarmUiState> = _state

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val word = runCatching { WordRepository(app).alarmWord(LocalDate.now()) }.getOrNull()
            _state.update {
                if (word != null) it.copy(keyword = word.word, meaning = word.meaning, forms = word.forms)
                else it.copy(keyword = AlarmUiState.FALLBACK_WORD, meaning = AlarmUiState.FALLBACK_MEANING)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            // Survives the process being killed mid-alarm, so the typed fallback doesn't reset.
            val attempts = prefs.alarmAttempts(LocalDate.now())
            _state.update { it.copy(failedAttempts = maxOf(it.failedAttempts, attempts)) }
        }
        if (!OnDeviceRecognizer.available(app)) {
            _state.update { it.copy(recognizerStatus = "No offline speech recognizer on this phone. Type your sentence.", noRecognizer = true) }
        }
    }

    fun startRecording() {
        val s = _state.value
        if (s.recording || s.transcribing || s.noRecognizer || s.done || s.keyword.isBlank()) return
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
            _state.update { it.copy(recording = false, transcribing = true) }
            // Kept for the evening Gemini feedback; the latest attempt (the passing one, if any) wins.
            withContext(Dispatchers.IO) { runCatching { saveAlarmClip(getApplication(), samples) } }
            val text = when (val r = OnDeviceRecognizer.transcribe(getApplication(), samples, hints = _state.value.let { listOf(it.keyword) + it.forms })) {
                is OnDeviceRecognizer.Result.Text -> r.text
                is OnDeviceRecognizer.Result.Unavailable -> {
                    _state.update {
                        it.copy(transcribing = false, noRecognizer = true, recognizerStatus = r.why + " Type your sentence.")
                    }
                    AlarmService.send(getApplication(), AlarmService.ACTION_RESUME_SOUND)
                    return@launch
                }
            }
            val result = _state.value.let { SentenceRule.check(text, it.keyword, it.forms) }
            if (result.passed) {
                _state.update { it.copy(transcribing = false, lastTranscript = text, lastMessage = "Passed. Good morning!") }
                finishAlarm()
            } else {
                _state.update {
                    it.copy(
                        transcribing = false,
                        lastTranscript = text.ifBlank { "(nothing heard)" },
                        failedAttempts = it.failedAttempts + 1,
                        lastMessage = result.reason,
                    )
                }
                prefs.setAlarmAttempts(LocalDate.now(), _state.value.failedAttempts)
                AlarmService.send(getApplication(), AlarmService.ACTION_RESUME_SOUND)
            }
        }
    }

    fun stopRecording() = recorder.stop()

    /** Returns null if the typed sentence passed, otherwise why it failed. */
    fun submitTyped(sentence: String): String? {
        val s = _state.value
        if (!s.typingAllowed) return "Typing unlocks after ${AlarmUiState.MAX_SPOKEN_ATTEMPTS} spoken attempts."
        if (s.keyword.isBlank()) return "Still loading today's word. Try again in a moment."
        val result = SentenceRule.check(sentence, s.keyword, s.forms)
        return if (result.passed) {
            finishAlarm()
            null
        } else {
            result.reason
        }
    }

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
