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
import android.os.Build
import com.example.effects.engine.EffectPipeline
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
        val pipelineResult = EffectPipeline.execute(
            sourceBmp = sourceBmp,
            fillStyle = fillStyle,
            fillMediaBmp = fillMediaBmp,
            effectStyle = effectStyle,
            applyOuterStrokeAndShadow = applyOuterStrokeAndShadow,
            effectScale = effectScale,
            maxOutputDim = maxOutputDim,
            applyFill = applyFill,
            computeTightOpaqueBounds = if (useTightOpaqueBoundsForBg) {
                { bmp -> computeTightOpaqueBoundsNorm(bmp) }
            } else {
                null
            }
        )
        return EffectBitmapResult(
            bitmap = pipelineResult.bitmap,
            padPx = pipelineResult.padPx,
            recycledSource = pipelineResult.recycledSource
        )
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
