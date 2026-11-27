package com.wordalarm.speech

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig

/**
 * Offline speech-to-text through sherpa-onnx. Both models go through the same
 * [OfflineRecognizer]; only the model config differs.
 *
 * Loading takes seconds and hundreds of MB, so create one, reuse it, and call
 * [close] when done. Not thread-safe: use from one thread at a time.
 */
class SpeechEngine private constructor(
    val kind: ModelKind,
    private val recognizer: OfflineRecognizer,
) : AutoCloseable {

    /** [samples] are mono floats in [-1, 1] at [sampleRate] Hz. */
    fun transcribe(samples: FloatArray, sampleRate: Int = SAMPLE_RATE): String {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, sampleRate)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    override fun close() = recognizer.release()

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val NUM_THREADS = 4

        fun load(store: ModelStore, kind: ModelKind): SpeechEngine {
            require(store.isComplete(kind)) { "${kind.label} is not fully imported" }
            fun path(name: String) = store.file(kind, name).absolutePath

            val modelConfig = when (kind) {
                ModelKind.PARAKEET -> OfflineModelConfig(
                    transducer = OfflineTransducerModelConfig(
                        encoder = path("encoder.int8.onnx"),
                        decoder = path("decoder.int8.onnx"),
                        joiner = path("joiner.int8.onnx"),
                    ),
                    tokens = path("tokens.txt"),
                    modelType = "nemo_transducer",
                    numThreads = NUM_THREADS,
                    provider = "cpu",
                    debug = false,
                )
                ModelKind.WHISPER -> OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = path("base.en-encoder.int8.onnx"),
                        decoder = path("base.en-decoder.int8.onnx"),
                        language = "en",
                        task = "transcribe",
                    ),
                    tokens = path("base.en-tokens.txt"),
                    modelType = "whisper",
                    numThreads = NUM_THREADS,
                    provider = "cpu",
                    debug = false,
                )
            }
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig,
                decodingMethod = "greedy_search",
            )
            // A null AssetManager makes sherpa-onnx read the model from plain file paths.
            return SpeechEngine(kind, OfflineRecognizer(assetManager = null, config = config))
        }
    }
}
