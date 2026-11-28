package com.wordalarm.audio

import com.wordalarm.gemini.WordAudioTts
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlin.math.PI
import kotlin.math.sin

class SilenceSplitterTest {
    private val rate = 24_000

    private fun tone(sec: Double) = ShortArray((sec * rate).toInt()) { (8000 * sin(2 * PI * 220 * it / rate)).toInt().toShort() }
    private fun quiet(sec: Double) = ShortArray((sec * rate).toInt()) { if (it % 2 == 0) 20 else -20 } // light noise floor

    /** Word (0.8 s), short pause (0.6 s), sentence (3 s), then a long gap between items. */
    private fun items(n: Int, gap: Double = 3.0): ShortArray {
        val parts = mutableListOf(quiet(0.4))
        repeat(n) { i ->
            parts += tone(0.8); parts += quiet(0.6); parts += tone(3.0)
            if (i < n - 1) parts += quiet(gap)
        }
        parts += quiet(0.5)
        return parts.reduce { a, b -> a + b }
    }

    @Test fun splitsSevenItemsAtTheLongGaps() {
        val clips = SilenceSplitter.split(items(7), rate, 7)!!
        assertEquals(7, clips.size)
        // Each clip keeps word + short pause + sentence (4.4 s) plus a little padding.
        clips.forEach { assertTrue(it.size.toDouble() / rate in 4.4..5.0) }
    }

    @Test fun singleItemIsWhollyKept() {
        val clips = SilenceSplitter.split(items(1), rate, 1)!!
        assertEquals(1, clips.size)
    }

    @Test fun rejectsTooFewGaps() {
        // Only 3 items but 7 expected: would have to cut inside items -> clips too short.
        assertNull(SilenceSplitter.split(items(3), rate, 7))
    }

    @Test fun rejectsWhenTtsIgnoredTheLongPauses() {
        // Items only 0.3 s apart: the longest gaps are the 0.6 s word/sentence pauses, so the cuts
        // land inside items and the first clip (just the word) is under 1.5 s.
        assertNull(SilenceSplitter.split(items(3, gap = 0.3), rate, 3))
    }

    @Test fun rejectsSilence() {
        assertNull(SilenceSplitter.split(quiet(10.0), rate, 2))
    }

    private fun ttsResponse(pcm: ShortArray): JSONObject {
        val bytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN).also { b -> pcm.forEach { b.putShort(it) } }.array()
        val part = JSONObject().put(
            "inlineData",
            JSONObject().put("mimeType", "audio/L16;codec=pcm;rate=24000").put("data", Base64.getEncoder().encodeToString(bytes)),
        )
        return JSONObject().put(
            "candidates",
            JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray().put(part)))),
        )
    }

    @Test fun ttsParseDecodesOneWord() {
        val clips = WordAudioTts.parse(ttsResponse(items(1)))
        assertNotNull(clips)
        assertEquals(24_000, clips!!.rate)
        assertEquals(1, clips.clips.size)
    }

    @Test fun ttsParseKeepsAudioItCannotTrim() {
        // Two items with no clean gap still count as one clip: paid-for audio is kept, not re-requested.
        assertNotNull(WordAudioTts.parse(ttsResponse(items(2, gap = 0.05))))
        assertNull(WordAudioTts.parse(ttsResponse(ShortArray(100))))
    }
}
