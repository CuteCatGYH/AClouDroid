package app.acloudroid.qwq.feature.notes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface NotesDao {

    // -------------------------------------------------------------------------
    // Folders
    // -------------------------------------------------------------------------

    @Query("SELECT * FROM note_folders WHERE recordName = :recordName LIMIT 1")
    suspend fun getFolderById(recordName: String): NoteFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: NoteFolderEntity)

    @Query(
        """
        SELECT * FROM note_folders
        WHERE deletedFlag = 0
          AND recordName != '${NoteFolderEntity.TRASH_FOLDER_ID}'
        ORDER BY
          CASE WHEN recordName = '${NoteFolderEntity.DEFAULT_FOLDER_ID}' THEN 0 ELSE 1 END ASC,
          sortOrder ASC,
          title COLLATE NOCASE ASC
        """
    )
    fun observeActiveFolders(): Flow<List<NoteFolderEntity>>

    @Query("DELETE FROM note_folders WHERE recordName = :recordName")
    suspend fun deleteFolderById(recordName: String)

    @Query("SELECT recordName FROM note_folders WHERE sharePermission = 'READ_ONLY'")
    suspend fun getReadOnlySharedFolderIds(): List<String>

    @Query("SELECT ownerUserRecordName FROM note_folders WHERE scope = 'private' AND ownerUserRecordName != '' LIMIT 1")
    suspend fun getAnyFolderOwnerUserRecordName(): String?

    @Query("SELECT ownerUserRecordName FROM notes WHERE scope = 'private' AND ownerUserRecordName != '' LIMIT 1")
    suspend fun getAnyNoteOwnerUserRecordName(): String?

    @Query("UPDATE note_folders SET shareOwnerName = :ownerName, sharePermission = :permission, shareParticipantsSummary = :participants, shareUrl = CASE WHEN :shareUrl != '' THEN :shareUrl ELSE shareUrl END WHERE recordName = :rootRecordName OR shareRecordName = :shareRecordName")
    suspend fun updateFolderShareMetadata(
        rootRecordName: String,
        shareRecordName: String,
        ownerName: String,
        permission: String,
        participants: String,
        shareUrl: String,
    )

    @Query("UPDATE notes SET shareOwnerName = :ownerName, sharePermission = :permission, shareParticipantsSummary = :participants, shareUrl = CASE WHEN :shareUrl != '' THEN :shareUrl ELSE shareUrl END WHERE recordName = :rootRecordName OR shareRecordName = :shareRecordName")
    suspend fun updateNoteShareMetadata(
        rootRecordName: String,
        shareRecordName: String,
        ownerName: String,
        permission: String,
        participants: String,
        shareUrl: String,
    )

    @Query("UPDATE notes SET folderId = :targetFolderId WHERE folderId = :oldFolderId")
    suspend fun reassignNotesFolder(oldFolderId: String, targetFolderId: String)

    @Query("SELECT * FROM notes WHERE folderId = :folderId AND isTrashed = 0 AND hasNoteBody = 1")
    suspend fun getActiveNotesInFolder(folderId: String): List<NoteEntity>

    // -------------------------------------------------------------------------
    // Notes
    // -------------------------------------------------------------------------

    @Query("SELECT * FROM notes WHERE recordName = :recordName LIMIT 1")
    suspend fun getNoteById(recordName: String): NoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: NoteEntity)

    @Query(
        """
        SELECT * FROM notes
        WHERE hasNoteBody = 1
          AND isTrashed = 0
          AND (
            :query = ''
            OR title LIKE '%' || :query || '%'
            OR snippet LIKE '%' || :query || '%'
            OR plainText LIKE '%' || :query || '%'
            OR searchableExtraText LIKE '%' || :query || '%'
          )
        ORDER BY isPinned DESC, modTime DESC
        """
    )
    fun observeAllActiveNotes(query: String): Flow<List<NoteEntity>>

    @Query(
        """
        SELECT * FROM notes
        WHERE hasNoteBody = 1
          AND isTrashed = 0
          AND (
            folderId = :folderId
            OR (:folderId = '${NoteFolderEntity.DEFAULT_FOLDER_ID}' AND folderId = '')
          )
          AND (:folderId != '${NoteFolderEntity.DEFAULT_FOLDER_ID}' OR scope != 'shared')
          AND (
            :query = ''
            OR title LIKE '%' || :query || '%'
            OR snippet LIKE '%' || :query || '%'
            OR plainText LIKE '%' || :query || '%'
            OR searchableExtraText LIKE '%' || :query || '%'
          )
        ORDER BY isPinned DESC, modTime DESC
        """
    )
    fun observeNotesInFolder(folderId: String, query: String): Flow<List<NoteEntity>>

    @Query(
        """
        SELECT * FROM notes
        WHERE hasNoteBody = 1
          AND isTrashed = 1
          AND (
            :query = ''
            OR title LIKE '%' || :query || '%'
            OR snippet LIKE '%' || :query || '%'
            OR plainText LIKE '%' || :query || '%'
            OR searchableExtraText LIKE '%' || :query || '%'
          )
        ORDER BY modTime DESC
        """
    )
    fun observeTrashedNotes(query: String): Flow<List<NoteEntity>>

    @Query("SELECT COUNT(*) FROM notes WHERE hasNoteBody = 1 AND isTrashed = 0")
    fun observeActiveNotesCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM notes WHERE hasNoteBody = 1 AND isTrashed = 1")
    fun observeTrashedNotesCount(): Flow<Int>

    @Query(
        """
        SELECT * FROM notes
        WHERE hasNoteBody = 1
          AND isTrashed = 0
          AND (
            scope = 'shared'
            OR shareRecordName != ''
            OR folderId IN (
              SELECT recordName FROM note_folders
              WHERE deletedFlag = 0 AND (scope = 'shared' OR shareRecordName != '')
            )
          )
          AND (
            :query = ''
            OR title LIKE '%' || :query || '%'
            OR snippet LIKE '%' || :query || '%'
            OR plainText LIKE '%' || :query || '%'
            OR searchableExtraText LIKE '%' || :query || '%'
          )
        ORDER BY isPinned DESC, modTime DESC
        """
    )
    fun observeSharedNotes(query: String): Flow<List<NoteEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM notes
        WHERE hasNoteBody = 1
          AND isTrashed = 0
          AND (
            scope = 'shared'
            OR shareRecordName != ''
            OR folderId IN (
              SELECT recordName FROM note_folders
              WHERE deletedFlag = 0 AND (scope = 'shared' OR shareRecordName != '')
            )
          )
        """
    )
    fun observeSharedNotesCount(): Flow<Int>

    @Query(
        """
        SELECT * FROM notes
        WHERE hasNoteBody = 1
          AND isTrashed = 0
          AND isLocked = 0
          AND sharePermission != 'READ_ONLY'
          AND recordName != :excludeNoteId
        ORDER BY isPinned DESC, modTime DESC
        """
    )
    suspend fun getUnlockedEditableNotes(excludeNoteId: String = ""): List<NoteEntity>

    @Query(
        """
        SELECT CASE WHEN folderId = '' THEN '${NoteFolderEntity.DEFAULT_FOLDER_ID}' ELSE folderId END AS folderId,
               COUNT(*) AS noteCount
        FROM notes
        WHERE hasNoteBody = 1 AND isTrashed = 0
          AND NOT (scope = 'shared' AND (folderId = '' OR folderId = '${NoteFolderEntity.DEFAULT_FOLDER_ID}'))
        GROUP BY CASE WHEN folderId = '' THEN '${NoteFolderEntity.DEFAULT_FOLDER_ID}' ELSE folderId END
        """
    )
    fun observeFolderNoteCounts(): Flow<List<FolderNoteCountRow>>

    @Query("SELECT * FROM notes WHERE recordName = :recordName LIMIT 1")
    fun observeNoteById(recordName: String): Flow<NoteEntity?>

    @Query("UPDATE notes SET searchableExtraText = :extraText WHERE recordName = :noteId")
    suspend fun updateSearchableExtraText(noteId: String, extraText: String)

    @Query("DELETE FROM notes WHERE recordName = :recordName")
    suspend fun deleteNoteById(recordName: String)

    @Query(
        """
        UPDATE notes
        SET isPinned = :isPinned,
            userSpecificRecordName = :userSpecificRecordName,
            userSpecificChangeTag = :userSpecificChangeTag
        WHERE recordName = :noteId
        """
    )
    suspend fun updateNotePinState(
        noteId: String,
        isPinned: Boolean,
        userSpecificRecordName: String,
        userSpecificChangeTag: String,
    )

    @Query(
        """
        UPDATE notes
        SET folderId = :folderId,
            isTrashed = :isTrashed,
            deletedFlag = :deletedFlag,
            modTime = :modTime,
            foldersModTime = :foldersModTime,
            changeTag = :changeTag,
            localDirty = :localDirty
        WHERE recordName = :noteId
        """
    )
    suspend fun updateNoteFolderAndTrashState(
        noteId: String,
        folderId: String,
        isTrashed: Boolean,
        deletedFlag: Boolean,
        modTime: Long,
        foldersModTime: Long,
        changeTag: String,
        localDirty: Boolean,
    )

    // -------------------------------------------------------------------------
    // Attachments / Media / Inline
    // -------------------------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttachments(items: List<NoteAttachmentEntity>)

    @Query("SELECT * FROM note_attachments WHERE recordName = :recordName LIMIT 1")
    suspend fun getAttachmentById(recordName: String): NoteAttachmentEntity?

    @Query("SELECT * FROM note_attachments WHERE noteId = :noteId AND deletedFlag = 0")
    fun observeAttachmentsForNote(noteId: String): Flow<List<NoteAttachmentEntity>>

    @Query("SELECT * FROM note_attachments WHERE noteId = :noteId AND deletedFlag = 0")
    suspend fun getAttachmentsForNote(noteId: String): List<NoteAttachmentEntity>

    @Query("SELECT * FROM note_attachments WHERE deletedFlag = 0 AND uti = 'com.apple.notes.table' AND tableJson = ''")
    suspend fun getTableAttachmentsMissingJson(): List<NoteAttachmentEntity>

    @Query("SELECT * FROM note_attachments WHERE noteId = :noteId AND deletedFlag = 0 AND uti = 'com.apple.notes.table' AND tableJson = ''")
    suspend fun getTableAttachmentsMissingJsonForNote(noteId: String): List<NoteAttachmentEntity>

    @Query("DELETE FROM note_attachments WHERE recordName = :recordName OR noteId = :recordName")
    suspend fun deleteAttachmentOrByNoteId(recordName: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMedia(items: List<NoteMediaEntity>)

    @Query("SELECT * FROM note_media WHERE recordName = :recordName LIMIT 1")
    suspend fun getMediaById(recordName: String): NoteMediaEntity?

    @Query(
        """
        SELECT * FROM note_media
        WHERE deletedFlag = 0
          AND recordName IN (
            SELECT mediaId FROM note_attachments WHERE noteId = :noteId AND deletedFlag = 0 AND mediaId != ''
          )
        """
    )
    fun observeMediaForNote(noteId: String): Flow<List<NoteMediaEntity>>

    @Query("DELETE FROM note_media WHERE recordName = :recordName")
    suspend fun deleteMediaById(recordName: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInlineAttachments(items: List<NoteInlineAttachmentEntity>)

    @Query("SELECT * FROM note_inline_attachments WHERE noteId = :noteId AND deletedFlag = 0")
    fun observeInlineAttachmentsForNote(noteId: String): Flow<List<NoteInlineAttachmentEntity>>

    @Query("SELECT * FROM note_inline_attachments WHERE noteId = :noteId AND deletedFlag = 0")
    suspend fun getInlineAttachmentsForNote(noteId: String): List<NoteInlineAttachmentEntity>

    @Query("DELETE FROM note_inline_attachments WHERE recordName = :recordName OR noteId = :recordName")
    suspend fun deleteInlineAttachmentOrByNoteId(recordName: String)

    // -------------------------------------------------------------------------
    // Sync State
    // -------------------------------------------------------------------------

    @Query("SELECT * FROM note_sync_state WHERE zoneKey = :zoneKey LIMIT 1")
    suspend fun getSyncState(zoneKey: String): NoteSyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncState(state: NoteSyncStateEntity)

    // -------------------------------------------------------------------------
    // Safe CloudKit Merge Transactions
    // -------------------------------------------------------------------------

    @Transaction
    suspend fun applyChangesBatch(
        batch: NotesChangesBatch,
        syncState: NoteSyncStateEntity?,
    ) {
        // 1. Apply deletions first in case the same record ID is re-created later in the batch.
        val touchedNoteIds = linkedSetOf<String>()
        for (del in batch.deleted) {
            when (del.recordType) {
                "Folder" -> deleteFolderById(del.recordName)
                "Note", "PasswordProtectedNote" -> {
                    deleteNoteById(del.recordName)
                    deleteAttachmentOrByNoteId(del.recordName)
                    deleteInlineAttachmentOrByNoteId(del.recordName)
                }
                "Attachment" -> {
                    getAttachmentById(del.recordName)?.noteId?.takeIf { it.isNotBlank() }?.let { touchedNoteIds.add(it) }
                    deleteAttachmentOrByNoteId(del.recordName)
                }
                "Media" -> deleteMediaById(del.recordName)
                "InlineAttachment" -> deleteInlineAttachmentOrByNoteId(del.recordName)
                else -> {
                    // RecordType may be omitted on some CloudKit delete tombstones; safely delete across tables.
                    getAttachmentById(del.recordName)?.noteId?.takeIf { it.isNotBlank() }?.let { touchedNoteIds.add(it) }
                    deleteFolderById(del.recordName)
                    deleteNoteById(del.recordName)
                    deleteAttachmentOrByNoteId(del.recordName)
                    deleteMediaById(del.recordName)
                    deleteInlineAttachmentOrByNoteId(del.recordName)
                }
            }
        }

        // 2. Merge Folders and Folder_UserSpecific safely.
        for (folder in batch.folders) {
            val existing = getFolderById(folder.recordName)
            val merged = if (existing == null) {
                folder
            } else {
                folder.copy(
                    title = folder.title.ifBlank { existing.title },
                    parentFolderId = folder.parentFolderId.ifBlank { existing.parentFolderId },
                    ownerRecordName = folder.ownerRecordName.ifBlank { existing.ownerRecordName },
                    ownerUserRecordName = folder.ownerUserRecordName.ifBlank { existing.ownerUserRecordName },
                    sortOrder = if (folder.sortOrder != 0L) folder.sortOrder else existing.sortOrder,
                    hasFolderRecord = true,
                    shareRecordName = folder.shareRecordName.ifBlank { existing.shareRecordName },
                    shareOwnerName = folder.shareOwnerName.ifBlank { existing.shareOwnerName },
                    sharePermission = folder.sharePermission.ifBlank { existing.sharePermission },
                    shareParticipantsSummary = folder.shareParticipantsSummary.ifBlank { existing.shareParticipantsSummary },
                    shareUrl = folder.shareUrl.ifBlank { existing.shareUrl },
                )
            }
            insertFolder(merged)
        }
        for (fus in batch.folderUserSpecifics) {
            val existing = getFolderById(fus.recordName)
            val merged = if (existing == null) {
                fus
            } else {
                existing.copy(
                    title = existing.title.ifBlank { fus.title },
                    parentFolderId = fus.parentFolderId.ifBlank { existing.parentFolderId },
                    ownerUserRecordName = existing.ownerUserRecordName.ifBlank { fus.ownerUserRecordName },
                    deletedFlag = fus.deletedFlag || existing.deletedFlag,
                    sortOrder = if (fus.sortOrder != 0L) fus.sortOrder else existing.sortOrder,
                )
            }
            insertFolder(merged)
        }

        // 3. Merge Notes WITHOUT losing Note_UserSpecific columns or newer unsynced local edits.
        for (note in batch.notes) {
            val existing = getNoteById(note.recordName)
            if (existing != null &&
                existing.localDirty &&
                existing.changeTag == note.changeTag &&
                existing.modTime > note.modTime
            ) {
                continue
            }
            touchedNoteIds.add(note.recordName)
            insertNote(mergeServerNote(note, existing))
        }

        // 4. Merge Note_UserSpecific WITHOUT overwriting Note body/title/timestamps.
        for (us in batch.userSpecifics) {
            val existing = getNoteById(us.targetNoteId)
            if (existing == null) {
                insertNote(
                    NoteEntity(
                        recordName = us.targetNoteId,
                        scope = batch.scope,
                        zoneName = batch.zoneName,
                        folderId = us.folderId.ifBlank { NoteFolderEntity.DEFAULT_FOLDER_ID },
                        isPinned = us.isPinned,
                        isSystemPaper = us.isSystemPaper,
                        deletedFlag = us.deletedFlag,
                        isTrashed = us.deletedFlag || us.folderId == NoteFolderEntity.TRASH_FOLDER_ID,
                        hostAppId = us.hostAppId,
                        userSpecificRecordName = us.recordName,
                        userSpecificChangeTag = us.changeTag,
                        hasNoteBody = false,
                    )
                )
            } else {
                val resolvedFolderId = existing.folderId.ifBlank { us.folderId }
                insertNote(
                    existing.copy(
                        folderId = resolvedFolderId,
                        isPinned = us.isPinned,
                        isSystemPaper = us.isSystemPaper,
                        hostAppId = us.hostAppId.ifBlank { existing.hostAppId },
                        userSpecificRecordName = us.recordName.ifBlank { existing.userSpecificRecordName },
                        userSpecificChangeTag = us.changeTag.ifBlank { existing.userSpecificChangeTag },
                        deletedFlag = existing.deletedFlag || us.deletedFlag,
                        isTrashed = existing.isTrashed || us.deletedFlag ||
                            resolvedFolderId == NoteFolderEntity.TRASH_FOLDER_ID,
                    )
                )
            }
        }

        // 5. Upsert attachments (preserving fresher cached preview/fallback URLs on metadata-only patches if needed).
        if (batch.attachments.isNotEmpty()) {
            val mergedAttachments = batch.attachments.map { att ->
                if (att.noteId.isNotBlank()) touchedNoteIds.add(att.noteId)
                val existing = getAttachmentById(att.recordName)
                if (existing == null) {
                    att
                } else {
                    att.copy(
                        ownerRecordName = att.ownerRecordName.ifBlank { existing.ownerRecordName },
                        uti = att.uti.ifBlank { existing.uti },
                        title = att.title.ifBlank { existing.title },
                        summary = att.summary.ifBlank { existing.summary },
                        parentAttachmentId = att.parentAttachmentId.ifBlank { existing.parentAttachmentId },
                        mediaId = att.mediaId.ifBlank { existing.mediaId },
                        previewImagesJson = att.previewImagesJson.ifBlank { existing.previewImagesJson },
                        tablePreviewLinesJson = att.tablePreviewLinesJson.ifBlank { existing.tablePreviewLinesJson },
                        mergeableDataRawBase64 = att.mergeableDataRawBase64.ifBlank { existing.mergeableDataRawBase64 },
                        tableJson = att.tableJson.ifBlank { existing.tableJson },
                        fallbackImageUrl = att.fallbackImageUrl.ifBlank { existing.fallbackImageUrl },
                        urlUpdatedAt = if (att.urlUpdatedAt > 0L) att.urlUpdatedAt else existing.urlUpdatedAt,
                    )
                }
            }
            insertAttachments(mergedAttachments)
        }

        // 6. Upsert media.
        if (batch.media.isNotEmpty()) {
            val mergedMedia = batch.media.map { media ->
                val existing = getMediaById(media.recordName)
                if (existing == null) {
                    media
                } else {
                    media.copy(
                        ownerRecordName = media.ownerRecordName.ifBlank { existing.ownerRecordName },
                        filename = media.filename.ifBlank { existing.filename },
                        assetUrl = media.assetUrl.ifBlank { existing.assetUrl },
                        urlUpdatedAt = if (media.urlUpdatedAt > 0L) media.urlUpdatedAt else existing.urlUpdatedAt,
                    )
                }
            }
            insertMedia(mergedMedia)
        }

        // 7. Upsert inline attachments (hashtags / mentions).
        if (batch.inlineAttachments.isNotEmpty()) {
            batch.inlineAttachments.forEach { if (it.noteId.isNotBlank()) touchedNoteIds.add(it.noteId) }
            insertInlineAttachments(batch.inlineAttachments)
        }

        // 7b. Apply cloudkit.share metadata (owner display name, READ_WRITE/READ_ONLY permission, participants) onto roots.
        for (share in batch.shares) {
            if (share.rootRecordType.equals("Folder", ignoreCase = true) || share.rootRecordName.isNotBlank()) {
                updateFolderShareMetadata(
                    rootRecordName = share.rootRecordName,
                    shareRecordName = share.recordName,
                    ownerName = share.ownerDisplayName,
                    permission = share.sharePermission,
                    participants = share.participantsSummary,
                    shareUrl = share.shareUrl,
                )
            }
            if (share.rootRecordType.equals("Note", ignoreCase = true) || share.rootRecordName.isNotBlank()) {
                updateNoteShareMetadata(
                    rootRecordName = share.rootRecordName,
                    shareRecordName = share.recordName,
                    ownerName = share.ownerDisplayName,
                    permission = share.sharePermission,
                    participants = share.participantsSummary,
                    shareUrl = share.shareUrl,
                )
            }
        }

        // 8. Refresh searchableExtraText (hashtags + attachment titles/summaries/OCR) on touched notes.
        refreshSearchableExtraTextForNotes(touchedNoteIds)

        // 9. Advance incremental sync cursor.
        if (syncState != null) {
            insertSyncState(syncState)
        }
    }

    @Transaction
    suspend fun upsertServerNote(serverNote: NoteEntity) {
        val existing = getNoteById(serverNote.recordName)
        insertNote(mergeServerNote(serverNote, existing))
        refreshSearchableExtraTextForNotes(listOf(serverNote.recordName))
    }

    @Transaction
    suspend fun upsertAttachmentAndMedia(attachment: NoteAttachmentEntity, media: NoteMediaEntity) {
        insertMedia(listOf(media))
        insertAttachments(listOf(attachment))
        if (attachment.noteId.isNotBlank()) {
            refreshSearchableExtraTextForNotes(listOf(attachment.noteId))
        }
    }

    @Transaction
    suspend fun upsertInlineAndRefreshSearch(inline: NoteInlineAttachmentEntity) {
        insertInlineAttachments(listOf(inline))
        if (inline.noteId.isNotBlank()) {
            refreshSearchableExtraTextForNotes(listOf(inline.noteId))
        }
    }

    @Transaction
    suspend fun upsertAttachmentsAndRefreshSearch(noteIds: Iterable<String>, attachments: List<NoteAttachmentEntity>) {
        if (attachments.isNotEmpty()) {
            insertAttachments(attachments)
        }
        refreshSearchableExtraTextForNotes(noteIds)
    }

    @Transaction
    suspend fun deleteNotesAndRelatedLocally(noteIds: List<String>) {
        for (noteId in noteIds) {
            deleteNoteById(noteId)
            deleteAttachmentOrByNoteId(noteId)
            deleteInlineAttachmentOrByNoteId(noteId)
        }
    }

    @Transaction
    suspend fun removeFolderLocally(folderId: String) {
        reassignNotesFolder(folderId, NoteFolderEntity.DEFAULT_FOLDER_ID)
        deleteFolderById(folderId)
    }

    suspend fun refreshSearchableExtraTextForNotes(noteIds: Iterable<String>) {
        for (noteId in noteIds) {
            if (getNoteById(noteId) == null) continue
            val inlines = getInlineAttachmentsForNote(noteId)
            val atts = getAttachmentsForNote(noteId)
            val extraParts = buildList {
                inlines.forEach {
                    if (it.altText.isNotBlank()) add(it.altText)
                    if (it.tokenContentIdentifier.isNotBlank()) add(it.tokenContentIdentifier)
                }
                atts.forEach {
                    if (it.title.isNotBlank()) add(it.title)
                    if (it.summary.isNotBlank()) add(it.summary)
                    if (it.ocrSummary.isNotBlank()) add(it.ocrSummary)
                    if (it.handwritingSummary.isNotBlank()) add(it.handwritingSummary)
                }
            }
            updateSearchableExtraText(noteId, extraParts.joinToString(" "))
        }
    }

    companion object {
        fun mergeServerNote(note: NoteEntity, existing: NoteEntity?): NoteEntity {
            val resolvedFolderId = note.folderId.ifBlank {
                existing?.folderId ?: NoteFolderEntity.DEFAULT_FOLDER_ID
            }
            if (existing == null) {
                return note.copy(folderId = resolvedFolderId, localDirty = false)
            }
            // Move/Trash responses may omit TextDataEncrypted; keep existing body unless a full body arrived.
            val hasFullBody = note.textDataRawBase64.isNotBlank() ||
                note.documentJson.isNotBlank() ||
                note.plainText.isNotBlank()
            return note.copy(
                folderId = resolvedFolderId,
                title = if (hasFullBody) note.title else existing.title,
                snippet = if (hasFullBody) note.snippet else existing.snippet,
                plainText = if (hasFullBody) note.plainText else existing.plainText,
                documentJson = if (hasFullBody) note.documentJson else existing.documentJson,
                creationTime = if (note.creationTime > 0L) note.creationTime else existing.creationTime,
                firstAttachmentThumbUrl = note.firstAttachmentThumbUrl.ifBlank { existing.firstAttachmentThumbUrl },
                firstAttachmentUti = note.firstAttachmentUti.ifBlank { existing.firstAttachmentUti },
                ownerRecordName = note.ownerRecordName.ifBlank { existing.ownerRecordName },
                ownerUserRecordName = note.ownerUserRecordName.ifBlank { existing.ownerUserRecordName },
                textDataRawBase64 = note.textDataRawBase64.ifBlank { existing.textDataRawBase64 },
                foldersModTime = if (note.foldersModTime > 0L) note.foldersModTime else existing.foldersModTime,
                minSupportedNotesVersion = maxOf(note.minSupportedNotesVersion, existing.minSupportedNotesVersion),
                lockedNotesMode = if (note.lockedNotesMode > 0) note.lockedNotesMode else existing.lockedNotesMode,
                cryptoSaltB64 = note.cryptoSaltB64.ifBlank { existing.cryptoSaltB64 },
                cryptoIvB64 = note.cryptoIvB64.ifBlank { existing.cryptoIvB64 },
                cryptoTagB64 = note.cryptoTagB64.ifBlank { existing.cryptoTagB64 },
                cryptoWrappedKeyB64 = note.cryptoWrappedKeyB64.ifBlank { existing.cryptoWrappedKeyB64 },
                cryptoIterations = if (note.cryptoIterations > 0L) note.cryptoIterations else existing.cryptoIterations,
                lockedTextDataB64 = note.lockedTextDataB64.ifBlank { existing.lockedTextDataB64 },
                isPinned = existing.isPinned,
                isSystemPaper = existing.isSystemPaper,
                hostAppId = existing.hostAppId,
                userSpecificRecordName = existing.userSpecificRecordName,
                userSpecificChangeTag = existing.userSpecificChangeTag,
                searchableExtraText = existing.searchableExtraText,
                hasNoteBody = hasFullBody || existing.hasNoteBody,
                localDirty = false,
                shareRecordName = note.shareRecordName.ifBlank { existing.shareRecordName },
                shareOwnerName = note.shareOwnerName.ifBlank { existing.shareOwnerName },
                sharePermission = note.sharePermission.ifBlank { existing.sharePermission },
                shareParticipantsSummary = note.shareParticipantsSummary.ifBlank { existing.shareParticipantsSummary },
                shareUrl = note.shareUrl.ifBlank { existing.shareUrl },
            )
        }
    }
}

data class FolderNoteCountRow(
    val folderId: String,
    val noteCount: Int,
)
