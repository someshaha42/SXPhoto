package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.BackgroundConfig
import com.example.model.BackgroundMode
import com.example.ui.theme.CheckerDark1
import com.example.ui.theme.CheckerDark2
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.studioFilterChipColors
import com.example.ui.theme.studioOutlinedButtonColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class ElementsSubTab(val label: String) {
    STICKERS("Stickers"),
    IMPORT("Import"),
    SHAPES("Shapes"),
    DRAW("Draw")
}

private enum class PixelShapeKind(val label: String) {
    SQUARE("Square"),
    ROUNDED("Rounded"),
    CIRCLE("Circle"),
    TRIANGLE("Triangle"),
    STAR("Star"),
    HEXAGON("Hexagon"),
    HEART("Heart"),
    ARROW("Arrow")
}

data class FreehandStroke(
    val pointsNorm: List<Offset>,
    val colorArgb: Long,
    val widthNorm: Float,
    val isEraser: Boolean = false
)

private val STICKER_CATEGORIES: List<Pair<String, List<String>>> = listOf(
    "Popular" to listOf("🔥", "✨", "⭐", "💥", "💯", "👑", "🚀", "💎", "🎯", "⚡", "🎉", "🏆"),
    "Smileys" to listOf("😀", "😎", "🤩", "😍", "🥳", "😂", "🤯", "🥺", "😇", "😈", "🫡", "🫶"),
    "Hearts & FX" to listOf("❤️", "🩷", "🩵", "💜", "🖤", "🤍", "💫", "🌟", "🌈", "☀️", "🌙", "🦋"),
    "Badges" to listOf("📌", "✅", "❌", "⚠️", "🔔", "📣", "🎬", "📸", "🎵", "💡", "➡️", "⬆️")
)

private val BG_GRADIENT_PRESETS: List<Pair<Long, Long>> = listOf(
    0xFF0F172AL to 0xFF2563EBL,
    0xFF311042L to 0xFFEC4899L,
    0xFF064E3BL to 0xFF10B981L,
    0xFF7C2D12L to 0xFFF59E0BL,
    0xFF1E1B4BL to 0xFF7C3AEDL,
    0xFF0F172AL to 0xFF0EA5E9L,
    0xFF881337L to 0xFFF43F5EL,
    0xFF111827L to 0xFF4B5563L
)

