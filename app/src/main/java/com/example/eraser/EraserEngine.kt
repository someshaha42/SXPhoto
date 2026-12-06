package com.example.eraser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import com.example.data.LayerEffectsHelper
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class EraserMode(val label: String) {
    RESTORE("Restore"),
    ERASE("Erase")
}

data class EraserToolState(
    val layerId: String? = null,
    val mode: EraserMode = EraserMode.ERASE,
    val sizePx: Float = 59f,
    val opacityPct: Float = 100f,
    val hardnessPct: Float = 31f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val previewRevision: Int = 0,
    val isBgRemoveRefinement: Boolean = false,
    val bgSourceUri: String? = null,
    val returnToTabName: String = "NONE"
)

object EraserEngine {
    const val MASK_PAD_RATIO = LayerEffectsHelper.ERASE_MASK_PAD_RATIO

    fun computeScreenBrushDiameterPx(
        sizeSliderValue: Float,
        canvasMinDimPx: Float
    ): Float {
        val clampedSize = sizeSliderValue.coerceIn(1f, 150f)
        val safeMin = canvasMinDimPx.coerceAtLeast(120f)
        // Maps slider 1..150 smoothly to crisp fine precision (~4px) up to large wide eraser (~38% of canvas short side)
        val frac = 0.012f + (clampedSize / 150f) * 0.36f
        return (safeMin * frac).coerceAtLeast(4f)
    }

    fun createOpaqueMaskBitmap(width: Int, height: Int): Bitmap {
        return Bitmap.createBitmap(
            width.coerceIn(32, 2600),
            height.coerceIn(32, 2600),
            Bitmap.Config.ARGB_8888
        ).apply {
            eraseColor(Color.WHITE)
        }
    }

    fun createBlankCoverageBitmap(width: Int, height: Int): Bitmap {
        return Bitmap.createBitmap(
            width.coerceIn(32, 2600),
            height.coerceIn(32, 2600),
            Bitmap.Config.ARGB_8888
        ).apply {
            eraseColor(Color.TRANSPARENT)
        }
    }

    fun stampBrushCoverageSegment(
        coverageCanvas: Canvas,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        radiusPx: Float,
        hardnessPct: Float
    ) {
        val r = radiusPx.coerceAtLeast(1.5f)
        val hardStop = (hardnessPct.coerceIn(0f, 100f) / 100f * 0.96f).coerceIn(0.02f, 0.96f)
        val shader = RadialGradient(
            0f,
            0f,
            r,
            intArrayOf(
                Color.WHITE,
                Color.WHITE,
                Color.argb(0, 255, 255, 255)
            ),
            floatArrayOf(0f, hardStop, 1f),
            Shader.TileMode.CLAMP
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            style = Paint.Style.FILL
        }

        val dist = hypot(x1 - x0, y1 - y0)
        val step = max(1f, min(r * 0.22f, 6f))
        val steps = max(1, (dist / step).roundToInt())
        for (i in 0..steps) {
            val t = i.toFloat() / steps.toFloat()
            val cx = x0 + (x1 - x0) * t
            val cy = y0 + (y1 - y0) * t
            coverageCanvas.save()
            coverageCanvas.translate(cx, cy)
            coverageCanvas.drawCircle(0f, 0f, r, paint)
            coverageCanvas.restore()
        }
    }

    fun compositeStrokeOntoMask(
        targetMask: Bitmap,
        preStrokeBackup: Bitmap,
        coverageMask: Bitmap,
        mode: EraserMode,
        opacityPct: Float
    ) {
        if (targetMask.isRecycled || preStrokeBackup.isRecycled || coverageMask.isRecycled) return
        val c = Canvas(targetMask)
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        c.drawBitmap(preStrokeBackup, 0f, 0f, null)

        val alphaInt = ((opacityPct.coerceIn(1f, 100f) / 100f) * 255f).roundToInt().coerceIn(2, 255)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = alphaInt
            xfermode = PorterDuffXfermode(
                if (mode == EraserMode.ERASE) PorterDuff.Mode.DST_OUT else PorterDuff.Mode.SRC_OVER
            )
        }
        c.drawBitmap(coverageMask, 0f, 0f, strokePaint)
    }

    fun invertMaskAlpha(mask: Bitmap) {
        if (mask.isRecycled) return
        val w = mask.width
        val h = mask.height
        val pixels = IntArray(w * h)
        mask.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val a = 255 - ((pixels[i] ushr 24) and 0xFF)
            pixels[i] = (a shl 24) or 0x00FFFFFF
        }
        mask.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    fun isMaskAllOpaque(mask: Bitmap): Boolean {
        if (mask.isRecycled) return true
        val w = mask.width
        val h = mask.height
        val pixels = IntArray(w * h)
        mask.getPixels(pixels, 0, w, 0, 0, w, h)
        for (px in pixels) {
            if (((px ushr 24) and 0xFF) < 254) return false
        }
        return true
    }
}
