package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint as AndroidPaint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect as AndroidRect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.HslColorProcessor
import com.example.data.LayerEffectsHelper
import com.example.data.LayerTransformMatrix
import com.example.data.MediaStorageManager
import com.example.draw.DrawEngine
import com.example.draw.DrawToolMode
import com.example.draw.DrawToolState
import com.example.fonts.FontRenderEngine
import com.example.model.EditorLayer
import com.example.model.GroupLayer
import com.example.model.ImageCropRect
import com.example.model.ImageCropShape
import com.example.model.ImageLayer
import com.example.model.LayerBlendMode
import com.example.model.ProjectDocument
import com.example.model.TextLayer
import com.example.ui.StudioViewModel
import com.example.ui.TransformLockState
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAzure
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun EditorCanvasViewport(
    document: ProjectDocument,
    imageBitmaps: Map<String, Bitmap>,
    fontRenderEngine: FontRenderEngine,
    isZoomMode: Boolean,
    isCropMode: Boolean = false,
    isStretchMode: Boolean = false,
    isPositionMode: Boolean = false,
    isEditingFillMedia: Boolean = false,
    isPreviewMirror: Boolean = false,
    isCreatorViewActive: Boolean = false,
    creatorViewMaskColorArgb: Long = 0xFF00FF00L,
    transformLocks: TransformLockState = TransformLockState(),
    snapGuides: com.example.ui.CanvasSnapGuidesState = com.example.ui.CanvasSnapGuidesState(),
    canvasZoom: Float,
    canvasPan: Pair<Float, Float>,
    isEyedropperActive: Boolean,
    draftText: String = "",
    draftTextStyle: TextLayer? = null,
    isDraftTextPreview: Boolean = false,
    onCanvasViewportTransform: (zoomDelta: Float, panDx: Float, panDy: Float) -> Unit,
    onSelectLayer: (String?) -> Unit,
    onLayerTapped: (String) -> Unit = onSelectLayer,
    onLayerDoubleTapped: (String) -> Unit = {},
    onEmptyCanvasTap: () -> Unit = { onSelectLayer(null) },
    onDeleteLayer: (String) -> Unit = {},
    onDuplicateLayer: (String) -> Unit = {},
    onFlipHorizontalLayer: (String) -> Unit = {},
    onTransformLayer: (
        layerId: String,
        dxNorm: Float,
        dyNorm: Float,
        scale: Float,
        rotation: Float,
        stretchX: Float,
        stretchY: Float
    ) -> Unit,
    onPinchZoomAnchored: (
        layerId: String,
        scaleFactor: Float,
        focalRelCanvasXNorm: Float,
        focalRelCanvasYNorm: Float,
        panDxNorm: Float,
        panDyNorm: Float
    ) -> Unit = { id, sc, _, _, dx, dy ->
        onTransformLayer(id, dx, dy, sc, 0f, 1f, 1f)
    },
    onAnchoredStretch: (
        layerId: String,
        signX: Float,
        signY: Float,
        screenLocalDeltaX: Float,
        screenLocalDeltaY: Float,
        boxWpx: Float,
        boxHpx: Float,
        canvasWpx: Float,
        canvasHpx: Float,
        anchorOffsetLocalX: Float,
        anchorOffsetLocalY: Float
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _ -> },
    onTextWidthReflow: (
        layerId: String,
        signX: Float,
        screenLocalDeltaX: Float,
        boxWpx: Float,
        canvasWpx: Float,
        canvasHpx: Float
    ) -> Unit = { _, _, _, _, _, _ -> },
    onTextLetterSpacingDrag: (layerId: String, deltaEm: Float) -> Unit = { _, _ -> },
    onTransformFillMedia: (
        dxRatio: Float,
        dyRatio: Float,
        scaleFactor: Float,
        rotDeltaDeg: Float,
        focalRelLayerXRatio: Float,
        focalRelLayerYRatio: Float
    ) -> Unit = { _, _, _, _, _, _ -> },
    onBeginTransformTransaction: () -> Unit = {},
    onEndTransformTransaction: () -> Unit = {},
    onUpdateCropTransient: ((ImageCropRect) -> ImageCropRect) -> Unit = {},
    onCommitCrop: ((ImageCropRect) -> ImageCropRect) -> Unit = {},
    onEyedropperTap: (normX: Float, normY: Float) -> Unit,
    onCanvasViewportSizeChanged: (Float, Float) -> Unit = { _, _ -> },
    isDrawMode: Boolean = false,
    activeDrawingLayerId: String? = null,
    activeDrawingBitmap: Bitmap? = null,
    activeDrawState: DrawToolState? = null,
    activeDrawStrokePoints: List<DrawEngine.StrokePoint> = emptyList(),
    drawPreviewRevision: Int = 0,
    drawBitmapWidthScale: Float = 1f,
    onDrawStrokeStart: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    onDrawStrokeMove: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    onDrawStrokeEnd: () -> Unit = {},
    onDrawStrokeCancel: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val selectedSet = remember(document.selectionOrder, document.selectedLayerId) {
        document.effectiveSelectionOrder.toSet()
    }
    var canvasBoxWpx by remember { mutableFloatStateOf(300f) }
    var canvasBoxHpx by remember { mutableFloatStateOf(300f) }
    val liveSelectedId by rememberUpdatedState(document.selectedLayerId)
    val liveSelectedLayer by rememberUpdatedState(
        StudioViewModel.findLayerRecursive(document.layers, document.selectedLayerId)
    )
    val liveSelectedSet by rememberUpdatedState(selectedSet)
    val liveLayers by rememberUpdatedState(document.layers)
    val liveCanvasZoom by rememberUpdatedState(canvasZoom)
    val liveLocks by rememberUpdatedState(transformLocks)
    val liveEditingFillMedia by rememberUpdatedState(isEditingFillMedia)
    val liveOnDrawStart by rememberUpdatedState(onDrawStrokeStart)
    val liveOnDrawMove by rememberUpdatedState(onDrawStrokeMove)
    val liveOnDrawEnd by rememberUpdatedState(onDrawStrokeEnd)
    val liveOnDrawCancel by rememberUpdatedState(onDrawStrokeCancel)
    val directTouchState = remember { DirectTouchLayerState() }
    val viewportDensity = LocalDensity.current.density

    CompositionLocalProvider(LocalDirectTouchLayerState provides directTouchState) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .then(if (!isCreatorViewActive || isPreviewMirror) Modifier.clipToBounds() else Modifier)
            .then(
                if (isPreviewMirror) {
                    Modifier
                } else if (isZoomMode) {
                    Modifier
                        .pointerInput(isZoomMode) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                                var totalPan = Offset.Zero
                                var pastSlop = false
                                var childConsumedOrMulti = down.isConsumed || currentEvent.changes.count { it.pressed } >= 2
                                var releasedChange: PointerInputChange? = null
                                while (true) {
                                    val event = awaitPointerEvent(pass = PointerEventPass.Main)
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2 || event.changes.any { it.isConsumed }) {
                                        childConsumedOrMulti = true
                                    }
                                    if (pressedCount == 0) {
                                        val active = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                        if (active != null && !active.isConsumed) {
                                            releasedChange = active
                                        }
                                        break
                                    }
                                    val active = event.changes.firstOrNull { it.id == down.id && it.pressed }
                                        ?: event.changes.firstOrNull { it.pressed }
                                    if (active != null) {
                                        totalPan += (active.position - active.previousPosition)
                                        if (totalPan.getDistance() >= viewConfiguration.touchSlop) {
                                            pastSlop = true
                                        }
                                    }
                                }
                                if (!childConsumedOrMulti && !pastSlop && releasedChange != null) {
                                    releasedChange.consume()
                                    directTouchState.lastTapLayerId = null
                                    onEmptyCanvasTap()
                                }
                            }
                        }
                } else if (!isEyedropperActive && !isDrawMode) {
                    val allowViewportTransform = !isCropMode
                    Modifier
                        // Stage-2 Viewport 2-finger anchor-based pinch-zoom:
                        // Strictly operates ONLY on an object that was ALREADY selected when this gesture started.
                        // Never selects an unselected object on pointer down and never steals identity mid-gesture.
                        .pointerInput(isZoomMode, isEyedropperActive, isCropMode) {
                            if (!allowViewportTransform) return@pointerInput
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                directTouchState.beginNewGestureSession(
                                    selectedId = liveSelectedId,
                                    selectedSet = liveSelectedSet
                                )
                                val initialPressed = currentEvent.changes.count { it.pressed }
                                if (initialPressed >= 2) {
                                    directTouchState.maxSimultaneousPointers = maxOf(directTouchState.maxSimultaneousPointers, initialPressed)
                                    directTouchState.suppressTapUntilAllUp = true
                                    directTouchState.lastTapLayerId = null
                                }
                                var twoFingerLayerActive = false
                                var hadTwoFingerZoomThisGesture = false
                                var prevPinchIds = emptySet<PointerId>()
                                var prevPinchCentroid: Offset? = null
                                var prevPinchSpan: Float? = null
                                try {
                                    do {
                                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                        val pressedChanges = event.changes.filter { it.pressed }
                                        val pressedCount = pressedChanges.size
                                        if (pressedCount > directTouchState.maxSimultaneousPointers) {
                                            directTouchState.maxSimultaneousPointers = pressedCount
                                        }
                                        if (pressedCount >= 2) {
                                            directTouchState.suppressTapUntilAllUp = true
                                            directTouchState.lastTapLayerId = null
                                        }

                                        val sessionSelectedId = directTouchState.sessionStartSelectedId
                                        val activeTargetId = directTouchState.activeTouchTargetId
                                        val touchStartedOnDifferentLayer =
                                            activeTargetId != null &&
                                                activeTargetId != sessionSelectedId &&
                                                activeTargetId !in directTouchState.sessionStartSelectedSet

                                        val eligiblePinchTargetId: String? = when {
                                            directTouchState.claimedByHandle -> null
                                            directTouchState.latchedTransformLayerId != null -> directTouchState.latchedTransformLayerId
                                            sessionSelectedId != null && !touchStartedOnDifferentLayer -> sessionSelectedId
                                            else -> null
                                        }

                                        val targetLayer = eligiblePinchTargetId?.let {
                                            StudioViewModel.findLayerRecursive(liveLayers, it)
                                        }

                                        if (pressedCount >= 2 && eligiblePinchTargetId != null && targetLayer != null && !targetLayer.locked) {
                                            hadTwoFingerZoomThisGesture = true
                                            if (directTouchState.latchedTransformLayerId == null) {
                                                directTouchState.latchedTransformLayerId = eligiblePinchTargetId
                                            }
                                            if (!twoFingerLayerActive) {
                                                twoFingerLayerActive = true
                                                onBeginTransformTransaction()
                                            }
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
                                                val safeCanvasZ = liveCanvasZoom.coerceAtLeast(1e-5f)
                                                val safeW = canvasBoxWpx.coerceAtLeast(1f)
                                                val safeH = canvasBoxHpx.coerceAtLeast(1f)
                                                val locks = liveLocks
                                                if (liveEditingFillMedia && eligiblePinchTargetId == sessionSelectedId && hasActiveTextureRecursive(targetLayer)) {
                                                    val rot = event.calculateRotation()
                                                    if (zoom != 1f || rot != 0f || pan != Offset.Zero) {
                                                        val span = min(safeW, safeH).coerceAtLeast(48f) * targetLayer.scale.coerceAtLeast(0.2f)
                                                        val layerCenterX = safeW * 0.5f + targetLayer.offsetXNorm * safeW
                                                        val layerCenterY = safeH * 0.5f + targetLayer.offsetYNorm * safeH
                                                        val rawFx = (oldCentroid.x / safeCanvasZ) - layerCenterX
                                                        val rawFy = (oldCentroid.y / safeCanvasZ) - layerCenterY
                                                        val rad = Math.toRadians((-targetLayer.rotationDeg).toDouble())
                                                        val cosR = cos(rad).toFloat()
                                                        val sinR = sin(rad).toFloat()
                                                        val focalXRatio = (rawFx * cosR - rawFy * sinR) / span
                                                        val focalYRatio = (rawFx * sinR + rawFy * cosR) / span
                                                        val rawPx = pan.x / safeCanvasZ
                                                        val rawPy = pan.y / safeCanvasZ
                                                        val dxRatio = (rawPx * cosR - rawPy * sinR) / span
                                                        val dyRatio = (rawPx * sinR + rawPy * cosR) / span
                                                        onTransformFillMedia(dxRatio, dyRatio, zoom, rot, focalXRatio, focalYRatio)
                                                    }
                                                } else if (!locks.zoomLocked && (abs(zoom - 1f) > 0.0002f || pan != Offset.Zero)) {
                                                    val focalRelXNorm = ((oldCentroid.x / safeCanvasZ) - safeW * 0.5f) / safeW
                                                    val focalRelYNorm = ((oldCentroid.y / safeCanvasZ) - safeH * 0.5f) / safeH
                                                    val panDxNorm = (pan.x / safeCanvasZ) / safeW
                                                    val panDyNorm = (pan.y / safeCanvasZ) / safeH
                                                    onPinchZoomAnchored(
                                                        eligiblePinchTargetId,
                                                        zoom,
                                                        focalRelXNorm,
                                                        focalRelYNorm,
                                                        panDxNorm,
                                                        panDyNorm
                                                    )
                                                }
                                                prevPinchCentroid = curCentroid
                                                prevPinchSpan = curSpan
                                            }
                                            event.changes.forEach { it.consume() }
                                        } else if (pressedCount >= 2 && !directTouchState.claimedByHandle) {
                                            // Multi-touch on unselected object or empty canvas: consume without zooming/selecting
                                            prevPinchIds = emptySet()
                                            prevPinchCentroid = null
                                            prevPinchSpan = null
                                            event.changes.forEach { it.consume() }
                                        } else if (pressedCount < 2) {
                                            prevPinchIds = emptySet()
                                            prevPinchCentroid = null
                                            prevPinchSpan = null
                                            if (twoFingerLayerActive) {
                                                // Second finger lifted while first finger remains down:
                                                // Return control seamlessly to 1-finger move on the same latched object.
                                                twoFingerLayerActive = false
                                                event.changes.forEach { change ->
                                                    if (!change.pressed) change.consume()
                                                }
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                } finally {
                                    if (twoFingerLayerActive || hadTwoFingerZoomThisGesture) {
                                        onEndTransformTransaction()
                                    }
                                }
                            }
                        }
                        // Main-pass: completed quick single-finger tap on empty canvas deselects;
                        // 1-finger drag when an object is ALREADY selected acts as trackpad (strictly locked to that selected object).
                        .pointerInput(isZoomMode, isEyedropperActive, isCropMode) {
                            val safeDensity = viewportDensity.coerceAtLeast(1f)
                            val initialDragSlopPx = maxOf(viewConfiguration.touchSlop, 8f * safeDensity)
                            val axisSwitchThresholdPx = (10f * safeDensity).coerceAtLeast(8f)
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                                val activeId = down.id
                                var totalPan = Offset.Zero
                                var pastDragSlop = false
                                var pastTapSlop = false
                                var childConsumedOrMulti = down.isConsumed || currentEvent.changes.count { it.pressed } >= 2
                                var releasedChange: PointerInputChange? = null
                                var allReleasedCleanly = false
                                var gestureStarted = false
                                var trackpadMode = false
                                var lockedAxis = DragAxis.NONE
                                var trackpadAxisSwitchPx = 0f

                                fun dispatchTrackpadMove(dxScreen: Float, dyScreen: Float) {
                                    val curTargetId = directTouchState.latchedTransformLayerId
                                        ?: directTouchState.sessionStartSelectedId
                                        ?: return
                                    val curTarget = StudioViewModel.findLayerRecursive(liveLayers, curTargetId) ?: return
                                    if (curTarget.locked || liveLocks.positionLocked) return
                                    val safeCanvasZ = liveCanvasZoom.coerceAtLeast(1e-5f)
                                    val safeW = canvasBoxWpx.coerceAtLeast(1f)
                                    val safeH = canvasBoxHpx.coerceAtLeast(1f)
                                    onTransformLayer(
                                        curTargetId,
                                        (dxScreen / safeCanvasZ) / safeW,
                                        (dyScreen / safeCanvasZ) / safeH,
                                        1f,
                                        0f,
                                        1f,
                                        1f
                                    )
                                }

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent(pass = PointerEventPass.Main)
                                        val pressedCount = event.changes.count { it.pressed }
                                        if (pressedCount >= 2 || directTouchState.maxSimultaneousPointers > 1) {
                                            childConsumedOrMulti = true
                                            directTouchState.suppressTapUntilAllUp = true
                                            directTouchState.lastTapLayerId = null
                                        }
                                        if (pressedCount == 0) {
                                            val active = event.changes.firstOrNull { it.id == activeId }
                                                ?: event.changes.firstOrNull()
                                            if (active != null && !active.isConsumed) {
                                                releasedChange = active
                                            }
                                            allReleasedCleanly = !event.changes.any { it.isConsumed }
                                            break
                                        }
                                        if (pressedCount >= 2) {
                                            // Wait for all pointers to release without starting trackpad or firing tap
                                            continue
                                        }
                                        if (!gestureStarted && event.changes.any { it.isConsumed }) {
                                            childConsumedOrMulti = true
                                            continue
                                        }
                                        val active = event.changes.firstOrNull { it.id == activeId && it.pressed }
                                            ?: event.changes.firstOrNull { it.pressed }
                                            ?: continue
                                        if (active.isConsumed) {
                                            childConsumedOrMulti = true
                                            continue
                                        }

                                        val delta = active.position - active.previousPosition
                                        if (delta == Offset.Zero) continue

                                        val sessionSelectedId = directTouchState.sessionStartSelectedId
                                        val targetId = directTouchState.latchedTransformLayerId ?: sessionSelectedId
                                        val targetLayer = targetId?.let { StudioViewModel.findLayerRecursive(liveLayers, it) }
                                        val touchStartedOnOtherLayer = directTouchState.activeTouchTargetId != null &&
                                            directTouchState.activeTouchTargetId != targetId
                                        val canViewportTrackpad = allowViewportTransform &&
                                            !touchStartedOnOtherLayer &&
                                            !directTouchState.claimedByHandle &&
                                            !directTouchState.suppressTapUntilAllUp &&
                                            directTouchState.maxSimultaneousPointers <= 1 &&
                                            targetId != null &&
                                            targetLayer != null &&
                                            !targetLayer.locked &&
                                            !liveLocks.positionLocked
                                        val isViewportTexturePan = canViewportTrackpad &&
                                            liveEditingFillMedia &&
                                            hasActiveTextureRecursive(targetLayer)
                                        val isViewportTrackpadMove = canViewportTrackpad && !liveEditingFillMedia

                                        if (!pastDragSlop) {
                                            totalPan += delta
                                            val dist = totalPan.getDistance()
                                            if (dist >= viewConfiguration.touchSlop) {
                                                pastTapSlop = true
                                                directTouchState.suppressTapUntilAllUp = true
                                                directTouchState.lastTapLayerId = null
                                            }
                                            if (dist >= initialDragSlopPx) {
                                                pastDragSlop = true
                                                if (isViewportTexturePan) {
                                                    directTouchState.latchedTransformLayerId = targetId
                                                    gestureStarted = true
                                                    trackpadMode = false
                                                    onBeginTransformTransaction()
                                                    val span = min(canvasBoxWpx.coerceAtLeast(1f), canvasBoxHpx.coerceAtLeast(1f))
                                                        .coerceAtLeast(48f) * targetLayer!!.scale.coerceAtLeast(0.2f)
                                                    val safeCanvasZ = liveCanvasZoom.coerceAtLeast(1e-5f)
                                                    onTransformFillMedia(
                                                        (totalPan.x / safeCanvasZ) / span,
                                                        (totalPan.y / safeCanvasZ) / span,
                                                        1f,
                                                        0f,
                                                        0f,
                                                        0f
                                                    )
                                                    active.consume()
                                                } else if (isViewportTrackpadMove) {
                                                    directTouchState.latchedTransformLayerId = targetId
                                                    gestureStarted = true
                                                    trackpadMode = true
                                                    onBeginTransformTransaction()
                                                    if (abs(totalPan.x) >= abs(totalPan.y)) {
                                                        lockedAxis = DragAxis.HORIZONTAL
                                                        dispatchTrackpadMove(totalPan.x, 0f)
                                                    } else {
                                                        lockedAxis = DragAxis.VERTICAL
                                                        dispatchTrackpadMove(0f, totalPan.y)
                                                    }
                                                    trackpadAxisSwitchPx = 0f
                                                    active.consume()
                                                }
                                            }
                                        } else {
                                            if (totalPan.getDistance() >= viewConfiguration.touchSlop) {
                                                pastTapSlop = true
                                            }
                                            if (gestureStarted && !trackpadMode && isViewportTexturePan) {
                                                active.consume()
                                                val span = min(canvasBoxWpx.coerceAtLeast(1f), canvasBoxHpx.coerceAtLeast(1f))
                                                    .coerceAtLeast(48f) * targetLayer!!.scale.coerceAtLeast(0.2f)
                                                val safeCanvasZ = liveCanvasZoom.coerceAtLeast(1e-5f)
                                                onTransformFillMedia(
                                                    (delta.x / safeCanvasZ) / span,
                                                    (delta.y / safeCanvasZ) / span,
                                                    1f,
                                                    0f,
                                                    0f,
                                                    0f
                                                )
                                            } else if (gestureStarted && trackpadMode && isViewportTrackpadMove) {
                                                active.consume()
                                                when (lockedAxis) {
                                                    DragAxis.HORIZONTAL -> {
                                                        if (abs(delta.y) > abs(delta.x) * 1.15f && abs(delta.y) > 0.35f) {
                                                            trackpadAxisSwitchPx += delta.y
                                                            if (abs(trackpadAxisSwitchPx) >= axisSwitchThresholdPx) {
                                                                lockedAxis = DragAxis.VERTICAL
                                                                dispatchTrackpadMove(0f, trackpadAxisSwitchPx)
                                                                trackpadAxisSwitchPx = 0f
                                                            }
                                                        } else {
                                                            if (abs(delta.x) > abs(delta.y) * 1.15f) {
                                                                trackpadAxisSwitchPx = 0f
                                                            }
                                                            if (delta.x != 0f) {
                                                                dispatchTrackpadMove(delta.x, 0f)
                                                            }
                                                        }
                                                    }
                                                    DragAxis.VERTICAL -> {
                                                        if (abs(delta.x) > abs(delta.y) * 1.15f && abs(delta.x) > 0.35f) {
                                                            trackpadAxisSwitchPx += delta.x
                                                            if (abs(trackpadAxisSwitchPx) >= axisSwitchThresholdPx) {
                                                                lockedAxis = DragAxis.HORIZONTAL
                                                                dispatchTrackpadMove(trackpadAxisSwitchPx, 0f)
                                                                trackpadAxisSwitchPx = 0f
                                                            }
                                                        } else {
                                                            if (abs(delta.y) > abs(delta.x) * 1.15f) {
                                                                trackpadAxisSwitchPx = 0f
                                                            }
                                                            if (delta.y != 0f) {
                                                                dispatchTrackpadMove(0f, delta.y)
                                                            }
                                                        }
                                                    }
                                                    DragAxis.NONE -> Unit
                                                }
                                            }
                                        }
                                    }
                                    if (!gestureStarted &&
                                        !childConsumedOrMulti &&
                                        !pastTapSlop &&
                                        allReleasedCleanly &&
                                        releasedChange != null &&
                                        !directTouchState.suppressTapUntilAllUp &&
                                        directTouchState.maxSimultaneousPointers <= 1 &&
                                        directTouchState.activeTouchTargetId == null &&
                                        !directTouchState.claimedByHandle
                                    ) {
                                        releasedChange.consume()
                                        directTouchState.lastTapLayerId = null
                                        onEmptyCanvasTap()
                                    }
                                } finally {
                                    if (gestureStarted) {
                                        onEndTransformTransaction()
                                    }
                                }
                            }
                        }
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        val highlightBorderColor = when {
            isEyedropperActive -> StudioAmber
            isCropMode -> StudioEmerald
            isZoomMode -> StudioAzure
            else -> null
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (!isDrawMode) Modifier.clipToBounds() else Modifier)
                .onSizeChanged { sz ->
                    val w = sz.width.toFloat().coerceAtLeast(1f)
                    val h = sz.height.toFloat().coerceAtLeast(1f)
                    canvasBoxWpx = w
                    canvasBoxHpx = h
                    onCanvasViewportSizeChanged(w, h)
                }
                .testTag("editor_canvas_viewport")
                .then(
                    if (!isPreviewMirror && isEyedropperActive) {
                        Modifier.pointerInput(isEyedropperActive) {
                            detectTapGestures { offset ->
                                val nx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val ny = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                onEyedropperTap(nx, ny)
                            }
                        }
                    } else if (!isPreviewMirror && isDrawMode) {
                        Modifier.pointerInput(isDrawMode) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                val w = size.width.coerceAtLeast(1).toFloat()
                                val h = size.height.coerceAtLeast(1).toFloat()
                                liveOnDrawStart(
                                    down.position.x / w,
                                    down.position.y / h
                                )
                                down.consume()
                                var completed = false
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                        val active = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                        if (active == null || !active.pressed) {
                                            liveOnDrawEnd()
                                            completed = true
                                            break
                                        }
                                        liveOnDrawMove(
                                            active.position.x / w,
                                            active.position.y / h
                                        )
                                        active.consume()
                                    }
                                } finally {
                                    if (!completed) {
                                        liveOnDrawCancel()
                                    }
                                }
                            }
                        }
                    } else Modifier
                )
        ) {
            // Inner canvas scene: permanently locked at 1x zoom and (0, 0) pan
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1f
                        scaleY = 1f
                        translationX = 0f
                        translationY = 0f
                    }
                    .testTag("editor_canvas_inner_scene")
            ) {
                // 1. Creator View Mask Background (transparent otherwise, showing clean theme surface without grid lines)
                if (isCreatorViewActive && !isPreviewMirror) {
                    Canvas(modifier = Modifier.fillMaxSize().testTag("creator_view_mask_canvas")) {
                        drawRect(color = Color(creatorViewMaskColorArgb.toInt()))
                    }
                }

                // 2. Layers Stack (Photos, Text/Color Emojis, Groups)
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val canvasWpx = with(LocalDensity.current) { maxWidth.toPx() }
                    val canvasHpx = with(LocalDensity.current) { maxHeight.toPx() }
                    val baseUnitPx = min(canvasWpx, canvasHpx)

                    var renderedActiveDrawingInList = false
                    document.layers.forEach { layer ->
                        if (!isPreviewMirror &&
                            isDrawMode &&
                            activeDrawingLayerId != null &&
                            layer.id == activeDrawingLayerId &&
                            layer is ImageLayer &&
                            activeDrawingBitmap != null &&
                            activeDrawState != null
                        ) {
                            renderedActiveDrawingInList = true
                            if (layer.visible) {
                                RenderLiveDrawOverlay(
                                    layer = layer,
                                    activeDrawingBitmap = activeDrawingBitmap,
                                    activeDrawState = activeDrawState,
                                    activeStrokePoints = activeDrawStrokePoints,
                                    drawPreviewRevision = drawPreviewRevision,
                                    drawBitmapWidthScale = drawBitmapWidthScale,
                                    canvasWpx = canvasWpx,
                                    canvasHpx = canvasHpx,
                                    baseUnitPx = baseUnitPx
                                )
                            }
                        } else if (!isCreatorViewActive || isPreviewMirror || containsLayerId(layer, document.selectedLayerId)) {
                            RenderCanvasLayerNode(
                                layer = layer,
                                document = document,
                                selectedSet = selectedSet,
                                primarySelectedId = document.selectedLayerId,
                                parentGroup = null,
                                parentLocked = false,
                                parentScale = 1f,
                                canvasZoom = canvasZoom,
                                canvasWpx = canvasWpx,
                                canvasHpx = canvasHpx,
                                baseUnitPx = baseUnitPx,
                                imageBitmaps = imageBitmaps,
                                fontRenderEngine = fontRenderEngine,
                                isZoomMode = isZoomMode,
                                isCropMode = isCropMode,
                                isStretchMode = isStretchMode,
                                isPositionMode = isPositionMode,
                                isEditingFillMedia = isEditingFillMedia,
                                isPreviewMirror = isPreviewMirror,
                                isCreatorViewActive = isCreatorViewActive,
                                transformLocks = transformLocks,
                                isEyedropperActive = isEyedropperActive,
                                isInteractionEnabled = !isDrawMode,
                                onSelectLayer = onSelectLayer,
                                onLayerTapped = onLayerTapped,
                                onLayerDoubleTapped = onLayerDoubleTapped,
                                onDeleteLayer = onDeleteLayer,
                                onDuplicateLayer = onDuplicateLayer,
                                onFlipHorizontalLayer = onFlipHorizontalLayer,
                                onTransformLayer = onTransformLayer,
                                onAnchoredStretch = onAnchoredStretch,
                                onTextWidthReflow = onTextWidthReflow,
                                onTextLetterSpacingDrag = onTextLetterSpacingDrag,
                                onTransformFillMedia = onTransformFillMedia,
                                onBeginTransformTransaction = onBeginTransformTransaction,
                                onEndTransformTransaction = onEndTransformTransaction,
                                onUpdateCropTransient = onUpdateCropTransient,
                                onCommitCrop = onCommitCrop,
                                directTouchState = directTouchState
                            )
                        }
                    }

                    if (!isPreviewMirror &&
                        isDrawMode &&
                        !renderedActiveDrawingInList &&
                        activeDrawingBitmap != null &&
                        activeDrawState != null
                    ) {
                        RenderLiveDrawOverlay(
                            layer = null,
                            activeDrawingBitmap = activeDrawingBitmap,
                            activeDrawState = activeDrawState,
                            activeStrokePoints = activeDrawStrokePoints,
                            drawPreviewRevision = drawPreviewRevision,
                            drawBitmapWidthScale = drawBitmapWidthScale,
                            canvasWpx = canvasWpx,
                            canvasHpx = canvasHpx,
                            baseUnitPx = baseUnitPx
                        )
                    }

                    // Live Unsaved Draft Text Preview (renders directly over canvas while typing without adding a layer)
                    if (isDraftTextPreview && document.selectedLayerId == null && draftText.isNotEmpty() && draftTextStyle != null) {
                        val draftPreviewLayer = remember(draftText, draftTextStyle) {
                            draftTextStyle.copy(id = "__draft_text_preview__", text = draftText)
                        }
                        Box(modifier = Modifier.fillMaxSize().testTag("draft_text_live_preview")) {
                            RenderCanvasLayerNode(
                                layer = draftPreviewLayer,
                                document = document,
                                selectedSet = emptySet(),
                                primarySelectedId = null,
                                parentGroup = null,
                                parentLocked = true,
                                parentScale = 1f,
                                canvasZoom = canvasZoom,
                                canvasWpx = canvasWpx,
                                canvasHpx = canvasHpx,
                                baseUnitPx = baseUnitPx,
                                imageBitmaps = imageBitmaps,
                                fontRenderEngine = fontRenderEngine,
                                isZoomMode = true,
                                isCropMode = false,
                                isStretchMode = false,
                                isEditingFillMedia = false,
                                isPreviewMirror = true,
                                isCreatorViewActive = false,
                                transformLocks = transformLocks,
                                isEyedropperActive = false,
                                onSelectLayer = {},
                                onLayerTapped = {},
                                onLayerDoubleTapped = {},
                                onDeleteLayer = {},
                                onDuplicateLayer = {},
                                onFlipHorizontalLayer = {},
                                onTransformLayer = { _, _, _, _, _, _, _ -> },
                                onAnchoredStretch = { _, _, _, _, _, _, _, _, _, _, _ -> },
                                onTextWidthReflow = { _, _, _, _, _, _ -> },
                                onTextLetterSpacingDrag = { _, _ -> },
                                onTransformFillMedia = { _, _, _, _, _, _ -> },
                                onBeginTransformTransaction = {},
                                onEndTransformTransaction = {},
                                onUpdateCropTransient = {},
                                onCommitCrop = {}
                            )
                        }
                    }
                }

                if (!isPreviewMirror && snapGuides.isTransforming &&
                    (snapGuides.verticalCenterSnapped || snapGuides.horizontalCenterSnapped)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val guideColor = StudioAzure.copy(alpha = 0.85f)
                        val strokeW = 1.5.dp.toPx()
                        if (snapGuides.verticalCenterSnapped) {
                            val cx = size.width / 2f
                            drawLine(guideColor, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = strokeW)
                        }
                        if (snapGuides.horizontalCenterSnapped) {
                            val cy = size.height / 2f
                            drawLine(guideColor, Offset(0f, cy), Offset(size.width, cy), strokeWidth = strokeW)
                        }
                    }
                }
            }

            if (!isPreviewMirror && isEyedropperActive) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = StudioAmber,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "Tap color",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.Black,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            } else if (!isPreviewMirror && isEditingFillMedia) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = StudioAzure,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(8.dp)
                        .testTag("fill_media_edit_indicator")
                ) {
                    Text(
                        text = "Fill Media • Drag / Pinch / Rotate",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }

            // Visual-only theme-aware canvas boundary border (never exported)
            if (!isPreviewMirror && !isCreatorViewActive) {
                val canvasBoundaryColor = highlightBorderColor ?: if (StudioStyleTheme.colors.isDark) {
                    Color.White
                } else {
                    Color(0xFF141824)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(width = 2.5.dp, color = canvasBoundaryColor)
                        .testTag("canvas_boundary_border")
                )
            }
        }
    }
    }
}

