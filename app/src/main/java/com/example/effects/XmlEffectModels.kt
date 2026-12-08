package com.example.effects

import com.example.model.AppliedXmlEffect
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.ThreeDColorMode
import com.example.model.ThreeDStyleType
import kotlinx.serialization.Serializable

enum class XmlEffectSource {
    BUILT_IN,
    IMPORTED
}

enum class XmlValueFormat {
    PERCENT,
    PERCENT_DIRECT,
    DEGREES,
    INTEGER,
    FLOAT
}

enum class XmlSelectorStyle {
    CHIPS,
    DROPDOWN,
    RADIO
}

data class XmlSelectorChoice(
    val label: String,
    val value: String
)

sealed interface XmlEffectControlSpec {
    val visibleWhen: String?

    data class SliderSpec(
        val id: String,
        val label: String,
        val defaultValue: Float,
        val minValue: Float,
        val maxValue: Float,
        val step: Float = 0f,
        val wrapPeriod: Float? = null,
        val format: XmlValueFormat = XmlValueFormat.PERCENT,
        val preservePositiveDefault: Boolean = false,
        val autoEnableThreshold: Float? = null,
        val resetButton: Boolean = false,
        val resetLabel: String = "Reset",
        val resetTestTag: String? = null,
        val presets: List<Float> = emptyList(),
        val presetTagPrefix: String? = null,
        val isSpinnerStyle: Boolean = false,
        val multiplier: Float = 1f,
        val logScale: Float = 1f,
        override val visibleWhen: String? = null,
        val testTag: String? = null
    ) : XmlEffectControlSpec

    data class ColorSpec(
        val id: String,
        val label: String,
        val smallLabel: Boolean = false,
        val defaultArgb: Long,
        val hasAlpha: Boolean = true,
        val eyedropperTargetName: String? = null,
        override val visibleWhen: String? = null,
        val testTagPrefix: String? = null
    ) : XmlEffectControlSpec

    data class SelectorSpec(
        val id: String,
        val label: String,
        val defaultValue: String,
        val style: XmlSelectorStyle = XmlSelectorStyle.CHIPS,
        val equalWidth: Boolean = false,
        val choices: List<XmlSelectorChoice>,
        override val visibleWhen: String? = null,
        val testTagPrefix: String? = null
    ) : XmlEffectControlSpec

    data class SwitchSpec(
        val id: String,
        val label: String,
        val defaultValue: Boolean,
        override val visibleWhen: String? = null,
        val testTag: String? = null
    ) : XmlEffectControlSpec

    data class PointSpec(
        val id: String,
        val label: String,
        val defaultX: Float = 0f,
        val defaultY: Float = 0f,
        val minValue: Float = -500f,
        val maxValue: Float = 500f,
        override val visibleWhen: String? = null,
        val testTag: String? = null
    ) : XmlEffectControlSpec

    data class XyzSpec(
        val id: String,
        val label: String,
        val defaultX: Float = 0f,
        val defaultY: Float = 0f,
        val defaultZ: Float = 0f,
        val minValue: Float = -1000f,
        val maxValue: Float = 1000f,
        val step: Float = 1f,
        val isRotation: Boolean = false,
        override val visibleWhen: String? = null,
        val testTag: String? = null
    ) : XmlEffectControlSpec

    data class GradientPreviewSpec(
        val id: String,
        val startParam: String,
        val endParam: String,
        override val visibleWhen: String? = null,
        val testTag: String? = null
    ) : XmlEffectControlSpec

    data class TipSpec(
        val text: String,
        override val visibleWhen: String? = null
    ) : XmlEffectControlSpec

    data class SectionSpec(
        val text: String,
        override val visibleWhen: String? = null
    ) : XmlEffectControlSpec

    data class ActionSpec(
        val id: String,
        val type: String,
        val label: String,
        override val visibleWhen: String? = null,
        val testTag: String? = null
    ) : XmlEffectControlSpec
}

data class XmlProcessingPass(
    val target: String? = null,
    val effectRef: String? = null,
    val blend: String? = null
)

