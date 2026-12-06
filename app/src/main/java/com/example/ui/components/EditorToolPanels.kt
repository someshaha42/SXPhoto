package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FlipToBack
import androidx.compose.material.icons.rounded.FlipToFront
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.example.data.HslColorProcessor
import com.example.data.MediaStorageManager
import com.example.data.ProjectEntity
import com.example.fonts.FontClassification
import com.example.fonts.FontMetadata
import com.example.fonts.FontRenderEngine
import com.example.model.CanvasDimensions
import com.example.model.EditorLayer
import com.example.model.HslTargetAdjustment
import com.example.model.EmojiSourceMode
import com.example.model.ExportCropMode
import com.example.model.ExportImageFormat
import com.example.model.ExportResolutionPreset
import com.example.model.GroupLayer
import com.example.model.ImageAdjustments
import com.example.model.ImageLayer
import com.example.model.TextLayer
import com.example.model.flipH
import com.example.model.flipV
import com.example.ui.CanvasAlignAction
import com.example.ui.ExportFeedbackState
import com.example.ui.ExportPreviewState
import com.example.ui.ToolDrawerTab
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioPurple
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import com.example.ui.theme.studioFilterChipColors
import com.example.ui.theme.studioOutlinedButtonColors
import com.example.ui.theme.studioTextButtonColors
import com.example.ui.theme.studioTonalButtonColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal val LAYER_COLORS = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFFFF4D4F, 0xFFFFB020,
    0xFF22C55E, 0xFF2D8CFF, 0xFF00D4B4, 0xFF9333EA
)

@Composable
private fun LayerMiniThumbnail(
    layer: EditorLayer,
    imageBitmaps: Map<String, Bitmap>
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (layer) {
            is GroupLayer -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderCopy,
                        contentDescription = layer.name,
                        tint = StudioStyleTheme.colors.ink,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${layer.children.size}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                        fontWeight = FontWeight.Bold,
                        color = StudioStyleTheme.colors.ink,
                        maxLines = 1
                    )
                }
            }
            is ImageLayer -> {
                val bmp = imageBitmaps[layer.uriString]
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = layer.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(2.dp)
                    )
                } else {
                    Text("Img", style = MaterialTheme.typography.labelSmall)
                }
            }
            is TextLayer -> {
                Text(
                    text = layer.text.ifBlank { "T" },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 12.sp),
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(3.dp)
                )
            }
        }

        if (!layer.visible) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(2.dp)
            ) {
                Icon(Icons.Rounded.VisibilityOff, contentDescription = "Hidden", tint = Color.White, modifier = Modifier.size(10.dp))
            }
        }
        if (layer.locked) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(2.dp)
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = "Locked", tint = StudioAmber, modifier = Modifier.size(10.dp))
            }
        }
    }
}

/**
 * Right-Half Side Layers Drawer opened from the top "Layers" button:
 * - Each layer row defaults to Hide & Lock controls and drag-to-reorder up/down.
 * - Tapping a layer opens a floating options menu (Duplicate, Flip Horizontal, Flip Vertical, Delete).
 * - A floating bottom Merge tool enters checkbox multi-select mode with a confirm (✓) button to group layers.
 */
