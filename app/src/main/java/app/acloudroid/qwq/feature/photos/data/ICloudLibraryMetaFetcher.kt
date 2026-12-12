package app.acloudroid.qwq.feature.photos.data

import android.content.Context
import android.util.Base64
import android.util.Log
import app.acloudroid.qwq.data.session.SessionManager
import com.getup.icloudcore.Icloudcore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Native HTTP fetchers for iCloud library metadata that previously depended on scraping the
 * iCloud web landing page inside a WebView:
 *  1. Total library photo + video count via CloudKit `HyperionIndexCountLookup`
 *     (`CPLAssetByAssetDateWithoutHiddenOrDeleted`).
 *  2. Account profile photo via Apple's `/setup/ws/1/getFamilyMemberPhoto` and Contacts MeCard
 *     (`Icloudcore.fetchContactsStartup` + `fetchContactPhotoBase64`).
 *
 * Works identically for native SRP login (where no WebView is ever opened) and WebView login.
 */
object ICloudLibraryMetaFetcher {

    private const val TAG = "ICloudLibraryMeta"
    private const val USER_AGENT =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    private const val CLIENT_BUILD = "2422Hotfix23"
    private const val INDEX_COUNT_ALL_ASSETS = "CPLAssetByAssetDateWithoutHiddenOrDeleted"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Queries CloudKit Photos `HyperionIndexCountLookup` for the exact live asset count
     * (photos + videos, excluding hidden and recently deleted). Returns `null` on failure.
     */
    suspend fun fetchLibraryPhotoCount(sessionManager: SessionManager): Int? = withContext(Dispatchers.IO) {
        val cookieStr = sessionManager.getCookieString()?.takeIf { it.isNotBlank() } ?: return@withContext null
        val isChina = sessionManager.isChinaMainland()
        val origin = if (isChina) "https://www.icloud.com.cn" else "https://www.icloud.com"

        var ckUrl = sessionManager.getCkDatabaseUrl()?.trim()?.trimEnd('/')
        var dsid = sessionManager.getDsid()?.trim()

        if (ckUrl.isNullOrBlank() || dsid.isNullOrBlank()) {
            val info = runCatching { Icloudcore.getAccountInfoJSON() }.getOrNull().orEmpty()
            if (info.isNotBlank()) {
                runCatching {
                    val root = JSONObject(info)
                    if (dsid.isNullOrBlank()) {
                        dsid = root.optJSONObject("dsInfo")?.optString("dsid", "")
                    }
                    if (ckUrl.isNullOrBlank()) {
                        ckUrl = root.optJSONObject("webservices")
                            ?.optJSONObject("ckdatabasews")
                            ?.optString("url", "")
                            ?.trim()
                            ?.trimEnd('/')
                    }
                }
            }
        }

        if (ckUrl.isNullOrBlank() || dsid.isNullOrBlank()) {
            Log.d(TAG, "Skipping native photo count: missing ckDatabaseUrl or dsid")
            return@withContext null
        }

        val clientId = UUID.randomUUID().toString()
        val queryParams =
            "clientBuildNumber=$CLIENT_BUILD&clientMasteringNumber=$CLIENT_BUILD&clientId=$clientId&dsid=$dsid&remapEnums=true&getCurrentSyncToken=true"
        val basePath = "$ckUrl/database/1/com.apple.photos.cloud/production/private"

        // Primary: CloudKit internal batch endpoint used by iCloud.com Photos & pyicloud
        val batchUrl = "$basePath/internal/records/query/batch?$queryParams"
        val batchPayload = buildHyperionBatchPayload()
        val batchCount = postCountQuery(batchUrl, batchPayload, cookieStr, origin)
        if (batchCount != null && batchCount > 0) {
            Log.i(TAG, "Fetched native CloudKit library count via batch: $batchCount")
            return@withContext batchCount
        }

        // Fallback: standard records/query endpoint
        val singleUrl = "$basePath/records/query?$queryParams"
        val singlePayload = buildHyperionSinglePayload()
        val singleCount = postCountQuery(singleUrl, singlePayload, cookieStr, origin)
        if (singleCount != null && singleCount > 0) {
            Log.i(TAG, "Fetched native CloudKit library count via query: $singleCount")
            return@withContext singleCount
        }

        null
    }

