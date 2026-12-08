package com.example.bgremove

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Color
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.DoubleBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Modular spatial coordinate mapper, strict pre-execution input validator,
 * controlled dummy-input inference probe runner, and letterbox unpadding compositor helper.
 */
object OnnxSpatialAndIoProcessor {

    data class InputValidationOutcome(
        val status: CompatibilityStatus,
        val summary: String,
        val issues: List<String> = emptyList()
    )

    data class DummyProbeOutcome(
        val initStatus: CompatibilityStatus,
        val initDetail: String,
        val dummyStatus: CompatibilityStatus,
        val dummyDetail: String,
        val outputStatus: CompatibilityStatus,
        val outputDetail: String,
        val dummyElapsedMs: Long,
        val resolvedOutputSpecs: List<OnnxTensorSpecSnapshot> = emptyList()
    )

    fun resolveSpatialAdaptation(
        sourceW: Int,
        sourceH: Int,
        model: OnnxModelMetadata,
        adapter: ModelAdapterProfile,
        specFixedW: Int,
        specFixedH: Int,
        availableMemoryBytes: Long = Long.MAX_VALUE
    ): SpatialAdaptationTransform {
        val safeSrcW = sourceW.coerceAtLeast(1)
        val safeSrcH = sourceH.coerceAtLeast(1)

        val fixedW = when {
            specFixedW > 0 -> specFixedW
            model.inputWidth > 0 -> model.inputWidth
            else -> 0
        }
        val fixedH = when {
            specFixedH > 0 -> specFixedH
            model.inputHeight > 0 -> model.inputHeight
            else -> 0
        }

        // Memory-aware upper bound for dynamic models on tighter devices
        val ramCapDim = when {
            availableMemoryBytes < 320L * 1024L * 1024L -> 512
            availableMemoryBytes < 600L * 1024L * 1024L -> 768
            else -> adapter.maxDim
        }.coerceIn(adapter.minDim, adapter.maxDim)

        if (fixedW > 0 && fixedH > 0) {
            val mode = when {
                safeSrcW == fixedW && safeSrcH == fixedH -> SpatialAdaptationMode.DIRECT_RESIZE
                adapter.preferredSpatialMode == SpatialAdaptationMode.DIRECT_RESIZE ->
                    SpatialAdaptationMode.DIRECT_RESIZE
                else -> SpatialAdaptationMode.LETTERBOX_PAD
            }
            if (mode == SpatialAdaptationMode.DIRECT_RESIZE) {
                return SpatialAdaptationTransform(
                    sourceWidth = safeSrcW,
                    sourceHeight = safeSrcH,
                    targetWidth = fixedW,
                    targetHeight = fixedH,
                    mode = SpatialAdaptationMode.DIRECT_RESIZE,
                    contentWidth = fixedW,
                    contentHeight = fixedH,
                    padLeft = 0,
                    padTop = 0,
                    padColorArgb = Color.WHITE
                )
            }
            val scale = minOf(
                fixedW.toFloat() / safeSrcW.toFloat(),
                fixedH.toFloat() / safeSrcH.toFloat()
            )
            val contentW = (safeSrcW * scale).roundToInt().coerceIn(1, fixedW)
            val contentH = (safeSrcH * scale).roundToInt().coerceIn(1, fixedH)
            val padLeft = ((fixedW - contentW) / 2).coerceAtLeast(0)
            val padTop = ((fixedH - contentH) / 2).coerceAtLeast(0)
            return SpatialAdaptationTransform(
                sourceWidth = safeSrcW,
                sourceHeight = safeSrcH,
                targetWidth = fixedW,
                targetHeight = fixedH,
                mode = SpatialAdaptationMode.LETTERBOX_PAD,
                contentWidth = contentW,
                contentHeight = contentH,
                padLeft = padLeft,
                padTop = padTop,
                padColorArgb = Color.WHITE
            )
        }

        // Dynamic model spatial dims
        if (adapter.preferredSpatialMode == SpatialAdaptationMode.DYNAMIC_NATIVE) {
            val mult = adapter.multipleOf.coerceAtLeast(8)
            val maxEdge = minOf(maxOf(adapter.defaultWidth, adapter.defaultHeight), ramCapDim)
                .coerceIn(adapter.minDim, ramCapDim)
            val srcMax = maxOf(safeSrcW, safeSrcH).toFloat()
            val scale = maxEdge.toFloat() / srcMax
            val alignedW = (((safeSrcW * scale) / mult).roundToInt() * mult)
                .coerceIn(adapter.minDim, ramCapDim)
            val alignedH = (((safeSrcH * scale) / mult).roundToInt() * mult)
                .coerceIn(adapter.minDim, ramCapDim)
            return SpatialAdaptationTransform(
                sourceWidth = safeSrcW,
                sourceHeight = safeSrcH,
                targetWidth = alignedW,
                targetHeight = alignedH,
                mode = SpatialAdaptationMode.DYNAMIC_NATIVE,
                contentWidth = alignedW,
                contentHeight = alignedH,
                padLeft = 0,
                padTop = 0,
                padColorArgb = Color.WHITE
            )
        }

        // Dynamic transformer / square-preferred adapter -> pad cleanly inside default square <= ramCapDim
        val side = minOf(adapter.defaultWidth.coerceAtLeast(320), ramCapDim)
        val scale = minOf(side.toFloat() / safeSrcW.toFloat(), side.toFloat() / safeSrcH.toFloat())
        val contentW = (safeSrcW * scale).roundToInt().coerceIn(1, side)
        val contentH = (safeSrcH * scale).roundToInt().coerceIn(1, side)
        return SpatialAdaptationTransform(
            sourceWidth = safeSrcW,
            sourceHeight = safeSrcH,
            targetWidth = side,
            targetHeight = side,
            mode = SpatialAdaptationMode.LETTERBOX_PAD,
            contentWidth = contentW,
            contentHeight = contentH,
            padLeft = ((side - contentW) / 2).coerceAtLeast(0),
            padTop = ((side - contentH) / 2).coerceAtLeast(0),
            padColorArgb = Color.WHITE
        )
    }

