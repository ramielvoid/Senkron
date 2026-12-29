package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SenkronDarkColorScheme = darkColorScheme(
    primary = CoralPrimary,
    onPrimary = CoralOnPrimary,
    primaryContainer = CoralPrimaryContainer,
    onPrimaryContainer = CoralGlow,
    secondary = TealSync,
    onSecondary = ObsidianBg,
    secondaryContainer = TealSyncContainer,
    onSecondaryContainer = TealOnContainer,
    tertiary = VioletRoom,
    onTertiary = ObsidianBg,
    tertiaryContainer = VioletContainer,
    onTertiaryContainer = TextPrimary,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianElevated,
    surfaceContainerHighest = BorderSubtle,
    outline = BorderStrong,
    outlineVariant = BorderSubtle,
    error = ErrorRed,
    onError = ObsidianBg,
    errorContainer = ErrorContainer,
    onErrorContainer = TextPrimary
)

private val SenkronShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SenkronTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SenkronDarkColorScheme,
        typography = SenkronTypography,
        shapes = SenkronShapes,
        content = content
    )
}
