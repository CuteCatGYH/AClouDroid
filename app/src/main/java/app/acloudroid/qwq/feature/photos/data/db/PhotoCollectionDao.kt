package app.acloudroid.qwq.feature.photos.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class AlbumWithStats(
    @Embedded val album: PhotoAlbumEntity,
    @ColumnInfo(name = "itemCount") val itemCount: Int,
    @ColumnInfo(name = "resolvedCoverMasterId") val resolvedCoverMasterId: String?,
    @ColumnInfo(name = "resolvedCoverThumbUrl") val resolvedCoverThumbUrl: String?,
    @ColumnInfo(name = "resolvedCoverUrlFetchedAt") val resolvedCoverUrlFetchedAt: Long,
    @ColumnInfo(name = "resolvedCoverSessionGen") val resolvedCoverSessionGen: Int
)

data class PersonWithStats(
    @Embedded val person: PhotoPersonEntity,
    @ColumnInfo(name = "photoCount") val photoCount: Int
)

data class MemoryWithCover(
    @Embedded val memory: PhotoMemoryEntity,
    @ColumnInfo(name = "resolvedCoverMasterId") val resolvedCoverMasterId: String?,
    @ColumnInfo(name = "resolvedCoverThumbUrl") val resolvedCoverThumbUrl: String?,
    @ColumnInfo(name = "resolvedCoverUrlFetchedAt") val resolvedCoverUrlFetchedAt: Long,
    @ColumnInfo(name = "resolvedCoverSessionGen") val resolvedCoverSessionGen: Int
)

data class AlbumRelationCount(
    val albumId: String,
    val itemCount: Int
)

data class PickerAlbumRow(
    val id: String,
    val displayName: String,
    val mediaCount: Int,
    val coverAssetId: String?,
    val latestAssetDate: Long
)

data class PickerPersonRow(
    val id: String,
    val displayName: String,
    val detectionType: Int,
    val mediaCount: Int,
    val coverAssetId: String?
)

data class PickerMemoryRow(
    val id: String,
    val displayName: String,
    val mediaCount: Int,
    val coverAssetId: String?,
    val latestAssetDate: Long
)

@Dao
interface PhotoCollectionDao {

    // ---- Albums & folders ----

    @Query(
        """
        SELECT a.*,
            CASE
                WHEN (SELECT COUNT(*) FROM photo_album_relations r WHERE r.albumId = a.id) > 0
                THEN (SELECT COUNT(*) FROM photo_album_relations r WHERE r.albumId = a.id)
                ELSE a.cachedItemCount
            END AS itemCount,
            COALESCE(
                (SELECT p.masterId FROM photo_album_relations r
                 INNER JOIN photo_assets p ON p.id = r.assetId
                 WHERE r.albumId = a.id AND p.isHidden = 0
                 ORDER BY r.isKeyAsset DESC, p.assetDate DESC, p.id ASC LIMIT 1),
                a.coverMasterId
            ) AS resolvedCoverMasterId,
            COALESCE(
                (SELECT COALESCE(p.thumbUrl, p.medUrl) FROM photo_album_relations r
                 INNER JOIN photo_assets p ON p.id = r.assetId
                 WHERE r.albumId = a.id AND p.isHidden = 0
                 ORDER BY r.isKeyAsset DESC, p.assetDate DESC, p.id ASC LIMIT 1),
                a.coverThumbUrl
            ) AS resolvedCoverThumbUrl,
            COALESCE(
                (SELECT p.urlFetchedAt FROM photo_album_relations r
                 INNER JOIN photo_assets p ON p.id = r.assetId
                 WHERE r.albumId = a.id AND p.isHidden = 0
                 ORDER BY r.isKeyAsset DESC, p.assetDate DESC, p.id ASC LIMIT 1),
                a.updatedAt
            ) AS resolvedCoverUrlFetchedAt,
            COALESCE(
                (SELECT p.sessionGeneration FROM photo_album_relations r
                 INNER JOIN photo_assets p ON p.id = r.assetId
                 WHERE r.albumId = a.id AND p.isHidden = 0
                 ORDER BY r.isKeyAsset DESC, p.assetDate DESC, p.id ASC LIMIT 1),
                a.coverUrlGen
            ) AS resolvedCoverSessionGen
        FROM photo_albums a
        ORDER BY a.albumType DESC, a.position ASC, a.name ASC
        """
    )
    fun observeAllAlbumsWithStats(): Flow<List<AlbumWithStats>>

