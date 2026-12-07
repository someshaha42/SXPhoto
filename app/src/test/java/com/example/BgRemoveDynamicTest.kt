package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.bgremove.BgInferenceTimeEstimator
import com.example.bgremove.BgModelRepository
import com.example.bgremove.BgRemovalProgressState
import com.example.bgremove.DynamicOnnxEngine
import com.example.bgremove.MatteCompositor
import com.example.bgremove.OnnxModelMetadata
import com.example.bgremove.OnnxNormalizationMode
import com.example.model.ImageLayer
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
import com.example.ui.components.BgRemoveToolPanel
import com.example.ui.screens.EditorScreen
import com.example.ui.theme.PixelForgeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BgRemoveDynamicTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun zipImporterExtractsOnnxModelsAndExternalDataWhileSkippingNonModelFiles(): Unit = runBlocking {
        val tmpZip = File(context.cacheDir, "models_bundle_${System.nanoTime()}.zip")
        ZipOutputStream(FileOutputStream(tmpZip)).use { zos ->
            zos.putNextEntry(ZipEntry("nested/u2net_human_seg.onnx"))
            zos.write(ByteArray(512) { 0x22 })
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("nested/u2net_human_seg.onnx.data"))
            zos.write(ByteArray(1024) { 0x44 })
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("nested/isnet-anime.onnx"))
            zos.write(ByteArray(512) { 0x33 })
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("README.txt"))
            zos.write("ignore me".toByteArray())
            zos.closeEntry()
        }

        val repo = BgModelRepository(context)
        val outcome = repo.importZipFileDirectly(tmpZip)
        assertEquals(2, outcome.imported.size)
        assertEquals(1, outcome.skippedCount)

        val models = repo.models.value
        assertTrue(models.any { it.fileName == "u2net_human_seg.onnx" })
        assertTrue(models.any { it.fileName == "isnet-anime.onnx" })
        val human = models.first { it.fileName == "u2net_human_seg.onnx" }
        assertTrue("External .data companion size must be tracked", human.externalDataSizeBytes >= 1024L)

        tmpZip.delete()
    }

    @Test
    fun bundledOnnxModelsAndDetectorsAreCompletelyRemoved() {
        val assetList = context.assets.list("models")?.toSet().orEmpty()
        assertFalse("yolov8n.onnx must be removed", "yolov8n.onnx" in assetList)
        assertFalse("modnet_photographic_portrait_matting.onnx must be removed", "modnet_photographic_portrait_matting.onnx" in assetList)
        assertFalse("silueta.onnx must be removed", "silueta.onnx" in assetList)
        assertTrue("assets/models should contain zero .onnx files", assetList.none { it.endsWith(".onnx", ignoreCase = true) })

        val repo = BgModelRepository(context)
        assertTrue("No built-in models should exist before user import", repo.refreshModels().isEmpty())
    }

    @Test
    fun streamingProtobufInspectorParsesOnnxHeaderAndFormatsMultiGbSizes() {
        val onnxBytes = buildMinimalOnnxModelProto(inputName = "pixel_values", width = 1024L, height = 1024L)
        val onnxFile = File(context.cacheDir, "birefnet_test_${System.nanoTime()}.onnx")
        onnxFile.writeBytes(onnxBytes)

        val inspected = DynamicOnnxEngine.inspectModelFileLightweight(onnxFile)
        assertEquals(1024, inspected.inputWidth)
        assertEquals(1024, inspected.inputHeight)
        assertEquals("1024×1024 NCHW", inspected.inputSpecSummary)

        val fiveGbMeta = OnnxModelMetadata(
            id = "imported:huge.onnx",
            displayName = "huge.onnx",
            fileName = "huge.onnx",
            fileSizeBytes = 5L * 1024L * 1024L * 1024L
        )
        assertEquals("5.00 GB", fiveGbMeta.formattedSize)

        val twoAndHalfGbExternal = OnnxModelMetadata(
            id = "imported:split.onnx",
            displayName = "split.onnx",
            fileName = "split.onnx",
            fileSizeBytes = 10L * 1024L * 1024L,
            externalDataSizeBytes = (2.5 * 1024 * 1024 * 1024).toLong()
        )
        assertTrue(twoAndHalfGbExternal.formattedSize.endsWith("GB"))
        onnxFile.delete()
    }

    @Test
    fun streamingProtobufInspectorSkipsWeightInputsAndUsesFixedOutputFallback() {
        val onnxBytes = buildProtoWithWeightInputAndFixedOutput(width = 512L, height = 512L)
        val onnxFile = File(context.cacheDir, "swin_dynamic_in_${System.nanoTime()}.onnx")
        onnxFile.writeBytes(onnxBytes)

        val inspected = DynamicOnnxEngine.inspectModelFileLightweight(onnxFile)
        assertEquals(512, inspected.inputWidth)
        assertEquals(512, inspected.inputHeight)
        assertEquals("512×512 NCHW", inspected.inputSpecSummary)
        onnxFile.delete()
    }

    @Test
    fun uriImporterSkipsNonModelConfigFilesWhileAcceptingShardedData(): Unit = runBlocking {
        val modelFile = File(context.cacheDir, "sharded_seg_${System.nanoTime()}.onnx").apply {
            writeBytes(buildMinimalOnnxModelProto("input", 512L, 512L))
        }
        val shardFile = File(context.cacheDir, "${modelFile.name}.data_0").apply {
            writeBytes(ByteArray(2048) { 0x11 })
        }
        val jsonFile = File(context.cacheDir, "config_${System.nanoTime()}.json").apply {
            writeText("{\"ignore\": true}")
        }

        val repo = BgModelRepository(context)
        val outcome = repo.importFromUris(
            listOf(Uri.fromFile(modelFile), Uri.fromFile(shardFile), Uri.fromFile(jsonFile))
        )
        assertEquals(1, outcome.imported.size)
        assertEquals(1, outcome.skippedCount)
        assertTrue(outcome.imported.first().externalDataSizeBytes >= 2048L)

        modelFile.delete()
        shardFile.delete()
        jsonFile.delete()
    }

    @Test
    fun timerFormatterAndCalibratedEstimatorWorkAcrossTenthsAndMinutes() {
        assertEquals("00:00", BgInferenceTimeEstimator.formatTimerSeconds(0.1f))
        assertEquals("00:01", BgInferenceTimeEstimator.formatTimerSeconds(1.2f))
        assertEquals("00:10", BgInferenceTimeEstimator.formatTimerSeconds(10.0f))
        assertEquals("00:59", BgInferenceTimeEstimator.formatTimerSeconds(59.9f))
        assertEquals("01:00", BgInferenceTimeEstimator.formatTimerSeconds(60.0f))
        assertEquals("01:05", BgInferenceTimeEstimator.formatTimerSeconds(65.0f))
        assertEquals("00:14", BgInferenceTimeEstimator.formatTimerMs(14_200L))

        val estimator = BgInferenceTimeEstimator(context)
        val model = OnnxModelMetadata(
            id = "imported:BiRefNet-general-bb_swin_v1_tiny.onnx",
            displayName = "BiRefNet-general-bb_swin_v1_tiny.onnx",
            fileName = "BiRefNet-general-bb_swin_v1_tiny.onnx",
            fileSizeBytes = 214L * 1024L * 1024L,
            inputWidth = 1024,
            inputHeight = 1024
        )
        val coldEst = estimator.estimateTotalDurationMs(model, isSessionWarm = false, sourcePixels = 2_000_000L)
        val warmEst = estimator.estimateTotalDurationMs(model, isSessionWarm = true, sourcePixels = 2_000_000L)
        assertTrue("Cold estimate ($coldEst) should exceed warm estimate ($warmEst)", coldEst > warmEst)

        estimator.recordActualTiming(model, coldLoadMs = 3200L, inferenceAndPostMs = 9500L)
        val calibratedCold = estimator.estimateTotalDurationMs(model, isSessionWarm = false, sourcePixels = 2_000_000L)
        val calibratedWarm = estimator.estimateTotalDurationMs(model, isSessionWarm = true, sourcePixels = 2_000_000L)
        assertEquals(12_700L, calibratedCold)
        assertEquals(9_500L, calibratedWarm)
    }

    @Test
    fun runningModelCardReplacesModelNameAndSizeWithLiveStartEndTimerUi() {
        val model = OnnxModelMetadata(
            id = "imported:BiRefNet-tiny.onnx",
            displayName = "BiRefNet-tiny.onnx",
            fileName = "BiRefNet-tiny.onnx",
            fileSizeBytes = 213L * 1024L * 1024L,
            inputWidth = 1024,
            inputHeight = 1024,
            inputSpecSummary = "1024×1024 NCHW"
        )
        val progress = BgRemovalProgressState(
            modelId = model.id,
            startEpochMs = 1_700_000_000_000L,
            estimatedTotalMs = 14_200L,
            elapsedMs = 3_400L
        )
        var cancelledClicked = false

        composeRule.setContent {
            PixelForgeTheme {
                Box(modifier = Modifier.size(380.dp, 320.dp)) {
                    BgRemoveToolPanel(
                        models = listOf(model),
                        selectedModelId = model.id,
                        runningModelId = model.id,
                        appliedModelId = null,
                        isRemoving = true,
                        isImporting = false,
                        hasSelectedImage = true,
                        statusText = "Processing...",
                        qualityScore = null,
                        bgRemovalProgress = progress,
                        onImportClick = {},
                        onProcessOrApplyClick = {},
                        onCancelClick = { cancelledClicked = true },
                        onSelectModel = {},
                        onDeleteModel = {},
                        onOpenEraserClick = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("bg_remove_model_list")
            .performScrollToNode(hasTestTag("bg_model_item_${model.id}"))
        composeRule.onNodeWithTag("bg_model_running_start_${model.id}")
            .assertIsDisplayed()
            .assertTextContains("START")
            .assertTextContains("00:03")
        composeRule.onNodeWithTag("bg_model_running_end_${model.id}")
            .assertIsDisplayed()
            .assertTextContains("END")
            .assertTextContains("00:14")
        composeRule.onAllNodesWithTag("bg_model_running_clock_${model.id}").assertCountEquals(0)
        // Original model card name & size text lines anywhere in the panel must be hidden while processing
        composeRule.onAllNodesWithText("BiRefNet-tiny.onnx", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithTag("bg_model_delete_${model.id}").assertCountEquals(0)
        composeRule.onAllNodesWithTag("bg_model_norm_${model.id}").assertCountEquals(0)

        composeRule.onNodeWithTag("bg_remove_process_button")
            .assertIsDisplayed()
            .assertTextContains("Cancel")
            .performClick()
        assertTrue(cancelledClicked)
    }

    @Test
    fun dynamicPostProcessorHandlesLogits() {
        val logits = floatArrayOf(-5f, 5f, 0f, 4f)
        val model = OnnxModelMetadata(
            id = "imported:birefnet.onnx",
            displayName = "birefnet.onnx",
            fileName = "birefnet.onnx",
            normalization = OnnxNormalizationMode.IMAGENET
        )
        val processed = DynamicOnnxEngine.postProcessMaskValues(logits, 2, 2, model)
        assertTrue(processed[0] < 0.02f)
        assertTrue(processed[1] > 0.98f)
        assertEquals(0.5f, processed[2], 0.02f)
    }

    @Test
    fun upsampleAndColorGuidedFilterSnapEdgesToObjectBoundary() {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val isFg = x in 16..47 && y in 16..47
                bmp.setPixel(x, y, if (isFg) Color.rgb(210, 30, 30) else Color.WHITE)
            }
        }
        val coarse = FloatArray(32 * 32) { idx ->
            val x = idx % 32
            val y = idx / 32
            if (x in 8..23 && y in 8..23) 0.95f else 0.05f
        }
        val upsampled = MatteCompositor.upsampleAlphaMask(coarse, 32, 32, size, size)
        val refined = MatteCompositor.refineMatteWithImageGuidance(bmp, upsampled, size, size, radius = 3, eps = 0.002f)

        assertTrue("Center pixel should be foreground", refined[32 * size + 32] > 0.9f)
        assertTrue("Edge pixel inside boundary should stay preserved", refined[18 * size + 18] > 0.55f)
        assertTrue("Outer background corner must be cleanly zero", refined[2 * size + 2] < 0.08f)
        bmp.recycle()
    }

    @Test
    fun clickingRemoveShowsEmptyImportPromptThenListsImportedRemoverModel(): Unit = runBlocking {
        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()

        // No built-in models by default
        assertNull(vm.selectedBgModelId.value)
        assertTrue(vm.bgModels.value.isEmpty())

        val photoFile = File(context.cacheDir, "sample_layer_${System.nanoTime()}.png")
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(80, 120, 200))
        }
        FileOutputStream(photoFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val imgLayer = ImageLayer(
            name = "Sample",
            uriString = photoFile.absolutePath,
            originalWidth = 64,
            originalHeight = 64
        )
        val field = StudioViewModel::class.java.getDeclaredField("_document").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val docFlow = field.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<com.example.model.ProjectDocument>
        docFlow.value = docFlow.value.copy(layers = listOf(imgLayer), selectedLayerId = imgLayer.id)

        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onPickPhotosDirect = {},
                    onOpenFontLibrary = {},
                    onImportBgModelsClick = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("top_tool_remove").performClick()
        composeRule.waitForIdle()

        assertFalse("Clicking Remove tab must NOT auto-start background removal", vm.isRemovingBackground.value)
        assertEquals(ToolDrawerTab.REMOVE, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("bottom_dock_area").assertDoesNotExist()
        composeRule.onNodeWithTag("bg_remove_options_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("bg_remove_import_button").assertIsDisplayed()
        composeRule.onNodeWithTag("bg_remove_process_button").assertIsDisplayed()
        composeRule.onNodeWithTag("bg_remove_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("Current: No ONNX model imported").assertIsDisplayed()

        // Import a user ONNX remover model and verify it populates & selects cleanly without user norm-choice chip
        val tmpAnime = File(context.cacheDir, "isnet-anime.onnx").apply {
            writeBytes(buildMinimalOnnxModelProto("input", 1024L, 1024L))
        }
        vm.bgModelRepository.importFromUris(listOf(Uri.fromFile(tmpAnime)))
        kotlinx.coroutines.delay(50)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("bg_remove_model_list")
            .performScrollToNode(hasTestTag("bg_model_item_imported:isnet-anime.onnx"))
        composeRule.onNodeWithTag("bg_model_item_imported:isnet-anime.onnx")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals("imported:isnet-anime.onnx", vm.selectedBgModelId.value)
        composeRule.onAllNodesWithTag("bg_model_norm_imported:isnet-anime.onnx").assertCountEquals(0)

        assertEquals(0, composeRule.onAllNodesWithTag("bg_remove_close_button").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("bg_remove_eraser_button").assertIsDisplayed()

        composeRule.onNodeWithTag("top_tool_position").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("position_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_dock_area").assertDoesNotExist()

        tmpAnime.delete()
        photoFile.delete()
    }

    @Test
    fun cancelDuringRemovalResetsStateAndKeepsEndTimerFixed(): Unit = runBlocking {
        val vm = StudioViewModel(context as android.app.Application)
        vm.createNewProject()

        val customOnnx = File(context.cacheDir, "cancel_test_${System.nanoTime()}.onnx").apply {
            writeBytes(buildMinimalOnnxModelProto("input", 512L, 512L))
        }
        vm.bgModelRepository.importFromUris(listOf(Uri.fromFile(customOnnx)))
        val importedId = vm.bgModelRepository.models.value.first().id
        vm.selectBgRemovalModel(importedId)

        val photoFile = File(context.cacheDir, "cancel_layer_${System.nanoTime()}.png")
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(80, 120, 200))
        }
        FileOutputStream(photoFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val imgLayer = ImageLayer(
            name = "Sample",
            uriString = photoFile.absolutePath,
            originalWidth = 64,
            originalHeight = 64
        )
        val field = StudioViewModel::class.java.getDeclaredField("_document").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val docFlow = field.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<com.example.model.ProjectDocument>
        docFlow.value = docFlow.value.copy(layers = listOf(imgLayer), selectedLayerId = imgLayer.id)

        vm.bgInferenceTimeEstimator.recordActualTiming(
            model = vm.bgModelRepository.models.value.first(),
            coldLoadMs = 0L,
            inferenceAndPostMs = 1000L
        )

        val enteredInference = kotlinx.coroutines.CompletableDeferred<Unit>()
        vm.backgroundRemover = object : com.example.bgremove.BackgroundRemover {
            override suspend fun predictForegroundMatte(
                sourceBitmap: Bitmap,
                model: OnnxModelMetadata
            ): com.example.bgremove.MattePrediction {
                enteredInference.complete(Unit)
                kotlinx.coroutines.delay(5000L)
                return com.example.bgremove.MattePrediction(FloatArray(16) { 1f }, 4, 4)
            }
        }

        vm.applyOrProcessSelectedBgModel()
        kotlinx.coroutines.withTimeout(3000L) {
            while (!enteredInference.isCompleted) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                kotlinx.coroutines.delay(25L)
            }
        }
        assertTrue(vm.isRemovingBackground.value)
        val initialEnd = vm.bgRemovalProgress.value?.estimatedTotalMs
        assertTrue(initialEnd != null && initialEnd >= 1000L)

        // Advance simulated main looper + wall clock past initialEnd (1000ms) and verify estimatedTotalMs remains fixed
        repeat(6) {
            Thread.sleep(220L)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(java.time.Duration.ofMillis(250L))
        }
        assertEquals(initialEnd, vm.bgRemovalProgress.value?.estimatedTotalMs)
        assertTrue((vm.bgRemovalProgress.value?.elapsedMs ?: 0L) >= 1000L)

        // Cancel cleanly resets running state
        vm.cancelBgRemoval()
        assertFalse(vm.isRemovingBackground.value)
        assertNull(vm.runningBgModelId.value)
        assertNull(vm.bgRemovalProgress.value)
        assertEquals("Processing cancelled", vm.bgRemovalStatusText.value)

        vm.bgModelRepository.deleteImportedModel(importedId)
        customOnnx.delete()
        photoFile.delete()
    }

    private fun buildProtoWithWeightInputAndFixedOutput(width: Long, height: Long): ByteArray {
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
            if (v > 0L) {
                writeVarint(b, ((1 shl 3) or 0).toLong())
                writeVarint(b, v)
            } else {
                writeBytesField(b, 2, "dyn".toByteArray(Charsets.UTF_8))
            }
            return b.toByteArray()
        }

        fun buildValueInfo(name: String, dims: LongArray): ByteArray {
            val shape = ByteArrayOutputStream().apply {
                for (d in dims) writeBytesField(this, 1, buildDim(d))
            }.toByteArray()
            val tensorType = ByteArrayOutputStream().apply {
                writeVarint(this, ((1 shl 3) or 0).toLong())
                writeVarint(this, 1L)
                writeBytesField(this, 2, shape)
            }.toByteArray()
            val typeProto = ByteArrayOutputStream().apply {
                writeBytesField(this, 1, tensorType)
            }.toByteArray()
            return ByteArrayOutputStream().apply {
                writeBytesField(this, 1, name.toByteArray(Charsets.UTF_8))
                writeBytesField(this, 2, typeProto)
            }.toByteArray()
        }

        val graphProto = ByteArrayOutputStream().apply {
            // Conv weight falsely listed in GraphProto.input (old opset pattern)
            writeBytesField(this, 11, buildValueInfo("encoder.conv1.weight", longArrayOf(64L, 3L, 3L, 3L)))
            // Dynamic real image input [-1, 3, -1, -1]
            writeBytesField(this, 11, buildValueInfo("input_image", longArrayOf(-1L, 3L, -1L, -1L)))
            // Fixed output [1, 1, H, W]
            writeBytesField(this, 12, buildValueInfo("output_mask", longArrayOf(1L, 1L, height, width)))
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            writeVarint(this, ((1 shl 3) or 0).toLong())
            writeVarint(this, 8L)
            writeBytesField(this, 7, graphProto)
        }.toByteArray()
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
            writeVarint(this, 1L) // FLOAT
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
            // Simulate a weight initializer blob (field 5) before input (field 11)
            writeBytesField(this, 5, ByteArray(128) { 0x07 })
            writeBytesField(this, 11, valueInfo)
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            writeVarint(this, ((1 shl 3) or 0).toLong())
            writeVarint(this, 8L) // ir_version = 8
            writeBytesField(this, 7, graphProto)
        }.toByteArray()
    }
}
