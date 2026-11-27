package com.wordalarm.gemini

import com.wordalarm.audio.SilenceSplitter
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/** One Gemini TTS call that reads several words, each followed by its example sentence. */
object WordAudioTts {
    const val VOICE = "Kore"
    private const val DEFAULT_RATE = 24_000

    data class Clips(val rate: Int, val clips: List<ShortArray>)

    fun request(items: List<Pair<String, String>>): JSONObject {
        val script = buildString {
            appendLine("Read this list for an English learner, slowly and clearly, in a neutral accent.")
            appendLine("For each line: say the word, pause briefly, then read the sentence.")
            appendLine("After each line, stay completely silent for three seconds. Do not read the line numbers or add anything.")
            appendLine()
            items.forEachIndexed { i, (word, sentence) -> appendLine("${i + 1}. $word. $sentence") }
        }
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

    /** Decodes the audio and splits it into [count] clips; null if it can't (so the next model is tried). */
    fun parse(response: JSONObject, count: Int): Clips? {
        val data = GeminiClient.firstInlineData(response) ?: return null
        val rate = rateOf(response) ?: DEFAULT_RATE
        val bytes = Base64.getDecoder().decode(data)
        val sb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val pcm = ShortArray(sb.remaining()).also { sb.get(it) }
        return SilenceSplitter.split(pcm, rate, count)?.let { Clips(rate, it) }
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
