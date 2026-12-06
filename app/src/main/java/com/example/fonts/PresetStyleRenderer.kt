package com.example.fonts

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.DiscretePathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.model.TextStylePreset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared Canvas renderer for all 64 Filter -> Preset typography & visual styles.
 * Used identically for:
 * 1) Live preview & exported PNG/JPG rendering in FontRenderEngine
 * 2) Live 2-column Preset card previews inside FilterToolPanel
 */
object PresetStyleRenderer {

    private var cachedHalftoneShader: BitmapShader? = null
    private var cachedMarbledShader: BitmapShader? = null
    private var cachedStaticShader: BitmapShader? = null

    fun measureExtraPadPx(preset: TextStylePreset, scaleRatio: Float): Float {
        val s = scaleRatio.coerceAtLeast(0.25f)
        return when (preset) {
            TextStylePreset.NONE -> 0f
            TextStylePreset.GLOW,
            TextStylePreset.DREAMY,
            TextStylePreset.AURA,
            TextStylePreset.RADIATE,
            TextStylePreset.BLAZE,
            TextStylePreset.NEON,
            TextStylePreset.DIGITAL,
            TextStylePreset.HALO,
            TextStylePreset.SPARKLE,
            TextStylePreset.TWINKLE -> 26f * s
            TextStylePreset.ARCH,
            TextStylePreset.WAVE,
            TextStylePreset.WHIRL,
            TextStylePreset.FISHEYE -> 22f * s
            TextStylePreset.BLOCK_OFFSET,
            TextStylePreset.OFFSET_3D,
            TextStylePreset.KNOCKOUT_3D,
            TextStylePreset.CHROMATIC,
            TextStylePreset.TV_GLITCH,
            TextStylePreset.BLACK_OFFSET,
            TextStylePreset.HARD_SHADOW,
            TextStylePreset.SOFT_SHADOW,
            TextStylePreset.COLOR_OFFSET -> 16f * s
            TextStylePreset.LIGHTSPEED,
            TextStylePreset.ANGLE,
            TextStylePreset.TILT -> 16f * s
            else -> 10f * s
        }
    }

    fun drawPresetCardPreview(
        canvas: Canvas,
        width: Float,
        height: Float,
        preset: TextStylePreset,
        baseTypeface: Typeface
    ) {
        if (width < 4f || height < 4f) return
        val label = preset.label
        val len = label.length
        val fontSizePx = when {
            len >= 13 -> min(width * 0.132f, 36f)
            len >= 10 -> min(width * 0.148f, 38f)
            else -> min(width * 0.168f, 42f)
        }.coerceAtLeast(18f)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            typeface = baseTypeface
            textSize = fontSizePx
            isFakeBoldText = preset != TextStylePreset.NONE &&
                preset != TextStylePreset.TRANSPARENT &&
                preset != TextStylePreset.KNOCKOUT &&
                preset != TextStylePreset.RETRO
            color = when (preset) {
                TextStylePreset.NONE -> Color.parseColor("#8D929C")
                else -> Color.WHITE
            }
            if (preset == TextStylePreset.ANGLE || preset == TextStylePreset.LIGHTSPEED) {
                textSkewX = -0.24f
            } else if (preset == TextStylePreset.TILT) {
                textSkewX = -0.14f
            }
        }

        val layoutW = (width * 0.90f).roundToInt().coerceAtLeast(24)
        val previewText = if (preset == TextStylePreset.CUBE) "cUbe" else label
        val staticLayout = StaticLayout.Builder
            .obtain(previewText, 0, previewText.length, paint, layoutW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

        canvas.save()
        canvas.translate(width * 0.5f - layoutW * 0.5f, height * 0.5f - staticLayout.height * 0.5f)
        drawStyledTextInternal(
            canvas = canvas,
            rawText = previewText,
            styledText = previewText,
            basePaint = paint,
            layoutWidth = layoutW,
            alignment = Layout.Alignment.ALIGN_CENTER,
            fontSizePx = fontSizePx,
            layerAlpha = 255,
            preset = preset,
            staticLayout = staticLayout
        )
        canvas.restore()
    }

    fun drawStyledText(
        canvas: Canvas,
        rawText: String,
        styledText: CharSequence,
        basePaint: TextPaint,
        layoutWidth: Int,
        alignment: Layout.Alignment,
        fontSizePx: Float,
        layerAlpha: Int,
        preset: TextStylePreset,
        lineSpacingMultiplier: Float = 1.0f
    ) {
        val safeLineMult = lineSpacingMultiplier.coerceAtLeast(0.95f)
        val staticLayout = StaticLayout.Builder
            .obtain(styledText, 0, styledText.length, basePaint, layoutWidth)
            .setAlignment(alignment)
            .setLineSpacing(0f, safeLineMult)
            .setIncludePad(false)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()

        drawStyledTextInternal(
            canvas = canvas,
            rawText = rawText,
            styledText = styledText,
            basePaint = basePaint,
            layoutWidth = layoutWidth,
            alignment = alignment,
            fontSizePx = fontSizePx,
            layerAlpha = layerAlpha,
            preset = preset,
            staticLayout = staticLayout
        )
    }

