package com.example.data

import android.graphics.Camera
import android.graphics.Matrix
import com.example.model.Layer3DTransform
import kotlin.math.max
import kotlin.math.tan

object LayerTransformMatrix {

    fun computeLocalEffectMatrix(
        boxW: Float,
        boxH: Float,
        transform3D: Layer3DTransform
    ): Matrix {
        val w = boxW.coerceAtLeast(1f)
        val h = boxH.coerceAtLeast(1f)
        val matrix = Matrix()

        // 1. X / Y Skew around local center
        if (transform3D.skewXDeg != 0f || transform3D.skewYDeg != 0f) {
            val kx = tan(Math.toRadians(transform3D.skewXDeg.coerceIn(-75f, 75f).toDouble())).toFloat()
            val ky = tan(Math.toRadians(transform3D.skewYDeg.coerceIn(-75f, 75f).toDouble())).toFloat()
            matrix.postTranslate(-w / 2f, -h / 2f)
            matrix.postSkew(kx, ky)
            matrix.postTranslate(w / 2f, h / 2f)
        }

        // 2. 3D Perspective (Z depth + X/Y rotation) normalized to box size so preview == export
        if (transform3D.positionZ != 0f ||
            transform3D.rotationXDeg != 0f ||
            transform3D.rotationYDeg != 0f
        ) {
            val maxDim = max(w, h)
            val camDistPx = max(maxDim * 2.4f, 576f)
            val camZInches = -(camDistPx / 72f)
            val camera = Camera()
            camera.setLocation(0f, 0f, camZInches)

            val zShiftPx = -(transform3D.positionZ * (maxDim / 380f))
                .coerceIn(-camDistPx * 0.72f, camDistPx * 2.5f)
            camera.translate(0f, 0f, zShiftPx)
            if (transform3D.rotationXDeg != 0f) {
                camera.rotateX(transform3D.rotationXDeg)
            }
            if (transform3D.rotationYDeg != 0f) {
                camera.rotateY(transform3D.rotationYDeg)
            }

            val camMatrix = Matrix()
            camera.getMatrix(camMatrix)
            camMatrix.preTranslate(-w / 2f, -h / 2f)
            camMatrix.postTranslate(w / 2f, h / 2f)
            matrix.postConcat(camMatrix)
        }

        return matrix
    }

    fun buildBitmapDrawMatrix(
        bitmapWidth: Int,
        bitmapHeight: Int,
        boxW: Float,
        boxH: Float,
        transform3D: Layer3DTransform
    ): Matrix {
        val effect = computeLocalEffectMatrix(boxW, boxH, transform3D)
        val sx = boxW / bitmapWidth.coerceAtLeast(1).toFloat()
        val sy = boxH / bitmapHeight.coerceAtLeast(1).toFloat()
        effect.preScale(sx, sy)
        return effect
    }

    /**
     * Maps an oversized padded offscreen bitmap (of nominal boxW * padRatioX by boxH * padRatioY,
     * centered on the nominal box) through the same 3D effect matrix as buildBitmapDrawMatrix
     * so stretched vertices or child layers extending beyond nominal bounds are never clipped.
     */
    fun buildPaddedBitmapDrawMatrix(
        bitmapWidth: Int,
        bitmapHeight: Int,
        padRatioX: Float,
        padRatioY: Float,
        boxW: Float,
        boxH: Float,
        transform3D: Layer3DTransform
    ): Matrix {
        val w = boxW.coerceAtLeast(1f)
        val h = boxH.coerceAtLeast(1f)
        val prX = padRatioX.coerceAtLeast(1f)
        val prY = padRatioY.coerceAtLeast(1f)
        val effect = computeLocalEffectMatrix(w, h, transform3D)
        effect.preTranslate(-w * (prX - 1f) * 0.5f, -h * (prY - 1f) * 0.5f)
        val sx = (w * prX) / bitmapWidth.coerceAtLeast(1).toFloat()
        val sy = (h * prY) / bitmapHeight.coerceAtLeast(1).toFloat()
        effect.preScale(sx, sy)
        return effect
    }

    fun mapCornerPoints(
        boxW: Float,
        boxH: Float,
        transform3D: Layer3DTransform
    ): FloatArray {
        return mapQuadForRect(
            left = 0f,
            top = 0f,
            right = boxW,
            bottom = boxH,
            boxW = boxW,
            boxH = boxH,
            transform3D = transform3D
        )
    }

    fun mapQuadForRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        boxW: Float,
        boxH: Float,
        transform3D: Layer3DTransform
    ): FloatArray {
        val w = boxW.coerceAtLeast(1f)
        val h = boxH.coerceAtLeast(1f)
        val pts = floatArrayOf(
            left, top,
            right, top,
            right, bottom,
            left, bottom
        )
        val m = computeLocalEffectMatrix(w, h, transform3D)
        m.mapPoints(pts)
        return pts
    }

    fun mapPoints(
        boxW: Float,
        boxH: Float,
        transform3D: Layer3DTransform,
        pts: FloatArray
    ): FloatArray {
        val out = pts.copyOf()
        val m = computeLocalEffectMatrix(boxW.coerceAtLeast(1f), boxH.coerceAtLeast(1f), transform3D)
        m.mapPoints(out)
        return out
    }

    fun mapPath(
        source: android.graphics.Path,
        boxW: Float,
        boxH: Float,
        transform3D: Layer3DTransform
    ): android.graphics.Path {
        val out = android.graphics.Path(source)
        val m = computeLocalEffectMatrix(boxW.coerceAtLeast(1f), boxH.coerceAtLeast(1f), transform3D)
        out.transform(m)
        return out
    }

    data class LocalBounds(
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float
    ) {
        val width: Float get() = (maxX - minX).coerceAtLeast(1f)
        val height: Float get() = (maxY - minY).coerceAtLeast(1f)
    }

    fun computeQuadBoundingBox(
        quadPts: FloatArray,
        paddingPx: Float = 0f
    ): LocalBounds {
        var minX = quadPts[0]
        var maxX = quadPts[0]
        var minY = quadPts[1]
        var maxY = quadPts[1]
        for (i in 1 until 4) {
            val x = quadPts[i * 2]
            val y = quadPts[i * 2 + 1]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        return LocalBounds(
            minX = minX - paddingPx,
            minY = minY - paddingPx,
            maxX = maxX + paddingPx,
            maxY = maxY + paddingPx
        )
    }

    fun computeMeshBoundingBox(
        boxW: Float,
        boxH: Float,
        transform3D: Layer3DTransform,
        paddingPx: Float = 0f
    ): LocalBounds {
        val q = mapCornerPoints(boxW, boxH, transform3D)
        return computeQuadBoundingBox(q, paddingPx)
    }
}
