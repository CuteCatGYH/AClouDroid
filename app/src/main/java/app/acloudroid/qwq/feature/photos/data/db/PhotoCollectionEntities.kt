package app.acloudroid.qwq.feature.photos.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Cached iCloud user album or folder (`CPLAlbum`).
 * `albumType == 0` is an album, `albumType == 3` is a folder.
 */
@Entity(
    tableName = "photo_albums",
    indices = [
        Index(value = ["parentId"]),
        Index(value = ["position"])
    ]
)
data class PhotoAlbumEntity(
    @PrimaryKey val id: String,
    val name: String,
    val albumType: Int = 0,
    val parentId: String = "",
    val position: Long = 0L,
    val sortType: Int = 0,
    val sortAscending: Boolean = true,
    val importedByBundle: String = "",
    val recordChangeTag: String? = null,
    val coverMasterId: String? = null,
    val coverThumbUrl: String? = null,
    val coverUrlGen: Int = 0,
    val cachedItemCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Membership edge between an album (`CPLAlbum`) and a photo asset (`CPLAsset`),
 * backed either by `CPLContainerRelation` or by a virtual smart-album namespace (`__SMART_*__`).
 */
@Entity(
    tableName = "photo_album_relations",
    primaryKeys = ["albumId", "assetId"],
    indices = [
        Index(value = ["albumId"]),
        Index(value = ["assetId"])
    ]
)
data class PhotoAlbumRelationEntity(
    val albumId: String,
    val assetId: String,
    val relationRecordName: String,
    val position: Long = 0L,
    val isKeyAsset: Boolean = false,
    val recordChangeTag: String? = null
)

const val PERSON_SOURCE_CLOUDKIT = 0
const val PERSON_SOURCE_LOCAL_AI = 1

/**
 * Cached person or pet (`CPLPerson` or locally clustered via on-device AI) + avatar source.
 * `verifiedType == 1` indicates a confirmed/named person; `0` + `sourceKind == 1` indicates a
 * locally discovered unnamed person/pet cluster; `-2` indicates a merged alias pointing to `mergeTargetId`.
 */
@Entity(
    tableName = "photo_persons",
    indices = [
        Index(value = ["verifiedType"]),
        Index(value = ["sourceKind"]),
        Index(value = ["mergeTargetId"])
    ]
)
data class PhotoPersonEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val fullName: String,
    val verifiedType: Int = 0,
    val detectionType: Int = 0,
    val manualSortOrder: Long = 0L,
    val mergeTargetId: String? = null,
    val faceCropId: String? = null,
    val faceCropUrl: String? = null,
    val faceCropUpdatedAt: Long = 0L,
    val recordChangeTag: String? = null,
    val sourceKind: Int = PERSON_SOURCE_CLOUDKIT,
    val localAvatarPath: String? = null
)

/**
 * Face/pet association between [personId] and [assetId].
 * `sourceKind == 0` comes from legacy unencrypted `CPLAsset.faces`;
 * `sourceKind == 1` comes from local on-device AI matching/clustering.
 */
@Entity(
    tableName = "photo_person_assets",
    primaryKeys = ["personId", "assetId"],
    indices = [
        Index(value = ["personId"]),
        Index(value = ["assetId"])
    ]
)
data class PhotoPersonAssetEntity(
    val personId: String,
    val assetId: String,
    val sourceKind: Int = PERSON_SOURCE_CLOUDKIT
)

/**
 * Cached iCloud Memory (`CPLMemory`), decoded from CloudKit `records/changes`.
 */
@Entity(
    tableName = "photo_memories",
    indices = [
        Index(value = ["createDate"])
    ]
)
data class PhotoMemoryEntity(
    @PrimaryKey val id: String,
    val title: String,
    val subtitle: String,
    val createDate: Long = 0L,
    val keyAssetId: String? = null,
    val storyTitleCategory: String = "",
    val storyColorCategory: String = "",
    val memoryType: Int = 0,
    val subtype: Int = 0,
    val score: Double = 0.0,
    val isFavorite: Boolean = false,
    val isRejected: Boolean = false,
    val isUserCreated: Boolean = false,
    val remappedId: String? = null,
    val assetCount: Int = 0,
    val recordChangeTag: String? = null
)

/**
 * Curated asset belonging to a [PhotoMemoryEntity], ordered by [position].
 */
@Entity(
    tableName = "photo_memory_assets",
    primaryKeys = ["memoryId", "assetId"],
    indices = [
        Index(value = ["memoryId"]),
        Index(value = ["assetId"])
    ]
)
data class PhotoMemoryAssetEntity(
    val memoryId: String,
    val assetId: String,
    val masterId: String = "",
    val position: Int = 0,
    val isRepresentative: Boolean = false,
    val isCurated: Boolean = false,
    val isKeyAsset: Boolean = false
)
