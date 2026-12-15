package app.acloudroid.qwq.util

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/**
 * Navigation verdict for URLs encountered inside session-bearing WebViews.
 */
enum class WebNavDecision {
    /** Trusted Apple/iCloud HTTPS origin allowed inside the authenticated WebView. */
    ALLOW_IN_WEBVIEW,

    /** External third-party HTTPS link; open in system browser outside cookie-bearing WebView. */
    OPEN_EXTERNAL_HTTPS,

    /** Dangerous scheme (`http://`, `file://`, `content://`, `javascript:`, userinfo, etc.); block. */
    BLOCK
}

/**
 * Centralized HTTPS and Apple/iCloud host validation helpers shared across image loaders,
 * network downloaders, WebViews, and providers.
 */
object AppleUrlPolicy {

    private val TRUSTED_ICLOUD_API_DOMAINS = setOf(
        "icloud.com",
        "icloud.com.cn"
    )

    private val TRUSTED_CDN_DOMAINS = setOf(
        "icloud-content.com",
        "icloud-content.com.cn"
    )

    private val TRUSTED_APPLE_DOMAINS = setOf(
        "icloud.com",
        "icloud.com.cn",
        "icloud-content.com",
        "icloud-content.com.cn",
        "apple.com",
        "mzstatic.com"
    )

    private val IPV4_LITERAL_REGEX = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")

    fun normalizeHost(host: String?): String =
        host?.trim()?.trimEnd('.')?.lowercase().orEmpty()

    fun hostMatchesAny(host: String?, domains: Set<String>): Boolean {
        val h = normalizeHost(host)
        if (h.isEmpty()) return false
        return domains.any { d -> h == d || h.endsWith(".$d") }
    }

    /** True only for Apple API/web hosts (`icloud.com`, `icloud.com.cn` and subdomains), excluding CDN hosts. */
    fun isTrustedICloudApiHost(host: String?): Boolean =
        hostMatchesAny(host, TRUSTED_ICLOUD_API_DOMAINS) && !hostMatchesAny(host, TRUSTED_CDN_DOMAINS)

    /** True only for iCloud CDN hosts (`icloud-content.com`, `icloud-content.com.cn` and subdomains). */
    fun isTrustedCdnHost(host: String?): Boolean =
        hostMatchesAny(host, TRUSTED_CDN_DOMAINS)

    /** True for trusted Apple/iCloud/CDN domains (`*.icloud.com*`, `*.icloud-content.com*`, `*.apple.com`, `*.mzstatic.com`). */
    fun isTrustedAppleHost(host: String?): Boolean =
        hostMatchesAny(host, TRUSTED_APPLE_DOMAINS)

    /** True only when [rawUrl] is an HTTPS URL without userinfo pointing to an iCloud API host. */
    fun isTrustedICloudApiUrl(rawUrl: String?): Boolean {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return false
        if (!parsed.scheme.equals("https", ignoreCase = true)) return false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
        return isTrustedICloudApiHost(parsed.host)
    }

    /** True only when [rawUrl] is an HTTPS URL without userinfo pointing to a trusted Apple/iCloud/CDN domain. */
    fun isTrustedAppleHttpsUrl(rawUrl: String?): Boolean {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return false
        if (!parsed.scheme.equals("https", ignoreCase = true)) return false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
        return isTrustedAppleHost(parsed.host)
    }

    /**
     * Evaluates a URL for AI model downloads:
     * - Rejects userinfo (`user:pass@`) and non-HTTP(S) schemes (`file://`, `content://`).
     * - Accepts any `https://` endpoint (including public HuggingFace/CDN mirrors whose hashes are SHA-256 verified).
     * - Allows `http://` ONLY for loopback or private LAN hosts (no public cleartext HTTP).
     */
    fun isSafeModelDownloadUrl(rawUrl: String?, allowLoopbackOrLanHttp: Boolean = true): Boolean {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
        return when (parsed.scheme.lowercase()) {
            "https" -> true
            "http" -> allowLoopbackOrLanHttp && isLoopbackOrPrivateLanHost(parsed.host)
            else -> false
        }
    }

