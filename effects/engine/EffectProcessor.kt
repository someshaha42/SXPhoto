package com.example.effects.engine

import android.graphics.Color
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.LayerEffectStyle
import com.example.model.ThreeDColorMode
import com.example.model.ThreeDStyleType
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

data class ThreeDStepSample(
    val stepIndex: Int,
    val t: Float,
    val offsetX: Float,
    val offsetY: Float,
    val shade: Float,
    val stepAlpha: Int,
    val perspectiveScale: Float
)

data class ThreeDStepPlan(
    val depthPx: Float,
    val blurPx: Float,
    val useBlur: Boolean,
    val baseAlpha: Int,
    val primaryColorInt: Int,
    val gradientEndColorInt: Int,
    val autoMode: Boolean,
    val colorMode: ThreeDColorMode,
    val styleType: ThreeDStyleType,
    val samples: List<ThreeDStepSample>
)

/**
 * Pure Kotlin parameter processor, clamping engine, bleed calculator, and 3D step planner
 * backed by [EffectRegistry] JSON specs.
 */
object EffectProcessor {

    fun clampOutlineWidth(width: Float): Float {
        val spec = EffectRegistry.emboss.outline
        return width.coerceIn(spec.minWidth, spec.maxWidth)
    }

    fun clampBgCornerRadius(radius: Float): Float {
        val spec = EffectRegistry.color.background
        return radius.coerceIn(spec.minCornerRadius, spec.maxCornerRadius)
    }

    fun clampBgPadding(padding: Float): Float {
        val spec = EffectRegistry.color.background
        return padding.coerceIn(spec.minPadding, spec.maxPadding)
    }

    fun clampThreeDDepth(depth: Float): Float {
        val spec = EffectRegistry.emboss.threeD
        return depth.coerceIn(spec.minDepth, spec.maxDepth)
    }

    fun clampThreeDDarken(darken: Float): Float {
        val spec = EffectRegistry.emboss.threeD
        return darken.coerceIn(spec.minDarken, spec.maxDarken)
    }

    fun clampThreeDPerspective(perspective: Float): Float {
        val spec = EffectRegistry.emboss.threeD
        return perspective.coerceIn(spec.minPerspective, spec.maxPerspective)
    }

    fun clampThreeDOpacity(opacity: Float): Float {
        val spec = EffectRegistry.emboss.threeD
        return opacity.coerceIn(spec.minOpacity, spec.maxOpacity)
    }

    fun clampThreeDBlur(blurVal: Float): Float {
        val spec = EffectRegistry.blur.threeDBlur
        return blurVal.coerceIn(spec.minBlur, spec.maxUiBlur)
    }

    fun clampThreeDRimWidth(rimWidth: Float): Float {
        val spec = EffectRegistry.emboss.threeD
        return rimWidth.coerceIn(spec.minRimWidth, spec.maxRimWidth)
    }

    fun clampShadowThickness(thickness: Float): Float {
        val spec = EffectRegistry.shadow.shadow
        return thickness.coerceIn(spec.minThickness, spec.maxThickness)
    }

    fun clampShadowDistance(distance: Float): Float {
        val spec = EffectRegistry.shadow.shadow
        return distance.coerceIn(spec.minDistance, spec.maxDistance)
    }

    /**
     * Resolves high-contrast foreground color for Reverse Outline / Reverse Background effects
     * using `contrastLuminanceThreshold` from `color.json`.
     */
    fun resolveContrastForeground(bgArgb: Int): Int {
        val r = Color.red(bgArgb)
        val g = Color.green(bgArgb)
        val b = Color.blue(bgArgb)
        val luma = (0.299 * r + 0.587 * g + 0.114 * b)
        val threshold = EffectRegistry.color.palette.contrastLuminanceThreshold.toDouble()
        return if (luma < threshold) Color.WHITE else Color.BLACK
    }

    fun computeAccentBleedPx(
        accent: LayerAccentStyle,
        scaleRatio: Float,
        includeMultiplier: Boolean = true
    ): Float {
        val active = accent.effectiveEnabledEffects()
        if (active.isEmpty()) return 0f
        val tdSpec = EffectRegistry.emboss.threeD
        val shSpec = EffectRegistry.shadow.shadow
        val blurSpec = EffectRegistry.blur
        var maxRaw = 0f
        for (mode in active) {
            val raw = when (mode) {
                LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> {
                    val mult = if (includeMultiplier) 1.7f else 1.45f
                    accent.outlineWidth * mult + 8f
                }
                LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> {
                    val mult = if (includeMultiplier) 1.7f else 1.0f
                    accent.bgPadding.coerceAtLeast(0f) * mult + 10f
                }
                LayerAccentMode.THREE_D -> {
                    accent.threeDDepth.coerceIn(0f, tdSpec.maxRenderDepth) +
                        accent.threeDBlur.coerceIn(0f, blurSpec.threeDBlur.maxRenderBlur) * blurSpec.glow.padBlurMultiplier +
                        accent.threeDRimWidth.coerceIn(0f, tdSpec.maxRimWidth) * 2f + 12f
                }
                LayerAccentMode.SHADOW -> {
                    accent.shadowThickness.coerceIn(shSpec.minThickness, shSpec.maxThickness) +
                        accent.shadowDistance.coerceIn(shSpec.minDistance, shSpec.maxDistance) * 1.2f + 10f
                }
                LayerAccentMode.NONE -> 0f
            }
            maxRaw = maxOf(maxRaw, raw)
        }
        return (maxRaw * scaleRatio.coerceAtLeast(0.05f)).coerceIn(0f, 640f)
    }

