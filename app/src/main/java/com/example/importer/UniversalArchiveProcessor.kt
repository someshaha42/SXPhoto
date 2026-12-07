package com.example.importer

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.github.junrar.Archive
import com.github.junrar.exception.RarException
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipFile

data class ExtractedArchiveCandidate(
    val relativePath: String,
    val file: File,
    val displayName: String
)

data class UniversalArchiveExtractionOutcome(
    val fontCandidates: List<ExtractedArchiveCandidate> = emptyList(),
    val modelExtractionRoot: File? = null,
    val onnxFiles: List<File> = emptyList(),
    val skippedCount: Int = 0,
    val errorMessage: String? = null
)

/**
 * Security-hardened streaming archive extractor for the Universal Import System.
 * Supports strictly ZIP (.zip), RAR (.rar), and TAR (.tar), routing extracted
 * TTF/OTF fonts and ONNX models (+ companion weights) to dedicated temp folders
 * with ZIP-Slip protection, script exclusion, and available-storage checks.
 */
class UniversalArchiveProcessor(private val context: Context) {

    companion object {
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val MAX_ENTRIES = 10_000
        private const val STORAGE_SAFETY_HEADROOM_BYTES = 8L * 1024L * 1024L

        private val STRICT_FONT_EXTS = ImportableFileKind.STRICT_FONT_EXTENSIONS
        private val COMPANION_WEIGHT_EXTENSIONS = setOf(
            "data", "onnx_data", "bin", "weights", "safetensors", "pb", "ort"
        )
        private val SHARDED_DATA_REGEX = Regex(".*\\.(data|onnx_data|weights|bin)[._-]?\\d+$")
    }

