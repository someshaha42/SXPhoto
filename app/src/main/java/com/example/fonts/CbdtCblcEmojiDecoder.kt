package com.example.fonts

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Pure-Kotlin streaming OpenType CBDT/CBLC bitmap color emoji decoder and bounded LRU cache.
 *
 * - Reads only SFNT/TTC directory, `cmap`, and `CBLC` index metadata via [RandomAccessFile] without
 *   loading large multi-megabyte `CBDT` tables into heap.
 * - Decodes individual PNG glyph payloads (`CBDT` formats 17, 18, 19) directly at their native strike
 *   pixel resolution (without artificially upscaling low-res strikes in cache).
 * - Selects the optimal strike (`smallest strike ppem >= targetPx`, or highest available strike).
 */
class CbdtCblcEmojiDecoder(
    private val maxCacheBytes: Int = DEFAULT_CACHE_BYTES
) {
    data class DecodedEmojiGlyph(
        val bitmap: Bitmap,
        val strikePpem: Int,
        val widthPx: Int,
        val heightPx: Int,
        val bearingX: Int,
        val bearingY: Int,
        val advancePx: Int
    )

    data class CacheStats(
        val hitCount: Long,
        val missCount: Long,
        val memoryBytes: Int,
        val maxBytes: Int,
        val entryCount: Int,
        val lastRequestedPx: Int,
        val lastRenderedPx: Int,
        val lastDecodeMs: Double,
        val avgDecodeMs: Double
    )

    private data class GlyphCacheKey(
        val fontId: String,
        val strikePpem: Int,
        val glyphId: Int
    )

    private data class CachedEntry(
        val glyph: DecodedEmojiGlyph,
        val byteCount: Int
    )

    private sealed interface CmapLookup {
        fun lookupGlyphId(codePoint: Int): Int

        class Format12(
            private val startChars: LongArray,
            private val endChars: LongArray,
            private val startGlyphs: LongArray
        ) : CmapLookup {
            override fun lookupGlyphId(codePoint: Int): Int {
                val cp = codePoint.toLong() and 0xFFFFFFFFL
                var lo = 0
                var hi = startChars.size - 1
                while (lo <= hi) {
                    val mid = (lo + hi) ushr 1
                    val s = startChars[mid]
                    val e = endChars[mid]
                    when {
                        cp < s -> hi = mid - 1
                        cp > e -> lo = mid + 1
                        else -> return (startGlyphs[mid] + (cp - s)).toInt()
                    }
                }
                return 0
            }
        }

        class Format4(
            private val subtableBytes: ByteArray
        ) : CmapLookup {
            private val segCount: Int = if (subtableBytes.size >= 14) readUInt16(subtableBytes, 6) / 2 else 0
            private val endCodesOff: Int = 14
            private val startCodesOff: Int = endCodesOff + segCount * 2 + 2
            private val idDeltaOff: Int = startCodesOff + segCount * 2
            private val idRangeOffsetOff: Int = idDeltaOff + segCount * 2

            override fun lookupGlyphId(codePoint: Int): Int {
                if (codePoint !in 0..0xFFFF || segCount <= 0) return 0
                if (idRangeOffsetOff + segCount * 2 > subtableBytes.size) return 0

                var lo = 0
                var hi = segCount - 1
                while (lo <= hi) {
                    val mid = (lo + hi) ushr 1
                    val endCode = readUInt16(subtableBytes, endCodesOff + mid * 2)
                    if (codePoint > endCode) {
                        lo = mid + 1
                    } else {
                        val startCode = readUInt16(subtableBytes, startCodesOff + mid * 2)
                        if (codePoint < startCode) {
                            hi = mid - 1
                        } else {
                            if (startCode == 0xFFFF && endCode == 0xFFFF) return 0
                            val idDelta = readInt16(subtableBytes, idDeltaOff + mid * 2)
                            val rangeOffsetPos = idRangeOffsetOff + mid * 2
                            val idRangeOffset = readUInt16(subtableBytes, rangeOffsetPos)
                            return if (idRangeOffset == 0) {
                                (codePoint + idDelta) and 0xFFFF
                            } else {
                                val glyphPos = rangeOffsetPos + idRangeOffset + 2 * (codePoint - startCode)
                                if (glyphPos + 2 > subtableBytes.size) return 0
                                val gid = readUInt16(subtableBytes, glyphPos)
                                if (gid == 0) 0 else (gid + idDelta) and 0xFFFF
                            }
                        }
                    }
                }
                return 0
            }
        }
    }

    private data class GlyphMetricsMeta(
        val height: Int,
        val width: Int,
        val bearingX: Int,
        val bearingY: Int,
        val advance: Int
    )

    private sealed interface IndexSubTable {
        val firstGlyphIndex: Int
        val lastGlyphIndex: Int
        val imageFormat: Int
        val imageDataOffset: Long

        fun locate(glyphId: Int): Pair<Long, Long>? // relOffsetInCbdt to length
        fun sharedMetrics(): GlyphMetricsMeta? = null

        class Format1Or3(
            override val firstGlyphIndex: Int,
            override val lastGlyphIndex: Int,
            override val imageFormat: Int,
            override val imageDataOffset: Long,
            private val offsets: LongArray
        ) : IndexSubTable {
            override fun locate(glyphId: Int): Pair<Long, Long>? {
                val idx = glyphId - firstGlyphIndex
                if (idx < 0 || idx + 1 >= offsets.size) return null
                val s = offsets[idx]
                val e = offsets[idx + 1]
                val len = e - s
                if (len <= 0L) return null
                return (imageDataOffset + s) to len
            }
        }

        class Format2Or5(
            override val firstGlyphIndex: Int,
            override val lastGlyphIndex: Int,
            override val imageFormat: Int,
            override val imageDataOffset: Long,
            private val imageSize: Long,
            private val metrics: GlyphMetricsMeta?,
            private val sortedGlyphIds: IntArray? // null for format 2, non-null for format 5
        ) : IndexSubTable {
            override fun locate(glyphId: Int): Pair<Long, Long>? {
                if (imageSize <= 0L) return null
                val slot = if (sortedGlyphIds == null) {
                    if (glyphId !in firstGlyphIndex..lastGlyphIndex) return null
                    glyphId - firstGlyphIndex
                } else {
                    val found = sortedGlyphIds.binarySearch(glyphId)
                    if (found < 0) return null
                    found
                }
                return (imageDataOffset + slot.toLong() * imageSize) to imageSize
            }

            override fun sharedMetrics(): GlyphMetricsMeta? = metrics
        }

        class Format4(
            override val firstGlyphIndex: Int,
            override val lastGlyphIndex: Int,
            override val imageFormat: Int,
            override val imageDataOffset: Long,
            private val glyphIds: IntArray,
            private val offsets: IntArray // length = glyphIds.size + 1
        ) : IndexSubTable {
            override fun locate(glyphId: Int): Pair<Long, Long>? {
                val idx = glyphIds.binarySearch(glyphId)
                if (idx < 0 || idx + 1 >= offsets.size) return null
                val len = (offsets[idx + 1] - offsets[idx]).toLong()
                if (len <= 0L) return null
                return (imageDataOffset + offsets[idx].toLong()) to len
            }
        }
    }

    private class StrikeIndex(
        val ppem: Int,
        val startGlyphIndex: Int,
        val endGlyphIndex: Int,
        private val subTables: List<IndexSubTable>
    ) {
        fun locateGlyph(glyphId: Int): Pair<IndexSubTable, Pair<Long, Long>>? {
            if (glyphId !in startGlyphIndex..endGlyphIndex || subTables.isEmpty()) return null
            var lo = 0
            var hi = subTables.size - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val sub = subTables[mid]
                when {
                    glyphId < sub.firstGlyphIndex -> hi = mid - 1
                    glyphId > sub.lastGlyphIndex -> lo = mid + 1
                    else -> {
                        val loc = sub.locate(glyphId) ?: return null
                        return sub to loc
                    }
                }
            }
            return null
        }
    }

    private class ParsedCbdtFontIndex(
        val filePath: String,
        val fileLength: Long,
        val cmapLookup: CmapLookup,
        val cbdtOffset: Long,
        val cbdtLength: Long,
        val strikes: List<StrikeIndex> // sorted ascending by ppem
    ) {
        fun selectStrike(targetPx: Int): StrikeIndex? {
            if (strikes.isEmpty()) return null
            val desired = targetPx.coerceAtLeast(1)
            for (s in strikes) {
                if (s.ppem >= desired) return s
            }
            return strikes.last()
        }
    }

    private val bitmapCache = object : LruCache<GlyphCacheKey, CachedEntry>(maxCacheBytes) {
        override fun sizeOf(key: GlyphCacheKey, value: CachedEntry): Int = value.byteCount
    }

    private val fontIndexCache = object : LruCache<String, ParsedCbdtFontIndex>(12) {}
    private val failedFonts = ConcurrentHashMap<String, String>()
    private val fontLocks = ConcurrentHashMap<String, Any>()

    @Volatile private var cacheHits = 0L
    @Volatile private var cacheMisses = 0L
    @Volatile private var lastRequestedPx = 0
    @Volatile private var lastRenderedPx = 0
    @Volatile private var lastDecodeMs = 0.0
    @Volatile private var totalDecodeMs = 0.0
    @Volatile private var decodeCount = 0L

    fun evictFont(fontId: String) {
        fontIndexCache.remove(fontId)
        failedFonts.remove(fontId)
        fontLocks.remove(fontId)
        bitmapCache.snapshot().keys.filter { it.fontId == fontId }.forEach { bitmapCache.remove(it) }
    }

    fun clearAll() {
        fontIndexCache.evictAll()
        bitmapCache.evictAll()
        failedFonts.clear()
        fontLocks.clear()
    }

    fun getCacheStats(): CacheStats = CacheStats(
        hitCount = cacheHits,
        missCount = cacheMisses,
        memoryBytes = bitmapCache.size(),
        maxBytes = maxCacheBytes,
        entryCount = bitmapCache.snapshot().size,
        lastRequestedPx = lastRequestedPx,
        lastRenderedPx = lastRenderedPx,
        lastDecodeMs = lastDecodeMs,
        avgDecodeMs = if (decodeCount > 0) totalDecodeMs / decodeCount else 0.0
    )

    fun hasGlyphForCluster(
        fontId: String,
        fontFilePath: String,
        cluster: String
    ): Boolean {
        val codePoint = extractSingleEmojiCodePoint(cluster) ?: return false
        val index = getOrParseFontIndex(fontId, fontFilePath) ?: return false
        val glyphId = index.cmapLookup.lookupGlyphId(codePoint)
        if (glyphId <= 0) return false
        return index.strikes.any { it.locateGlyph(glyphId) != null }
    }

    /**
     * Resolves whether [cluster] is a single Unicode emoji scalar (optionally followed by VS16/VS15)
     * that maps cleanly to a bitmap glyph inside [fontFilePath], and returns the decoded PNG glyph at
     * its optimal native CBDT strike resolution. Multi-codepoint ZWJ/flag ligatures return null so
     * HarfBuzz/Skia ligature shaping handles them cleanly via typeface fallback.
     */
    fun getOrDecodeEmojiCluster(
        fontId: String,
        fontFilePath: String,
        cluster: String,
        targetPx: Int
    ): DecodedEmojiGlyph? {
        val codePoint = extractSingleEmojiCodePoint(cluster) ?: return null
        return getOrDecodeCodePoint(
            fontId = fontId,
            fontFilePath = fontFilePath,
            codePoint = codePoint,
            targetPx = targetPx
        )
    }

    fun getOrDecodeCodePoint(
        fontId: String,
        fontFilePath: String,
        codePoint: Int,
        targetPx: Int
    ): DecodedEmojiGlyph? {
        val index = getOrParseFontIndex(fontId, fontFilePath) ?: return null
        val glyphId = index.cmapLookup.lookupGlyphId(codePoint)
        if (glyphId <= 0) return null

        val strike = index.selectStrike(targetPx) ?: return null
        val clampedReq = targetPx.coerceAtLeast(1)
        lastRequestedPx = clampedReq

        val key = GlyphCacheKey(fontId, strike.ppem, glyphId)
        bitmapCache.get(key)?.let { cached ->
            if (!cached.glyph.bitmap.isRecycled) {
                cacheHits++
                lastRenderedPx = cached.glyph.strikePpem
                return cached.glyph
            } else {
                bitmapCache.remove(key)
            }
        }

        // Cache miss -> read PNG payload from CBDT via RandomAccessFile
        val startNs = System.nanoTime()
        val (subTable, loc) = strike.locateGlyph(glyphId) ?: return null
        val relStart = loc.first
        val payloadLen = loc.second
        if (relStart < 0L || payloadLen <= 4L || relStart + payloadLen > index.cbdtLength) {
            return null
        }

        val lock = fontLocks.computeIfAbsent(fontId) { Any() }
        val decoded = synchronized(lock) {
            bitmapCache.get(key)?.let { secondCheck ->
                if (!secondCheck.glyph.bitmap.isRecycled) {
                    cacheHits++
                    lastRenderedPx = secondCheck.glyph.strikePpem
                    return@synchronized secondCheck.glyph
                }
            }

            cacheMisses++
            val file = File(index.filePath)
            if (!file.exists()) return@synchronized null

            val rawSlice = ByteArray(payloadLen.toInt().coerceAtMost(8 * 1024 * 1024))
            try {
                RandomAccessFile(file, "r").use { raf ->
                    raf.seek(index.cbdtOffset + relStart)
                    raf.readFully(rawSlice)
                }
            } catch (_: Throwable) {
                return@synchronized null
            }

            decodeCbdtPayload(
                slice = rawSlice,
                imageFormat = subTable.imageFormat,
                strikePpem = strike.ppem,
                sharedMetrics = subTable.sharedMetrics()
            )
        } ?: return null

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        lastDecodeMs = elapsedMs
        totalDecodeMs += elapsedMs
        decodeCount++
        lastRenderedPx = decoded.strikePpem

        val byteCount = decoded.bitmap.allocationByteCount.coerceAtLeast(decoded.widthPx * decoded.heightPx * 4)
        bitmapCache.put(key, CachedEntry(decoded, byteCount))
        return decoded
    }

    private fun decodeCbdtPayload(
        slice: ByteArray,
        imageFormat: Int,
        strikePpem: Int,
        sharedMetrics: GlyphMetricsMeta?
    ): DecodedEmojiGlyph? {
        var meta: GlyphMetricsMeta? = sharedMetrics
        val pngOffset: Int
        val pngLen: Int

        when (imageFormat) {
            17 -> {
                if (slice.size < 9) return null
                meta = GlyphMetricsMeta(
                    height = slice[0].toInt() and 0xFF,
                    width = slice[1].toInt() and 0xFF,
                    bearingX = slice[2].toInt(),
                    bearingY = slice[3].toInt(),
                    advance = slice[4].toInt() and 0xFF
                )
                val len = readUInt32(slice, 5).toInt()
                if (len <= 8 || 9 + len > slice.size) return null
                pngOffset = 9
                pngLen = len
            }
            18 -> {
                if (slice.size < 12) return null
                meta = GlyphMetricsMeta(
                    height = slice[0].toInt() and 0xFF,
                    width = slice[1].toInt() and 0xFF,
                    bearingX = slice[2].toInt(),
                    bearingY = slice[3].toInt(),
                    advance = slice[4].toInt() and 0xFF
                )
                val len = readUInt32(slice, 8).toInt()
                if (len <= 8 || 12 + len > slice.size) return null
                pngOffset = 12
                pngLen = len
            }
            19 -> {
                if (slice.size < 4) return null
                val len = readUInt32(slice, 0).toInt()
                if (len <= 8 || 4 + len > slice.size) return null
                pngOffset = 4
                pngLen = len
            }
            else -> return null
        }

        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPremultiplied = true
            inScaled = false
            inMutable = false
        }
        val bmp = try {
            BitmapFactory.decodeByteArray(slice, pngOffset, pngLen, opts)
        } catch (_: Throwable) {
            null
        } ?: return null

        val w = bmp.width.coerceAtLeast(meta?.width ?: 1)
        val h = bmp.height.coerceAtLeast(meta?.height ?: 1)
        return DecodedEmojiGlyph(
            bitmap = bmp,
            strikePpem = strikePpem,
            widthPx = w,
            heightPx = h,
            bearingX = meta?.bearingX ?: 0,
            bearingY = meta?.bearingY ?: h,
            advancePx = (meta?.advance ?: w).coerceAtLeast(1)
        )
    }

    private fun getOrParseFontIndex(fontId: String, fontFilePath: String): ParsedCbdtFontIndex? {
        fontIndexCache.get(fontId)?.let { cached ->
            if (cached.filePath == fontFilePath) return cached
        }
        if (failedFonts[fontId] == fontFilePath) return null

        val lock = fontLocks.computeIfAbsent(fontId) { Any() }
        return synchronized(lock) {
            fontIndexCache.get(fontId)?.let { second ->
                if (second.filePath == fontFilePath) return@synchronized second
            }
            val parsed = runCatching { parseFontIndexFromFile(fontFilePath) }.getOrNull()
            if (parsed != null) {
                fontIndexCache.put(fontId, parsed)
            } else {
                failedFonts[fontId] = fontFilePath
            }
            parsed
        }
    }

    private fun parseFontIndexFromFile(fontFilePath: String): ParsedCbdtFontIndex? {
        val file = File(fontFilePath)
        val fileLen = file.length()
        if (!file.exists() || fileLen < 32L) return null

        RandomAccessFile(file, "r").use { raf ->
            val head16 = ByteArray(16)
            raf.seek(0L)
            raf.readFully(head16)
            val magic = String(head16, 0, 4, StandardCharsets.US_ASCII)
            val sfntOffset = when (magic) {
                "ttcf" -> {
                    val numFonts = readUInt32(head16, 8)
                    val firstOff = readUInt32(head16, 12)
                    if (numFonts <= 0L || firstOff < 0L || firstOff + 12L > fileLen) return null
                    firstOff
                }
                else -> {
                    val sfntTag = readUInt32(head16, 0)
                    val valid = sfntTag == 0x00010000L || magic == "OTTO" || magic == "true" || magic == "typ1"
                    if (!valid) return null
                    0L
                }
            }

            if (sfntOffset + 12L > fileLen) return null
            val sfntHeader = ByteArray(12)
            raf.seek(sfntOffset)
            raf.readFully(sfntHeader)
            val numTables = readUInt16(sfntHeader, 4)
            if (numTables <= 0 || numTables > 256 || sfntOffset + 12L + numTables * 16L > fileLen) return null

            val dir = ByteArray(numTables * 16)
            raf.readFully(dir)
            val tables = HashMap<String, Pair<Long, Long>>(numTables)
            for (i in 0 until numTables) {
                val base = i * 16
                val tag = String(dir, base, 4, StandardCharsets.US_ASCII)
                val off = readUInt32(dir, base + 8)
                val len = readUInt32(dir, base + 12)
                if (off >= 0L && len >= 0L && off + len <= fileLen) {
                    tables[tag] = off to len
                }
            }

            val cmapEntry = tables["cmap"] ?: return null
            val cblcEntry = tables["CBLC"] ?: return null
            val cbdtEntry = tables["CBDT"] ?: return null

            if (cmapEntry.second <= 4L || cmapEntry.second > MAX_META_TABLE_BYTES) return null
            if (cblcEntry.second <= 8L || cblcEntry.second > MAX_META_TABLE_BYTES) return null

            val cmapBytes = ByteArray(cmapEntry.second.toInt())
            raf.seek(cmapEntry.first)
            raf.readFully(cmapBytes)
            val cmapLookup = parseBestCmapSubtable(cmapBytes) ?: return null

            val cblcBytes = ByteArray(cblcEntry.second.toInt())
            raf.seek(cblcEntry.first)
            raf.readFully(cblcBytes)
            val strikes = parseCblcStrikes(cblcBytes)
            if (strikes.isEmpty()) return null

            return ParsedCbdtFontIndex(
                filePath = fontFilePath,
                fileLength = fileLen,
                cmapLookup = cmapLookup,
                cbdtOffset = cbdtEntry.first,
                cbdtLength = cbdtEntry.second,
                strikes = strikes
            )
        }
    }

    private fun parseBestCmapSubtable(cmap: ByteArray): CmapLookup? {
        if (cmap.size < 4) return null
        val numTables = readUInt16(cmap, 2)
        var bestFormat12Off = -1
        var bestFormat12Score = -1
        var bestFormat4Off = -1
        var bestFormat4Score = -1

        for (i in 0 until numTables) {
            val rec = 4 + i * 8
            if (rec + 8 > cmap.size) break
            val platformId = readUInt16(cmap, rec)
            val encodingId = readUInt16(cmap, rec + 2)
            val subOff = readUInt32(cmap, rec + 4).toInt()
            if (subOff < 4 || subOff + 4 > cmap.size) continue
            val format = readUInt16(cmap, subOff)
            if (format == 12) {
                val score = when {
                    platformId == 3 && encodingId == 10 -> 100
                    platformId == 0 && (encodingId == 4 || encodingId == 6) -> 90
                    platformId == 0 -> 80
                    else -> 50
                }
                if (score > bestFormat12Score) {
                    bestFormat12Score = score
                    bestFormat12Off = subOff
                }
            } else if (format == 4) {
                val score = when {
                    platformId == 3 && encodingId == 1 -> 100
                    platformId == 0 && encodingId == 3 -> 90
                    platformId == 0 -> 80
                    else -> 50
                }
                if (score > bestFormat4Score) {
                    bestFormat4Score = score
                    bestFormat4Off = subOff
                }
            }
        }

        if (bestFormat12Off >= 0 && bestFormat12Off + 16 <= cmap.size) {
            val numGroups = readUInt32(cmap, bestFormat12Off + 12).toInt().coerceIn(0, 100_000)
            val startChars = LongArray(numGroups)
            val endChars = LongArray(numGroups)
            val startGlyphs = LongArray(numGroups)
            var validGroups = 0
            for (g in 0 until numGroups) {
                val off = bestFormat12Off + 16 + g * 12
                if (off + 12 > cmap.size) break
                startChars[validGroups] = readUInt32(cmap, off)
                endChars[validGroups] = readUInt32(cmap, off + 4)
                startGlyphs[validGroups] = readUInt32(cmap, off + 8)
                validGroups++
            }
            if (validGroups > 0) {
                return if (validGroups == numGroups) {
                    CmapLookup.Format12(startChars, endChars, startGlyphs)
                } else {
                    CmapLookup.Format12(
                        startChars.copyOf(validGroups),
                        endChars.copyOf(validGroups),
                        startGlyphs.copyOf(validGroups)
                    )
                }
            }
        }

        if (bestFormat4Off >= 0 && bestFormat4Off + 14 <= cmap.size) {
            val subLen = readUInt16(cmap, bestFormat4Off + 2)
            val end = minOf(cmap.size, bestFormat4Off + subLen)
            if (end - bestFormat4Off >= 14) {
                return CmapLookup.Format4(cmap.copyOfRange(bestFormat4Off, end))
            }
        }
        return null
    }

    private fun parseCblcStrikes(cblc: ByteArray): List<StrikeIndex> {
        if (cblc.size < 8) return emptyList()
        val numSizes = readUInt32(cblc, 4).toInt().coerceIn(0, 64)
        val out = ArrayList<StrikeIndex>(numSizes)

        for (i in 0 until numSizes) {
            val recOff = 8 + i * 48
            if (recOff + 48 > cblc.size) break
            val arrayOff = readUInt32(cblc, recOff).toInt()
            val numSubTables = readUInt32(cblc, recOff + 8).toInt().coerceIn(0, 4096)
            val startGlyph = readUInt16(cblc, recOff + 40)
            val endGlyph = readUInt16(cblc, recOff + 42)
            val ppemX = cblc[recOff + 44].toInt() and 0xFF
            val ppemY = cblc[recOff + 45].toInt() and 0xFF
            val ppem = maxOf(ppemX, ppemY)
            if (ppem <= 0 || arrayOff < 8 || arrayOff + numSubTables * 8 > cblc.size) continue

            val subTables = ArrayList<IndexSubTable>(numSubTables)
            for (j in 0 until numSubTables) {
                val entryOff = arrayOff + j * 8
                val firstG = readUInt16(cblc, entryOff)
                val lastG = readUInt16(cblc, entryOff + 2)
                val addOff = readUInt32(cblc, entryOff + 4).toInt()
                val subOff = arrayOff + addOff
                if (lastG < firstG || subOff < 8 || subOff + 8 > cblc.size) continue

                val indexFormat = readUInt16(cblc, subOff)
                val imageFormat = readUInt16(cblc, subOff + 2)
                val imageDataOffset = readUInt32(cblc, subOff + 4)

                val parsedSub: IndexSubTable? = when (indexFormat) {
                    1 -> {
                        val count = lastG - firstG + 2
                        val arrOff = subOff + 8
                        if (arrOff + count * 4 <= cblc.size) {
                            val offs = LongArray(count) { k -> readUInt32(cblc, arrOff + k * 4) }
                            IndexSubTable.Format1Or3(firstG, lastG, imageFormat, imageDataOffset, offs)
                        } else null
                    }
                    2 -> {
                        if (subOff + 20 <= cblc.size) {
                            val imgSize = readUInt32(cblc, subOff + 8)
                            val metrics = readBigMetrics(cblc, subOff + 12)
                            IndexSubTable.Format2Or5(firstG, lastG, imageFormat, imageDataOffset, imgSize, metrics, null)
                        } else null
                    }
                    3 -> {
                        val count = lastG - firstG + 2
                        val arrOff = subOff + 8
                        if (arrOff + count * 2 <= cblc.size) {
                            val offs = LongArray(count) { k -> readUInt16(cblc, arrOff + k * 2).toLong() }
                            IndexSubTable.Format1Or3(firstG, lastG, imageFormat, imageDataOffset, offs)
                        } else null
                    }
                    4 -> {
                        if (subOff + 12 <= cblc.size) {
                            val numGlyphs = readUInt32(cblc, subOff + 8).toInt().coerceIn(0, 65535)
                            val pairCount = numGlyphs + 1
                            val arrOff = subOff + 12
                            if (arrOff + pairCount * 4 <= cblc.size) {
                                val gids = IntArray(numGlyphs)
                                val offs = IntArray(pairCount)
                                for (k in 0 until numGlyphs) {
                                    gids[k] = readUInt16(cblc, arrOff + k * 4)
                                    offs[k] = readUInt16(cblc, arrOff + k * 4 + 2)
                                }
                                offs[numGlyphs] = readUInt16(cblc, arrOff + numGlyphs * 4 + 2)
                                IndexSubTable.Format4(firstG, lastG, imageFormat, imageDataOffset, gids, offs)
                            } else null
                        } else null
                    }
                    5 -> {
                        if (subOff + 24 <= cblc.size) {
                            val imgSize = readUInt32(cblc, subOff + 8)
                            val metrics = readBigMetrics(cblc, subOff + 12)
                            val numGlyphs = readUInt32(cblc, subOff + 20).toInt().coerceIn(0, 65535)
                            val arrOff = subOff + 24
                            if (arrOff + numGlyphs * 2 <= cblc.size) {
                                val gids = IntArray(numGlyphs) { k -> readUInt16(cblc, arrOff + k * 2) }
                                IndexSubTable.Format2Or5(firstG, lastG, imageFormat, imageDataOffset, imgSize, metrics, gids)
                            } else null
                        } else null
                    }
                    else -> null
                }
                if (parsedSub != null) {
                    subTables.add(parsedSub)
                }
            }
            if (subTables.isNotEmpty()) {
                subTables.sortBy { it.firstGlyphIndex }
                out.add(StrikeIndex(ppem, startGlyph, endGlyph, subTables))
            }
        }

        out.sortBy { it.ppem }
        return out
    }

    private fun readBigMetrics(bytes: ByteArray, off: Int): GlyphMetricsMeta = GlyphMetricsMeta(
        height = bytes[off].toInt() and 0xFF,
        width = bytes[off + 1].toInt() and 0xFF,
        bearingX = bytes[off + 2].toInt(),
        bearingY = bytes[off + 3].toInt(),
        advance = bytes[off + 4].toInt() and 0xFF
    )

    companion object {
        private const val DEFAULT_CACHE_BYTES = 24 * 1024 * 1024
        private const val MAX_META_TABLE_BYTES = 16L * 1024L * 1024L

        /**
         * Returns the primary Unicode code point if [cluster] represents a single emoji
         * (with optional trailing variation selector `U+FE0F` / `U+FE0E`), or null if it is a
         * multi-emoji ZWJ/skin-tone/keycap/regional-indicator sequence that needs full shaping.
         */
        fun extractSingleEmojiCodePoint(cluster: String): Int? {
            if (cluster.isEmpty()) return null
            val firstCp = cluster.codePointAt(0)
            val firstLen = Character.charCount(firstCp)
            if (firstLen == cluster.length) return firstCp
            val secondCp = cluster.codePointAt(firstLen)
            val secondLen = Character.charCount(secondCp)
            if (firstLen + secondLen == cluster.length && (secondCp == 0xFE0F || secondCp == 0xFE0E)) {
                return firstCp
            }
            return null
        }

        private fun readUInt16(bytes: ByteArray, off: Int): Int {
            return ((bytes[off].toInt() and 0xFF) shl 8) or (bytes[off + 1].toInt() and 0xFF)
        }

        private fun readInt16(bytes: ByteArray, off: Int): Int {
            val u = readUInt16(bytes, off)
            return if (u >= 0x8000) u - 0x10000 else u
        }

        private fun readUInt32(bytes: ByteArray, off: Int): Long {
            return ((bytes[off].toLong() and 0xFF) shl 24) or
                ((bytes[off + 1].toLong() and 0xFF) shl 16) or
                ((bytes[off + 2].toLong() and 0xFF) shl 8) or
                (bytes[off + 3].toLong() and 0xFF)
        }
    }
}
