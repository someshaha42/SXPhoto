package com.example.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class StudioStyleColors(
    val isDark: Boolean,
    val backdropTop: Color,
    val backdropMid: Color,
    val backdropHorizon: Color,
    val backdropBottom: Color,
    val orbPrimary: Color,
    val orbSecondary: Color,
    val glassFill: Color,
    val glassFillElevated: Color,
    val glassFillStrong: Color,
    val glassBorderHighlight: Color,
    val glassBorderSubtle: Color,
    val neuSurface: Color,
    val neuRecessed: Color,
    val neuHighlight: Color,
    val neuShadow: Color,
    val minimalistPrimary: Color,
    val minimalistSecondary: Color
) {
    /** Pure White in Dark Mode, pure Black in Light Mode for icons and labels. */
    val ink: Color
        get() = if (isDark) Color.White else Color.Black
}

val DarkStudioStyleColors = StudioStyleColors(
    isDark = true,
    backdropTop = AtmosphericDeepIndigo,
    backdropMid = Color(0xFF232C70),
    backdropHorizon = Color(0xFF3E3D9E),
    backdropBottom = Color(0xFF141D42),
    orbPrimary = AtmosphericRoyalViolet.copy(alpha = 0.42f),
    orbSecondary = AtmosphericHorizonGlow.copy(alpha = 0.28f),
    glassFill = Color(0xFF1D274A).copy(alpha = 0.72f),
    glassFillElevated = Color(0xFF26335E).copy(alpha = 0.80f),
    glassFillStrong = Color(0xFF18203D).copy(alpha = 0.90f),
    glassBorderHighlight = Color.White.copy(alpha = 0.34f),
    glassBorderSubtle = Color.White.copy(alpha = 0.10f),
    neuSurface = NeuDarkSurface,
    neuRecessed = NeuDarkRecessed,
    neuHighlight = Color(0xFF32406E).copy(alpha = 0.55f),
    neuShadow = Color(0xFF060917).copy(alpha = 0.78f),
    minimalistPrimary = MinimalistRoyalBlue,
    minimalistSecondary = StudioTeal
)

val LightStudioStyleColors = StudioStyleColors(
    isDark = false,
    backdropTop = LightPorcelainTop,
    backdropMid = LightPorcelainMid,
    backdropHorizon = Color(0xFFE4ECFA),
    backdropBottom = LightPorcelainBottom,
    orbPrimary = LightOrbBlue.copy(alpha = 0.30f),
    orbSecondary = LightOrbViolet.copy(alpha = 0.24f),
    glassFill = Color.White.copy(alpha = 0.74f),
    glassFillElevated = Color.White.copy(alpha = 0.86f),
    glassFillStrong = Color.White.copy(alpha = 0.94f),
    glassBorderHighlight = Color.White.copy(alpha = 0.92f),
    glassBorderSubtle = Color(0xFFB7C7E3).copy(alpha = 0.55f),
    neuSurface = NeuLightSurface,
    neuRecessed = NeuLightRecessed,
    neuHighlight = Color.White.copy(alpha = 0.94f),
    neuShadow = Color(0xFFB5C3DB).copy(alpha = 0.70f),
    minimalistPrimary = MinimalistRoyalBlue,
    minimalistSecondary = Color(0xFF008975)
)

val LocalStudioStyleColors = staticCompositionLocalOf { DarkStudioStyleColors }

object StudioStyleTheme {
    val colors: StudioStyleColors
        @Composable
        @ReadOnlyComposable
        get() = LocalStudioStyleColors.current
}

@Composable
fun studioFilterChipColors(
    selectedContainerColor: Color = StudioStyleTheme.colors.minimalistPrimary.copy(
        alpha = if (StudioStyleTheme.colors.isDark) 0.28f else 0.16f
    )
): SelectableChipColors {
    val ink = StudioStyleTheme.colors.ink
    return FilterChipDefaults.filterChipColors(
        containerColor = Color.Transparent,
        labelColor = ink,
        iconColor = ink,
        selectedContainerColor = selectedContainerColor,
        selectedLabelColor = ink,
        selectedLeadingIconColor = ink,
        selectedTrailingIconColor = ink
    )
}

@Composable
fun studioOutlinedButtonColors(): ButtonColors {
    val ink = StudioStyleTheme.colors.ink
    return ButtonDefaults.outlinedButtonColors(
        contentColor = ink,
        disabledContentColor = ink.copy(alpha = 0.40f)
    )
}

@Composable
fun studioTextButtonColors(): ButtonColors {
    val ink = StudioStyleTheme.colors.ink
    return ButtonDefaults.textButtonColors(
        contentColor = ink,
        disabledContentColor = ink.copy(alpha = 0.40f)
    )
}

