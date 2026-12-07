package com.example.importer

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import java.io.File
import java.nio.file.Files
import java.util.Locale

data class UniversalStorageSnapshot(
    val archives: List<ImportableFileItem> = emptyList(),
    val fonts: List<ImportableFileItem> = emptyList(),
    val onnxModels: List<ImportableFileItem> = emptyList(),
    val isAllFilesAccessGranted: Boolean = false,
    val grantedSafFolderCount: Int = 0
)

data class IncrementalScanResult(
    val allItems: List<ImportableFileItem> = emptyList(),
    val newlyAddedItems: List<ImportableFileItem> = emptyList(),
    val isAllFilesAccessGranted: Boolean = false,
    val scannedDirs: Int = 0,
    val skippedDirs: Int = 0
)

/**
 * Device-wide direct shared-storage scanner (`MANAGE_EXTERNAL_STORAGE` + `java.io.File`) and
 * recursive directory browser.
 *
 * Always starts discovery from the Primary Shared Storage root directory plus all accessible
 * secondary shared storage volumes (independent of any currently selected folder or SAF URI).
 * Handles inaccessible directories, permission errors, symbolic links, and unavailable volumes
 * safely without terminating discovery, and deduplicates by canonical path and media fingerprint.
 *
 * Strictly scans only `.zip`, `.ttf`, and `.onnx` files and is strictly read-only on source storage.
 */
