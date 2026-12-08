package com.example.bgremove

import ai.onnxruntime.OrtProvider
import java.util.Locale

/**
 * Resolves model-specific architecture adapters, preprocessing contracts, operator support,
 * and execution-provider eligibility per imported ONNX model without hardcoding one-size-fits-all rules.
 */
object OnnxModelAdapterRegistry {

    private const val MAX_SUPPORTED_MOBILE_OPSET = 21

    private val CORE_SUPPORTED_OPS = setOf(
        "Abs", "Acos", "Add", "And", "ArgMax", "ArgMin", "Asin", "Atan", "AveragePool",
        "BatchNormalization", "BitShift", "Cast", "Ceil", "Clip", "Concat", "Constant",
        "ConstantOfShape", "Conv", "ConvTranspose", "Cos", "Cosh", "DepthToSpace", "Div",
        "Dropout", "Elu", "Equal", "Erf", "Exp", "Expand", "Flatten", "Floor", "Gather",
        "GatherElements", "GatherND", "Gelu", "Gemm", "GlobalAveragePool", "GlobalMaxPool",
        "Greater", "GreaterOrEqual", "GroupNormalization", "HardSigmoid", "HardSwish",
        "Identity", "InstanceNormalization", "LayerNormalization", "LeakyRelu", "Less",
        "LessOrEqual", "Log", "LogSoftmax", "MatMul", "Max", "MaxPool", "Mean", "Min",
        "Mish", "Mod", "Mul", "Neg", "Not", "OneHot", "Or", "Pad", "Pow", "PRelu",
        "QLinearConv", "QLinearMatMul", "QuantizeLinear", "DequantizeLinear", "Range",
        "Reciprocal", "ReduceL1", "ReduceL2", "ReduceMax", "ReduceMean", "ReduceMin",
        "ReduceProd", "ReduceSum", "Relu", "Reshape", "Resize", "Round", "Scatter",
        "ScatterElements", "ScatterND", "Selu", "Shape", "Sigmoid", "Sign", "Sin",
        "Sinh", "Size", "Slice", "Softmax", "Softplus", "Softsign", "SpaceToDepth",
        "Split", "Sqrt", "Squeeze", "Sub", "Sum", "Tan", "Tanh", "Tile", "Transpose",
        "Trilu", "Unsqueeze", "Where", "Xor", "DynamicQuantizeLinear", "ConvInteger",
        "MatMulInteger", "RMSNormalization", "SimplifiedLayerNormalization",
        "SkipLayerNormalization", "SkipSimplifiedLayerNormalization", "FastGelu",
        "BiasGelu", "Attention", "MultiHeadAttention", "EmbedLayerNormalization"
    )

    private val PARTIAL_OR_EXPENSIVE_OPS = setOf(
        "DeformConv", "GridSample", "Einsum", "NonZero", "Loop", "If", "Scan",
        "NonMaxSuppression", "RoiAlign", "TopK", "Upsample", "Unique", "Compress",
        "CumSum", "Inverse", "Det", "STFT", "Col2Im"
    )

    private val NNAPI_INCOMPATIBLE_OPS = setOf(
        "Attention", "MultiHeadAttention", "LayerNormalization",
        "SimplifiedLayerNormalization", "SkipLayerNormalization",
        "SkipSimplifiedLayerNormalization", "EmbedLayerNormalization",
        "RMSNormalization", "Gelu", "FastGelu", "BiasGelu", "Erf",
        "GridSample", "DeformConv", "Einsum", "NonZero", "Range",
        "Loop", "If", "Scan", "ScatterND", "ScatterElements", "CumSum", "Trilu"
    )

    private val XNNPACK_UNSUPPORTED_CONTROL_OPS = setOf(
        "Loop", "If", "Scan"
    )

