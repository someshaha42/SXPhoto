package com.example.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.roundToInt

@Serializable
data class CanvasDimensions(
    val isCustom: Boolean = false,
    val ratioWidth: Int = 1,
    val ratioHeight: Int = 1,
    val exportWidth: Int = 1080,
    val exportHeight: Int = 1080
) {
    val label: String
        get() = "$ratioWidth:$ratioHeight"

    val ratioFloat: Float
        get() = ratioWidth.coerceAtLeast(1).toFloat() / ratioHeight.coerceAtLeast(1).toFloat()

    val pixelLabel: String
        get() = "${exportWidth}x${exportHeight}"

    companion object {
        val SQUARE_1_1 = CanvasDimensions(
            isCustom = false,
            ratioWidth = 1,
            ratioHeight = 1,
            exportWidth = 1080,
            exportHeight = 1080
        )

        val LANDSCAPE_16_9 = CanvasDimensions(
            isCustom = false,
            ratioWidth = 16,
            ratioHeight = 9,
            exportWidth = 1920,
            exportHeight = 1080
        )

        val PORTRAIT_4_5 = CanvasDimensions(
            isCustom = false,
            ratioWidth = 4,
            ratioHeight = 5,
            exportWidth = 1080,
            exportHeight = 1350
        )

        val PORTRAIT_9_16 = CanvasDimensions(
            isCustom = false,
            ratioWidth = 9,
            ratioHeight = 16,
            exportWidth = 1080,
            exportHeight = 1920
        )

        fun fromRatioInput(raw: String): CanvasDimensions? {
            val parts = raw.trim()
                .replace('/', ':')
                .replace('x', ':')
                .replace('X', ':')
                .split(':')
                .mapNotNull { it.trim().toFloatOrNull() }
            if (parts.size != 2) return null
            val rwRaw = parts[0]
            val rhRaw = parts[1]
            if (rwRaw <= 0f || rhRaw <= 0f) return null

            val scaleToInt = if (rwRaw % 1f != 0f || rhRaw % 1f != 0f) 100f else 1f
            val intW = (rwRaw * scaleToInt).roundToInt().coerceAtLeast(1)
            val intH = (rhRaw * scaleToInt).roundToInt().coerceAtLeast(1)
            val divisor = gcd(intW, intH)
            val rw = (intW / divisor).coerceAtLeast(1)
            val rh = (intH / divisor).coerceAtLeast(1)

            val (expW, expH) = computeExportPixelsFromRatio(rw, rh)
            return CanvasDimensions(
                isCustom = !(rw == 1 && rh == 1),
                ratioWidth = rw,
                ratioHeight = rh,
                exportWidth = expW,
                exportHeight = expH
            )
        }

        fun fromPixelInput(raw: String): CanvasDimensions? {
            val parts = raw.trim()
                .split(Regex("[xX×*,\\s]+"))
                .mapNotNull { it.trim().toIntOrNull() }
            if (parts.size != 2) return null
            val w = parts[0].coerceIn(64, 8192)
            val h = parts[1].coerceIn(64, 8192)
            if (parts[0] <= 0 || parts[1] <= 0) return null

            val divisor = gcd(w, h)
            val rw = (w / divisor).coerceAtLeast(1)
            val rh = (h / divisor).coerceAtLeast(1)
            return CanvasDimensions(
                isCustom = !(rw == 1 && rh == 1 && w == 1080 && h == 1080),
                ratioWidth = rw,
                ratioHeight = rh,
                exportWidth = w,
                exportHeight = h
            )
        }

        fun computeExportPixelsFromRatio(rw: Int, rh: Int): Pair<Int, Int> {
            val baseShort = 1080
            val ratio = rw.toDouble() / rh.toDouble()
            val (w, h) = if (rw >= rh) {
                (baseShort * ratio).roundToInt() to baseShort
            } else {
                baseShort to (baseShort / ratio).roundToInt()
            }
            val maxDim = 4096
            return if (w > maxDim || h > maxDim) {
                val scale = maxDim.toDouble() / maxOf(w, h)
                (w * scale).roundToInt().coerceAtLeast(64) to (h * scale).roundToInt().coerceAtLeast(64)
            } else {
                w.coerceAtLeast(64) to h.coerceAtLeast(64)
            }
        }

        private fun gcd(a: Int, b: Int): Int {
            var x = kotlin.math.abs(a)
            var y = kotlin.math.abs(b)
            while (y != 0) {
                val t = x % y
                x = y
                y = t
            }
            return x.coerceAtLeast(1)
        }
    }
}

@Serializable
enum class EmojiSourceMode(val label: String) {
    SYSTEM("System"),
    APPLICATION("Application")
}

enum class HorizontalAlignOption(val label: String) {
    LEFT("Align Left"),
    CENTER("Align Center"),
    RIGHT("Align Right")
}

@Serializable
enum class TextCaseMode {
    LOWERCASE,
    UPPERCASE,
    TITLE_CASE;

