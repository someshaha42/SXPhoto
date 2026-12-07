package com.example.draw

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import com.example.model.ImageCropRect
import com.example.model.ImageCropShape
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object DrawEngine {

    const val OVERSCAN_FACTOR = 2.5f

    data class StrokePoint(
        val x: Float,
        val y: Float,
        val timeMs: Long
    )

    private data class VectorPathCacheKey(
        val pointsHash: Int,
        val pointCount: Int,
        val firstX: Float,
        val firstY: Float,
        val lastX: Float,
        val lastY: Float,
        val pointScale: Float,
        val effectiveWidth: Float,
        val widthScale: Float,
        val presetOrdinal: Int,
        val taperedOutline: Boolean
    )

    // Bounded LRU cache of Skia vector Paths so pan/zoom/tile-export avoids re-tessellating curves
    private val vectorPathCache = object : LruCache<VectorPathCacheKey, Path>(192) {}

    fun filterRealtimePoint(
        raw: StrokePoint,
        prevFiltered: StrokePoint?,
        stabilizer: DrawStabilizerConfig,
        preset: DrawBrushPreset
    ): StrokePoint {
        if (prevFiltered == null) return raw
        val constWeight = (stabilizer.constantLevel.coerceIn(0, 10) / 10f)
        val fastWeight = (stabilizer.fastStrokesLevel.coerceIn(0, 10) / 10f)
        val dt = (raw.timeMs - prevFiltered.timeMs).coerceAtLeast(1L).toFloat()
        val dist = hypot(raw.x - prevFiltered.x, raw.y - prevFiltered.y)
        val speedPxPerMs = dist / dt
        val fastBoost = (speedPxPerMs / 2.2f).coerceIn(0f, 1f) * fastWeight * 0.55f

        val magnetBase = preset.magneticSnap * 0.45f
        val smoothStrength = max(magnetBase, (constWeight * 0.78f + fastBoost).coerceIn(0f, 0.92f))
        if (smoothStrength <= 0.01f) return raw

        val alpha = if (stabilizer.useLegacyStabilization) {
            (1f - smoothStrength * 0.80f).coerceIn(0.14f, 1f)
        } else {
            val cubic = smoothStrength * smoothStrength * (3f - 2f * smoothStrength)
            (1f - cubic * 0.84f).coerceIn(0.12f, 1f)
        }
        return StrokePoint(
            x = prevFiltered.x + (raw.x - prevFiltered.x) * alpha,
            y = prevFiltered.y + (raw.y - prevFiltered.y) * alpha,
            timeMs = raw.timeMs
        )
    }

    fun smoothStrokePathAfter(
        points: List<StrokePoint>,
        stabilizer: DrawStabilizerConfig,
        preset: DrawBrushPreset
    ): List<StrokePoint> {
        if (points.size < 3) return points
        val level = max(
            (preset.magneticSnap * 4f).roundToInt(),
            max(stabilizer.constantLevel, stabilizer.fastStrokesLevel)
        ).coerceIn(0, 10)
        if (level <= 0) return points

        val passes = when {
            level >= 8 -> 4
            level >= 5 -> 3
            level >= 2 -> 2
            else -> 1
        }
        var current = points.toMutableList()
        repeat(passes) {
            if (current.size < 3) return@repeat
            val next = ArrayList<StrokePoint>(current.size)
            next.add(current.first())
            val weight = if (stabilizer.useLegacyStabilization) 0.25f else 0.34f
            for (i in 1 until current.size - 1) {
                val p0 = current[i - 1]
                val p1 = current[i]
                val p2 = current[i + 1]
                val midX = (p0.x + p2.x) * 0.5f
                val midY = (p0.y + p2.y) * 0.5f
                next.add(
                    StrokePoint(
                        x = p1.x * (1f - weight) + midX * weight,
                        y = p1.y * (1f - weight) + midY * weight,
                        timeMs = p1.timeMs
                    )
                )
            }
            next.add(current.last())
            current = next
        }
        return current
    }

    /**
     * Renders a preserved list of vector [VectorDrawingStroke] objects directly into [dstRect]
     * on any target Skia [Canvas] resolution without raster upscaling.
     * Supports [cropNorm], [cropShape], [paintColorFilter], [layerAlphaInt], [tintColorArgb],
     * [vignette], and non-destructive vector [DrawToolMode.ERASER] compositing.
     */
    fun renderVectorStrokesToCanvas(
        canvas: Canvas,
        strokes: List<VectorDrawingStroke>,
        dstRect: RectF,
        cropNorm: ImageCropRect = ImageCropRect(),
        cropShape: ImageCropShape = ImageCropShape.RECTANGLE,
        paintColorFilter: ColorFilter? = null,
        layerAlphaInt: Int = 255,
        tintColorArgb: Int? = null,
        vignette: Float = 0f
    ) {
        if (strokes.isEmpty() || dstRect.width() <= 0.5f || dstRect.height() <= 0.5f) return

        val norm = cropNorm.normalized()
        val cropW = (norm.right - norm.left).coerceAtLeast(0.005f)
        val cropH = (norm.bottom - norm.top).coerceAtLeast(0.005f)

        val hasEraser = strokes.any { it.toolMode == DrawToolMode.ERASER }
        val needsIsolatedLayer = hasEraser ||
            paintColorFilter != null ||
            tintColorArgb != null ||
            layerAlphaInt < 255

        val clipSave = canvas.save()
        canvas.clipRect(dstRect)
        if (cropShape == ImageCropShape.CIRCLE) {
            val oval = Path().apply { addOval(dstRect, Path.Direction.CW) }
            canvas.clipPath(oval)
        }

        val layerSave: Int? = if (needsIsolatedLayer) {
            val layerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                alpha = layerAlphaInt.coerceIn(0, 255)
                if (paintColorFilter != null) {
                    colorFilter = paintColorFilter
                }
            }
            canvas.saveLayer(dstRect, layerPaint)
        } else {
            null
        }

        for (stroke in strokes) {
            if (stroke.points.isEmpty()) continue
            val refW = stroke.referenceWidth.coerceAtLeast(1f)
            val refH = stroke.referenceHeight.coerceAtLeast(1f)
            val sx = dstRect.width() / (refW * cropW)
            val sy = dstRect.height() / (refH * cropH)

            val strokeSave = canvas.save()
            canvas.translate(dstRect.left, dstRect.top)
            canvas.scale(sx, sy)
            canvas.translate(-norm.left * refW, -norm.top * refH)
            val pts = stroke.points.map { StrokePoint(it.x, it.y, it.timeMs) }
            renderStrokeToCanvas(
                canvas = canvas,
                points = pts,
                pointScale = 1f,
                widthScale = stroke.widthScale,
                toolMode = stroke.toolMode,
                preset = stroke.preset,
                brushSizePx = stroke.brushSizePx,
                opacity = stroke.opacity,
                colorArgb = stroke.colorArgb
            )
            canvas.restoreToCount(strokeSave)
        }

        if (tintColorArgb != null) {
            val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = tintColorArgb
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            }
            canvas.drawRect(dstRect, tintPaint)
        }

        if (vignette > 0.01f) {
            val radius = max(dstRect.width(), dstRect.height()) * 0.72f
            if (radius > 1f) {
                val edgeAlpha = (vignette.coerceIn(0f, 1f) * 0.82f * 255f).roundToInt().coerceIn(0, 255)
                val vPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        dstRect.centerX(),
                        dstRect.centerY(),
                        radius,
                        intArrayOf(
                            Color.TRANSPARENT,
                            Color.argb(edgeAlpha / 3, 0, 0, 0),
                            Color.argb(edgeAlpha, 0, 0, 0)
                        ),
                        floatArrayOf(0.45f, 0.76f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(dstRect, vPaint)
            }
        }

        if (layerSave != null) {
            canvas.restoreToCount(layerSave)
        }
        canvas.restoreToCount(clipSave)
    }

    /**
     * Computes tight normalized [0..1] ink bounds inside [cropNorm] directly from vector strokes
     * without scanning pixels. Falls back to full crop rect if strokes contain no brush ink.
     */
    fun computeTightVectorBoundsNorm(
        strokes: List<VectorDrawingStroke>,
        cropNorm: ImageCropRect = ImageCropRect(),
        cropShape: ImageCropShape = ImageCropShape.RECTANGLE
    ): RectF {
        val brushStrokes = strokes.filter { it.toolMode == DrawToolMode.BRUSH && it.points.isNotEmpty() }
        if (brushStrokes.isEmpty()) return RectF(0f, 0f, 1f, 1f)

        val norm = cropNorm.normalized()
        val cropW = (norm.right - norm.left).coerceAtLeast(0.005f)
        val cropH = (norm.bottom - norm.top).coerceAtLeast(0.005f)

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY

        for (stroke in brushStrokes) {
            val refW = stroke.referenceWidth.coerceAtLeast(1f)
            val refH = stroke.referenceHeight.coerceAtLeast(1f)
            val halfR = stroke.brushSizePx * stroke.preset.widthMultiplier * stroke.widthScale * 0.52f
            for (pt in stroke.points) {
                val uMin = ((pt.x - halfR) / refW - norm.left) / cropW
                val uMax = ((pt.x + halfR) / refW - norm.left) / cropW
                val vMin = ((pt.y - halfR) / refH - norm.top) / cropH
                val vMax = ((pt.y + halfR) / refH - norm.top) / cropH
                if (uMax < 0f || uMin > 1f || vMax < 0f || vMin > 1f) continue
                minX = min(minX, uMin.coerceIn(0f, 1f))
                minY = min(minY, vMin.coerceIn(0f, 1f))
                maxX = max(maxX, uMax.coerceIn(0f, 1f))
                maxY = max(maxY, vMax.coerceIn(0f, 1f))
            }
        }

        if (!minX.isFinite() || maxX <= minX || maxY <= minY) {
            return RectF(0f, 0f, 1f, 1f)
        }
        return if (cropShape == ImageCropShape.CIRCLE) {
            // Ensure circle clip bounds stay within [0..1]
            RectF(
                minX.coerceIn(0f, 1f),
                minY.coerceIn(0f, 1f),
                maxX.coerceIn(0f, 1f),
                maxY.coerceIn(0f, 1f)
            )
        } else {
            RectF(minX, minY, maxX, maxY)
        }
    }

    fun renderStrokeToCanvas(
        canvas: Canvas,
        points: List<StrokePoint>,
        pointScale: Float = 1f,
        widthScale: Float = pointScale,
        toolMode: DrawToolMode,
        preset: DrawBrushPreset,
        brushSizePx: Float,
        opacity: Float,
        colorArgb: Int
    ) {
        if (points.isEmpty()) return

        val effectiveWidth = (brushSizePx * preset.widthMultiplier * widthScale).coerceAtLeast(1f)
        val alphaInt = if (toolMode == DrawToolMode.ERASER) {
            (opacity.coerceIn(0.01f, 1f) * 255f).roundToInt().coerceIn(2, 255)
        } else {
            val rgbAlpha = Color.alpha(colorArgb).takeIf { it > 0 } ?: 255
            ((rgbAlpha / 255f) * opacity.coerceIn(0.01f, 1f) * 255f).roundToInt().coerceIn(2, 255)
        }
        val paintColor = if (toolMode == DrawToolMode.ERASER) {
            Color.argb(alphaInt, 0, 0, 0)
        } else {
            Color.argb(alphaInt, Color.red(colorArgb), Color.green(colorArgb), Color.blue(colorArgb))
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = paintColor
            style = Paint.Style.STROKE
            strokeWidth = effectiveWidth
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            isDither = true
            if (toolMode == DrawToolMode.ERASER) {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }
            if (preset.edgeSoftness > 0.01f && effectiveWidth >= 3f) {
                val blurRad = (effectiveWidth * preset.edgeSoftness * 0.45f).coerceIn(1f, 36f)
                maskFilter = BlurMaskFilter(blurRad, BlurMaskFilter.Blur.NORMAL)
            }
        }

        val scaledPts = if (pointScale == 1f) {
            points
        } else {
            points.map { StrokePoint(it.x * pointScale, it.y * pointScale, it.timeMs) }
        }

        if (scaledPts.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(scaledPts[0].x, scaledPts[0].y, effectiveWidth * 0.5f, paint)
            return
        }

        var totalLen = 0f
        for (i in 1 until scaledPts.size) {
            totalLen += hypot(scaledPts[i].x - scaledPts[i - 1].x, scaledPts[i].y - scaledPts[i - 1].y)
        }

        if (totalLen < 1.5f * pointScale.coerceAtLeast(0.1f)) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(scaledPts[0].x, scaledPts[0].y, effectiveWidth * 0.5f, paint)
            return
        }

        if (!preset.taperEnds || toolMode == DrawToolMode.ERASER) {
            val cacheKey = buildPathKey(
                points = points,
                pointScale = pointScale,
                effectiveWidth = effectiveWidth,
                widthScale = widthScale,
                preset = preset,
                taperedOutline = false
            )
            val path = vectorPathCache.get(cacheKey) ?: buildSmoothQuadraticPath(scaledPts).also {
                vectorPathCache.put(cacheKey, it)
            }
            canvas.drawPath(path, paint)
            return
        }

        // Solid tapered Dip Pen uses a single closed vector outline Path cached in vectorPathCache
        if (preset == DrawBrushPreset.DIP_PEN_HARD) {
            val cacheKey = buildPathKey(
                points = points,
                pointScale = pointScale,
                effectiveWidth = effectiveWidth,
                widthScale = widthScale,
                preset = preset,
                taperedOutline = true
            )
            val cachedOutline = vectorPathCache.get(cacheKey)
            val outlinePath = cachedOutline ?: buildTaperedOutlinePath(
                pts = scaledPts,
                baseWidth = effectiveWidth,
                widthScale = widthScale,
                pointScale = pointScale,
                preset = preset
            )?.also { vectorPathCache.put(cacheKey, it) }

            if (outlinePath != null) {
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = paintColor
                    style = Paint.Style.FILL
                    isDither = true
                }
                canvas.drawPath(outlinePath, fillPaint)
                return
            }
        }

        // Pen (Fade): variable opacity + feathered edge along smooth sampled spine
        renderTaperedFadeCurve(
            canvas = canvas,
            pts = scaledPts,
            baseWidth = effectiveWidth,
            widthScale = widthScale,
            pointScale = pointScale,
            baseAlphaInt = alphaInt,
            paintColor = paintColor,
            preset = preset
        )
    }

    private fun buildPathKey(
        points: List<StrokePoint>,
        pointScale: Float,
        effectiveWidth: Float,
        widthScale: Float,
        preset: DrawBrushPreset,
        taperedOutline: Boolean
    ): VectorPathCacheKey {
        var h = 17
        val step = max(1, points.size / 16)
        var i = 0
        while (i < points.size) {
            h = 31 * h + points[i].x.toBits()
            h = 31 * h + points[i].y.toBits()
            i += step
        }
        val first = points.first()
        val last = points.last()
        return VectorPathCacheKey(
            pointsHash = h,
            pointCount = points.size,
            firstX = first.x,
            firstY = first.y,
            lastX = last.x,
            lastY = last.y,
            pointScale = pointScale,
            effectiveWidth = effectiveWidth,
            widthScale = widthScale,
            presetOrdinal = preset.ordinal,
            taperedOutline = taperedOutline
        )
    }

    /**
     * Constructs a closed variable-width vector outline [Path] for tapered calligraphy/dip-pen strokes
     * without overlapping circle stamps. Preserves smooth quadratic curves at arbitrary zoom/export DPI.
     */
    private fun buildTaperedOutlinePath(
        pts: List<StrokePoint>,
        baseWidth: Float,
        widthScale: Float,
        pointScale: Float,
        preset: DrawBrushPreset
    ): Path? {
        val safeWScale = widthScale.coerceAtLeast(0.15f)
        val safePScale = pointScale.coerceAtLeast(0.1f)
        val densePoints = sampleSmoothPolyline(pts, stepPx = max(0.35f * safePScale, baseWidth * 0.14f))
        if (densePoints.size < 2) return null

        val cumDist = FloatArray(densePoints.size)
        var acc = 0f
        for (i in 1 until densePoints.size) {
            acc += hypot(densePoints[i].first - densePoints[i - 1].first, densePoints[i].second - densePoints[i - 1].second)
            cumDist[i] = acc
        }
        val actualLen = acc.coerceAtLeast(0.5f)
        val taperHeadLen = min(actualLen * 0.22f, max(baseWidth * 1.4f, 18f * safeWScale))
        val taperTailLen = min(actualLen * 0.24f, max(baseWidth * 1.6f, 22f * safeWScale))

        val n = densePoints.size
        val leftX = FloatArray(n)
        val leftY = FloatArray(n)
        val rightX = FloatArray(n)
        val rightY = FloatArray(n)
        val radii = FloatArray(n)

        var lastNx = 0f
        var lastNy = -1f
        for (i in 0 until n) {
            val d = cumDist[i]
            val headFactor = if (d < taperHeadLen) (d / taperHeadLen).coerceIn(0.14f, 1f) else 1f
            val tailRemain = actualLen - d
            val tailFactor = if (tailRemain < taperTailLen) (tailRemain / taperTailLen).coerceIn(0.10f, 1f) else 1f
            val taper = min(headFactor, tailFactor)
            val wFactor = 0.15f + 0.85f * sin(taper * Math.PI * 0.5).toFloat()
            val r = (baseWidth * 0.5f * wFactor).coerceAtLeast(0.25f)
            radii[i] = r

            val prev = densePoints[max(0, i - 1)]
            val next = densePoints[min(n - 1, i + 1)]
            val tx = next.first - prev.first
            val ty = next.second - prev.second
            val tLen = hypot(tx, ty)
            val nx: Float
            val ny: Float
            if (tLen > 0.0001f) {
                nx = -ty / tLen
                ny = tx / tLen
                lastNx = nx
                lastNy = ny
            } else {
                nx = lastNx
                ny = lastNy
            }

            val cx = densePoints[i].first
            val cy = densePoints[i].second
            leftX[i] = cx + nx * r
            leftY[i] = cy + ny * r
            rightX[i] = cx - nx * r
            rightY[i] = cy - ny * r
        }

        val path = Path()
        path.fillType = Path.FillType.WINDING
        path.moveTo(leftX[0], leftY[0])
        for (i in 1 until n) {
            path.lineTo(leftX[i], leftY[i])
        }

        // Tail rounded cap around densePoints[n - 1]
        val tail = densePoints[n - 1]
        val tailR = radii[n - 1]
        val tailStartAngle = atan2(leftY[n - 1] - tail.second, leftX[n - 1] - tail.first)
        val tailEndAngle = atan2(rightY[n - 1] - tail.second, rightX[n - 1] - tail.first)
        var tailSweep = tailEndAngle - tailStartAngle
        if (tailSweep < 0f) tailSweep += (2.0 * Math.PI).toFloat()
        if (tailSweep > Math.PI.toFloat() * 1.6f) tailSweep -= (2.0 * Math.PI).toFloat()
        for (step in 1..4) {
            val a = tailStartAngle + tailSweep * (step / 4f)
            path.lineTo(tail.first + cos(a) * tailR, tail.second + sin(a) * tailR)
        }

        for (i in (n - 1) downTo 0) {
            path.lineTo(rightX[i], rightY[i])
        }

        // Head rounded cap around densePoints[0]
        val head = densePoints[0]
        val headR = radii[0]
        val headStartAngle = atan2(rightY[0] - head.second, rightX[0] - head.first)
        val headEndAngle = atan2(leftY[0] - head.second, leftX[0] - head.first)
        var headSweep = headEndAngle - headStartAngle
        if (headSweep < 0f) headSweep += (2.0 * Math.PI).toFloat()
        if (headSweep > Math.PI.toFloat() * 1.6f) headSweep -= (2.0 * Math.PI).toFloat()
        for (step in 1..4) {
            val a = headStartAngle + headSweep * (step / 4f)
            path.lineTo(head.first + cos(a) * headR, head.second + sin(a) * headR)
        }
        path.close()
        return path
    }

    private fun renderTaperedFadeCurve(
        canvas: Canvas,
        pts: List<StrokePoint>,
        baseWidth: Float,
        widthScale: Float,
        pointScale: Float,
        baseAlphaInt: Int,
        paintColor: Int,
        preset: DrawBrushPreset
    ) {
        val safeWScale = widthScale.coerceAtLeast(0.15f)
        val safePScale = pointScale.coerceAtLeast(0.1f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = paintColor
            style = Paint.Style.FILL
            if (preset.edgeSoftness > 0.01f && baseWidth >= 1.5f * safePScale) {
                val blurRad = (baseWidth * preset.edgeSoftness * 0.42f).coerceIn(0.6f, 48f * safeWScale)
                maskFilter = BlurMaskFilter(blurRad, BlurMaskFilter.Blur.NORMAL)
            }
        }

        val densePoints = sampleSmoothPolyline(pts, stepPx = max(0.35f * safePScale, baseWidth * 0.14f))
        if (densePoints.size < 2) {
            canvas.drawCircle(pts[0].x, pts[0].y, baseWidth * 0.4f, fillPaint)
            return
        }

        val cumDist = FloatArray(densePoints.size)
        var acc = 0f
        for (i in 1 until densePoints.size) {
            acc += hypot(densePoints[i].first - densePoints[i - 1].first, densePoints[i].second - densePoints[i - 1].second)
            cumDist[i] = acc
        }
        val actualLen = acc.coerceAtLeast(0.5f)
        val taperHeadLen = min(actualLen * 0.22f, max(baseWidth * 1.4f, 18f * safeWScale))
        val taperTailLen = min(actualLen * 0.24f, max(baseWidth * 1.6f, 22f * safeWScale))
        val rBase = Color.red(paintColor)
        val gBase = Color.green(paintColor)
        val bBase = Color.blue(paintColor)

        for (i in densePoints.indices) {
            val d = cumDist[i]
            val headFactor = if (d < taperHeadLen) (d / taperHeadLen).coerceIn(0.14f, 1f) else 1f
            val tailRemain = actualLen - d
            val tailFactor = if (tailRemain < taperTailLen) (tailRemain / taperTailLen).coerceIn(0.10f, 1f) else 1f
            val taper = min(headFactor, tailFactor)

            val wFactor = 0.35f + 0.65f * sin(taper * Math.PI * 0.5).toFloat()
            val aFactor = (0.18f + 0.82f * taper).coerceIn(0.05f, 1f)
            fillPaint.color = Color.argb((baseAlphaInt * aFactor).roundToInt().coerceIn(1, 255), rBase, gBase, bBase)
            val radius = (baseWidth * 0.5f * wFactor).coerceAtLeast(0.25f)
            canvas.drawCircle(densePoints[i].first, densePoints[i].second, radius, fillPaint)
        }
    }

    private fun buildSmoothQuadraticPath(pts: List<StrokePoint>): Path {
        val path = Path()
        if (pts.isEmpty()) return path
        path.moveTo(pts[0].x, pts[0].y)
        if (pts.size == 2) {
            path.lineTo(pts[1].x, pts[1].y)
            return path
        }
        for (i in 1 until pts.size - 1) {
            val midX = (pts[i].x + pts[i + 1].x) * 0.5f
            val midY = (pts[i].y + pts[i + 1].y) * 0.5f
            path.quadTo(pts[i].x, pts[i].y, midX, midY)
        }
        val last = pts.last()
        path.lineTo(last.x, last.y)
        return path
    }

    private fun sampleSmoothPolyline(pts: List<StrokePoint>, stepPx: Float): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>(pts.size * 3)
        if (pts.isEmpty()) return out
        out.add(pts[0].x to pts[0].y)

        fun emitSegment(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float) {
            val approxLen = hypot(cx - x0, cy - y0) + hypot(x1 - cx, y1 - cy)
            val steps = (approxLen / stepPx).roundToInt().coerceIn(2, 64)
            for (s in 1..steps) {
                val t = s.toFloat() / steps.toFloat()
                val mt = 1f - t
                val px = mt * mt * x0 + 2f * mt * t * cx + t * t * x1
                val py = mt * mt * y0 + 2f * mt * t * cy + t * t * y1
                out.add(px to py)
            }
        }

        if (pts.size == 2) {
            val midX = (pts[0].x + pts[1].x) * 0.5f
            val midY = (pts[0].y + pts[1].y) * 0.5f
            emitSegment(pts[0].x, pts[0].y, midX, midY, pts[1].x, pts[1].y)
            return out
        }

        var prevX = pts[0].x
        var prevY = pts[0].y
        for (i in 1 until pts.size - 1) {
            val midX = (pts[i].x + pts[i + 1].x) * 0.5f
            val midY = (pts[i].y + pts[i + 1].y) * 0.5f
            emitSegment(prevX, prevY, pts[i].x, pts[i].y, midX, midY)
            prevX = midX
            prevY = midY
        }
        val last = pts.last()
        val tailMidX = (prevX + last.x) * 0.5f
        val tailMidY = (prevY + last.y) * 0.5f
        emitSegment(prevX, prevY, tailMidX, tailMidY, last.x, last.y)
        return out
    }
}
