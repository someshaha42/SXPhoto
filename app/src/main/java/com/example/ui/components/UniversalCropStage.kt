package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.ImageCropRect
import com.example.ui.theme.StudioEmerald
import kotlin.math.abs
import kotlin.math.max

internal val UniversalCropCheckerDark = Color(0xFF1A1B1F)
internal val UniversalCropCheckerLight = Color(0xFF282A30)

@Stable
class UniversalCropState(
    initialFrame: ImageCropRect = ImageCropRect(),
    val minScale: Float = 0.25f,
    val maxScale: Float = 12f,
    val minCropSpan: Float = 0.03f,
    val clampToUnitBounds: Boolean = true
) {
    var frame by mutableStateOf(initialFrame)
    var imgScale by mutableFloatStateOf(1f)
    var panXNorm by mutableFloatStateOf(0f)
    var panYNorm by mutableFloatStateOf(0f)

    fun reset(toFrame: ImageCropRect = ImageCropRect()) {
        frame = toFrame
        imgScale = 1f
        panXNorm = 0f
        panYNorm = 0f
    }

    fun computeFinalCropRect(): ImageCropRect {
        val invScale = 1f / imgScale.coerceIn(minScale, maxScale)
        return if (clampToUnitBounds) {
            val origLeft = (0.5f + (frame.left - 0.5f - panXNorm) * invScale)
                .coerceIn(0f, (1f - minCropSpan).coerceAtLeast(0f))
            val origTop = (0.5f + (frame.top - 0.5f - panYNorm) * invScale)
                .coerceIn(0f, (1f - minCropSpan).coerceAtLeast(0f))
            val origRight = (0.5f + (frame.right - 0.5f - panXNorm) * invScale)
                .coerceIn((origLeft + minCropSpan).coerceAtMost(1f), 1f)
            val origBottom = (0.5f + (frame.bottom - 0.5f - panYNorm) * invScale)
                .coerceIn((origTop + minCropSpan).coerceAtMost(1f), 1f)
            ImageCropRect(origLeft, origTop, origRight, origBottom).normalized()
        } else {
            val origLeft = (0.5f + (frame.left - 0.5f - panXNorm) * invScale).coerceIn(-4f, 4.99f)
            val origTop = (0.5f + (frame.top - 0.5f - panYNorm) * invScale).coerceIn(-4f, 4.99f)
            val origRight = (0.5f + (frame.right - 0.5f - panXNorm) * invScale)
                .coerceIn(origLeft + 0.005f, 5f)
            val origBottom = (0.5f + (frame.bottom - 0.5f - panYNorm) * invScale)
                .coerceIn(origTop + 0.005f, 5f)
            ImageCropRect(origLeft, origTop, origRight, origBottom)
        }
    }
}

@Composable
fun rememberUniversalCropState(
    key: Any?,
    initialFrame: ImageCropRect = ImageCropRect(),
    minScale: Float = 0.25f,
    maxScale: Float = 12f,
    minCropSpan: Float = 0.03f,
    clampToUnitBounds: Boolean = true
): UniversalCropState {
    return remember(key) {
        UniversalCropState(
            initialFrame = initialFrame,
            minScale = minScale,
            maxScale = maxScale,
            minCropSpan = minCropSpan,
            clampToUnitBounds = clampToUnitBounds
        )
    }
}

/**
 * Full-screen dark transparency checkerboard shared across Eraser and all Crop workspaces.
 */
@Composable
fun CropWorkspaceBackdrop(
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(UniversalCropCheckerDark)
    ) {
        val tilePx = 15.dp.toPx().coerceAtLeast(10f)
        val cols = (size.width / tilePx).toInt() + 1
        val rows = (size.height / tilePx).toInt() + 1
        for (r in 0..rows) {
            for (c in 0..cols) {
                if ((r + c) % 2 == 1) {
                    drawRect(
                        color = UniversalCropCheckerLight,
                        topLeft = Offset(c * tilePx, r * tilePx),
                        size = Size(tilePx, tilePx)
                    )
                }
            }
        }
    }
}

