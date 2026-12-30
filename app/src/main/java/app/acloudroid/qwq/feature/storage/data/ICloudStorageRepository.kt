package app.acloudroid.qwq.feature.storage.data

import android.util.Base64
import android.util.Log
import app.acloudroid.qwq.data.session.SessionManager
import com.getup.icloudcore.Icloudcore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Native HTTP repository for iCloud Storage Management (`/storage/`), supporting both
 * China Mainland (`icloud.com.cn`) and Global (`icloud.com`) Apple Accounts.
 */
class ICloudStorageRepository(
    private val sessionManager: SessionManager
) {
    private val httpClient: OkHttpClient by lazy {
        app.acloudroid.qwq.util.SharedOkHttpClient.base.newBuilder().build()
    }

    private val avatarHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val _cachedSnapshot = MutableStateFlow<StorageUsageSnapshot?>(null)
    val cachedSnapshot: StateFlow<StorageUsageSnapshot?> = _cachedSnapshot.asStateFlow()

    private val familyAvatarCache = ConcurrentHashMap<String, ByteArray>()
    private val familyAvatarMissing = ConcurrentHashMap<String, Boolean>()
    @Volatile
    private var contactPhotoMapCache: Pair<Map<String, String>, Map<String, String>>? = null
    private val contactsMutex = Mutex()

    private data class EndpointConfig(
        val cookieStr: String,
        val dsid: String,
        val isChina: Boolean,
        val origin: String,
        val setupBase: String,
        val accountBase: String,
        val gatewayBase: String,
        val ckDatabaseBase: String,
        val clientId: String
    )

    private fun resolveConfig(overrideCookie: String? = null): EndpointConfig? {
        val rawCookieStr = (overrideCookie ?: sessionManager.getCookieString())
            ?.takeIf { it.isNotBlank() } ?: return null
        val cookieStr = StorageApiFormatters.sanitizeCookieHeader(rawCookieStr)
            .takeIf { it.isNotBlank() } ?: return null
        val isChina = sessionManager.isChinaMainland()
        val origin = if (isChina) "https://www.icloud.com.cn" else "https://www.icloud.com"
        val setupBase = if (isChina) "https://setup.icloud.com.cn" else "https://setup.icloud.com"
        val gatewayBase = if (isChina) {
            "https://gatewayws.icloud.com.cn/acsegateway"
        } else {
            "https://gatewayws.icloud.com/acsegateway"
        }

        var dsid = sessionManager.getDsid()?.trim().orEmpty()
        var accountBase = ""
        var ckDatabaseBase = sessionManager.getCkDatabaseUrl()?.trim()?.trimEnd('/')?.removeSuffix(":443").orEmpty()
        val accountInfo = runCatching { Icloudcore.getAccountInfoJSON() }.getOrNull().orEmpty()
        if (accountInfo.isNotBlank() && accountInfo != "{}") {
            runCatching {
                val root = JSONObject(accountInfo)
                if (dsid.isBlank()) {
                    dsid = root.optJSONObject("dsInfo")?.optString("dsid", "")?.trim().orEmpty()
                }
                val ws = root.optJSONObject("webservices")
                val rawAccountUrl = ws
                    ?.optJSONObject("account")
                    ?.optString("url", "")
                    ?.trim()
                    ?.trimEnd('/')
                    ?.removeSuffix(":443")
                    .orEmpty()
                if (rawAccountUrl.isNotBlank() && StorageApiFormatters.isAllowedICloudHost(rawAccountUrl)) {
                    accountBase = rawAccountUrl
                }
                if (ckDatabaseBase.isBlank()) {
                    val rawCk = ws
                        ?.optJSONObject("ckdatabasews")
                        ?.optString("url", "")
                        ?.trim()
                        ?.trimEnd('/')
                        ?.removeSuffix(":443")
                        .orEmpty()
                    if (rawCk.isNotBlank() && StorageApiFormatters.isAllowedICloudHost(rawCk)) {
                        ckDatabaseBase = rawCk
                    }
                }
            }
        }
        if (accountBase.isBlank()) {
            accountBase = setupBase
        }
        return EndpointConfig(
            cookieStr = cookieStr,
            dsid = dsid,
            isChina = isChina,
            origin = origin,
            setupBase = setupBase,
            accountBase = accountBase,
            gatewayBase = gatewayBase,
            ckDatabaseBase = ckDatabaseBase,
            clientId = UUID.randomUUID().toString()
        )
    }

    private fun commonQuery(cfg: EndpointConfig): String = buildString {
        append("clientBuildNumber=").append(CLIENT_BUILD)
        append("&clientMasteringNumber=").append(CLIENT_BUILD)
        append("&clientId=").append(cfg.clientId)
        if (cfg.dsid.isNotBlank()) {
            append("&dsid=").append(cfg.dsid)
        }
    }

    private fun Request.Builder.withICloudHeaders(cfg: EndpointConfig): Request.Builder =
        this.header("Cookie", cfg.cookieStr)
            .header("Origin", cfg.origin)
            .header("Referer", "${cfg.origin}/")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "*/*")
            .header("Accept-Language", java.util.Locale.getDefault().toLanguageTag())

    fun setDemoSnapshot(snapshot: StorageUsageSnapshot) {
        _cachedSnapshot.value = snapshot
    }

    suspend fun fetchStorageUsage(): Result<StorageUsageSnapshot> = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) {
            val snap = _cachedSnapshot.value
                ?: app.acloudroid.qwq.data.demo.DemoModeSeeder.buildDemoStorageSnapshot(
                    Locale.getDefault().language.startsWith("zh", ignoreCase = true)
                ).also { _cachedSnapshot.value = it }
            return@withContext Result.success(snap)
        }
        val initialCfg = resolveConfig()
            ?: return@withContext Result.failure(IllegalStateException("Missing iCloud session"))

        var result = executeStorageUsageRequest(initialCfg)
        if (result.statusCode == 401 || result.statusCode == 421) {
            val freshCookie = sessionManager.trySyncFreshCookiesFromWeb()
            if (!freshCookie.isNullOrBlank() && freshCookie != initialCfg.cookieStr) {
                val retryCfg = resolveConfig(overrideCookie = freshCookie)
                if (retryCfg != null) {
                    result = executeStorageUsageRequest(retryCfg)
                }
            }
        }
        val body = result.body
        if (result.statusCode !in 200..299 || body.isNullOrBlank()) {
            return@withContext Result.failure(
                IllegalStateException("storageUsageInfo HTTP ${result.statusCode}")
            )
        }
        val parsed = StorageApiFormatters.parseStorageUsageSnapshot(body)
            ?: return@withContext Result.failure(
                IllegalStateException("Failed to parse storageUsageInfo payload")
            )
        _cachedSnapshot.value = parsed
        Result.success(parsed)
    }

    private data class RawHttpResult(val statusCode: Int, val body: String?)

    private fun executeStorageUsageRequest(cfg: EndpointConfig): RawHttpResult {
        val primaryUrl = "${cfg.accountBase}/setup/ws/1/storageUsageInfo?${commonQuery(cfg)}"
        val primary = executePost(primaryUrl, null, cfg)
        if (primary.statusCode in 200..299 || cfg.accountBase == cfg.setupBase) {
            return primary
        }
        val fallbackUrl = "${cfg.setupBase}/setup/ws/1/storageUsageInfo?${commonQuery(cfg)}"
        return executePost(fallbackUrl, null, cfg)
    }

    private fun executePost(
        url: String,
        bodyJson: String?,
        cfg: EndpointConfig,
        contentType: String = "text/plain;charset=UTF-8"
    ): RawHttpResult {
        return try {
            val requestBody = if (bodyJson == null) {
                ByteArray(0).toRequestBody(null)
            } else {
                bodyJson.toRequestBody(contentType.toMediaType())
            }
            val req = Request.Builder()
                .url(url)
                .post(requestBody)
                .withICloudHeaders(cfg)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                RawHttpResult(resp.code, resp.body?.string())
            }
        } catch (e: Exception) {
            Log.w(TAG, "POST $url failed: ${e.message}")
            RawHttpResult(-1, null)
        }
    }

    private fun executeGet(url: String, cfg: EndpointConfig): RawHttpResult {
        return try {
            val req = Request.Builder()
                .url(url)
                .get()
                .withICloudHeaders(cfg)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                RawHttpResult(resp.code, resp.body?.string())
            }
        } catch (e: Exception) {
            Log.w(TAG, "GET $url failed: ${e.message}")
            RawHttpResult(-1, null)
        }
    }

    suspend fun fetchBackupDeviceCount(): Int? = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) return@withContext 2
        val cfg = resolveConfig() ?: return@withContext null
        val url = "${cfg.accountBase}/setup/web/device/getDevices?${commonQuery(cfg)}"
        val res = executeGet(url, cfg)
        if (res.statusCode in 200..299 && !res.body.isNullOrBlank()) {
            return@withContext StorageApiFormatters.parseBackupDeviceCount(res.body)
        }
        if (cfg.accountBase != cfg.setupBase) {
            val fb = executeGet("${cfg.setupBase}/setup/web/device/getDevices?${commonQuery(cfg)}", cfg)
            if (fb.statusCode in 200..299 && !fb.body.isNullOrBlank()) {
                return@withContext StorageApiFormatters.parseBackupDeviceCount(fb.body)
            }
        }
        null
    }

    suspend fun fetchNextLargerPlan(): NextLargerPlanInfo? = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) return@withContext null
        val cfg = resolveConfig() ?: return@withContext null
        if (cfg.dsid.isBlank()) return@withContext null
        val url = "${cfg.gatewayBase}/v1/accounts/${cfg.dsid}/web/plans/next-larger-plan?dsid=${cfg.dsid}&clientId=${cfg.clientId}"
        val res = executeGet(url, cfg)
        if (res.statusCode in 200..299 && !res.body.isNullOrBlank()) {
            StorageApiFormatters.parseNextLargerPlan(res.body)
        } else {
            null
        }
    }

    suspend fun fetchUpgradeScreen(): Result<StorageUpgradeScreen> = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) {
            return@withContext Result.failure(IllegalStateException("Demo Mode"))
        }
        val cfg = resolveConfig()
            ?: return@withContext Result.failure(IllegalStateException("Missing iCloud session"))
        if (cfg.dsid.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Missing DSID"))
        }
        val ctx = StorageApiFormatters.upsellEntryPointContext()
        val url = "${cfg.gatewayBase}/v1/accounts/${cfg.dsid}/web/screens/upsells/$ctx?dsid=${cfg.dsid}&clientId=${cfg.clientId}"
        val res = executeGet(url, cfg)
        if (res.statusCode !in 200..299 || res.body.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("upsells HTTP ${res.statusCode}"))
        }
        val parsed = StorageApiFormatters.parseUpgradeScreen(res.body)
            ?: return@withContext Result.failure(IllegalStateException("Failed to parse upsells response"))
        Result.success(parsed)
    }

    /**
     * Fetches exact `(photosCount, videosCount)` from CloudKit `CPLLibraryInfo`
     * (`PrimarySync-0000-LI`), matching `icloud.com[.cn]/storage/` and Apple Settings.
     */
    suspend fun fetchCloudLibraryPhotoVideoCounts(): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) return@withContext (16 to 4)
        val cfg = resolveConfig() ?: return@withContext null
        if (cfg.ckDatabaseBase.isBlank()) return@withContext null
        val url = "${cfg.ckDatabaseBase}/database/1/com.apple.photos.cloud/production/private/records/lookup?${commonQuery(cfg)}"
        val payload = JSONObject()
            .put("records", JSONArray().put(JSONObject().put("recordName", "PrimarySync-0000-LI")))
            .put("zoneID", JSONObject().put("zoneName", "PrimarySync"))
            .toString()
        val res = executePost(url, payload, cfg)
        if (res.statusCode in 200..299 && !res.body.isNullOrBlank()) {
            val counts = StorageApiFormatters.parseCloudLibraryPhotoVideoCounts(res.body)
            Log.d(TAG, "CPLLibraryInfo counts=$counts")
            return@withContext counts
        }
        Log.d(TAG, "CPLLibraryInfo lookup HTTP ${res.statusCode}")
        null
    }

    private fun cookieNamesSummary(cookieStr: String): String =
        cookieStr.split(';')
            .mapNotNull { it.substringBefore('=').trim().takeIf(String::isNotEmpty) }
            .sorted()
            .joinToString(",")

    private fun bodyPreview(body: String?): String =
        body.orEmpty().replace('\n', ' ').replace('\r', ' ').take(250)

    private fun resolveContactsBase(): String {
        val accountInfo = runCatching { Icloudcore.getAccountInfoJSON() }.getOrNull().orEmpty()
        if (accountInfo.isNotBlank() && accountInfo != "{}") {
            runCatching {
                val root = JSONObject(accountInfo)
                val rawUrl = root.optJSONObject("webservices")
                    ?.optJSONObject("contacts")
                    ?.optString("url", "")
                    ?.trim()
                    ?.trimEnd('/')
                    ?.removeSuffix(":443")
                    .orEmpty()
                if (rawUrl.isNotBlank() && StorageApiFormatters.isAllowedICloudHost(rawUrl)) {
                    return rawUrl
                }
            }
        }
        return ""
    }

    private fun tryRefreshConfigAfter421(currentCfg: EndpointConfig): EndpointConfig? {
        val freshCookie = sessionManager.trySyncFreshCookiesFromWeb()
        if (!freshCookie.isNullOrBlank() && freshCookie != currentCfg.cookieStr) {
            return resolveConfig(overrideCookie = freshCookie)
        }
        return null
    }

    /**
     * Fetches eligible Apple devices for "Continue on Device".
     * Returns `null` if the query failed (so UI can keep the button available instead of
     * falsely claiming the user has no Apple devices), or the exact list on HTTP 200.
     */
    suspend fun fetchContinueOnDeviceEligibleDevices(): List<String>? = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) return@withContext emptyList()
        val initialCfg = resolveConfig() ?: return@withContext null
        val configs = mutableListOf(initialCfg)
        var sawHttp200 = false
        var refreshed = false

        suspend fun runAgainst(cfg: EndpointConfig): List<String>? {
            // 1. Primary endpoint used by iCloud.com StoragePage ContinueOnDevice component
            val getUrl = "${cfg.setupBase}/setup/ws/1/getCoDEligibleDevicesList?${commonQuery(cfg)}"
            val getRes = executeGet(getUrl, cfg)
            if (getRes.statusCode in 200..299 && !getRes.body.isNullOrBlank()) {
                sawHttp200 = true
                val list = StorageApiFormatters.parseEligibleDevices(getRes.body)
                Log.d(TAG, "GET getCoDEligibleDevicesList -> HTTP ${getRes.statusCode}, ${list.size} devices")
                if (list.isNotEmpty()) return list
            } else {
                Log.w(
                    TAG,
                    "GET getCoDEligibleDevicesList HTTP ${getRes.statusCode} host=${cfg.setupBase} " +
                        "cookies=[${cookieNamesSummary(cfg.cookieStr)}] body=${bodyPreview(getRes.body)}"
                )
            }

            // 2. Fallback: POST /setup/ws/1/getCoDEligibleDevicesList/cb (used by UpsellFlowLink)
            val postUrl = "${cfg.setupBase}/setup/ws/1/getCoDEligibleDevicesList/cb?${commonQuery(cfg)}"
            val postRes = executePost(postUrl, null, cfg, contentType = "text/plain;charset=UTF-8")
            if (postRes.statusCode in 200..299 && !postRes.body.isNullOrBlank()) {
                sawHttp200 = true
                val list = StorageApiFormatters.parseEligibleDevices(postRes.body)
                Log.d(TAG, "POST getCoDEligibleDevicesList/cb -> HTTP ${postRes.statusCode}, ${list.size} devices")
                if (list.isNotEmpty()) return list
            } else {
                Log.w(
                    TAG,
                    "POST getCoDEligibleDevicesList/cb HTTP ${postRes.statusCode} body=${bodyPreview(postRes.body)}"
                )
            }

            // 3. Fallback on regional accountBase if distinct from setupBase
            if (cfg.accountBase != cfg.setupBase) {
                val accUrl = "${cfg.accountBase}/setup/ws/1/getCoDEligibleDevicesList?${commonQuery(cfg)}"
                val accRes = executeGet(accUrl, cfg)
                if (accRes.statusCode in 200..299 && !accRes.body.isNullOrBlank()) {
                    sawHttp200 = true
                    val list = StorageApiFormatters.parseEligibleDevices(accRes.body)
                    Log.d(TAG, "GET accountBase getCoDEligibleDevicesList -> ${list.size} devices")
                    if (list.isNotEmpty()) return list
                } else {
                    Log.w(
                        TAG,
                        "GET accountBase getCoDEligibleDevicesList HTTP ${accRes.statusCode} host=${cfg.accountBase} body=${bodyPreview(accRes.body)}"
                    )
                }
            }

            if ((getRes.statusCode == 401 || getRes.statusCode == 421 || postRes.statusCode == 401 || postRes.statusCode == 421) && !refreshed) {
                refreshed = true
                tryRefreshConfigAfter421(cfg)?.let { configs.add(it) }
            }
            return null
        }

        var idx = 0
        while (idx < configs.size) {
            val found = runAgainst(configs[idx])
            if (found != null) return@withContext found
            idx++
        }

        if (sawHttp200) emptyList() else null
    }

    private fun executeContinueOnDevicePost(initialCfg: EndpointConfig, payload: String, label: String): RawHttpResult {
        var cfg = initialCfg
        val url = "${cfg.setupBase}/setup/ws/1/continueOnDevice?${commonQuery(cfg)}"
        var res = executePost(url, payload, cfg)
        if ((res.statusCode == 401 || res.statusCode == 421)) {
            Log.w(TAG, "$label HTTP ${res.statusCode} body=${bodyPreview(res.body)} cookies=[${cookieNamesSummary(cfg.cookieStr)}]")
            tryRefreshConfigAfter421(cfg)?.let { fresh ->
                cfg = fresh
                res = executePost("${cfg.setupBase}/setup/ws/1/continueOnDevice?${commonQuery(cfg)}", payload, cfg)
            }
        }
        if (res.statusCode !in 200..299 && cfg.accountBase != cfg.setupBase) {
            val accUrl = "${cfg.accountBase}/setup/ws/1/continueOnDevice?${commonQuery(cfg)}"
            val accRes = executePost(accUrl, payload, cfg)
            if (accRes.statusCode in 200..299) {
                res = accRes
            } else {
                Log.w(TAG, "$label accountBase HTTP ${accRes.statusCode} body=${bodyPreview(accRes.body)}")
            }
        }
        if (res.statusCode !in 200..299) {
            Log.w(TAG, "$label failed HTTP ${res.statusCode} body=${bodyPreview(res.body)}")
        }
        return res
    }

    suspend fun sendManageStorageToDevice(): Result<Boolean> = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) {
            return@withContext Result.failure(IllegalStateException("Demo Mode"))
        }
        val cfg = resolveConfig()
            ?: return@withContext Result.failure(IllegalStateException("Missing iCloud session"))
        val payload = StorageApiFormatters.buildContinueOnDeviceManagePayload()
        val res = executeContinueOnDevicePost(cfg, payload, "continueOnDevice manage")
        val ok = res.statusCode in 200..299 &&
            runCatching { JSONObject(res.body.orEmpty()).optBoolean("success", false) }.getOrDefault(false)
        if (ok) Result.success(true)
        else Result.failure(IllegalStateException("continueOnDevice HTTP ${res.statusCode}"))
    }

    suspend fun sendUpgradePlanToDevice(buyParams: String): Result<Boolean> = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) {
            return@withContext Result.failure(IllegalStateException("Demo Mode"))
        }
        val cfg = resolveConfig()
            ?: return@withContext Result.failure(IllegalStateException("Missing iCloud session"))
        val payload = StorageApiFormatters.buildContinueOnDeviceUpgradePayload(buyParams)
        val res = executeContinueOnDevicePost(cfg, payload, "continueOnDevice upgrade")
        val ok = res.statusCode in 200..299 &&
            runCatching { JSONObject(res.body.orEmpty()).optBoolean("success", false) }.getOrDefault(false)
        if (ok) Result.success(true)
        else Result.failure(IllegalStateException("continueOnDevice upgrade HTTP ${res.statusCode}"))
    }

    private suspend fun getOrLoadContactPhotoMaps(cfg: EndpointConfig): Pair<Map<String, String>, Map<String, String>> =
        contactsMutex.withLock {
            contactPhotoMapCache?.let { return@withLock it }

        var raw = runCatching { Icloudcore.fetchContactsStartup("zh_CN", "last,first") }.getOrNull().orEmpty()
        var parsed = if (raw.isNotBlank()) StorageApiFormatters.extractContactPhotoMap(raw) else (emptyMap<String, String>() to emptyMap())
        val goOk = raw.isNotBlank() && runCatching { JSONObject(raw).optBoolean("success", false) }.getOrDefault(false)

        if (!goOk) {
            Log.w(TAG, "Icloudcore.fetchContactsStartup unavailable/failed (len=${raw.length}, preview=${bodyPreview(raw)}); trying OkHttp fallback")
            val contactsBase = resolveContactsBase()
            if (contactsBase.isNotBlank()) {
                val url = "$contactsBase/co/startup?${commonQuery(cfg)}&clientVersion=2.1&locale=zh_CN&order=last,first"
                val res = executeGet(url, cfg)
                if (res.statusCode in 200..299 && !res.body.isNullOrBlank()) {
                    raw = runCatching {
                        JSONObject(res.body).put("success", true).toString()
                    }.getOrDefault(res.body)
                    parsed = StorageApiFormatters.extractContactPhotoMap(raw)
                } else {
                    Log.w(TAG, "OkHttp /co/startup HTTP ${res.statusCode} body=${bodyPreview(res.body)}")
                }
            } else {
                Log.w(TAG, "contacts webservice URL not found in accountInfoJSON")
            }
        }

        val contactsCount = runCatching { JSONObject(raw).optJSONArray("contacts")?.length() ?: 0 }.getOrDefault(0)
        Log.d(TAG, "Contacts loaded: count=$contactsCount byEmail=${parsed.first.size} byName=${parsed.second.size}")
        if (parsed.first.isNotEmpty() || parsed.second.isNotEmpty()) {
            contactPhotoMapCache = parsed
        }
        parsed
    }

    /**
     * Fetches a family member's avatar using iCloud.com `/storage/`'s exact strategy:
     * 1. Match the member's `appleId` (or full name) in iCloud Contacts (`fetchContactsStartup`),
     *    then download the contact photo via `Icloudcore.fetchContactPhotoBase64` (key: `imageBase64`)
     *    with direct OkHttp fallback.
     * 2. Fall back to `/setup/ws/1/getFamilyMemberPhoto?memberId={dsid}`.
     */
    suspend fun fetchFamilyMemberAvatar(member: FamilyMemberUsage): ByteArray? = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) return@withContext null
        val cacheKey = member.dsid.trim().ifBlank { member.appleId.trim().lowercase(Locale.ROOT) }
        if (cacheKey.isEmpty()) return@withContext null
        familyAvatarCache[cacheKey]?.let { return@withContext it }
        if (familyAvatarMissing[cacheKey] == true) return@withContext null

        val cfg = resolveConfig() ?: return@withContext null
        var bytes: ByteArray? = null

        // 1. Primary: iCloud Contacts lookup by appleId (exact match to RootComponentRoute.js) or fullName
        val (byEmail, byName) = getOrLoadContactPhotoMaps(cfg)
        val emailKey = member.appleId.trim().lowercase(Locale.ROOT)
        val nameKeys = listOf(
            member.fullName.trim(),
            "${member.lastName.trim()}${member.firstName.trim()}",
            "${member.firstName.trim()}${member.lastName.trim()}",
            "${member.firstName.trim()} ${member.lastName.trim()}".trim()
        ).map { it.lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }

        val contactPhotoUrl = byEmail[emailKey]
            ?: nameKeys.firstNotNullOfOrNull { byName[it] }

        if (!contactPhotoUrl.isNullOrBlank()) {
            bytes = runCatching {
                val raw = Icloudcore.fetchContactPhotoBase64(contactPhotoUrl)
                if (raw.isNullOrBlank()) null
                else {
                    val root = JSONObject(raw)
                    if (!root.optBoolean("success", false)) {
                        Log.w(TAG, "fetchContactPhotoBase64 failed for ${member.displayName()}: ${root.optString("errorMessage")}")
                        null
                    } else {
                        val b64 = root.optString("imageBase64", "")
                            .ifBlank { root.optString("dataBase64", "") }
                            .ifBlank { root.optString("base64", "") }
                        if (b64.isBlank()) null
                        else Base64.decode(b64, Base64.DEFAULT)
                            .takeIf { SessionManager.isValidImageBytes(it) }
                    }
                }
            }.getOrNull()

            if (bytes == null && StorageApiFormatters.isAllowedICloudHost(contactPhotoUrl)) {
                bytes = try {
                    val req = Request.Builder()
                        .url(contactPhotoUrl)
                        .get()
                        .withICloudHeaders(cfg)
                        .build()
                    avatarHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            Log.w(TAG, "OkHttp contact photo HTTP ${resp.code} for ${member.displayName()}")
                            return@use null
                        }
                        val raw = resp.body?.bytes()
                        if (raw != null && SessionManager.isValidImageBytes(raw)) raw else null
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "OkHttp contact photo error: ${e.message}")
                    null
                }
            }
            Log.d(TAG, "Family avatar contact match for ${member.displayName()}: bytes=${bytes?.size ?: 0}")
        } else {
            Log.d(TAG, "No contact photo URL match for ${member.displayName()} (email=$emailKey, names=$nameKeys)")
        }

        // 2. Fallback: /setup/ws/1/getFamilyMemberPhoto
        if (bytes == null && member.dsid.isNotBlank()) {
            val url = "${cfg.setupBase}/setup/ws/1/getFamilyMemberPhoto?memberId=${member.dsid.trim()}&${commonQuery(cfg)}"
            if (SessionManager.isTrustedAvatarUrl(url)) {
                bytes = try {
                    val req = Request.Builder()
                        .url(url)
                        .get()
                        .withICloudHeaders(cfg)
                        .build()
                    avatarHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val raw = resp.body?.bytes()
                        if (raw != null && SessionManager.isValidImageBytes(raw)) raw else null
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "getFamilyMemberPhoto fallback failed: ${e.message}")
                    null
                }
            }
        }

        if (bytes != null) {
            if (familyAvatarCache.size >= 32) {
                familyAvatarCache.clear()
            }
            familyAvatarCache[cacheKey] = bytes
        } else {
            familyAvatarMissing[cacheKey] = true
        }
        bytes
    }

    fun clearMissingAvatars() {
        familyAvatarMissing.clear()
        contactPhotoMapCache = null
    }

    fun clearCache() {
        _cachedSnapshot.value = null
        familyAvatarCache.clear()
        familyAvatarMissing.clear()
        contactPhotoMapCache = null
    }

    companion object {
        private const val TAG = "ICloudStorageRepo"
        private const val CLIENT_BUILD = "2422Hotfix23"
        private const val USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    }
}
