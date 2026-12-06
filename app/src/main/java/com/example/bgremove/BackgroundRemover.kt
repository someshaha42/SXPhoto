package com.example.bgremove

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

data class MattePrediction(
    val alpha: FloatArray,
    val width: Int,
    val height: Int
)

interface BackgroundRemover {
    suspend fun predictForegroundMatte(sourceBitmap: Bitmap, model: OnnxModelMetadata): MattePrediction
}

object MatteCompositor {

    fun computeAlignedDimensions(width: Int, height: Int, maxEdge: Int = 512): Pair<Int, Int> {
        val maxSide = maxOf(width, height).coerceAtLeast(1)
        val scale = maxEdge.toFloat() / maxSide
        val scaledW = (width * scale).roundToInt()
        val scaledH = (height * scale).roundToInt()
        val targetW = ((scaledW + 16) / 32).coerceAtLeast(1) * 32
        val targetH = ((scaledH + 16) / 32).coerceAtLeast(1) * 32
        return Pair(targetW, targetH)
    }

    fun normalizeMatte(raw: FloatArray, width: Int, height: Int, minMaxNormalize: Boolean): FloatArray {
        val count = (width * height).coerceAtMost(raw.size)
        val out = FloatArray(count)
        if (!minMaxNormalize) {
            for (i in 0 until count) {
                val v = raw[i]
                out[i] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
            }
            return out
        }

        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            val v = raw[i]
            if (v.isFinite()) {
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
        }
        val range = maxV - minV
        if (!minV.isFinite() || !maxV.isFinite() || range <= 1e-4f) {
            for (i in 0 until count) {
                val v = raw[i]
                out[i] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
            }
            return out
        }
        for (i in 0 until count) {
            val v = raw[i]
            out[i] = if (v.isFinite()) ((v - minV) / range).coerceIn(0f, 1f) else 0f
        }
        return out
    }

    /**
     * Applies a low/inference-resolution [matte] onto [original] at full original pixel dimensions
     * using bilinear interpolation, preserving exact RGB colors, resolution, and soft hair/edge alpha.
     */
    fun applySoftAlphaMaskToOriginal(original: Bitmap, matte: MattePrediction): Bitmap {
        val origW = original.width.coerceAtLeast(1)
        val origH = original.height.coerceAtLeast(1)
        val matteW = matte.width.coerceAtLeast(1)
        val matteH = matte.height.coerceAtLeast(1)
        val alphaData = matte.alpha

        val result = Bitmap.createBitmap(origW, origH, Bitmap.Config.ARGB_8888)
        val rowPixels = IntArray(origW)
        val scaleX = matteW.toFloat() / origW.toFloat()
        val scaleY = matteH.toFloat() / origH.toFloat()

        val x0Arr = IntArray(origW)
        val x1Arr = IntArray(origW)
        val wxArr = FloatArray(origW)
        for (x in 0 until origW) {
            val sx = ((x + 0.5f) * scaleX - 0.5f).coerceIn(0f, (matteW - 1).toFloat())
            val x0 = floor(sx).toInt().coerceIn(0, matteW - 1)
            val x1 = ceil(sx).toInt().coerceIn(0, matteW - 1)
            x0Arr[x] = x0
            x1Arr[x] = x1
            wxArr[x] = sx - x0
        }

        for (y in 0 until origH) {
            original.getPixels(rowPixels, 0, origW, 0, y, origW, 1)
            val sy = ((y + 0.5f) * scaleY - 0.5f).coerceIn(0f, (matteH - 1).toFloat())
            val y0 = floor(sy).toInt().coerceIn(0, matteH - 1)
            val y1 = ceil(sy).toInt().coerceIn(0, matteH - 1)
            val wy = sy - y0
            val oneMinusWy = 1f - wy
            val rowOff0 = y0 * matteW
            val rowOff1 = y1 * matteW

            for (x in 0 until origW) {
                val p = rowPixels[x]
                val origA = (p ushr 24) and 0xFF
                if (origA == 0) {
                    rowPixels[x] = 0
                    continue
                }
                val x0 = x0Arr[x]
                val x1 = x1Arr[x]
                val wx = wxArr[x]
                val oneMinusWx = 1f - wx

                val a00 = alphaData[rowOff0 + x0]
                val a10 = alphaData[rowOff0 + x1]
                val a01 = alphaData[rowOff1 + x0]
                val a11 = alphaData[rowOff1 + x1]

                val top = a00 * oneMinusWx + a10 * wx
                val bottom = a01 * oneMinusWx + a11 * wx
                val matteAlpha = (top * oneMinusWy + bottom * wy).coerceIn(0f, 1f)

                val outA = (origA * matteAlpha).roundToInt().coerceIn(0, 255)
                rowPixels[x] = if (outA <= 1) {
                    0
                } else {
                    (outA shl 24) or (p and 0x00FFFFFF)
                }
            }
            result.setPixels(rowPixels, 0, origW, 0, y, origW, 1)
        }
        return result
    }

