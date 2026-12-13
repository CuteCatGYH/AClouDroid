package app.acloudroid.qwq.util

/**
 * Scrubs sensitive authentication tokens, cookies, DSIDs, and signed download URL query
 * parameters from diagnostic log exports before writing them to shareable archives.
 */
object LogSanitizer {

    private val COOKIE_HEADER_REGEX = Regex("""(?i)\b(Cookie|Set-Cookie)\s*:\s*[^\r\n]+""")
    private val AUTH_HEADER_REGEX = Regex("""(?i)\bAuthorization\s*:\s*[^\r\n]+""")
    private val APPLE_WEBAUTH_REGEX = Regex("""(?i)(X-APPLE-WEBAUTH-[A-Za-z0-9_-]+)\s*=\s*[^;\s,"']+""")
    private val JSON_DSID_REGEX = Regex("""(?i)"dsid"\s*:\s*"?\d+"?""")
    private val QUERY_DSID_REGEX = Regex("""(?i)\bdsid=\d+\b""")
    private val SIGNED_URL_QUERY_REGEX = Regex(
        """(https?://[^\s"']*(?:icloud-content\.com|icloud\.com|apple\.com)[^\s"']*?\?)([^\s"']+)""",
        RegexOption.IGNORE_CASE
    )
    private val SENSITIVE_QUERY_PARAM_REGEX = Regex(
        """(?i)\b(token|signature|sig|ck|e|v|f|r|a|x-apple-auth|trustToken)=[^&\s"']+"""
    )
    private val INIT_SESSION_DUMP_REGEX = Regex("""Go InitSession returned:[^\r\n]*""")

    fun sanitize(raw: String): String {
        if (raw.isEmpty()) return raw
        var out = raw
        out = INIT_SESSION_DUMP_REGEX.replace(out, "Go InitSession returned: [REDACTED]")
        out = COOKIE_HEADER_REGEX.replace(out) { "${it.groupValues[1]}: [REDACTED]" }
        out = AUTH_HEADER_REGEX.replace(out, "Authorization: [REDACTED]")
        out = APPLE_WEBAUTH_REGEX.replace(out) { "${it.groupValues[1]}=[REDACTED]" }
        out = JSON_DSID_REGEX.replace(out, "\"dsid\":\"[REDACTED]\"")
        out = QUERY_DSID_REGEX.replace(out, "dsid=[REDACTED]")
        out = SIGNED_URL_QUERY_REGEX.replace(out) { match ->
            val prefix = match.groupValues[1]
            val query = SENSITIVE_QUERY_PARAM_REGEX.replace(match.groupValues[2]) { qp ->
                "${qp.groupValues[1]}=[REDACTED]"
            }
            prefix + query
        }
        return out
    }
}
