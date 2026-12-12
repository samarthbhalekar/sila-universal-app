package com.sila.universal.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val SilaBlue = Color(0xFF2F6FED)
val SilaBlueLight = Color(0xFF6EA0FF)
val SilaNavy = Color(0xFF0B1426)
val SilaGreen = Color(0xFF22A55B)
val SilaAmber = Color(0xFFE09A1A)
val SilaRed = Color(0xFFE5484D)
val SilaGrey = Color(0xFF8B95A7)

val HeaderGradient = Brush.linearGradient(listOf(Color(0xFF1E4FD8), Color(0xFF0E2A6B), Color(0xFF0B1426)))

private val Light = lightColorScheme(
    primary = SilaBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF0A2A6B),
    secondary = Color(0xFF00A3A3),
    background = Color(0xFFF3F6FC),
    surface = Color.White,
    surfaceVariant = Color(0xFFE9EEF7),
    onSurfaceVariant = Color(0xFF55607A),
    error = SilaRed,
)

private val Dark = darkColorScheme(
    primary = SilaBlueLight,
    onPrimary = Color(0xFF001A4D),
    primaryContainer = Color(0xFF1A3A80),
    onPrimaryContainer = Color(0xFFDCE6FF),
    secondary = Color(0xFF4FD1C5),
    background = SilaNavy,
    onBackground = Color(0xFFE7ECF5),
    surface = Color(0xFF121D33),
    onSurface = Color(0xFFE7ECF5),
    surfaceVariant = Color(0xFF1A2742),
    onSurfaceVariant = Color(0xFFA4B0C8),
    outline = Color(0xFF33425F),
    error = Color(0xFFFF8A8A),
)

private val Rounded = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun SilaTheme(mode: String = "dark", content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = Rounded, content = content)
}