    fun next(): TextCaseMode = when (this) {
        LOWERCASE -> UPPERCASE
        UPPERCASE -> TITLE_CASE
        TITLE_CASE -> LOWERCASE
    }
}

object TextCaseTransformer {
    fun apply(text: String, mode: TextCaseMode): String {
        return when (mode) {
            TextCaseMode.LOWERCASE -> text.lowercase()
            TextCaseMode.UPPERCASE -> text.uppercase()
            TextCaseMode.TITLE_CASE -> toTitleCaseWords(text)
        }
    }

    private fun toTitleCaseWords(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        var capitalizeNext = true
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (Character.isLetter(cp)) {
                val mapped = if (capitalizeNext) {
                    Character.toTitleCase(cp)
                } else {
                    Character.toLowerCase(cp)
                }
                sb.appendCodePoint(mapped)
                capitalizeNext = false
            } else {
                sb.appendCodePoint(cp)
                if (Character.isWhitespace(cp) || cp == '-'.code || cp == '/'.code || cp == '_'.code) {
                    capitalizeNext = true
                } else if (!Character.isDigit(cp) && cp != '\''.code && cp != '\u2019'.code) {
                    capitalizeNext = true
                }
            }
            i += charCount
        }
        return sb.toString()
    }
}

@Serializable
data class HslTargetAdjustment(
    val targetHueDeg: Float,
    val hueShiftDeg: Float = 0f,
    val saturationShift: Float = 0f
)

@Serializable
data class ImageAdjustments(
    val exposure: Float = 0f,     // -1f..1f
    val contrast: Float = 0f,     // -1f..1f
    val saturation: Float = 0f,   // -1f..1f
    val hue: Float = 0f,          // -180f..180f
    val vibrance: Float = 0f,     // -1f..1f
    val sharpness: Float = 0f,    // 0f..1f
    val vignette: Float = 0f,     // 0f..1f
    val brightness: Float = 0f,   // -1f..1f
    val warmth: Float = 0f,       // -1f..1f
    val hslAdjustments: List<HslTargetAdjustment> = emptyList()
) {
    fun hasHslTargets(): Boolean = hslAdjustments.any {
        kotlin.math.abs(it.hueShiftDeg) > 0.01f || kotlin.math.abs(it.saturationShift) > 0.01f
    }

    fun isIdentity(): Boolean {
        return exposure == 0f &&
            contrast == 0f &&
            saturation == 0f &&
            hue == 0f &&
            vibrance == 0f &&
            sharpness == 0f &&
            vignette == 0f &&
            brightness == 0f &&
            warmth == 0f &&
            !hasHslTargets()
    }
}

@Serializable
data class ImageCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    fun isFull(): Boolean = left <= 0.001f && top <= 0.001f && right >= 0.999f && bottom >= 0.999f

    fun normalized(): ImageCropRect {
        val l = left.coerceIn(0f, 0.98f)
        val t = top.coerceIn(0f, 0.98f)
        val r = right.coerceIn((l + 0.02f).coerceAtMost(1f), 1f)
        val b = bottom.coerceIn((t + 0.02f).coerceAtMost(1f), 1f)
        return ImageCropRect(l, t, r, b)
    }

    fun normalizedTight(minSpan: Float = 0.005f): ImageCropRect {
        val span = minSpan.coerceIn(0.001f, 0.5f)
        val l = left.coerceIn(0f, 1f - span)
        val t = top.coerceIn(0f, 1f - span)
        val r = right.coerceIn((l + span).coerceAtMost(1f), 1f)
        val b = bottom.coerceIn((t + span).coerceAtMost(1f), 1f)
        return ImageCropRect(l, t, r, b)
    }
}

@Serializable
enum class ImageCropShape {
    RECTANGLE,
    CIRCLE
}

@Serializable
data class Layer3DTransform(
    val positionZ: Float = 0f,
    val rotationXDeg: Float = 0f,
    val rotationYDeg: Float = 0f,
    val skewXDeg: Float = 0f,
    val skewYDeg: Float = 0f
) {
    fun isIdentity(): Boolean =
        positionZ == 0f && rotationXDeg == 0f && rotationYDeg == 0f && skewXDeg == 0f && skewYDeg == 0f
}

@Serializable
enum class LayerBlendMode(val label: String) {
    NORMAL("Normal"),
    MULTIPLY("Multiply"),
    SCREEN("Screen"),
    OVERLAY("Overlay"),
    DARKEN("Darken"),
    LIGHTEN("Lighten"),
    ADD("Add"),
    DIFFERENCE("Difference")
}

@Serializable
enum class LayerAccentMode(val label: String) {
    NONE("None"),
    OUTLINE("Outline"),
    REVERSE_OUTLINE("Reverse Outline"),
    BACKGROUND("Background"),
    REVERSE_BACKGROUND("Reverse Background"),
    THREE_D("3D"),
    SHADOW("Shadow")
}

