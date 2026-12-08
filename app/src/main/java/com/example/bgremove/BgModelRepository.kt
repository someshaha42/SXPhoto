package com.example.bgremove

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.UUID
import java.util.zip.ZipInputStream

class BgModelRepository(private val context: Context) {

    private val modelsDir = File(context.filesDir, "onnx_models")
    private val registryFile = File(modelsDir, "registry.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    private val _models = MutableStateFlow<List<OnnxModelMetadata>>(emptyList())
    val models: StateFlow<List<OnnxModelMetadata>> = _models.asStateFlow()

    private val directLock = Any()
    private val directModels = mutableListOf<OnnxModelMetadata>()

    companion object {
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val MAX_ZIP_ENTRIES = 5000

        private val COMPANION_WEIGHT_EXTENSIONS = setOf(
            "data", "onnx_data", "bin", "weights", "safetensors", "pb", "ort"
        )
        private val IGNORED_NON_MODEL_EXTENSIONS = setOf(
            "txt", "md", "json", "yaml", "yml", "py", "sh", "bat",
            "png", "jpg", "jpeg", "webp", "svg", "gif", "bmp", "pdf",
            "xml", "html", "css", "js", "csv", "log", "license"
        )
        private val SHARDED_DATA_REGEX = Regex(".*\\.(data|onnx_data|weights|bin)[._-]?\\d+$")
    }

    suspend fun initialize() = withContext(Dispatchers.IO) {
        refreshModels()
    }

    fun refreshModels(): List<OnnxModelMetadata> {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        val persisted = loadRegistry().filter { meta ->
            !meta.isDirectReference &&
                meta.filePath.isNotBlank() &&
                File(meta.filePath).let { it.exists() && it.length() > 16L }
        }.distinctBy { it.id }

        val activeDirect = synchronized(directLock) {
            directModels.retainAll { meta ->
                meta.filePath.isNotBlank() && File(meta.filePath).let { it.exists() && it.isFile && it.canRead() && it.length() > 16L }
            }
            directModels.toList()
        }

        val persistedPaths = persisted.mapNotNull { runCatching { File(it.filePath).canonicalPath }.getOrNull() }.toSet()
        val filteredDirect = activeDirect.filter { meta ->
            val canon = runCatching { File(meta.filePath).canonicalPath }.getOrElse { meta.filePath }
            canon !in persistedPaths
        }

        val combined = (filteredDirect + persisted).distinctBy { it.id }
        _models.value = combined
        return combined
    }

    suspend fun importFromUris(uris: List<Uri>): ImportModelsResult = withContext(Dispatchers.IO) {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        val imported = mutableListOf<OnnxModelMetadata>()
        var skipped = 0
        var lastError: String? = null

        val batchDir = File(modelsDir, ".staging_${UUID.randomUUID()}")
        val batchOnnxFiles = mutableListOf<File>()
        var batchHasCompanionData = false

        try {
            for (uri in uris) {
                val displayName = resolveDisplayName(uri) ?: "model_${UUID.randomUUID()}.onnx"
                val lower = displayName.lowercase()
                try {
                    val rawStream = context.contentResolver.openInputStream(uri)
                    if (rawStream == null) {
                        skipped++
                        continue
                    }
                    rawStream.use { stream ->
                        val pb = PushbackInputStream(BufferedInputStream(stream, STREAM_BUFFER_BYTES), 8)
                        val header = ByteArray(4)
                        val readCount = readUpTo(pb, header)
                        if (readCount > 0) {
                            pb.unread(header, 0, readCount)
                        }
                        val hasZipSig = readCount >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
                        val isZip = lower.endsWith(".zip") || hasZipSig

                        if (isZip) {
                            val outcome = importZipStream(pb, displayName)
                            imported.addAll(outcome.imported)
                            skipped += outcome.skippedCount
                            if (outcome.errorMessage != null) lastError = outcome.errorMessage
                        } else {
                            if (!batchDir.exists()) batchDir.mkdirs()
                            val safeName = sanitizeFileName(displayName)
                            val targetFile = File(batchDir, safeName)
                            val bytesWritten = streamToFile(pb, targetFile)
                            if (bytesWritten <= 16L) {
                                runCatching { targetFile.delete() }
                                skipped++
                            } else if (lower.endsWith(".onnx")) {
                                batchOnnxFiles.add(targetFile)
                            } else if (isCompanionWeightFile(lower)) {
                                batchHasCompanionData = true
                            } else if (isIgnoredNonModelFile(lower)) {
                                runCatching { targetFile.delete() }
                                skipped++
                            } else {
                                // Keep unrecognized non-empty single model file only if it parses as a valid ONNX header
                                val renamed = File(batchDir, "$safeName.onnx")
                                if (targetFile.renameTo(renamed)) {
                                    batchOnnxFiles.add(renamed)
                                } else {
                                    batchOnnxFiles.add(targetFile)
                                }
                            }
                        }
                    }
                } catch (t: Throwable) {
                    lastError = t.message ?: "Failed to import $displayName"
                    skipped++
                }
            }

            // Finalize non-ZIP files selected in this batch without duplicating multi-GB files
            if (batchOnnxFiles.isNotEmpty()) {
                if (batchHasCompanionData) {
                    val folderName = sanitizeFileName(
                        batchOnnxFiles.first().nameWithoutExtension + "_" + UUID.randomUUID().toString().take(6)
                    )
                    val bundleDir = File(modelsDir, folderName)
                    if (bundleDir.exists()) bundleDir.deleteRecursively()
                    if (!batchDir.renameTo(bundleDir)) {
                        batchDir.copyRecursively(bundleDir, overwrite = true)
                        batchDir.deleteRecursively()
                    }
                    for (stagedOnnx in batchOnnxFiles) {
                        val finalOnnx = File(bundleDir, stagedOnnx.name)
                        if (finalOnnx.exists() && finalOnnx.length() > 16L) {
                            imported.add(DynamicOnnxEngine.inspectModelFileLightweight(finalOnnx))
                        } else {
                            skipped++
                        }
                    }
                } else {
                    for (stagedOnnx in batchOnnxFiles) {
                        val destFile = File(modelsDir, stagedOnnx.name)
                        moveFileOverwrite(stagedOnnx, destFile)
                        if (destFile.exists() && destFile.length() > 16L) {
                            imported.add(DynamicOnnxEngine.inspectModelFileLightweight(destFile))
                        } else {
                            runCatching { destFile.delete() }
                            skipped++
                        }
                    }
                }
            } else if (batchHasCompanionData) {
                lastError = "Selected weight data file(s) without a matching .onnx model."
                skipped++
            }
        } finally {
            if (batchDir.exists()) {
                runCatching { batchDir.deleteRecursively() }
            }
        }

        persistImported(imported)
        refreshModels()
        ImportModelsResult(
            imported = imported,
            skippedCount = skipped,
            errorMessage = if (imported.isEmpty()) lastError else null
        )
    }

    fun importZipFileDirectly(zipFile: File): ImportModelsResult {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        val outcome = BufferedInputStream(FileInputStream(zipFile), STREAM_BUFFER_BYTES).use { bis ->
            importZipStream(bis, zipFile.name)
        }
        persistImported(outcome.imported)
        if (outcome.imported.isNotEmpty()) {
            refreshModels()
        }
        return outcome
    }

    private fun importZipStream(input: InputStream, archiveName: String): ImportModelsResult {
        val imported = mutableListOf<OnnxModelMetadata>()
        var skipped = 0
        var errorMsg: String? = null

        val archiveStem = sanitizeFileName(archiveName.substringBeforeLast('.').ifBlank { "onnx_bundle" })
        val bundleDir = File(modelsDir, "${archiveStem}_${UUID.randomUUID().toString().take(8)}").apply {
            mkdirs()
        }
        val canonicalRoot = bundleDir.canonicalPath
        val extractedOnnxFiles = mutableListOf<File>()

        try {
            var entriesSeen = 0
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            ZipInputStream(BufferedInputStream(input, STREAM_BUFFER_BYTES)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    entriesSeen++
                    if (entriesSeen > MAX_ZIP_ENTRIES) {
                        throw IllegalStateException("ZIP archive exceeds $MAX_ZIP_ENTRIES entries limit.")
                    }
                    val entryName = entry.name.replace('\\', '/').trimStart('/')
                    if (entryName.isBlank() || entryName.startsWith("__MACOSX/") || entryName.contains("/._")) {
                        skipped++
                        continue
                    }
                    val lower = entryName.lowercase()
                    val isOnnx = lower.endsWith(".onnx")
                    val isCompanion = !isOnnx && isCompanionWeightFile(lower)
                    if (!isOnnx && !isCompanion) {
                        skipped++
                        continue
                    }

                    val targetFile = File(bundleDir, entryName)
                    if (!targetFile.canonicalPath.startsWith(canonicalRoot + File.separator)) {
                        throw SecurityException("Blocked unsafe ZIP path: $entryName")
                    }
                    targetFile.parentFile?.mkdirs()

                    FileOutputStream(targetFile).use { fos ->
                        var entryBytes = 0L
                        while (true) {
                            val r = zis.read(buffer)
                            if (r <= 0) break
                            fos.write(buffer, 0, r)
                            entryBytes += r
                        }
                    }

                    if (targetFile.length() <= 16L) {
                        runCatching { targetFile.delete() }
                        skipped++
                    } else if (isOnnx) {
                        extractedOnnxFiles.add(targetFile)
                    }
                }
            }

            for (onnxFile in extractedOnnxFiles) {
                imported.add(DynamicOnnxEngine.inspectModelFileLightweight(onnxFile))
            }
        } catch (t: Throwable) {
            errorMsg = t.message ?: "Failed to extract ONNX models from ZIP"
        } finally {
            if (imported.isEmpty()) {
                runCatching { bundleDir.deleteRecursively() }
            }
        }

        return ImportModelsResult(imported = imported, skippedCount = skipped, errorMessage = errorMsg)
    }