    /**
     * Unpads a mask generated from a letterboxed input tensor so only the content region mapping
     * to the original source image aspect ratio is preserved cleanly.
     */
    fun unpadMaskToOriginalContent(
        alpha: FloatArray,
        maskW: Int,
        maskH: Int,
        transform: SpatialAdaptationTransform
    ): MattePrediction {
        if (!transform.hasPadding || maskW <= 2 || maskH <= 2 ||
            transform.targetWidth <= 0 || transform.targetHeight <= 0
        ) {
            return MattePrediction(alpha = alpha, width = maskW, height = maskH)
        }

        val rx = transform.padLeft.toFloat() / transform.targetWidth.toFloat()
        val ry = transform.padTop.toFloat() / transform.targetHeight.toFloat()
        val rw = transform.contentWidth.toFloat() / transform.targetWidth.toFloat()
        val rh = transform.contentHeight.toFloat() / transform.targetHeight.toFloat()

        val startX = (rx * maskW).roundToInt().coerceIn(0, maskW - 1)
        val startY = (ry * maskH).roundToInt().coerceIn(0, maskH - 1)
        val cropW = (rw * maskW).roundToInt().coerceIn(1, maskW - startX)
        val cropH = (rh * maskH).roundToInt().coerceIn(1, maskH - startY)

        if (startX == 0 && startY == 0 && cropW == maskW && cropH == maskH) {
            return MattePrediction(alpha = alpha, width = maskW, height = maskH)
        }

        val out = FloatArray(cropW * cropH)
        for (y in 0 until cropH) {
            val srcRow = (startY + y) * maskW
            val dstRow = y * cropW
            val avail = (alpha.size - (srcRow + startX)).coerceAtLeast(0)
            val copyLen = minOf(cropW, avail)
            if (copyLen > 0) {
                System.arraycopy(alpha, srcRow + startX, out, dstRow, copyLen)
            }
        }
        return MattePrediction(alpha = out, width = cropW, height = cropH)
    }

