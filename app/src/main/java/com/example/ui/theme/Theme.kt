package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val PixelForgeDarkColorScheme = darkColorScheme(
    primary = MinimalistRoyalBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1A336B),
    onPrimaryContainer = Color.White,
    secondary = StudioTeal,
    onSecondary = Color(0xFF00201B),
    secondaryContainer = Color(0xFF0E3E44),
    onSecondaryContainer = Color.White,
    tertiary = StudioAmber,
    onTertiary = Color(0xFF281800),
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerHigh = DarkSurfaceElevated,
    surfaceContainerLowest = Color(0xFF121833),
    outline = DarkOutline,
    error = StudioCoral,
    onError = Color.White
)

private val PixelForgeLightColorScheme = lightColorScheme(
    primary = MinimalistRoyalBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8FF),
    onPrimaryContainer = Color.Black,
    secondary = Color(0xFF008975),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCBF7EE),
    onSecondaryContainer = Color.Black,
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerHigh = LightSurfaceElevated,
    surfaceContainerLowest = Color.White,
    outline = LightOutline,
    error = Color(0xFFDC2626),
    onError = Color.White
)

private val PixelForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PixelForgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) PixelForgeDarkColorScheme else PixelForgeLightColorScheme
    val styleColors = if (darkTheme) DarkStudioStyleColors else LightStudioStyleColors
    CompositionLocalProvider(LocalStudioStyleColors provides styleColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PixelForgeTypography,
            shapes = PixelForgeShapes,
            content = content
        )
    }
}