    suspend fun importSingleOnnxFromPathOrUri(
        filePath: String?,
        contentUriString: String?,
        displayName: String
    ): ImportModelsResult = withContext(Dispatchers.IO) {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        val sourceFile = filePath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
        val sourceUri = contentUriString?.let { Uri.parse(it) }

        if (sourceFile == null && sourceUri == null) {
            return@withContext ImportModelsResult(
                imported = emptyList(),
                skippedCount = 1,
                errorMessage = "Cannot open $displayName."
            )
        }

        val safeName = sanitizeFileName(displayName)
        if (!safeName.lowercase().endsWith(".onnx")) {
            return@withContext ImportModelsResult(
                imported = emptyList(),
                skippedCount = 1,
                errorMessage = "Selected file is not an .onnx model: $displayName"
            )
        }

        // Check for companion external weight files (.onnx.data, .data, etc.) in the same folder
        val stem = safeName.removeSuffix(".onnx").removeSuffix(".ONNX")
        val localCompanions = sourceFile?.parentFile?.listFiles()?.filter { sibling ->
            sibling.isFile && sibling.absolutePath != sourceFile.absolutePath &&
                isCompanionWeightFile(sibling.name.lowercase()) &&
                (sibling.name.startsWith(stem, ignoreCase = true) || sibling.name.lowercase().endsWith(".onnx.data"))
        }.orEmpty()

        val importedMeta: OnnxModelMetadata
        if (localCompanions.isNotEmpty() && sourceFile != null) {
            val bundleDir = allocateUniqueBundleDir(stem)
            val destOnnx = File(bundleDir, safeName)
            copyFileStreaming(sourceFile, destOnnx)
            for (companion in localCompanions) {
                copyFileStreaming(companion, File(bundleDir, companion.name))
            }
            if (!destOnnx.exists() || destOnnx.length() <= 16L) {
                runCatching { bundleDir.deleteRecursively() }
                return@withContext ImportModelsResult(
                    imported = emptyList(),
                    skippedCount = 1,
                    errorMessage = "Model file $displayName is empty or invalid."
                )
            }
            importedMeta = DynamicOnnxEngine.inspectModelFileLightweight(destOnnx)
        } else {
            val destFile = allocateUniqueModelFile(safeName)
            if (sourceFile != null) {
                copyFileStreaming(sourceFile, destFile)
            } else {
                val opened = context.contentResolver.openInputStream(sourceUri!!)
                    ?: return@withContext ImportModelsResult(
                        imported = emptyList(),
                        skippedCount = 1,
                        errorMessage = "Cannot open $displayName."
                    )
                opened.use { stream ->
                    streamToFile(stream, destFile)
                }
            }
            if (!destFile.exists() || destFile.length() <= 16L) {
                runCatching { destFile.delete() }
                return@withContext ImportModelsResult(
                    imported = emptyList(),
                    skippedCount = 1,
                    errorMessage = "Model file $displayName is empty or invalid."
                )
            }
            importedMeta = DynamicOnnxEngine.inspectModelFileLightweight(destFile)
        }

        persistImported(listOf(importedMeta))
        refreshModels()
        ImportModelsResult(imported = listOf(importedMeta), skippedCount = 0)
    }

