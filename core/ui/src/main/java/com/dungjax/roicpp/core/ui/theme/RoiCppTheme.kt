package com.dungjax.roicpp.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object IdePalette {
    val DarkSurface = Color(0xFF1E222A)
    val DarkSurfaceVariant = Color(0xFF282C34)
    val DarkBackground = Color(0xFF181B20)
    val DarkBorder = Color(0xFF333842)
    val AccentBlue = Color(0xFF61AFEF)
    val AccentGreen = Color(0xFF98C379)
    val AccentOrange = Color(0xFFE5C07B)
    val AccentRed = Color(0xFFE06C75)
    val AccentPurple = Color(0xFFC678DD)
    val TextPrimaryDark = Color(0xFFABB2BF)
    val TextSecondaryDark = Color(0xFF7F848E)
}

private val RoiCppDarkScheme = darkColorScheme(
    primary = IdePalette.AccentBlue,
    onPrimary = Color(0xFF0D1117),
    secondary = IdePalette.AccentGreen,
    onSecondary = Color(0xFF0D1117),
    tertiary = IdePalette.AccentPurple,
    background = IdePalette.DarkBackground,
    onBackground = Color(0xFFE6EDF3),
    surface = IdePalette.DarkSurface,
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = IdePalette.DarkSurfaceVariant,
    onSurfaceVariant = IdePalette.TextPrimaryDark,
    outline = IdePalette.DarkBorder,
    error = IdePalette.AccentRed,
    onError = Color(0xFF1B0A0C)
)

private val RoiCppLightScheme = lightColorScheme(
    primary = Color(0xFF0969DA),
    onPrimary = Color.White,
    secondary = Color(0xFF1A7F37),
    onSecondary = Color.White,
    tertiary = Color(0xFF8250DF),
    background = Color(0xFFF6F8FA),
    onBackground = Color(0xFF1F2328),
    surface = Color.White,
    onSurface = Color(0xFF1F2328),
    surfaceVariant = Color(0xFFEAEEF2),
    onSurfaceVariant = Color(0xFF57606A),
    outline = Color(0xFFD0D7DE),
    error = Color(0xFFCF222E),
    onError = Color.White
)

@Composable
fun RoiCppTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) RoiCppDarkScheme else RoiCppLightScheme,
        content = content
    )
}
