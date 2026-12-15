package app.acloudroid.qwq.feature.photos.data

import android.content.Context
import android.net.Uri
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.Base64

enum class OpenFailureKind {
    SOURCE_DELETED,
    PERMISSION_DENIED,
    TRANSIENT
}

/**
 * Shared pure-Kotlin policies for photo backup enqueue deduplication and source-open failures.
 */
object UploadQueueGuards {

    fun classifyOpenFailure(error: Throwable?): OpenFailureKind {
        if (error == null) return OpenFailureKind.TRANSIENT
        val chain = generateSequence(error) { it.cause }
        for (t in chain) {
            if (t is SecurityException) {
                return OpenFailureKind.PERMISSION_DENIED
            }
            if (t is FileNotFoundException) {
                return OpenFailureKind.SOURCE_DELETED
            }
            val msg = t.message.orEmpty()
            if (msg.contains("No item at", ignoreCase = true) ||
                msg.contains("ENOENT", ignoreCase = true) ||
                msg.contains("No such file", ignoreCase = true)
            ) {
                return OpenFailureKind.SOURCE_DELETED
            }
        }
        return OpenFailureKind.TRANSIENT
    }

    /**
     * Returns a stable deduplication key when both [filename] and positive [fileSize] are known.
     */
    fun nameSizeKey(filename: String, fileSize: Long): String? {
        if (filename.isBlank() || fileSize <= 0L) return null
        return "$filename|$fileSize"
    }

    /**
     * Checks whether a persisted `displayName|size|dateModified` key represents the same
     * `(filename, fileSize)` pair without SQL LIKE wildcard pitfalls (`_`, `%`).
     */
    fun matchesConfirmedFingerprintKey(
        contentKey: String,
        filename: String,
        fileSize: Long
    ): Boolean {
        if (filename.isBlank() || fileSize <= 0L) return false
        return contentKey.startsWith("$filename|$fileSize|")
    }

    /**
     * Returns true only if [candidateSha256] is non-blank and matches at least one non-blank hash
     * in [existingHashes]. Ensures same-name/same-size files with different bytes are not skipped.
     */
    fun isContentDuplicate(
        candidateSha256: String?,
        existingHashes: Iterable<String?>
    ): Boolean {
        if (candidateSha256.isNullOrBlank()) return false
        return existingHashes.any { !it.isNullOrBlank() && it == candidateSha256 }
    }

    /**
     * Streams content at [uri] to compute standard Base64 SHA-256 (matching Go `LocalSha256`).
     * Intended to be called lazily ONLY on rare `(filename, fileSize)` collisions.
     */
    fun computeSha256Base64(context: Context, uri: Uri): String? {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            context.contentResolver.openInputStream(uri)?.use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    md.update(buf, 0, read)
                }
            } ?: return null
            Base64.getEncoder().encodeToString(md.digest())
        } catch (_: Exception) {
            null
        }
    }
}
