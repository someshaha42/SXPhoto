package com.example.importer

import java.util.Locale

enum class UniversalImportContext {
    ALL,
    FONTS_ONLY
}

enum class UniversalImportTab(val label: String) {
    ZIP("ZIP"),
    TEXT("Text")
}

enum class ArchiveSortOrder(val label: String) {
    NEW("New"),
    OLD("Old")
}

enum class ImportableFileKind(
    val extension: String,
    val badgeLabel: String,
    val isArchive: Boolean = false,
    val isFont: Boolean = false
) {
    ARCHIVE_ZIP("zip", "ZIP", isArchive = true),
    ARCHIVE_RAR("rar", "RAR", isArchive = true),
    ARCHIVE_TAR("tar", "TAR", isArchive = true),
    FONT_TTF("ttf", "TTF", isFont = true),
    FONT_OTF("otf", "OTF", isFont = true);

    companion object {
        val ALL_ARCHIVE_EXTENSIONS = setOf("zip")
        val STRICT_FONT_EXTENSIONS = setOf("ttf")

        fun fromFileName(fileName: String): ImportableFileKind? {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return when (ext) {
                "zip" -> ARCHIVE_ZIP
                "ttf" -> FONT_TTF
                else -> null
            }
        }
    }
}

data class ImportableFileItem(
    val id: String,
    val displayName: String,
    val kind: ImportableFileKind,
    val sizeBytes: Long,
    val modifiedAtMillis: Long,
    val parentDisplayPath: String,
    val filePath: String? = null,
    val contentUriString: String? = null
)

data class UniversalImportUiState(
    val isVisible: Boolean = false,
    val context: UniversalImportContext = UniversalImportContext.ALL,
    val activeTab: UniversalImportTab = UniversalImportTab.ZIP,
    val sortOrder: ArchiveSortOrder = ArchiveSortOrder.NEW,
    val isScanning: Boolean = false,
    val isImporting: Boolean = false,
    val importingFileName: String? = null,
    val isAllFilesAccessGranted: Boolean = false,
    val archiveItems: List<ImportableFileItem> = emptyList(),
    val fontItems: List<ImportableFileItem> = emptyList(),
    val selectedItemIds: Set<String> = emptySet(),
    val grantedSafFolderCount: Int = 0,
    val statusMessage: String? = null,
    val isErrorStatus: Boolean = false
)
