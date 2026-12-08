package com.example.effects

import android.graphics.Bitmap
import android.graphics.BlendMode as AndroidBlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.example.model.AppliedXmlEffect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class XmlEffectExecutionStatus {
    APPLIED,
    SKIPPED_DISABLED,
    UNSUPPORTED,
    ERROR
}

data class XmlEffectExecutionResult(
    val bitmap: Bitmap,
    val status: XmlEffectExecutionStatus,
    val diagnosticMessage: String? = null,
    val padPx: Int = 0
)

/**
 * Built-in native Android runtime for executing XML-defined effects.
 * Combines native Android Canvas/Paint/BlurMaskFilter/ColorMatrix operations,
 * hardware-accelerated AGSL RuntimeShader transpilation & execution (API 33+/36+),
 * and deterministic Kotlin CPU fallbacks for JVM/Robolectric and unsupported GPU paths.
 */
object XmlEffectRuntimeEngine {

    @Volatile
    private var cachedDefinitionsByName: Map<String, XmlEffectDefinition> = emptyMap()

    fun updateRegisteredDefinitions(definitions: List<XmlEffectDefinition>) {
        val map = LinkedHashMap<String, XmlEffectDefinition>(definitions.size * 2)
        for (def in definitions) {
            map[def.name.lowercase()] = def
            map[def.fileStem.lowercase()] = def
        }
        cachedDefinitionsByName = map
    }

    fun resolveDefinition(effectName: String): XmlEffectDefinition? {
        val key = effectName.trim().lowercase()
        if (key.isEmpty()) return null
        return cachedDefinitionsByName[key]
    }

    fun computeRequiredBleedPx(
        appliedEffects: List<AppliedXmlEffect>,
        effectScale: Float = 1f,
        definitionsOverride: List<XmlEffectDefinition>? = null
    ): Int {
        if (appliedEffects.isEmpty()) return 0
        val defsMap = definitionsOverride?.associateBy { it.name.lowercase() }
        var maxBleed = 0f
        for (applied in appliedEffects) {
            if (!applied.enabled) continue
            val def = defsMap?.get(applied.effectName.lowercase()) ?: resolveDefinition(applied.effectName)
            val params = def?.resolveAppliedParams(applied) ?: applied.params
            val op = resolveCanonicalOperation(def, applied)
            val bleed = when (op) {
                "outline_contour", "outline" ->
                    (paramFloat(params, "outlineWidth", 6f) * 1.5f + 6f) * effectScale
                "contour_background", "background" ->
                    (paramFloat(params, "bgPadding", 12f) + 10f) * effectScale
                "extrude_3d", "three_d", "3d" ->
                    (paramFloat(params, "threeDDepth", 20f) + paramFloat(params, "threeDBlur", 0f) * 1.5f + paramFloat(params, "threeDRimWidth", 0f) * 2f + 12f) * effectScale
                "soft_shadow", "drop_shadow", "shadow" -> {
                    val t = paramFloat(params, "shadowThickness", paramFloat(params, "thickness", paramFloat(params, "blur", 8f)))
                    val d = paramFloat(params, "shadowDistance", paramFloat(params, "distance", 14f))
                    (t + d * 1.25f + 10f) * effectScale
                }
                "soft_glow", "softglow", "outer_glow", "glow" -> {
                    val outer = paramFloat(params, "outsideAlpha", if (op == "glow" || op == "outer_glow") 1f else 0f)
                    val strength = paramFloat(params, "strength", paramFloat(params, "size", 0.25f))
                    if (outer > 0.001f) (strength * 48f + 24f) * effectScale else 12f * effectScale
                }
                "gaussian_blur", "gaussianblur", "blur", "feather" -> {
                    val r = paramFloat(params, "strength", paramFloat(params, "radius", paramFloat(params, "feather", 0.2f)))
                    (r * 36f + 10f) * effectScale
                }
                else -> 0f
            }
            if (bleed > maxBleed) maxBleed = bleed
        }
        return ceil(maxBleed.toDouble()).toInt().coerceIn(0, 320)
    }

    fun applyXmlEffectsToBitmap(
        sourceBmp: Bitmap,
        appliedEffects: List<AppliedXmlEffect>,
        effectScale: Float = 1f,
        definitionsOverride: List<XmlEffectDefinition>? = null
    ): XmlEffectExecutionResult {
        if (sourceBmp.isRecycled || sourceBmp.width <= 0 || sourceBmp.height <= 0) {
            return XmlEffectExecutionResult(sourceBmp, XmlEffectExecutionStatus.ERROR, "Invalid source bitmap")
        }
        val active = appliedEffects.filter { it.enabled }
        if (active.isEmpty()) {
            return XmlEffectExecutionResult(sourceBmp, XmlEffectExecutionStatus.SKIPPED_DISABLED)
        }

        val defsMap = definitionsOverride?.let { list ->
            buildMap {
                list.forEach {
                    put(it.name.lowercase(), it)
                    put(it.fileStem.lowercase(), it)
                }
            }
        }

        var current = sourceBmp
        var lastStatus = XmlEffectExecutionStatus.APPLIED
        val diagnostics = mutableListOf<String>()
        var totalPad = 0

        for (applied in active) {
            val def = defsMap?.get(applied.effectName.lowercase()) ?: resolveDefinition(applied.effectName)
            val single = executeSingleEffect(
                sourceBmp = current,
                applied = applied,
                definition = def,
                effectScale = effectScale
            )
            if (single.bitmap !== current && current !== sourceBmp && !current.isRecycled) {
                current.recycle()
            }
            current = single.bitmap
            totalPad += single.padPx
            if (single.status == XmlEffectExecutionStatus.UNSUPPORTED || single.status == XmlEffectExecutionStatus.ERROR) {
                lastStatus = single.status
                single.diagnosticMessage?.let { diagnostics.add(it) }
            }
        }

        return XmlEffectExecutionResult(
            bitmap = current,
            status = lastStatus,
            diagnosticMessage = diagnostics.takeIf { it.isNotEmpty() }?.joinToString(" | "),
            padPx = totalPad
        )
    }

