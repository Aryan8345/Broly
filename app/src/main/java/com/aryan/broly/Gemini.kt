package com.aryan.broly

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Google Gemini API client (has a free tier — key from aistudio.google.com). */
object Gemini {
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta/models/"

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Converts our Claude-style tool list into Gemini function declarations. */
    val tools: JSONArray by lazy {
        val decls = JSONArray()
        val claudeTools = PhoneTools.definitions
        for (i in 0 until claudeTools.length()) {
            val t = claudeTools.getJSONObject(i)
            val d = JSONObject().put("name", t.getString("name")).put("description", t.getString("description"))
            val schema = t.getJSONObject("input_schema")
            val props = schema.getJSONObject("properties")
            if (props.length() > 0) {
                val gProps = JSONObject()
                val keys = props.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val p = props.getJSONObject(k)
                    val gp = JSONObject()
                        .put("type", p.getString("type").uppercase())
                        .put("description", p.optString("description").ifBlank { k })
                    p.optJSONArray("enum")?.let { gp.put("enum", it) }
                    gProps.put(k, gp)
                }
                val params = JSONObject().put("type", "OBJECT").put("properties", gProps)
                val req = schema.optJSONArray("required")
                if (req != null && req.length() > 0) params.put("required", req)
                d.put("parameters", params)
            }
            decls.put(d)
        }
        JSONArray().put(JSONObject().put("functionDeclarations", decls))
    }

    private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"

    @Volatile
    private var thinkingConfigOk = true

    /** Sends a request; on overload or rate limit it retries, then falls back to Flash-Lite. */
    suspend fun send(apiKey: String, model: String, system: String, contents: JSONArray, useTools: Boolean = true): JSONObject {
        val attempts = if (model == FALLBACK_MODEL) listOf(model, model) else listOf(model, model, FALLBACK_MODEL)
        var last: Exception? = null
        for ((i, m) in attempts.withIndex()) {
            try {
                return sendOnce(apiKey, m, system, contents, useTools)
            } catch (e: RetryableException) {
                last = e
                kotlinx.coroutines.delay(if (i == 0) 700 else 300)
            }
        }
        throw IOException(last?.message ?: "Gemini is busy. Try again in a moment.")
    }

    private class RetryableException(msg: String) : IOException(msg)

    private suspend fun sendOnce(apiKey: String, model: String, system: String, contents: JSONArray, useTools: Boolean): JSONObject {
        val gen = JSONObject().put("maxOutputTokens", 2048)
        if (thinkingConfigOk) {
            // Less "thinking" = much faster replies. 3.8 Flash's lowest level is "low"; others support "minimal".
            val level = if (model.contains("3.8")) "low" else "minimal"
            gen.put("thinkingConfig", JSONObject().put("thinkingLevel", level))
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", gen)
        if (useTools) body.put("tools", tools)
        val payload = withContext(Dispatchers.Default) { body.toString() }

        val request = Request.Builder()
            .url("$BASE$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .header("content-type", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        val (code, text) = http.newCall(request).await()
        if (code == 400 && thinkingConfigOk && text.contains("thinking", ignoreCase = true)) {
            thinkingConfigOk = false
            return sendOnce(apiKey, model, system, contents, useTools)
        }
        if (code == 429 || code == 500 || code == 503 || code == 504) throw RetryableException(friendlyError(code, text))
        if (code !in 200..299) throw IOException(friendlyError(code, text))
        return JSONObject(text)
    }

    suspend fun ping(apiKey: String, model: String): String {
        val contents = JSONArray().put(userText("Say a one-line hello as Broly, a phone assistant."))
        val resp = send(apiKey, model, "You are Broly. Reply in one short sentence.", contents, useTools = false)
        return textOf(firstContent(resp)).ifBlank { "Connected." }
    }

    fun userText(text: String): JSONObject =
        JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text)))

    fun modelText(text: String): JSONObject =
        JSONObject().put("role", "model").put("parts", JSONArray().put(JSONObject().put("text", text)))

    /** The model's reply content, ready to be appended to the conversation as-is (keeps thought signatures). */
    fun firstContent(resp: JSONObject): JSONObject {
        val cand = resp.optJSONArray("candidates")?.optJSONObject(0)
        val content = cand?.optJSONObject("content")
        if (content == null) {
            val reason = cand?.optString("finishReason")
                ?: resp.optJSONObject("promptFeedback")?.optString("blockReason")
                ?: "no reply"
            throw IOException("Gemini didn't answer ($reason). Try rephrasing.")
        }
        if (!content.has("role")) content.put("role", "model")
        if (!content.has("parts")) content.put("parts", JSONArray())
        return content
    }

    fun textOf(content: JSONObject): String {
        val parts = content.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val p = parts.getJSONObject(i)
            if (p.optBoolean("thought", false)) continue
            val t = p.optString("text", "")
            if (t.isNotBlank()) sb.append(t).append(' ')
        }
        return sb.toString().trim()
    }

    fun functionCalls(content: JSONObject): List<JSONObject> {
        val parts = content.optJSONArray("parts") ?: return emptyList()
        return (0 until parts.length()).mapNotNull { parts.getJSONObject(it).optJSONObject("functionCall") }
    }

    private fun friendlyError(code: Int, body: String): String {
        val msg = runCatching { JSONObject(body).getJSONObject("error").optString("message") }.getOrNull()
        return when (code) {
            400 -> if (msg?.contains("API key", true) == true) "Gemini rejected the API key. Check it in Settings." else "Gemini error: ${msg ?: "bad request"}"
            401, 403 -> "Gemini rejected the API key. Check it in Settings."
            404 -> "Gemini model not found. Pick another model in Settings."
            429 -> "Hit Gemini's free-tier limit. Wait a minute, or switch model in Settings."
            500, 503 -> "Gemini is overloaded right now. Try again in a moment."
            else -> "Gemini error $code: ${msg ?: body.take(200)}"
        }
    }

    private suspend fun Call.await(): Pair<Int, String> = suspendCancellableCoroutine { cont ->
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(IOException("No internet connection or Gemini unreachable."))
            }

            override fun onResponse(call: Call, response: Response) {
                val pair = response.use { it.code to (it.body?.string() ?: "") }
                if (cont.isActive) cont.resume(pair)
            }
        })
        cont.invokeOnCancellation { runCatching { cancel() } }
    }
}
