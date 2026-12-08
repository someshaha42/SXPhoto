package com.example.bgremove

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.NNAPIFlags
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

enum class ExecutionBackend(val label: String) {
    CPU("CPU"),
    XNNPACK("XNNPACK"),
    NNAPI("NNAPI")
}

data class DeviceMemoryAssessment(
    val availableBytes: Long,
    val totalBytes: Long,
    val isLowMemory: Boolean,
    val jvmFreeHeapBytes: Long
)

data class BgRemovalExecutionResult(
    val matte: MattePrediction,
    val qualityScore: Float,
    val coldLoadMs: Long,
    val resolvedDynamicDims: Pair<Int, Int>? = null,
    val metrics: BgInferenceMetrics? = null
)

class OnnxBackgroundRemover(private val context: Context) : BackgroundRemover {

    private val sessionMutex = Mutex()

    @Volatile
    private var cachedModelKey: String? = null

    @Volatile
    private var cachedSession: OrtSession? = null

    @Volatile
    private var cachedBackend: ExecutionBackend = ExecutionBackend.CPU

    @Volatile
    private var activeRunOptions: OrtSession.RunOptions? = null

    @Volatile
    var lastMetrics: BgInferenceMetrics? = null
        private set

    private val _compatibilityReports = MutableStateFlow<Map<String, OnnxCompatibilityReport>>(emptyMap())
    val compatibilityReports: StateFlow<Map<String, OnnxCompatibilityReport>> = _compatibilityReports.asStateFlow()

    private val verifiedReportCache = ConcurrentHashMap<String, OnnxCompatibilityReport>()
    private val backendTimings = ConcurrentHashMap<String, ConcurrentHashMap<ExecutionBackend, Long>>()
    private val incompatibleBackends = ConcurrentHashMap<String, MutableSet<ExecutionBackend>>()

    fun isSessionCached(model: OnnxModelMetadata): Boolean {
        val file = File(model.filePath)
        if (!file.exists()) return false
        val key = sessionCacheKey(file, cachedBackend)
        return cachedSession != null && cachedModelKey == key
    }

    fun getCompatibilityReport(model: OnnxModelMetadata): OnnxCompatibilityReport {
        _compatibilityReports.value[model.id]?.let { existing ->
            val currentSig = OnnxCompatibilityEngine.buildVerificationSignature(model)
            if (existing.verificationSignature == currentSig) {
                return existing
            }
        }
        return evaluateStaticCompatibility(model)
    }

    fun evaluateStaticCompatibility(
        model: OnnxModelMetadata,
        sourceWidth: Int = 1024,
        sourceHeight: Int = 1024
    ): OnnxCompatibilityReport {
        val sig = OnnxCompatibilityEngine.buildVerificationSignature(model)
        val benchKey = modelBenchKey(model)
        val report = OnnxCompatibilityEngine.evaluateStaticStages(
            context = context,
            model = model,
            availableProviders = safeAvailableProviders(),
            incompatibleBackends = incompatibleBackends[benchKey]?.toSet().orEmpty(),
            cachedLatencies = backendTimings[benchKey]?.toMap().orEmpty(),
            sourceW = sourceWidth,
            sourceH = sourceHeight
        )
        val cachedVerified = verifiedReportCache[sig]
        val finalReport = if (cachedVerified != null && cachedVerified.verificationSignature == sig) {
            cachedVerified.copy(
                memoryAssessment = report.memoryAssessment,
                lastStageTimings = cachedVerified.lastStageTimings ?: report.lastStageTimings
            )
        } else {
            report
        }
        publishReport(finalReport)
        return finalReport
    }

    fun removeReportForModel(modelId: String) {
        val updated = _compatibilityReports.value.toMutableMap()
        updated.remove(modelId)
        _compatibilityReports.value = updated
        verifiedReportCache.entries.removeIf { it.value.modelId == modelId }
    }

    suspend fun runFullPreExecutionCheck(
        model: OnnxModelMetadata,
        sourceWidth: Int = 1024,
        sourceHeight: Int = 1024
    ): OnnxCompatibilityReport = sessionMutex.withLock {
        withContext(Dispatchers.Default) {
            coroutineContext.ensureActive()
            runPreExecutionValidationLocked(
                scope = this,
                model = model,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                forceReprobe = true
            ).first
        }
    }

