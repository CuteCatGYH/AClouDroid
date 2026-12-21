package app.acloudroid.qwq.feature.drive.data

import android.content.Context
import android.util.Log
import app.acloudroid.qwq.util.SafeFileName
import java.io.File

/**
 * Manages the sandbox temporary preview cache directory (`cache/drive_preview/`).
 *
 * Preview files fetched for in-app viewing or FileProvider external Intent opening
 * are stored here temporarily, isolated from user's permanent Downloads folder.
 */
class DrivePreviewCache(private val context: Context) {

    private val previewDir: File
        get() = File(context.cacheDir, PREVIEW_DIR_NAME).also {
            if (!it.exists()) it.mkdirs()
        }

    /**
     * Returns a target file for [drivewsid] inside a per-item subdirectory (`drive_preview/<safeId>/<fileName>`).
     *
     * When [displayName] is provided, the on-disk filename matches the user-visible filename (preserving
     * Unicode/CJK characters safely via [SafeFileName]), so Android Sharesheet and external apps always
     * display and receive the real filename rather than an internal `FILE__com.apple.CloudDocs__...` ID.
     */
    fun getPreviewFile(drivewsid: String, extension: String, displayName: String? = null): File {
        val safeId = sanitize(drivewsid).ifBlank { "preview" }
        val itemDir = SafeFileName.resolveChildSafely(previewDir, safeId, fallback = "preview").also {
            if (it.exists() && !it.isDirectory) {
                it.delete()
            }
            if (!it.exists()) it.mkdirs()
        }
        val fileName = resolveFileName(safeId, extension, displayName)
        return SafeFileName.resolveChildSafely(itemDir, fileName, fallback = fallbackFileName(safeId, extension))
    }

    /**
     * Checks if a preview file for [drivewsid] already exists and is non-empty.
     *
     * If [expectedDisplayName] is provided and a legacy flat file (`drive_preview/<safeId>.<ext>`) or a
     * stale-named file under `drive_preview/<safeId>/` exists, it is renamed in-place so share/open Intents
     * immediately expose the up-to-date user-visible filename without re-downloading.
     */
    fun findPreviewFile(
        drivewsid: String,
        expectedDisplayName: String? = null,
        extension: String = ""
    ): File? {
        val safeId = sanitize(drivewsid).ifBlank { "preview" }
        val dir = previewDir
        val itemDir = File(dir, safeId)

        val existingInSubdir: File? = if (itemDir.isDirectory) {
            itemDir.listFiles()?.firstOrNull { it.isFile && it.length() > 0L }
        } else {
            null
        }
        val existingLegacy: File? = if (existingInSubdir == null) {
            dir.listFiles()?.firstOrNull { file ->
                file.isFile && (file.name == safeId || file.name.startsWith("$safeId.")) && file.length() > 0L
            }
        } else {
            null
        }
        val existing = existingInSubdir ?: existingLegacy ?: return null

        if (!expectedDisplayName.isNullOrBlank()) {
            val inferredExt = extension.ifBlank { existing.extension }
            val desiredFile = getPreviewFile(drivewsid, inferredExt, expectedDisplayName)
            if (existing.canonicalFile != desiredFile.canonicalFile) {
                if (desiredFile.exists()) desiredFile.delete()
                if (existing.renameTo(desiredFile)) {
                    return desiredFile
                }
            }
        }
        return existing
    }

    /**
     * Evicts preview files older than [maxAgeDays] or when the cache directory size exceeds [maxSizeBytes].
     */
    fun cleanOldPreviews(maxSizeBytes: Long = DEFAULT_MAX_CACHE_SIZE_BYTES, maxAgeDays: Int = DEFAULT_MAX_AGE_DAYS) {
        val dir = previewDir
        val entries = collectCachedFiles(dir)
        val now = System.currentTimeMillis()
        val maxAgeMs = maxAgeDays * 86_400_000L

        // 1. Remove files exceeding max age
        for (file in entries) {
            if (now - file.lastModified() > maxAgeMs) {
                deletePreviewEntry(file, dir)
            }
        }

        // 2. If total size still exceeds maxSizeBytes, delete LRU files
        val remainingFiles = collectCachedFiles(dir).sortedBy { it.lastModified() }
        var currentSize = remainingFiles.sumOf { it.length() }

        for (file in remainingFiles) {
            if (currentSize <= maxSizeBytes) break
            val len = file.length()
            if (deletePreviewEntry(file, dir)) {
                currentSize -= len
                Log.d(TAG, "Evicted preview file ${file.name} to enforce cache size limit")
            }
        }
    }

    /**
     * Clears all preview cache files.
     */
    fun clearAllPreviews() {
        previewDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun collectCachedFiles(root: File): List<File> {
        val out = mutableListOf<File>()
        val children = root.listFiles() ?: return out
        for (child in children) {
            if (child.isFile) {
                out += child
            } else if (child.isDirectory) {
                child.listFiles()?.filter { it.isFile }?.let { out.addAll(it) }
            }
        }
        return out
    }

    private fun deletePreviewEntry(file: File, root: File): Boolean {
        val parent = file.parentFile
        val deleted = file.delete()
        if (deleted && parent != null && parent != root && parent.listFiles().isNullOrEmpty()) {
            parent.delete()
        }
        return deleted
    }

    companion object {
        private const val TAG = "DrivePreviewCache"
        private const val PREVIEW_DIR_NAME = "drive_preview"
        private const val DEFAULT_MAX_CACHE_SIZE_BYTES = 200 * 1024 * 1024L // 200 MB
        private const val DEFAULT_MAX_AGE_DAYS = 3

        internal fun resolveFileName(safeId: String, extension: String, displayName: String?): String {
            val safeExt = sanitizeExtension(extension)
            val fallback = fallbackFileName(safeId, safeExt)
            if (displayName.isNullOrBlank()) return fallback
            val cleaned = SafeFileName.sanitizeFileName(displayName, fallback = fallback)
            return if (safeExt.isNotBlank() && !cleaned.endsWith(".$safeExt", ignoreCase = true)) {
                "$cleaned.$safeExt"
            } else {
                cleaned
            }
        }

        private fun fallbackFileName(safeId: String, safeExt: String): String =
            if (safeExt.isBlank()) safeId else "$safeId.$safeExt"

        internal fun sanitize(input: String): String {
            val cleaned = input.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            return if (cleaned.isBlank() || cleaned == "." || cleaned == "..") "preview" else cleaned
        }

        internal fun sanitizeExtension(ext: String): String {
            val trimmed = ext.trim().lowercase().removePrefix(".")
            return trimmed.replace(Regex("[^a-z0-9]"), "").take(16)
        }
    }
}
