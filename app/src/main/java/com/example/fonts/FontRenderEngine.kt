package com.example.fonts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.text.style.ReplacementSpan
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import com.example.model.EmojiSourceMode
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.LayerFillStyle
import com.example.model.TextAlignOption
import com.example.model.TextLayer
import com.example.model.TextStylePreset
import com.example.model.ThreeDColorMode
import com.example.model.ThreeDStyleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.BreakIterator
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class GlyphCacheKey(
    val fontId: String,
    val text: String,
    val targetBucketPx: Int,
    val colorArgb: Long,
    val strokeColorArgb: Long,
    val strokeWidth: Float,
    val isBold: Boolean,
    val isItalic: Boolean,
    val glowEnabled: Boolean
)

data class CachedGlyph(
    val bitmap: Bitmap,
    val renderedPx: Int,
    val byteCount: Int
)

class EmojiSpanSegment(
    val start: Int,
    val end: Int,
    val isEmoji: Boolean
)

private class CustomEmojiFontSpan(
    private val emojiTypeface: Typeface,
    private val preserveOriginalColor: Boolean,
    private val transparentForStrokePass: Boolean,
    private val overrideColorForMask: Boolean,
    private val layerAlpha: Int
) : MetricAffectingSpan() {
    override fun updateDrawState(tp: TextPaint) {
        tp.typeface = emojiTypeface
        if (transparentForStrokePass) {
            tp.color = android.graphics.Color.TRANSPARENT
            tp.clearShadowLayer()
        } else if (overrideColorForMask) {
            // Preserve the caller's tp.color and tp.alpha for monochrome 3D/shadow passes
        } else if (preserveOriginalColor) {
            tp.color = android.graphics.Color.WHITE
            tp.alpha = layerAlpha
        }
    }

    override fun updateMeasureState(tp: TextPaint) {
        tp.typeface = emojiTypeface
    }
}

private class CbdtEmojiSpan(
    private val decoder: CbdtCblcEmojiDecoder,
    private val fontId: String,
    private val fontFilePath: String,
    private val cluster: String,
    private val forStrokePass: Boolean,
    private val overrideColorForMask: Boolean,
    private val layerAlpha: Int
) : ReplacementSpan() {

    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun getSize(
        paint: Paint,
        text: CharSequence?,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?
    ): Int {
        val targetPx = paint.textSize.coerceAtLeast(8f)
        val glyph = decoder.getOrDecodeEmojiCluster(
            fontId = fontId,
            fontFilePath = fontFilePath,
            cluster = cluster,
            targetPx = targetPx.roundToInt().coerceAtLeast(16)
        )
        if (fm != null) {
            val pfm = paint.fontMetricsInt
            fm.ascent = pfm.ascent
            fm.descent = pfm.descent
            fm.top = pfm.top
            fm.bottom = pfm.bottom
            fm.leading = pfm.leading
        }
        val ratio = if (glyph != null && glyph.heightPx > 0) {
            (glyph.widthPx.toFloat() / glyph.heightPx.toFloat()).coerceIn(0.5f, 2.0f)
        } else {
            1f
        }
        return ceil((targetPx * ratio).toDouble()).toInt().coerceAtLeast(1)
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint
    ) {
        if (forStrokePass) return
        val targetPx = paint.textSize.coerceAtLeast(8f)
        val glyph = decoder.getOrDecodeEmojiCluster(
            fontId = fontId,
            fontFilePath = fontFilePath,
            cluster = cluster,
            targetPx = targetPx.roundToInt().coerceAtLeast(16)
        ) ?: return
        if (glyph.bitmap.isRecycled) return

        val ratio = if (glyph.heightPx > 0) {
            (glyph.widthPx.toFloat() / glyph.heightPx.toFloat()).coerceIn(0.5f, 2.0f)
        } else {
            1f
        }
        val drawH = targetPx
        val drawW = drawH * ratio
        val pfm = paint.fontMetrics
        val lineCenterY = y + (pfm.ascent + pfm.descent) * 0.5f
        val dstTop = lineCenterY - drawH * 0.5f
        val dst = RectF(x, dstTop, x + drawW, dstTop + drawH)

        drawPaint.set(paint)
        drawPaint.isAntiAlias = true
        drawPaint.isFilterBitmap = true
        if (overrideColorForMask) {
            if (drawPaint.colorFilter == null && drawPaint.shader == null) {
                drawPaint.colorFilter = PorterDuffColorFilter(paint.color, PorterDuff.Mode.SRC_IN)
            }
        } else {
            drawPaint.colorFilter = null
            drawPaint.shader = null
            drawPaint.alpha = if (paint.alpha < 255) paint.alpha else layerAlpha
        }
        canvas.drawBitmap(glyph.bitmap, null, dst, drawPaint)
    }
}

data class MeasuredTextBounds(
    val widthPx: Float,
    val heightPx: Float
)

/**
 * Vector-first font & Color Emoji rendering engine:
 * - Bounded LRU Typeface cache (plus pinned active-document typefaces) so browsing thousands of fonts never leaks memory.
 * - Async IO Typeface loading (`loadTypefaceAsync`) + O(1) non-blocking memory lookup (`getCachedTypefaceOrNull`)
 *   so font browser scrolling never performs synchronous disk I/O or font parsing on the UI thread.
 * - Resolution-independent vector rendering directly from TTF/OTF/SFNT outlines at any zoom level.
 * - Preserves custom TTF/OTF Typeface identity even when Bold/Italic toggles are used (via isFakeBoldText & textSkewX),
 *   and accurately isolates emoji runs for System vs Application emoji source mode.
 */
class FontRenderEngine(private val context: Context) {

    private val typefaceLru = object : LruCache<String, Typeface>(96) {}
    private val pinnedTypefaces = ConcurrentHashMap<String, Typeface>()
    private val metadataIndex = ConcurrentHashMap<String, FontMetadata>()
    private val loadLocks = ConcurrentHashMap<String, Mutex>()

    val cbdtEmojiDecoder = CbdtCblcEmojiDecoder()

    private val maxCacheBytes = 32 * 1024 * 1024 // 32 MB bounded memory for optional glyph bitmaps
    private val glyphCache = object : LruCache<GlyphCacheKey, CachedGlyph>(maxCacheBytes) {
        override fun sizeOf(key: GlyphCacheKey, value: CachedGlyph): Int = value.byteCount
    }

    private data class TextMetricsCacheKey(
        val text: String,
        val fontId: String,
        val effectiveFontSizePx: Float,
        val maxWidthPx: Float,
        val exactWrapWidthPx: Float?,
        val align: TextAlignOption,
        val isBold: Boolean,
        val isItalic: Boolean,
        val isUnderline: Boolean,
        val isStrikethrough: Boolean,
        val letterSpacing: Float,
        val wordSpacing: Float,
        val lineSpacingMultiplier: Float,
        val strokeWidth: Float,
        val bgPillEnabled: Boolean,
        val accent: LayerAccentStyle,
        val preset: TextStylePreset,
        val colorArgb: Long,
        val opacity: Float,
        val emojiSourceMode: EmojiSourceMode,
        val appEmojiFontId: String?
    )

    private val textMetricsCache = object : LruCache<TextMetricsCacheKey, TextInkMetrics>(96) {}

    @Volatile private var cacheHits = 0L
    @Volatile private var cacheMisses = 0L
    @Volatile private var lastRasterMs = 0.0
    @Volatile private var totalRasterMs = 0.0
    @Volatile private var rasterCount = 0L
    @Volatile private var lastRequestedPx = 0
    @Volatile private var lastRenderedPx = 0

    fun registerFonts(fonts: List<FontMetadata>) {
        fonts.forEach { meta ->
            metadataIndex[meta.id] = meta
        }
    }

    fun getMetadata(fontId: String): FontMetadata? = metadataIndex[fontId]

    private val directTypefaces = ConcurrentHashMap<String, Typeface>()

    fun registerDirectTypeface(fontId: String, typeface: Typeface) {
        directTypefaces[fontId] = typeface
        typefaceLru.put(fontId, typeface)
    }

    fun getCachedTypefaceOrNull(fontId: String): Typeface? {
        directTypefaces[fontId]?.let { return it }
        pinnedTypefaces[fontId]?.let { return it }
        return typefaceLru.get(fontId)
    }

    fun pinFonts(fontIds: Set<String>) {
        val currentKeys = pinnedTypefaces.keys.toList()
        currentKeys.forEach { id ->
            if (id !in fontIds) {
                pinnedTypefaces.remove(id)
            }
        }
        fontIds.forEach { id ->
            if (!pinnedTypefaces.containsKey(id)) {
                typefaceLru.get(id)?.let { pinnedTypefaces[id] = it }
            }
        }
    }

    suspend fun loadTypefaceAsync(fontId: String): Typeface {
        getCachedTypefaceOrNull(fontId)?.let { return it }
        val lock = loadLocks.computeIfAbsent(fontId) { Mutex() }
        return lock.withLock {
            getCachedTypefaceOrNull(fontId)?.let { return it }
            val loaded = withContext(Dispatchers.IO) {
                loadTypefaceInternal(metadataIndex[fontId])
            }
            typefaceLru.put(fontId, loaded)
            loaded
        }
    }

    fun getTypeface(fontId: String): Typeface {
        getCachedTypefaceOrNull(fontId)?.let { return it }
        val meta = metadataIndex[fontId]
        val loaded = loadTypefaceInternal(meta)
        typefaceLru.put(fontId, loaded)
        return loaded
    }

