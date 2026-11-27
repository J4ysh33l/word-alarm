package com.wordalarm.speech

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.coroutines.resume

/**
 * Android's on-device speech recognizer, fed audio we recorded ourselves
 * (EXTRA_AUDIO_SOURCE). Nothing leaves the phone, and we keep the clip.
 * The language is the phone's default locale.
 */
object OnDeviceRecognizer {

    sealed interface Result {
        /** Empty when nothing was understood. */
        data class Text(val text: String) : Result
        /** The recognizer can't be used (missing, language not downloaded, broken). */
        data class Unavailable(val why: String) : Result
    }

    fun available(context: Context): Boolean = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    /** Transcribes 16 kHz mono [samples]. Gives up after [timeoutMs]. */
    suspend fun transcribe(context: Context, samples: FloatArray, timeoutMs: Long = 20_000): Result {
        if (!available(context)) return Result.Unavailable("This phone has no on-device speech recognizer.")
        val pcm = AudioRecorder.floatToPcm16(samples)
        return withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.Main) { recognize(context, pcm) }
        } ?: Result.Unavailable("The speech recognizer did not answer.")
    }

    private suspend fun recognize(context: Context, pcm: ByteArray): Result = suspendCancellableCoroutine { cont ->
        val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
        val sr = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        val main = Handler(Looper.getMainLooper())
        fun cleanup() {
            sr.destroy()
            runCatching { readEnd.close() }
        }
        fun finish(r: Result) {
            cleanup()
            if (cont.isActive) cont.resume(r)
        }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: android.os.Bundle?) {
                val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                finish(Result.Text(best.orEmpty().trim()))
            }

            override fun onError(error: Int) = finish(
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Result.Text("")
                    else -> Result.Unavailable("Speech recognizer error: ${errorName(error)}")
                },
            )

            override fun onReadyForSpeech(params: android.os.Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onPartialResults(partialResults: android.os.Bundle?) = Unit
            override fun onEvent(eventType: Int, params: android.os.Bundle?) = Unit
        })
        sr.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, AudioRecorder.SAMPLE_RATE),
        )
        // Writing blocks until the recognizer reads, so it runs off the main thread. Closing = end of audio.
        thread(name = "recognizer-feed") {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { it.write(pcm) }
            } catch (_: IOException) {
                // Recognizer stopped reading early (error or cancel); onError reports it.
            }
        }
        cont.invokeOnCancellation { main.post { cleanup() } }
    }

    /**
     * Whether the phone's default language can be recognised offline. If the language pack
     * is missing but downloadable, asks the system to download it. [onResult] runs on the main thread.
     */
    fun checkLanguage(context: Context, onResult: (String) -> Unit) {
        if (!available(context)) {
            onResult("No on-device speech recognizer on this phone. The alarm will ask you to type.")
            return
        }
        val main = Handler(Looper.getMainLooper())
        val sr = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        val lang = java.util.Locale.getDefault().toLanguageTag()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        val executor = Executors.newSingleThreadExecutor()
        fun done(msg: String) {
            main.post { sr.destroy(); executor.shutdown(); onResult(msg) }
        }
        sr.checkRecognitionSupport(intent, executor, object : RecognitionSupportCallback {
            override fun onSupportResult(s: RecognitionSupport) {
                when {
                    s.installedOnDeviceLanguages.any { it.equals(lang, true) } ->
                        done("Offline speech ready ($lang).")
                    s.pendingOnDeviceLanguages.any { it.equals(lang, true) } ->
                        done("Offline speech for $lang is downloading. Check again in a few minutes.")
                    s.supportedOnDeviceLanguages.any { it.equals(lang, true) } -> {
                        main.post { sr.triggerModelDownload(intent) }
                        done("Started downloading offline speech for $lang. Check again in a few minutes.")
                    }
                    else -> done(
                        "Offline speech doesn't support $lang. Installed: " +
                            s.installedOnDeviceLanguages.ifEmpty { listOf("none") }.joinToString(),
                    )
                }
            }

            override fun onError(error: Int) = done("Couldn't check offline speech: ${errorName(error)}")
        })
    }

    private fun errorName(code: Int) = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "audio"
        SpeechRecognizer.ERROR_CLIENT -> "client"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "permissions"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "busy"
        SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "service"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "language not supported"
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "language not downloaded"
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "too many requests"
        else -> "code $code"
    }
}
