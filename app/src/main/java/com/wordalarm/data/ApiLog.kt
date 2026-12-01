package com.wordalarm.data

import android.content.ContentValues
import android.content.Context
import com.wordalarm.gemini.GeminiClient
import org.json.JSONObject

/** One HTTP call to the model API: when, why, which model, how long and how many tokens. */
data class ApiCall(
    val at: Long,
    val purpose: String,
    val model: String,
    val ms: Long,
    val http: Int,
    val promptTokens: Int,
    val outputTokens: Int,
    val thoughtTokens: Int,
    val totalTokens: Int,
    val error: String?,
)

/** Log of every model API call, in progress.db. Call off the main thread. */
object ApiLog {
    /** A client whose every call (including fallbacks to the next model) is logged under [purpose]. */
    fun client(context: Context, key: String, purpose: String) =
        GeminiClient(
            key,
            onCall = { model, ms, code, body, error -> record(context, purpose, model, ms, code, body, error) },
            cooldown = cooldown(context),
        )

    /** Until when each model is skipped, in SharedPreferences so the background job and the app share it. */
    private fun cooldown(context: Context) = object : com.wordalarm.gemini.ModelCooldown {
        val prefs = context.applicationContext.getSharedPreferences("model_cooldown", Context.MODE_PRIVATE)
        override fun isCooling(model: String) = prefs.getLong(model, 0) > System.currentTimeMillis()
        override fun cool(model: String, forMs: Long) { prefs.edit().putLong(model, System.currentTimeMillis() + forMs).apply() }
    }

    fun record(context: Context, purpose: String, model: String, ms: Long, http: Int, body: String, error: String?) {
        val t = tokens(body)
        runCatching { // logging must never break scoring
            ProgressDb.get(context).writableDatabase.insert("api_calls", null, ContentValues().apply {
                put("at", System.currentTimeMillis()); put("purpose", purpose); put("model", model)
                put("ms", ms); put("http", http)
                put("prompt_tokens", t[0]); put("output_tokens", t[1]); put("thought_tokens", t[2]); put("total_tokens", t[3])
                put("error", error)
            })
        }
    }

    /** prompt, output, thinking, total token counts from a response's usageMetadata; zeros if absent. */
    fun tokens(body: String): IntArray {
        val u = runCatching { JSONObject(body).optJSONObject("usageMetadata") }.getOrNull() ?: return IntArray(4)
        val prompt = u.optInt("promptTokenCount")
        val output = u.optInt("candidatesTokenCount")
        val thought = u.optInt("thoughtsTokenCount")
        return intArrayOf(prompt, output, thought, u.optInt("totalTokenCount", prompt + output + thought))
    }

    /** Calls since [sinceMillis], newest first. */
    fun since(context: Context, sinceMillis: Long): List<ApiCall> =
        ProgressDb.get(context).readableDatabase.rawQuery(
            "SELECT at, purpose, model, ms, http, prompt_tokens, output_tokens, thought_tokens, total_tokens, error FROM api_calls WHERE at >= ? ORDER BY at DESC",
            arrayOf(sinceMillis.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    ApiCall(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getInt(4),
                        c.getInt(5), c.getInt(6), c.getInt(7), c.getInt(8), if (c.isNull(9)) null else c.getString(9)),
                )
            }
        }

    /** CSV with a header row; times in ISO local time. */
    fun csv(calls: List<ApiCall>): String = buildString {
        appendLine("time,purpose,model,duration_ms,http,prompt_tokens,output_tokens,thinking_tokens,total_tokens,error")
        for (c in calls) {
            val time = java.time.Instant.ofEpochMilli(c.at).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
            appendLine(listOf(time, c.purpose, c.model, c.ms, c.http, c.promptTokens, c.outputTokens, c.thoughtTokens, c.totalTokens, c.error.orEmpty())
                .joinToString(",") { v -> v.toString().let { s -> if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s } })
        }
    }
}