    fun extractArchive(
        archiveItem: ImportableFileItem,
        importContext: UniversalImportContext,
        tempWorkRoot: File
    ): UniversalArchiveExtractionOutcome {
        if (!archiveItem.kind.isArchive) {
            return UniversalArchiveExtractionOutcome(
                errorMessage = "Unsupported archive format: ${archiveItem.displayName}"
            )
        }

        val fontsOutDir = File(tempWorkRoot, "fonts").apply { mkdirs() }
        val modelsOutDir = File(tempWorkRoot, "models").apply { mkdirs() }

        val wantsFonts = importContext == UniversalImportContext.ALL || importContext == UniversalImportContext.FONTS_ONLY
        val wantsModels = importContext == UniversalImportContext.ALL || importContext == UniversalImportContext.MODELS_ONLY

        val localFile = archiveItem.filePath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
        val contentUri = archiveItem.contentUriString?.let { Uri.parse(it) }

        if (localFile == null && contentUri == null) {
            return UniversalArchiveExtractionOutcome(
                errorMessage = "Cannot open ${archiveItem.displayName}."
            )
        }

        var entryCount = 0
        var skippedCount = 0

        fun classifyTarget(entryName: String): Pair<String, File>? {
            val sanitized = entryName.replace('\\', '/').trimStart('/')
            if (sanitized.isBlank() ||
                sanitized.startsWith("__MACOSX/") ||
                sanitized.substringAfterLast('/').startsWith("._") ||
                sanitized.equals(".DS_Store", ignoreCase = true)
            ) {
                return null
            }

            val lower = sanitized.lowercase(Locale.ROOT)
            val ext = lower.substringAfterLast('.', "")
            return when {
                ext in STRICT_FONT_EXTS && wantsFonts -> {
                    "font" to safeResolveChild(fontsOutDir, sanitized)
                }
                ext == "onnx" && wantsModels -> {
                    "onnx" to safeResolveChild(modelsOutDir, sanitized)
                }
                isCompanionWeightFile(lower) && wantsModels -> {
                    "weight" to safeResolveChild(modelsOutDir, sanitized)
                }
                else -> null
            }
        }

        fun checkEntryCount() {
            entryCount++
            if (entryCount > MAX_ENTRIES) {
                throw IllegalStateException("Archive exceeds $MAX_ENTRIES entries limit.")
            }
        }

        try {
            when (archiveItem.kind) {
                ImportableFileKind.ARCHIVE_ZIP -> {
                    if (localFile != null) {
                        ZipFile(localFile).use { zip ->
                            val entries = zip.entries()
                            while (entries.hasMoreElements()) {
                                val entry = entries.nextElement()
                                if (entry.isDirectory) continue
                                checkEntryCount()
                                val resolved = classifyTarget(entry.name)
                                if (resolved == null) {
                                    skippedCount++
                                    continue
                                }
                                checkStorageSpace(resolved.second.parentFile ?: tempWorkRoot, entry.size)
                                zip.getInputStream(entry).use { inp ->
                                    copyStreaming(inp, resolved.second, tempWorkRoot)
                                }
                            }
                        }
                    } else if (contentUri != null) {
                        val rawStream = context.contentResolver.openInputStream(contentUri)
                            ?: return UniversalArchiveExtractionOutcome(errorMessage = "Cannot open ${archiveItem.displayName}.")
                        var fallbackNeeded = false
                        rawStream.use { input ->
                            try {
                                ZipArchiveInputStream(BufferedInputStream(input, STREAM_BUFFER_BYTES)).use { zis ->
                                    while (true) {
                                        val entry = zis.nextEntry ?: break
                                        if (entry.isDirectory) continue
                                        checkEntryCount()
                                        val resolved = classifyTarget(entry.name)
                                        if (resolved == null) {
                                            skippedCount++
                                            continue
                                        }
                                        checkStorageSpace(resolved.second.parentFile ?: tempWorkRoot, entry.size)
                                        copyStreaming(zis, resolved.second, tempWorkRoot)
                                    }
                                }
                            } catch (_: Throwable) {
                                fallbackNeeded = true
                            }
                        }
                        if (fallbackNeeded) {
                            fontsOutDir.deleteRecursively(); fontsOutDir.mkdirs()
                            modelsOutDir.deleteRecursively(); modelsOutDir.mkdirs()
                            entryCount = 0
                            skippedCount = 0
                            val stagedZip = File(tempWorkRoot, "staged_${UUID.randomUUID()}.zip")
                            try {
                                checkStorageSpace(tempWorkRoot, archiveItem.sizeBytes)
                                context.contentResolver.openInputStream(contentUri)?.use { inp ->
                                    copyStreaming(inp, stagedZip, tempWorkRoot)
                                } ?: return UniversalArchiveExtractionOutcome(errorMessage = "Cannot open ${archiveItem.displayName}.")
                                ZipFile(stagedZip).use { zip ->
                                    val entries = zip.entries()
                                    while (entries.hasMoreElements()) {
                                        val entry = entries.nextElement()
                                        if (entry.isDirectory) continue
                                        checkEntryCount()
                                        val resolved = classifyTarget(entry.name)
                                        if (resolved == null) {
                                            skippedCount++
                                            continue
                                        }
                                        checkStorageSpace(resolved.second.parentFile ?: tempWorkRoot, entry.size)
                                        zip.getInputStream(entry).use { inp ->
                                            copyStreaming(inp, resolved.second, tempWorkRoot)
                                        }
                                    }
                                }
                            } finally {
                                runCatching { stagedZip.delete() }
                            }
                        }
                    }
                }

                ImportableFileKind.ARCHIVE_TAR -> {
                    val stream: InputStream = localFile?.let { BufferedInputStream(FileInputStream(it), STREAM_BUFFER_BYTES) }
                        ?: contentUri?.let { context.contentResolver.openInputStream(it)?.let { s -> BufferedInputStream(s, STREAM_BUFFER_BYTES) } }
                        ?: return UniversalArchiveExtractionOutcome(errorMessage = "Cannot open ${archiveItem.displayName}.")

                    stream.use { bis ->
                        TarArchiveInputStream(bis).use { tis ->
                            while (true) {
                                @Suppress("DEPRECATION")
                                val entry = tis.nextTarEntry ?: break
                                if (entry.isDirectory) continue
                                checkEntryCount()
                                val resolved = classifyTarget(entry.name)
                                if (resolved == null) {
                                    skippedCount++
                                    continue
                                }
                                checkStorageSpace(resolved.second.parentFile ?: tempWorkRoot, entry.size)
                                copyStreaming(tis, resolved.second, tempWorkRoot)
                            }
                        }
                    }
                }

                ImportableFileKind.ARCHIVE_RAR -> {
                    val stagedRar: File?
                    val rarFileToRead = if (localFile != null) {
                        stagedRar = null
                        localFile
                    } else {
                        val tmp = File(tempWorkRoot, "staged_${UUID.randomUUID()}.rar")
                        checkStorageSpace(tempWorkRoot, archiveItem.sizeBytes)
                        context.contentResolver.openInputStream(contentUri!!)?.use { inp ->
                            copyStreaming(inp, tmp, tempWorkRoot)
                        } ?: return UniversalArchiveExtractionOutcome(errorMessage = "Cannot open ${archiveItem.displayName}.")
                        stagedRar = tmp
                        tmp
                    }

                    try {
                        Archive(rarFileToRead).use { rar ->
                            if (rar.isEncrypted) {
                                return UniversalArchiveExtractionOutcome(
                                    errorMessage = "Encrypted RAR archives are not supported."
                                )
                            }
                            while (true) {
                                val header = rar.nextFileHeader() ?: break
                                if (header.isDirectory) continue
                                if (header.isEncrypted) {
                                    return UniversalArchiveExtractionOutcome(
                                        errorMessage = "Encrypted RAR entries cannot be extracted safely."
                                    )
                                }
                                checkEntryCount()
                                val resolved = classifyTarget(header.fileName)
                                if (resolved == null) {
                                    skippedCount++
                                    continue
                                }
                                checkStorageSpace(resolved.second.parentFile ?: tempWorkRoot, header.fullUnpackSize)
                                rar.getInputStream(header).use { inp ->
                                    copyStreaming(inp, resolved.second, tempWorkRoot)
                                }
                            }
                        }
                    } finally {
                        stagedRar?.let { runCatching { it.delete() } }
                    }
                }

                else -> {
                    return UniversalArchiveExtractionOutcome(
                        errorMessage = "Unsupported archive format: ${archiveItem.displayName}"
                    )
                }
            }
        } catch (e: RarException) {
            return UniversalArchiveExtractionOutcome(
                skippedCount = skippedCount,
                errorMessage = "Unable to extract RAR archive (may be RAR5, encrypted, or corrupted): ${e.localizedMessage ?: "error"}"
            )
        } catch (e: SecurityException) {
            return UniversalArchiveExtractionOutcome(
                skippedCount = skippedCount,
                errorMessage = e.message ?: "Blocked unsafe path inside archive."
            )
        } catch (e: InsufficientStorageException) {
            return UniversalArchiveExtractionOutcome(
                skippedCount = skippedCount,
                errorMessage = e.message ?: "Insufficient device storage for extraction."
            )
        } catch (t: Throwable) {
            return UniversalArchiveExtractionOutcome(
                skippedCount = skippedCount,
                errorMessage = "Failed to extract ${archiveItem.displayName}: ${t.localizedMessage ?: t::class.java.simpleName}"
            )
        }

        val extractedFonts = fontsOutDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase(Locale.ROOT) in STRICT_FONT_EXTS }
            .map { file ->
                ExtractedArchiveCandidate(
                    relativePath = file.relativeTo(fontsOutDir).path,
                    file = file,
                    displayName = file.name
                )
            }
            .toList()

