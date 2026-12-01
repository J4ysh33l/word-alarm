package com.wordalarm.gemini

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.HttpURLConnection
import java.net.URI

/** Model order per job. All were free tier on 2026-11-27; edit here when Google retires one. */
object GeminiModels {
    val SCORING = listOf(
        "gemini-3.8-flash",
        "gemini-3.6-flash",
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
    )
    /** Fast models for the Settings key check, tried in order. */
    val PING get() = SCORING.filter { "lite" in it }
    val TTS = listOf(
        "gemini-3.8-flash-tts",
        "gemini-3.8-flash-lite-tts",
        "gemini-3.1-flash-tts-preview",
        "gemini-2.5-flash-preview-tts",
    )
}

data class HttpResult(val code: Int, val body: String)

sealed interface GeminiOutcome<out T> {
    data class Ok<T>(val model: String, val value: T) : GeminiOutcome<T>
    /** [retryLater] is true for problems that may clear up (offline, rate limits, outages, bad output). */
    data class Failed(val errors: List<String>, val retryLater: Boolean) : GeminiOutcome<Nothing>
}

/** Models to skip for a while after they hang or are overloaded. Kept across app restarts by [com.wordalarm.data.ApiLog]. */
interface ModelCooldown {
    fun isCooling(model: String): Boolean
    fun cool(model: String, forMs: Long)
}

/**
 * Calls `generateContent`, trying each model in order until one returns output that [parse] accepts.
 * Models in [cooldown] are tried last. Blocking: call from a background thread.
 */
class GeminiClient(
    private val apiKey: String,
    private val post: (model: String, body: String, apiKey: String) -> HttpResult = ::httpPost,
    /** Told about every HTTP attempt: model, duration, HTTP code (0 = no response), body, error or null. */
    private val onCall: (model: String, ms: Long, code: Int, body: String, error: String?) -> Unit = { _, _, _, _, _ -> },
    private val cooldown: ModelCooldown? = null,
) {
    fun <T> generate(models: List<String>, request: JSONObject, parse: (JSONObject) -> T?): GeminiOutcome<T> {
        val errors = mutableListOf<String>()
        val body = request.toString()
        // Cooling models go last rather than out, so a call still works if every model is cooling.
        for (model in models.sortedBy { cooldown?.isCooling(it) == true }) {
            val started = System.nanoTime()
            fun ms() = (System.nanoTime() - started) / 1_000_000
            val res = try {
                post(model, body, apiKey)
            } catch (e: SocketTimeoutException) {
                // This model hung (gemini-3.8-flash did, 2 minutes a call): skip it for the next minute, try the next.
                onCall(model, ms(), 0, "", "timeout")
                errors += "$model: timeout"
                cooldown?.cool(model, MINUTE)
                continue
            } catch (e: IOException) {
                onCall(model, ms(), 0, "", "network: ${e.message}")
                // No network: every other model would fail the same way.
                errors += "$model: network (${e.message})"
                return GeminiOutcome.Failed(errors, retryLater = true)
            }
            val took = ms()
            when {
                res.code == 200 -> {
                    val value = runCatching { parse(JSONObject(res.body)) }.getOrNull()
                    onCall(model, took, 200, res.body, if (value == null) "response failed validation" else null)
                    if (value != null) return GeminiOutcome.Ok(model, value)
                    errors += "$model: response failed validation"
                }
                // Bad or missing key: the other models would refuse it too.
                res.code == 401 || res.code == 403 || isBadKey(res.body) -> {
                    onCall(model, took, res.code, res.body, "API key rejected")
                    errors += "$model: API key rejected (HTTP ${res.code})"
                    return GeminiOutcome.Failed(errors, retryLater = false)
                }
                else -> {
                    onCall(model, took, res.code, res.body, errorMessage(res.body).ifEmpty { "HTTP ${res.code}" })
                    errors += "$model: HTTP ${res.code} ${errorMessage(res.body)}"
                    when {
                        res.code == 404 -> cooldown?.cool(model, DAYS_7) // retired or not on this key
                        res.code == 429 || res.code >= 500 -> cooldown?.cool(model, MINUTE) // overloaded or over the per-minute quota
                    }
                }
            }
        }
        return GeminiOutcome.Failed(errors, retryLater = true)
    }

    companion object {
        private const val BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
        /** The per-minute rate-limit window: a hung or overloaded model is skipped for this long. */
        const val MINUTE = 60_000L
        const val DAYS_7 = 7 * 24 * 60 * MINUTE

        fun httpPost(model: String, body: String, apiKey: String): HttpResult {
            val conn = URI("$BASE$model:generateContent").toURL().openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 10_000 // server not taking the request: move on
                // Gemini sends nothing until the answer is done. Voice: 0.2-8 s on record. Text with thinking: up to 61 s.
                conn.readTimeout = if ("tts" in model) 20_000 else 60_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                // Header, not a URL parameter, so the key never lands in logs or URLs.
                conn.setRequestProperty("x-goog-api-key", apiKey)
                conn.outputStream.use { it.write(body.toByteArray()) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                return HttpResult(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
            } finally {
                conn.disconnect()
            }
        }

        private fun isBadKey(body: String) = body.contains("API_KEY_INVALID")

        private fun errorMessage(body: String) =
            runCatching { JSONObject(body).getJSONObject("error").getString("message") }.getOrDefault("").take(200)

        /** Text of the first candidate's parts, or null. */
        fun firstText(response: JSONObject): String? {
            val parts = firstParts(response) ?: return null
            return (0 until parts.length()).mapNotNull { parts.getJSONObject(it).optString("text").ifEmpty { null } }
                .joinToString("").ifEmpty { null }
        }

        /** Base64 data of the first inline-data part (audio from TTS), or null. */
        fun firstInlineData(response: JSONObject): String? {
            val parts = firstParts(response) ?: return null
            for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                return inline.optString("data").ifEmpty { null }
            }
            return null
        }

        private fun firstParts(response: JSONObject): JSONArray? =
            response.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")

        /** A user turn made of text and inline audio parts. */
        fun userContent(text: String, audio: List<Pair<String, String>> = emptyList()): JSONArray {
            val parts = JSONArray().put(JSONObject().put("text", text))
            for ((mime, base64) in audio) {
                parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", mime).put("data", base64)))
            }
            return JSONArray().put(JSONObject().put("role", "user").put("parts", parts))
        }
    }
}