@Serializable
enum class ThreeDStyleType(val label: String) {
    EXTRUDE("Oblique"),
    PERSPECTIVE("Perspective"),
    SHADOW_3D("3D Shadow"),
    STACKED("Stacked")
}

@Serializable
enum class ThreeDColorMode(val label: String) {
    AUTO("Auto"),
    SOLID("Color"),
    GRADIENT("Gradient")
}

@Serializable
data class CanvasFitSnapshot(
    val mode: String,
    val prevScale: Float,
    val prevOffsetXNorm: Float,
    val prevOffsetYNorm: Float
)

@Serializable
data class LayerAccentStyle(
    val mode: LayerAccentMode = LayerAccentMode.NONE,
    val enabledEffects: Set<LayerAccentMode> = emptySet(),
    val configuredEffects: Set<LayerAccentMode> = emptySet(),
    val outlineEnabled: Boolean = true,
    val bgEnabled: Boolean = true,
    val threeDEnabled: Boolean = true,
    val shadowEnabled: Boolean = true,
    val outlineWidth: Float = 4f,
    val accentColorArgb: Long = 0xFF000000L,
    val accentOpacity: Float = 1f,
    val bgCornerRadius: Float = 14f,
    val bgPadding: Float = 12f,
    val bgPaddingLeft: Float? = null,
    val bgPaddingRight: Float? = null,
    val bgPaddingTop: Float? = null,
    val bgPaddingBottom: Float? = null,
    val threeDType: ThreeDStyleType = ThreeDStyleType.EXTRUDE,
    val threeDColorMode: ThreeDColorMode = ThreeDColorMode.SOLID,
    val threeDDepth: Float = 20f,
    val threeDAngleDeg: Float = 52f,
    val threeDDarken: Float = 0.25f,
    val threeDColorArgb: Long = 0xFF1A1A1AL,
    val threeDGradientEndArgb: Long = 0xFF000000L,
    val threeDOpacity: Float = 1f,
    val threeDBlur: Float = 0f,
    val threeDPerspective: Float = 0.40f,
    val threeDRimWidth: Float = 0f,
    val threeDRimColorArgb: Long = 0xFF000000L,
    val shadowColorArgb: Long = 0xFF000000L,
    val shadowThickness: Float = 8f,
    val shadowDistance: Float = 14f
) {
    val effectiveBgPaddingLeft: Float get() = bgPaddingLeft ?: bgPadding
    val effectiveBgPaddingRight: Float get() = bgPaddingRight ?: bgPadding
    val effectiveBgPaddingTop: Float get() = bgPaddingTop ?: bgPadding
    val effectiveBgPaddingBottom: Float get() = bgPaddingBottom ?: bgPadding

    private fun canonicalMode(target: LayerAccentMode): LayerAccentMode = when (target) {
        LayerAccentMode.REVERSE_OUTLINE -> LayerAccentMode.OUTLINE
        LayerAccentMode.REVERSE_BACKGROUND -> LayerAccentMode.BACKGROUND
        else -> target
    }

    fun isModeToggleEnabled(target: LayerAccentMode): Boolean = when (target) {
        LayerAccentMode.NONE -> false
        LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> outlineEnabled
        LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> bgEnabled
        LayerAccentMode.THREE_D -> threeDEnabled
        LayerAccentMode.SHADOW -> shadowEnabled
    }

    /**
     * Returns all effect modes currently active on the layer.
     * Supports simultaneous multi-effect stacking when [enabledEffects] is populated,
     * while preserving legacy single-mode callers where only [mode] is passed.
     */
    fun effectiveEnabledEffects(): Set<LayerAccentMode> {
        if (enabledEffects.isNotEmpty()) {
            return enabledEffects.filterTo(LinkedHashSet()) { isModeToggleEnabled(it) }
        }
        return if (mode != LayerAccentMode.NONE && isModeToggleEnabled(mode)) {
            setOf(mode)
        } else {
            emptySet()
        }
    }

    fun isEffectActive(target: LayerAccentMode): Boolean {
        val canon = canonicalMode(target)
        if (canon == LayerAccentMode.NONE) return false
        return effectiveEnabledEffects().any { canonicalMode(it) == canon }
    }

    fun isActiveModeEnabled(): Boolean = if (mode == LayerAccentMode.NONE) false else isEffectActive(mode)

    fun isEnabled(): Boolean = effectiveEnabledEffects().isNotEmpty()

    private fun setToggleFlag(target: LayerAccentMode, enabled: Boolean): LayerAccentStyle = when (target) {
        LayerAccentMode.NONE -> this
        LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> copy(outlineEnabled = enabled)
        LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> copy(bgEnabled = enabled)
        LayerAccentMode.THREE_D -> copy(threeDEnabled = enabled)
        LayerAccentMode.SHADOW -> copy(shadowEnabled = enabled)
    }

    fun withEffectEnabled(target: LayerAccentMode, enabled: Boolean): LayerAccentStyle {
        val canon = canonicalMode(target)
        if (canon == LayerAccentMode.NONE) return this
        val currentActive = effectiveEnabledEffects().map { canonicalMode(it) }.toMutableSet()
        if (enabled) {
            currentActive.add(canon)
        } else {
            currentActive.remove(canon)
        }
        return setToggleFlag(canon, enabled).copy(
            enabledEffects = currentActive,
            configuredEffects = configuredEffects + canon
        )
    }

    fun withActiveModeEnabled(enabled: Boolean): LayerAccentStyle =
        if (mode == LayerAccentMode.NONE) this else withEffectEnabled(mode, enabled)

    fun openEffectTab(
        tabMode: LayerAccentMode,
        initializeDefaults: (LayerAccentStyle) -> LayerAccentStyle
    ): LayerAccentStyle {
        val canon = canonicalMode(tabMode)
        if (canon == LayerAccentMode.NONE) return this
        val seedConfigured = if (configuredEffects.isEmpty()) {
            val initial = effectiveEnabledEffects().mapTo(LinkedHashSet()) { canonicalMode(it) }
            if (mode != LayerAccentMode.NONE) initial.add(canonicalMode(mode))
            initial
        } else {
            configuredEffects
        }
        val isFirstOpen = canon !in seedConfigured
        return if (isFirstOpen) {
            val baseActive = effectiveEnabledEffects().map { canonicalMode(it) }.toMutableSet()
            baseActive.add(canon)
            initializeDefaults(this).setToggleFlag(canon, true).copy(
                mode = canon,
                enabledEffects = baseActive,
                configuredEffects = seedConfigured + canon
            )
        } else {
            val baseReopen = copy(
                mode = canon,
                configuredEffects = seedConfigured + canon
            )
            if (canon == LayerAccentMode.OUTLINE && baseReopen.outlineWidth <= 0.05f) {
                baseReopen.copy(outlineWidth = 6f)
            } else {
                baseReopen
            }
        }
    }

    fun overlayEffectFrom(
        source: LayerAccentStyle,
        targetMode: LayerAccentMode
    ): LayerAccentStyle {
        val canon = canonicalMode(targetMode)
        if (canon == LayerAccentMode.NONE) return this
        val copiedParams = when (canon) {
            LayerAccentMode.OUTLINE -> copy(
                outlineWidth = source.outlineWidth,
                accentColorArgb = source.accentColorArgb,
                accentOpacity = source.accentOpacity
            )
            LayerAccentMode.BACKGROUND -> copy(
                accentColorArgb = source.accentColorArgb,
                accentOpacity = source.accentOpacity,
                bgCornerRadius = source.bgCornerRadius,
                bgPadding = source.bgPadding,
                bgPaddingLeft = source.bgPaddingLeft,
                bgPaddingRight = source.bgPaddingRight,
                bgPaddingTop = source.bgPaddingTop,
                bgPaddingBottom = source.bgPaddingBottom
            )
            LayerAccentMode.THREE_D -> copy(
                threeDType = source.threeDType,
                threeDColorMode = source.threeDColorMode,
                threeDDepth = source.threeDDepth,
                threeDAngleDeg = source.threeDAngleDeg,
                threeDDarken = source.threeDDarken,
                threeDColorArgb = source.threeDColorArgb,
                threeDGradientEndArgb = source.threeDGradientEndArgb,
                threeDOpacity = source.threeDOpacity,
                threeDBlur = source.threeDBlur,
                threeDPerspective = source.threeDPerspective,
                threeDRimWidth = source.threeDRimWidth,
                threeDRimColorArgb = source.threeDRimColorArgb
            )
            LayerAccentMode.SHADOW -> copy(
                shadowColorArgb = source.shadowColorArgb,
                shadowThickness = source.shadowThickness,
                shadowDistance = source.shadowDistance
            )
            else -> this
        }
        return copiedParams.withEffectEnabled(canon, source.isEffectActive(canon)).copy(mode = canon)
    }

    fun resetEffectTab(
        tabMode: LayerAccentMode,
        applyDefaults: (LayerAccentStyle) -> LayerAccentStyle
    ): LayerAccentStyle {
        val canon = canonicalMode(tabMode)
        if (canon == LayerAccentMode.NONE) return this
        val wasEnabled = isEffectActive(canon)
        val baseActive = effectiveEnabledEffects().map { canonicalMode(it) }.toMutableSet()
        if (wasEnabled) baseActive.add(canon) else baseActive.remove(canon)
        return applyDefaults(this).setToggleFlag(canon, wasEnabled).copy(
            mode = canon,
            enabledEffects = baseActive,
            configuredEffects = configuredEffects + canon
        )
    }
}