    @Query("SELECT * FROM photo_albums ORDER BY albumType DESC, position ASC, name ASC")
    suspend fun getAllAlbums(): List<PhotoAlbumEntity>

    @Query("SELECT * FROM photo_albums WHERE id = :albumId LIMIT 1")
    suspend fun getAlbumById(albumId: String): PhotoAlbumEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlbums(albums: List<PhotoAlbumEntity>)

    @Query("DELETE FROM photo_albums WHERE id IN (:ids)")
    suspend fun deleteAlbumsByIds(ids: List<String>)

    @Query("DELETE FROM photo_albums WHERE id NOT IN (:liveIds)")
    suspend fun deleteAlbumsNotIn(liveIds: List<String>)

    @Query("DELETE FROM photo_albums")
    suspend fun clearAllAlbums()

    @Query(
        """
        UPDATE photo_albums SET
            coverMasterId = COALESCE(:coverMasterId, coverMasterId),
            coverThumbUrl = COALESCE(:coverThumbUrl, coverThumbUrl),
            coverUrlGen = :coverUrlGen,
            cachedItemCount = CASE WHEN :cachedItemCount >= 0 THEN :cachedItemCount ELSE cachedItemCount END,
            updatedAt = :updatedAt
        WHERE id = :albumId
        """
    )
    suspend fun updateAlbumCoverAndCount(
        albumId: String,
        coverMasterId: String?,
        coverThumbUrl: String?,
        coverUrlGen: Int,
        cachedItemCount: Int,
        updatedAt: Long
    )

    @Query("UPDATE photo_albums SET name = :newName, recordChangeTag = COALESCE(:changeTag, recordChangeTag), updatedAt = :updatedAt WHERE id = :albumId")
    suspend fun updateAlbumName(albumId: String, newName: String, changeTag: String?, updatedAt: Long)

    // ---- Album relations ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRelations(relations: List<PhotoAlbumRelationEntity>)

    @Query("DELETE FROM photo_album_relations WHERE relationRecordName IN (:recordNames)")
    suspend fun deleteRelationsByRecordNames(recordNames: List<String>)

    @Query("DELETE FROM photo_album_relations WHERE albumId = :albumId")
    suspend fun deleteRelationsForAlbum(albumId: String)

    @Query("DELETE FROM photo_album_relations WHERE albumId = :albumId AND assetId IN (:assetIds)")
    suspend fun deleteAlbumAssetLinks(albumId: String, assetIds: List<String>)

    @Query("SELECT assetId FROM photo_album_relations WHERE albumId = :albumId")
    suspend fun getAssetIdsInAlbum(albumId: String): List<String>

    @Query(
        """
        SELECT r.albumId AS albumId, COUNT(r.assetId) AS itemCount
        FROM photo_album_relations r
        INNER JOIN photo_assets p ON p.id = r.assetId
        WHERE r.albumId LIKE '__SMART_%'
        GROUP BY r.albumId
        """
    )
    fun observeSmartAlbumRelationCounts(): Flow<List<AlbumRelationCount>>

    @Query(
        """
        SELECT p.* FROM photo_assets p
        INNER JOIN photo_album_relations r ON p.id = r.assetId
        WHERE r.albumId = :albumId AND p.isHidden = 0
        ORDER BY p.assetDate DESC, p.id ASC
        """
    )
    fun observeVisiblePhotosInAlbum(albumId: String): Flow<List<PhotoAssetEntity>>

    @Query(
        """
        SELECT p.* FROM photo_assets p
        INNER JOIN photo_album_relations r ON p.id = r.assetId
        WHERE r.albumId = :albumId
        ORDER BY p.assetDate DESC, p.id ASC
        """
    )
    fun observeAllPhotosInAlbumIncludingHidden(albumId: String): Flow<List<PhotoAssetEntity>>