    fun executeSingleEffect(
        sourceBmp: Bitmap,
        applied: AppliedXmlEffect,
        definition: XmlEffectDefinition?,
        effectScale: Float = 1f
    ): XmlEffectExecutionResult {
        if (!applied.enabled) {
            return XmlEffectExecutionResult(sourceBmp, XmlEffectExecutionStatus.SKIPPED_DISABLED)
        }
        val params = definition?.resolveAppliedParams(applied) ?: applied.params
        val op = resolveCanonicalOperation(definition, applied)

        // Check unsupported explicit 3D vertex/script-only pipelines first
        if (definition != null) {
            val vShader = definition.processing.vertexShader
            if (vShader.isNotBlank() && definition.processing.operation.isBlank() && op.startsWith("s3d")) {
                return XmlEffectExecutionResult(
                    bitmap = sourceBmp,
                    status = XmlEffectExecutionStatus.UNSUPPORTED,
                    diagnosticMessage = "Effect '${definition.name}' uses 3D vertex mesh extrusion shaders not supported on 2D layer runtime."
                )
            }
        }

        return when (op) {
            "outline_contour", "outline" -> executeNativeOutline(sourceBmp, params, effectScale)
            "contour_background", "background" -> executeNativeBackground(sourceBmp, params, effectScale)
            "soft_shadow", "drop_shadow", "shadow" -> executeNativeDropShadow(sourceBmp, params, effectScale)
            "extrude_3d", "three_d", "3d" -> executeNativeExtrude3D(sourceBmp, params, effectScale)
            "solid_color", "solidcolor", "tint", "solid_matte", "solidmatte" ->
                executeSolidColor(sourceBmp, params)
            "soft_glow", "softglow" ->
                executeSoftGlow(sourceBmp, params, effectScale)
            "glow", "outer_glow" ->
                executeOuterGlow(sourceBmp, params, effectScale)
            "spot_color", "spotcolor" ->
                executeSpotColor(sourceBmp, params)
            "spectral_map", "spectralmap", "gradient_map" ->
                executeSpectralMap(sourceBmp, params)
            "gaussian_blur", "gaussianblur", "blur", "box_blur" ->
                executeGaussianBlur(sourceBmp, params, effectScale)
            "feather", "smoothedges", "smooth_edges" ->
                executeFeatherOrSmoothEdges(sourceBmp, params, effectScale)
            "spin_blur", "spinblur", "spinblur2" ->
                executeSpinBlur(sourceBmp, params)
            "smooth_bevel", "smoothbevel", "bevel" ->
                executeSmoothBevel(sourceBmp, params, effectScale)
            "roughen_edges", "roughenedges" ->
                executeRoughenEdges(sourceBmp, params)
            "color_adjust", "brightness_contrast", "exposure" ->
                executeColorAdjust(sourceBmp, params)
            "vignette" ->
                executeVignette(sourceBmp, params)
            else -> {
                val fragShader = definition?.processing?.fragmentShader.orEmpty()
                if (fragShader.isNotBlank()) {
                    tryExecuteFragmentShader(sourceBmp, definition!!, params)
                } else {
                    XmlEffectExecutionResult(
                        bitmap = sourceBmp,
                        status = XmlEffectExecutionStatus.UNSUPPORTED,
                        diagnosticMessage = "Effect '${definition?.name ?: applied.effectName}' operation '$op' is not supported by this runtime version."
                    )
                }
            }
        }
    }

    internal fun resolveCanonicalOperation(
        definition: XmlEffectDefinition?,
        applied: AppliedXmlEffect
    ): String {
        val rawOp = definition?.processing?.operation?.trim()?.lowercase().orEmpty()
        if (rawOp.isNotEmpty()) return rawOp

        val fileKey = definition?.fileStem?.lowercase().orEmpty()
        val nameKey = (definition?.name ?: applied.effectName).trim().lowercase()
        val candidates = listOf(fileKey, nameKey)
        for (c in candidates) {
            when {
                c.contains("solidcolor") || c == "solid color" -> return "solidcolor"
                c.contains("solidmatte") || c == "solid matte" -> return "solidmatte"
                c.contains("softglow") || c == "soft glow" -> return "softglow"
                c.contains("spotcolor") || c == "spot color" -> return "spotcolor"
                c.contains("spectralmap") || c == "spectral map" -> return "spectralmap"
                c.contains("spinblur") || c == "spin blur" -> return "spinblur"
                c.contains("gaussianblur") || c == "gaussian blur" || c == "blur" -> return "gaussianblur"
                c.contains("smoothedges") || c == "smooth edges" -> return "smoothedges"
                c.contains("smoothbevel") || c == "smooth bevel" -> return "smoothbevel"
                c.contains("roughenedges") || c == "roughen edges" -> return "roughenedges"
                c.contains("feather") -> return "feather"
                c.contains("dropshadow") || c == "drop shadow" || c == "shadow" -> return "soft_shadow"
                c.contains("glow") -> return "glow"
                c.startsWith("s3d-") || c.startsWith("s3d_") -> return c
            }
        }
        return nameKey.replace(' ', '_')
    }

    private fun paramFloat(params: Map<String, String>, key: String, fallback: Float): Float {
        return params[key]?.trim()?.toFloatOrNull() ?: fallback
    }

    private fun paramInt(params: Map<String, String>, key: String, fallback: Int): Int {
        return params[key]?.trim()?.toFloatOrNull()?.roundToInt() ?: fallback
    }

    private fun paramColor(params: Map<String, String>, key: String, fallback: Long): Int {
        return XmlEffectDefinition.parseArgbHex(params[key], fallback).toInt()
    }

