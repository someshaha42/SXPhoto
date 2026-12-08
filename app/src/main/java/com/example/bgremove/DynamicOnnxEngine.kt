package com.example.bgremove

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.DoubleBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import kotlin.math.abs
import kotlin.math.exp

/**
 * Streaming ONNX metadata inspector, direct-buffer tensor preprocessor, and segmentation matte extractor.
 * Designed to inspect, validate, and run user-imported background removal ONNX models across diverse
 * architectures (NCHW/NHWC, RGB/BGR, FP32/FP16/UINT8/INT8/FP64/BF16, single & multi-output, external weights)
 * without loading entire model weights into Java heap.
 */
object DynamicOnnxEngine {

    private const val MAX_METADATA_MSG_BYTES = 1024 * 1024 // 1 MB safety bound for ValueInfoProto/metadata_props
    private const val MAX_OUTPUT_TENSOR_ELEMENTS = 64_000_000L
    private const val MAX_POOL_DIRECT_BYTES = 24 * 1024 * 1024 // 24 MB reusable direct tensor scratch cap
    private const val MAX_NODES_TO_INSPECT_OPS = 50_000
    private const val MAX_DISTINCT_OPS = 256

    data class SegmentationRunOutcome(
        val matte: MattePrediction,
        val qualityScore: Float,
        val usedWidth: Int,
        val usedHeight: Int,
        val resolvedDynamicDims: Pair<Int, Int>? = null,
        val preprocessMs: Long = 0L,
        val inferenceMs: Long = 0L,
        val postProcessMs: Long = 0L,
        val inputLayout: String = "NCHW",
        val inputDtype: String = "FLOAT",
        val adaptationStrategy: String = "Direct Resize",
        val outputSpecs: List<OnnxTensorSpecSnapshot> = emptyList()
    )

    data class ModelValidationResult(
        val isValid: Boolean,
        val opsetVersion: Int,
        val missingExternalFiles: List<String>,
        val operatorTypes: Set<String>,
        val errorMessage: String? = null
    )

    private data class InputLayoutSpec(
        val inputName: String,
        val shape: LongArray,
        val javaType: OnnxJavaType,
        val isNhwc: Boolean,
        val fixedWidth: Int,
        val fixedHeight: Int,
        val channels: Int = 3,
        val is3D: Boolean = false
    ) {
        fun toSnapshot(isRequired: Boolean = true): OnnxTensorSpecSnapshot {
            return OnnxTensorSpecSnapshot(
                name = inputName,
                dims = shape.toList(),
                dataType = javaType.name,
                isDynamic = shape.any { it <= 0L },
                isRequired = isRequired
            )
        }
    }

    private data class ParsedOnnxProtoHeader(
        val sawGraphOrHeader: Boolean,
        val irVersion: Int,
        val producerName: String,
        val graphName: String,
        val opsetVersion: Int,
        val primaryInput: InputLayoutSpec?,
        val inputs: List<InputLayoutSpec>,
        val initializerNames: Set<String>,
        val initializerCount: Int,
        val parameterCountEstimate: Long,
        val outputs: List<InputLayoutSpec>,
        val metadataProps: Map<String, String>,
        val graphHintText: String,
        val externalDataFiles: List<String>,
        val operatorTypes: List<String>,
        val operatorDomains: List<String>
    )

    private object ScratchBufferPool {
        private var pixelScratch: IntArray? = null
        private var directTensorByteBuffer: ByteBuffer? = null
        private var workBitmap: Bitmap? = null
        private val resizePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        @Synchronized
        fun acquirePixelBuffer(requiredCount: Int): IntArray {
            val cur = pixelScratch
            if (cur != null && cur.size >= requiredCount) {
                return cur
            }
            val arr = IntArray(requiredCount)
            if (requiredCount <= 4_194_304) { // <= 16 MB
                pixelScratch = arr
            }
            return arr
        }

        @Synchronized
        fun acquireDirectBuffer(requiredBytes: Int): ByteBuffer {
            val cur = directTensorByteBuffer
            if (cur != null && cur.capacity() >= requiredBytes) {
                cur.clear()
                cur.limit(requiredBytes)
                return cur
            }
            val buf = ByteBuffer.allocateDirect(requiredBytes).order(ByteOrder.nativeOrder())
            if (requiredBytes <= MAX_POOL_DIRECT_BYTES) {
                directTensorByteBuffer = buf
            }
            return buf
        }

        @Synchronized
        fun prepareAdaptedArgb8888Pixels(
            source: Bitmap,
            transform: SpatialAdaptationTransform,
            channels: Int
        ): IntArray {
            val targetW = transform.targetWidth.coerceAtLeast(1)
            val targetH = transform.targetHeight.coerceAtLeast(1)
            val count = targetW * targetH
            val pixels = acquirePixelBuffer(count)
            val isHardware = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                source.config == Bitmap.Config.HARDWARE
            var softwareSource: Bitmap = source
            var tempCopy: Bitmap? = null
            if (isHardware) {
                softwareSource = source.copy(Bitmap.Config.ARGB_8888, false)
                    ?: error("Failed to convert hardware bitmap for model input.")
                tempCopy = softwareSource
            }
            try {
                val isArgb8888 = softwareSource.config == Bitmap.Config.ARGB_8888
                val sameDims = softwareSource.width == targetW && softwareSource.height == targetH

                if (!transform.hasPadding && sameDims && isArgb8888) {
                    softwareSource.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
                    return pixels
                }

                var target = workBitmap
                if (target == null || target.isRecycled || target.width != targetW || target.height != targetH) {
                    if (target != null && !target.isRecycled) {
                        target.recycle()
                    }
                    target = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    workBitmap = if (count <= 2_097_152) target else null
                }

                val canvas = Canvas(target)
                if (channels == 4) {
                    target.eraseColor(Color.TRANSPARENT)
                } else {
                    target.eraseColor(transform.padColorArgb)
                }
                val dstRect = if (transform.hasPadding) {
                    Rect(
                        transform.padLeft,
                        transform.padTop,
                        transform.padLeft + transform.contentWidth,
                        transform.padTop + transform.contentHeight
                    )
                } else {
                    Rect(0, 0, targetW, targetH)
                }
                canvas.drawBitmap(
                    softwareSource,
                    null,
                    dstRect,
                    resizePaint
                )
                target.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
                if (workBitmap !== target && !target.isRecycled) {
                    target.recycle()
                }
                return pixels
            } finally {
                tempCopy?.let { if (!it.isRecycled) it.recycle() }
            }
        }

        @Synchronized
        fun clear() {
            pixelScratch = null
            directTensorByteBuffer = null
            workBitmap?.let { if (!it.isRecycled) it.recycle() }
            workBitmap = null
        }
    }

    fun clearReusableBuffers() {
        ScratchBufferPool.clear()
    }

    /**
     * Inspects any ONNX file (including 1 GB - 5 GB+ models) using O(1) memory streaming protobuf parsing.
     * Never opens an OrtSession or loads tensor weight blobs into RAM during import.
     */
    fun inspectModelFileLightweight(
        file: File,
        existingId: String? = null,
        externalDataSizeBytes: Long = computeExternalDataSizeBytes(file)
    ): OnnxModelMetadata {
        val fileName = file.name
        val lower = fileName.lowercase()
        val parsed = runCatching { inspectOnnxProtobufStream(file) }.getOrNull()
        val hintText = listOfNotNull(
            lower,
            parsed?.graphHintText?.lowercase(),
            parsed?.primaryInput?.inputName?.lowercase()
        ).joinToString(" ")
        val inputSpec = parsed?.primaryInput ?: inferFallbackInputSpec(hintText)
        val metaProps = parsed?.metadataProps.orEmpty()
        val normalization = inferNormalization(hintText, metaProps)
        val isBgr = inferBgrChannelOrder(hintText, metaProps, inputSpec.inputName)
        val (customMean, customStd) = parseCustomMeanStd(metaProps)

        val referencedExtFiles = parsed?.externalDataFiles.orEmpty()
        val computedExtBytes = maxOf(
            externalDataSizeBytes,
            computeReferencedExternalSizeBytes(file, referencedExtFiles)
        )
        val specSummary = buildSpecSummary(inputSpec, isBgr)

        val initSet = parsed?.initializerNames.orEmpty()
        val realInputs = parsed?.inputs
            ?.filter { it.inputName !in initSet && !looksLikeInitializerName(it.inputName) }
            .orEmpty()
            .ifEmpty { listOf(inputSpec) }
        val inputSnapshots = realInputs.map { spec ->
            val isPrimary = spec.inputName == inputSpec.inputName
            val isRequired = isPrimary || spec.dimsSafe().isNotEmpty()
            spec.toSnapshot(isRequired = isRequired)
        }
        val outputSnapshots = parsed?.outputs.orEmpty().map { it.toSnapshot(isRequired = false) }
        val reqNames = inputSnapshots.filter { it.isRequired }.map { it.name }
        val optNames = inputSnapshots.filter { !it.isRequired }.map { it.name }

        val preliminary = OnnxModelMetadata(
            id = existingId ?: "imported:$fileName",
            displayName = fileName,
            fileName = fileName,
            filePath = file.absolutePath,
            fileSizeBytes = file.length(),
            externalDataSizeBytes = computedExtBytes,
            inputSpecSummary = specSummary,
            inputWidth = inputSpec.fixedWidth,
            inputHeight = inputSpec.fixedHeight,
            isNhwc = inputSpec.isNhwc,
            isFloat16 = inputSpec.javaType == OnnxJavaType.FLOAT16 || inputSpec.javaType == OnnxJavaType.BFLOAT16,
            isUint8 = inputSpec.javaType == OnnxJavaType.UINT8,
            normalization = normalization,
            addedAtMillis = System.currentTimeMillis(),
            isBgr = isBgr,
            channels = inputSpec.channels,
            opsetVersion = parsed?.opsetVersion ?: 0,
            externalDataFiles = referencedExtFiles,
            operatorTypes = parsed?.operatorTypes.orEmpty(),
            customMean = customMean,
            customStd = customStd,
            irVersion = parsed?.irVersion ?: 0,
            producerName = parsed?.producerName.orEmpty(),
            graphName = parsed?.graphName.orEmpty(),
            parameterCountEstimate = parsed?.parameterCountEstimate ?: 0L,
            initializerCount = parsed?.initializerCount ?: 0,
            inputSpecs = inputSnapshots,
            outputSpecs = outputSnapshots,
            optionalInputNames = optNames,
            requiredInputNames = reqNames,
            operatorDomains = parsed?.operatorDomains.orEmpty(),
            metadataProps = metaProps
        )
        val adapter = OnnxModelAdapterRegistry.resolveAdapter(preliminary)
        return preliminary.copy(adapterId = adapter.adapterId)
    }

    private fun looksLikeInitializerName(name: String): Boolean {
        val lname = name.lowercase()
        return lname.endsWith(".weight") || lname.endsWith(".bias") ||
            lname.contains("running_mean") || lname.contains("running_var")
    }

    private fun InputLayoutSpec.dimsSafe(): List<Long> = shape.toList()