@Composable
fun studioTonalButtonColors(): ButtonColors {
    val style = StudioStyleTheme.colors
    val ink = style.ink
    return ButtonDefaults.filledTonalButtonColors(
        containerColor = style.minimalistPrimary.copy(alpha = if (style.isDark) 0.24f else 0.14f),
        contentColor = ink,
        disabledContentColor = ink.copy(alpha = 0.40f)
    )
}

/**
 * Atmospheric Glassmorphism backdrop inspired by deep indigo/violet glow in Dark mode
 * and cool frosted porcelain in Light mode.
 */
@Composable
fun StudioAtmosphericBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val style = StudioStyleTheme.colors
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        style.backdropTop,
                        style.backdropMid,
                        style.backdropHorizon,
                        style.backdropBottom
                    )
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w > 0f && h > 0f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(style.orbPrimary, Color.Transparent),
                        center = Offset(w * 0.18f, h * 0.18f),
                        radius = w * 0.72f
                    ),
                    radius = w * 0.72f,
                    center = Offset(w * 0.18f, h * 0.18f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(style.orbSecondary, Color.Transparent),
                        center = Offset(w * 0.86f, h * 0.62f),
                        radius = w * 0.68f
                    ),
                    radius = w * 0.68f,
                    center = Offset(w * 0.86f, h * 0.62f)
                )
            }
        }
        content()
    }
}

/**
 * Translucent Glassmorphism surface with diagonal luminous hairline border.
 */
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(18.dp),
    elevated: Boolean = false,
    strong: Boolean = false,
    tintOverride: Color? = null,
    borderWidth: Dp = 1.dp
): Modifier = composed {
    val style = StudioStyleTheme.colors
    val fillColor = tintOverride ?: when {
        strong -> style.glassFillStrong
        elevated -> style.glassFillElevated
        else -> style.glassFill
    }
    this
        .clip(shape)
        .background(fillColor, shape)
        .border(
            width = borderWidth,
            brush = Brush.linearGradient(
                colors = listOf(style.glassBorderHighlight, style.glassBorderSubtle)
            ),
            shape = shape
        )
}

/**
 * Pure-Compose Neumorphic extruded card / pill with dual soft top-left highlight & bottom-right shadow.
 * Safe in Robolectric and all Android 13–17 GPUs without BlurMaskFilter issues.
 */
fun Modifier.neumorphicRaised(
    cornerRadius: Dp = 18.dp,
    surfaceOverride: Color? = null,
    selectedBorderColor: Color? = null,
    borderWidth: Dp = 1.dp
): Modifier = composed {
    val style = StudioStyleTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    val fill = surfaceOverride ?: style.neuSurface
    val borderBrush = if (selectedBorderColor != null) {
        Brush.linearGradient(listOf(selectedBorderColor, selectedBorderColor.copy(alpha = 0.65f)))
    } else {
        Brush.linearGradient(listOf(style.glassBorderHighlight, style.glassBorderSubtle))
    }

    this
        .drawBehind {
            val radiusPx = cornerRadius.toPx()
            val cr = CornerRadius(radiusPx, radiusPx)
            val shadowOffset = 4.dp.toPx()
            val highlightOffset = 2.5.dp.toPx()
            // Bottom-right soft neumorphic shadow (2-layer step for softness)
            drawRoundRect(
                color = style.neuShadow.copy(alpha = style.neuShadow.alpha * 0.45f),
                topLeft = Offset(shadowOffset, shadowOffset),
                size = Size(size.width, size.height),
                cornerRadius = cr
            )
            drawRoundRect(
                color = style.neuShadow.copy(alpha = style.neuShadow.alpha * 0.72f),
                topLeft = Offset(shadowOffset * 0.55f, shadowOffset * 0.55f),
                size = Size(size.width, size.height),
                cornerRadius = cr
            )
            // Top-left soft neumorphic highlight
            drawRoundRect(
                color = style.neuHighlight.copy(alpha = style.neuHighlight.alpha * 0.55f),
                topLeft = Offset(-highlightOffset, -highlightOffset),
                size = Size(size.width, size.height),
                cornerRadius = cr
            )
        }
        .clip(shape)
        .background(fill, shape)
        .border(borderWidth, borderBrush, shape)
}

/**
 * Pure-Compose Neumorphic recessed groove for tracks, segmented pills, and wells.
 */
fun Modifier.neumorphicRecessed(
    cornerRadius: Dp = 14.dp,
    surfaceOverride: Color? = null
): Modifier = composed {
    val style = StudioStyleTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    val fill = surfaceOverride ?: style.neuRecessed
    this
        .clip(shape)
        .background(fill, shape)
        .border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(style.neuShadow.copy(alpha = 0.55f), style.neuHighlight.copy(alpha = 0.40f))
            ),
            shape = shape
        )
}