@Serializable
data class LayerEffectStyle(
    val strokeColorArgb: Long = 0xFFFFFFFFL,
    val strokeWidth: Float = 0f,
    val glowEnabled: Boolean = false,
    val glowColorArgb: Long = 0xFFFDFF57L,
    val glowSpread: Float = 26f,
    val glowSize: Float = 20f,
    val accent: LayerAccentStyle = LayerAccentStyle(),
    val preset: TextStylePreset = TextStylePreset.NONE
) {
    fun hasEffects(): Boolean = strokeWidth > 0.01f || glowEnabled || accent.isEnabled() || preset != TextStylePreset.NONE
}

@Serializable
data class LayerFillStyle(
    val fillColorArgb: Long? = null,
    val fillMediaUri: String? = null,
    val fillMediaOffsetX: Float = 0f,
    val fillMediaOffsetY: Float = 0f,
    val fillMediaScale: Float = 1f,
    val fillMediaRotationDeg: Float = 0f,
    val fillMediaEnabled: Boolean = true,
    val fillMediaOpacity: Float = 1f
) {
    fun hasActiveTexture(): Boolean = fillMediaEnabled && !fillMediaUri.isNullOrBlank()
    fun hasFill(): Boolean = fillColorArgb != null || hasActiveTexture()
}

