package com.aryan.broly.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Red = Color(0xFFD71921)
val Bg = Color(0xFF050506)
val Panel = Color(0xFF111113)
val Panel2 = Color(0xFF18181B)
val Hairline = Color(0xFF26262B)
val Dim = Color(0xFF8B8B93)
val Faint = Color(0xFF55555C)
val Ok = Color(0xFF3DDC84)

val Mono = FontFamily.Monospace

private val scheme = darkColorScheme(
    primary = Red,
    onPrimary = Color.White,
    secondary = Color.White,
    onSecondary = Color.Black,
    background = Bg,
    onBackground = Color.White,
    surface = Panel,
    onSurface = Color.White,
    surfaceVariant = Panel2,
    onSurfaceVariant = Dim,
    outline = Hairline,
    error = Red,
)

private val type = Typography(
    headlineMedium = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 22.sp, letterSpacing = 6.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Mono, fontSize = 12.sp, letterSpacing = 1.2.sp),
    labelSmall = TextStyle(fontFamily = Mono, fontSize = 11.sp, letterSpacing = 1.sp),
)

@Composable
fun BrolyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
