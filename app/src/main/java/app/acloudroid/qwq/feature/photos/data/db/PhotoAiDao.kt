package app.acloudroid.qwq.feature.photos.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class AiIndexStatsRow(
    val visibleTotal: Int,
    val semanticCount: Int,
    val facePetCount: Int,
    val ocrCount: Int
)

data class VectorSlotAssetRow(
    val assetId: String,
    val vectorSlot: Int
)

data class PhotoDetectedFaceSummaryRow(
    val faceId: String,
    val assetId: String,
    val subjectKind: Int,
    val bboxJson: String,
    val qualityScore: Float,
    val avatarPath: String?,
    val assignedPersonId: String?,
    val manualOverride: Int,
    val personDisplayName: String?,
    val personDetectionType: Int?
)

@Dao
interface PhotoAiDao {

    @Query(
        """
        SELECT p.* FROM photo_assets p
        LEFT JOIN photo_ai_state s ON p.id = s.assetId
        WHERE p.isHidden = 0
          AND (
              s.assetId IS NULL
              OR (s.completedFlags & :requiredFlags) != :requiredFlags
              OR (:visionVer > 0 AND s.visionVersion < :visionVer)
              OR (:faceVer > 0 AND s.faceVersion != :faceVer)
              OR (:ocrVer > 0 AND s.ocrVersion < :ocrVer)
          )
          AND COALESCE(s.errorCount, 0) < 3
        ORDER BY p.assetDate DESC, p.id ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingAssetsForAi(
        requiredFlags: Int,
        visionVer: Int,
        faceVer: Int,
        ocrVer: Int,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query("SELECT COUNT(*) FROM photo_assets WHERE isHidden = 0")
    suspend fun countVisibleAssets(): Int

    @Query(
        """
        SELECT COUNT(*) FROM photo_assets p
        LEFT JOIN photo_ai_state s ON p.id = s.assetId
        WHERE p.isHidden = 0
          AND (
              s.assetId IS NULL
              OR (s.completedFlags & :requiredFlags) != :requiredFlags
              OR (:visionVer > 0 AND s.visionVersion < :visionVer)
              OR (:faceVer > 0 AND s.faceVersion != :faceVer)
              OR (:ocrVer > 0 AND s.ocrVersion < :ocrVer)
          )
          AND COALESCE(s.errorCount, 0) < 3
        """
    )
    suspend fun countPendingAssetsForAi(
        requiredFlags: Int,
        visionVer: Int,
        faceVer: Int,
        ocrVer: Int
    ): Int

    @Query("SELECT * FROM photo_ai_state WHERE assetId = :assetId LIMIT 1")
    suspend fun getAiState(assetId: String): PhotoAiStateEntity?

    @Query("SELECT MAX(vectorSlot) FROM photo_ai_state")
    suspend fun getMaxVectorSlot(): Int?

    @Query("SELECT assetId, vectorSlot FROM photo_ai_state WHERE vectorSlot >= 0")
    suspend fun getAllVectorSlots(): List<VectorSlotAssetRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAiState(state: PhotoAiStateEntity)

    @Query(
        """
        UPDATE photo_ai_state
        SET completedFlags = (completedFlags & ~1), visionVersion = 0, vectorSlot = -1
        WHERE vectorSlot >= 0
        """
    )
    suspend fun clearSemanticFlags()

    @Query(
        """
        UPDATE photo_ai_state
        SET completedFlags = (completedFlags & ~2), faceVersion = 0
        """
    )
    suspend fun clearFacePetFlags()

    @Query(
        """
        SELECT
            (SELECT COUNT(*) FROM photo_assets WHERE isHidden = 0) AS visibleTotal,
            (SELECT COUNT(*) FROM photo_ai_state s INNER JOIN photo_assets p ON p.id = s.assetId WHERE p.isHidden = 0 AND (s.completedFlags & 1) = 1) AS semanticCount,
            (SELECT COUNT(*) FROM photo_ai_state s INNER JOIN photo_assets p ON p.id = s.assetId WHERE p.isHidden = 0 AND (s.completedFlags & 2) = 2) AS facePetCount,
            (SELECT COUNT(*) FROM photo_ai_state s INNER JOIN photo_assets p ON p.id = s.assetId WHERE p.isHidden = 0 AND (s.completedFlags & 4) = 4) AS ocrCount
        """
    )
    fun observeAiIndexStats(): Flow<AiIndexStatsRow>

    // ---- Detected faces & pets ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDetectedFaces(faces: List<PhotoDetectedFaceEntity>)

    @Query("SELECT * FROM photo_detected_faces WHERE assetId = :assetId ORDER BY subjectKind ASC, qualityScore DESC")
    suspend fun getFacesForAsset(assetId: String): List<PhotoDetectedFaceEntity>

    @Query(
        """
        SELECT f.faceId, f.assetId, f.subjectKind, f.bboxJson, f.qualityScore,
               f.avatarPath, f.assignedPersonId, f.manualOverride,
               COALESCE(NULLIF(TRIM(per.displayName), ''), NULLIF(TRIM(per.fullName), '')) AS personDisplayName,
               per.detectionType AS personDetectionType
        FROM photo_detected_faces f
        LEFT JOIN photo_persons src ON src.id = f.assignedPersonId
        LEFT JOIN photo_persons per ON per.id = COALESCE(src.mergeTargetId, src.id)
        WHERE f.assetId = :assetId AND f.manualOverride != -1
        ORDER BY f.subjectKind ASC, f.qualityScore DESC
        """
    )
    fun observeFaceSummariesForAsset(assetId: String): Flow<List<PhotoDetectedFaceSummaryRow>>

    @Query("SELECT * FROM photo_detected_faces WHERE assignedPersonId IS NULL AND manualOverride != -1 AND subjectKind = :subjectKind AND modelVersion = :modelVersion")
    suspend fun getUnassignedFacesBySubjectAndModelVer(subjectKind: Int, modelVersion: Int): List<PhotoDetectedFaceEntity>

    @Query("SELECT * FROM photo_detected_faces WHERE assignedPersonId IS NOT NULL AND manualOverride != -1 AND subjectKind = :subjectKind AND modelVersion = :modelVersion")
    suspend fun getAssignedFacesBySubjectAndModelVer(subjectKind: Int, modelVersion: Int): List<PhotoDetectedFaceEntity>

    @Query("SELECT * FROM photo_detected_faces WHERE subjectKind = :subjectKind AND modelVersion = :modelVersion")
    suspend fun getFacesBySubjectAndModelVer(subjectKind: Int, modelVersion: Int): List<PhotoDetectedFaceEntity>

    @Query("SELECT * FROM photo_detected_faces WHERE modelVersion = :modelVersion AND rejectedPersonIds != ''")
    suspend fun getFacesWithAnyRejection(modelVersion: Int): List<PhotoDetectedFaceEntity>

    @Query("SELECT * FROM photo_detected_faces WHERE assignedPersonId IS NULL AND manualOverride != -1 AND subjectKind = :subjectKind")
    suspend fun getUnassignedFacesBySubject(subjectKind: Int): List<PhotoDetectedFaceEntity>

    @Query("SELECT * FROM photo_detected_faces WHERE assignedPersonId IS NOT NULL AND subjectKind = :subjectKind")
    suspend fun getAssignedFacesBySubject(subjectKind: Int): List<PhotoDetectedFaceEntity>

    @Query("SELECT * FROM photo_detected_faces WHERE assignedPersonId = :personId AND subjectKind = :subjectKind LIMIT :limit")
    suspend fun getSampleFacesForPerson(personId: String, subjectKind: Int, limit: Int): List<PhotoDetectedFaceEntity>

    @Query("SELECT * FROM photo_detected_faces WHERE faceId = :faceId LIMIT 1")
    suspend fun getFaceById(faceId: String): PhotoDetectedFaceEntity?

    @Query("SELECT COUNT(*) FROM photo_detected_faces WHERE assetId != '__SEED__'")
    suspend fun countNonSeedDetectedFaces(): Int

    @Query("SELECT * FROM photo_detected_faces WHERE assignedPersonId = :personId AND manualOverride != -1 ORDER BY createdAt ASC")
    suspend fun getAllFacesForPerson(personId: String): List<PhotoDetectedFaceEntity>

    @Query("SELECT * FROM photo_detected_faces WHERE assignedPersonId IN (:personIds) AND manualOverride != -1")
    suspend fun getAllFacesForPersons(personIds: List<String>): List<PhotoDetectedFaceEntity>

    @Transaction
    suspend fun getAllFacesForPersonsChunked(personIds: List<String>): List<PhotoDetectedFaceEntity> {
        if (personIds.isEmpty()) return emptyList()
        return personIds.chunked(500).flatMap { getAllFacesForPersons(it) }
    }

    @Query("SELECT * FROM photo_detected_faces WHERE assetId = :assetId AND assignedPersonId = :personId")
    suspend fun getFacesForAssetAndPerson(assetId: String, personId: String): List<PhotoDetectedFaceEntity>

    @Query("DELETE FROM photo_detected_faces WHERE assetId = :assetId AND manualOverride = 0")
    suspend fun deleteAutoDetectedFacesForAsset(assetId: String)

    @Query("DELETE FROM photo_detected_faces WHERE assetId = :assetId")
    suspend fun deleteAllFacesForAsset(assetId: String)

    @Query(
        """
        UPDATE photo_detected_faces
        SET assignedPersonId = :newPersonId, manualOverride = :manualOverride
        WHERE faceId = :faceId
        """
    )
    suspend fun updateFaceAssignment(faceId: String, newPersonId: String?, manualOverride: Int)

    @Query(
        """
        UPDATE photo_detected_faces
        SET assignedPersonId = :targetPersonId,
            manualOverride = CASE
                WHEN manualOverride = 2 THEN 2
                WHEN manualOverride = -2 THEN -2
                ELSE 1
            END
        WHERE assignedPersonId = :sourcePersonId
        """
    )
    suspend fun reassignAllFacesFromPerson(sourcePersonId: String, targetPersonId: String)

    @Query(
        """
        UPDATE photo_detected_faces
        SET assignedPersonId = :targetPersonId
        WHERE assignedPersonId = :sourcePersonId AND manualOverride = 0
        """
    )
    suspend fun reassignAutoFacesFromPerson(sourcePersonId: String, targetPersonId: String)

    @Query("SELECT DISTINCT assetId FROM photo_detected_faces WHERE manualOverride = 0")
    suspend fun getAutoDetectedFaceAssetIds(): List<String>

    @Query(
        """
        UPDATE photo_detected_faces
        SET assignedPersonId = NULL, manualOverride = -1
        WHERE assignedPersonId = :personId
        """
    )
    suspend fun dismissFacesForPerson(personId: String)

    @Query(
        """
        UPDATE photo_detected_faces
        SET assignedPersonId = NULL, manualOverride = 0
        WHERE manualOverride = 0
        """
    )
    suspend fun resetAutoAssignments()

    @Query("DELETE FROM photo_detected_faces")
    suspend fun clearAllDetectedFaces()

    // ---- Rejections ("Not xxx") ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRejections(rejections: List<PhotoPersonRejectionEntity>)

    @Query("SELECT * FROM photo_person_rejections WHERE assetId IN (:assetIds)")
    suspend fun getRejectionsForAssets(assetIds: List<String>): List<PhotoPersonRejectionEntity>

    @Query("SELECT * FROM photo_person_rejections")
    suspend fun getAllRejections(): List<PhotoPersonRejectionEntity>

    @Query("SELECT personId FROM photo_person_rejections WHERE assetId = :assetId")
    suspend fun getRejectedPersonIdsForAsset(assetId: String): List<String>

    @Query("DELETE FROM photo_person_rejections WHERE personId = :personId AND assetId = :assetId")
    suspend fun deleteRejection(personId: String, assetId: String)

    @Query("DELETE FROM photo_person_rejections")
    suspend fun clearAllRejections()

    // ---- OCR ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOcrText(entity: PhotoOcrTextEntity)

    @Query("SELECT * FROM photo_ocr_text WHERE assetId = :assetId LIMIT 1")
    suspend fun getOcrForAsset(assetId: String): PhotoOcrTextEntity?

    @Query("SELECT * FROM photo_ocr_text WHERE assetId = :assetId LIMIT 1")
    fun observeOcrForAsset(assetId: String): Flow<PhotoOcrTextEntity?>

    @Query(
        """
        SELECT o.assetId FROM photo_ocr_text o
        INNER JOIN photo_assets p ON p.id = o.assetId
        WHERE p.isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND p.mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND p.mediaType = 'VIDEO'))
          AND o.recognizedText LIKE '%' || :token1 || '%'
        ORDER BY p.assetDate DESC, p.id ASC
        LIMIT :limit
        """
    )
    suspend fun searchOcrAssetIds(token1: String, mediaFilter: String, limit: Int): List<String>

    @Query("SELECT o.assetId, o.recognizedText FROM photo_ocr_text o INNER JOIN photo_assets p ON p.id = o.assetId WHERE p.isHidden = 0 AND o.recognizedText != '' ORDER BY p.assetDate DESC LIMIT :limit")
    suspend fun getAllNonEmptyOcrTexts(limit: Int): List<PhotoOcrSnippetRow>

    @Query("DELETE FROM photo_ocr_text")
    suspend fun clearAllOcrText()

    @Query("DELETE FROM photo_ai_state")
    suspend fun clearAllAiState()

    @Transaction
    suspend fun clearAllAiTables() {
        clearAllAiState()
        clearAllDetectedFaces()
        clearAllOcrText()
        clearAllRejections()
    }
}

data class PhotoOcrSnippetRow(
    val assetId: String,
    val recognizedText: String
)