@Serializable
enum class TextStylePreset(val label: String) {
    NONE("None"),
    GLOW("Glow"),
    DREAMY("Dreamy"),
    AURA("Aura"),
    RADIATE("Radiate"),
    BLAZE("Blaze"),
    NEON("Neon"),
    DIGITAL("Digital"),
    HALO("Halo"),
    SPARKLE("Sparkle"),
    TWINKLE("Twinkle"),
    ARCH("Arch"),
    WAVE("Wave"),
    WHIRL("Whirl"),
    FISHEYE("Fisheye"),
    BLOCK_OFFSET("Block Offset"),
    OFFSET_3D("3D Offset"),
    KNOCKOUT_3D("3D Knockout"),
    CHROMATIC("Chromatic"),
    TV_GLITCH("TV Glitch"),
    BLACK_OFFSET("Black Offset"),
    HARD_SHADOW("Hard Shadow"),
    SOFT_SHADOW("Soft Shadow"),
    COLOR_OFFSET("Color Offset"),
    LIGHTSPEED("Lightspeed"),
    ANGLE("Angle"),
    TILT("Tilt"),
    TRANSPARENT("Transparent"),
    KNOCKOUT("Knockout"),
    RETRO("Retro"),
    TOON("Toon"),
    VARSITY("Varsity"),
    DOODLE("Doodle"),
    BOLD_BLEED("Bold Bleed"),
    CHROME("Chrome"),
    CLASSIC_CHROM("Classic Chrome"),
    LIQUID_METAL("Liquid Metal"),
    CANDY_CHROME("Candy Chrome"),
    BALLOON("Balloon"),
    BEVEL("Bevel"),
    GLASS("Glass"),
    PLASTIC("Plastic"),
    ENGRAVED("Engraved"),
    RAINBOW("Rainbow"),
    GRADIENT("Gradient"),
    PINCH("Pinch"),
    CUBE("Cube"),
    STOP_MOTION("Stop Motion"),
    ART_PROJECT("Art Project"),
    CRT_SCREEN("CRT Screen"),
    RETRO_SCREEN("Retro Screen"),
    BLUR("Blur"),
    FUZZY("Fuzzy"),
    REFRACT("Refract"),
    HALFTONE("Halftone"),
    MARBLED("Marbled"),
    STATIC("Static"),
    PIXEL("Pixel"),
    CRINKLE("Crinkle"),
    DISTORTED("Distorted"),
    HEARTTHROB("Heartthrob"),
    SHIMMER("Shimmer"),
    FILM_SCHOOL("Film School"),
    GIDDY("Giddy");

    val id: String get() = name.lowercase()

    companion object {
        fun fromId(id: String): TextStylePreset? {
            return entries.find { it.name.lowercase() == id.lowercase() }
        }
    }
}

@Serializable
enum class BackgroundMode(val label: String) {
    TRANSPARENT("Transparent"),
    COLOR("Color"),
    GRADIENT("Gradient"),
    IMAGE("Image")
}

@Serializable
data class BackgroundConfig(
    val mode: BackgroundMode = BackgroundMode.TRANSPARENT,
    val imageUriString: String? = null,
    val solidColorArgb: Long = 0xFFFFFFFF,
    val gradientStartArgb: Long = 0xFFFFFFFF,
    val gradientEndArgb: Long = 0xFF000000,
    val gradientAngleDeg: Float = 0f,
    val checkerboardPreviewEnabled: Boolean = false,
    val checkerboardOpacity: Float = 1f
)

val EditorLayer.flipH: Boolean get() = flipHorizontal
val EditorLayer.flipV: Boolean get() = flipVertical


@Serializable
enum class TextAlignOption(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right")
}

