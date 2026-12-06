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

class OnnxBackgroundRemover(@Suppress("UNUSED_PARAMETER") private val context: Context) : BackgroundRemover {

    private val sessionMutex = Mutex()
    private var cachedModelKey: String? = null
    private var cachedSession: OrtSession? = null

    private fun getOrCreateSession(env: OrtEnvironment, model: OnnxModelMetadata): OrtSession {
        val file = File(model.filePath)
        if (!file.exists()) {
            error("ONNX model file '${model.displayName}' could not be found on device.")
        }
        val key = "file:${file.absolutePath}:${file.lastModified()}"
        val existing = cachedSession
        if (cachedModelKey == key && existing != null) {
            return existing
        }

        // Release any previous session before allocating a new (potentially multi-GB) session
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModelKey = null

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
                t.message ?: "Failed to load ONNX model '${model.displayName}'.",
                t
            )
        }
        cachedModelKey = key
        cachedSession = session
        return session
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

        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(
                when {
                    isHuge -> OrtSession.SessionOptions.OptLevel.NO_OPT
                    isLarge -> OrtSession.SessionOptions.OptLevel.BASIC_OPT
                    else -> OrtSession.SessionOptions.OptLevel.ALL_OPT
                }
            )
            setIntraOpNumThreads(if (isHuge) cpuCount.coerceIn(1, 2) else cpuCount.coerceIn(1, 4))
            if (isLarge) {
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

    suspend fun predictForegroundMatteWithQuality(
        sourceBitmap: Bitmap,
        model: OnnxModelMetadata
    ): Pair<MattePrediction, Float> = withContext(Dispatchers.Default) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N) {
            error("Offline ONNX background removal requires Android 7.0 (API 24) or higher.")
        }

        val rawMatte = runSinglePassMatte(sourceBitmap, model)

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
        finalMatte to quality
    }

    private suspend fun runSinglePassMatte(
        bitmap: Bitmap,
        model: OnnxModelMetadata
    ): MattePrediction = sessionMutex.withLock {
        val env = OrtEnvironment.getEnvironment()
        val session = getOrCreateSession(env, model)
        try {
            DynamicOnnxEngine.runSegmentationModel(bitmap, env, session, model).first
        } catch (t: Throwable) {
            if (t is OutOfMemoryError) {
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
        runSinglePassMatte(sourceBitmap, model)
    }

    fun close() {
        cachedSession?.let { runCatching { it.close() } }
        cachedSession = null
        cachedModelKey = null
    }
}
