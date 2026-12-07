package com.example.importer

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import java.io.File
import java.util.Locale

@Entity(
    tableName = "discovered_files",
    indices = [
        Index(value = ["canonicalPath"]),
        Index(value = ["contentUriString"]),
        Index(value = ["fingerprint"]),
        Index(value = ["extension"])
    ]
)
data class DiscoveredFileEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val extension: String,
    val kindName: String,
    val sizeBytes: Long,
    val modifiedAtMillis: Long,
    val parentDisplayPath: String,
    val filePath: String? = null,
    val canonicalPath: String? = null,
    val contentUriString: String? = null,
    val fingerprint: String,
    val discoveredAtMillis: Long,
    val lastVerifiedAtMillis: Long
)

@Entity(tableName = "scan_directory_watermarks")
data class ScanDirectoryWatermarkEntity(
    @PrimaryKey val canonicalDirPath: String,
    val displayPrefix: String,
    val lastModifiedMillis: Long,
    val scannedAtMillis: Long
)

@Entity(tableName = "scan_metadata")
data class ScanMetadataEntity(
    @PrimaryKey val key: String = DEFAULT_KEY,
    val hasCompletedInitialScan: Boolean = false,
    val lastFullScanAtMillis: Long = 0L,
    val lastIncrementalScanAtMillis: Long = 0L,
    val lastMediaStoreModifiedSec: Long = 0L,
    val scannedWithAllFilesAccess: Boolean = false
) {
    companion object {
        const val DEFAULT_KEY = "default"
    }
}

@Dao
interface ScanHistoryDao {
    @Query("SELECT * FROM discovered_files")
    suspend fun getAllFiles(): List<DiscoveredFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFiles(files: List<DiscoveredFileEntity>)

    @Query("DELETE FROM discovered_files WHERE id = :id")
    suspend fun deleteFileById(id: String)

    @Query("SELECT * FROM scan_directory_watermarks")
    suspend fun getAllWatermarks(): List<ScanDirectoryWatermarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatermarks(watermarks: List<ScanDirectoryWatermarkEntity>)

    @Query("SELECT * FROM scan_metadata WHERE key = :key LIMIT 1")
    suspend fun getMetadata(key: String = ScanMetadataEntity.DEFAULT_KEY): ScanMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMetadata(metadata: ScanMetadataEntity)

    @Transaction
    suspend fun applyMerge(
        toUpsert: List<DiscoveredFileEntity>,
        idsToUpgradeRemove: List<String>
    ) {
        for (oldId in idsToUpgradeRemove) {
            deleteFileById(oldId)
        }
        if (toUpsert.isNotEmpty()) {
            upsertFiles(toUpsert)
        }
    }
}

