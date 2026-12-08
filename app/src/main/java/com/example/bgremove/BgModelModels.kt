package com.example.bgremove

import kotlinx.serialization.Serializable

@Serializable
enum class OnnxNormalizationMode(val label: String) {
    AUTO("Auto"),
    IMAGENET("ImageNet"),
    MINUS_ONE_TO_ONE("[-1, 1]"),
    HALF_CENTERED("[-0.5, 0.5]"),
    ZERO_TO_ONE("[0, 1]");

    fun next(): OnnxNormalizationMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

@Serializable
data class OnnxTensorSpecSnapshot(
    val name: String,
    val dims: List<Long> = emptyList(),
    val dataType: String = "FLOAT",
    val isDynamic: Boolean = false,
    val isRequired: Boolean = true
) {
    val formattedShape: String
        get() = if (dims.isEmpty()) "[]" else dims.joinToString("×", prefix = "[", postfix = "]") {
            if (it <= 0L) "?" else it.toString()
        }
}

@Serializable
data class OnnxModelMetadata(
    val id: String,
    val displayName: String,
    val fileName: String,
    val filePath: String = "",
    val fileSizeBytes: Long = 0L,
    val externalDataSizeBytes: Long = 0L,
    val inputSpecSummary: String = "Dynamic",
    val inputWidth: Int = 0,
    val inputHeight: Int = 0,
    val isNhwc: Boolean = false,
    val isFloat16: Boolean = false,
    val isUint8: Boolean = false,
    val normalization: OnnxNormalizationMode = OnnxNormalizationMode.AUTO,
    val addedAtMillis: Long = 0L,
    val isBgr: Boolean = false,
    val channels: Int = 3,
    val opsetVersion: Int = 0,
    val externalDataFiles: List<String> = emptyList(),
    val operatorTypes: List<String> = emptyList(),
    val customMean: List<Float> = emptyList(),
    val customStd: List<Float> = emptyList(),
    val preferredProvider: String = "AUTO",
    val isDirectReference: Boolean = false,
    val irVersion: Int = 0,
    val producerName: String = "",
    val graphName: String = "",
    val parameterCountEstimate: Long = 0L,
    val initializerCount: Int = 0,
    val inputSpecs: List<OnnxTensorSpecSnapshot> = emptyList(),
    val outputSpecs: List<OnnxTensorSpecSnapshot> = emptyList(),
    val optionalInputNames: List<String> = emptyList(),
    val requiredInputNames: List<String> = emptyList(),
    val operatorDomains: List<String> = emptyList(),
    val adapterId: String = "generic_onnx",
    val metadataProps: Map<String, String> = emptyMap()
) {
    val totalSizeBytes: Long
        get() = (fileSizeBytes.coerceAtLeast(0L) + externalDataSizeBytes.coerceAtLeast(0L))

    val formattedSize: String
        get() {
            val bytes = totalSizeBytes
            return when {
                bytes <= 0L -> "Imported"
                bytes >= 1024L * 1024L * 1024L ->
                    String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
                bytes >= 1024L * 1024L ->
                    String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
                bytes >= 1024L ->
                    String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
                else -> "$bytes B"
            }
        }
}

data class BgInferenceMetrics(
    val coldLoadMs: Long = 0L,
    val epInitMs: Long = 0L,
    val preprocessMs: Long = 0L,
    val inferenceMs: Long = 0L,
    val postProcessMs: Long = 0L,
    val totalMs: Long = 0L,
    val peakHeapDeltaBytes: Long = 0L,
    val peakSysMemDeltaBytes: Long = 0L,
    val executionProvider: String = "CPU",
    val usedWidth: Int = 0,
    val usedHeight: Int = 0,
    val layout: String = "NCHW",
    val dtype: String = "FLOAT",
    val qualityScore: Float = 0f,
    val adaptationStrategy: String = ""
)

data class ImportModelsResult(
    val imported: List<OnnxModelMetadata>,
    val skippedCount: Int,
    val errorMessage: String? = null
)