    fun computeRequiredBitmapPadPx(
        effectStyle: LayerEffectStyle,
        applyOuterStrokeAndShadow: Boolean,
        effectScale: Float,
        useTightOpaqueBoundsForBg: Boolean
    ): Float {
        val hasStroke = applyOuterStrokeAndShadow && effectStyle.strokeWidth > 0.05f
        val hasGlow = applyOuterStrokeAndShadow &&
            effectStyle.glowEnabled &&
            Color.alpha(effectStyle.glowColorArgb.toInt()) > 0
        val accent = effectStyle.accent
        val activeEffects = accent.effectiveEnabledEffects()
        val hasAccent = applyOuterStrokeAndShadow && activeEffects.isNotEmpty()
        if (!hasStroke && !hasGlow && !hasAccent) return 0f

        val blurCfg = EffectRegistry.blur
        val shCfg = EffectRegistry.shadow.shadow
        val bgCfg = EffectRegistry.color.background

        val strokePx = if (hasStroke) (effectStyle.strokeWidth * effectScale).coerceIn(1f, 120f) else 0f
        val spreadRatio = effectStyle.glowSpread.coerceIn(0f, blurCfg.glow.spreadMax) / blurCfg.glow.spreadMax
        val sizeBasePx = effectStyle.glowSize.coerceIn(0f, blurCfg.glow.sizeMax) * 0.72f * effectScale
        val spreadPx = if (hasGlow) {
            spreadRatio * (max(sizeBasePx, 12f * effectScale) * 0.65f + 10f * effectScale)
        } else 0f
        val glowBlurPx = if (hasGlow) {
            (sizeBasePx * (1f - spreadRatio * 0.25f) + 4f * effectScale).coerceIn(1.5f, 110f)
        } else 0f
        val glowPad = if (hasGlow) spreadPx + glowBlurPx * blurCfg.glow.padBlurMultiplier + 8f else 0f

        val accentOutlinePx = if (applyOuterStrokeAndShadow &&
            (LayerAccentMode.OUTLINE in activeEffects || LayerAccentMode.REVERSE_OUTLINE in activeEffects)
        ) {
            if (LayerAccentMode.REVERSE_OUTLINE !in activeEffects && accent.outlineWidth <= 0.05f) 0f
            else (accent.outlineWidth * effectScale).coerceIn(0.5f, 120f)
        } else 0f

        val bgPadL = (accent.effectiveBgPaddingLeft * effectScale).coerceIn(0f, 280f)
        val bgPadR = (accent.effectiveBgPaddingRight * effectScale).coerceIn(0f, 280f)
        val bgPadT = (accent.effectiveBgPaddingTop * 0.62f * effectScale).coerceIn(0f, 280f)
        val bgPadB = (accent.effectiveBgPaddingBottom * 0.62f * effectScale).coerceIn(0f, 280f)
        val accentBgPadPx = if (applyOuterStrokeAndShadow &&
            (LayerAccentMode.BACKGROUND in activeEffects || LayerAccentMode.REVERSE_BACKGROUND in activeEffects)
        ) {
            if (LayerAccentMode.REVERSE_BACKGROUND in activeEffects) {
                (accent.bgPadding * effectScale).coerceIn(bgCfg.reverseMinPadding, bgCfg.reverseMaxPadding)
            } else if (useTightOpaqueBoundsForBg) {
                maxOf(bgPadL, bgPadR, bgPadT, bgPadB).coerceIn(0f, 280f)
            } else {
                (accent.bgPadding * effectScale).coerceIn(0f, 280f)
            }
        } else 0f

        var accentPad = 0f
        if (hasAccent) {
            for (effectMode in activeEffects) {
                val p = when (effectMode) {
                    LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE ->
                        if (accentOutlinePx > 0f) accentOutlinePx * 1.45f + 4f else 0f
                    LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND ->
                        accentBgPadPx.coerceAtLeast(0f) + 8f
                    LayerAccentMode.THREE_D ->
                        (accent.threeDDepth.coerceAtLeast(0f) +
                            accent.threeDBlur.coerceAtLeast(0f) * blurCfg.glow.padBlurMultiplier +
                            accent.threeDRimWidth.coerceAtLeast(0f) * 2f + 8f) * effectScale
                    LayerAccentMode.SHADOW ->
                        (accent.shadowThickness.coerceIn(shCfg.minThickness, shCfg.maxThickness) +
                            accent.shadowDistance.coerceIn(shCfg.minDistance, shCfg.maxDistance) * 1.15f + 8f) * effectScale
                    LayerAccentMode.NONE -> 0f
                }
                accentPad = maxOf(accentPad, p)
            }
        }
        return ceil(maxOf(strokePx * 1.35f, glowPad, accentPad)).coerceIn(0f, 480f)
    }

