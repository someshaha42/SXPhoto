package com.example

import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.bgremove.CompatibilityStatus
import com.example.bgremove.DeviceMemorySnapshot
import com.example.bgremove.DynamicOnnxEngine
import com.example.bgremove.ExecutionBackend
import com.example.bgremove.OnnxCompatibilityEngine
import com.example.bgremove.OnnxMemoryAndMonitor
import com.example.bgremove.OnnxModelAdapterRegistry
import com.example.bgremove.OnnxModelMetadata
import com.example.bgremove.OnnxNormalizationMode
import com.example.bgremove.OnnxSpatialAndIoProcessor
import com.example.bgremove.OnnxTensorSpecSnapshot
import com.example.bgremove.SpatialAdaptationMode
import com.example.bgremove.StageTimingsSnapshot
import com.example.ui.components.BgRemoveToolPanel
import com.example.ui.components.CompatibilityReportDialog
import com.example.ui.theme.PixelForgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.EnumSet

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnnxAdaptiveCompatibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun protobufHeaderInspectionExtractsArchitectureSpecsInitializersAndDomains() {
        val bytes = buildSyntheticOnnxProto(
            irVersion = 9L,
            opsetVersion = 17L,
            producerName = "pytorch",
            graphName = "birefnet_main",
            inputName = "pixel_values",
            inputDims = longArrayOf(1L, 3L, 1024L, 1024L),
            outputName = "output_matte",
            outputDims = longArrayOf(1L, 1L, 1024L, 1024L),
            ops = listOf("Conv", "LayerNormalization", "Gelu", "Resize", "Sigmoid"),
            initializerDim = longArrayOf(64L, 3L, 3L, 3L),
            customDomain = "com.custom.ai"
        )
        val tmp = File(context.cacheDir, "inspect_birefnet_test.onnx").apply { writeBytes(bytes) }
        try {
            val inspected = DynamicOnnxEngine.inspectModelFileLightweight(
                file = tmp,
                existingId = "imported:BiRefNet-general.onnx"
            )
            assertEquals(9, inspected.irVersion)
            assertEquals(17, inspected.opsetVersion)
            assertEquals("pytorch", inspected.producerName)
            assertEquals("birefnet_main", inspected.graphName)
            assertEquals("birefnet_rmbg2", inspected.adapterId)
            assertEquals(1024, inspected.inputWidth)
            assertEquals(1024, inspected.inputHeight)
            assertTrue(inspected.parameterCountEstimate >= 64L * 3L * 3L * 3L)
            assertEquals(1, inspected.initializerCount)
            assertTrue(inspected.inputSpecs.any { it.name == "pixel_values" })
            assertTrue(inspected.outputSpecs.any { it.name == "output_matte" })
            assertTrue(inspected.operatorDomains.contains("com.custom.ai"))
            assertTrue(inspected.operatorTypes.contains("LayerNormalization"))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun adapterRegistrySelectsDistinctProfilesAndRoutesProvidersSafely() {
        val biref = OnnxModelMetadata(
            id = "imported:birefnet-lite.onnx",
            displayName = "birefnet-lite.onnx",
            fileName = "birefnet-lite.onnx",
            opsetVersion = 17,
            operatorTypes = listOf("Conv", "LayerNormalization", "Gelu", "MultiHeadAttention")
        )
        val modnet = OnnxModelMetadata(
            id = "imported:modnet_photographic.onnx",
            displayName = "modnet_photographic.onnx",
            fileName = "modnet_photographic.onnx",
            opsetVersion = 13,
            operatorTypes = listOf("Conv", "Relu", "Resize", "Sigmoid")
        )
        val customOpModel = OnnxModelMetadata(
            id = "imported:unsupported_custom.onnx",
            displayName = "unsupported_custom.onnx",
            fileName = "unsupported_custom.onnx",
            opsetVersion = 17,
            operatorTypes = listOf("Conv", "ExoticVendorKernel"),
            operatorDomains = listOf("com.vendor.exotic")
        )

        val birefProfile = OnnxModelAdapterRegistry.resolveAdapter(biref)
        val modnetProfile = OnnxModelAdapterRegistry.resolveAdapter(modnet)
        assertEquals("birefnet_rmbg2", birefProfile.adapterId)
        assertEquals(512, birefProfile.defaultWidth)
        assertEquals(OnnxNormalizationMode.IMAGENET, birefProfile.defaultNormalization)

        assertEquals("modnet", modnetProfile.adapterId)
        assertEquals(SpatialAdaptationMode.DYNAMIC_NATIVE, modnetProfile.preferredSpatialMode)
        assertEquals(OnnxNormalizationMode.MINUS_ONE_TO_ONE, modnetProfile.defaultNormalization)

        val birefOpEval = OnnxModelAdapterRegistry.analyzeOperators(biref)
        val snap = DeviceMemorySnapshot(
            totalSystemRamBytes = 8L * 1024 * 1024 * 1024,
            availableSystemRamBytes = 4L * 1024 * 1024 * 1024,
            appMaxHeapBytes = 512L * 1024 * 1024,
            appUsedHeapBytes = 64L * 1024 * 1024,
            appFreeHeapBytes = 448L * 1024 * 1024,
            nativeHeapAllocatedBytes = 32L * 1024 * 1024,
            isLowMemory = false
        )
        val memEval = OnnxMemoryAndMonitor.assessModelMemoryCompatibility(
            snapshot = snap,
            model = biref,
            adapter = birefProfile,
            targetW = 512,
            targetH = 512,
            optLevel = OrtSession.SessionOptions.OptLevel.ALL_OPT
        )
        val epEval = OnnxModelAdapterRegistry.evaluateExecutionProviders(
            model = biref,
            opAssessment = birefOpEval,
            mem = memEval,
            availableProviders = EnumSet.of(OrtProvider.CPU, OrtProvider.XNNPACK, OrtProvider.NNAPI),
            incompatibleForModel = emptySet<ExecutionBackend>(),
            cachedLatencies = emptyMap<ExecutionBackend, Long>()
        )
        assertFalse("Transformer ops must exclude NNAPI", epEval.nnapiEligible)
        assertTrue(epEval.evaluatedProviders.contains(ExecutionBackend.XNNPACK.label))
        assertTrue(epEval.evaluatedProviders.contains(ExecutionBackend.CPU.label))

        val customOpEval = OnnxModelAdapterRegistry.analyzeOperators(customOpModel)
        assertEquals(CompatibilityStatus.NOT_SUPPORTED, customOpEval.status)
    }

    @Test
    fun memoryAssessorDetectsInsufficientRamClearlyWithoutCrashing() {
        val hugeModel = OnnxModelMetadata(
            id = "imported:huge.onnx",
            displayName = "huge.onnx",
            fileName = "huge.onnx",
            fileSizeBytes = 2_400L * 1024L * 1024L,
            inputWidth = 1024,
            inputHeight = 1024
        )
        val adapter = OnnxModelAdapterRegistry.resolveAdapter(hugeModel)
        val tightSnapshot = DeviceMemorySnapshot(
            totalSystemRamBytes = 4L * 1024 * 1024 * 1024,
            availableSystemRamBytes = 900L * 1024 * 1024,
            appMaxHeapBytes = 512L * 1024 * 1024,
            appUsedHeapBytes = 96L * 1024 * 1024,
            appFreeHeapBytes = 416L * 1024 * 1024,
            nativeHeapAllocatedBytes = 40L * 1024 * 1024,
            isLowMemory = false
        )

        val memEval = OnnxMemoryAndMonitor.assessModelMemoryCompatibility(
            snapshot = tightSnapshot,
            model = hugeModel,
            adapter = adapter,
            targetW = 1024,
            targetH = 1024,
            optLevel = OrtSession.SessionOptions.OptLevel.BASIC_OPT
        )

        assertFalse(memEval.hasSufficientMemory)
        assertEquals(CompatibilityStatus.INSUFFICIENT_RAM, memEval.status)
        assertTrue(memEval.summaryMessage.contains("INSUFFICIENT_RAM"))
        assertTrue(memEval.summaryMessage.contains("NOT_ENOUGH_RAM"))

        val timeouts = OnnxMemoryAndMonitor.computeAdaptiveTimeoutsMs(hugeModel, adapter, 1024, 1024)
        assertTrue(timeouts.initTimeoutMs >= 25_000L)
        assertTrue(timeouts.inferenceTimeoutMs >= 30_000L)
    }

    @Test
    fun spatialLetterboxPreservesAspectRatioAndUnpadsExactForegroundCoordinates() {
        val model = OnnxModelMetadata(
            id = "imported:isnet-general-use.onnx",
            displayName = "isnet-general-use.onnx",
            fileName = "isnet-general-use.onnx",
            inputWidth = 1024,
            inputHeight = 1024
        )
        val adapter = OnnxModelAdapterRegistry.resolveAdapter(model)
        val transform = OnnxSpatialAndIoProcessor.resolveSpatialAdaptation(
            sourceW = 1600,
            sourceH = 800,
            model = model,
            adapter = adapter,
            specFixedW = 1024,
            specFixedH = 1024
        )
        assertEquals(SpatialAdaptationMode.LETTERBOX_PAD, transform.mode)
        assertEquals(1024, transform.contentWidth)
        assertEquals(512, transform.contentHeight)
        assertEquals(0, transform.padLeft)
        assertEquals(256, transform.padTop)

        // Synthetic 1024x1024 mask where padded strips (y < 256 or y >= 768) are 0f and content region is 0.9f
        val paddedMask = FloatArray(1024 * 1024) { idx ->
            val y = idx / 1024
            if (y in 256 until 768) 0.9f else 0.0f
        }
        val unpadded = OnnxSpatialAndIoProcessor.unpadMaskToOriginalContent(paddedMask, 1024, 1024, transform)
        assertEquals(1024, unpadded.width)
        assertEquals(512, unpadded.height)
        assertTrue(unpadded.alpha.all { it > 0.85f })
    }

    @Test
    fun twelveStageCompatibilityReportAndDialogRenderAllChecks() {
        val modelFile = File(context.cacheDir, "isnet-anime.onnx").apply {
            writeBytes(
                buildSyntheticOnnxProto(
                    irVersion = 8L,
                    opsetVersion = 16L,
                    producerName = "pytorch",
                    graphName = "isnet",
                    inputName = "input_image",
                    inputDims = longArrayOf(1L, 3L, 1024L, 1024L),
                    outputName = "mask",
                    outputDims = longArrayOf(1L, 1L, 1024L, 1024L),
                    ops = listOf("Conv", "Relu", "Resize", "Sigmoid"),
                    initializerDim = longArrayOf(32L, 3L, 3L, 3L),
                    customDomain = null
                )
            )
        }
        try {
            val model = DynamicOnnxEngine.inspectModelFileLightweight(
                file = modelFile,
                existingId = "imported:isnet-anime.onnx"
            )
            val baseReport = OnnxCompatibilityEngine.evaluateStaticStages(
                context = context,
                model = model,
                availableProviders = EnumSet.of(OrtProvider.CPU, OrtProvider.XNNPACK),
                sourceW = 1920,
                sourceH = 1080
            )
            assertEquals(12, baseReport.stageResults.size)
            assertEquals(CompatibilityStatus.READY_TO_RUN, baseReport.overallStatus)

            val probeOutcome = OnnxSpatialAndIoProcessor.DummyProbeOutcome(
                initStatus = CompatibilityStatus.PASS,
                initDetail = "Initialized on XNNPACK in 120 ms.",
                dummyStatus = CompatibilityStatus.PASS,
                dummyDetail = "Controlled dummy inference succeeded in 48 ms.",
                outputStatus = CompatibilityStatus.PASS,
                outputDetail = "Verified mask [1, 1, 1024, 1024] range [0.00..0.99].",
                dummyElapsedMs = 48L,
                resolvedOutputSpecs = listOf(OnnxTensorSpecSnapshot("mask", listOf(1L, 1L, 1024L, 1024L), "FLOAT"))
            )
            val fullReport = OnnxCompatibilityEngine.finalizeReportWithActiveStages(
                baseReport = baseReport,
                epAssessment = baseReport.executionProviderAssessment,
                probeOutcome = probeOutcome,
                postMemAssessment = baseReport.memoryAssessment,
                stageTimings = StageTimingsSnapshot(
                    modelLoadMs = 100L,
                    runtimeInitMs = 120L,
                    preprocessingMs = 12L,
                    inferenceMs = 48L,
                    postprocessingMs = 9L,
                    dummyCheckMs = 48L,
                    totalMs = 289L
                )
            )
            assertEquals(CompatibilityStatus.PASS, fullReport.overallStatus)
            assertEquals(12, fullReport.stageResults.size)
            assertTrue(fullReport.stageResults.all { it.status == CompatibilityStatus.PASS })

            composeRule.setContent {
                PixelForgeTheme {
                    var inspectingId by remember { mutableStateOf<String?>(null) }
                    val reports = remember(fullReport) { mapOf(model.id to fullReport) }
                    Box(modifier = Modifier.size(400.dp, 420.dp)) {
                        BgRemoveToolPanel(
                            models = listOf(model),
                            selectedModelId = model.id,
                            runningModelId = null,
                            appliedModelId = null,
                            isRemoving = false,
                            isImporting = false,
                            hasSelectedImage = true,
                            statusText = "Ready",
                            qualityScore = null,
                            compatibilityReports = reports,
                            onImportClick = {},
                            onProcessOrApplyClick = {},
                            onSelectModel = {},
                            onDeleteModel = {},
                            onInspectCompatibility = { inspectingId = it },
                            onOpenEraserClick = {}
                        )
                        inspectingId?.let { id ->
                            reports[id]?.let { rep ->
                                CompatibilityReportDialog(
                                    report = rep,
                                    isRunningCheck = false,
                                    onRunFullCheck = {},
                                    onDismiss = { inspectingId = null }
                                )
                            }
                        }
                    }
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("bg_model_info_${model.id}")
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("onnx_compatibility_dialog").assertIsDisplayed()
            composeRule.onNodeWithText("Architecture & Tensor Contracts").assertIsDisplayed()
            composeRule.onNodeWithText("12-Stage Compatibility Checks")
                .performScrollTo()
                .assertIsDisplayed()
            composeRule.onNodeWithTag("onnx_compatibility_run_check_button")
                .assertIsDisplayed()
                .assertTextContains("Run Check")
            composeRule.onNodeWithTag("onnx_compatibility_close_button")
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("onnx_compatibility_dialog").assertDoesNotExist()
        } finally {
            modelFile.delete()
        }
    }

    private fun buildSyntheticOnnxProto(
        irVersion: Long,
        opsetVersion: Long,
        producerName: String,
        graphName: String,
        inputName: String,
        inputDims: LongArray,
        outputName: String,
        outputDims: LongArray,
        ops: List<String>,
        initializerDim: LongArray,
        customDomain: String?
    ): ByteArray {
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
                writeVarint(this, 1L) // FLOAT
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

        fun buildNode(opType: String, domain: String?): ByteArray {
            return ByteArrayOutputStream().apply {
                writeBytesField(this, 4, opType.toByteArray(Charsets.UTF_8))
                if (domain != null) {
                    writeBytesField(this, 7, domain.toByteArray(Charsets.UTF_8))
                }
            }.toByteArray()
        }

        fun buildInitializer(dims: LongArray): ByteArray {
            return ByteArrayOutputStream().apply {
                for (d in dims) {
                    writeVarint(this, ((1 shl 3) or 0).toLong())
                    writeVarint(this, d)
                }
                writeBytesField(this, 8, "w_conv1".toByteArray(Charsets.UTF_8))
            }.toByteArray()
        }

        val graphProto = ByteArrayOutputStream().apply {
            ops.forEachIndexed { idx, op ->
                val dom = if (customDomain != null && idx == ops.lastIndex) customDomain else null
                writeBytesField(this, 1, buildNode(op, dom))
            }
            writeBytesField(this, 2, graphName.toByteArray(Charsets.UTF_8))
            writeBytesField(this, 5, buildInitializer(initializerDim))
            writeBytesField(this, 11, buildValueInfo(inputName, inputDims))
            writeBytesField(this, 12, buildValueInfo(outputName, outputDims))
        }.toByteArray()

        val opsetImport = ByteArrayOutputStream().apply {
            writeBytesField(this, 1, "".toByteArray(Charsets.UTF_8))
            writeVarint(this, ((2 shl 3) or 0).toLong())
            writeVarint(this, opsetVersion)
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            writeVarint(this, ((1 shl 3) or 0).toLong())
            writeVarint(this, irVersion)
            writeBytesField(this, 2, producerName.toByteArray(Charsets.UTF_8))
            writeBytesField(this, 7, graphProto)
            writeBytesField(this, 8, opsetImport)
        }.toByteArray()
    }
}