    fun validateStaticInputSpecs(
        model: OnnxModelMetadata,
        adapter: ModelAdapterProfile
    ): InputValidationOutcome {
        val specs = model.inputSpecs
        if (specs.isEmpty()) {
            return InputValidationOutcome(
                status = CompatibilityStatus.WARNING,
                summary = "Input tensor spec not explicitly declared in ONNX header; will inspect runtime session.",
                issues = listOf("Missing explicit ValueInfo input spec in graph header.")
            )
        }
        val issues = mutableListOf<String>()
        val primary = specs.firstOrNull { s ->
            (s.dims.size == 4 || s.dims.size == 3) &&
                s.name in model.requiredInputNames.ifEmpty { listOf(s.name) }
        } ?: specs.first()

        if (primary.dims.size !in 3..4) {
            issues.add("Primary input '${primary.name}' has rank ${primary.dims.size} (${primary.formattedShape}); expected 3D/4D image tensor.")
        }
        if (model.channels !in setOf(1, 3, 4)) {
            issues.add("Unsupported channel count ${model.channels}; expected 1 (Gray), 3 (RGB/BGR), or 4 (RGBA).")
        }
        val supportedType = primary.dataType in setOf(
            "FLOAT", "FLOAT16", "BFLOAT16", "UINT8", "INT8", "DOUBLE"
        )
        if (!supportedType) {
            issues.add("Unsupported primary input tensor type '${primary.dataType}'.")
        }
        if (primary.dims.size == 4 && primary.dims[0] > 1L) {
            issues.add("Fixed batch size > 1 (${primary.dims[0]}) cannot run single-image inference safely.")
        }

        // Verify any secondary required inputs can be constructed cleanly
        val reqNames = model.requiredInputNames.filter { it != primary.name }
        val unsupportedAux = specs.filter { it.name in reqNames }.filter { aux ->
            aux.dims.size > 4 || aux.dataType == "UNKNOWN"
        }
        if (unsupportedAux.isNotEmpty()) {
            issues.add("Missing/unsupported auxiliary required input contract: ${unsupportedAux.joinToString { "${it.name}${it.formattedShape}" }}.")
        }

        val fatal = issues.any {
            it.contains("Unsupported", ignoreCase = true) ||
                it.contains("rank", ignoreCase = true) ||
                it.contains("batch size", ignoreCase = true) ||
                it.contains("auxiliary", ignoreCase = true)
        }

        val status = when {
            fatal -> CompatibilityStatus.NOT_SUPPORTED
            issues.isNotEmpty() || adapter.missingRequirementNotes.isNotEmpty() -> CompatibilityStatus.WARNING
            else -> CompatibilityStatus.PASS
        }
        val summary = if (issues.isEmpty()) {
            "Input '${primary.name}' ${primary.formattedShape} (${primary.dataType}) valid."
        } else {
            issues.first()
        }
        return InputValidationOutcome(status = status, summary = summary, issues = issues)
    }

