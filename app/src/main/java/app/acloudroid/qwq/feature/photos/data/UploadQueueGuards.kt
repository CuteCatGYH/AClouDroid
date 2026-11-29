package app.acloudroid.qwq.feature.photos.data

import java.io.FileNotFoundException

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
}
