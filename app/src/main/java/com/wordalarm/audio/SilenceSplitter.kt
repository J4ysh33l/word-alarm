package com.wordalarm.audio

import kotlin.math.sqrt

/** Splits one TTS recording of N items into N clips at the N-1 longest silences. Pure, so it is unit-tested. */
object SilenceSplitter {
    private const val FRAME_MS = 20
    private const val KEEP_MS = 120 // silence kept around each clip so it doesn't start or end abruptly

    /**
     * Returns [n] clips, or null if the audio doesn't split cleanly: each clip must last
     * [minSec]..[maxSec] and every cut must sit in a silence of at least [minGapSec].
     */
    fun split(
        pcm: ShortArray,
        rate: Int,
        n: Int,
        minSec: Double = 1.5,
        maxSec: Double = 12.0,
        minGapSec: Double = 0.5,
    ): List<ShortArray>? {
        if (n < 1 || pcm.isEmpty()) return null
        val frame = rate * FRAME_MS / 1000
        val frames = pcm.size / frame
        if (frames == 0) return null
        val rms = DoubleArray(frames) { f ->
            var sum = 0.0
            for (i in f * frame until (f + 1) * frame) sum += pcm[i].toDouble() * pcm[i]
            sqrt(sum / frame)
        }
        // Silence is relative to how loud the speech is, so quiet or loud TTS both work.
        val loud = rms.sortedDescending()[frames / 10]
        if (loud < 300) return null // essentially no speech
        val silent = BooleanArray(frames) { rms[it] < loud * 0.05 }
        val firstVoiced = silent.indexOfFirst { !it }
        val lastVoiced = silent.indexOfLast { !it }

        // Silent runs strictly between speech: (start frame, length).
        val gaps = mutableListOf<Pair<Int, Int>>()
        var f = firstVoiced
        while (f <= lastVoiced) {
            if (silent[f]) {
                val start = f
                while (silent[f]) f++
                gaps += start to (f - start)
            } else {
                f++
            }
        }
        if (gaps.size < n - 1) return null
        val chosen = gaps.sortedByDescending { it.second }.take(n - 1)
        if (chosen.any { it.second * FRAME_MS / 1000.0 < minGapSec }) return null

        val keep = KEEP_MS / FRAME_MS
        val bounds = buildList {
            add(firstVoiced to 0)
            chosen.sortedBy { it.first }.forEach { add(it.first + it.second to it.first) }
            add(lastVoiced + 1 to 0)
        }
        // bounds[i].first = where clip i's speech starts; bounds[i+1].second = where it ends.
        val clips = (0 until n).map { i ->
            val startFrame = maxOf(0, bounds[i].first - keep)
            val endFrame = minOf(frames, (if (i == n - 1) bounds[i + 1].first else bounds[i + 1].second) + keep)
            pcm.copyOfRange(startFrame * frame, endFrame * frame)
        }
        val ok = clips.all { it.size.toDouble() / rate in minSec..maxSec }
        return if (ok) clips else null
    }
}
