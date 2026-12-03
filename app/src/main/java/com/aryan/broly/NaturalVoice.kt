package com.aryan.broly

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Human-sounding voice using Gemini text-to-speech (free tier, speaks Hindi/Hinglish too).
 * Falls back to the phone's built-in voice if anything goes wrong.
 */
object NaturalVoice {
    private const val URL = "https://generativelanguage.googleapis.com/v1beta/interactions"

    val VOICES = listOf(
        "Charon" to "Charon — calm, informative (Jarvis-like)",
        "Iapetus" to "Iapetus — clear male",
        "Algenib" to "Algenib — deep, gravelly",
        "Puck" to "Puck — upbeat male",
        "Kore" to "Kore — firm female",
        "Sulafat" to "Sulafat — warm female",
    )

    val QUALITIES = listOf(
        "gemini-3.8-flash-lite-tts" to "Fast (recommended)",
        "gemini-3.8-flash-tts" to "Best quality (a bit slower)",
    )

    private const val STYLE =
        "Calm, confident and dryly witty, like a loyal AI butler. Natural conversational pace, a little brisk. " +
            "If the text is Hindi or Hinglish, speak it like a fluent young Indian speaker."

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private var player: MediaPlayer? = null
    private var done: CompletableDeferred<Unit>? = null

    /** Speaks [text]. Throws if the voice couldn't be generated, so the caller can fall back. */
    suspend fun speak(ctx: Context, text: String) {
        val wav = synthesize(text)
        val file = File(ctx.cacheDir, "broly_voice.wav")
        withContext(Dispatchers.IO) { file.writeBytes(wav) }
        play(file)
    }

    fun stop() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        done?.complete(Unit)
        done = null
    }

    private suspend fun synthesize(text: String): ByteArray {
        val body = JSONObject()
            .put("model", Prefs.voiceModel)
            .put(
                "input", JSONArray().put(
                    JSONObject()
                        .put("type", "user_input")
                        .put(
                            "content", JSONArray().put(
                                JSONObject()
                                    .put("type", "text")
                                    .put("text", text)
                                    .put("annotations", JSONArray().put(JSONObject().put("type", "speech_metadata").put("style", STYLE)))
                            )
                        )
                )
            )
            .put("response_format", JSONObject().put("type", "audio"))
            .put("generation_config", JSONObject().put("speech_config", JSONArray().put(JSONObject().put("voice", Prefs.voiceName))))

        val request = Request.Builder()
            .url(URL)
            .header("x-goog-api-key", Prefs.geminiKey)
            .header("content-type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val (code, raw) = http.newCall(request).await()
        if (code !in 200..299) throw IOException("TTS error $code")
        val b64 = withContext(Dispatchers.Default) { findAudio(JSONObject(raw)) }
            ?: throw IOException("TTS returned no audio")
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        return if (bytes.size > 4 && String(bytes, 0, 4) == "RIFF") bytes else wavFromPcm(bytes)
    }

    /** Finds the base64 audio anywhere in the response (steps[].content[].data). */
    private fun findAudio(o: Any?): String? {
        when (o) {
            is JSONObject -> {
                val data = o.opt("data")
                if (data is String && data.length > 1000) return data
                val keys = o.keys()
                while (keys.hasNext()) findAudio(o.opt(keys.next()))?.let { return it }
            }
            is JSONArray -> for (i in 0 until o.length()) findAudio(o.opt(i))?.let { return it }
        }
        return null
    }

    private fun wavFromPcm(pcm: ByteArray, rate: Int = 24000): ByteArray {
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(pcm.size)
        }.array()
        return header + pcm
    }

    private suspend fun play(file: File) {
        stop()
        val finished = CompletableDeferred<Unit>()
        done = finished
        val mp = MediaPlayer()
        player = mp
        withContext(Dispatchers.Main) {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener { finished.complete(Unit) }
            mp.setOnErrorListener { _, _, _ -> finished.complete(Unit); true }
            mp.prepare()
            mp.start()
        }
        withTimeoutOrNull(120_000) { finished.await() }
        if (player === mp) {
            runCatching { mp.release() }
            player = null
        }
    }

    private suspend fun Call.await(): Pair<Int, String> = suspendCancellableCoroutine { cont ->
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val pair = response.use { it.code to (it.body?.string() ?: "") }
                if (cont.isActive) cont.resume(pair)
            }
        })
        cont.invokeOnCancellation { runCatching { cancel() } }
    }
}
