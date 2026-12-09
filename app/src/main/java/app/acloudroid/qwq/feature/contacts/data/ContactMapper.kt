package app.acloudroid.qwq.feature.contacts.data

import android.provider.ContactsContract.CommonDataKinds
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure Kotlin bidirectional mapper between Go `contactsws` JSON DTOs and Android
 * `ContactsContract.CommonDataKinds` types/labels.
 *
 * Preserves rich custom labels discovered in K0 (e.g. `中国移动`, `香港`, `🇵🇭`, `Gmail`,
 * `iCloud`, `QQ`, `WeChat`, `YoungerBrother`, empty strings) via `TYPE_CUSTOM` + `LABEL`.
 */
object ContactMapper {

    /** Bump when field projection changes so existing unchanged etag rows get re-projected cleanly. */
    const val SYNC_SCHEMA_TAG = "k1_2"

    // -------------------------------------------------------------------------
    // JSON <-> Domain Model Parsing / Serialization
    // -------------------------------------------------------------------------

    fun parseStartupPayload(jsonStr: String): ContactsStartupPayload {
        val root = JSONObject(jsonStr)
        val syncToken = root.optString("syncToken", "")
        val prefToken = root.optString("prefToken", "")
        val meCardId = root.optString("meCardId", "")

        val contacts = mutableListOf<ICloudContact>()
        val contactsArr = root.optJSONArray("contacts") ?: JSONArray()
        for (i in 0 until contactsArr.length()) {
            val obj = contactsArr.optJSONObject(i) ?: continue
            parseContactObject(obj)?.let { contacts.add(it) }
        }

        val groups = mutableListOf<ICloudContactGroup>()
        val groupsArr = root.optJSONArray("groups") ?: JSONArray()
        for (i in 0 until groupsArr.length()) {
            val obj = groupsArr.optJSONObject(i) ?: continue
            parseGroupObject(obj)?.let { groups.add(it) }
        }

        return ContactsStartupPayload(
            syncToken = syncToken,
            prefToken = prefToken,
            meCardId = meCardId,
            contacts = contacts,
            groups = groups,
        )
    }

    fun parseContactObject(obj: JSONObject): ICloudContact? {
        val contactId = obj.optString("contactId", "").trim()
        if (contactId.isEmpty()) return null

        val photoObj = obj.optJSONObject("photo")
        val photo = if (photoObj != null) {
            val url = photoObj.optString("url", "")
            val sig = photoObj.optString("signature", "")
            if (url.isNotBlank() || sig.isNotBlank()) {
                val crop = photoObj.optJSONObject("crop")
                ContactPhotoInfo(
                    signature = sig,
                    url = url,
                    cropX = crop?.optInt("x", 0) ?: 0,
                    cropY = crop?.optInt("y", 0) ?: 0,
                    cropWidth = crop?.optInt("width", 0) ?: 0,
                    cropHeight = crop?.optInt("height", 0) ?: 0,
                )
            } else {
                null
            }
        } else {
            null
        }

        return ICloudContact(
            contactId = contactId,
            etag = obj.optString("etag", ""),
            firstName = obj.optString("firstName", ""),
            lastName = obj.optString("lastName", ""),
            middleName = obj.optString("middleName", ""),
            prefix = obj.optString("prefix", ""),
            suffix = obj.optString("suffix", ""),
            phoneticFirstName = obj.optString("phoneticFirstName", ""),
            phoneticLastName = obj.optString("phoneticLastName", ""),
            nickName = obj.optString("nickName", ""),
            companyName = obj.optString("companyName", ""),
            department = obj.optString("department", ""),
            jobTitle = obj.optString("jobTitle", ""),
            isCompany = obj.optBoolean("isCompany", false),
            birthday = obj.optString("birthday", ""),
            isBirthdayYearless = obj.optBoolean("isBirthdayYearless", false),
            notes = obj.optString("notes", ""),
            phones = parseLabeledValues(obj.optJSONArray("phones")),
            emailAddresses = parseLabeledValues(obj.optJSONArray("emailAddresses")),
            streetAddresses = parsePostalAddresses(obj.optJSONArray("streetAddresses")),
            dates = parseLabeledValues(obj.optJSONArray("dates")),
            urls = parseLabeledValues(obj.optJSONArray("urls")),
            relatedNames = parseLabeledValues(obj.optJSONArray("relatedNames")),
            ims = parseIms(obj.optJSONArray("IMs")),
            profiles = parseProfiles(obj.optJSONArray("profiles")),
            photo = photo,
            rawCardJson = obj.optString("rawCardJson", ""),
        )
    }