@Composable
fun LayersSideDrawer(
    layers: List<EditorLayer>,
    selectedLayerId: String?,
    selectionOrder: List<String>,
    isMultiSelectMode: Boolean,
    imageBitmaps: Map<String, Bitmap>,
    onSelectLayer: (String) -> Unit,
    onHoldSelectMulti: (String) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onToggleLock: (String) -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onFlipHorizontal: (String) -> Unit,
    onFlipVertical: (String) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onMoveLayerOrder: (String, Int) -> Unit,
    onGroupSelected: () -> Unit,
    onMergeLayersToGroup: (Set<String>) -> Unit,
    onToggleGroupExpanded: (String) -> Unit,
    onUngroupLayer: (String) -> Unit,
    onClose: () -> Unit,
    activeToolDrawer: ToolDrawerTab = ToolDrawerTab.NONE,
    isEditingFillMedia: Boolean = false,
    onSelectLayerTexture: (String) -> Unit = {},
    onToggleLayerTextureVisibility: (String) -> Unit = {},
    onClearLayerTexture: (String) -> Unit = {},
    isDrawerOpen: Boolean = true,
    canvasTopInRootPx: Float = 0f,
    canvasBottomInRootPx: Float = Float.MAX_VALUE,
    modifier: Modifier = Modifier
) {
    val displayLayers = remember(layers) { layers.reversed() }

    var popupLayerId by remember { mutableStateOf<String?>(null) }
    var isMergeCheckMode by remember { mutableStateOf(false) }
    var mergeCheckedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(isDrawerOpen) {
        if (!isDrawerOpen) {
            popupLayerId = null
        }
    }

    LaunchedEffect(layers) {
        val topIds = layers.map { it.id }.toSet()
        mergeCheckedIds = mergeCheckedIds.filter { it in topIds }.toSet()
        if (popupLayerId != null && !layers.any { it.id == popupLayerId || (it is GroupLayer && it.children.any { c -> c.id == popupLayerId }) }) {
            popupLayerId = null
        }
    }

    var drawerDragX by remember { mutableFloatStateOf(0f) }
    val drawerDismissPx = with(LocalDensity.current) { 48.dp.toPx() }

    val drawerShape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
    Surface(
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        shape = drawerShape,
        modifier = modifier
            .fillMaxHeight()
            .fillMaxWidth(0.48f)
            .glassSurface(shape = drawerShape, strong = true)
            .pointerInput(Unit) { detectTapGestures { popupLayerId = null } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drawerDragX = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        drawerDragX += dragAmount
                        if (drawerDragX > drawerDismissPx) {
                            drawerDragX = 0f
                            popupLayerId = null
                            onClose()
                        }
                    }
                )
            }
            .testTag("layers_side_drawer")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Layers, contentDescription = null, tint = StudioStyleTheme.colors.ink, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Layers (${layers.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        popupLayerId = null
                        onClose()
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Layers", modifier = Modifier.size(16.dp))
                }
            }

            Text(
                text = if (isMergeCheckMode) {
                    "Select to merge (${mergeCheckedIds.size})"
                } else {
                    "Tap for options • Drag to reorder"
                },
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = StudioStyleTheme.colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (layers.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No Layers",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 72.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(displayLayers, key = { it.id }) { layer ->
                            val isChecked = layer.id in mergeCheckedIds
                            DrawerLayerRow(
                                layer = layer,
                                selectedLayerId = selectedLayerId,
                                selectionOrder = selectionOrder,
                                imageBitmaps = imageBitmaps,
                                isMergeCheckMode = isMergeCheckMode,
                                isMergeChecked = isChecked,
                                showActionPopup = !isMergeCheckMode && popupLayerId == layer.id,
                                onDismissActionPopup = {
                                    if (popupLayerId == layer.id) popupLayerId = null
                                },
                                onTapRow = {
                                    if (isMergeCheckMode) {
                                        mergeCheckedIds = if (layer.id in mergeCheckedIds) {
                                            mergeCheckedIds - layer.id
                                        } else {
                                            mergeCheckedIds + layer.id
                                        }
                                    } else {
                                        onSelectLayer(layer.id)
                                        popupLayerId = if (popupLayerId == layer.id) null else layer.id
                                    }
                                },
                                onToggleVisibility = onToggleVisibility,
                                onToggleLock = onToggleLock,
                                onDuplicateLayer = {
                                    popupLayerId = null
                                    onDuplicateLayer(layer.id)
                                },
                                onFlipHorizontal = {
                                    popupLayerId = null
                                    onFlipHorizontal(layer.id)
                                },
                                onFlipVertical = {
                                    popupLayerId = null
                                    onFlipVertical(layer.id)
                                },
                                onDeleteLayer = {
                                    popupLayerId = null
                                    onDeleteLayer(layer.id)
                                },
                                onMoveUp = { onMoveLayerOrder(layer.id, +1) },
                                onMoveDown = { onMoveLayerOrder(layer.id, -1) },
                                onToggleGroupExpand = if (layer is GroupLayer) {
                                    { onToggleGroupExpanded(layer.id) }
                                } else null,
                                onUngroup = if (layer is GroupLayer) {
                                    { onUngroupLayer(layer.id) }
                                } else null,
                                canvasTopInRootPx = canvasTopInRootPx,
                                canvasBottomInRootPx = canvasBottomInRootPx
                            )

                            val topTexUri = layer.fillStyle.fillMediaUri
                            if (!isMergeCheckMode && !topTexUri.isNullOrBlank()) {
                                DrawerTextureSubRow(
                                    layer = layer,
                                    textureUri = topTexUri,
                                    isTextureSelected = selectedLayerId == layer.id &&
                                        (isEditingFillMedia || activeToolDrawer == ToolDrawerTab.TEXTURE),
                                    isTextureEditing = selectedLayerId == layer.id && isEditingFillMedia,
                                    imageBitmaps = imageBitmaps,
                                    onSelectTexture = {
                                        popupLayerId = null
                                        onSelectLayerTexture(layer.id)
                                    },
                                    onToggleTextureVisibility = {
                                        onToggleLayerTextureVisibility(layer.id)
                                    },
                                    onClearTexture = {
                                        popupLayerId = null
                                        onClearLayerTexture(layer.id)
                                    },
                                    modifier = Modifier.padding(start = 10.dp, top = 3.dp)
                                )
                            }

                            if (!isMergeCheckMode && layer is GroupLayer && layer.isExpanded) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, top = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    layer.children.reversed().forEach { child ->
                                        DrawerLayerRow(
                                            layer = child,
                                            selectedLayerId = selectedLayerId,
                                            selectionOrder = selectionOrder,
                                            imageBitmaps = imageBitmaps,
                                            isMergeCheckMode = false,
                                            isMergeChecked = false,
                                            showActionPopup = popupLayerId == child.id,
                                            onDismissActionPopup = {
                                                if (popupLayerId == child.id) popupLayerId = null
                                            },
                                            onTapRow = {
                                                onSelectLayer(child.id)
                                                popupLayerId = if (popupLayerId == child.id) null else child.id
                                            },
                                            onToggleVisibility = onToggleVisibility,
                                            onToggleLock = onToggleLock,
                                            onDuplicateLayer = {
                                                popupLayerId = null
                                                onDuplicateLayer(child.id)
                                            },
                                            onFlipHorizontal = {
                                                popupLayerId = null
                                                onFlipHorizontal(child.id)
                                            },
                                            onFlipVertical = {
                                                popupLayerId = null
                                                onFlipVertical(child.id)
                                            },
                                            onDeleteLayer = {
                                                popupLayerId = null
                                                onDeleteLayer(child.id)
                                            },
                                            onMoveUp = { onMoveLayerOrder(child.id, +1) },
                                            onMoveDown = { onMoveLayerOrder(child.id, -1) },
                                            onToggleGroupExpand = null,
                                            onUngroup = null,
                                            canvasTopInRootPx = canvasTopInRootPx,
                                            canvasBottomInRootPx = canvasBottomInRootPx
                                        )
                                        val childTexUri = child.fillStyle.fillMediaUri
                                        if (!childTexUri.isNullOrBlank()) {
                                            DrawerTextureSubRow(
                                                layer = child,
                                                textureUri = childTexUri,
                                                isTextureSelected = selectedLayerId == child.id &&
                                                    (isEditingFillMedia || activeToolDrawer == ToolDrawerTab.TEXTURE),
                                                isTextureEditing = selectedLayerId == child.id && isEditingFillMedia,
                                                imageBitmaps = imageBitmaps,
                                                onSelectTexture = {
                                                    popupLayerId = null
                                                    onSelectLayerTexture(child.id)
                                                },
                                                onToggleTextureVisibility = {
                                                    onToggleLayerTextureVisibility(child.id)
                                                },
                                                onClearTexture = {
                                                    popupLayerId = null
                                                    onClearLayerTexture(child.id)
                                                },
                                                modifier = Modifier.padding(start = 10.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Floating bottom Merge Tool inside the Layers Drawer
                if (layers.isNotEmpty()) {
                    val drawerStyle = StudioStyleTheme.colors
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp, start = 10.dp, end = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isMergeCheckMode) {
                            Surface(
                                onClick = {
                                    popupLayerId = null
                                    mergeCheckedIds = emptySet()
                                    isMergeCheckMode = true
                                },
                                shape = CircleShape,
                                color = drawerStyle.neuSurface,
                                shadowElevation = 6.dp,
                                modifier = Modifier
                                    .size(46.dp)
                                    .testTag("drawer_merge_mode_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Checklist,
                                        contentDescription = "Select Layers to Merge",
                                        tint = drawerStyle.ink,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        } else {
                            // Cancel merge selection
                            Surface(
                                onClick = {
                                    isMergeCheckMode = false
                                    mergeCheckedIds = emptySet()
                                },
                                shape = CircleShape,
                                color = drawerStyle.neuSurface,
                                shadowElevation = 6.dp,
                                modifier = Modifier
                                    .size(42.dp)
                                    .testTag("drawer_merge_cancel_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Cancel Merge Selection",
                                        tint = drawerStyle.ink,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            // Merge icon button
                            Surface(
                                onClick = {
                                    onMergeLayersToGroup(mergeCheckedIds)
                                    if (mergeCheckedIds.size >= 2) {
                                        isMergeCheckMode = false
                                        mergeCheckedIds = emptySet()
                                    }
                                },
                                shape = CircleShape,
                                color = drawerStyle.neuSurface,
                                shadowElevation = 6.dp,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("drawer_merge_action_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.MergeType,
                                        contentDescription = "Merge Selected Layers",
                                        tint = drawerStyle.ink,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            // Tick confirm button
                            Surface(
                                onClick = {
                                    onMergeLayersToGroup(mergeCheckedIds)
                                    if (mergeCheckedIds.size >= 2) {
                                        isMergeCheckMode = false
                                        mergeCheckedIds = emptySet()
                                    }
                                },
                                shape = CircleShape,
                                color = if (mergeCheckedIds.size >= 2) Color(0xFF00A896) else drawerStyle.neuSurface,
                                shadowElevation = 6.dp,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("drawer_merge_confirm_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Confirm Merge to Group",
                                        tint = if (mergeCheckedIds.size >= 2) Color.White else drawerStyle.ink,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerLayerRow(
    layer: EditorLayer,
    selectedLayerId: String?,
    selectionOrder: List<String>,
    imageBitmaps: Map<String, Bitmap>,
    isMergeCheckMode: Boolean,
    isMergeChecked: Boolean,
    showActionPopup: Boolean,
    onDismissActionPopup: () -> Unit,
    onTapRow: () -> Unit,
    onToggleVisibility: (String) -> Unit,
    onToggleLock: (String) -> Unit,
    onDuplicateLayer: () -> Unit,
    onFlipHorizontal: () -> Unit,
    onFlipVertical: () -> Unit,
    onDeleteLayer: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleGroupExpand: (() -> Unit)?,
    onUngroup: (() -> Unit)?,
    canvasTopInRootPx: Float = 0f,
    canvasBottomInRootPx: Float = Float.MAX_VALUE
) {
    val density = LocalDensity.current
    val selIndex = selectionOrder.indexOf(layer.id)
    val isSelected = if (isMergeCheckMode) isMergeChecked else (layer.id == selectedLayerId || selIndex >= 0)
    val dragStepPx = with(density) { 28.dp.toPx() }
    var dragAccumY by remember(layer.id) { mutableFloatStateOf(0f) }
    var lastReorderTime by remember(layer.id) { mutableLongStateOf(0L) }
    var isReordering by remember(layer.id) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isReordering || showActionPopup) 5f else 0f)
    ) {
        val styleColors = StudioStyleTheme.colors
        val rowBg = when {
            isMergeCheckMode && isMergeChecked -> Color(0xFF00A896).copy(alpha = 0.20f)
            isSelected -> styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.22f else 0.14f)
            else -> styleColors.neuSurface
        }
        val rowSelectedBorder = when {
            isMergeCheckMode && isMergeChecked -> Color(0xFF00A896)
            isSelected -> styleColors.minimalistPrimary
            else -> null
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = (dragAccumY * 0.45f).coerceIn(-24f, 24f)
                    scaleX = if (isReordering) 1.02f else 1f
                    scaleY = if (isReordering) 1.02f else 1f
                }
                .neumorphicRaised(
                    cornerRadius = 12.dp,
                    surfaceOverride = rowBg,
                    selectedBorderColor = rowSelectedBorder,
                    borderWidth = if (isSelected) 1.5.dp else 1.dp
                )
                .then(
                    if (!isMergeCheckMode) {
                        Modifier.pointerInput(layer.id, dragStepPx) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    isReordering = true
                                    dragAccumY = 0f
                                    onDismissActionPopup()
                                },
                                onDragEnd = {
                                    isReordering = false
                                    dragAccumY = 0f
                                },
                                onDragCancel = {
                                    isReordering = false
                                    dragAccumY = 0f
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    dragAccumY += dragAmount
                                    val now = System.currentTimeMillis()
                                    if (now - lastReorderTime >= 180L) {
                                        if (dragAccumY <= -dragStepPx) {
                                            onMoveUp()
                                            lastReorderTime = now
                                            dragAccumY = 0f
                                        } else if (dragAccumY >= dragStepPx) {
                                            onMoveDown()
                                            lastReorderTime = now
                                            dragAccumY = 0f
                                        }
                                    }
                                }
                            )
                        }
                    } else Modifier
                )
                .clickable(onClick = onTapRow)
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .testTag("drawer_layer_row_${layer.id}")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center
                ) {
                    LayerMiniThumbnail(layer = layer, imageBitmaps = imageBitmaps)
                }

                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!isMergeCheckMode && (onToggleGroupExpand != null || onUngroup != null)) {
                        if (onToggleGroupExpand != null) {
                            Icon(
                                imageVector = if ((layer as GroupLayer).isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Expand/Collapse",
                                tint = styleColors.ink,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clickable(onClick = onToggleGroupExpand)
                            )
                        }
                        if (onUngroup != null) {
                            Icon(
                                imageVector = Icons.Rounded.LayersClear,
                                contentDescription = "Ungroup",
                                tint = styleColors.ink,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable(onClick = onUngroup)
                            )
                        }
                    }
                }

                if (isMergeCheckMode) {
                    // Selection checkbox with tick mark
                    Box(
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(26.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isMergeChecked) Color(0xFF00A896) else Color.Transparent)
                            .border(
                                width = 2.dp,
                                color = if (isMergeChecked) Color(0xFF00A896) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(7.dp)
                            )
                            .testTag("drawer_merge_check_${layer.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isMergeChecked) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected for Merge",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                } else {
                    // Enlarged Hide, Lock, Delete buttons with exact bounds so touch spillover cannot steal row-center clicks
                    val baseViewConfig = LocalViewConfiguration.current
                    val compactViewConfig = remember(baseViewConfig) {
                        object : ViewConfiguration by baseViewConfig {
                            override val minimumTouchTargetSize: DpSize
                                get() = DpSize.Zero
                        }
                    }
                    CompositionLocalProvider(LocalViewConfiguration provides compactViewConfig) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { onToggleVisibility(layer.id) }
                                    .testTag("drawer_hide_${layer.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (layer.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                    contentDescription = "Hide",
                                    tint = styleColors.ink,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { onToggleLock(layer.id) }
                                    .testTag("drawer_lock_${layer.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (layer.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                    contentDescription = "Lock",
                                    tint = styleColors.ink,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClick = onDeleteLayer)
                                    .testTag("drawer_delete_${layer.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete Layer",
                                    tint = styleColors.ink,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Tap-to-open floating option menu to the left of the layer card, clamped strictly inside Canvas Slot 2
        if (showActionPopup) {
            val gapPx = with(density) { 6.dp.roundToPx() }
            val minTopPx = canvasTopInRootPx.roundToInt().coerceAtLeast(0)
            val maxBottomPx = if (canvasBottomInRootPx > canvasTopInRootPx + 32f && canvasBottomInRootPx < Float.MAX_VALUE / 2f) {
                canvasBottomInRootPx.roundToInt()
            } else {
                Int.MAX_VALUE
            }
            val popupPositionProvider = remember(minTopPx, maxBottomPx, gapPx) {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize
                    ): IntOffset {
                        val x = (anchorBounds.left - popupContentSize.width - gapPx).coerceAtLeast(4)
                        val idealY = anchorBounds.top + (anchorBounds.height - popupContentSize.height) / 2
                        val safeMinY = minTopPx.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
                        val safeMaxY = if (maxBottomPx == Int.MAX_VALUE) {
                            (windowSize.height - popupContentSize.height).coerceAtLeast(safeMinY)
                        } else {
                            (maxBottomPx - popupContentSize.height).coerceAtLeast(safeMinY)
                        }
                        val y = idealY.coerceIn(safeMinY, safeMaxY)
                        return IntOffset(x, y)
                    }
                }
            }
            Popup(
                popupPositionProvider = popupPositionProvider,
                onDismissRequest = onDismissActionPopup,
                properties = PopupProperties(
                    focusable = false,
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false
                )
            ) {
                val popupStyle = StudioStyleTheme.colors
                val popupInk = if (popupStyle.isDark) Color.White else Color.Black
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Transparent,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .width(172.dp)
                        .glassSurface(
                            shape = RoundedCornerShape(14.dp),
                            strong = true,
                            tintOverride = if (popupStyle.isDark) {
                                Color(0xFF141C3A).copy(alpha = 0.94f)
                            } else {
                                popupStyle.glassFillStrong
                            }
                        )
                        .testTag("drawer_layer_options_popup_${layer.id}")
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        DrawerPopupActionItem(
                            icon = Icons.Rounded.ContentCopy,
                            label = "Duplicate",
                            tint = popupInk,
                            testTag = "drawer_popup_duplicate_${layer.id}",
                            onClick = onDuplicateLayer
                        )
                        DrawerPopupActionItem(
                            icon = Icons.Rounded.SwapHoriz,
                            label = "Flip Horizontal",
                            tint = popupInk,
                            testTag = "drawer_popup_flip_h_${layer.id}",
                            onClick = onFlipHorizontal
                        )
                        DrawerPopupActionItem(
                            icon = Icons.Rounded.SwapVert,
                            label = "Flip Vertical",
                            tint = popupInk,
                            testTag = "drawer_popup_flip_v_${layer.id}",
                            onClick = onFlipVertical
                        )
                        HorizontalDivider(
                            color = popupInk.copy(alpha = 0.14f),
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                        DrawerPopupActionItem(
                            icon = Icons.Rounded.DeleteOutline,
                            label = "Delete",
                            tint = popupInk,
                            testTag = "drawer_popup_delete_${layer.id}",
                            onClick = onDeleteLayer
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerTextureSubRow(
    layer: EditorLayer,
    textureUri: String,
    isTextureSelected: Boolean,
    isTextureEditing: Boolean,
    imageBitmaps: Map<String, Bitmap>,
    onSelectTexture: () -> Unit,
    onToggleTextureVisibility: () -> Unit,
    onClearTexture: () -> Unit,
    modifier: Modifier = Modifier
) {
    val styleColors = StudioStyleTheme.colors
    val texEnabled = layer.fillStyle.fillMediaEnabled
    val texBmp = imageBitmaps[textureUri]
    val bgColor = if (isTextureSelected) {
        styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.24f else 0.14f)
    } else {
        styleColors.neuRecessed
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .neumorphicRaised(
                cornerRadius = 10.dp,
                surfaceOverride = bgColor,
                selectedBorderColor = if (isTextureSelected) styleColors.minimalistPrimary else null,
                borderWidth = if (isTextureSelected) 1.4.dp else 1.dp
            )
            .clickable(onClick = onSelectTexture)
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .testTag("drawer_texture_row_${layer.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center
        ) {
            if (texBmp != null) {
                Image(
                    bitmap = texBmp.asImageBitmap(),
                    contentDescription = "Layer Texture",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = "Layer Texture",
                    tint = styleColors.ink,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Texture",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = if (isTextureSelected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = when {
                    !texEnabled -> "Hidden"
                    isTextureEditing -> "Adjusting"
                    else -> "Tap to adjust"
                },
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = styleColors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val texViewConfigBase = LocalViewConfiguration.current
        val texCompactViewConfig = remember(texViewConfigBase) {
            object : ViewConfiguration by texViewConfigBase {
                override val minimumTouchTargetSize: DpSize
                    get() = DpSize.Zero
            }
        }
        CompositionLocalProvider(LocalViewConfiguration provides texCompactViewConfig) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onToggleTextureVisibility)
                        .testTag("drawer_texture_hide_${layer.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (texEnabled) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = if (texEnabled) "Disable Texture" else "Enable Texture",
                        tint = styleColors.ink,
                        modifier = Modifier.size(14.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onClearTexture)
                        .testTag("drawer_texture_delete_${layer.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Remove Texture",
                        tint = styleColors.ink,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerPopupActionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1
        )
    }
}

@Composable
fun CropToolPanel(
    selectedLayer: EditorLayer?,
    onResetCrop: () -> Unit = {},
    onDone: () -> Unit = {},
    onToggleCropEnabled: (Boolean) -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (selectedLayer == null) {
            Text(
                text = "Select a Photo, Text, or Group layer to Crop",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val isCropEnabled = selectedLayer.cropEnabled
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Crop",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Switch(
                    checked = isCropEnabled,
                    onCheckedChange = onToggleCropEnabled,
                    modifier = Modifier.testTag("crop_toggle_switch")
                )
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = onResetCrop,
                    shape = RoundedCornerShape(999.dp),
                    colors = studioOutlinedButtonColors(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("crop_reset_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reset Crop", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset")
                }
                Button(
                    onClick = onDone,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("crop_done_button")
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = "Done", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }
            Text(
                text = "Drag crop edges on live layer",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private enum class TextSubOption {
    NONE,
    STROKE
}

@Composable
fun TextToolPanel(
    selectedTextLayer: TextLayer?,
    draftText: String,
    draftStyle: TextLayer,
    activeFont: FontMetadata?,
    onTextChangeLive: (String) -> Unit,
    onConfirmText: () -> Unit,
    onCycleTextCase: () -> Unit,
    onOpenFontLibrary: () -> Unit,
    onUpdateTextLayer: ((TextLayer) -> TextLayer) -> Unit,
    onUpdateTextLayerTransient: ((TextLayer) -> TextLayer) -> Unit = onUpdateTextLayer,
    onEndTransaction: () -> Unit = {},
    isCompactImeMode: Boolean = false,
    onNewTextDraft: (() -> Unit)? = null,
    onOpenFontDrawer: (() -> Unit)? = null,
    onOpenColorDrawer: (() -> Unit)? = null,
    onDuplicateSelected: (() -> Unit)? = null,
    onToFront: (() -> Unit)? = null,
    onToBack: (() -> Unit)? = null,
    onDeleteSelected: (() -> Unit)? = null
) {
    val activeStyle = selectedTextLayer ?: draftStyle
    val currentBoxValue = selectedTextLayer?.text ?: draftText
    var activeSubOption by remember { mutableStateOf(TextSubOption.NONE) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Immediate Text Box + ✓ Button right beside it (always stays mounted across IME open/close)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = currentBoxValue,
                onValueChange = onTextChangeLive,
                placeholder = { Text("Enter text...") },
                maxLines = 3,
                modifier = Modifier
                    .weight(1f)
                    .testTag("text_layer_editor_input")
            )
            FilledIconButton(
                onClick = onConfirmText,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = StudioEmerald),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("text_confirm_button")
            ) {
                Icon(Icons.Rounded.Check, contentDescription = "Confirm Text", tint = Color.White)
            }
        }

        // Collapse formatting controls while typing so canvas remains visible without unmounting the focused OutlinedTextField
        AnimatedVisibility(
            visible = !isCompactImeMode,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedTextLayer != null && (onNewTextDraft != null || onOpenColorDrawer != null)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        onNewTextDraft?.let { action ->
                            FilledTonalButton(
                                onClick = action,
                                colors = studioTonalButtonColors(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("text_new_draft_chip")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("+ Text", fontSize = 12.sp)
                            }
                        }
                        onOpenColorDrawer?.let { action ->
                            FilledTonalButton(
                                onClick = action,
                                colors = studioTonalButtonColors(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("text_quick_color_chip")
                            ) {
                                Icon(Icons.Rounded.Palette, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Color", fontSize = 12.sp)
                            }
                        }
                        onOpenFontDrawer?.let { action ->
                            FilledTonalButton(
                                onClick = action,
                                colors = studioTonalButtonColors(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("text_quick_font_chip")
                            ) {
                                Icon(Icons.Rounded.FontDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Fonts", fontSize = 12.sp)
                            }
                        }
                        onDuplicateSelected?.let { action ->
                            OutlinedButton(
                                onClick = action,
                                colors = studioOutlinedButtonColors(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("text_duplicate_chip")
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy", fontSize = 12.sp)
                            }
                        }
                        onToFront?.let { action ->
                            OutlinedButton(
                                onClick = action,
                                colors = studioOutlinedButtonColors(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("text_to_front_chip")
                            ) {
                                Icon(Icons.Rounded.FlipToFront, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Front", fontSize = 12.sp)
                            }
                        }
                        onToBack?.let { action ->
                            OutlinedButton(
                                onClick = action,
                                colors = studioOutlinedButtonColors(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("text_to_back_chip")
                            ) {
                                Icon(Icons.Rounded.FlipToBack, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Back", fontSize = 12.sp)
                            }
                        }
                        onDeleteSelected?.let { action ->
                            OutlinedButton(
                                onClick = action,
                                colors = studioOutlinedButtonColors(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("text_delete_chip")
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Delete", fontSize = 12.sp)
                            }
                        }
                    }
                }

                // Font | Stroke | B | Aa | Italic | Pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
            FilledTonalButton(
                onClick = onOpenFontLibrary,
                colors = studioTonalButtonColors(),
                modifier = Modifier.testTag("text_panel_font_button")
            ) {
                Icon(Icons.Rounded.FontDownload, contentDescription = "Font", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Font", maxLines = 1)
            }

            FilterChip(
                selected = activeStyle.strokeWidth > 0f || activeSubOption == TextSubOption.STROKE,
                onClick = {
                    if (activeStyle.strokeWidth <= 0f) {
                        onUpdateTextLayer { it.copy(strokeWidth = 4f) }
                        activeSubOption = TextSubOption.STROKE
                    } else if (activeSubOption != TextSubOption.STROKE) {
                        activeSubOption = TextSubOption.STROKE
                    } else {
                        onUpdateTextLayer { it.copy(strokeWidth = 0f) }
                        activeSubOption = TextSubOption.NONE
                    }
                },
                colors = studioFilterChipColors(),
                label = { Text("Stroke") },
                modifier = Modifier.testTag("text_stroke_chip")
            )

            FilterChip(
                selected = activeStyle.isBold,
                onClick = { onUpdateTextLayer { it.copy(isBold = !it.isBold) } },
                colors = studioFilterChipColors(),
                label = { Icon(Icons.Rounded.FormatBold, contentDescription = "Bold") },
                modifier = Modifier.testTag("text_bold_chip")
            )

            FilledTonalButton(
                onClick = onCycleTextCase,
                colors = studioTonalButtonColors(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag("text_case_aa_button")
            ) {
                Text("Aa", fontWeight = FontWeight.Bold)
            }

            FilterChip(
                selected = activeStyle.isItalic,
                onClick = { onUpdateTextLayer { it.copy(isItalic = !it.isItalic) } },
                colors = studioFilterChipColors(),
                label = { Icon(Icons.Rounded.FormatItalic, contentDescription = "Italic") }
            )

            FilterChip(
                selected = activeStyle.bgPillEnabled,
                onClick = { onUpdateTextLayer { it.copy(bgPillEnabled = !it.bgPillEnabled) } },
                colors = studioFilterChipColors(),
                label = { Text("Pill") }
            )
        }

        // Contextual Slider when Stroke is active
        when (activeSubOption) {
            TextSubOption.STROKE -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Stroke Width: ${activeStyle.strokeWidth.roundToInt()}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(
                            onClick = {
                                onUpdateTextLayer { it.copy(strokeWidth = 0f) }
                                activeSubOption = TextSubOption.NONE
                            },
                            colors = studioTextButtonColors()
                        ) {
                            Text("Off")
                        }
                    }
                    InfiniteSlider(
                        value = activeStyle.strokeWidth.coerceIn(0f, 16f),
                        onValueChange = { w -> onUpdateTextLayerTransient { it.copy(strokeWidth = w) } },
                        onValueChangeFinished = onEndTransaction,
                        label = "Stroke Width",
                        minValue = 0f,
                        maxValue = 16f,
                        sensitivityPerFullSwipe = 16f,
                        modifier = Modifier.testTag("text_stroke_slider")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LAYER_COLORS.forEach { argb ->
                            val selected = activeStyle.strokeColorArgb == argb
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb.toInt()))
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) StudioAzure else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape
                                    )
                                    .clickable { onUpdateTextLayer { it.copy(strokeColorArgb = argb) } }
                            )
                        }
                    }
                }
            }
            TextSubOption.NONE -> {
                // Quick text color swatches when not tuning Shadow/Stroke slider
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LAYER_COLORS.forEach { argb ->
                        val selected = activeStyle.colorArgb == argb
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
                                .clickable { onUpdateTextLayer { it.copy(colorArgb = argb) } }
                        )
                    }
                }
            }
        }
            }
        }
    }
}

private enum class AdjustParam(val label: String, val min: Float, val max: Float) {
    EXPOSURE("Exposure", -1f, 1f),
    CONTRAST("Contrast", -1f, 1f),
    SATURATION("Saturation", -1f, 1f),
    HUE("Hue", -180f, 180f),
    HSL("HSL", -1f, 1f),
    SHARPNESS("Sharpness", 0f, 1f),
    VIGNETTE("Vignette", 0f, 1f),
    WARMTH("Warmth", -1f, 1f)
}

private data class HslPlateSwatch(
    val name: String,
    val hueDeg: Float,
    val previewColor: Color
)

private val DEFAULT_HSL_PLATE_SWATCHES = listOf(
    HslPlateSwatch("Red", 0f, Color(0xFFE53935)),
    HslPlateSwatch("Orange", 30f, Color(0xFFFB8C00)),
    HslPlateSwatch("Yellow", 60f, Color(0xFFFDD835)),
    HslPlateSwatch("Green", 120f, Color(0xFF43A047)),
    HslPlateSwatch("Cyan", 180f, Color(0xFF00ACC1)),
    HslPlateSwatch("Blue", 240f, Color(0xFF1E88E5)),
    HslPlateSwatch("Purple", 275f, Color(0xFF8E24AA)),
    HslPlateSwatch("Magenta", 315f, Color(0xFFD81B60))
)

private fun angularHueDiffDeg(a: Float, b: Float): Float {
    val raw = kotlin.math.abs(((a - b) % 360f + 540f) % 360f - 180f)
    return raw.coerceIn(0f, 180f)
}

@Composable
fun AdjustToolPanel(
    selectedImageLayer: ImageLayer?,
    onUpdateAdjustments: ((ImageAdjustments) -> ImageAdjustments) -> Unit,
    onResetAdjustments: () -> Unit,
    onEndTransaction: () -> Unit = {},
    onPickPhoto: (() -> Unit)? = null,
    pickedHslColorArgb: Int? = null,
    onSelectHslPickedColor: (Int?) -> Unit = {},
    onLaunchHslEyedropper: () -> Unit = {}
) {
    var activeParam by remember { mutableStateOf(AdjustParam.EXPOSURE) }
    var selectedHslHueDeg by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(pickedHslColorArgb) {
        if (pickedHslColorArgb != null) {
            selectedHslHueDeg = HslColorProcessor.extractHueDegrees(pickedHslColorArgb)
            activeParam = AdjustParam.HSL
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (selectedImageLayer == null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Add or select a Photo",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                onPickPhoto?.let { pick ->
                    Button(
                        onClick = pick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MinimalistRoyalBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("adjust_import_photo_button")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import")
                    }
                }
            }
        } else {
            val adj = selectedImageLayer.adjustments
            val currentVal = when (activeParam) {
                AdjustParam.EXPOSURE -> adj.exposure
                AdjustParam.CONTRAST -> adj.contrast
                AdjustParam.SATURATION -> adj.saturation
                AdjustParam.HUE -> adj.hue
                AdjustParam.HSL -> 0f
                AdjustParam.SHARPNESS -> adj.sharpness
                AdjustParam.VIGNETTE -> adj.vignette
                AdjustParam.WARMTH -> adj.warmth
            }

            val adjustPages = remember { AdjustParam.entries.chunked(4) }
            val adjustScope = rememberCoroutineScope()
            val styleColors = StudioStyleTheme.colors

            if (adjustPages.size <= 1) {
                val pageParams = adjustPages.firstOrNull().orEmpty()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    pageParams.forEach { param ->
                        val isParamSelected = activeParam == param
                        val tint = styleColors.ink
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .neumorphicRaised(
                                    cornerRadius = 12.dp,
                                    surfaceOverride = if (isParamSelected) {
                                        styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.22f else 0.14f)
                                    } else {
                                        styleColors.neuSurface
                                    },
                                    selectedBorderColor = if (isParamSelected) {
                                        styleColors.minimalistPrimary.copy(alpha = 0.72f)
                                    } else {
                                        styleColors.glassBorderSubtle
                                    },
                                    borderWidth = 1.dp
                                )
                                .clickable { activeParam = param }
                                .minimumInteractiveComponentSize()
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .testTag("adjust_param_${param.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = param.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isParamSelected) FontWeight.Bold else FontWeight.SemiBold,
                                color = tint,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    repeat(4 - pageParams.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            } else {
                val realPageCount = adjustPages.size
                val virtualCount = realPageCount * 1000
                val initialVirtualPage = remember(realPageCount) {
                    val mid = virtualCount / 2
                    mid - (mid % realPageCount)
                }
                val adjustPagerState = rememberPagerState(
                    initialPage = initialVirtualPage,
                    pageCount = { virtualCount }
                )
                val currentRealPage = ((adjustPagerState.currentPage % realPageCount) + realPageCount) % realPageCount

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HorizontalPager(
                        state = adjustPagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("adjust_param_pager")
                    ) { pageIdx ->
                        val realPage = ((pageIdx % realPageCount) + realPageCount) % realPageCount
                        val pageParams = adjustPages[realPage]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            pageParams.forEach { param ->
                                val isParamSelected = activeParam == param
                                val tint = styleColors.ink
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .neumorphicRaised(
                                            cornerRadius = 12.dp,
                                            surfaceOverride = if (isParamSelected) {
                                                styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.22f else 0.14f)
                                            } else {
                                                styleColors.neuSurface
                                            },
                                            selectedBorderColor = if (isParamSelected) {
                                                styleColors.minimalistPrimary.copy(alpha = 0.72f)
                                            } else {
                                                styleColors.glassBorderSubtle
                                            },
                                            borderWidth = 1.dp
                                        )
                                        .clickable { activeParam = param }
                                        .minimumInteractiveComponentSize()
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                        .testTag("adjust_param_${param.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = param.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isParamSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = tint,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(realPageCount) { dotIdx ->
                            val isCur = currentRealPage == dotIdx
                            Box(
                                modifier = Modifier
                                    .size(if (isCur) 7.dp else 5.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isCur) styleColors.ink
                                        else styleColors.ink.copy(alpha = 0.35f)
                                    )
                                    .clickable {
                                        val delta = dotIdx - currentRealPage
                                        adjustScope.launch {
                                            adjustPagerState.animateScrollToPage(adjustPagerState.currentPage + delta)
                                        }
                                    }
                                    .testTag("adjust_page_dot_$dotIdx")
                            )
                        }
                    }
                }
            }

            if (activeParam == AdjustParam.HSL) {
                val activeTarget = adj.hslAdjustments.firstOrNull {
                    angularHueDiffDeg(it.targetHueDeg, selectedHslHueDeg) < 4f
                }
                val activeHueShift = activeTarget?.hueShiftDeg ?: 0f
                val activeSatShift = activeTarget?.saturationShift ?: 0f

                fun updateActiveHslTarget(newHueShift: Float, newSatShift: Float) {
                    onUpdateAdjustments { prev ->
                        val others = prev.hslAdjustments.filterNot {
                            angularHueDiffDeg(it.targetHueDeg, selectedHslHueDeg) < 4f
                        }
                        val nextList = if (
                            kotlin.math.abs(newHueShift) <= 0.01f &&
                            kotlin.math.abs(newSatShift) <= 0.01f
                        ) {
                            others
                        } else {
                            others + HslTargetAdjustment(
                                targetHueDeg = ((selectedHslHueDeg % 360f) + 360f) % 360f,
                                hueShiftDeg = newHueShift,
                                saturationShift = newSatShift
                            )
                        }
                        prev.copy(hslAdjustments = nextList)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "HSL Target • ${selectedHslHueDeg.roundToInt()}°",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("adjust_hsl_header")
                    )
                    TextButton(
                        onClick = {
                            onSelectHslPickedColor(null)
                            onResetAdjustments()
                        },
                        colors = studioTextButtonColors()
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reset", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset")
                    }
                }

                // Horizontal Color Plate + Canvas Color Picker
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .testTag("adjust_hsl_color_plate"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onLaunchHslEyedropper,
                        shape = RoundedCornerShape(999.dp),
                        colors = studioOutlinedButtonColors(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("adjust_hsl_eyedropper_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Colorize,
                            contentDescription = "Pick color from image",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Pick", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }

                    pickedHslColorArgb?.let { pickedArgb ->
                        val pickedHue = HslColorProcessor.extractHueDegrees(pickedArgb)
                        val isPickedSelected = angularHueDiffDeg(selectedHslHueDeg, pickedHue) < 2f
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clickable { selectedHslHueDeg = pickedHue }
                                .testTag("adjust_hsl_picked_swatch"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(pickedArgb))
                                    .border(
                                        width = if (isPickedSelected) 2.5.dp else 1.2.dp,
                                        color = if (isPickedSelected) styleColors.minimalistPrimary else Color.White.copy(alpha = 0.8f),
                                        shape = CircleShape
                                    )
                            )
                        }
                    }

                    DEFAULT_HSL_PLATE_SWATCHES.forEach { swatch ->
                        val isSelected = pickedHslColorArgb == null &&
                            angularHueDiffDeg(selectedHslHueDeg, swatch.hueDeg) < 2f
                        val hasEdited = adj.hslAdjustments.any {
                            angularHueDiffDeg(it.targetHueDeg, swatch.hueDeg) < 4f
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clickable {
                                    onSelectHslPickedColor(null)
                                    selectedHslHueDeg = swatch.hueDeg
                                }
                                .testTag("adjust_hsl_swatch_${swatch.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(swatch.previewColor)
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.2.dp,
                                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.55f),
                                        shape = CircleShape
                                    )
                            ) {
                                if (hasEdited) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(Color.White)
                                    )
                                }
                            }
                        }
                    }
                }

                InfiniteSlider(
                    value = activeHueShift,
                    onValueChange = { newHue ->
                        updateActiveHslTarget(newHue, activeSatShift)
                    },
                    onValueChangeFinished = onEndTransaction,
                    label = "Hue (${activeHueShift.roundToInt()}°)",
                    minValue = -180f,
                    maxValue = 180f,
                    sensitivityPerFullSwipe = 360f,
                    modifier = Modifier.testTag("adjust_hsl_hue_slider")
                )

                InfiniteSlider(
                    value = activeSatShift,
                    onValueChange = { newSat ->
                        updateActiveHslTarget(activeHueShift, newSat)
                    },
                    onValueChangeFinished = onEndTransaction,
                    label = "Saturation (${(activeSatShift * 100f).roundToInt()}%)",
                    minValue = -1f,
                    maxValue = 1f,
                    sensitivityPerFullSwipe = 2f,
                    modifier = Modifier.testTag("adjust_hsl_saturation_slider")
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val formatted = when (activeParam) {
                        AdjustParam.HUE -> "${currentVal.roundToInt()}°"
                        else -> "${(currentVal * 100).roundToInt()}"
                    }
                    Text(
                        text = "${activeParam.label}: $formatted",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(
                        onClick = onResetAdjustments,
                        colors = studioTextButtonColors()
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reset", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset")
                    }
                }

                InfiniteSlider(
                    value = currentVal,
                    onValueChange = { v ->
                        onUpdateAdjustments { prev ->
                            when (activeParam) {
                                AdjustParam.EXPOSURE -> prev.copy(exposure = v)
                                AdjustParam.CONTRAST -> prev.copy(contrast = v)
                                AdjustParam.SATURATION -> prev.copy(saturation = v)
                                AdjustParam.HUE -> prev.copy(hue = v)
                                AdjustParam.HSL -> prev
                                AdjustParam.SHARPNESS -> prev.copy(sharpness = v)
                                AdjustParam.VIGNETTE -> prev.copy(vignette = v)
                                AdjustParam.WARMTH -> prev.copy(warmth = v)
                            }
                        }
                    },
                    onValueChangeFinished = onEndTransaction,
                    label = activeParam.label,
                    minValue = activeParam.min,
                    maxValue = activeParam.max,
                    sensitivityPerFullSwipe = (activeParam.max - activeParam.min),
                    modifier = Modifier.testTag("adjust_slider")
                )
            }
        }
    }
}

@Composable
fun TransformToolPanel(
    selectedLayer: EditorLayer?,
    onSetPositionXNorm: (Float) -> Unit,
    onSetPositionYNorm: (Float) -> Unit,
    onSetRotation: (Float) -> Unit,
    onSetScale: (Float) -> Unit,
    onToggleFlipH: () -> Unit,
    onToggleFlipV: () -> Unit,
    onFit: () -> Unit,
    onFill: () -> Unit,
    onResetTransform: () -> Unit,
    onCloseDrawer: () -> Unit,
    onEndTransaction: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val styleColors = StudioStyleTheme.colors
    val panelBg = Color.Transparent
    val trackBg = styleColors.neuRecessed
    val textPrimary = MaterialTheme.colorScheme.onSurface
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(panelBg)
    ) {
        // Pinned Header: <   Transform   ↺
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            IconButton(
                onClick = onCloseDrawer,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .minimumInteractiveComponentSize()
                    .testTag("transform_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = "Close Transform",
                    tint = textPrimary,
                    modifier = Modifier.size(26.dp)
                )
            }

            Text(
                text = "Transform",
                color = textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                modifier = Modifier.align(Alignment.Center)
            )

            IconButton(
                onClick = onResetTransform,
                enabled = selectedLayer != null && !selectedLayer.locked,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .minimumInteractiveComponentSize()
                    .testTag("transform_reset_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Replay,
                    contentDescription = "Reset Transform",
                    tint = if (selectedLayer != null && !selectedLayer.locked) textSecondary else textSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        if (selectedLayer == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Select a layer",
                    style = MaterialTheme.typography.bodyMedium,
                    color = textSecondary
                )
            }
        } else {
            val posXVal = selectedLayer.offsetXNorm * 100f
            val posYVal = selectedLayer.offsetYNorm * 100f
            val angleVal = selectedLayer.rotationDeg
            val scaleVal = selectedLayer.scale

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. Position X
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Position X : ${posXVal.roundToInt()}",
                        color = textPrimary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    TransformDottedRuler(
                        value = posXVal,
                        minValue = -98f,
                        maxValue = 98f,
                        unitPerDot = 1f,
                        dotSpacing = 8.dp,
                        majorEveryDots = 5,
                        labelEveryDots = 10,
                        showBottomDotRow = true,
                        showBottomPointer = true,
                        rulerHeight = 40.dp,
                        trackColor = trackBg,
                        formatTickLabel = { v -> v.roundToInt().toString() },
                        onValueChange = { next -> onSetPositionXNorm((next / 100f).coerceIn(-0.98f, 0.98f)) },
                        onEndTransaction = onEndTransaction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("transform_ruler_pos_x")
                    )
                }

                // 2. Position Y
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Position Y : ${posYVal.roundToInt()}",
                        color = textPrimary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    TransformDottedRuler(
                        value = posYVal,
                        minValue = -98f,
                        maxValue = 98f,
                        unitPerDot = 1f,
                        dotSpacing = 8.dp,
                        majorEveryDots = 5,
                        labelEveryDots = 10,
                        showBottomDotRow = true,
                        showBottomPointer = true,
                        rulerHeight = 40.dp,
                        trackColor = trackBg,
                        formatTickLabel = { v -> v.roundToInt().toString() },
                        onValueChange = { next -> onSetPositionYNorm((next / 100f).coerceIn(-0.98f, 0.98f)) },
                        onEndTransaction = onEndTransaction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("transform_ruler_pos_y")
                    )
                }

                // 3. Angle
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Angle : ${String.format(Locale.US, "%.1f", angleVal)}",
                        color = textPrimary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    TransformDottedRuler(
                        value = angleVal,
                        minValue = -180f,
                        maxValue = 180f,
                        wrapAround = true,
                        unitPerDot = 2f,
                        dotSpacing = 8.dp,
                        majorEveryDots = 5,
                        labelEveryDots = 0,
                        showBottomDotRow = false,
                        showBottomPointer = false,
                        rulerHeight = 24.dp,
                        trackColor = trackBg,
                        onValueChange = { next -> onSetRotation(wrapTransformAngle(next)) },
                        onEndTransaction = onEndTransaction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("transform_ruler_angle")
                    )
                }

                // 4. Scale
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Scale : ${String.format(Locale.US, "%.2f", scaleVal)}",
                        color = textPrimary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    TransformDottedRuler(
                        value = scaleVal,
                        minValue = 0.002f,
                        maxValue = 50f,
                        unitPerDot = 0.01f,
                        dotSpacing = 8.dp,
                        majorEveryDots = 5,
                        labelEveryDots = 10,
                        showBottomDotRow = true,
                        showBottomPointer = true,
                        rulerHeight = 40.dp,
                        trackColor = trackBg,
                        formatTickLabel = { v -> String.format(Locale.US, "%.1f", v) },
                        onValueChange = { next -> onSetScale(next.coerceIn(0.002f, 50f)) },
                        onEndTransaction = onEndTransaction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("transform_ruler_scale")
                    )
                }

                // 5. Mirroring (Flip H | Flip V)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Mirroring",
                        color = textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TransformActionIconTile(
                            label = "Flip H",
                            selected = selectedLayer.flipH,
                            enabled = !selectedLayer.locked,
                            tag = "transform_flip_h_button",
                            onClick = onToggleFlipH
                        ) { tint ->
                            FlipHorizontalGraphicIcon(tint = tint, modifier = Modifier.size(28.dp))
                        }

                        TransformActionIconTile(
                            label = "Flip V",
                            selected = selectedLayer.flipV,
                            enabled = !selectedLayer.locked,
                            tag = "transform_flip_v_button",
                            onClick = onToggleFlipV
                        ) { tint ->
                            FlipVerticalGraphicIcon(tint = tint, modifier = Modifier.size(28.dp))
                        }
                    }
                }

                // 6. Fit / Fill (Fit | Fill)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Fit / Fill",
                        color = textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TransformActionIconTile(
                            label = "Fit",
                            selected = false,
                            enabled = !selectedLayer.locked,
                            tag = "transform_fit_button",
                            onClick = onFit
                        ) { tint ->
                            FitCanvasGraphicIcon(tint = tint, modifier = Modifier.size(28.dp))
                        }

                        TransformActionIconTile(
                            label = "Fill",
                            selected = false,
                            enabled = !selectedLayer.locked,
                            tag = "transform_fill_button",
                            onClick = onFill
                        ) { tint ->
                            FillCanvasGraphicIcon(tint = tint, modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransformActionIconTile(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
    iconContent: @Composable (tint: Color) -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    val activeColor = styleColors.ink
    val contentTint = if (enabled) activeColor else activeColor.copy(alpha = 0.35f)
    Column(
        modifier = Modifier
            .neumorphicRaised(
                cornerRadius = 12.dp,
                surfaceOverride = if (selected) styleColors.minimalistPrimary.copy(alpha = 0.16f) else styleColors.neuSurface,
                selectedBorderColor = if (selected) styleColors.minimalistPrimary.copy(alpha = 0.7f) else null
            )
            .clickable(enabled = enabled, onClick = onClick)
            .minimumInteractiveComponentSize()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .semantics { contentDescription = label }
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        iconContent(contentTint)
        Text(
            text = label,
            color = contentTint,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
private fun FlipHorizontalGraphicIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val strokeW = 1.8.dp.toPx()
        // Center vertical mirror line
        drawLine(
            color = tint,
            start = Offset(cx, h * 0.12f),
            end = Offset(cx, h * 0.88f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        // Left solid triangle pointing toward center
        val leftTri = Path().apply {
            moveTo(w * 0.14f, h * 0.22f)
            lineTo(cx - w * 0.12f, h * 0.50f)
            lineTo(w * 0.14f, h * 0.78f)
            close()
        }
        drawPath(leftTri, color = tint, style = Stroke(width = strokeW, join = StrokeJoin.Round))
        // Right mirrored triangle
        val rightTri = Path().apply {
            moveTo(w * 0.86f, h * 0.22f)
            lineTo(cx + w * 0.12f, h * 0.50f)
            lineTo(w * 0.86f, h * 0.78f)
            close()
        }
        drawPath(rightTri, color = tint.copy(alpha = 0.72f), style = Stroke(width = strokeW, join = StrokeJoin.Round))
    }
}

@Composable
private fun FlipVerticalGraphicIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cy = h / 2f
        val strokeW = 1.8.dp.toPx()
        // Center horizontal mirror line
        drawLine(
            color = tint,
            start = Offset(w * 0.12f, cy),
            end = Offset(w * 0.88f, cy),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        // Top triangle pointing down
        val topTri = Path().apply {
            moveTo(w * 0.22f, h * 0.14f)
            lineTo(w * 0.50f, cy - h * 0.12f)
            lineTo(w * 0.78f, h * 0.14f)
            close()
        }
        drawPath(topTri, color = tint, style = Stroke(width = strokeW, join = StrokeJoin.Round))
        // Bottom mirrored triangle pointing up
        val botTri = Path().apply {
            moveTo(w * 0.22f, h * 0.86f)
            lineTo(w * 0.50f, cy + h * 0.12f)
            lineTo(w * 0.78f, h * 0.86f)
            close()
        }
        drawPath(botTri, color = tint.copy(alpha = 0.72f), style = Stroke(width = strokeW, join = StrokeJoin.Round))
    }
}

@Composable
private fun FitCanvasGraphicIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = 1.8.dp.toPx()
        // Outer canvas frame
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.10f, h * 0.18f),
            size = Size(w * 0.80f, h * 0.64f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = strokeW)
        )
        // Inner fitted rectangle (pillarboxed inside frame)
        drawRect(
            color = tint.copy(alpha = 0.48f),
            topLeft = Offset(w * 0.26f, h * 0.23f),
            size = Size(w * 0.48f, h * 0.54f)
        )
    }
}

@Composable
private fun FillCanvasGraphicIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = 1.8.dp.toPx()
        // Inner filled rectangle reaching edges of frame
        drawRoundRect(
            color = tint.copy(alpha = 0.48f),
            topLeft = Offset(w * 0.12f, h * 0.20f),
            size = Size(w * 0.76f, h * 0.60f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
        // Outer canvas frame
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.10f, h * 0.18f),
            size = Size(w * 0.80f, h * 0.64f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = strokeW)
        )
    }
}

@Composable
private fun TransformDottedRuler(
    value: Float,
    minValue: Float,
    maxValue: Float,
    unitPerDot: Float,
    dotSpacing: Dp,
    majorEveryDots: Int,
    labelEveryDots: Int,
    showBottomDotRow: Boolean,
    showBottomPointer: Boolean,
    rulerHeight: Dp,
    trackColor: Color,
    wrapAround: Boolean = false,
    formatTickLabel: (Float) -> String = { it.roundToInt().toString() },
    onValueChange: (Float) -> Unit,
    onEndTransaction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val stepPx = with(density) { dotSpacing.toPx() }.coerceAtLeast(6f)
    val liveValue by rememberUpdatedState(value)
    val liveOnValueChange by rememberUpdatedState(onValueChange)
    val liveOnEndTransaction by rememberUpdatedState(onEndTransaction)
    var isDragging by remember { mutableStateOf(false) }
    var internalValue by remember { mutableFloatStateOf(value) }
    val displayValue = if (isDragging) internalValue else value

    val textPaint = remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = with(density) { 11.sp.toPx() }
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
    }

    val inkColor = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = modifier
            .height(rulerHeight)
            .neumorphicRecessed(cornerRadius = 10.dp, surfaceOverride = trackColor)
            .clipToBounds()
            .pointerInput(minValue, maxValue, unitPerDot, wrapAround, stepPx) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        internalValue = liveValue
                    },
                    onDragEnd = {
                        isDragging = false
                        liveOnEndTransaction()
                    },
                    onDragCancel = {
                        isDragging = false
                        liveOnEndTransaction()
                    }
                ) { change, dragAmount ->
                    change.consume()
                    val deltaUnits = -(dragAmount / stepPx) * unitPerDot
                    val rawNext = internalValue + deltaUnits
                    val next = if (wrapAround) {
                        wrapTransformAngle(rawNext)
                    } else {
                        rawNext.coerceIn(minValue, maxValue)
                    }
                    internalValue = next
                    liveOnValueChange(next)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width * 0.5f
            val exactDotPos = displayValue / unitPerDot
            val halfVisibleDots = (size.width / (2f * stepPx)).toInt() + 4
            val centerIdx = exactDotPos.roundToInt()

            val topDotY = if (showBottomDotRow) 6.dp.toPx() else size.height * 0.55f
            val bottomDotY = size.height - 6.dp.toPx()
            val textBaselineY = size.height * 0.5f - (textPaint.ascent() + textPaint.descent()) * 0.5f

            val minorRadius = 1.1.dp.toPx()
            val majorRadius = 2.3.dp.toPx()

            for (idx in (centerIdx - halfVisibleDots)..(centerIdx + halfVisibleDots)) {
                val rawTickVal = idx * unitPerDot
                if (!wrapAround && (rawTickVal < minValue - unitPerDot * 0.25f || rawTickVal > maxValue + unitPerDot * 0.25f)) {
                    continue
                }
                val x = centerX + (idx - exactDotPos) * stepPx
                if (x < -12f || x > size.width + 12f) continue

                val distFrac = (kotlin.math.abs(x - centerX) / (size.width * 0.5f)).coerceIn(0f, 1f)
                val fadeAlpha = (1f - distFrac * 0.55f).coerceIn(0.2f, 1f)
                val isLabelTick = labelEveryDots > 0 && idx % labelEveryDots == 0
                val isMajorTick = majorEveryDots > 0 && idx % majorEveryDots == 0
                val dotRadius = if (isMajorTick) majorRadius else minorRadius
                val dotAlpha = if (isMajorTick) 0.45f * fadeAlpha else 0.24f * fadeAlpha
                val dotColor = inkColor.copy(alpha = dotAlpha)

                drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, topDotY))
                if (showBottomDotRow) {
                    drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, bottomDotY))
                }

                if (isLabelTick) {
                    val labelVal = if (wrapAround) wrapTransformAngle(rawTickVal) else rawTickVal
                    val labelStr = formatTickLabel(labelVal)
                    val isNearCenter = kotlin.math.abs(x - centerX) < stepPx * 3.5f
                    textPaint.color = inkColor.copy(
                        alpha = if (isNearCenter) 0.92f else 0.52f * fadeAlpha
                    ).toArgb()
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawText(labelStr, x, textBaselineY, textPaint)
                    }
                }
            }

            // Center indicator triangles
            val triHalfW = 4.2.dp.toPx()
            val triH = 4.2.dp.toPx()
            val topTipY = if (showBottomDotRow) 4.dp.toPx() else (topDotY - 4.dp.toPx()).coerceAtLeast(3.dp.toPx())
            val topTriangle = Path().apply {
                moveTo(centerX - triHalfW, (topTipY - triH).coerceAtLeast(0f))
                lineTo(centerX + triHalfW, (topTipY - triH).coerceAtLeast(0f))
                lineTo(centerX, topTipY)
                close()
            }
            drawPath(topTriangle, color = inkColor)

            if (showBottomPointer) {
                val botTipY = size.height - 4.dp.toPx()
                val bottomTriangle = Path().apply {
                    moveTo(centerX - triHalfW, (botTipY + triH).coerceAtMost(size.height))
                    lineTo(centerX + triHalfW, (botTipY + triH).coerceAtMost(size.height))
                    lineTo(centerX, botTipY)
                    close()
                }
                drawPath(bottomTriangle, color = inkColor)
            }
        }
    }
}