@Composable
private fun RenderLiveDrawOverlay(
    layer: ImageLayer?,
    activeDrawingBitmap: Bitmap,
    activeDrawState: DrawToolState,
    activeStrokePoints: List<DrawEngine.StrokePoint>,
    drawPreviewRevision: Int,
    drawBitmapWidthScale: Float,
    canvasWpx: Float,
    canvasHpx: Float,
    baseUnitPx: Float
) {
    val bmpW = activeDrawingBitmap.width.coerceAtLeast(1)
    val bmpH = activeDrawingBitmap.height.coerceAtLeast(1)
    val imgRatio = bmpW.toFloat() / bmpH.toFloat()
    val boxWpx = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
    val boxHpx = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f
    val defaultFullScale = (maxOf(imgRatio, 1f / imgRatio) / 0.85f) * DrawEngine.OVERSCAN_FACTOR

    val offsetX = layer?.offsetXNorm ?: 0f
    val offsetY = layer?.offsetYNorm ?: 0f
    val rotDeg = layer?.rotationDeg ?: 0f
    val effScale = layer?.scale ?: defaultFullScale
    val stretchX = layer?.stretchX ?: 1f
    val stretchY = layer?.stretchY ?: 1f
    val effAlpha = layer?.opacity ?: 1f
    val flipH = layer?.flipHorizontal ?: false
    val flipV = layer?.flipVertical ?: false

    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = offsetX * canvasWpx
                translationY = offsetY * canvasHpx
                rotationZ = rotDeg
                scaleX = effScale * stretchX
                scaleY = effScale * stretchY
                alpha = effAlpha
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(
                    width = with(density) { boxWpx.toDp() },
                    height = with(density) { boxHpx.toDp() }
                )
                .graphicsLayer {
                    scaleX = if (flipH) -1f else 1f
                    scaleY = if (flipV) -1f else 1f
                }
        ) {
            val bitmapDrawPaint = remember {
                AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
            }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("draw_live_canvas_overlay")
            ) {
                val rev = drawPreviewRevision
                if (rev >= 0 && !activeDrawingBitmap.isRecycled) {
                    drawIntoCanvas { canvas ->
                        val nc = canvas.nativeCanvas
                        nc.drawBitmap(
                            activeDrawingBitmap,
                            null,
                            RectF(0f, 0f, size.width, size.height),
                            bitmapDrawPaint
                        )
                        if (activeDrawState.toolMode == DrawToolMode.BRUSH && activeStrokePoints.isNotEmpty()) {
                            val ptScale = size.width / bmpW.toFloat()
                            DrawEngine.renderStrokeToCanvas(
                                canvas = nc,
                                points = activeStrokePoints,
                                pointScale = ptScale,
                                widthScale = drawBitmapWidthScale * ptScale,
                                toolMode = DrawToolMode.BRUSH,
                                preset = activeDrawState.preset,
                                brushSizePx = activeDrawState.brushSizePx,
                                opacity = activeDrawState.brushOpacity,
                                colorArgb = activeDrawState.brushColorArgb
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderCanvasLayerNode(
    layer: EditorLayer,
    document: ProjectDocument,
    selectedSet: Set<String>,
    primarySelectedId: String?,
    parentGroup: GroupLayer?,
    parentLocked: Boolean,
    parentScale: Float,
    canvasZoom: Float,
    canvasWpx: Float,
    canvasHpx: Float,
    baseUnitPx: Float,
    imageBitmaps: Map<String, Bitmap>,
    fontRenderEngine: FontRenderEngine,
    isZoomMode: Boolean,
    isCropMode: Boolean,
    isStretchMode: Boolean = false,
    isPositionMode: Boolean = false,
    isEditingFillMedia: Boolean,
    isPreviewMirror: Boolean,
    isCreatorViewActive: Boolean,
    transformLocks: TransformLockState,
    isEyedropperActive: Boolean,
    isInteractionEnabled: Boolean = true,
    onSelectLayer: (String?) -> Unit,
    onLayerTapped: (String) -> Unit,
    onLayerDoubleTapped: (String) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onFlipHorizontalLayer: (String) -> Unit,
    onTransformLayer: (
        layerId: String,
        dxNorm: Float,
        dyNorm: Float,
        scale: Float,
        rotation: Float,
        stretchX: Float,
        stretchY: Float
    ) -> Unit,
    onAnchoredStretch: (
        layerId: String,
        signX: Float,
        signY: Float,
        screenLocalDeltaX: Float,
        screenLocalDeltaY: Float,
        boxWpx: Float,
        boxHpx: Float,
        canvasWpx: Float,
        canvasHpx: Float,
        anchorOffsetLocalX: Float,
        anchorOffsetLocalY: Float
    ) -> Unit,
    onTextWidthReflow: (
        layerId: String,
        signX: Float,
        screenLocalDeltaX: Float,
        boxWpx: Float,
        canvasWpx: Float,
        canvasHpx: Float
    ) -> Unit,
    onTextLetterSpacingDrag: (layerId: String, deltaEm: Float) -> Unit = { _, _ -> },
    onTransformFillMedia: (
        dxRatio: Float,
        dyRatio: Float,
        scaleFactor: Float,
        rotDeltaDeg: Float,
        focalRelLayerXRatio: Float,
        focalRelLayerYRatio: Float
    ) -> Unit,
    onBeginTransformTransaction: () -> Unit,
    onEndTransformTransaction: () -> Unit,
    onUpdateCropTransient: ((ImageCropRect) -> ImageCropRect) -> Unit,
    onCommitCrop: ((ImageCropRect) -> ImageCropRect) -> Unit,
    directTouchState: DirectTouchLayerState? = null
) {
    if (!layer.visible) return
    val density = LocalDensity.current.density
    val interactiveTarget = parentGroup ?: layer
    val interactiveTargetId = interactiveTarget.id
    val effectiveLocked = parentLocked || layer.locked || (parentGroup?.locked == true)
    val isPrimarySelected = !isPreviewMirror &&
        isInteractionEnabled &&
        (interactiveTargetId == primarySelectedId) &&
        !isEyedropperActive && !isZoomMode
    val isMultiSelected = !isPreviewMirror &&
        isInteractionEnabled &&
        (interactiveTargetId in selectedSet) &&
        !isEyedropperActive && !isZoomMode
    val isBeingCropped = !isPreviewMirror && isCropMode && isPrimarySelected && parentGroup == null
    val isFillMediaEditActive = !isPreviewMirror &&
        isEditingFillMedia &&
        isPrimarySelected &&
        (parentGroup == null || !parentGroup.isExpanded) &&
        hasActiveTextureRecursive(interactiveTarget)
    val isBeingStretched = !isPreviewMirror &&
        isStretchMode &&
        isPrimarySelected &&
        !isBeingCropped &&
        !isFillMediaEditActive &&
        !effectiveLocked &&
        !transformLocks.stretchLocked &&
        parentGroup == null
    val showDots = (isPrimarySelected || isMultiSelected) &&
        !isBeingCropped &&
        !isFillMediaEditActive &&
        !isBeingStretched
    val showPositionCorners = isPositionMode &&
        isPrimarySelected &&
        parentGroup == null &&
        !isBeingCropped &&
        !isFillMediaEditActive &&
        !isBeingStretched &&
        !effectiveLocked
    val hideSelectionVisuals = isCreatorViewActive && !isPreviewMirror
    val dotAccent = if (isPrimarySelected) Color(0xFF54C5F8) else StudioEmerald

    val liveTargetLayer by rememberUpdatedState(interactiveTarget)
    val liveChildLayer by rememberUpdatedState(layer)
    val liveIsTextLayer by rememberUpdatedState(interactiveTarget is TextLayer)
    val livePrimarySelectedId by rememberUpdatedState(primarySelectedId)
    val liveSelectedSet by rememberUpdatedState(selectedSet)
    val liveOnLayerTapped by rememberUpdatedState(onLayerTapped)
    val liveOnLayerDoubleTapped by rememberUpdatedState(onLayerDoubleTapped)
    val liveLocks by rememberUpdatedState(transformLocks)
    val liveCanvasZoom by rememberUpdatedState(canvasZoom)
    val liveParentScale by rememberUpdatedState(parentScale)
    val isTargetCurrentlySelected: () -> Boolean = {
        !effectiveLocked && (
            livePrimarySelectedId == interactiveTargetId ||
                interactiveTargetId in liveSelectedSet
            )
    }

    // Strict Two-Stage interaction:
    // - STAGE 1 (First Tap — Selection Only): Pointer down NEVER selects or transforms.
    //   Wait until ALL pointers are released; select only if single-pointer movement remained within touchSlop.
    // - STAGE 2 (Subsequent Gesture — Transformation): Once already selected, 1-finger drag moves (axis-locked)
    //   and 2-finger pinch zooms with identity strictly latched for the entire gesture session.
    val bodyGestureModifier = if (!isPreviewMirror && isInteractionEnabled && !isZoomMode && !isEyedropperActive && !effectiveLocked) {
        if ((layer is GroupLayer && layer.isExpanded && parentGroup == null) || isBeingCropped) {
            Modifier
        } else if (isFillMediaEditActive) {
            Modifier
                .pointerInput(interactiveTargetId, effectiveLocked, "fillMediaClaim") {
                    if (effectiveLocked) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val state = directTouchState ?: return@awaitEachGesture
                        if (state.activeTouchTargetId == null && state.maxSimultaneousPointers <= 1 && !state.claimedByHandle) {
                            state.activeTouchTargetId = interactiveTargetId
                            state.latchedTransformLayerId = interactiveTargetId
                        }
                    }
                }
                .pointerInput(interactiveTargetId, effectiveLocked, baseUnitPx) {
                    if (effectiveLocked) return@pointerInput
                    detectScaleAwareTransformGestures(
                        effectiveScaleProvider = {
                            liveTargetLayer.scale * liveParentScale * liveCanvasZoom
                        },
                        onGestureStart = { onBeginTransformTransaction() },
                        onGestureEnd = { onEndTransformTransaction() }
                    ) { centroid, pan, zoom, rotation ->
                        val span = (baseUnitPx * 0.72f * liveTargetLayer.scale.coerceAtLeast(0.15f)).coerceAtLeast(32f)
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val h = size.height.coerceAtLeast(1).toFloat()
                        val prevCentroid = centroid - pan
                        val focalXRatio = (prevCentroid.x - w * 0.5f) / w
                        val focalYRatio = (prevCentroid.y - h * 0.5f) / h
                        onTransformFillMedia(pan.x / span, pan.y / span, zoom, rotation, focalXRatio, focalYRatio)
                    }
                }
        } else {
            val layerScreenDeltaConverter: (Offset) -> Offset = { localDelta ->
                val t = liveTargetLayer
                val c = liveChildLayer
                val sx = t.scale * t.stretchX * if (parentGroup != null) c.scale * c.stretchX else 1f
                val sy = t.scale * t.stretchY * if (parentGroup != null) c.scale * c.stretchY else 1f
                val totalRotDeg = t.rotationDeg + if (parentGroup != null) c.rotationDeg else 0f
                val unscaledX = localDelta.x * sx
                val unscaledY = localDelta.y * sy
                val rad = Math.toRadians(totalRotDeg.toDouble())
                val dxCanvasPx = (unscaledX * cos(rad) - unscaledY * sin(rad)).toFloat()
                val dyCanvasPx = (unscaledX * sin(rad) + unscaledY * cos(rad)).toFloat()
                val safeCanvasZ = liveCanvasZoom.coerceAtLeast(1e-5f)
                Offset(dxCanvasPx * safeCanvasZ, dyCanvasPx * safeCanvasZ)
            }
            Modifier
                .pointerInput(interactiveTargetId, effectiveLocked) {
                    if (effectiveLocked) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val state = directTouchState ?: return@awaitEachGesture
                        val pressedNow = currentEvent.changes.count { it.pressed }
                        if (pressedNow >= 2) {
                            state.suppressTapUntilAllUp = true
                            state.maxSimultaneousPointers = maxOf(state.maxSimultaneousPointers, pressedNow)
                        }
                        if (state.activeTouchTargetId == null && state.maxSimultaneousPointers <= 1 && !state.claimedByHandle) {
                            state.activeTouchTargetId = interactiveTargetId
                            val alreadySelected = interactiveTargetId == state.sessionStartSelectedId ||
                                interactiveTargetId in state.sessionStartSelectedSet
                            if (alreadySelected && state.latchedTransformLayerId == null) {
                                state.latchedTransformLayerId = interactiveTargetId
                            }
                        }
                    }
                }
                .pointerInput(interactiveTargetId, effectiveLocked, canvasWpx, canvasHpx) {
                    if (effectiveLocked) return@pointerInput
                    detectTwoStageLayerMoveZoomAndTap(
                        interactiveTargetId = interactiveTargetId,
                        density = density,
                        directTouchState = directTouchState,
                        isTargetSelectedProvider = isTargetCurrentlySelected,
                        isTextLayerProvider = { liveIsTextLayer },
                        screenDeltaConverter = layerScreenDeltaConverter,
                        onTapCompleted = { liveOnLayerTapped(interactiveTargetId) },
                        onDoubleTapCompleted = { liveOnLayerDoubleTapped(interactiveTargetId) },
                        onGestureStart = { onBeginTransformTransaction() },
                        onGestureEnd = { onEndTransformTransaction() },
                        onAxisMove = { screenDx, screenDy ->
                            if (!liveLocks.positionLocked) {
                                val safeCanvasZ = liveCanvasZoom.coerceAtLeast(1e-5f)
                                val dxCanvasPx = screenDx / safeCanvasZ
                                val dyCanvasPx = screenDy / safeCanvasZ
                                onTransformLayer(
                                    interactiveTargetId,
                                    dxCanvasPx / canvasWpx.coerceAtLeast(1f),
                                    dyCanvasPx / canvasHpx.coerceAtLeast(1f),
                                    1f,
                                    0f,
                                    1f,
                                    1f
                                )
                            }
                        },
                        onTwoFingerZoom = { zoomFactor ->
                            if (!liveLocks.zoomLocked) {
                                onTransformLayer(
                                    interactiveTargetId,
                                    0f,
                                    0f,
                                    zoomFactor,
                                    0f,
                                    1f,
                                    1f
                                )
                            }
                        }
                    )
                }
        }
    } else {
        Modifier
    }

    // When blendMode != NORMAL, apply layer.opacity inside paint alpha so Compose won't force an implicit offscreen layer that breaks BlendMode
    val deferAlphaToPaint = layer.blendMode != LayerBlendMode.NORMAL

    // Ergonomic unscaled 48dp touch-assist target when an object is zoomed out tiny (< 48dp on screen)
    val minTouchPx = with(LocalDensity.current) { 48.dp.toPx() }
    val showTinyTouchAssist = !isPreviewMirror &&
        isInteractionEnabled &&
        !isZoomMode &&
        !isEyedropperActive &&
        !effectiveLocked &&
        !isBeingCropped &&
        !isFillMediaEditActive &&
        parentGroup == null &&
        !(layer is GroupLayer && layer.isExpanded)

    val tinyTouchAssistRectPx: RectF? = if (showTinyTouchAssist) {
        val sxEff = (layer.scale * layer.stretchX).coerceAtLeast(0.0005f)
        val syEff = (layer.scale * layer.stretchY).coerceAtLeast(0.0005f)
        val approxBaseSize: Pair<Float, Float> = when (layer) {
            is ImageLayer -> {
                val bmp = imageBitmaps[layer.uriString]
                val cropNorm = layer.crop.normalized()
                val rawW = bmp?.width ?: layer.originalWidth.coerceAtLeast(1)
                val rawH = bmp?.height ?: layer.originalHeight.coerceAtLeast(1)
                val srcW = ((cropNorm.right - cropNorm.left) * rawW).roundToInt().coerceAtLeast(1)
                val srcH = ((cropNorm.bottom - cropNorm.top) * rawH).roundToInt().coerceAtLeast(1)
                val ratio = srcW.toFloat() / srcH.toFloat()
                val bw = if (ratio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * ratio
                val bh = if (ratio >= 1f) baseUnitPx * 0.85f / ratio else baseUnitPx * 0.85f
                bw to bh
            }
            is TextLayer -> {
                val effPx = layer.fontSizeSp * density
                val maxBoxW = (canvasWpx * 0.92f).coerceAtLeast(64f)
                val exactWrapPx = layer.wrapWidthNorm?.let { (it * canvasWpx).coerceIn(24f, maxBoxW) }
                val tight = fontRenderEngine.measureTightTextBounds(
                    layer = layer,
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = document.emojiSourceMode,
                    appEmojiFontId = document.appEmojiFontId,
                    exactWrapWidthPx = exactWrapPx
                )
                tight.widthPx to tight.heightPx
            }
            is GroupLayer -> {
                val gm = LayerEffectsHelper.computeGroupBoxMetrics(
                    group = layer,
                    canvasWpx = canvasWpx,
                    canvasHpx = canvasHpx,
                    baseUnitPx = baseUnitPx,
                    density = density,
                    fontRenderEngine = fontRenderEngine,
                    emojiSourceMode = document.emojiSourceMode,
                    appEmojiFontId = document.appEmojiFontId,
                    imageSizeProvider = { img ->
                        val b = imageBitmaps[img.uriString]
                        (b?.width ?: img.originalWidth.coerceAtLeast(1)) to (b?.height ?: img.originalHeight.coerceAtLeast(1))
                    },
                    imageOpaqueNormProvider = { img ->
                        imageBitmaps[img.uriString]?.let { b ->
                            LayerEffectsHelper.computeTightOpaqueBoundsNorm(b, img.crop.normalized(), img.cropShape)
                        }
                    }
                )
                (gm.contentNorm.width().coerceAtLeast(0.1f) * gm.boxW) to (gm.contentNorm.height().coerceAtLeast(0.1f) * gm.boxH)
            }
        }
        val visW = approxBaseSize.first * sxEff
        val visH = approxBaseSize.second * syEff
        if (visW < minTouchPx || visH < minTouchPx) {
            val touchW = max(visW, minTouchPx).coerceAtMost(canvasWpx.coerceAtLeast(1f))
            val touchH = max(visH, minTouchPx).coerceAtMost(canvasHpx.coerceAtLeast(1f))
            val cx = canvasWpx * 0.5f + layer.offsetXNorm * canvasWpx
            val cy = canvasHpx * 0.5f + layer.offsetYNorm * canvasHpx
            val left = (cx - touchW * 0.5f).coerceIn(0f, (canvasWpx - touchW).coerceAtLeast(0f))
            val top = (cy - touchH * 0.5f).coerceIn(0f, (canvasHpx - touchH).coerceAtLeast(0f))
            RectF(left, top, left + touchW, top + touchH)
        } else null
    } else null

    Box(modifier = Modifier.fillMaxSize()) {
        if (tinyTouchAssistRectPx != null) {
            val densityLocal = LocalDensity.current
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            tinyTouchAssistRectPx.left.roundToInt(),
                            tinyTouchAssistRectPx.top.roundToInt()
                        )
                    }
                    .size(
                        width = with(densityLocal) { tinyTouchAssistRectPx.width().toDp() },
                        height = with(densityLocal) { tinyTouchAssistRectPx.height().toDp() }
                    )
                    .pointerInput(interactiveTargetId, effectiveLocked) {
                        if (effectiveLocked) return@pointerInput
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val state = directTouchState ?: return@awaitEachGesture
                            val pressedNow = currentEvent.changes.count { it.pressed }
                            if (pressedNow >= 2) {
                                state.suppressTapUntilAllUp = true
                                state.maxSimultaneousPointers = maxOf(state.maxSimultaneousPointers, pressedNow)
                            }
                            if (state.activeTouchTargetId == null && state.maxSimultaneousPointers <= 1 && !state.claimedByHandle) {
                                state.activeTouchTargetId = interactiveTargetId
                                val alreadySelected = interactiveTargetId == state.sessionStartSelectedId ||
                                    interactiveTargetId in state.sessionStartSelectedSet
                                if (alreadySelected && state.latchedTransformLayerId == null) {
                                    state.latchedTransformLayerId = interactiveTargetId
                                }
                            }
                        }
                    }
                    .pointerInput(interactiveTargetId, effectiveLocked, canvasWpx, canvasHpx) {
                        if (effectiveLocked) return@pointerInput
                        detectTwoStageLayerMoveZoomAndTap(
                            interactiveTargetId = interactiveTargetId,
                            density = density,
                            directTouchState = directTouchState,
                            isTargetSelectedProvider = isTargetCurrentlySelected,
                            isTextLayerProvider = { liveIsTextLayer },
                            screenDeltaConverter = { it },
                            onTapCompleted = { liveOnLayerTapped(interactiveTargetId) },
                            onDoubleTapCompleted = { liveOnLayerDoubleTapped(interactiveTargetId) },
                            onGestureStart = { onBeginTransformTransaction() },
                            onGestureEnd = { onEndTransformTransaction() },
                            onAxisMove = { screenDx, screenDy ->
                                if (!liveLocks.positionLocked) {
                                    onTransformLayer(
                                        interactiveTargetId,
                                        screenDx / canvasWpx.coerceAtLeast(1f),
                                        screenDy / canvasHpx.coerceAtLeast(1f),
                                        1f,
                                        0f,
                                        1f,
                                        1f
                                    )
                                }
                            },
                            onTwoFingerZoom = { zoomFactor ->
                                if (!liveLocks.zoomLocked) {
                                    onTransformLayer(
                                        interactiveTargetId,
                                        0f,
                                        0f,
                                        zoomFactor,
                                        0f,
                                        1f,
                                        1f
                                    )
                                }
                            }
                        )
                    }
            )
        }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = layer.offsetXNorm * canvasWpx
                translationY = layer.offsetYNorm * canvasHpx
                rotationZ = layer.rotationDeg
                scaleX = layer.scale * layer.stretchX
                scaleY = layer.scale * layer.stretchY
                alpha = if (deferAlphaToPaint) 1f else layer.opacity
            },
        contentAlignment = Alignment.Center
    ) {
        val paintAlphaInt = if (deferAlphaToPaint) {
            (layer.opacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        } else 255

        when (layer) {
            is GroupLayer -> {
                val childForwardParent = if (layer.isExpanded) null else layer
                val useOffscreenGroup = !layer.isExpanded && (
                    !layer.transform3D.isIdentity() ||
                        !layer.liveCrop.isFull() ||
                        isBeingCropped ||
                        layer.blendMode != LayerBlendMode.NORMAL ||
                        layer.fillStyle.hasFill() ||
                        layer.effectStyle.hasEffects() ||
                        !layer.eraseMaskUri.isNullOrBlank()
                    )
                val groupMetrics = remember(
                    layer.children,
                    canvasWpx,
                    canvasHpx,
                    baseUnitPx,
                    density,
                    document.emojiSourceMode,
                    document.appEmojiFontId,
                    imageBitmaps
                ) {
                    LayerEffectsHelper.computeGroupBoxMetrics(
                        group = layer,
                        canvasWpx = canvasWpx,
                        canvasHpx = canvasHpx,
                        baseUnitPx = baseUnitPx,
                        density = density,
                        fontRenderEngine = fontRenderEngine,
                        emojiSourceMode = document.emojiSourceMode,
                        appEmojiFontId = document.appEmojiFontId,
                        imageSizeProvider = { img ->
                            val b = imageBitmaps[img.uriString]
                            (b?.width ?: img.originalWidth.coerceAtLeast(1)) to (b?.height ?: img.originalHeight.coerceAtLeast(1))
                        },
                        imageOpaqueNormProvider = { img ->
                            imageBitmaps[img.uriString]?.let { b ->
                                LayerEffectsHelper.computeTightOpaqueBoundsNorm(b, img.crop.normalized(), img.cropShape)
                            }
                        }
                    )
                }
                val boxWpx = groupMetrics.boxW
                val boxHpx = groupMetrics.boxH
                val boxWdp = with(LocalDensity.current) { boxWpx.toDp() }
                val boxHdp = with(LocalDensity.current) { boxHpx.toDp() }

                val groupOriginX = (canvasWpx - boxWpx) * 0.5f
                val groupOriginY = (canvasHpx - boxHpx) * 0.5f
                val effectiveLiveCrop = layer.effectiveLiveCrop
                val groupEffNorm = remember(groupMetrics.contentNorm, effectiveLiveCrop, isBeingCropped, layer.flipHorizontal, layer.flipVertical) {
                    computeEffectiveNormalizedRect(groupMetrics.contentNorm, effectiveLiveCrop, isBeingCropped, layer.flipHorizontal, layer.flipVertical)
                }
                val groupEffLocalRect = remember(groupEffNorm, boxWpx, boxHpx) {
                    RectF(
                        groupEffNorm.left * boxWpx,
                        groupEffNorm.top * boxHpx,
                        groupEffNorm.right * boxWpx,
                        groupEffNorm.bottom * boxHpx
                    )
                }

                if (useOffscreenGroup) {
                    val padRatio = groupMetrics.offscreenPadRatio
                    val rawZoom = (layer.scale * parentScale * canvasZoom).coerceIn(0.5f, 3f)
                    val uniformZoom = when {
                        rawZoom <= 1.2f -> 1f
                        rawZoom <= 1.9f -> 1.5f
                        rawZoom <= 2.6f -> 2.25f
                        else -> 3f
                    }
                    val texScale = uniformZoom
                        .coerceAtMost(1400f / (maxOf(boxWpx, boxHpx) * padRatio).coerceAtLeast(1f))
                        .coerceAtLeast(0.35f)
                    val fillMediaBmp = layer.fillStyle.fillMediaUri?.let { imageBitmaps[it] }
                    val eraseMaskBmp = layer.eraseMaskUri?.let { imageBitmaps[it] }
                    val preparedGroupPair = remember(
                        layer.children,
                        document.emojiSourceMode,
                        document.appEmojiFontId,
                        imageBitmaps,
                        canvasWpx,
                        canvasHpx,
                        baseUnitPx,
                        boxWpx,
                        boxHpx,
                        texScale,
                        density,
                        layer.fillStyle,
                        fillMediaBmp,
                        layer.effectStyle,
                        layer.eraseMaskUri,
                        eraseMaskBmp
                    ) {
                        val rawW = boxWpx * padRatio * texScale
                        val rawH = boxHpx * padRatio * texScale
                        val capFactor = minOf(1f, 2048f / maxOf(rawW, rawH).coerceAtLeast(1f))
                        val effTexScale = (texScale * capFactor).coerceAtLeast(0.05f)
                        val tw = (boxWpx * padRatio * effTexScale).roundToInt().coerceAtLeast(32)
                        val th = (boxHpx * padRatio * effTexScale).roundToInt().coerceAtLeast(32)
                        val gcScale = minOf(
                            tw.toFloat() / (boxWpx * padRatio).coerceAtLeast(1f),
                            th.toFloat() / (boxHpx * padRatio).coerceAtLeast(1f)
                        ).coerceAtLeast(0.02f)
                        val rawGroupBmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888).also { bmp ->
                            val gc = AndroidCanvas(bmp)
                            gc.translate(tw / 2f, th / 2f)
                            gc.scale(gcScale, gcScale)
                            layer.children.forEach { child ->
                                renderGroupChildToAndroidCanvas(
                                    canvas = gc,
                                    layer = child,
                                    document = document,
                                    imageBitmaps = imageBitmaps,
                                    fontRenderEngine = fontRenderEngine,
                                    canvasWpx = canvasWpx,
                                    canvasHpx = canvasHpx,
                                    baseUnitPx = baseUnitPx,
                                    density = density,
                                    parentOpacity = 1f,
                                    parentScale = parentScale * layer.scale * gcScale
                                )
                            }
                        }
                        val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                            sourceBmp = rawGroupBmp,
                            fillStyle = layer.fillStyle,
                            fillMediaBmp = fillMediaBmp,
                            effectStyle = layer.effectStyle,
                            applyOuterStrokeAndShadow = true,
                            effectScale = gcScale
                        )
                        if (eff.bitmap !== rawGroupBmp) {
                            rawGroupBmp.recycle()
                        }
                        val pxRatioX = (eff.bitmap.width.toFloat() / (boxWpx * gcScale).coerceAtLeast(1f)).coerceAtLeast(1f)
                        val pxRatioY = (eff.bitmap.height.toFloat() / (boxHpx * gcScale).coerceAtLeast(1f)).coerceAtLeast(1f)
                        val finalGroupBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                            sourceBmp = eff.bitmap,
                            eraseMaskBmp = eraseMaskBmp,
                            padRatioX = pxRatioX,
                            padRatioY = pxRatioY,
                            recycleSourceOnReplace = true
                        )
                        Triple(finalGroupBmp, pxRatioX, pxRatioY)
                    }
                    val styledGroupBmp = preparedGroupPair.first
                    val effPadRatioX = preparedGroupPair.second
                    val effPadRatioY = preparedGroupPair.third

                    val meshBounds = remember(boxWpx, boxHpx, layer.transform3D) {
                        LayerTransformMatrix.computeMeshBoundingBox(boxWpx, boxHpx, layer.transform3D)
                    }
                    val hitBounds = remember(groupEffLocalRect, boxWpx, boxHpx, layer.transform3D) {
                        val effQuad = LayerTransformMatrix.mapQuadForRect(
                            left = groupEffLocalRect.left,
                            top = groupEffLocalRect.top,
                            right = groupEffLocalRect.right,
                            bottom = groupEffLocalRect.bottom,
                            boxW = boxWpx,
                            boxH = boxHpx,
                            transform3D = layer.transform3D
                        )
                        LayerTransformMatrix.computeQuadBoundingBox(effQuad, paddingPx = 0f)
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(width = boxWdp, height = boxHdp)
                                .graphicsLayer {
                                    scaleX = if (layer.flipHorizontal) -1f else 1f
                                    scaleY = if (layer.flipVertical) -1f else 1f
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawIntoCanvas { canvas ->
                                    val nc = canvas.nativeCanvas
                                    val localBounds = LayerTransformMatrix.computeMeshBoundingBox(
                                        size.width,
                                        size.height,
                                        layer.transform3D
                                    )
                                    val sc = if (!isBeingCropped && !effectiveLiveCrop.isFull()) {
                                        nc.save().also {
                                            LayerEffectsHelper.clipLiveCropRect(nc, effectiveLiveCrop, localBounds)
                                        }
                                    } else null
                                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                                        canvas = nc,
                                        bmp = styledGroupBmp,
                                        boxW = size.width,
                                        boxH = size.height,
                                        transform3D = layer.transform3D,
                                        blendMode = layer.blendMode,
                                        alphaInt = paintAlphaInt,
                                        padRatioX = effPadRatioX,
                                        padRatioY = effPadRatioY
                                    )
                                    if (sc != null) {
                                        nc.restoreToCount(sc)
                                    }
                                }
                            }
                        }

                        if (isBeingCropped) {
                            val cn = groupMetrics.contentNorm
                            val tightSeedPreFlip = ImageCropRect(
                                left = cn.left,
                                top = cn.top,
                                right = cn.right,
                                bottom = cn.bottom
                            ).normalized()
                            fun flipCropRect(c: ImageCropRect): ImageCropRect {
                                val n = c.normalized()
                                return ImageCropRect(
                                    left = if (layer.flipHorizontal) 1f - n.right else n.left,
                                    top = if (layer.flipVertical) 1f - n.bottom else n.top,
                                    right = if (layer.flipHorizontal) 1f - n.left else n.right,
                                    bottom = if (layer.flipVertical) 1f - n.top else n.bottom
                                ).normalized()
                            }
                            val dispContent = flipCropRect(tightSeedPreFlip)
                            val rawPreCrop = layer.liveCrop.normalized()
                            val displayCrop = flipCropRect(
                                if (rawPreCrop.isFull()) tightSeedPreFlip else rawPreCrop
                            )
                            val maskBounds = RectF(
                                minOf(dispContent.left, displayCrop.left).coerceIn(0f, 1f),
                                minOf(dispContent.top, displayCrop.top).coerceIn(0f, 1f),
                                maxOf(dispContent.right, displayCrop.right).coerceIn(0f, 1f),
                                maxOf(dispContent.bottom, displayCrop.bottom).coerceIn(0f, 1f)
                            )
                            val wrappedUpdateCrop: ((ImageCropRect) -> ImageCropRect) -> Unit = { updater ->
                                onUpdateCropTransient { cur ->
                                    val basePre = if (cur.isFull()) tightSeedPreFlip else cur.normalized()
                                    val nextDisp = updater(flipCropRect(basePre)).normalized()
                                    flipCropRect(nextDisp)
                                }
                            }
                            val wrappedCommitCrop: ((ImageCropRect) -> ImageCropRect) -> Unit = { updater ->
                                onCommitCrop { cur ->
                                    val basePre = if (cur.isFull()) tightSeedPreFlip else cur.normalized()
                                    val nextDisp = updater(flipCropRect(basePre)).normalized()
                                    flipCropRect(nextDisp)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (groupOriginX + meshBounds.minX).roundToInt(),
                                            (groupOriginY + meshBounds.minY).roundToInt()
                                        )
                                    }
                                    .size(
                                        width = with(LocalDensity.current) { meshBounds.width.toDp() },
                                        height = with(LocalDensity.current) { meshBounds.height.toDp() }
                                    )
                            ) {
                                InteractiveCropOverlay(
                                    crop = displayCrop,
                                    maskBoundsNorm = maskBounds,
                                    effectiveScaleX = (layer.scale * layer.stretchX * parentScale * canvasZoom).coerceAtLeast(0.05f),
                                    effectiveScaleY = (layer.scale * layer.stretchY * parentScale * canvasZoom).coerceAtLeast(0.05f),
                                    hideVisuals = hideSelectionVisuals,
                                    onBeginTransaction = onBeginTransformTransaction,
                                    onUpdateTransient = wrappedUpdateCrop,
                                    onCommit = wrappedCommitCrop
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (groupOriginX + hitBounds.minX).roundToInt(),
                                            (groupOriginY + hitBounds.minY).roundToInt()
                                        )
                                    }
                                    .size(
                                        width = with(LocalDensity.current) { hitBounds.width.toDp() },
                                        height = with(LocalDensity.current) { hitBounds.height.toDp() }
                                    )
                                    .then(bodyGestureModifier)
                                    .testTag("layer_hit_box_${layer.id}")
                            )
                        }

                        if (isBeingStretched) {
                            StretchHandlesOverlay(
                                targetLayer = layer,
                                boxWpx = boxWpx,
                                boxHpx = boxHpx,
                                originX = groupOriginX,
                                originY = groupOriginY,
                                localRect = groupEffLocalRect,
                                parentScale = parentScale,
                                canvasZoom = canvasZoom,
                                canvasWpx = canvasWpx,
                                canvasHpx = canvasHpx,
                                hideVisuals = hideSelectionVisuals,
                                onBeginTransaction = onBeginTransformTransaction,
                                onEndTransaction = onEndTransformTransaction,
                                onAnchoredStretch = onAnchoredStretch
                            )
                        } else if (showDots && !effectiveLocked) {
                            val visSilhouetteRect = remember(
                                groupEffLocalRect,
                                boxWpx,
                                boxHpx,
                                effPadRatioX,
                                effPadRatioY,
                                layer.transform3D,
                                layer.flipHorizontal,
                                layer.flipVertical
                            ) {
                                computeVisualSilhouetteLocalRect(
                                    boxWpx = boxWpx,
                                    boxHpx = boxHpx,
                                    contentLocalRect = groupEffLocalRect,
                                    padRatioX = effPadRatioX,
                                    padRatioY = effPadRatioY,
                                    transform3D = layer.transform3D,
                                    flipH = layer.flipHorizontal,
                                    flipV = layer.flipVertical
                                )
                            }
                            SelectionDotHandlesOverlay(
                                boxWpx = boxWpx,
                                boxHpx = boxHpx,
                                originX = groupOriginX,
                                originY = groupOriginY,
                                localRect = groupEffLocalRect,
                                dotColor = dotAccent,
                                targetLayer = layer,
                                parentScale = parentScale,
                                canvasZoom = canvasZoom,
                                hideVisuals = hideSelectionVisuals,
                                showPositionCorners = showPositionCorners,
                                canvasWpx = canvasWpx,
                                canvasHpx = canvasHpx,
                                rotationLocked = transformLocks.rotationLocked,
                                zoomLocked = transformLocks.zoomLocked,
                                onDeleteLayer = onDeleteLayer,
                                onFlipHorizontalLayer = onFlipHorizontalLayer,
                                onTransformLayer = onTransformLayer,
                                onBeginTransformTransaction = onBeginTransformTransaction,
                                onEndTransformTransaction = onEndTransformTransaction,
                                silhouetteLocalRect = visSilhouetteRect,
                                silhouetteKey = listOf(
                                    styledGroupBmp,
                                    effectiveLiveCrop,
                                    isBeingCropped,
                                    layer.transform3D,
                                    layer.flipHorizontal,
                                    layer.flipVertical
                                ),
                                silhouetteDrawer = { nc, _, _ ->
                                    nc.save()
                                    nc.translate(-visSilhouetteRect.left, -visSilhouetteRect.top)
                                    if (layer.flipHorizontal || layer.flipVertical) {
                                        nc.scale(
                                            if (layer.flipHorizontal) -1f else 1f,
                                            if (layer.flipVertical) -1f else 1f,
                                            boxWpx * 0.5f,
                                            boxHpx * 0.5f
                                        )
                                    }
                                    if (!isBeingCropped && !effectiveLiveCrop.isFull()) {
                                        val localBounds = LayerTransformMatrix.computeMeshBoundingBox(boxWpx, boxHpx, layer.transform3D)
                                        LayerEffectsHelper.clipLiveCropRect(nc, effectiveLiveCrop, localBounds)
                                    }
                                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                                        canvas = nc,
                                        bmp = styledGroupBmp,
                                        boxW = boxWpx,
                                        boxH = boxHpx,
                                        transform3D = layer.transform3D,
                                        blendMode = LayerBlendMode.NORMAL,
                                        alphaInt = 255,
                                        padRatioX = effPadRatioX,
                                        padRatioY = effPadRatioY
                                    )
                                    nc.restore()
                                }
                            )
                        }

                    }
                } else {
                    val filterExpandedChildren = isCreatorViewActive && !isPreviewMirror && layer.isExpanded && primarySelectedId != layer.id
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (!layer.isExpanded) {
                            Box(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (groupOriginX + groupEffLocalRect.left).roundToInt(),
                                            (groupOriginY + groupEffLocalRect.top).roundToInt()
                                        )
                                    }
                                    .size(
                                        width = with(LocalDensity.current) { groupEffLocalRect.width().coerceAtLeast(1f).toDp() },
                                        height = with(LocalDensity.current) { groupEffLocalRect.height().coerceAtLeast(1f).toDp() }
                                    )
                                    .then(bodyGestureModifier)
                                    .testTag("layer_hit_box_${layer.id}")
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = if (layer.flipHorizontal) -1f else 1f
                                    scaleY = if (layer.flipVertical) -1f else 1f
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            layer.children.forEach { child ->
                                if (!filterExpandedChildren || containsLayerId(child, primarySelectedId)) {
                                    RenderCanvasLayerNode(
                                        layer = child,
                                        document = document,
                                        selectedSet = selectedSet,
                                        primarySelectedId = primarySelectedId,
                                        parentGroup = childForwardParent,
                                        parentLocked = effectiveLocked,
                                        parentScale = parentScale * layer.scale,
                                        canvasZoom = canvasZoom,
                                        canvasWpx = canvasWpx,
                                        canvasHpx = canvasHpx,
                                        baseUnitPx = baseUnitPx,
                                        imageBitmaps = imageBitmaps,
                                        fontRenderEngine = fontRenderEngine,
                                        isZoomMode = isZoomMode,
                                        isCropMode = isCropMode,
                                        isStretchMode = isStretchMode,
                                        isPositionMode = isPositionMode,
                                        isEditingFillMedia = isEditingFillMedia,
                                        isPreviewMirror = isPreviewMirror,
                                        isCreatorViewActive = isCreatorViewActive,
                                        transformLocks = transformLocks,
                                        isEyedropperActive = isEyedropperActive,
                                        isInteractionEnabled = isInteractionEnabled,
                                        onSelectLayer = onSelectLayer,
                                        onLayerTapped = onLayerTapped,
                                        onLayerDoubleTapped = onLayerDoubleTapped,
                                        onDeleteLayer = onDeleteLayer,
                                        onDuplicateLayer = onDuplicateLayer,
                                        onFlipHorizontalLayer = onFlipHorizontalLayer,
                                        onTransformLayer = onTransformLayer,
                                        onAnchoredStretch = onAnchoredStretch,
                                        onTextWidthReflow = onTextWidthReflow,
                                        onTextLetterSpacingDrag = onTextLetterSpacingDrag,
                                        onTransformFillMedia = onTransformFillMedia,
                                        onBeginTransformTransaction = onBeginTransformTransaction,
                                        onEndTransformTransaction = onEndTransformTransaction,
                                        onUpdateCropTransient = onUpdateCropTransient,
                                        onCommitCrop = onCommitCrop,
                                        directTouchState = directTouchState
                                    )
                                }
                            }
                        }

                        if (!layer.isExpanded && isBeingStretched) {
                            StretchHandlesOverlay(
                                targetLayer = layer,
                                boxWpx = boxWpx,
                                boxHpx = boxHpx,
                                originX = groupOriginX,
                                originY = groupOriginY,
                                localRect = groupEffLocalRect,
                                parentScale = parentScale,
                                canvasZoom = canvasZoom,
                                canvasWpx = canvasWpx,
                                canvasHpx = canvasHpx,
                                hideVisuals = hideSelectionVisuals,
                                onBeginTransaction = onBeginTransformTransaction,
                                onEndTransaction = onEndTransformTransaction,
                                onAnchoredStretch = onAnchoredStretch
                            )
                        } else if (!layer.isExpanded && showDots && !effectiveLocked) {
                            val visSilhouetteRect = remember(
                                groupEffLocalRect,
                                boxWpx,
                                boxHpx,
                                baseUnitPx
                            ) {
                                computeVisualSilhouetteLocalRect(
                                    boxWpx = boxWpx,
                                    boxHpx = boxHpx,
                                    contentLocalRect = groupEffLocalRect,
                                    padRatioX = 1f,
                                    padRatioY = 1f,
                                    transform3D = layer.transform3D,
                                    flipH = layer.flipHorizontal,
                                    flipV = layer.flipVertical,
                                    extraPadPx = maxOf(boxWpx, boxHpx) * 0.14f
                                )
                            }
                            SelectionDotHandlesOverlay(
                                boxWpx = boxWpx,
                                boxHpx = boxHpx,
                                originX = groupOriginX,
                                originY = groupOriginY,
                                localRect = groupEffLocalRect,
                                dotColor = dotAccent,
                                targetLayer = layer,
                                parentScale = parentScale,
                                canvasZoom = canvasZoom,
                                hideVisuals = hideSelectionVisuals,
                                showPositionCorners = showPositionCorners,
                                canvasWpx = canvasWpx,
                                canvasHpx = canvasHpx,
                                rotationLocked = transformLocks.rotationLocked,
                                zoomLocked = transformLocks.zoomLocked,
                                onDeleteLayer = onDeleteLayer,
                                onFlipHorizontalLayer = onFlipHorizontalLayer,
                                onTransformLayer = onTransformLayer,
                                onBeginTransformTransaction = onBeginTransformTransaction,
                                onEndTransformTransaction = onEndTransformTransaction,
                                silhouetteLocalRect = visSilhouetteRect,
                                silhouetteKey = listOf(
                                    layer.children,
                                    canvasWpx,
                                    canvasHpx,
                                    baseUnitPx,
                                    density,
                                    layer.flipHorizontal,
                                    layer.flipVertical,
                                    imageBitmaps.size
                                ),
                                silhouetteDrawer = { nc, _, _ ->
                                    nc.save()
                                    nc.translate(-visSilhouetteRect.left, -visSilhouetteRect.top)
                                    if (layer.flipHorizontal || layer.flipVertical) {
                                        nc.scale(
                                            if (layer.flipHorizontal) -1f else 1f,
                                            if (layer.flipVertical) -1f else 1f,
                                            boxWpx * 0.5f,
                                            boxHpx * 0.5f
                                        )
                                    }
                                    nc.translate(boxWpx * 0.5f, boxHpx * 0.5f)
                                    layer.children.forEach { child ->
                                        renderGroupChildToAndroidCanvas(
                                            canvas = nc,
                                            layer = child,
                                            document = document,
                                            imageBitmaps = imageBitmaps,
                                            fontRenderEngine = fontRenderEngine,
                                            canvasWpx = canvasWpx,
                                            canvasHpx = canvasHpx,
                                            baseUnitPx = baseUnitPx,
                                            density = density,
                                            parentOpacity = 1f,
                                            parentScale = parentScale * layer.scale
                                        )
                                    }
                                    nc.restore()
                                }
                            )
                        }
                    }
                }
            }

            is ImageLayer -> {
                val bmp = imageBitmaps[layer.uriString]?.takeIf { !it.isRecycled }
                val hasVectorDrawing = layer.isDrawingLayer && layer.vectorStrokes.isNotEmpty()
                if (bmp != null || hasVectorDrawing) {
                    val refW = (bmp?.width ?: layer.originalWidth).coerceAtLeast(1)
                    val refH = (bmp?.height ?: layer.originalHeight).coerceAtLeast(1)
                    val cropNorm = layer.crop.normalized()
                    val srcW = ((cropNorm.right - cropNorm.left) * refW).roundToInt().coerceAtLeast(1)
                    val srcH = ((cropNorm.bottom - cropNorm.top) * refH).roundToInt().coerceAtLeast(1)
                    val imgRatio = srcW.toFloat() / srcH.toFloat()
                    val boxWpx = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
                    val boxHpx = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f
                    val fitModifier = Modifier.size(
                        width = with(LocalDensity.current) { boxWpx.toDp() },
                        height = with(LocalDensity.current) { boxHpx.toDp() }
                    )
                    val tightContentNorm = remember(bmp, layer.vectorStrokes, cropNorm, layer.cropShape) {
                        if (bmp != null) {
                            LayerEffectsHelper.computeTightOpaqueBoundsNorm(bmp, cropNorm, layer.cropShape)
                        } else {
                            DrawEngine.computeTightVectorBoundsNorm(layer.vectorStrokes, cropNorm, layer.cropShape)
                        }
                    }
                    val effectiveLiveCrop = layer.effectiveLiveCrop
                    val imgEffNorm = remember(tightContentNorm, effectiveLiveCrop, isBeingCropped, layer.flipHorizontal, layer.flipVertical) {
                        computeEffectiveNormalizedRect(tightContentNorm, effectiveLiveCrop, isBeingCropped, layer.flipHorizontal, layer.flipVertical)
                    }
                    val imgEffLocalRect = remember(imgEffNorm, boxWpx, boxHpx) {
                        RectF(
                            imgEffNorm.left * boxWpx,
                            imgEffNorm.top * boxHpx,
                            imgEffNorm.right * boxWpx,
                            imgEffNorm.bottom * boxHpx
                        )
                    }
                    val imgOriginX = (canvasWpx - boxWpx) * 0.5f
                    val imgOriginY = (canvasHpx - boxHpx) * 0.5f
                    val needsOffscreenEffect = !layer.transform3D.isIdentity() ||
                        !effectiveLiveCrop.isFull() ||
                        isBeingCropped ||
                        layer.blendMode != LayerBlendMode.NORMAL ||
                        layer.fillStyle.hasFill() ||
                        layer.effectStyle.hasEffects() ||
                        layer.adjustments.hasHslTargets() ||
                        !layer.eraseMaskUri.isNullOrBlank()

                    if (needsOffscreenEffect) {
                        val fillMediaBmp = layer.fillStyle.fillMediaUri?.let { imageBitmaps[it] }
                        val eraseMaskBmp = layer.eraseMaskUri?.let { imageBitmaps[it] }
                        val targetMaxDim = if (layer.isDrawingLayer) 2800 else 1800
                        val effectScale = (900f / maxOf(boxWpx, boxHpx).coerceAtLeast(1f)).coerceIn(0.6f, 2.5f)
                        val preparedPair = remember(
                            bmp,
                            layer.vectorStrokes,
                            refW,
                            refH,
                            cropNorm,
                            layer.cropShape,
                            layer.adjustments,
                            layer.tintColorArgb,
                            layer.fillStyle,
                            fillMediaBmp,
                            layer.effectStyle,
                            layer.eraseMaskUri,
                            eraseMaskBmp,
                            effectScale,
                            targetMaxDim
                        ) {
                            val rawImg = if (hasVectorDrawing) {
                                buildPreparedVectorDrawingBitmap(
                                    strokes = layer.vectorStrokes,
                                    refW = refW,
                                    refH = refH,
                                    cropNorm = cropNorm,
                                    cropShape = layer.cropShape,
                                    adjustments = layer.adjustments,
                                    tintColorArgb = layer.tintColorArgb,
                                    maxDim = targetMaxDim
                                )
                            } else {
                                buildPreparedImageBitmap(
                                    bmp = bmp!!,
                                    cropNorm = cropNorm,
                                    cropShape = layer.cropShape,
                                    adjustments = layer.adjustments,
                                    tintColorArgb = layer.tintColorArgb,
                                    maxDim = targetMaxDim
                                )
                            }
                            val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                                sourceBmp = rawImg,
                                fillStyle = layer.fillStyle,
                                fillMediaBmp = fillMediaBmp,
                                effectStyle = layer.effectStyle,
                                applyOuterStrokeAndShadow = true,
                                effectScale = effectScale
                            )
                            if (eff.bitmap !== rawImg) {
                                rawImg.recycle()
                            }
                            val prX = eff.bitmap.width.toFloat() / rawImg.width.coerceAtLeast(1).toFloat()
                            val prY = eff.bitmap.height.toFloat() / rawImg.height.coerceAtLeast(1).toFloat()
                            val finalImgBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                                sourceBmp = eff.bitmap,
                                eraseMaskBmp = eraseMaskBmp,
                                padRatioX = prX,
                                padRatioY = prY,
                                recycleSourceOnReplace = true
                            )
                            Triple(finalImgBmp, prX, prY)
                        }
                        val styledBmp = preparedPair.first
                        val prX = preparedPair.second
                        val prY = preparedPair.third

                        val meshBounds = remember(boxWpx, boxHpx, layer.transform3D) {
                            LayerTransformMatrix.computeMeshBoundingBox(boxWpx, boxHpx, layer.transform3D)
                        }
                        val hitBounds = remember(imgEffLocalRect, boxWpx, boxHpx, layer.transform3D) {
                            val effQuad = LayerTransformMatrix.mapQuadForRect(
                                left = imgEffLocalRect.left,
                                top = imgEffLocalRect.top,
                                right = imgEffLocalRect.right,
                                bottom = imgEffLocalRect.bottom,
                                boxW = boxWpx,
                                boxH = boxHpx,
                                transform3D = layer.transform3D
                            )
                            LayerTransformMatrix.computeQuadBoundingBox(effQuad, paddingPx = 0f)
                        }

                        Box(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .then(fitModifier)
                                    .graphicsLayer {
                                        scaleX = if (layer.flipHorizontal) -1f else 1f
                                        scaleY = if (layer.flipVertical) -1f else 1f
                                    }
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawIntoCanvas { canvas ->
                                        val nc = canvas.nativeCanvas
                                        val localBounds = LayerTransformMatrix.computeMeshBoundingBox(
                                            size.width,
                                            size.height,
                                            layer.transform3D
                                        )
                                        val sc = if (!isBeingCropped && !effectiveLiveCrop.isFull()) {
                                            nc.save().also {
                                                LayerEffectsHelper.clipLiveCropRect(nc, effectiveLiveCrop, localBounds)
                                            }
                                        } else null
                                        LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                                            canvas = nc,
                                            bmp = styledBmp,
                                            boxW = size.width,
                                            boxH = size.height,
                                            transform3D = layer.transform3D,
                                            blendMode = layer.blendMode,
                                            alphaInt = paintAlphaInt,
                                            padRatioX = prX,
                                            padRatioY = prY
                                        )
                                        if (sc != null) {
                                            nc.restoreToCount(sc)
                                        }
                                    }
                                }
                            }

                            if (isBeingCropped) {
                                val tightDrawingSeed = if (layer.isDrawingLayer) {
                                    ImageCropRect(
                                        left = tightContentNorm.left,
                                        top = tightContentNorm.top,
                                        right = tightContentNorm.right,
                                        bottom = tightContentNorm.bottom
                                    ).normalized()
                                } else null
                                val displayCrop = if (layer.isDrawingLayer && layer.liveCrop.isFull() && tightDrawingSeed != null) {
                                    tightDrawingSeed
                                } else {
                                    layer.liveCrop.normalized()
                                }
                                val maskBounds = if (layer.isDrawingLayer) {
                                    val ml = minOf(tightContentNorm.left, displayCrop.left).coerceIn(0f, 1f)
                                    val mt = minOf(tightContentNorm.top, displayCrop.top).coerceIn(0f, 1f)
                                    val mr = maxOf(tightContentNorm.right, displayCrop.right).coerceIn(ml, 1f)
                                    val mb = maxOf(tightContentNorm.bottom, displayCrop.bottom).coerceIn(mt, 1f)
                                    RectF(ml, mt, mr, mb)
                                } else {
                                    RectF(0f, 0f, 1f, 1f)
                                }
                                val wrappedUpdateCrop: ((ImageCropRect) -> ImageCropRect) -> Unit = { updater ->
                                    onUpdateCropTransient { cur ->
                                        val seed = if (layer.isDrawingLayer && cur.isFull() && tightDrawingSeed != null) {
                                            tightDrawingSeed
                                        } else cur
                                        updater(seed)
                                    }
                                }
                                val wrappedCommitCrop: ((ImageCropRect) -> ImageCropRect) -> Unit = { updater ->
                                    onCommitCrop { cur ->
                                        val seed = if (layer.isDrawingLayer && cur.isFull() && tightDrawingSeed != null) {
                                            tightDrawingSeed
                                        } else cur
                                        updater(seed)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                (imgOriginX + meshBounds.minX).roundToInt(),
                                                (imgOriginY + meshBounds.minY).roundToInt()
                                            )
                                        }
                                        .size(
                                            width = with(LocalDensity.current) { meshBounds.width.toDp() },
                                            height = with(LocalDensity.current) { meshBounds.height.toDp() }
                                        )
                                ) {
                                    InteractiveCropOverlay(
                                        crop = displayCrop,
                                        maskBoundsNorm = maskBounds,
                                        effectiveScaleX = (layer.scale * layer.stretchX * parentScale * canvasZoom).coerceAtLeast(0.05f),
                                        effectiveScaleY = (layer.scale * layer.stretchY * parentScale * canvasZoom).coerceAtLeast(0.05f),
                                        hideVisuals = hideSelectionVisuals,
                                        onBeginTransaction = onBeginTransformTransaction,
                                        onUpdateTransient = wrappedUpdateCrop,
                                        onCommit = wrappedCommitCrop
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                (imgOriginX + hitBounds.minX).roundToInt(),
                                                (imgOriginY + hitBounds.minY).roundToInt()
                                            )
                                        }
                                        .size(
                                            width = with(LocalDensity.current) { hitBounds.width.toDp() },
                                            height = with(LocalDensity.current) { hitBounds.height.toDp() }
                                        )
                                        .then(bodyGestureModifier)
                                        .testTag("layer_hit_box_${layer.id}")
                                )
                            }

                            if (isBeingStretched) {
                                StretchHandlesOverlay(
                                    targetLayer = layer,
                                    boxWpx = boxWpx,
                                    boxHpx = boxHpx,
                                    originX = imgOriginX,
                                    originY = imgOriginY,
                                    localRect = imgEffLocalRect,
                                    parentScale = parentScale,
                                    canvasZoom = canvasZoom,
                                    canvasWpx = canvasWpx,
                                    canvasHpx = canvasHpx,
                                    hideVisuals = hideSelectionVisuals,
                                    onBeginTransaction = onBeginTransformTransaction,
                                    onEndTransaction = onEndTransformTransaction,
                                    onAnchoredStretch = onAnchoredStretch
                                )
                            } else if (showDots && parentGroup == null) {
                                val visSilhouetteRect = remember(
                                    imgEffLocalRect,
                                    boxWpx,
                                    boxHpx,
                                    prX,
                                    prY,
                                    layer.transform3D,
                                    layer.flipHorizontal,
                                    layer.flipVertical
                                ) {
                                    computeVisualSilhouetteLocalRect(
                                        boxWpx = boxWpx,
                                        boxHpx = boxHpx,
                                        contentLocalRect = imgEffLocalRect,
                                        padRatioX = prX,
                                        padRatioY = prY,
                                        transform3D = layer.transform3D,
                                        flipH = layer.flipHorizontal,
                                        flipV = layer.flipVertical
                                    )
                                }
                                SelectionDotHandlesOverlay(
                                    boxWpx = boxWpx,
                                    boxHpx = boxHpx,
                                    originX = imgOriginX,
                                    originY = imgOriginY,
                                    localRect = imgEffLocalRect,
                                    dotColor = dotAccent,
                                    targetLayer = layer,
                                    parentScale = parentScale,
                                    canvasZoom = canvasZoom,
                                    hideVisuals = hideSelectionVisuals,
                                    showPositionCorners = showPositionCorners,
                                    canvasWpx = canvasWpx,
                                    canvasHpx = canvasHpx,
                                    rotationLocked = transformLocks.rotationLocked,
                                    zoomLocked = transformLocks.zoomLocked,
                                    onDeleteLayer = onDeleteLayer,
                                    onFlipHorizontalLayer = onFlipHorizontalLayer,
                                    onTransformLayer = onTransformLayer,
                                    onBeginTransformTransaction = onBeginTransformTransaction,
                                    onEndTransformTransaction = onEndTransformTransaction,
                                    silhouetteLocalRect = visSilhouetteRect,
                                    silhouetteKey = listOf(
                                        styledBmp,
                                        effectiveLiveCrop,
                                        isBeingCropped,
                                        layer.transform3D,
                                        layer.flipHorizontal,
                                        layer.flipVertical
                                    ),
                                    silhouetteDrawer = { nc, _, _ ->
                                        nc.save()
                                        nc.translate(-visSilhouetteRect.left, -visSilhouetteRect.top)
                                        if (layer.flipHorizontal || layer.flipVertical) {
                                            nc.scale(
                                                if (layer.flipHorizontal) -1f else 1f,
                                                if (layer.flipVertical) -1f else 1f,
                                                boxWpx * 0.5f,
                                                boxHpx * 0.5f
                                            )
                                        }
                                        if (!isBeingCropped && !effectiveLiveCrop.isFull()) {
                                            val localBounds = LayerTransformMatrix.computeMeshBoundingBox(boxWpx, boxHpx, layer.transform3D)
                                            LayerEffectsHelper.clipLiveCropRect(nc, effectiveLiveCrop, localBounds)
                                        }
                                        LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                                            canvas = nc,
                                            bmp = styledBmp,
                                            boxW = boxWpx,
                                            boxH = boxHpx,
                                            transform3D = layer.transform3D,
                                            blendMode = LayerBlendMode.NORMAL,
                                            alphaInt = 255,
                                            padRatioX = prX,
                                            padRatioY = prY
                                        )
                                        nc.restore()
                                    }
                                )
                            }

                        }
                    } else {
                        val adjColorFilter = remember(layer.adjustments) {
                            if (layer.adjustments.isIdentity()) null
                            else {
                                val androidMatrix = MediaStorageManager.buildColorMatrix(layer.adjustments)
                                ColorFilter.colorMatrix(ColorMatrix(androidMatrix.array))
                            }
                        }

                        Box(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .then(fitModifier)
                                    .graphicsLayer {
                                        scaleX = if (layer.flipHorizontal) -1f else 1f
                                        scaleY = if (layer.flipVertical) -1f else 1f
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(if (layer.cropShape == ImageCropShape.CIRCLE) CircleShape else RectangleShape)
                                        .graphicsLayer {
                                            compositingStrategy = if (!hasVectorDrawing && layer.tintColorArgb != null) {
                                                CompositingStrategy.Offscreen
                                            } else {
                                                CompositingStrategy.Auto
                                            }
                                        }
                                ) {
                                    if (hasVectorDrawing) {
                                        val androidColorMatrixFilter = remember(layer.adjustments) {
                                            if (layer.adjustments.isIdentity()) null
                                            else ColorMatrixColorFilter(MediaStorageManager.buildColorMatrix(layer.adjustments))
                                        }
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            drawIntoCanvas { canvas ->
                                                DrawEngine.renderVectorStrokesToCanvas(
                                                    canvas = canvas.nativeCanvas,
                                                    strokes = layer.vectorStrokes,
                                                    dstRect = RectF(0f, 0f, size.width, size.height),
                                                    cropNorm = cropNorm,
                                                    cropShape = layer.cropShape,
                                                    paintColorFilter = androidColorMatrixFilter,
                                                    layerAlphaInt = 255,
                                                    tintColorArgb = layer.tintColorArgb?.toInt(),
                                                    vignette = layer.adjustments.vignette
                                                )
                                            }
                                        }
                                    } else {
                                        val safeBmp = bmp!!
                                        if (cropNorm.isFull()) {
                                            val imageBmp = remember(safeBmp) { safeBmp.asImageBitmap() }
                                            Image(
                                                bitmap = imageBmp,
                                                contentDescription = layer.name,
                                                contentScale = ContentScale.Fit,
                                                colorFilter = adjColorFilter,
                                                filterQuality = FilterQuality.High,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            val imageBmp = remember(safeBmp) { safeBmp.asImageBitmap() }
                                            Canvas(modifier = Modifier.fillMaxSize()) {
                                                val srcOffset = IntOffset(
                                                    (cropNorm.left * safeBmp.width).roundToInt().coerceIn(0, (safeBmp.width - 1).coerceAtLeast(0)),
                                                    (cropNorm.top * safeBmp.height).roundToInt().coerceIn(0, (safeBmp.height - 1).coerceAtLeast(0))
                                                )
                                                drawImage(
                                                    image = imageBmp,
                                                    srcOffset = srcOffset,
                                                    srcSize = IntSize(
                                                        srcW.coerceAtMost(safeBmp.width - srcOffset.x),
                                                        srcH.coerceAtMost(safeBmp.height - srcOffset.y)
                                                    ),
                                                    dstOffset = IntOffset.Zero,
                                                    dstSize = IntSize(
                                                        size.width.roundToInt().coerceAtLeast(1),
                                                        size.height.roundToInt().coerceAtLeast(1)
                                                    ),
                                                    colorFilter = adjColorFilter,
                                                    filterQuality = FilterQuality.High
                                                )
                                            }
                                        }

                                        layer.tintColorArgb?.let { tintLong ->
                                            Canvas(modifier = Modifier.fillMaxSize()) {
                                                drawRect(
                                                    color = Color(tintLong.toInt()),
                                                    blendMode = BlendMode.SrcAtop
                                                )
                                            }
                                        }
                                    }
                                }

                                if (!hasVectorDrawing && layer.adjustments.vignette > 0.01f) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val vAlpha = layer.adjustments.vignette.coerceIn(0f, 1f) * 0.8f
                                        drawRect(
                                            brush = Brush.radialGradient(
                                                colors = listOf(
                                                    Color.Transparent,
                                                    Color.Black.copy(alpha = vAlpha * 0.35f),
                                                    Color.Black.copy(alpha = vAlpha)
                                                ),
                                                center = Offset(size.width / 2f, size.height / 2f),
                                                radius = size.maxDimension * 0.72f
                                            )
                                        )
                                    }
                                }
                            }

                            // Tight hit box matching actual non-transparent pixels & crop bounds
                            Box(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (imgOriginX + imgEffLocalRect.left).roundToInt(),
                                            (imgOriginY + imgEffLocalRect.top).roundToInt()
                                        )
                                    }
                                    .size(
                                        width = with(LocalDensity.current) { imgEffLocalRect.width().coerceAtLeast(1f).toDp() },
                                        height = with(LocalDensity.current) { imgEffLocalRect.height().coerceAtLeast(1f).toDp() }
                                    )
                                    .then(bodyGestureModifier)
                                    .testTag("layer_hit_box_${layer.id}")
                            )

                            if (isBeingStretched) {
                                StretchHandlesOverlay(
                                    targetLayer = layer,
                                    boxWpx = boxWpx,
                                    boxHpx = boxHpx,
                                    originX = imgOriginX,
                                    originY = imgOriginY,
                                    localRect = imgEffLocalRect,
                                    parentScale = parentScale,
                                    canvasZoom = canvasZoom,
                                    canvasWpx = canvasWpx,
                                    canvasHpx = canvasHpx,
                                    hideVisuals = hideSelectionVisuals,
                                    onBeginTransaction = onBeginTransformTransaction,
                                    onEndTransaction = onEndTransformTransaction,
                                    onAnchoredStretch = onAnchoredStretch
                                )
                            } else if (showDots && parentGroup == null) {
                                val visSilhouetteRect = remember(imgEffLocalRect, boxWpx, boxHpx) {
                                    computeVisualSilhouetteLocalRect(
                                        boxWpx = boxWpx,
                                        boxHpx = boxHpx,
                                        contentLocalRect = imgEffLocalRect,
                                        padRatioX = 1f,
                                        padRatioY = 1f,
                                        transform3D = layer.transform3D,
                                        flipH = layer.flipHorizontal,
                                        flipV = layer.flipVertical
                                    )
                                }
                                SelectionDotHandlesOverlay(
                                    boxWpx = boxWpx,
                                    boxHpx = boxHpx,
                                    originX = imgOriginX,
                                    originY = imgOriginY,
                                    localRect = imgEffLocalRect,
                                    dotColor = dotAccent,
                                    targetLayer = layer,
                                    parentScale = parentScale,
                                    canvasZoom = canvasZoom,
                                    hideVisuals = hideSelectionVisuals,
                                    showPositionCorners = showPositionCorners,
                                    canvasWpx = canvasWpx,
                                    canvasHpx = canvasHpx,
                                    rotationLocked = transformLocks.rotationLocked,
                                    zoomLocked = transformLocks.zoomLocked,
                                    onDeleteLayer = onDeleteLayer,
                                    onFlipHorizontalLayer = onFlipHorizontalLayer,
                                    onTransformLayer = onTransformLayer,
                                    onBeginTransformTransaction = onBeginTransformTransaction,
                                    onEndTransformTransaction = onEndTransformTransaction,
                                    silhouetteLocalRect = visSilhouetteRect,
                                    silhouetteKey = listOf(
                                        bmp,
                                        layer.vectorStrokes,
                                        cropNorm,
                                        layer.cropShape,
                                        layer.flipHorizontal,
                                        layer.flipVertical
                                    ),
                                    silhouetteDrawer = { nc, _, _ ->
                                        nc.save()
                                        nc.translate(-visSilhouetteRect.left, -visSilhouetteRect.top)
                                        if (layer.flipHorizontal || layer.flipVertical) {
                                            nc.scale(
                                                if (layer.flipHorizontal) -1f else 1f,
                                                if (layer.flipVertical) -1f else 1f,
                                                boxWpx * 0.5f,
                                                boxHpx * 0.5f
                                            )
                                        }
                                        val dst = RectF(0f, 0f, boxWpx, boxHpx)
                                        if (hasVectorDrawing) {
                                            DrawEngine.renderVectorStrokesToCanvas(
                                                canvas = nc,
                                                strokes = layer.vectorStrokes,
                                                dstRect = dst,
                                                cropNorm = cropNorm,
                                                cropShape = layer.cropShape
                                            )
                                        } else if (bmp != null) {
                                            if (layer.cropShape == ImageCropShape.CIRCLE) {
                                                val oval = android.graphics.Path().apply {
                                                    addOval(dst, android.graphics.Path.Direction.CW)
                                                }
                                                nc.clipPath(oval)
                                            }
                                            val srcRect = AndroidRect(
                                                (cropNorm.left * bmp.width).roundToInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0)),
                                                (cropNorm.top * bmp.height).roundToInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0)),
                                                (cropNorm.right * bmp.width).roundToInt().coerceIn(1, bmp.width.coerceAtLeast(1)),
                                                (cropNorm.bottom * bmp.height).roundToInt().coerceIn(1, bmp.height.coerceAtLeast(1))
                                            )
                                            val p = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
                                            nc.drawBitmap(bmp, srcRect, dst, p)
                                        }
                                        nc.restore()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            is TextLayer -> {
                val effPx = layer.fontSizeSp * density
                val maxBoxW = (canvasWpx * 0.92f).coerceAtLeast(64f)
                val exactWrapPx = layer.wrapWidthNorm?.let { (it * canvasWpx).coerceIn(24f, maxBoxW) }
                val measured = remember(
                    layer.text,
                    layer.fontId,
                    layer.fontSizeSp,
                    layer.isBold,
                    layer.isItalic,
                    layer.isUnderline,
                    layer.isStrikethrough,
                    layer.letterSpacing,
                    layer.wordSpacing,
                    layer.lineSpacingMultiplier,
                    layer.align,
                    layer.wrapWidthNorm,
                    layer.strokeWidth,
                    layer.bgPillEnabled,
                    layer.accent,
                    layer.preset,
                    document.emojiSourceMode,
                    document.appEmojiFontId,
                    maxBoxW
                ) {
                    fontRenderEngine.measureTextLayerBounds(
                        layer = layer,
                        effectiveFontSizePx = effPx,
                        maxWidthPx = maxBoxW,
                        emojiSourceMode = document.emojiSourceMode,
                        appEmojiFontId = document.appEmojiFontId,
                        exactWrapWidthPx = exactWrapPx
                    )
                }
                val tightMeasured = remember(
                    layer.text,
                    layer.fontId,
                    layer.fontSizeSp,
                    layer.isBold,
                    layer.isItalic,
                    layer.isUnderline,
                    layer.isStrikethrough,
                    layer.letterSpacing,
                    layer.wordSpacing,
                    layer.lineSpacingMultiplier,
                    layer.align,
                    layer.wrapWidthNorm,
                    layer.strokeWidth,
                    document.emojiSourceMode,
                    document.appEmojiFontId,
                    maxBoxW
                ) {
                    fontRenderEngine.measureTightTextBounds(
                        layer = layer,
                        effectiveFontSizePx = effPx,
                        maxWidthPx = maxBoxW,
                        emojiSourceMode = document.emojiSourceMode,
                        appEmojiFontId = document.appEmojiFontId,
                        exactWrapWidthPx = exactWrapPx
                    )
                }
                val boxWpx = measured.widthPx.coerceAtLeast(4f)
                val boxHpx = measured.heightPx.coerceAtLeast(4f)
                val boxWdp = with(LocalDensity.current) { boxWpx.toDp() }
                val boxHdp = with(LocalDensity.current) { boxHpx.toDp() }

                val tightWpx = tightMeasured.widthPx.coerceIn(4f, boxWpx)
                val tightHpx = tightMeasured.heightPx.coerceIn(4f, boxHpx)
                val tightInsetX = ((boxWpx - tightWpx) * 0.5f / boxWpx).coerceIn(0f, 0.49f)
                val tightInsetY = ((boxHpx - tightHpx) * 0.5f / boxHpx).coerceIn(0f, 0.49f)
                val tightBaseNorm = remember(tightInsetX, tightInsetY) {
                    RectF(tightInsetX, tightInsetY, 1f - tightInsetX, 1f - tightInsetY)
                }

                val effectiveLiveCrop = layer.effectiveLiveCrop
                val textEffNorm = remember(tightBaseNorm, effectiveLiveCrop, isBeingCropped, layer.flipHorizontal, layer.flipVertical) {
                    computeEffectiveNormalizedRect(tightBaseNorm, effectiveLiveCrop, isBeingCropped, layer.flipHorizontal, layer.flipVertical)
                }
                val textEffLocalRect = remember(textEffNorm, boxWpx, boxHpx) {
                    RectF(
                        textEffNorm.left * boxWpx,
                        textEffNorm.top * boxHpx,
                        textEffNorm.right * boxWpx,
                        textEffNorm.bottom * boxHpx
                    )
                }

                val textOriginX = (canvasWpx - boxWpx) * 0.5f
                val textOriginY = (canvasHpx - boxHpx) * 0.5f

                val rawUniformZoom = (layer.scale * parentScale * canvasZoom).coerceIn(1f, 16f)
                val quantizedZoom = when {
                    rawUniformZoom <= 1.25f -> 1f
                    rawUniformZoom <= 1.85f -> 1.5f
                    rawUniformZoom <= 2.65f -> 2.25f
                    rawUniformZoom <= 3.5f -> 3f
                    rawUniformZoom <= 5.0f -> 4f
                    rawUniformZoom <= 7.0f -> 6f
                    rawUniformZoom <= 10.0f -> 8f
                    rawUniformZoom <= 14.0f -> 12f
                    else -> 16f
                }
                val renderScale = quantizedZoom.coerceIn(1f, (2048f / effPx.coerceAtLeast(1f)).coerceAtLeast(1f))
                val useOffscreenText = !layer.transform3D.isIdentity() ||
                    layer.blendMode != LayerBlendMode.NORMAL ||
                    layer.fillStyle.hasFill() ||
                    !effectiveLiveCrop.isFull() ||
                    isBeingCropped ||
                    !layer.eraseMaskUri.isNullOrBlank()

                if (useOffscreenText) {
                    val texScale = quantizedZoom
                        .coerceAtMost(960f / maxOf(boxWpx, boxHpx).coerceAtLeast(1f))
                        .coerceAtLeast(0.25f)
                    val fillMediaBmp = layer.fillStyle.fillMediaUri?.let { imageBitmaps[it] }
                    val eraseMaskBmp = layer.eraseMaskUri?.let { imageBitmaps[it] }
                    val bakeCroppedTextEffects = !isBeingCropped && !effectiveLiveCrop.isFull()
                    val preparedTextPair = remember(
                        layer.text,
                        layer.fontId,
                        layer.fontSizeSp,
                        layer.colorArgb,
                        layer.isBold,
                        layer.isItalic,
                        layer.isUnderline,
                        layer.isStrikethrough,
                        layer.glowEnabled,
                        layer.glowColorArgb,
                        layer.glowSpread,
                        layer.glowSize,
                        layer.strokeWidth,
                        layer.strokeColorArgb,
                        layer.bgPillEnabled,
                        layer.bgPillColorArgb,
                        layer.letterSpacing,
                        layer.wordSpacing,
                        layer.spacingEnabled,
                        layer.lineSpacingMultiplier,
                        layer.align,
                        layer.wrapWidthNorm,
                        layer.accent,
                        layer.preset,
                        layer.fillStyle,
                        fillMediaBmp,
                        layer.eraseMaskUri,
                        eraseMaskBmp,
                        bakeCroppedTextEffects,
                        effectiveLiveCrop,
                        document.emojiSourceMode,
                        document.appEmojiFontId,
                        boxWpx,
                        boxHpx,
                        texScale
                    ) {
                        if (bakeCroppedTextEffects) {
                            val croppedRes = LayerEffectsHelper.renderCroppedTextWithOuterEffects(
                                layer = layer,
                                fontRenderEngine = fontRenderEngine,
                                effectiveFontSizePx = effPx,
                                maxWidthPx = maxBoxW,
                                exactWrapWidthPx = exactWrapPx,
                                emojiSourceMode = document.emojiSourceMode,
                                appEmojiFontId = document.appEmojiFontId,
                                boxWpx = boxWpx,
                                boxHpx = boxHpx,
                                texScale = texScale,
                                fillMediaBmp = fillMediaBmp,
                                eraseMaskBmp = eraseMaskBmp,
                                applyEraseMask = true,
                                maxPrepDim = 1200,
                                maxOutputDim = 2048,
                                liveCrop = effectiveLiveCrop
                            )
                            Triple(croppedRes.bitmap, croppedRes.padRatioX, croppedRes.padRatioY)
                        } else {
                            val tw = (boxWpx * texScale).roundToInt().coerceIn(24, 1200)
                            val th = (boxHpx * texScale).roundToInt().coerceIn(24, 1200)
                            val glowBleed = if (layer.glowEnabled) {
                                (((layer.glowSpread * 0.25f) + (layer.glowSize * 0.75f) + 6f) * (effPx / 36f) * texScale * 1.4f)
                                    .roundToInt().coerceIn(0, 220)
                            } else 0
                            val accentBleed = run {
                                val active = layer.accent.effectiveEnabledEffects()
                                if (active.isEmpty()) 0 else {
                                    var maxRawBleed = 0f
                                    for (effectMode in active) {
                                        val rawBleed = when (effectMode) {
                                            com.example.model.LayerAccentMode.OUTLINE,
                                            com.example.model.LayerAccentMode.REVERSE_OUTLINE -> layer.accent.outlineWidth * 1.7f + 8f
                                            com.example.model.LayerAccentMode.BACKGROUND,
                                            com.example.model.LayerAccentMode.REVERSE_BACKGROUND -> layer.accent.bgPadding.coerceAtLeast(0f) * 1.7f + 10f
                                            com.example.model.LayerAccentMode.THREE_D ->
                                                layer.accent.threeDDepth.coerceAtLeast(0f) + layer.accent.threeDBlur.coerceAtLeast(0f) * 1.5f + layer.accent.threeDRimWidth * 2f + 12f
                                            com.example.model.LayerAccentMode.SHADOW ->
                                                layer.accent.shadowThickness.coerceIn(0f, 40f) + layer.accent.shadowDistance.coerceIn(0f, 60f) * 1.2f + 10f
                                            com.example.model.LayerAccentMode.NONE -> 0f
                                        }
                                        maxRawBleed = maxOf(maxRawBleed, rawBleed)
                                    }
                                    (maxRawBleed * (effPx / 36f) * texScale).roundToInt().coerceIn(0, 480)
                                }
                            }
                            val totalBleed = maxOf(glowBleed, accentBleed)
                            val fullTw = (tw + totalBleed * 2).coerceAtMost(2048)
                            val fullTh = (th + totalBleed * 2).coerceAtMost(2048)
                            val rawTxtBmp = Bitmap.createBitmap(fullTw, fullTh, Bitmap.Config.ARGB_8888).also { bmp ->
                                val tc = AndroidCanvas(bmp)
                                tc.translate(fullTw / 2f, fullTh / 2f)
                                fontRenderEngine.drawTextLayerOnCanvas(
                                    canvas = tc,
                                    layer = layer.copy(opacity = 1f),
                                    effectiveFontSizePx = effPx * texScale,
                                    maxWidthPx = maxBoxW * texScale,
                                    emojiSourceMode = document.emojiSourceMode,
                                    appEmojiFontId = document.appEmojiFontId,
                                    exactWrapWidthPx = exactWrapPx?.let { it * texScale },
                                    fillStyle = layer.fillStyle,
                                    fillMediaBmp = fillMediaBmp
                                )
                            }
                            val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                                sourceBmp = rawTxtBmp,
                                fillStyle = layer.fillStyle,
                                fillMediaBmp = fillMediaBmp,
                                effectStyle = layer.effectStyle,
                                applyOuterStrokeAndShadow = false,
                                effectScale = texScale,
                                applyFill = false
                            )
                            if (eff.bitmap !== rawTxtBmp) {
                                rawTxtBmp.recycle()
                            }
                            val prX = eff.bitmap.width.toFloat() / tw.toFloat()
                            val prY = eff.bitmap.height.toFloat() / th.toFloat()
                            val finalTxtBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                                sourceBmp = eff.bitmap,
                                eraseMaskBmp = eraseMaskBmp,
                                padRatioX = prX,
                                padRatioY = prY,
                                recycleSourceOnReplace = true
                            )
                            Triple(finalTxtBmp, prX, prY)
                        }
                    }
                    val styledTextBmp = preparedTextPair.first
                    val prX = preparedTextPair.second
                    val prY = preparedTextPair.third

                    val meshBounds = remember(boxWpx, boxHpx, layer.transform3D) {
                        LayerTransformMatrix.computeMeshBoundingBox(boxWpx, boxHpx, layer.transform3D)
                    }
                    val hitBounds = remember(textEffLocalRect, boxWpx, boxHpx, layer.transform3D) {
                        val effQuad = LayerTransformMatrix.mapQuadForRect(
                            left = textEffLocalRect.left,
                            top = textEffLocalRect.top,
                            right = textEffLocalRect.right,
                            bottom = textEffLocalRect.bottom,
                            boxW = boxWpx,
                            boxH = boxHpx,
                            transform3D = layer.transform3D
                        )
                        LayerTransformMatrix.computeQuadBoundingBox(effQuad, paddingPx = 0f)
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(width = boxWdp, height = boxHdp)
                                .graphicsLayer {
                                    scaleX = if (layer.flipHorizontal) -1f else 1f
                                    scaleY = if (layer.flipVertical) -1f else 1f
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawIntoCanvas { canvas ->
                                    val nc = canvas.nativeCanvas
                                    val localBounds = LayerTransformMatrix.computeMeshBoundingBox(
                                        size.width,
                                        size.height,
                                        layer.transform3D
                                    )
                                    val sc = if (!isBeingCropped && !effectiveLiveCrop.isFull() && !bakeCroppedTextEffects) {
                                        nc.save().also {
                                            LayerEffectsHelper.clipLiveCropRect(nc, effectiveLiveCrop, localBounds)
                                        }
                                    } else null
                                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                                        canvas = nc,
                                        bmp = styledTextBmp,
                                        boxW = size.width,
                                        boxH = size.height,
                                        transform3D = layer.transform3D,
                                        blendMode = layer.blendMode,
                                        alphaInt = paintAlphaInt,
                                        padRatioX = prX,
                                        padRatioY = prY
                                    )
                                    if (sc != null) {
                                        nc.restoreToCount(sc)
                                    }
                                }
                            }
                        }

                        if (isBeingCropped) {
                            Box(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (textOriginX + meshBounds.minX).roundToInt(),
                                            (textOriginY + meshBounds.minY).roundToInt()
                                        )
                                    }
                                    .size(
                                        width = with(LocalDensity.current) { meshBounds.width.toDp() },
                                        height = with(LocalDensity.current) { meshBounds.height.toDp() }
                                    )
                            ) {
                                InteractiveCropOverlay(
                                    crop = layer.liveCrop.normalized(),
                                    effectiveScaleX = (layer.scale * layer.stretchX * parentScale * canvasZoom).coerceAtLeast(0.05f),
                                    effectiveScaleY = (layer.scale * layer.stretchY * parentScale * canvasZoom).coerceAtLeast(0.05f),
                                    hideVisuals = hideSelectionVisuals,
                                    onBeginTransaction = onBeginTransformTransaction,
                                    onUpdateTransient = onUpdateCropTransient,
                                    onCommit = onCommitCrop
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (textOriginX + hitBounds.minX).roundToInt(),
                                            (textOriginY + hitBounds.minY).roundToInt()
                                        )
                                    }
                                    .size(
                                        width = with(LocalDensity.current) { hitBounds.width.toDp() },
                                        height = with(LocalDensity.current) { hitBounds.height.toDp() }
                                    )
                                    .then(bodyGestureModifier)
                                    .testTag("layer_hit_box_${layer.id}")
                            )
                        }

                        if (isBeingStretched) {
                            StretchHandlesOverlay(
                                targetLayer = layer,
                                boxWpx = boxWpx,
                                boxHpx = boxHpx,
                                originX = textOriginX,
                                originY = textOriginY,
                                localRect = textEffLocalRect,
                                parentScale = parentScale,
                                canvasZoom = canvasZoom,
                                canvasWpx = canvasWpx,
                                canvasHpx = canvasHpx,
                                hideVisuals = hideSelectionVisuals,
                                onBeginTransaction = onBeginTransformTransaction,
                                onEndTransaction = onEndTransformTransaction,
                                onAnchoredStretch = onAnchoredStretch
                            )
                        } else if (showDots && parentGroup == null) {
                            val visSilhouetteRect = remember(
                                textEffLocalRect,
                                boxWpx,
                                boxHpx,
                                prX,
                                prY,
                                layer.transform3D,
                                layer.flipHorizontal,
                                layer.flipVertical
                            ) {
                                computeVisualSilhouetteLocalRect(
                                    boxWpx = boxWpx,
                                    boxHpx = boxHpx,
                                    contentLocalRect = textEffLocalRect,
                                    padRatioX = prX,
                                    padRatioY = prY,
                                    transform3D = layer.transform3D,
                                    flipH = layer.flipHorizontal,
                                    flipV = layer.flipVertical
                                )
                            }
                            TextSelectionHandlesOverlay(
                                boxWpx = boxWpx,
                                boxHpx = boxHpx,
                                originX = textOriginX,
                                originY = textOriginY,
                                localRect = textEffLocalRect,
                                dotColor = dotAccent,
                                targetLayer = layer,
                                parentScale = parentScale,
                                canvasZoom = canvasZoom,
                                hideVisuals = hideSelectionVisuals,
                                showPositionCorners = showPositionCorners,
                                canvasWpx = canvasWpx,
                                canvasHpx = canvasHpx,
                                rotationLocked = transformLocks.rotationLocked,
                                zoomLocked = transformLocks.zoomLocked,
                                onDeleteLayer = onDeleteLayer,
                                onFlipHorizontalLayer = onFlipHorizontalLayer,
                                onTransformLayer = onTransformLayer,
                                onBeginTransformTransaction = onBeginTransformTransaction,
                                onEndTransformTransaction = onEndTransformTransaction,
                                silhouetteLocalRect = visSilhouetteRect,
                                silhouetteKey = listOf(
                                    styledTextBmp,
                                    effectiveLiveCrop,
                                    isBeingCropped,
                                    bakeCroppedTextEffects,
                                    layer.transform3D,
                                    layer.flipHorizontal,
                                    layer.flipVertical
                                ),
                                silhouetteDrawer = { nc, _, _ ->
                                    nc.save()
                                    nc.translate(-visSilhouetteRect.left, -visSilhouetteRect.top)
                                    if (layer.flipHorizontal || layer.flipVertical) {
                                        nc.scale(
                                            if (layer.flipHorizontal) -1f else 1f,
                                            if (layer.flipVertical) -1f else 1f,
                                            boxWpx * 0.5f,
                                            boxHpx * 0.5f
                                        )
                                    }
                                    if (!isBeingCropped && !effectiveLiveCrop.isFull() && !bakeCroppedTextEffects) {
                                        val localBounds = LayerTransformMatrix.computeMeshBoundingBox(boxWpx, boxHpx, layer.transform3D)
                                        LayerEffectsHelper.clipLiveCropRect(nc, effectiveLiveCrop, localBounds)
                                    }
                                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                                        canvas = nc,
                                        bmp = styledTextBmp,
                                        boxW = boxWpx,
                                        boxH = boxHpx,
                                        transform3D = layer.transform3D,
                                        blendMode = LayerBlendMode.NORMAL,
                                        alphaInt = 255,
                                        padRatioX = prX,
                                        padRatioY = prY
                                    )
                                    nc.restore()
                                }
                            )
                        }

                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(width = boxWdp, height = boxHdp)
                                .graphicsLayer {
                                    scaleX = if (layer.flipHorizontal) -1f else 1f
                                    scaleY = if (layer.flipVertical) -1f else 1f
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawIntoCanvas { canvas ->
                                    val nc = canvas.nativeCanvas
                                    nc.save()
                                    if (!layer.effectiveLiveCrop.isFull()) {
                                        LayerEffectsHelper.clipLiveCropRect(
                                            nc,
                                            layer.effectiveLiveCrop,
                                            LayerTransformMatrix.LocalBounds(0f, 0f, size.width, size.height)
                                        )
                                    }
                                    nc.translate(size.width / 2f, size.height / 2f)
                                    if (renderScale > 1.01f) {
                                        nc.scale(1f / renderScale, 1f / renderScale)
                                    }
                                    val directFillBmp = layer.fillStyle.fillMediaUri?.let { imageBitmaps[it] }
                                    fontRenderEngine.drawTextLayerOnCanvas(
                                        canvas = nc,
                                        layer = layer,
                                        effectiveFontSizePx = effPx * renderScale,
                                        maxWidthPx = maxBoxW * renderScale,
                                        emojiSourceMode = document.emojiSourceMode,
                                        appEmojiFontId = document.appEmojiFontId,
                                        exactWrapWidthPx = exactWrapPx?.let { it * renderScale },
                                        fillStyle = layer.fillStyle,
                                        fillMediaBmp = directFillBmp
                                    )
                                    nc.restore()
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (textOriginX + textEffLocalRect.left).roundToInt(),
                                        (textOriginY + textEffLocalRect.top).roundToInt()
                                    )
                                }
                                .size(
                                    width = with(LocalDensity.current) { textEffLocalRect.width().coerceAtLeast(1f).toDp() },
                                    height = with(LocalDensity.current) { textEffLocalRect.height().coerceAtLeast(1f).toDp() }
                                )
                                .then(bodyGestureModifier)
                                .testTag("layer_hit_box_${layer.id}")
                        )

                        if (isBeingStretched) {
                            StretchHandlesOverlay(
                                targetLayer = layer,
                                boxWpx = boxWpx,
                                boxHpx = boxHpx,
                                originX = textOriginX,
                                originY = textOriginY,
                                localRect = textEffLocalRect,
                                parentScale = parentScale,
                                canvasZoom = canvasZoom,
                                canvasWpx = canvasWpx,
                                canvasHpx = canvasHpx,
                                hideVisuals = hideSelectionVisuals,
                                onBeginTransaction = onBeginTransformTransaction,
                                onEndTransaction = onEndTransformTransaction,
                                onAnchoredStretch = onAnchoredStretch
                            )
                        } else if (showDots && parentGroup == null) {
                            val extraGlowPad = if (layer.glowEnabled) {
                                ((layer.glowSize + layer.glowSpread) * (effPx / 36f) * 0.9f + 12f).coerceIn(8f, 160f)
                            } else 6f
                            val visSilhouetteRect = remember(
                                textEffLocalRect,
                                boxWpx,
                                boxHpx,
                                extraGlowPad
                            ) {
                                computeVisualSilhouetteLocalRect(
                                    boxWpx = boxWpx,
                                    boxHpx = boxHpx,
                                    contentLocalRect = RectF(0f, 0f, boxWpx, boxHpx),
                                    padRatioX = 1f,
                                    padRatioY = 1f,
                                    transform3D = layer.transform3D,
                                    flipH = layer.flipHorizontal,
                                    flipV = layer.flipVertical,
                                    extraPadPx = extraGlowPad
                                )
                            }
                            TextSelectionHandlesOverlay(
                                boxWpx = boxWpx,
                                boxHpx = boxHpx,
                                originX = textOriginX,
                                originY = textOriginY,
                                localRect = textEffLocalRect,
                                dotColor = dotAccent,
                                targetLayer = layer,
                                parentScale = parentScale,
                                canvasZoom = canvasZoom,
                                hideVisuals = hideSelectionVisuals,
                                showPositionCorners = showPositionCorners,
                                canvasWpx = canvasWpx,
                                canvasHpx = canvasHpx,
                                rotationLocked = transformLocks.rotationLocked,
                                zoomLocked = transformLocks.zoomLocked,
                                onDeleteLayer = onDeleteLayer,
                                onFlipHorizontalLayer = onFlipHorizontalLayer,
                                onTransformLayer = onTransformLayer,
                                onBeginTransformTransaction = onBeginTransformTransaction,
                                onEndTransformTransaction = onEndTransformTransaction,
                                silhouetteLocalRect = visSilhouetteRect,
                                silhouetteKey = listOf(
                                    layer.text,
                                    layer.fontId,
                                    layer.fontSizeSp,
                                    layer.isBold,
                                    layer.isItalic,
                                    layer.isUnderline,
                                    layer.isStrikethrough,
                                    layer.strokeWidth,
                                    layer.bgPillEnabled,
                                    layer.glowEnabled,
                                    layer.glowSpread,
                                    layer.glowSize,
                                    layer.letterSpacing,
                                    layer.wordSpacing,
                                    layer.spacingEnabled,
                                    layer.lineSpacingMultiplier,
                                    layer.align,
                                    layer.wrapWidthNorm,
                                    layer.accent,
                                    layer.preset,
                                    layer.effectiveLiveCrop,
                                    layer.flipHorizontal,
                                    layer.flipVertical,
                                    boxWpx,
                                    boxHpx
                                ),
                                silhouetteDrawer = { nc, _, _ ->
                                    nc.save()
                                    nc.translate(-visSilhouetteRect.left, -visSilhouetteRect.top)
                                    if (layer.flipHorizontal || layer.flipVertical) {
                                        nc.scale(
                                            if (layer.flipHorizontal) -1f else 1f,
                                            if (layer.flipVertical) -1f else 1f,
                                            boxWpx * 0.5f,
                                            boxHpx * 0.5f
                                        )
                                    }
                                    if (!layer.effectiveLiveCrop.isFull()) {
                                        LayerEffectsHelper.clipLiveCropRect(
                                            nc,
                                            layer.effectiveLiveCrop,
                                            LayerTransformMatrix.LocalBounds(0f, 0f, boxWpx, boxHpx)
                                        )
                                    }
                                    nc.translate(boxWpx * 0.5f, boxHpx * 0.5f)
                                    fontRenderEngine.drawTextLayerOnCanvas(
                                        canvas = nc,
                                        layer = layer.copy(opacity = 1f),
                                        effectiveFontSizePx = effPx,
                                        maxWidthPx = maxBoxW,
                                        emojiSourceMode = document.emojiSourceMode,
                                        appEmojiFontId = document.appEmojiFontId,
                                        exactWrapWidthPx = exactWrapPx,
                                        fillStyle = layer.fillStyle,
                                        fillMediaBmp = null
                                    )
                                    nc.restore()
                                }
                            )
                        }
                    }
                }
            }

        }

        if (isPrimarySelected && effectiveLocked && layer !is GroupLayer) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "Locked",
                tint = StudioStyleTheme.colors.ink,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(16.dp)
            )
        }
    }
    }
}

