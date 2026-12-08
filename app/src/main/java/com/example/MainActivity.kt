package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.data.AppThemeMode
import com.example.importer.AllFilesAccessHelper
import com.example.importer.UniversalImportContext
import com.example.ui.StudioViewModel
import com.example.ui.components.FontLibrarySheet
import com.example.ui.components.UniversalImportSheet
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SavedMediaScreen
import com.example.ui.theme.PixelForgeTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
private object HomeRoute

@Serializable
private object EditorRoute

@Serializable
private object SavedMediaRoute

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PixelForgeApp()
        }
    }
}

@Composable
fun PixelForgeApp(viewModel: StudioViewModel = viewModel()) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.flushAutoSave()
            } else if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.recheckAllFilesAccessPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val projects by viewModel.projectHistory.collectAsStateWithLifecycle()
    val savedMediaItems by viewModel.savedMediaItems.collectAsStateWithLifecycle()
    val fonts by viewModel.fonts.collectAsStateWithLifecycle()
    val selectedFontId by viewModel.selectedFontId.collectAsStateWithLifecycle()
    val fontImportProgress by viewModel.fontImportProgress.collectAsStateWithLifecycle()
    val fontImportHistory by viewModel.fontImportHistory.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val universalImportState by viewModel.universalImportState.collectAsStateWithLifecycle()
    val allFilesAccessState by viewModel.allFilesAccessState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()

    var showFontLibrarySheet by remember { mutableStateOf(false) }

    // Single Photo Picker for Filter -> Fill Media (clips inside selected layer)
    val fillMediaPickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.applyFillMediaFromUri(uri)
    }

    // Single Photo Picker for Background -> From Gallery
    val bgImagePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.applyBackgroundImageFromUri(uri)
    }

    // Google's native system file picker (DocumentsUI) with multi-select for .zip/.ttf
    val systemMultiFilePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFromSystemFilePickerUris(uris)
        }
    }

    var pendingThumbnailEffect by remember { mutableStateOf<com.example.effects.XmlEffectDefinition?>(null) }

    // Multi-file XML & PNG effect importer for Outline Tab -> Effects
    val xmlEffectImportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importXmlEffectsFromUris(uris)
        }
    }

    // Photo/PNG picker to attach or replace thumbnail on an imported XML effect
    val xmlThumbPickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = PickVisualMedia()
    ) { uri ->
        val target = pendingThumbnailEffect
        pendingThumbnailEffect = null
        if (uri != null && target != null) {
            viewModel.attachXmlEffectThumbnailFromUri(target, uri)
        }
    }

    // Android 16 All Files Access settings launcher
    val allFilesAccessLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = StartActivityForResult()
    ) {
        viewModel.recheckAllFilesAccessPermission()
    }

    val launchAllFilesSettings = {
        viewModel.onAllFilesAccessSettingsLaunched()
        allFilesAccessLauncher.launch(AllFilesAccessHelper.buildManageAllFilesSettingsIntent(context))
    }

    val isSystemDark = isSystemInDarkTheme()
    val useDarkTheme = when (settings.themeMode) {
        AppThemeMode.AUTO -> isSystemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    PixelForgeTheme(darkTheme = useDarkTheme) {
        NavHost(
            navController = navController,
            startDestination = HomeRoute
        ) {
            composable<HomeRoute> {
                HomeScreen(
                    projects = projects,
                    statusBanner = statusBanner,
                    themeMode = settings.themeMode,
                    allFilesAccessState = allFilesAccessState,
                    onRequestAllFilesAccess = launchAllFilesSettings,
                    onDismissAllFilesPrompt = { viewModel.dismissAllFilesAccessPrompt() },
                    onSelectThemeMode = { viewModel.setThemeMode(it) },
                    onClearBanner = { viewModel.clearBanner() },
                    onImportClick = { viewModel.openUniversalImport(UniversalImportContext.ALL) },
                    onSavedMediaClick = {
                        viewModel.refreshSavedMedia()
                        navController.navigate(SavedMediaRoute)
                    },
                    onNewProjectClick = {
                        viewModel.createNewProject()
                        navController.navigate(EditorRoute)
                    },
                    onOpenProject = { projectId ->
                        scope.launch {
                            if (viewModel.openProjectFromHistory(projectId)) {
                                navController.navigate(EditorRoute)
                            }
                        }
                    },
                    onSaveProject = { viewModel.saveHistoryProjectToDevice(it) },
                    onDeleteProject = { viewModel.deleteHistoryProject(it) },
                    onDeleteProjects = { viewModel.deleteHistoryProjects(it) }
                )
            }

            composable<SavedMediaRoute> {
                SavedMediaScreen(
                    items = savedMediaItems,
                    onRefresh = { viewModel.refreshSavedMedia() },
                    onNavigateBack = { navController.popBackStack() },
                    onShareItem = { item ->
                        val shareUri = viewModel.mediaManager.getShareUriForSavedMedia(item)
                        if (shareUri != null) {
                            val mime = if (item.formatLabel.equals("JPG", true)) "image/jpeg" else "image/png"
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

            composable<EditorRoute> {
                EditorScreen(
                    viewModel = viewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    },
                    onPickFillMediaDirect = {
                        fillMediaPickerLauncher.launch(
                            PickVisualMediaRequest(PickVisualMedia.ImageOnly)
                        )
                    },
                    onPickBackgroundImageDirect = {
                        bgImagePickerLauncher.launch(
                            PickVisualMediaRequest(PickVisualMedia.ImageOnly)
                        )
                    },
                    onImportXmlEffectsDirect = {
                        xmlEffectImportLauncher.launch(arrayOf("*/*"))
                    },
                    onAttachXmlThumbnailDirect = { effect ->
                        pendingThumbnailEffect = effect
                        xmlThumbPickerLauncher.launch(
                            PickVisualMediaRequest(PickVisualMedia.ImageOnly)
                        )
                    },
                    onOpenFontLibrary = { showFontLibrarySheet = true },
                    onImportFontsClick = {
                        viewModel.openUniversalImport(UniversalImportContext.FONTS_ONLY)
                    },
                    onImportArchiveClick = {
                        viewModel.openUniversalImport(UniversalImportContext.FONTS_ONLY)
                    }
                )
            }
        }

        if (showFontLibrarySheet) {
            FontLibrarySheet(
                fonts = fonts,
                selectedFontId = selectedFontId,
                renderEngine = viewModel.fontRenderEngine,
                importProgress = fontImportProgress,
                importHistory = fontImportHistory,
                diagnostics = diagnostics,
                onSelectFont = { fontId ->
                    viewModel.applyFontGloballyAndToSelection(fontId)
                },
                onImportFontsClick = {
                    viewModel.openUniversalImport(UniversalImportContext.FONTS_ONLY)
                },
                onImportArchiveClick = {
                    viewModel.openUniversalImport(UniversalImportContext.FONTS_ONLY)
                },
                onDeleteFont = { viewModel.deleteImportedFont(it) },
                onClearImportStatus = { viewModel.fontRepository.clearImportProgressMessage() },
                onRefreshDiagnostics = { viewModel.refreshDiagnostics() },
                onDismiss = { showFontLibrarySheet = false }
            )
        }

        UniversalImportSheet(
            state = universalImportState,
            onSelectTab = { viewModel.selectUniversalImportTab(it) },
            onSelectSortOrder = { viewModel.setUniversalImportSortOrder(it) },
            onImportItem = { viewModel.importUniversalItem(it) },
            onToggleSelection = { viewModel.toggleUniversalSelection(it) },
            onSelectAllVisible = { viewModel.selectAllUniversalItems(it) },
            onClearSelection = { viewModel.clearUniversalSelection() },
            onImportSelected = { viewModel.importSelectedUniversalItems() },
            onOpenSystemFilePicker = { systemMultiFilePickerLauncher.launch(arrayOf("*/*")) },
            onRequestAllFilesAccess = launchAllFilesSettings,
            onRefresh = { viewModel.refreshUniversalImportBrowser() },
            onClearStatus = { viewModel.clearUniversalImportStatus() },
            onDismiss = { viewModel.closeUniversalImport() }
        )
    }
}