    fun parseGroupObject(obj: JSONObject): ICloudContactGroup? {
        val groupId = obj.optString("groupId", "").trim()
        if (groupId.isEmpty()) return null
        val ids = mutableListOf<String>()
        val arr = obj.optJSONArray("contactIds") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val id = arr.optString(i, "").trim()
            if (id.isNotEmpty()) ids.add(id)
        }
        return ICloudContactGroup(
            groupId = groupId,
            name = obj.optString("name", ""),
            etag = obj.optString("etag", ""),
            contactIds = ids,
        )
    }

    fun toGoContactJson(contact: ICloudContact): String {
        val obj = JSONObject().apply {
            if (contact.contactId.isNotBlank()) put("contactId", contact.contactId)
            if (contact.etag.isNotBlank()) put("etag", contact.etag)
            if (contact.firstName.isNotBlank()) put("firstName", contact.firstName)
            if (contact.lastName.isNotBlank()) put("lastName", contact.lastName)
            if (contact.middleName.isNotBlank()) put("middleName", contact.middleName)
            if (contact.prefix.isNotBlank()) put("prefix", contact.prefix)
            if (contact.suffix.isNotBlank()) put("suffix", contact.suffix)
            if (contact.phoneticFirstName.isNotBlank()) put("phoneticFirstName", contact.phoneticFirstName)
            if (contact.phoneticLastName.isNotBlank()) put("phoneticLastName", contact.phoneticLastName)
            if (contact.nickName.isNotBlank()) put("nickName", contact.nickName)
            if (contact.companyName.isNotBlank()) put("companyName", contact.companyName)
            if (contact.department.isNotBlank()) put("department", contact.department)
            if (contact.jobTitle.isNotBlank()) put("jobTitle", contact.jobTitle)
            put("isCompany", contact.isCompany)
            if (contact.birthday.isNotBlank()) {
                put("birthday", contact.birthday)
                if (contact.isBirthdayYearless) put("isBirthdayYearless", true)
            }
            if (contact.notes.isNotBlank()) put("notes", contact.notes)
            if (contact.phones.isNotEmpty()) put("phones", serializeLabeledValues(contact.phones))
            if (contact.emailAddresses.isNotEmpty()) put("emailAddresses", serializeLabeledValues(contact.emailAddresses))
            if (contact.streetAddresses.isNotEmpty()) put("streetAddresses", serializePostalAddresses(contact.streetAddresses))
            if (contact.dates.isNotEmpty()) put("dates", serializeLabeledValues(contact.dates))
            if (contact.urls.isNotEmpty()) put("urls", serializeLabeledValues(contact.urls))
            if (contact.relatedNames.isNotEmpty()) put("relatedNames", serializeLabeledValues(contact.relatedNames))
            if (contact.ims.isNotEmpty()) put("IMs", serializeIms(contact.ims))
            put("profilesManaged", true)
            if (contact.profiles.isNotEmpty()) put("profiles", serializeProfiles(contact.profiles))
            if (contact.photoDataUrl.isNotBlank()) {
                put("photoDataUrl", contact.photoDataUrl)
                val p = contact.photo
                if (p != null && p.cropWidth > 0 && p.cropHeight > 0) {
                    put(
                        "photo",
                        JSONObject().put(
                            "crop",
                            JSONObject()
                                .put("x", p.cropX)
                                .put("y", p.cropY)
                                .put("width", p.cropWidth)
                                .put("height", p.cropHeight)
                        )
                    )
                }
            } else if (contact.photoRemove) {
                put("photoRemove", true)
            }
        }
        return obj.toString()
    }

    fun toGoGroupJson(group: ICloudContactGroup): String {
        return JSONObject().apply {
            if (group.groupId.isNotBlank()) put("groupId", group.groupId)
            if (group.etag.isNotBlank()) put("etag", group.etag)
            put("name", group.name)
            put("contactIds", JSONArray().apply { group.contactIds.forEach { put(it) } })
        }.toString()
    }

    // -------------------------------------------------------------------------
    // Label <-> Android CommonDataKinds Type Mapping (Lossless Round-Trip)
    // -------------------------------------------------------------------------

    fun iCloudPhoneLabelToAndroid(label: String): Pair<Int, String?> {
        val trimmed = label.trim()
        return when (trimmed.uppercase()) {
            "MOBILE" -> CommonDataKinds.Phone.TYPE_MOBILE to null
            "HOME" -> CommonDataKinds.Phone.TYPE_HOME to null
            "WORK" -> CommonDataKinds.Phone.TYPE_WORK to null
            "MAIN" -> CommonDataKinds.Phone.TYPE_MAIN to null
            "HOME FAX", "FAX_HOME" -> CommonDataKinds.Phone.TYPE_FAX_HOME to null
            "WORK FAX", "FAX_WORK" -> CommonDataKinds.Phone.TYPE_FAX_WORK to null
            "PAGER" -> CommonDataKinds.Phone.TYPE_PAGER to null
            "OTHER", "" -> CommonDataKinds.Phone.TYPE_OTHER to null
            else -> CommonDataKinds.Phone.TYPE_CUSTOM to trimmed
        }
    }

    fun androidPhoneTypeToICloud(type: Int, customLabel: String?): String = when (type) {
        CommonDataKinds.Phone.TYPE_MOBILE -> "MOBILE"
        CommonDataKinds.Phone.TYPE_HOME -> "HOME"
        CommonDataKinds.Phone.TYPE_WORK -> "WORK"
        CommonDataKinds.Phone.TYPE_MAIN -> "MAIN"
        CommonDataKinds.Phone.TYPE_FAX_HOME -> "HOME FAX"
        CommonDataKinds.Phone.TYPE_FAX_WORK -> "WORK FAX"
        CommonDataKinds.Phone.TYPE_PAGER -> "PAGER"
        CommonDataKinds.Phone.TYPE_CUSTOM -> customLabel?.trim().takeUnless { it.isNullOrEmpty() } ?: "OTHER"
        else -> "OTHER"
    }

    fun iCloudEmailLabelToAndroid(label: String): Pair<Int, String?> {
        val trimmed = label.trim()
        return when (trimmed.uppercase()) {
            "HOME" -> CommonDataKinds.Email.TYPE_HOME to null
            "WORK" -> CommonDataKinds.Email.TYPE_WORK to null
            "MOBILE" -> CommonDataKinds.Email.TYPE_MOBILE to null
            "OTHER", "" -> CommonDataKinds.Email.TYPE_OTHER to null
            else -> CommonDataKinds.Email.TYPE_CUSTOM to trimmed
        }
    }

    fun androidEmailTypeToICloud(type: Int, customLabel: String?): String = when (type) {
        CommonDataKinds.Email.TYPE_HOME -> "HOME"
        CommonDataKinds.Email.TYPE_WORK -> "WORK"
        CommonDataKinds.Email.TYPE_MOBILE -> "MOBILE"
        CommonDataKinds.Email.TYPE_CUSTOM -> customLabel?.trim().takeUnless { it.isNullOrEmpty() } ?: "OTHER"
        else -> "OTHER"
    }

    fun iCloudAddressLabelToAndroid(label: String): Pair<Int, String?> {
        val trimmed = label.trim()
        return when (trimmed.uppercase()) {
            "HOME" -> CommonDataKinds.StructuredPostal.TYPE_HOME to null
            "WORK" -> CommonDataKinds.StructuredPostal.TYPE_WORK to null
            "OTHER", "" -> CommonDataKinds.StructuredPostal.TYPE_OTHER to null
            else -> CommonDataKinds.StructuredPostal.TYPE_CUSTOM to trimmed
        }
    }

    fun androidAddressTypeToICloud(type: Int, customLabel: String?): String = when (type) {
        CommonDataKinds.StructuredPostal.TYPE_HOME -> "HOME"
        CommonDataKinds.StructuredPostal.TYPE_WORK -> "WORK"
        CommonDataKinds.StructuredPostal.TYPE_CUSTOM -> customLabel?.trim().takeUnless { it.isNullOrEmpty() } ?: "OTHER"
        else -> "OTHER"
    }

    fun iCloudUrlLabelToAndroid(label: String): Pair<Int, String?> {
        val trimmed = label.trim()
        return when (trimmed.uppercase()) {
            "HOMEPAGE" -> CommonDataKinds.Website.TYPE_HOMEPAGE to null
            "HOME" -> CommonDataKinds.Website.TYPE_HOME to null
            "WORK" -> CommonDataKinds.Website.TYPE_WORK to null
            "BLOG" -> CommonDataKinds.Website.TYPE_BLOG to null
            "PROFILE" -> CommonDataKinds.Website.TYPE_PROFILE to null
            "OTHER", "" -> CommonDataKinds.Website.TYPE_OTHER to null
            else -> CommonDataKinds.Website.TYPE_CUSTOM to trimmed
        }
    }

    fun androidUrlTypeToICloud(type: Int, customLabel: String?): String = when (type) {
        CommonDataKinds.Website.TYPE_HOMEPAGE -> "HOMEPAGE"
        CommonDataKinds.Website.TYPE_HOME -> "HOME"
        CommonDataKinds.Website.TYPE_WORK -> "WORK"
        CommonDataKinds.Website.TYPE_BLOG -> "BLOG"
        CommonDataKinds.Website.TYPE_PROFILE -> "PROFILE"
        CommonDataKinds.Website.TYPE_CUSTOM -> customLabel?.trim().takeUnless { it.isNullOrEmpty() } ?: "OTHER"
        else -> "OTHER"
    }

    fun iCloudDateLabelToAndroid(label: String): Pair<Int, String?> {
        val trimmed = label.trim()
        return when (trimmed.uppercase()) {
            "ANNIVERSARY" -> CommonDataKinds.Event.TYPE_ANNIVERSARY to null
            "OTHER", "" -> CommonDataKinds.Event.TYPE_OTHER to null
            else -> CommonDataKinds.Event.TYPE_CUSTOM to trimmed
        }
    }

    fun androidDateTypeToICloud(type: Int, customLabel: String?): String = when (type) {
        CommonDataKinds.Event.TYPE_ANNIVERSARY -> "ANNIVERSARY"
        CommonDataKinds.Event.TYPE_CUSTOM -> customLabel?.trim().takeUnless { it.isNullOrEmpty() } ?: "OTHER"
        else -> "OTHER"
    }

    fun iCloudRelationLabelToAndroid(label: String): Pair<Int, String?> {
        val trimmed = label.trim()
        return when (trimmed.uppercase()) {
            "FATHER" -> CommonDataKinds.Relation.TYPE_FATHER to null
            "MOTHER" -> CommonDataKinds.Relation.TYPE_MOTHER to null
            "PARENT" -> CommonDataKinds.Relation.TYPE_PARENT to null
            "BROTHER" -> CommonDataKinds.Relation.TYPE_BROTHER to null
            "SISTER" -> CommonDataKinds.Relation.TYPE_SISTER to null
            "CHILD" -> CommonDataKinds.Relation.TYPE_CHILD to null
            "FRIEND" -> CommonDataKinds.Relation.TYPE_FRIEND to null
            "SPOUSE" -> CommonDataKinds.Relation.TYPE_SPOUSE to null
            "PARTNER" -> CommonDataKinds.Relation.TYPE_PARTNER to null
            "ASSISTANT" -> CommonDataKinds.Relation.TYPE_ASSISTANT to null
            "MANAGER" -> CommonDataKinds.Relation.TYPE_MANAGER to null
            else -> CommonDataKinds.Relation.TYPE_CUSTOM to (trimmed.ifEmpty { "OTHER" })
        }
    }

    fun androidRelationTypeToICloud(type: Int, customLabel: String?): String = when (type) {
        CommonDataKinds.Relation.TYPE_FATHER -> "FATHER"
        CommonDataKinds.Relation.TYPE_MOTHER -> "MOTHER"
        CommonDataKinds.Relation.TYPE_PARENT -> "PARENT"
        CommonDataKinds.Relation.TYPE_BROTHER -> "BROTHER"
        CommonDataKinds.Relation.TYPE_SISTER -> "SISTER"
        CommonDataKinds.Relation.TYPE_CHILD -> "CHILD"
        CommonDataKinds.Relation.TYPE_FRIEND -> "FRIEND"
        CommonDataKinds.Relation.TYPE_SPOUSE -> "SPOUSE"
        CommonDataKinds.Relation.TYPE_PARTNER -> "PARTNER"
        CommonDataKinds.Relation.TYPE_ASSISTANT -> "ASSISTANT"
        CommonDataKinds.Relation.TYPE_MANAGER -> "MANAGER"
        CommonDataKinds.Relation.TYPE_CUSTOM -> customLabel?.trim().takeUnless { it.isNullOrEmpty() } ?: "OTHER"
        else -> "OTHER"
    }

    fun iCloudImServiceToAndroid(service: String, label: String): Pair<Int, String?> {
        val svc = service.trim().ifEmpty { label.trim() }
        return when (svc.uppercase()) {
            "AIM" -> CommonDataKinds.Im.PROTOCOL_AIM to null
            "MSN" -> CommonDataKinds.Im.PROTOCOL_MSN to null
            "YAHOO" -> CommonDataKinds.Im.PROTOCOL_YAHOO to null
            "SKYPE" -> CommonDataKinds.Im.PROTOCOL_SKYPE to null
            "QQ" -> CommonDataKinds.Im.PROTOCOL_QQ to null
            "GOOGLETALK", "GOOGLE TALK" -> CommonDataKinds.Im.PROTOCOL_GOOGLE_TALK to null
            "ICQ" -> CommonDataKinds.Im.PROTOCOL_ICQ to null
            "JABBER" -> CommonDataKinds.Im.PROTOCOL_JABBER to null
            else -> CommonDataKinds.Im.PROTOCOL_CUSTOM to (svc.ifEmpty { "IM" })
        }
    }

    fun androidImProtocolToICloud(protocol: Int, customProtocol: String?): String = when (protocol) {
        CommonDataKinds.Im.PROTOCOL_AIM -> "AIM"
        CommonDataKinds.Im.PROTOCOL_MSN -> "MSN"
        CommonDataKinds.Im.PROTOCOL_YAHOO -> "Yahoo"
        CommonDataKinds.Im.PROTOCOL_SKYPE -> "Skype"
        CommonDataKinds.Im.PROTOCOL_QQ -> "QQ"
        CommonDataKinds.Im.PROTOCOL_GOOGLE_TALK -> "GoogleTalk"
        CommonDataKinds.Im.PROTOCOL_ICQ -> "ICQ"
        CommonDataKinds.Im.PROTOCOL_JABBER -> "Jabber"
        CommonDataKinds.Im.PROTOCOL_CUSTOM -> customProtocol?.trim().takeUnless { it.isNullOrEmpty() } ?: "IM"
        else -> "IM"
    }

    /**
     * Returns true for Apple-internal `profiles[]` routing handles (`x-apple:...` used by
     * FaceTime / iMessage / Game Center) which must not be projected to Android UI.
     */
    fun isAppleInternalProfile(label: String, url: String): Boolean {
        val cleanUrl = url.trim()
        val cleanLabel = label.trim()
        val lowerUrl = cleanUrl.lowercase()
        if (lowerUrl.startsWith("x-apple:")) return true
        if (cleanLabel.isEmpty() && !lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://")) {
            return true
        }
        return false
    }

    fun isKnownSocialProfileService(service: String): Boolean {
        return when (service.trim().uppercase()) {
            "TWITTER", "X", "FACEBOOK", "INSTAGRAM", "LINKEDIN",
            "FLICKR", "MYSPACE", "WEIBO", "SINAWEIBO", "SINA WEIBO",
            "TENCENTWEIBO", "TENCENT WEIBO", "YELP", "GITHUB",
            "YOUTUBE", "TIKTOK", "MASTODON", "THREADS", "BLUESKY",
            "微博", "新浪微博", "腾讯微博",
            -> true
            else -> false
        }
    }

    /**
     * Converts an iCloud `profiles[]` entry into an Android `Im` `(customProtocol, displayHandle)` pair.
     * Example: `{label="TWITTER", url="http://twitter.com/meow_huan"}` -> `("Twitter", "@meow_huan")`.
     */
    fun iCloudProfileToAndroidIm(profile: ContactSocialProfile): Pair<String, String> {
        val rawLabel = profile.label.trim().ifEmpty { profile.service.trim() }
        val displayProtocol = iCloudProfileLabelToDisplay(rawLabel)
        val rawHandle = extractSocialProfileHandle(profile)
        val displayHandle = if (
            rawLabel.equals("TWITTER", ignoreCase = true) &&
            rawHandle.isNotEmpty() &&
            !rawHandle.startsWith("@") &&
            !rawHandle.contains("/") &&
            !rawHandle.startsWith("http", ignoreCase = true)
        ) {
            "@$rawHandle"
        } else {
            rawHandle
        }
        return displayProtocol to displayHandle
    }

    /**
     * Converts an Android `Im` row that originated from (or matches) a social profile back into an
     * iCloud `profiles[]` entry. Preserves original URL verbatim when the handle is unchanged.
     */
    fun androidImToICloudProfile(
        customProtocol: String,
        handle: String,
        originalLabel: String? = null,
        originalUrl: String? = null,
    ): ContactSocialProfile {
        val cleanHandle = handle.trim()
        val cleanProtocol = customProtocol.trim()
        val canonicalLabel = displayProfileLabelToICloud(cleanProtocol, originalLabel)

        val origUrl = originalUrl?.trim().orEmpty()
        if (origUrl.isNotEmpty()) {
            val origLabelNorm = originalLabel?.trim().orEmpty()
            val origHandle = extractHandleFromUrl(origUrl)
            val handleUnchanged = cleanHandle.removePrefix("@").equals(origHandle.removePrefix("@"), ignoreCase = true) ||
                cleanHandle.equals(origUrl, ignoreCase = true)
            val labelUnchanged = origLabelNorm.isEmpty() ||
                origLabelNorm.equals(canonicalLabel, ignoreCase = true) ||
                iCloudProfileLabelToDisplay(origLabelNorm).equals(cleanProtocol, ignoreCase = true)
            if (handleUnchanged && labelUnchanged) {
                return ContactSocialProfile(
                    label = origLabelNorm.ifEmpty { canonicalLabel },
                    url = origUrl,
                    user = origHandle.takeIf { it.isNotEmpty() && !it.contains("/") }.orEmpty(),
                )
            }
        }

        val userPart = cleanHandle.removePrefix("@").trim()
        val url = if (cleanHandle.startsWith("http://", ignoreCase = true) || cleanHandle.startsWith("https://", ignoreCase = true)) {
            cleanHandle
        } else {
            buildCanonicalProfileUrl(canonicalLabel, userPart)
        }
        val finalUser = if (cleanHandle.startsWith("http://", ignoreCase = true) || cleanHandle.startsWith("https://", ignoreCase = true)) {
            extractHandleFromUrl(cleanHandle)
        } else {
            userPart
        }
        return ContactSocialProfile(
            label = canonicalLabel,
            url = url,
            user = finalUser,
        )
    }

    private fun iCloudProfileLabelToDisplay(label: String): String = when (label.trim().uppercase()) {
        "TWITTER" -> "Twitter"
        "FACEBOOK" -> "Facebook"
        "INSTAGRAM" -> "Instagram"
        "LINKEDIN" -> "LinkedIn"
        "FLICKR" -> "Flickr"
        "MYSPACE" -> "MySpace"
        "SINAWEIBO", "WEIBO" -> "Weibo"
        "TENCENTWEIBO" -> "Tencent Weibo"
        "YELP" -> "Yelp"
        "GITHUB" -> "GitHub"
        "YOUTUBE" -> "YouTube"
        "TIKTOK" -> "TikTok"
        "" -> "Social"
        else -> label.trim()
    }

    private fun displayProfileLabelToICloud(display: String, originalLabel: String?): String {
        val upper = display.trim().uppercase()
        return when (upper) {
            "TWITTER", "X" -> "TWITTER"
            "FACEBOOK" -> "FACEBOOK"
            "INSTAGRAM" -> "INSTAGRAM"
            "LINKEDIN" -> "LINKEDIN"
            "FLICKR" -> "FLICKR"
            "MYSPACE" -> "MYSPACE"
            "WEIBO", "SINAWEIBO", "SINA WEIBO", "微博", "新浪微博" -> "SINAWEIBO"
            "TENCENTWEIBO", "TENCENT WEIBO", "腾讯微博" -> "TENCENTWEIBO"
            "YELP" -> "YELP"
            else -> originalLabel?.trim().takeUnless { it.isNullOrEmpty() } ?: display.trim().ifEmpty { "PROFILE" }
        }
    }

    private fun extractSocialProfileHandle(profile: ContactSocialProfile): String {
        val urlPath = extractHandleFromUrl(profile.url)
        val user = profile.user.trim()
        if (urlPath.isNotEmpty() && (user.isEmpty() || urlPath.contains("/"))) {
            return urlPath
        }
        return user.ifEmpty { urlPath }.ifEmpty { profile.url.trim() }
    }

    private fun extractHandleFromUrl(url: String): String {
        val clean = url.trim()
        if (clean.isEmpty()) return ""
        val withoutScheme = when {
            clean.startsWith("https://", ignoreCase = true) -> clean.substring(8)
            clean.startsWith("http://", ignoreCase = true) -> clean.substring(7)
            else -> return clean
        }
        val slashIdx = withoutScheme.indexOf('/')
        if (slashIdx < 0 || slashIdx >= withoutScheme.length - 1) return clean
        val path = withoutScheme.substring(slashIdx + 1).trim('/').substringBefore('?').substringBefore('#')
        return path.ifEmpty { clean }
    }

    private fun buildCanonicalProfileUrl(canonicalLabel: String, user: String): String {
        val cleanUser = user.trim().trimStart('@')
        if (cleanUser.isEmpty()) return ""
        return when (canonicalLabel.uppercase()) {
            "TWITTER" -> "https://twitter.com/$cleanUser"
            "FACEBOOK" -> "https://www.facebook.com/$cleanUser"
            "INSTAGRAM" -> "https://www.instagram.com/$cleanUser"
            "LINKEDIN" -> "https://www.linkedin.com/in/$cleanUser"
            "SINAWEIBO", "WEIBO" -> "https://weibo.com/$cleanUser"
            "FLICKR" -> "https://www.flickr.com/photos/$cleanUser"
            "GITHUB" -> "https://github.com/$cleanUser"
            "YOUTUBE" -> "https://www.youtube.com/@$cleanUser"
            "TIKTOK" -> "https://www.tiktok.com/@$cleanUser"
            else -> cleanUser
        }
    }

    /**
     * Converts iCloud birthday (`YYYY-MM-DD`, or `1604-MM-DD` / `isBirthdayYearless=true`) into
     * Android `CommonDataKinds.Event.START_DATE` (`YYYY-MM-DD` or `--MM-DD`).
     */
    fun iCloudBirthdayToAndroid(birthday: String, isYearless: Boolean): String {
        val clean = birthday.trim()
        if (clean.isEmpty()) return ""
        if (clean.startsWith("--")) return clean
        val parts = clean.split("-")
        if (parts.size == 3 && (isYearless || parts[0] == "1604")) {
            return "--${parts[1]}-${parts[2]}"
        }
        return clean
    }

    /**
     * Converts Android `Event.START_DATE` (`YYYY-MM-DD` or `--MM-DD`) into iCloud `(birthday, isYearless)`.
     */
    fun androidBirthdayToICloud(startDate: String): Pair<String, Boolean> {
        val clean = startDate.trim()
        if (clean.isEmpty()) return "" to false
        if (clean.startsWith("--") && clean.length >= 7) {
            val mmdd = clean.removePrefix("--")
            return "1604-$mmdd" to true
        }
        val parts = clean.split("-")
        if (parts.size == 3 && parts[0] == "1604") {
            return clean to true
        }
        return clean to false
    }

    fun formatPostalAddress(addr: ContactPostalAddress): String {
        val parts = listOf(
            addr.country,
            addr.state,
            addr.city,
            addr.subLocality,
            addr.street,
            addr.postalCode,
        ).map { it.trim() }.filter { it.isNotEmpty() }
        return parts.joinToString(" ")
    }

    /**
     * Builds a clean display name matching CJK conventions (no extra space between CJK family & given
     * names) and Western conventions (space-separated).
     */
    fun buildDisplayName(contact: ICloudContact): String {
        val hasPersonalName = contact.firstName.isNotBlank() || contact.lastName.isNotBlank() || contact.middleName.isNotBlank()
        if (contact.isCompany && !hasPersonalName && contact.companyName.isNotBlank()) {
            return contact.companyName.trim()
        }
        if (hasPersonalName) {
            val isCjk = containsCjk(contact.lastName) || containsCjk(contact.firstName)
            return if (isCjk) {
                buildString {
                    if (contact.lastName.isNotBlank()) append(contact.lastName.trim())
                    if (contact.middleName.isNotBlank()) append(contact.middleName.trim())
                    if (contact.firstName.isNotBlank()) append(contact.firstName.trim())
                }
            } else {
                listOf(
                    contact.prefix,
                    contact.firstName,
                    contact.middleName,
                    contact.lastName,
                    contact.suffix,
                ).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
            }
        }
        return contact.companyName.trim()
            .ifEmpty { contact.nickName.trim() }
            .ifEmpty { contact.phones.firstOrNull()?.value.orEmpty() }
            .ifEmpty { contact.emailAddresses.firstOrNull()?.value.orEmpty() }
    }

    private fun containsCjk(s: String): Boolean = s.any { ch ->
        val ub = Character.UnicodeBlock.of(ch)
        ub == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            ub == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            ub == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
            ub == Character.UnicodeBlock.HIRAGANA ||
            ub == Character.UnicodeBlock.KATAKANA ||
            ub == Character.UnicodeBlock.HANGUL_SYLLABLES
    }

    private fun parseLabeledValues(arr: JSONArray?): List<ContactLabeledValue> {
        if (arr == null) return emptyList()
        val out = mutableListOf<ContactLabeledValue>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val value = item.optString("field", "").trim()
            if (value.isNotEmpty()) {
                out.add(ContactLabeledValue(label = item.optString("label", ""), value = value))
            }
        }
        return out
    }

    private fun serializeLabeledValues(items: List<ContactLabeledValue>): JSONArray = JSONArray().apply {
        items.forEach { item ->
            put(JSONObject().put("label", item.label).put("field", item.value))
        }
    }

    private fun parsePostalAddresses(arr: JSONArray?): List<ContactPostalAddress> {
        if (arr == null) return emptyList()
        val out = mutableListOf<ContactPostalAddress>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val field = item.optJSONObject("field") ?: continue
            val addr = ContactPostalAddress(
                label = item.optString("label", ""),
                street = field.optString("street", ""),
                subLocality = field.optString("subLocality", ""),
                city = field.optString("city", ""),
                state = field.optString("state", ""),
                postalCode = field.optString("postalCode", ""),
                country = field.optString("country", ""),
                countryCode = field.optString("countryCode", ""),
            )
            if (formatPostalAddress(addr).isNotEmpty()) {
                out.add(addr)
            }
        }
        return out
    }

    private fun serializePostalAddresses(items: List<ContactPostalAddress>): JSONArray = JSONArray().apply {
        items.forEach { addr ->
            val field = JSONObject().apply {
                if (addr.street.isNotBlank()) put("street", addr.street)
                if (addr.subLocality.isNotBlank()) put("subLocality", addr.subLocality)
                if (addr.city.isNotBlank()) put("city", addr.city)
                if (addr.state.isNotBlank()) put("state", addr.state)
                if (addr.postalCode.isNotBlank()) put("postalCode", addr.postalCode)
                if (addr.country.isNotBlank()) put("country", addr.country)
                if (addr.countryCode.isNotBlank()) put("countryCode", addr.countryCode)
            }
            put(JSONObject().put("label", addr.label).put("field", field))
        }
    }

    private fun parseIms(arr: JSONArray?): List<ContactImHandle> {
        if (arr == null) return emptyList()
        val out = mutableListOf<ContactImHandle>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val field = item.optJSONObject("field") ?: continue
            val user = field.optString("userName", "").trim()
            if (user.isNotEmpty()) {
                out.add(
                    ContactImHandle(
                        label = item.optString("label", ""),
                        service = field.optString("IMService", ""),
                        userName = user,
                    )
                )
            }
        }
        return out
    }

    private fun serializeIms(items: List<ContactImHandle>): JSONArray = JSONArray().apply {
        items.forEach { im ->
            val field = JSONObject().apply {
                if (im.service.isNotBlank()) put("IMService", im.service)
                put("userName", im.userName)
            }
            put(JSONObject().put("label", im.label).put("field", field))
        }
    }

    private fun parseProfiles(arr: JSONArray?): List<ContactSocialProfile> {
        if (arr == null) return emptyList()
        val out = mutableListOf<ContactSocialProfile>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val label = item.optString("label", "").trim()
            val url = item.optString("field", "").trim()
            val user = item.optString("user", "").trim()
            val service = item.optString("service", "").trim()
            val userId = item.optString("userIdentifier", "").trim()
            if (isAppleInternalProfile(label.ifEmpty { service }, url)) continue
            if (url.isEmpty() && user.isEmpty()) continue
            out.add(
                ContactSocialProfile(
                    label = label.ifEmpty { service },
                    url = url,
                    user = user,
                    service = service,
                    userIdentifier = userId,
                )
            )
        }
        return out
    }

    private fun serializeProfiles(items: List<ContactSocialProfile>): JSONArray = JSONArray().apply {
        items.forEach { p ->
            put(
                JSONObject().apply {
                    if (p.label.isNotBlank()) put("label", p.label)
                    if (p.url.isNotBlank()) put("field", p.url)
                    if (p.user.isNotBlank()) put("user", p.user)
                    if (p.service.isNotBlank()) put("service", p.service)
                    if (p.userIdentifier.isNotBlank()) put("userIdentifier", p.userIdentifier)
                }
            )
        }
    }
}
