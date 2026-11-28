package com.wordalarm.ui

import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.wordalarm.audio.WordAudio
import com.wordalarm.data.Word

/**
 * Plays a word's pre-made Gemini audio, or reads "word. sentence" with Android's built-in
 * text-to-speech when there is none yet. Returns the play function.
 */
@Composable
fun rememberWordPlayer(): (Word) -> Unit {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<Any>(2) } // [0] = MediaPlayer, [1] = TextToSpeech
    DisposableEffect(Unit) {
        onDispose {
            (holder[0] as? MediaPlayer)?.release()
            (holder[1] as? TextToSpeech)?.shutdown()
        }
    }
    return remember {
        { word: Word ->
            (holder[0] as? MediaPlayer)?.release()
            holder[0] = null
            val file = WordAudio.find(context, word.word)
            val played = file != null && runCatching {
                holder[0] = MediaPlayer().apply {
                    setDataSource(file.path)
                    prepare()
                    start()
                }
            }.isSuccess
            if (!played) {
                val text = "${word.word}. ${word.example}"
                val existing = holder[1] as? TextToSpeech
                if (existing != null) {
                    existing.speak(text, TextToSpeech.QUEUE_FLUSH, null, word.word)
                } else {
                    lateinit var tts: TextToSpeech
                    tts = TextToSpeech(context) { status ->
                        if (status == TextToSpeech.SUCCESS) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, word.word)
                    }
                    holder[1] = tts
                }
            }
        }
    }
}

/** Plays an audio file (a saved clip); playing another stops the previous one. */
@Composable
fun rememberClipPlayer(): (String) -> Unit {
    val holder = remember { arrayOfNulls<MediaPlayer>(1) }
    DisposableEffect(Unit) { onDispose { holder[0]?.release() } }
    return remember {
        { path: String ->
            holder[0]?.release()
            holder[0] = runCatching {
                MediaPlayer().apply {
                    setDataSource(path)
                    prepare()
                    start()
                }
            }.getOrNull()
        }
    }
}

/** Speaks any short text (a synonym, say) with Android's built-in text-to-speech. Returns the speak function. */
@Composable
fun rememberSpeaker(): (String) -> Unit {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<TextToSpeech>(1) }
    DisposableEffect(Unit) { onDispose { holder[0]?.shutdown() } }
    return remember {
        { text: String ->
            val existing = holder[0]
            if (existing != null) {
                existing.speak(text, TextToSpeech.QUEUE_FLUSH, null, text)
            } else {
                lateinit var tts: TextToSpeech
                tts = TextToSpeech(context) { status ->
                    if (status == TextToSpeech.SUCCESS) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, text)
                }
                holder[0] = tts
            }
        }
    }
}
