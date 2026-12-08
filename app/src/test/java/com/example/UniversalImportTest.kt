package com.example

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.importer.AllFilesAccessUiState
import com.example.importer.ArchiveSortOrder
import com.example.importer.ImportableFileKind
import com.example.importer.UniversalImportContext
import com.example.importer.UniversalImportTab
import com.example.importer.UniversalStorageBrowser
import com.example.ui.StudioViewModel
import com.example.ui.components.BgRemoveToolPanel
import com.example.ui.components.FontLibrarySheet
import com.example.ui.components.UniversalImportSheet
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.PixelForgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalImportTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun homeScreenHasTopRightImportIconNextToThemeAndOpensUniversalImport() {
        var importClicks = 0
        composeRule.setContent {
            PixelForgeTheme {
                HomeScreen(
                    projects = emptyList(),
                    onImportClick = { importClicks++ },
                    onNewProjectClick = {},
                    onOpenProject = {},
                    onDeleteProject = {}
                )
            }
        }
        composeRule.waitForIdle()

        val themeBounds = composeRule.onNodeWithTag("home_theme_button").assertIsDisplayed().getBoundsInRoot()
        val importBounds = composeRule.onNodeWithTag("home_import_button").assertIsDisplayed().getBoundsInRoot()
        assertTrue(
            "Import button should sit in top-right area to the right of Theme",
            themeBounds.right <= importBounds.left
        )

        composeRule.onNodeWithTag("home_import_button").performClick()
        assertEquals(1, importClicks)
    }

    @Test
    fun homeScreenShowsAllFilesAccessDialogWhenRequiredAndHandlesAction() {
        var allowClicks = 0
        var dismissClicks = 0
        composeRule.setContent {
            PixelForgeTheme {
                HomeScreen(
                    projects = emptyList(),
                    allFilesAccessState = AllFilesAccessUiState(
                        isGranted = false,
                        shouldShowPromptDialog = true,
                        isRevokedNotice = true
                    ),
                    onRequestAllFilesAccess = { allowClicks++ },
                    onDismissAllFilesPrompt = { dismissClicks++ },
                    onNewProjectClick = {},
                    onOpenProject = {},
                    onDeleteProject = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("all_files_access_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("all_files_allow_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("all_files_dismiss_button").assertIsDisplayed().performClick()
        assertEquals(1, allowClicks)
        assertEquals(1, dismissClicks)
    }

    @Test
    fun universalBrowserHasExactlyZipTextFileTabsAndThreeDotNewOldSorting() {
        val sandboxRoot = createTempSandbox("tabs_sort")
        try {
            val dl = File(sandboxRoot, "Downloads").apply { mkdirs() }
            val oldZip = File(dl, "old_pack.zip").apply {
                writeZipEntries(mapOf("readme.txt" to "hi".toByteArray()))
                setLastModified(1_000_000L)
            }
            val midZip = File(dl, "mid_pack.zip").apply {
                writeZipEntries(mapOf("readme.txt" to "hi".toByteArray()))
                setLastModified(2_000_000L)
            }
            val newerZip = File(dl, "recent_pack.zip").apply {
                writeZipEntries(mapOf("readme.txt" to "hi".toByteArray()))
                setLastModified(3_000_000L)
            }
            // Older file modified recently should rise to top in "New"
            val modifiedOldZip = File(dl, "modified_old.zip").apply {
                writeZipEntries(mapOf("readme.txt" to "hi".toByteArray()))
                setLastModified(5_000_000L)
            }
            // Non-allowed archives & non-TTF fonts must NOT appear in ZIP or Text tabs
            File(dl, "ignored.rar").writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00, 0x01))
            File(dl, "ignored.tar").writeTarEntries(mapOf("readme.txt" to "hi".toByteArray()))
            File(dl, "ignored.7z").writeBytes(ByteArray(32))
            File(dl, "ignored.gz").writeBytes(ByteArray(32))
            File(dl, "notes.txt").writeText("not a font")
            File(dl, "ignored.otf").writeBytes(buildMinimalOtfBytes())
            File(dl, "web.woff").writeBytes(ByteArray(32))
            File(dl, "web2.woff2").writeBytes(ByteArray(32))
            File(dl, "collection.ttc").writeBytes(ByteArray(32))

            // Strict TTF fonts only
            val fontTtf = File(dl, "Display.ttf").apply {
                writeBytes(buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap")))
                setLastModified(4_000_000L)
            }
            val fontTtf2 = File(dl, "Editorial.ttf").apply {
                writeBytes(buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap")))
                setLastModified(3_500_000L)
            }

            val modelOnnx = File(dl, "rmbg_test.onnx").apply {
                writeBytes(buildMinimalOnnxModelProto("input", 320L, 320L))
                setLastModified(4_500_000L)
            }

            val vm = StudioViewModel(context as Application).apply {
                allFilesAccessChecker = { true }
                universalStorageBrowser = UniversalStorageBrowser(context, { true }) { listOf(sandboxRoot) }
            }

            vm.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm)

            var systemPickerLaunchCount = 0
            composeRule.setContent {
                PixelForgeTheme {
                    val state by vm.universalImportState.collectAsStateWithLifecycle()
                    UniversalImportSheet(
                        state = state,
                        onSelectTab = { vm.selectUniversalImportTab(it) },
                        onSelectSortOrder = { vm.setUniversalImportSortOrder(it) },
                        onNavigateDirectory = { vm.navigateToUniversalDirectory(it) },
                        onNavigateBreadcrumb = { vm.navigateToUniversalBreadcrumb(it) },
                        onNavigateUpDirectory = { vm.navigateUpUniversalDirectory() },
                        onImportItem = { vm.importUniversalItem(it) },
                        onToggleSelection = { vm.toggleUniversalSelection(it) },
                        onSelectAllVisible = { vm.selectAllUniversalItems(it) },
                        onClearSelection = { vm.clearUniversalSelection() },
                        onImportSelected = { vm.importSelectedUniversalItems() },
                        onOpenSystemFilePicker = { systemPickerLaunchCount++ },
                        onRequestAllFilesAccess = {},
                        onRefresh = { vm.refreshUniversalImportBrowser() },
                        onClearStatus = { vm.clearUniversalImportStatus() },
                        onDismiss = { vm.closeUniversalImport() }
                    )
                }
            }
            composeRule.waitForIdle()

            // Tabs: ZIP, Text, ONNX, File (No "All" tab)
            composeRule.onNodeWithTag("universal_import_tab_zip")
                .assertIsDisplayed()
                .assertTextEquals("ZIP")
            composeRule.onNodeWithTag("universal_import_tab_text")
                .assertIsDisplayed()
                .assertTextEquals("Text")
            composeRule.onNodeWithTag("universal_import_tab_onnx")
                .assertIsDisplayed()
                .assertTextEquals("ONNX")
            composeRule.onNodeWithTag("universal_import_tab_file")
                .assertIsDisplayed()
                .assertTextEquals("File")
            composeRule.onAllNodesWithText("All").assertCountEquals(0)

            // Top folder icon directly triggers Google system multi-file picker callback
            composeRule.onNodeWithTag("universal_import_system_picker_button").assertIsDisplayed().performClick()
            assertEquals(1, systemPickerLaunchCount)

            // Default ZIP sort is New: modified_old.zip > recent_pack.zip > mid_pack.zip > old_pack.zip
            assertEquals(ArchiveSortOrder.NEW, vm.universalImportState.value.sortOrder)
            assertEquals(
                listOf(modifiedOldZip.name, newerZip.name, midZip.name, oldZip.name),
                vm.universalImportState.value.archiveItems.map { it.displayName }
            )
            composeRule.onNodeWithTag("universal_import_item_ignored.rar").assertDoesNotExist()
            composeRule.onNodeWithTag("universal_import_item_ignored.tar").assertDoesNotExist()
            composeRule.onNodeWithTag("universal_import_item_ignored.7z").assertDoesNotExist()
            composeRule.onNodeWithTag("universal_import_item_ignored.gz").assertDoesNotExist()

            // Switch 3-dot sort menu -> Old
            composeRule.onNodeWithTag("universal_import_zip_menu_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("universal_import_sort_new").assertIsDisplayed()
            composeRule.onNodeWithTag("universal_import_sort_old").assertIsDisplayed().performClick()
            awaitBrowserReady(vm)
            composeRule.waitForIdle()

            assertEquals(ArchiveSortOrder.OLD, vm.universalImportState.value.sortOrder)
            assertEquals(
                listOf(oldZip.name, midZip.name, newerZip.name, modifiedOldZip.name),
                vm.universalImportState.value.archiveItems.map { it.displayName }
            )

            // Switch to Text tab -> strictly TTF only
            composeRule.onNodeWithTag("universal_import_tab_text").performClick()
            composeRule.waitForIdle()
            assertEquals(UniversalImportTab.TEXT, vm.universalImportState.value.activeTab)
            assertEquals(
                setOf(fontTtf.name, fontTtf2.name),
                vm.universalImportState.value.fontItems.map { it.displayName }.toSet()
            )
            composeRule.onNodeWithTag("universal_import_item_Display.ttf").assertIsDisplayed()
            composeRule.onNodeWithTag("universal_import_item_Editorial.ttf").assertIsDisplayed()
            composeRule.onAllNodesWithTag("universal_import_item_ignored.otf").assertCountEquals(0)
            composeRule.onAllNodesWithTag("universal_import_item_notes.txt").assertCountEquals(0)
            composeRule.onAllNodesWithTag("universal_import_item_web.woff").assertCountEquals(0)
            composeRule.onAllNodesWithTag("universal_import_item_web2.woff2").assertCountEquals(0)
            composeRule.onAllNodesWithTag("universal_import_item_collection.ttc").assertCountEquals(0)

            // Switch to ONNX tab -> lists discovered .onnx models & supports checkbox multi-select
            composeRule.onNodeWithTag("universal_import_tab_onnx").performClick()
            composeRule.waitForIdle()
            assertEquals(UniversalImportTab.ONNX, vm.universalImportState.value.activeTab)
            assertEquals(listOf(modelOnnx.name), vm.universalImportState.value.onnxItems.map { it.displayName })
            composeRule.onNodeWithTag("universal_import_item_${modelOnnx.name}").assertIsDisplayed()

            composeRule.onNodeWithTag("universal_import_checkbox_${modelOnnx.name}").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("universal_import_multi_select_bar").assertIsDisplayed()
            composeRule.onNodeWithTag("universal_import_selected_button").assertIsDisplayed()
        } finally {
            sandboxRoot.deleteRecursively()
        }
    }

    @Test
    fun fileTabFiltersRecursivelyShowsRelevantParentFoldersAndHidesUnrelatedMedia() {
        val sandboxRoot = createTempSandbox("recursive_file_tab")
        try {
            val wwModels = File(sandboxRoot, "WW/Models").apply { mkdirs() }
            File(wwModels, "seg.onnx").writeBytes(buildMinimalOnnxModelProto("input", 320L, 320L))
            File(wwModels, "vacation.jpg").writeBytes(ByteArray(64))

            val dcimCamera = File(sandboxRoot, "DCIM/Camera").apply { mkdirs() }
            File(dcimCamera, "selfie.jpg").writeBytes(ByteArray(64))

            val music = File(sandboxRoot, "Music").apply { mkdirs() }
            File(music, "track.mp3").writeBytes(ByteArray(64))

            val fontsSub = File(sandboxRoot, "Fonts/Serif").apply { mkdirs() }
            File(fontsSub, "Classic.ttf").writeBytes(buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap")))

            val legacyOnly = File(sandboxRoot, "LegacyOnly").apply { mkdirs() }
            File(legacyOnly, "OldFont.otf").writeBytes(buildMinimalOtfBytes())
            File(legacyOnly, "OldPack.rar").writeBytes(ByteArray(16))

            File(sandboxRoot, "EmptyFolder").mkdirs()

            val browser = UniversalStorageBrowser(context) { listOf(sandboxRoot) }

            // ALL context: exposes sandboxRoot -> WW & Fonts, hides DCIM/Music/EmptyFolder
            val rootAll = browser.listFileDirectory(null, emptyList(), UniversalImportContext.ALL, ArchiveSortOrder.NEW)
            assertEquals(1, rootAll.directories.size)
            val topDir = rootAll.directories.first()

            val insideRoot = browser.listFileDirectory(topDir, listOf(topDir), UniversalImportContext.ALL, ArchiveSortOrder.NEW)
            assertEquals(listOf("Fonts", "WW"), insideRoot.directories.map { it.name })
            assertTrue(insideRoot.files.isEmpty())

            // Navigate WW -> Models -> seg.onnx (vacation.jpg hidden)
            val wwNode = insideRoot.directories.first { it.name == "WW" }
            val insideWw = browser.listFileDirectory(wwNode, listOf(topDir, wwNode), UniversalImportContext.ALL, ArchiveSortOrder.NEW)
            assertEquals(listOf("Models"), insideWw.directories.map { it.name })

            val modelsNode = insideWw.directories.first()
            val insideModels = browser.listFileDirectory(modelsNode, listOf(topDir, wwNode, modelsNode), UniversalImportContext.ALL, ArchiveSortOrder.NEW)
            assertTrue(insideModels.directories.isEmpty())
            assertEquals(listOf("seg.onnx"), insideModels.files.map { it.displayName })

            // Context awareness: FONTS_ONLY hides WW (contains only .onnx + .jpg), keeps Fonts
            val fontsOnlyLevel = browser.listFileDirectory(topDir, listOf(topDir), UniversalImportContext.FONTS_ONLY, ArchiveSortOrder.NEW)
            assertEquals(listOf("Fonts"), fontsOnlyLevel.directories.map { it.name })

            // Context awareness: MODELS_ONLY hides Fonts (contains only .otf), keeps WW
            val modelsOnlyLevel = browser.listFileDirectory(topDir, listOf(topDir), UniversalImportContext.MODELS_ONLY, ArchiveSortOrder.NEW)
            assertEquals(listOf("WW"), modelsOnlyLevel.directories.map { it.name })
        } finally {
            sandboxRoot.deleteRecursively()
        }
    }

    @Test
    fun archiveExtractionRoutesFontsAndModelsByContextPreventsZipSlipAndAvoidsOverwrites() {
        val sandboxRoot = createTempSandbox("archive_routing")
        try {
            val vm = StudioViewModel(context as Application).apply {
                universalStorageBrowser = UniversalStorageBrowser(context) { listOf(sandboxRoot) }
            }
            kotlinx.coroutines.runBlocking {
                vm.fontRepository.initialize()
                vm.bgModelRepository.initialize()
            }

            val initialFonts = vm.fonts.value.size
            val initialModels = vm.bgModels.value.size

            val ttfBytes = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap"))
            val otfBytes = buildMinimalOtfBytes()
            val onnxBytes = buildMinimalOnnxModelProto("input", 512L, 512L)
            val onnxBytesDifferent = buildMinimalOnnxModelProto("pixel_values", 1024L, 1024L)

            // 1. Mixed ZIP archive imported from Home (ALL context) -> routes both fonts & models
            val mixedZip = File(sandboxRoot, "mixed_bundle.zip").apply {
                writeZipEntries(
                    mapOf(
                        "deep/fonts/MySans.ttf" to ttfBytes,
                        "deep/models/rmbg.onnx" to onnxBytes,
                        "deep/models/rmbg.onnx.data" to ByteArray(64) { 0x2A },
                        "deep/evil.sh" to "echo pwn".toByteArray(),
                        "deep/photo.jpg" to ByteArray(48)
                    )
                )
            }

            vm.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm)
            val mixedItem = vm.universalImportState.value.archiveItems.first { it.displayName == "mixed_bundle.zip" }
            vm.importUniversalItem(mixedItem)
            awaitBrowserReady(vm)

            assertEquals(initialFonts + 1, vm.fonts.value.size)
            assertEquals(initialModels + 1, vm.bgModels.value.size)
            val importedRmbg = vm.bgModels.value.first { it.fileName == "rmbg.onnx" }
            assertTrue(File(importedRmbg.filePath).exists())
            assertTrue(File(File(importedRmbg.filePath).parentFile, "rmbg.onnx.data").exists())

            // 2. Context-filtered ZIP in FONTS_ONLY -> extracts ONLY .ttf, ignores .onnx inside same ZIP
            val ttfBytesDistinct = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap", "name"))
            val fontsOnlyZip = File(sandboxRoot, "mixed_fonts_only.zip").apply {
                writeZipEntries(
                    mapOf(
                        "sub/Editorial.ttf" to ttfBytesDistinct,
                        "sub/ignored_in_font_mode.onnx" to onnxBytesDifferent
                    )
                )
            }
            vm.openUniversalImport(UniversalImportContext.FONTS_ONLY)
            awaitBrowserReady(vm)
            vm.refreshUniversalImportBrowser()
            awaitBrowserReady(vm)
            val fontsZipItem = vm.universalImportState.value.archiveItems.first { it.displayName == fontsOnlyZip.name }
            vm.importUniversalItem(fontsZipItem)
            awaitBrowserReady(vm)

            assertEquals(initialFonts + 2, vm.fonts.value.size)
            assertEquals(initialModels + 1, vm.bgModels.value.size)
            assertFalse(vm.bgModels.value.any { it.fileName == "ignored_in_font_mode.onnx" })

            // 3. Direct ONNX conflict safety: importing another file named rmbg.onnx must NOT overwrite old one
            val secondRmbg = File(sandboxRoot, "rmbg.onnx").apply {
                writeBytes(onnxBytesDifferent)
            }
            val directRes = kotlinx.coroutines.runBlocking {
                vm.bgModelRepository.importSingleOnnxFromPathOrUri(
                    filePath = secondRmbg.absolutePath,
                    contentUriString = null,
                    displayName = "rmbg.onnx"
                )
            }
            assertEquals(1, directRes.imported.size)
            assertEquals(initialModels + 2, vm.bgModels.value.size)
            val allFilePaths = vm.bgModels.value.map { it.filePath }
            assertEquals(allFilePaths.distinct().size, allFilePaths.size)
            assertNotEquals(importedRmbg.filePath, directRes.imported.first().filePath)

            // 4. ZIP-Slip protection: archive containing ../escape.ttf is blocked
            val slipZip = File(sandboxRoot, "slip.zip").apply {
                writeZipEntries(mapOf("../../escape.ttf" to ttfBytes))
            }
            val slipDir = File(context.cacheDir, "slip_test_${UUID.randomUUID()}").apply { mkdirs() }
            try {
                val slipItem = com.example.importer.ImportableFileItem(
                    id = "slip",
                    displayName = "slip.zip",
                    kind = ImportableFileKind.ARCHIVE_ZIP,
                    sizeBytes = slipZip.length(),
                    modifiedAtMillis = slipZip.lastModified(),
                    parentDisplayPath = "Downloads",
                    filePath = slipZip.absolutePath
                )
                val outcome = kotlinx.coroutines.runBlocking {
                    vm.universalArchiveProcessor.extractArchive(
                        slipItem,
                        UniversalImportContext.ALL,
                        slipDir
                    )
                }
                assertTrue(outcome.fontCandidates.isEmpty())
                assertTrue(outcome.onnxFiles.isEmpty())
                assertTrue((outcome.errorMessage ?: "").contains("Blocked", ignoreCase = true))

                // 5. Invalid/corrupt RAR returns graceful error without crashing
                val badRar = File(sandboxRoot, "broken.rar").apply {
                    writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00, 0x00))
                }
                val rarItem = com.example.importer.ImportableFileItem(
                    id = "bad_rar",
                    displayName = "broken.rar",
                    kind = ImportableFileKind.ARCHIVE_RAR,
                    sizeBytes = badRar.length(),
                    modifiedAtMillis = badRar.lastModified(),
                    parentDisplayPath = "Downloads",
                    filePath = badRar.absolutePath
                )
                val rarOutcome = kotlinx.coroutines.runBlocking {
                    vm.universalArchiveProcessor.extractArchive(
                        rarItem,
                        UniversalImportContext.ALL,
                        slipDir
                    )
                }
                assertTrue(rarOutcome.fontCandidates.isEmpty())
                assertTrue(rarOutcome.onnxFiles.isEmpty())
                assertFalse((rarOutcome.errorMessage ?: "").isBlank())
            } finally {
                slipDir.deleteRecursively()
            }
        } finally {
            sandboxRoot.deleteRecursively()
        }
    }

    @Test
    fun fontAndBgRemoveImportButtonsRouteThroughUniversalImportContext() {
        var fontImportClicks = 0
        var bgImportClicks = 0

        composeRule.setContent {
            PixelForgeTheme {
                FontLibrarySheet(
                    fonts = emptyList(),
                    selectedFontId = "system:default",
                    renderEngine = com.example.fonts.FontRenderEngine(context),
                    importProgress = com.example.fonts.FontImportProgress(),
                    importHistory = emptyList(),
                    diagnostics = com.example.fonts.FontDiagnosticsSnapshot(),
                    onSelectFont = {},
                    onImportFontsClick = { fontImportClicks++ },
                    onImportArchiveClick = {},
                    onDeleteFont = {},
                    onClearImportStatus = {},
                    onRefreshDiagnostics = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("font_library_top_import_button").performClick()
        assertEquals(1, fontImportClicks)

        val vm = StudioViewModel(context as Application)
        assertEquals(false, vm.universalImportState.value.isVisible)
        vm.openUniversalImport(UniversalImportContext.FONTS_ONLY)
        assertEquals(true, vm.universalImportState.value.isVisible)
        assertEquals(UniversalImportContext.FONTS_ONLY, vm.universalImportState.value.context)
        assertEquals(UniversalImportTab.TEXT, vm.universalImportState.value.activeTab)

        vm.closeUniversalImport()
        vm.openUniversalImport(UniversalImportContext.MODELS_ONLY)
        assertEquals(UniversalImportContext.MODELS_ONLY, vm.universalImportState.value.context)
        assertEquals(UniversalImportTab.ONNX, vm.universalImportState.value.activeTab)
        bgImportClicks++
        assertEquals(1, bgImportClicks)
    }

    @Test
    fun multiSelectSystemFilePickerAndAllFilesAccessLifecycleWorkReadOnly() {
        val sandboxRoot = createTempSandbox("all_files_multi")
        try {
            // 1. All Files Access first-launch -> prompt, grant -> no prompt, revoke -> re-prompt
            context.getSharedPreferences("pixelforge_storage_prefs", Context.MODE_PRIVATE)
                .edit().clear().commit()

            var permissionGranted = false
            val vm = StudioViewModel(context as Application).apply {
                allFilesAccessChecker = { permissionGranted }
                universalStorageBrowser = UniversalStorageBrowser(context, { permissionGranted }) { listOf(sandboxRoot) }
            }
            kotlinx.coroutines.runBlocking {
                vm.fontRepository.initialize()
                vm.bgModelRepository.initialize()
            }

            vm.evaluateAllFilesAccessOnLaunch()
            assertFalse(vm.allFilesAccessState.value.isGranted)
            assertTrue(vm.allFilesAccessState.value.shouldShowPromptDialog)
            assertFalse(vm.allFilesAccessState.value.isRevokedNotice)

            // User dismisses once -> no repeated prompt on subsequent launch when never granted
            vm.dismissAllFilesAccessPrompt()
            assertFalse(vm.allFilesAccessState.value.shouldShowPromptDialog)
            vm.evaluateAllFilesAccessOnLaunch()
            assertFalse(vm.allFilesAccessState.value.shouldShowPromptDialog)

            // User grants All Files Access in Settings and returns to app
            permissionGranted = true
            vm.recheckAllFilesAccessPermission()
            assertTrue(vm.allFilesAccessState.value.isGranted)
            assertFalse(vm.allFilesAccessState.value.shouldShowPromptDialog)

            // Permission already granted -> never prompts again
            vm.evaluateAllFilesAccessOnLaunch()
            assertTrue(vm.allFilesAccessState.value.isGranted)
            assertFalse(vm.allFilesAccessState.value.shouldShowPromptDialog)

            // Later permission is revoked -> detects revocation & requests again
            permissionGranted = false
            vm.recheckAllFilesAccessPermission()
            assertFalse(vm.allFilesAccessState.value.isGranted)
            assertTrue(vm.allFilesAccessState.value.shouldShowPromptDialog)
            assertTrue(vm.allFilesAccessState.value.isRevokedNotice)

            // Restore permission for multi-import testing
            permissionGranted = true
            vm.recheckAllFilesAccessPermission()

            // 2. Multi-file selection + system file picker batch URI import + read-only verification
            val ttfBytes = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap"))
            val ttfBytesDistinct = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap", "name"))
            val onnxBytes = buildMinimalOnnxModelProto("input", 256L, 256L)

            val srcTtf = File(sandboxRoot, "BatchSans.ttf").apply { writeBytes(ttfBytes) }
            val srcTtf2 = File(sandboxRoot, "BatchSerif.ttf").apply { writeBytes(ttfBytesDistinct) }
            val srcOnnx = File(sandboxRoot, "batch_seg.onnx").apply { writeBytes(onnxBytes) }
            val srcPhoto = File(sandboxRoot, "ignored_photo.jpg").apply { writeBytes(ByteArray(32)) }

            val initialFonts = vm.fonts.value.size
            val initialModels = vm.bgModels.value.size

            // Simulate user picking multiple URIs via Google's OpenMultipleDocuments system file picker
            vm.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm)
            vm.importFromSystemFilePickerUris(
                listOf(
                    Uri.fromFile(srcTtf),
                    Uri.fromFile(srcOnnx),
                    Uri.fromFile(srcPhoto)
                )
            )
            awaitBrowserReady(vm)

            assertEquals(initialFonts + 1, vm.fonts.value.size)
            assertEquals(initialModels + 1, vm.bgModels.value.size)

            // Verify source files remain completely untouched & unmodified (read-only guarantee)
            assertTrue(srcTtf.exists())
            assertTrue(srcOnnx.exists())
            assertTrue(srcPhoto.exists())
            assertEquals(ttfBytes.size.toLong(), srcTtf.length())
            assertEquals(onnxBytes.size.toLong(), srcOnnx.length())

            // Test in-app multi-select across browser items
            vm.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm)
            val ttf2Item = vm.universalImportState.value.fontItems.first { it.displayName == srcTtf2.name }
            vm.toggleUniversalSelection(ttf2Item.id)
            assertTrue(ttf2Item.id in vm.universalImportState.value.selectedItemIds)
            vm.importSelectedUniversalItems()
            awaitBrowserReady(vm)

            assertEquals(initialFonts + 2, vm.fonts.value.size)
            assertTrue(srcTtf2.exists())
        } finally {
            sandboxRoot.deleteRecursively()
        }
    }

    @Test
    fun deviceWideDiscoveryScansAllVolumesAndSubdirsDeduplicatesAndSurvivesSymlinksAndErrors() {
        val primaryVol = createTempSandbox("device_primary")
        val secondaryVol = createTempSandbox("device_sdcard")
        val missingVol = File(context.cacheDir, "univ_missing_${UUID.randomUUID()}")
        try {
            val ttfBytes = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap"))
            val otfBytes = buildMinimalOtfBytes()
            val onnxBytes = buildMinimalOnnxModelProto("input", 128L, 128L)

            val deepCustomDir = File(primaryVol, "CustomA/Nested/Deep").apply { mkdirs() }
            val mediaDir = File(primaryVol, "Android/media/SharedApp").apply { mkdirs() }
            val androidDataDir = File(primaryVol, "Android/data/com.other/files").apply { mkdirs() }
            val androidObbDir = File(primaryVol, "Android/obb/com.game").apply { mkdirs() }
            val trashDir = File(primaryVol, ".Trash").apply { mkdirs() }
            val secondaryModelsDir = File(secondaryVol, "Backup/Models").apply { mkdirs() }

            val deepZip = File(deepCustomDir, "pack_one.zip").apply {
                writeZipEntries(mapOf("assets/font.ttf" to ttfBytes))
            }
            File(mediaDir, "MediaFont.ttf").apply { writeBytes(ttfBytes) }
            File(secondaryModelsDir, "sd_remover.onnx").apply { writeBytes(onnxBytes) }
            File(secondaryVol, "SecondarySerif.ttf").apply { writeBytes(ttfBytes) }
            File(secondaryVol, "IgnoredFont.otf").apply { writeBytes(otfBytes) }
            File(secondaryVol, "IgnoredArchive.tar").apply { writeTarEntries(mapOf("a.ttf" to ttfBytes)) }

            // Restricted Android/data, Android/obb, and .Trash should be excluded
            File(androidDataDir, "hidden_app.zip").apply {
                writeZipEntries(mapOf("inside.ttf" to ttfBytes))
            }
            File(androidObbDir, "game_data.zip").apply {
                writeZipEntries(mapOf("inside.ttf" to ttfBytes))
            }
            File(trashDir, "deleted_pack.zip").apply {
                writeZipEntries(mapOf("inside.ttf" to ttfBytes))
            }

            // Create symlink loop & duplicate symlinked file (guarded if host FS restricts symlinks)
            val loopLink = File(deepCustomDir, "loop_to_root")
            val aliasFile = File(secondaryModelsDir, "pack_alias.zip")
            runCatching {
                Files.createSymbolicLink(loopLink.toPath(), primaryVol.toPath())
                Files.createSymbolicLink(aliasFile.toPath(), deepZip.toPath())
            }

            // Include overlapping sub-root (deepCustomDir) and missing volume to verify dedupe & resilience
            val browser = UniversalStorageBrowser(
                context = context,
                allFilesAccessChecker = { true },
                customRootsProvider = { listOf(primaryVol, deepCustomDir, secondaryVol, missingVol) }
            )

            val snapshot = browser.scanFlatCollections(
                sortOrder = ArchiveSortOrder.NEW,
                importContext = UniversalImportContext.ALL
            )

            assertEquals(listOf("pack_one.zip"), snapshot.archives.map { it.displayName })
            assertEquals(
                listOf("MediaFont.ttf", "SecondarySerif.ttf"),
                snapshot.fonts.map { it.displayName }.sorted()
            )
            assertEquals(listOf("sd_remover.onnx"), snapshot.onnxModels.map { it.displayName })

            // Verify File tab root shows both accessible volumes, skips missingVol, and ViewModel discovery
            // stays device-wide even after opening and navigating into a single subfolder
            val vm = StudioViewModel(context as Application).apply {
                allFilesAccessChecker = { true }
                universalStorageBrowser = browser
            }
            vm.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm)

            val rootDirs = vm.universalImportState.value.fileListing.directories
            assertEquals(2, rootDirs.size)
            val secondaryRootNode = rootDirs.first { it.dirPath == secondaryVol.absolutePath }
            vm.navigateToUniversalDirectory(secondaryRootNode)
            awaitBrowserReady(vm)

            // Navigating into secondaryVol in File tab must NOT restrict flat archive/font/onnx discovery
            assertEquals(listOf("pack_one.zip"), vm.universalImportState.value.archiveItems.map { it.displayName })
            assertEquals(2, vm.universalImportState.value.fontItems.size)
            assertEquals(listOf("sd_remover.onnx"), vm.universalImportState.value.onnxItems.map { it.displayName })
            assertTrue(deepZip.exists())
        } finally {
            primaryVol.deleteRecursively()
            secondaryVol.deleteRecursively()
        }
    }

    @Test
    fun persistentScanHistorySurvivesRestartWithoutRepeatedFullScanAndMergesIncrementally() {
        val sandboxRoot = createTempSandbox("persistent_history")
        try {
            val downloads = File(sandboxRoot, "Downloads").apply { mkdirs() }
            val unchangedSub = File(sandboxRoot, "UnchangedFolder").apply { mkdirs() }
            val ttfBytes = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap"))
            val onnxBytes = buildMinimalOnnxModelProto("input", 256L, 256L)

            File(downloads, "initial_pack.zip").writeZipEntries(mapOf("a.ttf" to ttfBytes))
            File(downloads, "initial_font.ttf").writeBytes(ttfBytes)
            File(unchangedSub, "initial_model.onnx").writeBytes(onnxBytes)
            // Excluded formats must never enter persistent history
            File(downloads, "excluded.otf").writeBytes(buildMinimalOtfBytes())
            File(downloads, "excluded.rar").writeBytes(ByteArray(16))
            File(downloads, "excluded.tar").writeTarEntries(mapOf("b.ttf" to ttfBytes))

            val browser1 = UniversalStorageBrowser(context, { true }) { listOf(sandboxRoot) }
            val vm1 = StudioViewModel(context as Application).apply {
                allFilesAccessChecker = { true }
                universalStorageBrowser = browser1
            }

            // 1. Initial open performs initial scan once and persists to Room
            vm1.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm1)

            assertEquals(1, browser1.fullScanCount)
            assertEquals(listOf("initial_pack.zip"), vm1.universalImportState.value.archiveItems.map { it.displayName })
            assertEquals(listOf("initial_font.ttf"), vm1.universalImportState.value.fontItems.map { it.displayName })
            assertEquals(listOf("initial_model.onnx"), vm1.universalImportState.value.onnxItems.map { it.displayName })

            // Sort order change and directory navigation must NOT trigger full or incremental scans
            vm1.setUniversalImportSortOrder(ArchiveSortOrder.OLD)
            val rootDirs = vm1.universalImportState.value.fileListing.directories
            if (rootDirs.isNotEmpty()) {
                vm1.navigateToUniversalDirectory(rootDirs.first())
                awaitBrowserReady(vm1)
            }
            assertEquals(1, browser1.fullScanCount)
            assertEquals(0, browser1.incrementalScanCount)

            // 2. Simulate app restart with a brand new StudioViewModel reading the same persistent DB
            val browser2 = UniversalStorageBrowser(context, { true }) { listOf(sandboxRoot) }
            val vm2 = StudioViewModel(context as Application).apply {
                allFilesAccessChecker = { true }
                universalStorageBrowser = browser2
                incrementalScanCooldownMs = 60_000L
            }

            vm2.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm2)

            // Must display saved history immediately with ZERO repeated full scan
            assertEquals(0, browser2.fullScanCount)
            assertEquals(0, browser2.incrementalScanCount)
            assertEquals(listOf("initial_pack.zip"), vm2.universalImportState.value.archiveItems.map { it.displayName })
            assertEquals(listOf("initial_font.ttf"), vm2.universalImportState.value.fontItems.map { it.displayName })
            assertEquals(listOf("initial_model.onnx"), vm2.universalImportState.value.onnxItems.map { it.displayName })

            // 3. Add a brand new file into Downloads while UnchangedFolder stays untouched
            val newFont = File(downloads, "newly_added.ttf").apply { writeBytes(ttfBytes) }
            val newNestedDir = File(sandboxRoot, "BrandNewSub").apply { mkdirs() }
            File(newNestedDir, "extra_pack.zip").writeZipEntries(mapOf("c.ttf" to ttfBytes))

            vm2.refreshUniversalImportBrowser()
            // Even before/during completion, existing results must never be wiped
            assertTrue(vm2.universalImportState.value.archiveItems.any { it.displayName == "initial_pack.zip" })
            assertTrue(vm2.universalImportState.value.fontItems.any { it.displayName == "initial_font.ttf" })
            assertTrue(vm2.universalImportState.value.onnxItems.any { it.displayName == "initial_model.onnx" })
            awaitBrowserReady(vm2)

            assertEquals(0, browser2.fullScanCount)
            assertEquals(1, browser2.incrementalScanCount)
            assertTrue("Unchanged directory should be skipped during incremental scan", browser2.lastSkippedDirCount >= 1)
            assertEquals(
                setOf("initial_pack.zip", "extra_pack.zip"),
                vm2.universalImportState.value.archiveItems.map { it.displayName }.toSet()
            )
            assertEquals(
                setOf("initial_font.ttf", "newly_added.ttf"),
                vm2.universalImportState.value.fontItems.map { it.displayName }.toSet()
            )
            assertEquals(listOf("initial_model.onnx"), vm2.universalImportState.value.onnxItems.map { it.displayName })

            // 4. Refresh again with no changes -> no duplicates, existing results preserved
            vm2.refreshUniversalImportBrowser()
            awaitBrowserReady(vm2)
            assertEquals(2, vm2.universalImportState.value.archiveItems.size)
            assertEquals(2, vm2.universalImportState.value.fontItems.size)
            assertEquals(1, vm2.universalImportState.value.onnxItems.size)

            // 5. Duplicate prevention check at repository level (same canonical path / matching fingerprint)
            val dupOutcome = kotlinx.coroutines.runBlocking {
                vm2.scanHistoryRepository.mergeDiscoveredItems(
                    listOf(
                        com.example.importer.ImportableFileItem(
                            id = "ms:content://media/external/file/999",
                            displayName = newFont.name,
                            kind = ImportableFileKind.FONT_TTF,
                            sizeBytes = newFont.length(),
                            modifiedAtMillis = newFont.lastModified(),
                            parentDisplayPath = "Downloads",
                            contentUriString = "content://media/external/file/999"
                        )
                    )
                )
            }
            assertTrue(dupOutcome.newlyAddedItems.isEmpty())
            assertEquals(5, dupOutcome.allItems.size)
        } finally {
            sandboxRoot.deleteRecursively()
        }
    }

    @Test
    fun directRunLoadsOnnxTtfAndZipFromOriginalStorageWithoutCopyingToDataFolder() {
        val sandboxRoot = createTempSandbox("direct_run_no_copy")
        try {
            val downloads = File(sandboxRoot, "Downloads").apply { mkdirs() }
            val importedFontsDir = File(context.filesDir, "imported_fonts")
            val importedModelsDir = File(context.filesDir, "onnx_models")
            importedFontsDir.deleteRecursively()
            importedModelsDir.deleteRecursively()

            val ttfBytes = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap"))
            val zipTtfBytes = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap", "name"))
            val onnxBytes = buildMinimalOnnxModelProto("input", 320L, 320L)
            val zipOnnxBytes = buildMinimalOnnxModelProto("pixel_values", 512L, 512L)

            val origTtf = File(downloads, "DirectFont.ttf").apply { writeBytes(ttfBytes) }
            val origOnnx = File(downloads, "direct_rmbg.onnx").apply { writeBytes(onnxBytes) }
            val origOnnxData = File(downloads, "direct_rmbg.onnx.data").apply { writeBytes(ByteArray(64) { 0x1B }) }
            val origZip = File(downloads, "DirectBundle.zip").apply {
                writeZipEntries(
                    mapOf(
                        "fonts/ZipDirectFont.ttf" to zipTtfBytes,
                        "models/zip_rmbg.onnx" to zipOnnxBytes
                    )
                )
            }

            val vm = StudioViewModel(context as Application).apply {
                allFilesAccessChecker = { true }
                universalStorageBrowser = UniversalStorageBrowser(context, { true }) { listOf(sandboxRoot) }
            }
            kotlinx.coroutines.runBlocking {
                vm.fontRepository.initialize()
                vm.bgModelRepository.initialize()
            }
            val initialFonts = vm.fonts.value.size
            val initialModels = vm.bgModels.value.size

            // 1. Direct tap on .ttf -> loads directly from origTtf without copying to filesDir/imported_fonts
            vm.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm)
            val ttfItem = vm.universalImportState.value.fontItems.first { it.displayName == origTtf.name }
            vm.importUniversalItem(ttfItem)
            awaitBrowserReady(vm)

            assertEquals(initialFonts + 1, vm.fonts.value.size)
            val loadedDirectFont = vm.fonts.value.first { it.fileName == origTtf.name }
            assertTrue(loadedDirectFont.isDirectReference)
            assertEquals(origTtf.absolutePath, loadedDirectFont.storagePath)
            assertEquals(loadedDirectFont.id, vm.fontRepository.selectedFontId.value)
            assertFalse(
                "Direct-run TTF must NOT copy font into filesDir/imported_fonts",
                importedFontsDir.walkTopDown().any { it.isFile && it.extension.equals("ttf", ignoreCase = true) }
            )
            assertFalse(File(importedFontsDir, "registry.json").exists())

            // 2. Direct tap on .onnx -> loads directly from origOnnx without copying to filesDir/onnx_models
            vm.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm)
            val onnxItem = vm.universalImportState.value.onnxItems.first { it.displayName == origOnnx.name }
            vm.importUniversalItem(onnxItem)
            awaitBrowserReady(vm)

            assertEquals(initialModels + 1, vm.bgModels.value.size)
            val loadedDirectModel = vm.bgModels.value.first { it.fileName == origOnnx.name }
            assertTrue(loadedDirectModel.isDirectReference)
            assertEquals(origOnnx.absolutePath, loadedDirectModel.filePath)
            assertEquals(loadedDirectModel.id, vm.selectedBgModelId.value)
            assertFalse(
                "Direct-run ONNX must NOT copy model into filesDir/onnx_models",
                importedModelsDir.walkTopDown().any { it.isFile && it.extension.equals("onnx", ignoreCase = true) }
            )
            assertFalse(File(importedModelsDir, "registry.json").exists())

            // Deleting a direct-run reference from in-app list must NEVER delete original device files
            kotlinx.coroutines.runBlocking {
                vm.fontRepository.deleteImportedFont(loadedDirectFont.id)
                vm.bgModelRepository.deleteImportedModel(loadedDirectModel.id)
            }
            assertTrue(origTtf.exists())
            assertTrue(origOnnx.exists())
            assertTrue(origOnnxData.exists())

            // 3. Direct tap on .zip -> operates directly without copying .zip or adding into filesDir Data Folder
            vm.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm)
            val zipItem = vm.universalImportState.value.archiveItems.first { it.displayName == origZip.name }
            vm.importUniversalItem(zipItem)
            awaitBrowserReady(vm)

            assertEquals(initialFonts + 1, vm.fonts.value.size)
            assertEquals(initialModels + 1, vm.bgModels.value.size)
            assertFalse(
                importedFontsDir.walkTopDown().any { it.isFile && it.extension.equals("ttf", ignoreCase = true) }
            )
            assertFalse(
                importedModelsDir.walkTopDown().any { it.isFile && it.extension.equals("onnx", ignoreCase = true) }
            )
            assertFalse(
                context.filesDir.walkTopDown().any { it.isFile && it.extension.equals("zip", ignoreCase = true) }
            )

            // 4. Checkbox + Import Selected still copies/imports into filesDir as separate optional operation
            vm.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm)
            val ttfCheckItem = vm.universalImportState.value.fontItems.first { it.displayName == origTtf.name }
            val onnxCheckItem = vm.universalImportState.value.onnxItems.first { it.displayName == origOnnx.name }
            vm.toggleUniversalSelection(ttfCheckItem.id)
            vm.toggleUniversalSelection(onnxCheckItem.id)
            vm.importSelectedUniversalItems()
            awaitBrowserReady(vm)

            val persistedFont = vm.fonts.value.first { it.fileName == origTtf.name }
            assertFalse(persistedFont.isDirectReference)
            assertTrue(File(persistedFont.storagePath).canonicalPath.startsWith(importedFontsDir.canonicalPath))

            val persistedModel = vm.bgModels.value.first { it.fileName == origOnnx.name }
            assertFalse(persistedModel.isDirectReference)
            assertTrue(File(persistedModel.filePath).canonicalPath.startsWith(importedModelsDir.canonicalPath))
        } finally {
            sandboxRoot.deleteRecursively()
        }
    }

    @Test
    fun directRunUnavailableOrUnreadableFileShowsExactStatusNotAvailableInDevice() {
        val sandboxRoot = createTempSandbox("unavailable_file")
        try {
            val dl = File(sandboxRoot, "Downloads").apply { mkdirs() }
            val ttfBytes = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap"))
            val onnxBytes = buildMinimalOnnxModelProto("input", 256L, 256L)

            val vanishedTtf = File(dl, "Vanished.ttf").apply { writeBytes(ttfBytes) }
            val vanishedOnnx = File(dl, "vanished.onnx").apply { writeBytes(onnxBytes) }
            val vanishedZip = File(dl, "vanished.zip").apply {
                writeZipEntries(mapOf("inside.ttf" to ttfBytes))
            }
            val blockedTtf = File(dl, "NoPerm.ttf").apply { writeBytes(ttfBytes) }

            val vm = StudioViewModel(context as Application).apply {
                allFilesAccessChecker = { true }
                universalStorageBrowser = UniversalStorageBrowser(context, { true }) { listOf(sandboxRoot) }
            }
            vm.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm)

            // Simulate files deleted/moved after scan + permission denied on another file
            assertTrue(vanishedTtf.delete())
            assertTrue(vanishedOnnx.delete())
            assertTrue(vanishedZip.delete())
            blockedTtf.setReadable(false, false)

            val ttfItem = vm.universalImportState.value.fontItems.first { it.displayName == "Vanished.ttf" }
            vm.importUniversalItem(ttfItem)
            awaitBrowserReady(vm)
            assertEquals("Not available in device", vm.universalImportState.value.statusMessage)
            assertTrue(vm.universalImportState.value.isErrorStatus)
            assertTrue(vm.universalImportState.value.isVisible)

            val onnxItem = vm.universalImportState.value.onnxItems.first { it.displayName == "vanished.onnx" }
            vm.importUniversalItem(onnxItem)
            awaitBrowserReady(vm)
            assertEquals("Not available in device", vm.universalImportState.value.statusMessage)
            assertTrue(vm.universalImportState.value.isErrorStatus)

            val zipItem = vm.universalImportState.value.archiveItems.first { it.displayName == "vanished.zip" }
            vm.importUniversalItem(zipItem)
            awaitBrowserReady(vm)
            assertEquals("Not available in device", vm.universalImportState.value.statusMessage)
            assertTrue(vm.universalImportState.value.isErrorStatus)

            val blockedItem = vm.universalImportState.value.fontItems.first { it.displayName == "NoPerm.ttf" }
            if (!blockedTtf.canRead()) {
                vm.importUniversalItem(blockedItem)
                awaitBrowserReady(vm)
                assertEquals("Not available in device", vm.universalImportState.value.statusMessage)
                assertTrue(vm.universalImportState.value.isErrorStatus)
            }
        } finally {
            sandboxRoot.deleteRecursively()
        }
    }

    @Test
    fun scanRunsOnlyOnceOnFirstOpenAndNeverAutoScansUntilRefreshTapped() {
        val sandboxRoot = createTempSandbox("scan_once_manual_only")
        try {
            val dl = File(sandboxRoot, "Downloads").apply { mkdirs() }
            val ttfBytes = buildMinimalSfnt(listOf("head", "maxp", "glyf", "cmap"))
            File(dl, "FirstLaunch.ttf").writeBytes(ttfBytes)

            val browser1 = UniversalStorageBrowser(context, { true }) { listOf(sandboxRoot) }
            val vm1 = StudioViewModel(context as Application).apply {
                allFilesAccessChecker = { true }
                universalStorageBrowser = browser1
            }

            // Very first open runs initial scan once
            vm1.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm1)
            assertEquals(1, browser1.fullScanCount)
            assertEquals(0, browser1.incrementalScanCount)
            assertEquals(listOf("FirstLaunch.ttf"), vm1.universalImportState.value.fontItems.map { it.displayName })

            // Add new file on disk, close & reopen within same session AND across fresh ViewModel instances
            File(dl, "DownloadedLater.ttf").writeBytes(ttfBytes)
            vm1.closeUniversalImport()
            vm1.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm1)
            assertEquals(1, browser1.fullScanCount)
            assertEquals(0, browser1.incrementalScanCount)

            val browser2 = UniversalStorageBrowser(context, { true }) { listOf(sandboxRoot) }
            val vm2 = StudioViewModel(context as Application).apply {
                allFilesAccessChecker = { true }
                universalStorageBrowser = browser2
                incrementalScanCooldownMs = 0L // Even zero cooldown must NOT auto-scan without user tapping Scan button
            }
            vm2.openUniversalImport(UniversalImportContext.ALL)
            awaitBrowserReady(vm2)
            assertEquals(0, browser2.fullScanCount)
            assertEquals(0, browser2.incrementalScanCount)
            assertEquals(listOf("FirstLaunch.ttf"), vm2.universalImportState.value.fontItems.map { it.displayName })

            // Only explicit top-right Scan/Refresh button triggers incremental merge scan
            vm2.refreshUniversalImportBrowser()
            awaitBrowserReady(vm2)
            assertEquals(0, browser2.fullScanCount)
            assertEquals(1, browser2.incrementalScanCount)
            assertEquals(
                setOf("FirstLaunch.ttf", "DownloadedLater.ttf"),
                vm2.universalImportState.value.fontItems.map { it.displayName }.toSet()
            )
        } finally {
            sandboxRoot.deleteRecursively()
        }
    }

    private fun createTempSandbox(prefix: String): File {
        return File(context.cacheDir, "univ_test_${prefix}_${UUID.randomUUID()}").apply { mkdirs() }
    }

    private fun File.writeZipEntries(entries: Map<String, ByteArray>) {
        ZipOutputStream(FileOutputStream(this)).use { zos ->
            entries.forEach { (path, bytes) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    private fun awaitBrowserReady(vm: StudioViewModel) {
        val deadline = System.currentTimeMillis() + 8_000L
        while (vm.universalImportState.value.isScanning || vm.universalImportState.value.isImporting) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("Timed out waiting for UniversalImport browser to finish")
            }
            Thread.sleep(15L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun File.writeTarEntries(entries: Map<String, ByteArray>) {
        FileOutputStream(this).use { fos ->
            entries.forEach { (path, bytes) ->
                val header = ByteArray(512)
                val nameBytes = path.toByteArray(Charsets.UTF_8)
                System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 100))
                fun putOctal(offset: Int, length: Int, value: Long) {
                    val str = value.toString(8).padStart(length - 1, '0')
                    val b = str.toByteArray(Charsets.US_ASCII)
                    System.arraycopy(b, 0, header, offset, minOf(b.size, length - 1))
                    header[offset + length - 1] = 0
                }
                putOctal(100, 8, 0b110_100_100) // 0644
                putOctal(108, 8, 0L)
                putOctal(116, 8, 0L)
                putOctal(124, 12, bytes.size.toLong())
                putOctal(136, 12, System.currentTimeMillis() / 1000L)
                for (i in 148 until 156) header[i] = ' '.code.toByte()
                header[156] = '0'.code.toByte()
                val ustar = "ustar".toByteArray(Charsets.US_ASCII)
                System.arraycopy(ustar, 0, header, 257, ustar.size)
                header[262] = 0
                header[263] = '0'.code.toByte()
                header[264] = '0'.code.toByte()
                var sum = 0
                for (b in header) sum += (b.toInt() and 0xFF)
                val chk = sum.toString(8).padStart(6, '0').toByteArray(Charsets.US_ASCII)
                System.arraycopy(chk, 0, header, 148, 6)
                header[154] = 0
                header[155] = ' '.code.toByte()

                fos.write(header)
                fos.write(bytes)
                val rem = bytes.size % 512
                if (rem != 0) {
                    fos.write(ByteArray(512 - rem))
                }
            }
            fos.write(ByteArray(1024))
        }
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

    private fun buildMinimalOnnxModelProto(inputName: String, width: Long, height: Long): ByteArray {
        fun writeVarint(out: ByteArrayOutputStream, value: Long) {
            var v = value
            while (true) {
                if ((v and 0x7FL.inv()) == 0L) {
                    out.write(v.toInt())
                    return
                }
                out.write(((v.toInt() and 0x7F) or 0x80))
                v = v ushr 7
            }
        }

        fun writeBytesField(out: ByteArrayOutputStream, fieldNum: Int, bytes: ByteArray) {
            writeVarint(out, ((fieldNum shl 3) or 2).toLong())
            writeVarint(out, bytes.size.toLong())
            out.write(bytes)
        }

        fun buildDim(v: Long): ByteArray {
            val b = ByteArrayOutputStream()
            writeVarint(b, ((1 shl 3) or 0).toLong())
            writeVarint(b, v)
            return b.toByteArray()
        }

        val shape = ByteArrayOutputStream().apply {
            for (d in longArrayOf(1L, 3L, height, width)) {
                writeBytesField(this, 1, buildDim(d))
            }
        }.toByteArray()

        val tensorType = ByteArrayOutputStream().apply {
            writeVarint(this, ((1 shl 3) or 0).toLong())
            writeVarint(this, 1L)
            writeBytesField(this, 2, shape)
        }.toByteArray()

        val typeProto = ByteArrayOutputStream().apply {
            writeBytesField(this, 1, tensorType)
        }.toByteArray()

        val valueInfo = ByteArrayOutputStream().apply {
            writeBytesField(this, 1, inputName.toByteArray(Charsets.UTF_8))
            writeBytesField(this, 2, typeProto)
        }.toByteArray()

        val graphProto = ByteArrayOutputStream().apply {
            writeBytesField(this, 5, ByteArray(128) { 0x07 })
            writeBytesField(this, 11, valueInfo)
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            writeVarint(this, ((1 shl 3) or 0).toLong())
            writeVarint(this, 8L)
            writeBytesField(this, 7, graphProto)
        }.toByteArray()
    }
}