@Composable
fun PixelLabElementsPanel(
    isDrawingMode: Boolean,
    drawBrushColorArgb: Long,
    drawBrushSizePx: Float,
    drawIsEraser: Boolean,
    canUndoStroke: Boolean,
    onSetDrawingMode: (Boolean) -> Unit,
    onSetDrawColor: (Long) -> Unit,
    onSetDrawSize: (Float) -> Unit,
    onSetDrawEraser: (Boolean) -> Unit,
    onUndoStroke: () -> Unit,
    onClearStrokes: () -> Unit,
    onDoneDrawing: () -> Unit,
    onCancelDrawing: () -> Unit,
    onPickPhotosDirect: () -> Unit,
    onAddSticker: (String) -> Unit,
    onAddShapeBitmap: (name: String, bitmap: Bitmap) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeSubTab by remember { mutableStateOf(ElementsSubTab.STICKERS) }
    var stickerCategoryIdx by remember { mutableIntStateOf(0) }

    var selectedShape by remember { mutableStateOf(PixelShapeKind.ROUNDED) }
    var shapeFillColorArgb by remember { mutableLongStateOf(0xFFFFFFFFL) }
    var shapeStrokeColorArgb by remember { mutableLongStateOf(0xFF000000L) }
    var shapeStrokeWidth by remember { mutableFloatStateOf(0f) }
    var showShapeFillPalette by remember { mutableStateOf(false) }
    var showDrawPalette by remember { mutableStateOf(false) }

    val resolvedTab = if (isDrawingMode) ElementsSubTab.DRAW else activeSubTab

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Sub-tabs matching PixelLab Tab 3 (Hexagon): Stickers | Import | Shapes | Draw
        val styleColors = StudioStyleTheme.colors
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ElementsSubTab.entries.forEach { tab ->
                val selected = resolvedTab == tab
                val icon = when (tab) {
                    ElementsSubTab.STICKERS -> Icons.Rounded.EmojiEmotions
                    ElementsSubTab.IMPORT -> Icons.Rounded.PhotoLibrary
                    ElementsSubTab.SHAPES -> Icons.Rounded.Category
                    ElementsSubTab.DRAW -> Icons.Rounded.Brush
                }
                val tint = styleColors.ink
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .neumorphicRaised(
                            cornerRadius = 12.dp,
                            surfaceOverride = if (selected) {
                                styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.22f else 0.14f)
                            } else {
                                styleColors.neuSurface
                            },
                            selectedBorderColor = if (selected) {
                                styleColors.minimalistPrimary.copy(alpha = 0.72f)
                            } else {
                                styleColors.glassBorderSubtle
                            },
                            borderWidth = 1.dp
                        )
                        .clickable {
                            activeSubTab = tab
                            onSetDrawingMode(tab == ElementsSubTab.DRAW)
                        }
                        .minimumInteractiveComponentSize()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        .testTag("elements_tab_${tab.name.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(icon, contentDescription = tab.label, tint = tint, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = tint,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        when (resolvedTab) {
            ElementsSubTab.STICKERS -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    STICKER_CATEGORIES.forEachIndexed { idx, (catName, _) ->
                        FilterChip(
                            selected = stickerCategoryIdx == idx,
                            onClick = { stickerCategoryIdx = idx },
                            colors = studioFilterChipColors(),
                            label = { Text(catName, fontSize = 12.sp) },
                            modifier = Modifier.testTag("sticker_cat_$idx")
                        )
                    }
                }
                val items = STICKER_CATEGORIES.getOrElse(stickerCategoryIdx) { STICKER_CATEGORIES.first() }.second
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEachIndexed { idx, emoji ->
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .neumorphicRaised(cornerRadius = 14.dp)
                                .clickable { onAddSticker(emoji) }
                                .testTag("elements_sticker_$idx"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = emoji, fontSize = 24.sp)
                        }
                    }
                }
            }

            ElementsSubTab.IMPORT -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(shape = RoundedCornerShape(16.dp), elevated = true)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Import Photo / PNG",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Pick an image from your gallery to add as a layer",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onPickPhotosDirect,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("elements_import_button")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import", fontWeight = FontWeight.Bold)
                    }
                }
            }

            ElementsSubTab.SHAPES -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PixelShapeKind.entries.forEach { shape ->
                        FilterChip(
                            selected = selectedShape == shape,
                            onClick = { selectedShape = shape },
                            colors = studioFilterChipColors(),
                            label = { Text(shape.label, fontSize = 12.sp) },
                            modifier = Modifier.testTag("shape_kind_${shape.name.lowercase()}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Fill", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.sweepGradient(
                                    listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                                )
                            )
                            .border(1.5.dp, Color.White, CircleShape)
                            .clickable { showShapeFillPalette = true }
                            .testTag("shape_fill_palette_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Palette, contentDescription = "Shape Fill Color", tint = Color.White, modifier = Modifier.size(15.dp))
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LAYER_COLORS.forEachIndexed { idx, argb ->
                            val sel = shapeFillColorArgb == argb
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb.toInt()))
                                    .border(
                                        width = if (sel) 2.5.dp else 1.dp,
                                        color = if (sel) StudioAzure else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape
                                    )
                                    .clickable { shapeFillColorArgb = argb }
                                    .testTag("shape_fill_color_$idx")
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Stroke ${shapeStrokeWidth.roundToInt()}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    InfiniteSlider(
                        value = shapeStrokeWidth,
                        onValueChange = { shapeStrokeWidth = it },
                        label = "Stroke",
                        minValue = 0f,
                        maxValue = 36f,
                        sensitivityPerFullSwipe = 36f,
                        horizontalInset = 6.dp,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("shape_stroke_slider")
                    )
                    Button(
                        onClick = {
                            val bmp = renderShapeBitmap(
                                kind = selectedShape,
                                fillArgb = shapeFillColorArgb,
                                strokeArgb = shapeStrokeColorArgb,
                                strokeWidthPx = shapeStrokeWidth * 2.5f
                            )
                            onAddShapeBitmap(selectedShape.label, bmp)
                        },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("elements_add_shape_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Shape", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            ElementsSubTab.DRAW -> {
                Text(
                    text = "Draw freely on the canvas above, then tap Done.",
                    style = MaterialTheme.typography.labelSmall,
                    color = styleColors.ink
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.sweepGradient(
                                    listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                                )
                            )
                            .border(1.5.dp, Color.White, CircleShape)
                            .clickable { showDrawPalette = true }
                            .testTag("draw_color_palette_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Palette, contentDescription = "Brush Color", tint = Color.White, modifier = Modifier.size(15.dp))
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LAYER_COLORS.forEachIndexed { idx, argb ->
                            val sel = !drawIsEraser && drawBrushColorArgb == argb
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb.toInt()))
                                    .border(
                                        width = if (sel) 2.5.dp else 1.dp,
                                        color = if (sel) StudioAzure else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        onSetDrawEraser(false)
                                        onSetDrawColor(argb)
                                    }
                                    .testTag("draw_color_$idx")
                            )
                        }
                    }
                    FilterChip(
                        selected = drawIsEraser,
                        onClick = { onSetDrawEraser(!drawIsEraser) },
                        colors = studioFilterChipColors(),
                        label = { Text("Eraser", fontSize = 12.sp) },
                        modifier = Modifier.testTag("draw_eraser_chip")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Size ${drawBrushSizePx.roundToInt()}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    InfiniteSlider(
                        value = drawBrushSizePx,
                        onValueChange = onSetDrawSize,
                        label = "Size",
                        minValue = 4f,
                        maxValue = 64f,
                        sensitivityPerFullSwipe = 60f,
                        horizontalInset = 6.dp,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("draw_size_slider")
                    )
                    IconButton(
                        onClick = onUndoStroke,
                        enabled = canUndoStroke,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("draw_undo_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo Stroke")
                    }
                    IconButton(
                        onClick = onClearStrokes,
                        enabled = canUndoStroke,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("draw_clear_button")
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear Drawing")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancelDrawing,
                        shape = RoundedCornerShape(999.dp),
                        colors = studioOutlinedButtonColors(),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("draw_cancel_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cancel")
                    }
                    Button(
                        onClick = onDoneDrawing,
                        enabled = canUndoStroke,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("draw_done_button")
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showShapeFillPalette) {
        ColorPalettePickerDialog(
            initialArgb = shapeFillColorArgb,
            onColorSelected = { argb ->
                shapeFillColorArgb = argb
                showShapeFillPalette = false
            },
            onDismiss = { showShapeFillPalette = false }
        )
    }

    if (showDrawPalette) {
        ColorPalettePickerDialog(
            initialArgb = drawBrushColorArgb,
            onColorSelected = { argb ->
                onSetDrawEraser(false)
                onSetDrawColor(argb)
                showDrawPalette = false
            },
            onDismiss = { showDrawPalette = false }
        )
    }
}

@Composable
fun FreehandDrawOverlay(
    strokes: List<FreehandStroke>,
    brushColorArgb: Long,
    brushSizePx: Float,
    isEraser: Boolean,
    onAddStroke: (FreehandStroke) -> Unit,
    modifier: Modifier = Modifier
) {
    var activePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .pointerInput(brushColorArgb, brushSizePx, isEraser) {
                detectDragGestures(
                    onDragStart = { start ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        activePoints = listOf(
                            Offset((start.x / w).coerceIn(0f, 1f), (start.y / h).coerceIn(0f, 1f))
                        )
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        activePoints = activePoints + Offset(
                            (change.position.x / w).coerceIn(0f, 1f),
                            (change.position.y / h).coerceIn(0f, 1f)
                        )
                    },
                    onDragEnd = {
                        if (activePoints.isNotEmpty()) {
                            onAddStroke(
                                FreehandStroke(
                                    pointsNorm = activePoints,
                                    colorArgb = brushColorArgb,
                                    widthNorm = brushSizePx / 500f,
                                    isEraser = isEraser
                                )
                            )
                        }
                        activePoints = emptyList()
                    },
                    onDragCancel = { activePoints = emptyList() }
                )
            }
            .testTag("freehand_draw_overlay")
    ) {
        val w = size.width
        val h = size.height
        val minDim = min(w, h).coerceAtLeast(1f)

        fun drawStroke(stroke: FreehandStroke) {
            if (stroke.pointsNorm.isEmpty()) return
            val path = Path().apply {
                val first = stroke.pointsNorm.first()
                moveTo(first.x * w, first.y * h)
                for (i in 1 until stroke.pointsNorm.size) {
                    val p = stroke.pointsNorm[i]
                    lineTo(p.x * w, p.y * h)
                }
            }
            val strokePx = (stroke.widthNorm * minDim).coerceAtLeast(2f)
            if (stroke.pointsNorm.size == 1) {
                val pt = stroke.pointsNorm.first()
                drawCircle(
                    color = if (stroke.isEraser) Color.Transparent else Color(stroke.colorArgb.toInt()),
                    radius = strokePx * 0.5f,
                    center = Offset(pt.x * w, pt.y * h),
                    blendMode = if (stroke.isEraser) androidx.compose.ui.graphics.BlendMode.Clear else androidx.compose.ui.graphics.BlendMode.SrcOver
                )
            } else {
                drawPath(
                    path = path,
                    color = if (stroke.isEraser) Color.Transparent else Color(stroke.colorArgb.toInt()),
                    style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    blendMode = if (stroke.isEraser) androidx.compose.ui.graphics.BlendMode.Clear else androidx.compose.ui.graphics.BlendMode.SrcOver
                )
            }
        }

        strokes.forEach { drawStroke(it) }
        if (activePoints.isNotEmpty()) {
            drawStroke(
                FreehandStroke(
                    pointsNorm = activePoints,
                    colorArgb = brushColorArgb,
                    widthNorm = brushSizePx / 500f,
                    isEraser = isEraser
                )
            )
        }
    }
}

fun renderDrawingBitmap(
    strokes: List<FreehandStroke>,
    widthPx: Int,
    heightPx: Int
): Bitmap {
    val w = widthPx.coerceIn(256, 2048)
    val h = heightPx.coerceIn(256, 2048)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
    val minDim = min(w, h).toFloat()

    for (stroke in strokes) {
        if (stroke.pointsNorm.isEmpty()) continue
        val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            style = AndroidPaint.Style.STROKE
            strokeCap = AndroidPaint.Cap.ROUND
            strokeJoin = AndroidPaint.Join.ROUND
            strokeWidth = (stroke.widthNorm * minDim).coerceAtLeast(3f)
            if (stroke.isEraser) {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                color = android.graphics.Color.TRANSPARENT
            } else {
                color = stroke.colorArgb.toInt()
            }
        }
        if (stroke.pointsNorm.size == 1) {
            paint.style = AndroidPaint.Style.FILL
            val pt = stroke.pointsNorm.first()
            canvas.drawCircle(pt.x * w, pt.y * h, paint.strokeWidth * 0.5f, paint)
        } else {
            val path = AndroidPath().apply {
                val first = stroke.pointsNorm.first()
                moveTo(first.x * w, first.y * h)
                for (i in 1 until stroke.pointsNorm.size) {
                    val pt = stroke.pointsNorm[i]
                    lineTo(pt.x * w, pt.y * h)
                }
            }
            canvas.drawPath(path, paint)
        }
    }
    return bmp
}

