package com.example.export

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import com.example.data.LayerEffectsHelper
import com.example.data.LayerTransformMatrix
import com.example.fonts.FontRenderEngine
import com.example.model.EditorLayer
import com.example.model.GroupLayer
import com.example.model.ImageCropShape
import com.example.model.ImageLayer
import com.example.model.LayerAccentMode
import com.example.model.LayerBlendMode
import com.example.model.LayerEffectStyle
import com.example.model.ProjectDocument
import com.example.model.TextLayer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class WorldRect(
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float
) {
    val width: Float get() = (maxX - minX).coerceAtLeast(0f)
    val height: Float get() = (maxY - minY).coerceAtLeast(0f)
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val isValid: Boolean get() = maxX > minX && maxY > minY

    fun union(other: WorldRect): WorldRect {
        if (!other.isValid) return this
        if (!isValid) return other
        return WorldRect(
            minX = min(minX, other.minX),
            minY = min(minY, other.minY),
            maxX = max(maxX, other.maxX),
            maxY = max(maxY, other.maxY)
        )
    }

    fun expand(pad: Float): WorldRect = if (!isValid || pad <= 0f) this else WorldRect(
        minX = minX - pad,
        minY = minY - pad,
        maxX = maxX + pad,
        maxY = maxY + pad
    )

    fun expand(padL: Float, padT: Float, padR: Float, padB: Float): WorldRect = if (!isValid) this else WorldRect(
        minX = minX - padL.coerceAtLeast(0f),
        minY = minY - padT.coerceAtLeast(0f),
        maxX = maxX + padR.coerceAtLeast(0f),
        maxY = maxY + padB.coerceAtLeast(0f)
    )

    fun intersects(other: WorldRect): Boolean {
        if (!isValid || !other.isValid) return false
        return minX < other.maxX && maxX > other.minX && minY < other.maxY && maxY > other.minY
    }

    companion object {
        val EMPTY = WorldRect(0f, 0f, 0f, 0f)
    }
}

data class WorldReferenceSpace(
    val worldW: Float,
    val worldH: Float,
    val baseUnit: Float,
    val resolutionFactor: Float
) {
    companion object {
        fun fromAspectRatio(viewportAspectRatio: Float): WorldReferenceSpace {
            val vpRatio = viewportAspectRatio.coerceIn(0.2f, 5f)
            val worldW = if (vpRatio >= 1f) 360f * vpRatio else 360f
            val worldH = if (vpRatio >= 1f) 360f else 360f / vpRatio
            return WorldReferenceSpace(
                worldW = worldW,
                worldH = worldH,
                baseUnit = min(worldW, worldH),
                resolutionFactor = worldW / 360f
            )
        }
    }
}

data class TopLevelLayerBounds(
    val layer: EditorLayer,
    val worldBounds: WorldRect
)

data class CombinedBoundsResult(
    val worldSpace: WorldReferenceSpace,
    val combinedBounds: WorldRect,
    val topLevelBounds: List<TopLevelLayerBounds>
)

/**
 * Computes the exact canvas-independent union bounding box across all visible objects
 * in a [ProjectDocument] by transforming each object's selection area & visual effect bounds
 * through its full affine, crop, 3D, corner-pin, puppet-mesh, and group hierarchy.
 *
 * Workspace margins and canvas borders are never used to clamp or pad output coordinates.
 */
object CombinedBoundsCalculator {

    data class EffectPadding(
        val left: Float = 0f,
        val top: Float = 0f,
        val right: Float = 0f,
        val bottom: Float = 0f
    ) {
        val hasPadding: Boolean get() = left > 0f || top > 0f || right > 0f || bottom > 0f
    }

