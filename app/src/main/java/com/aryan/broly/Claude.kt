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

/** Minimal Claude Messages API client with tool use. */
object Claude {
    private const val URL = "https://api.anthropic.com/v1/messages"

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun send(
        apiKey: String,
        model: String,
        system: String,
        tools: JSONArray?,
        messages: JSONArray,
        maxTokens: Int = 1024,
    ): JSONObject {
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", maxTokens)
            .put("system", system)
            .put("messages", messages)
        if (tools != null) body.put("tools", tools)
        val payload = withContext(Dispatchers.Default) { body.toString() }

        val request = Request.Builder()
            .url(URL)
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("content-type", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        val (code, text) = http.newCall(request).await()
        if (code !in 200..299) throw IOException(friendlyError(code, text))
        return JSONObject(text)
    }

    /** Quick check used by the Settings screen. */
    suspend fun ping(apiKey: String, model: String): String {
        val msgs = JSONArray().put(
            JSONObject().put("role", "user").put("content", "Say a one-line hello as Broly, a phone assistant.")
        )
        val resp = send(apiKey, model, "You are Broly. Reply in one short sentence.", null, msgs, 60)
        val content = resp.optJSONArray("content") ?: return "Connected."
        for (i in 0 until content.length()) {
            val b = content.getJSONObject(i)
            if (b.optString("type") == "text") return b.optString("text")
        }
        return "Connected."
    }

    private fun friendlyError(code: Int, body: String): String {
        val msg = runCatching { JSONObject(body).getJSONObject("error").optString("message") }.getOrNull()
        return when (code) {
            401 -> "Claude rejected the API key. Check it in Settings."
            403 -> "This API key isn't allowed to do that. ${msg.orEmpty()}"
            404 -> "Model not found. Pick another model in Settings. ${msg.orEmpty()}"
            429 -> "Hit the Claude rate limit. Try again in a moment."
            529, 503 -> "Claude is overloaded right now. Try again in a moment."
            else -> "Claude error $code: ${msg ?: body.take(200)}"
        }
    }

    private suspend fun Call.await(): Pair<Int, String> = suspendCancellableCoroutine { cont ->
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(IOException("No internet connection or Claude unreachable."))
            }

            override fun onResponse(call: Call, response: Response) {
                val pair = response.use { it.code to (it.body?.string() ?: "") }
                if (cont.isActive) cont.resume(pair)
            }
        })
        cont.invokeOnCancellation { runCatching { cancel() } }
    }
}
