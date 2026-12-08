package com.example.data

import android.graphics.Bitmap
import android.graphics.BlendMode as AndroidBlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import com.example.effects.XmlEffectRuntimeEngine
import com.example.fonts.FontRenderEngine
import com.example.model.EditorLayer
import com.example.model.EmojiSourceMode
import com.example.model.GroupLayer
import com.example.model.ImageCropRect
import com.example.model.ImageCropShape
import com.example.model.ImageLayer
import com.example.model.Layer3DTransform
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.LayerBlendMode
import com.example.model.LayerEffectStyle
import com.example.model.LayerFillStyle
import com.example.model.TextLayer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared rendering helpers for Layer Blend Modes, Fill Color/Media (SRC_ATOP),
 * outer Stroke & Drop Shadow, Puppet Mesh deformation (drawBitmapMesh),
 * and Universal Live-State Crop clipping.
 * Ensures live preview canvas and exported PNG/JPG output match identically.
 */
object LayerEffectsHelper {

    const val ERASE_MASK_PAD_RATIO = 2.4f

    data class EffectBitmapResult(
        val bitmap: Bitmap,
        val padPx: Float,
        val recycledSource: Boolean
    )

    fun applyEraseMaskToPaddedBitmap(
        sourceBmp: Bitmap,
        eraseMaskBmp: Bitmap?,
        padRatioX: Float = 1f,
        padRatioY: Float = 1f,
        recycleSourceOnReplace: Boolean = true
    ): Bitmap {
        if (eraseMaskBmp == null || eraseMaskBmp.isRecycled || sourceBmp.isRecycled) return sourceBmp
        val w = sourceBmp.width.coerceAtLeast(1)
        val h = sourceBmp.height.coerceAtLeast(1)
        val nomW = w.toFloat() / padRatioX.coerceAtLeast(1f)
        val nomH = h.toFloat() / padRatioY.coerceAtLeast(1f)
        val maskDstW = nomW * ERASE_MASK_PAD_RATIO
        val maskDstH = nomH * ERASE_MASK_PAD_RATIO
        val cx = w * 0.5f
        val cy = h * 0.5f
        val dstRect = RectF(
            cx - maskDstW * 0.5f,
            cy - maskDstH * 0.5f,
            cx + maskDstW * 0.5f,
            cy + maskDstH * 0.5f
        )
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(sourceBmp, 0f, 0f, null)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        c.drawBitmap(eraseMaskBmp, null, dstRect, maskPaint)
        if (recycleSourceOnReplace) {
            sourceBmp.recycle()
        }
        return out
    }

    /**
     * Scans opaque pixels (alpha > 8) inside [cropNorm] + [cropShape] of [bmp] on a bounded sample grid
     * and returns the tight normalized bounding rect inside [0f..1f]. Falls back cleanly to full 0..1
     * when the bitmap is uniform/fully transparent.
     */
    fun computeTightOpaqueBoundsNorm(
        bmp: Bitmap,
        cropNorm: ImageCropRect = ImageCropRect(),
        cropShape: ImageCropShape = ImageCropShape.RECTANGLE
    ): RectF {
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return RectF(0f, 0f, 1f, 1f)
        val norm = cropNorm.normalized()
        val srcL = (norm.left * bmp.width).roundToInt().coerceIn(0, bmp.width - 1)
        val srcT = (norm.top * bmp.height).roundToInt().coerceIn(0, bmp.height - 1)
        val srcR = (norm.right * bmp.width).roundToInt().coerceIn(srcL + 1, bmp.width)
        val srcB = (norm.bottom * bmp.height).roundToInt().coerceIn(srcT + 1, bmp.height)
        val cw = (srcR - srcL).coerceAtLeast(1)
        val ch = (srcB - srcT).coerceAtLeast(1)

        val grid = 96
        val stepX = max(1, cw / grid)
        val stepY = max(1, ch / grid)
        var minNx = 1f
        var minNy = 1f
        var maxNx = 0f
        var maxNy = 0f
        var found = false

        var y = srcT
        while (y < srcB) {
            val ny = (y - srcT).toFloat() / ch.toFloat()
            var x = srcL
            while (x < srcR) {
                val nx = (x - srcL).toFloat() / cw.toFloat()
                val insideShape = if (cropShape == ImageCropShape.CIRCLE) {
                    val dx = nx - 0.5f
                    val dy = ny - 0.5f
                    (dx * dx + dy * dy) <= 0.255f
                } else true
                if (insideShape && android.graphics.Color.alpha(bmp.getPixel(x, y)) > 8) {
                    found = true
                    if (nx < minNx) minNx = nx
                    if (nx > maxNx) maxNx = nx
                    if (ny < minNy) minNy = ny
                    if (ny > maxNy) maxNy = ny
                }
                x += stepX
            }
            y += stepY
        }
        if (!found) return RectF(0f, 0f, 1f, 1f)
        val padX = (stepX.toFloat() / cw.toFloat()).coerceAtLeast(1f / grid.toFloat())
        val padY = (stepY.toFloat() / ch.toFloat()).coerceAtLeast(1f / grid.toFloat())
        val l = (minNx - padX).coerceIn(0f, 0.96f)
        val t = (minNy - padY).coerceIn(0f, 0.96f)
        val r = (maxNx + padX).coerceIn(l + 0.04f, 1f)
        val b = (maxNy + padY).coerceIn(t + 0.04f, 1f)
        return RectF(l, t, r, b)
    }

    fun toPorterDuffMode(blend: LayerBlendMode): PorterDuff.Mode {
        return when (blend) {
            LayerBlendMode.NORMAL -> PorterDuff.Mode.SRC_OVER
            LayerBlendMode.MULTIPLY -> PorterDuff.Mode.MULTIPLY
            LayerBlendMode.SCREEN -> PorterDuff.Mode.SCREEN
            LayerBlendMode.OVERLAY -> PorterDuff.Mode.OVERLAY
            LayerBlendMode.DARKEN -> PorterDuff.Mode.DARKEN
            LayerBlendMode.LIGHTEN -> PorterDuff.Mode.LIGHTEN
            LayerBlendMode.ADD -> PorterDuff.Mode.ADD
            LayerBlendMode.DIFFERENCE -> PorterDuff.Mode.XOR
        }
    }