    /**
     * Checks whether [rawHost] is a loopback or private LAN hostname/IP literal without
     * performing blocking DNS resolution on arbitrary domain names.
     */
    fun isLoopbackOrPrivateLanHost(rawHost: String?): Boolean {
        val bare = normalizeHost(rawHost).removeSurrounding("[", "]")
        if (bare.isEmpty()) return false
        if (bare == "localhost" || bare.endsWith(".local")) return true

        if (IPV4_LITERAL_REGEX.matches(bare)) {
            val parts = bare.split('.').map { it.toIntOrNull() ?: return false }
            if (parts.any { it !in 0..255 }) return false
            val (o0, o1) = parts[0] to parts[1]
            return o0 == 127 ||
                o0 == 10 ||
                (o0 == 172 && o1 in 16..31) ||
                (o0 == 192 && o1 == 168) ||
                (o0 == 169 && o1 == 254)
        }

        if (bare.contains(':')) {
            val addr = runCatching { InetAddress.getByName(bare) }.getOrNull() ?: return false
            val bytes = addr.address
            val isUla = bytes.size == 16 && (bytes[0].toInt() and 0xFE) == 0xFC
            return addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress || isUla
        }
        return false
    }

    /** Classifies a WebView navigation request for session-bearing iCloud views. */
    fun classifyWebNavigation(rawUrl: String?): WebNavDecision {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return WebNavDecision.BLOCK
        if (!parsed.scheme.equals("https", ignoreCase = true)) return WebNavDecision.BLOCK
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return WebNavDecision.BLOCK
        return if (isTrustedAppleHost(parsed.host)) {
            WebNavDecision.ALLOW_IN_WEBVIEW
        } else {
            WebNavDecision.OPEN_EXTERNAL_HTTPS
        }
    }

    fun safeUrlHost(rawUrl: String?): String =
        rawUrl?.trim()?.toHttpUrlOrNull()?.host ?: "<invalid>"

    /**
     * Opens an [HttpURLConnection] with `instanceFollowRedirects = false`, manually validating the
     * initial URL and every redirect hop against [allowUrl] and blocking `https -> http` downgrades.
     */
    @Throws(IOException::class, SecurityException::class)
    fun openValidatedConnection(
        initialUrl: String,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 30_000,
        userAgent: String = "AClouDroid",
        maxRedirects: Int = 5,
        allowUrl: (String) -> Boolean = ::isTrustedAppleHttpsUrl,
        configure: (HttpURLConnection) -> Unit = {}
    ): HttpURLConnection {
        var currentUrl = initialUrl.trim()
        if (!allowUrl(currentUrl)) {
            throw SecurityException("Blocked untrusted URL host=${safeUrlHost(currentUrl)}")
        }

        var redirects = 0
        while (true) {
            val conn = (URL(currentUrl).openConnection() as? HttpURLConnection)
                ?: throw SecurityException("Unsupported connection scheme for URL host=${safeUrlHost(currentUrl)}")
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", userAgent)
                configure(conn)

                val code = conn.responseCode
                if (code in 300..308 && code != HttpURLConnection.HTTP_NOT_MODIFIED) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) {
                        throw IOException("Missing redirect Location for HTTP $code")
                    }
                    if (redirects >= maxRedirects) {
                        throw IOException("Too many HTTP redirects (>$maxRedirects)")
                    }
                    val nextUrl = URL(URL(currentUrl), loc).toString()
                    if (currentUrl.startsWith("https://", ignoreCase = true) &&
                        !nextUrl.startsWith("https://", ignoreCase = true)
                    ) {
                        throw SecurityException("Blocked HTTPS downgrade redirect to host=${safeUrlHost(nextUrl)}")
                    }
                    if (!allowUrl(nextUrl)) {
                        throw SecurityException("Blocked untrusted redirect host=${safeUrlHost(nextUrl)}")
                    }
                    currentUrl = nextUrl
                    redirects++
                    continue
                }
                return conn
            } catch (t: Throwable) {
                conn.disconnect()
                throw t
            }
        }
    }
}
