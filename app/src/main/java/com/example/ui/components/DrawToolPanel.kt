package com.example.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.draw.DrawBrushPreset
import com.example.draw.DrawColorTab
import com.example.draw.DrawEngine
import com.example.draw.DrawPopupPanel
import com.example.draw.DrawStabilizerConfig
import com.example.draw.DrawStabilizerMethod
import com.example.draw.DrawToolMode
import com.example.draw.DrawToolState
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun DrawBottomWorkspace(
    drawState: DrawToolState,
    isCreatorViewActive: Boolean = false,
    onSelectToolMode: (DrawToolMode) -> Unit,
    onSelectBrushPreset: (DrawBrushPreset) -> Unit,
    onBrushSizeChange: (Float) -> Unit,
    onBrushOpacityChange: (Float) -> Unit,
    onColorChange: (Int) -> Unit,
    onColorTabChange: (DrawColorTab) -> Unit,
    onTogglePopup: (DrawPopupPanel) -> Unit,
    onDismissPopup: () -> Unit,
    onToggleSlidersVisible: () -> Unit,
    onUpdateStabilizer: ((DrawStabilizerConfig) -> DrawStabilizerConfig) -> Unit,
    onCloseDrawMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = StudioStyleTheme.colors
    if (isCreatorViewActive) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .pointerInput(Unit) { detectTapGestures { } }
            .testTag("draw_bottom_workspace"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when (drawState.activePopup) {
            DrawPopupPanel.TOOL_MODE -> {
                DrawToolModePopup(
                    currentMode = drawState.toolMode,
                    onSelectMode = onSelectToolMode,
                    modifier = Modifier
                        .align(Alignment.Start)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            DrawPopupPanel.BRUSH_PRESETS -> {
                DrawBrushPresetPopup(
                    selectedPreset = drawState.preset,
                    onSelectPreset = onSelectBrushPreset,
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            DrawPopupPanel.STABILIZER -> {
                DrawStabilizerPopup(
                    config = drawState.activeStabilizer,
                    onUpdateStabilizer = onUpdateStabilizer,
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            DrawPopupPanel.COLOR_PICKER -> {
                DrawColorPickerPopup(
                    drawState = drawState,
                    onColorChange = onColorChange,
                    onOpacityChange = onBrushOpacityChange,
                    onTabChange = onColorTabChange,
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            DrawPopupPanel.NONE -> Unit
        }

        if (drawState.slidersVisible && drawState.activePopup == DrawPopupPanel.NONE) {
            Surface(
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .padding(bottom = 2.dp)
                    .glassSurface(
                        shape = RoundedCornerShape(16.dp),
                        strong = true
                    )
                    .testTag("draw_sliders_container")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DrawPrecisionSliderRow(
                        label = String.format(Locale.US, "%.1f", drawState.brushSizePx),
                        value = drawState.brushSizePx,
                        valueRange = 1f..120f,
                        step = 1f,
                        trackBrush = Brush.horizontalGradient(
                            listOf(MinimalistRoyalBlue, StudioAzure)
                        ),
                        isCheckerboard = false,
                        isProgressFill = true,
                        sliderTag = "draw_size_slider",
                        minusTag = "draw_size_minus",
                        plusTag = "draw_size_plus",
                        onValueChange = onBrushSizeChange
                    )

                    val opacityPct = (drawState.brushOpacity * 100f).roundToInt().coerceIn(1, 100)
                    val baseColor = Color(drawState.brushColorArgb).copy(alpha = 1f)
                    DrawPrecisionSliderRow(
                        label = "$opacityPct",
                        value = drawState.brushOpacity,
                        valueRange = 0.01f..1f,
                        step = 0.02f,
                        trackBrush = Brush.horizontalGradient(
                            listOf(Color.Transparent, baseColor)
                        ),
                        isCheckerboard = true,
                        sliderTag = "draw_opacity_slider",
                        minusTag = "draw_opacity_minus",
                        plusTag = "draw_opacity_plus",
                        onValueChange = onBrushOpacityChange
                    )
                }
            }
        }

        val dockShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        Surface(
            shape = dockShape,
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .glassSurface(shape = dockShape, strong = true)
                .testTag("draw_bottom_bar")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1. Tool Mode Switch (Brush / Eraser)
                val isToolPopup = drawState.activePopup == DrawPopupPanel.TOOL_MODE
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isToolPopup || drawState.toolMode == DrawToolMode.ERASER) {
                                MinimalistRoyalBlue.copy(alpha = 0.24f)
                            } else Color.Transparent
                        )
                        .clickable { onTogglePopup(DrawPopupPanel.TOOL_MODE) }
                        .testTag("draw_tool_mode_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (drawState.toolMode == DrawToolMode.BRUSH) {
                        Icon(
                            imageVector = Icons.Rounded.Brush,
                            contentDescription = "Brush tool mode",
                            tint = style.ink,
                            modifier = Modifier.size(24.dp)
                        )
                    } else {
                        EraserGlyph(
                            tint = style.ink,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // 2. Brush Size Circle & Brush Presets Picker
                val isPresetsPopup = drawState.activePopup == DrawPopupPanel.BRUSH_PRESETS
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .clickable { onTogglePopup(DrawPopupPanel.BRUSH_PRESETS) }
                        .testTag("draw_brush_preset_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0E1320))
                            .border(
                                width = if (isPresetsPopup) 2.2.dp else 1.5.dp,
                                color = if (isPresetsPopup) MinimalistRoyalBlue else Color.White.copy(alpha = 0.9f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f", drawState.brushSizePx),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                // 3. Color Square Swatch Button
                val isColorPopup = drawState.activePopup == DrawPopupPanel.COLOR_PICKER
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onTogglePopup(DrawPopupPanel.COLOR_PICKER) }
                        .testTag("draw_color_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                width = if (isColorPopup) 2.2.dp else 1.5.dp,
                                color = if (isColorPopup) MinimalistRoyalBlue else Color.White.copy(alpha = 0.9f),
                                shape = RoundedCornerShape(8.dp)
                            )
                    ) {
                        CheckerboardBackdrop(modifier = Modifier.fillMaxSize(), cellDp = 5.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Color(drawState.brushColorArgb).copy(alpha = drawState.brushOpacity)
                                )
                        )
                    }
                }

                // 4. Stabilizer Button (Strictly in down side)
                val stab = drawState.activeStabilizer
                val isStabActive = stab.constantLevel > 0 || stab.fastStrokesLevel > 0
                val isStabPopup = drawState.activePopup == DrawPopupPanel.STABILIZER
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isStabPopup) MinimalistRoyalBlue.copy(alpha = 0.28f)
                            else if (isStabActive) MinimalistRoyalBlue.copy(alpha = 0.16f)
                            else Color.Transparent
                        )
                        .clickable { onTogglePopup(DrawPopupPanel.STABILIZER) }
                        .testTag("draw_stabilizer_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Icon(
                            imageVector = Icons.Rounded.PanTool,
                            contentDescription = "Stabilizer settings",
                            tint = style.ink,
                            modifier = Modifier.size(22.dp)
                        )
                        if (isStabActive) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MinimalistRoyalBlue)
                            )
                        }
                    }
                }

                // 5. Sliders Toggle Button
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            if (drawState.activePopup != DrawPopupPanel.NONE) {
                                onDismissPopup()
                            } else {
                                onToggleSlidersVisible()
                            }
                        }
                        .testTag("draw_sliders_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (drawState.slidersVisible && drawState.activePopup == DrawPopupPanel.NONE) {
                            Icons.Rounded.KeyboardArrowDown
                        } else {
                            Icons.Rounded.KeyboardArrowUp
                        },
                        contentDescription = "Toggle draw sliders",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // 6. Done / Exit Draw Mode Button
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MinimalistRoyalBlue,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onCloseDrawMode() }
                        .testTag("draw_close_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Done drawing",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Done",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawToolModePopup(
    currentMode: DrawToolMode,
    onSelectMode: (DrawToolMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    Surface(
        shape = shape,
        color = Color.Transparent,
        modifier = modifier
            .widthIn(min = 190.dp, max = 260.dp)
            .glassSurface(shape = shape, strong = true)
            .testTag("draw_popup_tool_mode")
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val brushSelected = currentMode == DrawToolMode.BRUSH
            Column(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (brushSelected) MinimalistRoyalBlue.copy(alpha = 0.26f)
                        else Color.Transparent
                    )
                    .border(
                        width = if (brushSelected) 1.5.dp else 1.dp,
                        color = if (brushSelected) MinimalistRoyalBlue else StudioStyleTheme.colors.glassBorderSubtle,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelectMode(DrawToolMode.BRUSH) }
                    .padding(vertical = 10.dp, horizontal = 8.dp)
                    .testTag("draw_mode_brush"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Brush,
                    contentDescription = "Brush",
                    tint = StudioStyleTheme.colors.ink,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = "Brush",
                    color = StudioStyleTheme.colors.ink,
                    fontSize = 12.sp,
                    fontWeight = if (brushSelected) FontWeight.Bold else FontWeight.Medium
                )
            }

            val eraserSelected = currentMode == DrawToolMode.ERASER
            Column(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (eraserSelected) MinimalistRoyalBlue.copy(alpha = 0.26f)
                        else Color.Transparent
                    )
                    .border(
                        width = if (eraserSelected) 1.5.dp else 1.dp,
                        color = if (eraserSelected) MinimalistRoyalBlue else StudioStyleTheme.colors.glassBorderSubtle,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelectMode(DrawToolMode.ERASER) }
                    .padding(vertical = 10.dp, horizontal = 8.dp)
                    .testTag("draw_mode_eraser"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                EraserGlyph(
                    tint = StudioStyleTheme.colors.ink,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = "Eraser",
                    color = StudioStyleTheme.colors.ink,
                    fontSize = 12.sp,
                    fontWeight = if (eraserSelected) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun DrawBrushPresetPopup(
    selectedPreset: DrawBrushPreset,
    onSelectPreset: (DrawBrushPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    val strokePreviewColor = if (StudioStyleTheme.colors.isDark) android.graphics.Color.WHITE else android.graphics.Color.BLACK
    Surface(
        shape = shape,
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 420.dp)
            .heightIn(max = 310.dp)
            .glassSurface(shape = shape, strong = true)
            .testTag("draw_popup_brush_presets")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp)
        ) {
            DrawBrushPreset.entries.forEach { preset ->
                val isSelected = preset == selectedPreset
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .background(
                            if (isSelected) MinimalistRoyalBlue.copy(alpha = 0.22f)
                            else Color.Transparent
                        )
                        .clickable { onSelectPreset(preset) }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .testTag("draw_preset_${preset.id}"),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(20.dp)
                    ) {
                        val w = size.width
                        val h = size.height
                        if (w > 4f && h > 4f) {
                            val pts = ArrayList<DrawEngine.StrokePoint>(28)
                            val count = 26
                            for (i in 0..count) {
                                val t = i.toFloat() / count.toFloat()
                                val px = w * (0.08f + 0.84f * t)
                                val py = h * (0.52f - 0.30f * sin(t * 2.0 * PI).toFloat())
                                pts.add(DrawEngine.StrokePoint(px, py, i * 16L))
                            }
                            drawIntoCanvas { canvas ->
                                DrawEngine.renderStrokeToCanvas(
                                    canvas = canvas.nativeCanvas,
                                    points = pts,
                                    pointScale = 1f,
                                    widthScale = 0.42f,
                                    toolMode = DrawToolMode.BRUSH,
                                    preset = preset,
                                    brushSizePx = preset.defaultSizePx.coerceIn(10f, 24f),
                                    opacity = 1f,
                                    colorArgb = strokePreviewColor
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = preset.displayName,
                            color = StudioStyleTheme.colors.ink,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f", preset.defaultSizePx),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawStabilizerPopup(
    config: DrawStabilizerConfig,
    onUpdateStabilizer: ((DrawStabilizerConfig) -> DrawStabilizerConfig) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    Surface(
        shape = shape,
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 380.dp)
            .heightIn(max = 310.dp)
            .glassSurface(shape = shape, strong = true)
            .testTag("draw_popup_stabilizer")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "Stabilizer",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Set for Current Brush",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp
                )
                Switch(
                    checked = config.setForCurrentBrush,
                    onCheckedChange = { checked ->
                        onUpdateStabilizer { it.copy(setForCurrentBrush = checked) }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = MinimalistRoyalBlue
                    ),
                    modifier = Modifier.testTag("draw_stabilizer_per_brush_switch")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Method",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(8.dp)
                        )
                ) {
                    DrawStabilizerMethod.entries.forEach { method ->
                        val selected = config.method == method
                        val tag = if (method == DrawStabilizerMethod.REAL_TIME) {
                            "draw_stabilizer_method_realtime"
                        } else {
                            "draw_stabilizer_method_after"
                        }
                        val stabInk = StudioStyleTheme.colors.ink
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .background(
                                    if (selected) {
                                        MinimalistRoyalBlue.copy(alpha = if (StudioStyleTheme.colors.isDark) 0.34f else 0.16f)
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .clickable {
                                    onUpdateStabilizer { it.copy(method = method) }
                                }
                                .testTag(tag),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = method.label,
                                color = stabInk,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Constant",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp
                    )
                    Text(
                        text = if (config.constantLevel <= 0) "OFF" else "${config.constantLevel}",
                        color = StudioStyleTheme.colors.ink,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("draw_stabilizer_constant_value")
                    )
                }
                DrawPrecisionSliderRow(
                    label = null,
                    value = config.constantLevel.toFloat(),
                    valueRange = 0f..10f,
                    step = 1f,
                    trackBrush = Brush.horizontalGradient(listOf(MinimalistRoyalBlue, StudioAzure)),
                    isCheckerboard = false,
                    isProgressFill = true,
                    sliderTag = "draw_stabilizer_constant_slider",
                    minusTag = "draw_stabilizer_constant_minus",
                    plusTag = "draw_stabilizer_constant_plus",
                    onValueChange = { v ->
                        onUpdateStabilizer { it.copy(constantLevel = v.roundToInt().coerceIn(0, 10)) }
                    }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Fast Strokes",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp
                    )
                    Text(
                        text = if (config.fastStrokesLevel <= 0) "OFF" else "${config.fastStrokesLevel}",
                        color = StudioStyleTheme.colors.ink,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("draw_stabilizer_fast_value")
                    )
                }
                DrawPrecisionSliderRow(
                    label = null,
                    value = config.fastStrokesLevel.toFloat(),
                    valueRange = 0f..10f,
                    step = 1f,
                    trackBrush = Brush.horizontalGradient(listOf(MinimalistRoyalBlue, StudioAzure)),
                    isCheckerboard = false,
                    isProgressFill = true,
                    sliderTag = "draw_stabilizer_fast_slider",
                    minusTag = "draw_stabilizer_fast_minus",
                    plusTag = "draw_stabilizer_fast_plus",
                    onValueChange = { v ->
                        onUpdateStabilizer { it.copy(fastStrokesLevel = v.roundToInt().coerceIn(0, 10)) }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Use Legacy Stabilization",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp
                )
                Switch(
                    checked = config.useLegacyStabilization,
                    onCheckedChange = { checked ->
                        onUpdateStabilizer { it.copy(useLegacyStabilization = checked) }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = MinimalistRoyalBlue
                    ),
                    modifier = Modifier.testTag("draw_stabilizer_legacy_switch")
                )
            }
        }
    }
}

@Composable
private fun DrawColorPickerPopup(
    drawState: DrawToolState,
    onColorChange: (Int) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onTabChange: (DrawColorTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    val opacityPct = (drawState.brushOpacity * 100f).roundToInt().coerceIn(1, 100)
    val opaqueColor = Color(drawState.brushColorArgb).copy(alpha = 1f)
    val prevColor = Color(drawState.previousColorArgb).copy(alpha = 1f)

    Surface(
        shape = shape,
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 400.dp)
            .heightIn(max = 320.dp)
            .glassSurface(shape = shape, strong = true)
            .testTag("draw_popup_color_picker")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header: Color + [Previous | Current] split pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Color",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier
                        .width(86.dp)
                        .height(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(8.dp)
                        )
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .background(prevColor)
                            .clickable { onColorChange(drawState.previousColorArgb) }
                            .testTag("draw_color_previous_pill")
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxSize()
                            .background(Color.White.copy(alpha = 0.3f))
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .background(opaqueColor)
                            .testTag("draw_color_current_pill")
                    )
                }
            }

            // Tab Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (drawState.activeColorTab) {
                    DrawColorTab.PALETTE -> {
                        Text(
                            text = "Palette",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    width = 1.dp,
                                    color = StudioStyleTheme.colors.glassBorderSubtle,
                                    shape = RoundedCornerShape(10.dp)
                                )
                        ) {
                            CheckerboardBackdrop(
                                modifier = Modifier.matchParentSize(),
                                cellDp = 7.dp
                            )
                            Column(modifier = Modifier.fillMaxWidth()) {
                                val rows = drawState.paletteColors.chunked(8)
                                val totalRows = maxOf(rows.size, 4)
                                for (r in 0 until totalRows) {
                                    val rowColors = rows.getOrNull(r).orEmpty()
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        for (c in 0 until 8) {
                                            val swatchArgb = rowColors.getOrNull(c)
                                            val idx = r * 8 + c
                                            if (swatchArgb != null) {
                                                val isCur = (swatchArgb or AndroidColor.BLACK) == (drawState.brushColorArgb or AndroidColor.BLACK)
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(34.dp)
                                                        .background(Color(swatchArgb))
                                                        .border(
                                                            width = if (isCur) 2.dp else 0.5.dp,
                                                            color = if (isCur) Color.White else Color.White.copy(alpha = 0.25f)
                                                        )
                                                        .clickable { onColorChange(swatchArgb) }
                                                        .testTag("draw_palette_swatch_$idx")
                                                )
                                            } else {
                                                Spacer(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(34.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Checkerboard preview bar showing current color on left
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .border(1.dp, StudioStyleTheme.colors.glassBorderSubtle, RoundedCornerShape(6.dp))
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(42.dp)
                                    .fillMaxSize()
                                    .background(opaqueColor)
                            )
                            CheckerboardBackdrop(modifier = Modifier.weight(1f).fillMaxSize(), cellDp = 6.dp)
                        }
                    }

                    DrawColorTab.RGB, DrawColorTab.HSB -> {
                        val hsv = remember(drawState.brushColorArgb) {
                            FloatArray(3).also { AndroidColor.colorToHSV(drawState.brushColorArgb, it) }
                        }
                        val hue = hsv[0]
                        val sat = hsv[1]
                        val bri = hsv[2]
                        val pureHueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(188.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            HsvWheelDiamondPicker(
                                hue = hue,
                                sat = sat,
                                bri = bri,
                                onHsvChanged = { nh, ns, nv ->
                                    onColorChange(AndroidColor.HSVToColor(floatArrayOf(nh, ns, nv)))
                                },
                                modifier = Modifier
                                    .size(182.dp)
                                    .testTag("draw_color_wheel_canvas")
                            )
                        }

                        val hexText = remember(drawState.brushColorArgb) {
                            String.format(Locale.US, "#%06X", drawState.brushColorArgb and 0xFFFFFF)
                        }
                        Text(
                            text = hexText,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("draw_color_hex_label")
                        )

                        if (drawState.activeColorTab == DrawColorTab.RGB) {
                            val rVal = AndroidColor.red(drawState.brushColorArgb)
                            val gVal = AndroidColor.green(drawState.brushColorArgb)
                            val bVal = AndroidColor.blue(drawState.brushColorArgb)

                            DrawPrecisionSliderRow(
                                label = "$rVal",
                                value = rVal.toFloat(),
                                valueRange = 0f..255f,
                                step = 1f,
                                trackBrush = Brush.horizontalGradient(
                                    listOf(Color(0, gVal, bVal), Color(255, gVal, bVal))
                                ),
                                isCheckerboard = false,
                                sliderTag = "draw_color_r_slider",
                                minusTag = "draw_color_r_minus",
                                plusTag = "draw_color_r_plus",
                                onValueChange = { nr ->
                                    onColorChange(AndroidColor.rgb(nr.roundToInt().coerceIn(0, 255), gVal, bVal))
                                }
                            )
                            DrawPrecisionSliderRow(
                                label = "$gVal",
                                value = gVal.toFloat(),
                                valueRange = 0f..255f,
                                step = 1f,
                                trackBrush = Brush.horizontalGradient(
                                    listOf(Color(rVal, 0, bVal), Color(rVal, 255, bVal))
                                ),
                                isCheckerboard = false,
                                sliderTag = "draw_color_g_slider",
                                minusTag = "draw_color_g_minus",
                                plusTag = "draw_color_g_plus",
                                onValueChange = { ng ->
                                    onColorChange(AndroidColor.rgb(rVal, ng.roundToInt().coerceIn(0, 255), bVal))
                                }
                            )
                            DrawPrecisionSliderRow(
                                label = "$bVal",
                                value = bVal.toFloat(),
                                valueRange = 0f..255f,
                                step = 1f,
                                trackBrush = Brush.horizontalGradient(
                                    listOf(Color(rVal, gVal, 0), Color(rVal, gVal, 255))
                                ),
                                isCheckerboard = false,
                                sliderTag = "draw_color_b_slider",
                                minusTag = "draw_color_b_minus",
                                plusTag = "draw_color_b_plus",
                                onValueChange = { nb ->
                                    onColorChange(AndroidColor.rgb(rVal, gVal, nb.roundToInt().coerceIn(0, 255)))
                                }
                            )
                        } else {
                            val sPct = (sat * 100f).roundToInt().coerceIn(0, 100)
                            val bPct = (bri * 100f).roundToInt().coerceIn(0, 100)
                            val grayValColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 0f, bri)))
                            val fullSatColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, bri)))
                            val fullBriColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, sat, 1f)))

                            DrawPrecisionSliderRow(
                                label = "${hue.roundToInt()}°",
                                value = hue,
                                valueRange = 0f..360f,
                                step = 2f,
                                trackBrush = Brush.horizontalGradient(
                                    listOf(
                                        Color(0xFFFF0000),
                                        Color(0xFFFFFF00),
                                        Color(0xFF00FF00),
                                        Color(0xFF00FFFF),
                                        Color(0xFF0000FF),
                                        Color(0xFFFF00FF),
                                        Color(0xFFFF0000)
                                    )
                                ),
                                isCheckerboard = false,
                                sliderTag = "draw_color_h_slider",
                                minusTag = "draw_color_h_minus",
                                plusTag = "draw_color_h_plus",
                                onValueChange = { nh ->
                                    onColorChange(AndroidColor.HSVToColor(floatArrayOf(nh.coerceIn(0f, 360f), sat, bri)))
                                }
                            )
                            DrawPrecisionSliderRow(
                                label = "$sPct%",
                                value = sat * 100f,
                                valueRange = 0f..100f,
                                step = 2f,
                                trackBrush = Brush.horizontalGradient(listOf(grayValColor, fullSatColor)),
                                isCheckerboard = false,
                                sliderTag = "draw_color_s_slider",
                                minusTag = "draw_color_s_minus",
                                plusTag = "draw_color_s_plus",
                                onValueChange = { ns ->
                                    onColorChange(AndroidColor.HSVToColor(floatArrayOf(hue, (ns / 100f).coerceIn(0f, 1f), bri)))
                                }
                            )
                            DrawPrecisionSliderRow(
                                label = "$bPct%",
                                value = bri * 100f,
                                valueRange = 0f..100f,
                                step = 2f,
                                trackBrush = Brush.horizontalGradient(listOf(Color.Black, fullBriColor)),
                                isCheckerboard = false,
                                sliderTag = "draw_color_v_slider",
                                minusTag = "draw_color_v_minus",
                                plusTag = "draw_color_v_plus",
                                onValueChange = { nv ->
                                    onColorChange(AndroidColor.HSVToColor(floatArrayOf(hue, sat, (nv / 100f).coerceIn(0f, 1f))))
                                }
                            )
                        }
                    }
                }

                // Shared Opacity % Row inside Color Popup
                DrawPrecisionSliderRow(
                    label = "$opacityPct%",
                    value = drawState.brushOpacity,
                    valueRange = 0.01f..1f,
                    step = 0.02f,
                    trackBrush = Brush.horizontalGradient(listOf(Color.Transparent, opaqueColor)),
                    isCheckerboard = true,
                    sliderTag = "draw_color_opacity_slider",
                    minusTag = "draw_color_opacity_minus",
                    plusTag = "draw_color_opacity_plus",
                    onValueChange = onOpacityChange
                )
            }

            // Bottom Sub-Tabs inside Color Picker Popup: Palette | RGB | HSB
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = if (StudioStyleTheme.colors.isDark) 0.55f else 0.06f))
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DrawColorTab.entries.forEach { tab ->
                    val selected = drawState.activeColorTab == tab
                    val icon = when (tab) {
                        DrawColorTab.PALETTE -> Icons.Rounded.GridView
                        DrawColorTab.RGB -> Icons.Rounded.Tonality
                        DrawColorTab.HSB -> Icons.Rounded.Tune
                    }
                    val tag = when (tab) {
                        DrawColorTab.PALETTE -> "draw_color_tab_palette"
                        DrawColorTab.RGB -> "draw_color_tab_rgb"
                        DrawColorTab.HSB -> "draw_color_tab_hsb"
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onTabChange(tab) }
                            .padding(vertical = 4.dp)
                            .testTag(tag),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        val tabInk = StudioStyleTheme.colors.ink
                        Icon(
                            imageVector = icon,
                            contentDescription = tab.label,
                            tint = tabInk,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = tab.label,
                            color = tabInk,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HsvWheelDiamondPicker(
    hue: Float,
    sat: Float,
    bri: Float,
    onHsvChanged: (Float, Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val liveHue by rememberUpdatedState(hue)
    val liveSat by rememberUpdatedState(sat)
    val liveBri by rememberUpdatedState(bri)
    val liveCallback by rememberUpdatedState(onHsvChanged)
    var dragTarget by remember { mutableIntStateOf(0) } // 1 = ring, 2 = diamond

    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val outerR = min(size.width, size.height) * 0.48f
                    val innerR = outerR * 0.72f
                    val r = hypot(down.position.x - cx, down.position.y - cy)
                    dragTarget = if (r >= (innerR + outerR) * 0.36f && r >= innerR * 0.92f) 1 else 2

                    fun updateAt(pos: Offset) {
                        val dx = pos.x - cx
                        val dy = pos.y - cy
                        if (dragTarget == 1) {
                            val deg = (Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 360f) % 360f
                            val nextHue = (360f - deg) % 360f
                            liveCallback(nextHue, liveSat, liveBri)
                        } else {
                            val diamondHalfDiag = innerR * 0.86f
                            val sideHalf = diamondHalfDiag / sqrt(2f)
                            val ux = (dx + dy) / sqrt(2f)
                            val uy = (-dx + dy) / sqrt(2f)
                            val ns = ((ux / sideHalf) + 1f) * 0.5f
                            val nv = (1f - (uy / sideHalf)) * 0.5f
                            liveCallback(liveHue, ns.coerceIn(0f, 1f), nv.coerceIn(0f, 1f))
                        }
                    }

                    updateAt(down.position)
                    down.consume()

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                        if (change == null || !change.pressed) break
                        updateAt(change.position)
                        change.consume()
                    }
                    dragTarget = 0
                }
            }
    ) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val outerR = min(size.width, size.height) * 0.48f
        val innerR = outerR * 0.72f
        val ringMidR = (outerR + innerR) * 0.5f
        val ringStroke = (outerR - innerR).coerceAtLeast(4f)

        // 1. Hue Ring (clockwise Red -> Magenta -> Blue -> Cyan -> Green -> Yellow -> Red)
        drawCircle(
            brush = Brush.sweepGradient(
                colors = listOf(
                    Color(0xFFFF0000),
                    Color(0xFFFF00FF),
                    Color(0xFF0000FF),
                    Color(0xFF00FFFF),
                    Color(0xFF00FF00),
                    Color(0xFFFFFF00),
                    Color(0xFFFF0000)
                ),
                center = Offset(cx, cy)
            ),
            radius = ringMidR,
            center = Offset(cx, cy),
            style = Stroke(width = ringStroke)
        )

        // 2. Rotated 45° SV Diamond inside ring
        val diamondHalfDiag = innerR * 0.86f
        val sideHalf = diamondHalfDiag / sqrt(2f)
        val pureHueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))

        rotate(degrees = 45f, pivot = Offset(cx, cy)) {
            val topLeft = Offset(cx - sideHalf, cy - sideHalf)
            val squareSize = Size(sideHalf * 2f, sideHalf * 2f)
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.White, pureHueColor),
                    startX = topLeft.x,
                    endX = topLeft.x + squareSize.width
                ),
                topLeft = topLeft,
                size = squareSize
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black),
                    startY = topLeft.y,
                    endY = topLeft.y + squareSize.height
                ),
                topLeft = topLeft,
                size = squareSize
            )
        }

        // 3. Hue ring selector handle
        val hueRad = Math.toRadians(((360f - hue) % 360f).toDouble())
        val hx = cx + ringMidR * cos(hueRad).toFloat()
        val hy = cy + ringMidR * sin(hueRad).toFloat()
        drawCircle(
            color = Color.White,
            radius = (ringStroke * 0.42f).coerceIn(6f, 12f),
            center = Offset(hx, hy),
            style = Stroke(width = 2.5.dp.toPx())
        )

        // 4. Diamond SV selector handle
        val sx = (sat * 2f - 1f) * sideHalf
        val sy = (1f - bri * 2f) * sideHalf
        val cos45 = 0.70710677f
        val dx = cx + (sx - sy) * cos45
        val dy = cy + (sx + sy) * cos45
        drawCircle(
            color = Color.Black.copy(alpha = 0.45f),
            radius = 8.dp.toPx(),
            center = Offset(dx, dy),
            style = Stroke(width = 3.dp.toPx())
        )
        drawCircle(
            color = Color.White,
            radius = 7.dp.toPx(),
            center = Offset(dx, dy),
            style = Stroke(width = 2.dp.toPx())
        )
    }
}

