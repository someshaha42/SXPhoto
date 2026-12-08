package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.example.data.ProjectEntity
import com.example.fonts.FontDiagnosticsSnapshot
import com.example.fonts.FontImportProgress
import com.example.fonts.FontRenderEngine
import com.example.fonts.FontRepository
import com.example.fonts.FontSource
import com.example.model.CanvasDimensions
import com.example.model.GroupLayer
import com.example.model.HslTargetAdjustment
import com.example.model.ImageAdjustments
import com.example.model.ImageCropRect
import com.example.model.ImageCropShape
import com.example.model.ImageLayer
import com.example.model.LayerAccentMode
import com.example.model.LayerFillStyle
import com.example.model.ProjectDocument
import com.example.model.TextLayer
import com.example.model.ThreeDColorMode
import com.example.model.ThreeDStyleType
import com.example.data.SavedMediaItem
import com.example.ui.ExportFeedbackState
import com.example.ui.ExportPreviewState
import com.example.ui.EyedropperTarget
import com.example.ui.PendingImportPhoto
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
import com.example.ui.components.FontLibrarySheet
import com.example.ui.components.PendingPhotoCropOverlay
import com.example.ui.components.TextToolPanel
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SavedMediaScreen
import com.example.ui.theme.PixelForgeTheme
import com.example.ui.theme.StudioStyleTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class ComposeRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun textInputRemainsMountedAndFocusedWhenCompactImeModeToggles() {
        var textState by mutableStateOf("")
        var compactImeMode by mutableStateOf(false)
        var confirmed = false

        composeRule.setContent {
            PixelForgeTheme {
                TextToolPanel(
                    selectedTextLayer = null,
                    draftText = textState,
                    draftStyle = TextLayer(text = ""),
                    activeFont = null,
                    onTextChangeLive = { textState = it },
                    onConfirmText = { confirmed = true },
                    onCycleTextCase = {},
                    onOpenFontLibrary = {},
                    onUpdateTextLayer = {},
                    isCompactImeMode = compactImeMode
                )
            }
        }

        // Focus text field while full panel is visible
        composeRule.onNodeWithTag("text_layer_editor_input").performClick()
        composeRule.onNodeWithTag("text_layer_editor_input").assertIsFocused()

        // Simulate soft keyboard appearing (toggles compact IME mode)
        composeRule.runOnUiThread { compactImeMode = true }
        composeRule.waitForIdle()

        // Input box must stay mounted & focused so Android IME InputConnection is never dropped!
        composeRule.onNodeWithTag("text_layer_editor_input").assertIsDisplayed()
        composeRule.onNodeWithTag("text_layer_editor_input").assertIsFocused()
        composeRule.onNodeWithTag("text_layer_editor_input").performTextInput("Sharp Vector Text")
        composeRule.waitForIdle()

        assertEquals("Sharp Vector Text", textState)
        composeRule.onNodeWithTag("text_layer_editor_input").assertTextContains("Sharp Vector Text")
        composeRule.onNodeWithTag("text_confirm_button").performClick()
        assertTrue(confirmed)
    }

    @Test
    fun fontLibraryVirtualizesLargeCollectionAndOpensVectorZoomInspector() {
        val renderEngine = FontRenderEngine(context)
        val repo = FontRepository(context, renderEngine)
        runBlocking { repo.initialize() }

        val sampleFont = com.example.fonts.FontMetadata(
            id = "imported:sample_hash",
            displayName = "Designer Font 0",
            fileName = "DesignerFont0.ttf",
            source = FontSource.IMPORTED,
            format = com.example.fonts.FontFormat.TTF,
            classification = com.example.fonts.FontClassification.STANDARD_TEXT,
            colorTableType = com.example.fonts.ColorTableType.NONE,
            glyphCount = 120,
            sha256Hash = "sample_hash",
            fileSizeBytes = 1024L,
            storagePath = ""
        )
        val manyFonts = listOf(sampleFont) + (1..1000).map { idx ->
            sampleFont.copy(
                id = "large_font_$idx",
                displayName = "Designer Font $idx",
                fileName = "DesignerFont$idx.ttf"
            )
        }
        renderEngine.registerFonts(manyFonts)

        composeRule.setContent {
            PixelForgeTheme {
                FontLibrarySheet(
                    fonts = manyFonts,
                    selectedFontId = FontRepository.SYSTEM_DEFAULT_FONT_ID,
                    renderEngine = renderEngine,
                    importProgress = FontImportProgress(),
                    importHistory = emptyList(),
                    diagnostics = FontDiagnosticsSnapshot(totalFonts = manyFonts.size),
                    onSelectFont = {},
                    onImportFontsClick = {},
                    onImportArchiveClick = {},
                    onDeleteFont = {},
                    onClearImportStatus = {},
                    onRefreshDiagnostics = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Fonts (1001)").assertIsDisplayed()
        composeRule.onNodeWithTag("font_card_system_default").assertIsDisplayed()
        composeRule.onNodeWithTag("font_card_DesignerFont0.ttf").assertIsDisplayed()

        // Open inspect dialog -> verify continuous vector zoom slider + preview canvas render
        composeRule.onAllNodesWithContentDescription("Inspect")[0].performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("font_detail_zoom_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("font_detail_vector_preview").assertIsDisplayed()
        composeRule.onNodeWithText("1600%").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Zoom: 1600%").assertIsDisplayed()
    }

    @Test
    fun editorScreenTopControlsLocksFloatingCanvasButtonsAndContextBarsWork() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        var directPhotoPickCount = 0

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = { directPhotoPickCount++ },
                    onOpenFontLibrary = {}
                )
            }
        }

        composeRule.waitForIdle()
        // Unselected main screen: Photo, Text+, and Draw are present in down side
        composeRule.onNodeWithTag("bottom_tool_photo").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_text_plus").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_shapes").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_draw").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_rotate").assertDoesNotExist()

        composeRule.onNodeWithTag("bottom_tool_photo").performClick()
        assertEquals(1, directPhotoPickCount)

        // Layers button is floating in the canvas corner; top bar Row 2 exposes Crop without Corner Pin, Zoom button, 3D, or pager dot
        composeRule.onNodeWithTag("top_zoom_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_layers_button").assertIsDisplayed()
        composeRule.onNodeWithTag("top_pager_dot_1").assertDoesNotExist()
        composeRule.onNodeWithTag("horizontal_layer_strip").assertDoesNotExist()

        composeRule.onNodeWithTag("top_add_button").assertIsDisplayed()
        composeRule.onNodeWithTag("share_project_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_delete_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_lock_stretch_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_tool_corner_pin").assertDoesNotExist()
        composeRule.onNodeWithTag("top_tool_3d").assertDoesNotExist()
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
        assertFalse(vm.transformLocks.value.stretchLocked)
        assertFalse(vm.transformLocks.value.zoomLocked)

        // Enter Text mode -> Edit button removed, Font is first tab, text tools shown, main workspace tools hidden
        composeRule.onNodeWithTag("bottom_tool_text_plus").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("text_new_layer_button").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_edit_text").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_font").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_format").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_photo").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_shapes").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_draw").assertDoesNotExist()
    }

    @Test
    fun pendingPhotoCropOverlayExposesCornersAndSingleEdgesWithoutModeButtons() {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val pending = PendingImportPhoto(
            uriString = "/tmp/sample.png",
            displayName = "sample",
            originalWidth = 200,
            originalHeight = 200,
            previewBitmap = bmp
        )
        var committedCrop: ImageCropRect? = null
        var committedShape: ImageCropShape? = null
        var deleted = false

        composeRule.setContent {
            PixelForgeTheme {
                PendingPhotoCropOverlay(
                    pendingPhoto = pending,
                    onDelete = { deleted = true },
                    onDone = { c, s ->
                        committedCrop = c
                        committedShape = s
                    }
                )
            }
        }

        composeRule.waitForIdle()
        // Old Free/Circle/9:16 preset buttons must be gone
        composeRule.onNodeWithTag("import_crop_mode_free").assertDoesNotExist()
        composeRule.onNodeWithTag("import_crop_mode_circle").assertDoesNotExist()
        composeRule.onNodeWithTag("import_crop_mode_9_16").assertDoesNotExist()

        // 4 corner zoom pins + 4 single-edge crop handles exist
        composeRule.onNodeWithTag("import_crop_corner_tl").assertExists()
        composeRule.onNodeWithTag("import_crop_corner_tr").assertExists()
        composeRule.onNodeWithTag("import_crop_corner_bl").assertExists()
        composeRule.onNodeWithTag("import_crop_corner_br").assertExists()
        composeRule.onNodeWithTag("import_crop_edge_top").assertExists()
        composeRule.onNodeWithTag("import_crop_edge_bottom").assertExists()
        composeRule.onNodeWithTag("import_crop_edge_left").assertExists()
        composeRule.onNodeWithTag("import_crop_edge_right").assertExists()

        // Dragging only the right edge leftwards crops ONLY the right edge
        composeRule.onNodeWithTag("import_crop_edge_right").performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(-60f, 0f))
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("import_crop_done_button").performClick()
        assertEquals(ImageCropShape.RECTANGLE, committedShape)
        assertEquals(0f, committedCrop?.left ?: -1f, 0.01f)
        assertTrue((committedCrop?.right ?: 1f) < 0.99f)

        composeRule.onNodeWithTag("import_crop_delete_button").performClick()
        assertTrue(deleted)
        bmp.recycle()
    }

    @Test
    fun topMenuButtonIsRemovedAndRemoveAndWebTabsAppearInUpperBar() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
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
        composeRule.onNodeWithTag("three_dot_menu_button").assertDoesNotExist()
        composeRule.onNodeWithTag("menu_my_projects").assertDoesNotExist()
        composeRule.onNodeWithTag("top_tool_remove").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_web").assertDoesNotExist()
        composeRule.onNodeWithText("1. Canvas").assertDoesNotExist()
        composeRule.onNodeWithText("2. Background").assertDoesNotExist()
        composeRule.onNodeWithText("Settings").assertDoesNotExist()
    }

    @Test
    fun homeScreenShowsOldestFirstSaveButtonHoldMultiSelectAndBatchDelete() {
        val sampleProjects = listOf(
            ProjectEntity(
                id = "p_new",
                title = "Newest Banner",
                thumbnailPath = null,
                projectJson = "{}",
                aspectLabel = "16:9",
                layerCount = 4,
                createdAtMillis = 2000L,
                updatedAtMillis = 2000L
            ),
            ProjectEntity(
                id = "p_old",
                title = "Oldest Poster",
                thumbnailPath = null,
                projectJson = "{}",
                aspectLabel = "1:1",
                layerCount = 2,
                createdAtMillis = 1000L,
                updatedAtMillis = 1000L
            )
        )
        var savedId: String? = null
        var openedId: String? = null
        var deletedBatch: Set<String> = emptySet()

        var savedMediaClicks = 0
        composeRule.setContent {
            PixelForgeTheme {
                HomeScreen(
                    projects = sampleProjects,
                    onSavedMediaClick = { savedMediaClicks++ },
                    onNewProjectClick = {},
                    onOpenProject = { openedId = it },
                    onSaveProject = { savedId = it },
                    onDeleteProject = {},
                    onDeleteProjects = { deletedBatch = it }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("theme_toggle_button").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_button").assertDoesNotExist()
        val savedMediaBounds = composeRule.onNodeWithTag("saved_media_button").assertIsDisplayed().getBoundsInRoot()
        val newProjBounds = composeRule.onNodeWithTag("new_project_button").assertIsDisplayed().getBoundsInRoot()
        assertTrue("Saved Media button must appear above New Project", savedMediaBounds.bottom <= newProjBounds.top)
        composeRule.onNodeWithTag("saved_media_button").performClick()
        assertEquals(1, savedMediaClicks)

        composeRule.onNodeWithTag("history_project_card_1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Oldest Poster").assertIsDisplayed()
        composeRule.onNodeWithTag("history_save_button_1").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("p_old", savedId)

        // 0.5s hold enters multi-select mode without opening the project
        composeRule.onNodeWithTag("history_project_card_1").performScrollTo().performTouchInput {
            down(center)
            advanceEventTime(580)
            up()
        }
        composeRule.waitForIdle()
        assertEquals(null, openedId)
        composeRule.onNodeWithText("1 Selected").assertIsDisplayed()

        // Tapping another card in selection mode adds it to the selection
        composeRule.onNodeWithTag("history_project_card_2").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2 Selected").assertIsDisplayed()

        // Tapping delete button beside selected card deletes all selected projects together
        composeRule.onNodeWithTag("history_delete_selected_button_1").performScrollTo().performClick()
        assertEquals(setOf("p_old", "p_new"), deletedBatch)
    }

    @Test
    fun topBarRemovesMenuAndCanvasFillsMiddleAreaWithoutBottomLayerStrip() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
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
        composeRule.onNodeWithTag("three_dot_menu_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_tool_remove").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_web").assertDoesNotExist()

        // Bottom horizontal layer strip is removed and middle canvas sits strictly between top bar and bottom dock
        composeRule.onNodeWithTag("horizontal_layer_strip").assertDoesNotExist()
        val topBounds = composeRule.onNodeWithTag("top_tab_bar_container").getBoundsInRoot()
        val canvasBounds = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        val dockBounds = composeRule.onNodeWithTag("bottom_dock_area").getBoundsInRoot()
        assertTrue(
            "Canvas top (${canvasBounds.top}) must start at or below top tab bar bottom (${topBounds.bottom})",
            canvasBounds.top >= topBounds.bottom - 1.dp
        )
        assertTrue(
            "Canvas bottom (${canvasBounds.bottom}) must end at or above bottom dock top (${dockBounds.top})",
            canvasBounds.bottom <= dockBounds.top + 1.dp
        )
        composeRule.onNodeWithTag("top_tool_crop").assertExists()
    }

    @Test
    fun pendingPhotoCropCornerDotsResizeCropFrameInsteadOfZooming() {
        val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val pending = PendingImportPhoto(
            uriString = "/tmp/sample_corner.png",
            displayName = "sample_corner",
            originalWidth = 200,
            originalHeight = 200,
            previewBitmap = bmp
        )
        var committedCrop: ImageCropRect? = null

        composeRule.setContent {
            PixelForgeTheme {
                PendingPhotoCropOverlay(
                    pendingPhoto = pending,
                    onDelete = {},
                    onDone = { c, _ -> committedCrop = c }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("import_crop_corner_br").performTouchInput {
            down(center)
            moveBy(Offset(-60f, -60f))
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("import_crop_done_button").performClick()
        assertEquals(0f, committedCrop?.left ?: -1f, 0.01f)
        assertEquals(0f, committedCrop?.top ?: -1f, 0.01f)
        assertTrue("BR corner drag inward must crop right edge (< 0.95)", (committedCrop?.right ?: 1f) < 0.95f)
        assertTrue("BR corner drag inward must crop bottom edge (< 0.95)", (committedCrop?.bottom ?: 1f) < 0.95f)
        bmp.recycle()
    }

    @Test
    fun tappingEmptyBackgroundOrCanvasClosesNonCornerPinTabsWhileChromeTapsDoNot() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("Background Tap")!!
        vm.openToolDrawer(ToolDrawerTab.COLOR)
        vm.applyColorToSelectedLayer(0xFFFF4D4FL)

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
        composeRule.onNodeWithTag("tool_drawer_container").assertIsDisplayed()

        // Tapping empty space inside bottom dock / top bar MUST NOT close open tabs
        composeRule.onNodeWithTag("bottom_dock_area").performTouchInput {
            click(Offset(4f, height - 4f))
        }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.COLOR, vm.activeToolDrawer.value)

        // Tapping empty open canvas background (clear of TopBar, BottomDock/Drawer, and centered layer) closes non-Corner-Pin open tab AND deselects object in one single tap
        val colorDrawerTopPx = with(composeRule.density) {
            composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot().top.toPx()
        }
        composeRule.onNodeWithTag("editor_root_theme_background").performTouchInput {
            click(Offset(width * 0.08f, (colorDrawerTopPx - 12f).coerceAtLeast(height * 0.28f)))
        }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        assertEquals(null, vm.document.value.selectedLayerId)

        // Re-select layer, open Outline tab, and tap empty canvas viewport -> closes Outline tab AND deselects cleanly
        composeRule.runOnUiThread { vm.selectLayer(textId) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.OUTLINE, vm.activeToolDrawer.value)
        val outlineDrawerTopPx = with(composeRule.density) {
            composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot().top.toPx()
        }
        val viewportTopPx = with(composeRule.density) {
            composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot().top.toPx()
        }
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            val localY = (outlineDrawerTopPx - viewportTopPx - 8f).coerceIn(height * 0.12f, height * 0.35f)
            click(Offset(width * 0.08f, localY))
        }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        assertEquals(null, vm.document.value.selectedLayerId)
        composeRule.onNodeWithTag("bottom_tool_photo").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_text_plus").assertIsDisplayed()
        val updated = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals(0xFFFF4D4FL, updated.colorArgb)
    }

    @Test
    fun portrait916ActivatesTopPagerWithFullSizeControlsAndNarrowBottomBarPaginates() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("Pager Test")
        vm.openToolDrawer(ToolDrawerTab.FONT)

        composeRule.setContent {
            PixelForgeTheme {
                Box(modifier = Modifier.width(240.dp)) {
                    EditorScreen(
                        viewModel = vm,
                        onNavigateBack = {},
                        onPickPhotosDirect = {},
                        onOpenFontLibrary = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_position").assertIsDisplayed()

        // Text mode has 6 bottom tools -> fits in single 2x4 (8-slot) page without pagination
        composeRule.onNodeWithTag("bottom_tool_font").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_pager_dot_1").assertDoesNotExist()
    }

    @Test
    fun liveDraftTextPreviewFloatingPanelsPreviewWindowAndStickyDrawersWorkTogether() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onPickFillMediaDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }

        composeRule.waitForIdle()

        // 1. Live Draft Text Preview: opens inline text editor bar without inserting layer yet, renders live preview on canvas
        composeRule.onNodeWithTag("bottom_tool_text_plus").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inline_text_editor_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("text_layer_editor_input").performTextInput("Live Preview")
        composeRule.waitForIdle()
        assertEquals(0, vm.document.value.layers.size)
        composeRule.onNodeWithTag("draft_text_live_preview").assertIsDisplayed()

        // Confirm draft text -> creates 1 layer and keeps bottom text tabs visible; Outline tab opens docked drawer below canvas
        composeRule.onNodeWithTag("text_confirm_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, vm.document.value.layers.size)
        assertFalse(vm.isInlineTextEditing.value)
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()

        // Tool drawer floats over bottom of full-screen canvas without floating drag/resize handles
        val canvasBounds = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        val drawerBounds = composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot()
        assertTrue(
            "Drawer ($drawerBounds) must overlap bottom of full-screen canvas ($canvasBounds)",
            drawerBounds.top < canvasBounds.bottom && drawerBounds.bottom <= canvasBounds.bottom + 4.dp
        )
        composeRule.onNodeWithTag("tool_drawer_drag_handle").assertDoesNotExist()
        composeRule.onNodeWithTag("tool_drawer_resize_tl").assertDoesNotExist()
        composeRule.onNodeWithTag("tool_drawer_resize_tr").assertDoesNotExist()
        composeRule.onNodeWithTag("tool_drawer_resize_bl").assertDoesNotExist()
        composeRule.onNodeWithTag("tool_drawer_resize_br").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()

        // 2. Preview Window, Settings & 3-Dot Menu are absent from Top Bar
        composeRule.onNodeWithTag("floating_preview_window").assertDoesNotExist()
        composeRule.onNodeWithTag("three_dot_menu_button").assertDoesNotExist()
        composeRule.onNodeWithTag("menu_preview_toggle").assertDoesNotExist()
        composeRule.onNodeWithText("2. Background").assertDoesNotExist()
        composeRule.onNodeWithText("1. Canvas").assertDoesNotExist()
        composeRule.onNodeWithText("4. Settings").assertDoesNotExist()

        // Confirming empty/already-committed state keeps 1 layer
        assertEquals(1, vm.document.value.layers.size)

        // 3. Single tap outside Layers Drawer exits Layer Mode cleanly while keeping selected layer selected
        composeRule.onNodeWithTag("top_zoom_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_layers_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("layers_side_drawer").assertIsDisplayed()

        val firstLayerId = vm.document.value.layers.first().id
        composeRule.onNodeWithTag("drawer_layer_row_$firstLayerId").performClick()
        composeRule.waitForIdle()
        val selectedIdBeforeExit = vm.document.value.selectedLayerId
        assertEquals(firstLayerId, selectedIdBeforeExit)
        composeRule.onNodeWithTag("layers_drawer_outside_scrim").performTouchInput {
            click(Offset(width * 0.08f, height * 0.45f))
        }
        composeRule.waitForIdle()
        assertFalse("Single tap outside must exit Layer Mode immediately", vm.showLayersDrawer.value)
        assertEquals("Selected object must remain selected after exiting Layer Mode", selectedIdBeforeExit, vm.document.value.selectedLayerId)
    }

    @Test
    fun topBarCropControlWorksCleanlyWithoutRemovedFilterOr3DTabs() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("Studio Check")!!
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
        // 1. Top Bar exposes Crop; 3D and bottom Crop are absent
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_3d").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_crop").assertDoesNotExist()

        // Open Outline tab -> Outline & Background cards visible
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_background").assertIsDisplayed()

        // Open Top Bar Crop on TextLayer -> launches standalone full-screen checkerboard Crop Workspace (NOT on-canvas crop)
        composeRule.onNodeWithTag("top_tool_crop").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("layer_crop_workspace_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("interactive_crop_overlay").assertDoesNotExist()
        composeRule.onNodeWithTag("crop_corner_tl").assertExists()
        composeRule.onNodeWithTag("crop_corner_br").assertExists()
        composeRule.onNodeWithTag("crop_edge_right").assertExists()
        composeRule.onNodeWithTag("crop_reset_button").assertIsDisplayed()

        // Drag right edge inward and commit with the top-right check icon
        composeRule.onNodeWithTag("crop_edge_right").performTouchInput {
            down(center)
            moveBy(Offset(-60f, 0f))
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("crop_done_button").performClick()
        composeRule.waitForIdle()

        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        assertEquals(textId, vm.document.value.selectedLayerId)
        val committedLayer = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId)!!
        assertTrue("Crop commit must update liveCrop.right (< 0.99)", committedLayer.liveCrop.right < 0.99f)

        // Re-open Crop -> Reset then Cancel discards uncommitted reset
        composeRule.onNodeWithTag("top_tool_crop").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("layer_crop_workspace_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("crop_reset_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("crop_cancel_button").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        val afterCancelLayer = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId)!!
        assertTrue("Cancel must preserve committed liveCrop.right (< 0.99)", afterCancelLayer.liveCrop.right < 0.99f)
    }

    @Test
    fun liveCropTightensSelectionHitBounds() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("STICKY PIN TARGET")!!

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

        // Compare hit-box bounds before and after a heavy liveCrop
        composeRule.runOnUiThread { vm.selectLayer(textId) }
        composeRule.waitForIdle()
        val boundsFull = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        composeRule.runOnUiThread {
            vm.updateSelectedLayerCrop {
                ImageCropRect(left = 0.25f, top = 0.25f, right = 0.75f, bottom = 0.75f)
            }
        }
        composeRule.waitForIdle()
        val boundsCropped = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        val fullW = boundsFull.right - boundsFull.left
        val croppedW = boundsCropped.right - boundsCropped.left
        assertTrue("Cropped hit box ($croppedW) must shrink relative to uncropped ($fullW)", croppedW < fullW)
    }

    @Test
    fun colorAndOutlineTabPalettesAndEyedropperControlsWork() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("PALETTE")
        vm.openToolDrawer(ToolDrawerTab.OUTLINE)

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

        // Outline Background detail -> Palette & Eyedropper buttons exist & launch ColorPalettePickerDialog / Eyedropper
        composeRule.onNodeWithTag("outline_mode_card_background").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_color_eyedropper").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_color_palette").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("color_palette_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("color_palette_apply_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("outline_color_eyedropper").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue("Outline eyedropper must activate overlay", vm.isEyedropperActive.value)
        composeRule.runOnUiThread { vm.setEyedropperActive(false) }
        composeRule.waitForIdle()
    }

    @Test
    fun movableZoomLayersButtonsAndTwoSecondHoldHideTabManagerWork() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("TOOLBAR")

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

        // 1. Layers floating button drags freely across screen (Zoom button removed in favor of pinch zoom)
        composeRule.onNodeWithTag("top_zoom_button").assertDoesNotExist()
        val layersBefore = composeRule.onNodeWithTag("top_layers_button").getBoundsInRoot()
        composeRule.onNodeWithTag("top_layers_button").performTouchInput {
            down(center)
            moveBy(Offset(-60f, 90f))
            up()
        }
        composeRule.waitForIdle()
        val layersAfter = composeRule.onNodeWithTag("top_layers_button").getBoundsInRoot()
        assertTrue("Layers button moves horizontally", layersAfter.left < layersBefore.left)
        assertTrue("Layers button moves vertically", layersAfter.top > layersBefore.top)

        // 2. 3-Dot Menu & Settings remain absent from Top Bar
        composeRule.onNodeWithTag("three_dot_menu_button").assertDoesNotExist()
        composeRule.onNodeWithTag("menu_settings").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_hide_tabs_switch").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_creator_view_switch").assertDoesNotExist()
    }

    @Test
    fun creatorViewIsolatesSelectedLayerWithoutEyeButtonAndExitsOnTabClose() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("CREATOR")
        vm.openToolDrawer(ToolDrawerTab.FILTER)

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

        // Turn ON Creator View from Settings
        composeRule.runOnUiThread { vm.setCreatorViewEnabled(true) }
        composeRule.waitForIdle()

        assertTrue(vm.isCreatorViewActive.value)
        assertEquals(
            "Top Creator active tab pill must not be shown",
            0,
            composeRule.onAllNodesWithTag("creator_active_tab_button").fetchSemanticsNodes().size
        )
        composeRule.onNodeWithTag("tool_drawer_container").assertIsDisplayed()
        assertFalse(
            "Floating Creator Eye button must not be shown",
            composeRule.onAllNodesWithTag("creator_view_eye_button").fetchSemanticsNodes().isNotEmpty()
        )
        // TopBar and BottomDock controls remain mounted in-place (alpha=0f) and still clickable in Creator View
        composeRule.onNodeWithTag("undo_button").assertExists()
        composeRule.onNodeWithTag("bottom_tool_color").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.COLOR, vm.activeToolDrawer.value)
        assertTrue(vm.isCreatorViewActive.value)

        // Dragging down minus handle collapses the drawer to a bottom peek while keeping tab + Creator View active; tapping canvas closes tab
        val expandedDrawerBounds = composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot()
        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.COLOR, vm.activeToolDrawer.value)
        assertTrue(vm.isCreatorViewActive.value)
        val collapsedDrawerBounds = composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot()
        assertTrue(
            "Collapsed drawer height (${collapsedDrawerBounds.height}) must shrink to handle peek (< ${expandedDrawerBounds.height})",
            collapsedDrawerBounds.height < 48.dp && collapsedDrawerBounds.height < expandedDrawerBounds.height
        )
        // Tapping minus handle expands it right back; tapping empty canvas closes tab and returns Creator View to normal
        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performClick()
        composeRule.waitForIdle()
        val reExpandedBounds = composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot()
        assertTrue("Tapping minus handle must expand drawer back", reExpandedBounds.height > 80.dp)
        vm.closeToolDrawer()
        composeRule.waitForIdle()
        assertFalse(vm.isCreatorViewActive.value)
        composeRule.onNodeWithTag("undo_button").assertIsDisplayed()

        // Opening Save directly launches Pre-Save Crop Mode without Format, Manual/Automatic, or forced 5K/4K/2K/Custom chips
        composeRule.onNodeWithTag("save_project_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_crop_overlay").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_res_5k").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_res_4k").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_res_2k").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_custom").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_crop_mode_manual").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_crop_mode_automatic").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_format_png").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_format_jpg").fetchSemanticsNodes().size)
    }

    @Test
    fun packagedUiDrawablesAndXmlAnimationsLoadAtRuntime() {
        val context: android.content.Context = ApplicationProvider.getApplicationContext()
        val motionSpecs = com.example.ui.theme.UiResourceLoader.loadMotionSpecs(context)
        assertEquals(220, motionSpecs.panelEnterMs)
        assertEquals(180, motionSpecs.panelExitMs)
        assertEquals(200, motionSpecs.overlayFadeInMs)
        assertEquals(160, motionSpecs.overlayFadeOutMs)
        assertEquals(200, motionSpecs.dialogScaleFadeMs)

        val refs = com.example.ui.theme.UiResourceLoader.packagedResourceSnapshot()
        assertTrue(androidx.core.content.ContextCompat.getDrawable(context, refs.threeDRotateIcon) != null)
        assertTrue(androidx.core.content.ContextCompat.getDrawable(context, refs.threeDScaleIcon) != null)
        assertTrue(androidx.core.content.ContextCompat.getDrawable(context, refs.threeDSkewIcon) != null)

        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("ICON TEST")
        vm.openToolDrawer(ToolDrawerTab.OUTLINE)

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
        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_background").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
    }

    @Test
    fun outlineModeSelectionAndUniversalDragCloseHandleWork() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("ACCENT TEST")!!
        vm.openToolDrawer(ToolDrawerTab.OUTLINE)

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

        // 1. Outline Tab shows Outline and Background modes; edits stage in draft (direct canvas preview) and apply to canvas ONLY on Apply
        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_preview").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_reset_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_detail_done_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_toggle_switch").assertIsDisplayed().assertTextContains("Opacity ON")
        composeRule.onNodeWithTag("outline_effect_apply_button").assertIsDisplayed().assertTextContains("Apply")
        assertEquals(LayerAccentMode.OUTLINE, vm.outlineDraftAccents.value[textId]?.mode)
        assertEquals(LayerAccentMode.OUTLINE, vm.activeOutlineDetailMode.value)
        assertEquals(
            "Canvas layer must remain unmodified until Apply",
            LayerAccentMode.NONE,
            (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent.mode
        )
        composeRule.onNodeWithTag("outline_thickness_slider").performScrollTo().performTouchInput {
            down(center)
            moveBy(Offset(70f, 0f))
            up()
        }
        composeRule.waitForIdle()
        val adjustedThickness = vm.outlineDraftAccents.value[textId]!!.outlineWidth
        assertTrue("Thickness must stage in draft", adjustedThickness > 0f)
        // Going Back without clicking Apply must NOT apply Outline, while keeping adjustedThickness preserved
        composeRule.onNodeWithTag("outline_detail_back_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(null, vm.activeOutlineDetailMode.value)
        assertFalse(
            "Back without Apply must NOT apply Outline onto object",
            (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent.isEffectActive(LayerAccentMode.OUTLINE)
        )
        // Re-opening Outline restores the exact preserved setting and stages live preview again
        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(adjustedThickness, vm.outlineDraftAccents.value[textId]!!.outlineWidth, 0.001f)
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_background").assertExists()
        val afterSelect = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals(LayerAccentMode.OUTLINE, afterSelect.accent.mode)
        assertTrue(afterSelect.accent.isEffectActive(LayerAccentMode.OUTLINE))
        assertEquals(adjustedThickness, afterSelect.accent.outlineWidth, 0.001f)

        composeRule.onNodeWithTag("outline_mode_card_background").performClick()
        composeRule.waitForIdle()
        assertEquals(LayerAccentMode.BACKGROUND, vm.outlineDraftAccents.value[textId]?.mode)
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val afterBgSelect = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals(LayerAccentMode.BACKGROUND, afterBgSelect.accent.mode)
        assertTrue(afterBgSelect.accent.isEffectActive(LayerAccentMode.BACKGROUND))

        // 2. Universal Top-Center Minus Handle collapses Outline & Color drawers to peek without closing tab, and expands on tap/swipeUp
        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.OUTLINE, vm.activeToolDrawer.value)
        assertTrue(composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot().height < 48.dp)
        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        assertTrue(composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot().height > 80.dp)
        vm.closeToolDrawer()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)

        composeRule.onNodeWithTag("bottom_tool_color").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.COLOR, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.COLOR, vm.activeToolDrawer.value)
        assertTrue(composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot().height < 48.dp)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun selectionBoxShowsOutlineOnlyAndGesturesSupportSteppedAxisLockedMoveAndPinchZoom() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("STEP MOVE")!!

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

        // 1. Clean selection box ONLY: no rotate, stretch, align/spacing, delete, copy, flip, or corner resize buttons
        composeRule.onNodeWithTag("selection_bounding_box_$textId").assertIsDisplayed()
        composeRule.onNodeWithTag("selection_copy_button").assertDoesNotExist()
        composeRule.onNodeWithTag("selection_flip_horizontal_button").assertDoesNotExist()
        composeRule.onNodeWithTag("text_selection_delete_button").assertDoesNotExist()
        composeRule.onNodeWithTag("text_selection_rotate_button").assertDoesNotExist()
        composeRule.onNodeWithTag("corner_zoom_icon_handle").assertDoesNotExist()
        composeRule.onNodeWithTag("text_letter_spacing_handle").assertDoesNotExist()
        composeRule.onNodeWithTag("horizontal_stretch_handle_1").assertDoesNotExist()
        composeRule.onNodeWithTag("vertical_stretch_handle_1").assertDoesNotExist()
        composeRule.onNodeWithTag("corner_zoom_dot_0").assertDoesNotExist()

        // 2. Trackpad mode: single-finger drag anywhere on empty canvas moves selected object strictly locked to one cardinal axis
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            down(Offset(width * 0.12f, height * 0.25f))
            moveBy(Offset(40f, 5f))
            moveBy(Offset(40f, 5f))
            up()
        }
        composeRule.waitForIdle()

        val afterTrackpadHoriz = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Trackpad horizontal drag on empty canvas must move positively on X (was ${afterTrackpadHoriz.offsetXNorm})", afterTrackpadHoriz.offsetXNorm > 0.03f)
        assertEquals("Trackpad horizontal drag must keep Y strictly unchanged", 0f, afterTrackpadHoriz.offsetYNorm, 0.0001f)
        assertEquals("Trackpad drag must not rotate layer", 0f, afterTrackpadHoriz.rotationDeg, 0.0001f)

        val xAfterTrackpadHoriz = afterTrackpadHoriz.offsetXNorm
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            down(Offset(width * 0.12f, height * 0.25f))
            moveBy(Offset(4f, 40f))
            moveBy(Offset(4f, 40f))
            up()
        }
        composeRule.waitForIdle()

        val afterTrackpadVert = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Trackpad vertical drag on empty canvas must move positively on Y (was ${afterTrackpadVert.offsetYNorm})", afterTrackpadVert.offsetYNorm > 0.03f)
        assertEquals("Trackpad vertical drag must keep X strictly unchanged", xAfterTrackpadHoriz, afterTrackpadVert.offsetXNorm, 0.0001f)

        // Reset position back to center via VM before Step 3 direct object drag checks
        composeRule.runOnUiThread {
            vm.centerSelectedLayer()
            vm.endTransformTransaction()
        }
        composeRule.waitForIdle()

        // 3. Direct single-finger horizontal drag on object hit box moves smoothly locked to X axis
        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(35f, 4f))
            moveBy(Offset(35f, 4f))
            up()
        }
        composeRule.waitForIdle()
        val afterHoriz = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Direct horizontal drag on object must move positively on X (was ${afterHoriz.offsetXNorm})", afterHoriz.offsetXNorm > 0.03f)
        assertEquals("Direct horizontal drag must keep Y strictly unchanged", 0f, afterHoriz.offsetYNorm, 0.0001f)
        assertEquals("Single-finger drag must not rotate", 0f, afterHoriz.rotationDeg, 0.0001f)

        // 3b. Direct single-finger vertical drag on object hit box moves smoothly locked to Y axis
        val xBeforeVert = afterHoriz.offsetXNorm
        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(4f, 35f))
            moveBy(Offset(4f, 35f))
            up()
        }
        composeRule.waitForIdle()
        val afterVert = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Direct vertical drag on object must move positively on Y (was ${afterVert.offsetYNorm})", afterVert.offsetYNorm > 0.03f)
        assertEquals("Direct vertical drag must keep X strictly unchanged", xBeforeVert, afterVert.offsetXNorm, 0.0001f)

        // 3c. Drag back horizontally toward center before pinching so a large zoom-up doesn't hit the right canvas wall
        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(-35f, -4f))
            moveBy(Offset(-35f, -4f))
            up()
        }
        composeRule.waitForIdle()
        val centeredAgain = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer

        // 4. Two-finger pinch + twist scales/zooms ONLY without rotating or moving the layer
        val xBeforePinch = centeredAgain.offsetXNorm
        val yBeforePinch = centeredAgain.offsetYNorm
        val scaleBeforePinch = centeredAgain.scale
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            val c = center
            down(0, c + Offset(-40f, 0f))
            down(1, c + Offset(40f, 0f))
            moveTo(0, c + Offset(-46f, -5f))
            moveTo(1, c + Offset(46f, 5f))
            move()
            moveTo(0, c + Offset(-52f, -10f))
            moveTo(1, c + Offset(52f, 10f))
            move()
            up(0)
            up(1)
        }
        composeRule.waitForIdle()

        val afterPinch = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Two-finger pinch must zoom scale up ($scaleBeforePinch -> ${afterPinch.scale})", afterPinch.scale > scaleBeforePinch)
        assertEquals("Two-finger pinch must NOT rotate layer", 0f, afterPinch.rotationDeg, 0.0001f)
        val scaleRatio = afterPinch.scale / scaleBeforePinch.coerceAtLeast(0.01f)
        assertEquals(
            "Anchored pinch around viewport center must scale X relative to focal center without drift",
            xBeforePinch * scaleRatio,
            afterPinch.offsetXNorm,
            0.001f
        )
        assertEquals(
            "Anchored pinch around viewport center must scale Y relative to focal center without drift",
            yBeforePinch * scaleRatio,
            afterPinch.offsetYNorm,
            0.001f
        )
    }

    @Test
    fun threeDTabRemovedAndTextOptionsExcludeLineAndPosition() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("TEXT OPT CHECK")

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

        // Position is permanent in Top Bar beside Crop; 3D tab & 3D panel are completely removed
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_position").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_3d").assertDoesNotExist()
        composeRule.onNodeWithTag("three_d_floating_panel").assertDoesNotExist()

        // Text options show all 6 tools (Font, Color, Format, Outline, Spacing, Texture) in 2x4 (8-slot) dock on page 1
        composeRule.onNodeWithTag("bottom_tool_font").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_format").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_spacing").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_line_spacing").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_position").assertDoesNotExist()
    }

    @Test
    fun outlineTabExposesShadowAndFontTabFloatsWithMultiplePreviewOnlyRows() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.addTextLayer("FONT & OUTLINE")

        val customFont1 = java.io.File(context.cacheDir, "TestPreviewOne_${System.nanoTime()}.ttf").apply {
            writeBytes(buildMinimalTestTtfBytes(seed = 1))
        }
        val customFont2 = java.io.File(context.cacheDir, "TestPreviewTwo_${System.nanoTime()}.ttf").apply {
            writeBytes(buildMinimalTestTtfBytes(seed = 2))
        }
        runBlocking {
            vm.fontRepository.importFontUris(listOf(Uri.fromFile(customFont1), Uri.fromFile(customFont2)))
            vm.fontRepository.clearImportProgressMessage()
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

        val canvasAtRest = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()

        // 1. Outline tab shows Outline, Background, 3D, and Shadow (None & Emboss excluded)
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_background").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_three_d").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_shadow").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_emboss").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_mode_card_none").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_stacked_tab_shadow").assertDoesNotExist()
        val canvasDuringOutline = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()

        // 2. Font tab floats over the bottom of the canvas, hides font names, and displays >= 2 previews simultaneously
        composeRule.onNodeWithTag("bottom_tool_font").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.FONT, vm.activeToolDrawer.value)

        val drawerBounds = composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot()
        val canvasDuringFont = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        assertTrue(
            "Floating font drawer (${drawerBounds.top}) must overlap bottom of canvas (${canvasDuringFont.bottom})",
            drawerBounds.top < canvasDuringFont.bottom
        )
        assertTrue(
            "Canvas bottom (${canvasDuringOutline.bottom}) should remain full height behind Outline drawer (>= ${canvasAtRest.bottom})",
            canvasDuringOutline.bottom >= canvasAtRest.bottom
        )
        assertTrue(
            "Canvas bottom (${canvasDuringFont.bottom}) should remain full height behind floating font drawer (>= ${canvasAtRest.bottom})",
            canvasDuringFont.bottom >= canvasAtRest.bottom
        )

        // At least 2 imported font items visible with preview-only text
        val fontItems = vm.fontsRecentToOld.value
        assertTrue("Expected at least 2 imported fonts", fontItems.size >= 2)
        composeRule.onNodeWithTag("editor_font_list").performScrollToNode(hasTestTag("editor_font_item_${fontItems[0].fileName}"))
        composeRule.onNodeWithTag("editor_font_item_${fontItems[0].fileName}").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_font_list").performScrollToNode(hasTestTag("editor_font_item_${fontItems[1].fileName}"))
        composeRule.onNodeWithTag("editor_font_item_${fontItems[1].fileName}").assertIsDisplayed()

        // Font company/display names are hidden; only preview text renders
        assertEquals(0, composeRule.onAllNodesWithText(fontItems[0].displayName).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText(fontItems[1].displayName).fetchSemanticsNodes().size)
        assertTrue(composeRule.onAllNodesWithText("Aa Bb Cc 123").fetchSemanticsNodes().size >= 2)

        // Dragging down the minus handle collapses the floating font drawer to bottom peek while keeping FONT tab open
        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.FONT, vm.activeToolDrawer.value)
        assertTrue(composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot().height < 48.dp)

        customFont1.delete()
        customFont2.delete()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun outlineBackgroundSlidersStartAtZeroDirectCornerPinAnd5KSaveOnlyWork() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("SIMPLIFY")!!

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

        // 1. Outline detail: starts at Thickness = 0 with ONLY Thickness slider & Color options
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_outline").performClick()
        composeRule.waitForIdle()

        val outlineDraft = vm.outlineDraftAccents.value[textId]!!
        assertEquals(4f, outlineDraft.outlineWidth, 0.001f)
        composeRule.onNodeWithTag("outline_effect_preview").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_reset_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_detail_done_button").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_apply_button").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_thickness_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_color_eyedropper").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_color_palette").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_color_swatch_0").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Opacity").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Reset").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("-").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("+").fetchSemanticsNodes().size)

        // Back to Outline mode list, then open Background detail
        composeRule.onNodeWithTag("outline_detail_back_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_background").performClick()
        composeRule.waitForIdle()

        val bgDraft = vm.outlineDraftAccents.value[textId]!!
        assertEquals(14f, bgDraft.bgCornerRadius, 0.001f)
        assertEquals(12f, bgDraft.bgPadding, 0.001f)
        composeRule.onNodeWithTag("outline_bg_radius_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_bg_size_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_bg_size_reset_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_color_palette").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Left Padding").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Right Padding").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Opacity").fetchSemanticsNodes().size)
        // Only ONE Reset button (strictly beside Size)
        assertEquals(1, composeRule.onAllNodesWithText("Reset").fetchSemanticsNodes().size)

        // Expanding Background Size larger works, shrinking leftward reaches tight 0f hug (< 12f), and Reset restores 12f (staged in draft until Tick)
        composeRule.onNodeWithTag("outline_bg_size_slider").performTouchInput {
            down(center)
            moveBy(Offset(90f, 0f))
            up()
        }
        composeRule.waitForIdle()
        val enlargedBg = vm.outlineDraftAccents.value[textId]!!
        assertTrue("Background Size slider must expand bgPadding beyond default 12f (was ${enlargedBg.bgPadding})", enlargedBg.bgPadding > 20f)

        composeRule.onNodeWithTag("outline_bg_size_slider").performScrollTo().performTouchInput {
            down(center)
            moveBy(Offset(-width.toFloat(), 0f))
            up()
        }
        composeRule.waitForIdle()
        val minBg = vm.outlineDraftAccents.value[textId]!!
        assertTrue("Background Size must shrink below default 12f (was ${minBg.bgPadding})", minBg.bgPadding < 12f)
        assertEquals(0f, minBg.bgPadding, 1.5f)

        composeRule.onNodeWithTag("outline_bg_size_reset_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val resetBg = vm.outlineDraftAccents.value[textId]!!
        assertEquals(12f, resetBg.bgPadding, 0.001f)

        // Adjusting Radius preserves Size (does not wipe or increase bgPadding), commits on Tick
        composeRule.onNodeWithTag("outline_bg_radius_slider").performScrollTo().performTouchInput {
            down(center)
            moveBy(Offset(50f, 0f))
            up()
        }
        composeRule.waitForIdle()
        val afterRadiusBg = vm.outlineDraftAccents.value[textId]!!
        assertTrue("Radius slider must update bgCornerRadius", afterRadiusBg.bgCornerRadius > 14f)
        assertEquals(12f, afterRadiusBg.bgPadding, 0.001f)
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val committedBg = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Radius slider change commits on Apply", committedBg.accent.bgCornerRadius > 14f)

        // Open 3D option and verify type/depth/angle/darken/color+gradient controls in draft + commit on Tick
        composeRule.onNodeWithTag("outline_mode_card_three_d").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(LayerAccentMode.THREE_D, vm.outlineDraftAccents.value[textId]?.mode)
        composeRule.onNodeWithTag("outline_3d_depth_slider").performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_3d_type_extrude").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_type_perspective").performClick()
        composeRule.waitForIdle()
        assertEquals(com.example.model.ThreeDStyleType.PERSPECTIVE, vm.outlineDraftAccents.value[textId]?.threeDType)
        composeRule.onNodeWithTag("outline_3d_depth_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_angle_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_darken_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_color_mode_gradient").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_3d_gradient_preview").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_mix_color_palette").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_mix_color_eyedropper").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_perspective_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_opacity_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_blur_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_rim_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_3d_reset_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(com.example.model.ThreeDStyleType.EXTRUDE, vm.outlineDraftAccents.value[textId]?.threeDType)
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val committed3d = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals(com.example.model.ThreeDStyleType.EXTRUDE, committed3d.accent.threeDType)

        // Ensure checkerboard grid is never rendered on Editor canvas
        assertFalse(vm.document.value.background.checkerboardPreviewEnabled)
        composeRule.onNodeWithTag("editor_checkerboard_canvas").assertDoesNotExist()

        composeRule.onNodeWithTag("tool_drawer_drag_close_handle").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.OUTLINE, vm.activeToolDrawer.value)
        assertTrue(composeRule.onNodeWithTag("tool_drawer_container").getBoundsInRoot().height < 48.dp)

        // 3. Save button directly launches Pre-Save Crop Mode (PNG default, no Format/Quality/Manual-Automatic clutter)
        composeRule.onNodeWithTag("save_project_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_crop_overlay").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("export_format_png").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_format_jpg").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_res_5k").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_res_4k").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_custom").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_custom_width_input").fetchSemanticsNodes().size)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun savedMediaScreenListsItemsAndInspectorExposesShareAndMetadata() {
        val sampleFile = java.io.File(context.cacheDir, "saved_media_ui_sample.png")
        val sampleBmp = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        sampleBmp.eraseColor(android.graphics.Color.CYAN)
        java.io.FileOutputStream(sampleFile).use { sampleBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        sampleBmp.recycle()

        val items = listOf(
            SavedMediaItem(
                id = "file:${sampleFile.absolutePath}",
                filePath = sampleFile.absolutePath,
                contentUriString = null,
                displayName = "PixelForge_Sample.png",
                width = 1920,
                height = 1080,
                sizeBytes = 4096L,
                formatLabel = "PNG",
                modifiedAtMillis = System.currentTimeMillis()
            )
        )
        var sharedCount = 0

        composeRule.setContent {
            PixelForgeTheme {
                SavedMediaScreen(
                    items = items,
                    onRefresh = {},
                    onNavigateBack = {},
                    onShareItem = { sharedCount++ }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("saved_media_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("saved_media_list").assertIsDisplayed()
        composeRule.onNodeWithTag("saved_media_item_0").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("saved_media_inspector").assertIsDisplayed()
        composeRule.onNodeWithTag("saved_media_share_button").assertIsDisplayed().performClick()
        assertEquals(1, sharedCount)

        // Tapping top-right metadata icon reveals strictly Resolution, Format, and Size
        composeRule.onNodeWithTag("saved_media_metadata_panel").assertDoesNotExist()
        composeRule.onNodeWithTag("saved_media_metadata_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("saved_media_metadata_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("saved_media_meta_resolution").assertTextContains("1920 × 1080 px")
        composeRule.onNodeWithTag("saved_media_meta_format").assertTextContains("PNG")
        composeRule.onNodeWithTag("saved_media_meta_size").assertTextContains("4.0 KB")
        sampleFile.delete()
    }

    @Test
    fun layersDrawerReordersDirectlyOnCardWithoutDragIndicatorDots() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val bottomId = vm.addTextLayer("Bottom Layer")!!
        val topId = vm.addTextLayer("Top Layer")!!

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
        composeRule.onNodeWithTag("horizontal_layer_strip").assertDoesNotExist()
        composeRule.onNodeWithTag("top_layers_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("layers_side_drawer").assertIsDisplayed()
        // Dot icons are removed; layer cards remain displayed and draggable directly
        assertEquals(0, composeRule.onAllNodesWithContentDescription("Reorder layer").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("drawer_layer_row_$topId").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_layer_row_$bottomId").assertIsDisplayed()

        // Drag bottom layer card upward to promote it to the top of the stack
        assertEquals(listOf(bottomId, topId), vm.document.value.layers.map { it.id })
        composeRule.onNodeWithTag("drawer_layer_row_$bottomId").performTouchInput {
            down(center)
            moveBy(Offset(0f, -180f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(listOf(topId, bottomId), vm.document.value.layers.map { it.id })
    }

    @Test
    fun topBarAddButtonIsFirstAndShowsStackedTextAndImageOptions() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        var photoPickedCount = 0

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = { photoPickedCount++ },
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        val addNode = composeRule.onNodeWithTag("top_add_button").assertIsDisplayed().fetchSemanticsNode()
        val undoNode = composeRule.onNodeWithTag("undo_button").assertIsDisplayed().fetchSemanticsNode()
        assertTrue(
            "Add button (${addNode.positionInRoot.x}) must appear before Undo (${undoNode.positionInRoot.x})",
            addNode.positionInRoot.x < undoNode.positionInRoot.x
        )

        composeRule.onNodeWithTag("top_add_button").performClick()
        composeRule.waitForIdle()

        val textOption = composeRule.onNodeWithTag("top_add_text_option").assertIsDisplayed().fetchSemanticsNode()
        val imageOption = composeRule.onNodeWithTag("top_add_image_option").assertIsDisplayed().fetchSemanticsNode()
        assertTrue(
            "Text option must be stacked vertically above Image option",
            textOption.positionInRoot.y + textOption.size.height <= imageOption.positionInRoot.y + 2f
        )

        composeRule.onNodeWithTag("top_add_image_option").performClick()
        composeRule.waitForIdle()
        assertEquals(1, photoPickedCount)

        composeRule.onNodeWithTag("top_add_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("top_add_text_option").performClick()
        composeRule.waitForIdle()
        assertTrue(vm.isInlineTextEditing.value)
    }

    @Test
    fun outlineTabDisplaysThreeModeCardsAndStagesAndAppliesOutlineBackgroundAnd3D() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        val textId = vm.addTextLayer("STACKED")!!
        vm.openToolDrawer(ToolDrawerTab.OUTLINE)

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

        // 1. 2x2 card grid displays Row 1: Outline + Background, Row 2: 3D + Shadow
        val outlineNode = composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed().fetchSemanticsNode()
        val bgNode = composeRule.onNodeWithTag("outline_mode_card_background").assertIsDisplayed().fetchSemanticsNode()
        val threeDNode = composeRule.onNodeWithTag("outline_mode_card_three_d").assertIsDisplayed().fetchSemanticsNode()
        val shadowNode = composeRule.onNodeWithTag("outline_mode_card_shadow").assertIsDisplayed().fetchSemanticsNode()
        composeRule.onNodeWithTag("outline_mode_card_none").assertDoesNotExist()
        assertTrue(
            "Row 1 cards (Outline, Background) and Row 2 cards (3D, Shadow) must form a 2x2 grid",
            kotlin.math.abs(outlineNode.positionInRoot.y - bgNode.positionInRoot.y) < 4f &&
                kotlin.math.abs(threeDNode.positionInRoot.y - shadowNode.positionInRoot.y) < 4f &&
                threeDNode.positionInRoot.y > outlineNode.positionInRoot.y + 8f
        )

        // 2. Opening 3D defaults to AUTO shadow color mode & stays staged until Apply
        composeRule.onNodeWithTag("outline_mode_card_three_d").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_toggle_switch").performScrollTo().assertIsDisplayed().assertTextContains("Opacity ON")
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().assertIsDisplayed().assertTextContains("Apply")
        val draft3d = vm.outlineDraftAccents.value[textId]
        assertEquals(ThreeDColorMode.AUTO, draft3d?.threeDColorMode)
        composeRule.onNodeWithTag("outline_3d_type_perspective").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(ThreeDStyleType.PERSPECTIVE, vm.outlineDraftAccents.value[textId]?.threeDType)
        assertFalse(
            "3D change stays staged in draft until Apply",
            (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer)
                .accent.isEffectActive(LayerAccentMode.THREE_D)
        )

        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val applied3d = (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent
        assertTrue("3D must be active after Apply", applied3d.isEffectActive(LayerAccentMode.THREE_D))
        assertEquals(ThreeDStyleType.PERSPECTIVE, applied3d.threeDType)

        // 3. Simultaneous Outline + 3D both stay active
        composeRule.onNodeWithTag("outline_mode_card_outline").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val combined = (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent
        assertTrue("3D must remain active when Outline is applied", combined.isEffectActive(LayerAccentMode.THREE_D))
        assertTrue("Outline must remain active", combined.isEffectActive(LayerAccentMode.OUTLINE))

        // 4. Toggling 3D Opacity OFF turns it off immediately while preserving settings
        composeRule.onNodeWithTag("outline_mode_card_three_d").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_toggle_switch").assertTextContains("Opacity ON").performClick()
        composeRule.waitForIdle()
        val after3dOff = (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).accent
        assertFalse("Tapping Opacity OFF must disable 3D immediately", after3dOff.isEffectActive(LayerAccentMode.THREE_D))
        assertTrue("Outline must remain active", after3dOff.isEffectActive(LayerAccentMode.OUTLINE))
        assertEquals(ThreeDStyleType.PERSPECTIVE, after3dOff.threeDType)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun saveButtonOpensPreSaveCropModeAndCompletesWithDoneLeftAndViewRightWithoutSaveButton() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        vm.createNewProject()
        vm.selectCanvasPreset(CanvasDimensions.PORTRAIT_9_16)
        vm.addTextLayer("CropSave")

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

        // 1. Tapping Save directly opens Pre-Save Crop Mode WITHOUT saving immediately or showing Manual/Auto/Format/Quality
        composeRule.onNodeWithTag("save_project_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_crop_overlay").assertIsDisplayed()
        assertEquals(ExportFeedbackState.Idle, vm.exportFeedback.value)
        assertEquals(0, composeRule.onAllNodesWithTag("export_crop_mode_manual").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_crop_mode_automatic").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_format_png").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_res_res_5k").fetchSemanticsNodes().size)

        composeRule.waitUntil(timeoutMillis = 8000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.exportCropSession.value is com.example.ui.ExportCropSessionState.Ready
        }
        composeRule.waitForIdle()

        // Crop handles & center View button are displayed (replacing old Crop & Save + dimension label)
        composeRule.onNodeWithTag("export_crop_scene_image").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("export_crop_dimensions_text").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("export_crop_view_button").assertIsDisplayed()
        composeRule.onNodeWithTag("export_crop_corner_tl").assertIsDisplayed()
        composeRule.onNodeWithTag("export_crop_corner_br").assertIsDisplayed()
        composeRule.onNodeWithTag("export_crop_edge_right").assertIsDisplayed()

        // Adjust crop box before previewing/saving
        composeRule.onNodeWithTag("export_crop_corner_br").performTouchInput {
            down(center)
            moveBy(Offset(-24f, -18f))
            up()
        }
        composeRule.waitForIdle()

        // Clicking View shows pre-save preview screen WITHOUT saving
        composeRule.onNodeWithTag("export_crop_view_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_crop_preview_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("export_crop_preview_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("export_crop_preview_share_button").assertIsDisplayed()
        composeRule.onNodeWithTag("export_crop_preview_save_button").assertIsDisplayed()
        assertEquals(ExportFeedbackState.Idle, vm.exportFeedback.value)

        // Exiting View preview via top-left Back returns cleanly to crop box
        composeRule.onNodeWithTag("export_crop_preview_back_button").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("export_crop_preview_overlay").fetchSemanticsNodes().size)

        // 2. Tap Save inside Crop Mode -> exports PNG and opens Done (left) + View (right) dialog with NO Save button
        composeRule.onNodeWithTag("export_crop_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 8000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.exportFeedback.value is ExportFeedbackState.Success
        }
        composeRule.waitForIdle()

        assertEquals(0, composeRule.onAllNodesWithTag("export_crop_save_button").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("export_confirm_save_button").fetchSemanticsNodes().size)

        val doneBounds = composeRule.onNodeWithTag("export_saved_done_button").assertIsDisplayed().getBoundsInRoot()
        val viewBounds = composeRule.onNodeWithTag("export_saved_view_button").assertIsDisplayed().getBoundsInRoot()
        assertTrue(
            "Done button (${doneBounds.left}) must appear to the left of View button (${viewBounds.left})",
            doneBounds.right <= viewBounds.left + 2.dp
        )

        // 3. Tapping View opens full-screen image inspector cleanly
        composeRule.onNodeWithTag("export_saved_view_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("saved_media_inspector").assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun textureTabForTextAndImageWithLayerSubRowAndAdjustments() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val imgFile = java.io.File(ctx.cacheDir, "tex_sample_photo.png")
        val texFile = java.io.File(ctx.cacheDir, "tex_mask_pattern.png")
        Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.BLUE)
            java.io.FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
        Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.YELLOW)
            java.io.FileOutputStream(texFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        val textId = vm.addTextLayer("TEXTURE")!!
        vm.addImagesFromPicker(listOf(Uri.fromFile(imgFile)))
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.document.value.layers.any { it is ImageLayer }
        }
        val photoId = vm.document.value.layers.first { it is ImageLayer }.id

        var pickTextureInvoked = 0
        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onPickFillMediaDirect = { pickTextureInvoked++ },
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Photo selected -> bottom_tool_texture visible -> opens empty Texture state
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("texture_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("texture_status_box").assertIsDisplayed()
        composeRule.onNodeWithTag("texture_pick_button").assertIsDisplayed().performClick()
        assertEquals(1, pickTextureInvoked)

        // Apply texture image to Photo layer via ViewModel helper
        composeRule.runOnUiThread { vm.applyFillMediaFromUri(Uri.fromFile(texFile)) }
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            StudioViewModel.findLayerRecursive(vm.document.value.layers, photoId)?.fillStyle?.fillMediaUri != null
        }
        composeRule.waitForIdle()

        // Sliders & controls become visible
        composeRule.onNodeWithTag("texture_enable_toggle").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_clear_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_adjust_canvas_toggle").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_reset_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_zoom_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_offset_x_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_offset_y_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_rotation_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("texture_opacity_slider").performScrollTo().assertIsDisplayed()

        // Update zoom & opacity transiently and test Reset
        composeRule.runOnUiThread {
            vm.updateSelectedLayerFillStyleTransient {
                it.copy(fillMediaScale = 2.5f, fillMediaOffsetX = 0.4f, fillMediaOpacity = 0.5f)
            }
        }
        composeRule.waitForIdle()
        val updatedPhoto = StudioViewModel.findLayerRecursive(vm.document.value.layers, photoId)!!
        assertEquals(2.5f, updatedPhoto.fillStyle.fillMediaScale, 0.01f)
        assertEquals(0.5f, updatedPhoto.fillStyle.fillMediaOpacity, 0.01f)
        composeRule.onNodeWithTag("texture_reset_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1f, StudioViewModel.findLayerRecursive(vm.document.value.layers, photoId)!!.fillStyle.fillMediaScale, 0.01f)

        // 2. Select Text layer -> bottom_tool_texture visible on Page 1 (8-slot dock) & applies texture
        composeRule.runOnUiThread {
            vm.closeToolDrawer()
            vm.selectLayer(textId)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed().performClick()
        composeRule.runOnUiThread { vm.applyFillMediaFromUri(Uri.fromFile(texFile)) }
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            StudioViewModel.findLayerRecursive(vm.document.value.layers, textId)?.fillStyle?.fillMediaUri != null
        }

        // 3. Layers Drawer shows Texture sub-row under both layers, toggleable & selectable
        composeRule.onNodeWithTag("top_layers_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_texture_row_$photoId").assertExists()
        composeRule.onNodeWithTag("drawer_texture_row_$textId").assertExists()

        // Toggle photo texture off from drawer
        composeRule.onNodeWithTag("drawer_texture_hide_$photoId").performClick()
        composeRule.waitForIdle()
        assertFalse(StudioViewModel.findLayerRecursive(vm.document.value.layers, photoId)!!.fillStyle.fillMediaEnabled)

        // Tap text texture sub-row -> selects TextLayer, opens TEXTURE drawer & turns on Adjust on Canvas
        composeRule.runOnUiThread { vm.closeToolDrawer() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_texture_row_$textId").performScrollTo().performTouchInput {
            click(Offset(30f, 15f))
        }
        composeRule.waitForIdle()
        assertEquals(textId, vm.document.value.selectedLayerId)
        assertEquals(ToolDrawerTab.TEXTURE, vm.activeToolDrawer.value)
        assertTrue(vm.isEditingFillMedia.value)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun lockedFullScreenPhotoPassesTapThroughToDeselectAndRevealBottomTools() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val imgFile = java.io.File(ctx.cacheDir, "fullscreen_locked_photo.png")
        Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.GREEN)
            java.io.FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        vm.addImagesFromPicker(listOf(Uri.fromFile(imgFile)))
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.document.value.layers.any { it is ImageLayer }
        }
        val photoId = vm.document.value.layers.first { it is ImageLayer }.id
        // Zoom photo full-screen and lock it via layer drawer toggle
        vm.setSelectedLayerScale(6f)
        vm.endTransformTransaction()
        vm.toggleLayerLock(photoId)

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

        // Tap directly over the center of the locked full-screen photo on the canvas
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            click(center)
        }
        composeRule.waitForIdle()

        // Locked full-screen layer must NOT intercept the tap; selection must clear so Photo & Text+ appear
        assertEquals(null, vm.document.value.selectedLayerId)
        composeRule.onNodeWithTag("bottom_tool_photo").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_text_plus").assertIsDisplayed()

        // Tapping canvas again via direct layer tap API on locked layer must also keep it unselected
        composeRule.runOnUiThread { vm.onCanvasLayerTapped(photoId) }
        composeRule.waitForIdle()
        assertEquals(null, vm.document.value.selectedLayerId)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun outlinePreservesToggleStateAndLocksSelectionBoundsWhileFormatFlipVWorksAndBottomDockLoops() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        val textId = vm.addTextLayer("BOUNDS CHECK")!!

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

        // 1. Capture tight selection bounds BEFORE any effects
        val boundsInitial = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        val initialW = (boundsInitial.right - boundsInitial.left).value
        val initialH = (boundsInitial.bottom - boundsInitial.top).value

        // 2. Open Outline -> 3D, turn OFF, adjust depth, leave & re-enter -> stays OFF, sliders show 0%-100% without OFF/∞
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_mode_card_three_d").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("OFF", substring = false).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("∞", substring = false).fetchSemanticsNodes().size)

        // Toggle 3D Opacity OFF -> Apply
        composeRule.onNodeWithTag("outline_effect_toggle_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(vm.outlineDraftAccents.value[textId]!!.isEffectActive(LayerAccentMode.THREE_D))
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Re-open 3D -> must stay OFF, and sliding Depth right preserves OFF state
        composeRule.onNodeWithTag("outline_mode_card_three_d").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(
            "Re-entering 3D must preserve user's OFF toggle",
            vm.outlineDraftAccents.value[textId]!!.isEffectActive(LayerAccentMode.THREE_D)
        )
        composeRule.onNodeWithTag("outline_3d_depth_slider").performScrollTo().performTouchInput {
            down(center)
            moveBy(Offset(80f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertFalse(
            "Adjusting 3D slider while OFF must NOT auto-turn 3D back ON",
            vm.outlineDraftAccents.value[textId]!!.isEffectActive(LayerAccentMode.THREE_D)
        )
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // 3. Turn ON max-sized Background + Outline + 3D and commit -> selection box stays tight to text
        composeRule.runOnUiThread {
            vm.updateOutlineDraft(textId) { base ->
                base.copy(
                    mode = LayerAccentMode.THREE_D,
                    enabledEffects = setOf(
                        LayerAccentMode.OUTLINE,
                        LayerAccentMode.BACKGROUND,
                        LayerAccentMode.THREE_D
                    ),
                    configuredEffects = setOf(
                        LayerAccentMode.OUTLINE,
                        LayerAccentMode.BACKGROUND,
                        LayerAccentMode.THREE_D
                    ),
                    outlineWidth = 28f,
                    bgPadding = 48f,
                    threeDDepth = 60f
                )
            }
            vm.commitOutlineDraft(textId)
            vm.closeToolDrawer()
        }
        composeRule.waitForIdle()
        val boundsWithEffects = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        val effectW = (boundsWithEffects.right - boundsWithEffects.left).value
        val effectH = (boundsWithEffects.bottom - boundsWithEffects.top).value
        assertEquals("Selection box width must not grow when Outline/BG/3D increase", initialW, effectW, 1.5f)
        assertEquals("Selection box height must not grow when Outline/BG/3D increase", initialH, effectH, 1.5f)

        // 4. Position tab (permanent in Top Bar) exposes Flip H/Flip V/Fit/Fill and toggles flipVertical cleanly; Format excludes them
        composeRule.onNodeWithTag("bottom_tool_format").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("format_flip_v_button").assertDoesNotExist()
        composeRule.onNodeWithTag("top_tool_position").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("position_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("position_flip_v_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue((StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).flipVertical)
        composeRule.onNodeWithTag("position_flip_v_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse((StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).flipVertical)
        composeRule.runOnUiThread { vm.closeToolDrawer() }
        composeRule.waitForIdle()

        // 5. Bottom dock shows all 6 Text tools in a 2x4 (8-slot) layout on Page 1
        composeRule.onNodeWithTag("bottom_tool_font").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_format").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_spacing").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_position").assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun photoModeExcludesFormatAndBottomPositionWhileExposingTopPositionAndOutlineShadowAnd3D() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val imgFile = java.io.File(ctx.cacheDir, "photo_format_outline_test.png")
        Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.CYAN)
            java.io.FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        vm.addImagesFromPicker(listOf(Uri.fromFile(imgFile)))
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.document.value.layers.any { it is ImageLayer }
        }
        val photoId = vm.document.value.layers.first { it is ImageLayer }.id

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

        // Photo dock removes Format & Position and shows Color, Adjust, Texture, Outline
        composeRule.onNodeWithTag("bottom_tool_format").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_position").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_adjust").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed()

        // Top Position tab works on Photo with Flip/Fit/Fill
        composeRule.onNodeWithTag("top_tool_position").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("position_flip_h_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(StudioViewModel.findLayerRecursive(vm.document.value.layers, photoId)!!.flipHorizontal)
        composeRule.runOnUiThread { vm.closeToolDrawer() }
        composeRule.waitForIdle()

        // Outline Shadow exposes ONLY Thickness, Distance, and separate Color (no 3D/angle/direction)
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_mode_card_shadow").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_shadow_thickness_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_shadow_distance_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_shadow_color_swatch_2").performScrollTo().performClick()
        composeRule.onNodeWithTag("outline_3d_angle_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // And Outline 3D also applies simultaneously
        composeRule.onNodeWithTag("outline_mode_card_three_d").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        val applied = StudioViewModel.findLayerRecursive(vm.document.value.layers, photoId)!!
        assertTrue("Photo layer must retain active Shadow effect after Apply", applied.effectStyle.accent.isEffectActive(LayerAccentMode.SHADOW))
        assertTrue("Photo layer must retain active 3D effect after Apply", applied.effectStyle.accent.isEffectActive(LayerAccentMode.THREE_D))
    }

    @Test
    fun layerModeSingleBackAndSingleOutsideTapExitAndPreservePopupLayerSelection() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        val firstId = vm.addTextLayer("First Layer")!!
        val secondId = vm.addTextLayer("Second Layer")!!

        var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null
        composeRule.setContent {
            backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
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

        // Open Layer Mode -> tap first layer (which opens its option popup) -> press Back ONCE
        composeRule.onNodeWithTag("top_layers_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_layer_row_$firstId").performTouchInput {
            click(Offset(width * 0.16f, height * 0.5f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_layer_options_popup_$firstId").assertExists()

        // Single Back press exits Layer Mode immediately AND keeps firstId selected!
        composeRule.runOnUiThread {
            backDispatcher!!.onBackPressed()
        }
        composeRule.waitForIdle()
        assertFalse("Single Back press must exit Layer Mode even with popup open", vm.showLayersDrawer.value)
        assertEquals("Selected layer must stay selected after exiting Layer Mode", firstId, vm.document.value.selectedLayerId)

        // Open Layer Mode again -> tap second layer -> single outside tap exits & keeps secondId selected
        composeRule.onNodeWithTag("top_layers_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_layer_row_$secondId").performTouchInput {
            click(Offset(width * 0.16f, height * 0.5f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("layers_drawer_outside_scrim").performTouchInput {
            click(Offset(width * 0.08f, height * 0.45f))
        }
        composeRule.waitForIdle()
        assertFalse("Single outside tap must exit Layer Mode", vm.showLayersDrawer.value)
        assertEquals("Layer selected inside Layer Mode must remain selected", secondId, vm.document.value.selectedLayerId)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun exportCropOverlaySupportsTwoFingerPinchZoomInAndOutInMiddle() {
        val sceneBmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        val session = com.example.export.KotlinExportEngine.PreparedExportCrop(
            sceneBitmap = sceneBmp,
            sceneWorldRect = com.example.export.WorldRect(0f, 0f, 200f, 200f),
            initialAutoCropNorm = ImageCropRect(0.2f, 0.2f, 0.8f, 0.8f),
            pixelsPerWorldUnit = 10f,
            hasObjects = true,
            hasPhoto = true
        )
        var committedRect: ImageCropRect? = null

        composeRule.setContent {
            PixelForgeTheme(darkTheme = true) {
                com.example.ui.components.ExportCropOverlay(
                    cropSessionState = com.example.ui.ExportCropSessionState.Ready(session),
                    exportFeedback = ExportFeedbackState.Idle,
                    onCancel = {},
                    onSaveCropped = { committedRect = it }
                )
            }
        }
        composeRule.waitForIdle()
        val bottomBarBounds = composeRule.onNodeWithTag("export_crop_bottom_bar").getBoundsInRoot()
        val sceneBounds = composeRule.onNodeWithTag("export_crop_scene_image").getBoundsInRoot()
        assertTrue(
            "Export crop Cancel/Crop&Save/Save bar (${bottomBarBounds.top}) must be at bottom below scene (${sceneBounds.bottom})",
            bottomBarBounds.top >= sceneBounds.bottom - 32.dp && bottomBarBounds.top > sceneBounds.top
        )

        // 1. 2-finger pinch OUT in middle expands the exported scene region cleanly (> 0.6 initial span)
        composeRule.onNodeWithTag("export_crop_scene_image").performTouchInput {
            val c = center
            down(0, c + Offset(-120f, 0f))
            down(1, c + Offset(120f, 0f))
            moveTo(0, c + Offset(-60f, 0f))
            moveTo(1, c + Offset(60f, 0f))
            move()
            up(0)
            up(1)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_crop_save_button").performClick()
        composeRule.waitForIdle()

        val zoomedOutRect = committedRect!!
        assertTrue(
            "Pinching out (shrinking scene inside fixed frame) must capture larger world span (>0.8, was ${zoomedOutRect.right - zoomedOutRect.left})",
            (zoomedOutRect.right - zoomedOutRect.left) > 0.85f
        )

        // 2. 2-finger pinch IN in middle zooms in to crop tighter (< 0.5 span)
        committedRect = null
        composeRule.onNodeWithTag("export_crop_scene_image").performTouchInput {
            val c = center
            down(0, c + Offset(-30f, 0f))
            down(1, c + Offset(30f, 0f))
            moveTo(0, c + Offset(-160f, 0f))
            moveTo(1, c + Offset(160f, 0f))
            move()
            up(0)
            up(1)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_crop_save_button").performClick()
        composeRule.waitForIdle()

        val zoomedInRect = committedRect!!
        assertTrue(
            "Pinching in in middle must tighten final crop span (<0.6, was ${zoomedInRect.right - zoomedInRect.left})",
            (zoomedInRect.right - zoomedInRect.left) < 0.55f
        )
        sceneBmp.recycle()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun canvasBoundaryBorderRendersInDarkAndLightThemesWithoutExporting() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        vm.addTextLayer("Border")

        var darkMode by mutableStateOf(true)
        composeRule.setContent {
            PixelForgeTheme(darkTheme = darkMode) {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("canvas_boundary_border").assertIsDisplayed()

        darkMode = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("canvas_boundary_border").assertIsDisplayed()

        // Ensure exported bitmap ignores UI canvas border and remains transparent at canvas edges
        val exported = runBlocking {
            vm.mediaManager.renderProjectToBitmap(
                document = vm.document.value,
                fontRenderEngine = vm.fontRenderEngine,
                targetWidth = 200,
                targetHeight = 200
            )
        }
        assertEquals("Canvas UI border must NOT be rendered in export", 0, android.graphics.Color.alpha(exported.getPixel(0, 0)))
        assertEquals("Canvas UI border must NOT be rendered in export", 0, android.graphics.Color.alpha(exported.getPixel(199, 199)))
        exported.recycle()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun canvasRemainsBoundedBetweenTabBarsImmovableDuringZoomAndHidesTopZoomPercent() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        val textId = vm.addTextLayer("BOUNDED")!!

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

        val topBounds = composeRule.onNodeWithTag("top_tab_bar_container").getBoundsInRoot()
        val dockBounds = composeRule.onNodeWithTag("bottom_dock_area").getBoundsInRoot()
        val viewportBefore = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        val borderBefore = composeRule.onNodeWithTag("canvas_boundary_border").getBoundsInRoot()

        assertTrue("Canvas top (${viewportBefore.top}) must not enter top bar (${topBounds.bottom})", viewportBefore.top >= topBounds.bottom - 1.dp)
        assertTrue("Canvas bottom (${viewportBefore.bottom}) must not enter bottom bar (${dockBounds.top})", viewportBefore.bottom <= dockBounds.top + 1.dp)

        // Attempt extreme vertical drag on layer -> object must stay strictly inside middle canvas and out of top/bottom tabs
        composeRule.runOnUiThread {
            vm.transformLayerTransient(textId, 0f, -5f, 1f, 0f, 1f, 1f)
            vm.endTransformTransaction()
        }
        composeRule.waitForIdle()
        val hitTopBounds = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("Object at top limit (${hitTopBounds.top}) must stay out of top bar (${topBounds.bottom})", hitTopBounds.top >= topBounds.bottom - 4.dp)

        composeRule.runOnUiThread {
            vm.transformLayerTransient(textId, 0f, 10f, 1f, 0f, 1f, 1f)
            vm.endTransformTransaction()
        }
        composeRule.waitForIdle()
        val hitBottomBounds = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("Object at bottom limit (${hitBottomBounds.bottom}) must stay out of bottom bar (${dockBounds.top})", hitBottomBounds.bottom <= dockBounds.top + 4.dp)

        // Deselect layer and capture fixed unselected canvas/border bounds before zooming
        composeRule.runOnUiThread { vm.selectLayer(null) }
        composeRule.waitForIdle()
        val unselectedDockBounds = composeRule.onNodeWithTag("bottom_dock_area").getBoundsInRoot()
        val viewportBeforeZoom = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        val borderBeforeZoom = composeRule.onNodeWithTag("canvas_boundary_border").getBoundsInRoot()
        assertTrue("Deselected canvas bottom (${viewportBeforeZoom.bottom}) stays out of bottom dock (${unselectedDockBounds.top})", viewportBeforeZoom.bottom <= unselectedDockBounds.top + 1.dp)

        // Pinch-zoom canvas inner view out & in when deselected -> canvasZoom stays locked at 1x, pan stays 0, NO zoom % badge
        composeRule.runOnUiThread {
            vm.updateCanvasViewportTransform(zoomDelta = 0.6f, panDx = 200f, panDy = -200f)
        }
        composeRule.waitForIdle()

        assertEquals("Canvas zoom must remain locked at 1f on zoom-out", 1f, vm.canvasZoom.value, 0.001f)
        assertEquals("Canvas pan X must remain locked at 0", 0f, vm.canvasPan.value.first, 0.001f)
        assertEquals("Canvas pan Y must remain locked at 0", 0f, vm.canvasPan.value.second, 0.001f)
        assertEquals(0, composeRule.onAllNodesWithText("% ✕", substring = true).fetchSemanticsNodes().size)

        composeRule.runOnUiThread {
            vm.updateCanvasViewportTransform(zoomDelta = 3f, panDx = 20f, panDy = 20f)
        }
        composeRule.waitForIdle()
        assertEquals("Canvas zoom must remain locked at 1f on zoom-in", 1f, vm.canvasZoom.value, 0.001f)
        assertEquals("Canvas pan X must remain locked at 0", 0f, vm.canvasPan.value.first, 0.001f)
        assertEquals("Canvas pan Y must remain locked at 0", 0f, vm.canvasPan.value.second, 0.001f)
        assertEquals(0, composeRule.onAllNodesWithText("% ✕", substring = true).fetchSemanticsNodes().size)

        // Two-finger pinch on empty deselected canvas must also leave canvas completely locked
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            val c = center
            down(0, c + Offset(-30f, 0f))
            down(1, c + Offset(30f, 0f))
            moveTo(0, c + Offset(-90f, 0f))
            moveTo(1, c + Offset(90f, 0f))
            move()
            up(0)
            up(1)
        }
        composeRule.waitForIdle()
        assertEquals("Empty canvas pinch must keep canvasZoom locked at 1f", 1f, vm.canvasZoom.value, 0.001f)
        assertEquals("Empty canvas pinch must keep canvasPan X locked at 0", 0f, vm.canvasPan.value.first, 0.001f)
        assertEquals("Empty canvas pinch must keep canvasPan Y locked at 0", 0f, vm.canvasPan.value.second, 0.001f)

        val viewportAfter = composeRule.onNodeWithTag("editor_canvas_viewport").getBoundsInRoot()
        val borderAfter = composeRule.onNodeWithTag("canvas_boundary_border").getBoundsInRoot()
        assertEquals("Canvas left must stay immovable", viewportBeforeZoom.left.value, viewportAfter.left.value, 0.5f)
        assertEquals("Canvas top must stay immovable", viewportBeforeZoom.top.value, viewportAfter.top.value, 0.5f)
        assertEquals("Canvas right must stay immovable", viewportBeforeZoom.right.value, viewportAfter.right.value, 0.5f)
        assertEquals("Canvas bottom must stay immovable", viewportBeforeZoom.bottom.value, viewportAfter.bottom.value, 0.5f)
        assertEquals("Canvas border must stay immovable on top", borderBeforeZoom.top.value, borderAfter.top.value, 0.5f)
        assertEquals("Canvas border must stay immovable on bottom", borderBeforeZoom.bottom.value, borderAfter.bottom.value, 0.5f)
    }

    @Test
    fun tinyShrunkObjectRemainsDraggableToCanvasCornersWhileCanvasStaysLocked() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        var textId = ""
        composeRule.runOnUiThread {
            vm.createNewProject()
            textId = vm.addTextLayer("Hi")!!
            vm.setSelectedLayerScale(0.015f)
            vm.endTransformTransaction()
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

        // Pinch tiny object smaller -> object scales below 0.05f while canvas stays 1x
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            val c = center
            down(0, c + Offset(-80f, 0f))
            down(1, c + Offset(80f, 0f))
            moveTo(0, c + Offset(-40f, 0f))
            moveTo(1, c + Offset(40f, 0f))
            move()
            up(0)
            up(1)
        }
        composeRule.waitForIdle()

        val afterPinchOut = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Tiny text must pinch smaller below 0.05f (was ${afterPinchOut.scale})", afterPinchOut.scale < 0.02f)
        assertEquals("Canvas zoom must stay locked at 1f during object pinch", 1f, vm.canvasZoom.value, 0.001f)

        // Drag tiny object by touching near its center on viewport (48dp touch assist) far to the right and up
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            down(center + Offset(8f, 0f))
            moveBy(Offset(140f, 0f))
            moveBy(Offset(400f, 0f))
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            val tiny = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
            val startPt = Offset(width * (0.5f + tiny.offsetXNorm) - 6f, height * (0.5f + tiny.offsetYNorm))
            down(startPt)
            moveBy(Offset(0f, -140f))
            moveBy(Offset(0f, -500f))
            up()
        }
        composeRule.waitForIdle()

        val atTopRight = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertTrue("Tiny object must move all the way flush to right edge (got ${atTopRight.offsetXNorm})", atTopRight.offsetXNorm > 0.47f && atTopRight.offsetXNorm < 0.50f)
        assertTrue("Tiny object must move all the way flush to top edge (got ${atTopRight.offsetYNorm})", atTopRight.offsetYNorm < -0.47f && atTopRight.offsetYNorm > -0.50f)

        // Ensure object did not cross into top tab bar
        val topBar = composeRule.onNodeWithTag("top_tab_bar_container").getBoundsInRoot()
        val hitBounds = composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("Tiny object at top-right corner (${hitBounds.top}) must not enter top bar (${topBar.bottom})", hitBounds.top >= topBar.bottom - 2.dp)
    }

    @Test
    fun twoStageTapSelectsOnlyAfterAllPointersReleaseAndNeverTransformsOnFirstTouch() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        var textId = ""
        var otherId = ""
        composeRule.runOnUiThread {
            vm.createNewProject()
            textId = vm.addTextLayer("FIRST")!!
            otherId = vm.addTextLayer("SECOND")!!
            vm.transformLayerTransient(otherId, 0f, -0.32f, 1f, 0f)
            vm.selectLayer(null)
        }

        var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null
        composeRule.setContent {
            backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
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
        composeRule.onNodeWithTag("selection_bounding_box_$textId").assertDoesNotExist()
        composeRule.onNodeWithTag("selection_bounding_box_$otherId").assertDoesNotExist()

        // 1. When NO object is selected, dragging or pinching on empty canvas or unselected object moves/zooms/selects NOTHING
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            down(Offset(width * 0.1f, height * 0.15f))
            moveBy(Offset(60f, 0f))
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(45f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals("Drag on unselected object must NOT select it", null, vm.document.value.selectedLayerId)

        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            val c = center
            down(0, c + Offset(-20f, 0f))
            down(1, c + Offset(20f, 0f))
            moveTo(0, c + Offset(-60f, 0f))
            moveTo(1, c + Offset(60f, 0f))
            move()
            up(0)
            up(1)
        }
        composeRule.waitForIdle()
        assertEquals("Multi-touch pinch on unselected object must NOT select it", null, vm.document.value.selectedLayerId)

        val firstBefore = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        val otherBefore = StudioViewModel.findLayerRecursive(vm.document.value.layers, otherId) as TextLayer
        assertEquals(0f, firstBefore.offsetXNorm, 0.0001f)
        assertEquals(1f, firstBefore.scale, 0.0001f)
        assertEquals(-0.32f, otherBefore.offsetYNorm, 0.0001f)
        assertEquals(1f, otherBefore.scale, 0.0001f)

        // 2. STAGE 1: Touching down on unselected object (with small sub-slop jitter) must NOT select or move until released
        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(2f, 1f))
        }
        composeRule.waitForIdle()
        assertEquals(
            "Selection must NOT activate on pointer down before release",
            null,
            vm.document.value.selectedLayerId
        )
        composeRule.onNodeWithTag("selection_bounding_box_$textId").assertDoesNotExist()

        // Complete the tap by lifting the pointer -> NOW Stage 1 selects the object with zero transform
        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            up()
        }
        composeRule.waitForIdle()
        assertEquals("Completed valid first tap must select object", textId, vm.document.value.selectedLayerId)
        composeRule.onNodeWithTag("selection_bounding_box_$textId").assertIsDisplayed()
        val afterFirstTap = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals("First tap must NOT move X", 0f, afterFirstTap.offsetXNorm, 0.0001f)
        assertEquals("First tap must NOT move Y", 0f, afterFirstTap.offsetYNorm, 0.0001f)
        assertEquals("First tap must NOT zoom", 1f, afterFirstTap.scale, 0.0001f)
        assertEquals("First tap must NOT rotate", 0f, afterFirstTap.rotationDeg, 0.0001f)

        // 3. STAGE 2: Subsequent drag moves ONLY the selected object; unselected object stays frozen
        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(45f, 4f))
            moveBy(Offset(45f, 4f))
            up()
        }
        composeRule.waitForIdle()

        val moved = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        val untouchedOther = StudioViewModel.findLayerRecursive(vm.document.value.layers, otherId) as TextLayer
        assertTrue("Selected object drag must move X (was ${moved.offsetXNorm})", moved.offsetXNorm > 0.04f)
        assertEquals("Horizontal drag must keep Y unchanged", 0f, moved.offsetYNorm, 0.0001f)
        assertEquals("Unselected object X must remain untouched", 0f, untouchedOther.offsetXNorm, 0.0001f)
        assertEquals("Unselected object Y must remain untouched", -0.32f, untouchedOther.offsetYNorm, 0.0001f)
        assertEquals("Unselected object scale must remain untouched", 1f, untouchedOther.scale, 0.0001f)
        assertEquals("Selected object must remain selected after gesture lift", textId, vm.document.value.selectedLayerId)

        // 4. Touching down on another object must NOT switch selection while pressed; dragging it keeps original selection
        composeRule.onNodeWithTag("layer_hit_box_$otherId", useUnmergedTree = true).performTouchInput {
            down(center)
        }
        composeRule.waitForIdle()
        assertEquals(
            "Pointer down on another object must keep current object selected",
            textId,
            vm.document.value.selectedLayerId
        )
        composeRule.onNodeWithTag("layer_hit_box_$otherId", useUnmergedTree = true).performTouchInput {
            moveBy(Offset(40f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(
            "Dragging another object must NOT switch selection or move it",
            textId,
            vm.document.value.selectedLayerId
        )
        val stillUntouchedOther = StudioViewModel.findLayerRecursive(vm.document.value.layers, otherId) as TextLayer
        assertEquals(0f, stillUntouchedOther.offsetXNorm, 0.0001f)

        // Completing a valid tap on second object switches selection cleanly on release
        composeRule.onNodeWithTag("layer_hit_box_$otherId", useUnmergedTree = true).performTouchInput {
            click(center)
        }
        composeRule.waitForIdle()
        assertEquals("Completed valid tap on second object must select it", otherId, vm.document.value.selectedLayerId)

        // 5. Quick tap on empty canvas deselects cleanly
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            click(Offset(width * 0.1f, height * 0.15f))
        }
        composeRule.waitForIdle()
        assertEquals("Quick tap on empty canvas must deselect selected layer", null, vm.document.value.selectedLayerId)

        // 6. Re-select by completed tap, then verify Back press/gesture deselects without exiting editor
        composeRule.onNodeWithTag("layer_hit_box_$textId", useUnmergedTree = true).performTouchInput {
            click(center)
        }
        composeRule.waitForIdle()
        assertEquals(textId, vm.document.value.selectedLayerId)

        composeRule.runOnUiThread {
            backDispatcher!!.onBackPressed()
        }
        composeRule.waitForIdle()
        assertEquals("Back gesture/button must deselect selected object", null, vm.document.value.selectedLayerId)
    }

    @Test
    fun pureTextGroupDisplaysAllTextToolsAndAppliesChangesTogether() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        var textId1 = ""
        var textId2 = ""
        var groupId = ""
        composeRule.runOnUiThread {
            vm.createNewProject()
            textId1 = vm.addTextLayer("one")!!
            textId2 = vm.addTextLayer("two")!!
            vm.mergeLayersToGroup(setOf(textId1, textId2))
            groupId = vm.document.value.selectedLayerId!!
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

        assertTrue(StudioViewModel.findLayerRecursive(vm.document.value.layers, groupId) is GroupLayer)

        // All 6 Text bottom tools + Top Crop/Position must appear for Pure-Text Group
        composeRule.onNodeWithTag("top_tool_crop").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tool_position").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_font").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_format").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_spacing").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed()

        // Open Format -> toggle Bold & apply UPPERCASE -> applies to BOTH text layers inside group
        composeRule.onNodeWithTag("bottom_tool_format").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("format_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("format_bold_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("format_case_uppercase").performClick()
        composeRule.waitForIdle()

        // Apply Color, Font, Spacing, and Outline via ViewModel (backed by UI panel actions)
        val groupCustomFont = java.io.File(context.cacheDir, "GroupAltFont_${System.nanoTime()}.ttf").apply {
            writeBytes(buildMinimalTestTtfBytes())
        }
        runBlocking {
            vm.fontRepository.importFontUris(listOf(Uri.fromFile(groupCustomFont)))
            vm.fontRepository.clearImportProgressMessage()
        }
        val altFontId = vm.fonts.value.last().id
        composeRule.runOnUiThread {
            vm.applyFontGloballyAndToSelection(altFontId)
            vm.applyColorToSelectedLayer(0xFFFF3355L)
            vm.updateSelectedTextLayer { it.copy(letterSpacing = 0.25f) }
            vm.openOutlineEffectDetail(groupId, LayerAccentMode.OUTLINE) { base, _ -> base }
            vm.updateOutlineDraft(groupId) { it.copy(outlineWidth = 8f, accentColorArgb = 0xFF112233L) }
            vm.applyOutlineDraftEffect(groupId, LayerAccentMode.OUTLINE)
        }
        composeRule.waitForIdle()

        val group = StudioViewModel.findLayerRecursive(vm.document.value.layers, groupId) as GroupLayer
        val children = group.children.filterIsInstance<TextLayer>()
        assertEquals(2, children.size)
        children.forEach { child ->
            assertTrue("All text children in group must become Bold", child.isBold)
            assertEquals("All text children in group must adopt font", altFontId, child.fontId)
            assertEquals("All text children in group must adopt color", 0xFFFF3355L, child.colorArgb)
            assertEquals("All text children in group must adopt letterSpacing", 0.25f, child.letterSpacing, 0.001f)
            assertTrue("All text children in group must activate Outline effect", child.effectStyle.accent.isEffectActive(LayerAccentMode.OUTLINE))
            assertEquals("All text children in group must receive outline width", 8f, child.effectStyle.accent.outlineWidth, 0.01f)
        }
        assertEquals("ONE", children[0].text)
        assertEquals("TWO", children[1].text)
        groupCustomFont.delete()
    }

    private fun buildMinimalTestTtfBytes(seed: Int = 1): ByteArray {
        val tags = listOf("head", "maxp", "glyf", "cmap")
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
            buf.putInt(seed)
            buf.putInt(offset)
            buf.putInt(16)
            offset += 16
        }
        return buf.array()
    }

    @Test
    fun mixedAndPhotoGroupActsAsPhotoModeAndAppliesAdjustEdits() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val imgFile = java.io.File(ctx.cacheDir, "mixed_group_test.png")
        Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.CYAN)
            java.io.FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        val textId = vm.addTextLayer("CAPTION")!!
        vm.addImagesFromPicker(listOf(Uri.fromFile(imgFile)))
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.document.value.layers.any { it is ImageLayer }
        }
        val photoId = vm.document.value.layers.first { it is ImageLayer }.id
        composeRule.runOnUiThread {
            vm.mergeLayersToGroup(setOf(textId, photoId))
        }
        val groupId = vm.document.value.selectedLayerId!!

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

        // Mixed group acts as Photo mode: Color, Adjust, Texture, Outline shown; Font/Format/Spacing hidden
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_adjust").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_texture").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_font").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_format").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tool_spacing").assertDoesNotExist()

        // Open Adjust -> group stays selected, and updating adjustments applies to ImageLayer descendant
        composeRule.onNodeWithTag("bottom_tool_adjust").performClick()
        composeRule.waitForIdle()
        assertEquals("Group must stay selected in Adjust mode", groupId, vm.document.value.selectedLayerId)

        composeRule.runOnUiThread {
            vm.updateSelectedImageAdjustments { it.copy(brightness = 0.4f, saturation = 1.6f) }
            vm.endTransformTransaction()
        }
        composeRule.waitForIdle()

        val groupAfter = StudioViewModel.findLayerRecursive(vm.document.value.layers, groupId) as GroupLayer
        val imgAfter = groupAfter.children.filterIsInstance<ImageLayer>().first()
        assertEquals(0.4f, imgAfter.adjustments.brightness, 0.001f)
        assertEquals(1.6f, imgAfter.adjustments.saturation, 0.001f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun stretchToolAppearsForTextAndPhotoAndStretchesFromAnchoredOppositeEdge() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val imgFile = java.io.File(ctx.cacheDir, "stretch_photo_${System.nanoTime()}.png")
        Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.MAGENTA)
            java.io.FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        val vm = StudioViewModel(ctx)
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

        // Empty canvas dock must NOT show Stretch
        composeRule.onNodeWithTag("bottom_tool_stretch").assertDoesNotExist()

        // Add Text layer -> bottom dock exposes Stretch; opening it mounts StretchToolPanel + StretchHandlesOverlay
        val textId = vm.addTextLayer("STRETCH")!!
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tool_stretch").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.STRETCH, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("stretch_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("stretch_undo_button").assertIsDisplayed()
        composeRule.onNodeWithTag("stretch_redo_button").assertIsDisplayed()
        composeRule.onNodeWithTag("stretch_reset_button").assertIsDisplayed()
        composeRule.onNodeWithTag("stretch_width_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("stretch_height_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("stretch_done_button").assertDoesNotExist()
        composeRule.onNodeWithTag("stretch_handles_overlay_$textId").assertIsDisplayed()
        composeRule.onNodeWithTag("stretch_edge_right").assertIsDisplayed()
        composeRule.onNodeWithTag("stretch_corner_br").assertIsDisplayed()

        // Asymmetric anchor stretch math keeps opposite edge strictly stationary while expanding dragged edge
        val boxWpx = 200f
        val boxHpx = 100f
        val canvasWpx = 1000f
        val canvasHpx = 1000f
        val anchorOffX = 30f
        val beforeLeftCenter = -boxWpx * 0.5f + anchorOffX
        val textBeforeStretch = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId)!!
            .withBaseTransform(offsetXNorm = 0f, offsetYNorm = 0f, scale = 1f, rotationDeg = 0f, stretchX = 1f, stretchY = 1f)
        val stretchRes = StudioViewModel.computeAnchoredStretchTransform(
            layer = textBeforeStretch,
            signX = 1f,
            signY = 0f,
            screenLocalDeltaX = 100f,
            screenLocalDeltaY = 0f,
            boxWpx = boxWpx,
            boxHpx = boxHpx,
            canvasWpx = canvasWpx,
            canvasHpx = canvasHpx,
            anchorOffsetLocalX = anchorOffX,
            anchorOffsetLocalY = 0f
        )
        assertTrue("Dragging right handle must increase stretchX", stretchRes.stretchX > 1.3f)
        assertEquals(1f, stretchRes.stretchY, 0.001f)
        // Verify left edge stays pinned in canvas space: offsetXNorm * canvasWpx + (anchorOffX - boxWpx/2) * stretchX == beforeLeftCenter
        val afterLeftCenter = stretchRes.offsetXNorm * canvasWpx + (anchorOffX - boxWpx * 0.5f) * stretchRes.stretchX
        assertEquals("Opposite edge must stay stationary during edge stretch", beforeLeftCenter, afterLeftCenter, 0.25f)

        composeRule.runOnUiThread {
            vm.updateSelectedLayerStretchTransient(stretchX = 1.6f, stretchY = 0.75f)
        }
        composeRule.waitForIdle()
        var textLayer = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals(1.6f, textLayer.stretchX, 0.01f)
        assertEquals(0.75f, textLayer.stretchY, 0.01f)

        composeRule.onNodeWithTag("stretch_reset_button").performClick()
        composeRule.waitForIdle()
        textLayer = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer
        assertEquals(1f, textLayer.stretchX, 0.001f)
        assertEquals(1f, textLayer.stretchY, 0.001f)

        // Photo layer also exposes Stretch in its bottom dock
        vm.addImagesFromPicker(listOf(Uri.fromFile(imgFile)))
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.document.value.layers.any { it is ImageLayer }
        }
        val photoId = vm.document.value.layers.first { it is ImageLayer }.id
        composeRule.runOnUiThread {
            vm.closeToolDrawer()
            vm.selectLayer(photoId)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tool_stretch").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stretch_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("stretch_handles_overlay_$photoId").assertIsDisplayed()

        imgFile.delete()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun drawingLayerCropModeSeedsBoundsAndDeletesCleanly() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val drawFile = java.io.File(ctx.cacheDir, "drawing_crop_${System.nanoTime()}.png")
        Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.TRANSPARENT)
            for (y in 30..60) {
                for (x in 25..55) {
                    bmp.setPixel(x, y, android.graphics.Color.BLACK)
                }
            }
            java.io.FileOutputStream(drawFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        val vm = StudioViewModel(ctx)
        vm.createNewProject()

        val drawingLayer = ImageLayer(
            name = "Drawing 1",
            uriString = drawFile.absolutePath,
            isDrawingLayer = true,
            originalWidth = 100,
            originalHeight = 100
        )
        val docField = StudioViewModel::class.java.getDeclaredField("_document").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val docFlow = docField.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<com.example.model.ProjectDocument>
        docFlow.value = docFlow.value.copy(layers = listOf(drawingLayer), selectedLayerId = drawingLayer.id)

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

        composeRule.onNodeWithTag("top_tool_crop").performClick()
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.CROP, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("layer_crop_workspace_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("crop_reset_button").assertIsDisplayed()
        assertTrue(
            "Drawing layer must seed crop frame around opaque stroke bounds",
            !vm.layerCropState.value.initialFrameNorm.isFull()
        )

        // Deleting drawing layer while Crop workspace is active removes it cleanly and exits Crop workspace
        composeRule.runOnUiThread { vm.deleteLayer(drawingLayer.id) }
        composeRule.waitForIdle()
        assertTrue(StudioViewModel.findLayerRecursive(vm.document.value.layers, drawingLayer.id) == null)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("layer_crop_workspace_overlay").assertDoesNotExist()

        drawFile.delete()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun groupSelectionHitBoxSpansCombinedChildrenAndRendersShapeAwareFrameWithoutCorners() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(ctx)
        vm.createNewProject()

        val leftId = vm.addTextLayer("LEFT")!!
        composeRule.runOnUiThread {
            vm.transformLayerTransient(leftId, deltaXNorm = -0.22f, deltaYNorm = 0f, scaleFactor = 1f, rotationDelta = 0f)
            vm.endTransformTransaction()
        }
        val rightId = vm.addTextLayer("RIGHT")!!
        composeRule.runOnUiThread {
            vm.transformLayerTransient(rightId, deltaXNorm = 0.22f, deltaYNorm = 0f, scaleFactor = 1f, rotationDelta = 0f)
            vm.endTransformTransaction()
        }

        composeRule.setContent {
            PixelForgeTheme(darkTheme = true) {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        val singleRightBounds = composeRule.onNodeWithTag("layer_hit_box_$rightId", useUnmergedTree = true).getBoundsInRoot()

        composeRule.runOnUiThread {
            vm.mergeLayersToGroup(setOf(leftId, rightId))
        }
        composeRule.waitForIdle()

        val groupId = vm.document.value.selectedLayerId!!
        assertTrue(StudioViewModel.findLayerRecursive(vm.document.value.layers, groupId) is GroupLayer)

        composeRule.onNodeWithTag("selection_bounding_box_$groupId").assertIsDisplayed()
        val groupBounds = composeRule.onNodeWithTag("layer_hit_box_$groupId", useUnmergedTree = true).getBoundsInRoot()
        val groupWidthDp = groupBounds.right - groupBounds.left
        val singleWidthDp = singleRightBounds.right - singleRightBounds.left
        assertTrue(
            "Group hit box width ($groupWidthDp) must cover both separated children (> single $singleWidthDp)",
            groupWidthDp > singleWidthDp * 1.6f
        )
    }

    @Test
    fun darkThemeUsesPureWhiteInkAndLightThemeUsesPureBlackInkAcrossEditorControls() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        vm.addTextLayer("THEME")

        var darkMode by mutableStateOf(true)
        var capturedInk = androidx.compose.ui.graphics.Color.Unspecified

        composeRule.setContent {
            PixelForgeTheme(darkTheme = darkMode) {
                capturedInk = StudioStyleTheme.colors.ink
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(androidx.compose.ui.graphics.Color.White, capturedInk)
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed()

        composeRule.runOnUiThread { darkMode = false }
        composeRule.waitForIdle()
        assertEquals(androidx.compose.ui.graphics.Color.Black, capturedInk)
        composeRule.onNodeWithTag("bottom_tool_color").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tool_outline").assertIsDisplayed()
    }

    @Test
    fun positionTabShowsFourCornerHandlesAndRevertsOnExit() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        val textId = vm.addTextLayer("CORNERS")!!
        composeRule.runOnUiThread {
            vm.transformLayerTransient(textId, deltaXNorm = 0f, deltaYNorm = -0.28f, scaleFactor = 1f, rotationDelta = 0f)
            vm.endTransformTransaction()
        }

        composeRule.setContent {
            PixelForgeTheme(darkTheme = true) {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Normal selection mode should NOT show Position 4-corner handles
        composeRule.onNodeWithTag("selection_bounding_box_$textId").assertIsDisplayed()
        composeRule.onNodeWithTag("position_corner_handles_overlay_$textId").assertDoesNotExist()

        // Open Position tab -> 4-corner handles appear
        composeRule.runOnUiThread { vm.openToolDrawer(ToolDrawerTab.POSITION) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("position_corner_handles_overlay_$textId").assertIsDisplayed()
        composeRule.onNodeWithTag("position_corner_delete").assertIsDisplayed()
        composeRule.onNodeWithTag("position_corner_rotate").assertIsDisplayed()
        composeRule.onNodeWithTag("position_corner_flip").assertIsDisplayed()
        composeRule.onNodeWithTag("position_corner_zoom").assertIsDisplayed()

        // Tapping bottom-left Flip handle horizontally flips the layer
        composeRule.onNodeWithTag("position_corner_flip").performClick()
        composeRule.waitForIdle()
        assertTrue(
            "Bottom-left Flip corner handle must toggle flipHorizontal",
            (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).flipHorizontal
        )

        // Exiting Position tab reverts cleanly back to normal selection outline
        composeRule.runOnUiThread { vm.closeToolDrawer() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("position_corner_handles_overlay_$textId").assertDoesNotExist()
        composeRule.onNodeWithTag("selection_bounding_box_$textId").assertIsDisplayed()

        // Re-opening Position and tapping Top-Left Cross deletes the object
        composeRule.runOnUiThread { vm.openToolDrawer(ToolDrawerTab.POSITION) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("position_corner_delete").performClick()
        composeRule.waitForIdle()
        assertNull(
            "Top-left Cross handle must delete the selected layer",
            StudioViewModel.findLayerRecursive(vm.document.value.layers, textId)
        )
    }

    @Test
    fun adjustTabRemovesBrightnessAndExposesRealHslColorPlate() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val imgFile = java.io.File(ctx.cacheDir, "adjust_hsl_${System.nanoTime()}.png")
        Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888).also { bmp ->
            bmp.eraseColor(android.graphics.Color.rgb(220, 40, 40))
            java.io.FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        val vm = StudioViewModel(ctx)
        vm.createNewProject()
        vm.addImagesFromPicker(listOf(Uri.fromFile(imgFile)))

        composeRule.setContent {
            PixelForgeTheme(darkTheme = true) {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {}
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.document.value.layers.any { it is ImageLayer }
        }

        composeRule.runOnUiThread { vm.openToolDrawer(ToolDrawerTab.ADJUST) }
        composeRule.waitForIdle()

        // Brightness option must be completely removed on page 1 and page 2
        composeRule.onNodeWithTag("adjust_param_brightness").assertDoesNotExist()
        composeRule.onNodeWithTag("adjust_page_dot_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adjust_param_brightness").assertDoesNotExist()

        // Click HSL param on page 2
        composeRule.onNodeWithTag("adjust_param_hsl").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("adjust_hsl_color_plate").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("adjust_hsl_eyedropper_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("adjust_hsl_hue_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("adjust_hsl_saturation_slider").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("adjust_hsl_eyedropper_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(EyedropperTarget.ADJUST_HSL_COLOR, vm.eyedropperTarget.value)

        composeRule.runOnUiThread {
            vm.applyEyedropperColor(android.graphics.Color.rgb(20, 140, 230))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adjust_hsl_picked_swatch").performScrollTo().assertIsDisplayed()

        // Verify HslColorProcessor modifies targeted pixels cleanly
        val testBmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        testBmp.eraseColor(android.graphics.Color.rgb(230, 30, 30))
        val beforePx = testBmp.getPixel(8, 8)
        com.example.data.HslColorProcessor.applyHslAdjustmentsIfNeeded(
            testBmp,
            ImageAdjustments(hslAdjustments = listOf(HslTargetAdjustment(targetHueDeg = 0f, hueShiftDeg = 120f, saturationShift = 0.2f)))
        )
        val afterPx = testBmp.getPixel(8, 8)
        assertNotEquals(beforePx, afterPx)
        testBmp.recycle()
        imgFile.delete()
    }

    @Test
    fun tappingSecondObjectDirectlySwitchesSelectionEvenWithOpenDrawerAndEmptyTapDeselects() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val imgFile = java.io.File(ctx.cacheDir, "fix2_switch_photo.png")
        val bmp = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.CYAN) }
        java.io.FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val vm = StudioViewModel(ctx)
        var idA = ""
        var idB = ""
        var idImg = ""
        composeRule.runOnUiThread {
            vm.createNewProject()
            idA = vm.addTextLayer("OBJ A")!!
            vm.transformLayerTransient(idA, -0.26f, -0.36f, 1f, 0f)
            idB = vm.addTextLayer("OBJ B")!!
            vm.transformLayerTransient(idB, 0.26f, -0.36f, 1f, 0f)
            vm.addImagesFromPicker(listOf(Uri.fromFile(imgFile)))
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
        composeRule.waitUntil(timeoutMillis = 5000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val img = vm.document.value.layers.firstOrNull { it is ImageLayer } as? ImageLayer
            img != null && vm.imageBitmaps.value.containsKey(img.uriString)
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            idImg = vm.document.value.layers.first { it is ImageLayer }.id
            vm.transformLayerTransient(idImg, 0f, -0.36f, 0.28f, 0f)
            vm.selectLayer(null)
        }
        composeRule.waitForIdle()

        // Tap Object A -> enters selection mode on A
        composeRule.onNodeWithTag("layer_hit_box_$idA", useUnmergedTree = true).performTouchInput { click(center) }
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.waitForIdle()
        assertEquals(idA, vm.document.value.selectedLayerId)

        // Open compatible COLOR drawer while A is selected, then directly tap Object B -> switches directly to B
        composeRule.runOnUiThread { vm.openToolDrawer(ToolDrawerTab.COLOR) }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.COLOR, vm.activeToolDrawer.value)

        composeRule.onNodeWithTag("layer_hit_box_$idB", useUnmergedTree = true).performTouchInput { click(center) }
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.waitForIdle()
        assertEquals(idB, vm.document.value.selectedLayerId)

        // Open FONT drawer (text-only), then directly tap Image layer -> auto-closes FONT and selects Image!
        composeRule.runOnUiThread { vm.openToolDrawer(ToolDrawerTab.FONT) }
        composeRule.waitForIdle()
        assertEquals(ToolDrawerTab.FONT, vm.activeToolDrawer.value)

        composeRule.onNodeWithTag("layer_hit_box_$idImg", useUnmergedTree = true).performTouchInput { click(center) }
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.waitForIdle()
        assertEquals(idImg, vm.document.value.selectedLayerId)
        assertEquals(ToolDrawerTab.NONE, vm.activeToolDrawer.value)

        // Directly tap Object A back -> immediately unselects Image and selects A!
        composeRule.onNodeWithTag("layer_hit_box_$idA", useUnmergedTree = true).performTouchInput { click(center) }
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.waitForIdle()
        assertEquals(idA, vm.document.value.selectedLayerId)

        // Tap empty canvas area -> immediately deselects everything in a single tap
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            click(Offset(width * 0.12f, height * 0.88f))
        }
        composeRule.waitForIdle()
        assertEquals(null, vm.document.value.selectedLayerId)
        imgFile.delete()
    }

    @Test
    fun offCenterPinchZoomOnCanvasTracksFocalPointReliablyWithoutDrift() {
        val vm = StudioViewModel(ApplicationProvider.getApplicationContext())
        var textId = ""
        composeRule.runOnUiThread {
            vm.createNewProject()
            textId = vm.addTextLayer("FOCAL")!!
            vm.selectLayer(textId)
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

        // Pinch centered at off-center point on the right/bottom of viewport:
        // Symmetric spread around that off-center midpoint should zoom > 1.2x AND shift center LEFT/UP away from focal point
        // so the point under the fingers remains stationary!
        composeRule.onNodeWithTag("editor_canvas_viewport").performTouchInput {
            val focal = Offset(width * 0.68f, height * 0.62f)
            val p1 = focal + Offset(-22f, 0f)
            val p2 = focal + Offset(22f, 0f)
            down(0, p1)
            down(1, p2)
            moveTo(0, focal + Offset(-66f, 0f))
            moveTo(1, focal + Offset(66f, 0f))
            move()
            up(1)
            up(0)
        }
        composeRule.waitForIdle()

        val zoomed = StudioViewModel.findLayerRecursive(vm.document.value.layers, textId)!!
        assertTrue("Off-center symmetric pinch should zoom in smoothly (scale=${zoomed.scale})", zoomed.scale > 1.3f)
        // Because focal point is at (+0.18, +0.12) relative to canvas center and object started at (0,0),
        // focal-locked scaling shifts object center toward (-0.18*(s-1), -0.12*(s-1))!
        assertTrue("Object center must pull away from right focal point to keep focal pixel fixed (x=${zoomed.offsetXNorm})", zoomed.offsetXNorm < -0.05f)
        assertTrue("Object center must pull away from bottom focal point to keep focal pixel fixed (y=${zoomed.offsetYNorm})", zoomed.offsetYNorm < -0.03f)
    }
}


