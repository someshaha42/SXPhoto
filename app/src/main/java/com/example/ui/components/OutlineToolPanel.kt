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
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SwapHoriz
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.effects.engine.EffectProcessor
import com.example.effects.engine.EffectRegistry
import com.example.model.EditorLayer
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.ThreeDColorMode
import com.example.model.ThreeDStyleType
import com.example.ui.EyedropperTarget
import com.example.ui.StudioViewModel
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import com.example.ui.theme.studioOutlinedButtonColors
import com.example.ui.theme.studioTextButtonColors
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class OutlinePaletteField {
    ACCENT_COLOR,
    THREE_D_PRIMARY,
    THREE_D_GRADIENT_END,
    THREE_D_RIM,
    SHADOW_COLOR
}

private data class OutlinePaletteRequest(
    val field: OutlinePaletteField,
    val initialArgb: Long
)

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
    onLaunchEyedropper: (EyedropperTarget) -> Unit = {}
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
    remember(context) {
        if (!EffectRegistry.isInitializedFromPresets) {
            EffectRegistry.init(context)
        }
        true
    }

    val layerAccent = StudioViewModel.representativeAccentStyle(selectedLayer)
    val currentAccent = draftAccent ?: layerAccent

    val canonicalActiveMode = when (activeDetailMode) {
        LayerAccentMode.REVERSE_OUTLINE -> LayerAccentMode.OUTLINE
        LayerAccentMode.REVERSE_BACKGROUND -> LayerAccentMode.BACKGROUND
        else -> activeDetailMode
    }?.takeIf { it != LayerAccentMode.NONE }

    var paletteRequest by remember(selectedLayer.id, canonicalActiveMode) {
        mutableStateOf<OutlinePaletteRequest?>(null)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag("outline_tool_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (canonicalActiveMode == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Effects",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("outline_mode_card_grid"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlineEffectModeCard(
                        mode = LayerAccentMode.OUTLINE,
                        title = EffectRegistry.emboss.outline.label,
                        selected = layerAccent.isEffectActive(LayerAccentMode.OUTLINE),
                        onClick = {
                            onOpenEffectDetail(LayerAccentMode.OUTLINE) { base, target ->
                                EffectRegistry.defaultAccentFor(base, target)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("outline_mode_card_outline")
                    )
                    OutlineEffectModeCard(
                        mode = LayerAccentMode.BACKGROUND,
                        title = EffectRegistry.color.background.label,
                        selected = layerAccent.isEffectActive(LayerAccentMode.BACKGROUND),
                        onClick = {
                            onOpenEffectDetail(LayerAccentMode.BACKGROUND) { base, target ->
                                EffectRegistry.defaultAccentFor(base, target)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("outline_mode_card_background")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlineEffectModeCard(
                        mode = LayerAccentMode.THREE_D,
                        title = EffectRegistry.emboss.threeD.label,
                        selected = layerAccent.isEffectActive(LayerAccentMode.THREE_D),
                        onClick = {
                            onOpenEffectDetail(LayerAccentMode.THREE_D) { base, target ->
                                EffectRegistry.defaultAccentFor(base, target)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("outline_mode_card_three_d")
                    )
                    OutlineEffectModeCard(
                        mode = LayerAccentMode.SHADOW,
                        title = EffectRegistry.shadow.shadow.label,
                        selected = layerAccent.isEffectActive(LayerAccentMode.SHADOW),
                        onClick = {
                            onOpenEffectDetail(LayerAccentMode.SHADOW) { base, target ->
                                EffectRegistry.defaultAccentFor(base, target)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("outline_mode_card_shadow")
                    )
                }
            }
        } else {
            val isEnabled = currentAccent.isEffectActive(canonicalActiveMode)
            val detailTitle = when (canonicalActiveMode) {
                LayerAccentMode.OUTLINE ->
                    if (currentAccent.isReverseActive(LayerAccentMode.OUTLINE)) {
                        EffectRegistry.emboss.outline.reverseLabel
                    } else {
                        EffectRegistry.emboss.outline.label
                    }
                LayerAccentMode.BACKGROUND ->
                    if (currentAccent.isReverseActive(LayerAccentMode.BACKGROUND)) {
                        EffectRegistry.color.background.reverseLabel
                    } else {
                        EffectRegistry.color.background.label
                    }
                LayerAccentMode.THREE_D -> EffectRegistry.emboss.threeD.label
                LayerAccentMode.SHADOW -> EffectRegistry.shadow.shadow.label
                else -> "Effect"
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("outline_detail_controls"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Header Row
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
                            onClick = onCloseEffectDetail,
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
                            text = detailTitle,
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
                            onToggle = { onToggleEffectOpacity(canonicalActiveMode) }
                        )

                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(999.dp))
                                .background(MinimalistRoyalBlue)
                                .clickable { onApplyEffect(canonicalActiveMode) }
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

                when (canonicalActiveMode) {
                    LayerAccentMode.OUTLINE -> {
                        val outSpec = EffectRegistry.emboss.outline
                        val isReverse = currentAccent.isReverseActive(LayerAccentMode.OUTLINE)
                        InfiniteSliderRow(
                            label = "Thickness",
                            value = currentAccent.outlineWidth.coerceIn(outSpec.minWidth, outSpec.maxWidth),
                            onValueChange = { next ->
                                val clamped = EffectProcessor.clampOutlineWidth(next)
                                onUpdateDraftAccent { prev ->
                                    prev.copy(
                                        mode = if (prev.isReverseActive(LayerAccentMode.OUTLINE)) {
                                            LayerAccentMode.REVERSE_OUTLINE
                                        } else {
                                            LayerAccentMode.OUTLINE
                                        },
                                        outlineWidth = clamped
                                    )
                                }
                            },
                            minValue = outSpec.minWidth,
                            maxValue = outSpec.maxWidth,
                            sensitivityPerFullSwipe = outSpec.maxWidth,
                            sliderTag = "outline_thickness_slider",
                            formatValue = { "${it.roundToInt()}" }
                        )

                        ReverseModeChipRow(
                            label = outSpec.reverseLabel,
                            selected = isReverse,
                            tag = "outline_reverse_toggle",
                            onClick = {
                                onUpdateDraftAccent { prev ->
                                    prev.withReverseMode(LayerAccentMode.OUTLINE, !isReverse)
                                }
                            }
                        )

                        OutlineColorSwatchesRow(
                            selectedArgb = currentAccent.accentColorArgb,
                            tagPrefix = "outline_color",
                            onOpenPalette = {
                                paletteRequest = OutlinePaletteRequest(
                                    field = OutlinePaletteField.ACCENT_COLOR,
                                    initialArgb = currentAccent.accentColorArgb
                                )
                            },
                            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.FILTER_ACCENT) },
                            onSelectColor = { col ->
                                onUpdateDraftAccent { prev -> prev.copy(accentColorArgb = col) }
                            }
                        )
                    }

                    LayerAccentMode.BACKGROUND -> {
                        val bgSpec = EffectRegistry.color.background
                        val isReverse = currentAccent.isReverseActive(LayerAccentMode.BACKGROUND)
                        val isPaddingAtDefault = abs(currentAccent.bgPadding - bgSpec.defaultPadding) < 0.05f

                        InfiniteSliderRow(
                            label = "Corner Radius",
                            value = currentAccent.bgCornerRadius.coerceIn(bgSpec.minCornerRadius, bgSpec.maxCornerRadius),
                            onValueChange = { next ->
                                val clamped = EffectProcessor.clampBgCornerRadius(next)
                                onUpdateDraftAccent { prev ->
                                    prev.copy(
                                        mode = if (prev.isReverseActive(LayerAccentMode.BACKGROUND)) {
                                            LayerAccentMode.REVERSE_BACKGROUND
                                        } else {
                                            LayerAccentMode.BACKGROUND
                                        },
                                        bgCornerRadius = clamped,
                                        bgPadding = prev.bgPadding.coerceIn(bgSpec.minPadding, bgSpec.maxPadding),
                                        bgPaddingLeft = null,
                                        bgPaddingRight = null,
                                        bgPaddingTop = null,
                                        bgPaddingBottom = null
                                    )
                                }
                            },
                            minValue = bgSpec.minCornerRadius,
                            maxValue = bgSpec.maxCornerRadius,
                            sensitivityPerFullSwipe = bgSpec.maxCornerRadius,
                            sliderTag = "outline_bg_radius_slider",
                            formatValue = { "${it.roundToInt()}" }
                        )

                        InfiniteSliderRow(
                            label = "Size",
                            value = currentAccent.bgPadding.coerceIn(bgSpec.minPadding, bgSpec.maxPadding),
                            onValueChange = { next ->
                                val clamped = EffectProcessor.clampBgPadding(next)
                                onUpdateDraftAccent { prev ->
                                    prev.copy(
                                        mode = if (prev.isReverseActive(LayerAccentMode.BACKGROUND)) {
                                            LayerAccentMode.REVERSE_BACKGROUND
                                        } else {
                                            LayerAccentMode.BACKGROUND
                                        },
                                        bgPadding = clamped,
                                        bgPaddingLeft = null,
                                        bgPaddingRight = null,
                                        bgPaddingTop = null,
                                        bgPaddingBottom = null
                                    )
                                }
                            },
                            minValue = bgSpec.minPadding,
                            maxValue = bgSpec.maxPadding,
                            sensitivityPerFullSwipe = bgSpec.maxPadding,
                            sliderTag = "outline_bg_size_slider",
                            formatValue = { "${it.roundToInt()}" },
                            trailingHeaderContent = {
                                TextButton(
                                    onClick = {
                                        onUpdateDraftAccent { prev ->
                                            EffectRegistry.resetBackgroundPadding(prev)
                                        }
                                    },
                                    enabled = !isPaddingAtDefault,
                                    colors = studioTextButtonColors(),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("outline_bg_size_reset_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RestartAlt,
                                        contentDescription = "Reset Background Size",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("Reset", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        )

                        ReverseModeChipRow(
                            label = bgSpec.reverseLabel,
                            selected = isReverse,
                            tag = "outline_bg_reverse_toggle",
                            onClick = {
                                onUpdateDraftAccent { prev ->
                                    prev.withReverseMode(LayerAccentMode.BACKGROUND, !isReverse)
                                }
                            }
                        )

                        OutlineColorSwatchesRow(
                            selectedArgb = currentAccent.accentColorArgb,
                            tagPrefix = "outline_color",
                            onOpenPalette = {
                                paletteRequest = OutlinePaletteRequest(
                                    field = OutlinePaletteField.ACCENT_COLOR,
                                    initialArgb = currentAccent.accentColorArgb
                                )
                            },
                            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.FILTER_ACCENT) },
                            onSelectColor = { col ->
                                onUpdateDraftAccent { prev -> prev.copy(accentColorArgb = col) }
                            }
                        )
                    }

                    LayerAccentMode.THREE_D -> {
                        val tdSpec = EffectRegistry.emboss.threeD
                        val blurSpec = EffectRegistry.blur.threeDBlur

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
                            listOf(
                                ThreeDStyleType.EXTRUDE to "Oblique",
                                ThreeDStyleType.PERSPECTIVE to "Perspective",
                                ThreeDStyleType.SHADOW_3D to "Shadow",
                                ThreeDStyleType.STACKED to "Stacked"
                            ).forEach { (typeVal, label) ->
                                ThreeDPillChip(
                                    label = label,
                                    selected = currentAccent.threeDType == typeVal,
                                    tag = "outline_3d_type_${typeVal.name.lowercase()}",
                                    onClick = {
                                        onUpdateDraftAccent { prev ->
                                            prev.copy(mode = LayerAccentMode.THREE_D, threeDType = typeVal)
                                        }
                                    }
                                )
                            }
                        }

                        InfiniteSliderRow(
                            label = "Depth",
                            value = currentAccent.threeDDepth.coerceIn(tdSpec.minDepth, tdSpec.maxDepth),
                            onValueChange = { next ->
                                val clamped = EffectProcessor.clampThreeDDepth(next)
                                onUpdateDraftAccent { prev ->
                                    prev.copy(mode = LayerAccentMode.THREE_D, threeDDepth = clamped)
                                }
                            },
                            minValue = tdSpec.minDepth,
                            maxValue = tdSpec.maxDepth,
                            sensitivityPerFullSwipe = tdSpec.maxDepth,
                            sliderTag = "outline_3d_depth_slider",
                            formatValue = { "${it.roundToInt()}" }
                        )

                        InfiniteSliderRow(
                            label = "Angle",
                            value = currentAccent.threeDAngleDeg,
                            onValueChange = { next ->
                                onUpdateDraftAccent { prev ->
                                    prev.copy(mode = LayerAccentMode.THREE_D, threeDAngleDeg = next)
                                }
                            },
                            minValue = 0f,
                            maxValue = tdSpec.angleWrapPeriod,
                            wrapPeriod = tdSpec.angleWrapPeriod,
                            sensitivityPerFullSwipe = tdSpec.angleWrapPeriod,
                            sliderTag = "outline_3d_angle_slider",
                            formatValue = { v ->
                                val norm = ((v % 360f) + 360f) % 360f
                                "${norm.roundToInt()}°"
                            }
                        )

                        InfiniteSliderRow(
                            label = "Darken",
                            value = currentAccent.threeDDarken.coerceIn(tdSpec.minDarken, tdSpec.maxDarken),
                            onValueChange = { next ->
                                val clamped = EffectProcessor.clampThreeDDarken(next)
                                onUpdateDraftAccent { prev ->
                                    prev.copy(mode = LayerAccentMode.THREE_D, threeDDarken = clamped)
                                }
                            },
                            minValue = tdSpec.minDarken,
                            maxValue = tdSpec.maxDarken,
                            sensitivityPerFullSwipe = tdSpec.maxDarken,
                            sliderTag = "outline_3d_darken_slider",
                            formatValue = { "${(it.coerceIn(0f, 1f) * 100f).roundToInt()}%" }
                        )

                        Text(
                            text = "Color Mode",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                ThreeDColorMode.AUTO to "Auto",
                                ThreeDColorMode.SOLID to "Solid",
                                ThreeDColorMode.GRADIENT to "Gradient"
                            ).forEach { (cmVal, label) ->
                                ThreeDPillChip(
                                    label = label,
                                    selected = currentAccent.threeDColorMode == cmVal,
                                    tag = "outline_3d_color_mode_${cmVal.name.lowercase()}",
                                    onClick = {
                                        onUpdateDraftAccent { prev ->
                                            prev.copy(mode = LayerAccentMode.THREE_D, threeDColorMode = cmVal)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        if (currentAccent.threeDColorMode != ThreeDColorMode.AUTO) {
                            Text(
                                text = if (currentAccent.threeDColorMode == ThreeDColorMode.GRADIENT) {
                                    "Start Color"
                                } else {
                                    "3D Color"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlineColorSwatchesRow(
                                selectedArgb = currentAccent.threeDColorArgb,
                                tagPrefix = "outline_3d_color",
                                onOpenPalette = {
                                    paletteRequest = OutlinePaletteRequest(
                                        field = OutlinePaletteField.THREE_D_PRIMARY,
                                        initialArgb = currentAccent.threeDColorArgb
                                    )
                                },
                                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_COLOR) },
                                onSelectColor = { col ->
                                    onUpdateDraftAccent { prev ->
                                        prev.copy(mode = LayerAccentMode.THREE_D, threeDColorArgb = col)
                                    }
                                }
                            )
                        }

                        if (currentAccent.threeDColorMode == ThreeDColorMode.GRADIENT) {
                            val styleColors = StudioStyleTheme.colors
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(
                                                Color(currentAccent.threeDColorArgb.toInt()),
                                                Color(currentAccent.threeDGradientEndArgb.toInt())
                                            )
                                        )
                                    )
                                    .border(1.dp, styleColors.glassBorderSubtle, RoundedCornerShape(999.dp))
                                    .testTag("outline_3d_gradient_preview")
                            )
                            Text(
                                text = "Mix End Color",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlineColorSwatchesRow(
                                selectedArgb = currentAccent.threeDGradientEndArgb,
                                tagPrefix = "outline_3d_mix_color",
                                onOpenPalette = {
                                    paletteRequest = OutlinePaletteRequest(
                                        field = OutlinePaletteField.THREE_D_GRADIENT_END,
                                        initialArgb = currentAccent.threeDGradientEndArgb
                                    )
                                },
                                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_GRADIENT_END) },
                                onSelectColor = { col ->
                                    onUpdateDraftAccent { prev ->
                                        prev.copy(mode = LayerAccentMode.THREE_D, threeDGradientEndArgb = col)
                                    }
                                }
                            )
                        }

                        if (currentAccent.threeDType == ThreeDStyleType.PERSPECTIVE) {
                            InfiniteSliderRow(
                                label = "Perspective",
                                value = currentAccent.threeDPerspective.coerceIn(tdSpec.minPerspective, tdSpec.maxPerspective),
                                onValueChange = { next ->
                                    val clamped = EffectProcessor.clampThreeDPerspective(next)
                                    onUpdateDraftAccent { prev ->
                                        prev.copy(mode = LayerAccentMode.THREE_D, threeDPerspective = clamped)
                                    }
                                },
                                minValue = tdSpec.minPerspective,
                                maxValue = tdSpec.maxPerspective,
                                sensitivityPerFullSwipe = tdSpec.maxPerspective,
                                sliderTag = "outline_3d_perspective_slider",
                                formatValue = { "${(it.coerceIn(0f, 1f) * 100f).roundToInt()}%" }
                            )
                        }

                        InfiniteSliderRow(
                            label = "3D Opacity",
                            value = currentAccent.threeDOpacity.coerceIn(tdSpec.minOpacity, tdSpec.maxOpacity),
                            onValueChange = { next ->
                                val clamped = EffectProcessor.clampThreeDOpacity(next)
                                onUpdateDraftAccent { prev ->
                                    prev.copy(mode = LayerAccentMode.THREE_D, threeDOpacity = clamped)
                                }
                            },
                            minValue = tdSpec.minOpacity,
                            maxValue = tdSpec.maxOpacity,
                            sensitivityPerFullSwipe = tdSpec.maxOpacity,
                            sliderTag = "outline_3d_opacity_slider",
                            formatValue = { "${(it.coerceIn(0f, 1f) * 100f).roundToInt()}%" }
                        )

                        InfiniteSliderRow(
                            label = "Blur",
                            value = currentAccent.threeDBlur.coerceIn(blurSpec.minBlur, blurSpec.maxUiBlur),
                            onValueChange = { next ->
                                val clamped = EffectProcessor.clampThreeDBlur(next)
                                onUpdateDraftAccent { prev ->
                                    prev.copy(mode = LayerAccentMode.THREE_D, threeDBlur = clamped)
                                }
                            },
                            minValue = blurSpec.minBlur,
                            maxValue = blurSpec.maxUiBlur,
                            sensitivityPerFullSwipe = blurSpec.maxUiBlur,
                            sliderTag = "outline_3d_blur_slider",
                            formatValue = { "${it.roundToInt()}" }
                        )

                        InfiniteSliderRow(
                            label = "Rim",
                            value = currentAccent.threeDRimWidth.coerceIn(tdSpec.minRimWidth, tdSpec.maxRimWidth),
                            onValueChange = { next ->
                                val clamped = EffectProcessor.clampThreeDRimWidth(next)
                                onUpdateDraftAccent { prev ->
                                    prev.copy(mode = LayerAccentMode.THREE_D, threeDRimWidth = clamped)
                                }
                            },
                            minValue = tdSpec.minRimWidth,
                            maxValue = tdSpec.maxRimWidth,
                            sensitivityPerFullSwipe = tdSpec.maxRimWidth,
                            sliderTag = "outline_3d_rim_slider",
                            formatValue = { "${it.roundToInt()}" }
                        )

                        if (currentAccent.threeDRimWidth > 0.1f) {
                            Text(
                                text = "Rim Color",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlineColorSwatchesRow(
                                selectedArgb = currentAccent.threeDRimColorArgb,
                                tagPrefix = "outline_3d_rim_color",
                                onOpenPalette = {
                                    paletteRequest = OutlinePaletteRequest(
                                        field = OutlinePaletteField.THREE_D_RIM,
                                        initialArgb = currentAccent.threeDRimColorArgb
                                    )
                                },
                                onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_3D_RIM) },
                                onSelectColor = { col ->
                                    onUpdateDraftAccent { prev ->
                                        prev.copy(mode = LayerAccentMode.THREE_D, threeDRimColorArgb = col)
                                    }
                                }
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                onUpdateDraftAccent { prev -> EffectRegistry.resetThreeD(prev) }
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

                    LayerAccentMode.SHADOW -> {
                        val shSpec = EffectRegistry.shadow.shadow
                        InfiniteSliderRow(
                            label = "Thickness",
                            value = currentAccent.shadowThickness.coerceIn(shSpec.minThickness, shSpec.maxThickness),
                            onValueChange = { next ->
                                val clamped = EffectProcessor.clampShadowThickness(next)
                                onUpdateDraftAccent { prev ->
                                    prev.copy(mode = LayerAccentMode.SHADOW, shadowThickness = clamped)
                                }
                            },
                            minValue = shSpec.minThickness,
                            maxValue = shSpec.maxThickness,
                            sensitivityPerFullSwipe = shSpec.maxThickness,
                            sliderTag = "outline_shadow_thickness_slider",
                            formatValue = { "${it.roundToInt()}" }
                        )

                        InfiniteSliderRow(
                            label = "Distance",
                            value = currentAccent.shadowDistance.coerceIn(shSpec.minDistance, shSpec.maxDistance),
                            onValueChange = { next ->
                                val clamped = EffectProcessor.clampShadowDistance(next)
                                onUpdateDraftAccent { prev ->
                                    prev.copy(mode = LayerAccentMode.SHADOW, shadowDistance = clamped)
                                }
                            },
                            minValue = shSpec.minDistance,
                            maxValue = shSpec.maxDistance,
                            sensitivityPerFullSwipe = shSpec.maxDistance,
                            sliderTag = "outline_shadow_distance_slider",
                            formatValue = { "${it.roundToInt()}" }
                        )

                        OutlineColorSwatchesRow(
                            selectedArgb = currentAccent.shadowColorArgb,
                            tagPrefix = "outline_shadow_color",
                            onOpenPalette = {
                                paletteRequest = OutlinePaletteRequest(
                                    field = OutlinePaletteField.SHADOW_COLOR,
                                    initialArgb = currentAccent.shadowColorArgb
                                )
                            },
                            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.OUTLINE_SHADOW_COLOR) },
                            onSelectColor = { col ->
                                onUpdateDraftAccent { prev ->
                                    prev.copy(mode = LayerAccentMode.SHADOW, shadowColorArgb = col)
                                }
                            }
                        )
                    }

                    else -> Unit
                }
            }
        }
    }

    paletteRequest?.let { req ->
        ColorPalettePickerDialog(
            initialArgb = req.initialArgb,
            onColorSelected = { chosenArgb ->
                onUpdateDraftAccent { prev ->
                    when (req.field) {
                        OutlinePaletteField.ACCENT_COLOR -> prev.copy(accentColorArgb = chosenArgb)
                        OutlinePaletteField.THREE_D_PRIMARY -> prev.copy(threeDColorArgb = chosenArgb)
                        OutlinePaletteField.THREE_D_GRADIENT_END -> prev.copy(threeDGradientEndArgb = chosenArgb)
                        OutlinePaletteField.THREE_D_RIM -> prev.copy(threeDRimColorArgb = chosenArgb)
                        OutlinePaletteField.SHADOW_COLOR -> prev.copy(shadowColorArgb = chosenArgb)
                    }
                }
                paletteRequest = null
            },
            onDismiss = { paletteRequest = null }
        )
    }
}

@Composable
private fun ReverseModeChipRow(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val style = StudioStyleTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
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
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag(tag),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapHoriz,
                    contentDescription = label,
                    tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun OutlineEffectModeCard(
    mode: LayerAccentMode,
    title: String,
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
            .semantics { contentDescription = title },
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                EffectModePreviewBadge(mode = mode)
            }
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EffectModePreviewBadge(mode: LayerAccentMode) {
    when (mode) {
        LayerAccentMode.OUTLINE -> {
            Box(contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.size(28.dp)) {
                    drawCircle(
                        color = MinimalistRoyalBlue,
                        radius = size.minDimension * 0.42f,
                        style = Stroke(width = 3.dp.toPx())
                    )
                }
                Text(
                    text = "Aa",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
        LayerAccentMode.BACKGROUND -> {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(MinimalistRoyalBlue)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Aa",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
        LayerAccentMode.THREE_D -> {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "3D",
                    color = MinimalistRoyalBlue,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(top = 3.dp, start = 3.dp)
                )
                Text(
                    text = "3D",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black
                )
            }
        }
        LayerAccentMode.SHADOW -> {
            Box(contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.size(28.dp)) {
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.65f),
                        topLeft = Offset(size.width * 0.18f, size.height * 0.24f),
                        size = Size(size.width * 0.66f, size.height * 0.56f),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                }
                Text(
                    text = "Aa",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
        else -> Unit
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
        (EffectRegistry.swatchArgbList() + LAYER_COLORS).distinct()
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
