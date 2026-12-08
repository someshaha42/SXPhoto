package com.example.bgremove

import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Live Android RAM & JVM heap evaluator, pre-execution peak memory estimator, adaptive phase timeout calculator,
 * and continuous execution pressure watchdog. Zero arbitrary fixed RAM caps.
 */
object OnnxMemoryAndMonitor {

    fun captureDeviceMemory(context: Context): DeviceMemorySnapshot {
        val rt = Runtime.getRuntime()
        val maxHeap = rt.maxMemory().coerceAtLeast(1L)
        val totalHeap = rt.totalMemory().coerceAtLeast(1L)
        val freeInTotal = rt.freeMemory().coerceAtLeast(0L)
        val usedHeap = (totalHeap - freeInTotal).coerceAtLeast(0L)
        val freeHeap = (maxHeap - usedHeap).coerceAtLeast(0L)

        var availSys = readProcMemAvailableBytes() ?: (freeHeap * 2L)
        var totalSys = readProcMemTotalBytes() ?: (maxHeap * 2L)
        var isLowMem = false

        val am = runCatching {
            context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        }.getOrNull()
        if (am != null) {
            val info = ActivityManager.MemoryInfo()
            runCatching { am.getMemoryInfo(info) }.onSuccess {
                if (info.availMem > 0L) availSys = info.availMem
                if (info.totalMem > 0L) totalSys = info.totalMem
                isLowMem = info.lowMemory
            }
        }

        val nativeAllocated = runCatching { Debug.getNativeHeapAllocatedSize() }.getOrDefault(0L)
            .coerceAtLeast(0L)

        return DeviceMemorySnapshot(
            totalSystemRamBytes = totalSys.coerceAtLeast(128L * 1024L * 1024L),
            availableSystemRamBytes = availSys.coerceAtLeast(32L * 1024L * 1024L),
            appMaxHeapBytes = maxHeap,
            appUsedHeapBytes = usedHeap,
            appFreeHeapBytes = freeHeap,
            nativeHeapAllocatedBytes = nativeAllocated,
            isLowMemory = isLowMem
        )
    }