/**
 * Interactive hand-gesture Crop Frame drawn directly over the selected Photo:
 * - Dragging Top, Bottom, Left, or Right edge crops cleanly from that edge only!
 * - Dragging 4 corners adjusts both adjacent edges smoothly.
 */
@Composable
private fun InteractiveCropOverlay(
    crop: ImageCropRect,
    maskBoundsNorm: RectF = RectF(0f, 0f, 1f, 1f),
    effectiveScaleX: Float = 1f,
    effectiveScaleY: Float = 1f,
    hideVisuals: Boolean = false,
    onBeginTransaction: () -> Unit = {},
    onUpdateTransient: ((ImageCropRect) -> ImageCropRect) -> Unit,
    onCommit: ((ImageCropRect) -> ImageCropRect) -> Unit
) {
    val liveCrop by rememberUpdatedState(crop)
    var boxW by remember { mutableFloatStateOf(200f) }
    var boxH by remember { mutableFloatStateOf(200f) }
    val sx = effectiveScaleX.coerceAtLeast(0.05f)
    val sy = effectiveScaleY.coerceAtLeast(0.05f)
    val minCropSpan = 0.02f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { sz ->
                boxW = sz.width.toFloat().coerceAtLeast(1f)
                boxH = sz.height.toFloat().coerceAtLeast(1f)
            }
            .testTag("interactive_crop_overlay")
    ) {
        if (!hideVisuals) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val ml = (maskBoundsNorm.left.coerceIn(0f, 1f)) * size.width
                val mt = (maskBoundsNorm.top.coerceIn(0f, 1f)) * size.height
                val mr = (maskBoundsNorm.right.coerceIn(0f, 1f)) * size.width
                val mb = (maskBoundsNorm.bottom.coerceIn(0f, 1f)) * size.height
                val l = liveCrop.left * size.width
                val t = liveCrop.top * size.height
                val r = liveCrop.right * size.width
                val b = liveCrop.bottom * size.height
                val mask = Color.Black.copy(alpha = 0.58f)

                if (t > mt && mr > ml) {
                    drawRect(mask, topLeft = Offset(ml, mt), size = Size(mr - ml, (t - mt).coerceAtLeast(0f)))
                }
                if (mb > b && mr > ml) {
                    drawRect(mask, topLeft = Offset(ml, b), size = Size(mr - ml, (mb - b).coerceAtLeast(0f)))
                }
                val innerTop = maxOf(mt, t)
                val innerBottom = minOf(mb, b)
                if (innerBottom > innerTop) {
                    if (l > ml) {
                        drawRect(
                            mask,
                            topLeft = Offset(ml, innerTop),
                            size = Size((l - ml).coerceAtLeast(0f), innerBottom - innerTop)
                        )
                    }
                    if (mr > r) {
                        drawRect(
                            mask,
                            topLeft = Offset(r, innerTop),
                            size = Size((mr - r).coerceAtLeast(0f), innerBottom - innerTop)
                        )
                    }
                }

                // Draw crisp uniform-dp frame & grid lines compensated for layer scale & stretch
                drawContext.canvas.save()
                drawContext.canvas.scale(1f / sx, 1f / sy)
                val sl = l * sx
                val st = t * sy
                val sr = r * sx
                val sb = b * sy
                val scw = (sr - sl).coerceAtLeast(1f)
                val sch = (sb - st).coerceAtLeast(1f)
                drawRect(
                    color = Color.White,
                    topLeft = Offset(sl, st),
                    size = Size(scw, sch),
                    style = Stroke(width = 2.dp.toPx())
                )
                val gridColor = Color.White.copy(alpha = 0.45f)
                for (step in 1..2) {
                    val gx = sl + scw * (step / 3f)
                    drawLine(gridColor, Offset(gx, st), Offset(gx, sb), strokeWidth = 1.dp.toPx())
                    val gy = st + sch * (step / 3f)
                    drawLine(gridColor, Offset(sl, gy), Offset(sr, gy), strokeWidth = 1.dp.toPx())
                }
                drawContext.canvas.restore()
            }
        }

        val lDp = with(LocalDensity.current) { (liveCrop.left * boxW).toDp() }
        val tDp = with(LocalDensity.current) { (liveCrop.top * boxH).toDp() }
        val rDp = with(LocalDensity.current) { (liveCrop.right * boxW).toDp() }
        val bDp = with(LocalDensity.current) { (liveCrop.bottom * boxH).toDp() }
        val centerXDp = with(LocalDensity.current) { (((liveCrop.left + liveCrop.right) * 0.5f) * boxW).toDp() }
        val centerYDp = with(LocalDensity.current) { (((liveCrop.top + liveCrop.bottom) * 0.5f) * boxH).toDp() }

        CropEdgeHandle(
            xDp = centerXDp,
            yDp = tDp,
            isHorizontalBar = true,
            effectiveScaleX = sx,
            effectiveScaleY = sy,
            hideVisuals = hideVisuals,
            tag = "crop_edge_top",
            onDragStart = onBeginTransaction,
            onDrag = { _, dy ->
                onUpdateTransient { cur -> cur.copy(top = (cur.top + dy / boxH).coerceIn(0f, cur.bottom - minCropSpan)) }
            },
            onDragEnd = { onCommit { it } }
        )
        CropEdgeHandle(
            xDp = centerXDp,
            yDp = bDp,
            isHorizontalBar = true,
            effectiveScaleX = sx,
            effectiveScaleY = sy,
            hideVisuals = hideVisuals,
            tag = "crop_edge_bottom",
            onDragStart = onBeginTransaction,
            onDrag = { _, dy ->
                onUpdateTransient { cur -> cur.copy(bottom = (cur.bottom + dy / boxH).coerceIn(cur.top + minCropSpan, 1f)) }
            },
            onDragEnd = { onCommit { it } }
        )
        CropEdgeHandle(
            xDp = lDp,
            yDp = centerYDp,
            isHorizontalBar = false,
            effectiveScaleX = sx,
            effectiveScaleY = sy,
            hideVisuals = hideVisuals,
            tag = "crop_edge_left",
            onDragStart = onBeginTransaction,
            onDrag = { dx, _ ->
                onUpdateTransient { cur -> cur.copy(left = (cur.left + dx / boxW).coerceIn(0f, cur.right - minCropSpan)) }
            },
            onDragEnd = { onCommit { it } }
        )
        CropEdgeHandle(
            xDp = rDp,
            yDp = centerYDp,
            isHorizontalBar = false,
            effectiveScaleX = sx,
            effectiveScaleY = sy,
            hideVisuals = hideVisuals,
            tag = "crop_edge_right",
            onDragStart = onBeginTransaction,
            onDrag = { dx, _ ->
                onUpdateTransient { cur -> cur.copy(right = (cur.right + dx / boxW).coerceIn(cur.left + minCropSpan, 1f)) }
            },
            onDragEnd = { onCommit { it } }
        )

        CropCornerHandle(lDp, tDp, sx, sy, hideVisuals, "crop_corner_tl", onDragStart = onBeginTransaction, onDrag = { dx, dy ->
            onUpdateTransient { cur ->
                cur.copy(
                    left = (cur.left + dx / boxW).coerceIn(0f, cur.right - minCropSpan),
                    top = (cur.top + dy / boxH).coerceIn(0f, cur.bottom - minCropSpan)
                )
            }
        }, onDragEnd = { onCommit { it } })
        CropCornerHandle(rDp, tDp, sx, sy, hideVisuals, "crop_corner_tr", onDragStart = onBeginTransaction, onDrag = { dx, dy ->
            onUpdateTransient { cur ->
                cur.copy(
                    right = (cur.right + dx / boxW).coerceIn(cur.left + minCropSpan, 1f),
                    top = (cur.top + dy / boxH).coerceIn(0f, cur.bottom - minCropSpan)
                )
            }
        }, onDragEnd = { onCommit { it } })
        CropCornerHandle(lDp, bDp, sx, sy, hideVisuals, "crop_corner_bl", onDragStart = onBeginTransaction, onDrag = { dx, dy ->
            onUpdateTransient { cur ->
                cur.copy(
                    left = (cur.left + dx / boxW).coerceIn(0f, cur.right - minCropSpan),
                    bottom = (cur.bottom + dy / boxH).coerceIn(cur.top + minCropSpan, 1f)
                )
            }
        }, onDragEnd = { onCommit { it } })
        CropCornerHandle(rDp, bDp, sx, sy, hideVisuals, "crop_corner_br", onDragStart = onBeginTransaction, onDrag = { dx, dy ->
            onUpdateTransient { cur ->
                cur.copy(
                    right = (cur.right + dx / boxW).coerceIn(cur.left + minCropSpan, 1f),
                    bottom = (cur.bottom + dy / boxH).coerceIn(cur.top + minCropSpan, 1f)
                )
            }
        }, onDragEnd = { onCommit { it } })
    }
}