    fun evictFont(fontId: String) {
        directTypefaces.remove(fontId)
        pinnedTypefaces.remove(fontId)
        typefaceLru.remove(fontId)
        metadataIndex.remove(fontId)
        loadLocks.remove(fontId)
        cbdtEmojiDecoder.evictFont(fontId)
        glyphCache.snapshot().keys.filter { it.fontId == fontId }.forEach { glyphCache.remove(it) }
        textMetricsCache.snapshot().keys.filter { it.fontId == fontId || it.appEmojiFontId == fontId }
            .forEach { textMetricsCache.remove(it) }
    }

    private fun loadTypefaceInternal(meta: FontMetadata?): Typeface {
        if (meta == null) return Typeface.DEFAULT
        directTypefaces[meta.id]?.let { return it }
        return try {
            when (meta.source) {
                FontSource.BUNDLED -> Typeface.DEFAULT
                FontSource.IMPORTED -> {
                    val path = meta.renderablePath ?: meta.storagePath
                    val file = File(path)
                    if (file.exists() && file.canRead()) Typeface.createFromFile(file) else Typeface.DEFAULT
                }
            }
        } catch (_: Throwable) {
            Typeface.DEFAULT
        }
    }

    private data class TextInkMetrics(
        val styledText: SpannableStringBuilder,
        val textPaint: TextPaint,
        val alignment: Layout.Alignment,
        val layoutWidth: Int,
        val safeLineSpacingMult: Float,
        val staticLayout: StaticLayout,
        val minInkLeft: Float,
        val minInkTop: Float,
        val maxInkRight: Float,
        val maxInkBottom: Float,
        val inkWidth: Float,
        val inkHeight: Float,
        val lineMaxAdvanceW: Float,
        val padH: Float,
        val padV: Float
    )