    /**
     * Validates protobuf header integrity and external weight file dependencies BEFORE creating an OrtSession.
     */
    fun validateModelBeforeSession(modelFile: File, model: OnnxModelMetadata): ModelValidationResult {
        if (!modelFile.exists() || !modelFile.isFile) {
            return ModelValidationResult(
                isValid = false,
                opsetVersion = model.opsetVersion,
                missingExternalFiles = emptyList(),
                operatorTypes = model.operatorTypes.toSet(),
                errorMessage = "ONNX model file '${model.displayName}' could not be found on device."
            )
        }
        if (modelFile.length() <= 16L) {
            return ModelValidationResult(
                isValid = false,
                opsetVersion = model.opsetVersion,
                missingExternalFiles = emptyList(),
                operatorTypes = emptySet(),
                errorMessage = "ONNX model file '${model.displayName}' is empty or truncated."
            )
        }

        val parsed = if (model.opsetVersion > 0) {
            null
        } else {
            runCatching { inspectOnnxProtobufStream(modelFile) }.getOrNull().also { res ->
                if (res == null || !res.sawGraphOrHeader) {
                    return ModelValidationResult(
                        isValid = false,
                        opsetVersion = model.opsetVersion,
                        missingExternalFiles = emptyList(),
                        operatorTypes = emptySet(),
                        errorMessage = "'${model.displayName}' is not a valid or readable ONNX protobuf model."
                    )
                }
            }
        }

        val parentDir = modelFile.parentFile
        val extRefs = ((parsed?.externalDataFiles.orEmpty()) + model.externalDataFiles).distinct()
        val missing = mutableListOf<String>()
        if (parentDir != null) {
            for (rel in extRefs) {
                val cleanRel = rel.replace('\\', '/').trimStart('/')
                if (cleanRel.isBlank()) continue
                val f = File(parentDir, cleanRel)
                val fallback = File(parentDir, File(cleanRel).name)
                val existsValid = (f.exists() && f.isFile && f.length() > 0L) ||
                    (fallback.exists() && fallback.isFile && fallback.length() > 0L)
                if (!existsValid) {
                    missing.add(File(cleanRel).name)
                }
            }
        }
        val resolvedOpset = maxOf(parsed?.opsetVersion ?: 0, model.opsetVersion)
        val resolvedOps = parsed?.operatorTypes?.toSet() ?: model.operatorTypes.toSet()
        if (missing.isNotEmpty()) {
            return ModelValidationResult(
                isValid = false,
                opsetVersion = resolvedOpset,
                missingExternalFiles = missing,
                operatorTypes = resolvedOps,
                errorMessage = "Missing external weight file(s) for '${model.displayName}': ${missing.take(3).joinToString(", ")}. Import the .onnx together with its .data/.onnx_data weights or .zip bundle."
            )
        }

        return ModelValidationResult(
            isValid = true,
            opsetVersion = resolvedOpset,
            missingExternalFiles = emptyList(),
            operatorTypes = resolvedOps
        )
    }

    private fun computeReferencedExternalSizeBytes(onnxFile: File, referencedFiles: List<String>): Long {
        if (referencedFiles.isEmpty()) return 0L
        val parent = onnxFile.parentFile ?: return 0L
        var sum = 0L
        val seen = HashSet<String>()
        for (rel in referencedFiles) {
            val clean = rel.replace('\\', '/').trimStart('/')
            val direct = File(parent, clean)
            val resolved = if (direct.exists() && direct.isFile) direct else File(parent, File(clean).name)
            if (resolved.exists() && resolved.isFile && seen.add(resolved.absolutePath)) {
                sum += resolved.length().coerceAtLeast(0L)
            }
        }
        return sum
    }

    fun computeExternalDataSizeBytes(onnxFile: File): Long {
        val parent = onnxFile.parentFile ?: return 0L
        val files = parent.listFiles() ?: return 0L
        val onnxName = onnxFile.name
        val baseName = onnxFile.nameWithoutExtension
        val isIsolatedFolder = parent.name != "onnx_models"
        var total = 0L
        for (f in files) {
            if (!f.isFile || f.absolutePath == onnxFile.absolutePath) continue
            val fn = f.name
            val fl = fn.lowercase()
            if (fl == "registry.json" || fl.endsWith(".tmp") || fl.endsWith(".onnx")) continue
            val matchesCompanion = isIsolatedFolder ||
                fn.startsWith("$onnxName.") ||
                fn.startsWith("${onnxName}_") ||
                fn.startsWith("$baseName.") ||
                fn.startsWith("${baseName}_") ||
                fl.endsWith(".onnx.data") ||
                fl.endsWith(".onnx_data") ||
                fl.endsWith(".data")
            if (matchesCompanion) {
                total += f.length().coerceAtLeast(0L)
            }
        }
        return total
    }

    private fun inferFallbackInputSpec(lowerHint: String): InputLayoutSpec {
        val dim = when {
            lowerHint.contains("birefnet") ||
                lowerHint.contains("rmbg-2") ||
                lowerHint.contains("rmbg2") ||
                lowerHint.contains("rmbg_2") ||
                lowerHint.contains("swin") ||
                lowerHint.contains("isnet") -> 1024
            lowerHint.contains("u2net") || lowerHint.contains("silueta") -> 320
            else -> 0
        }
        return InputLayoutSpec(
            inputName = "input",
            shape = if (dim > 0) longArrayOf(1L, 3L, dim.toLong(), dim.toLong()) else longArrayOf(1L, 3L, -1L, -1L),
            javaType = if (lowerHint.contains("fp16") || lowerHint.contains("f16")) OnnxJavaType.FLOAT16 else OnnxJavaType.FLOAT,
            isNhwc = false,
            fixedWidth = dim,
            fixedHeight = dim
        )
    }

    private fun inspectOnnxProtobufStream(file: File): ParsedOnnxProtoHeader? {
        if (!file.exists() || file.length() <= 16L) return null
        BufferedInputStream(FileInputStream(file), 64 * 1024).use { raw ->
            val inputs = mutableListOf<InputLayoutSpec>()
            val outputs = mutableListOf<InputLayoutSpec>()
            val metadataProps = LinkedHashMap<String, String>()
            val hintParts = mutableListOf<String>()
            val externalFiles = LinkedHashSet<String>()
            val opTypes = LinkedHashSet<String>()
            val opDomains = LinkedHashSet<String>()
            val initNames = LinkedHashSet<String>()
            val graphState = GraphParseStats()
            var opsetVersion = 0
            var irVersion = 0
            var producerName = ""
            var sawHeader = false

            while (true) {
                val tag = readVarint64OrNull(raw) ?: break
                if (tag <= 0L) return null
                val fieldNumber = (tag ushr 3).toInt()
                val wireType = (tag and 0x07L).toInt()
                if (fieldNumber <= 0 || wireType > 5) return null

                when {
                    fieldNumber == 1 && wireType == 0 -> { // ir_version
                        val ir = readVarint64OrNull(raw) ?: return null
                        if (ir in 1..64) {
                            irVersion = ir.toInt()
                            sawHeader = true
                        } else return null
                    }
                    fieldNumber in 2..4 && wireType == 2 -> { // producer_name / version / domain
                        val len = readVarint64OrNull(raw) ?: return null
                        if (len < 0L) return null
                        if (len in 1..256) {
                            val txt = String(readExactBytes(raw, len.toInt()), Charsets.UTF_8)
                            if (fieldNumber == 2 && producerName.isBlank()) producerName = txt
                            hintParts.add(txt)
                        } else if (len > 0L) {
                            skipFully(raw, len)
                        }
                        sawHeader = true
                    }
                    fieldNumber == 6 && wireType == 2 -> { // doc_string
                        val len = readVarint64OrNull(raw) ?: return null
                        if (len in 1..4096) {
                            hintParts.add(String(readExactBytes(raw, len.toInt()), Charsets.UTF_8))
                        } else if (len > 0L) {
                            skipFully(raw, len)
                        }
                        sawHeader = true
                    }
                    fieldNumber == 7 && wireType == 2 -> { // graph (GraphProto)
                        val graphLen = readVarint64OrNull(raw) ?: return null
                        if (graphLen <= 0L) return null
                        sawHeader = true
                        parseGraphProtoStream(
                            graphStream = LimitedInputStream(raw, graphLen),
                            outInputs = inputs,
                            outOutputs = outputs,
                            outHintParts = hintParts,
                            outExternalFiles = externalFiles,
                            outOpTypes = opTypes,
                            outOpDomains = opDomains,
                            outInitNames = initNames,
                            stats = graphState
                        )
                    }
                    fieldNumber == 8 && wireType == 2 -> { // opset_import (OperatorSetIdProto)
                        val len = readVarint64OrNull(raw) ?: return null
                        if (len in 1..1024) {
                            val (domain, ver) = parseOpsetImportProto(readExactBytes(raw, len.toInt()))
                            if (domain.isNotBlank()) opDomains.add(domain)
                            if (domain.isEmpty() || domain == "ai.onnx") {
                                if (ver > opsetVersion) opsetVersion = ver
                            }
                            sawHeader = true
                        } else if (len > 0L) {
                            skipFully(raw, len)
                        }
                    }
                    fieldNumber == 14 && wireType == 2 -> { // metadata_props
                        val len = readVarint64OrNull(raw) ?: return null
                        if (len in 1..MAX_METADATA_MSG_BYTES) {
                            val bytes = readExactBytes(raw, len.toInt())
                            parseStringStringEntry(bytes)?.let { (k, v) ->
                                metadataProps[k] = v
                                hintParts.add("$k=$v")
                            }
                        } else if (len > 0L) {
                            skipFully(raw, len)
                        }
                    }
                    else -> {
                        if (!skipField(raw, wireType)) return null
                    }
                }
            }

            if (!sawHeader && inputs.isEmpty()) return null
            val nonInitInputs = inputs.filter { it.inputName !in initNames }
            val candidateInputs = nonInitInputs.ifEmpty { inputs }
            val chosenInput = candidateInputs.firstOrNull { spec ->
                !looksLikeInitializerName(spec.inputName) &&
                    spec.shape.size == 4 &&
                    (spec.shape[0] <= 1L) &&
                    (spec.channels in setOf(1, 3, 4)) &&
                    (spec.fixedWidth <= 0 || spec.fixedWidth >= 32)
            } ?: candidateInputs.firstOrNull { it.shape.size == 4 && it.shape[0] <= 1L }
                ?: candidateInputs.firstOrNull { it.shape.size == 4 }
                ?: candidateInputs.firstOrNull()

            // If input has dynamic spatial dimensions (-1), check if output has fixed spatial dimensions
            val primaryInput = if (chosenInput != null && (chosenInput.fixedWidth <= 0 || chosenInput.fixedHeight <= 0)) {
                val fixedOut = outputs.firstOrNull { it.fixedWidth >= 64 && it.fixedHeight >= 64 }
                if (fixedOut != null) {
                    chosenInput.copy(
                        fixedWidth = fixedOut.fixedWidth,
                        fixedHeight = fixedOut.fixedHeight
                    )
                } else {
                    chosenInput
                }
            } else {
                chosenInput
            }

            return ParsedOnnxProtoHeader(
                sawGraphOrHeader = sawHeader,
                irVersion = irVersion,
                producerName = producerName,
                graphName = graphState.graphName,
                opsetVersion = opsetVersion,
                primaryInput = primaryInput,
                inputs = inputs,
                initializerNames = initNames,
                initializerCount = graphState.initializerCount,
                parameterCountEstimate = graphState.parameterCount,
                outputs = outputs,
                metadataProps = metadataProps,
                graphHintText = hintParts.joinToString(" "),
                externalDataFiles = externalFiles.toList(),
                operatorTypes = opTypes.toList(),
                operatorDomains = opDomains.toList()
            )
        }
    }

    private class GraphParseStats(
        var graphName: String = "",
        var initializerCount: Int = 0,
        var parameterCount: Long = 0L
    )

