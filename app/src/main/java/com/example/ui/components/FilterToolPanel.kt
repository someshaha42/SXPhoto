package com.example.ui.components

import android.graphics.Typeface
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fonts.PresetStyleRenderer
import com.example.model.EditorLayer
import com.example.model.LayerAccentMode
import com.example.model.LayerAccentStyle
import com.example.model.LayerBlendMode
import com.example.model.LayerEffectStyle
import com.example.model.TextLayer
import com.example.model.TextStylePreset
import com.example.ui.EyedropperTarget
import com.example.ui.StudioViewModel
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.studioFilterChipColors
import com.example.ui.theme.studioOutlinedButtonColors
import java.util.Locale
import kotlin.math.roundToInt

private enum class FilterSubTab(val label: String) {
    BLEND("Blend"),
    STROKE("Stroke"),
    FILL("Fill"),
    ACCENT("Accent"),
    PRESET("Preset")
}

private enum class PresetCollectionTab {
    FAVORITES,
    RECENT,
    ALL
}

private enum class FilterPaletteTarget {
    STROKE,
    FILL,
    ACCENT
}

@Composable
fun FilterToolPanel(
    selectedLayer: EditorLayer?,
    isEditingFillMedia: Boolean,
    favoritePresetIds: Set<String> = emptySet(),
    recentPresetIds: List<String> = emptyList(),
    onSetBlendMode: (LayerBlendMode) -> Unit,
    onUpdateEffectStyleTransient: ((LayerEffectStyle) -> LayerEffectStyle) -> Unit,
    onSetOpacityTransient: (Float) -> Unit,
    onSetFillColor: (Long?) -> Unit,
    onPickFillMedia: () -> Unit,
    onSetEditingFillMedia: (Boolean) -> Unit,
    onClearFillMedia: () -> Unit,
    onSelectPreset: (TextStylePreset) -> Unit = {},
    onToggleFavoritePreset: (String) -> Unit = {},
    onPresetTabActiveChange: (Boolean) -> Unit = {},
    onLaunchEyedropper: (EyedropperTarget) -> Unit = {},
    onEndTransaction: () -> Unit
) {
    var activeTab by remember { mutableStateOf(FilterSubTab.BLEND) }
    var activePresetCollection by remember { mutableStateOf(PresetCollectionTab.ALL) }
    var activePaletteTarget by remember { mutableStateOf<FilterPaletteTarget?>(null) }
    var isEditingAccent by remember(selectedLayer?.id) { mutableStateOf(false) }

    LaunchedEffect(activeTab) {
        onPresetTabActiveChange(activeTab == FilterSubTab.PRESET)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (selectedLayer == null) {
            Text(
                text = "Select any Photo, Text, or Group layer",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            return
        }

        // Sub-tabs: Blend | Stroke | Fill | Accent | Preset
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterSubTab.entries.forEach { tab ->
                FilterChip(
                    selected = activeTab == tab,
                    onClick = {
                        activeTab = tab
                        if (tab != FilterSubTab.FILL && isEditingFillMedia) {
                            onSetEditingFillMedia(false)
                        }
                        if (tab != FilterSubTab.ACCENT) {
                            isEditingAccent = false
                        }
                    },
                    colors = studioFilterChipColors(),
                    label = { Text(tab.label, fontWeight = FontWeight.SemiBold) },
                    modifier = Modifier.testTag("filter_tab_${tab.name.lowercase()}")
                )
            }
        }

        if (activeTab == FilterSubTab.PRESET) {
            PresetToolContent(
                selectedPreset = StudioViewModel.representativeEffectStyle(selectedLayer).preset,
                collectionTab = activePresetCollection,
                favoritePresetIds = favoritePresetIds,
                recentPresetIds = recentPresetIds,
                onSelectCollectionTab = { activePresetCollection = it },
                onSelectPreset = onSelectPreset,
                onToggleFavoritePreset = onToggleFavoritePreset,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
        when (activeTab) {
            FilterSubTab.BLEND -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LayerBlendMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedLayer.blendMode == mode,
                            onClick = { onSetBlendMode(mode) },
                            colors = studioFilterChipColors(),
                            label = {
                                Text(
                                    text = if (mode == LayerBlendMode.NORMAL) "Normal (Default)" else mode.label,
                                    fontWeight = if (selectedLayer.blendMode == mode) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            modifier = Modifier.testTag("blend_mode_${mode.name.lowercase()}")
                        )
                    }
                }
            }

            FilterSubTab.STROKE -> {
                val eff = StudioViewModel.representativeEffectStyle(selectedLayer)
                val textLayer = StudioViewModel.representativeTextLayer(selectedLayer)
                val strokeOn = if (textLayer != null) textLayer.strokeWidth > 0.01f else eff.strokeWidth > 0.01f
                val strokeW = if (textLayer != null) textLayer.strokeWidth else eff.strokeWidth
                val strokeCol = if (textLayer != null) textLayer.strokeColorArgb else eff.strokeColorArgb

                // 1. Stroke
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (strokeOn) "Stroke (${strokeW.roundToInt()}px)" else "Stroke",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Switch(
                        checked = strokeOn,
                        onCheckedChange = { checked ->
                            onUpdateEffectStyleTransient { prev ->
                                prev.copy(
                                    strokeWidth = if (checked) (if (prev.strokeWidth <= 0.5f) 4f else prev.strokeWidth) else 0f
                                )
                            }
                            onEndTransaction()
                        },
                        modifier = Modifier.testTag("filter_stroke_toggle")
                    )
                }
                if (strokeOn) {
                    InfiniteSlider(
                        value = strokeW.coerceIn(1f, 24f),
                        onValueChange = { w ->
                            onUpdateEffectStyleTransient { it.copy(strokeWidth = w) }
                        },
                        onValueChangeFinished = onEndTransaction,
                        label = "Stroke Width",
                        minValue = 1f,
                        maxValue = 24f,
                        sensitivityPerFullSwipe = 24f,
                        modifier = Modifier.testTag("filter_stroke_width_slider")
                    )
                    FilterColorSwatchesRow(
                        selectedArgb = strokeCol,
                        tagPrefix = "filter_stroke_color",
                        onOpenPalette = { activePaletteTarget = FilterPaletteTarget.STROKE },
                        onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.FILTER_STROKE) },
                        onSelectColor = { c ->
                            onUpdateEffectStyleTransient { it.copy(strokeColorArgb = c) }
                            onEndTransaction()
                        }
                    )
                }

                // 3. Opacity
                InfiniteSlider(
                    value = selectedLayer.opacity.coerceIn(0f, 1f),
                    onValueChange = onSetOpacityTransient,
                    onValueChangeFinished = onEndTransaction,
                    label = "Opacity",
                    minValue = 0f,
                    maxValue = 1f,
                    sensitivityPerFullSwipe = 1f,
                    modifier = Modifier.testTag("filter_opacity_slider")
                )
            }

            FilterSubTab.FILL -> {
                val fill = StudioViewModel.representativeFillStyle(selectedLayer)
                Text(
                    text = "Fill Color",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { onSetFillColor(null) },
                        colors = studioOutlinedButtonColors(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("filter_fill_color_clear")
                    ) {
                        Text("None")
                    }

                    // Eyedropper Pen button
                    FilterEyedropperButton(
                        tag = "filter_fill_color_eyedropper",
                        onClick = { onLaunchEyedropper(EyedropperTarget.FILTER_FILL) }
                    )

                    // Custom Color Palette button
                    FilterPaletteButton(
                        tag = "filter_fill_color_palette",
                        onClick = { activePaletteTarget = FilterPaletteTarget.FILL }
                    )

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LAYER_COLORS.forEachIndexed { idx, argb ->
                            val selected = fill.fillColorArgb == argb
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb.toInt()))
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) StudioAzure else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape
                                    )
                                    .clickable { onSetFillColor(argb) }
                                    .testTag("filter_fill_color_$idx")
                            )
                        }
                    }
                }

                Text(
                    text = "Fill Media (Clips Inside Layer)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onPickFillMedia,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("filter_fill_pick_media")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (fill.fillMediaUri != null) "Replace Media" else "Pick Media")
                    }

                    if (fill.fillMediaUri != null) {
                        FilterChip(
                            selected = isEditingFillMedia,
                            onClick = { onSetEditingFillMedia(!isEditingFillMedia) },
                            colors = studioFilterChipColors(),
                            leadingIcon = {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(
                                    text = if (isEditingFillMedia) "Done Media Edit" else "Adjust Inside",
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            modifier = Modifier.testTag("filter_fill_edit_media_toggle")
                        )

                        OutlinedButton(
                            onClick = onClearFillMedia,
                            colors = studioOutlinedButtonColors(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("filter_fill_media_clear")
                        ) {
                            Icon(Icons.Rounded.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear")
                        }
                    }
                }

                if (fill.fillMediaUri != null) {
                    Text(
                        text = if (isEditingFillMedia) {
                            "Drag, pinch-zoom, or rotate inside canvas to move only the fill photo."
                        } else {
                            "Tap \"Adjust Inside\" to reposition/zoom the fill photo without moving the layer."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioStyleTheme.colors.ink
                    )
                }
            }

            FilterSubTab.ACCENT -> {
                val eff = StudioViewModel.representativeEffectStyle(selectedLayer)
                val currentAccent = StudioViewModel.representativeAccentStyle(selectedLayer)

                if (!isEditingAccent || currentAccent.mode == LayerAccentMode.NONE) {
                    val rows = remember {
                        LayerAccentMode.entries.chunked(2)
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rows.forEach { rowModes ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowModes.forEach { mode ->
                                    val isSelected = currentAccent.mode == mode
                                    AccentPresetCard(
                                        mode = mode,
                                        selected = isSelected,
                                        onClick = {
                                            if (mode == LayerAccentMode.NONE) {
                                                isEditingAccent = false
                                                onUpdateEffectStyleTransient { prev ->
                                                    prev.copy(accent = prev.accent.copy(mode = LayerAccentMode.NONE))
                                                }
                                                onEndTransaction()
                                            } else if (isSelected) {
                                                isEditingAccent = true
                                            } else {
                                                onUpdateEffectStyleTransient { prev ->
                                                    prev.copy(accent = defaultAccentForMode(mode))
                                                }
                                                onEndTransaction()
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Accent Detail Adjustment View (< | Accent | ✓, Sliders, Color, Reset)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("accent_adjustment_view"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { isEditingAccent = false },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("accent_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = "Back to Accent Presets"
                                )
                            }
                            Text(
                                text = "Accent",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            IconButton(
                                onClick = {
                                    onEndTransaction()
                                    isEditingAccent = false
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("accent_done_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Done Accent"
                                )
                            }
                        }

                        when (currentAccent.mode) {
                            LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Outline width",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1f", currentAccent.outlineWidth),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                InfiniteSlider(
                                    value = currentAccent.outlineWidth.coerceIn(1f, 24f),
                                    onValueChange = { w ->
                                        onUpdateEffectStyleTransient { prev ->
                                            prev.copy(accent = prev.accent.copy(outlineWidth = w))
                                        }
                                    },
                                    onValueChangeFinished = onEndTransaction,
                                    label = "Outline width",
                                    minValue = 1f,
                                    maxValue = 24f,
                                    sensitivityPerFullSwipe = 24f,
                                    modifier = Modifier.testTag("accent_outline_width_slider")
                                )
                            }
                            LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> {
                                InfiniteSlider(
                                    value = currentAccent.bgPadding.coerceIn(4f, 42f),
                                    onValueChange = { p ->
                                        onUpdateEffectStyleTransient { prev ->
                                            prev.copy(accent = prev.accent.copy(bgPadding = p))
                                        }
                                    },
                                    onValueChangeFinished = onEndTransaction,
                                    label = "Padding",
                                    minValue = 4f,
                                    maxValue = 42f,
                                    sensitivityPerFullSwipe = 38f,
                                    modifier = Modifier.testTag("accent_bg_padding_slider")
                                )

                                InfiniteSlider(
                                    value = currentAccent.bgCornerRadius.coerceIn(0f, 48f),
                                    onValueChange = { r ->
                                        onUpdateEffectStyleTransient { prev ->
                                            prev.copy(accent = prev.accent.copy(bgCornerRadius = r))
                                        }
                                    },
                                    onValueChangeFinished = onEndTransaction,
                                    label = "Corner radius",
                                    minValue = 0f,
                                    maxValue = 48f,
                                    sensitivityPerFullSwipe = 48f,
                                    modifier = Modifier.testTag("accent_bg_radius_slider")
                                )
                            }
                            LayerAccentMode.THREE_D -> {
                                InfiniteSlider(
                                    value = currentAccent.threeDDepth.coerceIn(0f, 120f),
                                    onValueChange = { d ->
                                        onUpdateEffectStyleTransient { prev ->
                                            prev.copy(accent = prev.accent.copy(threeDDepth = d))
                                        }
                                    },
                                    onValueChangeFinished = onEndTransaction,
                                    label = "Depth",
                                    minValue = 0f,
                                    maxValue = 120f,
                                    sensitivityPerFullSwipe = 120f,
                                    modifier = Modifier.testTag("accent_3d_depth_slider")
                                )
                            }
                            LayerAccentMode.SHADOW -> {
                                InfiniteSlider(
                                    value = currentAccent.shadowThickness.coerceIn(0f, 40f),
                                    onValueChange = { t ->
                                        onUpdateEffectStyleTransient { prev ->
                                            prev.copy(accent = prev.accent.copy(shadowThickness = t))
                                        }
                                    },
                                    onValueChangeFinished = onEndTransaction,
                                    label = "Thickness",
                                    minValue = 0f,
                                    maxValue = 40f,
                                    sensitivityPerFullSwipe = 40f,
                                    modifier = Modifier.testTag("accent_shadow_thickness_slider")
                                )
                                InfiniteSlider(
                                    value = currentAccent.shadowDistance.coerceIn(0f, 60f),
                                    onValueChange = { d ->
                                        onUpdateEffectStyleTransient { prev ->
                                            prev.copy(accent = prev.accent.copy(shadowDistance = d))
                                        }
                                    },
                                    onValueChangeFinished = onEndTransaction,
                                    label = "Distance",
                                    minValue = 0f,
                                    maxValue = 60f,
                                    sensitivityPerFullSwipe = 60f,
                                    modifier = Modifier.testTag("accent_shadow_distance_slider")
                                )
                            }
                            LayerAccentMode.NONE -> Unit
                        }

                        Text(
                            text = "Color",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        FilterColorSwatchesRow(
                            selectedArgb = currentAccent.accentColorArgb,
                            tagPrefix = "accent_color",
                            extraPresetColors = listOf(0xFF000000L, 0xFFFFFFFFL),
                            onOpenPalette = { activePaletteTarget = FilterPaletteTarget.ACCENT },
                            onLaunchEyedropper = { onLaunchEyedropper(EyedropperTarget.FILTER_ACCENT) },
                            onSelectColor = { c ->
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(accent = prev.accent.copy(accentColorArgb = c))
                                }
                                onEndTransaction()
                            }
                        )

                        Button(
                            onClick = {
                                onUpdateEffectStyleTransient { prev ->
                                    prev.copy(accent = defaultAccentForMode(currentAccent.mode))
                                }
                                onEndTransaction()
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MinimalistRoyalBlue,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("accent_reset_button")
                        ) {
                            Text("Reset", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            FilterSubTab.PRESET -> Unit
        }
            }
        }
    }

    val paletteTarget = activePaletteTarget
    if (paletteTarget != null && selectedLayer != null) {
        val textLayer = StudioViewModel.representativeTextLayer(selectedLayer)
        val eff = StudioViewModel.representativeEffectStyle(selectedLayer)
        val seedColor = when (paletteTarget) {
            FilterPaletteTarget.STROKE -> textLayer?.strokeColorArgb ?: eff.strokeColorArgb
            FilterPaletteTarget.FILL -> StudioViewModel.representativeFillStyle(selectedLayer).fillColorArgb ?: 0xFFFF4D4FL
            FilterPaletteTarget.ACCENT -> textLayer?.accent?.accentColorArgb ?: eff.accent.accentColorArgb
        }
        ColorPalettePickerDialog(
            initialArgb = seedColor,
            onColorSelected = { chosenArgb ->
                when (paletteTarget) {
                    FilterPaletteTarget.STROKE -> {
                        onUpdateEffectStyleTransient { prev ->
                            prev.copy(
                                strokeWidth = if (prev.strokeWidth <= 0.5f) 4f else prev.strokeWidth,
                                strokeColorArgb = chosenArgb
                            )
                        }
                        onEndTransaction()
                    }
                    FilterPaletteTarget.FILL -> {
                        onSetFillColor(chosenArgb)
                    }
                    FilterPaletteTarget.ACCENT -> {
                        onUpdateEffectStyleTransient { prev ->
                            prev.copy(accent = prev.accent.copy(accentColorArgb = chosenArgb))
                        }
                        onEndTransaction()
                    }
                }
                activePaletteTarget = null
            },
            onDismiss = { activePaletteTarget = null }
        )
    }
}

private fun defaultAccentForMode(mode: LayerAccentMode): LayerAccentStyle {
    return when (mode) {
        LayerAccentMode.NONE -> LayerAccentStyle(mode = LayerAccentMode.NONE)
        LayerAccentMode.OUTLINE -> LayerAccentStyle(
            mode = LayerAccentMode.OUTLINE,
            outlineWidth = 4f,
            accentColorArgb = 0xFF000000L
        )
        LayerAccentMode.REVERSE_OUTLINE -> LayerAccentStyle(
            mode = LayerAccentMode.REVERSE_OUTLINE,
            outlineWidth = 4f,
            accentColorArgb = 0xFFFFFFFFL
        )
        LayerAccentMode.BACKGROUND -> LayerAccentStyle(
            mode = LayerAccentMode.BACKGROUND,
            accentColorArgb = 0xFF000000L,
            bgCornerRadius = 16f,
            bgPadding = 14f
        )
        LayerAccentMode.REVERSE_BACKGROUND -> LayerAccentStyle(
            mode = LayerAccentMode.REVERSE_BACKGROUND,
            accentColorArgb = 0xFFFFFFFFL,
            bgCornerRadius = 16f,
            bgPadding = 14f
        )
        LayerAccentMode.THREE_D -> LayerAccentStyle(
            mode = LayerAccentMode.THREE_D,
            threeDDepth = 20f,
            threeDAngleDeg = 52f,
            threeDDarken = 0.25f,
            threeDColorArgb = 0xFF1A1A1AL
        )
        LayerAccentMode.SHADOW -> LayerAccentStyle(
            mode = LayerAccentMode.SHADOW,
            shadowEnabled = true,
            shadowColorArgb = 0xFF000000L,
            shadowThickness = 8f,
            shadowDistance = 14f
        )
    }
}

@Composable
private fun AccentPresetCard(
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
            .height(68.dp)
            .neumorphicRaised(
                cornerRadius = 14.dp,
                surfaceOverride = cardBg,
                selectedBorderColor = selectedBorder,
                borderWidth = if (selected) 1.75.dp else 1.dp
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("accent_card_${mode.name.lowercase()}"),
        contentAlignment = Alignment.Center
    ) {
        when (mode) {
            LayerAccentMode.NONE -> {
                Text(
                    text = "None",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF9BA1AC),
                    textAlign = TextAlign.Center
                )
            }
            LayerAccentMode.OUTLINE -> {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Outline",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            drawStyle = Stroke(width = 7f, join = StrokeJoin.Round)
                        )
                    )
                    Text(
                        text = "Outline",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            LayerAccentMode.REVERSE_OUTLINE -> {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Reverse\nOutline",
                        fontSize = 14.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            drawStyle = Stroke(width = 7f, join = StrokeJoin.Round)
                        )
                    )
                    Text(
                        text = "Reverse\nOutline",
                        fontSize = 14.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                        textAlign = TextAlign.Center
                    )
                }
            }
            LayerAccentMode.BACKGROUND -> {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF0B0C0E))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Background",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }
            LayerAccentMode.REVERSE_BACKGROUND -> {
                val textMeasurer = rememberTextMeasurer()
                val labelStyle = TextStyle(
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF14161A),
                    textAlign = TextAlign.Center
                )
                val topMeasured = remember(textMeasurer) {
                    textMeasurer.measure("Reverse", style = labelStyle)
                }
                val botMeasured = remember(textMeasurer) {
                    textMeasurer.measure("Background", style = labelStyle)
                }
                Box(contentAlignment = Alignment.Center) {
                    Canvas(
                        modifier = Modifier
                            .matchParentSize()
                    ) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        val padX = 9.dp.toPx()
                        val padY = 4.dp.toPx()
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
                            pathEffect = android.graphics.CornerPathEffect(7.dp.toPx())
                        }
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawPath(unionPath, pillPaint)
                        }
                    }
                    Text(
                        text = "Reverse\nBackground",
                        style = labelStyle,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            LayerAccentMode.THREE_D -> {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "3D",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF0A0D14),
                        modifier = Modifier.offset(x = 2.5.dp, y = 2.5.dp)
                    )
                    Text(
                        text = "3D",
                        fontSize = 16.sp,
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
                        style = MaterialTheme.typography.bodyMedium.copy(
                            shadow = androidx.compose.ui.graphics.Shadow(
                                color = Color.Black.copy(alpha = 0.85f),
                                offset = androidx.compose.ui.geometry.Offset.Zero,
                                blurRadius = 10f
                            )
                        )
                    )
                }
            }
        }

        if (selected && mode != LayerAccentMode.NONE) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(4.dp)
                    .testTag("accent_card_tune_badge")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Adjust Accent",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun FilterColorSwatchesRow(
    selectedArgb: Long,
    tagPrefix: String,
    showUtilityButtons: Boolean = true,
    extraPresetColors: List<Long> = emptyList(),
    onOpenPalette: () -> Unit,
    onLaunchEyedropper: () -> Unit,
    onSelectColor: (Long) -> Unit
) {
    val swatches = remember(extraPresetColors) {
        (extraPresetColors + LAYER_COLORS).distinct()
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showUtilityButtons) {
            FilterEyedropperButton(
                tag = "${tagPrefix}_eyedropper",
                onClick = onLaunchEyedropper
            )
            FilterPaletteButton(
                tag = "${tagPrefix}_palette",
                onClick = onOpenPalette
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
                        .size(26.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Color(argb.toInt()))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) StudioEmerald else MaterialTheme.colorScheme.outline,
                            shape = androidx.compose.foundation.shape.CircleShape
                        )
                        .clickable { onSelectColor(argb) }
                        .testTag("${tagPrefix}_$idx")
                )
            }
        }
    }
}