    fun calculate(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        viewportAspectRatio: Float,
        imageSizeProvider: (ImageLayer) -> Pair<Int, Int>,
        opaqueScanProvider: (ImageLayer) -> RectF? = { null }
    ): CombinedBoundsResult {
        val world = WorldReferenceSpace.fromAspectRatio(viewportAspectRatio)
        val entries = mutableListOf<TopLevelLayerBounds>()
        var combined = WorldRect.EMPTY

        for (layer in document.layers) {
            if (!layer.visible) continue
            val layerBounds = computeLayerWorldBounds(
                layer = layer,
                document = document,
                fontRenderEngine = fontRenderEngine,
                world = world,
                parentMatrix = Matrix(),
                isNestedInGroup = false,
                parentScale = 1f,
                imageSizeProvider = imageSizeProvider,
                opaqueScanProvider = opaqueScanProvider
            )
            if (layerBounds.isValid) {
                entries.add(TopLevelLayerBounds(layer, layerBounds))
                combined = combined.union(layerBounds)
            }
        }

        return CombinedBoundsResult(
            worldSpace = world,
            combinedBounds = combined,
            topLevelBounds = entries
        )
    }

    fun computeLayerWorldBounds(
        layer: EditorLayer,
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        world: WorldReferenceSpace,
        parentMatrix: Matrix,
        isNestedInGroup: Boolean,
        parentScale: Float,
        imageSizeProvider: (ImageLayer) -> Pair<Int, Int>,
        opaqueScanProvider: (ImageLayer) -> RectF?
    ): WorldRect {
        if (!layer.visible) return WorldRect.EMPTY

        val layerMatrix = Matrix(parentMatrix)
        val cx = if (isNestedInGroup) world.worldW * layer.offsetXNorm else world.worldW * (0.5f + layer.offsetXNorm)
        val cy = if (isNestedInGroup) world.worldH * layer.offsetYNorm else world.worldH * (0.5f + layer.offsetYNorm)
        layerMatrix.preTranslate(cx, cy)
        layerMatrix.preRotate(layer.rotationDeg)
        layerMatrix.preScale(
            layer.scale * layer.stretchX * if (layer.flipHorizontal) -1f else 1f,
            layer.scale * layer.stretchY * if (layer.flipVertical) -1f else 1f
        )

        val cumulativeScale = (layer.scale * parentScale).coerceAtLeast(0.05f)

        return when (layer) {
            is GroupLayer -> {
                if (!hasVisibleLeafDescendant(layer)) return WorldRect.EMPTY
                val requiresOffscreen = !layer.transform3D.isIdentity() ||
                    !layer.effectiveLiveCrop.isFull() ||
                    layer.blendMode != LayerBlendMode.NORMAL ||
                    layer.fillStyle.hasFill() ||
                    layer.effectStyle.hasEffects()

                if (!requiresOffscreen) {
                    var groupUnion = WorldRect.EMPTY
                    for (child in layer.children) {
                        val cb = computeLayerWorldBounds(
                            layer = child,
                            document = document,
                            fontRenderEngine = fontRenderEngine,
                            world = world,
                            parentMatrix = layerMatrix,
                            isNestedInGroup = true,
                            parentScale = cumulativeScale,
                            imageSizeProvider = imageSizeProvider,
                            opaqueScanProvider = opaqueScanProvider
                        )
                        groupUnion = groupUnion.union(cb)
                    }
                    groupUnion
                } else {
                    // Compute children bounds in group-local coordinates (centered at 0,0)
                    var localChildren = WorldRect.EMPTY
                    val identityM = Matrix()
                    for (child in layer.children) {
                        val cb = computeLayerWorldBounds(
                            layer = child,
                            document = document,
                            fontRenderEngine = fontRenderEngine,
                            world = world,
                            parentMatrix = identityM,
                            isNestedInGroup = true,
                            parentScale = cumulativeScale,
                            imageSizeProvider = imageSizeProvider,
                            opaqueScanProvider = opaqueScanProvider
                        )
                        localChildren = localChildren.union(cb)
                    }
                    val minFallbackHalf = (world.baseUnit * 0.12f).coerceAtLeast(12f)
                    val boxW = if (localChildren.isValid) {
                        (max(kotlin.math.abs(localChildren.minX), max(kotlin.math.abs(localChildren.maxX), minFallbackHalf)) * 2f).coerceAtLeast(24f)
                    } else {
                        (world.baseUnit * 0.64f).coerceAtLeast(24f)
                    }
                    val boxH = if (localChildren.isValid) {
                        (max(kotlin.math.abs(localChildren.minY), max(kotlin.math.abs(localChildren.maxY), minFallbackHalf)) * 2f).coerceAtLeast(24f)
                    } else {
                        (world.baseUnit * 0.64f).coerceAtLeast(24f)
                    }
                    val nomRect = WorldRect(-boxW * 0.5f, -boxH * 0.5f, boxW * 0.5f, boxH * 0.5f)
                    val activeLocal = if (localChildren.isValid) {
                        if (layer.effectiveLiveCrop.isFull()) {
                            localChildren
                        } else {
                            val lc = layer.effectiveLiveCrop.normalized()
                            val cropLocal = WorldRect(
                                minX = (lc.left - 0.5f) * boxW,
                                minY = (lc.top - 0.5f) * boxH,
                                maxX = (lc.right - 0.5f) * boxW,
                                maxY = (lc.bottom - 0.5f) * boxH
                            )
                            val il = max(localChildren.minX, cropLocal.minX)
                            val it = max(localChildren.minY, cropLocal.minY)
                            val ir = min(localChildren.maxX, cropLocal.maxX)
                            val ib = min(localChildren.maxY, cropLocal.maxY)
                            if (ir > il + 1f && ib > it + 1f) WorldRect(il, it, ir, ib) else cropLocal
                        }
                    } else {
                        nomRect
                    }
                    val bleed = computeRasterEffectPadding(layer.effectStyle, world.resolutionFactor)
                    val paddedLocal = if (layer.effectiveLiveCrop.isFull()) {
                        activeLocal.expand(bleed.left, bleed.top, bleed.right, bleed.bottom)
                    } else {
                        activeLocal
                    }

                    mapLocalRectThroughWarpAndMatrix(
                        localCenterRect = paddedLocal,
                        boxW = boxW,
                        boxH = boxH,
                        transform3D = layer.transform3D,
                        liveCrop = layer.effectiveLiveCrop,
                        worldMatrix = layerMatrix
                    )
                }
            }

            is ImageLayer -> {
                val (rawW, rawH) = imageSizeProvider(layer)
                if (rawW <= 0 || rawH <= 0) return WorldRect.EMPTY
                val cropNorm = layer.crop.normalized()
                val srcW = ((cropNorm.right - cropNorm.left) * rawW).roundToInt().coerceAtLeast(1)
                val srcH = ((cropNorm.bottom - cropNorm.top) * rawH).roundToInt().coerceAtLeast(1)
                val imgRatio = srcW.toFloat() / srcH.toFloat()
                val drawW = if (imgRatio >= 1f) world.baseUnit * 0.85f else world.baseUnit * 0.85f * imgRatio
                val drawH = if (imgRatio >= 1f) world.baseUnit * 0.85f / imgRatio else world.baseUnit * 0.85f

                val rawTightNorm = opaqueScanProvider(layer) ?: RectF(0f, 0f, 1f, 1f)
                val tightNorm = if (rawTightNorm.left > 0.001f || rawTightNorm.top > 0.001f || rawTightNorm.right < 0.999f || rawTightNorm.bottom < 0.999f) {
                    RectF(
                        (rawTightNorm.left - 0.008f).coerceAtLeast(0f),
                        (rawTightNorm.top - 0.008f).coerceAtLeast(0f),
                        (rawTightNorm.right + 0.008f).coerceAtMost(1f),
                        (rawTightNorm.bottom + 0.008f).coerceAtMost(1f)
                    )
                } else rawTightNorm
                val effNorm = intersectContentWithLiveCrop(tightNorm, layer.effectiveLiveCrop)
                val localCenterRect = WorldRect(
                    minX = (effNorm.left - 0.5f) * drawW,
                    minY = (effNorm.top - 0.5f) * drawH,
                    maxX = (effNorm.right - 0.5f) * drawW,
                    maxY = (effNorm.bottom - 0.5f) * drawH
                )
                val bleed = computeRasterEffectPadding(layer.effectStyle, world.resolutionFactor)
                val withEffects = if (layer.effectiveLiveCrop.isFull()) {
                    localCenterRect.expand(bleed.left, bleed.top, bleed.right, bleed.bottom)
                } else {
                    localCenterRect
                }

                mapLocalRectThroughWarpAndMatrix(
                    localCenterRect = withEffects,
                    boxW = drawW,
                    boxH = drawH,
                    transform3D = layer.transform3D,
                    liveCrop = layer.effectiveLiveCrop,
                    worldMatrix = layerMatrix
                )
            }

            is TextLayer -> {
                if (layer.text.isEmpty()) return WorldRect.EMPTY
                val effPx = layer.fontSizeSp * world.resolutionFactor
                val maxBoxW = (world.worldW * 0.92f).coerceAtLeast(64f)
                val exactWrapWpx = layer.wrapWidthNorm?.let { (it * world.worldW).coerceIn(24f, maxBoxW) }
                val measured = fontRenderEngine.measureTextLayerBounds(
                    layer = layer,
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = document.emojiSourceMode,
                    appEmojiFontId = document.appEmojiFontId,
                    exactWrapWidthPx = exactWrapWpx
                )
                val boxW = measured.widthPx.coerceAtLeast(24f)
                val boxH = measured.heightPx.coerceAtLeast(24f)

                val effNorm = intersectContentWithLiveCrop(RectF(0f, 0f, 1f, 1f), layer.effectiveLiveCrop)
                val baseLocal = WorldRect(
                    minX = (effNorm.left - 0.5f) * boxW,
                    minY = (effNorm.top - 0.5f) * boxH,
                    maxX = (effNorm.right - 0.5f) * boxW,
                    maxY = (effNorm.bottom - 0.5f) * boxH
                )
                val isCroppedText = !layer.effectiveLiveCrop.isFull()
                val textBleed = computeTextExtraEffectPadding(layer, effPx, isCropped = isCroppedText)
                val withEffects = baseLocal.expand(textBleed.left, textBleed.top, textBleed.right, textBleed.bottom)

                mapLocalRectThroughWarpAndMatrix(
                    localCenterRect = withEffects,
                    boxW = boxW,
                    boxH = boxH,
                    transform3D = layer.transform3D,
                    liveCrop = layer.effectiveLiveCrop,
                    worldMatrix = layerMatrix
                )
            }
        }
    }