    private fun parseGraphProtoStream(
        graphStream: LimitedInputStream,
        outInputs: MutableList<InputLayoutSpec>,
        outOutputs: MutableList<InputLayoutSpec>,
        outHintParts: MutableList<String>,
        outExternalFiles: MutableSet<String>,
        outOpTypes: MutableSet<String>,
        outOpDomains: MutableSet<String>,
        outInitNames: MutableSet<String>,
        stats: GraphParseStats
    ) {
        var inspectedNodes = 0
        while (graphStream.remaining > 0L) {
            val tag = readVarint64OrNull(graphStream) ?: break
            if (tag <= 0L) break
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            if (fieldNumber <= 0 || wireType > 5) break

            when {
                fieldNumber == 1 && wireType == 2 -> { // GraphProto.node (NodeProto)
                    val len = readVarint64OrNull(graphStream) ?: break
                    if (len in 1..MAX_METADATA_MSG_BYTES &&
                        inspectedNodes < MAX_NODES_TO_INSPECT_OPS &&
                        outOpTypes.size < MAX_DISTINCT_OPS
                    ) {
                        val (op, dom) = parseNodeOpAndDomainOnly(LimitedInputStream(graphStream, len))
                        if (!op.isNullOrBlank()) outOpTypes.add(op)
                        if (!dom.isNullOrBlank()) outOpDomains.add(dom)
                        inspectedNodes++
                    } else if (len > 0L) {
                        skipFully(graphStream, len)
                    }
                }
                (fieldNumber == 2 || fieldNumber == 10) && wireType == 2 -> { // graph name / doc_string
                    val len = readVarint64OrNull(graphStream) ?: break
                    if (len in 1..4096) {
                        val txt = String(readExactBytes(graphStream, len.toInt()), Charsets.UTF_8)
                        if (fieldNumber == 2 && stats.graphName.isBlank()) stats.graphName = txt
                        outHintParts.add(txt)
                    } else if (len > 0L) {
                        skipFully(graphStream, len)
                    }
                }
                fieldNumber == 5 && wireType == 2 -> { // GraphProto.initializer (TensorProto) - O(1) ext data & param count scan
                    val len = readVarint64OrNull(graphStream) ?: break
                    if (len > 0L) {
                        val tensorInfo = inspectTensorInitializerHeader(LimitedInputStream(graphStream, len))
                        stats.initializerCount++
                        stats.parameterCount += tensorInfo.paramCount
                        if (!tensorInfo.name.isNullOrBlank() && outInitNames.size < 4096) {
                            outInitNames.add(tensorInfo.name)
                        }
                        if (tensorInfo.externalLocation != null) {
                            outExternalFiles.add(tensorInfo.externalLocation)
                        }
                    }
                }
                fieldNumber == 11 && wireType == 2 -> { // GraphProto.input (ValueInfoProto)
                    val len = readVarint64OrNull(graphStream) ?: break
                    if (len in 1..MAX_METADATA_MSG_BYTES) {
                        val bytes = readExactBytes(graphStream, len.toInt())
                        parseValueInfoProto(bytes)?.let { outInputs.add(it) }
                    } else if (len > 0L) {
                        skipFully(graphStream, len)
                    }
                }
                fieldNumber == 12 && wireType == 2 -> { // GraphProto.output (ValueInfoProto)
                    val len = readVarint64OrNull(graphStream) ?: break
                    if (len in 1..MAX_METADATA_MSG_BYTES) {
                        val bytes = readExactBytes(graphStream, len.toInt())
                        parseValueInfoProto(bytes)?.let { outOutputs.add(it) }
                    } else if (len > 0L) {
                        skipFully(graphStream, len)
                    }
                }
                else -> {
                    if (!skipField(graphStream, wireType)) break
                }
            }
        }
        if (graphStream.remaining > 0L) {
            skipFully(graphStream, graphStream.remaining)
        }
    }

    private fun parseNodeOpAndDomainOnly(nodeStream: LimitedInputStream): Pair<String?, String?> {
        var opType: String? = null
        var domain: String? = null
        while (nodeStream.remaining > 0L) {
            val tag = readVarint64OrNull(nodeStream) ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            when {
                field == 4 && wire == 2 -> { // NodeProto.op_type
                    val len = (readVarint64OrNull(nodeStream) ?: break).toInt().coerceIn(0, 512)
                    opType = String(readExactBytes(nodeStream, len), Charsets.UTF_8)
                }
                field == 7 && wire == 2 -> { // NodeProto.domain
                    val len = (readVarint64OrNull(nodeStream) ?: break).toInt().coerceIn(0, 512)
                    domain = String(readExactBytes(nodeStream, len), Charsets.UTF_8)
                }
                else -> {
                    if (!skipField(nodeStream, wire)) break
                }
            }
            if (opType != null && domain != null) break
        }
        if (nodeStream.remaining > 0L) {
            skipFully(nodeStream, nodeStream.remaining)
        }
        return opType to domain
    }

    private data class InitializerHeaderInfo(
        val name: String?,
        val paramCount: Long,
        val externalLocation: String?
    )

    /**
     * Streams a TensorProto initializer in O(1) memory, skipping raw/numeric weight payloads completely
     * while capturing shape param count, name, and `external_data` (`location`).
     */
    private fun inspectTensorInitializerHeader(tensorStream: LimitedInputStream): InitializerHeaderInfo {
        var isExternal = false
        var location: String? = null
        var name: String? = null
        var dimsProduct = 1L
        var sawDim = false
        while (tensorStream.remaining > 0L) {
            val tag = readVarint64OrNull(tensorStream) ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            when {
                field == 1 && wire == 0 -> { // TensorProto.dims (unpacked repeated int64)
                    val d = readVarint64OrNull(tensorStream) ?: 1L
                    if (d > 0L) {
                        dimsProduct = (dimsProduct * d).coerceAtMost(100_000_000_000L)
                        sawDim = true
                    }
                }
                field == 1 && wire == 2 -> { // TensorProto.dims (packed repeated int64)
                    val len = (readVarint64OrNull(tensorStream) ?: break).toInt().coerceIn(0, 1024)
                    val dimStream = LimitedInputStream(tensorStream, len.toLong())
                    while (dimStream.remaining > 0L) {
                        val d = readVarint64OrNull(dimStream) ?: break
                        if (d > 0L) {
                            dimsProduct = (dimsProduct * d).coerceAtMost(100_000_000_000L)
                            sawDim = true
                        }
                    }
                }
                field == 8 && wire == 2 -> { // TensorProto.name
                    val len = readVarint64OrNull(tensorStream) ?: break
                    if (len in 1..512) {
                        name = String(readExactBytes(tensorStream, len.toInt()), Charsets.UTF_8)
                    } else if (len > 0L) {
                        skipFully(tensorStream, len)
                    }
                }
                field == 13 && wire == 2 -> { // TensorProto.external_data (StringStringEntryProto)
                    val len = readVarint64OrNull(tensorStream) ?: break
                    if (len in 1..4096) {
                        val entryBytes = readExactBytes(tensorStream, len.toInt())
                        parseStringStringEntry(entryBytes)?.let { (k, v) ->
                            if (k == "location" && v.isNotBlank()) {
                                location = v
                                isExternal = true
                            }
                        }
                    } else if (len > 0L) {
                        skipFully(tensorStream, len)
                    }
                }
                field == 14 && wire == 0 -> { // TensorProto.data_location (1 == EXTERNAL)
                    val dataLoc = readVarint64OrNull(tensorStream) ?: 0L
                    if (dataLoc == 1L) isExternal = true
                }
                else -> {
                    if (!skipField(tensorStream, wire)) break
                }
            }
        }
        if (tensorStream.remaining > 0L) {
            skipFully(tensorStream, tensorStream.remaining)
        }
        return InitializerHeaderInfo(
            name = name,
            paramCount = if (sawDim) dimsProduct else 0L,
            externalLocation = if (isExternal) location else null
        )
    }

    private fun parseOpsetImportProto(bytes: ByteArray): Pair<String, Int> {
        val bis = ByteArrayInputStream(bytes)
        var domain = ""
        var version = 0
        while (true) {
            val tag = readVarint64OrNull(bis) ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            when {
                field == 1 && wire == 2 -> {
                    val len = (readVarint64OrNull(bis) ?: break).toInt().coerceIn(0, 512)
                    domain = String(readExactBytes(bis, len), Charsets.UTF_8)
                }
                field == 2 && wire == 0 -> {
                    version = (readVarint64OrNull(bis) ?: 0L).toInt().coerceAtLeast(0)
                }
                else -> if (!skipField(bis, wire)) break
            }
        }
        return domain to version
    }

    private fun parseValueInfoProto(bytes: ByteArray): InputLayoutSpec? {
        val bis = ByteArrayInputStream(bytes)
        var name = "input"
        var parsedShape = longArrayOf(1L, 3L, -1L, -1L)
        var elemType = 1 // ONNX FLOAT

        while (true) {
            val tag = readVarint64OrNull(bis) ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            when {
                field == 1 && wire == 2 -> {
                    val len = (readVarint64OrNull(bis) ?: break).toInt().coerceIn(0, MAX_METADATA_MSG_BYTES)
                    name = String(readExactBytes(bis, len), Charsets.UTF_8)
                }
                field == 2 && wire == 2 -> { // TypeProto
                    val len = (readVarint64OrNull(bis) ?: break).toInt().coerceIn(0, MAX_METADATA_MSG_BYTES)
                    val typeBytes = readExactBytes(bis, len)
                    val (t, shape) = parseTypeProto(typeBytes)
                    elemType = t
                    if (shape.isNotEmpty()) parsedShape = shape
                }
                else -> if (!skipField(bis, wire)) break
            }
        }

        val javaType = when (elemType) {
            1 -> OnnxJavaType.FLOAT
            2 -> OnnxJavaType.UINT8
            3 -> OnnxJavaType.INT8
            6 -> OnnxJavaType.INT32
            7 -> OnnxJavaType.INT64
            10 -> OnnxJavaType.FLOAT16
            11 -> OnnxJavaType.DOUBLE
            16 -> OnnxJavaType.BFLOAT16
            else -> OnnxJavaType.FLOAT
        }
        return buildInputLayoutSpec(name, parsedShape, javaType)
    }

    private fun parseTypeProto(bytes: ByteArray): Pair<Int, LongArray> {
        val bis = ByteArrayInputStream(bytes)
        var elemType = 1
        var shape = LongArray(0)
        while (true) {
            val tag = readVarint64OrNull(bis) ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            if (field == 1 && wire == 2) { // tensor_type (TypeProto.Tensor)
                val len = (readVarint64OrNull(bis) ?: break).toInt().coerceIn(0, MAX_METADATA_MSG_BYTES)
                val tensorBytes = readExactBytes(bis, len)
                val tBis = ByteArrayInputStream(tensorBytes)
                while (true) {
                    val tTag = readVarint64OrNull(tBis) ?: break
                    val tField = (tTag ushr 3).toInt()
                    val tWire = (tTag and 0x07L).toInt()
                    when {
                        tField == 1 && tWire == 0 -> {
                            elemType = (readVarint64OrNull(tBis) ?: 1L).toInt()
                        }
                        tField == 2 && tWire == 2 -> {
                            val sLen = (readVarint64OrNull(tBis) ?: break).toInt().coerceIn(0, MAX_METADATA_MSG_BYTES)
                            shape = parseTensorShapeProto(readExactBytes(tBis, sLen))
                        }
                        else -> if (!skipField(tBis, tWire)) break
                    }
                }
            } else {
                if (!skipField(bis, wire)) break
            }
        }
        return elemType to shape
    }

    private fun parseTensorShapeProto(bytes: ByteArray): LongArray {
        val bis = ByteArrayInputStream(bytes)
        val dims = ArrayList<Long>(4)
        while (true) {
            val tag = readVarint64OrNull(bis) ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            if (field == 1 && wire == 2) {
                val len = (readVarint64OrNull(bis) ?: break).toInt().coerceIn(0, MAX_METADATA_MSG_BYTES)
                val dimBis = ByteArrayInputStream(readExactBytes(bis, len))
                var dimVal = -1L
                while (true) {
                    val dTag = readVarint64OrNull(dimBis) ?: break
                    val dField = (dTag ushr 3).toInt()
                    val dWire = (dTag and 0x07L).toInt()
                    if (dField == 1 && dWire == 0) {
                        dimVal = readVarint64OrNull(dimBis) ?: -1L
                    } else {
                        if (!skipField(dimBis, dWire)) break
                    }
                }
                dims.add(dimVal)
            } else {
                if (!skipField(bis, wire)) break
            }
        }
        return dims.toLongArray()
    }

    private fun parseStringStringEntry(bytes: ByteArray): Pair<String, String>? {
        val bis = ByteArrayInputStream(bytes)
        var k: String? = null
        var v = ""
        while (true) {
            val tag = readVarint64OrNull(bis) ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            when {
                field == 1 && wire == 2 -> {
                    val len = (readVarint64OrNull(bis) ?: break).toInt().coerceIn(0, MAX_METADATA_MSG_BYTES)
                    k = String(readExactBytes(bis, len), Charsets.UTF_8)
                }
                field == 2 && wire == 2 -> {
                    val len = (readVarint64OrNull(bis) ?: break).toInt().coerceIn(0, MAX_METADATA_MSG_BYTES)
                    v = String(readExactBytes(bis, len), Charsets.UTF_8)
                }
                else -> if (!skipField(bis, wire)) break
            }
        }
        return k?.let { it to v }
    }

    private fun readVarint64OrNull(input: InputStream): Long? {
        var shift = 0
        var result = 0L
        while (shift < 64) {
            val b = input.read()
            if (b == -1) {
                return if (shift == 0) null else throw EOFException("Truncated varint")
            }
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        return null
    }

    private fun readExactBytes(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val r = input.read(buf, offset, count - offset)
            if (r <= 0) break
            offset += r
        }
        return if (offset == count) buf else buf.copyOf(offset)
    }

