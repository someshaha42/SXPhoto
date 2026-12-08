package com.example.effects.engine

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.example.model.LayerAccentMode
import com.example.model.LayerEffectStyle
import com.example.model.LayerFillStyle
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

data class EffectPipelineResult(
    val bitmap: Bitmap,
    val padPx: Float,
    val recycledSource: Boolean
)

/**
 * Deterministic multi-pass Outline & Layer Effect pipeline orchestrating
 * Fill -> Glow -> Background/Reverse Background -> Soft Shadow -> 3D/Rim -> Outline/Reverse Outline -> Stroke -> Foreground.
 */
object EffectPipeline {

    fun execute(
        sourceBmp: Bitmap,
        fillStyle: LayerFillStyle,
        fillMediaBmp: Bitmap?,
        effectStyle: LayerEffectStyle,
        applyOuterStrokeAndShadow: Boolean,
        effectScale: Float = 1f,
        maxOutputDim: Int = 2400,
        applyFill: Boolean = true,
        computeTightOpaqueBounds: ((Bitmap) -> RectF)? = null
    ): EffectPipelineResult {
        val hasFill = applyFill && fillStyle.hasFill()
        val hasStroke = applyOuterStrokeAndShadow && effectStyle.strokeWidth > 0.05f
        val hasGlow = applyOuterStrokeAndShadow &&
            effectStyle.glowEnabled &&
            Color.alpha(effectStyle.glowColorArgb.toInt()) > 0
        val accent = effectStyle.accent
        val activeEffects = accent.effectiveEnabledEffects()
        val hasAccent = applyOuterStrokeAndShadow && activeEffects.isNotEmpty()

        if (!hasFill && !hasStroke && !hasGlow && !hasAccent) {
            return EffectPipelineResult(sourceBmp, padPx = 0f, recycledSource = false)
        }

        val w = sourceBmp.width.coerceAtLeast(1)
        val h = sourceBmp.height.coerceAtLeast(1)
        val safeMaxDim = maxOutputDim.coerceIn(maxOf(w, h).coerceAtLeast(1), 4096)
        val useTightBg = computeTightOpaqueBounds != null
        val pad = EffectProcessor.computeRequiredBitmapPadPx(
            effectStyle = effectStyle,
            applyOuterStrokeAndShadow = applyOuterStrokeAndShadow,
            effectScale = effectScale,
            useTightOpaqueBoundsForBg = useTightBg
        )
        val maxAllowedPad = ((safeMaxDim - maxOf(w, h)) / 2).coerceAtLeast(0)
        val padInt = pad.roundToInt().coerceAtMost(maxAllowedPad)

        val outW = (w + padInt * 2).coerceIn(1, safeMaxDim)
        val outH = (h + padInt * 2).coerceIn(1, safeMaxDim)
        val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val nomLeft = padInt.toFloat()
        val nomTop = padInt.toFloat()

        // 1. Optional Filled Interior Bitmap (preserving source alpha)
        val filledSrc: Bitmap = if (hasFill) {
            val tmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val fc = Canvas(tmp)
            val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
            val sc = fc.saveLayer(rect, null)
            fc.drawBitmap(sourceBmp, 0f, 0f, null)

            fillStyle.fillColorArgb?.let { colArgb ->
                val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colArgb.toInt()
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                }
                fc.drawRect(rect, cp)
            }

            if (fillStyle.hasActiveTexture() && fillMediaBmp != null && !fillMediaBmp.isRecycled) {
                val texAlpha = (fillStyle.fillMediaOpacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                if (texAlpha > 0) {
                    val mediaPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = texAlpha
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                    }
                    val mw = fillMediaBmp.width.coerceAtLeast(1).toFloat()
                    val mh = fillMediaBmp.height.coerceAtLeast(1).toFloat()
                    val coverScale = max(w / mw, h / mh)
                    val m = Matrix().apply {
                        postTranslate(-mw * 0.5f, -mh * 0.5f)
                        postScale(coverScale * fillStyle.fillMediaScale, coverScale * fillStyle.fillMediaScale)
                        postRotate(fillStyle.fillMediaRotationDeg)
                        postTranslate(
                            w * (0.5f + fillStyle.fillMediaOffsetX),
                            h * (0.5f + fillStyle.fillMediaOffsetY)
                        )
                    }
                    fc.drawBitmap(fillMediaBmp, m, mediaPaint)
                }
            }
            fc.restoreToCount(sc)
            tmp
        } else {
            sourceBmp
        }