    fun computeThreeDStepPlan(
        accent: LayerAccentStyle,
        scaleRatio: Float,
        opacityMultiplier: Float = 1f
    ): ThreeDStepPlan? {
        val td = EffectRegistry.emboss.threeD
        val blurSpec = EffectRegistry.blur.threeDBlur
        val depthPx = (accent.threeDDepth.coerceIn(0f, td.maxRenderDepth) * scaleRatio)
        val baseThreeDAlpha = (accent.threeDOpacity.coerceIn(0f, 1f) * opacityMultiplier * 255f)
            .roundToInt().coerceIn(0, 255)
        if (depthPx <= 0.25f || baseThreeDAlpha <= 0) return null

        val rad = Math.toRadians(accent.threeDAngleDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()
        val blurPx = when {
            accent.threeDType == ThreeDStyleType.SHADOW_3D ->
                max(accent.threeDBlur.coerceIn(0f, blurSpec.maxRenderBlur), blurSpec.shadow3DMinBlur) * scaleRatio
            accent.threeDBlur > 0.4f ->
                accent.threeDBlur.coerceIn(0f, blurSpec.maxRenderBlur) * scaleRatio
            else -> 0f
        }.coerceIn(0f, blurSpec.maxClampedBlurPx)
        val useBlur = blurPx > blurSpec.activeThreshold
        val steps = when {
            accent.threeDType == ThreeDStyleType.STACKED ->
                (depthPx / (3.8f * scaleRatio)).roundToInt().coerceIn(td.stackedMinSteps, td.stackedMaxSteps)
            useBlur ->
                ceil((depthPx / 4.5f).toDouble()).toInt().coerceIn(td.blurredMinSteps, td.blurredMaxSteps)
            else ->
                ceil((depthPx / 2.2f).toDouble()).toInt().coerceIn(td.solidMinSteps, td.solidMaxSteps)
        }

        val autoMode = accent.threeDColorMode == ThreeDColorMode.AUTO
        val darkenClamped = accent.threeDDarken.coerceIn(0f, 1f)
        val perspClamped = accent.threeDPerspective.coerceIn(0f, 1f)
        val samples = ArrayList<ThreeDStepSample>(steps)
        for (i in steps downTo 1) {
            val t = i.toFloat() / steps.toFloat()
            val shade = when {
                autoMode -> (0.24f + darkenClamped * 0.68f * (0.35f + 0.65f * t)).coerceIn(0f, 0.96f)
                accent.threeDType == ThreeDStyleType.STACKED ->
                    (darkenClamped * (0.15f + 0.85f * t) + if (i % 2 == 0) 0.14f else 0f).coerceIn(0f, 0.96f)
                else -> (darkenClamped * (0.20f + 0.80f * t)).coerceIn(0f, 0.96f)
            }
            val stepAlpha = if (accent.threeDType == ThreeDStyleType.SHADOW_3D) {
                (baseThreeDAlpha * (1f - 0.65f * t)).roundToInt().coerceIn(0, 255)
            } else {
                baseThreeDAlpha
            }
            val shrink = if (accent.threeDType == ThreeDStyleType.PERSPECTIVE) {
                (1f - perspClamped * td.perspectiveShrinkFactor * t).coerceAtLeast(td.minPerspectiveScale)
            } else 1f
            samples.add(
                ThreeDStepSample(
                    stepIndex = i,
                    t = t,
                    offsetX = dxUnit * depthPx * t,
                    offsetY = dyUnit * depthPx * t,
                    shade = shade,
                    stepAlpha = stepAlpha,
                    perspectiveScale = shrink
                )
            )
        }

        return ThreeDStepPlan(
            depthPx = depthPx,
            blurPx = blurPx,
            useBlur = useBlur,
            baseAlpha = baseThreeDAlpha,
            primaryColorInt = accent.threeDColorArgb.toInt() or (0xFF shl 24),
            gradientEndColorInt = accent.threeDGradientEndArgb.toInt() or (0xFF shl 24),
            autoMode = autoMode,
            colorMode = accent.threeDColorMode,
            styleType = accent.threeDType,
            samples = samples
        )
    }
}
