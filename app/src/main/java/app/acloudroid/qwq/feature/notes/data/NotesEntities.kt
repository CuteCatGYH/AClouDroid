package app.acloudroid.qwq.feature.notes.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "note_folders")
data class NoteFolderEntity(
    @PrimaryKey val recordName: String,
    val title: String = "",
    val folderRole: String = "", // "", "default", "trash"
    val parentFolderId: String = "",
    val scope: String = "private",
    val zoneName: String = "Notes",
    val ownerRecordName: String = "",
    val ownerUserRecordName: String = "",
    val sortOrder: Long = 0L,
    val deletedFlag: Boolean = false,
    val modTime: Long = 0L,
    val changeTag: String = "",
    val hasFolderRecord: Boolean = false,
    val shareRecordName: String = "",
    val shareOwnerName: String = "",
    val sharePermission: String = "",
    val shareParticipantsSummary: String = "",
    val shareUrl: String = "",
) {
    fun isSharedFolder(): Boolean =
        scope == "shared" || shareRecordName.isNotBlank()

    fun isReadOnlyShared(): Boolean =
        sharePermission.equals("READ_ONLY", ignoreCase = true)

    companion object {
        const val DEFAULT_FOLDER_ID = "DefaultFolder-CloudKit"
        const val TRASH_FOLDER_ID = "TrashFolder-CloudKit"
    }
}

@Entity(
    tableName = "notes",
    indices = [
        Index("folderId"),
        Index("isTrashed"),
        Index("modTime"),
    ]
)
data class NoteEntity(
    @PrimaryKey val recordName: String,
    val scope: String = "private",
    val zoneName: String = "Notes",
    val ownerRecordName: String = "",
    val ownerUserRecordName: String = "",
    val title: String = "",
    val snippet: String = "",
    val plainText: String = "",
    val searchableExtraText: String = "",
    val documentJson: String = "",
    val textDataRawBase64: String = "",
    val folderId: String = "",
    val isPinned: Boolean = false,
    val isSystemPaper: Boolean = false,
    val isLocked: Boolean = false,
    val lockedNotesMode: Int = 0,
    val cryptoSaltB64: String = "",
    val cryptoIvB64: String = "",
    val cryptoTagB64: String = "",
    val cryptoWrappedKeyB64: String = "",
    val cryptoIterations: Long = 0L,
    val lockedTextDataB64: String = "",
    val isTrashed: Boolean = false,
    val deletedFlag: Boolean = false,
    val creationTime: Long = 0L,
    val modTime: Long = 0L,
    val foldersModTime: Long = 0L,
    val minSupportedNotesVersion: Long = 0L,
    val firstAttachmentThumbUrl: String = "",
    val firstAttachmentThumbSize: Long = 0L,
    val firstAttachmentThumbOrient: Int = 0,
    val firstAttachmentUti: String = "",
    val thumbUpdatedAt: Long = 0L,
    val hostAppId: String = "",
    val userSpecificRecordName: String = "",
    val userSpecificChangeTag: String = "",
    val changeTag: String = "",
    val hasNoteBody: Boolean = false,
    val localDirty: Boolean = false,
    val shareRecordName: String = "",
    val shareOwnerName: String = "",
    val sharePermission: String = "",
    val shareParticipantsSummary: String = "",
    val shareUrl: String = "",
) {
    fun isSharedNote(folder: NoteFolderEntity? = null): Boolean =
        scope == "shared" || shareRecordName.isNotBlank() || folder?.isSharedFolder() == true

    fun effectiveShareOwner(folder: NoteFolderEntity? = null): String =
        shareOwnerName.ifBlank { folder?.shareOwnerName.orEmpty() }

    fun effectiveSharePermission(folder: NoteFolderEntity? = null): String =
        sharePermission.ifBlank { folder?.sharePermission.orEmpty() }

    fun isReadOnlyShared(folder: NoteFolderEntity? = null): Boolean =
        effectiveSharePermission(folder).equals("READ_ONLY", ignoreCase = true)

    fun effectiveShareUrl(folder: NoteFolderEntity? = null): String =
        shareUrl.ifBlank { folder?.shareUrl.orEmpty() }

    fun isFolderLevelShareUrl(folder: NoteFolderEntity? = null): Boolean =
        shareUrl.isBlank() && !folder?.shareUrl.isNullOrBlank()
}

@Entity(
    tableName = "note_attachments",
    indices = [
        Index("noteId"),
        Index("mediaId"),
    ]
)
data class NoteAttachmentEntity(
    @PrimaryKey val recordName: String,
    val scope: String = "private",
    val zoneName: String = "Notes",
    val ownerRecordName: String = "",
    val noteId: String = "",
    val parentAttachmentId: String = "",
    val mediaId: String = "",
    val uti: String = "",
    val title: String = "",
    val summary: String = "",
    val ocrSummary: String = "",
    val imageClassificationText: String = "",
    val handwritingSummary: String = "",
    val fallbackTitle: String = "",
    val fallbackSubtitle: String = "",
    val fallbackImageUrl: String = "",
    val previewImagesJson: String = "",
    val tablePreviewLinesJson: String = "",
    val mergeableDataRawBase64: String = "",
    val tableJson: String = "",
    val width: Double = 0.0,
    val height: Double = 0.0,
    val orientation: Int = 0,
    val durationSec: Double = 0.0,
    val fileSize: Long = 0L,
    val urlUpdatedAt: Long = 0L,
    val changeTag: String = "",
    val deletedFlag: Boolean = false,
)

@Entity(tableName = "note_media")
data class NoteMediaEntity(
    @PrimaryKey val recordName: String,
    val scope: String = "private",
    val zoneName: String = "Notes",
    val ownerRecordName: String = "",
    val filename: String = "",
    val assetUrl: String = "",
    val assetSize: Long = 0L,
    val assetChecksum: String = "",
    val deletedFlag: Boolean = false,
    val urlUpdatedAt: Long = 0L,
    val changeTag: String = "",
)

@Entity(
    tableName = "note_inline_attachments",
    indices = [Index("noteId")]
)
data class NoteInlineAttachmentEntity(
    @PrimaryKey val recordName: String,
    val scope: String = "private",
    val zoneName: String = "Notes",
    val noteId: String = "",
    val uti: String = "",
    val altText: String = "",
    val tokenContentIdentifier: String = "",
    val deletedFlag: Boolean = false,
    val changeTag: String = "",
)

@Entity(tableName = "note_sync_state")
data class NoteSyncStateEntity(
    @PrimaryKey val zoneKey: String,
    val scope: String,
    val zoneName: String,
    val ownerRecordName: String = "",
    val syncToken: String = "",
    val lastSyncAt: Long = 0L,
    val clientReplicaUuid: String = "",
) {
    companion object {
        const val CLIENT_REPLICA_KEY = "client::replica"

        fun key(scope: String, zoneName: String, ownerRecordName: String): String =
            "$scope::$zoneName::$ownerRecordName"
    }
}
