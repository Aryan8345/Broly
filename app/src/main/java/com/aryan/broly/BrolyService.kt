package com.aryan.broly

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.android.RecognitionListener as VoskListener

/**
 * Foreground service: listens offline for "Hey Broly", then captures the command with
 * Android's speech recognizer and hands it to the Brain.
 */
class BrolyService : Service() {

    companion object {
        const val ACTION_START = "com.aryan.broly.START"
        const val ACTION_LISTEN = "com.aryan.broly.LISTEN"
        const val ACTION_STOP = "com.aryan.broly.STOP"
        private const val NOTIF_ID = 7

        @Volatile
        var running = false
            private set

        fun start(ctx: Context, action: String = ACTION_START) {
            val i = Intent(ctx, BrolyService::class.java).setAction(action)
            try {
                ContextCompat.startForegroundService(ctx, i)
            } catch (e: Exception) {
                Bus.add(Role.ERROR, "Couldn't start listening: ${e.message}")
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, BrolyService::class.java))
        }

        private val STOP_WORDS = setOf("stop", "cancel", "never mind", "nevermind", "shut up", "bas", "ruko", "chup", "rehne do")
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recognizer: SpeechRecognizer? = null
    private var capturing = false
    private var initStarted = false
    private var listenWhenReady = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.wakeEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (!goForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Start capturing first, so an "always listening = off" service doesn't stop itself mid-command.
        if (intent?.action == ACTION_LISTEN) onWake()
        if (!initStarted) {
            initStarted = true
            loadWakeWord()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        scope.cancel()
        WakeEngine.stop()
        recognizer?.destroy()
        recognizer = null
        Overlay.hide()
        Bus.level.value = 0f
        Bus.partial.value = ""
        Bus.mode.value = if (Brain.busy) Mode.THINKING else Mode.OFF
        super.onDestroy()
    }

    // ------------------------------------------------------------------ foreground notification

    private fun goForeground(): Boolean = try {
        val n = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, n)
        }
        true
    } catch (e: Exception) {
        Bus.add(Role.ERROR, "Android blocked background listening. Open Broly and tap the orb.")
        false
    }

    private fun notification(): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val talkIntent = Intent(this, BrolyService::class.java).setAction(ACTION_LISTEN)
        val talk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, 1, talkIntent, flags)
        } else {
            PendingIntent.getService(this, 1, talkIntent, flags)
        }
        val stop = PendingIntent.getService(this, 2, Intent(this, BrolyService::class.java).setAction(ACTION_STOP), flags)
        return NotificationCompat.Builder(this, BrolyApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_broly)
            .setContentTitle("Broly is listening")
            .setContentText(if (Prefs.wakeEnabled) "Say “Hey Broly”" else "Ready")
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .addAction(0, "Talk", talk)
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    // ------------------------------------------------------------------ wake word

    private fun loadWakeWord() {
        if (!Prefs.wakeEnabled) {
            if (!capturing && !Brain.busy) stopSelf()
            return
        }
        if (!WakeEngine.ready) Bus.mode.value = Mode.LOADING
        scope.launch {
            try {
                WakeEngine.ensureModel(this@BrolyService) { p -> Bus.modelProgress.value = p }
            } catch (e: Exception) {
                Bus.add(Role.ERROR, "Couldn't get the wake-word model: ${e.message}. Tap the orb to talk instead.")
            }
            Bus.modelProgress.value = -1f
            if (!capturing && !Brain.busy) startWake()
        }
    }

    private val wakeListener = object : VoskListener {
        override fun onPartialResult(hypothesis: String?) = check(hypothesis, "partial")
        override fun onResult(hypothesis: String?) = check(hypothesis, "text")
        override fun onFinalResult(hypothesis: String?) = check(hypothesis, "text")
        override fun onError(exception: Exception?) {
            WakeEngine.stop()
            main.postDelayed({ startWake() }, 2000)
        }
        override fun onTimeout() {}

        private fun check(json: String?, key: String) {
            if (json == null || capturing) return
            val heard = runCatching { JSONObject(json).optString(key) }.getOrDefault("")
            if (WakeEngine.isWake(heard)) onWake()
        }
    }

    private fun startWake() {
        if (!running || capturing) return
        if (!Prefs.wakeEnabled) {
            WakeEngine.stop()
            if (!Brain.busy) stopSelf()
            return
        }
        if (!WakeEngine.ready) {
            if (!Brain.busy) Bus.mode.value = Mode.IDLE
            return
        }
        if (!WakeEngine.start(wakeListener)) {
            main.postDelayed({ startWake() }, 2500)
            return
        }
        if (!Brain.busy) Bus.mode.value = Mode.WAITING
    }

    // ------------------------------------------------------------------ command capture

    private fun onWake() {
        if (capturing) return
        capturing = true
        WakeEngine.stop()
        Speaker.stop()
        if (Brain.busy) Brain.cancel()
        buzz()
        Bus.mode.value = Mode.LISTENING
        Overlay.show(this, "Listening…")
        main.postDelayed({ listenCommand() }, 180)
    }

    private fun listenCommand() {
        if (!running) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Bus.add(Role.ERROR, "No speech recognizer found. Install or enable the Google app.")
            endCapture()
            return
        }
        recognizer?.destroy()
        Bus.partial.value = ""
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
        }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) { Bus.level.value = rmsdB }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { Bus.level.value = 0f }
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onPartialResults(partialResults: Bundle?) {
                    val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!p.isNullOrBlank()) {
                        Bus.partial.value = p
                        Overlay.update(p)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                    dispatch(text)
                }

                override fun onError(error: Int) {
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        Bus.partial.value = "Didn't catch that."
                    } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        Bus.add(Role.ERROR, "Microphone permission is missing.")
                    }
                    endCapture()
                }
            })
            startListening(intent)
        }
    }

    private fun dispatch(text: String) {
        Bus.level.value = 0f
        recognizer?.destroy()
        recognizer = null
        capturing = false
        if (text.isBlank()) {
            endCapture()
            return
        }
        Bus.partial.value = ""
        if (text.lowercase().trim(' ', '.', '!') in STOP_WORDS) {
            Brain.cancel()
            Bus.add(Role.USER, text)
            endCapture()
            return
        }
        Overlay.update("Thinking…")
        Brain.handle(this, text) { askedQuestion ->
            if (!running) return@handle
            if (askedQuestion) {
                // Broly asked something — listen for the answer straight away.
                onWake()
            } else {
                Overlay.hide()
                startWake()
            }
        }
        // Keep the wake word on while Broly works, so "Hey Broly" can interrupt it.
        startWake()
    }

    private fun endCapture() {
        Bus.level.value = 0f
        recognizer?.destroy()
        recognizer = null
        capturing = false
        Overlay.hide()
        startWake()
        if (!Brain.busy) Bus.mode.value = Brain.restingMode()
    }

    private fun buzz() {
        runCatching {
            @Suppress("DEPRECATION")
            val v = getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
}
