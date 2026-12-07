package com.example.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.compat.NativePixelEngine
import com.example.draw.DrawEngine
import com.example.export.KotlinExportEngine
import com.example.export.WorldRect
import com.example.fonts.FontRenderEngine
import com.example.model.CanvasDimensions
import com.example.model.EditorLayer
import com.example.model.ExportCropMode
import com.example.model.ExportImageFormat
import com.example.model.ExportResolutionPreset
import com.example.model.GroupLayer
import com.example.model.ImageAdjustments
import com.example.model.ImageCropShape
import com.example.model.ImageLayer
import com.example.model.Layer3DTransform
import com.example.model.LayerBlendMode
import com.example.model.ProjectDocument
import com.example.model.TextLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

data class ImportedImageMeta(
    val uriString: String,
    val width: Int,
    val height: Int,
    val displayName: String
)

data class SavedMediaItem(
    val id: String,
    val filePath: String? = null,
    val contentUriString: String? = null,
    val displayName: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val formatLabel: String,
    val modifiedAtMillis: Long
)

data class ExportedMediaResult(
    val file: File,
    val galleryUri: Uri?,
    val width: Int,
    val height: Int
)

class MediaStorageManager(private val context: Context) {

    private val exportEngine = KotlinExportEngine(context)

    suspend fun importImage(
        sourceUri: Uri,
        projectId: String,
        keepLocalCopy: Boolean
    ): ImportedImageMeta = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(sourceUri) ?: "photo_${System.currentTimeMillis()}.png"
        val resolvedUriString = if (keepLocalCopy) {
            copyUriToAppStorage(sourceUri, projectId, displayName)
        } else {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    sourceUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            sourceUri.toString()
        }