@Composable
private fun CropEdgeHandle(
    xDp: androidx.compose.ui.unit.Dp,
    yDp: androidx.compose.ui.unit.Dp,
    isHorizontalBar: Boolean,
    effectiveScaleX: Float = 1f,
    effectiveScaleY: Float = 1f,
    hideVisuals: Boolean = false,
    tag: String,
    onDragStart: () -> Unit = {},
    onDrag: (dxPx: Float, dyPx: Float) -> Unit,
    onDragEnd: () -> Unit
) {
    val sx = effectiveScaleX.coerceAtLeast(0.05f)
    val sy = effectiveScaleY.coerceAtLeast(0.05f)
    val hitW = (40f / sx).dp
    val hitH = (40f / sy).dp
    Box(
        modifier = Modifier
            .offset(x = xDp - hitW * 0.5f, y = yDp - hitH * 0.5f)
            .size(width = hitW, height = hitH)
            .pointerInput(tag, sx, sy) {
                detectScaleAwareDragGestures(
                    effectiveScaleProvider = { maxOf(sx, sy) },
                    onDragStart = onDragStart,
                    onDragEnd = onDragEnd
                ) { _, dragAmount ->
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        if (!hideVisuals) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = 1f / sx
                        scaleY = 1f / sy
                    }
                    .size(
                        width = if (isHorizontalBar) 24.dp else 6.dp,
                        height = if (isHorizontalBar) 6.dp else 24.dp
                    )
                    .clip(RoundedCornerShape(999.dp))
                    .background(StudioEmerald)
                    .border(1.5.dp, Color.White, RoundedCornerShape(999.dp))
            )
        }
    }
}

