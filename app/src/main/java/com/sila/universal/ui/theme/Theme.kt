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

// Brand colours taken from the SAM – Central Script logo (red tile, white lettering).
val SamRed = Color(0xFFC62828)
val SamRedDark = Color(0xFFA3141B)
val SamRedLight = Color(0xFFFF8A80)
val SilaBlue = Color(0xFF2F6FED)        // info colour (e.g. "Syncing"), not the brand colour
val SilaBlueLight = Color(0xFF6EA0FF)
val SilaNavy = Color(0xFF161112)
val SilaGreen = Color(0xFF22A55B)
val SilaAmber = Color(0xFFE09A1A)
val SilaRed = Color(0xFFE5484D)
val SilaGrey = Color(0xFF8B95A7)

/** Same diagonal red gradient as the logo tile. */
val HeaderGradient = Brush.linearGradient(listOf(Color(0xFFDE5253), Color(0xFFC73134), Color(0xFFA2131A)))

private val Light = lightColorScheme(
    primary = SamRed,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD7),
    onPrimaryContainer = Color(0xFF5C0A0E),
    secondary = Color(0xFF8C4A4A),
    secondaryContainer = Color(0xFFFFE4E1),
    tertiary = Color(0xFF7A5900),
    background = Color(0xFFF8F6F6),
    onBackground = Color(0xFF221A1A),
    surface = Color.White,
    onSurface = Color(0xFF221A1A),
    surfaceVariant = Color(0xFFF3E9E8),
    onSurfaceVariant = Color(0xFF6B5655),
    outline = Color(0xFFD7C3C1),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = SamRedLight,
    onPrimary = Color(0xFF5C0A0E),
    primaryContainer = SamRedDark,
    onPrimaryContainer = Color(0xFFFFDAD7),
    secondary = Color(0xFFE7BDB9),
    background = SilaNavy,
    onBackground = Color(0xFFF1E9E8),
    surface = Color(0xFF211A1B),
    onSurface = Color(0xFFF1E9E8),
    surfaceVariant = Color(0xFF2E2425),
    onSurfaceVariant = Color(0xFFD1BFBD),
    outline = Color(0xFF5A4847),
    error = Color(0xFFFFB4AB),
)

private val Rounded = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun SilaTheme(mode: String = "light", content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = Rounded, content = content)
}
