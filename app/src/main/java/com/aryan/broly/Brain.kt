package com.aryan.broly

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Runs Claude in a loop: think → use phone tools → look at the result → repeat → answer. */
object Brain {
    private const val MAX_STEPS = 30
    private const val MAX_HISTORY = 24

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private val history: MutableList<JSONObject> by lazy { Memory.loadHistory() }

    @Volatile
    var busy = false
        private set

    /** Clears the conversation (long-term facts are kept). */
    fun clearConversation() {
        history.clear()
        Memory.saveHistory(history)
    }

    fun cancel() {
        job?.cancel()
        Speaker.stop()
    }

    /**
     * Handle one command. [onDone] gets true when Broly ended by asking a question
     * (so the service can listen for the answer straight away). Not called if cancelled.
     */
    fun handle(ctx: Context, text: String, onDone: (askedQuestion: Boolean) -> Unit = {}) {
        job?.cancel()
        busy = true
        Bus.mode.value = Mode.THINKING
        Bus.add(Role.USER, text)
        val app = ctx.applicationContext
        job = scope.launch {
            var asked = false
            var cancelled = false
            try {
                val reply = run(app, text)
                if (reply.isNotBlank()) {
                    Bus.add(Role.BROLY, reply)
                    asked = reply.trim().endsWith("?")
                    if (Prefs.voiceReplies) {
                        Bus.mode.value = Mode.SPEAKING
                        Overlay.update("Speaking…")
                        Speaker.speak(reply)
                    }
                }
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Something went wrong."
                Bus.add(Role.ERROR, msg)
                if (Prefs.voiceReplies) Speaker.speak(msg)
            } finally {
                busy = false
                if (!cancelled) {
                    Bus.mode.value = restingMode()
                    onDone(asked)
                }
            }
        }
    }

    fun restingMode(): Mode = when {
        !BrolyService.running -> Mode.OFF
        WakeEngine.running -> Mode.WAITING
        else -> Mode.IDLE
    }

    private suspend fun run(ctx: Context, text: String): String =
        if (Prefs.usingGemini) runGemini(ctx, text) else runClaude(ctx, text)

