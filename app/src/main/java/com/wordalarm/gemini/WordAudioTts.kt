package com.wordalarm.gemini

import com.wordalarm.audio.SilenceSplitter
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/** One Gemini TTS call per word: the word, a short pause, then its example sentence. */
object WordAudioTts {
    const val VOICE = "Kore"
    private const val DEFAULT_RATE = 24_000

    data class Clips(val rate: Int, val clips: List<ShortArray>)

    fun request(word: String, sentence: String): JSONObject {
        val script = "Read this for an English learner, slowly and clearly, in a neutral accent. " +
            "Say the word, pause briefly, then read the sentence. Do not add anything.\n\n$word. $sentence"
        return JSONObject()
            .put("contents", GeminiClient.userContent(script))
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", VOICE)),
                        ),
                    ),
            )
    }

    /** Decodes the audio and trims the silence around it; null if there is no usable speech (so the next model is tried). */
    fun parse(response: JSONObject): Clips? {
        val data = GeminiClient.firstInlineData(response) ?: return null
        val rate = rateOf(response) ?: DEFAULT_RATE
        val bytes = Base64.getDecoder().decode(data)
        val sb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val pcm = ShortArray(sb.remaining()).also { sb.get(it) }
        // Audio that is paid for is kept: if trimming fails, use it untrimmed rather than ask another model.
        val clip = SilenceSplitter.split(pcm, rate, 1, maxSec = 20.0)?.single() ?: pcm.takeIf { it.size >= rate } ?: return null
        return Clips(rate, listOf(clip))
    }

    /** Reads `rate=24000` from a mime type like `audio/L16;codec=pcm;rate=24000`. */
    private fun rateOf(response: JSONObject): Int? {
        val part = response.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
            ?.optJSONArray("parts")?.optJSONObject(0) ?: return null
        val mime = (part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data"))
            ?.let { it.optString("mimeType").ifEmpty { it.optString("mime_type") } } ?: return null
        return Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull()
    }
}