@Serializable
sealed interface EditorLayer {
    val id: String
    val name: String
    val offsetXNorm: Float
    val offsetYNorm: Float
    val scale: Float
    val stretchX: Float
    val stretchY: Float
    val flipHorizontal: Boolean
    val flipVertical: Boolean
    val rotationDeg: Float
    val opacity: Float
    val visible: Boolean
    val locked: Boolean
    val transform3D: Layer3DTransform
    val crop: ImageCropRect
    val cropShape: ImageCropShape
    val liveCrop: ImageCropRect
    val blendMode: LayerBlendMode
    val fillStyle: LayerFillStyle
    val effectStyle: LayerEffectStyle
    val cropEnabled: Boolean
    val fitSnapshot: CanvasFitSnapshot?
    val eraseMaskUri: String?

    val effectiveLiveCrop: ImageCropRect
        get() = if (cropEnabled) liveCrop else ImageCropRect()

    fun withBaseTransform(
        offsetXNorm: Float = this.offsetXNorm,
        offsetYNorm: Float = this.offsetYNorm,
        scale: Float = this.scale,
        stretchX: Float = this.stretchX,
        stretchY: Float = this.stretchY,
        flipHorizontal: Boolean = this.flipHorizontal,
        flipVertical: Boolean = this.flipVertical,
        rotationDeg: Float = this.rotationDeg,
        opacity: Float = this.opacity,
        visible: Boolean = this.visible,
        locked: Boolean = this.locked
    ): EditorLayer

    fun withExtraTransforms(
        transform3D: Layer3DTransform = this.transform3D
    ): EditorLayer

    fun withUniversalCrop(
        crop: ImageCropRect = this.crop,
        cropShape: ImageCropShape = this.cropShape
    ): EditorLayer

    fun withLiveCrop(
        liveCrop: ImageCropRect = this.liveCrop
    ): EditorLayer

    fun withFilterStyle(
        blendMode: LayerBlendMode = this.blendMode,
        fillStyle: LayerFillStyle = this.fillStyle,
        effectStyle: LayerEffectStyle = this.effectStyle
    ): EditorLayer

    fun withEffectToggles(
        cropEnabled: Boolean = this.cropEnabled,
        fitSnapshot: CanvasFitSnapshot? = this.fitSnapshot
    ): EditorLayer

    fun withEraseMask(eraseMaskUri: String?): EditorLayer
}

@Serializable
@SerialName("image")
data class ImageLayer(
    override val id: String = UUID.randomUUID().toString(),
    override val name: String = "Photo",
    val uriString: String,
    val originalWidth: Int,
    val originalHeight: Int,
    val adjustments: ImageAdjustments = ImageAdjustments(),
    override val crop: ImageCropRect = ImageCropRect(),
    override val cropShape: ImageCropShape = ImageCropShape.RECTANGLE,
    val tintColorArgb: Long? = null,
    override val offsetXNorm: Float = 0f,
    override val offsetYNorm: Float = 0f,
    override val scale: Float = 1f,
    override val stretchX: Float = 1f,
    override val stretchY: Float = 1f,
    override val flipHorizontal: Boolean = false,
    override val flipVertical: Boolean = false,
    override val rotationDeg: Float = 0f,
    override val opacity: Float = 1f,
    override val visible: Boolean = true,
    override val locked: Boolean = false,
    override val transform3D: Layer3DTransform = Layer3DTransform(),
    override val liveCrop: ImageCropRect = ImageCropRect(),
    override val blendMode: LayerBlendMode = LayerBlendMode.NORMAL,
    override val fillStyle: LayerFillStyle = LayerFillStyle(),
    override val effectStyle: LayerEffectStyle = LayerEffectStyle(),
    override val cropEnabled: Boolean = true,
    override val fitSnapshot: CanvasFitSnapshot? = null,
    val originalBeforeBgRemoveUri: String? = null,
    val isDrawingLayer: Boolean = false,
    val vectorStrokes: List<com.example.draw.VectorDrawingStroke> = emptyList(),
    override val eraseMaskUri: String? = null
) : EditorLayer {
    override fun withBaseTransform(
        offsetXNorm: Float,
        offsetYNorm: Float,
        scale: Float,
        stretchX: Float,
        stretchY: Float,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
        rotationDeg: Float,
        opacity: Float,
        visible: Boolean,
        locked: Boolean
    ) = copy(
        offsetXNorm = offsetXNorm,
        offsetYNorm = offsetYNorm,
        scale = scale,
        stretchX = stretchX,
        stretchY = stretchY,
        flipHorizontal = flipHorizontal,
        flipVertical = flipVertical,
        rotationDeg = rotationDeg,
        opacity = opacity,
        visible = visible,
        locked = locked
    )

    override fun withExtraTransforms(
        transform3D: Layer3DTransform
    ) = copy(transform3D = transform3D)

    override fun withUniversalCrop(crop: ImageCropRect, cropShape: ImageCropShape) =
        copy(crop = crop, cropShape = cropShape)

    override fun withLiveCrop(liveCrop: ImageCropRect) =
        copy(liveCrop = liveCrop)

    override fun withFilterStyle(
        blendMode: LayerBlendMode,
        fillStyle: LayerFillStyle,
        effectStyle: LayerEffectStyle
    ) = copy(blendMode = blendMode, fillStyle = fillStyle, effectStyle = effectStyle)

    override fun withEffectToggles(
        cropEnabled: Boolean,
        fitSnapshot: CanvasFitSnapshot?
    ) = copy(
        cropEnabled = cropEnabled,
        fitSnapshot = fitSnapshot
    )

    override fun withEraseMask(eraseMaskUri: String?): EditorLayer =
        copy(eraseMaskUri = eraseMaskUri)
}