    private fun hasVisibleLeafDescendant(layer: EditorLayer): Boolean {
        if (!layer.visible) return false
        return when (layer) {
            is GroupLayer -> layer.children.any { hasVisibleLeafDescendant(it) }
            is TextLayer -> layer.text.isNotEmpty()
            is ImageLayer -> true
        }
    }

    private fun intersectContentWithLiveCrop(
        contentNorm: RectF,
        liveCrop: com.example.model.ImageCropRect
    ): RectF {
        if (liveCrop.isFull()) return contentNorm
        val lc = liveCrop.normalized()
        val l = max(contentNorm.left, lc.left)
        val t = max(contentNorm.top, lc.top)
        val r = min(contentNorm.right, lc.right)
        val b = min(contentNorm.bottom, lc.bottom)
        return if (r > l + 0.01f && b > t + 0.01f) {
            RectF(l, t, r, b)
        } else {
            RectF(lc.left, lc.top, lc.right, lc.bottom)
        }
    }

    private fun computeRasterEffectPadding(
        effectStyle: LayerEffectStyle,
        effectScale: Float
    ): EffectPadding {
        if (!effectStyle.hasEffects()) return EffectPadding()
        val s = effectScale.coerceAtLeast(0.5f)
        val strokePad = if (effectStyle.strokeWidth > 0.05f) (effectStyle.strokeWidth * s * 1.35f) else 0f
        val glowPad = if (effectStyle.glowEnabled && android.graphics.Color.alpha(effectStyle.glowColorArgb.toInt()) > 0) {
            val spreadRatio = effectStyle.glowSpread.coerceIn(0f, 100f) / 100f
            val sizeBase = effectStyle.glowSize.coerceIn(0f, 100f) * 0.72f * s
            val spread = spreadRatio * (max(sizeBase, 12f * s) * 0.65f + 10f * s)
            val blur = (sizeBase * (1f - spreadRatio * 0.25f) + 4f * s).coerceIn(1.5f, 110f)
            spread + blur * 1.45f + 6f
        } else 0f

        val accent = effectStyle.accent
        var l = max(strokePad, glowPad)
        var t = l
        var r = l
        var b = l

        for (effectMode in accent.effectiveEnabledEffects()) {
            when (effectMode) {
                LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> {
                    val p = accent.outlineWidth * s * 1.45f + 4f
                    l = max(l, p); t = max(t, p); r = max(r, p); b = max(b, p)
                }
                LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> {
                    val p = accent.bgPadding.coerceAtLeast(0f) * s + 6f
                    l = max(l, p); t = max(t, p); r = max(r, p); b = max(b, p)
                }
                LayerAccentMode.THREE_D -> {
                    val depth = accent.threeDDepth.coerceAtLeast(0f) * s
                    val blur = accent.threeDBlur.coerceAtLeast(0f) * s * 1.45f
                    val rad = Math.toRadians(accent.threeDAngleDeg.toDouble())
                    val dx = cos(rad).toFloat() * depth
                    val dy = sin(rad).toFloat() * depth
                    l = max(l, (-dx).coerceAtLeast(0f) + blur + 4f)
                    r = max(r, dx.coerceAtLeast(0f) + blur + 4f)
                    t = max(t, (-dy).coerceAtLeast(0f) + blur + 4f)
                    b = max(b, dy.coerceAtLeast(0f) + blur + 4f)
                }
                LayerAccentMode.SHADOW -> {
                    val p = (accent.shadowThickness.coerceIn(0f, 40f) + accent.shadowDistance.coerceIn(0f, 60f) * 1.15f + 8f) * s
                    l = max(l, p); t = max(t, p); r = max(r, p); b = max(b, p)
                }
                LayerAccentMode.NONE -> Unit
            }
        }
        return EffectPadding(l, t, r, b)
    }