@Composable
private fun FilterEyedropperButton(
    tag: String,
    onClick: () -> Unit
) {
    val style = StudioStyleTheme.colors
    Box(
        modifier = Modifier
            .size(30.dp)
            .neumorphicRaised(
                cornerRadius = 15.dp,
                selectedBorderColor = style.minimalistPrimary.copy(alpha = 0.7f),
                borderWidth = 1.5.dp
            )
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Colorize,
            contentDescription = "Pick Color from Screen",
            tint = style.ink,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun FilterPaletteButton(
    tag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(
                Brush.sweepGradient(
                    listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                )
            )
            .border(1.5.dp, Color.White, androidx.compose.foundation.shape.CircleShape)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Palette,
            contentDescription = "Custom Color Palette",
            tint = Color.White,
            modifier = Modifier.size(15.dp)
        )
    }
}

@Composable
private fun PresetToolContent(
    selectedPreset: TextStylePreset,
    collectionTab: PresetCollectionTab,
    favoritePresetIds: Set<String>,
    recentPresetIds: List<String>,
    onSelectCollectionTab: (PresetCollectionTab) -> Unit,
    onSelectPreset: (TextStylePreset) -> Unit,
    onToggleFavoritePreset: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val displayedPresets = remember(collectionTab, favoritePresetIds, recentPresetIds) {
        when (collectionTab) {
            PresetCollectionTab.ALL -> TextStylePreset.entries
            PresetCollectionTab.FAVORITES -> TextStylePreset.entries.filter {
                it != TextStylePreset.NONE && it.id in favoritePresetIds
            }
            PresetCollectionTab.RECENT -> recentPresetIds.mapNotNull { id ->
                TextStylePreset.fromId(id)?.takeIf { it != TextStylePreset.NONE }
            }
        }
    }
    val previewTypeface = remember { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Sub-tab bar matching reference: [Bookmark] [Recent] [All] ---- [Save active bookmark]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PresetSubTabItem(
                    selected = collectionTab == PresetCollectionTab.FAVORITES,
                    tag = "preset_subtab_favorites",
                    onClick = { onSelectCollectionTab(PresetCollectionTab.FAVORITES) }
                ) {
                    Icon(
                        imageVector = if (collectionTab == PresetCollectionTab.FAVORITES) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = "Favorites",
                        tint = StudioStyleTheme.colors.ink,
                        modifier = Modifier.size(20.dp)
                    )
                }

                PresetSubTabItem(
                    selected = collectionTab == PresetCollectionTab.RECENT,
                    tag = "preset_subtab_recent",
                    onClick = { onSelectCollectionTab(PresetCollectionTab.RECENT) }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = "Recent",
                        tint = StudioStyleTheme.colors.ink,
                        modifier = Modifier.size(20.dp)
                    )
                }

                PresetSubTabItem(
                    selected = collectionTab == PresetCollectionTab.ALL,
                    tag = "preset_subtab_all",
                    onClick = { onSelectCollectionTab(PresetCollectionTab.ALL) }
                ) {
                    Text(
                        text = "All",
                        fontSize = 14.sp,
                        fontWeight = if (collectionTab == PresetCollectionTab.ALL) FontWeight.Bold else FontWeight.Medium,
                        color = StudioStyleTheme.colors.ink
                    )
                }
            }

            if (selectedPreset != TextStylePreset.NONE) {
                val isSaved = selectedPreset.id in favoritePresetIds
                Row(
                    modifier = Modifier
                        .glassSurface(
                            shape = RoundedCornerShape(999.dp),
                            tintOverride = if (isSaved) StudioStyleTheme.colors.minimalistPrimary.copy(alpha = 0.22f) else null
                        )
                        .clickable { onToggleFavoritePreset(selectedPreset.id) }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                        .testTag("preset_save_active_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isSaved) "Saved Preset" else "Save Preset",
                        tint = StudioStyleTheme.colors.ink,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isSaved) "Saved" else "Save",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StudioStyleTheme.colors.ink
                    )
                }
            }
        }

        if (displayedPresets.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("preset_empty_state"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Icon(
                        imageVector = if (collectionTab == PresetCollectionTab.FAVORITES) Icons.Rounded.BookmarkBorder else Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = if (collectionTab == PresetCollectionTab.FAVORITES) {
                            "No saved favorite styles yet"
                        } else {
                            "No recently used styles yet"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("preset_grid"),
                contentPadding = PaddingValues(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(displayedPresets, key = { it.id }) { preset ->
                    PresetStyleGridCard(
                        preset = preset,
                        selected = selectedPreset == preset,
                        isFavorite = preset.id in favoritePresetIds,
                        typeface = previewTypeface,
                        onClick = { onSelectPreset(preset) },
                        onToggleFavorite = { onToggleFavoritePreset(preset.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetSubTabItem(
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        content()
        Box(
            modifier = Modifier
                .width(24.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) StudioStyleTheme.colors.minimalistPrimary else Color.Transparent)
        )
    }
}

@Composable
private fun PresetStyleGridCard(
    preset: TextStylePreset,
    selected: Boolean,
    isFavorite: Boolean,
    typeface: Typeface,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val style = StudioStyleTheme.colors
    val cardBg = if (style.isDark) Color(0xFF1A2240) else Color(0xFF222A44)
    val selectedBorder = if (selected) style.minimalistPrimary else null

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .neumorphicRaised(
                cornerRadius = 14.dp,
                surfaceOverride = cardBg,
                selectedBorderColor = selectedBorder,
                borderWidth = if (selected) 1.75.dp else 1.dp
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = preset.label }
            .testTag("preset_card_${preset.id}")
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            drawIntoCanvas { canvas ->
                PresetStyleRenderer.drawPresetCardPreview(
                    canvas = canvas.nativeCanvas,
                    width = size.width,
                    height = size.height,
                    preset = preset,
                    baseTypeface = typeface
                )
            }
        }

        if (preset != TextStylePreset.NONE) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(
                        if (isFavorite) StudioAmber.copy(alpha = 0.22f)
                        else Color.Black.copy(alpha = 0.30f)
                    )
                    .clickable(onClick = onToggleFavorite)
                    .testTag("preset_bookmark_${preset.id}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = if (isFavorite) "Remove ${preset.label} favorite" else "Save ${preset.label} favorite",
                    tint = if (isFavorite) StudioAmber else Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

