package app.acloudroid.qwq.feature.storage.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import kotlin.math.abs

/**
 * One storage media category returned by Apple's `/setup/ws/1/storageUsageInfo`
 * (e.g. `backup`, `photos`, `docs`, `messages`, `mail`).
 */
data class StorageMediaCategory(
    val mediaKey: String,
    val displayLabel: String,
    val displayColorHex: String,
    val usageInBytes: Long
)

data class StorageQuotaStatus(
    val overQuota: Boolean = false,
    val almostFull: Boolean = false,
    val haveMaxQuotaTier: Boolean = false,
    val paidQuota: Boolean = false
)

data class FamilyMemberUsage(
    val dsid: String,
    val appleId: String,
    val fullName: String,
    val firstName: String,
    val lastName: String,
    val usageInBytes: Long
) {
    fun displayName(): String = fullName.trim().ifBlank {
        "$firstName $lastName".trim().ifBlank {
            appleId.trim().ifBlank { dsid }
        }
    }

    fun initials(): String {
        val raw = displayName().trim()
        if (raw.isEmpty()) return "?"
        val core = if (raw.contains("@")) raw.substringBefore("@").trim() else raw
        if (core.isEmpty()) return "?"
        val first = core.first()
        if (first.code in 0x4E00..0x9FA5 || first.code in 0x3400..0x4DBF) {
            return first.toString()
        }
        val parts = core.split(" ", ".", "_", "-").filter { it.isNotBlank() }
        if (parts.size >= 2) {
            val a = parts[0].first().uppercaseChar()
            val b = parts[1].first().uppercaseChar()
            if (a.isLetterOrDigit() && b.isLetterOrDigit()) return "$a$b"
        }
        return first.uppercaseChar().toString()
    }
}

data class FamilyStorageSummary(
    val displayLabel: String,
    val displayColorHex: String,
    val usageInBytes: Long,
    val members: List<FamilyMemberUsage>
)

data class StorageUsageSnapshot(
    val totalBytes: Long,
    val usedBytes: Long,
    val commerceBytes: Long,
    val compBytes: Long,
    val mediaCategories: List<StorageMediaCategory>,
    val quotaStatus: StorageQuotaStatus,
    val familyStorage: FamilyStorageSummary?
) {
    val availableBytes: Long
        get() = (totalBytes - usedBytes).coerceAtLeast(0L)

    val personalUsedBytes: Long
        get() = mediaCategories.sumOf { it.usageInBytes.coerceAtLeast(0L) }
}

data class NextLargerPlanInfo(
    val planName: String,
    val priceForDisplay: String,
    val highestTierPlanName: String,
    val userEligibleForOffer: Boolean
)

data class StorageUpgradeOption(
    val planName: String,
    val title: String,
    val subtitle: String,
    val details: String,
    val footer: String,
    val buyParams: String,
    val selected: Boolean
)

data class StorageUpgradeScreen(
    val title: String,
    val message: String,
    val options: List<StorageUpgradeOption>,
    val primaryActionTitle: String
)

object StorageApiFormatters {

    const val UPSELL_ENTRY_POINT_RAW = "iCloudStorage_None_iCloudWeb_yourStoragePage_null_null"
    const val CONTINUE_ON_DEVICE_CONTEXT_RAW = "externalApp_com.apple.icloud_yourStoragePage"

    fun encodeBase64(raw: String): String =
        Base64.getEncoder().encodeToString(raw.toByteArray(StandardCharsets.UTF_8))

    fun upsellEntryPointContext(): String = encodeBase64(UPSELL_ENTRY_POINT_RAW)

    fun buildContinueOnDeviceManagePayload(): String =
        JSONObject().put("feature", "iCloudStorageManage").toString()

    fun buildContinueOnDeviceUpgradePayload(buyParams: String): String {
        val compacted = buyParams.replace(Regex("\\s"), "")
        val encodedAction = URLEncoder.encode(compacted, "UTF-8").replace("+", "%20")
        return JSONObject()
            .put("feature", "iCloudPlanUpgradePayOnDevice")
            .put("context", encodeBase64(CONTINUE_ON_DEVICE_CONTEXT_RAW))
            .put("action", encodedAction)
            .toString()
    }

