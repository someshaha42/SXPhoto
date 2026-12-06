package com.example.compat

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import java.net.URI
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure Kotlin compatibility layer providing Android 6 (API 23) through Android 17 (API 37)
 * helpers, ABI/emulator detection, Kotlin pixel fallbacks, and strict HTTPS URL verification.
 */
object LegacyCompatBridge {

    const val MIN_SUPPORTED_API_LEVEL: Int = 21 // Android 5.0 Lollipop
    const val MAX_SUPPORTED_API_LEVEL: Int = 37 // Android 17

    data class SdkCompatInfo(
        val sdkInt: Int,
        val androidVersionName: String,
        val supportedAbis: List<String>,
        val primaryAbi: String,
        val isArm64: Boolean,
        val isArm32: Boolean,
        val isEmulator: Boolean,
        val appVersionName: String
    ) {
        val isWithinSupportedRange: Boolean
            get() = sdkInt >= MIN_SUPPORTED_API_LEVEL
    }

    @JvmStatic
    fun getSdkCompatInfo(context: Context): SdkCompatInfo {
        val sdkInt = Build.VERSION.SDK_INT
        val abis = getSupportedAbiList()
        val primaryAbi = abis.firstOrNull() ?: "armeabi-v7a"
        val arm64 = "arm64-v8a" in abis
        val arm32 = "armeabi-v7a" in abis || "armeabi" in abis
        val emulator = isRunningOnEmulator()
        val versionName = resolvePackageVersionName(context)
        return SdkCompatInfo(
            sdkInt = sdkInt,
            androidVersionName = resolveAndroidVersionLabel(sdkInt),
            supportedAbis = abis,
            primaryAbi = primaryAbi,
            isArm64 = arm64,
            isArm32 = arm32,
            isEmulator = emulator,
            appVersionName = versionName
        )
    }

    @JvmStatic
    fun resolveAndroidVersionLabel(sdkInt: Int): String {
        if (sdkInt >= 37) return "Android 17 (API $sdkInt)"
        return when (sdkInt) {
            36 -> "Android 16 (API 36)"
            35 -> "Android 15 (API 35)"
            34 -> "Android 14 (API 34)"
            33 -> "Android 13 (API 33)"
            32, 31 -> "Android 12 (API $sdkInt)"
            30 -> "Android 11 (API 30)"
            29 -> "Android 10 (API 29)"
            28 -> "Android 9 (API 28)"
            27, 26 -> "Android 8 (API $sdkInt)"
            25, 24 -> "Android 7 (API $sdkInt)"
            23 -> "Android 6 (API 23)"
            22, 21 -> "Android 5 (API $sdkInt)"
            else -> "Android API $sdkInt"
        }
    }

    @JvmStatic
    fun getSupportedAbiList(): List<String> {
        val abis = Build.SUPPORTED_ABIS
        return if (!abis.isNullOrEmpty()) abis.toList() else listOf("armeabi-v7a")
    }

    @JvmStatic
    fun isRunningOnEmulator(): Boolean {
        val fingerprint = safeLower(Build.FINGERPRINT)
        val model = safeLower(Build.MODEL)
        val manufacturer = safeLower(Build.MANUFACTURER)
        val brand = safeLower(Build.BRAND)
        val device = safeLower(Build.DEVICE)
        val product = safeLower(Build.PRODUCT)
        val hardware = safeLower(Build.HARDWARE)

        return fingerprint.startsWith("generic") ||
            fingerprint.startsWith("unknown") ||
            fingerprint.contains("emu") ||
            fingerprint.contains("robolectric") ||
            model.contains("google_sdk") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            manufacturer.contains("genymotion") ||
            (brand.startsWith("generic") && device.startsWith("generic")) ||
            product.contains("sdk_gphone") ||
            product.contains("emulator") ||
            product.contains("simulator") ||
            product.contains("vbox86p") ||
            product.contains("cuttlefish") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            hardware.contains("vbox86")
    }

