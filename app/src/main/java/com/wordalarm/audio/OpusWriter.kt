package com.wordalarm.audio

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Encodes 16-bit mono PCM to an Ogg Opus file with the platform encoder. */
object OpusWriter {
    private const val TIMEOUT_US = 10_000L

    /** Returns false if encoding failed (no file is left behind); the caller can keep WAV instead. */
    fun write(file: File, pcm: ShortArray, rate: Int, bitRate: Int = 24_000): Boolean {
        if (pcm.isEmpty()) return false
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        val ok = runCatching { encode(tmp, pcm, rate, bitRate) }.isSuccess && tmp.length() > 0
        if (ok && tmp.renameTo(file)) return true
        tmp.delete()
        return false
    }

    private fun encode(out: File, pcm: ShortArray, rate: Int, bitRate: Int) {
        val bytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            .also { b -> pcm.forEach { b.putShort(it) } }.array()
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, rate, 1).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
        var track = -1
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var offset = 0
            var inputDone = false
            val deadline = System.currentTimeMillis() + 30_000
            while (System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!.apply { clear() }
                        val n = minOf(buf.remaining(), bytes.size - offset)
                        buf.put(bytes, offset, n)
                        val ptsUs = offset / 2 * 1_000_000L / rate
                        offset += n
                        inputDone = offset >= bytes.size
                        codec.queueInputBuffer(i, 0, n, ptsUs, if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    }
                }
                // Drain every packet that's ready. Taking one 20 ms packet per pass, with a 10 ms input wait
                // in between, made a 2 min clip take tens of seconds.
                while (true) {
                    val o = codec.dequeueOutputBuffer(info, if (inputDone) TIMEOUT_US else 0)
                    if (o == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                    } else if (o >= 0) {
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!isConfig && info.size > 0 && track >= 0) {
                            val ob = codec.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }
                            muxer.writeSampleData(track, ob, info)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
            error("Opus encoding timed out")
        } finally {
            runCatching { codec.stop() }
            codec.release()
            try {
                if (track >= 0) muxer.stop() // writes the final page; a failure here means a broken file
            } finally {
                muxer.release()
            }
        }
    }
}
