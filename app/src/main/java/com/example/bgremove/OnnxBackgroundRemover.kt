package com.example.bgremove

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class BgRemovalExecutionResult(
    val matte: MattePrediction,
    val qualityScore: Float,
    val coldLoadMs: Long,
    val resolvedDynamicDims: Pair<Int, Int>? = null
)

class OnnxBackgroundRemover(@Suppress("UNUSED_PARAMETER") private val context: Context) : BackgroundRemover {

    private val sessionMutex = Mutex()
    @Volatile
    private var cachedModelKey: String? = null
    @Volatile
    private var cachedSession: OrtSession? = null

    fun isSessionCached(model: OnnxModelMetadata): Boolean {
        val file = File(model.filePath)
        if (!file.exists()) return false
        val key = "file:${file.absolutePath}:${file.lastModified()}"
        return cachedSession != null && cachedModelKey == key
    }

    private fun getOrCreateSession(env: OrtEnvironment, model: OnnxModelMetadata): Pair<OrtSession, Long> {
        val file = File(model.filePath)
        if (!file.exists()) {
            error("ONNX model file '${model.displayName}' could not be found on device.")
        }
        val key = "file:${file.absolutePath}:${file.lastModified()}"
        val existing = cachedSession
        if (cachedModelKey == key && existing != null) {
            return existing to 0L
        }

        // Release any previous session before allocating a new (potentially multi-GB) session
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModelKey = null

        val t0 = System.currentTimeMillis()
        val session = try {
            createMemorySafeSession(env, file, model)
        } catch (t: Throwable) {
            runCatching { System.gc() }
            if (t is OutOfMemoryError) {
                throw IllegalStateException(
                    "Not enough free RAM on this device to load '${model.displayName}' (${model.formattedSize}).",
                    t
                )
            }
            throw IllegalStateException(
                DynamicOnnxEngine.formatFriendlyOnnxError(t, model),
                t
            )
        }
        val coldLoadMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        cachedModelKey = key
        cachedSession = session
        return session to coldLoadMs
    }

    private fun createMemorySafeSession(
        env: OrtEnvironment,
        modelFile: File,
        model: OnnxModelMetadata
    ): OrtSession {
        val footprintBytes = maxOf(
            model.totalSizeBytes,
            modelFile.length() + DynamicOnnxEngine.computeExternalDataSizeBytes(modelFile)
        )
        val isLarge = footprintBytes >= 128L * 1024L * 1024L
        val isHuge = footprintBytes >= 512L * 1024L * 1024L
        val cpuCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val initialOpt = when {
            isHuge -> OrtSession.SessionOptions.OptLevel.NO_OPT
            isLarge -> OrtSession.SessionOptions.OptLevel.BASIC_OPT
            else -> OrtSession.SessionOptions.OptLevel.ALL_OPT
        }

        fun openWithOpt(optLevel: OrtSession.SessionOptions.OptLevel, lowMem: Boolean): OrtSession {
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(optLevel)
                setIntraOpNumThreads(if (isHuge || lowMem) cpuCount.coerceIn(1, 2) else cpuCount.coerceIn(1, 4))
                if (lowMem) {
                    runCatching { setMemoryPatternOptimization(false) }
                    runCatching { setCPUArenaAllocator(false) }
                    runCatching { addConfigEntry("session.disable_prepacking", "1") }
                    runCatching { addConfigEntry("session.set_denormal_as_zero", "1") }
                }
            }
            return try {
                env.createSession(modelFile.absolutePath, opts)
            } finally {
                runCatching { opts.close() }
            }
        }

        return try {
            openWithOpt(initialOpt, isLarge)
        } catch (primary: Throwable) {
            if (primary is OutOfMemoryError || initialOpt == OrtSession.SessionOptions.OptLevel.NO_OPT) {
                throw primary
            }
            // Retry with NO_OPT & conservative memory flags for graphs whose custom/fused ops fail graph optimization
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
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) {
            error("Offline ONNX background removal requires Android 7.0 (API 24) or higher.")
        }

        val (runOutcome, coldLoadMs) = runSinglePassMatte(sourceBitmap, model, onColdLoadMeasured)
        val rawMatte = runOutcome.matte

        val maxOrigSide = maxOf(sourceBitmap.width, sourceBitmap.height).coerceAtLeast(1)
        val workMax = maxOrigSide.coerceAtMost(768)
        val scaleWork = workMax.toFloat() / maxOrigSide.toFloat()
        val workW = (sourceBitmap.width * scaleWork).toInt().coerceIn(16, 768)
        val workH = (sourceBitmap.height * scaleWork).toInt().coerceIn(16, 768)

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
        BgRemovalExecutionResult(
            matte = finalMatte,
            qualityScore = quality,
            coldLoadMs = coldLoadMs,
            resolvedDynamicDims = runOutcome.resolvedDynamicDims
        )
    }

    private suspend fun runSinglePassMatte(
        bitmap: Bitmap,
        model: OnnxModelMetadata,
        onColdLoadMeasured: ((Long) -> Unit)? = null
    ): Pair<DynamicOnnxEngine.SegmentationRunOutcome, Long> = sessionMutex.withLock {
        val env = OrtEnvironment.getEnvironment()
        val (session, coldLoadMs) = getOrCreateSession(env, model)
        onColdLoadMeasured?.invoke(coldLoadMs)
        try {
            val outcome = DynamicOnnxEngine.runSegmentationModelWithRecovery(bitmap, env, session, model)
            outcome to coldLoadMs
        } catch (t: Throwable) {
            if (t is OutOfMemoryError || t.cause is OutOfMemoryError) {
                cachedSession?.let { runCatching { it.close() } }
                cachedSession = null
                cachedModelKey = null
                runCatching { System.gc() }
                throw IllegalStateException(
                    "Ran out of memory while running '${model.displayName}' (${model.formattedSize}).",
                    t
                )
            }
            throw t
        }
    }

    override suspend fun predictForegroundMatte(
        sourceBitmap: Bitmap,
        model: OnnxModelMetadata
    ): MattePrediction = withContext(Dispatchers.Default) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) {
            error("Offline ONNX background removal requires Android 7.0 (API 24) or higher.")
        }
        runSinglePassMatte(sourceBitmap, model).first.matte
    }

    fun close() {
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModelKey = null
    }
}