@Serializable
@SerialName("text")
data class TextLayer(
    override val id: String = UUID.randomUUID().toString(),
    override val name: String = "Text",
    val text: String = "New Text",
    val fontId: String = "system:default",
    val fontSizeSp: Float = 36f,
    val colorArgb: Long = 0xFFFFFFFF,
    val strokeColorArgb: Long = 0xFF000000,
    val strokeWidth: Float = 0f,
    val glowEnabled: Boolean = false,
    val glowColorArgb: Long = 0xFFFDFF57,
    val glowSpread: Float = 26f,
    val glowSize: Float = 20f,
    val letterSpacing: Float = 0f,
    val wordSpacing: Float = 0f,
    val spacingEnabled: Boolean = true,
    val lineSpacingMultiplier: Float = 1.0f,
    val align: TextAlignOption = TextAlignOption.CENTER,
    val explicitAlign: TextAlignOption? = null,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val isStrikethrough: Boolean = false,
    val textCaseMode: TextCaseMode? = null,
    val preCaseText: String? = null,
    val bgPillEnabled: Boolean = false,
    val bgPillColorArgb: Long = 0xAA161B26,
    val wrapWidthNorm: Float? = null,
    val accent: LayerAccentStyle = LayerAccentStyle(),
    val preset: TextStylePreset = TextStylePreset.NONE,
    override val offsetXNorm: Float = 0f,
    override val offsetYNorm: Float = 0f,
    override val scale: Float = 1f,
    override val stretchX: Float = 1f,
    override val stretchY: Float = 1f,
    override val flipHorizontal: Boolean = false,
    override val flipVertical: Boolean = false,
    override val rotationDeg: Float = 0f,
    override val opacity: Float = 1f,
    override val visible: Boolean = true,
    override val locked: Boolean = false,
    override val transform3D: Layer3DTransform = Layer3DTransform(),
    override val crop: ImageCropRect = ImageCropRect(),
    override val cropShape: ImageCropShape = ImageCropShape.RECTANGLE,
    override val liveCrop: ImageCropRect = ImageCropRect(),
    override val blendMode: LayerBlendMode = LayerBlendMode.NORMAL,
    override val fillStyle: LayerFillStyle = LayerFillStyle(),
    override val cropEnabled: Boolean = true,
    override val fitSnapshot: CanvasFitSnapshot? = null,
    override val eraseMaskUri: String? = null
) : EditorLayer {
    val effectiveLetterSpacing: Float
        get() = if (spacingEnabled) letterSpacing else 0f

    val effectiveWordSpacing: Float
        get() = if (spacingEnabled) wordSpacing else 0f

    override val effectStyle: LayerEffectStyle
        get() = LayerEffectStyle(
            strokeColorArgb = strokeColorArgb,
            strokeWidth = strokeWidth,
            glowEnabled = glowEnabled,
            glowColorArgb = glowColorArgb,
            glowSpread = glowSpread,
            glowSize = glowSize,
            accent = accent,
            preset = preset
        )

    override fun withBaseTransform(
        offsetXNorm: Float,
        offsetYNorm: Float,
        scale: Float,
        stretchX: Float,
        stretchY: Float,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
        rotationDeg: Float,
        opacity: Float,
        visible: Boolean,
        locked: Boolean
    ) = copy(
        offsetXNorm = offsetXNorm,
        offsetYNorm = offsetYNorm,
        scale = scale,
        stretchX = stretchX,
        stretchY = stretchY,
        flipHorizontal = flipHorizontal,
        flipVertical = flipVertical,
        rotationDeg = rotationDeg,
        opacity = opacity,
        visible = visible,
        locked = locked
    )

    override fun withExtraTransforms(
        transform3D: Layer3DTransform
    ) = copy(transform3D = transform3D)

    override fun withUniversalCrop(crop: ImageCropRect, cropShape: ImageCropShape) =
        copy(crop = crop, cropShape = cropShape)

    override fun withLiveCrop(liveCrop: ImageCropRect) =
        copy(liveCrop = liveCrop)

    override fun withFilterStyle(
        blendMode: LayerBlendMode,
        fillStyle: LayerFillStyle,
        effectStyle: LayerEffectStyle
    ) = copy(
        blendMode = blendMode,
        fillStyle = fillStyle,
        strokeColorArgb = effectStyle.strokeColorArgb,
        strokeWidth = effectStyle.strokeWidth,
        glowEnabled = effectStyle.glowEnabled,
        glowColorArgb = effectStyle.glowColorArgb,
        glowSpread = effectStyle.glowSpread,
        glowSize = effectStyle.glowSize,
        accent = effectStyle.accent,
        preset = effectStyle.preset
    )

    override fun withEffectToggles(
        cropEnabled: Boolean,
        fitSnapshot: CanvasFitSnapshot?
    ) = copy(
        cropEnabled = cropEnabled,
        fitSnapshot = fitSnapshot
    )

    override fun withEraseMask(eraseMaskUri: String?): EditorLayer =
        copy(eraseMaskUri = eraseMaskUri)

    fun withTextWrapWidth(wrapWidthNorm: Float?): TextLayer = copy(wrapWidthNorm = wrapWidthNorm)
}