    /**
     * Strictly allows only Apple iCloud HTTPS endpoints (`*.icloud.com` and `*.icloud.com.cn`).
     */
    fun isAllowedICloudHost(rawUrl: String): Boolean {
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps) return false
        val host = parsed.host.lowercase(Locale.ROOT)
        return host == "icloud.com" ||
            host.endsWith(".icloud.com") ||
            host == "icloud.com.cn" ||
            host.endsWith(".icloud.com.cn")
    }

    /**
     * Splits formatted byte size into `(numericPart, unitPart)` (e.g. `"801.3" to "GB"`)
     * for hero typography layouts in Material 3, One UI, and Material 1.
     */
    fun splitAppleStorageSize(bytes: Long): Pair<String, String> {
        val full = formatAppleStorageSize(bytes)
        val idx = full.lastIndexOf(' ')
        return if (idx > 0) {
            full.substring(0, idx) to full.substring(idx + 1)
        } else {
            full to ""
        }
    }

    /**
     * Formats byte counts using iCloud.com `/storage/` binary units (1 KB = 1024 B,
     * 1 MB = 1024^2 B, 1 GB = 1024^3 B, 1 TB = 1024^4 B) so totals like 2048 GB = 2 TB
     * match the web page to the tenth of a GB.
     */
    fun formatAppleStorageSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe < 1_024L) return "$safe B"
        val kb = 1_024.0
        val mb = 1_048_576.0
        val gb = 1_073_741_824.0
        val tb = 1_099_511_627_776.0

        val (value, unit) = when {
            safe >= tb -> (safe / tb) to "TB"
            safe >= gb -> (safe / gb) to "GB"
            safe >= mb -> (safe / mb) to "MB"
            else -> (safe / kb) to "KB"
        }
        val rounded1 = Math.round(value * 10.0) / 10.0
        val formatted = if (abs(rounded1 - Math.round(rounded1)) < 1e-6) {
            String.format(Locale.US, "%.0f", rounded1)
        } else {
            String.format(Locale.US, "%.1f", rounded1)
        }
        return "$formatted $unit"
    }

    /**
     * Renders the compact Apple storage plan tier badge (e.g. `5 GB`, `50 GB`, `200 GB`, `2 TB`,
     * `6 TB`, `12 TB`). Handles both binary (GiB/TiB) and decimal (GB/TB) server totals.
     */
    fun formatStorageTierBadge(totalBytes: Long): String {
        if (totalBytes <= 0L) return "0 GB"
        val tbBinary = 1099511627776.0 // 1 TiB
        val gbBinary = 1073741824.0    // 1 GiB
        val tbDecimal = 1_000_000_000_000.0
        val gbDecimal = 1_000_000_000.0

        val standardTiersTb = listOf(1, 2, 4, 6, 12)
        for (tb in standardTiersTb) {
            val asBin = tb * tbBinary
            val asDec = tb * tbDecimal
            if (abs(totalBytes - asBin) / asBin < 0.03 || abs(totalBytes - asDec) / asDec < 0.03) {
                return "$tb TB"
            }
        }
        val standardTiersGb = listOf(5, 50, 200, 500)
        for (gb in standardTiersGb) {
            val asBin = gb * gbBinary
            val asDec = gb * gbDecimal
            if (abs(totalBytes - asBin) / asBin < 0.03 || abs(totalBytes - asDec) / asDec < 0.03) {
                return "$gb GB"
            }
        }
        return formatAppleStorageSize(totalBytes)
    }

    fun parseHexColorOrNull(raw: String?): Long? {
        val clean = raw?.trim()?.removePrefix("#")?.takeIf { it.length == 6 || it.length == 8 } ?: return null
        val parsed = clean.toLongOrNull(16) ?: return null
        return if (clean.length == 6) 0xFF000000L or parsed else parsed
    }

    fun parseStorageUsageSnapshot(json: String): StorageUsageSnapshot? {
        if (json.isBlank()) return null
        return runCatching {
            val root = JSONObject(json)
            val info = root.optJSONObject("storageUsageInfo") ?: return null
            val totalBytes = info.optLong("totalStorageInBytes", 0L).coerceAtLeast(0L)
            val usedBytes = info.optLong("usedStorageInBytes", 0L).coerceAtLeast(0L)
            val commerceBytes = info.optLong("commerceStorageInBytes", 0L).coerceAtLeast(0L)
            val compBytes = info.optLong("compStorageInBytes", 0L).coerceAtLeast(0L)

            val mediaArr = root.optJSONArray("storageUsageByMedia")
            val categories = mutableListOf<StorageMediaCategory>()
            if (mediaArr != null) {
                for (i in 0 until mediaArr.length()) {
                    val item = mediaArr.optJSONObject(i) ?: continue
                    val key = item.optString("mediaKey", "").trim().lowercase(Locale.ROOT)
                    if (key.isEmpty() || key == "family") continue
                    categories += StorageMediaCategory(
                        mediaKey = key,
                        displayLabel = item.optString("displayLabel", ""),
                        displayColorHex = item.optString("displayColor", ""),
                        usageInBytes = item.optLong("usageInBytes", 0L).coerceAtLeast(0L)
                    )
                }
            }
            categories.sortByDescending { it.usageInBytes }

            val qsObj = root.optJSONObject("quotaStatus")
            val quotaStatus = StorageQuotaStatus(
                overQuota = qsObj?.optBoolean("overQuota", false) ?: false,
                almostFull = qsObj?.optBoolean("almost-full", false) ?: false,
                haveMaxQuotaTier = qsObj?.optBoolean("haveMaxQuotaTier", false) ?: false,
                paidQuota = qsObj?.optBoolean("paidQuota", false) ?: false
            )

            val famObj = root.optJSONObject("familyStorageUsageInfo")
            val familySummary = if (famObj != null) {
                val membersArr = famObj.optJSONArray("familyMembers")
                val members = mutableListOf<FamilyMemberUsage>()
                if (membersArr != null) {
                    for (i in 0 until membersArr.length()) {
                        val m = membersArr.optJSONObject(i) ?: continue
                        val dsidStr = when (val rawDsid = m.opt("dsid")) {
                            is Number -> rawDsid.toLong().toString()
                            is String -> rawDsid.trim()
                            else -> m.optString("id", "").trim()
                        }
                        members += FamilyMemberUsage(
                            dsid = dsidStr,
                            appleId = m.optString("appleId", ""),
                            fullName = m.optString("fullName", ""),
                            firstName = m.optString("firstName", ""),
                            lastName = m.optString("lastName", ""),
                            usageInBytes = m.optLong("usageInBytes", 0L).coerceAtLeast(0L)
                        )
                    }
                }
                members.sortByDescending { it.usageInBytes }
                FamilyStorageSummary(
                    displayLabel = famObj.optString("displayLabel", ""),
                    displayColorHex = famObj.optString("displayColor", ""),
                    usageInBytes = famObj.optLong("usageInBytes", 0L).coerceAtLeast(0L),
                    members = members
                )
            } else {
                null
            }

            StorageUsageSnapshot(
                totalBytes = totalBytes,
                usedBytes = usedBytes,
                commerceBytes = commerceBytes,
                compBytes = compBytes,
                mediaCategories = categories,
                quotaStatus = quotaStatus,
                familyStorage = familySummary
            )
        }.getOrNull()
    }

    fun parseNextLargerPlan(json: String): NextLargerPlanInfo? {
        if (json.isBlank()) return null
        return runCatching {
            val root = JSONObject(json)
            val planName = root.optString("planName", "").trim()
            val price = root.optString("priceForDisplay", "").trim()
            if (planName.isEmpty() || price.isEmpty()) return null
            NextLargerPlanInfo(
                planName = planName,
                priceForDisplay = price,
                highestTierPlanName = root.optString("highestTierPlanName", "").trim(),
                userEligibleForOffer = root.optBoolean("userEligibleForOffer", false)
            )
        }.getOrNull()
    }

    fun parseUpgradeScreen(json: String): StorageUpgradeScreen? {
        if (json.isBlank()) return null
        return runCatching {
            val root = JSONObject(json)
            val content = root.optJSONObject("content") ?: return null
            val header = content.optJSONObject("header") ?: JSONObject()
            val optsArr = content.optJSONArray("purchaseOptions") ?: return null
            val options = mutableListOf<StorageUpgradeOption>()
            for (i in 0 until optsArr.length()) {
                val o = optsArr.optJSONObject(i) ?: continue
                val buyParams = o.optString("buyParams", "").trim()
                val title = o.optString("title", "").trim().ifBlank { o.optString("planName", "").trim() }
                if (title.isEmpty()) continue
                options += StorageUpgradeOption(
                    planName = o.optString("planName", title).trim(),
                    title = title,
                    subtitle = o.optString("subtitle", "").trim(),
                    details = o.optString("details", "").trim(),
                    footer = o.optString("footer", "").trim(),
                    buyParams = buyParams,
                    selected = o.optBoolean("selected", false)
                )
            }
            if (options.isEmpty()) return null
            val actionsArr = content.optJSONArray("actions")
            var primaryActionTitle = ""
            if (actionsArr != null) {
                for (i in 0 until actionsArr.length()) {
                    val a = actionsArr.optJSONObject(i) ?: continue
                    val action = a.optString("action", "")
                    if (a.optBoolean("isDefault", false) || !action.equals("dismiss", ignoreCase = true)) {
                        primaryActionTitle = a.optString("title", "").trim()
                        if (a.optBoolean("isDefault", false)) break
                    }
                }
            }
            StorageUpgradeScreen(
                title = header.optString("title", "").trim(),
                message = header.optString("message", "").trim(),
                options = options,
                primaryActionTitle = primaryActionTitle
            )
        }.getOrNull()
    }

    fun parseEligibleDevices(json: String): List<String> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val root = JSONObject(json)
            val arr = root.optJSONArray("ContinueOnDeviceEligibleDeviceInfo") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val name = arr.optString(i, "").trim()
                    if (name.isNotEmpty()) add(name)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun parseBackupDeviceCount(json: String): Int? {
        if (json.isBlank()) return null
        return runCatching {
            val root = JSONObject(json)
            val devices = root.optJSONArray("devices") ?: return null
            if (devices.length() == 0) return 0
            // Matches iCloud.com RootComponentRoute.js: `devices.filter(d => d.latestBackup)`
            var backedUpCount = 0
            for (i in 0 until devices.length()) {
                val d = devices.optJSONObject(i) ?: continue
                val latestBackup = d.optString("latestBackup", "").trim()
                val hasExplicitBackup = latestBackup.isNotEmpty() && !latestBackup.equals("null", ignoreCase = true)
                val hasAltBackup = d.optBoolean("hasBackup", false) ||
                    d.optLong("backupTime", 0L) > 0L ||
                    d.optLong("latestBackupTime", 0L) > 0L
                if (hasExplicitBackup || hasAltBackup) {
                    backedUpCount++
                }
            }
            backedUpCount
        }.getOrNull()
    }

    /**
     * Parses CloudKit `CPLLibraryInfo` (`PrimarySync-0000-LI`) records/lookup response for
     * exact `(photosCount, videosCount)` matching iCloud.com `/storage/`.
     */
    fun parseCloudLibraryPhotoVideoCounts(json: String): Pair<Int, Int>? {
        if (json.isBlank()) return null
        return runCatching {
            val root = JSONObject(json)
            val records = root.optJSONArray("records") ?: return null
            for (i in 0 until records.length()) {
                val rec = records.optJSONObject(i) ?: continue
                val fields = rec.optJSONObject("fields") ?: continue
                val photosField = fields.optJSONObject("photosCount")
                val videosField = fields.optJSONObject("videosCount")
                if (photosField != null || videosField != null) {
                    val photos = photosField?.optInt("value", 0)?.coerceAtLeast(0) ?: 0
                    val videos = videosField?.optInt("value", 0)?.coerceAtLeast(0) ?: 0
                    return photos to videos
                }
            }
            null
        }.getOrNull()
    }

    /**
     * Removes empty-valued cookie entries (e.g. cleared `X-APPLE-WEBAUTH-HSA-LOGIN=` left behind
     * when `Max-Age=0` cookies are retained in `CookieMap`) so Apple setup endpoints
     * like `getCoDEligibleDevicesList` and `continueOnDevice` do not reject them with HTTP 421.
     */
    fun sanitizeCookieHeader(cookieStr: String): String =
        cookieStr.split(';')
            .asSequence()
            .map { it.trim() }
            .filter { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) return@filter false
                val value = part.substring(eq + 1).trim()
                value.isNotEmpty()
            }
            .joinToString("; ")

    /**
     * Builds email -> photoUrl and normalizedName -> photoUrl lookup maps from
     * `Icloudcore.fetchContactsStartup` JSON, matching iCloud.com `/storage/` family avatar lookup.
     */
    fun extractContactPhotoMap(contactsStartupJson: String): Pair<Map<String, String>, Map<String, String>> {
        if (contactsStartupJson.isBlank()) return emptyMap<String, String>() to emptyMap()
        val byEmail = linkedMapOf<String, String>()
        val byName = linkedMapOf<String, String>()
        runCatching {
            val root = JSONObject(contactsStartupJson)
            if (!root.optBoolean("success", false)) return@runCatching
            val contacts = root.optJSONArray("contacts") ?: return@runCatching
            for (i in 0 until contacts.length()) {
                val c = contacts.optJSONObject(i) ?: continue
                val photoUrl = c.optJSONObject("photo")?.optString("url", "").orEmpty().trim()
                if (photoUrl.isBlank()) continue

                val emails = c.optJSONArray("emailAddresses")
                if (emails != null) {
                    for (j in 0 until emails.length()) {
                        val entry = emails.optJSONObject(j) ?: continue
                        val email = entry.optString("field", "")
                            .ifBlank { entry.optString("value", "") }
                            .trim()
                            .lowercase(Locale.ROOT)
                        if (email.isNotEmpty() && !byEmail.containsKey(email)) {
                            byEmail[email] = photoUrl
                        }
                    }
                }

                val first = c.optString("firstName", "").trim()
                val last = c.optString("lastName", "").trim()
                val candidates = listOf(
                    "$last$first",
                    "$first$last",
                    "$first $last".trim(),
                    "$last $first".trim(),
                    c.optString("nickName", "").trim()
                ).filter { it.isNotEmpty() }
                for (name in candidates) {
                    val key = name.lowercase(Locale.ROOT)
                    if (!byName.containsKey(key)) {
                        byName[key] = photoUrl
                    }
                }
            }
        }
        return byEmail to byName
    }
}
