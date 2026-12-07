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
        require(!original.isRecycled && original.width > 0 && original.height > 0) {
            "Source bitmap is invalid or recycled."
        }
        val origW = original.width.coerceAtLeast(1)
        val origH = original.height.coerceAtLeast(1)
        val matteW = matte.width.coerceAtLeast(1)
        val matteH = matte.height.coerceAtLeast(1)
        val alphaData = matte.alpha
        require(alphaData.isNotEmpty()) { "Foreground matte is empty." }

        // Hardware bitmaps (API 26+) cannot be accessed via getPixels directly; copy once to software ARGB_8888.
        var tempSwBitmap: Bitmap? = null
        val readableSource = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            original.config == Bitmap.Config.HARDWARE
        ) {
            (original.copy(Bitmap.Config.ARGB_8888, false)
                ?: error("Unable to convert hardware bitmap to software ARGB_8888."))
                .also { tempSwBitmap = it }
        } else {
            original
        }

        val result = Bitmap.createBitmap(origW, origH, Bitmap.Config.ARGB_8888).apply {
            setHasAlpha(true)
        }
        try {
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
                readableSource.getPixels(rowPixels, 0, origW, 0, y, origW, 1)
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

                    val idx00 = (rowOff0 + x0).coerceIn(0, alphaData.lastIndex)
                    val idx10 = (rowOff0 + x1).coerceIn(0, alphaData.lastIndex)
                    val idx01 = (rowOff1 + x0).coerceIn(0, alphaData.lastIndex)
                    val idx11 = (rowOff1 + x1).coerceIn(0, alphaData.lastIndex)

                    val a00 = alphaData[idx00]
                    val a10 = alphaData[idx10]
                    val a01 = alphaData[idx01]
                    val a11 = alphaData[idx11]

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
        } catch (t: Throwable) {
            if (!result.isRecycled) result.recycle()
            throw t
        } finally {
            tempSwBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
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
     * Fast 3-channel RGB Joint Guided Filter (O(N) separable sliding box filter with pooled
     * in-place scratch buffers) that aligns soft/half-cut ONNX matte boundaries onto RGB edges.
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
        if (sourceBitmap.isRecycled || count <= 0 || alpha.size < count || width < 8 || height < 8) return alpha

        val pixels = IntArray(count)
        if (sourceBitmap.width == width && sourceBitmap.height == height &&
            sourceBitmap.config == Bitmap.Config.ARGB_8888
        ) {
            sourceBitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        } else {
            val guideBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = android.graphics.Canvas(guideBmp)
                guideBmp.eraseColor(Color.WHITE)
                canvas.drawBitmap(
                    sourceBitmap,
                    null,
                    android.graphics.Rect(0, 0, width, height),
                    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
                )
                guideBmp.getPixels(pixels, 0, width, 0, 0, width, height)
            } finally {
                if (!guideBmp.isRecycled) guideBmp.recycle()
            }
        }

        val rCh = FloatArray(count)
        val gCh = FloatArray(count)
        val bCh = FloatArray(count)
        val inv255 = 1f / 255f
        for (i in 0 until count) {
            val p = pixels[i]
            rCh[i] = ((p ushr 16) and 0xFF) * inv255
            gCh[i] = ((p ushr 8) and 0xFF) * inv255
            bCh[i] = (p and 0xFF) * inv255
        }

        val tmp = FloatArray(count)
        val prod = FloatArray(count)
        val nBox = FloatArray(count)
        prod.fill(1f)
        boxFilterFloat(prod, width, height, radius, tmp, nBox)

        val meanR = boxFilterFloat(rCh, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }
        val meanG = boxFilterFloat(gCh, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }
        val meanB = boxFilterFloat(bCh, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }
        val meanP = boxFilterFloat(alpha, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }

        val meanRP = boxFilterProduct(rCh, alpha, prod, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }
        val meanGP = boxFilterProduct(gCh, alpha, prod, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }
        val meanBP = boxFilterProduct(bCh, alpha, prod, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }

        val varRR = boxFilterProduct(rCh, rCh, prod, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }
        val varRG = boxFilterProduct(rCh, gCh, prod, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }
        val varRB = boxFilterProduct(rCh, bCh, prod, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }
        val varGG = boxFilterProduct(gCh, gCh, prod, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }
        val varGB = boxFilterProduct(gCh, bCh, prod, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }
        val varBB = boxFilterProduct(bCh, bCh, prod, width, height, radius, tmp, FloatArray(count)).also { divideInPlace(it, nBox) }

        // Reuse already-allocated buffers for regression coefficients (eliminates 4 full-size allocations)
        val aR = varRR
        val aG = varRG
        val aB = varRB
        val bArr = varGG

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
                aR[i] = 0f
                aG[i] = 0f
                aB[i] = 0f
                bArr[i] = mp
            }
        }

        // In-place separable box filters into aR, aG, aB, bArr (safe because horizontal writes tmp first)
        boxFilterFloat(aR, width, height, radius, tmp, aR)
        divideInPlace(aR, nBox)
        boxFilterFloat(aG, width, height, radius, tmp, aG)
        divideInPlace(aG, nBox)
        boxFilterFloat(aB, width, height, radius, tmp, aB)
        divideInPlace(aB, nBox)
        boxFilterFloat(bArr, width, height, radius, tmp, bArr)
        divideInPlace(bArr, nBox)

        // Reuse meanP as the final output array (all references to meanP are dead above)
        for (i in 0 until count) {
            val guided = (aR[i] * rCh[i] + aG[i] * gCh[i] + aB[i] * bCh[i] + bArr[i]).coerceIn(0f, 1f)
            val mixed = (guided * 0.82f + alpha[i] * 0.18f).coerceIn(0f, 1f)
            meanP[i] = when {
                mixed <= 0.045f -> 0f
                mixed >= 0.955f -> 1f
                else -> mixed
            }
        }
        return meanP
    }

    /**
     * Full-resolution matte application with foreground edge color decontamination using a
     * rolling 3-row scanline buffer (O(width) memory instead of allocating two full-resolution IntArrays).
     */
    fun applyRefinedAlphaMaskToOriginal(original: Bitmap, matte: MattePrediction): Bitmap {
        val composited = applySoftAlphaMaskToOriginal(original, matte)
        val w = composited.width
        val h = composited.height
        if (w < 4 || h < 4) return composited

        var prevRow = IntArray(w)
        var currRow = IntArray(w)
        var nextRow = IntArray(w)
        val outRow = IntArray(w)

        composited.getPixels(prevRow, 0, w, 0, 0, w, 1)
        composited.getPixels(currRow, 0, w, 0, 1, w, 1)

        for (y in 1 until h - 1) {
            composited.getPixels(nextRow, 0, w, 0, y + 1, w, 1)
            outRow[0] = currRow[0]
            outRow[w - 1] = currRow[w - 1]
            var rowModified = false

            for (x in 1 until w - 1) {
                val p = currRow[x]
                val a = (p ushr 24) and 0xFF
                if (a !in 8..224) {
                    outRow[x] = p
                    continue
                }

                var sumR = 0
                var sumG = 0
                var sumB = 0
                var fgWeight = 0

                // Top neighbors (prevRow)
                for (dx in -1..1) {
                    val np = prevRow[x + dx]
                    if (((np ushr 24) and 0xFF) >= 225) {
                        sumR += (np ushr 16) and 0xFF
                        sumG += (np ushr 8) and 0xFF
                        sumB += np and 0xFF
                        fgWeight++
                    }
                }
                // Left/Right neighbors (currRow)
                val lp = currRow[x - 1]
                if (((lp ushr 24) and 0xFF) >= 225) {
                    sumR += (lp ushr 16) and 0xFF
                    sumG += (lp ushr 8) and 0xFF
                    sumB += lp and 0xFF
                    fgWeight++
                }
                val rp = currRow[x + 1]
                if (((rp ushr 24) and 0xFF) >= 225) {
                    sumR += (rp ushr 16) and 0xFF
                    sumG += (rp ushr 8) and 0xFF
                    sumB += rp and 0xFF
                    fgWeight++
                }
                // Bottom neighbors (nextRow)
                for (dx in -1..1) {
                    val np = nextRow[x + dx]
                    if (((np ushr 24) and 0xFF) >= 225) {
                        sumR += (np ushr 16) and 0xFF
                        sumG += (np ushr 8) and 0xFF
                        sumB += np and 0xFF
                        fgWeight++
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
                    outRow[x] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
                    rowModified = true
                } else {
                    outRow[x] = p
                }
            }

            if (rowModified) {
                composited.setPixels(outRow, 0, w, 0, y, w, 1)
            }
            val recycledRow = prevRow
            prevRow = currRow
            currRow = nextRow
            nextRow = recycledRow
        }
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
        scratchTmp: FloatArray,
        dst: FloatArray
    ): FloatArray {
        val n = w * h
        for (i in 0 until n) scratchProd[i] = a[i] * b[i]
        return boxFilterFloat(scratchProd, w, height = h, radius = radius, scratchTmp = scratchTmp, dst = dst)
    }

    private fun boxFilterFloat(
        src: FloatArray,
        w: Int,
        height: Int,
        radius: Int,
        scratchTmp: FloatArray,
        dst: FloatArray
    ): FloatArray {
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