    fun resolveAdapter(model: OnnxModelMetadata): ModelAdapterProfile {
        val hint = buildString {
            append(model.fileName.lowercase(Locale.US))
            append(' ')
            append(model.graphName.lowercase(Locale.US))
            append(' ')
            append(model.producerName.lowercase(Locale.US))
            append(' ')
            model.metadataProps.forEach { (k, v) ->
                append(k.lowercase(Locale.US)).append('=').append(v.lowercase(Locale.US)).append(' ')
            }
        }
        val opsLower = model.operatorTypes.map { it.lowercase(Locale.US) }.toSet()
        val hasTransformerOps = opsLower.any {
            it.contains("attention") || it.contains("layernorm") || it == "gelu" || it == "erf"
        }
        val hasExplicitNormMeta = hasEmbeddedNormalizationMetadata(model.metadataProps)
        val hasFixedInput = model.inputWidth > 0 && model.inputHeight > 0
        val missingNotes = mutableListOf<String>()

        val profile = when {
            hint.contains("birefnet") || hint.contains("rmbg-2") || hint.contains("rmbg2") || hint.contains("rmbg_2") -> {
                val isLite = hint.contains("lite") || hint.contains("tiny") || hint.contains("512")
                val fallbackDim = if (isLite) 512 else 1024
                ModelAdapterProfile(
                    adapterId = "birefnet_rmbg2",
                    architectureName = if (hint.contains("rmbg")) "RMBG-2.0 BiRefNet Matting" else "BiRefNet Transformer Matting",
                    preferredSpatialMode = SpatialAdaptationMode.LETTERBOX_PAD,
                    defaultWidth = if (hasFixedInput) model.inputWidth else fallbackDim,
                    defaultHeight = if (hasFixedInput) model.inputHeight else fallbackDim,
                    defaultNormalization = OnnxNormalizationMode.IMAGENET,
                    minDim = 256,
                    maxDim = 1024,
                    multipleOf = 32,
                    isAspectSensitive = true,
                    activationScaleFactor = 2.6f
                )
            }
            hint.contains("isnet") || hint.contains("dis_") || hint.contains("dis-") -> {
                ModelAdapterProfile(
                    adapterId = "isnet_dis",
                    architectureName = "IS-Net / DIS Saliency Segmentation",
                    preferredSpatialMode = SpatialAdaptationMode.LETTERBOX_PAD,
                    defaultWidth = if (hasFixedInput) model.inputWidth else 1024,
                    defaultHeight = if (hasFixedInput) model.inputHeight else 1024,
                    defaultNormalization = OnnxNormalizationMode.HALF_CENTERED,
                    minDim = 320,
                    maxDim = 1024,
                    multipleOf = 32,
                    isAspectSensitive = true,
                    activationScaleFactor = 1.95f
                )
            }
            hint.contains("rmbg-1") || hint.contains("rmbg1") || hint.contains("rmbg_1") -> {
                ModelAdapterProfile(
                    adapterId = "rmbg_v1",
                    architectureName = "RMBG-1.4 Dichotomous Segmentation",
                    preferredSpatialMode = SpatialAdaptationMode.LETTERBOX_PAD,
                    defaultWidth = if (hasFixedInput) model.inputWidth else 1024,
                    defaultHeight = if (hasFixedInput) model.inputHeight else 1024,
                    defaultNormalization = OnnxNormalizationMode.HALF_CENTERED,
                    minDim = 320,
                    maxDim = 1024,
                    multipleOf = 32,
                    isAspectSensitive = true,
                    activationScaleFactor = 1.85f
                )
            }
            hint.contains("ben2") || hint.contains("ben_") || hint.contains("ben-") -> {
                ModelAdapterProfile(
                    adapterId = "ben_matting",
                    architectureName = "BEN2 Background Erase Net",
                    preferredSpatialMode = SpatialAdaptationMode.LETTERBOX_PAD,
                    defaultWidth = if (hasFixedInput) model.inputWidth else 1024,
                    defaultHeight = if (hasFixedInput) model.inputHeight else 1024,
                    defaultNormalization = OnnxNormalizationMode.IMAGENET,
                    minDim = 512,
                    maxDim = 1024,
                    multipleOf = 32,
                    isAspectSensitive = true,
                    activationScaleFactor = 2.2f
                )
            }
            hint.contains("u2net") || hint.contains("silueta") -> {
                ModelAdapterProfile(
                    adapterId = "u2net_silueta",
                    architectureName = "U²-Net / Silueta Nested U-Net",
                    preferredSpatialMode = SpatialAdaptationMode.LETTERBOX_PAD,
                    defaultWidth = if (hasFixedInput) model.inputWidth else 320,
                    defaultHeight = if (hasFixedInput) model.inputHeight else 320,
                    defaultNormalization = OnnxNormalizationMode.IMAGENET,
                    minDim = 256,
                    maxDim = 512,
                    multipleOf = 32,
                    isAspectSensitive = true,
                    activationScaleFactor = 1.45f
                )
            }
            hint.contains("modnet") -> {
                ModelAdapterProfile(
                    adapterId = "modnet",
                    architectureName = "MODNet Portrait Matting",
                    preferredSpatialMode = if (hasFixedInput) SpatialAdaptationMode.LETTERBOX_PAD else SpatialAdaptationMode.DYNAMIC_NATIVE,
                    defaultWidth = if (hasFixedInput) model.inputWidth else 512,
                    defaultHeight = if (hasFixedInput) model.inputHeight else 512,
                    defaultNormalization = OnnxNormalizationMode.MINUS_ONE_TO_ONE,
                    minDim = 256,
                    maxDim = 1024,
                    multipleOf = 32,
                    isAspectSensitive = !hasFixedInput,
                    activationScaleFactor = 1.50f
                )
            }
            hint.contains("rvm") || hint.contains("mobilenetv3") -> {
                ModelAdapterProfile(
                    adapterId = "rvm_matting",
                    architectureName = "RVM MobileNet Matting",
                    preferredSpatialMode = if (hasFixedInput) SpatialAdaptationMode.LETTERBOX_PAD else SpatialAdaptationMode.DYNAMIC_NATIVE,
                    defaultWidth = if (hasFixedInput) model.inputWidth else 512,
                    defaultHeight = if (hasFixedInput) model.inputHeight else 512,
                    defaultNormalization = OnnxNormalizationMode.ZERO_TO_ONE,
                    minDim = 256,
                    maxDim = 1024,
                    multipleOf = 16,
                    isAspectSensitive = false,
                    activationScaleFactor = 1.35f
                )
            }
            hint.contains("mediapipe") || hint.contains("selfie") -> {
                ModelAdapterProfile(
                    adapterId = "mediapipe_selfie",
                    architectureName = "MediaPipe Selfie Segmentation",
                    preferredSpatialMode = if (hasFixedInput && model.inputWidth == model.inputHeight) {
                        SpatialAdaptationMode.LETTERBOX_PAD
                    } else {
                        SpatialAdaptationMode.DIRECT_RESIZE
                    },
                    defaultWidth = if (hasFixedInput) model.inputWidth else 256,
                    defaultHeight = if (hasFixedInput) model.inputHeight else 256,
                    defaultNormalization = OnnxNormalizationMode.ZERO_TO_ONE,
                    minDim = 144,
                    maxDim = 512,
                    multipleOf = 16,
                    isAspectSensitive = true,
                    activationScaleFactor = 1.25f
                )
            }
            hasTransformerOps || hint.contains("swin") || hint.contains("vit") || hint.contains("sam") -> {
                if (!hasExplicitNormMeta && model.normalization == OnnxNormalizationMode.AUTO) {
                    missingNotes.add("Normalization not embedded in ONNX metadata; defaulted to ImageNet.")
                }
                ModelAdapterProfile(
                    adapterId = "generic_transformer_seg",
                    architectureName = "Transformer / Attention Segmentation",
                    preferredSpatialMode = SpatialAdaptationMode.LETTERBOX_PAD,
                    defaultWidth = if (hasFixedInput) model.inputWidth else 1024,
                    defaultHeight = if (hasFixedInput) model.inputHeight else 1024,
                    defaultNormalization = OnnxNormalizationMode.IMAGENET,
                    minDim = 256,
                    maxDim = 1024,
                    multipleOf = 32,
                    isAspectSensitive = true,
                    activationScaleFactor = 2.4f,
                    missingRequirementNotes = missingNotes
                )
            }
            !hasFixedInput -> {
                if (!hasExplicitNormMeta && model.normalization == OnnxNormalizationMode.AUTO) {
                    missingNotes.add("Normalization/color range not embedded in metadata; verify ImageNet vs [0,1] on output.")
                }
                ModelAdapterProfile(
                    adapterId = "generic_dynamic_seg",
                    architectureName = "Dynamic ONNX Segmentation",
                    preferredSpatialMode = SpatialAdaptationMode.DYNAMIC_NATIVE,
                    defaultWidth = 512,
                    defaultHeight = 512,
                    defaultNormalization = OnnxNormalizationMode.IMAGENET,
                    minDim = 256,
                    maxDim = 768,
                    multipleOf = 32,
                    isAspectSensitive = true,
                    activationScaleFactor = 1.65f,
                    missingRequirementNotes = missingNotes
                )
            }
            else -> {
                if (!hasExplicitNormMeta && model.normalization == OnnxNormalizationMode.AUTO) {
                    missingNotes.add("Normalization metadata missing; inferred ImageNet preprocessing.")
                }
                val isSquare = model.inputWidth == model.inputHeight
                ModelAdapterProfile(
                    adapterId = "generic_fixed_seg",
                    architectureName = "Fixed-Shape ONNX Segmentation",
                    preferredSpatialMode = if (isSquare && model.inputWidth >= 288) {
                        SpatialAdaptationMode.LETTERBOX_PAD
                    } else {
                        SpatialAdaptationMode.DIRECT_RESIZE
                    },
                    defaultWidth = model.inputWidth,
                    defaultHeight = model.inputHeight,
                    defaultNormalization = OnnxNormalizationMode.IMAGENET,
                    minDim = minOf(model.inputWidth, model.inputHeight).coerceAtLeast(32),
                    maxDim = maxOf(model.inputWidth, model.inputHeight),
                    multipleOf = 32,
                    isAspectSensitive = isSquare,
                    activationScaleFactor = 1.60f,
                    missingRequirementNotes = missingNotes
                )
            }
        }
        return profile
    }

