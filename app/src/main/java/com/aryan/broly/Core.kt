package com.aryan.broly

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class BrolyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Memory.init(this)
        Speaker.init(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Broly assistant", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows while Broly is listening for “Hey Broly”"
                    setShowBadge(false)
                }
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "broly_listening"
    }
}

/** Everything Broly remembers between launches. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("broly", Context.MODE_PRIVATE)
    }

    var apiKey: String
        get() = sp.getString("api_key", "") ?: ""
        set(v) = sp.edit().putString("api_key", v.trim()).apply()

    var model: String
        get() = sp.getString("model", MODELS.first().first) ?: MODELS.first().first
        set(v) = sp.edit().putString("model", v).apply()

    /** "gemini" (free tier) or "claude". */
    var provider: String
        get() = sp.getString("provider", "gemini") ?: "gemini"
        set(v) = sp.edit().putString("provider", v).apply()

    var geminiKey: String
        get() = sp.getString("gemini_key", "") ?: ""
        set(v) = sp.edit().putString("gemini_key", v.trim()).apply()

    var geminiModel: String
        get() = sp.getString("gemini_model", GEMINI_MODELS.first().first) ?: GEMINI_MODELS.first().first
        set(v) = sp.edit().putString("gemini_model", v).apply()

    val usingGemini: Boolean get() = provider == "gemini"

    /** Key for whichever AI is selected. */
    val activeKey: String get() = if (usingGemini) geminiKey else apiKey

    var wakeEnabled: Boolean
        get() = sp.getBoolean("wake_enabled", false)
        set(v) = sp.edit().putBoolean("wake_enabled", v).apply()

    var voiceReplies: Boolean
        get() = sp.getBoolean("voice_replies", true)
        set(v) = sp.edit().putBoolean("voice_replies", v).apply()

    var language: String
        get() = sp.getString("language", "en-IN") ?: "en-IN"
        set(v) = sp.edit().putString("language", v).apply()

    val MODELS = listOf(
        "claude-sonnet-5-5" to "Sonnet 5.5 — smart and fast (recommended)",
        "claude-haiku-5-5" to "Haiku 5.5 — fastest and cheapest",
        "claude-opus-5-5" to "Opus 5.5 — smartest, slower",
    )

    val GEMINI_MODELS = listOf(
        "gemini-3.8-flash" to "Gemini 3.8 Flash — smart, free tier (recommended)",
        "gemini-3.6-flash" to "Gemini 3.6 Flash — free tier",
        "gemini-3.5-flash-lite" to "Gemini 3.5 Flash-Lite — fastest, highest free limits",
    )

    val LANGUAGES = listOf(
        "en-IN" to "English (India)",
        "hi-IN" to "Hindi / Hinglish",
        "en-US" to "English (US)",
    )
}

enum class Mode { OFF, LOADING, IDLE, WAITING, LISTENING, THINKING, SPEAKING }

enum class Role { USER, BROLY, ACTION, ERROR }

data class ChatLine(val role: Role, val text: String, val id: Long = System.nanoTime())

/** Shared live state between the background service, the brain and the UI. */
object Bus {
    val mode = MutableStateFlow(Mode.OFF)
    val partial = MutableStateFlow("")
    val level = MutableStateFlow(0f)
    val modelProgress = MutableStateFlow(-1f)
    val lines = MutableStateFlow<List<ChatLine>>(emptyList())

    fun add(role: Role, text: String) {
        lines.update { (it + ChatLine(role, text)).takeLast(200) }
    }

    fun clear() {
        lines.value = emptyList()
    }
}

/** Text-to-speech that can be awaited, so Broly knows when it has finished talking. */
object Speaker : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    fun init(ctx: Context) {
        tts = TextToSpeech(ctx.applicationContext, this)
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        ready = true
        applyLanguage()
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { finish(utteranceId) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { finish(utteranceId) }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { finish(utteranceId) }
        })
    }

    fun applyLanguage() {
        val t = tts ?: return
        val result = t.setLanguage(Locale.forLanguageTag(Prefs.language))
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            t.setLanguage(Locale.US)
        }
        t.setSpeechRate(1.05f)
    }

    private fun finish(id: String?) {
        if (id != null) pending.remove(id)?.complete(Unit)
    }

    suspend fun speak(text: String) {
        val t = tts ?: return
        if (!ready || text.isBlank()) return
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        pending[id] = done
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        withTimeoutOrNull(90_000) { done.await() }
        pending.remove(id)
    }

    fun stop() {
        tts?.stop()
        pending.values.forEach { it.complete(Unit) }
        pending.clear()
    }
}
