package com.aryan.broly

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The actions Claude can take on the phone, plus their JSON schemas. */
object PhoneTools {

    private data class P(val name: String, val type: String, val desc: String, val enum: List<String>? = null)

    private fun tool(name: String, desc: String, params: List<P> = emptyList(), required: List<String> = emptyList()): JSONObject {
        val props = JSONObject()
        params.forEach { p ->
            val o = JSONObject().put("type", p.type).put("description", p.desc)
            p.enum?.let { o.put("enum", JSONArray(it)) }
            props.put(p.name, o)
        }
        return JSONObject()
            .put("name", name)
            .put("description", desc)
            .put("input_schema", JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(required)))
    }

    val definitions: JSONArray by lazy {
        JSONArray(
            listOf(
                tool("open_app", "Open an installed app by its name (e.g. 'YouTube', 'WhatsApp', 'Camera'). Returns the new screen.",
                    listOf(P("name", "string", "App name as the user said it")), listOf("name")),
                tool("list_apps", "List installed apps whose names contain the query (empty query lists all).",
                    listOf(P("query", "string", "Part of the app name"))),
                tool("get_screen", "Read what is on screen now: a numbered list of elements (#id, type, text, flags, @x,y centre)."),
                tool("tap", "Tap an element by its #id from the latest screen. Returns the new screen.",
                    listOf(P("id", "integer", "Element number")), listOf("id")),
                tool("tap_text", "Tap the element showing this exact text or label. Returns the new screen.",
                    listOf(P("text", "string", "Visible text or label")), listOf("text")),
                tool("tap_xy", "Tap at screen coordinates. Returns the new screen.",
                    listOf(P("x", "integer", "x pixels"), P("y", "integer", "y pixels")), listOf("x", "y")),
                tool("long_press", "Long-press an element by #id. Returns the new screen.",
                    listOf(P("id", "integer", "Element number")), listOf("id")),
                tool("type_text", "Type text into a text field (the given #id, else the focused or first field). Set submit=true to press Enter/Search. Returns the new screen.",
                    listOf(P("text", "string", "Text to type"), P("id", "integer", "Optional field #id"), P("submit", "boolean", "Press Enter after typing")),
                    listOf("text")),
                tool("scroll", "Scroll the screen or a scrollable element. Returns the new screen.",
                    listOf(P("direction", "string", "Direction to move the content", listOf("down", "up", "left", "right")), P("id", "integer", "Optional scrollable #id")),
                    listOf("direction")),
                tool("swipe", "Swipe from one point to another. Returns the new screen.",
                    listOf(P("x1", "integer", ""), P("y1", "integer", ""), P("x2", "integer", ""), P("y2", "integer", ""), P("duration_ms", "integer", "Default 300")),
                    listOf("x1", "y1", "x2", "y2")),
                tool("press", "Press a system button. Returns the new screen.",
                    listOf(P("button", "string", "Button", listOf("back", "home", "recents", "notifications", "quick_settings", "power_menu", "lock", "screenshot"))),
                    listOf("button")),
                tool("wait", "Wait for something to load.", listOf(P("ms", "integer", "Milliseconds, max 8000")), listOf("ms")),
                tool("find_contact", "Search the phone's contacts by name. Returns names and numbers.",
                    listOf(P("name", "string", "Name or part of it")), listOf("name")),
                tool("call", "Place a phone call to a number.", listOf(P("number", "string", "Phone number")), listOf("number")),
                tool("send_sms", "Send an SMS text message directly.",
                    listOf(P("number", "string", "Phone number"), P("message", "string", "Message text")), listOf("number", "message")),
                tool("whatsapp_chat", "Open a WhatsApp chat with a phone number, with the message pre-typed. You must then get_screen and tap the Send button.",
                    listOf(P("number", "string", "Phone number with country code, e.g. 919876543210"), P("message", "string", "Message to pre-fill")),
                    listOf("number")),
                tool("set_alarm", "Set an alarm.",
                    listOf(P("hour", "integer", "0-23"), P("minute", "integer", "0-59"), P("label", "string", "Optional label")), listOf("hour", "minute")),
                tool("set_timer", "Start a countdown timer.",
                    listOf(P("seconds", "integer", "Length in seconds"), P("label", "string", "Optional label")), listOf("seconds")),
                tool("flashlight", "Turn the flashlight on or off.", listOf(P("on", "boolean", "true = on")), listOf("on")),
                tool("volume", "Set media volume.", listOf(P("percent", "integer", "0-100")), listOf("percent")),
                tool("media", "Control whatever music/video is playing.",
                    listOf(P("action", "string", "Action", listOf("play_pause", "play", "pause", "next", "previous"))), listOf("action")),
                tool("open_url", "Open a web link, or an app deep link.", listOf(P("url", "string", "URL")), listOf("url")),
                tool("web_search", "Search the web in the browser.", listOf(P("query", "string", "Search query")), listOf("query")),
                tool("open_settings", "Open a system settings page.",
                    listOf(P("page", "string", "Page", listOf("main", "wifi", "bluetooth", "display", "sound", "battery", "apps", "location", "mobile_data", "notifications", "hotspot"))),
                    listOf("page")),
                tool("device_info", "Battery level, charging state, current date and time."),
                tool("remember", "Save a lasting fact about Aryan to long-term memory (people in his life, likes, dislikes, routines, plans, goals, preferences). Use it whenever he tells you something worth knowing later — no need to ask.",
                    listOf(P("fact", "string", "One short self-contained fact, e.g. 'Aryan's best friend is Rahul (+91 98xxxxxx)'")), listOf("fact")),
                tool("forget", "Remove facts from long-term memory that contain this text.",
                    listOf(P("query", "string", "Text to match")), listOf("query")),
            )
        )
    }

    /** Short human-readable description shown in the transcript. */
    fun describe(name: String, input: JSONObject): String = when (name) {
        "open_app" -> "Opening ${input.optString("name")}"
        "get_screen" -> "Reading the screen"
        "tap" -> "Tapping #${input.optInt("id")}"
        "tap_text" -> "Tapping “${input.optString("text")}”"
        "tap_xy" -> "Tapping at ${input.optInt("x")},${input.optInt("y")}"
        "type_text" -> "Typing “${input.optString("text").take(40)}”"
        "scroll" -> "Scrolling ${input.optString("direction")}"
        "press" -> "Pressing ${input.optString("button")}"
        "find_contact" -> "Looking up ${input.optString("name")}"
        "call" -> "Calling ${input.optString("number")}"
        "send_sms" -> "Texting ${input.optString("number")}"
        "whatsapp_chat" -> "Opening WhatsApp chat"
        "set_alarm" -> "Alarm for %02d:%02d".format(input.optInt("hour"), input.optInt("minute"))
        "set_timer" -> "Timer for ${input.optInt("seconds")}s"
        "flashlight" -> if (input.optBoolean("on")) "Flashlight on" else "Flashlight off"
        "web_search" -> "Searching “${input.optString("query")}”"
        "remember" -> "Noted: ${input.optString("fact").take(50)}"
        "forget" -> "Forgetting “${input.optString("query")}”"
        else -> name.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    suspend fun execute(ctx: Context, name: String, input: JSONObject): String {
        return when (name) {
            "open_app" -> openApp(ctx, input.optString("name")).let { r ->
                if (r.startsWith("Opened")) { delay(1500); r + "\n\n" + screenOrNote() } else r
            }
            "list_apps" -> listApps(ctx, input.optString("query"))
            "get_screen" -> { delay(250); screenOrNote() }
            "tap" -> withA { it.tapElement(input.optInt("id", -1)) }.after()
            "tap_text" -> withA { it.tapText(input.optString("text")) }.after()
            "tap_xy" -> withA { it.tapAt(input.optInt("x").toFloat(), input.optInt("y").toFloat()) }.after()
            "long_press" -> withA { it.longPressElement(input.optInt("id", -1)) }.after()
            "type_text" -> withA {
                val id = if (input.has("id")) input.optInt("id") else null
                it.typeText(id, input.optString("text"), input.optBoolean("submit", false))
            }.after()
            "scroll" -> withA {
                val id = if (input.has("id")) input.optInt("id") else null
                it.scroll(input.optString("direction", "down"), id)
            }.after()
            "swipe" -> withA {
                val ok = it.swipe(
                    input.optInt("x1").toFloat(), input.optInt("y1").toFloat(),
                    input.optInt("x2").toFloat(), input.optInt("y2").toFloat(),
                    input.optLong("duration_ms", 300)
                )
                if (ok) "Swiped." else "Swipe failed."
            }.after()
            "press" -> withA { it.pressButton(input.optString("button")) }.after()
            "wait" -> { delay(input.optLong("ms", 1000).coerceIn(100, 8000)); "Waited." }
            "find_contact" -> findContact(ctx, input.optString("name"))
            "call" -> call(ctx, input.optString("number"))
            "send_sms" -> sendSms(ctx, input.optString("number"), input.optString("message"))
            "whatsapp_chat" -> whatsapp(ctx, input.optString("number"), input.optString("message")).let { r ->
                if (r.startsWith("Opened")) { delay(2000); r + "\n\n" + screenOrNote() } else r
            }
            "set_alarm" -> start(ctx, Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, input.optInt("hour"))
                .putExtra(AlarmClock.EXTRA_MINUTES, input.optInt("minute"))
                .putExtra(AlarmClock.EXTRA_MESSAGE, input.optString("label", "Broly"))
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "Alarm set.")
            "set_timer" -> start(ctx, Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, input.optInt("seconds").coerceAtLeast(1))
                .putExtra(AlarmClock.EXTRA_MESSAGE, input.optString("label", "Broly"))
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "Timer started.")
            "flashlight" -> flashlight(ctx, input.optBoolean("on", true))
            "volume" -> volume(ctx, input.optInt("percent", 50))
            "media" -> media(ctx, input.optString("action", "play_pause"))
            "open_url" -> start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(input.optString("url"))), "Opened the link.")
            "web_search" -> start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(input.optString("query")))), "Opened search results.")
            "open_settings" -> openSettings(ctx, input.optString("page", "main"))
            "device_info" -> deviceInfo(ctx)
            "remember" -> Memory.remember(input.optString("fact"))
            "forget" -> Memory.forget(input.optString("query"))
            else -> "Unknown tool: $name"
        }
    }

    // ------------------------------------------------------------------ accessibility helpers

    private const val A11Y_OFF =
        "Screen control is OFF. Tell the user to turn on Broly in Settings › Accessibility (the Setup screen in the app has a button)."

    private inline fun withA(block: (BrolyAccessibilityService) -> String): String {
        val a = BrolyAccessibilityService.instance ?: return A11Y_OFF
        return block(a)
    }

    private suspend fun String.after(): String {
        if (this == A11Y_OFF) return this
        delay(900)
        return this + "\n\nScreen now:\n" + screenOrNote()
    }

    private fun screenOrNote(): String =
        BrolyAccessibilityService.instance?.dumpScreen() ?: "(Screen reading is off — enable Broly in Accessibility settings.)"

    // ------------------------------------------------------------------ apps

    private data class AppEntry(val label: String, val pkg: String)

    private fun apps(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }
    }

    private fun openApp(ctx: Context, name: String): String {
        val q = name.lowercase().trim().removeSuffix(" app")
        if (q.isEmpty()) return "Which app?"
        val all = apps(ctx)
        val match = all.firstOrNull { it.label.lowercase() == q }
            ?: all.firstOrNull { it.label.lowercase().replace(" ", "") == q.replace(" ", "") }
            ?: all.firstOrNull { it.label.lowercase().startsWith(q) }
            ?: all.firstOrNull { it.label.lowercase().contains(q) }
            ?: all.firstOrNull { it.pkg.lowercase().contains(q.replace(" ", "")) }
            ?: return "No app called \"$name\". Similar: " +
                all.filter { a -> q.split(" ").any { w -> w.length > 2 && a.label.lowercase().contains(w) } }
                    .take(8).joinToString { it.label }.ifEmpty { "none" }
        val launch = ctx.packageManager.getLaunchIntentForPackage(match.pkg)
            ?: return "Can't launch ${match.label}."
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            ctx.startActivity(launch)
            "Opened ${match.label}."
        } catch (e: Exception) {
            "Couldn't open ${match.label}: ${e.message}"
        }
    }

    private fun listApps(ctx: Context, query: String): String {
        val q = query.lowercase().trim()
        val list = apps(ctx).filter { q.isEmpty() || it.label.lowercase().contains(q) }
        return if (list.isEmpty()) "No matching apps." else list.take(150).joinToString(", ") { it.label }
    }

    private fun start(ctx: Context, intent: Intent, ok: String): String = try {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ok
    } catch (e: ActivityNotFoundException) {
        "No app on this phone can handle that."
    } catch (e: Exception) {
        "Failed: ${e.message}"
    }

    // ------------------------------------------------------------------ contacts, calls, SMS

    private fun granted(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    private fun findContact(ctx: Context, name: String): String {
        if (!granted(ctx, Manifest.permission.READ_CONTACTS)) return "Contacts permission not granted. Ask the user to allow it in Broly's Setup screen."
        val out = LinkedHashSet<String>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%${name.trim()}%"),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        )?.use { c ->
            while (c.moveToNext() && out.size < 15) {
                val n = c.getString(0) ?: continue
                val num = c.getString(1)?.replace(" ", "")?.replace("-", "") ?: continue
                out.add("$n: $num")
            }
        }
        return if (out.isEmpty()) "No contact matching \"$name\"." else out.joinToString("\n")
    }

    private fun call(ctx: Context, number: String): String {
        val uri = Uri.parse("tel:" + Uri.encode(number))
        return if (granted(ctx, Manifest.permission.CALL_PHONE)) {
            start(ctx, Intent(Intent.ACTION_CALL, uri), "Calling $number.")
        } else {
            start(ctx, Intent(Intent.ACTION_DIAL, uri), "Phone permission is off, so I opened the dialer with $number.")
        }
    }

    private fun sendSms(ctx: Context, number: String, message: String): String {
        if (!granted(ctx, Manifest.permission.SEND_SMS)) {
            return start(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))).putExtra("sms_body", message),
                "SMS permission is off, so I opened the messages app with the text ready.")
        }
        return try {
            val sms: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ctx.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION") SmsManager.getDefault()
            }
            val parts = sms.divideMessage(message)
            sms.sendMultipartTextMessage(number, null, parts, null, null)
            "SMS sent to $number."
        } catch (e: Exception) {
            "SMS failed: ${e.message}"
        }
    }

    private fun whatsapp(ctx: Context, number: String, message: String): String {
        val digits = number.filter { it.isDigit() }.let { if (it.length == 10) "91$it" else it }
        if (digits.isEmpty()) return "Need a phone number. Use find_contact first."
        val url = "https://api.whatsapp.com/send?phone=$digits" + if (message.isNotBlank()) "&text=" + Uri.encode(message) else ""
        val pm = ctx.packageManager
        val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { pm.getLaunchIntentForPackage(it) != null }
            ?: return "WhatsApp isn't installed."
        return start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg), "Opened WhatsApp chat with $digits.")
    }

    // ------------------------------------------------------------------ hardware

    private fun flashlight(ctx: Context, on: Boolean): String = try {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "This phone has no flashlight."
        cm.setTorchMode(id, on)
        if (on) "Flashlight on." else "Flashlight off."
    } catch (e: Exception) {
        "Flashlight failed: ${e.message}"
    }

    private fun volume(ctx: Context, percent: Int): String {
        val am = ctx.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val v = (max * percent.coerceIn(0, 100) / 100f).toInt()
        am.setStreamVolume(AudioManager.STREAM_MUSIC, v, AudioManager.FLAG_SHOW_UI)
        return "Media volume set to ${percent.coerceIn(0, 100)}%."
    }

    private fun media(ctx: Context, action: String): String {
        val code = when (action) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val am = ctx.getSystemService(AudioManager::class.java)
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return "Done: $action."
    }

    private fun openSettings(ctx: Context, page: String): String {
        val action = when (page) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "mobile_data" -> Settings.ACTION_DATA_ROAMING_SETTINGS
            "notifications" -> "android.settings.NOTIFICATION_SETTINGS"
            "hotspot" -> Settings.ACTION_WIRELESS_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val result = start(ctx, Intent(action), "Opened $page settings.")
        return if (result.startsWith("Opened")) result else start(ctx, Intent(Settings.ACTION_SETTINGS), "Opened Settings.")
    }

    private fun deviceInfo(ctx: Context): String {
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        val now = SimpleDateFormat("EEEE, d MMMM yyyy, h:mm a", Locale.getDefault()).format(Date())
        return "Battery $pct%${if (charging) " (charging)" else ""}. Now: $now. Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}."
    }
}
