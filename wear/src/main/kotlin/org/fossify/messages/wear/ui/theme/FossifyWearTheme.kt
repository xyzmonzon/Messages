package org.fossify.messages.wear.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

/**
 * Fossify brand colors mapped to Wear Material 3 roles, so every Wear M3 component (Button, Card,
 * EdgeButton, TimeText…) inherits the palette without per-component overrides. Palette mirrors the
 * web SMS client (dark navy surfaces, blue accent) so the watch and browser feel like one app.
 */
object FossifyWearColors {
    val Accent = Color(0xFF4F86F7)
    val AccentDark = Color(0xFF2B6CF6)
    val Bg = Color(0xFF0B1220)
    val Panel = Color(0xFF121A2B)
    val Panel2 = Color(0xFF172136)
    val Line = Color(0xFF223049)
    val Text = Color(0xFFE6EDF7)
    val TextMuted = Color(0xFF8B97AD)
    val White = Color(0xFFFFFFFF)
    val Danger = Color(0xFFE5534B)
    val Ok = Color(0xFF37B26B)
    val Black = Color(0xFF000000)
}

private val FossifyDarkColorScheme = ColorScheme(
    primary = FossifyWearColors.Accent,
    onPrimary = FossifyWearColors.White,
    primaryContainer = FossifyWearColors.AccentDark,
    onPrimaryContainer = FossifyWearColors.White,
    secondary = FossifyWearColors.Panel2,
    onSecondary = FossifyWearColors.Text,
    secondaryContainer = FossifyWearColors.Panel,
    onSecondaryContainer = FossifyWearColors.TextMuted,
    background = FossifyWearColors.Black,
    onBackground = FossifyWearColors.Text,
    surfaceContainer = FossifyWearColors.Panel,
    surfaceContainerLow = FossifyWearColors.Bg,
    onSurface = FossifyWearColors.Text,
    onSurfaceVariant = FossifyWearColors.TextMuted,
    error = FossifyWearColors.Danger,
    onError = FossifyWearColors.White,
)

@Composable
fun FossifyWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FossifyDarkColorScheme,
        content = content,
    )
}
