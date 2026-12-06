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
import java.nio.DoubleBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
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

    data class SegmentationRunOutcome(
        val matte: MattePrediction,
        val qualityScore: Float,
        val usedWidth: Int,
        val usedHeight: Int,
        val resolvedDynamicDims: Pair<Int, Int>? = null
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
    )

    private data class ParsedOnnxProtoHeader(
        val sawGraphOrHeader: Boolean,
        val primaryInput: InputLayoutSpec?,
        val metadataProps: Map<String, String>,
        val graphHintText: String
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
        val hintText = listOfNotNull(
            lower,
            parsed?.graphHintText?.lowercase(),
            parsed?.primaryInput?.inputName?.lowercase()
        ).joinToString(" ")
        val inputSpec = parsed?.primaryInput ?: inferFallbackInputSpec(hintText)
        val metaProps = parsed?.metadataProps.orEmpty()
        val normalization = inferNormalization(hintText, metaProps)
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
                    fieldNumber == 6 && wireType == 2 -> { // doc_string
                        val len = readVarint64OrNull(raw) ?: return null
                        if (len in 1..2048) {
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
                        parseGraphProtoStream(LimitedInputStream(raw, graphLen), inputs, outputs, hintParts)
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
            val chosenInput = inputs.firstOrNull { spec ->
                val lname = spec.inputName.lowercase()
                !lname.endsWith(".weight") && !lname.endsWith(".bias") &&
                    !lname.contains("running_mean") && !lname.contains("running_var") &&
                    spec.shape.size == 4 &&
                    (spec.shape[0] <= 1L) &&
                    (spec.channels in setOf(1, 3, 4)) &&
                    (spec.fixedWidth <= 0 || spec.fixedWidth >= 32)
            } ?: inputs.firstOrNull { it.shape.size == 4 && it.shape[0] <= 1L }
                ?: inputs.firstOrNull { it.shape.size == 4 }
                ?: inputs.firstOrNull()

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
                primaryInput = primaryInput,
                metadataProps = metadataProps,
                graphHintText = hintParts.joinToString(" ")
            )
        }
    }

    private fun parseGraphProtoStream(
        graphStream: LimitedInputStream,
        outInputs: MutableList<InputLayoutSpec>,
        outOutputs: MutableList<InputLayoutSpec>,
        outHintParts: MutableList<String>
    ) {
        while (graphStream.remaining > 0L) {
            val tag = readVarint64OrNull(graphStream) ?: break
            if (tag <= 0L) break
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            if (fieldNumber <= 0 || wireType > 5) break

            when {
                (fieldNumber == 2 || fieldNumber == 10) && wireType == 2 -> { // graph name / doc_string
                    val len = readVarint64OrNull(graphStream) ?: break
                    if (len in 1..2048) {
                        outHintParts.add(String(readExactBytes(graphStream, len.toInt()), Charsets.UTF_8))
                    } else if (len > 0L) {
                        skipFully(graphStream, len)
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
        return when {
            lowerHint.contains("rmbg-1") || lowerHint.contains("rmbg1") || lowerHint.contains("rmbg_1") ->
                OnnxNormalizationMode.HALF_CENTERED
            lowerHint.contains("isnet") || lowerHint.contains("dis") ->
                OnnxNormalizationMode.HALF_CENTERED
            lowerHint.contains("modnet") ->
                OnnxNormalizationMode.MINUS_ONE_TO_ONE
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
            lower.contains("birefnet") || lower.contains("rmbg-2") || lower.contains("rmbg2") || lower.contains("rmbg_2") || lower.contains("swin") -> 1024 to 1024
            lower.contains("isnet") || lower.contains("rmbg") -> 1024 to 1024
            lower.contains("ben2") || lower.contains("ben_") -> 1024 to 1024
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
        val outcome = runSegmentationModelWithRecovery(sourceBitmap, env, session, model)
        return outcome.matte to outcome.qualityScore
    }

    fun runSegmentationModelWithRecovery(
        sourceBitmap: Bitmap,
        env: OrtEnvironment,
        session: OrtSession,
        model: OnnxModelMetadata
    ): SegmentationRunOutcome {
        val inputSpec = resolvePrimaryImageInput(session)
        val (initialW, initialH) = resolveTargetDimensions(
            sourceBitmap.width,
            sourceBitmap.height,
            model,
            inputSpec.fixedWidth,
            inputSpec.fixedHeight
        )
        val customMeta = runCatching { session.metadata.customMetadata }.getOrNull()
        val normHint = listOf(model.fileName.lowercase(), inputSpec.inputName.lowercase()).joinToString(" ")
        val normMode = if (model.normalization != OnnxNormalizationMode.AUTO) {
            model.normalization
        } else {
            inferNormalization(normHint, customMeta)
        }

        val initialAttempt = tryRunSinglePass(
            sourceBitmap = sourceBitmap,
            env = env,
            session = session,
            spec = inputSpec,
            targetW = initialW,
            targetH = initialH,
            normMode = normMode,
            model = model
        )
        if (initialAttempt.isSuccess) {
            return initialAttempt.getOrThrow()
        }

        val primaryFailure = initialAttempt.exceptionOrNull()!!
        val hasDynamicSpatialDims = inputSpec.fixedWidth <= 0 || inputSpec.fixedHeight <= 0
        val isOom = primaryFailure is OutOfMemoryError || primaryFailure.cause is OutOfMemoryError
        val isRecoverableShapeErr = isShapeOrDimensionException(primaryFailure)

        if (hasDynamicSpatialDims && (isRecoverableShapeErr || isOom)) {
            val candidates = buildAdaptiveCandidateAttempts(
                inputSpec = inputSpec,
                failedW = initialW,
                failedH = initialH,
                isOom = isOom,
                errorMessage = primaryFailure.message
            )
            for ((candW, candH, candNhwc) in candidates) {
                val candSpec = if (candNhwc == inputSpec.isNhwc) inputSpec else inputSpec.copy(isNhwc = candNhwc)
                val attempt = tryRunSinglePass(
                    sourceBitmap = sourceBitmap,
                    env = env,
                    session = session,
                    spec = candSpec,
                    targetW = candW,
                    targetH = candH,
                    normMode = normMode,
                    model = model
                )
                if (attempt.isSuccess) {
                    val ok = attempt.getOrThrow()
                    return ok.copy(resolvedDynamicDims = candW to candH)
                }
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
        targetW: Int,
        targetH: Int,
        normMode: OnnxNormalizationMode,
        model: OnnxModelMetadata
    ): Result<SegmentationRunOutcome> {
        return try {
            val inputTensors = buildInputTensors(sourceBitmap, env, session, spec, targetW, targetH, normMode)
            try {
                session.run(inputTensors).use { outputs ->
                    val (rawFloats, outW, outH) = extractBestMaskTensor(outputs, targetW, targetH)
                    val processed = postProcessMaskValues(rawFloats, outW, outH, model)
                    val quality = computeMatteQualityScore(processed, outW, outH)
                    Result.success(
                        SegmentationRunOutcome(
                            matte = MattePrediction(alpha = processed, width = outW, height = outH),
                            qualityScore = quality,
                            usedWidth = targetW,
                            usedHeight = targetH
                        )
                    )
                }
            } finally {
                inputTensors.values.forEach { runCatching { it.close() } }
            }
        } catch (t: Throwable) {
            if (t is java.util.concurrent.CancellationException) throw t
            if (t is OutOfMemoryError) {
                runCatching { System.gc() }
            }
            Result.failure(t)
        }
    }

    private fun buildAdaptiveCandidateAttempts(
        inputSpec: InputLayoutSpec,
        failedW: Int,
        failedH: Int,
        isOom: Boolean,
        errorMessage: String?
    ): List<Triple<Int, Int, Boolean>> {
        val list = mutableListOf<Triple<Int, Int, Boolean>>()
        val baseNhwc = inputSpec.isNhwc

        fun addDim(w: Int, h: Int, nhwc: Boolean = baseNhwc) {
            if (w == failedW && h == failedH && nhwc == baseNhwc) return
            val count = w.toLong() * h.toLong()
            if (count !in 1L..16_000_000L) return
            val entry = Triple(w, h, nhwc)
            if (entry !in list) list.add(entry)
        }

        if (isOom) {
            val failedPixels = failedW.toLong() * failedH.toLong()
            for (d in listOf(512, 384, 320, 256)) {
                if (d.toLong() * d.toLong() < failedPixels) {
                    addDim(d, d)
                }
            }
            return list
        }

        // Prioritize 1024x1024 & 512x512 for Swin/BiRefNet/Transformer models (e.g. Reshape 121 windows),
        // then common fixed export dimensions.
        val msg = errorMessage.orEmpty()
        if (msg.contains("121") || msg.contains("484") || msg.contains("1024")) {
            addDim(1024, 1024)
            addDim(512, 512)
        }
        for (d in listOf(1024, 512, 768, 384, 320, 640, 256, 224)) {
            addDim(d, d)
        }

        // If layout channels were also dynamic (-1), try flipped NCHW/NHWC on core sizes
        val hasDynamicChannels = inputSpec.shape.size == 4 && inputSpec.shape[1] <= 0L && inputSpec.shape[3] <= 0L
        if (hasDynamicChannels) {
            for (d in listOf(1024, 512, 320)) {
                addDim(d, d, !baseNhwc)
            }
        }
        return list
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
            lower.contains("no such file") || lower.contains("external data") || lower.contains("open file") ->
                "Missing external weights for '${model.displayName}'. Import the .onnx file together with its .onnx.data file or .zip bundle."
            lower.contains("reshape") || lower.contains("dimension") || lower.contains("got:") ->
                "'${model.displayName}' rejected input tensor shape (${model.inputSpecSummary}). Check model compatibility or .zip weights."
            lower.contains("opset") || lower.contains("not_implemented") || lower.contains("unsupported") ->
                "'${model.displayName}' uses an ONNX operator not supported by this mobile runtime."
            lower.contains("memory") || t is OutOfMemoryError ->
                "Not enough free RAM on device to run '${model.displayName}' (${model.formattedSize})."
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

            val chCount = primarySpec.channels.coerceIn(1, 4)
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

            val primaryTensor = when (primarySpec.javaType) {
                OnnxJavaType.UINT8 -> {
                    val buf = ByteBuffer.allocateDirect(chCount * count).order(ByteOrder.nativeOrder())
                    fillUint8ImageBuffer(buf, pixels, count, primarySpec.isNhwc, chCount)
                    buf.rewind()
                    OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.UINT8)
                }
                OnnxJavaType.INT8 -> {
                    val buf = ByteBuffer.allocateDirect(chCount * count).order(ByteOrder.nativeOrder())
                    fillInt8ImageBuffer(buf, pixels, count, primarySpec.isNhwc, chCount)
                    buf.rewind()
                    OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.INT8)
                }
                OnnxJavaType.FLOAT16 -> {
                    val floats = buildNormalizedFloatArray(pixels, count, primarySpec.isNhwc, normMode, chCount)
                    val buf = ByteBuffer.allocateDirect(floats.size * 2).order(ByteOrder.nativeOrder())
                    for (f in floats) {
                        buf.putShort(floatToFloat16(f))
                    }
                    buf.rewind()
                    OnnxTensor.createTensor(env, buf, shape, OnnxJavaType.FLOAT16)
                }
                OnnxJavaType.DOUBLE -> {
                    val floats = buildNormalizedFloatArray(pixels, count, primarySpec.isNhwc, normMode, chCount)
                    val doubles = DoubleArray(floats.size) { floats[it].toDouble() }
                    OnnxTensor.createTensor(env, DoubleBuffer.wrap(doubles), shape)
                }
                else -> {
                    val floats = buildNormalizedFloatArray(pixels, count, primarySpec.isNhwc, normMode, chCount)
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(floats), shape)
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
        } finally {
            if (resized !== sourceBitmap && !resized.isRecycled) {
                resized.recycle()
            }
        }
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
        channels: Int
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
                buf.put((if (a == 0) 255 else Color.red(p)).toByte())
                buf.put((if (a == 0) 255 else Color.green(p)).toByte())
                buf.put((if (a == 0) 255 else Color.blue(p)).toByte())
                if (channels == 4) buf.put(a.toByte())
            }
        } else {
            for (c in 0 until channels) {
                for (i in 0 until count) {
                    val p = pixels[i]
                    val a = Color.alpha(p)
                    val v = when (c) {
                        0 -> if (a == 0) 255 else Color.red(p)
                        1 -> if (a == 0) 255 else Color.green(p)
                        2 -> if (a == 0) 255 else Color.blue(p)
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
        channels: Int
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
                buf.put(((if (a == 0) 255 else Color.red(p)) - 128).toByte())
                buf.put(((if (a == 0) 255 else Color.green(p)) - 128).toByte())
                buf.put(((if (a == 0) 255 else Color.blue(p)) - 128).toByte())
                if (channels == 4) buf.put((a - 128).toByte())
            }
        } else {
            for (c in 0 until channels) {
                for (i in 0 until count) {
                    val p = pixels[i]
                    val a = Color.alpha(p)
                    val v = when (c) {
                        0 -> if (a == 0) 255 else Color.red(p)
                        1 -> if (a == 0) 255 else Color.green(p)
                        2 -> if (a == 0) 255 else Color.blue(p)
                        else -> a
                    }
                    buf.put((v - 128).toByte())
                }
            }
        }
    }

    fun buildNormalizedFloatArray(
        pixels: IntArray,
        count: Int,
        isNhwc: Boolean,
        normMode: OnnxNormalizationMode,
        channels: Int = 3
    ): FloatArray {
        val out = FloatArray(channels * count)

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
                    2 -> (f - 0.406f) / 0.225f
                    else -> f
                }
            }
        }

        if (channels == 1) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val lum = if (a == 0) 255f else (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p))
                out[i] = normChannel(lum, 0)
            }
            return out
        }

        if (isNhwc) {
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val r = if (a == 0) 255f else Color.red(p).toFloat()
                val g = if (a == 0) 255f else Color.green(p).toFloat()
                val b = if (a == 0) 255f else Color.blue(p).toFloat()
                val base = i * channels
                out[base] = normChannel(r, 0)
                out[base + 1] = normChannel(g, 1)
                out[base + 2] = normChannel(b, 2)
                if (channels == 4) {
                    out[base + 3] = a / 255f
                }
            }
        } else {
            val gOffset = count
            val bOffset = count * 2
            val aOffset = count * 3
            for (i in 0 until count) {
                val p = pixels[i]
                val a = Color.alpha(p)
                val r = if (a == 0) 255f else Color.red(p).toFloat()
                val g = if (a == 0) 255f else Color.green(p).toFloat()
                val b = if (a == 0) 255f else Color.blue(p).toFloat()
                out[i] = normChannel(r, 0)
                out[gOffset + i] = normChannel(g, 1)
                out[bOffset + i] = normChannel(b, 2)
                if (channels == 4) {
                    out[aOffset + i] = a / 255f
                }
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
            } else if (shape.size == 4 && (shape[1] == 1L || shape[1] == 2L || shape[3] == 1L || shape[3] == 2L)) {
                score += 60
            } else if (shape.size == 2 || shape.size == 3) {
                score += 30
            } else if (shape.size == 4 && (shape[1] == 3L || shape[3] == 3L)) {
                score += 15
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
            shape.size == 4 && shape[3] == 2L -> {
                val h = shape[1].toInt().coerceAtLeast(1)
                val w = shape[2].toInt().coerceAtLeast(1)
                val count = minOf(w * h, raw.size / 2)
                val fg = FloatArray(count)
                for (i in 0 until count) {
                    val bgLogit = raw[i * 2]
                    val fgLogit = raw[i * 2 + 1]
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
            shape.size == 4 && shape[1] == 3L -> {
                val h = shape[2].toInt().coerceAtLeast(1)
                val w = shape[3].toInt().coerceAtLeast(1)
                val count = minOf(w * h, raw.size / 3)
                val avg = FloatArray(count) { i -> (raw[i] + raw[count + i] + raw[count * 2 + i]) / 3f }
                Triple(avg, w, h)
            }
            shape.size == 4 && shape[3] == 3L -> {
                val h = shape[1].toInt().coerceAtLeast(1)
                val w = shape[2].toInt().coerceAtLeast(1)
                val count = minOf(w * h, raw.size / 3)
                val avg = FloatArray(count) { i -> (raw[i * 3] + raw[i * 3 + 1] + raw[i * 3 + 2]) / 3f }
                Triple(avg, w, h)
            }
            shape.size == 4 -> {
                val h = shape[2].toInt().coerceAtLeast(1)
                val w = shape[3].toInt().coerceAtLeast(1)
                Triple(raw, w, h)
            }
            shape.size == 3 && (shape[2] == 1L || shape[2] == 3L || shape[2] == 4L) && shape[0] > 4L -> {
                val h = shape[0].toInt().coerceAtLeast(1)
                val w = shape[1].toInt().coerceAtLeast(1)
                val ch = shape[2].toInt()
                val out = FloatArray(minOf(w * h, raw.size / ch)) { i ->
                    if (ch == 1) raw[i] else raw[i * ch]
                }
                Triple(out, w, h)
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
