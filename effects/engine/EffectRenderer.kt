package com.example.effects.engine

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import com.example.model.LayerAccentStyle
import com.example.model.ThreeDColorMode
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure Kotlin + native Android Canvas rendering primitives for Outline Tab effects
 * (Outline / Reverse Outline, Background / Reverse Background, 3D Extrusion + Rim, Soft Shadow, Glow).
 * Allocates minimal objects and recycles all intermediate bitmaps deterministically.
 */
object EffectRenderer {

    fun drawDilatedMask(
        alphaMask: Bitmap,
        targetCanvas: Canvas,
        nomLeft: Float,
        nomTop: Float,
        spreadPx: Float,
        paint: Paint,
        maxAllowedPad: Int,
        safeMaxDim: Int,
        outerSteps: Int = EffectRegistry.emboss.outline.outerRingSteps,
        innerSteps: Int = EffectRegistry.emboss.outline.innerRingSteps,
        innerRatio: Float = EffectRegistry.emboss.outline.innerRingRatio
    ) {
        val w = alphaMask.width.coerceAtLeast(1)
        val h = alphaMask.height.coerceAtLeast(1)
        if (spreadPx > 0.75f) {
            val expandInt = ceil(spreadPx).roundToInt().coerceIn(1, maxAllowedPad.coerceAtLeast(1).coerceAtMost(240))
            val dilatedW = (w + expandInt * 2).coerceIn(1, safeMaxDim)
            val dilatedH = (h + expandInt * 2).coerceIn(1, safeMaxDim)
            val dilatedMask = Bitmap.createBitmap(dilatedW, dilatedH, Bitmap.Config.ALPHA_8)
            try {
                val dc = Canvas(dilatedMask)
                val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                for (i in 0 until outerSteps) {
                    val angle = (2.0 * Math.PI * i) / outerSteps
                    val ox = (cos(angle) * spreadPx).toFloat()
                    val oy = (sin(angle) * spreadPx).toFloat()
                    dc.drawBitmap(alphaMask, expandInt + ox, expandInt + oy, stampPaint)
                }
                if (spreadPx > 5f) {
                    val midR = spreadPx * innerRatio
                    for (i in 0 until innerSteps) {
                        val angle = (2.0 * Math.PI * i) / innerSteps
                        val ox = (cos(angle) * midR).toFloat()
                        val oy = (sin(angle) * midR).toFloat()
                        dc.drawBitmap(alphaMask, expandInt + ox, expandInt + oy, stampPaint)
                    }
                }
                dc.drawBitmap(alphaMask, expandInt.toFloat(), expandInt.toFloat(), stampPaint)
                targetCanvas.drawBitmap(dilatedMask, nomLeft - expandInt, nomTop - expandInt, paint)
            } finally {
                dilatedMask.recycle()
            }
        } else {
            targetCanvas.drawBitmap(alphaMask, nomLeft, nomTop, paint)
        }
    }

    fun renderReverseBackground(
        canvas: Canvas,
        alphaMask: Bitmap,
        outW: Int,
        outH: Int,
        nomLeft: Float,
        nomTop: Float,
        accentBgPadPx: Float,
        cornerRadius: Float,
        effectScale: Float,
        accentColorInt: Int,
        effectiveAccentAlpha: Int,
        accentColorWithOpacity: Int
    ) {
        if (effectiveAccentAlpha <= 0) return
        val outCfg = EffectRegistry.emboss.outline
        val rbBlurCfg = EffectRegistry.blur.reverseBackground
        val dilatedMask = Bitmap.createBitmap(outW, outH, Bitmap.Config.ALPHA_8)
        try {
            val dc = Canvas(dilatedMask)
            val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for (i in 0 until outCfg.outerRingSteps) {
                val angle = (2.0 * Math.PI * i) / outCfg.outerRingSteps
                val ox = (cos(angle) * accentBgPadPx).toFloat()
                val oy = (sin(angle) * accentBgPadPx).toFloat()
                dc.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, stampPaint)
            }
            if (accentBgPadPx > 5f) {
                val midR = accentBgPadPx * outCfg.innerRingRatio
                for (i in 0 until outCfg.innerRingSteps) {
                    val angle = (2.0 * Math.PI * i) / outCfg.innerRingSteps
                    val ox = (cos(angle) * midR).toFloat()
                    val oy = (sin(angle) * midR).toFloat()
                    dc.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, stampPaint)
                }
            }
            dc.drawBitmap(alphaMask, nomLeft, nomTop, stampPaint)

