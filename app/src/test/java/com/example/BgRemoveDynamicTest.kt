package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.bgremove.BgModelRepository
import com.example.bgremove.DynamicOnnxEngine
import com.example.bgremove.MatteCompositor
import com.example.bgremove.OnnxModelMetadata
import com.example.bgremove.OnnxNormalizationMode
import com.example.model.ImageLayer
import com.example.ui.StudioViewModel
import com.example.ui.ToolDrawerTab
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

        assertEquals(ToolDrawerTab.REMOVE, vm.activeToolDrawer.value)
        composeRule.onNodeWithTag("bottom_dock_area").assertDoesNotExist()
        composeRule.onNodeWithTag("bg_remove_options_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("bg_remove_import_button").assertIsDisplayed()
        composeRule.onNodeWithTag("bg_remove_process_button").assertIsDisplayed()
        composeRule.onNodeWithTag("bg_remove_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("Current: No ONNX model imported").assertIsDisplayed()

        // Import a user ONNX remover model and verify it populates & selects cleanly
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

        assertEquals(0, composeRule.onAllNodesWithTag("bg_remove_close_button").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("bg_remove_eraser_button").assertIsDisplayed()

        composeRule.onNodeWithTag("top_tool_position").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("position_tool_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_dock_area").assertDoesNotExist()

        tmpAnime.delete()
        photoFile.delete()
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
