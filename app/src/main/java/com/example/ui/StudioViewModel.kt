package com.example.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.RectF
import android.net.Uri
import android.provider.OpenableColumns
import com.example.draw.DrawBrushPreset
import com.example.draw.DrawColorTab
import com.example.draw.DrawEngine
import com.example.draw.DrawPopupPanel
import com.example.draw.DrawStabilizerConfig
import com.example.draw.DrawStabilizerMethod
import com.example.draw.DrawToolMode
import com.example.draw.DrawToolState
import com.example.draw.VectorDrawingStroke
import com.example.draw.VectorStrokePoint
import com.example.eraser.EraserEngine
import com.example.eraser.EraserMode
import com.example.eraser.EraserToolState
import com.example.bgremove.BackgroundRemover
import com.example.bgremove.BgInferenceTimeEstimator
import com.example.bgremove.BgModelRepository
import com.example.bgremove.BgRemovalProgressState
import com.example.bgremove.DynamicOnnxEngine
import com.example.bgremove.MatteCompositor
import com.example.bgremove.OnnxBackgroundRemover
import com.example.bgremove.OnnxCompatibilityEngine
import com.example.bgremove.OnnxCompatibilityReport
import com.example.bgremove.OnnxModelMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.example.data.LayerEffectsHelper
import com.example.data.LayerTransformMatrix
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppSettings
import com.example.data.HslColorProcessor
import com.example.data.MediaStorageManager
import com.example.data.ProjectDatabase
import com.example.data.ProjectEntity
import com.example.data.ProjectRepository
import com.example.data.SavedMediaItem
import com.example.data.SettingsRepository
import com.example.fonts.FontDiagnosticsSnapshot
import com.example.fonts.FontImportProgress
import com.example.fonts.FontMetadata
import com.example.fonts.FontRenderEngine
import com.example.fonts.FontRepository
import com.example.fonts.FontSource
import com.example.fonts.ImportHistoryEntry
import com.example.importer.AllFilesAccessHelper
import com.example.importer.AllFilesAccessUiState
import com.example.importer.ArchiveSortOrder
import com.example.importer.ImportableDirectoryNode
import com.example.importer.ImportableFileItem
import com.example.importer.ImportableFileKind
import com.example.importer.UniversalArchiveProcessor
import com.example.importer.UniversalImportContext
import com.example.importer.UniversalImportTab
import com.example.importer.UniversalImportUiState
import com.example.importer.UniversalScanHistoryRepository
import com.example.importer.UniversalStorageBrowser
import kotlinx.coroutines.withContext
import com.example.export.KotlinExportEngine
import com.example.model.BackgroundConfig
import com.example.model.BackgroundMode
import com.example.model.CanvasDimensions
import com.example.model.CanvasFitSnapshot
import com.example.model.EditorLayer
import com.example.model.EmojiSourceMode
import com.example.model.ExportCropMode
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
import com.example.model.ProjectDocument
import com.example.model.TextAlignOption
import com.example.model.TextCaseMode
import com.example.model.TextCaseTransformer
import com.example.model.TextLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

sealed interface ExportFeedbackState {
    data object Idle : ExportFeedbackState
    data object Exporting : ExportFeedbackState
    data class Success(
        val file: File,
        val message: String,
        val shareImmediately: Boolean = false,
        val width: Int = 0,
        val height: Int = 0
    ) : ExportFeedbackState
    data class Error(val message: String) : ExportFeedbackState
}

sealed interface ExportCropSessionState {
    data object Idle : ExportCropSessionState
    data object Preparing : ExportCropSessionState
    data class Ready(val session: KotlinExportEngine.PreparedExportCrop) : ExportCropSessionState
    data class Error(val message: String) : ExportCropSessionState
}

sealed interface ExportPreviewState {
    data object Idle : ExportPreviewState
    data object Loading : ExportPreviewState
    data class Ready(val result: KotlinExportEngine.ExportPreviewResult) : ExportPreviewState
    data class Error(val message: String) : ExportPreviewState
}

enum class ToolDrawerTab(val label: String) {
    NONE(""),
    CROP("Crop"),
    COLOR("Color"),
    FORMAT("Format"),
    OUTLINE("Outline"),
    FONT("Font"),
    PHOTO("Photo"),
    TEXT("Text"),
    POSITION("Position"),
    SPACING("Spacing"),
    LINE_SPACING("Line Spacing"),
    ADJUST("Adjust"),
    ROTATE("Rotate"),
    THREE_D("3D"),
    FILTER("Filter"),
    TEXTURE("Texture"),
    STRETCH("Stretch"),
    REMOVE("Remove"),
    DRAW("Draw"),
    ERASER("Eraser")
}

enum class CanvasAlignAction {
    LEFT,
    CENTER_X,
    RIGHT,
    TOP,
    CENTER_Y,
    BOTTOM
}

enum class EyedropperTarget {
    NONE,
    SELECTED_LAYER,
    FILTER_STROKE,
    FILTER_GLOW,
    FILTER_FILL,
    FILTER_ACCENT,
    OUTLINE_3D_COLOR,
    OUTLINE_3D_GRADIENT_END,
    OUTLINE_3D_RIM,
    OUTLINE_SHADOW_COLOR,
    ADJUST_HSL_COLOR
}

/**
 * Lock flags where ON (true) disables that transform on canvas touch/handles,
 * and OFF (false) keeps that transform active.
 * Stretch is ON (locked) by default so accidental dragging/zooming never stretches;
 * Zoom, Rotation, and Position are OFF (unlocked) by default.
 */
data class TransformLockState(
    val stretchLocked: Boolean = false,
    val zoomLocked: Boolean = false,
    val rotationLocked: Boolean = false,
    val positionLocked: Boolean = false
)

data class CanvasSnapGuidesState(
    val isTransforming: Boolean = false,
    val verticalCenterSnapped: Boolean = false,
    val horizontalCenterSnapped: Boolean = false,
    val rotationSnappedDeg: Float? = null,
    val snappedLayerOffsetXNorm: Float = 0f,
    val snappedLayerOffsetYNorm: Float = 0f
)

data class PendingImportPhoto(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val displayName: String,
    val originalWidth: Int,
    val originalHeight: Int,
    val previewBitmap: Bitmap
)

