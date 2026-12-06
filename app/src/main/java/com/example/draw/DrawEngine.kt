package com.example.draw

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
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
            val path = buildSmoothQuadraticPath(scaledPts)
            canvas.drawPath(path, paint)
            return
        }

        // Tapered stroke (Dip Pen Hard / Pen Fade): densely stamp smooth Bézier curve with variable radius & alpha fade
        renderTaperedCurve(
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

    private fun renderTaperedCurve(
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

            val wFactor = if (preset == DrawBrushPreset.PEN_FADE) {
                0.35f + 0.65f * sin(taper * Math.PI * 0.5).toFloat()
            } else {
                // Dip Pen sharp tapered tip easing
                0.15f + 0.85f * sin(taper * Math.PI * 0.5).toFloat()
            }
            if (preset == DrawBrushPreset.PEN_FADE) {
                val aFactor = (0.18f + 0.82f * taper).coerceIn(0.05f, 1f)
                fillPaint.color = Color.argb((baseAlphaInt * aFactor).roundToInt().coerceIn(1, 255), rBase, gBase, bBase)
            }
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