        val (width, height) = decodeImageDimensions(resolvedUriString)
        ImportedImageMeta(
            uriString = resolvedUriString,
            width = width.coerceAtLeast(1),
            height = height.coerceAtLeast(1),
            displayName = displayName
        )
    }

    private fun copyUriToAppStorage(uri: Uri, projectId: String, fallbackName: String): String {
        val safeName = fallbackName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dir = File(context.filesDir, "projects_media/$projectId")
        if (!dir.exists()) dir.mkdirs()
        val destFile = File(dir, "${UUID.randomUUID().toString().take(8)}_$safeName")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        return destFile.absolutePath
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        }.getOrNull()
    }

    fun decodeImageDimensions(uriOrPath: String): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        openBitmapStream(uriOrPath, opts)
        return opts.outWidth to opts.outHeight
    }

    suspend fun decodeRgba8888Bitmap(
        uriOrPath: String,
        maxDimension: Int? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openBitmapStream(uriOrPath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        val sampleSize = if (maxDimension != null && maxDimension > 0) {
            var s = 1
            while ((bounds.outWidth / s) > maxDimension * 2 || (bounds.outHeight / s) > maxDimension * 2) {
                s *= 2
            }
            s
        } else 1

        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPremultiplied = true
            inSampleSize = sampleSize
            inMutable = false
        }
        openBitmapStream(uriOrPath, opts)
    }

    private fun openBitmapStream(uriOrPath: String, opts: BitmapFactory.Options): Bitmap? {
        return runCatching {
            if (uriOrPath.startsWith("/")) {
                BitmapFactory.decodeFile(uriOrPath, opts)
            } else {
                context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }
        }.getOrNull()
    }

    /**
     * Renders the complete project into an RGBA8888 Bitmap WITHOUT the checkerboard preview layer.
     */
    suspend fun renderProjectToBitmap(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        targetWidth: Int = document.canvas.exportWidth,
        targetHeight: Int = document.canvas.exportHeight,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap()
    ): Bitmap = withContext(Dispatchers.IO) {
        val output = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val fillMediaCache = mutableMapOf<String, Bitmap?>()

        try {
            for (layer in document.layers) {
                if (!layer.visible) continue
                renderLayerToCanvas(
                    canvas = canvas,
                    layer = layer,
                    document = document,
                    fontRenderEngine = fontRenderEngine,
                    targetWidth = targetWidth,
                    targetHeight = targetHeight,
                    isNestedInGroup = false,
                    parentOpacity = 1f,
                    parentScale = 1f,
                    fillMediaCache = fillMediaCache,
                    inMemoryBitmaps = inMemoryBitmaps
                )
            }
        } finally {
            fillMediaCache.forEach { (uri, bmp) ->
                if (bmp != null && !bmp.isRecycled && inMemoryBitmaps[uri] !== bmp) {
                    bmp.recycle()
                }
            }
            fillMediaCache.clear()
        }

        output
    }

    /**
     * Renders all visible objects using [KotlinExportEngine] in [cropMode] (`Automatic` bounds-crop
     * or `Manual` full-canvas area), preserving exact relative positions while using 2D tiled rendering up to [targetLongEdge].
     */
    suspend fun renderAutoCroppedProjectToBitmap(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        viewportAspectRatio: Float = document.canvas.ratioFloat,
        targetLongEdge: Int = 5120,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap(),
        cropMode: ExportCropMode = ExportCropMode.AUTOMATIC,
        customWorldBounds: WorldRect? = null
    ): Bitmap = exportEngine.renderAutoCroppedToBitmap(
        document = document,
        fontRenderEngine = fontRenderEngine,
        viewportAspectRatio = viewportAspectRatio,
        targetLongEdge = targetLongEdge,
        inMemoryBitmaps = inMemoryBitmaps,
        opaqueWhiteBackground = false,
        cropMode = cropMode,
        customWorldBounds = customWorldBounds
    )

    suspend fun renderExportPreview(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        format: ExportImageFormat,
        cropMode: ExportCropMode = ExportCropMode.AUTOMATIC,
        viewportAspectRatio: Float = document.canvas.ratioFloat,
        targetLongEdge5K: Int = 5120,
        previewMaxEdge: Int = 720,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap()
    ): KotlinExportEngine.ExportPreviewResult = exportEngine.renderExportPreview(
        document = document,
        fontRenderEngine = fontRenderEngine,
        format = format,
        cropMode = cropMode,
        viewportAspectRatio = viewportAspectRatio,
        targetLongEdge5K = targetLongEdge5K,
        previewMaxEdge = previewMaxEdge,
        inMemoryBitmaps = inMemoryBitmaps
    )

    suspend fun prepareExportCropSession(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        viewportAspectRatio: Float = document.canvas.ratioFloat,
        previewMaxEdge: Int = 1440,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap()
    ): KotlinExportEngine.PreparedExportCrop = exportEngine.prepareExportCropSession(
        document = document,
        fontRenderEngine = fontRenderEngine,
        viewportAspectRatio = viewportAspectRatio,
        previewMaxEdge = previewMaxEdge,
        inMemoryBitmaps = inMemoryBitmaps
    )

    private suspend fun getOrLoadFillBitmap(
        uri: String?,
        cache: MutableMap<String, Bitmap?>,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap()
    ): Bitmap? {
        if (uri.isNullOrBlank()) return null
        if (cache.containsKey(uri)) return cache[uri]
        val loaded = decodeRgba8888Bitmap(uri, maxDimension = 1440) ?: inMemoryBitmaps[uri]
        cache[uri] = loaded
        return loaded
    }

    private suspend fun renderLayerToCanvas(
        canvas: Canvas,
        layer: EditorLayer,
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        targetWidth: Int,
        targetHeight: Int,
        isNestedInGroup: Boolean,
        parentOpacity: Float,
        parentScale: Float,
        fillMediaCache: MutableMap<String, Bitmap?>,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap()
    ) {
        if (!layer.visible) return
        val cx = if (isNestedInGroup) targetWidth * layer.offsetXNorm else targetWidth * (0.5f + layer.offsetXNorm)
        val cy = if (isNestedInGroup) targetHeight * layer.offsetYNorm else targetHeight * (0.5f + layer.offsetYNorm)
        val effectiveOpacity = (layer.opacity * parentOpacity).coerceIn(0f, 1f)
        val cumulativeScale = (layer.scale * parentScale).coerceAtLeast(0.05f)
        val layerAlphaInt = (effectiveOpacity * 255f).roundToInt().coerceIn(0, 255)
        val fillMediaBmp = getOrLoadFillBitmap(layer.fillStyle.fillMediaUri, fillMediaCache, inMemoryBitmaps)
        val eraseMaskBmp = getOrLoadFillBitmap(layer.eraseMaskUri, fillMediaCache, inMemoryBitmaps)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(layer.rotationDeg)
        canvas.scale(
            layer.scale * layer.stretchX * if (layer.flipHorizontal) -1f else 1f,
            layer.scale * layer.stretchY * if (layer.flipVertical) -1f else 1f
        )

        when (layer) {
            is GroupLayer -> {
                val requiresOffscreen = !layer.transform3D.isIdentity() ||
                    !layer.effectiveLiveCrop.isFull() ||
                    layer.blendMode != LayerBlendMode.NORMAL ||
                    layer.fillStyle.hasFill() ||
                    layer.effectStyle.hasEffects() ||
                    !layer.eraseMaskUri.isNullOrBlank()

                if (!requiresOffscreen) {
                    for (child in layer.children) {
                        renderLayerToCanvas(
                            canvas = canvas,
                            layer = child,
                            document = document,
                            fontRenderEngine = fontRenderEngine,
                            targetWidth = targetWidth,
                            targetHeight = targetHeight,
                            isNestedInGroup = true,
                            parentOpacity = effectiveOpacity,
                            parentScale = cumulativeScale,
                            fillMediaCache = fillMediaCache,
                            inMemoryBitmaps = inMemoryBitmaps
                        )
                    }
                } else {
                    val isUltraHd = maxOf(targetWidth, targetHeight) >= 4000
                    val boxPx = min(targetWidth, targetHeight) * 0.64f
                    val origPadRatio = 2.2f
                    val maxPrep = if (isUltraHd) 2400f else 1440f
                    val maxPrepInt = if (isUltraHd) 2400 else 1600
                    val prepScale = min(1f, maxPrep / (boxPx * origPadRatio).coerceAtLeast(1f))
                    val prepSize = (boxPx * origPadRatio * prepScale).roundToInt().coerceIn(48, maxPrepInt)
                    val groupBmp = Bitmap.createBitmap(prepSize, prepSize, Bitmap.Config.ARGB_8888)
                    val gc = Canvas(groupBmp)
                    gc.translate(prepSize / 2f, prepSize / 2f)
                    gc.scale(prepScale, prepScale)
                    for (child in layer.children) {
                        renderLayerToCanvas(
                            canvas = gc,
                            layer = child,
                            document = document,
                            fontRenderEngine = fontRenderEngine,
                            targetWidth = targetWidth,
                            targetHeight = targetHeight,
                            isNestedInGroup = true,
                            parentOpacity = 1f,
                            parentScale = cumulativeScale,
                            fillMediaCache = fillMediaCache,
                            inMemoryBitmaps = inMemoryBitmaps
                        )
                    }
                    val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                        sourceBmp = groupBmp,
                        fillStyle = layer.fillStyle,
                        fillMediaBmp = fillMediaBmp,
                        effectStyle = layer.effectStyle,
                        applyOuterStrokeAndShadow = true,
                        effectScale = (targetWidth / 360f).coerceIn(0.8f, if (isUltraHd) 6f else 4f)
                    )
                    if (eff.bitmap !== groupBmp) groupBmp.recycle()
                    val effPadRatioX = origPadRatio * (eff.bitmap.width.toFloat() / prepSize.toFloat())
                    val effPadRatioY = origPadRatio * (eff.bitmap.height.toFloat() / prepSize.toFloat())
                    val finalGroupBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                        sourceBmp = eff.bitmap,
                        eraseMaskBmp = eraseMaskBmp,
                        padRatioX = effPadRatioX,
                        padRatioY = effPadRatioY,
                        recycleSourceOnReplace = true
                    )

                    canvas.save()
                    canvas.translate(-boxPx / 2f, -boxPx / 2f)
                    if (!layer.effectiveLiveCrop.isFull()) {
                        val bounds = LayerTransformMatrix.computeMeshBoundingBox(
                            boxW = boxPx,
                            boxH = boxPx,
                            transform3D = layer.transform3D
                        )
                        LayerEffectsHelper.clipLiveCropRect(canvas, layer.effectiveLiveCrop, bounds)
                    }
                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                        canvas = canvas,
                        bmp = finalGroupBmp,
                        boxW = boxPx,
                        boxH = boxPx,
                        transform3D = layer.transform3D,
                        blendMode = layer.blendMode,
                        alphaInt = layerAlphaInt,
                        padRatioX = effPadRatioX,
                        padRatioY = effPadRatioY
                    )
                    canvas.restore()
                    finalGroupBmp.recycle()
                }
            }
            is ImageLayer -> {
                if (layer.isDrawingLayer && layer.vectorStrokes.isNotEmpty()) {
                    val isUltraHd = maxOf(targetWidth, targetHeight) >= 4000
                    val cropNormInit = layer.crop.normalized()
                    val refW = layer.originalWidth.coerceAtLeast(1)
                    val refH = layer.originalHeight.coerceAtLeast(1)
                    val rawCropW = ((cropNormInit.right - cropNormInit.left) * refW).roundToInt().coerceAtLeast(1)
                    val rawCropH = ((cropNormInit.bottom - cropNormInit.top) * refH).roundToInt().coerceAtLeast(1)
                    val baseUnitPx = min(targetWidth, targetHeight).toFloat()
                    val imgRatio = rawCropW.toFloat() / rawCropH.toFloat()
                    val drawW = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
                    val drawH = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f

                    val vecFilter = if (!layer.adjustments.isIdentity()) {
                        ColorMatrixColorFilter(buildColorMatrix(layer.adjustments))
                    } else null
                    val tintArgb = layer.tintColorArgb
                    val requiresPrepared = !layer.transform3D.isIdentity() ||
                        layer.blendMode != LayerBlendMode.NORMAL ||
                        layer.fillStyle.hasFill() ||
                        layer.effectStyle.hasEffects() ||
                        !layer.eraseMaskUri.isNullOrBlank() ||
                        layer.adjustments.hasHslTargets() ||
                        layer.adjustments.sharpness > 0.01f

                    if (!requiresPrepared) {
                        val dst = android.graphics.RectF(-drawW / 2f, -drawH / 2f, drawW / 2f, drawH / 2f)
                        if (!layer.effectiveLiveCrop.isFull()) {
                            val lc = layer.effectiveLiveCrop.normalized()
                            canvas.clipRect(
                                dst.left + lc.left * dst.width(),
                                dst.top + lc.top * dst.height(),
                                dst.left + lc.right * dst.width(),
                                dst.top + lc.bottom * dst.height()
                            )
                        }
                        DrawEngine.renderVectorStrokesToCanvas(
                            canvas = canvas,
                            strokes = layer.vectorStrokes,
                            dstRect = dst,
                            cropNorm = cropNormInit,
                            cropShape = layer.cropShape,
                            paintColorFilter = vecFilter,
                            layerAlphaInt = layerAlphaInt,
                            tintColorArgb = tintArgb?.toInt(),
                            vignette = layer.adjustments.vignette
                        )
                    } else {
                        val maxPrep = if (isUltraHd) 2560f else 1440f
                        val maxPrepInt = if (isUltraHd) 2560 else 1600
                        val prepScale = min(1f, maxPrep / maxOf(drawW, drawH).coerceAtLeast(1f))
                        val prepW = (drawW * prepScale).roundToInt().coerceIn(24, maxPrepInt)
                        val prepH = (drawH * prepScale).roundToInt().coerceIn(24, maxPrepInt)
                        val prepared = Bitmap.createBitmap(prepW, prepH, Bitmap.Config.ARGB_8888)
                        val prepDst = android.graphics.RectF(0f, 0f, prepW.toFloat(), prepH.toFloat())
                        DrawEngine.renderVectorStrokesToCanvas(
                            canvas = Canvas(prepared),
                            strokes = layer.vectorStrokes,
                            dstRect = prepDst,
                            cropNorm = cropNormInit,
                            cropShape = layer.cropShape,
                            paintColorFilter = vecFilter,
                            layerAlphaInt = 255,
                            tintColorArgb = tintArgb?.toInt(),
                            vignette = layer.adjustments.vignette
                        )
                        val adjusted = if (layer.adjustments.sharpness > 0.01f) {
                            applySharpenBitmap(prepared, layer.adjustments.sharpness).also {
                                if (it !== prepared) prepared.recycle()
                            }
                        } else prepared
                        HslColorProcessor.applyHslAdjustmentsIfNeeded(adjusted, layer.adjustments)
                        val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                            sourceBmp = adjusted,
                            fillStyle = layer.fillStyle,
                            fillMediaBmp = fillMediaBmp,
                            effectStyle = layer.effectStyle,
                            applyOuterStrokeAndShadow = true,
                            effectScale = (targetWidth / 360f).coerceIn(0.8f, if (isUltraHd) 6f else 4f)
                        )
                        if (eff.bitmap !== adjusted) adjusted.recycle()
                        val padRatioX = (eff.bitmap.width.toFloat() / prepW.toFloat()).coerceAtLeast(1f)
                        val padRatioY = (eff.bitmap.height.toFloat() / prepH.toFloat()).coerceAtLeast(1f)
                        val finalImgBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                            sourceBmp = eff.bitmap,
                            eraseMaskBmp = eraseMaskBmp,
                            padRatioX = padRatioX,
                            padRatioY = padRatioY,
                            recycleSourceOnReplace = true
                        )
                        canvas.save()
                        canvas.translate(-drawW / 2f, -drawH / 2f)
                        if (!layer.effectiveLiveCrop.isFull()) {
                            val bounds = LayerTransformMatrix.computeMeshBoundingBox(
                                boxW = drawW,
                                boxH = drawH,
                                transform3D = layer.transform3D
                            )
                            LayerEffectsHelper.clipLiveCropRect(canvas, layer.effectiveLiveCrop, bounds)
                        }
                        LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                            canvas = canvas,
                            bmp = finalImgBmp,
                            boxW = drawW,
                            boxH = drawH,
                            transform3D = layer.transform3D,
                            blendMode = layer.blendMode,
                            alphaInt = layerAlphaInt,
                            padRatioX = padRatioX,
                            padRatioY = padRatioY
                        )
                        canvas.restore()
                        finalImgBmp.recycle()
                    }
                    canvas.restore()
                    return
                }
                val decodedBmp = decodeRgba8888Bitmap(layer.uriString, maxDimension = null)
                val fallbackBmp = inMemoryBitmaps[layer.uriString]?.takeIf { !it.isRecycled }
                val rawBmp = decodedBmp ?: fallbackBmp
                val shouldRecycleRaw = decodedBmp != null
                if (rawBmp != null) {
                    val isUltraHd = maxOf(targetWidth, targetHeight) >= 4000
                    val cropNormInit = layer.crop.normalized()
                    val rawCropW = ((cropNormInit.right - cropNormInit.left) * rawBmp.width).roundToInt().coerceAtLeast(1)
                    val rawCropH = ((cropNormInit.bottom - cropNormInit.top) * rawBmp.height).roundToInt().coerceAtLeast(1)
                    val baseUnitPx = min(targetWidth, targetHeight).toFloat()
                    val imgRatio = rawCropW.toFloat() / rawCropH.toFloat()
                    val drawW = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
                    val drawH = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f

                    val enhancedPair = if (isUltraHd) {
                        enhanceUpscaledBitmapFor5K(
                            source = rawBmp,
                            cropNorm = cropNormInit,
                            targetDrawW = drawW * cumulativeScale * layer.stretchX,
                            targetDrawH = drawH * cumulativeScale * layer.stretchY,
                            userSharpness = layer.adjustments.sharpness
                        )
                    } else null

                    val bmp: Bitmap
                    val srcRect: android.graphics.Rect
                    if (enhancedPair != null) {
                        HslColorProcessor.applyHslAdjustmentsIfNeeded(enhancedPair, layer.adjustments)
                        bmp = enhancedPair
                        srcRect = android.graphics.Rect(0, 0, bmp.width, bmp.height)
                    } else {
                        val sharpenedBmp = if (layer.adjustments.sharpness > 0.01f) {
                            applySharpenBitmap(rawBmp, layer.adjustments.sharpness)
                        } else {
                            rawBmp
                        }
                        val (hslAdjusted, wasCopied) = HslColorProcessor.applyHslAdjustmentsCopyIfNeeded(
                            sharpenedBmp,
                            layer.adjustments
                        )
                        if (wasCopied && sharpenedBmp !== rawBmp && !sharpenedBmp.isRecycled) {
                            sharpenedBmp.recycle()
                        }
                        bmp = hslAdjusted
                        srcRect = android.graphics.Rect(
                            (cropNormInit.left * bmp.width).roundToInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0)),
                            (cropNormInit.top * bmp.height).roundToInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0)),
                            (cropNormInit.right * bmp.width).roundToInt().coerceIn(1, bmp.width.coerceAtLeast(1)),
                            (cropNormInit.bottom * bmp.height).roundToInt().coerceIn(1, bmp.height.coerceAtLeast(1))
                        )
                    }
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
                        if (!layer.adjustments.isIdentity()) {
                            colorFilter = ColorMatrixColorFilter(buildColorMatrix(layer.adjustments))
                        }
                    }
                    val tintArgb = layer.tintColorArgb
                    val requiresPrepared = !layer.transform3D.isIdentity() ||
                        layer.blendMode != LayerBlendMode.NORMAL ||
                        layer.fillStyle.hasFill() ||
                        layer.effectStyle.hasEffects() ||
                        !layer.eraseMaskUri.isNullOrBlank()

                    if (!requiresPrepared) {
                        val dst = android.graphics.RectF(-drawW / 2f, -drawH / 2f, drawW / 2f, drawH / 2f)
                        if (!layer.effectiveLiveCrop.isFull()) {
                            val lc = layer.effectiveLiveCrop.normalized()
                            canvas.clipRect(
                                dst.left + lc.left * dst.width(),
                                dst.top + lc.top * dst.height(),
                                dst.left + lc.right * dst.width(),
                                dst.top + lc.bottom * dst.height()
                            )
                        }
                        if (layer.cropShape == ImageCropShape.CIRCLE) {
                            val ovalPath = android.graphics.Path().apply {
                                addOval(dst, android.graphics.Path.Direction.CW)
                            }
                            canvas.clipPath(ovalPath)
                        }

                        if (tintArgb != null) {
                            val saveCount = canvas.saveLayerAlpha(dst, layerAlphaInt)
                            canvas.drawBitmap(bmp, srcRect, dst, paint)
                            val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = tintArgb.toInt()
                                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                            }
                            canvas.drawRect(dst, tintPaint)
                            if (layer.adjustments.vignette > 0.01f) {
                                drawVignetteOnRect(canvas, dst, layer.adjustments.vignette, 1f)
                            }
                            canvas.restoreToCount(saveCount)
                        } else {
                            paint.alpha = layerAlphaInt
                            canvas.drawBitmap(bmp, srcRect, dst, paint)
                            if (layer.adjustments.vignette > 0.01f) {
                                drawVignetteOnRect(canvas, dst, layer.adjustments.vignette, effectiveOpacity)
                            }
                        }
                    } else {
                        val maxPrep = if (isUltraHd) 2560f else 1440f
                        val maxPrepInt = if (isUltraHd) 2560 else 1600
                        val prepScale = min(1f, maxPrep / maxOf(drawW, drawH).coerceAtLeast(1f))
                        val prepW = (drawW * prepScale).roundToInt().coerceIn(24, maxPrepInt)
                        val prepH = (drawH * prepScale).roundToInt().coerceIn(24, maxPrepInt)
                        val prepared = Bitmap.createBitmap(prepW, prepH, Bitmap.Config.ARGB_8888)
                        val pc = Canvas(prepared)
                        val prepDst = android.graphics.RectF(0f, 0f, prepW.toFloat(), prepH.toFloat())
                        if (layer.cropShape == ImageCropShape.CIRCLE) {
                            val ovalPath = android.graphics.Path().apply {
                                addOval(prepDst, android.graphics.Path.Direction.CW)
                            }
                            pc.clipPath(ovalPath)
                        }
                        if (tintArgb != null) {
                            val saveCount = pc.saveLayer(prepDst, null)
                            pc.drawBitmap(bmp, srcRect, prepDst, paint)
                            val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = tintArgb.toInt()
                                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                            }
                            pc.drawRect(prepDst, tintPaint)
                            if (layer.adjustments.vignette > 0.01f) {
                                drawVignetteOnRect(pc, prepDst, layer.adjustments.vignette, 1f)
                            }
                            pc.restoreToCount(saveCount)
                        } else {
                            pc.drawBitmap(bmp, srcRect, prepDst, paint)
                            if (layer.adjustments.vignette > 0.01f) {
                                drawVignetteOnRect(pc, prepDst, layer.adjustments.vignette, 1f)
                            }
                        }
                        val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                            sourceBmp = prepared,
                            fillStyle = layer.fillStyle,
                            fillMediaBmp = fillMediaBmp,
                            effectStyle = layer.effectStyle,
                            applyOuterStrokeAndShadow = true,
                            effectScale = (targetWidth / 360f).coerceIn(0.8f, if (isUltraHd) 6f else 4f)
                        )
                        if (eff.bitmap !== prepared) prepared.recycle()
                        val padRatioX = (eff.bitmap.width.toFloat() / prepW.toFloat()).coerceAtLeast(1f)
                        val padRatioY = (eff.bitmap.height.toFloat() / prepH.toFloat()).coerceAtLeast(1f)
                        val finalImgBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                            sourceBmp = eff.bitmap,
                            eraseMaskBmp = eraseMaskBmp,
                            padRatioX = padRatioX,
                            padRatioY = padRatioY,
                            recycleSourceOnReplace = true
                        )

                        canvas.save()
                        canvas.translate(-drawW / 2f, -drawH / 2f)
                        if (!layer.effectiveLiveCrop.isFull()) {
                            val bounds = LayerTransformMatrix.computeMeshBoundingBox(
                                boxW = drawW,
                                boxH = drawH,
                                transform3D = layer.transform3D
                            )
                            LayerEffectsHelper.clipLiveCropRect(canvas, layer.effectiveLiveCrop, bounds)
                        }
                        LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                            canvas = canvas,
                            bmp = finalImgBmp,
                            boxW = drawW,
                            boxH = drawH,
                            transform3D = layer.transform3D,
                            blendMode = layer.blendMode,
                            alphaInt = layerAlphaInt,
                            padRatioX = padRatioX,
                            padRatioY = padRatioY
                        )
                        canvas.restore()
                        finalImgBmp.recycle()
                    }

                    if (bmp !== rawBmp && !bmp.isRecycled) bmp.recycle()
                    if (shouldRecycleRaw && !rawBmp.isRecycled) rawBmp.recycle()
                }
            }
            is TextLayer -> {
                val resolutionFactor = targetWidth / 360f
                val effPx = layer.fontSizeSp * resolutionFactor
                val maxBoxW = targetWidth * 0.9f
                val exactWrapWpx = layer.wrapWidthNorm?.let { (it * targetWidth).coerceIn(28f, maxBoxW) }
                val measured = fontRenderEngine.measureTextLayerBounds(
                    layer = layer.copy(opacity = effectiveOpacity),
                    effectiveFontSizePx = effPx,
                    maxWidthPx = maxBoxW,
                    emojiSourceMode = document.emojiSourceMode,
                    appEmojiFontId = document.appEmojiFontId,
                    exactWrapWidthPx = exactWrapWpx
                )
                val requiresOffscreen = !layer.transform3D.isIdentity() ||
                    layer.blendMode != LayerBlendMode.NORMAL ||
                    layer.fillStyle.hasFill() ||
                    !layer.eraseMaskUri.isNullOrBlank()

                if (!requiresOffscreen) {
                    if (!layer.effectiveLiveCrop.isFull()) {
                        val lc = layer.effectiveLiveCrop.normalized()
                        val bw = measured.widthPx.coerceAtLeast(48f)
                        val bh = measured.heightPx.coerceAtLeast(48f)
                        canvas.clipRect(
                            (lc.left - 0.5f) * bw,
                            (lc.top - 0.5f) * bh,
                            (lc.right - 0.5f) * bw,
                            (lc.bottom - 0.5f) * bh
                        )
                    }
                    val isUltraHd = maxOf(targetWidth, targetHeight) >= 4000
                    val maxTextRenderPx = if (isUltraHd) 3200f else 2048f
                    val desiredTextPx = cumulativeScale * effPx
                    val renderScale = if (desiredTextPx > maxTextRenderPx && effPx > 1f) {
                        (maxTextRenderPx / effPx).coerceAtLeast(0.05f)
                    } else {
                        cumulativeScale.coerceAtLeast(1f)
                    }
                    if (kotlin.math.abs(renderScale - 1f) > 0.01f) {
                        canvas.scale(1f / renderScale, 1f / renderScale)
                    }
                    fontRenderEngine.drawTextLayerOnCanvas(
                        canvas = canvas,
                        layer = layer.copy(opacity = effectiveOpacity),
                        effectiveFontSizePx = effPx * renderScale,
                        maxWidthPx = maxBoxW * renderScale,
                        emojiSourceMode = document.emojiSourceMode,
                        appEmojiFontId = document.appEmojiFontId,
                        exactWrapWidthPx = exactWrapWpx?.times(renderScale),
                        fillStyle = layer.fillStyle,
                        fillMediaBmp = fillMediaBmp
                    )
                } else {
                    val isUltraHd = maxOf(targetWidth, targetHeight) >= 4000
                    val boxW = measured.widthPx.coerceAtLeast(48f)
                    val boxH = measured.heightPx.coerceAtLeast(48f)
                    val maxTexDim = if (isUltraHd) 2400f else 1440f
                    val maxTexCap = if (isUltraHd) 2400 else 1600
                    val maxFullTexCap = if (isUltraHd) 3400 else 2048
                    val texScale = cumulativeScale.coerceIn(1f, if (isUltraHd) 8f else 6f)
                        .coerceAtMost(maxTexDim / maxOf(boxW, boxH).coerceAtLeast(1f))
                        .coerceAtLeast(1f)
                    val texW = (boxW * texScale).roundToInt().coerceIn(24, maxTexCap)
                    val texH = (boxH * texScale).roundToInt().coerceIn(24, maxTexCap)
                    val glowBleed = if (layer.glowEnabled) {
                        (((layer.glowSpread * 0.25f) + (layer.glowSize * 0.75f) + 6f) * (effPx / 36f) * texScale * 1.4f)
                            .roundToInt().coerceIn(0, 320)
                    } else 0
                    val accentBleed = run {
                        val active = layer.accent.effectiveEnabledEffects()
                        if (active.isEmpty()) 0 else {
                            var maxRawBleed = 0f
                            for (effectMode in active) {
                                val rawBleed = when (effectMode) {
                                    com.example.model.LayerAccentMode.OUTLINE,
                                    com.example.model.LayerAccentMode.REVERSE_OUTLINE -> layer.accent.outlineWidth * 1.5f + 6f
                                    com.example.model.LayerAccentMode.BACKGROUND,
                                    com.example.model.LayerAccentMode.REVERSE_BACKGROUND ->
                                        layer.accent.bgPadding.coerceAtLeast(0f) * 1.5f + 8f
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
                    val fullTexW = (texW + totalBleed * 2).coerceAtMost(maxFullTexCap)
                    val fullTexH = (texH + totalBleed * 2).coerceAtMost(maxFullTexCap)
                    val textBmp = Bitmap.createBitmap(fullTexW, fullTexH, Bitmap.Config.ARGB_8888)
                    val tc = Canvas(textBmp)
                    tc.translate(fullTexW / 2f, fullTexH / 2f)
                    fontRenderEngine.drawTextLayerOnCanvas(
                        canvas = tc,
                        layer = layer.copy(opacity = 1f),
                        effectiveFontSizePx = effPx * texScale,
                        maxWidthPx = maxBoxW * texScale,
                        emojiSourceMode = document.emojiSourceMode,
                        appEmojiFontId = document.appEmojiFontId,
                        exactWrapWidthPx = exactWrapWpx?.times(texScale),
                        fillStyle = layer.fillStyle,
                        fillMediaBmp = fillMediaBmp
                    )
                    val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                        sourceBmp = textBmp,
                        fillStyle = layer.fillStyle,
                        fillMediaBmp = fillMediaBmp,
                        effectStyle = layer.effectStyle,
                        applyOuterStrokeAndShadow = false,
                        effectScale = resolutionFactor.coerceIn(0.8f, if (isUltraHd) 6f else 4f),
                        applyFill = false
                    )
                    if (eff.bitmap !== textBmp) textBmp.recycle()
                    val padRatioX = (eff.bitmap.width.toFloat() / texW.toFloat()).coerceAtLeast(1f)
                    val padRatioY = (eff.bitmap.height.toFloat() / texH.toFloat()).coerceAtLeast(1f)
                    val finalTxtBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                        sourceBmp = eff.bitmap,
                        eraseMaskBmp = eraseMaskBmp,
                        padRatioX = padRatioX,
                        padRatioY = padRatioY,
                        recycleSourceOnReplace = true
                    )

                    canvas.save()
                    canvas.translate(-boxW / 2f, -boxH / 2f)
                    if (!layer.effectiveLiveCrop.isFull()) {
                        val bounds = LayerTransformMatrix.computeMeshBoundingBox(
                            boxW = boxW,
                            boxH = boxH,
                            transform3D = layer.transform3D
                        )
                        LayerEffectsHelper.clipLiveCropRect(canvas, layer.effectiveLiveCrop, bounds)
                    }
                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                        canvas = canvas,
                        bmp = finalTxtBmp,
                        boxW = boxW,
                        boxH = boxH,
                        transform3D = layer.transform3D,
                        blendMode = layer.blendMode,
                        alphaInt = layerAlphaInt,
                        padRatioX = padRatioX,
                        padRatioY = padRatioY
                    )
                    canvas.restore()
                    finalTxtBmp.recycle()
                }
            }
        }
        canvas.restore()
    }

    suspend fun saveProjectThumbnail(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        viewportAspectRatio: Float = document.canvas.ratioFloat
    ): String = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "thumbnails")
        if (!dir.exists()) dir.mkdirs()
        val thumbFile = File(dir, "${document.id}.png")
        val vpRatio = viewportAspectRatio.coerceIn(0.2f, 5f)
        val thumbW = if (vpRatio >= 1f) 360 else (360f * vpRatio).roundToInt().coerceIn(180, 360)
        val thumbH = if (vpRatio >= 1f) (360f / vpRatio).roundToInt().coerceIn(180, 360) else 360
        val bmp = renderProjectToBitmap(document, fontRenderEngine, thumbW, thumbH)
        try {
            writeBitmapPngToFile(bmp, thumbFile)
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
        thumbFile.absolutePath
    }

    suspend fun exportPngToAppAndGallery(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine
    ): Result<Pair<File, Uri?>> = exportImageToAppAndGallery(
        document = document,
        fontRenderEngine = fontRenderEngine,
        format = ExportImageFormat.PNG,
        targetWidth = document.canvas.exportWidth,
        targetHeight = document.canvas.exportHeight
    )

    suspend fun exportImageToAppAndGallery(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        format: ExportImageFormat,
        targetWidth: Int,
        targetHeight: Int,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap()
    ): Result<Pair<File, Uri?>> = withContext(Dispatchers.IO) {
        runCatching {
            val safeW = targetWidth.coerceIn(64, 8192)
            val safeH = targetHeight.coerceIn(64, 8192)
            val exportsDir = File(context.filesDir, "exports")
            if (!exportsDir.exists()) exportsDir.mkdirs()
            val fileName = "PixelForge_${System.currentTimeMillis()}.${format.ext}"
            val outFile = File(exportsDir, fileName)

            val rendered = renderProjectToBitmap(
                document = document,
                fontRenderEngine = fontRenderEngine,
                targetWidth = safeW,
                targetHeight = safeH,
                inMemoryBitmaps = inMemoryBitmaps
            )
            val finalBitmap = if (format == ExportImageFormat.JPG) {
                val opaque = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
                val c = Canvas(opaque)
                c.drawColor(android.graphics.Color.WHITE)
                c.drawBitmap(rendered, 0f, 0f, null)
                rendered.recycle()
                opaque
            } else {
                rendered
            }

            try {
                if (format == ExportImageFormat.PNG) {
                    writeBitmapPngToFile(finalBitmap, outFile)
                } else {
                    writeBitmapCompressedAtomically(finalBitmap, Bitmap.CompressFormat.JPEG, 98, outFile)
                }
            } finally {
                if (!finalBitmap.isRecycled) finalBitmap.recycle()
            }

            val galleryUri = saveImageToMediaStore(outFile, fileName, format.mimeType)
            outFile to galleryUri
        }
    }

    suspend fun exportAutoCroppedImageToAppAndGallery(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        format: ExportImageFormat,
        viewportAspectRatio: Float = document.canvas.ratioFloat,
        targetLongEdge: Int = 5120,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap(),
        cropMode: ExportCropMode = ExportCropMode.AUTOMATIC,
        customWorldBounds: WorldRect? = null
    ): Result<ExportedMediaResult> = withContext(Dispatchers.IO) {
        runCatching {
            val exportsDir = File(context.filesDir, "exports")
            if (!exportsDir.exists()) exportsDir.mkdirs()
            val fileName = "PixelForge_${System.currentTimeMillis()}.${format.ext}"
            val outFile = File(exportsDir, fileName)
            val safeLongEdge = targetLongEdge.coerceIn(64, 8192)

            val (actualW, actualH) = if (format == ExportImageFormat.PNG) {
                val dims = exportEngine.exportLosslessPngToFile(
                    document = document,
                    fontRenderEngine = fontRenderEngine,
                    outFile = outFile,
                    viewportAspectRatio = viewportAspectRatio,
                    targetLongEdge = safeLongEdge,
                    inMemoryBitmaps = inMemoryBitmaps,
                    cropMode = cropMode,
                    customWorldBounds = customWorldBounds
                )
                verifyValidPngFile(outFile)
                dims
            } else {
                val renderedJpg = exportEngine.renderAutoCroppedToBitmap(
                    document = document,
                    fontRenderEngine = fontRenderEngine,
                    viewportAspectRatio = viewportAspectRatio,
                    targetLongEdge = safeLongEdge,
                    inMemoryBitmaps = inMemoryBitmaps,
                    opaqueWhiteBackground = true,
                    cropMode = cropMode,
                    customWorldBounds = customWorldBounds
                )
                try {
                    val w = renderedJpg.width.coerceAtLeast(1)
                    val h = renderedJpg.height.coerceAtLeast(1)
                    writeBitmapCompressedAtomically(renderedJpg, Bitmap.CompressFormat.JPEG, 98, outFile)
                    w to h
                } finally {
                    if (!renderedJpg.isRecycled) renderedJpg.recycle()
                }
            }

            val galleryUri = saveImageToMediaStore(outFile, fileName, format.mimeType)
            ExportedMediaResult(
                file = outFile,
                galleryUri = galleryUri,
                width = actualW,
                height = actualH
            )
        }
    }

    suspend fun listSavedMedia(): List<SavedMediaItem> = withContext(Dispatchers.IO) {
        val byName = LinkedHashMap<String, SavedMediaItem>()
        val exportsDir = File(context.filesDir, "exports")
        if (exportsDir.exists()) {
            exportsDir.listFiles()
                ?.filter { f ->
                    f.isFile && f.length() > 0L && f.extension.lowercase() in setOf("png", "jpg", "jpeg")
                }
                ?.forEach { file ->
                    val (w, h) = decodeImageDimensions(file.absolutePath)
                    val fmt = if (file.extension.equals("png", true)) "PNG" else "JPG"
                    byName[file.name] = SavedMediaItem(
                        id = "file:${file.absolutePath}",
                        filePath = file.absolutePath,
                        contentUriString = null,
                        displayName = file.name,
                        width = w.coerceAtLeast(1),
                        height = h.coerceAtLeast(1),
                        sizeBytes = file.length(),
                        formatLabel = fmt,
                        modifiedAtMillis = file.lastModified()
                    )
                }
        }

        runCatching {
            val projection = buildList {
                add(MediaStore.Images.Media._ID)
                add(MediaStore.Images.Media.DISPLAY_NAME)
                add(MediaStore.Images.Media.WIDTH)
                add(MediaStore.Images.Media.HEIGHT)
                add(MediaStore.Images.Media.SIZE)
                add(MediaStore.Images.Media.MIME_TYPE)
                add(MediaStore.Images.Media.DATE_MODIFIED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Images.Media.RELATIVE_PATH)
                } else {
                    @Suppress("DEPRECATION")
                    add(MediaStore.Images.Media.DATA)
                }
            }.toTypedArray()

            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
            } else {
                @Suppress("DEPRECATION")
                "${MediaStore.Images.Media.DATA} LIKE ?"
            }
            val selectionArgs = arrayOf("%PixelForge%")

            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val wIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val dateIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idIdx)
                    val contentUri = Uri.withAppendedPath(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        mediaId.toString()
                    )
                    val displayName = cursor.getString(nameIdx) ?: "PixelForge_$mediaId.png"
                    val width = cursor.getInt(wIdx)
                    val height = cursor.getInt(hIdx)
                    val sizeBytes = cursor.getLong(sizeIdx)
                    val mime = cursor.getString(mimeIdx) ?: ""
                    val modifiedMillis = cursor.getLong(dateIdx) * 1000L
                    val fmt = when {
                        mime.contains("png", true) || displayName.endsWith(".png", true) -> "PNG"
                        mime.contains("jpeg", true) || mime.contains("jpg", true) ||
                            displayName.endsWith(".jpg", true) || displayName.endsWith(".jpeg", true) -> "JPG"
                        else -> displayName.substringAfterLast('.', "PNG").uppercase()
                    }
                    val existing = byName[displayName]
                    if (existing != null) {
                        byName[displayName] = existing.copy(
                            contentUriString = contentUri.toString(),
                            width = if (existing.width > 1) existing.width else width.coerceAtLeast(1),
                            height = if (existing.height > 1) existing.height else height.coerceAtLeast(1),
                            sizeBytes = if (existing.sizeBytes > 0L) existing.sizeBytes else sizeBytes
                        )
                    } else {
                        val decodedDims = if (width <= 0 || height <= 0) {
                            decodeImageDimensions(contentUri.toString())
                        } else {
                            width to height
                        }
                        byName[displayName] = SavedMediaItem(
                            id = "media:$mediaId",
                            filePath = null,
                            contentUriString = contentUri.toString(),
                            displayName = displayName,
                            width = decodedDims.first.coerceAtLeast(1),
                            height = decodedDims.second.coerceAtLeast(1),
                            sizeBytes = sizeBytes,
                            formatLabel = fmt,
                            modifiedAtMillis = modifiedMillis
                        )
                    }
                }
            }
        }

        byName.values.sortedByDescending { it.modifiedAtMillis }
    }

    fun getShareUriForSavedMedia(item: SavedMediaItem): Uri? {
        val localFile = item.filePath?.let(::File)?.takeIf { it.exists() }
        if (localFile != null) {
            return runCatching { getShareUri(localFile) }.getOrNull()
        }
        return item.contentUriString?.let { Uri.parse(it) }
    }

    private fun saveImageToMediaStore(file: File, displayName: String, mimeType: String): Uri? {
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/PixelForge")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                }
            }
            uri
        }.getOrNull()
    }

    fun getShareUri(file: File): Uri {
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    private fun drawVignetteOnRect(
        canvas: Canvas,
        rect: android.graphics.RectF,
        vignette: Float,
        layerOpacity: Float
    ) {
        val radius = maxOf(rect.width(), rect.height()) * 0.72f
        if (radius <= 1f) return
        val edgeAlpha = (vignette.coerceIn(0f, 1f) * 0.82f * layerOpacity * 255f).roundToInt().coerceIn(0, 255)
        val gradient = RadialGradient(
            rect.centerX(),
            rect.centerY(),
            radius,
            intArrayOf(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.argb(edgeAlpha / 3, 0, 0, 0),
                android.graphics.Color.argb(edgeAlpha, 0, 0, 0)
            ),
            floatArrayOf(0.45f, 0.76f, 1f),
            Shader.TileMode.CLAMP
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = gradient }
        canvas.drawRect(rect, p)
    }

    private fun applySharpenBitmap(src: Bitmap, strength: Float): Bitmap {
        val amount = strength.coerceIn(0f, 1f) * 1.4f
        if (amount <= 0.01f) return src
        return com.example.compat.NativePixelEngine.sharpenBitmap(src, amount)
    }

    /**
     * Enhances upscaled image layers for 5K export by cleanly resampling the cropped region
     * up to the 5K display footprint (capped for safe memory usage) and applying crisp detail clarity.
     */
    private fun enhanceUpscaledBitmapFor5K(
        source: Bitmap,
        cropNorm: com.example.model.ImageCropRect,
        targetDrawW: Float,
        targetDrawH: Float,
        userSharpness: Float
    ): Bitmap? {
        val sx = (cropNorm.left * source.width).roundToInt().coerceIn(0, (source.width - 1).coerceAtLeast(0))
        val sy = (cropNorm.top * source.height).roundToInt().coerceIn(0, (source.height - 1).coerceAtLeast(0))
        val ex = (cropNorm.right * source.width).roundToInt().coerceIn(sx + 1, source.width.coerceAtLeast(1))
        val ey = (cropNorm.bottom * source.height).roundToInt().coerceIn(sy + 1, source.height.coerceAtLeast(1))
        val cw = (ex - sx).coerceAtLeast(1)
        val ch = (ey - sy).coerceAtLeast(1)
        val desiredMax = maxOf(targetDrawW, targetDrawH).roundToInt().coerceIn(1, 2560)
        val srcMax = maxOf(cw, ch)
        if (desiredMax <= srcMax * 1.12f) return null

        val scale = desiredMax.toFloat() / srcMax.toFloat()
        val dstW = (cw * scale).roundToInt().coerceIn(1, 2560)
        val dstH = (ch * scale).roundToInt().coerceIn(1, 2560)
        val upscaled = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val uc = Canvas(upscaled)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        uc.drawBitmap(
            source,
            android.graphics.Rect(sx, sy, ex, ey),
            android.graphics.RectF(0f, 0f, dstW.toFloat(), dstH.toFloat()),
            paint
        )
        val clarityAmount = (0.24f + userSharpness.coerceIn(0f, 1f) * 1.15f).coerceIn(0.24f, 1.5f)
        val sharpened = com.example.compat.NativePixelEngine.sharpenBitmap(upscaled, clarityAmount)
        if (sharpened !== upscaled) {
            upscaled.recycle()
        }
        return sharpened
    }

    suspend fun decodeFullResolutionBitmapWithExif(uriOrPath: String): Bitmap? = withContext(Dispatchers.IO) {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPremultiplied = true
            inSampleSize = 1
            inMutable = false
        }
        val raw = openBitmapStream(uriOrPath, opts) ?: return@withContext null
        val orientation = readExifOrientation(uriOrPath)
        if (orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED) {
            return@withContext raw
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return@withContext raw
        }
        val rotated = runCatching {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        }.getOrNull()
        if (rotated != null && rotated !== raw) {
            raw.recycle()
            rotated
        } else {
            raw
        }
    }

    private fun readExifOrientation(uriOrPath: String): Int {
        return runCatching {
            if (uriOrPath.startsWith("/")) {
                ExifInterface(uriOrPath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            } else {
                ExifInterface.ORIENTATION_NORMAL
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    }

    fun createProjectMediaPngFile(
        projectId: String,
        namePrefix: String
    ): File {
        val safeName = namePrefix.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "cutout" }
            .take(36)
        val dir = File(context.filesDir, "projects_media/$projectId")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "${UUID.randomUUID().toString().take(8)}_${safeName}.png")
    }

    fun writeBitmapPngToFile(bitmap: Bitmap, destFile: File) {
        require(!bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
            "Cannot save PNG: bitmap is recycled or has invalid dimensions (${bitmap.width}x${bitmap.height})."
        }

        // Guarantee RGBA_8888 pixel representation so alpha transparency is never stripped or blocked by HARDWARE config
        var tempRgbaCopy: Bitmap? = null
        val pngSource = if (bitmap.config != Bitmap.Config.ARGB_8888) {
            (bitmap.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw IllegalStateException("Insufficient memory to prepare RGBA bitmap for PNG export."))
                .also {
                    it.setHasAlpha(true)
                    tempRgbaCopy = it
                }
        } else {
            bitmap
        }

        try {
            writeBitmapCompressedAtomically(pngSource, Bitmap.CompressFormat.PNG, 100, destFile)
            verifyValidPngFile(destFile)
        } finally {
            tempRgbaCopy?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    private fun writeBitmapCompressedAtomically(
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        quality: Int,
        destFile: File
    ) {
        val parent = destFile.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw java.io.IOException("Unable to create export directory: ${parent.absolutePath}")
        }
        val usableBytes = parent?.usableSpace ?: 0L
        if (usableBytes in 1L until 32_768L) {
            throw java.io.IOException("Insufficient storage space (${usableBytes / 1024L} KB free) to save ${destFile.name}.")
        }

        val tmpFile = File(parent ?: destFile.absoluteFile.parentFile, ".${destFile.name}.${System.nanoTime()}.tmp")
        try {
            FileOutputStream(tmpFile).use { fos ->
                java.io.BufferedOutputStream(fos, 64 * 1024).use { bos ->
                    val ok = bitmap.compress(format, quality, bos)
                    bos.flush()
                    if (!ok) {
                        throw java.io.IOException("Bitmap.compress($format) returned false for ${destFile.name}.")
                    }
                }
                runCatching { fos.fd.sync() }
            }
            if (!tmpFile.exists() || tmpFile.length() <= 8L) {
                throw java.io.IOException("Encoded image file '${destFile.name}' is empty.")
            }
            if (destFile.exists() && !destFile.delete()) {
                throw java.io.IOException("Unable to overwrite existing file '${destFile.name}'.")
            }
            if (!tmpFile.renameTo(destFile)) {
                tmpFile.copyTo(destFile, overwrite = true)
            }
            if (!destFile.exists() || destFile.length() <= 8L) {
                throw java.io.IOException("Failed to finalize saved image '${destFile.name}'.")
            }
        } catch (t: Throwable) {
            if (t is OutOfMemoryError) {
                throw IllegalStateException("Ran out of memory while encoding '${destFile.name}'.", t)
            }
            throw t
        } finally {
            if (tmpFile.exists()) {
                runCatching { tmpFile.delete() }
            }
        }
    }

    private fun verifyValidPngFile(file: File) {
        if (!file.exists() || !file.isFile || file.length() <= 24L) {
            throw java.io.IOException("Saved PNG '${file.name}' is missing or truncated (${file.length()} bytes).")
        }
        val sig = ByteArray(8)
        java.io.FileInputStream(file).use { fis ->
            val read = fis.read(sig)
            if (read != 8 || !sig.contentEquals(PNG_MAGIC_SIGNATURE)) {
                throw java.io.IOException("Saved file '${file.name}' does not contain a valid PNG signature.")
            }
        }
    }

    suspend fun saveBitmapLosslessToProjectMedia(
        bitmap: Bitmap,
        projectId: String,
        namePrefix: String
    ): ImportedImageMeta = withContext(Dispatchers.IO) {
        require(!bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
            "Cannot save cutout: output bitmap is invalid or recycled."
        }
        val destFile = createProjectMediaPngFile(projectId, namePrefix)
        writeBitmapPngToFile(bitmap, destFile)
        ImportedImageMeta(
            uriString = destFile.absolutePath,
            width = bitmap.width,
            height = bitmap.height,
            displayName = destFile.name
        )
    }

    companion object {
        private val PNG_MAGIC_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47,
            0x0D, 0x0A, 0x1A, 0x0A
        )

        fun buildColorMatrix(adj: ImageAdjustments): ColorMatrix {
            val result = ColorMatrix()

            // Exposure + Contrast
            val expFactor = 2.0.pow(adj.exposure.toDouble()).toFloat()
            val contrast = 1f + adj.contrast.coerceIn(-0.85f, 1.5f)
            val translate = 128f * (1f - contrast) + adj.brightness * 90f
            val expContrast = ColorMatrix(
                floatArrayOf(
                    expFactor * contrast, 0f, 0f, 0f, translate,
                    0f, expFactor * contrast, 0f, 0f, translate,
                    0f, 0f, expFactor * contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            result.postConcat(expContrast)

            // Saturation + Vibrance
            val satValue = (1f + adj.saturation + adj.vibrance * 0.55f).coerceIn(0f, 2.5f)
            val satMatrix = ColorMatrix().apply { setSaturation(satValue) }
            result.postConcat(satMatrix)

            // Warmth (red/blue balance)
            if (adj.warmth != 0f) {
                val w = adj.warmth * 36f
                val warmMatrix = ColorMatrix(
                    floatArrayOf(
                        1f, 0f, 0f, 0f, w,
                        0f, 1f, 0f, 0f, w * 0.25f,
                        0f, 0f, 1f, 0f, -w,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                result.postConcat(warmMatrix)
            }

            // Hue rotation (-180..180 deg)
            if (adj.hue != 0f) {
                val angle = Math.toRadians(adj.hue.toDouble())
                val cosVal = cos(angle).toFloat()
                val sinVal = sin(angle).toFloat()
                val lumR = 0.213f
                val lumG = 0.715f
                val lumB = 0.072f
                val hueMatrix = ColorMatrix(
                    floatArrayOf(
                        lumR + cosVal * (1f - lumR) + sinVal * (-lumR), lumG + cosVal * (-lumG) + sinVal * (-lumG), lumB + cosVal * (-lumB) + sinVal * (1f - lumB), 0f, 0f,
                        lumR + cosVal * (-lumR) + sinVal * 0.143f, lumG + cosVal * (1f - lumG) + sinVal * 0.140f, lumB + cosVal * (-lumB) + sinVal * (-0.283f), 0f, 0f,
                        lumR + cosVal * (-lumR) + sinVal * (-(1f - lumR)), lumG + cosVal * (-lumG) + sinVal * lumG, lumB + cosVal * (1f - lumB) + sinVal * lumB, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                result.postConcat(hueMatrix)
            }

            return result
        }

        fun computeTargetResolution(
            canvas: CanvasDimensions,
            preset: ExportResolutionPreset,
            customWidth: Int,
            customHeight: Int
        ): Pair<Int, Int> {
            return when (preset) {
                ExportResolutionPreset.RES_5K -> scaleToLongEdge(canvas.ratioFloat, 5120)
                ExportResolutionPreset.RES_4K -> scaleToLongEdge(canvas.ratioFloat, 3840)
                ExportResolutionPreset.RES_2K -> scaleToLongEdge(canvas.ratioFloat, 2048)
                ExportResolutionPreset.CUSTOM -> {
                    customWidth.coerceIn(64, 8192) to customHeight.coerceIn(64, 8192)
                }
            }
        }

        fun scaleToLongEdge(ratio: Float, longEdge: Int): Pair<Int, Int> {
            val safeRatio = ratio.coerceIn(0.05f, 20f)
            return if (safeRatio >= 1f) {
                longEdge to (longEdge / safeRatio).roundToInt().coerceAtLeast(64)
            } else {
                (longEdge * safeRatio).roundToInt().coerceAtLeast(64) to longEdge
            }
        }
    }
}