@Composable
private fun CropCornerHandle(
    xDp: androidx.compose.ui.unit.Dp,
    yDp: androidx.compose.ui.unit.Dp,
    effectiveScaleX: Float = 1f,
    effectiveScaleY: Float = 1f,
    hideVisuals: Boolean = false,
    tag: String,
    onDragStart: () -> Unit = {},
    onDrag: (dxPx: Float, dyPx: Float) -> Unit,
    onDragEnd: () -> Unit
) {
    val sx = effectiveScaleX.coerceAtLeast(0.05f)
    val sy = effectiveScaleY.coerceAtLeast(0.05f)
    val hitW = (40f / sx).dp
    val hitH = (40f / sy).dp
    Box(
        modifier = Modifier
            .offset(x = xDp - hitW * 0.5f, y = yDp - hitH * 0.5f)
            .size(width = hitW, height = hitH)
            .pointerInput(tag, sx, sy) {
                detectScaleAwareDragGestures(
                    effectiveScaleProvider = { maxOf(sx, sy) },
                    onDragStart = onDragStart,
                    onDragEnd = onDragEnd
                ) { _, dragAmount ->
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        if (!hideVisuals) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = 1f / sx
                        scaleY = 1f / sy
                    }
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(StudioEmerald)
                    .border(2.dp, Color.White, CircleShape)
            )
        }
    }
}