            val smoothRad = (cornerRadius * effectScale * rbBlurCfg.cornerSmoothFactor)
                .coerceIn(0f, rbBlurCfg.maxCornerSmoothPx)
            if (smoothRad > rbBlurCfg.smoothActiveThresholdPx) {
                val blurredTmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                try {
                    val bc = Canvas(blurredTmp)
                    val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        color = Color.BLACK
                        maskFilter = BlurMaskFilter(smoothRad, BlurMaskFilter.Blur.NORMAL)
                    }
                    bc.drawBitmap(dilatedMask, 0f, 0f, blurPaint)

                    val alphaFrac = effectiveAccentAlpha.toFloat() / 255f
                    val alphaSlope = rbBlurCfg.alphaThresholdSlope * alphaFrac
                    val alphaBias = rbBlurCfg.alphaThresholdBias * alphaFrac
                    val thresholdPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        colorFilter = ColorMatrixColorFilter(
                            ColorMatrix(
                                floatArrayOf(
                                    0f, 0f, 0f, 0f, Color.red(accentColorInt).toFloat(),
                                    0f, 0f, 0f, 0f, Color.green(accentColorInt).toFloat(),
                                    0f, 0f, 0f, 0f, Color.blue(accentColorInt).toFloat(),
                                    0f, 0f, 0f, alphaSlope, alphaBias
                                )
                            )
                        )
                    }
                    canvas.drawBitmap(blurredTmp, 0f, 0f, thresholdPaint)
                } finally {
                    blurredTmp.recycle()
                }
            } else {
                val contourPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = PorterDuffColorFilter(accentColorWithOpacity, PorterDuff.Mode.SRC_IN)
                }
                canvas.drawBitmap(dilatedMask, 0f, 0f, contourPaint)
            }
        } finally {
            dilatedMask.recycle()
        }
    }

    fun renderBackgroundBox(
        canvas: Canvas,
        bgBounds: RectF,
        cornerRadius: Float,
        effectScale: Float,
        accentColorWithOpacity: Int
    ) {
        var left = bgBounds.left
        var top = bgBounds.top
        var right = bgBounds.right
        var bottom = bgBounds.bottom
        if (right - left < 4f) {
            val mid = (left + right) * 0.5f
            left = mid - 2f
            right = mid + 2f
        }
        if (bottom - top < 4f) {
            val mid = (top + bottom) * 0.5f
            top = mid - 2f
            bottom = mid + 2f
        }
        val rect = RectF(left, top, right, bottom)
        val corner = (cornerRadius * effectScale).coerceIn(0f, min(rect.width(), rect.height()) * 0.5f)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorWithOpacity }
        canvas.drawRoundRect(rect, corner, corner, bgPaint)
    }

    fun renderSoftShadow(
        canvas: Canvas,
        alphaMask: Bitmap,
        nomLeft: Float,
        nomTop: Float,
        accent: LayerAccentStyle,
        effectScale: Float,
        maxAllowedPad: Int,
        safeMaxDim: Int
    ) {
        val shCfg = EffectRegistry.shadow.shadow
        val shColorInt = accent.shadowColorArgb.toInt()
        val shAlpha = Color.alpha(shColorInt)
        if (shAlpha <= 0) return

        val thicknessPx = (accent.shadowThickness.coerceIn(shCfg.minThickness, shCfg.maxThickness) * effectScale).coerceIn(0f, 200f)
        val distancePx = (accent.shadowDistance.coerceIn(shCfg.minDistance, shCfg.maxDistance) * effectScale).coerceIn(0f, 240f)
        val outerBlurPx = (distancePx * shCfg.outerBlurDistanceMultiplier + shCfg.outerBlurBasePx * effectScale)
            .coerceIn(shCfg.minBlurPx, shCfg.maxOuterBlurPx)
        val outerSpreadPx = (thicknessPx + distancePx * shCfg.outerSpreadDistanceMultiplier).coerceIn(0f, 220f)

        val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = shColorInt
            alpha = shAlpha
            colorFilter = PorterDuffColorFilter(shColorInt, PorterDuff.Mode.SRC_IN)
            maskFilter = BlurMaskFilter(outerBlurPx, BlurMaskFilter.Blur.NORMAL)
        }
        drawDilatedMask(
            alphaMask = alphaMask,
            targetCanvas = canvas,
            nomLeft = nomLeft,
            nomTop = nomTop,
            spreadPx = outerSpreadPx,
            paint = outerPaint,
            maxAllowedPad = maxAllowedPad,
            safeMaxDim = safeMaxDim
        )

        if (distancePx > shCfg.innerShadowDistanceThreshold * effectScale) {
            val innerBlurPx = (distancePx * shCfg.innerBlurDistanceMultiplier + shCfg.innerBlurBasePx * effectScale)
                .coerceIn(shCfg.minBlurPx, shCfg.maxInnerBlurPx)
            val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                color = shColorInt
                alpha = (shAlpha * shCfg.innerAlphaRatio).roundToInt().coerceIn(0, 255)
                colorFilter = PorterDuffColorFilter(shColorInt, PorterDuff.Mode.SRC_IN)
                maskFilter = BlurMaskFilter(innerBlurPx, BlurMaskFilter.Blur.NORMAL)
            }
            drawDilatedMask(
                alphaMask = alphaMask,
                targetCanvas = canvas,
                nomLeft = nomLeft,
                nomTop = nomTop,
                spreadPx = thicknessPx,
                paint = innerPaint,
                maxAllowedPad = maxAllowedPad,
                safeMaxDim = safeMaxDim
            )
        }
    }

    fun renderThreeDExtrusionAndRim(
        canvas: Canvas,
        filledSrc: Bitmap,
        alphaMask: Bitmap,
        nomLeft: Float,
        nomTop: Float,
        accent: LayerAccentStyle,
        effectScale: Float
    ) {
        val w = filledSrc.width.coerceAtLeast(1)
        val h = filledSrc.height.coerceAtLeast(1)
        val plan = EffectProcessor.computeThreeDStepPlan(accent, effectScale)
        if (plan != null) {
            val p3d = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                if (plan.useBlur) {
                    maskFilter = BlurMaskFilter(plan.blurPx, BlurMaskFilter.Blur.NORMAL)
                }
            }
            val shadeMatrix = if (plan.autoMode) ColorMatrix() else null
            for (sample in plan.samples) {
                p3d.alpha = sample.stepAlpha
                canvas.save()
                canvas.translate(nomLeft + sample.offsetX, nomTop + sample.offsetY)
                if (sample.perspectiveScale < 0.9999f) {
                    canvas.scale(sample.perspectiveScale, sample.perspectiveScale, w * 0.5f, h * 0.5f)
                }
                if (plan.autoMode && shadeMatrix != null) {
                    val gain = (1f - sample.shade).coerceIn(0.04f, 1f)
                    shadeMatrix.setScale(gain, gain, gain, 1f)
                    p3d.colorFilter = ColorMatrixColorFilter(shadeMatrix)
                    canvas.drawBitmap(filledSrc, 0f, 0f, p3d)
                } else {
                    val baseRgb = if (plan.colorMode == ThreeDColorMode.GRADIENT) {
                        ColorUtils.blendARGB(plan.primaryColorInt, plan.gradientEndColorInt, sample.t)
                    } else {
                        plan.primaryColorInt
                    }
                    val finalRgb = ColorUtils.blendARGB(baseRgb, Color.BLACK, sample.shade)
                    p3d.colorFilter = PorterDuffColorFilter(finalRgb, PorterDuff.Mode.SRC_IN)
                    canvas.drawBitmap(alphaMask, 0f, 0f, p3d)
                }
                canvas.restore()
            }
        }

        if (accent.threeDRimWidth > 0.1f) {
            val tdCfg = EffectRegistry.emboss.threeD
            val rimPx = (accent.threeDRimWidth.coerceIn(0f, tdCfg.maxRimWidth) * effectScale).coerceIn(0.5f, 40f)
            val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(accent.threeDRimColorArgb.toInt(), PorterDuff.Mode.SRC_IN)
            }
            for (i in 0 until tdCfg.rimSteps) {
                val angle = (2.0 * Math.PI * i) / tdCfg.rimSteps
                val ox = (cos(angle) * rimPx).toFloat()
                val oy = (sin(angle) * rimPx).toFloat()
                canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, rimPaint)
            }
        }
    }

    fun renderRadialContourStroke(
        canvas: Canvas,
        alphaMask: Bitmap,
        nomLeft: Float,
        nomTop: Float,
        radiusPx: Float,
        colorWithOpacityInt: Int,
        outerSteps: Int = EffectRegistry.emboss.outline.outerRingSteps
    ) {
        if (radiusPx <= 0.05f) return
        val outCfg = EffectRegistry.emboss.outline
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(colorWithOpacityInt, PorterDuff.Mode.SRC_IN)
        }
        for (i in 0 until outerSteps) {
            val angle = (2.0 * Math.PI * i) / outerSteps
            val ox = (cos(angle) * radiusPx).toFloat()
            val oy = (sin(angle) * radiusPx).toFloat()
            canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, strokePaint)
        }
        if (radiusPx > 4f) {
            val innerR = radiusPx * outCfg.innerRingRatio
            for (i in 0 until outCfg.innerRingSteps) {
                val angle = (2.0 * Math.PI * i) / outCfg.innerRingSteps
                val ox = (cos(angle) * innerR).toFloat()
                val oy = (sin(angle) * innerR).toFloat()
                canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, strokePaint)
            }
        }
    }
}
