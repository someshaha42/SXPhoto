package com.example.effects.engine

import android.content.Context
import android.graphics.Color
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.ThreeDColorMode
import com.example.model.ThreeDStyleType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class EmbossPresetConfig(
    val version: Int = 1,
    val outline: OutlineEffectSpec = OutlineEffectSpec(),
    val threeD: ThreeDEffectSpec = ThreeDEffectSpec()
)

@Serializable
data class OutlineEffectSpec(
    val id: String = "outline",
    val label: String = "Outline",
    val reverseLabel: String = "Reverse Outline",
    val defaultWidth: Float = 4.0f,
    val minWidth: Float = 0.0f,
    val maxWidth: Float = 28.0f,
    val reverseMinWidth: Float = 0.5f,
    val reverseMaxWidth: Float = 40.0f,
    val widthPresets: List<Float> = listOf(2.0f, 4.0f, 8.0f, 14.0f, 22.0f),
    val outerRingSteps: Int = 16,
    val innerRingSteps: Int = 8,
    val innerRingRatio: Float = 0.55f
)

@Serializable
data class ThreeDEffectSpec(
    val id: String = "three_d",
    val label: String = "3D",
    val defaultType: String = "EXTRUDE",
    val defaultDepth: Float = 14.0f,
    val minDepth: Float = 0.0f,
    val maxDepth: Float = 60.0f,
    val maxRenderDepth: Float = 140.0f,
    val defaultAngleDeg: Float = 45.0f,
    val angleWrapPeriod: Float = 360.0f,
    val anglePresets: List<Float> = listOf(30.0f, 45.0f, 90.0f, 135.0f, 225.0f, 315.0f),
    val defaultDarken: Float = 0.45f,
    val minDarken: Float = 0.0f,
    val maxDarken: Float = 1.0f,
    val defaultPerspective: Float = 0.35f,
    val minPerspective: Float = 0.0f,
    val maxPerspective: Float = 1.0f,
    val perspectiveShrinkFactor: Float = 0.36f,
    val minPerspectiveScale: Float = 0.45f,
    val defaultOpacity: Float = 1.0f,
    val minOpacity: Float = 0.0f,
    val maxOpacity: Float = 1.0f,
    val defaultRimWidth: Float = 0.0f,
    val minRimWidth: Float = 0.0f,
    val maxRimWidth: Float = 14.0f,
    val rimSteps: Int = 12,
    val stackedMinSteps: Int = 3,
    val stackedMaxSteps: Int = 14,
    val blurredMinSteps: Int = 4,
    val blurredMaxSteps: Int = 10,
    val solidMinSteps: Int = 4,
    val solidMaxSteps: Int = 36
)

@Serializable
data class ShadowPresetConfig(
    val version: Int = 1,
    val shadow: ShadowEffectSpec = ShadowEffectSpec()
)

@Serializable
data class ShadowEffectSpec(
    val id: String = "shadow",
    val label: String = "Shadow",
    val defaultThickness: Float = 4.0f,
    val minThickness: Float = 0.0f,
    val maxThickness: Float = 40.0f,
    val defaultDistance: Float = 6.0f,
    val minDistance: Float = 0.0f,
    val maxDistance: Float = 60.0f,
    val defaultColorHex: String = "#FF000000",
    val outerBlurDistanceMultiplier: Float = 0.85f,
    val outerBlurBasePx: Float = 1.2f,
    val minBlurPx: Float = 0.8f,
    val maxOuterBlurPx: Float = 120.0f,
    val outerSpreadDistanceMultiplier: Float = 0.22f,
    val innerShadowDistanceThreshold: Float = 4.0f,
    val innerBlurDistanceMultiplier: Float = 0.36f,
    val innerBlurBasePx: Float = 1.0f,
    val maxInnerBlurPx: Float = 60.0f,
    val innerAlphaRatio: Float = 0.62f
)

@Serializable
data class BlurPresetConfig(
    val version: Int = 1,
    val threeDBlur: ThreeDBlurSpec = ThreeDBlurSpec(),
    val reverseBackground: ReverseBackgroundBlurSpec = ReverseBackgroundBlurSpec(),
    val glow: GlowBlurSpec = GlowBlurSpec()
)

@Serializable
data class ThreeDBlurSpec(
    val defaultBlur: Float = 0.0f,
    val minBlur: Float = 0.0f,
    val maxUiBlur: Float = 24.0f,
    val maxRenderBlur: Float = 45.0f,
    val maxClampedBlurPx: Float = 60.0f,
    val shadow3DMinBlur: Float = 3.5f,
    val activeThreshold: Float = 0.5f
)

@Serializable
data class ReverseBackgroundBlurSpec(
    val cornerSmoothFactor: Float = 0.35f,
    val maxCornerSmoothPx: Float = 24.0f,
    val alphaThresholdSlope: Float = 14.0f,
    val alphaThresholdBias: Float = -1540.0f,
    val smoothActiveThresholdPx: Float = 1.2f
)