    @Query("DELETE FROM photo_album_relations")
    suspend fun clearAllRelations()

    // ---- People & face links ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPersons(persons: List<PhotoPersonEntity>)

    @Query("SELECT * FROM photo_persons")
    suspend fun getAllPersons(): List<PhotoPersonEntity>

    @Query("SELECT * FROM photo_persons WHERE id = :personId LIMIT 1")
    suspend fun getPersonById(personId: String): PhotoPersonEntity?

    @Query("DELETE FROM photo_persons WHERE sourceKind = 0 AND id IN (:ids)")
    suspend fun deletePersonsByIds(ids: List<String>)

    @Query("UPDATE photo_persons SET displayName = :newName, fullName = :newName, verifiedType = 1 WHERE id = :personId")
    suspend fun updatePersonNameAndVerify(personId: String, newName: String)

    @Query("UPDATE photo_persons SET localAvatarPath = :avatarPath WHERE id = :personId")
    suspend fun updatePersonLocalAvatar(personId: String, avatarPath: String?)

    @Query("UPDATE photo_persons SET localAvatarPath = :newAvatarPath WHERE localAvatarPath = :oldAvatarPath")
    suspend fun replacePersonLocalAvatarPath(oldAvatarPath: String, newAvatarPath: String)

    @Query("UPDATE photo_persons SET mergeTargetId = :targetPersonId, verifiedType = -2 WHERE id = :sourcePersonId")
    suspend fun markPersonMerged(sourcePersonId: String, targetPersonId: String)

    @Query("UPDATE photo_persons SET verifiedType = -3 WHERE id = :personId")
    suspend fun markPersonDismissed(personId: String)

    @Query(
        """
        SELECT per.*,
               COUNT(DISTINCT CASE WHEN p.isHidden = 0 THEN pa.assetId END) AS photoCount
        FROM photo_persons per
        LEFT JOIN photo_persons src ON src.id = per.id OR src.mergeTargetId = per.id
        LEFT JOIN photo_person_assets pa ON pa.personId = src.id
        LEFT JOIN photo_assets p ON p.id = pa.assetId
        WHERE per.verifiedType = 1 AND per.mergeTargetId IS NULL
          AND (TRIM(per.displayName) != '' OR TRIM(per.fullName) != '')
        GROUP BY per.id
        ORDER BY photoCount DESC, per.manualSortOrder ASC, per.displayName ASC
        """
    )
    fun observeVerifiedPeopleWithStats(): Flow<List<PersonWithStats>>

    @Query(
        """
        SELECT per.*,
               COUNT(DISTINCT pa.assetId) AS photoCount
        FROM photo_person_assets pa
        INNER JOIN photo_persons src ON src.id = pa.personId
        INNER JOIN photo_persons per ON per.id = COALESCE(src.mergeTargetId, src.id)
        INNER JOIN photo_assets p ON p.id = pa.assetId
        WHERE p.isHidden = 0
          AND per.sourceKind = 1 AND per.verifiedType = 0 AND per.mergeTargetId IS NULL
        GROUP BY per.id
        HAVING photoCount > 0
        ORDER BY photoCount DESC, per.manualSortOrder ASC, per.id ASC
        """
    )
    fun observeUnnamedLocalPeopleWithStats(): Flow<List<PersonWithStats>>

    @Query("SELECT * FROM photo_persons WHERE sourceKind = 0 AND faceCropId IS NOT NULL")
    suspend fun getCloudPersonsWithCrop(): List<PhotoPersonEntity>

    @Query("DELETE FROM photo_persons WHERE sourceKind = 1")
    suspend fun clearAllLocalAiPersons()

    @Query(
        """
        DELETE FROM photo_persons
        WHERE sourceKind = 1
          AND verifiedType = 0
          AND mergeTargetId IS NULL
          AND id NOT IN (SELECT DISTINCT personId FROM photo_person_assets)
        """
    )
    suspend fun deleteEmptyUnverifiedLocalPersons()

    @Query("DELETE FROM photo_person_assets WHERE sourceKind = 1")
    suspend fun clearAllLocalAiPersonAssets()

