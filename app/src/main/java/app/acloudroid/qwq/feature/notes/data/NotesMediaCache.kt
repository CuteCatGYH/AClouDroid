package app.acloudroid.qwq.feature.notes.data

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Sandbox disk cache under `cacheDir/notes_media/` for downloaded Note images,
 * PaperKit preview PNGs, thumbnails, and m4a voice memos.
 */
class NotesMediaCache(
    context: Context,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
) {
    private val cacheDir = File(context.cacheDir, DIR_NAME).apply { mkdirs() }

    fun fileForKey(key: String, extension: String = "bin"): File {
        cacheDir.mkdirs()
        val cleanExt = extension.trim().trimStart('.').lowercase()
            .replace(Regex("[^a-z0-9]"), "")
            .ifBlank { "bin" }
        val safeKey = sha256Hex(key)
        return File(cacheDir, "$safeKey.$cleanExt")
    }

    fun tempFileFor(target: File): File {
        target.parentFile?.mkdirs()
        return File(cacheDir, "${target.name}.tmp.${System.nanoTime()}")
    }

    fun trimIfNeeded(protectedFile: File? = null) {
        val files = cacheDir.listFiles() ?: return
        val total = files.sumOf { it.length() }
        if (total <= maxCacheBytes) return

        var remaining = total
        val sorted = files
            .filter { it != protectedFile && !it.name.contains(".tmp.") }
            .sortedBy { it.lastModified() }
        for (f in sorted) {
            if (remaining <= (maxCacheBytes * 0.8).toLong()) break
            val size = f.length()
            if (f.delete()) {
                remaining -= size
            }
        }
    }

    fun clearAll() {
        cacheDir.listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(32)
    }

    companion object {
        const val DIR_NAME = "notes_media"
        const val DEFAULT_MAX_CACHE_BYTES = 256L * 1024L * 1024L
    }
}
