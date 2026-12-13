package app.acloudroid.qwq.util

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log

/**
 * Validates URIs received from external callers (e.g., ACTION_SEND / ACTION_SEND_MULTIPLE)
 * to prevent confused-deputy attacks where a malicious app tricks this app into reading its
 * own private files via `file://` or its own exported FileProvider / MediaProvider authorities.
 */
object ExternalUriValidator {

    private const val TAG = "ExternalUriValidator"
    private const val BASE_PACKAGE = "app.acloudroid.qwq"

    /**
     * Checks a raw [uri] against the app's own [context.packageName] (and base package).
     */
    fun isSafeExternalShareUri(context: Context, uri: Uri): Boolean {
        val allowed = isSafeExternalShareUri(
            scheme = uri.scheme,
            authority = uri.authority,
            appPackageName = context.packageName
        )
        if (!allowed) {
            Log.w(TAG, "Blocked unsafe share URI: scheme=${uri.scheme}, authority=${uri.authority}")
        }
        return allowed
    }

    /**
     * Variant usable when [Context] is unavailable (e.g., intent extraction without context).
     * Blocks non-content schemes and known package authorities (`app.acloudroid.qwq` / `.debug`).
     */
    fun isSafeExternalShareUri(uri: Uri): Boolean {
        val allowed = isSafeExternalShareUri(
            scheme = uri.scheme,
            authority = uri.authority,
            appPackageName = BASE_PACKAGE
        )
        if (!allowed) {
            Log.w(TAG, "Blocked unsafe share URI: scheme=${uri.scheme}, authority=${uri.authority}")
        }
        return allowed
    }

    /**
     * Pure-JVM testable check for external share URIs.
     *
     * Rules:
     * 1. Only `content://` scheme is accepted (`file://` and others are rejected).
     * 2. Authority must be non-blank and must NOT belong to this app (exact package,
     *    `<package>.*` such as `.fileprovider`, `.cloudmedia`, `.documents`, or `<basePackage>.*`).
     */
    internal fun isSafeExternalShareUri(
        scheme: String?,
        authority: String?,
        appPackageName: String
    ): Boolean {
        if (!scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true)) {
            return false
        }
        // Strip optional userinfo if malformed authority contains '@'
        val rawAuth = authority?.substringAfterLast('@')?.trim()?.lowercase().orEmpty()
        if (rawAuth.isBlank()) return false

        val pkg = appPackageName.trim().lowercase()
        val blockedPrefixes = buildSet {
            if (pkg.isNotBlank()) add(pkg)
            add(BASE_PACKAGE)
            add("$BASE_PACKAGE.debug")
        }
        for (prefix in blockedPrefixes) {
            if (rawAuth == prefix || rawAuth.startsWith("$prefix.")) {
                return false
            }
        }
        return true
    }

    /**
     * Sanitizes a file extension so it contains only alphanumeric ASCII characters (`[a-zA-Z0-9]`),
     * lowercase, capped at 10 characters. Prevents `/` or `..` path traversal when constructing temp filenames.
     */
    fun sanitizeExtension(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val cleaned = buildString {
            for (ch in raw) {
                if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9') {
                    append(ch.lowercaseChar())
                    if (length >= 10) break
                }
            }
        }
        return cleaned
    }
}
