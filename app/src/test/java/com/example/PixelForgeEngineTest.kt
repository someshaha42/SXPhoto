package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.MediaStorageManager
import com.example.data.ProjectDatabase
import com.example.data.ProjectRepository
import com.example.fonts.ColorTableType
import com.example.fonts.FontArchiveExtractor
import com.example.fonts.FontClassification
import com.example.fonts.FontRenderEngine
import com.example.fonts.FontRepository
import com.example.fonts.TrueTypeTableParser
import com.example.data.LayerTransformMatrix
import com.example.model.BackgroundConfig
import com.example.model.CanvasDimensions
import com.example.model.EmojiSourceMode
import com.example.model.ExportImageFormat
import com.example.model.ExportResolutionPreset
import com.example.model.GroupLayer
import com.example.model.ImageAdjustments
import com.example.model.ImageCropRect
import com.example.model.ImageCropShape
import com.example.model.ImageLayer
import com.example.model.Layer3DTransform
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.LayerBlendMode
import com.example.model.LayerEffectStyle
import com.example.model.LayerFillStyle
import com.example.data.LayerEffectsHelper
import com.example.export.CombinedBoundsCalculator
import com.example.export.KotlinExportEngine
import com.example.export.WorldReferenceSpace
import com.example.model.ExportCropMode
import com.example.model.ProjectDocument
import com.example.model.TextAlignOption
import com.example.model.TextCaseMode
import com.example.model.TextCaseTransformer
import com.example.model.TextLayer
import com.example.model.ThreeDColorMode
import com.example.model.ThreeDStyleType
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
import com.example.ui.TransformLockState
import com.example.ui.components.buildShapeAwareSelectionOutlineBitmap
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PixelForgeEngineTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun zeroBundledFontsExistAndSystemDefaultIsSelected() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            assertTrue("assets/Fonts must be empty", context.assets.list("Fonts").orEmpty().isEmpty())
            assertTrue("No bundled fonts should be registered by default", repo.fonts.value.isEmpty())
            assertEquals(FontRepository.SYSTEM_DEFAULT_FONT_ID, repo.selectedFontId.value)
            assertFalse("System default font cannot be deleted", repo.deleteImportedFont(FontRepository.SYSTEM_DEFAULT_FONT_ID))
            assertNotNull(renderEngine.getTypeface(FontRepository.SYSTEM_DEFAULT_FONT_ID))
        }
    }

    @Test
    fun textCaseTransformerAppliesLowerUpperAndTitleCaseAcrossLines() {
        val raw = "hELLO wORLD!\nsecond line   here 😀"
        assertEquals(
            "hello world!\nsecond line   here 😀",
            TextCaseTransformer.apply(raw, TextCaseMode.LOWERCASE)
        )
        assertEquals(
            "HELLO WORLD!\nSECOND LINE   HERE 😀",
            TextCaseTransformer.apply(raw, TextCaseMode.UPPERCASE)
        )
        assertEquals(
            "Hello World!\nSecond Line   Here 😀",
            TextCaseTransformer.apply(raw, TextCaseMode.TITLE_CASE)
        )
    }

    @Test
    fun arrangementBySelectionOrderPlacesFirstSelectedOnTopAndSupportsSwap() {
        val a = TextLayer(id = "A", text = "First")
        val b = TextLayer(id = "B", text = "Second")
        val c = ImageLayer(id = "C", uriString = "/tmp/c.png", originalWidth = 100, originalHeight = 100)

        // Stack bottom->top: [A, B, C]; select B 1st and A 2nd -> arrangeTop puts C below, then A, then B on very top!
        val doc = ProjectDocument(
            layers = listOf(a, b, c),
            selectedLayerId = "A",
            selectionOrder = listOf("B", "A")
        )
        val topArranged = StudioViewModel.applyArrangementToTop(doc)
        assertEquals(listOf("C", "A", "B"), topArranged.layers.map { it.id })

        val bottomArranged = StudioViewModel.applyArrangementToBottom(topArranged)
        assertEquals(listOf("A", "B", "C"), bottomArranged.layers.map { it.id })

        // Swap/Reverse reverses both selectionOrder and mutual stack positions!
        val swapped = StudioViewModel.applySwapOrReverseArrangement(topArranged)
        assertEquals(listOf("A", "B"), swapped.selectionOrder)
        assertEquals(listOf("C", "B", "A"), swapped.layers.map { it.id })
    }

    @Test
    fun nonDestructiveGroupExpandCollapsePreservesChildPropertiesAndRenders() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val tLayer = TextLayer(
                id = "t1",
                text = "Group Title",
                fontId = repo.selectedFontId.value,
                offsetXNorm = 0.12f,
                offsetYNorm = -0.15f,
                rotationDeg = 18f,
                scale = 1.4f
            )
            val sLayer = TextLayer(id = "s1", text = "Child 2", offsetXNorm = -0.2f, offsetYNorm = 0.1f)
            val doc = ProjectDocument(
                layers = listOf(tLayer, sLayer),
                selectedLayerId = "s1",
                selectionOrder = listOf("t1", "s1")
            )

            val groupedDoc = StudioViewModel.createGroupFromSelection(doc, setOf("t1", "s1"))
            assertEquals(1, groupedDoc.layers.size)
            val group = groupedDoc.layers.first() as GroupLayer
            assertFalse(group.isExpanded)
            assertEquals(2, group.children.size)

            // Child transforms remain untouched non-destructively
            val preservedText = group.children.first() as TextLayer
            assertEquals(0.12f, preservedText.offsetXNorm, 0.0001f)
            assertEquals(-0.15f, preservedText.offsetYNorm, 0.0001f)
            assertEquals(18f, preservedText.rotationDeg, 0.0001f)
            assertEquals(1.4f, preservedText.scale, 0.0001f)

            // Render bitmap with grouped layer succeeds cleanly
            val mediaManager = MediaStorageManager(context)
            val bmp = mediaManager.renderProjectToBitmap(groupedDoc, renderEngine, 240, 240)
            assertEquals(240, bmp.width)
            bmp.recycle()

            // Ungroup restores independent layers
            val ungrouped = StudioViewModel.ungroupInDocument(groupedDoc, group.id)
            assertEquals(listOf("t1", "s1"), ungrouped.layers.map { it.id })
        }
    }

    @Test
    fun parserDetectsColrCpalAndBitmapStrikeTables() {
        val fakeColrFont = buildMinimalSfnt(
            listOf("head", "maxp", "COLR", "CPAL", "cmap")
        )
        val parsed = TrueTypeTableParser.inspectBytes(fakeColrFont, "EmojiColor.ttf")
        assertTrue(parsed.isValid)
        assertEquals(ColorTableType.COLR_CPAL, parsed.colorTableType)
        assertEquals(FontClassification.COLOR_EMOJI, parsed.classification)
    }

    @Test
    fun archiveExtractorBlocksZipSlipAndExtractsNestedFontsSafely() {
        runBlocking {
            val extractor = FontArchiveExtractor(context)
            val zipFile = File(context.cacheDir, "test_fonts_bundle.zip")
            val validFontBytes = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap"))

            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                zos.putNextEntry(ZipEntry("nested/folder/ValidCustom.ttf"))
                zos.write(validFontBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("nested/readme.txt"))
                zos.write("ignore me".toByteArray())
                zos.closeEntry()
            }

            var extractedCount = 0
            var skipped = 0
            extractor.extractAndProcess(zipFile, "test_fonts_bundle.zip") { outcome ->
                extractedCount = outcome.candidates.size
                skipped = outcome.skippedNonFonts
            }
            assertEquals(1, extractedCount)
            assertEquals(1, skipped)
            zipFile.delete()
        }
    }

    @Test
    fun glyphCacheDoesNotUpscaleLowResolutionEntries() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val fontId = repo.selectedFontId.value
            val bmp100 = renderEngine.getOrRenderGlyphBitmap(fontId, "Aa", targetFontPx = 36)
            val bmp400 = renderEngine.getOrRenderGlyphBitmap(fontId, "Aa", targetFontPx = 144)
            assertTrue(
                "400% zoom glyph bitmap (${bmp400.width}px) must exceed 100% zoom (${bmp100.width}px)",
                bmp400.width > bmp100.width
            )
        }
    }

    @Test
    fun transparentPngExportPreservesAlphaAndExcludesCheckerboard() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val mediaManager = MediaStorageManager(context)
            val doc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(
                    checkerboardPreviewEnabled = true
                ),
                layers = listOf(
                    TextLayer(text = "Hi", fontId = repo.selectedFontId.value, fontSizeSp = 24f)
                )
            )
            val exported = mediaManager.renderProjectToBitmap(doc, renderEngine, 200, 200)
            val cornerPixel = exported.getPixel(0, 0)
            assertEquals(0, Color.alpha(cornerPixel))
            exported.recycle()
        }
    }

    @Test
    fun customRatioAndPixelDimensionsSyncBidirectionally() {
        val fromRatio = CanvasDimensions.fromRatioInput("9:16")
        assertNotNull(fromRatio)
        assertEquals(9, fromRatio!!.ratioWidth)
        assertEquals(16, fromRatio.ratioHeight)
        assertEquals(1080, fromRatio.exportWidth)
        assertEquals(1920, fromRatio.exportHeight)
        assertTrue(fromRatio.isCustom)

        val fromPixels = CanvasDimensions.fromPixelInput("1920x1080")
        assertNotNull(fromPixels)
        assertEquals("16:9", fromPixels!!.label)
        assertEquals(1920, fromPixels.exportWidth)
        assertEquals(1080, fromPixels.exportHeight)
    }

    @Test
    fun addingImageLayerDoesNotChangeDefaultSquareCanvas() {
        val initial = ProjectDocument(canvas = CanvasDimensions.SQUARE_1_1)
        val widePhoto = ImageLayer(
            uriString = "/tmp/wide.jpg",
            originalWidth = 1920,
            originalHeight = 1080
        )
        val updated = initial.copy(layers = initial.layers + widePhoto)
        assertEquals("1:1", updated.canvas.label)
        assertEquals(1080, updated.canvas.exportWidth)
        assertEquals(1080, updated.canvas.exportHeight)
    }

    @Test
    fun emojiRunSegmentationSeparatesTextAndEmojiInDualFontMode() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val sample = "Hello 😀🚀 World"
            val segments = FontRenderEngine.segmentEmojiRuns(sample)
            assertEquals(3, segments.size)
            assertFalse(segments[0].isEmoji)
            assertTrue(segments[1].isEmoji)
            assertFalse(segments[2].isEmoji)

            val spanSystem = renderEngine.buildStyledSpannable(
                text = sample,
                layerFontId = FontRepository.SYSTEM_DEFAULT_FONT_ID,
                emojiSourceMode = EmojiSourceMode.SYSTEM
            )
            val spans = spanSystem.getSpans(0, sample.length, Any::class.java)
            assertEquals(1, spans.size)
            assertEquals(segments[1].start, spanSystem.getSpanStart(spans[0]))
            assertEquals(segments[1].end, spanSystem.getSpanEnd(spans[0]))
        }
    }

    @Test
    fun imageAdjustmentsIdentityAndColorMatrixCheck() {
        val identity = ImageAdjustments()
        assertTrue(identity.isIdentity())
        val adjusted = identity.copy(exposure = 0.4f, contrast = 0.2f, saturation = -0.3f, hue = 25f)
        assertFalse(adjusted.isIdentity())
        val cm = MediaStorageManager.buildColorMatrix(adjusted)
        assertEquals(20, cm.array.size)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun visibleNonEmojiTextRendersWithOpaqueAlphaPixels() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val mediaManager = MediaStorageManager(context)
            val doc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(
                    checkerboardPreviewEnabled = false
                ),
                layers = listOf(
                    TextLayer(
                        text = "ABC Hello",
                        fontId = repo.selectedFontId.value,
                        fontSizeSp = 48f,
                        colorArgb = 0xFFFFFFFFL,
                        opacity = 1f
                    )
                )
            )
            val rendered = mediaManager.renderProjectToBitmap(doc, renderEngine, 240, 240)
            var maxAlpha = 0
            var opaqueWhitePixels = 0
            for (y in 40 until 200) {
                for (x in 20 until 220) {
                    val px = rendered.getPixel(x, y)
                    val a = Color.alpha(px)
                    if (a > maxAlpha) maxAlpha = a
                    if (a > 200 && Color.red(px) > 200 && Color.green(px) > 200 && Color.blue(px) > 200) {
                        opaqueWhitePixels++
                    }
                }
            }
            rendered.recycle()
            assertTrue(
                "Expected opaque white alphabet text pixels (maxAlpha=$maxAlpha, whitePixels=$opaqueWhitePixels)",
                maxAlpha > 200 && opaqueWhitePixels > 25
            )
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun imageCropRectAndNonUniformStretchRenderCleanly() {
        runBlocking {
            val rawCrop = ImageCropRect(left = -0.2f, top = 0.2f, right = 0.25f, bottom = 1.4f)
            val normalized = rawCrop.normalized()
            assertEquals(0f, normalized.left, 0.0001f)
            assertEquals(0.2f, normalized.top, 0.0001f)
            assertEquals(0.25f, normalized.right, 0.0001f)
            assertEquals(1f, normalized.bottom, 0.0001f)
            assertFalse(normalized.isFull())

            val sourceFile = File(context.cacheDir, "crop_test_src.png")
            val srcBmp = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(srcBmp)
            val leftPaint = android.graphics.Paint().apply { color = Color.RED }
            val rightPaint = android.graphics.Paint().apply { color = Color.BLUE }
            c.drawRect(0f, 0f, 50f, 100f, leftPaint)
            c.drawRect(50f, 0f, 100f, 100f, rightPaint)
            FileOutputStream(sourceFile).use { out ->
                srcBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            srcBmp.recycle()

            val renderEngine = FontRenderEngine(context)
            val mediaManager = MediaStorageManager(context)
            val doc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(
                    checkerboardPreviewEnabled = false
                ),
                layers = listOf(
                    ImageLayer(
                        uriString = sourceFile.absolutePath,
                        originalWidth = 100,
                        originalHeight = 100,
                        crop = ImageCropRect(left = 0f, top = 0f, right = 0.4f, bottom = 1f),
                        stretchX = 1.5f,
                        stretchY = 0.7f
                    )
                )
            )
            val rendered = mediaManager.renderProjectToBitmap(doc, renderEngine, 240, 240)
            val centerPx = rendered.getPixel(120, 120)
            assertTrue("Cropped left region must render red center pixel", Color.red(centerPx) > 200)
            assertTrue("Cropped left region must exclude blue right half", Color.blue(centerPx) < 40)
            rendered.recycle()
            sourceFile.delete()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun imageLayerColorTintAppliesAndResetsToDefault() {
        runBlocking {
            val sourceFile = File(context.cacheDir, "tint_test_src.png")
            val srcBmp = android.graphics.Bitmap.createBitmap(80, 80, android.graphics.Bitmap.Config.ARGB_8888)
            srcBmp.eraseColor(Color.RED)
            FileOutputStream(sourceFile).use { out ->
                srcBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            srcBmp.recycle()

            val renderEngine = FontRenderEngine(context)
            val mediaManager = MediaStorageManager(context)
            val tintedLayer = ImageLayer(
                uriString = sourceFile.absolutePath,
                originalWidth = 80,
                originalHeight = 80,
                tintColorArgb = 0xFF00FF00L
            )
            val tintedDoc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(tintedLayer)
            )
            val tintedBmp = mediaManager.renderProjectToBitmap(tintedDoc, renderEngine, 160, 160)
            val centerTinted = tintedBmp.getPixel(80, 80)
            assertTrue("Green tint must cover red base photo", Color.green(centerTinted) > 200 && Color.red(centerTinted) < 40)
            tintedBmp.recycle()

            val resetDoc = tintedDoc.copy(layers = listOf(tintedLayer.copy(tintColorArgb = null)))
            val resetBmp = mediaManager.renderProjectToBitmap(resetDoc, renderEngine, 160, 160)
            val centerReset = resetBmp.getPixel(80, 80)
            assertTrue("Default reset must restore original red pixels", Color.red(centerReset) > 200 && Color.green(centerReset) < 40)
            resetBmp.recycle()
            sourceFile.delete()
        }
    }

    @Test
    fun blankOrUnconfirmedDraftTextIsNeverAddedToCanvas() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        assertEquals(0, vm.document.value.layers.size)

        // Blank text + checkmark must not add a layer
        vm.startNewTextDraft()
        assertTrue(vm.isInlineTextEditing.value)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        vm.confirmTextBox()
        assertEquals(0, vm.document.value.layers.size)
        assertFalse(vm.isInlineTextEditing.value)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)

        // Typed draft + Cancel without checkmark must not add a layer
        vm.startNewTextDraft()
        vm.updateDraftText("Unsaved Draft")
        vm.cancelInlineTextEditing()
        assertEquals(0, vm.document.value.layers.size)
        assertEquals("", vm.draftText.value)
        assertFalse(vm.isInlineTextEditing.value)

        // Typed draft + checkmark adds 1 layer
        vm.startNewTextDraft()
        vm.updateDraftText("Confirmed Headline")
        vm.confirmTextBox()
        assertEquals(1, vm.document.value.layers.size)
        assertEquals("Confirmed Headline", (vm.document.value.layers.first() as TextLayer).text)
    }

    @Test
    fun directBackDismissesDrawersWhilePreservingAppliedColorAndOpacity() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val id = vm.addTextLayer("Color Test")!!
        vm.openToolDrawer(ToolDrawerTab.COLOR)
        vm.setShowLayersDrawer(true)
        vm.applyColorToSelectedLayer(0x80FF4D4FL)
        vm.setSelectedLayerOpacity(0.6f)

        // Tap empty canvas shortcut ("direct back")
        vm.dismissAllOverlaysAndSelection()

        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        assertFalse("Layers drawer must close cleanly", vm.showLayersDrawer.value)
        assertEquals(null, vm.document.value.selectedLayerId)
        val savedLayer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(0x80FF4D4FL, savedLayer.colorArgb)
        assertEquals(0.6f, savedLayer.opacity, 0.001f)
    }

    @Test
    fun anchoredOneSideStretchKeepsOppositeEdgePinned() {
        val baseLayer = TextLayer(
            id = "s_anchor",
            text = "Anchor",
            offsetXNorm = 0f,
            offsetYNorm = 0f,
            scale = 1f,
            stretchX = 1f,
            stretchY = 1f,
            rotationDeg = 0f
        )
        // Drag right edge (+1, 0) rightwards by +40px on a 100x100 box inside 400x400 canvas:
        // Old left edge = 200 - 50 = 150px. New width = 140px, center shifts +20px -> 220px.
        // New left edge = 220 - 70 = 150px (pinned!), new right edge = 220 + 70 = 290px.
        val stretched = StudioViewModel.computeAnchoredStretchTransform(
            layer = baseLayer,
            signX = 1f,
            signY = 0f,
            screenLocalDeltaX = 40f,
            screenLocalDeltaY = 0f,
            boxWpx = 100f,
            boxHpx = 100f,
            canvasWpx = 400f,
            canvasHpx = 400f
        )
        assertEquals(1.4f, stretched.stretchX, 0.001f)
        assertEquals(1.0f, stretched.stretchY, 0.001f)
        assertEquals(0.05f, stretched.offsetXNorm, 0.001f) // 20px / 400px
        assertEquals(0f, stretched.offsetYNorm, 0.001f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun resolutionTargetsAndJpgCompositeWhiteOpaqueWorkCleanly() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()
            val mediaManager = MediaStorageManager(context)

            val redText = TextLayer(
                text = "H",
                fontId = repo.selectedFontId.value,
                fontSizeSp = 44f,
                colorArgb = 0xFFFF0000L
            )
            val doc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(
                    checkerboardPreviewEnabled = false
                ),
                layers = listOf(redText)
            )

            // Verify 5K, 4K, 2K & Custom resolution targets
            val res5k169 = MediaStorageManager.computeTargetResolution(
                CanvasDimensions.LANDSCAPE_16_9,
                ExportResolutionPreset.RES_5K,
                1080,
                1080
            )
            assertEquals(5120 to 2880, res5k169)

            val res5k45 = MediaStorageManager.computeTargetResolution(
                CanvasDimensions.PORTRAIT_4_5,
                ExportResolutionPreset.RES_5K,
                1080,
                1080
            )
            assertEquals(4096 to 5120, res5k45)

            val res5k11 = MediaStorageManager.computeTargetResolution(
                CanvasDimensions.SQUARE_1_1,
                ExportResolutionPreset.RES_5K,
                1080,
                1080
            )
            assertEquals(5120 to 5120, res5k11)

            val res4k = MediaStorageManager.computeTargetResolution(
                CanvasDimensions.fromRatioInput("16:9")!!,
                ExportResolutionPreset.RES_4K,
                1080,
                1080
            )
            assertEquals(3840 to 2160, res4k)

            val res2k = MediaStorageManager.computeTargetResolution(
                CanvasDimensions.SQUARE_1_1,
                ExportResolutionPreset.RES_2K,
                1080,
                1080
            )
            assertEquals(2048 to 2048, res2k)

            val resCustom = MediaStorageManager.computeTargetResolution(
                CanvasDimensions.SQUARE_1_1,
                ExportResolutionPreset.CUSTOM,
                1234,
                777
            )
            assertEquals(1234 to 777, resCustom)

            val pngBmp = mediaManager.renderProjectToBitmap(doc, renderEngine, 200, 200)
            val cornerPx = pngBmp.getPixel(5, 5)
            assertEquals("Transparent PNG corner must keep zero alpha", 0, Color.alpha(cornerPx))
            pngBmp.recycle()

            // JPG export must composite white background on transparent canvas
            val jpgResult = mediaManager.exportImageToAppAndGallery(
                document = doc,
                fontRenderEngine = renderEngine,
                format = ExportImageFormat.JPG,
                targetWidth = 200,
                targetHeight = 200
            )
            assertTrue(jpgResult.isSuccess)
            val jpgFile = jpgResult.getOrThrow().first
            assertTrue(jpgFile.extension.equals("jpg", ignoreCase = true))
            val decodedJpg = android.graphics.BitmapFactory.decodeFile(jpgFile.absolutePath)
            assertNotNull(decodedJpg)
            val jpgCorner = decodedJpg!!.getPixel(5, 5)
            assertTrue("JPG corner must be white", Color.red(jpgCorner) > 240 && Color.green(jpgCorner) > 240 && Color.blue(jpgCorner) > 240)
            decodedJpg.recycle()
            jpgFile.delete()
        }
    }

    @Test
    fun editingExistingTextAutoDeselectsOnCheckAndFirstHoldEntersMultiSelect() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val id1 = vm.addTextLayer("Hello")!!
        val id2 = vm.addTextLayer("World")!!

        // Single-tapping existing text selects it WITHOUT opening keyboard/inline editor; double-tap opens inline editor; check closes keyboard while keeping selection
        vm.onCanvasLayerTapped(id1)
        assertEquals(id1, vm.document.value.selectedLayerId)
        assertFalse(vm.isInlineTextEditing.value)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)

        vm.onCanvasLayerDoubleTapped(id1)
        assertEquals(id1, vm.document.value.selectedLayerId)
        assertTrue(vm.isInlineTextEditing.value)
        vm.confirmTextBox()
        assertFalse(vm.isInlineTextEditing.value)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        assertEquals(id1, vm.document.value.selectedLayerId)

        // Holding first layer immediately enters multi-select mode cleanly
        vm.enterMultiSelectWithLayer(id1)
        assertTrue(vm.isMultiSelectMode.value)
        assertEquals(listOf(id1), vm.document.value.selectionOrder)
        vm.selectLayer(id2)
        assertEquals(listOf(id1, id2), vm.document.value.selectionOrder)
    }

    @Test
    fun ttfAndOtfImportPreservesExactRawFontDataAndVectorFormat() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val originalTtfBytes = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap", "name")) +
                byteArrayOf(0, 0, 0, 1)
            val ttfTemp = File(context.cacheDir, "ImportCheck_${System.nanoTime()}.ttf")
            ttfTemp.writeBytes(originalTtfBytes)

            val otfBytes = buildMinimalOtfBytes()
            val otfTemp = File(context.cacheDir, "ImportCheck_${System.nanoTime()}.otf")
            otfTemp.writeBytes(otfBytes)

            // Make unique so repeat test runs don't hit duplicate cache from filesDir
            val existingImported = repo.fonts.value.filter { it.source == com.example.fonts.FontSource.IMPORTED }
            existingImported.forEach { repo.deleteImportedFont(it.id) }

            repo.importFontUris(
                listOf(
                    android.net.Uri.fromFile(ttfTemp),
                    android.net.Uri.fromFile(otfTemp)
                )
            )

            val importedTtf = repo.fonts.value.firstOrNull {
                it.source == com.example.fonts.FontSource.IMPORTED && it.fileName == ttfTemp.name
            }
            val importedOtf = repo.fonts.value.firstOrNull {
                it.source == com.example.fonts.FontSource.IMPORTED && it.fileName == otfTemp.name
            }

            assertNotNull("Imported TTF must be recognized in FontRepository", importedTtf)
            assertNotNull("Imported OTF must be recognized in FontRepository", importedOtf)
            assertEquals(com.example.fonts.FontFormat.TTF, importedTtf!!.format)
            assertEquals(com.example.fonts.FontFormat.OTF, importedOtf!!.format)

            val storedTtfBytes = File(importedTtf.storagePath).readBytes()
            val storedOtfBytes = File(importedOtf.storagePath).readBytes()
            assertTrue("Stored TTF bytes must match original byte-for-byte", originalTtfBytes.contentEquals(storedTtfBytes))
            assertTrue("Stored OTF bytes must match original byte-for-byte", otfBytes.contentEquals(storedOtfBytes))
            assertEquals(TrueTypeTableParser.sha256Hex(originalTtfBytes), importedTtf.sha256Hash)

            repo.deleteImportedFont(importedTtf.id)
            repo.deleteImportedFont(importedOtf.id)
            ttfTemp.delete()
            otfTemp.delete()
        }
    }

    @Test
    fun asyncTypefaceLoadingAndBoundedLruHandleLargeFontCollections() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val base = com.example.fonts.FontMetadata(
                id = "imported:base",
                displayName = "BaseFont",
                fileName = "BaseFont.ttf",
                source = com.example.fonts.FontSource.IMPORTED,
                format = com.example.fonts.FontFormat.TTF,
                classification = com.example.fonts.FontClassification.STANDARD_TEXT,
                colorTableType = com.example.fonts.ColorTableType.NONE,
                glyphCount = 42,
                sha256Hash = "base_hash",
                fileSizeBytes = 1024L,
                storagePath = ""
            )
            val synthetic = (1..1200).map { idx ->
                base.copy(
                    id = "synthetic_font_$idx",
                    displayName = "Synthetic Font $idx"
                )
            }
            renderEngine.registerFonts(synthetic)

            // Pin one font, then load >110 other fonts asynchronously to trigger LRU eviction cleanly
            val pinnedId = "synthetic_font_1"
            renderEngine.loadTypefaceAsync(pinnedId)
            renderEngine.pinFonts(setOf(pinnedId))

            for (i in 2..115) {
                val tf = renderEngine.loadTypefaceAsync("synthetic_font_$i")
                assertNotNull(tf)
            }

            // Pinned font remains immediately available in memory without synchronous reload
            assertNotNull("Pinned active document font must remain cached", renderEngine.getCachedTypefaceOrNull(pinnedId))

            val quickDiag = renderEngine.getDiagnosticsSnapshot(includePerFontDetails = false)
            assertTrue("All 1200+ fonts registered", quickDiag.totalFonts >= 1200)
            assertTrue("Fast diagnostics omits per-font string list", quickDiag.activeFontDiagnostics.isEmpty())
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun highZoomScaleUpTo100xAndVectorSpecimenRenderCrispOutlines() {
        runBlocking {
            val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
            vm.createNewProject()
            val textId = vm.addTextLayer("Z")!!

            vm.updateCanvasViewportTransform(zoomDelta = 80f, panDx = 5000f, panDy = -5000f)
            assertEquals("Canvas zoom must remain permanently locked at 1x", 1f, vm.canvasZoom.value, 0.001f)
            assertEquals("Canvas pan X must remain locked at 0", 0f, vm.canvasPan.value.first, 0.001f)
            assertEquals("Canvas pan Y must remain locked at 0", 0f, vm.canvasPan.value.second, 0.001f)

            vm.setSelectedLayerScale(60f)
            val scaledLayer = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
            assertEquals(60f, scaledLayer.scale, 0.01f)

            // Export/render text at 40x scale using vector outline scaling
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()
            val mediaManager = MediaStorageManager(context)
            val bigDoc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(
                    TextLayer(
                        text = "H",
                        fontId = repo.selectedFontId.value,
                        fontSizeSp = 12f,
                        scale = 12f,
                        colorArgb = 0xFFFFFFFFL
                    )
                )
            )
            val bmp = mediaManager.renderProjectToBitmap(bigDoc, renderEngine, 240, 240)
            var opaqueCount = 0
            for (y in 20 until 220) {
                for (x in 20 until 220) {
                    if (Color.alpha(bmp.getPixel(x, y)) > 200) opaqueCount++
                }
            }
            bmp.recycle()
            assertTrue("High-scale vector text must render substantial crisp pixels (count=$opaqueCount)", opaqueCount > 100)

            // Direct vector specimen draw at 1600% magnification
            val specBmp = android.graphics.Bitmap.createBitmap(256, 256, android.graphics.Bitmap.Config.ARGB_8888)
            val specCanvas = android.graphics.Canvas(specBmp)
            specCanvas.translate(128f, 128f)
            renderEngine.drawSampleTextVector(
                canvas = specCanvas,
                typeface = renderEngine.getTypeface(repo.selectedFontId.value),
                isPureColorEmojiFont = false,
                text = "A",
                fontSizePx = 420f,
                maxWidthPx = 600f,
                colorArgb = Color.BLACK
            )
            var specOpaque = 0
            for (y in 0 until 256) {
                for (x in 0 until 256) {
                    if (Color.alpha(specBmp.getPixel(x, y)) > 200) specOpaque++
                }
            }
            specBmp.recycle()
            assertTrue("1600% vector specimen draw must render crisp glyph pixels", specOpaque > 100)
        }
    }

    @Test
    fun transformLocksDefaultAndEnforcementWorkCorrectly() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val id = vm.addTextLayer("Lock Test")!!

        // Defaults: all transform locks start unlocked (false)
        assertEquals(
            TransformLockState(stretchLocked = false, zoomLocked = false, rotationLocked = false, positionLocked = false),
            vm.transformLocks.value
        )

        // Lock Stretch -> anchored stretch must be ignored
        vm.toggleStretchLock()
        assertTrue(vm.transformLocks.value.stretchLocked)
        vm.transformLayerAnchoredStretch(id, 1f, 0f, 50f, 0f, 100f, 100f, 400f, 400f)
        var layer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(1f, layer.stretchX, 0.0001f)

        // Unlock Stretch -> anchored stretch works cleanly
        vm.toggleStretchLock()
        assertFalse(vm.transformLocks.value.stretchLocked)
        vm.transformLayerAnchoredStretch(id, 1f, 0f, 40f, 0f, 100f, 100f, 400f, 400f)
        layer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(1.4f, layer.stretchX, 0.001f)

        // Lock Zoom, Rotation, Position -> transient transform must ignore them
        vm.toggleZoomLock()
        vm.toggleRotationLock()
        vm.togglePositionLock()
        assertTrue(vm.transformLocks.value.zoomLocked)
        assertTrue(vm.transformLocks.value.rotationLocked)
        assertTrue(vm.transformLocks.value.positionLocked)

        val beforeScale = layer.scale
        val beforeRot = layer.rotationDeg
        val beforeX = layer.offsetXNorm
        vm.transformLayerTransient(id, deltaXNorm = 0.25f, deltaYNorm = 0.25f, scaleFactor = 2f, rotationDelta = 45f)
        layer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(beforeScale, layer.scale, 0.0001f)
        assertEquals(beforeRot, layer.rotationDeg, 0.0001f)
        assertEquals(beforeX, layer.offsetXNorm, 0.0001f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun circleCropShapeMasksExportedImageCornersToTransparent() {
        runBlocking {
            val sourceFile = File(context.cacheDir, "circle_crop_src.png")
            val srcBmp = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
            srcBmp.eraseColor(Color.RED)
            FileOutputStream(sourceFile).use { out ->
                srcBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            srcBmp.recycle()

            val renderEngine = FontRenderEngine(context)
            val mediaManager = MediaStorageManager(context)
            val doc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(
                    ImageLayer(
                        uriString = sourceFile.absolutePath,
                        originalWidth = 100,
                        originalHeight = 100,
                        cropShape = ImageCropShape.CIRCLE,
                        scale = 1.15f
                    )
                )
            )
            val rendered = mediaManager.renderProjectToBitmap(doc, renderEngine, 200, 200)
            // Center must be opaque red, corner of circle bounding box must remain transparent!
            val centerPx = rendered.getPixel(100, 100)
            val cornerPx = rendered.getPixel(12, 12)
            assertTrue("Circle crop center must be red", Color.red(centerPx) > 200 && Color.alpha(centerPx) > 200)
            assertEquals("Circle crop outside corner must be transparent", 0, Color.alpha(cornerPx))
            rendered.recycle()
            sourceFile.delete()
        }
    }

    @Test
    fun transactionUndoRedoReversesSmallEditsStepByStepWithoutRemovingLayer() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val id = vm.addTextLayer("Undo Step Test")!!

        // Transaction 1: small multi-tick drag move collapses into 1 undo step
        vm.beginTransformTransaction()
        vm.transformLayerTransient(id, deltaXNorm = 0.04f, deltaYNorm = -0.02f, scaleFactor = 1f, rotationDelta = 0f)
        vm.transformLayerTransient(id, deltaXNorm = 0.06f, deltaYNorm = -0.03f, scaleFactor = 1f, rotationDelta = 0f)
        vm.endTransformTransaction()

        // Transaction 2: zoom/rotation adjustment
        vm.beginTransformTransaction()
        vm.setSelectedLayerScale(1.8f)
        vm.setSelectedLayerRotation(24f)
        vm.endTransformTransaction()

        // Transaction 3: 3D rotation/skew adjustment
        vm.beginTransformTransaction()
        vm.updateSelectedLayer3DTransient { it.copy(rotationYDeg = 35f, skewXDeg = 12f) }
        vm.endTransformTransaction()

        var layer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(0.10f, layer.offsetXNorm, 0.001f)
        assertEquals(1.8f, layer.scale, 0.001f)
        assertEquals(24f, layer.rotationDeg, 0.001f)
        assertEquals(35f, layer.transform3D.rotationYDeg, 0.001f)

        // Undo 3D edit -> layer stays present and move/scale remain
        vm.undo()
        layer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(0f, layer.transform3D.rotationYDeg, 0.001f)
        assertEquals(1.8f, layer.scale, 0.001f)

        // Undo scale + rotation -> move remains
        vm.undo()
        layer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(1f, layer.scale, 0.001f)
        assertEquals(0f, layer.rotationDeg, 0.001f)
        assertEquals(0.10f, layer.offsetXNorm, 0.001f)

        // Undo slight move -> returns cleanly to origin, layer still exists
        vm.undo()
        layer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(0f, layer.offsetXNorm, 0.001f)
        assertEquals(0f, layer.offsetYNorm, 0.001f)

        // Redo restores move -> scale+rotation -> 3D
        vm.redo()
        layer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(0.10f, layer.offsetXNorm, 0.001f)

        vm.redo()
        layer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(1.8f, layer.scale, 0.001f)
        assertEquals(24f, layer.rotationDeg, 0.001f)

        vm.redo()
        layer = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals(35f, layer.transform3D.rotationYDeg, 0.001f)
        assertEquals(12f, layer.transform3D.skewXDeg, 0.001f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun transform3DPerspectiveRendersCleanlyInExportBitmapForPhotoAndText() {
        runBlocking {
            val sourceFile = File(context.cacheDir, "perspective_photo_src.png")
            val srcBmp = android.graphics.Bitmap.createBitmap(120, 120, android.graphics.Bitmap.Config.ARGB_8888)
            srcBmp.eraseColor(Color.BLUE)
            FileOutputStream(sourceFile).use { out ->
                srcBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            srcBmp.recycle()

            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()
            val mediaManager = MediaStorageManager(context)

            val doc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(
                    ImageLayer(
                        uriString = sourceFile.absolutePath,
                        originalWidth = 120,
                        originalHeight = 120,
                        transform3D = Layer3DTransform(rotationYDeg = 22f, skewXDeg = 8f)
                    ),
                    TextLayer(
                        text = "3D TEXT",
                        fontId = repo.selectedFontId.value,
                        fontSizeSp = 44f,
                        colorArgb = 0xFFFFEB3BL,
                        transform3D = Layer3DTransform(rotationXDeg = 18f, positionZ = 40f, skewYDeg = -6f)
                    )
                )
            )

            val m = LayerTransformMatrix.buildBitmapDrawMatrix(
                bitmapWidth = 120,
                bitmapHeight = 120,
                boxW = 120f,
                boxH = 120f,
                transform3D = Layer3DTransform(rotationYDeg = 25f, skewXDeg = 10f)
            )
            assertFalse("3D matrix must not be identity", m.isIdentity)

            val rendered = mediaManager.renderProjectToBitmap(doc, renderEngine, 240, 240)
            var visiblePixels = 0
            for (y in 20 until 220) {
                for (x in 20 until 220) {
                    if (Color.alpha(rendered.getPixel(x, y)) > 150) visiblePixels++
                }
            }
            rendered.recycle()
            sourceFile.delete()
            assertTrue("Perspective/3D photo and text must render visible non-blank pixels", visiblePixels > 150)
        }
    }

    @Test
    fun canvasPresetsProjectHistoryAscOrderBatchDeleteAndInEditorSwitchWorkCleanly() {
        runBlocking {
            val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
            vm.createNewProject()

            vm.selectCanvasPreset(CanvasDimensions.LANDSCAPE_16_9)
            assertEquals("16:9", vm.document.value.canvas.label)
            assertEquals(1920, vm.document.value.canvas.exportWidth)
            assertEquals(1080, vm.document.value.canvas.exportHeight)

            vm.selectCanvasPreset(CanvasDimensions.PORTRAIT_9_16)
            assertEquals("9:16", vm.document.value.canvas.label)
            assertEquals(1080, vm.document.value.canvas.exportWidth)
            assertEquals(1920, vm.document.value.canvas.exportHeight)

            val db = ProjectDatabase.getInstance(context)
            val dao = db.projectDao()
            val repo = ProjectRepository(context, dao)

            // Wait briefly for any debounced autoSave from selectCanvasPreset above, then clear DB cleanly
            vm.flushAutoSave()
            kotlinx.coroutines.delay(50L)
            val existing = dao.getAllProjectsAsc().first().map { it.id }.toSet()
            if (existing.isNotEmpty()) repo.deleteProjects(existing)

            val doc1 = ProjectDocument(id = "proj_oldest", title = "First Old", canvas = CanvasDimensions.SQUARE_1_1)
            val doc2 = ProjectDocument(id = "proj_middle", title = "Second Mid", canvas = CanvasDimensions.LANDSCAPE_16_9)
            val doc3 = ProjectDocument(id = "proj_newest", title = "Third New", canvas = CanvasDimensions.PORTRAIT_9_16)

            repo.saveDocument(doc1, thumbnailPath = null, createdAtMillis = 1000L)
            repo.saveDocument(doc2, thumbnailPath = null, createdAtMillis = 2000L)
            repo.saveDocument(doc3, thumbnailPath = null, createdAtMillis = 3000L)

            val orderedAsc = dao.getAllProjectsAsc().first().filter { it.id.startsWith("proj_") }
            assertEquals(listOf("proj_oldest", "proj_middle", "proj_newest"), orderedAsc.map { it.id })

            assertTrue(vm.openProjectFromHistory("proj_oldest"))
            assertEquals("proj_oldest", vm.document.value.id)
            vm.addTextLayer("AutoSaved Text")

            val switched = vm.switchProjectInEditor("proj_middle")
            assertTrue(switched)
            assertEquals("proj_middle", vm.document.value.id)
            val reloadedOld = repo.loadDocument("proj_oldest")
            assertNotNull(reloadedOld)
            assertEquals(1, reloadedOld!!.layers.size)
            assertEquals("AutoSaved Text", (reloadedOld.layers.first() as TextLayer).text)

            repo.deleteProjects(setOf("proj_oldest", "proj_newest"))
            val remaining = dao.getAllProjectsAsc().first()
            assertEquals(listOf("proj_middle"), remaining.map { it.id })
            repo.deleteProjects(setOf("proj_middle"))
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun transform3DRendersCleanlyForCollapsedGroupLayers() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()
            val mediaManager = MediaStorageManager(context)

            val collapsedGroup = GroupLayer(
                name = "Warped Group",
                isExpanded = false,
                children = listOf(
                    TextLayer(
                        text = "GROUP",
                        fontId = repo.selectedFontId.value,
                        fontSizeSp = 40f,
                        colorArgb = 0xFFFFEB3BL,
                        scale = 0.8f
                    )
                ),
                transform3D = Layer3DTransform(rotationYDeg = -20f, positionZ = 35f)
            )

            val doc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(collapsedGroup)
            )
            val rendered = mediaManager.renderProjectToBitmap(doc, renderEngine, 240, 240)
            var opaquePixels = 0
            for (y in 10 until 230) {
                for (x in 10 until 230) {
                    if (Color.alpha(rendered.getPixel(x, y)) > 120) opaquePixels++
                }
            }
            rendered.recycle()
            assertTrue(
                "Collapsed Group layer with 3D must render visible output pixels ($opaquePixels)",
                opaquePixels > 120
            )
        }
    }

    @Test
    fun dismissAllOverlaysAndSelectionCommitsDraftTextAndPreservesEdits() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()

        // Start a new text draft and type non-blank text, then dismiss globally -> commits & selects new layer
        vm.startNewTextDraft()
        vm.updateDraftText("Saved Global Dismiss")
        assertTrue(vm.isInlineTextEditing.value)

        vm.dismissAllOverlaysAndSelection()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        assertEquals(1, vm.document.value.layers.size)
        val createdText = vm.document.value.layers.first() as TextLayer
        assertEquals("Saved Global Dismiss", createdText.text)
        assertEquals(createdText.id, vm.document.value.selectedLayerId)

        // Second dismiss deselects cleanly
        vm.dismissAllOverlaysAndSelection()
        assertEquals(null, vm.document.value.selectedLayerId)
    }

    private fun buildMinimalOtfBytes(): ByteArray {
        val tags = listOf("CFF ", "head", "maxp", "cmap")
        val numTables = tags.size
        val headerSize = 12 + numTables * 16
        val tableBodySize = numTables * 16
        val buf = ByteBuffer.allocate(headerSize + tableBodySize).order(ByteOrder.BIG_ENDIAN)
        buf.put("OTTO".toByteArray(Charsets.US_ASCII))
        buf.putShort(numTables.toShort())
        buf.putShort(16)
        buf.putShort(0)
        buf.putShort(0)

        var offset = headerSize
        for (tag in tags) {
            buf.put(tag.toByteArray(Charsets.US_ASCII))
            buf.putInt(0)
            buf.putInt(offset)
            buf.putInt(16)
            offset += 16
        }
        val maxpIdx = tags.indexOf("maxp")
        val maxpOff = headerSize + maxpIdx * 16
        buf.putInt(maxpOff, 0x00005000)
        buf.putShort(maxpOff + 4, 24)
        return buf.array()
    }

    private fun buildMinimalSfnt(tags: List<String>): ByteArray {
        val numTables = tags.size
        val headerSize = 12 + numTables * 16
        val tableBodySize = numTables * 16
        val buf = ByteBuffer.allocate(headerSize + tableBodySize).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(0x00010000)
        buf.putShort(numTables.toShort())
        buf.putShort(16)
        buf.putShort(0)
        buf.putShort(0)

        var offset = headerSize
        for (tag in tags) {
            val tagBytes = tag.padEnd(4, ' ').substring(0, 4).toByteArray(Charsets.US_ASCII)
            buf.put(tagBytes)
            buf.putInt(0)
            buf.putInt(offset)
            buf.putInt(16)
            offset += 16
        }
        val maxpIdx = tags.indexOf("maxp")
        if (maxpIdx >= 0) {
            val maxpOff = headerSize + maxpIdx * 16
            buf.putInt(maxpOff, 0x00010000)
            buf.putShort(maxpOff + 4, 42)
        }
        return buf.array()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun textWidthReflowHandleChangesWrapWidthWithoutStretchingWhenStretchLocked() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val id = vm.addTextLayer("Responsive Wrapping Paragraph")!!

        if (!vm.transformLocks.value.stretchLocked) {
            vm.toggleStretchLock()
        }
        assertTrue(vm.transformLocks.value.stretchLocked)
        val initial = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        val initialWrap = initial.wrapWidthNorm

        // Drag Right handle inward by -40px in a 400px canvas
        vm.beginTransformTransaction()
        vm.updateSelectedTextWrapWidthTransient(
            layerId = id,
            signX = 1f,
            screenLocalDeltaX = -40f,
            boxWpx = 200f,
            canvasWpx = 400f,
            canvasHpx = 400f
        )
        vm.endTransformTransaction()

        val afterFirstDrag = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals("stretchX must remain unstretched", 1f, afterFirstDrag.stretchX, 0.0001f)
        val firstWrap = afterFirstDrag.wrapWidthNorm
        assertNotNull("wrapWidthNorm must be set on horizontal handle drag ($initialWrap -> $firstWrap)", firstWrap)
        assertTrue("wrapWidthNorm should shrink below max canvas width", firstWrap!! < 0.92f)
        assertTrue("Anchoring opposite edge shifts center leftward", afterFirstDrag.offsetXNorm < initial.offsetXNorm)

        // Second -40px inward drag must reduce wrapWidthNorm by exact 40/400 = 0.10f without stretching
        vm.beginTransformTransaction()
        vm.updateSelectedTextWrapWidthTransient(
            layerId = id,
            signX = 1f,
            screenLocalDeltaX = -40f,
            boxWpx = firstWrap * 400f,
            canvasWpx = 400f,
            canvasHpx = 400f
        )
        vm.endTransformTransaction()

        val afterSecondDrag = StudioViewModel.findLayerRecursive(vm.document.value.layers, id) as TextLayer
        assertEquals("stretchX must remain unstretched", 1f, afterSecondDrag.stretchX, 0.0001f)
        assertEquals(firstWrap - 0.10f, afterSecondDrag.wrapWidthNorm!!, 0.002f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun puppetPinMeshWarpUniversalLiveCropAndFilterEffectsRenderInExport() {
        runBlocking {
            val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
            vm.createNewProject()
            vm.setShowLayersDrawer(true)
            vm.setZoomMode(true)

            val textId = vm.addTextLayer("WARP")!!
            // Dismissing all overlays closes Layers Drawer while keeping Zoom Mode sticky
            vm.dismissAllOverlaysAndSelection()
            assertFalse(vm.showLayersDrawer.value)
            assertTrue(vm.isZoomMode.value)

            // Re-select and apply Filter styles (Blend, Glow synced to TextLayer, Opacity, Fill Color)
            vm.selectLayer(textId)
            vm.setSelectedLayerBlendMode(LayerBlendMode.SCREEN)
            vm.updateSelectedLayerEffectStyle({
                it.copy(
                    strokeWidth = 6f,
                    strokeColorArgb = 0xFF000000L,
                    glowEnabled = true,
                    glowColorArgb = 0xFFFDFF57L,
                    glowSpread = 26f,
                    glowSize = 20f
                )
            }, transient = false)
            vm.setSelectedLayerOpacity(0.85f)
            vm.setSelectedLayerFillColor(0xFF00E5FFL)

            // Apply Universal Live Crop on TextLayer
            vm.updateSelectedLayerCrop { ImageCropRect(left = 0.05f, top = 0.05f, right = 0.95f, bottom = 0.95f) }

            val t = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
            assertEquals(LayerBlendMode.SCREEN, t.blendMode)
            assertEquals(6f, t.strokeWidth, 0.01f)
            assertTrue(t.glowEnabled)
            assertEquals(0xFFFDFF57L, t.glowColorArgb)
            assertEquals(26f, t.glowSpread, 0.01f)
            assertEquals(20f, t.glowSize, 0.01f)
            assertEquals(0xFF00E5FFL, t.fillStyle.fillColorArgb)
            assertEquals(0.05f, t.liveCrop.left, 0.001f)

            // Verify export renders visibly without errors
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()
            val mediaManager = MediaStorageManager(context)
            val bmp = mediaManager.renderProjectToBitmap(vm.document.value, renderEngine, 240, 240)
            var nonEmpty = 0
            for (y in 20 until 220) {
                for (x in 20 until 220) {
                    if (Color.alpha(bmp.getPixel(x, y)) > 20) nonEmpty++
                }
            }
            bmp.recycle()
            assertTrue("Filter + Universal LiveCrop export must produce visible pixels", nonEmpty > 40)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun tightOpaqueBoundsMatchTransparentPngContentAfterCrop() {
        val bmp = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        // Opaque content only in center 20..80 X and 30..70 Y
        val paint = android.graphics.Paint().apply { color = Color.CYAN }
        canvas.drawRect(20f, 30f, 80f, 70f, paint)

        val uncropped = com.example.data.LayerEffectsHelper.computeTightOpaqueBoundsNorm(
            bmp = bmp,
            cropNorm = ImageCropRect(),
            cropShape = ImageCropShape.RECTANGLE
        )
        assertTrue(uncropped.left in 0.17f..0.22f)
        assertTrue(uncropped.top in 0.27f..0.32f)
        assertTrue(uncropped.right in 0.78f..0.83f)
        assertTrue(uncropped.bottom in 0.68f..0.73f)

        val cropped = com.example.data.LayerEffectsHelper.computeTightOpaqueBoundsNorm(
            bmp = bmp,
            cropNorm = ImageCropRect(left = 0.25f, top = 0.2f, right = 0.7f, bottom = 0.8f),
            cropShape = ImageCropShape.RECTANGLE
        )
        assertTrue(cropped.left <= 0.02f)
        assertTrue(cropped.right >= 0.98f)
        assertTrue(cropped.top in 0.13f..0.20f)
        assertTrue(cropped.bottom in 0.78f..0.86f)
        bmp.recycle()
    }

    @Test
    fun autoSavePersistsEditsToRoomDatabaseWithoutManualSave() {
        runBlocking {
            val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
            vm.createNewProject()
            val projectId = vm.document.value.id
            val addedId = vm.addTextLayer("Auto Saved Layer")!!
            vm.flushAutoSave()
            kotlinx.coroutines.delay(150L)

            val db = ProjectDatabase.getInstance(context)
            val repo = ProjectRepository(context, db.projectDao())
            val persisted = repo.loadDocument(projectId)
            assertNotNull("Auto-saved project must be persisted to Room immediately", persisted)
            val persistedLayer = persisted!!.layers.firstOrNull { it.id == addedId } as? TextLayer
            assertNotNull("Added text layer must exist in auto-saved document", persistedLayer)
            assertEquals("Auto Saved Layer", persistedLayer!!.text)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun autoCropped5KExportRemovesOuterBlankSpaceAndPreservesMultiObjectGaps() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()
            val mediaManager = MediaStorageManager(context)

            val redBoxFile = File(context.cacheDir, "autocrop_red_box.png")
            val blueBoxFile = File(context.cacheDir, "autocrop_blue_box.png")
            android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
                bmp.eraseColor(Color.RED)
                FileOutputStream(redBoxFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
            android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
                bmp.eraseColor(Color.BLUE)
                FileOutputStream(blueBoxFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }

            // 1. Single small object with huge blank outer margins -> auto-cropped export must scale long edge to 5K and fill tightly
            val singleDoc = ProjectDocument(
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(
                    ImageLayer(
                        uriString = redBoxFile.absolutePath,
                        originalWidth = 64,
                        originalHeight = 64,
                        scale = 0.25f
                    )
                )
            )
            val singleCropped = mediaManager.renderAutoCroppedProjectToBitmap(
                document = singleDoc,
                fontRenderEngine = renderEngine,
                viewportAspectRatio = 0.6f,
                targetLongEdge = 5120
            )
            assertEquals(5120, maxOf(singleCropped.width, singleCropped.height))
            val singleCenter = singleCropped.getPixel(singleCropped.width / 2, singleCropped.height / 2)
            assertTrue("Center of single auto-cropped export must be solid red", Color.red(singleCenter) > 200 && Color.alpha(singleCenter) > 200)
            // Sample near top & left edges (accounting for the 2px locator AA pad): must contain opaque red pixels near bounds, not large empty margins
            var nearEdgeOpaque = 0
            val band = (singleCropped.width * 0.08f).toInt().coerceAtLeast(16)
            for (y in band until singleCropped.height - band step 128) {
                for (x in 0 until band step 16) {
                    if (Color.alpha(singleCropped.getPixel(x, y)) > 150) nearEdgeOpaque++
                }
            }
            assertTrue("Outer left margin must be tightly cropped (nearEdgeOpaque=$nearEdgeOpaque)", nearEdgeOpaque > 0)
            singleCropped.recycle()

            // 2. Two separated objects with a gap between them -> keeps exact middle gap intact while removing outer margins
            val multiDoc = ProjectDocument(
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(
                    ImageLayer(
                        uriString = redBoxFile.absolutePath,
                        originalWidth = 64,
                        originalHeight = 64,
                        offsetYNorm = -0.30f,
                        scale = 0.22f
                    ),
                    ImageLayer(
                        uriString = blueBoxFile.absolutePath,
                        originalWidth = 64,
                        originalHeight = 64,
                        offsetYNorm = 0.30f,
                        scale = 0.22f
                    )
                )
            )
            val multiCropped = mediaManager.renderAutoCroppedProjectToBitmap(
                document = multiDoc,
                fontRenderEngine = renderEngine,
                viewportAspectRatio = 0.7f,
                targetLongEdge = 1024
            )
            val midRowY = multiCropped.height / 2
            var middleGapOpaque = 0
            for (x in 0 until multiCropped.width step 8) {
                if (Color.alpha(multiCropped.getPixel(x, midRowY)) > 10) middleGapOpaque++
            }
            assertEquals("Gap between two separated objects must stay transparent", 0, middleGapOpaque)

            val topBandPx = multiCropped.getPixel(multiCropped.width / 2, (multiCropped.height * 0.12f).toInt())
            val bottomBandPx = multiCropped.getPixel(multiCropped.width / 2, (multiCropped.height * 0.88f).toInt())
            assertTrue("Top object (red) must remain at top", Color.red(topBandPx) > 200 && Color.alpha(topBandPx) > 200)
            assertTrue("Bottom object (blue) must remain at bottom", Color.blue(bottomBandPx) > 200 && Color.alpha(bottomBandPx) > 200)

            multiCropped.recycle()
            redBoxFile.delete()
            blueBoxFile.delete()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun savedMediaListingAndShareUriReflectExportedFiles() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()
            val mediaManager = MediaStorageManager(context)

            val exportsDir = File(context.filesDir, "exports")
            exportsDir.listFiles()?.forEach { it.delete() }

            val doc = ProjectDocument(
                layers = listOf(
                    TextLayer(
                        text = "EXPORT",
                        fontId = repo.selectedFontId.value,
                        fontSizeSp = 48f,
                        colorArgb = 0xFF00C853L
                    )
                )
            )
            val result = mediaManager.exportAutoCroppedImageToAppAndGallery(
                document = doc,
                fontRenderEngine = renderEngine,
                format = ExportImageFormat.PNG,
                viewportAspectRatio = 1f,
                targetLongEdge = 512
            )
            assertTrue(result.isSuccess)
            val exported = result.getOrThrow()
            assertTrue(exported.file.exists())
            assertTrue(exported.width > 0 && exported.height > 0)

            val savedList = mediaManager.listSavedMedia()
            val found = savedList.firstOrNull { it.displayName == exported.file.name }
            assertNotNull("Exported image must appear in Saved Media list", found)
            assertEquals("PNG", found!!.formatLabel)
            assertEquals(exported.width, found.width)
            assertEquals(exported.height, found.height)
            assertEquals(exported.file.length(), found.sizeBytes)

            val shareUri = mediaManager.getShareUriForSavedMedia(found)
            assertNotNull("Share URI must be generated for exported file", shareUri)
            exported.file.delete()
        }
    }

    @Test
    fun unlimitedLayersAndPrivateLocalCopyWorkByDefault() {
        runBlocking {
            val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
            vm.createNewProject()

            repeat(8) { idx ->
                val added = vm.addTextLayer("Layer $idx")
                assertNotNull("Adding layer #$idx should succeed with unlimited layers", added)
            }
            assertEquals(8, vm.document.value.layers.size)

            // Importing an image copies it inside app filesDir/projects_media so deleting original gallery file preserves it
            val galleryFile = File(context.cacheDir, "temp_gallery_${System.nanoTime()}.png")
            val bmp = android.graphics.Bitmap.createBitmap(40, 40, android.graphics.Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.MAGENTA)
            FileOutputStream(galleryFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()

            val mediaManager = MediaStorageManager(context)
            val imported = mediaManager.importImage(
                sourceUri = android.net.Uri.fromFile(galleryFile),
                projectId = vm.document.value.id,
                keepLocalCopy = true
            )
            assertEquals(40, imported.width)
            assertEquals(40, imported.height)
            assertTrue("Imported uri must live inside app private storage", imported.uriString.contains(context.filesDir.absolutePath))

            // Delete original gallery file -> app's private copy remains intact
            assertTrue(galleryFile.delete())
            assertTrue("App private copy must survive deletion of gallery source", File(imported.uriString).exists())
            File(imported.uriString).delete()
        }
    }

    @Test
    fun outlineBackgroundRadiusLeavesRenderedBoxSizeUnchanged() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val baseText = TextLayer(
                text = "Ok",
                fontId = repo.selectedFontId.value,
                fontSizeSp = 38f,
                accent = LayerAccentStyle(
                    mode = LayerAccentMode.BACKGROUND,
                    bgCornerRadius = 0f,
                    bgPadding = 14f
                )
            )
            val roundedText = baseText.copy(
                accent = baseText.accent.copy(bgCornerRadius = 64f)
            )

            val baseBounds = renderEngine.measureTextLayerBounds(baseText, 76f, 600f)
            val roundedBounds = renderEngine.measureTextLayerBounds(roundedText, 76f, 600f)

            assertEquals(baseBounds.widthPx, roundedBounds.widthPx, 0.001f)
            assertEquals(baseBounds.heightPx, roundedBounds.heightPx, 0.001f)
            assertEquals(14f, roundedText.accent.bgPadding, 0.001f)
        }
    }

    @Test
    fun finiteCanvasClampsObjectsAtAllFourCanvasEdgesAndCorners() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.updateCanvasViewportSize(400f, 800f)

        val textId = vm.addTextLayer("Ok")!!

        // Drag far beyond top-right corner -> must stop cleanly flush inside canvas right & top edges
        vm.transformLayerTransient(textId, deltaXNorm = 2.0f, deltaYNorm = -2.0f, scaleFactor = 1f, rotationDelta = 0f)
        vm.endTransformTransaction()
        val topRight = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Finite canvas must clamp X within right edge (got ${topRight.offsetXNorm})", topRight.offsetXNorm in 0.1f..0.499f)
        assertTrue("Finite canvas must clamp Y within top edge (got ${topRight.offsetYNorm})", topRight.offsetYNorm in -0.499f..-0.1f)

        // Move far beyond bottom-left corner -> must stop cleanly flush inside canvas left & bottom edges
        vm.moveSelectedLayerXYTransient(deltaXNorm = -3.0f, deltaYNorm = 3.0f)
        vm.endTransformTransaction()
        val bottomLeft = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Finite canvas must clamp X within left edge (got ${bottomLeft.offsetXNorm})", bottomLeft.offsetXNorm in -0.499f..-0.1f)
        assertTrue("Finite canvas must clamp Y within bottom edge (got ${bottomLeft.offsetYNorm})", bottomLeft.offsetYNorm in 0.1f..0.499f)

        // Photo layer also stops strictly inside finite canvas bounds
        val imgFile = File(context.cacheDir, "bounded_test_img_${System.nanoTime()}.png")
        android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(Color.RED)
            FileOutputStream(imgFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
        val imgLayer = ImageLayer(
            uriString = imgFile.absolutePath,
            originalWidth = 100,
            originalHeight = 100,
            scale = 0.5f
        )
        runBlocking {
            val docWithImg = vm.document.value.copy(
                layers = listOf(imgLayer),
                selectedLayerId = imgLayer.id,
                selectionOrder = listOf(imgLayer.id)
            )
            val db = ProjectDatabase.getInstance(context)
            val repo = ProjectRepository(context, db.projectDao())
            repo.saveDocument(docWithImg, null)
            assertTrue(vm.openProjectFromHistory(docWithImg.id))

            vm.transformLayerTransient(imgLayer.id, deltaXNorm = 1.5f, deltaYNorm = 1.5f, scaleFactor = 1f, rotationDelta = 0f)
            vm.endTransformTransaction()
            val movedImg = StudioViewModel.findLayerRecursive(vm.document.value.layers, imgLayer.id) as ImageLayer
            assertTrue("Image X must stay clamped inside right edge (got ${movedImg.offsetXNorm})", movedImg.offsetXNorm in 0.05f..0.495f)
            assertTrue("Image Y must stay clamped inside bottom edge (got ${movedImg.offsetYNorm})", movedImg.offsetYNorm in 0.05f..0.495f)
            repo.deleteProject(docWithImg.id)
        }
        imgFile.delete()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun reopeningRecentProjectAfterExportRestoresUncroppedDocumentWithoutCheckerboard() {
        runBlocking {
            val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
            vm.createNewProject()
            vm.updateCanvasViewportSize(400f, 800f)
            val textId = vm.addTextLayer("Ok")!!
            vm.updateSelectedLayerEffectStyle({
                it.copy(
                    accent = LayerAccentStyle(
                        mode = LayerAccentMode.BACKGROUND,
                        bgCornerRadius = 12f,
                        bgPadding = 24f
                    )
                )
            }, transient = false)
            vm.moveSelectedLayerXYTransient(0.15f, -0.20f)
            vm.endTransformTransaction()

            val originalDoc = vm.document.value
            val projectId = originalDoc.id

            // Simulate export (5K auto-crop) + back save to history
            val exported = vm.mediaManager.exportAutoCroppedImageToAppAndGallery(
                document = originalDoc,
                fontRenderEngine = vm.fontRenderEngine,
                format = ExportImageFormat.PNG,
                viewportAspectRatio = 0.5f,
                targetLongEdge = 1024
            )
            assertTrue(exported.isSuccess)
            exported.getOrThrow().file.delete()

            // Even if legacy Room entry had checkerboardPreviewEnabled = true, reopening disables grid & preserves exact layers
            val legacyDoc = originalDoc.copy(
                background = originalDoc.background.copy(checkerboardPreviewEnabled = true)
            )
            vm.projectRepository.saveDocument(legacyDoc, null)

            assertTrue(vm.openProjectFromHistory(projectId))
            val reopened = vm.document.value
            assertFalse("Reopened project must never enable checkerboard grid", reopened.background.checkerboardPreviewEnabled)
            val reopenedLayer = StudioViewModel.findLayerRecursive(reopened.layers, textId) as TextLayer
            assertEquals("Ok", reopenedLayer.text)
            assertEquals(0.15f, reopenedLayer.offsetXNorm, 0.001f)
            assertEquals(-0.20f, reopenedLayer.offsetYNorm, 0.001f)
            assertEquals(24f, reopenedLayer.accent.bgPadding, 0.001f)
            vm.projectRepository.deleteProject(projectId)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun tightContourBackgroundHugsMultiLineGlyphsAndSupportsShrinkToZero() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            fun renderContourPixels(bgPadding: Float): Pair<android.graphics.Bitmap, Int> {
                val layer = TextLayer(
                    text = "ok\nsir please",
                    fontId = repo.selectedFontId.value,
                    fontSizeSp = 40f,
                    colorArgb = 0xFF000000L,
                    align = TextAlignOption.CENTER,
                    accent = LayerAccentStyle(
                        mode = LayerAccentMode.BACKGROUND,
                        accentColorArgb = 0xFFFFFFFFL,
                        bgCornerRadius = 14f,
                        bgPadding = bgPadding
                    )
                )
                val bmp = android.graphics.Bitmap.createBitmap(420, 260, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                canvas.translate(210f, 130f)
                renderEngine.drawTextLayerOnCanvas(canvas, layer, 64f, 380f)
                var whiteBgCount = 0
                for (y in 0 until bmp.height) {
                    for (x in 0 until bmp.width) {
                        val px = bmp.getPixel(x, y)
                        if (Color.alpha(px) > 128 && Color.red(px) > 200 && Color.green(px) > 200 && Color.blue(px) > 200) {
                            whiteBgCount++
                        }
                    }
                }
                return bmp to whiteBgCount
            }

            val (tightBmp, tightCount) = renderContourPixels(0f)
            val (defaultBmp, defaultCount) = renderContourPixels(12f)
            val (largeBmp, largeCount) = renderContourPixels(32f)

            // Verify shrinking to 0f clings tighter than default (fewer pixels), and expanding increases area
            assertTrue("0f tight hug ($tightCount) must be smaller than default 12f ($defaultCount)", tightCount in 200 until defaultCount)
            assertTrue("Expanded 32f ($largeCount) must be larger than default 12f ($defaultCount)", largeCount > defaultCount)

            // Verify multi-line contour shape on "ok\nsir please":
            // Top-row edges aligned above the wide ends of "sir please" must stay TRANSPARENT (not a giant rectangle box!)
            var bottomLeftActiveX = Int.MAX_VALUE
            var topActiveMinX = Int.MAX_VALUE
            var firstOpaqueY = -1
            var lastOpaqueY = -1
            for (y in 0 until defaultBmp.height) {
                for (x in 0 until defaultBmp.width) {
                    if (Color.alpha(defaultBmp.getPixel(x, y)) > 150) {
                        if (firstOpaqueY == -1) firstOpaqueY = y
                        lastOpaqueY = y
                    }
                }
            }
            val topBandY = firstOpaqueY + 8
            val botBandY = lastOpaqueY - 8
            for (x in 0 until defaultBmp.width) {
                if (Color.alpha(defaultBmp.getPixel(x, topBandY)) > 150) {
                    topActiveMinX = minOf(topActiveMinX, x)
                }
                if (Color.alpha(defaultBmp.getPixel(x, botBandY)) > 150) {
                    bottomLeftActiveX = minOf(bottomLeftActiveX, x)
                }
            }
            assertTrue(
                "Top narrow line ('ok') left edge ($topActiveMinX) must be significantly narrower than bottom wide line ('sir please') left edge ($bottomLeftActiveX)",
                topActiveMinX > bottomLeftActiveX + 18
            )

            tightBmp.recycle()
            defaultBmp.recycle()
            largeBmp.recycle()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun threeDTextRendersDirectionalExtrusionAndGradientTwoColorMixing() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            fun render3DBitmap(
                angleDeg: Float,
                colorMode: ThreeDColorMode,
                styleType: ThreeDStyleType
            ): android.graphics.Bitmap {
                val layer = TextLayer(
                    text = "NICE",
                    fontId = repo.selectedFontId.value,
                    fontSizeSp = 44f,
                    colorArgb = 0xFFFF6D1FL,
                    accent = LayerAccentStyle(
                        mode = LayerAccentMode.THREE_D,
                        threeDType = styleType,
                        threeDColorMode = colorMode,
                        threeDDepth = 24f,
                        threeDAngleDeg = angleDeg,
                        threeDDarken = 0f,
                        threeDColorArgb = 0xFF00AAFFL,
                        threeDGradientEndArgb = 0xFFFF0088L,
                        threeDOpacity = 1f
                    )
                )
                val bmp = android.graphics.Bitmap.createBitmap(420, 260, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                canvas.translate(210f, 130f)
                renderEngine.drawTextLayerOnCanvas(canvas, layer, 64f, 380f)
                return bmp
            }

            // 1. Directional angle shifts 3D body bounds to the right (0°) vs left (180°)
            val rightBmp = render3DBitmap(0f, ThreeDColorMode.SOLID, ThreeDStyleType.EXTRUDE)
            val leftBmp = render3DBitmap(180f, ThreeDColorMode.SOLID, ThreeDStyleType.EXTRUDE)

            var rightMaxX = 0
            var leftMinX = leftBmp.width
            for (y in 0 until rightBmp.height) {
                for (x in 0 until rightBmp.width) {
                    if (Color.alpha(rightBmp.getPixel(x, y)) > 80) rightMaxX = maxOf(rightMaxX, x)
                    if (Color.alpha(leftBmp.getPixel(x, y)) > 80) leftMinX = minOf(leftMinX, x)
                }
            }
            var leftMaxX = 0
            for (y in 0 until leftBmp.height) {
                for (x in 0 until leftBmp.width) {
                    if (Color.alpha(leftBmp.getPixel(x, y)) > 80) leftMaxX = maxOf(leftMaxX, x)
                }
            }
            assertTrue("Angle 0° should extrude further right ($rightMaxX) than 180° ($leftMaxX)", rightMaxX > leftMaxX + 10)
            rightBmp.recycle()
            leftBmp.recycle()

            // 2. Gradient 2-color mixing contains magenta tail color (#FF0088) in addition to front cyan (#00AAFF) & face orange
            val gradBmp = render3DBitmap(45f, ThreeDColorMode.GRADIENT, ThreeDStyleType.EXTRUDE)
            var hasMagentaTail = false
            for (y in 0 until gradBmp.height) {
                for (x in 0 until gradBmp.width) {
                    val px = gradBmp.getPixel(x, y)
                    if (Color.alpha(px) > 180 && Color.red(px) > 180 && Color.green(px) < 60 && Color.blue(px) > 90) {
                        hasMagentaTail = true
                        break
                    }
                }
                if (hasMagentaTail) break
            }
            gradBmp.recycle()
            assertTrue("2-color Gradient 3D extrusion must render mixed back color pixels", hasMagentaTail)

            // 3. Perspective & 3D Shadow render cleanly with visible pixels
            val perspBmp = render3DBitmap(52f, ThreeDColorMode.AUTO, ThreeDStyleType.PERSPECTIVE)
            val shBmp = render3DBitmap(52f, ThreeDColorMode.SOLID, ThreeDStyleType.SHADOW_3D)
            var perspOpaque = 0
            var shOpaque = 0
            for (y in 0 until perspBmp.height step 2) {
                for (x in 0 until perspBmp.width step 2) {
                    if (Color.alpha(perspBmp.getPixel(x, y)) > 50) perspOpaque++
                    if (Color.alpha(shBmp.getPixel(x, y)) > 20) shOpaque++
                }
            }
            perspBmp.recycle()
            shBmp.recycle()
            assertTrue("Perspective 3D must render pixels", perspOpaque > 50)
            assertTrue("3D Shadow must render pixels", shOpaque > 50)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun canvasIndependentCombinedBoundsIncludesOutOfWorkspaceObjectsAndPreservesGaps() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()
            val mediaManager = MediaStorageManager(context)

            val greenFile = File(context.cacheDir, "canvas_ind_green.png")
            val yellowFile = File(context.cacheDir, "canvas_ind_yellow.png")
            android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
                bmp.eraseColor(Color.GREEN)
                FileOutputStream(greenFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
            android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
                bmp.eraseColor(Color.YELLOW)
                FileOutputStream(yellowFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }

            // Place objects completely outside [-0.5..+0.5] workspace bounds to verify canvas-independent export
            val doc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(
                    ImageLayer(
                        uriString = greenFile.absolutePath,
                        originalWidth = 64,
                        originalHeight = 64,
                        offsetXNorm = -0.95f,
                        offsetYNorm = 0f,
                        scale = 0.25f
                    ),
                    TextLayer(
                        text = "PNG",
                        fontId = repo.selectedFontId.value,
                        fontSizeSp = 36f,
                        colorArgb = 0xFFFFFFFFL,
                        offsetXNorm = 0f,
                        offsetYNorm = 0.35f,
                        rotationDeg = 18f
                    ),
                    ImageLayer(
                        uriString = yellowFile.absolutePath,
                        originalWidth = 64,
                        originalHeight = 64,
                        offsetXNorm = 0.95f,
                        offsetYNorm = 0f,
                        scale = 0.25f
                    )
                )
            )

            val boundsResult = com.example.export.CombinedBoundsCalculator.calculate(
                document = doc,
                fontRenderEngine = renderEngine,
                viewportAspectRatio = 1f,
                imageSizeProvider = { 64 to 64 }
            )
            assertTrue("Union width must exceed 360px workspace when objects extend beyond workspace edges", boundsResult.combinedBounds.width > 600f)

            val rendered = mediaManager.renderAutoCroppedProjectToBitmap(
                document = doc,
                fontRenderEngine = renderEngine,
                viewportAspectRatio = 1f,
                targetLongEdge = 1024
            )
            val leftSample = rendered.getPixel(16, (rendered.height * 0.35f).toInt())
            val rightSample = rendered.getPixel(rendered.width - 16, (rendered.height * 0.35f).toInt())
            assertTrue("Left out-of-canvas green object must be exported without clipping", Color.green(leftSample) > 200 && Color.alpha(leftSample) > 200)
            assertTrue("Right out-of-canvas yellow object must be exported without clipping", Color.red(rightSample) > 200 && Color.green(rightSample) > 200 && Color.alpha(rightSample) > 200)

            rendered.recycle()
            greenFile.delete()
            yellowFile.delete()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun tiledStreamingLosslessPngMatchesExactAlphaAndMultiTileWideExport() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()
            val mediaManager = MediaStorageManager(context)

            val leftImgFile = File(context.cacheDir, "tiled_left.png")
            val rightImgFile = File(context.cacheDir, "tiled_right.png")
            android.graphics.Bitmap.createBitmap(120, 120, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
                bmp.eraseColor(Color.argb(180, 220, 40, 80))
                FileOutputStream(leftImgFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
            android.graphics.Bitmap.createBitmap(120, 120, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
                bmp.eraseColor(Color.argb(255, 20, 160, 240))
                FileOutputStream(rightImgFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }

            // Wide composition exported at 2600px long edge so width > MAX_TILE_WIDTH (2048) -> exercises 2D horizontal + vertical tiles
            val doc = ProjectDocument(
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(
                    ImageLayer(
                        uriString = leftImgFile.absolutePath,
                        originalWidth = 120,
                        originalHeight = 120,
                        offsetXNorm = -0.8f,
                        scale = 0.25f
                    ),
                    TextLayer(
                        text = "TILED PNG EXPORT",
                        fontId = repo.selectedFontId.value,
                        fontSizeSp = 32f,
                        colorArgb = 0xFFFFFFFFL,
                        offsetXNorm = 0f,
                        offsetYNorm = 0f
                    ),
                    ImageLayer(
                        uriString = rightImgFile.absolutePath,
                        originalWidth = 120,
                        originalHeight = 120,
                        offsetXNorm = 0.8f,
                        scale = 0.25f
                    )
                )
            )

            val exportedRes = mediaManager.exportAutoCroppedImageToAppAndGallery(
                document = doc,
                fontRenderEngine = renderEngine,
                format = ExportImageFormat.PNG,
                viewportAspectRatio = 1f,
                targetLongEdge = 2600
            )
            assertTrue("Tiled lossless PNG export must succeed", exportedRes.isSuccess)
            val exported = exportedRes.getOrThrow()
            assertEquals(2600, maxOf(exported.width, exported.height))

            val decoded = android.graphics.BitmapFactory.decodeFile(exported.file.absolutePath)
            assertNotNull("Decoded streamed PNG must be valid", decoded)
            assertEquals(exported.width, decoded!!.width)
            assertEquals(exported.height, decoded.height)

            // Verify semi-transparent left tile preserves exact straight alpha & RGB color (180, 220, 40, 80)
            val leftPx = decoded.getPixel(20, decoded.height / 2)
            assertTrue("Left semi-transparent alpha (~180) must be preserved (got ${Color.alpha(leftPx)})", kotlin.math.abs(Color.alpha(leftPx) - 180) <= 3)
            assertTrue("Left red channel (~220) must be lossless (got ${Color.red(leftPx)})", kotlin.math.abs(Color.red(leftPx) - 220) <= 3)

            // Verify right tile across 2048px tile seam renders solid cyan-blue
            val rightPx = decoded.getPixel(decoded.width - 20, decoded.height / 2)
            assertEquals(255, Color.alpha(rightPx))
            assertTrue("Right tile blue channel must be lossless (got ${Color.blue(rightPx)})", kotlin.math.abs(Color.blue(rightPx) - 240) <= 3)

            // Verify transparent gap preserves zero alpha
            val topGapPx = decoded.getPixel(decoded.width / 2, 4)
            assertEquals("Top transparent margin outside text box must remain alpha=0", 0, Color.alpha(topGapPx))

            decoded.recycle()
            exported.file.delete()
            leftImgFile.delete()
            rightImgFile.delete()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun outlineBackgroundAndTextured3DAutoRenderDistinctPixels() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            fun countOpaqueAndColored(bmp: android.graphics.Bitmap): Int {
                var count = 0
                for (y in 0 until bmp.height step 2) {
                    for (x in 0 until bmp.width step 2) {
                        if (Color.alpha(bmp.getPixel(x, y)) > 15) count++
                    }
                }
                return count
            }

            fun bitmapHash(bmp: android.graphics.Bitmap): Long {
                var h = 1125899906842597L
                for (y in 0 until bmp.height step 2) {
                    for (x in 0 until bmp.width step 2) {
                        h = h * 31L + bmp.getPixel(x, y).toLong()
                    }
                }
                return h
            }

            // 1. All ThreeDStyleType variants produce distinct non-empty output
            val styleHashes = mutableSetOf<Long>()
            ThreeDStyleType.entries.forEach { threeDStyle ->
                val layer = TextLayer(
                    text = "Aa",
                    fontId = repo.selectedFontId.value,
                    fontSizeSp = 44f,
                    colorArgb = 0xFFE50914L,
                    accent = LayerAccentStyle(
                        mode = LayerAccentMode.THREE_D,
                        threeDEnabled = true,
                        threeDType = threeDStyle,
                        threeDColorMode = ThreeDColorMode.AUTO,
                        threeDDepth = 20f,
                        threeDAngleDeg = 52f,
                        threeDDarken = 0.35f
                    )
                )
                val bmp = android.graphics.Bitmap.createBitmap(240, 160, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                canvas.translate(120f, 80f)
                renderEngine.drawTextLayerOnCanvas(canvas, layer, 60f, 220f)
                assertTrue("3D style $threeDStyle must render pixels", countOpaqueAndColored(bmp) > 40)
                styleHashes += bitmapHash(bmp)
                bmp.recycle()
            }
            assertEquals("All 3D styles must produce distinct output", ThreeDStyleType.entries.size, styleHashes.size)

            // 2. Simultaneous multi-effect rendering (Outline + Background + 3D) + Texture Auto 3D
            val texPatternBmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).apply {
                val c = android.graphics.Canvas(this)
                c.drawColor(Color.YELLOW)
                val p = android.graphics.Paint().apply { color = Color.MAGENTA }
                c.drawRect(0f, 0f, 32f, 32f, p)
            }
            val texturedLayer = TextLayer(
                text = "Aa",
                fontId = repo.selectedFontId.value,
                fontSizeSp = 44f,
                colorArgb = 0xFF1E6BFFL,
                fillStyle = LayerFillStyle(fillMediaUri = "file:///tex.png", fillMediaEnabled = true, fillMediaOpacity = 1f),
                accent = LayerAccentStyle(
                    mode = LayerAccentMode.THREE_D,
                    enabledEffects = setOf(
                        LayerAccentMode.OUTLINE,
                        LayerAccentMode.BACKGROUND,
                        LayerAccentMode.THREE_D
                    ),
                    outlineEnabled = true,
                    outlineWidth = 4f,
                    accentColorArgb = 0xFFFFFFFFL,
                    bgEnabled = true,
                    bgPadding = 10f,
                    threeDEnabled = true,
                    threeDType = ThreeDStyleType.EXTRUDE,
                    threeDColorMode = ThreeDColorMode.AUTO,
                    threeDDepth = 20f
                )
            )
            val combinedBmp = android.graphics.Bitmap.createBitmap(280, 200, android.graphics.Bitmap.Config.ARGB_8888)
            val combinedCanvas = android.graphics.Canvas(combinedBmp)
            combinedCanvas.translate(140f, 100f)
            renderEngine.drawTextLayerOnCanvas(combinedCanvas, texturedLayer, 60f, 220f, fillMediaBmp = texPatternBmp)
            assertTrue("Simultaneous textured 3D + Outline + Background must render pixels", countOpaqueAndColored(combinedBmp) > 60)
            combinedBmp.recycle()

            // 3. Raster LayerEffectsHelper applies 3D Auto with Texture without error
            val src = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.WHITE)
            }
            val res = LayerEffectsHelper.applyFillAndOuterEffects(
                sourceBmp = src,
                fillStyle = LayerFillStyle(fillMediaUri = "file:///tex.png", fillMediaEnabled = true, fillMediaOpacity = 1f),
                fillMediaBmp = texPatternBmp,
                effectStyle = LayerEffectStyle(
                    accent = LayerAccentStyle(
                        mode = LayerAccentMode.THREE_D,
                        threeDEnabled = true,
                        threeDColorMode = ThreeDColorMode.AUTO,
                        threeDDepth = 16f
                    )
                ),
                applyOuterStrokeAndShadow = true
            )
            assertTrue("Raster textured 3D Auto must produce expanded bitmap", res.bitmap.width >= src.width && res.bitmap.height >= src.height)
            if (res.bitmap !== src) res.bitmap.recycle()
            texPatternBmp.recycle()
            val texBmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.RED)
            }
            val disabledStyle = LayerFillStyle(fillMediaUri = "file:///tex.png", fillMediaEnabled = false, fillMediaOpacity = 1f)
            assertFalse(disabledStyle.hasActiveTexture())
            val enabledTexRes = LayerEffectsHelper.applyFillAndOuterEffects(
                sourceBmp = src,
                fillStyle = LayerFillStyle(fillMediaUri = "file:///tex.png", fillMediaEnabled = true, fillMediaOpacity = 0.8f),
                fillMediaBmp = texBmp,
                effectStyle = LayerEffectStyle(),
                applyOuterStrokeAndShadow = true
            )
            assertTrue("Enabled texture must composite non-empty masked pixels", countOpaqueAndColored(enabledTexRes.bitmap) > 500)
            if (enabledTexRes.bitmap !== src) enabledTexRes.bitmap.recycle()
            texBmp.recycle()
            src.recycle()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun exportPreviewAndCropModesPreserveCanvasForManualAndTightCropForAutomatic() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val sqFile = File(context.cacheDir, "crop_mode_test_sq.png")
            android.graphics.Bitmap.createBitmap(80, 80, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
                bmp.eraseColor(Color.CYAN)
                FileOutputStream(sqFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }

            val doc = ProjectDocument(
                canvas = CanvasDimensions.PORTRAIT_9_16,
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(
                    ImageLayer(
                        uriString = sqFile.absolutePath,
                        originalWidth = 80,
                        originalHeight = 80,
                        offsetXNorm = 0f,
                        offsetYNorm = 0f,
                        scale = 0.25f
                    )
                )
            )
            val viewportAspect = 9f / 16f
            val engine = KotlinExportEngine(context)

            // Automatic preview tightly crops the centered square object (~1:1 aspect)
            val autoPreview = engine.renderExportPreview(
                document = doc,
                fontRenderEngine = renderEngine,
                format = ExportImageFormat.PNG,
                cropMode = ExportCropMode.AUTOMATIC,
                viewportAspectRatio = viewportAspect,
                targetLongEdge5K = 5000
            )
            val autoRatio = autoPreview.outputWidth.toFloat() / autoPreview.outputHeight.toFloat()
            assertTrue("Automatic crop should produce near-square bounds around square object (ratio=$autoRatio)", autoRatio in 0.85f..1.18f)
            assertEquals(5000, maxOf(autoPreview.outputWidth, autoPreview.outputHeight))
            assertTrue(autoPreview.previewBitmap.width > 0 && autoPreview.previewBitmap.height > 0)
            val autoCenterPx = autoPreview.previewBitmap.getPixel(autoPreview.previewBitmap.width / 2, autoPreview.previewBitmap.height / 2)
            assertTrue(Color.alpha(autoCenterPx) > 200)
            autoPreview.previewBitmap.recycle()

            // Manual preview exports the entire 9:16 portrait canvas (height significantly > width, transparent edges around centered square)
            val manualPreview = engine.renderExportPreview(
                document = doc,
                fontRenderEngine = renderEngine,
                format = ExportImageFormat.PNG,
                cropMode = ExportCropMode.MANUAL,
                viewportAspectRatio = viewportAspect,
                targetLongEdge5K = 5000
            )
            val manualRatio = manualPreview.outputWidth.toFloat() / manualPreview.outputHeight.toFloat()
            assertEquals("Manual crop must preserve full 9:16 portrait canvas ratio", 9f / 16f, manualRatio, 0.02f)
            assertEquals(5000, manualPreview.outputHeight)
            val topEdgePx = manualPreview.previewBitmap.getPixel(manualPreview.previewBitmap.width / 2, 4)
            assertEquals("Manual PNG canvas outside center object must stay transparent", 0, Color.alpha(topEdgePx))
            manualPreview.previewBitmap.recycle()

            // JPG preview flattens background white instead of transparent
            val manualJpgPreview = engine.renderExportPreview(
                document = doc,
                fontRenderEngine = renderEngine,
                format = ExportImageFormat.JPG,
                cropMode = ExportCropMode.MANUAL,
                viewportAspectRatio = viewportAspect,
                targetLongEdge5K = 5000
            )
            val jpgCorner = manualJpgPreview.previewBitmap.getPixel(2, 2)
            assertEquals(255, Color.alpha(jpgCorner))
            assertEquals(255, Color.red(jpgCorner))
            assertEquals(255, Color.green(jpgCorner))
            assertEquals(255, Color.blue(jpgCorner))
            manualJpgPreview.previewBitmap.recycle()

            sqFile.delete()
        }
    }

    @Test
    fun singleEmptyTapImmediatelyExitsLayerModeAndDeselectsEverything() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val firstId = vm.addTextLayer("Layer 1")!!
        val secondId = vm.addTextLayer("Layer 2")!!
        vm.setShowLayersDrawer(true)
        vm.selectLayer(firstId)
        vm.openToolDrawer(ToolDrawerTab.COLOR)
        assertTrue(vm.showLayersDrawer.value)
        assertEquals(firstId, vm.document.value.selectedLayerId)
        assertEquals(ToolDrawerTab.COLOR, vm.activeToolDrawer.value)

        // Single empty-area tap immediately exits Layer Mode, closes tool drawer, and deselects everything
        vm.onEmptyCanvasAreaTapped()
        assertFalse(vm.showLayersDrawer.value)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        assertEquals(null, vm.document.value.selectedLayerId)
        assertNotEquals(secondId, vm.document.value.selectedLayerId)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun omnidirectionalShadowRendersSymmetricallyAroundTextAndPhotoWithSeparateColor() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val renderEngine = FontRenderEngine(ctx)
        val repo = FontRepository(ctx, renderEngine)
        repo.initialize()

        val shadowAccent = LayerAccentStyle(
            mode = LayerAccentMode.SHADOW,
            enabledEffects = setOf(LayerAccentMode.SHADOW),
            configuredEffects = setOf(LayerAccentMode.SHADOW),
            shadowEnabled = true,
            shadowColorArgb = 0xFFFF00FFL, // Magenta shadow, independent from accentColorArgb
            shadowThickness = 18f,
            shadowDistance = 24f,
            accentColorArgb = 0xFF000000L
        )
        val textLayer = TextLayer(
            id = "shadow_txt",
            text = "I",
            fontId = repo.selectedFontId.value,
            colorArgb = 0xFFFFFFFFL,
            fontSizeSp = 48f,
            accent = shadowAccent
        )

        val bmp = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.translate(120f, 120f)
        renderEngine.drawTextLayerOnCanvas(canvas, textLayer, 64f, 200f)

        // Check symmetric outer shadow pixels (magenta) on left/right/top/bottom around glyph
        var magentaLeft = false
        var magentaRight = false
        var magentaTop = false
        var magentaBottom = false
        for (d in 12..46) {
            val pL = bmp.getPixel(120 - d, 120)
            val pR = bmp.getPixel(120 + d, 120)
            val pT = bmp.getPixel(120, 120 - d)
            val pB = bmp.getPixel(120, 120 + d)
            if (Color.alpha(pL) > 5 && Color.red(pL) > Color.green(pL) + 15) magentaLeft = true
            if (Color.alpha(pR) > 5 && Color.red(pR) > Color.green(pR) + 15) magentaRight = true
            if (Color.alpha(pT) > 5 && Color.red(pT) > Color.green(pT) + 15) magentaTop = true
            if (Color.alpha(pB) > 5 && Color.red(pB) > Color.green(pB) + 15) magentaBottom = true
        }
        assertTrue("Omnidirectional shadow must extend symmetrically left/right/top/bottom", magentaLeft && magentaRight && magentaTop && magentaBottom)
        bmp.recycle()

        // Photo shadow via LayerEffectsHelper
        val srcPhoto = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
        val res = LayerEffectsHelper.applyFillAndOuterEffects(
            sourceBmp = srcPhoto,
            fillStyle = LayerFillStyle(),
            fillMediaBmp = null,
            effectStyle = LayerEffectStyle(accent = shadowAccent),
            applyOuterStrokeAndShadow = true,
            effectScale = 1f,
            maxOutputDim = 512
        )
        assertTrue(res.padPx > 15f)
        val edgePx = res.bitmap.getPixel(res.bitmap.width / 2, (res.padPx - 6f).toInt().coerceAtLeast(1))
        assertTrue("Photo shadow must cast colored soft halo outward", Color.alpha(edgePx) > 5 && Color.red(edgePx) > Color.green(edgePx) + 10)
        if (res.bitmap !== srcPhoto) res.bitmap.recycle()
        srcPhoto.recycle()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun preSaveCropSessionPreservesNativePhotoResolutionAndNeverClipsTextShadow() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val renderEngine = FontRenderEngine(ctx)
        val repo = FontRepository(ctx, renderEngine)
        repo.initialize()
        val mediaManager = MediaStorageManager(ctx)

        // 1. Photo of 1000x600 should pick native ~1000x600 object dimensions (NOT forced 5120px)
        val photoFile = File(ctx.cacheDir, "native_res_sample.png")
        Bitmap.createBitmap(1000, 600, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(Color.rgb(40, 140, 220))
            FileOutputStream(photoFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
        val doc = ProjectDocument(
            canvas = CanvasDimensions.SQUARE_1_1,
            background = BackgroundConfig(checkerboardPreviewEnabled = false),
            layers = listOf(
                ImageLayer(
                    uriString = photoFile.absolutePath,
                    originalWidth = 1000,
                    originalHeight = 600
                )
            )
        )
        val session = mediaManager.prepareExportCropSession(doc, renderEngine, viewportAspectRatio = 1f)
        val (autoW, autoH) = session.computeOutputDimensions(session.initialAutoCropNorm)
        assertTrue("Auto crop width ($autoW) should preserve ~1000px native width without inflating to 5K", autoW in 950..1080)
        assertTrue("Auto crop height ($autoH) should preserve ~600px native height without inflating to 5K", autoH in 560..660)

        // Adjusting crop to half width yields proportional ~500x600 export
        val orig = session.initialAutoCropNorm
        val halfCrop = com.example.model.ImageCropRect(
            left = orig.left,
            top = orig.top,
            right = (orig.left + orig.right) * 0.5f,
            bottom = orig.bottom
        )
        val (halfW, halfH) = session.computeOutputDimensions(halfCrop)
        assertTrue("Half-cropped width ($halfW) should be ~500px", halfW in 460..540)
        assertTrue("Half-cropped height ($halfH) should remain ~600px", halfH in 560..660)
        val halfExport = mediaManager.exportAutoCroppedImageToAppAndGallery(
            document = doc,
            fontRenderEngine = renderEngine,
            format = ExportImageFormat.PNG,
            viewportAspectRatio = 1f,
            targetLongEdge = maxOf(halfW, halfH),
            customWorldBounds = session.cropWorldRectFor(halfCrop)
        ).getOrThrow()
        assertEquals(halfW, halfExport.width)
        assertEquals(halfH, halfExport.height)
        halfExport.file.delete()
        if (!session.sceneBitmap.isRecycled) session.sceneBitmap.recycle()
        photoFile.delete()

        // 2. Wide text with thick Shadow does not get clamped horizontally by maxWidthPx
        val wideLayer = TextLayer(
            text = "WIDE SHADOW",
            fontId = repo.selectedFontId.value,
            fontSizeSp = 48f,
            colorArgb = 0xFFFFFFFFL,
            accent = LayerAccentStyle(
                mode = LayerAccentMode.SHADOW,
                enabledEffects = setOf(LayerAccentMode.SHADOW),
                configuredEffects = setOf(LayerAccentMode.SHADOW),
                shadowEnabled = true,
                shadowColorArgb = 0xFFFF0000L,
                shadowThickness = 24f,
                shadowDistance = 30f
            )
        )
        val tightW = renderEngine.measureTightTextBounds(wideLayer, 48f, 330f).widthPx
        val paddedW = renderEngine.measureTextLayerBounds(wideLayer, 48f, 330f).widthPx
        assertTrue("Effect-padded width ($paddedW) must exceed tight width ($tightW) even past maxWidthPx", paddedW > tightW + 20f)
    }

    @Test
    fun letterSpacingExpandsBoundsSmoothlyWithoutClippingOrPrematureWrapping() {
        val renderEngine = FontRenderEngine(context)
        val repo = FontRepository(context, renderEngine)
        val baseLayer = TextLayer(
            text = "SPACING TEST",
            fontId = repo.selectedFontId.value,
            fontSizeSp = 36f,
            letterSpacing = 0f,
            spacingEnabled = true
        )
        val spacedLayer = baseLayer.copy(
            letterSpacing = 0.6f
        )

        val tightBase = renderEngine.measureTightTextBounds(baseLayer, 36f, 300f).widthPx
        val tightSpaced = renderEngine.measureTightTextBounds(spacedLayer, 36f, 300f).widthPx
        assertTrue("Tight measured width of spaced layer ($tightSpaced) must be at least base ($tightBase)",
            tightSpaced >= tightBase)

        val paddedBase = renderEngine.measureTextLayerBounds(baseLayer, 36f, 300f).widthPx
        val paddedSpaced = renderEngine.measureTextLayerBounds(spacedLayer, 36f, 300f).widthPx
        assertTrue("Padded measured width of spaced layer ($paddedSpaced) must be at least base ($paddedBase)",
            paddedSpaced >= paddedBase)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun zoomedOutTinyTextAndHighResPhotoDetectTightBoundsAndExportLosslessly() {
        runBlocking {
            val ctx = ApplicationProvider.getApplicationContext<Application>()
            val renderEngine = FontRenderEngine(ctx)
            val repo = FontRepository(ctx, renderEngine)
            repo.initialize()
            val mediaManager = MediaStorageManager(ctx)

            // 1. Text zoomed all the way down to scale=0.05f must tightly frame auto crop & export high-res lossless vector (>1500px)
            val tinyTextDoc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(
                    TextLayer(
                        text = "TINY",
                        fontId = repo.selectedFontId.value,
                        fontSizeSp = 38f,
                        scale = 0.05f,
                        colorArgb = 0xFFFFFFFFL
                    )
                )
            )
            val textSession = mediaManager.prepareExportCropSession(tinyTextDoc, renderEngine, viewportAspectRatio = 0.5625f)
            val cropSpanW = textSession.initialAutoCropNorm.right - textSession.initialAutoCropNorm.left
            val cropSpanH = textSession.initialAutoCropNorm.bottom - textSession.initialAutoCropNorm.top
            assertTrue("Zoomed-out text crop span W ($cropSpanW) must tightly frame object (~0.55..0.68)", cropSpanW in 0.45f..0.75f)
            assertTrue("Zoomed-out text crop span H ($cropSpanH) must tightly frame object (~0.55..0.68)", cropSpanH in 0.45f..0.75f)

            val (textOutW, textOutH) = textSession.computeOutputDimensions(textSession.initialAutoCropNorm)
            assertTrue("Zoomed-out tiny text must export high-resolution >= 1500px (was ${textOutW}x$textOutH)", maxOf(textOutW, textOutH) >= 1500)

            val exportedText = mediaManager.exportAutoCroppedImageToAppAndGallery(
                document = tinyTextDoc,
                fontRenderEngine = renderEngine,
                format = ExportImageFormat.PNG,
                viewportAspectRatio = 0.5625f,
                targetLongEdge = maxOf(textOutW, textOutH),
                customWorldBounds = textSession.cropWorldRectFor(textSession.initialAutoCropNorm)
            ).getOrThrow()
            assertTrue("Exported text bitmap must preserve full resolution (${exportedText.width}x${exportedText.height})",
                maxOf(exportedText.width, exportedText.height) >= 1500)
            val decodedText = android.graphics.BitmapFactory.decodeFile(exportedText.file.absolutePath)
            assertNotNull(decodedText)
            var opaquePixels = 0
            for (y in 0 until decodedText.height step 4) {
                for (x in 0 until decodedText.width step 4) {
                    if (Color.alpha(decodedText.getPixel(x, y)) > 200) opaquePixels++
                }
            }
            decodedText.recycle()
            exportedText.file.delete()
            if (!textSession.sceneBitmap.isRecycled) textSession.sceneBitmap.recycle()
            assertTrue("Exported tiny zoomed-out text must contain sharp crisp glyph pixels ($opaquePixels)", opaquePixels > 500)

            // 2. High-res 1500x1000 photo zoomed down to scale=0.05f must tightly detect bounds and preserve full 1500x1000 native pixels
            val hiResFile = File(ctx.cacheDir, "tiny_hires_photo_${System.nanoTime()}.png")
            Bitmap.createBitmap(1500, 1000, Bitmap.Config.ARGB_8888).also { bmp ->
                bmp.eraseColor(Color.rgb(30, 160, 220))
                FileOutputStream(hiResFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
            val tinyPhotoDoc = ProjectDocument(
                canvas = CanvasDimensions.SQUARE_1_1,
                background = BackgroundConfig(checkerboardPreviewEnabled = false),
                layers = listOf(
                    ImageLayer(
                        uriString = hiResFile.absolutePath,
                        originalWidth = 1500,
                        originalHeight = 1000,
                        scale = 0.05f
                    )
                )
            )
            val photoSession = mediaManager.prepareExportCropSession(tinyPhotoDoc, renderEngine, viewportAspectRatio = 1f)
            val pSpanW = photoSession.initialAutoCropNorm.right - photoSession.initialAutoCropNorm.left
            assertTrue("Zoomed-out photo crop span W ($pSpanW) must tightly match object (~0.55..0.68)", pSpanW in 0.45f..0.75f)
            val (pOutW, pOutH) = photoSession.computeOutputDimensions(photoSession.initialAutoCropNorm)
            assertTrue("Zoomed-out 1500x1000 photo must preserve full native ~1500px width (was $pOutW)", pOutW in 1400..1600)
            assertTrue("Zoomed-out 1500x1000 photo must preserve full native ~1000px height (was $pOutH)", pOutH in 920..1080)
            if (!photoSession.sceneBitmap.isRecycled) photoSession.sceneBitmap.recycle()
            hiResFile.delete()
        }
    }

    @Test
    fun tinyShrunkObjectsScaleBelow5PercentAndMoveFlushToAllCanvasWallsAndCorners() {
        runBlocking {
            val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.createNewProject()
            val vpW = 400f
            val vpH = 800f
            vm.updateCanvasViewportSize(vpW, vpH)

            // Canvas stays locked regardless of zoom/pan attempts
            vm.updateCanvasViewportTransform(zoomDelta = 0.25f, panDx = 120f, panDy = -120f)
            assertEquals(1f, vm.canvasZoom.value, 0.0001f)
            assertEquals(0f, vm.canvasPan.value.first, 0.0001f)
            assertEquals(0f, vm.canvasPan.value.second, 0.0001f)

            val textId = vm.addTextLayer("Hi")!!
            // Shrink object well below old 0.05f floor (down to 0.01f)
            vm.transformLayerTransient(textId, 0f, 0f, scaleFactor = 0.01f, rotationDelta = 0f)
            vm.endTransformTransaction()
            val tinyText = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
            assertEquals(0.01f, tinyText.scale, 0.0005f)

            // Drag to bottom-right corner -> must reach right & bottom canvas walls (~+0.49..+0.50), not stop early
            vm.transformLayerTransient(textId, deltaXNorm = 2.0f, deltaYNorm = 2.0f, scaleFactor = 1f, rotationDelta = 0f)
            vm.endTransformTransaction()
            val brText = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
            assertTrue("Tiny text must reach flush near right wall (got ${brText.offsetXNorm})", brText.offsetXNorm > 0.485f && brText.offsetXNorm < 0.50f)
            assertTrue("Tiny text must reach flush near bottom wall (got ${brText.offsetYNorm})", brText.offsetYNorm > 0.490f && brText.offsetYNorm < 0.50f)

            // Drag to top-left corner -> must reach left & top canvas walls (~-0.49..-0.50)
            vm.moveSelectedLayerXYTransient(deltaXNorm = -3.0f, deltaYNorm = -3.0f)
            vm.endTransformTransaction()
            val tlText = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
            assertTrue("Tiny text must reach flush near left wall (got ${tlText.offsetXNorm})", tlText.offsetXNorm < -0.485f && tlText.offsetXNorm > -0.50f)
            assertTrue("Tiny text must reach flush near top wall (got ${tlText.offsetYNorm})", tlText.offsetYNorm < -0.490f && tlText.offsetYNorm > -0.50f)

            // Same flush wall/corner reach for tiny zoomed-out ImageLayer (scale = 0.005f)
            val imgFile = File(context.cacheDir, "tiny_wall_img_${System.nanoTime()}.png")
            android.graphics.Bitmap.createBitmap(120, 120, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
                bmp.eraseColor(Color.GREEN)
                FileOutputStream(imgFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                bmp.recycle()
            }
            val imgLayer = ImageLayer(
                uriString = imgFile.absolutePath,
                originalWidth = 120,
                originalHeight = 120,
                scale = 0.005f
            )
            val docWithImg = vm.document.value.copy(
                layers = listOf(imgLayer),
                selectedLayerId = imgLayer.id,
                selectionOrder = listOf(imgLayer.id)
            )
            val db = ProjectDatabase.getInstance(context)
            val repo = ProjectRepository(context, db.projectDao())
            repo.saveDocument(docWithImg, null)
            assertTrue(vm.openProjectFromHistory(docWithImg.id))
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

            vm.transformLayerTransient(imgLayer.id, deltaXNorm = 2.0f, deltaYNorm = -2.0f, scaleFactor = 1f, rotationDelta = 0f)
            vm.endTransformTransaction()
            val trImg = StudioViewModel.findLayerRecursive(vm.document.value.layers, imgLayer.id) as ImageLayer
            assertTrue("Tiny 0.005f image must reach flush near right wall (got ${trImg.offsetXNorm})", trImg.offsetXNorm > 0.493f && trImg.offsetXNorm < 0.50f)
            assertTrue("Tiny 0.005f image must reach flush near top wall (got ${trImg.offsetYNorm})", trImg.offsetYNorm < -0.495f && trImg.offsetYNorm > -0.50f)

            repo.deleteProject(docWithImg.id)
            imgFile.delete()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun croppedTextOuterEffectsWrapCroppedBoundaryAndIgnoreRemovedHalf() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val liveCropLeftHalf = ImageCropRect(left = 0f, top = 0f, right = 0.45f, bottom = 1f)
            val croppedText = TextLayer(
                text = "CROPPED",
                fontId = repo.selectedFontId.value,
                fontSizeSp = 48f,
                colorArgb = 0xFFFFFFFFL,
                liveCrop = liveCropLeftHalf,
                accent = LayerAccentStyle(
                    mode = LayerAccentMode.OUTLINE,
                    enabledEffects = setOf(LayerAccentMode.OUTLINE),
                    configuredEffects = setOf(LayerAccentMode.OUTLINE),
                    accentColorArgb = 0xFFFF2244L,
                    outlineWidth = 10f
                )
            )
            val bounds = renderEngine.measureTextLayerBounds(
                layer = croppedText,
                effectiveFontSizePx = 48f,
                maxWidthPx = 400f
            )
            val result = LayerEffectsHelper.renderCroppedTextWithOuterEffects(
                layer = croppedText,
                fontRenderEngine = renderEngine,
                effectiveFontSizePx = 48f,
                maxWidthPx = 400f,
                exactWrapWidthPx = null,
                emojiSourceMode = EmojiSourceMode.SYSTEM,
                appEmojiFontId = null,
                boxWpx = bounds.widthPx,
                boxHpx = bounds.heightPx,
                texScale = 2f,
                fillMediaBmp = null,
                eraseMaskBmp = null,
                liveCrop = liveCropLeftHalf
            )

            val bmp = result.bitmap
            assertTrue("Cropped text render must produce positive bitmap dimensions", bmp.width > 20 && bmp.height > 20)

            // Verify outer red outline exists around the cropped left half (and near the cut edge around 45%),
            // while far right side (e.g. > 72% across original width) has zero opaque pixels from cropped-away text.
            var redOutlineNearCut = 0
            var opaqueFarRight = 0
            val coreW = bmp.width / result.padRatioX
            val cutRightX = ((bmp.width - coreW) * 0.5f + coreW * 0.45f).toInt()
            val farRightStart = ((bmp.width - coreW) * 0.5f + coreW * 0.72f).toInt().coerceIn(0, bmp.width - 1)
            for (y in 0 until bmp.height) {
                for (x in (cutRightX - 4).coerceAtLeast(0)..(cutRightX + 12).coerceAtMost(bmp.width - 1)) {
                    val px = bmp.getPixel(x, y)
                    if (Color.alpha(px) > 100 && Color.red(px) > 180 && Color.green(px) < 120) {
                        redOutlineNearCut++
                    }
                }
                for (x in farRightStart until bmp.width) {
                    if (Color.alpha(bmp.getPixel(x, y)) > 10) {
                        opaqueFarRight++
                    }
                }
            }
            assertTrue("Outline effect must wrap along the cut edge of cropped text ($redOutlineNearCut)", redOutlineNearCut > 10)
            assertEquals("Cropped-away right region must have no lingering glyphs or effects", 0, opaqueFarRight)

            // Also verify CombinedBoundsCalculator aligns cropped text bounds with the cropped fraction
            val world = WorldReferenceSpace.fromAspectRatio(1f)
            val fullText = croppedText.copy(liveCrop = ImageCropRect())
            val fullWorld = CombinedBoundsCalculator.computeLayerWorldBounds(
                layer = fullText,
                document = ProjectDocument(),
                fontRenderEngine = renderEngine,
                world = world,
                parentMatrix = android.graphics.Matrix(),
                isNestedInGroup = false,
                parentScale = 1f,
                imageSizeProvider = { 0 to 0 },
                opaqueScanProvider = { null }
            )
            val croppedWorld = CombinedBoundsCalculator.computeLayerWorldBounds(
                layer = croppedText,
                document = ProjectDocument(),
                fontRenderEngine = renderEngine,
                world = world,
                parentMatrix = android.graphics.Matrix(),
                isNestedInGroup = false,
                parentScale = 1f,
                imageSizeProvider = { 0 to 0 },
                opaqueScanProvider = { null }
            )
            assertTrue(
                "Cropped text world width (${croppedWorld.width}) must be smaller than full (${fullWorld.width})",
                croppedWorld.width < fullWorld.width * 0.75f
            )
            bmp.recycle()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun groupLayerMetricsAndCombinedBoundsTrackUnionOfChildren() {
        runBlocking {
            val renderEngine = FontRenderEngine(context)
            val repo = FontRepository(context, renderEngine)
            repo.initialize()

            val leftChild = TextLayer(
                id = "left_child",
                text = "L",
                fontId = repo.selectedFontId.value,
                fontSizeSp = 32f,
                offsetXNorm = -0.25f,
                offsetYNorm = -0.10f
            )
            val rightChild = TextLayer(
                id = "right_child",
                text = "R",
                fontId = repo.selectedFontId.value,
                fontSizeSp = 32f,
                offsetXNorm = 0.25f,
                offsetYNorm = 0.15f
            )
            val group = GroupLayer(
                id = "grp_union",
                children = listOf(leftChild, rightChild)
            )
            val singleChildGroup = GroupLayer(
                id = "grp_single",
                children = listOf(leftChild)
            )

            val metrics = LayerEffectsHelper.computeGroupBoxMetrics(
                group = group,
                canvasWpx = 1000f,
                canvasHpx = 1000f,
                baseUnitPx = 1000f,
                density = 2f,
                fontRenderEngine = renderEngine,
                emojiSourceMode = EmojiSourceMode.SYSTEM,
                appEmojiFontId = null,
                imageSizeProvider = { 100 to 100 }
            )
            val singleMetrics = LayerEffectsHelper.computeGroupBoxMetrics(
                group = singleChildGroup,
                canvasWpx = 1000f,
                canvasHpx = 1000f,
                baseUnitPx = 1000f,
                density = 2f,
                fontRenderEngine = renderEngine,
                emojiSourceMode = EmojiSourceMode.SYSTEM,
                appEmojiFontId = null,
                imageSizeProvider = { 100 to 100 }
            )

            assertTrue(
                "Two spaced children group box width (${metrics.boxW}) must cover both sides (~>500px)",
                metrics.boxW > 500f
            )
            assertTrue(
                "Union tight span (${metrics.tightUnionLocal.width()}) must far exceed single child (${singleMetrics.tightUnionLocal.width()})",
                metrics.tightUnionLocal.width() > singleMetrics.tightUnionLocal.width() * 2f
            )
            assertTrue(
                "Union tight left (${metrics.tightUnionLocal.left}) and right (${metrics.tightUnionLocal.right}) must span both children",
                metrics.tightUnionLocal.left < -200f && metrics.tightUnionLocal.right > 200f
            )
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun shapeAwareSelectionOutlineFollowsCircleAndMergedGroupContoursWithoutCorners() {
        // 1. Circle shape contour hugs circular silhouette cleanly (corner areas stay transparent)
        val circleContour = buildShapeAwareSelectionOutlineBitmap(
            visWpx = 200f,
            visHpx = 200f,
            sx = 1f,
            sy = 1f,
            densityPx = 2f,
            frameColorArgb = 0xFF38BDF8.toInt()
        ) { canvas, w, h ->
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
            }
            canvas.drawCircle(w * 0.5f, h * 0.5f, minOf(w, h) * 0.42f, p)
        }
        assertNotNull(circleContour)
        val cBmp = circleContour!!.bitmap
        // Very top-left pixel outside circle contour must remain completely transparent (no rectangular box or corner dot!)
        assertEquals(0, Color.alpha(cBmp.getPixel(2, 2)))
        assertEquals(0, Color.alpha(cBmp.getPixel(cBmp.width - 3, cBmp.height - 3)))
        // Near top-center just outside the circle radius must have glowing cyan stroke
        val topMidX = cBmp.width / 2
        var topMidGlowingPixels = 0
        for (y in 0 until (cBmp.height / 4)) {
            if (Color.alpha(cBmp.getPixel(topMidX, y)) > 80) topMidGlowingPixels++
        }
        assertTrue("Circular object must receive contour stroke near top tangent ($topMidGlowingPixels)", topMidGlowingPixels > 0)
        cBmp.recycle()

        // 2. Two grouped circles side-by-side produce pinched "peanut" waist rather than flat rectangle
        val groupContour = buildShapeAwareSelectionOutlineBitmap(
            visWpx = 300f,
            visHpx = 140f,
            sx = 1f,
            sy = 1f,
            densityPx = 2f,
            frameColorArgb = 0xFF38BDF8.toInt()
        ) { canvas, w, h ->
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
            }
            canvas.drawCircle(w * 0.31f, h * 0.5f, h * 0.34f, p)
            canvas.drawCircle(w * 0.69f, h * 0.5f, h * 0.34f, p)
        }
        assertNotNull(groupContour)
        val gBmp = groupContour!!.bitmap
        val leftPeakCol = (gBmp.width * 0.31f).toInt()
        val waistMidCol = gBmp.width / 2
        val leftTopY = (0 until gBmp.height / 2).firstOrNull { Color.alpha(gBmp.getPixel(leftPeakCol, it)) > 80 } ?: -1
        val waistTopY = (0 until gBmp.height / 2).firstOrNull { Color.alpha(gBmp.getPixel(waistMidCol, it)) > 80 } ?: -1
        assertTrue("Grouped circles should contour top around circles ($leftTopY vs waist $waistTopY)", leftTopY in 0 until waistTopY)
        gBmp.recycle()
    }

    @Test
    fun anchoredPinchZoomKeepsFocalPointPinnedAndClampsWithoutDrift() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val layerId = vm.addTextLayer("ANCHOR ZOOM")!!
        vm.selectLayer(null)

        // Focal point off-center at (+0.18, -0.12) while object starts at (0, 0), scale 1f
        val focalX = 0.18f
        val focalY = -0.12f
        val beforeLayer = StudioViewModel.findLayerRecursive(vm.document.value.layers, layerId)!!
        val relBeforeX = (focalX - beforeLayer.offsetXNorm) / beforeLayer.scale
        val relBeforeY = (focalY - beforeLayer.offsetYNorm) / beforeLayer.scale

        // Zoom in 1.5x at off-center focal point without panning
        vm.transformLayerPinchZoomAnchoredTransient(
            layerId = layerId,
            scaleFactor = 1.5f,
            focalRelCanvasXNorm = focalX,
            focalRelCanvasYNorm = focalY,
            panDxNorm = 0f,
            panDyNorm = 0f
        )
        val afterStep1 = StudioViewModel.findLayerRecursive(vm.document.value.layers, layerId)!!
        assertEquals(1.5f, afterStep1.scale, 0.001f)
        val relAfter1X = (focalX - afterStep1.offsetXNorm) / afterStep1.scale
        val relAfter1Y = (focalY - afterStep1.offsetYNorm) / afterStep1.scale
        assertEquals("Focal X normalized local coord must stay invariant during zoom", relBeforeX, relAfter1X, 0.001f)
        assertEquals("Focal Y normalized local coord must stay invariant during zoom", relBeforeY, relAfter1Y, 0.001f)

        // Zoom in further past min/max clamp (200x) and verify no jump/drift on max clamp
        vm.transformLayerTransient(layerId, 0f, 0f, 200f, 0f)
        val beforeMax = StudioViewModel.findLayerRecursive(vm.document.value.layers, layerId)!!
        vm.transformLayerPinchZoomAnchoredTransient(
            layerId = layerId,
            scaleFactor = 1.4f,
            focalRelCanvasXNorm = 0.35f,
            focalRelCanvasYNorm = 0.35f,
            panDxNorm = 0f,
            panDyNorm = 0f
        )
        val afterMax = StudioViewModel.findLayerRecursive(vm.document.value.layers, layerId)!!
        assertEquals(beforeMax.scale, afterMax.scale, 0.0001f)
        assertEquals("Clamped zoom must NOT drift X position", beforeMax.offsetXNorm, afterMax.offsetXNorm, 0.0001f)
        assertEquals("Clamped zoom must NOT drift Y position", beforeMax.offsetYNorm, afterMax.offsetYNorm, 0.0001f)

        // Verify Fill Media focal-anchored zoom also keeps focal texture point invariant
        vm.selectLayer(layerId)
        vm.updateSelectedLayerFillStyleTransient { f ->
            f.copy(
                fillMediaUri = "file:///tmp/dummy.png",
                fillMediaEnabled = true,
                fillMediaScale = 1f,
                fillMediaOffsetX = 0f,
                fillMediaOffsetY = 0f
            )
        }
        vm.transformSelectedLayerFillMediaTransient(
            dxRatio = 0f,
            dyRatio = 0f,
            scaleFactor = 2f,
            rotDeltaDeg = 0f,
            focalRelLayerXRatio = 0.25f,
            focalRelLayerYRatio = -0.15f
        )
        val fillAfter = StudioViewModel.findLayerRecursive(vm.document.value.layers, layerId)!!.fillStyle
        assertEquals(2f, fillAfter.fillMediaScale, 0.001f)
        // offset_new = (0 - 0.25) * 2 + 0.25 = -0.25; so (0.25 - offset_new) / 2 = 0.25 == invariant!
        assertEquals(-0.25f, fillAfter.fillMediaOffsetX, 0.001f)
        assertEquals(0.15f, fillAfter.fillMediaOffsetY, 0.001f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun flatSkyBlueSelectionOutlineHasWiderGapAndZeroOuterGlow() {
        val skyBlueArgb = 0xFF54C5F8.toInt()
        val expectedR = Color.red(skyBlueArgb)
        val expectedG = Color.green(skyBlueArgb)
        val expectedB = Color.blue(skyBlueArgb)

        val contour = buildShapeAwareSelectionOutlineBitmap(
            visWpx = 160f,
            visHpx = 160f,
            sx = 1f,
            sy = 1f,
            densityPx = 2f,
            frameColorArgb = skyBlueArgb
        ) { canvas, w, h ->
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
            }
            canvas.drawCircle(w * 0.5f, h * 0.5f, minOf(w, h) * 0.35f, p)
        }!!

        val bmp = contour.bitmap
        val midY = bmp.height / 2
        val coreLeftX = ((bmp.width - 160) / 2 + 80 - (160f * 0.35f)).toInt()

        // Near core boundary (within 4px outside edge) must remain clear because gap is ~9.5dp (~19px at 2x density)
        for (dx in 2..12) {
            assertEquals("Gap pixel at -$dx from silhouette must remain transparent", 0, Color.alpha(bmp.getPixel(coreLeftX - dx, midY)))
        }

        // Pixels inside the stroke ring must match exact flat sky blue RGB (no white brightening, no outer glow)
        var ringPixels = 0
        for (dx in 17..26) {
            val px = bmp.getPixel(coreLeftX - dx, midY)
            val a = Color.alpha(px)
            if (a == 255) {
                ringPixels++
                assertEquals(expectedR, Color.red(px))
                assertEquals(expectedG, Color.green(px))
                assertEquals(expectedB, Color.blue(px))
            } else if (a > 200) {
                ringPixels++
                assertTrue(kotlin.math.abs(Color.red(px) - expectedR) <= 2)
                assertTrue(kotlin.math.abs(Color.green(px) - expectedG) <= 2)
                assertTrue(kotlin.math.abs(Color.blue(px) - expectedB) <= 2)
            }
        }
        assertTrue("Expected crisp stroke ring pixels around 19..24px gap ($ringPixels)", ringPixels >= 3)

        // Pixels outside stroke + AA (~27px+ from silhouette) must be strictly transparent (zero outer glow!)
        for (dx in 27..35) {
            if (coreLeftX - dx >= 0) {
                assertEquals("Outer glow must be completely removed at -$dx", 0, Color.alpha(bmp.getPixel(coreLeftX - dx, midY)))
            }
        }
        bmp.recycle()
    }
}


