package com.example.bgremove

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Color
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.exp

/**
 * Streaming ONNX metadata inspector, tensor preprocessor, and segmentation matte extractor.
 * Designed to inspect and run user-imported background removal ONNX models from a few MB up to 5 GB+
 * without double-loading weights during import or running object-detection submodels.
 */
object DynamicOnnxEngine {

    private const val MAX_METADATA_MSG_BYTES = 1024 * 1024 // 1 MB safety bound for ValueInfoProto/metadata_props
    private const val MAX_OUTPUT_TENSOR_ELEMENTS = 64_000_000L

    private data class InputLayoutSpec(
        val inputName: String,
        val shape: LongArray,
        val javaType: OnnxJavaType,
        val isNhwc: Boolean,
        val fixedWidth: Int,
        val fixedHeight: Int
    )

    private data class ParsedOnnxProtoHeader(
        val sawGraphOrHeader: Boolean,
        val primaryInput: InputLayoutSpec?,
        val metadataProps: Map<String, String>
    )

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
        val inputSpec = parsed?.primaryInput ?: inferFallbackInputSpec(lower)
        val metaProps = parsed?.metadataProps.orEmpty()
        val normalization = inferNormalization(lower, metaProps)
        val specSummary = buildSpecSummary(inputSpec)

        return OnnxModelMetadata(
            id = existingId ?: "imported:$fileName",
            displayName = fileName,
            fileName = fileName,
            filePath = file.absolutePath,
            fileSizeBytes = file.length(),
            externalDataSizeBytes = externalDataSizeBytes,
            inputSpecSummary = specSummary,
            inputWidth = inputSpec.fixedWidth,
            inputHeight = inputSpec.fixedHeight,
            isNhwc = inputSpec.isNhwc,
            isFloat16 = inputSpec.javaType == OnnxJavaType.FLOAT16,
            isUint8 = inputSpec.javaType == OnnxJavaType.UINT8,
            normalization = normalization,
            addedAtMillis = System.currentTimeMillis()
        )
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

    private fun inferFallbackInputSpec(lowerFileName: String): InputLayoutSpec {
        val dim = when {
            lowerFileName.contains("birefnet") ||
                lowerFileName.contains("rmbg-2") ||
                lowerFileName.contains("rmbg2") ||
                lowerFileName.contains("rmbg_2") ||
                lowerFileName.contains("isnet") -> 1024
            lowerFileName.contains("u2net") || lowerFileName.contains("silueta") -> 320
            else -> 0
        }
        return InputLayoutSpec(
            inputName = "input",
            shape = if (dim > 0) longArrayOf(1L, 3L, dim.toLong(), dim.toLong()) else longArrayOf(1L, 3L, -1L, -1L),
            javaType = if (lowerFileName.contains("fp16") || lowerFileName.contains("f16")) OnnxJavaType.FLOAT16 else OnnxJavaType.FLOAT,
            isNhwc = false,
            fixedWidth = dim,
            fixedHeight = dim
        )
    }

