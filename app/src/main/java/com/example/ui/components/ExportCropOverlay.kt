package com.example.ui.components

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.ImageCropRect
import com.example.ui.ExportCropSessionState
import com.example.ui.ExportFeedbackState
import com.example.ui.theme.MinimalistRoyalBlue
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
            CropWorkspaceBackdrop(modifier = Modifier.fillMaxSize())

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
                                    color = Color.White.copy(alpha = 0.92f)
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
                                color = StudioStyleTheme.colors.ink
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
                            Text(cropSessionState.message, color = Color.White)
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
                            Text("Crop Error", fontWeight = FontWeight.Bold, color = StudioStyleTheme.colors.ink)
                            Spacer(Modifier.width(64.dp))
                        }
                    }

                    is ExportCropSessionState.Ready -> {
                        val session = cropSessionState.session
                        val cropState = rememberUniversalCropState(
                            key = session,
                            initialFrame = session.initialAutoCropNorm,
                            minScale = 0.25f,
                            maxScale = 12f,
                            minCropSpan = 0.03f,
                            clampToUnitBounds = false
                        )

                        UniversalCropViewport(
                            state = cropState,
                            bitmap = session.sceneBitmap,
                            contentDescription = "Export crop scene",
                            tagPrefix = "export_crop",
                            sceneImageTag = "export_crop_scene_image",
                            gestureKey = session,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )

                        if (exportFeedback is ExportFeedbackState.Error) {
                            Text(
                                text = exportFeedback.message,
                                color = Color.White,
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
                                    previewCropRect = cropState.computeFinalCropRect()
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
                                onClick = { onSaveCropped(cropState.computeFinalCropRect()) },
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
            .testTag("export_crop_preview_overlay")
    ) {
        CropWorkspaceBackdrop(modifier = Modifier.fillMaxSize())

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(previewBitmap) {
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
                .pointerInput(previewBitmap) {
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
