package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DubifyDarkColorScheme = darkColorScheme(
    primary = StudioIndigoLight,
    onPrimary = Color(0xFF0A0F2E),
    primaryContainer = StudioIndigoDarkContainer,
    onPrimaryContainer = StudioOnIndigoDarkContainer,
    secondary = DubCoralLight,
    onSecondary = Color(0xFF2E1200),
    secondaryContainer = DubCoralDarkContainer,
    onSecondaryContainer = DubCoralContainer,
    tertiary = SubtitleTealLight,
    onTertiary = Color(0xFF00201C),
    tertiaryContainer = SubtitleTealDarkContainer,
    onTertiaryContainer = SubtitleTealContainer,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = ErrorRedLight,
    errorContainer = ErrorContainerDark
)

private val DubifyLightColorScheme = lightColorScheme(
    primary = StudioIndigo,
    onPrimary = Color.White,
    primaryContainer = StudioIndigoContainer,
    onPrimaryContainer = StudioOnIndigoContainer,
    secondary = DubCoral,
    onSecondary = Color.White,
    secondaryContainer = DubCoralContainer,
    onSecondaryContainer = DubOnCoralContainer,
    tertiary = SubtitleTeal,
    onTertiary = Color.White,
    tertiaryContainer = SubtitleTealContainer,
    onTertiaryContainer = SubtitleOnTealContainer,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = ErrorRed,
    errorContainer = ErrorContainerLight
)

val DubifyShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun DubifyAiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DubifyDarkColorScheme else DubifyLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DubifyTypography,
        shapes = DubifyShapes,
        content = content
    )
}