    private fun computeTextExtraEffectPadding(
        layer: TextLayer,
        effectiveFontSizePx: Float,
        isCropped: Boolean = false
    ): EffectPadding {
        val scaleRatio = (effectiveFontSizePx / 36f).coerceAtLeast(0.25f)
        // Outer glow on TextLayer is drawn around glyphs in FontRenderEngine without inflating measureTextLayerBounds
        val glowExtra = if (layer.glowEnabled && android.graphics.Color.alpha(layer.glowColorArgb.toInt()) > 0) {
            val spreadRatio = layer.glowSpread.coerceIn(0f, 100f) / 100f
            val spreadW = spreadRatio * 22f * scaleRatio * 0.5f
            val blurRad = (layer.glowSize.coerceIn(0f, 100f) * 0.55f * scaleRatio + 2f * scaleRatio).coerceIn(1.5f, 110f)
            spreadW + blurRad * 1.35f + 2f
        } else 0f

        val croppedStrokeExtra = if (isCropped && layer.strokeWidth > 0.05f) {
            layer.strokeWidth * 0.5f * scaleRatio + 4f
        } else 0f
        val croppedPillExtra = if (isCropped && layer.bgPillEnabled) {
            effectiveFontSizePx * 0.30f + 4f
        } else 0f

        var l = maxOf(glowExtra, croppedStrokeExtra, croppedPillExtra)
        var t = l
        var r = l
        var b = l

        val accent = layer.accent
        for (effectMode in accent.effectiveEnabledEffects()) {
            when (effectMode) {
                LayerAccentMode.THREE_D -> {
                    val depth = accent.threeDDepth.coerceIn(0f, 160f) * scaleRatio
                    val blur = accent.threeDBlur.coerceIn(0f, 45f) * scaleRatio * 1.45f
                    val rim = accent.threeDRimWidth.coerceIn(0f, 14f) * scaleRatio
                    val rad = Math.toRadians(accent.threeDAngleDeg.toDouble())
                    val dx = cos(rad).toFloat() * depth
                    val dy = sin(rad).toFloat() * depth
                    l = max(l, (-dx).coerceAtLeast(0f) + if (isCropped) blur + rim + 4f else 0f)
                    r = max(r, dx.coerceAtLeast(0f) + if (isCropped) blur + rim + 4f else 0f)
                    t = max(t, (-dy).coerceAtLeast(0f) + if (isCropped) blur + rim + 4f else 0f)
                    b = max(b, dy.coerceAtLeast(0f) + if (isCropped) blur + rim + 4f else 0f)
                }
                LayerAccentMode.SHADOW -> {
                    val blurMargin = if (isCropped) {
                        (accent.shadowThickness.coerceIn(0f, 40f) + accent.shadowDistance.coerceIn(0f, 60f) * 1.15f + 8f) * scaleRatio
                    } else {
                        (accent.shadowDistance.coerceIn(0f, 60f) * 0.35f + 4f) * scaleRatio
                    }
                    l = max(l, blurMargin); r = max(r, blurMargin)
                    t = max(t, blurMargin); b = max(b, blurMargin)
                }
                LayerAccentMode.OUTLINE, LayerAccentMode.REVERSE_OUTLINE -> {
                    val strokeMargin = if (isCropped) {
                        (accent.outlineWidth.coerceAtLeast(0f) * 1.45f + 4f) * scaleRatio
                    } else {
                        3f * scaleRatio
                    }
                    l = max(l, strokeMargin); r = max(r, strokeMargin)
                    t = max(t, strokeMargin); b = max(b, strokeMargin)
                }
                LayerAccentMode.BACKGROUND, LayerAccentMode.REVERSE_BACKGROUND -> {
                    if (isCropped) {
                        val bgMargin = accent.bgPadding.coerceAtLeast(0f) * scaleRatio + 8f + croppedPillExtra
                        l = max(l, bgMargin); r = max(r, bgMargin)
                        t = max(t, bgMargin); b = max(b, bgMargin)
                    }
                }
                else -> Unit
            }
        }
        return EffectPadding(l, t, r, b)
    }