    suspend fun preloadDirectSession(model: OnnxModelMetadata): Long = sessionMutex.withLock {
        withContext(Dispatchers.Default) {
            coroutineContext.ensureActive()
            val modelFile = File(model.filePath)
            if (!modelFile.exists() || !modelFile.isFile || !modelFile.canRead()) {
                error("Not available in device")
            }
            val staticReport = evaluateStaticCompatibility(model)
            if (!staticReport.memoryAssessment.hasSufficientMemory) {
                error(staticReport.memoryAssessment.summaryMessage)
            }
            if (staticReport.overallStatus == CompatibilityStatus.FAILED ||
                staticReport.overallStatus == CompatibilityStatus.NOT_SUPPORTED
            ) {
                error(staticReport.readinessSummary)
            }
            val footprintBytes = maxOf(
                model.totalSizeBytes,
                modelFile.length() + DynamicOnnxEngine.computeExternalDataSizeBytes(modelFile)
            )
            val env = try {
                OrtEnvironment.getEnvironment()
            } catch (_: LinkageError) {
                return@withContext 0L
            }
            val mem = assessDeviceMemory()
            val (_, coldLoadMs) = getOrCreateSessionForBackend(
                env = env,
                modelFile = modelFile,
                model = model,
                backend = ExecutionBackend.CPU,
                footprintBytes = footprintBytes,
                mem = mem
            )
            coldLoadMs
        }
    }

    fun getCachedBestProvider(model: OnnxModelMetadata): String? {
        val timings = backendTimings[modelBenchKey(model)] ?: return null
        return timings.minByOrNull { it.value }?.key?.label
    }

    fun requestActiveTermination() {
        runCatching { activeRunOptions?.setTerminate(true) }
    }

    fun clearSessionAndBuffers() {
        requestActiveTermination()
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModelKey = null
        DynamicOnnxEngine.clearReusableBuffers()
    }

    internal fun assessDeviceMemory(): DeviceMemoryAssessment {
        val snap = OnnxMemoryAndMonitor.captureDeviceMemory(context)
        return DeviceMemoryAssessment(
            availableBytes = snap.availableSystemRamBytes,
            totalBytes = snap.totalSystemRamBytes,
            isLowMemory = snap.isLowMemory,
            jvmFreeHeapBytes = snap.appFreeHeapBytes
        )
    }

    internal fun estimateRequiredRuntimeMemoryBytes(
        footprintBytes: Long,
        optLevel: OrtSession.SessionOptions.OptLevel
    ): Long {
        val safeFootprint = footprintBytes.coerceAtLeast(1024L * 1024L)
        val multiplier = when (optLevel) {
            OrtSession.SessionOptions.OptLevel.NO_OPT -> 1.25
            OrtSession.SessionOptions.OptLevel.BASIC_OPT -> 1.50
            else -> 1.75
        }
        val workspaceBytes = when (optLevel) {
            OrtSession.SessionOptions.OptLevel.NO_OPT -> 32L * 1024L * 1024L
            OrtSession.SessionOptions.OptLevel.BASIC_OPT -> 48L * 1024L * 1024L
            else -> 64L * 1024L * 1024L
        }
        return (safeFootprint * multiplier).toLong() + workspaceBytes
    }

    internal fun selectCandidateBackends(
        model: OnnxModelMetadata,
        footprintBytes: Long,
        operatorTypes: Set<String>,
        opsetVersion: Int,
        availableProviders: Set<OrtProvider>,
        mem: DeviceMemoryAssessment
    ): List<ExecutionBackend> {
        val benchKey = modelBenchKey(model)
        val blocked = incompatibleBackends[benchKey]?.toSet().orEmpty()
        val adapter = OnnxModelAdapterRegistry.resolveAdapter(model)
        val snap = OnnxMemoryAndMonitor.captureDeviceMemory(context)
        val memEval = OnnxMemoryAndMonitor.assessModelMemoryCompatibility(
            snapshot = snap,
            model = model,
            adapter = adapter,
            targetW = model.inputWidth.takeIf { it > 0 } ?: adapter.defaultWidth,
            targetH = model.inputHeight.takeIf { it > 0 } ?: adapter.defaultHeight,
            optLevel = OnnxCompatibilityEngine.chooseRecommendedOptLevel(footprintBytes, mem.isLowMemory)
        )
        val enrichedModel = if (model.operatorTypes.isEmpty() && operatorTypes.isNotEmpty()) {
            model.copy(operatorTypes = operatorTypes.toList(), opsetVersion = opsetVersion)
        } else {
            model
        }
        val opEval = OnnxModelAdapterRegistry.analyzeOperators(enrichedModel)
        val epEval = OnnxModelAdapterRegistry.evaluateExecutionProviders(
            model = enrichedModel,
            opAssessment = opEval,
            mem = memEval,
            availableProviders = availableProviders,
            incompatibleForModel = blocked,
            cachedLatencies = backendTimings[benchKey]?.toMap().orEmpty()
        )
        val mapped = epEval.evaluatedProviders.mapNotNull { label ->
            ExecutionBackend.entries.firstOrNull { it.label == label }
        }.distinct()
        return if (mapped.isNotEmpty()) mapped else listOf(ExecutionBackend.CPU)
    }