    private fun createTextPaint(
        layer: TextLayer,
        effectiveFontSizePx: Float,
        isPureColorEmojiFont: Boolean
    ): TextPaint {
        val baseTypeface = getTypeface(layer.fontId)
        val layerAlpha = (layer.opacity * 255f).roundToInt().coerceIn(0, 255)
        val safeSize = effectiveFontSizePx.coerceAtLeast(8f)
        val safeLetterSpacing = layer.effectiveLetterSpacing.coerceIn(-0.08f, 3.0f)
        val safeWordSpacing = layer.effectiveWordSpacing.coerceAtLeast(-safeSize * 0.15f)
        return TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            // Keep exact custom Typeface untouched so Android never reverts single-weight TTFs back to Roboto!
            this.typeface = baseTypeface
            this.isFakeBoldText = layer.isBold
            this.textSkewX = if (layer.isItalic) -0.22f else 0f
            this.isUnderlineText = layer.isUnderline
            this.isStrikeThruText = layer.isStrikethrough
            this.textSize = safeSize
            this.letterSpacing = safeLetterSpacing
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                this.wordSpacing = safeWordSpacing
            }
            if (effectiveFontSizePx > 48f) {
                // Disable pixel-grid hinting above small sizes so vector outlines stay geometrically pure at all zooms
                this.hinting = Paint.HINTING_OFF
            }
            if (!isPureColorEmojiFont) {
                val colorInt = layer.colorArgb.toInt()
                this.color = colorInt
                this.alpha = ((android.graphics.Color.alpha(colorInt) / 255f) * layer.opacity * 255f)
                    .roundToInt().coerceIn(0, 255)
            } else {
                this.color = android.graphics.Color.WHITE
                this.alpha = layerAlpha
            }
        }
    }

    private fun measureMaxSingleCharAdvance(rawText: String, paint: TextPaint): Float {
        if (rawText.isBlank()) return paint.textSize * 0.65f
        val bi = BreakIterator.getCharacterInstance()
        bi.setText(rawText)
        var start = bi.first()
        var end = bi.next()
        var maxW = paint.textSize * 0.55f
        var count = 0
        while (end != BreakIterator.DONE && count < 120) {
            val cluster = rawText.substring(start, end)
            if (cluster.isNotBlank()) {
                val w = ceil(paint.measureText(cluster).toDouble()).toFloat()
                if (w > maxW) maxW = w
                count++
            }
            start = end
            end = bi.next()
        }
        return (maxW + 2f).coerceAtLeast(16f)
    }

    private fun firstGraphemeCluster(s: String): String {
        val bi = BreakIterator.getCharacterInstance()
        bi.setText(s)
        val start = bi.first()
        val end = bi.next()
        return if (end != BreakIterator.DONE && end > start) s.substring(start, end) else s.take(1)
    }

    private fun lastGraphemeCluster(s: String): String {
        val bi = BreakIterator.getCharacterInstance()
        bi.setText(s)
        val end = bi.last()
        val prev = bi.previous()
        return if (prev != BreakIterator.DONE && end > prev) s.substring(prev, end) else s.takeLast(1)
    }

    fun measureMinCharWidthPx(layer: TextLayer, effectiveFontSizePx: Float): Float {
        val meta = metadataIndex[layer.fontId]
        val isPureColorEmojiFont = meta?.classification == FontClassification.COLOR_EMOJI
        val paint = createTextPaint(layer, effectiveFontSizePx, isPureColorEmojiFont)
        return measureMaxSingleCharAdvance(layer.text, paint)
    }

    fun measureUnwrappedWidthPx(
        layer: TextLayer,
        effectiveFontSizePx: Float,
        maxWidthPx: Float,
        emojiSourceMode: EmojiSourceMode = EmojiSourceMode.SYSTEM,
        appEmojiFontId: String? = null
    ): Float {
        val metrics = computeTextInkMetrics(
            layer = layer,
            effectiveFontSizePx = effectiveFontSizePx,
            maxWidthPx = maxWidthPx,
            emojiSourceMode = emojiSourceMode,
            appEmojiFontId = appEmojiFontId,
            exactWrapWidthPx = null
        )
        return (metrics.lineMaxAdvanceW + 4f).coerceIn(24f, maxWidthPx.coerceAtLeast(24f))
    }

    private fun computeTextInkMetrics(
        layer: TextLayer,
        effectiveFontSizePx: Float,
        maxWidthPx: Float,
        emojiSourceMode: EmojiSourceMode,
        appEmojiFontId: String?,
        exactWrapWidthPx: Float?
    ): TextInkMetrics {
        val cacheKey = TextMetricsCacheKey(
            text = layer.text,
            fontId = layer.fontId,
            effectiveFontSizePx = effectiveFontSizePx,
            maxWidthPx = maxWidthPx,
            exactWrapWidthPx = exactWrapWidthPx,
            align = layer.align,
            isBold = layer.isBold,
            isItalic = layer.isItalic,
            isUnderline = layer.isUnderline,
            isStrikethrough = layer.isStrikethrough,
            letterSpacing = layer.effectiveLetterSpacing,
            wordSpacing = layer.effectiveWordSpacing,
            lineSpacingMultiplier = layer.lineSpacingMultiplier,
            strokeWidth = layer.strokeWidth,
            bgPillEnabled = layer.bgPillEnabled,
            accent = layer.accent,
            preset = layer.preset,
            colorArgb = layer.colorArgb,
            opacity = layer.opacity,
            emojiSourceMode = emojiSourceMode,
            appEmojiFontId = appEmojiFontId
        )
        textMetricsCache.get(cacheKey)?.let { return it }

        val meta = metadataIndex[layer.fontId]
        val isPureColorEmojiFont = meta?.classification == FontClassification.COLOR_EMOJI
        val layerAlpha = (layer.opacity * 255f).roundToInt().coerceIn(0, 255)
        val textPaint = createTextPaint(layer, effectiveFontSizePx, isPureColorEmojiFont)
        val rawText = layer.text.ifEmpty { " " }
        val styledText = buildStyledSpannable(
            text = rawText,
            layerFontId = layer.fontId,
            layerAlpha = layerAlpha,
            emojiSourceMode = emojiSourceMode,
            appEmojiFontId = appEmojiFontId,
            forStrokePass = false
        )

        val minCharW = measureMaxSingleCharAdvance(rawText, textPaint)
        val naturalMaxLineAdv = rawText.split('\n').maxOfOrNull { line ->
            if (line.isEmpty()) 0f else textPaint.measureText(line)
        } ?: 0f
        val effectiveMaxW = maxOf(maxWidthPx.coerceAtLeast(minCharW).coerceAtLeast(24f), naturalMaxLineAdv)
        val layoutWidth = if (exactWrapWidthPx != null) {
            exactWrapWidthPx.coerceAtLeast(minCharW.coerceAtLeast(24f)).roundToInt()
        } else {
            effectiveMaxW.roundToInt().coerceAtLeast(24)
        }
        val alignment = when (layer.align) {
            TextAlignOption.LEFT -> Layout.Alignment.ALIGN_NORMAL
            TextAlignOption.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlignOption.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        val safeLineSpacingMult = layer.lineSpacingMultiplier.coerceAtLeast(0.95f)
        val staticLayout = StaticLayout.Builder
            .obtain(styledText, 0, styledText.length, textPaint, layoutWidth)
            .setAlignment(alignment)
            .setLineSpacing(0f, safeLineSpacingMult)
            .setIncludePad(false)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()

        val fm = textPaint.fontMetrics
        val tmpRect = Rect()
        val safeLetterSpacing = textPaint.letterSpacing
        val safeWordSpacing = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            textPaint.wordSpacing
        } else 0f

        var minInkLeft = Float.POSITIVE_INFINITY
        var minInkTop = Float.POSITIVE_INFINITY
        var maxInkRight = Float.NEGATIVE_INFINITY
        var maxInkBottom = Float.NEGATIVE_INFINITY
        var foundInk = false
        var lineMaxAdvanceW = 0f

        for (i in 0 until staticLayout.lineCount) {
            lineMaxAdvanceW = maxOf(lineMaxAdvanceW, staticLayout.getLineMax(i))
            val start = staticLayout.getLineStart(i).coerceIn(0, rawText.length)
            val end = staticLayout.getLineEnd(i).coerceIn(start, rawText.length)
            val lineTrimmed = rawText.substring(start, end).trimEnd('\n', '\r', ' ', '\t')
            if (lineTrimmed.isEmpty()) continue

            val rawL = staticLayout.getLineLeft(i)
            val rawR = staticLayout.getLineRight(i)
            val contentW = staticLayout.getLineMax(i)
            val visL: Float
            val visR: Float
            when (layer.align) {
                TextAlignOption.LEFT -> {
                    visL = rawL
                    visR = rawL + contentW
                }
                TextAlignOption.RIGHT -> {
                    visR = rawR
                    visL = rawR - contentW
                }
                TextAlignOption.CENTER -> {
                    val mid = (rawL + rawR) * 0.5f
                    visL = mid - contentW * 0.5f
                    visR = mid + contentW * 0.5f
                }
            }

            val lineHasEmoji = segmentEmojiRuns(lineTrimmed).any { it.isEmoji }
            var inkL = visL
            var inkR = visR
            if (!lineHasEmoji && !layer.isItalic && safeLetterSpacing == 0f && safeWordSpacing == 0f) {
                textPaint.getTextBounds(lineTrimmed, 0, lineTrimmed.length, tmpRect)
                val adv = textPaint.measureText(lineTrimmed)
                val lsb = tmpRect.left.toFloat().coerceAtLeast(0f)
                val rsb = (adv - tmpRect.right.toFloat()).coerceAtLeast(0f)
                if (visR - visL > lsb + rsb + 2f) {
                    inkL = visL + lsb
                    inkR = visR - rsb
                }
            } else if (safeLetterSpacing != 0f || safeWordSpacing != 0f) {
                val lineAdv = textPaint.measureText(lineTrimmed)
                val effW = maxOf(contentW, lineAdv)
                when (layer.align) {
                    TextAlignOption.LEFT -> {
                        inkL = rawL
                        inkR = rawL + effW
                    }
                    TextAlignOption.RIGHT -> {
                        inkR = rawR
                        inkL = rawR - effW
                    }
                    TextAlignOption.CENTER -> {
                        val mid = (rawL + rawR) * 0.5f
                        inkL = mid - effW * 0.5f
                        inkR = mid + effW * 0.5f
                    }
                }
            }

            val baseline = staticLayout.getLineBaseline(i).toFloat()
            textPaint.getTextBounds(lineTrimmed, 0, lineTrimmed.length, tmpRect)
            var lineTop = if (tmpRect.height() > 0) baseline + tmpRect.top.toFloat() else baseline + fm.ascent * 0.85f
            var lineBottom = if (tmpRect.height() > 0) baseline + tmpRect.bottom.toFloat() else baseline + fm.descent * 0.5f
            if (lineHasEmoji) {
                lineTop = minOf(lineTop, baseline + fm.ascent * 0.90f)
                lineBottom = maxOf(lineBottom, baseline + fm.descent * 0.90f)
            }
            if (layer.isUnderline) {
                lineBottom = maxOf(lineBottom, baseline + effectiveFontSizePx * 0.16f)
            }

            minInkLeft = minOf(minInkLeft, inkL)
            maxInkRight = maxOf(maxInkRight, inkR)
            minInkTop = minOf(minInkTop, lineTop)
            maxInkBottom = maxOf(maxInkBottom, lineBottom)
            foundInk = true
        }

        if (!foundInk) {
            minInkLeft = 0f
            maxInkRight = lineMaxAdvanceW.coerceAtLeast(effectiveFontSizePx * 0.5f)
            minInkTop = 0f
            maxInkBottom = staticLayout.height.toFloat().coerceAtLeast(effectiveFontSizePx)
        }

        val inkW = (maxInkRight - minInkLeft).coerceAtLeast(4f)
        val inkH = (maxInkBottom - minInkTop).coerceAtLeast(4f)

        val scaleRatio = (effectiveFontSizePx / 36f).coerceAtLeast(0.25f)
        val strokeAllow = if (layer.strokeWidth > 0f) (layer.strokeWidth * scaleRatio).coerceAtMost(24f * scaleRatio) else 0f
        val accent = layer.accent
        val activeEffects = accent.effectiveEnabledEffects()
        val threeDRad = Math.toRadians(accent.threeDAngleDeg.toDouble())
        val threeDDepthPx = accent.threeDDepth.coerceIn(0f, 160f) * scaleRatio
        val threeDBlurPx = if (LayerAccentMode.THREE_D in activeEffects &&
            (accent.threeDType == ThreeDStyleType.SHADOW_3D || accent.threeDBlur > 0.5f)
        ) {
            max(accent.threeDBlur.coerceIn(0f, 50f), if (accent.threeDType == ThreeDStyleType.SHADOW_3D) 4f else 0f) * scaleRatio
        } else 0f
        val threeDRimPx = if (LayerAccentMode.THREE_D in activeEffects) {
            accent.threeDRimWidth.coerceIn(0f, 20f) * scaleRatio * 2f
        } else 0f

        var accentH = 0f
        var accentV = 0f
        for (effectMode in activeEffects) {
            val hVal = when (effectMode) {
                LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE ->
                    accent.outlineWidth.coerceAtLeast(0f) * scaleRatio * 2f
                LayerAccentMode.BACKGROUND -> accent.bgPadding.coerceIn(0f, 260f) * scaleRatio * 2f
                LayerAccentMode.REVERSE_BACKGROUND -> accent.bgPadding.coerceIn(0f, 260f) * scaleRatio * 2f
                LayerAccentMode.THREE_D ->
                    abs(cos(threeDRad)).toFloat() * threeDDepthPx * 2f + threeDBlurPx * 2f + threeDRimPx + 4f * scaleRatio
                LayerAccentMode.SHADOW ->
                    (accent.shadowThickness.coerceIn(0f, 40f) + accent.shadowDistance.coerceIn(0f, 60f) * 1.15f + 4f) * scaleRatio * 2f
                LayerAccentMode.NONE -> 0f
            }
            val vVal = when (effectMode) {
                LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE ->
                    accent.outlineWidth.coerceAtLeast(0f) * scaleRatio * 2f
                LayerAccentMode.BACKGROUND -> accent.bgPadding.coerceIn(0f, 260f) * scaleRatio * 1.4f
                LayerAccentMode.REVERSE_BACKGROUND -> accent.bgPadding.coerceIn(0f, 260f) * scaleRatio * 2f
                LayerAccentMode.THREE_D ->
                    abs(sin(threeDRad)).toFloat() * threeDDepthPx * 2f + threeDBlurPx * 2f + threeDRimPx + 4f * scaleRatio
                LayerAccentMode.SHADOW ->
                    (accent.shadowThickness.coerceIn(0f, 40f) + accent.shadowDistance.coerceIn(0f, 60f) * 1.15f + 4f) * scaleRatio * 2f
                LayerAccentMode.NONE -> 0f
            }
            accentH = maxOf(accentH, hVal)
            accentV = maxOf(accentV, vVal)
        }
        val presetPad = PresetStyleRenderer.measureExtraPadPx(layer.preset, scaleRatio)
        val basePadH = when {
            layer.bgPillEnabled -> effectiveFontSizePx * 0.55f
            layer.isItalic -> effectiveFontSizePx * 0.14f
            else -> 0f
        }
        val basePadV = if (layer.bgPillEnabled) effectiveFontSizePx * 0.35f else 0f
        val padH = basePadH + strokeAllow + accentH + presetPad
        val padV = basePadV + strokeAllow + accentV + presetPad

        val computed = TextInkMetrics(
            styledText = styledText,
            textPaint = textPaint,
            alignment = alignment,
            layoutWidth = layoutWidth,
            safeLineSpacingMult = safeLineSpacingMult,
            staticLayout = staticLayout,
            minInkLeft = minInkLeft,
            minInkTop = minInkTop,
            maxInkRight = maxInkRight,
            maxInkBottom = maxInkBottom,
            inkWidth = inkW,
            inkHeight = inkH,
            lineMaxAdvanceW = lineMaxAdvanceW.coerceAtLeast(inkW),
            padH = padH,
            padV = padV
        )
        textMetricsCache.put(cacheKey, computed)
        return computed
    }

    fun measureTextLayerBounds(
        layer: TextLayer,
        effectiveFontSizePx: Float,
        maxWidthPx: Float,
        emojiSourceMode: EmojiSourceMode = EmojiSourceMode.SYSTEM,
        appEmojiFontId: String? = null,
        exactWrapWidthPx: Float? = null
    ): MeasuredTextBounds {
        val metrics = computeTextInkMetrics(
            layer = layer,
            effectiveFontSizePx = effectiveFontSizePx,
            maxWidthPx = maxWidthPx,
            emojiSourceMode = emojiSourceMode,
            appEmojiFontId = appEmojiFontId,
            exactWrapWidthPx = exactWrapWidthPx
        )
        return MeasuredTextBounds(
            widthPx = (metrics.inkWidth + metrics.padH).coerceAtLeast(16f),
            heightPx = (metrics.inkHeight + metrics.padV).coerceAtLeast(16f)
        )
    }

    /**
     * Measures tight un-padded glyph bounds excluding Outline, Background, 3D, Emboss, Shadow, and Glow padding
     * so selection bounding boxes stay fitted strictly to the text object itself.
     */
    fun measureTightTextBounds(
        layer: TextLayer,
        effectiveFontSizePx: Float,
        maxWidthPx: Float,
        emojiSourceMode: EmojiSourceMode = EmojiSourceMode.SYSTEM,
        appEmojiFontId: String? = null,
        exactWrapWidthPx: Float? = null
    ): MeasuredTextBounds {
        val metrics = computeTextInkMetrics(
            layer = layer,
            effectiveFontSizePx = effectiveFontSizePx,
            maxWidthPx = maxWidthPx,
            emojiSourceMode = emojiSourceMode,
            appEmojiFontId = appEmojiFontId,
            exactWrapWidthPx = exactWrapWidthPx
        )
        val basePadH = if (layer.isItalic) effectiveFontSizePx * 0.14f else 0f
        val maxAllowedW = exactWrapWidthPx ?: Float.POSITIVE_INFINITY
        return MeasuredTextBounds(
            widthPx = (metrics.inkWidth + basePadH).coerceAtLeast(4f).coerceAtMost(maxAllowedW),
            heightPx = metrics.inkHeight.coerceAtLeast(4f)
        )
    }

    fun drawTextLayerOnCanvas(
        canvas: Canvas,
        layer: TextLayer,
        effectiveFontSizePx: Float,
        maxWidthPx: Float,
        emojiSourceMode: EmojiSourceMode = EmojiSourceMode.SYSTEM,
        appEmojiFontId: String? = null,
        exactWrapWidthPx: Float? = null,
        fillStyle: LayerFillStyle = layer.fillStyle,
        fillMediaBmp: Bitmap? = null
    ) {
        val startNs = System.nanoTime()
        val meta = metadataIndex[layer.fontId]
        val isPureColorEmojiFont = meta?.classification == FontClassification.COLOR_EMOJI
        val layerAlpha = (layer.opacity * 255f).roundToInt().coerceIn(0, 255)
        val metrics = computeTextInkMetrics(
            layer = layer,
            effectiveFontSizePx = effectiveFontSizePx,
            maxWidthPx = maxWidthPx,
            emojiSourceMode = emojiSourceMode,
            appEmojiFontId = appEmojiFontId,
            exactWrapWidthPx = exactWrapWidthPx
        )

        val textPaint = metrics.textPaint
        val styledText = metrics.styledText
        val layoutWidth = metrics.layoutWidth
        val alignment = metrics.alignment
        val safeLineMult = metrics.safeLineSpacingMult
        val staticLayout = metrics.staticLayout

        val inkCenterX = (metrics.minInkLeft + metrics.maxInkRight) * 0.5f
        val inkCenterY = (metrics.minInkTop + metrics.maxInkBottom) * 0.5f

        canvas.save()
        canvas.translate(-inkCenterX, -inkCenterY)

        if (layer.bgPillEnabled) {
            val padX = effectiveFontSizePx * 0.275f
            val padY = effectiveFontSizePx * 0.175f
            val pillRect = android.graphics.RectF(
                metrics.minInkLeft - padX,
                metrics.minInkTop - padY,
                metrics.maxInkRight + padX,
                metrics.maxInkBottom + padY
            )
            val pillColorInt = layer.bgPillColorArgb.toInt()
            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pillColorInt
                alpha = ((android.graphics.Color.alpha(pillColorInt) / 255f) * layer.opacity * 255f)
                    .roundToInt().coerceIn(0, 255)
            }
            canvas.drawRoundRect(pillRect, effectiveFontSizePx * 0.35f, effectiveFontSizePx * 0.35f, pillPaint)
        }

        if (layer.glowEnabled && android.graphics.Color.alpha(layer.glowColorArgb.toInt()) > 0) {
            val scaleRatio = (effectiveFontSizePx / 36f).coerceAtLeast(0.25f)
            val spreadRatio = layer.glowSpread.coerceIn(0f, 100f) / 100f
            val glowColorInt = layer.glowColorArgb.toInt()
            val glowAlpha = ((android.graphics.Color.alpha(glowColorInt) / 255f) * layer.opacity * 255f)
                .roundToInt().coerceIn(0, 255)
            val glowSpreadW = spreadRatio * 22f * scaleRatio
            val glowBlurRad = (layer.glowSize.coerceIn(0f, 100f) * 0.55f * scaleRatio + 2f * scaleRatio)
                .coerceIn(1.5f, 110f)
            val glowPaint = TextPaint(textPaint).apply {
                if (!isPureColorEmojiFont) {
                    color = glowColorInt
                    alpha = glowAlpha
                    if (glowSpreadW > 0.5f) {
                        style = Paint.Style.FILL_AND_STROKE
                        strokeWidth = glowSpreadW
                        strokeJoin = Paint.Join.ROUND
                        strokeCap = Paint.Cap.ROUND
                    } else {
                        style = Paint.Style.FILL
                    }
                } else {
                    alpha = glowAlpha
                }
                maskFilter = BlurMaskFilter(glowBlurRad, BlurMaskFilter.Blur.NORMAL)
            }
            val glowLayout = StaticLayout.Builder
                .obtain(styledText, 0, styledText.length, glowPaint, layoutWidth)
                .setAlignment(alignment)
                .setLineSpacing(0f, safeLineMult)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .build()
            glowLayout.draw(canvas)
        }

        if (layer.strokeWidth > 0f && !isPureColorEmojiFont) {
            val strokePaint = TextPaint(textPaint).apply {
                style = Paint.Style.STROKE
                color = layer.strokeColorArgb.toInt()
                alpha = ((android.graphics.Color.alpha(layer.strokeColorArgb.toInt()) / 255f) * layer.opacity * 255f)
                    .roundToInt().coerceIn(0, 255)
                strokeWidth = layer.strokeWidth * (effectiveFontSizePx / 36f)
                strokeJoin = Paint.Join.ROUND
                clearShadowLayer()
            }
            val strokeText = buildStyledSpannable(
                text = layer.text,
                layerFontId = layer.fontId,
                layerAlpha = layerAlpha,
                emojiSourceMode = emojiSourceMode,
                appEmojiFontId = appEmojiFontId,
                forStrokePass = true
            )
            val strokeLayout = StaticLayout.Builder
                .obtain(strokeText, 0, strokeText.length, strokePaint, layoutWidth)
                .setAlignment(alignment)
                .setLineSpacing(0f, safeLineMult)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .build()
            strokeLayout.draw(canvas)
        }

        val accent = layer.accent
        val activeEffects = accent.effectiveEnabledEffects()
        val scaleRatio = (effectiveFontSizePx / 36f).coerceAtLeast(0.25f)
        val accentColorInt = accent.accentColorArgb.toInt()
        val accentAlpha = ((android.graphics.Color.alpha(accentColorInt) / 255f) * layer.opacity * 255f)
            .roundToInt().coerceIn(0, 255)
        var drawNormalForeground = true
        var drawReverseBgForeground = false
        var drawReverseOutlineForeground = false

        // 1. Background / Reverse Background (deepest layer, strictly behind shadows/outlines/3D)
        if (LayerAccentMode.REVERSE_BACKGROUND in activeEffects) {
            drawNormalForeground = false
            drawReverseBgForeground = true
            drawTightPerLineContourBackground(
                canvas = canvas,
                layer = layer,
                accent = accent,
                metrics = metrics,
                effectiveFontSizePx = effectiveFontSizePx,
                scaleRatio = scaleRatio,
                accentColorInt = accentColorInt,
                accentAlpha = ((accentAlpha * accent.accentOpacity.coerceIn(0f, 1f))).roundToInt().coerceIn(0, 255)
            )
        } else if (LayerAccentMode.BACKGROUND in activeEffects) {
            drawTightPerLineContourBackground(
                canvas = canvas,
                layer = layer,
                accent = accent,
                metrics = metrics,
                effectiveFontSizePx = effectiveFontSizePx,
                scaleRatio = scaleRatio,
                accentColorInt = accentColorInt,
                accentAlpha = ((accentAlpha * accent.accentOpacity.coerceIn(0f, 1f))).roundToInt().coerceIn(0, 255)
            )
        }

        // 1b. Omnidirectional Soft Flat Shadow (centered at 0,0, behind 3D/Outline/Foreground)
        if (LayerAccentMode.SHADOW in activeEffects) {
            val shColorInt = accent.shadowColorArgb.toInt()
            val shAlpha = ((android.graphics.Color.alpha(shColorInt) / 255f) * layer.opacity * 255f)
                .roundToInt().coerceIn(0, 255)
            if (shAlpha > 0) {
                val thicknessPx = accent.shadowThickness.coerceIn(0f, 40f) * scaleRatio
                val distancePx = accent.shadowDistance.coerceIn(0f, 60f) * scaleRatio
                val shadowMaskText = buildStyledSpannable(
                    text = layer.text.ifEmpty { " " },
                    layerFontId = layer.fontId,
                    layerAlpha = layerAlpha,
                    emojiSourceMode = emojiSourceMode,
                    appEmojiFontId = appEmojiFontId,
                    forStrokePass = false,
                    overrideColorForMask = true
                )
                val outerBlurRad = (distancePx * 0.85f + 1.2f * scaleRatio).coerceIn(0.8f, 120f)
                val outerExpandW = (thicknessPx * 2f + distancePx * 0.44f).coerceAtLeast(0f)
                val outerShadowPaint = TextPaint(textPaint).apply {
                    color = shColorInt
                    alpha = shAlpha
                    colorFilter = PorterDuffColorFilter(shColorInt, PorterDuff.Mode.SRC_IN)
                    if (outerExpandW > 0.5f) {
                        style = Paint.Style.FILL_AND_STROKE
                        strokeWidth = outerExpandW
                        strokeJoin = Paint.Join.ROUND
                        strokeCap = Paint.Cap.ROUND
                    } else {
                        style = Paint.Style.FILL
                    }
                    maskFilter = BlurMaskFilter(outerBlurRad, BlurMaskFilter.Blur.NORMAL)
                    clearShadowLayer()
                }
                StaticLayout.Builder
                    .obtain(shadowMaskText, 0, shadowMaskText.length, outerShadowPaint, layoutWidth)
                    .setAlignment(alignment)
                    .setLineSpacing(0f, safeLineMult)
                    .setIncludePad(false)
                    .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                    .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                    .build()
                    .draw(canvas)

                if (distancePx > 4f * scaleRatio) {
                    val innerBlurRad = (distancePx * 0.36f + 1.0f * scaleRatio).coerceIn(0.8f, 60f)
                    val innerExpandW = (thicknessPx * 2f).coerceAtLeast(0f)
                    val innerShadowPaint = TextPaint(textPaint).apply {
                        color = shColorInt
                        alpha = (shAlpha * 0.62f).roundToInt().coerceIn(0, 255)
                        colorFilter = PorterDuffColorFilter(shColorInt, PorterDuff.Mode.SRC_IN)
                        if (innerExpandW > 0.5f) {
                            style = Paint.Style.FILL_AND_STROKE
                            strokeWidth = innerExpandW
                            strokeJoin = Paint.Join.ROUND
                            strokeCap = Paint.Cap.ROUND
                        } else {
                            style = Paint.Style.FILL
                        }
                        maskFilter = BlurMaskFilter(innerBlurRad, BlurMaskFilter.Blur.NORMAL)
                        clearShadowLayer()
                    }
                    StaticLayout.Builder
                        .obtain(shadowMaskText, 0, shadowMaskText.length, innerShadowPaint, layoutWidth)
                        .setAlignment(alignment)
                        .setLineSpacing(0f, safeLineMult)
                        .setIncludePad(false)
                        .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                        .build()
                        .draw(canvas)
                }
            }
        }

        // 2. 3D Extrusion
        if (LayerAccentMode.THREE_D in activeEffects) {
            drawThreeDExtrusionAccent(
                canvas = canvas,
                layer = layer,
                accent = accent,
                baseTextPaint = textPaint,
                metrics = metrics,
                layoutWidth = layoutWidth,
                alignment = alignment,
                safeLineMult = safeLineMult,
                inkCenterX = inkCenterX,
                inkCenterY = inkCenterY,
                scaleRatio = scaleRatio,
                emojiSourceMode = emojiSourceMode,
                appEmojiFontId = appEmojiFontId,
                layerAlpha = layerAlpha,
                fillStyle = fillStyle,
                fillMediaBmp = fillMediaBmp
            )
        }

        // 5. Outline / Reverse Outline
        val resolvedOutlineAlpha = ((accentAlpha * accent.accentOpacity.coerceIn(0f, 1f))).roundToInt().coerceIn(0, 255)
        if (LayerAccentMode.REVERSE_OUTLINE in activeEffects && !isPureColorEmojiFont) {
            drawNormalForeground = false
            drawReverseOutlineForeground = true
            val outPaint = TextPaint(textPaint).apply {
                style = Paint.Style.STROKE
                color = accentColorInt
                alpha = resolvedOutlineAlpha
                strokeWidth = (accent.outlineWidth.coerceIn(0.5f, 40f) * scaleRatio * 2f)
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                clearShadowLayer()
            }
            val revStrokeText = buildStyledSpannable(
                text = layer.text,
                layerFontId = layer.fontId,
                layerAlpha = layerAlpha,
                emojiSourceMode = emojiSourceMode,
                appEmojiFontId = appEmojiFontId,
                forStrokePass = true
            )
            StaticLayout.Builder
                .obtain(revStrokeText, 0, revStrokeText.length, outPaint, layoutWidth)
                .setAlignment(alignment)
                .setLineSpacing(0f, safeLineMult)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .build()
                .draw(canvas)
        } else if (LayerAccentMode.OUTLINE in activeEffects && !isPureColorEmojiFont && accent.outlineWidth > 0.05f) {
            val outPaint = TextPaint(textPaint).apply {
                style = Paint.Style.STROKE
                color = accentColorInt
                alpha = resolvedOutlineAlpha
                strokeWidth = (accent.outlineWidth.coerceIn(0f, 120f) * scaleRatio * 2f)
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                clearShadowLayer()
            }
            val outText = buildStyledSpannable(
                text = layer.text,
                layerFontId = layer.fontId,
                layerAlpha = layerAlpha,
                emojiSourceMode = emojiSourceMode,
                appEmojiFontId = appEmojiFontId,
                forStrokePass = true
            )
            StaticLayout.Builder
                .obtain(outText, 0, outText.length, outPaint, layoutWidth)
                .setAlignment(alignment)
                .setLineSpacing(0f, safeLineMult)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .build()
                .draw(canvas)
        }

        // 4. Foreground (with optional Fill Color / Texture strictly masked to text glyphs)
        val hasActiveFill = fillStyle.fillColorArgb != null ||
            (fillStyle.hasActiveTexture() && fillMediaBmp != null && !fillMediaBmp.isRecycled)
        if (drawReverseOutlineForeground || drawReverseBgForeground) {
            val revFillPaint = TextPaint(textPaint).apply {
                style = Paint.Style.FILL
                color = contrastingFillColor(accentColorInt)
                alpha = layerAlpha
                clearShadowLayer()
            }
            StaticLayout.Builder
                .obtain(styledText, 0, styledText.length, revFillPaint, layoutWidth)
                .setAlignment(alignment)
                .setLineSpacing(0f, safeLineMult)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .build()
                .draw(canvas)
        } else if (drawNormalForeground) {
            val presetPad = PresetStyleRenderer.measureExtraPadPx(layer.preset, scaleRatio)
            drawForegroundGlyphsWithFill(
                canvas = canvas,
                layer = layer,
                isPureColorEmojiFont = isPureColorEmojiFont,
                styledText = styledText,
                staticLayout = staticLayout,
                textPaint = textPaint,
                layoutWidth = layoutWidth,
                alignment = alignment,
                effectiveFontSizePx = effectiveFontSizePx,
                layerAlpha = layerAlpha,
                safeLineMult = safeLineMult,
                metrics = metrics,
                fillStyle = fillStyle,
                fillMediaBmp = fillMediaBmp,
                presetPadPx = presetPad,
                hasActiveFill = hasActiveFill
            )
        }
        canvas.restore()

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        lastRasterMs = elapsedMs
        totalRasterMs += elapsedMs
        rasterCount++
        lastRequestedPx = effectiveFontSizePx.roundToInt()
        lastRenderedPx = effectiveFontSizePx.roundToInt()
    }

    private fun drawForegroundGlyphsWithFill(
        canvas: Canvas,
        layer: TextLayer,
        isPureColorEmojiFont: Boolean,
        styledText: SpannableStringBuilder,
        staticLayout: StaticLayout,
        textPaint: TextPaint,
        layoutWidth: Int,
        alignment: Layout.Alignment,
        effectiveFontSizePx: Float,
        layerAlpha: Int,
        safeLineMult: Float,
        metrics: TextInkMetrics,
        fillStyle: LayerFillStyle,
        fillMediaBmp: Bitmap?,
        presetPadPx: Float,
        hasActiveFill: Boolean
    ) {
        if (!hasActiveFill) {
            if (layer.preset != TextStylePreset.NONE && !isPureColorEmojiFont) {
                PresetStyleRenderer.drawStyledText(
                    canvas = canvas,
                    rawText = layer.text,
                    styledText = styledText,
                    basePaint = textPaint,
                    layoutWidth = layoutWidth,
                    alignment = alignment,
                    fontSizePx = effectiveFontSizePx,
                    layerAlpha = layerAlpha,
                    preset = layer.preset,
                    lineSpacingMultiplier = safeLineMult
                )
            } else {
                synchronized(metrics) {
                    staticLayout.draw(canvas)
                }
            }
            return
        }

        val pad = presetPadPx + 12f
        val rect = RectF(
            metrics.minInkLeft - pad,
            metrics.minInkTop - pad,
            metrics.maxInkRight + pad,
            metrics.maxInkBottom + pad
        )
        val sc = canvas.saveLayer(rect, null)
        if (layer.preset != TextStylePreset.NONE && !isPureColorEmojiFont) {
            PresetStyleRenderer.drawStyledText(
                canvas = canvas,
                rawText = layer.text,
                styledText = styledText,
                basePaint = textPaint,
                layoutWidth = layoutWidth,
                alignment = alignment,
                fontSizePx = effectiveFontSizePx,
                layerAlpha = layerAlpha,
                preset = layer.preset,
                lineSpacingMultiplier = safeLineMult
            )
        } else {
            synchronized(metrics) {
                staticLayout.draw(canvas)
            }
        }

        fillStyle.fillColorArgb?.let { colArgb ->
            val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colArgb.toInt()
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            }
            canvas.drawRect(rect, cp)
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
                val targetW = metrics.inkWidth.coerceAtLeast(16f)
                val targetH = metrics.inkHeight.coerceAtLeast(16f)
                val coverScale = max(targetW / mw, targetH / mh)
                val cx = metrics.minInkLeft + targetW * (0.5f + fillStyle.fillMediaOffsetX)
                val cy = metrics.minInkTop + targetH * (0.5f + fillStyle.fillMediaOffsetY)
                val m = Matrix().apply {
                    postTranslate(-mw * 0.5f, -mh * 0.5f)
                    postScale(coverScale * fillStyle.fillMediaScale, coverScale * fillStyle.fillMediaScale)
                    postRotate(fillStyle.fillMediaRotationDeg)
                    postTranslate(cx, cy)
                }
                canvas.drawBitmap(fillMediaBmp, m, mediaPaint)
            }
        }
        canvas.restoreToCount(sc)
    }

    private fun drawTightPerLineContourBackground(
        canvas: Canvas,
        layer: TextLayer,
        accent: LayerAccentStyle,
        metrics: TextInkMetrics,
        effectiveFontSizePx: Float,
        scaleRatio: Float,
        accentColorInt: Int,
        accentAlpha: Int
    ) {
        if (accentAlpha <= 0) return
        val basePad = accent.bgPadding.coerceIn(0f, 260f)
        val padX = basePad * scaleRatio
        val padY = basePad * 0.62f * scaleRatio
        val cornerPx = (accent.bgCornerRadius * scaleRatio).coerceAtLeast(0f)

        val staticLayout = metrics.staticLayout
        val textPaint = metrics.textPaint
        val fm = textPaint.fontMetrics
        val tmpRect = Rect()
        val safeLetterSpacing = textPaint.letterSpacing
        val safeWordSpacing = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            textPaint.wordSpacing
        } else 0f
        val rawText = layer.text.ifEmpty { " " }

        val lineRects = mutableListOf<RectF>()
        for (i in 0 until staticLayout.lineCount) {
            val startIdx = staticLayout.getLineStart(i).coerceIn(0, rawText.length)
            val endIdx = staticLayout.getLineEnd(i).coerceIn(startIdx, rawText.length)
            val lineTrimmed = rawText.substring(startIdx, endIdx).trimEnd('\n', '\r', ' ', '\t')
            if (lineTrimmed.isEmpty()) continue

            val rawL = staticLayout.getLineLeft(i)
            val rawR = staticLayout.getLineRight(i)
            val contentW = staticLayout.getLineMax(i).coerceAtLeast(2f)
            val (visL, visR) = when (layer.align) {
                TextAlignOption.LEFT -> rawL to (rawL + contentW)
                TextAlignOption.RIGHT -> (rawR - contentW) to rawR
                TextAlignOption.CENTER -> {
                    val mid = (rawL + rawR) * 0.5f
                    (mid - contentW * 0.5f) to (mid + contentW * 0.5f)
                }
            }

            val lineHasEmoji = segmentEmojiRuns(lineTrimmed).any { it.isEmoji }
            var inkL = visL
            var inkR = visR
            if (!lineHasEmoji && !layer.isItalic && safeLetterSpacing == 0f && safeWordSpacing == 0f) {
                textPaint.getTextBounds(lineTrimmed, 0, lineTrimmed.length, tmpRect)
                val adv = textPaint.measureText(lineTrimmed)
                val lsb = tmpRect.left.toFloat().coerceAtLeast(0f)
                val rsb = (adv - tmpRect.right.toFloat()).coerceAtLeast(0f)
                if (visR - visL > lsb + rsb + 2f) {
                    inkL = visL + lsb
                    inkR = visR - rsb
                }
            } else if (safeLetterSpacing != 0f || safeWordSpacing != 0f) {
                val lineAdv = textPaint.measureText(lineTrimmed)
                val effW = maxOf(contentW, lineAdv)
                when (layer.align) {
                    TextAlignOption.LEFT -> {
                        inkL = rawL
                        inkR = rawL + effW
                    }
                    TextAlignOption.RIGHT -> {
                        inkR = rawR
                        inkL = rawR - effW
                    }
                    TextAlignOption.CENTER -> {
                        val mid = (rawL + rawR) * 0.5f
                        inkL = mid - effW * 0.5f
                        inkR = mid + effW * 0.5f
                    }
                }
            }

            val baseline = staticLayout.getLineBaseline(i).toFloat()
            textPaint.getTextBounds(lineTrimmed, 0, lineTrimmed.length, tmpRect)
            var lineTop = if (tmpRect.height() > 0) baseline + tmpRect.top.toFloat() else baseline + fm.ascent * 0.85f
            var lineBottom = if (tmpRect.height() > 0) baseline + tmpRect.bottom.toFloat() else baseline + fm.descent * 0.5f
            if (lineHasEmoji) {
                lineTop = min(lineTop, baseline + fm.ascent * 0.90f)
                lineBottom = max(lineBottom, baseline + fm.descent * 0.90f)
            }
            if (layer.isUnderline) {
                lineBottom = max(lineBottom, baseline + effectiveFontSizePx * 0.16f)
            }

            lineRects.add(RectF(inkL - padX, lineTop - padY, inkR + padX, lineBottom + padY))
        }

        if (lineRects.isEmpty()) {
            lineRects.add(
                RectF(
                    metrics.minInkLeft - padX,
                    metrics.minInkTop - padY,
                    metrics.maxInkRight + padX,
                    metrics.maxInkBottom + padY
                )
            )
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorInt
            alpha = accentAlpha
        }

        if (lineRects.size == 1) {
            val r = lineRects[0]
            val safeCorner = cornerPx.coerceIn(0f, min(r.width(), r.height()) * 0.5f)
            canvas.drawRoundRect(r, safeCorner, safeCorner, bgPaint)
            return
        }

        val edgeSnapThreshold = max(padX * 0.25f, min(cornerPx * 0.55f, effectiveFontSizePx * 0.16f))
        val bridgeMaxGap = max(padY * 1.6f, effectiveFontSizePx * 0.45f * metrics.safeLineSpacingMult)

        for (idx in 0 until lineRects.size - 1) {
            val cur = lineRects[idx]
            val nxt = lineRects[idx + 1]
            if (abs(cur.left - nxt.left) <= edgeSnapThreshold) {
                val snappedL = min(cur.left, nxt.left)
                cur.left = snappedL
                nxt.left = snappedL
            }
            if (abs(cur.right - nxt.right) <= edgeSnapThreshold) {
                val snappedR = max(cur.right, nxt.right)
                cur.right = snappedR
                nxt.right = snappedR
            }
            if (nxt.top <= cur.bottom + bridgeMaxGap && cur.right > nxt.left && nxt.right > cur.left) {
                val midY = (cur.bottom + nxt.top) * 0.5f
                cur.bottom = max(cur.bottom, midY + 1f)
                nxt.top = min(nxt.top, midY - 1f)
            }
        }

        val unionPath = android.graphics.Path()
        for (rect in lineRects) {
            val rectPath = android.graphics.Path().apply {
                addRect(rect, android.graphics.Path.Direction.CW)
            }
            if (unionPath.isEmpty) {
                unionPath.set(rectPath)
            } else {
                unionPath.op(rectPath, android.graphics.Path.Op.UNION)
            }
        }

        if (cornerPx > 0.5f) {
            val minLineDim = lineRects.minOf { min(it.width(), it.height()) }
            val effectiveCorner = cornerPx.coerceIn(0f, max(4f, minLineDim * 0.6f))
            bgPaint.pathEffect = android.graphics.CornerPathEffect(effectiveCorner)
        }
        canvas.drawPath(unionPath, bgPaint)
    }

    private fun drawThreeDExtrusionAccent(
        canvas: Canvas,
        layer: TextLayer,
        accent: LayerAccentStyle,
        baseTextPaint: TextPaint,
        metrics: TextInkMetrics,
        layoutWidth: Int,
        alignment: Layout.Alignment,
        safeLineMult: Float,
        inkCenterX: Float,
        inkCenterY: Float,
        scaleRatio: Float,
        emojiSourceMode: EmojiSourceMode,
        appEmojiFontId: String?,
        layerAlpha: Int,
        fillStyle: LayerFillStyle,
        fillMediaBmp: Bitmap?
    ) {
        val depthPx = (accent.threeDDepth.coerceIn(0f, 160f) * scaleRatio)
        val threeDAlphaRatio = accent.threeDOpacity.coerceIn(0f, 1f) * layer.opacity.coerceIn(0f, 1f)
        val baseThreeDAlpha = (threeDAlphaRatio * 255f).roundToInt().coerceIn(0, 255)
        if (baseThreeDAlpha <= 0 && accent.threeDRimWidth <= 0.1f) return

        val rawText = layer.text.ifEmpty { " " }
        val maskText = buildStyledSpannable(
            text = rawText,
            layerFontId = layer.fontId,
            layerAlpha = layerAlpha,
            emojiSourceMode = emojiSourceMode,
            appEmojiFontId = appEmojiFontId,
            forStrokePass = false,
            overrideColorForMask = true
        )

        val blurPx = when {
            accent.threeDType == ThreeDStyleType.SHADOW_3D ->
                max(accent.threeDBlur.coerceIn(0f, 45f), 3.5f) * scaleRatio
            accent.threeDBlur > 0.4f ->
                accent.threeDBlur.coerceIn(0f, 45f) * scaleRatio
            else -> 0f
        }.coerceIn(0f, 95f)

        val rad = Math.toRadians(accent.threeDAngleDeg.toDouble())
        val dxUnit = cos(rad).toFloat()
        val dyUnit = sin(rad).toFloat()
        val darken = accent.threeDDarken.coerceIn(0f, 1f)
        val frontSeedRgb = (fillStyle.fillColorArgb?.toInt() ?: layer.colorArgb.toInt()) or (0xFF shl 24)
        val color1Rgb = (accent.threeDColorArgb.toInt() or (0xFF shl 24))
        val color2Rgb = (accent.threeDGradientEndArgb.toInt() or (0xFF shl 24))

        val hasTexturedAuto = (accent.threeDColorMode == ThreeDColorMode.AUTO) &&
            fillStyle.hasActiveTexture() &&
            fillMediaBmp != null &&
            !fillMediaBmp.isRecycled &&
            fillStyle.fillMediaOpacity > 0.01f

        val textureShader = if (hasTexturedAuto && fillMediaBmp != null) {
            val mw = fillMediaBmp.width.coerceAtLeast(1).toFloat()
            val mh = fillMediaBmp.height.coerceAtLeast(1).toFloat()
            val targetW = metrics.inkWidth.coerceAtLeast(16f)
            val targetH = metrics.inkHeight.coerceAtLeast(16f)
            val coverScale = max(targetW / mw, targetH / mh)
            val cx = metrics.minInkLeft + targetW * (0.5f + fillStyle.fillMediaOffsetX)
            val cy = metrics.minInkTop + targetH * (0.5f + fillStyle.fillMediaOffsetY)
            val texMatrix = Matrix().apply {
                postTranslate(-mw * 0.5f, -mh * 0.5f)
                postScale(coverScale * fillStyle.fillMediaScale, coverScale * fillStyle.fillMediaScale)
                postRotate(fillStyle.fillMediaRotationDeg)
                postTranslate(cx, cy)
            }
            BitmapShader(fillMediaBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(texMatrix)
            }
        } else null

        if (depthPx > 0.25f && baseThreeDAlpha > 0) {
            val useBlur = blurPx > 0.5f
            val stepPaint = TextPaint(baseTextPaint).apply {
                style = Paint.Style.FILL
                clearShadowLayer()
                if (useBlur) {
                    maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
                }
                if (textureShader != null) {
                    shader = textureShader
                }
            }
            val stepLayout = StaticLayout.Builder
                .obtain(maskText, 0, maskText.length, stepPaint, layoutWidth)
                .setAlignment(alignment)
                .setLineSpacing(0f, safeLineMult)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .build()

            val steps = when {
                accent.threeDType == ThreeDStyleType.STACKED ->
                    (depthPx / (3.8f * scaleRatio)).roundToInt().coerceIn(3, 14)
                useBlur ->
                    ceil((depthPx / 4.5f).toDouble()).toInt().coerceIn(4, 10)
                else ->
                    ceil((depthPx / 2.2f).toDouble()).toInt().coerceIn(4, 36)
            }

            val shadeMatrix = if (textureShader != null) ColorMatrix() else null

            for (i in steps downTo 1) {
                val t = i.toFloat() / steps.toFloat()
                val shadeFactor = when {
                    accent.threeDColorMode == ThreeDColorMode.AUTO ->
                        (0.24f + darken * 0.68f * (0.35f + 0.65f * t)).coerceIn(0f, 0.96f)
                    accent.threeDType == ThreeDStyleType.STACKED ->
                        (darken * (0.15f + 0.85f * t) + if (i % 2 == 0) 0.14f else 0f).coerceIn(0f, 0.96f)
                    else ->
                        (darken * (0.20f + 0.80f * t)).coerceIn(0f, 0.96f)
                }

                val stepAlpha = if (accent.threeDType == ThreeDStyleType.SHADOW_3D) {
                    (baseThreeDAlpha * (1f - 0.65f * t)).roundToInt().coerceIn(0, 255)
                } else {
                    baseThreeDAlpha
                }

                if (textureShader != null && shadeMatrix != null) {
                    val gain = (1f - shadeFactor).coerceIn(0.04f, 1f)
                    shadeMatrix.setScale(gain, gain, gain, 1f)
                    stepPaint.colorFilter = ColorMatrixColorFilter(shadeMatrix)
                    stepPaint.alpha = stepAlpha
                } else {
                    val baseRgb = when (accent.threeDColorMode) {
                        ThreeDColorMode.AUTO -> frontSeedRgb
                        ThreeDColorMode.SOLID -> color1Rgb
                        ThreeDColorMode.GRADIENT -> ColorUtils.blendARGB(color1Rgb, color2Rgb, t)
                    }
                    val stepRgb = if (shadeFactor > 0.005f) {
                        ColorUtils.blendARGB(baseRgb, android.graphics.Color.BLACK, shadeFactor)
                    } else {
                        baseRgb
                    }
                    stepPaint.color = stepRgb
                    stepPaint.alpha = stepAlpha
                }

                canvas.save()
                canvas.translate(dxUnit * depthPx * t, dyUnit * depthPx * t)
                if (accent.threeDType == ThreeDStyleType.PERSPECTIVE) {
                    val shrink = (1f - accent.threeDPerspective.coerceIn(0f, 1f) * 0.36f * t).coerceAtLeast(0.45f)
                    canvas.scale(shrink, shrink, inkCenterX, inkCenterY)
                }
                stepLayout.draw(canvas)
                canvas.restore()
            }
        }

        if (accent.threeDRimWidth > 0.1f) {
            val rimColorInt = accent.threeDRimColorArgb.toInt()
            val rimAlpha = ((android.graphics.Color.alpha(rimColorInt) / 255f) * layer.opacity * 255f)
                .roundToInt().coerceIn(0, 255)
            val rimPaint = TextPaint(baseTextPaint).apply {
                style = Paint.Style.STROKE
                color = rimColorInt
                alpha = rimAlpha
                strokeWidth = accent.threeDRimWidth.coerceIn(0f, 20f) * scaleRatio * 2f
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                clearShadowLayer()
            }
            val rimText = buildStyledSpannable(
                text = rawText,
                layerFontId = layer.fontId,
                layerAlpha = layerAlpha,
                emojiSourceMode = emojiSourceMode,
                appEmojiFontId = appEmojiFontId,
                forStrokePass = true
            )
            StaticLayout.Builder
                .obtain(rimText, 0, rimText.length, rimPaint, layoutWidth)
                .setAlignment(alignment)
                .setLineSpacing(0f, safeLineMult)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .build()
                .draw(canvas)
        }
    }

    private fun contrastingFillColor(accentColorInt: Int): Int {
        val r = android.graphics.Color.red(accentColorInt)
        val g = android.graphics.Color.green(accentColorInt)
        val b = android.graphics.Color.blue(accentColorInt)
        val luma = 0.299 * r + 0.587 * g + 0.114 * b
        return if (luma >= 128.0) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }

    /**
     * Draws a crisp resolution-independent vector specimen centered on the given Canvas.
     * Used by the interactive font inspector zoom dialog so magnification never relies on a low-res bitmap,
     * while rendering CBDT/CBLC bitmap color emojis from their native decoded strikes when [fontId] is supplied.
     */
    fun drawSampleTextVector(
        canvas: Canvas,
        typeface: Typeface,
        isPureColorEmojiFont: Boolean,
        text: String,
        fontSizePx: Float,
        maxWidthPx: Float,
        colorArgb: Int,
        fontId: String? = null
    ) {
        val alphaInt = if (isPureColorEmojiFont) 255 else android.graphics.Color.alpha(colorArgb).coerceIn(0, 255)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            this.typeface = typeface
            this.textSize = fontSizePx.coerceAtLeast(8f)
            this.color = if (isPureColorEmojiFont) android.graphics.Color.WHITE else colorArgb
            if (fontSizePx > 48f) {
                this.hinting = Paint.HINTING_OFF
            }
        }
        val renderedText: CharSequence = if (!fontId.isNullOrBlank()) {
            buildStyledSpannable(
                text = text,
                layerFontId = fontId,
                layerAlpha = alphaInt,
                emojiSourceMode = EmojiSourceMode.SYSTEM
            )
        } else {
            text
        }
        val layoutWidth = maxWidthPx.roundToInt().coerceAtLeast(64)
        val layout = StaticLayout.Builder
            .obtain(renderedText, 0, renderedText.length, paint, layoutWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(true)
            .build()
        canvas.save()
        canvas.translate(-layoutWidth / 2f, -layout.height / 2f)
        layout.draw(canvas)
        canvas.restore()
    }

    fun buildStyledSpannable(
        text: String,
        layerFontId: String,
        layerAlpha: Int = 255,
        emojiSourceMode: EmojiSourceMode = EmojiSourceMode.SYSTEM,
        appEmojiFontId: String? = null,
        forStrokePass: Boolean = false,
        overrideColorForMask: Boolean = false
    ): SpannableStringBuilder {
        val builder = SpannableStringBuilder(text)
        if (text.isEmpty()) return builder

        val segments = segmentEmojiRuns(text)
        val layerMeta = metadataIndex[layerFontId]
        val useAppFont = emojiSourceMode == EmojiSourceMode.APPLICATION && !appEmojiFontId.isNullOrBlank()
        val resolvedEmojiFontId = if (useAppFont) appEmojiFontId else null
        val emojiMeta = resolvedEmojiFontId?.let { metadataIndex[it] }

        val activeCbdtFontId: String?
        val activeCbdtPath: String?
        if (useAppFont && resolvedEmojiFontId != null && emojiMeta?.colorTableType == ColorTableType.CBDT_CBLC) {
            activeCbdtFontId = resolvedEmojiFontId
            activeCbdtPath = (emojiMeta.renderablePath ?: emojiMeta.storagePath).takeIf { it.isNotBlank() }
        } else if ((!useAppFont || resolvedEmojiFontId == layerFontId) && layerMeta?.colorTableType == ColorTableType.CBDT_CBLC) {
            activeCbdtFontId = layerFontId
            activeCbdtPath = (layerMeta.renderablePath ?: layerMeta.storagePath).takeIf { it.isNotBlank() }
        } else {
            activeCbdtFontId = null
            activeCbdtPath = null
        }

        val emojiTypeface = if (resolvedEmojiFontId != null) getTypeface(resolvedEmojiFontId) else Typeface.DEFAULT
        val preserveColor = if (!useAppFont) {
            true
        } else {
            emojiMeta?.classification == FontClassification.COLOR_EMOJI ||
                (emojiMeta?.colorTableType != null && emojiMeta.colorTableType != ColorTableType.NONE)
        }

        for (seg in segments) {
            if (!seg.isEmoji) continue
            val canAttachCustomTypefaceSpan = !(useAppFont && resolvedEmojiFontId == layerFontId)

            if (activeCbdtFontId != null && activeCbdtPath != null) {
                val segText = text.substring(seg.start, seg.end)
                val bi = BreakIterator.getCharacterInstance()
                bi.setText(segText)
                var cStart = bi.first()
                var cEnd = bi.next()
                var fallbackRunStart = -1

                while (cEnd != BreakIterator.DONE) {
                    val cluster = segText.substring(cStart, cEnd)
                    val absStart = seg.start + cStart
                    val absEnd = seg.start + cEnd
                    if (cbdtEmojiDecoder.hasGlyphForCluster(activeCbdtFontId, activeCbdtPath, cluster)) {
                        if (fallbackRunStart >= 0 && canAttachCustomTypefaceSpan) {
                            builder.setSpan(
                                CustomEmojiFontSpan(
                                    emojiTypeface = emojiTypeface,
                                    preserveOriginalColor = preserveColor,
                                    transparentForStrokePass = forStrokePass,
                                    overrideColorForMask = overrideColorForMask,
                                    layerAlpha = layerAlpha
                                ),
                                fallbackRunStart,
                                absStart,
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                            fallbackRunStart = -1
                        }
                        builder.setSpan(
                            CbdtEmojiSpan(
                                decoder = cbdtEmojiDecoder,
                                fontId = activeCbdtFontId,
                                fontFilePath = activeCbdtPath,
                                cluster = cluster,
                                forStrokePass = forStrokePass,
                                overrideColorForMask = overrideColorForMask,
                                layerAlpha = layerAlpha
                            ),
                            absStart,
                            absEnd,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    } else if (fallbackRunStart < 0) {
                        fallbackRunStart = absStart
                    }
                    cStart = cEnd
                    cEnd = bi.next()
                }

                if (fallbackRunStart >= 0 && canAttachCustomTypefaceSpan) {
                    builder.setSpan(
                        CustomEmojiFontSpan(
                            emojiTypeface = emojiTypeface,
                            preserveOriginalColor = preserveColor,
                            transparentForStrokePass = forStrokePass,
                            overrideColorForMask = overrideColorForMask,
                            layerAlpha = layerAlpha
                        ),
                        fallbackRunStart,
                        seg.end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            } else if (canAttachCustomTypefaceSpan) {
                builder.setSpan(
                    CustomEmojiFontSpan(
                        emojiTypeface = emojiTypeface,
                        preserveOriginalColor = preserveColor,
                        transparentForStrokePass = forStrokePass,
                        overrideColorForMask = overrideColorForMask,
                        layerAlpha = layerAlpha
                    ),
                    seg.start,
                    seg.end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        return builder
    }

    fun getOrRenderGlyphBitmap(
        fontId: String,
        text: String,
        targetFontPx: Int,
        colorArgb: Long = 0xFFFFFFFF,
        strokeColorArgb: Long = 0xFF000000,
        strokeWidth: Float = 0f,
        isBold: Boolean = false,
        isItalic: Boolean = false,
        glowEnabled: Boolean = false
    ): Bitmap {
        val clampedPx = targetFontPx.coerceIn(16, 1024)
        val bucketPx = ((clampedPx + 15) / 16) * 16
        val key = GlyphCacheKey(
            fontId = fontId,
            text = text,
            targetBucketPx = bucketPx,
            colorArgb = colorArgb,
            strokeColorArgb = strokeColorArgb,
            strokeWidth = strokeWidth,
            isBold = isBold,
            isItalic = isItalic,
            glowEnabled = glowEnabled
        )

        lastRequestedPx = clampedPx
        val existing = glyphCache.get(key)
        if (existing != null && existing.renderedPx >= clampedPx) {
            cacheHits++
            lastRenderedPx = existing.renderedPx
            return existing.bitmap
        }

        cacheMisses++
        val startNs = System.nanoTime()
        val meta = metadataIndex[fontId]
        val isColorEmoji = meta?.classification == FontClassification.COLOR_EMOJI
        val baseTypeface = getTypeface(fontId)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            this.typeface = baseTypeface
            this.isFakeBoldText = isBold
            this.textSkewX = if (isItalic) -0.22f else 0f
            this.textSize = bucketPx.toFloat()
            this.color = if (isColorEmoji) android.graphics.Color.WHITE else colorArgb.toInt()
        }

        val fm = paint.fontMetrics
        val lineHeight = ceil((fm.descent - fm.ascent).toDouble()).toInt().coerceAtLeast(bucketPx)
        val lines = text.split("\n").ifEmpty { listOf(" ") }
        val maxLineW = lines.maxOfOrNull { ceil(paint.measureText(it).toDouble()).toInt() }
            ?.coerceAtLeast(bucketPx) ?: bucketPx
        val pad = (bucketPx * 0.25f).roundToInt().coerceAtLeast(12)
        val bmpW = (maxLineW + pad * 2).coerceIn(32, 2048)
        val bmpH = (lineHeight * lines.size + pad * 2).coerceIn(32, 2048)

        val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        var y = pad - fm.ascent
        for (line in lines) {
            if (strokeWidth > 0f && !isColorEmoji) {
                val sp = Paint(paint).apply {
                    style = Paint.Style.STROKE
                    color = strokeColorArgb.toInt()
                    this.strokeWidth = strokeWidth * (bucketPx / 36f)
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawText(line, pad.toFloat(), y, sp)
            }
            canvas.drawText(line, pad.toFloat(), y, paint)
            y += lineHeight
        }

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        lastRasterMs = elapsedMs
        totalRasterMs += elapsedMs
        rasterCount++
        lastRenderedPx = bucketPx

        val entry = CachedGlyph(bitmap, bucketPx, bitmap.allocationByteCount)
        glyphCache.put(key, entry)
        return bitmap
    }

    fun getDiagnosticsSnapshot(includePerFontDetails: Boolean = true): FontDiagnosticsSnapshot {
        val all = metadataIndex.values
        var bundled = 0
        var imported = 0
        var emoji = 0
        for (f in all) {
            if (f.source == FontSource.BUNDLED) bundled++ else imported++
            if (f.classification == FontClassification.COLOR_EMOJI ||
                f.classification == FontClassification.MIXED_TEXT_COLOR_EMOJI
            ) {
                emoji++
            }
        }
        val details = if (includePerFontDetails) {
            all.take(150).map { f ->
                val strikes = if (f.bitmapStrikePpem.isNotEmpty()) " • strikes=${f.bitmapStrikePpem.joinToString("/")}px" else ""
                "${f.displayName}: ${f.classification.badgeName} (${f.colorTableType.label}, ${f.glyphCount} glyphs$strikes)"
            }
        } else {
            emptyList()
        }
        val cbdtStats = cbdtEmojiDecoder.getCacheStats()
        return FontDiagnosticsSnapshot(
            totalFonts = all.size,
            bundledCount = bundled,
            importedCount = imported,
            colorEmojiCount = emoji,
            cacheHitCount = cacheHits + cbdtStats.hitCount,
            cacheMissCount = cacheMisses + cbdtStats.missCount,
            cacheMemoryBytes = glyphCache.size() + cbdtStats.memoryBytes,
            cacheMaxBytes = maxCacheBytes + cbdtStats.maxBytes,
            cacheEntryCount = glyphCache.snapshot().size + cbdtStats.entryCount,
            lastRasterizationMs = if (cbdtStats.lastDecodeMs > 0.0) cbdtStats.lastDecodeMs else lastRasterMs,
            avgRasterizationMs = if (rasterCount > 0) totalRasterMs / rasterCount else cbdtStats.avgDecodeMs,
            lastRequestedPx = if (cbdtStats.lastRequestedPx > 0) cbdtStats.lastRequestedPx else lastRequestedPx,
            lastRenderedPx = if (cbdtStats.lastRenderedPx > 0) cbdtStats.lastRenderedPx else lastRenderedPx,
            activeFontDiagnostics = details
        )
    }

    companion object {
        fun segmentEmojiRuns(text: String): List<EmojiSpanSegment> {
            if (text.isEmpty()) return emptyList()
            val segments = mutableListOf<EmojiSpanSegment>()
            var idx = 0
            var currentStart = 0
            var currentEmoji: Boolean? = null

            while (idx < text.length) {
                val cp = text.codePointAt(idx)
                val charCount = Character.charCount(cp)
                val isModOrJoin = cp == 0x200D || cp == 0xFE0F || cp == 0xFE0E ||
                    cp in 0x1F3FB..0x1F3FF || cp == 0x20E3
                val isEmojiCp = isEmojiCodePoint(cp) || (isModOrJoin && currentEmoji == true)

                if (currentEmoji == null) {
                    currentEmoji = isEmojiCp
                    currentStart = idx
                } else if (currentEmoji != isEmojiCp) {
                    segments.add(EmojiSpanSegment(currentStart, idx, currentEmoji))
                    currentEmoji = isEmojiCp
                    currentStart = idx
                }
                idx += charCount
            }
            if (currentEmoji != null && currentStart < text.length) {
                segments.add(EmojiSpanSegment(currentStart, text.length, currentEmoji))
            }
            return segments
        }

        private fun isEmojiCodePoint(cp: Int): Boolean {
            return cp in 0x1F000..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp in 0x2300..0x23FF ||
                cp in 0x2B00..0x2BFF ||
                cp in 0x1F1E6..0x1F1FF ||
                cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049 ||
                cp == 0x2122 || cp == 0x2139 || cp in 0x2194..0x21AA ||
                cp in 0x25AA..0x25FE || cp in 0x2934..0x2935 || cp in 0x3030..0x3299
        }
    }
}
