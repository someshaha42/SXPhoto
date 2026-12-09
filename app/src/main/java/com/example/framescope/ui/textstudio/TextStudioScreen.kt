package com.example.framescope.ui.textstudio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.AppThemeMode
import com.example.ui.StudioViewModel
import com.example.ui.components.FontLibrarySheet
import com.example.ui.screens.EditorScreen
import com.example.ui.theme.PixelForgeTheme

@Composable
fun TextStudioScreen(
    onBack: () -> Unit,
    viewModel: StudioViewModel = viewModel()
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.flushAutoSave()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val fonts by viewModel.fonts.collectAsStateWithLifecycle()
    val selectedFontId by viewModel.selectedFontId.collectAsStateWithLifecycle()
    val fontImportProgress by viewModel.fontImportProgress.collectAsStateWithLifecycle()
    val fontImportHistory by viewModel.fontImportHistory.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var showFontLibrarySheet by remember { mutableStateOf(false) }

    val fillMediaPickerLauncher = rememberLauncherForActivityResult(
        contract = PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.applyFillMediaFromUri(uri)
    }

    val bgImagePickerLauncher = rememberLauncherForActivityResult(
        contract = PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.applyBackgroundImageFromUri(uri)
    }

    val systemMultiFilePickerLauncher = rememberLauncherForActivityResult(
        contract = OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFromSystemFilePickerUris(uris)
        }
    }

    val isSystemDark = isSystemInDarkTheme()
    val useDarkTheme = when (settings.themeMode) {
        AppThemeMode.AUTO -> isSystemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    PixelForgeTheme(darkTheme = useDarkTheme) {
        EditorScreen(
            viewModel = viewModel,
            onNavigateBack = onBack,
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
            onOpenFontLibrary = { showFontLibrarySheet = true },
            onImportFontsClick = {
                systemMultiFilePickerLauncher.launch(arrayOf("*/*"))
            },
            onImportArchiveClick = {
                systemMultiFilePickerLauncher.launch(arrayOf("*/*"))
            }
        )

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
                    systemMultiFilePickerLauncher.launch(arrayOf("*/*"))
                },
                onImportArchiveClick = {
                    systemMultiFilePickerLauncher.launch(arrayOf("*/*"))
                },
                onDeleteFont = { viewModel.deleteImportedFont(it) },
                onClearImportStatus = { viewModel.fontRepository.clearImportProgressMessage() },
                onRefreshDiagnostics = { viewModel.refreshDiagnostics() },
                onDismiss = { showFontLibrarySheet = false }
            )
        }
    }
}
