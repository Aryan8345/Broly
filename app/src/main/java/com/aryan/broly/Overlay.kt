package com.aryan.broly

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/** Small floating pill at the top of the screen showing what Broly is doing, over any app. */
object Overlay {
    private val main = Handler(Looper.getMainLooper())
    private var view: TextView? = null
    private var wm: WindowManager? = null

    fun show(ctx: Context, text: String) = main.post {
        if (!Settings.canDrawOverlays(ctx)) return@post
        view?.let { it.text = format(text); return@post }
        val app = ctx.applicationContext
        val density = app.resources.displayMetrics.density
        val tv = TextView(app).apply {
            this.text = format(text)
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.04f
            maxLines = 1
            val h = (18 * density).toInt()
            val v = (10 * density).toInt()
            setPadding(h, v, h, v)
            background = GradientDrawable().apply {
                cornerRadius = 100 * density
                setColor(0xF0101012.toInt())
                setStroke((1.5f * density).toInt(), 0xFFD71921.toInt())
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (44 * density).toInt()
        }
        val manager = app.getSystemService(WindowManager::class.java)
        try {
            manager.addView(tv, lp)
            view = tv
            wm = manager
        } catch (_: Exception) {
        }
    }

    fun update(text: String) = main.post {
        view?.text = format(text)
    }

    fun hide() = main.post {
        val v = view ?: return@post
        runCatching { wm?.removeView(v) }
        view = null
    }

    private fun format(text: String) = "●  " + text.take(48)
}
