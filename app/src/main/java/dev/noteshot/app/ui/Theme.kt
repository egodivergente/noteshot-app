package dev.noteshot.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Gold = Color(0xFFE2B85C)
private val Navy = Color(0xFF12161F)

private val Dark = darkColorScheme(
    primary = Gold,
    onPrimary = Color(0xFF241A00),
    primaryContainer = Color(0xFF4A3A10),
    onPrimaryContainer = Color(0xFFFFE3A3),
    secondary = Color(0xFFAFC3EC),
    onSecondary = Color(0xFF14284D),
    secondaryContainer = Color(0xFF2A3A5E),
    onSecondaryContainer = Color(0xFFD9E3FF),
    background = Navy,
    onBackground = Color(0xFFE8EAF2),
    surface = Navy,
    onSurface = Color(0xFFE8EAF2),
    surfaceVariant = Color(0xFF252D3D),
    onSurfaceVariant = Color(0xFFBCC3D4),
    surfaceContainerLowest = Color(0xFF0D1017),
    surfaceContainerLow = Color(0xFF181D29),
    surfaceContainer = Color(0xFF1C2230),
    surfaceContainerHigh = Color(0xFF242B3B),
    surfaceContainerHighest = Color(0xFF2D3547),
    outline = Color(0xFF858DA0),
    outlineVariant = Color(0xFF3A4254),
)

private val Light = lightColorScheme(
    primary = Color(0xFF7A5B00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE3A3),
    onPrimaryContainer = Color(0xFF261A00),
    secondary = Color(0xFF33497A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9E3FF),
    onSecondaryContainer = Color(0xFF07194A),
    background = Color(0xFFFAF8F3),
    onBackground = Color(0xFF1D1B16),
    surface = Color(0xFFFAF8F3),
    onSurface = Color(0xFF1D1B16),
    surfaceVariant = Color(0xFFEAE4D7),
    onSurfaceVariant = Color(0xFF4C4639),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F2EA),
    surfaceContainer = Color(0xFFF0ECE2),
    surfaceContainerHigh = Color(0xFFEAE6DB),
    surfaceContainerHighest = Color(0xFFE4E0D4),
    outline = Color(0xFF7D7667),
    outlineVariant = Color(0xFFCEC6B4),
)

@Composable
fun NoteShotTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
