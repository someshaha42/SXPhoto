package com.example

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.example.model.TextLayer
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
import com.example.ui.screens.EditorScreen
import com.example.ui.theme.PixelForgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TwoStageGestureInteractionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun stage1TapSelectsOnlyAfterAllPointersUpAndStage2LocksIdentityAcrossOverlappingLayers() {
        val vm = StudioViewModel(context as android.app.Application)
        var bottomId = ""
        var topId = ""
        composeRule.runOnUiThread {
            vm.createNewProject()
            bottomId = vm.addTextLayer("BOTTOM_ALPHA")!!
            vm.transformLayerTransient(bottomId, -0.08f, 0f, 1f, 0f)
            topId = vm.addTextLayer("TOP_BETA")!!
            vm.transformLayerTransient(topId, 0.14f, 0f, 1f, 0f)
            vm.selectLayer(null)
        }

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

        // 1. Multi-touch where 1st finger touches bottomId, 2nd finger touches topId -> lifts one by one:
        // must NOT select either object or move/zoom either while pressed OR after release!
        val topBounds = composeRule.onNodeWithTag("layer_hit_box_$topId", useUnmergedTree = true).getBoundsInRoot()
        composeRule.onNodeWithTag("layer_hit_box_$bottomId", useUnmergedTree = true).performTouchInput {
            down(0, centerLeft + Offset(8f, 0f))
            // Keep finger 0 down, verify nothing selected
        }
        composeRule.waitForIdle()
        assertEquals(null, vm.document.value.selectedLayerId)

        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            val secondPt = Offset(width * 0.65f, height * 0.5f)
            down(1, secondPt)
            advanceEventTime(60L)
            moveBy(1, Offset(25f, 0f))
            up(1)
        }
        composeRule.waitForIdle()
        // Finger 0 still down -> no selection!
        assertEquals(null, vm.document.value.selectedLayerId)

        composeRule.onNodeWithTag("layer_hit_box_$bottomId", useUnmergedTree = true).performTouchInput {
            up(0)
        }
        composeRule.waitForIdle()
        assertEquals(
            "Releasing last finger of a multi-touch gesture must NOT trigger a Stage 1 selection tap",
            null,
            vm.document.value.selectedLayerId
        )

        // 2. Valid Stage 1 single tap on bottomId selects ONLY bottomId cleanly with zero transform
        composeRule.onNodeWithTag("layer_hit_box_$bottomId", useUnmergedTree = true).performTouchInput {
            click(centerLeft + Offset(8f, 0f))
        }
        composeRule.waitForIdle()
        assertEquals(bottomId, vm.document.value.selectedLayerId)
        composeRule.onNodeWithTag("selection_bounding_box_$bottomId").assertIsDisplayed()

        // 3. Stage 2: Start dragging bottomId rightwards across topId, then add 2nd finger directly over topId's area to pinch zoom!
        // Identity MUST stay locked to bottomId throughout, and topId must NOT be selected or transformed.
        val topBefore = StudioViewModel.findLayerRecursive(vm.document.value.layers, topId) as TextLayer
        val viewportBounds = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        val topCenterInViewport = Offset(
            (topBounds.left.value + topBounds.right.value) * 0.5f - viewportBounds.left.value,
            (topBounds.top.value + topBounds.bottom.value) * 0.5f - viewportBounds.top.value
        )

        composeRule.onNodeWithTag("layer_hit_box_$bottomId", useUnmergedTree = true).performTouchInput {
            down(0, centerLeft + Offset(8f, 0f))
            // Drag right into topId's zone
            moveBy(0, Offset(60f, 0f))
            moveBy(0, Offset(40f, 0f))
        }
        composeRule.waitForIdle()
        assertEquals(bottomId, vm.document.value.selectedLayerId)

        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            // Drop 2nd finger over topId's coordinates and pinch spread
            down(1, topCenterInViewport + Offset(12f, 0f))
            moveTo(1, topCenterInViewport + Offset(72f, 0f))
            move()
            up(1)
        }
        composeRule.onNodeWithTag("layer_hit_box_$bottomId", useUnmergedTree = true).performTouchInput {
            up(0)
        }
        composeRule.waitForIdle()

        assertEquals("Active gesture across overlapping layer must NEVER switch selection", bottomId, vm.document.value.selectedLayerId)
        val bottomAfter = StudioViewModel.findLayerRecursive(vm.document.value.layers, bottomId) as TextLayer
        val topAfter = StudioViewModel.findLayerRecursive(vm.document.value.layers, topId) as TextLayer
        assertTrue("Selected bottomId must have moved right (was -0.08, now ${bottomAfter.offsetXNorm})", bottomAfter.offsetXNorm > -0.03f)
        assertTrue("Selected bottomId must have zoomed via 2nd finger (scale=${bottomAfter.scale})", bottomAfter.scale > 1.05f)
        assertEquals("Overlapping topId must stay completely unmoved", topBefore.offsetXNorm, topAfter.offsetXNorm, 0.0001f)
        assertEquals("Overlapping topId must stay completely unzoomed", topBefore.scale, topAfter.scale, 0.0001f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun stage2SupportsHandleRotationAndStretchWhilePreservingSelection() {
        val vm = StudioViewModel(context as android.app.Application)
        var textId = ""
        composeRule.runOnUiThread {
            vm.createNewProject()
            textId = vm.addTextLayer("TRANSFORM")!!
            vm.selectLayer(null)
        }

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

        // Double tap on unselected TextLayer: Tap 1 selects on release, Tap 2 opens inline editor cleanly
        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            doubleClick(center)
        }
        composeRule.waitForIdle()
        assertEquals(textId, vm.document.value.selectedLayerId)
        assertTrue("Double tap on TextLayer should still enter inline text editing", vm.isInlineTextEditing.value)

        // Close inline editor, keep selected -> Stage 2 Position Rotate handle + Stretch handle
        composeRule.runOnUiThread {
            vm.closeInlineTextEditor(commit = false)
            vm.openToolDrawer(ToolDrawerTab.POSITION)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("position_corner_rotate", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(0f, 55f))
            moveBy(Offset(-20f, 45f))
            up()
        }
        composeRule.waitForIdle()
        val afterRotate = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertNotEquals("Position rotate handle must rotate selected layer in Stage 2", 0f, afterRotate.rotationDeg)
        assertEquals("Rotating selected layer via handle must preserve selection", textId, vm.document.value.selectedLayerId)

        composeRule.runOnUiThread {
            vm.openToolDrawer(ToolDrawerTab.STRETCH)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("stretch_edge_right", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(55f, 0f))
            up()
        }
        composeRule.waitForIdle()
        val afterStretch = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Stretch handle must resize selected layer width in Stage 2 (stretchX=${afterStretch.stretchX})", afterStretch.stretchX > 1.05f)
        assertEquals("Stretching selected layer must preserve selection", textId, vm.document.value.selectedLayerId)
    }
}
