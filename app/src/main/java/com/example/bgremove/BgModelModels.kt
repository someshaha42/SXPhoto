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
    val addedAtMillis: Long = 0L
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

data class ImportModelsResult(
    val imported: List<OnnxModelMetadata>,
    val skippedCount: Int,
    val errorMessage: String? = null
)
