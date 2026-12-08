package com.example.bgremove

import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.File
import java.util.EnumSet

/**
 * Coordinates the 12-stage ONNX Pre-Execution Compatibility Pipeline across:
 *  - Phase A (Static Inspection Stages 1-7): fast, zero-weight-allocation analysis on load/selection.
 *  - Phase B (Active Probe Stages 8-12): live session init, EP probing, dummy inference, output check,
 *    and memory stability verification right before execution or via manual Report check.
 */
object OnnxCompatibilityEngine {

    fun buildVerificationSignature(model: OnnxModelMetadata): String {
        val file = File(model.filePath)
        val mtime = if (file.exists()) file.lastModified() else 0L
        return "${model.id}|${model.filePath}|$mtime|${model.normalization.name}|${model.preferredProvider}|${model.isBgr}"
    }

    fun evaluateStaticStages(
        context: Context,
        model: OnnxModelMetadata,
        availableProviders: Set<OrtProvider> = safeQueryProviders(),
        incompatibleBackends: Set<ExecutionBackend> = emptySet(),
        cachedLatencies: Map<ExecutionBackend, Long> = emptyMap(),
        sourceW: Int = 1024,
        sourceH: Int = 1024
    ): OnnxCompatibilityReport {
        val modelFile = File(model.filePath)
        val validation = DynamicOnnxEngine.validateModelBeforeSession(modelFile, model)
        val adapter = OnnxModelAdapterRegistry.resolveAdapter(model)
        val transform = OnnxSpatialAndIoProcessor.resolveSpatialAdaptation(
            sourceW = sourceW,
            sourceH = sourceH,
            model = model,
            adapter = adapter,
            specFixedW = model.inputWidth,
            specFixedH = model.inputHeight,
            availableMemoryBytes = OnnxMemoryAndMonitor.captureDeviceMemory(context).availableSystemRamBytes
        )
        val memSnapshot = OnnxMemoryAndMonitor.captureDeviceMemory(context)
        val optLevel = chooseRecommendedOptLevel(model.totalSizeBytes, memSnapshot.isLowMemory)
        val memAssessment = OnnxMemoryAndMonitor.assessModelMemoryCompatibility(
            snapshot = memSnapshot,
            model = model,
            adapter = adapter,
            targetW = transform.targetWidth,
            targetH = transform.targetHeight,
            optLevel = optLevel
        )
        val opAssessment = OnnxModelAdapterRegistry.analyzeOperators(model)
        val inputValidation = OnnxSpatialAndIoProcessor.validateStaticInputSpecs(model, adapter)
        val epAssessment = OnnxModelAdapterRegistry.evaluateExecutionProviders(
            model = model,
            opAssessment = opAssessment,
            mem = memAssessment,
            availableProviders = availableProviders,
            incompatibleForModel = incompatibleBackends,
            cachedLatencies = cachedLatencies
        )

        val stages = mutableListOf<StageCheckResult>()

        // Stage 1: File integrity
        val s1Status = when {
            !modelFile.exists() || !modelFile.canRead() -> CompatibilityStatus.FAILED
            !validation.isValid && validation.missingExternalFiles.isEmpty() -> CompatibilityStatus.FAILED
            else -> CompatibilityStatus.PASS
        }
        stages += StageCheckResult(
            stageNumber = 1,
            stageName = "Model File Integrity",
            status = s1Status,
            summary = if (s1Status == CompatibilityStatus.PASS) {
                "${model.fileName} (${model.formattedSize}) readable & valid header."
            } else {
                validation.errorMessage ?: "Not available in device or invalid ONNX header."
            }
        )

        // Stage 2: Graph & external weights inspection
        val s2Status = when {
            validation.missingExternalFiles.isNotEmpty() -> CompatibilityStatus.FAILED
            model.opsetVersion <= 0 && model.operatorTypes.isEmpty() -> CompatibilityStatus.UNKNOWN
            else -> CompatibilityStatus.PASS
        }
        val paramStr = if (model.parameterCountEstimate > 0L) {
            String.format(java.util.Locale.US, "%,d params", model.parameterCountEstimate)
        } else {
            "${model.initializerCount} initializers"
        }
        stages += StageCheckResult(
            stageNumber = 2,
            stageName = "Graph & External Weights",
            status = s2Status,
            summary = when {
                validation.missingExternalFiles.isNotEmpty() ->
                    "Missing weight file(s): ${validation.missingExternalFiles.joinToString(", ")}"
                else ->
                    "${adapter.architectureName} • Opset ${model.opsetVersion.takeIf { it > 0 } ?: "?"} • $paramStr • ${model.externalDataFiles.size} external shard(s)"
            }
        )

        // Stage 3: Tensor spec validation
        stages += StageCheckResult(
            stageNumber = 3,
            stageName = "Tensor Specifications",
            status = inputValidation.status,
            summary = inputValidation.summary
        )

        // Stage 4: Input shape compatibility
        val s4Status = when {
            transform.targetWidth <= 0 || transform.targetHeight <= 0 -> CompatibilityStatus.FAILED
            else -> CompatibilityStatus.PASS
        }
        stages += StageCheckResult(
            stageNumber = 4,
            stageName = "Input Shape & Resolution",
            status = s4Status,
            summary = "Resolved ${transform.targetWidth}×${transform.targetHeight} via ${transform.mode.label}"
        )

        // Stage 5: Preprocessing compatibility
        val effNorm = DynamicOnnxEngine.inferEffectiveNormalization(model, model.metadataProps)
        val colorLabel = if (model.isBgr) "BGR" else "RGB"
        val layoutLabel = if (model.isNhwc) "NHWC" else "NCHW"
        val dtypeLabel = when {
            model.isUint8 -> "UINT8"
            model.isFloat16 -> "FLOAT16"
            else -> "FLOAT32"
        }
        val preSummary = "$layoutLabel • $colorLabel • ch=${model.channels} • $dtypeLabel • Norm=${effNorm.label}"
        val s5Status = if (adapter.missingRequirementNotes.isNotEmpty() && model.normalization == OnnxNormalizationMode.AUTO) {
            CompatibilityStatus.WARNING
        } else {
            CompatibilityStatus.PASS
        }
        stages += StageCheckResult(
            stageNumber = 5,
            stageName = "Preprocessing & Normalization",
            status = s5Status,
            summary = preSummary
        )

        // Stage 6: RAM availability
        stages += StageCheckResult(
            stageNumber = 6,
            stageName = "Device RAM & Memory Fit",
            status = memAssessment.status,
            summary = memAssessment.summaryMessage,
            isEstimated = memAssessment.isEstimated
        )

        // Stage 7: Operator compatibility
        stages += StageCheckResult(
            stageNumber = 7,
            stageName = "ONNX Operator & Opset Check",
            status = opAssessment.status,
            summary = opAssessment.notes
        )

        // Stages 8-12 pending active pre-run validation
        stages += StageCheckResult(8, "Execution Provider Selection", epAssessment.status, "Candidate order: ${epAssessment.evaluatedProviders.joinToString(" -> ")}")
        stages += StageCheckResult(9, "Runtime Initialization Probe", CompatibilityStatus.UNKNOWN, "Deferred until Process or Run Check")
        stages += StageCheckResult(10, "Controlled Dummy-Input Inference", CompatibilityStatus.UNKNOWN, "Deferred until Process or Run Check")
        stages += StageCheckResult(11, "Output Tensor & Mask Validation", CompatibilityStatus.UNKNOWN, "Deferred until Process or Run Check")
        stages += StageCheckResult(12, "Runtime Memory Stability", CompatibilityStatus.UNKNOWN, "Pending pre-run verification")

        val limitations = buildList {
            addAll(adapter.missingRequirementNotes)
            if (opAssessment.partialOperators.isNotEmpty()) {
                add("Conditional ops (${opAssessment.partialOperators.take(3).joinToString(", ")}) routed to CPU for stability.")
            }
            if (!epAssessment.nnapiEligible) {
                add("NNAPI skipped: ${epAssessment.nnapiReason}")
            }
            if (model.externalDataSizeBytes > 0L) {
                add("Uses external companion weight data (${model.formattedSize}).")
            }
        }

        val overallStatus = when {
            s1Status == CompatibilityStatus.FAILED || s2Status == CompatibilityStatus.FAILED -> CompatibilityStatus.FAILED
            !memAssessment.hasSufficientMemory -> CompatibilityStatus.INSUFFICIENT_RAM
            opAssessment.status == CompatibilityStatus.NOT_SUPPORTED || inputValidation.status == CompatibilityStatus.NOT_SUPPORTED ->
                CompatibilityStatus.NOT_SUPPORTED
            s5Status == CompatibilityStatus.WARNING ||
                opAssessment.status == CompatibilityStatus.WARNING ||
                memAssessment.status == CompatibilityStatus.WARNING ||
                inputValidation.status == CompatibilityStatus.WARNING -> CompatibilityStatus.WARNING
            else -> CompatibilityStatus.READY_TO_RUN
        }

        val readinessSummary = when (overallStatus) {
            CompatibilityStatus.FAILED -> validation.errorMessage ?: "Static integrity check failed."
            CompatibilityStatus.INSUFFICIENT_RAM -> memAssessment.summaryMessage
            CompatibilityStatus.NOT_SUPPORTED -> opAssessment.notes
            CompatibilityStatus.WARNING -> "Static check passed with notes; tap Process or Run Check to verify session & dummy inference."
            CompatibilityStatus.READY_TO_RUN -> "Static checks passed; dummy test runs automatically before inference."
            else -> "Pending verification."
        }

        return OnnxCompatibilityReport(
            modelId = model.id,
            modelName = model.displayName,
            architectureName = adapter.architectureName,
            adapterId = adapter.adapterId,
            parameterCountEstimate = model.parameterCountEstimate,
            weightFootprintBytes = model.totalSizeBytes,
            inputSpecs = model.inputSpecs,
            outputSpecs = model.outputSpecs,
            resolvedResolution = "${transform.targetWidth}×${transform.targetHeight}",
            adaptationStrategy = transform.describe(),
            preprocessingSummary = preSummary,
            memoryAssessment = memAssessment,
            executionProviderAssessment = epAssessment,
            operatorAssessment = opAssessment,
            stageResults = stages,
            initStatus = CompatibilityStatus.UNKNOWN,
            initDetail = "Not initialized yet (lightweight load mode).",
            dummyTestStatus = CompatibilityStatus.UNKNOWN,
            dummyTestDetail = "Runs before inference (or tap Run Check).",
            outputValidationStatus = CompatibilityStatus.UNKNOWN,
            outputValidationDetail = "Awaiting dummy inference.",
            limitations = limitations,
            overallStatus = overallStatus,
            readinessSummary = readinessSummary,
            isFullPreRunVerified = false,
            verificationSignature = buildVerificationSignature(model)
        )
    }