@Serializable
@SerialName("group")
data class GroupLayer(
    override val id: String = UUID.randomUUID().toString(),
    override val name: String = "Group",
    val children: List<EditorLayer> = emptyList(),
    val isExpanded: Boolean = false,
    override val offsetXNorm: Float = 0f,
    override val offsetYNorm: Float = 0f,
    override val scale: Float = 1f,
    override val stretchX: Float = 1f,
    override val stretchY: Float = 1f,
    override val flipHorizontal: Boolean = false,
    override val flipVertical: Boolean = false,
    override val rotationDeg: Float = 0f,
    override val opacity: Float = 1f,
    override val visible: Boolean = true,
    override val locked: Boolean = false,
    override val transform3D: Layer3DTransform = Layer3DTransform(),
    override val crop: ImageCropRect = ImageCropRect(),
    override val cropShape: ImageCropShape = ImageCropShape.RECTANGLE,
    override val liveCrop: ImageCropRect = ImageCropRect(),
    override val blendMode: LayerBlendMode = LayerBlendMode.NORMAL,
    override val fillStyle: LayerFillStyle = LayerFillStyle(),
    override val effectStyle: LayerEffectStyle = LayerEffectStyle(),
    override val cropEnabled: Boolean = true,
    override val fitSnapshot: CanvasFitSnapshot? = null,
    override val eraseMaskUri: String? = null
) : EditorLayer {
    override fun withBaseTransform(
        offsetXNorm: Float,
        offsetYNorm: Float,
        scale: Float,
        stretchX: Float,
        stretchY: Float,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
        rotationDeg: Float,
        opacity: Float,
        visible: Boolean,
        locked: Boolean
    ) = copy(
        offsetXNorm = offsetXNorm,
        offsetYNorm = offsetYNorm,
        scale = scale,
        stretchX = stretchX,
        stretchY = stretchY,
        flipHorizontal = flipHorizontal,
        flipVertical = flipVertical,
        rotationDeg = rotationDeg,
        opacity = opacity,
        visible = visible,
        locked = locked
    )

    override fun withExtraTransforms(
        transform3D: Layer3DTransform
    ) = copy(transform3D = transform3D)

    override fun withUniversalCrop(crop: ImageCropRect, cropShape: ImageCropShape) =
        copy(crop = crop, cropShape = cropShape)

    override fun withLiveCrop(liveCrop: ImageCropRect) =
        copy(liveCrop = liveCrop)

    override fun withFilterStyle(
        blendMode: LayerBlendMode,
        fillStyle: LayerFillStyle,
        effectStyle: LayerEffectStyle
    ) = copy(blendMode = blendMode, fillStyle = fillStyle, effectStyle = effectStyle)

    override fun withEffectToggles(
        cropEnabled: Boolean,
        fitSnapshot: CanvasFitSnapshot?
    ) = copy(
        cropEnabled = cropEnabled,
        fitSnapshot = fitSnapshot
    )

    override fun withEraseMask(eraseMaskUri: String?): EditorLayer =
        copy(eraseMaskUri = eraseMaskUri)
}

enum class ExportImageFormat(val label: String, val ext: String, val mimeType: String) {
    PNG("PNG", "png", "image/png"),
    JPG("JPG", "jpg", "image/jpeg")
}

enum class ExportCropMode(val label: String) {
    MANUAL("Manual"),
    AUTOMATIC("Automatic")
}

enum class ExportResolutionPreset(val label: String) {
    RES_5K("5K"),
    RES_4K("Default"),
    RES_2K("2K"),
    CUSTOM("Custom")
}

@Serializable
data class ProjectDocument(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Untitled Project",
    val canvas: CanvasDimensions = CanvasDimensions.SQUARE_1_1,
    val background: BackgroundConfig = BackgroundConfig(),
    val layers: List<EditorLayer> = emptyList(),
    val selectedLayerId: String? = null,
    val selectionOrder: List<String> = emptyList(),
    val emojiSourceMode: EmojiSourceMode = EmojiSourceMode.SYSTEM,
    val appEmojiFontId: String? = null
) {
    val effectiveSelectionOrder: List<String>
        get() = if (selectionOrder.isNotEmpty()) selectionOrder else listOfNotNull(selectedLayerId)
}