    /**
     * Computes natural object-driven pixels-per-world-unit density for [cropWorldRect]:
     * - Photos contribute their native 1:1 cropped source pixel density (never blurred or artificially inflated).
     * - Text/Vector layers contribute crisp vector density (~7 px/world-unit, scaling up for fine text).
     */
    fun computeObjectNativePixelDensity(
        document: ProjectDocument,
        boundsResult: CombinedBoundsResult,
        cropWorldRect: WorldRect,
        imageSizeProvider: (ImageLayer) -> Pair<Int, Int>
    ): Float {
        var maxPhotoDensity = 0f
        var maxTextDensity = 0f

        fun visitLayer(layer: EditorLayer, parentScale: Float) {
            if (!layer.visible) return
            val cumulativeScale = (layer.scale * parentScale).coerceAtLeast(0.05f)
            when (layer) {
                is GroupLayer -> {
                    for (child in layer.children) {
                        visitLayer(child, cumulativeScale)
                    }
                }
                is ImageLayer -> {
                    val (rawW, rawH) = imageSizeProvider(layer)
                    if (rawW > 0 && rawH > 0) {
                        val cropNorm = layer.crop.normalized()
                        val srcCropW = ((cropNorm.right - cropNorm.left) * rawW).coerceAtLeast(1f)
                        val srcCropH = ((cropNorm.bottom - cropNorm.top) * rawH).coerceAtLeast(1f)
                        val imgRatio = srcCropW / srcCropH
                        val baseU = boundsResult.worldSpace.baseUnit
                        val drawW = if (imgRatio >= 1f) baseU * 0.85f else baseU * 0.85f * imgRatio
                        val drawH = if (imgRatio >= 1f) baseU * 0.85f / imgRatio else baseU * 0.85f
                        val worldDrawW = (drawW * cumulativeScale * layer.stretchX).coerceAtLeast(1f)
                        val worldDrawH = (drawH * cumulativeScale * layer.stretchY).coerceAtLeast(1f)
                        val d = max(srcCropW / worldDrawW, srcCropH / worldDrawH)
                        maxPhotoDensity = max(maxPhotoDensity, d)
                    }
                }
                is TextLayer -> {
                    if (layer.text.isNotBlank()) {
                        val effWorldPt = (layer.fontSizeSp * boundsResult.worldSpace.resolutionFactor * cumulativeScale).coerceAtLeast(1f)
                        val cropMaxWorld = max(cropWorldRect.width, cropWorldRect.height).coerceAtLeast(0.25f)
                        val crispVectorDensity = 2048f / cropMaxWorld
                        val textD = max(7.0f, max(112f / effWorldPt, crispVectorDensity)).coerceAtMost(2048f)
                        maxTextDensity = max(maxTextDensity, textD)
                    }
                }
            }
        }

        val intersectingTopLevels = boundsResult.topLevelBounds.filter { entry ->
            entry.worldBounds.intersects(cropWorldRect)
        }
        if (intersectingTopLevels.isNotEmpty()) {
            for (entry in intersectingTopLevels) {
                visitLayer(entry.layer, 1f)
            }
        } else {
            for (layer in document.layers) {
                visitLayer(layer, 1f)
            }
        }

        val chosen = when {
            maxPhotoDensity > 0.1f && maxTextDensity > 0.1f -> max(maxPhotoDensity, maxTextDensity)
            maxPhotoDensity > 0.1f -> maxPhotoDensity
            maxTextDensity > 0.1f -> maxTextDensity
            else -> 4.0f
        }
        return chosen.coerceIn(1.5f, 2048f)
    }

