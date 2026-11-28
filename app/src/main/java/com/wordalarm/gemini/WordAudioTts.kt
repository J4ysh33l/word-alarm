package com.wordalarm.gemini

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

    // TTS models want a short style cue then the text; longer instructions make some reply in text (HTTP 400).
    fun request(word: String, sentence: String): JSONObject =
        speech("Say slowly and clearly, in a neutral accent: $word. ... $sentence", VOICE)

    /** A TTS request: [cueAndText] is a short style cue, a colon, then the text to read. */
    fun speech(cueAndText: String, voice: String): JSONObject =
        JSONObject()
            .put("contents", GeminiClient.userContent(cueAndText))
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)),
                        ),
                    ),
            )

    /** Decodes the audio, untrimmed plus a short tail of silence; null if there is no usable audio (so the next model is tried). */
    fun parse(response: JSONObject): Clips? {
        val data = GeminiClient.firstInlineData(response) ?: return null
        val rate = rateOf(response) ?: DEFAULT_RATE
        val bytes = Base64.getDecoder().decode(data)
        val sb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val pcm = ShortArray(sb.remaining()).also { sb.get(it) }
        if (pcm.size < rate / 2) return null
        // No trimming: it clipped the soft end of the last word. The padding keeps the encoder from dropping the final frame.
        return Clips(rate, listOf(pcm + ShortArray(rate / 4)))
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