data class LayerCropWorkspaceState(
    val layerId: String? = null,
    val layerName: String = "",
    val initialFrameNorm: ImageCropRect = ImageCropRect(),
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val revision: Int = 0
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application.applicationContext
    val settingsRepository = SettingsRepository(context)
    private val database = ProjectDatabase.getInstance(context)
    val projectRepository = ProjectRepository(context, database.projectDao())
    val mediaManager = MediaStorageManager(context)
    val fontRenderEngine = FontRenderEngine(context)
    val fontRepository = FontRepository(context, fontRenderEngine)
    val bgModelRepository = BgModelRepository(context)
    val bgInferenceTimeEstimator = BgInferenceTimeEstimator(context)
    val universalArchiveProcessor = UniversalArchiveProcessor(context)
    internal var allFilesAccessChecker: () -> Boolean = { AllFilesAccessHelper.isAllFilesAccessGranted() }
    internal var scanHistoryRepository = UniversalScanHistoryRepository(context)
    internal var universalStorageBrowser = UniversalStorageBrowser(
        context = context,
        allFilesAccessChecker = { allFilesAccessChecker() }
    )
    internal var incrementalScanCooldownMs: Long = 30_000L

    private val storagePrefs by lazy {
        context.getSharedPreferences("pixelforge_storage_prefs", Context.MODE_PRIVATE)
    }

    internal var backgroundRemover: BackgroundRemover = OnnxBackgroundRemover(context)

    private val _themeModeOverride = MutableStateFlow<com.example.data.AppThemeMode?>(null)
    private val _previewWindowOverride = MutableStateFlow<Boolean?>(null)
    private val _tabHideOverride = MutableStateFlow<Boolean?>(null)
    private val _hiddenTabIdsOverride = MutableStateFlow<Set<String>?>(null)
    private val _creatorViewEnabledOverride = MutableStateFlow<Boolean?>(null)
    private val _creatorViewColorOverride = MutableStateFlow<Long?>(null)

    val settings: StateFlow<AppSettings> = combine(
        settingsRepository.settingsFlow,
        combine(
            _previewWindowOverride,
            _tabHideOverride,
            _hiddenTabIdsOverride,
            _creatorViewEnabledOverride,
            _creatorViewColorOverride
        ) { p, t, h, ce, cc ->
            SettingsOverrides(p, t, h, ce, cc, null)
        },
        _themeModeOverride
    ) { repoSettings, o, themeModeOverride ->
        val effectiveThemeMode = themeModeOverride ?: repoSettings.themeMode
        val effectiveDarkTheme = when (effectiveThemeMode) {
            com.example.data.AppThemeMode.LIGHT -> false
            com.example.data.AppThemeMode.DARK -> true
            com.example.data.AppThemeMode.AUTO -> repoSettings.isDarkTheme
        }
        repoSettings.copy(
            themeMode = effectiveThemeMode,
            isDarkTheme = effectiveDarkTheme,
            previewWindowEnabled = o.preview ?: repoSettings.previewWindowEnabled,
            tabHideFeatureEnabled = o.tabHide ?: repoSettings.tabHideFeatureEnabled,
            hiddenTabIds = o.hiddenTabs ?: repoSettings.hiddenTabIds,
            creatorViewEnabled = o.creatorEnabled ?: repoSettings.creatorViewEnabled,
            creatorViewColorArgb = o.creatorColor ?: repoSettings.creatorViewColorArgb
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private data class SettingsOverrides(
        val preview: Boolean?,
        val tabHide: Boolean?,
        val hiddenTabs: Set<String>?,
        val creatorEnabled: Boolean?,
        val creatorColor: Long?,
        val themeMode: com.example.data.AppThemeMode?
    )

    val projectHistory: StateFlow<List<ProjectEntity>> = projectRepository.projectsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val fonts: StateFlow<List<FontMetadata>> = fontRepository.fonts
    val fontsRecentToOld: StateFlow<List<FontMetadata>> = fontRepository.fonts
        .map { list ->
            list.filter { it.source == FontSource.IMPORTED }
                .sortedByDescending { it.importedAtMillis }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedFontId: StateFlow<String> = fontRepository.selectedFontId
    val fontImportProgress: StateFlow<FontImportProgress> = fontRepository.importProgress
    val fontImportHistory: StateFlow<List<ImportHistoryEntry>> = fontRepository.importHistory

    private val _document = MutableStateFlow(ProjectDocument())
    val document: StateFlow<ProjectDocument> = _document.asStateFlow()

    private val undoStack = ArrayDeque<ProjectDocument>()
    private val redoStack = ArrayDeque<ProjectDocument>()
    private var activeTransactionBaseline: ProjectDocument? = null

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _activeToolDrawer = MutableStateFlow(ToolDrawerTab.NONE)
    val activeToolDrawer: StateFlow<ToolDrawerTab> = _activeToolDrawer.asStateFlow()

    private val _showLayersDrawer = MutableStateFlow(false)
    val showLayersDrawer: StateFlow<Boolean> = _showLayersDrawer.asStateFlow()

    private val _showProjectsDrawer = MutableStateFlow(false)
    val showProjectsDrawer: StateFlow<Boolean> = _showProjectsDrawer.asStateFlow()

    private val _isMultiSelectMode = MutableStateFlow(false)
    val isMultiSelectMode: StateFlow<Boolean> = _isMultiSelectMode.asStateFlow()

    private val _isInlineTextEditing = MutableStateFlow(false)
    val isInlineTextEditing: StateFlow<Boolean> = _isInlineTextEditing.asStateFlow()

    private val _draftText = MutableStateFlow("")
    val draftText: StateFlow<String> = _draftText.asStateFlow()

    private val _draftTextStyle = MutableStateFlow(TextLayer(text = ""))
    val draftTextStyle: StateFlow<TextLayer> = _draftTextStyle.asStateFlow()

    private var lastAppliedCaseMode: TextCaseMode? = null

    private val _isZoomMode = MutableStateFlow(false)
    val isZoomMode: StateFlow<Boolean> = _isZoomMode.asStateFlow()

    private val _canvasZoom = MutableStateFlow(1f)
    val canvasZoom: StateFlow<Float> = _canvasZoom.asStateFlow()

    private val _canvasPan = MutableStateFlow(0f to 0f)
    val canvasPan: StateFlow<Pair<Float, Float>> = _canvasPan.asStateFlow()

    private val _eyedropperTarget = MutableStateFlow(EyedropperTarget.NONE)
    val eyedropperTarget: StateFlow<EyedropperTarget> = _eyedropperTarget.asStateFlow()

    private val _adjustHslPickedColorArgb = MutableStateFlow<Int?>(null)
    val adjustHslPickedColorArgb: StateFlow<Int?> = _adjustHslPickedColorArgb.asStateFlow()

    fun setAdjustHslPickedColor(argbInt: Int?) {
        _adjustHslPickedColorArgb.value = argbInt?.let { it or Color.BLACK }
    }

    val isEyedropperActive: StateFlow<Boolean> = _eyedropperTarget
        .map { it != EyedropperTarget.NONE }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _exportFeedback = MutableStateFlow<ExportFeedbackState>(ExportFeedbackState.Idle)
    val exportFeedback: StateFlow<ExportFeedbackState> = _exportFeedback.asStateFlow()

    private val _exportPreview = MutableStateFlow<ExportPreviewState>(ExportPreviewState.Idle)
    val exportPreview: StateFlow<ExportPreviewState> = _exportPreview.asStateFlow()

    private val _exportCropSession = MutableStateFlow<ExportCropSessionState>(ExportCropSessionState.Idle)
    val exportCropSession: StateFlow<ExportCropSessionState> = _exportCropSession.asStateFlow()

    private var exportPreviewJob: Job? = null
    private var exportCropPrepareJob: Job? = null

    private val _imageBitmaps = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val imageBitmaps: StateFlow<Map<String, Bitmap>> = _imageBitmaps.asStateFlow()

    private val _diagnostics = MutableStateFlow(FontDiagnosticsSnapshot())
    val diagnostics: StateFlow<FontDiagnosticsSnapshot> = _diagnostics.asStateFlow()

    private val _transformLocks = MutableStateFlow(TransformLockState())
    val transformLocks: StateFlow<TransformLockState> = _transformLocks.asStateFlow()

    private val _snapGuides = MutableStateFlow(CanvasSnapGuidesState())
    val snapGuides: StateFlow<CanvasSnapGuidesState> = _snapGuides.asStateFlow()

    private var snapXLocked = false
    private var snapXEscape = 0f
    private var snapYLocked = false
    private var snapYEscape = 0f
    private var snapRotTarget: Float? = null
    private var snapRotEscape = 0f

    private val _pendingCropQueue = MutableStateFlow<List<PendingImportPhoto>>(emptyList())
    val pendingCropQueue: StateFlow<List<PendingImportPhoto>> = _pendingCropQueue.asStateFlow()

    private val _isEditingFillMedia = MutableStateFlow(false)
    val isEditingFillMedia: StateFlow<Boolean> = _isEditingFillMedia.asStateFlow()

    private val _outlineDraftAccents = MutableStateFlow<Map<String, LayerAccentStyle>>(emptyMap())
    val outlineDraftAccents: StateFlow<Map<String, LayerAccentStyle>> = _outlineDraftAccents.asStateFlow()

    private val _activeOutlineDetailMode = MutableStateFlow<LayerAccentMode?>(null)
    val activeOutlineDetailMode: StateFlow<LayerAccentMode?> = _activeOutlineDetailMode.asStateFlow()

    private val _canvasViewportSizePx = MutableStateFlow(360f to 640f)
    val canvasViewportSizePx: StateFlow<Pair<Float, Float>> = _canvasViewportSizePx.asStateFlow()

    private val _savedMediaItems = MutableStateFlow<List<SavedMediaItem>>(emptyList())
    val savedMediaItems: StateFlow<List<SavedMediaItem>> = _savedMediaItems.asStateFlow()

    private val _isRemovingBackground = MutableStateFlow(false)
    val isRemovingBackground: StateFlow<Boolean> = _isRemovingBackground.asStateFlow()

    val bgModels: StateFlow<List<OnnxModelMetadata>> = bgModelRepository.models

    private val _selectedBgModelId = MutableStateFlow<String?>(null)
    val selectedBgModelId: StateFlow<String?> = _selectedBgModelId.asStateFlow()

    private val _runningBgModelId = MutableStateFlow<String?>(null)
    val runningBgModelId: StateFlow<String?> = _runningBgModelId.asStateFlow()

    private val _appliedBgModelId = MutableStateFlow<String?>(null)
    val appliedBgModelId: StateFlow<String?> = _appliedBgModelId.asStateFlow()

    private val _bgRemovalStatusText = MutableStateFlow<String?>(null)
    val bgRemovalStatusText: StateFlow<String?> = _bgRemovalStatusText.asStateFlow()

    private val _isImportingBgModels = MutableStateFlow(false)
    val isImportingBgModels: StateFlow<Boolean> = _isImportingBgModels.asStateFlow()

    private val _lastBgQualityScore = MutableStateFlow<Float?>(null)
    val lastBgQualityScore: StateFlow<Float?> = _lastBgQualityScore.asStateFlow()

    private val _bgRemovalProgress = MutableStateFlow<BgRemovalProgressState?>(null)
    val bgRemovalProgress: StateFlow<BgRemovalProgressState?> = _bgRemovalProgress.asStateFlow()

    private val _compatibilityReports = MutableStateFlow<Map<String, OnnxCompatibilityReport>>(emptyMap())
    val compatibilityReports: StateFlow<Map<String, OnnxCompatibilityReport>> = _compatibilityReports.asStateFlow()

    private val _checkingCompatibilityModelId = MutableStateFlow<String?>(null)
    val checkingCompatibilityModelId: StateFlow<String?> = _checkingCompatibilityModelId.asStateFlow()

    private var bgRemovalJob: Job? = null

    private val _universalImportState = MutableStateFlow(UniversalImportUiState())
    val universalImportState: StateFlow<UniversalImportUiState> = _universalImportState.asStateFlow()

    private val cachedScanHistory = MutableStateFlow<List<ImportableFileItem>>(emptyList())

    private val _allFilesAccessState = MutableStateFlow(AllFilesAccessUiState())
    val allFilesAccessState: StateFlow<AllFilesAccessUiState> = _allFilesAccessState.asStateFlow()

    private var universalScanJob: Job? = null
    private var universalFileListJob: Job? = null

    private val _drawState = MutableStateFlow(DrawToolState())
    val drawState: StateFlow<DrawToolState> = _drawState.asStateFlow()

    private val _activeDrawingLayerId = MutableStateFlow<String?>(null)
    val activeDrawingLayerId: StateFlow<String?> = _activeDrawingLayerId.asStateFlow()

    private val _activeDrawingBitmap = MutableStateFlow<Bitmap?>(null)
    val activeDrawingBitmap: StateFlow<Bitmap?> = _activeDrawingBitmap.asStateFlow()

    private val _activeDrawStrokePoints = MutableStateFlow<List<DrawEngine.StrokePoint>>(emptyList())
    val activeDrawStrokePoints: StateFlow<List<DrawEngine.StrokePoint>> = _activeDrawStrokePoints.asStateFlow()

    private val _drawPreviewRevision = MutableStateFlow(0)
    val drawPreviewRevision: StateFlow<Int> = _drawPreviewRevision.asStateFlow()

    private var preStrokeBitmapBackup: Bitmap? = null
    private val rawStrokePoints = mutableListOf<DrawEngine.StrokePoint>()
    private var lastFilteredPoint: DrawEngine.StrokePoint? = null
    private val drawPersistMutex = Mutex()

    private val _eraserState = MutableStateFlow(EraserToolState())
    val eraserState: StateFlow<EraserToolState> = _eraserState.asStateFlow()

    private val _eraserTargetBitmap = MutableStateFlow<Bitmap?>(null)
    val eraserTargetBitmap: StateFlow<Bitmap?> = _eraserTargetBitmap.asStateFlow()

    private val _eraserMaskBitmap = MutableStateFlow<Bitmap?>(null)
    val eraserMaskBitmap: StateFlow<Bitmap?> = _eraserMaskBitmap.asStateFlow()

    private val eraserUndoMasks = ArrayDeque<Bitmap>()
    private val eraserRedoMasks = ArrayDeque<Bitmap>()
    private var eraserPreStrokeMask: Bitmap? = null
    private var eraserStrokeCoverage: Bitmap? = null
    private var eraserStrokeCoverageCanvas: Canvas? = null
    private var eraserLastPt: Pair<Float, Float>? = null
    private val eraserPersistMutex = Mutex()

    private val _layerCropState = MutableStateFlow(LayerCropWorkspaceState())
    val layerCropState: StateFlow<LayerCropWorkspaceState> = _layerCropState.asStateFlow()

    private val _layerCropBitmap = MutableStateFlow<Bitmap?>(null)
    val layerCropBitmap: StateFlow<Bitmap?> = _layerCropBitmap.asStateFlow()

    private var autoSaveThumbJob: Job? = null
    private var hasSavedCurrentProjectOnce = false

    val isCreatorViewActive: StateFlow<Boolean> = combine(
        settings,
        _activeToolDrawer,
        _document
    ) { s, tab, doc ->
        s.creatorViewEnabled &&
            tab != ToolDrawerTab.NONE &&
            tab != ToolDrawerTab.ERASER &&
            tab != ToolDrawerTab.CROP &&
            doc.selectedLayerId != null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        evaluateAllFilesAccessOnLaunch()
        viewModelScope.launch {
            fontRepository.initialize()
            bgModelRepository.initialize()
            val savedSettings = settingsRepository.settingsFlow.first()
            val savedModelId = savedSettings.selectedBgRemovalModelId
            val available = bgModelRepository.models.value
            _selectedBgModelId.value = available.firstOrNull { it.id == savedModelId }?.id
                ?: available.firstOrNull()?.id
            _draftTextStyle.value = _draftTextStyle.value.copy(fontId = fontRepository.selectedFontId.value)
            val resolvedAppEmojiId = savedSettings.appEmojiFontId
                ?.takeIf { fid -> fontRepository.fonts.value.any { it.id == fid } }
            if (_document.value.layers.isEmpty()) {
                _document.value = _document.value.copy(
                    emojiSourceMode = savedSettings.emojiSourceMode,
                    appEmojiFontId = resolvedAppEmojiId
                )
            }
            syncPinnedFonts()
            refreshDiagnostics(includeDetails = false)
            refreshSavedMedia()
            pruneDirectRunCacheDirs()
            loadSavedScanHistoryFromDisk()
        }
        viewModelScope.launch {
            (backgroundRemover as? OnnxBackgroundRemover)?.compatibilityReports?.collect { reports ->
                _compatibilityReports.value = reports
            }
        }
        viewModelScope.launch {
            bgModelRepository.models.collect { models ->
                val onnxRemover = backgroundRemover as? OnnxBackgroundRemover ?: return@collect
                if (models.isEmpty()) return@collect
                val (w, h) = selectedImageLayerDims()
                withContext(Dispatchers.Default) {
                    for (m in models) {
                        runCatching { onnxRemover.evaluateStaticCompatibility(m, w, h) }
                    }
                }
            }
        }
    }

    private suspend fun pruneDirectRunCacheDirs() = withContext(Dispatchers.IO) {
        runCatching {
            context.cacheDir.listFiles()?.forEach { child ->
                if (child.isDirectory &&
                    (child.name.startsWith("direct_zip_") || child.name.startsWith("direct_uri_"))
                ) {
                    child.deleteRecursively()
                }
            }
        }
    }

    private suspend fun loadSavedScanHistoryFromDisk() {
        val saved = withContext(Dispatchers.IO) {
            runCatching { scanHistoryRepository.loadSavedHistory() }.getOrElse { emptyList() }
        }
        cachedScanHistory.value = saved
        if (saved.isNotEmpty()) {
            val current = _universalImportState.value
            val snap = universalStorageBrowser.buildSnapshotFromItems(
                items = saved,
                sortOrder = current.sortOrder,
                importContext = current.context,
                isAllFilesAccessGranted = current.isAllFilesAccessGranted
            )
            _universalImportState.value = current.copy(
                archiveItems = snap.archives,
                fontItems = snap.fonts,
                onnxItems = snap.onnxModels
            )
        }
    }

    fun updateCanvasViewportSize(widthPx: Float, heightPx: Float) {
        if (widthPx > 1f && heightPx > 1f) {
            val prev = _canvasViewportSizePx.value
            val sizeChanged = abs(prev.first - widthPx) > 0.5f || abs(prev.second - heightPx) > 0.5f
            _canvasViewportSizePx.value = widthPx to heightPx
            _canvasZoom.value = 1f
            _canvasPan.value = 0f to 0f
            if (sizeChanged && _document.value.layers.isNotEmpty()) {
                val currentLayers = _document.value.layers
                var changedAny = false
                val clamped = currentLayers.map { layer ->
                    val next = clampLayerOffsetToCanvas(layer)
                    if (next !== layer && (next.offsetXNorm != layer.offsetXNorm || next.offsetYNorm != layer.offsetYNorm)) {
                        changedAny = true
                    }
                    next
                }
                if (changedAny) {
                    _document.value = _document.value.copy(layers = clamped)
                }
            }
        }
    }

    fun refreshSavedMedia() {
        viewModelScope.launch {
            _savedMediaItems.value = mediaManager.listSavedMedia()
        }
    }

    fun refreshDiagnostics(includeDetails: Boolean = true) {
        _diagnostics.value = fontRenderEngine.getDiagnosticsSnapshot(includePerFontDetails = includeDetails)
    }

    private fun syncPinnedFonts() {
        val ids = mutableSetOf(fontRepository.selectedFontId.value)
        _document.value.appEmojiFontId?.let { ids.add(it) }
        fun collectTextFonts(layers: List<EditorLayer>) {
            for (layer in layers) {
                when (layer) {
                    is TextLayer -> ids.add(layer.fontId)
                    is GroupLayer -> collectTextFonts(layer.children)
                    else -> Unit
                }
            }
        }
        collectTextFonts(_document.value.layers)
        fontRenderEngine.pinFonts(ids)
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun openToolDrawer(tab: ToolDrawerTab) {
        if (tab == ToolDrawerTab.CROP) {
            if (_activeToolDrawer.value == ToolDrawerTab.CROP) {
                cancelCropWorkspace()
            } else {
                openCropWorkspace()
            }
            return
        }
        endTransformTransaction()
        if (_isInlineTextEditing.value) {
            if (_document.value.selectedLayerId == null && _draftText.value.isNotBlank()) {
                confirmTextBox()
            } else {
                _isInlineTextEditing.value = false
            }
        }
        val prevTab = _activeToolDrawer.value
        val nextTab = if (prevTab == tab) ToolDrawerTab.NONE else tab
        val selected = findLayerRecursive(_document.value.layers, _document.value.selectedLayerId)
        _isEditingFillMedia.value = when (nextTab) {
            ToolDrawerTab.TEXTURE -> selected != null &&
                !isLayerOrAncestorLocked(_document.value.layers, selected.id) &&
                hasActiveTextureRecursive(selected)
            ToolDrawerTab.FILTER -> _isEditingFillMedia.value
            else -> false
        }
        _activeToolDrawer.value = nextTab
        if (nextTab != ToolDrawerTab.OUTLINE) {
            _activeOutlineDetailMode.value = null
        }
        if (nextTab == ToolDrawerTab.NONE) {
            if (!isTextToolCompatible(selected)) {
                _draftText.value = ""
                lastAppliedCaseMode = null
            }
        }
        if (nextTab != ToolDrawerTab.DRAW) {
            resetActiveDrawSession()
        }
        if (nextTab != ToolDrawerTab.ERASER) {
            clearEraserSession()
        }
        if (nextTab != ToolDrawerTab.CROP) {
            clearCropSession()
        }
    }

    fun closeToolDrawer() {
        endTransformTransaction()
        _isEditingFillMedia.value = false
        _activeOutlineDetailMode.value = null
        _activeToolDrawer.value = ToolDrawerTab.NONE
        resetActiveDrawSession()
        clearEraserSession()
        clearCropSession()
        val selected = findLayerRecursive(_document.value.layers, _document.value.selectedLayerId)
        if (!isTextToolCompatible(selected)) {
            _draftText.value = ""
            lastAppliedCaseMode = null
        }
    }

    fun onEmptyCanvasAreaTapped() {
        _showProjectsDrawer.value = false
        _eyedropperTarget.value = EyedropperTarget.NONE
        val currentTab = _activeToolDrawer.value
        if (currentTab == ToolDrawerTab.DRAW) {
            if (_drawState.value.activePopup != DrawPopupPanel.NONE) {
                dismissDrawPopup()
            }
            return
        }
        if (_isInlineTextEditing.value) {
            confirmTextBox()
            _isMultiSelectMode.value = false
            selectLayer(null)
            return
        }
        _showLayersDrawer.value = false
        if (currentTab == ToolDrawerTab.TEXT &&
            _document.value.selectedLayerId == null &&
            _draftText.value.isNotBlank()
        ) {
            confirmTextBox()
            _isMultiSelectMode.value = false
            selectLayer(null)
            return
        }
        if (currentTab != ToolDrawerTab.NONE) {
            closeToolDrawer()
        }
        endTransformTransaction()
        _isEditingFillMedia.value = false
        _isMultiSelectMode.value = false
        _draftText.value = ""
        lastAppliedCaseMode = null
        selectLayer(null)
    }

    fun dismissAllOverlaysAndSelection() {
        _showLayersDrawer.value = false
        _showProjectsDrawer.value = false
        _eyedropperTarget.value = EyedropperTarget.NONE
        if (_isInlineTextEditing.value) {
            confirmTextBox()
            return
        }
        if (_activeToolDrawer.value == ToolDrawerTab.TEXT &&
            _document.value.selectedLayerId == null &&
            _draftText.value.isNotBlank()
        ) {
            confirmTextBox()
            return
        }
        endTransformTransaction()
        _isEditingFillMedia.value = false
        _activeToolDrawer.value = ToolDrawerTab.NONE
        _draftText.value = ""
        lastAppliedCaseMode = null
        selectLayer(null)
    }

    fun toggleLayersDrawer() {
        val next = !_showLayersDrawer.value
        _showLayersDrawer.value = next
        if (next) _showProjectsDrawer.value = false
    }

    fun setShowLayersDrawer(open: Boolean) {
        _showLayersDrawer.value = open
        if (open) _showProjectsDrawer.value = false
    }

    fun toggleProjectsDrawer() {
        val next = !_showProjectsDrawer.value
        _showProjectsDrawer.value = next
        if (next) _showLayersDrawer.value = false
    }

    fun setShowProjectsDrawer(open: Boolean) {
        _showProjectsDrawer.value = open
        if (open) _showLayersDrawer.value = false
    }

    fun toggleMultiSelectMode() {
        val next = !_isMultiSelectMode.value
        _isMultiSelectMode.value = next
        if (!next) {
            val primary = _document.value.selectedLayerId ?: _document.value.selectionOrder.lastOrNull()
            _document.value = _document.value.copy(
                selectedLayerId = primary,
                selectionOrder = listOfNotNull(primary)
            )
        }
    }

    fun toggleZoomMode() {
        _isZoomMode.value = !_isZoomMode.value
    }

    fun setZoomMode(enabled: Boolean) {
        _isZoomMode.value = enabled
    }

    fun toggleStretchLock() {
        val cur = _transformLocks.value
        _transformLocks.value = cur.copy(stretchLocked = !cur.stretchLocked)
    }

    fun toggleZoomLock() {
        val cur = _transformLocks.value
        _transformLocks.value = cur.copy(zoomLocked = !cur.zoomLocked)
    }

    fun toggleRotationLock() {
        val cur = _transformLocks.value
        _transformLocks.value = cur.copy(rotationLocked = !cur.rotationLocked)
    }

    fun togglePositionLock() {
        val cur = _transformLocks.value
        _transformLocks.value = cur.copy(positionLocked = !cur.positionLocked)
    }

    fun updateCanvasViewportTransform(zoomDelta: Float, panDx: Float, panDy: Float) {
        // Canvas position and zoom are permanently locked (1x, 0 pan); only objects transform inside the canvas.
        _canvasZoom.value = 1f
        _canvasPan.value = 0f to 0f
    }

    fun resetCanvasViewport() {
        _canvasZoom.value = 1f
        _canvasPan.value = 0f to 0f
    }

    fun setEyedropperActive(active: Boolean, target: EyedropperTarget = EyedropperTarget.SELECTED_LAYER) {
        _eyedropperTarget.value = if (active) target else EyedropperTarget.NONE
    }

    fun startEyedropper(target: EyedropperTarget) {
        _eyedropperTarget.value = target
    }

    fun applyEyedropperColor(argbInt: Int) {
        val opaqueLong = (argbInt.toLong() and 0xFFFFFFFFL) or 0xFF000000L
        val currentTarget = _eyedropperTarget.value
        val selId = _document.value.selectedLayerId
        when (currentTarget) {
            EyedropperTarget.SELECTED_LAYER -> {
                applyColorToSelectedLayer(opaqueLong)
            }
            EyedropperTarget.FILTER_STROKE -> {
                updateSelectedLayerEffectStyle({ eff ->
                    eff.copy(
                        strokeWidth = if (eff.strokeWidth <= 0.5f) 4f else eff.strokeWidth,
                        strokeColorArgb = opaqueLong
                    )
                })
            }
            EyedropperTarget.FILTER_GLOW -> {
                updateSelectedLayerEffectStyle({ eff ->
                    eff.copy(
                        glowEnabled = true,
                        glowColorArgb = opaqueLong
                    )
                })
            }
            EyedropperTarget.FILTER_FILL -> {
                setSelectedLayerFillColor(opaqueLong)
            }
            EyedropperTarget.FILTER_ACCENT,
            EyedropperTarget.OUTLINE_3D_COLOR,
            EyedropperTarget.OUTLINE_3D_GRADIENT_END,
            EyedropperTarget.OUTLINE_3D_RIM,
            EyedropperTarget.OUTLINE_SHADOW_COLOR -> {
                fun updateAccentColor(accent: LayerAccentStyle): LayerAccentStyle = when (currentTarget) {
                    EyedropperTarget.FILTER_ACCENT -> accent.copy(accentColorArgb = opaqueLong)
                    EyedropperTarget.OUTLINE_3D_COLOR -> accent.copy(threeDColorArgb = opaqueLong)
                    EyedropperTarget.OUTLINE_3D_GRADIENT_END -> accent.copy(threeDGradientEndArgb = opaqueLong)
                    EyedropperTarget.OUTLINE_3D_RIM -> accent.copy(threeDRimColorArgb = opaqueLong)
                    EyedropperTarget.OUTLINE_SHADOW_COLOR -> accent.copy(shadowColorArgb = opaqueLong)
                    else -> accent
                }
                if (_activeToolDrawer.value == ToolDrawerTab.OUTLINE && selId != null) {
                    updateOutlineDraft(selId, ::updateAccentColor)
                } else {
                    updateSelectedLayerEffectStyle({ eff -> eff.copy(accent = updateAccentColor(eff.accent)) })
                }
            }
            EyedropperTarget.ADJUST_HSL_COLOR -> {
                _adjustHslPickedColorArgb.value = opaqueLong.toInt()
            }
            EyedropperTarget.NONE -> Unit
        }
        _eyedropperTarget.value = EyedropperTarget.NONE
    }

    fun setThemeMode(mode: com.example.data.AppThemeMode) {
        _themeModeOverride.value = mode
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun toggleTheme() {
        val next = if (settings.value.themeMode == com.example.data.AppThemeMode.DARK) {
            com.example.data.AppThemeMode.LIGHT
        } else {
            com.example.data.AppThemeMode.DARK
        }
        setThemeMode(next)
    }

    fun setPreviewWindowEnabled(enabled: Boolean) {
        _previewWindowOverride.value = enabled
        viewModelScope.launch { settingsRepository.setPreviewWindowEnabled(enabled) }
    }

    fun setTabHideFeatureEnabled(enabled: Boolean) {
        _tabHideOverride.value = enabled
        viewModelScope.launch { settingsRepository.setTabHideFeatureEnabled(enabled) }
    }

    fun hideTab(tabId: String) {
        val updated = (_hiddenTabIdsOverride.value ?: settings.value.hiddenTabIds) + tabId
        _hiddenTabIdsOverride.value = updated
        viewModelScope.launch { settingsRepository.setHiddenTabIds(updated) }
    }

    fun unhideTab(tabId: String) {
        val updated = (_hiddenTabIdsOverride.value ?: settings.value.hiddenTabIds) - tabId
        _hiddenTabIdsOverride.value = updated
        viewModelScope.launch { settingsRepository.setHiddenTabIds(updated) }
    }

    fun setCreatorViewEnabled(enabled: Boolean) {
        _creatorViewEnabledOverride.value = enabled
        viewModelScope.launch { settingsRepository.setCreatorViewEnabled(enabled) }
    }

    fun setCreatorViewColorArgb(argb: Long) {
        _creatorViewColorOverride.value = argb
        viewModelScope.launch { settingsRepository.setCreatorViewColorArgb(argb) }
    }

    fun setKeepLocalMediaCopy(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setKeepLocalMediaCopy(enabled) }
    }

    fun setUnlimitedLayers(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setUnlimitedLayers(enabled) }
    }

    private fun shouldAutoSave(doc: ProjectDocument): Boolean {
        return hasSavedCurrentProjectOnce ||
            doc.layers.isNotEmpty() ||
            doc.background != BackgroundConfig() ||
            doc.canvas != CanvasDimensions.SQUARE_1_1
    }

    private var immediateAutoSaveJob: Job? = null

    private fun currentViewportAspectRatio(): Float {
        val (vpW, vpH) = _canvasViewportSizePx.value
        return (vpW / vpH.coerceAtLeast(1f)).coerceIn(0.2f, 5f)
    }

    private fun triggerAutoSave(doc: ProjectDocument = _document.value) {
        if (!shouldAutoSave(doc)) return
        hasSavedCurrentProjectOnce = true
        val vpRatio = currentViewportAspectRatio()
        immediateAutoSaveJob = CoroutineScope(Dispatchers.IO + NonCancellable).launch {
            projectRepository.saveDocument(doc, null)
        }
        autoSaveThumbJob?.cancel()
        autoSaveThumbJob = viewModelScope.launch(Dispatchers.IO) {
            delay(450L)
            if (_document.value.id == doc.id && projectRepository.loadDocument(doc.id) != null) {
                val thumbPath = runCatching {
                    mediaManager.saveProjectThumbnail(doc, fontRenderEngine, vpRatio)
                }.getOrNull()
                if (_document.value.id == doc.id && projectRepository.loadDocument(doc.id) != null) {
                    projectRepository.saveDocument(doc, thumbPath)
                }
            }
        }
    }

    fun flushAutoSave() {
        val doc = _document.value
        if (!shouldAutoSave(doc)) return
        hasSavedCurrentProjectOnce = true
        val vpRatio = currentViewportAspectRatio()
        autoSaveThumbJob?.cancel()
        immediateAutoSaveJob = CoroutineScope(Dispatchers.IO + NonCancellable).launch {
            projectRepository.saveDocument(doc, null)
            val thumbPath = runCatching {
                mediaManager.saveProjectThumbnail(doc, fontRenderEngine, vpRatio)
            }.getOrNull()
            projectRepository.saveDocument(doc, thumbPath)
        }
    }

    override fun onCleared() {
        flushAutoSave()
        (backgroundRemover as? OnnxBackgroundRemover)?.close()
        super.onCleared()
    }

    fun createNewProject() {
        activeTransactionBaseline = null
        autoSaveThumbJob?.cancel()
        hasSavedCurrentProjectOnce = false
        undoStack.clear()
        redoStack.clear()
        _canUndo.value = false
        _canRedo.value = false
        _canvasZoom.value = 1f
        _canvasPan.value = 0f to 0f
        _isZoomMode.value = false
        _isMultiSelectMode.value = false
        _showLayersDrawer.value = false
        _showProjectsDrawer.value = false
        _activeToolDrawer.value = ToolDrawerTab.NONE
        resetActiveDrawSession()
        _outlineDraftAccents.value = emptyMap()
        _activeOutlineDetailMode.value = null
        _isEditingFillMedia.value = false
        _eyedropperTarget.value = EyedropperTarget.NONE
        _draftText.value = ""
        lastAppliedCaseMode = null
        val s = settings.value
        val fresh = ProjectDocument(
            id = UUID.randomUUID().toString(),
            title = "Project ${projectHistory.value.size + 1}",
            canvas = CanvasDimensions.SQUARE_1_1,
            background = BackgroundConfig(),
            layers = emptyList(),
            selectedLayerId = null,
            selectionOrder = emptyList(),
            emojiSourceMode = s.emojiSourceMode,
            appEmojiFontId = s.appEmojiFontId
        )
        _document.value = fresh
    }

    suspend fun openProjectFromHistory(projectId: String): Boolean {
        runCatching { immediateAutoSaveJob?.join() }
        val rawLoaded = projectRepository.loadDocument(projectId) ?: return false
        val loaded = rawLoaded.copy(
            background = rawLoaded.background.copy(checkerboardPreviewEnabled = false)
        )
        activeTransactionBaseline = null
        autoSaveThumbJob?.cancel()
        hasSavedCurrentProjectOnce = true
        undoStack.clear()
        redoStack.clear()
        _canUndo.value = false
        _canRedo.value = false
        _canvasZoom.value = 1f
        _canvasPan.value = 0f to 0f
        _isZoomMode.value = false
        _isMultiSelectMode.value = false
        _showLayersDrawer.value = false
        _showProjectsDrawer.value = false
        _activeToolDrawer.value = ToolDrawerTab.NONE
        resetActiveDrawSession()
        _outlineDraftAccents.value = emptyMap()
        _activeOutlineDetailMode.value = null
        _isEditingFillMedia.value = false
        _eyedropperTarget.value = EyedropperTarget.NONE
        _draftText.value = ""
        lastAppliedCaseMode = null
        preloadProjectAssetsSync(loaded)
        _document.value = loaded
        syncPinnedFonts()
        return true
    }

    suspend fun switchProjectInEditor(targetProjectId: String): Boolean {
        val currentDoc = _document.value
        if (currentDoc.id == targetProjectId) {
            _showProjectsDrawer.value = false
            return true
        }
        // Auto-backup the currently open project so no work is ever lost or deleted
        val thumbPath = mediaManager.saveProjectThumbnail(currentDoc, fontRenderEngine, currentViewportAspectRatio())
        projectRepository.saveDocument(currentDoc, thumbPath)
        val switched = openProjectFromHistory(targetProjectId)
        if (switched) {
            _statusBanner.value = "Switched to \"${_document.value.title}\" (previous saved)"
        }
        return switched
    }

    fun deleteHistoryProject(projectId: String) {
        viewModelScope.launch {
            projectRepository.deleteProject(projectId)
        }
    }

    fun deleteHistoryProjects(projectIds: Set<String>) {
        if (projectIds.isEmpty()) return
        viewModelScope.launch {
            projectRepository.deleteProjects(projectIds)
            _statusBanner.value = "Deleted ${projectIds.size} project${if (projectIds.size == 1) "" else "s"}"
        }
    }

    fun saveHistoryProjectToDevice(projectId: String) {
        viewModelScope.launch {
            val doc = projectRepository.loadDocument(projectId)
            if (doc == null) {
                _statusBanner.value = "Unable to load project"
                return@launch
            }
            val vpRatio = currentViewportAspectRatio()
            val thumbPath = mediaManager.saveProjectThumbnail(doc, fontRenderEngine, vpRatio)
            projectRepository.saveDocument(doc, thumbPath)
            val s = settings.value
            val targetLongEdge = when (s.exportResolutionPreset) {
                ExportResolutionPreset.RES_5K -> 5120
                ExportResolutionPreset.RES_4K -> 3840
                ExportResolutionPreset.RES_2K -> 2048
                ExportResolutionPreset.CUSTOM -> maxOf(s.exportCustomWidth, s.exportCustomHeight).coerceIn(64, 5120)
            }
            val res = mediaManager.exportAutoCroppedImageToAppAndGallery(
                document = doc,
                fontRenderEngine = fontRenderEngine,
                format = s.exportFormat,
                viewportAspectRatio = vpRatio,
                targetLongEdge = targetLongEdge
            )
            res.onSuccess { exported ->
                val dest = if (exported.galleryUri != null) "Pictures/PixelForge" else "App Exports"
                _statusBanner.value = "Saved \"${doc.title}\" (${exported.width}×${exported.height}px ${s.exportFormat.label}) to $dest"
                refreshSavedMedia()
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Save failed"
            }
        }
    }

    private suspend fun preloadProjectAssetsSync(doc: ProjectDocument) {
        val map = _imageBitmaps.value.toMutableMap()
        val missing = collectAllBitmapUris(doc.layers).filterNot { map.containsKey(it) }
        if (missing.isEmpty()) return
        withContext(Dispatchers.IO) {
            missing.forEach { uri ->
                mediaManager.decodeRgba8888Bitmap(uri, maxDimension = null)?.let {
                    map[uri] = it
                }
            }
        }
        _imageBitmaps.value = map
    }

    private fun collectImageLayers(layers: List<EditorLayer>): List<ImageLayer> {
        val out = mutableListOf<ImageLayer>()
        for (layer in layers) {
            when (layer) {
                is ImageLayer -> out.add(layer)
                is GroupLayer -> out.addAll(collectImageLayers(layer.children))
                else -> Unit
            }
        }
        return out
    }

    private fun collectAllBitmapUris(layers: List<EditorLayer>): List<String> {
        val out = mutableListOf<String>()
        for (layer in layers) {
            if (layer is ImageLayer) out.add(layer.uriString)
            layer.fillStyle.fillMediaUri?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            layer.eraseMaskUri?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            if (layer is GroupLayer) out.addAll(collectAllBitmapUris(layer.children))
        }
        return out
    }

    private fun resetSnapDetents() {
        snapXLocked = false
        snapXEscape = 0f
        snapYLocked = false
        snapYEscape = 0f
        snapRotTarget = null
        snapRotEscape = 0f
        _snapGuides.value = CanvasSnapGuidesState()
    }

    fun beginTransformTransaction() {
        if (activeTransactionBaseline == null) {
            activeTransactionBaseline = _document.value
            resetSnapDetents()
        }
    }

    fun endTransformTransaction() {
        resetSnapDetents()
        val baseline = activeTransactionBaseline ?: return
        activeTransactionBaseline = null
        val current = _document.value
        if (baseline != current) {
            undoStack.addLast(baseline)
            if (undoStack.size > 40) undoStack.removeFirst()
            redoStack.clear()
            _canUndo.value = undoStack.isNotEmpty()
            _canRedo.value = false
            syncPinnedFonts()
            triggerAutoSave(current)
        }
    }

    private fun commitChange(transform: (ProjectDocument) -> ProjectDocument) {
        val baseline = activeTransactionBaseline ?: _document.value
        activeTransactionBaseline = null
        val next = transform(_document.value)
        if (baseline == next) return
        undoStack.addLast(baseline)
        if (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = false
        _document.value = next
        syncPinnedFonts()
        triggerAutoSave(next)
    }

    fun undo() {
        endTransformTransaction()
        if (undoStack.isEmpty()) return
        val current = _document.value
        val prev = undoStack.removeLast()
        redoStack.addLast(current)
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
        _document.value = prev
        _outlineDraftAccents.value = emptyMap()
        _activeOutlineDetailMode.value = null
        if (_activeToolDrawer.value == ToolDrawerTab.DRAW) {
            syncActiveDrawingBitmapFromDocument()
        }
        triggerAutoSave(prev)
    }

    fun redo() {
        endTransformTransaction()
        if (redoStack.isEmpty()) return
        val current = _document.value
        val next = redoStack.removeLast()
        undoStack.addLast(current)
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
        _document.value = next
        _outlineDraftAccents.value = emptyMap()
        _activeOutlineDetailMode.value = null
        if (_activeToolDrawer.value == ToolDrawerTab.DRAW) {
            syncActiveDrawingBitmapFromDocument()
        }
        triggerAutoSave(next)
    }

    private fun canAddLayer(extraCount: Int = 1): Boolean = true

    fun selectLayer(layerId: String?) {
        endTransformTransaction()
        lastAppliedCaseMode = null
        _isEditingFillMedia.value = false
        if (layerId != _document.value.selectedLayerId) {
            _activeOutlineDetailMode.value = null
        }
        if (layerId == null) {
            if (_activeToolDrawer.value == ToolDrawerTab.THREE_D ||
                _activeToolDrawer.value == ToolDrawerTab.CROP ||
                _activeToolDrawer.value == ToolDrawerTab.FILTER ||
                _activeToolDrawer.value == ToolDrawerTab.TEXTURE ||
                _activeToolDrawer.value == ToolDrawerTab.FORMAT ||
                _activeToolDrawer.value == ToolDrawerTab.POSITION
            ) {
                if (_activeToolDrawer.value == ToolDrawerTab.CROP) {
                    clearCropSession()
                }
                _activeToolDrawer.value = ToolDrawerTab.NONE
            }
            _isMultiSelectMode.value = false
            _document.value = _document.value.copy(
                selectedLayerId = null,
                selectionOrder = emptyList()
            )
            return
        }
        if (_isMultiSelectMode.value) {
            toggleMultiSelectLayer(layerId)
            return
        }
        _document.value = _document.value.copy(
            selectedLayerId = layerId,
            selectionOrder = listOf(layerId)
        )
        val layer = findLayerRecursive(_document.value.layers, layerId)
        val currentTab = _activeToolDrawer.value
        val tabIncompatible = when (currentTab) {
            ToolDrawerTab.TEXT,
            ToolDrawerTab.FONT,
            ToolDrawerTab.FORMAT,
            ToolDrawerTab.SPACING,
            ToolDrawerTab.LINE_SPACING -> !isTextToolCompatible(layer)
            ToolDrawerTab.ADJUST,
            ToolDrawerTab.REMOVE -> !isPhotoToolCompatible(layer)
            ToolDrawerTab.CROP,
            ToolDrawerTab.ERASER,
            ToolDrawerTab.DRAW -> true
            else -> false
        }
        if (tabIncompatible) {
            closeToolDrawer()
        }
        representativeTextLayer(layer)?.let { repText ->
            fontRepository.selectFont(repText.fontId)
            _draftTextStyle.value = repText
        }
    }

    fun onCanvasLayerTapped(layerId: String) {
        val targetLayer = findLayerRecursive(_document.value.layers, layerId)
        if (targetLayer == null || isLayerOrAncestorLocked(_document.value.layers, layerId)) {
            onEmptyCanvasAreaTapped()
            return
        }
        val previousSelectedId = _document.value.selectedLayerId
        _showLayersDrawer.value = false
        _showProjectsDrawer.value = false
        if (_isInlineTextEditing.value && previousSelectedId != layerId) {
            _isInlineTextEditing.value = false
        }
        if (previousSelectedId != layerId) {
            _isEditingFillMedia.value = false
            _activeOutlineDetailMode.value = null
            if (_isMultiSelectMode.value) {
                _isMultiSelectMode.value = false
            }
        }
        selectLayer(layerId)
    }

    fun onCanvasLayerDoubleTapped(layerId: String) {
        val targetLayer = findLayerRecursive(_document.value.layers, layerId) ?: return
        if (isLayerOrAncestorLocked(_document.value.layers, layerId)) return
        if (_isMultiSelectMode.value) {
            _isMultiSelectMode.value = false
        }
        if (targetLayer is TextLayer) {
            selectLayer(layerId)
            _activeToolDrawer.value = ToolDrawerTab.NONE
            _isInlineTextEditing.value = true
        }
    }

    fun enterMultiSelectWithLayer(layerId: String) {
        lastAppliedCaseMode = null
        val current = _document.value
        val existingOrder = current.effectiveSelectionOrder.toMutableList()
        if (layerId !in existingOrder) {
            existingOrder.add(layerId)
        }
        _isMultiSelectMode.value = true
        _document.value = current.copy(
            selectedLayerId = layerId,
            selectionOrder = existingOrder
        )
        val layer = findLayerRecursive(_document.value.layers, layerId)
        if (layer is TextLayer) {
            fontRepository.selectFont(layer.fontId)
            _draftTextStyle.value = layer
        }
    }

    fun toggleMultiSelectLayer(layerId: String) {
        lastAppliedCaseMode = null
        val current = _document.value
        val existingOrder = current.effectiveSelectionOrder.toMutableList()
        if (layerId in existingOrder) {
            existingOrder.remove(layerId)
        } else {
            existingOrder.add(layerId)
        }
        if (existingOrder.isEmpty()) {
            _isMultiSelectMode.value = false
        } else if (existingOrder.size > 1) {
            _isMultiSelectMode.value = true
        }
        val nextPrimary = existingOrder.lastOrNull()
        _document.value = current.copy(
            selectedLayerId = nextPrimary,
            selectionOrder = existingOrder
        )
        val layer = findLayerRecursive(_document.value.layers, nextPrimary)
        if (layer is TextLayer) {
            fontRepository.selectFont(layer.fontId)
            _draftTextStyle.value = layer
        }
    }

    fun stagePickedPhotosForCrop(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (!canAddLayer(1)) return
        viewModelScope.launch {
            val doc = _document.value
            val staged = mutableListOf<PendingImportPhoto>()
            for (uri in uris) {
                val meta = mediaManager.importImage(
                    sourceUri = uri,
                    projectId = doc.id,
                    keepLocalCopy = true
                )
                val bmp = mediaManager.decodeRgba8888Bitmap(meta.uriString, maxDimension = null)
                if (bmp != null) {
                    staged.add(
                        PendingImportPhoto(
                            uriString = meta.uriString,
                            displayName = meta.displayName.substringBeforeLast('.').take(18).ifBlank { "Photo" },
                            originalWidth = meta.width,
                            originalHeight = meta.height,
                            previewBitmap = bmp
                        )
                    )
                }
            }
            if (staged.isNotEmpty()) {
                _pendingCropQueue.value = _pendingCropQueue.value + staged
            }
        }
    }

    fun discardCurrentPendingCrop() {
        val queue = _pendingCropQueue.value
        if (queue.isEmpty()) return
        _pendingCropQueue.value = queue.drop(1)
    }

    fun commitCurrentPendingCrop(crop: ImageCropRect, cropShape: ImageCropShape) {
        val queue = _pendingCropQueue.value
        val current = queue.firstOrNull() ?: return
        _pendingCropQueue.value = queue.drop(1)
        if (!canAddLayer(1)) return

        val decodedMap = _imageBitmaps.value.toMutableMap()
        decodedMap[current.uriString] = current.previewBitmap
        _imageBitmaps.value = decodedMap

        val layer = ImageLayer(
            name = current.displayName,
            uriString = current.uriString,
            originalWidth = current.originalWidth,
            originalHeight = current.originalHeight,
            crop = crop.normalized(),
            cropShape = cropShape
        )
        commitChange { doc ->
            doc.copy(
                layers = doc.layers + layer,
                selectedLayerId = layer.id,
                selectionOrder = listOf(layer.id)
            )
        }
    }

    fun addImagesFromPicker(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (!canAddLayer(1)) return
        viewModelScope.launch {
            val doc = _document.value
            val importedLayers = mutableListOf<ImageLayer>()
            val decodedMap = _imageBitmaps.value.toMutableMap()

            for (uri in uris) {
                val meta = mediaManager.importImage(
                    sourceUri = uri,
                    projectId = doc.id,
                    keepLocalCopy = true
                )
                val bmp = mediaManager.decodeRgba8888Bitmap(meta.uriString, maxDimension = null)
                if (bmp != null) {
                    decodedMap[meta.uriString] = bmp
                }
                val stagger = importedLayers.size * 0.04f
                importedLayers.add(
                    ImageLayer(
                        name = meta.displayName.substringBeforeLast('.').take(18).ifBlank { "Photo" },
                        uriString = meta.uriString,
                        originalWidth = meta.width,
                        originalHeight = meta.height,
                        offsetXNorm = stagger,
                        offsetYNorm = stagger
                    )
                )
            }

            if (importedLayers.isNotEmpty()) {
                _imageBitmaps.value = decodedMap
                val addedLastId = importedLayers.last().id
                commitChange { current ->
                    current.copy(
                        layers = current.layers + importedLayers,
                        selectedLayerId = addedLastId,
                        selectionOrder = listOf(addedLastId)
                    )
                }
            }
        }
    }

    fun openTextToolDrawer() {
        if (_activeToolDrawer.value == ToolDrawerTab.TEXT) {
            closeToolDrawer()
            return
        }
        val current = _document.value
        val selected = findLayerRecursive(current.layers, current.selectedLayerId)
        if (selected is TextLayer) {
            fontRepository.selectFont(selected.fontId)
            _draftTextStyle.value = selected
        } else {
            _draftText.value = ""
            _draftTextStyle.value = _draftTextStyle.value.copy(fontId = fontRepository.selectedFontId.value)
        }
        lastAppliedCaseMode = null
        _activeToolDrawer.value = ToolDrawerTab.TEXT
    }

    fun startNewTextDraft() {
        if (_isInlineTextEditing.value && _document.value.selectedLayerId == null) {
            cancelInlineTextEditing()
            return
        }
        lastAppliedCaseMode = null
        _draftText.value = ""
        _draftTextStyle.value = TextLayer(
            text = "",
            fontId = fontRepository.selectedFontId.value
        )
        _document.value = _document.value.copy(
            selectedLayerId = null,
            selectionOrder = emptyList()
        )
        _activeToolDrawer.value = ToolDrawerTab.NONE
        _isInlineTextEditing.value = true
    }

    fun cancelInlineTextEditing() {
        _isInlineTextEditing.value = false
        if (_document.value.selectedLayerId == null) {
            _draftText.value = ""
            lastAppliedCaseMode = null
        }
    }

    fun updateDraftText(text: String) {
        lastAppliedCaseMode = null
        _draftText.value = text
    }

    fun updateDraftStyle(transform: (TextLayer) -> TextLayer) {
        _draftTextStyle.value = transform(_draftTextStyle.value)
    }

    fun confirmTextBox() {
        val current = _document.value
        val selected = findLayerRecursive(current.layers, current.selectedLayerId)
        if (isTextToolCompatible(selected)) {
            saveProjectToHistory(silent = true)
            _isInlineTextEditing.value = false
            _activeToolDrawer.value = ToolDrawerTab.NONE
            _isMultiSelectMode.value = false
            return
        }

        val raw = _draftText.value
        if (raw.isBlank()) {
            // Do not add empty unconfirmed draft text
            _draftText.value = ""
            lastAppliedCaseMode = null
            _isInlineTextEditing.value = false
            _activeToolDrawer.value = ToolDrawerTab.NONE
            return
        }

        if (!canAddLayer()) return
        val style = _draftTextStyle.value
        val fontId = fontRepository.selectedFontId.value
        val isEmojiFont = fontRenderEngine.getMetadata(fontId)?.classification?.name?.contains("EMOJI") == true
        val resolvedText = raw.trimEnd()
        val newLayer = style.copy(
            id = UUID.randomUUID().toString(),
            name = resolvedText.take(14).ifBlank { "Text" },
            text = resolvedText,
            fontId = fontId,
            fontSizeSp = if (isEmojiFont && style.fontSizeSp < 48f) 52f else style.fontSizeSp
        )
        commitChange { doc ->
            doc.copy(
                layers = doc.layers + newLayer,
                selectedLayerId = newLayer.id,
                selectionOrder = listOf(newLayer.id)
            )
        }
        _draftText.value = ""
        lastAppliedCaseMode = null
        _isInlineTextEditing.value = false
        _activeToolDrawer.value = ToolDrawerTab.NONE
    }

    fun addTextLayer(initialText: String = "New Text"): String? {
        if (!canAddLayer()) return null
        val fontId = fontRepository.selectedFontId.value
        val isEmojiFont = fontRenderEngine.getMetadata(fontId)?.classification?.name?.contains("EMOJI") == true
        val textValue = if (isEmojiFont && initialText == "New Text") "😀🚀🌈✨" else initialText
        val newLayer = TextLayer(
            name = textValue.take(14).ifBlank { "Text" },
            text = textValue,
            fontId = fontId,
            fontSizeSp = if (isEmojiFont) 52f else 38f
        )
        commitChange { current ->
            current.copy(
                layers = current.layers + newLayer,
                selectedLayerId = newLayer.id,
                selectionOrder = listOf(newLayer.id)
            )
        }
        return newLayer.id
    }

    fun updateSelectedTextLayer(transform: (TextLayer) -> TextLayer) {
        val selId = _document.value.selectedLayerId
        val existing = findLayerRecursive(_document.value.layers, selId)
        if (selId == null || !isTextToolCompatible(existing)) {
            updateDraftStyle(transform)
            return
        }
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { target ->
                    mapLeafLayersWithinTarget(target) { layer ->
                        if (layer is TextLayer && !layer.locked) {
                            val updated = transform(layer)
                            updated.copy(name = updated.text.take(14).ifBlank { "Text" })
                        } else layer
                    }
                }
            )
        }
    }

    fun updateSelectedTextLayerTransient(transform: (TextLayer) -> TextLayer) {
        val selId = _document.value.selectedLayerId
        val existing = findLayerRecursive(_document.value.layers, selId)
        if (selId == null || !isTextToolCompatible(existing)) {
            updateDraftStyle(transform)
            return
        }
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { target ->
                mapLeafLayersWithinTarget(target) { layer ->
                    if (layer is TextLayer && !layer.locked) {
                        val updated = transform(layer)
                        updated.copy(name = updated.text.take(14).ifBlank { "Text" })
                    } else layer
                }
            }
        )
    }

    fun updateSelectedTextTransient(text: String) {
        lastAppliedCaseMode = null
        val selId = _document.value.selectedLayerId
        val existing = findLayerRecursive(_document.value.layers, selId)
        if (existing !is TextLayer || selId == null) {
            _draftText.value = text
            return
        }
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { layer ->
                if (layer is TextLayer) {
                    layer.copy(
                        text = text,
                        name = text.take(14).ifBlank { "Text" },
                        textCaseMode = null,
                        preCaseText = null
                    )
                } else layer
            }
        )
    }

    fun cycleTextCase(): TextCaseMode {
        val nextMode = when (lastAppliedCaseMode) {
            null -> TextCaseMode.LOWERCASE
            TextCaseMode.LOWERCASE -> TextCaseMode.UPPERCASE
            TextCaseMode.UPPERCASE -> TextCaseMode.TITLE_CASE
            TextCaseMode.TITLE_CASE -> TextCaseMode.LOWERCASE
        }
        lastAppliedCaseMode = nextMode

        val selId = _document.value.selectedLayerId
        val selected = findLayerRecursive(_document.value.layers, selId)
        if (isTextToolCompatible(selected) && selId != null) {
            commitChange { doc ->
                doc.copy(
                    layers = mapLayerRecursive(doc.layers, selId) { target ->
                        mapLeafLayersWithinTarget(target) { layer ->
                            if (layer is TextLayer && !layer.locked) {
                                val transformed = TextCaseTransformer.apply(layer.text, nextMode)
                                layer.copy(
                                    text = transformed,
                                    name = transformed.take(14).ifBlank { "Text" },
                                    textCaseMode = nextMode
                                )
                            } else layer
                        }
                    }
                )
            }
        } else {
            _draftText.value = TextCaseTransformer.apply(_draftText.value, nextMode)
        }
        return nextMode
    }

    fun applyTextCaseMode(mode: TextCaseMode) {
        val selId = _document.value.selectedLayerId ?: return
        val selected = findLayerRecursive(_document.value.layers, selId)
        val repText = representativeTextLayer(selected) ?: return
        if (isTextToolCompatible(selected)) {
            val togglingOff = repText.textCaseMode == mode
            lastAppliedCaseMode = if (togglingOff) null else mode
            commitChange { doc ->
                doc.copy(
                    layers = mapLayerRecursive(doc.layers, selId) { target ->
                        mapLeafLayersWithinTarget(target) { layer ->
                            if (layer is TextLayer && !layer.locked) {
                                if (togglingOff) {
                                    val restored = layer.preCaseText ?: layer.text
                                    layer.copy(
                                        text = restored,
                                        name = restored.take(14).ifBlank { "Text" },
                                        textCaseMode = null,
                                        preCaseText = null
                                    )
                                } else {
                                    val baseText = layer.preCaseText ?: layer.text
                                    val transformed = TextCaseTransformer.apply(baseText, mode)
                                    layer.copy(
                                        text = transformed,
                                        name = transformed.take(14).ifBlank { "Text" },
                                        textCaseMode = mode,
                                        preCaseText = baseText
                                    )
                                }
                            } else layer
                        }
                    }
                )
            }
        }
    }

    fun toggleTextAlignment(option: TextAlignOption) {
        updateSelectedTextLayer { layer ->
            val currentActive = layer.explicitAlign ?: layer.align.takeIf { it != TextAlignOption.CENTER }
            if (currentActive == option) {
                layer.copy(align = TextAlignOption.CENTER, explicitAlign = null)
            } else {
                layer.copy(align = option, explicitAlign = option)
            }
        }
    }

    fun toggleSpacingEnabled(enabled: Boolean? = null) {
        val selId = _document.value.selectedLayerId
        val selected = findLayerRecursive(_document.value.layers, selId)
        if (selId == null || !isTextToolCompatible(selected)) {
            updateDraftStyle { it.copy(spacingEnabled = enabled ?: !it.spacingEnabled) }
            return
        }
        updateSelectedTextLayer { layer ->
            layer.copy(spacingEnabled = enabled ?: !layer.spacingEnabled)
        }
    }

    fun resetSelectedSpacing() {
        val selId = _document.value.selectedLayerId
        val selected = findLayerRecursive(_document.value.layers, selId)
        if (selId == null || !isTextToolCompatible(selected)) {
            updateDraftStyle {
                it.copy(letterSpacing = 0f, wordSpacing = 0f, spacingEnabled = true)
            }
            return
        }
        updateSelectedTextLayer { layer ->
            layer.copy(letterSpacing = 0f, wordSpacing = 0f, spacingEnabled = true)
        }
    }

    fun ensureImageLayerSelectedForAdjust(): ImageLayer? {
        val doc = _document.value
        val selected = findLayerRecursive(doc.layers, doc.selectedLayerId)
        if (selected is ImageLayer) return selected
        if (isPhotoGroupLayer(selected)) {
            return representativeImageLayer(selected)
        }
        val lastPhoto = collectImageLayers(doc.layers).lastOrNull()
        if (lastPhoto != null) {
            _document.value = doc.copy(
                selectedLayerId = lastPhoto.id,
                selectionOrder = listOf(lastPhoto.id)
            )
        }
        return lastPhoto
    }

    fun updateSelectedImageAdjustments(transform: (ImageAdjustments) -> ImageAdjustments) {
        val doc = _document.value
        val selected = findLayerRecursive(doc.layers, doc.selectedLayerId)
        val targetId = if (isPhotoGroupLayer(selected) && selected != null) {
            selected.id
        } else {
            ensureImageLayerSelectedForAdjust()?.id ?: return
        }
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, targetId) { target ->
                mapLeafLayersWithinTarget(target) { layer ->
                    if (layer is ImageLayer && !layer.locked) {
                        layer.copy(adjustments = transform(layer.adjustments))
                    } else layer
                }
            }
        )
    }

    fun resetSelectedImageAdjustments() {
        val doc = _document.value
        val selected = findLayerRecursive(doc.layers, doc.selectedLayerId)
        val targetId = if (isPhotoGroupLayer(selected) && selected != null) {
            selected.id
        } else {
            ensureImageLayerSelectedForAdjust()?.id ?: return
        }
        commitChange { current ->
            current.copy(
                layers = mapLayerRecursive(current.layers, targetId) { target ->
                    mapLeafLayersWithinTarget(target) { layer ->
                        if (layer is ImageLayer && !layer.locked) {
                            layer.copy(adjustments = ImageAdjustments())
                        } else layer
                    }
                }
            )
        }
    }

    fun updateSelectedLayerCropTransient(transform: (ImageCropRect) -> ImageCropRect) {
        val selId = _document.value.selectedLayerId ?: return
        val target = findLayerRecursive(_document.value.layers, selId) ?: return
        if (target.locked) return
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { layer ->
                if (!layer.locked) {
                    layer
                        .withLiveCrop(liveCrop = transform(layer.liveCrop).normalized())
                        .withEffectToggles(cropEnabled = true)
                } else layer
            }
        )
    }

    fun updateSelectedLayerCrop(transform: (ImageCropRect) -> ImageCropRect) {
        val selId = _document.value.selectedLayerId ?: return
        val target = findLayerRecursive(_document.value.layers, selId) ?: return
        if (target.locked) return
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layer ->
                    if (!layer.locked) {
                        layer
                            .withLiveCrop(liveCrop = transform(layer.liveCrop).normalized())
                            .withEffectToggles(cropEnabled = true)
                    } else layer
                }
            )
        }
    }

    fun toggleSelectedLayerCropEnabled(enabled: Boolean? = null) {
        val selId = _document.value.selectedLayerId ?: return
        val target = findLayerRecursive(_document.value.layers, selId) ?: return
        if (target.locked) return
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layer ->
                    if (!layer.locked) {
                        layer.withEffectToggles(cropEnabled = enabled ?: !layer.cropEnabled)
                    } else layer
                }
            )
        }
    }

    fun resetSelectedLayerCrop() {
        val selId = _document.value.selectedLayerId ?: return
        val target = findLayerRecursive(_document.value.layers, selId) ?: return
        if (target.locked) return
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layer ->
                    if (!layer.locked) {
                        layer
                            .withLiveCrop(liveCrop = ImageCropRect())
                            .withEffectToggles(cropEnabled = true)
                    } else layer
                }
            )
        }
    }

    fun updateSelectedImageCropTransient(transform: (ImageCropRect) -> ImageCropRect) {
        val selected = findLayerRecursive(_document.value.layers, _document.value.selectedLayerId)
        if (selected != null) {
            updateSelectedLayerCropTransient(transform)
            return
        }
        val target = ensureImageLayerSelectedForAdjust() ?: return
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, target.id) { layer ->
                layer.withLiveCrop(liveCrop = transform(layer.liveCrop).normalized())
            }
        )
    }

    fun updateSelectedImageCrop(transform: (ImageCropRect) -> ImageCropRect) {
        val selected = findLayerRecursive(_document.value.layers, _document.value.selectedLayerId)
        if (selected != null) {
            updateSelectedLayerCrop(transform)
            return
        }
        val target = ensureImageLayerSelectedForAdjust() ?: return
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, target.id) { layer ->
                    layer.withLiveCrop(liveCrop = transform(layer.liveCrop).normalized())
                }
            )
        }
    }

    fun resetSelectedImageCrop() {
        updateSelectedImageCrop { ImageCropRect() }
    }

    fun setSelectedImageOpacity(opacity: Float) {
        val target = ensureImageLayerSelectedForAdjust() ?: return
        val clamped = opacity.coerceIn(0f, 1f)
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, target.id) { layer ->
                if (layer is ImageLayer) layer.copy(opacity = clamped) else layer
            }
        )
    }

    fun setSelectedLayerColorTransient(colorArgb: Long?) {
        val selId = _document.value.selectedLayerId ?: return
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = applyColorTransformToLayers(_document.value.layers, selId, colorArgb)
        )
    }

    fun applyColorToSelectedLayer(colorArgb: Long?) {
        val selId = _document.value.selectedLayerId ?: return
        commitChange { doc ->
            doc.copy(layers = applyColorTransformToLayers(doc.layers, selId, colorArgb))
        }
    }

    private fun applyColorTransformToLayers(
        layers: List<EditorLayer>,
        layerId: String,
        colorArgb: Long?
    ): List<EditorLayer> {
        return mapLayerRecursive(layers, layerId) { target ->
            mapLeafLayersWithinTarget(target) { layer ->
                when (layer) {
                    is TextLayer -> layer.copy(colorArgb = colorArgb ?: 0xFFFFFFFFL)
                    is ImageLayer -> layer.copy(tintColorArgb = colorArgb)
                    is GroupLayer -> layer
                }
            }
        }
    }

    fun applyFontGloballyAndToSelection(fontId: String) {
        fontRepository.selectFont(fontId)
        _draftTextStyle.value = _draftTextStyle.value.copy(fontId = fontId)
        val selId = _document.value.selectedLayerId
        val selected = findLayerRecursive(_document.value.layers, selId)
        if (isTextToolCompatible(selected) && selId != null) {
            commitChange { doc ->
                doc.copy(
                    layers = mapLayerRecursive(doc.layers, selId) { target ->
                        mapLeafLayersWithinTarget(target) { layer ->
                            if (layer is TextLayer && !layer.locked) layer.copy(fontId = fontId) else layer
                        }
                    }
                )
            }
        }
        syncPinnedFonts()
        refreshDiagnostics(includeDetails = false)
    }

    fun setEmojiSourceMode(mode: EmojiSourceMode) {
        val appFontId = _document.value.appEmojiFontId
            ?: settings.value.appEmojiFontId
            ?: fontsRecentToOld.value.firstOrNull { it.hasEmojiAndColorGraphics() || it.isEmojiCapableFont() }?.id
        commitChange { doc ->
            doc.copy(
                emojiSourceMode = mode,
                appEmojiFontId = appFontId
            )
        }
        viewModelScope.launch {
            settingsRepository.setEmojiSource(mode, appFontId)
        }
    }

    fun setAppEmojiFont(fontId: String) {
        commitChange { doc ->
            doc.copy(
                emojiSourceMode = EmojiSourceMode.APPLICATION,
                appEmojiFontId = fontId
            )
        }
        viewModelScope.launch {
            settingsRepository.setEmojiSource(EmojiSourceMode.APPLICATION, fontId)
        }
    }

    fun transformLayerTransient(
        layerId: String,
        deltaXNorm: Float,
        deltaYNorm: Float,
        scaleFactor: Float,
        rotationDelta: Float,
        stretchXFactor: Float = 1f,
        stretchYFactor: Float = 1f
    ) {
        val locks = _transformLocks.value
        val effDx = if (locks.positionLocked) 0f else deltaXNorm
        val effDy = if (locks.positionLocked) 0f else deltaYNorm
        val effScaleFactor = if (locks.zoomLocked) 1f else scaleFactor
        val effRotDelta = if (locks.rotationLocked) 0f else rotationDelta
        val effStretchX = if (locks.stretchLocked) 1f else stretchXFactor
        val effStretchY = if (locks.stretchLocked) 1f else stretchYFactor

        if (effDx == 0f && effDy == 0f && effScaleFactor == 1f && effRotDelta == 0f && effStretchX == 1f && effStretchY == 1f) {
            return
        }
        val targetLayer = findLayerRecursive(_document.value.layers, layerId) ?: return
        if (targetLayer.locked) return

        val isTopLevel = _document.value.layers.any { it.id == layerId }
        beginTransformTransaction()

        var updatedLayerOffsetX = targetLayer.offsetXNorm
        var updatedLayerOffsetY = targetLayer.offsetYNorm
        var updatedLayerRot = targetLayer.rotationDeg
        val isMovingPos = effDx != 0f || effDy != 0f
        val isRotating = effRotDelta != 0f

        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, layerId) { layer ->
                if (!layer.locked) {
                    val nextX = layer.offsetXNorm + effDx
                    val nextY = layer.offsetYNorm + effDy
                    val nextRot = if (effRotDelta != 0f) {
                        normalizeAngle180(layer.rotationDeg + effRotDelta)
                    } else {
                        layer.rotationDeg
                    }

                    val safeScale = if (effScaleFactor.isFinite() && effScaleFactor > 0f) {
                        (layer.scale * effScaleFactor).coerceIn(0.002f, 200f)
                    } else {
                        layer.scale.coerceIn(0.002f, 200f)
                    }
                    val rawTransformed = layer.withBaseTransform(
                        offsetXNorm = nextX,
                        offsetYNorm = nextY,
                        scale = safeScale,
                        stretchX = (layer.stretchX * effStretchX).coerceAtLeast(0.15f),
                        stretchY = (layer.stretchY * effStretchY).coerceAtLeast(0.15f),
                        rotationDeg = nextRot
                    ).withEffectToggles(fitSnapshot = null)
                    val transformed = if (isTopLevel) clampLayerOffsetToCanvas(rawTransformed) else rawTransformed
                    updatedLayerOffsetX = transformed.offsetXNorm
                    updatedLayerOffsetY = transformed.offsetYNorm
                    updatedLayerRot = transformed.rotationDeg
                    transformed
                } else layer
            }
        )

        val cardinals = floatArrayOf(0f, 90f, -90f, 180f)
        val rotGuide = if (isRotating) {
            cardinals.firstOrNull { abs(shortestAngleDiffDeg(updatedLayerRot, it)) <= 1.2f }
        } else null

        _snapGuides.value = CanvasSnapGuidesState(
            isTransforming = isMovingPos || isRotating,
            verticalCenterSnapped = isMovingPos && abs(updatedLayerOffsetX) <= 0.008f,
            horizontalCenterSnapped = isMovingPos && abs(updatedLayerOffsetY) <= 0.008f,
            rotationSnappedDeg = rotGuide,
            snappedLayerOffsetXNorm = updatedLayerOffsetX,
            snappedLayerOffsetYNorm = updatedLayerOffsetY
        )
    }

    private fun findAncestorGroupChain(
        layers: List<EditorLayer>,
        targetId: String,
        chain: MutableList<GroupLayer> = mutableListOf()
    ): List<GroupLayer>? {
        for (layer in layers) {
            if (layer.id == targetId) return chain
            if (layer is GroupLayer) {
                chain.add(layer)
                val found = findAncestorGroupChain(layer.children, targetId, chain)
                if (found != null) return found
                chain.removeAt(chain.lastIndex)
            }
        }
        return null
    }

    /**
     * Anchor-based pinch zoom with stable focal-point tracking:
     * Keeps the layer point under [focalRelCanvasXNorm]/[focalRelCanvasYNorm] (relative to canvas center)
     * locked to the fingers' focal point while smoothly applying [scaleFactor] and [panDxNorm]/[panDyNorm],
     * including inside nested expanded groups and across rotated/stretched layers.
     */
    fun transformLayerPinchZoomAnchoredTransient(
        layerId: String,
        scaleFactor: Float,
        focalRelCanvasXNorm: Float,
        focalRelCanvasYNorm: Float,
        panDxNorm: Float = 0f,
        panDyNorm: Float = 0f
    ) {
        val locks = _transformLocks.value
        val effScaleFactor = if (locks.zoomLocked || !scaleFactor.isFinite() || scaleFactor <= 0f) 1f else scaleFactor
        val allowPositionShift = !locks.positionLocked
        val safePanDx = if (allowPositionShift && panDxNorm.isFinite()) panDxNorm else 0f
        val safePanDy = if (allowPositionShift && panDyNorm.isFinite()) panDyNorm else 0f
        if (effScaleFactor == 1f && safePanDx == 0f && safePanDy == 0f) return

        val targetLayer = findLayerRecursive(_document.value.layers, layerId) ?: return
        if (targetLayer.locked) return

        val (vpW, vpH) = _canvasViewportSizePx.value
        val safeW = vpW.coerceAtLeast(1f)
        val safeH = vpH.coerceAtLeast(1f)

        // Map canvas-center-relative focal point and pan delta into the target layer's parent coordinate frame
        var focalPxX = focalRelCanvasXNorm * safeW
        var focalPxY = focalRelCanvasYNorm * safeH
        var panPxX = safePanDx * safeW
        var panPxY = safePanDy * safeH

        val ancestors = findAncestorGroupChain(_document.value.layers, layerId).orEmpty()
        for (parent in ancestors) {
            focalPxX -= parent.offsetXNorm * safeW
            focalPxY -= parent.offsetYNorm * safeH

            val rad = Math.toRadians((-parent.rotationDeg).toDouble())
            val cosR = cos(rad).toFloat()
            val sinR = sin(rad).toFloat()
            val psx = (parent.scale * parent.stretchX).let { if (abs(it) < 1e-4f) 1e-4f else it }
            val psy = (parent.scale * parent.stretchY).let { if (abs(it) < 1e-4f) 1e-4f else it }

            val rfx = (focalPxX * cosR - focalPxY * sinR) / psx
            val rfy = (focalPxX * sinR + focalPxY * cosR) / psy
            focalPxX = if (parent.flipHorizontal) -rfx else rfx
            focalPxY = if (parent.flipVertical) -rfy else rfy

            val rpx = (panPxX * cosR - panPxY * sinR) / psx
            val rpy = (panPxX * sinR + panPxY * cosR) / psy
            panPxX = if (parent.flipHorizontal) -rpx else rpx
            panPxY = if (parent.flipVertical) -rpy else rpy
        }

        val localFocalXNorm = if (focalPxX.isFinite()) focalPxX / safeW else 0f
        val localFocalYNorm = if (focalPxY.isFinite()) focalPxY / safeH else 0f
        val localPanDxNorm = if (panPxX.isFinite()) panPxX / safeW else 0f
        val localPanDyNorm = if (panPxY.isFinite()) panPxY / safeH else 0f

        val isTopLevel = ancestors.isEmpty()
        beginTransformTransaction()

        var updatedLayerOffsetX = targetLayer.offsetXNorm
        var updatedLayerOffsetY = targetLayer.offsetYNorm
        val currentRot = targetLayer.rotationDeg

        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, layerId) { layer ->
                if (layer.locked) {
                    layer
                } else {
                    val prevScale = layer.scale.coerceIn(0.002f, 200f)
                    val nextScale = (prevScale * effScaleFactor).coerceIn(0.002f, 200f)
                    val actualRatio = (nextScale / prevScale).coerceIn(0.01f, 100f)
                    val nextX = if (allowPositionShift) {
                        (layer.offsetXNorm - localFocalXNorm) * actualRatio + localFocalXNorm + localPanDxNorm
                    } else {
                        layer.offsetXNorm
                    }
                    val nextY = if (allowPositionShift) {
                        (layer.offsetYNorm - localFocalYNorm) * actualRatio + localFocalYNorm + localPanDyNorm
                    } else {
                        layer.offsetYNorm
                    }
                    val rawTransformed = layer.withBaseTransform(
                        offsetXNorm = nextX,
                        offsetYNorm = nextY,
                        scale = nextScale
                    ).withEffectToggles(fitSnapshot = null)
                    val transformed = if (isTopLevel) clampLayerOffsetToCanvas(rawTransformed) else rawTransformed
                    updatedLayerOffsetX = transformed.offsetXNorm
                    updatedLayerOffsetY = transformed.offsetYNorm
                    transformed
                }
            }
        )

        _snapGuides.value = CanvasSnapGuidesState(
            isTransforming = allowPositionShift && (localPanDxNorm != 0f || localPanDyNorm != 0f),
            verticalCenterSnapped = false,
            horizontalCenterSnapped = false,
            rotationSnappedDeg = null,
            snappedLayerOffsetXNorm = updatedLayerOffsetX,
            snappedLayerOffsetYNorm = updatedLayerOffsetY
        )
    }

    private fun normalizeAngle180(deg: Float): Float {
        var a = deg % 360f
        if (a >= 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }

    private fun shortestAngleDiffDeg(angle: Float, target: Float): Float {
        return normalizeAngle180(angle - target)
    }

    fun transformLayerAnchoredStretch(
        layerId: String,
        signX: Float,
        signY: Float,
        screenLocalDeltaX: Float,
        screenLocalDeltaY: Float,
        boxWpx: Float,
        boxHpx: Float,
        canvasWpx: Float,
        canvasHpx: Float,
        anchorOffsetLocalX: Float = 0f,
        anchorOffsetLocalY: Float = 0f
    ) {
        if (_transformLocks.value.stretchLocked) return
        val targetLayer = findLayerRecursive(_document.value.layers, layerId) ?: return
        if (targetLayer.locked) return
        val isTopLevel = _document.value.layers.any { it.id == layerId }
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, layerId) { layer ->
                if (layer.locked) return@mapLayerRecursive layer
                val stretched = computeAnchoredStretchTransform(
                    layer = layer,
                    signX = signX,
                    signY = signY,
                    screenLocalDeltaX = screenLocalDeltaX,
                    screenLocalDeltaY = screenLocalDeltaY,
                    boxWpx = boxWpx,
                    boxHpx = boxHpx,
                    canvasWpx = canvasWpx,
                    canvasHpx = canvasHpx,
                    anchorOffsetLocalX = anchorOffsetLocalX,
                    anchorOffsetLocalY = anchorOffsetLocalY
                )
                if (isTopLevel) clampLayerOffsetToCanvas(stretched) else stretched
            }
        )
    }

    fun updateSelectedLayerStretchTransient(stretchX: Float, stretchY: Float) {
        if (_transformLocks.value.stretchLocked) return
        val selId = _document.value.selectedLayerId ?: return
        val target = findLayerRecursive(_document.value.layers, selId) ?: return
        if (target.locked) return
        beginTransformTransaction()
        val nextSx = stretchX.coerceIn(0.15f, 8f)
        val nextSy = stretchY.coerceIn(0.15f, 8f)
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { l ->
                if (l.locked) l else l.withBaseTransform(stretchX = nextSx, stretchY = nextSy)
            }
        )
    }

    fun resetSelectedLayerStretch() {
        if (_transformLocks.value.stretchLocked) return
        val selId = _document.value.selectedLayerId ?: return
        val target = findLayerRecursive(_document.value.layers, selId) ?: return
        if (target.locked) return
        endTransformTransaction()
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { l ->
                    if (l.locked) l else l.withBaseTransform(stretchX = 1f, stretchY = 1f)
                }
            )
        }
    }

    fun updateSelectedTextWrapWidthTransient(
        layerId: String,
        signX: Float,
        screenLocalDeltaX: Float,
        boxWpx: Float,
        canvasWpx: Float,
        canvasHpx: Float
    ) {
        val targetLayer = findLayerRecursive(_document.value.layers, layerId) as? TextLayer ?: return
        if (targetLayer.locked) return
        val safeCanvasW = canvasWpx.coerceAtLeast(1f)
        val safeCanvasH = canvasHpx.coerceAtLeast(1f)
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val effPx = targetLayer.fontSizeSp * density
        val maxBoxW = (safeCanvasW * 0.92f).coerceAtLeast(64f)
        val doc = _document.value
        val minWrapPx = fontRenderEngine.measureMinCharWidthPx(targetLayer, effPx)
        val unwrappedAdvanceW = fontRenderEngine.measureUnwrappedWidthPx(
            layer = targetLayer,
            effectiveFontSizePx = effPx,
            maxWidthPx = maxBoxW,
            emojiSourceMode = doc.emojiSourceMode,
            appEmojiFontId = doc.appEmojiFontId
        )
        val maxWrapPx = maxOf(unwrappedAdvanceW, minWrapPx).coerceAtMost(maxBoxW)
        val minWrapNorm = (minWrapPx / safeCanvasW).coerceIn(0.01f, 0.5f)
        val maxWrapNorm = (maxWrapPx / safeCanvasW).coerceIn(minWrapNorm, 0.92f)

        val isCenteredReflow = signX == 0f
        val scaleXEff = (targetLayer.scale * targetLayer.stretchX).coerceAtLeast(0.05f)
        val rawCurrentWrapPx = targetLayer.wrapWidthNorm?.let { it * safeCanvasW } ?: maxWrapPx
        val currentWrapWpx = rawCurrentWrapPx.coerceIn(minWrapPx, maxWrapPx)
        val deltaBoxPx = if (isCenteredReflow) {
            (screenLocalDeltaX / scaleXEff) * 2f
        } else {
            (screenLocalDeltaX / scaleXEff) * signX
        }
        val nextWrapPx = (currentWrapWpx + deltaBoxPx).coerceIn(minWrapPx, maxWrapPx)
        val nextWrapNorm: Float? = if (nextWrapPx >= maxWrapPx - 0.5f && deltaBoxPx >= 0f) {
            null
        } else {
            (nextWrapPx / safeCanvasW).coerceIn(minWrapNorm, maxWrapNorm)
        }

        val dxCanvasPx: Float
        val dyCanvasPx: Float
        if (isCenteredReflow) {
            dxCanvasPx = 0f
            dyCanvasPx = 0f
        } else {
            val newExactWrapPx = nextWrapNorm?.let { (it * safeCanvasW).coerceIn(minWrapPx, maxBoxW) }
            val newBounds = fontRenderEngine.measureTextLayerBounds(
                layer = targetLayer,
                effectiveFontSizePx = effPx,
                maxWidthPx = maxBoxW,
                emojiSourceMode = doc.emojiSourceMode,
                appEmojiFontId = doc.appEmojiFontId,
                exactWrapWidthPx = newExactWrapPx
            )
            val oldVisualW = boxWpx.coerceAtLeast(minWrapPx)
            val newVisualW = newBounds.widthPx.coerceAtLeast(minWrapPx)
            val actualDeltaDispW = (newVisualW - oldVisualW) * scaleXEff
            val shiftLocalX = signX * (actualDeltaDispW * 0.5f)
            val rad = Math.toRadians(targetLayer.rotationDeg.toDouble())
            dxCanvasPx = (shiftLocalX * cos(rad)).toFloat()
            dyCanvasPx = (shiftLocalX * sin(rad)).toFloat()
        }
        val isTopLevel = _document.value.layers.any { it.id == layerId }
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, layerId) { layer ->
                if (layer is TextLayer && !layer.locked) {
                    val updated = layer.withTextWrapWidth(nextWrapNorm).withBaseTransform(
                        offsetXNorm = layer.offsetXNorm + dxCanvasPx / safeCanvasW,
                        offsetYNorm = layer.offsetYNorm + dyCanvasPx / safeCanvasH
                    )
                    if (isTopLevel) clampLayerOffsetToCanvas(updated) else updated
                } else layer
            }
        )
    }

    fun updateTextLetterSpacingTransient(layerId: String, deltaEm: Float) {
        val targetLayer = findLayerRecursive(_document.value.layers, layerId) as? TextLayer ?: return
        if (targetLayer.locked) return
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, layerId) { layer ->
                if (layer is TextLayer && !layer.locked) {
                    layer.copy(
                        letterSpacing = (layer.letterSpacing + deltaEm).coerceAtLeast(-0.08f),
                        spacingEnabled = true
                    )
                } else layer
            }
        )
    }

    fun setSelectedLayerBlendMode(mode: LayerBlendMode) {
        val selId = _document.value.selectedLayerId ?: return
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layer ->
                    layer.withFilterStyle(blendMode = mode)
                }
            )
        }
    }

    fun updateSelectedLayerEffectStyle(
        transform: (LayerEffectStyle) -> LayerEffectStyle,
        transient: Boolean = false
    ) {
        val selId = _document.value.selectedLayerId ?: return
        if (transient) {
            beginTransformTransaction()
            _document.value = _document.value.copy(
                layers = mapLayerRecursive(_document.value.layers, selId) { target ->
                    mapLeafLayersWithinTarget(target) { layer ->
                        layer.withFilterStyle(effectStyle = transform(layer.effectStyle))
                    }
                }
            )
        } else {
            commitChange { doc ->
                doc.copy(
                    layers = mapLayerRecursive(doc.layers, selId) { target ->
                        mapLeafLayersWithinTarget(target) { layer ->
                            layer.withFilterStyle(effectStyle = transform(layer.effectStyle))
                        }
                    }
                )
            }
        }
    }

    private fun canonicalOutlineMode(mode: LayerAccentMode): LayerAccentMode = when (mode) {
        LayerAccentMode.REVERSE_OUTLINE -> LayerAccentMode.OUTLINE
        LayerAccentMode.REVERSE_BACKGROUND -> LayerAccentMode.BACKGROUND
        else -> mode
    }

    fun openOutlineEffectDetail(
        layerId: String,
        mode: LayerAccentMode,
        initializeDefaults: (LayerAccentStyle, LayerAccentMode) -> LayerAccentStyle
    ) {
        val currentLayer = findLayerRecursive(_document.value.layers, layerId) ?: return
        val canon = canonicalOutlineMode(mode)
        if (canon == LayerAccentMode.NONE) return
        val baseAccent = _outlineDraftAccents.value[layerId] ?: representativeAccentStyle(currentLayer)
        val isFirstOutlineOpen = canon == LayerAccentMode.OUTLINE && canon !in baseAccent.configuredEffects
        var nextDraft = baseAccent.openEffectTab(canon) { initBase ->
            initializeDefaults(initBase, canon)
        }
        if (canon == LayerAccentMode.OUTLINE) {
            if (nextDraft.outlineWidth <= 0.05f) {
                nextDraft = nextDraft.copy(outlineWidth = 6f)
            }
            val repText = representativeTextLayer(currentLayer)
            if (isFirstOutlineOpen &&
                repText != null &&
                (repText.colorArgb and 0xFFFFFFL) == 0L &&
                (nextDraft.accentColorArgb and 0xFFFFFFL) == 0L
            ) {
                nextDraft = nextDraft.copy(accentColorArgb = 0xFFFFFFFFL)
            }
        }
        _outlineDraftAccents.value = _outlineDraftAccents.value + (layerId to nextDraft)
        _activeOutlineDetailMode.value = canon
    }

    fun closeOutlineEffectDetail() {
        _activeOutlineDetailMode.value = null
    }

    fun toggleOutlineEffectOpacity(layerId: String, mode: LayerAccentMode) {
        val currentLayer = findLayerRecursive(_document.value.layers, layerId) ?: return
        val canon = canonicalOutlineMode(mode)
        if (canon == LayerAccentMode.NONE) return
        val currentAccent = representativeAccentStyle(currentLayer)
        val baseDraft = _outlineDraftAccents.value[layerId] ?: currentAccent
        val nextEnabled = !baseDraft.isEffectActive(canon)
        var updatedDraft = baseDraft.withEffectEnabled(canon, nextEnabled).copy(mode = canon)
        if (nextEnabled && canon == LayerAccentMode.OUTLINE && updatedDraft.outlineWidth <= 0.05f) {
            updatedDraft = updatedDraft.copy(outlineWidth = 6f)
        }
        _outlineDraftAccents.value = _outlineDraftAccents.value + (layerId to updatedDraft)
        if (!nextEnabled && currentAccent.isEffectActive(canon)) {
            commitChange { doc ->
                doc.copy(
                    layers = mapLayerRecursive(doc.layers, layerId) { target ->
                        mapLeafLayersWithinTarget(target) { layer ->
                            layer.withFilterStyle(
                                effectStyle = layer.effectStyle.copy(
                                    accent = layer.effectStyle.accent.withEffectEnabled(canon, false)
                                )
                            )
                        }
                    }
                )
            }
        }
    }

    fun applyOutlineDraftEffect(layerId: String, mode: LayerAccentMode) {
        val currentLayer = findLayerRecursive(_document.value.layers, layerId) ?: return
        val canon = canonicalOutlineMode(mode)
        val draft = _outlineDraftAccents.value[layerId] ?: representativeAccentStyle(currentLayer)
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, layerId) { target ->
                    mapLeafLayersWithinTarget(target) { layer ->
                        layer.withFilterStyle(
                            effectStyle = layer.effectStyle.copy(
                                accent = layer.effectStyle.accent.overlayEffectFrom(draft, canon)
                            )
                        )
                    }
                }
            )
        }
        _outlineDraftAccents.value = _outlineDraftAccents.value + (layerId to draft)
        _activeOutlineDetailMode.value = null
    }

    fun updateOutlineDraft(
        layerId: String,
        transform: (LayerAccentStyle) -> LayerAccentStyle
    ) {
        val currentLayer = findLayerRecursive(_document.value.layers, layerId) ?: return
        val baseAccent = _outlineDraftAccents.value[layerId] ?: representativeAccentStyle(currentLayer)
        val nextAccent = transform(baseAccent)
        _outlineDraftAccents.value = _outlineDraftAccents.value + (layerId to nextAccent)
    }

    fun commitOutlineDraft(
        layerId: String,
        overrideAccent: LayerAccentStyle? = null
    ) {
        val draft = overrideAccent ?: _outlineDraftAccents.value[layerId] ?: return
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, layerId) { target ->
                    mapLeafLayersWithinTarget(target) { layer ->
                        layer.withFilterStyle(effectStyle = layer.effectStyle.copy(accent = draft))
                    }
                }
            )
        }
        _outlineDraftAccents.value = _outlineDraftAccents.value + (layerId to draft)
        _activeOutlineDetailMode.value = null
    }

    fun setSelectedLayerFillColor(colorArgb: Long?, transient: Boolean = false) {
        val selId = _document.value.selectedLayerId ?: return
        if (transient) {
            beginTransformTransaction()
            _document.value = _document.value.copy(
                layers = mapLayerRecursive(_document.value.layers, selId) { target ->
                    mapLeafLayersWithinTarget(target) { layer ->
                        layer.withFilterStyle(fillStyle = layer.fillStyle.copy(fillColorArgb = colorArgb))
                    }
                }
            )
        } else {
            commitChange { doc ->
                doc.copy(
                    layers = mapLayerRecursive(doc.layers, selId) { target ->
                        mapLeafLayersWithinTarget(target) { layer ->
                            layer.withFilterStyle(fillStyle = layer.fillStyle.copy(fillColorArgb = colorArgb))
                        }
                    }
                )
            }
        }
    }

    fun setEditingFillMedia(editing: Boolean) {
        val selId = _document.value.selectedLayerId
        val selected = findLayerRecursive(_document.value.layers, selId)
        _isEditingFillMedia.value = editing &&
            selected != null &&
            !isLayerOrAncestorLocked(_document.value.layers, selected.id) &&
            hasActiveTextureRecursive(selected)
    }

    fun applyFillMediaFromUri(uri: Uri) {
        val selId = _document.value.selectedLayerId ?: return
        val doc = _document.value
        viewModelScope.launch {
            val meta = mediaManager.importImage(
                sourceUri = uri,
                projectId = doc.id,
                keepLocalCopy = true
            )
            val bmp = mediaManager.decodeRgba8888Bitmap(meta.uriString, maxDimension = null)
            if (bmp != null) {
                val nextMap = _imageBitmaps.value.toMutableMap()
                nextMap[meta.uriString] = bmp
                _imageBitmaps.value = nextMap
            }
            commitChange { current ->
                current.copy(
                    layers = mapLayerRecursive(current.layers, selId) { target ->
                        mapLeafLayersWithinTarget(target) { layer ->
                            layer.withFilterStyle(
                                fillStyle = layer.fillStyle.copy(
                                    fillMediaUri = meta.uriString,
                                    fillMediaOffsetX = 0f,
                                    fillMediaOffsetY = 0f,
                                    fillMediaScale = 1f,
                                    fillMediaRotationDeg = 0f,
                                    fillMediaEnabled = true,
                                    fillMediaOpacity = 1f
                                )
                            )
                        }
                    }
                )
            }
            val selected = findLayerRecursive(_document.value.layers, selId)
            _isEditingFillMedia.value = selected != null && !isLayerOrAncestorLocked(_document.value.layers, selId)
        }
    }

    fun clearSelectedLayerFillMedia() {
        val selId = _document.value.selectedLayerId ?: return
        _isEditingFillMedia.value = false
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { target ->
                    mapLeafLayersWithinTarget(target) { layer ->
                        layer.withFilterStyle(
                            fillStyle = layer.fillStyle.copy(
                                fillMediaUri = null,
                                fillMediaOffsetX = 0f,
                                fillMediaOffsetY = 0f,
                                fillMediaScale = 1f,
                                fillMediaRotationDeg = 0f,
                                fillMediaEnabled = true,
                                fillMediaOpacity = 1f
                            )
                        )
                    }
                }
            )
        }
    }

    fun updateSelectedLayerFillStyleTransient(transform: (LayerFillStyle) -> LayerFillStyle) {
        val selId = _document.value.selectedLayerId ?: return
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { target ->
                mapLeafLayersWithinTarget(target) { layer ->
                    layer.withFilterStyle(fillStyle = transform(layer.fillStyle))
                }
            }
        )
    }

    fun toggleSelectedLayerTextureEnabled() {
        val selId = _document.value.selectedLayerId ?: return
        val target = findLayerRecursive(_document.value.layers, selId) ?: return
        val repFill = representativeFillStyle(target)
        if (repFill.fillMediaUri.isNullOrBlank()) return
        val nextEnabled = !repFill.fillMediaEnabled
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layerTarget ->
                    mapLeafLayersWithinTarget(layerTarget) { layer ->
                        layer.withFilterStyle(fillStyle = layer.fillStyle.copy(fillMediaEnabled = nextEnabled))
                    }
                }
            )
        }
        _isEditingFillMedia.value = nextEnabled && !isLayerOrAncestorLocked(_document.value.layers, selId)
    }

    fun resetSelectedLayerTextureTransform() {
        val selId = _document.value.selectedLayerId ?: return
        endTransformTransaction()
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { target ->
                    mapLeafLayersWithinTarget(target) { layer ->
                        layer.withFilterStyle(
                            fillStyle = layer.fillStyle.copy(
                                fillMediaOffsetX = 0f,
                                fillMediaOffsetY = 0f,
                                fillMediaScale = 1f,
                                fillMediaRotationDeg = 0f,
                                fillMediaOpacity = 1f,
                                fillMediaEnabled = true
                            )
                        )
                    }
                }
            )
        }
    }

    fun openTextureEditorForLayer(layerId: String) {
        endTransformTransaction()
        if (_isInlineTextEditing.value) {
            _isInlineTextEditing.value = false
        }
        _isMultiSelectMode.value = false
        selectLayer(layerId)
        _activeToolDrawer.value = ToolDrawerTab.TEXTURE
        val target = findLayerRecursive(_document.value.layers, layerId)
        _isEditingFillMedia.value = target != null &&
            !isLayerOrAncestorLocked(_document.value.layers, layerId) &&
            hasActiveTextureRecursive(target)
    }

    fun toggleTextureEnabledForLayer(layerId: String) {
        val target = findLayerRecursive(_document.value.layers, layerId) ?: return
        val repFill = representativeFillStyle(target)
        if (repFill.fillMediaUri.isNullOrBlank()) return
        val nextEnabled = !repFill.fillMediaEnabled
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, layerId) { layerTarget ->
                    mapLeafLayersWithinTarget(layerTarget) { layer ->
                        layer.withFilterStyle(fillStyle = layer.fillStyle.copy(fillMediaEnabled = nextEnabled))
                    }
                }
            )
        }
        if (_document.value.selectedLayerId == layerId) {
            _isEditingFillMedia.value = nextEnabled &&
                _activeToolDrawer.value == ToolDrawerTab.TEXTURE &&
                !isLayerOrAncestorLocked(_document.value.layers, layerId)
        }
    }

    fun clearTextureForLayer(layerId: String) {
        if (_document.value.selectedLayerId == layerId) {
            _isEditingFillMedia.value = false
        }
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, layerId) { target ->
                    mapLeafLayersWithinTarget(target) { layer ->
                        layer.withFilterStyle(
                            fillStyle = layer.fillStyle.copy(
                                fillMediaUri = null,
                                fillMediaOffsetX = 0f,
                                fillMediaOffsetY = 0f,
                                fillMediaScale = 1f,
                                fillMediaRotationDeg = 0f,
                                fillMediaEnabled = true,
                                fillMediaOpacity = 1f
                            )
                        )
                    }
                }
            )
        }
    }

    fun transformSelectedLayerFillMediaTransient(
        dxRatio: Float,
        dyRatio: Float,
        scaleFactor: Float,
        rotDeltaDeg: Float,
        focalRelLayerXRatio: Float = 0f,
        focalRelLayerYRatio: Float = 0f
    ) {
        val selId = _document.value.selectedLayerId ?: return
        val locks = _transformLocks.value
        val effDx = if (locks.positionLocked) 0f else dxRatio
        val effDy = if (locks.positionLocked) 0f else dyRatio
        val effScale = if (locks.zoomLocked || !scaleFactor.isFinite() || scaleFactor <= 0f) 1f else scaleFactor
        val effRot = if (locks.rotationLocked) 0f else rotDeltaDeg
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { target ->
                mapLeafLayersWithinTarget(target) { layer ->
                    val f = layer.fillStyle
                    if (!f.hasActiveTexture()) layer
                    else {
                        val prevScale = f.fillMediaScale.coerceIn(0.2f, 8f)
                        val nextScale = (prevScale * effScale).coerceIn(0.2f, 8f)
                        val actualRatio = nextScale / prevScale
                        val nextOffX = if (!locks.positionLocked) {
                            (f.fillMediaOffsetX - focalRelLayerXRatio) * actualRatio + focalRelLayerXRatio + effDx
                        } else f.fillMediaOffsetX
                        val nextOffY = if (!locks.positionLocked) {
                            (f.fillMediaOffsetY - focalRelLayerYRatio) * actualRatio + focalRelLayerYRatio + effDy
                        } else f.fillMediaOffsetY
                        layer.withFilterStyle(
                            fillStyle = f.copy(
                                fillMediaOffsetX = nextOffX.coerceIn(-1.5f, 1.5f),
                                fillMediaOffsetY = nextOffY.coerceIn(-1.5f, 1.5f),
                                fillMediaScale = nextScale,
                                fillMediaRotationDeg = (f.fillMediaRotationDeg + effRot) % 360f
                            )
                        )
                    }
                }
            }
        )
    }

    fun updateSelectedLayer3DTransient(transform: (Layer3DTransform) -> Layer3DTransform) {
        val selId = _document.value.selectedLayerId ?: return
        val existing = findLayerRecursive(_document.value.layers, selId) ?: return
        if (existing.locked) return
        val isTopLevel = _document.value.layers.any { it.id == selId }
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { layer ->
                if (layer.locked) layer else {
                    val updated = layer.withExtraTransforms(transform3D = transform(layer.transform3D))
                    if (isTopLevel) clampLayerOffsetToCanvas(updated) else updated
                }
            }
        )
    }

    fun moveSelectedLayerXYTransient(deltaXNorm: Float, deltaYNorm: Float) {
        val selId = _document.value.selectedLayerId ?: return
        val existing = findLayerRecursive(_document.value.layers, selId) ?: return
        if (existing.locked) return
        val isTopLevel = _document.value.layers.any { it.id == selId }
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { layer ->
                if (layer.locked) layer else {
                    val moved = layer.withBaseTransform(
                        offsetXNorm = layer.offsetXNorm + deltaXNorm,
                        offsetYNorm = layer.offsetYNorm + deltaYNorm
                    )
                    if (isTopLevel) clampLayerOffsetToCanvas(moved) else moved
                }
            }
        )
    }

    fun scaleSelectedLayer3DTransient(
        scaleFactor: Float? = null,
        stretchXFactor: Float? = null,
        stretchYFactor: Float? = null
    ) {
        val selId = _document.value.selectedLayerId ?: return
        val existing = findLayerRecursive(_document.value.layers, selId) ?: return
        if (existing.locked) return
        val isTopLevel = _document.value.layers.any { it.id == selId }
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { layer ->
                if (layer.locked) layer else {
                    val updated = layer.withBaseTransform(
                        scale = if (scaleFactor != null) (layer.scale * scaleFactor).coerceIn(0.002f, 200f) else layer.scale,
                        stretchX = if (stretchXFactor != null) (layer.stretchX * stretchXFactor).coerceIn(0.15f, 8f) else layer.stretchX,
                        stretchY = if (stretchYFactor != null) (layer.stretchY * stretchYFactor).coerceIn(0.15f, 8f) else layer.stretchY
                    )
                    if (isTopLevel) clampLayerOffsetToCanvas(updated) else updated
                }
            }
        )
    }

    fun resetSelectedLayer3DMode(modeIndex: Int) {
        val selId = _document.value.selectedLayerId ?: return
        val isTopLevel = _document.value.layers.any { it.id == selId }
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layer ->
                    if (layer.locked) return@mapLayerRecursive layer
                    val reset = when (modeIndex) {
                        0 -> layer.withBaseTransform(offsetXNorm = 0f, offsetYNorm = 0f)
                            .withExtraTransforms(transform3D = layer.transform3D.copy(positionZ = 0f))
                        1 -> layer.withBaseTransform(rotationDeg = 0f)
                            .withExtraTransforms(transform3D = layer.transform3D.copy(rotationXDeg = 0f, rotationYDeg = 0f))
                        2 -> layer.withBaseTransform(scale = 1f, stretchX = 1f, stretchY = 1f)
                        3 -> layer.withExtraTransforms(transform3D = layer.transform3D.copy(skewXDeg = 0f, skewYDeg = 0f))
                        else -> layer
                    }
                    if (isTopLevel) clampLayerOffsetToCanvas(reset) else reset
                }
            )
        }
    }

    fun centerSelectedLayer() {
        val selId = _document.value.selectedLayerId ?: return
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layer ->
                    if (layer.locked) layer else layer.withBaseTransform(offsetXNorm = 0f, offsetYNorm = 0f)
                }
            )
        }
    }

    private fun computeLayerRotatedLocalBounds(
        target: EditorLayer,
        canvasWpx: Float,
        canvasHpx: Float,
        density: Float
    ): RectF {
        val safeW = canvasWpx.coerceAtLeast(1f)
        val safeH = canvasHpx.coerceAtLeast(1f)

        val baseUnitPx = minOf(safeW, safeH)
        var contentNorm = RectF(0f, 0f, 1f, 1f)
        val (boxWpx, boxHpx) = when (target) {
            is ImageLayer -> {
                val bmp = _imageBitmaps.value[target.uriString]
                val cropNorm = target.crop.normalized()
                if (bmp != null) {
                    contentNorm = LayerEffectsHelper.computeTightOpaqueBoundsNorm(bmp, cropNorm, target.cropShape)
                }
                val rawW = bmp?.width ?: target.originalWidth.coerceAtLeast(1)
                val rawH = bmp?.height ?: target.originalHeight.coerceAtLeast(1)
                val srcW = ((cropNorm.right - cropNorm.left) * rawW).roundToInt().coerceAtLeast(1)
                val srcH = ((cropNorm.bottom - cropNorm.top) * rawH).roundToInt().coerceAtLeast(1)
                val imgRatio = srcW.toFloat() / srcH.toFloat()
                val bw = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
                val bh = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f
                bw.coerceAtLeast(24f) to bh.coerceAtLeast(24f)
            }
            is TextLayer -> {
                val doc = _document.value
                val effPx = target.fontSizeSp * density.coerceAtLeast(1f)
                val maxBoxW = (safeW * 0.92f).coerceAtLeast(64f)
                val exactWrapPx = target.wrapWidthNorm?.let { (it * safeW).coerceIn(24f, maxBoxW) }
                val measured = fontRenderEngine.measureTextLayerBounds(
                    layer = target,
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    exactWrapWidthPx = exactWrapPx
                )
                val bw = measured.widthPx.coerceAtLeast(4f)
                val bh = measured.heightPx.coerceAtLeast(4f)
                val tight = fontRenderEngine.measureTightTextBounds(
                    layer = target,
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    exactWrapWidthPx = exactWrapPx
                )
                val insetX = ((bw - tight.widthPx.coerceAtMost(bw)) * 0.5f / bw).coerceIn(0f, 0.49f)
                val insetY = ((bh - tight.heightPx.coerceAtMost(bh)) * 0.5f / bh).coerceIn(0f, 0.49f)
                contentNorm = RectF(insetX, insetY, 1f - insetX, 1f - insetY)
                bw to bh
            }
            is GroupLayer -> {
                val requiresOffscreen = !target.transform3D.isIdentity() ||
                    !target.effectiveLiveCrop.isFull() ||
                    target.blendMode != LayerBlendMode.NORMAL ||
                    target.fillStyle.hasFill() ||
                    target.effectStyle.hasEffects()
                if (!requiresOffscreen && target.children.any { it.visible }) {
                    var uL = Float.POSITIVE_INFINITY
                    var uT = Float.POSITIVE_INFINITY
                    var uR = Float.NEGATIVE_INFINITY
                    var uB = Float.NEGATIVE_INFINITY
                    for (child in target.children) {
                        if (!child.visible) continue
                        val cb = computeLayerRotatedLocalBounds(child, safeW, safeH, density)
                        val cx = child.offsetXNorm * safeW
                        val cy = child.offsetYNorm * safeH
                        uL = minOf(uL, cx + cb.left)
                        uT = minOf(uT, cy + cb.top)
                        uR = maxOf(uR, cx + cb.right)
                        uB = maxOf(uB, cy + cb.bottom)
                    }
                    if (uL.isFinite() && uR > uL && uT.isFinite() && uB > uT) {
                        val sx = target.scale * target.stretchX * if (target.flipHorizontal) -1f else 1f
                        val sy = target.scale * target.stretchY * if (target.flipVertical) -1f else 1f
                        val rad = Math.toRadians(target.rotationDeg.toDouble())
                        val cosR = cos(rad).toFloat()
                        val sinR = sin(rad).toFloat()
                        val corners = floatArrayOf(uL, uT, uR, uT, uR, uB, uL, uB)
                        var minRx = Float.POSITIVE_INFINITY
                        var maxRx = Float.NEGATIVE_INFINITY
                        var minRy = Float.POSITIVE_INFINITY
                        var maxRy = Float.NEGATIVE_INFINITY
                        for (i in 0 until 4) {
                            val lx = corners[i * 2] * sx
                            val ly = corners[i * 2 + 1] * sy
                            val rx = lx * cosR - ly * sinR
                            val ry = lx * sinR + ly * cosR
                            if (rx < minRx) minRx = rx
                            if (rx > maxRx) maxRx = rx
                            if (ry < minRy) minRy = ry
                            if (ry > maxRy) maxRy = ry
                        }
                        return RectF(minRx, minRy, maxRx, maxRy)
                    }
                }
                val doc = _document.value
                val gm = LayerEffectsHelper.computeGroupBoxMetrics(
                    group = target,
                    canvasWpx = safeW,
                    canvasHpx = safeH,
                    baseUnitPx = baseUnitPx,
                    density = density.coerceAtLeast(1f),
                    fontRenderEngine = fontRenderEngine,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    imageSizeProvider = { img ->
                        val b = _imageBitmaps.value[img.uriString]
                        (b?.width ?: img.originalWidth.coerceAtLeast(1)) to (b?.height ?: img.originalHeight.coerceAtLeast(1))
                    },
                    imageOpaqueNormProvider = { img ->
                        _imageBitmaps.value[img.uriString]?.let { b ->
                            LayerEffectsHelper.computeTightOpaqueBoundsNorm(b, img.crop.normalized(), img.cropShape)
                        }
                    }
                )
                contentNorm = gm.contentNorm
                gm.boxW to gm.boxH
            }
        }

        val lc = target.liveCrop.normalized()
        val baseL: Float
        val baseT: Float
        val baseR: Float
        val baseB: Float
        if (target.liveCrop.isFull()) {
            baseL = contentNorm.left
            baseT = contentNorm.top
            baseR = contentNorm.right
            baseB = contentNorm.bottom
        } else {
            val l = maxOf(contentNorm.left, lc.left)
            val t = maxOf(contentNorm.top, lc.top)
            val r = minOf(contentNorm.right, lc.right)
            val b = minOf(contentNorm.bottom, lc.bottom)
            if (r > l + 0.02f && b > t + 0.02f) {
                baseL = l; baseT = t; baseR = r; baseB = b
            } else {
                baseL = contentNorm.left; baseT = contentNorm.top; baseR = contentNorm.right; baseB = contentNorm.bottom
            }
        }
        val effNormL = if (target.flipHorizontal) (1f - baseR).coerceIn(0f, 1f) else baseL
        val effNormR = if (target.flipHorizontal) (1f - baseL).coerceIn(0f, 1f) else baseR
        val effNormT = if (target.flipVertical) (1f - baseB).coerceIn(0f, 1f) else baseT
        val effNormB = if (target.flipVertical) (1f - baseT).coerceIn(0f, 1f) else baseB
        val quadPts = LayerTransformMatrix.mapQuadForRect(
            left = effNormL * boxWpx,
            top = effNormT * boxHpx,
            right = effNormR * boxWpx,
            bottom = effNormB * boxHpx,
            boxW = boxWpx,
            boxH = boxHpx,
            transform3D = target.transform3D
        )

        val sx = target.scale * target.stretchX
        val sy = target.scale * target.stretchY
        val rad = Math.toRadians(target.rotationDeg.toDouble())
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()

        var minRx = Float.POSITIVE_INFINITY
        var maxRx = Float.NEGATIVE_INFINITY
        var minRy = Float.POSITIVE_INFINITY
        var maxRy = Float.NEGATIVE_INFINITY
        for (i in 0 until 4) {
            val lx = (quadPts[i * 2] - boxWpx * 0.5f) * sx
            val ly = (quadPts[i * 2 + 1] - boxHpx * 0.5f) * sy
            val rx = lx * cosR - ly * sinR
            val ry = lx * sinR + ly * cosR
            if (rx < minRx) minRx = rx
            if (rx > maxRx) maxRx = rx
            if (ry < minRy) minRy = ry
            if (ry > maxRy) maxRy = ry
        }
        return RectF(minRx, minRy, maxRx, maxRy)
    }

    private fun clampLayerOffsetToCanvas(layer: EditorLayer): EditorLayer {
        val (vpW, vpH) = _canvasViewportSizePx.value
        val safeW = vpW.coerceAtLeast(1f)
        val safeH = vpH.coerceAtLeast(1f)
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val bounds = computeLayerRotatedLocalBounds(layer, safeW, safeH, density)
        if (!bounds.left.isFinite() || !bounds.right.isFinite() || !bounds.top.isFinite() || !bounds.bottom.isFinite()) {
            return layer
        }
        val leftFlushX = (-safeW * 0.5f - bounds.left) / safeW
        val rightFlushX = (safeW * 0.5f - bounds.right) / safeW
        val lowX = minOf(leftFlushX, rightFlushX)
        val highX = maxOf(leftFlushX, rightFlushX)
        val clampedX = layer.offsetXNorm.coerceIn(lowX, highX)

        val topFlushY = (-safeH * 0.5f - bounds.top) / safeH
        val bottomFlushY = (safeH * 0.5f - bounds.bottom) / safeH
        val lowY = minOf(topFlushY, bottomFlushY)
        val highY = maxOf(topFlushY, bottomFlushY)
        val clampedY = layer.offsetYNorm.coerceIn(lowY, highY)

        return if (clampedX != layer.offsetXNorm || clampedY != layer.offsetYNorm) {
            layer.withBaseTransform(offsetXNorm = clampedX, offsetYNorm = clampedY)
        } else {
            layer
        }
    }

    fun alignSelectedLayerToCanvas(
        action: CanvasAlignAction,
        canvasWpx: Float,
        canvasHpx: Float,
        density: Float
    ) {
        val selId = _document.value.selectedLayerId ?: return
        val target = findLayerRecursive(_document.value.layers, selId) ?: return
        if (target.locked) return

        val safeW = canvasWpx.coerceAtLeast(1f)
        val safeH = canvasHpx.coerceAtLeast(1f)
        val bounds = computeLayerRotatedLocalBounds(target, safeW, safeH, density)
        val minRx = bounds.left
        val maxRx = bounds.right
        val minRy = bounds.top
        val maxRy = bounds.bottom

        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layer ->
                    if (layer.locked) {
                        layer
                    } else {
                        when (action) {
                            CanvasAlignAction.LEFT -> layer.withBaseTransform(
                                offsetXNorm = (-safeW * 0.5f - minRx) / safeW
                            )
                            CanvasAlignAction.RIGHT -> layer.withBaseTransform(
                                offsetXNorm = (safeW * 0.5f - maxRx) / safeW
                            )
                            CanvasAlignAction.TOP -> layer.withBaseTransform(
                                offsetYNorm = (-safeH * 0.5f - minRy) / safeH
                            )
                            CanvasAlignAction.BOTTOM -> layer.withBaseTransform(
                                offsetYNorm = (safeH * 0.5f - maxRy) / safeH
                            )
                            CanvasAlignAction.CENTER_X -> layer.withBaseTransform(
                                offsetXNorm = (-(minRx + maxRx) * 0.5f) / safeW
                            )
                            CanvasAlignAction.CENTER_Y -> layer.withBaseTransform(
                                offsetYNorm = (-(minRy + maxRy) * 0.5f) / safeH
                            )
                        }
                    }
                }
            )
        }
    }

    fun fitSelectedLayerToCanvas(
        fill: Boolean,
        canvasWpx: Float,
        canvasHpx: Float,
        density: Float
    ) {
        val selId = _document.value.selectedLayerId ?: return
        val target = findLayerRecursive(_document.value.layers, selId) ?: return
        if (target.locked) return

        val modeKey = if (fill) "FILL" else "FIT"
        val existingSnap = target.fitSnapshot
        if (existingSnap != null && existingSnap.mode == modeKey) {
            commitChange { doc ->
                doc.copy(
                    layers = mapLayerRecursive(doc.layers, selId) { layer ->
                        if (layer.locked) layer
                        else layer.withBaseTransform(
                            scale = existingSnap.prevScale,
                            offsetXNorm = existingSnap.prevOffsetXNorm,
                            offsetYNorm = existingSnap.prevOffsetYNorm
                        ).withEffectToggles(fitSnapshot = null)
                    }
                )
            }
            return
        }

        val safeW = canvasWpx.coerceAtLeast(1f)
        val safeH = canvasHpx.coerceAtLeast(1f)
        val baseUnitPx = minOf(safeW, safeH)
        var contentNorm = RectF(0f, 0f, 1f, 1f)
        val (boxWpx, boxHpx) = when (target) {
            is ImageLayer -> {
                val bmp = _imageBitmaps.value[target.uriString]
                val cropNorm = target.crop.normalized()
                if (bmp != null) {
                    contentNorm = LayerEffectsHelper.computeTightOpaqueBoundsNorm(bmp, cropNorm, target.cropShape)
                }
                val rawW = bmp?.width ?: target.originalWidth.coerceAtLeast(1)
                val rawH = bmp?.height ?: target.originalHeight.coerceAtLeast(1)
                val srcW = ((cropNorm.right - cropNorm.left) * rawW).roundToInt().coerceAtLeast(1)
                val srcH = ((cropNorm.bottom - cropNorm.top) * rawH).roundToInt().coerceAtLeast(1)
                val imgRatio = srcW.toFloat() / srcH.toFloat()
                val bw = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
                val bh = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f
                bw.coerceAtLeast(24f) to bh.coerceAtLeast(24f)
            }
            is TextLayer -> {
                val doc = _document.value
                val effPx = target.fontSizeSp * density.coerceAtLeast(1f)
                val maxBoxW = (safeW * 0.92f).coerceAtLeast(64f)
                val exactWrapPx = target.wrapWidthNorm?.let { (it * safeW).coerceIn(24f, maxBoxW) }
                val measured = fontRenderEngine.measureTextLayerBounds(
                    layer = target,
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    exactWrapWidthPx = exactWrapPx
                )
                val bw = measured.widthPx.coerceAtLeast(4f)
                val bh = measured.heightPx.coerceAtLeast(4f)
                val tight = fontRenderEngine.measureTightTextBounds(
                    layer = target,
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    exactWrapWidthPx = exactWrapPx
                )
                val insetX = ((bw - tight.widthPx.coerceAtMost(bw)) * 0.5f / bw).coerceIn(0f, 0.49f)
                val insetY = ((bh - tight.heightPx.coerceAtMost(bh)) * 0.5f / bh).coerceIn(0f, 0.49f)
                contentNorm = RectF(insetX, insetY, 1f - insetX, 1f - insetY)
                bw to bh
            }
            is GroupLayer -> {
                val doc = _document.value
                val gm = LayerEffectsHelper.computeGroupBoxMetrics(
                    group = target,
                    canvasWpx = safeW,
                    canvasHpx = safeH,
                    baseUnitPx = baseUnitPx,
                    density = density.coerceAtLeast(1f),
                    fontRenderEngine = fontRenderEngine,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    imageSizeProvider = { img ->
                        val b = _imageBitmaps.value[img.uriString]
                        (b?.width ?: img.originalWidth.coerceAtLeast(1)) to (b?.height ?: img.originalHeight.coerceAtLeast(1))
                    },
                    imageOpaqueNormProvider = { img ->
                        _imageBitmaps.value[img.uriString]?.let { b ->
                            LayerEffectsHelper.computeTightOpaqueBoundsNorm(b, img.crop.normalized(), img.cropShape)
                        }
                    }
                )
                contentNorm = gm.contentNorm
                gm.boxW to gm.boxH
            }
        }

        val effLiveCrop = target.effectiveLiveCrop
        val lc = effLiveCrop.normalized()
        val baseL: Float
        val baseT: Float
        val baseR: Float
        val baseB: Float
        if (effLiveCrop.isFull()) {
            baseL = contentNorm.left
            baseT = contentNorm.top
            baseR = contentNorm.right
            baseB = contentNorm.bottom
        } else {
            val l = maxOf(contentNorm.left, lc.left)
            val t = maxOf(contentNorm.top, lc.top)
            val r = minOf(contentNorm.right, lc.right)
            val b = minOf(contentNorm.bottom, lc.bottom)
            if (r > l + 0.02f && b > t + 0.02f) {
                baseL = l; baseT = t; baseR = r; baseB = b
            } else {
                baseL = contentNorm.left; baseT = contentNorm.top; baseR = contentNorm.right; baseB = contentNorm.bottom
            }
        }
        val effNormL = if (target.flipHorizontal) (1f - baseR).coerceIn(0f, 1f) else baseL
        val effNormR = if (target.flipHorizontal) (1f - baseL).coerceIn(0f, 1f) else baseR
        val effNormT = if (target.flipVertical) (1f - baseB).coerceIn(0f, 1f) else baseT
        val effNormB = if (target.flipVertical) (1f - baseT).coerceIn(0f, 1f) else baseB
        val quadPts = LayerTransformMatrix.mapQuadForRect(
            left = effNormL * boxWpx,
            top = effNormT * boxHpx,
            right = effNormR * boxWpx,
            bottom = effNormB * boxHpx,
            boxW = boxWpx,
            boxH = boxHpx,
            transform3D = target.transform3D
        )

        val sx1 = target.stretchX.coerceAtLeast(0.05f)
        val sy1 = target.stretchY.coerceAtLeast(0.05f)
        val rad = Math.toRadians(target.rotationDeg.toDouble())
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()

        var minRx1 = Float.POSITIVE_INFINITY
        var maxRx1 = Float.NEGATIVE_INFINITY
        var minRy1 = Float.POSITIVE_INFINITY
        var maxRy1 = Float.NEGATIVE_INFINITY
        for (i in 0 until 4) {
            val lx = (quadPts[i * 2] - boxWpx * 0.5f) * sx1
            val ly = (quadPts[i * 2 + 1] - boxHpx * 0.5f) * sy1
            val rx = lx * cosR - ly * sinR
            val ry = lx * sinR + ly * cosR
            if (rx < minRx1) minRx1 = rx
            if (rx > maxRx1) maxRx1 = rx
            if (ry < minRy1) minRy1 = ry
            if (ry > maxRy1) maxRy1 = ry
        }

        val unscaledW = (maxRx1 - minRx1).coerceAtLeast(4f)
        val unscaledH = (maxRy1 - minRy1).coerceAtLeast(4f)
        val targetScale = (if (fill) {
            maxOf(safeW / unscaledW, safeH / unscaledH)
        } else {
            minOf(safeW / unscaledW, safeH / unscaledH)
        }).coerceIn(0.002f, 200f)

        val newOffsetX = -(minRx1 + maxRx1) * 0.5f * targetScale / safeW
        val newOffsetY = -(minRy1 + maxRy1) * 0.5f * targetScale / safeH

        val snap = CanvasFitSnapshot(
            mode = modeKey,
            prevScale = existingSnap?.prevScale ?: target.scale,
            prevOffsetXNorm = existingSnap?.prevOffsetXNorm ?: target.offsetXNorm,
            prevOffsetYNorm = existingSnap?.prevOffsetYNorm ?: target.offsetYNorm
        )

        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layer ->
                    if (layer.locked) {
                        layer
                    } else {
                        layer.withBaseTransform(
                            scale = targetScale,
                            offsetXNorm = newOffsetX,
                            offsetYNorm = newOffsetY
                        ).withEffectToggles(fitSnapshot = snap)
                    }
                }
            )
        }
    }

    fun resetAllSelectedLayer3D() {
        val selId = _document.value.selectedLayerId ?: return
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layer ->
                    if (layer.locked) layer else layer.withBaseTransform(
                        offsetXNorm = 0f,
                        offsetYNorm = 0f,
                        scale = 1f,
                        stretchX = 1f,
                        stretchY = 1f,
                        rotationDeg = 0f
                    ).withExtraTransforms(transform3D = Layer3DTransform())
                }
            )
        }
    }

    fun setSelectedLayerRotation(deg: Float) {
        val selId = _document.value.selectedLayerId ?: return
        val existing = findLayerRecursive(_document.value.layers, selId) ?: return
        if (existing.locked) return
        val isTopLevel = _document.value.layers.any { it.id == selId }
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { layer ->
                if (!layer.locked) {
                    val rotated = layer.withBaseTransform(rotationDeg = deg)
                    if (isTopLevel) clampLayerOffsetToCanvas(rotated) else rotated
                } else layer
            }
        )
    }

    fun rotateSelectedLayerBy(deltaDeg: Float) {
        val selId = _document.value.selectedLayerId ?: return
        val isTopLevel = _document.value.layers.any { it.id == selId }
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, selId) { layer ->
                    if (!layer.locked) {
                        val rotated = layer.withBaseTransform(rotationDeg = (layer.rotationDeg + deltaDeg) % 360f)
                        if (isTopLevel) clampLayerOffsetToCanvas(rotated) else rotated
                    } else layer
                }
            )
        }
    }

    fun setSelectedLayerScale(scale: Float) {
        val selId = _document.value.selectedLayerId ?: return
        val existing = findLayerRecursive(_document.value.layers, selId) ?: return
        if (existing.locked) return
        val isTopLevel = _document.value.layers.any { it.id == selId }
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { layer ->
                if (!layer.locked) {
                    val scaled = layer.withBaseTransform(scale = scale.coerceIn(0.002f, 200f))
                        .withEffectToggles(fitSnapshot = null)
                    if (isTopLevel) clampLayerOffsetToCanvas(scaled) else scaled
                } else layer
            }
        )
    }

    fun setSelectedLayerOpacity(opacity: Float) {
        val selId = _document.value.selectedLayerId ?: return
        findLayerRecursive(_document.value.layers, selId) ?: return
        beginTransformTransaction()
        _document.value = _document.value.copy(
            layers = mapLayerRecursive(_document.value.layers, selId) { layer ->
                layer.withBaseTransform(opacity = opacity.coerceIn(0f, 1f))
            }
        )
    }

    fun toggleLayerVisibility(layerId: String) {
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, layerId) {
                    it.withBaseTransform(visible = !it.visible)
                }
            )
        }
    }

    fun toggleLayerLock(layerId: String) {
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, layerId) {
                    it.withBaseTransform(locked = !it.locked)
                }
            )
        }
    }

    /**
     * Moves a layer forward (+1) or backward (-1) in its stack (top-level or inside its parent GroupLayer).
     */
    fun moveLayerOrder(layerId: String, direction: Int) {
        if (direction == 0) return
        commitChange { doc ->
            doc.copy(layers = moveLayerInList(doc.layers, layerId, direction))
        }
    }

    /**
     * 3-icon Layer Arrangement system based on Position & Selection Order.
     */
    fun arrangeSelectedToTop() {
        commitChange { doc -> applyArrangementToTop(doc) }
    }

    fun arrangeSelectedToBottom() {
        commitChange { doc -> applyArrangementToBottom(doc) }
    }

    fun swapOrReverseSelectedArrangement() {
        commitChange { doc -> applySwapOrReverseArrangement(doc) }
    }

    /**
     * Non-destructive Group / Expand / Collapse:
     * - If 2+ top-level layers are selected -> wraps them into a GroupLayer without flattening/mutating properties.
     * - If a GroupLayer (or child inside an expanded GroupLayer) is selected -> expands/collapses it.
     */
    fun handleGroupAction() {
        val doc = _document.value
        val expandedGroup = doc.layers.filterIsInstance<GroupLayer>().firstOrNull { it.isExpanded }
        if (expandedGroup != null) {
            toggleGroupExpanded(expandedGroup.id)
            return
        }

        val order = doc.effectiveSelectionOrder
        val primary = findLayerRecursive(doc.layers, doc.selectedLayerId)
        if (primary is GroupLayer && order.size <= 1) {
            toggleGroupExpanded(primary.id)
            return
        }

        if (order.size >= 2) {
            val selectedSet = order.toSet()
            val topSelected = doc.layers.filter { it.id in selectedSet }
            if (topSelected.size >= 2) {
                commitChange { current -> createGroupFromSelection(current, selectedSet) }
                _isMultiSelectMode.value = false
                return
            }
        }

        if (primary is GroupLayer) {
            toggleGroupExpanded(primary.id)
        } else {
            _statusBanner.value = "Select 2+ layers to group, or select a Group to expand."
        }
    }

    fun toggleGroupExpanded(groupId: String) {
        val current = _document.value
        val group = current.layers.filterIsInstance<GroupLayer>().firstOrNull { it.id == groupId } ?: return
        val nextExpanded = !group.isExpanded
        _isMultiSelectMode.value = false
        val updated = current.copy(
            layers = current.layers.map { layer ->
                if (layer is GroupLayer) {
                    if (layer.id == groupId) layer.copy(isExpanded = nextExpanded)
                    else layer.copy(isExpanded = false)
                } else layer
            },
            selectedLayerId = if (nextExpanded) {
                group.children.lastOrNull()?.id ?: groupId
            } else {
                groupId
            },
            selectionOrder = if (nextExpanded) {
                listOfNotNull(group.children.lastOrNull()?.id ?: groupId)
            } else {
                listOf(groupId)
            }
        )
        _document.value = updated
        triggerAutoSave(updated)
    }

    fun ungroupLayer(groupId: String) {
        val group = _document.value.layers.filterIsInstance<GroupLayer>().firstOrNull { it.id == groupId } ?: return
        commitChange { doc -> ungroupInDocument(doc, group.id) }
        _isMultiSelectMode.value = false
    }

    fun duplicateLayer(layerId: String) {
        if (!canAddLayer()) return
        val target = findLayerRecursive(_document.value.layers, layerId) ?: return
        val copied = cloneLayerWithNewIds(target, shiftOffset = 0f)
        commitChange { doc ->
            doc.copy(
                layers = doc.layers + copied,
                selectedLayerId = copied.id,
                selectionOrder = listOf(copied.id)
            )
        }
    }

    fun mergeLayersToGroup(layerIds: Set<String>) {
        if (layerIds.size < 2) {
            _statusBanner.value = "Select 2+ layers to merge"
            return
        }
        val doc = _document.value
        val topSelected = doc.layers.filter { it.id in layerIds }
        if (topSelected.size < 2) {
            _statusBanner.value = "Select 2+ layers to merge"
            return
        }
        commitChange { current -> createGroupFromSelection(current, layerIds) }
        _isMultiSelectMode.value = false
    }

    fun flipLayerHorizontal(layerId: String) {
        val target = findLayerRecursive(_document.value.layers, layerId) ?: return
        if (target.locked) return
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, layerId) { layer ->
                    layer.withBaseTransform(flipHorizontal = !layer.flipHorizontal)
                }
            )
        }
    }

    fun flipLayerVertical(layerId: String) {
        val target = findLayerRecursive(_document.value.layers, layerId) ?: return
        if (target.locked) return
        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, layerId) { layer ->
                    layer.withBaseTransform(flipVertical = !layer.flipVertical)
                }
            )
        }
    }

    private fun cloneLayerWithNewIds(target: EditorLayer, shiftOffset: Float): EditorLayer {
        val copyId = UUID.randomUUID().toString()
        return when (target) {
            is ImageLayer -> target.copy(
                id = copyId,
                offsetXNorm = target.offsetXNorm + shiftOffset,
                offsetYNorm = target.offsetYNorm + shiftOffset
            )
            is TextLayer -> target.copy(
                id = copyId,
                offsetXNorm = target.offsetXNorm + shiftOffset,
                offsetYNorm = target.offsetYNorm + shiftOffset
            )
            is GroupLayer -> target.copy(
                id = copyId,
                children = target.children.map { cloneLayerWithNewIds(it, shiftOffset = 0f) },
                offsetXNorm = target.offsetXNorm + shiftOffset,
                offsetYNorm = target.offsetYNorm + shiftOffset
            )
        }
    }

    fun deleteLayer(layerId: String) {
        if (_layerCropState.value.layerId == layerId) {
            cancelCropWorkspace()
        }
        if (_eraserState.value.layerId == layerId) {
            cancelEraserWorkspace()
        }
        commitChange { doc ->
            val remaining = removeLayerRecursive(doc.layers, layerId)
            val newOrder = doc.effectiveSelectionOrder.filter { findLayerRecursive(remaining, it) != null }
            doc.copy(
                layers = remaining,
                selectedLayerId = newOrder.lastOrNull() ?: remaining.lastOrNull()?.id,
                selectionOrder = newOrder.ifEmpty { listOfNotNull(remaining.lastOrNull()?.id) }
            )
        }
    }

    fun selectCanvasPreset(preset: CanvasDimensions) {
        commitChange { doc ->
            doc.copy(canvas = preset)
        }
    }

    fun selectSquareCanvas() {
        selectCanvasPreset(CanvasDimensions.SQUARE_1_1)
    }

    fun applyCustomCanvas(ratioInput: String, pixelInput: String, preferPixels: Boolean): Boolean {
        val parsed = if (preferPixels) {
            CanvasDimensions.fromPixelInput(pixelInput) ?: CanvasDimensions.fromRatioInput(ratioInput)
        } else {
            CanvasDimensions.fromRatioInput(ratioInput) ?: CanvasDimensions.fromPixelInput(pixelInput)
        }
        if (parsed == null) {
            _statusBanner.value = "Invalid format. Use e.g. 9:16 or 1080x1920"
            return false
        }
        commitChange { doc ->
            doc.copy(canvas = parsed.copy(isCustom = true))
        }
        return true
    }

    fun updateBackground(transform: (BackgroundConfig) -> BackgroundConfig) {
        commitChange { doc ->
            doc.copy(background = transform(doc.background))
        }
    }

    fun applyBackgroundImageFromUri(uri: Uri) {
        val doc = _document.value
        viewModelScope.launch {
            val meta = mediaManager.importImage(
                sourceUri = uri,
                projectId = doc.id,
                keepLocalCopy = true
            )
            val bmp = mediaManager.decodeRgba8888Bitmap(meta.uriString, maxDimension = null)
            if (bmp != null) {
                val nextMap = _imageBitmaps.value.toMutableMap()
                nextMap[meta.uriString] = bmp
                _imageBitmaps.value = nextMap
            }
            commitChange { current ->
                current.copy(
                    background = current.background.copy(
                        mode = BackgroundMode.IMAGE,
                        imageUriString = meta.uriString
                    )
                )
            }
        }
    }

    fun saveProjectToHistory(silent: Boolean = false) {
        val doc = _document.value
        if (silent && !shouldAutoSave(doc)) return
        hasSavedCurrentProjectOnce = true
        val vpRatio = currentViewportAspectRatio()
        autoSaveThumbJob?.cancel()
        immediateAutoSaveJob = CoroutineScope(Dispatchers.IO + NonCancellable).launch {
            projectRepository.saveDocument(doc, null)
            val thumbPath = runCatching {
                mediaManager.saveProjectThumbnail(doc, fontRenderEngine, vpRatio)
            }.getOrNull()
            projectRepository.saveDocument(doc, thumbPath)
            if (!silent) {
                withContext(Dispatchers.Main) {
                    _statusBanner.value = "Saved"
                }
            }
        }
    }

    fun generateExportPreview(
        format: ExportImageFormat,
        cropMode: ExportCropMode
    ) {
        exportPreviewJob?.cancel()
        exportPreviewJob = viewModelScope.launch {
            _exportPreview.value = ExportPreviewState.Loading
            runCatching {
                mediaManager.renderExportPreview(
                    document = _document.value,
                    fontRenderEngine = fontRenderEngine,
                    format = format,
                    cropMode = cropMode,
                    viewportAspectRatio = currentViewportAspectRatio(),
                    targetLongEdge5K = 5120,
                    previewMaxEdge = 720,
                    inMemoryBitmaps = _imageBitmaps.value
                )
            }.onSuccess { result ->
                _exportPreview.value = ExportPreviewState.Ready(result)
            }.onFailure { err ->
                _exportPreview.value = ExportPreviewState.Error(err.localizedMessage ?: "Preview failed")
            }
        }
    }

    fun clearExportPreview() {
        exportPreviewJob?.cancel()
        exportPreviewJob = null
        _exportPreview.value = ExportPreviewState.Idle
    }

    fun exportProjectWithOptions(
        format: ExportImageFormat,
        preset: ExportResolutionPreset,
        customWidth: Int,
        customHeight: Int,
        shareImmediately: Boolean = false,
        cropMode: ExportCropMode = ExportCropMode.AUTOMATIC
    ) {
        viewModelScope.launch {
            _exportFeedback.value = ExportFeedbackState.Exporting
            try {
                val safeCustomW = customWidth.coerceIn(64, 8192)
                val safeCustomH = customHeight.coerceIn(64, 8192)
                runCatching {
                    settingsRepository.setExportPreferences(
                        format = format,
                        preset = preset,
                        customWidth = safeCustomW,
                        customHeight = safeCustomH
                    )
                }
                val doc = _document.value
                val vpRatio = currentViewportAspectRatio()
                val targetLongEdge = when (preset) {
                    ExportResolutionPreset.RES_5K -> 5120
                    ExportResolutionPreset.RES_4K -> 3840
                    ExportResolutionPreset.RES_2K -> 2048
                    ExportResolutionPreset.CUSTOM -> maxOf(safeCustomW, safeCustomH).coerceIn(64, 5120)
                }
                runCatching {
                    val thumbPath = mediaManager.saveProjectThumbnail(doc, fontRenderEngine, vpRatio)
                    projectRepository.saveDocument(doc, thumbPath)
                }

                val res = mediaManager.exportAutoCroppedImageToAppAndGallery(
                    document = doc,
                    fontRenderEngine = fontRenderEngine,
                    format = format,
                    viewportAspectRatio = vpRatio,
                    targetLongEdge = targetLongEdge,
                    inMemoryBitmaps = _imageBitmaps.value,
                    cropMode = cropMode
                )
                res.onSuccess { exported ->
                    val destText = if (exported.galleryUri != null) "Pictures/PixelForge" else "App Exports"
                    _exportFeedback.value = ExportFeedbackState.Success(
                        file = exported.file,
                        message = "Saved ${format.label} (${exported.width}×${exported.height}px) to $destText",
                        shareImmediately = shareImmediately,
                        width = exported.width,
                        height = exported.height
                    )
                    refreshSavedMedia()
                }.onFailure { err ->
                    _exportFeedback.value = ExportFeedbackState.Error(err.localizedMessage ?: "Export failed")
                }
                refreshDiagnostics(includeDetails = false)
            } catch (t: Throwable) {
                _exportFeedback.value = ExportFeedbackState.Error(t.localizedMessage ?: "Export failed")
            }
        }
    }

    fun openSaveCropMode() {
        exportCropPrepareJob?.cancel()
        val prev = _exportCropSession.value
        if (prev is ExportCropSessionState.Ready && !prev.session.sceneBitmap.isRecycled) {
            prev.session.sceneBitmap.recycle()
        }
        _exportFeedback.value = ExportFeedbackState.Idle
        _exportCropSession.value = ExportCropSessionState.Preparing
        exportCropPrepareJob = viewModelScope.launch {
            runCatching {
                mediaManager.prepareExportCropSession(
                    document = _document.value,
                    fontRenderEngine = fontRenderEngine,
                    viewportAspectRatio = currentViewportAspectRatio(),
                    previewMaxEdge = 1440,
                    inMemoryBitmaps = _imageBitmaps.value
                )
            }.onSuccess { session ->
                _exportCropSession.value = ExportCropSessionState.Ready(session)
            }.onFailure { err ->
                _exportCropSession.value = ExportCropSessionState.Error(err.localizedMessage ?: "Unable to open crop mode")
            }
        }
    }

    fun cancelSaveCropMode() {
        exportCropPrepareJob?.cancel()
        exportCropPrepareJob = null
        val prev = _exportCropSession.value
        _exportCropSession.value = ExportCropSessionState.Idle
        if (prev is ExportCropSessionState.Ready && !prev.session.sceneBitmap.isRecycled) {
            prev.session.sceneBitmap.recycle()
        }
        _exportFeedback.value = ExportFeedbackState.Idle
    }

    suspend fun renderPreSaveCropPreview(cropNormInScene: ImageCropRect): Bitmap? {
        val currentSession = (_exportCropSession.value as? ExportCropSessionState.Ready)?.session ?: return null
        val cropWorldRect = currentSession.cropWorldRectFor(cropNormInScene)
        val (targetW, targetH) = currentSession.computeOutputDimensions(cropNormInScene)
        val previewLongEdge = maxOf(targetW, targetH).coerceIn(64, 2048)
        return runCatching {
            mediaManager.renderAutoCroppedProjectToBitmap(
                document = _document.value,
                fontRenderEngine = fontRenderEngine,
                viewportAspectRatio = currentViewportAspectRatio(),
                targetLongEdge = previewLongEdge,
                inMemoryBitmaps = _imageBitmaps.value,
                cropMode = ExportCropMode.AUTOMATIC,
                customWorldBounds = cropWorldRect
            )
        }.getOrNull()
    }

    fun commitCropAndExportPng(cropNormInScene: ImageCropRect, shareImmediately: Boolean = false) {
        val currentSession = (_exportCropSession.value as? ExportCropSessionState.Ready)?.session ?: return
        if (_exportFeedback.value is ExportFeedbackState.Exporting) return

        val cropWorldRect = currentSession.cropWorldRectFor(cropNormInScene)
        val (targetW, targetH) = currentSession.computeOutputDimensions(cropNormInScene)
        val targetLongEdge = maxOf(targetW, targetH).coerceIn(64, 5120)

        viewModelScope.launch {
            _exportFeedback.value = ExportFeedbackState.Exporting
            try {
                val doc = _document.value
                val vpRatio = currentViewportAspectRatio()
                runCatching {
                    val thumbPath = mediaManager.saveProjectThumbnail(doc, fontRenderEngine, vpRatio)
                    projectRepository.saveDocument(doc, thumbPath)
                }
                val res = mediaManager.exportAutoCroppedImageToAppAndGallery(
                    document = doc,
                    fontRenderEngine = fontRenderEngine,
                    format = ExportImageFormat.PNG,
                    viewportAspectRatio = vpRatio,
                    targetLongEdge = targetLongEdge,
                    inMemoryBitmaps = _imageBitmaps.value,
                    cropMode = ExportCropMode.AUTOMATIC,
                    customWorldBounds = cropWorldRect
                )
                res.onSuccess { exported ->
                    _exportCropSession.value = ExportCropSessionState.Idle
                    if (!currentSession.sceneBitmap.isRecycled) {
                        currentSession.sceneBitmap.recycle()
                    }
                    val destText = if (exported.galleryUri != null) "Pictures/PixelForge" else "App Exports"
                    _exportFeedback.value = ExportFeedbackState.Success(
                        file = exported.file,
                        message = "Saved PNG (${exported.width}×${exported.height}px) to $destText",
                        shareImmediately = shareImmediately,
                        width = exported.width,
                        height = exported.height
                    )
                    refreshSavedMedia()
                }.onFailure { err ->
                    _exportFeedback.value = ExportFeedbackState.Error(err.localizedMessage ?: "Export failed")
                }
                refreshDiagnostics(includeDetails = false)
            } catch (t: Throwable) {
                _exportFeedback.value = ExportFeedbackState.Error(t.localizedMessage ?: "Export failed")
            }
        }
    }

    fun exportProjectPng(shareImmediately: Boolean = false) {
        val s = settings.value
        exportProjectWithOptions(
            format = s.exportFormat,
            preset = s.exportResolutionPreset,
            customWidth = s.exportCustomWidth,
            customHeight = s.exportCustomHeight,
            shareImmediately = shareImmediately,
            cropMode = ExportCropMode.AUTOMATIC
        )
    }

    fun clearExportFeedback() {
        _exportFeedback.value = ExportFeedbackState.Idle
    }

    fun importFontFiles(uris: List<Uri>) {
        viewModelScope.launch {
            fontRepository.importFontUris(uris)
            syncPinnedFonts()
            refreshDiagnostics(includeDetails = false)
        }
    }

    fun importFontArchive(uri: Uri) {
        viewModelScope.launch {
            fontRepository.importArchiveUri(uri)
            syncPinnedFonts()
            refreshDiagnostics(includeDetails = false)
        }
    }

    fun importAnyFontsOrArchives(uris: List<Uri>) {
        viewModelScope.launch {
            fontRepository.importAnyFontOrArchiveUris(uris)
            syncPinnedFonts()
            refreshDiagnostics(includeDetails = false)
        }
    }

    fun deleteImportedFont(fontId: String) {
        viewModelScope.launch {
            fontRepository.deleteImportedFont(fontId)
            syncPinnedFonts()
            refreshDiagnostics(includeDetails = false)
        }
    }

    // =========================================================================
    // IMPORTED ONNX BACKGROUND REMOVAL (1 GB - 5 GB+ SAFE)
    // =========================================================================

    fun onTopRemoveTabClicked() {
        if (_isRemovingBackground.value) {
            _activeToolDrawer.value = ToolDrawerTab.REMOVE
            return
        }
        openToolDrawer(ToolDrawerTab.REMOVE)
    }

    fun cancelBgRemoval() {
        (backgroundRemover as? OnnxBackgroundRemover)?.requestActiveTermination()
        bgRemovalJob?.cancel()
        bgRemovalJob = null
        _isRemovingBackground.value = false
        _runningBgModelId.value = null
        _bgRemovalProgress.value = null
        _bgRemovalStatusText.value = "Processing cancelled"
        _statusBanner.value = "Background removal cancelled"
    }

    fun selectBgRemovalModel(modelId: String) {
        if (_isRemovingBackground.value && _runningBgModelId.value != modelId) {
            cancelBgRemoval()
        }
        _selectedBgModelId.value = modelId
        viewModelScope.launch {
            settingsRepository.setSelectedBgRemovalModelId(modelId)
            val model = bgModelRepository.models.value.firstOrNull { it.id == modelId } ?: return@launch
            val onnxRemover = backgroundRemover as? OnnxBackgroundRemover ?: return@launch
            val (w, h) = selectedImageLayerDims()
            withContext(Dispatchers.Default) {
                runCatching { onnxRemover.evaluateStaticCompatibility(model, w, h) }
            }
        }
    }

    fun cycleBgModelNormalization(modelId: String) {
        val current = bgModelRepository.models.value.firstOrNull { it.id == modelId } ?: return
        val next = current.normalization.next()
        viewModelScope.launch {
            bgModelRepository.updateNormalization(modelId, next)
            _bgRemovalStatusText.value = "${current.displayName}: norm ${next.label}"
            val updated = bgModelRepository.models.value.firstOrNull { it.id == modelId } ?: return@launch
            val onnxRemover = backgroundRemover as? OnnxBackgroundRemover ?: return@launch
            val (w, h) = selectedImageLayerDims()
            withContext(Dispatchers.Default) {
                runCatching { onnxRemover.evaluateStaticCompatibility(updated, w, h) }
            }
        }
    }

    fun deleteImportedBgModel(modelId: String) {
        viewModelScope.launch {
            val removed = bgModelRepository.deleteImportedModel(modelId)
            if (removed) {
                (backgroundRemover as? OnnxBackgroundRemover)?.removeReportForModel(modelId)
                _compatibilityReports.value = _compatibilityReports.value - modelId
                val remaining = bgModelRepository.models.value
                if (_selectedBgModelId.value == modelId) {
                    _selectedBgModelId.value = remaining.firstOrNull()?.id
                }
                if (_appliedBgModelId.value == modelId) {
                    _appliedBgModelId.value = null
                }
                _statusBanner.value = "Removed ONNX model"
            }
        }
    }

    private fun selectedImageLayerDims(): Pair<Int, Int> {
        val doc = _document.value
        val imgLayer = findLayerRecursive(doc.layers, doc.selectedLayerId) as? ImageLayer
        val w = imgLayer?.originalWidth?.takeIf { it > 0 } ?: 1024
        val h = imgLayer?.originalHeight?.takeIf { it > 0 } ?: 1024
        return w to h
    }

    fun inspectModelCompatibility(modelId: String) {
        val model = bgModelRepository.models.value.firstOrNull { it.id == modelId } ?: return
        val (w, h) = selectedImageLayerDims()
        viewModelScope.launch {
            val report = withContext(Dispatchers.Default) {
                val onnxRemover = backgroundRemover as? OnnxBackgroundRemover
                if (onnxRemover != null) {
                    onnxRemover.evaluateStaticCompatibility(model, w, h)
                } else {
                    OnnxCompatibilityEngine.evaluateStaticStages(
                        context = context,
                        model = model,
                        sourceW = w,
                        sourceH = h
                    )
                }
            }
            _compatibilityReports.value = _compatibilityReports.value + (model.id to report)
        }
    }

    fun runFullCompatibilityCheckForModel(modelId: String) {
        if (_checkingCompatibilityModelId.value != null || _isRemovingBackground.value) return
        val model = bgModelRepository.models.value.firstOrNull { it.id == modelId } ?: return
        val (w, h) = selectedImageLayerDims()
        viewModelScope.launch {
            _checkingCompatibilityModelId.value = modelId
            try {
                val report = withContext(Dispatchers.Default) {
                    val onnxRemover = backgroundRemover as? OnnxBackgroundRemover
                    if (onnxRemover != null) {
                        onnxRemover.runFullPreExecutionCheck(model, w, h)
                    } else {
                        OnnxCompatibilityEngine.evaluateStaticStages(
                            context = context,
                            model = model,
                            sourceW = w,
                            sourceH = h
                        )
                    }
                }
                _compatibilityReports.value = _compatibilityReports.value + (model.id to report)
                if (!report.memoryAssessment.hasSufficientMemory) {
                    _bgRemovalStatusText.value = report.memoryAssessment.summaryMessage
                    _statusBanner.value = report.memoryAssessment.summaryMessage
                } else if (report.overallStatus == com.example.bgremove.CompatibilityStatus.FAILED ||
                    report.overallStatus == com.example.bgremove.CompatibilityStatus.NOT_SUPPORTED
                ) {
                    _bgRemovalStatusText.value = report.readinessSummary
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = DynamicOnnxEngine.formatFriendlyOnnxError(t, model)
                _bgRemovalStatusText.value = msg
                _statusBanner.value = msg
            } finally {
                _checkingCompatibilityModelId.value = null
            }
        }
    }

    fun importBgRemovalModelsOrZips(uris: List<Uri>) {
        if (uris.isEmpty() || _isImportingBgModels.value) return
        viewModelScope.launch {
            _isImportingBgModels.value = true
            _bgRemovalStatusText.value = "Importing & inspecting ONNX files..."
            try {
                val result = bgModelRepository.importFromUris(uris)
                val importedModels = result.imported
                if (importedModels.isNotEmpty()) {
                    if (_selectedBgModelId.value == null) {
                        _selectedBgModelId.value = importedModels.first().id
                        settingsRepository.setSelectedBgRemovalModelId(importedModels.first().id)
                    }
                    val namesPreview = importedModels.take(3).joinToString(", ") { it.displayName }
                    val suffix = if (importedModels.size > 3) " +${importedModels.size - 3} more" else ""
                    val msg = "Loaded ${importedModels.size} ONNX model(s): $namesPreview$suffix"
                    _bgRemovalStatusText.value = msg
                    _statusBanner.value = msg
                } else {
                    val err = result.errorMessage ?: "No remover .onnx files found in selection"
                    _bgRemovalStatusText.value = err
                    _statusBanner.value = err
                }
            } catch (t: Throwable) {
                val err = t.message ?: "Failed to import ONNX models"
                _bgRemovalStatusText.value = err
                _statusBanner.value = err
            } finally {
                _isImportingBgModels.value = false
            }
        }
    }

    // =========================================================================
    // ANDROID 16 ALL FILES ACCESS & UNIVERSAL IN-APP IMPORT SYSTEM
    // =========================================================================

    fun evaluateAllFilesAccessOnLaunch() {
        val granted = allFilesAccessChecker()
        val promptedOnce = storagePrefs.getBoolean(KEY_ALL_FILES_PROMPTED_ONCE, false)
        val wasGrantedBefore = storagePrefs.getBoolean(KEY_ALL_FILES_WAS_GRANTED, false)
        if (granted) {
            storagePrefs.edit().putBoolean(KEY_ALL_FILES_WAS_GRANTED, true).apply()
            _allFilesAccessState.value = AllFilesAccessUiState(
                isGranted = true,
                shouldShowPromptDialog = false,
                isRevokedNotice = false
            )
        } else if (wasGrantedBefore) {
            storagePrefs.edit().putBoolean(KEY_ALL_FILES_WAS_GRANTED, false).apply()
            _allFilesAccessState.value = AllFilesAccessUiState(
                isGranted = false,
                shouldShowPromptDialog = true,
                isRevokedNotice = true
            )
        } else if (!promptedOnce) {
            _allFilesAccessState.value = AllFilesAccessUiState(
                isGranted = false,
                shouldShowPromptDialog = true,
                isRevokedNotice = false
            )
        } else {
            _allFilesAccessState.value = AllFilesAccessUiState(
                isGranted = false,
                shouldShowPromptDialog = false,
                isRevokedNotice = false
            )
        }
        _universalImportState.value = _universalImportState.value.copy(
            isAllFilesAccessGranted = granted
        )
    }

    fun recheckAllFilesAccessPermission() {
        val granted = allFilesAccessChecker()
        val prevState = _allFilesAccessState.value
        val wasGranted = prevState.isGranted || storagePrefs.getBoolean(KEY_ALL_FILES_WAS_GRANTED, false)

        if (granted) {
            storagePrefs.edit()
                .putBoolean(KEY_ALL_FILES_WAS_GRANTED, true)
                .putBoolean(KEY_ALL_FILES_PROMPTED_ONCE, true)
                .apply()
            _allFilesAccessState.value = AllFilesAccessUiState(
                isGranted = true,
                shouldShowPromptDialog = false,
                isRevokedNotice = false
            )
            _universalImportState.value = _universalImportState.value.copy(
                isAllFilesAccessGranted = true
            )
            if (_universalImportState.value.isVisible) {
                refreshUniversalFileListingOnly()
            }
        } else {
            if (wasGranted) {
                storagePrefs.edit().putBoolean(KEY_ALL_FILES_WAS_GRANTED, false).apply()
                _allFilesAccessState.value = AllFilesAccessUiState(
                    isGranted = false,
                    shouldShowPromptDialog = true,
                    isRevokedNotice = true
                )
            } else {
                _allFilesAccessState.value = prevState.copy(isGranted = false)
            }
            _universalImportState.value = _universalImportState.value.copy(
                isAllFilesAccessGranted = false
            )
            if (_universalImportState.value.isVisible && prevState.isGranted) {
                refreshUniversalFileListingOnly()
            }
        }
    }

    fun onAllFilesAccessSettingsLaunched() {
        storagePrefs.edit().putBoolean(KEY_ALL_FILES_PROMPTED_ONCE, true).apply()
        _allFilesAccessState.value = _allFilesAccessState.value.copy(
            shouldShowPromptDialog = false
        )
    }

    fun dismissAllFilesAccessPrompt() {
        storagePrefs.edit().putBoolean(KEY_ALL_FILES_PROMPTED_ONCE, true).apply()
        _allFilesAccessState.value = _allFilesAccessState.value.copy(
            shouldShowPromptDialog = false
        )
    }

    fun openUniversalImport(importContext: UniversalImportContext = UniversalImportContext.ALL) {
        val granted = allFilesAccessChecker()
        val initialTab = when (importContext) {
            UniversalImportContext.ALL -> UniversalImportTab.ZIP
            UniversalImportContext.FONTS_ONLY -> UniversalImportTab.TEXT
            UniversalImportContext.MODELS_ONLY -> UniversalImportTab.ONNX
        }
        val currentSortOrder = _universalImportState.value.sortOrder
        val immediateSnap = universalStorageBrowser.buildSnapshotFromItems(
            items = cachedScanHistory.value,
            sortOrder = currentSortOrder,
            importContext = importContext,
            isAllFilesAccessGranted = granted
        )
        _universalImportState.value = UniversalImportUiState(
            isVisible = true,
            context = importContext,
            activeTab = initialTab,
            sortOrder = currentSortOrder,
            isScanning = true,
            isAllFilesAccessGranted = granted,
            archiveItems = immediateSnap.archives,
            fontItems = immediateSnap.fonts,
            onnxItems = immediateSnap.onnxModels,
            selectedItemIds = emptySet()
        )
        loadHistoryAndIncrementalScanIfNeeded()
    }

    fun closeUniversalImport() {
        if (_universalImportState.value.isImporting) return
        universalFileListJob?.cancel()
        _universalImportState.value = _universalImportState.value.copy(
            isVisible = false,
            selectedItemIds = emptySet(),
            statusMessage = null,
            isErrorStatus = false
        )
    }

    fun selectUniversalImportTab(tab: UniversalImportTab) {
        _universalImportState.value = _universalImportState.value.copy(
            activeTab = tab,
            statusMessage = null,
            isErrorStatus = false
        )
    }

    fun setUniversalImportSortOrder(order: ArchiveSortOrder) {
        val prev = _universalImportState.value
        if (prev.sortOrder == order) return
        val reSortedSnap = universalStorageBrowser.buildSnapshotFromItems(
            items = cachedScanHistory.value,
            sortOrder = order,
            importContext = prev.context,
            isAllFilesAccessGranted = prev.isAllFilesAccessGranted
        )
        val comparator = when (order) {
            ArchiveSortOrder.NEW -> compareByDescending<ImportableFileItem> { it.modifiedAtMillis }
                .thenBy { it.displayName.lowercase(java.util.Locale.ROOT) }
            ArchiveSortOrder.OLD -> compareBy<ImportableFileItem> { it.modifiedAtMillis }
                .thenBy { it.displayName.lowercase(java.util.Locale.ROOT) }
        }
        _universalImportState.value = prev.copy(
            sortOrder = order,
            archiveItems = reSortedSnap.archives,
            fontItems = reSortedSnap.fonts,
            onnxItems = reSortedSnap.onnxModels,
            fileListing = prev.fileListing.copy(
                files = prev.fileListing.files.sortedWith(comparator)
            ),
            statusMessage = null,
            isErrorStatus = false
        )
    }

    fun navigateToUniversalDirectory(directory: ImportableDirectoryNode) {
        val prev = _universalImportState.value
        val updatedCrumbs = prev.fileListing.breadcrumbs + directory
        _universalImportState.value = prev.copy(
            fileListing = prev.fileListing.copy(
                currentDirectory = directory,
                breadcrumbs = updatedCrumbs
            ),
            statusMessage = null,
            isErrorStatus = false
        )
        refreshUniversalFileListingOnly()
    }

    fun navigateToUniversalBreadcrumb(index: Int) {
        val prev = _universalImportState.value
        val nextCrumbs = if (index < 0) emptyList() else prev.fileListing.breadcrumbs.take(index + 1)
        _universalImportState.value = prev.copy(
            fileListing = prev.fileListing.copy(
                currentDirectory = nextCrumbs.lastOrNull(),
                breadcrumbs = nextCrumbs
            ),
            statusMessage = null,
            isErrorStatus = false
        )
        refreshUniversalFileListingOnly()
    }

    fun navigateUpUniversalDirectory(): Boolean {
        val prev = _universalImportState.value
        if (prev.fileListing.breadcrumbs.isEmpty()) return false
        val nextCrumbs = prev.fileListing.breadcrumbs.dropLast(1)
        _universalImportState.value = prev.copy(
            fileListing = prev.fileListing.copy(
                currentDirectory = nextCrumbs.lastOrNull(),
                breadcrumbs = nextCrumbs
            ),
            statusMessage = null,
            isErrorStatus = false
        )
        refreshUniversalFileListingOnly()
        return true
    }

    private fun refreshUniversalFileListingOnly() {
        universalFileListJob?.cancel()
        val snapshotState = _universalImportState.value
        universalFileListJob = viewModelScope.launch {
            val listing = withContext(Dispatchers.IO) {
                universalStorageBrowser.listFileDirectory(
                    targetDirectory = snapshotState.fileListing.currentDirectory,
                    breadcrumbs = snapshotState.fileListing.breadcrumbs,
                    importContext = snapshotState.context,
                    sortOrder = snapshotState.sortOrder
                )
            }
            _universalImportState.value = _universalImportState.value.copy(
                fileListing = listing
            )
        }
    }

    private fun loadHistoryAndIncrementalScanIfNeeded() {
        universalScanJob?.cancel()
        universalScanJob = viewModelScope.launch {
            val snapshotState = _universalImportState.value
            val (savedHistory, meta, listing) = withContext(Dispatchers.IO) {
                val history = scanHistoryRepository.loadSavedHistory()
                val scanMeta = scanHistoryRepository.getScanMetadata()
                val dirListing = universalStorageBrowser.listFileDirectory(
                    targetDirectory = snapshotState.fileListing.currentDirectory,
                    breadcrumbs = snapshotState.fileListing.breadcrumbs,
                    importContext = snapshotState.context,
                    sortOrder = snapshotState.sortOrder
                )
                Triple(history, scanMeta, dirListing)
            }

            cachedScanHistory.value = savedHistory
            val latestStateAfterLoad = _universalImportState.value
            val savedSnap = universalStorageBrowser.buildSnapshotFromItems(
                items = savedHistory,
                sortOrder = latestStateAfterLoad.sortOrder,
                importContext = latestStateAfterLoad.context,
                isAllFilesAccessGranted = allFilesAccessChecker()
            )
            _universalImportState.value = latestStateAfterLoad.copy(
                isAllFilesAccessGranted = savedSnap.isAllFilesAccessGranted,
                archiveItems = savedSnap.archives,
                fontItems = savedSnap.fonts,
                onnxItems = savedSnap.onnxModels,
                fileListing = listing
            )

            val needsInitialScan = !meta.hasCompletedInitialScan
            if (!needsInitialScan) {
                _universalImportState.value = _universalImportState.value.copy(isScanning = false)
                return@launch
            }

            _universalImportState.value = _universalImportState.value.copy(isScanning = true)
            val scanResult = withContext(Dispatchers.IO) {
                universalStorageBrowser.scanInitialAndSave(scanHistoryRepository)
            }

            cachedScanHistory.value = scanResult.allItems
            val currentAfterScan = _universalImportState.value
            val mergedSnap = universalStorageBrowser.buildSnapshotFromItems(
                items = scanResult.allItems,
                sortOrder = currentAfterScan.sortOrder,
                importContext = currentAfterScan.context,
                isAllFilesAccessGranted = scanResult.isAllFilesAccessGranted
            )
            _universalImportState.value = currentAfterScan.copy(
                isScanning = false,
                isAllFilesAccessGranted = mergedSnap.isAllFilesAccessGranted,
                archiveItems = mergedSnap.archives,
                fontItems = mergedSnap.fonts,
                onnxItems = mergedSnap.onnxModels,
                grantedSafFolderCount = mergedSnap.grantedSafFolderCount
            )
        }
    }

    fun refreshUniversalImportBrowser() {
        universalScanJob?.cancel()
        val snapshotState = _universalImportState.value
        universalScanJob = viewModelScope.launch {
            _universalImportState.value = _universalImportState.value.copy(isScanning = true)
            val result = withContext(Dispatchers.IO) {
                val meta = scanHistoryRepository.getScanMetadata()
                val scanResult = if (!meta.hasCompletedInitialScan) {
                    universalStorageBrowser.scanInitialAndSave(scanHistoryRepository)
                } else {
                    universalStorageBrowser.scanIncrementalAndMerge(scanHistoryRepository)
                }
                val listing = universalStorageBrowser.listFileDirectory(
                    targetDirectory = snapshotState.fileListing.currentDirectory,
                    breadcrumbs = snapshotState.fileListing.breadcrumbs,
                    importContext = snapshotState.context,
                    sortOrder = snapshotState.sortOrder
                )
                scanResult to listing
            }
            cachedScanHistory.value = result.first.allItems
            val currentState = _universalImportState.value
            val mergedSnap = universalStorageBrowser.buildSnapshotFromItems(
                items = result.first.allItems,
                sortOrder = currentState.sortOrder,
                importContext = currentState.context,
                isAllFilesAccessGranted = result.first.isAllFilesAccessGranted
            )
            _universalImportState.value = currentState.copy(
                isScanning = false,
                isAllFilesAccessGranted = mergedSnap.isAllFilesAccessGranted,
                archiveItems = mergedSnap.archives,
                fontItems = mergedSnap.fonts,
                onnxItems = mergedSnap.onnxModels,
                grantedSafFolderCount = mergedSnap.grantedSafFolderCount,
                fileListing = result.second
            )
        }
    }

    fun clearUniversalImportStatus() {
        _universalImportState.value = _universalImportState.value.copy(
            statusMessage = null,
            isErrorStatus = false
        )
    }

    fun toggleUniversalSelection(itemId: String) {
        val prev = _universalImportState.value
        val next = if (itemId in prev.selectedItemIds) {
            prev.selectedItemIds - itemId
        } else {
            prev.selectedItemIds + itemId
        }
        _universalImportState.value = prev.copy(
            selectedItemIds = next,
            statusMessage = null,
            isErrorStatus = false
        )
    }

    fun selectAllUniversalItems(items: List<ImportableFileItem>) {
        val prev = _universalImportState.value
        val itemIds = items.map { it.id }.toSet()
        val allSelected = itemIds.isNotEmpty() && itemIds.all { it in prev.selectedItemIds }
        val next = if (allSelected) {
            prev.selectedItemIds - itemIds
        } else {
            prev.selectedItemIds + itemIds
        }
        _universalImportState.value = prev.copy(selectedItemIds = next)
    }

    fun clearUniversalSelection() {
        _universalImportState.value = _universalImportState.value.copy(selectedItemIds = emptySet())
    }

    fun importUniversalItem(item: ImportableFileItem) {
        directRunUniversalItem(item)
    }

    fun directRunUniversalItem(item: ImportableFileItem) {
        val currentState = _universalImportState.value
        if (currentState.isImporting) return
        val importContext = currentState.context
        viewModelScope.launch {
            _universalImportState.value = _universalImportState.value.copy(
                isImporting = true,
                importingFileName = item.displayName,
                statusMessage = null,
                isErrorStatus = false
            )
            val outcome = processDirectRunItem(item, importContext)
            if (outcome.errorMessage != null) {
                _statusBanner.value = outcome.errorMessage
                _universalImportState.value = _universalImportState.value.copy(
                    isImporting = false,
                    importingFileName = null,
                    statusMessage = outcome.errorMessage,
                    isErrorStatus = true
                )
            } else {
                val summaryParts = buildList {
                    if (outcome.fontsLoaded > 0) add("${outcome.fontsLoaded} font(s)")
                    if (outcome.modelsLoaded > 0) add("${outcome.modelsLoaded} ONNX model(s)")
                }
                val msg = if (summaryParts.isNotEmpty()) {
                    "Loaded ${summaryParts.joinToString(" & ")} directly from ${item.displayName}"
                } else {
                    "Loaded ${item.displayName} directly"
                }
                _statusBanner.value = msg
                _universalImportState.value = _universalImportState.value.copy(
                    isVisible = false,
                    isImporting = false,
                    importingFileName = null,
                    selectedItemIds = emptySet(),
                    statusMessage = msg,
                    isErrorStatus = false
                )
            }
        }
    }

    fun importSelectedUniversalItems() {
        val state = _universalImportState.value
        if (state.selectedItemIds.isEmpty() || state.isImporting) return
        val catalog = LinkedHashMap<String, ImportableFileItem>().apply {
            state.archiveItems.forEach { put(it.id, it) }
            state.fontItems.forEach { put(it.id, it) }
            state.onnxItems.forEach { put(it.id, it) }
            state.fileListing.files.forEach { put(it.id, it) }
        }
        val selectedItems = state.selectedItemIds.mapNotNull { catalog[it] }
        if (selectedItems.isEmpty()) {
            _universalImportState.value = state.copy(selectedItemIds = emptySet())
            return
        }
        importBatchItems(selectedItems, skippedUnsupportedCount = 0)
    }

    /**
     * Handles multi-selected URIs from Google's native system file picker (OpenMultipleDocuments).
     * Strictly filters supported formats (.zip, .ttf, .onnx) and copies read-only
     * into app-managed storage without altering original user files.
     */
    fun importFromSystemFilePickerUris(uris: List<Uri>) {
        if (uris.isEmpty() || _universalImportState.value.isImporting) return
        val currentState = _universalImportState.value
        val importContext = currentState.context

        viewModelScope.launch {
            _universalImportState.value = _universalImportState.value.copy(
                isImporting = true,
                importingFileName = "${uris.size} selected file(s)",
                statusMessage = null,
                isErrorStatus = false
            )

            val allowedExts = ImportableFileKind.allowedFileTabExtensions(importContext)
            val resolved = withContext(Dispatchers.IO) {
                var skipped = 0
                val items = mutableListOf<ImportableFileItem>()
                uris.forEachIndexed { idx, uri ->
                    val (displayName, sizeBytes) = resolveUriDisplayNameAndSize(uri, idx)
                    val ext = displayName.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
                    val kind = ImportableFileKind.fromFileName(displayName)
                    if (kind == null || ext !in allowedExts) {
                        skipped++
                    } else {
                        items.add(
                            ImportableFileItem(
                                id = "picker:${uri}_$idx",
                                displayName = displayName,
                                kind = kind,
                                sizeBytes = sizeBytes,
                                modifiedAtMillis = System.currentTimeMillis(),
                                parentDisplayPath = "System Picker",
                                contentUriString = uri.toString()
                            )
                        )
                    }
                }
                items to skipped
            }

            if (resolved.first.isEmpty()) {
                val allowedLabel = when (importContext) {
                    UniversalImportContext.FONTS_ONLY -> ".ttf, .zip"
                    UniversalImportContext.MODELS_ONLY -> ".onnx, .zip"
                    UniversalImportContext.ALL -> ".zip, .ttf, .onnx"
                }
                val err = "No supported files ($allowedLabel) in selection."
                _universalImportState.value = _universalImportState.value.copy(
                    isImporting = false,
                    importingFileName = null,
                    statusMessage = err,
                    isErrorStatus = true
                )
                return@launch
            }

            executeBatchImportInternal(
                items = resolved.first,
                importContext = importContext,
                skippedUnsupportedCount = resolved.second
            )
        }
    }

    private fun importBatchItems(items: List<ImportableFileItem>, skippedUnsupportedCount: Int) {
        val currentState = _universalImportState.value
        if (currentState.isImporting || items.isEmpty()) return
        val importContext = currentState.context
        viewModelScope.launch {
            executeBatchImportInternal(
                items = items,
                importContext = importContext,
                skippedUnsupportedCount = skippedUnsupportedCount
            )
        }
    }

    private suspend fun executeBatchImportInternal(
        items: List<ImportableFileItem>,
        importContext: UniversalImportContext,
        skippedUnsupportedCount: Int
    ) {
        var totalFontsImported = 0
        var totalDuplicateFonts = 0
        var totalModelsImported = 0
        val errorMessages = mutableListOf<String>()

        for ((index, item) in items.withIndex()) {
            _universalImportState.value = _universalImportState.value.copy(
                isImporting = true,
                importingFileName = if (items.size > 1) {
                    "${item.displayName} (${index + 1}/${items.size})"
                } else {
                    item.displayName
                },
                statusMessage = null,
                isErrorStatus = false
            )
            val outcome = processSingleImportableItem(item, importContext)
            totalFontsImported += outcome.fontsImported
            totalDuplicateFonts += outcome.duplicateFonts
            totalModelsImported += outcome.modelsImported
            outcome.errorMessage?.let { errorMessages.add(it) }
        }

        val importedParts = buildList {
            if (totalFontsImported > 0) add("$totalFontsImported font(s)")
            if (totalModelsImported > 0) add("$totalModelsImported ONNX model(s)")
        }

        if (importedParts.isNotEmpty()) {
            val baseMsg = if (items.size == 1) {
                "Imported ${importedParts.joinToString(" & ")} from ${items.first().displayName}"
            } else {
                "Imported ${importedParts.joinToString(" & ")} from ${items.size} file(s)"
            }
            val fullMsg = if (skippedUnsupportedCount > 0) {
                "$baseMsg ($skippedUnsupportedCount unsupported skipped)"
            } else {
                baseMsg
            }
            _statusBanner.value = fullMsg
            _universalImportState.value = _universalImportState.value.copy(
                isVisible = false,
                isImporting = false,
                importingFileName = null,
                selectedItemIds = emptySet(),
                statusMessage = fullMsg,
                isErrorStatus = false
            )
        } else if (totalDuplicateFonts > 0 && errorMessages.isEmpty()) {
            val msg = if (items.size == 1) {
                "${items.first().displayName} is already in your library."
            } else {
                "Selected fonts are already in your library."
            }
            _statusBanner.value = msg
            _universalImportState.value = _universalImportState.value.copy(
                isImporting = false,
                importingFileName = null,
                selectedItemIds = emptySet(),
                statusMessage = msg,
                isErrorStatus = false
            )
        } else {
            val err = errorMessages.firstOrNull()
                ?: "No compatible resources found in selection."
            _universalImportState.value = _universalImportState.value.copy(
                isImporting = false,
                importingFileName = null,
                statusMessage = err,
                isErrorStatus = true
            )
        }
    }

    private data class DirectRunOutcome(
        val fontsLoaded: Int = 0,
        val modelsLoaded: Int = 0,
        val errorMessage: String? = null
    )

    private sealed interface VerifiedSource {
        data class LocalFile(val file: File) : VerifiedSource
        data class ContentUri(val uri: Uri) : VerifiedSource
        data object Unavailable : VerifiedSource
    }

    private suspend fun verifyImportableFileAvailable(item: ImportableFileItem): VerifiedSource =
        withContext(Dispatchers.IO) {
            val rawPath = item.filePath?.takeIf { it.isNotBlank() }
            if (rawPath != null) {
                val file = File(rawPath)
                if (!file.exists() || !file.isFile || !file.canRead() || file.length() <= 0L) {
                    return@withContext VerifiedSource.Unavailable
                }
                val canStreamRead = runCatching {
                    java.io.FileInputStream(file).use { it.read() != -1 }
                }.getOrDefault(false)
                if (!canStreamRead) {
                    return@withContext VerifiedSource.Unavailable
                }
                return@withContext VerifiedSource.LocalFile(file)
            }

            val rawUri = item.contentUriString?.takeIf { it.isNotBlank() }
                ?: return@withContext VerifiedSource.Unavailable
            val parsedUri = runCatching { Uri.parse(rawUri) }.getOrNull()
                ?: return@withContext VerifiedSource.Unavailable
            val readable = runCatching {
                context.contentResolver.openInputStream(parsedUri)?.use { inp ->
                    inp.read() != -1
                } ?: false
            }.getOrDefault(false)
            if (readable) VerifiedSource.ContentUri(parsedUri) else VerifiedSource.Unavailable
        }

    private suspend fun processDirectRunItem(
        item: ImportableFileItem,
        importContext: UniversalImportContext
    ): DirectRunOutcome {
        return try {
            val verified = verifyImportableFileAvailable(item)
            if (verified is VerifiedSource.Unavailable) {
                return DirectRunOutcome(errorMessage = "Not available in device")
            }

            when {
                item.kind.isArchive -> {
                    val sourceFile = (verified as? VerifiedSource.LocalFile)?.file
                    val archiveStamp = sourceFile?.lastModified() ?: item.modifiedAtMillis
                    val archiveKey = "${(sourceFile?.absolutePath ?: item.id).hashCode().toUInt().toString(16)}_${archiveStamp}_${importContext.name}"
                    val directZipRoot = File(context.cacheDir, "direct_zip_$archiveKey")
                    val cachedFontsDir = File(directZipRoot, "fonts")
                    val cachedModelsDir = File(directZipRoot, "models")
                    val alreadyExtracted = directZipRoot.exists() &&
                        ((cachedFontsDir.listFiles()?.isNotEmpty() == true) ||
                            (cachedModelsDir.walkTopDown().any { it.isFile && it.extension.equals("onnx", ignoreCase = true) }))

                    val outcome = if (alreadyExtracted) {
                        val existingFonts = cachedFontsDir.walkTopDown()
                            .filter { it.isFile && it.extension.lowercase(java.util.Locale.ROOT) in ImportableFileKind.STRICT_FONT_EXTENSIONS }
                            .map { f ->
                                com.example.importer.ExtractedArchiveCandidate(
                                    relativePath = f.relativeTo(cachedFontsDir).path,
                                    file = f,
                                    displayName = f.name
                                )
                            }
                            .toList()
                        val existingOnnx = cachedModelsDir.walkTopDown()
                            .filter { it.isFile && it.extension.lowercase(java.util.Locale.ROOT) == "onnx" && it.length() > 16L }
                            .toList()
                        com.example.importer.UniversalArchiveExtractionOutcome(
                            fontCandidates = existingFonts,
                            modelExtractionRoot = if (existingOnnx.isNotEmpty()) cachedModelsDir else null,
                            onnxFiles = existingOnnx
                        )
                    } else {
                        directZipRoot.mkdirs()
                        val res = withContext(Dispatchers.IO) {
                            universalArchiveProcessor.extractArchive(
                                archiveItem = item,
                                importContext = importContext,
                                tempWorkRoot = directZipRoot
                            )
                        }
                        if (res.fontCandidates.isEmpty() && res.onnxFiles.isEmpty()) {
                            runCatching { directZipRoot.deleteRecursively() }
                        }
                        res
                    }

                    var fontsLoadedCount = 0
                    var firstSelectedFontId: String? = null
                    for (candidate in outcome.fontCandidates) {
                        val res = fontRepository.registerDirectFontFromFile(
                            sourceFile = candidate.file,
                            originalName = candidate.displayName
                        )
                        val meta = res.fontMetadata
                        if (meta != null) {
                            fontsLoadedCount++
                            if (!meta.hasEmojiAndColorGraphics()) {
                                if (firstSelectedFontId == null) firstSelectedFontId = meta.id
                            } else if (firstSelectedFontId == null) {
                                firstSelectedFontId = meta.id
                            }
                            if (meta.hasEmojiAndColorGraphics() && _document.value.appEmojiFontId == null) {
                                setAppEmojiFont(meta.id)
                            }
                        }
                    }
                    firstSelectedFontId?.let { applyFontGloballyAndToSelection(it) }

                    var modelsLoadedCount = 0
                    var firstModel: com.example.bgremove.OnnxModelMetadata? = null
                    var lastModelError: String? = null
                    for (onnxFile in outcome.onnxFiles) {
                        val modelRes = bgModelRepository.registerDirectOnnxFromFile(onnxFile, onnxFile.name)
                        if (modelRes.imported.isNotEmpty()) {
                            modelsLoadedCount += modelRes.imported.size
                            if (firstModel == null) firstModel = modelRes.imported.first()
                        } else if (modelRes.errorMessage != null) {
                            lastModelError = modelRes.errorMessage
                        }
                    }
                    if (firstModel != null) {
                        val preloadErr = runCatching {
                            (backgroundRemover as? com.example.bgremove.OnnxBackgroundRemover)?.preloadDirectSession(firstModel)
                        }.exceptionOrNull()
                        if (preloadErr != null) {
                            if (preloadErr is kotlinx.coroutines.CancellationException) throw preloadErr
                            bgModelRepository.deleteImportedModel(firstModel.id)
                            return DirectRunOutcome(errorMessage = preloadErr.message ?: "Failed to load ${firstModel.displayName}")
                        }
                        _selectedBgModelId.value = firstModel.id
                        _bgRemovalStatusText.value = "Loaded $modelsLoadedCount ONNX model(s) directly from ${item.displayName}"
                    }

                    val err = if (fontsLoadedCount == 0 && modelsLoadedCount == 0) {
                        lastModelError ?: outcome.errorMessage ?: "No compatible resources found in ${item.displayName}."
                    } else null
                    DirectRunOutcome(
                        fontsLoaded = fontsLoadedCount,
                        modelsLoaded = modelsLoadedCount,
                        errorMessage = err
                    )
                }

                item.kind.isFont -> {
                    if (importContext == UniversalImportContext.MODELS_ONLY) {
                        return DirectRunOutcome(
                            errorMessage = "Font files (.ttf) cannot be opened in Model mode."
                        )
                    }
                    val res = when (verified) {
                        is VerifiedSource.LocalFile ->
                            fontRepository.registerDirectFontFromFile(verified.file, item.displayName)
                        is VerifiedSource.ContentUri ->
                            fontRepository.registerDirectFontFromUri(verified.uri, item.displayName)
                        VerifiedSource.Unavailable ->
                            return DirectRunOutcome(errorMessage = "Not available in device")
                    }
                    val meta = res.fontMetadata
                    if (meta == null) {
                        return DirectRunOutcome(errorMessage = res.message)
                    }
                    applyFontGloballyAndToSelection(meta.id)
                    if (meta.hasEmojiAndColorGraphics() && _document.value.appEmojiFontId == null) {
                        setAppEmojiFont(meta.id)
                    }
                    DirectRunOutcome(fontsLoaded = 1)
                }

                item.kind.isModel -> {
                    if (importContext == UniversalImportContext.FONTS_ONLY) {
                        return DirectRunOutcome(
                            errorMessage = "ONNX model files cannot be opened in Font mode."
                        )
                    }
                    val res = when (verified) {
                        is VerifiedSource.LocalFile ->
                            bgModelRepository.registerDirectOnnxFromFile(verified.file, item.displayName)
                        is VerifiedSource.ContentUri -> {
                            val ephemeralDir = File(context.cacheDir, "direct_uri_${item.id.hashCode().toUInt().toString(16)}")
                            bgModelRepository.registerDirectOnnxFromUri(verified.uri, item.displayName, ephemeralDir)
                        }
                        VerifiedSource.Unavailable ->
                            return DirectRunOutcome(errorMessage = "Not available in device")
                    }
                    val model = res.imported.firstOrNull()
                        ?: return DirectRunOutcome(errorMessage = res.errorMessage ?: "Failed to load ${item.displayName}.")

                    val preloadErr = runCatching {
                        (backgroundRemover as? com.example.bgremove.OnnxBackgroundRemover)?.preloadDirectSession(model)
                    }.exceptionOrNull()
                    if (preloadErr != null) {
                        bgModelRepository.deleteImportedModel(model.id)
                        return DirectRunOutcome(errorMessage = preloadErr.message ?: "Failed to load ${item.displayName}.")
                    }
                    _selectedBgModelId.value = model.id
                    _bgRemovalStatusText.value = "Loaded ONNX model directly: ${model.displayName}"
                    DirectRunOutcome(modelsLoaded = 1)
                }

                else -> DirectRunOutcome(errorMessage = "Unsupported file: ${item.displayName}")
            }
        } catch (t: Throwable) {
            DirectRunOutcome(errorMessage = t.localizedMessage ?: "Failed to open ${item.displayName}")
        }
    }

    private data class SingleImportOutcome(
        val fontsImported: Int = 0,
        val duplicateFonts: Int = 0,
        val modelsImported: Int = 0,
        val errorMessage: String? = null
    )

    private suspend fun processSingleImportableItem(
        item: ImportableFileItem,
        importContext: UniversalImportContext
    ): SingleImportOutcome {
        return try {
            val verified = verifyImportableFileAvailable(item)
            if (verified is VerifiedSource.Unavailable) {
                return SingleImportOutcome(errorMessage = "Not available in device")
            }
            when {
                item.kind.isArchive -> {
                    val tempWorkRoot = File(context.cacheDir, "univ_extract_${UUID.randomUUID()}")
                    tempWorkRoot.mkdirs()
                    try {
                        val outcome = withContext(Dispatchers.IO) {
                            universalArchiveProcessor.extractArchive(
                                archiveItem = item,
                                importContext = importContext,
                                tempWorkRoot = tempWorkRoot
                            )
                        }

                        var importedFontsCount = 0
                        var duplicateFontsCount = 0
                        var importedModelsCount = 0

                        if (outcome.fontCandidates.isNotEmpty()) {
                            val fontProgress = fontRepository.importLocalFontCandidates(
                                candidates = outcome.fontCandidates.map { Triple(it.file, it.displayName, true) },
                                sourceLabel = "Archive: ${item.displayName}"
                            )
                            importedFontsCount = fontProgress.results.count {
                                it.status == com.example.fonts.FontImportStatus.IMPORTED
                            }
                            duplicateFontsCount = fontProgress.results.count {
                                it.status == com.example.fonts.FontImportStatus.DUPLICATE
                            }
                            syncPinnedFonts()
                            refreshDiagnostics(includeDetails = false)
                        }

                        val modelRoot = outcome.modelExtractionRoot
                        if (modelRoot != null && outcome.onnxFiles.isNotEmpty()) {
                            val modelRes = bgModelRepository.importExtractedModelDirectory(
                                extractedRoot = modelRoot,
                                archiveDisplayName = item.displayName
                            )
                            importedModelsCount = modelRes.imported.size
                            if (modelRes.imported.isNotEmpty()) {
                                val modelSummaryNames = modelRes.imported.take(2).joinToString(", ") { it.displayName }
                                if (_selectedBgModelId.value == null || importContext == UniversalImportContext.MODELS_ONLY) {
                                    _selectedBgModelId.value = modelRes.imported.first().id
                                    settingsRepository.setSelectedBgRemovalModelId(modelRes.imported.first().id)
                                }
                                _bgRemovalStatusText.value = "Loaded ${modelRes.imported.size} ONNX model(s): $modelSummaryNames"
                            }
                        }

                        val err = if (importedFontsCount == 0 && importedModelsCount == 0 && duplicateFontsCount == 0) {
                            outcome.errorMessage ?: "No compatible resources found in ${item.displayName}."
                        } else {
                            null
                        }
                        SingleImportOutcome(
                            fontsImported = importedFontsCount,
                            duplicateFonts = duplicateFontsCount,
                            modelsImported = importedModelsCount,
                            errorMessage = err
                        )
                    } finally {
                        runCatching { tempWorkRoot.deleteRecursively() }
                    }
                }

                item.kind.isFont -> {
                    if (importContext == UniversalImportContext.MODELS_ONLY) {
                        return SingleImportOutcome(
                            errorMessage = "Font files (.ttf) cannot be imported in Model mode."
                        )
                    }
                    val progress = when (verified) {
                        is VerifiedSource.LocalFile -> fontRepository.importLocalFontCandidates(
                            candidates = listOf(Triple(verified.file, item.displayName, false)),
                            sourceLabel = "Font: ${item.displayName}"
                        )
                        is VerifiedSource.ContentUri ->
                            fontRepository.importStrictFontUri(verified.uri, item.displayName)
                        VerifiedSource.Unavailable -> null
                    }
                    syncPinnedFonts()
                    refreshDiagnostics(includeDetails = false)
                    val importedCount = progress?.results?.count {
                        it.status == com.example.fonts.FontImportStatus.IMPORTED
                    } ?: 0
                    val dupCount = progress?.results?.count {
                        it.status == com.example.fonts.FontImportStatus.DUPLICATE
                    } ?: 0
                    val err = if (importedCount == 0 && dupCount == 0) {
                        progress?.results?.firstOrNull()?.message
                            ?: progress?.summaryMessage
                            ?: "Could not import ${item.displayName}."
                    } else null
                    SingleImportOutcome(
                        fontsImported = importedCount,
                        duplicateFonts = dupCount,
                        errorMessage = err
                    )
                }

                item.kind.isModel -> {
                    if (importContext == UniversalImportContext.FONTS_ONLY) {
                        return SingleImportOutcome(
                            errorMessage = "ONNX model files cannot be imported in Font mode."
                        )
                    }
                    val res = bgModelRepository.importSingleOnnxFromPathOrUri(
                        filePath = item.filePath,
                        contentUriString = item.contentUriString,
                        displayName = item.displayName
                    )
                    if (res.imported.isNotEmpty()) {
                        val model = res.imported.first()
                        if (_selectedBgModelId.value == null || importContext == UniversalImportContext.MODELS_ONLY) {
                            _selectedBgModelId.value = model.id
                            settingsRepository.setSelectedBgRemovalModelId(model.id)
                        }
                        _bgRemovalStatusText.value = "Loaded ONNX model: ${model.displayName}"
                        SingleImportOutcome(modelsImported = res.imported.size)
                    } else {
                        SingleImportOutcome(
                            errorMessage = res.errorMessage ?: "Failed to import ${item.displayName}."
                        )
                    }
                }

                else -> SingleImportOutcome(errorMessage = "Unsupported file: ${item.displayName}")
            }
        } catch (t: Throwable) {
            SingleImportOutcome(errorMessage = t.localizedMessage ?: "Failed to import ${item.displayName}")
        }
    }

    private fun resolveUriDisplayNameAndSize(uri: Uri, fallbackIndex: Int): Pair<String, Long> {
        var name: String? = null
        var size = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    }
                }
            }
        }
        if (name.isNullOrBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "file_$fallbackIndex"
        }
        return name!! to size
    }

    fun applyOrProcessSelectedBgModel() {
        if (_isRemovingBackground.value) {
            cancelBgRemoval()
            return
        }
        val available = bgModelRepository.models.value
        val chosenId = _selectedBgModelId.value
        val targetModel = available.firstOrNull { it.id == chosenId } ?: available.firstOrNull()
        if (targetModel == null && backgroundRemover is OnnxBackgroundRemover) {
            val msg = "No .onnx remover model loaded. Tap Import to add .zip or .onnx."
            _bgRemovalStatusText.value = msg
            _statusBanner.value = msg
            return
        }
        removeBackgroundFromSelectedObject(overrideModelId = targetModel?.id)
    }

    fun removeBackgroundFromSelectedObject(
        overrideModelId: String? = null
    ) {
        if (_isRemovingBackground.value && overrideModelId == null) return
        val doc = _document.value
        val selectedId = doc.selectedLayerId
        if (selectedId == null) {
            _statusBanner.value = "Please select an image on the canvas first"
            return
        }
        val selected = findLayerRecursive(doc.layers, selectedId)
        if (selected == null) {
            _statusBanner.value = "Please select an image on the canvas first"
            return
        }
        if (selected !is ImageLayer) {
            _statusBanner.value = "Selected object is not an image. Please select an image layer."
            return
        }
        if (selected.locked) {
            _statusBanner.value = "Selected layer is locked. Unlock it to remove background."
            return
        }

        val allModels = bgModelRepository.models.value
        if (allModels.isEmpty() && backgroundRemover is OnnxBackgroundRemover) {
            val msg = "No .onnx remover model loaded. Tap Import to add .zip or .onnx."
            _bgRemovalStatusText.value = msg
            _statusBanner.value = msg
            return
        }

        bgRemovalJob?.cancel()
        val targetLayer: ImageLayer = selected
        val docId = doc.id
        val sourceUri = targetLayer.originalBeforeBgRemoveUri ?: targetLayer.uriString
        val preChosenModel = allModels.firstOrNull { it.id == (overrideModelId ?: _selectedBgModelId.value) }
            ?: allModels.firstOrNull()
        if (preChosenModel != null && backgroundRemover is OnnxBackgroundRemover) {
            val mf = File(preChosenModel.filePath)
            if (!mf.exists() || !mf.isFile || !mf.canRead()) {
                _bgRemovalStatusText.value = "Not available in device"
                _statusBanner.value = "Not available in device"
                return
            }
        }
        val isWarmSession = preChosenModel != null &&
            (backgroundRemover as? OnnxBackgroundRemover)?.isSessionCached(preChosenModel) == true
        val estSourcePixels = targetLayer.originalWidth.coerceAtLeast(256).toLong() *
            targetLayer.originalHeight.coerceAtLeast(256).toLong()
        val startEpochMs = System.currentTimeMillis()
        val initialEstimatedTotalMs = bgInferenceTimeEstimator.estimateTotalDurationMs(
            model = preChosenModel,
            isSessionWarm = isWarmSession,
            sourcePixels = estSourcePixels
        ).coerceAtLeast(1000L)

        val job = viewModelScope.launch {
            _isRemovingBackground.value = true
            _statusBanner.value = "Removing background..."
            if (preChosenModel != null) {
                _selectedBgModelId.value = preChosenModel.id
                _runningBgModelId.value = preChosenModel.id
                _bgRemovalStatusText.value = "Processing..."
                _bgRemovalProgress.value = BgRemovalProgressState(
                    modelId = preChosenModel.id,
                    startEpochMs = startEpochMs,
                    estimatedTotalMs = initialEstimatedTotalMs,
                    elapsedMs = 0L
                )
            }
            val tickerJob = if (preChosenModel != null) {
                launch {
                    while (isActive) {
                        delay(250L)
                        val nowElapsed = (System.currentTimeMillis() - startEpochMs).coerceAtLeast(0L)
                        val prev = _bgRemovalProgress.value
                        if (prev != null && prev.modelId == preChosenModel.id) {
                            _bgRemovalProgress.value = prev.copy(elapsedMs = nowElapsed)
                        }
                    }
                }
            } else {
                null
            }
            try {
                val outcome = withContext(Dispatchers.Default) {
                    val sourceBitmap = try {
                        mediaManager.decodeFullResolutionBitmapWithExif(sourceUri)
                    } catch (_: OutOfMemoryError) {
                        mediaManager.decodeRgba8888Bitmap(sourceUri, maxDimension = 2048)
                    }
                        ?: _imageBitmaps.value[sourceUri]?.let {
                            if (!it.isRecycled) it.copy(Bitmap.Config.ARGB_8888, true) else null
                        }
                        ?: error("Unable to access the image of the selected layer.")

                    val cutoutBitmap: Bitmap
                    var usedModel: OnnxModelMetadata? = null
                    var qualityScore: Float? = null
                    var measuredColdLoadMs = 0L
                    var resolvedDynamicDims: Pair<Int, Int>? = null
                    try {
                        val chosenModel = preChosenModel
                        usedModel = chosenModel
                        val remover = backgroundRemover
                        if (chosenModel != null && remover is OnnxBackgroundRemover) {
                            val execRes = remover.predictForegroundMatteWithTiming(
                                sourceBitmap = sourceBitmap,
                                model = chosenModel,
                                onColdLoadMeasured = { coldMs ->
                                    if (coldMs > 0L) {
                                        val warmRunEstMs = bgInferenceTimeEstimator.estimateTotalDurationMs(
                                            model = chosenModel,
                                            isSessionWarm = true,
                                            sourcePixels = sourceBitmap.width.toLong() * sourceBitmap.height.toLong()
                                        )
                                        val prevProg = _bgRemovalProgress.value
                                        if (prevProg != null && prevProg.modelId == chosenModel.id) {
                                            val refinedTotal = (coldMs + warmRunEstMs).coerceAtLeast(1000L)
                                            _bgRemovalProgress.value = prevProg.copy(estimatedTotalMs = refinedTotal)
                                        }
                                    }
                                }
                            )
                            qualityScore = execRes.qualityScore
                            measuredColdLoadMs = execRes.coldLoadMs
                            resolvedDynamicDims = execRes.resolvedDynamicDims
                            cutoutBitmap = MatteCompositor.applyRefinedAlphaMaskToOriginal(sourceBitmap, execRes.matte)
                        } else {
                            val fallbackMeta = chosenModel ?: OnnxModelMetadata(
                                id = "imported:custom.onnx",
                                displayName = "Custom ONNX",
                                fileName = "custom.onnx"
                            )
                            val matte = remover.predictForegroundMatte(sourceBitmap, fallbackMeta)
                            cutoutBitmap = MatteCompositor.applySoftAlphaMaskToOriginal(sourceBitmap, matte)
                        }
                    } finally {
                        if (!sourceBitmap.isRecycled) {
                            sourceBitmap.recycle()
                        }
                    }

                    val baseName = targetLayer.name.ifBlank { "cutout" } + "_nobg"
                    val meta = mediaManager.saveBitmapLosslessToProjectMedia(
                        bitmap = cutoutBitmap,
                        projectId = docId,
                        namePrefix = baseName
                    )
                    if (usedModel != null) {
                        val totalDurationMs = (System.currentTimeMillis() - startEpochMs).coerceAtLeast(100L)
                        val infAndPostMs = (totalDurationMs - measuredColdLoadMs).coerceAtLeast(100L)
                        bgInferenceTimeEstimator.recordActualTiming(
                            model = usedModel,
                            coldLoadMs = measuredColdLoadMs,
                            inferenceAndPostMs = infAndPostMs
                        )
                        if (resolvedDynamicDims != null && (usedModel.inputWidth <= 0 || usedModel.inputHeight <= 0)) {
                            bgModelRepository.updateResolvedDimensions(
                                modelId = usedModel.id,
                                width = resolvedDynamicDims.first,
                                height = resolvedDynamicDims.second
                            )
                        }
                    }
                    Triple(meta, cutoutBitmap, usedModel to qualityScore)
                }

                val meta = outcome.first
                val cutoutBitmap = outcome.second
                val (usedModel, qualityScore) = outcome.third

                val decodedMap = _imageBitmaps.value.toMutableMap()
                decodedMap[meta.uriString] = cutoutBitmap
                _imageBitmaps.value = decodedMap

                commitChange { current ->
                    current.copy(
                        layers = mapLayerRecursive(current.layers, targetLayer.id) { l ->
                            if (l is ImageLayer) {
                                l.copy(
                                    uriString = meta.uriString,
                                    originalWidth = meta.width,
                                    originalHeight = meta.height,
                                    originalBeforeBgRemoveUri = sourceUri
                                )
                            } else l
                        }
                    )
                }

                _appliedBgModelId.value = usedModel?.id
                _lastBgQualityScore.value = qualityScore
                val usedName = usedModel?.displayName ?: "ONNX"
                _bgRemovalStatusText.value = "Active: $usedName"
                _statusBanner.value = "Background removed (${meta.width}×${meta.height}) • $usedName"
                (backgroundRemover as? OnnxBackgroundRemover)?.let { onnxRemover ->
                    _compatibilityReports.value = onnxRemover.compatibilityReports.value
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val chosenModel = preChosenModel
                val err = if (chosenModel != null) {
                    DynamicOnnxEngine.formatFriendlyOnnxError(t, chosenModel)
                } else {
                    t.message ?: "Background removal failed. Please try again."
                }
                _bgRemovalStatusText.value = err
                _statusBanner.value = err
            } finally {
                tickerJob?.cancel()
                if (bgRemovalJob === coroutineContext[Job]) {
                    _isRemovingBackground.value = false
                    _runningBgModelId.value = null
                    _bgRemovalProgress.value = null
                }
            }
        }
        bgRemovalJob = job
    }

    // =========================================================================
    // Draw Tool Mode, Brush Presets, Color Picker, Stabilizer & Canvas Strokes
    // =========================================================================

    fun enterDrawMode() {
        endTransformTransaction()
        if (_isInlineTextEditing.value) {
            if (_document.value.selectedLayerId == null && _draftText.value.isNotBlank()) {
                confirmTextBox()
            } else {
                _isInlineTextEditing.value = false
            }
        }
        _isEditingFillMedia.value = false
        _activeOutlineDetailMode.value = null
        _showLayersDrawer.value = false
        _showProjectsDrawer.value = false
        _eyedropperTarget.value = EyedropperTarget.NONE

        val selectedLayer = findLayerRecursive(_document.value.layers, _document.value.selectedLayerId)
        val resumeLayer = (selectedLayer as? ImageLayer)?.takeIf { it.isDrawingLayer }
        val existingBmp = resumeLayer?.let { _imageBitmaps.value[it.uriString] }

        if (resumeLayer != null && existingBmp != null && !existingBmp.isRecycled) {
            _activeDrawingLayerId.value = resumeLayer.id
            _activeDrawingBitmap.value = existingBmp.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            val freshBmp = createFreshDrawCanvasBitmap()
            _activeDrawingLayerId.value = UUID.randomUUID().toString()
            _activeDrawingBitmap.value = freshBmp
        }
        _document.value = _document.value.copy(
            selectedLayerId = null,
            selectionOrder = emptyList()
        )
        rawStrokePoints.clear()
        lastFilteredPoint = null
        _activeDrawStrokePoints.value = emptyList()
        preStrokeBitmapBackup?.recycle()
        preStrokeBitmapBackup = null
        _drawState.value = _drawState.value.copy(activePopup = DrawPopupPanel.NONE)
        _drawPreviewRevision.value += 1
        _activeToolDrawer.value = ToolDrawerTab.DRAW
    }

    private fun resetActiveDrawSession() {
        rawStrokePoints.clear()
        lastFilteredPoint = null
        _activeDrawStrokePoints.value = emptyList()
        preStrokeBitmapBackup?.recycle()
        preStrokeBitmapBackup = null
        _activeDrawingLayerId.value = null
        _activeDrawingBitmap.value = null
        _drawState.value = _drawState.value.copy(activePopup = DrawPopupPanel.NONE)
        _drawPreviewRevision.value += 1
    }

    private fun createFreshDrawCanvasBitmap(): Bitmap {
        val ratio = currentViewportAspectRatio()
        val (vpW, vpH) = _canvasViewportSizePx.value
        val maxEdge = maxOf(
            2800,
            (maxOf(vpW, vpH) * DrawEngine.OVERSCAN_FACTOR).roundToInt()
        ).coerceAtMost(3200)
        val (w, h) = if (ratio >= 1f) {
            maxEdge to (maxEdge / ratio).roundToInt().coerceIn(256, maxEdge)
        } else {
            (maxEdge * ratio).roundToInt().coerceIn(256, maxEdge) to maxEdge
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
        }
    }

    private fun fullCanvasDrawScale(bmpW: Int, bmpH: Int): Float {
        val ratio = bmpW.toFloat() / bmpH.coerceAtLeast(1).toFloat()
        return (maxOf(ratio, 1f / ratio) / 0.85f) * DrawEngine.OVERSCAN_FACTOR
    }

    private fun syncActiveDrawingBitmapFromDocument() {
        val layerId = _activeDrawingLayerId.value
        val layer = layerId?.let { findLayerRecursive(_document.value.layers, it) as? ImageLayer }
        val bmpFromLayer = layer?.let { _imageBitmaps.value[it.uriString] }
        if (bmpFromLayer != null && !bmpFromLayer.isRecycled) {
            _activeDrawingBitmap.value = bmpFromLayer.copy(Bitmap.Config.ARGB_8888, true)
        } else if (layer != null && layer.vectorStrokes.isNotEmpty()) {
            val w = layer.originalWidth.coerceAtLeast(64)
            val h = layer.originalHeight.coerceAtLeast(64)
            val reconstructed = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.TRANSPARENT)
            }
            DrawEngine.renderVectorStrokesToCanvas(
                canvas = Canvas(reconstructed),
                strokes = layer.vectorStrokes,
                dstRect = RectF(0f, 0f, w.toFloat(), h.toFloat())
            )
            _activeDrawingBitmap.value = reconstructed
        } else {
            val current = _activeDrawingBitmap.value
            if (current != null && !current.isRecycled) {
                val cleared = Bitmap.createBitmap(current.width, current.height, Bitmap.Config.ARGB_8888)
                cleared.eraseColor(Color.TRANSPARENT)
                _activeDrawingBitmap.value = cleared
            } else {
                _activeDrawingBitmap.value = createFreshDrawCanvasBitmap()
            }
        }
        _drawPreviewRevision.value += 1
    }

    fun setDrawToolMode(mode: DrawToolMode) {
        _drawState.value = _drawState.value.copy(
            toolMode = mode,
            activePopup = DrawPopupPanel.NONE
        )
    }

    fun selectDrawBrushPreset(preset: DrawBrushPreset) {
        _drawState.value = _drawState.value.copy(
            toolMode = DrawToolMode.BRUSH,
            preset = preset,
            brushSizePx = preset.defaultSizePx,
            activePopup = DrawPopupPanel.NONE
        )
    }

    fun setDrawBrushSize(sizePx: Float) {
        val clamped = ((sizePx * 10f).roundToInt() / 10f).coerceIn(1f, 120f)
        _drawState.value = _drawState.value.copy(brushSizePx = clamped)
    }

    fun setDrawBrushOpacity(opacity: Float) {
        _drawState.value = _drawState.value.copy(brushOpacity = opacity.coerceIn(0.01f, 1f))
    }

    fun setDrawColor(argbInt: Int, updatePrevious: Boolean = false) {
        val opaque = (argbInt or Color.BLACK)
        val cur = _drawState.value
        _drawState.value = cur.copy(
            previousColorArgb = if (updatePrevious) cur.brushColorArgb else cur.previousColorArgb,
            brushColorArgb = opaque
        )
    }

    fun commitDrawPreviousColorSnapshot() {
        val cur = _drawState.value
        _drawState.value = cur.copy(previousColorArgb = cur.brushColorArgb)
    }

    fun setDrawColorTab(tab: DrawColorTab) {
        _drawState.value = _drawState.value.copy(activeColorTab = tab)
    }

    fun toggleDrawPopup(panel: DrawPopupPanel) {
        val cur = _drawState.value
        val next = if (cur.activePopup == panel) DrawPopupPanel.NONE else panel
        val nextPrev = if (next == DrawPopupPanel.COLOR_PICKER) cur.brushColorArgb else cur.previousColorArgb
        _drawState.value = cur.copy(
            activePopup = next,
            previousColorArgb = nextPrev
        )
    }

    fun dismissDrawPopup() {
        _drawState.value = _drawState.value.copy(activePopup = DrawPopupPanel.NONE)
    }

    fun toggleDrawSlidersVisible() {
        val cur = _drawState.value
        _drawState.value = cur.copy(slidersVisible = !cur.slidersVisible)
    }

    fun updateDrawStabilizer(transform: (DrawStabilizerConfig) -> DrawStabilizerConfig) {
        val cur = _drawState.value
        val existing = cur.activeStabilizer
        val updated = transform(existing).let { cfg ->
            cfg.copy(
                constantLevel = cfg.constantLevel.coerceIn(0, 10),
                fastStrokesLevel = cfg.fastStrokesLevel.coerceIn(0, 10)
            )
        }
        val nextState = if (updated.setForCurrentBrush) {
            cur.copy(
                perBrushStabilizers = cur.perBrushStabilizers + (cur.preset to updated)
            )
        } else {
            val cleanedMap = cur.perBrushStabilizers - cur.preset
            cur.copy(
                globalStabilizer = updated.copy(setForCurrentBrush = false),
                perBrushStabilizers = cleanedMap
            )
        }
        _drawState.value = nextState
    }

    private fun mapViewportNormToBitmap(nx: Float, ny: Float, bmp: Bitmap): Pair<Float, Float> {
        val (vpW, vpH) = _canvasViewportSizePx.value.let {
            it.first.coerceAtLeast(1f) to it.second.coerceAtLeast(1f)
        }
        val existingLayer = _activeDrawingLayerId.value?.let {
            findLayerRecursive(_document.value.layers, it) as? ImageLayer
        }
        val cxPx = nx * vpW
        val cyPx = ny * vpH
        val imgRatio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
        val baseUnit = minOf(vpW, vpH)
        val boxWpx = if (imgRatio >= 1f) baseUnit * 0.85f else baseUnit * 0.85f * imgRatio
        val boxHpx = if (imgRatio >= 1f) baseUnit * 0.85f / imgRatio else baseUnit * 0.85f

        val layerOffsetX = existingLayer?.offsetXNorm ?: 0f
        val layerOffsetY = existingLayer?.offsetYNorm ?: 0f
        val layerScale = existingLayer?.scale ?: fullCanvasDrawScale(bmp.width, bmp.height)
        val layerStretchX = existingLayer?.stretchX ?: 1f
        val layerStretchY = existingLayer?.stretchY ?: 1f
        val layerRotDeg = existingLayer?.rotationDeg ?: 0f
        val flipH = existingLayer?.flipHorizontal ?: false
        val flipV = existingLayer?.flipVertical ?: false

        val dx = cxPx - (vpW * 0.5f + layerOffsetX * vpW)
        val dy = cyPx - (vpH * 0.5f + layerOffsetY * vpH)
        val rad = Math.toRadians(-layerRotDeg.toDouble())
        val rx = (dx * cos(rad) - dy * sin(rad)).toFloat()
        val ry = (dx * sin(rad) + dy * cos(rad)).toFloat()

        val effSx = (layerScale * layerStretchX).coerceAtLeast(0.01f) * if (flipH) -1f else 1f
        val effSy = (layerScale * layerStretchY).coerceAtLeast(0.01f) * if (flipV) -1f else 1f
        val lx = rx / effSx
        val ly = ry / effSy

        val bx = (lx / boxWpx.coerceAtLeast(1f) + 0.5f) * bmp.width
        val by = (ly / boxHpx.coerceAtLeast(1f) + 0.5f) * bmp.height
        return bx to by
    }

    fun computeDrawBitmapWidthScale(bmp: Bitmap): Float {
        val (vpW, vpH) = _canvasViewportSizePx.value.let {
            it.first.coerceAtLeast(1f) to it.second.coerceAtLeast(1f)
        }
        val existingLayer = _activeDrawingLayerId.value?.let {
            findLayerRecursive(_document.value.layers, it) as? ImageLayer
        }
        val imgRatio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
        val baseUnit = minOf(vpW, vpH)
        val boxWpx = if (imgRatio >= 1f) baseUnit * 0.85f else baseUnit * 0.85f * imgRatio
        val layerScale = existingLayer?.scale ?: fullCanvasDrawScale(bmp.width, bmp.height)
        val layerStretchX = existingLayer?.stretchX ?: 1f
        val renderedLayerWidthOnScreen = (boxWpx * abs(layerScale * layerStretchX)).coerceAtLeast(1f)
        val relScreenRatio = vpW / renderedLayerWidthOnScreen
        val longEdgeScale = maxOf(bmp.width, bmp.height) / 1080f
        return (longEdgeScale * relScreenRatio).coerceIn(0.15f, 8f)
    }

    fun onDrawStrokeStart(nx: Float, ny: Float) {
        if (_activeToolDrawer.value != ToolDrawerTab.DRAW) return
        if (_drawState.value.activePopup != DrawPopupPanel.NONE) {
            dismissDrawPopup()
        }
        val bmp = _activeDrawingBitmap.value ?: createFreshDrawCanvasBitmap().also {
            _activeDrawingBitmap.value = it
        }
        if (bmp.isRecycled) return
        preStrokeBitmapBackup?.recycle()
        preStrokeBitmapBackup = bmp.copy(Bitmap.Config.ARGB_8888, true)

        val (bx, by) = mapViewportNormToBitmap(nx, ny, bmp)
        val pt = DrawEngine.StrokePoint(bx, by, System.currentTimeMillis())
        rawStrokePoints.clear()
        rawStrokePoints.add(pt)
        lastFilteredPoint = pt
        _activeDrawStrokePoints.value = listOf(pt)
        _drawPreviewRevision.value += 1
    }

    fun onDrawStrokeMove(nx: Float, ny: Float) {
        if (_activeToolDrawer.value != ToolDrawerTab.DRAW) return
        val bmp = _activeDrawingBitmap.value ?: return
        if (bmp.isRecycled || rawStrokePoints.isEmpty()) return

        val (bx, by) = mapViewportNormToBitmap(nx, ny, bmp)
        val rawPt = DrawEngine.StrokePoint(bx, by, System.currentTimeMillis())
        rawStrokePoints.add(rawPt)

        val state = _drawState.value
        val stab = state.activeStabilizer
        val filtered = if (stab.method == DrawStabilizerMethod.REAL_TIME) {
            DrawEngine.filterRealtimePoint(rawPt, lastFilteredPoint, stab, state.preset)
        } else {
            rawPt
        }
        lastFilteredPoint = filtered
        val updated = _activeDrawStrokePoints.value + filtered
        _activeDrawStrokePoints.value = updated

        if (state.toolMode == DrawToolMode.ERASER) {
            val backup = preStrokeBitmapBackup
            if (backup != null && !backup.isRecycled) {
                bmp.eraseColor(Color.TRANSPARENT)
                Canvas(bmp).drawBitmap(backup, 0f, 0f, null)
            }
            DrawEngine.renderStrokeToCanvas(
                canvas = Canvas(bmp),
                points = updated,
                pointScale = 1f,
                widthScale = computeDrawBitmapWidthScale(bmp),
                toolMode = DrawToolMode.ERASER,
                preset = state.preset,
                brushSizePx = state.brushSizePx,
                opacity = state.brushOpacity,
                colorArgb = state.brushColorArgb
            )
        }
        _drawPreviewRevision.value += 1
    }

    fun onDrawStrokeCancel() {
        val backup = preStrokeBitmapBackup
        val bmp = _activeDrawingBitmap.value
        if (backup != null && !backup.isRecycled && bmp != null && !bmp.isRecycled) {
            bmp.eraseColor(Color.TRANSPARENT)
            Canvas(bmp).drawBitmap(backup, 0f, 0f, null)
        }
        backup?.recycle()
        preStrokeBitmapBackup = null
        rawStrokePoints.clear()
        lastFilteredPoint = null
        _activeDrawStrokePoints.value = emptyList()
        _drawPreviewRevision.value += 1
    }

    fun onDrawStrokeEnd() {
        if (_activeToolDrawer.value != ToolDrawerTab.DRAW) {
            onDrawStrokeCancel()
            return
        }
        val state = _drawState.value
        val rawPts = rawStrokePoints.toList()
        val livePts = _activeDrawStrokePoints.value
        rawStrokePoints.clear()
        lastFilteredPoint = null
        _activeDrawStrokePoints.value = emptyList()

        val bmp = _activeDrawingBitmap.value
        val backup = preStrokeBitmapBackup
        preStrokeBitmapBackup = null

        if (bmp == null || bmp.isRecycled || (rawPts.isEmpty() && livePts.isEmpty())) {
            backup?.recycle()
            return
        }

        val stab = state.activeStabilizer
        val basePts = if (stab.method == DrawStabilizerMethod.AFTER) {
            DrawEngine.smoothStrokePathAfter(rawPts.ifEmpty { livePts }, stab, state.preset)
        } else {
            livePts.ifEmpty { rawPts }
        }

        if (backup != null && !backup.isRecycled) {
            bmp.eraseColor(Color.TRANSPARENT)
            Canvas(bmp).drawBitmap(backup, 0f, 0f, null)
            backup.recycle()
        }

        val strokeWidthScale = computeDrawBitmapWidthScale(bmp)
        DrawEngine.renderStrokeToCanvas(
            canvas = Canvas(bmp),
            points = basePts,
            pointScale = 1f,
            widthScale = strokeWidthScale,
            toolMode = state.toolMode,
            preset = state.preset,
            brushSizePx = state.brushSizePx,
            opacity = state.brushOpacity,
            colorArgb = state.brushColorArgb
        )

        val recordedStroke = VectorDrawingStroke(
            points = basePts.map { VectorStrokePoint(it.x, it.y, it.timeMs) },
            toolMode = state.toolMode,
            preset = state.preset,
            brushSizePx = state.brushSizePx,
            widthScale = strokeWidthScale,
            opacity = state.brushOpacity,
            colorArgb = state.brushColorArgb,
            referenceWidth = bmp.width.toFloat(),
            referenceHeight = bmp.height.toFloat()
        )

        val snapshotBmp = bmp.copy(Bitmap.Config.ARGB_8888, false)
        val docId = _document.value.id
        val destFile = mediaManager.createProjectMediaPngFile(docId, "drawing")
        val uriString = destFile.absolutePath
        val layerId = _activeDrawingLayerId.value ?: UUID.randomUUID().toString()
        _activeDrawingLayerId.value = layerId

        val map = _imageBitmaps.value.toMutableMap()
        map[uriString] = snapshotBmp
        _imageBitmaps.value = map

        val defaultScale = fullCanvasDrawScale(snapshotBmp.width, snapshotBmp.height)
        commitChange { current ->
            val existing = findLayerRecursive(current.layers, layerId)
            val updatedLayers = if (existing is ImageLayer) {
                mapLayerRecursive(current.layers, layerId) { l ->
                    if (l is ImageLayer) {
                        l.copy(
                            uriString = uriString,
                            originalWidth = snapshotBmp.width,
                            originalHeight = snapshotBmp.height,
                            isDrawingLayer = true,
                            vectorStrokes = l.vectorStrokes + recordedStroke
                        )
                    } else l
                }
            } else {
                val newLayer = ImageLayer(
                    id = layerId,
                    name = "Drawing",
                    uriString = uriString,
                    originalWidth = snapshotBmp.width,
                    originalHeight = snapshotBmp.height,
                    scale = defaultScale,
                    isDrawingLayer = true,
                    vectorStrokes = listOf(recordedStroke)
                )
                current.layers + newLayer
            }
            current.copy(
                layers = updatedLayers,
                selectedLayerId = null,
                selectionOrder = emptyList()
            )
        }
        _drawPreviewRevision.value += 1

        viewModelScope.launch(Dispatchers.IO) {
            drawPersistMutex.withLock {
                runCatching {
                    mediaManager.writeBitmapPngToFile(snapshotBmp, destFile)
                }
            }
        }
    }

    // =========================================================================
    // Upper-Tab Interactive Layer Eraser Tool (Unrestricted Touch + Size/Opacity/Hardness)
    // =========================================================================

    fun openEraserWorkspace(
        density: Float = context.resources.displayMetrics.density.coerceAtLeast(1f)
    ) {
        endTransformTransaction()
        if (_isInlineTextEditing.value) {
            if (_document.value.selectedLayerId == null && _draftText.value.isNotBlank()) {
                confirmTextBox()
            } else {
                _isInlineTextEditing.value = false
            }
        }
        val selected = findLayerRecursive(_document.value.layers, _document.value.selectedLayerId) ?: return

        _isEditingFillMedia.value = false
        _activeOutlineDetailMode.value = null
        _showLayersDrawer.value = false
        _showProjectsDrawer.value = false
        _eyedropperTarget.value = EyedropperTarget.NONE
        resetActiveDrawSession()
        clearEraserSession()

        val targetBmp = renderUnmaskedLayerSnapshotForEraser(selected, _document.value, density)
        val outW = targetBmp.width.coerceAtLeast(32)
        val outH = targetBmp.height.coerceAtLeast(32)

        val existingMask = selected.eraseMaskUri?.takeIf { it.isNotBlank() }?.let { uri ->
            _imageBitmaps.value[uri]?.takeIf { !it.isRecycled }
                ?: if (uri.startsWith("/")) BitmapFactory.decodeFile(uri) else null
        }
        val maskBmp = if (existingMask != null && !existingMask.isRecycled) {
            Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888).apply {
                val c = Canvas(this)
                c.drawBitmap(
                    existingMask,
                    null,
                    RectF(0f, 0f, outW.toFloat(), outH.toFloat()),
                    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
                )
            }
        } else {
            EraserEngine.createOpaqueMaskBitmap(outW, outH)
        }

        _eraserTargetBitmap.value = targetBmp
        _eraserMaskBitmap.value = maskBmp
        _eraserState.value = _eraserState.value.copy(
            layerId = selected.id,
            flipHorizontal = selected.flipHorizontal,
            flipVertical = selected.flipVertical,
            canUndo = false,
            canRedo = false,
            previewRevision = _eraserState.value.previewRevision + 1,
            isBgRemoveRefinement = false,
            bgSourceUri = null,
            returnToTabName = ToolDrawerTab.NONE.name
        )
        _activeToolDrawer.value = ToolDrawerTab.ERASER
    }

    private fun resolveBitmapSync(uri: String?): Bitmap? {
        if (uri.isNullOrBlank()) return null
        _imageBitmaps.value[uri]?.takeIf { !it.isRecycled }?.let { return it }
        if (uri.startsWith("/")) {
            return BitmapFactory.decodeFile(uri)
        }
        return runCatching {
            context.contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()
    }

    fun openBgRemoveEraserWorkspace(
        density: Float = context.resources.displayMetrics.density.coerceAtLeast(1f)
    ) {
        endTransformTransaction()
        if (_isInlineTextEditing.value) {
            if (_document.value.selectedLayerId == null && _draftText.value.isNotBlank()) {
                confirmTextBox()
            } else {
                _isInlineTextEditing.value = false
            }
        }
        val selected = findLayerRecursive(_document.value.layers, _document.value.selectedLayerId)
            as? ImageLayer ?: return
        val sourceUri = selected.originalBeforeBgRemoveUri?.takeIf { it.isNotBlank() } ?: selected.uriString
        val sourceBmp = resolveBitmapSync(sourceUri) ?: return
        val cutoutBmp = resolveBitmapSync(selected.uriString) ?: sourceBmp

        _isEditingFillMedia.value = false
        _activeOutlineDetailMode.value = null
        _showLayersDrawer.value = false
        _showProjectsDrawer.value = false
        _eyedropperTarget.value = EyedropperTarget.NONE
        resetActiveDrawSession()
        clearEraserSession()

        val (vpW, vpH) = _canvasViewportSizePx.value.let {
            it.first.coerceAtLeast(360f) to it.second.coerceAtLeast(360f)
        }
        val baseUnitPx = minOf(vpW, vpH)
        val cropNorm = selected.crop.normalized()
        val cropSrcW = ((cropNorm.right - cropNorm.left) * sourceBmp.width).roundToInt().coerceAtLeast(1)
        val cropSrcH = ((cropNorm.bottom - cropNorm.top) * sourceBmp.height).roundToInt().coerceAtLeast(1)
        val imgRatio = cropSrcW.toFloat() / cropSrcH.toFloat()
        val nomW = ((if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio) * selected.stretchX.coerceIn(0.15f, 4f)).coerceAtLeast(24f)
        val nomH = ((if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f) * selected.stretchY.coerceIn(0.15f, 4f)).coerceAtLeast(24f)

        val padW = nomW * EraserEngine.MASK_PAD_RATIO
        val padH = nomH * EraserEngine.MASK_PAD_RATIO
        val renderScale = (1800f / maxOf(padW, padH).coerceAtLeast(1f)).coerceIn(0.4f, 4.0f)
        val outW = (padW * renderScale).roundToInt().coerceIn(64, 2200)
        val outH = (padH * renderScale).roundToInt().coerceIn(64, 2200)

        val innerW = outW / EraserEngine.MASK_PAD_RATIO
        val innerH = outH / EraserEngine.MASK_PAD_RATIO
        val innerDst = RectF(
            (outW - innerW) * 0.5f,
            (outH - innerH) * 0.5f,
            (outW + innerW) * 0.5f,
            (outH + innerH) * 0.5f
        )

        // Target preview displays original pre-BG-removal pixels so Restore reveals original photo areas
        val targetBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val tc = Canvas(targetBmp)
        val srcRect = android.graphics.Rect(
            (cropNorm.left * sourceBmp.width).roundToInt().coerceIn(0, (sourceBmp.width - 1).coerceAtLeast(0)),
            (cropNorm.top * sourceBmp.height).roundToInt().coerceIn(0, (sourceBmp.height - 1).coerceAtLeast(0)),
            (cropNorm.right * sourceBmp.width).roundToInt().coerceIn(1, sourceBmp.width.coerceAtLeast(1)),
            (cropNorm.bottom * sourceBmp.height).roundToInt().coerceIn(1, sourceBmp.height.coerceAtLeast(1))
        )
        val targetPaint = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG
        ).apply {
            if (!selected.adjustments.isIdentity()) {
                colorFilter = android.graphics.ColorMatrixColorFilter(
                    MediaStorageManager.buildColorMatrix(selected.adjustments)
                )
            }
        }
        tc.drawBitmap(sourceBmp, srcRect, innerDst, targetPaint)

        // Initial mask matches current BG-removed cutout alpha (plus any prior erase mask)
        val maskBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val mc = Canvas(maskBmp)
        val cutCropRect = android.graphics.Rect(
            (cropNorm.left * cutoutBmp.width).roundToInt().coerceIn(0, (cutoutBmp.width - 1).coerceAtLeast(0)),
            (cropNorm.top * cutoutBmp.height).roundToInt().coerceIn(0, (cutoutBmp.height - 1).coerceAtLeast(0)),
            (cropNorm.right * cutoutBmp.width).roundToInt().coerceIn(1, cutoutBmp.width.coerceAtLeast(1)),
            (cropNorm.bottom * cutoutBmp.height).roundToInt().coerceIn(1, cutoutBmp.height.coerceAtLeast(1))
        )
        val whiteAlphaPaint = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG
        ).apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(
                floatArrayOf(
                    0f, 0f, 0f, 0f, 255f,
                    0f, 0f, 0f, 0f, 255f,
                    0f, 0f, 0f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        mc.drawBitmap(cutoutBmp, cutCropRect, innerDst, whiteAlphaPaint)

        val existingMask = selected.eraseMaskUri?.takeIf { it.isNotBlank() }?.let { resolveBitmapSync(it) }
        if (existingMask != null && !existingMask.isRecycled) {
            val mulPaint = android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG
            ).apply {
                xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            mc.drawBitmap(existingMask, null, RectF(0f, 0f, outW.toFloat(), outH.toFloat()), mulPaint)
        }

        _eraserTargetBitmap.value = targetBmp
        _eraserMaskBitmap.value = maskBmp
        _eraserState.value = _eraserState.value.copy(
            layerId = selected.id,
            flipHorizontal = selected.flipHorizontal,
            flipVertical = selected.flipVertical,
            canUndo = false,
            canRedo = false,
            previewRevision = _eraserState.value.previewRevision + 1,
            isBgRemoveRefinement = true,
            bgSourceUri = sourceUri,
            returnToTabName = ToolDrawerTab.REMOVE.name
        )
        _activeToolDrawer.value = ToolDrawerTab.ERASER
    }

    fun setEraserMode(mode: EraserMode) {
        _eraserState.value = _eraserState.value.copy(mode = mode)
    }

    fun setEraserSize(sizePx: Float) {
        val clamped = sizePx.coerceIn(1f, 150f)
        _eraserState.value = _eraserState.value.copy(sizePx = clamped)
    }

    fun setEraserOpacity(opacityPct: Float) {
        val clamped = opacityPct.coerceIn(1f, 100f)
        _eraserState.value = _eraserState.value.copy(opacityPct = clamped)
    }

    fun setEraserHardness(hardnessPct: Float) {
        val clamped = hardnessPct.coerceIn(0f, 100f)
        _eraserState.value = _eraserState.value.copy(hardnessPct = clamped)
    }

    fun onEraserStrokeStart(maskX: Float, maskY: Float, maskRadiusPx: Float) {
        if (_activeToolDrawer.value != ToolDrawerTab.ERASER) return
        val mask = _eraserMaskBitmap.value ?: return
        if (mask.isRecycled) return

        eraserPreStrokeMask?.recycle()
        eraserPreStrokeMask = mask.copy(Bitmap.Config.ARGB_8888, false)
        eraserStrokeCoverage?.recycle()
        val cov = EraserEngine.createBlankCoverageBitmap(mask.width, mask.height)
        val covCanvas = Canvas(cov)
        eraserStrokeCoverage = cov
        eraserStrokeCoverageCanvas = covCanvas
        eraserLastPt = maskX to maskY

        EraserEngine.stampBrushCoverageSegment(
            coverageCanvas = covCanvas,
            x0 = maskX,
            y0 = maskY,
            x1 = maskX,
            y1 = maskY,
            radiusPx = maskRadiusPx,
            hardnessPct = _eraserState.value.hardnessPct
        )
        val pre = eraserPreStrokeMask ?: return
        EraserEngine.compositeStrokeOntoMask(
            targetMask = mask,
            preStrokeBackup = pre,
            coverageMask = cov,
            mode = _eraserState.value.mode,
            opacityPct = _eraserState.value.opacityPct
        )
        _eraserState.value = _eraserState.value.copy(
            previewRevision = _eraserState.value.previewRevision + 1
        )
    }

    fun onEraserStrokeMove(maskX: Float, maskY: Float, maskRadiusPx: Float) {
        if (_activeToolDrawer.value != ToolDrawerTab.ERASER) return
        val mask = _eraserMaskBitmap.value ?: return
        val pre = eraserPreStrokeMask ?: return
        val cov = eraserStrokeCoverage ?: return
        val covCanvas = eraserStrokeCoverageCanvas ?: return
        if (mask.isRecycled || pre.isRecycled || cov.isRecycled) return

        val last = eraserLastPt ?: (maskX to maskY)
        EraserEngine.stampBrushCoverageSegment(
            coverageCanvas = covCanvas,
            x0 = last.first,
            y0 = last.second,
            x1 = maskX,
            y1 = maskY,
            radiusPx = maskRadiusPx,
            hardnessPct = _eraserState.value.hardnessPct
        )
        eraserLastPt = maskX to maskY
        EraserEngine.compositeStrokeOntoMask(
            targetMask = mask,
            preStrokeBackup = pre,
            coverageMask = cov,
            mode = _eraserState.value.mode,
            opacityPct = _eraserState.value.opacityPct
        )
        _eraserState.value = _eraserState.value.copy(
            previewRevision = _eraserState.value.previewRevision + 1
        )
    }

    fun onEraserStrokeEnd() {
        val pre = eraserPreStrokeMask
        val cov = eraserStrokeCoverage
        eraserPreStrokeMask = null
        eraserStrokeCoverage = null
        eraserStrokeCoverageCanvas = null
        eraserLastPt = null
        cov?.recycle()

        if (pre != null && !pre.isRecycled) {
            eraserUndoMasks.addLast(pre)
            if (eraserUndoMasks.size > 25) {
                eraserUndoMasks.removeFirst().recycle()
            }
            while (eraserRedoMasks.isNotEmpty()) {
                eraserRedoMasks.removeLast().recycle()
            }
            _eraserState.value = _eraserState.value.copy(
                canUndo = eraserUndoMasks.isNotEmpty(),
                canRedo = false,
                previewRevision = _eraserState.value.previewRevision + 1
            )
        }
    }

    fun cancelActiveEraserStroke() {
        val pre = eraserPreStrokeMask
        val cov = eraserStrokeCoverage
        val mask = _eraserMaskBitmap.value
        if (pre != null && !pre.isRecycled && mask != null && !mask.isRecycled) {
            val c = Canvas(mask)
            c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            c.drawBitmap(pre, 0f, 0f, null)
        }
        eraserPreStrokeMask = null
        eraserStrokeCoverage = null
        eraserStrokeCoverageCanvas = null
        eraserLastPt = null
        pre?.recycle()
        cov?.recycle()
        _eraserState.value = _eraserState.value.copy(
            previewRevision = _eraserState.value.previewRevision + 1
        )
    }

    fun invertEraserMask() {
        if (_activeToolDrawer.value != ToolDrawerTab.ERASER) return
        val mask = _eraserMaskBitmap.value ?: return
        if (mask.isRecycled) return
        onEraserStrokeEnd()
        eraserUndoMasks.addLast(mask.copy(Bitmap.Config.ARGB_8888, false))
        if (eraserUndoMasks.size > 25) {
            eraserUndoMasks.removeFirst().recycle()
        }
        while (eraserRedoMasks.isNotEmpty()) {
            eraserRedoMasks.removeLast().recycle()
        }
        EraserEngine.invertMaskAlpha(mask)
        _eraserState.value = _eraserState.value.copy(
            canUndo = eraserUndoMasks.isNotEmpty(),
            canRedo = false,
            previewRevision = _eraserState.value.previewRevision + 1
        )
    }

    fun undoEraserStroke() {
        if (_activeToolDrawer.value != ToolDrawerTab.ERASER) return
        onEraserStrokeEnd()
        val mask = _eraserMaskBitmap.value ?: return
        if (mask.isRecycled || eraserUndoMasks.isEmpty()) return
        eraserRedoMasks.addLast(mask.copy(Bitmap.Config.ARGB_8888, false))
        val prev = eraserUndoMasks.removeLast()
        val c = Canvas(mask)
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        c.drawBitmap(prev, 0f, 0f, null)
        prev.recycle()
        _eraserState.value = _eraserState.value.copy(
            canUndo = eraserUndoMasks.isNotEmpty(),
            canRedo = eraserRedoMasks.isNotEmpty(),
            previewRevision = _eraserState.value.previewRevision + 1
        )
    }

    fun redoEraserStroke() {
        if (_activeToolDrawer.value != ToolDrawerTab.ERASER) return
        onEraserStrokeEnd()
        val mask = _eraserMaskBitmap.value ?: return
        if (mask.isRecycled || eraserRedoMasks.isEmpty()) return
        eraserUndoMasks.addLast(mask.copy(Bitmap.Config.ARGB_8888, false))
        val next = eraserRedoMasks.removeLast()
        val c = Canvas(mask)
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        c.drawBitmap(next, 0f, 0f, null)
        next.recycle()
        _eraserState.value = _eraserState.value.copy(
            canUndo = eraserUndoMasks.isNotEmpty(),
            canRedo = eraserRedoMasks.isNotEmpty(),
            previewRevision = _eraserState.value.previewRevision + 1
        )
    }

    fun cancelEraserWorkspace() {
        val returnTab = runCatching { ToolDrawerTab.valueOf(_eraserState.value.returnToTabName) }
            .getOrDefault(ToolDrawerTab.NONE)
        clearEraserSession()
        if (_activeToolDrawer.value == ToolDrawerTab.ERASER) {
            _activeToolDrawer.value = returnTab
        }
    }

    fun commitEraserWorkspace() {
        onEraserStrokeEnd()
        val stateSnapshot = _eraserState.value
        val layerId = stateSnapshot.layerId
        val mask = _eraserMaskBitmap.value
        val returnTab = runCatching { ToolDrawerTab.valueOf(stateSnapshot.returnToTabName) }
            .getOrDefault(ToolDrawerTab.NONE)
        if (layerId == null || mask == null || mask.isRecycled) {
            cancelEraserWorkspace()
            return
        }

        if (stateSnapshot.isBgRemoveRefinement) {
            val targetLayer = findLayerRecursive(_document.value.layers, layerId) as? ImageLayer
            val bgSourceUri = stateSnapshot.bgSourceUri ?: targetLayer?.uriString
            val sourceBmp = targetLayer?.let { resolveBitmapSync(bgSourceUri) }
            val cutoutBmp = targetLayer?.let { resolveBitmapSync(it.uriString) }
            if (targetLayer != null && sourceBmp != null && !sourceBmp.isRecycled) {
                val maskSnap = mask.copy(Bitmap.Config.ARGB_8888, false)
                val mw = maskSnap.width.toFloat()
                val mh = maskSnap.height.toFloat()
                val innerW = mw / EraserEngine.MASK_PAD_RATIO
                val innerH = mh / EraserEngine.MASK_PAD_RATIO
                val innerRect = android.graphics.Rect(
                    ((mw - innerW) * 0.5f).roundToInt().coerceIn(0, (maskSnap.width - 1).coerceAtLeast(0)),
                    ((mh - innerH) * 0.5f).roundToInt().coerceIn(0, (maskSnap.height - 1).coerceAtLeast(0)),
                    ((mw + innerW) * 0.5f).roundToInt().coerceIn(1, maskSnap.width.coerceAtLeast(1)),
                    ((mh + innerH) * 0.5f).roundToInt().coerceIn(1, maskSnap.height.coerceAtLeast(1))
                )

                val cropNorm = targetLayer.crop.normalized()
                val outW = sourceBmp.width.coerceAtLeast(1)
                val outH = sourceBmp.height.coerceAtLeast(1)
                val flattened = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                val fc = Canvas(flattened)
                val dstInPaint = android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG
                ).apply {
                    xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                }

                if (cropNorm.isFull()) {
                    fc.drawBitmap(sourceBmp, 0f, 0f, null)
                    fc.drawBitmap(maskSnap, innerRect, RectF(0f, 0f, outW.toFloat(), outH.toFloat()), dstInPaint)
                } else {
                    if (cutoutBmp != null && !cutoutBmp.isRecycled) {
                        fc.drawBitmap(cutoutBmp, null, RectF(0f, 0f, outW.toFloat(), outH.toFloat()), null)
                    }
                    val srcCropRect = android.graphics.Rect(
                        (cropNorm.left * outW).roundToInt().coerceIn(0, (outW - 1).coerceAtLeast(0)),
                        (cropNorm.top * outH).roundToInt().coerceIn(0, (outH - 1).coerceAtLeast(0)),
                        (cropNorm.right * outW).roundToInt().coerceIn(1, outW.coerceAtLeast(1)),
                        (cropNorm.bottom * outH).roundToInt().coerceIn(1, outH.coerceAtLeast(1))
                    )
                    val dstCropRectF = RectF(srcCropRect)
                    val clearPaint = android.graphics.Paint().apply {
                        xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                    }
                    fc.drawRect(dstCropRectF, clearPaint)
                    val saveId = fc.saveLayer(dstCropRectF, null)
                    fc.drawBitmap(sourceBmp, srcCropRect, dstCropRectF, null)
                    fc.drawBitmap(maskSnap, innerRect, dstCropRectF, dstInPaint)
                    fc.restoreToCount(saveId)
                }
                maskSnap.recycle()

                val baseName = targetLayer.name.ifBlank { "cutout" } + "_refined"
                val destFile = mediaManager.createProjectMediaPngFile(_document.value.id, baseName)
                val refinedUri = destFile.absolutePath

                val map = _imageBitmaps.value.toMutableMap()
                map[refinedUri] = flattened
                _imageBitmaps.value = map

                commitChange { current ->
                    current.copy(
                        layers = mapLayerRecursive(current.layers, layerId) { layer ->
                            if (layer is ImageLayer) {
                                layer.copy(
                                    uriString = refinedUri,
                                    originalWidth = flattened.width,
                                    originalHeight = flattened.height,
                                    eraseMaskUri = null
                                )
                            } else layer
                        }
                    )
                }

                viewModelScope.launch(Dispatchers.IO) {
                    eraserPersistMutex.withLock {
                        runCatching {
                            mediaManager.writeBitmapPngToFile(flattened, destFile)
                        }
                    }
                }
            }

            clearEraserSession()
            if (_activeToolDrawer.value == ToolDrawerTab.ERASER) {
                _activeToolDrawer.value = returnTab
            }
            return
        }

        if (EraserEngine.isMaskAllOpaque(mask)) {
            commitChange { current ->
                current.copy(
                    layers = mapLayerRecursive(current.layers, layerId) { it.withEraseMask(null) }
                )
            }
        } else {
            val maskSnap = mask.copy(Bitmap.Config.ARGB_8888, false)
            val destFile = mediaManager.createProjectMediaPngFile(_document.value.id, "erase_mask")
            val maskUri = destFile.absolutePath

            val map = _imageBitmaps.value.toMutableMap()
            map[maskUri] = maskSnap
            _imageBitmaps.value = map

            commitChange { current ->
                current.copy(
                    layers = mapLayerRecursive(current.layers, layerId) { it.withEraseMask(maskUri) }
                )
            }

            viewModelScope.launch(Dispatchers.IO) {
                eraserPersistMutex.withLock {
                    runCatching {
                        mediaManager.writeBitmapPngToFile(maskSnap, destFile)
                    }
                }
            }
        }

        clearEraserSession()
        if (_activeToolDrawer.value == ToolDrawerTab.ERASER) {
            _activeToolDrawer.value = returnTab
        }
    }

    private fun clearEraserSession() {
        val oldTarget = _eraserTargetBitmap.value
        val oldMask = _eraserMaskBitmap.value
        _eraserTargetBitmap.value = null
        _eraserMaskBitmap.value = null
        eraserPreStrokeMask?.recycle()
        eraserPreStrokeMask = null
        eraserStrokeCoverage?.recycle()
        eraserStrokeCoverage = null
        eraserStrokeCoverageCanvas = null
        eraserLastPt = null
        while (eraserUndoMasks.isNotEmpty()) {
            eraserUndoMasks.removeLast().recycle()
        }
        while (eraserRedoMasks.isNotEmpty()) {
            eraserRedoMasks.removeLast().recycle()
        }
        oldTarget?.recycle()
        oldMask?.recycle()
        _eraserState.value = _eraserState.value.copy(
            layerId = null,
            canUndo = false,
            canRedo = false,
            isBgRemoveRefinement = false,
            bgSourceUri = null,
            returnToTabName = ToolDrawerTab.NONE.name
        )
    }

    private fun renderUnmaskedLayerSnapshotForEraser(
        layer: EditorLayer,
        doc: ProjectDocument,
        density: Float
    ): Bitmap {
        val (vpW, vpH) = _canvasViewportSizePx.value.let {
            it.first.coerceAtLeast(360f) to it.second.coerceAtLeast(360f)
        }
        val baseUnitPx = minOf(vpW, vpH)
        val cachedBitmaps = _imageBitmaps.value

        fun resolveBitmap(uri: String?): Bitmap? {
            if (uri.isNullOrBlank()) return null
            return cachedBitmaps[uri]?.takeIf { !it.isRecycled }
                ?: resolveBitmapSync(uri)
        }

        val (nomW, nomH) = when (layer) {
            is ImageLayer -> {
                val bmp = resolveBitmap(layer.uriString)
                if (bmp != null) {
                    val cropNorm = layer.crop.normalized()
                    val cw = ((cropNorm.right - cropNorm.left) * bmp.width).coerceAtLeast(1f)
                    val ch = ((cropNorm.bottom - cropNorm.top) * bmp.height).coerceAtLeast(1f)
                    val ratio = cw / ch
                    val dw = if (ratio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * ratio
                    val dh = if (ratio >= 1f) baseUnitPx * 0.85f / ratio else baseUnitPx * 0.85f
                    dw.coerceAtLeast(24f) to dh.coerceAtLeast(24f)
                } else {
                    (baseUnitPx * 0.85f) to (baseUnitPx * 0.85f)
                }
            }
            is TextLayer -> {
                val effPx = layer.fontSizeSp * density
                val maxBoxW = (vpW * 0.92f).coerceAtLeast(64f)
                val exactWrapPx = layer.wrapWidthNorm?.let { (it * vpW).coerceIn(24f, maxBoxW) }
                val measured = fontRenderEngine.measureTextLayerBounds(
                    layer = layer.copy(opacity = 1f),
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    exactWrapWidthPx = exactWrapPx
                )
                measured.widthPx.coerceAtLeast(48f) to measured.heightPx.coerceAtLeast(48f)
            }
            is GroupLayer -> {
                val gm = LayerEffectsHelper.computeGroupBoxMetrics(
                    group = layer,
                    canvasWpx = vpW,
                    canvasHpx = vpH,
                    baseUnitPx = baseUnitPx,
                    density = density,
                    fontRenderEngine = fontRenderEngine,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    imageSizeProvider = { img ->
                        val b = resolveBitmap(img.uriString)
                        (b?.width ?: img.originalWidth.coerceAtLeast(1)) to (b?.height ?: img.originalHeight.coerceAtLeast(1))
                    },
                    imageOpaqueNormProvider = { img ->
                        resolveBitmap(img.uriString)?.let { b ->
                            LayerEffectsHelper.computeTightOpaqueBoundsNorm(b, img.crop.normalized(), img.cropShape)
                        }
                    }
                )
                gm.boxW.coerceAtLeast(48f) to gm.boxH.coerceAtLeast(48f)
            }
        }

        val effStretchX = layer.stretchX.coerceIn(0.15f, 4f)
        val effStretchY = layer.stretchY.coerceIn(0.15f, 4f)
        val dispNomW = (nomW * effStretchX).coerceAtLeast(24f)
        val dispNomH = (nomH * effStretchY).coerceAtLeast(24f)
        val padW = dispNomW * EraserEngine.MASK_PAD_RATIO
        val padH = dispNomH * EraserEngine.MASK_PAD_RATIO
        val renderScale = (1800f / maxOf(padW, padH).coerceAtLeast(1f)).coerceIn(0.35f, 4.0f)
        val outW = (padW * renderScale).roundToInt().coerceIn(32, 2200)
        val outH = (padH * renderScale).roundToInt().coerceIn(32, 2200)
        val actualRenderScale = minOf(outW.toFloat() / padW.coerceAtLeast(1f), outH.toFloat() / padH.coerceAtLeast(1f))
        val outBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBmp)
        canvas.translate(outW * 0.5f, outH * 0.5f)
        canvas.scale(actualRenderScale * effStretchX, actualRenderScale * effStretchY)

        fun drawImageUnmaskedOrMasked(
            imgLayer: ImageLayer,
            alphaInt: Int,
            applyEraseMask: Boolean
        ) {
            val bmp = resolveBitmap(imgLayer.uriString) ?: return
            val cropNorm = imgLayer.crop.normalized()
            val srcW = ((cropNorm.right - cropNorm.left) * bmp.width).roundToInt().coerceAtLeast(1)
            val srcH = ((cropNorm.bottom - cropNorm.top) * bmp.height).roundToInt().coerceAtLeast(1)
            val imgRatio = srcW.toFloat() / srcH.toFloat()
            val drawW = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
            val drawH = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f

            val srcRect = android.graphics.Rect(
                (cropNorm.left * bmp.width).roundToInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0)),
                (cropNorm.top * bmp.height).roundToInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0)),
                (cropNorm.right * bmp.width).roundToInt().coerceIn(1, bmp.width.coerceAtLeast(1)),
                (cropNorm.bottom * bmp.height).roundToInt().coerceIn(1, bmp.height.coerceAtLeast(1))
            )
            val prepMax = 1800
            val pScale = minOf(1f, prepMax.toFloat() / maxOf(srcW, srcH).coerceAtLeast(1))
            val pw = (srcW * pScale).roundToInt().coerceIn(16, prepMax)
            val ph = (srcH * pScale).roundToInt().coerceIn(16, prepMax)
            val prepared = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
            val pc = Canvas(prepared)
            val prepDst = RectF(0f, 0f, pw.toFloat(), ph.toFloat())
            if (imgLayer.cropShape == com.example.model.ImageCropShape.CIRCLE) {
                val oval = android.graphics.Path().apply { addOval(prepDst, android.graphics.Path.Direction.CW) }
                pc.clipPath(oval)
            }
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                if (!imgLayer.adjustments.isIdentity()) {
                    colorFilter = android.graphics.ColorMatrixColorFilter(
                        MediaStorageManager.buildColorMatrix(imgLayer.adjustments)
                    )
                }
            }
            if (imgLayer.tintColorArgb != null) {
                val save = pc.saveLayer(prepDst, null)
                pc.drawBitmap(bmp, srcRect, prepDst, paint)
                val tintPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = imgLayer.tintColorArgb.toInt()
                    xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                }
                pc.drawRect(prepDst, tintPaint)
                pc.restoreToCount(save)
            } else {
                pc.drawBitmap(bmp, srcRect, prepDst, paint)
            }
            HslColorProcessor.applyHslAdjustmentsIfNeeded(prepared, imgLayer.adjustments)
            if (imgLayer.adjustments.vignette > 0.01f) {
                val radius = maxOf(prepDst.width(), prepDst.height()) * 0.72f
                val edgeAlpha = (imgLayer.adjustments.vignette.coerceIn(0f, 1f) * 0.8f * 255f).roundToInt().coerceIn(0, 255)
                val vigPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.RadialGradient(
                        prepDst.centerX(),
                        prepDst.centerY(),
                        radius,
                        intArrayOf(Color.TRANSPARENT, Color.argb(edgeAlpha / 3, 0, 0, 0), Color.argb(edgeAlpha, 0, 0, 0)),
                        floatArrayOf(0.45f, 0.76f, 1f),
                        android.graphics.Shader.TileMode.CLAMP
                    )
                }
                pc.drawRect(prepDst, vigPaint)
            }

            val fillMediaBmp = resolveBitmap(imgLayer.fillStyle.fillMediaUri)
            val effectScale = (900f / maxOf(drawW, drawH).coerceAtLeast(1f)).coerceIn(0.6f, 2.5f)
            val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                sourceBmp = prepared,
                fillStyle = imgLayer.fillStyle,
                fillMediaBmp = fillMediaBmp,
                effectStyle = imgLayer.effectStyle,
                applyOuterStrokeAndShadow = true,
                effectScale = effectScale
            )
            if (eff.bitmap !== prepared) prepared.recycle()
            val prX = (eff.bitmap.width.toFloat() / pw.toFloat()).coerceAtLeast(1f)
            val prY = (eff.bitmap.height.toFloat() / ph.toFloat()).coerceAtLeast(1f)
            val finalImg = if (applyEraseMask) {
                LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                    sourceBmp = eff.bitmap,
                    eraseMaskBmp = resolveBitmap(imgLayer.eraseMaskUri),
                    padRatioX = prX,
                    padRatioY = prY,
                    recycleSourceOnReplace = true
                )
            } else eff.bitmap

            canvas.save()
            canvas.translate(-drawW * 0.5f, -drawH * 0.5f)
            if (!imgLayer.effectiveLiveCrop.isFull()) {
                val bounds = LayerTransformMatrix.computeMeshBoundingBox(drawW, drawH, imgLayer.transform3D)
                LayerEffectsHelper.clipLiveCropRect(canvas, imgLayer.effectiveLiveCrop, bounds)
            }
            LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                canvas = canvas,
                bmp = finalImg,
                boxW = drawW,
                boxH = drawH,
                transform3D = imgLayer.transform3D,
                blendMode = LayerBlendMode.NORMAL,
                alphaInt = alphaInt,
                padRatioX = prX,
                padRatioY = prY
            )
            canvas.restore()
            finalImg.recycle()
        }

        fun drawTextUnmaskedOrMasked(
            textLayer: TextLayer,
            alphaInt: Int,
            applyEraseMask: Boolean
        ) {
            if (textLayer.text.isEmpty()) return
            val effPx = textLayer.fontSizeSp * density
            val maxBoxW = (vpW * 0.92f).coerceAtLeast(64f)
            val exactWrapPx = textLayer.wrapWidthNorm?.let { (it * vpW).coerceIn(24f, maxBoxW) }
            val measured = fontRenderEngine.measureTextLayerBounds(
                layer = textLayer.copy(opacity = 1f),
                effectiveFontSizePx = effPx,
                maxWidthPx = maxBoxW,
                emojiSourceMode = doc.emojiSourceMode,
                appEmojiFontId = doc.appEmojiFontId,
                exactWrapWidthPx = exactWrapPx
            )
            val boxW = measured.widthPx.coerceAtLeast(48f)
            val boxH = measured.heightPx.coerceAtLeast(48f)
            val texScale = minOf(2.4f, 1600f / maxOf(boxW, boxH).coerceAtLeast(1f)).coerceAtLeast(0.5f)
            val fillMediaBmp = resolveBitmap(textLayer.fillStyle.fillMediaUri)
            val finalTxt: Bitmap
            val prX: Float
            val prY: Float
            if (!textLayer.effectiveLiveCrop.isFull()) {
                val croppedRes = LayerEffectsHelper.renderCroppedTextWithOuterEffects(
                    layer = textLayer,
                    fontRenderEngine = fontRenderEngine,
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    exactWrapWidthPx = exactWrapPx,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    boxWpx = boxW,
                    boxHpx = boxH,
                    texScale = texScale,
                    fillMediaBmp = fillMediaBmp,
                    eraseMaskBmp = if (applyEraseMask) resolveBitmap(textLayer.eraseMaskUri) else null,
                    applyEraseMask = applyEraseMask,
                    maxPrepDim = 1800,
                    maxOutputDim = 2400,
                    liveCrop = textLayer.effectiveLiveCrop
                )
                finalTxt = croppedRes.bitmap
                prX = croppedRes.padRatioX
                prY = croppedRes.padRatioY
            } else {
                val tw = (boxW * texScale).roundToInt().coerceIn(24, 1800)
                val th = (boxH * texScale).roundToInt().coerceIn(24, 1800)
                val glowBleed = if (textLayer.glowEnabled) {
                    (((textLayer.glowSpread * 0.25f) + (textLayer.glowSize * 0.75f) + 6f) * (effPx / 36f) * texScale * 1.4f)
                        .roundToInt().coerceIn(0, 220)
                } else 0
                val accentBleed = run {
                    val active = textLayer.accent.effectiveEnabledEffects()
                    if (active.isEmpty()) 0 else {
                        var maxRawBleed = 0f
                        for (effectMode in active) {
                            val rawBleed = when (effectMode) {
                                LayerAccentMode.OUTLINE,
                                LayerAccentMode.REVERSE_OUTLINE -> textLayer.accent.outlineWidth * 1.7f + 8f
                                LayerAccentMode.BACKGROUND,
                                LayerAccentMode.REVERSE_BACKGROUND -> textLayer.accent.bgPadding.coerceAtLeast(0f) * 1.7f + 10f
                                LayerAccentMode.THREE_D ->
                                    textLayer.accent.threeDDepth.coerceAtLeast(0f) + textLayer.accent.threeDBlur.coerceAtLeast(0f) * 1.5f + textLayer.accent.threeDRimWidth * 2f + 12f
                                LayerAccentMode.SHADOW ->
                                    textLayer.accent.shadowThickness.coerceIn(0f, 40f) + textLayer.accent.shadowDistance.coerceIn(0f, 60f) * 1.2f + 10f
                                LayerAccentMode.NONE -> 0f
                            }
                            maxRawBleed = maxOf(maxRawBleed, rawBleed)
                        }
                        (maxRawBleed * (effPx / 36f) * texScale).roundToInt().coerceIn(0, 480)
                    }
                }
                val totalBleed = maxOf(glowBleed, accentBleed)
                val fullTw = (tw + totalBleed * 2).coerceAtMost(2048)
                val fullTh = (th + totalBleed * 2).coerceAtMost(2048)
                val rawTxtBmp = Bitmap.createBitmap(fullTw, fullTh, Bitmap.Config.ARGB_8888)
                val tc = Canvas(rawTxtBmp)
                tc.translate(fullTw * 0.5f, fullTh * 0.5f)
                fontRenderEngine.drawTextLayerOnCanvas(
                    canvas = tc,
                    layer = textLayer.copy(opacity = 1f),
                    effectiveFontSizePx = effPx * texScale,
                    maxWidthPx = maxBoxW * texScale,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    exactWrapWidthPx = exactWrapPx?.let { it * texScale },
                    fillStyle = textLayer.fillStyle,
                    fillMediaBmp = fillMediaBmp
                )
                val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                    sourceBmp = rawTxtBmp,
                    fillStyle = textLayer.fillStyle,
                    fillMediaBmp = fillMediaBmp,
                    effectStyle = textLayer.effectStyle,
                    applyOuterStrokeAndShadow = false,
                    effectScale = texScale,
                    applyFill = false
                )
                if (eff.bitmap !== rawTxtBmp) rawTxtBmp.recycle()
                prX = (eff.bitmap.width.toFloat() / tw.toFloat()).coerceAtLeast(1f)
                prY = (eff.bitmap.height.toFloat() / th.toFloat()).coerceAtLeast(1f)
                finalTxt = if (applyEraseMask) {
                    LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                        sourceBmp = eff.bitmap,
                        eraseMaskBmp = resolveBitmap(textLayer.eraseMaskUri),
                        padRatioX = prX,
                        padRatioY = prY,
                        recycleSourceOnReplace = true
                    )
                } else eff.bitmap
            }

            canvas.save()
            canvas.translate(-boxW * 0.5f, -boxH * 0.5f)
            LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                canvas = canvas,
                bmp = finalTxt,
                boxW = boxW,
                boxH = boxH,
                transform3D = textLayer.transform3D,
                blendMode = LayerBlendMode.NORMAL,
                alphaInt = alphaInt,
                padRatioX = prX,
                padRatioY = prY
            )
            canvas.restore()
            finalTxt.recycle()
        }

        when (layer) {
            is ImageLayer -> drawImageUnmaskedOrMasked(layer, 255, applyEraseMask = false)
            is TextLayer -> drawTextUnmaskedOrMasked(layer, 255, applyEraseMask = false)
            is GroupLayer -> {
                val padRatio = 2.2f
                val gScale = minOf(2.0f, 2200f / (maxOf(nomW, nomH) * padRatio).coerceAtLeast(1f)).coerceAtLeast(0.15f)
                val tw = (nomW * padRatio * gScale).roundToInt().coerceIn(24, 2200)
                val th = (nomH * padRatio * gScale).roundToInt().coerceIn(24, 2200)
                val gcScale = minOf(
                    tw.toFloat() / (nomW * padRatio).coerceAtLeast(1f),
                    th.toFloat() / (nomH * padRatio).coerceAtLeast(1f)
                ).coerceAtLeast(0.05f)
                val rawGroup = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
                val gc = Canvas(rawGroup)
                gc.translate(tw * 0.5f, th * 0.5f)
                gc.scale(gcScale, gcScale)

                fun drawImageIntoTarget(targetCanvas: Canvas, imgLayer: ImageLayer, alphaInt: Int) {
                    val bmp = resolveBitmap(imgLayer.uriString) ?: return
                    val cropNorm = imgLayer.crop.normalized()
                    val srcW = ((cropNorm.right - cropNorm.left) * bmp.width).roundToInt().coerceAtLeast(1)
                    val srcH = ((cropNorm.bottom - cropNorm.top) * bmp.height).roundToInt().coerceAtLeast(1)
                    val imgRatio = srcW.toFloat() / srcH.toFloat()
                    val drawW = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
                    val drawH = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f

                    val srcRect = android.graphics.Rect(
                        (cropNorm.left * bmp.width).roundToInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0)),
                        (cropNorm.top * bmp.height).roundToInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0)),
                        (cropNorm.right * bmp.width).roundToInt().coerceIn(1, bmp.width.coerceAtLeast(1)),
                        (cropNorm.bottom * bmp.height).roundToInt().coerceIn(1, bmp.height.coerceAtLeast(1))
                    )
                    val prepMax = 1800
                    val pScale = minOf(1f, prepMax.toFloat() / maxOf(srcW, srcH).coerceAtLeast(1))
                    val pw = (srcW * pScale).roundToInt().coerceIn(16, prepMax)
                    val ph = (srcH * pScale).roundToInt().coerceIn(16, prepMax)
                    val prepared = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
                    val pc = Canvas(prepared)
                    val prepDst = RectF(0f, 0f, pw.toFloat(), ph.toFloat())
                    if (imgLayer.cropShape == com.example.model.ImageCropShape.CIRCLE) {
                        val oval = android.graphics.Path().apply { addOval(prepDst, android.graphics.Path.Direction.CW) }
                        pc.clipPath(oval)
                    }
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                        if (!imgLayer.adjustments.isIdentity()) {
                            colorFilter = android.graphics.ColorMatrixColorFilter(
                                MediaStorageManager.buildColorMatrix(imgLayer.adjustments)
                            )
                        }
                    }
                    if (imgLayer.tintColorArgb != null) {
                        val save = pc.saveLayer(prepDst, null)
                        pc.drawBitmap(bmp, srcRect, prepDst, paint)
                        val tintPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = imgLayer.tintColorArgb.toInt()
                            xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                        }
                        pc.drawRect(prepDst, tintPaint)
                        pc.restoreToCount(save)
                    } else {
                        pc.drawBitmap(bmp, srcRect, prepDst, paint)
                    }
                    HslColorProcessor.applyHslAdjustmentsIfNeeded(prepared, imgLayer.adjustments)
                    if (imgLayer.adjustments.vignette > 0.01f) {
                        val radius = maxOf(prepDst.width(), prepDst.height()) * 0.72f
                        val edgeAlpha = (imgLayer.adjustments.vignette.coerceIn(0f, 1f) * 0.8f * 255f).roundToInt().coerceIn(0, 255)
                        val vigPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            shader = android.graphics.RadialGradient(
                                prepDst.centerX(),
                                prepDst.centerY(),
                                radius,
                                intArrayOf(Color.TRANSPARENT, Color.argb(edgeAlpha / 3, 0, 0, 0), Color.argb(edgeAlpha, 0, 0, 0)),
                                floatArrayOf(0.45f, 0.76f, 1f),
                                android.graphics.Shader.TileMode.CLAMP
                            )
                        }
                        pc.drawRect(prepDst, vigPaint)
                    }

                    val fillMediaBmp = resolveBitmap(imgLayer.fillStyle.fillMediaUri)
                    val effectScale = (900f / maxOf(drawW, drawH).coerceAtLeast(1f)).coerceIn(0.6f, 2.5f)
                    val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                        sourceBmp = prepared,
                        fillStyle = imgLayer.fillStyle,
                        fillMediaBmp = fillMediaBmp,
                        effectStyle = imgLayer.effectStyle,
                        applyOuterStrokeAndShadow = true,
                        effectScale = effectScale
                    )
                    if (eff.bitmap !== prepared) prepared.recycle()
                    val cPrX = (eff.bitmap.width.toFloat() / pw.toFloat()).coerceAtLeast(1f)
                    val cPrY = (eff.bitmap.height.toFloat() / ph.toFloat()).coerceAtLeast(1f)
                    val finalImg = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                        sourceBmp = eff.bitmap,
                        eraseMaskBmp = resolveBitmap(imgLayer.eraseMaskUri),
                        padRatioX = cPrX,
                        padRatioY = cPrY,
                        recycleSourceOnReplace = true
                    )

                    targetCanvas.save()
                    targetCanvas.translate(-drawW * 0.5f, -drawH * 0.5f)
                    if (!imgLayer.effectiveLiveCrop.isFull()) {
                        val bounds = LayerTransformMatrix.computeMeshBoundingBox(drawW, drawH, imgLayer.transform3D)
                        LayerEffectsHelper.clipLiveCropRect(targetCanvas, imgLayer.effectiveLiveCrop, bounds)
                    }
                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                        canvas = targetCanvas,
                        bmp = finalImg,
                        boxW = drawW,
                        boxH = drawH,
                        transform3D = imgLayer.transform3D,
                        blendMode = imgLayer.blendMode,
                        alphaInt = alphaInt,
                        padRatioX = cPrX,
                        padRatioY = cPrY
                    )
                    targetCanvas.restore()
                    finalImg.recycle()
                }

                fun drawTextIntoTarget(targetCanvas: Canvas, textLayer: TextLayer, alphaInt: Int) {
                    if (textLayer.text.isEmpty()) return
                    val effPx = textLayer.fontSizeSp * density
                    val maxBoxW = (vpW * 0.92f).coerceAtLeast(64f)
                    val exactWrapPx = textLayer.wrapWidthNorm?.let { (it * vpW).coerceIn(24f, maxBoxW) }
                    val measured = fontRenderEngine.measureTextLayerBounds(
                        layer = textLayer.copy(opacity = 1f),
                        effectiveFontSizePx = effPx,
                        maxWidthPx = maxBoxW,
                        emojiSourceMode = doc.emojiSourceMode,
                        appEmojiFontId = doc.appEmojiFontId,
                        exactWrapWidthPx = exactWrapPx
                    )
                    val boxW = measured.widthPx.coerceAtLeast(48f)
                    val boxH = measured.heightPx.coerceAtLeast(48f)
                    val texScale = minOf(2.4f, 1600f / maxOf(boxW, boxH).coerceAtLeast(1f)).coerceAtLeast(0.5f)
                    val fillMediaBmp = resolveBitmap(textLayer.fillStyle.fillMediaUri)
                    val finalTxt: Bitmap
                    val prX: Float
                    val prY: Float
                    if (!textLayer.effectiveLiveCrop.isFull()) {
                        val croppedRes = LayerEffectsHelper.renderCroppedTextWithOuterEffects(
                            layer = textLayer,
                            fontRenderEngine = fontRenderEngine,
                            effectiveFontSizePx = effPx,
                            maxWidthPx = maxBoxW,
                            exactWrapWidthPx = exactWrapPx,
                            emojiSourceMode = doc.emojiSourceMode,
                            appEmojiFontId = doc.appEmojiFontId,
                            boxWpx = boxW,
                            boxHpx = boxH,
                            texScale = texScale,
                            fillMediaBmp = fillMediaBmp,
                            eraseMaskBmp = resolveBitmap(textLayer.eraseMaskUri),
                            applyEraseMask = true,
                            maxPrepDim = 1800,
                            maxOutputDim = 2400,
                            liveCrop = textLayer.effectiveLiveCrop
                        )
                        finalTxt = croppedRes.bitmap
                        prX = croppedRes.padRatioX
                        prY = croppedRes.padRatioY
                    } else {
                        val cTw = (boxW * texScale).roundToInt().coerceIn(24, 1800)
                        val cTh = (boxH * texScale).roundToInt().coerceIn(24, 1800)
                        val glowBleed = if (textLayer.glowEnabled) {
                            (((textLayer.glowSpread * 0.25f) + (textLayer.glowSize * 0.75f) + 6f) * (effPx / 36f) * texScale * 1.4f)
                                .roundToInt().coerceIn(0, 220)
                        } else 0
                        val accentBleed = run {
                            val active = textLayer.accent.effectiveEnabledEffects()
                            if (active.isEmpty()) 0 else {
                                var maxRawBleed = 0f
                                for (effectMode in active) {
                                    val rawBleed = when (effectMode) {
                                        LayerAccentMode.OUTLINE,
                                        LayerAccentMode.REVERSE_OUTLINE -> textLayer.accent.outlineWidth * 1.7f + 8f
                                        LayerAccentMode.BACKGROUND,
                                        LayerAccentMode.REVERSE_BACKGROUND -> textLayer.accent.bgPadding.coerceAtLeast(0f) * 1.7f + 10f
                                        LayerAccentMode.THREE_D ->
                                            textLayer.accent.threeDDepth.coerceAtLeast(0f) + textLayer.accent.threeDBlur.coerceAtLeast(0f) * 1.5f + textLayer.accent.threeDRimWidth * 2f + 12f
                                        LayerAccentMode.SHADOW ->
                                            textLayer.accent.shadowThickness.coerceIn(0f, 40f) + textLayer.accent.shadowDistance.coerceIn(0f, 60f) * 1.2f + 10f
                                        LayerAccentMode.NONE -> 0f
                                    }
                                    maxRawBleed = maxOf(maxRawBleed, rawBleed)
                                }
                                (maxRawBleed * (effPx / 36f) * texScale).roundToInt().coerceIn(0, 480)
                            }
                        }
                        val totalBleed = maxOf(glowBleed, accentBleed)
                        val fullTw = (cTw + totalBleed * 2).coerceAtMost(2048)
                        val fullTh = (cTh + totalBleed * 2).coerceAtMost(2048)
                        val rawTxtBmp = Bitmap.createBitmap(fullTw, fullTh, Bitmap.Config.ARGB_8888)
                        val tc = Canvas(rawTxtBmp)
                        tc.translate(fullTw * 0.5f, fullTh * 0.5f)
                        fontRenderEngine.drawTextLayerOnCanvas(
                            canvas = tc,
                            layer = textLayer.copy(opacity = 1f),
                            effectiveFontSizePx = effPx * texScale,
                            maxWidthPx = maxBoxW * texScale,
                            emojiSourceMode = doc.emojiSourceMode,
                            appEmojiFontId = doc.appEmojiFontId,
                            exactWrapWidthPx = exactWrapPx?.let { it * texScale },
                            fillStyle = textLayer.fillStyle,
                            fillMediaBmp = fillMediaBmp
                        )
                        val effTxt = LayerEffectsHelper.applyFillAndOuterEffects(
                            sourceBmp = rawTxtBmp,
                            fillStyle = textLayer.fillStyle,
                            fillMediaBmp = fillMediaBmp,
                            effectStyle = textLayer.effectStyle,
                            applyOuterStrokeAndShadow = false,
                            effectScale = texScale,
                            applyFill = false
                        )
                        if (effTxt.bitmap !== rawTxtBmp) rawTxtBmp.recycle()
                        prX = (effTxt.bitmap.width.toFloat() / cTw.toFloat()).coerceAtLeast(1f)
                        prY = (effTxt.bitmap.height.toFloat() / cTh.toFloat()).coerceAtLeast(1f)
                        finalTxt = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                            sourceBmp = effTxt.bitmap,
                            eraseMaskBmp = resolveBitmap(textLayer.eraseMaskUri),
                            padRatioX = prX,
                            padRatioY = prY,
                            recycleSourceOnReplace = true
                        )
                    }
                    targetCanvas.save()
                    targetCanvas.translate(-boxW * 0.5f, -boxH * 0.5f)
                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                        canvas = targetCanvas,
                        bmp = finalTxt,
                        boxW = boxW,
                        boxH = boxH,
                        transform3D = textLayer.transform3D,
                        blendMode = textLayer.blendMode,
                        alphaInt = alphaInt,
                        padRatioX = prX,
                        padRatioY = prY
                    )
                    targetCanvas.restore()
                    finalTxt.recycle()
                }

                fun drawIntoGroupCanvas(targetCanvas: Canvas, node: EditorLayer, parentOpacity: Float = 1f) {
                    if (!node.visible) return
                    val effOpacity = (node.opacity * parentOpacity).coerceIn(0f, 1f)
                    val childAlpha = (effOpacity * 255f).roundToInt().coerceIn(0, 255)
                    targetCanvas.save()
                    targetCanvas.translate(node.offsetXNorm * vpW, node.offsetYNorm * vpH)
                    targetCanvas.rotate(node.rotationDeg)
                    targetCanvas.scale(
                        node.scale * node.stretchX * if (node.flipHorizontal) -1f else 1f,
                        node.scale * node.stretchY * if (node.flipVertical) -1f else 1f
                    )
                    when (node) {
                        is ImageLayer -> drawImageIntoTarget(targetCanvas, node, childAlpha)
                        is TextLayer -> drawTextIntoTarget(targetCanvas, node, childAlpha)
                        is GroupLayer -> node.children.forEach { drawIntoGroupCanvas(targetCanvas, it, effOpacity) }
                    }
                    targetCanvas.restore()
                }

                layer.children.forEach { drawIntoGroupCanvas(gc, it) }
                val fillMediaBmp = resolveBitmap(layer.fillStyle.fillMediaUri)
                val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                    sourceBmp = rawGroup,
                    fillStyle = layer.fillStyle,
                    fillMediaBmp = fillMediaBmp,
                    effectStyle = layer.effectStyle,
                    applyOuterStrokeAndShadow = true,
                    effectScale = gcScale
                )
                if (eff.bitmap !== rawGroup) rawGroup.recycle()
                val prX = (eff.bitmap.width.toFloat() / (nomW * gcScale).coerceAtLeast(1f)).coerceAtLeast(1f)
                val prY = (eff.bitmap.height.toFloat() / (nomH * gcScale).coerceAtLeast(1f)).coerceAtLeast(1f)
                canvas.save()
                canvas.translate(-nomW * 0.5f, -nomH * 0.5f)
                if (!layer.effectiveLiveCrop.isFull()) {
                    val bounds = LayerTransformMatrix.computeMeshBoundingBox(nomW, nomH, layer.transform3D)
                    LayerEffectsHelper.clipLiveCropRect(canvas, layer.effectiveLiveCrop, bounds)
                }
                LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                    canvas = canvas,
                    bmp = eff.bitmap,
                    boxW = nomW,
                    boxH = nomH,
                    transform3D = layer.transform3D,
                    blendMode = LayerBlendMode.NORMAL,
                    alphaInt = 255,
                    padRatioX = prX,
                    padRatioY = prY
                )
                canvas.restore()
                eff.bitmap.recycle()
            }
        }
        return outBmp
    }

    // =========================================================================
    // Full-Screen Layer Crop Workspace (Checkerboard + Corner Dots + Pinch/Pan)
    // =========================================================================

    private fun flipCropRect(c: ImageCropRect, flipH: Boolean, flipV: Boolean): ImageCropRect {
        val n = c.normalized()
        return ImageCropRect(
            left = if (flipH) 1f - n.right else n.left,
            top = if (flipV) 1f - n.bottom else n.top,
            right = if (flipH) 1f - n.left else n.right,
            bottom = if (flipV) 1f - n.top else n.bottom
        ).normalized()
    }

    fun openCropWorkspace(
        density: Float = context.resources.displayMetrics.density.coerceAtLeast(1f)
    ) {
        endTransformTransaction()
        if (_isInlineTextEditing.value) {
            if (_document.value.selectedLayerId == null && _draftText.value.isNotBlank()) {
                confirmTextBox()
            } else {
                _isInlineTextEditing.value = false
            }
        }
        val selected = findLayerRecursive(_document.value.layers, _document.value.selectedLayerId) ?: return

        _isEditingFillMedia.value = false
        _activeOutlineDetailMode.value = null
        _showLayersDrawer.value = false
        _showProjectsDrawer.value = false
        _eyedropperTarget.value = EyedropperTarget.NONE
        resetActiveDrawSession()
        clearEraserSession()
        clearCropSession()

        val (snapshot, preFlipSeed) = renderLayerSnapshotForCrop(selected, _document.value, density)
        val visualSeed = flipCropRect(preFlipSeed, selected.flipHorizontal, selected.flipVertical)

        _layerCropBitmap.value = snapshot
        _layerCropState.value = LayerCropWorkspaceState(
            layerId = selected.id,
            layerName = selected.name,
            initialFrameNorm = visualSeed,
            flipHorizontal = selected.flipHorizontal,
            flipVertical = selected.flipVertical,
            revision = _layerCropState.value.revision + 1
        )
        _activeToolDrawer.value = ToolDrawerTab.CROP
    }

    fun cancelCropWorkspace() {
        if (_activeToolDrawer.value == ToolDrawerTab.CROP) {
            _activeToolDrawer.value = ToolDrawerTab.NONE
        }
        clearCropSession()
    }

    fun commitCropWorkspace(visualCropRect: ImageCropRect) {
        val st = _layerCropState.value
        val layerId = st.layerId
        if (_activeToolDrawer.value == ToolDrawerTab.CROP) {
            _activeToolDrawer.value = ToolDrawerTab.NONE
        }
        clearCropSession()
        if (layerId == null) return

        val preFlip = flipCropRect(visualCropRect, st.flipHorizontal, st.flipVertical).normalized()
        val finalCrop = if (
            preFlip.left <= 0.005f &&
            preFlip.top <= 0.005f &&
            preFlip.right >= 0.995f &&
            preFlip.bottom >= 0.995f
        ) {
            ImageCropRect()
        } else {
            preFlip
        }

        commitChange { doc ->
            doc.copy(
                layers = mapLayerRecursive(doc.layers, layerId) { layer ->
                    if (!layer.locked) {
                        layer
                            .withLiveCrop(liveCrop = finalCrop)
                            .withEffectToggles(cropEnabled = true)
                    } else layer
                }
            )
        }
    }

    private fun clearCropSession() {
        _layerCropBitmap.value = null
        _layerCropState.value = _layerCropState.value.copy(layerId = null, layerName = "")
    }

    private fun renderLayerSnapshotForCrop(
        layer: EditorLayer,
        doc: ProjectDocument,
        density: Float
    ): Pair<Bitmap, ImageCropRect> {
        val (vpW, vpH) = _canvasViewportSizePx.value.let {
            it.first.coerceAtLeast(360f) to it.second.coerceAtLeast(360f)
        }
        val baseUnitPx = minOf(vpW, vpH)
        val cachedBitmaps = _imageBitmaps.value

        fun resolveBitmap(uri: String?): Bitmap? {
            if (uri.isNullOrBlank()) return null
            return cachedBitmaps[uri]?.takeIf { !it.isRecycled }
                ?: resolveBitmapSync(uri)
        }

        val (nomW, nomH, preFlipSeed) = when (layer) {
            is ImageLayer -> {
                val bmp = resolveBitmap(layer.uriString)
                val (dw, dh) = if (bmp != null) {
                    val cropNorm = layer.crop.normalized()
                    val cw = ((cropNorm.right - cropNorm.left) * bmp.width).coerceAtLeast(1f)
                    val ch = ((cropNorm.bottom - cropNorm.top) * bmp.height).coerceAtLeast(1f)
                    val ratio = cw / ch
                    val w = if (ratio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * ratio
                    val h = if (ratio >= 1f) baseUnitPx * 0.85f / ratio else baseUnitPx * 0.85f
                    w.coerceAtLeast(24f) to h.coerceAtLeast(24f)
                } else {
                    (baseUnitPx * 0.85f) to (baseUnitPx * 0.85f)
                }
                val seed = if (!layer.liveCrop.isFull()) {
                    layer.liveCrop.normalized()
                } else if (layer.isDrawingLayer && bmp != null) {
                    val tight = LayerEffectsHelper.computeTightOpaqueBoundsNorm(
                        bmp,
                        layer.crop.normalized(),
                        layer.cropShape
                    )
                    ImageCropRect(tight.left, tight.top, tight.right, tight.bottom).normalized()
                } else {
                    ImageCropRect()
                }
                Triple(dw, dh, seed)
            }
            is TextLayer -> {
                val effPx = layer.fontSizeSp * density
                val maxBoxW = (vpW * 0.92f).coerceAtLeast(64f)
                val exactWrapPx = layer.wrapWidthNorm?.let { (it * vpW).coerceIn(24f, maxBoxW) }
                val measured = fontRenderEngine.measureTextLayerBounds(
                    layer = layer.copy(opacity = 1f),
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    exactWrapWidthPx = exactWrapPx
                )
                Triple(
                    measured.widthPx.coerceAtLeast(48f),
                    measured.heightPx.coerceAtLeast(48f),
                    layer.liveCrop.normalized()
                )
            }
            is GroupLayer -> {
                val gm = LayerEffectsHelper.computeGroupBoxMetrics(
                    group = layer,
                    canvasWpx = vpW,
                    canvasHpx = vpH,
                    baseUnitPx = baseUnitPx,
                    density = density,
                    fontRenderEngine = fontRenderEngine,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    imageSizeProvider = { img ->
                        val b = resolveBitmap(img.uriString)
                        (b?.width ?: img.originalWidth.coerceAtLeast(1)) to (b?.height ?: img.originalHeight.coerceAtLeast(1))
                    },
                    imageOpaqueNormProvider = { img ->
                        resolveBitmap(img.uriString)?.let { b ->
                            LayerEffectsHelper.computeTightOpaqueBoundsNorm(b, img.crop.normalized(), img.cropShape)
                        }
                    }
                )
                val seed = if (!layer.liveCrop.isFull()) {
                    layer.liveCrop.normalized()
                } else {
                    val cn = gm.contentNorm
                    ImageCropRect(cn.left, cn.top, cn.right, cn.bottom).normalized()
                }
                Triple(gm.boxW.coerceAtLeast(48f), gm.boxH.coerceAtLeast(48f), seed)
            }
        }

        val meshBounds = LayerTransformMatrix.computeMeshBoundingBox(nomW, nomH, layer.transform3D)
        val effStretchX = layer.stretchX.coerceIn(0.15f, 4f)
        val effStretchY = layer.stretchY.coerceIn(0.15f, 4f)
        val dispW = (meshBounds.width.coerceAtLeast(24f) * effStretchX).coerceAtLeast(24f)
        val dispH = (meshBounds.height.coerceAtLeast(24f) * effStretchY).coerceAtLeast(24f)
        val renderScale = (1600f / maxOf(dispW, dispH).coerceAtLeast(1f)).coerceIn(0.35f, 4.0f)
        val outW = (dispW * renderScale).roundToInt().coerceIn(32, 2048)
        val outH = (dispH * renderScale).roundToInt().coerceIn(32, 2048)
        val actualScaleX = outW.toFloat() / dispW
        val actualScaleY = outH.toFloat() / dispH

        val outBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBmp)
        canvas.translate(outW * 0.5f, outH * 0.5f)
        canvas.scale(
            (if (layer.flipHorizontal) -1f else 1f) * actualScaleX * effStretchX,
            (if (layer.flipVertical) -1f else 1f) * actualScaleY * effStretchY
        )
        canvas.translate(-(meshBounds.minX + meshBounds.width * 0.5f), -(meshBounds.minY + meshBounds.height * 0.5f))

        fun drawImageForCrop(
            targetCanvas: Canvas,
            imgLayer: ImageLayer,
            alphaInt: Int,
            applyOuterLiveCrop: Boolean
        ) {
            val bmp = resolveBitmap(imgLayer.uriString) ?: return
            val cropNorm = imgLayer.crop.normalized()
            val srcW = ((cropNorm.right - cropNorm.left) * bmp.width).roundToInt().coerceAtLeast(1)
            val srcH = ((cropNorm.bottom - cropNorm.top) * bmp.height).roundToInt().coerceAtLeast(1)
            val imgRatio = srcW.toFloat() / srcH.toFloat()
            val drawW = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
            val drawH = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f

            val srcRect = android.graphics.Rect(
                (cropNorm.left * bmp.width).roundToInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0)),
                (cropNorm.top * bmp.height).roundToInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0)),
                (cropNorm.right * bmp.width).roundToInt().coerceIn(1, bmp.width.coerceAtLeast(1)),
                (cropNorm.bottom * bmp.height).roundToInt().coerceIn(1, bmp.height.coerceAtLeast(1))
            )
            val prepMax = 1800
            val pScale = minOf(1f, prepMax.toFloat() / maxOf(srcW, srcH).coerceAtLeast(1))
            val pw = (srcW * pScale).roundToInt().coerceIn(16, prepMax)
            val ph = (srcH * pScale).roundToInt().coerceIn(16, prepMax)
            val prepared = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
            val pc = Canvas(prepared)
            val prepDst = RectF(0f, 0f, pw.toFloat(), ph.toFloat())
            if (imgLayer.cropShape == ImageCropShape.CIRCLE) {
                val oval = android.graphics.Path().apply { addOval(prepDst, android.graphics.Path.Direction.CW) }
                pc.clipPath(oval)
            }
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                if (!imgLayer.adjustments.isIdentity()) {
                    colorFilter = android.graphics.ColorMatrixColorFilter(
                        MediaStorageManager.buildColorMatrix(imgLayer.adjustments)
                    )
                }
            }
            if (imgLayer.tintColorArgb != null) {
                val save = pc.saveLayer(prepDst, null)
                pc.drawBitmap(bmp, srcRect, prepDst, paint)
                val tintPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = imgLayer.tintColorArgb.toInt()
                    xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                }
                pc.drawRect(prepDst, tintPaint)
                pc.restoreToCount(save)
            } else {
                pc.drawBitmap(bmp, srcRect, prepDst, paint)
            }
            HslColorProcessor.applyHslAdjustmentsIfNeeded(prepared, imgLayer.adjustments)
            if (imgLayer.adjustments.vignette > 0.01f) {
                val radius = maxOf(prepDst.width(), prepDst.height()) * 0.72f
                val edgeAlpha = (imgLayer.adjustments.vignette.coerceIn(0f, 1f) * 0.8f * 255f).roundToInt().coerceIn(0, 255)
                val vigPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.RadialGradient(
                        prepDst.centerX(),
                        prepDst.centerY(),
                        radius,
                        intArrayOf(Color.TRANSPARENT, Color.argb(edgeAlpha / 3, 0, 0, 0), Color.argb(edgeAlpha, 0, 0, 0)),
                        floatArrayOf(0.45f, 0.76f, 1f),
                        android.graphics.Shader.TileMode.CLAMP
                    )
                }
                pc.drawRect(prepDst, vigPaint)
            }

            val fillMediaBmp = resolveBitmap(imgLayer.fillStyle.fillMediaUri)
            val effectScale = (900f / maxOf(drawW, drawH).coerceAtLeast(1f)).coerceIn(0.6f, 2.5f)
            val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                sourceBmp = prepared,
                fillStyle = imgLayer.fillStyle,
                fillMediaBmp = fillMediaBmp,
                effectStyle = imgLayer.effectStyle,
                applyOuterStrokeAndShadow = true,
                effectScale = effectScale
            )
            if (eff.bitmap !== prepared) prepared.recycle()
            val prX = (eff.bitmap.width.toFloat() / pw.toFloat()).coerceAtLeast(1f)
            val prY = (eff.bitmap.height.toFloat() / ph.toFloat()).coerceAtLeast(1f)
            val finalImg = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                sourceBmp = eff.bitmap,
                eraseMaskBmp = resolveBitmap(imgLayer.eraseMaskUri),
                padRatioX = prX,
                padRatioY = prY,
                recycleSourceOnReplace = true
            )

            targetCanvas.save()
            if (applyOuterLiveCrop && !imgLayer.effectiveLiveCrop.isFull()) {
                val bounds = LayerTransformMatrix.computeMeshBoundingBox(drawW, drawH, imgLayer.transform3D)
                LayerEffectsHelper.clipLiveCropRect(targetCanvas, imgLayer.effectiveLiveCrop, bounds)
            }
            LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                canvas = targetCanvas,
                bmp = finalImg,
                boxW = drawW,
                boxH = drawH,
                transform3D = imgLayer.transform3D,
                blendMode = if (applyOuterLiveCrop) imgLayer.blendMode else LayerBlendMode.NORMAL,
                alphaInt = alphaInt,
                padRatioX = prX,
                padRatioY = prY
            )
            targetCanvas.restore()
            finalImg.recycle()
        }

        fun drawTextForCrop(
            targetCanvas: Canvas,
            textLayer: TextLayer,
            alphaInt: Int,
            applyOuterLiveCrop: Boolean
        ) {
            if (textLayer.text.isEmpty()) return
            val effPx = textLayer.fontSizeSp * density
            val maxBoxW = (vpW * 0.92f).coerceAtLeast(64f)
            val exactWrapPx = textLayer.wrapWidthNorm?.let { (it * vpW).coerceIn(24f, maxBoxW) }
            val measured = fontRenderEngine.measureTextLayerBounds(
                layer = textLayer.copy(opacity = 1f),
                effectiveFontSizePx = effPx,
                maxWidthPx = maxBoxW,
                emojiSourceMode = doc.emojiSourceMode,
                appEmojiFontId = doc.appEmojiFontId,
                exactWrapWidthPx = exactWrapPx
            )
            val boxW = measured.widthPx.coerceAtLeast(48f)
            val boxH = measured.heightPx.coerceAtLeast(48f)
            val texScale = minOf(2.4f, 1600f / maxOf(boxW, boxH).coerceAtLeast(1f)).coerceAtLeast(0.5f)
            val fillMediaBmp = resolveBitmap(textLayer.fillStyle.fillMediaUri)
            val finalTxt: Bitmap
            val prX: Float
            val prY: Float
            if (applyOuterLiveCrop && !textLayer.effectiveLiveCrop.isFull()) {
                val croppedRes = LayerEffectsHelper.renderCroppedTextWithOuterEffects(
                    layer = textLayer,
                    fontRenderEngine = fontRenderEngine,
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    exactWrapWidthPx = exactWrapPx,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    boxWpx = boxW,
                    boxHpx = boxH,
                    texScale = texScale,
                    fillMediaBmp = fillMediaBmp,
                    eraseMaskBmp = resolveBitmap(textLayer.eraseMaskUri),
                    applyEraseMask = true,
                    maxPrepDim = 1800,
                    maxOutputDim = 2400,
                    liveCrop = textLayer.effectiveLiveCrop
                )
                finalTxt = croppedRes.bitmap
                prX = croppedRes.padRatioX
                prY = croppedRes.padRatioY
            } else {
                val tw = (boxW * texScale).roundToInt().coerceIn(24, 1800)
                val th = (boxH * texScale).roundToInt().coerceIn(24, 1800)
                val glowBleed = if (textLayer.glowEnabled) {
                    (((textLayer.glowSpread * 0.25f) + (textLayer.glowSize * 0.75f) + 6f) * (effPx / 36f) * texScale * 1.4f)
                        .roundToInt().coerceIn(0, 220)
                } else 0
                val accentBleed = run {
                    val active = textLayer.accent.effectiveEnabledEffects()
                    if (active.isEmpty()) 0 else {
                        var maxRawBleed = 0f
                        for (effectMode in active) {
                            val rawBleed = when (effectMode) {
                                LayerAccentMode.OUTLINE,
                                LayerAccentMode.REVERSE_OUTLINE -> textLayer.accent.outlineWidth * 1.7f + 8f
                                LayerAccentMode.BACKGROUND,
                                LayerAccentMode.REVERSE_BACKGROUND -> textLayer.accent.bgPadding.coerceAtLeast(0f) * 1.7f + 10f
                                LayerAccentMode.THREE_D ->
                                    textLayer.accent.threeDDepth.coerceAtLeast(0f) + textLayer.accent.threeDBlur.coerceAtLeast(0f) * 1.5f + textLayer.accent.threeDRimWidth * 2f + 12f
                                LayerAccentMode.SHADOW ->
                                    textLayer.accent.shadowThickness.coerceIn(0f, 40f) + textLayer.accent.shadowDistance.coerceIn(0f, 60f) * 1.2f + 10f
                                LayerAccentMode.NONE -> 0f
                            }
                            maxRawBleed = maxOf(maxRawBleed, rawBleed)
                        }
                        (maxRawBleed * (effPx / 36f) * texScale).roundToInt().coerceIn(0, 480)
                    }
                }
                val totalBleed = maxOf(glowBleed, accentBleed)
                val fullTw = (tw + totalBleed * 2).coerceAtMost(2048)
                val fullTh = (th + totalBleed * 2).coerceAtMost(2048)
                val rawTxtBmp = Bitmap.createBitmap(fullTw, fullTh, Bitmap.Config.ARGB_8888)
                val tc = Canvas(rawTxtBmp)
                tc.translate(fullTw * 0.5f, fullTh * 0.5f)
                fontRenderEngine.drawTextLayerOnCanvas(
                    canvas = tc,
                    layer = textLayer.copy(opacity = 1f),
                    effectiveFontSizePx = effPx * texScale,
                    maxWidthPx = maxBoxW * texScale,
                    emojiSourceMode = doc.emojiSourceMode,
                    appEmojiFontId = doc.appEmojiFontId,
                    exactWrapWidthPx = exactWrapPx?.let { it * texScale },
                    fillStyle = textLayer.fillStyle,
                    fillMediaBmp = fillMediaBmp
                )
                val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                    sourceBmp = rawTxtBmp,
                    fillStyle = textLayer.fillStyle,
                    fillMediaBmp = fillMediaBmp,
                    effectStyle = textLayer.effectStyle,
                    applyOuterStrokeAndShadow = false,
                    effectScale = texScale,
                    applyFill = false
                )
                if (eff.bitmap !== rawTxtBmp) rawTxtBmp.recycle()
                prX = (eff.bitmap.width.toFloat() / tw.toFloat()).coerceAtLeast(1f)
                prY = (eff.bitmap.height.toFloat() / th.toFloat()).coerceAtLeast(1f)
                finalTxt = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                    sourceBmp = eff.bitmap,
                    eraseMaskBmp = resolveBitmap(textLayer.eraseMaskUri),
                    padRatioX = prX,
                    padRatioY = prY,
                    recycleSourceOnReplace = true
                )
            }

            targetCanvas.save()
            LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                canvas = targetCanvas,
                bmp = finalTxt,
                boxW = boxW,
                boxH = boxH,
                transform3D = textLayer.transform3D,
                blendMode = if (applyOuterLiveCrop) textLayer.blendMode else LayerBlendMode.NORMAL,
                alphaInt = alphaInt,
                padRatioX = prX,
                padRatioY = prY
            )
            targetCanvas.restore()
            finalTxt.recycle()
        }

        when (layer) {
            is ImageLayer -> drawImageForCrop(canvas, layer, 255, applyOuterLiveCrop = false)
            is TextLayer -> drawTextForCrop(canvas, layer, 255, applyOuterLiveCrop = false)
            is GroupLayer -> {
                val padRatio = 2.2f
                val gScale = minOf(2.0f, 2200f / (maxOf(nomW, nomH) * padRatio).coerceAtLeast(1f)).coerceAtLeast(0.15f)
                val tw = (nomW * padRatio * gScale).roundToInt().coerceIn(24, 2200)
                val th = (nomH * padRatio * gScale).roundToInt().coerceIn(24, 2200)
                val gcScale = minOf(
                    tw.toFloat() / (nomW * padRatio).coerceAtLeast(1f),
                    th.toFloat() / (nomH * padRatio).coerceAtLeast(1f)
                ).coerceAtLeast(0.05f)
                val rawGroup = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
                val gc = Canvas(rawGroup)
                gc.translate(tw * 0.5f, th * 0.5f)
                gc.scale(gcScale, gcScale)

                fun drawChildIntoGroupCanvas(targetCanvas: Canvas, node: EditorLayer, parentOpacity: Float = 1f) {
                    if (!node.visible) return
                    val effOpacity = (node.opacity * parentOpacity).coerceIn(0f, 1f)
                    val childAlpha = (effOpacity * 255f).roundToInt().coerceIn(0, 255)
                    targetCanvas.save()
                    targetCanvas.translate(node.offsetXNorm * vpW, node.offsetYNorm * vpH)
                    targetCanvas.rotate(node.rotationDeg)
                    targetCanvas.scale(
                        node.scale * node.stretchX * if (node.flipHorizontal) -1f else 1f,
                        node.scale * node.stretchY * if (node.flipVertical) -1f else 1f
                    )
                    when (node) {
                        is ImageLayer -> {
                            val bmp = resolveBitmap(node.uriString)
                            if (bmp != null) {
                                val cn = node.crop.normalized()
                                val sw = ((cn.right - cn.left) * bmp.width).roundToInt().coerceAtLeast(1)
                                val sh = ((cn.bottom - cn.top) * bmp.height).roundToInt().coerceAtLeast(1)
                                val r = sw.toFloat() / sh.toFloat()
                                val dw = if (r >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * r
                                val dh = if (r >= 1f) baseUnitPx * 0.85f / r else baseUnitPx * 0.85f
                                targetCanvas.translate(-dw * 0.5f, -dh * 0.5f)
                                drawImageForCrop(targetCanvas, node, childAlpha, applyOuterLiveCrop = true)
                            }
                        }
                        is TextLayer -> {
                            val effPx = node.fontSizeSp * density
                            val maxBoxW = (vpW * 0.92f).coerceAtLeast(64f)
                            val exactWrapPx = node.wrapWidthNorm?.let { (it * vpW).coerceIn(24f, maxBoxW) }
                            val m = fontRenderEngine.measureTextLayerBounds(
                                layer = node.copy(opacity = 1f),
                                effectiveFontSizePx = effPx,
                                maxWidthPx = maxBoxW,
                                emojiSourceMode = doc.emojiSourceMode,
                                appEmojiFontId = doc.appEmojiFontId,
                                exactWrapWidthPx = exactWrapPx
                            )
                            val bw = m.widthPx.coerceAtLeast(48f)
                            val bh = m.heightPx.coerceAtLeast(48f)
                            targetCanvas.translate(-bw * 0.5f, -bh * 0.5f)
                            drawTextForCrop(targetCanvas, node, childAlpha, applyOuterLiveCrop = true)
                        }
                        is GroupLayer -> node.children.forEach { drawChildIntoGroupCanvas(targetCanvas, it, effOpacity) }
                    }
                    targetCanvas.restore()
                }

                layer.children.forEach { drawChildIntoGroupCanvas(gc, it) }
                val fillMediaBmp = resolveBitmap(layer.fillStyle.fillMediaUri)
                val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                    sourceBmp = rawGroup,
                    fillStyle = layer.fillStyle,
                    fillMediaBmp = fillMediaBmp,
                    effectStyle = layer.effectStyle,
                    applyOuterStrokeAndShadow = true,
                    effectScale = gcScale
                )
                if (eff.bitmap !== rawGroup) rawGroup.recycle()
                val prX = (eff.bitmap.width.toFloat() / (nomW * gcScale).coerceAtLeast(1f)).coerceAtLeast(1f)
                val prY = (eff.bitmap.height.toFloat() / (nomH * gcScale).coerceAtLeast(1f)).coerceAtLeast(1f)
                canvas.save()
                LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                    canvas = canvas,
                    bmp = eff.bitmap,
                    boxW = nomW,
                    boxH = nomH,
                    transform3D = layer.transform3D,
                    blendMode = LayerBlendMode.NORMAL,
                    alphaInt = 255,
                    padRatioX = prX,
                    padRatioY = prY
                )
                canvas.restore()
                eff.bitmap.recycle()
            }
        }
        return outBmp to preFlipSeed
    }

    companion object {
        private const val KEY_ALL_FILES_PROMPTED_ONCE = "all_files_prompted_once"
        private const val KEY_ALL_FILES_WAS_GRANTED = "all_files_was_granted"

        fun isLayerOrAncestorLocked(layers: List<EditorLayer>, id: String?): Boolean {
            if (id == null) return false
            for (layer in layers) {
                if (layer.id == id) return layer.locked
                if (layer is GroupLayer) {
                    findLayerRecursive(layer.children, id)?.let { child ->
                        return layer.locked || child.locked
                    }
                }
            }
            return false
        }

        fun findLayerRecursive(layers: List<EditorLayer>, id: String?): EditorLayer? {
            if (id == null) return null
            for (layer in layers) {
                if (layer.id == id) return layer
                if (layer is GroupLayer) {
                    findLayerRecursive(layer.children, id)?.let { return it }
                }
            }
            return null
        }

        fun collectLeafLayers(layer: EditorLayer?): List<EditorLayer> = when (layer) {
            null -> emptyList()
            is GroupLayer -> layer.children.flatMap { collectLeafLayers(it) }
            else -> listOf(layer)
        }

        fun collectLeafTextLayers(layer: EditorLayer?): List<TextLayer> =
            collectLeafLayers(layer).filterIsInstance<TextLayer>()

        fun collectLeafImageLayers(layer: EditorLayer?): List<ImageLayer> =
            collectLeafLayers(layer).filterIsInstance<ImageLayer>()

        fun isTextGroupLayer(layer: EditorLayer?): Boolean {
            if (layer !is GroupLayer) return false
            val leaves = collectLeafLayers(layer)
            return leaves.isNotEmpty() && leaves.all { it is TextLayer }
        }

        fun isPhotoGroupLayer(layer: EditorLayer?): Boolean {
            if (layer !is GroupLayer) return false
            return collectLeafImageLayers(layer).isNotEmpty()
        }

        fun isTextToolCompatible(layer: EditorLayer?): Boolean =
            layer is TextLayer || isTextGroupLayer(layer)

        fun isPhotoToolCompatible(layer: EditorLayer?): Boolean =
            layer is ImageLayer || isPhotoGroupLayer(layer)

        fun representativeTextLayer(layer: EditorLayer?): TextLayer? = when (layer) {
            is TextLayer -> layer
            is GroupLayer -> if (isTextGroupLayer(layer)) {
                collectLeafTextLayers(layer).firstOrNull()?.copy(id = layer.id, locked = layer.locked)
            } else null
            else -> null
        }

        fun representativeImageLayer(layer: EditorLayer?): ImageLayer? = when (layer) {
            is ImageLayer -> layer
            is GroupLayer -> collectLeafImageLayers(layer).firstOrNull()?.copy(id = layer.id, locked = layer.locked)
            else -> null
        }

        fun representativeAccentStyle(layer: EditorLayer?): LayerAccentStyle = when (layer) {
            null -> LayerAccentStyle()
            is GroupLayer -> collectLeafLayers(layer).firstOrNull()?.effectStyle?.accent ?: layer.effectStyle.accent
            else -> layer.effectStyle.accent
        }

        fun representativeFillStyle(layer: EditorLayer?): LayerFillStyle = when (layer) {
            null -> LayerFillStyle()
            is GroupLayer -> {
                val leaves = collectLeafLayers(layer)
                leaves.firstOrNull { it.fillStyle.hasActiveTexture() }?.fillStyle
                    ?: leaves.firstOrNull()?.fillStyle
                    ?: layer.fillStyle
            }
            else -> layer.fillStyle
        }

        fun representativeEffectStyle(layer: EditorLayer?): LayerEffectStyle = when (layer) {
            null -> LayerEffectStyle()
            is GroupLayer -> collectLeafLayers(layer).firstOrNull()?.effectStyle ?: layer.effectStyle
            else -> layer.effectStyle
        }

        fun hasActiveTextureRecursive(layer: EditorLayer?): Boolean = when (layer) {
            null -> false
            is GroupLayer -> layer.fillStyle.hasActiveTexture() || layer.children.any { hasActiveTextureRecursive(it) }
            else -> layer.fillStyle.hasActiveTexture()
        }

        fun mapLeafLayersWithinTarget(
            layer: EditorLayer,
            transform: (EditorLayer) -> EditorLayer
        ): EditorLayer = when (layer) {
            is GroupLayer -> layer.copy(
                children = layer.children.map { child -> mapLeafLayersWithinTarget(child, transform) }
            )
            else -> transform(layer)
        }

        fun mapLayerRecursive(
            layers: List<EditorLayer>,
            id: String,
            transform: (EditorLayer) -> EditorLayer
        ): List<EditorLayer> {
            return layers.map { layer ->
                if (layer.id == id) {
                    transform(layer)
                } else if (layer is GroupLayer) {
                    layer.copy(children = mapLayerRecursive(layer.children, id, transform))
                } else {
                    layer
                }
            }
        }

        fun removeLayerRecursive(layers: List<EditorLayer>, id: String): List<EditorLayer> {
            return layers.mapNotNull { layer ->
                when {
                    layer.id == id -> null
                    layer is GroupLayer -> {
                        val remainingChildren = removeLayerRecursive(layer.children, id)
                        if (remainingChildren.isEmpty()) null
                        else layer.copy(children = remainingChildren)
                    }
                    else -> layer
                }
            }
        }

        fun moveLayerInList(layers: List<EditorLayer>, layerId: String, direction: Int): List<EditorLayer> {
            val topIdx = layers.indexOfFirst { it.id == layerId }
            if (topIdx >= 0) {
                val mutable = layers.toMutableList()
                val targetIdx = (topIdx + direction).coerceIn(0, mutable.lastIndex)
                if (targetIdx == topIdx) return layers
                val item = mutable.removeAt(topIdx)
                mutable.add(targetIdx, item)
                return mutable
            }
            return layers.map { layer ->
                if (layer is GroupLayer) {
                    layer.copy(children = moveLayerInList(layer.children, layerId, direction))
                } else layer
            }
        }

        fun applyArrangementToTop(doc: ProjectDocument): ProjectDocument {
            val order = doc.effectiveSelectionOrder
            if (order.isEmpty()) return doc
            val expandedGroup = doc.layers.filterIsInstance<GroupLayer>().firstOrNull { it.isExpanded }
            if (expandedGroup != null && order.all { id -> expandedGroup.children.any { it.id == id } }) {
                val newChildren = reorderListToTopBySelectionOrder(expandedGroup.children, order)
                return doc.copy(
                    layers = doc.layers.map { if (it.id == expandedGroup.id) expandedGroup.copy(children = newChildren) else it }
                )
            }
            val topOrder = order.filter { id -> doc.layers.any { it.id == id } }
            if (topOrder.isEmpty()) return doc
            return doc.copy(layers = reorderListToTopBySelectionOrder(doc.layers, topOrder))
        }

        fun applyArrangementToBottom(doc: ProjectDocument): ProjectDocument {
            val order = doc.effectiveSelectionOrder
            if (order.isEmpty()) return doc
            val expandedGroup = doc.layers.filterIsInstance<GroupLayer>().firstOrNull { it.isExpanded }
            if (expandedGroup != null && order.all { id -> expandedGroup.children.any { it.id == id } }) {
                val newChildren = reorderListToBottomBySelectionOrder(expandedGroup.children, order)
                return doc.copy(
                    layers = doc.layers.map { if (it.id == expandedGroup.id) expandedGroup.copy(children = newChildren) else it }
                )
            }
            val topOrder = order.filter { id -> doc.layers.any { it.id == id } }
            if (topOrder.isEmpty()) return doc
            return doc.copy(layers = reorderListToBottomBySelectionOrder(doc.layers, topOrder))
        }

        fun applySwapOrReverseArrangement(doc: ProjectDocument): ProjectDocument {
            val order = doc.effectiveSelectionOrder
            if (order.isEmpty()) return doc
            val expandedGroup = doc.layers.filterIsInstance<GroupLayer>().firstOrNull { it.isExpanded }
            if (expandedGroup != null && order.all { id -> expandedGroup.children.any { it.id == id } }) {
                val (newChildren, newOrder) = swapOrReverseInList(expandedGroup.children, order)
                return doc.copy(
                    layers = doc.layers.map { if (it.id == expandedGroup.id) expandedGroup.copy(children = newChildren) else it },
                    selectionOrder = newOrder,
                    selectedLayerId = newOrder.firstOrNull() ?: doc.selectedLayerId
                )
            }
            val topOrder = order.filter { id -> doc.layers.any { it.id == id } }
            if (topOrder.isEmpty()) return doc
            val (newLayers, newOrder) = swapOrReverseInList(doc.layers, topOrder)
            return doc.copy(
                layers = newLayers,
                selectionOrder = newOrder,
                selectedLayerId = newOrder.firstOrNull() ?: doc.selectedLayerId
            )
        }

        private fun reorderListToTopBySelectionOrder(
            list: List<EditorLayer>,
            selectionOrder: List<String>
        ): List<EditorLayer> {
            val byId = list.associateBy { it.id }
            val selectedSet = selectionOrder.toSet()
            val unselected = list.filterNot { it.id in selectedSet }
            // Bottom -> Top order: later-selected sits beneath earlier-selected, 1st selected is on very top!
            val orderedSelectedBottomToTop = selectionOrder.reversed().mapNotNull { byId[it] }
            return unselected + orderedSelectedBottomToTop
        }

        private fun reorderListToBottomBySelectionOrder(
            list: List<EditorLayer>,
            selectionOrder: List<String>
        ): List<EditorLayer> {
            val byId = list.associateBy { it.id }
            val selectedSet = selectionOrder.toSet()
            val unselected = list.filterNot { it.id in selectedSet }
            val orderedSelectedBottomToTop = selectionOrder.reversed().mapNotNull { byId[it] }
            return orderedSelectedBottomToTop + unselected
        }

        private fun swapOrReverseInList(
            list: List<EditorLayer>,
            selectionOrder: List<String>
        ): Pair<List<EditorLayer>, List<String>> {
            if (list.size < 2) return list to selectionOrder
            if (selectionOrder.size == 1) {
                val id = selectionOrder.first()
                val idx = list.indexOfFirst { it.id == id }
                if (idx < 0) return list to selectionOrder
                val targetIdx = if (idx < list.lastIndex) idx + 1 else idx - 1
                val mutable = list.toMutableList()
                val temp = mutable[idx]
                mutable[idx] = mutable[targetIdx]
                mutable[targetIdx] = temp
                return mutable to selectionOrder
            }

            val reversedSelectionOrder = selectionOrder.reversed()
            val selectedSet = selectionOrder.toSet()
            val byId = list.associateBy { it.id }
            val occupiedIndices = list.indices.filter { list[it].id in selectedSet }
            // Place reversedSelectionOrder so its first element takes the highest occupied slot
            val bottomToTopForSlots = reversedSelectionOrder.reversed().mapNotNull { byId[it] }
            val mutable = list.toMutableList()
            occupiedIndices.forEachIndexed { slotOffset, listIndex ->
                mutable[listIndex] = bottomToTopForSlots[slotOffset]
            }
            return mutable to reversedSelectionOrder
        }

        fun createGroupFromSelection(doc: ProjectDocument, selectedSet: Set<String>): ProjectDocument {
            val topSelected = doc.layers.filter { it.id in selectedSet }
            if (topSelected.size < 2) return doc
            val lastSelectedIdx = doc.layers.indexOfLast { it.id in selectedSet }
            val remainingBefore = doc.layers.subList(0, lastSelectedIdx + 1).filterNot { it.id in selectedSet }
            val remainingAfter = doc.layers.subList(lastSelectedIdx + 1, doc.layers.size).filterNot { it.id in selectedSet }
            val group = GroupLayer(
                name = "Group (${topSelected.size})",
                children = topSelected,
                isExpanded = false
            )
            return doc.copy(
                layers = remainingBefore + group + remainingAfter,
                selectedLayerId = group.id,
                selectionOrder = listOf(group.id)
            )
        }

        fun ungroupInDocument(doc: ProjectDocument, groupId: String): ProjectDocument {
            val idx = doc.layers.indexOfFirst { it.id == groupId }
            if (idx < 0) return doc
            val group = doc.layers[idx] as? GroupLayer ?: return doc
            val transformedChildren = group.children.map { child ->
                child.withBaseTransform(
                    offsetXNorm = group.offsetXNorm + child.offsetXNorm,
                    offsetYNorm = group.offsetYNorm + child.offsetYNorm,
                    scale = (group.scale * child.scale).coerceIn(0.002f, 200f),
                    rotationDeg = (group.rotationDeg + child.rotationDeg) % 360f,
                    opacity = (group.opacity * child.opacity).coerceIn(0f, 1f)
                )
            }
            val mutable = doc.layers.toMutableList()
            mutable.removeAt(idx)
            mutable.addAll(idx, transformedChildren)
            val newIds = transformedChildren.map { it.id }.reversed()
            return doc.copy(
                layers = mutable,
                selectedLayerId = transformedChildren.lastOrNull()?.id,
                selectionOrder = newIds
            )
        }

        /**
         * Anchored One-Side Edge Stretch:
         * Dragging edge (signX, signY) changes ONLY the corresponding width/height and shifts
         * center along the rotated local axis by half the size change so the opposite edge stays pinned!
         */
        fun computeAnchoredStretchTransform(
            layer: EditorLayer,
            signX: Float,
            signY: Float,
            screenLocalDeltaX: Float,
            screenLocalDeltaY: Float,
            boxWpx: Float,
            boxHpx: Float,
            canvasWpx: Float,
            canvasHpx: Float,
            anchorOffsetLocalX: Float = 0f,
            anchorOffsetLocalY: Float = 0f
        ): EditorLayer {
            val safeCanvasW = canvasWpx.coerceAtLeast(1f)
            val safeCanvasH = canvasHpx.coerceAtLeast(1f)
            val oldDispW = (boxWpx * layer.scale * layer.stretchX).coerceAtLeast(8f)
            val oldDispH = (boxHpx * layer.scale * layer.stretchY).coerceAtLeast(8f)

            var nextStretchX = layer.stretchX
            if (signX != 0f) {
                val desiredNewW = (oldDispW + screenLocalDeltaX * signX).coerceAtLeast(12f)
                nextStretchX = (layer.stretchX * (desiredNewW / oldDispW)).coerceIn(0.15f, 8f)
            }

            var nextStretchY = layer.stretchY
            if (signY != 0f) {
                val desiredNewH = (oldDispH + screenLocalDeltaY * signY).coerceAtLeast(12f)
                nextStretchY = (layer.stretchY * (desiredNewH / oldDispH)).coerceIn(0.15f, 8f)
            }

            // Pin the opposite edge/corner relative to graphicsLayer center (accounts for offset crops/drawings)
            val oppLocalX = anchorOffsetLocalX - signX * (boxWpx * 0.5f)
            val oppLocalY = anchorOffsetLocalY - signY * (boxHpx * 0.5f)
            val shiftLocalX = if (signX != 0f) -oppLocalX * layer.scale * (nextStretchX - layer.stretchX) else 0f
            val shiftLocalY = if (signY != 0f) -oppLocalY * layer.scale * (nextStretchY - layer.stretchY) else 0f
            val rad = Math.toRadians(layer.rotationDeg.toDouble())
            val dxCanvasPx = (shiftLocalX * cos(rad) - shiftLocalY * sin(rad)).toFloat()
            val dyCanvasPx = (shiftLocalX * sin(rad) + shiftLocalY * cos(rad)).toFloat()

            return layer.withBaseTransform(
                offsetXNorm = layer.offsetXNorm + dxCanvasPx / safeCanvasW,
                offsetYNorm = layer.offsetYNorm + dyCanvasPx / safeCanvasH,
                stretchX = nextStretchX,
                stretchY = nextStretchY
            )
        }
    }
}
