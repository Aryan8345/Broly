package com.aryan.broly

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Offline "Hey Broly" detector built on Vosk. Runs fully on the phone; nothing is sent
 * anywhere until the wake word is heard. The small Indian-English model (~36 MB) is
 * downloaded once on first start.
 */
object WakeEngine {
    private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip"
    private const val SAMPLE_RATE = 16000f

    // "Broly" isn't an English word, so we listen for the closest-sounding phrases the model knows.
    private val PHRASES = listOf(
        "hey broly", "broly", "hey brawley", "brawley", "hi brawley",
        "hey brolly", "brolly", "hey bro lee", "bro lee", "hey brody", "hey rowley",
    )
    private val HIT_WORDS = listOf("broly", "brawley", "brolly", "bro lee", "brody", "rowley")

    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var service: SpeechService? = null

    val running: Boolean get() = service != null
    val ready: Boolean get() = model != null

    fun isWake(text: String): Boolean {
        val t = text.lowercase()
        return t.isNotBlank() && HIT_WORDS.any { t.contains(it) }
    }

    suspend fun ensureModel(ctx: Context, onProgress: (Float) -> Unit): Model = withContext(Dispatchers.IO) {
        model?.let { return@withContext it }
        val dir = File(ctx.filesDir, "vosk-model")
        if (!File(dir, "am").exists()) download(ctx, dir, onProgress)
        Model(dir.absolutePath).also { model = it }
    }

    private fun download(ctx: Context, target: File, onProgress: (Float) -> Unit) {
        val http = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
        val zip = File(ctx.cacheDir, "vosk-model.zip")
        http.newCall(Request.Builder().url(MODEL_URL).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Voice model download failed (${resp.code}).")
            val body = resp.body ?: throw IOException("Empty download.")
            val total = body.contentLength().takeIf { it > 0 } ?: 36_000_000L
            body.byteStream().use { input ->
                zip.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastReport = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done - lastReport > 512 * 1024) {
                            lastReport = done
                            onProgress((done.toFloat() / total).coerceIn(0f, 0.99f))
                        }
                    }
                }
            }
        }
        val tmp = File(ctx.filesDir, "vosk-model-tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        val base = tmp.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                val rel = entry.name.substringAfter('/', "")
                if (rel.isEmpty()) continue
                val out = File(tmp, rel)
                if (!out.canonicalPath.startsWith(base)) continue
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zin.copyTo(it) }
                }
            }
        }
        zip.delete()
        target.deleteRecursively()
        if (!tmp.renameTo(target)) throw IOException("Couldn't install the voice model.")
        onProgress(1f)
    }

    /** Starts listening for the wake word. Returns false if the mic couldn't be opened. */
    fun start(listener: RecognitionListener): Boolean {
        val m = model ?: return false
        if (service != null) return true
        return try {
            val grammar = (PHRASES.map { "\"$it\"" } + "\"[unk]\"").joinToString(",", "[", "]")
            val rec = Recognizer(m, SAMPLE_RATE, grammar)
            val svc = SpeechService(rec, SAMPLE_RATE)
            recognizer = rec
            service = svc
            svc.startListening(listener)
        } catch (e: Exception) {
            stop()
            false
        }
    }

    fun stop() {
        service?.let {
            runCatching { it.stop() }
            runCatching { it.shutdown() }
        }
        service = null
        recognizer?.let { runCatching { it.close() } }
        recognizer = null
    }
}