    @Query("SELECT * FROM photo_person_assets WHERE sourceKind = 0 AND assetId IN (:assetIds)")
    suspend fun getCloudLinksForAssets(assetIds: List<String>): List<PhotoPersonAssetEntity>

    @Query(
        """
        UPDATE photo_person_assets
        SET personId = :targetPersonId
        WHERE personId = :sourcePersonId AND sourceKind = 1
          AND assetId NOT IN (SELECT assetId FROM photo_person_assets WHERE personId = :targetPersonId)
        """
    )
    suspend fun migrateAutoPersonLinks(sourcePersonId: String, targetPersonId: String)

    @Query("DELETE FROM photo_person_assets WHERE personId = :personId AND sourceKind = 1")
    suspend fun deleteAutoLinksForPerson(personId: String)

    @Query(
        """
        DELETE FROM photo_person_assets
        WHERE sourceKind = 1 AND assetId = :assetId
          AND personId NOT IN (
              SELECT assignedPersonId FROM photo_detected_faces
              WHERE assetId = :assetId AND manualOverride IN (1, 2, -2) AND assignedPersonId IS NOT NULL
          )
        """
    )
    suspend fun deleteAutoLinksForAssetUnlessManualLocked(assetId: String)

    @Query(
        """
        UPDATE photo_persons
        SET faceCropId = COALESCE(:faceCropId, faceCropId),
            faceCropUrl = :faceCropUrl,
            faceCropUpdatedAt = :updatedAt
        WHERE id = :personId
        """
    )
    suspend fun updatePersonFaceCrop(personId: String, faceCropId: String?, faceCropUrl: String?, updatedAt: Long)

    @Query("SELECT * FROM photo_persons WHERE verifiedType = 1 AND faceCropId IS NOT NULL")
    suspend fun getVerifiedPersonsWithCrop(): List<PhotoPersonEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPersonAssetLinks(links: List<PhotoPersonAssetEntity>)

    @Query("DELETE FROM photo_person_assets WHERE sourceKind = 0 AND assetId IN (:assetIds)")
    suspend fun deletePersonLinksForAssets(assetIds: List<String>)

    @Query("DELETE FROM photo_person_assets WHERE personId = :personId AND assetId = :assetId")
    suspend fun deletePersonAssetLink(personId: String, assetId: String)

    @Query("DELETE FROM photo_person_assets WHERE sourceKind = 1 AND personId = :personId")
    suspend fun deleteLocalLinksForPerson(personId: String)

    @Query("UPDATE OR IGNORE photo_person_assets SET personId = :targetPersonId WHERE personId = :sourcePersonId")
    suspend fun migratePersonLinks(sourcePersonId: String, targetPersonId: String)

    @Query("DELETE FROM photo_person_assets WHERE personId = :personId")
    suspend fun deleteAllLinksForPerson(personId: String)

    @Query("DELETE FROM photo_persons WHERE id = :personId AND sourceKind = 1")
    suspend fun deleteLocalPersonById(personId: String)

    @Query(
        """
        SELECT DISTINCT p.* FROM photo_assets p
        INNER JOIN photo_person_assets pa ON p.id = pa.assetId
        WHERE p.isHidden = 0
          AND pa.personId IN (
              SELECT :personId
              UNION
              SELECT alias.id FROM photo_persons alias WHERE alias.mergeTargetId = :personId
          )
        ORDER BY p.assetDate DESC, p.id ASC
        """
    )
    fun observePhotosForPerson(personId: String): Flow<List<PhotoAssetEntity>>

    @Query("DELETE FROM photo_persons")
    suspend fun clearAllPersons()

    @Query("DELETE FROM photo_person_assets")
    suspend fun clearAllPersonAssets()

    // ---- Memories ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemories(memories: List<PhotoMemoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemoryAssets(assets: List<PhotoMemoryAssetEntity>)

    @Query("DELETE FROM photo_memory_assets WHERE memoryId IN (:memoryIds)")
    suspend fun deleteMemoryAssetsByMemoryIds(memoryIds: List<String>)

    @Query("DELETE FROM photo_memories WHERE id IN (:ids)")
    suspend fun deleteMemoriesByIds(ids: List<String>)