        val alphaMask = if (hasStroke || hasGlow || hasAccent) filledSrc.extractAlpha() else null
        try {
            // 2. 360-degree Outer Glow
            if (hasGlow && alphaMask != null) {
                val blurCfg = EffectRegistry.blur
                val spreadRatio = effectStyle.glowSpread.coerceIn(0f, blurCfg.glow.spreadMax) / blurCfg.glow.spreadMax
                val sizeBasePx = effectStyle.glowSize.coerceIn(0f, blurCfg.glow.sizeMax) * 0.72f * effectScale
                val spreadPx = spreadRatio * (max(sizeBasePx, 12f * effectScale) * 0.65f + 10f * effectScale)
                val glowBlurPx = (sizeBasePx * (1f - spreadRatio * 0.25f) + 4f * effectScale).coerceIn(1.5f, 110f)
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    color = effectStyle.glowColorArgb.toInt()
                    maskFilter = BlurMaskFilter(glowBlurPx, BlurMaskFilter.Blur.NORMAL)
                }
                EffectRenderer.drawDilatedMask(
                    alphaMask = alphaMask,
                    targetCanvas = canvas,
                    nomLeft = nomLeft,
                    nomTop = nomTop,
                    spreadPx = spreadPx,
                    paint = glowPaint,
                    maxAllowedPad = maxAllowedPad,
                    safeMaxDim = safeMaxDim
                )
            }

