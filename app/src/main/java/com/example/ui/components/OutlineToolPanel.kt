package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.effects.XmlEffectControlSpec
import com.example.effects.XmlEffectDefinition
import com.example.effects.XmlEffectSource
import com.example.effects.XmlSelectorStyle
import com.example.effects.XmlValueFormat
import com.example.model.AppliedXmlEffect
import com.example.model.EditorLayer
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.ThreeDColorMode
import com.example.model.ThreeDStyleType
import com.example.ui.EyedropperTarget
import com.example.ui.StudioViewModel
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import com.example.ui.theme.studioOutlinedButtonColors
import com.example.ui.theme.studioTextButtonColors
import kotlin.math.abs
import kotlin.math.roundToInt

private data class DynamicPaletteRequest(
    val paramId: String,
    val initialArgb: Long
)

@Composable
fun OutlineToolPanel(
    selectedLayer: EditorLayer?,
    xmlEffects: List<XmlEffectDefinition> = emptyList(),
    draftAccent: LayerAccentStyle? = null,
    activeDetailMode: LayerAccentMode? = null,
    activeXmlEffect: XmlEffectDefinition? = null,
    draftXmlEffects: List<AppliedXmlEffect> = emptyList(),
    xmlEffectDiagnostics: Map<String, String> = emptyMap(),
    onOpenXmlEffectDetail: (XmlEffectDefinition) -> Unit = {},
    onOpenEffectDetail: (LayerAccentMode, (LayerAccentStyle, LayerAccentMode) -> LayerAccentStyle) -> Unit = { _, _ -> },
    onCloseEffectDetail: () -> Unit = {},
    onToggleEffectOpacity: (LayerAccentMode) -> Unit = {},
    onToggleXmlEffectOpacity: (XmlEffectDefinition) -> Unit = {},
    onApplyEffect: (LayerAccentMode) -> Unit = {},
    onApplyXmlEffect: (XmlEffectDefinition) -> Unit = {},
    onUpdateDraftAccent: ((LayerAccentStyle) -> LayerAccentStyle) -> Unit = {},
    onUpdateXmlParam: (effectName: String, paramId: String, value: String) -> Unit = { _, _, _ -> },
    onResetXmlEffect: (XmlEffectDefinition) -> Unit = {},
    onImportEffectsClick: () -> Unit = {},
    onAttachThumbnailClick: (XmlEffectDefinition) -> Unit = {},
    onDeleteImportedEffect: (XmlEffectDefinition) -> Unit = {},
    onLaunchEyedropper: (EyedropperTarget) -> Unit = {},
    onLaunchXmlEyedropper: (effectName: String, paramId: String) -> Unit = { _, _ -> }
) {
    if (selectedLayer == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Select a text or photo layer to edit effects and outline styles.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val context = LocalContext.current
    val repoEffects = remember(xmlEffects, context) {
        if (xmlEffects.isNotEmpty()) {
            xmlEffects.filter { it.tab.equals("Outline", ignoreCase = true) }
        } else {
            // Fallback discovery if panel is mounted standalone without external state injection
            com.example.effects.XmlEffectRepository(context)
                .effectsForTab("Outline")
        }
    }

    val layerAccent = StudioViewModel.representativeAccentStyle(selectedLayer)
    val currentAccent = draftAccent ?: layerAccent
    val layerXmls = StudioViewModel.representativeXmlEffects(selectedLayer)
    val effectiveXmls = draftXmlEffects.ifEmpty { layerXmls }

    // Resolve active XML definition even when opened via legacy LayerAccentMode hook
    val resolvedActiveEffect: XmlEffectDefinition? = remember(activeXmlEffect, activeDetailMode, repoEffects) {
        activeXmlEffect ?: activeDetailMode?.let { mode ->
            val canon = when (mode) {
                LayerAccentMode.REVERSE_OUTLINE -> LayerAccentMode.OUTLINE
                LayerAccentMode.REVERSE_BACKGROUND -> LayerAccentMode.BACKGROUND
                else -> mode
            }
            repoEffects.firstOrNull { it.builtInOutlineMode == canon }
        }
    }

    var paletteRequest by remember(selectedLayer.id, resolvedActiveEffect?.fileName) {
        mutableStateOf<DynamicPaletteRequest?>(null)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag("outline_tool_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (resolvedActiveEffect == null) {
            // Section Header + Import Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Effects",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                OutlinedButton(
                    onClick = onImportEffectsClick,
                    shape = RoundedCornerShape(999.dp),
                    colors = studioOutlinedButtonColors(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("outline_import_effect_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Import XML Effect",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Import",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Dynamic 2-column XML Effect Grid (Built-in XMLs + Imported XMLs)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("outline_mode_card_grid"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repoEffects.chunked(2).forEach { rowEffects ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowEffects.forEach { effect ->
                            val builtInMode = effect.builtInOutlineMode
                            val isSelected = if (builtInMode != null) {
                                layerAccent.isEffectActive(builtInMode)
                            } else {
                                layerXmls.any { it.effectName.equals(effect.name, ignoreCase = true) && it.enabled }
                            }
                            XmlEffectCard(
                                effect = effect,
                                selected = isSelected,
                                onClick = {
                                    if (builtInMode != null) {
                                        onOpenXmlEffectDetail(effect)
                                    } else {
                                        onOpenXmlEffectDetail(effect)
                                    }
                                },
                                onDelete = if (effect.source == XmlEffectSource.IMPORTED) {
                                    { onDeleteImportedEffect(effect) }
                                } else null,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(2 - rowEffects.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            val builtInMode = resolvedActiveEffect.builtInOutlineMode
            val appliedDraft = effectiveXmls.firstOrNull {
                it.effectName.equals(resolvedActiveEffect.name, ignoreCase = true)
            }
            val currentParams = remember(resolvedActiveEffect, currentAccent, appliedDraft) {
                if (builtInMode != null) {
                    XmlEffectDefinition.accentToParamMap(resolvedActiveEffect, currentAccent)
                } else {
                    resolvedActiveEffect.resolveAppliedParams(appliedDraft)
                }
            }
            val isEnabled = if (builtInMode != null) {
                currentAccent.isEffectActive(builtInMode)
            } else {
                appliedDraft?.enabled ?: true
            }
            val diagnosticWarning = xmlEffectDiagnostics[resolvedActiveEffect.fileName]

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("outline_detail_controls"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Detail Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = { onCloseEffectDetail() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("outline_detail_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = "Back to Outline Options"
                            )
                        }
                        Text(
                            text = resolvedActiveEffect.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EffectTogglePill(
                            enabled = isEnabled,
                            prefixLabel = "Opacity",
                            tag = "outline_effect_toggle_switch",
                            onToggle = {
                                if (builtInMode != null) {
                                    onToggleEffectOpacity(builtInMode)
                                } else {
                                    onToggleXmlEffectOpacity(resolvedActiveEffect)
                                }
                            }
                        )

                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(999.dp))
                                .background(MinimalistRoyalBlue)
                                .clickable(onClick = {
                                    if (builtInMode != null) {
                                        onApplyEffect(builtInMode)
                                    } else {
                                        onApplyXmlEffect(resolvedActiveEffect)
                                    }
                                })
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                                .semantics { contentDescription = "Apply" }
                                .testTag("outline_effect_apply_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Apply",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                if (resolvedActiveEffect.source == XmlEffectSource.IMPORTED) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onAttachThumbnailClick(resolvedActiveEffect) },
                            shape = RoundedCornerShape(999.dp),
                            colors = studioOutlinedButtonColors(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("outline_xml_attach_thumb_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = "Set Effect Thumbnail",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Thumbnail PNG",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }
                        OutlinedButton(
                            onClick = { onDeleteImportedEffect(resolvedActiveEffect) },
                            shape = RoundedCornerShape(999.dp),
                            colors = studioOutlinedButtonColors(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("outline_xml_delete_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete Imported Effect",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Remove",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (!diagnosticWarning.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(StudioAmber.copy(alpha = 0.14f))
                            .border(1.dp, StudioAmber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("outline_xml_diagnostic_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = "Effect Diagnostic",
                            tint = StudioAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = diagnosticWarning,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Dynamic XML Control Rendering
                val updateParamValue: (String, String, XmlEffectControlSpec?) -> Unit = { paramId, rawValue, spec ->
                    if (builtInMode != null) {
                        onUpdateDraftAccent { prev ->
                            applyBuiltInXmlParamChange(
                                prev = prev,
                                builtInMode = builtInMode,
                                paramId = paramId,
                                newValue = rawValue,
                                sliderSpec = spec as? XmlEffectControlSpec.SliderSpec
                            )
                        }
                    } else {
                        onUpdateXmlParam(resolvedActiveEffect.name, paramId, rawValue)
                    }
                }

                val performResetAll: () -> Unit = {
                    if (builtInMode != null) {
                        onUpdateDraftAccent { prev ->
                            prev.resetEffectTab(builtInMode) { base ->
                                XmlEffectDefinition.applyBuiltInXmlDefaults(resolvedActiveEffect, base)
                            }
                        }
                    } else {
                        onResetXmlEffect(resolvedActiveEffect)
                    }
                }

                if (resolvedActiveEffect.controls.isEmpty()) {
                    Text(
                        text = resolvedActiveEffect.description.ifBlank { "No adjustable parameters defined in XML." },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    resolvedActiveEffect.controls.forEach { spec ->
                        if (XmlEffectDefinition.evaluateVisibleWhen(spec.visibleWhen, currentParams)) {
                            DynamicXmlControlItem(
                                effect = resolvedActiveEffect,
                                spec = spec,
                                currentParams = currentParams,
                                onValueChange = { paramId, newVal ->
                                    updateParamValue(paramId, newVal, spec)
                                },
                                onResetAll = performResetAll,
                                onOpenPalette = { paramId, argb ->
                                    paletteRequest = DynamicPaletteRequest(paramId, argb)
                                },
                                onTriggerEyedropper = { colorSpec ->
                                    val mappedTarget = colorSpec.eyedropperTargetName?.let { name ->
                                        runCatching { EyedropperTarget.valueOf(name) }.getOrNull()
                                    }
                                    if (builtInMode != null && mappedTarget != null) {
                                        onLaunchEyedropper(mappedTarget)
                                    } else {
                                        onLaunchXmlEyedropper(resolvedActiveEffect.name, colorSpec.id)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    val activePalette = paletteRequest
    if (activePalette != null) {
        ColorPalettePickerDialog(
            initialArgb = activePalette.initialArgb,
            onColorSelected = { chosenArgb ->
                val resolvedEffect = resolvedActiveEffect
                if (resolvedEffect != null) {
                    val builtInMode = resolvedEffect.builtInOutlineMode
                    val formatted = XmlEffectDefinition.formatArgbHex(chosenArgb)
                    if (builtInMode != null) {
                        onUpdateDraftAccent { prev ->
                            applyBuiltInXmlParamChange(
                                prev = prev,
                                builtInMode = builtInMode,
                                paramId = activePalette.paramId,
                                newValue = formatted,
                                sliderSpec = null
                            )
                        }
                    } else {
                        onUpdateXmlParam(resolvedEffect.name, activePalette.paramId, formatted)
                    }
                }
                paletteRequest = null
            },
            onDismiss = { paletteRequest = null }
        )
    }
}

@Composable
private fun DynamicXmlControlItem(
    effect: XmlEffectDefinition,
    spec: XmlEffectControlSpec,
    currentParams: Map<String, String>,
    onValueChange: (paramId: String, value: String) -> Unit,
    onResetAll: () -> Unit,
    onOpenPalette: (paramId: String, initialArgb: Long) -> Unit,
    onTriggerEyedropper: (XmlEffectControlSpec.ColorSpec) -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    when (spec) {
        is XmlEffectControlSpec.SliderSpec -> {
            val rawVal = (currentParams[spec.id]?.toFloatOrNull() ?: spec.defaultValue)
                .let { v ->
                    if (spec.wrapPeriod != null && spec.wrapPeriod > 0f) v
                    else v.coerceIn(spec.minValue, spec.maxValue)
                }
            val sliderTag = spec.testTag ?: "xml_slider_${spec.id}"
            val formatValueFn: (Float) -> String = { v ->
                when (spec.format) {
                    XmlValueFormat.DEGREES -> "${v.roundToInt()}°"
                    XmlValueFormat.INTEGER -> "${v.roundToInt()}"
                    XmlValueFormat.FLOAT -> String.format("%.2f", v)
                    XmlValueFormat.PERCENT_DIRECT -> "${(v * 100f).roundToInt()}%"
                    XmlValueFormat.PERCENT -> {
                        val span = (spec.maxValue - spec.minValue).coerceAtLeast(0.0001f)
                        "${(((v - spec.minValue) / span) * 100f).roundToInt().coerceIn(0, 100)}%"
                    }
                }
            }
            val span = spec.wrapPeriod ?: (spec.maxValue - spec.minValue).coerceAtLeast(1f)
            val isAtDefault = abs(rawVal - spec.defaultValue) < maxOf(0.01f, span * 0.01f)
            val trailingReset: (@Composable () -> Unit)? = if (spec.resetButton) {
                {
                    TextButton(
                        onClick = { onValueChange(spec.id, spec.defaultValue.toString()) },
                        enabled = !isAtDefault,
                        colors = studioTextButtonColors(),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag(spec.resetTestTag ?: "xml_reset_${spec.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset ${spec.label}",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(spec.resetLabel, style = MaterialTheme.typography.labelMedium)
                    }
                }
            } else null

            InfiniteSliderRow(
                label = spec.label,
                value = rawVal,
                onValueChange = { next ->
                    val clamped = if (spec.wrapPeriod != null && spec.wrapPeriod > 0f) {
                        next
                    } else {
                        next.coerceIn(spec.minValue, spec.maxValue)
                    }
                    onValueChange(spec.id, clamped.toString())
                },
                onValueChangeFinished = {},
                minValue = spec.minValue,
                maxValue = spec.maxValue,
                wrapPeriod = spec.wrapPeriod,
                sliderTag = sliderTag,
                sensitivityPerFullSwipe = span,
                formatValue = formatValueFn,
                trailingHeaderContent = trailingReset
            )

            if (spec.presets.isNotEmpty()) {
                val prefix = spec.presetTagPrefix ?: "xml_preset_${spec.id}"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    spec.presets.forEach { presetVal ->
                        val selected = abs(rawVal - presetVal) < maxOf(0.05f, span * 0.006f)
                        val chipLabel = when (spec.format) {
                            XmlValueFormat.DEGREES -> "${presetVal.roundToInt()}°"
                            XmlValueFormat.INTEGER -> "${presetVal.roundToInt()}"
                            XmlValueFormat.PERCENT_DIRECT -> "${(presetVal * 100f).roundToInt()}%"
                            XmlValueFormat.FLOAT -> if (presetVal % 1f == 0f) "${presetVal.toInt()}" else String.format("%.2f", presetVal)
                            XmlValueFormat.PERCENT -> if (presetVal % 1f == 0f) "${presetVal.toInt()}" else String.format("%.2f", presetVal)
                        }
                        ThreeDPillChip(
                            label = chipLabel,
                            selected = selected,
                            tag = "${prefix}_${if (presetVal % 1f == 0f) presetVal.roundToInt().toString() else presetVal.toString()}",
                            onClick = { onValueChange(spec.id, presetVal.toString()) }
                        )
                    }
                }
            }
        }

        is XmlEffectControlSpec.SelectorSpec -> {
            val selectedVal = currentParams[spec.id] ?: spec.defaultValue
            val prefix = spec.testTagPrefix ?: "xml_selector_${spec.id}"
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            if (spec.style == XmlSelectorStyle.DROPDOWN) {
                var expanded by remember(spec.id, selectedVal) { mutableStateOf(false) }
                val activeChoice = spec.choices.firstOrNull { it.value.equals(selectedVal, ignoreCase = true) }
                    ?: spec.choices.firstOrNull()
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = studioOutlinedButtonColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag(prefix)
                    ) {
                        Text(
                            text = activeChoice?.label ?: selectedVal,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Start
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = "Select ${spec.label}"
                        )
                    }
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        spec.choices.forEach { choice ->
                            DropdownMenuItem(
                                text = { Text(choice.label) },
                                onClick = {
                                    onValueChange(spec.id, choice.value)
                                    expanded = false
                                },
                                modifier = Modifier.testTag("${prefix}_${choice.value.lowercase()}")
                            )
                        }
                    }
                }
            } else if (spec.equalWidth) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    spec.choices.forEach { choice ->
                        val selected = selectedVal.equals(choice.value, ignoreCase = true)
                        ThreeDPillChip(
                            label = choice.label,
                            selected = selected,
                            tag = "${prefix}_${choice.value.lowercase()}",
                            onClick = { onValueChange(spec.id, choice.value) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    spec.choices.forEach { choice ->
                        val selected = selectedVal.equals(choice.value, ignoreCase = true)
                        ThreeDPillChip(
                            label = choice.label,
                            selected = selected,
                            tag = "${prefix}_${choice.value.lowercase()}",
                            onClick = { onValueChange(spec.id, choice.value) }
                        )
                    }
                }
            }
        }

        is XmlEffectControlSpec.ColorSpec -> {
            val selectedArgb = XmlEffectDefinition.parseArgbHex(currentParams[spec.id], spec.defaultArgb)
            if (spec.label.isNotEmpty()) {
                Text(
                    text = spec.label,
                    style = if (spec.smallLabel) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    fontWeight = if (spec.smallLabel) FontWeight.Medium else FontWeight.SemiBold,
                    color = if (spec.smallLabel) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )
            }
            OutlineColorSwatchesRow(
                selectedArgb = selectedArgb,
                tagPrefix = spec.testTagPrefix ?: "xml_color_${spec.id}",
                onOpenPalette = { onOpenPalette(spec.id, selectedArgb) },
                onLaunchEyedropper = { onTriggerEyedropper(spec) },
                onSelectColor = { c -> onValueChange(spec.id, XmlEffectDefinition.formatArgbHex(c)) }
            )
        }

        is XmlEffectControlSpec.SwitchSpec -> {
            val checked = currentParams[spec.id]?.equals("true", ignoreCase = true) ?: spec.defaultValue
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = spec.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Switch(
                    checked = checked,
                    onCheckedChange = { onValueChange(spec.id, it.toString()) },
                    modifier = Modifier.testTag(spec.testTag ?: "xml_switch_${spec.id}")
                )
            }
        }

        is XmlEffectControlSpec.PointSpec -> {
            val parts = (currentParams[spec.id] ?: "${spec.defaultX},${spec.defaultY}")
                .split(',').mapNotNull { it.trim().toFloatOrNull() }
            val px = parts.getOrElse(0) { spec.defaultX }.coerceIn(spec.minValue, spec.maxValue)
            val py = parts.getOrElse(1) { spec.defaultY }.coerceIn(spec.minValue, spec.maxValue)
            val span = (spec.maxValue - spec.minValue).coerceAtLeast(1f)
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            InfiniteSliderRow(
                label = "${spec.label} X",
                value = px,
                onValueChange = { nx ->
                    onValueChange(spec.id, "${nx.coerceIn(spec.minValue, spec.maxValue)},$py")
                },
                minValue = spec.minValue,
                maxValue = spec.maxValue,
                sliderTag = "${spec.testTag ?: "xml_point_${spec.id}"}_x",
                sensitivityPerFullSwipe = span,
                formatValue = { String.format("%.2f", it) }
            )
            InfiniteSliderRow(
                label = "${spec.label} Y",
                value = py,
                onValueChange = { ny ->
                    onValueChange(spec.id, "$px,${ny.coerceIn(spec.minValue, spec.maxValue)}")
                },
                minValue = spec.minValue,
                maxValue = spec.maxValue,
                sliderTag = "${spec.testTag ?: "xml_point_${spec.id}"}_y",
                sensitivityPerFullSwipe = span,
                formatValue = { String.format("%.2f", it) }
            )
        }

        is XmlEffectControlSpec.XyzSpec -> {
            val parts = (currentParams[spec.id] ?: "${spec.defaultX},${spec.defaultY},${spec.defaultZ}")
                .split(',').mapNotNull { it.trim().toFloatOrNull() }
            val vx = parts.getOrElse(0) { spec.defaultX }.coerceIn(spec.minValue, spec.maxValue)
            val vy = parts.getOrElse(1) { spec.defaultY }.coerceIn(spec.minValue, spec.maxValue)
            val vz = parts.getOrElse(2) { spec.defaultZ }.coerceIn(spec.minValue, spec.maxValue)
            val span = (spec.maxValue - spec.minValue).coerceAtLeast(1f)
            Text(
                text = spec.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            InfiniteSliderRow(
                label = "X",
                value = vx,
                onValueChange = { nx -> onValueChange(spec.id, "${nx.coerceIn(spec.minValue, spec.maxValue)},$vy,$vz") },
                minValue = spec.minValue,
                maxValue = spec.maxValue,
                sliderTag = "${spec.testTag ?: "xml_xyz_${spec.id}"}_x",
                sensitivityPerFullSwipe = span,
                formatValue = { if (spec.isRotation) "${it.roundToInt()}°" else "${it.roundToInt()}" }
            )
            InfiniteSliderRow(
                label = "Y",
                value = vy,
                onValueChange = { ny -> onValueChange(spec.id, "$vx,${ny.coerceIn(spec.minValue, spec.maxValue)},$vz") },
                minValue = spec.minValue,
                maxValue = spec.maxValue,
                sliderTag = "${spec.testTag ?: "xml_xyz_${spec.id}"}_y",
                sensitivityPerFullSwipe = span,
                formatValue = { if (spec.isRotation) "${it.roundToInt()}°" else "${it.roundToInt()}" }
            )
            InfiniteSliderRow(
                label = "Z",
                value = vz,
                onValueChange = { nz -> onValueChange(spec.id, "$vx,$vy,${nz.coerceIn(spec.minValue, spec.maxValue)}") },
                minValue = spec.minValue,
                maxValue = spec.maxValue,
                sliderTag = "${spec.testTag ?: "xml_xyz_${spec.id}"}_z",
                sensitivityPerFullSwipe = span,
                formatValue = { if (spec.isRotation) "${it.roundToInt()}°" else "${it.roundToInt()}" }
            )
        }

        is XmlEffectControlSpec.GradientPreviewSpec -> {
            val c1 = XmlEffectDefinition.parseArgbHex(currentParams[spec.startParam], 0xFF1A1A1AL)
            val c2 = XmlEffectDefinition.parseArgbHex(currentParams[spec.endParam], 0xFF0A3D91L)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(c1.toInt()), Color(c2.toInt()))
                        )
                    )
                    .border(1.dp, styleColors.glassBorderSubtle, RoundedCornerShape(999.dp))
                    .testTag(spec.testTag ?: "xml_gradient_${spec.id}")
            )
        }

        is XmlEffectControlSpec.TipSpec -> {
            Text(
                text = spec.text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        is XmlEffectControlSpec.SectionSpec -> {
            Text(
                text = spec.text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        is XmlEffectControlSpec.ActionSpec -> {
            OutlinedButton(
                onClick = onResetAll,
                shape = RoundedCornerShape(999.dp),
                colors = studioOutlinedButtonColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag(spec.testTag ?: "xml_action_${spec.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = spec.label,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(spec.label, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private fun applyBuiltInXmlParamChange(
    prev: LayerAccentStyle,
    builtInMode: LayerAccentMode,
    paramId: String,
    newValue: String,
    sliderSpec: XmlEffectControlSpec.SliderSpec?
): LayerAccentStyle {
    return when (paramId) {
        "outlineWidth" -> {
            val w = (newValue.toFloatOrNull() ?: prev.outlineWidth).coerceIn(0f, 28f)
            val updated = prev.copy(mode = LayerAccentMode.OUTLINE, outlineWidth = w)
            val autoThreshold = sliderSpec?.autoEnableThreshold
            if (autoThreshold != null && w > autoThreshold && !updated.isEffectActive(LayerAccentMode.OUTLINE)) {
                updated.withEffectEnabled(LayerAccentMode.OUTLINE, true)
            } else {
                updated
            }
        }
        "accentColorArgb" -> prev.copy(accentColorArgb = XmlEffectDefinition.parseArgbHex(newValue, prev.accentColorArgb))
        "bgCornerRadius" -> prev.copy(
            mode = LayerAccentMode.BACKGROUND,
            bgCornerRadius = (newValue.toFloatOrNull() ?: prev.bgCornerRadius).coerceIn(0f, 48f),
            bgPadding = prev.bgPadding.coerceIn(0f, 48f),
            bgPaddingLeft = null,
            bgPaddingRight = null,
            bgPaddingTop = null,
            bgPaddingBottom = null
        )
        "bgPadding" -> prev.copy(
            mode = LayerAccentMode.BACKGROUND,
            bgPadding = (newValue.toFloatOrNull() ?: prev.bgPadding).coerceIn(0f, 48f),
            bgPaddingLeft = null,
            bgPaddingRight = null,
            bgPaddingTop = null,
            bgPaddingBottom = null
        )
        "threeDType" -> {
            val type = runCatching { ThreeDStyleType.valueOf(newValue) }.getOrNull() ?: prev.threeDType
            prev.copy(mode = LayerAccentMode.THREE_D, threeDType = type)
        }
        "threeDColorMode" -> {
            val cm = runCatching { ThreeDColorMode.valueOf(newValue) }.getOrNull() ?: prev.threeDColorMode
            prev.copy(mode = LayerAccentMode.THREE_D, threeDColorMode = cm)
        }
        "threeDDepth" -> prev.copy(
            mode = LayerAccentMode.THREE_D,
            threeDDepth = (newValue.toFloatOrNull() ?: prev.threeDDepth).coerceIn(0f, 60f)
        )
        "threeDAngleDeg" -> prev.copy(
            mode = LayerAccentMode.THREE_D,
            threeDAngleDeg = newValue.toFloatOrNull() ?: prev.threeDAngleDeg
        )
        "threeDDarken" -> prev.copy(
            mode = LayerAccentMode.THREE_D,
            threeDDarken = (newValue.toFloatOrNull() ?: prev.threeDDarken).coerceIn(0f, 1f)
        )
        "threeDColorArgb" -> prev.copy(
            mode = LayerAccentMode.THREE_D,
            threeDColorArgb = XmlEffectDefinition.parseArgbHex(newValue, prev.threeDColorArgb)
        )
        "threeDGradientEndArgb" -> prev.copy(
            mode = LayerAccentMode.THREE_D,
            threeDGradientEndArgb = XmlEffectDefinition.parseArgbHex(newValue, prev.threeDGradientEndArgb)
        )
        "threeDPerspective" -> prev.copy(
            mode = LayerAccentMode.THREE_D,
            threeDPerspective = (newValue.toFloatOrNull() ?: prev.threeDPerspective).coerceIn(0f, 1f)
        )
        "threeDOpacity" -> prev.copy(
            mode = LayerAccentMode.THREE_D,
            threeDOpacity = (newValue.toFloatOrNull() ?: prev.threeDOpacity).coerceIn(0f, 1f)
        )
        "threeDBlur" -> prev.copy(
            mode = LayerAccentMode.THREE_D,
            threeDBlur = (newValue.toFloatOrNull() ?: prev.threeDBlur).coerceIn(0f, 24f)
        )
        "threeDRimWidth" -> prev.copy(
            mode = LayerAccentMode.THREE_D,
            threeDRimWidth = (newValue.toFloatOrNull() ?: prev.threeDRimWidth).coerceIn(0f, 14f)
        )
        "threeDRimColorArgb" -> prev.copy(
            mode = LayerAccentMode.THREE_D,
            threeDRimColorArgb = XmlEffectDefinition.parseArgbHex(newValue, prev.threeDRimColorArgb)
        )
        "shadowThickness" -> prev.copy(
            mode = LayerAccentMode.SHADOW,
            shadowThickness = (newValue.toFloatOrNull() ?: prev.shadowThickness).coerceIn(0f, 40f)
        )
        "shadowDistance" -> prev.copy(
            mode = LayerAccentMode.SHADOW,
            shadowDistance = (newValue.toFloatOrNull() ?: prev.shadowDistance).coerceIn(0f, 60f)
        )
        "shadowColorArgb" -> prev.copy(
            mode = LayerAccentMode.SHADOW,
            shadowColorArgb = XmlEffectDefinition.parseArgbHex(newValue, prev.shadowColorArgb)
        )
        else -> prev.copy(mode = builtInMode)
    }
}

@Composable
fun EffectTogglePill(
    enabled: Boolean,
    tag: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    prefixLabel: String? = null
) {
    val style = StudioStyleTheme.colors
    val labelText = if (prefixLabel != null) {
        "$prefixLabel ${if (enabled) "ON" else "OFF"}"
    } else {
        if (enabled) "ON" else "OFF"
    }
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (enabled) MinimalistRoyalBlue else if (style.isDark) Color(0xFF232A44) else Color(0xFFE2E8F0)
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 11.dp, vertical = 6.dp)
            .semantics { contentDescription = labelText }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (enabled) Color.White else style.ink,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ThreeDPillChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .then(
                if (selected) {
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MinimalistRoyalBlue)
                } else {
                    Modifier.neumorphicRecessed(
                        cornerRadius = 999.dp,
                        surfaceOverride = style.neuRecessed
                    )
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OutlineColorSwatchesRow(
    selectedArgb: Long,
    tagPrefix: String,
    onOpenPalette: () -> Unit,
    onLaunchEyedropper: () -> Unit,
    onSelectColor: (Long) -> Unit
) {
    val swatches = remember {
        (listOf(0xFF000000L, 0xFFFFFFFFL) + LAYER_COLORS).distinct()
    }
    val ink = StudioStyleTheme.colors.ink
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.5.dp, ink.copy(alpha = 0.45f), CircleShape)
                .clickable(onClick = onLaunchEyedropper)
                .testTag("${tagPrefix}_eyedropper"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Colorize,
                contentDescription = "Pick Color with Pen Tool",
                tint = ink,
                modifier = Modifier.size(16.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(
                    Brush.sweepGradient(
                        listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                    )
                )
                .border(1.5.dp, Color.White, CircleShape)
                .clickable(onClick = onOpenPalette)
                .testTag("${tagPrefix}_palette"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Palette,
                contentDescription = "Open Color Palette",
                tint = Color.White,
                modifier = Modifier.size(15.dp)
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            swatches.forEachIndexed { idx, argb ->
                val selected = selectedArgb == argb
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(argb.toInt()))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) StudioEmerald else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable { onSelectColor(argb) }
                        .testTag("${tagPrefix}_swatch_$idx")
                )
            }
        }
    }
}

@Composable
private fun rememberXmlThumbnailBitmap(thumbnailPath: String?): ImageBitmap? {
    val context = LocalContext.current
    return remember(thumbnailPath) {
        if (thumbnailPath.isNullOrBlank()) return@remember null
        runCatching {
            if (thumbnailPath.startsWith("asset://")) {
                val assetRel = thumbnailPath.removePrefix("asset://")
                context.assets.open(assetRel).use { input ->
                    BitmapFactory.decodeStream(input)?.asImageBitmap()
                }
            } else {
                BitmapFactory.decodeFile(thumbnailPath)?.asImageBitmap()
            }
        }.getOrNull()
    }
}

@Composable
private fun XmlEffectCard(
    effect: XmlEffectDefinition,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    val cardBg = if (style.isDark) Color(0xFF1A2240) else Color(0xFF222A44)
    val selectedBorder = if (selected) style.minimalistPrimary else null
    val thumbBitmap = rememberXmlThumbnailBitmap(effect.thumbnailPath)
    val builtInMode = effect.builtInOutlineMode
    val cardTag = if (builtInMode != null) {
        "outline_mode_card_${builtInMode.name.lowercase()}"
    } else {
        "outline_mode_card_${effect.fileStem.lowercase().replace(Regex("[^a-z0-9_]"), "_")}"
    }

    // If a built-in XML's name matches its original stem, the PNG thumbnail already renders its stylized artwork.
    // Whenever an imported XML is displayed (or a built-in XML's name was edited in XML), show the dynamic XML name label cleanly!
    val showDynamicNameBadge = effect.source == XmlEffectSource.IMPORTED ||
        builtInMode == null ||
        !effect.name.equals(effect.fileStem, ignoreCase = true)

    Box(
        modifier = modifier
            .height(74.dp)
            .neumorphicRaised(
                cornerRadius = 16.dp,
                surfaceOverride = cardBg,
                selectedBorderColor = selectedBorder,
                borderWidth = if (selected) 1.75.dp else 1.dp
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = effect.name }
            .testTag(cardTag),
        contentAlignment = Alignment.Center
    ) {
        if (thumbBitmap != null) {
            Image(
                bitmap = thumbBitmap,
                contentDescription = effect.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
            )
            if (showDynamicNameBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.58f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = effect.name,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = effect.name,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }

        if (onDelete != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .clickable(onClick = onDelete)
                    .semantics { contentDescription = "Delete ${effect.name}" }
                    .testTag("outline_delete_imported_${effect.fileStem.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove ${effect.name}",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }

        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Adjust ${effect.name}",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}
