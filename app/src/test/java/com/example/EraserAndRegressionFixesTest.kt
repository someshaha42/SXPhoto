package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppThemeMode
import com.example.draw.DrawEngine
import com.example.eraser.EraserEngine
import com.example.eraser.EraserMode
import com.example.fonts.FontDiagnosticsSnapshot
import com.example.fonts.FontImportProgress
import com.example.fonts.FontRepository
import com.example.model.EmojiSourceMode
import com.example.model.ImageLayer
import com.example.model.TextLayer
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
import com.example.ui.components.FontLibrarySheet
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.PixelForgeTheme
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EraserAndRegressionFixesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun eraserEngineCoveragePreventsAlphaStackingAndInvertsCleanly() {
        val mask = EraserEngine.createOpaqueMaskBitmap(120, 120)
        val pre = mask.copy(Bitmap.Config.ARGB_8888, false)
        val cov = EraserEngine.createBlankCoverageBitmap(120, 120)
        val covCanvas = android.graphics.Canvas(cov)

        // Stamp same area multiple times within one 50%-opacity stroke
        for (pass in 0..4) {
            EraserEngine.stampBrushCoverageSegment(
                coverageCanvas = covCanvas,
                x0 = 40f,
                y0 = 60f,
                x1 = 80f,
                y1 = 60f,
                radiusPx = 18f,
                hardnessPct = 100f
            )
        }
        EraserEngine.compositeStrokeOntoMask(
            targetMask = mask,
            preStrokeBackup = pre,
            coverageMask = cov,
            mode = EraserMode.ERASE,
            opacityPct = 50f
        )

        val alphaMid = Color.alpha(mask.getPixel(60, 60))
        // Must stay near 50% (128), NOT stack down to 0 over 5 passes in same stroke
        assertTrue("Expected non-stacking ~50% alpha, got $alphaMid", alphaMid in 115..140)
        assertFalse(EraserEngine.isMaskAllOpaque(mask))

        // Invert flips remaining alpha
        EraserEngine.invertMaskAlpha(mask)
        assertEquals(0, Color.alpha(mask.getPixel(10, 10)))
        assertTrue(Color.alpha(mask.getPixel(60, 60)) in 115..140)

        pre.recycle()
        cov.recycle()
        mask.recycle()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun drawToolStrokesWorkWithoutBoundaryLockEvenBeyondEdges() {
        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("bottom_tool_draw").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.DRAW, vm.activeToolDrawer.value)

        // Start well outside the left edge and stroke past the right edge (unclamped!)
        composeRule.runOnUiThread {
            vm.setDrawBrushSize(28f)
            vm.onDrawStrokeStart(-0.35f, 0.5f)
            vm.onDrawStrokeMove(0.5f, 0.5f)
            vm.onDrawStrokeMove(1.35f, 0.5f)
            vm.onDrawStrokeEnd()
        }
        composeRule.waitForIdle()

        val drawingLayer = vm.document.value.layers.filterIsInstance<ImageLayer>().firstOrNull { it.isDrawingLayer }
        assertNotNull(drawingLayer)
        assertTrue(
            "Drawing layer scale must include ${DrawEngine.OVERSCAN_FACTOR}x overscan",
            drawingLayer!!.scale >= DrawEngine.OVERSCAN_FACTOR
        )
        val bmp = vm.imageBitmaps.value[drawingLayer.uriString]!!

        // Check ink exists far to the left and far to the right inside the overscan bitmap
        var leftEdgeInk = 0
        var rightEdgeInk = 0
        val centerY = bmp.height / 2
        for (y in (centerY - 40).coerceAtLeast(0)..(centerY + 40).coerceAtMost(bmp.height - 1)) {
            for (x in (bmp.width * 0.14f).toInt()..(bmp.width * 0.25f).toInt()) {
                if (Color.alpha(bmp.getPixel(x, y)) > 30) leftEdgeInk++
            }
            for (x in (bmp.width * 0.75f).toInt()..(bmp.width * 0.86f).toInt()) {
                if (Color.alpha(bmp.getPixel(x, y)) > 30) rightEdgeInk++
            }
        }
        assertTrue("Expected ink past left canvas edge in overscan bitmap (got $leftEdgeInk)", leftEdgeInk > 0)
        assertTrue("Expected ink past right canvas edge in overscan bitmap (got $rightEdgeInk)", rightEdgeInk > 0)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun layersDrawerFitsStrictlyInsideCanvasAreaIsNarrowAndDeletesInline() {
        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()
        vm.addTextLayer("First Label")
        vm.addTextLayer("Second Label")

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        val firstId = vm.document.value.layers[0].id
        val secondId = vm.document.value.layers[1].id

        composeRule.onNodeWithTag("top_layers_button").performClick()
        composeRule.waitForIdle()

        val topBarBounds = composeRule.onNodeWithTag("top_tab_bar_container").getBoundsInRoot()
        val bottomDockBounds = composeRule.onNodeWithTag("bottom_dock_area").getBoundsInRoot()
        val drawerBounds = composeRule.onNodeWithTag("layers_side_drawer").assertIsDisplayed().getBoundsInRoot()
        val rootBounds = composeRule.onNodeWithTag("editor_root_theme_background").getBoundsInRoot()

        val drawerWidth = drawerBounds.right - drawerBounds.left
        val rootWidth = rootBounds.right - rootBounds.left
        assertTrue(
            "Layers drawer top (${drawerBounds.top}) must not overlap top bar (${topBarBounds.bottom})",
            drawerBounds.top.value >= topBarBounds.bottom.value - 1f
        )
        assertTrue(
            "Layers drawer bottom (${drawerBounds.bottom}) must not overlap bottom dock (${bottomDockBounds.top})",
            drawerBounds.bottom.value <= bottomDockBounds.top.value + 1f
        )
        assertTrue(
            "Layers drawer width ($drawerWidth) must be less than half screen width ($rootWidth)",
            drawerWidth.value < rootWidth.value * 0.5f
        )

        // Inline delete button directly visible on row deletes without popup
        composeRule.onNodeWithTag("drawer_delete_$firstId").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(secondId), vm.document.value.layers.map { it.id })

        // Outside scrim still closes Layers drawer cleanly
        composeRule.onNodeWithTag("layers_drawer_outside_scrim").performTouchInput {
            click(Offset(width * 0.1f, height * 0.5f))
        }
        composeRule.waitForIdle()
        assertFalse(vm.showLayersDrawer.value)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun upperEraserTabSupportsTextLayerDynamicSliderPreviewEraseRestoreInvertUndoRedoAndDone() {
        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Disabled when nothing is selected
        composeRule.onNodeWithTag("top_tool_eraser").assertIsDisplayed().assertIsNotEnabled()

        // Add and select a TextLayer
        composeRule.runOnUiThread {
            vm.addTextLayer("ok")
        }
        composeRule.waitForIdle()
        val textLayerId = vm.document.value.selectedLayerId!!

        // Enabled when layer is selected; clicking opens full dark Eraser workspace
        composeRule.onNodeWithTag("top_tool_eraser").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.ERASER, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("eraser_workspace_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("eraser_canvas_area").assertIsDisplayed()
        composeRule.onNodeWithTag("eraser_size_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("eraser_opacity_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("eraser_hardness_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("eraser_mode_restore").assertIsDisplayed()
        composeRule.onNodeWithTag("eraser_mode_erase").assertIsDisplayed()
        composeRule.onNodeWithTag("eraser_invert_button").assertIsDisplayed()

        // Preview circle MUST NOT be permanently visible on canvas
        composeRule.onNodeWithTag("eraser_brush_preview_circle").assertDoesNotExist()

        // While adjusting Size slider (pointer down & move), preview circle appears, then disappears on release
        composeRule.onNodeWithTag("eraser_size_slider").performTouchInput {
            down(center)
            moveBy(Offset(width * 0.12f, 0f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("eraser_brush_preview_circle").assertIsDisplayed()
        composeRule.onNodeWithTag("eraser_size_slider").performTouchInput {
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("eraser_brush_preview_circle").assertDoesNotExist()

        // Boost brush size + hardness to full for clean pixel assertion, touch center of canvas to erase
        composeRule.runOnUiThread {
            vm.setEraserSize(100f)
            vm.setEraserOpacity(100f)
            vm.setEraserHardness(100f)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("eraser_canvas_area").performTouchInput {
            swipe(
                start = Offset(width * 0.35f, height * 0.5f),
                end = Offset(width * 0.65f, height * 0.5f),
                durationMillis = 120
            )
        }
        composeRule.waitForIdle()

        // Brush preview stays hidden during/after canvas stroke!
        composeRule.onNodeWithTag("eraser_brush_preview_circle").assertDoesNotExist()

        val maskBmp = vm.eraserMaskBitmap.value!!
        assertEquals(0, Color.alpha(maskBmp.getPixel(maskBmp.width / 2, maskBmp.height / 2)))

        // Adjust Hardness slider after touching canvas -> preview circle appears again then disappears on up
        composeRule.onNodeWithTag("eraser_hardness_slider").performTouchInput {
            down(center)
            moveBy(Offset(-width * 0.1f, 0f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("eraser_brush_preview_circle").assertIsDisplayed()
        composeRule.onNodeWithTag("eraser_hardness_slider").performTouchInput { up() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("eraser_brush_preview_circle").assertDoesNotExist()

        // Switch to Restore and restore center area
        composeRule.onNodeWithTag("eraser_mode_restore").performClick()
        composeRule.waitForIdle()
        assertEquals(EraserMode.RESTORE, vm.eraserState.value.mode)

        composeRule.onNodeWithTag("eraser_canvas_area").performTouchInput {
            swipe(
                start = Offset(width * 0.45f, height * 0.5f),
                end = Offset(width * 0.55f, height * 0.5f),
                durationMillis = 100
            )
        }
        composeRule.waitForIdle()
        assertEquals(255, Color.alpha(maskBmp.getPixel(maskBmp.width / 2, maskBmp.height / 2)))

        // Undo & Redo work cleanly
        composeRule.onNodeWithTag("eraser_undo_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(0, Color.alpha(maskBmp.getPixel(maskBmp.width / 2, maskBmp.height / 2)))

        composeRule.onNodeWithTag("eraser_redo_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(255, Color.alpha(maskBmp.getPixel(maskBmp.width / 2, maskBmp.height / 2)))

        // Undo back to erased hole, test Invert, undo back, then tap Done
        composeRule.onNodeWithTag("eraser_undo_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("eraser_invert_button").performClick()
        composeRule.waitForIdle()
        assertEquals(255, Color.alpha(maskBmp.getPixel(maskBmp.width / 2, maskBmp.height / 2)))
        assertEquals(0, Color.alpha(maskBmp.getPixel(10, 10)))

        composeRule.onNodeWithTag("eraser_undo_button").performClick()
        composeRule.waitForIdle()
        assertEquals(0, Color.alpha(maskBmp.getPixel(maskBmp.width / 2, maskBmp.height / 2)))

        composeRule.onNodeWithTag("eraser_done_button").performClick()
        composeRule.waitForIdle()

        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("eraser_workspace_overlay").assertDoesNotExist()
        val updatedText = vm.document.value.layers.first { it.id == textLayerId } as TextLayer
        assertNotNull("Expected committed eraseMaskUri on TextLayer", updatedText.eraseMaskUri)
        assertNotNull(vm.imageBitmaps.value[updatedText.eraseMaskUri!!])
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun upperEraserCancelDiscardsMaskWithoutModifyingLayer() {
        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()
        vm.addTextLayer("Sample")

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("top_tool_eraser").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("eraser_canvas_area").performTouchInput {
            swipe(
                start = Offset(width * 0.35f, height * 0.5f),
                end = Offset(width * 0.65f, height * 0.5f),
                durationMillis = 80
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("eraser_cancel_button").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        val layer = vm.document.value.layers.first() as TextLayer
        assertNull(layer.eraseMaskUri)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun systemFontsAndEmojiAreDefaultAndUserCanImportCustomEmojiFont() {
        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()

        // By default, zero bundled fonts exist and emoji uses native Android system
        assertTrue("No bundled fonts should exist", vm.fonts.value.isEmpty())
        assertEquals(EmojiSourceMode.SYSTEM, vm.document.value.emojiSourceMode)
        assertEquals(null, vm.document.value.appEmojiFontId)
        assertEquals(FontRepository.SYSTEM_DEFAULT_FONT_ID, vm.selectedFontId.value)

        // Import a user custom emoji font + display font from storage
        val colrTtf = java.io.File(context.cacheDir, "CustomEmoji_${System.nanoTime()}.ttf").apply {
            writeBytes(buildMinimalTtfBytes(listOf("head", "maxp", "COLR", "CPAL", "cmap")))
        }
        val displayTtf = java.io.File(context.cacheDir, "CustomDisplay_${System.nanoTime()}.ttf").apply {
            writeBytes(buildMinimalTtfBytes(listOf("head", "maxp", "glyf", "cmap")))
        }
        kotlinx.coroutines.runBlocking {
            vm.fontRepository.importFontUris(
                listOf(android.net.Uri.fromFile(colrTtf), android.net.Uri.fromFile(displayTtf))
            )
            vm.fontRepository.clearImportProgressMessage()
        }

        val importedEmoji = vm.fonts.value.firstOrNull { it.fileName == colrTtf.name }
        val importedDisplay = vm.fonts.value.firstOrNull { it.fileName == displayTtf.name }
        assertNotNull(importedEmoji)
        assertNotNull(importedDisplay)
        assertTrue(importedEmoji!!.isEmojiCapableFont())

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnUiThread {
            vm.addTextLayer("Hello 😀 World")
            vm.applyFontGloballyAndToSelection(importedDisplay!!.id)
            vm.setAppEmojiFont(importedEmoji.id)
            vm.openToolDrawer(ToolDrawerTab.FONT)
        }
        composeRule.waitForIdle()

        val textLayer = vm.document.value.layers.first() as TextLayer
        assertEquals(importedDisplay!!.id, textLayer.fontId)
        assertEquals(EmojiSourceMode.APPLICATION, vm.document.value.emojiSourceMode)
        assertEquals(importedEmoji.id, vm.document.value.appEmojiFontId)

        assertTrue(vm.fontsRecentToOld.value.any { it.fileName == importedEmoji.fileName })
        composeRule.onNodeWithTag("font_header_emoji_tab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("emoji_mode_application").assertIsDisplayed()
        composeRule.onNodeWithTag("emoji_app_font_${importedEmoji.fileName}").performScrollTo().assertIsDisplayed()

        colrTtf.delete()
        displayTtf.delete()
    }

    private fun buildMinimalTtfBytes(tags: List<String>): ByteArray {
        val numTables = tags.size
        val headerSize = 12 + numTables * 16
        val buf = java.nio.ByteBuffer.allocate(headerSize + numTables * 16).order(java.nio.ByteOrder.BIG_ENDIAN)
        buf.putInt(0x00010000)
        buf.putShort(numTables.toShort())
        buf.putShort(16)
        buf.putShort(0)
        buf.putShort(0)
        var offset = headerSize
        for (tag in tags) {
            buf.put(tag.padEnd(4, ' ').substring(0, 4).toByteArray(Charsets.US_ASCII))
            buf.putInt(0)
            buf.putInt(offset)
            buf.putInt(16)
            offset += 16
        }
        val maxpIdx = tags.indexOf("maxp")
        if (maxpIdx >= 0) {
            val maxpOff = headerSize + maxpIdx * 16
            buf.putInt(maxpOff, 0x00010000)
            buf.putShort(maxpOff + 4, 24)
        }
        return buf.array()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun eraserFloatingBarsOverlayFullScreenAndTwoFingerZoomPanDoesNotErase() {
        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()
        vm.addTextLayer("ZOOM")

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("top_tool_eraser").performClick()
        composeRule.waitForIdle()

        val rootBounds = composeRule.onNodeWithTag("eraser_workspace_overlay").getBoundsInRoot()
        val canvasBounds = composeRule.onNodeWithTag("eraser_canvas_area").getBoundsInRoot()
        val topBarBounds = composeRule.onNodeWithTag("eraser_floating_top_bar").getBoundsInRoot()
        val bottomBarBounds = composeRule.onNodeWithTag("eraser_floating_bottom_bar").getBoundsInRoot()

        // Canvas must fill the entire overlay behind floating top & bottom option bars
        assertEquals(rootBounds.top.value, canvasBounds.top.value, 1f)
        assertEquals(rootBounds.bottom.value, canvasBounds.bottom.value, 1f)
        assertEquals(rootBounds.top.value, topBarBounds.top.value, 1f)
        assertEquals(rootBounds.bottom.value, bottomBarBounds.bottom.value, 1f)

        // Two-finger pinch zoom & pan must NOT erase any mask pixels
        val maskBmp = vm.eraserMaskBitmap.value!!
        assertTrue(EraserEngine.isMaskAllOpaque(maskBmp))

        composeRule.onNodeWithTag("eraser_canvas_area").performTouchInput {
            down(0, Offset(width * 0.40f, height * 0.48f))
            down(1, Offset(width * 0.60f, height * 0.48f))
            moveTo(0, Offset(width * 0.30f, height * 0.42f))
            moveTo(1, Offset(width * 0.72f, height * 0.42f))
            up(0)
            up(1)
        }
        composeRule.waitForIdle()

        assertTrue(
            "Two-finger zoom/pan gesture must leave eraser mask untouched",
            EraserEngine.isMaskAllOpaque(maskBmp)
        )
        assertFalse("Two-finger zoom/pan must not push an undo stroke", vm.eraserState.value.canUndo)

        // Single-finger drag still erases after 2-finger zoom/pan, and preview stays centered on screen
        composeRule.onNodeWithTag("eraser_canvas_area").performTouchInput {
            swipe(
                start = Offset(width * 0.45f, height * 0.42f),
                end = Offset(width * 0.55f, height * 0.42f),
                durationMillis = 80
            )
        }
        composeRule.waitForIdle()
        assertFalse("Single-finger stroke after zoom/pan must erase", EraserEngine.isMaskAllOpaque(maskBmp))

        composeRule.onNodeWithTag("eraser_size_slider").performTouchInput {
            down(center)
            moveBy(Offset(width * 0.1f, 0f))
        }
        composeRule.waitForIdle()
        val previewBounds = composeRule.onNodeWithTag("eraser_brush_preview_circle").assertIsDisplayed().getBoundsInRoot()
        assertEquals(rootBounds.top.value, previewBounds.top.value, 1f)
        assertEquals(rootBounds.bottom.value, previewBounds.bottom.value, 1f)
        composeRule.onNodeWithTag("eraser_size_slider").performTouchInput { up() }
        composeRule.waitForIdle()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun bgRemovePanelEraserRefinesOriginalBackgroundAndFlattensCutoutOnCommit() {
        val origFile = java.io.File(context.cacheDir, "bg_orig_${System.nanoTime()}.png")
        val cutoutFile = java.io.File(context.cacheDir, "bg_cutout_${System.nanoTime()}.png")
        val w = 64
        val h = 64
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { orig ->
            for (y in 0 until h) {
                for (x in 0 until w) {
                    orig.setPixel(x, y, if (x < w / 2) Color.RED else Color.BLUE)
                }
            }
            java.io.FileOutputStream(origFile).use { orig.compress(Bitmap.CompressFormat.PNG, 100, it) }
            orig.recycle()
        }
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { cutout ->
            for (y in 0 until h) {
                for (x in 0 until w) {
                    cutout.setPixel(x, y, if (x < w / 2) Color.TRANSPARENT else Color.BLUE)
                }
            }
            java.io.FileOutputStream(cutoutFile).use { cutout.compress(Bitmap.CompressFormat.PNG, 100, it) }
            cutout.recycle()
        }

        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()
        val imgLayer = ImageLayer(
            name = "CutoutSubject",
            uriString = cutoutFile.absolutePath,
            originalBeforeBgRemoveUri = origFile.absolutePath,
            originalWidth = w,
            originalHeight = h
        )
        val docField = StudioViewModel::class.java.getDeclaredField("_document").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val docFlow = docField.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<com.example.model.ProjectDocument>
        docFlow.value = docFlow.value.copy(layers = listOf(imgLayer), selectedLayerId = imgLayer.id)

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("top_tool_remove").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bg_remove_eraser_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue("Expected BG Remove refinement mode", vm.eraserState.value.isBgRemoveRefinement)
        val targetBmp = vm.eraserTargetBitmap.value!!
        val maskBmp = vm.eraserMaskBitmap.value!!
        val innerW = targetBmp.width / EraserEngine.MASK_PAD_RATIO
        val innerH = targetBmp.height / EraserEngine.MASK_PAD_RATIO
        val innerLeft = (targetBmp.width - innerW) * 0.5f
        val innerTop = (targetBmp.height - innerH) * 0.5f
        val leftMaskX = (innerLeft + (16f / w) * innerW).toInt()
        val rightMaskX = (innerLeft + (48f / w) * innerW).toInt()
        val midMaskY = (innerTop + (32f / h) * innerH).toInt()

        // Original red background is available inside BG Remove Eraser while masked out at alpha 0
        val leftOrigPixel = targetBmp.getPixel(leftMaskX, midMaskY)
        assertTrue("Target in BG Remove Eraser must include original background", Color.red(leftOrigPixel) > 200)
        assertEquals(0, Color.alpha(maskBmp.getPixel(leftMaskX, midMaskY)))
        assertEquals(255, Color.alpha(maskBmp.getPixel(rightMaskX, midMaskY)))

        // Restore a stroke in the left half around pixel (16, 32)
        composeRule.runOnUiThread {
            vm.setEraserMode(EraserMode.RESTORE)
            vm.onEraserStrokeStart(leftMaskX.toFloat(), midMaskY.toFloat(), 14f)
            vm.onEraserStrokeEnd()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("eraser_done_button").performClick()
        composeRule.waitForIdle()

        // Returns cleanly to REMOVE panel and flattens cutout into a new PNG with eraseMaskUri == null
        assertEquals(ToolDrawerTab.REMOVE, vm.activeToolDrawer.value)
        val committed = StudioViewModel.findLayerRecursive(vm.document.value.layers, imgLayer.id) as ImageLayer
        assertNull("Committed BG Remove cutout must flatten instead of keeping eraseMaskUri", committed.eraseMaskUri)
        composeRule.waitUntil(timeoutMillis = 5000) {
            java.io.File(committed.uriString).let { it.exists() && it.length() > 0L }
        }
        val flattenedBmp = android.graphics.BitmapFactory.decodeFile(committed.uriString)!!
        assertTrue("Restored spot (16,32) must have opaque red background back", Color.alpha(flattenedBmp.getPixel(16, 32)) > 200)
        assertEquals("Untouched corner (1,1) must stay erased", 0, Color.alpha(flattenedBmp.getPixel(1, 1)))
        flattenedBmp.recycle()

        // Opening regular top-bar Eraser afterwards cannot restore the removed background corner
        composeRule.onNodeWithTag("top_tool_eraser").performClick()
        composeRule.waitForIdle()
        assertFalse(vm.eraserState.value.isBgRemoveRefinement)
        val regTarget = vm.eraserTargetBitmap.value!!
        val regMask = vm.eraserMaskBitmap.value!!
        val regInnerW = regTarget.width / EraserEngine.MASK_PAD_RATIO
        val regInnerH = regTarget.height / EraserEngine.MASK_PAD_RATIO
        val regCornerX = ((regTarget.width - regInnerW) * 0.5f + (1f / w) * regInnerW).toInt()
        val regCornerY = ((regTarget.height - regInnerH) * 0.5f + (1f / h) * regInnerH).toInt()
        assertTrue(EraserEngine.isMaskAllOpaque(regMask))
        assertEquals(0, Color.alpha(regTarget.getPixel(regCornerX, regCornerY)))

        origFile.delete()
        cutoutFile.delete()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun colorEmojiFontsAreExcludedFromNormalListsAndShownOnlyInEmojiApplicationList() {
        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()

        val colorEmojiTtf = java.io.File(context.cacheDir, "ColorGraphicsEmoji_${System.nanoTime()}.ttf").apply {
            writeBytes(buildMinimalTtfBytes(listOf("head", "maxp", "COLR", "CPAL", "cmap")))
        }
        val regularTtf = java.io.File(context.cacheDir, "CleanRegular_${System.nanoTime()}.ttf").apply {
            writeBytes(buildMinimalTtfBytes(listOf("head", "maxp", "glyf", "cmap")))
        }
        kotlinx.coroutines.runBlocking {
            vm.fontRepository.importFontUris(
                listOf(
                    android.net.Uri.fromFile(colorEmojiTtf),
                    android.net.Uri.fromFile(regularTtf)
                )
            )
            vm.fontRepository.clearImportProgressMessage()
        }

        val emojiMeta = vm.fonts.value.firstOrNull { it.fileName == colorEmojiTtf.name }!!
        val regularMeta = vm.fonts.value.firstOrNull { it.fileName == regularTtf.name }!!
        assertTrue(emojiMeta.hasEmojiAndColorGraphics())
        assertFalse(regularMeta.hasEmojiAndColorGraphics())
        // Importing batch containing color+emoji font must pick regular font as active text font, never the emoji font
        assertEquals(regularMeta.id, vm.selectedFontId.value)

        val showSheet = androidx.compose.runtime.mutableStateOf(false)
        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = { showSheet.value = true }
                )
                if (showSheet.value) {
                    FontLibrarySheet(
                        fonts = vm.fonts.value,
                        selectedFontId = vm.selectedFontId.value,
                        renderEngine = vm.fontRenderEngine,
                        importProgress = FontImportProgress(),
                        importHistory = emptyList(),
                        diagnostics = FontDiagnosticsSnapshot(),
                        onSelectFont = {},
                        onImportFontsClick = {},
                        onImportArchiveClick = {},
                        onDeleteFont = {},
                        onClearImportStatus = {},
                        onRefreshDiagnostics = {},
                        onDismiss = { showSheet.value = false }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnUiThread {
            vm.openToolDrawer(ToolDrawerTab.FONT)
            vm.setEmojiSourceMode(EmojiSourceMode.APPLICATION)
        }
        composeRule.waitForIdle()

        // Normal font drawer list shows ONLY regular fonts (never color-emoji font)
        composeRule.onNodeWithTag("editor_font_item_${regularMeta.fileName}").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_font_item_${emojiMeta.fileName}").assertDoesNotExist()

        // Emoji -> Application list shows the color-emoji font
        composeRule.onNodeWithTag("font_header_emoji_tab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("emoji_app_font_${emojiMeta.fileName}").performScrollTo().assertIsDisplayed()

        // Full FontLibrarySheet also excludes the color-emoji font from regular font browsing
        composeRule.runOnUiThread { showSheet.value = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("font_card_${regularMeta.fileName}").assertIsDisplayed()
        composeRule.onNodeWithTag("font_card_${emojiMeta.fileName}").assertDoesNotExist()

        colorEmojiTtf.delete()
        regularTtf.delete()
    }

    private data class LayerTransformSnapshot(
        val x: Float,
        val y: Float,
        val scale: Float,
        val selectedId: String?
    )

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun twoStageSelectedObjectSupportsOneFingerMoveThenTwoFingerZoomThenResumeOneFingerMove() {
        val vm = StudioViewModel(context as android.app.Application)
        var textId = ""
        composeRule.runOnUiThread {
            vm.createNewProject()
            textId = vm.addTextLayer("TOUCH PINCH")!!
            vm.selectLayer(null)
        }

        val timeline = mutableListOf<LayerTransformSnapshot>()
        val collectJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate).launch {
            vm.document.collect { doc ->
                val layer = StudioViewModel.findLayerRecursive(doc.layers, textId) as? TextLayer ?: return@collect
                val snap = LayerTransformSnapshot(layer.offsetXNorm, layer.offsetYNorm, layer.scale, doc.selectedLayerId)
                if (timeline.lastOrNull() != snap) {
                    timeline.add(snap)
                }
            }
        }

        try {
            composeRule.setContent {
                PixelForgeTheme {
                    EditorScreen(
                        viewModel = vm,
                        onNavigateBack = {},
                        onPickPhotosDirect = {},
                        onOpenFontLibrary = {}
                    )
                }
            }
            composeRule.waitForIdle()
            assertEquals(null, vm.document.value.selectedLayerId)

            // Dragging unselected object does NOT move or select it
            composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
                down(center)
                moveBy(Offset(40f, 0f))
                up()
            }
            composeRule.waitForIdle()
            assertEquals("Drag on unselected object must leave it unselected", null, vm.document.value.selectedLayerId)
            val snapAfterIgnoredDrag = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
            assertEquals("Drag on unselected object must NOT move it", 0f, snapAfterIgnoredDrag.offsetXNorm, 0.0001f)

            // STAGE 1: Complete valid first tap -> selects object on release with zero transform
            composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
                down(center)
            }
            composeRule.waitForIdle()
            assertEquals("Pointer down must not select before release", null, vm.document.value.selectedLayerId)
            composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
                up()
            }
            composeRule.waitForIdle()
            assertEquals("Completed first tap must select object", textId, vm.document.value.selectedLayerId)
            timeline.clear()

            // STAGE 2: Drag 1st finger on selected object -> add 2nd finger & pinch zoom -> lift 2nd finger -> resume 1st finger move
            composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
                val p1 = center + Offset(-20f, 0f)
                val p2 = center + Offset(20f, 0f)
                down(0, p1)
                moveBy(0, Offset(40f, 0f))
                moveBy(0, Offset(20f, 0f))
                down(1, p2)
                moveTo(0, currentPosition(0)!! + Offset(-25f, -5f))
                moveTo(1, p2 + Offset(55f, 5f))
                move()
                moveTo(0, currentPosition(0)!! + Offset(-20f, 0f))
                moveTo(1, currentPosition(1)!! + Offset(40f, 0f))
                move()
                up(1)
                moveBy(0, Offset(45f, 0f))
                moveBy(0, Offset(45f, 0f))
                up(0)
            }
            composeRule.waitForIdle()

            val firstZoomIdx = timeline.indexOfFirst { it.scale > 1.001f }
            val lastZoomIdx = timeline.indexOfLast { idxSnap ->
                val idx = timeline.indexOf(idxSnap)
                idx > 0 && kotlin.math.abs(idxSnap.scale - timeline[idx - 1].scale) > 0.001f
            }
            assertTrue("2-finger zoom stage must produce scale > 1.05f (timeline=$timeline)", firstZoomIdx > 0 && timeline.last().scale > 1.05f)
            val prePinchSnap = timeline[firstZoomIdx - 1]
            assertTrue("1st-finger drag must move X before 2nd finger touches down (prePinch=$prePinchSnap)", prePinchSnap.x > 0.01f)
            assertEquals("1st-finger horizontal drag must lock Y=0", 0f, prePinchSnap.y, 0.0005f)

            for (i in firstZoomIdx..lastZoomIdx) {
                if (kotlin.math.abs(timeline[i].scale - timeline[i - 1].scale) > 0.0001f) {
                    assertTrue(
                        "2-finger zoom step #$i Y must stay smoothly anchored (y=${timeline[i].y})",
                        timeline[i].y in -0.22f..0.05f
                    )
                    assertTrue(
                        "2-finger zoom step #$i X must stay within canvas bounds (x=${timeline[i].x})",
                        timeline[i].x in -0.002f..0.25f
                    )
                }
            }

            val endOfPinchX = timeline[lastZoomIdx].x
            val finalSnap = timeline.last()
            assertTrue(
                "Resumed 1-finger move after lifting 2nd finger must shift X further (finalX=${finalSnap.x}, endOfPinchX=$endOfPinchX)",
                finalSnap.x > endOfPinchX + 0.02f
            )
            assertEquals("Object must remain selected throughout drag+pinch+resume+lift", textId, finalSnap.selectedId)

            // Tapping empty canvas deselects, and touching down again does not re-select until release
            composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
                click(Offset(width * 0.1f, height * 0.15f))
            }
            composeRule.waitForIdle()
            assertEquals("Quick tap on empty canvas must deselect object", null, vm.document.value.selectedLayerId)

            composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
                down(center)
            }
            composeRule.waitForIdle()
            assertEquals("Touching down on object must wait for release before selecting", null, vm.document.value.selectedLayerId)
            composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
                up()
            }
            composeRule.waitForIdle()
            assertEquals("Completed tap must select object", textId, vm.document.value.selectedLayerId)
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun stationaryHoldPlusSecondFingerOnUnselectedNeverSelectsWhileSelectedTransitionsCleanly() {
        val vm = StudioViewModel(context as android.app.Application)
        var textId = ""
        composeRule.runOnUiThread {
            vm.createNewProject()
            textId = vm.addTextLayer("HOLD PINCH")!!
            vm.selectLayer(null)
        }

        val timeline = mutableListOf<LayerTransformSnapshot>()
        val collectJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate).launch {
            vm.document.collect { doc ->
                val layer = StudioViewModel.findLayerRecursive(doc.layers, textId) as? TextLayer ?: return@collect
                val snap = LayerTransformSnapshot(layer.offsetXNorm, layer.offsetYNorm, layer.scale, doc.selectedLayerId)
                if (timeline.lastOrNull() != snap) {
                    timeline.add(snap)
                }
            }
        }

        try {
            composeRule.setContent {
                PixelForgeTheme {
                    EditorScreen(
                        viewModel = vm,
                        onNavigateBack = {},
                        onPickPhotosDirect = {},
                        onOpenFontLibrary = {}
                    )
                }
            }
            composeRule.waitForIdle()

            // Multi-touch starting on UNSELECTED object (hold 1st finger -> add 2nd -> pinch -> lift 2nd -> lift 1st) must NOT zoom, move, or select!
            composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
                val p1 = center + Offset(-20f, 0f)
                val p2 = center + Offset(20f, 0f)
                down(0, p1)
                advanceEventTime(100L)
                down(1, p2)
                moveTo(0, currentPosition(0)!! + Offset(-30f, 0f))
                moveTo(1, p2 + Offset(50f, 0f))
                move()
                up(1)
                advanceEventTime(60L)
                up(0)
            }
            composeRule.waitForIdle()
            assertEquals("Multi-touch pinch on unselected object must NOT select it even after releasing last finger", null, vm.document.value.selectedLayerId)
            val frozenUnselected = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
            assertEquals(1f, frozenUnselected.scale, 0.0001f)
            assertEquals(0f, frozenUnselected.offsetXNorm, 0.0001f)

            // Now complete a valid Stage 1 tap -> enters selection cleanly
            composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
                click(center)
            }
            composeRule.waitForIdle()
            assertEquals(textId, vm.document.value.selectedLayerId)
            timeline.clear()

            // Stage 2: Hold 1st finger -> add 2nd finger -> spread to zoom -> lift 2nd finger -> drag 1st finger -> lift
            composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
                val p1 = center + Offset(-20f, 0f)
                val p2 = center + Offset(20f, 0f)
                down(0, p1)
                advanceEventTime(120L)
                down(1, p2)
                moveTo(0, currentPosition(0)!! + Offset(-30f, 0f))
                moveTo(1, p2 + Offset(50f, 0f))
                move()
                up(1)
                moveBy(0, Offset(50f, 0f))
                moveBy(0, Offset(40f, 0f))
                up(0)
            }
            composeRule.waitForIdle()

            val lastZoomIdx = timeline.indexOfLast { idxSnap ->
                val idx = timeline.indexOf(idxSnap)
                idx > 0 && kotlin.math.abs(idxSnap.scale - timeline[idx - 1].scale) > 0.001f
            }
            assertTrue("2nd finger after stationary hold on selected object must zoom (timeline=$timeline)", lastZoomIdx > 0 && timeline.last().scale > 1.05f)
            for (i in 1..lastZoomIdx) {
                assertTrue(
                    "2-finger horizontal zoom step #$i Y must stay smoothly anchored (y=${timeline[i].y})",
                    timeline[i].y in -0.25f..0.05f
                )
                assertTrue(
                    "2-finger zoom step #$i X must stay smoothly anchored (x=${timeline[i].x})",
                    kotlin.math.abs(timeline[i].x) < 0.08f
                )
            }
            assertTrue("Lifting 2nd finger must resume 1-finger move (final=${timeline.last()})", timeline.last().x > 0.02f)
            assertEquals("Object must remain selected after hold+zoom+resumeMove+release", textId, timeline.last().selectedId)
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun homeScreenThemeSelectorDefaultsToLightAndSwitchesAutoLightDark() {
        val vm = StudioViewModel(context as android.app.Application)
        assertEquals("Default theme mode on first launch must be Light", AppThemeMode.LIGHT, vm.settings.value.themeMode)
        assertFalse("Default theme must not be dark", vm.settings.value.isDarkTheme)

        composeRule.setContent {
            val settings = vm.settings.collectAsStateWithLifecycle().value
            val useDark = when (settings.themeMode) {
                AppThemeMode.AUTO -> false
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            PixelForgeTheme(darkTheme = useDark) {
                HomeScreen(
                    projects = emptyList(),
                    themeMode = settings.themeMode,
                    onSelectThemeMode = { vm.setThemeMode(it) },
                    onNewProjectClick = {},
                    onOpenProject = {},
                    onDeleteProject = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home_theme_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home_theme_option_auto").assertIsDisplayed()
        composeRule.onNodeWithTag("home_theme_option_light").assertIsDisplayed()
        composeRule.onNodeWithTag("home_theme_option_dark").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(AppThemeMode.DARK, vm.settings.value.themeMode)
        assertTrue(vm.settings.value.isDarkTheme)

        composeRule.onNodeWithTag("home_theme_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_theme_option_auto").performClick()
        composeRule.waitForIdle()
        assertEquals(AppThemeMode.AUTO, vm.settings.value.themeMode)

        composeRule.onNodeWithTag("home_theme_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_theme_option_light").performClick()
        composeRule.waitForIdle()
        assertEquals(AppThemeMode.LIGHT, vm.settings.value.themeMode)
        assertFalse(vm.settings.value.isDarkTheme)
    }
}