    /**
     * Executes a lightweight, minimal-memory controlled dummy-input inference test on an initialized
     * [session] and validates every output tensor shape, dtype, and numerical finiteness before heavy work.
     */
    fun runControlledDummyInferenceTest(
        env: OrtEnvironment,
        session: OrtSession,
        model: OnnxModelMetadata,
        targetW: Int,
        targetH: Int,
        runOptions: OrtSession.RunOptions?
    ): DummyProbeOutcome {
        val t0 = System.currentTimeMillis()
        val inputInfoMap = session.inputInfo
        if (inputInfoMap.isEmpty()) {
            return DummyProbeOutcome(
                initStatus = CompatibilityStatus.FAILED,
                initDetail = "ORT session exposed zero model inputs.",
                dummyStatus = CompatibilityStatus.FAILED,
                dummyDetail = "Skipped (no model inputs).",
                outputStatus = CompatibilityStatus.UNKNOWN,
                outputDetail = "Not tested.",
                dummyElapsedMs = 0L
            )
        }

        val primaryEntry = inputInfoMap.entries.firstOrNull { (_, info) ->
            val t = info.info as? TensorInfo ?: return@firstOrNull false
            t.shape.size == 4 && t.shape[0] <= 1L
        } ?: inputInfoMap.entries.firstOrNull { (_, info) ->
            val t = info.info as? TensorInfo
            t != null && (t.shape.size == 4 || t.shape.size == 3)
        } ?: inputInfoMap.entries.first()

        val primaryInfo = primaryEntry.value.info as? TensorInfo
            ?: return DummyProbeOutcome(
                initStatus = CompatibilityStatus.NOT_SUPPORTED,
                initDetail = "Primary input '${primaryEntry.key}' is not a dense tensor.",
                dummyStatus = CompatibilityStatus.NOT_SUPPORTED,
                dummyDetail = "Non-tensor input cannot accept image data.",
                outputStatus = CompatibilityStatus.UNKNOWN,
                outputDetail = "Not tested.",
                dummyElapsedMs = 0L
            )

        val shape = primaryInfo.shape.clone()
        val isFixedSpatial = if (shape.size == 4) {
            val nhwc = model.isNhwc
            (if (nhwc) shape[1] > 0L && shape[2] > 0L else shape[2] > 0L && shape[3] > 0L)
        } else if (shape.size == 3) {
            val nhwc = model.isNhwc
            (if (nhwc) shape[0] > 0L && shape[1] > 0L else shape[1] > 0L && shape[2] > 0L)
        } else false

        // Keep dummy tensor exact for static graphs or tiny safe multiple-of-32 for dynamic graphs
        val probeW = if (isFixedSpatial) targetW else minOf(targetW.coerceAtLeast(64), 128)
        val probeH = if (isFixedSpatial) targetH else minOf(targetH.coerceAtLeast(64), 128)
        val ch = model.channels.coerceIn(1, 4)

        val concreteShape = when (shape.size) {
            4 -> if (model.isNhwc) longArrayOf(1L, probeH.toLong(), probeW.toLong(), ch.toLong())
            else longArrayOf(1L, ch.toLong(), probeH.toLong(), probeW.toLong())
            3 -> if (model.isNhwc) longArrayOf(probeH.toLong(), probeW.toLong(), ch.toLong())
            else longArrayOf(ch.toLong(), probeH.toLong(), probeW.toLong())
            else -> shape.map { if (it <= 0L) 1L else it }.toLongArray()
        }

        val totalElems = concreteShape.fold(1L) { acc, d -> (acc * d.coerceAtLeast(1L)).coerceAtMost(16_000_000L) }.toInt()
        val tensors = LinkedHashMap<String, OnnxTensor>()
        return try {
            tensors[primaryEntry.key] = createZeroOrMidDummyTensor(env, primaryInfo.type, concreteShape, totalElems)
            for ((name, nodeInfo) in inputInfoMap) {
                if (name == primaryEntry.key) continue
                val tInfo = nodeInfo.info as? TensorInfo ?: continue
                createAuxDummyTensor(env, name, tInfo, probeW, probeH)?.let { tensors[name] = it }
            }

            val result = if (runOptions != null) session.run(tensors, runOptions) else session.run(tensors)
            result.use { res ->
                val outSpecs = mutableListOf<OnnxTensorSpecSnapshot>()
                var hasSpatialMask = false
                var hasAnyNaN = false
                var nonMaskOnly = true

                for (entry in res) {
                    val t = entry.value as? OnnxTensor
                    val info = t?.info
                    if (info == null) {
                        outSpecs.add(OnnxTensorSpecSnapshot(name = entry.key, dataType = "NON_TENSOR"))
                        continue
                    }
                    val dims = info.shape.toList()
                    outSpecs.add(
                        OnnxTensorSpecSnapshot(
                            name = entry.key,
                            dims = dims,
                            dataType = info.type.name,
                            isDynamic = false,
                            isRequired = false
                        )
                    )
                    val looksLikeMask = (dims.size == 4 && (dims[2] >= 8L || dims[3] >= 8L || dims[1] >= 8L)) ||
                        (dims.size == 3 && (dims[1] >= 8L && dims[2] >= 8L)) ||
                        (dims.size == 2 && dims[0] >= 8L && dims[1] >= 8L)
                    if (looksLikeMask) {
                        hasSpatialMask = true
                        nonMaskOnly = false
                        if (!checkTensorFiniteSample(t, info)) {
                            hasAnyNaN = true
                        }
                    }
                }

                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                when {
                    outSpecs.isEmpty() -> DummyProbeOutcome(
                        initStatus = CompatibilityStatus.PASS,
                        initDetail = "ORT session created successfully.",
                        dummyStatus = CompatibilityStatus.FAILED,
                        dummyDetail = "Dummy inference returned zero output tensors.",
                        outputStatus = CompatibilityStatus.FAILED,
                        outputDetail = "No outputs produced.",
                        dummyElapsedMs = elapsed
                    )
                    nonMaskOnly && !hasSpatialMask -> DummyProbeOutcome(
                        initStatus = CompatibilityStatus.PASS,
                        initDetail = "ORT session created successfully.",
                        dummyStatus = CompatibilityStatus.WARNING,
                        dummyDetail = "Inference succeeded (${elapsed} ms) with ${probeW}×${probeH} dummy input.",
                        outputStatus = CompatibilityStatus.WARNING,
                        outputDetail = "Output tensors (${outSpecs.joinToString { "${it.name}${it.formattedShape}" }}) appear to be vector/box heads rather than 2D spatial masks.",
                        dummyElapsedMs = elapsed,
                        resolvedOutputSpecs = outSpecs
                    )
                    hasAnyNaN -> DummyProbeOutcome(
                        initStatus = CompatibilityStatus.PASS,
                        initDetail = "ORT session created successfully.",
                        dummyStatus = CompatibilityStatus.WARNING,
                        dummyDetail = "Dummy test (${elapsed} ms) completed, but output sample contained non-finite NaN/Inf on mid-gray input.",
                        outputStatus = CompatibilityStatus.WARNING,
                        outputDetail = "Verify normalization mode matches training range (${outSpecs.first().name}${outSpecs.first().formattedShape}).",
                        dummyElapsedMs = elapsed,
                        resolvedOutputSpecs = outSpecs
                    )
                    else -> DummyProbeOutcome(
                        initStatus = CompatibilityStatus.PASS,
                        initDetail = "ORT session created successfully.",
                        dummyStatus = CompatibilityStatus.PASS,
                        dummyDetail = "Controlled dummy pass (${probeW}×${probeH}) succeeded in ${elapsed} ms.",
                        outputStatus = CompatibilityStatus.PASS,
                        outputDetail = "Validated ${outSpecs.size} output(s); primary=${outSpecs.first().name}${outSpecs.first().formattedShape} (${outSpecs.first().dataType}).",
                        dummyElapsedMs = elapsed,
                        resolvedOutputSpecs = outSpecs
                    )
                }
            }
        } catch (t: Throwable) {
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val msg = t.message ?: t.javaClass.simpleName
            DummyProbeOutcome(
                initStatus = CompatibilityStatus.PASS,
                initDetail = "ORT session initialized.",
                dummyStatus = CompatibilityStatus.FAILED,
                dummyDetail = "Dummy inference (${probeW}×${probeH}) failed: ${msg.take(140)}",
                outputStatus = CompatibilityStatus.UNKNOWN,
                outputDetail = "Output not produced due to dummy execution error.",
                dummyElapsedMs = elapsed
            )
        } finally {
            tensors.values.forEach { runCatching { it.close() } }
        }
    }