    private fun inspectOnnxProtobufStream(file: File): ParsedOnnxProtoHeader? {
        if (!file.exists() || file.length() <= 16L) return null
        BufferedInputStream(FileInputStream(file), 64 * 1024).use { raw ->
            val inputs = mutableListOf<InputLayoutSpec>()
            val metadataProps = LinkedHashMap<String, String>()
            var sawHeader = false

            while (true) {
                val tag = readVarint64OrNull(raw) ?: break
                if (tag <= 0L) return null
                val fieldNumber = (tag ushr 3).toInt()
                val wireType = (tag and 0x07L).toInt()
                if (fieldNumber <= 0 || wireType > 5) return null

                when {
                    fieldNumber == 1 && wireType == 0 -> { // ir_version
                        readVarint64OrNull(raw) ?: return null
                        sawHeader = true
                    }
                    fieldNumber in 2..4 && wireType == 2 -> { // producer_name / version / domain
                        val len = readVarint64OrNull(raw) ?: return null
                        if (len < 0L) return null
                        skipFully(raw, len)
                        sawHeader = true
                    }
                    fieldNumber == 7 && wireType == 2 -> { // graph (GraphProto)
                        val graphLen = readVarint64OrNull(raw) ?: return null
                        if (graphLen <= 0L) return null
                        sawHeader = true
                        parseGraphProtoStream(LimitedInputStream(raw, graphLen), inputs)
                    }
                    fieldNumber == 14 && wireType == 2 -> { // metadata_props
                        val len = readVarint64OrNull(raw) ?: return null
                        if (len in 1..MAX_METADATA_MSG_BYTES) {
                            val bytes = readExactBytes(raw, len.toInt())
                            parseStringStringEntry(bytes)?.let { (k, v) -> metadataProps[k] = v }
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
            val primaryInput = inputs.firstOrNull { it.shape.size == 4 } ?: inputs.firstOrNull()
            return ParsedOnnxProtoHeader(
                sawGraphOrHeader = sawHeader,
                primaryInput = primaryInput,
                metadataProps = metadataProps
            )
        }
    }

    private fun parseGraphProtoStream(graphStream: LimitedInputStream, outInputs: MutableList<InputLayoutSpec>) {
        while (graphStream.remaining > 0L) {
            val tag = readVarint64OrNull(graphStream) ?: break
            if (tag <= 0L) break
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            if (fieldNumber <= 0 || wireType > 5) break

            when {
                fieldNumber == 11 && wireType == 2 -> { // GraphProto.input (ValueInfoProto)
                    val len = readVarint64OrNull(graphStream) ?: break
                    if (len in 1..MAX_METADATA_MSG_BYTES) {
                        val bytes = readExactBytes(graphStream, len.toInt())
                        parseValueInfoProto(bytes)?.let { outInputs.add(it) }
                    } else if (len > 0L) {
                        skipFully(graphStream, len)
                    }
                }
                else -> {
                    // Skips node (1), initializer (5) weight blobs, value_info (13), etc. with zero large allocations
                    if (!skipField(graphStream, wireType)) break
                }
            }
        }
        if (graphStream.remaining > 0L) {
            skipFully(graphStream, graphStream.remaining)
        }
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
            2 -> OnnxJavaType.UINT8
            10 -> OnnxJavaType.FLOAT16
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
        if (shape.size == 4) {
            val d1 = shape[1]
            val d2 = shape[2]
            val d3 = shape[3]
            isNhwc = (d3 == 3L && d1 != 3L)
            if (isNhwc) {
                fixedH = if (d1 > 0L) d1.toInt() else 0
                fixedW = if (d2 > 0L) d2.toInt() else 0
            } else {
                fixedH = if (d2 > 0L) d2.toInt() else 0
                fixedW = if (d3 > 0L) d3.toInt() else 0
            }
        }
        return InputLayoutSpec(
            inputName = name,
            shape = shape,
            javaType = javaType,
            isNhwc = isNhwc,
            fixedWidth = fixedW,
            fixedHeight = fixedH
        )
    }

    private fun resolvePrimaryImageInput(session: OrtSession): InputLayoutSpec {
        val entries = session.inputInfo.entries
        val primaryEntry = entries.firstOrNull { (_, nodeInfo) ->
            val tInfo = nodeInfo.info as? TensorInfo
            tInfo != null && tInfo.shape.size == 4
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
        lowerFileName: String,
        customMeta: Map<String, String>?
    ): OnnxNormalizationMode {
        val metaCombined = customMeta?.entries?.joinToString(" ") { "${it.key}=${it.value}" }?.lowercase().orEmpty()
        if (metaCombined.contains("0.485") && metaCombined.contains("0.229")) {
            return OnnxNormalizationMode.IMAGENET
        }
        return when {
            lowerFileName.contains("rmbg-1") || lowerFileName.contains("rmbg1") || lowerFileName.contains("rmbg_1") ->
                OnnxNormalizationMode.HALF_CENTERED
            lowerFileName.contains("isnet") || lowerFileName.contains("dis") ->
                OnnxNormalizationMode.HALF_CENTERED
            lowerFileName.contains("birefnet") ||
                lowerFileName.contains("rmbg-2") ||
                lowerFileName.contains("rmbg2") ||
                lowerFileName.contains("rmbg_2") ||
                lowerFileName.contains("u2net") ||
                lowerFileName.contains("silueta") ||
                lowerFileName.contains("ben") -> OnnxNormalizationMode.IMAGENET
            else -> OnnxNormalizationMode.IMAGENET
        }
    }

    private fun buildSpecSummary(inputSpec: InputLayoutSpec): String {
        val dimStr = if (inputSpec.fixedWidth > 0 && inputSpec.fixedHeight > 0) {
            "${inputSpec.fixedWidth}×${inputSpec.fixedHeight}"
        } else {
            "Dynamic"
        }
        val layout = if (inputSpec.isNhwc) "NHWC" else "NCHW"
        val dtype = when (inputSpec.javaType) {
            OnnxJavaType.FLOAT16 -> "FP16"
            OnnxJavaType.UINT8 -> "U8"
            else -> ""
        }
        return listOf(dimStr, layout, dtype).filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun resolveTargetDimensions(
        sourceW: Int,
        sourceH: Int,
        model: OnnxModelMetadata,
        inputSpecWidth: Int,
        inputSpecHeight: Int
    ): Pair<Int, Int> {
        if (inputSpecWidth > 0 && inputSpecHeight > 0) {
            return inputSpecWidth to inputSpecHeight
        }
        if (model.inputWidth > 0 && model.inputHeight > 0) {
            return model.inputWidth to model.inputHeight
        }
        val lower = model.fileName.lowercase()
        return when {
            lower.contains("birefnet") || lower.contains("rmbg-2") || lower.contains("rmbg2") -> 1024 to 1024
            lower.contains("isnet") || lower.contains("rmbg") -> 1024 to 1024
            lower.contains("u2net") || lower.contains("silueta") -> 320 to 320
            else -> MatteCompositor.computeAlignedDimensions(sourceW, sourceH, maxEdge = 512)
        }
    }

    /**
     * Runs any user-imported background removal ONNX model dynamically by inspecting its input/output tensors
     * at runtime and adapting resolution, color layout (NCHW/NHWC), data type, and normalization.
     */
    fun runSegmentationModel(
        sourceBitmap: Bitmap,
        env: OrtEnvironment,
        session: OrtSession,
        model: OnnxModelMetadata
    ): Pair<MattePrediction, Float> {
        val inputSpec = resolvePrimaryImageInput(session)
        val (targetW, targetH) = resolveTargetDimensions(
            sourceBitmap.width,
            sourceBitmap.height,
            model,
            inputSpec.fixedWidth,
            inputSpec.fixedHeight
        )
        val normMode = inferEffectiveNormalization(model, runCatching { session.metadata.customMetadata }.getOrNull())
        val inputTensors = buildInputTensors(sourceBitmap, env, session, inputSpec, targetW, targetH, normMode)
        try {
            session.run(inputTensors).use { outputs ->
                val (rawFloats, outW, outH) = extractBestMaskTensor(outputs, targetW, targetH)
                val processed = postProcessMaskValues(rawFloats, outW, outH, model)
                val quality = computeMatteQualityScore(processed, outW, outH)
                return MattePrediction(alpha = processed, width = outW, height = outH) to quality
            }
        } finally {
            inputTensors.values.forEach { runCatching { it.close() } }
        }
    }

    private fun buildInputTensors(
        sourceBitmap: Bitmap,
        env: OrtEnvironment,
        session: OrtSession,
        primarySpec: InputLayoutSpec,
        targetW: Int,
        targetH: Int,
        normMode: OnnxNormalizationMode
    ): Map<String, OnnxTensor> {
        val result = LinkedHashMap<String, OnnxTensor>()
        val resized = if (sourceBitmap.width == targetW && sourceBitmap.height == targetH) {
            sourceBitmap
        } else {
            Bitmap.createScaledBitmap(sourceBitmap, targetW, targetH, true)
        }
        try {
            val countLong = targetW.toLong() * targetH.toLong()
            require(countLong in 1L..16_000_000L) {
                "Model input resolution (${targetW}×${targetH}) exceeds safe device tensor limit."
            }
            val count = countLong.toInt()
            val pixels = IntArray(count)
            resized.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)

            val shape = if (primarySpec.isNhwc) {
                longArrayOf(1L, targetH.toLong(), targetW.toLong(), 3L)
            } else {
                longArrayOf(1L, 3L, targetH.toLong(), targetW.toLong())
            }

            val primaryTensor = when (primarySpec.javaType) {
                OnnxJavaType.UINT8 -> {
                    val buf = ByteBuffer.allocateDirect(3 * count).order(ByteOrder.nativeOrder())
                    if (primarySpec.isNhwc) {
                        for (i in 0 until count) {
                            val p = pixels[i]
                            val a = Color.alpha(p)
                            buf.put((if (a == 0) 255 else Color.red(p)).toByte())
                            buf.put((if (a == 0) 255 else Color.green(p)).toByte())
                            buf.put((if (a == 0) 255 else Color.blue(p)).toByte())
                        }
                    } else {
                        for (c in 0..2) {
                            for (i in 0 until count) {
                                val p = pixels[i]
                                val a = Color.alpha(p)
                                val v = when (c) {
                                    0 -> if (a == 0) 255 else Color.red(p)
                                    1 -> if (a == 0) 255 else Color.green(p)
                                    else -> if (a == 0) 255 else Color.blue(p)
                                }
                                buf.put(v.toByte())
                            }
                        }
                    }
                    buf.rewind()
                    OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.UINT8)
                }
                OnnxJavaType.FLOAT16 -> {
                    val floats = buildNormalizedFloatArray(pixels, count, primarySpec.isNhwc, normMode)
                    val buf = ByteBuffer.allocateDirect(floats.size * 2).order(ByteOrder.nativeOrder())
                    for (f in floats) {
                        buf.putShort(floatToFloat16(f))
                    }
                    buf.rewind()
                    OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.FLOAT16)
                }
                else -> {
                    val floats = buildNormalizedFloatArray(pixels, count, primarySpec.isNhwc, normMode)
                    val fb = FloatBuffer.wrap(floats)
                    OnnxTensor.createTensor(env, fb, shape)
                }
            }
            result[primarySpec.inputName] = primaryTensor

            for ((name, nodeInfo) in session.inputInfo) {
                if (name == primarySpec.inputName) continue
                val tInfo = nodeInfo.info as? TensorInfo ?: continue
                val auxShape = tInfo.shape.map { if (it <= 0L) 1L else it }.toLongArray()
                val auxLenLong = auxShape.fold(1L) { acc, d -> (acc * d).coerceAtMost(MAX_OUTPUT_TENSOR_ELEMENTS) }
                if (auxLenLong !in 1L..8_000_000L) continue
                val auxArr = FloatArray(auxLenLong.toInt())
                if (name.lowercase().contains("downsample")) {
                    auxArr[0] = 0.25f
                }
                result[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(auxArr), auxShape)
            }
            return result
        } finally {
            if (resized !== sourceBitmap && !resized.isRecycled) {
                resized.recycle()
            }
        }
    }

    fun buildNormalizedFloatArray(
        pixels: IntArray,
        count: Int,
        isNhwc: Boolean,
        normMode: OnnxNormalizationMode
    ): FloatArray {
        val out = FloatArray(3 * count)

        fun normChannel(v: Float, ch: Int): Float = when (normMode) {
            OnnxNormalizationMode.MINUS_ONE_TO_ONE -> (v / 127.5f) - 1f
            OnnxNormalizationMode.HALF_CENTERED -> (v / 255f) - 0.5f
            OnnxNormalizationMode.ZERO_TO_ONE -> v / 255f
            OnnxNormalizationMode.AUTO,
            OnnxNormalizationMode.IMAGENET -> {
                val f = v / 255f
                when (ch) {
                    0 -> (f - 0.485f) / 0.229f
                    1 -> (f - 0.456f) / 0.224f
                    else -> (f - 0.406f) / 0.225f
                }
            }
        }

        if (isNhwc) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val r = if (a == 0) 255f else Color.red(p).toFloat()
                val g = if (a == 0) 255f else Color.green(p).toFloat()
                val b = if (a == 0) 255f else Color.blue(p).toFloat()
                val base = i * 3
                out[base] = normChannel(r, 0)
                out[base + 1] = normChannel(g, 1)
                out[base + 2] = normChannel(b, 2)
            }
        } else {
            val gOffset = count
            val bOffset = count * 2
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val r = if (a == 0) 255f else Color.red(p).toFloat()
                val g = if (a == 0) 255f else Color.green(p).toFloat()
                val b = if (a == 0) 255f else Color.blue(p).toFloat()
                out[i] = normChannel(r, 0)
                out[gOffset + i] = normChannel(g, 1)
                out[bOffset + i] = normChannel(b, 2)
            }
        }
        return out
    }