private fun wrapTransformAngle(deg: Float): Float {
    var d = deg % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return if (d == -0f) 0f else d
}

@Composable
fun EmojiSettingsPanel(
    emojiSourceMode: EmojiSourceMode,
    appEmojiFontId: String?,
    fontsRecentToOld: List<FontMetadata>,
    renderEngine: FontRenderEngine,
    onSelectMode: (EmojiSourceMode) -> Unit,
    onSelectAppEmojiFont: (String) -> Unit
) {
    val previewColor = MaterialTheme.colorScheme.onSurface

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Emoji",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EmojiSourceMode.entries.forEachIndexed { idx, mode ->
                    val selected = emojiSourceMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) StudioAzure.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) StudioAzure else MaterialTheme.colorScheme.outline,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectMode(mode) }
                            .padding(vertical = 12.dp, horizontal = 8.dp)
                            .testTag("emoji_mode_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${idx + 1}. ${mode.label}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = StudioStyleTheme.colors.ink
                        )
                    }
                }
            }

            if (emojiSourceMode == EmojiSourceMode.APPLICATION) {
                val emojiFonts = remember(fontsRecentToOld) {
                    fontsRecentToOld.filter { it.hasEmojiAndColorGraphics() || it.isEmojiCapableFont() }
                }
                if (emojiFonts.isEmpty()) {
                    Text(
                        text = "No Emoji fonts found. Import a Color Emoji font (.ttf / .otf / .zip) from the Font tab to use here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            items = emojiFonts,
                            key = { it.id },
                            contentType = { "emoji_font" }
                        ) { font ->
                            val isSelected = font.id == appEmojiFontId
                            val sample = if (font.classification == FontClassification.COLOR_EMOJI || font.hasEmojiCoverage) {
                                "😀 🚀 🌈 ✨"
                            } else {
                                "★ ✦ ♥ ♫ 😀"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isSelected) StudioAzure.copy(alpha = 0.16f)
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) StudioAzure else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSelectAppEmojiFont(font.id) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("emoji_app_font_${font.fileName}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = font.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    FontSpecimenText(
                                        fontId = font.id,
                                        text = sample,
                                        renderEngine = renderEngine,
                                        color = previewColor,
                                        fontSize = 18.sp,
                                        maxLines = 1
                                    )
                                }
                                if (isSelected) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = "Active", tint = StudioStyleTheme.colors.ink)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Right-side vertical My Projects Drawer opened from the 3-dot Menu -> "4. My Projects".
 * Ordered oldest-to-newest (1, 2, 3...) so tapping any saved project auto-saves the
 * current project first and switches cleanly in-place without losing any work.
 */