    private fun drawStyledTextInternal(
        canvas: Canvas,
        rawText: String,
        styledText: CharSequence,
        basePaint: TextPaint,
        layoutWidth: Int,
        alignment: Layout.Alignment,
        fontSizePx: Float,
        layerAlpha: Int,
        preset: TextStylePreset,
        staticLayout: StaticLayout
    ) {
        val s = (fontSizePx / 36f).coerceAtLeast(0.35f)
        val textH = staticLayout.height.toFloat().coerceAtLeast(fontSizePx)
        val textW = ((0 until staticLayout.lineCount).maxOfOrNull { staticLayout.getLineWidth(it) } ?: fontSizePx)
            .coerceAtLeast(16f)
        val cx = layoutWidth * 0.5f
        val cy = textH * 0.5f

        when (preset) {
            TextStylePreset.NONE -> {
                staticLayout.draw(canvas)
            }

            // ---------- SHADOWS & OFFSETS ----------
            TextStylePreset.HARD_SHADOW -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 4.5f * s, 5.5f * s, Color.BLACK, (layerAlpha * 0.92f).roundToInt())
                staticLayout.draw(canvas)
            }

            TextStylePreset.SOFT_SHADOW -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 3.5f * s, 5.5f * s, 7f * s, Color.BLACK, (layerAlpha * 0.85f).roundToInt())
                staticLayout.draw(canvas)
            }

            TextStylePreset.BLACK_OFFSET -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 5f * s, 5f * s, Color.BLACK, layerAlpha)
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.BLACK, 2.2f * s, layerAlpha)
                staticLayout.draw(canvas)
            }

            TextStylePreset.BLOCK_OFFSET -> {
                val steps = 6
                for (i in steps downTo 1) {
                    val d = i * 1.15f * s
                    drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, d, d, Color.BLACK, layerAlpha)
                }
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.BLACK, 4.2f * s, layerAlpha)
                staticLayout.draw(canvas)
            }

            TextStylePreset.OFFSET_3D -> {
                val steps = 5
                for (i in steps downTo 1) {
                    val d = i * 1.1f * s
                    val shade = Color.rgb(32 + (steps - i) * 14, 34 + (steps - i) * 14, 40 + (steps - i) * 14)
                    drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, d, d * 1.1f, shade, layerAlpha)
                }
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.parseColor("#181A1F"), 2.4f * s, layerAlpha)
                staticLayout.draw(canvas)
            }

            TextStylePreset.COLOR_OFFSET -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, -3.5f * s, -2.5f * s, Color.parseColor("#B533FF"), (layerAlpha * 0.9f).roundToInt())
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 3.5f * s, 2.5f * s, Color.parseColor("#6A33FF"), (layerAlpha * 0.78f).roundToInt())
                staticLayout.draw(canvas)
            }

            TextStylePreset.CHROMATIC -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, -5.5f * s, 0f, 3.2f * s, Color.parseColor("#FF5722"), (layerAlpha * 0.92f).roundToInt())
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 5.5f * s, 0f, 3.2f * s, Color.parseColor("#00E5FF"), (layerAlpha * 0.92f).roundToInt())
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, -2.5f * s, 0f, 1.5f * s, Color.parseColor("#FF8A65"), (layerAlpha * 0.85f).roundToInt())
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 2.5f * s, 0f, 1.5f * s, Color.parseColor("#40C4FF"), (layerAlpha * 0.85f).roundToInt())
                staticLayout.draw(canvas)
            }

            // ---------- GLOWS, HALOS & BLOOMS ----------
            TextStylePreset.DIGITAL -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 12f * s, Color.parseColor("#3B82F6"), (layerAlpha * 0.85f).roundToInt(), strokeExpandPx = 3f * s)
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 5f * s, Color.parseColor("#60A5FA"), layerAlpha)
                staticLayout.draw(canvas)
            }

            TextStylePreset.NEON -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 14f * s, Color.parseColor("#D8F3FF"), (layerAlpha * 0.85f).roundToInt(), strokeExpandPx = 4f * s)
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 6f * s, Color.WHITE, layerAlpha)
                staticLayout.draw(canvas)
            }

            TextStylePreset.GLOW -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 15f * s, Color.WHITE, (layerAlpha * 0.78f).roundToInt(), strokeExpandPx = 3f * s)
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 6f * s, Color.WHITE, (layerAlpha * 0.95f).roundToInt())
                staticLayout.draw(canvas)
            }

            TextStylePreset.AURA -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 11f * s, Color.WHITE, layerAlpha, strokeExpandPx = 5.5f * s)
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 4.5f * s, Color.WHITE, layerAlpha, strokeExpandPx = 2f * s)
                val darkPaint = TextPaint(basePaint).apply {
                    color = Color.parseColor("#181A20")
                    alpha = layerAlpha
                }
                buildLayout(styledText, darkPaint, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.RADIATE -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 11f * s, Color.WHITE, (layerAlpha * 0.7f).roundToInt(), strokeExpandPx = 2.5f * s)
                val silverPaint = TextPaint(basePaint).apply {
                    color = Color.parseColor("#B8BDC8")
                    alpha = layerAlpha
                }
                buildLayout(styledText, silverPaint, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.HALO -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 11f * s, Color.WHITE, (layerAlpha * 0.9f).roundToInt(), strokeExpandPx = 3f * s)
                val fillPaint = TextPaint(basePaint).apply {
                    color = Color.parseColor("#545964")
                    alpha = (layerAlpha * 0.85f).roundToInt()
                }
                buildLayout(styledText, fillPaint, layoutWidth, alignment).draw(canvas)
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.WHITE, 1.8f * s, layerAlpha)
            }

            TextStylePreset.HEARTTHROB -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 12f * s, Color.parseColor("#FF8EB8"), (layerAlpha * 0.72f).roundToInt(), strokeExpandPx = 2f * s)
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 1.5f * s, 5f * s, Color.parseColor("#FFD1E3"), (layerAlpha * 0.85f).roundToInt())
                staticLayout.draw(canvas)
            }

            TextStylePreset.SPARKLE -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 12f * s, Color.parseColor("#FFF4C2"), (layerAlpha * 0.9f).roundToInt(), strokeExpandPx = 2.5f * s)
                staticLayout.draw(canvas)
                drawSparkleStars(canvas, cx, cy, textW, textH, s, Color.WHITE, layerAlpha)
            }

            TextStylePreset.TWINKLE -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 10f * s, Color.parseColor("#DCEEFF"), (layerAlpha * 0.78f).roundToInt(), strokeExpandPx = 1.5f * s)
                staticLayout.draw(canvas)
                drawSparkleStars(canvas, cx, cy, textW, textH, s * 0.75f, Color.parseColor("#FFF8D6"), (layerAlpha * 0.9f).roundToInt())
            }

            TextStylePreset.DREAMY -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 16f * s, Color.WHITE, (layerAlpha * 0.85f).roundToInt(), strokeExpandPx = 3f * s)
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 5f * s, Color.WHITE, layerAlpha)
                staticLayout.draw(canvas)
            }

            TextStylePreset.SHIMMER -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 6f * s, Color.parseColor("#E0F2FE"), (layerAlpha * 0.75f).roundToInt())
                val shimmerPaint = TextPaint(basePaint).apply {
                    shader = LinearGradient(
                        cx - textW * 0.5f, 0f, cx + textW * 0.5f, textH,
                        intArrayOf(Color.WHITE, Color.parseColor("#DCE6F5"), Color.WHITE, Color.parseColor("#F5F7FA")),
                        floatArrayOf(0f, 0.42f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    alpha = layerAlpha
                }
                buildLayout(styledText, shimmerPaint, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.BLAZE -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, -3.5f * s, 14f * s, Color.WHITE, (layerAlpha * 0.9f).roundToInt(), strokeExpandPx = 3.5f * s)
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, -1.5f * s, 6f * s, Color.parseColor("#FFE8C2"), layerAlpha)
                staticLayout.draw(canvas)
            }

            TextStylePreset.FILM_SCHOOL -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 12f * s, Color.parseColor("#FFAA55"), (layerAlpha * 0.75f).roundToInt(), strokeExpandPx = 2f * s)
                val warmPaint = TextPaint(basePaint).apply {
                    color = Color.parseColor("#FFF0D6")
                    alpha = layerAlpha
                }
                buildLayout(styledText, warmPaint, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.GIDDY -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, -2.5f * s, 1.5f * s, Color.parseColor("#F472B6"), (layerAlpha * 0.65f).roundToInt())
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 2f * s, -1f * s, 5f * s, Color.parseColor("#FBCFE8"), (layerAlpha * 0.8f).roundToInt())
                val pinkPaint = TextPaint(basePaint).apply {
                    color = Color.parseColor("#FFE4F0")
                    alpha = layerAlpha
                }
                buildLayout(styledText, pinkPaint, layoutWidth, alignment).draw(canvas)
            }

            // ---------- OUTLINES & KNOCKOUT ----------
            TextStylePreset.TRANSPARENT -> {
                val ghostPaint = TextPaint(basePaint).apply {
                    color = Color.WHITE
                    alpha = (layerAlpha * 0.34f).roundToInt()
                }
                buildLayout(styledText, ghostPaint, layoutWidth, alignment).draw(canvas)
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.WHITE, 1.4f * s, (layerAlpha * 0.55f).roundToInt())
            }

            TextStylePreset.KNOCKOUT -> {
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, basePaint.color, 1.8f * s, layerAlpha)
            }

            TextStylePreset.KNOCKOUT_3D -> {
                for (i in 4 downTo 1) {
                    val d = i * 1.1f * s
                    drawStrokeOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, d, d, Color.parseColor("#B0B5C0"), 1.6f * s, (layerAlpha * 0.55f).roundToInt())
                }
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.WHITE, 2.2f * s, layerAlpha)
                val darkInner = TextPaint(basePaint).apply {
                    color = Color.parseColor("#1D1F24")
                    alpha = layerAlpha
                }
                buildLayout(styledText, darkInner, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.RETRO -> {
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.WHITE, 3.6f * s, layerAlpha)
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.parseColor("#1E2025"), 1.8f * s, layerAlpha)
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.WHITE, 0.7f * s, (layerAlpha * 0.85f).roundToInt())
            }

            TextStylePreset.TOON -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 2.5f * s, 3f * s, Color.BLACK, (layerAlpha * 0.85f).roundToInt())
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.WHITE, 3.2f * s, layerAlpha)
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.BLACK, 1.8f * s, layerAlpha)
                val inner = TextPaint(basePaint).apply {
                    color = Color.parseColor("#2A2D34")
                    alpha = layerAlpha
                }
                buildLayout(styledText, inner, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.VARSITY -> {
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.WHITE, 5.2f * s, layerAlpha)
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.parseColor("#16181D"), 2.8f * s, layerAlpha)
                staticLayout.draw(canvas)
            }

            TextStylePreset.DOODLE -> {
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.WHITE, 6.2f * s, layerAlpha)
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 2f * s, Color.WHITE, layerAlpha)
                staticLayout.draw(canvas)
            }

            TextStylePreset.BOLD_BLEED -> {
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, basePaint.color, 4.4f * s, layerAlpha)
                staticLayout.draw(canvas)
            }

            // ---------- METALLIC, CHROME & GRADIENTS ----------
            TextStylePreset.CHROME -> {
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.parseColor("#20242B"), 2.0f * s, layerAlpha)
                drawGradientText(
                    canvas, styledText, basePaint, layoutWidth, alignment, textH, layerAlpha,
                    intArrayOf(
                        Color.WHITE,
                        Color.parseColor("#B8C0CC"),
                        Color.parseColor("#3E434D"),
                        Color.parseColor("#ECEFF4"),
                        Color.parseColor("#8A919E")
                    ),
                    floatArrayOf(0f, 0.35f, 0.52f, 0.72f, 1f)
                )
            }

            TextStylePreset.CLASSIC_CHROM -> {
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.parseColor("#93C5FD"), 1.6f * s, (layerAlpha * 0.85f).roundToInt())
                drawGradientText(
                    canvas, styledText, basePaint, layoutWidth, alignment, textH, layerAlpha,
                    intArrayOf(
                        Color.parseColor("#DBEAFE"),
                        Color.parseColor("#3B82F6"),
                        Color.parseColor("#0F172A"),
                        Color.parseColor("#E0F2FE"),
                        Color.parseColor("#1E3A8A")
                    ),
                    floatArrayOf(0f, 0.32f, 0.54f, 0.76f, 1f)
                )
            }

            TextStylePreset.LIQUID_METAL -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 2f * s, 3f * s, Color.BLACK, (layerAlpha * 0.75f).roundToInt())
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.parseColor("#CBD5E1"), 1.5f * s, (layerAlpha * 0.9f).roundToInt())
                drawGradientText(
                    canvas, styledText, basePaint, layoutWidth, alignment, textH, layerAlpha,
                    intArrayOf(
                        Color.WHITE,
                        Color.parseColor("#67E8F9"),
                        Color.parseColor("#0F172A"),
                        Color.parseColor("#F1F5F9"),
                        Color.parseColor("#334155")
                    ),
                    floatArrayOf(0f, 0.28f, 0.52f, 0.74f, 1f)
                )
            }

            TextStylePreset.CANDY_CHROME -> {
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.parseColor("#3A2442"), 2.0f * s, layerAlpha)
                drawGradientText(
                    canvas, styledText, basePaint, layoutWidth, alignment, textH, layerAlpha,
                    intArrayOf(
                        Color.parseColor("#FF9AE2"),
                        Color.parseColor("#E8B4FF"),
                        Color.parseColor("#FFFFFF"),
                        Color.parseColor("#8CE7FF"),
                        Color.parseColor("#F59EFF")
                    ),
                    floatArrayOf(0f, 0.3f, 0.52f, 0.75f, 1f)
                )
            }

            TextStylePreset.BALLOON -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 2.5f * s, Color.BLACK, (layerAlpha * 0.75f).roundToInt())
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.parseColor("#1F232A"), 4.2f * s, layerAlpha)
                drawGradientText(
                    canvas, styledText, basePaint, layoutWidth, alignment, textH, layerAlpha,
                    intArrayOf(
                        Color.WHITE,
                        Color.parseColor("#D5DAE3"),
                        Color.parseColor("#737985")
                    ),
                    floatArrayOf(0f, 0.55f, 1f)
                )
            }

            TextStylePreset.BEVEL -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 2.2f * s, Color.parseColor("#3E2D0C"), (layerAlpha * 0.85f).roundToInt())
                drawGradientText(
                    canvas, styledText, basePaint, layoutWidth, alignment, textH, layerAlpha,
                    intArrayOf(
                        Color.parseColor("#FFF4CC"),
                        Color.parseColor("#E3C26B"),
                        Color.parseColor("#8D6B22")
                    ),
                    floatArrayOf(0f, 0.52f, 1f)
                )
            }

            TextStylePreset.GLASS -> {
                drawGradientText(
                    canvas, styledText, basePaint, layoutWidth, alignment, textH, (layerAlpha * 0.65f).roundToInt(),
                    intArrayOf(
                        Color.parseColor("#E2E8F0"),
                        Color.parseColor("#64748B"),
                        Color.parseColor("#CBD5E1")
                    ),
                    floatArrayOf(0f, 0.5f, 1f)
                )
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.WHITE, 1.4f * s, (layerAlpha * 0.7f).roundToInt())
            }

            TextStylePreset.PLASTIC -> {
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.parseColor("#111318"), 2.6f * s, layerAlpha)
                drawGradientText(
                    canvas, styledText, basePaint, layoutWidth, alignment, textH, layerAlpha,
                    intArrayOf(
                        Color.WHITE,
                        Color.parseColor("#D4D8E0"),
                        Color.WHITE
                    ),
                    floatArrayOf(0f, 0.5f, 1f)
                )
            }

            TextStylePreset.ENGRAVED -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, -1.6f * s, Color.BLACK, (layerAlpha * 0.8f).roundToInt())
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 1.6f * s, Color.WHITE, (layerAlpha * 0.35f).roundToInt())
                val engravedPaint = TextPaint(basePaint).apply {
                    color = Color.parseColor("#8B909B")
                    alpha = layerAlpha
                }
                buildLayout(styledText, engravedPaint, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.RAINBOW -> {
                val p = TextPaint(basePaint).apply {
                    shader = LinearGradient(
                        cx - textW * 0.5f, 0f, cx + textW * 0.5f, 0f,
                        intArrayOf(
                            Color.parseColor("#FF7A90"),
                            Color.parseColor("#FFD166"),
                            Color.parseColor("#7CE8A8"),
                            Color.parseColor("#72C5FF"),
                            Color.parseColor("#C792EA")
                        ),
                        null,
                        Shader.TileMode.CLAMP
                    )
                    alpha = layerAlpha
                }
                buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.GRADIENT -> {
                drawGradientText(
                    canvas, styledText, basePaint, layoutWidth, alignment, textH, layerAlpha,
                    intArrayOf(Color.WHITE, Color.parseColor("#B4BAC5")),
                    floatArrayOf(0f, 1f)
                )
                val lineY = textH + 2.5f * s
                val wavePath = Path().apply {
                    moveTo(cx - textW * 0.44f, lineY)
                    quadTo(cx, lineY - 3.5f * s, cx + textW * 0.44f, lineY)
                }
                val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2.0f * s
                    strokeCap = Paint.Cap.ROUND
                    color = Color.WHITE
                    alpha = (layerAlpha * 0.85f).roundToInt()
                }
                canvas.drawPath(wavePath, linePaint)
            }

            // ---------- WARPS, CURVES, GLITCHES & TEXTURES ----------
            TextStylePreset.ARCH -> {
                drawPerGlyphTransformed(canvas, rawText, basePaint, layoutWidth, alignment, fontSizePx, layerAlpha) { idx, count, _, _ ->
                    val t = if (count <= 1) 0f else (idx.toFloat() / (count - 1).toFloat()) * 2f - 1f
                    GlyphTransform(
                        dx = 0f,
                        dy = -(1f - t * t) * 7.5f * s + 3f * s,
                        rotDeg = t * 18f,
                        sx = 1f,
                        sy = 1f
                    )
                }
            }

            TextStylePreset.WAVE -> {
                drawPerGlyphTransformed(canvas, rawText, basePaint, layoutWidth, alignment, fontSizePx, layerAlpha) { idx, count, _, _ ->
                    val phase = (idx.toFloat() / max(1, count - 1)) * (PI.toFloat() * 1.6f)
                    GlyphTransform(
                        dx = 0f,
                        dy = -sin(phase) * 5.2f * s,
                        rotDeg = cos(phase) * 12f,
                        sx = 1f,
                        sy = 1f
                    )
                }
            }

            TextStylePreset.WHIRL -> {
                drawPerGlyphTransformed(canvas, rawText, basePaint, layoutWidth, alignment, fontSizePx, layerAlpha) { idx, count, _, _ ->
                    val phase = (idx.toFloat() / max(1, count - 1)) * (PI.toFloat() * 2.1f)
                    GlyphTransform(
                        dx = cos(phase) * 2.5f * s,
                        dy = sin(phase) * 7.5f * s,
                        rotDeg = sin(phase + 0.7f) * 32f,
                        sx = 1f,
                        sy = 1f
                    )
                }
            }

            TextStylePreset.FISHEYE -> {
                drawPerGlyphTransformed(canvas, rawText, basePaint, layoutWidth, alignment, fontSizePx, layerAlpha) { idx, count, _, _ ->
                    val t = if (count <= 1) 0f else (idx.toFloat() / (count - 1).toFloat()) * 2f - 1f
                    val bulge = 1.22f - abs(t) * 0.34f
                    GlyphTransform(
                        dx = 0f,
                        dy = 0f,
                        rotDeg = 0f,
                        sx = 1.0f,
                        sy = bulge
                    )
                }
            }

            TextStylePreset.PINCH -> {
                drawPerGlyphTransformed(canvas, rawText, basePaint, layoutWidth, alignment, fontSizePx, layerAlpha) { idx, count, _, _ ->
                    val t = if (count <= 1) 0f else (idx.toFloat() / (count - 1).toFloat()) * 2f - 1f
                    val pinch = 0.74f + abs(t) * 0.24f
                    GlyphTransform(
                        dx = 0f,
                        dy = 0f,
                        rotDeg = 0f,
                        sx = 0.88f,
                        sy = pinch
                    )
                }
            }

            TextStylePreset.CUBE -> {
                drawPerGlyphTransformed(canvas, rawText, basePaint, layoutWidth, alignment, fontSizePx, layerAlpha) { idx, _, _, _ ->
                    val up = idx % 2 == 0
                    GlyphTransform(
                        dx = 0f,
                        dy = if (up) -2.8f * s else 2.8f * s,
                        rotDeg = if (up) -4f else 4f,
                        sx = 1f,
                        sy = if (up) 0.96f else 1.06f
                    )
                }
            }

            TextStylePreset.STOP_MOTION -> {
                drawPerGlyphTransformed(canvas, rawText, basePaint, layoutWidth, alignment, fontSizePx, layerAlpha) { idx, _, _, _ ->
                    val dir = if (idx % 2 == 0) 1f else -1f
                    val j = ((idx * 7) % 3 - 1).toFloat()
                    GlyphTransform(
                        dx = j * 0.8f * s,
                        dy = dir * 1.8f * s,
                        rotDeg = dir * 3.5f,
                        sx = 1f,
                        sy = 1f
                    )
                }
            }

            TextStylePreset.ART_PROJECT -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 2.5f * s, 2.5f * s, Color.BLACK, (layerAlpha * 0.7f).roundToInt())
                drawPerGlyphTransformed(canvas, rawText, basePaint, layoutWidth, alignment, fontSizePx, layerAlpha) { idx, _, _, _ ->
                    val dir = if (idx % 2 == 0) 1f else -1f
                    GlyphTransform(
                        dx = 0f,
                        dy = dir * 1.4f * s,
                        rotDeg = dir * 2.5f,
                        sx = 1.04f,
                        sy = 1.04f
                    )
                }
            }

            TextStylePreset.ANGLE -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 2.5f * s, 3f * s, Color.BLACK, (layerAlpha * 0.65f).roundToInt())
                val skewPaint = TextPaint(basePaint).apply {
                    textSkewX = -0.28f
                    alpha = layerAlpha
                }
                buildLayout(styledText, skewPaint, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.TILT -> {
                canvas.save()
                canvas.rotate(-5.5f, cx, cy)
                staticLayout.draw(canvas)
                canvas.restore()
            }

            TextStylePreset.LIGHTSPEED -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, -7f * s, 0f, 3.5f * s, Color.parseColor("#94A3B8"), (layerAlpha * 0.55f).roundToInt())
                val speedPaint = TextPaint(basePaint).apply {
                    textSkewX = -0.32f
                    shader = LinearGradient(
                        0f, 0f, 0f, textH,
                        intArrayOf(Color.WHITE, Color.parseColor("#9CA3AF"), Color.WHITE),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    alpha = layerAlpha
                }
                buildLayout(styledText, speedPaint, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.TV_GLITCH -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 9f * s, Color.parseColor("#38BDF8"), (layerAlpha * 0.72f).roundToInt(), strokeExpandPx = 2f * s)
                drawHorizontalSliceBand(canvas, staticLayout, layoutWidth, textH, topFrac = 0.0f, botFrac = 0.36f, shiftX = -3.5f * s, tint = Color.parseColor("#00F0FF"), alpha = (layerAlpha * 0.9f).roundToInt(), paint = basePaint, styledText = styledText, alignment = alignment)
                drawHorizontalSliceBand(canvas, staticLayout, layoutWidth, textH, topFrac = 0.34f, botFrac = 0.68f, shiftX = 3.2f * s, tint = Color.parseColor("#FF2E93"), alpha = (layerAlpha * 0.85f).roundToInt(), paint = basePaint, styledText = styledText, alignment = alignment)
                staticLayout.draw(canvas)
                // Thin scanline cuts
                val scanPaint = Paint().apply {
                    color = Color.parseColor("#181A20")
                    alpha = (layerAlpha * 0.55f).roundToInt()
                }
                var y = 2f
                while (y < textH) {
                    canvas.drawRect(0f, y, layoutWidth.toFloat(), y + max(1f, 1.2f * s), scanPaint)
                    y += max(3.5f, 4.5f * s)
                }
            }

            TextStylePreset.CRT_SCREEN -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 7f * s, Color.parseColor("#93C5FD"), (layerAlpha * 0.6f).roundToInt())
                staticLayout.draw(canvas)
                val scanPaint = Paint().apply {
                    color = Color.BLACK
                    alpha = (layerAlpha * 0.32f).roundToInt()
                }
                var y = 1f
                while (y < textH) {
                    canvas.drawRect(0f, y, layoutWidth.toFloat(), y + max(0.9f, 1.0f * s), scanPaint)
                    y += max(3f, 3.6f * s)
                }
            }

            TextStylePreset.RETRO_SCREEN -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 8f * s, Color.WHITE, (layerAlpha * 0.55f).roundToInt())
                staticLayout.draw(canvas)
                val scanPaint = Paint().apply {
                    color = Color.parseColor("#1E293B")
                    alpha = (layerAlpha * 0.28f).roundToInt()
                }
                var y = 0f
                while (y < textH) {
                    canvas.drawRect(0f, y, layoutWidth.toFloat(), y + max(1f, 1.2f * s), scanPaint)
                    y += max(3.2f, 4.0f * s)
                }
            }

            TextStylePreset.BLUR -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 5.2f * s, basePaint.color, (layerAlpha * 0.92f).roundToInt())
            }

            TextStylePreset.FUZZY -> {
                drawBlurredCopy(canvas, styledText, basePaint, layoutWidth, alignment, 0f, 0f, 4.2f * s, Color.WHITE, (layerAlpha * 0.9f).roundToInt(), strokeExpandPx = 2f * s)
                staticLayout.draw(canvas)
            }

            TextStylePreset.REFRACT -> {
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, -2.2f * s, 0f, Color.parseColor("#7DD3FC"), (layerAlpha * 0.72f).roundToInt())
                drawOffsetCopy(canvas, styledText, basePaint, layoutWidth, alignment, 2.2f * s, 0f, Color.parseColor("#F0ABFC"), (layerAlpha * 0.72f).roundToInt())
                staticLayout.draw(canvas)
            }

            TextStylePreset.HALFTONE -> {
                val p = TextPaint(basePaint).apply {
                    shader = getOrCreateHalftoneShader()
                    alpha = layerAlpha
                }
                buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.MARBLED -> {
                val p = TextPaint(basePaint).apply {
                    shader = getOrCreateMarbledShader()
                    alpha = layerAlpha
                }
                buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.STATIC -> {
                val p = TextPaint(basePaint).apply {
                    shader = getOrCreateStaticShader()
                    alpha = layerAlpha
                }
                buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.PIXEL -> {
                drawStrokePass(canvas, styledText, basePaint, layoutWidth, alignment, Color.BLACK, 2.5f * s, layerAlpha)
                val p = TextPaint(basePaint).apply {
                    isAntiAlias = false
                    isSubpixelText = false
                    alpha = layerAlpha
                }
                buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
            }

            TextStylePreset.CRINKLE -> {
                val crinkleStroke = TextPaint(basePaint).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2.6f * s
                    pathEffect = DiscretePathEffect(max(2f, 3.5f * s), max(1f, 1.8f * s))
                    color = Color.WHITE
                    alpha = layerAlpha
                }
                buildLayout(styledText, crinkleStroke, layoutWidth, alignment).draw(canvas)
                staticLayout.draw(canvas)
            }

            TextStylePreset.DISTORTED -> {
                val bands = 5
                for (b in 0 until bands) {
                    val topF = b.toFloat() / bands
                    val botF = (b + 1).toFloat() / bands
                    val shift = if (b % 2 == 0) -2.4f * s else 2.4f * s
                    drawHorizontalSliceBand(
                        canvas = canvas,
                        staticLayout = staticLayout,
                        layoutWidth = layoutWidth,
                        textH = textH,
                        topFrac = topF,
                        botFrac = botF,
                        shiftX = shift,
                        tint = basePaint.color,
                        alpha = layerAlpha,
                        paint = basePaint,
                        styledText = styledText,
                        alignment = alignment
                    )
                }
            }
        }
    }

    private fun buildLayout(
        styledText: CharSequence,
        paint: TextPaint,
        layoutWidth: Int,
        alignment: Layout.Alignment
    ): StaticLayout {
        return StaticLayout.Builder
            .obtain(styledText, 0, styledText.length, paint, layoutWidth)
            .setAlignment(alignment)
            .setIncludePad(false)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    private fun drawOffsetCopy(
        canvas: Canvas,
        styledText: CharSequence,
        basePaint: TextPaint,
        layoutWidth: Int,
        alignment: Layout.Alignment,
        dx: Float,
        dy: Float,
        colorInt: Int,
        alphaInt: Int
    ) {
        val p = TextPaint(basePaint).apply {
            shader = null
            color = colorInt
            alpha = alphaInt.coerceIn(0, 255)
        }
        canvas.save()
        canvas.translate(dx, dy)
        buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
        canvas.restore()
    }

    private fun drawStrokeOffsetCopy(
        canvas: Canvas,
        styledText: CharSequence,
        basePaint: TextPaint,
        layoutWidth: Int,
        alignment: Layout.Alignment,
        dx: Float,
        dy: Float,
        colorInt: Int,
        strokeW: Float,
        alphaInt: Int
    ) {
        val p = TextPaint(basePaint).apply {
            shader = null
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = colorInt
            alpha = alphaInt.coerceIn(0, 255)
        }
        canvas.save()
        canvas.translate(dx, dy)
        buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
        canvas.restore()
    }

    private fun drawStrokePass(
        canvas: Canvas,
        styledText: CharSequence,
        basePaint: TextPaint,
        layoutWidth: Int,
        alignment: Layout.Alignment,
        colorInt: Int,
        strokeW: Float,
        alphaInt: Int
    ) {
        val p = TextPaint(basePaint).apply {
            shader = null
            style = Paint.Style.STROKE
            strokeWidth = strokeW.coerceAtLeast(0.5f)
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = colorInt
            alpha = alphaInt.coerceIn(0, 255)
        }
        buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
    }

    private fun drawBlurredCopy(
        canvas: Canvas,
        styledText: CharSequence,
        basePaint: TextPaint,
        layoutWidth: Int,
        alignment: Layout.Alignment,
        dx: Float,
        dy: Float,
        blurRadius: Float,
        colorInt: Int,
        alphaInt: Int,
        strokeExpandPx: Float = 0f
    ) {
        val p = TextPaint(basePaint).apply {
            shader = null
            color = colorInt
            alpha = alphaInt.coerceIn(0, 255)
            if (strokeExpandPx > 0.3f) {
                style = Paint.Style.FILL_AND_STROKE
                strokeWidth = strokeExpandPx
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
            maskFilter = BlurMaskFilter(blurRadius.coerceIn(0.6f, 110f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.save()
        canvas.translate(dx, dy)
        buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
        canvas.restore()
    }

    private fun drawGradientText(
        canvas: Canvas,
        styledText: CharSequence,
        basePaint: TextPaint,
        layoutWidth: Int,
        alignment: Layout.Alignment,
        textH: Float,
        alphaInt: Int,
        colors: IntArray,
        positions: FloatArray?
    ) {
        val p = TextPaint(basePaint).apply {
            shader = LinearGradient(
                0f, 0f, 0f, textH.coerceAtLeast(8f),
                colors,
                positions,
                Shader.TileMode.CLAMP
            )
            alpha = alphaInt.coerceIn(0, 255)
        }
        buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
    }

    private fun drawHorizontalSliceBand(
        canvas: Canvas,
        staticLayout: StaticLayout,
        layoutWidth: Int,
        textH: Float,
        topFrac: Float,
        botFrac: Float,
        shiftX: Float,
        tint: Int,
        alpha: Int,
        paint: TextPaint,
        styledText: CharSequence,
        alignment: Layout.Alignment
    ) {
        canvas.save()
        canvas.clipRect(-20f, textH * topFrac, layoutWidth + 20f, textH * botFrac)
        canvas.translate(shiftX, 0f)
        val p = TextPaint(paint).apply {
            color = tint
            this.alpha = alpha.coerceIn(0, 255)
        }
        buildLayout(styledText, p, layoutWidth, alignment).draw(canvas)
        canvas.restore()
    }

    private data class GlyphTransform(
        val dx: Float,
        val dy: Float,
        val rotDeg: Float,
        val sx: Float,
        val sy: Float
    )

    private fun drawPerGlyphTransformed(
        canvas: Canvas,
        rawText: String,
        basePaint: TextPaint,
        layoutWidth: Int,
        alignment: Layout.Alignment,
        fontSizePx: Float,
        layerAlpha: Int,
        transformForGlyph: (index: Int, totalCount: Int, lineIdx: Int, lineCount: Int) -> GlyphTransform
    ) {
        val lines = rawText.split("\n").ifEmpty { listOf(" ") }
        val fm = basePaint.fontMetrics
        val lineH = (fm.descent - fm.ascent).coerceAtLeast(fontSizePx)
        val drawPaint = TextPaint(basePaint).apply {
            alpha = layerAlpha.coerceIn(0, 255)
        }

        for ((lineIdx, line) in lines.withIndex()) {
            val lineW = drawPaint.measureText(line)
            val startX = when (alignment) {
                Layout.Alignment.ALIGN_NORMAL -> 0f
                Layout.Alignment.ALIGN_CENTER -> (layoutWidth - lineW) * 0.5f
                Layout.Alignment.ALIGN_OPPOSITE -> layoutWidth - lineW
            }
            val baselineY = lineIdx * lineH - fm.ascent

            // Split cleanly by Unicode codepoints/emoji clusters
            val glyphs = mutableListOf<String>()
            var i = 0
            while (i < line.length) {
                val cp = line.codePointAt(i)
                val cnt = Character.charCount(cp)
                glyphs.add(line.substring(i, i + cnt))
                i += cnt
            }
            var curX = startX
            val total = glyphs.size.coerceAtLeast(1)
            for ((gIdx, glyph) in glyphs.withIndex()) {
                val gw = drawPaint.measureText(glyph)
                val gx = curX + gw * 0.5f
                val gy = baselineY + (fm.ascent + fm.descent) * 0.5f
                val tr = transformForGlyph(gIdx, total, lineIdx, lines.size)
                canvas.save()
                canvas.translate(gx + tr.dx, gy + tr.dy)
                if (tr.rotDeg != 0f) canvas.rotate(tr.rotDeg)
                if (tr.sx != 1f || tr.sy != 1f) canvas.scale(tr.sx, tr.sy)
                canvas.drawText(glyph, -gw * 0.5f, -(fm.ascent + fm.descent) * 0.5f, drawPaint)
                canvas.restore()
                curX += gw
            }
        }
    }

    private fun drawSparkleStars(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        textW: Float,
        textH: Float,
        scale: Float,
        colorInt: Int,
        alphaInt: Int
    ) {
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorInt
            alpha = alphaInt
            style = Paint.Style.FILL
        }
        val offsets = listOf(
            -textW * 0.42f to -textH * 0.25f to 5.5f * scale,
            textW * 0.38f to -textH * 0.22f to 4.5f * scale,
            -textW * 0.14f to textH * 0.30f to 3.8f * scale,
            textW * 0.44f to textH * 0.24f to 5.0f * scale
        )
        for ((pos, r) in offsets) {
            val sx = cx + pos.first
            val sy = cy + pos.second
            val path = Path().apply {
                moveTo(sx, sy - r)
                quadTo(sx, sy, sx + r, sy)
                quadTo(sx, sy, sx, sy + r)
                quadTo(sx, sy, sx - r, sy)
                quadTo(sx, sy, sx, sy - r)
                close()
            }
            canvas.drawPath(path, starPaint)
        }
    }

    private fun getOrCreateHalftoneShader(): BitmapShader {
        cachedHalftoneShader?.let { return it }
        val size = 8
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.parseColor("#B8BDC6"))
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        c.drawCircle(2f, 2f, 1.8f, dotPaint)
        c.drawCircle(6f, 6f, 1.8f, dotPaint)
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
            cachedHalftoneShader = it
        }
    }

    private fun getOrCreateMarbledShader(): BitmapShader {
        cachedMarbledShader?.let { return it }
        val size = 24
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val veinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6B7280")
            strokeWidth = 1.6f
            style = Paint.Style.STROKE
        }
        c.drawLine(0f, 6f, 24f, 14f, veinPaint)
        c.drawLine(2f, 20f, 20f, 2f, veinPaint)
        c.drawCircle(12f, 12f, 3.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#9CA3AF") })
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
            cachedMarbledShader = it
        }
    }

    private fun getOrCreateStaticShader(): BitmapShader {
        cachedStaticShader?.let { return it }
        val size = 16
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        for (i in pixels.indices) {
            val hash = (i * 1103515245 + 12345) ushr 16
            pixels[i] = if (hash % 5 == 0) Color.parseColor("#6E7480") else Color.WHITE
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
            cachedStaticShader = it
        }
    }
}