    private fun extractBestMaskTensor(
        outputs: OrtSession.Result,
        fallbackW: Int,
        fallbackH: Int
    ): Triple<FloatArray, Int, Int> {
        var bestEntry: Pair<OnnxTensor, TensorInfo>? = null
        var bestScore = -1

        val allEntries = outputs.mapNotNull { entry ->
            val tensor = entry.value as? OnnxTensor ?: return@mapNotNull null
            val info = tensor.info
            Triple(entry.key, tensor, info)
        }

        for ((idx, triple) in allEntries.withIndex()) {
            val (name, tensor, info) = triple
            val shape = info.shape
            var score = 0
            val lname = name.lowercase()
            if (lname == "d0" || lname.contains("matte") || lname.contains("alpha") || lname.contains("mask") || lname.contains("output")) {
                score += 40
            }
            if (shape.size == 4 && shape[1] == 1L && shape[2] == fallbackH.toLong() && shape[3] == fallbackW.toLong()) {
                score += 100
                score += idx
            } else if (shape.size == 4 && shape[3] == 1L && shape[1] == fallbackH.toLong() && shape[2] == fallbackW.toLong()) {
                score += 95
            } else if (shape.size == 3 && shape[1] == fallbackH.toLong() && shape[2] == fallbackW.toLong()) {
                score += 90
            } else if (shape.size == 4 && (shape[1] == 1L || shape[1] == 2L)) {
                score += 60
            } else if (shape.size == 2 || shape.size == 3) {
                score += 30
            }
            if (score > bestScore) {
                bestScore = score
                bestEntry = tensor to info
            }
        }

        val (tensor, info) = bestEntry ?: error("Model returned no compatible mask output tensor.")
        val shape = info.shape
        val raw = readTensorAsFloats(tensor, info)

        return when {
            shape.size == 4 && shape[1] == 2L -> {
                val h = shape[2].toInt().coerceAtLeast(1)
                val w = shape[3].toInt().coerceAtLeast(1)
                val count = minOf(w * h, raw.size / 2)
                val fg = FloatArray(count)
                for (i in 0 until count) {
                    val bgLogit = raw[i]
                    val fgLogit = raw[count + i]
                    val maxL = maxOf(bgLogit, fgLogit)
                    val eb = exp((bgLogit - maxL).toDouble())
                    val ef = exp((fgLogit - maxL).toDouble())
                    fg[i] = (ef / (eb + ef)).toFloat()
                }
                Triple(fg, w, h)
            }
            shape.size == 4 && shape[3] == 1L -> {
                val h = shape[1].toInt().coerceAtLeast(1)
                val w = shape[2].toInt().coerceAtLeast(1)
                Triple(raw, w, h)
            }
            shape.size == 4 -> {
                val h = shape[2].toInt().coerceAtLeast(1)
                val w = shape[3].toInt().coerceAtLeast(1)
                Triple(raw, w, h)
            }
            shape.size == 3 -> {
                val h = shape[1].toInt().coerceAtLeast(1)
                val w = shape[2].toInt().coerceAtLeast(1)
                Triple(raw, w, h)
            }
            shape.size == 2 -> {
                val h = shape[0].toInt().coerceAtLeast(1)
                val w = shape[1].toInt().coerceAtLeast(1)
                Triple(raw, w, h)
            }
            else -> Triple(raw, fallbackW, fallbackH)
        }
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
        for (i in 0 until count) {
            val v = raw[i]
            if (v.isFinite()) {
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }
        }

        val isLogits = (minV < -0.05f || maxV > 1.05f)
        val afterSigmoid = FloatArray(count)
        if (isLogits) {
            for (i in 0 until count) {
                val v = raw[i]
                afterSigmoid[i] = if (v.isFinite()) {
                    val clamped = v.coerceIn(-30f, 30f)
                    (1.0 / (1.0 + exp(-clamped.toDouble()))).toFloat()
                } else 0f
            }
        } else {
            for (i in 0 until count) {
                val v = raw[i]
                afterSigmoid[i] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
            }
        }

        val lower = model.fileName.lowercase()
        val shouldMinMax = !isLogits && (lower.contains("u2net") || lower.contains("rmbg") || lower.contains("isnet"))
        return MatteCompositor.normalizeMatte(afterSigmoid, width, height, minMaxNormalize = shouldMinMax)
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