private fun renderGroupChildToAndroidCanvas(
    canvas: AndroidCanvas,
    layer: EditorLayer,
    document: ProjectDocument,
    imageBitmaps: Map<String, Bitmap>,
    fontRenderEngine: FontRenderEngine,
    canvasWpx: Float,
    canvasHpx: Float,
    baseUnitPx: Float,
    density: Float,
    parentOpacity: Float,
    parentScale: Float
) {
    if (!layer.visible) return
    val effectiveOpacity = (layer.opacity * parentOpacity).coerceIn(0f, 1f)
    val cumulativeScale = (layer.scale * parentScale).coerceAtLeast(0.05f)
    val alphaInt = (effectiveOpacity * 255f).roundToInt().coerceIn(0, 255)
    canvas.save()
    canvas.translate(layer.offsetXNorm * canvasWpx, layer.offsetYNorm * canvasHpx)
    canvas.rotate(layer.rotationDeg)
    canvas.scale(
        layer.scale * layer.stretchX * if (layer.flipHorizontal) -1f else 1f,
        layer.scale * layer.stretchY * if (layer.flipVertical) -1f else 1f
    )

    when (layer) {
        is GroupLayer -> {
            layer.children.forEach { child ->
                renderGroupChildToAndroidCanvas(
                    canvas = canvas,
                    layer = child,
                    document = document,
                    imageBitmaps = imageBitmaps,
                    fontRenderEngine = fontRenderEngine,
                    canvasWpx = canvasWpx,
                    canvasHpx = canvasHpx,
                    baseUnitPx = baseUnitPx,
                    density = density,
                    parentOpacity = effectiveOpacity,
                    parentScale = cumulativeScale
                )
            }
        }
        is ImageLayer -> {
            val bmp = imageBitmaps[layer.uriString]?.takeIf { !it.isRecycled }
            val hasVectorDrawing = layer.isDrawingLayer && layer.vectorStrokes.isNotEmpty()
            if (bmp != null || hasVectorDrawing) {
                val refW = (bmp?.width ?: layer.originalWidth).coerceAtLeast(1)
                val refH = (bmp?.height ?: layer.originalHeight).coerceAtLeast(1)
                val cropNorm = layer.crop.normalized()
                val srcW = ((cropNorm.right - cropNorm.left) * refW).roundToInt().coerceAtLeast(1)
                val srcH = ((cropNorm.bottom - cropNorm.top) * refH).roundToInt().coerceAtLeast(1)
                val imgRatio = srcW.toFloat() / srcH.toFloat()
                val drawW = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
                val drawH = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f
                val prepared = if (hasVectorDrawing) {
                    buildPreparedVectorDrawingBitmap(
                        strokes = layer.vectorStrokes,
                        refW = refW,
                        refH = refH,
                        cropNorm = cropNorm,
                        cropShape = layer.cropShape,
                        adjustments = layer.adjustments,
                        tintColorArgb = layer.tintColorArgb,
                        maxDim = 640
                    )
                } else {
                    buildPreparedImageBitmap(
                        bmp = bmp!!,
                        cropNorm = cropNorm,
                        cropShape = layer.cropShape,
                        adjustments = layer.adjustments,
                        tintColorArgb = layer.tintColorArgb,
                        maxDim = 640
                    )
                }
                val fillMediaBmp = layer.fillStyle.fillMediaUri?.let { imageBitmaps[it] }
                val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                    sourceBmp = prepared,
                    fillStyle = layer.fillStyle,
                    fillMediaBmp = fillMediaBmp,
                    effectStyle = layer.effectStyle,
                    applyOuterStrokeAndShadow = true,
                    effectScale = 1f
                )
                val prX = eff.bitmap.width.toFloat() / prepared.width.coerceAtLeast(1).toFloat()
                val prY = eff.bitmap.height.toFloat() / prepared.height.coerceAtLeast(1).toFloat()
                val eraseMaskBmp = layer.eraseMaskUri?.let { imageBitmaps[it] }
                val finalChildBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                    sourceBmp = eff.bitmap,
                    eraseMaskBmp = eraseMaskBmp,
                    padRatioX = prX,
                    padRatioY = prY,
                    recycleSourceOnReplace = (eff.bitmap !== prepared)
                )

                canvas.save()
                canvas.translate(-drawW / 2f, -drawH / 2f)
                val childLiveCrop = layer.effectiveLiveCrop
                if (!childLiveCrop.isFull()) {
                    LayerEffectsHelper.clipLiveCropRect(
                        canvas,
                        childLiveCrop,
                        LayerTransformMatrix.computeMeshBoundingBox(drawW, drawH, layer.transform3D)
                    )
                }
                LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                    canvas = canvas,
                    bmp = finalChildBmp,
                    boxW = drawW,
                    boxH = drawH,
                    transform3D = layer.transform3D,
                    blendMode = layer.blendMode,
                    alphaInt = alphaInt,
                    padRatioX = prX,
                    padRatioY = prY
                )
                canvas.restore()
                if (finalChildBmp !== prepared && !finalChildBmp.isRecycled) finalChildBmp.recycle()
                prepared.recycle()
            }
        }
        is TextLayer -> {
            val effPx = layer.fontSizeSp * density
            val maxBoxW = (canvasWpx * 0.92f).coerceAtLeast(64f)
            val exactWrapPx = layer.wrapWidthNorm?.let { (it * canvasWpx).coerceIn(24f, maxBoxW) }
            val measured = fontRenderEngine.measureTextLayerBounds(
                layer = layer.copy(opacity = effectiveOpacity),
                effectiveFontSizePx = effPx,
                maxWidthPx = maxBoxW,
                emojiSourceMode = document.emojiSourceMode,
                appEmojiFontId = document.appEmojiFontId,
                exactWrapWidthPx = exactWrapPx
            )
            val useOffscreenChildText = !layer.transform3D.isIdentity() ||
                layer.blendMode != LayerBlendMode.NORMAL ||
                layer.fillStyle.hasFill() ||
                !layer.effectiveLiveCrop.isFull() ||
                !layer.eraseMaskUri.isNullOrBlank()

            val childFillMediaBmp = layer.fillStyle.fillMediaUri?.let { imageBitmaps[it] }
            if (!useOffscreenChildText) {
                fontRenderEngine.drawTextLayerOnCanvas(
                    canvas = canvas,
                    layer = layer.copy(opacity = effectiveOpacity),
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = document.emojiSourceMode,
                    appEmojiFontId = document.appEmojiFontId,
                    exactWrapWidthPx = exactWrapPx,
                    fillStyle = layer.fillStyle,
                    fillMediaBmp = childFillMediaBmp
                )
            } else {
                val bw = measured.widthPx.coerceAtLeast(48f)
                val bh = measured.heightPx.coerceAtLeast(48f)
                val eraseMaskBmp = layer.eraseMaskUri?.let { imageBitmaps[it] }
                if (!layer.effectiveLiveCrop.isFull()) {
                    val croppedRes = LayerEffectsHelper.renderCroppedTextWithOuterEffects(
                        layer = layer,
                        fontRenderEngine = fontRenderEngine,
                        effectiveFontSizePx = effPx,
                        maxWidthPx = (measured.widthPx + 4f).coerceAtMost(maxBoxW),
                        exactWrapWidthPx = exactWrapPx,
                        emojiSourceMode = document.emojiSourceMode,
                        appEmojiFontId = document.appEmojiFontId,
                        boxWpx = bw,
                        boxHpx = bh,
                        texScale = 1f,
                        fillMediaBmp = childFillMediaBmp,
                        eraseMaskBmp = eraseMaskBmp,
                        applyEraseMask = true,
                        maxPrepDim = 960,
                        maxOutputDim = 1600,
                        liveCrop = layer.effectiveLiveCrop
                    )
                    canvas.save()
                    canvas.translate(-bw / 2f, -bh / 2f)
                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                        canvas = canvas,
                        bmp = croppedRes.bitmap,
                        boxW = bw,
                        boxH = bh,
                        transform3D = layer.transform3D,
                        blendMode = layer.blendMode,
                        alphaInt = alphaInt,
                        padRatioX = croppedRes.padRatioX,
                        padRatioY = croppedRes.padRatioY
                    )
                    canvas.restore()
                    if (!croppedRes.bitmap.isRecycled) croppedRes.bitmap.recycle()
                } else {
                    val tw = bw.roundToInt().coerceIn(24, 960)
                    val th = bh.roundToInt().coerceIn(24, 960)
                    val glowBleed = if (layer.glowEnabled) {
                        (((layer.glowSpread * 0.25f) + (layer.glowSize * 0.75f) + 6f) * (effPx / 36f) * 1.4f)
                            .roundToInt().coerceIn(0, 180)
                    } else 0
                    val accentBleed = run {
                        val active = layer.accent.effectiveEnabledEffects()
                        if (active.isEmpty()) 0 else {
                            var maxRawBleed = 0f
                            for (effectMode in active) {
                                val rawBleed = when (effectMode) {
                                    com.example.model.LayerAccentMode.OUTLINE,
                                    com.example.model.LayerAccentMode.REVERSE_OUTLINE -> layer.accent.outlineWidth * 1.7f + 8f
                                    com.example.model.LayerAccentMode.BACKGROUND,
                                    com.example.model.LayerAccentMode.REVERSE_BACKGROUND -> layer.accent.bgPadding.coerceAtLeast(0f) * 1.7f + 10f
                                    com.example.model.LayerAccentMode.THREE_D ->
                                        layer.accent.threeDDepth.coerceAtLeast(0f) + layer.accent.threeDBlur.coerceAtLeast(0f) * 1.5f + layer.accent.threeDRimWidth * 2f + 12f
                                    com.example.model.LayerAccentMode.SHADOW ->
                                        layer.accent.shadowThickness.coerceIn(0f, 40f) + layer.accent.shadowDistance.coerceIn(0f, 60f) * 1.2f + 10f
                                    com.example.model.LayerAccentMode.NONE -> 0f
                                }
                                maxRawBleed = maxOf(maxRawBleed, rawBleed)
                            }
                            (maxRawBleed * (effPx / 36f)).roundToInt().coerceIn(0, 360)
                        }
                    }
                    val totalBleed = maxOf(glowBleed, accentBleed)
                    val fullTw = (tw + totalBleed * 2).coerceAtMost(1600)
                    val fullTh = (th + totalBleed * 2).coerceAtMost(1600)
                    val tb = Bitmap.createBitmap(fullTw, fullTh, Bitmap.Config.ARGB_8888)
                    val tc = AndroidCanvas(tb)
                    tc.translate(fullTw / 2f, fullTh / 2f)
                    fontRenderEngine.drawTextLayerOnCanvas(
                        canvas = tc,
                        layer = layer.copy(opacity = 1f),
                        effectiveFontSizePx = effPx,
                        maxWidthPx = (measured.widthPx + 4f).coerceAtMost(maxBoxW),
                        emojiSourceMode = document.emojiSourceMode,
                        appEmojiFontId = document.appEmojiFontId,
                        exactWrapWidthPx = exactWrapPx,
                        fillStyle = layer.fillStyle,
                        fillMediaBmp = childFillMediaBmp
                    )
                    val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                        sourceBmp = tb,
                        fillStyle = layer.fillStyle,
                        fillMediaBmp = childFillMediaBmp,
                        effectStyle = layer.effectStyle,
                        applyOuterStrokeAndShadow = false,
                        effectScale = 1f,
                        applyFill = false
                    )
                    val prX = eff.bitmap.width.toFloat() / tw.toFloat()
                    val prY = eff.bitmap.height.toFloat() / th.toFloat()
                    val finalTxtBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                        sourceBmp = eff.bitmap,
                        eraseMaskBmp = eraseMaskBmp,
                        padRatioX = prX,
                        padRatioY = prY,
                        recycleSourceOnReplace = (eff.bitmap !== tb)
                    )
                    canvas.save()
                    canvas.translate(-bw / 2f, -bh / 2f)
                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                        canvas = canvas,
                        bmp = finalTxtBmp,
                        boxW = bw,
                        boxH = bh,
                        transform3D = layer.transform3D,
                        blendMode = layer.blendMode,
                        alphaInt = alphaInt,
                        padRatioX = prX,
                        padRatioY = prY
                    )
                    canvas.restore()
                    if (finalTxtBmp !== tb && !finalTxtBmp.isRecycled) finalTxtBmp.recycle()
                    tb.recycle()
                }
            }
        }
    }
    canvas.restore()
}

private fun buildPreparedImageBitmap(
    bmp: Bitmap,
    cropNorm: ImageCropRect,
    cropShape: ImageCropShape,
    adjustments: com.example.model.ImageAdjustments,
    tintColorArgb: Long?,
    maxDim: Int = 900
): Bitmap {
    val srcRect = AndroidRect(
        (cropNorm.left * bmp.width).roundToInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0)),
        (cropNorm.top * bmp.height).roundToInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0)),
        (cropNorm.right * bmp.width).roundToInt().coerceIn(1, bmp.width.coerceAtLeast(1)),
        (cropNorm.bottom * bmp.height).roundToInt().coerceIn(1, bmp.height.coerceAtLeast(1))
    )
    val cw = srcRect.width().coerceAtLeast(1)
    val ch = srcRect.height().coerceAtLeast(1)
    val scale = min(1f, maxDim.toFloat() / max(cw, ch).coerceAtLeast(1))
    val outW = (cw * scale).roundToInt().coerceIn(16, maxDim)
    val outH = (ch * scale).roundToInt().coerceIn(16, maxDim)
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(out)
    val dst = RectF(0f, 0f, outW.toFloat(), outH.toFloat())
    if (cropShape == ImageCropShape.CIRCLE) {
        val oval = android.graphics.Path().apply {
            addOval(dst, android.graphics.Path.Direction.CW)
        }
        c.clipPath(oval)
    }
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG).apply {
        if (!adjustments.isIdentity()) {
            colorFilter = ColorMatrixColorFilter(MediaStorageManager.buildColorMatrix(adjustments))
        }
    }
    if (tintColorArgb != null) {
        val save = c.saveLayer(dst, null)
        c.drawBitmap(bmp, srcRect, dst, paint)
        val tintPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = tintColorArgb.toInt()
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        }
        c.drawRect(dst, tintPaint)
        c.restoreToCount(save)
    } else {
        c.drawBitmap(bmp, srcRect, dst, paint)
    }
    if (adjustments.hasHslTargets()) {
        HslColorProcessor.applyHslAdjustmentsIfNeeded(out, adjustments)
    }
    if (adjustments.vignette > 0.01f) {
        val radius = maxOf(dst.width(), dst.height()) * 0.72f
        val edgeAlpha = (adjustments.vignette.coerceIn(0f, 1f) * 0.8f * 255f).roundToInt().coerceIn(0, 255)
        val vigPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                dst.centerX(),
                dst.centerY(),
                radius,
                intArrayOf(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.argb(edgeAlpha / 3, 0, 0, 0),
                    android.graphics.Color.argb(edgeAlpha, 0, 0, 0)
                ),
                floatArrayOf(0.45f, 0.76f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawRect(dst, vigPaint)
    }
    return out
}

private fun buildPreparedVectorDrawingBitmap(
    strokes: List<com.example.draw.VectorDrawingStroke>,
    refW: Int,
    refH: Int,
    cropNorm: ImageCropRect,
    cropShape: ImageCropShape,
    adjustments: com.example.model.ImageAdjustments,
    tintColorArgb: Long?,
    maxDim: Int = 900
): Bitmap {
    val cw = ((cropNorm.right - cropNorm.left) * refW).roundToInt().coerceAtLeast(1)
    val ch = ((cropNorm.bottom - cropNorm.top) * refH).roundToInt().coerceAtLeast(1)
    val scale = min(1f, maxDim.toFloat() / max(cw, ch).coerceAtLeast(1))
    val outW = (cw * scale).roundToInt().coerceIn(16, maxDim)
    val outH = (ch * scale).roundToInt().coerceIn(16, maxDim)
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(out)
    val dst = RectF(0f, 0f, outW.toFloat(), outH.toFloat())
    val matrixFilter = if (!adjustments.isIdentity()) {
        ColorMatrixColorFilter(MediaStorageManager.buildColorMatrix(adjustments))
    } else null
    DrawEngine.renderVectorStrokesToCanvas(
        canvas = c,
        strokes = strokes,
        dstRect = dst,
        cropNorm = cropNorm,
        cropShape = cropShape,
        paintColorFilter = matrixFilter,
        layerAlphaInt = 255,
        tintColorArgb = tintColorArgb?.toInt(),
        vignette = adjustments.vignette
    )
    if (adjustments.hasHslTargets()) {
        HslColorProcessor.applyHslAdjustmentsIfNeeded(out, adjustments)
    }
    return out
}

