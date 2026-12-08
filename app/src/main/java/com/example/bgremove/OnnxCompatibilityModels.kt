package com.example.bgremove

import android.graphics.Color

enum class CompatibilityStatus(val label: String) {
    PASS("PASS"),
    READY_TO_RUN("READY_TO_RUN"),
    WARNING("WARNING"),
    UNKNOWN("UNKNOWN"),
    NOT_SUPPORTED("NOT_SUPPORTED"),
    INSUFFICIENT_RAM("INSUFFICIENT_RAM"),
    FAILED("FAILED");

    val isBlocking: Boolean
        get() = this == FAILED || this == NOT_SUPPORTED || this == INSUFFICIENT_RAM
}

enum class SpatialAdaptationMode(val label: String) {
    LETTERBOX_PAD("Aspect-Preserving Letterbox Pad & Unpad"),
    DIRECT_RESIZE("Direct Model Resize"),
    DYNAMIC_NATIVE("Dynamic Aspect-Aligned Resolution")
}

data class SpatialAdaptationTransform(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val targetWidth: Int,
    val targetHeight: Int,
    val mode: SpatialAdaptationMode,
    val contentWidth: Int,
    val contentHeight: Int,
    val padLeft: Int,
    val padTop: Int,
    val padColorArgb: Int = Color.WHITE
) {
    val hasPadding: Boolean
        get() = mode == SpatialAdaptationMode.LETTERBOX_PAD &&
            (padLeft > 0 || padTop > 0 || contentWidth < targetWidth || contentHeight < targetHeight)

    fun describe(): String {
        return when (mode) {
            SpatialAdaptationMode.LETTERBOX_PAD ->
                "Letterbox Pad ${sourceWidth}×${sourceHeight} -> ${targetWidth}×${targetHeight} (content ${contentWidth}×${contentHeight}, pad ${padLeft},${padTop})"
            SpatialAdaptationMode.DYNAMIC_NATIVE ->
                "Dynamic Native ${sourceWidth}×${sourceHeight} -> ${targetWidth}×${targetHeight}"
            SpatialAdaptationMode.DIRECT_RESIZE ->
                "Direct Resize ${sourceWidth}×${sourceHeight} -> ${targetWidth}×${targetHeight}"
        }
    }
}

data class MemoryCompatibilityAssessment(
    val totalSystemRamBytes: Long,
    val availableSystemRamBytes: Long,
    val appMaxHeapBytes: Long,
    val appUsedHeapBytes: Long,
    val appFreeHeapBytes: Long,
    val nativeHeapAllocatedBytes: Long,
    val isLowMemory: Boolean,
    val modelWeightBytes: Long,
    val estimatedIntermediateBytes: Long,
    val estimatedPrePostBufferBytes: Long,
    val estimatedAdditionalOverheadBytes: Long,
    val estimatedPeakRequiredBytes: Long,
    val isEstimated: Boolean,
    val hasSufficientMemory: Boolean,
    val status: CompatibilityStatus,
    val summaryMessage: String
) {
    val estimatedRequiredMb: Long
        get() = (estimatedPeakRequiredBytes / (1024L * 1024L)).coerceAtLeast(1L)

    val availableRamMb: Long
        get() = (availableSystemRamBytes / (1024L * 1024L)).coerceAtLeast(0L)

    val appFreeHeapMb: Long
        get() = (appFreeHeapBytes / (1024L * 1024L)).coerceAtLeast(0L)
}

data class OperatorCompatibilityAssessment(
    val opsetVersion: Int,
    val irVersion: Int,
    val totalOperators: Int,
    val supportedOperators: List<String>,
    val partialOperators: List<String>,
    val unsupportedOperators: List<String>,
    val customDomains: List<String>,
    val status: CompatibilityStatus,
    val notes: String
)

data class ExecutionProviderAssessment(
    val selectedProvider: String,
    val evaluatedProviders: List<String>,
    val providerStatuses: Map<String, String>,
    val nnapiEligible: Boolean,
    val nnapiReason: String,
    val xnnpackEligible: Boolean,
    val xnnpackReason: String,
    val probedLatencyMsByProvider: Map<String, Long> = emptyMap(),
    val status: CompatibilityStatus,
    val fallbackPolicy: String = "Auto CPU safe fallback"
)

data class StageCheckResult(
    val stageNumber: Int,
    val stageName: String,
    val status: CompatibilityStatus,
    val summary: String,
    val isEstimated: Boolean = false
)

data class StageTimingsSnapshot(
    val modelLoadMs: Long = 0L,
    val runtimeInitMs: Long = 0L,
    val preprocessingMs: Long = 0L,
    val inferenceMs: Long = 0L,
    val postprocessingMs: Long = 0L,
    val dummyCheckMs: Long = 0L,
    val totalMs: Long = 0L
)

data class ModelAdapterProfile(
    val adapterId: String,
    val architectureName: String,
    val preferredSpatialMode: SpatialAdaptationMode,
    val defaultWidth: Int,
    val defaultHeight: Int,
    val defaultNormalization: OnnxNormalizationMode,
    val prefersBgr: Boolean = false,
    val minDim: Int = 128,
    val maxDim: Int = 1024,
    val multipleOf: Int = 32,
    val isAspectSensitive: Boolean = true,
    val activationScaleFactor: Float = 1.6f,
    val missingRequirementNotes: List<String> = emptyList()
)

data class OnnxCompatibilityReport(
    val modelId: String,
    val modelName: String,
    val architectureName: String,
    val adapterId: String,
    val parameterCountEstimate: Long,
    val weightFootprintBytes: Long,
    val inputSpecs: List<OnnxTensorSpecSnapshot>,
    val outputSpecs: List<OnnxTensorSpecSnapshot>,
    val resolvedResolution: String,
    val adaptationStrategy: String,
    val preprocessingSummary: String,
    val memoryAssessment: MemoryCompatibilityAssessment,
    val executionProviderAssessment: ExecutionProviderAssessment,
    val operatorAssessment: OperatorCompatibilityAssessment,
    val stageResults: List<StageCheckResult>,
    val initStatus: CompatibilityStatus,
    val initDetail: String,
    val dummyTestStatus: CompatibilityStatus,
    val dummyTestDetail: String,
    val outputValidationStatus: CompatibilityStatus,
    val outputValidationDetail: String,
    val lastStageTimings: StageTimingsSnapshot? = null,
    val limitations: List<String> = emptyList(),
    val overallStatus: CompatibilityStatus,
    val readinessSummary: String,
    val isFullPreRunVerified: Boolean = false,
    val verificationSignature: String = "",
    val validatedAtEpochMs: Long = System.currentTimeMillis()
)
