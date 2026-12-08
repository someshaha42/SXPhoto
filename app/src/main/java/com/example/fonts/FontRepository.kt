package com.example.fonts

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

class FontRepository(
    private val context: Context,
    val renderEngine: FontRenderEngine
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val importedDir = File(context.filesDir, "imported_fonts")
    private val unwrappedDir = File(context.filesDir, "imported_fonts/unwrapped")
    private val registryFile = File(importedDir, "registry.json")
    private val legacyBundledRegistryFile = File(importedDir, "bundled_registry_v3.json")
    private val emojiClassifierMarkerFile = File(importedDir, "emoji_classifier_v2.flag")

    companion object {
        const val SYSTEM_DEFAULT_FONT_ID = "system:default"
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }

    private val historyFile = File(importedDir, "import_history.json")
    private val archiveExtractor = FontArchiveExtractor(context)

    private val _fonts = MutableStateFlow<List<FontMetadata>>(emptyList())
    val fonts: StateFlow<List<FontMetadata>> = _fonts.asStateFlow()

    private val _selectedFontId = MutableStateFlow(SYSTEM_DEFAULT_FONT_ID)
    val selectedFontId: StateFlow<String> = _selectedFontId.asStateFlow()

    private val _importProgress = MutableStateFlow(FontImportProgress())
    val importProgress: StateFlow<FontImportProgress> = _importProgress.asStateFlow()

    private val _importHistory = MutableStateFlow<List<ImportHistoryEntry>>(emptyList())
    val importHistory: StateFlow<List<ImportHistoryEntry>> = _importHistory.asStateFlow()

    private var initialized = false

    suspend fun initialize() = withContext(Dispatchers.IO) {
        if (initialized) return@withContext
        importedDir.mkdirs()
        unwrappedDir.mkdirs()
        if (legacyBundledRegistryFile.exists()) {
            runCatching { legacyBundledRegistryFile.delete() }
        }

        val rawImported = loadImportedRegistry().filter { meta ->
            meta.source == FontSource.IMPORTED &&
                File(meta.storagePath).exists() &&
                (meta.renderablePath == null || File(meta.renderablePath).exists())
        }
        val imported = if (!emojiClassifierMarkerFile.exists() && rawImported.isNotEmpty()) {
            val refreshed = rawImported.map { meta ->
                val targetFile = File(meta.renderablePath ?: meta.storagePath)
                val inspection = TrueTypeTableParser.inspectFile(targetFile, meta.fileName, precomputedSha256 = meta.sha256Hash)
                if (inspection.isValid) {
                    meta.copy(
                        classification = inspection.classification,
                        colorTableType = inspection.colorTableType,
                        hasEmojiCoverage = inspection.hasEmojiCoverage,
                        unicodeCoverageCount = inspection.unicodeCoverageCount,
                        bitmapStrikePpem = inspection.bitmapStrikePpem
                    )
                } else {
                    meta
                }
            }
            saveImportedRegistry(refreshed)
            runCatching { emojiClassifierMarkerFile.writeText("v2") }
            refreshed
        } else {
            if (!emojiClassifierMarkerFile.exists()) {
                runCatching { emojiClassifierMarkerFile.writeText("v2") }
            }
            rawImported
        }
        renderEngine.registerFonts(imported)
        _fonts.value = imported
        _selectedFontId.value = SYSTEM_DEFAULT_FONT_ID

        _importHistory.value = loadHistory()
        initialized = true
    }

    fun selectFont(fontId: String) {
        if (fontId == SYSTEM_DEFAULT_FONT_ID || _fonts.value.any { it.id == fontId }) {
            _selectedFontId.value = fontId
        }
    }

    suspend fun importFontUris(uris: List<Uri>) = withContext(Dispatchers.IO) {
        importAnyFontOrArchiveUris(uris)
    }

    suspend fun importArchiveUri(uri: Uri) = withContext(Dispatchers.IO) {
        val archiveName = queryDisplayName(uri) ?: "fonts_archive.zip"
        _importProgress.value = FontImportProgress(
            isImporting = true,
            currentFile = "Inspecting $archiveName...",
            processed = 0,
            total = 1
        )

        val tempArchive = File(context.cacheDir, "import_src_${UUID.randomUUID()}_$archiveName")
        val results = mutableListOf<FontImportItemResult>()
        val existingHashes = _fonts.value.filter { !it.isDirectReference }.map { it.sha256Hash }.toMutableSet()

        try {
            val copied = streamUriToFile(uri, tempArchive)
            if (copied == null) {
                _importProgress.value = FontImportProgress(
                    isImporting = false,
                    summaryMessage = "Could not open archive $archiveName."
                )
                return@withContext
            }

            archiveExtractor.extractAndProcess(tempArchive, archiveName) { outcome ->
                if (outcome.errorMessage != null && outcome.candidates.isEmpty()) {
                    results.add(
                        FontImportItemResult(
                            archiveName,
                            FontImportStatus.INVALID,
                            outcome.errorMessage
                        )
                    )
                } else {
                    val total = outcome.candidates.size
                    var lastEmitMs = 0L
                    outcome.candidates.forEachIndexed { idx, candidate ->
                        val now = System.currentTimeMillis()
                        if (idx == 0 || idx == total - 1 || now - lastEmitMs >= 100L) {
                            lastEmitMs = now
                            _importProgress.value = _importProgress.value.copy(
                                currentFile = candidate.relativePath,
                                processed = idx,
                                total = total.coerceAtLeast(1)
                            )
                        }
                        val res = validateAndStoreFontFile(
                            sourceFile = candidate.file,
                            originalName = candidate.file.name,
                            existingHashes = existingHashes,
                            moveSourceFile = true
                        )
                        if (res.fontMetadata != null) existingHashes.add(res.fontMetadata.sha256Hash)
                        results.add(res)
                    }
                    if (outcome.skippedNonFonts > 0) {
                        results.add(
                            FontImportItemResult(
                                "${outcome.skippedNonFonts} unrelated file(s)",
                                FontImportStatus.UNSUPPORTED,
                                "Ignored non-font files inside archive."
                            )
                        )
                    }
                }
            }
        } catch (t: Throwable) {
            results.add(
                FontImportItemResult(
                    archiveName,
                    FontImportStatus.INVALID,
                    t.localizedMessage ?: "Failed to import archive."
                )
            )
        } finally {
            runCatching { tempArchive.delete() }
        }

        finalizeImportBatch("Archive: $archiveName", results)
    }

    suspend fun importAnyFontOrArchiveUris(uris: List<Uri>) = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext
        importedDir.mkdirs()
        unwrappedDir.mkdirs()

        _importProgress.value = FontImportProgress(
            isImporting = true,
            currentFile = "Inspecting ${uris.size} selected item(s)...",
            processed = 0,
            total = uris.size
        )

        val results = mutableListOf<FontImportItemResult>()
        val existingHashes = _fonts.value.filter { !it.isDirectReference }.map { it.sha256Hash }.toMutableSet()

        uris.forEachIndexed { idx, uri ->
            val rawName = queryDisplayName(uri) ?: "font_${idx + 1}"
            _importProgress.value = _importProgress.value.copy(
                currentFile = rawName,
                processed = idx,
                total = uris.size.coerceAtLeast(1)
            )

            val safeTmpName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val stagedFile = File(importedDir, "stage_${UUID.randomUUID()}_$safeTmpName")
            try {
                val streamed = streamUriToFile(uri, stagedFile)
                if (streamed == null || streamed.totalBytes <= 0L) {
                    results.add(FontImportItemResult(rawName, FontImportStatus.INVALID, "Could not read selected file."))
                    return@forEachIndexed
                }

                val detectedArchiveExt = detectArchiveExtension(rawName, streamed.headerBytes)
                if (detectedArchiveExt != null) {
                    val effectiveArchiveName = if (rawName.lowercase().endsWith(detectedArchiveExt)) {
                        rawName
                    } else {
                        "$rawName$detectedArchiveExt"
                    }
                    archiveExtractor.extractAndProcess(stagedFile, effectiveArchiveName) { outcome ->
                        if (outcome.errorMessage != null && outcome.candidates.isEmpty()) {
                            results.add(
                                FontImportItemResult(
                                    rawName,
                                    FontImportStatus.INVALID,
                                    outcome.errorMessage
                                )
                            )
                        } else {
                            val total = outcome.candidates.size
                            var lastEmitMs = 0L
                            outcome.candidates.forEachIndexed { cIdx, candidate ->
                                val now = System.currentTimeMillis()
                                if (cIdx == 0 || cIdx == total - 1 || now - lastEmitMs >= 100L) {
                                    lastEmitMs = now
                                    _importProgress.value = _importProgress.value.copy(
                                        currentFile = candidate.relativePath,
                                        processed = cIdx,
                                        total = total.coerceAtLeast(1)
                                    )
                                }
                                val res = validateAndStoreFontFile(
                                    sourceFile = candidate.file,
                                    originalName = candidate.file.name,
                                    existingHashes = existingHashes,
                                    moveSourceFile = true
                                )
                                if (res.fontMetadata != null) existingHashes.add(res.fontMetadata.sha256Hash)
                                results.add(res)
                            }
                            if (outcome.skippedNonFonts > 0) {
                                results.add(
                                    FontImportItemResult(
                                        "${outcome.skippedNonFonts} unrelated file(s)",
                                        FontImportStatus.UNSUPPORTED,
                                        "Ignored non-font files inside archive."
                                    )
                                )
                            }
                        }
                    }
                } else {
                    val res = validateAndStoreFontFile(
                        sourceFile = stagedFile,
                        originalName = rawName,
                        existingHashes = existingHashes,
                        precomputedSha256 = streamed.sha256,
                        moveSourceFile = true
                    )
                    if (res.fontMetadata != null) existingHashes.add(res.fontMetadata.sha256Hash)
                    results.add(res)
                }
            } catch (t: Throwable) {
                results.add(
                    FontImportItemResult(
                        rawName,
                        FontImportStatus.INVALID,
                        t.localizedMessage ?: "Failed to import $rawName"
                    )
                )
            } finally {
                if (stagedFile.exists()) {
                    runCatching { stagedFile.delete() }
                }
            }
        }

        finalizeImportBatch("Unified Import (${uris.size} selected)", results)
    }

    /**
     * Imports local TTF/OTF font files (either copied safely from device storage or moved from
     * extracted archive temp directories) into PixelForge's font directory without overwriting
     * existing fonts or altering original files on device storage.
     */
    suspend fun importLocalFontCandidates(
        candidates: List<Triple<File, String, Boolean>>,
        sourceLabel: String
    ): FontImportProgress = withContext(Dispatchers.IO) {
        importedDir.mkdirs()
        unwrappedDir.mkdirs()
        if (candidates.isEmpty()) {
            val emptyProgress = FontImportProgress(
                isImporting = false,
                summaryMessage = "No .ttf or .otf fonts found to import."
            )
            _importProgress.value = emptyProgress
            return@withContext emptyProgress
        }

        _importProgress.value = FontImportProgress(
            isImporting = true,
            currentFile = candidates.first().second,
            processed = 0,
            total = candidates.size
        )

        val results = mutableListOf<FontImportItemResult>()
        val existingHashes = _fonts.value.filter { !it.isDirectReference }.map { it.sha256Hash }.toMutableSet()
        var lastEmitMs = 0L

        candidates.forEachIndexed { idx, (file, displayName, moveSource) ->
            val ext = displayName.substringAfterLast('.', "").lowercase()
            if (ext != "ttf" && ext != "otf") {
                results.add(
                    FontImportItemResult(
                        fileName = displayName,
                        status = FontImportStatus.UNSUPPORTED,
                        message = "Only .ttf and .otf font files are supported."
                    )
                )
                return@forEachIndexed
            }

            val now = System.currentTimeMillis()
            if (idx == 0 || idx == candidates.lastIndex || now - lastEmitMs >= 100L) {
                lastEmitMs = now
                _importProgress.value = _importProgress.value.copy(
                    currentFile = displayName,
                    processed = idx,
                    total = candidates.size.coerceAtLeast(1)
                )
            }

            val res = validateAndStoreFontFile(
                sourceFile = file,
                originalName = displayName,
                existingHashes = existingHashes,
                moveSourceFile = moveSource
            )
            if (res.fontMetadata != null) {
                existingHashes.add(res.fontMetadata.sha256Hash)
            }
            results.add(res)
        }

        finalizeImportBatch(sourceLabel, results)
        _importProgress.value
    }

    suspend fun importStrictFontUri(uri: Uri, displayName: String): FontImportProgress = withContext(Dispatchers.IO) {
        importedDir.mkdirs()
        unwrappedDir.mkdirs()

        val ext = displayName.substringAfterLast('.', "").lowercase()
        if (ext != "ttf" && ext != "otf") {
            val invalid = FontImportProgress(
                isImporting = false,
                results = listOf(
                    FontImportItemResult(
                        fileName = displayName,
                        status = FontImportStatus.UNSUPPORTED,
                        message = "Only .ttf and .otf font files are supported."
                    )
                ),
                summaryMessage = "Only .ttf and .otf font files are supported."
            )
            _importProgress.value = invalid
            return@withContext invalid
        }

        val safeTmpName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val stagedFile = File(importedDir, "stage_${UUID.randomUUID()}_$safeTmpName")
        try {
            val streamed = streamUriToFile(uri, stagedFile)
            if (streamed == null || streamed.totalBytes <= 0L) {
                val err = FontImportProgress(
                    isImporting = false,
                    summaryMessage = "Could not read font file $displayName."
                )
                _importProgress.value = err
                return@withContext err
            }
            val existingHashes = _fonts.value.filter { !it.isDirectReference }.map { it.sha256Hash }.toHashSet()
            val res = validateAndStoreFontFile(
                sourceFile = stagedFile,
                originalName = displayName,
                existingHashes = existingHashes,
                precomputedSha256 = streamed.sha256,
                moveSourceFile = true
            )
            finalizeImportBatch("Font: $displayName", listOf(res))
            return@withContext _importProgress.value
        } finally {
            if (stagedFile.exists()) {
                runCatching { stagedFile.delete() }
            }
        }
    }

    /**
     * Loads and registers a device-storage font directly from its original path without
     * copying or persisting it into context.filesDir/imported_fonts.
     */
    suspend fun registerDirectFontFromFile(
        sourceFile: File,
        originalName: String
    ): FontImportItemResult = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || !sourceFile.isFile || !sourceFile.canRead() || sourceFile.length() <= 0L) {
            return@withContext FontImportItemResult(originalName, FontImportStatus.INVALID, "Not available in device")
        }
        val sha = runCatching { TrueTypeTableParser.sha256Hex(sourceFile) }.getOrNull()
        if (sha.isNullOrBlank()) {
            return@withContext FontImportItemResult(originalName, FontImportStatus.INVALID, "Not available in device")
        }

        val canonicalSrc = runCatching { sourceFile.canonicalPath }.getOrElse { sourceFile.absolutePath }
        val existingMatch = _fonts.value.firstOrNull { meta ->
            val metaFile = File(meta.storagePath)
            val metaCanon = runCatching { metaFile.canonicalPath }.getOrElse { meta.storagePath }
            (meta.sha256Hash == sha || metaCanon == canonicalSrc) && metaFile.exists() && metaFile.canRead()
        }
        if (existingMatch != null) {
            renderEngine.registerFonts(listOf(existingMatch))
            _selectedFontId.value = existingMatch.id
            return@withContext FontImportItemResult(
                fileName = originalName,
                status = FontImportStatus.IMPORTED,
                message = "Loaded ${existingMatch.displayName} directly",
                fontMetadata = existingMatch
            )
        }

        val inspection = TrueTypeTableParser.inspectFile(
            file = sourceFile,
            fallbackName = originalName,
            unwrappedTargetFile = null,
            precomputedSha256 = sha
        )
        if (!inspection.isValid) {
            return@withContext FontImportItemResult(
                fileName = originalName,
                status = if (inspection.format == FontFormat.WOFF2) FontImportStatus.UNSUPPORTED else FontImportStatus.INVALID,
                message = inspection.errorReason ?: "Invalid or unsupported font."
            )
        }

        val id = "direct:${inspection.sha256.take(12)}_${canonicalSrc.hashCode().toUInt().toString(16)}"
        val summary = buildString {
            append("${inspection.classification.badgeName} • ${inspection.format.label} • ${inspection.glyphCount} glyphs")
            if (inspection.bitmapStrikePpem.isNotEmpty()) {
                append(" • ${inspection.bitmapStrikePpem.max()}px strike")
            }
        }
        val meta = FontMetadata(
            id = id,
            displayName = inspection.displayName,
            fileName = originalName,
            source = FontSource.IMPORTED,
            format = inspection.format,
            classification = inspection.classification,
            colorTableType = inspection.colorTableType,
            tableTags = inspection.tableTags,
            glyphCount = inspection.glyphCount,
            unicodeCoverageCount = inspection.unicodeCoverageCount,
            hasEmojiCoverage = inspection.hasEmojiCoverage,
            bitmapStrikePpem = inspection.bitmapStrikePpem,
            sha256Hash = inspection.sha256,
            fileSizeBytes = sourceFile.length(),
            storagePath = sourceFile.absolutePath,
            renderablePath = sourceFile.absolutePath,
            isDefaultMandatory = false,
            compatibilityWarnings = inspection.warnings,
            isValid = true,
            statusSummary = summary,
            isDirectReference = true
        )

        val current = _fonts.value.filterNot { it.id == meta.id || (it.isDirectReference && it.sha256Hash == meta.sha256Hash) }
        renderEngine.registerFonts(listOf(meta))
        _fonts.value = current + meta
        _selectedFontId.value = meta.id
        FontImportItemResult(
            fileName = originalName,
            status = FontImportStatus.IMPORTED,
            message = "Loaded ${meta.displayName} directly",
            fontMetadata = meta
        )
    }

    /**
     * Direct-loads a font referenced by a content:// Uri without copying into context.filesDir.
     */
    suspend fun registerDirectFontFromUri(
        uri: Uri,
        displayName: String
    ): FontImportItemResult = withContext(Dispatchers.IO) {
        val tempProbe = File(context.cacheDir, "direct_font_probe_${UUID.randomUUID()}.ttf")
        try {
            val stats = streamUriToFile(uri, tempProbe)
                ?: return@withContext FontImportItemResult(displayName, FontImportStatus.INVALID, "Not available in device")
            if (stats.totalBytes <= 0L) {
                return@withContext FontImportItemResult(displayName, FontImportStatus.INVALID, "Not available in device")
            }
            val inspection = TrueTypeTableParser.inspectFile(
                file = tempProbe,
                fallbackName = displayName,
                unwrappedTargetFile = null,
                precomputedSha256 = stats.sha256
            )
            if (!inspection.isValid) {
                return@withContext FontImportItemResult(
                    fileName = displayName,
                    status = FontImportStatus.INVALID,
                    message = inspection.errorReason ?: "Invalid or unsupported font."
                )
            }
            val id = "direct_uri:${inspection.sha256.take(12)}_${uri.toString().hashCode().toUInt().toString(16)}"
            val loadedTypeface = runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    val nativeFont = android.graphics.fonts.Font.Builder(pfd).build()
                    val family = android.graphics.fonts.FontFamily.Builder(nativeFont).build()
                    android.graphics.Typeface.CustomFallbackBuilder(family).build()
                }
            }.getOrNull() ?: runCatching {
                android.graphics.Typeface.createFromFile(tempProbe)
            }.getOrNull()

            if (loadedTypeface != null) {
                renderEngine.registerDirectTypeface(id, loadedTypeface)
            }
            val meta = FontMetadata(
                id = id,
                displayName = inspection.displayName,
                fileName = displayName,
                source = FontSource.IMPORTED,
                format = inspection.format,
                classification = inspection.classification,
                colorTableType = inspection.colorTableType,
                tableTags = inspection.tableTags,
                glyphCount = inspection.glyphCount,
                unicodeCoverageCount = inspection.unicodeCoverageCount,
                hasEmojiCoverage = inspection.hasEmojiCoverage,
                bitmapStrikePpem = inspection.bitmapStrikePpem,
                sha256Hash = inspection.sha256,
                fileSizeBytes = stats.totalBytes,
                storagePath = "",
                renderablePath = null,
                isDefaultMandatory = false,
                compatibilityWarnings = inspection.warnings,
                isValid = true,
                statusSummary = "${inspection.classification.badgeName} • ${inspection.format.label} • ${inspection.glyphCount} glyphs",
                isDirectReference = true
            )
            val current = _fonts.value.filterNot { it.id == meta.id || (it.isDirectReference && it.sha256Hash == meta.sha256Hash) }
            renderEngine.registerFonts(listOf(meta))
            _fonts.value = current + meta
            _selectedFontId.value = meta.id
            FontImportItemResult(
                fileName = displayName,
                status = FontImportStatus.IMPORTED,
                message = "Loaded ${meta.displayName} directly",
                fontMetadata = meta
            )
        } finally {
            runCatching { tempProbe.delete() }
        }
    }

    private data class StreamCopyStats(
        val totalBytes: Long,
        val sha256: String,
        val headerBytes: ByteArray
    )

    private fun streamUriToFile(uri: Uri, destFile: File): StreamCopyStats? {
        destFile.parentFile?.mkdirs()
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        val header = ByteArray(512)
        var headerLen = 0
        var total = 0L

        val opened = context.contentResolver.openInputStream(uri) ?: return null
        opened.use { input ->
            FileOutputStream(destFile).use { out ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    if (headerLen < header.size) {
                        val copyLen = minOf(n, header.size - headerLen)
                        System.arraycopy(buf, 0, header, headerLen, copyLen)
                        headerLen += copyLen
                    }
                    md.update(buf, 0, n)
                    out.write(buf, 0, n)
                    total += n
                }
            }
        }
        val digest = md.digest()
        val hexOut = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hexOut[i * 2] = HEX_CHARS[v ushr 4]
            hexOut[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return StreamCopyStats(
            totalBytes = total,
            sha256 = String(hexOut),
            headerBytes = header.copyOf(headerLen)
        )
    }

    private fun detectArchiveExtension(fileName: String, bytes: ByteArray): String? {
        val lower = fileName.lowercase()
        val knownArchiveExts = listOf(
            ".tar.gz", ".tgz", ".tar.bz2", ".tbz2", ".tar.xz", ".txz",
            ".zip", ".rar", ".7z", ".tar", ".gz", ".gzip", ".bz2", ".bzip2", ".xz"
        )
        knownArchiveExts.firstOrNull { lower.endsWith(it) }?.let { return it }

        if (bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            ((bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()) ||
                (bytes[2] == 0x05.toByte() && bytes[3] == 0x06.toByte()))
        ) {
            return ".zip"
        }
        if (bytes.size >= 4 &&
            bytes[0] == 0x52.toByte() && bytes[1] == 0x61.toByte() &&
            bytes[2] == 0x72.toByte() && bytes[3] == 0x21.toByte()
        ) {
            return ".rar"
        }
        if (bytes.size >= 6 &&
            bytes[0] == 0x37.toByte() && bytes[1] == 0x7A.toByte() &&
            bytes[2] == 0xBC.toByte() && bytes[3] == 0xAF.toByte() &&
            bytes[4] == 0x27.toByte() && bytes[5] == 0x1C.toByte()
        ) {
            return ".7z"
        }
        if (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) {
            return ".gz"
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0x42.toByte() && bytes[1] == 0x5A.toByte() && bytes[2] == 0x68.toByte()
        ) {
            return ".bz2"
        }
        if (bytes.size >= 6 &&
            bytes[0] == 0xFD.toByte() && bytes[1] == 0x37.toByte() &&
            bytes[2] == 0x7A.toByte() && bytes[3] == 0x58.toByte() &&
            bytes[4] == 0x5A.toByte() && bytes[5] == 0x00.toByte()
        ) {
            return ".xz"
        }
        if (bytes.size >= 262 &&
            bytes[257] == 'u'.code.toByte() && bytes[258] == 's'.code.toByte() &&
            bytes[259] == 't'.code.toByte() && bytes[260] == 'a'.code.toByte() &&
            bytes[261] == 'r'.code.toByte()
        ) {
            return ".tar"
        }
        return null
    }

    private fun validateAndStoreFontFile(
        sourceFile: File,
        originalName: String,
        existingHashes: Set<String>,
        precomputedSha256: String? = null,
        moveSourceFile: Boolean = false
    ): FontImportItemResult {
        importedDir.mkdirs()
        unwrappedDir.mkdirs()

        val sha = precomputedSha256 ?: runCatching { TrueTypeTableParser.sha256Hex(sourceFile) }.getOrNull()
        if (sha.isNullOrBlank()) {
            return FontImportItemResult(originalName, FontImportStatus.INVALID, "Could not read font file.")
        }
        if (sha in existingHashes) {
            return FontImportItemResult(
                fileName = originalName,
                status = FontImportStatus.DUPLICATE,
                message = "Already in Font Library ($originalName)."
            )
        }

        val unwrappedCandidate = File(unwrappedDir, "${sha.take(12)}_${UUID.randomUUID().toString().take(6)}.ttf")
        val inspection = TrueTypeTableParser.inspectFile(
            file = sourceFile,
            fallbackName = originalName,
            unwrappedTargetFile = unwrappedCandidate,
            precomputedSha256 = sha
        )
        if (!inspection.isValid) {
            runCatching { unwrappedCandidate.delete() }
            return FontImportItemResult(
                fileName = originalName,
                status = if (inspection.format == FontFormat.WOFF2) FontImportStatus.UNSUPPORTED else FontImportStatus.INVALID,
                message = inspection.errorReason ?: "Invalid or unsupported font."
            )
        }

        val id = "imported:${inspection.sha256.take(12)}_${UUID.randomUUID().toString().take(6)}"
        val safeName = originalName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val storedFile = File(importedDir, "${inspection.sha256.take(12)}_$safeName")
        moveOrCopyStreaming(sourceFile, storedFile, move = moveSourceFile)

        val renderablePath: String = if (inspection.unwrappedSfntFile != null && inspection.unwrappedSfntFile.exists()) {
            val finalUnwrapped = File(unwrappedDir, "${inspection.sha256.take(12)}.ttf")
            if (inspection.unwrappedSfntFile != finalUnwrapped) {
                moveOrCopyStreaming(inspection.unwrappedSfntFile, finalUnwrapped, move = true)
            }
            finalUnwrapped.absolutePath
        } else {
            runCatching { unwrappedCandidate.delete() }
            storedFile.absolutePath
        }

        val summary = buildString {
            append("${inspection.classification.badgeName} • ${inspection.format.label} • ${inspection.glyphCount} glyphs")
            if (inspection.bitmapStrikePpem.isNotEmpty()) {
                append(" • ${inspection.bitmapStrikePpem.max()}px strike")
            }
        }

        val meta = FontMetadata(
            id = id,
            displayName = inspection.displayName,
            fileName = originalName,
            source = FontSource.IMPORTED,
            format = inspection.format,
            classification = inspection.classification,
            colorTableType = inspection.colorTableType,
            tableTags = inspection.tableTags,
            glyphCount = inspection.glyphCount,
            unicodeCoverageCount = inspection.unicodeCoverageCount,
            hasEmojiCoverage = inspection.hasEmojiCoverage,
            bitmapStrikePpem = inspection.bitmapStrikePpem,
            sha256Hash = inspection.sha256,
            fileSizeBytes = storedFile.length(),
            storagePath = storedFile.absolutePath,
            renderablePath = renderablePath,
            isDefaultMandatory = false,
            compatibilityWarnings = inspection.warnings,
            isValid = true,
            statusSummary = summary
        )
        return FontImportItemResult(
            fileName = originalName,
            status = FontImportStatus.IMPORTED,
            message = "Imported ${meta.displayName} (${meta.classification.badgeName})",
            fontMetadata = meta
        )
    }

    private fun moveOrCopyStreaming(src: File, dst: File, move: Boolean) {
        dst.parentFile?.mkdirs()
        if (dst.exists()) dst.delete()
        if (move && src.renameTo(dst)) {
            return
        }
        val buf = ByteArray(64 * 1024)
        FileInputStream(src).use { input ->
            FileOutputStream(dst).use { out ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
        }
        if (move) {
            runCatching { src.delete() }
        }
    }

    private fun finalizeImportBatch(sourceLabel: String, results: List<FontImportItemResult>) {
        val newlyImported = results.mapNotNull { it.fontMetadata }
        if (newlyImported.isNotEmpty()) {
            val newHashes = newlyImported.map { it.sha256Hash }.toSet()
            val current = _fonts.value
                .filterNot { it.isDirectReference && it.sha256Hash in newHashes }
                .toMutableList()
            current.addAll(newlyImported)
            renderEngine.registerFonts(newlyImported)
            _fonts.value = current
            saveImportedRegistry(current.filter { it.source == FontSource.IMPORTED && !it.isDirectReference })
            newlyImported.firstOrNull { !it.hasEmojiAndColorGraphics() }?.let { regularFont ->
                _selectedFontId.value = regularFont.id
            }
        }

        val importedCount = newlyImported.size
        val dupCount = results.count { it.status == FontImportStatus.DUPLICATE }
        val failCount = results.count { it.status == FontImportStatus.INVALID || it.status == FontImportStatus.UNSUPPORTED }

        val entry = ImportHistoryEntry(
            id = UUID.randomUUID().toString(),
            sourceLabel = sourceLabel,
            timestampMillis = System.currentTimeMillis(),
            importedCount = importedCount,
            duplicateCount = dupCount,
            failedCount = failCount,
            details = results.take(12).map { "${it.fileName}: ${it.message}" }
        )
        val updatedHistory = (listOf(entry) + _importHistory.value).take(25)
        _importHistory.value = updatedHistory
        saveHistory(updatedHistory)

        val summary = "Imported: $importedCount • Duplicates skipped: $dupCount • Failed/Ignored: $failCount"
        _importProgress.value = FontImportProgress(
            isImporting = false,
            processed = results.size,
            total = results.size,
            results = results,
            summaryMessage = summary
        )
    }

    fun clearImportProgressMessage() {
        _importProgress.value = FontImportProgress()
    }

    suspend fun deleteImportedFont(fontId: String): Boolean = withContext(Dispatchers.IO) {
        val target = _fonts.value.firstOrNull { it.id == fontId } ?: return@withContext false
        if (target.isDefaultMandatory || target.source == FontSource.BUNDLED) return@withContext false

        if (!target.isDirectReference) {
            val importedCanon = runCatching { importedDir.canonicalPath }.getOrNull()
            val storageCanon = runCatching { File(target.storagePath).canonicalPath }.getOrNull()
            if (importedCanon != null && storageCanon != null && storageCanon.startsWith(importedCanon + File.separator)) {
                runCatching { File(target.storagePath).delete() }
            }
            target.renderablePath?.let { path ->
                val renderCanon = runCatching { File(path).canonicalPath }.getOrNull()
                if (path != target.storagePath && importedCanon != null && renderCanon != null &&
                    renderCanon.startsWith(importedCanon + File.separator)
                ) {
                    runCatching { File(path).delete() }
                }
            }
        }
        renderEngine.evictFont(fontId)

        val remaining = _fonts.value.filterNot { it.id == fontId }
        _fonts.value = remaining
        saveImportedRegistry(remaining.filter { it.source == FontSource.IMPORTED && !it.isDirectReference })
        if (_selectedFontId.value == fontId) {
            _selectedFontId.value = SYSTEM_DEFAULT_FONT_ID
        }
        true
    }

    private fun loadImportedRegistry(): List<FontMetadata> {
        if (!registryFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<FontMetadata>>(registryFile.readText())
        }.getOrElse { emptyList() }
    }

    private fun saveImportedRegistry(imported: List<FontMetadata>) {
        runCatching {
            registryFile.writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(FontMetadata.serializer()), imported))
        }
    }

    private fun loadHistory(): List<ImportHistoryEntry> {
        if (!historyFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<ImportHistoryEntry>>(historyFile.readText())
        }.getOrElse { emptyList() }
    }

    private fun saveHistory(entries: List<ImportHistoryEntry>) {
        runCatching {
            historyFile.writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ImportHistoryEntry.serializer()), entries))
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return queried ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }
}
