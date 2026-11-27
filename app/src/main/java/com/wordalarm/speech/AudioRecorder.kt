package com.wordalarm.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/** Records 16 kHz mono audio as float samples. Caller must hold RECORD_AUDIO. */
class AudioRecorder {
    private val stopFlag = AtomicBoolean(false)

    fun stop() = stopFlag.set(true)

    /**
     * Blocks (call on a background dispatcher) until [stop] is called, the
     * coroutine is cancelled, or [maxSeconds] pass. [onLevel] gets the elapsed
     * seconds and a 0..1 loudness value about ten times a second.
     */
    @SuppressLint("MissingPermission")
    suspend fun record(maxSeconds: Int, onLevel: (elapsedSec: Float, level: Float) -> Unit = { _, _ -> }): FloatArray {
        stopFlag.set(false)
        val rate = SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            rate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, rate / 5 * 2),
        )
        check(rec.state == AudioRecord.STATE_INITIALIZED) { "Microphone could not be opened" }
        val out = ByteArrayOutputStream(rate * 2 * minOf(maxSeconds, 60))
        val chunk = ShortArray(rate / 10)
        val bytes = ByteBuffer.allocate(chunk.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        val maxSamples = rate.toLong() * maxSeconds
        var total = 0L
        try {
            rec.startRecording()
            while (!stopFlag.get() && total < maxSamples && currentCoroutineContext().isActive) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n <= 0) continue
                bytes.clear()
                var peak = 0
                for (i in 0 until n) {
                    bytes.putShort(chunk[i])
                    peak = maxOf(peak, kotlin.math.abs(chunk[i].toInt()))
                }
                out.write(bytes.array(), 0, n * 2)
                total += n
                onLevel(total.toFloat() / rate, peak / 32768f)
            }
        } finally {
            try { rec.stop() } catch (_: IllegalStateException) {}
            rec.release()
        }
        return pcm16ToFloat(out.toByteArray())
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        fun floatToPcm16(samples: FloatArray): ByteArray {
            val bb = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (s in samples) bb.putShort((s.coerceIn(-1f, 1f) * 32767).toInt().toShort())
            return bb.array()
        }

        fun pcm16ToFloat(pcm: ByteArray): FloatArray {
            val bb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            return FloatArray(bb.remaining()) { bb.get(it) / 32768f }
        }

        /** Saves samples as a 16-bit PCM WAV file. */
        fun writeWav(file: File, samples: FloatArray, rate: Int = SAMPLE_RATE) {
            file.parentFile?.mkdirs()
            val data = floatToPcm16(samples)
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray()); putInt(36 + data.size); put("WAVE".toByteArray())
                put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
                putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
                put("data".toByteArray()); putInt(data.size)
            }
            RandomAccessFile(file, "rw").use {
                it.setLength(0)
                it.write(header.array())
                it.write(data)
            }
        }

        /** Reads a WAV written by [writeWav] (16-bit mono PCM, 44-byte header). */
        fun readWav(file: File): FloatArray {
            val bytes = file.readBytes()
            return pcm16ToFloat(bytes.copyOfRange(44, bytes.size))
        }
    }
}
