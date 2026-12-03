package com.aryan.broly.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.aryan.broly.Mode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Dot-matrix orb in the Nothing style. Breathes while waiting, reacts to your voice, spins while thinking. */
@Composable
fun Orb(mode: Mode, level: Float, modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "orb")
    val t by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "t"
    )
    val voice by animateFloatAsState(((level + 2f) / 12f).coerceIn(0f, 1f), label = "voice")
    val active = mode == Mode.LISTENING || mode == Mode.THINKING || mode == Mode.SPEAKING
    val accent by animateColorAsState(
        when (mode) {
            Mode.LISTENING, Mode.THINKING, Mode.SPEAKING -> Red
            Mode.WAITING -> Color.White
            Mode.LOADING, Mode.IDLE -> Color(0xFFB8B8C0)
            Mode.OFF -> Faint
        },
        label = "accent"
    )
    val glow by animateFloatAsState(if (active) 1f else 0f, tween(500), label = "glow")

    Canvas(modifier) {
        val c = center
        val maxR = size.minDimension / 2f
        val tau = (2 * PI).toFloat()
        val phase = t * tau

        if (glow > 0f) {
            drawCircle(
                Brush.radialGradient(
                    listOf(Red.copy(alpha = 0.28f * glow), Color.Transparent),
                    center = c,
                    radius = maxR * (0.75f + 0.25f * voice)
                ),
                radius = maxR,
                center = c
            )
        }

        val rings = 7
        for (ring in 1..rings) {
            val frac = ring / rings.toFloat()
            val r = maxR * 0.92f * frac
            val count = 6 * ring + 6
            val spin = when (mode) {
                Mode.THINKING -> (if (ring % 2 == 0) 1f else -1f) * phase * 0.35f
                Mode.LOADING -> phase * 0.15f
                else -> 0f
            }
            for (i in 0 until count) {
                val ang = tau * i / count + spin
                val alpha = when (mode) {
                    Mode.WAITING -> 0.18f + 0.32f * (0.5f + 0.5f * sin(phase - ring * 0.7f))
                    Mode.LISTENING -> 0.25f + 0.75f * voice * (1.1f - frac) + 0.1f * sin(phase * 2 + i)
                    Mode.THINKING -> 0.2f + 0.6f * (0.5f + 0.5f * sin(ang * 3f + phase * 2f + ring))
                    Mode.SPEAKING -> 0.25f + 0.6f * (0.5f + 0.5f * sin(phase * 3f - ring * 0.9f))
                    Mode.LOADING -> 0.15f + 0.35f * (0.5f + 0.5f * sin(ang * 2f + phase))
                    Mode.IDLE -> 0.16f + 0.1f * sin(phase - ring * 0.5f)
                    Mode.OFF -> 0.12f
                }.coerceIn(0f, 1f)
                val bump = if (mode == Mode.LISTENING) 1f + voice * 0.9f * (1f - frac) else 1f
                val dotR = maxR * 0.019f * bump
                drawCircle(
                    color = accent.copy(alpha = alpha),
                    radius = dotR,
                    center = Offset(c.x + r * cos(ang), c.y + r * sin(ang))
                )
            }
        }
        val core = maxR * (0.07f + if (mode == Mode.LISTENING) 0.05f * voice else 0f)
        drawCircle(if (active) Red else accent.copy(alpha = 0.9f), radius = core, center = c)
    }
}
