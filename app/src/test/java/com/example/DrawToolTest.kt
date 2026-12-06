package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import com.example.draw.DrawBrushPreset
import com.example.draw.DrawColorTab
import com.example.draw.DrawEngine
import com.example.draw.DrawStabilizerConfig
import com.example.draw.DrawStabilizerMethod
import com.example.draw.DrawToolMode
import com.example.model.ImageLayer
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
import com.example.ui.screens.EditorScreen
import com.example.ui.theme.PixelForgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DrawToolTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun drawEngineRendersTaperedStrokesEraserAndStabilizerSmoothing() {
        val stabilizer = DrawStabilizerConfig(
            method = DrawStabilizerMethod.AFTER,
            constantLevel = 6,
            fastStrokesLevel = 4,
            useLegacyStabilization = false
        )
        val rawJittery = listOf(
            DrawEngine.StrokePoint(20f, 100f, 0L),
            DrawEngine.StrokePoint(60f, 82f, 16L),
            DrawEngine.StrokePoint(100f, 118f, 32L),
            DrawEngine.StrokePoint(140f, 84f, 48L),
            DrawEngine.StrokePoint(180f, 100f, 64L)
        )
        val smoothedAfter = DrawEngine.smoothStrokePathAfter(rawJittery, stabilizer, DrawBrushPreset.DIP_PEN_HARD)
        assertEquals(rawJittery.size, smoothedAfter.size)
        // Stabilizer pulls sharp zigzag spikes closer to centerline y = 100
        assertTrue(abs(smoothedAfter[1].y - 100f) < abs(rawJittery[1].y - 100f))
        assertTrue(abs(smoothedAfter[2].y - 100f) < abs(rawJittery[2].y - 100f))

        val filteredRealtime = DrawEngine.filterRealtimePoint(
            raw = DrawEngine.StrokePoint(100f, 150f, 20L),
            prevFiltered = DrawEngine.StrokePoint(20f, 50f, 10L),
            stabilizer = DrawStabilizerConfig(method = DrawStabilizerMethod.REAL_TIME, constantLevel = 8),
            preset = DrawBrushPreset.MAGNET_LINE
        )
        assertTrue(filteredRealtime.x in 21f..99f)
        assertTrue(filteredRealtime.y in 51f..149f)

        val bmp = Bitmap.createBitmap(240, 200, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bmp)
        DrawEngine.renderStrokeToCanvas(
            canvas = canvas,
            points = smoothedAfter,
            pointScale = 1f,
            widthScale = 1f,
            toolMode = DrawToolMode.BRUSH,
            preset = DrawBrushPreset.DIP_PEN_HARD,
            brushSizePx = 22f,
            opacity = 1f,
            colorArgb = Color.BLACK
        )
        var nonTransparentBeforeErase = 0
        for (y in 0 until bmp.height) {
            for (x in 0 until bmp.width) {
                if (Color.alpha(bmp.getPixel(x, y)) > 20) nonTransparentBeforeErase++
            }
        }
        assertTrue("Expected drawn brush pixels on bitmap", nonTransparentBeforeErase > 200)

        // Erase center section using ERASER mode
        DrawEngine.renderStrokeToCanvas(
            canvas = canvas,
            points = listOf(
                DrawEngine.StrokePoint(100f, 40f, 0L),
                DrawEngine.StrokePoint(100f, 160f, 16L)
            ),
            pointScale = 1f,
            widthScale = 1f,
            toolMode = DrawToolMode.ERASER,
            preset = DrawBrushPreset.FELT_TIP_HARD,
            brushSizePx = 30f,
            opacity = 1f,
            colorArgb = Color.BLACK
        )
        assertEquals(0, Color.alpha(bmp.getPixel(100, 100)))
        bmp.recycle()
    }

    @Test
    fun drawTabAndAllOptionsLiveStrictlyInDownSideWithoutUpperUi() {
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

        // Bottom dock exposes Draw tab
        composeRule.onNodeWithTag("bottom_tool_draw").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(ToolDrawerTab.DRAW, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("draw_bottom_workspace").assertIsDisplayed()
        composeRule.onNodeWithTag("draw_bottom_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("draw_sliders_container").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_dock_area").assertDoesNotExist()

        // Strictly verify down-side geometry: draw workspace lies entirely below top bar
        val topBarBounds = composeRule.onNodeWithTag("top_tab_bar_container").getBoundsInRoot()
        val drawWorkspaceBounds = composeRule.onNodeWithTag("draw_bottom_workspace").getBoundsInRoot()
        assertTrue(
            "Draw options workspace (${drawWorkspaceBounds.top}) must be in down side below top bar (${topBarBounds.bottom})",
            drawWorkspaceBounds.top > topBarBounds.bottom
        )

        // Nothing Draw-related in upper side
        composeRule.onNodeWithTag("top_tool_draw").assertDoesNotExist()
        composeRule.onNodeWithTag("top_tool_stabilizer").assertDoesNotExist()
        // Stabilizer button lives in the down side
        val stabBounds = composeRule.onNodeWithTag("draw_stabilizer_button").assertIsDisplayed().getBoundsInRoot()
        assertTrue("Stabilizer must live in down side", stabBounds.top > topBarBounds.bottom)
    }

    @Test
    fun drawPopupsSwitchToolModePresetsColorTabsAndStabilizer() {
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

        // 1. Sliders adjust brush size
        val initialSize = vm.drawState.value.brushSizePx
        composeRule.onNodeWithTag("draw_size_plus").performClick()
        composeRule.waitForIdle()
        assertTrue(vm.drawState.value.brushSizePx > initialSize)

        // 2. Tool mode popup -> Brush & Eraser
        composeRule.onNodeWithTag("draw_tool_mode_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("draw_popup_tool_mode").assertIsDisplayed()
        composeRule.onNodeWithTag("draw_mode_brush").assertIsDisplayed()
        composeRule.onNodeWithTag("draw_mode_eraser").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(DrawToolMode.ERASER, vm.drawState.value.toolMode)

        // 3. Brush preset popup -> all 5 presets visible, choosing Pen (Fade) switches back to Brush
        composeRule.onNodeWithTag("draw_brush_preset_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("draw_popup_brush_presets").assertIsDisplayed()
        composeRule.onNodeWithText("Dip Pen (Hard)").assertIsDisplayed()
        composeRule.onNodeWithText("Felt Tip Pen (Hard)").assertIsDisplayed()
        composeRule.onNodeWithText("Pen (Fade)").assertIsDisplayed()
        composeRule.onNodeWithText("Magnet Line").assertIsDisplayed()
        composeRule.onNodeWithText("Digital Pen").assertIsDisplayed()
        composeRule.onNodeWithTag("draw_preset_pen_fade").performClick()
        composeRule.waitForIdle()
        assertEquals(DrawBrushPreset.PEN_FADE, vm.drawState.value.preset)
        assertEquals(DrawToolMode.BRUSH, vm.drawState.value.toolMode)

        // 4. Stabilizer popup (strictly down side)
        composeRule.onNodeWithTag("draw_stabilizer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("draw_popup_stabilizer").assertIsDisplayed()
        composeRule.onNodeWithTag("draw_stabilizer_method_after").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("draw_stabilizer_constant_plus").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("draw_stabilizer_fast_plus").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("draw_stabilizer_legacy_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        val stab = vm.drawState.value.activeStabilizer
        assertEquals("method", DrawStabilizerMethod.AFTER, stab.method)
        assertEquals("constantLevel", 1, stab.constantLevel)
        assertEquals("fastStrokesLevel", 1, stab.fastStrokesLevel)
        assertTrue("useLegacyStabilization", stab.useLegacyStabilization)

        // 5. Color Picker popup -> Palette, RGB, HSB tabs + palette swatch pick
        composeRule.onNodeWithTag("draw_color_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("draw_popup_color_picker").assertIsDisplayed()
        composeRule.onNodeWithTag("draw_palette_swatch_2").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(vm.drawState.value.paletteColors[2], vm.drawState.value.brushColorArgb)

        composeRule.onNodeWithTag("draw_color_tab_rgb").performClick()
        composeRule.waitForIdle()
        assertEquals(DrawColorTab.RGB, vm.drawState.value.activeColorTab)
        composeRule.onNodeWithTag("draw_color_wheel_canvas").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("draw_color_hex_label").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("draw_color_tab_hsb").performClick()
        composeRule.waitForIdle()
        assertEquals(DrawColorTab.HSB, vm.drawState.value.activeColorTab)
        composeRule.onNodeWithTag("draw_color_h_slider").performScrollTo().assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun drawingStrokeOnCanvasCommitsDrawingLayerSupportsUndoRedoAndExits() {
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

        // Swipe a stroke directly across the canvas viewport
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            swipe(
                start = Offset(width * 0.25f, height * 0.35f),
                end = Offset(width * 0.75f, height * 0.55f),
                durationMillis = 120
            )
        }
        composeRule.waitForIdle()

        val drawingLayer = vm.document.value.layers.filterIsInstance<ImageLayer>().firstOrNull { it.isDrawingLayer }
        assertNotNull("Stroke swipe must commit an ImageLayer with isDrawingLayer = true", drawingLayer)
        val committedBmp = vm.imageBitmaps.value[drawingLayer!!.uriString]
        assertNotNull("Committed drawing bitmap must be registered in ViewModel imageBitmaps", committedBmp)

        var paintedPixels = 0
        val sampleStep = 4
        for (y in 0 until committedBmp!!.height step sampleStep) {
            for (x in 0 until committedBmp.width step sampleStep) {
                if (Color.alpha(committedBmp.getPixel(x, y)) > 20) {
                    paintedPixels++
                }
            }
        }
        assertTrue("Expected drawn ink pixels in committed drawing layer", paintedPixels > 5)

        // Undo removes stroke/layer cleanly; Redo restores it
        assertTrue(vm.canUndo.value)
        composeRule.runOnUiThread { vm.undo() }
        composeRule.waitForIdle()
        assertTrue(vm.document.value.layers.isEmpty())

        assertTrue(vm.canRedo.value)
        composeRule.runOnUiThread { vm.redo() }
        composeRule.waitForIdle()
        assertEquals(1, vm.document.value.layers.size)

        // Close Draw mode -> restores normal bottom dock
        composeRule.onNodeWithTag("draw_close_button").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("bottom_dock_area").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_draw").assertIsDisplayed()
        assertFalse(vm.isZoomMode.value)
    }
}