@Database(
    entities = [
        DiscoveredFileEntity::class,
        ScanDirectoryWatermarkEntity::class,
        ScanMetadataEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ScanHistoryDatabase : RoomDatabase() {
    abstract fun scanHistoryDao(): ScanHistoryDao

    companion object {
        private const val DB_NAME = "pixelforge_scan_history.db"

        @Volatile
        private var INSTANCE: ScanHistoryDatabase? = null

        @Volatile
        private var INSTANCE_DB_PATH: String? = null

        fun getInstance(context: Context): ScanHistoryDatabase {
            val appCtx = context.applicationContext
            val targetPath = appCtx.getDatabasePath(DB_NAME).absolutePath
            val current = INSTANCE
            if (current != null && INSTANCE_DB_PATH == targetPath && current.isOpen) {
                return current
            }
            return synchronized(this) {
                val synced = INSTANCE
                if (synced != null && INSTANCE_DB_PATH == targetPath && synced.isOpen) {
                    synced
                } else {
                    INSTANCE = null
                    Room.databaseBuilder(
                        appCtx,
                        ScanHistoryDatabase::class.java,
                        DB_NAME
                    ).build().also {
                        INSTANCE = it
                        INSTANCE_DB_PATH = targetPath
                    }
                }
            }
        }

        internal fun resetForTesting() {
            synchronized(this) {
                runCatching { INSTANCE?.close() }
                INSTANCE = null
                INSTANCE_DB_PATH = null
            }
        }
    }
}

data class ScanHistoryMergeResult(
    val allItems: List<ImportableFileItem>,
    val newlyAddedItems: List<ImportableFileItem>
)

/**
 * Persistent Room-backed repository for Universal Import scan history and directory watermarks.
 *
 * Guarantees:
 * - Strictly persists only `.zip`, `.ttf`, and `.onnx` files.
 * - Merge-only semantics: never clears, wipes, or replaces existing scan history during refresh.
 * - Deduplicates via stable identifiers (`id`, canonical file path, content URI, and metadata fingerprint).
 */
class UniversalScanHistoryRepository(
    context: Context,
    private val dbProvider: () -> ScanHistoryDatabase = { ScanHistoryDatabase.getInstance(context) }
) {
    private val dao: ScanHistoryDao
        get() = dbProvider().scanHistoryDao()

    suspend fun loadSavedHistory(): List<ImportableFileItem> {
        val entities = dao.getAllFiles()
        val deduped = LinkedHashMap<String, ImportableFileItem>()
        for (entity in entities) {
            val item = entity.toImportableItemOrNull() ?: continue
            if (!deduped.containsKey(item.id)) {
                deduped[item.id] = item
            }
        }
        return deduped.values.toList()
    }

    suspend fun mergeDiscoveredItems(
        discovered: List<ImportableFileItem>,
        nowMillis: Long = System.currentTimeMillis()
    ): ScanHistoryMergeResult {
        val existingEntities = dao.getAllFiles()
        val validExisting = existingEntities.filter { it.toImportableItemOrNull() != null }

        val mergedMap = LinkedHashMap<String, DiscoveredFileEntity>()
        val idByCanonical = HashMap<String, String>()
        val idByContentUri = HashMap<String, String>()
        val idByFingerprint = HashMap<String, String>()

        fun indexEntity(entity: DiscoveredFileEntity) {
            mergedMap[entity.id] = entity
            entity.canonicalPath?.takeIf { it.isNotBlank() }?.let { idByCanonical[it] = entity.id }
            entity.contentUriString?.takeIf { it.isNotBlank() }?.let { idByContentUri[it] = entity.id }
            idByFingerprint[entity.fingerprint] = entity.id
        }

        for (entity in validExisting) {
            indexEntity(entity)
        }

        val toUpsert = mutableListOf<DiscoveredFileEntity>()
        val idsToUpgradeRemove = mutableListOf<String>()
        val newlyAdded = mutableListOf<ImportableFileItem>()

        for (item in discovered) {
            val kind = ImportableFileKind.fromFileName(item.displayName) ?: continue
            if (kind != ImportableFileKind.ARCHIVE_ZIP &&
                kind != ImportableFileKind.FONT_TTF &&
                kind != ImportableFileKind.MODEL_ONNX
            ) {
                continue
            }

            val canonical = resolveCanonicalPath(item)
            val fingerprint = computeFingerprint(item.displayName, item.sizeBytes, item.modifiedAtMillis)
            val matchedId = when {
                mergedMap.containsKey(item.id) -> item.id
                canonical != null && idByCanonical.containsKey(canonical) -> idByCanonical[canonical]
                item.contentUriString != null && idByContentUri.containsKey(item.contentUriString) ->
                    idByContentUri[item.contentUriString]
                idByFingerprint.containsKey(fingerprint) -> idByFingerprint[fingerprint]
                else -> null
            }

            if (matchedId != null) {
                val existing = mergedMap[matchedId] ?: continue
                // Upgrade an ms: entry to a direct file: entry if the direct path is now known,
                // without creating a duplicate history row.
                val shouldUpgradeToFileEntry = existing.filePath == null && item.filePath != null && existing.id != item.id
                if (shouldUpgradeToFileEntry) {
                    val upgraded = item.toEntity(
                        canonicalPath = canonical,
                        fingerprint = fingerprint,
                        discoveredAtMillis = existing.discoveredAtMillis,
                        lastVerifiedAtMillis = nowMillis
                    )
                    mergedMap.remove(existing.id)
                    idsToUpgradeRemove.add(existing.id)
                    indexEntity(upgraded)
                    toUpsert.add(upgraded)
                } else {
                    val needsMetadataUpdate = existing.sizeBytes != item.sizeBytes ||
                        existing.modifiedAtMillis != item.modifiedAtMillis ||
                        existing.parentDisplayPath != item.parentDisplayPath
                    if (needsMetadataUpdate) {
                        val updated = existing.copy(
                            sizeBytes = item.sizeBytes,
                            modifiedAtMillis = item.modifiedAtMillis,
                            parentDisplayPath = item.parentDisplayPath,
                            lastVerifiedAtMillis = nowMillis
                        )
                        indexEntity(updated)
                        toUpsert.add(updated)
                    }
                }
            } else {
                val newEntity = item.toEntity(
                    canonicalPath = canonical,
                    fingerprint = fingerprint,
                    discoveredAtMillis = nowMillis,
                    lastVerifiedAtMillis = nowMillis
                )
                indexEntity(newEntity)
                toUpsert.add(newEntity)
                newEntity.toImportableItemOrNull()?.let { newlyAdded.add(it) }
            }
        }

        if (toUpsert.isNotEmpty() || idsToUpgradeRemove.isNotEmpty()) {
            dao.applyMerge(toUpsert = toUpsert, idsToUpgradeRemove = idsToUpgradeRemove)
        }

        val allItems = mergedMap.values.mapNotNull { it.toImportableItemOrNull() }
        return ScanHistoryMergeResult(
            allItems = allItems,
            newlyAddedItems = newlyAdded
        )
    }

    suspend fun getScanMetadata(): ScanMetadataEntity {
        return dao.getMetadata() ?: ScanMetadataEntity()
    }

    suspend fun saveScanMetadata(metadata: ScanMetadataEntity) {
        dao.upsertMetadata(metadata)
    }

    suspend fun getDirectoryWatermarks(): Map<String, ScanDirectoryWatermarkEntity> {
        return dao.getAllWatermarks().associateBy { it.canonicalDirPath }
    }

    suspend fun saveDirectoryWatermarks(watermarks: List<ScanDirectoryWatermarkEntity>) {
        if (watermarks.isNotEmpty()) {
            dao.upsertWatermarks(watermarks)
        }
    }

    private fun resolveCanonicalPath(item: ImportableFileItem): String? {
        val rawPath = item.filePath ?: if (item.id.startsWith("file:")) {
            item.id.removePrefix("file:")
        } else {
            null
        }
        if (rawPath.isNullOrBlank()) return null
        return runCatching { File(rawPath).canonicalPath }.getOrElse { rawPath }
    }

    private fun computeFingerprint(displayName: String, sizeBytes: Long, modifiedAtMillis: Long): String {
        return "${displayName.lowercase(Locale.ROOT)}:$sizeBytes:${modifiedAtMillis / 1000L}"
    }

    private fun ImportableFileItem.toEntity(
        canonicalPath: String?,
        fingerprint: String,
        discoveredAtMillis: Long,
        lastVerifiedAtMillis: Long
    ): DiscoveredFileEntity {
        val ext = displayName.substringAfterLast('.', kind.extension).lowercase(Locale.ROOT)
        return DiscoveredFileEntity(
            id = id,
            displayName = displayName,
            extension = ext,
            kindName = kind.name,
            sizeBytes = sizeBytes,
            modifiedAtMillis = modifiedAtMillis,
            parentDisplayPath = parentDisplayPath,
            filePath = filePath,
            canonicalPath = canonicalPath,
            contentUriString = contentUriString,
            fingerprint = fingerprint,
            discoveredAtMillis = discoveredAtMillis,
            lastVerifiedAtMillis = lastVerifiedAtMillis
        )
    }

    private fun DiscoveredFileEntity.toImportableItemOrNull(): ImportableFileItem? {
        val kind = ImportableFileKind.fromFileName(displayName) ?: return null
        if (kind != ImportableFileKind.ARCHIVE_ZIP &&
            kind != ImportableFileKind.FONT_TTF &&
            kind != ImportableFileKind.MODEL_ONNX
        ) {
            return null
        }
        return ImportableFileItem(
            id = id,
            displayName = displayName,
            kind = kind,
            sizeBytes = sizeBytes,
            modifiedAtMillis = modifiedAtMillis,
            parentDisplayPath = parentDisplayPath,
            filePath = filePath,
            contentUriString = contentUriString
        )
    }
}
