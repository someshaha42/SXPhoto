package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.AutoFixOff
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Texture
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.compat.rememberDeviceEnvironment
import com.example.data.SavedMediaItem
import com.example.draw.DrawPopupPanel
import com.example.fonts.FontClassification
import com.example.fonts.FontRenderEngine
import com.example.model.EmojiSourceMode
import com.example.model.GroupLayer
import com.example.model.ImageLayer
import com.example.model.TextAlignOption
import com.example.model.TextLayer
import com.example.ui.ExportCropSessionState
import com.example.ui.components.CompatibilityReportDialog
import com.example.ui.ExportFeedbackState
import com.example.ui.EyedropperTarget
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
import com.example.ui.components.AdjustToolPanel
import com.example.ui.components.BgRemoveToolPanel
import com.example.ui.components.ColorToolPanel
import com.example.ui.components.DrawBottomWorkspace
import com.example.ui.components.DrawerDragCloseHandle
import com.example.ui.components.EditorCanvasViewport
import com.example.ui.components.EraserWorkspaceOverlay
import com.example.ui.components.ExportCropOverlay
import com.example.ui.components.ExportSavedCompletionDialog
import com.example.ui.components.FilterToolPanel
import com.example.ui.components.FloatingEyedropperOverlay
import com.example.ui.components.FontBrowserToolPanel
import com.example.ui.components.FormatToolPanel
import com.example.ui.components.LayerCropWorkspaceOverlay
import com.example.ui.components.LayersSideDrawer
import com.example.ui.components.MyProjectsSideDrawer
import com.example.ui.components.OutlineToolPanel
import com.example.ui.components.PendingPhotoCropOverlay
import com.example.ui.components.PositionToolPanel
import com.example.ui.components.RotateTransformPanel
import com.example.ui.components.SpacingToolPanel
import com.example.ui.components.StretchToolPanel
import com.example.ui.components.TextureToolPanel
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioAtmosphericBackground
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.rememberUiMotionSpecs
import com.example.ui.theme.studioOutlinedButtonColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: StudioViewModel,
    onNavigateBack: () -> Unit,
    onPickPhotosDirect: () -> Unit,
    onPickFillMediaDirect: () -> Unit = {},
    onPickBackgroundImageDirect: () -> Unit = {},
    onOpenFontLibrary: () -> Unit,
    onImportFontsClick: () -> Unit = { viewModel.openUniversalImport(com.example.importer.UniversalImportContext.FONTS_ONLY) },
    onImportArchiveClick: () -> Unit = { viewModel.openUniversalImport(com.example.importer.UniversalImportContext.FONTS_ONLY) },
    onImportBgModelsClick: () -> Unit = { viewModel.openUniversalImport(com.example.importer.UniversalImportContext.MODELS_ONLY) }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val document by viewModel.document.collectAsStateWithLifecycle()
    val imageBitmaps by viewModel.imageBitmaps.collectAsStateWithLifecycle()
    val activeToolDrawer by viewModel.activeToolDrawer.collectAsStateWithLifecycle()
    val showLayersDrawer by viewModel.showLayersDrawer.collectAsStateWithLifecycle()
    val showProjectsDrawer by viewModel.showProjectsDrawer.collectAsStateWithLifecycle()
    val projectHistory by viewModel.projectHistory.collectAsStateWithLifecycle()
    val isMultiSelectMode by viewModel.isMultiSelectMode.collectAsStateWithLifecycle()
    val draftText by viewModel.draftText.collectAsStateWithLifecycle()
    val draftTextStyle by viewModel.draftTextStyle.collectAsStateWithLifecycle()
    val isZoomMode by viewModel.isZoomMode.collectAsStateWithLifecycle()
    val canvasZoom by viewModel.canvasZoom.collectAsStateWithLifecycle()
    val canvasPan by viewModel.canvasPan.collectAsStateWithLifecycle()
    val isEyedropperActive by viewModel.isEyedropperActive.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val exportFeedback by viewModel.exportFeedback.collectAsStateWithLifecycle()
    val exportCropSession by viewModel.exportCropSession.collectAsStateWithLifecycle()
    val fonts by viewModel.fonts.collectAsStateWithLifecycle()
    val fontsRecentToOld by viewModel.fontsRecentToOld.collectAsStateWithLifecycle()
    val selectedFontId by viewModel.selectedFontId.collectAsStateWithLifecycle()
    val fontImportProgress by viewModel.fontImportProgress.collectAsStateWithLifecycle()
    val isInlineTextEditing by viewModel.isInlineTextEditing.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val transformLocks by viewModel.transformLocks.collectAsStateWithLifecycle()
    val snapGuides by viewModel.snapGuides.collectAsStateWithLifecycle()
    val pendingCropQueue by viewModel.pendingCropQueue.collectAsStateWithLifecycle()
    val isEditingFillMedia by viewModel.isEditingFillMedia.collectAsStateWithLifecycle()
    val outlineDraftAccents by viewModel.outlineDraftAccents.collectAsStateWithLifecycle()
    val activeOutlineDetailMode by viewModel.activeOutlineDetailMode.collectAsStateWithLifecycle()
    val isCreatorViewActive by viewModel.isCreatorViewActive.collectAsStateWithLifecycle()

    val isRemovingBackground by viewModel.isRemovingBackground.collectAsStateWithLifecycle()
    val bgModels by viewModel.bgModels.collectAsStateWithLifecycle()
    val selectedBgModelId by viewModel.selectedBgModelId.collectAsStateWithLifecycle()
    val runningBgModelId by viewModel.runningBgModelId.collectAsStateWithLifecycle()
    val appliedBgModelId by viewModel.appliedBgModelId.collectAsStateWithLifecycle()
    val bgRemovalStatusText by viewModel.bgRemovalStatusText.collectAsStateWithLifecycle()
    val isImportingBgModels by viewModel.isImportingBgModels.collectAsStateWithLifecycle()
    val lastBgQualityScore by viewModel.lastBgQualityScore.collectAsStateWithLifecycle()
    val bgRemovalProgress by viewModel.bgRemovalProgress.collectAsStateWithLifecycle()
    val compatibilityReports by viewModel.compatibilityReports.collectAsStateWithLifecycle()
    val checkingCompatibilityModelId by viewModel.checkingCompatibilityModelId.collectAsStateWithLifecycle()
    val drawState by viewModel.drawState.collectAsStateWithLifecycle()
    val activeDrawingLayerId by viewModel.activeDrawingLayerId.collectAsStateWithLifecycle()
    val activeDrawingBitmap by viewModel.activeDrawingBitmap.collectAsStateWithLifecycle()
    val activeDrawStrokePoints by viewModel.activeDrawStrokePoints.collectAsStateWithLifecycle()
    val drawPreviewRevision by viewModel.drawPreviewRevision.collectAsStateWithLifecycle()
    val eraserState by viewModel.eraserState.collectAsStateWithLifecycle()
    val eraserTargetBitmap by viewModel.eraserTargetBitmap.collectAsStateWithLifecycle()
    val eraserMaskBitmap by viewModel.eraserMaskBitmap.collectAsStateWithLifecycle()
    val layerCropState by viewModel.layerCropState.collectAsStateWithLifecycle()
    val layerCropBitmap by viewModel.layerCropBitmap.collectAsStateWithLifecycle()

    var showTopAddMenu by remember { mutableStateOf(false) }
    var inspectingSavedItem by remember { mutableStateOf<SavedMediaItem?>(null) }
    var inspectingCompatModelId by remember { mutableStateOf<String?>(null) }
    var pendingHideTab by remember { mutableStateOf<Pair<String, String>?>(null) }

    val density = LocalDensity.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isInlineTextEditing) {
        if (!isInlineTextEditing) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    // Multi-stage Android Back behavior: never quit app directly when panels/options are open
    BackHandler {
        when {
            pendingHideTab != null -> {
                pendingHideTab = null
            }
            isEyedropperActive -> {
                viewModel.setEyedropperActive(false)
            }
            isEditingFillMedia -> {
                viewModel.setEditingFillMedia(false)
            }
            inspectingCompatModelId != null -> {
                inspectingCompatModelId = null
            }
            inspectingSavedItem != null -> {
                inspectingSavedItem = null
            }
            exportFeedback is ExportFeedbackState.Success -> {
                viewModel.clearExportFeedback()
            }
            exportCropSession !is ExportCropSessionState.Idle -> {
                if (exportFeedback !is ExportFeedbackState.Exporting) {
                    viewModel.cancelSaveCropMode()
                }
            }
            isInlineTextEditing -> {
                viewModel.confirmTextBox()
                focusManager.clearFocus()
                keyboardController?.hide()
            }
            showTopAddMenu -> showTopAddMenu = false
            showProjectsDrawer -> {
                viewModel.setShowProjectsDrawer(false)
            }
            showLayersDrawer -> {
                viewModel.setShowLayersDrawer(false)
            }
            activeToolDrawer == ToolDrawerTab.OUTLINE && activeOutlineDetailMode != null -> {
                viewModel.closeOutlineEffectDetail()
            }
            activeToolDrawer == ToolDrawerTab.DRAW && drawState.activePopup != DrawPopupPanel.NONE -> {
                viewModel.dismissDrawPopup()
            }
            activeToolDrawer == ToolDrawerTab.ERASER -> {
                viewModel.cancelEraserWorkspace()
            }
            activeToolDrawer == ToolDrawerTab.CROP -> {
                viewModel.cancelCropWorkspace()
            }
            activeToolDrawer != ToolDrawerTab.NONE -> {
                viewModel.closeToolDrawer()
            }
            isZoomMode -> {
                viewModel.setZoomMode(false)
            }
            document.selectedLayerId != null || document.effectiveSelectionOrder.isNotEmpty() -> {
                viewModel.selectLayer(null)
            }
            else -> {
                viewModel.saveProjectToHistory(silent = true)
                onNavigateBack()
            }
        }
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    LaunchedEffect(exportFeedback) {
        val fb = exportFeedback
        if (fb is ExportFeedbackState.Success && fb.shareImmediately) {
            val shareUri = viewModel.mediaManager.getShareUri(fb.file)
            val mime = if (fb.file.extension.equals("jpg", true)) "image/jpeg" else "image/png"
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share"))
            viewModel.clearExportFeedback()
        }
    }

    val selectedLayer = StudioViewModel.findLayerRecursive(document.layers, document.selectedLayerId)
    val isGroupTextMode = StudioViewModel.isTextGroupLayer(selectedLayer)
    val isGroupPhotoMode = StudioViewModel.isPhotoGroupLayer(selectedLayer)
    val selectedTextLayer = (selectedLayer as? TextLayer)
        ?: if (isGroupTextMode) StudioViewModel.representativeTextLayer(selectedLayer) else null
    val selectedImageLayer = (selectedLayer as? ImageLayer)
        ?: if (isGroupPhotoMode) StudioViewModel.representativeImageLayer(selectedLayer)
        else document.layers.filterIsInstance<ImageLayer>().lastOrNull()
    val activeFont = fonts.firstOrNull { it.id == (selectedTextLayer?.fontId ?: selectedFontId) }
    val motionSpecs = rememberUiMotionSpecs()

    val styleColors = StudioStyleTheme.colors

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val deviceEnv = rememberDeviceEnvironment(maxWidth.value, maxHeight.value)
        Box(modifier = Modifier.fillMaxSize()) {
            if (isCreatorViewActive) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(settings.creatorViewColorArgb.toInt()))
                )
            } else {
                StudioAtmosphericBackground {}
            }

            var rootOriginInRoot by remember { mutableStateOf(Offset.Zero) }
            var canvasRightInRoot by remember { mutableFloatStateOf(0f) }
            var canvasTopInRoot by remember { mutableFloatStateOf(0f) }
            var canvasBottomInRoot by remember { mutableFloatStateOf(0f) }
            var topBarHeightPx by remember { mutableFloatStateOf(0f) }
            var layersBtnOffset by remember { mutableStateOf(Offset.Zero) }
            var layersBtnDragged by remember { mutableStateOf(false) }
            var layersBtnSize by remember { mutableStateOf(IntSize.Zero) }
            var canvasViewportSizePx by remember { mutableStateOf(360f to 360f) }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (isCreatorViewActive) Color(settings.creatorViewColorArgb.toInt())
                        else Color.Transparent
                    )
                    .onGloballyPositioned { coords ->
                        rootOriginInRoot = coords.positionInRoot()
                    }
                    .detectUnconsumedTap(key = "editor_theme_bg") {
                        viewModel.onEmptyCanvasAreaTapped()
                    }
                    .testTag("editor_root_theme_background")
            ) {
                val availW = maxWidth
                val availH = maxHeight
                val availWpx = with(density) { availW.toPx() }
                val availHpx = with(density) { availH.toPx() }
                val topBarHeightDp = with(density) { topBarHeightPx.toDp() }
                val isInTextMode = isInlineTextEditing || selectedLayer is TextLayer || isGroupTextMode ||
                    (document.selectedLayerId == null && (draftText.isNotBlank() || activeToolDrawer == ToolDrawerTab.FONT))
                val isPhotoSelected = selectedLayer is ImageLayer || isGroupPhotoMode
                val visibleBottomToolCount = when {
                    isInTextMode -> listOf("dock_font", "dock_color", "dock_format", "dock_outline", "dock_spacing", "dock_texture", "dock_stretch")
                    isPhotoSelected -> listOf("dock_color", "dock_adjust", "dock_texture", "dock_outline", "dock_stretch", "dock_draw")
                    selectedLayer is GroupLayer -> emptyList()
                    else -> listOf("dock_photo", "dock_text_plus", "dock_draw")
                }.count { it !in settings.hiddenTabIds }
                val isTopTabDrawerOpen = activeToolDrawer == ToolDrawerTab.REMOVE ||
                    activeToolDrawer == ToolDrawerTab.POSITION
                val isDrawModeActive = activeToolDrawer == ToolDrawerTab.DRAW
                val hideBottomDockArea = isTopTabDrawerOpen || isDrawModeActive
                val bottomBarReserveDp = when {
                    isTopTabDrawerOpen -> 16.dp
                    isDrawModeActive -> 148.dp
                    visibleBottomToolCount > 4 -> 138.dp
                    else -> 96.dp
                }
                val maxSafeDrawerHeight = (availH - topBarHeightDp - bottomBarReserveDp - 24.dp).coerceAtLeast(96.dp)
                val dockedPanelHeight = when (activeToolDrawer) {
                    ToolDrawerTab.POSITION -> (availH * 0.34f).coerceIn(206.dp, 252.dp)
                    ToolDrawerTab.FORMAT -> (availH * 0.24f).coerceIn(148.dp, 180.dp)
                    ToolDrawerTab.OUTLINE -> (availH * 0.39f).coerceIn(232.dp, 300.dp)
                    ToolDrawerTab.REMOVE -> (availH * 0.42f).coerceIn(244.dp, 320.dp)
                    else -> (availH * 0.25f).coerceIn(156.dp, 192.dp)
                }.coerceAtMost(maxSafeDrawerHeight)

                // Main Vertical Layout: Fixed Top Tab Bar -> Bounded Middle Canvas (+ Floating Drawers) -> Fixed Bottom Tab Bar
                Column(modifier = Modifier.fillMaxSize()) {
                    // Slot 1: Top Tab Bar
                    val topBarInk = if (styleColors.isDark) Color.White else Color.Black
                    Surface(
                        color = Color.Transparent,
                        contentColor = topBarInk,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { topBarHeightPx = it.height.toFloat() }
                            .graphicsLayer { alpha = if (isCreatorViewActive) 0f else 1f }
                            .glassSurface(
                                shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
                                strong = true,
                                tintOverride = if (styleColors.isDark) {
                                    MinimalistRoyalBlue.copy(alpha = 0.66f)
                                } else {
                                    styleColors.glassFillStrong
                                },
                                borderWidth = 1.dp
                            )
                            .testTag("top_tab_bar_container")
                            .then(if (!isCreatorViewActive) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                        ) {
                            val hasSelection = selectedLayer != null
                            val topControls = buildList {
                                if (deviceEnv.needsInAppBackButton) {
                                    add(
                                        TopBarControlSpec(
                                            id = "top_back",
                                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                            label = "Back",
                                            tag = "top_back_button",
                                            onClick = {
                                                viewModel.saveProjectToHistory(silent = true)
                                                onNavigateBack()
                                            }
                                        )
                                    )
                                }
                                add(
                                    TopBarControlSpec(
                                        id = "top_add",
                                        icon = Icons.Rounded.Add,
                                        label = "Add",
                                        tag = "top_add_button",
                                        onClick = { showTopAddMenu = true },
                                        dropdownContent = {
                                            DropdownMenu(
                                                expanded = showTopAddMenu,
                                                onDismissRequest = { showTopAddMenu = false },
                                                modifier = Modifier.testTag("top_add_menu")
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text("Text") },
                                                    leadingIcon = { Icon(Icons.Rounded.Title, contentDescription = null) },
                                                    modifier = Modifier.testTag("top_add_text_option"),
                                                    onClick = {
                                                        showTopAddMenu = false
                                                        viewModel.startNewTextDraft()
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Image") },
                                                    leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                                                    modifier = Modifier.testTag("top_add_image_option"),
                                                    onClick = {
                                                        showTopAddMenu = false
                                                        onPickPhotosDirect()
                                                    }
                                                )
                                            }
                                        }
                                    )
                                )
                                add(
                                    TopBarControlSpec(
                                        id = "top_undo",
                                        icon = Icons.AutoMirrored.Rounded.Undo,
                                        label = "Undo",
                                        enabled = canUndo,
                                        tag = "undo_button",
                                        onClick = { viewModel.undo() }
                                    )
                                )
                                add(
                                    TopBarControlSpec(
                                        id = "top_redo",
                                        icon = Icons.AutoMirrored.Rounded.Redo,
                                        label = "Redo",
                                        enabled = canRedo,
                                        tag = "redo_button",
                                        onClick = { viewModel.redo() }
                                    )
                                )
                                add(
                                    TopBarControlSpec(
                                        id = "top_save",
                                        icon = Icons.Rounded.Save,
                                        label = "Save",
                                        tag = "save_project_button",
                                        onClick = { viewModel.openSaveCropMode() }
                                    )
                                )
                                add(
                                    TopBarControlSpec(
                                        id = "top_remove",
                                        icon = Icons.Rounded.AutoFixHigh,
                                        label = "REMOVE",
                                        enabled = true,
                                        highlighted = isRemovingBackground || activeToolDrawer == ToolDrawerTab.REMOVE,
                                        highlightColor = StudioAmber,
                                        tag = "top_tool_remove",
                                        onClick = { viewModel.onTopRemoveTabClicked() }
                                    )
                                )
                                add(
                                    TopBarControlSpec(
                                        id = "top_crop",
                                        icon = Icons.Rounded.Crop,
                                        label = "Crop",
                                        enabled = hasSelection,
                                        highlighted = activeToolDrawer == ToolDrawerTab.CROP,
                                        highlightColor = StudioAmber,
                                        tag = "top_tool_crop",
                                        onClick = { viewModel.openCropWorkspace(density = density.density) }
                                    )
                                )
                                add(
                                    TopBarControlSpec(
                                        id = "top_position",
                                        icon = Icons.Rounded.OpenWith,
                                        label = "Position",
                                        enabled = hasSelection,
                                        highlighted = activeToolDrawer == ToolDrawerTab.POSITION,
                                        highlightColor = StudioAmber,
                                        tag = "top_tool_position",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.POSITION) }
                                    )
                                )
                                add(
                                    TopBarControlSpec(
                                        id = "top_eraser",
                                        icon = Icons.Rounded.AutoFixOff,
                                        label = "Eraser",
                                        enabled = hasSelection,
                                        highlighted = activeToolDrawer == ToolDrawerTab.ERASER,
                                        highlightColor = StudioAmber,
                                        tag = "top_tool_eraser",
                                        onClick = { viewModel.openEraserWorkspace(density = density.density) }
                                    )
                                )
                            }.filter { it.id !in settings.hiddenTabIds }

                            if (topControls.isNotEmpty()) {
                                TopUnifiedToolPager(
                                    controls = topControls,
                                    onRequestHideTab = { id, lbl -> pendingHideTab = id to lbl }
                                )
                            }
                        }
                    }

                    // Lower Workspace: Canvas Viewport + Bottom Dock, with integrated REMOVE/WEB full workspace overlays
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                    // Slot 2: Canvas Viewport filling the exact empty space strictly between Top Bar and Bottom Tab Bar
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clipToBounds()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { coords ->
                                    val pos = coords.positionInRoot()
                                    canvasRightInRoot = pos.x + coords.size.width
                                    canvasTopInRoot = pos.y
                                    canvasBottomInRoot = pos.y + coords.size.height
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            val activePreviewMode = if (activeToolDrawer == ToolDrawerTab.OUTLINE) activeOutlineDetailMode else null
                            val activeDraftForSelection = if (activePreviewMode != null && selectedLayer != null) {
                                outlineDraftAccents[selectedLayer.id]
                            } else null
                            val canvasDocument = remember(document, activePreviewMode, selectedLayer?.id, activeDraftForSelection) {
                                if (activePreviewMode != null && selectedLayer != null && activeDraftForSelection != null) {
                                    document.copy(
                                        layers = StudioViewModel.mapLayerRecursive(document.layers, selectedLayer.id) { target ->
                                            StudioViewModel.mapLeafLayersWithinTarget(target) { layer ->
                                                layer.withFilterStyle(
                                                    effectStyle = layer.effectStyle.copy(
                                                        accent = layer.effectStyle.accent.overlayEffectFrom(activeDraftForSelection, activePreviewMode)
                                                    )
                                                )
                                            }
                                        }
                                    )
                                } else {
                                    document
                                }
                            }

                            EditorCanvasViewport(
                                document = canvasDocument,
                                imageBitmaps = imageBitmaps,
                                fontRenderEngine = viewModel.fontRenderEngine,
                                isZoomMode = isZoomMode,
                                isCropMode = false,
                                isStretchMode = activeToolDrawer == ToolDrawerTab.STRETCH,
                                isPositionMode = activeToolDrawer == ToolDrawerTab.POSITION,
                                isEditingFillMedia = isEditingFillMedia,
                                isCreatorViewActive = isCreatorViewActive,
                                creatorViewMaskColorArgb = settings.creatorViewColorArgb,
                                transformLocks = transformLocks,
                                snapGuides = snapGuides,
                                canvasZoom = canvasZoom,
                                canvasPan = canvasPan,
                                isEyedropperActive = isEyedropperActive,
                                draftText = draftText,
                                draftTextStyle = draftTextStyle,
                                isDraftTextPreview = (isInlineTextEditing || activeToolDrawer == ToolDrawerTab.FONT || draftText.isNotBlank()) && document.selectedLayerId == null,
                                onCanvasViewportTransform = { zoomDelta, dx, dy ->
                                    viewModel.updateCanvasViewportTransform(zoomDelta, dx, dy)
                                },
                                onSelectLayer = { viewModel.selectLayer(it) },
                                onLayerTapped = { viewModel.onCanvasLayerTapped(it) },
                                onLayerDoubleTapped = { viewModel.onCanvasLayerDoubleTapped(it) },
                                onEmptyCanvasTap = { viewModel.onEmptyCanvasAreaTapped() },
                                onDeleteLayer = { viewModel.deleteLayer(it) },
                                onDuplicateLayer = { viewModel.duplicateLayer(it) },
                                onFlipHorizontalLayer = { viewModel.flipLayerHorizontal(it) },
                                onTransformLayer = { id, dx, dy, sc, rot, sx, sy ->
                                    val liveDoc = viewModel.document.value
                                    if (liveDoc.selectedLayerId == id || id in liveDoc.effectiveSelectionOrder) {
                                        viewModel.transformLayerTransient(id, dx, dy, sc, rot, sx, sy)
                                    }
                                },
                                onPinchZoomAnchored = { id, sc, fxNorm, fyNorm, panDx, panDy ->
                                    val liveDoc = viewModel.document.value
                                    if (liveDoc.selectedLayerId == id || id in liveDoc.effectiveSelectionOrder) {
                                        viewModel.transformLayerPinchZoomAnchoredTransient(
                                            layerId = id,
                                            scaleFactor = sc,
                                            focalRelCanvasXNorm = fxNorm,
                                            focalRelCanvasYNorm = fyNorm,
                                            panDxNorm = panDx,
                                            panDyNorm = panDy
                                        )
                                    }
                                },
                                onAnchoredStretch = { id, sx, sy, sdx, sdy, bw, bh, cw, ch, aox, aoy ->
                                    val liveDoc = viewModel.document.value
                                    if (liveDoc.selectedLayerId == id || id in liveDoc.effectiveSelectionOrder) {
                                        viewModel.transformLayerAnchoredStretch(id, sx, sy, sdx, sdy, bw, bh, cw, ch, aox, aoy)
                                    }
                                },
                                onTextWidthReflow = { id, signX, sdx, bw, cw, ch ->
                                    val liveDoc = viewModel.document.value
                                    if (liveDoc.selectedLayerId == id || id in liveDoc.effectiveSelectionOrder) {
                                        viewModel.updateSelectedTextWrapWidthTransient(id, signX, sdx, bw, cw, ch)
                                    }
                                },
                                onTextLetterSpacingDrag = { id, deltaEm ->
                                    val liveDoc = viewModel.document.value
                                    if (liveDoc.selectedLayerId == id || id in liveDoc.effectiveSelectionOrder) {
                                        viewModel.updateTextLetterSpacingTransient(id, deltaEm)
                                    }
                                },
                                onTransformFillMedia = { dx, dy, sc, rot, fxRatio, fyRatio ->
                                    viewModel.transformSelectedLayerFillMediaTransient(dx, dy, sc, rot, fxRatio, fyRatio)
                                },
                                onBeginTransformTransaction = { viewModel.beginTransformTransaction() },
                                onEndTransformTransaction = { viewModel.endTransformTransaction() },
                                onUpdateCropTransient = { viewModel.updateSelectedLayerCropTransient(it) },
                                onCommitCrop = { viewModel.updateSelectedLayerCrop(it) },
                                onEyedropperTap = { nx, ny ->
                                    scope.launch {
                                        val vpW = canvasViewportSizePx.first.coerceAtLeast(1f)
                                        val vpH = canvasViewportSizePx.second.coerceAtLeast(1f)
                                        val vpRatio = (vpW / vpH).coerceIn(0.1f, 10f)
                                        val bmp = viewModel.mediaManager.renderProjectToBitmap(
                                            document = document,
                                            fontRenderEngine = viewModel.fontRenderEngine,
                                            targetWidth = 360,
                                            targetHeight = (360f / vpRatio).roundToInt().coerceIn(120, 1200)
                                        )
                                        val px = (nx * (bmp.width - 1)).roundToInt().coerceIn(0, bmp.width - 1)
                                        val py = (ny * (bmp.height - 1)).roundToInt().coerceIn(0, bmp.height - 1)
                                        val sampled = bmp.getPixel(px, py)
                                        bmp.recycle()
                                        if (android.graphics.Color.alpha(sampled) > 0) {
                                            viewModel.applyEyedropperColor(sampled)
                                        } else {
                                            viewModel.setEyedropperActive(false)
                                        }
                                    }
                                },
                                onCanvasViewportSizeChanged = { w, h ->
                                    canvasViewportSizePx = w to h
                                    viewModel.updateCanvasViewportSize(w, h)
                                },
                                isDrawMode = isDrawModeActive,
                                activeDrawingLayerId = activeDrawingLayerId,
                                activeDrawingBitmap = activeDrawingBitmap,
                                activeDrawState = drawState,
                                activeDrawStrokePoints = activeDrawStrokePoints,
                                drawPreviewRevision = drawPreviewRevision,
                                drawBitmapWidthScale = activeDrawingBitmap?.let { viewModel.computeDrawBitmapWidthScale(it) } ?: 1f,
                                onDrawStrokeStart = { nx, ny -> viewModel.onDrawStrokeStart(nx, ny) },
                                onDrawStrokeMove = { nx, ny -> viewModel.onDrawStrokeMove(nx, ny) },
                                onDrawStrokeEnd = { viewModel.onDrawStrokeEnd() },
                                onDrawStrokeCancel = { viewModel.onDrawStrokeCancel() },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        if (activeToolDrawer == ToolDrawerTab.FONT) {
                            val floatingShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                            val floatingFontHeight = (availH * 0.42f)
                                .coerceIn(230.dp, 330.dp)
                                .coerceAtMost((availH - topBarHeightDp - bottomBarReserveDp - 24.dp).coerceAtLeast(180.dp))

                            CollapsibleBottomDrawerSurface(
                                drawerKey = activeToolDrawer,
                                expandedHeight = floatingFontHeight,
                                shape = floatingShape,
                                modifier = Modifier.align(Alignment.BottomCenter)
                            ) {
                                FontBrowserToolPanel(
                                    selectedTextLayer = selectedTextLayer,
                                    draftStyle = draftTextStyle,
                                    fonts = fonts,
                                    fontsRecentToOld = fontsRecentToOld,
                                    selectedFontId = selectedFontId,
                                    emojiSourceMode = document.emojiSourceMode,
                                    appEmojiFontId = document.appEmojiFontId,
                                    renderEngine = viewModel.fontRenderEngine,
                                    onSelectFont = { viewModel.applyFontGloballyAndToSelection(it) },
                                    onSelectEmojiSourceMode = { viewModel.setEmojiSourceMode(it) },
                                    onSelectAppEmojiFont = { viewModel.setAppEmojiFont(it) },
                                    onUpdateTextSize = { sz ->
                                        viewModel.updateSelectedTextLayerTransient { it.copy(fontSizeSp = sz) }
                                    },
                                    onUpdateTextSizeFinished = {
                                        viewModel.endTransformTransaction()
                                    },
                                    onImportFontsClick = onImportFontsClick,
                                    onImportArchiveClick = onImportArchiveClick,
                                    onOpenFullFontLibrary = onOpenFontLibrary,
                                    importProgress = fontImportProgress,
                                    onDeleteFont = { viewModel.deleteImportedFont(it) },
                                    onClearImportStatus = { viewModel.fontRepository.clearImportProgressMessage() },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                )
                            }
                        }

                        if (activeToolDrawer == ToolDrawerTab.REMOVE) {
                            val removeShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                            CollapsibleBottomDrawerSurface(
                                drawerKey = activeToolDrawer,
                                expandedHeight = dockedPanelHeight,
                                shape = removeShape,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .imePadding()
                                    .navigationBarsPadding()
                            ) {
                                BgRemoveToolPanel(
                                    models = bgModels,
                                    selectedModelId = selectedBgModelId,
                                    runningModelId = runningBgModelId,
                                    appliedModelId = appliedBgModelId,
                                    isRemoving = isRemovingBackground,
                                    isImporting = isImportingBgModels,
                                    hasSelectedImage = selectedLayer is ImageLayer,
                                    statusText = bgRemovalStatusText,
                                    qualityScore = lastBgQualityScore,
                                    bgRemovalProgress = bgRemovalProgress,
                                    compatibilityReports = compatibilityReports,
                                    onImportClick = onImportBgModelsClick,
                                    onProcessOrApplyClick = { viewModel.applyOrProcessSelectedBgModel() },
                                    onCancelClick = { viewModel.cancelBgRemoval() },
                                    onSelectModel = { viewModel.selectBgRemovalModel(it) },
                                    onCycleNormalization = { viewModel.cycleBgModelNormalization(it) },
                                    onDeleteModel = { viewModel.deleteImportedBgModel(it) },
                                    onInspectCompatibility = { modelId ->
                                        viewModel.inspectModelCompatibility(modelId)
                                        inspectingCompatModelId = modelId
                                    },
                                    onOpenEraserClick = { viewModel.openBgRemoveEraserWorkspace(density = density.density) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                )
                            }
                        }

                        // Docked Tool Option Panel floating at the bottom edge of the middle canvas Box
                        if (activeToolDrawer != ToolDrawerTab.NONE &&
                            activeToolDrawer != ToolDrawerTab.TEXT &&
                            activeToolDrawer != ToolDrawerTab.FONT &&
                            activeToolDrawer != ToolDrawerTab.THREE_D &&
                            activeToolDrawer != ToolDrawerTab.LINE_SPACING &&
                            activeToolDrawer != ToolDrawerTab.REMOVE &&
                            activeToolDrawer != ToolDrawerTab.DRAW &&
                            activeToolDrawer != ToolDrawerTab.ERASER &&
                            activeToolDrawer != ToolDrawerTab.CROP
                        ) {
                            val dockedShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                            CollapsibleBottomDrawerSurface(
                                drawerKey = activeToolDrawer,
                                expandedHeight = dockedPanelHeight,
                                shape = dockedShape,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .then(
                                        if (isTopTabDrawerOpen) Modifier.imePadding().navigationBarsPadding()
                                        else Modifier
                                    )
                            ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .verticalScroll(rememberScrollState())
                                            .padding(top = 2.dp, bottom = 8.dp)
                                    ) {
                                    when (activeToolDrawer) {
                                        ToolDrawerTab.COLOR -> {
                                            ColorToolPanel(
                                                selectedLayer = selectedLayer,
                                                onSetColorTransient = { viewModel.setSelectedLayerColorTransient(it) },
                                                onCommitColor = { viewModel.applyColorToSelectedLayer(it) },
                                                onLaunchFloatingEyedropper = {
                                                    viewModel.startEyedropper(EyedropperTarget.SELECTED_LAYER)
                                                }
                                            )
                                        }
                                        ToolDrawerTab.FORMAT -> {
                                            FormatToolPanel(
                                                selectedLayer = selectedLayer,
                                                onUpdateTextLayer = { transform ->
                                                    viewModel.updateSelectedTextLayer(transform)
                                                },
                                                onApplyTextCase = { mode ->
                                                    viewModel.applyTextCaseMode(mode)
                                                }
                                            )
                                        }
                                        ToolDrawerTab.OUTLINE -> {
                                            val draftAccent = selectedLayer?.id?.let { outlineDraftAccents[it] }
                                            OutlineToolPanel(
                                                selectedLayer = selectedLayer,
                                                draftAccent = draftAccent,
                                                activeDetailMode = activeOutlineDetailMode,
                                                onOpenEffectDetail = { mode, initDefaults ->
                                                    selectedLayer?.id?.let { id ->
                                                        viewModel.openOutlineEffectDetail(id, mode, initDefaults)
                                                    }
                                                },
                                                onCloseEffectDetail = {
                                                    viewModel.closeOutlineEffectDetail()
                                                },
                                                onToggleEffectOpacity = { mode ->
                                                    selectedLayer?.id?.let { id ->
                                                        viewModel.toggleOutlineEffectOpacity(id, mode)
                                                    }
                                                },
                                                onApplyEffect = { mode ->
                                                    selectedLayer?.id?.let { id ->
                                                        viewModel.applyOutlineDraftEffect(id, mode)
                                                    }
                                                },
                                                onUpdateDraftAccent = { transform ->
                                                    selectedLayer?.id?.let { id ->
                                                        viewModel.updateOutlineDraft(id, transform)
                                                    }
                                                },
                                                onLaunchEyedropper = { target -> viewModel.startEyedropper(target) }
                                            )
                                        }
                                        ToolDrawerTab.FONT -> Unit
                                        ToolDrawerTab.PHOTO -> Unit
                                        ToolDrawerTab.SPACING -> {
                                            SpacingToolPanel(
                                                selectedTextLayer = selectedTextLayer,
                                                draftStyle = draftTextStyle,
                                                onUpdateTextLayer = { viewModel.updateSelectedTextLayer(it) },
                                                onUpdateTextLayerTransient = { viewModel.updateSelectedTextLayerTransient(it) },
                                                onEndTransaction = { viewModel.endTransformTransaction() },
                                                onToggleSpacingEnabled = { viewModel.toggleSpacingEnabled(it) },
                                                onResetSpacing = { viewModel.resetSelectedSpacing() },
                                                onDone = { viewModel.closeToolDrawer() }
                                            )
                                        }
                                        ToolDrawerTab.POSITION -> {
                                            PositionToolPanel(
                                                selectedLayer = selectedLayer,
                                                onAlign = { action ->
                                                    viewModel.alignSelectedLayerToCanvas(
                                                        action = action,
                                                        canvasWpx = canvasViewportSizePx.first,
                                                        canvasHpx = canvasViewportSizePx.second,
                                                        density = density.density
                                                    )
                                                },
                                                onFlipHorizontal = { id ->
                                                    viewModel.flipLayerHorizontal(id)
                                                },
                                                onFlipVertical = { id ->
                                                    viewModel.flipLayerVertical(id)
                                                },
                                                onFitToCanvas = {
                                                    viewModel.fitSelectedLayerToCanvas(
                                                        fill = false,
                                                        canvasWpx = canvasViewportSizePx.first,
                                                        canvasHpx = canvasViewportSizePx.second,
                                                        density = density.density
                                                    )
                                                },
                                                onFillCanvas = {
                                                    viewModel.fitSelectedLayerToCanvas(
                                                        fill = true,
                                                        canvasWpx = canvasViewportSizePx.first,
                                                        canvasHpx = canvasViewportSizePx.second,
                                                        density = density.density
                                                    )
                                                }
                                            )
                                        }
                                        ToolDrawerTab.TEXT -> Unit
                                        ToolDrawerTab.ADJUST -> {
                                            val adjustHslPickedColorArgb by viewModel.adjustHslPickedColorArgb.collectAsStateWithLifecycle()
                                            AdjustToolPanel(
                                                selectedImageLayer = selectedImageLayer,
                                                onUpdateAdjustments = { viewModel.updateSelectedImageAdjustments(it) },
                                                onResetAdjustments = { viewModel.resetSelectedImageAdjustments() },
                                                onEndTransaction = { viewModel.endTransformTransaction() },
                                                pickedHslColorArgb = adjustHslPickedColorArgb,
                                                onSelectHslPickedColor = { viewModel.setAdjustHslPickedColor(it) },
                                                onLaunchHslEyedropper = { viewModel.startEyedropper(EyedropperTarget.ADJUST_HSL_COLOR) }
                                            )
                                        }
                                        ToolDrawerTab.ROTATE -> {
                                            RotateTransformPanel(
                                                selectedLayer = selectedLayer,
                                                onRotateBy = { viewModel.rotateSelectedLayerBy(it) },
                                                onSetRotation = { viewModel.setSelectedLayerRotation(it) },
                                                onSetScale = { viewModel.setSelectedLayerScale(it) },
                                                onMoveOrder = { dir ->
                                                    selectedLayer?.let { viewModel.moveLayerOrder(it.id, dir) }
                                                },
                                                onDuplicate = {
                                                    selectedLayer?.let { viewModel.duplicateLayer(it.id) }
                                                },
                                                onEndTransaction = { viewModel.endTransformTransaction() }
                                            )
                                        }
                                        ToolDrawerTab.FILTER -> {
                                            FilterToolPanel(
                                                selectedLayer = selectedLayer,
                                                isEditingFillMedia = isEditingFillMedia,
                                                onSetBlendMode = { viewModel.setSelectedLayerBlendMode(it) },
                                                onUpdateEffectStyleTransient = { transform ->
                                                    viewModel.updateSelectedLayerEffectStyle(transform, transient = true)
                                                },
                                                onSetOpacityTransient = { viewModel.setSelectedLayerOpacity(it) },
                                                onSetFillColor = { viewModel.setSelectedLayerFillColor(it) },
                                                onPickFillMedia = onPickFillMediaDirect,
                                                onSetEditingFillMedia = { viewModel.setEditingFillMedia(it) },
                                                onClearFillMedia = { viewModel.clearSelectedLayerFillMedia() },
                                                onLaunchEyedropper = { target -> viewModel.startEyedropper(target) },
                                                onEndTransaction = { viewModel.endTransformTransaction() }
                                            )
                                        }
                                        ToolDrawerTab.TEXTURE -> {
                                            TextureToolPanel(
                                                selectedLayer = selectedLayer,
                                                imageBitmaps = imageBitmaps,
                                                isEditingFillMedia = isEditingFillMedia,
                                                onPickTexture = onPickFillMediaDirect,
                                                onToggleTextureEnabled = { viewModel.toggleSelectedLayerTextureEnabled() },
                                                onClearTexture = { viewModel.clearSelectedLayerFillMedia() },
                                                onSetEditingFillMedia = { viewModel.setEditingFillMedia(it) },
                                                onUpdateFillStyleTransient = { transform ->
                                                    viewModel.updateSelectedLayerFillStyleTransient(transform)
                                                },
                                                onResetTextureTransform = { viewModel.resetSelectedLayerTextureTransform() },
                                                onEndTransaction = { viewModel.endTransformTransaction() }
                                            )
                                        }
                                        ToolDrawerTab.STRETCH -> {
                                            StretchToolPanel(
                                                selectedLayer = selectedLayer,
                                                stretchLocked = transformLocks.stretchLocked,
                                                canUndo = canUndo,
                                                canRedo = canRedo,
                                                onUndo = { viewModel.undo() },
                                                onRedo = { viewModel.redo() },
                                                onReset = { viewModel.resetSelectedLayerStretch() }
                                            )
                                        }
                                        ToolDrawerTab.LINE_SPACING,
                                        ToolDrawerTab.THREE_D,
                                        ToolDrawerTab.REMOVE,
                                        ToolDrawerTab.DRAW,
                                        ToolDrawerTab.ERASER,
                                        ToolDrawerTab.CROP,
                                        ToolDrawerTab.NONE -> Unit
                                    }
                                }
                            }
                        }

                        // Single-tap outside scrim while Layer Mode is open: bounded strictly inside Canvas Slot 2
                        if (showLayersDrawer) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(Unit) {
                                        detectTapGestures {
                                            viewModel.setShowLayersDrawer(false)
                                        }
                                    }
                                    .testTag("layers_drawer_outside_scrim")
                            )
                        }

                        // Side Layers Drawer strictly clipped inside Canvas Slot 2 (never overlaps top bar or bottom dock)
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showLayersDrawer,
                            enter = slideInHorizontally(animationSpec = tween(motionSpecs.panelEnterMs)) { it },
                            exit = slideOutHorizontally(animationSpec = tween(motionSpecs.panelExitMs)) { it },
                            modifier = Modifier.align(Alignment.CenterEnd)
                        ) {
                            LayersSideDrawer(
                                layers = document.layers,
                                selectedLayerId = document.selectedLayerId,
                                selectionOrder = document.effectiveSelectionOrder,
                                isMultiSelectMode = isMultiSelectMode,
                                imageBitmaps = imageBitmaps,
                                onSelectLayer = { viewModel.selectLayer(it) },
                                onHoldSelectMulti = { viewModel.enterMultiSelectWithLayer(it) },
                                onToggleVisibility = { viewModel.toggleLayerVisibility(it) },
                                onToggleLock = { viewModel.toggleLayerLock(it) },
                                onDuplicateLayer = { viewModel.duplicateLayer(it) },
                                onFlipHorizontal = { viewModel.flipLayerHorizontal(it) },
                                onFlipVertical = { viewModel.flipLayerVertical(it) },
                                onDeleteLayer = { viewModel.deleteLayer(it) },
                                onMoveLayerOrder = { id, dir -> viewModel.moveLayerOrder(id, dir) },
                                onGroupSelected = { viewModel.handleGroupAction() },
                                onMergeLayersToGroup = { ids -> viewModel.mergeLayersToGroup(ids) },
                                onToggleGroupExpanded = { viewModel.toggleGroupExpanded(it) },
                                onUngroupLayer = { viewModel.ungroupLayer(it) },
                                onClose = { viewModel.setShowLayersDrawer(false) },
                                activeToolDrawer = activeToolDrawer,
                                isEditingFillMedia = isEditingFillMedia,
                                onSelectLayerTexture = { viewModel.openTextureEditorForLayer(it) },
                                onToggleLayerTextureVisibility = { viewModel.toggleTextureEnabledForLayer(it) },
                                onClearLayerTexture = { viewModel.clearTextureForLayer(it) },
                                isDrawerOpen = showLayersDrawer,
                                canvasTopInRootPx = canvasTopInRoot,
                                canvasBottomInRootPx = if (canvasBottomInRoot > canvasTopInRoot) canvasBottomInRoot else Float.MAX_VALUE
                            )
                        }
                    } // End Slot 2: middle Canvas + Floating Drawer Box

                    // Slot 3: Fixed Bottom Tab Bar (hidden automatically while a top-bar tab option drawer or draw workspace is open)
                    if (!hideBottomDockArea) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .imePadding()
                            .navigationBarsPadding()
                            .pointerInput(Unit) { detectTapGestures { } }
                            .testTag("bottom_dock_area")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = if (isCreatorViewActive) 0f else 1f }
                        ) {
                        val dockShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                        Surface(
                            color = Color.Transparent,
                            tonalElevation = 0.dp,
                            shape = dockShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .glassSurface(shape = dockShape, strong = true)
                        ) {
                            val dockTools = when {
                                isInTextMode -> listOf(
                                    DockToolSpec(
                                        id = "dock_font",
                                        icon = Icons.Rounded.FontDownload,
                                        label = "Font",
                                        selected = activeToolDrawer == ToolDrawerTab.FONT,
                                        tag = "bottom_tool_font",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.FONT) }
                                    ),
                                    DockToolSpec(
                                        id = "dock_color",
                                        icon = Icons.Rounded.Palette,
                                        label = "Color",
                                        selected = activeToolDrawer == ToolDrawerTab.COLOR,
                                        tag = "bottom_tool_color",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.COLOR) }
                                    ),
                                    DockToolSpec(
                                        id = "dock_format",
                                        icon = Icons.Rounded.FormatBold,
                                        label = "Format",
                                        selected = activeToolDrawer == ToolDrawerTab.FORMAT,
                                        tag = "bottom_tool_format",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.FORMAT) }
                                    ),
                                    DockToolSpec(
                                        id = "dock_outline",
                                        icon = Icons.Rounded.AutoAwesome,
                                        label = "Outline",
                                        selected = activeToolDrawer == ToolDrawerTab.OUTLINE,
                                        tag = "bottom_tool_outline",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.OUTLINE) }
                                    ),
                                    DockToolSpec(
                                        id = "dock_spacing",
                                        icon = Icons.Rounded.SwapHoriz,
                                        label = "Spacing",
                                        selected = activeToolDrawer == ToolDrawerTab.SPACING,
                                        tag = "bottom_tool_spacing",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.SPACING) }
                                    ),
                                    DockToolSpec(
                                        id = "dock_texture",
                                        icon = Icons.Rounded.Texture,
                                        label = "Texture",
                                        selected = activeToolDrawer == ToolDrawerTab.TEXTURE,
                                        tag = "bottom_tool_texture",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.TEXTURE) }
                                    ),
                                    DockToolSpec(
                                        id = "dock_stretch",
                                        icon = Icons.Rounded.AspectRatio,
                                        label = "Stretch",
                                        selected = activeToolDrawer == ToolDrawerTab.STRETCH,
                                        tag = "bottom_tool_stretch",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.STRETCH) }
                                    )
                                )
                                isPhotoSelected -> listOf(
                                    DockToolSpec(
                                        id = "dock_color",
                                        icon = Icons.Rounded.Palette,
                                        label = "Color",
                                        selected = activeToolDrawer == ToolDrawerTab.COLOR,
                                        tag = "bottom_tool_color",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.COLOR) }
                                    ),
                                    DockToolSpec(
                                        id = "dock_adjust",
                                        icon = Icons.Rounded.Tune,
                                        label = "Adjust",
                                        selected = activeToolDrawer == ToolDrawerTab.ADJUST,
                                        tag = "bottom_tool_adjust",
                                        onClick = {
                                            viewModel.ensureImageLayerSelectedForAdjust()
                                            viewModel.openToolDrawer(ToolDrawerTab.ADJUST)
                                        }
                                    ),
                                    DockToolSpec(
                                        id = "dock_texture",
                                        icon = Icons.Rounded.Texture,
                                        label = "Texture",
                                        selected = activeToolDrawer == ToolDrawerTab.TEXTURE,
                                        tag = "bottom_tool_texture",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.TEXTURE) }
                                    ),
                                    DockToolSpec(
                                        id = "dock_outline",
                                        icon = Icons.Rounded.AutoAwesome,
                                        label = "Outline",
                                        selected = activeToolDrawer == ToolDrawerTab.OUTLINE,
                                        tag = "bottom_tool_outline",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.OUTLINE) }
                                    ),
                                    DockToolSpec(
                                        id = "dock_stretch",
                                        icon = Icons.Rounded.AspectRatio,
                                        label = "Stretch",
                                        selected = activeToolDrawer == ToolDrawerTab.STRETCH,
                                        tag = "bottom_tool_stretch",
                                        onClick = { viewModel.openToolDrawer(ToolDrawerTab.STRETCH) }
                                    ),
                                    DockToolSpec(
                                        id = "dock_draw",
                                        icon = Icons.Rounded.Brush,
                                        label = "Draw",
                                        selected = activeToolDrawer == ToolDrawerTab.DRAW,
                                        tag = "bottom_tool_draw",
                                        onClick = { viewModel.enterDrawMode() }
                                    )
                                )
                                selectedLayer is GroupLayer -> emptyList()
                                else -> listOf(
                                    DockToolSpec(
                                        id = "dock_photo",
                                        icon = Icons.Rounded.Image,
                                        label = "Photo",
                                        selected = false,
                                        tag = "bottom_tool_photo",
                                        onClick = onPickPhotosDirect
                                    ),
                                    DockToolSpec(
                                        id = "dock_text_plus",
                                        icon = Icons.Rounded.Title,
                                        label = "Text+",
                                        selected = isInlineTextEditing,
                                        tag = "bottom_tool_text_plus",
                                        onClick = { viewModel.startNewTextDraft() }
                                    ),
                                    DockToolSpec(
                                        id = "dock_draw",
                                        icon = Icons.Rounded.Brush,
                                        label = "Draw",
                                        selected = activeToolDrawer == ToolDrawerTab.DRAW,
                                        tag = "bottom_tool_draw",
                                        onClick = { viewModel.enterDrawMode() }
                                    )
                                )
                            }.filter { it.id !in settings.hiddenTabIds }

                            if (dockTools.isNotEmpty()) {
                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val isCompact = maxWidth < 360.dp
                                    val isExpanded = maxWidth >= 700.dp
                                    val outerPad = when {
                                        isExpanded -> 16.dp
                                        isCompact -> 6.dp
                                        else -> 10.dp
                                    }
                                    val colGap = when {
                                        isExpanded -> 12.dp
                                        isCompact -> 6.dp
                                        else -> 8.dp
                                    }
                                    val gridAvailWidth = (maxWidth - outerPad * 2).coerceAtMost(560.dp)
                                    val cols = 4
                                    val rowsPerPage = 2
                                    val pageCapacity = cols * rowsPerPage
                                    val cellWidth = ((gridAvailWidth - colGap * (cols - 1)) / cols.toFloat()).coerceAtLeast(48.dp)
                                    val cellHeight = (cellWidth * 0.60f).coerceIn(48.dp, 54.dp)
                                    val iconSize = (cellWidth * 0.27f).coerceIn(19.dp, 24.dp)
                                    val labelFontSize = when {
                                        isExpanded -> 12.sp
                                        isCompact -> 10.5.sp
                                        else -> 11.5.sp
                                    }
                                    val pages = dockTools.chunked(pageCapacity)

                                    if (pages.size <= 1) {
                                        BottomDockPageGrid(
                                            pageItems = dockTools,
                                            cols = cols,
                                            rows = rowsPerPage,
                                            cellWidth = cellWidth,
                                            cellHeight = cellHeight,
                                            iconSize = iconSize,
                                            labelFontSize = labelFontSize,
                                            colGap = colGap,
                                            outerPad = outerPad,
                                            holdHideEnabled = false,
                                            onRequestHideTab = { id, lbl -> pendingHideTab = id to lbl }
                                        )
                                    } else {
                                            val realPageCount = pages.size
                                            val virtualCount = realPageCount * 1000
                                            val initialVirtualPage = remember(realPageCount) {
                                                val mid = virtualCount / 2
                                                mid - (mid % realPageCount)
                                            }
                                            val dockPagerState = rememberPagerState(
                                                initialPage = initialVirtualPage,
                                                pageCount = { virtualCount }
                                            )
                                            val currentRealPage = ((dockPagerState.currentPage % realPageCount) + realPageCount) % realPageCount
                                            Column(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                HorizontalPager(
                                                    state = dockPagerState,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .testTag("bottom_tool_pager")
                                                ) { pageIdx ->
                                                    val realPage = ((pageIdx % realPageCount) + realPageCount) % realPageCount
                                                    BottomDockPageGrid(
                                                        pageItems = pages[realPage],
                                                        cols = cols,
                                                        rows = rowsPerPage,
                                                        cellWidth = cellWidth,
                                                        cellHeight = cellHeight,
                                                        iconSize = iconSize,
                                                        labelFontSize = labelFontSize,
                                                        colGap = colGap,
                                                        outerPad = outerPad,
                                                        holdHideEnabled = false,
                                                        onRequestHideTab = { id, lbl -> pendingHideTab = id to lbl }
                                                    )
                                                }
                                                Row(
                                                    modifier = Modifier.padding(bottom = 6.dp, top = 2.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    val dotInk = StudioStyleTheme.colors.ink
                                                    repeat(realPageCount) { dotIdx ->
                                                        val isCur = currentRealPage == dotIdx
                                                        Box(
                                                            modifier = Modifier
                                                                .size(if (isCur) 7.dp else 5.dp)
                                                                .clip(CircleShape)
                                                                .background(
                                                                    if (isCur) dotInk
                                                                    else dotInk.copy(alpha = 0.38f)
                                                                )
                                                                .clickable {
                                                                    val delta = dotIdx - currentRealPage
                                                                    scope.launch {
                                                                        dockPagerState.animateScrollToPage(dockPagerState.currentPage + delta)
                                                                    }
                                                                }
                                                                .testTag("bottom_pager_dot_$dotIdx")
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    } // End if (!hideBottomDockArea)
                    } // End inner Canvas + Bottom Dock Column

                    if (isDrawModeActive) {
                        DrawBottomWorkspace(
                            drawState = drawState,
                            isCreatorViewActive = isCreatorViewActive,
                            onSelectToolMode = { viewModel.setDrawToolMode(it) },
                            onSelectBrushPreset = { viewModel.selectDrawBrushPreset(it) },
                            onBrushSizeChange = { viewModel.setDrawBrushSize(it) },
                            onBrushOpacityChange = { viewModel.setDrawBrushOpacity(it) },
                            onColorChange = { viewModel.setDrawColor(it) },
                            onColorTabChange = { viewModel.setDrawColorTab(it) },
                            onTogglePopup = { viewModel.toggleDrawPopup(it) },
                            onDismissPopup = { viewModel.dismissDrawPopup() },
                            onToggleSlidersVisible = { viewModel.toggleDrawSlidersVisible() },
                            onUpdateStabilizer = { viewModel.updateDrawStabilizer(it) },
                            onCloseDrawMode = { viewModel.closeToolDrawer() },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }

                    } // End Lower Workspace Box
                } // End Main Vertical Layout Column

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = topBarHeightDp + 8.dp)
                )

                // Movable Floating Layers Button in Top-Right Canvas Corner
                if (!isDrawModeActive &&
                    activeToolDrawer != ToolDrawerTab.ERASER &&
                    activeToolDrawer != ToolDrawerTab.CROP &&
                    !showLayersDrawer
                ) {
                    val margin10Px = with(density) { 10.dp.toPx() }
                    val fallbackBtnPx = with(density) { 52.dp.toPx() }
                    val lW = if (layersBtnSize.width > 0) layersBtnSize.width.toFloat() else fallbackBtnPx
                    val lH = if (layersBtnSize.height > 0) layersBtnSize.height.toFloat() else fallbackBtnPx
                    val canvasRightLocal = if (canvasRightInRoot > 0f) (canvasRightInRoot - rootOriginInRoot.x) else availWpx
                    val canvasTopLocal = maxOf((canvasTopInRoot - rootOriginInRoot.y).coerceAtLeast(0f), topBarHeightPx)
                    val canvasBottomLocal = if (canvasBottomInRoot > 0f) {
                        (canvasBottomInRoot - rootOriginInRoot.y).coerceIn(canvasTopLocal, availHpx)
                    } else availHpx

                    val defaultLayersPos = Offset(
                        x = (canvasRightLocal - lW - margin10Px).coerceIn(0f, (availWpx - lW).coerceAtLeast(0f)),
                        y = (canvasTopLocal + margin10Px).coerceIn(
                            canvasTopLocal,
                            (canvasBottomLocal - lH - margin10Px).coerceAtLeast(canvasTopLocal)
                        ).coerceIn(0f, (availHpx - lH).coerceAtLeast(0f))
                    )

                val effectiveLayersPos = if (layersBtnDragged) {
                    Offset(
                        layersBtnOffset.x.coerceIn(0f, (availWpx - lW).coerceAtLeast(0f)),
                        layersBtnOffset.y.coerceIn(0f, (availHpx - lH).coerceAtLeast(0f))
                    )
                } else defaultLayersPos

                FloatingCanvasCornerButton(
                    icon = Icons.Rounded.Layers,
                    label = "Layers",
                    highlighted = showLayersDrawer,
                    tag = "top_layers_button",
                    modifier = Modifier
                        .offset { IntOffset(effectiveLayersPos.x.roundToInt(), effectiveLayersPos.y.roundToInt()) }
                        .onSizeChanged { layersBtnSize = it }
                        .graphicsLayer { alpha = if (isCreatorViewActive) 0f else 1f }
                        .pointerInput(availWpx, availHpx) {
                            detectDragGestures(
                                onDragStart = {
                                    if (!layersBtnDragged) {
                                        layersBtnOffset = defaultLayersPos
                                        layersBtnDragged = true
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val w = if (layersBtnSize.width > 0) layersBtnSize.width.toFloat() else fallbackBtnPx
                                    val h = if (layersBtnSize.height > 0) layersBtnSize.height.toFloat() else fallbackBtnPx
                                    layersBtnOffset = Offset(
                                        x = (layersBtnOffset.x + dragAmount.x).coerceIn(0f, (availWpx - w).coerceAtLeast(0f)),
                                        y = (layersBtnOffset.y + dragAmount.y).coerceIn(0f, (availHpx - h).coerceAtLeast(0f))
                                    )
                                }
                            )
                        },
                    onClick = { viewModel.toggleLayersDrawer() }
                )
            }

            // Floating 1.3-Second Long-Press Hide Tab Prompt
            val hidePromptTarget = pendingHideTab
            if (hidePromptTarget != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { pendingHideTab = null },
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .widthIn(min = 250.dp, max = 340.dp)
                            .glassSurface(shape = RoundedCornerShape(22.dp), strong = true)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                            .testTag("hide_tab_prompt")
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Hide \"${hidePromptTarget.second}\"?",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "You can unhide it anytime from 3-Dot Menu → Settings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { pendingHideTab = null },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = studioOutlinedButtonColors(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hide_tab_cancel_button")
                                ) {
                                    Text("Not")
                                }
                                Button(
                                    onClick = {
                                        viewModel.hideTab(hidePromptTarget.first)
                                        pendingHideTab = null
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hide_tab_confirm_button")
                                ) {
                                    Text("Hide", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            // Right-Half Vertical Side My Projects Drawer (Auto-backups current project on switch)
            AnimatedVisibility(
                visible = showProjectsDrawer,
                enter = slideInHorizontally(animationSpec = tween(motionSpecs.panelEnterMs)) { it },
                exit = slideOutHorizontally(animationSpec = tween(motionSpecs.panelExitMs)) { it },
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                MyProjectsSideDrawer(
                    projects = projectHistory,
                    currentProjectId = document.id,
                    onSelectProject = { targetId ->
                        scope.launch { viewModel.switchProjectInEditor(targetId) }
                    },
                    onClose = { viewModel.setShowProjectsDrawer(false) }
                )
            }
        }

        if (exportCropSession !is ExportCropSessionState.Idle) {
            ExportCropOverlay(
                cropSessionState = exportCropSession,
                exportFeedback = exportFeedback,
                onCancel = { viewModel.cancelSaveCropMode() },
                onSaveCropped = { cropRect -> viewModel.commitCropAndExportPng(cropRect, shareImmediately = false) },
                onPreviewCropped = { cropRect -> viewModel.renderPreSaveCropPreview(cropRect) },
                onShareCropped = { cropRect -> viewModel.commitCropAndExportPng(cropRect, shareImmediately = true) }
            )
        }

        val fbSuccess = exportFeedback as? ExportFeedbackState.Success
        if (fbSuccess != null && !fbSuccess.shareImmediately) {
            ExportSavedCompletionDialog(
                successState = fbSuccess,
                onDone = { viewModel.clearExportFeedback() },
                onView = {
                    val file = fbSuccess.file
                    val item = SavedMediaItem(
                        id = "file:${file.absolutePath}",
                        filePath = file.absolutePath,
                        contentUriString = null,
                        displayName = file.name,
                        width = fbSuccess.width.coerceAtLeast(1),
                        height = fbSuccess.height.coerceAtLeast(1),
                        sizeBytes = file.length(),
                        formatLabel = if (file.extension.equals("jpg", true)) "JPG" else "PNG",
                        modifiedAtMillis = file.lastModified()
                    )
                    viewModel.clearExportFeedback()
                    inspectingSavedItem = item
                }
            )
        }

        val inspectItem = inspectingSavedItem
        if (inspectItem != null) {
            SavedMediaInspector(
                item = inspectItem,
                onClose = { inspectingSavedItem = null },
                onShare = {
                    val shareUri = viewModel.mediaManager.getShareUriForSavedMedia(inspectItem)
                    if (shareUri != null) {
                        val mime = if (inspectItem.formatLabel.equals("JPG", true)) "image/jpeg" else "image/png"
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = mime
                            putExtra(Intent.EXTRA_STREAM, shareUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share"))
                    }
                }
            )
        }

        val compatReport = inspectingCompatModelId?.let { targetId ->
            compatibilityReports[targetId]
        }
        if (compatReport != null) {
            CompatibilityReportDialog(
                report = compatReport,
                isRunningCheck = checkingCompatibilityModelId == compatReport.modelId,
                onRunFullCheck = { viewModel.runFullCompatibilityCheckForModel(compatReport.modelId) },
                onDismiss = { inspectingCompatModelId = null }
            )
        }

        if (isEyedropperActive) {
            FloatingEyedropperOverlay(
                onPickColor = { argbInt -> viewModel.applyEyedropperColor(argbInt) },
                onCancel = { viewModel.setEyedropperActive(false) }
            )
        }

        val pendingPhoto = pendingCropQueue.firstOrNull()
        if (pendingPhoto != null) {
            PendingPhotoCropOverlay(
                pendingPhoto = pendingPhoto,
                onDelete = { viewModel.discardCurrentPendingCrop() },
                onDone = { crop, shape -> viewModel.commitCurrentPendingCrop(crop, shape) }
            )
        }

        if (isInlineTextEditing) {
            val activeText = selectedTextLayer?.text ?: draftText
            val activeStyle = selectedTextLayer ?: draftTextStyle
            val activeAlign = activeStyle.align
            val initialSnapshot = remember(selectedTextLayer?.id) { activeText to activeAlign }
            FullScreenTextInputOverlay(
                text = activeText,
                textStyleLayer = activeStyle,
                emojiSourceMode = document.emojiSourceMode,
                appEmojiFontId = document.appEmojiFontId,
                fontRenderEngine = viewModel.fontRenderEngine,
                align = activeAlign,
                focusRequester = focusRequester,
                onTextChange = { viewModel.updateSelectedTextTransient(it) },
                onToggleAlign = {
                    val nextAlign = when (activeAlign) {
                        TextAlignOption.CENTER -> TextAlignOption.LEFT
                        TextAlignOption.LEFT -> TextAlignOption.RIGHT
                        TextAlignOption.RIGHT -> TextAlignOption.CENTER
                    }
                    viewModel.updateSelectedTextLayerTransient { it.copy(align = nextAlign) }
                },
                onCancel = {
                    if (selectedTextLayer != null) {
                        viewModel.updateSelectedTextTransient(initialSnapshot.first)
                        viewModel.updateSelectedTextLayerTransient { it.copy(align = initialSnapshot.second) }
                    }
                    viewModel.cancelInlineTextEditing()
                    focusManager.clearFocus()
                    keyboardController?.hide()
                },
                onConfirm = {
                    viewModel.confirmTextBox()
                    focusManager.clearFocus()
                    keyboardController?.hide()
                }
            )
        }

        if (activeToolDrawer == ToolDrawerTab.ERASER) {
            EraserWorkspaceOverlay(
                state = eraserState,
                targetBitmap = eraserTargetBitmap,
                maskBitmap = eraserMaskBitmap,
                onSizeChange = { viewModel.setEraserSize(it) },
                onOpacityChange = { viewModel.setEraserOpacity(it) },
                onHardnessChange = { viewModel.setEraserHardness(it) },
                onSelectMode = { viewModel.setEraserMode(it) },
                onInvert = { viewModel.invertEraserMask() },
                onUndo = { viewModel.undoEraserStroke() },
                onRedo = { viewModel.redoEraserStroke() },
                onCancel = { viewModel.cancelEraserWorkspace() },
                onDone = { viewModel.commitEraserWorkspace() },
                onStrokeStart = { mx, my, r -> viewModel.onEraserStrokeStart(mx, my, r) },
                onStrokeMove = { mx, my, r -> viewModel.onEraserStrokeMove(mx, my, r) },
                onStrokeEnd = { viewModel.onEraserStrokeEnd() },
                onStrokeCancel = { viewModel.cancelActiveEraserStroke() }
            )
        }

        if (activeToolDrawer == ToolDrawerTab.CROP) {
            LayerCropWorkspaceOverlay(
                state = layerCropState,
                targetBitmap = layerCropBitmap,
                onCancel = { viewModel.cancelCropWorkspace() },
                onDone = { croppedRect -> viewModel.commitCropWorkspace(croppedRect) }
            )
        }
    }
    }
}



@Composable
private fun CollapsibleBottomDrawerSurface(
    drawerKey: Any,
    expandedHeight: Dp,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val density = LocalDensity.current
    val peekHeight = 34.dp
    val expandedPx = with(density) { expandedHeight.toPx() }.coerceAtLeast(1f)
    val peekPx = with(density) { peekHeight.toPx() }.coerceAtMost(expandedPx)
    val maxCollapseOffsetPx = (expandedPx - peekPx).coerceAtLeast(0f)
    val dragThresholdPx = with(density) { 18.dp.toPx() }

    var isCollapsed by remember(drawerKey) { mutableStateOf(false) }
    var isDragging by remember(drawerKey) { mutableStateOf(false) }
    var activeDragOffsetPx by remember(drawerKey) { mutableFloatStateOf(0f) }

    val animatedOffsetPx by animateFloatAsState(
        targetValue = if (isCollapsed) maxCollapseOffsetPx else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "drawerCollapseOffset"
    )
    val collapseOffsetPx = (if (isDragging) activeDragOffsetPx else animatedOffsetPx)
        .coerceIn(0f, maxCollapseOffsetPx)
    val currentHeightDp = with(density) {
        (expandedPx - collapseOffsetPx).coerceIn(peekPx, expandedPx).toDp()
    }

    Surface(
        shape = shape,
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(currentHeightDp)
            .clipToBounds()
            .glassSurface(shape = shape, strong = true)
            .pointerInput(Unit) { detectTapGestures { } }
            .testTag("tool_drawer_container")
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(align = Alignment.Top, unbounded = true)
                    .height(expandedHeight)
            ) {
                DrawerDragCloseHandle(
                    onDragDeltaY = { dy ->
                        if (!isDragging) {
                            isDragging = true
                            activeDragOffsetPx = if (isCollapsed) maxCollapseOffsetPx else 0f
                        }
                        activeDragOffsetPx = (activeDragOffsetPx + dy).coerceIn(0f, maxCollapseOffsetPx)
                    },
                    onDragFinish = { totalDy ->
                        isDragging = false
                        isCollapsed = when {
                            totalDy >= dragThresholdPx -> true
                            totalDy <= -dragThresholdPx -> false
                            else -> activeDragOffsetPx > maxCollapseOffsetPx * 0.5f
                        }
                    },
                    onTap = {
                        isCollapsed = !isCollapsed
                    }
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun FloatingCanvasCornerButton(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    val btnShape = RoundedCornerShape(14.dp)
    val contentColor = styleColors.ink
    Box(
        modifier = modifier
            .glassSurface(
                shape = btnShape,
                strong = true,
                tintOverride = when {
                    highlighted -> StudioAmber.copy(alpha = if (styleColors.isDark) 0.30f else 0.24f)
                    styleColors.isDark -> Color(0xFF121B3A).copy(alpha = 0.82f)
                    else -> styleColors.glassFillStrong
                }
            )
            .then(
                if (highlighted) Modifier.border(1.5.dp, StudioAmber, btnShape) else Modifier
            )
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = contentColor, modifier = Modifier.size(18.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

internal data class TopBarControlSpec(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val highlighted: Boolean = false,
    val highlightColor: Color = StudioAmber,
    val tag: String,
    val onClick: () -> Unit,
    val dropdownContent: (@Composable () -> Unit)? = null
)

private data class DockToolSpec(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val selected: Boolean,
    val tag: String,
    val onClick: () -> Unit
)

@Composable
internal fun TopUnifiedToolPager(
    controls: List<TopBarControlSpec>,
    onRequestHideTab: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val pages = remember(controls) { controls.chunked(8) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("top_controls_unified")
    ) {
        val outerPad = when {
            maxWidth < 340.dp -> 6.dp
            maxWidth < 520.dp -> 10.dp
            else -> 16.dp
        }
        val colGap = when {
            maxWidth < 340.dp -> 6.dp
            maxWidth < 520.dp -> 8.dp
            else -> 12.dp
        }
        val rowGap = when {
            maxWidth < 340.dp -> 5.dp
            maxWidth < 520.dp -> 6.dp
            else -> 8.dp
        }
        val gridAvailWidth = (maxWidth - outerPad * 2).coerceAtMost(560.dp)
        val cellWidth = ((gridAvailWidth - colGap * 3) / 4f).coerceAtLeast(48.dp)
        val cellHeight = (cellWidth * 0.62f).coerceIn(48.dp, 54.dp)
        val iconSize = (cellWidth * 0.27f).coerceIn(19.dp, 24.dp)
        val labelFontSize = when {
            cellWidth < 72.dp -> 10.5.sp
            cellWidth < 96.dp -> 11.5.sp
            else -> 12.sp
        }

        if (pages.size <= 1) {
            TopUnifiedPageGrid(
                pageItems = controls,
                cellWidth = cellWidth,
                cellHeight = cellHeight,
                iconSize = iconSize,
                labelFontSize = labelFontSize,
                colGap = colGap,
                rowGap = rowGap,
                outerPad = outerPad,
                holdHideEnabled = false,
                onRequestHideTab = onRequestHideTab
            )
        } else {
            val realPageCount = pages.size
            val virtualCount = realPageCount * 1000
            val initialVirtualPage = remember(realPageCount) {
                val mid = virtualCount / 2
                mid - (mid % realPageCount)
            }
            val topPagerState = rememberPagerState(
                initialPage = initialVirtualPage,
                pageCount = { virtualCount }
            )
            val currentRealPage = ((topPagerState.currentPage % realPageCount) + realPageCount) % realPageCount

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                HorizontalPager(
                    state = topPagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("top_row_pager")
                ) { pageIdx ->
                    val realPage = ((pageIdx % realPageCount) + realPageCount) % realPageCount
                    TopUnifiedPageGrid(
                        pageItems = pages[realPage],
                        cellWidth = cellWidth,
                        cellHeight = cellHeight,
                        iconSize = iconSize,
                        labelFontSize = labelFontSize,
                        colGap = colGap,
                        rowGap = rowGap,
                        outerPad = outerPad,
                        holdHideEnabled = false,
                        onRequestHideTab = onRequestHideTab
                    )
                }
                Row(
                    modifier = Modifier.padding(bottom = 6.dp, top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val pagerDotInk = if (StudioStyleTheme.colors.isDark) Color.White else Color.Black
                    repeat(realPageCount) { dotIdx ->
                        val isCur = currentRealPage == dotIdx
                        Box(
                            modifier = Modifier
                                .size(if (isCur) 7.dp else 5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isCur) pagerDotInk else pagerDotInk.copy(alpha = 0.38f)
                                )
                                .clickable {
                                    val delta = dotIdx - currentRealPage
                                    scope.launch {
                                        topPagerState.animateScrollToPage(topPagerState.currentPage + delta)
                                    }
                                }
                                .testTag("top_pager_dot_$dotIdx")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopUnifiedPageGrid(
    pageItems: List<TopBarControlSpec>,
    cellWidth: androidx.compose.ui.unit.Dp,
    cellHeight: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    labelFontSize: androidx.compose.ui.unit.TextUnit,
    colGap: androidx.compose.ui.unit.Dp,
    rowGap: androidx.compose.ui.unit.Dp,
    outerPad: androidx.compose.ui.unit.Dp,
    holdHideEnabled: Boolean,
    onRequestHideTab: (String, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = outerPad, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(rowGap)
    ) {
        val rowChunks = pageItems.chunked(4).take(2)
        rowChunks.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(colGap, Alignment.CenterHorizontally)
            ) {
                rowItems.forEach { item ->
                    Box(modifier = Modifier.width(cellWidth)) {
                        TopActionItem(
                            icon = item.icon,
                            label = item.label,
                            cellWidth = cellWidth,
                            cellHeight = cellHeight,
                            iconSize = iconSize,
                            labelFontSize = labelFontSize,
                            enabled = item.enabled,
                            highlighted = item.highlighted,
                            highlightColor = item.highlightColor,
                            tag = item.tag,
                            modifier = Modifier.onTwoSecondHold(
                                key = item.id,
                                enabled = holdHideEnabled
                            ) { onRequestHideTab(item.id, item.label) },
                            onClick = item.onClick
                        )
                        item.dropdownContent?.invoke()
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomDockPageGrid(
    pageItems: List<DockToolSpec>,
    cols: Int,
    rows: Int,
    cellWidth: androidx.compose.ui.unit.Dp,
    cellHeight: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    labelFontSize: androidx.compose.ui.unit.TextUnit,
    colGap: androidx.compose.ui.unit.Dp,
    outerPad: androidx.compose.ui.unit.Dp,
    holdHideEnabled: Boolean,
    onRequestHideTab: (String, String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = outerPad, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val rowChunks = pageItems.chunked(cols)
        for (r in 0 until rows) {
            val rowItems = rowChunks.getOrNull(r) ?: emptyList()
            if (rowItems.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(colGap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    rowItems.forEach { item ->
                        Box(modifier = Modifier.width(cellWidth)) {
                            BottomToolItem(
                                icon = item.icon,
                                label = item.label,
                                cellWidth = cellWidth,
                                cellHeight = cellHeight,
                                iconSize = iconSize,
                                labelFontSize = labelFontSize,
                                selected = item.selected,
                                tag = item.tag,
                                modifier = Modifier.onTwoSecondHold(
                                    key = item.id,
                                    enabled = holdHideEnabled
                                ) { onRequestHideTab(item.id, item.label) },
                                onClick = item.onClick
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Fires [onHoldTriggered] when user presses & holds cleanly (within touch slop) for [holdMillis] (default 1.3s),
 * consuming the release so click handlers do not also trigger, while staying transparent to normal clicks & swipes.
 */
private fun Modifier.onTwoSecondHold(
    key: Any,
    enabled: Boolean,
    holdMillis: Long = 1300L,
    onHoldTriggered: () -> Unit
): Modifier = if (!enabled) this else pointerInput(key, enabled) {
    coroutineScope {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var triggered = false
            var cancelled = false
            val holdJob = launch {
                delay(holdMillis)
                if (!cancelled && !triggered) {
                    triggered = true
                    onHoldTriggered()
                }
            }
            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                if (triggered) {
                    event.changes.forEach { it.consume() }
                    if (event.changes.none { it.pressed }) {
                        break
                    }
                    continue
                }
                val active = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                if (active == null || !active.pressed) {
                    cancelled = true
                    holdJob.cancel()
                    if (active != null && (active.uptimeMillis - down.uptimeMillis) >= holdMillis) {
                        triggered = true
                        event.changes.forEach { it.consume() }
                        onHoldTriggered()
                    }
                    break
                }
                if ((active.position - down.position).getDistance() >= viewConfiguration.touchSlop) {
                    cancelled = true
                    holdJob.cancel()
                    break
                }
            }
        }
    }
}

/**
 * Fires [onTap] ONLY when a single-finger press releases inside touch slop without ANY
 * child clickable, slider, drag handle, pager, or canvas viewport consuming it.
 */
private fun Modifier.detectUnconsumedTap(
    key: Any = Unit,
    onTap: () -> Unit
): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        var anyConsumedOrMulti = down.isConsumed
        var totalMove = Offset.Zero
        var pastSlop = false
        var cleanUp = false
        while (true) {
            val event = awaitPointerEvent(pass = PointerEventPass.Main)
            if (event.changes.count { it.pressed } >= 2 || event.changes.any { it.isConsumed }) {
                anyConsumedOrMulti = true
                break
            }
            val active = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
            if (active == null || !active.pressed) {
                if (active != null && !active.isConsumed) {
                    cleanUp = true
                }
                break
            }
            totalMove += (active.position - active.previousPosition)
            if (totalMove.getDistance() >= viewConfiguration.touchSlop) {
                pastSlop = true
            }
        }
        if (!anyConsumedOrMulti && !pastSlop && cleanUp) {
            onTap()
        }
    }
}

@Composable
private fun TopActionItem(
    icon: ImageVector,
    label: String,
    cellWidth: androidx.compose.ui.unit.Dp,
    cellHeight: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    labelFontSize: androidx.compose.ui.unit.TextUnit,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    highlightColor: Color = StudioAmber,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val style = StudioStyleTheme.colors
    val barInk = style.ink
    val tint = if (!enabled) barInk.copy(alpha = 0.38f) else barInk
    val containerColor = when {
        highlighted -> highlightColor.copy(alpha = 0.22f)
        enabled -> barInk.copy(alpha = if (style.isDark) 0.12f else 0.08f)
        else -> barInk.copy(alpha = 0.04f)
    }
    val borderColor = when {
        highlighted -> highlightColor.copy(alpha = 0.72f)
        enabled -> barInk.copy(alpha = if (style.isDark) 0.18f else 0.16f)
        else -> barInk.copy(alpha = 0.08f)
    }
    val tileShape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .width(cellWidth)
            .height(cellHeight)
            .minimumInteractiveComponentSize()
            .clip(tileShape)
            .background(containerColor)
            .border(1.dp, borderColor, tileShape)
            .focusable(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = labelFontSize),
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BottomToolItem(
    icon: ImageVector,
    label: String,
    cellWidth: androidx.compose.ui.unit.Dp,
    cellHeight: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    labelFontSize: androidx.compose.ui.unit.TextUnit,
    selected: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val style = StudioStyleTheme.colors
    val tint = style.ink
    val surfaceColor = when {
        selected -> style.minimalistPrimary.copy(alpha = if (style.isDark) 0.24f else 0.14f)
        style.isDark -> Color.White.copy(alpha = 0.08f)
        else -> style.neuSurface
    }
    val borderColor = if (selected) {
        style.minimalistPrimary.copy(alpha = 0.72f)
    } else {
        style.glassBorderSubtle
    }
    val itemModifier = modifier
        .width(cellWidth)
        .height(cellHeight)
        .neumorphicRaised(
            cornerRadius = 12.dp,
            surfaceOverride = surfaceColor,
            selectedBorderColor = borderColor,
            borderWidth = 1.dp
        )
    Column(
        modifier = itemModifier
            .focusable()
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize))
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = labelFontSize),
            color = tint,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FullScreenTextInputOverlay(
    text: String,
    textStyleLayer: TextLayer,
    emojiSourceMode: EmojiSourceMode,
    appEmojiFontId: String?,
    fontRenderEngine: FontRenderEngine,
    align: TextAlignOption,
    focusRequester: FocusRequester,
    onTextChange: (String) -> Unit,
    onToggleAlign: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    var textFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = text,
                selection = TextRange(text.length)
            )
        )
    }
    LaunchedEffect(text) {
        if (text != textFieldValue.text) {
            textFieldValue = TextFieldValue(
                text = text,
                selection = TextRange(text.length)
            )
        }
    }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }
    BackHandler {
        onConfirm()
    }

    val mainTypeface by produceState(
        initialValue = fontRenderEngine.getCachedTypefaceOrNull(textStyleLayer.fontId),
        key1 = textStyleLayer.fontId,
        key2 = fontRenderEngine
    ) {
        value = fontRenderEngine.getCachedTypefaceOrNull(textStyleLayer.fontId)
            ?: fontRenderEngine.loadTypefaceAsync(textStyleLayer.fontId)
    }
    val mainFontFamily = remember(mainTypeface) {
        mainTypeface?.let { FontFamily(it) } ?: FontFamily.Default
    }

    val resolvedAppEmojiId = if (emojiSourceMode == EmojiSourceMode.APPLICATION) {
        appEmojiFontId?.takeIf { it.isNotBlank() }
    } else null

    val emojiTypeface by produceState(
        initialValue = resolvedAppEmojiId?.let { fontRenderEngine.getCachedTypefaceOrNull(it) },
        key1 = resolvedAppEmojiId,
        key2 = fontRenderEngine
    ) {
        value = resolvedAppEmojiId?.let { id ->
            fontRenderEngine.getCachedTypefaceOrNull(id) ?: fontRenderEngine.loadTypefaceAsync(id)
        }
    }
    val emojiFontFamily = remember(emojiSourceMode, emojiTypeface) {
        if (emojiSourceMode == EmojiSourceMode.APPLICATION) {
            emojiTypeface?.let { FontFamily(it) } ?: FontFamily.Default
        } else {
            FontFamily.Default
        }
    }

    val fontMeta = remember(textStyleLayer.fontId, fontRenderEngine) {
        fontRenderEngine.getMetadata(textStyleLayer.fontId)
    }
    val isPureColorEmojiFont = fontMeta?.classification == FontClassification.COLOR_EMOJI
    val rawLayerColor = remember(textStyleLayer.colorArgb, isPureColorEmojiFont) {
        if (isPureColorEmojiFont) {
            Color.White
        } else {
            Color(textStyleLayer.colorArgb.toInt()).copy(alpha = 1f)
        }
    }
    val textShadow = remember(rawLayerColor, isPureColorEmojiFont) {
        if (!isPureColorEmojiFont && rawLayerColor.luminance() < 0.16f) {
            Shadow(
                color = Color.White.copy(alpha = 0.65f),
                offset = Offset.Zero,
                blurRadius = 10f
            )
        } else null
    }
    val textDecoration = remember(textStyleLayer.isUnderline, textStyleLayer.isStrikethrough) {
        val parts = buildList {
            if (textStyleLayer.isUnderline) add(TextDecoration.Underline)
            if (textStyleLayer.isStrikethrough) add(TextDecoration.LineThrough)
        }
        if (parts.isEmpty()) TextDecoration.None else TextDecoration.combine(parts)
    }
    val previewLetterSpacing = remember(textStyleLayer.effectiveLetterSpacing) {
        val clamped = textStyleLayer.effectiveLetterSpacing.coerceIn(-0.08f, 3.0f)
        if (clamped == 0f) TextUnit.Unspecified else clamped.em
    }
    val visualTransformation = remember(
        emojiFontFamily,
        emojiSourceMode,
        resolvedAppEmojiId,
        textStyleLayer.fontId
    ) {
        VisualTransformation { annotated ->
            val raw = annotated.text
            if (raw.isEmpty()) {
                return@VisualTransformation TransformedText(annotated, OffsetMapping.Identity)
            }
            val segments = FontRenderEngine.segmentEmojiRuns(raw)
            val styled = buildAnnotatedString {
                append(raw)
                for (seg in segments) {
                    if (!seg.isEmoji) continue
                    if (emojiSourceMode == EmojiSourceMode.APPLICATION && resolvedAppEmojiId == textStyleLayer.fontId) {
                        addStyle(
                            style = SpanStyle(color = Color.White),
                            start = seg.start,
                            end = seg.end
                        )
                    } else {
                        addStyle(
                            style = SpanStyle(
                                fontFamily = emojiFontFamily,
                                color = Color.White
                            ),
                            start = seg.start,
                            end = seg.end
                        )
                    }
                }
            }
            TransformedText(styled, OffsetMapping.Identity)
        }
    }

    val composeTextAlign = when (align) {
        TextAlignOption.LEFT -> TextAlign.Start
        TextAlignOption.CENTER -> TextAlign.Center
        TextAlignOption.RIGHT -> TextAlign.End
    }
    val alignIcon = when (align) {
        TextAlignOption.LEFT -> Icons.AutoMirrored.Rounded.FormatAlignLeft
        TextAlignOption.CENTER -> Icons.Rounded.FormatAlignCenter
        TextAlignOption.RIGHT -> Icons.AutoMirrored.Rounded.FormatAlignRight
    }
    val boxAlignment = when (align) {
        TextAlignOption.LEFT -> Alignment.CenterStart
        TextAlignOption.CENTER -> Alignment.Center
        TextAlignOption.RIGHT -> Alignment.CenterEnd
    }
    val effectiveWeight = if (textStyleLayer.isBold) FontWeight.Bold else FontWeight.Normal
    val effectiveStyle = if (textStyleLayer.isItalic) FontStyle.Italic else FontStyle.Normal

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .onPreInterceptKeyBeforeSoftKeyboard { keyEvent ->
                val isBackKey = keyEvent.key == Key.Back ||
                    keyEvent.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK
                if (isBackKey) {
                    if (keyEvent.type == KeyEventType.KeyUp) {
                        onConfirm()
                    }
                    true
                } else {
                    false
                }
            }
            .pointerInput(Unit) {
                detectTapGestures {
                    focusRequester.requestFocus()
                    keyboardController?.show()
                }
            }
            .testTag("inline_text_editor_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("text_cancel_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancel Text",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }

            IconButton(
                onClick = onToggleAlign,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("text_align_toggle_button")
            ) {
                Icon(
                    imageVector = alignIcon,
                    contentDescription = "Toggle Text Alignment",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }

            IconButton(
                onClick = onConfirm,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("text_confirm_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Confirm Text",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            BasicTextField(
                value = textFieldValue,
                onValueChange = { next ->
                    textFieldValue = next
                    if (next.text != text) {
                        onTextChange(next.text)
                    }
                },
                visualTransformation = visualTransformation,
                textStyle = TextStyle(
                    color = rawLayerColor,
                    fontSize = 28.sp,
                    fontFamily = mainFontFamily,
                    fontWeight = effectiveWeight,
                    fontStyle = effectiveStyle,
                    textDecoration = textDecoration,
                    letterSpacing = previewLetterSpacing,
                    shadow = textShadow,
                    textAlign = composeTextAlign
                ),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("text_layer_editor_input"),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = boxAlignment
                    ) {
                        if (textFieldValue.text.isEmpty()) {
                            Text(
                                text = "Type text...",
                                color = Color.White.copy(alpha = 0.42f),
                                fontSize = 28.sp,
                                fontFamily = mainFontFamily,
                                fontWeight = effectiveWeight,
                                fontStyle = effectiveStyle,
                                textAlign = composeTextAlign,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }
    }
}

