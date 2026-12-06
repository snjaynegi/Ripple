package com.ripple.player.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val RippleViolet = Color(0xFF9D8CFF)
val RippleCyan = Color(0xFF3CE6D6)
val RippleBackground = Color(0xFF0B0A12)
val RippleSurface = Color(0xFF14131E)

private val RippleColors = darkColorScheme(
    primary = RippleViolet,
    onPrimary = Color(0xFF140F33),
    secondary = RippleCyan,
    onSecondary = Color(0xFF00201D),
    background = RippleBackground,
    onBackground = Color(0xFFECEAF4),
    surface = RippleSurface,
    onSurface = Color(0xFFECEAF4),
    surfaceVariant = Color(0xFF211F2E),
    onSurfaceVariant = Color(0xFFB4B0C6),
    surfaceContainer = Color(0xFF1A1826),
    surfaceContainerHigh = Color(0xFF221F30),
    surfaceContainerLow = Color(0xFF12111B),
)

@Composable
fun RippleTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = RippleColors, content = content)
}
