package com.wordalarm.alarm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wordalarm.PlaceholderWord
import com.wordalarm.data.Prefs
import com.wordalarm.rule.SentenceRule
import com.wordalarm.speech.AudioRecorder
import com.wordalarm.speech.ModelStore
import com.wordalarm.speech.SpeechEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AlarmUiState(
    val keyword: String = PlaceholderWord.WORD,
    val modelStatus: String = "Loading speech model…",
    val engineReady: Boolean = false,
    /** True when no model is available, so typing is the only path. */
    val noModel: Boolean = false,
    val recording: Boolean = false,
    val recordSeconds: Float = 0f,
    val level: Float = 0f,
    val transcribing: Boolean = false,
    val failedAttempts: Int = 0,
    val lastTranscript: String? = null,
    val lastMessage: String? = null,
    val done: Boolean = false,
) {
    val typingAllowed: Boolean get() = noModel || failedAttempts >= MAX_SPOKEN_ATTEMPTS

    companion object {
        const val MAX_SPOKEN_ATTEMPTS = 3
        const val MAX_RECORD_SECONDS = 15
    }
}

class AlarmViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val store = ModelStore(app)
    private val recorder = AudioRecorder()
    private var engine: SpeechEngine? = null

    private val _state = MutableStateFlow(AlarmUiState())
    val state: StateFlow<AlarmUiState> = _state

    init {
        viewModelScope.launch(Dispatchers.Default) {
            val kind = store.preferred(prefs.preferWhisper.first())
            if (kind == null) {
                _state.update { it.copy(modelStatus = "No speech model imported. Type your sentence.", noModel = true) }
                return@launch
            }
            try {
                engine = SpeechEngine.load(store, kind)
                _state.update { it.copy(modelStatus = "Using ${kind.label}", engineReady = true) }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(modelStatus = "Speech model failed to load (${t.message}). Type your sentence.", noModel = true)
                }
            }
        }
    }

    fun startRecording() {
        val s = _state.value
        if (s.recording || s.transcribing || !s.engineReady || s.done) return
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
            val text = try {
                withContext(Dispatchers.Default) { engine!!.transcribe(samples) }
            } catch (t: Throwable) {
                _state.update { it.copy(transcribing = false, lastMessage = "Transcription failed: ${t.message}") }
                AlarmService.send(getApplication(), AlarmService.ACTION_RESUME_SOUND)
                return@launch
            }
            val result = SentenceRule.check(text, _state.value.keyword)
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
                AlarmService.send(getApplication(), AlarmService.ACTION_RESUME_SOUND)
            }
        }
    }

    fun stopRecording() = recorder.stop()

    /** Returns null if the typed sentence passed, otherwise why it failed. */
    fun submitTyped(sentence: String): String? {
        if (!_state.value.typingAllowed) return "Typing unlocks after ${AlarmUiState.MAX_SPOKEN_ATTEMPTS} spoken attempts."
        val result = SentenceRule.check(sentence, _state.value.keyword)
        return if (result.passed) {
            finishAlarm()
            null
        } else {
            result.reason
        }
    }

    fun emergencyDismiss() {
        viewModelScope.launch {
            prefs.recordEmergencyDismiss()
            finishAlarm()
        }
    }

    private fun finishAlarm() {
        AlarmService.send(getApplication(), AlarmService.ACTION_STOP)
        _state.update { it.copy(done = true) }
    }

    override fun onCleared() {
        recorder.stop()
        engine?.close()
        engine = null
    }
}