@Composable
fun MyProjectsSideDrawer(
    projects: List<ProjectEntity>,
    currentProjectId: String,
    onSelectProject: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFormat = remember { SimpleDateFormat("dd MMM • hh:mm a", Locale.getDefault()) }
    var drawerDragX by remember { mutableFloatStateOf(0f) }
    val drawerDismissPx = with(LocalDensity.current) { 48.dp.toPx() }

    val drawerShape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
    Surface(
        color = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        shape = drawerShape,
        modifier = modifier
            .fillMaxHeight()
            .fillMaxWidth(0.64f)
            .glassSurface(shape = drawerShape, strong = true)
            .pointerInput(Unit) { detectTapGestures { } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drawerDragX = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        drawerDragX += dragAmount
                        if (drawerDragX > drawerDismissPx) {
                            drawerDragX = 0f
                            onClose()
                        }
                    }
                )
            }
            .testTag("my_projects_side_drawer")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderCopy,
                        contentDescription = null,
                        tint = StudioStyleTheme.colors.ink,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "My Projects (${projects.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(36.dp).testTag("close_projects_drawer_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close My Projects", modifier = Modifier.size(18.dp))
                }
            }

            Text(
                text = "Tap any project to save current & switch",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            if (projects.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No saved projects yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(projects, key = { _, p -> p.id }) { idx, project ->
                        val number = projects.size - idx
                        val isActive = project.id == currentProjectId
                        val thumbBmp = remember(project.thumbnailPath) {
                            project.thumbnailPath?.takeIf { File(it).exists() }?.let { path ->
                                BitmapFactory.decodeFile(path)
                            }
                        }

                        val styleColors = StudioStyleTheme.colors
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .neumorphicRaised(
                                    cornerRadius = 14.dp,
                                    surfaceOverride = if (isActive) StudioEmerald.copy(alpha = 0.16f) else styleColors.neuSurface,
                                    selectedBorderColor = if (isActive) StudioEmerald else null,
                                    borderWidth = if (isActive) 1.5.dp else 1.dp
                                )
                                .clickable { onSelectProject(project.id) }
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                                .testTag("drawer_project_card_$number"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 24.dp, height = 24.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isActive) StudioEmerald else StudioAzure),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "$number",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surface),
                                contentAlignment = Alignment.Center
                            ) {
                                if (thumbBmp != null) {
                                    Image(
                                        bitmap = thumbBmp.asImageBitmap(),
                                        contentDescription = project.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderCopy,
                                        contentDescription = project.title,
                                        tint = styleColors.ink,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = project.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${project.aspectLabel} • ${project.layerCount} layers",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                                Text(
                                    text = dateFormat.format(Date(project.updatedAtMillis)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (isActive) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = StudioEmerald
                                ) {
                                    Text(
                                        text = "Active",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SaveExportDialog(
    canvas: CanvasDimensions,
    initialFormat: ExportImageFormat,
    initialPreset: ExportResolutionPreset,
    initialCustomWidth: Int,
    initialCustomHeight: Int,
    exportFeedback: ExportFeedbackState,
    exportPreview: ExportPreviewState = ExportPreviewState.Idle,
    onRequestPreview: (format: ExportImageFormat, cropMode: ExportCropMode) -> Unit = { _, _ -> },
    onExport: (format: ExportImageFormat, preset: ExportResolutionPreset, customW: Int, customH: Int, cropMode: ExportCropMode) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedFormat by remember(initialFormat) { mutableStateOf(initialFormat) }
    var selectedCropMode by remember { mutableStateOf(ExportCropMode.AUTOMATIC) }
    var hasEnteredPreview by remember { mutableStateOf(false) }
    val selectedPreset = ExportResolutionPreset.RES_5K
    val (targetW, targetH) = MediaStorageManager.computeTargetResolution(
        canvas = canvas,
        preset = selectedPreset,
        customWidth = initialCustomWidth,
        customHeight = initialCustomHeight
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, tint = StudioStyleTheme.colors.ink)
                Text("Save Image", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Format Selection: PNG (Default) | JPG
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Format",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExportImageFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = selectedFormat == fmt,
                                onClick = {
                                    selectedFormat = fmt
                                    if (hasEnteredPreview) {
                                        onRequestPreview(fmt, selectedCropMode)
                                    }
                                },
                                colors = studioFilterChipColors(),
                                label = {
                                    Text(
                                        text = if (fmt == ExportImageFormat.PNG) "PNG (Default)" else "JPG",
                                        fontWeight = if (selectedFormat == fmt) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                modifier = Modifier.testTag("export_format_${fmt.name.lowercase()}")
                            )
                        }
                    }
                }

                // Export Area Selection: Left = Manual | Right = Automatic (Default)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Export Area",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val cropModes = listOf(ExportCropMode.MANUAL, ExportCropMode.AUTOMATIC)
                        cropModes.forEach { mode ->
                            val isSelected = selectedCropMode == mode
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedCropMode = mode
                                    if (hasEnteredPreview) {
                                        onRequestPreview(selectedFormat, mode)
                                    }
                                },
                                colors = studioFilterChipColors(),
                                label = {
                                    Text(
                                        text = if (mode == ExportCropMode.AUTOMATIC) "Automatic (Auto-Crop)" else "Manual (Canvas)",
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_crop_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                }

                // Quality: 5K Resolution Only (with enhanced 5K crisp rendering)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Quality",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = true,
                            onClick = {},
                            colors = studioFilterChipColors(),
                            label = {
                                Text(
                                    text = "5K Ultra HD",
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            modifier = Modifier.testTag("export_res_res_5k")
                        )
                    }
                }

                // Live Preview Container (shown after 1st tap on Save)
                if (hasEnteredPreview) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                            .padding(8.dp)
                            .testTag("export_preview_container"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Preview (${selectedCropMode.label})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = StudioStyleTheme.colors.ink
                            )
                            if (exportPreview is ExportPreviewState.Ready) {
                                Text(
                                    text = "${exportPreview.result.outputWidth} × ${exportPreview.result.outputHeight} px",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("export_preview_dimensions")
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, MinimalistRoyalBlue.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selectedFormat == ExportImageFormat.PNG) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val cell = 12.dp.toPx().coerceAtLeast(8f)
                                    val cols = (size.width / cell).toInt() + 1
                                    val rows = (size.height / cell).toInt() + 1
                                    for (r in 0..rows) {
                                        for (c in 0..cols) {
                                            val light = (r + c) % 2 == 0
                                            drawRect(
                                                color = if (light) Color(0xFFE6EAF2) else Color(0xFFD0D7E5),
                                                topLeft = Offset(c * cell, r * cell),
                                                size = Size(cell, cell)
                                            )
                                        }
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.White)
                                )
                            }

                            when (exportPreview) {
                                ExportPreviewState.Idle,
                                ExportPreviewState.Loading -> {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(26.dp))
                                        Text(
                                            text = "Generating preview...",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF1A2238)
                                        )
                                    }
                                }
                                is ExportPreviewState.Ready -> {
                                    val previewBmp = exportPreview.result.previewBitmap
                                    if (!previewBmp.isRecycled) {
                                        Image(
                                            bitmap = previewBmp.asImageBitmap(),
                                            contentDescription = "Export Preview",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(8.dp)
                                                .testTag("export_preview_image")
                                        )
                                    }
                                }
                                is ExportPreviewState.Error -> {
                                    Text(
                                        text = exportPreview.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Output: ${selectedCropMode.label} • 5K Ultra HD • ${selectedFormat.label}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                when (exportFeedback) {
                    ExportFeedbackState.Idle -> Unit
                    ExportFeedbackState.Exporting -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp))
                            Text("Saving 5K ${selectedFormat.label}...")
                        }
                    }
                    is ExportFeedbackState.Success -> {
                        Text(exportFeedback.message, color = StudioStyleTheme.colors.ink, fontWeight = FontWeight.SemiBold)
                    }
                    is ExportFeedbackState.Error -> {
                        Text(exportFeedback.message, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, colors = studioTextButtonColors()) {
                Text(if (exportFeedback is ExportFeedbackState.Success) "Close" else "Cancel")
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!hasEnteredPreview) {
                        hasEnteredPreview = true
                        onRequestPreview(selectedFormat, selectedCropMode)
                    } else {
                        onExport(selectedFormat, selectedPreset, targetW, targetH, selectedCropMode)
                    }
                },
                enabled = exportFeedback !is ExportFeedbackState.Exporting &&
                    (!hasEnteredPreview || exportPreview !is ExportPreviewState.Loading),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue),
                modifier = Modifier.testTag("export_confirm_save_button")
            ) {
                Text(
                    text = if (!hasEnteredPreview) "Save ${selectedFormat.label}" else "Confirm Save ${selectedFormat.label}",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}

enum class SpacingSubMode {
    LETTER,
    WORD
}

@Composable
fun SpacingToolPanel(
    selectedTextLayer: TextLayer?,
    draftStyle: TextLayer,
    onUpdateTextLayer: ((TextLayer) -> TextLayer) -> Unit,
    onUpdateTextLayerTransient: ((TextLayer) -> TextLayer) -> Unit,
    onEndTransaction: () -> Unit,
    onToggleSpacingEnabled: (Boolean) -> Unit = {},
    onResetSpacing: () -> Unit = {},
    onDone: () -> Unit = {}
) {
    val activeStyle = selectedTextLayer ?: draftStyle
    val isSpacingEnabled = activeStyle.spacingEnabled
    var spacingMode by remember { mutableStateOf(SpacingSubMode.LETTER) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header row: Title + Switch + Reset + Done
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Spacing",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Switch(
                checked = isSpacingEnabled,
                onCheckedChange = onToggleSpacingEnabled,
                modifier = Modifier.testTag("spacing_toggle_switch")
            )
            Spacer(Modifier.weight(1f))
            OutlinedButton(
                onClick = onResetSpacing,
                shape = RoundedCornerShape(999.dp),
                colors = studioOutlinedButtonColors(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("spacing_reset_button")
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reset Spacing", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset")
            }
            Button(
                onClick = onDone,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue, contentColor = Color.White),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.testTag("spacing_done_button")
            ) {
                Icon(Icons.Rounded.Check, contentDescription = "Done", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Done", fontWeight = FontWeight.Bold)
            }
        }

        val spacingStyleColors = StudioStyleTheme.colors
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(SpacingSubMode.LETTER, "Letter Spacing", "spacing_mode_letter_chip"),
                Triple(SpacingSubMode.WORD, "Word Spacing", "spacing_mode_word_chip")
            ).forEach { (mode, label, tag) ->
                val selected = spacingMode == mode
                val tint = spacingStyleColors.ink
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .neumorphicRaised(
                            cornerRadius = 12.dp,
                            surfaceOverride = if (selected) {
                                spacingStyleColors.minimalistPrimary.copy(alpha = if (spacingStyleColors.isDark) 0.22f else 0.14f)
                            } else {
                                spacingStyleColors.neuSurface
                            },
                            selectedBorderColor = if (selected) {
                                spacingStyleColors.minimalistPrimary.copy(alpha = 0.72f)
                            } else {
                                spacingStyleColors.glassBorderSubtle
                            },
                            borderWidth = 1.dp
                        )
                        .clickable { spacingMode = mode }
                        .minimumInteractiveComponentSize()
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag(tag),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = tint,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        when (spacingMode) {
            SpacingSubMode.LETTER -> {
                InfiniteSlider(
                    value = activeStyle.letterSpacing,
                    onValueChange = { newVal ->
                        onUpdateTextLayerTransient { it.copy(letterSpacing = newVal) }
                    },
                    onValueChangeFinished = onEndTransaction,
                    label = "Letter Spacing",
                    minValue = -0.04f,
                    maxValue = 2.0f,
                    sensitivityPerFullSwipe = 0.5f,
                    modifier = Modifier.testTag("letter_spacing_slider")
                )
            }
            SpacingSubMode.WORD -> {
                InfiniteSlider(
                    value = activeStyle.wordSpacing,
                    onValueChange = { newVal ->
                        onUpdateTextLayerTransient { it.copy(wordSpacing = newVal) }
                    },
                    onValueChangeFinished = onEndTransaction,
                    label = "Word Spacing",
                    minValue = -10f,
                    maxValue = 50f,
                    sensitivityPerFullSwipe = 20f,
                    modifier = Modifier.testTag("word_spacing_slider")
                )
            }
        }
    }
}