            // 3. Z-Ordered Accent Pipeline (Background/ReverseBG -> Soft Shadow -> 3D/Rim -> Outline/ReverseOutline)
            var hideForegroundForReverseAccent = false
            if (hasAccent && alphaMask != null && applyOuterStrokeAndShadow) {
                val accentColorInt = accent.accentColorArgb.toInt()
                val accentOpacity = accent.accentOpacity.coerceIn(0f, 1f)
                val effectiveAccentAlpha = (Color.alpha(accentColorInt) * accentOpacity).roundToInt().coerceIn(0, 255)
                val accentColorWithOpacity = (accentColorInt and 0x00FFFFFF) or (effectiveAccentAlpha shl 24)
                val bgCfg = EffectRegistry.color.background

                // 3a) Background / Reverse Background
                if (LayerAccentMode.REVERSE_BACKGROUND in activeEffects) {
                    hideForegroundForReverseAccent = true
                    val revPadPx = (accent.bgPadding * effectScale).coerceIn(bgCfg.reverseMinPadding, bgCfg.reverseMaxPadding)
                    EffectRenderer.renderReverseBackground(
                        canvas = canvas,
                        alphaMask = alphaMask,
                        outW = outW,
                        outH = outH,
                        nomLeft = nomLeft,
                        nomTop = nomTop,
                        accentBgPadPx = revPadPx,
                        cornerRadius = accent.bgCornerRadius,
                        effectScale = effectScale,
                        accentColorInt = accentColorInt,
                        effectiveAccentAlpha = effectiveAccentAlpha,
                        accentColorWithOpacity = accentColorWithOpacity
                    )
                } else if (LayerAccentMode.BACKGROUND in activeEffects && effectiveAccentAlpha > 0) {
                    val bgRect = if (computeTightOpaqueBounds != null) {
                        val tight = computeTightOpaqueBounds(filledSrc)
                        val bgPadL = (accent.effectiveBgPaddingLeft * effectScale).coerceIn(0f, 280f)
                        val bgPadR = (accent.effectiveBgPaddingRight * effectScale).coerceIn(0f, 280f)
                        val bgPadT = (accent.effectiveBgPaddingTop * 0.62f * effectScale).coerceIn(0f, 280f)
                        val bgPadB = (accent.effectiveBgPaddingBottom * 0.62f * effectScale).coerceIn(0f, 280f)
                        RectF(
                            nomLeft + tight.left * w - bgPadL,
                            nomTop + tight.top * h - bgPadT,
                            nomLeft + tight.right * w + bgPadR,
                            nomTop + tight.bottom * h + bgPadB
                        )
                    } else {
                        val bgPadPx = (accent.bgPadding * effectScale).coerceIn(0f, 280f)
                        RectF(
                            nomLeft - bgPadPx,
                            nomTop - bgPadPx,
                            nomLeft + w + bgPadPx,
                            nomTop + h + bgPadPx
                        )
                    }
                    EffectRenderer.renderBackgroundBox(
                        canvas = canvas,
                        bgBounds = bgRect,
                        cornerRadius = accent.bgCornerRadius,
                        effectScale = effectScale,
                        accentColorWithOpacity = accentColorWithOpacity
                    )
                }

                // 3b) Omnidirectional Soft Flat Shadow
                if (LayerAccentMode.SHADOW in activeEffects) {
                    EffectRenderer.renderSoftShadow(
                        canvas = canvas,
                        alphaMask = alphaMask,
                        nomLeft = nomLeft,
                        nomTop = nomTop,
                        accent = accent,
                        effectScale = effectScale,
                        maxAllowedPad = maxAllowedPad,
                        safeMaxDim = safeMaxDim
                    )
                }

                // 3c) 3D Extrusion + Rim
                if (LayerAccentMode.THREE_D in activeEffects) {
                    EffectRenderer.renderThreeDExtrusionAndRim(
                        canvas = canvas,
                        filledSrc = filledSrc,
                        alphaMask = alphaMask,
                        nomLeft = nomLeft,
                        nomTop = nomTop,
                        accent = accent,
                        effectScale = effectScale
                    )
                }

                // 3d) Outline / Reverse Outline
                val accentOutlinePx = if (LayerAccentMode.REVERSE_OUTLINE in activeEffects || accent.outlineWidth > 0.05f) {
                    (accent.outlineWidth * effectScale).coerceIn(0.5f, 120f)
                } else 0f

                if (LayerAccentMode.REVERSE_OUTLINE in activeEffects) {
                    hideForegroundForReverseAccent = true
                    if (effectiveAccentAlpha > 0) {
                        EffectRenderer.renderRadialContourStroke(
                            canvas = canvas,
                            alphaMask = alphaMask,
                            nomLeft = nomLeft,
                            nomTop = nomTop,
                            radiusPx = accentOutlinePx,
                            colorWithOpacityInt = accentColorWithOpacity
                        )
                    }
                } else if (LayerAccentMode.OUTLINE in activeEffects && accentOutlinePx > 0.05f && effectiveAccentAlpha > 0) {
                    EffectRenderer.renderRadialContourStroke(
                        canvas = canvas,
                        alphaMask = alphaMask,
                        nomLeft = nomLeft,
                        nomTop = nomTop,
                        radiusPx = accentOutlinePx,
                        colorWithOpacityInt = accentColorWithOpacity
                    )
                }
            }

            // 4. Filter-Panel Outer Stroke
            if (hasStroke && !hideForegroundForReverseAccent && alphaMask != null) {
                val strokePx = (effectStyle.strokeWidth * effectScale).coerceIn(1f, 120f)
                EffectRenderer.renderRadialContourStroke(
                    canvas = canvas,
                    alphaMask = alphaMask,
                    nomLeft = nomLeft,
                    nomTop = nomTop,
                    radiusPx = strokePx,
                    colorWithOpacityInt = effectStyle.strokeColorArgb.toInt(),
                    outerSteps = 12
                )
            }

            // 5. Foreground Filled Content (contrast-inverted for Reverse Outline / Reverse Background)
            if (hideForegroundForReverseAccent && hasAccent) {
                val revFillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = PorterDuffColorFilter(
                        EffectProcessor.resolveContrastForeground(accent.accentColorArgb.toInt()),
                        PorterDuff.Mode.SRC_IN
                    )
                }
                canvas.drawBitmap(filledSrc, nomLeft, nomTop, revFillPaint)
            } else {
                canvas.drawBitmap(
                    filledSrc,
                    nomLeft,
                    nomTop,
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                )
            }
        } finally {
            alphaMask?.recycle()
            if (filledSrc !== sourceBmp) {
                filledSrc.recycle()
            }
        }

        return EffectPipelineResult(result, padPx = padInt.toFloat(), recycledSource = false)
    }
}
