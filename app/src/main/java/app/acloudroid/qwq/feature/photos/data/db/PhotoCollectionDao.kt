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

    @Query("DELETE FROM photo_persons WHERE id IN (:ids)")
    suspend fun deletePersonsByIds(ids: List<String>)

    @Query(
        """
        SELECT per.*,
            (
                SELECT COUNT(DISTINCT pa.assetId)
                FROM photo_person_assets pa
                INNER JOIN photo_assets p ON p.id = pa.assetId
                WHERE p.isHidden = 0
                  AND (pa.personId = per.id OR pa.personId IN (SELECT alias.id FROM photo_persons alias WHERE alias.mergeTargetId = per.id))
            ) AS photoCount
        FROM photo_persons per
        WHERE per.verifiedType = 1 AND per.mergeTargetId IS NULL
          AND (TRIM(per.displayName) != '' OR TRIM(per.fullName) != '')
        ORDER BY photoCount DESC, per.manualSortOrder ASC, per.displayName ASC
        """
    )
    fun observeVerifiedPeopleWithStats(): Flow<List<PersonWithStats>>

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

    @Query("DELETE FROM photo_person_assets WHERE assetId IN (:assetIds)")
    suspend fun deletePersonLinksForAssets(assetIds: List<String>)

    @Query(
        """
        SELECT DISTINCT p.* FROM photo_assets p
        INNER JOIN photo_person_assets pa ON p.id = pa.assetId
        WHERE p.isHidden = 0
          AND (pa.personId = :personId OR pa.personId IN (SELECT alias.id FROM photo_persons alias WHERE alias.mergeTargetId = :personId))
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
}
