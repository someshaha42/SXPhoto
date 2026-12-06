package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.compat.rememberDeviceEnvironment
import com.example.data.SavedMediaItem
import com.example.ui.theme.CheckerDark1
import com.example.ui.theme.CheckerDark2
import com.example.ui.theme.StudioAtmosphericBackground
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import com.example.ui.theme.neumorphicRaised
import com.example.ui.theme.neumorphicRecessed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun SavedMediaScreen(
    items: List<SavedMediaItem>,
    onRefresh: () -> Unit,
    onNavigateBack: () -> Unit,
    onShareItem: (SavedMediaItem) -> Unit
) {
    var inspectedItemId by remember { mutableStateOf<String?>(null) }
    val inspectedItem = remember(items, inspectedItemId) {
        inspectedItemId?.let { id -> items.firstOrNull { it.id == id } }
    }

    LaunchedEffect(Unit) {
        onRefresh()
    }

    if (inspectedItem != null) {
        SavedMediaInspector(
            item = inspectedItem,
            onClose = { inspectedItemId = null },
            onShare = { onShareItem(inspectedItem) }
        )
        return
    }

    StudioAtmosphericBackground {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = Color.Transparent,
            topBar = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassSurface(
                            shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                            elevated = false
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IconButton(
                                onClick = onNavigateBack,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .neumorphicRaised(cornerRadius = 22.dp)
                                    .testTag("saved_media_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back"
                                )
                            }
                            Text(
                                text = "Saved Media",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .neumorphicRecessed(cornerRadius = 12.dp)
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "${items.size}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding()
                    .testTag("saved_media_screen"),
                contentAlignment = Alignment.TopCenter
            ) {
                val deviceEnv = rememberDeviceEnvironment(maxWidth.value, maxHeight.value)
                if (items.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 420.dp)
                                .glassSurface(shape = RoundedCornerShape(24.dp), elevated = true)
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .neumorphicRaised(cornerRadius = 34.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PermMedia,
                                    contentDescription = null,
                                    tint = StudioStyleTheme.colors.ink,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Spacer(modifier = Modifier.size(14.dp))
                            Text(
                                text = "No saved media yet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Save or export an image from the editor to view it here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = deviceEnv.recommendedMaxContentWidth)
                            .testTag("saved_media_list"),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                            SavedMediaListCard(
                                index = index,
                                item = item,
                                onClick = { inspectedItemId = item.id }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedMediaListCard(
    index: Int,
    item: SavedMediaItem,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val thumbBmp by produceState<Bitmap?>(initialValue = null, item.id) {
        value = decodeSavedMediaBitmap(context, item, maxDim = 280)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .neumorphicRaised(cornerRadius = 20.dp)
            .clickable(onClick = onClick)
            .testTag("saved_media_item_$index")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .neumorphicRecessed(cornerRadius = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    CheckerboardBackground()
                    thumbBmp?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = item.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.width} × ${item.height} px • ${item.formatLabel}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (item.sizeBytes > 0L) {
                    Box(
                        modifier = Modifier
                            .glassSurface(shape = RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = formatByteSize(item.sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioStyleTheme.colors.ink
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SavedMediaInspector(
    item: SavedMediaItem,
    onClose: () -> Unit,
    onShare: () -> Unit
) {
    val context = LocalContext.current
    val previewBmp by produceState<Bitmap?>(initialValue = null, item.id) {
        value = decodeSavedMediaBitmap(context, item, maxDim = 2560)
    }

    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offsetX by remember(item.id) { mutableFloatStateOf(0f) }
    var offsetY by remember(item.id) { mutableFloatStateOf(0f) }
    var showMetadata by remember(item.id) { mutableStateOf(false) }

    BackHandler(onBack = onClose)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0E1E))
            .testTag("saved_media_inspector")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(item.id) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var activeSingleId = down.id
                        var wasMultiTouch = false
                        var prevPinchIds = emptySet<PointerId>()
                        var prevPinchCentroid: Offset? = null
                        var prevPinchSpan: Float? = null
                        do {
                            val event = awaitPointerEvent()
                            val pressedChanges = event.changes.filter { it.pressed }
                            val pressedCount = pressedChanges.size
                            if (pressedCount >= 2) {
                                wasMultiTouch = true
                                val curIds = pressedChanges.mapTo(HashSet()) { it.id }
                                var sumX = 0f
                                var sumY = 0f
                                for (ch in pressedChanges) {
                                    sumX += ch.position.x
                                    sumY += ch.position.y
                                }
                                val curCentroid = Offset(sumX / pressedCount, sumY / pressedCount)
                                val curSpan = if (pressedCount == 2) {
                                    (pressedChanges[0].position - pressedChanges[1].position).getDistance()
                                } else {
                                    var rSum = 0f
                                    for (ch in pressedChanges) {
                                        rSum += (ch.position - curCentroid).getDistance()
                                    }
                                    rSum / pressedCount
                                }
                                val oldCentroid = prevPinchCentroid
                                val oldSpan = prevPinchSpan
                                if (prevPinchIds != curIds || oldCentroid == null || oldSpan == null || oldSpan < 10f || curSpan < 10f) {
                                    prevPinchIds = curIds
                                    prevPinchCentroid = curCentroid
                                    prevPinchSpan = curSpan
                                } else {
                                    val zoom = (curSpan / oldSpan).coerceIn(0.6f, 1.65f)
                                    val pan = curCentroid - oldCentroid
                                    val oldScale = scale.coerceAtLeast(1f)
                                    val nextScale = (oldScale * zoom).coerceIn(1f, 12f)
                                    if (nextScale <= 1.02f && zoom < 1f) {
                                        scale = 1f
                                        offsetX = 0f
                                        offsetY = 0f
                                    } else {
                                        val actualRatio = nextScale / oldScale
                                        val focalRelX = oldCentroid.x - size.width * 0.5f
                                        val focalRelY = oldCentroid.y - size.height * 0.5f
                                        val rawOffX = (offsetX - focalRelX) * actualRatio + focalRelX + pan.x
                                        val rawOffY = (offsetY - focalRelY) * actualRatio + focalRelY + pan.y
                                        val maxPanX = (size.width * (nextScale - 1f)) * 0.55f
                                        val maxPanY = (size.height * (nextScale - 1f)) * 0.55f
                                        scale = nextScale
                                        offsetX = rawOffX.coerceIn(-maxPanX, maxPanX)
                                        offsetY = rawOffY.coerceIn(-maxPanY, maxPanY)
                                    }
                                    prevPinchCentroid = curCentroid
                                    prevPinchSpan = curSpan
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (pressedCount == 1) {
                                prevPinchIds = emptySet()
                                prevPinchCentroid = null
                                prevPinchSpan = null
                                val single = pressedChanges.first()
                                if (wasMultiTouch) {
                                    wasMultiTouch = false
                                    activeSingleId = single.id
                                    continue
                                }
                                if (single.id != activeSingleId) {
                                    activeSingleId = single.id
                                    continue
                                }
                                val pan = single.position - single.previousPosition
                                if (scale > 1.02f && pan != Offset.Zero) {
                                    val maxPanX = (size.width * (scale - 1f)) * 0.55f
                                    val maxPanY = (size.height * (scale - 1f)) * 0.55f
                                    offsetX = (offsetX + pan.x).coerceIn(-maxPanX, maxPanX)
                                    offsetY = (offsetY + pan.y).coerceIn(-maxPanY, maxPanY)
                                    single.consume()
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .pointerInput(item.id) {
                    detectTapGestures(
                        onDoubleTap = { tapPos ->
                            if (scale > 1.25f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                val nextScale = 2.5f
                                val actualRatio = nextScale / scale.coerceAtLeast(1f)
                                val focalRelX = tapPos.x - size.width * 0.5f
                                val focalRelY = tapPos.y - size.height * 0.5f
                                val maxPanX = (size.width * (nextScale - 1f)) * 0.55f
                                val maxPanY = (size.height * (nextScale - 1f)) * 0.55f
                                scale = nextScale
                                offsetX = ((offsetX - focalRelX) * actualRatio + focalRelX).coerceIn(-maxPanX, maxPanX)
                                offsetY = ((offsetY - focalRelY) * actualRatio + focalRelY).coerceIn(-maxPanY, maxPanY)
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            previewBmp?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                        .testTag("saved_media_inspector_image")
                )
            }
        }

        // Top-left transparent Back icon
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 8.dp, start = 8.dp)
                .size(48.dp)
                .clickable(onClick = onClose)
                .testTag("saved_media_inspector_back_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }

        // Top-right corner floating icon row with completely transparent background and no border
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clickable(onClick = onShare)
                    .testTag("saved_media_share_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Share Media",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clickable { showMetadata = !showMetadata }
                    .testTag("saved_media_metadata_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = "Media Metadata",
                    tint = if (showMetadata) StudioAzure else Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        if (showMetadata) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 60.dp, end = 12.dp)
                    .widthIn(min = 210.dp, max = 280.dp)
                    .glassSurface(
                        shape = RoundedCornerShape(18.dp),
                        tintOverride = Color(0xFF151C36).copy(alpha = 0.84f)
                    )
                    .testTag("saved_media_metadata_panel")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetadataRow(
                        label = "Resolution",
                        value = "${item.width} × ${item.height} px",
                        tag = "saved_media_meta_resolution"
                    )
                    MetadataRow(
                        label = "Format",
                        value = item.formatLabel,
                        tag = "saved_media_meta_format"
                    )
                    MetadataRow(
                        label = "Size",
                        value = formatByteSize(item.sizeBytes),
                        tag = "saved_media_meta_size"
                    )
                }
            }
        }
    }
}

@Composable
private fun MetadataRow(
    label: String,
    value: String,
    tag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .testTag(tag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.72f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(
                shadow = Shadow(color = Color.Black.copy(alpha = 0.4f), blurRadius = 2f)
            ),
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
    }
}

@Composable
private fun CheckerboardBackground() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cell = 8.dp.toPx()
        val cols = (size.width / cell).toInt() + 1
        val rows = (size.height / cell).toInt() + 1
        for (r in 0..rows) {
            for (c in 0..cols) {
                drawRect(
                    color = if ((r + c) % 2 == 0) CheckerDark1 else CheckerDark2,
                    topLeft = Offset(c * cell, r * cell),
                    size = Size(cell, cell)
                )
            }
        }
    }
}

private suspend fun decodeSavedMediaBitmap(
    context: Context,
    item: SavedMediaItem,
    maxDim: Int
): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val file = item.filePath?.let(::File)?.takeIf { it.exists() }
        if (file != null) {
            BitmapFactory.decodeFile(file.absolutePath, bounds)
        } else {
            val uriStr = item.contentUriString ?: return@runCatching null
            context.contentResolver.openInputStream(Uri.parse(uriStr))?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sample = 1
        while ((bounds.outWidth / sample) > maxDim * 2 || (bounds.outHeight / sample) > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = sample
        }
        if (file != null) {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } else {
            val uriStr = item.contentUriString ?: return@runCatching null
            context.contentResolver.openInputStream(Uri.parse(uriStr))?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }
    }.getOrNull()
}

fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}