private fun renderShapeBitmap(
    kind: PixelShapeKind,
    fillArgb: Long,
    strokeArgb: Long,
    strokeWidthPx: Float
): Bitmap {
    val size = 800
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    canvas.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

    val pad = (strokeWidthPx * 0.6f + 24f).coerceAtLeast(24f)
    val left = pad
    val top = pad
    val right = size - pad
    val bottom = size - pad
    val cx = size * 0.5f
    val cy = size * 0.5f
    val rx = (right - left) * 0.5f
    val ry = (bottom - top) * 0.5f

    val path = AndroidPath()
    when (kind) {
        PixelShapeKind.SQUARE -> path.addRect(RectF(left, top, right, bottom), AndroidPath.Direction.CW)
        PixelShapeKind.ROUNDED -> path.addRoundRect(RectF(left, top, right, bottom), 110f, 110f, AndroidPath.Direction.CW)
        PixelShapeKind.CIRCLE -> path.addOval(RectF(left, top, right, bottom), AndroidPath.Direction.CW)
        PixelShapeKind.TRIANGLE -> {
            path.moveTo(cx, top)
            path.lineTo(right, bottom)
            path.lineTo(left, bottom)
            path.close()
        }
        PixelShapeKind.HEXAGON -> {
            for (i in 0 until 6) {
                val angle = Math.toRadians((60.0 * i) - 30.0)
                val px = cx + rx * cos(angle).toFloat()
                val py = cy + ry * sin(angle).toFloat()
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
        }
        PixelShapeKind.STAR -> {
            val innerR = rx * 0.42f
            for (i in 0 until 10) {
                val angle = Math.toRadians((36.0 * i) - 90.0)
                val r = if (i % 2 == 0) rx else innerR
                val px = cx + r * cos(angle).toFloat()
                val py = cy + r * sin(angle).toFloat()
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
        }
        PixelShapeKind.HEART -> {
            val w = right - left
            val h = bottom - top
            path.moveTo(cx, bottom - h * 0.08f)
            path.cubicTo(left - w * 0.05f, top + h * 0.58f, left + w * 0.02f, top + h * 0.05f, cx, top + h * 0.30f)
            path.cubicTo(right - w * 0.02f, top + h * 0.05f, right + w * 0.05f, top + h * 0.58f, cx, bottom - h * 0.08f)
            path.close()
        }
        PixelShapeKind.ARROW -> {
            val w = right - left
            val h = bottom - top
            path.moveTo(left, top + h * 0.32f)
            path.lineTo(left + w * 0.56f, top + h * 0.32f)
            path.lineTo(left + w * 0.56f, top + h * 0.10f)
            path.lineTo(right, cy)
            path.lineTo(left + w * 0.56f, bottom - h * 0.10f)
            path.lineTo(left + w * 0.56f, top + h * 0.68f)
            path.lineTo(left, top + h * 0.68f)
            path.close()
        }
    }

    val fillPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.FILL
        color = fillArgb.toInt()
    }
    canvas.drawPath(path, fillPaint)

    if (strokeWidthPx > 0.5f) {
        val strokePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            style = AndroidPaint.Style.STROKE
            strokeWidth = strokeWidthPx
            strokeJoin = AndroidPaint.Join.ROUND
            color = strokeArgb.toInt()
        }
        canvas.drawPath(path, strokePaint)
    }
    return bmp
}

