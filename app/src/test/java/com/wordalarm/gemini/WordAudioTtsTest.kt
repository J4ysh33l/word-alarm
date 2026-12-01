package com.wordalarm.gemini

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlin.math.PI
import kotlin.math.sin

class WordAudioTtsTest {
    private val rate = 24_000

    private fun response(pcm: ShortArray): JSONObject {
        val bytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN).also { b -> pcm.forEach { b.putShort(it) } }.array()
        val part = JSONObject().put(
            "inlineData",
            JSONObject().put("mimeType", "audio/L16;codec=pcm;rate=$rate").put("data", Base64.getEncoder().encodeToString(bytes)),
        )
        return JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray().put(part)))))
    }

    @Test fun keepsTheWholeClipAndPadsTheEnd() {
        // Speech that fades out at the very end: none of it may be trimmed away.
        val pcm = ShortArray(rate * 2) { i -> (8000 * (1 - i.toDouble() / (rate * 2)) * sin(2 * PI * 220 * i / rate)).toInt().toShort() }
        val clips = WordAudioTts.parse(response(pcm))!!
        assertEquals(rate, clips.rate)
        val clip = clips.clips.single()
        assertEquals(pcm.size + rate / 4, clip.size)
        assertTrue(pcm.indices.all { clip[it] == pcm[it] })
        assertTrue(clip.takeLast(rate / 4).all { it.toInt() == 0 })
    }

    @Test fun rejectsTooShortAudio() {
        assertNull(WordAudioTts.parse(response(ShortArray(100))))
    }

    @Test fun sendsOnlyTheTextToSpeak() {
        // Any instruction in the text can be read aloud by TTS models, so there is none.
        val text = WordAudioTts.request("impassive", "He stayed impassive.").getJSONArray("contents")
            .getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")
        assertEquals("impassive. ... He stayed impassive.", text)
    }
}