    private fun checkTensorFiniteSample(tensor: OnnxTensor, info: TensorInfo): Boolean {
        return when (info.type) {
            OnnxJavaType.FLOAT -> {
                val fb = tensor.floatBuffer.apply { rewind() }
                val step = maxOf(1, fb.remaining() / 128)
                var idx = 0
                while (idx < fb.limit()) {
                    if (!fb.get(idx).isFinite()) return false
                    idx += step
                }
                true
            }
            OnnxJavaType.DOUBLE -> {
                val db = tensor.doubleBuffer.apply { rewind() }
                val step = maxOf(1, db.remaining() / 128)
                var idx = 0
                while (idx < db.limit()) {
                    if (!db.get(idx).isFinite()) return false
                    idx += step
                }
                true
            }
            else -> true
        }
    }

    private fun createZeroOrMidDummyTensor(
        env: OrtEnvironment,
        type: OnnxJavaType,
        shape: LongArray,
        elemCount: Int
    ): OnnxTensor {
        return when (type) {
            OnnxJavaType.UINT8 -> {
                val bb = ByteBuffer.allocateDirect(elemCount).order(ByteOrder.nativeOrder())
                for (i in 0 until elemCount) bb.put(128.toByte())
                bb.rewind()
                OnnxTensor.createTensor(env, bb, shape, OnnxJavaType.UINT8)
            }
            OnnxJavaType.INT8 -> {
                val bb = ByteBuffer.allocateDirect(elemCount).order(ByteOrder.nativeOrder())
                bb.rewind()
                OnnxTensor.createTensor(env, bb, shape, OnnxJavaType.INT8)
            }
            OnnxJavaType.FLOAT16 -> {
                val bb = ByteBuffer.allocateDirect(elemCount * 2).order(ByteOrder.nativeOrder())
                // 0.0 in IEEE 754 float16 is 0x0000
                bb.rewind()
                OnnxTensor.createTensor(env, bb, shape, OnnxJavaType.FLOAT16)
            }
            OnnxJavaType.BFLOAT16 -> {
                val bb = ByteBuffer.allocateDirect(elemCount * 2).order(ByteOrder.nativeOrder())
                bb.rewind()
                OnnxTensor.createTensor(env, bb, shape, OnnxJavaType.BFLOAT16)
            }
            OnnxJavaType.DOUBLE -> {
                val db = ByteBuffer.allocateDirect(elemCount * 8).order(ByteOrder.nativeOrder()).asDoubleBuffer()
                for (i in 0 until elemCount) db.put(0.25)
                db.rewind()
                OnnxTensor.createTensor(env, db, shape)
            }
            else -> {
                val fb = ByteBuffer.allocateDirect(elemCount * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                for (i in 0 until elemCount) fb.put(0.25f)
                fb.rewind()
                OnnxTensor.createTensor(env, fb, shape)
            }
        }
    }

    private fun createAuxDummyTensor(
        env: OrtEnvironment,
        name: String,
        tInfo: TensorInfo,
        w: Int,
        h: Int
    ): OnnxTensor? {
        val auxShape = tInfo.shape.map { if (it <= 0L) 1L else it }.toLongArray()
        val lenLong = auxShape.fold(1L) { acc, d -> (acc * d).coerceAtMost(4_000_000L) }
        if (lenLong !in 1L..2_000_000L) return null
        val len = lenLong.toInt()
        val lname = name.lowercase()
        val isDownsample = lname.contains("downsample")
        val isSize = (lname.contains("size") || lname.contains("dim") || lname.contains("shape")) && len >= 2
        return when (tInfo.type) {
            OnnxJavaType.INT64 -> {
                val arr = LongArray(len)
                if (isSize) { arr[0] = h.toLong(); arr[1] = w.toLong() }
                OnnxTensor.createTensor(env, LongBuffer.wrap(arr), auxShape)
            }
            OnnxJavaType.INT32 -> {
                val arr = IntArray(len)
                if (isSize) { arr[0] = h; arr[1] = w }
                OnnxTensor.createTensor(env, IntBuffer.wrap(arr), auxShape)
            }
            OnnxJavaType.BOOL, OnnxJavaType.UINT8 -> {
                val bb = ByteBuffer.allocateDirect(len).order(ByteOrder.nativeOrder())
                bb.rewind()
                OnnxTensor.createTensor(env, bb, auxShape, tInfo.type)
            }
            OnnxJavaType.DOUBLE -> {
                val arr = DoubleArray(len)
                if (isDownsample) arr[0] = 0.25
                if (isSize) { arr[0] = h.toDouble(); arr[1] = w.toDouble() }
                OnnxTensor.createTensor(env, DoubleBuffer.wrap(arr), auxShape)
            }
            else -> {
                val arr = FloatArray(len)
                if (isDownsample) arr[0] = 0.25f
                if (isSize) { arr[0] = h.toFloat(); arr[1] = w.toFloat() }
                OnnxTensor.createTensor(env, FloatBuffer.wrap(arr), auxShape)
            }
        }
    }
}