    @Query(
        """
        SELECT m.*,
            COALESCE(
                (SELECT p.masterId FROM photo_assets p
                 WHERE p.id = COALESCE(NULLIF(m.keyAssetId, ''), (SELECT ma.assetId FROM photo_memory_assets ma WHERE ma.memoryId = m.id ORDER BY ma.isKeyAsset DESC, ma.position ASC LIMIT 1))
                 LIMIT 1),
                (SELECT ma.masterId FROM photo_memory_assets ma
                 WHERE ma.memoryId = m.id AND ma.masterId != ''
                 ORDER BY ma.isKeyAsset DESC, ma.position ASC LIMIT 1)
            ) AS resolvedCoverMasterId,
            (SELECT COALESCE(p.medUrl, p.thumbUrl) FROM photo_assets p
             WHERE p.id = COALESCE(NULLIF(m.keyAssetId, ''), (SELECT ma.assetId FROM photo_memory_assets ma WHERE ma.memoryId = m.id ORDER BY ma.isKeyAsset DESC, ma.position ASC LIMIT 1))
             LIMIT 1) AS resolvedCoverThumbUrl,
            COALESCE(
                (SELECT p.urlFetchedAt FROM photo_assets p
                 WHERE p.id = COALESCE(NULLIF(m.keyAssetId, ''), (SELECT ma.assetId FROM photo_memory_assets ma WHERE ma.memoryId = m.id ORDER BY ma.isKeyAsset DESC, ma.position ASC LIMIT 1))
                 LIMIT 1),
                0
            ) AS resolvedCoverUrlFetchedAt,
            COALESCE(
                (SELECT p.sessionGeneration FROM photo_assets p
                 WHERE p.id = COALESCE(NULLIF(m.keyAssetId, ''), (SELECT ma.assetId FROM photo_memory_assets ma WHERE ma.memoryId = m.id ORDER BY ma.isKeyAsset DESC, ma.position ASC LIMIT 1))
                 LIMIT 1),
                -1
            ) AS resolvedCoverSessionGen
        FROM photo_memories m
        WHERE m.isRejected = 0
        ORDER BY m.createDate DESC, m.score DESC
        """
    )
    fun observeMemoriesWithCover(): Flow<List<MemoryWithCover>>

    @Query("SELECT * FROM photo_memories WHERE id = :memoryId LIMIT 1")
    suspend fun getMemoryById(memoryId: String): PhotoMemoryEntity?

    @Query("SELECT * FROM photo_memory_assets WHERE memoryId = :memoryId ORDER BY position ASC")
    suspend fun getMemoryAssetRefs(memoryId: String): List<PhotoMemoryAssetEntity>

    @Query(
        """
        SELECT p.* FROM photo_assets p
        INNER JOIN photo_memory_assets ma ON p.id = ma.assetId
        WHERE ma.memoryId = :memoryId AND p.isHidden = 0
        ORDER BY ma.position ASC
        """
    )
    fun observeMemoryPhotos(memoryId: String): Flow<List<PhotoAssetEntity>>

    @Query("DELETE FROM photo_memories")
    suspend fun clearAllMemories()

    @Query("DELETE FROM photo_memory_assets")
    suspend fun clearAllMemoryAssets()

    @Transaction
    suspend fun replaceAlbumRelations(albumId: String, relations: List<PhotoAlbumRelationEntity>) {
        deleteRelationsForAlbum(albumId)
        if (relations.isNotEmpty()) {
            upsertRelations(relations)
        }
    }

    @Transaction
    suspend fun clearAllCollections() {
        clearAllAlbumTables()
        clearAllPersons()
        clearAllPersonAssets()
        clearAllMemories()
        clearAllMemoryAssets()
    }

    @Transaction
    suspend fun clearAllAlbumTables() {
        clearAllRelations()
        clearAllAlbums()
    }

    // ---- System Photo Picker (CloudMediaProvider) queries ----