    private suspend fun runPreExecutionValidationLocked(
        scope: CoroutineScope,
        model: OnnxModelMetadata,
        sourceWidth: Int,
        sourceHeight: Int,
        forceReprobe: Boolean
    ): Pair<OnnxCompatibilityReport, ExecutionBackend> {
        val sig = OnnxCompatibilityEngine.buildVerificationSignature(model)
        val benchKey = modelBenchKey(model)
        val staticReport = OnnxCompatibilityEngine.evaluateStaticStages(
            context = context,
            model = model,
            availableProviders = safeAvailableProviders(),
            incompatibleBackends = incompatibleBackends[benchKey]?.toSet().orEmpty(),
            cachedLatencies = backendTimings[benchKey]?.toMap().orEmpty(),
            sourceW = sourceWidth,
            sourceH = sourceHeight
        )
        if (staticReport.overallStatus.isBlocking) {
            publishReport(staticReport)
            return staticReport to ExecutionBackend.CPU
        }

        if (!forceReprobe) {
            val cached = verifiedReportCache[sig]
            if (cached != null && cached.isFullPreRunVerified && !cached.overallStatus.isBlocking) {
                val chosenBackend = ExecutionBackend.entries
                    .firstOrNull { it.label == cached.executionProviderAssessment.selectedProvider }
                    ?: ExecutionBackend.CPU
                return cached to chosenBackend
            }
        }

        val env = try {
            OrtEnvironment.getEnvironment()
        } catch (_: LinkageError) {
            // Host JVM unit tests without native ORT binary return static readiness safely
            publishReport(staticReport)
            return staticReport to ExecutionBackend.CPU
        }

        val modelFile = File(model.filePath)
        val footprintBytes = maxOf(
            model.totalSizeBytes,
            modelFile.length() + DynamicOnnxEngine.computeExternalDataSizeBytes(modelFile)
        )
        val adapter = OnnxModelAdapterRegistry.resolveAdapter(model)
        val targetW = model.inputWidth.takeIf { it > 0 } ?: adapter.defaultWidth
        val targetH = model.inputHeight.takeIf { it > 0 } ?: adapter.defaultHeight
        val timeouts = OnnxMemoryAndMonitor.computeAdaptiveTimeoutsMs(model, adapter, targetW, targetH)

        val candidates = selectCandidateBackends(
            model = model,
            footprintBytes = footprintBytes,
            operatorTypes = model.operatorTypes.toSet(),
            opsetVersion = model.opsetVersion,
            availableProviders = safeAvailableProviders(),
            mem = assessDeviceMemory()
        )

        var chosenBackend: ExecutionBackend? = null
        var bestLatencyMs = Long.MAX_VALUE
        var bestProbeOutcome: OnnxSpatialAndIoProcessor.DummyProbeOutcome? = null
        var lastInitFailure: OnnxSpatialAndIoProcessor.DummyProbeOutcome? = null

        val probeCandidates = if (forceReprobe || backendTimings[benchKey].isNullOrEmpty()) {
            candidates
        } else {
            listOf(candidates.first())
        }

        for (candidate in probeCandidates) {
            coroutineContext.ensureActive()
            val abortReason = AtomicReference<String?>(null)
            val runOptions = OrtSession.RunOptions()
            val runOptionsLock = Any()
            var runOptionsClosed = false
            activeRunOptions = runOptions
            val watchdog = OnnxMemoryAndMonitor.startRuntimeWatchdog(
                scope = scope,
                context = context,
                phaseLabel = "Pre-Run Probe (${candidate.label})",
                timeoutMs = timeouts.initTimeoutMs + timeouts.dummyCheckTimeoutMs
            ) { reason ->
                abortReason.compareAndSet(null, reason)
                synchronized(runOptionsLock) {
                    if (!runOptionsClosed) runCatching { runOptions.setTerminate(true) }
                }
            }
            val cancelReg = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    synchronized(runOptionsLock) {
                        if (!runOptionsClosed) runCatching { runOptions.setTerminate(true) }
                    }
                }
            }

