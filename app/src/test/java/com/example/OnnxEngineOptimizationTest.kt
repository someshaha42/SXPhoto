package com.example

import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.bgremove.DeviceMemoryAssessment
import com.example.bgremove.DynamicOnnxEngine
import com.example.bgremove.ExecutionBackend
import com.example.bgremove.MatteCompositor
import com.example.bgremove.MattePrediction
import com.example.bgremove.OnnxBackgroundRemover
import com.example.bgremove.OnnxModelMetadata
import com.example.bgremove.OnnxNormalizationMode
import com.example.data.MediaStorageManager
import com.example.export.KotlinExportEngine
import com.example.fonts.FontRenderEngine
import com.example.model.ExportCropMode
import com.example.model.ImageLayer
import com.example.model.ProjectDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnnxEngineOptimizationTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun protobufInspectorExtractsOpsetOpsBgrNhwcAndValidatesExternalData() {
        val dir = File(context.cacheDir, "onnx_ext_${System.nanoTime()}").apply { mkdirs() }
        val extName = "heavy weights.onnx.data"
        val onnxFile = File(dir, "u2net_bgr_nhwc.onnx")
        onnxFile.writeBytes(
            buildRichOnnxProto(
                opset = 17,
                inputName = "bgr_image",
                dims = longArrayOf(1L, 320L, 320L, 3L), // NHWC
                elemType = 10, // FLOAT16
                ops = listOf("Conv", "Relu", "Resize", "Sigmoid"),
                externalDataLocation = extName,
                metadataProps = mapOf("color_format" to "BGR", "mean" to "[0.406, 0.456, 0.406]", "std" to "[0.225, 0.224, 0.225]")
            )
        )

        val meta = DynamicOnnxEngine.inspectModelFileLightweight(onnxFile)
        assertEquals(17, meta.opsetVersion)
        assertTrue(meta.isNhwc)
        assertTrue(meta.isFloat16)
        assertTrue(meta.isBgr)
        assertEquals(320, meta.inputWidth)
        assertEquals(320, meta.inputHeight)
        assertTrue(meta.operatorTypes.containsAll(listOf("Conv", "Relu", "Resize", "Sigmoid")))
        assertTrue(meta.externalDataFiles.contains(extName))
        assertEquals(3, meta.customMean.size)
        assertEquals(3, meta.customStd.size)

        // Missing external file must be caught cleanly before creating an OrtSession
        val missingCheck = DynamicOnnxEngine.validateModelBeforeSession(onnxFile, meta)
        assertFalse(missingCheck.isValid)
        assertTrue(missingCheck.missingExternalFiles.contains(extName))
        assertNotNull(missingCheck.errorMessage)

        // Once external shard exists, validation passes
        val extFile = File(dir, extName).apply { writeBytes(ByteArray(4096) { 0x5A }) }
        val validCheck = DynamicOnnxEngine.validateModelBeforeSession(onnxFile, meta)
        assertTrue(validCheck.isValid)
        assertTrue(validCheck.missingExternalFiles.isEmpty())
        assertEquals(17, validCheck.opsetVersion)

        // Corrupt / garbage file is rejected pre-session
        val corruptFile = File(dir, "corrupt.onnx").apply { writeBytes(ByteArray(64) { 0x7F }) }
        val corruptCheck = DynamicOnnxEngine.validateModelBeforeSession(
            corruptFile,
            OnnxModelMetadata(id = "bad", displayName = "corrupt.onnx", fileName = "corrupt.onnx", filePath = corruptFile.absolutePath)
        )
        assertFalse(corruptCheck.isValid)

        extFile.delete()
        corruptFile.delete()
        onnxFile.delete()
        dir.deleteRecursively()
    }

    @Test
    fun preprocessingRespectsRgbVsBgrAndDynamicTightRamScaling() {
        val pixel = Color.argb(255, 255, 128, 0) // R=1.0, G~0.502, B=0.0
        val pixels = intArrayOf(pixel, pixel)

        val nchwRgb = DynamicOnnxEngine.buildNormalizedFloatArray(
            pixels = pixels,
            count = 2,
            isNhwc = false,
            normMode = OnnxNormalizationMode.ZERO_TO_ONE,
            channels = 3,
            isBgr = false
        )
        assertEquals(1.0f, nchwRgb[0], 1e-3f) // R plane
        assertEquals(128f / 255f, nchwRgb[2], 1e-3f) // G plane
        assertEquals(0.0f, nchwRgb[4], 1e-3f) // B plane

        val nhwcBgr = DynamicOnnxEngine.buildNormalizedFloatArray(
            pixels = pixels,
            count = 2,
            isNhwc = true,
            normMode = OnnxNormalizationMode.ZERO_TO_ONE,
            channels = 3,
            isBgr = true
        )
        assertEquals(0.0f, nhwcBgr[0], 1e-3f) // B first
        assertEquals(128f / 255f, nhwcBgr[1], 1e-3f) // G second
        assertEquals(1.0f, nhwcBgr[2], 1e-3f) // R third

        val dynamicModel = OnnxModelMetadata(id = "dyn", displayName = "birefnet-dyn.onnx", fileName = "birefnet-dyn.onnx")
        val normalDims = DynamicOnnxEngine.resolveTargetDimensions(1920, 1080, dynamicModel, 0, 0, availableMemoryBytes = 2L * 1024L * 1024L * 1024L)
        val tightDims = DynamicOnnxEngine.resolveTargetDimensions(1920, 1080, dynamicModel, 0, 0, availableMemoryBytes = 320L * 1024L * 1024L)
        assertEquals(1024 to 1024, normalDims)
        assertEquals(512 to 512, tightDims)
    }

    @Test
    fun postProcessingHandlesTwoClassProbabilitiesLogitsAndFp16NoiseCorrectly() {
        // 2-channel already-normalized probabilities ([bg, fg] summing to 1.0)
        val probsNhwc = floatArrayOf(0.99f, 0.01f, 0.02f, 0.98f)
        val resolvedProbs = DynamicOnnxEngine.resolveTwoClassForeground(probsNhwc, count = 2, isNhwc = true)
        assertEquals(0.01f, resolvedProbs[0], 1e-4f)
        assertEquals(0.98f, resolvedProbs[1], 1e-4f)

        // 2-channel raw logits ([-4, +4], [+4, -4]) -> softmax
        val logitsNchw = floatArrayOf(-4f, 4f, 4f, -4f)
        val resolvedLogits = DynamicOnnxEngine.resolveTwoClassForeground(logitsNchw, count = 2, isNhwc = false)
        assertTrue(resolvedLogits[0] > 0.999f)
        assertTrue(resolvedLogits[1] < 0.001f)

        // FP16 probability output with tiny undershoot/overshoot noise [-0.04, 1.03] must NOT trigger false sigmoid
        val fp16ProbWithNoise = floatArrayOf(-0.04f, 0.0f, 0.5f, 1.03f)
        val model = OnnxModelMetadata(id = "mod", displayName = "modnet.onnx", fileName = "modnet.onnx")
        val cleaned = DynamicOnnxEngine.postProcessMaskValues(fp16ProbWithNoise, 2, 2, model)
        assertEquals(0.0f, cleaned[0], 1e-4f)
        assertEquals(0.0f, cleaned[1], 1e-4f)
        assertEquals(0.5f, cleaned[2], 1e-4f)
        assertEquals(1.0f, cleaned[3], 1e-4f)
    }

    @Test
    fun adaptiveExecutionProviderSelectionAndMemoryBudgetingAreSafe() {
        val remover = OnnxBackgroundRemover(context)
        val ampleMem = DeviceMemoryAssessment(
            availableBytes = 2L * 1024L * 1024L * 1024L,
            totalBytes = 6L * 1024L * 1024L * 1024L,
            isLowMemory = false,
            jvmFreeHeapBytes = 400L * 1024L * 1024L
        )
        val lowMem = ampleMem.copy(availableBytes = 220L * 1024L * 1024L, isLowMemory = true)

        val cnnModel = OnnxModelMetadata(
            id = "u2net",
            displayName = "u2net.onnx",
            fileName = "u2net.onnx",
            fileSizeBytes = 44L * 1024L * 1024L,
            inputWidth = 320,
            inputHeight = 320
        )
        val transformerModel = cnnModel.copy(
            id = "birefnet",
            displayName = "birefnet.onnx",
            fileName = "birefnet.onnx",
            fileSizeBytes = 220L * 1024L * 1024L,
            inputWidth = 1024,
            inputHeight = 1024
        )

        val providers = setOf(OrtProvider.CPU, OrtProvider.XNNPACK, OrtProvider.NNAPI)
        val cnnOrder = remover.selectCandidateBackends(
            model = cnnModel,
            footprintBytes = cnnModel.totalSizeBytes,
            operatorTypes = setOf("Conv", "Relu", "Resize"),
            opsetVersion = 13,
            availableProviders = providers,
            mem = ampleMem
        )
        assertTrue(cnnOrder.contains(ExecutionBackend.CPU))
        assertEquals(ExecutionBackend.XNNPACK, cnnOrder.first())

        val transformerOrder = remover.selectCandidateBackends(
            model = transformerModel,
            footprintBytes = transformerModel.totalSizeBytes,
            operatorTypes = setOf("Conv", "Attention", "LayerNormalization", "GridSample"),
            opsetVersion = 17,
            availableProviders = providers,
            mem = ampleMem
        )
        assertFalse("NNAPI must be excluded on >180MB transformer ops", ExecutionBackend.NNAPI in transformerOrder)
        assertTrue(ExecutionBackend.CPU in transformerOrder)

        val lowMemOrder = remover.selectCandidateBackends(
            model = cnnModel,
            footprintBytes = cnnModel.totalSizeBytes,
            operatorTypes = setOf("Conv", "Relu"),
            opsetVersion = 13,
            availableProviders = providers,
            mem = lowMem
        )
        assertEquals(listOf(ExecutionBackend.CPU), lowMemOrder)

        // Runtime memory budget must exceed raw model file size (never assuming 1:1 file-to-RAM)
        val modelBytes = 200L * 1024L * 1024L
        val noOptReq = remover.estimateRequiredRuntimeMemoryBytes(modelBytes, OrtSession.SessionOptions.OptLevel.NO_OPT)
        val allOptReq = remover.estimateRequiredRuntimeMemoryBytes(modelBytes, OrtSession.SessionOptions.OptLevel.ALL_OPT)
        assertTrue(noOptReq > modelBytes)
        assertTrue(allOptReq > noOptReq)
    }

    @Test
    fun missingExternalDataFailsGracefullyWithoutCrashingAndCleansState(): Unit = runBlocking {
        val remover = OnnxBackgroundRemover(context)
        val tmpDir = File(context.cacheDir, "fail_graceful_${System.nanoTime()}").apply { mkdirs() }
        val onnxFile = File(tmpDir, "missing_weights.onnx").apply {
            writeBytes(
                buildRichOnnxProto(
                    opset = 16,
                    inputName = "input",
                    dims = longArrayOf(1L, 3L, 256L, 256L),
                    elemType = 1,
                    ops = listOf("Conv"),
                    externalDataLocation = "missing_weights.onnx.data"
                )
            )
        }
        val meta = DynamicOnnxEngine.inspectModelFileLightweight(onnxFile)
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }

        var caught: Throwable? = null
        try {
            remover.predictForegroundMatteWithTiming(bmp, meta)
            fail("Expected missing external weight validation failure")
        } catch (t: Throwable) {
            caught = t
        } finally {
            bmp.recycle()
            tmpDir.deleteRecursively()
        }
        assertNotNull(caught)
        assertTrue(caught!!.message.orEmpty().contains("missing_weights.onnx.data"))
    }

    @Test
    fun matteCompositorPreservesColorsAlphaDimensionsAndHardensTransparentPngSave(): Unit = runBlocking {
        val w = 160
        val h = 113 // Odd non-square dimensions to verify aspect ratio & edge safety
        val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val inside = x in 40..120 && y in 25..88
                src.setPixel(x, y, if (inside) Color.argb(255, 22, 145, 235) else Color.argb(255, 240, 240, 240))
            }
        }

        val matteW = 80
        val matteH = 56
        val alpha = FloatArray(matteW * matteH) { idx ->
            val mx = idx % matteW
            val my = idx / matteW
            if (mx in 20..60 && my in 13..44) 1.0f else 0.0f
        }
        val guided = MatteCompositor.refineMatteWithImageGuidance(
            sourceBitmap = src,
            alpha = MatteCompositor.upsampleAlphaMask(alpha, matteW, matteH, w, h),
            width = w,
            height = h
        )
        val cutout = MatteCompositor.applyRefinedAlphaMaskToOriginal(src, MattePrediction(guided, w, h))
        assertEquals(w, cutout.width)
        assertEquals(h, cutout.height)
        assertTrue(cutout.hasAlpha())

        // Foreground interior pixel retains original color cleanly; corner stays transparent
        val centerPx = cutout.getPixel(80, 56)
        assertTrue(Color.alpha(centerPx) >= 245)
        assertTrue(abs(Color.blue(centerPx) - 235) <= 4)
        assertEquals(0, Color.alpha(cutout.getPixel(4, 4)))

        val mediaManager = MediaStorageManager(context)
        val savedMeta = mediaManager.saveBitmapLosslessToProjectMedia(cutout, "proj_opt_test", "cutout_check")
        val savedFile = File(savedMeta.uriString)
        assertTrue(savedFile.exists() && savedFile.length() > 64L)

        // Verify valid PNG magic bytes & round-trip alpha preservation
        val sig = savedFile.inputStream().use { ByteArray(8).also { buf -> it.read(buf) } }
        assertTrue(sig.contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))

        val decoded = BitmapFactory.decodeFile(savedFile.absolutePath)
        assertNotNull(decoded)
        assertEquals(w, decoded!!.width)
        assertEquals(h, decoded.height)
        assertEquals(0, Color.alpha(decoded.getPixel(4, 4)))
        assertTrue(Color.alpha(decoded.getPixel(80, 56)) >= 245)
        decoded.recycle()

        // Hardened PNG save must fail cleanly (never silent success) when bitmap is recycled
        cutout.recycle()
        var recycledErr: Throwable? = null
        try {
            mediaManager.writeBitmapPngToFile(cutout, File(context.cacheDir, "should_not_exist_${System.nanoTime()}.png"))
            fail("Expected failure when saving recycled bitmap")
        } catch (t: Throwable) {
            recycledErr = t
        }
        assertNotNull(recycledErr)

        // Also verify KotlinExportEngine atomic PNG streaming export
        val srcFile = File(context.cacheDir, "export_src_${System.nanoTime()}.png")
        mediaManager.writeBitmapPngToFile(src, srcFile)
        val doc = ProjectDocument(
            layers = listOf(ImageLayer(name = "obj", uriString = srcFile.absolutePath, originalWidth = w, originalHeight = h))
        )
        val exportOut = File(context.cacheDir, "atomic_export_${System.nanoTime()}.png")
        val (expW, expH) = KotlinExportEngine(context).exportLosslessPngToFile(
            document = doc,
            fontRenderEngine = FontRenderEngine(context),
            outFile = exportOut,
            targetLongEdge = 320,
            cropMode = ExportCropMode.AUTOMATIC
        )
        assertTrue(expW > 0 && expH > 0)
        assertTrue(exportOut.exists() && exportOut.length() > 64L)

        src.recycle()
        srcFile.delete()
        exportOut.delete()
        savedFile.delete()
    }

    private fun buildRichOnnxProto(
        opset: Int,
        inputName: String,
        dims: LongArray,
        elemType: Int,
        ops: List<String>,
        externalDataLocation: String? = null,
        metadataProps: Map<String, String> = emptyMap()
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

        fun buildStringEntry(k: String, v: String): ByteArray {
            return ByteArrayOutputStream().apply {
                writeBytesField(this, 1, k.toByteArray(Charsets.UTF_8))
                writeBytesField(this, 2, v.toByteArray(Charsets.UTF_8))
            }.toByteArray()
        }

        val shape = ByteArrayOutputStream().apply {
            for (d in dims) {
                val dimMsg = ByteArrayOutputStream().apply {
                    writeVarint(this, ((1 shl 3) or 0).toLong())
                    writeVarint(this, d)
                }.toByteArray()
                writeBytesField(this, 1, dimMsg)
            }
        }.toByteArray()

        val tensorType = ByteArrayOutputStream().apply {
            writeVarint(this, ((1 shl 3) or 0).toLong())
            writeVarint(this, elemType.toLong())
            writeBytesField(this, 2, shape)
        }.toByteArray()

        val valueInfo = ByteArrayOutputStream().apply {
            writeBytesField(this, 1, inputName.toByteArray(Charsets.UTF_8))
            val tp = ByteArrayOutputStream().apply { writeBytesField(this, 1, tensorType) }.toByteArray()
            writeBytesField(this, 2, tp)
        }.toByteArray()

        val graphProto = ByteArrayOutputStream().apply {
            for (op in ops) {
                val node = ByteArrayOutputStream().apply {
                    writeBytesField(this, 4, op.toByteArray(Charsets.UTF_8))
                }.toByteArray()
                writeBytesField(this, 1, node)
            }
            if (externalDataLocation != null) {
                val tensor = ByteArrayOutputStream().apply {
                    writeBytesField(this, 8, "w0".toByteArray(Charsets.UTF_8))
                    writeBytesField(this, 13, buildStringEntry("location", externalDataLocation))
                    writeVarint(this, ((14 shl 3) or 0).toLong())
                    writeVarint(this, 1L) // EXTERNAL
                }.toByteArray()
                writeBytesField(this, 5, tensor)
            }
            writeBytesField(this, 11, valueInfo)
        }.toByteArray()

        val opsetImport = ByteArrayOutputStream().apply {
            writeBytesField(this, 1, "ai.onnx".toByteArray(Charsets.UTF_8))
            writeVarint(this, ((2 shl 3) or 0).toLong())
            writeVarint(this, opset.toLong())
        }.toByteArray()

        return ByteArrayOutputStream().apply {
            writeVarint(this, ((1 shl 3) or 0).toLong())
            writeVarint(this, 8L)
            writeBytesField(this, 7, graphProto)
            writeBytesField(this, 8, opsetImport)
            for ((k, v) in metadataProps) {
                writeBytesField(this, 14, buildStringEntry(k, v))
            }
        }.toByteArray()
    }
}
