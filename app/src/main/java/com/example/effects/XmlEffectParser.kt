package com.example.effects

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

object XmlEffectParser {

    fun parse(
        xmlContent: String,
        fileName: String,
        xmlPath: String,
        source: XmlEffectSource,
        defaultTab: String = "Outline",
        importedAtMillis: Long = 0L
    ): Result<XmlEffectDefinition> {
        if (xmlContent.isBlank()) {
            return Result.failure(IllegalArgumentException("Empty XML file: $fileName"))
        }
        return runCatching {
            val parser = Xml.newPullParser().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                setInput(StringReader(xmlContent.trimStart('\uFEFF')))
            }

            var effectRawName = ""
            var effectRawDesc = ""
            var effectCategory = "effects"
            var effectTab = defaultTab
            var effectThumbAttr: String? = null
            var effectTags = emptyList<String>()
            var foundEffectRoot = false

            val localStrings = LinkedHashMap<String, String>()
            val controls = mutableListOf<XmlEffectControlSpec>()
            val hiddenFloats = LinkedHashMap<String, Float>()
            val textures = mutableListOf<XmlTextureParam>()
            val passes = mutableListOf<XmlProcessingPass>()
            val uniforms = LinkedHashMap<String, String>()
            var procEngine = "native"
            var procOperation = ""
            var procZOrder = ""
            var fragmentShader = ""
            var vertexShader = ""
            var scriptText = ""

            var activeSelectorId = ""
            var activeSelectorLabel = ""
            var activeSelectorDefault = ""
            var activeSelectorStyle = XmlSelectorStyle.CHIPS
            var activeSelectorEqualWidth = false
            var activeSelectorVisibleWhen: String? = null
            var activeSelectorTagPrefix: String? = null
            var activeSelectorChoices: MutableList<XmlSelectorChoice>? = null

            var inStringsEn = false
            var currentLocaleLang = ""
            var currentShaderType = ""
            var insideProcessing = false
            var insideParams = false

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name?.lowercase().orEmpty()
                        when (tag) {
                            "effect" -> {
                                foundEffectRoot = true
                                effectRawName = parser.getAttributeValue(null, "name").orEmpty().trim()
                                effectRawDesc = parser.getAttributeValue(null, "desc").orEmpty().trim()
                                effectCategory = parser.getAttributeValue(null, "category")?.trim()
                                    ?.takeIf { it.isNotEmpty() } ?: "effects"
                                effectTab = parser.getAttributeValue(null, "tab")?.trim()
                                    ?.takeIf { it.isNotEmpty() } ?: defaultTab
                                effectThumbAttr = parser.getAttributeValue(null, "thumb")?.trim()
                                    ?.takeIf { it.isNotEmpty() }
                                effectTags = parser.getAttributeValue(null, "tags")
                                    ?.split(',')
                                    ?.map { it.trim() }
                                    ?.filter { it.isNotEmpty() }
                                    ?: emptyList()
                            }
                            "locale" -> {
                                currentLocaleLang = parser.getAttributeValue(null, "lang").orEmpty().trim()
                                inStringsEn = currentLocaleLang.isEmpty() || currentLocaleLang.equals("en", ignoreCase = true)
                            }
                            "string" -> {
                                val strName = parser.getAttributeValue(null, "name")?.trim().orEmpty()
                                val textVal = safeNextText(parser)
                                if (strName.isNotEmpty() && textVal.isNotEmpty()) {
                                    if (inStringsEn || !localStrings.containsKey(strName)) {
                                        localStrings[strName] = textVal
                                    }
                                }
                            }
                            "params" -> insideParams = true
                            "processing" -> {
                                insideProcessing = true
                                procEngine = parser.getAttributeValue(null, "engine")?.trim()
                                    ?.takeIf { it.isNotEmpty() } ?: procEngine
                                procOperation = parser.getAttributeValue(null, "operation")?.trim()
                                    ?.takeIf { it.isNotEmpty() } ?: procOperation
                                procZOrder = parser.getAttributeValue(null, "zOrder")?.trim()
                                    ?.takeIf { it.isNotEmpty() } ?: procZOrder
                            }
                            "uniform" -> {
                                if (insideProcessing) {
                                    val uName = parser.getAttributeValue(null, "name")?.trim().orEmpty()
                                    val uVal = parser.getAttributeValue(null, "value")?.trim().orEmpty()
                                    if (uName.isNotEmpty()) {
                                        uniforms[uName] = uVal
                                    }
                                }
                            }
                            "texture" -> {
                                val tid = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                val srcType = parser.getAttributeValue(null, "srcType")?.trim().orEmpty()
                                if (tid.isNotEmpty()) {
                                    textures.add(XmlTextureParam(id = tid, srcType = srcType))
                                }
                            }
                            "float" -> {
                                val fid = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                val fval = parser.getAttributeValue(null, "value")?.trim()?.toFloatOrNull()
                                if (fid.isNotEmpty() && fval != null) {
                                    hiddenFloats[fid] = fval
                                }
                            }
                            "slider", "spinner" -> {
                                val id = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                if (id.isNotEmpty()) {
                                    val minVal = parser.getAttributeValue(null, "min")?.trim()?.toFloatOrNull() ?: 0f
                                    val maxVal = parser.getAttributeValue(null, "max")?.trim()?.toFloatOrNull() ?: 100f
                                    val defVal = parser.getAttributeValue(null, "default")?.trim()?.toFloatOrNull()
                                        ?: minVal
                                    val stepVal = parser.getAttributeValue(null, "step")?.trim()?.toFloatOrNull() ?: 0f
                                    val wrapVal = parser.getAttributeValue(null, "wrapPeriod")?.trim()?.toFloatOrNull()
                                    val rawFormat = parser.getAttributeValue(null, "format")?.trim()
                                    val rawType = parser.getAttributeValue(null, "type")?.trim()
                                    val resolvedFormat = when {
                                        rawFormat.equals("degrees", true) || rawType.equals("angle", true) -> XmlValueFormat.DEGREES
                                        rawFormat.equals("integer", true) || rawType.equals("integer", true) -> XmlValueFormat.INTEGER
                                        rawFormat.equals("float", true) -> XmlValueFormat.FLOAT
                                        rawFormat.equals("percent", true) -> XmlValueFormat.PERCENT
                                        rawType.equals("percent", true) -> XmlValueFormat.PERCENT_DIRECT
                                        rawType.equals("rpm", true) -> XmlValueFormat.FLOAT
                                        tag == "spinner" -> XmlValueFormat.FLOAT
                                        else -> XmlValueFormat.PERCENT
                                    }
                                    val presets = parser.getAttributeValue(null, "presets")
                                        ?.split(',')
                                        ?.mapNotNull { it.trim().toFloatOrNull() }
                                        ?: parser.getAttributeValue(null, "ticks")
                                            ?.split(',')
                                            ?.mapNotNull { it.trim().toFloatOrNull() }
                                            ?.takeIf { it.size in 2..6 }
                                        ?: emptyList()

                                    controls.add(
                                        XmlEffectControlSpec.SliderSpec(
                                            id = id,
                                            label = parser.getAttributeValue(null, "label").orEmpty(),
                                            defaultValue = defVal.coerceIn(minOf(minVal, maxVal), maxOf(minVal, maxVal)),
                                            minValue = minOf(minVal, maxVal),
                                            maxValue = maxOf(minVal, maxVal).coerceAtLeast(minOf(minVal, maxVal) + 0.0001f),
                                            step = stepVal.coerceAtLeast(0f),
                                            wrapPeriod = wrapVal?.takeIf { it > 0f },
                                            format = resolvedFormat,
                                            preservePositiveDefault = parser.getAttributeValue(null, "preservePositiveDefault")
                                                .equals("true", ignoreCase = true),
                                            autoEnableThreshold = parser.getAttributeValue(null, "autoEnableThreshold")
                                                ?.trim()?.toFloatOrNull(),
                                            resetButton = parser.getAttributeValue(null, "resetButton")
                                                .equals("true", ignoreCase = true),
                                            resetLabel = parser.getAttributeValue(null, "resetLabel")?.trim()
                                                ?.takeIf { it.isNotEmpty() } ?: "Reset",
                                            resetTestTag = parser.getAttributeValue(null, "resetTestTag")?.trim()
                                                ?.takeIf { it.isNotEmpty() },
                                            presets = presets,
                                            presetTagPrefix = parser.getAttributeValue(null, "presetTagPrefix")?.trim()
                                                ?.takeIf { it.isNotEmpty() },
                                            isSpinnerStyle = tag == "spinner",
                                            multiplier = parser.getAttributeValue(null, "multiplier")?.trim()?.toFloatOrNull() ?: 1f,
                                            logScale = parser.getAttributeValue(null, "logscale")?.trim()?.toFloatOrNull() ?: 1f,
                                            visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                ?.takeIf { it.isNotEmpty() },
                                            testTag = parser.getAttributeValue(null, "testTag")?.trim()
                                                ?.takeIf { it.isNotEmpty() }
                                        )
                                    )
                                }
                            }
                            "color" -> {
                                val id = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                if (id.isNotEmpty()) {
                                    val defArgb = XmlEffectDefinition.parseArgbHex(
                                        parser.getAttributeValue(null, "default"),
                                        0xFF000000L
                                    )
                                    val hasAlpha = parser.getAttributeValue(null, "alpha")
                                        ?.let { !it.equals("false", ignoreCase = true) } ?: true
                                    controls.add(
                                        XmlEffectControlSpec.ColorSpec(
                                            id = id,
                                            label = parser.getAttributeValue(null, "label") ?: "Color",
                                            smallLabel = parser.getAttributeValue(null, "smallLabel")
                                                .equals("true", ignoreCase = true),
                                            defaultArgb = defArgb,
                                            hasAlpha = hasAlpha,
                                            eyedropperTargetName = parser.getAttributeValue(null, "eyedropperTarget")?.trim()
                                                ?.takeIf { it.isNotEmpty() },
                                            visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                ?.takeIf { it.isNotEmpty() },
                                            testTagPrefix = parser.getAttributeValue(null, "testTagPrefix")?.trim()
                                                ?.takeIf { it.isNotEmpty() }
                                        )
                                    )
                                }
                            }
                            "selector" -> {
                                activeSelectorId = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                activeSelectorLabel = parser.getAttributeValue(null, "label").orEmpty()
                                activeSelectorDefault = parser.getAttributeValue(null, "default")?.trim().orEmpty()
                                activeSelectorStyle = when (parser.getAttributeValue(null, "style")?.lowercase()) {
                                    "dropdown" -> XmlSelectorStyle.DROPDOWN
                                    "radio" -> XmlSelectorStyle.RADIO
                                    else -> XmlSelectorStyle.CHIPS
                                }
                                activeSelectorEqualWidth = parser.getAttributeValue(null, "equalWidth")
                                    .equals("true", ignoreCase = true)
                                activeSelectorVisibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                    ?.takeIf { it.isNotEmpty() }
                                activeSelectorTagPrefix = parser.getAttributeValue(null, "testTagPrefix")?.trim()
                                    ?.takeIf { it.isNotEmpty() }
                                activeSelectorChoices = mutableListOf()
                            }
                            "choice", "option" -> {
                                val choicesList = activeSelectorChoices
                                if (choicesList != null) {
                                    val cLabel = parser.getAttributeValue(null, "label")?.trim().orEmpty()
                                    val cVal = parser.getAttributeValue(null, "value")?.trim() ?: cLabel
                                    choicesList.add(XmlSelectorChoice(label = cLabel, value = cVal))
                                }
                            }
                            "switch" -> {
                                val id = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                if (id.isNotEmpty()) {
                                    controls.add(
                                        XmlEffectControlSpec.SwitchSpec(
                                            id = id,
                                            label = parser.getAttributeValue(null, "label").orEmpty(),
                                            defaultValue = parser.getAttributeValue(null, "default")
                                                .equals("true", ignoreCase = true),
                                            visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                ?.takeIf { it.isNotEmpty() },
                                            testTag = parser.getAttributeValue(null, "testTag")?.trim()
                                                ?.takeIf { it.isNotEmpty() }
                                        )
                                    )
                                }
                            }
                            "param" -> {
                                val id = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                if (id.isNotEmpty()) {
                                    val rawType = parser.getAttributeValue(null, "type")?.trim()?.lowercase().orEmpty()
                                    when (rawType) {
                                        "selector", "enum", "dropdown", "choice" -> {
                                            activeSelectorId = id
                                            activeSelectorLabel = parser.getAttributeValue(null, "label").orEmpty()
                                            activeSelectorDefault = parser.getAttributeValue(null, "default")?.trim().orEmpty()
                                            activeSelectorStyle = when (parser.getAttributeValue(null, "style")?.lowercase()) {
                                                "dropdown" -> XmlSelectorStyle.DROPDOWN
                                                "radio" -> XmlSelectorStyle.RADIO
                                                else -> XmlSelectorStyle.CHIPS
                                            }
                                            activeSelectorEqualWidth = parser.getAttributeValue(null, "equalWidth")
                                                .equals("true", ignoreCase = true)
                                            activeSelectorVisibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                ?.takeIf { it.isNotEmpty() }
                                            activeSelectorTagPrefix = parser.getAttributeValue(null, "testTagPrefix")?.trim()
                                                ?.takeIf { it.isNotEmpty() }
                                            activeSelectorChoices = mutableListOf()
                                        }
                                        "color" -> {
                                            val defArgb = XmlEffectDefinition.parseArgbHex(
                                                parser.getAttributeValue(null, "default"),
                                                0xFF000000L
                                            )
                                            val hasAlpha = parser.getAttributeValue(null, "alpha")
                                                ?.let { !it.equals("false", ignoreCase = true) } ?: true
                                            controls.add(
                                                XmlEffectControlSpec.ColorSpec(
                                                    id = id,
                                                    label = parser.getAttributeValue(null, "label") ?: "Color",
                                                    smallLabel = parser.getAttributeValue(null, "smallLabel")
                                                        .equals("true", ignoreCase = true),
                                                    defaultArgb = defArgb,
                                                    hasAlpha = hasAlpha,
                                                    eyedropperTargetName = parser.getAttributeValue(null, "eyedropperTarget")?.trim()
                                                        ?.takeIf { it.isNotEmpty() },
                                                    visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                        ?.takeIf { it.isNotEmpty() },
                                                    testTagPrefix = parser.getAttributeValue(null, "testTagPrefix")?.trim()
                                                        ?.takeIf { it.isNotEmpty() }
                                                )
                                            )
                                        }
                                        "switch", "boolean", "bool" -> {
                                            controls.add(
                                                XmlEffectControlSpec.SwitchSpec(
                                                    id = id,
                                                    label = parser.getAttributeValue(null, "label").orEmpty(),
                                                    defaultValue = parser.getAttributeValue(null, "default")
                                                        .equals("true", ignoreCase = true),
                                                    visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                        ?.takeIf { it.isNotEmpty() },
                                                    testTag = parser.getAttributeValue(null, "testTag")?.trim()
                                                        ?.takeIf { it.isNotEmpty() }
                                                )
                                            )
                                        }
                                        else -> {
                                            val minVal = parser.getAttributeValue(null, "min")?.trim()?.toFloatOrNull() ?: 0f
                                            val maxVal = parser.getAttributeValue(null, "max")?.trim()?.toFloatOrNull() ?: 100f
                                            val defVal = parser.getAttributeValue(null, "default")?.trim()?.toFloatOrNull() ?: minVal
                                            val stepVal = parser.getAttributeValue(null, "step")?.trim()?.toFloatOrNull() ?: 0f
                                            val rawFormat = parser.getAttributeValue(null, "format")?.trim()
                                            val resolvedFormat = when {
                                                rawFormat.equals("percent_direct", true) || rawType == "percent" -> XmlValueFormat.PERCENT_DIRECT
                                                rawFormat.equals("degrees", true) || rawType == "angle" -> XmlValueFormat.DEGREES
                                                rawFormat.equals("integer", true) || rawType == "integer" || rawType == "int" -> XmlValueFormat.INTEGER
                                                rawFormat.equals("float", true) -> XmlValueFormat.FLOAT
                                                else -> XmlValueFormat.PERCENT
                                            }
                                            controls.add(
                                                XmlEffectControlSpec.SliderSpec(
                                                    id = id,
                                                    label = parser.getAttributeValue(null, "label").orEmpty(),
                                                    defaultValue = defVal.coerceIn(minOf(minVal, maxVal), maxOf(minVal, maxVal)),
                                                    minValue = minOf(minVal, maxVal),
                                                    maxValue = maxOf(minVal, maxVal).coerceAtLeast(minOf(minVal, maxVal) + 0.0001f),
                                                    step = stepVal.coerceAtLeast(0f),
                                                    format = resolvedFormat,
                                                    resetButton = parser.getAttributeValue(null, "resetButton")
                                                        .equals("true", ignoreCase = true),
                                                    visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                        ?.takeIf { it.isNotEmpty() },
                                                    testTag = parser.getAttributeValue(null, "testTag")?.trim()
                                                        ?.takeIf { it.isNotEmpty() }
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                            "point" -> {
                                val id = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                if (id.isNotEmpty()) {
                                    val parts = parser.getAttributeValue(null, "default")
                                        ?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }.orEmpty()
                                    controls.add(
                                        XmlEffectControlSpec.PointSpec(
                                            id = id,
                                            label = parser.getAttributeValue(null, "label").orEmpty(),
                                            defaultX = parts.getOrElse(0) { 0f },
                                            defaultY = parts.getOrElse(1) { 0f },
                                            minValue = parser.getAttributeValue(null, "min")?.toFloatOrNull() ?: -500f,
                                            maxValue = parser.getAttributeValue(null, "max")?.toFloatOrNull() ?: 500f,
                                            visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                ?.takeIf { it.isNotEmpty() },
                                            testTag = parser.getAttributeValue(null, "testTag")?.trim()
                                                ?.takeIf { it.isNotEmpty() }
                                        )
                                    )
                                }
                            }
                            "xyz", "orient" -> {
                                val id = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                if (id.isNotEmpty()) {
                                    val parts = parser.getAttributeValue(null, "default")
                                        ?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }.orEmpty()
                                    val isRot = tag == "orient" ||
                                        parser.getAttributeValue(null, "type").equals("rotate", ignoreCase = true)
                                    controls.add(
                                        XmlEffectControlSpec.XyzSpec(
                                            id = id,
                                            label = parser.getAttributeValue(null, "label").orEmpty(),
                                            defaultX = parts.getOrElse(0) { 0f },
                                            defaultY = parts.getOrElse(1) { 0f },
                                            defaultZ = parts.getOrElse(2) { 0f },
                                            minValue = if (isRot) -360f else -1000f,
                                            maxValue = if (isRot) 360f else 1000f,
                                            step = parser.getAttributeValue(null, "step")?.toFloatOrNull() ?: 1f,
                                            isRotation = isRot,
                                            visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                ?.takeIf { it.isNotEmpty() },
                                            testTag = parser.getAttributeValue(null, "testTag")?.trim()
                                                ?.takeIf { it.isNotEmpty() }
                                        )
                                    )
                                }
                            }
                            "gradientpreview" -> {
                                val id = parser.getAttributeValue(null, "id")?.trim().orEmpty().ifEmpty { "gradientPreview" }
                                val startP = parser.getAttributeValue(null, "startParam")?.trim().orEmpty()
                                val endP = parser.getAttributeValue(null, "endParam")?.trim().orEmpty()
                                if (startP.isNotEmpty() && endP.isNotEmpty()) {
                                    controls.add(
                                        XmlEffectControlSpec.GradientPreviewSpec(
                                            id = id,
                                            startParam = startP,
                                            endParam = endP,
                                            visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                ?.takeIf { it.isNotEmpty() },
                                            testTag = parser.getAttributeValue(null, "testTag")?.trim()
                                                ?.takeIf { it.isNotEmpty() }
                                        )
                                    )
                                }
                            }
                            "tip" -> {
                                val text = parser.getAttributeValue(null, "text").orEmpty()
                                if (text.isNotEmpty()) {
                                    controls.add(
                                        XmlEffectControlSpec.TipSpec(
                                            text = text,
                                            visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                ?.takeIf { it.isNotEmpty() }
                                        )
                                    )
                                }
                            }
                            "section" -> {
                                val text = parser.getAttributeValue(null, "text").orEmpty()
                                if (text.isNotEmpty()) {
                                    controls.add(
                                        XmlEffectControlSpec.SectionSpec(
                                            text = text,
                                            visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                                ?.takeIf { it.isNotEmpty() }
                                        )
                                    )
                                }
                            }
                            "action" -> {
                                val id = parser.getAttributeValue(null, "id")?.trim().orEmpty().ifEmpty { "action" }
                                val type = parser.getAttributeValue(null, "type")?.trim().orEmpty().ifEmpty { "reset" }
                                val label = parser.getAttributeValue(null, "label")?.trim().orEmpty().ifEmpty { "Reset" }
                                controls.add(
                                    XmlEffectControlSpec.ActionSpec(
                                        id = id,
                                        type = type,
                                        label = label,
                                        visibleWhen = parser.getAttributeValue(null, "visibleWhen")?.trim()
                                            ?.takeIf { it.isNotEmpty() },
                                        testTag = parser.getAttributeValue(null, "testTag")?.trim()
                                            ?.takeIf { it.isNotEmpty() }
                                    )
                                )
                            }
                            "pass" -> {
                                passes.add(
                                    XmlProcessingPass(
                                        target = parser.getAttributeValue(null, "target")?.trim()?.takeIf { it.isNotEmpty() },
                                        effectRef = parser.getAttributeValue(null, "effect")?.trim()?.takeIf { it.isNotEmpty() },
                                        blend = parser.getAttributeValue(null, "blend")?.trim()?.takeIf { it.isNotEmpty() }
                                    )
                                )
                            }
                            "shader" -> {
                                currentShaderType = parser.getAttributeValue(null, "type")?.trim().orEmpty().ifEmpty { "fragment" }
                                val shaderGroup = parser.getAttributeValue(null, "group")?.trim().orEmpty()
                                val body = safeNextText(parser).trim()
                                if (currentShaderType.equals("vertex", ignoreCase = true)) {
                                    if (body.isNotEmpty() && (vertexShader.isEmpty() || shaderGroup == "0")) vertexShader = body
                                } else {
                                    if (body.isNotEmpty() && (fragmentShader.isEmpty() || shaderGroup == "0" || shaderGroup.isEmpty())) {
                                        fragmentShader = body
                                    }
                                }
                            }
                            "script" -> {
                                val body = safeNextText(parser).trim()
                                if (body.isNotEmpty()) scriptText = body
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val tag = parser.name?.lowercase().orEmpty()
                        when (tag) {
                            "params" -> insideParams = false
                            "processing" -> insideProcessing = false
                            "locale" -> inStringsEn = false
                            "selector", "param" -> {
                                val choices = activeSelectorChoices
                                if (choices != null) {
                                    if (activeSelectorId.isNotEmpty() && choices.isNotEmpty()) {
                                        val defVal = activeSelectorDefault.ifEmpty { choices.first().value }
                                        controls.add(
                                            XmlEffectControlSpec.SelectorSpec(
                                                id = activeSelectorId,
                                                label = activeSelectorLabel,
                                                defaultValue = defVal,
                                                style = activeSelectorStyle,
                                                equalWidth = activeSelectorEqualWidth,
                                                choices = choices,
                                                visibleWhen = activeSelectorVisibleWhen,
                                                testTagPrefix = activeSelectorTagPrefix
                                            )
                                        )
                                    }
                                    activeSelectorChoices = null
                                }
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            if (!foundEffectRoot) {
                throw IllegalArgumentException("Missing <effect> root tag in $fileName")
            }

            val stemFallback = formatCleanNameFromStem(fileName.substringBeforeLast('.'))
            val resolvedName = resolveLabel(effectRawName, localStrings).ifBlank { stemFallback }
            val resolvedDesc = resolveLabel(effectRawDesc, localStrings)
            val resolvedControls = controls.map { spec -> resolveControlLabels(spec, localStrings) }

            XmlEffectDefinition(
                name = resolvedName,
                description = resolvedDesc,
                category = effectCategory,
                tab = effectTab,
                tags = effectTags,
                source = source,
                fileName = fileName,
                xmlPath = xmlPath,
                thumbnailPath = effectThumbAttr,
                controls = resolvedControls,
                hiddenFloats = hiddenFloats,
                textures = textures,
                processing = XmlProcessingSpec(
                    engine = procEngine,
                    operation = procOperation,
                    zOrder = procZOrder,
                    passes = passes,
                    fragmentShader = fragmentShader,
                    vertexShader = vertexShader,
                    script = scriptText,
                    uniforms = uniforms
                ),
                importedAtMillis = importedAtMillis,
                rawXml = xmlContent
            )
        }
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            parser.nextText().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun resolveControlLabels(
        spec: XmlEffectControlSpec,
        localStrings: Map<String, String>
    ): XmlEffectControlSpec = when (spec) {
        is XmlEffectControlSpec.SliderSpec ->
            spec.copy(
                label = resolveLabel(spec.label, localStrings).ifBlank { formatCleanNameFromStem(spec.id) },
                resetLabel = resolveLabel(spec.resetLabel, localStrings).ifBlank { "Reset" }
            )
        is XmlEffectControlSpec.ColorSpec ->
            spec.copy(
                label = if (spec.label.isEmpty()) "" else resolveLabel(spec.label, localStrings).ifBlank { "Color" }
            )
        is XmlEffectControlSpec.SelectorSpec ->
            spec.copy(
                label = resolveLabel(spec.label, localStrings).ifBlank { formatCleanNameFromStem(spec.id) },
                choices = spec.choices.map {
                    it.copy(label = resolveLabel(it.label, localStrings).ifBlank { it.value })
                }
            )
        is XmlEffectControlSpec.SwitchSpec ->
            spec.copy(label = resolveLabel(spec.label, localStrings).ifBlank { formatCleanNameFromStem(spec.id) })
        is XmlEffectControlSpec.PointSpec ->
            spec.copy(label = resolveLabel(spec.label, localStrings).ifBlank { formatCleanNameFromStem(spec.id) })
        is XmlEffectControlSpec.XyzSpec ->
            spec.copy(label = resolveLabel(spec.label, localStrings).ifBlank { formatCleanNameFromStem(spec.id) })
        is XmlEffectControlSpec.TipSpec ->
            spec.copy(text = resolveLabel(spec.text, localStrings))
        is XmlEffectControlSpec.SectionSpec ->
            spec.copy(text = resolveLabel(spec.text, localStrings))
        is XmlEffectControlSpec.ActionSpec ->
            spec.copy(label = resolveLabel(spec.label, localStrings).ifBlank { "Reset" })
        is XmlEffectControlSpec.GradientPreviewSpec -> spec
    }

    fun resolveLabel(raw: String, localStrings: Map<String, String>): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("@string/")) {
            val key = trimmed.removePrefix("@string/")
            return localStrings[key]?.takeIf { it.isNotBlank() } ?: formatCleanNameFromStem(key)
        }
        if (trimmed.startsWith("@am:string/")) {
            val key = trimmed.removePrefix("@am:string/")
            localStrings[key]?.takeIf { it.isNotBlank() }?.let { return it }
            val stripped = key
                .removePrefix("effect_param_")
                .removePrefix("effect_section_")
                .removePrefix("effect_raster_")
                .removePrefix("effect_")
                .removeSuffix("_name")
                .removeSuffix("_desc")
                .removeSuffix("_tip")
            return formatCleanNameFromStem(stripped)
        }
        return trimmed
    }

    fun formatCleanNameFromStem(raw: String): String {
        val spaced = raw
            .replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
        if (spaced.isEmpty()) return "Effect"
        return spaced.split(Regex("\\s+")).joinToString(" ") { part ->
            if (part.all { it.isUpperCase() || it.isDigit() }) part
            else part.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase() else ch.toString() }
        }
    }
}