    fun finalizeReportWithActiveStages(
        baseReport: OnnxCompatibilityReport,
        epAssessment: ExecutionProviderAssessment,
        probeOutcome: OnnxSpatialAndIoProcessor.DummyProbeOutcome,
        postMemAssessment: MemoryCompatibilityAssessment,
        stageTimings: StageTimingsSnapshot? = baseReport.lastStageTimings
    ): OnnxCompatibilityReport {
        val stabilityStatus = when {
            !postMemAssessment.hasSufficientMemory -> CompatibilityStatus.INSUFFICIENT_RAM
            probeOutcome.dummyStatus == CompatibilityStatus.FAILED -> CompatibilityStatus.FAILED
            postMemAssessment.status == CompatibilityStatus.WARNING -> CompatibilityStatus.WARNING
            else -> CompatibilityStatus.PASS
        }
        val stabilityDetail = if (postMemAssessment.hasSufficientMemory) {
            "Post-probe heap free ${postMemAssessment.appFreeHeapMb} MB • Sys free ${postMemAssessment.availableRamMb} MB (Stable)."
        } else {
            postMemAssessment.summaryMessage
        }

        val updatedStages = baseReport.stageResults.map { st ->
            when (st.stageNumber) {
                6 -> st.copy(status = postMemAssessment.status, summary = postMemAssessment.summaryMessage)
                8 -> st.copy(
                    status = epAssessment.status,
                    summary = "Active: ${epAssessment.selectedProvider} (checked: ${epAssessment.evaluatedProviders.joinToString(", ")})"
                )
                9 -> st.copy(status = probeOutcome.initStatus, summary = probeOutcome.initDetail)
                10 -> st.copy(status = probeOutcome.dummyStatus, summary = probeOutcome.dummyDetail)
                11 -> st.copy(status = probeOutcome.outputStatus, summary = probeOutcome.outputDetail)
                12 -> st.copy(status = stabilityStatus, summary = stabilityDetail)
                else -> st
            }
        }

        val mergedOutputs = if (probeOutcome.resolvedOutputSpecs.isNotEmpty()) {
            probeOutcome.resolvedOutputSpecs
        } else {
            baseReport.outputSpecs
        }

        val hasFailure = updatedStages.any { it.status == CompatibilityStatus.FAILED }
        val hasUnsupported = updatedStages.any { it.status == CompatibilityStatus.NOT_SUPPORTED }
        val hasInsufficientRam = !postMemAssessment.hasSufficientMemory || updatedStages.any { it.status == CompatibilityStatus.INSUFFICIENT_RAM }
        val hasWarning = updatedStages.any { it.status == CompatibilityStatus.WARNING }

        val overall = when {
            hasInsufficientRam -> CompatibilityStatus.INSUFFICIENT_RAM
            hasUnsupported -> CompatibilityStatus.NOT_SUPPORTED
            hasFailure -> CompatibilityStatus.FAILED
            hasWarning -> CompatibilityStatus.WARNING
            else -> CompatibilityStatus.PASS
        }

        val readiness = when (overall) {
            CompatibilityStatus.PASS, CompatibilityStatus.READY_TO_RUN ->
                "PASS / READY_TO_RUN via ${epAssessment.selectedProvider} (${baseReport.resolvedResolution})."
            CompatibilityStatus.INSUFFICIENT_RAM -> postMemAssessment.summaryMessage
            CompatibilityStatus.NOT_SUPPORTED -> baseReport.operatorAssessment.notes
            CompatibilityStatus.FAILED ->
                probeOutcome.dummyDetail.ifBlank { probeOutcome.initDetail }
            CompatibilityStatus.WARNING ->
                "WARNING: ${probeOutcome.outputDetail}"
            else -> baseReport.readinessSummary
        }

        return baseReport.copy(
            outputSpecs = mergedOutputs,
            memoryAssessment = postMemAssessment,
            executionProviderAssessment = epAssessment,
            stageResults = updatedStages,
            initStatus = probeOutcome.initStatus,
            initDetail = probeOutcome.initDetail,
            dummyTestStatus = probeOutcome.dummyStatus,
            dummyTestDetail = probeOutcome.dummyDetail,
            outputValidationStatus = probeOutcome.outputStatus,
            outputValidationDetail = probeOutcome.outputDetail,
            lastStageTimings = stageTimings,
            overallStatus = overall,
            readinessSummary = readiness,
            isFullPreRunVerified = true,
            validatedAtEpochMs = System.currentTimeMillis()
        )
    }

    fun chooseRecommendedOptLevel(
        footprintBytes: Long,
        isLowMemory: Boolean
    ): OrtSession.SessionOptions.OptLevel {
        return when {
            footprintBytes >= 768L * 1024L * 1024L -> OrtSession.SessionOptions.OptLevel.NO_OPT
            isLowMemory -> OrtSession.SessionOptions.OptLevel.BASIC_OPT
            footprintBytes >= 256L * 1024L * 1024L -> OrtSession.SessionOptions.OptLevel.BASIC_OPT
            else -> OrtSession.SessionOptions.OptLevel.ALL_OPT
        }
    }

    private fun safeQueryProviders(): Set<OrtProvider> {
        return try {
            ai.onnxruntime.OrtEnvironment.getAvailableProviders()
        } catch (_: Throwable) {
            EnumSet.of(OrtProvider.CPU)
        }
    }
}