@Composable
private fun DrawPrecisionSliderRow(
    label: String?,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    trackBrush: Brush,
    isCheckerboard: Boolean,
    isProgressFill: Boolean = false,
    sliderTag: String,
    minusTag: String,
    plusTag: String,
    onValueChange: (Float) -> Unit
) {
    val liveValue by rememberUpdatedState(value)
    val liveCallback by rememberUpdatedState(onValueChange)
    val minV = valueRange.start
    val maxV = valueRange.endInclusive
    val span = (maxV - minV).coerceAtLeast(1e-4f)
    val fraction = ((value - minV) / span).coerceIn(0f, 1f)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (label != null) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.width(38.dp)
            )
        }

        // Minus button with full 48.dp touch target
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable {
                    liveCallback((liveValue - step).coerceIn(minV, maxV))
                }
                .testTag(minusTag),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0A0D14)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Decrease",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Custom interactive track + thumb
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .pointerInput(minV, maxV) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        fun emitAt(x: Float) {
                            val f = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            liveCallback(minV + f * span)
                        }
                        emitAt(down.position.x)
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val active = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                            if (active == null || !active.pressed) break
                            emitAt(active.position.x)
                            active.consume()
                        }
                    }
                }
                .testTag(sliderTag),
            contentAlignment = Alignment.CenterStart
        ) {
            // Track
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF94A3B8).copy(alpha = 0.45f))
            ) {
                if (isCheckerboard) {
                    CheckerboardBackdrop(modifier = Modifier.fillMaxSize(), cellDp = 4.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(trackBrush)
                    )
                } else if (isProgressFill) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(trackBrush)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(trackBrush)
                    )
                }
            }

            // Thumb
            val thumbSizeDp = 22.dp
            val maxOffsetDp = (maxWidth - thumbSizeDp).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .offset(x = maxOffsetDp * fraction)
                    .size(thumbSizeDp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(1.5.dp, Color(0xFF1A2236), CircleShape)
            )
        }

        // Plus button with full 48.dp touch target
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable {
                    liveCallback((liveValue + step).coerceIn(minV, maxV))
                }
                .testTag(plusTag),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0A0D14)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Increase",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun CheckerboardBackdrop(
    modifier: Modifier = Modifier,
    cellDp: androidx.compose.ui.unit.Dp = 6.dp
) {
    Canvas(modifier = modifier) {
        val cellPx = cellDp.toPx().coerceAtLeast(3f)
        val cols = (size.width / cellPx).toInt() + 1
        val rows = (size.height / cellPx).toInt() + 1
        val light = Color(0xFFF3F4F6)
        val dark = Color(0xFFCBD5E1)
        for (r in 0..rows) {
            for (c in 0..cols) {
                val color = if ((r + c) % 2 == 0) light else dark
                drawRect(
                    color = color,
                    topLeft = Offset(c * cellPx, r * cellPx),
                    size = Size(cellPx + 0.5f, cellPx + 0.5f)
                )
            }
        }
    }
}

@Composable
private fun EraserGlyph(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = (w * 0.085f).coerceAtLeast(1.8f)

        // Draw crisp diagonal eraser icon matching screenshot 2
        val body = Path().apply {
            moveTo(w * 0.20f, h * 0.62f)
            lineTo(w * 0.58f, h * 0.24f)
            lineTo(w * 0.80f, h * 0.46f)
            lineTo(w * 0.42f, h * 0.84f)
            close()
        }
        drawPath(path = body, color = tint)
        drawLine(
            color = Color(0xFF141824).copy(alpha = 0.45f),
            start = Offset(w * 0.36f, h * 0.46f),
            end = Offset(w * 0.58f, h * 0.68f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.22f, h * 0.86f),
            end = Offset(w * 0.78f, h * 0.86f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}