    private fun postCountQuery(
        url: String,
        bodyJson: String,
        cookieStr: String,
        origin: String
    ): Int? {
        return try {
            val req = Request.Builder()
                .url(url)
                .post(bodyJson.toRequestBody("text/plain;charset=UTF-8".toMediaType()))
                .header("Cookie", cookieStr)
                .header("Origin", origin)
                .header("Referer", "$origin/")
                .header("User-Agent", USER_AGENT)
                .header("Accept", "*/*")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    Log.d(TAG, "Hyperion count query HTTP ${resp.code}: ${text.take(180)}")
                    return null
                }
                parseHyperionCountResponse(text)
            }
        } catch (e: Exception) {
            Log.d(TAG, "Hyperion count query failed: ${e.message}")
            null
        }
    }

    internal fun buildHyperionBatchPayload(): String {
        val inner = buildHyperionSingleObject()
        return JSONObject().put("batch", JSONArray().put(inner)).toString()
    }

    internal fun buildHyperionSinglePayload(): String = buildHyperionSingleObject().toString()

    private fun buildHyperionSingleObject(): JSONObject {
        val filterObj = JSONObject()
            .put("fieldName", "indexCountID")
            .put("comparator", "IN")
            .put(
                "fieldValue",
                JSONObject()
                    .put("type", "STRING_LIST")
                    .put("value", JSONArray().put(INDEX_COUNT_ALL_ASSETS))
            )
        val queryObj = JSONObject()
            .put("recordType", "HyperionIndexCountLookup")
            .put("filterBy", JSONArray().put(filterObj))
        return JSONObject()
            .put("resultsLimit", 1)
            .put("query", queryObj)
            .put("zoneWide", true)
            .put("zoneID", JSONObject().put("zoneName", "PrimarySync"))
    }

    /**
     * Parses either a batch response (`{"batch":[{"records":[{"fields":{"itemCount":{"value":N}}}]}]}`)
     * or a direct query response (`{"records":[{"fields":{"itemCount":{"value":N}}}]}`).
     */
    internal fun parseHyperionCountResponse(json: String?): Int? {
        if (json.isNullOrBlank()) return null
        return try {
            val root = JSONObject(json)
            val batch = root.optJSONArray("batch")
            if (batch != null && batch.length() > 0) {
                for (i in 0 until batch.length()) {
                    val entry = batch.optJSONObject(i) ?: continue
                    val count = extractCountFromRecords(entry.optJSONArray("records"))
                    if (count != null && count > 0) return count
                }
            }
            extractCountFromRecords(root.optJSONArray("records"))
        } catch (_: Exception) {
            null
        }
    }

    private fun extractCountFromRecords(records: JSONArray?): Int? {
        if (records == null || records.length() == 0) return null
        for (i in 0 until records.length()) {
            val rec = records.optJSONObject(i) ?: continue
            val fields = rec.optJSONObject("fields") ?: continue
            val itemCountObj = fields.optJSONObject("itemCount") ?: continue
            val value = itemCountObj.optInt("value", -1)
            if (value > 0) return value
        }
        return null
    }

    /**
     * Attempts to fetch the signed-in user's iCloud profile avatar purely via native APIs
     * without launching a WebView:
     *  1. `/setup/ws/1/getFamilyMemberPhoto?memberId={dsid}` (returns raw JPEG/PNG of the Apple ID avatar)
     *  2. Contacts MeCard photo via `Icloudcore.fetchContactsStartup` + `fetchContactPhotoBase64`
     *
     * Returns `true` if a valid avatar image was downloaded and cached via [SessionManager.saveAvatarBytes].
     */
    suspend fun fetchAccountAvatarNatively(
        context: Context,
        sessionManager: SessionManager
    ): Boolean = withContext(Dispatchers.IO) {
        val cookieStr = sessionManager.getCookieString()?.takeIf { it.isNotBlank() } ?: return@withContext false
        val isChina = sessionManager.isChinaMainland()
        val setupBase = if (isChina) "https://setup.icloud.com.cn" else "https://setup.icloud.com"
        val origin = if (isChina) "https://www.icloud.com.cn" else "https://www.icloud.com"

        val dsid = sessionManager.getDsid()?.takeIf { it.isNotBlank() } ?: run {
            val info = runCatching { Icloudcore.getAccountInfoJSON() }.getOrNull().orEmpty()
            runCatching { JSONObject(info).optJSONObject("dsInfo")?.optString("dsid", "") }.getOrNull()
        }

        // 1. Setup Family/Account member photo endpoint (fast, ~100ms, returns exact iCloud profile photo)
        if (!dsid.isNullOrBlank()) {
            val photoUrl =
                "$setupBase/setup/ws/1/getFamilyMemberPhoto?memberId=$dsid&dsid=$dsid&clientBuildNumber=$CLIENT_BUILD&clientMasteringNumber=$CLIENT_BUILD"
            val bytes = downloadImageBytes(photoUrl, cookieStr, origin)
            if (bytes != null && sessionManager.saveAvatarBytes(context, bytes, photoUrl)) {
                Log.i(TAG, "Fetched account avatar natively via getFamilyMemberPhoto (${bytes.size} bytes)")
                return@withContext true
            }
        }

        // 2. Fallback: Contacts MeCard photo via Go core (already authenticated with session cookies)
        val mePhotoUrl = findMeCardPhotoUrl()
        if (!mePhotoUrl.isNullOrBlank()) {
            val bytes = fetchContactPhotoViaGo(mePhotoUrl)
                ?: downloadImageBytes(mePhotoUrl, cookieStr, origin)
            if (bytes != null && sessionManager.saveAvatarBytes(context, bytes, mePhotoUrl)) {
                Log.i(TAG, "Fetched account avatar natively via Contacts MeCard (${bytes.size} bytes)")
                return@withContext true
            }
        }

        Log.d(TAG, "Native avatar fetch did not find an image; caller may fall back to WebView")
        false
    }

    private fun downloadImageBytes(url: String, cookieStr: String, origin: String): ByteArray? {
        return try {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Cookie", cookieStr)
                .header("Origin", origin)
                .header("Referer", "$origin/")
                .header("User-Agent", USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.d(TAG, "Avatar endpoint HTTP ${resp.code} for $url")
                    return null
                }
                val bytes = resp.body?.bytes()
                if (bytes != null && SessionManager.isValidImageBytes(bytes)) bytes else null
            }
        } catch (e: Exception) {
            Log.d(TAG, "Avatar HTTP download failed: ${e.message}")
            null
        }
    }

    private fun findMeCardPhotoUrl(): String? {
        return try {
            val raw = Icloudcore.fetchContactsStartup("zh_CN", "last,first")
            if (raw.isNullOrBlank()) return null
            val root = JSONObject(raw)
            if (!root.optBoolean("success", false)) return null
            val meCardId = root.optString("meCardId", "").trim()
            if (meCardId.isBlank()) return null
            val contacts = root.optJSONArray("contacts") ?: return null
            for (i in 0 until contacts.length()) {
                val c = contacts.optJSONObject(i) ?: continue
                if (c.optString("contactId", "") == meCardId) {
                    val photoUrl = c.optJSONObject("photo")?.optString("url", "").orEmpty().trim()
                    if (photoUrl.isNotBlank()) return photoUrl
                }
            }
            null
        } catch (e: Exception) {
            Log.d(TAG, "Contacts MeCard lookup failed: ${e.message}")
            null
        }
    }

    private fun fetchContactPhotoViaGo(photoUrl: String): ByteArray? {
        return try {
            val raw = Icloudcore.fetchContactPhotoBase64(photoUrl)
            if (raw.isNullOrBlank()) return null
            val root = JSONObject(raw)
            if (!root.optBoolean("success", false)) return null
            val b64 = root.optString("dataBase64", "").ifBlank { root.optString("base64", "") }
            if (b64.isBlank()) return null
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            if (SessionManager.isValidImageBytes(bytes)) bytes else null
        } catch (_: Exception) {
            null
        }
    }
}
