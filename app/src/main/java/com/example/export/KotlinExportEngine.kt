package com.example.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import com.example.compat.NativePixelEngine
import com.example.data.HslColorProcessor
import com.example.data.LayerEffectsHelper
import com.example.data.LayerTransformMatrix
import com.example.data.MediaStorageManager
import com.example.draw.DrawEngine
import com.example.fonts.FontRenderEngine
import com.example.model.EditorLayer
import com.example.model.ExportCropMode
import com.example.model.ExportImageFormat
import com.example.model.GroupLayer
import com.example.model.ImageCropRect
import com.example.model.ImageCropShape
import com.example.model.ImageLayer
import com.example.model.LayerAccentMode
import com.example.model.LayerBlendMode
import com.example.model.ProjectDocument
import com.example.model.TextLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * PixelForge Kotlin Export Engine:
 * 1. Canvas-independent export (ignores workspace frame margins) in Automatic mode, or full canvas in Manual mode.
 * 2. Union of object Selection Bounding Boxes via [CombinedBoundsCalculator].
 * 3. Source-resolution-aware raster decoding & upscaling clarity.
 * 4. Resolution-independent vector paths, fills, effects, and font outlines.
 * 5. High-quality StaticLayout text rendering and 2D tiled streaming lossless PNG output.
 */
class KotlinExportEngine(private val context: Context) {

    data class ExportPreviewResult(
        val previewBitmap: Bitmap,
        val outputWidth: Int,
        val outputHeight: Int,
        val cropMode: ExportCropMode,
        val format: ExportImageFormat
    )

    data class PreparedExportCrop(
        val sceneBitmap: Bitmap,
        val sceneWorldRect: WorldRect,
        val initialAutoCropNorm: ImageCropRect,
        val pixelsPerWorldUnit: Float,
        val hasObjects: Boolean,
        val hasPhoto: Boolean = false
    ) {
        fun cropWorldRectFor(cropNorm: ImageCropRect): WorldRect {
            val l = if (cropNorm.left.isFinite()) cropNorm.left.coerceIn(-4f, 4.99f) else 0f
            val t = if (cropNorm.top.isFinite()) cropNorm.top.coerceIn(-4f, 4.99f) else 0f
            val r = (if (cropNorm.right.isFinite()) cropNorm.right else 1f).coerceIn(l + 0.005f, 5f)
            val b = (if (cropNorm.bottom.isFinite()) cropNorm.bottom else 1f).coerceIn(t + 0.005f, 5f)
            return WorldRect(
                minX = sceneWorldRect.minX + l * sceneWorldRect.width,
                minY = sceneWorldRect.minY + t * sceneWorldRect.height,
                maxX = sceneWorldRect.minX + r * sceneWorldRect.width,
                maxY = sceneWorldRect.minY + b * sceneWorldRect.height
            )
        }

        fun computeOutputDimensions(cropNorm: ImageCropRect): Pair<Int, Int> {
            val rect = cropWorldRectFor(cropNorm)
            val (rawW, rawH) = CombinedBoundsCalculator.computeObjectNativeDimensions(
                cropWorldRect = rect,
                pixelsPerWorldUnit = pixelsPerWorldUnit,
                maxLongEdge = 5120
            )
            if (hasPhoto) {
                return rawW to rawH
            }
            val currentMax = max(rawW, rawH)
            return if (currentMax >= 1024) {
                rawW to rawH
            } else {
                val aspect = (rect.width / rect.height.coerceAtLeast(0.001f)).coerceIn(0.05f, 20f)
                MediaStorageManager.scaleToLongEdge(aspect, 2048)
            }
        }
    }

    data class ExportPlan(
        val width: Int,
        val height: Int,
        val boundsResult: CombinedBoundsResult,
        val exportScale: Float,
        val originShiftX: Float,
        val originShiftY: Float,
        val tileCulledEntries: List<TileLayerEntry>,
        val isEmpty: Boolean
    )

    data class TileLayerEntry(
        val layer: EditorLayer,
        val exportBounds: RectF
    )