        val extractedOnnx = modelsOutDir.walkTopDown()
            .filter { it.isFile && it.extension.lowercase(Locale.ROOT) == "onnx" && it.length() > 16L }
            .toList()

        // Never return orphaned weight files when no .onnx model was extracted
        if (extractedOnnx.isEmpty() && modelsOutDir.exists()) {
            runCatching { modelsOutDir.deleteRecursively() }
        }

        val errorMsg = if (extractedFonts.isEmpty() && extractedOnnx.isEmpty()) {
            when (importContext) {
                UniversalImportContext.FONTS_ONLY -> "No .ttf or .otf fonts found inside ${archiveItem.displayName}."
                UniversalImportContext.MODELS_ONLY -> "No .onnx models found inside ${archiveItem.displayName}."
                UniversalImportContext.ALL -> "No supported .ttf/.otf fonts or .onnx models found inside ${archiveItem.displayName}."
            }
        } else {
            null
        }

        return UniversalArchiveExtractionOutcome(
            fontCandidates = extractedFonts,
            modelExtractionRoot = if (extractedOnnx.isNotEmpty()) modelsOutDir else null,
            onnxFiles = extractedOnnx,
            skippedCount = skippedCount,
            errorMessage = errorMsg
        )
    }

    private fun safeResolveChild(rootDir: File, relativeSanitizedPath: String): File {
        val cleanSegments = relativeSanitizedPath
            .split('/')
            .filter { it.isNotBlank() && it != "." }
        if (cleanSegments.isEmpty() || cleanSegments.any { it == ".." }) {
            throw SecurityException("Blocked unsafe archive path: $relativeSanitizedPath")
        }
        val outFile = File(rootDir, cleanSegments.joinToString(File.separator))
        val rootCanonical = rootDir.canonicalPath
        val outCanonical = outFile.canonicalPath
        if (!outCanonical.startsWith(rootCanonical + File.separator)) {
            throw SecurityException("Blocked archive path traversal: $relativeSanitizedPath")
        }
        return outFile
    }

    private fun copyStreaming(input: InputStream, destFile: File, spaceProbeDir: File) {
        destFile.parentFile?.mkdirs()
        val buf = ByteArray(STREAM_BUFFER_BYTES)
        var bytesSinceCheck = 0L
        FileOutputStream(destFile).use { fos ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                fos.write(buf, 0, n)
                bytesSinceCheck += n
                if (bytesSinceCheck >= 64L * 1024L * 1024L) {
                    bytesSinceCheck = 0L
                    checkStorageSpace(spaceProbeDir, 1L)
                }
            }
        }
    }

    private fun checkStorageSpace(probeDir: File, requiredBytes: Long) {
        val target = if (probeDir.exists()) probeDir else (probeDir.parentFile ?: context.filesDir)
        val available = runCatching {
            val stat = StatFs(target.absolutePath)
            stat.availableBytes
        }.getOrElse { target.usableSpace }
        val needed = if (requiredBytes > 0L) {
            requiredBytes + STORAGE_SAFETY_HEADROOM_BYTES
        } else {
            STORAGE_SAFETY_HEADROOM_BYTES
        }
        if (available in 1 until needed) {
            throw InsufficientStorageException(
                "Insufficient storage space to extract archive cleanly."
            )
        }
    }

    private fun isCompanionWeightFile(lowerName: String): Boolean {
        if (lowerName.endsWith(".onnx.data") || lowerName.endsWith(".onnx_data")) return true
        if (SHARDED_DATA_REGEX.matches(lowerName)) return true
        val ext = lowerName.substringAfterLast('.', "")
        return ext in COMPANION_WEIGHT_EXTENSIONS
    }

    private class InsufficientStorageException(message: String) : IllegalStateException(message)
}