    fun applyBlendModeToPaint(paint: Paint, blend: LayerBlendMode, alphaInt: Int = 255): Paint {
        paint.alpha = alphaInt.coerceIn(0, 255)
        if (blend == LayerBlendMode.NORMAL) {
            paint.xfermode = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                paint.blendMode = AndroidBlendMode.SRC_OVER
            }
            return paint
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            paint.blendMode = when (blend) {
                LayerBlendMode.NORMAL -> AndroidBlendMode.SRC_OVER
                LayerBlendMode.MULTIPLY -> AndroidBlendMode.MULTIPLY
                LayerBlendMode.SCREEN -> AndroidBlendMode.SCREEN
                LayerBlendMode.OVERLAY -> AndroidBlendMode.OVERLAY
                LayerBlendMode.DARKEN -> AndroidBlendMode.DARKEN
                LayerBlendMode.LIGHTEN -> AndroidBlendMode.LIGHTEN
                LayerBlendMode.ADD -> AndroidBlendMode.PLUS
                LayerBlendMode.DIFFERENCE -> AndroidBlendMode.DIFFERENCE
            }
        } else {
            paint.xfermode = PorterDuffXfermode(toPorterDuffMode(blend))
        }
        return paint
    }

    /**
     * Composites [sourceBmp] with [fillStyle], optional [fillMediaBmp], and outer [effectStyle]
     * (when [applyOuterStrokeAndShadow] is true — set to false for TextLayer when crisp vector stroke/shadow
     * was already drawn by FontRenderEngine).
     * Returns an ARGB_8888 bitmap plus uniform pixel padding around its nominal rect.
     */
    fun applyFillAndOuterEffects(
        sourceBmp: Bitmap,
        fillStyle: LayerFillStyle,
        fillMediaBmp: Bitmap?,
        effectStyle: LayerEffectStyle,
        applyOuterStrokeAndShadow: Boolean,
        effectScale: Float = 1f,
        maxOutputDim: Int = 2400,
        applyFill: Boolean = true,
        useTightOpaqueBoundsForBg: Boolean = false
    ): EffectBitmapResult {
        val hasFill = applyFill && fillStyle.hasFill()
        val hasStroke = applyOuterStrokeAndShadow && effectStyle.strokeWidth > 0.05f
        val hasGlow = applyOuterStrokeAndShadow &&
            effectStyle.glowEnabled &&
            android.graphics.Color.alpha(effectStyle.glowColorArgb.toInt()) > 0
        val accent = effectStyle.accent
        val activeEffects = accent.effectiveEnabledEffects()
        val hasAccent = applyOuterStrokeAndShadow && activeEffects.isNotEmpty()
        val activeXmlEffects = effectStyle.xmlEffects.filter { it.enabled }
        val hasXmlEffects = activeXmlEffects.isNotEmpty()

        if (!hasFill && !hasStroke && !hasGlow && !hasAccent && !hasXmlEffects) {
            return EffectBitmapResult(sourceBmp, padPx = 0f, recycledSource = false)
        }

        val w = sourceBmp.width.coerceAtLeast(1)
        val h = sourceBmp.height.coerceAtLeast(1)
        val safeMaxDim = maxOutputDim.coerceIn(maxOf(w, h).coerceAtLeast(1), 4096)
        val strokePx = if (hasStroke) (effectStyle.strokeWidth * effectScale).coerceIn(1f, 120f) else 0f
        val spreadRatio = effectStyle.glowSpread.coerceIn(0f, 100f) / 100f
        val sizeBasePx = effectStyle.glowSize.coerceIn(0f, 100f) * 0.72f * effectScale
        val spreadPx = if (hasGlow) {
            spreadRatio * (max(sizeBasePx, 12f * effectScale) * 0.65f + 10f * effectScale)
        } else 0f
        val glowBlurPx = if (hasGlow) {
            (sizeBasePx * (1f - spreadRatio * 0.25f) + 4f * effectScale).coerceIn(1.5f, 110f)
        } else 0f
        val glowPad = if (hasGlow) spreadPx + glowBlurPx * 1.45f + 8f else 0f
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
                (accent.bgPadding * effectScale).coerceIn(2f, 240f)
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
                        (accent.threeDDepth.coerceAtLeast(0f) + accent.threeDBlur.coerceAtLeast(0f) * 1.45f + 8f) * effectScale
                    LayerAccentMode.SHADOW ->
                        (accent.shadowThickness.coerceIn(0f, 40f) + accent.shadowDistance.coerceIn(0f, 60f) * 1.15f + 8f) * effectScale
                    LayerAccentMode.NONE -> 0f
                }
                accentPad = maxOf(accentPad, p)
            }
        }
        val xmlBleed = if (hasXmlEffects) {
            XmlEffectRuntimeEngine.computeRequiredBleedPx(activeXmlEffects, effectScale).toFloat()
        } else 0f
        val maxAllowedPad = ((safeMaxDim - maxOf(w, h)) / 2).coerceAtLeast(0)
        val pad = ceil(maxOf(strokePx * 1.35f, glowPad, accentPad, xmlBleed)).coerceIn(0f, 480f)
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

        // 2. KineMaster-style 360-degree Outer Glow (Spread dilation + Size blur) behind contour
        if (hasGlow && alphaMask != null) {
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                color = effectStyle.glowColorArgb.toInt()
                maskFilter = BlurMaskFilter(glowBlurPx, BlurMaskFilter.Blur.NORMAL)
            }
            if (spreadPx > 0.75f) {
                val expandInt = ceil(spreadPx).roundToInt().coerceIn(1, maxAllowedPad.coerceAtLeast(1).coerceAtMost(240))
                val dilatedW = (w + expandInt * 2).coerceIn(1, safeMaxDim)
                val dilatedH = (h + expandInt * 2).coerceIn(1, safeMaxDim)
                val dilatedMask = Bitmap.createBitmap(dilatedW, dilatedH, Bitmap.Config.ALPHA_8)
                val dc = Canvas(dilatedMask)
                val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val ringSteps = 16
                for (i in 0 until ringSteps) {
                    val angle = (2.0 * Math.PI * i) / ringSteps
                    val ox = (Math.cos(angle) * spreadPx).toFloat()
                    val oy = (Math.sin(angle) * spreadPx).toFloat()
                    dc.drawBitmap(alphaMask, expandInt + ox, expandInt + oy, stampPaint)
                }
                if (spreadPx > 5f) {
                    val midR = spreadPx * 0.55f
                    for (i in 0 until 8) {
                        val angle = (2.0 * Math.PI * i) / 8.0
                        val ox = (Math.cos(angle) * midR).toFloat()
                        val oy = (Math.sin(angle) * midR).toFloat()
                        dc.drawBitmap(alphaMask, expandInt + ox, expandInt + oy, stampPaint)
                    }
                }
                dc.drawBitmap(alphaMask, expandInt.toFloat(), expandInt.toFloat(), stampPaint)
                canvas.drawBitmap(dilatedMask, nomLeft - expandInt, nomTop - expandInt, glowPaint)
                dilatedMask.recycle()
            } else {
                canvas.drawBitmap(alphaMask, nomLeft, nomTop, glowPaint)
            }
        }

        // 2b. Accent Effects (simultaneous Z-ordered pass directly from foreground alpha)
        var hideForegroundForReverseAccent = false
        if (hasAccent && alphaMask != null) {
            val accentColorInt = accent.accentColorArgb.toInt()
            val accentOpacity = accent.accentOpacity.coerceIn(0f, 1f)
            val effectiveAccentAlpha = (Color.alpha(accentColorInt) * accentOpacity).roundToInt().coerceIn(0, 255)
            val accentColorWithOpacity = (accentColorInt and 0x00FFFFFF) or (effectiveAccentAlpha shl 24)
            if (applyOuterStrokeAndShadow) {
                // 1) Background / Reverse Background
                if (LayerAccentMode.REVERSE_BACKGROUND in activeEffects) {
                    hideForegroundForReverseAccent = true
                    if (effectiveAccentAlpha > 0) {
                        val dilatedMask = Bitmap.createBitmap(outW, outH, Bitmap.Config.ALPHA_8)
                        val dc = Canvas(dilatedMask)
                        val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        val ringSteps = 16
                        for (i in 0 until ringSteps) {
                            val angle = (2.0 * Math.PI * i) / ringSteps
                            val ox = (Math.cos(angle) * accentBgPadPx).toFloat()
                            val oy = (Math.sin(angle) * accentBgPadPx).toFloat()
                            dc.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, stampPaint)
                        }
                        if (accentBgPadPx > 5f) {
                            val midR = accentBgPadPx * 0.55f
                            for (i in 0 until 8) {
                                val angle = (2.0 * Math.PI * i) / 8.0
                                val ox = (Math.cos(angle) * midR).toFloat()
                                val oy = (Math.sin(angle) * midR).toFloat()
                                dc.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, stampPaint)
                            }
                        }
                        dc.drawBitmap(alphaMask, nomLeft, nomTop, stampPaint)

                        val smoothRad = (accent.bgCornerRadius * effectScale * 0.35f).coerceIn(0f, 24f)
                        if (smoothRad > 1.2f) {
                            val blurredTmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                            val bc = Canvas(blurredTmp)
                            val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                color = Color.BLACK
                                maskFilter = BlurMaskFilter(smoothRad, BlurMaskFilter.Blur.NORMAL)
                            }
                            bc.drawBitmap(dilatedMask, 0f, 0f, blurPaint)

                            val targetA = effectiveAccentAlpha.toFloat()
                            val alphaSlope = 14f * (targetA / 255f)
                            val alphaBias = -1540f * (targetA / 255f)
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
                            blurredTmp.recycle()
                        } else {
                            val contourPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                colorFilter = PorterDuffColorFilter(accentColorWithOpacity, PorterDuff.Mode.SRC_IN)
                            }
                            canvas.drawBitmap(dilatedMask, 0f, 0f, contourPaint)
                        }
                        dilatedMask.recycle()
                    }
                } else if (LayerAccentMode.BACKGROUND in activeEffects && effectiveAccentAlpha > 0) {
                    var left: Float
                    var top: Float
                    var right: Float
                    var bottom: Float
                    if (useTightOpaqueBoundsForBg) {
                        val tight = computeTightOpaqueBoundsNorm(filledSrc)
                        left = nomLeft + tight.left * w - bgPadL
                        top = nomTop + tight.top * h - bgPadT
                        right = nomLeft + tight.right * w + bgPadR
                        bottom = nomTop + tight.bottom * h + bgPadB
                    } else {
                        left = nomLeft - accentBgPadPx
                        top = nomTop - accentBgPadPx
                        right = nomLeft + w + accentBgPadPx
                        bottom = nomTop + h + accentBgPadPx
                    }
                    if (right - left < 4f) {
                        val mid = (left + right) * 0.5f
                        left = mid - 2f; right = mid + 2f
                    }
                    if (bottom - top < 4f) {
                        val mid = (top + bottom) * 0.5f
                        top = mid - 2f; bottom = mid + 2f
                    }
                    val bgRect = RectF(left, top, right, bottom)
                    val corner = (accent.bgCornerRadius * effectScale).coerceIn(0f, min(bgRect.width(), bgRect.height()) * 0.5f)
                    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorWithOpacity }
                    canvas.drawRoundRect(bgRect, corner, corner, bgPaint)
                }

                // 1b) Omnidirectional Soft Flat Shadow (centered behind 3D/Outline/Foreground)
                if (LayerAccentMode.SHADOW in activeEffects) {
                    val shColorInt = accent.shadowColorArgb.toInt()
                    val shAlpha = Color.alpha(shColorInt)
                    if (shAlpha > 0) {
                        val thicknessPx = (accent.shadowThickness.coerceIn(0f, 40f) * effectScale).coerceIn(0f, 200f)
                        val distancePx = (accent.shadowDistance.coerceIn(0f, 60f) * effectScale).coerceIn(0f, 240f)
                        val outerBlurPx = (distancePx * 0.85f + 1.2f * effectScale).coerceIn(0.8f, 120f)
                        val outerSpreadPx = (thicknessPx + distancePx * 0.22f).coerceIn(0f, 220f)

                        fun drawDilatedSoftShadow(spread: Float, blur: Float, alphaVal: Int) {
                            val shPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                color = shColorInt
                                alpha = alphaVal
                                colorFilter = PorterDuffColorFilter(shColorInt, PorterDuff.Mode.SRC_IN)
                                maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                            }
                            if (spread > 0.75f) {
                                val expandInt = ceil(spread).roundToInt().coerceIn(1, maxAllowedPad.coerceAtLeast(1).coerceAtMost(240))
                                val dilatedW = (w + expandInt * 2).coerceIn(1, safeMaxDim)
                                val dilatedH = (h + expandInt * 2).coerceIn(1, safeMaxDim)
                                val dilatedMask = Bitmap.createBitmap(dilatedW, dilatedH, Bitmap.Config.ALPHA_8)
                                val dc = Canvas(dilatedMask)
                                val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                                val ringSteps = 16
                                for (i in 0 until ringSteps) {
                                    val angle = (2.0 * Math.PI * i) / ringSteps
                                    val ox = (Math.cos(angle) * spread).toFloat()
                                    val oy = (Math.sin(angle) * spread).toFloat()
                                    dc.drawBitmap(alphaMask, expandInt + ox, expandInt + oy, stampPaint)
                                }
                                if (spread > 5f) {
                                    val midR = spread * 0.55f
                                    for (i in 0 until 8) {
                                        val angle = (2.0 * Math.PI * i) / 8.0
                                        val ox = (Math.cos(angle) * midR).toFloat()
                                        val oy = (Math.sin(angle) * midR).toFloat()
                                        dc.drawBitmap(alphaMask, expandInt + ox, expandInt + oy, stampPaint)
                                    }
                                }
                                dc.drawBitmap(alphaMask, expandInt.toFloat(), expandInt.toFloat(), stampPaint)
                                canvas.drawBitmap(dilatedMask, nomLeft - expandInt, nomTop - expandInt, shPaint)
                                dilatedMask.recycle()
                            } else {
                                canvas.drawBitmap(alphaMask, nomLeft, nomTop, shPaint)
                            }
                        }

                        drawDilatedSoftShadow(outerSpreadPx, outerBlurPx, shAlpha)
                        if (distancePx > 4f * effectScale) {
                            val innerBlurPx = (distancePx * 0.36f + 1.0f * effectScale).coerceIn(0.8f, 60f)
                            drawDilatedSoftShadow(thicknessPx, innerBlurPx, (shAlpha * 0.62f).roundToInt().coerceIn(0, 255))
                        }
                    }
                }

                // 2) 3D Extrusion
                if (LayerAccentMode.THREE_D in activeEffects) {
                    val depthPx = (accent.threeDDepth.coerceIn(0f, 140f) * effectScale)
                    val baseThreeDAlpha = (accent.threeDOpacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                    if (depthPx > 0.25f && baseThreeDAlpha > 0) {
                        val rad = Math.toRadians(accent.threeDAngleDeg.toDouble())
                        val dxUnit = Math.cos(rad).toFloat()
                        val dyUnit = Math.sin(rad).toFloat()
                        val blurPx = when {
                            accent.threeDType == com.example.model.ThreeDStyleType.SHADOW_3D ->
                                max(accent.threeDBlur.coerceIn(0f, 45f), 3.5f) * effectScale
                            accent.threeDBlur > 0.4f ->
                                accent.threeDBlur.coerceIn(0f, 45f) * effectScale
                            else -> 0f
                        }.coerceIn(0f, 60f)
                        val useBlur = blurPx > 0.5f
                        val steps = when {
                            accent.threeDType == com.example.model.ThreeDStyleType.STACKED ->
                                (depthPx / (3.8f * effectScale)).roundToInt().coerceIn(3, 14)
                            useBlur ->
                                ceil((depthPx / 4.5f).toDouble()).toInt().coerceIn(4, 10)
                            else ->
                                ceil((depthPx / 2.2f).toDouble()).toInt().coerceIn(4, 36)
                        }
                        val p3d = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            if (useBlur) {
                                maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
                            }
                        }
                        val c1 = accent.threeDColorArgb.toInt() or (0xFF shl 24)
                        val c2 = accent.threeDGradientEndArgb.toInt() or (0xFF shl 24)
                        val autoMode = (accent.threeDColorMode == com.example.model.ThreeDColorMode.AUTO)
                        val shadeMatrix = if (autoMode) ColorMatrix() else null

                        for (i in steps downTo 1) {
                            val t = i.toFloat() / steps.toFloat()
                            val shade = when {
                                autoMode -> (0.24f + accent.threeDDarken * 0.68f * (0.35f + 0.65f * t)).coerceIn(0f, 0.96f)
                                accent.threeDType == com.example.model.ThreeDStyleType.STACKED ->
                                    (accent.threeDDarken * (0.15f + 0.85f * t) + if (i % 2 == 0) 0.14f else 0f).coerceIn(0f, 0.96f)
                                else -> (accent.threeDDarken * (0.20f + 0.80f * t)).coerceIn(0f, 0.96f)
                            }
                            val stepAlpha = if (accent.threeDType == com.example.model.ThreeDStyleType.SHADOW_3D) {
                                (baseThreeDAlpha * (1f - 0.65f * t)).roundToInt().coerceIn(0, 255)
                            } else {
                                baseThreeDAlpha
                            }
                            p3d.alpha = stepAlpha

                            val ox = dxUnit * depthPx * t
                            val oy = dyUnit * depthPx * t
                            canvas.save()
                            canvas.translate(nomLeft + ox, nomTop + oy)
                            if (accent.threeDType == com.example.model.ThreeDStyleType.PERSPECTIVE) {
                                val shrink = (1f - accent.threeDPerspective.coerceIn(0f, 1f) * 0.36f * t).coerceAtLeast(0.45f)
                                canvas.scale(shrink, shrink, w * 0.5f, h * 0.5f)
                            }
                            if (autoMode && shadeMatrix != null) {
                                val gain = (1f - shade).coerceIn(0.04f, 1f)
                                shadeMatrix.setScale(gain, gain, gain, 1f)
                                p3d.colorFilter = ColorMatrixColorFilter(shadeMatrix)
                                canvas.drawBitmap(filledSrc, 0f, 0f, p3d)
                            } else {
                                val baseRgb = if (accent.threeDColorMode == com.example.model.ThreeDColorMode.GRADIENT) {
                                    androidx.core.graphics.ColorUtils.blendARGB(c1, c2, t)
                                } else {
                                    c1
                                }
                                val finalRgb = androidx.core.graphics.ColorUtils.blendARGB(baseRgb, Color.BLACK, shade)
                                p3d.colorFilter = PorterDuffColorFilter(finalRgb, PorterDuff.Mode.SRC_IN)
                                canvas.drawBitmap(alphaMask, 0f, 0f, p3d)
                            }
                            canvas.restore()
                        }
                    }

                    if (accent.threeDRimWidth > 0.1f) {
                        val rimPx = (accent.threeDRimWidth.coerceIn(0f, 14f) * effectScale).coerceIn(0.5f, 40f)
                        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            colorFilter = PorterDuffColorFilter(accent.threeDRimColorArgb.toInt(), PorterDuff.Mode.SRC_IN)
                        }
                        val rimSteps = 12
                        for (i in 0 until rimSteps) {
                            val angle = (2.0 * Math.PI * i) / rimSteps
                            val ox = (Math.cos(angle) * rimPx).toFloat()
                            val oy = (Math.sin(angle) * rimPx).toFloat()
                            canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, rimPaint)
                        }
                    }
                }

                // 5) Outline / Reverse Outline
                if (LayerAccentMode.REVERSE_OUTLINE in activeEffects) {
                    hideForegroundForReverseAccent = true
                    if (effectiveAccentAlpha > 0) {
                        val accentStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            colorFilter = PorterDuffColorFilter(accentColorWithOpacity, PorterDuff.Mode.SRC_IN)
                        }
                        val steps = 16
                        for (i in 0 until steps) {
                            val angle = (2.0 * Math.PI * i) / steps
                            val ox = (Math.cos(angle) * accentOutlinePx).toFloat()
                            val oy = (Math.sin(angle) * accentOutlinePx).toFloat()
                            canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, accentStrokePaint)
                        }
                        if (accentOutlinePx > 4f) {
                            val innerR = accentOutlinePx * 0.55f
                            for (i in 0 until 8) {
                                val angle = (2.0 * Math.PI * i) / 8.0
                                val ox = (Math.cos(angle) * innerR).toFloat()
                                val oy = (Math.sin(angle) * innerR).toFloat()
                                canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, accentStrokePaint)
                            }
                        }
                    }
                } else if (LayerAccentMode.OUTLINE in activeEffects && accentOutlinePx > 0.05f && effectiveAccentAlpha > 0) {
                    val accentStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        colorFilter = PorterDuffColorFilter(accentColorWithOpacity, PorterDuff.Mode.SRC_IN)
                    }
                    val steps = 16
                    for (i in 0 until steps) {
                        val angle = (2.0 * Math.PI * i) / steps
                        val ox = (Math.cos(angle) * accentOutlinePx).toFloat()
                        val oy = (Math.sin(angle) * accentOutlinePx).toFloat()
                        canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, accentStrokePaint)
                    }
                    if (accentOutlinePx > 4f) {
                        val innerR = accentOutlinePx * 0.55f
                        for (i in 0 until 8) {
                            val angle = (2.0 * Math.PI * i) / 8.0
                            val ox = (Math.cos(angle) * innerR).toFloat()
                            val oy = (Math.sin(angle) * innerR).toFloat()
                            canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, accentStrokePaint)
                        }
                    }
                }
            }
        }

        // 3. Outer Stroke via radially stepped alpha-tinted stamps
        if (hasStroke && !hideForegroundForReverseAccent && alphaMask != null) {
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(effectStyle.strokeColorArgb.toInt(), PorterDuff.Mode.SRC_IN)
            }
            val steps = 12
            for (i in 0 until steps) {
                val angle = (2.0 * Math.PI * i) / steps
                val ox = (Math.cos(angle) * strokePx).toFloat()
                val oy = (Math.sin(angle) * strokePx).toFloat()
                canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, strokePaint)
            }
            if (strokePx > 4f) {
                val innerR = strokePx * 0.55f
                for (i in 0 until 8) {
                    val angle = (2.0 * Math.PI * i) / 8.0
                    val ox = (Math.cos(angle) * innerR).toFloat()
                    val oy = (Math.sin(angle) * innerR).toFloat()
                    canvas.drawBitmap(alphaMask, nomLeft + ox, nomTop + oy, strokePaint)
                }
            }
        }

        // 4. Foreground filled content (replaced with contrasting color for Reverse Outline / Reverse Background)
        if (hideForegroundForReverseAccent && hasAccent) {
            val revFillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(contrastingFillForAccent(accent.accentColorArgb.toInt()), PorterDuff.Mode.SRC_IN)
            }
            canvas.drawBitmap(filledSrc, nomLeft, nomTop, revFillPaint)
        } else {
            canvas.drawBitmap(filledSrc, nomLeft, nomTop, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }

        alphaMask?.recycle()

        if (filledSrc !== sourceBmp) {
            filledSrc.recycle()
        }
        if (hasXmlEffects) {
            val xmlRes = XmlEffectRuntimeEngine.applyXmlEffectsToBitmap(
                sourceBmp = result,
                appliedEffects = activeXmlEffects,
                effectScale = effectScale
            )
            if (xmlRes.bitmap !== result) {
                result.recycle()
                return EffectBitmapResult(
                    bitmap = xmlRes.bitmap,
                    padPx = (padInt + xmlRes.padPx).toFloat(),
                    recycledSource = false
                )
            }
        }
        return EffectBitmapResult(result, padPx = padInt.toFloat(), recycledSource = false)
    }

    /**
     * Draws [bmp] mapped into [boxW]x[boxH] (with extra margin [padRatioX]/[padRatioY] >= 1f)
     * applying 3D perspective.
     */
    fun drawBitmapWithEffectsAndWarp(
        canvas: Canvas,
        bmp: Bitmap,
        boxW: Float,
        boxH: Float,
        transform3D: Layer3DTransform,
        blendMode: LayerBlendMode,
        alphaInt: Int,
        padRatioX: Float = 1f,
        padRatioY: Float = 1f
    ) {
        val paint = applyBlendModeToPaint(
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            blendMode,
            alphaInt
        )
        if (padRatioX > 1.001f || padRatioY > 1.001f) {
            val m = LayerTransformMatrix.buildPaddedBitmapDrawMatrix(
                bitmapWidth = bmp.width,
                bitmapHeight = bmp.height,
                padRatioX = padRatioX,
                padRatioY = padRatioY,
                boxW = boxW,
                boxH = boxH,
                transform3D = transform3D
            )
            canvas.drawBitmap(bmp, m, paint)
        } else {
            val m = LayerTransformMatrix.buildBitmapDrawMatrix(
                bitmapWidth = bmp.width,
                bitmapHeight = bmp.height,
                boxW = boxW,
                boxH = boxH,
                transform3D = transform3D
            )
            canvas.drawBitmap(bmp, m, paint)
        }
    }

    private fun contrastingFillForAccent(accentColorInt: Int): Int {
        val r = Color.red(accentColorInt)
        val g = Color.green(accentColorInt)
        val b = Color.blue(accentColorInt)
        val luma = 0.299 * r + 0.587 * g + 0.114 * b
        return if (luma >= 128.0) Color.BLACK else Color.WHITE
    }

    fun clipLiveCropRect(
        canvas: Canvas,
        liveCrop: ImageCropRect,
        bounds: LayerTransformMatrix.LocalBounds
    ): Boolean {
        if (liveCrop.isFull()) return false
        val norm = liveCrop.normalized()
        val l = bounds.minX + norm.left * bounds.width
        val t = bounds.minY + norm.top * bounds.height
        val r = bounds.minX + norm.right * bounds.width
        val b = bounds.minY + norm.bottom * bounds.height
        canvas.clipRect(l, t, r, b)
        return true
    }

    data class PaddedBitmapResult(
        val bitmap: Bitmap,
        val padRatioX: Float,
        val padRatioY: Float
    )

    /**
     * Renders a cropped [TextLayer] so the cropped/visible shape is treated as the complete text object
     * and ALL outer effects (Outline, Reverse Outline, Background, Reverse Background, Shadow, 3D,
     * Glow, Stroke, bgPill) are generated cleanly around the cropped perimeter — including along cut edges.
     */
    fun renderCroppedTextWithOuterEffects(
        layer: TextLayer,
        fontRenderEngine: FontRenderEngine,
        effectiveFontSizePx: Float,
        maxWidthPx: Float,
        exactWrapWidthPx: Float?,
        emojiSourceMode: EmojiSourceMode,
        appEmojiFontId: String?,
        boxWpx: Float,
        boxHpx: Float,
        texScale: Float,
        fillMediaBmp: Bitmap?,
        eraseMaskBmp: Bitmap?,
        applyEraseMask: Boolean = true,
        maxPrepDim: Int = 1600,
        maxOutputDim: Int = 2400,
        liveCrop: ImageCropRect = layer.effectiveLiveCrop
    ): PaddedBitmapResult {
        val safeBoxW = boxWpx.coerceAtLeast(24f)
        val safeBoxH = boxHpx.coerceAtLeast(24f)
        val safeMaxPrep = maxPrepDim.coerceIn(64, 2400)
        val desiredMax = maxOf(safeBoxW * texScale, safeBoxH * texScale).coerceAtLeast(1f)
        val prepClamp = minOf(1f, safeMaxPrep.toFloat() / desiredMax)
        val effTexScale = (texScale * prepClamp).coerceAtLeast(0.05f)
        val tw = (safeBoxW * effTexScale).roundToInt().coerceIn(24, safeMaxPrep)
        val th = (safeBoxH * effTexScale).roundToInt().coerceIn(24, safeMaxPrep)
        val scaledFontPx = effectiveFontSizePx * effTexScale

        val plainLayer = layer.copy(
            opacity = 1f,
            glowEnabled = false,
            strokeWidth = 0f,
            bgPillEnabled = false,
            accent = LayerAccentStyle()
        )
        val croppedFg = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888).also { bmp ->
            val tc = Canvas(bmp)
            tc.save()
            clipLiveCropRect(
                canvas = tc,
                liveCrop = liveCrop,
                bounds = LayerTransformMatrix.LocalBounds(0f, 0f, tw.toFloat(), th.toFloat())
            )
            tc.translate(tw * 0.5f, th * 0.5f)
            fontRenderEngine.drawTextLayerOnCanvas(
                canvas = tc,
                layer = plainLayer,
                effectiveFontSizePx = scaledFontPx,
                maxWidthPx = maxWidthPx * effTexScale,
                emojiSourceMode = emojiSourceMode,
                appEmojiFontId = appEmojiFontId,
                exactWrapWidthPx = exactWrapWidthPx?.let { it * effTexScale },
                fillStyle = layer.fillStyle,
                fillMediaBmp = fillMediaBmp
            )
            tc.restore()
        }

        val fgWithPill: Bitmap = if (layer.bgPillEnabled) {
            val tight = computeTightOpaqueBoundsNorm(croppedFg)
            val padX = scaledFontPx * 0.275f
            val padY = scaledFontPx * 0.175f
            val expand = ceil(maxOf(padX, padY) + 4f).roundToInt().coerceIn(2, 240)
            val pw = (tw + expand * 2).coerceAtMost(maxOutputDim)
            val ph = (th + expand * 2).coerceAtMost(maxOutputDim)
            val pillBmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
            val pc = Canvas(pillBmp)
            val pillRect = RectF(
                expand + tight.left * tw - padX,
                expand + tight.top * th - padY,
                expand + tight.right * tw + padX,
                expand + tight.bottom * th + padY
            )
            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = layer.bgPillColorArgb.toInt()
            }
            val r = scaledFontPx * 0.35f
            pc.drawRoundRect(pillRect, r, r, pillPaint)
            pc.drawBitmap(croppedFg, expand.toFloat(), expand.toFloat(), null)
            croppedFg.recycle()
            pillBmp
        } else {
            croppedFg
        }

        // Note: FontRenderEngine draws strokeWidth at half outward; match outer width nicely here
        val adjustedEffectStyle = if (layer.strokeWidth > 0.05f) {
            layer.effectStyle.copy(strokeWidth = layer.strokeWidth * 0.5f)
        } else {
            layer.effectStyle
        }
        val effScale = (scaledFontPx / 36f).coerceAtLeast(0.15f)
        val eff = applyFillAndOuterEffects(
            sourceBmp = fgWithPill,
            fillStyle = LayerFillStyle(),
            fillMediaBmp = null,
            effectStyle = adjustedEffectStyle,
            applyOuterStrokeAndShadow = true,
            effectScale = effScale,
            maxOutputDim = maxOutputDim,
            applyFill = false,
            useTightOpaqueBoundsForBg = true
        )
        if (eff.bitmap !== fgWithPill) {
            fgWithPill.recycle()
        }
        val prX = (eff.bitmap.width.toFloat() / tw.toFloat()).coerceAtLeast(1f)
        val prY = (eff.bitmap.height.toFloat() / th.toFloat()).coerceAtLeast(1f)
        val finalBmp = if (applyEraseMask) {
            applyEraseMaskToPaddedBitmap(
                sourceBmp = eff.bitmap,
                eraseMaskBmp = eraseMaskBmp,
                padRatioX = prX,
                padRatioY = prY,
                recycleSourceOnReplace = true
            )
        } else {
            eff.bitmap
        }
        return PaddedBitmapResult(finalBmp, prX, prY)
    }

    data class GroupBoxMetrics(
        val boxW: Float,
        val boxH: Float,
        val contentNorm: RectF,
        val tightUnionLocal: RectF
    ) {
        val offscreenPadRatio: Float
            get() = 1.35f
    }

    /**
     * Computes the combined union bounding box of all visible descendants inside [group]
     * in group-local coordinates centered at (0, 0), and derives a symmetric local box
     * [boxW] x [boxH] plus normalized tight [contentNorm] for accurate selection, hit testing,
     * stretching, cropping, erasing, and offscreen group capture.
     */
    fun computeGroupBoxMetrics(
        group: GroupLayer,
        canvasWpx: Float,
        canvasHpx: Float,
        baseUnitPx: Float,
        density: Float,
        fontRenderEngine: FontRenderEngine,
        emojiSourceMode: EmojiSourceMode,
        appEmojiFontId: String?,
        imageSizeProvider: (ImageLayer) -> Pair<Int, Int>,
        imageOpaqueNormProvider: (ImageLayer) -> RectF? = { null }
    ): GroupBoxMetrics {
        val safeW = canvasWpx.coerceAtLeast(1f)
        val safeH = canvasHpx.coerceAtLeast(1f)
        val safeBase = baseUnitPx.coerceAtLeast(24f)
        val safeDensity = density.coerceAtLeast(0.5f)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY

        fun expandWithPoints(pts: FloatArray) {
            var i = 0
            while (i + 1 < pts.size) {
                val x = pts[i]
                val y = pts[i + 1]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                i += 2
            }
        }

        fun visitChildren(children: List<EditorLayer>, parentMatrix: Matrix) {
            for (child in children) {
                if (!child.visible) continue
                val childMatrix = Matrix(parentMatrix)
                childMatrix.preTranslate(child.offsetXNorm * safeW, child.offsetYNorm * safeH)
                childMatrix.preRotate(child.rotationDeg)
                childMatrix.preScale(
                    child.scale * if (child.flipHorizontal) -1f else 1f,
                    child.scale * if (child.flipVertical) -1f else 1f
                )
                when (child) {
                    is GroupLayer -> {
                        visitChildren(child.children, childMatrix)
                    }
                    is ImageLayer -> {
                        val (rawW, rawH) = imageSizeProvider(child)
                        if (rawW > 0 && rawH > 0) {
                            val cropNorm = child.crop.normalized()
                            val srcW = ((cropNorm.right - cropNorm.left) * rawW).roundToInt().coerceAtLeast(1)
                            val srcH = ((cropNorm.bottom - cropNorm.top) * rawH).roundToInt().coerceAtLeast(1)
                            val imgRatio = srcW.toFloat() / srcH.toFloat()
                            val boxW = if (imgRatio >= 1f) safeBase * 0.85f else safeBase * 0.85f * imgRatio
                            val boxH = if (imgRatio >= 1f) safeBase * 0.85f / imgRatio else safeBase * 0.85f
                            val tightNorm = imageOpaqueNormProvider(child) ?: RectF(0f, 0f, 1f, 1f)
                            val effCrop = child.effectiveLiveCrop
                            val effNorm = if (effCrop.isFull()) {
                                tightNorm
                            } else {
                                val lc = effCrop.normalized()
                                val l = max(tightNorm.left, lc.left)
                                val t = max(tightNorm.top, lc.top)
                                val r = min(tightNorm.right, lc.right)
                                val b = min(tightNorm.bottom, lc.bottom)
                                if (r > l + 0.01f && b > t + 0.01f) RectF(l, t, r, b) else RectF(lc.left, lc.top, lc.right, lc.bottom)
                            }
                            val quad = if (child.transform3D.isIdentity()) {
                                floatArrayOf(
                                    (effNorm.left - 0.5f) * boxW, (effNorm.top - 0.5f) * boxH,
                                    (effNorm.right - 0.5f) * boxW, (effNorm.top - 0.5f) * boxH,
                                    (effNorm.right - 0.5f) * boxW, (effNorm.bottom - 0.5f) * boxH,
                                    (effNorm.left - 0.5f) * boxW, (effNorm.bottom - 0.5f) * boxH
                                )
                            } else {
                                LayerTransformMatrix.mapQuadForRect(
                                    left = effNorm.left * boxW,
                                    top = effNorm.top * boxH,
                                    right = effNorm.right * boxW,
                                    bottom = effNorm.bottom * boxH,
                                    boxW = boxW.coerceAtLeast(1f),
                                    boxH = boxH.coerceAtLeast(1f),
                                    transform3D = child.transform3D
                                ).also { q ->
                                    for (i in 0 until 4) {
                                        q[i * 2] -= boxW * 0.5f
                                        q[i * 2 + 1] -= boxH * 0.5f
                                    }
                                }
                            }
                            childMatrix.mapPoints(quad)
                            expandWithPoints(quad)
                        }
                    }
                    is TextLayer -> {
                        if (child.text.isNotEmpty()) {
                            val effPx = child.fontSizeSp * safeDensity
                            val maxBoxW = (safeW * 0.92f).coerceAtLeast(64f)
                            val exactWrapPx = child.wrapWidthNorm?.let { (it * safeW).coerceIn(24f, maxBoxW) }
                            val measured = fontRenderEngine.measureTextLayerBounds(
                                layer = child,
                                effectiveFontSizePx = effPx,
                                maxWidthPx = maxBoxW,
                                emojiSourceMode = emojiSourceMode,
                                appEmojiFontId = appEmojiFontId,
                                exactWrapWidthPx = exactWrapPx
                            )
                            val tight = fontRenderEngine.measureTightTextBounds(
                                layer = child,
                                effectiveFontSizePx = effPx,
                                maxWidthPx = maxBoxW,
                                emojiSourceMode = emojiSourceMode,
                                appEmojiFontId = appEmojiFontId,
                                exactWrapWidthPx = exactWrapPx
                            )
                            val bw = measured.widthPx.coerceAtLeast(4f)
                            val bh = measured.heightPx.coerceAtLeast(4f)
                            val tw = tight.widthPx.coerceIn(4f, bw)
                            val th = tight.heightPx.coerceIn(4f, bh)
                            val insetX = ((bw - tw) * 0.5f / bw).coerceIn(0f, 0.49f)
                            val insetY = ((bh - th) * 0.5f / bh).coerceIn(0f, 0.49f)
                            val hasOuterEffects = child.effectStyle.hasEffects() ||
                                child.glowEnabled ||
                                child.strokeWidth > 0.1f ||
                                child.bgPillEnabled
                            val tightNorm = if (hasOuterEffects) {
                                RectF(insetX * 0.35f, insetY * 0.35f, 1f - insetX * 0.35f, 1f - insetY * 0.35f)
                            } else {
                                RectF(insetX, insetY, 1f - insetX, 1f - insetY)
                            }
                            val effCrop = child.effectiveLiveCrop
                            val effNorm = if (effCrop.isFull()) {
                                tightNorm
                            } else {
                                val lc = effCrop.normalized()
                                val l = max(tightNorm.left, lc.left)
                                val t = max(tightNorm.top, lc.top)
                                val r = min(tightNorm.right, lc.right)
                                val b = min(tightNorm.bottom, lc.bottom)
                                if (r > l + 0.01f && b > t + 0.01f) RectF(l, t, r, b) else RectF(lc.left, lc.top, lc.right, lc.bottom)
                            }
                            val quad = if (child.transform3D.isIdentity()) {
                                floatArrayOf(
                                    (effNorm.left - 0.5f) * bw, (effNorm.top - 0.5f) * bh,
                                    (effNorm.right - 0.5f) * bw, (effNorm.top - 0.5f) * bh,
                                    (effNorm.right - 0.5f) * bw, (effNorm.bottom - 0.5f) * bh,
                                    (effNorm.left - 0.5f) * bw, (effNorm.bottom - 0.5f) * bh
                                )
                            } else {
                                LayerTransformMatrix.mapQuadForRect(
                                    left = effNorm.left * bw,
                                    top = effNorm.top * bh,
                                    right = effNorm.right * bw,
                                    bottom = effNorm.bottom * bh,
                                    boxW = bw,
                                    boxH = bh,
                                    transform3D = child.transform3D
                                ).also { q ->
                                    for (i in 0 until 4) {
                                        q[i * 2] -= bw * 0.5f
                                        q[i * 2 + 1] -= bh * 0.5f
                                    }
                                }
                            }
                            childMatrix.mapPoints(quad)
                            expandWithPoints(quad)
                        }
                    }
                }
            }
        }

        visitChildren(group.children, Matrix())

        val validUnion = minX.isFinite() && maxX > minX && minY.isFinite() && maxY > minY
        val minFallbackHalf = (safeBase * 0.12f).coerceAtLeast(12f)
        val halfW = if (validUnion) {
            maxOf(abs(minX), abs(maxX), minFallbackHalf)
        } else {
            (safeBase * 0.32f).coerceAtLeast(12f)
        }
        val halfH = if (validUnion) {
            maxOf(abs(minY), abs(maxY), minFallbackHalf)
        } else {
            (safeBase * 0.32f).coerceAtLeast(12f)
        }
        val boxW = (halfW * 2f).coerceAtLeast(24f)
        val boxH = (halfH * 2f).coerceAtLeast(24f)
        val contentNorm = if (validUnion) {
            RectF(
                ((minX + halfW) / boxW).coerceIn(0f, 1f),
                ((minY + halfH) / boxH).coerceIn(0f, 1f),
                ((maxX + halfW) / boxW).coerceIn(0f, 1f),
                ((maxY + halfH) / boxH).coerceIn(0f, 1f)
            )
        } else {
            RectF(0f, 0f, 1f, 1f)
        }
        val unionRect = if (validUnion) RectF(minX, minY, maxX, maxY) else RectF(-halfW, -halfH, halfW, halfH)
        return GroupBoxMetrics(
            boxW = boxW,
            boxH = boxH,
            contentNorm = contentNorm,
            tightUnionLocal = unionRect
        )
    }
}