data class XmlTextureParam(
    val id: String,
    val srcType: String
)

data class XmlProcessingSpec(
    val engine: String = "native",
    val operation: String = "",
    val zOrder: String = "",
    val passes: List<XmlProcessingPass> = emptyList(),
    val fragmentShader: String = "",
    val vertexShader: String = "",
    val script: String = "",
    val uniforms: Map<String, String> = emptyMap()
)

data class XmlEffectDefinition(
    val name: String,
    val description: String = "",
    val category: String = "effects",
    val tab: String = "Outline",
    val tags: List<String> = emptyList(),
    val source: XmlEffectSource = XmlEffectSource.BUILT_IN,
    val fileName: String,
    val xmlPath: String,
    val thumbnailPath: String? = null,
    val controls: List<XmlEffectControlSpec> = emptyList(),
    val hiddenFloats: Map<String, Float> = emptyMap(),
    val textures: List<XmlTextureParam> = emptyList(),
    val processing: XmlProcessingSpec = XmlProcessingSpec(),
    val importedAtMillis: Long = 0L,
    val rawXml: String = ""
) {
    val fileStem: String
        get() = fileName.substringBeforeLast('.')

    val builtInOutlineMode: LayerAccentMode?
        get() = when (processing.operation.lowercase()) {
            "outline_contour", "outline", "outline_stroke" -> LayerAccentMode.OUTLINE
            "contour_background", "background", "outline_background" -> LayerAccentMode.BACKGROUND
            "extrude_3d", "three_d", "3d" -> LayerAccentMode.THREE_D
            "soft_shadow", "shadow", "outline_shadow" -> LayerAccentMode.SHADOW
            else -> null
        }

    fun defaultParamValues(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((k, v) in hiddenFloats) {
            out[k] = v.toString()
        }
        for (c in controls) {
            when (c) {
                is XmlEffectControlSpec.SliderSpec -> out.putIfAbsent(c.id, c.defaultValue.toString())
                is XmlEffectControlSpec.ColorSpec -> out.putIfAbsent(c.id, formatArgbHex(c.defaultArgb))
                is XmlEffectControlSpec.SelectorSpec -> out.putIfAbsent(c.id, c.defaultValue)
                is XmlEffectControlSpec.SwitchSpec -> out.putIfAbsent(c.id, c.defaultValue.toString())
                is XmlEffectControlSpec.PointSpec -> out.putIfAbsent(c.id, "${c.defaultX},${c.defaultY}")
                is XmlEffectControlSpec.XyzSpec -> out.putIfAbsent(c.id, "${c.defaultX},${c.defaultY},${c.defaultZ}")
                is XmlEffectControlSpec.GradientPreviewSpec,
                is XmlEffectControlSpec.TipSpec,
                is XmlEffectControlSpec.SectionSpec,
                is XmlEffectControlSpec.ActionSpec -> Unit
            }
        }
        return out
    }

    fun resolveAppliedParams(applied: AppliedXmlEffect?): Map<String, String> {
        val merged = defaultParamValues().toMutableMap()
        if (applied != null) {
            merged.putAll(applied.params)
        }
        return merged
    }

    companion object {
        fun formatArgbHex(argb: Long): String {
            return String.format("#%08X", argb.toInt())
        }

        fun parseArgbHex(raw: String?, fallback: Long = 0xFF000000L): Long {
            val cleaned = raw?.trim().orEmpty()
            if (cleaned.isEmpty()) return fallback
            val hex = cleaned.removePrefix("#")
            return try {
                when (hex.length) {
                    6 -> (0xFF000000L or hex.toLong(16)) and 0xFFFFFFFFL
                    8 -> hex.toLong(16) and 0xFFFFFFFFL
                    3 -> {
                        val r = hex[0].digitToInt(16) * 17
                        val g = hex[1].digitToInt(16) * 17
                        val b = hex[2].digitToInt(16) * 17
                        (0xFF000000L or ((r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong())) and 0xFFFFFFFFL
                    }
                    else -> fallback
                }
            } catch (_: Throwable) {
                fallback
            }
        }

        fun evaluateVisibleWhen(expr: String?, values: Map<String, String>): Boolean {
            val raw = expr?.trim().orEmpty()
            if (raw.isEmpty()) return true
            val ops = listOf("==", "!=", ">=", "<=", ">", "<")
            val op = ops.firstOrNull { raw.contains(it) } ?: return true
            val idx = raw.indexOf(op)
            val key = raw.substring(0, idx).trim()
            val rhs = raw.substring(idx + op.length).trim()
            val lhs = values[key]?.trim().orEmpty()
            return when (op) {
                "==" -> lhs.equals(rhs, ignoreCase = true)
                "!=" -> !lhs.equals(rhs, ignoreCase = true)
                ">" -> (lhs.toFloatOrNull() ?: 0f) > (rhs.toFloatOrNull() ?: 0f)
                "<" -> (lhs.toFloatOrNull() ?: 0f) < (rhs.toFloatOrNull() ?: 0f)
                ">=" -> (lhs.toFloatOrNull() ?: 0f) >= (rhs.toFloatOrNull() ?: 0f)
                "<=" -> (lhs.toFloatOrNull() ?: 0f) <= (rhs.toFloatOrNull() ?: 0f)
                else -> true
            }
        }

        /**
         * Reads XML parameter values from an existing [LayerAccentStyle] for seamless backward compatibility
         * with built-in Outline/Background/3D/Shadow XMLs.
         */
        fun accentToParamMap(effect: XmlEffectDefinition, accent: LayerAccentStyle): Map<String, String> {
            val base = effect.defaultParamValues().toMutableMap()
            when (effect.builtInOutlineMode) {
                LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> {
                    base["outlineWidth"] = accent.outlineWidth.toString()
                    base["accentColorArgb"] = formatArgbHex(accent.accentColorArgb)
                    base["accentOpacity"] = accent.accentOpacity.toString()
                }
                LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> {
                    base["bgCornerRadius"] = accent.bgCornerRadius.toString()
                    base["bgPadding"] = accent.bgPadding.toString()
                    base["accentColorArgb"] = formatArgbHex(accent.accentColorArgb)
                    base["accentOpacity"] = accent.accentOpacity.toString()
                }
                LayerAccentMode.THREE_D -> {
                    base["threeDType"] = accent.threeDType.name
                    base["threeDColorMode"] = accent.threeDColorMode.name
                    base["threeDDepth"] = accent.threeDDepth.toString()
                    base["threeDAngleDeg"] = accent.threeDAngleDeg.toString()
                    base["threeDDarken"] = accent.threeDDarken.toString()
                    base["threeDColorArgb"] = formatArgbHex(accent.threeDColorArgb)
                    base["threeDGradientEndArgb"] = formatArgbHex(accent.threeDGradientEndArgb)
                    base["threeDOpacity"] = accent.threeDOpacity.toString()
                    base["threeDBlur"] = accent.threeDBlur.toString()
                    base["threeDPerspective"] = accent.threeDPerspective.toString()
                    base["threeDRimWidth"] = accent.threeDRimWidth.toString()
                    base["threeDRimColorArgb"] = formatArgbHex(accent.threeDRimColorArgb)
                }
                LayerAccentMode.SHADOW -> {
                    base["shadowThickness"] = accent.shadowThickness.toString()
                    base["shadowDistance"] = accent.shadowDistance.toString()
                    base["shadowColorArgb"] = formatArgbHex(accent.shadowColorArgb)
                }
                else -> Unit
            }
            return base
        }

        fun applyBuiltInXmlDefaults(
            effect: XmlEffectDefinition,
            base: LayerAccentStyle
        ): LayerAccentStyle {
            val defaults = effect.defaultParamValues()
            val mode = effect.builtInOutlineMode ?: return base
            val keepSharedAccentColor = LayerAccentMode.OUTLINE in base.configuredEffects ||
                LayerAccentMode.BACKGROUND in base.configuredEffects ||
                base.isEffectActive(LayerAccentMode.OUTLINE) ||
                base.isEffectActive(LayerAccentMode.BACKGROUND)
            val resolvedAccentColor = if (keepSharedAccentColor) {
                base.accentColorArgb
            } else {
                parseArgbHex(defaults["accentColorArgb"], 0xFF000000L)
            }
            val resolvedAccentOpacity = if (keepSharedAccentColor) base.accentOpacity else 1f
            return when (mode) {
                LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> {
                    val xmlDefaultWidth = defaults["outlineWidth"]?.toFloatOrNull() ?: 6f
                    val sliderSpec = effect.controls.filterIsInstance<XmlEffectControlSpec.SliderSpec>()
                        .firstOrNull { it.id == "outlineWidth" }
                    val resolvedWidth = if (sliderSpec?.preservePositiveDefault == true && base.outlineWidth > 0.05f) {
                        base.outlineWidth
                    } else {
                        xmlDefaultWidth
                    }
                    base.copy(
                        outlineWidth = resolvedWidth,
                        accentColorArgb = resolvedAccentColor,
                        accentOpacity = resolvedAccentOpacity,
                        outlineEnabled = true
                    )
                }
                LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> base.copy(
                    accentColorArgb = resolvedAccentColor,
                    accentOpacity = resolvedAccentOpacity,
                    bgCornerRadius = defaults["bgCornerRadius"]?.toFloatOrNull() ?: 14f,
                    bgPadding = defaults["bgPadding"]?.toFloatOrNull() ?: 12f,
                    bgPaddingLeft = null,
                    bgPaddingRight = null,
                    bgPaddingTop = null,
                    bgPaddingBottom = null,
                    bgEnabled = true
                )
                LayerAccentMode.THREE_D -> base.copy(
                    threeDType = defaults["threeDType"]?.let { runCatching { ThreeDStyleType.valueOf(it) }.getOrNull() }
                        ?: ThreeDStyleType.EXTRUDE,
                    threeDColorMode = defaults["threeDColorMode"]?.let { runCatching { ThreeDColorMode.valueOf(it) }.getOrNull() }
                        ?: ThreeDColorMode.AUTO,
                    threeDDepth = defaults["threeDDepth"]?.toFloatOrNull() ?: 20f,
                    threeDAngleDeg = defaults["threeDAngleDeg"]?.toFloatOrNull() ?: 52f,
                    threeDDarken = defaults["threeDDarken"]?.toFloatOrNull() ?: 0.25f,
                    threeDColorArgb = parseArgbHex(defaults["threeDColorArgb"], 0xFF1A1A1AL),
                    threeDGradientEndArgb = parseArgbHex(defaults["threeDGradientEndArgb"], 0xFF0A3D91L),
                    threeDOpacity = defaults["threeDOpacity"]?.toFloatOrNull() ?: 1f,
                    threeDBlur = defaults["threeDBlur"]?.toFloatOrNull() ?: 0f,
                    threeDPerspective = defaults["threeDPerspective"]?.toFloatOrNull() ?: 0.40f,
                    threeDRimWidth = defaults["threeDRimWidth"]?.toFloatOrNull() ?: 0f,
                    threeDRimColorArgb = parseArgbHex(defaults["threeDRimColorArgb"], 0xFF000000L),
                    threeDEnabled = true
                )
                LayerAccentMode.SHADOW -> base.copy(
                    shadowColorArgb = parseArgbHex(defaults["shadowColorArgb"], 0xFF000000L),
                    shadowThickness = defaults["shadowThickness"]?.toFloatOrNull() ?: 8f,
                    shadowDistance = defaults["shadowDistance"]?.toFloatOrNull() ?: 14f,
                    shadowEnabled = true
                )
                else -> base
            }
        }
    }
}

@Serializable
data class ImportedEffectRecord(
    val fileName: String,
    val tab: String = "Outline",
    val category: String = "effects",
    val thumbnailFileName: String? = null,
    val importedAtMillis: Long = 0L
)

data class XmlImportResult(
    val importedEffects: List<XmlEffectDefinition> = emptyList(),
    val importedThumbnailFiles: List<String> = emptyList(),
    val errors: List<String> = emptyList()
)