@Composable
fun RotateTransformPanel(
    selectedLayer: EditorLayer?,
    onRotateBy: (Float) -> Unit,
    onSetRotation: (Float) -> Unit,
    onSetScale: (Float) -> Unit,
    onMoveOrder: (Int) -> Unit,
    onDuplicate: () -> Unit,
    onEndTransaction: () -> Unit
) {
    val rotation = selectedLayer?.rotationDeg ?: 0f
    val scale = selectedLayer?.scale ?: 1f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Rotate & Transform", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onDuplicate, modifier = Modifier.testTag("rotate_panel_duplicate_button")) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate Layer")
                }
            }
        }

        // Rotation Slider
        InfiniteSlider(
            value = rotation,
            onValueChange = { newVal ->
                onSetRotation(newVal)
            },
            onValueChangeFinished = onEndTransaction,
            label = "Rotation",
            wrapPeriod = 360f,
            sensitivityPerFullSwipe = 180f,
            modifier = Modifier.testTag("rotate_slider")
        )

        // Scale Slider
        InfiniteSlider(
            value = scale,
            onValueChange = { newVal ->
                onSetScale(newVal)
            },
            onValueChangeFinished = onEndTransaction,
            label = "Scale",
            minValue = 0.002f,
            maxValue = 50f,
            sensitivityPerFullSwipe = 2f,
            modifier = Modifier.testTag("scale_slider")
        )

        // Quick rotate buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            OutlinedButton(onClick = { onRotateBy(-90f); onEndTransaction() }, colors = studioOutlinedButtonColors()) {
                Text("-90°")
            }
            OutlinedButton(onClick = { onRotateBy(-15f); onEndTransaction() }, colors = studioOutlinedButtonColors()) {
                Text("-15°")
            }
            OutlinedButton(onClick = { onRotateBy(15f); onEndTransaction() }, colors = studioOutlinedButtonColors()) {
                Text("+15°")
            }
            OutlinedButton(onClick = { onRotateBy(90f); onEndTransaction() }, colors = studioOutlinedButtonColors()) {
                Text("+90°")
            }
        }
    }
}