    fun computeObjectNativeDimensions(
        cropWorldRect: WorldRect,
        pixelsPerWorldUnit: Float,
        maxLongEdge: Int = 5120
    ): Pair<Int, Int> {
        val safeW = cropWorldRect.width.coerceAtLeast(1f)
        val safeH = cropWorldRect.height.coerceAtLeast(1f)
        val rawPxW = safeW * pixelsPerWorldUnit
        val rawPxH = safeH * pixelsPerWorldUnit
        val rawMax = max(rawPxW, rawPxH)
        val clampScale = if (rawMax > maxLongEdge.toFloat()) {
            maxLongEdge.toFloat() / rawMax
        } else 1f
        val outW = (rawPxW * clampScale).roundToInt().coerceIn(64, maxLongEdge)
        val outH = (rawPxH * clampScale).roundToInt().coerceIn(64, maxLongEdge)
        return outW to outH
    }

    private fun mapLocalRectThroughWarpAndMatrix(
        localCenterRect: WorldRect,
        boxW: Float,
        boxH: Float,
        transform3D: com.example.model.Layer3DTransform,
        liveCrop: com.example.model.ImageCropRect,
        worldMatrix: Matrix
    ): WorldRect {
        val safeW = boxW.coerceAtLeast(1f)
        val safeH = boxH.coerceAtLeast(1f)
        val hasWarp = !transform3D.isIdentity()

        val pts: FloatArray = if (!hasWarp) {
            floatArrayOf(
                localCenterRect.minX, localCenterRect.minY,
                localCenterRect.maxX, localCenterRect.minY,
                localCenterRect.maxX, localCenterRect.maxY,
                localCenterRect.minX, localCenterRect.maxY
            )
        } else {
            // Map rect expressed in [0..boxW] x [0..boxH] through 3D, then shift back by (-boxW/2, -boxH/2)
            val quad = LayerTransformMatrix.mapQuadForRect(
                left = localCenterRect.minX + safeW * 0.5f,
                top = localCenterRect.minY + safeH * 0.5f,
                right = localCenterRect.maxX + safeW * 0.5f,
                bottom = localCenterRect.maxY + safeH * 0.5f,
                boxW = safeW,
                boxH = safeH,
                transform3D = transform3D
            )
            for (i in 0 until 4) {
                quad[i * 2] -= safeW * 0.5f
                quad[i * 2 + 1] -= safeH * 0.5f
            }
            quad
        }

        worldMatrix.mapPoints(pts)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in pts.indices step 2) {
            val x = pts[i]
            val y = pts[i + 1]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        return if (minX.isFinite() && maxX > minX && minY.isFinite() && maxY > minY) {
            WorldRect(minX, minY, maxX, maxY)
        } else {
            WorldRect.EMPTY
        }
    }
}
