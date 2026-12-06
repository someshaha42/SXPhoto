package com.example.ui.components

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.ImageCropRect
import com.example.ui.ExportCropSessionState
import com.example.ui.ExportFeedbackState
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAtmosphericBackground
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import com.example.ui.theme.studioOutlinedButtonColors

@Composable
fun ExportCropOverlay(
    cropSessionState: ExportCropSessionState,
    exportFeedback: ExportFeedbackState,
    onCancel: () -> Unit,
    onSaveCropped: (ImageCropRect) -> Unit,
    onPreviewCropped: suspend (ImageCropRect) -> Bitmap? = { null },
    onShareCropped: (ImageCropRect) -> Unit = onSaveCropped
) {
    val isExporting = exportFeedback is ExportFeedbackState.Exporting
    BackHandler {
        if (!isExporting) {
            onCancel()
        }
    }

    var isPreviewOpen by remember { mutableStateOf(false) }
    var previewCropRect by remember { mutableStateOf<ImageCropRect?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isPreviewLoading by remember { mutableStateOf(false) }
    var previewRequestToken by remember { mutableStateOf(0) }

    LaunchedEffect(isPreviewOpen, previewRequestToken) {
        val targetRect = previewCropRect
        if (!isPreviewOpen || targetRect == null) {
            previewBitmap = null
            isPreviewLoading = false
            return@LaunchedEffect
        }
        isPreviewLoading = true
        previewBitmap = null
        val rendered = onPreviewCropped(targetRect)
        if (isPreviewOpen) {
            previewBitmap = rendered
            isPreviewLoading = false
        }
    }

    Surface(
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxSize()
            .testTag("export_crop_overlay")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            StudioAtmosphericBackground {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    when (cropSessionState) {
                    ExportCropSessionState.Idle -> Unit
                    ExportCropSessionState.Preparing -> {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = MinimalistRoyalBlue)
                                Text(
                                    text = "Detecting export area...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .glassSurface(shape = RoundedCornerShape(999.dp), elevated = true)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("export_crop_bottom_bar"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onCancel,
                                shape = RoundedCornerShape(999.dp),
                                colors = studioOutlinedButtonColors(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("export_crop_cancel_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancel", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cancel", fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "Crop Area",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.width(84.dp))
                        }
                    }

                    is ExportCropSessionState.Error -> {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(cropSessionState.message, color = StudioStyleTheme.colors.ink)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .glassSurface(shape = RoundedCornerShape(999.dp), elevated = true)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("export_crop_bottom_bar"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onCancel,
                                shape = RoundedCornerShape(999.dp),
                                colors = studioOutlinedButtonColors(),
                                modifier = Modifier.testTag("export_crop_cancel_button")
                            ) {
                                Text("Cancel", fontWeight = FontWeight.Bold)
                            }
                            Text("Crop Error", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.width(64.dp))
                        }
                    }

                    is ExportCropSessionState.Ready -> {
                        val session = cropSessionState.session
                        var frame by remember(session) { mutableStateOf(session.initialAutoCropNorm) }
                        var imgScale by remember(session) { mutableFloatStateOf(1f) }
                        var panXNorm by remember(session) { mutableFloatStateOf(0f) }
                        var panYNorm by remember(session) { mutableFloatStateOf(0f) }
                        var boxW by remember { mutableFloatStateOf(300f) }
                        var boxH by remember { mutableFloatStateOf(300f) }

                        val imgRatio = remember(session) {
                            session.sceneBitmap.width.coerceAtLeast(1).toFloat() /
                                session.sceneBitmap.height.coerceAtLeast(1).toFloat()
                        }
                        val sceneImageBitmap = remember(session) { session.sceneBitmap.asImageBitmap() }

                        fun computeFinalCropRect(): ImageCropRect {
                            val invScale = 1f / imgScale.coerceIn(0.25f, 12f)
                            val origLeft = (0.5f + (frame.left - 0.5f - panXNorm) * invScale).coerceIn(-4f, 4.99f)
                            val origTop = (0.5f + (frame.top - 0.5f - panYNorm) * invScale).coerceIn(-4f, 4.99f)
                            val origRight = (0.5f + (frame.right - 0.5f - panXNorm) * invScale)
                                .coerceIn(origLeft + 0.005f, 5f)
                            val origBottom = (0.5f + (frame.bottom - 0.5f - panYNorm) * invScale)
                                .coerceIn(origTop + 0.005f, 5f)
                            return ImageCropRect(origLeft, origTop, origRight, origBottom)
                        }

                        // Interactive Direct-Manipulation Crop Box (identical UX to PendingPhotoCropOverlay)
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val availRatio = maxWidth / maxHeight
                            val containerMod = if (availRatio > imgRatio) {
                                Modifier
                                    .fillMaxHeight()
                                    .aspectRatio(imgRatio)
                            } else {
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(imgRatio)
                            }

                            val liveFrame by rememberUpdatedState(frame)

                            Box(
                                modifier = containerMod
                                    .onSizeChanged { sz ->
                                        boxW = sz.width.toFloat().coerceAtLeast(1f)
                                        boxH = sz.height.toFloat().coerceAtLeast(1f)
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(4.dp))
                                        .clipToBounds()
                                        .pointerInput(session) {
                                            val startSlopPx = (viewConfiguration.touchSlop * 0.65f).coerceAtLeast(5f)
                                            awaitEachGesture {
                                                awaitFirstDown(requireUnconsumed = false)
                                                var movingFrame = false
                                                var decided = false
                                                var wasMultiTouch = false
                                                var accumPan = Offset.Zero
                                                do {
                                                    val event = awaitPointerEvent()
                                                    val pressed = event.changes.count { it.pressed }
                                                    if (pressed >= 2) {
                                                        decided = true
                                                        movingFrame = false
                                                        wasMultiTouch = true
                                                        val zoom = event.calculateZoom()
                                                        val pan = event.calculatePan()
                                                        val centroid = event.calculateCentroid(useCurrent = true)
                                                        if (zoom != 1f || pan != Offset.Zero) {
                                                            val w = size.width.coerceAtLeast(1).toFloat()
                                                            val h = size.height.coerceAtLeast(1).toFloat()
                                                            val prevScale = imgScale
                                                            val nextScale = (prevScale * zoom).coerceIn(0.25f, 12f)
                                                            val ratio = nextScale / prevScale.coerceAtLeast(0.01f)
                                                            val cxN = if (centroid != Offset.Unspecified) (centroid.x / w) else 0.5f
                                                            val cyN = if (centroid != Offset.Unspecified) (centroid.y / h) else 0.5f
                                                            val dxN = pan.x / w
                                                            val dyN = pan.y / h
                                                            val maxPan = kotlin.math.max(0.5f, (nextScale - 1f).coerceAtLeast(0f) * 0.5f + 0.5f)
                                                            imgScale = nextScale
                                                            panXNorm = (dxN + (cxN - 0.5f) * (1f - ratio) + panXNorm * ratio)
                                                                .coerceIn(-maxPan, maxPan)
                                                            panYNorm = (dyN + (cyN - 0.5f) * (1f - ratio) + panYNorm * ratio)
                                                                .coerceIn(-maxPan, maxPan)
                                                            event.changes.forEach { it.consume() }
                                                        }
                                                    } else if (pressed == 1) {
                                                        if (wasMultiTouch) {
                                                            continue
                                                        }
                                                        val pan = event.calculatePan()
                                                        if (!decided) {
                                                            accumPan += pan
                                                            if (accumPan.getDistance() >= startSlopPx) {
                                                                decided = true
                                                                val p = event.changes.first().position
                                                                val nx = p.x / size.width.coerceAtLeast(1)
                                                                val ny = p.y / size.height.coerceAtLeast(1)
                                                                val f = liveFrame
                                                                val isFullFree = (f.right - f.left) >= 0.98f && (f.bottom - f.top) >= 0.98f
                                                                val insideFrame = nx in f.left..f.right && ny in f.top..f.bottom
                                                                movingFrame = !isFullFree && insideFrame
                                                                val w = size.width.coerceAtLeast(1)
                                                                val h = size.height.coerceAtLeast(1)
                                                                val dxN = accumPan.x / w
                                                                val dyN = accumPan.y / h
                                                                if (movingFrame) {
                                                                    val fw = f.right - f.left
                                                                    val fh = f.bottom - f.top
                                                                    val nl = (f.left + dxN).coerceIn(0f, (1f - fw).coerceAtLeast(0f))
                                                                    val nt = (f.top + dyN).coerceIn(0f, (1f - fh).coerceAtLeast(0f))
                                                                    frame = ImageCropRect(nl, nt, nl + fw, nt + fh)
                                                                } else if (kotlin.math.abs(imgScale - 1f) > 0.01f) {
                                                                    val maxPan = kotlin.math.max(0.5f, (imgScale - 1f).coerceAtLeast(0f) * 0.5f + 0.5f)
                                                                    panXNorm = (panXNorm + dxN).coerceIn(-maxPan, maxPan)
                                                                    panYNorm = (panYNorm + dyN).coerceIn(-maxPan, maxPan)
                                                                }
                                                                event.changes.forEach { it.consume() }
                                                            }
                                                        } else if (pan != Offset.Zero) {
                                                            val dxN = pan.x / size.width.coerceAtLeast(1)
                                                            val dyN = pan.y / size.height.coerceAtLeast(1)
                                                            if (movingFrame) {
                                                                val f = liveFrame
                                                                val fw = f.right - f.left
                                                                val fh = f.bottom - f.top
                                                                val nl = (f.left + dxN).coerceIn(0f, (1f - fw).coerceAtLeast(0f))
                                                                val nt = (f.top + dyN).coerceIn(0f, (1f - fh).coerceAtLeast(0f))
                                                                frame = ImageCropRect(nl, nt, nl + fw, nt + fh)
                                                            } else if (kotlin.math.abs(imgScale - 1f) > 0.01f) {
                                                                val maxPan = kotlin.math.max(0.5f, (imgScale - 1f).coerceAtLeast(0f) * 0.5f + 0.5f)
                                                                panXNorm = (panXNorm + dxN).coerceIn(-maxPan, maxPan)
                                                                panYNorm = (panYNorm + dyN).coerceIn(-maxPan, maxPan)
                                                            }
                                                            event.changes.forEach { it.consume() }
                                                        }
                                                    }
                                                } while (event.changes.any { it.pressed })
                                            }
                                        }
                                ) {
                                    // Subtle studio transparency checkerboard ONLY inside pre-save crop viewport
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val cell = 14.dp.toPx().coerceAtLeast(10f)
                                        val cols = (size.width / cell).toInt() + 1
                                        val rows = (size.height / cell).toInt() + 1
                                        for (r in 0..rows) {
                                            for (c in 0..cols) {
                                                val light = (r + c) % 2 == 0
                                                drawRect(
                                                    color = if (light) Color(0xFF1F273D) else Color(0xFF161C2E),
                                                    topLeft = Offset(c * cell, r * cell),
                                                    size = Size(cell, cell)
                                                )
                                            }
                                        }
                                    }

                                    if (!session.sceneBitmap.isRecycled) {
                                        Image(
                                            bitmap = sceneImageBitmap,
                                            contentDescription = "Export crop scene",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    scaleX = imgScale
                                                    scaleY = imgScale
                                                    translationX = panXNorm * boxW
                                                    translationY = panYNorm * boxH
                                                }
                                                .testTag("export_crop_scene_image")
                                        )
                                    }

                                    // Crop Dim Mask + Grid
                                    Canvas(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                    ) {
                                        val l = liveFrame.left * size.width
                                        val t = liveFrame.top * size.height
                                        val r = liveFrame.right * size.width
                                        val b = liveFrame.bottom * size.height
                                        val cw = (r - l).coerceAtLeast(1f)
                                        val ch = (b - t).coerceAtLeast(1f)

                                        drawRect(Color.Black.copy(alpha = 0.62f))
                                        drawRect(
                                            color = Color.Transparent,
                                            topLeft = Offset(l, t),
                                            size = Size(cw, ch),
                                            blendMode = BlendMode.Clear
                                        )
                                        drawRect(
                                            color = Color.White,
                                            topLeft = Offset(l, t),
                                            size = Size(cw, ch),
                                            style = Stroke(width = 2.dp.toPx())
                                        )
                                        val gridColor = Color.White.copy(alpha = 0.4f)
                                        for (s in 1..2) {
                                            val gx = l + cw * (s / 3f)
                                            drawLine(gridColor, Offset(gx, t), Offset(gx, b), strokeWidth = 1.dp.toPx())
                                            val gy = t + ch * (s / 3f)
                                            drawLine(gridColor, Offset(l, gy), Offset(r, gy), strokeWidth = 1.dp.toPx())
                                        }
                                    }
                                }

                                val density = LocalDensity.current
                                val lDp = with(density) { (frame.left * boxW).toDp() }
                                val tDp = with(density) { (frame.top * boxH).toDp() }
                                val rDp = with(density) { (frame.right * boxW).toDp() }
                                val bDp = with(density) { (frame.bottom * boxH).toDp() }
                                val cxDp = with(density) { (((frame.left + frame.right) * 0.5f) * boxW).toDp() }
                                val cyDp = with(density) { (((frame.top + frame.bottom) * 0.5f) * boxH).toDp() }

                                ExportCropEdgeHandle(cxDp, tDp, isHorizontal = true, tag = "export_crop_edge_top") { _, dy ->
                                    val cur = liveFrame
                                    frame = cur.copy(top = (cur.top + dy / boxH).coerceIn(0f, cur.bottom - 0.03f))
                                }
                                ExportCropEdgeHandle(cxDp, bDp, isHorizontal = true, tag = "export_crop_edge_bottom") { _, dy ->
                                    val cur = liveFrame
                                    frame = cur.copy(bottom = (cur.bottom + dy / boxH).coerceIn(cur.top + 0.03f, 1f))
                                }
                                ExportCropEdgeHandle(lDp, cyDp, isHorizontal = false, tag = "export_crop_edge_left") { dx, _ ->
                                    val cur = liveFrame
                                    frame = cur.copy(left = (cur.left + dx / boxW).coerceIn(0f, cur.right - 0.03f))
                                }
                                ExportCropEdgeHandle(rDp, cyDp, isHorizontal = false, tag = "export_crop_edge_right") { dx, _ ->
                                    val cur = liveFrame
                                    frame = cur.copy(right = (cur.right + dx / boxW).coerceIn(cur.left + 0.03f, 1f))
                                }

                                ExportCropCornerHandle(lDp, tDp, "export_crop_corner_tl") { dx, dy ->
                                    val cur = liveFrame
                                    frame = cur.copy(
                                        left = (cur.left + dx / boxW).coerceIn(0f, cur.right - 0.03f),
                                        top = (cur.top + dy / boxH).coerceIn(0f, cur.bottom - 0.03f)
                                    )
                                }
                                ExportCropCornerHandle(rDp, tDp, "export_crop_corner_tr") { dx, dy ->
                                    val cur = liveFrame
                                    frame = cur.copy(
                                        right = (cur.right + dx / boxW).coerceIn(cur.left + 0.03f, 1f),
                                        top = (cur.top + dy / boxH).coerceIn(0f, cur.bottom - 0.03f)
                                    )
                                }
                                ExportCropCornerHandle(lDp, bDp, "export_crop_corner_bl") { dx, dy ->
                                    val cur = liveFrame
                                    frame = cur.copy(
                                        left = (cur.left + dx / boxW).coerceIn(0f, cur.right - 0.03f),
                                        bottom = (cur.bottom + dy / boxH).coerceIn(cur.top + 0.03f, 1f)
                                    )
                                }
                                ExportCropCornerHandle(rDp, bDp, "export_crop_corner_br") { dx, dy ->
                                    val cur = liveFrame
                                    frame = cur.copy(
                                        right = (cur.right + dx / boxW).coerceIn(cur.left + 0.03f, 1f),
                                        bottom = (cur.bottom + dy / boxH).coerceIn(cur.top + 0.03f, 1f)
                                    )
                                }
                            }
                        }

                        if (exportFeedback is ExportFeedbackState.Error) {
                            Text(
                                text = exportFeedback.message,
                                color = StudioStyleTheme.colors.ink,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }

                        // Bottom bar: Cancel (left), View pre-save preview (center), Save (right)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .glassSurface(shape = RoundedCornerShape(999.dp), elevated = true)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("export_crop_bottom_bar"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onCancel,
                                enabled = !isExporting,
                                shape = RoundedCornerShape(999.dp),
                                colors = studioOutlinedButtonColors(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("export_crop_cancel_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancel", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Cancel", fontWeight = FontWeight.Bold, maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = {
                                    previewCropRect = computeFinalCropRect()
                                    isPreviewOpen = true
                                    previewRequestToken += 1
                                },
                                enabled = !isExporting,
                                shape = RoundedCornerShape(999.dp),
                                colors = studioOutlinedButtonColors(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("export_crop_view_button")
                            ) {
                                Icon(Icons.Rounded.Visibility, contentDescription = "View", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("View", fontWeight = FontWeight.Bold, maxLines = 1)
                            }

                            Button(
                                onClick = { onSaveCropped(computeFinalCropRect()) },
                                enabled = !isExporting,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MinimalistRoyalBlue,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("export_crop_save_button")
                            ) {
                                if (isExporting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                } else {
                                    Icon(Icons.Rounded.Save, contentDescription = "Save", modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(5.dp))
                                Text(if (isExporting) "Saving..." else "Save", fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

            if (isPreviewOpen && previewCropRect != null && cropSessionState is ExportCropSessionState.Ready) {
                val activeRect = previewCropRect!!
                ExportCropPreviewOverlay(
                    previewBitmap = previewBitmap,
                    isLoading = isPreviewLoading,
                    isExporting = isExporting,
                    onBack = {
                        if (!isExporting) {
                            isPreviewOpen = false
                            previewBitmap = null
                        }
                    },
                    onShare = {
                        if (!isExporting) {
                            onShareCropped(activeRect)
                        }
                    },
                    onSave = {
                        if (!isExporting) {
                            onSaveCropped(activeRect)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun ExportCropPreviewOverlay(
    previewBitmap: Bitmap?,
    isLoading: Boolean,
    isExporting: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    BackHandler(enabled = !isExporting, onBack = onBack)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0E1E))
            .testTag("export_crop_preview_overlay")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(previewBitmap) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 12f)
                        scale = nextScale
                        if (nextScale <= 1.02f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            val maxPanX = (size.width * (nextScale - 1f)) * 0.55f
                            val maxPanY = (size.height * (nextScale - 1f)) * 0.55f
                            offsetX = (offsetX + pan.x).coerceIn(-maxPanX, maxPanX)
                            offsetY = (offsetY + pan.y).coerceIn(-maxPanY, maxPanY)
                        }
                    }
                }
                .pointerInput(previewBitmap) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.25f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            if (isLoading) {
                CircularProgressIndicator(color = MinimalistRoyalBlue)
            } else if (previewBitmap != null && !previewBitmap.isRecycled) {
                val imageBmp = remember(previewBitmap) { previewBitmap.asImageBitmap() }
                Image(
                    bitmap = imageBmp,
                    contentDescription = "Export Preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                        .testTag("export_crop_preview_image")
                )
            }
        }

        // Top-left transparent Back arrow button
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 8.dp, start = 8.dp)
                .size(48.dp)
                .clickable(enabled = !isExporting, onClick = onBack)
                .testTag("export_crop_preview_back_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }

        // Top-right transparent Share button (saves cropped PNG directly & opens system Share sheet)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 8.dp, end = 8.dp)
                .size(48.dp)
                .clickable(enabled = !isExporting, onClick = onShare)
                .testTag("export_crop_preview_share_button"),
            contentAlignment = Alignment.Center
        ) {
            if (isExporting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Share",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Bottom-center Save pill button
        Button(
            onClick = onSave,
            enabled = !isExporting,
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MinimalistRoyalBlue,
                contentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
                .testTag("export_crop_preview_save_button")
        ) {
            if (isExporting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
            } else {
                Icon(Icons.Rounded.Save, contentDescription = "Save", modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text(if (isExporting) "Saving..." else "Save", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun ExportSavedCompletionDialog(
    successState: ExportFeedbackState.Success,
    onDone: () -> Unit,
    onView: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDone,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StudioStyleTheme.colors.ink)
                Text("Saved", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Text(
                text = successState.message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("export_saved_message")
            )
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDone,
                shape = RoundedCornerShape(999.dp),
                colors = studioOutlinedButtonColors(),
                modifier = Modifier.testTag("export_saved_done_button")
            ) {
                Text("Done", fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            Button(
                onClick = onView,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MinimalistRoyalBlue,
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("export_saved_view_button")
            ) {
                Text("View", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun ExportCropEdgeHandle(
    xDp: androidx.compose.ui.unit.Dp,
    yDp: androidx.compose.ui.unit.Dp,
    isHorizontal: Boolean,
    tag: String,
    onDrag: (Float, Float) -> Unit
) {
    Box(
        modifier = Modifier
            .offset(x = xDp - 18.dp, y = yDp - 18.dp)
            .size(36.dp)
            .pointerInput(isHorizontal) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = if (isHorizontal) 24.dp else 6.dp, height = if (isHorizontal) 6.dp else 24.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(StudioEmerald)
                .border(1.5.dp, Color.White, RoundedCornerShape(999.dp))
        )
    }
}

@Composable
private fun ExportCropCornerHandle(
    xDp: androidx.compose.ui.unit.Dp,
    yDp: androidx.compose.ui.unit.Dp,
    tag: String,
    onDrag: (Float, Float) -> Unit
) {
    Box(
        modifier = Modifier
            .offset(x = xDp - 18.dp, y = yDp - 18.dp)
            .size(36.dp)
            .pointerInput(tag) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(StudioEmerald)
                .border(2.dp, Color.White, CircleShape)
        )
    }
}