    private fun skipField(input: InputStream, wireType: Int): Boolean {
        return when (wireType) {
            0 -> readVarint64OrNull(input) != null
            1 -> { skipFully(input, 8L); true }
            2 -> {
                val len = readVarint64OrNull(input) ?: return false
                if (len < 0L) return false
                skipFully(input, len)
                true
            }
            5 -> { skipFully(input, 4L); true }
            else -> false
        }
    }

    private fun skipFully(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val scratch = ByteArray(8192)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
                continue
            }
            val r = input.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
            if (r <= 0) break
            remaining -= r
        }
    }

    private class LimitedInputStream(
        private val delegate: InputStream,
        var remaining: Long
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0L) return -1
            val b = delegate.read()
            if (b != -1) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val r = delegate.read(b, off, toRead)
            if (r > 0) remaining -= r
            return r
        }

        override fun skip(n: Long): Long {
            val toSkip = minOf(n, remaining)
            if (toSkip <= 0L) return 0L
            val s = delegate.skip(toSkip)
            if (s > 0L) remaining -= s
            return s
        }
    }

    private fun buildInputLayoutSpec(
        name: String,
        shape: LongArray,
        javaType: OnnxJavaType
    ): InputLayoutSpec {
        var isNhwc = false
        var fixedH = 0
        var fixedW = 0
        var channels = 3
        var is3D = false
        if (shape.size == 4) {
            val d1 = shape[1]
            val d2 = shape[2]
            val d3 = shape[3]
            val c1Valid = d1 == 1L || d1 == 3L || d1 == 4L
            val c3Valid = d3 == 1L || d3 == 3L || d3 == 4L
            isNhwc = c3Valid && !c1Valid
            if (isNhwc) {
                channels = d3.toInt().coerceIn(1, 4)
                fixedH = if (d1 > 0L) d1.toInt() else 0
                fixedW = if (d2 > 0L) d2.toInt() else 0
            } else {
                channels = if (c1Valid) d1.toInt() else 3
                fixedH = if (d2 > 0L) d2.toInt() else 0
                fixedW = if (d3 > 0L) d3.toInt() else 0
            }
        } else if (shape.size == 3) {
            is3D = true
            val d0 = shape[0]
            val d1 = shape[1]
            val d2 = shape[2]
            val c0Valid = d0 == 1L || d0 == 3L || d0 == 4L
            val c2Valid = d2 == 1L || d2 == 3L || d2 == 4L
            isNhwc = c2Valid && !c0Valid
            if (isNhwc) {
                channels = d2.toInt().coerceIn(1, 4)
                fixedH = if (d0 > 0L) d0.toInt() else 0
                fixedW = if (d1 > 0L) d1.toInt() else 0
            } else {
                channels = if (c0Valid) d0.toInt() else 3
                fixedH = if (d1 > 0L) d1.toInt() else 0
                fixedW = if (d2 > 0L) d2.toInt() else 0
            }
        }
        return InputLayoutSpec(
            inputName = name,
            shape = shape,
            javaType = javaType,
            isNhwc = isNhwc,
            fixedWidth = fixedW,
            fixedHeight = fixedH,
            channels = channels,
            is3D = is3D
        )
    }

    private fun resolvePrimaryImageInput(session: OrtSession): InputLayoutSpec {
        val entries = session.inputInfo.entries
        val primaryEntry = entries.firstOrNull { (_, nodeInfo) ->
            val tInfo = nodeInfo.info as? TensorInfo ?: return@firstOrNull false
            if (tInfo.shape.size != 4) return@firstOrNull false
            val s = tInfo.shape
            (s[0] <= 1L) && ((s[1] in listOf(-1L, 1L, 3L, 4L)) || (s[3] in listOf(-1L, 1L, 3L, 4L)))
        } ?: entries.firstOrNull { (_, nodeInfo) ->
            val tInfo = nodeInfo.info as? TensorInfo
            tInfo != null && tInfo.shape.size == 4
        } ?: entries.firstOrNull { (_, nodeInfo) ->
            val tInfo = nodeInfo.info as? TensorInfo
            tInfo != null && tInfo.shape.size == 3
        } ?: entries.firstOrNull()

        val name = primaryEntry?.key ?: session.inputNames.firstOrNull() ?: "input"
        val tensorInfo = primaryEntry?.value?.info as? TensorInfo
        val shape = tensorInfo?.shape ?: longArrayOf(1L, 3L, -1L, -1L)
        val javaType = tensorInfo?.type ?: OnnxJavaType.FLOAT
        return buildInputLayoutSpec(name, shape, javaType)
    }

    fun inferEffectiveNormalization(model: OnnxModelMetadata, customMeta: Map<String, String>? = null): OnnxNormalizationMode {
        if (model.normalization != OnnxNormalizationMode.AUTO) {
            return model.normalization
        }
        return inferNormalization(model.fileName.lowercase(), customMeta)
    }

    private fun inferNormalization(
        lowerHint: String,
        customMeta: Map<String, String>?
    ): OnnxNormalizationMode {
        val metaCombined = customMeta?.entries?.joinToString(" ") { "${it.key}=${it.value}" }?.lowercase().orEmpty()
        if (metaCombined.contains("0.485") && metaCombined.contains("0.229")) {
            return OnnxNormalizationMode.IMAGENET
        }
        if (metaCombined.contains("0.5") && metaCombined.contains("127.5")) {
            return OnnxNormalizationMode.MINUS_ONE_TO_ONE
        }
        if (metaCombined.contains("0..1") || metaCombined.contains("[0,1]") || metaCombined.contains("[0, 1]")) {
            return OnnxNormalizationMode.ZERO_TO_ONE
        }
        return when {
            lowerHint.contains("rmbg-1") || lowerHint.contains("rmbg1") || lowerHint.contains("rmbg_1") ->
                OnnxNormalizationMode.HALF_CENTERED
            lowerHint.contains("isnet") || lowerHint.contains("dis") ->
                OnnxNormalizationMode.HALF_CENTERED
            lowerHint.contains("modnet") ->
                OnnxNormalizationMode.MINUS_ONE_TO_ONE
            lowerHint.contains("rvm") || lowerHint.contains("mobilenetv3") || lowerHint.contains("mediapipe") ->
                OnnxNormalizationMode.ZERO_TO_ONE
            lowerHint.contains("birefnet") ||
                lowerHint.contains("rmbg-2") ||
                lowerHint.contains("rmbg2") ||
                lowerHint.contains("rmbg_2") ||
                lowerHint.contains("u2net") ||
                lowerHint.contains("silueta") ||
                lowerHint.contains("ben") -> OnnxNormalizationMode.IMAGENET
            else -> OnnxNormalizationMode.IMAGENET
        }
    }

    internal fun inferBgrChannelOrder(
        lowerHint: String,
        customMeta: Map<String, String>?,
        inputName: String = ""
    ): Boolean {
        val combined = listOfNotNull(
            lowerHint.lowercase(),
            inputName.lowercase(),
            customMeta?.entries?.joinToString(" ") { "${it.key}=${it.value}" }?.lowercase()
        ).joinToString(" ")

        if (combined.contains("rgb")) {
            if (!combined.contains("bgr")) return false
        }
        if (combined.contains("channel_order=bgr") ||
            combined.contains("color_format=bgr") ||
            combined.contains("color_space=bgr") ||
            combined.contains("input_format=bgr") ||
            combined.contains("bgr_image") ||
            combined.contains("_bgr") ||
            combined.contains("-bgr") ||
            combined.contains("103.939") || // Caffe BGR mean
            combined.contains("0.406, 0.456, 0.485")
        ) {
            return true
        }
        return false
    }

    private fun parseCustomMeanStd(meta: Map<String, String>): Pair<List<Float>, List<Float>> {
        if (meta.isEmpty()) return emptyList<Float>() to emptyList()
        var mean: List<Float> = emptyList()
        var std: List<Float> = emptyList()
        for ((k, v) in meta) {
            val lk = k.lowercase()
            if (lk == "mean" || lk == "img_mean" || lk == "pixel_mean") {
                val parsed = parseFloatTriplet(v)
                if (parsed.size == 3) {
                    mean = if (parsed.any { abs(it) > 2f }) parsed.map { it / 255f } else parsed
                }
            } else if (lk == "std" || lk == "img_std" || lk == "pixel_std") {
                val parsed = parseFloatTriplet(v)
                if (parsed.size == 3) {
                    std = if (parsed.any { abs(it) > 2f }) parsed.map { (it / 255f).coerceAtLeast(1e-4f) } else parsed.map { it.coerceAtLeast(1e-4f) }
                }
            }
        }
        return mean to std
    }

    private fun parseFloatTriplet(raw: String): List<Float> {
        return raw.replace("[", "").replace("]", "")
            .split(',', ' ', ';')
            .mapNotNull { it.trim().toFloatOrNull() }
            .filter { it.isFinite() }
            .take(3)
    }

    private fun buildSpecSummary(inputSpec: InputLayoutSpec, isBgr: Boolean = false): String {
        val dimStr = if (inputSpec.fixedWidth > 0 && inputSpec.fixedHeight > 0) {
            "${inputSpec.fixedWidth}×${inputSpec.fixedHeight}"
        } else {
            "Dynamic"
        }
        val layout = if (inputSpec.isNhwc) "NHWC" else "NCHW"
        val dtype = when (inputSpec.javaType) {
            OnnxJavaType.FLOAT16 -> "FP16"
            OnnxJavaType.BFLOAT16 -> "BF16"
            OnnxJavaType.UINT8 -> "U8"
            OnnxJavaType.INT8 -> "I8"
            else -> ""
        }
        val color = if (isBgr) "BGR" else ""
        return listOf(dimStr, layout, dtype, color).filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun resolveTargetDimensions(
        sourceW: Int,
        sourceH: Int,
        model: OnnxModelMetadata,
        inputSpecWidth: Int,
        inputSpecHeight: Int,
        availableMemoryBytes: Long = Long.MAX_VALUE
    ): Pair<Int, Int> {
        if (inputSpecWidth > 0 && inputSpecHeight > 0) {
            return inputSpecWidth to inputSpecHeight
        }
        if (model.inputWidth > 0 && model.inputHeight > 0) {
            return model.inputWidth to model.inputHeight
        }
        val lower = model.fileName.lowercase()
        return when {
            lower.contains("birefnet") ||
                lower.contains("rmbg-2") ||
                lower.contains("rmbg2") ||
                lower.contains("rmbg_2") ||
                lower.contains("swin") ||
                lower.contains("isnet") ||
                lower.contains("rmbg") ||
                lower.contains("ben2") ||
                lower.contains("ben_") -> 1024 to 1024
            lower.contains("u2net") || lower.contains("silueta") -> 320 to 320
            else -> 512 to 512
        }
    }

    /**
     * Runs any user-imported background removal ONNX model dynamically by inspecting its input/output tensors
     * at runtime and adapting resolution, color layout (NCHW/NHWC, RGB/BGR), data type, and normalization.
     */
    fun runSegmentationModel(
        sourceBitmap: Bitmap,
        env: OrtEnvironment,
        session: OrtSession,
        model: OnnxModelMetadata
    ): Pair<MattePrediction, Float> {
        val outcome = runSegmentationModelWithRecovery(sourceBitmap, env, session, model)
        return outcome.matte to outcome.qualityScore
    }

    fun runSegmentationModelWithRecovery(
        sourceBitmap: Bitmap,
        env: OrtEnvironment,
        session: OrtSession,
        model: OnnxModelMetadata,
        runOptions: OrtSession.RunOptions? = null,
        availableMemoryBytes: Long = Long.MAX_VALUE
    ): SegmentationRunOutcome {
        val inputSpec = resolvePrimaryImageInput(session)
        val adapter = OnnxModelAdapterRegistry.resolveAdapter(model)
        val transform = OnnxSpatialAndIoProcessor.resolveSpatialAdaptation(
            sourceW = sourceBitmap.width,
            sourceH = sourceBitmap.height,
            model = model,
            adapter = adapter,
            specFixedW = inputSpec.fixedWidth,
            specFixedH = inputSpec.fixedHeight,
            availableMemoryBytes = availableMemoryBytes
        )
        val customMeta = runCatching { session.metadata.customMetadata }.getOrNull()
        val normHint = listOf(model.fileName.lowercase(), inputSpec.inputName.lowercase()).joinToString(" ")
        val normMode = if (model.normalization != OnnxNormalizationMode.AUTO) {
            model.normalization
        } else {
            inferNormalization(normHint, customMeta)
        }
        val isBgr = model.isBgr || inferBgrChannelOrder(normHint, customMeta, inputSpec.inputName)
        val (metaMean, metaStd) = if (model.customMean.size == 3 && model.customStd.size == 3 && model.normalization == OnnxNormalizationMode.AUTO) {
            model.customMean to model.customStd
        } else if (model.normalization == OnnxNormalizationMode.AUTO && customMeta != null) {
            parseCustomMeanStd(customMeta)
        } else {
            emptyList<Float>() to emptyList()
        }

        val initialAttempt = tryRunSinglePass(
            sourceBitmap = sourceBitmap,
            env = env,
            session = session,
            spec = inputSpec,
            transform = transform,
            normMode = normMode,
            isBgr = isBgr,
            customMean = metaMean,
            customStd = metaStd,
            model = model,
            runOptions = runOptions
        )
        if (initialAttempt.isSuccess) {
            return initialAttempt.getOrThrow()
        }

        val primaryFailure = initialAttempt.exceptionOrNull()!!
        if (primaryFailure is java.util.concurrent.CancellationException || Thread.currentThread().isInterrupted) {
            throw java.util.concurrent.CancellationException("Background removal cancelled.")
        }

        val hasDynamicSpatialDims = inputSpec.fixedWidth <= 0 || inputSpec.fixedHeight <= 0
        val isOom = primaryFailure is OutOfMemoryError || primaryFailure.cause is OutOfMemoryError
        val isRecoverableShapeErr = isShapeOrDimensionException(primaryFailure)

        if (hasDynamicSpatialDims && isRecoverableShapeErr && !isOom) {
            val candidates = buildAdaptiveCandidateAttempts(
                inputSpec = inputSpec,
                failedW = transform.targetWidth,
                failedH = transform.targetHeight,
                isOom = false,
                errorMessage = primaryFailure.message
            )
            for ((candW, candH, candNhwc) in candidates) {
                if (Thread.currentThread().isInterrupted) {
                    throw java.util.concurrent.CancellationException("Background removal cancelled.")
                }
                val candSpec = if (candNhwc == inputSpec.isNhwc) inputSpec else inputSpec.copy(isNhwc = candNhwc)
                val candTransform = OnnxSpatialAndIoProcessor.resolveSpatialAdaptation(
                    sourceW = sourceBitmap.width,
                    sourceH = sourceBitmap.height,
                    model = model,
                    adapter = adapter,
                    specFixedW = candW,
                    specFixedH = candH,
                    availableMemoryBytes = availableMemoryBytes
                )
                val attempt = tryRunSinglePass(
                    sourceBitmap = sourceBitmap,
                    env = env,
                    session = session,
                    spec = candSpec,
                    transform = candTransform,
                    normMode = normMode,
                    isBgr = isBgr,
                    customMean = metaMean,
                    customStd = metaStd,
                    model = model,
                    runOptions = runOptions
                )
                if (attempt.isSuccess) {
                    val ok = attempt.getOrThrow()
                    return ok.copy(resolvedDynamicDims = candW to candH)
                }
                val err = attempt.exceptionOrNull()
                if (err is java.util.concurrent.CancellationException) throw err
            }
        }

        if (isOom) {
            throw OutOfMemoryError(primaryFailure.message)
        }
        throw IllegalStateException(formatFriendlyOnnxError(primaryFailure, model), primaryFailure)
    }

    private fun tryRunSinglePass(
        sourceBitmap: Bitmap,
        env: OrtEnvironment,
        session: OrtSession,
        spec: InputLayoutSpec,
        transform: SpatialAdaptationTransform,
        normMode: OnnxNormalizationMode,
        isBgr: Boolean,
        customMean: List<Float>,
        customStd: List<Float>,
        model: OnnxModelMetadata,
        runOptions: OrtSession.RunOptions?
    ): Result<SegmentationRunOutcome> {
        val targetW = transform.targetWidth
        val targetH = transform.targetHeight
        return try {
            val tPre0 = System.currentTimeMillis()
            val inputTensors = buildInputTensors(
                sourceBitmap = sourceBitmap,
                env = env,
                session = session,
                primarySpec = spec,
                transform = transform,
                normMode = normMode,
                isBgr = isBgr,
                customMean = customMean,
                customStd = customStd
            )
            val preMs = (System.currentTimeMillis() - tPre0).coerceAtLeast(1L)
            try {
                val tInf0 = System.currentTimeMillis()
                val outputs = if (runOptions != null) {
                    session.run(inputTensors, runOptions)
                } else {
                    session.run(inputTensors)
                }
                val infMs = (System.currentTimeMillis() - tInf0).coerceAtLeast(1L)
                outputs.use { res ->
                    val tPost0 = System.currentTimeMillis()
                    val (rawFloats, outW, outH, outSnapshots) = extractBestMaskTensor(res, targetW, targetH, model)
                    val processed = postProcessMaskValues(rawFloats, outW, outH, model)
                    validateNonDegenerateMask(processed, outW, outH, model)
                    val alignedMatte = OnnxSpatialAndIoProcessor.unpadMaskToOriginalContent(
                        alpha = processed,
                        maskW = outW,
                        maskH = outH,
                        transform = transform
                    )
                    val quality = computeMatteQualityScore(alignedMatte.alpha, alignedMatte.width, alignedMatte.height)
                    val postMs = (System.currentTimeMillis() - tPost0).coerceAtLeast(1L)
                    Result.success(
                        SegmentationRunOutcome(
                            matte = alignedMatte,
                            qualityScore = quality,
                            usedWidth = targetW,
                            usedHeight = targetH,
                            preprocessMs = preMs,
                            inferenceMs = infMs,
                            postProcessMs = postMs,
                            inputLayout = if (spec.isNhwc) "NHWC" else "NCHW",
                            inputDtype = spec.javaType.name,
                            adaptationStrategy = transform.describe(),
                            outputSpecs = outSnapshots
                        )
                    )
                }
            } finally {
                inputTensors.values.forEach { runCatching { it.close() } }
            }
        } catch (t: Throwable) {
            if (t is java.util.concurrent.CancellationException) throw t
            if (t is OutOfMemoryError) {
                clearReusableBuffers()
                runCatching { System.gc() }
            }
            Result.failure(t)
        }
    }

    private fun validateNonDegenerateMask(
        alpha: FloatArray,
        width: Int,
        height: Int,
        model: OnnxModelMetadata
    ) {
        val count = minOf(alpha.size, width * height)
        if (count <= 0) {
            error("Model '${model.displayName}' produced an empty output mask.")
        }
        var finiteCount = 0
        var maxV = 0f
        for (i in 0 until count) {
            val v = alpha[i]
            if (v.isFinite()) {
                finiteCount++
                if (v > maxV) maxV = v
            }
        }
        if (finiteCount == 0) {
            error("Model '${model.displayName}' produced invalid NaN/Inf output values.")
        }
        // Reject completely empty all-zero masks only if max is effectively zero
        if (maxV < 1e-4f) {
            error("Model '${model.displayName}' produced an empty/all-background mask (no foreground detected).")
        }
    }

    private fun buildAdaptiveCandidateAttempts(
        inputSpec: InputLayoutSpec,
        failedW: Int,
        failedH: Int,
        isOom: Boolean,
        errorMessage: String?
    ): List<Triple<Int, Int, Boolean>> {
        if (isOom) return emptyList()
        val list = mutableListOf<Triple<Int, Int, Boolean>>()
        val baseNhwc = inputSpec.isNhwc

        fun addDim(w: Int, h: Int, nhwc: Boolean = baseNhwc) {
            if (list.size >= 2) return
            if (w == failedW && h == failedH && nhwc == baseNhwc) return
            val count = w.toLong() * h.toLong()
            if (count !in 1L..16_000_000L) return
            val entry = Triple(w, h, nhwc)
            if (entry !in list) list.add(entry)
        }

        val msg = errorMessage.orEmpty()
        if (msg.contains("1024") || msg.contains("484")) {
            addDim(1024, 1024)
        }
        if (msg.contains("320")) {
            addDim(320, 320)
        }
        addDim(1024, 1024)
        addDim(512, 512)
        addDim(320, 320)
        return list.take(2)
    }

    private fun isShapeOrDimensionException(t: Throwable): Boolean {
        val msg = generateSequence(t) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" ")
            .lowercase()
        return msg.contains("reshape") ||
            msg.contains("shape") ||
            msg.contains("dimension") ||
            msg.contains("broadcast") ||
            msg.contains("concat") ||
            msg.contains("slice") ||
            msg.contains("split") ||
            msg.contains("gather") ||
            msg.contains("matmul") ||
            msg.contains("invalid_argument") ||
            msg.contains("ort_runtime_exception") ||
            msg.contains("got:")
    }

    fun formatFriendlyOnnxError(t: Throwable, model: OnnxModelMetadata): String {
        val raw = t.message.orEmpty()
        val lower = raw.lowercase()
        return when {
            lower.contains("insufficient_ram") || lower.contains("not_enough_ram") -> raw
            lower.contains("not available in device") -> "Not available in device"
            lower.contains("timed out") -> raw
            lower.contains("non-spatial output") -> raw
            lower.contains("missing external weight") || lower.contains("no such file") || lower.contains("external data") || lower.contains("open file") ->
                "Missing external weights for '${model.displayName}'. Import the .onnx file together with its .onnx.data file or .zip bundle."
            lower.contains("reshape") || lower.contains("dimension") || lower.contains("got:") ->
                "'${model.displayName}' rejected input tensor shape (${model.inputSpecSummary}). Check model compatibility or .zip weights."
            lower.contains("opset") || lower.contains("not_implemented") || lower.contains("unsupported") ->
                "'${model.displayName}' uses an ONNX operator not supported by this mobile runtime."
            lower.contains("terminate") || t is java.util.concurrent.CancellationException ->
                "Background removal cancelled."
            lower.contains("memory") || lower.contains("ram") || t is OutOfMemoryError ->
                "INSUFFICIENT_RAM (NOT_ENOUGH_RAM): Not enough free RAM on device to run '${model.displayName}' (${model.formattedSize})."
            raw.length > 180 ->
                "Could not run '${model.displayName}': ${raw.substringAfter("message:").trim().take(120)}"
            raw.isNotBlank() -> raw
            else -> "Could not run '${model.displayName}'. Please check the imported ONNX file."
        }
    }

    private fun buildInputTensors(
        sourceBitmap: Bitmap,
        env: OrtEnvironment,
        session: OrtSession,
        primarySpec: InputLayoutSpec,
        transform: SpatialAdaptationTransform,
        normMode: OnnxNormalizationMode,
        isBgr: Boolean,
        customMean: List<Float>,
        customStd: List<Float>
    ): Map<String, OnnxTensor> {
        val targetW = transform.targetWidth
        val targetH = transform.targetHeight
        val result = LinkedHashMap<String, OnnxTensor>()
        val countLong = targetW.toLong() * targetH.toLong()
        require(countLong in 1L..16_000_000L) {
            "Model input resolution (${targetW}×${targetH}) exceeds safe device tensor limit."
        }
        val count = countLong.toInt()
        val chCount = primarySpec.channels.coerceIn(1, 4)
        val pixels = ScratchBufferPool.prepareAdaptedArgb8888Pixels(sourceBitmap, transform, chCount)

        val shape = if (primarySpec.is3D) {
            if (primarySpec.isNhwc) {
                longArrayOf(targetH.toLong(), targetW.toLong(), chCount.toLong())
            } else {
                longArrayOf(chCount.toLong(), targetH.toLong(), targetW.toLong())
            }
        } else {
            if (primarySpec.isNhwc) {
                longArrayOf(1L, targetH.toLong(), targetW.toLong(), chCount.toLong())
            } else {
                longArrayOf(1L, chCount.toLong(), targetH.toLong(), targetW.toLong())
            }
        }

        val totalElems = chCount * count
        val primaryTensor = when (primarySpec.javaType) {
            OnnxJavaType.UINT8 -> {
                val buf = ScratchBufferPool.acquireDirectBuffer(totalElems)
                fillUint8ImageBuffer(buf, pixels, count, primarySpec.isNhwc, chCount, isBgr)
                buf.rewind()
                OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.UINT8)
            }
            OnnxJavaType.INT8 -> {
                val buf = ScratchBufferPool.acquireDirectBuffer(totalElems)
                fillInt8ImageBuffer(buf, pixels, count, primarySpec.isNhwc, chCount, isBgr)
                buf.rewind()
                OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.INT8)
            }
            OnnxJavaType.FLOAT16 -> {
                val buf = ScratchBufferPool.acquireDirectBuffer(totalElems * 2)
                fillFloat16ImageBuffer(buf, pixels, count, primarySpec.isNhwc, normMode, chCount, isBgr, customMean, customStd)
                buf.rewind()
                OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.FLOAT16)
            }
            OnnxJavaType.BFLOAT16 -> {
                val buf = ScratchBufferPool.acquireDirectBuffer(totalElems * 2)
                fillBFloat16ImageBuffer(buf, pixels, count, primarySpec.isNhwc, normMode, chCount, isBgr, customMean, customStd)
                buf.rewind()
                OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.BFLOAT16)
            }
            OnnxJavaType.DOUBLE -> {
                val buf = ScratchBufferPool.acquireDirectBuffer(totalElems * 8)
                val db = buf.asDoubleBuffer()
                fillDoubleImageBuffer(db, pixels, count, primarySpec.isNhwc, normMode, chCount, isBgr, customMean, customStd)
                db.rewind()
                OnnxTensor.createTensor(env, db, shape)
            }
            else -> {
                // Zero-copy direct FloatBuffer reused across inferences
                val buf = ScratchBufferPool.acquireDirectBuffer(totalElems * 4)
                val fb = buf.asFloatBuffer()
                fillFloatImageBuffer(fb, pixels, count, primarySpec.isNhwc, normMode, chCount, isBgr, customMean, customStd)
                fb.rewind()
                OnnxTensor.createTensor(env, fb, shape)
            }
        }
        result[primarySpec.inputName] = primaryTensor

        for ((name, nodeInfo) in session.inputInfo) {
            if (name == primarySpec.inputName) continue
            val tInfo = nodeInfo.info as? TensorInfo ?: continue
            createAuxInputTensor(env, name, tInfo, targetW, targetH)?.let { tensor ->
                result[name] = tensor
            }
        }
        return result
    }

    private fun createAuxInputTensor(
        env: OrtEnvironment,
        name: String,
        tInfo: TensorInfo,
        targetW: Int,
        targetH: Int
    ): OnnxTensor? {
        val auxShape = tInfo.shape.map { if (it <= 0L) 1L else it }.toLongArray()
        val auxLenLong = auxShape.fold(1L) { acc, d -> (acc * d).coerceAtMost(MAX_OUTPUT_TENSOR_ELEMENTS) }
        if (auxLenLong !in 1L..8_000_000L) return null
        val len = auxLenLong.toInt()
        val lname = name.lowercase()
        val isDownsample = lname.contains("downsample")
        val isSizeTensor = (lname.contains("size") || lname.contains("dim") || lname.contains("shape")) && len >= 2

        return when (tInfo.type) {
            OnnxJavaType.INT64 -> {
                val arr = LongArray(len)
                if (isSizeTensor) {
                    arr[0] = targetH.toLong()
                    arr[1] = targetW.toLong()
                }
                OnnxTensor.createTensor(env, LongBuffer.wrap(arr), auxShape)
            }
            OnnxJavaType.INT32 -> {
                val arr = IntArray(len)
                if (isSizeTensor) {
                    arr[0] = targetH
                    arr[1] = targetW
                }
                OnnxTensor.createTensor(env, IntBuffer.wrap(arr), auxShape)
            }
            OnnxJavaType.FLOAT16 -> {
                val buf = ByteBuffer.allocateDirect(len * 2).order(ByteOrder.nativeOrder())
                for (i in 0 until len) {
                    val v = when {
                        isDownsample && i == 0 -> 0.25f
                        isSizeTensor && i == 0 -> targetH.toFloat()
                        isSizeTensor && i == 1 -> targetW.toFloat()
                        else -> 0f
                    }
                    buf.putShort(floatToFloat16(v))
                }
                buf.rewind()
                OnnxTensor.createTensor(env, buf, auxShape, OnnxJavaType.FLOAT16)
            }
            OnnxJavaType.UINT8, OnnxJavaType.BOOL -> {
                val buf = ByteBuffer.allocateDirect(len).order(ByteOrder.nativeOrder())
                for (i in 0 until len) buf.put(0)
                buf.rewind()
                OnnxTensor.createTensor(env, buf, auxShape, tInfo.type)
            }
            OnnxJavaType.DOUBLE -> {
                val arr = DoubleArray(len)
                if (isDownsample) arr[0] = 0.25
                if (isSizeTensor) {
                    arr[0] = targetH.toDouble()
                    arr[1] = targetW.toDouble()
                }
                OnnxTensor.createTensor(env, DoubleBuffer.wrap(arr), auxShape)
            }
            else -> {
                val arr = FloatArray(len)
                if (isDownsample) arr[0] = 0.25f
                if (isSizeTensor) {
                    arr[0] = targetH.toFloat()
                    arr[1] = targetW.toFloat()
                }
                OnnxTensor.createTensor(env, FloatBuffer.wrap(arr), auxShape)
            }
        }
    }

    private fun fillUint8ImageBuffer(
        buf: ByteBuffer,
        pixels: IntArray,
        count: Int,
        isNhwc: Boolean,
        channels: Int,
        isBgr: Boolean
    ) {
        if (channels == 1) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val lum = if (a == 0) 255 else ((Color.red(p) * 77 + Color.green(p) * 150 + Color.blue(p) * 29) shr 8)
                buf.put(lum.coerceIn(0, 255).toByte())
            }
            return
        }
        if (isNhwc) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val r = if (a == 0) 255 else Color.red(p)
                val g = if (a == 0) 255 else Color.green(p)
                val b = if (a == 0) 255 else Color.blue(p)
                if (isBgr) {
                    buf.put(b.toByte())
                    buf.put(g.toByte())
                    buf.put(r.toByte())
                } else {
                    buf.put(r.toByte())
                    buf.put(g.toByte())
                    buf.put(b.toByte())
                }
                if (channels == 4) buf.put(a.toByte())
            }
        } else {
            for (c in 0 until channels) {
                for (i in 0 until count) {
                    val p = pixels[i]
                    val a = Color.alpha(p)
                    val v = when (c) {
                        0 -> if (a == 0) 255 else if (isBgr) Color.blue(p) else Color.red(p)
                        1 -> if (a == 0) 255 else Color.green(p)
                        2 -> if (a == 0) 255 else if (isBgr) Color.red(p) else Color.blue(p)
                        else -> a
                    }
                    buf.put(v.toByte())
                }
            }
        }
    }

    private fun fillInt8ImageBuffer(
        buf: ByteBuffer,
        pixels: IntArray,
        count: Int,
        isNhwc: Boolean,
        channels: Int,
        isBgr: Boolean
    ) {
        if (channels == 1) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val lum = if (a == 0) 255 else ((Color.red(p) * 77 + Color.green(p) * 150 + Color.blue(p) * 29) shr 8)
                buf.put((lum - 128).coerceIn(-128, 127).toByte())
            }
            return
        }
        if (isNhwc) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val r = if (a == 0) 255 else Color.red(p)
                val g = if (a == 0) 255 else Color.green(p)
                val b = if (a == 0) 255 else Color.blue(p)
                if (isBgr) {
                    buf.put((b - 128).toByte())
                    buf.put((g - 128).toByte())
                    buf.put((r - 128).toByte())
                } else {
                    buf.put((r - 128).toByte())
                    buf.put((g - 128).toByte())
                    buf.put((b - 128).toByte())
                }
                if (channels == 4) buf.put((a - 128).toByte())
            }
        } else {
            for (c in 0 until channels) {
                for (i in 0 until count) {
                    val p = pixels[i]
                    val a = Color.alpha(p)
                    val v = when (c) {
                        0 -> if (a == 0) 255 else if (isBgr) Color.blue(p) else Color.red(p)
                        1 -> if (a == 0) 255 else Color.green(p)
                        2 -> if (a == 0) 255 else if (isBgr) Color.red(p) else Color.blue(p)
                        else -> a
                    }
                    buf.put((v - 128).toByte())
                }
            }
        }
    }

    private fun resolveChannelNormParams(
        normMode: OnnxNormalizationMode,
        isBgr: Boolean,
        customMean: List<Float>,
        customStd: List<Float>
    ): Pair<FloatArray, FloatArray> {
        if (customMean.size == 3 && customStd.size == 3) {
            val means = floatArrayOf(customMean[0], customMean[1], customMean[2], 0f)
            val invStds = floatArrayOf(1f / customStd[0], 1f / customStd[1], 1f / customStd[2], 1f)
            return means to invStds
        }
        return when (normMode) {
            OnnxNormalizationMode.MINUS_ONE_TO_ONE -> {
                floatArrayOf(0.5f, 0.5f, 0.5f, 0f) to floatArrayOf(2f, 2f, 2f, 1f)
            }
            OnnxNormalizationMode.HALF_CENTERED -> {
                floatArrayOf(0.5f, 0.5f, 0.5f, 0f) to floatArrayOf(1f, 1f, 1f, 1f)
            }
            OnnxNormalizationMode.ZERO_TO_ONE -> {
                floatArrayOf(0f, 0f, 0f, 0f) to floatArrayOf(1f, 1f, 1f, 1f)
            }
            OnnxNormalizationMode.AUTO,
            OnnxNormalizationMode.IMAGENET -> {
                if (isBgr) {
                    floatArrayOf(0.406f, 0.456f, 0.485f, 0f) to floatArrayOf(1f / 0.225f, 1f / 0.224f, 1f / 0.229f, 1f)
                } else {
                    floatArrayOf(0.485f, 0.456f, 0.406f, 0f) to floatArrayOf(1f / 0.229f, 1f / 0.224f, 1f / 0.225f, 1f)
                }
            }
        }
    }

    private fun fillFloatImageBuffer(
        fb: FloatBuffer,
        pixels: IntArray,
        count: Int,
        isNhwc: Boolean,
        normMode: OnnxNormalizationMode,
        channels: Int,
        isBgr: Boolean,
        customMean: List<Float>,
        customStd: List<Float>
    ) {
        val (means, invStds) = resolveChannelNormParams(normMode, isBgr, customMean, customStd)
        val inv255 = 1f / 255f
        val m0 = means[0]; val s0 = invStds[0]
        val m1 = means[1]; val s1 = invStds[1]
        val m2 = means[2]; val s2 = invStds[2]

        if (channels == 1) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val lum = if (a == 0) 1f else ((0.299f * ((p ushr 16) and 0xFF) + 0.587f * ((p ushr 8) and 0xFF) + 0.114f * (p and 0xFF)) * inv255)
                fb.put(i, (lum - m0) * s0)
            }
            return
        }

        if (isNhwc) {
            var pos = 0
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val r = if (a == 0) 1f else ((p ushr 16) and 0xFF) * inv255
                val g = if (a == 0) 1f else ((p ushr 8) and 0xFF) * inv255
                val b = if (a == 0) 1f else (p and 0xFF) * inv255
                val c0 = if (isBgr) b else r
                val c2 = if (isBgr) r else b
                fb.put(pos++, (c0 - m0) * s0)
                fb.put(pos++, (g - m1) * s1)
                fb.put(pos++, (c2 - m2) * s2)
                if (channels == 4) {
                    fb.put(pos++, a * inv255)
                }
            }
        } else {
            val gOffset = count
            val bOffset = count * 2
            val aOffset = count * 3
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val r = if (a == 0) 1f else ((p ushr 16) and 0xFF) * inv255
                val g = if (a == 0) 1f else ((p ushr 8) and 0xFF) * inv255
                val b = if (a == 0) 1f else (p and 0xFF) * inv255
                val c0 = if (isBgr) b else r
                val c2 = if (isBgr) r else b
                fb.put(i, (c0 - m0) * s0)
                fb.put(gOffset + i, (g - m1) * s1)
                fb.put(bOffset + i, (c2 - m2) * s2)
                if (channels == 4) {
                    fb.put(aOffset + i, a * inv255)
                }
            }
        }
    }

    private fun fillDoubleImageBuffer(
        db: DoubleBuffer,
        pixels: IntArray,
        count: Int,
        isNhwc: Boolean,
        normMode: OnnxNormalizationMode,
        channels: Int,
        isBgr: Boolean,
        customMean: List<Float>,
        customStd: List<Float>
    ) {
        val (means, invStds) = resolveChannelNormParams(normMode, isBgr, customMean, customStd)
        val inv255 = 1.0 / 255.0
        val m0 = means[0].toDouble(); val s0 = invStds[0].toDouble()
        val m1 = means[1].toDouble(); val s1 = invStds[1].toDouble()
        val m2 = means[2].toDouble(); val s2 = invStds[2].toDouble()

        if (channels == 1) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val lum = if (a == 0) 1.0 else ((0.299 * ((p ushr 16) and 0xFF) + 0.587 * ((p ushr 8) and 0xFF) + 0.114 * (p and 0xFF)) * inv255)
                db.put(i, (lum - m0) * s0)
            }
            return
        }
        if (isNhwc) {
            var pos = 0
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val r = if (a == 0) 1.0 else ((p ushr 16) and 0xFF) * inv255
                val g = if (a == 0) 1.0 else ((p ushr 8) and 0xFF) * inv255
                val b = if (a == 0) 1.0 else (p and 0xFF) * inv255
                val c0 = if (isBgr) b else r
                val c2 = if (isBgr) r else b
                db.put(pos++, (c0 - m0) * s0)
                db.put(pos++, (g - m1) * s1)
                db.put(pos++, (c2 - m2) * s2)
                if (channels == 4) db.put(pos++, a * inv255)
            }
        } else {
            val gOffset = count
            val bOffset = count * 2
            val aOffset = count * 3
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val r = if (a == 0) 1.0 else ((p ushr 16) and 0xFF) * inv255
                val g = if (a == 0) 1.0 else ((p ushr 8) and 0xFF) * inv255
                val b = if (a == 0) 1.0 else (p and 0xFF) * inv255
                val c0 = if (isBgr) b else r
                val c2 = if (isBgr) r else b
                db.put(i, (c0 - m0) * s0)
                db.put(gOffset + i, (g - m1) * s1)
                db.put(bOffset + i, (c2 - m2) * s2)
                if (channels == 4) db.put(aOffset + i, a * inv255)
            }
        }
    }

    private fun fillFloat16ImageBuffer(
        buf: ByteBuffer,
        pixels: IntArray,
        count: Int,
        isNhwc: Boolean,
        normMode: OnnxNormalizationMode,
        channels: Int,
        isBgr: Boolean,
        customMean: List<Float>,
        customStd: List<Float>
    ) {
        val (means, invStds) = resolveChannelNormParams(normMode, isBgr, customMean, customStd)
        val inv255 = 1f / 255f
        val sb = buf.asShortBuffer()
        val m0 = means[0]; val s0 = invStds[0]
        val m1 = means[1]; val s1 = invStds[1]
        val m2 = means[2]; val s2 = invStds[2]

        if (channels == 1) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val lum = if (a == 0) 1f else ((0.299f * ((p ushr 16) and 0xFF) + 0.587f * ((p ushr 8) and 0xFF) + 0.114f * (p and 0xFF)) * inv255)
                sb.put(i, floatToFloat16((lum - m0) * s0))
            }
            return
        }
        if (isNhwc) {
            var pos = 0
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val r = if (a == 0) 1f else ((p ushr 16) and 0xFF) * inv255
                val g = if (a == 0) 1f else ((p ushr 8) and 0xFF) * inv255
                val b = if (a == 0) 1f else (p and 0xFF) * inv255
                val c0 = if (isBgr) b else r
                val c2 = if (isBgr) r else b
                sb.put(pos++, floatToFloat16((c0 - m0) * s0))
                sb.put(pos++, floatToFloat16((g - m1) * s1))
                sb.put(pos++, floatToFloat16((c2 - m2) * s2))
                if (channels == 4) sb.put(pos++, floatToFloat16(a * inv255))
            }
        } else {
            val gOffset = count
            val bOffset = count * 2
            val aOffset = count * 3
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val r = if (a == 0) 1f else ((p ushr 16) and 0xFF) * inv255
                val g = if (a == 0) 1f else ((p ushr 8) and 0xFF) * inv255
                val b = if (a == 0) 1f else (p and 0xFF) * inv255
                val c0 = if (isBgr) b else r
                val c2 = if (isBgr) r else b
                sb.put(i, floatToFloat16((c0 - m0) * s0))
                sb.put(gOffset + i, floatToFloat16((g - m1) * s1))
                sb.put(bOffset + i, floatToFloat16((c2 - m2) * s2))
                if (channels == 4) sb.put(aOffset + i, floatToFloat16(a * inv255))
            }
        }
    }

    private fun fillBFloat16ImageBuffer(
        buf: ByteBuffer,
        pixels: IntArray,
        count: Int,
        isNhwc: Boolean,
        normMode: OnnxNormalizationMode,
        channels: Int,
        isBgr: Boolean,
        customMean: List<Float>,
        customStd: List<Float>
    ) {
        val (means, invStds) = resolveChannelNormParams(normMode, isBgr, customMean, customStd)
        val inv255 = 1f / 255f
        val sb = buf.asShortBuffer()
        val m0 = means[0]; val s0 = invStds[0]
        val m1 = means[1]; val s1 = invStds[1]
        val m2 = means[2]; val s2 = invStds[2]

        fun toBf16(v: Float): Short = (java.lang.Float.floatToRawIntBits(v) ushr 16).toShort()

        if (channels == 1) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val lum = if (a == 0) 1f else ((0.299f * ((p ushr 16) and 0xFF) + 0.587f * ((p ushr 8) and 0xFF) + 0.114f * (p and 0xFF)) * inv255)
                sb.put(i, toBf16((lum - m0) * s0))
            }
            return
        }
        if (isNhwc) {
            var pos = 0
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val r = if (a == 0) 1f else ((p ushr 16) and 0xFF) * inv255
                val g = if (a == 0) 1f else ((p ushr 8) and 0xFF) * inv255
                val b = if (a == 0) 1f else (p and 0xFF) * inv255
                val c0 = if (isBgr) b else r
                val c2 = if (isBgr) r else b
                sb.put(pos++, toBf16((c0 - m0) * s0))
                sb.put(pos++, toBf16((g - m1) * s1))
                sb.put(pos++, toBf16((c2 - m2) * s2))
                if (channels == 4) sb.put(pos++, toBf16(a * inv255))
            }
        } else {
            val gOffset = count
            val bOffset = count * 2
            val aOffset = count * 3
            for (i in 0 until count) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                val r = if (a == 0) 1f else ((p ushr 16) and 0xFF) * inv255
                val g = if (a == 0) 1f else ((p ushr 8) and 0xFF) * inv255
                val b = if (a == 0) 1f else (p and 0xFF) * inv255
                val c0 = if (isBgr) b else r
                val c2 = if (isBgr) r else b
                sb.put(i, toBf16((c0 - m0) * s0))
                sb.put(gOffset + i, toBf16((g - m1) * s1))
                sb.put(bOffset + i, toBf16((c2 - m2) * s2))
                if (channels == 4) sb.put(aOffset + i, toBf16(a * inv255))
            }
        }
    }

    fun buildNormalizedFloatArray(
        pixels: IntArray,
        count: Int,
        isNhwc: Boolean,
        normMode: OnnxNormalizationMode,
        channels: Int = 3,
        isBgr: Boolean = false
    ): FloatArray {
        val out = FloatArray(channels * count)
        val fb = FloatBuffer.wrap(out)
        fillFloatImageBuffer(fb, pixels, count, isNhwc, normMode, channels, isBgr, emptyList(), emptyList())
        return out
    }

    private data class ExtractedMaskResult(
        val alpha: FloatArray,
        val width: Int,
        val height: Int,
        val outputSnapshots: List<OnnxTensorSpecSnapshot>
    )

    private fun extractBestMaskTensor(
        outputs: OrtSession.Result,
        fallbackW: Int,
        fallbackH: Int,
        model: OnnxModelMetadata
    ): ExtractedMaskResult {
        var bestEntry: Pair<OnnxTensor, TensorInfo>? = null
        var bestScore = Int.MIN_VALUE

        val allEntries = outputs.mapNotNull { entry ->
            val tensor = entry.value as? OnnxTensor ?: return@mapNotNull null
            val info = tensor.info
            Triple(entry.key, tensor, info)
        }
        val outputSnapshots = allEntries.map { (name, _, info) ->
            OnnxTensorSpecSnapshot(
                name = name,
                dims = info.shape.toList(),
                dataType = info.type.name,
                isDynamic = false,
                isRequired = false
            )
        }

        for ((idx, triple) in allEntries.withIndex()) {
            val (name, tensor, info) = triple
            val shape = info.shape
            var score = 0
            val lname = name.lowercase()
            when {
                lname == "pha" || lname == "alpha" || lname == "matte" -> score += 65
                lname == "d0" || lname.contains("matte") || lname.contains("alpha") || lname.contains("mask") || lname.contains("pred") || lname.contains("output") ->
                    score += 45
                lname == "fgr" || lname.contains("foreground") || lname == "rgb" -> score -= 35
            }

            if (shape.size == 4 && shape[1] == 1L && shape[2] == fallbackH.toLong() && shape[3] == fallbackW.toLong()) {
                score += 110 - idx.coerceAtMost(20)
            } else if (shape.size == 4 && shape[3] == 1L && shape[1] == fallbackH.toLong() && shape[2] == fallbackW.toLong()) {
                score += 105
            } else if (shape.size == 3 && shape[1] == fallbackH.toLong() && shape[2] == fallbackW.toLong()) {
                score += 95
            } else if (shape.size == 4 && (shape[1] == 1L || shape[1] == 2L || shape[3] == 1L || shape[3] == 2L)) {
                score += 65
            } else if (shape.size == 2 || shape.size == 3) {
                score += 35
            } else if (shape.size == 4 && (shape[1] == 3L || shape[3] == 3L)) {
                score += 10
            } else if (shape.size == 4 && shape[1] > 4L && shape[3] > 4L) {
                score -= 200
            }

            if (score > bestScore) {
                bestScore = score
                bestEntry = tensor to info
            }
        }

        val (tensor, info) = bestEntry ?: error("Model '${model.displayName}' returned no compatible mask output tensor.")
        val shape = info.shape
        val looksLikeDetectionOrVector = when {
            shape.size <= 1 -> true
            shape.size == 2 && (shape[0] <= 1L || shape[1] <= 10L) -> true
            shape.size == 3 && shape[0] <= 1L && (shape[1] <= 10L || shape[2] <= 10L) -> true
            else -> false
        }
        if (looksLikeDetectionOrVector) {
            error("Model '${model.displayName}' produced non-spatial output ${shape.contentToString()} (likely detection/classification rather than segmentation/alpha matte).")
        }
        val raw = readTensorAsFloats(tensor, info)

        return when {
            shape.size == 4 && shape[1] == 2L -> {
                val h = shape[2].toInt().coerceAtLeast(1)
                val w = shape[3].toInt().coerceAtLeast(1)
                val count = minOf(w * h, raw.size / 2)
                val fg = resolveTwoClassForeground(raw, count, isNhwc = false)
                ExtractedMaskResult(fg, w, h, outputSnapshots)
            }
            shape.size == 4 && shape[3] == 2L -> {
                val h = shape[1].toInt().coerceAtLeast(1)
                val w = shape[2].toInt().coerceAtLeast(1)
                val count = minOf(w * h, raw.size / 2)
                val fg = resolveTwoClassForeground(raw, count, isNhwc = true)
                ExtractedMaskResult(fg, w, h, outputSnapshots)
            }
            shape.size == 4 && shape[3] == 1L -> {
                val h = shape[1].toInt().coerceAtLeast(1)
                val w = shape[2].toInt().coerceAtLeast(1)
                ExtractedMaskResult(raw, w, h, outputSnapshots)
            }
            shape.size == 4 && shape[1] == 3L -> {
                val h = shape[2].toInt().coerceAtLeast(1)
                val w = shape[3].toInt().coerceAtLeast(1)
                val count = minOf(w * h, raw.size / 3)
                val avg = FloatArray(count) { i -> (raw[i] + raw[count + i] + raw[count * 2 + i]) / 3f }
                ExtractedMaskResult(avg, w, h, outputSnapshots)
            }
            shape.size == 4 && shape[3] == 3L -> {
                val h = shape[1].toInt().coerceAtLeast(1)
                val w = shape[2].toInt().coerceAtLeast(1)
                val count = minOf(w * h, raw.size / 3)
                val avg = FloatArray(count) { i -> (raw[i * 3] + raw[i * 3 + 1] + raw[i * 3 + 2]) / 3f }
                ExtractedMaskResult(avg, w, h, outputSnapshots)
            }
            shape.size == 4 -> {
                val h = shape[2].toInt().coerceAtLeast(1)
                val w = shape[3].toInt().coerceAtLeast(1)
                ExtractedMaskResult(raw, w, h, outputSnapshots)
            }
            shape.size == 3 && (shape[2] == 1L || shape[2] == 3L || shape[2] == 4L) && shape[0] > 4L -> {
                val h = shape[0].toInt().coerceAtLeast(1)
                val w = shape[1].toInt().coerceAtLeast(1)
                val ch = shape[2].toInt()
                val out = FloatArray(minOf(w * h, raw.size / ch)) { i ->
                    if (ch == 1) raw[i] else raw[i * ch]
                }
                ExtractedMaskResult(out, w, h, outputSnapshots)
            }
            shape.size == 3 -> {
                val h = shape[1].toInt().coerceAtLeast(1)
                val w = shape[2].toInt().coerceAtLeast(1)
                ExtractedMaskResult(raw, w, h, outputSnapshots)
            }
            shape.size == 2 -> {
                val h = shape[0].toInt().coerceAtLeast(1)
                val w = shape[1].toInt().coerceAtLeast(1)
                ExtractedMaskResult(raw, w, h, outputSnapshots)
            }
            else -> ExtractedMaskResult(raw, fallbackW, fallbackH, outputSnapshots)
        }
    }

    /**
     * Distinguishes 2-channel already-normalized probabilities ([0..1], sum ~ 1.0)
     * from 2-channel raw logits (applies softmax only when needed so probability 0.0 never degrades to 0.269).
     */
    internal fun resolveTwoClassForeground(raw: FloatArray, count: Int, isNhwc: Boolean): FloatArray {
        if (count <= 0) return FloatArray(0)
        var alreadyProbabilities = true
        val sampleStep = maxOf(1, count / 512)
        var i = 0
        while (i < count) {
            val c0 = if (isNhwc) raw[i * 2] else raw[i]
            val c1 = if (isNhwc) raw[i * 2 + 1] else raw[count + i]
            if (!c0.isFinite() || !c1.isFinite() || c0 < -0.02f || c1 < -0.02f || c0 > 1.02f || c1 > 1.02f || abs((c0 + c1) - 1f) > 0.08f) {
                alreadyProbabilities = false
                break
            }
            i += sampleStep
        }

        val fg = FloatArray(count)
        if (alreadyProbabilities) {
            if (isNhwc) {
                for (p in 0 until count) {
                    val v = raw[p * 2 + 1]
                    fg[p] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
                }
            } else {
                for (p in 0 until count) {
                    val v = raw[count + p]
                    fg[p] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
                }
            }
            return fg
        }

        for (p in 0 until count) {
            val bgLogit = if (isNhwc) raw[p * 2] else raw[p]
            val fgLogit = if (isNhwc) raw[p * 2 + 1] else raw[count + p]
            if (!bgLogit.isFinite() || !fgLogit.isFinite()) {
                fg[p] = 0f
                continue
            }
            val maxL = maxOf(bgLogit, fgLogit)
            val eb = exp((bgLogit - maxL).coerceIn(-40f, 0f).toDouble())
            val ef = exp((fgLogit - maxL).coerceIn(-40f, 0f).toDouble())
            fg[p] = (ef / (eb + ef)).toFloat().coerceIn(0f, 1f)
        }
        return fg
    }

    fun postProcessMaskValues(
        raw: FloatArray,
        width: Int,
        height: Int,
        model: OnnxModelMetadata
    ): FloatArray {
        val count = (width * height).coerceAtMost(raw.size)
        if (count <= 0) return FloatArray(0)

        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        var outsideUnitCount = 0
        for (i in 0 until count) {
            val v = raw[i]
            if (v.isFinite()) {
                if (v < minV) minV = v
                if (v > maxV) maxV = v
                if (v < -0.10f || v > 1.10f) outsideUnitCount++
            }
        }

        // Only treat output as unbounded logits when values genuinely lie outside [0, 1] probabilities
        // (avoids mapping probability 0.0 -> sigmoid(0.0) = 0.5 on FP16/quantized outputs near -0.05..1.05).
        val isLogits = minV < -0.15f || maxV > 1.15f || outsideUnitCount > maxOf(4, count / 100)
        val afterActivation = FloatArray(count)
        if (isLogits) {
            for (i in 0 until count) {
                val v = raw[i]
                afterActivation[i] = if (v.isFinite()) {
                    val clamped = v.coerceIn(-30f, 30f)
                    (1.0 / (1.0 + exp(-clamped.toDouble()))).toFloat()
                } else 0f
            }
        } else {
            for (i in 0 until count) {
                val v = raw[i]
                afterActivation[i] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
            }
        }

        val lower = model.fileName.lowercase()
        val shouldMinMax = (!isLogits && (lower.contains("u2net") || lower.contains("rmbg") || lower.contains("isnet"))) ||
            (!isLogits && maxV > 0.25f && minV > 0.02f && (maxV - minV) >= 0.20f)
        return MatteCompositor.normalizeMatte(afterActivation, width, height, minMaxNormalize = shouldMinMax)
    }

    fun computeMatteQualityScore(alpha: FloatArray, width: Int, height: Int): Float {
        if (alpha.isEmpty() || width <= 1 || height <= 1) return 0f
        var decisiveCount = 0
        var edgeSharpSum = 0f
        var edgeCount = 0
        val count = minOf(alpha.size, width * height)
        for (i in 0 until count) {
            val a = alpha[i]
            if (a <= 0.12f || a >= 0.88f) decisiveCount++
        }
        for (y in 0 until height - 1) {
            val row = y * width
            for (x in 0 until width - 1) {
                val a = alpha[row + x]
                val dx = abs(a - alpha[row + x + 1])
                val dy = abs(a - alpha[row + width + x])
                val grad = maxOf(dx, dy)
                if (grad > 0.08f) {
                    edgeSharpSum += grad
                    edgeCount++
                }
            }
        }
        val decisiveness = decisiveCount.toFloat() / count.toFloat()
        val sharpness = if (edgeCount > 0) (edgeSharpSum / edgeCount).coerceIn(0f, 1f) else 0.5f
        return (decisiveness * 0.65f + sharpness * 0.35f).coerceIn(0f, 1f)
    }

    private fun readTensorAsFloats(tensor: OnnxTensor, info: TensorInfo): FloatArray {
        var totalLong = 1L
        for (d in info.shape) {
            totalLong *= d.coerceAtLeast(1L)
            if (totalLong > MAX_OUTPUT_TENSOR_ELEMENTS) {
                error("Model output tensor exceeds safe memory limit ($MAX_OUTPUT_TENSOR_ELEMENTS elements).")
            }
        }
        val total = totalLong.toInt().coerceAtLeast(0)
        return when (info.type) {
            OnnxJavaType.FLOAT16 -> {
                val sb = tensor.shortBuffer
                sb.rewind()
                val n = minOf(total, sb.remaining())
                val out = FloatArray(n)
                for (i in 0 until n) {
                    out[i] = float16ToFloat(sb.get())
                }
                out
            }
            OnnxJavaType.BFLOAT16 -> {
                val sb = tensor.shortBuffer
                sb.rewind()
                val n = minOf(total, sb.remaining())
                val out = FloatArray(n)
                for (i in 0 until n) {
                    out[i] = java.lang.Float.intBitsToFloat((sb.get().toInt() and 0xFFFF) shl 16)
                }
                out
            }
            OnnxJavaType.UINT8 -> {
                val bb = tensor.byteBuffer
                bb.rewind()
                val n = minOf(total, bb.remaining())
                val out = FloatArray(n)
                for (i in 0 until n) {
                    out[i] = (bb.get().toInt() and 0xFF) / 255f
                }
                out
            }
            OnnxJavaType.INT8 -> {
                val bb = tensor.byteBuffer
                bb.rewind()
                val n = minOf(total, bb.remaining())
                val out = FloatArray(n)
                for (i in 0 until n) {
                    out[i] = ((bb.get().toInt() + 128) / 255f).coerceIn(0f, 1f)
                }
                out
            }
            OnnxJavaType.BOOL -> {
                val bb = tensor.byteBuffer
                bb.rewind()
                val n = minOf(total, bb.remaining())
                val out = FloatArray(n)
                for (i in 0 until n) {
                    out[i] = if (bb.get().toInt() != 0) 1f else 0f
                }
                out
            }
            OnnxJavaType.INT32 -> {
                val ib = tensor.intBuffer
                ib.rewind()
                val n = minOf(total, ib.remaining())
                val out = FloatArray(n)
                for (i in 0 until n) {
                    out[i] = ib.get().toFloat()
                }
                out
            }
            OnnxJavaType.INT64 -> {
                val lb = tensor.longBuffer
                lb.rewind()
                val n = minOf(total, lb.remaining())
                val out = FloatArray(n)
                for (i in 0 until n) {
                    out[i] = lb.get().toFloat()
                }
                out
            }
            OnnxJavaType.DOUBLE -> {
                val db = tensor.doubleBuffer
                db.rewind()
                val n = minOf(total, db.remaining())
                val out = FloatArray(n)
                for (i in 0 until n) {
                    out[i] = db.get().toFloat()
                }
                out
            }
            else -> {
                val fb = tensor.floatBuffer
                fb.rewind()
                val n = minOf(total, fb.remaining())
                val out = FloatArray(n)
                fb.get(out, 0, n)
                out
            }
        }
    }

    private fun floatToFloat16(value: Float): Short {
        val bits = java.lang.Float.floatToIntBits(value)
        val sign = (bits ushr 16) and 0x8000
        var valBits = (bits and 0x7FFFFFFF) + 0x1000
        if (valBits >= 0x47800000) {
            return if ((bits and 0x7FFFFFFF) >= 0x47800000) {
                if (valBits < 0x7F800000) (sign or 0x7C00).toShort()
                else (sign or 0x7C00 or ((bits and 0x007FFFFF) ushr 13)).toShort()
            } else {
                (sign or 0x7BFF).toShort()
            }
        }
        if (valBits >= 0x38800000) {
            return (sign or ((valBits - 0x38000000) ushr 13)).toShort()
        }
        if (valBits < 0x33000000) {
            return sign.toShort()
        }
        valBits = (bits and 0x7FFFFFFF) ushr 23
        return (sign or (((bits and 0x007FFFFF) or 0x00800000) + (0x800000 ushr (valBits - 102)) ushr (126 - valBits))).toShort()
    }

    private fun float16ToFloat(hbits: Short): Float {
        val bits = hbits.toInt() and 0xFFFF
        var mant = bits and 0x03FF
        var exp = bits and 0x7C00
        if (exp == 0x7C00) {
            exp = 0x3FC00
        } else if (exp != 0) {
            exp += 0x1C000
            if (mant == 0 && exp > 0x1C400) {
                return java.lang.Float.intBitsToFloat(((bits and 0x8000) shl 16) or (exp shl 13) or 0x3FF)
            }
        } else if (mant != 0) {
            exp = 0x1C400
            do {
                mant = mant shl 1
                exp -= 0x400
            } while ((mant and 0x400) == 0)
            mant = mant and 0x3FF
        }
        return java.lang.Float.intBitsToFloat(((bits and 0x8000) shl 16) or ((exp or mant) shl 13))
    }
}
