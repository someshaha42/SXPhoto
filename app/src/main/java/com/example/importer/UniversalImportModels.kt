package com.example.importer

import java.util.Locale

enum class UniversalImportContext {
    ALL,
    FONTS_ONLY,
    MODELS_ONLY
}

enum class UniversalImportTab(val label: String) {
    ZIP("ZIP"),
    TEXT("Text"),
    ONNX("ONNX"),
    FILE("File")
}

enum class ArchiveSortOrder(val label: String) {
    NEW("New"),
    OLD("Old")
}

enum class ImportableFileKind(
    val extension: String,
    val badgeLabel: String,
    val isArchive: Boolean = false,
    val isFont: Boolean = false,
    val isModel: Boolean = false
) {
    ARCHIVE_ZIP("zip", "ZIP", isArchive = true),
    ARCHIVE_RAR("rar", "RAR", isArchive = true),
    ARCHIVE_TAR("tar", "TAR", isArchive = true),
    FONT_TTF("ttf", "TTF", isFont = true),
    FONT_OTF("otf", "OTF", isFont = true),
    MODEL_ONNX("onnx", "ONNX", isModel = true);

    companion object {
        val ALL_ARCHIVE_EXTENSIONS = setOf("zip", "rar", "tar")
        val STRICT_FONT_EXTENSIONS = setOf("ttf", "otf")
        val MODEL_EXTENSIONS = setOf("onnx")

        fun fromFileName(fileName: String): ImportableFileKind? {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return when (ext) {
                "zip" -> ARCHIVE_ZIP
                "rar" -> ARCHIVE_RAR
                "tar" -> ARCHIVE_TAR
                "ttf" -> FONT_TTF
                "otf" -> FONT_OTF
                "onnx" -> MODEL_ONNX
                else -> null
            }
        }

        fun allowedFileTabExtensions(context: UniversalImportContext): Set<String> = when (context) {
            UniversalImportContext.ALL -> ALL_ARCHIVE_EXTENSIONS + STRICT_FONT_EXTENSIONS + MODEL_EXTENSIONS
            UniversalImportContext.FONTS_ONLY -> ALL_ARCHIVE_EXTENSIONS + STRICT_FONT_EXTENSIONS
            UniversalImportContext.MODELS_ONLY -> ALL_ARCHIVE_EXTENSIONS + MODEL_EXTENSIONS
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

data class ImportableDirectoryNode(
    val id: String,
    val name: String,
    val displayPath: String,
    val dirPath: String? = null,
    val treeUriString: String? = null,
    val documentId: String? = null,
    val isSafRoot: Boolean = false
)

data class FileTabListing(
    val currentDirectory: ImportableDirectoryNode? = null,
    val breadcrumbs: List<ImportableDirectoryNode> = emptyList(),
    val directories: List<ImportableDirectoryNode> = emptyList(),
    val files: List<ImportableFileItem> = emptyList()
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
    val onnxItems: List<ImportableFileItem> = emptyList(),
    val selectedItemIds: Set<String> = emptySet(),
    val fileListing: FileTabListing = FileTabListing(),
    val grantedSafFolderCount: Int = 0,
    val statusMessage: String? = null,
    val isErrorStatus: Boolean = false
)
