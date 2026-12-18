package com.replayradio.android.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color

val DarkBg = Color(0xFF08080A)
val DarkPanel = Color(0xFF101013)
val DarkPanel2 = Color(0xFF16161A)
val DarkText = Color(0xFFF2F2F4)
val DarkMuted = Color(0xFF9A9AA2)
val DefaultRed = Color(0xFFFF3B4E)

val LightBg = Color(0xFFF7F7FA)
val LightPanel = Color(0xFFFFFFFF)
val LightPanel2 = Color(0xFFEEEFF4)
val LightText = Color(0xFF121216)
val LightMuted = Color(0xFF5F5F69)
val LightDefaultRed = Color(0xFFD81E33)

val AccentPalette = listOf(
    "#FF3B4E",
    "#FF6B35",
    "#F59E0B",
    "#10B981",
    "#06B6D4",
    "#3B82F6",
    "#8B5CF6",
    "#EC4899"
)

fun parseHexColor(hex: String, fallback: Color = DefaultRed): Color {
    return runCatching {
        val clean = hex.trim().removePrefix("#")
        val value = when (clean.length) {
            6 -> 0xFF000000L or clean.toLong(16)
            8 -> clean.toLong(16)
            else -> return fallback
        }
        Color(value)
    }.getOrDefault(fallback)
}

@Composable
fun ReplayRadioTheme(
    darkTheme: Boolean = true,
    accentHex: String = "#FF3B4E",
    content: @Composable () -> Unit
) {
    val rawAccent = parseHexColor(accentHex, if (darkTheme) DefaultRed else LightDefaultRed)
    val animatedAccent by animateColorAsState(
        targetValue = rawAccent,
        animationSpec = tween(durationMillis = 450),
        label = "accentColor"
    )

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = animatedAccent,
            onPrimary = Color.White,
            primaryContainer = animatedAccent.copy(alpha = 0.16f),
            onPrimaryContainer = animatedAccent,
            secondary = animatedAccent,
            background = DarkBg,
            onBackground = DarkText,
            surface = DarkPanel,
            onSurface = DarkText,
            surfaceVariant = DarkPanel2,
            onSurfaceVariant = DarkMuted,
            outline = Color.White.copy(alpha = 0.12f)
        )
    } else {
        lightColorScheme(
            primary = animatedAccent,
            onPrimary = Color.White,
            primaryContainer = animatedAccent.copy(alpha = 0.12f),
            onPrimaryContainer = animatedAccent,
            secondary = animatedAccent,
            background = LightBg,
            onBackground = LightText,
            surface = LightPanel,
            onSurface = LightText,
            surfaceVariant = LightPanel2,
            onSurfaceVariant = LightMuted,
            outline = Color.Black.copy(alpha = 0.12f)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