            try {
                val (session, _) = getOrCreateSessionForBackend(
                    env = env,
                    modelFile = modelFile,
                    model = model,
                    backend = candidate,
                    footprintBytes = footprintBytes,
                    mem = assessDeviceMemory()
                )
                val probe = OnnxSpatialAndIoProcessor.runControlledDummyInferenceTest(
                    env = env,
                    session = session,
                    model = model,
                    targetW = targetW,
                    targetH = targetH,
                    runOptions = runOptions
                )
                abortReason.get()?.let { msg ->
                    throw IllegalStateException(msg)
                }

                if (probe.dummyStatus != CompatibilityStatus.FAILED) {
                    val map = backendTimings.getOrPut(benchKey) { ConcurrentHashMap() }
                    map[candidate] = probe.dummyElapsedMs
                    if (probe.dummyElapsedMs < bestLatencyMs) {
                        bestLatencyMs = probe.dummyElapsedMs
                        chosenBackend = candidate
                        bestProbeOutcome = probe
                    }
                } else {
                    if (candidate != ExecutionBackend.CPU) {
                        incompatibleBackends
                            .getOrPut(benchKey) { java.util.Collections.synchronizedSet(mutableSetOf()) }
                            .add(candidate)
                        clearSessionAndBuffers()
                    }
                    lastInitFailure = probe
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val reason = abortReason.get() ?: (t.message ?: "Initialization failed on ${candidate.label}.")
                if (candidate != ExecutionBackend.CPU) {
                    incompatibleBackends
                        .getOrPut(benchKey) { java.util.Collections.synchronizedSet(mutableSetOf()) }
                        .add(candidate)
                    clearSessionAndBuffers()
                }
                val isRamFail = reason.contains("INSUFFICIENT_RAM", ignoreCase = true) ||
                    t is OutOfMemoryError || t.cause is OutOfMemoryError
                lastInitFailure = OnnxSpatialAndIoProcessor.DummyProbeOutcome(
                    initStatus = if (isRamFail) CompatibilityStatus.INSUFFICIENT_RAM else CompatibilityStatus.FAILED,
                    initDetail = reason,
                    dummyStatus = if (isRamFail) CompatibilityStatus.INSUFFICIENT_RAM else CompatibilityStatus.FAILED,
                    dummyDetail = "Aborted before execution.",
                    outputStatus = CompatibilityStatus.UNKNOWN,
                    outputDetail = "Not run.",
                    dummyElapsedMs = 0L
                )
                if (isRamFail) {
                    clearSessionAndBuffers()
                    break
                }
            } finally {
                watchdog.cancel()
                cancelReg?.dispose()
                if (activeRunOptions === runOptions) activeRunOptions = null
                synchronized(runOptionsLock) {
                    runOptionsClosed = true
                    runCatching { runOptions.close() }
                }
            }
        }

        // Ensure cachedSession holds the fastest stable backend session
        val winner = chosenBackend ?: ExecutionBackend.CPU
        if (chosenBackend != null && cachedBackend != winner && File(model.filePath).exists()) {
            runCatching {
                getOrCreateSessionForBackend(
                    env = env,
                    modelFile = modelFile,
                    model = model,
                    backend = winner,
                    footprintBytes = footprintBytes,
                    mem = assessDeviceMemory()
                )
            }
        }