    fun analyzeOperators(model: OnnxModelMetadata): OperatorCompatibilityAssessment {
        val ops = model.operatorTypes.distinct()
        val opset = model.opsetVersion
        val domains = model.operatorDomains.filter {
            it.isNotBlank() && it != "ai.onnx" && it != "ai.onnx.ml"
        }.distinct()

        val supported = mutableListOf<String>()
        val partial = mutableListOf<String>()
        val unsupported = mutableListOf<String>()

        val customNonOrtDomains = domains.filterNot { d ->
            d == "com.microsoft" || d == "com.microsoft.nchwc" || d == "com.microsoft.dml"
        }

        for (op in ops) {
            when {
                op in CORE_SUPPORTED_OPS -> supported.add(op)
                op in PARTIAL_OR_EXPENSIVE_OPS -> partial.add(op)
                else -> {
                    if (customNonOrtDomains.isNotEmpty() || op.startsWith("TRT", ignoreCase = true) ||
                        op.contains("Plugin", ignoreCase = true) || op.contains("Custom", ignoreCase = true)
                    ) {
                        unsupported.add(op)
                    } else {
                        partial.add(op)
                    }
                }
            }
        }

        val status = when {
            unsupported.isNotEmpty() || customNonOrtDomains.isNotEmpty() -> CompatibilityStatus.NOT_SUPPORTED
            opset > MAX_SUPPORTED_MOBILE_OPSET -> CompatibilityStatus.WARNING
            partial.isNotEmpty() || ops.isEmpty() || opset <= 0 -> {
                if (ops.isEmpty() && opset <= 0) CompatibilityStatus.UNKNOWN else CompatibilityStatus.WARNING
            }
            else -> CompatibilityStatus.PASS
        }

        val notes = buildString {
            when {
                unsupported.isNotEmpty() ->
                    append("Unsupported operator(s): ${unsupported.take(5).joinToString(", ")}.")
                customNonOrtDomains.isNotEmpty() ->
                    append("Unsupported external op domain(s): ${customNonOrtDomains.joinToString(", ")}.")
                opset > MAX_SUPPORTED_MOBILE_OPSET ->
                    append("Opset $opset exceeds standard mobile opset $MAX_SUPPORTED_MOBILE_OPSET; verifying via session init.")
                partial.isNotEmpty() ->
                    append("Conditional op(s) (${partial.take(4).joinToString(", ")}) supported on CPU; HW delegates avoided.")
                ops.isEmpty() ->
                    append("Operator list unavailable in header; will verify during runtime init.")
                else ->
                    append("All ${supported.size} detected operators (opset $opset) supported cleanly on ORT mobile.")
            }
        }

        return OperatorCompatibilityAssessment(
            opsetVersion = opset,
            irVersion = model.irVersion,
            totalOperators = ops.size,
            supportedOperators = supported,
            partialOperators = partial,
            unsupportedOperators = unsupported,
            customDomains = domains,
            status = status,
            notes = notes
        )
    }

