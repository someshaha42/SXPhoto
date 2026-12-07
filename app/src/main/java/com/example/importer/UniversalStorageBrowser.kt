package com.example.importer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.util.Locale

data class UniversalStorageSnapshot(
    val archives: List<ImportableFileItem> = emptyList(),
    val fonts: List<ImportableFileItem> = emptyList(),
    val onnxModels: List<ImportableFileItem> = emptyList(),
    val isAllFilesAccessGranted: Boolean = false,
    val grantedSafFolderCount: Int = 0
)

/**
 * In-app direct shared-storage scanner (`MANAGE_EXTERNAL_STORAGE` + `java.io.File`) and recursive directory browser.
 * Read-only on source storage: never modifies, renames, moves, or deletes original files.
 */
class UniversalStorageBrowser(
    private val context: Context,
    private val allFilesAccessChecker: () -> Boolean = { AllFilesAccessHelper.isAllFilesAccessGranted() },
    private val customRootsProvider: (() -> List<File>)? = null
) {

    companion object {
        private const val MAX_SCAN_DEPTH = 16
        private val ARCHIVE_EXTS = ImportableFileKind.ALL_ARCHIVE_EXTENSIONS
        private val FONT_EXTS = ImportableFileKind.STRICT_FONT_EXTENSIONS
        private val MODEL_EXTS = ImportableFileKind.MODEL_EXTENSIONS
        private val SKIP_SYSTEM_DIRS = setOf(".thumbnails", ".trash", ".trashed", "lost.dir")
    }

    fun scanFlatCollections(
        sortOrder: ArchiveSortOrder,
        importContext: UniversalImportContext
    ): UniversalStorageSnapshot {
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
        val seenCanonicalPaths = HashSet<String>()

        // 1. Direct shared storage scan via native File API (primary when All Files Access is granted)
        for (root in resolveFileRoots(allFilesGranted)) {
            collectFilesRecursive(
                dir = root,
                displayPrefix = displayRootLabel(root),
                allowedExts = combinedAllowed,
                depth = 0,
                visitedCanonicalDirs = HashSet(),
                seenCanonicalFiles = seenCanonicalPaths,
                out = collectedById
            )
        }

        // 2. Include any previously persisted SAF trees if present
        val persistedSafTrees = persistedSafRootNodes()
        for (safRoot in persistedSafTrees) {
            collectSafFilesRecursive(
                treeUri = Uri.parse(safRoot.treeUriString!!),
                documentId = safRoot.documentId!!,
                displayPrefix = safRoot.displayPath,
                allowedExts = combinedAllowed,
                depth = 0,
                visitedDocIds = HashSet(),
                out = collectedById
            )
        }

        // 3. Fallback MediaStore query (useful when All Files Access is denied/revoked on real device)
        if (customRootsProvider == null) {
            queryMediaStoreItems(
                allowedExts = combinedAllowed,
                seenCanonicalPaths = seenCanonicalPaths,
                out = collectedById
            )
        }

        val allItems = collectedById.values.toList()
        val comparator = when (sortOrder) {
            ArchiveSortOrder.NEW -> compareByDescending<ImportableFileItem> { it.modifiedAtMillis }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
            ArchiveSortOrder.OLD -> compareBy<ImportableFileItem> { it.modifiedAtMillis }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
        }

        val archives = allItems.filter { it.kind.isArchive }.sortedWith(comparator)
        val fonts = allItems.filter { it.kind.isFont }.sortedWith(comparator)
        val onnxModels = allItems.filter { it.kind.isModel }.sortedWith(comparator)

        return UniversalStorageSnapshot(
            archives = archives,
            fonts = fonts,
            onnxModels = onnxModels,
            isAllFilesAccessGranted = allFilesGranted,
            grantedSafFolderCount = persistedSafTrees.size
        )
    }

    fun listFileDirectory(
        targetDirectory: ImportableDirectoryNode?,
        breadcrumbs: List<ImportableDirectoryNode>,
        importContext: UniversalImportContext,
        sortOrder: ArchiveSortOrder
    ): FileTabListing {
        val allowedExts = ImportableFileKind.allowedFileTabExtensions(importContext)

        if (targetDirectory == null) {
            val rootDirs = mutableListOf<ImportableDirectoryNode>()
            val rootFiles = mutableListOf<ImportableFileItem>()
            val seenIds = HashSet<String>()
            val relevanceCache = HashMap<String, Boolean>()

            val fsRoots = resolveFileRoots(customRootsProvider != null || allFilesAccessChecker())
            if (fsRoots.size == 1 && customRootsProvider == null) {
                // Single Internal Storage root: expose relevant immediate directories/files inside it directly
                val primary = fsRoots.first()
                listLocalDirChildren(
                    dir = primary,
                    parentDisplay = displayRootLabel(primary),
                    allowedExts = allowedExts,
                    relevanceCache = relevanceCache,
                    outDirs = rootDirs,
                    outFiles = rootFiles,
                    seenDirKeys = seenIds
                )
            } else {
                for (root in fsRoots) {
                    val canonical = runCatching { root.canonicalPath }.getOrElse { root.absolutePath }
                    if (seenIds.add("fs:$canonical") && hasRelevantLocalDescendant(root, allowedExts, 0, HashSet(), relevanceCache)) {
                        rootDirs.add(
                            ImportableDirectoryNode(
                                id = "fs:$canonical",
                                name = displayRootLabel(root),
                                displayPath = displayRootLabel(root),
                                dirPath = root.absolutePath
                            )
                        )
                    }
                }
            }

            // Include persisted SAF roots when they contain relevant content at any depth (or show newly granted root)
            val safRelevanceCache = HashMap<String, Boolean>()
            for (safRoot in persistedSafRootNodes()) {
                val treeUri = Uri.parse(safRoot.treeUriString!!)
                val docId = safRoot.documentId!!
                if (seenIds.add(safRoot.id) && hasRelevantSafDescendant(treeUri, docId, allowedExts, 0, HashSet(), safRelevanceCache)) {
                    rootDirs.add(safRoot)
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
        val seenIds = HashSet<String>()

        if (targetDirectory.dirPath != null) {
            val dir = File(targetDirectory.dirPath)
            if (dir.exists() && dir.isDirectory) {
                listLocalDirChildren(
                    dir = dir,
                    parentDisplay = targetDirectory.displayPath,
                    allowedExts = allowedExts,
                    relevanceCache = HashMap(),
                    outDirs = childDirs,
                    outFiles = childFiles,
                    seenDirKeys = seenIds
                )
            }
        } else if (targetDirectory.treeUriString != null && targetDirectory.documentId != null) {
            val treeUri = Uri.parse(targetDirectory.treeUriString)
            listSafDirChildren(
                treeUri = treeUri,
                parentDocId = targetDirectory.documentId,
                parentDisplay = targetDirectory.displayPath,
                allowedExts = allowedExts,
                safRelevanceCache = HashMap(),
                outDirs = childDirs,
                outFiles = childFiles,
                seenDirKeys = seenIds
            )
        }

        return FileTabListing(
            currentDirectory = targetDirectory,
            breadcrumbs = breadcrumbs,
            directories = childDirs.sortedBy { it.name.lowercase(Locale.ROOT) },
            files = sortItems(childFiles, sortOrder)
        )
    }

    private fun resolveFileRoots(allFilesGranted: Boolean): List<File> {
        val raw = if (customRootsProvider != null) {
            customRootsProvider.invoke()
        } else {
            buildList {
                if (allFilesGranted) {
                    runCatching { Environment.getExternalStorageDirectory() }.getOrNull()?.let { add(it) }
                    // Also discover any secondary mounted volumes (e.g., SD card) if readable
                    runCatching { context.getExternalFilesDirs(null) }.getOrNull()?.forEach { appExtDir ->
                        val abs = appExtDir?.absolutePath ?: return@forEach
                        val androidMarker = "${File.separator}Android${File.separator}data${File.separator}"
                        val idx = abs.indexOf(androidMarker)
                        if (idx > 0) {
                            add(File(abs.substring(0, idx)))
                        }
                    }
                } else {
                    runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }
                        .getOrNull()?.let { add(it) }
                    runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS) }
                        .getOrNull()?.let { add(it) }
                    context.getExternalFilesDir(null)?.let { add(it) }
                }
            }
        }

        val distinctByCanonical = LinkedHashMap<String, File>()
        for (dir in raw) {
            if (!dir.exists() || !dir.isDirectory) continue
            if (dir.listFiles() == null) continue
            val canonical = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
            if (!distinctByCanonical.containsKey(canonical)) {
                distinctByCanonical[canonical] = dir
            }
        }

        if (customRootsProvider != null) {
            return distinctByCanonical.values.toList()
        }

        // Prune redundant sub-roots if parent root (e.g., /storage/emulated/0) is already included and readable
        val roots = distinctByCanonical.entries.toList()
        val kept = mutableListOf<File>()
        for ((canon, file) in roots) {
            val hasReadableAncestor = roots.any { (otherCanon, _) ->
                otherCanon != canon && canon.startsWith(otherCanon.trimEnd(File.separatorChar) + File.separator)
            }
            if (!hasReadableAncestor) {
                kept.add(file)
            }
        }
        return kept
    }

    private fun displayRootLabel(dir: File): String {
        val extRootCanon = runCatching { Environment.getExternalStorageDirectory().canonicalPath }.getOrNull()
        val dirCanon = runCatching { dir.canonicalPath }.getOrNull()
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
        seenDirKeys: HashSet<String>
    ) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            val name = child.name
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                if (isRestrictedOrHiddenDir(child, depth = if (parentDisplay == "Internal Storage") 0 else 1)) {
                    continue
                }
                val canonical = runCatching { child.canonicalPath }.getOrElse { child.absolutePath }
                val key = "fs:$canonical"
                if (seenDirKeys.contains(key)) continue
                if (hasRelevantLocalDescendant(child, allowedExts, 0, HashSet(), relevanceCache)) {
                    seenDirKeys.add(key)
                    val displayPath = if (parentDisplay.isBlank()) name else "$parentDisplay/$name"
                    outDirs.add(
                        ImportableDirectoryNode(
                            id = key,
                            name = name,
                            displayPath = displayPath,
                            dirPath = child.absolutePath
                        )
                    )
                }
            } else if (child.isFile) {
                val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext !in allowedExts) continue
                val kind = ImportableFileKind.fromFileName(name) ?: continue
                val canonical = runCatching { child.canonicalPath }.getOrElse { child.absolutePath }
                outFiles.add(
                    ImportableFileItem(
                        id = "file:$canonical",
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

    private fun hasRelevantLocalDescendant(
        dir: File,
        allowedExts: Set<String>,
        depth: Int,
        visited: MutableSet<String>,
        cache: HashMap<String, Boolean>
    ): Boolean {
        if (depth > MAX_SCAN_DEPTH) return false
        val canonical = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
        cache[canonical]?.let { return it }
        if (!visited.add(canonical)) return false

        val children = dir.listFiles() ?: return false.also { cache[canonical] = false }
        for (child in children) {
            val name = child.name
            if (name.startsWith(".")) continue
            if (child.isFile) {
                val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext in allowedExts) {
                    cache[canonical] = true
                    return true
                }
            }
        }
        for (child in children) {
            val name = child.name
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                if (isRestrictedOrHiddenDir(child, depth)) continue
                if (hasRelevantLocalDescendant(child, allowedExts, depth + 1, visited, cache)) {
                    cache[canonical] = true
                    return true
                }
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
        out: LinkedHashMap<String, ImportableFileItem>
    ) {
        if (depth > MAX_SCAN_DEPTH) return
        val canonicalDir = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
        if (!visitedCanonicalDirs.add(canonicalDir)) return
        val children = dir.listFiles() ?: return

        for (child in children) {
            val name = child.name
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                if (isRestrictedOrHiddenDir(child, depth)) continue
                val nextPrefix = if (displayPrefix.isBlank()) name else "$displayPrefix/$name"
                collectFilesRecursive(
                    dir = child,
                    displayPrefix = nextPrefix,
                    allowedExts = allowedExts,
                    depth = depth + 1,
                    visitedCanonicalDirs = visitedCanonicalDirs,
                    seenCanonicalFiles = seenCanonicalFiles,
                    out = out
                )
            } else if (child.isFile) {
                val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext !in allowedExts) continue
                val kind = ImportableFileKind.fromFileName(name) ?: continue
                val canonicalFile = runCatching { child.canonicalPath }.getOrElse { child.absolutePath }
                if (!seenCanonicalFiles.add(canonicalFile)) continue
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

    private fun isRestrictedOrHiddenDir(dir: File, depth: Int): Boolean {
        val lowerName = dir.name.lowercase(Locale.ROOT)
        if (lowerName in SKIP_SYSTEM_DIRS) return true
        // Skip Android/data and Android/obb which are protected on modern Android, while keeping Android/media if any
        val parentLower = dir.parentFile?.name?.lowercase(Locale.ROOT)
        if (parentLower == "android" && (lowerName == "data" || lowerName == "obb")) return true
        if (depth == 0 && lowerName == "android") {
            val mediaChild = File(dir, "media")
            if (!mediaChild.exists()) return true
        }
        return false
    }

    private fun persistedSafRootNodes(): List<ImportableDirectoryNode> {
        val perms = runCatching { context.contentResolver.persistedUriPermissions }.getOrElse { emptyList() }
        val result = mutableListOf<ImportableDirectoryNode>()
        val seenUris = HashSet<String>()
        for (perm in perms) {
            if (!perm.isReadPermission) continue
            val uri = perm.uri
            val uriStr = uri.toString()
            if (!seenUris.add(uriStr)) continue
            val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: continue
            val label = docId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Granted Folder" }
            result.add(
                ImportableDirectoryNode(
                    id = "saf:$uriStr",
                    name = label,
                    displayPath = label,
                    treeUriString = uriStr,
                    documentId = docId,
                    isSafRoot = true
                )
            )
        }
        return result
    }

    private fun querySafChildren(treeUri: Uri, parentDocId: String): List<SafChildRow> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val rows = mutableListOf<SafChildRow>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else null
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    if (!docId.isNullOrBlank() && !name.isNullOrBlank()) {
                        rows.add(
                            SafChildRow(
                                documentId = docId,
                                displayName = name,
                                isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                                sizeBytes = size.coerceAtLeast(0L),
                                modifiedAtMillis = modified.coerceAtLeast(0L),
                                documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            )
                        )
                    }
                }
            }
        }
        return rows
    }

    private fun collectSafFilesRecursive(
        treeUri: Uri,
        documentId: String,
        displayPrefix: String,
        allowedExts: Set<String>,
        depth: Int,
        visitedDocIds: MutableSet<String>,
        out: LinkedHashMap<String, ImportableFileItem>
    ) {
        if (depth > MAX_SCAN_DEPTH || !visitedDocIds.add(documentId)) return
        for (row in querySafChildren(treeUri, documentId)) {
            if (row.displayName.startsWith(".")) continue
            if (row.isDirectory) {
                collectSafFilesRecursive(
                    treeUri = treeUri,
                    documentId = row.documentId,
                    displayPrefix = "$displayPrefix/${row.displayName}",
                    allowedExts = allowedExts,
                    depth = depth + 1,
                    visitedDocIds = visitedDocIds,
                    out = out
                )
            } else {
                val ext = row.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext !in allowedExts) continue
                val kind = ImportableFileKind.fromFileName(row.displayName) ?: continue
                val key = "saf_file:${row.documentUri}"
                out[key] = ImportableFileItem(
                    id = key,
                    displayName = row.displayName,
                    kind = kind,
                    sizeBytes = row.sizeBytes,
                    modifiedAtMillis = row.modifiedAtMillis,
                    parentDisplayPath = displayPrefix,
                    contentUriString = row.documentUri.toString()
                )
            }
        }
    }

    private fun listSafDirChildren(
        treeUri: Uri,
        parentDocId: String,
        parentDisplay: String,
        allowedExts: Set<String>,
        safRelevanceCache: HashMap<String, Boolean>,
        outDirs: MutableList<ImportableDirectoryNode>,
        outFiles: MutableList<ImportableFileItem>,
        seenDirKeys: HashSet<String>
    ) {
        for (row in querySafChildren(treeUri, parentDocId)) {
            if (row.displayName.startsWith(".")) continue
            if (row.isDirectory) {
                val key = "saf:${treeUri}:${row.documentId}"
                if (seenDirKeys.contains(key)) continue
                if (hasRelevantSafDescendant(treeUri, row.documentId, allowedExts, 0, HashSet(), safRelevanceCache)) {
                    seenDirKeys.add(key)
                    outDirs.add(
                        ImportableDirectoryNode(
                            id = key,
                            name = row.displayName,
                            displayPath = "$parentDisplay/${row.displayName}",
                            treeUriString = treeUri.toString(),
                            documentId = row.documentId
                        )
                    )
                }
            } else {
                val ext = row.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext !in allowedExts) continue
                val kind = ImportableFileKind.fromFileName(row.displayName) ?: continue
                outFiles.add(
                    ImportableFileItem(
                        id = "saf_file:${row.documentUri}",
                        displayName = row.displayName,
                        kind = kind,
                        sizeBytes = row.sizeBytes,
                        modifiedAtMillis = row.modifiedAtMillis,
                        parentDisplayPath = parentDisplay,
                        contentUriString = row.documentUri.toString()
                    )
                )
            }
        }
    }

    private fun hasRelevantSafDescendant(
        treeUri: Uri,
        docId: String,
        allowedExts: Set<String>,
        depth: Int,
        visited: MutableSet<String>,
        cache: HashMap<String, Boolean>
    ): Boolean {
        if (depth > MAX_SCAN_DEPTH) return false
        cache[docId]?.let { return it }
        if (!visited.add(docId)) return false

        val rows = querySafChildren(treeUri, docId)
        if (rows.any { !it.isDirectory && !it.displayName.startsWith(".") && it.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT) in allowedExts }) {
            cache[docId] = true
            return true
        }
        for (row in rows) {
            if (row.isDirectory && !row.displayName.startsWith(".")) {
                if (hasRelevantSafDescendant(treeUri, row.documentId, allowedExts, depth + 1, visited, cache)) {
                    cache[docId] = true
                    return true
                }
            }
        }
        cache[docId] = false
        return false
    }

    private fun queryMediaStoreItems(
        allowedExts: Set<String>,
        seenCanonicalPaths: MutableSet<String>,
        out: LinkedHashMap<String, ImportableFileItem>
    ) {
        if (allowedExts.isEmpty()) return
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
        val seenMediaFingerprints = HashSet<String>()
        for (baseUri in uris) {
            runCatching {
                context.contentResolver.query(baseUri, projection, null, null, null)?.use { cursor ->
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
                        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        if (ext !in allowedExts) continue
                        val kind = ImportableFileKind.fromFileName(name) ?: continue

                        val dataPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                        if (!dataPath.isNullOrBlank()) {
                            val file = File(dataPath)
                            if (file.exists() && file.canRead()) {
                                val canon = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
                                if (!seenCanonicalPaths.add(canon)) continue
                                val relPath = if (relIdx >= 0) cursor.getString(relIdx)?.trimEnd('/') else null
                                out["file:$canon"] = ImportableFileItem(
                                    id = "file:$canon",
                                    displayName = name,
                                    kind = kind,
                                    sizeBytes = file.length().coerceAtLeast(0L),
                                    modifiedAtMillis = file.lastModified().coerceAtLeast(0L),
                                    parentDisplayPath = relPath?.ifBlank { null } ?: file.parentFile?.name ?: "Downloads",
                                    filePath = file.absolutePath
                                )
                                continue
                            }
                        }

                        val contentUri = ContentUris.withAppendedId(baseUri, rowId)
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        val modSec = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                        val relPath = if (relIdx >= 0) cursor.getString(relIdx)?.trimEnd('/') else null
                        val fingerprint = "$name:${size}:${modSec * 1000L}"
                        val key = "ms:$contentUri"
                        if (seenMediaFingerprints.add(fingerprint) && !out.containsKey(key)) {
                            out[key] = ImportableFileItem(
                                id = key,
                                displayName = name,
                                kind = kind,
                                sizeBytes = size.coerceAtLeast(0L),
                                modifiedAtMillis = (modSec * 1000L).coerceAtLeast(0L),
                                parentDisplayPath = relPath?.ifBlank { null } ?: "Downloads",
                                contentUriString = contentUri.toString()
                            )
                        }
                    }
                }
            }
        }
    }

    private fun sortItems(items: List<ImportableFileItem>, sortOrder: ArchiveSortOrder): List<ImportableFileItem> {
        val comparator = when (sortOrder) {
            ArchiveSortOrder.NEW -> compareByDescending<ImportableFileItem> { it.modifiedAtMillis }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
            ArchiveSortOrder.OLD -> compareBy<ImportableFileItem> { it.modifiedAtMillis }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
        }
        return items.sortedWith(comparator)
    }

    private data class SafChildRow(
        val documentId: String,
        val displayName: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val modifiedAtMillis: Long,
        val documentUri: Uri
    )
}