    suspend fun importExtractedModelDirectory(
        extractedRoot: File,
        archiveDisplayName: String
    ): ImportModelsResult = withContext(Dispatchers.IO) {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        val onnxFiles = extractedRoot.walkTopDown()
            .filter { it.isFile && it.extension.equals("onnx", ignoreCase = true) && it.length() > 16L }
            .toList()
        if (onnxFiles.isEmpty()) {
            return@withContext ImportModelsResult(
                imported = emptyList(),
                skippedCount = 1,
                errorMessage = "No .onnx models found inside $archiveDisplayName."
            )
        }

        val archiveStem = sanitizeFileName(archiveDisplayName.substringBeforeLast('.').ifBlank { "onnx_bundle" })
        val bundleDir = allocateUniqueBundleDir(archiveStem)
        if (!extractedRoot.renameTo(bundleDir)) {
            extractedRoot.copyRecursively(bundleDir, overwrite = false)
            runCatching { extractedRoot.deleteRecursively() }
        }

        val finalOnnxFiles = bundleDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("onnx", ignoreCase = true) && it.length() > 16L }
            .toList()

        if (finalOnnxFiles.isEmpty()) {
            runCatching { bundleDir.deleteRecursively() }
            return@withContext ImportModelsResult(
                imported = emptyList(),
                skippedCount = 1,
                errorMessage = "Failed to finalize extracted ONNX files from $archiveDisplayName."
            )
        }