@Composable
fun PositionToolPanel(
    selectedLayer: EditorLayer?,
    onAlign: (CanvasAlignAction) -> Unit,
    onFlipHorizontal: (String) -> Unit = {},
    onFlipVertical: (String) -> Unit = {},
    onFitToCanvas: () -> Unit = {},
    onFillCanvas: () -> Unit = {}
) {
    val enabled = selectedLayer != null && !selectedLayer.locked
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag("position_tool_panel"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PositionAlignCircleButton(
                action = CanvasAlignAction.LEFT,
                contentDescription = "Align Left",
                testTag = "position_align_left",
                enabled = enabled,
                onClick = { onAlign(CanvasAlignAction.LEFT) }
            )
            PositionAlignCircleButton(
                action = CanvasAlignAction.CENTER_X,
                contentDescription = "Align Horizontal Center",
                testTag = "position_align_center_x",
                enabled = enabled,
                onClick = { onAlign(CanvasAlignAction.CENTER_X) }
            )
            PositionAlignCircleButton(
                action = CanvasAlignAction.RIGHT,
                contentDescription = "Align Right",
                testTag = "position_align_right",
                enabled = enabled,
                onClick = { onAlign(CanvasAlignAction.RIGHT) }
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PositionAlignCircleButton(
                action = CanvasAlignAction.TOP,
                contentDescription = "Align Top",
                testTag = "position_align_top",
                enabled = enabled,
                onClick = { onAlign(CanvasAlignAction.TOP) }
            )
            PositionAlignCircleButton(
                action = CanvasAlignAction.CENTER_Y,
                contentDescription = "Align Vertical Center",
                testTag = "position_align_center_y",
                enabled = enabled,
                onClick = { onAlign(CanvasAlignAction.CENTER_Y) }
            )
            PositionAlignCircleButton(
                action = CanvasAlignAction.BOTTOM,
                contentDescription = "Align Bottom",
                testTag = "position_align_bottom",
                enabled = enabled,
                onClick = { onAlign(CanvasAlignAction.BOTTOM) }
            )
        }

        // Flip H | Flip V | Fit | Fill (moved from Format)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PositionBottomActionItem(
                label = "Flip H",
                selected = selectedLayer?.flipHorizontal == true,
                enabled = enabled,
                tag = "position_flip_h_button",
                modifier = Modifier.weight(1f),
                onClick = { selectedLayer?.let { onFlipHorizontal(it.id) } },
                iconContent = { tint -> PositionFlipHorizontalIcon(tint = tint) }
            )
            PositionBottomActionItem(
                label = "Flip V",
                selected = selectedLayer?.flipVertical == true,
                enabled = enabled,
                tag = "position_flip_v_button",
                modifier = Modifier.weight(1f),
                onClick = { selectedLayer?.let { onFlipVertical(it.id) } },
                iconContent = { tint -> PositionFlipVerticalIcon(tint = tint) }
            )
            PositionBottomActionItem(
                label = "Fit",
                selected = selectedLayer?.fitSnapshot?.mode == "FIT",
                enabled = enabled,
                tag = "position_fit_button",
                modifier = Modifier.weight(1f),
                onClick = onFitToCanvas,
                iconContent = { tint -> PositionFitBoxIcon(tint = tint) }
            )
            PositionBottomActionItem(
                label = "Fill",
                selected = selectedLayer?.fitSnapshot?.mode == "FILL",
                enabled = enabled,
                tag = "position_fill_button",
                modifier = Modifier.weight(1f),
                onClick = onFillCanvas,
                iconContent = { tint -> PositionFillBoxIcon(tint = tint) }
            )
        }
    }
}