    private fun executeSolidColor(
        sourceBmp: Bitmap,
        params: Map<String, String>
    ): XmlEffectExecutionResult {
        val w = sourceBmp.width
        val h = sourceBmp.height
        val colorInt = paramColor(params, "color", 0xFF2D1EF6L)
        val alphaMix = paramFloat(params, "alpha", 1f).coerceIn(0f, 1f)
        val blendModeIdx = paramInt(params, "blendMode", 0)

        // Try hardware-accelerated AGSL RuntimeShader first on real Android device
        val agsl = """
            uniform shader inputShader;
            layout(color) uniform half4 uColor;
            uniform float uAlpha;
            uniform float uBlendMode;
            half4 main(float2 fragCoord) {
                half4 tex = inputShader.eval(fragCoord);
                if (tex.a <= 0.001) return half4(0.0);
                half3 unpremul = tex.rgb / tex.a;
                half3 resRgb;
                if (uBlendMode > 1.5) {
                    resRgb = 1.0 - (1.0 - unpremul) * (1.0 - uColor.rgb);
                } else if (uBlendMode > 0.5) {
                    resRgb = unpremul * uColor.rgb;
                } else {
                    resRgb = uColor.rgb;
                }
                half4 res = half4(resRgb * tex.a, tex.a);
                return mix(tex, res, half(uAlpha));
            }
        """.trimIndent()

        runRuntimeShader(sourceBmp, agsl) { shader ->
            shader.setColorUniform("uColor", colorInt)
            shader.setFloatUniform("uAlpha", alphaMix)
            shader.setFloatUniform("uBlendMode", blendModeIdx.toFloat())
        }?.let { gpuOut ->
            return XmlEffectExecutionResult(gpuOut, XmlEffectExecutionStatus.APPLIED)
        }

        // Deterministic CPU fallback
        val cr = Color.red(colorInt) / 255f
        val cg = Color.green(colorInt) / 255f
        val cb = Color.blue(colorInt) / 255f
        val pixels = IntArray(w * h)
        sourceBmp.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val px = pixels[i]
            val a = (px ushr 24) and 0xFF
            if (a == 0) continue
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            val (rr, gg, bb) = when (blendModeIdx) {
                1 -> Triple(r * cr, g * cg, b * cb)
                2 -> Triple(1f - (1f - r) * (1f - cr), 1f - (1f - g) * (1f - cg), 1f - (1f - b) * (1f - cb))
                else -> Triple(cr, cg, cb)
            }
            val outR = ((r + (rr - r) * alphaMix) * 255f).roundToInt().coerceIn(0, 255)
            val outG = ((g + (gg - g) * alphaMix) * 255f).roundToInt().coerceIn(0, 255)
            val outB = ((b + (bb - b) * alphaMix) * 255f).roundToInt().coerceIn(0, 255)
            pixels[i] = (a shl 24) or (outR shl 16) or (outG shl 8) or outB
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeSoftGlow(
        sourceBmp: Bitmap,
        params: Map<String, String>,
        effectScale: Float
    ): XmlEffectExecutionResult {
        val w = sourceBmp.width
        val h = sourceBmp.height
        val strength = paramFloat(params, "strength", 0.15f).coerceIn(0f, 2f)
        val brightness = paramFloat(params, "brightness", 1f).coerceIn(0f, 2f)
        val contrast = paramFloat(params, "contrast", 0.2f).coerceIn(0f, 1f)
        val highlights = paramFloat(params, "highlights", 0.5f).coerceIn(0f, 1f)
        val colorInt = paramColor(params, "color", 0xFFFF5566L)
        val blend = paramFloat(params, "blend", 0.25f).coerceIn(0f, 1f)
        val alpha = paramFloat(params, "alpha", 1f).coerceIn(0f, 1f)
        val outsideAlpha = paramFloat(params, "outsideAlpha", 0f).coerceIn(0f, 1f)

        val blurRad = (strength * 24f * effectScale).roundToInt().coerceIn(1, 36)
        val blurred = boxBlurBitmap(sourceBmp, blurRad)

        val cr = Color.red(colorInt) / 255f
        val cg = Color.green(colorInt) / 255f
        val cb = Color.blue(colorInt) / 255f

        val srcPixels = IntArray(w * h)
        val blurPixels = IntArray(w * h)
        sourceBmp.getPixels(srcPixels, 0, w, 0, 0, w, h)
        blurred.getPixels(blurPixels, 0, w, 0, 0, w, h)
        if (blurred !== sourceBmp && !blurred.isRecycled) blurred.recycle()

        val outPixels = IntArray(w * h)
        for (i in srcPixels.indices) {
            val sp = srcPixels[i]
            val bp = blurPixels[i]
            val sa = ((sp ushr 24) and 0xFF) / 255f
            val ba = ((bp ushr 24) and 0xFF) / 255f
            val sr = ((sp ushr 16) and 0xFF) / 255f
            val sg = ((sp ushr 8) and 0xFF) / 255f
            val sb = (sp and 0xFF) / 255f

            val br = min(1f, (((bp ushr 16) and 0xFF) / 255f) * brightness)
            val bg = min(1f, (((bp ushr 8) and 0xFF) / 255f) * brightness)
            val bb = min(1f, ((bp and 0xFF) / 255f) * brightness)

            val lum = min(1f, (0.2126f * br + 0.7152f * bg + 0.0722f * bb))
            var gr = br + (lum * cr - br) * blend
            var gg = bg + (lum * cg - bg) * blend
            var gb = bb + (lum * cb - bb) * blend

            val hlMix = lum * highlights
            gr += (lum - gr) * hlMix
            gg += (lum - gg) * hlMix
            gb += (lum - gb) * hlMix

            gr *= (1f - contrast) + gr * contrast
            gg *= (1f - contrast) + gg * contrast
            gb *= (1f - contrast) + gb * contrast

            // Screen blend inside source alpha
            val screenR = 1f - (1f - sr) * (1f - gr * alpha)
            val screenG = 1f - (1f - sg) * (1f - gg * alpha)
            val screenB = 1f - (1f - sb) * (1f - gb * alpha)

            var outA = sa
            var outR = screenR
            var outG = screenG
            var outB = screenB

            if (outsideAlpha > 0.001f && ba > 0.001f && sa < 0.99f) {
                val glowFactor = (outsideAlpha * ba * (1f - sa)).coerceIn(0f, 1f)
                outA = (sa + glowFactor).coerceIn(0f, 1f)
                outR = (outR * sa + gr * glowFactor) / max(0.0001f, outA)
                outG = (outG * sa + gg * glowFactor) / max(0.0001f, outA)
                outB = (outB * sa + gb * glowFactor) / max(0.0001f, outA)
            }

            outPixels[i] = ((outA * 255f).roundToInt().coerceIn(0, 255) shl 24) or
                ((outR * 255f).roundToInt().coerceIn(0, 255) shl 16) or
                ((outG * 255f).roundToInt().coerceIn(0, 255) shl 8) or
                (outB * 255f).roundToInt().coerceIn(0, 255)
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(outPixels, 0, w, 0, 0, w, h)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeSpotColor(
        sourceBmp: Bitmap,
        params: Map<String, String>
    ): XmlEffectExecutionResult {
        val w = sourceBmp.width
        val h = sourceBmp.height
        val targetColor = paramColor(params, "color", 0xFFFF0000L)
        val threshold = paramFloat(params, "threshold", 0.25f).coerceIn(0f, 2f)
        val feather = paramFloat(params, "feather", 0.25f).coerceIn(0f, 2f)
        val saturation = paramFloat(params, "saturation", 0f).coerceIn(0f, 1f)

        val tr = Color.red(targetColor) / 255f
        val tg = Color.green(targetColor) / 255f
        val tb = Color.blue(targetColor) / 255f
        val tU = (-0.14713f * tr - 0.28886f * tg + 0.436f * tb) * 2f
        val tV = (0.615f * tr - 0.51499f * tg - 0.10001f * tb) * 2f

        val b = max(threshold - feather, 0f)
        val a = min(threshold + feather, 1f)
        val edge1 = min(b, a - 0.01f)

        val pixels = IntArray(w * h)
        sourceBmp.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val px = pixels[i]
            val alpha = (px ushr 24) and 0xFF
            if (alpha == 0) continue
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val bl = (px and 0xFF) / 255f

            val yVal = 0.299f * r + 0.587f * g + 0.114f * bl
            val uVal = (-0.14713f * r - 0.28886f * g + 0.436f * bl) * 2f
            val vVal = (0.615f * r - 0.51499f * g - 0.10001f * bl) * 2f

            val dist = sqrt((tU - uVal) * (tU - uVal) + (tV - vVal) * (tV - vVal))
            val keep = 1f - smoothstep(edge1, a, dist)

            val desatU = (uVal * saturation) * 0.5f
            val desatV = (vVal * saturation) * 0.5f
            val dr = (yVal + 1.13983f * desatV).coerceIn(0f, 1f)
            val dg = (yVal - 0.39465f * desatU - 0.58060f * desatV).coerceIn(0f, 1f)
            val db = (yVal + 2.03211f * desatU).coerceIn(0f, 1f)

            val outR = ((dr + (r - dr) * keep) * 255f).roundToInt().coerceIn(0, 255)
            val outG = ((dg + (g - dg) * keep) * 255f).roundToInt().coerceIn(0, 255)
            val outB = ((db + (bl - db) * keep) * 255f).roundToInt().coerceIn(0, 255)
            pixels[i] = (alpha shl 24) or (outR shl 16) or (outG shl 8) or outB
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeSpectralMap(
        sourceBmp: Bitmap,
        params: Map<String, String>
    ): XmlEffectExecutionResult {
        val w = sourceBmp.width
        val h = sourceBmp.height
        val phase = paramFloat(params, "phase", paramFloat(params, "offset", 0f))
        val repeat = paramFloat(params, "repeat", paramFloat(params, "frequency", 1f)).coerceIn(0.25f, 8f)
        val alphaMix = paramFloat(params, "alpha", paramFloat(params, "mix", 1f)).coerceIn(0f, 1f)
        val invert = params["invert"].equals("true", ignoreCase = true)

        val pixels = IntArray(w * h)
        sourceBmp.getPixels(pixels, 0, w, 0, 0, w, h)
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            val px = pixels[i]
            val a = (px ushr 24) and 0xFF
            if (a == 0) continue
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            var lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
            if (invert) lum = 1f - lum
            val hue = ((lum * repeat + phase) * 360f).mod(360f)
            hsv[0] = hue
            hsv[1] = 0.92f
            hsv[2] = (0.35f + lum * 0.65f).coerceIn(0f, 1f)
            val spec = Color.HSVToColor(hsv)
            val sr = ((spec ushr 16) and 0xFF) / 255f
            val sg = ((spec ushr 8) and 0xFF) / 255f
            val sb = (spec and 0xFF) / 255f
            val outR = ((r + (sr - r) * alphaMix) * 255f).roundToInt().coerceIn(0, 255)
            val outG = ((g + (sg - g) * alphaMix) * 255f).roundToInt().coerceIn(0, 255)
            val outB = ((b + (sb - b) * alphaMix) * 255f).roundToInt().coerceIn(0, 255)
            pixels[i] = (a shl 24) or (outR shl 16) or (outG shl 8) or outB
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeGaussianBlur(
        sourceBmp: Bitmap,
        params: Map<String, String>,
        effectScale: Float
    ): XmlEffectExecutionResult {
        val raw = paramFloat(params, "strength", paramFloat(params, "radius", paramFloat(params, "blur", 0.2f)))
        val radiusPx = (if (raw <= 2.5f) raw * 32f else raw) * effectScale
        val clamped = radiusPx.roundToInt().coerceIn(1, 48)
        val out = boxBlurBitmap(sourceBmp, clamped)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeFeatherOrSmoothEdges(
        sourceBmp: Bitmap,
        params: Map<String, String>,
        effectScale: Float
    ): XmlEffectExecutionResult {
        val raw = paramFloat(
            params,
            "feather",
            paramFloat(params, "radius", paramFloat(params, "smoothness", paramFloat(params, "strength", 0.25f)))
        )
        val r = ((if (raw <= 2.5f) raw * 20f else raw) * effectScale).roundToInt().coerceIn(1, 32)
        val w = sourceBmp.width
        val h = sourceBmp.height
        val alphaBlurred = boxBlurAlphaOnly(sourceBmp, r)
        val srcPixels = IntArray(w * h)
        val blurPixels = IntArray(w * h)
        sourceBmp.getPixels(srcPixels, 0, w, 0, 0, w, h)
        alphaBlurred.getPixels(blurPixels, 0, w, 0, 0, w, h)
        if (!alphaBlurred.isRecycled) alphaBlurred.recycle()

        for (i in srcPixels.indices) {
            val origA = (srcPixels[i] ushr 24) and 0xFF
            val blurredA = (blurPixels[i] ushr 24) and 0xFF
            val finalA = min(origA, blurredA)
            srcPixels[i] = (finalA shl 24) or (srcPixels[i] and 0x00FFFFFF)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(srcPixels, 0, w, 0, 0, w, h)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeSpinBlur(
        sourceBmp: Bitmap,
        params: Map<String, String>
    ): XmlEffectExecutionResult {
        val w = sourceBmp.width
        val h = sourceBmp.height
        val angleDeg = paramFloat(params, "angle", 12f).coerceIn(0f, 90f)
        if (angleDeg <= 0.05f) {
            return XmlEffectExecutionResult(sourceBmp, XmlEffectExecutionStatus.APPLIED)
        }
        val cxNorm = paramFloat(params, "cx", 0.5f).coerceIn(0f, 1f)
        val cyNorm = paramFloat(params, "cy", 0.5f).coerceIn(0f, 1f)
        val cx = cxNorm * w
        val cy = cyNorm * h
        val radSpan = Math.toRadians(angleDeg.toDouble())
        val samples = 11

        val src = IntArray(w * h)
        sourceBmp.getPixels(src, 0, w, 0, 0, w, h)
        val dst = IntArray(w * h)

        val cosList = DoubleArray(samples)
        val sinList = DoubleArray(samples)
        for (s in 0 until samples) {
            val a = -radSpan * 0.5 + radSpan * (s.toDouble() / (samples - 1).toDouble())
            cosList[s] = cos(a)
            sinList[s] = sin(a)
        }

        for (y in 0 until h) {
            val vy = y - cy
            val rowOff = y * w
            for (x in 0 until w) {
                val vx = x - cx
                var sumA = 0
                var sumR = 0
                var sumG = 0
                var sumB = 0
                for (s in 0 until samples) {
                    val sx = (cx + vx * cosList[s] - vy * sinList[s]).roundToInt().coerceIn(0, w - 1)
                    val sy = (cy + vx * sinList[s] + vy * cosList[s]).roundToInt().coerceIn(0, h - 1)
                    val p = src[sy * w + sx]
                    sumA += (p ushr 24) and 0xFF
                    sumR += (p ushr 16) and 0xFF
                    sumG += (p ushr 8) and 0xFF
                    sumB += p and 0xFF
                }
                dst[rowOff + x] = ((sumA / samples) shl 24) or
                    ((sumR / samples) shl 16) or
                    ((sumG / samples) shl 8) or
                    (sumB / samples)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, w, 0, 0, w, h)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeSmoothBevel(
        sourceBmp: Bitmap,
        params: Map<String, String>,
        effectScale: Float
    ): XmlEffectExecutionResult {
        val w = sourceBmp.width
        val h = sourceBmp.height
        val radius = paramFloat(params, "radius", paramFloat(params, "depth", 0.3f)).coerceIn(0.01f, 2f)
        val intensity = paramFloat(params, "intensity", paramFloat(params, "strength", 0.65f)).coerceIn(0f, 2f)
        val angleDeg = paramFloat(params, "angle", 45f)
        val rad = Math.toRadians(angleDeg.toDouble())
        val lx = cos(rad).toFloat()
        val ly = sin(rad).toFloat()

        val blurRad = (radius * 10f * effectScale).roundToInt().coerceIn(1, 16)
        val blurredAlphaBmp = boxBlurAlphaOnly(sourceBmp, blurRad)
        val srcPx = IntArray(w * h)
        val blurPx = IntArray(w * h)
        sourceBmp.getPixels(srcPx, 0, w, 0, 0, w, h)
        blurredAlphaBmp.getPixels(blurPx, 0, w, 0, 0, w, h)
        if (!blurredAlphaBmp.isRecycled) blurredAlphaBmp.recycle()

        for (y in 0 until h) {
            val yUp = max(0, y - 1)
            val yDn = min(h - 1, y + 1)
            for (x in 0 until w) {
                val idx = y * w + x
                val px = srcPx[idx]
                val alpha = (px ushr 24) and 0xFF
                if (alpha == 0) continue

                val xLt = max(0, x - 1)
                val xRt = min(w - 1, x + 1)
                val gx = (((blurPx[y * w + xRt] ushr 24) and 0xFF) - ((blurPx[y * w + xLt] ushr 24) and 0xFF)) / 255f
                val gy = (((blurPx[yDn * w + x] ushr 24) and 0xFF) - ((blurPx[yUp * w + x] ushr 24) and 0xFF)) / 255f
                val shade = (gx * lx + gy * ly) * intensity * 2.4f

                val r = (((px ushr 16) and 0xFF) + shade * 160f).roundToInt().coerceIn(0, 255)
                val g = (((px ushr 8) and 0xFF) + shade * 160f).roundToInt().coerceIn(0, 255)
                val b = ((px and 0xFF) + shade * 160f).roundToInt().coerceIn(0, 255)
                srcPx[idx] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(srcPx, 0, w, 0, 0, w, h)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeRoughenEdges(
        sourceBmp: Bitmap,
        params: Map<String, String>
    ): XmlEffectExecutionResult {
        val w = sourceBmp.width
        val h = sourceBmp.height
        val magnitude = paramFloat(params, "magnitude", paramFloat(params, "strength", 0.25f)).coerceIn(0f, 1f)
        if (magnitude <= 0.001f) return XmlEffectExecutionResult(sourceBmp, XmlEffectExecutionStatus.APPLIED)

        val px = IntArray(w * h)
        sourceBmp.getPixels(px, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        val maxDisp = (magnitude * 12f).coerceIn(1f, 18f)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val n = sin(x * 0.37 + y * 0.53) * cos(x * 0.19 - y * 0.41)
                val sx = (x + n * maxDisp).roundToInt().coerceIn(0, w - 1)
                val sy = (y + n * maxDisp).roundToInt().coerceIn(0, h - 1)
                val orig = px[y * w + x]
                val shiftedA = (px[sy * w + sx] ushr 24) and 0xFF
                out[y * w + x] = (shiftedA shl 24) or (orig and 0x00FFFFFF)
            }
        }
        val outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        outBmp.setPixels(out, 0, w, 0, 0, w, h)
        return XmlEffectExecutionResult(outBmp, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeColorAdjust(
        sourceBmp: Bitmap,
        params: Map<String, String>
    ): XmlEffectExecutionResult {
        val brightness = paramFloat(params, "brightness", 0f) * 120f
        val contrast = paramFloat(params, "contrast", 1f).coerceIn(0f, 3f)
        val sat = paramFloat(params, "saturation", 1f).coerceIn(0f, 3f)
        val satMatrix = ColorMatrix().apply { setSaturation(sat) }
        val t = (1f - contrast) * 128f + brightness
        val bcMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, t,
                0f, contrast, 0f, 0f, t,
                0f, 0f, contrast, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        satMatrix.postConcat(bcMatrix)
        val out = Bitmap.createBitmap(sourceBmp.width, sourceBmp.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(satMatrix)
        }
        Canvas(out).drawBitmap(sourceBmp, 0f, 0f, paint)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeVignette(
        sourceBmp: Bitmap,
        params: Map<String, String>
    ): XmlEffectExecutionResult {
        val w = sourceBmp.width
        val h = sourceBmp.height
        val size = paramFloat(params, "size", 0.5f).coerceIn(0.05f, 1.5f)
        val strength = paramFloat(params, "strength", paramFloat(params, "alpha", 0.6f)).coerceIn(0f, 1f)
        val colorInt = paramColor(params, "color", 0xFF000000L)
        val vr = Color.red(colorInt)
        val vg = Color.green(colorInt)
        val vb = Color.blue(colorInt)

        val px = IntArray(w * h)
        sourceBmp.getPixels(px, 0, w, 0, 0, w, h)
        val hw = w * 0.5f
        val hh = h * 0.5f
        for (y in 0 until h) {
            val ny = (y - hh) / hh.coerceAtLeast(1f)
            for (x in 0 until w) {
                val nx = (x - hw) / hw.coerceAtLeast(1f)
                val dist = sqrt(nx * nx + ny * ny)
                val vig = smoothstep(size * 0.45f, size * 1.15f, dist) * strength
                if (vig <= 0.001f) continue
                val idx = y * w + x
                val p = px[idx]
                val a = (p ushr 24) and 0xFF
                if (a == 0) continue
                val r = ((p ushr 16) and 0xFF)
                val g = ((p ushr 8) and 0xFF)
                val b = (p and 0xFF)
                val nr = (r + (vr - r) * vig).roundToInt().coerceIn(0, 255)
                val ng = (g + (vg - g) * vig).roundToInt().coerceIn(0, 255)
                val nb = (b + (vb - b) * vig).roundToInt().coerceIn(0, 255)
                px[idx] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED)
    }

    private fun executeNativeOutline(
        sourceBmp: Bitmap,
        params: Map<String, String>,
        effectScale: Float
    ): XmlEffectExecutionResult {
        val widthPx = (paramFloat(params, "outlineWidth", 6f) * effectScale).coerceIn(0.5f, 120f)
        val colorInt = paramColor(params, "accentColorArgb", 0xFF000000L)
        val pad = ceil((widthPx * 1.35f + 4f).toDouble()).toInt().coerceIn(0, 240)
        val outW = sourceBmp.width + pad * 2
        val outH = sourceBmp.height + pad * 2
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val alphaMask = sourceBmp.extractAlpha()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(colorInt, PorterDuff.Mode.SRC_IN)
        }
        val steps = 16
        for (i in 0 until steps) {
            val ang = (2.0 * PI * i) / steps
            c.drawBitmap(alphaMask, pad + (cos(ang) * widthPx).toFloat(), pad + (sin(ang) * widthPx).toFloat(), paint)
        }
        c.drawBitmap(sourceBmp, pad.toFloat(), pad.toFloat(), null)
        alphaMask.recycle()
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED, padPx = pad)
    }

    private fun executeNativeBackground(
        sourceBmp: Bitmap,
        params: Map<String, String>,
        effectScale: Float
    ): XmlEffectExecutionResult {
        val radiusPx = (paramFloat(params, "bgCornerRadius", 14f) * effectScale).coerceIn(0f, 160f)
        val bgPadPx = (paramFloat(params, "bgPadding", 12f) * effectScale).coerceIn(0f, 200f)
        val colorInt = paramColor(params, "accentColorArgb", 0xFF000000L)
        val pad = ceil((bgPadPx + 6f).toDouble()).toInt().coerceIn(0, 240)
        val outW = sourceBmp.width + pad * 2
        val outH = sourceBmp.height + pad * 2
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorInt }
        val rect = android.graphics.RectF(
            pad - bgPadPx,
            pad - bgPadPx,
            pad + sourceBmp.width + bgPadPx,
            pad + sourceBmp.height + bgPadPx
        )
        c.drawRoundRect(rect, radiusPx, radiusPx, bgPaint)
        c.drawBitmap(sourceBmp, pad.toFloat(), pad.toFloat(), null)
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED, padPx = pad)
    }

    private fun executeNativeDropShadow(
        sourceBmp: Bitmap,
        params: Map<String, String>,
        effectScale: Float
    ): XmlEffectExecutionResult {
        val thickness = paramFloat(params, "shadowThickness", paramFloat(params, "thickness", 8f)).coerceIn(0f, 60f) * effectScale
        val distance = paramFloat(params, "shadowDistance", paramFloat(params, "distance", 14f)).coerceIn(0f, 80f) * effectScale
        val angleDeg = paramFloat(params, "angle", 90f)
        val colorInt = paramColor(params, "shadowColorArgb", paramColor(params, "color", 0xFF000000L).toLong())
        val pad = ceil((thickness + distance * 1.2f + 8f).toDouble()).toInt().coerceIn(2, 240)
        val outW = sourceBmp.width + pad * 2
        val outH = sourceBmp.height + pad * 2
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val blur = (thickness * 0.65f + distance * 0.45f + 1.5f).coerceIn(1f, 80f)
        val ox = if (params.containsKey("angle")) (cos(Math.toRadians(angleDeg.toDouble())) * distance).toFloat() else 0f
        val oy = if (params.containsKey("angle")) (sin(Math.toRadians(angleDeg.toDouble())) * distance).toFloat() else 0f
        val alphaMask = sourceBmp.extractAlpha()
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(colorInt, PorterDuff.Mode.SRC_IN)
            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
        c.drawBitmap(alphaMask, pad + ox, pad + oy, p)
        c.drawBitmap(sourceBmp, pad.toFloat(), pad.toFloat(), null)
        alphaMask.recycle()
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED, padPx = pad)
    }

    private fun executeOuterGlow(
        sourceBmp: Bitmap,
        params: Map<String, String>,
        effectScale: Float
    ): XmlEffectExecutionResult {
        val size = paramFloat(params, "size", paramFloat(params, "strength", 18f)).coerceIn(1f, 100f) * effectScale
        val colorInt = paramColor(params, "color", 0xFFFFD54FL)
        val pad = ceil((size * 1.5f + 6f).toDouble()).toInt().coerceIn(2, 240)
        val out = Bitmap.createBitmap(sourceBmp.width + pad * 2, sourceBmp.height + pad * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val alphaMask = sourceBmp.extractAlpha()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(colorInt, PorterDuff.Mode.SRC_IN)
            maskFilter = BlurMaskFilter(size.coerceIn(1f, 96f), BlurMaskFilter.Blur.NORMAL)
        }
        c.drawBitmap(alphaMask, pad.toFloat(), pad.toFloat(), paint)
        c.drawBitmap(sourceBmp, pad.toFloat(), pad.toFloat(), null)
        alphaMask.recycle()
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED, padPx = pad)
    }

    private fun executeNativeExtrude3D(
        sourceBmp: Bitmap,
        params: Map<String, String>,
        effectScale: Float
    ): XmlEffectExecutionResult {
        val depth = (paramFloat(params, "threeDDepth", 20f) * effectScale).coerceIn(0f, 120f)
        val angleDeg = paramFloat(params, "threeDAngleDeg", 52f)
        val colorInt = paramColor(params, "threeDColorArgb", 0xFF1A1A1AL)
        val pad = ceil((depth + 8f).toDouble()).toInt().coerceIn(0, 240)
        val out = Bitmap.createBitmap(sourceBmp.width + pad * 2, sourceBmp.height + pad * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val rad = Math.toRadians(angleDeg.toDouble())
        val dx = cos(rad).toFloat()
        val dy = sin(rad).toFloat()
        val steps = ceil((depth / 2.5f).toDouble()).toInt().coerceIn(2, 28)
        val alphaMask = sourceBmp.extractAlpha()
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (i in steps downTo 1) {
            val t = i.toFloat() / steps.toFloat()
            val shaded = ColorUtils.blendARGB(colorInt, Color.BLACK, (0.2f + 0.5f * t).coerceIn(0f, 0.9f))
            p.colorFilter = PorterDuffColorFilter(shaded, PorterDuff.Mode.SRC_IN)
            c.drawBitmap(alphaMask, pad + dx * depth * t, pad + dy * depth * t, p)
        }
        c.drawBitmap(sourceBmp, pad.toFloat(), pad.toFloat(), null)
        alphaMask.recycle()
        return XmlEffectExecutionResult(out, XmlEffectExecutionStatus.APPLIED, padPx = pad)
    }

    /**
     * Best-effort GLSL fragment -> AGSL RuntimeShader transpiler for custom imported XMLs
     * that supply `<shader type="fragment">` without a mapped native operation.
     */
    private fun tryExecuteFragmentShader(
        sourceBmp: Bitmap,
        definition: XmlEffectDefinition,
        params: Map<String, String>
    ): XmlEffectExecutionResult {
        val glsl = definition.processing.fragmentShader
        if (glsl.contains("acLayerToScreen") || glsl.contains("acWorld") || glsl.contains("acProj")) {
            return XmlEffectExecutionResult(
                bitmap = sourceBmp,
                status = XmlEffectExecutionStatus.UNSUPPORTED,
                diagnosticMessage = "Effect '${definition.name}' depends on external 3D matrix uniforms not supported by 2D Android RuntimeShader."
            )
        }

        val transpiled = transpileGlslFragmentToAgsl(glsl, definition) ?: return XmlEffectExecutionResult(
            bitmap = sourceBmp,
            status = XmlEffectExecutionStatus.UNSUPPORTED,
            diagnosticMessage = "Effect '${definition.name}' uses shader syntax unsupported by Android RuntimeShader."
        )

        val gpuBitmap = runRuntimeShader(sourceBmp, transpiled) { shader ->
            shader.setFloatUniform("uRes", sourceBmp.width.toFloat(), sourceBmp.height.toFloat())
            for (c in definition.controls) {
                when (c) {
                    is XmlEffectControlSpec.SliderSpec -> {
                        val v = params[c.id]?.toFloatOrNull() ?: c.defaultValue
                        runCatching { shader.setFloatUniform(c.id, v) }
                    }
                    is XmlEffectControlSpec.ColorSpec -> {
                        val argb = XmlEffectDefinition.parseArgbHex(params[c.id], c.defaultArgb).toInt()
                        runCatching { shader.setColorUniform(c.id, argb) }
                    }
                    is XmlEffectControlSpec.SelectorSpec -> {
                        val v = params[c.id]?.toFloatOrNull() ?: c.defaultValue.toFloatOrNull() ?: 0f
                        runCatching { shader.setFloatUniform(c.id, v) }
                    }
                    is XmlEffectControlSpec.SwitchSpec -> {
                        val v = if (params[c.id].equals("true", true)) 1f else 0f
                        runCatching { shader.setFloatUniform(c.id, v) }
                    }
                    else -> Unit
                }
            }
            for ((k, v) in definition.hiddenFloats) {
                runCatching { shader.setFloatUniform(k, v) }
            }
        }

        return if (gpuBitmap != null) {
            XmlEffectExecutionResult(gpuBitmap, XmlEffectExecutionStatus.APPLIED)
        } else {
            XmlEffectExecutionResult(
                bitmap = sourceBmp,
                status = XmlEffectExecutionStatus.UNSUPPORTED,
                diagnosticMessage = "Effect '${definition.name}' fragment shader could not compile on this runtime."
            )
        }
    }

    internal fun transpileGlslFragmentToAgsl(glsl: String, def: XmlEffectDefinition): String? {
        if (glsl.isBlank()) return null
        val uniformDecls = StringBuilder().apply {
            appendLine("uniform shader inputImg_texture;")
            appendLine("uniform float2 uRes;")
            for (c in def.controls) {
                when (c) {
                    is XmlEffectControlSpec.SliderSpec -> appendLine("uniform float ${c.id};")
                    is XmlEffectControlSpec.SelectorSpec -> appendLine("uniform float ${c.id};")
                    is XmlEffectControlSpec.SwitchSpec -> appendLine("uniform float ${c.id};")
                    is XmlEffectControlSpec.ColorSpec -> appendLine("layout(color) uniform half4 ${c.id};")
                    else -> Unit
                }
            }
            for (k in def.hiddenFloats.keys) {
                appendLine("uniform float $k;")
            }
        }

        var body = glsl
            .replace("highp ", "")
            .replace("mediump ", "")
            .replace("lowp ", "")
            .replace("vec2", "float2")
            .replace("vec3", "float3")
            .replace("vec4", "float4")
            .replace("mat2", "float2x2")
            .replace("mat3", "float3x3")
            .replace("mat4", "float4x4")
            .replace("acScreenNorm.st", "(fragCoord / uRes)")
            .replace("acScreenNorm", "(fragCoord / uRes)")
            .replace("getTexSize(inputImg.size)", "uRes")
            .replace(Regex("texture2DCv\\(\\s*([A-Za-z0-9_]+)\\.texture\\s*,")) {
                "inputImg_texture.eval(uRes *"
            }
            .replace(Regex("saturate\\(([^;]+)\\)")) {
                "clamp(${it.groupValues[1]}, 0.0, 1.0)"
            }
            .replace("void main()", "half4 main(float2 fragCoord)")
            .replace(Regex("gl_FragColor\\s*=\\s*([^;]+);")) {
                "return half4(${it.groupValues[1]});"
            }

        if (!body.contains("half4 main(float2 fragCoord)")) return null
        // Scale UV argument passed to eval(uRes * ...) safely inside simple expressions
        body = body.replace("inputImg_texture.eval(uRes * (fragCoord / uRes))", "inputImg_texture.eval(fragCoord)")

        return uniformDecls.toString() + "\n" + body
    }

    private fun runRuntimeShader(
        sourceBmp: Bitmap,
        agslCode: String,
        bindUniforms: (RuntimeShader) -> Unit
    ): Bitmap? {
        return runCatching {
            val shader = RuntimeShader(agslCode)
            val inputShader = android.graphics.BitmapShader(
                sourceBmp,
                Shader.TileMode.CLAMP,
                Shader.TileMode.CLAMP
            )
            if (agslCode.contains("inputShader")) {
                shader.setInputShader("inputShader", inputShader)
            }
            if (agslCode.contains("inputImg_texture")) {
                shader.setInputShader("inputImg_texture", inputShader)
            }
            bindUniforms(shader)
            val out = Bitmap.createBitmap(sourceBmp.width, sourceBmp.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.shader = shader
                blendMode = AndroidBlendMode.SRC
            }
            canvas.drawRect(0f, 0f, sourceBmp.width.toFloat(), sourceBmp.height.toFloat(), paint)
            out
        }.getOrNull()
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val denom = (edge1 - edge0).let { if (abs(it) < 0.0001f) 0.0001f else it }
        val t = ((x - edge0) / denom).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun boxBlurAlphaOnly(src: Bitmap, radius: Int): Bitmap {
        val cleanSrc = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val px = IntArray(src.width * src.height)
        src.getPixels(px, 0, src.width, 0, 0, src.width, src.height)
        for (i in px.indices) {
            px[i] = px[i] and (0xFF shl 24)
        }
        cleanSrc.setPixels(px, 0, src.width, 0, 0, src.width, src.height)
        val res = boxBlurBitmap(cleanSrc, radius)
        cleanSrc.recycle()
        return res
    }

    internal fun boxBlurBitmap(src: Bitmap, radius: Int): Bitmap {
        val r = radius.coerceIn(0, 48)
        if (r <= 0) return src.copy(Bitmap.Config.ARGB_8888, false)
        val w = src.width
        val h = src.height
        val pix = IntArray(w * h)
        src.getPixels(pix, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        val window = r * 2 + 1

        // Horizontal pass
        for (y in 0 until h) {
            val rowOff = y * w
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (k in -r..r) {
                val p = pix[rowOff + k.coerceIn(0, w - 1)]
                sa += (p ushr 24) and 0xFF
                sr += (p ushr 16) and 0xFF
                sg += (p ushr 8) and 0xFF
                sb += p and 0xFF
            }
            for (x in 0 until w) {
                tmp[rowOff + x] = ((sa / window) shl 24) or
                    ((sr / window) shl 16) or
                    ((sg / window) shl 8) or
                    (sb / window)
                val outIdx = rowOff + (x - r).coerceIn(0, w - 1)
                val inIdx = rowOff + (x + r + 1).coerceIn(0, w - 1)
                val pOut = pix[outIdx]
                val pIn = pix[inIdx]
                sa += ((pIn ushr 24) and 0xFF) - ((pOut ushr 24) and 0xFF)
                sr += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                sg += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                sb += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }

        // Vertical pass
        val out = IntArray(w * h)
        for (x in 0 until w) {
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (k in -r..r) {
                val p = tmp[k.coerceIn(0, h - 1) * w + x]
                sa += (p ushr 24) and 0xFF
                sr += (p ushr 16) and 0xFF
                sg += (p ushr 8) and 0xFF
                sb += p and 0xFF
            }
            for (y in 0 until h) {
                out[y * w + x] = ((sa / window) shl 24) or
                    ((sr / window) shl 16) or
                    ((sg / window) shl 8) or
                    (sb / window)
                val pOut = tmp[(y - r).coerceIn(0, h - 1) * w + x]
                val pIn = tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                sa += ((pIn ushr 24) and 0xFF) - ((pOut ushr 24) and 0xFF)
                sr += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                sg += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                sb += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, w, 0, 0, w, h)
        return bmp
    }
}
