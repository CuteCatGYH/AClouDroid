package app.acloudroid.qwq.feature.notes.data

import org.json.JSONArray
import org.json.JSONObject

data class NotesZoneDescriptor(
    val zoneName: String,
    val ownerRecordName: String = "",
    val syncToken: String = "",
)

data class NoteUserSpecificPatch(
    val recordName: String,
    val recordType: String,
    val changeTag: String,
    val targetNoteId: String,
    val folderId: String,
    val isPinned: Boolean,
    val isSystemPaper: Boolean,
    val deletedFlag: Boolean,
    val lastViewedModTime: Long,
    val hostAppId: String,
)

data class NoteDeletedRecordRef(
    val recordName: String,
    val recordType: String,
)

data class NoteSharePatch(
    val recordName: String,
    val changeTag: String,
    val scope: String,
    val zoneName: String,
    val ownerRecordName: String,
    val rootRecordName: String,
    val rootRecordType: String,
    val title: String,
    val sharePermission: String,
    val publicPermission: String,
    val ownerDisplayName: String,
    val ownerUserRecordName: String,
    val participantCount: Int,
    val participantsSummary: String,
    val shareUrl: String = "",
)

data class NotesChangesBatch(
    val success: Boolean,
    val errorCode: String = "",
    val httpStatus: Int = 0,
    val errorMessage: String = "",
    val scope: String = "private",
    val zoneName: String = "Notes",
    val syncToken: String = "",
    val moreComing: Boolean = false,
    val rawCount: Int = 0,
    val folders: List<NoteFolderEntity> = emptyList(),
    val folderUserSpecifics: List<NoteFolderEntity> = emptyList(),
    val notes: List<NoteEntity> = emptyList(),
    val userSpecifics: List<NoteUserSpecificPatch> = emptyList(),
    val attachments: List<NoteAttachmentEntity> = emptyList(),
    val media: List<NoteMediaEntity> = emptyList(),
    val inlineAttachments: List<NoteInlineAttachmentEntity> = emptyList(),
    val shares: List<NoteSharePatch> = emptyList(),
    val deleted: List<NoteDeletedRecordRef> = emptyList(),
)

object NotesJsonParser {