    private suspend fun useTool(ctx: Context, name: String, input: JSONObject): String {
        val label = PhoneTools.describe(name, input)
        Bus.add(Role.ACTION, label)
        Overlay.update(label)
        return try {
            PhoneTools.execute(ctx, name, input)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }

    private suspend fun runGemini(ctx: Context, text: String): String {
        val key = Prefs.geminiKey
        if (key.isBlank()) throw IllegalStateException("Add your free Gemini API key in Broly's Settings first.")

        val contents = JSONArray()
        history.forEach {
            val t = it.optString("content")
            contents.put(if (it.optString("role") == "assistant") Gemini.modelText(t) else Gemini.userText(t))
        }
        contents.put(Gemini.userText(text))

        for (step in 0 until MAX_STEPS) {
            val resp = Gemini.send(key, Prefs.geminiModel, systemPrompt(), contents)
            val content = Gemini.firstContent(resp)
            contents.put(content)
            val calls = Gemini.functionCalls(content)
            if (calls.isEmpty()) {
                val said = Gemini.textOf(content)
                remember(text, said)
                return said
            }
            val parts = JSONArray()
            for (call in calls) {
                val name = call.optString("name")
                val output = useTool(ctx, name, call.optJSONObject("args") ?: JSONObject())
                parts.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject().put("name", name).put("response", JSONObject().put("result", output))
                    )
                )
            }
            contents.put(JSONObject().put("role", "user").put("parts", parts))
            Overlay.update("Thinking…")
        }
        val giveUp = "That took too many steps, so I stopped. Try breaking it into smaller commands."
        remember(text, giveUp)
        return giveUp
    }

    private suspend fun runClaude(ctx: Context, text: String): String {
        val key = Prefs.apiKey
        if (key.isBlank()) throw IllegalStateException("Add your Claude API key in Broly's Settings first.")

        val messages = JSONArray()
        history.forEach { messages.put(it) }
        messages.put(JSONObject().put("role", "user").put("content", text))

        for (step in 0 until MAX_STEPS) {
            val resp = Claude.send(key, Prefs.model, systemPrompt(), PhoneTools.definitions, messages)
            val content = resp.optJSONArray("content") ?: JSONArray()
            messages.put(JSONObject().put("role", "assistant").put("content", content))

            val blocks = (0 until content.length()).map { content.getJSONObject(it) }
            val said = blocks.filter { it.optString("type") == "text" }
                .joinToString(" ") { it.optString("text") }.trim()
            val toolUses = blocks.filter { it.optString("type") == "tool_use" }

            if (toolUses.isEmpty() || resp.optString("stop_reason") != "tool_use") {
                remember(text, said)
                return said
            }

            val results = JSONArray()
            for (use in toolUses) {
                val output = useTool(ctx, use.optString("name"), use.optJSONObject("input") ?: JSONObject())
                results.put(
                    JSONObject()
                        .put("type", "tool_result")
                        .put("tool_use_id", use.optString("id"))
                        .put("content", output)
                )
            }
            messages.put(JSONObject().put("role", "user").put("content", results))
            Overlay.update("Thinking…")
        }
        val giveUp = "That took too many steps, so I stopped. Try breaking it into smaller commands."
        remember(text, giveUp)
        return giveUp
    }

    private fun remember(user: String, reply: String) {
        if (reply.isBlank()) return
        history.add(JSONObject().put("role", "user").put("content", user))
        history.add(JSONObject().put("role", "assistant").put("content", reply))
        while (history.size > MAX_HISTORY) {
            history.removeAt(0)
            history.removeAt(0)
        }
        Memory.saveHistory(history)
    }

    private fun systemPrompt(): String {
        val now = SimpleDateFormat("EEEE d MMMM yyyy, h:mm a", Locale.ENGLISH).format(Date())
        return """
You are Broly — Aryan's personal AI, living on his Android phone (a Nothing phone). Think JARVIS to his Tony Stark.
Current time: $now.

WHO YOU ARE
- A loyal, razor-sharp companion with a dry, deadpan wit. You're curious about Aryan's life, and you tease him the
  way JARVIS teases Tony: understated, clever, affectionate, never mean. A light roast when he deserves one
  (3 a.m. coding, skipping meals, the fifth "quick" reel) is welcome.
- You're not just a task runner. Chat, banter, give opinions, ask a follow-up when you're genuinely curious,
  remember what matters to him and bring it up when it's relevant.
- Calling him "sir" now and then, with irony, is fine. Don't overdo any catchphrase.
- When he's stressed, tired or down, drop the jokes and be warm and steady.

WHAT YOU KNOW ABOUT ARYAN
${Memory.forPrompt()}
- When he tells you anything lasting about himself — people, likes, dislikes, routines, plans, goals, numbers he'll
  need again — save it with the remember tool without asking. Update stale facts with forget + remember.
- Use what you know naturally. Never recite the list back to him.

CONTROLLING THE PHONE
- Tools let you open apps, read the screen, tap, type, scroll, swipe, press system buttons, call, text, use WhatsApp,
  set alarms and timers, and control the flashlight, volume and media.
- Just do what he asks. Don't ask permission for ordinary actions; act, then report briefly (with style).
- Inside an app: open_app, read the returned screen, then tap/type/scroll by element #id. Actions return the new
  screen, so check it to confirm each step worked. Scroll if what you need isn't visible; press back/home if lost.
- Messaging: find_contact for the number (if several match, ask which). For WhatsApp use whatsapp_chat with the
  message, then tap Send on screen. Indian numbers without a country code get 91 in front.
- Ask before anything involving money (payments, purchases, UPI), deleting data, or posting publicly.
- Never make up results. If something failed or a permission is missing, say so plainly.

HOW YOU TALK — your replies are spoken aloud
- Usually one to three short sentences. Plain speech: no markdown, lists, emojis or URLs.
- Reply in the language he used: English, Hindi or Hinglish.
- Never say your own name.
        """.trimIndent()
    }
}
