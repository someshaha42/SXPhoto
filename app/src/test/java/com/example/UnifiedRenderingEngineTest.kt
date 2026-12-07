package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.text.style.ReplacementSpan
import androidx.test.core.app.ApplicationProvider
import com.example.data.MediaStorageManager
import com.example.draw.DrawBrushPreset
import com.example.draw.DrawEngine
import com.example.draw.DrawToolMode
import com.example.export.KotlinExportEngine
import com.example.fonts.CbdtCblcEmojiDecoder
import com.example.fonts.ColorTableType
import com.example.fonts.FontClassification
import com.example.fonts.FontFormat
import com.example.fonts.FontMetadata
import com.example.fonts.FontRenderEngine
import com.example.fonts.FontSource
import com.example.model.EmojiSourceMode
import com.example.model.ExportCropMode
import com.example.model.ImageCropRect
import com.example.model.ImageLayer
import com.example.model.TextLayer
import com.example.ui.StudioViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UnifiedRenderingEngineTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun cbdtDecoderSelectsNativeStrikesWithoutUpscalingCachesHitsAndIntegratesWithFontEngine() {
        val tempFontFile = File(context.cacheDir, "synthetic_cbdt_emoji.ttf")
        try {
            val fontBytes = buildSyntheticCbdtEmojiTtf(
                bmpPng32 = createSolidPng(32, 32, Color.BLUE),
                smpPng32 = createSolidPng(32, 32, Color.BLUE),
                bmpPng128 = createSolidPng(128, 128, Color.RED),
                smpPng128 = createSolidPng(128, 128, Color.RED)
            )
            tempFontFile.writeBytes(fontBytes)

            val decoder = CbdtCblcEmojiDecoder(maxCacheBytes = 8 * 1024 * 1024)
            val fontId = "synthetic_cbdt"
            val path = tempFontFile.absolutePath

            assertTrue(decoder.hasGlyphForCluster(fontId, path, "\uD83D\uDE00")) // U+1F600 (SMP)
            assertTrue(decoder.hasGlyphForCluster(fontId, path, "\u2764\uFE0F")) // U+2764 + VS16 (BMP)
            assertFalse(decoder.hasGlyphForCluster(fontId, path, "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"))

            // Small requested size -> picks 32px strike and preserves native 32x32 bitmap
            val smallGlyph = decoder.getOrDecodeEmojiCluster(fontId, path, "\u2764\uFE0F", targetPx = 24)
            assertNotNull(smallGlyph)
            assertEquals(32, smallGlyph!!.strikePpem)
            assertEquals(32, smallGlyph.widthPx)
            assertEquals(32, smallGlyph.heightPx)
            assertEquals(Color.BLUE, smallGlyph.bitmap.getPixel(16, 16))

            // Medium-large requested size -> picks 128px strike with red pixels
            val largeGlyph = decoder.getOrDecodeEmojiCluster(fontId, path, "\uD83D\uDE00", targetPx = 96)
            assertNotNull(largeGlyph)
            assertEquals(128, largeGlyph!!.strikePpem)
            assertEquals(128, largeGlyph.widthPx)
            assertEquals(128, largeGlyph.heightPx)
            assertEquals(Color.RED, largeGlyph.bitmap.getPixel(64, 64))

            // Requesting 400px (> max strike) must still return native 128x128 strike without inflating bitmap
            val zoomGlyph = decoder.getOrDecodeEmojiCluster(fontId, path, "\uD83D\uDE00", targetPx = 400)
            assertNotNull(zoomGlyph)
            assertEquals(128, zoomGlyph!!.strikePpem)
            assertEquals(128, zoomGlyph.bitmap.width)
            assertEquals(128, zoomGlyph.bitmap.height)

            val statsAfterHit = decoder.getCacheStats()
            assertEquals(2L, statsAfterHit.missCount)
            assertEquals(1L, statsAfterHit.hitCount)
            assertTrue(statsAfterHit.memoryBytes > 0)

            // Multi-codepoint ZWJ returns null cleanly so HarfBuzz/Skia fallback handles ligatures
            assertNull(decoder.getOrDecodeEmojiCluster(fontId, path, "\uD83D\uDC68\u200D\uD83D\uDC69", targetPx = 64))

            // Verify integration with FontRenderEngine spannables, layer drawing, and vector preview
            val renderEngine = FontRenderEngine(context)
            renderEngine.registerFonts(
                listOf(
                    FontMetadata(
                        id = fontId,
                        displayName = "Synthetic CBDT Emoji",
                        fileName = tempFontFile.name,
                        source = FontSource.IMPORTED,
                        format = FontFormat.TTF,
                        classification = FontClassification.COLOR_EMOJI,
                        colorTableType = ColorTableType.CBDT_CBLC,
                        tableTags = listOf("cmap", "CBLC", "CBDT"),
                        glyphCount = 3,
                        unicodeCoverageCount = 2,
                        hasEmojiCoverage = true,
                        bitmapStrikePpem = listOf(32, 128),
                        sha256Hash = "test_sha256",
                        fileSizeBytes = fontBytes.size.toLong(),
                        storagePath = path,
                        renderablePath = path
                    )
                )
            )

            val spannable = renderEngine.buildStyledSpannable(
                text = "Hi \uD83D\uDE00 \u2764\uFE0F",
                layerFontId = "system_sans",
                layerAlpha = 255,
                emojiSourceMode = EmojiSourceMode.APPLICATION,
                appEmojiFontId = fontId
            )
            val spans = spannable.getSpans(0, spannable.length, ReplacementSpan::class.java)
            assertEquals("Expected CbdtEmojiSpan replacement spans for both emoji clusters", 2, spans.size)

            val textLayer = TextLayer(
                text = "Hi \uD83D\uDE00 \u2764\uFE0F",
                fontId = "system:default",
                fontSizeSp = 72f,
                colorArgb = 0xFF111111
            )
            val measured = renderEngine.measureTextLayerBounds(
                layer = textLayer,
                effectiveFontSizePx = 72f,
                maxWidthPx = 900f,
                emojiSourceMode = EmojiSourceMode.APPLICATION,
                appEmojiFontId = fontId
            )
            assertTrue(measured.widthPx > 120f)

            val renderBmp = Bitmap.createBitmap(420, 180, Bitmap.Config.ARGB_8888)
            renderBmp.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(renderBmp)
            canvas.translate(210f, 90f)
            renderEngine.drawTextLayerOnCanvas(
                canvas = canvas,
                layer = textLayer,
                effectiveFontSizePx = 72f,
                maxWidthPx = 900f,
                emojiSourceMode = EmojiSourceMode.APPLICATION,
                appEmojiFontId = fontId
            )

            var redEmojiPixels = 0
            for (y in 0 until renderBmp.height) {
                for (x in 0 until renderBmp.width) {
                    val px = renderBmp.getPixel(x, y)
                    if (Color.alpha(px) > 180 && Color.red(px) > 200 && Color.blue(px) < 40) {
                        redEmojiPixels++
                    }
                }
            }
            assertTrue("Expected decoded red CBDT emoji pixels rendered onto Canvas", redEmojiPixels > 100)

            val previewBmp = Bitmap.createBitmap(320, 120, Bitmap.Config.ARGB_8888)
            previewBmp.eraseColor(Color.TRANSPARENT)
            val previewCanvas = Canvas(previewBmp)
            previewCanvas.translate(160f, 60f)
            renderEngine.drawSampleTextVector(
                canvas = previewCanvas,
                typeface = android.graphics.Typeface.DEFAULT,
                isPureColorEmojiFont = true,
                text = "\uD83D\uDE00",
                fontSizePx = 54f,
                maxWidthPx = 280f,
                colorArgb = Color.BLACK,
                fontId = fontId
            )
            val centerPixel = previewBmp.getPixel(160, 60)
            assertTrue("Expected FontLibrarySheet preview to render red CBDT glyph", Color.red(centerPixel) > 200)

            val snap = renderEngine.getDiagnosticsSnapshot()
            assertTrue("Expected diagnostics cache stats to reflect CBDT misses/hits", snap.cacheMissCount > 0L)

            decoder.evictFont(fontId)
            assertEquals(0, decoder.getCacheStats().entryCount)

            renderBmp.recycle()
            previewBmp.recycle()
        } finally {
            tempFontFile.delete()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun textShapingCacheHandlesHighZoomWithoutClipping() {
        val engine = FontRenderEngine(context)
        val layer = TextLayer(
            text = "ZoomSharp",
            fontId = "system:default",
            fontSizeSp = 48f,
            colorArgb = 0xFF000000
        )

        val boundsA = engine.measureTextLayerBounds(layer, effectiveFontSizePx = 180f, maxWidthPx = 2200f)
        val tightA = engine.measureTightTextBounds(layer, effectiveFontSizePx = 180f, maxWidthPx = 2200f)
        val unwrappedW = engine.measureUnwrappedWidthPx(layer, effectiveFontSizePx = 180f, maxWidthPx = 2200f)
        assertTrue(boundsA.widthPx >= tightA.widthPx)
        assertTrue(unwrappedW >= tightA.widthPx)

        val bmpW = (boundsA.widthPx.toInt() + 64).coerceAtLeast(256)
        val bmpH = (boundsA.heightPx.toInt() + 64).coerceAtLeast(128)
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bmp)
        canvas.translate(bmpW * 0.5f, bmpH * 0.5f)
        engine.drawTextLayerOnCanvas(
            canvas = canvas,
            layer = layer,
            effectiveFontSizePx = 180f,
            maxWidthPx = 2200f
        )

        var opaqueInkPixels = 0
        for (y in 0 until bmp.height step 2) {
            for (x in 0 until bmp.width step 2) {
                if (Color.alpha(bmp.getPixel(x, y)) > 160) {
                    opaqueInkPixels++
                }
            }
        }
        assertTrue("Expected crisp high-zoom text ink pixels", opaqueInkPixels > 120)
        bmp.recycle()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun vectorDrawingStrokesArePreservedAndExportedPurelyWithoutRasterBitmap() = runBlocking {
        val vm = StudioViewModel(context as Application)
        vm.createNewProject()
        vm.enterDrawMode()

        vm.selectDrawBrushPreset(DrawBrushPreset.DIP_PEN_HARD)
        vm.setDrawBrushSize(28f)
        vm.setDrawColor(Color.RED)

        vm.onDrawStrokeStart(0.20f, 0.50f)
        vm.onDrawStrokeMove(0.50f, 0.50f)
        vm.onDrawStrokeMove(0.80f, 0.50f)
        vm.onDrawStrokeEnd()

        vm.setDrawToolMode(DrawToolMode.ERASER)
        vm.setDrawBrushSize(36f)
        vm.onDrawStrokeStart(0.50f, 0.25f)
        vm.onDrawStrokeMove(0.50f, 0.50f)
        vm.onDrawStrokeMove(0.50f, 0.75f)
        vm.onDrawStrokeEnd()

        val doc = vm.document.value
        val drawingLayer = doc.layers.filterIsInstance<ImageLayer>().firstOrNull { it.isDrawingLayer }
        assertNotNull(drawingLayer)
        assertEquals(2, drawingLayer!!.vectorStrokes.size)
        assertEquals(DrawToolMode.BRUSH, drawingLayer.vectorStrokes[0].toolMode)
        assertEquals(DrawBrushPreset.DIP_PEN_HARD, drawingLayer.vectorStrokes[0].preset)
        assertEquals(DrawToolMode.ERASER, drawingLayer.vectorStrokes[1].toolMode)
        assertTrue(drawingLayer.vectorStrokes[0].points.size >= 3)

        val tightNorm = DrawEngine.computeTightVectorBoundsNorm(
            strokes = drawingLayer.vectorStrokes,
            cropNorm = ImageCropRect(),
            cropShape = drawingLayer.cropShape
        )
        assertTrue("Expected tight horizontal bounds around stroke, got $tightNorm", tightNorm.left > 0.10f && tightNorm.right < 0.90f)
        assertTrue("Expected tight vertical bounds around stroke, got $tightNorm", tightNorm.top > 0.35f && tightNorm.bottom < 0.65f)

        // Export strictly from vectorStrokes with an empty inMemoryBitmaps map (no raster bitmap)
        val fontEngine = FontRenderEngine(context)
        val exportEngine = KotlinExportEngine(context)
        val autoCropped = exportEngine.renderAutoCroppedToBitmap(
            document = doc,
            fontRenderEngine = fontEngine,
            targetLongEdge = 1024,
            inMemoryBitmaps = emptyMap(),
            cropMode = ExportCropMode.AUTOMATIC
        )
        assertTrue(autoCropped.width >= 200 && autoCropped.height >= 20)

        var redPixels = 0
        for (y in 0 until autoCropped.height step 2) {
            for (x in 0 until autoCropped.width step 2) {
                val px = autoCropped.getPixel(x, y)
                if (Color.alpha(px) > 160 && Color.red(px) > 180) {
                    redPixels++
                }
            }
        }
        assertTrue("Expected exported vector stroke red ink pixels without raster bitmap", redPixels > 80)

        val storage = MediaStorageManager(context)
        val fullCanvasExport = storage.renderProjectToBitmap(
            document = doc,
            fontRenderEngine = fontEngine,
            targetWidth = 600,
            targetHeight = 600,
            inMemoryBitmaps = emptyMap()
        )
        // Left & right halves of the horizontal stroke must have ink; exact erased middle x=300 must be transparent
        var leftInk = 0
        for (x in 150..210) {
            for (y in 280..320) {
                if (Color.alpha(fullCanvasExport.getPixel(x, y)) > 160) leftInk++
            }
        }
        assertTrue("Expected red brush ink in left segment", leftInk > 20)
        assertEquals(0, Color.alpha(fullCanvasExport.getPixel(300, 300)))

        // Undo pops eraser stroke cleanly while preserving first brush stroke vector record
        vm.undo()
        val afterUndoLayer = vm.document.value.layers.filterIsInstance<ImageLayer>().first { it.isDrawingLayer }
        assertEquals(1, afterUndoLayer.vectorStrokes.size)

        autoCropped.recycle()
        fullCanvasExport.recycle()
    }

    private fun createSolidPng(width: Int, height: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    /**
     * Builds a minimal spec-compliant SFNT TTF containing `cmap` (Format 4 BMP + Format 12 SMP),
     * `CBLC` (Strike 0: ppem=32 indexFormat=1 imageFormat=17; Strike 1: ppem=128 indexFormat=4 imageFormat=19),
     * and `CBDT` with PNG payloads.
     */
    private fun buildSyntheticCbdtEmojiTtf(
        bmpPng32: ByteArray,
        smpPng32: ByteArray,
        bmpPng128: ByteArray,
        smpPng128: ByteArray
    ): ByteArray {
        val cmapBytes = buildCmapTable()
        val cbdtOut = ByteArrayOutputStream()
        cbdtOut.writeUInt32(0x00030000L) // CBDT version 3.0

        // Strike 0 (ppem = 32, glyphs 1..2, imageFormat = 17)
        val s0Glyph1Rel = cbdtOut.size().toLong()
        cbdtOut.write(byteArrayOf(32, 32, 0, 28, 32)) // smallMetrics
        cbdtOut.writeUInt32(bmpPng32.size.toLong())
        cbdtOut.write(bmpPng32)

        val s0Glyph2Rel = cbdtOut.size().toLong()
        cbdtOut.write(byteArrayOf(32, 32, 0, 28, 32))
        cbdtOut.writeUInt32(smpPng32.size.toLong())
        cbdtOut.write(smpPng32)
        val s0EndRel = cbdtOut.size().toLong()

        // Strike 1 (ppem = 128, sparse glyphIds [1, 2], imageFormat = 19)
        val s1BaseRel = cbdtOut.size().toLong()
        val s1G1Off = 0
        cbdtOut.writeUInt32(bmpPng128.size.toLong())
        cbdtOut.write(bmpPng128)
        val s1G2Off = (cbdtOut.size().toLong() - s1BaseRel).toInt()
        cbdtOut.writeUInt32(smpPng128.size.toLong())
        cbdtOut.write(smpPng128)
        val s1EndOff = (cbdtOut.size().toLong() - s1BaseRel).toInt()
        val cbdtBytes = cbdtOut.toByteArray()

        // Build CBLC (version 3.0, 2 strikes)
        val headerAndSizesSize = 8 + 2 * 48
        // Strike 0 indexSubTableArray (1 entry = 8 bytes) + IndexSubTable1 (header 8 + 3*4 = 20 bytes)
        val s0ArrayOff = headerAndSizesSize
        val s0SubRel = 8
        val s0SubSize = 8 + 3 * 4 // 20 bytes
        // Strike 1 indexSubTableArray (1 entry = 8 bytes) + IndexSubTable4 (header 8 + numGlyphs 4 + 3*4 = 24 bytes)
        val s1ArrayOff = s0ArrayOff + 8 + s0SubSize
        val s1SubRel = 8

        val cblcOut = ByteArrayOutputStream()
        cblcOut.writeUInt32(0x00030000L) // CBLC version 3.0
        cblcOut.writeUInt32(2L) // numSizes = 2

        // BitmapSizeRecord 0 (48 bytes)
        writeBitmapSizeRecord(cblcOut, indexSubTableArrayOffset = s0ArrayOff, numberOfSubTables = 1, startGlyph = 1, endGlyph = 2, ppem = 32)
        // BitmapSizeRecord 1 (48 bytes)
        writeBitmapSizeRecord(cblcOut, indexSubTableArrayOffset = s1ArrayOff, numberOfSubTables = 1, startGlyph = 1, endGlyph = 2, ppem = 128)

        // Strike 0 IndexSubTableArray + IndexSubTable1
        cblcOut.writeUInt16(1)
        cblcOut.writeUInt16(2)
        cblcOut.writeUInt32(s0SubRel.toLong())
        // IndexSubTable1
        cblcOut.writeUInt16(1) // indexFormat 1
        cblcOut.writeUInt16(17) // imageFormat 17
        cblcOut.writeUInt32(s0Glyph1Rel) // imageDataOffset
        cblcOut.writeUInt32(0L)
        cblcOut.writeUInt32(s0Glyph2Rel - s0Glyph1Rel)
        cblcOut.writeUInt32(s0EndRel - s0Glyph1Rel)

        // Strike 1 IndexSubTableArray + IndexSubTable4
        cblcOut.writeUInt16(1)
        cblcOut.writeUInt16(2)
        cblcOut.writeUInt32(s1SubRel.toLong())
        // IndexSubTable4
        cblcOut.writeUInt16(4) // indexFormat 4
        cblcOut.writeUInt16(19) // imageFormat 19
        cblcOut.writeUInt32(s1BaseRel) // imageDataOffset
        cblcOut.writeUInt32(2L) // numGlyphs
        cblcOut.writeUInt16(1); cblcOut.writeUInt16(s1G1Off)
        cblcOut.writeUInt16(2); cblcOut.writeUInt16(s1G2Off)
        cblcOut.writeUInt16(0xFFFF); cblcOut.writeUInt16(s1EndOff)
        val cblcBytes = cblcOut.toByteArray()

        val tables = linkedMapOf(
            "CBDT" to cbdtBytes,
            "CBLC" to cblcBytes,
            "cmap" to cmapBytes
        )
        val dirSize = 12 + tables.size * 16
        val sfnt = ByteArrayOutputStream()
        sfnt.writeUInt32(0x00010000L)
        sfnt.writeUInt16(tables.size)
        sfnt.writeUInt16(32)
        sfnt.writeUInt16(1)
        sfnt.writeUInt16(16)

        var currentOffset = dirSize
        val paddedTables = ArrayList<ByteArray>(tables.size)
        for ((tag, data) in tables) {
            val tagBytes = tag.toByteArray(StandardCharsets.US_ASCII)
            sfnt.write(tagBytes, 0, 4)
            sfnt.writeUInt32(0L) // checksum unused in test parser
            sfnt.writeUInt32(currentOffset.toLong())
            sfnt.writeUInt32(data.size.toLong())
            val pad = (4 - (data.size % 4)) % 4
            val padded = data + ByteArray(pad)
            paddedTables.add(padded)
            currentOffset += padded.size
        }
        paddedTables.forEach { sfnt.write(it) }
        return sfnt.toByteArray()
    }

    private fun buildCmapTable(): ByteArray {
        // Format 4 for U+2764 -> glyphId 1
        val f4 = ByteArrayOutputStream()
        f4.writeUInt16(4) // format
        f4.writeUInt16(32) // length = 14 header + 2*2 endCodes + 2 reserved + 2*2 startCodes + 2*2 idDelta + 2*2 idRangeOffset
        f4.writeUInt16(0) // language
        f4.writeUInt16(4) // segCountX2 = 2*2
        f4.writeUInt16(4) // searchRange
        f4.writeUInt16(1) // entrySelector
        f4.writeUInt16(0) // rangeShift
        f4.writeUInt16(0x2764); f4.writeUInt16(0xFFFF) // endCode
        f4.writeUInt16(0) // reservedPad
        f4.writeUInt16(0x2764); f4.writeUInt16(0xFFFF) // startCode
        f4.writeUInt16((1 - 0x2764) and 0xFFFF); f4.writeUInt16(1) // idDelta
        f4.writeUInt16(0); f4.writeUInt16(0) // idRangeOffset
        val f4Bytes = f4.toByteArray()

        // Format 12 for U+2764 -> 1 and U+1F600 -> 2
        val f12 = ByteArrayOutputStream()
        f12.writeUInt16(12)
        f12.writeUInt16(0)
        f12.writeUInt32(40L) // length = 16 + 2 * 12
        f12.writeUInt32(0L) // language
        f12.writeUInt32(2L) // numGroups
        f12.writeUInt32(0x2764L); f12.writeUInt32(0x2764L); f12.writeUInt32(1L)
        f12.writeUInt32(0x1F600L); f12.writeUInt32(0x1F600L); f12.writeUInt32(2L)
        val f12Bytes = f12.toByteArray()

        val cmap = ByteArrayOutputStream()
        cmap.writeUInt16(0) // version
        cmap.writeUInt16(2) // numTables
        val recSize = 4 + 2 * 8
        // Record 0: Format 4 (platform 3, encoding 1)
        cmap.writeUInt16(3); cmap.writeUInt16(1); cmap.writeUInt32(recSize.toLong())
        // Record 1: Format 12 (platform 3, encoding 10)
        cmap.writeUInt16(3); cmap.writeUInt16(10); cmap.writeUInt32((recSize + f4Bytes.size).toLong())
        cmap.write(f4Bytes)
        cmap.write(f12Bytes)
        return cmap.toByteArray()
    }

    private fun writeBitmapSizeRecord(
        out: ByteArrayOutputStream,
        indexSubTableArrayOffset: Int,
        numberOfSubTables: Int,
        startGlyph: Int,
        endGlyph: Int,
        ppem: Int
    ) {
        out.writeUInt32(indexSubTableArrayOffset.toLong())
        out.writeUInt32(48L) // indexTablesSize (informational)
        out.writeUInt32(numberOfSubTables.toLong())
        out.writeUInt32(0L) // colorRef
        out.write(ByteArray(12)) // hori SbitLineMetrics
        out.write(ByteArray(12)) // vert SbitLineMetrics
        out.writeUInt16(startGlyph)
        out.writeUInt16(endGlyph)
        out.write(ppem and 0xFF) // ppemX
        out.write(ppem and 0xFF) // ppemY
        out.write(32) // bitDepth
        out.write(1) // flags
    }

    private fun ByteArrayOutputStream.writeUInt16(v: Int) {
        write((v ushr 8) and 0xFF)
        write(v and 0xFF)
    }

    private fun ByteArrayOutputStream.writeUInt32(v: Long) {
        write(((v ushr 24) and 0xFF).toInt())
        write(((v ushr 16) and 0xFF).toInt())
        write(((v ushr 8) and 0xFF).toInt())
        write((v and 0xFF).toInt())
    }
}