@Composable
private fun PositionBottomActionItem(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    iconContent: @Composable (Color) -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    val tint = if (enabled) styleColors.ink else styleColors.ink.copy(alpha = 0.35f)
    val tileMod = if (selected) {
        modifier.neumorphicRaised(
            cornerRadius = 12.dp,
            surfaceOverride = styleColors.minimalistPrimary.copy(alpha = if (styleColors.isDark) 0.22f else 0.14f),
            selectedBorderColor = styleColors.minimalistPrimary.copy(alpha = 0.70f)
        )
    } else {
        modifier.neumorphicRaised(cornerRadius = 12.dp)
    }
    Column(
        modifier = tileMod
            .clickable(enabled = enabled, onClick = onClick)
            .minimumInteractiveComponentSize()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .semantics { contentDescription = label }
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        iconContent(tint)
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun PositionFlipHorizontalIcon(tint: Color) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.8.dp.toPx()
        drawLine(
            color = tint,
            start = Offset(w * 0.5f, h * 0.14f),
            end = Offset(w * 0.5f, h * 0.86f),
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )
        val leftTri = Path().apply {
            moveTo(w * 0.12f, h * 0.24f)
            lineTo(w * 0.38f, h * 0.5f)
            lineTo(w * 0.12f, h * 0.76f)
            close()
        }
        drawPath(path = leftTri, color = tint, style = Stroke(width = strokePx, join = StrokeJoin.Round))
        val rightTri = Path().apply {
            moveTo(w * 0.88f, h * 0.24f)
            lineTo(w * 0.62f, h * 0.5f)
            lineTo(w * 0.88f, h * 0.76f)
            close()
        }
        drawPath(path = rightTri, color = tint, style = Stroke(width = strokePx, join = StrokeJoin.Round))
    }
}