@Composable
private fun SelectionDotHandlesOverlay(
    boxWpx: Float,
    boxHpx: Float,
    originX: Float,
    originY: Float,
    localRect: RectF = RectF(0f, 0f, boxWpx, boxHpx),
    dotColor: Color,
    targetLayer: EditorLayer,
    parentScale: Float = 1f,
    canvasZoom: Float = 1f,
    hideVisuals: Boolean = false,
    showPositionCorners: Boolean = false,
    canvasWpx: Float = 0f,
    canvasHpx: Float = 0f,
    rotationLocked: Boolean = false,
    zoomLocked: Boolean = false,
    onDeleteLayer: (String) -> Unit = {},
    onFlipHorizontalLayer: (String) -> Unit = {},
    onTransformLayer: (
        layerId: String,
        dxNorm: Float,
        dyNorm: Float,
        scale: Float,
        rotation: Float,
        stretchX: Float,
        stretchY: Float
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onBeginTransformTransaction: () -> Unit = {},
    onEndTransformTransaction: () -> Unit = {},
    silhouetteLocalRect: RectF = localRect,
    silhouetteKey: Any? = null,
    silhouetteDrawer: ((AndroidCanvas, Float, Float) -> Unit)? = null
) {
    if (hideVisuals) return
    val liveLayer by rememberUpdatedState(targetLayer)
    VisualOnlySelectionFrameOverlay(
        layerId = liveLayer.id,
        boxWpx = boxWpx,
        boxHpx = boxHpx,
        originX = originX,
        originY = originY,
        localRect = localRect,
        transform3D = liveLayer.transform3D,
        effectiveScaleX = (liveLayer.scale * liveLayer.stretchX * parentScale * canvasZoom).coerceAtLeast(0.001f),
        effectiveScaleY = (liveLayer.scale * liveLayer.stretchY * parentScale * canvasZoom).coerceAtLeast(0.001f),
        frameColor = dotColor,
        silhouetteLocalRect = silhouetteLocalRect,
        silhouetteKey = silhouetteKey,
        silhouetteDrawer = silhouetteDrawer
    )
    if (showPositionCorners) {
        PositionCornerHandlesOverlay(
            targetLayer = liveLayer,
            boxWpx = boxWpx,
            boxHpx = boxHpx,
            originX = originX,
            originY = originY,
            localRect = localRect,
            parentScale = parentScale,
            canvasZoom = canvasZoom,
            canvasWpx = canvasWpx,
            canvasHpx = canvasHpx,
            rotationLocked = rotationLocked,
            zoomLocked = zoomLocked,
            onDeleteLayer = onDeleteLayer,
            onFlipHorizontalLayer = onFlipHorizontalLayer,
            onTransformLayer = onTransformLayer,
            onBeginTransaction = onBeginTransformTransaction,
            onEndTransaction = onEndTransformTransaction
        )
    }
}

/**
 * Visual-Only Selection Boundary Overlay (Text):
 * Draws a crisp, smooth Shape-Aware Selection Boundary strictly around the visible text shape.
 * Has zero pointerInput, zero interactive handles, and never restricts/clips effects or text bounds.
 */
@Composable
private fun TextSelectionHandlesOverlay(
    boxWpx: Float,
    boxHpx: Float,
    originX: Float,
    originY: Float,
    localRect: RectF = RectF(0f, 0f, boxWpx, boxHpx),
    dotColor: Color = MinimalistRoyalBlue,
    targetLayer: TextLayer,
    parentScale: Float = 1f,
    canvasZoom: Float = 1f,
    hideVisuals: Boolean = false,
    showPositionCorners: Boolean = false,
    canvasWpx: Float = 0f,
    canvasHpx: Float = 0f,
    rotationLocked: Boolean = false,
    zoomLocked: Boolean = false,
    onDeleteLayer: (String) -> Unit = {},
    onFlipHorizontalLayer: (String) -> Unit = {},
    onTransformLayer: (
        layerId: String,
        dxNorm: Float,
        dyNorm: Float,
        scale: Float,
        rotation: Float,
        stretchX: Float,
        stretchY: Float
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onBeginTransformTransaction: () -> Unit = {},
    onEndTransformTransaction: () -> Unit = {},
    silhouetteLocalRect: RectF = localRect,
    silhouetteKey: Any? = null,
    silhouetteDrawer: ((AndroidCanvas, Float, Float) -> Unit)? = null
) {
    if (hideVisuals) return
    val liveLayer by rememberUpdatedState(targetLayer)
    VisualOnlySelectionFrameOverlay(
        layerId = liveLayer.id,
        boxWpx = boxWpx,
        boxHpx = boxHpx,
        originX = originX,
        originY = originY,
        localRect = localRect,
        transform3D = liveLayer.transform3D,
        effectiveScaleX = (liveLayer.scale * liveLayer.stretchX * parentScale * canvasZoom).coerceAtLeast(0.001f),
        effectiveScaleY = (liveLayer.scale * liveLayer.stretchY * parentScale * canvasZoom).coerceAtLeast(0.001f),
        frameColor = dotColor,
        silhouetteLocalRect = silhouetteLocalRect,
        silhouetteKey = silhouetteKey,
        silhouetteDrawer = silhouetteDrawer
    )
    if (showPositionCorners) {
        PositionCornerHandlesOverlay(
            targetLayer = liveLayer,
            boxWpx = boxWpx,
            boxHpx = boxHpx,
            originX = originX,
            originY = originY,
            localRect = localRect,
            parentScale = parentScale,
            canvasZoom = canvasZoom,
            canvasWpx = canvasWpx,
            canvasHpx = canvasHpx,
            rotationLocked = rotationLocked,
            zoomLocked = zoomLocked,
            onDeleteLayer = onDeleteLayer,
            onFlipHorizontalLayer = onFlipHorizontalLayer,
            onTransformLayer = onTransformLayer,
            onBeginTransaction = onBeginTransformTransaction,
            onEndTransaction = onEndTransformTransaction
        )
    }
}

/**
 * Interactive 4-corner handles shown exclusively while ToolDrawerTab.POSITION is active:
 * - Top-Left: Cross (Delete layer)
 * - Top-Right: Rotate (Drag gesture rotates around layer center)
 * - Bottom-Left: Flip Horizontal (Tap flips horizontally)
 * - Bottom-Right: Zoom (Drag gesture scales uniformly around layer center)
 */
@Composable
private fun PositionCornerHandlesOverlay(
    targetLayer: EditorLayer,
    boxWpx: Float,
    boxHpx: Float,
    originX: Float,
    originY: Float,
    localRect: RectF,
    parentScale: Float,
    canvasZoom: Float,
    canvasWpx: Float,
    canvasHpx: Float,
    rotationLocked: Boolean,
    zoomLocked: Boolean,
    onDeleteLayer: (String) -> Unit,
    onFlipHorizontalLayer: (String) -> Unit,
    onTransformLayer: (
        layerId: String,
        dxNorm: Float,
        dyNorm: Float,
        scale: Float,
        rotation: Float,
        stretchX: Float,
        stretchY: Float
    ) -> Unit,
    onBeginTransaction: () -> Unit,
    onEndTransaction: () -> Unit
) {
    val density = LocalDensity.current
    val liveLayer by rememberUpdatedState(targetLayer)
    val liveParentScale by rememberUpdatedState(parentScale)
    val liveCanvasZoom by rememberUpdatedState(canvasZoom)
    val liveRotLocked by rememberUpdatedState(rotationLocked)
    val liveZoomLocked by rememberUpdatedState(zoomLocked)
    val liveOnTransform by rememberUpdatedState(onTransformLayer)

    val effBounds = remember(localRect, boxWpx, boxHpx, targetLayer.transform3D) {
        if (targetLayer.transform3D.isIdentity()) {
            localRect
        } else {
            val quad = LayerTransformMatrix.mapQuadForRect(
                left = localRect.left,
                top = localRect.top,
                right = localRect.right,
                bottom = localRect.bottom,
                boxW = boxWpx.coerceAtLeast(1f),
                boxH = boxHpx.coerceAtLeast(1f),
                transform3D = targetLayer.transform3D
            )
            val bb = LayerTransformMatrix.computeQuadBoundingBox(quad, paddingPx = 0f)
            RectF(bb.minX, bb.minY, bb.maxX, bb.maxY)
        }
    }

    val sl = originX + effBounds.left
    val st = originY + effBounds.top
    val sr = originX + effBounds.right
    val sb = originY + effBounds.bottom

    val sx = (targetLayer.scale * targetLayer.stretchX * parentScale * canvasZoom).coerceAtLeast(0.05f)
    val sy = (targetLayer.scale * targetLayer.stretchY * parentScale * canvasZoom).coerceAtLeast(0.05f)
    val liveSx by rememberUpdatedState(sx)
    val liveSy by rememberUpdatedState(sy)

    val lDp = with(density) { sl.toDp() }
    val tDp = with(density) { st.toDp() }
    val rDp = with(density) { sr.toDp() }
    val bDp = with(density) { sb.toDp() }

    val screenWpx = (sr - sl) * sx
    val screenHpx = (sb - st) * sy
    val minSpacingPx = with(density) { 54.dp.toPx() }
    val outsetLocalX = (((minSpacingPx - screenWpx).coerceAtLeast(0f)) * 0.5f) / sx
    val outsetLocalY = (((minSpacingPx - screenHpx).coerceAtLeast(0f)) * 0.5f) / sy
    val outsetDpX = with(density) { outsetLocalX.toDp() }
    val outsetDpY = with(density) { outsetLocalY.toDp() }

    val tlX = sl - outsetLocalX
    val trX = sr + outsetLocalX
    val blX = sl - outsetLocalX
    val brX = sr + outsetLocalX
    val topY = st - outsetLocalY
    val botY = sb + outsetLocalY

    val tlDpX = lDp - outsetDpX
    val trDpX = rDp + outsetDpX
    val topDpY = tDp - outsetDpY
    val botDpY = bDp + outsetDpY

    val hitW = (48f / sx).coerceIn(0.5f, 480f).dp
    val hitH = (48f / sy).coerceIn(0.5f, 480f).dp

    fun mapHandleLocalToCanvasCenterRel(
        cornerXpx: Float,
        cornerYpx: Float,
        localTouch: Offset
    ): Offset {
        val curHitWpx = (48f / liveSx).coerceIn(0.5f, 480f) * density.density
        val curHitHpx = (48f / liveSy).coerceIn(0.5f, 480f) * density.density
        val layerLocalX = cornerXpx - curHitWpx * 0.5f + localTouch.x
        val layerLocalY = cornerYpx - curHitHpx * 0.5f + localTouch.y
        val l = liveLayer
        val ux = (layerLocalX - canvasWpx * 0.5f) * (l.scale * l.stretchX)
        val uy = (layerLocalY - canvasHpx * 0.5f) * (l.scale * l.stretchY)
        val rad = Math.toRadians(l.rotationDeg.toDouble())
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()
        return Offset(ux * cosR - uy * sinR, ux * sinR + uy * cosR)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("position_corner_handles_overlay_${targetLayer.id}")
    ) {
        // Distinct 4-corner bracket frame overlay around the detected object edges
        Canvas(modifier = Modifier.fillMaxSize()) {
            val frameL = sl * sx
            val frameT = st * sy
            val frameR = sr * sx
            val frameB = sb * sy
            val fw = (frameR - frameL).coerceAtLeast(1f)
            val fh = (frameB - frameT).coerceAtLeast(1f)
            val arm = minOf(14.dp.toPx(), minOf(fw, fh) * 0.35f).coerceAtLeast(4.dp.toPx())
            drawContext.canvas.save()
            drawContext.canvas.scale(1f / sx, 1f / sy)
            drawRect(
                color = Color.White.copy(alpha = 0.45f),
                topLeft = Offset(frameL, frameT),
                size = Size(fw, fh),
                style = Stroke(width = 1.dp.toPx())
            )
            drawRect(
                color = MinimalistRoyalBlue.copy(alpha = 0.72f),
                topLeft = Offset(frameL, frameT),
                size = Size(fw, fh),
                style = Stroke(width = 1.dp.toPx())
            )
            val bracketStroke = 2.5.dp.toPx()
            val corners = listOf(
                Triple(Offset(frameL, frameT), +1f, +1f),
                Triple(Offset(frameR, frameT), -1f, +1f),
                Triple(Offset(frameL, frameB), +1f, -1f),
                Triple(Offset(frameR, frameB), -1f, -1f)
            )
            corners.forEach { (pt, dirX, dirY) ->
                drawLine(
                    color = MinimalistRoyalBlue,
                    start = pt,
                    end = Offset(pt.x + arm * dirX, pt.y),
                    strokeWidth = bracketStroke
                )
                drawLine(
                    color = MinimalistRoyalBlue,
                    start = pt,
                    end = Offset(pt.x, pt.y + arm * dirY),
                    strokeWidth = bracketStroke
                )
            }
            drawContext.canvas.restore()
        }

        val touchState = LocalDirectTouchLayerState.current

        // Top-Left Corner: Delete (Cross)
        Box(
            modifier = Modifier
                .offset(x = tlDpX - hitW * 0.5f, y = topDpY - hitH * 0.5f)
                .size(width = hitW, height = hitH)
                .pointerInput("position_delete_claim", targetLayer.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        touchState?.claimedByHandle = true
                        touchState?.suppressTapUntilAllUp = true
                    }
                }
                .clickable { onDeleteLayer(liveLayer.id) }
                .testTag("position_corner_delete"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = 1f / sx
                        scaleY = 1f / sy
                    }
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(StudioCoral)
                    .border(1.8.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Delete Layer",
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        // Top-Right Corner: Rotate Gesture
        Box(
            modifier = Modifier
                .offset(x = trDpX - hitW * 0.5f, y = topDpY - hitH * 0.5f)
                .size(width = hitW, height = hitH)
                .pointerInput("position_rotate_claim", targetLayer.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        touchState?.claimedByHandle = true
                        touchState?.suppressTapUntilAllUp = true
                    }
                }
                .pointerInput("position_rotate", targetLayer.id, trX, topY) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        var started = false
                        val startRel = mapHandleLocalToCanvasCenterRel(trX, topY, down.position)
                        var lastAngle = atan2(startRel.y, startRel.x)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) break
                                change.consume()
                                val curRel = mapHandleLocalToCanvasCenterRel(trX, topY, change.position)
                                if (!started) {
                                    val movedScreenPx = hypot(
                                        (curRel.x - startRel.x) * liveParentScale * liveCanvasZoom,
                                        (curRel.y - startRel.y) * liveParentScale * liveCanvasZoom
                                    )
                                    if (movedScreenPx >= (viewConfiguration.touchSlop * 0.35f).coerceAtLeast(2f)) {
                                        started = true
                                        onBeginTransaction()
                                        lastAngle = atan2(curRel.y, curRel.x)
                                    }
                                } else if (!liveRotLocked && hypot(curRel.x, curRel.y) > 4f) {
                                    val newAngle = atan2(curRel.y, curRel.x)
                                    var deltaRad = newAngle - lastAngle
                                    while (deltaRad > PI.toFloat()) deltaRad -= (2f * PI.toFloat())
                                    while (deltaRad < -PI.toFloat()) deltaRad += (2f * PI.toFloat())
                                    val deltaDeg = Math.toDegrees(deltaRad.toDouble()).toFloat()
                                    lastAngle = newAngle
                                    if (abs(deltaDeg) > 0.01f) {
                                        liveOnTransform(liveLayer.id, 0f, 0f, 1f, deltaDeg, 1f, 1f)
                                    }
                                }
                            }
                        } finally {
                            if (started) onEndTransaction()
                        }
                    }
                }
                .testTag("position_corner_rotate"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = 1f / sx
                        scaleY = 1f / sy
                    }
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MinimalistRoyalBlue)
                    .border(1.8.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                    contentDescription = "Rotate Layer",
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        // Bottom-Left Corner: Flip Horizontal
        Box(
            modifier = Modifier
                .offset(x = tlDpX - hitW * 0.5f, y = botDpY - hitH * 0.5f)
                .size(width = hitW, height = hitH)
                .pointerInput("position_flip_claim", targetLayer.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        touchState?.claimedByHandle = true
                        touchState?.suppressTapUntilAllUp = true
                    }
                }
                .clickable { onFlipHorizontalLayer(liveLayer.id) }
                .testTag("position_corner_flip"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = 1f / sx
                        scaleY = 1f / sy
                    }
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MinimalistRoyalBlue)
                    .border(1.8.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Flip,
                    contentDescription = "Flip Horizontal",
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        // Bottom-Right Corner: Zoom Gesture
        Box(
            modifier = Modifier
                .offset(x = trDpX - hitW * 0.5f, y = botDpY - hitH * 0.5f)
                .size(width = hitW, height = hitH)
                .pointerInput("position_zoom_claim", targetLayer.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        touchState?.claimedByHandle = true
                        touchState?.suppressTapUntilAllUp = true
                    }
                }
                .pointerInput("position_zoom", targetLayer.id, brX, botY) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        var started = false
                        val startRel = mapHandleLocalToCanvasCenterRel(brX, botY, down.position)
                        var lastDist = hypot(startRel.x, startRel.y)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) break
                                change.consume()
                                val curRel = mapHandleLocalToCanvasCenterRel(brX, botY, change.position)
                                if (!started) {
                                    val movedScreenPx = hypot(
                                        (curRel.x - startRel.x) * liveParentScale * liveCanvasZoom,
                                        (curRel.y - startRel.y) * liveParentScale * liveCanvasZoom
                                    )
                                    if (movedScreenPx >= (viewConfiguration.touchSlop * 0.35f).coerceAtLeast(2f)) {
                                        started = true
                                        onBeginTransaction()
                                        lastDist = hypot(curRel.x, curRel.y)
                                    }
                                } else if (!liveZoomLocked) {
                                    val newDist = hypot(curRel.x, curRel.y)
                                    if (lastDist > 6f && newDist > 6f) {
                                        val zoomFactor = (newDist / lastDist).coerceIn(0.6f, 1.8f)
                                        lastDist = newDist
                                        if (abs(zoomFactor - 1f) > 0.001f) {
                                            liveOnTransform(liveLayer.id, 0f, 0f, zoomFactor, 0f, 1f, 1f)
                                        }
                                    }
                                }
                            }
                        } finally {
                            if (started) onEndTransaction()
                        }
                    }
                }
                .testTag("position_corner_zoom"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = 1f / sx
                        scaleY = 1f / sy
                    }
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MinimalistRoyalBlue)
                    .border(1.8.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ZoomOutMap,
                    contentDescription = "Zoom Layer",
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

private fun computeVisualSilhouetteLocalRect(
    boxWpx: Float,
    boxHpx: Float,
    contentLocalRect: RectF,
    padRatioX: Float,
    padRatioY: Float,
    transform3D: com.example.model.Layer3DTransform,
    flipH: Boolean,
    flipV: Boolean,
    extraPadPx: Float = 0f
): RectF {
    val safeW = boxWpx.coerceAtLeast(1f)
    val safeH = boxHpx.coerceAtLeast(1f)
    val padX = ((padRatioX - 1f).coerceAtLeast(0f) * 0.5f) * safeW
    val padY = ((padRatioY - 1f).coerceAtLeast(0f) * 0.5f) * safeH
    val hasExtra = padX > 0.5f || padY > 0.5f || !transform3D.isIdentity()
    val rawRect = if (!hasExtra) {
        RectF(contentLocalRect)
    } else {
        val baseL = minOf(contentLocalRect.left, -padX)
        val baseT = minOf(contentLocalRect.top, -padY)
        val baseR = maxOf(contentLocalRect.right, safeW + padX)
        val baseB = maxOf(contentLocalRect.bottom, safeH + padY)
        val mapped = if (transform3D.isIdentity()) {
            RectF(baseL, baseT, baseR, baseB)
        } else {
            val quad = LayerTransformMatrix.mapQuadForRect(
                left = baseL,
                top = baseT,
                right = baseR,
                bottom = baseB,
                boxW = safeW,
                boxH = safeH,
                transform3D = transform3D
            )
            val bb = LayerTransformMatrix.computeQuadBoundingBox(quad, paddingPx = 0f)
            RectF(bb.minX, bb.minY, bb.maxX, bb.maxY)
        }
        val fl = if (flipH) safeW - mapped.right else mapped.left
        val fr = if (flipH) safeW - mapped.left else mapped.right
        val ft = if (flipV) safeH - mapped.bottom else mapped.top
        val fb = if (flipV) safeH - mapped.top else mapped.bottom
        RectF(minOf(fl, fr), minOf(ft, fb), maxOf(fl, fr), maxOf(ft, fb))
    }
    if (extraPadPx > 0.1f) {
        rawRect.inset(-extraPadPx, -extraPadPx)
    }
    return rawRect
}

internal data class ShapeAwareContourResult(
    val bitmap: Bitmap,
    val marginScreenX: Float,
    val marginScreenY: Float
)

private fun edt1D(
    f: FloatArray,
    d: FloatArray,
    v: IntArray,
    z: FloatArray,
    len: Int
) {
    var k = 0
    v[0] = 0
    z[0] = Float.NEGATIVE_INFINITY
    z[1] = Float.POSITIVE_INFINITY
    for (q in 1 until len) {
        var s = ((f[q] + q * q) - (f[v[k]] + v[k] * v[k])) / (2f * q - 2f * v[k])
        while (s <= z[k] && k > 0) {
            k--
            s = ((f[q] + q * q) - (f[v[k]] + v[k] * v[k])) / (2f * q - 2f * v[k])
        }
        k++
        v[k] = q
        z[k] = s
        z[k + 1] = Float.POSITIVE_INFINITY
    }
    k = 0
    for (q in 0 until len) {
        while (z[k + 1] < q) {
            k++
        }
        val dx = (q - v[k]).toFloat()
        d[q] = dx * dx + f[v[k]]
    }
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val denom = (edge1 - edge0).coerceAtLeast(1e-4f)
    val t = ((x - edge0) / denom).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun buildShapeAwareSelectionOutlineBitmap(
    visWpx: Float,
    visHpx: Float,
    sx: Float,
    sy: Float,
    densityPx: Float,
    frameColorArgb: Int,
    drawer: (AndroidCanvas, Float, Float) -> Unit
): ShapeAwareContourResult? {
    val screenW = (visWpx * sx).coerceAtLeast(2f)
    val screenH = (visHpx * sy).coerceAtLeast(2f)
    val maxScreenSide = maxOf(screenW, screenH).coerceAtLeast(1f)
    val maxCoreDim = 320f
    val bufScale = minOf(1f, maxCoreDim / maxScreenSide).coerceAtLeast(0.08f)

    val coreW = (screenW * bufScale).roundToInt().coerceIn(8, 320)
    val coreH = (screenH * bufScale).roundToInt().coerceIn(8, 320)
    val scaleXToBuf = coreW.toFloat() / visWpx.coerceAtLeast(1f)
    val scaleYToBuf = coreH.toFloat() / visHpx.coerceAtLeast(1f)
    val effBufPerScreen = (coreW.toFloat() / screenW).coerceAtLeast(0.05f)

    val gapScreenPx = 9.5f * densityPx
    val strokeScreenPx = maxOf(2.2f * densityPx, 1.35f / effBufPerScreen)
    val maxEffectReachScreen = gapScreenPx + strokeScreenPx + 3f
    val marginBuf = ceil(maxOf(maxEffectReachScreen * effBufPerScreen, 4f) + 2f).toInt().coerceIn(8, 96)

    val totalW = coreW + marginBuf * 2
    val totalH = coreH + marginBuf * 2
    val totalPixels = totalW * totalH

    val srcBmp = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
    val sc = AndroidCanvas(srcBmp)
    sc.translate(marginBuf.toFloat(), marginBuf.toFloat())
    sc.scale(scaleXToBuf, scaleYToBuf)
    drawer(sc, visWpx, visHpx)

    val pixels = IntArray(totalPixels)
    srcBmp.getPixels(pixels, 0, totalW, 0, 0, totalW, totalH)
    srcBmp.recycle()

    val inside = BooleanArray(totalPixels)
    var anyOpaque = false
    for (i in 0 until totalPixels) {
        val alpha = (pixels[i] ushr 24) and 0xFF
        if (alpha >= 20) {
            inside[i] = true
            anyOpaque = true
        }
    }
    if (!anyOpaque) return null

    // Flood-fill strictly from exterior border so enclosed interior holes ("o", "e", center loops)
    // do not receive distracting inner rings, while exterior concavities & multi-object gaps curve cleanly.
    val exterior = BooleanArray(totalPixels)
    val queue = IntArray(totalPixels)
    var qHead = 0
    var qTail = 0
    fun enqueue(idx: Int) {
        if (!inside[idx] && !exterior[idx]) {
            exterior[idx] = true
            queue[qTail++] = idx
        }
    }
    for (x in 0 until totalW) {
        enqueue(x)
        enqueue((totalH - 1) * totalW + x)
    }
    for (y in 1 until (totalH - 1)) {
        enqueue(y * totalW)
        enqueue(y * totalW + (totalW - 1))
    }
    while (qHead < qTail) {
        val cur = queue[qHead++]
        val cx = cur % totalW
        val cy = cur / totalW
        if (cx > 0) enqueue(cur - 1)
        if (cx + 1 < totalW) enqueue(cur + 1)
        if (cy > 0) enqueue(cur - totalW)
        if (cy + 1 < totalH) enqueue(cur + totalW)
    }

    val inf = 4_000_000f
    val colDistSq = FloatArray(totalPixels)
    val distSq = FloatArray(totalPixels)
    val maxSide = maxOf(totalW, totalH)
    val fBuf = FloatArray(maxSide)
    val dBuf = FloatArray(maxSide)
    val vBuf = IntArray(maxSide)
    val zBuf = FloatArray(maxSide + 1)

    for (x in 0 until totalW) {
        for (y in 0 until totalH) {
            fBuf[y] = if (!exterior[y * totalW + x]) 0f else inf
        }
        edt1D(fBuf, dBuf, vBuf, zBuf, totalH)
        for (y in 0 until totalH) {
            colDistSq[y * totalW + x] = dBuf[y]
        }
    }
    for (y in 0 until totalH) {
        val rowOff = y * totalW
        for (x in 0 until totalW) {
            fBuf[x] = colDistSq[rowOff + x]
        }
        edt1D(fBuf, dBuf, vBuf, zBuf, totalW)
        for (x in 0 until totalW) {
            distSq[rowOff + x] = dBuf[x]
        }
    }

    val aaScreenPx = maxOf(1.15f / effBufPerScreen, 1.0f)
    val flatR = (frameColorArgb ushr 16) and 0xFF
    val flatG = (frameColorArgb ushr 8) and 0xFF
    val flatB = frameColorArgb and 0xFF

    val outPixels = IntArray(totalPixels)
    for (i in 0 until totalPixels) {
        if (!exterior[i]) continue
        val dScreen = sqrt(distSq[i]) / effBufPerScreen
        val innerEdge = smoothstep(-aaScreenPx * 0.65f, aaScreenPx * 0.65f, dScreen - gapScreenPx)
        val outerEdge = smoothstep(-aaScreenPx * 0.65f, aaScreenPx * 0.65f, (gapScreenPx + strokeScreenPx) - dScreen)
        val coreAlpha = (innerEdge * outerEdge).coerceIn(0f, 1f)

        if (coreAlpha > 0.004f) {
            val aInt = (coreAlpha * 255f).roundToInt().coerceIn(0, 255)
            outPixels[i] = (aInt shl 24) or (flatR shl 16) or (flatG shl 8) or flatB
        }
    }

    val outBmp = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
    outBmp.setPixels(outPixels, 0, totalW, 0, 0, totalW, totalH)
    return ShapeAwareContourResult(
        bitmap = outBmp,
        marginScreenX = marginBuf * (screenW / coreW.toFloat()),
        marginScreenY = marginBuf * (screenH / coreH.toFloat())
    )
}

@Composable
private fun VisualOnlySelectionFrameOverlay(
    layerId: String,
    boxWpx: Float,
    boxHpx: Float,
    originX: Float,
    originY: Float,
    localRect: RectF,
    transform3D: com.example.model.Layer3DTransform,
    effectiveScaleX: Float,
    effectiveScaleY: Float,
    frameColor: Color,
    silhouetteLocalRect: RectF = localRect,
    silhouetteKey: Any? = null,
    silhouetteDrawer: ((AndroidCanvas, Float, Float) -> Unit)? = null
) {
    val densityPx = LocalDensity.current.density
    val sx = effectiveScaleX.coerceAtLeast(0.001f)
    val sy = effectiveScaleY.coerceAtLeast(0.001f)
    val qSx = ((sx * 12f).roundToInt().coerceAtLeast(1)) / 12f
    val qSy = ((sy * 12f).roundToInt().coerceAtLeast(1)) / 12f
    val frameArgb = frameColor.toArgb()

    val contourResult = remember(
        silhouetteKey,
        silhouetteLocalRect,
        qSx,
        qSy,
        densityPx,
        frameArgb
    ) {
        silhouetteDrawer?.let { drawer ->
            buildShapeAwareSelectionOutlineBitmap(
                visWpx = silhouetteLocalRect.width().coerceAtLeast(1f),
                visHpx = silhouetteLocalRect.height().coerceAtLeast(1f),
                sx = qSx,
                sy = qSy,
                densityPx = densityPx,
                frameColorArgb = frameArgb,
                drawer = drawer
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("selection_bounding_box_$layerId")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawContext.canvas.save()
            drawContext.canvas.scale(1f / sx, 1f / sy)
            if (contourResult != null) {
                val dstLeft = (originX + silhouetteLocalRect.left) * sx - contourResult.marginScreenX
                val dstTop = (originY + silhouetteLocalRect.top) * sy - contourResult.marginScreenY
                val dstRight = (originX + silhouetteLocalRect.right) * sx + contourResult.marginScreenX
                val dstBottom = (originY + silhouetteLocalRect.bottom) * sy + contourResult.marginScreenY
                val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawBitmap(
                        contourResult.bitmap,
                        null,
                        RectF(dstLeft, dstTop, dstRight, dstBottom),
                        paint
                    )
                }
            } else {
                val gapPx = 9.5.dp.toPx()
                val strokeW = 2.2.dp.toPx()
                val sl = (originX + localRect.left) * sx - gapPx
                val st = (originY + localRect.top) * sy - gapPx
                val sr = (originX + localRect.right) * sx + gapPx
                val sb = (originY + localRect.bottom) * sy + gapPx
                val fallbackPath = Path().apply {
                    if (transform3D.isIdentity()) {
                        addRoundRect(
                            androidx.compose.ui.geometry.RoundRect(
                                left = sl,
                                top = st,
                                right = sr,
                                bottom = sb,
                                radiusX = gapPx * 1.4f,
                                radiusY = gapPx * 1.4f
                            )
                        )
                    } else {
                        val quad = LayerTransformMatrix.mapQuadForRect(
                            left = localRect.left,
                            top = localRect.top,
                            right = localRect.right,
                            bottom = localRect.bottom,
                            boxW = boxWpx.coerceAtLeast(1f),
                            boxH = boxHpx.coerceAtLeast(1f),
                            transform3D = transform3D
                        )
                        val raw = (0 until 4).map { i ->
                            Offset((originX + quad[i * 2]) * sx, (originY + quad[i * 2 + 1]) * sy)
                        }
                        val cx = raw.sumOf { it.x.toDouble() }.toFloat() * 0.25f
                        val cy = raw.sumOf { it.y.toDouble() }.toFloat() * 0.25f
                        val expanded = raw.map { pt ->
                            val vx = pt.x - cx
                            val vy = pt.y - cy
                            val len = hypot(vx, vy).coerceAtLeast(1f)
                            Offset(pt.x + (vx / len) * (gapPx * 1.3f), pt.y + (vy / len) * (gapPx * 1.3f))
                        }
                        moveTo(expanded[0].x, expanded[0].y)
                        lineTo(expanded[1].x, expanded[1].y)
                        lineTo(expanded[2].x, expanded[2].y)
                        lineTo(expanded[3].x, expanded[3].y)
                        close()
                    }
                }
                drawPath(
                    path = fallbackPath,
                    color = frameColor,
                    style = Stroke(width = strokeW)
                )
            }
            drawContext.canvas.restore()
        }
    }
}

@Composable
private fun StretchHandlesOverlay(
    targetLayer: EditorLayer,
    boxWpx: Float,
    boxHpx: Float,
    originX: Float,
    originY: Float,
    localRect: RectF,
    parentScale: Float,
    canvasZoom: Float,
    canvasWpx: Float,
    canvasHpx: Float,
    hideVisuals: Boolean,
    onBeginTransaction: () -> Unit,
    onEndTransaction: () -> Unit,
    onAnchoredStretch: (
        layerId: String,
        signX: Float,
        signY: Float,
        screenLocalDeltaX: Float,
        screenLocalDeltaY: Float,
        boxWpx: Float,
        boxHpx: Float,
        canvasWpx: Float,
        canvasHpx: Float,
        anchorOffsetLocalX: Float,
        anchorOffsetLocalY: Float
    ) -> Unit
) {
    val density = LocalDensity.current
    val liveLayer by rememberUpdatedState(targetLayer)
    val liveParentScale by rememberUpdatedState(parentScale)
    val liveCanvasZoom by rememberUpdatedState(canvasZoom)
    val effBounds = remember(localRect, boxWpx, boxHpx, targetLayer.transform3D) {
        if (targetLayer.transform3D.isIdentity()) {
            localRect
        } else {
            val quad = LayerTransformMatrix.mapQuadForRect(
                left = localRect.left,
                top = localRect.top,
                right = localRect.right,
                bottom = localRect.bottom,
                boxW = boxWpx.coerceAtLeast(1f),
                boxH = boxHpx.coerceAtLeast(1f),
                transform3D = targetLayer.transform3D
            )
            val bb = LayerTransformMatrix.computeQuadBoundingBox(quad, paddingPx = 0f)
            RectF(bb.minX, bb.minY, bb.maxX, bb.maxY)
        }
    }

    val sl = originX + effBounds.left
    val st = originY + effBounds.top
    val sr = originX + effBounds.right
    val sb = originY + effBounds.bottom
    val visWpx = effBounds.width().coerceAtLeast(1f)
    val visHpx = effBounds.height().coerceAtLeast(1f)
    val anchorOffX = effBounds.centerX() - boxWpx * 0.5f
    val anchorOffY = effBounds.centerY() - boxHpx * 0.5f

    val sx = (targetLayer.scale * targetLayer.stretchX * parentScale * canvasZoom).coerceAtLeast(0.05f)
    val sy = (targetLayer.scale * targetLayer.stretchY * parentScale * canvasZoom).coerceAtLeast(0.05f)

    val lDp = with(density) { sl.toDp() }
    val tDp = with(density) { st.toDp() }
    val rDp = with(density) { sr.toDp() }
    val bDp = with(density) { sb.toDp() }
    val cxDp = (lDp + rDp) * 0.5f
    val cyDp = (tDp + bDp) * 0.5f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("stretch_handles_overlay_${targetLayer.id}")
    ) {
        if (!hideVisuals) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val frameL = sl * sx
                val frameT = st * sy
                val frameR = sr * sx
                val frameB = sb * sy
                drawContext.canvas.save()
                drawContext.canvas.scale(1f / sx, 1f / sy)
                drawRect(
                    color = Color.Black.copy(alpha = 0.45f),
                    topLeft = Offset(frameL, frameT),
                    size = Size((frameR - frameL).coerceAtLeast(1f), (frameB - frameT).coerceAtLeast(1f)),
                    style = Stroke(width = 3.2.dp.toPx())
                )
                drawRect(
                    color = MinimalistRoyalBlue,
                    topLeft = Offset(frameL, frameT),
                    size = Size((frameR - frameL).coerceAtLeast(1f), (frameB - frameT).coerceAtLeast(1f)),
                    style = Stroke(width = 1.8.dp.toPx())
                )
                drawContext.canvas.restore()
            }
        }

        fun dispatchStretch(signX: Float, signY: Float, canvasDx: Float, canvasDy: Float) {
            onAnchoredStretch(
                liveLayer.id,
                signX,
                signY,
                canvasDx,
                canvasDy,
                visWpx,
                visHpx,
                canvasWpx,
                canvasHpx,
                anchorOffX,
                anchorOffY
            )
        }

        // 4 Edge Stretch Handles (Top, Bottom, Left, Right)
        StretchDragHandle(
            xDp = cxDp,
            yDp = tDp,
            isHorizontalBar = true,
            signX = 0f,
            signY = -1f,
            layerId = targetLayer.id,
            sx = sx,
            sy = sy,
            scaleProvider = {
                (liveLayer.scale * liveLayer.stretchX * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f) to
                    (liveLayer.scale * liveLayer.stretchY * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f)
            },
            layerScaleProvider = {
                (liveLayer.scale * liveLayer.stretchX).coerceAtLeast(0.01f) to
                    (liveLayer.scale * liveLayer.stretchY).coerceAtLeast(0.01f)
            },
            hideVisuals = hideVisuals,
            tag = "stretch_edge_top",
            onDragStart = onBeginTransaction,
            onDragEnd = onEndTransaction,
            onStretchDelta = { dx, dy -> dispatchStretch(0f, -1f, dx, dy) }
        )
        StretchDragHandle(
            xDp = cxDp,
            yDp = bDp,
            isHorizontalBar = true,
            signX = 0f,
            signY = +1f,
            layerId = targetLayer.id,
            sx = sx,
            sy = sy,
            scaleProvider = {
                (liveLayer.scale * liveLayer.stretchX * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f) to
                    (liveLayer.scale * liveLayer.stretchY * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f)
            },
            layerScaleProvider = {
                (liveLayer.scale * liveLayer.stretchX).coerceAtLeast(0.01f) to
                    (liveLayer.scale * liveLayer.stretchY).coerceAtLeast(0.01f)
            },
            hideVisuals = hideVisuals,
            tag = "stretch_edge_bottom",
            onDragStart = onBeginTransaction,
            onDragEnd = onEndTransaction,
            onStretchDelta = { dx, dy -> dispatchStretch(0f, +1f, dx, dy) }
        )
        StretchDragHandle(
            xDp = lDp,
            yDp = cyDp,
            isHorizontalBar = false,
            signX = -1f,
            signY = 0f,
            layerId = targetLayer.id,
            sx = sx,
            sy = sy,
            scaleProvider = {
                (liveLayer.scale * liveLayer.stretchX * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f) to
                    (liveLayer.scale * liveLayer.stretchY * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f)
            },
            layerScaleProvider = {
                (liveLayer.scale * liveLayer.stretchX).coerceAtLeast(0.01f) to
                    (liveLayer.scale * liveLayer.stretchY).coerceAtLeast(0.01f)
            },
            hideVisuals = hideVisuals,
            tag = "stretch_edge_left",
            onDragStart = onBeginTransaction,
            onDragEnd = onEndTransaction,
            onStretchDelta = { dx, dy -> dispatchStretch(-1f, 0f, dx, dy) }
        )
        StretchDragHandle(
            xDp = rDp,
            yDp = cyDp,
            isHorizontalBar = false,
            signX = +1f,
            signY = 0f,
            layerId = targetLayer.id,
            sx = sx,
            sy = sy,
            scaleProvider = {
                (liveLayer.scale * liveLayer.stretchX * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f) to
                    (liveLayer.scale * liveLayer.stretchY * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f)
            },
            layerScaleProvider = {
                (liveLayer.scale * liveLayer.stretchX).coerceAtLeast(0.01f) to
                    (liveLayer.scale * liveLayer.stretchY).coerceAtLeast(0.01f)
            },
            hideVisuals = hideVisuals,
            tag = "stretch_edge_right",
            onDragStart = onBeginTransaction,
            onDragEnd = onEndTransaction,
            onStretchDelta = { dx, dy -> dispatchStretch(+1f, 0f, dx, dy) }
        )

        // 4 Corner Stretch Handles (TL, TR, BL, BR)
        StretchDragHandle(
            xDp = lDp,
            yDp = tDp,
            isHorizontalBar = null,
            signX = -1f,
            signY = -1f,
            layerId = targetLayer.id,
            sx = sx,
            sy = sy,
            scaleProvider = {
                (liveLayer.scale * liveLayer.stretchX * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f) to
                    (liveLayer.scale * liveLayer.stretchY * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f)
            },
            layerScaleProvider = {
                (liveLayer.scale * liveLayer.stretchX).coerceAtLeast(0.01f) to
                    (liveLayer.scale * liveLayer.stretchY).coerceAtLeast(0.01f)
            },
            hideVisuals = hideVisuals,
            tag = "stretch_corner_tl",
            onDragStart = onBeginTransaction,
            onDragEnd = onEndTransaction,
            onStretchDelta = { dx, dy -> dispatchStretch(-1f, -1f, dx, dy) }
        )
        StretchDragHandle(
            xDp = rDp,
            yDp = tDp,
            isHorizontalBar = null,
            signX = +1f,
            signY = -1f,
            layerId = targetLayer.id,
            sx = sx,
            sy = sy,
            scaleProvider = {
                (liveLayer.scale * liveLayer.stretchX * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f) to
                    (liveLayer.scale * liveLayer.stretchY * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f)
            },
            layerScaleProvider = {
                (liveLayer.scale * liveLayer.stretchX).coerceAtLeast(0.01f) to
                    (liveLayer.scale * liveLayer.stretchY).coerceAtLeast(0.01f)
            },
            hideVisuals = hideVisuals,
            tag = "stretch_corner_tr",
            onDragStart = onBeginTransaction,
            onDragEnd = onEndTransaction,
            onStretchDelta = { dx, dy -> dispatchStretch(+1f, -1f, dx, dy) }
        )
        StretchDragHandle(
            xDp = lDp,
            yDp = bDp,
            isHorizontalBar = null,
            signX = -1f,
            signY = +1f,
            layerId = targetLayer.id,
            sx = sx,
            sy = sy,
            scaleProvider = {
                (liveLayer.scale * liveLayer.stretchX * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f) to
                    (liveLayer.scale * liveLayer.stretchY * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f)
            },
            layerScaleProvider = {
                (liveLayer.scale * liveLayer.stretchX).coerceAtLeast(0.01f) to
                    (liveLayer.scale * liveLayer.stretchY).coerceAtLeast(0.01f)
            },
            hideVisuals = hideVisuals,
            tag = "stretch_corner_bl",
            onDragStart = onBeginTransaction,
            onDragEnd = onEndTransaction,
            onStretchDelta = { dx, dy -> dispatchStretch(-1f, +1f, dx, dy) }
        )
        StretchDragHandle(
            xDp = rDp,
            yDp = bDp,
            isHorizontalBar = null,
            signX = +1f,
            signY = +1f,
            layerId = targetLayer.id,
            sx = sx,
            sy = sy,
            scaleProvider = {
                (liveLayer.scale * liveLayer.stretchX * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f) to
                    (liveLayer.scale * liveLayer.stretchY * liveParentScale * liveCanvasZoom).coerceAtLeast(0.05f)
            },
            layerScaleProvider = {
                (liveLayer.scale * liveLayer.stretchX).coerceAtLeast(0.01f) to
                    (liveLayer.scale * liveLayer.stretchY).coerceAtLeast(0.01f)
            },
            hideVisuals = hideVisuals,
            tag = "stretch_corner_br",
            onDragStart = onBeginTransaction,
            onDragEnd = onEndTransaction,
            onStretchDelta = { dx, dy -> dispatchStretch(+1f, +1f, dx, dy) }
        )
    }
}