@Serializable
data class GlowBlurSpec(
    val spreadMax: Float = 100.0f,
    val sizeMax: Float = 100.0f,
    val padBlurMultiplier: Float = 1.45f
)

@Serializable
data class ColorPresetConfig(
    val version: Int = 1,
    val background: BackgroundEffectSpec = BackgroundEffectSpec(),
    val palette: PaletteEffectSpec = PaletteEffectSpec()
)

@Serializable
data class BackgroundEffectSpec(
    val id: String = "background",
    val label: String = "Background",
    val reverseLabel: String = "Reverse Background",
    val defaultCornerRadius: Float = 14.0f,
    val minCornerRadius: Float = 0.0f,
    val maxCornerRadius: Float = 48.0f,
    val defaultPadding: Float = 12.0f,
    val minPadding: Float = 0.0f,
    val maxPadding: Float = 48.0f,
    val reverseMinPadding: Float = 2.0f,
    val reverseMaxPadding: Float = 240.0f
)

@Serializable
data class PaletteEffectSpec(
    val contrastLuminanceThreshold: Int = 128,
    val defaultAccentColorHex: String = "#FF000000",
    val defaultLightFallbackHex: String = "#FFFFFFFF",
    val defaultThreeDPrimaryHex: String = "#FF1A1A1A",
    val defaultThreeDGradientEndHex: String = "#FF0A3D91",
    val defaultThreeDRimHex: String = "#FFFFFFFF",
    val defaultShadowHex: String = "#FF000000",
    val defaultThreeDColorMode: String = "AUTO",
    val swatches: List<String> = listOf(
        "#FF000000",
        "#FFFFFFFF",
        "#FFFF3B30",
        "#FFFF9500",
        "#FFFFCC00",
        "#FF34C759",
        "#FF00C7BE",
        "#FF30B0C7",
        "#FF007AFF",
        "#FF5856D6",
        "#FFAF52DE",
        "#FFFF2D55",
        "#FF8E8E93"
    )
)

/**
 * Central JSON-backed registry for all Outline Tab effects (`emboss.json`, `shadow.json`,
 * `blur.json`, `color.json`). Loads from Android assets (`presets/`) or local project
 * filesystem (`effects/presets/`) for JVM/Robolectric tests, with safe immutable fallbacks.
 */
object EffectRegistry {
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Volatile
    var emboss: EmbossPresetConfig = EmbossPresetConfig()
        private set

    @Volatile
    var shadow: ShadowPresetConfig = ShadowPresetConfig()
        private set

    @Volatile
    var blur: BlurPresetConfig = BlurPresetConfig()
        private set

    @Volatile
    var color: ColorPresetConfig = ColorPresetConfig()
        private set

    @Volatile
    var isInitializedFromPresets: Boolean = false
        private set

    fun init(context: Context? = null) {
        synchronized(this) {
            var loadedAny = false
            readPresetJson(context, "emboss.json")?.let { raw ->
                runCatching { jsonParser.decodeFromString<EmbossPresetConfig>(raw) }.getOrNull()?.let {
                    emboss = it
                    loadedAny = true
                }
            }
            readPresetJson(context, "shadow.json")?.let { raw ->
                runCatching { jsonParser.decodeFromString<ShadowPresetConfig>(raw) }.getOrNull()?.let {
                    shadow = it
                    loadedAny = true
                }
            }
            readPresetJson(context, "blur.json")?.let { raw ->
                runCatching { jsonParser.decodeFromString<BlurPresetConfig>(raw) }.getOrNull()?.let {
                    blur = it
                    loadedAny = true
                }
            }
            readPresetJson(context, "color.json")?.let { raw ->
                runCatching { jsonParser.decodeFromString<ColorPresetConfig>(raw) }.getOrNull()?.let {
                    color = it
                    loadedAny = true
                }
            }
            isInitializedFromPresets = loadedAny
        }
    }

    private fun readPresetJson(context: Context?, fileName: String): String? {
        if (context != null) {
            runCatching {
                context.assets.open("presets/$fileName").bufferedReader().use { it.readText() }
            }.getOrNull()?.let { return it }
        }
        val candidates = listOf(
            File("effects/presets/$fileName"),
            File("../effects/presets/$fileName")
        )
        for (file in candidates) {
            if (file.exists() && file.isFile) {
                runCatching { file.readText() }.getOrNull()?.let { return it }
            }
        }
        return null
    }

    fun parseHexArgb(hex: String?, fallback: Long): Long {
        if (hex.isNullOrBlank()) return fallback
        return runCatching {
            Color.parseColor(hex.trim()).toLong() and 0xFFFFFFFFL
        }.getOrDefault(fallback)
    }

    fun swatchArgbList(): List<Long> {
        return color.palette.swatches.mapNotNull { hex ->
            runCatching { Color.parseColor(hex.trim()).toLong() and 0xFFFFFFFFL }.getOrNull()
        }.distinct().ifEmpty {
            listOf(0xFF000000L, 0xFFFFFFFFL)
        }
    }

