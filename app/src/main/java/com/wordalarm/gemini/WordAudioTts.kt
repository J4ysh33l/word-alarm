package com.wordalarm.gemini

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/** One Gemini TTS call per word: the word, a short pause, then its example sentence. */
object WordAudioTts {
    const val VOICE = "Kore"
    const val WORD_STYLE = "slowly and clearly, like a patient teacher"
    private const val DEFAULT_RATE = 24_000

    data class Clips(val rate: Int, val clips: List<ShortArray>)

    /** The word, a pause (the ellipsis works on every model), then the sentence. Delivery goes in [WORD_STYLE], never in the text. */
    fun text(word: String, sentence: String) = "$word. ... $sentence"

    /**
     * Reads [text] aloud word for word in [voice], delivered as [style].
     * Models that take `speech_metadata.style` get it beside the text (Google's documented way to keep directions from
     * being spoken). Older models get the text alone: a cue in the text itself was sometimes read aloud, and long ones
     * made them answer in text (HTTP 400). Stops early on a key or network problem, like [GeminiClient.generate].
     */
    fun speak(client: GeminiClient, text: String, style: String, voice: String): GeminiOutcome<Clips> {
        val (styled, plain) = GeminiModels.TTS.partition(::takesStyle)
        val first = client.generate(styled, speech(text, voice, style), ::parse)
        if (first !is GeminiOutcome.Failed || plain.isEmpty() || !first.retryLater || first.errors.any { "network" in it }) return first
        return when (val second = client.generate(plain, speech(text, voice), ::parse)) {
            is GeminiOutcome.Ok -> second
            is GeminiOutcome.Failed -> GeminiOutcome.Failed(first.errors + second.errors, second.retryLater)
        }
    }

    // shortcut: listed by name from Google's 3.8 TTS docs (2026-12-01); a newer model id must be added here to get the style.
    private fun takesStyle(model: String) = model.startsWith("gemini-3.8-")

    /** A TTS request: [text] is only the words to speak; [style], if given, goes in the part's `speech_metadata`. */
    fun speech(text: String, voice: String, style: String? = null): JSONObject {
        val contents = GeminiClient.userContent(text)
        if (style != null) {
            contents.getJSONObject(0).getJSONArray("parts").getJSONObject(0)
                .put("speech_metadata", JSONObject().put("style", style))
        }
        return JSONObject()
            .put("contents", contents)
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
    }

    /** Decodes the audio, untrimmed plus a short tail of silence; null if there is no usable audio (so the next model is tried). */
    fun parse(response: JSONObject): Clips? {
        val data = GeminiClient.firstInlineData(response) ?: return null
        val bytes = Base64.getDecoder().decode(data)
        // 3.8 models send WAV by default, older ones headerless PCM: read past the header so it isn't played as a click.
        val wav = wavData(bytes)
        val rate = wav?.second ?: rateOf(response) ?: DEFAULT_RATE
        val sb = (wav?.first ?: ByteBuffer.wrap(bytes)).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val pcm = ShortArray(sb.remaining()).also { sb.get(it) }
        if (pcm.size < rate / 2) return null
        // No trimming: it clipped the soft end of the last word. The padding keeps the encoder from dropping the final frame.
        return Clips(rate, listOf(pcm + ShortArray(rate / 4)))
    }

    /** The PCM bytes and sample rate inside a RIFF/WAV file, or null if [b] isn't one. */
    private fun wavData(b: ByteArray): Pair<ByteBuffer, Int>? {
        if (b.size < 12 || String(b, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        val le = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        var rate = DEFAULT_RATE
        var at = 12
        while (at + 8 <= b.size) {
            val id = String(b, at, 4, Charsets.US_ASCII)
            val size = le.getInt(at + 4)
            val left = b.size - at - 8
            if (id == "fmt " && left >= 8) rate = le.getInt(at + 12)
            // A streamed WAV can state an unknown (huge) data size: take the rest.
            if (id == "data") return ByteBuffer.wrap(b, at + 8, if (size in 0..left) size else left).slice() to rate
            if (size < 0) return null
            at += 8 + size + (size and 1)
        }
        return null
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