@Composable
fun PixelLabBackgroundPanel(
    background: BackgroundConfig,
    onUpdateBackground: ((BackgroundConfig) -> BackgroundConfig) -> Unit,
    onUpdateBackgroundTransient: ((BackgroundConfig) -> BackgroundConfig) -> Unit,
    onEndTransaction: () -> Unit,
    onLaunchEyedropper: () -> Unit,
    onPickBackgroundImage: () -> Unit,
    onClearBackgroundImage: () -> Unit,
    onOpenCanvasSize: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSolidPalette by remember { mutableStateOf(false) }
    var editingGradientStart by remember { mutableStateOf<Boolean?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Sub-tabs matching PixelLab Tab 4 (Twin Squares): Transparent | Color | Gradient | Image | Image Size
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackgroundMode.entries.forEach { mode ->
                val icon = when (mode) {
                    BackgroundMode.TRANSPARENT -> Icons.Rounded.AutoAwesome
                    BackgroundMode.COLOR -> Icons.Rounded.Palette
                    BackgroundMode.GRADIENT -> Icons.Rounded.Gradient
                    BackgroundMode.IMAGE -> Icons.Rounded.Image
                }
                FilterChip(
                    selected = background.mode == mode,
                    onClick = {
                        if (mode == BackgroundMode.IMAGE && background.imageUriString.isNullOrBlank()) {
                            onPickBackgroundImage()
                        } else {
                            onUpdateBackground { it.copy(mode = mode) }
                        }
                    },
                    colors = studioFilterChipColors(),
                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(mode.label, fontWeight = FontWeight.SemiBold) },
                    modifier = Modifier.testTag("bg_tab_${mode.name.lowercase()}")
                )
            }

            OutlinedButton(
                onClick = onOpenCanvasSize,
                colors = studioOutlinedButtonColors(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("bg_open_canvas_size")
            ) {
                Icon(Icons.Rounded.AspectRatio, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Image Size", fontSize = 12.sp)
            }
        }

        when (background.mode) {
            BackgroundMode.TRANSPARENT -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(shape = RoundedCornerShape(14.dp), elevated = true)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Grid Opacity", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "${(background.checkerboardOpacity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    InfiniteSlider(
                        value = background.checkerboardOpacity,
                        onValueChange = { op ->
                            onUpdateBackgroundTransient { it.copy(mode = BackgroundMode.TRANSPARENT, checkerboardOpacity = op) }
                        },
                        onValueChangeFinished = onEndTransaction,
                        label = "Grid Opacity",
                        minValue = 0.1f,
                        maxValue = 1f,
                        sensitivityPerFullSwipe = 0.9f,
                        modifier = Modifier.testTag("bg_grid_opacity_slider")
                    )
                }
            }

            BackgroundMode.COLOR -> {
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
                            .border(1.5.dp, StudioStyleTheme.colors.ink.copy(alpha = 0.45f), CircleShape)
                            .clickable(onClick = onLaunchEyedropper)
                            .testTag("bg_color_eyedropper"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Colorize, contentDescription = "Pick Background Color", tint = StudioStyleTheme.colors.ink, modifier = Modifier.size(16.dp))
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
                            .clickable { showSolidPalette = true }
                            .testTag("bg_color_palette"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Palette, contentDescription = "Background Color Palette", tint = Color.White, modifier = Modifier.size(15.dp))
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val quickBgColors = remember {
                            listOf(
                                0xFF1E293BL, 0xFF000000L, 0xFFFFFFFFL, 0xFFEF4444L,
                                0xFFF59E0BL, 0xFF10B981L, 0xFF2D8CFFL, 0xFF9333EAL, 0xFFEC4899L
                            )
                        }
                        quickBgColors.forEachIndexed { idx, argb ->
                            val sel = background.solidColorArgb == argb
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb.toInt()))
                                    .border(
                                        width = if (sel) 2.5.dp else 1.dp,
                                        color = if (sel) StudioAzure else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        onUpdateBackground { it.copy(mode = BackgroundMode.COLOR, solidColorArgb = argb) }
                                    }
                                    .testTag("bg_color_swatch_$idx")
                            )
                        }
                    }
                }
            }

            BackgroundMode.GRADIENT -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BG_GRADIENT_PRESETS.forEachIndexed { idx, (startArgb, endArgb) ->
                        val sel = background.gradientStartArgb == startArgb && background.gradientEndArgb == endArgb
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(startArgb.toInt()), Color(endArgb.toInt()))
                                    )
                                )
                                .border(
                                    width = if (sel) 2.5.dp else 1.dp,
                                    color = if (sel) StudioAzure else MaterialTheme.colorScheme.outline,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    onUpdateBackground {
                                        it.copy(
                                            mode = BackgroundMode.GRADIENT,
                                            gradientStartArgb = startArgb,
                                            gradientEndArgb = endArgb
                                        )
                                    }
                                }
                                .testTag("bg_gradient_preset_$idx")
                        )
                    }

                    OutlinedButton(
                        onClick = { editingGradientStart = true },
                        colors = studioOutlinedButtonColors(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Start", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = { editingGradientStart = false },
                        colors = studioOutlinedButtonColors(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("End", fontSize = 11.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Angle ${background.gradientAngleDeg.roundToInt()}°",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    InfiniteSlider(
                        value = background.gradientAngleDeg,
                        onValueChange = { deg ->
                            onUpdateBackgroundTransient { it.copy(mode = BackgroundMode.GRADIENT, gradientAngleDeg = deg) }
                        },
                        onValueChangeFinished = onEndTransaction,
                        label = "Angle",
                        wrapPeriod = 360f,
                        sensitivityPerFullSwipe = 180f,
                        horizontalInset = 6.dp,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bg_gradient_angle_slider")
                    )
                }
            }

            BackgroundMode.IMAGE -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(shape = RoundedCornerShape(14.dp), elevated = true)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onPickBackgroundImage,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("bg_pick_image_button")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (background.imageUriString != null) "Replace Photo" else "From Gallery", fontWeight = FontWeight.Bold)
                    }
                    if (background.imageUriString != null) {
                        OutlinedButton(
                            onClick = onClearBackgroundImage,
                            shape = RoundedCornerShape(999.dp),
                            colors = studioOutlinedButtonColors(),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("bg_clear_image_button")
                        ) {
                            Icon(Icons.Rounded.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear")
                        }
                    }
                }
            }
        }
    }

    if (showSolidPalette) {
        ColorPalettePickerDialog(
            initialArgb = background.solidColorArgb,
            onColorSelected = { argb ->
                onUpdateBackground { it.copy(mode = BackgroundMode.COLOR, solidColorArgb = argb) }
                showSolidPalette = false
            },
            onDismiss = { showSolidPalette = false }
        )
    }

    val gradEditStart = editingGradientStart
    if (gradEditStart != null) {
        ColorPalettePickerDialog(
            initialArgb = if (gradEditStart) background.gradientStartArgb else background.gradientEndArgb,
            onColorSelected = { argb ->
                onUpdateBackground {
                    if (gradEditStart) it.copy(mode = BackgroundMode.GRADIENT, gradientStartArgb = argb)
                    else it.copy(mode = BackgroundMode.GRADIENT, gradientEndArgb = argb)
                }
                editingGradientStart = null
            },
            onDismiss = { editingGradientStart = null }
        )
    }
}