    fun parseZonesList(jsonStr: String): Result<Pair<Boolean, List<NotesZoneDescriptor>>> {
        return runCatching {
            val root = JSONObject(jsonStr)
            if (!root.optBoolean("success", false)) {
                val code = root.optString("errorCode", "")
                val msg = root.optString("errorMessage", "zones/list failed")
                throw NotesApiException(code, root.optInt("httpStatus", 0), msg)
            }
            val ready = root.optBoolean("ready", false)
            val arr = root.optJSONArray("zones") ?: JSONArray()
            val list = ArrayList<NotesZoneDescriptor>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val zoneName = item.optString("zoneName", "")
                if (zoneName.isNotBlank()) {
                    list.add(
                        NotesZoneDescriptor(
                            zoneName = zoneName,
                            ownerRecordName = item.optString("ownerRecordName", ""),
                            syncToken = item.optString("syncToken", ""),
                        )
                    )
                }
            }
            ready to list
        }
    }

    fun parseFolderObject(
        obj: JSONObject,
        defaultScope: String = "private",
        defaultZone: String = "Notes",
    ): NoteFolderEntity? {
        val recordType = obj.optString("recordType", "Folder")
        val targetFolderId = obj.optString("targetFolderId", "")
        val recordName = if (recordType == "Folder_UserSpecific" && targetFolderId.isNotBlank()) {
            targetFolderId
        } else {
            obj.optString("recordName", "")
        }
        if (recordName.isBlank()) return null
        return NoteFolderEntity(
            recordName = recordName,
            title = obj.optString("title", ""),
            folderRole = obj.optString("folderRole", ""),
            parentFolderId = obj.optString("parentFolderId", ""),
            scope = obj.optString("scope", defaultScope),
            zoneName = obj.optString("zoneName", defaultZone),
            ownerRecordName = obj.optString("ownerRecordName", ""),
            ownerUserRecordName = obj.optString("ownerUserRecordName", ""),
            sortOrder = obj.optLong("sortOrder", 0L),
            deletedFlag = obj.optBoolean("deletedFlag", false),
            modTime = obj.optLong("modTime", 0L),
            changeTag = obj.optString("changeTag", ""),
            hasFolderRecord = recordType == "Folder",
            shareRecordName = obj.optString("shareRecordName", ""),
        )
    }

    fun parseNoteObject(
        obj: JSONObject,
        defaultScope: String = "private",
        defaultZone: String = "Notes",
        fetchedAtMs: Long = System.currentTimeMillis(),
    ): NoteEntity? {
        val recordName = obj.optString("recordName", "")
        if (recordName.isBlank()) return null
        val docObj = obj.optJSONObject("document")
        val thumbUrl = obj.optString("firstAttachmentThumbUrl", "")
        return NoteEntity(
            recordName = recordName,
            scope = obj.optString("scope", defaultScope),
            zoneName = obj.optString("zoneName", defaultZone),
            ownerRecordName = obj.optString("ownerRecordName", ""),
            ownerUserRecordName = obj.optString("ownerUserRecordName", ""),
            title = obj.optString("title", ""),
            snippet = obj.optString("snippet", ""),
            plainText = obj.optString("plainText", ""),
            documentJson = docObj?.toString() ?: "",
            textDataRawBase64 = obj.optString("textDataRawBase64", ""),
            folderId = obj.optString("folderId", ""),
            isLocked = obj.optBoolean("isLocked", false),
            lockedNotesMode = obj.optInt("lockedNotesMode", 0),
            cryptoSaltB64 = obj.optString("cryptoSaltB64", ""),
            cryptoIvB64 = obj.optString("cryptoIvB64", ""),
            cryptoTagB64 = obj.optString("cryptoTagB64", ""),
            cryptoWrappedKeyB64 = obj.optString("cryptoWrappedKeyB64", ""),
            cryptoIterations = obj.optLong("cryptoIterations", 0L),
            lockedTextDataB64 = obj.optString("lockedTextDataB64", ""),
            isTrashed = obj.optBoolean("isTrashed", false),
            deletedFlag = obj.optBoolean("deletedFlag", false),
            creationTime = obj.optLong("creationTime", 0L),
            modTime = obj.optLong("modTime", 0L),
            foldersModTime = obj.optLong("foldersModTime", 0L),
            minSupportedNotesVersion = obj.optLong("minSupportedNotesVersion", 0L),
            firstAttachmentThumbUrl = thumbUrl,
            firstAttachmentThumbSize = obj.optLong("firstAttachmentThumbSize", 0L),
            firstAttachmentThumbOrient = obj.optInt("firstAttachmentThumbOrient", 0),
            firstAttachmentUti = obj.optString("firstAttachmentUti", ""),
            thumbUpdatedAt = if (thumbUrl.isNotBlank()) fetchedAtMs else 0L,
            changeTag = obj.optString("changeTag", ""),
            hasNoteBody = true,
            localDirty = false,
            shareRecordName = obj.optString("shareRecordName", ""),
        )
    }

    fun parseUserSpecificObject(obj: JSONObject): NoteUserSpecificPatch? {
        val targetId = obj.optString("targetNoteId", "")
        if (targetId.isBlank()) return null
        return NoteUserSpecificPatch(
            recordName = obj.optString("recordName", ""),
            recordType = obj.optString("recordType", ""),
            changeTag = obj.optString("changeTag", ""),
            targetNoteId = targetId,
            folderId = obj.optString("folderId", ""),
            isPinned = obj.optBoolean("isPinned", false),
            isSystemPaper = obj.optBoolean("isSystemPaper", false),
            deletedFlag = obj.optBoolean("deletedFlag", false),
            lastViewedModTime = obj.optLong("lastViewedModTime", 0L),
            hostAppId = obj.optString("hostAppId", ""),
        )
    }

    fun parseAttachmentObject(
        obj: JSONObject,
        defaultScope: String = "private",
        defaultZone: String = "Notes",
        fetchedAtMs: Long = System.currentTimeMillis(),
    ): NoteAttachmentEntity? {
        val recordName = obj.optString("recordName", "")
        if (recordName.isBlank()) return null
        val previewArr = obj.optJSONArray("previewImages")
        val tableArr = obj.optJSONArray("tablePreviewLines")
        val tableObj = obj.optJSONObject("table")
        val fallbackUrl = obj.optString("fallbackImageUrl", "")
        return NoteAttachmentEntity(
            recordName = recordName,
            scope = obj.optString("scope", defaultScope),
            zoneName = obj.optString("zoneName", defaultZone),
            ownerRecordName = obj.optString("ownerRecordName", ""),
            noteId = obj.optString("noteId", ""),
            parentAttachmentId = obj.optString("parentAttachmentId", ""),
            mediaId = obj.optString("mediaId", ""),
            uti = obj.optString("uti", ""),
            title = obj.optString("title", ""),
            summary = obj.optString("summary", ""),
            ocrSummary = obj.optString("ocrSummary", ""),
            imageClassificationText = obj.optString("imageClassificationText", ""),
            handwritingSummary = obj.optString("handwritingSummary", ""),
            fallbackTitle = obj.optString("fallbackTitle", ""),
            fallbackSubtitle = obj.optString("fallbackSubtitle", ""),
            fallbackImageUrl = fallbackUrl,
            previewImagesJson = previewArr?.toString() ?: "",
            tablePreviewLinesJson = tableArr?.toString() ?: "",
            mergeableDataRawBase64 = obj.optString("mergeableDataRawBase64", ""),
            tableJson = tableObj?.toString() ?: "",
            width = obj.optDouble("width", 0.0).takeUnless { it.isNaN() } ?: 0.0,
            height = obj.optDouble("height", 0.0).takeUnless { it.isNaN() } ?: 0.0,
            orientation = obj.optInt("orientation", 0),
            durationSec = obj.optDouble("durationSec", 0.0).takeUnless { it.isNaN() } ?: 0.0,
            fileSize = obj.optLong("fileSize", 0L),
            urlUpdatedAt = if (fallbackUrl.isNotBlank() || (previewArr?.length() ?: 0) > 0) fetchedAtMs else 0L,
            changeTag = obj.optString("changeTag", ""),
            deletedFlag = obj.optBoolean("deletedFlag", false),
        )
    }

    fun parseMediaObject(
        obj: JSONObject,
        defaultScope: String = "private",
        defaultZone: String = "Notes",
        fetchedAtMs: Long = System.currentTimeMillis(),
    ): NoteMediaEntity? {
        val recordName = obj.optString("recordName", "")
        if (recordName.isBlank()) return null
        val assetUrl = obj.optString("assetUrl", "")
        return NoteMediaEntity(
            recordName = recordName,
            scope = obj.optString("scope", defaultScope),
            zoneName = obj.optString("zoneName", defaultZone),
            ownerRecordName = obj.optString("ownerRecordName", ""),
            filename = obj.optString("filename", ""),
            assetUrl = assetUrl,
            assetSize = obj.optLong("assetSize", 0L),
            assetChecksum = obj.optString("assetChecksum", ""),
            deletedFlag = obj.optBoolean("deletedFlag", false),
            urlUpdatedAt = if (assetUrl.isNotBlank()) fetchedAtMs else 0L,
            changeTag = obj.optString("changeTag", ""),
        )
    }

    fun parseInlineAttachmentObject(
        obj: JSONObject,
        defaultScope: String = "private",
        defaultZone: String = "Notes",
    ): NoteInlineAttachmentEntity? {
        val recordName = obj.optString("recordName", "")
        if (recordName.isBlank()) return null
        return NoteInlineAttachmentEntity(
            recordName = recordName,
            scope = obj.optString("scope", defaultScope),
            zoneName = obj.optString("zoneName", defaultZone),
            noteId = obj.optString("noteId", ""),
            uti = obj.optString("uti", ""),
            altText = obj.optString("altText", ""),
            tokenContentIdentifier = obj.optString("tokenContentIdentifier", ""),
            deletedFlag = obj.optBoolean("deletedFlag", false),
            changeTag = obj.optString("changeTag", ""),
        )
    }

    fun parseChangesBatch(jsonStr: String, fetchedAtMs: Long = System.currentTimeMillis()): NotesChangesBatch {
        val root = JSONObject(jsonStr)
        val success = root.optBoolean("success", false)
        if (!success) {
            return NotesChangesBatch(
                success = false,
                errorCode = root.optString("errorCode", ""),
                httpStatus = root.optInt("httpStatus", 0),
                errorMessage = root.optString("errorMessage", "notes changes failed"),
            )
        }

        val scope = root.optString("scope", "private")
        val zoneName = root.optString("zoneName", "Notes")

        val folders = mutableListOf<NoteFolderEntity>()
        val folderUserSpecifics = mutableListOf<NoteFolderEntity>()
        root.optJSONArray("folders")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val entity = parseFolderObject(obj, scope, zoneName) ?: continue
                if (obj.optString("recordType", "Folder") == "Folder_UserSpecific") {
                    folderUserSpecifics.add(entity)
                } else {
                    folders.add(entity)
                }
            }
        }

        val notes = mutableListOf<NoteEntity>()
        root.optJSONArray("notes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseNoteObject(obj, scope, zoneName, fetchedAtMs)?.let { notes.add(it) }
            }
        }

        val userSpecifics = mutableListOf<NoteUserSpecificPatch>()
        root.optJSONArray("userSpecifics")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseUserSpecificObject(obj)?.let { userSpecifics.add(it) }
            }
        }

        val attachments = mutableListOf<NoteAttachmentEntity>()
        root.optJSONArray("attachments")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseAttachmentObject(obj, scope, zoneName, fetchedAtMs)?.let { attachments.add(it) }
            }
        }

        val media = mutableListOf<NoteMediaEntity>()
        root.optJSONArray("media")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseMediaObject(obj, scope, zoneName, fetchedAtMs)?.let { media.add(it) }
            }
        }

        val inlineAttachments = mutableListOf<NoteInlineAttachmentEntity>()
        root.optJSONArray("inlineAttachments")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseInlineAttachmentObject(obj, scope, zoneName)?.let { inlineAttachments.add(it) }
            }
        }

        val shares = mutableListOf<NoteSharePatch>()
        root.optJSONArray("shares")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val recName = obj.optString("recordName", "")
                if (recName.isBlank()) continue
                shares.add(
                    NoteSharePatch(
                        recordName = recName,
                        changeTag = obj.optString("changeTag", ""),
                        scope = obj.optString("scope", scope),
                        zoneName = obj.optString("zoneName", zoneName),
                        ownerRecordName = obj.optString("ownerRecordName", ""),
                        rootRecordName = obj.optString("rootRecordName", ""),
                        rootRecordType = obj.optString("rootRecordType", ""),
                        title = obj.optString("title", ""),
                        sharePermission = obj.optString("sharePermission", ""),
                        publicPermission = obj.optString("publicPermission", ""),
                        ownerDisplayName = obj.optString("ownerDisplayName", ""),
                        ownerUserRecordName = obj.optString("ownerUserRecordName", ""),
                        participantCount = obj.optInt("participantCount", 0),
                        participantsSummary = obj.optString("participantsSummary", ""),
                        shareUrl = obj.optString("shareUrl", ""),
                    )
                )
            }
        }

        val deleted = mutableListOf<NoteDeletedRecordRef>()
        root.optJSONArray("deleted")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val recordName = obj.optString("recordName", "")
                if (recordName.isNotBlank()) {
                    deleted.add(
                        NoteDeletedRecordRef(
                            recordName = recordName,
                            recordType = obj.optString("recordType", ""),
                        )
                    )
                }
            }
        }

        return NotesChangesBatch(
            success = true,
            scope = scope,
            zoneName = zoneName,
            syncToken = root.optString("syncToken", ""),
            moreComing = root.optBoolean("moreComing", false),
            rawCount = root.optInt("rawCount", 0),
            folders = folders,
            folderUserSpecifics = folderUserSpecifics,
            notes = notes,
            userSpecifics = userSpecifics,
            attachments = attachments,
            media = media,
            inlineAttachments = inlineAttachments,
            shares = shares,
            deleted = deleted,
        )
    }

    fun parseNoteWriteResult(jsonStr: String, fetchedAtMs: Long = System.currentTimeMillis()): Result<NoteEntity> =
        runCatching {
            val root = JSONObject(jsonStr)
            checkBaseSuccess(root, "Save note failed")
            val noteObj = root.optJSONObject("note") ?: throw NotesApiException("", 0, "Missing note in write response")
            parseNoteObject(noteObj, fetchedAtMs = fetchedAtMs)
                ?: throw NotesApiException("", 0, "Empty note recordName in write response")
        }

    fun parseFolderWriteResult(jsonStr: String): Result<Pair<NoteFolderEntity?, Boolean>> =
        runCatching {
            val root = JSONObject(jsonStr)
            checkBaseSuccess(root, "Folder operation failed")
            val deleted = root.optBoolean("deleted", false)
            val folderObj = root.optJSONObject("folder")
            val entity = folderObj?.let { parseFolderObject(it) }
            entity to deleted
        }

    fun parsePinWriteResult(jsonStr: String): Result<NoteUserSpecificPatch> =
        runCatching {
            val root = JSONObject(jsonStr)
            checkBaseSuccess(root, "Pin update failed")
            val obj = root.optJSONObject("userSpecific")
                ?: throw NotesApiException("", 0, "Missing userSpecific in pin response")
            parseUserSpecificObject(obj)
                ?: throw NotesApiException("", 0, "Empty targetNoteId in pin response")
        }

    fun parseUploadAttachmentResult(
        jsonStr: String,
        fetchedAtMs: Long = System.currentTimeMillis(),
    ): Result<Pair<NoteMediaEntity, NoteAttachmentEntity>> = runCatching {
        val root = JSONObject(jsonStr)
        checkBaseSuccess(root, "Attachment upload failed")
        val mediaObj = root.optJSONObject("media") ?: throw NotesApiException("", 0, "Missing media")
        val attObj = root.optJSONObject("attachment") ?: throw NotesApiException("", 0, "Missing attachment")
        val media = parseMediaObject(mediaObj, fetchedAtMs = fetchedAtMs)
            ?: throw NotesApiException("", 0, "Invalid media recordName")
        val att = parseAttachmentObject(attObj, fetchedAtMs = fetchedAtMs)
            ?: throw NotesApiException("", 0, "Invalid attachment recordName")
        media to att
    }

    fun parseInlineWriteResult(jsonStr: String): Result<NoteInlineAttachmentEntity> = runCatching {
        val root = JSONObject(jsonStr)
        checkBaseSuccess(root, "Inline hashtag create failed")
        val obj = root.optJSONObject("inlineAttachment") ?: throw NotesApiException("", 0, "Missing inlineAttachment")
        parseInlineAttachmentObject(obj) ?: throw NotesApiException("", 0, "Invalid inlineAttachment")
    }

    fun parseSimpleBaseResult(jsonStr: String): Result<Unit> = runCatching {
        val root = JSONObject(jsonStr)
        checkBaseSuccess(root, "Operation failed")
    }

    fun parseAttachmentWriteResult(
        jsonStr: String,
        fetchedAtMs: Long = System.currentTimeMillis(),
    ): Result<NoteAttachmentEntity> = runCatching {
        val root = JSONObject(jsonStr)
        checkBaseSuccess(root, "Attachment save failed")
        val attObj = root.optJSONObject("attachment") ?: throw NotesApiException("", 0, "Missing attachment in response")
        parseAttachmentObject(attObj, fetchedAtMs = fetchedAtMs)
            ?: throw NotesApiException("", 0, "Invalid attachment recordName")
    }

    fun parseMoveAttachmentsResult(jsonStr: String): Result<List<NoteAttachmentEntity>> = runCatching {
        val root = JSONObject(jsonStr)
        checkBaseSuccess(root, "Move attachment failed")
        val scope = root.optString("scope", "private")
        val zoneName = root.optString("zoneName", "Notes")
        val arr = root.optJSONArray("attachments") ?: JSONArray()
        val out = ArrayList<NoteAttachmentEntity>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            parseAttachmentObject(obj, scope, zoneName)?.let { out.add(it) }
        }
        out
    }

    fun parseUnlockResult(jsonStr: String): Result<NoteDocumentModel> = runCatching {
        val root = JSONObject(jsonStr)
        checkBaseSuccess(root, "Unlock failed")
        val plainText = root.optString("plainText", "")
        val docObj = root.optJSONObject("document")
        if (docObj != null) {
            parseDocumentJson(docObj.toString(), plainText)
        } else {
            NoteDocumentModel(plainText = plainText, paragraphs = emptyList())
        }
    }

    private fun checkBaseSuccess(root: JSONObject, fallbackMsg: String) {
        if (!root.optBoolean("success", false)) {
            throw NotesApiException(
                errorCode = root.optString("errorCode", ""),
                httpStatus = root.optInt("httpStatus", 0),
                message = root.optString("errorMessage", fallbackMsg).ifBlank { fallbackMsg },
            )
        }
    }

    fun parseDocumentJson(jsonStr: String, fallbackPlainText: String = ""): NoteDocumentModel {
        if (jsonStr.isBlank()) {
            return NoteDocumentModel(plainText = fallbackPlainText, paragraphs = emptyList())
        }
        return runCatching {
            val obj = JSONObject(jsonStr)
            val plainText = obj.optString("plainText", fallbackPlainText)
            val paragraphs = NotesRichDocumentSerializer.parseParagraphList(obj.optJSONArray("paragraphs"))
            NoteDocumentModel(plainText = plainText, paragraphs = paragraphs)
        }.getOrElse {
            NoteDocumentModel(plainText = fallbackPlainText, paragraphs = emptyList())
        }
    }

    fun parseTableJson(jsonStr: String): NoteTableModel? {
        if (jsonStr.isBlank()) return null
        return runCatching {
            val obj = JSONObject(jsonStr)
            val rowUuids = obj.optJSONArray("rowUuids")?.let { arr ->
                List(arr.length()) { idx -> arr.optString(idx, "") }
            } ?: emptyList()
            val colUuids = obj.optJSONArray("colUuids")?.let { arr ->
                List(arr.length()) { idx -> arr.optString(idx, "") }
            } ?: emptyList()
            val isRtl = obj.optBoolean("isRightToLeft", false)
            val rowsArr = obj.optJSONArray("rows") ?: return@runCatching null
            val rows = List(rowsArr.length()) { r ->
                val rowArr = rowsArr.optJSONArray(r) ?: JSONArray()
                List(rowArr.length()) { c ->
                    val cellObj = rowArr.optJSONObject(c)
                    if (cellObj == null) {
                        NoteTableCellModel()
                    } else {
                        NoteTableCellModel(
                            plainText = cellObj.optString("plainText", ""),
                            paragraphs = NotesRichDocumentSerializer.parseParagraphList(cellObj.optJSONArray("paragraphs")),
                        )
                    }
                }
            }
            if (rows.isEmpty()) null else NoteTableModel(rowUuids, colUuids, isRtl, rows)
        }.getOrNull()
    }

    fun parsePreviewImagesJson(jsonStr: String): List<NotePreviewImageModel> {
        if (jsonStr.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            val out = ArrayList<NotePreviewImageModel>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url", "")
                if (url.isBlank()) continue
                out.add(
                    NotePreviewImageModel(
                        url = url,
                        size = obj.optLong("size", 0L),
                        checksum = obj.optString("checksum", ""),
                        appearance = obj.optInt("appearance", 0),
                        width = obj.optDouble("width", 0.0).takeUnless { it.isNaN() } ?: 0.0,
                        height = obj.optDouble("height", 0.0).takeUnless { it.isNaN() } ?: 0.0,
                        scale = obj.optDouble("scale", 1.0).takeUnless { it.isNaN() } ?: 1.0,
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun parseTablePreviewLinesJson(jsonStr: String): List<String> {
        if (jsonStr.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            List(arr.length()) { idx -> arr.optString(idx, "") }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }
}

class NotesApiException(
    val errorCode: String,
    val httpStatus: Int,
    message: String,
) : Exception(message)