@Composable
private fun StretchDragHandle(
    xDp: androidx.compose.ui.unit.Dp,
    yDp: androidx.compose.ui.unit.Dp,
    isHorizontalBar: Boolean?,
    signX: Float,
    signY: Float,
    layerId: String,
    sx: Float,
    sy: Float,
    scaleProvider: () -> Pair<Float, Float>,
    layerScaleProvider: () -> Pair<Float, Float>,
    hideVisuals: Boolean,
    tag: String,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onStretchDelta: (canvasLocalDx: Float, canvasLocalDy: Float) -> Unit
) {
    val liveScaleProvider by rememberUpdatedState(scaleProvider)
    val liveLayerScaleProvider by rememberUpdatedState(layerScaleProvider)
    val liveOnStretchDelta by rememberUpdatedState(onStretchDelta)
    val hitW = (40f / sx).dp
    val hitH = (40f / sy).dp
    val touchState = LocalDirectTouchLayerState.current
    Box(
        modifier = Modifier
            .offset(x = xDp - hitW * 0.5f, y = yDp - hitH * 0.5f)
            .size(width = hitW, height = hitH)
            .pointerInput(tag, layerId, "stretchClaim") {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touchState?.claimedByHandle = true
                    touchState?.suppressTapUntilAllUp = true
                }
            }
            .pointerInput(tag, layerId) {
                detectScaleAwareDragGestures(
                    effectiveScaleProvider = {
                        val (csx, csy) = liveScaleProvider()
                        maxOf(csx, csy)
                    },
                    onDragStart = onDragStart,
                    onDragEnd = onDragEnd
                ) { _, dragAmount ->
                    val (lsx, lsy) = liveLayerScaleProvider()
                    val canvasDx = if (signX != 0f) dragAmount.x * lsx else 0f
                    val canvasDy = if (signY != 0f) dragAmount.y * lsy else 0f
                    liveOnStretchDelta(canvasDx, canvasDy)
                }
            }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        if (!hideVisuals) {
            if (isHorizontalBar != null) {
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = 1f / sx
                            scaleY = 1f / sy
                        }
                        .size(
                            width = if (isHorizontalBar) 24.dp else 6.dp,
                            height = if (isHorizontalBar) 6.dp else 24.dp
                        )
                        .clip(RoundedCornerShape(999.dp))
                        .background(MinimalistRoyalBlue)
                        .border(1.5.dp, Color.White, RoundedCornerShape(999.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = 1f / sx
                            scaleY = 1f / sy
                        }
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(MinimalistRoyalBlue)
                        .border(2.dp, Color.White, CircleShape)
                )
            }
        }
    }
}

private enum class DragAxis {
    NONE,
    HORIZONTAL,
    VERTICAL
}

private fun containsLayerId(layer: EditorLayer, targetId: String?): Boolean {
    if (targetId == null) return false
    if (layer.id == targetId) return true
    if (layer is GroupLayer) {
        return layer.children.any { containsLayerId(it, targetId) }
    }
    return false
}

private fun computeEffectiveNormalizedRect(
    contentNorm: RectF,
    liveCrop: ImageCropRect,
    isBeingCropped: Boolean,
    flipHorizontal: Boolean = false,
    flipVertical: Boolean = false
): RectF {
    val l: Float
    val t: Float
    val r: Float
    val b: Float
    if (isBeingCropped || liveCrop.isFull()) {
        l = contentNorm.left
        t = contentNorm.top
        r = contentNorm.right
        b = contentNorm.bottom
    } else {
        val lc = liveCrop.normalized()
        l = max(contentNorm.left, lc.left)
        t = max(contentNorm.top, lc.top)
        r = min(contentNorm.right, lc.right)
        b = min(contentNorm.bottom, lc.bottom)
    }
    val base = if (r > l + 0.02f && b > t + 0.02f) {
        RectF(l, t, r, b)
    } else {
        contentNorm
    }
    return RectF(
        if (flipHorizontal) 1f - base.right else base.left,
        if (flipVertical) 1f - base.bottom else base.top,
        if (flipHorizontal) 1f - base.left else base.right,
        if (flipVertical) 1f - base.top else base.bottom
    )
}

private val LocalDirectTouchLayerState = compositionLocalOf<DirectTouchLayerState?> { null }

/**
 * Coordinates two-stage touch ownership across Viewport Initial, Layer HitBox Main, and Handles:
 * - Stage 1 (First Tap — Selection Only): Selection never activates on pointer down and never changes
 *   until ALL active pointers are released as a valid single-finger tap within touchSlop.
 * - Stage 2 (Subsequent Gesture — Transformation): Transformation only activates when the gesture
 *   session starts on an object that is ALREADY selected, and remains locked to that object's identity.
 */
private class DirectTouchLayerState {
    var gestureToken: Long = 0L
    var sessionStartSelectedId: String? = null
    var sessionStartSelectedSet: Set<String> = emptySet()
    var activeTouchTargetId: String? = null
    var latchedTransformLayerId: String? = null
    var claimedByHandle: Boolean = false
    var suppressTapUntilAllUp: Boolean = false
    var maxSimultaneousPointers: Int = 0
    var lastTapLayerId: String? = null
    var lastTapUptimeMillis: Long = 0L

    fun beginNewGestureSession(
        selectedId: String?,
        selectedSet: Set<String>
    ) {
        gestureToken += 1L
        sessionStartSelectedId = selectedId
        sessionStartSelectedSet = selectedSet
        activeTouchTargetId = null
        latchedTransformLayerId = null
        claimedByHandle = false
        suppressTapUntilAllUp = false
        maxSimultaneousPointers = 1
    }
}

private suspend fun PointerInputScope.detectTwoStageLayerMoveZoomAndTap(
    interactiveTargetId: String,
    density: Float,
    directTouchState: DirectTouchLayerState?,
    isTargetSelectedProvider: () -> Boolean,
    isTextLayerProvider: () -> Boolean,
    screenDeltaConverter: (localDelta: Offset) -> Offset,
    onTapCompleted: () -> Unit,
    onDoubleTapCompleted: () -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit,
    onAxisMove: (screenDx: Float, screenDy: Float) -> Unit,
    onTwoFingerZoom: (zoomFactor: Float) -> Unit
) {
    val safeDensity = density.coerceAtLeast(1f)
    val tapSlopPx = viewConfiguration.touchSlop
    val initialSlopScreenPx = maxOf(tapSlopPx, 8f * safeDensity)
    val axisSwitchThresholdPx = (10f * safeDensity).coerceAtLeast(8f)

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val touchState = directTouchState
        val sessionToken = touchState?.gestureToken ?: -1L
        val canTransformThisGesture = if (touchState != null) {
            (touchState.latchedTransformLayerId == interactiveTargetId) ||
                (touchState.activeTouchTargetId == interactiveTargetId &&
                    (interactiveTargetId == touchState.sessionStartSelectedId ||
                        interactiveTargetId in touchState.sessionStartSelectedSet))
        } else {
            isTargetSelectedProvider()
        }

        val downLocalPos = down.position
        var activeId = down.id
        var maxPointersObserved = currentEvent.changes.count { it.pressed }.coerceAtLeast(1)
        var exceededTapSlop = false
        var anyConsumedBeforeRelease = down.isConsumed
        var pastTransformSlop = false
        var gestureStarted = false
        var wasMultiTouch = maxPointersObserved >= 2
        if (wasMultiTouch) {
            exceededTapSlop = true
            touchState?.suppressTapUntilAllUp = true
            touchState?.lastTapLayerId = null
        }

        var lockedAxis = DragAxis.NONE
        var overSlopScreenX = 0f
        var overSlopScreenY = 0f
        var switchAccumPerpPx = 0f
        var prevPinchIds = emptySet<PointerId>()
        var prevPinchSpan: Float? = null
        var lastEvent: androidx.compose.ui.input.pointer.PointerEvent? = null

        try {
            while (true) {
                val event = awaitPointerEvent()
                lastEvent = event
                val pressedChanges = event.changes.filter { it.pressed }
                val pressedCount = pressedChanges.size
                if (pressedCount > maxPointersObserved) {
                    maxPointersObserved = pressedCount
                }
                if (pressedCount >= 2 || (touchState?.maxSimultaneousPointers ?: 1) >= 2) {
                    wasMultiTouch = true
                    exceededTapSlop = true
                    touchState?.suppressTapUntilAllUp = true
                    touchState?.lastTapLayerId = null
                }
                if (touchState != null && touchState.gestureToken != sessionToken) {
                    exceededTapSlop = true
                }

                val primaryTrack = event.changes.firstOrNull { it.id == down.id }
                if (primaryTrack != null) {
                    val stepDist = screenDeltaConverter(primaryTrack.position - primaryTrack.previousPosition).getDistance()
                    val dispFromDown = screenDeltaConverter(primaryTrack.position - downLocalPos).getDistance()
                    if (dispFromDown >= tapSlopPx || stepDist >= tapSlopPx) {
                        exceededTapSlop = true
                        touchState?.suppressTapUntilAllUp = true
                        touchState?.lastTapLayerId = null
                    }
                }

                // Stage 1 Rule: Wait strictly until ALL active pointers have been released.
                if (pressedCount == 0) {
                    break
                }

                if (event.changes.any { it.isConsumed }) {
                    anyConsumedBeforeRelease = true
                }

                // Stage 1 Rule: Never move, zoom, rotate, resize, or transform an unselected object during its selection touch.
                if (!canTransformThisGesture) {
                    continue
                }

                if (pressedCount >= 2) {
                    lockedAxis = DragAxis.NONE
                    overSlopScreenX = 0f
                    overSlopScreenY = 0f
                    switchAccumPerpPx = 0f
                    pastTransformSlop = false
                    if (event.changes.none { it.isConsumed }) {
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
                        val oldSpan = prevPinchSpan
                        if (prevPinchIds != curIds || oldSpan == null || oldSpan < 10f || curSpan < 10f) {
                            prevPinchIds = curIds
                            prevPinchSpan = curSpan
                        } else {
                            if (!gestureStarted) {
                                gestureStarted = true
                                onGestureStart()
                            }
                            val zoom = (curSpan / oldSpan).coerceIn(0.6f, 1.65f)
                            if (abs(zoom - 1f) > 0.0002f) {
                                onTwoFingerZoom(zoom)
                            }
                            prevPinchSpan = curSpan
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } else {
                        prevPinchIds = emptySet()
                        prevPinchSpan = null
                    }
                    continue
                }

                prevPinchIds = emptySet()
                prevPinchSpan = null

                // If Viewport Initial pass consumed multi-touch events while 2nd finger lifted,
                // wait seamlessly until unconsumed before resuming 1-finger move.
                if (event.changes.any { it.isConsumed && it.pressed }) {
                    lockedAxis = DragAxis.NONE
                    overSlopScreenX = 0f
                    overSlopScreenY = 0f
                    switchAccumPerpPx = 0f
                    pastTransformSlop = false
                    wasMultiTouch = true
                    continue
                }

                val remaining = event.changes.firstOrNull { it.id == activeId && it.pressed }
                    ?: pressedChanges.first()

                if (wasMultiTouch) {
                    wasMultiTouch = false
                    activeId = remaining.id
                    lockedAxis = DragAxis.NONE
                    overSlopScreenX = 0f
                    overSlopScreenY = 0f
                    switchAccumPerpPx = 0f
                    pastTransformSlop = false
                    continue
                }

                val localDelta = remaining.position - remaining.previousPosition
                if (localDelta == Offset.Zero) continue
                val screenDelta = screenDeltaConverter(localDelta)

                if (!pastTransformSlop) {
                    overSlopScreenX += screenDelta.x
                    overSlopScreenY += screenDelta.y
                    if (hypot(overSlopScreenX, overSlopScreenY) >= initialSlopScreenPx) {
                        pastTransformSlop = true
                        exceededTapSlop = true
                        touchState?.suppressTapUntilAllUp = true
                        touchState?.lastTapLayerId = null
                        if (!gestureStarted) {
                            gestureStarted = true
                            onGestureStart()
                        }
                        if (abs(overSlopScreenX) >= abs(overSlopScreenY)) {
                            lockedAxis = DragAxis.HORIZONTAL
                            onAxisMove(overSlopScreenX, 0f)
                        } else {
                            lockedAxis = DragAxis.VERTICAL
                            onAxisMove(0f, overSlopScreenY)
                        }
                        switchAccumPerpPx = 0f
                        remaining.consume()
                    }
                } else {
                    remaining.consume()
                    when (lockedAxis) {
                        DragAxis.HORIZONTAL -> {
                            if (abs(screenDelta.y) > abs(screenDelta.x) * 1.15f && abs(screenDelta.y) > 0.35f) {
                                switchAccumPerpPx += screenDelta.y
                                if (abs(switchAccumPerpPx) >= axisSwitchThresholdPx) {
                                    lockedAxis = DragAxis.VERTICAL
                                    onAxisMove(0f, switchAccumPerpPx)
                                    switchAccumPerpPx = 0f
                                }
                            } else {
                                if (abs(screenDelta.x) > abs(screenDelta.y) * 1.15f) {
                                    switchAccumPerpPx = 0f
                                }
                                if (screenDelta.x != 0f) {
                                    onAxisMove(screenDelta.x, 0f)
                                }
                            }
                        }
                        DragAxis.VERTICAL -> {
                            if (abs(screenDelta.x) > abs(screenDelta.y) * 1.15f && abs(screenDelta.x) > 0.35f) {
                                switchAccumPerpPx += screenDelta.x
                                if (abs(switchAccumPerpPx) >= axisSwitchThresholdPx) {
                                    lockedAxis = DragAxis.HORIZONTAL
                                    onAxisMove(switchAccumPerpPx, 0f)
                                    switchAccumPerpPx = 0f
                                }
                            } else {
                                if (abs(screenDelta.y) > abs(screenDelta.x) * 1.15f) {
                                    switchAccumPerpPx = 0f
                                }
                                if (screenDelta.y != 0f) {
                                    onAxisMove(0f, screenDelta.y)
                                }
                            }
                        }
                        DragAxis.NONE -> Unit
                    }
                }
            }

            val suppressTap = touchState?.suppressTapUntilAllUp == true
            val isOtherLayerOwningSession = touchState?.activeTouchTargetId != null &&
                touchState.activeTouchTargetId != interactiveTargetId
            val isValidCompletedTap = !gestureStarted &&
                !pastTransformSlop &&
                !wasMultiTouch &&
                maxPointersObserved == 1 &&
                !exceededTapSlop &&
                !anyConsumedBeforeRelease &&
                !suppressTap &&
                !isOtherLayerOwningSession

            if (isValidCompletedTap) {
                lastEvent?.changes?.forEach { it.consume() }
                val upUptime = lastEvent?.changes?.maxOfOrNull { it.uptimeMillis } ?: android.os.SystemClock.uptimeMillis()
                val isDoubleTap = isTextLayerProvider() &&
                    touchState != null &&
                    touchState.lastTapLayerId == interactiveTargetId &&
                    (upUptime - touchState.lastTapUptimeMillis) in 0L..viewConfiguration.doubleTapTimeoutMillis
                if (isDoubleTap) {
                    touchState?.lastTapLayerId = null
                    onDoubleTapCompleted()
                } else {
                    touchState?.lastTapLayerId = interactiveTargetId
                    touchState?.lastTapUptimeMillis = upUptime
                    onTapCompleted()
                }
            }
        } finally {
            if (gestureStarted) onGestureEnd()
        }
    }
}

/**
 * Scale-aware drag gesture detector:
 * Divides Compose's viewConfiguration.touchSlop by effective zoom scale so handles & zoomed layers
 * respond immediately to 1-2px screen movements even at 50x-100x magnification.
 */
private suspend fun PointerInputScope.detectScaleAwareDragGestures(
    effectiveScaleProvider: () -> Float,
    requireUnconsumed: Boolean = false,
    onDragStart: () -> Unit = {},
    onDragEnd: () -> Unit = {},
    onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = requireUnconsumed)
        var overSlop = Offset.Zero
        var pastTouchSlop = false
        val activeId = down.id
        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == activeId } ?: event.changes.firstOrNull()
                if (change == null || !change.pressed) break
                val delta = change.position - change.previousPosition
                if (!pastTouchSlop) {
                    overSlop += delta
                    val scale = effectiveScaleProvider().coerceAtLeast(1f)
                    val slop = (viewConfiguration.touchSlop / scale).coerceIn(0.25f, viewConfiguration.touchSlop)
                    if (overSlop.getDistance() >= slop) {
                        pastTouchSlop = true
                        onDragStart()
                        change.consume()
                        onDrag(change, overSlop)
                    }
                } else if (delta != Offset.Zero) {
                    change.consume()
                    onDrag(change, delta)
                }
            }
        } finally {
            if (pastTouchSlop) onDragEnd()
        }
    }
}

/**
 * Scale-aware transform gesture detector (pan, pinch-zoom, 2-finger rotate) for Fill Media editing:
 * Compensates touchSlop by effective visual scale so layers zoomed up to 100x never stall on touchSlop.
 */
private suspend fun PointerInputScope.detectScaleAwareTransformGestures(
    effectiveScaleProvider: () -> Float,
    onGestureStart: () -> Unit = {},
    onGestureEnd: () -> Unit = {},
    onGesture: (centroid: Offset, pan: Offset, zoom: Float, rotation: Float) -> Unit
) {
    awaitEachGesture {
        var rotation = 0f
        var zoom = 1f
        var pan = Offset.Zero
        var pastTouchSlop = false
        var prevIds = emptySet<PointerId>()
        awaitFirstDown(requireUnconsumed = false)
        try {
            do {
                val event = awaitPointerEvent()
                val canceled = event.changes.any { it.isConsumed }
                if (!canceled) {
                    val pressedChanges = event.changes.filter { it.pressed }
                    val curIds = pressedChanges.mapTo(HashSet()) { it.id }
                    if (prevIds.isNotEmpty() && curIds.isNotEmpty() && prevIds != curIds) {
                        prevIds = curIds
                        event.changes.forEach {
                            if (it.positionChanged()) it.consume()
                        }
                        continue
                    }
                    if (curIds.isNotEmpty()) {
                        prevIds = curIds
                    }
                    val zoomChange = event.calculateZoom()
                    val rotationChange = event.calculateRotation()
                    val panChange = event.calculatePan()

                    if (!pastTouchSlop) {
                        zoom *= zoomChange
                        rotation += rotationChange
                        pan += panChange

                        val centroidSize = event.calculateCentroid(useCurrent = false).let { c ->
                            if (c == Offset.Unspecified) 0f
                            else pressedChanges.maxOfOrNull { (it.position - c).getDistance() } ?: 0f
                        }
                        val zoomMotion = abs(1 - zoom) * centroidSize
                        val rotationMotion = abs(rotation * PI.toFloat() * centroidSize / 180f)
                        val panMotion = pan.getDistance()
                        val scale = effectiveScaleProvider().coerceAtLeast(1f)
                        val touchSlop = (viewConfiguration.touchSlop / scale)
                            .coerceIn(0.25f, viewConfiguration.touchSlop * 0.55f)

                        if (zoomMotion > touchSlop || rotationMotion > touchSlop || panMotion > touchSlop) {
                            pastTouchSlop = true
                            onGestureStart()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (rotation != 0f || zoom != 1f || pan != Offset.Zero) {
                                onGesture(centroid, pan, zoom, rotation)
                            }
                            event.changes.forEach {
                                if (it.positionChanged()) it.consume()
                            }
                        }
                    } else {
                        val centroid = event.calculateCentroid(useCurrent = true)
                        if (rotationChange != 0f || zoomChange != 1f || panChange != Offset.Zero) {
                            onGesture(centroid, panChange, zoomChange, rotationChange)
                        }
                        event.changes.forEach {
                            if (it.positionChanged()) it.consume()
                        }
                    }
                }
            } while (!canceled && event.changes.any { it.pressed })
        } finally {
            if (pastTouchSlop) onGestureEnd()
        }
    }
}

private fun hasActiveTextureRecursive(layer: EditorLayer): Boolean {
    return layer.fillStyle.hasActiveTexture() ||
        (layer is GroupLayer && layer.children.any { hasActiveTextureRecursive(it) })
}

