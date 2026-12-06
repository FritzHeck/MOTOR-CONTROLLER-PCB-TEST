package com.fritzheck.obddiag.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BackgroundDeep = Color(0xFF0A0E13)
val SurfaceDark = Color(0xFF121A23)
val SurfaceRaised = Color(0xFF1B2631)
val TrackColor = Color(0xFF243140)
val Accent = Color(0xFF00E5C3)
val AccentBlue = Color(0xFF3D8BFF)
val AccentAmber = Color(0xFFFFB020)
val AccentRed = Color(0xFFFF4D5E)
val AccentGreen = Color(0xFF3DDC84)
val TextPrimary = Color(0xFFE8EEF5)
val TextMuted = Color(0xFF8A99A8)

private val DarkScheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF00201B),
    secondary = AccentBlue,
    onSecondary = Color(0xFF001A3D),
    tertiary = AccentAmber,
    background = BackgroundDeep,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceRaised,
    onSurfaceVariant = TextMuted,
    error = AccentRed,
    onError = Color(0xFF2A0006),
)

@Composable
fun ObdTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}
