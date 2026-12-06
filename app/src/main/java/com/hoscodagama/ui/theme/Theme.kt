package com.hoscodagama.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val MedGridDarkColorScheme = darkColorScheme(
    primary = GridPrimary,
    onPrimary = GridOnPrimary,
    primaryContainer = GridPrimaryContainer,
    onPrimaryContainer = GridOnPrimaryContainer,
    secondary = GridSecondary,
    onSecondary = GridOnSecondary,
    secondaryContainer = GridSecondaryContainer,
    onSecondaryContainer = GridOnSecondaryContainer,
    tertiary = GridTertiary,
    onTertiary = GridOnTertiary,
    tertiaryContainer = GridTertiaryContainer,
    onTertiaryContainer = GridOnTertiaryContainer,
    background = GridBackground,
    onBackground = GridOnSurface,
    surface = GridBackground,
    onSurface = GridOnSurface,
    surfaceVariant = GridSurfaceContainerHighest,
    onSurfaceVariant = GridOnSurfaceMuted,
    surfaceContainerLowest = GridSurfaceLowest,
    surfaceContainerLow = GridSurfaceLow,
    surfaceContainer = GridSurfaceContainer,
    surfaceContainerHigh = GridSurfaceContainerHigh,
    surfaceContainerHighest = GridSurfaceContainerHighest,
    outline = GridBorderStructural,
    outlineVariant = GridOutlineVariant,
    error = GridError,
    onError = GridOnError,
    errorContainer = GridErrorContainer,
    onErrorContainer = GridOnErrorContainer,
)

val MedGridShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(12.dp)
)

@Composable
fun MedGridTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MedGridDarkColorScheme,
        typography = MedGridTypography,
        shapes = MedGridShapes,
        content = content
    )
}
