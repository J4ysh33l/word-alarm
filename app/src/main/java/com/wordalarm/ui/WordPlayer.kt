package com.wordalarm.ui

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.wordalarm.audio.WordAudio
import com.wordalarm.data.Word

/**
 * One short sound at a time (a word, a synonym, a voice demo), with [playing] telling buttons
 * what is on so they can show pause. Tapping the same thing again stops it; another one replaces it.
 */
@Stable
class AudioPlayer(private val context: Context) {
    /** Key of what is playing now, or null. */
    var playing by mutableStateOf<String?>(null)
        private set

    private var media: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending: Pair<String, String>? = null
    private val main = Handler(Looper.getMainLooper())

    fun stop() {
        media?.release()
        media = null
        tts?.stop()
        pending = null
        playing = null
    }

    /** Plays a file; the same [key] again stops it. False if the file couldn't be played. */
    fun toggleFile(key: String, path: String): Boolean {
        if (playing == key) { stop(); return true }
        stop()
        media = runCatching {
            MediaPlayer().apply {
                setDataSource(path)
                setOnCompletionListener { if (playing == key) stop() }
                prepare()
                start()
            }
        }.getOrNull()
        if (media != null) playing = key
        return media != null
    }

    /** Reads [text] with Android's built-in text-to-speech; the same [key] again stops it. */
    fun toggleSpeech(key: String, text: String) {
        if (playing == key) return stop()
        stop()
        playing = key
        val t = tts
        if (t != null && ttsReady) {
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, key)
            return
        }
        pending = key to text
        if (t != null) return // still starting: it speaks [pending] when ready
        tts = TextToSpeech(context) { status ->
            main.post {
                ttsReady = status == TextToSpeech.SUCCESS
                val p = pending
                pending = null
                if (!ttsReady) { if (playing == p?.first) playing = null; return@post }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) { main.post { if (playing == id) playing = null } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { main.post { if (playing == id) playing = null } }
                })
                if (p != null && playing == p.first) tts?.speak(p.second, TextToSpeech.QUEUE_FLUSH, null, p.first)
            }
        }
    }

    fun wordKey(w: Word) = "word:${w.word}"

    /** The word's pre-made Gemini audio, or "word. sentence" read by the phone when there is none. */
    fun toggleWord(w: Word) {
        val file = WordAudio.find(context, w.word)
        if (file != null && toggleFile(wordKey(w), file.path)) return
        toggleSpeech(wordKey(w), "${w.word}. ${w.example}")
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }
}

@Composable
fun rememberAudioPlayer(): AudioPlayer {
    val context = LocalContext.current.applicationContext
    val player = remember { AudioPlayer(context) }
    DisposableEffect(player) { onDispose { player.release() } }
    return player
}