    fun assessModelMemoryCompatibility(
        snapshot: DeviceMemorySnapshot,
        model: OnnxModelMetadata,
        adapter: ModelAdapterProfile,
        targetW: Int,
        targetH: Int,
        optLevel: OrtSession.SessionOptions.OptLevel
    ): MemoryCompatibilityAssessment {
        val weightBytes = model.totalSizeBytes.coerceAtLeast(
            File(model.filePath).takeIf { it.exists() }?.length() ?: 1024L * 1024L
        )
        // Session weight loading multiplier (graph constant packing & alignment overhead)
        val loadMultiplier = when (optLevel) {
            OrtSession.SessionOptions.OptLevel.NO_OPT -> 1.18
            OrtSession.SessionOptions.OptLevel.BASIC_OPT -> 1.38
            else -> 1.55
        }
        val modelWorkingBytes = (weightBytes * loadMultiplier).toLong()

        // Intermediate activation tensors estimated dynamically from resolution, dtype, channels, & architecture complexity
        val safeW = targetW.coerceAtLeast(128).toLong()
        val safeH = targetH.coerceAtLeast(128).toLong()
        val elemBytes = if (model.isFloat16) 2L else 4L
        val pixelCount = safeW * safeH
        val baseActivationFootprint = pixelCount * elemBytes * 16L // baseline spatial feature maps
        val scaleByArch = adapter.activationScaleFactor.toDouble()
        val complexityBoost = if (model.operatorTypes.size > 18) 1.30 else 1.0
        val estimatedIntermediateBytes = (baseActivationFootprint * scaleByArch * complexityBoost).toLong()
            .coerceAtLeast(24L * 1024L * 1024L)

        // Pre/postprocessing scratch buffers: RGBA bitmap + normalized float tensor + guided alpha buffers
        val inputTensorBytes = pixelCount * model.channels.coerceIn(1, 4).toLong() * elemBytes
        val prePostBitmapAndMatte = pixelCount * 4L * 3L // bitmap + output alpha + compositing row scratch
        val estimatedPrePostBytes = (inputTensorBytes + prePostBitmapAndMatte).coerceAtLeast(8L * 1024L * 1024L)

        val runtimeOverheadBytes = when (optLevel) {
            OrtSession.SessionOptions.OptLevel.NO_OPT -> 24L * 1024L * 1024L
            OrtSession.SessionOptions.OptLevel.BASIC_OPT -> 36L * 1024L * 1024L
            else -> 48L * 1024L * 1024L
        }

        val estimatedPeakRequired = modelWorkingBytes + estimatedIntermediateBytes + estimatedPrePostBytes + runtimeOverheadBytes

        // Evaluate BOTH system/native memory pressure AND Java heap availability for bitmap/mask buffers
        val sysSafetyMargin = (snapshot.totalSystemRamBytes * 0.08).toLong().coerceIn(48L * 1024L * 1024L, 192L * 1024L * 1024L)
        val usableSysRam = (snapshot.availableSystemRamBytes - sysSafetyMargin).coerceAtLeast(0L)
        val sysSufficient = !snapshot.isLowMemory && usableSysRam >= estimatedPeakRequired
        val minHeapForPrePost = estimatedPrePostBytes + 8L * 1024L * 1024L
        val heapSufficient = snapshot.appFreeHeapBytes >= minHeapForPrePost || snapshot.appFreeHeapBytes >= 48L * 1024L * 1024L

        val sufficient = sysSufficient && heapSufficient
        val reqMb = (estimatedPeakRequired / (1024L * 1024L)).coerceAtLeast(1L)
        val availMb = (snapshot.availableSystemRamBytes / (1024L * 1024L)).coerceAtLeast(0L)

        val status = when {
            !sufficient -> CompatibilityStatus.INSUFFICIENT_RAM
            snapshot.availableSystemRamBytes < (estimatedPeakRequired * 1.25).toLong() -> CompatibilityStatus.WARNING
            else -> CompatibilityStatus.PASS
        }

        val summary = when {
            !heapSufficient ->
                "INSUFFICIENT_RAM (NOT_ENOUGH_RAM): App Java heap free ${(snapshot.appFreeHeapBytes / (1024L * 1024L))} MB < ~${(minHeapForPrePost / (1024L * 1024L))} MB pre/post buffer requirement."
            !sufficient ->
                "INSUFFICIENT_RAM (NOT_ENOUGH_RAM): Estimated ~${reqMb} MB peak required vs ${availMb} MB available RAM" +
                    if (snapshot.isLowMemory) " (system under low-memory pressure)." else "."
            status == CompatibilityStatus.WARNING ->
                "Tight RAM headroom: ~${reqMb} MB estimated vs ${availMb} MB free RAM (low-memory arena flags enabled)."
            else ->
                "Memory OK: ~${reqMb} MB estimated peak vs ${availMb} MB free RAM."
        }

        return MemoryCompatibilityAssessment(
            totalSystemRamBytes = snapshot.totalSystemRamBytes,
            availableSystemRamBytes = snapshot.availableSystemRamBytes,
            appMaxHeapBytes = snapshot.appMaxHeapBytes,
            appUsedHeapBytes = snapshot.appUsedHeapBytes,
            appFreeHeapBytes = snapshot.appFreeHeapBytes,
            nativeHeapAllocatedBytes = snapshot.nativeHeapAllocatedBytes,
            isLowMemory = snapshot.isLowMemory,
            modelWeightBytes = weightBytes,
            estimatedIntermediateBytes = estimatedIntermediateBytes,
            estimatedPrePostBufferBytes = estimatedPrePostBytes,
            estimatedAdditionalOverheadBytes = runtimeOverheadBytes,
            estimatedPeakRequiredBytes = estimatedPeakRequired,
            isEstimated = true,
            hasSufficientMemory = sufficient,
            status = status,
            summaryMessage = summary
        )
    }

