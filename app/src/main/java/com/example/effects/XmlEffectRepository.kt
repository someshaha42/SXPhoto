package com.example.effects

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
import java.io.File

class XmlEffectRepository(private val context: Context) {

    companion object {
        private const val ASSETS_EFFECTS_DIR = "effects"
        private const val ASSETS_THUMBS_DIR = "thumbnails"
        private const val IMPORTED_EFFECTS_DIR = "imported_effects"
        private const val IMPORTED_THUMBS_DIR = "imported_thumbnails"
        private const val META_INDEX_FILE = "imported_effects_meta.json"

        private val BUILT_IN_OUTLINE_ORDER = listOf(
            "outline_contour",
            "contour_background",
            "extrude_3d",
            "soft_shadow"
        )
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val importedEffectsDir: File
        get() = File(context.filesDir, IMPORTED_EFFECTS_DIR).apply { mkdirs() }

    private val importedThumbsDir: File
        get() = File(context.filesDir, IMPORTED_THUMBS_DIR).apply { mkdirs() }

    private val metaIndexFile: File
        get() = File(importedEffectsDir, META_INDEX_FILE)

    private val _effects = MutableStateFlow<List<XmlEffectDefinition>>(emptyList())
    val effects: StateFlow<List<XmlEffectDefinition>> = _effects.asStateFlow()

    init {
        reloadLibrarySync()
    }

    fun effectsForTab(tab: String = "Outline"): List<XmlEffectDefinition> {
        return _effects.value.filter { it.tab.equals(tab, ignoreCase = true) }
    }

    fun findByName(name: String): XmlEffectDefinition? {
        val target = name.trim()
        if (target.isEmpty()) return null
        return _effects.value.firstOrNull { it.name.equals(target, ignoreCase = true) }
    }

    fun reloadLibrarySync(): List<XmlEffectDefinition> {
        val builtInThumbFiles = runCatching {
            context.assets.list(ASSETS_THUMBS_DIR)?.toList().orEmpty()
        }.getOrDefault(emptyList())

        val builtInXmlFiles = runCatching {
            context.assets.list(ASSETS_EFFECTS_DIR)?.filter { it.endsWith(".xml", ignoreCase = true) }.orEmpty()
        }.getOrDefault(emptyList())

        val builtInList = builtInXmlFiles.mapNotNull { fileName ->
            val assetPath = "$ASSETS_EFFECTS_DIR/$fileName"
            val rawXml = runCatching {
                context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull() ?: return@mapNotNull null

            val parsed = XmlEffectParser.parse(
                xmlContent = rawXml,
                fileName = fileName,
                xmlPath = "asset://$assetPath",
                source = XmlEffectSource.BUILT_IN,
                defaultTab = "Outline"
            ).getOrNull() ?: return@mapNotNull null

            val thumbPath = resolveBuiltInThumbnail(parsed, builtInThumbFiles)
            parsed.copy(thumbnailPath = thumbPath)
        }.sortedWith(
            compareBy<XmlEffectDefinition>(
                { def ->
                    val idx = BUILT_IN_OUTLINE_ORDER.indexOf(def.processing.operation.lowercase())
                    if (idx >= 0) idx else Int.MAX_VALUE
                },
                { it.name.lowercase() }
            )
        )

        val metaMap = readMetaIndex().associateBy { it.fileName.lowercase() }
        val importedThumbFiles = importedThumbsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".png", ignoreCase = true) }
            .orEmpty()

        val importedXmlFiles = importedEffectsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".xml", ignoreCase = true) }
            .orEmpty()

        val importedList = importedXmlFiles.mapNotNull { file ->
            val rawXml = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@mapNotNull null
            val meta = metaMap[file.name.lowercase()]
            val parsed = XmlEffectParser.parse(
                xmlContent = rawXml,
                fileName = file.name,
                xmlPath = file.absolutePath,
                source = XmlEffectSource.IMPORTED,
                defaultTab = meta?.tab ?: "Outline",
                importedAtMillis = meta?.importedAtMillis ?: file.lastModified()
            ).getOrNull() ?: return@mapNotNull null

            val resolvedThumb = resolveImportedThumbnail(
                effect = parsed,
                explicitThumbFileName = meta?.thumbnailFileName,
                importedThumbs = importedThumbFiles,
                builtInThumbs = builtInThumbFiles
            )
            parsed.copy(thumbnailPath = resolvedThumb)
        }.sortedWith(
            compareBy<XmlEffectDefinition>({ it.importedAtMillis }, { it.name.lowercase() })
        )

        val combined = builtInList + importedList
        _effects.value = combined
        XmlEffectRuntimeEngine.updateRegisteredDefinitions(combined)
        return combined
    }

    suspend fun reloadLibrary(): List<XmlEffectDefinition> = withContext(Dispatchers.IO) {
        reloadLibrarySync()
    }

    suspend fun importFromUris(
        uris: List<Uri>,
        targetTab: String = "Outline"
    ): XmlImportResult = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext XmlImportResult()
        val xmlEntries = mutableListOf<Pair<String, String>>()
        val pngEntries = mutableListOf<Pair<String, ByteArray>>()
        val errors = mutableListOf<String>()

        for (uri in uris) {
            val displayName = resolveUriDisplayName(uri) ?: "imported_${System.currentTimeMillis()}"
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes == null || bytes.isEmpty()) {
                errors.add("Could not read file: $displayName")
                continue
            }
            when {
                displayName.endsWith(".xml", ignoreCase = true) -> {
                    xmlEntries.add(displayName to bytes.toString(Charsets.UTF_8))
                }
                displayName.endsWith(".png", ignoreCase = true) -> {
                    pngEntries.add(displayName to bytes)
                }
                else -> {
                    val sniff = bytes.decodeToString(0, minOf(bytes.size, 256))
                    if (sniff.contains("<effect", ignoreCase = true) || sniff.trimStart().startsWith("<?xml")) {
                        val safeName = if (displayName.contains('.')) {
                            displayName.substringBeforeLast('.') + ".xml"
                        } else {
                            "$displayName.xml"
                        }
                        xmlEntries.add(safeName to bytes.toString(Charsets.UTF_8))
                    } else if (bytes.size >= 8 &&
                        bytes[0] == 0x89.toByte() &&
                        bytes[1] == 0x50.toByte() &&
                        bytes[2] == 0x4E.toByte() &&
                        bytes[3] == 0x47.toByte()
                    ) {
                        val safeName = if (displayName.contains('.')) {
                            displayName.substringBeforeLast('.') + ".png"
                        } else {
                            "$displayName.png"
                        }
                        pngEntries.add(safeName to bytes)
                    } else {
                        errors.add("Unsupported file format (expected .xml or .png): $displayName")
                    }
                }
            }
        }

        val savedThumbNames = mutableListOf<String>()
        val thumbMapByStem = LinkedHashMap<String, String>()
        for ((pngName, pngBytes) in pngEntries) {
            val safePngName = sanitizeFileName(pngName, ".png")
            val dest = File(importedThumbsDir, safePngName)
            runCatching {
                dest.writeBytes(pngBytes)
                savedThumbNames.add(safePngName)
                thumbMapByStem[normalizeStemKey(safePngName.substringBeforeLast('.'))] = safePngName
            }.onFailure {
                errors.add("Failed to save thumbnail $safePngName: ${it.message}")
            }
        }

        val currentMeta = readMetaIndex().associateBy { it.fileName.lowercase() }.toMutableMap()
        val importedDefs = mutableListOf<XmlEffectDefinition>()
        val now = System.currentTimeMillis()

        for ((rawXmlName, xmlText) in xmlEntries) {
            val safeXmlName = sanitizeFileName(rawXmlName, ".xml")
            val parsedRes = XmlEffectParser.parse(
                xmlContent = xmlText,
                fileName = safeXmlName,
                xmlPath = File(importedEffectsDir, safeXmlName).absolutePath,
                source = XmlEffectSource.IMPORTED,
                defaultTab = targetTab,
                importedAtMillis = now
            )
            val parsed = parsedRes.getOrElse { err ->
                errors.add("Invalid XML ($rawXmlName): ${err.message ?: "Parse failure"}")
                continue
            }

            val destXml = File(importedEffectsDir, safeXmlName)
            runCatching {
                destXml.writeText(xmlText, Charsets.UTF_8)
            }.onFailure { err ->
                errors.add("Failed to save $safeXmlName: ${err.message}")
                continue
            }

            val matchedThumb = thumbMapByStem[normalizeStemKey(parsed.fileStem)]
                ?: thumbMapByStem[normalizeStemKey(parsed.name)]
                ?: parsed.thumbnailPath
                    ?.substringAfterLast('/')
                    ?.let { refName -> thumbMapByStem[normalizeStemKey(refName.substringBeforeLast('.'))] }
                ?: currentMeta[safeXmlName.lowercase()]?.thumbnailFileName

            currentMeta[safeXmlName.lowercase()] = ImportedEffectRecord(
                fileName = safeXmlName,
                tab = targetTab,
                category = parsed.category,
                thumbnailFileName = matchedThumb,
                importedAtMillis = now
            )
            importedDefs.add(parsed)
        }

        // If user imported PNGs separately for already-imported XMLs, bind matching stem automatically
        if (thumbMapByStem.isNotEmpty()) {
            for ((key, record) in currentMeta.entries.toList()) {
                val recStem = normalizeStemKey(record.fileName.substringBeforeLast('.'))
                val matched = thumbMapByStem[recStem]
                if (matched != null) {
                    currentMeta[key] = record.copy(thumbnailFileName = matched)
                }
            }
        }

        writeMetaIndex(currentMeta.values.toList())
        reloadLibrarySync()

        val refreshedImported = importedDefs.map { def ->
            _effects.value.firstOrNull {
                it.source == XmlEffectSource.IMPORTED && it.fileName.equals(def.fileName, ignoreCase = true)
            } ?: def
        }
        XmlImportResult(
            importedEffects = refreshedImported,
            importedThumbnailFiles = savedThumbNames,
            errors = errors
        )
    }

    suspend fun importXmlAndOptionalThumbnail(
        xmlFileName: String,
        xmlContent: String,
        thumbnailFileName: String? = null,
        thumbnailBytes: ByteArray? = null,
        targetTab: String = "Outline"
    ): Result<XmlEffectDefinition> = withContext(Dispatchers.IO) {
        val safeXmlName = sanitizeFileName(xmlFileName, ".xml")
        val now = System.currentTimeMillis()
        val parsed = XmlEffectParser.parse(
            xmlContent = xmlContent,
            fileName = safeXmlName,
            xmlPath = File(importedEffectsDir, safeXmlName).absolutePath,
            source = XmlEffectSource.IMPORTED,
            defaultTab = targetTab,
            importedAtMillis = now
        ).getOrElse { return@withContext Result.failure(it) }

        val destXml = File(importedEffectsDir, safeXmlName)
        destXml.writeText(xmlContent, Charsets.UTF_8)

        var savedThumbName: String? = null
        if (thumbnailBytes != null && thumbnailBytes.isNotEmpty()) {
            val safeThumb = sanitizeFileName(
                thumbnailFileName ?: "${safeXmlName.substringBeforeLast('.')}.png",
                ".png"
            )
            File(importedThumbsDir, safeThumb).writeBytes(thumbnailBytes)
            savedThumbName = safeThumb
        }

        val meta = readMetaIndex().associateBy { it.fileName.lowercase() }.toMutableMap()
        val prev = meta[safeXmlName.lowercase()]
        meta[safeXmlName.lowercase()] = ImportedEffectRecord(
            fileName = safeXmlName,
            tab = targetTab,
            category = parsed.category,
            thumbnailFileName = savedThumbName ?: prev?.thumbnailFileName,
            importedAtMillis = now
        )
        writeMetaIndex(meta.values.toList())
        reloadLibrarySync()
        val finalDef = _effects.value.firstOrNull {
            it.source == XmlEffectSource.IMPORTED && it.fileName.equals(safeXmlName, ignoreCase = true)
        } ?: parsed
        Result.success(finalDef)
    }

    suspend fun attachThumbnailFromUri(
        effect: XmlEffectDefinition,
        pngUri: Uri
    ): Boolean = withContext(Dispatchers.IO) {
        if (effect.source != XmlEffectSource.IMPORTED) return@withContext false
        val bytes = runCatching {
            context.contentResolver.openInputStream(pngUri)?.use { it.readBytes() }
        }.getOrNull() ?: return@withContext false
        if (bytes.isEmpty()) return@withContext false
        val targetThumbName = sanitizeFileName("${effect.fileStem}.png", ".png")
        File(importedThumbsDir, targetThumbName).writeBytes(bytes)
        val meta = readMetaIndex().associateBy { it.fileName.lowercase() }.toMutableMap()
        val prev = meta[effect.fileName.lowercase()]
        meta[effect.fileName.lowercase()] = ImportedEffectRecord(
            fileName = effect.fileName,
            tab = prev?.tab ?: effect.tab,
            category = effect.category,
            thumbnailFileName = targetThumbName,
            importedAtMillis = prev?.importedAtMillis ?: effect.importedAtMillis
        )
        writeMetaIndex(meta.values.toList())
        reloadLibrarySync()
        true
    }

    suspend fun deleteImportedEffect(effect: XmlEffectDefinition): Boolean = withContext(Dispatchers.IO) {
        if (effect.source != XmlEffectSource.IMPORTED) return@withContext false
        val targetFile = File(importedEffectsDir, effect.fileName)
        val deleted = if (targetFile.exists()) targetFile.delete() else true
        val meta = readMetaIndex().filterNot { it.fileName.equals(effect.fileName, ignoreCase = true) }
        writeMetaIndex(meta)

        val tp = effect.thumbnailPath
        if (tp != null && !tp.startsWith("asset://")) {
            val thumbFile = File(tp)
            val stillReferenced = meta.any {
                it.thumbnailFileName != null && it.thumbnailFileName.equals(thumbFile.name, ignoreCase = true)
            }
            if (!stillReferenced && thumbFile.exists() && thumbFile.parentFile == importedThumbsDir) {
                thumbFile.delete()
            }
        }
        reloadLibrarySync()
        deleted
    }

    private fun resolveBuiltInThumbnail(
        effect: XmlEffectDefinition,
        builtInThumbFiles: List<String>
    ): String? {
        val candidates = buildList {
            effect.thumbnailPath?.substringAfterLast('/')?.let { add(it) }
            add("${effect.fileStem}.png")
            add("${effect.name}.png")
        }
        for (candidate in candidates) {
            val matched = builtInThumbFiles.firstOrNull { it.equals(candidate, ignoreCase = true) }
            if (matched != null) return "asset://$ASSETS_THUMBS_DIR/$matched"
        }
        val normName = normalizeStemKey(effect.name)
        val normStem = normalizeStemKey(effect.fileStem)
        val fuzzy = builtInThumbFiles.firstOrNull { file ->
            val key = normalizeStemKey(file.substringBeforeLast('.'))
            key == normName || key == normStem
        }
        return fuzzy?.let { "asset://$ASSETS_THUMBS_DIR/$it" }
    }

    private fun resolveImportedThumbnail(
        effect: XmlEffectDefinition,
        explicitThumbFileName: String?,
        importedThumbs: List<File>,
        builtInThumbs: List<String>
    ): String? {
        val candidates = buildList {
            if (!explicitThumbFileName.isNullOrBlank()) add(explicitThumbFileName)
            effect.thumbnailPath?.substringAfterLast('/')?.let { add(it) }
            add("${effect.fileStem}.png")
            add("${effect.name}.png")
        }
        for (c in candidates) {
            val exact = importedThumbs.firstOrNull { it.name.equals(c, ignoreCase = true) }
            if (exact != null) return exact.absolutePath
        }
        val normName = normalizeStemKey(effect.name)
        val normStem = normalizeStemKey(effect.fileStem)
        val fuzzyImported = importedThumbs.firstOrNull { file ->
            val key = normalizeStemKey(file.nameWithoutExtension)
            key == normName || key == normStem
        }
        if (fuzzyImported != null) return fuzzyImported.absolutePath

        for (c in candidates) {
            val exactAsset = builtInThumbs.firstOrNull { it.equals(c, ignoreCase = true) }
            if (exactAsset != null) return "asset://$ASSETS_THUMBS_DIR/$exactAsset"
        }
        return null
    }

    private fun resolveUriDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.path?.substringAfterLast('/')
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

    private fun readMetaIndex(): List<ImportedEffectRecord> {
        if (!metaIndexFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<ImportedEffectRecord>>(metaIndexFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
    }

    private fun writeMetaIndex(records: List<ImportedEffectRecord>) {
        runCatching {
            metaIndexFile.writeText(json.encodeToString(records), Charsets.UTF_8)
        }
    }

    private fun sanitizeFileName(raw: String, requiredExt: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "effect_${System.currentTimeMillis()}" }
        return if (base.endsWith(requiredExt, ignoreCase = true)) {
            base
        } else {
            val stem = base.substringBeforeLast('.')
            "$stem$requiredExt"
        }
    }

    private fun normalizeStemKey(raw: String): String {
        return raw.lowercase().replace(Regex("[^a-z0-9]"), "")
    }
}