    @Query(
        """
        SELECT a.id AS id,
               a.name AS displayName,
               COUNT(p.id) AS mediaCount,
               SUBSTR(
                   MAX(
                       printf(
                           '%d%015d',
                           CASE WHEN r.isKeyAsset != 0 THEN 1 ELSE 0 END,
                           MIN(999999999999999, MAX(0, p.assetDate))
                       ) || ':' || p.id
                   ),
                   18
               ) AS coverAssetId,
               COALESCE(MAX(p.assetDate), a.updatedAt) AS latestAssetDate
        FROM photo_albums a
        INNER JOIN photo_album_relations r ON r.albumId = a.id
        INNER JOIN photo_assets p ON p.id = r.assetId
          AND p.isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND p.mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND p.mediaType = 'VIDEO'))
        WHERE a.albumType = 0 AND a.id NOT LIKE '__SMART_%'
        GROUP BY a.id
        HAVING mediaCount > 0 AND coverAssetId != ''
        ORDER BY latestAssetDate DESC, a.position ASC, a.name ASC
        """
    )
    suspend fun getPickerUserAlbums(mediaFilter: String = "ALL"): List<PickerAlbumRow>

    @Query(
        """
        SELECT r.albumId AS id,
               r.albumId AS displayName,
               COUNT(p.id) AS mediaCount,
               SUBSTR(
                   MAX(
                       printf('%015d', MIN(999999999999999, MAX(0, p.assetDate))) || ':' || p.id
                   ),
                   17
               ) AS coverAssetId,
               MAX(p.assetDate) AS latestAssetDate
        FROM photo_album_relations r
        INNER JOIN photo_assets p ON p.id = r.assetId
          AND p.isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND p.mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND p.mediaType = 'VIDEO'))
        WHERE r.albumId LIKE '__SMART_%'
          AND r.albumId NOT IN ('__SMART_FAVORITE__', '__SMART_VIDEO__', '__SMART_HIDDEN__', '__SMART_LIVE__')
        GROUP BY r.albumId
        HAVING mediaCount > 0 AND coverAssetId != ''
        ORDER BY latestAssetDate DESC, r.albumId ASC
        """
    )
    suspend fun getPickerSyncedSmartAlbums(mediaFilter: String = "ALL"): List<PickerAlbumRow>