    fun computeAdaptiveTimeoutsMs(
        model: OnnxModelMetadata,
        adapter: ModelAdapterProfile,
        targetW: Int,
        targetH: Int
    ): AdaptiveTimeouts {
        val mb = (model.totalSizeBytes / (1024.0 * 1024.0)).coerceAtLeast(1.0)
        val mp = ((targetW.toLong() * targetH.toLong()) / 1_000_000.0).coerceAtLeast(0.1)
        val cores = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        val coreSpeedFactor = 4.0 / cores.coerceAtLeast(2)

        val initTimeoutMs = (25_000L + (mb * 55.0 * coreSpeedFactor).toLong())
            .coerceIn(25_000L, 240_000L)
        val dummyCheckTimeoutMs = (15_000L + (mb * 20.0).toLong())
            .coerceIn(15_000L, 90_000L)
        val inferenceTimeoutMs = (25_000L + (mb * 90.0 * coreSpeedFactor).toLong() +
            (mp * 28_000.0 * adapter.activationScaleFactor * coreSpeedFactor).toLong())
            .coerceIn(30_000L, 360_000L)

        return AdaptiveTimeouts(
            initTimeoutMs = initTimeoutMs,
            dummyCheckTimeoutMs = dummyCheckTimeoutMs,
            inferenceTimeoutMs = inferenceTimeoutMs
        )
    }

    /**
     * Launches a periodic runtime memory & timeout monitor on [scope]. Calls [onAbort] once if
     * device enters critical memory exhaustion or phase exceeds [timeoutMs].
     */
    fun startRuntimeWatchdog(
        scope: CoroutineScope,
        context: Context,
        phaseLabel: String,
        timeoutMs: Long,
        onAbort: (reason: String) -> Unit
    ): Job {
        val startMs = System.currentTimeMillis()
        return scope.launch {
            while (isActive) {
                delay(350L)
                val elapsed = System.currentTimeMillis() - startMs
                if (elapsed >= timeoutMs) {
                    onAbort("Processing timed out ($phaseLabel exceeded ${timeoutMs / 1000}s adaptive limit).")
                    return@launch
                }
                val snap = captureDeviceMemory(context)
                val heapRatio = snap.appUsedHeapBytes.toDouble() / snap.appMaxHeapBytes.toDouble()
                val sysLowThreshold = snap.totalSystemRamBytes / 24L
                if (snap.isLowMemory && snap.availableSystemRamBytes < sysLowThreshold) {
                    val availMb = (snap.availableSystemRamBytes / (1024L * 1024L)).coerceAtLeast(0L)
                    onAbort("INSUFFICIENT_RAM during $phaseLabel: system critically low (${availMb} MB available). Safely aborted to prevent crash.")
                    return@launch
                }
                if (heapRatio > 0.96 && snap.appFreeHeapBytes < 8L * 1024L * 1024L) {
                    onAbort("INSUFFICIENT_RAM during $phaseLabel: application heap nearly exhausted. Safely aborted.")
                    return@launch
                }
            }
        }
    }

    private fun readProcMemAvailableBytes(): Long? = readProcMemField("MemAvailable:")
    private fun readProcMemTotalBytes(): Long? = readProcMemField("MemTotal:")

    private fun readProcMemField(prefix: String): Long? {
        return runCatching {
            val f = File("/proc/meminfo")
            if (!f.exists() || !f.canRead()) return@runCatching null
            f.useLines { lines ->
                for (line in lines) {
                    if (line.startsWith(prefix)) {
                        val kb = line.substringAfter(":").trim().substringBefore(" ").toLongOrNull()
                        if (kb != null && kb > 0L) return@useLines kb * 1024L
                    }
                }
                null
            }
        }.getOrNull()
    }
}

data class DeviceMemorySnapshot(
    val totalSystemRamBytes: Long,
    val availableSystemRamBytes: Long,
    val appMaxHeapBytes: Long,
    val appUsedHeapBytes: Long,
    val appFreeHeapBytes: Long,
    val nativeHeapAllocatedBytes: Long,
    val isLowMemory: Boolean
)

data class AdaptiveTimeouts(
    val initTimeoutMs: Long,
    val dummyCheckTimeoutMs: Long,
    val inferenceTimeoutMs: Long
)