    fun evaluateExecutionProviders(
        model: OnnxModelMetadata,
        opAssessment: OperatorCompatibilityAssessment,
        mem: MemoryCompatibilityAssessment,
        availableProviders: Set<OrtProvider>,
        incompatibleForModel: Set<ExecutionBackend>,
        cachedLatencies: Map<ExecutionBackend, Long>
    ): ExecutionProviderAssessment {
        val statuses = LinkedHashMap<String, String>()
        val hasDynamicSpatial = model.inputWidth <= 0 || model.inputHeight <= 0 ||
            model.inputSpecs.any { it.isDynamic }
        val opsSet = model.operatorTypes.toSet()

        // 1. CPU (always baseline)
        statuses[ExecutionBackend.CPU.label] = if (opAssessment.status == CompatibilityStatus.NOT_SUPPORTED) {
            "BLOCKED (${opAssessment.unsupportedOperators.firstOrNull() ?: "unsupported op"})"
        } else {
            cachedLatencies[ExecutionBackend.CPU]?.let { "STABLE (${it} ms)" } ?: "ELIGIBLE (Default)"
        }

        // 2. XNNPACK evaluation
        val hasXnnpackRuntime = availableProviders.contains(OrtProvider.XNNPACK)
        val xnnIncompatibleOp = opsSet.firstOrNull { it in XNNPACK_UNSUPPORTED_CONTROL_OPS }
        val xnnBlockedByCache = ExecutionBackend.XNNPACK in incompatibleForModel
        val xnnDtypeOk = !model.isFloat16 // ORT XNNPACK optimizes FP32/INT8 Conv graphs cleanly
        val (xnnEligible, xnnReason) = when {
            xnnBlockedByCache -> false to "Failed prior probe on this model"
            !hasXnnpackRuntime -> false to "XNNPACK provider unavailable on build"
            opAssessment.status == CompatibilityStatus.NOT_SUPPORTED -> false to "Blocked by unsupported ops"
            xnnIncompatibleOp != null -> false to "Control-flow op '$xnnIncompatibleOp' incompatible"
            !xnnDtypeOk -> false to "FP16 input uses CPU native kernels safely"
            model.totalSizeBytes >= 600L * 1024L * 1024L -> false to "Skipped on >600 MB model to preserve RAM"
            else -> true to (cachedLatencies[ExecutionBackend.XNNPACK]?.let { "PROBED (${it} ms)" } ?: "ELIGIBLE (FP32 SIMD)")
        }
        statuses[ExecutionBackend.XNNPACK.label] = xnnReason

        // 3. NNAPI evaluation
        val hasNnapiRuntime = availableProviders.contains(OrtProvider.NNAPI)
        val nnapiBlockedOp = opsSet.firstOrNull { it in NNAPI_INCOMPATIBLE_OPS }
        val nnapiBlockedByCache = ExecutionBackend.NNAPI in incompatibleForModel
        val hasNonEmptyOps = opsSet.isNotEmpty()
        val (nnapiEligible, nnapiReason) = when {
            nnapiBlockedByCache -> false to "Failed prior probe on this model"
            !hasNnapiRuntime -> false to "NNAPI unavailable on runtime"
            opAssessment.status == CompatibilityStatus.NOT_SUPPORTED -> false to "Blocked by unsupported ops"
            !hasNonEmptyOps -> false to "Unknown op graph; NNAPI skipped for stability"
            hasDynamicSpatial -> false to "Dynamic tensor shapes unsafe on NNAPI"
            opAssessment.opsetVersion !in 7..19 -> false to "Opset ${opAssessment.opsetVersion} outside stable NNAPI range (7..19)"
            nnapiBlockedOp != null -> false to "Op '$nnapiBlockedOp' unsupported/unstable on NNAPI"
            mem.isLowMemory || model.totalSizeBytes >= 400L * 1024L * 1024L ->
                false to "Weight size/RAM pressure favors CPU arena allocator"
            else -> true to (cachedLatencies[ExecutionBackend.NNAPI]?.let { "PROBED (${it} ms)" } ?: "ELIGIBLE (Static Conv)")
        }
        statuses[ExecutionBackend.NNAPI.label] = nnapiReason

        // Rank candidates: if probe latencies recorded, pick fastest observed stable provider; else order safe probe candidates
        val eligible = mutableListOf<ExecutionBackend>()
        if (ExecutionBackend.CPU !in incompatibleForModel) eligible.add(ExecutionBackend.CPU)
        if (xnnEligible) eligible.add(ExecutionBackend.XNNPACK)
        if (nnapiEligible) eligible.add(ExecutionBackend.NNAPI)
        if (eligible.isEmpty()) eligible.add(ExecutionBackend.CPU)

        val orderedNames = if (cachedLatencies.isNotEmpty()) {
            eligible.sortedBy { b -> cachedLatencies[b] ?: Long.MAX_VALUE }.map { it.label }
        } else {
            eligible.map { it.label }
        }

        val selected = when {
            model.preferredProvider.isNotBlank() &&
                model.preferredProvider != "AUTO" &&
                orderedNames.contains(model.preferredProvider) -> model.preferredProvider
            cachedLatencies.isNotEmpty() -> orderedNames.first()
            else -> ExecutionBackend.CPU.label
        }

        val status = when {
            opAssessment.status == CompatibilityStatus.NOT_SUPPORTED -> CompatibilityStatus.NOT_SUPPORTED
            !mem.hasSufficientMemory -> CompatibilityStatus.INSUFFICIENT_RAM
            else -> CompatibilityStatus.PASS
        }

        return ExecutionProviderAssessment(
            selectedProvider = selected,
            evaluatedProviders = orderedNames,
            providerStatuses = statuses,
            nnapiEligible = nnapiEligible,
            nnapiReason = nnapiReason,
            xnnpackEligible = xnnEligible,
            xnnpackReason = xnnReason,
            probedLatencyMsByProvider = cachedLatencies.mapKeys { it.key.label },
            status = status
        )
    }

    private fun hasEmbeddedNormalizationMetadata(meta: Map<String, String>): Boolean {
        if (meta.isEmpty()) return false
        return meta.keys.any { k ->
            val lk = k.lowercase(Locale.US)
            lk.contains("mean") || lk.contains("std") || lk.contains("norm") || lk.contains("scale")
        }
    }
}
