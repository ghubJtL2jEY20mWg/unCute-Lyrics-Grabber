package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = GeniusYellow,
    onPrimary = Color(0xFF141418),
    primaryContainer = Color(0xFF3B3500),
    onPrimaryContainer = GeniusYellow,
    secondary = TealAccent,
    onSecondary = Color(0xFF00363D),
    secondaryContainer = ObsidianSurfaceHigh,
    onSecondaryContainer = InkText,
    tertiary = GeniusYellow,
    onTertiary = Color(0xFF141418),
    background = ObsidianBg,
    onBackground = InkText,
    surface = ObsidianSurface,
    onSurface = InkText,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = MutedText,
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    outline = ObsidianOutline,
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF3B0000)
)

private val LightColorScheme = lightColorScheme(
    primary = EditorialGoldPrimary,
    onPrimary = Color.White,
    primaryContainer = EditorialGoldContainer,
    onPrimaryContainer = EditorialDarkText,
    secondary = TealAccentDark,
    onSecondary = Color.White,
    secondaryContainer = EditorialLightSurfaceHigh,
    onSecondaryContainer = EditorialDarkText,
    tertiary = TagAccentLight,
    onTertiary = Color.White,
    background = EditorialLightBg,
    onBackground = EditorialDarkText,
    surface = EditorialLightSurface,
    onSurface = EditorialDarkText,
    surfaceVariant = EditorialLightSurfaceHigh,
    onSurfaceVariant = EditorialMutedText,
    surfaceContainer = EditorialLightSurface,
    surfaceContainerHigh = EditorialLightSurfaceHigh,
    outline = Color(0xFFD5D2C6),
    error = Color(0xFFBA1A1A),
    onError = Color.White
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