    @JvmStatic
    fun getColorCompat(context: Context, @ColorRes colorResId: Int): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            context.getColor(colorResId)
        } else {
            ContextCompat.getColor(context, colorResId)
        }
    }

    @JvmStatic
    fun getDrawableCompat(context: Context, @DrawableRes drawableResId: Int): Drawable? {
        return try {
            ContextCompat.getDrawable(context, drawableResId)
        } catch (_: Resources.NotFoundException) {
            null
        }
    }

    @JvmStatic
    fun resolvePackageVersionName(context: Context): String {
        return try {
            val pm = context.packageManager
            val pkg = context.packageName
            val info: PackageInfo = if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
            } else {
                getLegacyPackageInfo(pm, pkg)
            }
            info.versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }
    }

    @Suppress("DEPRECATION")
    private fun getLegacyPackageInfo(pm: PackageManager, pkg: String): PackageInfo {
        return pm.getPackageInfo(pkg, 0)
    }

    /**
     * Validates that a web URL uses strict HTTPS (no cleartext http://, javascript:, or data:).
     */
    @JvmStatic
    fun isStrictHttpsUrl(rawUrl: String?): Boolean {
        if (rawUrl == null) return false
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val uri = URI.create(trimmed)
            val scheme = uri.scheme
            val host = uri.host
            scheme != null &&
                "https".equals(scheme, ignoreCase = true) &&
                host != null &&
                host.trim().isNotEmpty()
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    /**
     * Pure Kotlin fallback for ARGB_8888 adjustment when the C/C++ shared library is unavailable.
     */
    @JvmStatic
    fun adjustPixelsFallback(
        pixels: IntArray,
        exposure: Float,
        brightness: Float,
        contrast: Float,
        saturation: Float
    ) {
        val expFactor = 2.0.pow(clampf(exposure, -2.0f, 2.0f).toDouble()).toFloat()
        val cFactor = 1.0f + clampf(contrast, -0.85f, 1.5f)
        val satFactor = clampf(1.0f + saturation, 0.0f, 2.5f)
        val bias = 128.0f * (1.0f - cFactor) + (brightness * 90.0f)
        val applySat = kotlin.math.abs(satFactor - 1.0f) > 0.001f

        for (i in pixels.indices) {
            val px = pixels[i]
            val a = (px ushr 24) and 0xFF
            if (a == 0) continue

            var r = ((px ushr 16) and 0xFF) * expFactor * cFactor + bias
            var g = ((px ushr 8) and 0xFF) * expFactor * cFactor + bias
            var b = (px and 0xFF) * expFactor * cFactor + bias

            if (applySat) {
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                r = luma + (r - luma) * satFactor
                g = luma + (g - luma) * satFactor
                b = luma + (b - luma) * satFactor
            }

            val nr = clamp255(r)
            val ng = clamp255(g)
            val nb = clamp255(b)
            pixels[i] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
    }

    /**
     * Pure Kotlin 3x3 unsharp-mask sharpen fallback matching pf_sharpen_argb8888.
     */
    @JvmStatic
    fun sharpenPixelsFallback(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        amount: Float
    ) {
        val expected = width * height
        if (width <= 0 || height <= 0 || src.size < expected || dst.size < expected) return
        System.arraycopy(src, 0, dst, 0, expected)
        if (width < 3 || height < 3 || amount <= 0.001f) return

        val clampedAmount = clampf(amount, 0.0f, 3.0f)
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val c = src[row + x]
                val t = src[row - width + x]
                val b = src[row + width + x]
                val l = src[row + x - 1]
                val r = src[row + x + 1]

                val a = (c ushr 24) and 0xFF
                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF

                val avgR = (((t ushr 16) and 0xFF) + ((b ushr 16) and 0xFF) + ((l ushr 16) and 0xFF) + ((r ushr 16) and 0xFF)) * 0.25f
                val avgG = (((t ushr 8) and 0xFF) + ((b ushr 8) and 0xFF) + ((l ushr 8) and 0xFF) + ((r ushr 8) and 0xFF)) * 0.25f
                val avgB = ((t and 0xFF) + (b and 0xFF) + (l and 0xFF) + (r and 0xFF)) * 0.25f

                val nr = clamp255(cr + (cr - avgR) * clampedAmount)
                val ng = clamp255(cg + (cg - avgG) * clampedAmount)
                val nb = clamp255(cb + (cb - avgB) * clampedAmount)
                dst[row + x] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
    }

    @JvmStatic
    fun scanOpaqueBoundsFallback(
        pixels: IntArray,
        width: Int,
        height: Int,
        alphaThreshold: Int,
        outBounds4: IntArray
    ): Boolean {
        if (width <= 0 || height <= 0 || pixels.size < width * height || outBounds4.size < 4) {
            return false
        }
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val alpha = (pixels[row + x] ushr 24) and 0xFF
                if (alpha > alphaThreshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return false
        outBounds4[0] = minX
        outBounds4[1] = minY
        outBounds4[2] = maxX
        outBounds4[3] = maxY
        return true
    }

    @JvmStatic
    fun ensureArgb8888(source: Bitmap): Bitmap {
        if (source.config == Bitmap.Config.ARGB_8888) return source
        return source.copy(Bitmap.Config.ARGB_8888, false) ?: source
    }

    private fun clamp255(v: Float): Int {
        if (v <= 0.0f) return 0
        if (v >= 255.0f) return 255
        return v.roundToInt()
    }

    private fun clampf(v: Float, lo: Float, hi: Float): Float {
        return max(lo, min(hi, v))
    }

    private fun safeLower(value: String?): String {
        return value?.lowercase(Locale.US) ?: ""
    }
}