    /**
     * Bilinearly resamples a matte alpha array to [targetW] x [targetH] before RGB guided refinement.
     */
    fun upsampleAlphaMask(
        alpha: FloatArray,
        srcW: Int,
        srcH: Int,
        targetW: Int,
        targetH: Int
    ): FloatArray {
        if (srcW == targetW && srcH == targetH && alpha.size >= targetW * targetH) {
            return alpha.copyOf(targetW * targetH)
        }
        val out = FloatArray(targetW * targetH)
        for (y in 0 until targetH) {
            val ny = (y + 0.5f) / targetH.toFloat()
            val rowOff = y * targetW
            for (x in 0 until targetW) {
                val nx = (x + 0.5f) / targetW.toFloat()
                out[rowOff + x] = sampleBilinearNormalized(alpha, srcW, srcH, nx, ny).coerceIn(0f, 1f)
            }
        }
        return out
    }

    /**
     * Fast 3-channel RGB Joint Guided Filter (O(N) separable sliding box filter)
     * that aligns soft/half-cut ONNX matte boundaries directly onto real RGB image edges.
     */
    fun refineMatteWithImageGuidance(
        sourceBitmap: Bitmap,
        alpha: FloatArray,
        width: Int,
        height: Int,
        radius: Int = 4,
        eps: Float = 0.0022f
    ): FloatArray {
        val count = width * height
        if (count <= 0 || alpha.size < count || width < 8 || height < 8) return alpha

        val guideBmp = if (sourceBitmap.width == width && sourceBitmap.height == height) {
            sourceBitmap
        } else {
            Bitmap.createScaledBitmap(sourceBitmap, width, height, true)
        }
        val pixels = IntArray(count)
        try {
            guideBmp.getPixels(pixels, 0, width, 0, 0, width, height)
        } finally {
            if (guideBmp !== sourceBitmap && !guideBmp.isRecycled) guideBmp.recycle()
        }

        val rCh = FloatArray(count)
        val gCh = FloatArray(count)
        val bCh = FloatArray(count)
        for (i in 0 until count) {
            val p = pixels[i]
            rCh[i] = ((p ushr 16) and 0xFF) / 255f
            gCh[i] = ((p ushr 8) and 0xFF) / 255f
            bCh[i] = (p and 0xFF) / 255f
        }

        val tmp = FloatArray(count)
        val nBox = boxFilterFloat(FloatArray(count) { 1f }, width, height, radius, tmp)
        val meanR = boxFilterFloat(rCh, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val meanG = boxFilterFloat(gCh, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val meanB = boxFilterFloat(bCh, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val meanP = boxFilterFloat(alpha, width, height, radius, tmp).also { divideInPlace(it, nBox) }

        val prod = FloatArray(count)
        val meanRP = boxFilterProduct(rCh, alpha, prod, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val meanGP = boxFilterProduct(gCh, alpha, prod, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val meanBP = boxFilterProduct(bCh, alpha, prod, width, height, radius, tmp).also { divideInPlace(it, nBox) }

        val varRR = boxFilterProduct(rCh, rCh, prod, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val varRG = boxFilterProduct(rCh, gCh, prod, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val varRB = boxFilterProduct(rCh, bCh, prod, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val varGG = boxFilterProduct(gCh, gCh, prod, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val varGB = boxFilterProduct(gCh, bCh, prod, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val varBB = boxFilterProduct(bCh, bCh, prod, width, height, radius, tmp).also { divideInPlace(it, nBox) }

        val aR = FloatArray(count)
        val aG = FloatArray(count)
        val aB = FloatArray(count)
        val bArr = FloatArray(count)

        for (i in 0 until count) {
            val mr = meanR[i]
            val mg = meanG[i]
            val mb = meanB[i]
            val mp = meanP[i]

            val c00 = varRR[i] - mr * mr + eps
            val c01 = varRG[i] - mr * mg
            val c02 = varRB[i] - mr * mb
            val c11 = varGG[i] - mg * mg + eps
            val c12 = varGB[i] - mg * mb
            val c22 = varBB[i] - mb * mb + eps

            val covR = meanRP[i] - mr * mp
            val covG = meanGP[i] - mg * mp
            val covB = meanBP[i] - mb * mp

            val cof00 = c11 * c22 - c12 * c12
            val cof01 = c02 * c12 - c01 * c22
            val cof02 = c01 * c12 - c02 * c11
            val cof11 = c00 * c22 - c02 * c02
            val cof12 = c02 * c01 - c00 * c12
            val cof22 = c00 * c11 - c01 * c01

            val det = c00 * cof00 + c01 * cof01 + c02 * cof02
            if (det > 1e-10f) {
                val invDet = 1f / det
                val ar = ((cof00 * covR + cof01 * covG + cof02 * covB) * invDet).coerceIn(-4f, 4f)
                val ag = ((cof01 * covR + cof11 * covG + cof12 * covB) * invDet).coerceIn(-4f, 4f)
                val ab = ((cof02 * covR + cof12 * covG + cof22 * covB) * invDet).coerceIn(-4f, 4f)
                aR[i] = ar
                aG[i] = ag
                aB[i] = ab
                bArr[i] = mp - ar * mr - ag * mg - ab * mb
            } else {
                bArr[i] = mp
            }
        }

        val meanAR = boxFilterFloat(aR, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val meanAG = boxFilterFloat(aG, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val meanAB = boxFilterFloat(aB, width, height, radius, tmp).also { divideInPlace(it, nBox) }
        val meanBOut = boxFilterFloat(bArr, width, height, radius, tmp).also { divideInPlace(it, nBox) }

        val refined = FloatArray(count)
        for (i in 0 until count) {
            val guided = (meanAR[i] * rCh[i] + meanAG[i] * gCh[i] + meanAB[i] * bCh[i] + meanBOut[i]).coerceIn(0f, 1f)
            val mixed = (guided * 0.82f + alpha[i] * 0.18f).coerceIn(0f, 1f)
            refined[i] = when {
                mixed <= 0.045f -> 0f
                mixed >= 0.955f -> 1f
                else -> mixed
            }
        }
        return refined
    }

    /**
     * Full-resolution matte application with foreground edge color decontamination
     * to remove residual background color halos around transition boundaries.
     */
    fun applyRefinedAlphaMaskToOriginal(original: Bitmap, matte: MattePrediction): Bitmap {
        val composited = applySoftAlphaMaskToOriginal(original, matte)
        val w = composited.width
        val h = composited.height
        if (w < 4 || h < 4) return composited

        val pixels = IntArray(w * h)
        composited.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = pixels.copyOf()

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val p = pixels[idx]
                val a = (p ushr 24) and 0xFF
                if (a !in 8..224) continue

                var sumR = 0
                var sumG = 0
                var sumB = 0
                var fgWeight = 0
                for (dy in -1..1) {
                    val nr = (y + dy) * w
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val np = pixels[nr + x + dx]
                        val na = (np ushr 24) and 0xFF
                        if (na >= 225) {
                            sumR += (np ushr 16) and 0xFF
                            sumG += (np ushr 8) and 0xFF
                            sumB += np and 0xFF
                            fgWeight++
                        }
                    }
                }
                if (fgWeight > 0) {
                    val fgR = sumR.toFloat() / fgWeight
                    val fgG = sumG.toFloat() / fgWeight
                    val fgB = sumB.toFloat() / fgWeight
                    val origR = ((p ushr 16) and 0xFF).toFloat()
                    val origG = ((p ushr 8) and 0xFF).toFloat()
                    val origB = (p and 0xFF).toFloat()
                    val t = ((225f - a) / 217f * 0.58f).coerceIn(0f, 0.58f)
                    val nr = (origR * (1f - t) + fgR * t).roundToInt().coerceIn(0, 255)
                    val ng = (origG * (1f - t) + fgG * t).roundToInt().coerceIn(0, 255)
                    val nb = (origB * (1f - t) + fgB * t).roundToInt().coerceIn(0, 255)
                    out[idx] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
                }
            }
        }
        composited.setPixels(out, 0, w, 0, 0, w, h)
        return composited
    }

    private fun sampleBilinearNormalized(data: FloatArray, w: Int, h: Int, nx: Float, ny: Float): Float {
        if (data.isEmpty() || w <= 0 || h <= 0) return 0f
        val fx = (nx * (w - 1)).coerceIn(0f, (w - 1).toFloat())
        val fy = (ny * (h - 1)).coerceIn(0f, (h - 1).toFloat())
        val x0 = floor(fx).toInt().coerceIn(0, w - 1)
        val x1 = ceil(fx).toInt().coerceIn(0, w - 1)
        val y0 = floor(fy).toInt().coerceIn(0, h - 1)
        val y1 = ceil(fy).toInt().coerceIn(0, h - 1)
        val wx = fx - x0
        val wy = fy - y0
        val r0 = y0 * w
        val r1 = y1 * w
        val a00 = data[r0 + x0]
        val a10 = data[r0 + x1]
        val a01 = data[r1 + x0]
        val a11 = data[r1 + x1]
        val top = a00 * (1f - wx) + a10 * wx
        val bot = a01 * (1f - wx) + a11 * wx
        return top * (1f - wy) + bot * wy
    }

    private fun boxFilterProduct(
        a: FloatArray,
        b: FloatArray,
        scratchProd: FloatArray,
        w: Int,
        h: Int,
        radius: Int,
        scratchTmp: FloatArray
    ): FloatArray {
        val n = w * h
        for (i in 0 until n) scratchProd[i] = a[i] * b[i]
        return boxFilterFloat(scratchProd, w, height = h, radius = radius, scratchTmp = scratchTmp)
    }

    private fun boxFilterFloat(
        src: FloatArray,
        w: Int,
        height: Int,
        radius: Int,
        scratchTmp: FloatArray
    ): FloatArray {
        val dst = FloatArray(w * height)
        for (y in 0 until height) {
            val row = y * w
            var acc = 0f
            for (x in 0..minOf(radius, w - 1)) {
                acc += src[row + x]
            }
            for (x in 0 until w) {
                scratchTmp[row + x] = acc
                val addIdx = x + radius + 1
                if (addIdx < w) acc += src[row + addIdx]
                val remIdx = x - radius
                if (remIdx >= 0) acc -= src[row + remIdx]
            }
        }
        for (x in 0 until w) {
            var acc = 0f
            for (y in 0..minOf(radius, height - 1)) {
                acc += scratchTmp[y * w + x]
            }
            for (y in 0 until height) {
                dst[y * w + x] = acc
                val addY = y + radius + 1
                if (addY < height) acc += scratchTmp[addY * w + x]
                val remY = y - radius
                if (remY >= 0) acc -= scratchTmp[remY * w + x]
            }
        }
        return dst
    }

    private fun divideInPlace(arr: FloatArray, denom: FloatArray) {
        for (i in arr.indices) {
            val d = denom[i]
            if (d > 1e-6f) arr[i] /= d
        }
    }
}
