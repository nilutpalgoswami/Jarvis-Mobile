package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val JarvisDarkColorScheme = darkColorScheme(
    primary = ArcCyan,
    onPrimary = ObsidianBlack,
    primaryContainer = ArcCyanGhost,
    onPrimaryContainer = TextHoloCyan,
    secondary = StarkAmber,
    onSecondary = ObsidianBlack,
    secondaryContainer = HologramDark,
    onSecondaryContainer = StarkGold,
    tertiary = QuantumEmerald,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = TextHoloCyan,
    surface = DeepVoid,
    onSurface = TextHoloWhite,
    surfaceVariant = TechPanel,
    onSurfaceVariant = TextHoloMed,
    outline = BorderDim,
    outlineVariant = BorderBright,
    error = StealthCrimson,
    onError = Color.White
)

@Composable
fun MyApplicationTheme(
    accentColor: Color = ArcCyan,
    content: @Composable () -> Unit
) {
    val dynamicScheme = JarvisDarkColorScheme.copy(
        primary = accentColor,
        primaryContainer = accentColor.copy(alpha = 0.15f),
        onPrimaryContainer = accentColor
    )

    MaterialTheme(
        colorScheme = dynamicScheme,
        typography = Typography,
        content = content
    )
}
