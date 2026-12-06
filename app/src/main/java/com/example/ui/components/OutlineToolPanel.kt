package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.EditorLayer
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.ThreeDColorMode
import com.example.model.ThreeDStyleType
import com.example.ui.EyedropperTarget
import com.example.ui.StudioViewModel
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import com.example.ui.theme.studioOutlinedButtonColors
import com.example.ui.theme.studioTextButtonColors
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DEFAULT_OUTLINE_WIDTH = 6f
private const val DEFAULT_OUTLINE_BG_SIZE = 12f
private const val DEFAULT_OUTLINE_BG_CORNER = 14f

private val OUTLINE_CARD_GRID_MODES = listOf(
    LayerAccentMode.OUTLINE,
    LayerAccentMode.BACKGROUND,
    LayerAccentMode.THREE_D,
    LayerAccentMode.SHADOW
)

private val QUICK_ANGLE_PRESETS = listOf(45f, 90f, 135f, 225f, 315f)

private enum class OutlinePaletteTarget {
    ACCENT,
    THREE_D_COLOR_1,
    THREE_D_COLOR_2,
    THREE_D_RIM,
    SHADOW
}

@Composable
fun OutlineToolPanel(
    selectedLayer: EditorLayer?,
    draftAccent: LayerAccentStyle? = null,
    activeDetailMode: LayerAccentMode? = null,
    onOpenEffectDetail: (LayerAccentMode, (LayerAccentStyle, LayerAccentMode) -> LayerAccentStyle) -> Unit = { _, _ -> },
    onCloseEffectDetail: () -> Unit = {},
    onToggleEffectOpacity: (LayerAccentMode) -> Unit = {},
    onApplyEffect: (LayerAccentMode) -> Unit = {},
    onUpdateDraftAccent: ((LayerAccentStyle) -> LayerAccentStyle) -> Unit = {},
    onLaunchEyedropper: (EyedropperTarget) -> Unit
) {
    if (selectedLayer == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Select a text or photo layer to edit outline styles.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val stageAccent: ((LayerAccentStyle) -> LayerAccentStyle) -> Unit = { updater ->
        onUpdateDraftAccent(updater)
    }

    val layerAccent = StudioViewModel.representativeAccentStyle(selectedLayer)
    val currentAccent = draftAccent ?: layerAccent
    val activeUiMode = when (activeDetailMode) {
        LayerAccentMode.REVERSE_OUTLINE -> LayerAccentMode.OUTLINE
        LayerAccentMode.REVERSE_BACKGROUND -> LayerAccentMode.BACKGROUND
        else -> activeDetailMode
    }
    var activePaletteTarget by remember(selectedLayer.id) { mutableStateOf<OutlinePaletteTarget?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag("outline_tool_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val isSupportedOutlineTabMode = activeUiMode == LayerAccentMode.OUTLINE ||
            activeUiMode == LayerAccentMode.BACKGROUND ||
            activeUiMode == LayerAccentMode.THREE_D ||
            activeUiMode == LayerAccentMode.SHADOW

        if (activeUiMode == null || !isSupportedOutlineTabMode) {
            // 2x2 OutlineModeCard Grid: Outline, Background, 3D, Shadow
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("outline_mode_card_grid"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OUTLINE_CARD_GRID_MODES.chunked(2).forEach { rowModes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowModes.forEach { mode ->
                            val isSelected = layerAccent.isEffectActive(mode)
                            OutlineModeCard(
                                mode = mode,
                                selected = isSelected,
                                onClick = {
                                    onOpenEffectDetail(mode, ::applyTabDefaults)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(2 - rowModes.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            val modeTitle = when (activeUiMode) {
                LayerAccentMode.BACKGROUND -> "Background"
                LayerAccentMode.THREE_D -> "3D"
                LayerAccentMode.SHADOW -> "Shadow"
                else -> "Outline"
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("outline_detail_controls"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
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
                            text = modeTitle,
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
                        val isCurrentModeEnabled = currentAccent.isEffectActive(activeUiMode)
                        EffectTogglePill(
                            enabled = isCurrentModeEnabled,
                            prefixLabel = "Opacity",
                            tag = "outline_effect_toggle_switch",
                            onToggle = {
                                onToggleEffectOpacity(activeUiMode)
                            }
                        )

                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(999.dp))
                                .background(MinimalistRoyalBlue)
                                .clickable(onClick = { onApplyEffect(activeUiMode) })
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

                when (activeUiMode) {
                    LayerAccentMode.OUTLINE -> {
                        SmoothHorizontalSliderRow(
                            label = "Thickness",
                            value = currentAccent.outlineWidth.coerceIn(0f, 28f),
                            maxValue = 28f,
                            sliderTag = "outline_thickness_slider",
                            onValueChange = { w ->
                                stageAccent { prev ->
                                    val clamped = w.coerceIn(0f, 28f)
                                    val updated = prev.copy(
                                        mode = LayerAccentMode.OUTLINE,
                                        outlineWidth = clamped
                                    )
                                    if (clamped > 0.05f && !updated.isEffectActive(LayerAccentMode.OUTLINE)) {
                                        updated.withEffectEnabled(LayerAccentMode.OUTLINE, true)
                                    } else {
                                        updated
                                    }
                                }
                            },
                            onCommit = {}
                        )

                        Text(
                            text = "Color",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlineColorSwatchesRow(
                            selectedArgb = currentAccent.accentColorArgb,
                            tagPrefix = "outline_color",
                            onOpenPalette = { activePaletteTarget = OutlinePaletteTarget.ACCENT },
                            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.FILTER_ACCENT) },
                            onSelectColor = { c ->
                                stageAccent { it.copy(accentColorArgb = c) }
                            }
                        )
                    }

                    LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> {
                        SmoothHorizontalSliderRow(
                            label = "Radius",
                            value = currentAccent.bgCornerRadius.coerceIn(0f, 48f),
                            maxValue = 48f,
                            sliderTag = "outline_bg_radius_slider",
                            onValueChange = { r ->
                                stageAccent { prev ->
                                    prev.copy(
                                        mode = LayerAccentMode.BACKGROUND,
                                        bgCornerRadius = r.coerceIn(0f, 48f),
                                        bgPadding = prev.bgPadding.coerceIn(0f, 48f),
                                        bgPaddingLeft = null,
                                        bgPaddingRight = null,
                                        bgPaddingTop = null,
                                        bgPaddingBottom = null
                                    )
                                }
                            },
                            onCommit = {}
                        )

                        BackgroundSizeSliderRow(
                            value = currentAccent.bgPadding,
                            onValueChange = { nextSize ->
                                stageAccent { prev ->
                                    prev.copy(
                                        mode = LayerAccentMode.BACKGROUND,
                                        bgPadding = nextSize.coerceIn(0f, 48f),
                                        bgPaddingLeft = null,
                                        bgPaddingRight = null,
                                        bgPaddingTop = null,
                                        bgPaddingBottom = null
                                    )
                                }
                            },
                            onReset = {
                                stageAccent { prev ->
                                    prev.copy(
                                        mode = LayerAccentMode.BACKGROUND,
                                        bgPadding = DEFAULT_OUTLINE_BG_SIZE,
                                        bgPaddingLeft = null,
                                        bgPaddingRight = null,
                                        bgPaddingTop = null,
                                        bgPaddingBottom = null
                                    )
                                }
                            },
                            onCommit = {}
                        )

                        Text(
                            text = "Color",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlineColorSwatchesRow(
                            selectedArgb = currentAccent.accentColorArgb,
                            tagPrefix = "outline_color",
                            onOpenPalette = { activePaletteTarget = OutlinePaletteTarget.ACCENT },
                            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.FILTER_ACCENT) },
                            onSelectColor = { c ->
                                stageAccent { it.copy(accentColorArgb = c) }
                            }
                        )
                    }

                    LayerAccentMode.THREE_D -> {
                        ThreeDControlsSection(
                            accent = currentAccent,
                            onUpdateAccent = { updater ->
                                stageAccent { prev ->
                                    updater(prev).copy(mode = LayerAccentMode.THREE_D)
                                }
                            },
                            onCommit = {},
                            onOpenPalette = { target -> activePaletteTarget = target },
                            onLaunchEyedropper = onLaunchEyedropper
                        )
                    }

                    LayerAccentMode.SHADOW -> {
                        SmoothHorizontalSliderRow(
                            label = "Thickness",
                            value = currentAccent.shadowThickness.coerceIn(0f, 40f),
                            maxValue = 40f,
                            sliderTag = "outline_shadow_thickness_slider",
                            onValueChange = { th ->
                                stageAccent { prev ->
                                    prev.copy(
                                        mode = LayerAccentMode.SHADOW,
                                        shadowThickness = th.coerceIn(0f, 40f)
                                    )
                                }
                            },
                            onCommit = {}
                        )

                        SmoothHorizontalSliderRow(
                            label = "Distance",
                            value = currentAccent.shadowDistance.coerceIn(0f, 60f),
                            maxValue = 60f,
                            sliderTag = "outline_shadow_distance_slider",
                            onValueChange = { dist ->
                                stageAccent { prev ->
                                    prev.copy(
                                        mode = LayerAccentMode.SHADOW,
                                        shadowDistance = dist.coerceIn(0f, 60f)
                                    )
                                }
                            },
                            onCommit = {}
                        )

                        Text(
                            text = "Color",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlineColorSwatchesRow(
                            selectedArgb = currentAccent.shadowColorArgb,
                            tagPrefix = "outline_shadow_color",
                            onOpenPalette = { activePaletteTarget = OutlinePaletteTarget.SHADOW },
                            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_SHADOW_COLOR) },
                            onSelectColor = { c ->
                                stageAccent { it.copy(shadowColorArgb = c) }
                            }
                        )
                    }
                }
            }
        }
    }

    val paletteTarget = activePaletteTarget
    if (paletteTarget != null) {
        val initialSeed = when (paletteTarget) {
            OutlinePaletteTarget.ACCENT -> currentAccent.accentColorArgb
            OutlinePaletteTarget.THREE_D_COLOR_1 -> currentAccent.threeDColorArgb
            OutlinePaletteTarget.THREE_D_COLOR_2 -> currentAccent.threeDGradientEndArgb
            OutlinePaletteTarget.THREE_D_RIM -> currentAccent.threeDRimColorArgb
            OutlinePaletteTarget.SHADOW -> currentAccent.shadowColorArgb
        }
        ColorPalettePickerDialog(
            initialArgb = initialSeed,
            onColorSelected = { chosenArgb ->
                stageAccent { prev ->
                    when (paletteTarget) {
                        OutlinePaletteTarget.ACCENT -> prev.copy(accentColorArgb = chosenArgb)
                        OutlinePaletteTarget.THREE_D_COLOR_1 -> prev.copy(threeDColorArgb = chosenArgb)
                        OutlinePaletteTarget.THREE_D_COLOR_2 -> prev.copy(threeDGradientEndArgb = chosenArgb)
                        OutlinePaletteTarget.THREE_D_RIM -> prev.copy(threeDRimColorArgb = chosenArgb)
                        OutlinePaletteTarget.SHADOW -> prev.copy(shadowColorArgb = chosenArgb)
                    }
                }
                activePaletteTarget = null
            },
            onDismiss = { activePaletteTarget = null }
        )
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
private fun ThreeDControlsSection(
    accent: LayerAccentStyle,
    onUpdateAccent: ((LayerAccentStyle) -> LayerAccentStyle) -> Unit,
    onCommit: () -> Unit,
    onOpenPalette: (OutlinePaletteTarget) -> Unit,
    onLaunchEyedropper: (EyedropperTarget) -> Unit
) {
    val styleColors = StudioStyleTheme.colors

    // 1. 3D Shadow Type selector pills
    Text(
        text = "3D Type",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ThreeDStyleType.entries.forEach { styleType ->
            val selected = accent.threeDType == styleType
            ThreeDPillChip(
                label = styleType.label,
                selected = selected,
                tag = "outline_3d_type_${styleType.name.lowercase()}",
                onClick = {
                    onUpdateAccent { it.copy(threeDType = styleType) }
                    onCommit()
                }
            )
        }
    }

    // 2. Depth slider (0%-100%)
    InfiniteSliderRow(
        label = "Depth",
        value = accent.threeDDepth.coerceIn(0f, 60f),
        onValueChange = { d -> onUpdateAccent { it.copy(threeDDepth = d.coerceIn(0f, 60f)) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 60f,
        sliderTag = "outline_3d_depth_slider",
        sensitivityPerFullSwipe = 60f,
        formatValue = { "${((it / 60f) * 100f).roundToInt()}%" }
    )

    // 3. Angle slider + quick-direction chips
    InfiniteSliderRow(
        label = "Angle",
        value = accent.threeDAngleDeg,
        onValueChange = { a -> onUpdateAccent { it.copy(threeDAngleDeg = a) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 360f,
        wrapPeriod = 360f,
        sliderTag = "outline_3d_angle_slider",
        sensitivityPerFullSwipe = 360f,
        formatValue = { "${it.roundToInt()}°" }
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        QUICK_ANGLE_PRESETS.forEach { presetDeg ->
            val selected = abs(accent.threeDAngleDeg - presetDeg) < 2f
            ThreeDPillChip(
                label = "${presetDeg.roundToInt()}°",
                selected = selected,
                tag = "outline_3d_angle_preset_${presetDeg.roundToInt()}",
                onClick = {
                    onUpdateAccent { it.copy(threeDAngleDeg = presetDeg) }
                    onCommit()
                }
            )
        }
    }

    // 4. Darken slider
    InfiniteSliderRow(
        label = "Darken",
        value = accent.threeDDarken,
        onValueChange = { dk -> onUpdateAccent { it.copy(threeDDarken = dk) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 1f,
        sliderTag = "outline_3d_darken_slider",
        sensitivityPerFullSwipe = 1f,
        formatValue = { "${(it * 100f).roundToInt()}%" }
    )

    // 5. Color Mode selector (Auto / Solid Color / Gradient 2-Color Mixing)
    Text(
        text = "Shadow Color",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ThreeDColorMode.entries.forEach { mode ->
            val selected = accent.threeDColorMode == mode
            ThreeDPillChip(
                label = if (mode == ThreeDColorMode.GRADIENT) "2-Color Mix" else mode.label,
                selected = selected,
                tag = "outline_3d_color_mode_${mode.name.lowercase()}",
                onClick = {
                    onUpdateAccent { it.copy(threeDColorMode = mode) }
                    onCommit()
                },
                modifier = Modifier.weight(1f)
            )
        }
    }

    when (accent.threeDColorMode) {
        ThreeDColorMode.AUTO -> {
            Text(
                text = "Auto-darkens your layer color or texture smoothly across the 3D depth.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        ThreeDColorMode.SOLID -> {
            OutlineColorSwatchesRow(
                selectedArgb = accent.threeDColorArgb,
                tagPrefix = "outline_color",
                onOpenPalette = { onOpenPalette(OutlinePaletteTarget.THREE_D_COLOR_1) },
                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_COLOR) },
                onSelectColor = { c ->
                    onUpdateAccent { it.copy(threeDColorArgb = c) }
                    onCommit()
                }
            )
        }
        ThreeDColorMode.GRADIENT -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(accent.threeDColorArgb.toInt()),
                                Color(accent.threeDGradientEndArgb.toInt())
                            )
                        )
                    )
                    .border(1.dp, styleColors.glassBorderSubtle, RoundedCornerShape(999.dp))
                    .testTag("outline_3d_gradient_preview")
            )
            Text(
                text = "Mix Color 1 (Front)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlineColorSwatchesRow(
                selectedArgb = accent.threeDColorArgb,
                tagPrefix = "outline_color",
                onOpenPalette = { onOpenPalette(OutlinePaletteTarget.THREE_D_COLOR_1) },
                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_COLOR) },
                onSelectColor = { c ->
                    onUpdateAccent { it.copy(threeDColorArgb = c) }
                    onCommit()
                }
            )
            Text(
                text = "Mix Color 2 (Back)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlineColorSwatchesRow(
                selectedArgb = accent.threeDGradientEndArgb,
                tagPrefix = "outline_3d_mix_color",
                onOpenPalette = { onOpenPalette(OutlinePaletteTarget.THREE_D_COLOR_2) },
                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_GRADIENT_END) },
                onSelectColor = { c ->
                    onUpdateAccent { it.copy(threeDGradientEndArgb = c) }
                    onCommit()
                }
            )
        }
    }

    // 6. Perspective Taper, Opacity, Softness/Blur, Edge Rim Stroke
    if (accent.threeDType == ThreeDStyleType.PERSPECTIVE) {
        InfiniteSliderRow(
            label = "Perspective Taper",
            value = accent.threeDPerspective,
            onValueChange = { p -> onUpdateAccent { it.copy(threeDPerspective = p) } },
            onValueChangeFinished = onCommit,
            minValue = 0f,
            maxValue = 1f,
            sliderTag = "outline_3d_perspective_slider",
            sensitivityPerFullSwipe = 1f,
            formatValue = { "${(it * 100f).roundToInt()}%" }
        )
    }

    InfiniteSliderRow(
        label = "Opacity",
        value = accent.threeDOpacity,
        onValueChange = { op -> onUpdateAccent { it.copy(threeDOpacity = op) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 1f,
        sliderTag = "outline_3d_opacity_slider",
        sensitivityPerFullSwipe = 1f,
        formatValue = { "${(it * 100f).roundToInt()}%" }
    )

    InfiniteSliderRow(
        label = "Softness",
        value = accent.threeDBlur.coerceIn(0f, 24f),
        onValueChange = { b -> onUpdateAccent { it.copy(threeDBlur = b.coerceIn(0f, 24f)) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 24f,
        sliderTag = "outline_3d_blur_slider",
        sensitivityPerFullSwipe = 24f,
        formatValue = { "${((it / 24f) * 100f).roundToInt()}%" }
    )

    InfiniteSliderRow(
        label = "Edge Rim",
        value = accent.threeDRimWidth.coerceIn(0f, 14f),
        onValueChange = { rw -> onUpdateAccent { it.copy(threeDRimWidth = rw.coerceIn(0f, 14f)) } },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = 14f,
        sliderTag = "outline_3d_rim_slider",
        sensitivityPerFullSwipe = 14f,
        formatValue = { "${((it / 14f) * 100f).roundToInt()}%" }
    )

    if (accent.threeDRimWidth > 0.2f) {
        Text(
            text = "Rim Color",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlineColorSwatchesRow(
            selectedArgb = accent.threeDRimColorArgb,
            tagPrefix = "outline_3d_rim_color",
            onOpenPalette = { onOpenPalette(OutlinePaletteTarget.THREE_D_RIM) },
            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_RIM) },
            onSelectColor = { c ->
                onUpdateAccent { it.copy(threeDRimColorArgb = c) }
                onCommit()
            }
        )
    }

    OutlinedButton(
        onClick = {
            onUpdateAccent {
                it.resetEffectTab(LayerAccentMode.THREE_D) { base ->
                    applyTabDefaults(base, LayerAccentMode.THREE_D)
                }
            }
            onCommit()
        },
        shape = RoundedCornerShape(999.dp),
        colors = studioOutlinedButtonColors(),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("outline_3d_reset_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.RestartAlt,
            contentDescription = "Reset 3D",
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text("Reset 3D", fontWeight = FontWeight.SemiBold)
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

private fun applyTabDefaults(base: LayerAccentStyle, mode: LayerAccentMode): LayerAccentStyle {
    val keepSharedAccentColor = LayerAccentMode.OUTLINE in base.configuredEffects ||
        LayerAccentMode.BACKGROUND in base.configuredEffects ||
        base.isEffectActive(LayerAccentMode.OUTLINE) ||
        base.isEffectActive(LayerAccentMode.BACKGROUND)
    val resolvedAccentColor = if (keepSharedAccentColor) base.accentColorArgb else 0xFF000000L
    val resolvedAccentOpacity = if (keepSharedAccentColor) base.accentOpacity else 1f
    return when (mode) {
        LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> base.copy(
            outlineWidth = if (base.outlineWidth > 0.05f) base.outlineWidth else DEFAULT_OUTLINE_WIDTH,
            accentColorArgb = resolvedAccentColor,
            accentOpacity = resolvedAccentOpacity,
            outlineEnabled = true
        )
        LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> base.copy(
            accentColorArgb = resolvedAccentColor,
            accentOpacity = resolvedAccentOpacity,
            bgCornerRadius = DEFAULT_OUTLINE_BG_CORNER,
            bgPadding = DEFAULT_OUTLINE_BG_SIZE,
            bgPaddingLeft = null,
            bgPaddingRight = null,
            bgPaddingTop = null,
            bgPaddingBottom = null,
            bgEnabled = true
        )
        LayerAccentMode.THREE_D -> base.copy(
            threeDType = ThreeDStyleType.EXTRUDE,
            threeDColorMode = ThreeDColorMode.AUTO,
            threeDDepth = 20f,
            threeDAngleDeg = 52f,
            threeDDarken = 0.25f,
            threeDColorArgb = 0xFF1A1A1AL,
            threeDGradientEndArgb = 0xFF0A3D91L,
            threeDOpacity = 1f,
            threeDBlur = 0f,
            threeDPerspective = 0.40f,
            threeDRimWidth = 0f,
            threeDRimColorArgb = 0xFF000000L,
            threeDEnabled = true
        )
        LayerAccentMode.SHADOW -> base.copy(
            shadowColorArgb = 0xFF000000L,
            shadowThickness = 8f,
            shadowDistance = 14f,
            shadowEnabled = true
        )
        else -> base
    }
}

@Composable
private fun BackgroundSizeSliderRow(
    value: Float,
    onValueChange: (Float) -> Unit,
    onReset: () -> Unit,
    onCommit: () -> Unit
) {
    val clampedSize = value.coerceIn(0f, 48f)
    val isAtDefault = abs(clampedSize - DEFAULT_OUTLINE_BG_SIZE) < 0.5f
    val pct = ((clampedSize / 48f) * 100f).roundToInt().coerceIn(0, 100)

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Size",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onReset,
                    enabled = !isAtDefault,
                    colors = studioTextButtonColors(),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("outline_bg_size_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = "Reset Size",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Reset", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        InfiniteSlider(
            value = clampedSize,
            onValueChange = { next ->
                onValueChange(next.coerceIn(0f, 48f))
            },
            onValueChangeFinished = onCommit,
            minValue = 0f,
            maxValue = 48f,
            sliderTag = "outline_bg_size_slider",
            sensitivityPerFullSwipe = 48f
        )
    }
}

@Composable
private fun SmoothHorizontalSliderRow(
    label: String,
    value: Float,
    maxValue: Float = 100f,
    sliderTag: String,
    onValueChange: (Float) -> Unit,
    onCommit: () -> Unit
) {
    val safeMax = maxValue.coerceAtLeast(1f)
    val safeVal = value.coerceIn(0f, safeMax)
    InfiniteSliderRow(
        label = label,
        value = safeVal,
        onValueChange = { onValueChange(it.coerceIn(0f, safeMax)) },
        onValueChangeFinished = onCommit,
        minValue = 0f,
        maxValue = safeMax,
        sliderTag = sliderTag,
        sensitivityPerFullSwipe = safeMax,
        formatValue = { "${((it / safeMax) * 100f).roundToInt().coerceIn(0, 100)}%" }
    )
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
private fun OutlineModeCard(
    mode: LayerAccentMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    val cardBg = if (style.isDark) Color(0xFF1A2240) else Color(0xFF222A44)
    val selectedBorder = if (selected) style.minimalistPrimary else null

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
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .semantics { contentDescription = mode.label }
            .testTag("outline_mode_card_${mode.name.lowercase()}"),
        contentAlignment = Alignment.Center
    ) {
        when (mode) {
            LayerAccentMode.OUTLINE -> {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Outline",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium.copy(
                            drawStyle = Stroke(width = 6f, join = StrokeJoin.Round)
                        )
                    )
                    Text(
                        text = "Outline",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
            LayerAccentMode.BACKGROUND -> {
                val textMeasurer = rememberTextMeasurer()
                val labelStyle = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF14161A),
                    textAlign = TextAlign.Center
                )
                val topMeasured = remember(textMeasurer) {
                    textMeasurer.measure("ok", style = labelStyle)
                }
                val botMeasured = remember(textMeasurer) {
                    textMeasurer.measure("sir please", style = labelStyle)
                }
                Box(contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        val padX = 7.dp.toPx()
                        val padY = 3.5.dp.toPx()
                        val topW = topMeasured.size.width.toFloat()
                        val topH = topMeasured.size.height.toFloat()
                        val botW = botMeasured.size.width.toFloat()
                        val botH = botMeasured.size.height.toFloat()
                        val totalH = topH + botH
                        val topY = cy - totalH * 0.5f
                        val botY = topY + topH
                        val r1 = android.graphics.RectF(
                            cx - topW * 0.5f - padX,
                            topY - padY,
                            cx + topW * 0.5f + padX,
                            botY + 2f
                        )
                        val r2 = android.graphics.RectF(
                            cx - botW * 0.5f - padX,
                            botY - 2f,
                            cx + botW * 0.5f + padX,
                            botY + botH + padY
                        )
                        val unionPath = android.graphics.Path().apply {
                            addRect(r1, android.graphics.Path.Direction.CW)
                            op(
                                android.graphics.Path().apply {
                                    addRect(r2, android.graphics.Path.Direction.CW)
                                },
                                android.graphics.Path.Op.UNION
                            )
                        }
                        val pillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.WHITE
                            pathEffect = android.graphics.CornerPathEffect(5.dp.toPx())
                        }
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawPath(unionPath, pillPaint)
                        }
                    }
                    Text(
                        text = "ok\nsir please",
                        style = labelStyle,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }
            LayerAccentMode.THREE_D -> {
                Box(contentAlignment = Alignment.Center) {
                    for (step in 5 downTo 1) {
                        Text(
                            text = "3D",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF0A0D14),
                            modifier = Modifier.offset(
                                x = (step * 0.8f).dp,
                                y = (step * 0.8f).dp
                            )
                        )
                    }
                    Text(
                        text = "3D",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFFFF6D1F)
                    )
                }
            }
            LayerAccentMode.SHADOW -> {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Shadow",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        style = TextStyle(
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.95f),
                                offset = Offset.Zero,
                                blurRadius = 14f
                            )
                        )
                    )
                    Text(
                        text = "Shadow",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        style = TextStyle(
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.85f),
                                offset = Offset.Zero,
                                blurRadius = 7f
                            )
                        )
                    )
                }
            }
            else -> Unit
        }

        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Adjust ${mode.label}",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}
