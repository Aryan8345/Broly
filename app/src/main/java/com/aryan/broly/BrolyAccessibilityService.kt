package com.aryan.broly

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Broly's hands and eyes: reads the current screen as a numbered list of elements
 * and taps / types / scrolls / swipes on request.
 */
class BrolyAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: BrolyAccessibilityService? = null
            private set

        private const val MAX_NODES = 320
        private const val MAX_CHARS = 9000
    }

    private val nodes = mutableListOf<AccessibilityNodeInfo>()

    private var lastKick = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        keepListenerAlive()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        keepListenerAlive()
    }

    /**
     * Android only lets a microphone service start while the app is on screen. This service runs
     * permanently (even after reboot), so when the "Hey Broly" listener has been killed it flashes an
     * invisible activity for a split second to restart it — no need to open the app yourself.
     */
    private fun keepListenerAlive() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastKick < 15_000) return
        lastKick = now
        if (!Prefs.wakeEnabled || BrolyService.running || !Perms.mic(this)) return
        val power = getSystemService(PowerManager::class.java)
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!power.isInteractive || keyguard.isKeyguardLocked) return
        runCatching {
            startActivity(
                Intent(this, KickActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            )
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- reading

    fun dumpScreen(): String {
        val root = rootInActiveWindow ?: return "Can't read the screen right now (it may be locked or showing a secure app)."
        nodes.clear()
        val sb = StringBuilder()
        sb.append("Foreground app: ").append(root.packageName).append('\n')
        walk(root, sb)
        if (nodes.isEmpty()) sb.append("(no readable elements on screen)\n")
        val out = sb.toString()
        return if (out.length > MAX_CHARS) out.take(MAX_CHARS) + "\n…(truncated)" else out
    }

    private fun walk(n: AccessibilityNodeInfo, sb: StringBuilder) {
        if (nodes.size >= MAX_NODES) return
        if (!n.isVisibleToUser) return
        val text = n.text?.toString()?.replace('\n', ' ')?.trim()?.take(90)
        val desc = n.contentDescription?.toString()?.replace('\n', ' ')?.trim()?.take(90)
        val interesting = !text.isNullOrEmpty() || !desc.isNullOrEmpty() ||
            n.isClickable || n.isEditable || n.isScrollable || n.isCheckable || n.isLongClickable
        if (interesting) {
            val id = nodes.size
            nodes.add(n)
            val r = Rect()
            n.getBoundsInScreen(r)
            sb.append('#').append(id).append(' ')
                .append(n.className?.toString()?.substringAfterLast('.') ?: "View")
            if (!text.isNullOrEmpty()) sb.append(" \"").append(text).append('"')
            if (!desc.isNullOrEmpty() && desc != text) sb.append(" desc=\"").append(desc).append('"')
            if (n.isEditable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val hint = n.hintText?.toString()
                if (!hint.isNullOrEmpty() && hint != text) sb.append(" hint=\"").append(hint.take(60)).append('"')
            }
            val viewId = n.viewIdResourceName?.substringAfterLast('/')
            if (!viewId.isNullOrEmpty()) sb.append(" id=").append(viewId)
            val flags = buildList {
                if (n.isClickable) add("tap")
                if (n.isLongClickable) add("long")
                if (n.isEditable) add("edit")
                if (n.isScrollable) add("scroll")
                if (n.isCheckable) add(if (n.isChecked) "on" else "off")
                if (n.isSelected) add("selected")
                if (n.isFocused) add("focused")
                if (!n.isEnabled) add("disabled")
            }
            if (flags.isNotEmpty()) sb.append(" [").append(flags.joinToString(",")).append(']')
            sb.append(" @").append(r.centerX()).append(',').append(r.centerY()).append('\n')
        }
        for (i in 0 until n.childCount) {
            val child = n.getChild(i) ?: continue
            walk(child, sb)
        }
    }

    private fun node(id: Int): AccessibilityNodeInfo? = nodes.getOrNull(id)?.takeIf { it.refresh() }

    // ---------------------------------------------------------------- acting

    suspend fun tapElement(id: Int): String {
        val n = node(id) ?: return "Element #$id is gone. Call get_screen again."
        return if (clickNode(n)) "Tapped #$id." else "Couldn't tap #$id."
    }

    suspend fun longPressElement(id: Int): String {
        val n = node(id) ?: return "Element #$id is gone. Call get_screen again."
        if (n.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return "Long-pressed #$id."
        val r = Rect().also { n.getBoundsInScreen(it) }
        return if (press(r.exactCenterX(), r.exactCenterY(), 750)) "Long-pressed #$id." else "Couldn't long-press #$id."
    }

    suspend fun tapText(text: String): String {
        val root = rootInActiveWindow ?: return "Can't read the screen."
        val matches = root.findAccessibilityNodeInfosByText(text).filter { it.isVisibleToUser }
        if (matches.isEmpty()) return "No element with text \"$text\" on screen."
        val best = matches.firstOrNull {
            it.text?.toString().equals(text, true) || it.contentDescription?.toString().equals(text, true)
        } ?: matches.first()
        return if (clickNode(best)) "Tapped \"$text\"." else "Couldn't tap \"$text\"."
    }

    suspend fun tapAt(x: Float, y: Float): String =
        if (press(x, y, 60)) "Tapped at ${x.toInt()},${y.toInt()}." else "Tap failed."

    fun typeText(id: Int?, text: String, submit: Boolean): String {
        val target = (if (id != null) node(id) else null)
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: nodes.firstOrNull { it.isEditable && it.refresh() }
            ?: return "No text field found. Tap a text box first or call get_screen."
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (!target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (!target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return "Couldn't type into that field."
        }
        if (submit) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            } else {
                return "Typed the text, but pressing Enter needs Android 11+. Tap the send/search button instead."
            }
        }
        return if (submit) "Typed and pressed Enter." else "Typed the text."
    }

    suspend fun scroll(direction: String, id: Int?): String {
        val forward = direction == "down" || direction == "right"
        val target = (if (id != null) node(id) else null) ?: nodes.firstOrNull { it.isScrollable && it.refresh() }
        if (target != null) {
            val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (target.performAction(action)) return "Scrolled $direction."
        }
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val ok = when (direction) {
            "down" -> swipe(w / 2, h * 0.72f, w / 2, h * 0.28f, 350)
            "up" -> swipe(w / 2, h * 0.28f, w / 2, h * 0.72f, 350)
            "right" -> swipe(w * 0.8f, h / 2, w * 0.2f, h / 2, 300)
            else -> swipe(w * 0.2f, h / 2, w * 0.8f, h / 2, 300)
        }
        return if (ok) "Scrolled $direction." else "Scroll failed."
    }

    fun pressButton(button: String): String {
        val action = when (button) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            "power_menu" -> GLOBAL_ACTION_POWER_DIALOG
            "lock" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_LOCK_SCREEN else return "Needs Android 9+."
            "screenshot" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_TAKE_SCREENSHOT else return "Needs Android 9+."
            else -> return "Unknown button: $button"
        }
        return if (performGlobalAction(action)) "Pressed $button." else "Couldn't press $button."
    }

    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        return gesture(path, durationMs.coerceIn(50, 3000))
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var p: AccessibilityNodeInfo? = n
        while (p != null && !p.isClickable) p = p.parent
        if (p != null && p.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val r = Rect().also { n.getBoundsInScreen(it) }
        return press(r.exactCenterX(), r.exactCenterY(), 60)
    }

    private suspend fun press(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        return gesture(path, durationMs)
    }

    private suspend fun gesture(path: Path, durationMs: Long): Boolean = suspendCancellableCoroutine { cont ->
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        val sent = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                if (cont.isActive) cont.resume(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                if (cont.isActive) cont.resume(false)
            }
        }, null)
        if (!sent && cont.isActive) cont.resume(false)
    }
}