    fun defaultThreeDType(): ThreeDStyleType =
        runCatching { ThreeDStyleType.valueOf(emboss.threeD.defaultType) }
            .getOrDefault(ThreeDStyleType.EXTRUDE)

    fun defaultThreeDColorMode(): ThreeDColorMode =
        runCatching { ThreeDColorMode.valueOf(color.palette.defaultThreeDColorMode) }
            .getOrDefault(ThreeDColorMode.AUTO)

    fun defaultAccentFor(current: LayerAccentStyle, mode: LayerAccentMode): LayerAccentStyle {
        val pal = color.palette
        val accentColor = parseHexArgb(pal.defaultAccentColorHex, 0xFF000000L)
        val threeDPrimary = parseHexArgb(pal.defaultThreeDPrimaryHex, 0xFF1A1A1AL)
        val threeDEnd = parseHexArgb(pal.defaultThreeDGradientEndHex, 0xFF0A3D91L)
        val threeDRim = parseHexArgb(pal.defaultThreeDRimHex, 0xFFFFFFFFL)
        val shadowColor = parseHexArgb(shadow.shadow.defaultColorHex, 0xFF000000L)
        return when (mode) {
            LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> {
                val preserveReverse = mode == LayerAccentMode.REVERSE_OUTLINE || current.isReverseActive(LayerAccentMode.OUTLINE)
                val nextMode = if (preserveReverse) LayerAccentMode.REVERSE_OUTLINE else LayerAccentMode.OUTLINE
                current.copy(
                    mode = nextMode,
                    outlineWidth = emboss.outline.defaultWidth,
                    accentColorArgb = if (current.accentColorArgb != 0L) current.accentColorArgb else accentColor
                )
            }
            LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> {
                val preserveReverse = mode == LayerAccentMode.REVERSE_BACKGROUND || current.isReverseActive(LayerAccentMode.BACKGROUND)
                val nextMode = if (preserveReverse) LayerAccentMode.REVERSE_BACKGROUND else LayerAccentMode.BACKGROUND
                current.copy(
                    mode = nextMode,
                    bgCornerRadius = color.background.defaultCornerRadius,
                    bgPadding = color.background.defaultPadding,
                    bgPaddingLeft = null,
                    bgPaddingRight = null,
                    bgPaddingTop = null,
                    bgPaddingBottom = null
                )
            }
            LayerAccentMode.THREE_D -> {
                val td = emboss.threeD
                current.copy(
                    mode = LayerAccentMode.THREE_D,
                    threeDType = defaultThreeDType(),
                    threeDColorMode = defaultThreeDColorMode(),
                    threeDDepth = td.defaultDepth,
                    threeDAngleDeg = td.defaultAngleDeg,
                    threeDDarken = td.defaultDarken,
                    threeDPerspective = td.defaultPerspective,
                    threeDOpacity = td.defaultOpacity,
                    threeDBlur = blur.threeDBlur.defaultBlur,
                    threeDRimWidth = td.defaultRimWidth,
                    threeDColorArgb = threeDPrimary,
                    threeDGradientEndArgb = threeDEnd,
                    threeDRimColorArgb = threeDRim
                )
            }
            LayerAccentMode.SHADOW -> current.copy(
                mode = LayerAccentMode.SHADOW,
                shadowThickness = shadow.shadow.defaultThickness,
                shadowDistance = shadow.shadow.defaultDistance,
                shadowColorArgb = shadowColor
            )
            LayerAccentMode.NONE -> current
        }
    }

    fun resetThreeD(current: LayerAccentStyle): LayerAccentStyle {
        val td = emboss.threeD
        val pal = color.palette
        return current.copy(
            mode = LayerAccentMode.THREE_D,
            threeDType = defaultThreeDType(),
            threeDColorMode = defaultThreeDColorMode(),
            threeDDepth = td.defaultDepth,
            threeDAngleDeg = td.defaultAngleDeg,
            threeDDarken = td.defaultDarken,
            threeDPerspective = td.defaultPerspective,
            threeDOpacity = td.defaultOpacity,
            threeDBlur = blur.threeDBlur.defaultBlur,
            threeDRimWidth = td.defaultRimWidth,
            threeDColorArgb = parseHexArgb(pal.defaultThreeDPrimaryHex, 0xFF1A1A1AL),
            threeDGradientEndArgb = parseHexArgb(pal.defaultThreeDGradientEndHex, 0xFF0A3D91L),
            threeDRimColorArgb = parseHexArgb(pal.defaultThreeDRimHex, 0xFFFFFFFFL)
        )
    }

    fun resetBackgroundPadding(current: LayerAccentStyle): LayerAccentStyle {
        val keepReverse = current.isReverseActive(LayerAccentMode.BACKGROUND)
        return current.copy(
            mode = if (keepReverse) LayerAccentMode.REVERSE_BACKGROUND else LayerAccentMode.BACKGROUND,
            bgPadding = color.background.defaultPadding,
            bgPaddingLeft = null,
            bgPaddingRight = null,
            bgPaddingTop = null,
            bgPaddingBottom = null
        )
    }
}
