package com.aryan.broly

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Broly's long-term memory about you, kept only on the phone.
 * - [about]: a free-text profile you can edit in Settings.
 * - [facts]: things Broly picked up in conversation ("Aryan's sister is Riya", "hates cold coffee").
 * - Conversation history also survives app restarts.
 */
object Memory {
    private lateinit var sp: SharedPreferences
    private const val MAX_FACTS = 300

    val facts = MutableStateFlow<List<String>>(emptyList())

    private val DEFAULT_ABOUT = """
        Name: Aryan. Lives in Jaipur, originally from Morena, Madhya Pradesh.
        Works as a Unity game developer (C#) at Assert Infotech.
        Side projects: PixelBridge Studio (solo freelance Unity brand), a YouTube Shorts channel with animated story videos, and "Light & Dark", a 2D Metroidvania made in Unity.
    """.trimIndent()

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("broly_memory", Context.MODE_PRIVATE)
        facts.value = load("facts")
    }

    var about: String
        get() = sp.getString("about", DEFAULT_ABOUT) ?: DEFAULT_ABOUT
        set(v) = sp.edit().putString("about", v).apply()

    fun remember(fact: String): String {
        val f = fact.trim()
        if (f.isEmpty()) return "Nothing to remember."
        if (facts.value.any { it.equals(f, ignoreCase = true) }) return "Already knew that."
        val updated = (facts.value + f).takeLast(MAX_FACTS)
        save("facts", updated)
        facts.value = updated
        return "Remembered: $f"
    }

    fun forget(query: String): String {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return "Forget what?"
        val gone = facts.value.filter { it.lowercase().contains(q) }
        if (gone.isEmpty()) return "Nothing in memory matches \"$query\"."
        val updated = facts.value - gone.toSet()
        save("facts", updated)
        facts.value = updated
        return "Forgot: " + gone.joinToString("; ")
    }

    fun delete(fact: String) {
        val updated = facts.value - fact
        save("facts", updated)
        facts.value = updated
    }

    fun forPrompt(): String {
        val sb = StringBuilder()
        sb.append("Profile (written by Aryan):\n").append(about.ifBlank { "(empty)" }).append("\n")
        if (facts.value.isNotEmpty()) {
            sb.append("\nThings you've learned about Aryan:\n")
            facts.value.forEach { sb.append("- ").append(it).append('\n') }
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------- conversation history

    fun loadHistory(): MutableList<JSONObject> {
        val raw = sp.getString("history", null) ?: return mutableListOf()
        return runCatching {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { arr.getJSONObject(it) }
        }.getOrDefault(mutableListOf())
    }

    fun saveHistory(history: List<JSONObject>) {
        sp.edit().putString("history", JSONArray(history).toString()).apply()
    }

    // ---------------------------------------------------------------- storage

    private fun load(key: String): List<String> {
        val raw = sp.getString(key, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        }.getOrDefault(emptyList())
    }

    private fun save(key: String, list: List<String>) {
        sp.edit().putString(key, JSONArray(list).toString()).apply()
    }
}
