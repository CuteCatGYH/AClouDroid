package app.acloudroid.qwq.util

import org.json.JSONObject

/**
 * Normalizes upload failure strings before rendering in compact queue rows and status banners.
 *
 * Older builds persisted multi-line indented CloudKit JSON verbatim (`Status 413: {\n  "uuid" : ...`),
 * which filled two-line subtitles before `serverErrorCode` / `reason` was ever visible.
 */
object UploadErrorFormatter {

    const val QUOTA_FULL_MESSAGE = "iCloud 储存空间已满，请清理或升级 iCloud+"

    private val WHITESPACE_RUN = Regex("""\s+""")

    fun isQuotaExceeded(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return raw.contains("QUOTA_EXCEEDED", ignoreCase = true) ||
            raw.contains("OVER_QUOTA", ignoreCase = true) ||
            raw.contains("储存空间已满") ||
            raw.contains("storage space quota exceeded", ignoreCase = true) ||
            raw.contains("Quota exceeded", ignoreCase = true)
    }

    fun formatQueueErrorBrief(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        if (isQuotaExceeded(trimmed)) return QUOTA_FULL_MESSAGE

        val braceStart = trimmed.indexOf('{')
        if (braceStart >= 0) {
            val prefix = trimmed.substring(0, braceStart).trim().trimEnd(':').trim()
            val jsonCandidate = trimmed.substring(braceStart)
            extractCloudKitBrief(jsonCandidate)?.let { summary ->
                return if (prefix.isNotEmpty() && !summary.startsWith(prefix, ignoreCase = true)) {
                    "$prefix: $summary"
                } else {
                    summary
                }
            }
        }

        return trimmed.replace(WHITESPACE_RUN, " ")
    }

    private fun extractCloudKitBrief(jsonStr: String): String? {
        return try {
            val obj = JSONObject(jsonStr)
            val code = obj.optString("serverErrorCode").trim()
                .ifBlank { obj.optString("errorClass").trim() }
                .ifBlank { obj.optString("error").trim() }
            val reason = obj.optString("reason").trim()
                .ifBlank { obj.optString("errorMessage").trim() }
            when {
                code.isNotEmpty() && reason.isNotEmpty() && !reason.equals(code, ignoreCase = true) ->
                    "$code: $reason"
                code.isNotEmpty() -> code
                reason.isNotEmpty() -> reason
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }
}