        val postSnap = OnnxMemoryAndMonitor.captureDeviceMemory(context)
        val postMem = OnnxMemoryAndMonitor.assessModelMemoryCompatibility(
            snapshot = postSnap,
            model = model,
            adapter = adapter,
            targetW = targetW,
            targetH = targetH,
            optLevel = OnnxCompatibilityEngine.chooseRecommendedOptLevel(footprintBytes, postSnap.isLowMemory)
        )
        val updatedEp = OnnxModelAdapterRegistry.evaluateExecutionProviders(
            model = model,
            opAssessment = staticReport.operatorAssessment,
            mem = postMem,
            availableProviders = safeAvailableProviders(),
            incompatibleForModel = incompatibleBackends[benchKey]?.toSet().orEmpty(),
            cachedLatencies = backendTimings[benchKey]?.toMap().orEmpty()
        )
        val finalProbe = bestProbeOutcome ?: lastInitFailure ?: OnnxSpatialAndIoProcessor.DummyProbeOutcome(
            initStatus = CompatibilityStatus.FAILED,
            initDetail = "Failed to initialize session across providers.",
            dummyStatus = CompatibilityStatus.FAILED,
            dummyDetail = "Dummy check did not succeed.",
            outputStatus = CompatibilityStatus.UNKNOWN,
            outputDetail = "No validated output.",
            dummyElapsedMs = 0L
        )
        val finalized = OnnxCompatibilityEngine.finalizeReportWithActiveStages(
            baseReport = staticReport,
            epAssessment = updatedEp,
            probeOutcome = finalProbe,
            postMemAssessment = postMem
        )
        verifiedReportCache[sig] = finalized
        publishReport(finalized)
        return finalized to winner
    }

    private fun getOrCreateSessionForBackend(
        env: OrtEnvironment,
        modelFile: File,
        model: OnnxModelMetadata,
        backend: ExecutionBackend,
        footprintBytes: Long,
        mem: DeviceMemoryAssessment
    ): Pair<OrtSession, Long> {
        val key = sessionCacheKey(modelFile, backend)
        val existing = cachedSession
        if (cachedModelKey == key && existing != null) {
            return existing to 0L
        }

        // Release any previous session & pooled scratch buffers cleanly BEFORE allocating a new graph
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModelKey = null
        DynamicOnnxEngine.clearReusableBuffers()

        val snap = OnnxMemoryAndMonitor.captureDeviceMemory(context)
        val adapter = OnnxModelAdapterRegistry.resolveAdapter(model)
        val optLevel = OnnxCompatibilityEngine.chooseRecommendedOptLevel(footprintBytes, snap.isLowMemory)
        val memCheck = OnnxMemoryAndMonitor.assessModelMemoryCompatibility(
            snapshot = snap,
            model = model,
            adapter = adapter,
            targetW = model.inputWidth.takeIf { it > 0 } ?: adapter.defaultWidth,
            targetH = model.inputHeight.takeIf { it > 0 } ?: adapter.defaultHeight,
            optLevel = optLevel
        )
        if (!memCheck.hasSufficientMemory) {
            throw IllegalStateException(memCheck.summaryMessage)
        }

        val t0 = System.currentTimeMillis()
        val session = try {
            createMemorySafeSession(env, modelFile, backend, footprintBytes, mem)
        } catch (t: Throwable) {
            runCatching { System.gc() }
            if (t is OutOfMemoryError || t.cause is OutOfMemoryError) {
                throw IllegalStateException(
                    "INSUFFICIENT_RAM (NOT_ENOUGH_RAM): Out of memory loading '${model.displayName}' (${model.formattedSize}).",
                    t
                )
            }
            throw t
        }
        val coldLoadMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        cachedModelKey = key
        cachedSession = session
        cachedBackend = backend
        return session to coldLoadMs
    }

    private fun createMemorySafeSession(
        env: OrtEnvironment,
        modelFile: File,
        backend: ExecutionBackend,
        footprintBytes: Long,
        mem: DeviceMemoryAssessment
    ): OrtSession {
        val isHuge = footprintBytes >= 768L * 1024L * 1024L
        val tightRam = mem.isLowMemory
        val cpuCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val initialOpt = OnnxCompatibilityEngine.chooseRecommendedOptLevel(footprintBytes, tightRam)

        fun openWithOpt(optLevel: OrtSession.SessionOptions.OptLevel, lowMem: Boolean): OrtSession {
            val threadBudget = when {
                isHuge || lowMem -> cpuCount.coerceIn(1, 2)
                cpuCount >= 6 -> 4
                else -> cpuCount.coerceIn(1, 4)
            }
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(optLevel)
                runCatching { setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL) }
                setIntraOpNumThreads(threadBudget)

                if (lowMem || isHuge) {
                    runCatching { setMemoryPatternOptimization(false) }
                    runCatching { setCPUArenaAllocator(false) }
                    runCatching { addConfigEntry("session.disable_prepacking", "1") }
                } else {
                    runCatching { setMemoryPatternOptimization(true) }
                    runCatching { setCPUArenaAllocator(true) }
                }
                runCatching { addConfigEntry("session.set_denormal_as_zero", "1") }

                when (backend) {
                    ExecutionBackend.XNNPACK -> {
                        runCatching { addConfigEntry("session.intra_op.allow_spinning", "0") }
                        addXnnpack(mapOf("intra_op_num_threads" to threadBudget.toString()))
                    }
                    ExecutionBackend.NNAPI -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            addNnapi(EnumSet.of(NNAPIFlags.USE_FP16))
                        } else {
                            addNnapi()
                        }
                    }
                    ExecutionBackend.CPU -> Unit
                }
            }
            return try {
                env.createSession(modelFile.absolutePath, opts)
            } finally {
                runCatching { opts.close() }
            }
        }

        return try {
            openWithOpt(initialOpt, isHuge || tightRam)
        } catch (primary: Throwable) {
            if (primary is OutOfMemoryError || primary.cause is OutOfMemoryError) {
                throw primary
            }
            if (backend != ExecutionBackend.CPU) {
                throw primary
            }
            if (initialOpt == OrtSession.SessionOptions.OptLevel.NO_OPT) {
                throw primary
            }
            openWithOpt(OrtSession.SessionOptions.OptLevel.NO_OPT, lowMem = true)
        }
    }

    suspend fun predictForegroundMatteWithQuality(
        sourceBitmap: Bitmap,
        model: OnnxModelMetadata
    ): Pair<MattePrediction, Float> {
        val res = predictForegroundMatteWithTiming(sourceBitmap, model)
        return res.matte to res.qualityScore
    }

    suspend fun predictForegroundMatteWithTiming(
        sourceBitmap: Bitmap,
        model: OnnxModelMetadata,
        onColdLoadMeasured: ((Long) -> Unit)? = null
    ): BgRemovalExecutionResult = withContext(Dispatchers.Default) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            error("Offline ONNX background removal requires Android 7.0 (API 24) or higher.")
        }
        require(!sourceBitmap.isRecycled && sourceBitmap.width > 0 && sourceBitmap.height > 0) {
            "Source image bitmap is invalid or recycled."
        }
        coroutineContext.ensureActive()

        val tTotal0 = System.currentTimeMillis()
        val snapBefore = OnnxMemoryAndMonitor.captureDeviceMemory(context)
        val (runOutcome, coldLoadMs, activeBackend, epInitMs) = runSinglePassMatte(
            scope = this,
            bitmap = sourceBitmap,
            model = model,
            onColdLoadMeasured = onColdLoadMeasured
        )
        coroutineContext.ensureActive()

        val rawMatte = runOutcome.matte
        val tRefine0 = System.currentTimeMillis()
        val finalMatte = if (rawMatte.width >= 512 && rawMatte.height >= 512) {
            rawMatte
        } else {
            val maxOrigSide = maxOf(sourceBitmap.width, sourceBitmap.height).coerceAtLeast(1)
            val workMax = maxOrigSide.coerceAtMost(512)
            val scaleWork = workMax.toFloat() / maxOrigSide.toFloat()
            val workW = (sourceBitmap.width * scaleWork).toInt().coerceIn(16, 512)
            val workH = (sourceBitmap.height * scaleWork).toInt().coerceIn(16, 512)
            val resampled = MatteCompositor.upsampleAlphaMask(
                alpha = rawMatte.alpha,
                srcW = rawMatte.width,
                srcH = rawMatte.height,
                targetW = workW,
                targetH = workH
            )
            val guidedAlpha = MatteCompositor.refineMatteWithImageGuidance(
                sourceBitmap = sourceBitmap,
                alpha = resampled,
                width = workW,
                height = workH
            )
            MattePrediction(alpha = guidedAlpha, width = workW, height = workH)
        }
        val quality = DynamicOnnxEngine.computeMatteQualityScore(finalMatte.alpha, finalMatte.width, finalMatte.height)
        val refineMs = (System.currentTimeMillis() - tRefine0).coerceAtLeast(1L)
        val totalMs = (System.currentTimeMillis() - tTotal0).coerceAtLeast(1L)
        val snapAfter = OnnxMemoryAndMonitor.captureDeviceMemory(context)

        val metrics = BgInferenceMetrics(
            coldLoadMs = coldLoadMs,
            epInitMs = epInitMs,
            preprocessMs = runOutcome.preprocessMs,
            inferenceMs = runOutcome.inferenceMs,
            postProcessMs = runOutcome.postProcessMs + refineMs,
            totalMs = totalMs,
            peakHeapDeltaBytes = (snapAfter.appUsedHeapBytes - snapBefore.appUsedHeapBytes).coerceAtLeast(0L),
            peakSysMemDeltaBytes = (snapBefore.availableSystemRamBytes - snapAfter.availableSystemRamBytes).coerceAtLeast(0L),
            executionProvider = activeBackend.label,
            usedWidth = runOutcome.usedWidth,
            usedHeight = runOutcome.usedHeight,
            layout = runOutcome.inputLayout,
            dtype = runOutcome.inputDtype,
            qualityScore = quality,
            adaptationStrategy = runOutcome.adaptationStrategy
        )
        lastMetrics = metrics

        // Update compatibility report with latest real execution stage timings
        _compatibilityReports.value[model.id]?.let { existing ->
            publishReport(
                existing.copy(
                    lastStageTimings = StageTimingsSnapshot(
                        modelLoadMs = coldLoadMs,
                        runtimeInitMs = epInitMs,
                        preprocessingMs = runOutcome.preprocessMs,
                        inferenceMs = runOutcome.inferenceMs,
                        postprocessingMs = runOutcome.postProcessMs + refineMs,
                        dummyCheckMs = existing.lastStageTimings?.dummyCheckMs ?: 0L,
                        totalMs = totalMs
                    ),
                    adaptationStrategy = runOutcome.adaptationStrategy,
                    outputSpecs = runOutcome.outputSpecs.ifEmpty { existing.outputSpecs }
                )
            )
        }

        BgRemovalExecutionResult(
            matte = finalMatte,
            qualityScore = quality,
            coldLoadMs = coldLoadMs,
            resolvedDynamicDims = runOutcome.resolvedDynamicDims,
            metrics = metrics
        )
    }

    private data class SinglePassBundle(
        val outcome: DynamicOnnxEngine.SegmentationRunOutcome,
        val coldLoadMs: Long,
        val backend: ExecutionBackend,
        val epInitMs: Long
    )

    private suspend fun runSinglePassMatte(
        scope: CoroutineScope,
        bitmap: Bitmap,
        model: OnnxModelMetadata,
        onColdLoadMeasured: ((Long) -> Unit)? = null
    ): SinglePassBundle = sessionMutex.withLock {
        coroutineContext.ensureActive()

        val modelFile = File(model.filePath)
        val validation = DynamicOnnxEngine.validateModelBeforeSession(modelFile, model)
        if (!validation.isValid) {
            error(validation.errorMessage ?: "Invalid ONNX model '${model.displayName}'.")
        }

        // Pre-run Phase B verification (runs dummy-input test before full inference if not yet verified)
        val (verifiedReport, preferredBackend) = runPreExecutionValidationLocked(
            scope = scope,
            model = model,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            forceReprobe = false
        )
        if (verifiedReport.overallStatus.isBlocking) {
            throw IllegalStateException(verifiedReport.readinessSummary)
        }

        val footprintBytes = maxOf(
            model.totalSizeBytes,
            modelFile.length() + DynamicOnnxEngine.computeExternalDataSizeBytes(modelFile)
        )
        val mem = assessDeviceMemory()
        val availableProviders = safeAvailableProviders()

        val baseCandidates = selectCandidateBackends(
            model = model,
            footprintBytes = footprintBytes,
            operatorTypes = validation.operatorTypes.ifEmpty { model.operatorTypes.toSet() },
            opsetVersion = if (validation.opsetVersion > 0) validation.opsetVersion else model.opsetVersion,
            availableProviders = availableProviders,
            mem = mem
        )
        val candidates = (listOf(preferredBackend) + baseCandidates).distinct()

        val adapter = OnnxModelAdapterRegistry.resolveAdapter(model)
        val targetW = model.inputWidth.takeIf { it > 0 } ?: adapter.defaultWidth
        val targetH = model.inputHeight.takeIf { it > 0 } ?: adapter.defaultHeight
        val timeouts = OnnxMemoryAndMonitor.computeAdaptiveTimeoutsMs(model, adapter, targetW, targetH)

        val env = OrtEnvironment.getEnvironment()
        var lastError: Throwable? = null

        for (backend in candidates) {
            coroutineContext.ensureActive()
            val runOptions = OrtSession.RunOptions()
            val runOptionsLock = Any()
            var runOptionsClosed = false
            val abortReason = AtomicReference<String?>(null)
            activeRunOptions = runOptions

            val watchdog = OnnxMemoryAndMonitor.startRuntimeWatchdog(
                scope = scope,
                context = context,
                phaseLabel = "Inference (${backend.label})",
                timeoutMs = timeouts.inferenceTimeoutMs
            ) { reason ->
                abortReason.compareAndSet(null, reason)
                synchronized(runOptionsLock) {
                    if (!runOptionsClosed) runCatching { runOptions.setTerminate(true) }
                }
            }
            val cancelRegistration = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    synchronized(runOptionsLock) {
                        if (!runOptionsClosed) {
                            runCatching { runOptions.setTerminate(true) }
                        }
                    }
                }
            }
            try {
                val tInit0 = System.currentTimeMillis()
                val (session, coldLoadMs) = getOrCreateSessionForBackend(
                    env = env,
                    modelFile = modelFile,
                    model = model,
                    backend = backend,
                    footprintBytes = footprintBytes,
                    mem = assessDeviceMemory()
                )
                val epInitMs = (System.currentTimeMillis() - tInit0).coerceAtLeast(0L)
                onColdLoadMeasured?.invoke(coldLoadMs)

                val outcome = DynamicOnnxEngine.runSegmentationModelWithRecovery(
                    sourceBitmap = bitmap,
                    env = env,
                    session = session,
                    model = model,
                    runOptions = runOptions,
                    availableMemoryBytes = assessDeviceMemory().availableBytes
                )
                abortReason.get()?.let { msg -> throw IllegalStateException(msg) }

                val map = backendTimings.getOrPut(modelBenchKey(model)) { ConcurrentHashMap() }
                val prev = map[backend]
                map[backend] = if (prev != null && prev > 0L) (prev + outcome.inferenceMs) / 2L else outcome.inferenceMs

                return@withLock SinglePassBundle(
                    outcome = outcome,
                    coldLoadMs = coldLoadMs,
                    backend = backend,
                    epInitMs = epInitMs
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val watchdogMsg = abortReason.get()
                if (watchdogMsg != null) {
                    clearSessionAndBuffers()
                    throw IllegalStateException(watchdogMsg, t)
                }
                lastError = t
                if (t is OutOfMemoryError || t.cause is OutOfMemoryError) {
                    clearSessionAndBuffers()
                    runCatching { System.gc() }
                    throw IllegalStateException(
                        "INSUFFICIENT_RAM (NOT_ENOUGH_RAM): Ran out of memory while running '${model.displayName}' (${model.formattedSize}).",
                        t
                    )
                }
                val isEpFailure = backend != ExecutionBackend.CPU && isExecutionProviderOrSessionFailure(t)
                if (isEpFailure) {
                    incompatibleBackends
                        .getOrPut(modelBenchKey(model)) { java.util.Collections.synchronizedSet(mutableSetOf()) }
                        .add(backend)
                    clearSessionAndBuffers()
                    continue
                }
                throw t
            } finally {
                watchdog.cancel()
                cancelRegistration?.dispose()
                if (activeRunOptions === runOptions) activeRunOptions = null
                synchronized(runOptionsLock) {
                    runOptionsClosed = true
                    runCatching { runOptions.close() }
                }
            }
        }

        val err = lastError ?: IllegalStateException("No compatible execution provider succeeded for '${model.displayName}'.")
        throw IllegalStateException(DynamicOnnxEngine.formatFriendlyOnnxError(err, model), err)
    }

    private fun isExecutionProviderOrSessionFailure(t: Throwable): Boolean {
        if (t is OrtException) return true
        val msg = generateSequence(t) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" ")
            .lowercase()
        return msg.contains("nnapi") ||
            msg.contains("xnnpack") ||
            msg.contains("execution provider") ||
            msg.contains("not_implemented") ||
            msg.contains("fail") ||
            msg.contains("unsupported") ||
            msg.contains("ort_runtime")
    }

    override suspend fun predictForegroundMatte(
        sourceBitmap: Bitmap,
        model: OnnxModelMetadata
    ): MattePrediction = withContext(Dispatchers.Default) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            error("Offline ONNX background removal requires Android 7.0 (API 24) or higher.")
        }
        runSinglePassMatte(this, sourceBitmap, model).outcome.matte
    }

    fun close() {
        clearSessionAndBuffers()
    }

    private fun publishReport(report: OnnxCompatibilityReport) {
        val next = _compatibilityReports.value.toMutableMap()
        next[report.modelId] = report
        _compatibilityReports.value = next
    }

    private fun safeAvailableProviders(): Set<OrtProvider> {
        return try {
            OrtEnvironment.getAvailableProviders()
        } catch (_: Throwable) {
            EnumSet.of(OrtProvider.CPU)
        }
    }

    private fun sessionCacheKey(file: File, backend: ExecutionBackend): String {
        return "file:${file.absolutePath}:${file.lastModified()}:${backend.name}"
    }

    private fun modelBenchKey(model: OnnxModelMetadata): String {
        return "${model.fileName}:${model.totalSizeBytes}"
    }
}