/**
 * Shared direct-manipulation Crop Viewport used identically by:
 * - Photo Import Crop (`PendingPhotoCropOverlay`)
 * - Full-Screen Layer Crop Workspace (`LayerCropWorkspaceOverlay`)
 * - Pre-Save / Export Crop (`ExportCropOverlay`)
 *
 * Features 4 emerald corner dots, 4 emerald single-edge bars, rule-of-thirds grid,
 * 1-finger move-frame inside selection, and centroid-anchored 2-finger pinch-zoom & pan.
 */
@Composable
fun UniversalCropViewport(
    state: UniversalCropState,
    bitmap: Bitmap?,
    contentDescription: String,
    tagPrefix: String,
    sceneImageTag: String,
    gestureKey: Any? = bitmap,
    modifier: Modifier = Modifier
) {
    var boxW by remember { mutableFloatStateOf(300f) }
    var boxH by remember { mutableFloatStateOf(300f) }

    val imgRatio = remember(bitmap) {
        if (bitmap != null && !bitmap.isRecycled) {
            bitmap.width.coerceAtLeast(1).toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
        } else {
            1f
        }
    }
    val imageBitmap: ImageBitmap? = remember(bitmap) {
        if (bitmap != null && !bitmap.isRecycled) bitmap.asImageBitmap() else null
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        val availRatio = maxWidth / maxHeight.coerceAtLeast(1.dp)
        val containerMod = if (availRatio > imgRatio) {
            Modifier
                .fillMaxHeight()
                .aspectRatio(imgRatio)
        } else {
            Modifier
                .fillMaxWidth()
                .aspectRatio(imgRatio)
        }

        val liveState by rememberUpdatedState(state)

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
                    .pointerInput(gestureKey, state) {
                        val startSlopPx = (viewConfiguration.touchSlop * 0.65f).coerceAtLeast(5f)
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var movingFrame = false
                            var decided = false
                            var wasMultiTouch = false
                            var accumPan = Offset.Zero
                            var activeSingleId = down.id
                            var prevPinchIds = emptySet<PointerId>()
                            var prevPinchCentroid: Offset? = null
                            var prevPinchSpan: Float? = null
                            do {
                                val event = awaitPointerEvent()
                                val pressedChanges = event.changes.filter { it.pressed }
                                val pressed = pressedChanges.size
                                val curState = liveState
                                if (pressed >= 2) {
                                    decided = true
                                    movingFrame = false
                                    wasMultiTouch = true
                                    val curIds = pressedChanges.mapTo(HashSet()) { it.id }
                                    var sumX = 0f
                                    var sumY = 0f
                                    for (ch in pressedChanges) {
                                        sumX += ch.position.x
                                        sumY += ch.position.y
                                    }
                                    val curCentroid = Offset(sumX / pressed, sumY / pressed)
                                    val curSpan = if (pressed == 2) {
                                        (pressedChanges[0].position - pressedChanges[1].position).getDistance()
                                    } else {
                                        var rSum = 0f
                                        for (ch in pressedChanges) {
                                            rSum += (ch.position - curCentroid).getDistance()
                                        }
                                        rSum / pressed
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
                                        if (zoom != 1f || pan != Offset.Zero) {
                                            val w = size.width.coerceAtLeast(1).toFloat()
                                            val h = size.height.coerceAtLeast(1).toFloat()
                                            val prevScale = curState.imgScale.coerceAtLeast(0.01f)
                                            val nextScale = (prevScale * zoom).coerceIn(curState.minScale, curState.maxScale)
                                            val ratio = nextScale / prevScale
                                            val cxPrevN = oldCentroid.x / w
                                            val cyPrevN = oldCentroid.y / h
                                            val dxN = pan.x / w
                                            val dyN = pan.y / h
                                            val maxPan = if (curState.clampToUnitBounds && nextScale >= 1f) {
                                                max(0.5f, (nextScale - 1f) * 0.5f)
                                            } else {
                                                max(0.5f, abs(nextScale - 1f) * 0.5f + 0.5f)
                                            }
                                            curState.imgScale = nextScale
                                            curState.panXNorm = ((curState.panXNorm - (cxPrevN - 0.5f)) * ratio + (cxPrevN - 0.5f) + dxN)
                                                .coerceIn(-maxPan, maxPan)
                                            curState.panYNorm = ((curState.panYNorm - (cyPrevN - 0.5f)) * ratio + (cyPrevN - 0.5f) + dyN)
                                                .coerceIn(-maxPan, maxPan)
                                        }
                                        prevPinchCentroid = curCentroid
                                        prevPinchSpan = curSpan
                                    }
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else if (pressed == 1) {
                                    prevPinchIds = emptySet()
                                    prevPinchCentroid = null
                                    prevPinchSpan = null
                                    val single = pressedChanges.first()
                                    if (wasMultiTouch) {
                                        wasMultiTouch = false
                                        activeSingleId = single.id
                                        decided = false
                                        movingFrame = false
                                        accumPan = Offset.Zero
                                        continue
                                    }
                                    if (single.id != activeSingleId) {
                                        activeSingleId = single.id
                                        accumPan = Offset.Zero
                                        continue
                                    }
                                    val pan = single.position - single.previousPosition
                                    if (!decided) {
                                        accumPan += pan
                                        if (accumPan.getDistance() >= startSlopPx) {
                                            decided = true
                                            val p = single.position
                                            val nx = p.x / size.width.coerceAtLeast(1)
                                            val ny = p.y / size.height.coerceAtLeast(1)
                                            val f = curState.frame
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
                                                curState.frame = ImageCropRect(nl, nt, nl + fw, nt + fh)
                                            } else if (abs(curState.imgScale - 1f) > 0.01f) {
                                                val maxPan = if (curState.clampToUnitBounds && curState.imgScale >= 1f) {
                                                    max(0.5f, (curState.imgScale - 1f) * 0.5f)
                                                } else {
                                                    max(0.5f, abs(curState.imgScale - 1f) * 0.5f + 0.5f)
                                                }
                                                curState.panXNorm = (curState.panXNorm + dxN).coerceIn(-maxPan, maxPan)
                                                curState.panYNorm = (curState.panYNorm + dyN).coerceIn(-maxPan, maxPan)
                                            }
                                            single.consume()
                                        }
                                    } else if (pan != Offset.Zero) {
                                        val dxN = pan.x / size.width.coerceAtLeast(1)
                                        val dyN = pan.y / size.height.coerceAtLeast(1)
                                        if (movingFrame) {
                                            val f = curState.frame
                                            val fw = f.right - f.left
                                            val fh = f.bottom - f.top
                                            val nl = (f.left + dxN).coerceIn(0f, (1f - fw).coerceAtLeast(0f))
                                            val nt = (f.top + dyN).coerceIn(0f, (1f - fh).coerceAtLeast(0f))
                                            curState.frame = ImageCropRect(nl, nt, nl + fw, nt + fh)
                                        } else if (abs(curState.imgScale - 1f) > 0.01f) {
                                            val maxPan = if (curState.clampToUnitBounds && curState.imgScale >= 1f) {
                                                max(0.5f, (curState.imgScale - 1f) * 0.5f)
                                            } else {
                                                max(0.5f, abs(curState.imgScale - 1f) * 0.5f + 0.5f)
                                            }
                                            curState.panXNorm = (curState.panXNorm + dxN).coerceIn(-maxPan, maxPan)
                                            curState.panYNorm = (curState.panYNorm + dyN).coerceIn(-maxPan, maxPan)
                                        }
                                        single.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            ) {
                if (imageBitmap != null) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = state.imgScale
                                scaleY = state.imgScale
                                translationX = state.panXNorm * boxW
                                translationY = state.panYNorm * boxH
                            }
                            .testTag(sceneImageTag)
                    )
                }

                // Crop Dim Mask + White Border + Rule-of-Thirds Grid
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                ) {
                    val f = liveState.frame
                    val l = f.left * size.width
                    val t = f.top * size.height
                    val r = f.right * size.width
                    val b = f.bottom * size.height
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
            val f = state.frame
            val minSpan = state.minCropSpan
            val lDp = with(density) { (f.left * boxW).toDp() }
            val tDp = with(density) { (f.top * boxH).toDp() }
            val rDp = with(density) { (f.right * boxW).toDp() }
            val bDp = with(density) { (f.bottom * boxH).toDp() }
            val cxDp = with(density) { (((f.left + f.right) * 0.5f) * boxW).toDp() }
            val cyDp = with(density) { (((f.top + f.bottom) * 0.5f) * boxH).toDp() }

            // 4 Side Edge Bars (single-edge crop)
            UniversalCropEdgeHandle(cxDp, tDp, isHorizontal = true, tag = "${tagPrefix}_edge_top") { _, dy ->
                val cur = liveState.frame
                liveState.frame = cur.copy(top = (cur.top + dy / boxH).coerceIn(0f, cur.bottom - minSpan))
            }
            UniversalCropEdgeHandle(cxDp, bDp, isHorizontal = true, tag = "${tagPrefix}_edge_bottom") { _, dy ->
                val cur = liveState.frame
                liveState.frame = cur.copy(bottom = (cur.bottom + dy / boxH).coerceIn(cur.top + minSpan, 1f))
            }
            UniversalCropEdgeHandle(lDp, cyDp, isHorizontal = false, tag = "${tagPrefix}_edge_left") { dx, _ ->
                val cur = liveState.frame
                liveState.frame = cur.copy(left = (cur.left + dx / boxW).coerceIn(0f, cur.right - minSpan))
            }
            UniversalCropEdgeHandle(rDp, cyDp, isHorizontal = false, tag = "${tagPrefix}_edge_right") { dx, _ ->
                val cur = liveState.frame
                liveState.frame = cur.copy(right = (cur.right + dx / boxW).coerceIn(cur.left + minSpan, 1f))
            }

            // 4 Corner Dots (free corner crop resize)
            UniversalCropCornerHandle(lDp, tDp, "${tagPrefix}_corner_tl") { dx, dy ->
                val cur = liveState.frame
                liveState.frame = cur.copy(
                    left = (cur.left + dx / boxW).coerceIn(0f, cur.right - minSpan),
                    top = (cur.top + dy / boxH).coerceIn(0f, cur.bottom - minSpan)
                )
            }
            UniversalCropCornerHandle(rDp, tDp, "${tagPrefix}_corner_tr") { dx, dy ->
                val cur = liveState.frame
                liveState.frame = cur.copy(
                    right = (cur.right + dx / boxW).coerceIn(cur.left + minSpan, 1f),
                    top = (cur.top + dy / boxH).coerceIn(0f, cur.bottom - minSpan)
                )
            }
            UniversalCropCornerHandle(lDp, bDp, "${tagPrefix}_corner_bl") { dx, dy ->
                val cur = liveState.frame
                liveState.frame = cur.copy(
                    left = (cur.left + dx / boxW).coerceIn(0f, cur.right - minSpan),
                    bottom = (cur.bottom + dy / boxH).coerceIn(cur.top + minSpan, 1f)
                )
            }
            UniversalCropCornerHandle(rDp, bDp, "${tagPrefix}_corner_br") { dx, dy ->
                val cur = liveState.frame
                liveState.frame = cur.copy(
                    right = (cur.right + dx / boxW).coerceIn(cur.left + minSpan, 1f),
                    bottom = (cur.bottom + dy / boxH).coerceIn(cur.top + minSpan, 1f)
                )
            }
        }
    }
}

@Composable
private fun UniversalCropEdgeHandle(
    xDp: Dp,
    yDp: Dp,
    isHorizontal: Boolean,
    tag: String,
    onDrag: (Float, Float) -> Unit
) {
    Box(
        modifier = Modifier
            .offset(x = xDp - 24.dp, y = yDp - 24.dp)
            .size(48.dp)
            .pointerInput(isHorizontal, tag) {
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
private fun UniversalCropCornerHandle(
    xDp: Dp,
    yDp: Dp,
    tag: String,
    onDrag: (Float, Float) -> Unit
) {
    Box(
        modifier = Modifier
            .offset(x = xDp - 24.dp, y = yDp - 24.dp)
            .size(48.dp)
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
