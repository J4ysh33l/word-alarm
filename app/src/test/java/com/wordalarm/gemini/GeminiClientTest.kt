package com.wordalarm.gemini

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class GeminiClientTest {
    private val models = listOf("a", "b", "c")
    private val request = JSONObject()

    private fun textResponse(text: String) = JSONObject().put(
        "candidates",
        JSONArray().put(JSONObject().put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text))))),
    ).toString()

    private fun client(vararg replies: Any): Pair<GeminiClient, MutableList<String>> {
        val called = mutableListOf<String>()
        val queue = ArrayDeque(replies.toList())
        return GeminiClient("k", post = { model, _, _ ->
            called += model
            when (val r = queue.removeFirst()) {
                is HttpResult -> r
                is IOException -> throw r
                else -> error("bad fake")
            }
        }) to called
    }

    @Test fun logsEveryAttemptWithItsError() {
        val log = mutableListOf<Pair<String, String?>>()
        val replies = ArrayDeque(listOf(HttpResult(429, "{}"), HttpResult(200, textResponse("hi"))))
        val c = GeminiClient("k", post = { _, _, _ -> replies.removeFirst() }, onCall = { m, ms, _, _, e -> assertTrue(ms >= 0); log += m to e })
        c.generate(models, request, GeminiClient::firstText)
        assertEquals(listOf("a" to "HTTP 429", "b" to null), log)
    }

    @Test fun firstGoodModelWins() {
        val (c, called) = client(HttpResult(200, textResponse("hi")))
        val r = c.generate(models, request, GeminiClient::firstText)
        assertEquals(GeminiOutcome.Ok("a", "hi"), r)
        assertEquals(listOf("a"), called)
    }

    @Test fun fallsThroughOnRateLimitServerErrorAndBadOutput() {
        val (c, called) = client(
            HttpResult(429, "{}"),
            HttpResult(200, textResponse("not json")),
            HttpResult(200, textResponse("{\"ok\":1}")),
        )
        val r = c.generate(models, request) { GeminiClient.firstText(it)?.let(::JSONObject)?.getInt("ok") }
        assertEquals(GeminiOutcome.Ok("c", 1), r)
        assertEquals(models, called)
    }

    @Test fun allFailIsRetryable() {
        val (c, _) = client(HttpResult(500, "{}"), HttpResult(503, "{}"), HttpResult(404, "{}"))
        val r = c.generate(models, request, GeminiClient::firstText) as GeminiOutcome.Failed
        assertTrue(r.retryLater)
        assertEquals(3, r.errors.size)
    }

    @Test fun badKeyStopsAndIsNotRetryable() {
        val (c, called) = client(HttpResult(400, "{\"error\":{\"status\":\"INVALID_ARGUMENT\",\"details\":[{\"reason\":\"API_KEY_INVALID\"}]}}"))
        val r = c.generate(models, request, GeminiClient::firstText) as GeminiOutcome.Failed
        assertFalse(r.retryLater)
        assertEquals(listOf("a"), called)
    }

    @Test fun offlineStopsAndIsRetryable() {
        val (c, called) = client(IOException("no route"))
        val r = c.generate(models, request, GeminiClient::firstText) as GeminiOutcome.Failed
        assertTrue(r.retryLater)
        assertEquals(listOf("a"), called)
    }

    private class FakeCooldown : ModelCooldown {
        val cooled = mutableMapOf<String, Long>()
        override fun isCooling(model: String) = model in cooled
        override fun cool(model: String, forMs: Long) { cooled[model] = forMs }
    }

    private fun cooledClient(cd: FakeCooldown, vararg replies: Any): Pair<GeminiClient, MutableList<String>> {
        val called = mutableListOf<String>()
        val queue = ArrayDeque(replies.toList())
        return GeminiClient("k", post = { model, _, _ ->
            called += model
            when (val r = queue.removeFirst()) {
                is HttpResult -> r
                is IOException -> throw r
                else -> error("bad fake")
            }
        }, cooldown = cd) to called
    }

    @Test fun timeoutCoolsTheModelAndTriesTheNext() {
        val cd = FakeCooldown()
        val (c, called) = cooledClient(cd, java.net.SocketTimeoutException("read timed out"), HttpResult(200, textResponse("ok")))
        assertEquals(GeminiOutcome.Ok("b", "ok"), c.generate(models, request) { GeminiClient.firstText(it) })
        assertEquals(listOf("a", "b"), called)
        assertEquals(GeminiClient.MINUTE, cd.cooled["a"])
    }

    @Test fun overloadedModelCoolsForAMinute() {
        val cd = FakeCooldown()
        val (c, _) = cooledClient(cd, HttpResult(503, "{}"), HttpResult(200, textResponse("ok")))
        c.generate(models, request) { GeminiClient.firstText(it) }
        assertEquals(GeminiClient.MINUTE, cd.cooled["a"])
    }

    @Test fun coolingModelIsTriedLast() {
        val cd = FakeCooldown().apply { cooled["a"] = 1 }
        val (c, called) = cooledClient(cd, HttpResult(200, textResponse("ok")))
        assertEquals(GeminiOutcome.Ok("b", "ok"), c.generate(models, request) { GeminiClient.firstText(it) })
        assertEquals(listOf("b"), called)
    }
}
