package com.example.data

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.HslTargetAdjustment
import com.example.model.ImageAdjustments
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Fast per-color-range HSL processor backed by a 17x17x17 3D RGB lookup table
 * with trilinear interpolation, ensuring identical color-targeted Hue & Saturation
 * edits in real-time Canvas preview and high-resolution Export.
 */
object HslColorProcessor {

    private const val LUT_SIZE = 17
    private const val LUT_MAX = LUT_SIZE - 1
    private const val HUE_HALF_WIDTH_DEG = 46f

    fun extractHueDegrees(argbInt: Int): Float {
        val hsv = FloatArray(3)
        Color.RGBToHSV(
            Color.red(argbInt),
            Color.green(argbInt),
            Color.blue(argbInt),
            hsv
        )
        return ((hsv[0] % 360f) + 360f) % 360f
    }

    fun applyHslAdjustmentsIfNeeded(bmp: Bitmap, adjustments: ImageAdjustments): Bitmap {
        if (bmp.isRecycled || !adjustments.hasHslTargets()) return bmp
        applyHslAdjustmentsInPlace(bmp, adjustments.hslAdjustments)
        return bmp
    }

    fun applyHslAdjustmentsCopyIfNeeded(bmp: Bitmap, adjustments: ImageAdjustments): Pair<Bitmap, Boolean> {
        if (bmp.isRecycled || !adjustments.hasHslTargets()) return bmp to false
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, true)
        applyHslAdjustmentsInPlace(copy, adjustments.hslAdjustments)
        return copy to true
    }

    fun applyHslAdjustmentsInPlace(bmp: Bitmap, targets: List<HslTargetAdjustment>) {
        if (bmp.isRecycled) return
        val active = targets.filter {
            abs(it.hueShiftDeg) > 0.01f || abs(it.saturationShift) > 0.01f
        }
        if (active.isEmpty()) return

        val lut = buildRgbLut(active)
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return

        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        val stride = LUT_SIZE
        val stride2 = LUT_SIZE * LUT_SIZE

        for (i in pixels.indices) {
            val px = pixels[i]
            val a = px ushr 24
            if (a == 0) continue

            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            val rf = (r / 255f) * LUT_MAX
            val gf = (g / 255f) * LUT_MAX
            val bf = (b / 255f) * LUT_MAX

            val r0 = rf.toInt().coerceIn(0, LUT_MAX - 1)
            val g0 = gf.toInt().coerceIn(0, LUT_MAX - 1)
            val b0 = bf.toInt().coerceIn(0, LUT_MAX - 1)
            val r1 = r0 + 1
            val g1 = g0 + 1
            val b1 = b0 + 1

            val dr = rf - r0
            val dg = gf - g0
            val db = bf - b0

            val i000 = (r0 * stride2 + g0 * stride + b0) * 3
            val i100 = (r1 * stride2 + g0 * stride + b0) * 3
            val i010 = (r0 * stride2 + g1 * stride + b0) * 3
            val i110 = (r1 * stride2 + g1 * stride + b0) * 3
            val i001 = (r0 * stride2 + g0 * stride + b1) * 3
            val i101 = (r1 * stride2 + g0 * stride + b1) * 3
            val i011 = (r0 * stride2 + g1 * stride + b1) * 3
            val i111 = (r1 * stride2 + g1 * stride + b1) * 3

            val w000 = (1f - dr) * (1f - dg) * (1f - db)
            val w100 = dr * (1f - dg) * (1f - db)
            val w010 = (1f - dr) * dg * (1f - db)
            val w110 = dr * dg * (1f - db)
            val w001 = (1f - dr) * (1f - dg) * db
            val w101 = dr * (1f - dg) * db
            val w011 = (1f - dr) * dg * db
            val w111 = dr * dg * db

            val outR = (
                lut[i000] * w000 + lut[i100] * w100 + lut[i010] * w010 + lut[i110] * w110 +
                    lut[i001] * w001 + lut[i101] * w101 + lut[i011] * w011 + lut[i111] * w111
                ).roundToInt().coerceIn(0, 255)
            val outG = (
                lut[i000 + 1] * w000 + lut[i100 + 1] * w100 + lut[i010 + 1] * w010 + lut[i110 + 1] * w110 +
                    lut[i001 + 1] * w001 + lut[i101 + 1] * w101 + lut[i011 + 1] * w011 + lut[i111 + 1] * w111
                ).roundToInt().coerceIn(0, 255)
            val outB = (
                lut[i000 + 2] * w000 + lut[i100 + 2] * w100 + lut[i010 + 2] * w010 + lut[i110 + 2] * w110 +
                    lut[i001 + 2] * w001 + lut[i101 + 2] * w101 + lut[i011 + 2] * w011 + lut[i111 + 2] * w111
                ).roundToInt().coerceIn(0, 255)

            pixels[i] = (a shl 24) or (outR shl 16) or (outG shl 8) or outB
        }

        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun buildRgbLut(targets: List<HslTargetAdjustment>): FloatArray {
        val lut = FloatArray(LUT_SIZE * LUT_SIZE * LUT_SIZE * 3)
        val hsv = FloatArray(3)
        var idx = 0
        for (ri in 0 until LUT_SIZE) {
            val r = (ri * 255f) / LUT_MAX
            for (gi in 0 until LUT_SIZE) {
                val g = (gi * 255f) / LUT_MAX
                for (bi in 0 until LUT_SIZE) {
                    val b = (bi * 255f) / LUT_MAX
                    val (adjR, adjG, adjB) = transformRgbSample(r, g, b, targets, hsv)
                    lut[idx++] = adjR
                    lut[idx++] = adjG
                    lut[idx++] = adjB
                }
            }
        }
        return lut
    }

    private fun transformRgbSample(
        r: Float,
        g: Float,
        b: Float,
        targets: List<HslTargetAdjustment>,
        hsvScratch: FloatArray
    ): Triple<Float, Float, Float> {
        val rn = r / 255f
        val gn = g / 255f
        val bn = b / 255f
        val cMax = max(rn, max(gn, bn))
        val cMin = min(rn, min(gn, bn))
        val delta = cMax - cMin
        val l = (cMax + cMin) * 0.5f
        if (delta < 0.004f) {
            return Triple(r, g, b)
        }
        val hslSat = if (l <= 0.5f) {
            delta / (cMax + cMin).coerceAtLeast(1e-4f)
        } else {
            delta / (2f - cMax - cMin).coerceAtLeast(1e-4f)
        }.coerceIn(0f, 1f)

        val satGate = ((hslSat - 0.04f) / 0.14f).coerceIn(0f, 1f)
        if (satGate <= 0.001f) {
            return Triple(r, g, b)
        }

        Color.RGBToHSV(r.roundToInt(), g.roundToInt(), b.roundToInt(), hsvScratch)
        val hue = ((hsvScratch[0] % 360f) + 360f) % 360f

        var weightedHueShift = 0f
        var weightedSatShift = 0f
        var maxWeight = 0f

        for (target in targets) {
            val diff = angularHueDiffDeg(hue, target.targetHueDeg)
            if (diff < HUE_HALF_WIDTH_DEG) {
                val t = diff / HUE_HALF_WIDTH_DEG
                val w = 0.5f * (1f + cos(Math.PI * t).toFloat())
                weightedHueShift += target.hueShiftDeg * w
                weightedSatShift += target.saturationShift * w
                if (w > maxWeight) maxWeight = w
            }
        }

        val effGate = satGate * maxWeight.coerceIn(0f, 1f)
        if (effGate <= 0.001f) {
            return Triple(r, g, b)
        }

        val newHue = (((hue + weightedHueShift * satGate) % 360f) + 360f) % 360f
        val satFactor = if (weightedSatShift >= 0f) {
            1f + weightedSatShift * 1.15f
        } else {
            (1f + weightedSatShift).coerceIn(0f, 1f)
        }
        val newSat = (hslSat * satFactor).coerceIn(0f, 1f)
        val (outR, outG, outB) = hslToRgb255(newHue, newSat, l)
        return Triple(outR, outG, outB)
    }

    private fun angularHueDiffDeg(a: Float, b: Float): Float {
        val raw = abs(((a - b) % 360f + 540f) % 360f - 180f)
        return raw.coerceIn(0f, 180f)
    }

    private fun hslToRgb255(hDeg: Float, s: Float, l: Float): Triple<Float, Float, Float> {
        if (s <= 0.0001f) {
            val v = (l * 255f).coerceIn(0f, 255f)
            return Triple(v, v, v)
        }
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        val hk = ((hDeg % 360f) + 360f) % 360f / 360f
        val r = hueToChannel(p, q, hk + 1f / 3f) * 255f
        val g = hueToChannel(p, q, hk) * 255f
        val b = hueToChannel(p, q, hk - 1f / 3f) * 255f
        return Triple(r.coerceIn(0f, 255f), g.coerceIn(0f, 255f), b.coerceIn(0f, 255f))
    }

    private fun hueToChannel(p: Float, q: Float, tIn: Float): Float {
        var t = tIn
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 0.5f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }
}
