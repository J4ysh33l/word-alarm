package com.wordalarm.gemini

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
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

    private fun part(request: JSONObject) = request.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0)

    /** A client that answers every model with [answer] (null: HTTP 500) and records what each model was sent. */
    private fun client(sent: MutableList<Pair<String, JSONObject>>, answer: (String) -> JSONObject?) =
        GeminiClient("k", post = { model, body, _ ->
            sent += model to JSONObject(body)
            answer(model)?.let { HttpResult(200, it.toString()) } ?: HttpResult(500, "")
        })

    @Test fun styleGoesBesideTheTextNeverInIt() {
        val p = part(WordAudioTts.speech(WordAudioTts.text("impassive", "He stayed impassive."), "Kore", WordAudioTts.WORD_STYLE))
        assertEquals("impassive. ... He stayed impassive.", p.getString("text"))
        assertEquals(WordAudioTts.WORD_STYLE, p.getJSONObject("speech_metadata").getString("style"))
    }

    @Test fun styledModelsGetTheStyleOlderOnesOnlyTheText() {
        val sent = mutableListOf<Pair<String, JSONObject>>()
        val audio = response(ShortArray(rate))
        // Only the oldest model answers, so every model is tried.
        val r = WordAudioTts.speak(client(sent) { if (it == GeminiModels.TTS.last()) audio else null }, "Hello there.", "warm", "Orus")
        assertTrue(r is GeminiOutcome.Ok)
        assertEquals(GeminiModels.TTS, sent.map { it.first })
        for ((model, body) in sent) {
            val p = part(body)
            assertEquals("Hello there.", p.getString("text"))
            assertEquals(model.startsWith("gemini-3.8-"), p.has("speech_metadata"))
            assertEquals("Orus", body.getJSONObject("generationConfig").getJSONObject("speechConfig")
                .getJSONObject("voiceConfig").getJSONObject("prebuiltVoiceConfig").getString("voiceName"))
        }
    }

    @Test fun aStyledAnswerStopsThere() {
        val sent = mutableListOf<Pair<String, JSONObject>>()
        val r = WordAudioTts.speak(client(sent) { response(ShortArray(rate)) }, "Hello there.", "warm", "Orus")
        assertTrue(r is GeminiOutcome.Ok)
        assertEquals(listOf(GeminiModels.TTS.first()), sent.map { it.first })
    }

    @Test fun readsPcmOutOfWav() {
        // 3.8 models return WAV by default: the header must not end up in the clip, and its rate wins.
        val pcm = ShortArray(16_000) { (it % 100).toShort() }
        val data = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN).also { b -> pcm.forEach { b.putShort(it) } }.array()
        val wav = ByteBuffer.allocate(44 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + data.size).put("WAVE".toByteArray())
            .put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(16_000).putInt(32_000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(data.size).put(data).array()
        val part = JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", Base64.getEncoder().encodeToString(wav)))
        val resp = JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray().put(part)))))
        val clips = WordAudioTts.parse(resp)!!
        assertEquals(16_000, clips.rate)
        assertTrue(clips.clips.single().copyOf(pcm.size).contentEquals(pcm))
    }
}
