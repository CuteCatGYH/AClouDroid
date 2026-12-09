package app.acloudroid.qwq.feature.contacts.data

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import android.util.Base64
import android.util.Log
import java.io.ByteArrayOutputStream

/**
 * Bidirectional Android [ContactsContract] provider writer/reader.
 *
 * RawContacts sync columns layout:
 * - `SOURCE_ID`: iCloud `contactId` (UUID)
 * - `SYNC1`: iCloud `etag`
 * - `SYNC2`: iCloud `photo.signature` (tracks whether avatar needs re-download)
 * - `SYNC3`: [ContactMapper.SYNC_SCHEMA_TAG]
 * - `SYNC4`: sorted group membership signature (detects group-only membership changes)
 *
 * All downlink mutations set `CALLER_IS_SYNCADAPTER=true` so they never flip `DIRTY=1`.
 */
class ContactsProviderWriter(
    private val contentResolver: ContentResolver,
) {
    data class LocalRawContactRow(
        val rawContactId: Long,
        val sourceId: String,
        val etag: String,
        val photoSignature: String,
        val schemaTag: String,
        val groupSig: String,
        val dirty: Boolean,
        val deleted: Boolean,
    )

    data class LocalGroupRow(
        val localGroupId: Long,
        val sourceId: String,
        val etag: String,
        val title: String,
        val dirty: Boolean,
        val deleted: Boolean,
    )

    data class PhotoSyncTask(
        val rawContactId: Long,
        val contactId: String,
        val photoUrl: String,
        val photoSignature: String,
    )

    data class DownlinkSyncStats(
        val inserted: Int,
        val updated: Int,
        val deleted: Int,
        val groupsCount: Int,
        val totalRemoteContacts: Int,
        val photoTasks: List<PhotoSyncTask>,
    )

    // -------------------------------------------------------------------------
    // Account Visibility & Full Cleanup
    // -------------------------------------------------------------------------

    /**
     * Marks our unified account as visible in [ContactsContract.Settings] so ungrouped contacts
     * are displayed immediately in Samsung, Xiaomi, and Google Contacts apps.
     */
    fun ensureAccountVisible(accountName: String, accountType: String) {
        val uri = asSyncAdapterUri(ContactsContract.Settings.CONTENT_URI, accountName, accountType)
        val values = ContentValues().apply {
            put(ContactsContract.Settings.ACCOUNT_NAME, accountName)
            put(ContactsContract.Settings.ACCOUNT_TYPE, accountType)
            put(ContactsContract.Settings.UNGROUPED_VISIBLE, 1)
            put(ContactsContract.Settings.SHOULD_SYNC, 1)
        }
        runCatching {
            val updated = contentResolver.update(
                uri,
                values,
                "${ContactsContract.Settings.ACCOUNT_NAME} = ? AND ${ContactsContract.Settings.ACCOUNT_TYPE} = ?",
                arrayOf(accountName, accountType),
            )
            if (updated == 0) {
                contentResolver.insert(uri, values)
            }
        }.onFailure {
            Log.w(TAG, "ensureAccountVisible failed: ${it.message}")
        }
    }

    /**
     * Deletes all RawContacts and Groups belonging to `(accountName, accountType)` without
     * removing the shared system Account (used when disabling Contacts while Calendar stays ON).
     */
    fun deleteAllContactsAndGroupsForAccount(accountName: String, accountType: String) {
        val rawUri = asSyncAdapterUri(ContactsContract.RawContacts.CONTENT_URI, accountName, accountType)
        val grpUri = asSyncAdapterUri(ContactsContract.Groups.CONTENT_URI, accountName, accountType)
        runCatching {
            contentResolver.delete(
                rawUri,
                "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ?",
                arrayOf(accountName, accountType),
            )
            contentResolver.delete(
                grpUri,
                "${ContactsContract.Groups.ACCOUNT_NAME} = ? AND ${ContactsContract.Groups.ACCOUNT_TYPE} = ?",
                arrayOf(accountName, accountType),
            )
        }.onFailure {
            Log.w(TAG, "deleteAllContactsAndGroupsForAccount failed: ${it.message}")
        }
    }

    fun hasOutdatedSchemaContacts(accountName: String, accountType: String): Boolean {
        return contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(ContactsContract.RawContacts._ID),
            "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ? " +
                "AND ${ContactsContract.RawContacts.DELETED} = 0 " +
                "AND (${ContactsContract.RawContacts.SYNC3} IS NULL OR ${ContactsContract.RawContacts.SYNC3} != ?)",
            arrayOf(accountName, accountType, ContactMapper.SYNC_SCHEMA_TAG),
            null,
        )?.use { it.moveToFirst() } ?: false
    }

    fun countSyncedContactsAndGroups(accountName: String, accountType: String): Pair<Int, Int> {
        var contacts = 0
        var groups = 0
        contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(ContactsContract.RawContacts._ID),
            "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
            arrayOf(accountName, accountType),
            null,
        )?.use { contacts = it.count }

        contentResolver.query(
            ContactsContract.Groups.CONTENT_URI,
            arrayOf(ContactsContract.Groups._ID),
            "${ContactsContract.Groups.ACCOUNT_NAME} = ? AND ${ContactsContract.Groups.ACCOUNT_TYPE} = ? AND ${ContactsContract.Groups.DELETED} = 0",
            arrayOf(accountName, accountType),
            null,
        )?.use { groups = it.count }

        return contacts to groups
    }

    // -------------------------------------------------------------------------
    // Uplink Queries & Clean-up
    // -------------------------------------------------------------------------

    fun hasPendingLocalMutations(accountName: String, accountType: String): Boolean {
        val hasRaw = contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(ContactsContract.RawContacts._ID),
            "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ? AND (${ContactsContract.RawContacts.DIRTY} = 1 OR ${ContactsContract.RawContacts.DELETED} = 1)",
            arrayOf(accountName, accountType),
            null,
        )?.use { it.count > 0 } ?: false
        if (hasRaw) return true

        return contentResolver.query(
            ContactsContract.Groups.CONTENT_URI,
            arrayOf(ContactsContract.Groups._ID),
            "${ContactsContract.Groups.ACCOUNT_NAME} = ? AND ${ContactsContract.Groups.ACCOUNT_TYPE} = ? AND (${ContactsContract.Groups.DIRTY} = 1 OR ${ContactsContract.Groups.DELETED} = 1)",
            arrayOf(accountName, accountType),
            null,
        )?.use { it.count > 0 } ?: false
    }

    fun queryDeletedRawContacts(accountName: String, accountType: String): List<LocalDeletedContact> {
        val out = mutableListOf<LocalDeletedContact>()
        contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(
                ContactsContract.RawContacts._ID,
                ContactsContract.RawContacts.SOURCE_ID,
                ContactsContract.RawContacts.SYNC1,
            ),
            "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ? AND ${ContactsContract.RawContacts.DELETED} = 1",
            arrayOf(accountName, accountType),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                out.add(
                    LocalDeletedContact(
                        rawContactId = c.getLong(0),
                        contactId = c.getString(1).orEmpty(),
                        etag = c.getString(2).orEmpty(),
                    )
                )
            }
        }
        return out
    }

    fun queryDirtyRawContacts(accountName: String, accountType: String): List<LocalDirtyContact> {
        val localGroupIdToSourceId = queryLocalGroups(accountName, accountType)
            .filter { !it.deleted && it.sourceId.isNotBlank() }
            .associate { it.localGroupId to it.sourceId }

        data class DirtyRowMeta(
            val rawId: Long,
            val sourceId: String,
            val etag: String,
            val photoSig: String,
            val groupSig: String,
        )

        val dirtyRows = LinkedHashMap<Long, DirtyRowMeta>()
        val noCloudPhotoRows = mutableListOf<DirtyRowMeta>()
        contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(
                ContactsContract.RawContacts._ID,
                ContactsContract.RawContacts.SOURCE_ID,
                ContactsContract.RawContacts.SYNC1,
                ContactsContract.RawContacts.SYNC2,
                ContactsContract.RawContacts.SYNC4,
                ContactsContract.RawContacts.DIRTY,
            ),
            "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
            arrayOf(accountName, accountType),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val rawId = c.getLong(0)
                val meta = DirtyRowMeta(
                    rawId = rawId,
                    sourceId = c.getString(1).orEmpty(),
                    etag = c.getString(2).orEmpty(),
                    photoSig = c.getString(3).orEmpty(),
                    groupSig = c.getString(4).orEmpty(),
                )
                val isDirty = c.getInt(5) != 0
                if (isDirty) {
                    dirtyRows[rawId] = meta
                } else if (meta.photoSig.isBlank()) {
                    noCloudPhotoRows.add(meta)
                }
            }
        }

        // Also catch synced contacts that already hold a local photo on Android while cloud
        // photo.signature (SYNC2) is empty (e.g. contacts created before photo uplink existed).
        for (candidate in noCloudPhotoRows) {
            if (hasLocalPhotoRow(candidate.rawId)) {
                dirtyRows[candidate.rawId] = candidate
            }
        }

        if (dirtyRows.isEmpty()) return emptyList()

        return dirtyRows.values.map { meta ->
            readRawContactDetail(meta.rawId, meta.sourceId, meta.etag, meta.photoSig, meta.groupSig, localGroupIdToSourceId)
        }
    }

    private fun hasLocalPhotoRow(rawContactId: Long): Boolean {
        return contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(CommonDataKinds.Photo.PHOTO_FILE_ID, CommonDataKinds.Photo.PHOTO),
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(rawContactId.toString(), CommonDataKinds.Photo.CONTENT_ITEM_TYPE),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val fileId = c.getLong(0)
                val thumb = c.getBlob(1)
                if (fileId > 0L || (thumb != null && thumb.isNotEmpty())) return true
            }
            false
        } ?: false
    }

    /**
     * Reads full-resolution `DisplayPhoto` bytes for [rawContactId], falling back to the
     * `CommonDataKinds.Photo.PHOTO` thumbnail blob if no display photo file is present.
     */
    fun readLocalPhotoBytes(rawContactId: Long): ByteArray? {
        var photoFileId = 0L
        var thumbBytes: ByteArray? = null
        contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(CommonDataKinds.Photo.PHOTO_FILE_ID, CommonDataKinds.Photo.PHOTO),
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(rawContactId.toString(), CommonDataKinds.Photo.CONTENT_ITEM_TYPE),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val fid = c.getLong(0)
                if (fid > 0L) photoFileId = fid
                val blob = c.getBlob(1)
                if (blob != null && blob.isNotEmpty()) thumbBytes = blob
            }
        }

        if (photoFileId > 0L) {
            val uri = ContentUris.withAppendedId(ContactsContract.DisplayPhoto.CONTENT_URI, photoFileId)
            val displayBytes = runCatching {
                contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    afd.createInputStream().use { it.readBytes() }
                }
            }.getOrNull()
            if (displayBytes != null && displayBytes.isNotEmpty()) {
                return displayBytes
            }
        }
        return thumbBytes?.takeIf { it.isNotEmpty() }
    }

    /**
     * Compresses an Android contact photo into the exact inline `data:image/jpeg;base64,...` +
     * `crop` payload expected by iCloud `contactsws` (`<= 229,376` chars data URL, matching
     * Apple's own `icloud.com/contacts` web encoder).
     */
    fun encodePhotoForICloud(rawBytes: ByteArray): ContactPhotoInfo? {
        if (rawBytes.isEmpty()) return null
        val decoded = runCatching { BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) }.getOrNull()
            ?: return null
        var current = decoded
        try {
            val maxEdge = maxOf(current.width, current.height)
            if (maxEdge > MAX_UPLOAD_PHOTO_EDGE_PX) {
                val ratio = MAX_UPLOAD_PHOTO_EDGE_PX.toFloat() / maxEdge.toFloat()
                val nw = (current.width * ratio).toInt().coerceAtLeast(1)
                val nh = (current.height * ratio).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(current, nw, nh, true)
                if (scaled !== current) current.recycle()
                current = scaled
            }

            var quality = 90
            var scale = 1.0f
            var bestDataUrl = ""
            var bestW = current.width
            var bestH = current.height

            for (step in 0 until 24) {
                val targetW = (current.width * scale).toInt().coerceAtLeast(1)
                val targetH = (current.height * scale).toInt().coerceAtLeast(1)
                val work = if (targetW != current.width || targetH != current.height) {
                    Bitmap.createScaledBitmap(current, targetW, targetH, true)
                } else {
                    current
                }
                val flattened = flattenOnWhiteIfNeeded(work)
                val baos = ByteArrayOutputStream()
                flattened.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                if (flattened !== work) flattened.recycle()
                if (work !== current) work.recycle()

                val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                val dataUrl = "data:image/jpeg;base64,$b64"
                bestDataUrl = dataUrl
                bestW = targetW
                bestH = targetH
                if (dataUrl.length <= MAX_ICLOUD_PHOTO_DATA_URL_LEN || scale <= 0.1f) {
                    break
                }
                if (quality > 40) {
                    quality = (quality - 15).coerceAtLeast(40)
                } else {
                    scale *= 0.8f
                }
            }

            if (bestDataUrl.isBlank()) return null
            val side = minOf(bestW, bestH).coerceAtLeast(1)
            val cropX = ((bestW - side) / 2).coerceAtLeast(0)
            val cropY = ((bestH - side) / 2).coerceAtLeast(0)
            return ContactPhotoInfo(
                signature = "",
                url = bestDataUrl,
                cropX = cropX,
                cropY = cropY,
                cropWidth = side,
                cropHeight = side,
            )
        } finally {
            if (!current.isRecycled) current.recycle()
        }
    }

    private fun flattenOnWhiteIfNeeded(src: Bitmap): Bitmap {
        if (!src.hasAlpha()) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        return out
    }

    private fun readRawContactDetail(
        rawContactId: Long,
        sourceId: String,
        etag: String,
        existingPhotoSignature: String,
        previousGroupSig: String,
        localGroupIdToSourceId: Map<Long, String>,
    ): LocalDirtyContact {
        var firstName = ""
        var lastName = ""
        var middleName = ""
        var prefix = ""
        var suffix = ""
        var phoneticFirst = ""
        var phoneticLast = ""
        var displayName = ""
        var nickName = ""
        var company = ""
        var department = ""
        var jobTitle = ""
        var birthday = ""
        var isBirthdayYearless = false
        var notes = ""
        val phones = mutableListOf<ContactLabeledValue>()
        val emails = mutableListOf<ContactLabeledValue>()
        val addresses = mutableListOf<ContactPostalAddress>()
        val dates = mutableListOf<ContactLabeledValue>()
        val urls = mutableListOf<ContactLabeledValue>()
        val relations = mutableListOf<ContactLabeledValue>()
        val ims = mutableListOf<ContactImHandle>()
        val profiles = mutableListOf<ContactSocialProfile>()
        val groupSourceIds = linkedSetOf<String>()
        val localGroupIds = linkedSetOf<Long>()

        val projection = arrayOf(
            ContactsContract.Data.MIMETYPE,
            ContactsContract.Data.DATA1,
            ContactsContract.Data.DATA2,
            ContactsContract.Data.DATA3,
            ContactsContract.Data.DATA4,
            ContactsContract.Data.DATA5,
            ContactsContract.Data.DATA6,
            ContactsContract.Data.DATA7,
            ContactsContract.Data.DATA8,
            ContactsContract.Data.DATA9,
            ContactsContract.Data.DATA10,
            ContactsContract.Data.SYNC1,
            ContactsContract.Data.SYNC2,
            ContactsContract.Data.SYNC3,
        )

        contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            projection,
            "${ContactsContract.Data.RAW_CONTACT_ID} = ?",
            arrayOf(rawContactId.toString()),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val mime = c.getString(0) ?: continue
                val d1 = c.getString(1).orEmpty()
                val d2 = c.getString(2).orEmpty()
                val d3 = c.getString(3).orEmpty()
                val d4 = c.getString(4).orEmpty()
                val d5 = c.getString(5).orEmpty()
                val d6 = c.getString(6).orEmpty()
                val d7 = c.getString(7).orEmpty()
                val d8 = c.getString(8).orEmpty()
                val d9 = c.getString(9).orEmpty()
                val d10 = c.getString(10).orEmpty()
                val sync1 = c.getString(11).orEmpty()
                val sync2 = c.getString(12).orEmpty()
                val sync3 = c.getString(13).orEmpty()

                when (mime) {
                    CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE -> {
                        displayName = d1
                        firstName = d2
                        lastName = d3
                        prefix = d4
                        middleName = d5
                        suffix = d6
                        phoneticFirst = d7
                        phoneticLast = d9
                    }
                    CommonDataKinds.Nickname.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotBlank()) nickName = d1
                    }
                    CommonDataKinds.Organization.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotBlank()) company = d1
                        if (d4.isNotBlank()) jobTitle = d4
                        if (d5.isNotBlank()) department = d5
                    }
                    CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotBlank()) {
                            val typeInt = d2.toIntOrNull() ?: CommonDataKinds.Phone.TYPE_MOBILE
                            phones.add(ContactLabeledValue(ContactMapper.androidPhoneTypeToICloud(typeInt, d3), d1.trim()))
                        }
                    }
                    CommonDataKinds.Email.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotBlank()) {
                            val typeInt = d2.toIntOrNull() ?: CommonDataKinds.Email.TYPE_OTHER
                            emails.add(ContactLabeledValue(ContactMapper.androidEmailTypeToICloud(typeInt, d3), d1.trim()))
                        }
                    }
                    CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE -> {
                        val typeInt = d2.toIntOrNull() ?: CommonDataKinds.StructuredPostal.TYPE_HOME
                        val label = ContactMapper.androidAddressTypeToICloud(typeInt, d3)
                        val addr = ContactPostalAddress(
                            label = label,
                            street = d4.trim().ifEmpty { if (d6.isBlank() && d7.isBlank() && d8.isBlank() && d10.isBlank()) d1.trim() else "" },
                            subLocality = d6.trim(),
                            city = d7.trim(),
                            state = d8.trim(),
                            postalCode = d9.trim(),
                            country = d10.trim(),
                        )
                        if (ContactMapper.formatPostalAddress(addr).isNotEmpty()) {
                            addresses.add(addr)
                        }
                    }
                    CommonDataKinds.Event.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotBlank()) {
                            val typeInt = d2.toIntOrNull() ?: CommonDataKinds.Event.TYPE_OTHER
                            if (typeInt == CommonDataKinds.Event.TYPE_BIRTHDAY) {
                                val (bday, yearless) = ContactMapper.androidBirthdayToICloud(d1)
                                birthday = bday
                                isBirthdayYearless = yearless
                            } else {
                                dates.add(ContactLabeledValue(ContactMapper.androidDateTypeToICloud(typeInt, d3), d1.trim()))
                            }
                        }
                    }
                    CommonDataKinds.Website.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotBlank()) {
                            val typeInt = d2.toIntOrNull() ?: CommonDataKinds.Website.TYPE_HOMEPAGE
                            urls.add(ContactLabeledValue(ContactMapper.androidUrlTypeToICloud(typeInt, d3), d1.trim()))
                        }
                    }
                    CommonDataKinds.Relation.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotBlank()) {
                            val typeInt = d2.toIntOrNull() ?: CommonDataKinds.Relation.TYPE_CUSTOM
                            relations.add(ContactLabeledValue(ContactMapper.androidRelationTypeToICloud(typeInt, d3), d1.trim()))
                        }
                    }
                    CommonDataKinds.Im.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotBlank()) {
                            val proto = d5.toIntOrNull() ?: CommonDataKinds.Im.PROTOCOL_CUSTOM
                            val svc = ContactMapper.androidImProtocolToICloud(proto, d6)
                            if (
                                sync1 == PROFILE_SYNC_MARKER ||
                                (proto == CommonDataKinds.Im.PROTOCOL_CUSTOM && ContactMapper.isKnownSocialProfileService(svc))
                            ) {
                                profiles.add(
                                    ContactMapper.androidImToICloudProfile(
                                        customProtocol = svc,
                                        handle = d1.trim(),
                                        originalLabel = sync2.ifBlank { null },
                                        originalUrl = sync3.ifBlank { null },
                                    )
                                )
                            } else {
                                ims.add(ContactImHandle(label = svc, service = svc, userName = d1.trim()))
                            }
                        }
                    }
                    CommonDataKinds.Note.CONTENT_ITEM_TYPE -> {
                        if (d1.isNotBlank()) notes = d1
                    }
                    CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE -> {
                        val localGrpId = d1.toLongOrNull()
                        if (localGrpId != null) {
                            localGroupIds.add(localGrpId)
                            localGroupIdToSourceId[localGrpId]?.let { groupSourceIds.add(it) }
                        }
                    }
                }
            }
        }

        // If user entered only displayName without structured split, place into firstName.
        if (firstName.isBlank() && lastName.isBlank() && displayName.isNotBlank() && displayName != company) {
            firstName = displayName
        }
        val isCompany = firstName.isBlank() && lastName.isBlank() && middleName.isBlank() && company.isNotBlank()

        return LocalDirtyContact(
            rawContactId = rawContactId,
            contact = ICloudContact(
                contactId = sourceId,
                etag = etag,
                firstName = firstName,
                lastName = lastName,
                middleName = middleName,
                prefix = prefix,
                suffix = suffix,
                phoneticFirstName = phoneticFirst,
                phoneticLastName = phoneticLast,
                nickName = nickName,
                companyName = company,
                department = department,
                jobTitle = jobTitle,
                isCompany = isCompany,
                birthday = birthday,
                isBirthdayYearless = isBirthdayYearless,
                notes = notes,
                phones = phones,
                emailAddresses = emails,
                streetAddresses = addresses,
                dates = dates,
                urls = urls,
                relatedNames = relations,
                ims = ims,
                profiles = profiles,
            ),
            groupSourceIds = groupSourceIds,
            localGroupIds = localGroupIds,
            previousGroupSig = previousGroupSig,
            existingPhotoSignature = existingPhotoSignature,
        )
    }

    fun markRawContactSynced(
        rawContactId: Long,
        contactId: String,
        etag: String,
        groupSig: String,
        accountName: String,
        accountType: String,
        photoSignature: String? = null,
    ) {
        val uri = asSyncAdapterUri(
            ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, rawContactId),
            accountName,
            accountType,
        )
        val values = ContentValues().apply {
            put(ContactsContract.RawContacts.SOURCE_ID, contactId)
            put(ContactsContract.RawContacts.SYNC1, etag)
            if (photoSignature != null) {
                put(ContactsContract.RawContacts.SYNC2, photoSignature)
            }
            put(ContactsContract.RawContacts.SYNC3, ContactMapper.SYNC_SCHEMA_TAG)
            put(ContactsContract.RawContacts.SYNC4, groupSig)
            put(ContactsContract.RawContacts.DIRTY, 0)
        }
        contentResolver.update(uri, values, null, null)
    }

    fun purgeDeletedRawContact(rawContactId: Long, accountName: String, accountType: String) {
        val uri = asSyncAdapterUri(
            ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, rawContactId),
            accountName,
            accountType,
        )
        contentResolver.delete(uri, null, null)
    }

    fun queryLocalGroupsPublic(accountName: String, accountType: String): List<LocalGroupRow> =
        queryLocalGroups(accountName, accountType)

    fun queryDirtyGroups(accountName: String, accountType: String): List<LocalDirtyGroup> {
        return queryLocalGroups(accountName, accountType)
            .filter { it.dirty || it.deleted }
            .map {
                LocalDirtyGroup(
                    localGroupId = it.localGroupId,
                    groupId = it.sourceId,
                    etag = it.etag,
                    name = it.title,
                    deleted = it.deleted,
                )
            }
    }

    fun queryGroupMemberSourceIds(localGroupId: Long, accountName: String, accountType: String): List<String> {
        val rawIdToSourceId = queryLocalRawContacts(accountName, accountType)
            .filter { !it.deleted && it.sourceId.isNotBlank() }
            .associate { it.rawContactId to it.sourceId }
        val members = linkedSetOf<String>()
        contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.RAW_CONTACT_ID),
            "${ContactsContract.Data.MIMETYPE} = ? AND ${CommonDataKinds.GroupMembership.GROUP_ROW_ID} = ?",
            arrayOf(CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE, localGroupId.toString()),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                rawIdToSourceId[c.getLong(0)]?.let { members.add(it) }
            }
        }
        return members.toList()
    }

    fun markGroupSynced(
        localGroupId: Long,
        groupId: String,
        etag: String,
        accountName: String,
        accountType: String,
    ) {
        val uri = asSyncAdapterUri(
            ContentUris.withAppendedId(ContactsContract.Groups.CONTENT_URI, localGroupId),
            accountName,
            accountType,
        )
        val values = ContentValues().apply {
            put(ContactsContract.Groups.SOURCE_ID, groupId)
            put(ContactsContract.Groups.SYNC1, etag)
            put(ContactsContract.Groups.DIRTY, 0)
        }
        contentResolver.update(uri, values, null, null)
    }

    fun purgeDeletedGroup(localGroupId: Long, accountName: String, accountType: String) {
        val uri = asSyncAdapterUri(
            ContentUris.withAppendedId(ContactsContract.Groups.CONTENT_URI, localGroupId),
            accountName,
            accountType,
        )
        contentResolver.delete(uri, null, null)
    }

    // -------------------------------------------------------------------------
    // Downlink Reconciliation (Groups + Contacts + Photo Sync Tasks)
    // -------------------------------------------------------------------------

    fun syncDownlink(
        accountName: String,
        accountType: String,
        remoteContacts: List<ICloudContact>,
        remoteGroups: List<ICloudContactGroup>,
        syncPhotos: Boolean,
        protectedContactIds: Set<String> = emptySet(),
    ): DownlinkSyncStats {
        ensureAccountVisible(accountName, accountType)

        // 1. Reconcile Groups
        val groupSourceToLocalId = reconcileGroupsDownlink(accountName, accountType, remoteGroups)

        // Build contactId -> sorted list of local group row IDs
        val contactToLocalGroups = HashMap<String, MutableList<Long>>()
        for (grp in remoteGroups) {
            val localId = groupSourceToLocalId[grp.groupId] ?: continue
            for (cid in grp.contactIds) {
                contactToLocalGroups.getOrPut(cid) { mutableListOf() }.add(localId)
            }
        }

        // 2. Reconcile RawContacts & Data
        val localRows = queryLocalRawContacts(accountName, accountType)
        val localBySourceId = localRows.filter { it.sourceId.isNotBlank() }.associateBy { it.sourceId }
        val remoteIds = HashSet<String>(remoteContacts.size)

        var inserted = 0
        var updated = 0
        var deleted = 0
        val photoTasks = mutableListOf<PhotoSyncTask>()
        val pendingInsertedContacts = mutableListOf<ICloudContact>()

        val ops = ArrayList<ContentProviderOperation>()
        fun flushBatch() {
            if (ops.isEmpty()) return
            contentResolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(ops))
            ops.clear()
        }

        val rawUri = asSyncAdapterUri(ContactsContract.RawContacts.CONTENT_URI, accountName, accountType)
        val dataUri = asSyncAdapterUri(ContactsContract.Data.CONTENT_URI, accountName, accountType)

        for (contact in remoteContacts) {
            remoteIds.add(contact.contactId)
            val localGroupIds = contactToLocalGroups[contact.contactId]?.distinct()?.sorted().orEmpty()
            val groupSig = localGroupIds.joinToString(",")
            val existing = localBySourceId[contact.contactId]

            if (existing == null) {
                if (ops.size >= MAX_OPS_PER_BATCH) flushBatch()
                val rawBackRef = ops.size
                ops.add(
                    ContentProviderOperation.newInsert(rawUri)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, accountName)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, accountType)
                        .withValue(ContactsContract.RawContacts.SOURCE_ID, contact.contactId)
                        .withValue(ContactsContract.RawContacts.SYNC1, contact.etag)
                        .withValue(ContactsContract.RawContacts.SYNC2, "")
                        .withValue(ContactsContract.RawContacts.SYNC3, ContactMapper.SYNC_SCHEMA_TAG)
                        .withValue(ContactsContract.RawContacts.SYNC4, groupSig)
                        .withValue(ContactsContract.RawContacts.DIRTY, 0)
                        .build()
                )
                appendContactDataOps(ops, dataUri, rawContactId = null, rawBackRef = rawBackRef, contact = contact, localGroupIds = localGroupIds)
                inserted++
                if (syncPhotos && contact.photo != null && contact.photo.url.isNotBlank()) {
                    pendingInsertedContacts.add(contact)
                }
            } else {
                if (existing.dirty || existing.deleted) {
                    // Preserve unsynced local edit/delete for next uplink pass.
                    continue
                }
                val needsFieldUpdate = existing.etag != contact.etag ||
                    existing.schemaTag != ContactMapper.SYNC_SCHEMA_TAG ||
                    existing.groupSig != groupSig
                if (needsFieldUpdate) {
                    if (ops.size >= MAX_OPS_PER_BATCH) flushBatch()
                    val singleRawUri = asSyncAdapterUri(
                        ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, existing.rawContactId),
                        accountName,
                        accountType,
                    )
                    ops.add(
                        ContentProviderOperation.newUpdate(singleRawUri)
                            .withValue(ContactsContract.RawContacts.SYNC1, contact.etag)
                            .withValue(ContactsContract.RawContacts.SYNC3, ContactMapper.SYNC_SCHEMA_TAG)
                            .withValue(ContactsContract.RawContacts.SYNC4, groupSig)
                            .withValue(ContactsContract.RawContacts.DIRTY, 0)
                            .build()
                    )
                    // Replace all non-photo Data rows cleanly without disturbing cached Photo row.
                    ops.add(
                        ContentProviderOperation.newDelete(dataUri)
                            .withSelection(
                                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} != ?",
                                arrayOf(existing.rawContactId.toString(), CommonDataKinds.Photo.CONTENT_ITEM_TYPE),
                            )
                            .build()
                    )
                    appendContactDataOps(ops, dataUri, rawContactId = existing.rawContactId, rawBackRef = null, contact = contact, localGroupIds = localGroupIds)
                    updated++
                }

                // Photo reconciliation
                val remotePhoto = contact.photo
                if (remotePhoto == null || remotePhoto.url.isBlank()) {
                    if (existing.photoSignature.isNotBlank()) {
                        if (ops.size >= MAX_OPS_PER_BATCH) flushBatch()
                        ops.add(
                            ContentProviderOperation.newDelete(dataUri)
                                .withSelection(
                                    "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                                    arrayOf(existing.rawContactId.toString(), CommonDataKinds.Photo.CONTENT_ITEM_TYPE),
                                )
                                .build()
                        )
                        val singleRawUri = asSyncAdapterUri(
                            ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, existing.rawContactId),
                            accountName,
                            accountType,
                        )
                        ops.add(
                            ContentProviderOperation.newUpdate(singleRawUri)
                                .withValue(ContactsContract.RawContacts.SYNC2, "")
                                .build()
                        )
                    }
                } else if (syncPhotos) {
                    val targetSig = remotePhoto.signature.ifBlank { remotePhoto.url.hashCode().toString() }
                    if (existing.photoSignature != targetSig) {
                        photoTasks.add(
                            PhotoSyncTask(
                                rawContactId = existing.rawContactId,
                                contactId = contact.contactId,
                                photoUrl = remotePhoto.url,
                                photoSignature = targetSig,
                            )
                        )
                    }
                }
            }
        }

        // Delete locally-present synced contacts that were removed from iCloud
        for (local in localRows) {
            if (local.dirty || local.deleted || local.sourceId.isBlank()) continue
            if (local.sourceId in protectedContactIds) continue
            if (local.sourceId !in remoteIds) {
                if (ops.size >= MAX_OPS_PER_BATCH) flushBatch()
                val singleRawUri = asSyncAdapterUri(
                    ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, local.rawContactId),
                    accountName,
                    accountType,
                )
                ops.add(ContentProviderOperation.newDelete(singleRawUri).build())
                deleted++
            }
        }

        flushBatch()

        // Resolve newly inserted rawContactIds so we can schedule their photo downloads
        if (pendingInsertedContacts.isNotEmpty()) {
            val refreshed = queryLocalRawContacts(accountName, accountType)
                .filter { !it.deleted && it.sourceId.isNotBlank() }
                .associateBy { it.sourceId }
            for (c in pendingInsertedContacts) {
                val row = refreshed[c.contactId] ?: continue
                val p = c.photo ?: continue
                val sig = p.signature.ifBlank { p.url.hashCode().toString() }
                photoTasks.add(
                    PhotoSyncTask(
                        rawContactId = row.rawContactId,
                        contactId = c.contactId,
                        photoUrl = p.url,
                        photoSignature = sig,
                    )
                )
            }
        }

        return DownlinkSyncStats(
            inserted = inserted,
            updated = updated,
            deleted = deleted,
            groupsCount = remoteGroups.size,
            totalRemoteContacts = remoteContacts.size,
            photoTasks = photoTasks,
        )
    }

    /**
     * Writes a downloaded contact photo into [ContactsContract.RawContacts.DisplayPhoto] (high-res,
     * which Android automatically thumbnails into `CommonDataKinds.Photo`), falling back to a scaled
     * thumbnail write if `DisplayPhoto` fails on a custom ROM.
     */
    fun writeContactPhoto(
        rawContactId: Long,
        jpegBytes: ByteArray,
        photoSignature: String,
        accountName: String,
        accountType: String,
    ): Boolean {
        if (jpegBytes.isEmpty()) return false
        val rawUri = ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, rawContactId)
        val displayPhotoUri = asSyncAdapterUri(
            Uri.withAppendedPath(rawUri, ContactsContract.RawContacts.DisplayPhoto.CONTENT_DIRECTORY),
            accountName,
            accountType,
        )

        var wrote = runCatching {
            contentResolver.openAssetFileDescriptor(displayPhotoUri, "rw")?.use { afd ->
                afd.createOutputStream().use { os ->
                    os.write(jpegBytes)
                    os.flush()
                }
                true
            } ?: false
        }.onFailure {
            Log.w(TAG, "DisplayPhoto write failed for rawId=$rawContactId, falling back: ${it.message}")
        }.getOrDefault(false)

        if (!wrote) {
            wrote = runCatching {
                val thumbBytes = downscaleThumbnail(jpegBytes)
                val dataUri = asSyncAdapterUri(ContactsContract.Data.CONTENT_URI, accountName, accountType)
                contentResolver.delete(
                    dataUri,
                    "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                    arrayOf(rawContactId.toString(), CommonDataKinds.Photo.CONTENT_ITEM_TYPE),
                )
                val values = ContentValues().apply {
                    put(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                    put(ContactsContract.Data.MIMETYPE, CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                    put(CommonDataKinds.Photo.PHOTO, thumbBytes)
                }
                contentResolver.insert(dataUri, values) != null
            }.onFailure {
                Log.w(TAG, "Thumbnail photo fallback failed for rawId=$rawContactId: ${it.message}")
            }.getOrDefault(false)
        }

        if (wrote) {
            val singleRawUri = asSyncAdapterUri(rawUri, accountName, accountType)
            val cv = ContentValues().apply {
                put(ContactsContract.RawContacts.SYNC2, photoSignature)
                // ContactsProvider2 flips DIRTY=1 when writing DisplayPhoto streams even with
                // CALLER_IS_SYNCADAPTER=true; explicitly clear DIRTY so downloaded avatars do not
                // trigger spurious uplinks.
                put(ContactsContract.RawContacts.DIRTY, 0)
            }
            contentResolver.update(singleRawUri, cv, null, null)
        }
        return wrote
    }

    private fun downscaleThumbnail(jpegBytes: ByteArray): ByteArray {
        val bmp = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size) ?: return jpegBytes
        val maxDim = 256
        val scaled = if (bmp.width > maxDim || bmp.height > maxDim) {
            val ratio = minOf(maxDim.toFloat() / bmp.width, maxDim.toFloat() / bmp.height)
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * ratio).toInt().coerceAtLeast(1),
                (bmp.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            bmp
        }
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
        return baos.toByteArray()
    }

    private fun reconcileGroupsDownlink(
        accountName: String,
        accountType: String,
        remoteGroups: List<ICloudContactGroup>,
    ): Map<String, Long> {
        val localGroups = queryLocalGroups(accountName, accountType)
        val bySource = localGroups.filter { it.sourceId.isNotBlank() }.associateBy { it.sourceId }
        val grpUri = asSyncAdapterUri(ContactsContract.Groups.CONTENT_URI, accountName, accountType)
        val remoteIds = HashSet<String>(remoteGroups.size)

        for (grp in remoteGroups) {
            remoteIds.add(grp.groupId)
            val existing = bySource[grp.groupId]
            if (existing == null) {
                val cv = ContentValues().apply {
                    put(ContactsContract.Groups.ACCOUNT_NAME, accountName)
                    put(ContactsContract.Groups.ACCOUNT_TYPE, accountType)
                    put(ContactsContract.Groups.SOURCE_ID, grp.groupId)
                    put(ContactsContract.Groups.SYNC1, grp.etag)
                    put(ContactsContract.Groups.TITLE, grp.name)
                    put(ContactsContract.Groups.GROUP_VISIBLE, 1)
                    put(ContactsContract.Groups.SHOULD_SYNC, 1)
                    put(ContactsContract.Groups.DIRTY, 0)
                }
                contentResolver.insert(grpUri, cv)
            } else if (!existing.dirty && !existing.deleted && (existing.etag != grp.etag || existing.title != grp.name)) {
                val singleUri = asSyncAdapterUri(
                    ContentUris.withAppendedId(ContactsContract.Groups.CONTENT_URI, existing.localGroupId),
                    accountName,
                    accountType,
                )
                val cv = ContentValues().apply {
                    put(ContactsContract.Groups.SYNC1, grp.etag)
                    put(ContactsContract.Groups.TITLE, grp.name)
                    put(ContactsContract.Groups.GROUP_VISIBLE, 1)
                    put(ContactsContract.Groups.DIRTY, 0)
                }
                contentResolver.update(singleUri, cv, null, null)
            }
        }

        for (local in localGroups) {
            if (local.dirty || local.deleted || local.sourceId.isBlank()) continue
            if (local.sourceId !in remoteIds) {
                val singleUri = asSyncAdapterUri(
                    ContentUris.withAppendedId(ContactsContract.Groups.CONTENT_URI, local.localGroupId),
                    accountName,
                    accountType,
                )
                contentResolver.delete(singleUri, null, null)
            }
        }

        return queryLocalGroups(accountName, accountType)
            .filter { !it.deleted && it.sourceId.isNotBlank() }
            .associate { it.sourceId to it.localGroupId }
    }

    private fun appendContactDataOps(
        ops: MutableList<ContentProviderOperation>,
        dataUri: Uri,
        rawContactId: Long?,
        rawBackRef: Int?,
        contact: ICloudContact,
        localGroupIds: List<Long>,
    ) {
        fun newDataOp(mimeType: String): ContentProviderOperation.Builder {
            val b = ContentProviderOperation.newInsert(dataUri)
                .withValue(ContactsContract.Data.MIMETYPE, mimeType)
            if (rawBackRef != null) {
                b.withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawBackRef)
            } else {
                b.withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId!!)
            }
            return b
        }

        // 1. StructuredName
        val displayName = ContactMapper.buildDisplayName(contact)
        val hasNameFields = displayName.isNotBlank() ||
            contact.firstName.isNotBlank() ||
            contact.lastName.isNotBlank() ||
            contact.phoneticFirstName.isNotBlank() ||
            contact.phoneticLastName.isNotBlank()
        if (hasNameFields) {
            val b = newDataOp(CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.StructuredName.DISPLAY_NAME, displayName)
            if (contact.firstName.isNotBlank()) b.withValue(CommonDataKinds.StructuredName.GIVEN_NAME, contact.firstName)
            if (contact.lastName.isNotBlank()) b.withValue(CommonDataKinds.StructuredName.FAMILY_NAME, contact.lastName)
            if (contact.middleName.isNotBlank()) b.withValue(CommonDataKinds.StructuredName.MIDDLE_NAME, contact.middleName)
            if (contact.prefix.isNotBlank()) b.withValue(CommonDataKinds.StructuredName.PREFIX, contact.prefix)
            if (contact.suffix.isNotBlank()) b.withValue(CommonDataKinds.StructuredName.SUFFIX, contact.suffix)
            if (contact.phoneticFirstName.isNotBlank()) b.withValue(CommonDataKinds.StructuredName.PHONETIC_GIVEN_NAME, contact.phoneticFirstName)
            if (contact.phoneticLastName.isNotBlank()) b.withValue(CommonDataKinds.StructuredName.PHONETIC_FAMILY_NAME, contact.phoneticLastName)
            ops.add(b.build())
        }

        // 2. Nickname
        if (contact.nickName.isNotBlank()) {
            ops.add(
                newDataOp(CommonDataKinds.Nickname.CONTENT_ITEM_TYPE)
                    .withValue(CommonDataKinds.Nickname.NAME, contact.nickName)
                    .withValue(CommonDataKinds.Nickname.TYPE, CommonDataKinds.Nickname.TYPE_DEFAULT)
                    .build()
            )
        }

        // 3. Organization
        if (contact.companyName.isNotBlank() || contact.jobTitle.isNotBlank() || contact.department.isNotBlank()) {
            val b = newDataOp(CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Organization.TYPE, CommonDataKinds.Organization.TYPE_WORK)
            if (contact.companyName.isNotBlank()) b.withValue(CommonDataKinds.Organization.COMPANY, contact.companyName)
            if (contact.jobTitle.isNotBlank()) b.withValue(CommonDataKinds.Organization.TITLE, contact.jobTitle)
            if (contact.department.isNotBlank()) b.withValue(CommonDataKinds.Organization.DEPARTMENT, contact.department)
            ops.add(b.build())
        }

        // 4. Phones
        for (phone in contact.phones) {
            val (type, label) = ContactMapper.iCloudPhoneLabelToAndroid(phone.label)
            val b = newDataOp(CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Phone.NUMBER, phone.value)
                .withValue(CommonDataKinds.Phone.TYPE, type)
            if (label != null) b.withValue(CommonDataKinds.Phone.LABEL, label)
            ops.add(b.build())
        }

        // 5. Emails
        for (email in contact.emailAddresses) {
            val (type, label) = ContactMapper.iCloudEmailLabelToAndroid(email.label)
            val b = newDataOp(CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Email.ADDRESS, email.value)
                .withValue(CommonDataKinds.Email.TYPE, type)
            if (label != null) b.withValue(CommonDataKinds.Email.LABEL, label)
            ops.add(b.build())
        }

        // 6. Postal Addresses
        for (addr in contact.streetAddresses) {
            val (type, label) = ContactMapper.iCloudAddressLabelToAndroid(addr.label)
            val b = newDataOp(CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.StructuredPostal.TYPE, type)
                .withValue(CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS, ContactMapper.formatPostalAddress(addr))
            if (label != null) b.withValue(CommonDataKinds.StructuredPostal.LABEL, label)
            if (addr.street.isNotBlank()) b.withValue(CommonDataKinds.StructuredPostal.STREET, addr.street)
            if (addr.subLocality.isNotBlank()) b.withValue(CommonDataKinds.StructuredPostal.NEIGHBORHOOD, addr.subLocality)
            if (addr.city.isNotBlank()) b.withValue(CommonDataKinds.StructuredPostal.CITY, addr.city)
            if (addr.state.isNotBlank()) b.withValue(CommonDataKinds.StructuredPostal.REGION, addr.state)
            if (addr.postalCode.isNotBlank()) b.withValue(CommonDataKinds.StructuredPostal.POSTCODE, addr.postalCode)
            if (addr.country.isNotBlank()) b.withValue(CommonDataKinds.StructuredPostal.COUNTRY, addr.country)
            ops.add(b.build())
        }

        // 7. Birthday & Custom Dates
        if (contact.birthday.isNotBlank()) {
            val androidBday = ContactMapper.iCloudBirthdayToAndroid(contact.birthday, contact.isBirthdayYearless)
            if (androidBday.isNotBlank()) {
                ops.add(
                    newDataOp(CommonDataKinds.Event.CONTENT_ITEM_TYPE)
                        .withValue(CommonDataKinds.Event.START_DATE, androidBday)
                        .withValue(CommonDataKinds.Event.TYPE, CommonDataKinds.Event.TYPE_BIRTHDAY)
                        .build()
                )
            }
        }
        for (d in contact.dates) {
            val (type, label) = ContactMapper.iCloudDateLabelToAndroid(d.label)
            val b = newDataOp(CommonDataKinds.Event.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Event.START_DATE, d.value)
                .withValue(CommonDataKinds.Event.TYPE, type)
            if (label != null) b.withValue(CommonDataKinds.Event.LABEL, label)
            ops.add(b.build())
        }

        // 8. Websites
        for (u in contact.urls) {
            val (type, label) = ContactMapper.iCloudUrlLabelToAndroid(u.label)
            val b = newDataOp(CommonDataKinds.Website.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Website.URL, u.value)
                .withValue(CommonDataKinds.Website.TYPE, type)
            if (label != null) b.withValue(CommonDataKinds.Website.LABEL, label)
            ops.add(b.build())
        }

        // 9. Related Names
        for (r in contact.relatedNames) {
            val (type, label) = ContactMapper.iCloudRelationLabelToAndroid(r.label)
            val b = newDataOp(CommonDataKinds.Relation.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Relation.NAME, r.value)
                .withValue(CommonDataKinds.Relation.TYPE, type)
            if (label != null) b.withValue(CommonDataKinds.Relation.LABEL, label)
            ops.add(b.build())
        }

        // 10. IMs
        for (im in contact.ims) {
            val (proto, customProto) = ContactMapper.iCloudImServiceToAndroid(im.service, im.label)
            val b = newDataOp(CommonDataKinds.Im.CONTENT_ITEM_TYPE)
                .withValue(CommonDataKinds.Im.DATA, im.userName)
                .withValue(CommonDataKinds.Im.TYPE, CommonDataKinds.Im.TYPE_OTHER)
                .withValue(CommonDataKinds.Im.PROTOCOL, proto)
            if (customProto != null) b.withValue(CommonDataKinds.Im.CUSTOM_PROTOCOL, customProto)
            ops.add(b.build())
        }

        // 10b. Social Profiles (iCloud `profiles[]` excluding `x-apple:` internal handles) -> Android IM
        // Tagged via Data.SYNC1/SYNC2/SYNC3 so edits on Android round-trip cleanly back into `profiles[]`
        // without duplicating into `IMs[]`.
        for (profile in contact.profiles) {
            val (platformLabel, displayHandle) = ContactMapper.iCloudProfileToAndroidIm(profile)
            if (displayHandle.isBlank()) continue
            ops.add(
                newDataOp(CommonDataKinds.Im.CONTENT_ITEM_TYPE)
                    .withValue(CommonDataKinds.Im.DATA, displayHandle)
                    .withValue(CommonDataKinds.Im.TYPE, CommonDataKinds.Im.TYPE_OTHER)
                    .withValue(CommonDataKinds.Im.PROTOCOL, CommonDataKinds.Im.PROTOCOL_CUSTOM)
                    .withValue(CommonDataKinds.Im.CUSTOM_PROTOCOL, platformLabel)
                    .withValue(ContactsContract.Data.SYNC1, PROFILE_SYNC_MARKER)
                    .withValue(ContactsContract.Data.SYNC2, profile.label)
                    .withValue(ContactsContract.Data.SYNC3, profile.url)
                    .build()
            )
        }

        // 11. Note
        if (contact.notes.isNotBlank()) {
            ops.add(
                newDataOp(CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                    .withValue(CommonDataKinds.Note.NOTE, contact.notes)
                    .build()
            )
        }

        // 12. Group Memberships
        for (localGrpId in localGroupIds) {
            ops.add(
                newDataOp(CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE)
                    .withValue(CommonDataKinds.GroupMembership.GROUP_ROW_ID, localGrpId)
                    .build()
            )
        }
    }

    private fun queryLocalRawContacts(accountName: String, accountType: String): List<LocalRawContactRow> {
        val out = mutableListOf<LocalRawContactRow>()
        contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(
                ContactsContract.RawContacts._ID,
                ContactsContract.RawContacts.SOURCE_ID,
                ContactsContract.RawContacts.SYNC1,
                ContactsContract.RawContacts.SYNC2,
                ContactsContract.RawContacts.SYNC3,
                ContactsContract.RawContacts.SYNC4,
                ContactsContract.RawContacts.DIRTY,
                ContactsContract.RawContacts.DELETED,
            ),
            "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ?",
            arrayOf(accountName, accountType),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                out.add(
                    LocalRawContactRow(
                        rawContactId = c.getLong(0),
                        sourceId = c.getString(1).orEmpty(),
                        etag = c.getString(2).orEmpty(),
                        photoSignature = c.getString(3).orEmpty(),
                        schemaTag = c.getString(4).orEmpty(),
                        groupSig = c.getString(5).orEmpty(),
                        dirty = c.getInt(6) != 0,
                        deleted = c.getInt(7) != 0,
                    )
                )
            }
        }
        return out
    }

    private fun queryLocalGroups(accountName: String, accountType: String): List<LocalGroupRow> {
        val out = mutableListOf<LocalGroupRow>()
        contentResolver.query(
            ContactsContract.Groups.CONTENT_URI,
            arrayOf(
                ContactsContract.Groups._ID,
                ContactsContract.Groups.SOURCE_ID,
                ContactsContract.Groups.SYNC1,
                ContactsContract.Groups.TITLE,
                ContactsContract.Groups.DIRTY,
                ContactsContract.Groups.DELETED,
            ),
            "${ContactsContract.Groups.ACCOUNT_NAME} = ? AND ${ContactsContract.Groups.ACCOUNT_TYPE} = ?",
            arrayOf(accountName, accountType),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                out.add(
                    LocalGroupRow(
                        localGroupId = c.getLong(0),
                        sourceId = c.getString(1).orEmpty(),
                        etag = c.getString(2).orEmpty(),
                        title = c.getString(3).orEmpty(),
                        dirty = c.getInt(4) != 0,
                        deleted = c.getInt(5) != 0,
                    )
                )
            }
        }
        return out
    }

    companion object {
        private const val TAG = "ContactsProviderWriter"
        private const val MAX_OPS_PER_BATCH = 180
        private const val PROFILE_SYNC_MARKER = "icloud_profile"
        private const val MAX_UPLOAD_PHOTO_EDGE_PX = 1024
        private const val MAX_ICLOUD_PHOTO_DATA_URL_LEN = 229_376

        fun asSyncAdapterUri(uri: Uri, accountName: String, accountType: String): Uri =
            uri.buildUpon()
                .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(ContactsContract.RawContacts.ACCOUNT_NAME, accountName)
                .appendQueryParameter(ContactsContract.RawContacts.ACCOUNT_TYPE, accountType)
                .build()
    }
}
