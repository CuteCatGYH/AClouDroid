package app.acloudroid.qwq.data.session

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.TimeUnit

class SessionManager(
    context: Context,
    private val prefsOverride: SharedPreferences? = null
) {

    private val appContext = context.applicationContext ?: context
    private val avatarScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val avatarHttpClient: okhttp3.OkHttpClient by lazy {
        // Derived from the shared base client so all OkHttp users share one connection pool and
        // one dispatcher thread pool (see SharedOkHttpClient).
        app.acloudroid.qwq.util.SharedOkHttpClient.base.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** Shared mutex across all feature repositories to serialize Go core session initialization. */
    val sessionMutex = kotlinx.coroutines.sync.Mutex()

    /** Increments whenever the local cached account avatar file is written or cleared. */
    private val _avatarVersion = MutableStateFlow(0L)
    val avatarVersion: StateFlow<Long> = _avatarVersion.asStateFlow()

    /**
     * Pure in-memory Demo Mode flag. Never persisted as a real login (`KEY_IS_LOGGED_IN` remains
     * false) so killing the process never traps the user in Demo Mode or leaks fake credentials.
     */
    private val _isDemoMode = MutableStateFlow(false)
    val isDemoModeFlow: StateFlow<Boolean> = _isDemoMode.asStateFlow()

    @Volatile
    var isDemoMode: Boolean = false
        private set

    fun setDemoMode(enabled: Boolean) {
        isDemoMode = enabled
        _isDemoMode.value = enabled
    }

    /**
     * Persisted marker recording that local Room DBs currently hold seeded demo rows.
     * Used on cold start to clean up leftover demo data if the process was killed before exit.
     */
    fun hasDemoData(): Boolean = prefs.getBoolean(KEY_HAS_DEMO_DATA, false)

    fun setHasDemoData(hasDemo: Boolean) {
        prefs.edit().putBoolean(KEY_HAS_DEMO_DATA, hasDemo).apply()
    }

    /**
     * True when local DBs still contain cached data from a real Apple Account preserved via
     * "Re-login" (`preserveDataOwner = true`), so entering Demo Mode should warn before clearing.
     */
    fun hasPreservedRealAccountData(): Boolean =
        !isLoggedIn() && !hasDemoData() && !getDataOwnerDsid().isNullOrBlank()

    private val prefs: SharedPreferences by lazy {
        prefsOverride ?: initEncryptedPrefsWithFactory(
            deletePrefs = { appContext.deleteSharedPreferences(PREFS_NAME) },
            factory = { createEncryptedPrefs(appContext) }
        )
    }

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        return EncryptedSharedPreferences.create(
            PREFS_NAME,
            masterKeyAlias,
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun saveSession(
        cookieStr: String,
        isChinaMainland: Boolean,
        dsid: String? = null,
        ckDatabaseUrl: String? = null
    ) {
        val currentOwner = getDataOwnerDsid()
        prefs.edit().apply {
            putString(KEY_COOKIE_STR, cookieStr)
            putBoolean(KEY_IS_CHINA, isChinaMainland)
            putString(KEY_DSID, dsid)
            if (!dsid.isNullOrBlank() && currentOwner.isNullOrBlank()) {
                putString(KEY_DATA_OWNER_DSID, dsid)
            }
            putString(KEY_CK_DB_URL, ckDatabaseUrl)
            putBoolean(KEY_IS_LOGGED_IN, true)
            apply()
        }
    }

    fun setChinaMainland(isChinaMainland: Boolean) {
        prefs.edit().putBoolean(KEY_IS_CHINA, isChinaMainland).apply()
    }

    fun updateRouteInfo(dsid: String?, ckDatabaseUrl: String?) {
        val currentOwner = getDataOwnerDsid()
        prefs.edit().apply {
            putString(KEY_DSID, dsid)
            if (!dsid.isNullOrBlank() && currentOwner.isNullOrBlank()) {
                putString(KEY_DATA_OWNER_DSID, dsid)
            }
            putString(KEY_CK_DB_URL, ckDatabaseUrl)
            apply()
        }
    }

    fun getDataOwnerDsid(): String? = prefs.getString(KEY_DATA_OWNER_DSID, null)

    fun setDataOwnerDsidIfBlank(dsid: String?) {
        if (dsid.isNullOrBlank()) return
        if (getDataOwnerDsid().isNullOrBlank()) {
            prefs.edit().putString(KEY_DATA_OWNER_DSID, dsid).apply()
        }
    }

    fun clearSession(context: Context? = null, preserveDataOwner: Boolean = false) {
        val currentRegion = isChinaMainland()
        val anisetteUrl = getNativeAnisetteUrl()
        val preservedOwner = if (preserveDataOwner) {
            getDataOwnerDsid()?.takeIf { it.isNotBlank() }
                ?: getDsid()?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        prefs.edit().clear().apply()
        setChinaMainland(currentRegion)
        // A device setting, not an account credential: keep it so a re-login does not have to
        // retype it. The native credentials themselves are gone with the clear() above.
        setNativeAnisetteUrl(anisetteUrl)
        if (!preservedOwner.isNullOrBlank()) {
            prefs.edit().putString(KEY_DATA_OWNER_DSID, preservedOwner).apply()
        }
        // ...and the Go core's in-memory copy must go too, or a large upload queued for the new
        // account would still be sent with the old Apple ID (AGENTS §5.5).
        runCatching { com.getup.icloudcore.Icloudcore.nativeLogout() }
        cachedSessionGeneration = null
        if (context != null) {
            clearAvatarCache(context)
        }
    }

    /**
     * Native ("大文件上传") login blob returned by the Go core. Holds dsid + mmeAuthToken, never the
     * password. Lives in this encrypted store so [clearSession] wipes it with the web session:
     * it belongs to one Apple ID (AGENTS §5.5).
     */
    fun getNativeCredentials(): String? = prefs.getString(KEY_NATIVE_CREDENTIALS, null)

    fun saveNativeCredentials(json: String?) {
        prefs.edit().apply {
            if (json.isNullOrBlank()) remove(KEY_NATIVE_CREDENTIALS) else putString(KEY_NATIVE_CREDENTIALS, json)
            apply()
        }
    }

    /** Whether the user accepted the public-anisette disclaimer. Wiped with the session on purpose. */
    fun hasPublicAnisetteConsent(): Boolean = prefs.getBoolean(KEY_NATIVE_PUBLIC_CONSENT, false)

    fun setPublicAnisetteConsent(accepted: Boolean) {
        prefs.edit().putBoolean(KEY_NATIVE_PUBLIC_CONSENT, accepted).apply()
    }

    /** Where device fingerprints come from (public server by default, or scripts/anisette_server). */
    fun getNativeAnisetteUrl(): String =
        prefs.getString(KEY_NATIVE_ANISETTE_URL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_ANISETTE_URL

    fun setNativeAnisetteUrl(url: String) {
        prefs.edit().putString(KEY_NATIVE_ANISETTE_URL, url.trim()).apply()
    }

    fun getCookieString(): String? = prefs.getString(KEY_COOKIE_STR, null)

    @Volatile
    private var invalidatedTokens: Set<String> = emptySet()

    /**
     * Marks a specific `X-APPLE-WEBAUTH-TOKEN` value as dead (rejected by server with AUTH_EXPIRED / 401).
     * Once marked, [isTokenInvalidated] will return true for this token value, preventing
     * [app.acloudroid.qwq.ui.auth.CookieValidationResult.validate] from treating it as valid.
     */
    fun invalidateToken(tokenVal: String?) {
        if (!tokenVal.isNullOrBlank()) {
            val clean = tokenVal.trim().trim('"')
            if (clean.isNotBlank()) {
                invalidatedTokens = invalidatedTokens + clean
                android.util.Log.i("SessionManager", "Invalidated expired token (len=${clean.length})")
            }
        }
    }

    /**
     * Checks if a given `X-APPLE-WEBAUTH-TOKEN` value is known to be dead/rejected by Apple server.
     */
    fun isTokenInvalidated(tokenVal: String?): Boolean {
        if (tokenVal.isNullOrBlank()) return false
        val clean = tokenVal.trim().trim('"')
        return invalidatedTokens.contains(clean)
    }

    /**
     * Extracts the raw `X-APPLE-WEBAUTH-TOKEN` value from a cookie string.
     */
    fun extractAuthTokenValue(cookieStr: String?): String? {
        if (cookieStr.isNullOrBlank()) return null
        return cookieStr.split(';')
            .asSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("X-APPLE-WEBAUTH-TOKEN=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.trim()
            ?.trim('"')
    }

    /**
     * Attempts to read live cookies from Android's system [android.webkit.CookieManager] for the current region.
     *
     * If [android.webkit.CookieManager] contains valid credentials (`isValid == true`), this automatically
     * updates [SessionManager] if the stored cookie set differed, and returns the fresh cookie string.
     * Returns null if no fresh valid cookie string could be retrieved.
     */
    fun trySyncFreshCookiesFromWeb(): String? {
        val targetUrl = if (isChinaMainland()) "https://www.icloud.com.cn" else "https://www.icloud.com"
        val rawWebCookie = try {
            android.webkit.CookieManager.getInstance().getCookie(targetUrl)
        } catch (e: Exception) {
            android.util.Log.w("SessionManager", "Failed to query CookieManager: ${e.message}")
            null
        }

        if (rawWebCookie.isNullOrBlank()) return null

        val validation = app.acloudroid.qwq.ui.auth.CookieValidationResult.validate(rawWebCookie, this)
        if (!validation.isValid) return null

        val currentStored = getCookieString()
        if (currentStored != rawWebCookie) {
            android.util.Log.i(
                "SessionManager",
                "Auto-synced fresh cookies from WebView CookieManager (region=${if (isChinaMainland()) "cn" else "global"})"
            )
            // Preserve existing route metadata (dsid / ckDatabaseUrl); passing null here used to
            // wipe KEY_DSID while KEY_DATA_OWNER_DSID stayed set, making PhotoBackupWorker think
            // the active account was unresolved and skip every backup run indefinitely.
            saveSession(
                cookieStr = rawWebCookie,
                isChinaMainland = isChinaMainland(),
                dsid = getDsid(),
                ckDatabaseUrl = getCkDatabaseUrl()
            )
        }

        return rawWebCookie
    }

    /**
     * Pushes the freshest valid iCloud cookies (preferring live Go-refreshed cookies when present,
     * falling back to encrypted storage) into Android's [android.webkit.CookieManager] with an
     * explicit `Max-Age` so Chromium persists them instead of dropping them as ephemeral session
     * cookies across process restarts or Go token rotations.
     *
     * Must be invoked before `WebView.loadUrl(...)` for every authenticated iCloud WebView so the
     * embedded web UI never falls out of sync with the native Go session.
     */
    fun syncCookiesToWebView(
        cookieStrOverride: String? = null,
        isChinaOverride: Boolean? = null,
        webView: android.webkit.WebView? = null
    ): Boolean {
        val cookieStr = resolveLatestCookieStringForWebView(cookieStrOverride)
        if (cookieStr.isNullOrBlank()) return false

        val isChina = isChinaOverride ?: isChinaMainland()
        val targetUrl = if (isChina) "https://www.icloud.com.cn" else "https://www.icloud.com"
        val domain = if (isChina) ".icloud.com.cn" else ".icloud.com"
        val headers = buildWebViewCookieHeaders(cookieStr, domain)
        if (headers.isEmpty()) return false

        return runCatching {
            val cm = android.webkit.CookieManager.getInstance()
            cm.setAcceptCookie(true)
            if (webView != null) {
                cm.setAcceptThirdPartyCookies(webView, true)
            }
            for (header in headers) {
                cm.setCookie(targetUrl, header)
            }
            cm.flush()
            android.util.Log.i(
                "SessionManager",
                "Synced ${headers.size} cookies into WebView CookieManager ($domain)"
            )
            true
        }.onFailure { e ->
            android.util.Log.w("SessionManager", "Skipped WebView cookie sync: ${e.message}")
        }.getOrDefault(false)
    }

    private fun resolveLatestCookieStringForWebView(cookieStrOverride: String?): String? {
        if (!cookieStrOverride.isNullOrBlank()) return cookieStrOverride

        val goCookies = runCatching {
            com.getup.icloudcore.Icloudcore.getCurrentCookieString()
        }.getOrNull()?.takeIf { it.isNotBlank() }

        if (!goCookies.isNullOrBlank()) {
            val validation = app.acloudroid.qwq.ui.auth.CookieValidationResult.validate(goCookies, this)
            if (validation.isValid) {
                val stored = getCookieString()
                if (stored != goCookies) {
                    val isChina = isChinaMainland()
                    val dsid = getDsid()
                    val ckUrl = getCkDatabaseUrl()
                    avatarScope.launch {
                        runCatching {
                            saveSession(
                                cookieStr = goCookies,
                                isChinaMainland = isChina,
                                dsid = dsid,
                                ckDatabaseUrl = ckUrl
                            )
                        }
                    }
                }
                return goCookies
            }
        }

        return getCookieString()?.takeIf { it.isNotBlank() }
    }

    fun isChinaMainland(): Boolean = prefs.getBoolean(KEY_IS_CHINA, true)

    fun hasShownChinaUploadNotice(): Boolean = prefs.getBoolean(KEY_HAS_SHOWN_CHINA_UPLOAD_NOTICE, false)

    fun setHasShownChinaUploadNotice(shown: Boolean = true) {
        prefs.edit().putBoolean(KEY_HAS_SHOWN_CHINA_UPLOAD_NOTICE, shown).apply()
    }

    fun saveUserAvatarUrl(url: String?, context: Context) {
        if (url.isNullOrBlank()) return
        val clean = url.trim()
        if (!isTrustedAvatarUrl(clean)) {
            android.util.Log.w("SessionManager", "Rejected untrusted avatar URL host=${safeUrlHost(clean)}")
            return
        }

        prefs.edit().apply {
            putString(KEY_USER_AVATAR_URL, clean)
            putLong(KEY_AVATAR_LAST_UPDATED, System.currentTimeMillis())
            apply()
        }

        downloadAndCacheAvatarImage(context, clean)
    }

    fun getUserAvatarUrl(): String? = prefs.getString(KEY_USER_AVATAR_URL, null)

    fun getAvatarFile(context: Context): java.io.File {
        return java.io.File(context.cacheDir, "user_avatar_cache.png")
    }

    fun isAvatarExpired(context: Context, maxAgeMs: Long = 30L * 24 * 3600 * 1000): Boolean {
        val lastUpdated = prefs.getLong(KEY_AVATAR_LAST_UPDATED, 0L)
        val file = getAvatarFile(context)
        if (!file.exists() || file.length() <= 500) return true
        return (System.currentTimeMillis() - lastUpdated) > maxAgeMs
    }

    /**
     * Atomically writes validated avatar image bytes to local cache and bumps [avatarVersion]
     * so UI observers (e.g. Photos top-bar avatar) refresh immediately without app restart.
     */
    fun saveAvatarBytes(context: Context, bytes: ByteArray, sourceUrl: String? = null): Boolean {
        if (!isValidImageBytes(bytes)) return false
        return try {
            val targetFile = getAvatarFile(context)
            val tempFile = java.io.File(context.cacheDir, "user_avatar_cache.tmp")
            tempFile.writeBytes(bytes)
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                targetFile.writeBytes(bytes)
                tempFile.delete()
            }
            prefs.edit().apply {
                if (!sourceUrl.isNullOrBlank()) {
                    putString(KEY_USER_AVATAR_URL, sourceUrl.trim())
                }
                putLong(KEY_AVATAR_LAST_UPDATED, System.currentTimeMillis())
                apply()
            }
            _avatarVersion.value = _avatarVersion.value + 1L
            android.util.Log.i("SessionManager", "Saved avatar image to local cache (${targetFile.length()} bytes)")
            true
        } catch (e: Exception) {
            android.util.Log.w("SessionManager", "Failed to save avatar image bytes: ${e.message}")
            false
        }
    }

    fun downloadAndCacheAvatarImage(context: Context, imageUrl: String) {
        val cleanUrl = imageUrl.trim()
        if (!isTrustedAvatarUrl(cleanUrl)) {
            android.util.Log.w("SessionManager", "Blocked avatar download to untrusted host=${safeUrlHost(cleanUrl)}")
            return
        }
        val targetAppContext = context.applicationContext
        avatarScope.launch {
            try {
                val cookieStr = getCookieString()
                val isChina = isChinaMainland()
                val origin = if (isChina) "https://www.icloud.com.cn" else "https://www.icloud.com"

                val reqBuilder = okhttp3.Request.Builder()
                    .url(cleanUrl)
                    .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36")
                    .header("Origin", origin)
                    .header("Referer", "$origin/")

                if (!cookieStr.isNullOrBlank()) {
                    reqBuilder.header("Cookie", cookieStr)
                }

                avatarHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val bytes = resp.body?.bytes()
                        if (bytes != null && !saveAvatarBytes(targetAppContext, bytes, cleanUrl)) {
                            android.util.Log.w("SessionManager", "Avatar response was not an image (head=${bytes.take(8).joinToString("") { "%02x".format(it) }})")
                        }
                    } else {
                        android.util.Log.w("SessionManager", "Avatar download HTTP error: ${resp.code} host=${safeUrlHost(cleanUrl)}")
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("SessionManager", "Failed to cache avatar image locally: ${e.message}")
            }
        }
    }

    fun getLocalAvatarPath(context: Context): String? {
        val file = getAvatarFile(context)
        return if (file.exists() && file.length() > 500) file.absolutePath else null
    }

    fun clearAvatarCache(context: Context) {
        prefs.edit().remove(KEY_USER_AVATAR_URL).remove(KEY_AVATAR_LAST_UPDATED).apply()
        val file = getAvatarFile(context)
        if (file.exists()) file.delete()
        _avatarVersion.value = _avatarVersion.value + 1L
    }

    fun getDsid(): String? = prefs.getString(KEY_DSID, null)

    fun getCkDatabaseUrl(): String? = prefs.getString(KEY_CK_DB_URL, null)

    fun isLoggedIn(): Boolean = prefs.getBoolean(KEY_IS_LOGGED_IN, false) && !getCookieString().isNullOrBlank()

    @Volatile
    private var cachedSessionGeneration: Int? = null

    /**
     * Monotonic counter of the Go core session generation.
     *
     * Every rebuild of the Go-side [Session] mints new CDN signatures, which silently
     * invalidates every previously issued `cvws.icloud-content.com` download URL. Rows stamped
     * with an older generation are therefore known-stale and must be refreshed before use.
     */
    fun getSessionGeneration(): Int {
        val cached = cachedSessionGeneration
        if (cached != null) return cached
        val gen = prefs.getInt(KEY_SESSION_GENERATION, 0)
        cachedSessionGeneration = gen
        return gen
    }

    /** Increments and persists the session generation. Returns the new value. */
    fun bumpSessionGeneration(): Int {
        val next = getSessionGeneration() + 1
        prefs.edit().putInt(KEY_SESSION_GENERATION, next).apply()
        cachedSessionGeneration = next
        return next
    }

    companion object {
        private const val PREFS_NAME = "acloudroid_encrypted_session"
        private const val KEY_COOKIE_STR = "cookie_string"
        private const val KEY_IS_CHINA = "is_china_mainland"
        private const val KEY_DSID = "dsid"
        private const val KEY_DATA_OWNER_DSID = "data_owner_dsid"
        private const val KEY_CK_DB_URL = "ck_database_url"
        private const val KEY_IS_LOGGED_IN = "is_logged_in"
        private const val KEY_HAS_DEMO_DATA = "has_demo_data"
        private const val KEY_SESSION_GENERATION = "session_generation"
        private const val KEY_HAS_SHOWN_CHINA_UPLOAD_NOTICE = "has_shown_china_upload_notice"
        private const val KEY_USER_AVATAR_URL = "user_avatar_url"
        private const val KEY_AVATAR_LAST_UPDATED = "avatar_last_updated"
        private const val KEY_NATIVE_CREDENTIALS = "native_credentials"
        private const val KEY_NATIVE_ANISETTE_URL = "native_anisette_url"

        private const val KEY_NATIVE_PUBLIC_CONSENT = "native_public_anisette_consent"
        internal const val WEBVIEW_COOKIE_MAX_AGE_SECONDS = 30L * 24 * 3600

        /**
         * Formats a semicolon-delimited Cookie header string into individual `Set-Cookie` headers
         * suitable for Android's [android.webkit.CookieManager.setCookie].
         *
         * Filters out RFC 2965 `$`-attributes and empty values (such as cleared `Max-Age=0`
         * entries like `X-APPLE-WEBAUTH-HSA-LOGIN=`) and attaches `Max-Age` so WebView keeps
         * the credentials persistently across process restarts.
         */
        internal fun buildWebViewCookieHeaders(
            cookieStr: String,
            domain: String,
            maxAgeSeconds: Long = WEBVIEW_COOKIE_MAX_AGE_SECONDS
        ): List<String> {
            val cleanDomain = domain.trim()
            if (cookieStr.isBlank() || cleanDomain.isEmpty()) return emptyList()
            val out = ArrayList<String>()
            val seen = HashSet<String>()
            cookieStr.split(';').forEach { rawPair ->
                val pair = rawPair.trim()
                val eq = pair.indexOf('=')
                if (eq <= 0) return@forEach
                val k = pair.substring(0, eq).trim()
                val v = pair.substring(eq + 1).trim()
                if (k.isEmpty() || k.startsWith("$")) return@forEach
                val unquoted = v.trim('"')
                if (unquoted.isEmpty()) return@forEach
                if (seen.add(k.lowercase())) {
                    out.add("$k=$v; Domain=$cleanDomain; Path=/; Max-Age=$maxAgeSeconds; Secure")
                }
            }
            return out
        }

        /**
         * Default fingerprint provider: SideStore's public anisette server, verified on
         * 2026-11-25 for native login + a 1.38 GiB upload. Users can point the App at their own
         * Mac / Windows PC instead (scripts/anisette_server).
         */
        const val DEFAULT_ANISETTE_URL = "https://new.ani.sidestore.io/"

        /** Third-party servers: using one needs the user's explicit consent (disclaimer). */
        private val PUBLIC_ANISETTE_HOSTS = setOf(
            "new.ani.sidestore.io",
            "ani.sidestore.io",
            "ani.sidestore.zip",
            "ani.sidestore.app",
            "ani.jkcoxson.com",
            "mac-ani.jkcoxson.com",
            "ani.npeg.us"
        )

        /** True when [url] points at a known public (shared, third-party) anisette server. */
        fun isPublicAnisetteUrl(url: String): Boolean {
            val host = runCatching { java.net.URI(url.trim()).host }.getOrNull()?.lowercase() ?: return false
            return host in PUBLIC_ANISETTE_HOSTS
        }

        /**
         * Initializes encrypted preferences without ever falling back to plaintext storage.
         * On failure, clears potentially corrupted encrypted prefs once and retries; a second failure throws.
         */
        internal fun initEncryptedPrefsWithFactory(
            deletePrefs: () -> Unit,
            factory: () -> SharedPreferences
        ): SharedPreferences {
            return try {
                factory()
            } catch (firstEx: Exception) {
                runCatching {
                    android.util.Log.e(
                        "SessionManager",
                        "EncryptedSharedPreferences init failed; resetting corrupted store and retrying once",
                        firstEx
                    )
                }
                runCatching { deletePrefs() }
                try {
                    factory()
                } catch (retryEx: Exception) {
                    throw IllegalStateException(
                        "EncryptedSharedPreferences unavailable; refusing plaintext fallback",
                        retryEx
                    )
                }
            }
        }

        /**
         * Returns true only when [rawUrl] is an HTTPS URL whose host belongs to a trusted Apple/iCloud domain.
         */
        internal fun isTrustedAvatarUrl(rawUrl: String): Boolean {
            return app.acloudroid.qwq.util.AppleUrlPolicy.isTrustedAppleHttpsUrl(rawUrl)
        }

        internal fun safeUrlHost(rawUrl: String): String {
            return rawUrl.trim().toHttpUrlOrNull()?.host ?: "<invalid>"
        }

        /**
         * Returns true when local databases/queues are pinned to [ownerDsid] and the newly
         * signed-in [candidateDsid] belongs to a different Apple Account.
         */
        internal fun isReloginAccountMismatch(ownerDsid: String?, candidateDsid: String?): Boolean {
            val owner = ownerDsid?.trim().orEmpty()
            val candidate = candidateDsid?.trim().orEmpty()
            return owner.isNotEmpty() && candidate.isNotEmpty() && owner != candidate
        }

        /** Checks JPEG / PNG / WebP magic bytes and minimum size for cached avatar images. */
        fun isValidImageBytes(bytes: ByteArray): Boolean {
            if (bytes.size <= 200) return false
            return (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) ||
                (bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()) ||
                (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte())
        }
    }
}