@Composable
private fun PositionFlipVerticalIcon(tint: Color) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.8.dp.toPx()
        drawLine(
            color = tint,
            start = Offset(w * 0.14f, h * 0.5f),
            end = Offset(w * 0.86f, h * 0.5f),
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )
        val topTri = Path().apply {
            moveTo(w * 0.24f, h * 0.12f)
            lineTo(w * 0.76f, h * 0.12f)
            lineTo(w * 0.5f, h * 0.38f)
            close()
        }
        drawPath(path = topTri, color = tint, style = Stroke(width = strokePx, join = StrokeJoin.Round))
        val botTri = Path().apply {
            moveTo(w * 0.24f, h * 0.88f)
            lineTo(w * 0.76f, h * 0.88f)
            lineTo(w * 0.5f, h * 0.62f)
            close()
        }
        drawPath(path = botTri, color = tint, style = Stroke(width = strokePx, join = StrokeJoin.Round))
    }
}

@Composable
private fun PositionFitBoxIcon(tint: Color) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.8.dp.toPx()
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.12f, h * 0.20f),
            size = Size(w * 0.76f, h * 0.60f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = strokePx)
        )
        drawRect(
            color = tint.copy(alpha = 0.38f),
            topLeft = Offset(w * 0.28f, h * 0.23f),
            size = Size(w * 0.44f, h * 0.54f)
        )
    }
}

@Composable
private fun PositionFillBoxIcon(tint: Color) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val strokePx = 1.8.dp.toPx()
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.12f, h * 0.20f),
            size = Size(w * 0.76f, h * 0.60f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = strokePx)
        )
        drawRect(
            color = tint.copy(alpha = 0.42f),
            topLeft = Offset(w * 0.16f, h * 0.24f),
            size = Size(w * 0.68f, h * 0.52f)
        )
    }
}

@Composable
private fun PositionAlignCircleButton(
    action: CanvasAlignAction,
    contentDescription: String,
    testTag: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val styleColors = StudioStyleTheme.colors
    val iconTint = if (enabled) styleColors.ink else styleColors.ink.copy(alpha = 0.35f)
    Box(
        modifier = Modifier
            .size(54.dp)
            .neumorphicRaised(cornerRadius = 27.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(26.dp)) {
                val w = size.width
                val h = size.height
                val strokePx = 2.4.dp.toPx()
                val headPx = 4.8.dp.toPx()

                fun drawArrowH(xStart: Float, xTip: Float, y: Float) {
                    drawLine(
                        color = iconTint,
                        start = Offset(xStart, y),
                        end = Offset(xTip, y),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round
                    )
                    val dir = if (xTip > xStart) -1f else 1f
                    val path = Path().apply {
                        moveTo(xTip + dir * headPx, y - headPx * 0.85f)
                        lineTo(xTip, y)
                        lineTo(xTip + dir * headPx, y + headPx * 0.85f)
                    }
                    drawPath(
                        path = path,
                        color = iconTint,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                fun drawArrowV(x: Float, yStart: Float, yTip: Float) {
                    drawLine(
                        color = iconTint,
                        start = Offset(x, yStart),
                        end = Offset(x, yTip),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round
                    )
                    val dir = if (yTip > yStart) -1f else 1f
                    val path = Path().apply {
                        moveTo(x - headPx * 0.85f, yTip + dir * headPx)
                        lineTo(x, yTip)
                        lineTo(x + headPx * 0.85f, yTip + dir * headPx)
                    }
                    drawPath(
                        path = path,
                        color = iconTint,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                when (action) {
                    CanvasAlignAction.LEFT -> {
                        val barX = w * 0.14f
                        drawLine(iconTint, Offset(barX, h * 0.16f), Offset(barX, h * 0.84f), strokePx, StrokeCap.Round)
                        drawArrowH(w * 0.86f, barX + strokePx * 1.4f, h * 0.5f)
                    }
                    CanvasAlignAction.CENTER_X -> {
                        val midX = w * 0.5f
                        drawLine(iconTint, Offset(midX, h * 0.14f), Offset(midX, h * 0.86f), strokePx, StrokeCap.Round)
                        drawArrowH(w * 0.06f, midX - strokePx * 1.3f, h * 0.5f)
                        drawArrowH(w * 0.94f, midX + strokePx * 1.3f, h * 0.5f)
                    }
                    CanvasAlignAction.RIGHT -> {
                        val barX = w * 0.86f
                        drawLine(iconTint, Offset(barX, h * 0.16f), Offset(barX, h * 0.84f), strokePx, StrokeCap.Round)
                        drawArrowH(w * 0.14f, barX - strokePx * 1.4f, h * 0.5f)
                    }
                    CanvasAlignAction.TOP -> {
                        val barY = h * 0.14f
                        drawLine(iconTint, Offset(w * 0.16f, barY), Offset(w * 0.84f, barY), strokePx, StrokeCap.Round)
                        drawArrowV(w * 0.5f, h * 0.86f, barY + strokePx * 1.4f)
                    }
                    CanvasAlignAction.CENTER_Y -> {
                        val midY = h * 0.5f
                        drawLine(iconTint, Offset(w * 0.14f, midY), Offset(w * 0.86f, midY), strokePx, StrokeCap.Round)
                        drawArrowV(w * 0.5f, h * 0.06f, midY - strokePx * 1.3f)
                        drawArrowV(w * 0.5f, h * 0.94f, midY + strokePx * 1.3f)
                    }
                    CanvasAlignAction.BOTTOM -> {
                        val barY = h * 0.86f
                        drawLine(iconTint, Offset(w * 0.16f, barY), Offset(w * 0.84f, barY), strokePx, StrokeCap.Round)
                        drawArrowV(w * 0.5f, h * 0.14f, barY - strokePx * 1.4f)
                    }
                }
            }
        }
    }
}

@Composable
fun StretchToolPanel(
    selectedLayer: EditorLayer? = null,
    stretchLocked: Boolean = false,
    canUndo: Boolean = false,
    canRedo: Boolean = false,
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
    onReset: () -> Unit = {}
) {
    val sx = selectedLayer?.stretchX ?: 1f
    val sy = selectedLayer?.stretchY ?: 1f
    val enabled = selectedLayer != null && !selectedLayer.locked && !stretchLocked
    val hasStretchChanged = enabled &&
        (kotlin.math.abs(sx - 1f) > 0.005f || kotlin.math.abs(sy - 1f) > 0.005f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("stretch_tool_panel"),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onUndo,
            enabled = canUndo,
            shape = RoundedCornerShape(999.dp),
            colors = studioOutlinedButtonColors(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("stretch_undo_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Undo,
                contentDescription = "Undo Stretch",
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text("Undo", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }

        OutlinedButton(
            onClick = onRedo,
            enabled = canRedo,
            shape = RoundedCornerShape(999.dp),
            colors = studioOutlinedButtonColors(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("stretch_redo_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Redo,
                contentDescription = "Redo Stretch",
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text("Redo", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }

        OutlinedButton(
            onClick = onReset,
            enabled = hasStretchChanged,
            shape = RoundedCornerShape(999.dp),
            colors = studioOutlinedButtonColors(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("stretch_reset_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Replay,
                contentDescription = "Reset Stretch",
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text("Reset", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}




