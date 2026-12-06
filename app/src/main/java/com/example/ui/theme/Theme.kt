package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorOutlineSubtle = androidx.compose.ui.graphics.Color(0xFF1B2432)

private val MonjaroDarkColorScheme = darkColorScheme(
    primary = AuroraTeal,
    onPrimary = ObsidianBg,
    primaryContainer = AuroraTealContainer,
    onPrimaryContainer = AuroraTeal,
    secondary = ChampagneGold,
    onSecondary = ObsidianBg,
    secondaryContainer = ChampagneGoldContainer,
    onSecondaryContainer = ChampagneGold,
    tertiary = StatusInfo,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = CockpitSurface,
    onSurface = TextPrimary,
    surfaceVariant = CockpitSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = CockpitSurface,
    surfaceContainer = CockpitSurfaceHigh,
    surfaceContainerHigh = CockpitSurfaceBright,
    outline = CockpitBorder,
    outlineVariant = ColorOutlineSubtle,
    error = StatusError,
    onError = TextPrimary
)

val MonjaroShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MonjaroLinkTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MonjaroDarkColorScheme,
        typography = MonjaroTypography,
        shapes = MonjaroShapes,
        content = content
    )
}
