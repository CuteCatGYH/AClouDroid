package app.acloudroid.qwq.feature.photos.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object PhotoAiFlags {
    const val SEMANTIC = 1
    const val FACE_PET = 2
    const val OCR = 4
    const val SUBJECT_HUMAN = 0
    const val SUBJECT_PET = 1
    const val MANUAL_REF_EXCLUDED = -2
    const val MANUAL_DISMISSED = -1
    const val MANUAL_AUTO = 0
    const val MANUAL_LOCKED = 1
    const val MANUAL_REFERENCE = 2
    const val PET_MODEL_VER_SIGLIP2 = 1
    const val PET_MODEL_VER_DINOV2 = 2

    fun isAssignmentPinned(manualOverride: Int): Boolean =
        manualOverride == MANUAL_LOCKED ||
            manualOverride == MANUAL_REFERENCE ||
            manualOverride == MANUAL_REF_EXCLUDED
}

/**
 * Per-asset on-device AI indexing progress & compact vector slot index.
 */
@Entity(
    tableName = "photo_ai_state",
    indices = [
        Index(value = ["completedFlags", "indexedAt"]),
        Index(value = ["vectorSlot"])
    ]
)
data class PhotoAiStateEntity(
    @PrimaryKey val assetId: String,
    val masterId: String,
    val recordChangeTag: String? = null,
    val completedFlags: Int = 0,
    val visionVersion: Int = 0,
    val faceVersion: Int = 0,
    val ocrVersion: Int = 0,
    val vectorSlot: Int = -1,
    val indexedAt: Long = 0L,
    val errorCount: Int = 0
)

/**
 * Detected human face or pet bounding box + L2-normalized embedding for local clustering & correction.
 * `rejectedPersonIds` stores comma-separated person IDs dismissed by "Not this person".
 */
@Entity(
    tableName = "photo_detected_faces",
    indices = [
        Index(value = ["assetId"]),
        Index(value = ["assignedPersonId"]),
        Index(value = ["subjectKind"]),
        Index(value = ["subjectKind", "modelVersion"])
    ]
)
data class PhotoDetectedFaceEntity(
    @PrimaryKey val faceId: String,
    val assetId: String,
    val subjectKind: Int = PhotoAiFlags.SUBJECT_HUMAN,
    val bboxJson: String,
    val qualityScore: Float = 0f,
    val embeddingBlob: ByteArray,
    val avatarPath: String? = null,
    val assignedPersonId: String? = null,
    val manualOverride: Int = PhotoAiFlags.MANUAL_AUTO,
    val rejectedPersonIds: String = "",
    val createdAt: Long = 0L,
    val modelVersion: Int = 1
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PhotoDetectedFaceEntity) return false
        return faceId == other.faceId &&
            assetId == other.assetId &&
            subjectKind == other.subjectKind &&
            bboxJson == other.bboxJson &&
            qualityScore == other.qualityScore &&
            embeddingBlob.contentEquals(other.embeddingBlob) &&
            avatarPath == other.avatarPath &&
            assignedPersonId == other.assignedPersonId &&
            manualOverride == other.manualOverride &&
            rejectedPersonIds == other.rejectedPersonIds &&
            createdAt == other.createdAt &&
            modelVersion == other.modelVersion
    }

    override fun hashCode(): Int {
        var result = faceId.hashCode()
        result = 31 * result + assetId.hashCode()
        result = 31 * result + subjectKind
        result = 31 * result + bboxJson.hashCode()
        result = 31 * result + qualityScore.hashCode()
        result = 31 * result + embeddingBlob.contentHashCode()
        result = 31 * result + (avatarPath?.hashCode() ?: 0)
        result = 31 * result + (assignedPersonId?.hashCode() ?: 0)
        result = 31 * result + manualOverride
        result = 31 * result + rejectedPersonIds.hashCode()
        result = 31 * result + createdAt.hashCode()
        result = 31 * result + modelVersion
        return result
    }
}

/**
 * Recognized text extracted by offline OCR (`PP-OCRv4`) per photo asset.
 */
@Entity(tableName = "photo_ocr_text")
data class PhotoOcrTextEntity(
    @PrimaryKey val assetId: String,
    val recognizedText: String,
    val updatedAt: Long = 0L
)

/**
 * Explicit local user rejection ("Not xxx") preventing either CloudKit re-sync or AI re-clustering
 * from re-attaching [assetId] to [personId].
 */
@Entity(
    tableName = "photo_person_rejections",
    primaryKeys = ["personId", "assetId"],
    indices = [
        Index(value = ["assetId"])
    ]
)
data class PhotoPersonRejectionEntity(
    val personId: String,
    val assetId: String,
    val rejectedAt: Long = 0L
)
