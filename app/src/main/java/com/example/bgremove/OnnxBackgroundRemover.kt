package com.example.bgremove

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.NNAPIFlags
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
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
    var lastMetrics: BgInferenceMetrics? = null
        private set

    // Maps model benchmark key ("fileName:sizeBytes") -> observed inferenceMs per backend
    private val backendTimings = ConcurrentHashMap<String, ConcurrentHashMap<ExecutionBackend, Long>>()
    private val incompatibleBackends = ConcurrentHashMap<String, MutableSet<ExecutionBackend>>()

    fun isSessionCached(model: OnnxModelMetadata): Boolean {
        val file = File(model.filePath)
        if (!file.exists()) return false
        val key = sessionCacheKey(file, cachedBackend)
        return cachedSession != null && cachedModelKey == key
    }

    fun getCachedBestProvider(model: OnnxModelMetadata): String? {
        val timings = backendTimings[modelBenchKey(model)] ?: return null
        return timings.minByOrNull { it.value }?.key?.label
    }

    fun clearSessionAndBuffers() {
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModelKey = null
        DynamicOnnxEngine.clearReusableBuffers()
    }

    internal fun assessDeviceMemory(): DeviceMemoryAssessment {
        val runtime = Runtime.getRuntime()
        val maxHeap = runtime.maxMemory().coerceAtLeast(1L)
        val usedHeap = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)
        val jvmFree = (maxHeap - usedHeap).coerceAtLeast(0L)

        var availBytes = jvmFree * 2L
        var totalBytes = maxHeap * 2L
        var lowMem = false

        val am = runCatching {
            context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        }.getOrNull()
        if (am != null) {
            val info = ActivityManager.MemoryInfo()
            runCatching { am.getMemoryInfo(info) }.onSuccess {
                if (info.availMem > 0L) availBytes = info.availMem
                if (info.totalMem > 0L) totalBytes = info.totalMem
                lowMem = info.lowMemory
            }
        }

        // Supplement with /proc/meminfo MemAvailable on Linux/Android when ActivityManager reports 0
        if (availBytes <= 0L) {
            readProcMemAvailableBytes()?.let { availBytes = it }
        }
        return DeviceMemoryAssessment(
            availableBytes = availBytes.coerceAtLeast(64L * 1024L * 1024L),
            totalBytes = totalBytes.coerceAtLeast(256L * 1024L * 1024L),
            isLowMemory = lowMem,
            jvmFreeHeapBytes = jvmFree
        )
    }

    internal fun estimateRequiredRuntimeMemoryBytes(
        footprintBytes: Long,
        optLevel: OrtSession.SessionOptions.OptLevel
    ): Long {
        val safeFootprint = footprintBytes.coerceAtLeast(1024L * 1024L)
        val multiplier = when (optLevel) {
            OrtSession.SessionOptions.OptLevel.NO_OPT -> 1.30
            OrtSession.SessionOptions.OptLevel.BASIC_OPT -> 1.60
            else -> 1.90
        }
        val workspaceBytes = when (optLevel) {
            OrtSession.SessionOptions.OptLevel.NO_OPT -> 40L * 1024L * 1024L
            OrtSession.SessionOptions.OptLevel.BASIC_OPT -> 56L * 1024L * 1024L
            else -> 72L * 1024L * 1024L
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
        val blocked = incompatibleBackends[benchKey].orEmpty()
        val hasFixedSpatialDims = model.inputWidth > 0 && model.inputHeight > 0
        val hasNnapiUnsupportedOps = operatorTypes.any { op ->
            op in NNAPI_UNFRIENDLY_OPS
        }

        val compatible = mutableListOf<ExecutionBackend>()
        // XNNPACK excels on FP32/INT8 Conv/Resize segmentation graphs when memory isn't tight
        if (OrtProvider.XNNPACK in availableProviders &&
            ExecutionBackend.XNNPACK !in blocked &&
            footprintBytes < 512L * 1024L * 1024L &&
            !model.isFloat16 &&
            !mem.isLowMemory
        ) {
            compatible.add(ExecutionBackend.XNNPACK)
        }

        // NNAPI only on Android 9+, smaller static-shape CNNs without transformer/grid ops, with fallback enabled
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            OrtProvider.NNAPI in availableProviders &&
            ExecutionBackend.NNAPI !in blocked &&
            hasFixedSpatialDims &&
            footprintBytes in 1L..(180L * 1024L * 1024L) &&
            (opsetVersion == 0 || opsetVersion in 9..19) &&
            !hasNnapiUnsupportedOps &&
            !mem.isLowMemory
        ) {
            compatible.add(ExecutionBackend.NNAPI)
        }

        // CPU is always available as universal baseline and safe fallback
        compatible.add(ExecutionBackend.CPU)

        // Respect explicit preference or benchmark winner
        val preferredEnum = ExecutionBackend.entries.firstOrNull {
            it.label.equals(model.preferredProvider, ignoreCase = true)
        }
        if (preferredEnum != null && preferredEnum in compatible) {
            return listOf(preferredEnum) + compatible.filter { it != preferredEnum }
        }

        val timings = backendTimings[benchKey]
        if (timings != null && timings.isNotEmpty()) {
            // If another compatible backend hasn't been benchmarked yet, try it next once if CPU/XNNPACK is slow (>250ms)
            val bestEntry = timings.filterKeys { it in compatible }.minByOrNull { it.value }
            val untried = compatible.firstOrNull { it !in timings.keys && it != ExecutionBackend.NNAPI }
            if (untried != null && bestEntry != null && bestEntry.value > 250L) {
                return listOf(untried, bestEntry.key) + compatible.filter { it != untried && it != bestEntry.key }
            }
            return compatible.sortedBy { timings[it] ?: Long.MAX_VALUE }
        }

        return compatible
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

        // Release any previous session & pooled scratch buffers before allocating a new graph
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModelKey = null
        DynamicOnnxEngine.clearReusableBuffers()

        val postClearMem = if (mem.isLowMemory) assessDeviceMemory() else mem
        val optLevel = chooseOptLevel(footprintBytes, postClearMem)
        val estimatedReq = estimateRequiredRuntimeMemoryBytes(footprintBytes, optLevel)
        if (footprintBytes >= 96L * 1024L * 1024L && postClearMem.availableBytes < estimatedReq) {
            // Try with NO_OPT & strict low-memory streaming first before rejecting
            val minReq = estimateRequiredRuntimeMemoryBytes(footprintBytes, OrtSession.SessionOptions.OptLevel.NO_OPT)
            if (postClearMem.availableBytes < (minReq * 0.80).toLong()) {
                val availMb = (postClearMem.availableBytes / (1024L * 1024L)).coerceAtLeast(1L)
                val reqMb = (minReq / (1024L * 1024L)).coerceAtLeast(1L)
                throw IllegalStateException(
                    "Not enough free RAM on this device to load '${model.displayName}' (${model.formattedSize}): ${availMb} MB free, ~${reqMb} MB required."
                )
            }
        }

        val t0 = System.currentTimeMillis()
        val session = try {
            createMemorySafeSession(env, modelFile, backend, footprintBytes, postClearMem)
        } catch (t: Throwable) {
            runCatching { System.gc() }
            if (t is OutOfMemoryError || t.cause is OutOfMemoryError) {
                throw IllegalStateException(
                    "Not enough free RAM on this device to load '${model.displayName}' (${model.formattedSize}).",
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

    private fun chooseOptLevel(
        footprintBytes: Long,
        mem: DeviceMemoryAssessment
    ): OrtSession.SessionOptions.OptLevel {
        return when {
            footprintBytes >= 512L * 1024L * 1024L -> OrtSession.SessionOptions.OptLevel.NO_OPT
            mem.isLowMemory || mem.availableBytes < 512L * 1024L * 1024L -> OrtSession.SessionOptions.OptLevel.NO_OPT
            footprintBytes >= 128L * 1024L * 1024L -> OrtSession.SessionOptions.OptLevel.BASIC_OPT
            else -> OrtSession.SessionOptions.OptLevel.ALL_OPT
        }
    }

    private fun createMemorySafeSession(
        env: OrtEnvironment,
        modelFile: File,
        backend: ExecutionBackend,
        footprintBytes: Long,
        mem: DeviceMemoryAssessment
    ): OrtSession {
        val isLarge = footprintBytes >= 128L * 1024L * 1024L
        val isHuge = footprintBytes >= 512L * 1024L * 1024L
        val tightRam = mem.isLowMemory || mem.availableBytes < 700L * 1024L * 1024L
        val cpuCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val initialOpt = chooseOptLevel(footprintBytes, mem)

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

                if (lowMem || isLarge) {
                    runCatching { setMemoryPatternOptimization(false) }
                    runCatching { setCPUArenaAllocator(false) }
                    runCatching { addConfigEntry("session.disable_prepacking", "1") }
                } else {
                    runCatching { setMemoryPatternOptimization(true) }
                }
                runCatching { addConfigEntry("session.set_denormal_as_zero", "1") }

                when (backend) {
                    ExecutionBackend.XNNPACK -> {
                        // ORT recommends disabling ORT intra-op spinning when delegating to XNNPACK pthreadpool
                        runCatching { addConfigEntry("session.intra_op.allow_spinning", "0") }
                        addXnnpack(mapOf("intra_op_num_threads" to threadBudget.toString()))
                    }
                    ExecutionBackend.NNAPI -> {
                        // Allow CPU fallback for unsupported ops rather than failing on CPU_DISABLED
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            addNnapi(EnumSet.of(NNAPIFlags.USE_FP16))
                        } else {
                            addNnapi()
                        }
                    }
                    ExecutionBackend.CPU -> {
                        if (lowMem) {
                            runCatching { addConfigEntry("session.intra_op.allow_spinning", "0") }
                        }
                    }
                }
            }
            return try {
                env.createSession(modelFile.absolutePath, opts)
            } finally {
                runCatching { opts.close() }
            }
        }

        return try {
            openWithOpt(initialOpt, isLarge || tightRam)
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
            // Retry CPU with NO_OPT & conservative memory flags for graphs whose custom/fused ops fail graph optimization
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

        val heapBefore = usedHeapBytes()
        val (runOutcome, coldLoadMs, activeBackend) = runSinglePassMatte(sourceBitmap, model, onColdLoadMeasured)
        coroutineContext.ensureActive()

        val rawMatte = runOutcome.matte
        val maxOrigSide = maxOf(sourceBitmap.width, sourceBitmap.height).coerceAtLeast(1)
        val workMax = maxOrigSide.coerceAtMost(768)
        val scaleWork = workMax.toFloat() / maxOrigSide.toFloat()
        val workW = (sourceBitmap.width * scaleWork).toInt().coerceIn(16, 768)
        val workH = (sourceBitmap.height * scaleWork).toInt().coerceIn(16, 768)

        val tRefine0 = System.currentTimeMillis()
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
        val finalMatte = MattePrediction(alpha = guidedAlpha, width = workW, height = workH)
        val quality = DynamicOnnxEngine.computeMatteQualityScore(finalMatte.alpha, finalMatte.width, finalMatte.height)
        val refineMs = (System.currentTimeMillis() - tRefine0).coerceAtLeast(1L)
        val heapAfter = usedHeapBytes()

        val metrics = BgInferenceMetrics(
            coldLoadMs = coldLoadMs,
            inferenceMs = runOutcome.inferenceMs,
            postProcessMs = runOutcome.postProcessMs + refineMs,
            peakHeapDeltaBytes = (heapAfter - heapBefore).coerceAtLeast(0L),
            executionProvider = activeBackend.label,
            usedWidth = runOutcome.usedWidth,
            usedHeight = runOutcome.usedHeight,
            layout = runOutcome.inputLayout,
            dtype = runOutcome.inputDtype,
            qualityScore = quality
        )
        lastMetrics = metrics

        BgRemovalExecutionResult(
            matte = finalMatte,
            qualityScore = quality,
            coldLoadMs = coldLoadMs,
            resolvedDynamicDims = runOutcome.resolvedDynamicDims,
            metrics = metrics
        )
    }

    private suspend fun runSinglePassMatte(
        bitmap: Bitmap,
        model: OnnxModelMetadata,
        onColdLoadMeasured: ((Long) -> Unit)? = null
    ): Triple<DynamicOnnxEngine.SegmentationRunOutcome, Long, ExecutionBackend> = sessionMutex.withLock {
        coroutineContext.ensureActive()

        val modelFile = File(model.filePath)
        val validation = DynamicOnnxEngine.validateModelBeforeSession(modelFile, model)
        if (!validation.isValid) {
            error(validation.errorMessage ?: "Invalid ONNX model '${model.displayName}'.")
        }

        val footprintBytes = maxOf(
            model.totalSizeBytes,
            modelFile.length() + DynamicOnnxEngine.computeExternalDataSizeBytes(modelFile)
        )
        val mem = assessDeviceMemory()
        val availableProviders = runCatching { OrtEnvironment.getAvailableProviders() }
            .getOrElse { EnumSet.of(OrtProvider.CPU) }

        val candidates = selectCandidateBackends(
            model = model,
            footprintBytes = footprintBytes,
            operatorTypes = validation.operatorTypes.ifEmpty { model.operatorTypes.toSet() },
            opsetVersion = if (validation.opsetVersion > 0) validation.opsetVersion else model.opsetVersion,
            availableProviders = availableProviders,
            mem = mem
        )

        val env = OrtEnvironment.getEnvironment()
        var lastError: Throwable? = null

        for (backend in candidates) {
            coroutineContext.ensureActive()
            val runOptions = OrtSession.RunOptions()
            val cancelRegistration = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    runCatching { runOptions.setTerminate(true) }
                }
            }
            try {
                val (session, coldLoadMs) = getOrCreateSessionForBackend(
                    env = env,
                    modelFile = modelFile,
                    model = model,
                    backend = backend,
                    footprintBytes = footprintBytes,
                    mem = assessDeviceMemory()
                )
                onColdLoadMeasured?.invoke(coldLoadMs)

                val outcome = DynamicOnnxEngine.runSegmentationModelWithRecovery(
                    sourceBitmap = bitmap,
                    env = env,
                    session = session,
                    model = model,
                    runOptions = runOptions,
                    availableMemoryBytes = assessDeviceMemory().availableBytes
                )
                // Record inference latency for progressive adaptive provider ranking
                val map = backendTimings.getOrPut(modelBenchKey(model)) { ConcurrentHashMap() }
                val prev = map[backend]
                map[backend] = if (prev != null && prev > 0L) (prev + outcome.inferenceMs) / 2L else outcome.inferenceMs

                return@withLock Triple(outcome, coldLoadMs, backend)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                if (t is OutOfMemoryError || t.cause is OutOfMemoryError) {
                    clearSessionAndBuffers()
                    runCatching { System.gc() }
                    throw IllegalStateException(
                        "Ran out of memory while running '${model.displayName}' (${model.formattedSize}).",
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
                cancelRegistration?.dispose()
                runCatching { runOptions.close() }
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
        runSinglePassMatte(sourceBitmap, model).first.matte
    }

    fun close() {
        clearSessionAndBuffers()
    }

    private fun sessionCacheKey(file: File, backend: ExecutionBackend): String {
        return "file:${file.absolutePath}:${file.lastModified()}:${backend.name}"
    }

    private fun modelBenchKey(model: OnnxModelMetadata): String {
        return "${model.fileName}:${model.totalSizeBytes}"
    }

    private fun usedHeapBytes(): Long {
        val r = Runtime.getRuntime()
        return (r.totalMemory() - r.freeMemory()).coerceAtLeast(0L)
    }

    private fun readProcMemAvailableBytes(): Long? {
        return runCatching {
            val f = File("/proc/meminfo")
            if (!f.exists() || !f.canRead()) return@runCatching null
            f.useLines { lines ->
                for (line in lines) {
                    if (line.startsWith("MemAvailable:")) {
                        val kb = line.substringAfter(":").trim().substringBefore(" ").toLongOrNull()
                        if (kb != null && kb > 0L) return@useLines kb * 1024L
                    }
                }
                null
            }
        }.getOrNull()
    }

    companion object {
        private val NNAPI_UNFRIENDLY_OPS = setOf(
            "Attention",
            "MultiHeadAttention",
            "LayerNormalization",
            "SimplifiedLayerNormalization",
            "SkipLayerNormalization",
            "GridSample",
            "DeformConv",
            "Einsum",
            "NonZero",
            "Range",
            "Loop"
        )
    }
}