        val imported = finalOnnxFiles.map { file ->
            DynamicOnnxEngine.inspectModelFileLightweight(file)
        }
        persistImported(imported)
        refreshModels()
        ImportModelsResult(imported = imported, skippedCount = 0)
    }

    /**
     * Registers an ONNX model directly from its original device path (or ephemeral cache extraction)
     * without copying files into context.filesDir/onnx_models or saving to registry.json.
     */
    suspend fun registerDirectOnnxFromFile(
        modelFile: File,
        displayName: String = modelFile.name
    ): ImportModelsResult = withContext(Dispatchers.IO) {
        if (!modelFile.exists() || !modelFile.isFile || !modelFile.canRead() || modelFile.length() <= 16L) {
            return@withContext ImportModelsResult(
                imported = emptyList(),
                skippedCount = 1,
                errorMessage = "Not available in device"
            )
        }
        val canonical = runCatching { modelFile.canonicalPath }.getOrElse { modelFile.absolutePath }
        val directId = "direct:${canonical.hashCode().toUInt().toString(16)}_${sanitizeFileName(displayName)}"
        val meta = DynamicOnnxEngine.inspectModelFileLightweight(
            file = modelFile,
            existingId = directId
        ).copy(
            displayName = displayName,
            isDirectReference = true
        )
        val validation = DynamicOnnxEngine.validateModelBeforeSession(modelFile, meta)
        if (!validation.isValid) {
            return@withContext ImportModelsResult(
                imported = emptyList(),
                skippedCount = 1,
                errorMessage = validation.errorMessage ?: "Invalid ONNX model '$displayName'."
            )
        }

        synchronized(directLock) {
            directModels.removeAll { existing ->
                val existingCanon = runCatching { File(existing.filePath).canonicalPath }.getOrElse { existing.filePath }
                existing.id == meta.id || existingCanon == canonical
            }
            directModels.add(0, meta)
        }
        refreshModels()
        ImportModelsResult(imported = listOf(meta), skippedCount = 0)
    }

    /**
     * Resolves a content:// Uri to its direct device path if readable, or streams only into an
     * ephemeral cache directory (never into filesDir/onnx_models) when scoped storage blocks raw path access.
     */
    suspend fun registerDirectOnnxFromUri(
        uri: Uri,
        displayName: String,
        ephemeralCacheDir: File
    ): ImportModelsResult = withContext(Dispatchers.IO) {
        val resolvedPath = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(@Suppress("DEPRECATION") android.provider.MediaStore.MediaColumns.DATA),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(@Suppress("DEPRECATION") android.provider.MediaStore.MediaColumns.DATA)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()

        if (!resolvedPath.isNullOrBlank()) {
            val directFile = File(resolvedPath)
            if (directFile.exists() && directFile.isFile && directFile.canRead() && directFile.length() > 16L) {
                return@withContext registerDirectOnnxFromFile(directFile, displayName)
            }
        }

        val safeName = sanitizeFileName(displayName)
        ephemeralCacheDir.mkdirs()
        val stagedFile = File(ephemeralCacheDir, safeName)
        val opened = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
            ?: return@withContext ImportModelsResult(
                imported = emptyList(),
                skippedCount = 1,
                errorMessage = "Not available in device"
            )
        opened.use { input ->
            streamToFile(input, stagedFile)
        }
        if (!stagedFile.exists() || stagedFile.length() <= 16L) {
            runCatching { stagedFile.delete() }
            return@withContext ImportModelsResult(
                imported = emptyList(),
                skippedCount = 1,
                errorMessage = "Not available in device"
            )
        }
        registerDirectOnnxFromFile(stagedFile, displayName)
    }

    private fun allocateUniqueModelFile(safeName: String): File {
        val candidate = File(modelsDir, safeName)
        if (!candidate.exists()) return candidate
        val stem = safeName.substringBeforeLast('.')
        val ext = safeName.substringAfterLast('.', "onnx")
        var idx = 2
        while (true) {
            val next = File(modelsDir, "${stem}_$idx.$ext")
            if (!next.exists()) return next
            idx++
        }
    }

    private fun allocateUniqueBundleDir(stem: String): File {
        val dir = File(modelsDir, "${sanitizeFileName(stem)}_${UUID.randomUUID().toString().take(8)}")
        dir.mkdirs()
        return dir
    }

    private fun copyFileStreaming(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        val tmp = File(dst.parentFile, ".tmp_${UUID.randomUUID()}_${dst.name}")
        FileInputStream(src).use { input ->
            FileOutputStream(tmp).use { output ->
                input.copyTo(output, bufferSize = STREAM_BUFFER_BYTES)
            }
        }
        if (!tmp.renameTo(dst)) {
            tmp.copyTo(dst, overwrite = false)
            runCatching { tmp.delete() }
        }
    }

    private fun isCompanionWeightFile(lowerName: String): Boolean {
        if (lowerName.endsWith(".onnx.data") || lowerName.endsWith(".onnx_data")) return true
        if (SHARDED_DATA_REGEX.matches(lowerName)) return true
        val ext = lowerName.substringAfterLast('.', "")
        return ext in COMPANION_WEIGHT_EXTENSIONS
    }

    private fun isIgnoredNonModelFile(lowerName: String): Boolean {
        val ext = lowerName.substringAfterLast('.', "")
        return ext in IGNORED_NON_MODEL_EXTENSIONS
    }

    private fun persistImported(imported: List<OnnxModelMetadata>) {
        val persistedItems = imported.filter { !it.isDirectReference }
        if (persistedItems.isEmpty()) return
        val current = loadRegistry().filter { meta ->
            !meta.isDirectReference && meta.filePath.isNotBlank() && File(meta.filePath).exists()
        }.toMutableList()
        for (item in persistedItems) {
            val resolvedItem = if (current.any { it.id == item.id && it.filePath != item.filePath }) {
                item.copy(id = "imported:${File(item.filePath).name}_${UUID.randomUUID().toString().take(4)}")
            } else {
                item
            }
            current.removeAll { it.id == resolvedItem.id && it.filePath == resolvedItem.filePath }
            current.add(0, resolvedItem)
        }
        saveRegistry(current)
    }

    suspend fun updateNormalization(modelId: String, mode: OnnxNormalizationMode) = withContext(Dispatchers.IO) {
        synchronized(directLock) {
            for (i in directModels.indices) {
                if (directModels[i].id == modelId) {
                    directModels[i] = directModels[i].copy(normalization = mode)
                }
            }
        }
        val current = loadRegistry().map { meta ->
            if (meta.id == modelId) meta.copy(normalization = mode) else meta
        }
        saveRegistry(current)
        refreshModels()
    }

    suspend fun updateResolvedDimensions(modelId: String, width: Int, height: Int) = withContext(Dispatchers.IO) {
        if (width <= 0 || height <= 0) return@withContext
        fun applyDims(meta: OnnxModelMetadata): OnnxModelMetadata {
            val layout = if (meta.isNhwc) "NHWC" else "NCHW"
            val dtype = when {
                meta.isFloat16 -> " FP16"
                meta.isUint8 -> " U8"
                else -> ""
            }
            val colorTag = if (meta.isBgr) " BGR" else ""
            return meta.copy(
                inputWidth = width,
                inputHeight = height,
                inputSpecSummary = "${width}×${height} $layout$dtype$colorTag"
            )
        }
        synchronized(directLock) {
            for (i in directModels.indices) {
                if (directModels[i].id == modelId) {
                    directModels[i] = applyDims(directModels[i])
                }
            }
        }
        val current = loadRegistry().map { meta ->
            if (meta.id == modelId) applyDims(meta) else meta
        }
        saveRegistry(current)
        refreshModels()
    }

    suspend fun updatePreferredProvider(modelId: String, provider: String) = withContext(Dispatchers.IO) {
        synchronized(directLock) {
            for (i in directModels.indices) {
                if (directModels[i].id == modelId) {
                    directModels[i] = directModels[i].copy(preferredProvider = provider)
                }
            }
        }
        val current = loadRegistry().map { meta ->
            if (meta.id == modelId) meta.copy(preferredProvider = provider) else meta
        }
        saveRegistry(current)
        refreshModels()
    }

    suspend fun deleteImportedModel(modelId: String): Boolean = withContext(Dispatchers.IO) {
        val removedDirect = synchronized(directLock) {
            directModels.removeAll { it.id == modelId }
        }
        val current = loadRegistry().toMutableList()
        val target = current.firstOrNull { it.id == modelId }
        if (target != null) {
            current.removeAll { it.id == modelId }
            if (!target.isDirectReference) {
                deleteModelFiles(File(target.filePath), current)
            }
            saveRegistry(current)
        } else if (!removedDirect) {
            return@withContext false
        }
        refreshModels()
        true
    }

    private fun deleteModelFiles(modelFile: File, remainingModels: List<OnnxModelMetadata>) {
        runCatching {
            val modelsCanonical = modelsDir.canonicalPath
            val fileCanonical = modelFile.canonicalPath
            if (!fileCanonical.startsWith(modelsCanonical + File.separator)) {
                return@runCatching
            }
            val parent = modelFile.parentFile
            if (parent != null && parent.canonicalPath != modelsCanonical && parent.canonicalPath.startsWith(modelsCanonical + File.separator)) {
                val otherUsesSameFolder = remainingModels.any { other ->
                    val otherParent = runCatching { File(other.filePath).parentFile?.canonicalPath }.getOrNull()
                    otherParent == parent.canonicalPath
                }
                if (!otherUsesSameFolder) {
                    parent.deleteRecursively()
                    return@runCatching
                }
            }
            modelFile.delete()
        }
    }

    private fun loadRegistry(): List<OnnxModelMetadata> {
        if (!registryFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<OnnxModelMetadata>>(registryFile.readText())
        }.getOrDefault(emptyList())
    }

    private fun saveRegistry(list: List<OnnxModelMetadata>) {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        runCatching {
            registryFile.writeText(json.encodeToString(list))
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.lastPathSegment
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun readUpTo(input: InputStream, dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val r = input.read(dest, total, dest.size - total)
            if (r <= 0) break
            total += r
        }
        return total
    }

    private fun streamToFile(input: InputStream, dest: File): Long {
        dest.parentFile?.mkdirs()
        val buf = ByteArray(STREAM_BUFFER_BYTES)
        var total = 0L
        FileOutputStream(dest).use { out ->
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                out.write(buf, 0, r)
                total += r
            }
        }
        return total
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/\\u0000-\\u001F:*?\"<>|]"), "_").trim()
        return if (cleaned.isBlank() || cleaned == "." || cleaned == "..") "model_${UUID.randomUUID()}.onnx" else cleaned
    }

    private fun moveFileOverwrite(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        if (dst.exists()) dst.delete()
        if (src.renameTo(dst)) return
        val tmp = File(dst.parentFile, "${dst.name}.tmp")
        FileInputStream(src).use { input ->
            FileOutputStream(tmp).use { output ->
                input.copyTo(output, bufferSize = STREAM_BUFFER_BYTES)
            }
        }
        if (dst.exists()) dst.delete()
        if (!tmp.renameTo(dst)) {
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
        }
        src.delete()
    }
}
