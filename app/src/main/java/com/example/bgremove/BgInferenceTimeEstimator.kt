package com.example.bgremove

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Serializable
data class ModelTimingProfile(
    val lastColdLoadMs: Long = 0L,
    val lastRunMs: Long = 0L,
    val sampleCount: Int = 0
)

@Serializable
data class BgTimingStats(
    val deviceCpuSpeedFactor: Double = 1.0,
    val coldLoadMsPerMb: Double = 22.0,
    val modelRuns: Map<String, ModelTimingProfile> = emptyMap()
)

data class BgRemovalProgressState(
    val modelId: String,
    val startEpochMs: Long,
    val estimatedTotalMs: Long,
    val elapsedMs: Long = 100L
)

class BgInferenceTimeEstimator(private val context: Context) {

    private val statsFile = File(context.filesDir, "onnx_models/timing_stats.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    @Volatile
    private var cachedStats: BgTimingStats? = null

    @Volatile
    private var measuredCpuFactor: Double? = null

    fun ensureStatsLoaded(): BgTimingStats {
        cachedStats?.let { return it }
        val loaded = runCatching {
            if (statsFile.exists()) {
                json.decodeFromString<BgTimingStats>(statsFile.readText())
            } else {
                null
            }
        }.getOrNull()

        val cpuFactor = loaded?.deviceCpuSpeedFactor?.takeIf { it > 0.1 && it < 20.0 }
            ?: runCpuMicroBenchmark().also { measuredCpuFactor = it }

        val stats = (loaded ?: BgTimingStats(deviceCpuSpeedFactor = cpuFactor))
            .copy(deviceCpuSpeedFactor = cpuFactor)
        cachedStats = stats
        if (loaded == null) {
            persistStats(stats)
        }
        return stats
    }

    fun estimateTotalDurationMs(
        model: OnnxModelMetadata?,
        isSessionWarm: Boolean,
        sourcePixels: Long
    ): Long {
        if (model == null) return 2200L
        val stats = ensureStatsLoaded()
        val profile = stats.modelRuns[model.id]
        val sizeMb = (model.totalSizeBytes.coerceAtLeast(1L) / (1024.0 * 1024.0)).coerceAtLeast(1.0)

        val loadMs: Long = if (isSessionWarm) {
            0L
        } else if (profile != null && profile.lastColdLoadMs > 0L) {
            profile.lastColdLoadMs
        } else {
            val optLoadFactor = when {
                model.totalSizeBytes >= 512L * 1024L * 1024L -> 0.85 // NO_OPT skips graph passes
                model.totalSizeBytes >= 128L * 1024L * 1024L -> 1.0
                else -> 1.25 // ALL_OPT takes slightly longer on medium graphs
            }
            (sizeMb * stats.coldLoadMsPerMb * optLoadFactor * stats.deviceCpuSpeedFactor.coerceIn(0.45, 2.5))
                .roundToLong()
                .coerceIn(250L, 60_000L)
        }

        val runMs: Long = if (profile != null && profile.lastRunMs > 0L) {
            profile.lastRunMs
        } else {
            val lower = model.fileName.lowercase()
            val effW = if (model.inputWidth > 0) model.inputWidth else inferFallbackDim(lower)
            val effH = if (model.inputHeight > 0) model.inputHeight else inferFallbackDim(lower)
            val pixelScale = ((effW.toDouble() * effH.toDouble()) / (512.0 * 512.0))
                .coerceIn(0.25, 6.0)
                .pow(0.68)

            val archMultiplier = when {
                lower.contains("birefnet") || lower.contains("rmbg-2") || lower.contains("rmbg2") || lower.contains("rmbg_2") || lower.contains("swin") -> {
                    when {
                        lower.contains("lite") || lower.contains("tiny") -> 1.25
                        lower.contains("large") || lower.contains("hr") -> 2.1
                        else -> 1.65
                    }
                }
                lower.contains("ben2") || lower.contains("ben") -> 1.35
                lower.contains("isnet") || lower.contains("rmbg") || lower.contains("dis") -> 1.15
                lower.contains("u2netp") || lower.contains("silueta") -> 0.55
                lower.contains("u2net") || lower.contains("modnet") -> 0.80
                else -> 1.10
            }

            val dtypeMultiplier = when {
                model.isUint8 -> 0.55
                model.isFloat16 -> 1.12
                else -> 1.0
            }

            val cpuCount = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
            val threadFactor = (4.0 / cpuCount.toDouble()).coerceIn(0.65, 1.8)

            val baseComputeMs = sizeMb * 34.0 * pixelScale * archMultiplier * dtypeMultiplier *
                stats.deviceCpuSpeedFactor.coerceIn(0.35, 3.5) * threadFactor
            val postProcessMs = ((sourcePixels.coerceAtLeast(100_000L) / 1_000_000.0) * 320.0 *
                stats.deviceCpuSpeedFactor.coerceIn(0.5, 2.5)).coerceIn(180.0, 4500.0)

            (baseComputeMs + postProcessMs).roundToLong().coerceIn(500L, 480_000L)
        }

        return (loadMs + runMs).coerceIn(600L, 600_000L)
    }

    fun recordActualTiming(
        model: OnnxModelMetadata,
        coldLoadMs: Long,
        inferenceAndPostMs: Long
    ) {
        val current = ensureStatsLoaded()
        val prevProfile = current.modelRuns[model.id]
        val sizeMb = (model.totalSizeBytes.coerceAtLeast(1L) / (1024.0 * 1024.0)).coerceAtLeast(1.0)

        val updatedColdLoadMs = if (coldLoadMs > 0L) {
            val prev = prevProfile?.lastColdLoadMs ?: 0L
            if (prev > 0L) (prev * 0.35 + coldLoadMs * 0.65).roundToLong() else coldLoadMs
        } else {
            prevProfile?.lastColdLoadMs ?: 0L
        }

        val clampedRunMs = inferenceAndPostMs.coerceAtLeast(100L)
        val updatedRunMs = valEma(prevProfile?.lastRunMs ?: 0L, clampedRunMs)

        val updatedColdPerMb = if (coldLoadMs > 50L && sizeMb >= 2.0) {
            val observedPerMb = (coldLoadMs / sizeMb).coerceIn(2.0, 250.0)
            (current.coldLoadMsPerMb * 0.5 + observedPerMb * 0.5).coerceIn(3.0, 200.0)
        } else {
            current.coldLoadMsPerMb
        }

        val newMap = current.modelRuns.toMutableMap()
        newMap[model.id] = ModelTimingProfile(
            lastColdLoadMs = updatedColdLoadMs,
            lastRunMs = updatedRunMs,
            sampleCount = (prevProfile?.sampleCount ?: 0) + 1
        )

        val next = current.copy(
            coldLoadMsPerMb = updatedColdPerMb,
            modelRuns = newMap
        )
        cachedStats = next
        persistStats(next)
    }

    private fun valEma(prev: Long, sample: Long): Long {
        return if (prev > 0L) (prev * 0.30 + sample * 0.70).roundToLong() else sample
    }

    private fun inferFallbackDim(lowerFileName: String): Int = when {
        lowerFileName.contains("birefnet") ||
            lowerFileName.contains("rmbg-2") ||
            lowerFileName.contains("rmbg2") ||
            lowerFileName.contains("rmbg_2") ||
            lowerFileName.contains("isnet") -> 1024
        lowerFileName.contains("u2net") || lowerFileName.contains("silueta") -> 320
        else -> 512
    }

    private fun runCpuMicroBenchmark(): Double {
        return measuredCpuFactor ?: runCatching {
            val n = 24000
            val a = FloatArray(n) { (it % 97) * 0.013f + 0.1f }
            val b = FloatArray(n) { (it % 53) * 0.017f + 0.2f }
            var acc = 0f
            val t0 = System.nanoTime()
            for (pass in 0 until 8) {
                for (i in 0 until n) {
                    acc += a[i] * b[i]
                }
            }
            val elapsedMs = ((System.nanoTime() - t0) / 1_000_000.0).coerceAtLeast(0.05)
            // Keep acc referenced so JIT cannot eliminate the loop
            if (acc.isNaN()) return@runCatching 1.0
            // Baseline mid-high mobile SoC runs 8x24k FMA in ~1.2ms
            (elapsedMs / 1.2).coerceIn(0.45, 3.0)
        }.getOrDefault(1.0)
    }

    private fun persistStats(stats: BgTimingStats) {
        runCatching {
            statsFile.parentFile?.mkdirs()
            statsFile.writeText(json.encodeToString(stats))
        }
    }

    companion object {
        fun formatTimerSeconds(seconds: Float): String {
            val clamped = seconds.coerceAtLeast(0.1f)
            return if (clamped < 60f) {
                String.format(Locale.US, "%.1f", clamped)
            } else {
                val totalTenths = (clamped * 10f).roundToInt()
                val totalWholeSec = totalTenths / 10
                val mins = totalWholeSec / 60
                val remSecs = totalWholeSec % 60
                String.format(Locale.US, "%d.%02d", mins, remSecs)
            }
        }

        fun formatTimerMs(ms: Long): String = formatTimerSeconds((ms.coerceAtLeast(100L)) / 1000f)

        fun formatClockTime(epochMillis: Long): String {
            return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(epochMillis))
        }
    }
}
