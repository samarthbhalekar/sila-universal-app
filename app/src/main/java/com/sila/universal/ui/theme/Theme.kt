package com.sila.universal.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val SilaBlue = Color(0xFF0B4FA8)
val SilaBlueLight = Color(0xFF4F8DF0)
val SilaGreen = Color(0xFF1E8E3E)
val SilaAmber = Color(0xFFB26A00)
val SilaRed = Color(0xFFC62828)
val SilaGrey = Color(0xFF6B7280)

private val Light = lightColorScheme(
    primary = SilaBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8FB),
    onPrimaryContainer = Color(0xFF062B5E),
    secondary = Color(0xFF2E6CC7),
    background = Color(0xFFF6F8FC),
    surface = Color.White,
    surfaceVariant = Color(0xFFEEF2F8),
    error = SilaRed,
)

private val Dark = darkColorScheme(
    primary = SilaBlueLight,
    onPrimary = Color(0xFF00214D),
    primaryContainer = Color(0xFF15386E),
    onPrimaryContainer = Color(0xFFDCE8FB),
    secondary = Color(0xFF8DB4F5),
    background = Color(0xFF0E1420),
    surface = Color(0xFF151C2B),
    surfaceVariant = Color(0xFF1E2738),
    error = Color(0xFFEF9A9A),
)

private val SilaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun SilaTheme(mode: String = "system", content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = SilaShapes, content = content)
}
