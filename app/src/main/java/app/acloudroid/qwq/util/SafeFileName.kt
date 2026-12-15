package app.acloudroid.qwq.util

import java.io.File
import java.security.MessageDigest

/**
 * Sanitizes untrusted/remote file names and enforces canonical-path containment inside a target
 * directory to prevent path traversal (`../`, `/`, `\`, NUL bytes).
 */
object SafeFileName {

    private val ILLEGAL_CHARS_REGEX = Regex("""[/\\:*?"<>|\u0000-\u001F]""")

    fun sanitizeFileName(raw: String?, fallback: String = "file"): String {
        val safeFallback = fallback.ifBlank { "file" }
        val base = raw?.trim().orEmpty()
        if (base.isEmpty() || base == "." || base == "..") return safeFallback

        var cleaned = ILLEGAL_CHARS_REGEX.replace(base, "_")
            .replace("..", "_")
            .trim()
            .trimEnd('.')
            .take(180)
        if (cleaned.isBlank() || cleaned == "." || cleaned == "..") {
            cleaned = safeFallback
        }
        return cleaned
    }

    fun resolveChildSafely(parentDir: File, fileName: String, fallback: String = "file"): File {
        val safeName = sanitizeFileName(fileName, fallback)
        val parentCanonical = parentDir.canonicalFile
        val candidate = File(parentCanonical, safeName).canonicalFile
        val parentPath = parentCanonical.path
        val candidatePath = candidate.path
        val expectedPrefix = if (parentPath.endsWith(File.separator)) parentPath else "$parentPath${File.separator}"
        require(candidatePath.startsWith(expectedPrefix)) {
            "Resolved path escapes target directory: $safeName"
        }
        return candidate
    }

    /** Returns lowercase SHA-256 hex digest for collision-free cache filenames. */
    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Resolves a collision-free cache thumbnail file inside [thumbDir] for a Drive item id. */
    fun driveThumbFile(thumbDir: File, drivewsid: String): File {
        val key = sha256Hex(drivewsid).take(32)
        return resolveChildSafely(thumbDir, "$key.jpg", fallback = "thumb.jpg")
    }
}