    @Query(
        """
        SELECT p.* FROM photo_assets p
        INNER JOIN photo_album_relations r ON p.id = r.assetId
        WHERE r.albumId = :albumId
          AND p.isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND p.mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND p.mediaType = 'VIDEO'))
        ORDER BY p.assetDate DESC, p.id ASC
        LIMIT :limit
        """
    )
    suspend fun getPickerAlbumMediaFirst(
        albumId: String,
        mediaFilter: String,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query(
        """
        SELECT p.* FROM photo_assets p
        INNER JOIN photo_album_relations r ON p.id = r.assetId
        WHERE r.albumId = :albumId
          AND p.isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND p.mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND p.mediaType = 'VIDEO'))
          AND (p.assetDate < :lastDate OR (p.assetDate = :lastDate AND p.id > :lastId))
        ORDER BY p.assetDate DESC, p.id ASC
        LIMIT :limit
        """
    )
    suspend fun getPickerAlbumMediaAfter(
        albumId: String,
        mediaFilter: String,
        lastDate: Long,
        lastId: String,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query(
        """
        SELECT per.id AS id,
               COALESCE(NULLIF(TRIM(per.displayName), ''), TRIM(per.fullName)) AS displayName,
               per.detectionType AS detectionType,
               COUNT(DISTINCT p.id) AS mediaCount,
               SUBSTR(
                   MAX(
                       printf('%015d', MIN(999999999999999, MAX(0, p.assetDate))) || ':' || p.id
                   ),
                   17
               ) AS coverAssetId
        FROM photo_person_assets pa
        INNER JOIN photo_persons src ON src.id = pa.personId
        INNER JOIN photo_persons per ON per.id = COALESCE(src.mergeTargetId, src.id)
        INNER JOIN photo_assets p ON p.id = pa.assetId AND p.isHidden = 0
        WHERE per.verifiedType = 1 AND per.mergeTargetId IS NULL
          AND (TRIM(per.displayName) != '' OR TRIM(per.fullName) != '')
        GROUP BY per.id
        HAVING mediaCount > 0 AND coverAssetId != ''
        ORDER BY mediaCount DESC, per.manualSortOrder ASC, displayName ASC
        """
    )
    suspend fun getPickerPeople(): List<PickerPersonRow>

    @Query(
        """
        SELECT DISTINCT p.* FROM photo_assets p
        INNER JOIN photo_person_assets pa ON p.id = pa.assetId
        INNER JOIN photo_persons src ON src.id = pa.personId
        WHERE p.isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND p.mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND p.mediaType = 'VIDEO'))
          AND COALESCE(src.mergeTargetId, src.id) = :personId
        ORDER BY p.assetDate DESC, p.id ASC
        LIMIT :limit
        """
    )
    suspend fun getPickerPersonMediaFirst(
        personId: String,
        mediaFilter: String,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query(
        """
        SELECT DISTINCT p.* FROM photo_assets p
        INNER JOIN photo_person_assets pa ON p.id = pa.assetId
        INNER JOIN photo_persons src ON src.id = pa.personId
        WHERE p.isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND p.mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND p.mediaType = 'VIDEO'))
          AND COALESCE(src.mergeTargetId, src.id) = :personId
          AND (p.assetDate < :lastDate OR (p.assetDate = :lastDate AND p.id > :lastId))
        ORDER BY p.assetDate DESC, p.id ASC
        LIMIT :limit
        """
    )
    suspend fun getPickerPersonMediaAfter(
        personId: String,
        mediaFilter: String,
        lastDate: Long,
        lastId: String,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query(
        """
        SELECT m.id AS id,
               COALESCE(NULLIF(TRIM(m.title), ''), TRIM(m.subtitle)) AS displayName,
               COUNT(p.id) AS mediaCount,
               COALESCE(
                   (SELECT p2.id FROM photo_assets p2 WHERE p2.id = m.keyAssetId AND p2.isHidden = 0 LIMIT 1),
                   SUBSTR(
                       MAX(
                           printf(
                               '%d%015d',
                               CASE WHEN ma.isKeyAsset != 0 THEN 1 ELSE 0 END,
                               MAX(0, 999999999999 - MIN(999999999999, MAX(0, ma.position)))
                           ) || ':' || p.id
                       ),
                       18
                   )
               ) AS coverAssetId,
               COALESCE(MAX(p.assetDate), m.createDate) AS latestAssetDate
        FROM photo_memories m
        INNER JOIN photo_memory_assets ma ON ma.memoryId = m.id
        INNER JOIN photo_assets p ON p.id = ma.assetId AND p.isHidden = 0
        WHERE m.isRejected = 0
          AND (TRIM(m.title) != '' OR TRIM(m.subtitle) != '')
          AND (:query = '' OR m.title LIKE '%' || :query || '%' OR m.subtitle LIKE '%' || :query || '%')
        GROUP BY m.id
        HAVING mediaCount > 0 AND coverAssetId != ''
        ORDER BY m.createDate DESC, m.score DESC
        LIMIT :limit
        """
    )
    suspend fun searchPickerMemories(query: String, limit: Int): List<PickerMemoryRow>

    @Query(
        """
        SELECT p.* FROM photo_assets p
        INNER JOIN photo_memory_assets ma ON p.id = ma.assetId
        WHERE ma.memoryId = :memoryId
          AND p.isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND p.mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND p.mediaType = 'VIDEO'))
        ORDER BY p.assetDate DESC, p.id ASC
        LIMIT :limit
        """
    )
    suspend fun getPickerMemoryMediaFirst(
        memoryId: String,
        mediaFilter: String,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query(
        """
        SELECT p.* FROM photo_assets p
        INNER JOIN photo_memory_assets ma ON p.id = ma.assetId
        WHERE ma.memoryId = :memoryId
          AND p.isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND p.mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND p.mediaType = 'VIDEO'))
          AND (p.assetDate < :lastDate OR (p.assetDate = :lastDate AND p.id > :lastId))
        ORDER BY p.assetDate DESC, p.id ASC
        LIMIT :limit
        """
    )
    suspend fun getPickerMemoryMediaAfter(
        memoryId: String,
        mediaFilter: String,
        lastDate: Long,
        lastId: String,
        limit: Int
    ): List<PhotoAssetEntity>
}