    /**
     * Scoped cache keeping source-resolution-aware decoded raster bitmaps and prepared
     * offscreen effect bitmaps alive across all 2D tiles of a single export pass.
     */
    private inner class ExportAssetCache(
        private val inMemoryBitmaps: Map<String, Bitmap>
    ) {
        private val decodedByKey = mutableMapOf<String, Bitmap>()
        private val fillMediaCache = mutableMapOf<String, Bitmap?>()
        private val preparedOffscreenCache = mutableMapOf<String, Pair<Bitmap, Pair<Float, Float>>>()
        private val dimensionCache = mutableMapOf<String, Pair<Int, Int>>()
        private val opaqueScanCache = mutableMapOf<String, RectF>()

        fun getDimensions(layer: ImageLayer): Pair<Int, Int> {
            dimensionCache[layer.uriString]?.let { return it }
            if (layer.isDrawingLayer && layer.vectorStrokes.isNotEmpty() &&
                layer.originalWidth > 0 && layer.originalHeight > 0
            ) {
                val dims = layer.originalWidth to layer.originalHeight
                dimensionCache[layer.uriString] = dims
                return dims
            }
            val mem = inMemoryBitmaps[layer.uriString]?.takeIf { !it.isRecycled }
            if (mem != null) {
                val dims = mem.width to mem.height
                dimensionCache[layer.uriString] = dims
                return dims
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream(layer.uriString, bounds)
            val dims = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                bounds.outWidth to bounds.outHeight
            } else {
                layer.originalWidth.coerceAtLeast(1) to layer.originalHeight.coerceAtLeast(1)
            }
            dimensionCache[layer.uriString] = dims
            return dims
        }

        fun getOpaqueBoundsNorm(layer: ImageLayer): RectF {
            val cropNorm = layer.crop.normalized()
            val cacheKey = "${layer.uriString}|${cropNorm.left}|${cropNorm.top}|${cropNorm.right}|${cropNorm.bottom}|${layer.cropShape}|vec=${layer.vectorStrokes.size}"
            opaqueScanCache[cacheKey]?.let { return it }

            val mem = inMemoryBitmaps[layer.uriString]?.takeIf { !it.isRecycled }
            if (mem == null && layer.isDrawingLayer && layer.vectorStrokes.isNotEmpty()) {
                val vecBounds = DrawEngine.computeTightVectorBoundsNorm(layer.vectorStrokes, cropNorm, layer.cropShape)
                opaqueScanCache[cacheKey] = vecBounds
                return vecBounds
            }
            val scanBmp: Bitmap?
            var shouldRecycleScan = false
            if (mem != null) {
                scanBmp = mem
            } else {
                scanBmp = decodeBitmapForTarget(layer.uriString, maxTargetDim = 256)
                shouldRecycleScan = scanBmp != null
            }

            val result = if (scanBmp != null && !scanBmp.isRecycled) {
                LayerEffectsHelper.computeTightOpaqueBoundsNorm(scanBmp, cropNorm, layer.cropShape)
            } else if (layer.isDrawingLayer && layer.vectorStrokes.isNotEmpty()) {
                DrawEngine.computeTightVectorBoundsNorm(layer.vectorStrokes, cropNorm, layer.cropShape)
            } else {
                RectF(0f, 0f, 1f, 1f)
            }
            if (shouldRecycleScan && scanBmp != null && !scanBmp.isRecycled) {
                scanBmp.recycle()
            }
            opaqueScanCache[cacheKey] = result
            return result
        }

        fun getImageSourceBitmap(uriString: String, neededMaxDim: Int): Bitmap? {
            val clampedNeed = neededMaxDim.coerceIn(256, MAX_SOURCE_DECODE_DIM)
            val mem = inMemoryBitmaps[uriString]?.takeIf { !it.isRecycled }
            val (fullW, fullH) = dimensionCache[uriString] ?: run {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                openStream(uriString, bounds)
                (bounds.outWidth to bounds.outHeight).also {
                    if (it.first > 0 && it.second > 0) dimensionCache[uriString] = it
                }
            }

            // Use inMemory bitmap directly if it already satisfies or matches native source resolution
            if (mem != null && (fullW <= 0 || max(mem.width, mem.height) >= min(clampedNeed, max(fullW, fullH)))) {
                return mem
            }

            val cacheKey = "$uriString@$clampedNeed"
            decodedByKey[cacheKey]?.takeIf { !it.isRecycled }?.let { return it }

            val decoded = decodeBitmapForTarget(uriString, clampedNeed)
            if (decoded != null) {
                decodedByKey[cacheKey] = decoded
                return decoded
            }
            return mem
        }

        fun getFillBitmap(uri: String?, neededMaxDim: Int): Bitmap? {
            if (uri.isNullOrBlank()) return null
            val key = "$uri@$neededMaxDim"
            if (fillMediaCache.containsKey(key)) return fillMediaCache[key]
            val loaded = getImageSourceBitmap(uri, neededMaxDim)
            fillMediaCache[key] = loaded
            return loaded
        }

        fun getOrBuildPreparedOffscreen(
            cacheKey: String,
            builder: () -> Pair<Bitmap, Pair<Float, Float>>
        ): Pair<Bitmap, Pair<Float, Float>> {
            preparedOffscreenCache[cacheKey]?.let { (bmp, ratios) ->
                if (!bmp.isRecycled) return bmp to ratios
            }
            val built = builder()
            preparedOffscreenCache[cacheKey] = built
            return built
        }

        private fun decodeBitmapForTarget(uriOrPath: String, maxTargetDim: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream(uriOrPath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            if (maxTargetDim > 0) {
                while ((bounds.outWidth / (sampleSize * 2)) >= maxTargetDim &&
                    (bounds.outHeight / (sampleSize * 2)) >= maxTargetDim
                ) {
                    sampleSize *= 2
                }
            }

            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inPremultiplied = true
                inSampleSize = sampleSize
                inMutable = false
            }
            return openStream(uriOrPath, opts)
        }

        private fun openStream(uriOrPath: String, opts: BitmapFactory.Options): Bitmap? {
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

        fun releaseAll() {
            val inMemIdentity = inMemoryBitmaps.values.toHashSet()
            preparedOffscreenCache.values.forEach { (bmp, _) ->
                if (!bmp.isRecycled && bmp !in inMemIdentity) {
                    bmp.recycle()
                }
            }
            preparedOffscreenCache.clear()

            decodedByKey.values.forEach { bmp ->
                if (!bmp.isRecycled && bmp !in inMemIdentity) {
                    bmp.recycle()
                }
            }
            decodedByKey.clear()
            fillMediaCache.clear()
        }
    }

    /**
     * Streams a lossless RGBA8888 PNG export directly to [outFile] using 2D tiled rendering
     * without allocating the full output bitmap in heap. Supports [ExportCropMode.AUTOMATIC]
     * (canvas-independent object-bounds auto-crop) and [ExportCropMode.MANUAL] (canvas bounds).
     */
    suspend fun exportLosslessPngToFile(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        outFile: File,
        viewportAspectRatio: Float = document.canvas.ratioFloat,
        targetLongEdge: Int = 5120,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap(),
        cropMode: ExportCropMode = ExportCropMode.AUTOMATIC,
        customWorldBounds: WorldRect? = null
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val assetCache = ExportAssetCache(inMemoryBitmaps)
        try {
            val plan = buildExportPlan(
                document = document,
                fontRenderEngine = fontRenderEngine,
                viewportAspectRatio = viewportAspectRatio,
                targetLongEdge = targetLongEdge,
                assetCache = assetCache,
                cropMode = cropMode,
                customWorldBounds = customWorldBounds
            )

            outFile.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw java.io.IOException("Cannot create export dir") }
            val tmpFile = File(outFile.parentFile ?: outFile.absoluteFile.parentFile, ".${outFile.name}.${System.nanoTime()}.tmp")
            try {
                FileOutputStream(tmpFile).use { fos ->
                    TiledPngWriter(fos, plan.width, plan.height).use { pngWriter ->
                        pngWriter.writeHeader()
                        renderTiledBands(
                            plan = plan,
                            document = document,
                            fontRenderEngine = fontRenderEngine,
                            assetCache = assetCache,
                            opaqueWhiteBackground = false
                        ) { _, rows, argbBand ->
                            pngWriter.writeArgbBand(argbBand, rows)
                        }
                        pngWriter.finish()
                    }
                    runCatching { fos.fd.sync() }
                }
                if (!tmpFile.exists() || tmpFile.length() <= 24L) {
                    throw java.io.IOException("Exported PNG '${outFile.name}' is empty or truncated.")
                }
                if (outFile.exists() && !outFile.delete()) {
                    throw java.io.IOException("Unable to replace existing export file '${outFile.name}'.")
                }
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                }
                if (!outFile.exists() || outFile.length() <= 24L) {
                    throw java.io.IOException("Failed to finalize exported PNG '${outFile.name}'.")
                }
                plan.width to plan.height
            } finally {
                if (tmpFile.exists()) {
                    runCatching { tmpFile.delete() }
                }
            }
        } finally {
            assetCache.releaseAll()
        }
    }

    /**
     * Renders the export composition into an [Bitmap.Config.ARGB_8888] bitmap using the same
     * 2D tiled renderer. Useful for JPG encoding and in-memory consumers/tests.
     */
    suspend fun renderAutoCroppedToBitmap(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        viewportAspectRatio: Float = document.canvas.ratioFloat,
        targetLongEdge: Int = 5120,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap(),
        opaqueWhiteBackground: Boolean = false,
        cropMode: ExportCropMode = ExportCropMode.AUTOMATIC,
        customWorldBounds: WorldRect? = null
    ): Bitmap = withContext(Dispatchers.IO) {
        val assetCache = ExportAssetCache(inMemoryBitmaps)
        try {
            val plan = buildExportPlan(
                document = document,
                fontRenderEngine = fontRenderEngine,
                viewportAspectRatio = viewportAspectRatio,
                targetLongEdge = targetLongEdge,
                assetCache = assetCache,
                cropMode = cropMode,
                customWorldBounds = customWorldBounds
            )
            val output = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
            if (plan.isEmpty) {
                Canvas(output).drawColor(
                    if (opaqueWhiteBackground) android.graphics.Color.WHITE else android.graphics.Color.TRANSPARENT,
                    if (opaqueWhiteBackground) PorterDuff.Mode.SRC_OVER else PorterDuff.Mode.CLEAR
                )
                return@withContext output
            }

            renderTiledBands(
                plan = plan,
                document = document,
                fontRenderEngine = fontRenderEngine,
                assetCache = assetCache,
                opaqueWhiteBackground = opaqueWhiteBackground
            ) { bandY, rows, argbBand ->
                output.setPixels(argbBand, 0, plan.width, 0, bandY, plan.width, rows)
            }
            output
        } finally {
            assetCache.releaseAll()
        }
    }

    /**
     * Renders a fast in-memory preview bitmap along with the exact 5K output dimensions
     * for [cropMode] (`Manual` or `Automatic`) and [format] (`PNG` or `JPG`).
     */
    suspend fun renderExportPreview(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        format: ExportImageFormat,
        cropMode: ExportCropMode = ExportCropMode.AUTOMATIC,
        viewportAspectRatio: Float = document.canvas.ratioFloat,
        targetLongEdge5K: Int = 5120,
        previewMaxEdge: Int = 720,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap()
    ): ExportPreviewResult = withContext(Dispatchers.IO) {
        val assetCache = ExportAssetCache(inMemoryBitmaps)
        try {
            val fullPlan = buildExportPlan(
                document = document,
                fontRenderEngine = fontRenderEngine,
                viewportAspectRatio = viewportAspectRatio,
                targetLongEdge = targetLongEdge5K,
                assetCache = assetCache,
                cropMode = cropMode
            )
            val previewPlan = buildExportPlan(
                document = document,
                fontRenderEngine = fontRenderEngine,
                viewportAspectRatio = viewportAspectRatio,
                targetLongEdge = previewMaxEdge.coerceIn(160, 1280),
                assetCache = assetCache,
                cropMode = cropMode
            )
            val opaqueWhite = (format == ExportImageFormat.JPG)
            val bmp = Bitmap.createBitmap(previewPlan.width, previewPlan.height, Bitmap.Config.ARGB_8888)
            if (previewPlan.isEmpty) {
                Canvas(bmp).drawColor(
                    if (opaqueWhite) android.graphics.Color.WHITE else android.graphics.Color.TRANSPARENT,
                    if (opaqueWhite) PorterDuff.Mode.SRC_OVER else PorterDuff.Mode.CLEAR
                )
            } else {
                renderTiledBands(
                    plan = previewPlan,
                    document = document,
                    fontRenderEngine = fontRenderEngine,
                    assetCache = assetCache,
                    opaqueWhiteBackground = opaqueWhite
                ) { bandY, rows, argbBand ->
                    bmp.setPixels(argbBand, 0, previewPlan.width, 0, bandY, previewPlan.width, rows)
                }
            }
            ExportPreviewResult(
                previewBitmap = bmp,
                outputWidth = fullPlan.width,
                outputHeight = fullPlan.height,
                cropMode = cropMode,
                format = format
            )
        } finally {
            assetCache.releaseAll()
        }
    }

    suspend fun prepareExportCropSession(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        viewportAspectRatio: Float = document.canvas.ratioFloat,
        previewMaxEdge: Int = 1440,
        inMemoryBitmaps: Map<String, Bitmap> = emptyMap()
    ): PreparedExportCrop = withContext(Dispatchers.IO) {
        val assetCache = ExportAssetCache(inMemoryBitmaps)
        try {
            val boundsResult = CombinedBoundsCalculator.calculate(
                document = document,
                fontRenderEngine = fontRenderEngine,
                viewportAspectRatio = viewportAspectRatio,
                imageSizeProvider = { imgLayer -> assetCache.getDimensions(imgLayer) },
                opaqueScanProvider = { imgLayer -> assetCache.getOpaqueBoundsNorm(imgLayer) }
            )
            val worldW = boundsResult.worldSpace.worldW
            val worldH = boundsResult.worldSpace.worldH
            val hasObjects = boundsResult.combinedBounds.isValid && boundsResult.topLevelBounds.isNotEmpty()
            val autoBounds = if (hasObjects) {
                boundsResult.combinedBounds
            } else {
                WorldRect(0f, 0f, worldW, worldH)
            }
            val minObjAxis = min(autoBounds.width, autoBounds.height).coerceAtLeast(0.5f)
            val marginX = max(autoBounds.width * 0.32f, minObjAxis * 0.16f).coerceAtLeast(0.5f)
            val marginY = max(autoBounds.height * 0.32f, minObjAxis * 0.16f).coerceAtLeast(0.5f)
            val sceneWorldRect = WorldRect(
                minX = autoBounds.minX - marginX,
                minY = autoBounds.minY - marginY,
                maxX = autoBounds.maxX + marginX,
                maxY = autoBounds.maxY + marginY
            )

            val initialLeft = ((autoBounds.minX - sceneWorldRect.minX) / sceneWorldRect.width.coerceAtLeast(0.001f))
                .coerceIn(0.01f, 0.985f)
            val initialTop = ((autoBounds.minY - sceneWorldRect.minY) / sceneWorldRect.height.coerceAtLeast(0.001f))
                .coerceIn(0.01f, 0.985f)
            val initialRight = ((autoBounds.maxX - sceneWorldRect.minX) / sceneWorldRect.width.coerceAtLeast(0.001f))
                .coerceIn((initialLeft + 0.005f).coerceAtMost(0.99f), 0.99f)
            val initialBottom = ((autoBounds.maxY - sceneWorldRect.minY) / sceneWorldRect.height.coerceAtLeast(0.001f))
                .coerceIn((initialTop + 0.005f).coerceAtMost(0.99f), 0.99f)
            val initialAutoCropNorm = ImageCropRect(initialLeft, initialTop, initialRight, initialBottom).normalizedTight(0.005f)

            val hasPhotoLayer = containsPhotoLayer(document.layers)
            val densityPxPerWorldUnit = CombinedBoundsCalculator.computeObjectNativePixelDensity(
                document = document,
                boundsResult = boundsResult,
                cropWorldRect = autoBounds,
                imageSizeProvider = { imgLayer -> assetCache.getDimensions(imgLayer) }
            )

            val scenePlan = buildExportPlan(
                document = document,
                fontRenderEngine = fontRenderEngine,
                viewportAspectRatio = viewportAspectRatio,
                targetLongEdge = previewMaxEdge.coerceIn(360, 1800),
                assetCache = assetCache,
                cropMode = ExportCropMode.AUTOMATIC,
                customWorldBounds = sceneWorldRect
            )
            val sceneBmp = Bitmap.createBitmap(scenePlan.width, scenePlan.height, Bitmap.Config.ARGB_8888)
            if (!scenePlan.isEmpty) {
                renderTiledBands(
                    plan = scenePlan,
                    document = document,
                    fontRenderEngine = fontRenderEngine,
                    assetCache = assetCache,
                    opaqueWhiteBackground = false
                ) { bandY, rows, argbBand ->
                    sceneBmp.setPixels(argbBand, 0, scenePlan.width, 0, bandY, scenePlan.width, rows)
                }
            }
            PreparedExportCrop(
                sceneBitmap = sceneBmp,
                sceneWorldRect = sceneWorldRect,
                initialAutoCropNorm = initialAutoCropNorm,
                pixelsPerWorldUnit = densityPxPerWorldUnit,
                hasObjects = hasObjects,
                hasPhoto = hasPhotoLayer
            )
        } finally {
            assetCache.releaseAll()
        }
    }

    private fun containsPhotoLayer(layers: List<EditorLayer>): Boolean {
        for (layer in layers) {
            if (!layer.visible) continue
            when (layer) {
                is ImageLayer -> return true
                is GroupLayer -> if (containsPhotoLayer(layer.children)) return true
                is TextLayer -> Unit
            }
        }
        return false
    }

    private fun buildExportPlan(
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        viewportAspectRatio: Float,
        targetLongEdge: Int,
        assetCache: ExportAssetCache,
        cropMode: ExportCropMode = ExportCropMode.AUTOMATIC,
        customWorldBounds: WorldRect? = null
    ): ExportPlan {
        val boundsResult = CombinedBoundsCalculator.calculate(
            document = document,
            fontRenderEngine = fontRenderEngine,
            viewportAspectRatio = viewportAspectRatio,
            imageSizeProvider = { imgLayer -> assetCache.getDimensions(imgLayer) },
            opaqueScanProvider = { imgLayer -> assetCache.getOpaqueBoundsNorm(imgLayer) }
        )

        val safeLongEdge = targetLongEdge.coerceIn(64, MAX_EXPORT_DIM)
        val hasCustomBounds = customWorldBounds != null && customWorldBounds.isValid
        val isManual = (cropMode == ExportCropMode.MANUAL)
        if (!isManual && !hasCustomBounds && (!boundsResult.combinedBounds.isValid || boundsResult.topLevelBounds.isEmpty())) {
            val (emptyW, emptyH) = MediaStorageManager.scaleToLongEdge(
                viewportAspectRatio.coerceIn(0.2f, 5f),
                min(safeLongEdge, 1024)
            )
            return ExportPlan(
                width = emptyW,
                height = emptyH,
                boundsResult = boundsResult,
                exportScale = 1f,
                originShiftX = 0f,
                originShiftY = 0f,
                tileCulledEntries = emptyList(),
                isEmpty = true
            )
        }

        val rawBounds = when {
            hasCustomBounds -> customWorldBounds!!
            isManual -> WorldRect(0f, 0f, boundsResult.worldSpace.worldW, boundsResult.worldSpace.worldH)
            else -> boundsResult.combinedBounds
        }
        val rawAspect = (rawBounds.width / rawBounds.height).coerceIn(0.05f, 20f)
        val (outW, outH) = MediaStorageManager.scaleToLongEdge(rawAspect, safeLongEdge)

        // Small sub-pixel AA safety margin only in Automatic mode if rotated/text/effects exist; Manual or user-adjusted crop uses exact bounds
        val hasSoftEdges = !isManual && !hasCustomBounds && boundsResult.topLevelBounds.any { needsAntiAliasSafetyMargin(it.layer) }
        val scaleEst = min(outW.toFloat() / rawBounds.width, outH.toFloat() / rawBounds.height)
        val worldMargin = if (hasSoftEdges) (1.25f / scaleEst.coerceAtLeast(0.1f)) else 0f
        val finalWorldBounds = rawBounds.expand(worldMargin)

        val exportScale = min(
            outW.toFloat() / finalWorldBounds.width.coerceAtLeast(0.001f),
            outH.toFloat() / finalWorldBounds.height.coerceAtLeast(0.001f)
        )
        val centeredPadX = (outW.toFloat() - finalWorldBounds.width * exportScale) * 0.5f
        val centeredPadY = (outH.toFloat() - finalWorldBounds.height * exportScale) * 0.5f
        val originShiftX = centeredPadX - finalWorldBounds.minX * exportScale
        val originShiftY = centeredPadY - finalWorldBounds.minY * exportScale

        val culledEntries = boundsResult.topLevelBounds.map { entry ->
            val padPx = 16f
            TileLayerEntry(
                layer = entry.layer,
                exportBounds = RectF(
                    originShiftX + entry.worldBounds.minX * exportScale - padPx,
                    originShiftY + entry.worldBounds.minY * exportScale - padPx,
                    originShiftX + entry.worldBounds.maxX * exportScale + padPx,
                    originShiftY + entry.worldBounds.maxY * exportScale + padPx
                )
            )
        }

        return ExportPlan(
            width = outW,
            height = outH,
            boundsResult = boundsResult,
            exportScale = exportScale,
            originShiftX = originShiftX,
            originShiftY = originShiftY,
            tileCulledEntries = culledEntries,
            isEmpty = boundsResult.topLevelBounds.isEmpty()
        )
    }

    private fun needsAntiAliasSafetyMargin(layer: EditorLayer): Boolean {
        if (layer.rotationDeg % 90f != 0f || !layer.transform3D.isIdentity()) {
            return true
        }
        if (layer.effectStyle.hasEffects()) return true
        return when (layer) {
            is TextLayer -> true
            is ImageLayer -> layer.cropShape == ImageCropShape.CIRCLE
            is GroupLayer -> layer.children.any { needsAntiAliasSafetyMargin(it) }
        }
    }

    private fun renderTiledBands(
        plan: ExportPlan,
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        assetCache: ExportAssetCache,
        opaqueWhiteBackground: Boolean,
        onBandReady: (bandY: Int, rowsInBand: Int, argbBand: IntArray) -> Unit
    ) {
        val outW = plan.width
        val outH = plan.height
        val tileMaxW = min(outW, MAX_TILE_WIDTH)
        val bandMaxH = (MAX_TILE_PIXELS / tileMaxW).coerceIn(64, 512)
        val bandBuffer = IntArray(outW * bandMaxH)

        if (plan.isEmpty) {
            val fillColor = if (opaqueWhiteBackground) android.graphics.Color.WHITE else 0
            java.util.Arrays.fill(bandBuffer, fillColor)
            var y = 0
            while (y < outH) {
                val curBandH = min(bandMaxH, outH - y)
                onBandReady(y, curBandH, bandBuffer)
                y += curBandH
            }
            return
        }

        val exportWorldW = plan.boundsResult.worldSpace.worldW * plan.exportScale
        val exportWorldH = plan.boundsResult.worldSpace.worldH * plan.exportScale
        val exportBaseUnit = plan.boundsResult.worldSpace.baseUnit * plan.exportScale
        val exportResFactor = exportWorldW / 360f

        var tileScratchBmp: Bitmap? = null
        var tileScratchW = 0
        var tileScratchH = 0
        var tilePixelsScratch: IntArray? = null

        try {
            var bandY = 0
            while (bandY < outH) {
                val curBandH = min(bandMaxH, outH - bandY)
                var tileX = 0
                while (tileX < outW) {
                    val curTileW = min(tileMaxW, outW - tileX)
                    if (tileScratchBmp == null || tileScratchW != curTileW || tileScratchH != curBandH) {
                        tileScratchBmp?.recycle()
                        tileScratchBmp = Bitmap.createBitmap(curTileW, curBandH, Bitmap.Config.ARGB_8888)
                        tileScratchW = curTileW
                        tileScratchH = curBandH
                    }
                    val tileBmp = tileScratchBmp
                    val tileCanvas = Canvas(tileBmp)
                    if (opaqueWhiteBackground) {
                        tileCanvas.drawColor(android.graphics.Color.WHITE, PorterDuff.Mode.SRC)
                    } else {
                        tileCanvas.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    }

                    val tileRect = RectF(
                        tileX.toFloat(),
                        bandY.toFloat(),
                        (tileX + curTileW).toFloat(),
                        (bandY + curBandH).toFloat()
                    )

                    tileCanvas.save()
                    tileCanvas.translate(plan.originShiftX - tileX.toFloat(), plan.originShiftY - bandY.toFloat())

                    for (entry in plan.tileCulledEntries) {
                        if (!RectF.intersects(entry.exportBounds, tileRect)) continue
                        renderLayerAtExportScale(
                            canvas = tileCanvas,
                            layer = entry.layer,
                            layerCachePrefix = entry.layer.id,
                            document = document,
                            fontRenderEngine = fontRenderEngine,
                            worldW = exportWorldW,
                            worldH = exportWorldH,
                            baseUnitPx = exportBaseUnit,
                            resolutionFactor = exportResFactor,
                            isNestedInGroup = false,
                            parentOpacity = 1f,
                            parentScale = 1f,
                            assetCache = assetCache
                        )
                    }

                    tileCanvas.restore()

                    if (outW <= MAX_TILE_WIDTH && tileX == 0) {
                        tileBmp.getPixels(bandBuffer, 0, outW, 0, 0, curTileW, curBandH)
                    } else {
                        val neededTileInts = curTileW * curBandH
                        val tBuf = tilePixelsScratch?.takeIf { it.size >= neededTileInts }
                            ?: IntArray(neededTileInts).also { tilePixelsScratch = it }
                        tileBmp.getPixels(tBuf, 0, curTileW, 0, 0, curTileW, curBandH)
                        for (row in 0 until curBandH) {
                            System.arraycopy(tBuf, row * curTileW, bandBuffer, row * outW + tileX, curTileW)
                        }
                    }

                    tileX += curTileW
                }
                onBandReady(bandY, curBandH, bandBuffer)
                bandY += curBandH
            }
        } finally {
            tileScratchBmp?.recycle()
        }
    }

    private fun renderLayerAtExportScale(
        canvas: Canvas,
        layer: EditorLayer,
        layerCachePrefix: String,
        document: ProjectDocument,
        fontRenderEngine: FontRenderEngine,
        worldW: Float,
        worldH: Float,
        baseUnitPx: Float,
        resolutionFactor: Float,
        isNestedInGroup: Boolean,
        parentOpacity: Float,
        parentScale: Float,
        assetCache: ExportAssetCache
    ) {
        if (!layer.visible) return
        val cx = if (isNestedInGroup) worldW * layer.offsetXNorm else worldW * (0.5f + layer.offsetXNorm)
        val cy = if (isNestedInGroup) worldH * layer.offsetYNorm else worldH * (0.5f + layer.offsetYNorm)
        val effectiveOpacity = (layer.opacity * parentOpacity).coerceIn(0f, 1f)
        val cumulativeScale = (layer.scale * parentScale).coerceAtLeast(0.05f)
        val layerAlphaInt = (effectiveOpacity * 255f).roundToInt().coerceIn(0, 255)
        val fillMediaDim = (max(worldW, worldH) * cumulativeScale).roundToInt().coerceIn(512, MAX_EFFECT_TEX_DIM)
        val fillMediaBmp = assetCache.getFillBitmap(layer.fillStyle.fillMediaUri, fillMediaDim)
        val eraseMaskBmp = assetCache.getFillBitmap(layer.eraseMaskUri, MAX_EFFECT_TEX_DIM)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(layer.rotationDeg)
        canvas.scale(
            layer.scale * if (layer.flipHorizontal) -1f else 1f,
            layer.scale * if (layer.flipVertical) -1f else 1f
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
                        renderLayerAtExportScale(
                            canvas = canvas,
                            layer = child,
                            layerCachePrefix = "$layerCachePrefix/${child.id}",
                            document = document,
                            fontRenderEngine = fontRenderEngine,
                            worldW = worldW,
                            worldH = worldH,
                            baseUnitPx = baseUnitPx,
                            resolutionFactor = resolutionFactor,
                            isNestedInGroup = true,
                            parentOpacity = effectiveOpacity,
                            parentScale = cumulativeScale,
                            assetCache = assetCache
                        )
                    }
                } else {
                    val groupMetrics = LayerEffectsHelper.computeGroupBoxMetrics(
                        group = layer,
                        canvasWpx = worldW,
                        canvasHpx = worldH,
                        baseUnitPx = baseUnitPx,
                        density = resolutionFactor,
                        fontRenderEngine = fontRenderEngine,
                        emojiSourceMode = document.emojiSourceMode,
                        appEmojiFontId = document.appEmojiFontId,
                        imageSizeProvider = { img -> assetCache.getDimensions(img) },
                        imageOpaqueNormProvider = { img -> assetCache.getOpaqueBoundsNorm(img) }
                    )
                    val boxW = groupMetrics.boxW
                    val boxH = groupMetrics.boxH
                    val origPadRatio = groupMetrics.offscreenPadRatio
                    val groupCacheKey = "grp|$layerCachePrefix|${boxW.roundToInt()}x${boxH.roundToInt()}|${cumulativeScale}|${layer.eraseMaskUri ?: ""}"
                    val (styledBmp, ratios) = assetCache.getOrBuildPreparedOffscreen(groupCacheKey) {
                        val maxPrep = MAX_EFFECT_TEX_DIM.toFloat()
                        val prepScale = min(1f, maxPrep / (max(boxW, boxH) * origPadRatio).coerceAtLeast(1f))
                        val prepW = (boxW * origPadRatio * prepScale).roundToInt().coerceIn(48, MAX_EFFECT_TEX_DIM)
                        val prepH = (boxH * origPadRatio * prepScale).roundToInt().coerceIn(48, MAX_EFFECT_TEX_DIM)
                        val groupBmp = Bitmap.createBitmap(prepW, prepH, Bitmap.Config.ARGB_8888)
                        val gc = Canvas(groupBmp)
                        gc.translate(prepW / 2f, prepH / 2f)
                        gc.scale(prepScale, prepScale)
                        for (child in layer.children) {
                            renderLayerAtExportScale(
                                canvas = gc,
                                layer = child,
                                layerCachePrefix = "$layerCachePrefix/${child.id}",
                                document = document,
                                fontRenderEngine = fontRenderEngine,
                                worldW = worldW,
                                worldH = worldH,
                                baseUnitPx = baseUnitPx,
                                resolutionFactor = resolutionFactor,
                                isNestedInGroup = true,
                                parentOpacity = 1f,
                                parentScale = cumulativeScale,
                                assetCache = assetCache
                            )
                        }
                        val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                            sourceBmp = groupBmp,
                            fillStyle = layer.fillStyle,
                            fillMediaBmp = fillMediaBmp,
                            effectStyle = layer.effectStyle,
                            applyOuterStrokeAndShadow = true,
                            effectScale = resolutionFactor.coerceIn(0.8f, 8f),
                            maxOutputDim = MAX_EFFECT_TEX_DIM
                        )
                        if (eff.bitmap !== groupBmp) groupBmp.recycle()
                        val prX = origPadRatio * (eff.bitmap.width.toFloat() / prepW.toFloat())
                        val prY = origPadRatio * (eff.bitmap.height.toFloat() / prepH.toFloat())
                        val maskedGroupBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                            sourceBmp = eff.bitmap,
                            eraseMaskBmp = eraseMaskBmp,
                            padRatioX = prX,
                            padRatioY = prY,
                            recycleSourceOnReplace = true
                        )
                        maskedGroupBmp to (prX to prY)
                    }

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
                        bmp = styledBmp,
                        boxW = boxW,
                        boxH = boxH,
                        transform3D = layer.transform3D,
                        blendMode = layer.blendMode,
                        alphaInt = layerAlphaInt,
                        padRatioX = ratios.first,
                        padRatioY = ratios.second
                    )
                    canvas.restore()
                }
            }

            is ImageLayer -> {
                val (rawW, rawH) = assetCache.getDimensions(layer)
                if (rawW <= 0 || rawH <= 0) {
                    canvas.restore()
                    return
                }
                val cropNormInit = layer.crop.normalized()
                val rawCropW = ((cropNormInit.right - cropNormInit.left) * rawW).roundToInt().coerceAtLeast(1)
                val rawCropH = ((cropNormInit.bottom - cropNormInit.top) * rawH).roundToInt().coerceAtLeast(1)
                val imgRatio = rawCropW.toFloat() / rawCropH.toFloat()
                val drawW = if (imgRatio >= 1f) baseUnitPx * 0.85f else baseUnitPx * 0.85f * imgRatio
                val drawH = if (imgRatio >= 1f) baseUnitPx * 0.85f / imgRatio else baseUnitPx * 0.85f

                // Vector drawing layer: render preserved stroke paths directly at export resolution
                val destW = drawW * cumulativeScale
                val destH = drawH * cumulativeScale
                val tintArgb = layer.tintColorArgb
                val requiresPrepared = !layer.transform3D.isIdentity() ||
                    layer.blendMode != LayerBlendMode.NORMAL ||
                    layer.fillStyle.hasFill() ||
                    layer.effectStyle.hasEffects() ||
                    !layer.eraseMaskUri.isNullOrBlank()

                if (layer.isDrawingLayer && layer.vectorStrokes.isNotEmpty()) {
                    val vecFilter = if (!layer.adjustments.isIdentity()) {
                        ColorMatrixColorFilter(MediaStorageManager.buildColorMatrix(layer.adjustments))
                    } else null
                    val needsBitmapPass = requiresPrepared ||
                        layer.adjustments.hasHslTargets() ||
                        layer.adjustments.sharpness > 0.01f

                    if (!needsBitmapPass) {
                        val dst = RectF(-drawW / 2f, -drawH / 2f, drawW / 2f, drawH / 2f)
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
                        val rasterKey = "vec|$layerCachePrefix|${destW.roundToInt()}x${destH.roundToInt()}|${layer.eraseMaskUri ?: ""}|${layer.adjustments.hslAdjustments.hashCode()}"
                        val (effBmp, ratios) = assetCache.getOrBuildPreparedOffscreen("${rasterKey}|fx") {
                            val maxPrep = MAX_EFFECT_PREP_DIM.toFloat()
                            val desiredW = max(drawW, destW).coerceAtLeast(1f)
                            val desiredH = max(drawH, destH).coerceAtLeast(1f)
                            val prepScale = min(1f, maxPrep / max(desiredW, desiredH))
                            val prepW = (desiredW * prepScale).roundToInt().coerceIn(24, MAX_EFFECT_PREP_DIM)
                            val prepH = (desiredH * prepScale).roundToInt().coerceIn(24, MAX_EFFECT_PREP_DIM)
                            val prepared = Bitmap.createBitmap(prepW, prepH, Bitmap.Config.ARGB_8888)
                            val prepDst = RectF(0f, 0f, prepW.toFloat(), prepH.toFloat())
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
                            val adjustedVec = if (layer.adjustments.sharpness > 0.01f) {
                                val sharp = NativePixelEngine.sharpenBitmap(prepared, layer.adjustments.sharpness.coerceIn(0f, 1f) * 1.4f)
                                if (sharp !== prepared) prepared.recycle()
                                sharp
                            } else prepared
                            HslColorProcessor.applyHslAdjustmentsIfNeeded(adjustedVec, layer.adjustments)
                            val eff = LayerEffectsHelper.applyFillAndOuterEffects(
                                sourceBmp = adjustedVec,
                                fillStyle = layer.fillStyle,
                                fillMediaBmp = fillMediaBmp,
                                effectStyle = layer.effectStyle,
                                applyOuterStrokeAndShadow = true,
                                effectScale = (resolutionFactor * prepScale).coerceIn(0.5f, 12f),
                                maxOutputDim = MAX_EFFECT_TEX_DIM
                            )
                            if (eff.bitmap !== adjustedVec) adjustedVec.recycle()
                            val prX = (eff.bitmap.width.toFloat() / prepW.toFloat()).coerceAtLeast(1f)
                            val prY = (eff.bitmap.height.toFloat() / prepH.toFloat()).coerceAtLeast(1f)
                            val maskedImgBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                                sourceBmp = eff.bitmap,
                                eraseMaskBmp = eraseMaskBmp,
                                padRatioX = prX,
                                padRatioY = prY,
                                recycleSourceOnReplace = true
                            )
                            maskedImgBmp to (prX to prY)
                        }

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
                            bmp = effBmp,
                            boxW = drawW,
                            boxH = drawH,
                            transform3D = layer.transform3D,
                            blendMode = layer.blendMode,
                            alphaInt = layerAlphaInt,
                            padRatioX = ratios.first,
                            padRatioY = ratios.second
                        )
                        canvas.restore()
                    }
                    canvas.restore()
                    return
                }

                // Source-resolution-aware decoding target (preserve cropped region resolution cleanly)
                val cropFracW = (cropNormInit.right - cropNormInit.left).coerceAtLeast(0.02f)
                val cropFracH = (cropNormInit.bottom - cropNormInit.top).coerceAtLeast(0.02f)
                val neededFullMaxDim = max(destW / cropFracW, destH / cropFracH).roundToInt().coerceIn(256, MAX_SOURCE_DECODE_DIM)

                val rawBmp = assetCache.getImageSourceBitmap(layer.uriString, neededFullMaxDim)
                if (rawBmp != null && !rawBmp.isRecycled) {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
                        if (!layer.adjustments.isIdentity()) {
                            colorFilter = ColorMatrixColorFilter(MediaStorageManager.buildColorMatrix(layer.adjustments))
                        }
                    }

                    val rasterCacheKey = "img|$layerCachePrefix|${destW.roundToInt()}x${destH.roundToInt()}|${layer.eraseMaskUri ?: ""}|${layer.adjustments.hslAdjustments.hashCode()}"
                    val preparedSrcPair = assetCache.getOrBuildPreparedOffscreen("${rasterCacheKey}|src") {
                        val isHighResExport = max(worldW, worldH) >= 3200f
                        val enhanced = if (isHighResExport) {
                            enhanceUpscaledBitmapForExport(
                                source = rawBmp,
                                cropNorm = cropNormInit,
                                targetDrawW = destW,
                                targetDrawH = destH,
                                userSharpness = layer.adjustments.sharpness
                            )
                        } else null
                        val chosen = enhanced ?: if (layer.adjustments.sharpness > 0.01f) {
                            NativePixelEngine.sharpenBitmap(rawBmp, layer.adjustments.sharpness.coerceIn(0f, 1f) * 1.4f)
                        } else {
                            rawBmp
                        }
                        val (hslAdjusted, wasCopied) = HslColorProcessor.applyHslAdjustmentsCopyIfNeeded(chosen, layer.adjustments)
                        if (wasCopied && chosen !== rawBmp && !chosen.isRecycled) {
                            chosen.recycle()
                        }
                        val cropFlag = if (enhanced != null) 1f else 0f
                        hslAdjusted to (cropFlag to 0f)
                    }
                    val bmp = preparedSrcPair.first
                    val isPreCropped = preparedSrcPair.second.first > 0.5f
                    val srcRect = if (isPreCropped) {
                        Rect(0, 0, bmp.width, bmp.height)
                    } else {
                        Rect(
                            (cropNormInit.left * bmp.width).roundToInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0)),
                            (cropNormInit.top * bmp.height).roundToInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0)),
                            (cropNormInit.right * bmp.width).roundToInt().coerceIn(1, bmp.width.coerceAtLeast(1)),
                            (cropNormInit.bottom * bmp.height).roundToInt().coerceIn(1, bmp.height.coerceAtLeast(1))
                        )
                    }

                    if (!requiresPrepared) {
                        val dst = RectF(-drawW / 2f, -drawH / 2f, drawW / 2f, drawH / 2f)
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
                            val ovalPath = Path().apply { addOval(dst, Path.Direction.CW) }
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
                        val (effBmp, ratios) = assetCache.getOrBuildPreparedOffscreen("${rasterCacheKey}|fx") {
                            val maxPrep = MAX_EFFECT_PREP_DIM.toFloat()
                            val desiredW = max(drawW, destW).coerceAtLeast(1f)
                            val desiredH = max(drawH, destH).coerceAtLeast(1f)
                            val prepScale = min(1f, maxPrep / max(desiredW, desiredH))
                            val prepW = (desiredW * prepScale).roundToInt().coerceIn(24, MAX_EFFECT_PREP_DIM)
                            val prepH = (desiredH * prepScale).roundToInt().coerceIn(24, MAX_EFFECT_PREP_DIM)
                            val prepared = Bitmap.createBitmap(prepW, prepH, Bitmap.Config.ARGB_8888)
                            val pc = Canvas(prepared)
                            val prepDst = RectF(0f, 0f, prepW.toFloat(), prepH.toFloat())
                            if (layer.cropShape == ImageCropShape.CIRCLE) {
                                val ovalPath = Path().apply { addOval(prepDst, Path.Direction.CW) }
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
                                effectScale = (resolutionFactor * prepScale).coerceIn(0.5f, 12f),
                                maxOutputDim = MAX_EFFECT_TEX_DIM
                            )
                            if (eff.bitmap !== prepared) prepared.recycle()
                            val prX = (eff.bitmap.width.toFloat() / prepW.toFloat()).coerceAtLeast(1f)
                            val prY = (eff.bitmap.height.toFloat() / prepH.toFloat()).coerceAtLeast(1f)
                            val maskedImgBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                                sourceBmp = eff.bitmap,
                                eraseMaskBmp = eraseMaskBmp,
                                padRatioX = prX,
                                padRatioY = prY,
                                recycleSourceOnReplace = true
                            )
                            maskedImgBmp to (prX to prY)
                        }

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
                            bmp = effBmp,
                            boxW = drawW,
                            boxH = drawH,
                            transform3D = layer.transform3D,
                            blendMode = layer.blendMode,
                            alphaInt = layerAlphaInt,
                            padRatioX = ratios.first,
                            padRatioY = ratios.second
                        )
                        canvas.restore()
                    }
                }
            }

            is TextLayer -> {
                if (layer.text.isEmpty()) {
                    canvas.restore()
                    return
                }
                val effPx = layer.fontSizeSp * resolutionFactor
                val maxBoxW = (worldW * 0.92f).coerceAtLeast(64f)
                val exactWrapWpx = layer.wrapWidthNorm?.let { (it * worldW).coerceIn(24f, maxBoxW) }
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
                    layer.effectStyle.hasEffects() ||
                    !layer.effectiveLiveCrop.isFull() ||
                    !layer.eraseMaskUri.isNullOrBlank()

                if (!requiresOffscreen) {
                    val maxTextRenderPx = 3600f
                    val desiredTextPx = cumulativeScale * effPx
                    val renderScale = if (desiredTextPx > maxTextRenderPx && effPx > 1f) {
                        (maxTextRenderPx / effPx).coerceAtLeast(0.01f)
                    } else {
                        cumulativeScale.coerceIn(0.01f, 64f)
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
                    val boxW = measured.widthPx.coerceAtLeast(24f)
                    val boxH = measured.heightPx.coerceAtLeast(24f)
                    val textCacheKey = "txt|$layerCachePrefix|${boxW.roundToInt()}x${boxH.roundToInt()}|$cumulativeScale|${layer.effectiveLiveCrop}|${layer.eraseMaskUri ?: ""}"
                    val (effBmp, ratios) = assetCache.getOrBuildPreparedOffscreen(textCacheKey) {
                        val maxSafeTexScale = MAX_EFFECT_PREP_DIM.toFloat() / max(boxW, boxH).coerceAtLeast(1f)
                        val texScale = min(cumulativeScale.coerceIn(0.01f, 8f), maxSafeTexScale).coerceAtLeast(0.005f)
                        if (!layer.effectiveLiveCrop.isFull()) {
                            val croppedRes = LayerEffectsHelper.renderCroppedTextWithOuterEffects(
                                layer = layer,
                                fontRenderEngine = fontRenderEngine,
                                effectiveFontSizePx = effPx,
                                maxWidthPx = maxBoxW,
                                exactWrapWidthPx = exactWrapWpx,
                                emojiSourceMode = document.emojiSourceMode,
                                appEmojiFontId = document.appEmojiFontId,
                                boxWpx = boxW,
                                boxHpx = boxH,
                                texScale = texScale,
                                fillMediaBmp = fillMediaBmp,
                                eraseMaskBmp = eraseMaskBmp,
                                applyEraseMask = true,
                                maxPrepDim = MAX_EFFECT_PREP_DIM,
                                maxOutputDim = MAX_EFFECT_TEX_DIM,
                                liveCrop = layer.effectiveLiveCrop
                            )
                            croppedRes.bitmap to (croppedRes.padRatioX to croppedRes.padRatioY)
                        } else {
                            val texW = (boxW * texScale).roundToInt().coerceIn(24, MAX_EFFECT_PREP_DIM)
                            val texH = (boxH * texScale).roundToInt().coerceIn(24, MAX_EFFECT_PREP_DIM)
                            val glowBleed = if (layer.glowEnabled) {
                                (((layer.glowSpread * 0.25f) + (layer.glowSize * 0.75f) + 6f) * (effPx / 36f) * texScale * 1.4f)
                                    .roundToInt().coerceIn(0, 480)
                            } else 0
                            val accentBleed = run {
                                val active = layer.accent.effectiveEnabledEffects()
                                if (active.isEmpty()) 0 else {
                                    var maxRawBleed = 0f
                                    for (effectMode in active) {
                                        val rawBleed = when (effectMode) {
                                            LayerAccentMode.OUTLINE,
                                            LayerAccentMode.REVERSE_OUTLINE -> layer.accent.outlineWidth * 1.5f + 6f
                                            LayerAccentMode.BACKGROUND,
                                            LayerAccentMode.REVERSE_BACKGROUND ->
                                                layer.accent.bgPadding.coerceAtLeast(0f) * 1.5f + 8f
                                            LayerAccentMode.THREE_D ->
                                                layer.accent.threeDDepth.coerceAtLeast(0f) + layer.accent.threeDBlur.coerceAtLeast(0f) * 1.5f + layer.accent.threeDRimWidth * 2f + 12f
                                            LayerAccentMode.SHADOW ->
                                                layer.accent.shadowThickness.coerceIn(0f, 40f) + layer.accent.shadowDistance.coerceIn(0f, 60f) * 1.2f + 10f
                                            LayerAccentMode.NONE -> 0f
                                        }
                                        maxRawBleed = maxOf(maxRawBleed, rawBleed)
                                    }
                                    (maxRawBleed * (effPx / 36f) * texScale).roundToInt().coerceIn(0, 640)
                                }
                            }
                            val xmlBleed = com.example.effects.XmlEffectRuntimeEngine.computeRequiredBleedPx(
                                layer.xmlEffects,
                                effectScale = resolutionFactor.coerceIn(0.8f, 8f)
                            )
                            val totalBleed = max(max(glowBleed, accentBleed), xmlBleed)
                            val fullTexW = (texW + totalBleed * 2).coerceAtMost(MAX_EFFECT_TEX_DIM)
                            val fullTexH = (texH + totalBleed * 2).coerceAtMost(MAX_EFFECT_TEX_DIM)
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
                                effectScale = resolutionFactor.coerceIn(0.8f, 8f),
                                maxOutputDim = MAX_EFFECT_TEX_DIM,
                                applyFill = false
                            )
                            if (eff.bitmap !== textBmp) textBmp.recycle()
                            val prX = (eff.bitmap.width.toFloat() / texW.toFloat()).coerceAtLeast(1f)
                            val prY = (eff.bitmap.height.toFloat() / texH.toFloat()).coerceAtLeast(1f)
                            val maskedTxtBmp = LayerEffectsHelper.applyEraseMaskToPaddedBitmap(
                                sourceBmp = eff.bitmap,
                                eraseMaskBmp = eraseMaskBmp,
                                padRatioX = prX,
                                padRatioY = prY,
                                recycleSourceOnReplace = true
                            )
                            maskedTxtBmp to (prX to prY)
                        }
                    }

                    canvas.save()
                    canvas.translate(-boxW / 2f, -boxH / 2f)
                    LayerEffectsHelper.drawBitmapWithEffectsAndWarp(
                        canvas = canvas,
                        bmp = effBmp,
                        boxW = boxW,
                        boxH = boxH,
                        transform3D = layer.transform3D,
                        blendMode = layer.blendMode,
                        alphaInt = layerAlphaInt,
                        padRatioX = ratios.first,
                        padRatioY = ratios.second
                    )
                    canvas.restore()
                }
            }
        }

        canvas.restore()
    }

    private fun enhanceUpscaledBitmapForExport(
        source: Bitmap,
        cropNorm: ImageCropRect,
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
        val desiredMax = max(targetDrawW, targetDrawH).roundToInt().coerceIn(1, MAX_EFFECT_PREP_DIM)
        val srcMax = max(cw, ch)
        if (desiredMax <= srcMax * 1.12f) return null

        val scale = desiredMax.toFloat() / srcMax.toFloat()
        val dstW = (cw * scale).roundToInt().coerceIn(1, MAX_EFFECT_PREP_DIM)
        val dstH = (ch * scale).roundToInt().coerceIn(1, MAX_EFFECT_PREP_DIM)
        val upscaled = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val uc = Canvas(upscaled)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        uc.drawBitmap(
            source,
            Rect(sx, sy, ex, ey),
            RectF(0f, 0f, dstW.toFloat(), dstH.toFloat()),
            paint
        )
        val clarityAmount = (0.24f + userSharpness.coerceIn(0f, 1f) * 1.15f).coerceIn(0.24f, 1.5f)
        val sharpened = NativePixelEngine.sharpenBitmap(upscaled, clarityAmount)
        if (sharpened !== upscaled) {
            upscaled.recycle()
        }
        return sharpened
    }

    private fun drawVignetteOnRect(
        canvas: Canvas,
        rect: RectF,
        vignette: Float,
        layerOpacity: Float
    ) {
        val radius = max(rect.width(), rect.height()) * 0.72f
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

    companion object {
        private const val MAX_EXPORT_DIM = 8192
        private const val MAX_TILE_WIDTH = 2048
        private const val MAX_TILE_PIXELS = 1_572_864 // ~6 MB per tile ARGB_8888
        private const val MAX_SOURCE_DECODE_DIM = 6144
        private const val MAX_EFFECT_PREP_DIM = 3600
        private const val MAX_EFFECT_TEX_DIM = 4096
    }
}