class UniversalStorageBrowser(
    private val context: Context,
    private val allFilesAccessChecker: () -> Boolean = { AllFilesAccessHelper.isAllFilesAccessGranted() },
    private val customRootsProvider: (() -> List<File>)? = null
) {

    @Volatile
    var fullScanCount: Int = 0
        private set

    @Volatile
    var incrementalScanCount: Int = 0
        private set

    @Volatile
    var lastScannedDirCount: Int = 0
        private set

    @Volatile
    var lastSkippedDirCount: Int = 0
        private set

    companion object {
        private const val MAX_SCAN_DEPTH = 32
        private val ARCHIVE_EXTS = ImportableFileKind.ALL_ARCHIVE_EXTENSIONS
        private val FONT_EXTS = ImportableFileKind.STRICT_FONT_EXTENSIONS
        private val MODEL_EXTS = ImportableFileKind.MODEL_EXTENSIONS
        private val ALL_SUPPORTED_EXTS = ARCHIVE_EXTS + FONT_EXTS + MODEL_EXTS
        private val SKIP_SYSTEM_DIRS = setOf(".thumbnails", ".trash", ".trashed", "lost.dir")
        private val PROTECTED_ANDROID_SUBDIRS = setOf("data", "obb")
    }

    fun buildSnapshotFromItems(
        items: List<ImportableFileItem>,
        sortOrder: ArchiveSortOrder,
        importContext: UniversalImportContext,
        isAllFilesAccessGranted: Boolean = customRootsProvider != null || allFilesAccessChecker()
    ): UniversalStorageSnapshot {
        val comparator = itemComparator(sortOrder)
        val filtered = items.filter { item ->
            ImportableFileKind.fromFileName(item.displayName) != null
        }
        val archives = filtered.filter { it.kind == ImportableFileKind.ARCHIVE_ZIP }.sortedWith(comparator)
        val fonts = if (importContext == UniversalImportContext.MODELS_ONLY) {
            emptyList()
        } else {
            filtered.filter { it.kind == ImportableFileKind.FONT_TTF }.sortedWith(comparator)
        }
        val onnxModels = if (importContext == UniversalImportContext.FONTS_ONLY) {
            emptyList()
        } else {
            filtered.filter { it.kind == ImportableFileKind.MODEL_ONNX }.sortedWith(comparator)
        }
        return UniversalStorageSnapshot(
            archives = archives,
            fonts = fonts,
            onnxModels = onnxModels,
            isAllFilesAccessGranted = isAllFilesAccessGranted,
            grantedSafFolderCount = 0
        )
    }

    suspend fun scanInitialAndSave(
        historyRepository: UniversalScanHistoryRepository
    ): IncrementalScanResult {
        fullScanCount++
        val now = System.currentTimeMillis()
        val allFilesGranted = customRootsProvider != null || allFilesAccessChecker()
        val collectedById = LinkedHashMap<String, ImportableFileItem>()
        val visitedCanonicalDirs = HashSet<String>()
        val seenCanonicalPaths = HashSet<String>()
        val recordedWatermarks = mutableListOf<ScanDirectoryWatermarkEntity>()

        for (volumeRoot in resolveStorageRoots(allFilesGranted)) {
            collectFilesRecursive(
                dir = volumeRoot.file,
                displayPrefix = volumeRoot.label,
                allowedExts = ALL_SUPPORTED_EXTS,
                depth = 0,
                visitedCanonicalDirs = visitedCanonicalDirs,
                seenCanonicalFiles = seenCanonicalPaths,
                out = collectedById,
                watermarkOut = recordedWatermarks,
                scanTimestampMillis = now
            )
        }

        var maxMediaSec = 0L
        if (customRootsProvider == null && !allFilesGranted) {
            maxMediaSec = queryMediaStoreItems(
                allowedExts = ALL_SUPPORTED_EXTS,
                seenCanonicalPaths = seenCanonicalPaths,
                existingItems = collectedById.values,
                out = collectedById,
                minModifiedSec = 0L
            )
        }

        val mergeResult = historyRepository.mergeDiscoveredItems(
            discovered = collectedById.values.toList(),
            nowMillis = now
        )
        historyRepository.saveDirectoryWatermarks(recordedWatermarks)
        historyRepository.saveScanMetadata(
            ScanMetadataEntity(
                hasCompletedInitialScan = true,
                lastFullScanAtMillis = now,
                lastIncrementalScanAtMillis = now,
                lastMediaStoreModifiedSec = maxMediaSec,
                scannedWithAllFilesAccess = allFilesGranted
            )
        )

        lastScannedDirCount = recordedWatermarks.size
        lastSkippedDirCount = 0

        return IncrementalScanResult(
            allItems = mergeResult.allItems,
            newlyAddedItems = mergeResult.newlyAddedItems,
            isAllFilesAccessGranted = allFilesGranted,
            scannedDirs = recordedWatermarks.size,
            skippedDirs = 0
        )
    }

    suspend fun scanIncrementalAndMerge(
        historyRepository: UniversalScanHistoryRepository
    ): IncrementalScanResult {
        incrementalScanCount++
        val now = System.currentTimeMillis()
        val allFilesGranted = customRootsProvider != null || allFilesAccessChecker()
        val existingItems = historyRepository.loadSavedHistory()
        val watermarks = historyRepository.getDirectoryWatermarks()
        val prevMeta = historyRepository.getScanMetadata()

        if (!prevMeta.hasCompletedInitialScan && watermarks.isEmpty()) {
            return scanInitialAndSave(historyRepository)
        }

        val knownCanonicalFiles = HashSet<String>().apply {
            for (item in existingItems) {
                val path = item.filePath ?: item.id.takeIf { it.startsWith("file:") }?.removePrefix("file:")
                if (!path.isNullOrBlank()) {
                    add(safeCanonicalPath(File(path)))
                }
            }
        }
        val visitedCanonicalDirs = HashSet<String>()
        val newlyDiscovered = LinkedHashMap<String, ImportableFileItem>()
        val updatedWatermarks = LinkedHashMap<String, ScanDirectoryWatermarkEntity>()
        var scannedDirs = 0
        var skippedDirs = 0

        // 1. Check storage roots in case a new volume/root appeared that wasn't tracked yet
        for (volumeRoot in resolveStorageRoots(allFilesGranted)) {
            val rootCanon = safeCanonicalPath(volumeRoot.file)
            if (!watermarks.containsKey(rootCanon) && !visitedCanonicalDirs.contains(rootCanon)) {
                val rootWm = mutableListOf<ScanDirectoryWatermarkEntity>()
                collectFilesRecursive(
                    dir = volumeRoot.file,
                    displayPrefix = volumeRoot.label,
                    allowedExts = ALL_SUPPORTED_EXTS,
                    depth = 0,
                    visitedCanonicalDirs = visitedCanonicalDirs,
                    seenCanonicalFiles = knownCanonicalFiles,
                    out = newlyDiscovered,
                    watermarkOut = rootWm,
                    scanTimestampMillis = now
                )
                scannedDirs += rootWm.size
                rootWm.forEach { updatedWatermarks[it.canonicalDirPath] = it }
            }
        }

        // 2. Incrementally check known directories via directory mtime watermark
        for ((canonDirPath, storedWatermark) in watermarks) {
            if (visitedCanonicalDirs.contains(canonDirPath)) continue
            val dir = File(canonDirPath)
            if (!isAccessibleDirectory(dir)) continue

            val currentStamp = readDirModificationStamp(dir)
            if (currentStamp > 0L && currentStamp == storedWatermark.lastModifiedMillis) {
                skippedDirs++
                continue
            }

            visitedCanonicalDirs.add(canonDirPath)
            scannedDirs++
            val children = safeListFiles(dir)
            if (children != null) {
                for (child in children) {
                    runCatching {
                        val name = child.name
                        if (name.startsWith(".")) return@runCatching
                        if (child.isDirectory) {
                            if (isSymbolicLinkSafe(child) || isRestrictedOrHiddenDir(child)) return@runCatching
                            val subCanon = safeCanonicalPath(child)
                            if (!watermarks.containsKey(subCanon) && !visitedCanonicalDirs.contains(subCanon)) {
                                val nextPrefix = if (storedWatermark.displayPrefix.isBlank()) name else "${storedWatermark.displayPrefix}/$name"
                                val subWatermarks = mutableListOf<ScanDirectoryWatermarkEntity>()
                                collectFilesRecursive(
                                    dir = child,
                                    displayPrefix = nextPrefix,
                                    allowedExts = ALL_SUPPORTED_EXTS,
                                    depth = 1,
                                    visitedCanonicalDirs = visitedCanonicalDirs,
                                    seenCanonicalFiles = knownCanonicalFiles,
                                    out = newlyDiscovered,
                                    watermarkOut = subWatermarks,
                                    scanTimestampMillis = now
                                )
                                scannedDirs += subWatermarks.size
                                subWatermarks.forEach { updatedWatermarks[it.canonicalDirPath] = it }
                            }
                        } else if (child.isFile && child.canRead()) {
                            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                            if (ext !in ALL_SUPPORTED_EXTS) return@runCatching
                            val kind = ImportableFileKind.fromFileName(name) ?: return@runCatching
                            val canonFile = safeCanonicalPath(child)
                            if (!knownCanonicalFiles.add(canonFile)) return@runCatching
                            val key = "file:$canonFile"
                            newlyDiscovered[key] = ImportableFileItem(
                                id = key,
                                displayName = name,
                                kind = kind,
                                sizeBytes = child.length().coerceAtLeast(0L),
                                modifiedAtMillis = child.lastModified().coerceAtLeast(0L),
                                parentDisplayPath = storedWatermark.displayPrefix.ifBlank { "Storage" },
                                filePath = child.absolutePath
                            )
                        }
                    }
                }
            }
            updatedWatermarks[canonDirPath] = storedWatermark.copy(
                lastModifiedMillis = currentStamp,
                scannedAtMillis = now
            )
        }

        // 3. Incremental MediaStore delta check when scoped storage fallback applies
        var maxMediaSec = prevMeta.lastMediaStoreModifiedSec
        if (customRootsProvider == null && !allFilesGranted) {
            val deltaMinSec = (prevMeta.lastMediaStoreModifiedSec - 5L).coerceAtLeast(0L)
            val observedSec = queryMediaStoreItems(
                allowedExts = ALL_SUPPORTED_EXTS,
                seenCanonicalPaths = knownCanonicalFiles,
                existingItems = existingItems + newlyDiscovered.values,
                out = newlyDiscovered,
                minModifiedSec = deltaMinSec
            )
            if (observedSec > maxMediaSec) {
                maxMediaSec = observedSec
            }
        }

        val mergeResult = historyRepository.mergeDiscoveredItems(
            discovered = newlyDiscovered.values.toList(),
            nowMillis = now
        )
        if (updatedWatermarks.isNotEmpty()) {
            historyRepository.saveDirectoryWatermarks(updatedWatermarks.values.toList())
        }
        historyRepository.saveScanMetadata(
            prevMeta.copy(
                hasCompletedInitialScan = true,
                lastIncrementalScanAtMillis = now,
                lastMediaStoreModifiedSec = maxMediaSec,
                scannedWithAllFilesAccess = allFilesGranted
            )
        )

        lastScannedDirCount = scannedDirs
        lastSkippedDirCount = skippedDirs

        return IncrementalScanResult(
            allItems = mergeResult.allItems,
            newlyAddedItems = mergeResult.newlyAddedItems,
            isAllFilesAccessGranted = allFilesGranted,
            scannedDirs = scannedDirs,
            skippedDirs = skippedDirs
        )
    }

    fun scanFlatCollections(
        sortOrder: ArchiveSortOrder,
        importContext: UniversalImportContext
    ): UniversalStorageSnapshot {
        fullScanCount++
        val allFilesGranted = customRootsProvider != null || allFilesAccessChecker()
        val allowedArchives = ARCHIVE_EXTS
        val allowedFonts = if (importContext == UniversalImportContext.MODELS_ONLY) {
            emptySet()
        } else {
            FONT_EXTS
        }
        val allowedModels = if (importContext == UniversalImportContext.FONTS_ONLY) {
            emptySet()
        } else {
            MODEL_EXTS
        }
        val combinedAllowed = allowedArchives + allowedFonts + allowedModels

        val collectedById = LinkedHashMap<String, ImportableFileItem>()
        val visitedCanonicalDirs = HashSet<String>()
        val seenCanonicalPaths = HashSet<String>()

        // 1. Device-wide recursive discovery starting from Primary Shared Storage + other accessible volumes
        for (volumeRoot in resolveStorageRoots(allFilesGranted)) {
            collectFilesRecursive(
                dir = volumeRoot.file,
                displayPrefix = volumeRoot.label,
                allowedExts = combinedAllowed,
                depth = 0,
                visitedCanonicalDirs = visitedCanonicalDirs,
                seenCanonicalFiles = seenCanonicalPaths,
                out = collectedById
            )
        }

        // 2. Fallback MediaStore query when direct All Files Access is not granted (or for non-File indexed items)
        if (customRootsProvider == null && !allFilesGranted) {
            queryMediaStoreItems(
                allowedExts = combinedAllowed,
                seenCanonicalPaths = seenCanonicalPaths,
                existingItems = collectedById.values,
                out = collectedById
            )
        }

        val allItems = collectedById.values.toList()
        val comparator = itemComparator(sortOrder)

        val archives = allItems.filter { it.kind.isArchive }.sortedWith(comparator)
        val fonts = allItems.filter { it.kind.isFont }.sortedWith(comparator)
        val onnxModels = allItems.filter { it.kind.isModel }.sortedWith(comparator)

        return UniversalStorageSnapshot(
            archives = archives,
            fonts = fonts,
            onnxModels = onnxModels,
            isAllFilesAccessGranted = allFilesGranted,
            grantedSafFolderCount = 0
        )
    }

    fun listFileDirectory(
        targetDirectory: ImportableDirectoryNode?,
        breadcrumbs: List<ImportableDirectoryNode>,
        importContext: UniversalImportContext,
        sortOrder: ArchiveSortOrder
    ): FileTabListing {
        val allowedExts = ImportableFileKind.allowedFileTabExtensions(importContext)
        val allFilesGranted = customRootsProvider != null || allFilesAccessChecker()

        if (targetDirectory == null) {
            val rootDirs = mutableListOf<ImportableDirectoryNode>()
            val rootFiles = mutableListOf<ImportableFileItem>()
            val seenDirKeys = HashSet<String>()
            val seenFileKeys = HashSet<String>()
            val relevanceCache = HashMap<String, Boolean>()

            val storageRoots = resolveStorageRoots(allFilesGranted)
            if (storageRoots.size == 1 && customRootsProvider == null) {
                // Single Internal Storage root: expose relevant immediate directories/files directly
                val primary = storageRoots.first()
                listLocalDirChildren(
                    dir = primary.file,
                    parentDisplay = primary.label,
                    allowedExts = allowedExts,
                    relevanceCache = relevanceCache,
                    outDirs = rootDirs,
                    outFiles = rootFiles,
                    seenDirKeys = seenDirKeys,
                    seenFileKeys = seenFileKeys
                )
            } else {
                for (volumeRoot in storageRoots) {
                    val canonical = safeCanonicalPath(volumeRoot.file)
                    val dirKey = "fs:$canonical"
                    if (seenDirKeys.add(dirKey) &&
                        hasRelevantLocalDescendant(volumeRoot.file, allowedExts, 0, HashSet(), relevanceCache)
                    ) {
                        rootDirs.add(
                            ImportableDirectoryNode(
                                id = dirKey,
                                name = volumeRoot.label,
                                displayPath = volumeRoot.label,
                                dirPath = volumeRoot.file.absolutePath
                            )
                        )
                    }
                }
            }

            return FileTabListing(
                currentDirectory = null,
                breadcrumbs = emptyList(),
                directories = rootDirs.sortedBy { it.name.lowercase(Locale.ROOT) },
                files = sortItems(rootFiles, sortOrder)
            )
        }

        val childDirs = mutableListOf<ImportableDirectoryNode>()
        val childFiles = mutableListOf<ImportableFileItem>()
        val seenDirKeys = HashSet<String>()
        val seenFileKeys = HashSet<String>()

        if (targetDirectory.dirPath != null) {
            val dir = File(targetDirectory.dirPath)
            if (isAccessibleDirectory(dir)) {
                listLocalDirChildren(
                    dir = dir,
                    parentDisplay = targetDirectory.displayPath,
                    allowedExts = allowedExts,
                    relevanceCache = HashMap(),
                    outDirs = childDirs,
                    outFiles = childFiles,
                    seenDirKeys = seenDirKeys,
                    seenFileKeys = seenFileKeys
                )
            }
        }

        return FileTabListing(
            currentDirectory = targetDirectory,
            breadcrumbs = breadcrumbs,
            directories = childDirs.sortedBy { it.name.lowercase(Locale.ROOT) },
            files = sortItems(childFiles, sortOrder)
        )
    }

    private data class StorageRootEntry(
        val file: File,
        val label: String,
        val isPrimary: Boolean
    )

    private fun resolveStorageRoots(allFilesGranted: Boolean): List<StorageRootEntry> {
        val candidates = mutableListOf<StorageRootEntry>()
        val customProvider = customRootsProvider
        if (customProvider != null) {
            val customRaw = runCatching { customProvider.invoke() }.getOrElse { emptyList() }
            for (dir in customRaw) {
                if (!isAccessibleDirectory(dir)) continue
                candidates.add(
                    StorageRootEntry(
                        file = dir,
                        label = displayRootLabel(dir, customLabel = null),
                        isPrimary = candidates.isEmpty()
                    )
                )
            }
        } else {
        val primaryStorageDir = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val primaryCanon = primaryStorageDir?.let { safeCanonicalPath(it) }

        if (allFilesGranted) {
            // 1. Primary Shared Storage root directory first
            if (primaryStorageDir != null && isAccessibleDirectory(primaryStorageDir)) {
                candidates.add(
                    StorageRootEntry(
                        file = primaryStorageDir,
                        label = "Internal Storage",
                        isPrimary = true
                    )
                )
            }

            // 2. Discover all mounted shared storage volumes (primary, SD cards, USB OTG, etc.) via StorageManager
            val storageManager = runCatching { context.getSystemService(StorageManager::class.java) }.getOrNull()
            runCatching { storageManager?.storageVolumes }.getOrNull()?.forEach { volume ->
                val state = runCatching { volume.state }.getOrNull()
                if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) {
                    return@forEach
                }
                val dir = runCatching { volume.directory }.getOrNull() ?: return@forEach
                if (!isAccessibleDirectory(dir)) return@forEach
                val isPrim = volume.isPrimary || (primaryCanon != null && safeCanonicalPath(dir) == primaryCanon)
                val desc = runCatching { volume.getDescription(context) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                candidates.add(
                    StorageRootEntry(
                        file = dir,
                        label = if (isPrim) "Internal Storage" else (desc ?: displayRootLabel(dir, customLabel = null)),
                        isPrimary = isPrim
                    )
                )
            }

            // 3. Fallback volume discovery via app-specific external volume prefixes
            runCatching { context.getExternalFilesDirs(null) }.getOrNull()?.forEach { appExtDir ->
                val abs = appExtDir?.absolutePath ?: return@forEach
                val androidMarker = "${File.separator}Android${File.separator}data${File.separator}"
                val idx = abs.indexOf(androidMarker)
                if (idx > 0) {
                    val volRoot = File(abs.substring(0, idx))
                    if (isAccessibleDirectory(volRoot)) {
                        val isPrim = primaryCanon != null && safeCanonicalPath(volRoot) == primaryCanon
                        candidates.add(
                            StorageRootEntry(
                                file = volRoot,
                                label = displayRootLabel(volRoot, customLabel = null),
                                isPrimary = isPrim
                            )
                        )
                    }
                }
            }
        } else {
            // Graceful scoped fallback when All Files Access is denied/revoked
            listOfNotNull(
                runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull(),
                runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS) }.getOrNull(),
                runCatching { context.getExternalFilesDir(null) }.getOrNull()
            ).forEach { dir ->
                if (isAccessibleDirectory(dir)) {
                    candidates.add(
                        StorageRootEntry(
                            file = dir,
                            label = displayRootLabel(dir, customLabel = null),
                            isPrimary = false
                        )
                    )
                }
            }
        }
        }

        // Deduplicate by canonical path, preferring primary label if matched
        val distinctByCanonical = LinkedHashMap<String, StorageRootEntry>()
        for (entry in candidates) {
            val canonical = safeCanonicalPath(entry.file)
            val existing = distinctByCanonical[canonical]
            if (existing == null || (entry.isPrimary && !existing.isPrimary)) {
                distinctByCanonical[canonical] = entry
            }
        }

        // Prune redundant sub-roots if parent root (e.g., /storage/emulated/0) is already included
        val allRoots = distinctByCanonical.entries.toList()
        val kept = mutableListOf<StorageRootEntry>()
        for ((canon, entry) in allRoots) {
            val hasReadableAncestor = allRoots.any { (otherCanon, _) ->
                otherCanon != canon && canon.startsWith(otherCanon.trimEnd(File.separatorChar) + File.separator)
            }
            if (!hasReadableAncestor) {
                kept.add(entry)
            }
        }

        return kept.sortedWith(
            compareByDescending<StorageRootEntry> { it.isPrimary }
                .thenBy { it.label.lowercase(Locale.ROOT) }
        )
    }

    private fun displayRootLabel(dir: File, customLabel: String?): String {
        if (!customLabel.isNullOrBlank()) return customLabel
        val extRootCanon = runCatching { Environment.getExternalStorageDirectory().canonicalPath }.getOrNull()
        val dirCanon = safeCanonicalPath(dir)
        return if (extRootCanon != null && dirCanon == extRootCanon) {
            "Internal Storage"
        } else {
            dir.name.ifBlank { dir.absolutePath }
        }
    }

    private fun listLocalDirChildren(
        dir: File,
        parentDisplay: String,
        allowedExts: Set<String>,
        relevanceCache: HashMap<String, Boolean>,
        outDirs: MutableList<ImportableDirectoryNode>,
        outFiles: MutableList<ImportableFileItem>,
        seenDirKeys: HashSet<String>,
        seenFileKeys: HashSet<String>
    ) {
        val children = safeListFiles(dir) ?: return
        for (child in children) {
            runCatching {
                val name = child.name
                if (name.startsWith(".")) return@runCatching
                if (child.isDirectory) {
                    if (isSymbolicLinkSafe(child)) return@runCatching
                    if (isRestrictedOrHiddenDir(child)) return@runCatching
                    val canonical = safeCanonicalPath(child)
                    val key = "fs:$canonical"
                    if (!seenDirKeys.add(key)) return@runCatching
                    if (hasRelevantLocalDescendant(child, allowedExts, 0, HashSet(), relevanceCache)) {
                        val displayPath = if (parentDisplay.isBlank()) name else "$parentDisplay/$name"
                        outDirs.add(
                            ImportableDirectoryNode(
                                id = key,
                                name = name,
                                displayPath = displayPath,
                                dirPath = child.absolutePath
                            )
                        )
                    } else {
                        seenDirKeys.remove(key)
                    }
                } else if (child.isFile && child.canRead()) {
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (ext !in allowedExts) return@runCatching
                    val kind = ImportableFileKind.fromFileName(name) ?: return@runCatching
                    val canonical = safeCanonicalPath(child)
                    val fileKey = "file:$canonical"
                    if (!seenFileKeys.add(fileKey)) return@runCatching
                    outFiles.add(
                        ImportableFileItem(
                            id = fileKey,
                            displayName = name,
                            kind = kind,
                            sizeBytes = child.length().coerceAtLeast(0L),
                            modifiedAtMillis = child.lastModified().coerceAtLeast(0L),
                            parentDisplayPath = parentDisplay,
                            filePath = child.absolutePath
                        )
                    )
                }
            }
        }
    }

    private fun hasRelevantLocalDescendant(
        dir: File,
        allowedExts: Set<String>,
        depth: Int,
        visited: MutableSet<String>,
        cache: HashMap<String, Boolean>
    ): Boolean {
        if (depth > MAX_SCAN_DEPTH) return false
        val canonical = safeCanonicalPath(dir)
        cache[canonical]?.let { return it }
        if (!visited.add(canonical)) return false

        val children = safeListFiles(dir) ?: return false.also { cache[canonical] = false }
        for (child in children) {
            val foundFile = runCatching {
                val name = child.name
                if (name.startsWith(".")) return@runCatching false
                child.isFile && child.canRead() &&
                    name.substringAfterLast('.', "").lowercase(Locale.ROOT) in allowedExts
            }.getOrDefault(false)
            if (foundFile) {
                cache[canonical] = true
                return true
            }
        }
        for (child in children) {
            val foundSub = runCatching {
                val name = child.name
                if (name.startsWith(".")) return@runCatching false
                if (!child.isDirectory || isSymbolicLinkSafe(child) || isRestrictedOrHiddenDir(child)) {
                    return@runCatching false
                }
                hasRelevantLocalDescendant(child, allowedExts, depth + 1, visited, cache)
            }.getOrDefault(false)
            if (foundSub) {
                cache[canonical] = true
                return true
            }
        }
        cache[canonical] = false
        return false
    }

    private fun collectFilesRecursive(
        dir: File,
        displayPrefix: String,
        allowedExts: Set<String>,
        depth: Int,
        visitedCanonicalDirs: MutableSet<String>,
        seenCanonicalFiles: MutableSet<String>,
        out: LinkedHashMap<String, ImportableFileItem>,
        watermarkOut: MutableList<ScanDirectoryWatermarkEntity>? = null,
        scanTimestampMillis: Long = System.currentTimeMillis()
    ) {
        if (depth > MAX_SCAN_DEPTH) return
        if (depth > 0 && isSymbolicLinkSafe(dir)) return
        val canonicalDir = safeCanonicalPath(dir)
        if (!visitedCanonicalDirs.add(canonicalDir)) return
        val children = safeListFiles(dir) ?: return

        watermarkOut?.add(
            ScanDirectoryWatermarkEntity(
                canonicalDirPath = canonicalDir,
                displayPrefix = displayPrefix.ifBlank { "Storage" },
                lastModifiedMillis = readDirModificationStamp(dir),
                scannedAtMillis = scanTimestampMillis
            )
        )

        for (child in children) {
            runCatching {
                val name = child.name
                if (name.startsWith(".")) return@runCatching
                if (child.isDirectory) {
                    if (isSymbolicLinkSafe(child)) return@runCatching
                    if (isRestrictedOrHiddenDir(child)) return@runCatching
                    val nextPrefix = if (displayPrefix.isBlank()) name else "$displayPrefix/$name"
                    collectFilesRecursive(
                        dir = child,
                        displayPrefix = nextPrefix,
                        allowedExts = allowedExts,
                        depth = depth + 1,
                        visitedCanonicalDirs = visitedCanonicalDirs,
                        seenCanonicalFiles = seenCanonicalFiles,
                        out = out,
                        watermarkOut = watermarkOut,
                        scanTimestampMillis = scanTimestampMillis
                    )
                } else if (child.isFile && child.canRead()) {
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (ext !in allowedExts) return@runCatching
                    val kind = ImportableFileKind.fromFileName(name) ?: return@runCatching
                    val canonicalFile = safeCanonicalPath(child)
                    if (!seenCanonicalFiles.add(canonicalFile)) return@runCatching
                    val key = "file:$canonicalFile"
                    out[key] = ImportableFileItem(
                        id = key,
                        displayName = name,
                        kind = kind,
                        sizeBytes = child.length().coerceAtLeast(0L),
                        modifiedAtMillis = child.lastModified().coerceAtLeast(0L),
                        parentDisplayPath = displayPrefix.ifBlank { "Storage" },
                        filePath = child.absolutePath
                    )
                }
            }
        }
    }

    private fun readDirModificationStamp(dir: File): Long {
        return runCatching {
            val instant = Files.getLastModifiedTime(dir.toPath()).toInstant()
            instant.epochSecond * 1_000_000_000L + instant.nano
        }.getOrElse {
            dir.lastModified().coerceAtLeast(0L) * 1_000_000L
        }
    }

    private fun isAccessibleDirectory(dir: File): Boolean {
        return runCatching {
            dir.exists() && dir.isDirectory && dir.canRead() && dir.listFiles() != null
        }.getOrDefault(false)
    }

    private fun safeListFiles(dir: File): Array<File>? {
        return runCatching { dir.listFiles() }.getOrNull()
    }

    private fun safeCanonicalPath(file: File): String {
        return runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
    }

    private fun isSymbolicLinkSafe(file: File): Boolean {
        return runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)
    }

    private fun isRestrictedOrHiddenDir(dir: File): Boolean {
        val lowerName = dir.name.lowercase(Locale.ROOT)
        if (lowerName in SKIP_SYSTEM_DIRS) return true
        // Skip Android/data and Android/obb system sandboxes, while allowing Android/media and all user directories
        val parentLower = dir.parentFile?.name?.lowercase(Locale.ROOT)
        if (parentLower == "android" && lowerName in PROTECTED_ANDROID_SUBDIRS) return true
        return false
    }

    private fun queryMediaStoreItems(
        allowedExts: Set<String>,
        seenCanonicalPaths: MutableSet<String>,
        existingItems: Collection<ImportableFileItem>,
        out: LinkedHashMap<String, ImportableFileItem>,
        minModifiedSec: Long = 0L
    ): Long {
        if (allowedExts.isEmpty()) return minModifiedSec
        var maxObservedModSec = minModifiedSec
        val uris = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
            }
            add(MediaStore.Files.getContentUri("external"))
        }
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.RELATIVE_PATH,
            @Suppress("DEPRECATION")
            MediaStore.MediaColumns.DATA
        )
        val selection = if (minModifiedSec > 0L) {
            "${MediaStore.MediaColumns.DATE_MODIFIED} >= ?"
        } else {
            null
        }
        val selectionArgs = if (minModifiedSec > 0L) {
            arrayOf(minModifiedSec.toString())
        } else {
            null
        }
        val seenMediaFingerprints = HashSet<String>().apply {
            for (item in existingItems) {
                add("${item.displayName.lowercase(Locale.ROOT)}:${item.sizeBytes}:${item.modifiedAtMillis / 1000L}")
            }
        }
        val seenExistingIds = HashSet<String>().apply {
            for (item in existingItems) {
                add(item.id)
            }
        }
        for (baseUri in uris) {
            runCatching {
                context.contentResolver.query(baseUri, projection, selection, selectionArgs, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    @Suppress("DEPRECATION")
                    val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)

                    while (cursor.moveToNext()) {
                        val rowId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else continue
                        if (name.isNullOrBlank()) continue
                        val modSecVal = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx).coerceAtLeast(0L) else 0L
                        if (modSecVal > maxObservedModSec) maxObservedModSec = modSecVal

                        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        if (ext !in allowedExts) continue
                        val kind = ImportableFileKind.fromFileName(name) ?: continue

                        val dataPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                        if (!dataPath.isNullOrBlank()) {
                            val file = File(dataPath)
                            if (runCatching { file.exists() && file.canRead() }.getOrDefault(false)) {
                                val canon = safeCanonicalPath(file)
                                if (!seenCanonicalPaths.add(canon)) continue
                                val size = file.length().coerceAtLeast(0L)
                                val mod = file.lastModified().coerceAtLeast(0L)
                                val fingerprint = "${name.lowercase(Locale.ROOT)}:$size:${mod / 1000L}"
                                seenMediaFingerprints.add(fingerprint)
                                val relPath = if (relIdx >= 0) cursor.getString(relIdx)?.trimEnd('/') else null
                                out["file:$canon"] = ImportableFileItem(
                                    id = "file:$canon",
                                    displayName = name,
                                    kind = kind,
                                    sizeBytes = size,
                                    modifiedAtMillis = mod,
                                    parentDisplayPath = relPath?.ifBlank { null } ?: file.parentFile?.name ?: "Downloads",
                                    filePath = file.absolutePath
                                )
                                continue
                            }
                        }

                        val contentUri = ContentUris.withAppendedId(baseUri, rowId)
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                        val relPath = if (relIdx >= 0) cursor.getString(relIdx)?.trimEnd('/') else null
                        val fingerprint = "${name.lowercase(Locale.ROOT)}:$size:$modSecVal"
                        val key = "ms:$contentUri"
                        if (seenMediaFingerprints.add(fingerprint) && !seenExistingIds.contains(key) && !out.containsKey(key)) {
                            out[key] = ImportableFileItem(
                                id = key,
                                displayName = name,
                                kind = kind,
                                sizeBytes = size,
                                modifiedAtMillis = modSecVal * 1000L,
                                parentDisplayPath = relPath?.ifBlank { null } ?: "Downloads",
                                contentUriString = contentUri.toString()
                            )
                        }
                    }
                }
            }
        }
        return maxObservedModSec
    }

    private fun itemComparator(sortOrder: ArchiveSortOrder): Comparator<ImportableFileItem> {
        return when (sortOrder) {
            ArchiveSortOrder.NEW -> compareByDescending<ImportableFileItem> { it.modifiedAtMillis }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
            ArchiveSortOrder.OLD -> compareBy<ImportableFileItem> { it.modifiedAtMillis }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
        }
    }

    private fun sortItems(items: List<ImportableFileItem>, sortOrder: ArchiveSortOrder): List<ImportableFileItem> {
        return items.sortedWith(itemComparator(sortOrder))
    }
}
