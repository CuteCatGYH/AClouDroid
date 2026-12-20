package app.acloudroid.qwq.feature.photos.data

import android.util.Log
import androidx.room.withTransaction
import app.acloudroid.qwq.data.lock.DataMutationLock
import app.acloudroid.qwq.feature.photos.data.db.AlbumWithStats
import app.acloudroid.qwq.feature.photos.data.db.MemoryWithCover
import app.acloudroid.qwq.feature.photos.data.db.PersonWithStats
import app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumRelationEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoCollectionDao
import app.acloudroid.qwq.feature.photos.data.db.PhotoDao
import app.acloudroid.qwq.feature.photos.data.db.PhotoMemoryAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMemoryEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonEntity
import app.acloudroid.qwq.feature.photos.data.db.SyncStateDao
import app.acloudroid.qwq.feature.photos.data.db.SyncStateEntity
import app.acloudroid.qwq.provider.ParsedPickerSearch
import app.acloudroid.qwq.provider.PickerMediaFilter
import app.acloudroid.qwq.provider.PickerQueryHelper
import app.acloudroid.qwq.provider.ResolvedSetTarget
import com.getup.icloudcore.Icloudcore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class SmartAlbumType(val remoteKey: String) {
    FAVORITE("FAVORITE"),
    VIDEO("VIDEO"),
    LIVE("LIVE"),
    DEPTH("DEPTH"),
    SCREENSHOT("SCREENSHOT"),
    PANORAMA("PANORAMA"),
    SELFIE("SELFIE"),
    SLOMO("SLOMO"),
    TIMELAPSE("TIMELAPSE"),
    ANIMATED("ANIMATED"),
    HIDDEN("HIDDEN");

    val virtualAlbumId: String
        get() = "${PhotoCollectionsRepo.SMART_ALBUM_PREFIX}${name}__"
}

data class AlbumPageSyncResult(
    val photos: List<PhotoAssetEntity>,
    val continuationMarker: String,
    val hasMore: Boolean
)

data class ScreenshotRepairResult(
    val totalCandidates: Int,
    val patched: Int,
    val alreadyTagged: Int,
    val skipped: Int,
    val failed: Int,
    val errorMsg: String? = null
)

data class CollectionsSyncProgress(
    val pagesFetched: Int,
    val albumsCount: Int,
    val personsCount: Int,
    val memoriesCount: Int
)

enum class PhotoSearchMediaTypeFilter(internal val sqlFilter: PickerMediaFilter) {
    ALL(PickerMediaFilter.ALL),
    IMAGES(PickerMediaFilter.IMAGES),
    VIDEOS(PickerMediaFilter.VIDEOS),
    OCR_TEXT(PickerMediaFilter.ALL)
}

data class PhotoSearchPageResult(
    val photos: List<PhotoAssetEntity>,
    val queryKind: SearchQueryKind,
    val hasMore: Boolean
)

enum class SearchQueryKind {
    EMPTY,
    SHORTCUT,
    DATE,
    TEXT
}

/**
 * Handles CloudKit Photo Albums, Folders, Smart Albums, People/Pets, Memories,
 * and write-backs (favorite toggle + album/folder CRUD + album membership edits).
 */
internal class PhotoCollectionsRepo(
    private val database: PhotoDatabase,
    private val photoDao: PhotoDao,
    private val collectionDao: PhotoCollectionDao,
    private val syncStateDao: SyncStateDao,
    private val dataMutationLock: DataMutationLock,
    private val wipeGeneration: StateFlow<Long>,
    private val currentSessionGeneration: () -> Int,
    private val ensureSession: suspend (Boolean) -> Result<Unit>,
    private val wipeBlockedCheck: () -> Result<Unit>?,
    private val parsePhotoItemsFn: (JSONArray?, MutableSet<String>) -> List<PhotoAssetEntity>,
    private val parseStringArrayFn: (JSONArray?) -> List<String>,
    private val upsertPhotosFn: suspend (List<PhotoAssetEntity>) -> Unit,
    private val purgeDeletedFn: suspend (Set<String>) -> Unit,
    private val refreshMastersFn: suspend (List<String>) -> Result<Map<String, RefreshedUrls>>,
    private val onPickerDataChanged: () -> Unit = {}
) {
    fun observeAllAlbumsWithStats(): Flow<List<AlbumWithStats>> =
        collectionDao.observeAllAlbumsWithStats()

    fun observeAlbumPhotos(albumId: String, includeHidden: Boolean = false): Flow<List<PhotoAssetEntity>> =
        if (includeHidden) {
            collectionDao.observeAllPhotosInAlbumIncludingHidden(albumId)
        } else {
            collectionDao.observeVisiblePhotosInAlbum(albumId)
        }

    fun observeVerifiedPeopleWithStats(): Flow<List<PersonWithStats>> =
        collectionDao.observeVerifiedPeopleWithStats()

    fun observeUnnamedLocalPeopleWithStats(): Flow<List<PersonWithStats>> =
        collectionDao.observeUnnamedLocalPeopleWithStats()

    fun observePersonPhotos(personId: String): Flow<List<PhotoAssetEntity>> =
        collectionDao.observePhotosForPerson(personId)

    fun observeMemoriesWithCover(): Flow<List<MemoryWithCover>> =
        collectionDao.observeMemoriesWithCover()

    fun observeMemoryPhotos(memoryId: String): Flow<List<PhotoAssetEntity>> =
        collectionDao.observeMemoryPhotos(memoryId)

    fun observeFavoritePhotos(): Flow<List<PhotoAssetEntity>> = photoDao.observeFavoritePhotos()

    fun observeMediaTypePhotos(mediaType: String): Flow<List<PhotoAssetEntity>> =
        photoDao.observePhotosByMediaType(mediaType)

    fun observeSmartAlbumRelationCounts(): Flow<List<app.acloudroid.qwq.feature.photos.data.db.AlbumRelationCount>> =
        collectionDao.observeSmartAlbumRelationCounts()

    fun observeFavoriteCount(): Flow<Int> = photoDao.observeFavoriteCount()

    fun observeMediaTypeCount(mediaType: String): Flow<Int> = photoDao.observeMediaTypeCount(mediaType)

    suspend fun getMemoryById(memoryId: String): PhotoMemoryEntity? =
        collectionDao.getMemoryById(memoryId)

    suspend fun getAlbumById(albumId: String): PhotoAlbumEntity? =
        collectionDao.getAlbumById(albumId)

    suspend fun getPersonById(personId: String): PhotoPersonEntity? =
        collectionDao.getPersonById(personId)

    suspend fun getRecentPhotosForPicker(limit: Int = 200): List<PhotoAssetEntity> =
        withContext(Dispatchers.IO) {
            photoDao.getMediaPage(limit, 0)
        }

    private suspend fun executeGoWithAuthRetry(goCall: () -> String): Result<JSONObject> {
        wipeBlockedCheck()?.let { return Result.failure(it.exceptionOrNull()!!) }
        val sessionInit = ensureSession(false)
        if (sessionInit.isFailure) {
            return Result.failure(sessionInit.exceptionOrNull() ?: Exception("会话未就绪"))
        }

        var raw = goCall()
        var err = classifyCoreResponse(raw)
        if (err.kind == CoreErrorKind.AUTH_EXPIRED) {
            val forced = ensureSession(true)
            if (forced.isFailure) {
                return Result.failure(forced.exceptionOrNull() ?: Exception("会话刷新失败"))
            }
            raw = goCall()
            err = classifyCoreResponse(raw)
        }
        if (err.kind != CoreErrorKind.NONE) {
            return Result.failure(CoreFetchFailure(raw, err.kind, Exception(err.message.ifBlank { err.kind.name })))
        }
        return try {
            Result.success(JSONObject(raw))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Fast-path fetch of `CPLAlbumByPositionLive` so Albums & Folders render immediately (<1s)
     * without waiting for a full 200-page `records/changes` walk.
     */
    suspend fun syncAlbumsList(): Result<List<PhotoAlbumEntity>> = withContext(Dispatchers.IO) {
        val jsonRes = executeGoWithAuthRetry { Icloudcore.fetchPhotoAlbums() }
        if (jsonRes.isFailure) return@withContext Result.failure(jsonRes.exceptionOrNull()!!)
        val json = jsonRes.getOrThrow()

        val albumsArr = json.optJSONArray("albums")
        val existingById = collectionDao.getAllAlbums().associateBy { it.id }
        val parsed = parseAlbumsArray(albumsArr, existingById)
        val liveIds = parsed.map { it.id }

        database.withTransaction {
            if (parsed.isNotEmpty()) {
                collectionDao.upsertAlbums(parsed)
            }
            if (liveIds.isNotEmpty()) {
                val liveSet = liveIds.toHashSet()
                val staleIds = existingById.keys.filter { it !in liveSet }
                staleIds.chunked(500).forEach { chunk ->
                    collectionDao.deleteAlbumsByIds(chunk)
                }
            } else {
                collectionDao.clearAllAlbumTables()
            }
        }
        Result.success(parsed)
    }

    /**
     * Fetches one page (or first/next page) of an album via `CPLContainerRelationLiveByAssetDate`
     * and hydrates cover/itemCount + `photo_assets` + `photo_album_relations`.
     */
    suspend fun syncAlbumAssetsPage(
        albumId: String,
        continuationMarker: String? = null,
        limit: Int = 100
    ): Result<AlbumPageSyncResult> = withContext(Dispatchers.IO) {
        val jsonRes = executeGoWithAuthRetry {
            Icloudcore.fetchAlbumAssets(albumId, continuationMarker.orEmpty(), limit.toLong())
        }
        if (jsonRes.isFailure) return@withContext Result.failure(jsonRes.exceptionOrNull()!!)
        val json = jsonRes.getOrThrow()

        val (photos, trashedIds) = ingestPhotoPageRecords(json)
        val rels = parseRelationsArray(json.optJSONArray("relations"))
        val nextMarker = json.optString("continuationMarker", "")
        val hasMore = json.optBoolean("hasMore", false) && nextMarker.isNotBlank()

        database.withTransaction {
            if (continuationMarker.isNullOrBlank() && !hasMore) {
                collectionDao.replaceAlbumRelations(albumId, rels)
            } else if (rels.isNotEmpty()) {
                collectionDao.upsertRelations(rels)
            }
            if (trashedIds.isNotEmpty()) {
                collectionDao.deleteAlbumAssetLinks(albumId, trashedIds.toList())
            }
            if (continuationMarker.isNullOrBlank()) {
                val keyAssetId = rels.firstOrNull { it.isKeyAsset }?.assetId ?: rels.firstOrNull()?.assetId
                val coverPhoto = photos.firstOrNull { it.id == keyAssetId } ?: photos.firstOrNull()
                val newCount = if (!hasMore) rels.size else -1
                collectionDao.updateAlbumCoverAndCount(
                    albumId = albumId,
                    coverMasterId = coverPhoto?.masterId,
                    coverThumbUrl = coverPhoto?.thumbUrl ?: coverPhoto?.medUrl,
                    coverUrlGen = currentSessionGeneration(),
                    cachedItemCount = newCount,
                    updatedAt = System.currentTimeMillis()
                )
            }
        }

        Result.success(AlbumPageSyncResult(photos, nextMarker, hasMore))
    }

    /**
     * Fetches one page of a smart album (`FAVORITE`, `SCREENSHOT`, `PANORAMA`, `SELFIE`, `SLOMO`,
     * `TIMELAPSE`, `ANIMATED`, `VIDEO`, `LIVE`, `HIDDEN`) and persists it immediately so the UI
     * renders photos after the very first round trip while supporting cursor pagination via [AlbumPageSyncResult].
     */
    suspend fun syncSmartAlbumPage(
        type: SmartAlbumType,
        continuationMarker: String? = null,
        limit: Int = 200
    ): Result<AlbumPageSyncResult> = withContext(Dispatchers.IO) {
        val virtualId = type.virtualAlbumId
        val startWipe = wipeGeneration.value
        val jsonRes = executeGoWithAuthRetry {
            Icloudcore.fetchSmartAlbumPage(type.remoteKey, continuationMarker.orEmpty(), limit.toLong())
        }
        if (jsonRes.isFailure) {
            val err = jsonRes.exceptionOrNull()!!
            Log.w(TAG, "syncSmartAlbumPage($type) failed: ${err.message}")
            return@withContext Result.failure(err)
        }
        if (wipeGeneration.value != startWipe) {
            return@withContext Result.failure(Exception("Aborted due to logout"))
        }

        val json = jsonRes.getOrThrow()
        val (photos, trashedIds) = ingestPhotoPageRecords(json)
        val next = json.optString("continuationMarker", "")
        val hasMore = json.optBoolean("hasMore", false) && next.isNotBlank() && next != continuationMarker.orEmpty()
        Log.i(TAG, "syncSmartAlbumPage($type) photos=${photos.size} deleted=${trashedIds.size} hasMore=$hasMore")

        if (wipeGeneration.value == startWipe) {
            database.withTransaction {
                val basePos = if (continuationMarker.isNullOrBlank()) {
                    0L
                } else {
                    collectionDao.getAssetIdsInAlbum(virtualId).size.toLong()
                }
                val rels = photos.mapIndexed { idx, p ->
                    PhotoAlbumRelationEntity(
                        albumId = virtualId,
                        assetId = p.id,
                        relationRecordName = "${p.id}-IN-$virtualId",
                        position = basePos + idx
                    )
                }
                if (continuationMarker.isNullOrBlank()) {
                    val keepCachedScreenshots = type == SmartAlbumType.SCREENSHOT &&
                        collectionDao.getAssetIdsInAlbum(virtualId).size > rels.size
                    if (keepCachedScreenshots) {
                        if (rels.isNotEmpty()) collectionDao.upsertRelations(rels)
                    } else {
                        collectionDao.replaceAlbumRelations(virtualId, rels)
                    }
                } else if (rels.isNotEmpty()) {
                    collectionDao.upsertRelations(rels)
                }
                if (trashedIds.isNotEmpty()) {
                    collectionDao.deleteAlbumAssetLinks(virtualId, trashedIds.toList())
                }
            }
            if (photos.isNotEmpty() || trashedIds.isNotEmpty()) {
                onPickerDataChanged()
            }
        }
        Result.success(AlbumPageSyncResult(photos, next, hasMore))
    }

    /**
     * Synchronizes iCloud's authoritative `SCREENSHOT` smart album membership into `__SMART_SCREENSHOT`
     * so on-device AI face/pet detection reliably skips iOS/iPadOS/Android screenshots even when their
     * filenames are `IMG_XXXX.HEIC` rather than `Screenshot_*`.
     *
     * Supports demand-driven streaming via [coverDownToAssetDateMs]: since both `SCREENSHOT` pages and
     * AI pending batches walk newest-first (`assetDate DESC`), indexing only waits for the 1–2 pages
     * needed to cover the current batch's date range instead of blocking upfront on all 45+ pages.
     *
     * Persists a resumable cursor + covered watermark (`"<cursor>|<oldestDateMs>"` or `"COMPLETE"`)
     * in [SYNC_KEY_SCREENSHOTS_AI].
     */
    suspend fun syncScreenshotAssetIdsForAi(
        maxPages: Int = 80,
        coverDownToAssetDateMs: Long? = null,
        refreshHeadIfComplete: Boolean = true,
        onPageProgress: ((cachedTotal: Int) -> Unit)? = null
    ): Result<Set<String>> = withContext(Dispatchers.IO) {
        val virtualId = SmartAlbumType.SCREENSHOT.virtualAlbumId
        val startWipe = wipeGeneration.value
        val existingIds = collectionDao.getAssetIdsInAlbum(virtualId).toMutableSet()
        val storedState = syncStateDao.getSyncState(SYNC_KEY_SCREENSHOTS_AI)
        val storedRaw = storedState?.syncToken.orEmpty()
        val alreadyComplete = storedRaw == SCREENSHOT_SYNC_COMPLETE && existingIds.isNotEmpty()

        val (storedCursor, storedCoveredOldestMs) = parseScreenshotSyncToken(storedRaw)
        if (alreadyComplete && !refreshHeadIfComplete) {
            return@withContext Result.success(existingIds)
        }
        if (
            !alreadyComplete &&
            coverDownToAssetDateMs != null &&
            storedCursor.isNotEmpty() &&
            storedCoveredOldestMs <= coverDownToAssetDateMs &&
            !refreshHeadIfComplete
        ) {
            // Already cached down past the current batch's oldest photo; zero CloudKit calls needed.
            return@withContext Result.success(existingIds)
        }

        // On the first call of a pass when we previously stopped mid-way, do a quick 1-page head check
        // so screenshots captured today are caught immediately, then resume from `storedCursor` if needed.
        var cursor = if (alreadyComplete) "" else storedCursor
        var coveredOldestMs = if (alreadyComplete) Long.MIN_VALUE else storedCoveredOldestMs
        var pagesFetched = 0
        var totalAdded = 0

        if (!alreadyComplete && refreshHeadIfComplete && storedCursor.isNotEmpty()) {
            val headRes = executeGoWithAuthRetry {
                Icloudcore.fetchSmartAlbumPage(SmartAlbumType.SCREENSHOT.remoteKey, "", 200L)
            }
            if (headRes.isSuccess) {
                val headJson = headRes.getOrThrow()
                val (headIds, _) = extractIdsAndOldestDate(headJson)
                val headDeleted = parseStringArrayFn(headJson.optJSONArray("deletedIds"))
                val headNew = headIds.filter { existingIds.add(it) }
                totalAdded += headNew.size
                if (wipeGeneration.value == startWipe && (headNew.isNotEmpty() || headDeleted.isNotEmpty())) {
                    database.withTransaction {
                        if (headNew.isNotEmpty()) {
                            val basePos = (existingIds.size - headNew.size).toLong().coerceAtLeast(0L)
                            collectionDao.upsertRelations(
                                headNew.mapIndexed { idx, assetId ->
                                    PhotoAlbumRelationEntity(
                                        albumId = virtualId,
                                        assetId = assetId,
                                        relationRecordName = "$assetId-IN-$virtualId",
                                        position = basePos + idx
                                    )
                                }
                            )
                        }
                        if (headDeleted.isNotEmpty()) {
                            collectionDao.deleteAlbumAssetLinks(virtualId, headDeleted.toList())
                            existingIds.removeAll(headDeleted)
                        }
                    }
                }
                pagesFetched++
                onPageProgress?.invoke(existingIds.size)
            }
            if (coverDownToAssetDateMs != null && coveredOldestMs <= coverDownToAssetDateMs) {
                return@withContext Result.success(existingIds)
            }
        }

        val pageCap = if (alreadyComplete) 5 else maxPages
        while (pagesFetched < pageCap) {
            currentCoroutineContext().ensureActive()
            if (wipeGeneration.value != startWipe) {
                return@withContext Result.failure(Exception("Aborted due to logout"))
            }
            val jsonRes = executeGoWithAuthRetry {
                Icloudcore.fetchSmartAlbumPage(SmartAlbumType.SCREENSHOT.remoteKey, cursor, 200L)
            }
            if (jsonRes.isFailure) {
                Log.w(TAG, "syncScreenshotAssetIdsForAi page=$pagesFetched failed: ${jsonRes.exceptionOrNull()?.message}")
                break
            }
            val json = jsonRes.getOrThrow()
            val (pageIds, pageOldestDateMs) = extractIdsAndOldestDate(json)
            val deletedIds = parseStringArrayFn(json.optJSONArray("deletedIds"))
            val next = json.optString("continuationMarker", "")
            val hasMore = json.optBoolean("hasMore", false) && next.isNotBlank() && next != cursor

            if (pageOldestDateMs < coveredOldestMs) {
                coveredOldestMs = pageOldestDateMs
            }
            val newlySeen = pageIds.filter { existingIds.add(it) }
            totalAdded += newlySeen.size

            if (wipeGeneration.value == startWipe) {
                database.withTransaction {
                    if (newlySeen.isNotEmpty()) {
                        val basePos = (existingIds.size - newlySeen.size).toLong().coerceAtLeast(0L)
                        val rels = newlySeen.mapIndexed { idx, assetId ->
                            PhotoAlbumRelationEntity(
                                albumId = virtualId,
                                assetId = assetId,
                                relationRecordName = "$assetId-IN-$virtualId",
                                position = basePos + idx
                            )
                        }
                        collectionDao.upsertRelations(rels)
                    }
                    if (deletedIds.isNotEmpty()) {
                        collectionDao.deleteAlbumAssetLinks(virtualId, deletedIds.toList())
                        existingIds.removeAll(deletedIds)
                    }
                    if (!alreadyComplete) {
                        val nextStateToken = if (hasMore) {
                            encodeScreenshotSyncToken(next, coveredOldestMs)
                        } else {
                            SCREENSHOT_SYNC_COMPLETE
                        }
                        syncStateDao.setSyncState(
                            SyncStateEntity(
                                key = SYNC_KEY_SCREENSHOTS_AI,
                                syncToken = nextStateToken,
                                hasMore = hasMore
                            )
                        )
                    }
                }
            }

            pagesFetched++
            onPageProgress?.invoke(existingIds.size)
            if (alreadyComplete && newlySeen.isEmpty()) break
            if (!hasMore) break
            cursor = next
            if (!alreadyComplete && coverDownToAssetDateMs != null && coveredOldestMs <= coverDownToAssetDateMs) {
                break
            }
        }

        Log.i(
            TAG,
            "syncScreenshotAssetIdsForAi pages=$pagesFetched added=$totalAdded totalCached=${existingIds.size} " +
                "incremental=$alreadyComplete coveredOldest=$coveredOldestMs targetDate=$coverDownToAssetDateMs"
        )
        Result.success(existingIds)
    }

    private fun extractIdsAndOldestDate(json: JSONObject): Pair<List<String>, Long> {
        val photosArr = json.optJSONArray("photos")
        val pageIds = ArrayList<String>(photosArr?.length() ?: 0)
        var oldestDate = Long.MAX_VALUE
        if (photosArr != null) {
            for (i in 0 until photosArr.length()) {
                val obj = photosArr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isNotEmpty()) pageIds.add(id)
                val d = obj.optLong("assetDate", 0L)
                if (d > 0L && d < oldestDate) oldestDate = d
            }
        }
        return pageIds to oldestDate
    }

    private fun parseScreenshotSyncToken(raw: String): Pair<String, Long> {
        if (raw.isBlank() || raw == SCREENSHOT_SYNC_COMPLETE) return "" to Long.MAX_VALUE
        val sep = raw.lastIndexOf('|')
        if (sep <= 0) return raw to Long.MAX_VALUE
        val cursorPart = raw.substring(0, sep)
        val datePart = raw.substring(sep + 1).toLongOrNull() ?: Long.MAX_VALUE
        return cursorPart to datePart
    }

    private fun encodeScreenshotSyncToken(cursor: String, coveredOldestMs: Long): String =
        if (coveredOldestMs == Long.MAX_VALUE) cursor else "$cursor|$coveredOldestMs"

    private suspend fun ingestPhotoPageRecords(json: JSONObject): Pair<List<PhotoAssetEntity>, Set<String>> {
        val trashedIds = mutableSetOf<String>()
        val photosArr = json.optJSONArray("photos")
        val photos = parsePhotoItemsFn(photosArr, trashedIds)
        val extraDeleted = parseStringArrayFn(json.optJSONArray("deletedIds"))
        trashedIds.addAll(extraDeleted)
        val personLinks = extractPersonLinksFromPhotoArray(photosArr)

        upsertPhotosFn(photos)
        if (trashedIds.isNotEmpty()) purgeDeletedFn(trashedIds)
        upsertAssetFaceLinksBatch(personLinks, emptyList())
        return photos to trashedIds
    }

    /**
     * Walks `records/changes` (or delta from stored `photos_collections` syncToken) to synchronize
     * `CPLAlbum`, `CPLContainerRelation`, `CPLPerson`, `CPLFaceCrop`, `CPLMemory`, and readable
     * `CPLAsset.faces` person-asset links in a single pass.
     */
    suspend fun syncCollections(
        forceFull: Boolean = false,
        onProgress: ((CollectionsSyncProgress) -> Unit)? = null
    ): Result<CollectionsSyncProgress> = withContext(Dispatchers.IO) {
        val startWipe = wipeGeneration.value
        var token = if (forceFull) "" else syncStateDao.getSyncState(SYNC_KEY_COLLECTIONS)?.syncToken.orEmpty()
        var pages = 0
        var totalAlbums = 0
        var totalPersons = 0
        var totalMemories = 0
        var hadAnyMutation = false
        // Buffer face crops across pages because CPLFaceCrop can precede its CPLPerson on records/changes.
        val bestCropByPerson = mutableMapOf<String, Pair<PhotoFaceCropParsed, Long>>()
        val existingAlbums = collectionDao.getAllAlbums().associateBy { it.id }.toMutableMap()
        val existingPersons = collectionDao.getAllPersons().associateBy { it.id }.toMutableMap()
        var moreComing = true

        while (moreComing && pages < MAX_COLLECTIONS_PAGES) {
            currentCoroutineContext().ensureActive()
            if (wipeGeneration.value != startWipe) {
                return@withContext Result.failure(Exception("Aborted due to logout"))
            }

            val res = executeGoWithAuthRetry { Icloudcore.fetchCollectionsChangesPage(token, 200L) }
            if (res.isFailure) {
                val err = res.exceptionOrNull()
                if (err is CoreFetchFailure && err.kind == CoreErrorKind.NOT_FOUND && token.isNotBlank()) {
                    // Expired syncToken -> clear and restart full collections sync once.
                    token = ""
                    syncStateDao.setSyncState(SyncStateEntity(key = SYNC_KEY_COLLECTIONS, syncToken = null))
                    continue
                }
                return@withContext Result.failure(err ?: Exception("Collections sync failed"))
            }

            pages++
            val json = res.getOrThrow()
            val now = System.currentTimeMillis()

            val albums = parseAlbumsArray(json.optJSONArray("albums"), existingAlbums)
            val deletedAlbums = parseStringArrayFn(json.optJSONArray("deletedAlbumIds"))
            val rels = parseRelationsArray(json.optJSONArray("relations"))
            val deletedRels = parseStringArrayFn(json.optJSONArray("deletedRelationIds"))
            val persons = parsePersonsArray(json.optJSONArray("persons"), existingPersons)
            val deletedPersons = parseStringArrayFn(json.optJSONArray("deletedPersonIds"))
            val crops = parseFaceCropsArray(json.optJSONArray("faceCrops"))
            val deletedCrops = parseStringArrayFn(json.optJSONArray("deletedFaceCropIds"))
            val (memories, memoryAssets) = parseMemoriesArray(json.optJSONArray("memories"))
            val deletedMemories = parseStringArrayFn(json.optJSONArray("deletedMemoryIds"))
            val faceLinks = parseAssetFaceLinksArray(json.optJSONArray("assetFaceLinks"))
            val clearedAssetFaces = parseStringArrayFn(json.optJSONArray("clearedAssetFaceIds"))

            for (a in albums) existingAlbums[a.id] = a
            for (d in deletedAlbums) existingAlbums.remove(d)
            for (p in persons) existingPersons[p.id] = p
            for (d in deletedPersons) existingPersons.remove(d)

            for (crop in crops) {
                val existing = bestCropByPerson[crop.personId]
                val rank = if (crop.cropType == 12) 2L else 1L
                if (existing == null || rank >= existing.second) {
                    bestCropByPerson[crop.personId] = crop to rank
                }
            }

            if (wipeGeneration.value != startWipe) {
                return@withContext Result.failure(Exception("Aborted due to logout"))
            }

            val hasMutation = albums.isNotEmpty() || deletedAlbums.isNotEmpty() ||
                rels.isNotEmpty() || deletedRels.isNotEmpty() ||
                persons.isNotEmpty() || deletedPersons.isNotEmpty() ||
                crops.isNotEmpty() || deletedCrops.isNotEmpty() ||
                memories.isNotEmpty() || deletedMemories.isNotEmpty() ||
                faceLinks.isNotEmpty() || clearedAssetFaces.isNotEmpty()

            if (hasMutation) {
                hadAnyMutation = true
                database.withTransaction {
                    if (albums.isNotEmpty()) collectionDao.upsertAlbums(albums)
                    if (deletedAlbums.isNotEmpty()) {
                        deletedAlbums.chunked(500).forEach { collectionDao.deleteAlbumsByIds(it) }
                        deletedAlbums.forEach { collectionDao.deleteRelationsForAlbum(it) }
                    }
                    if (rels.isNotEmpty()) collectionDao.upsertRelations(rels)
                    if (deletedRels.isNotEmpty()) {
                        deletedRels.chunked(500).forEach { collectionDao.deleteRelationsByRecordNames(it) }
                    }

                    if (persons.isNotEmpty()) collectionDao.upsertPersons(persons)
                    if (deletedPersons.isNotEmpty()) {
                        deletedPersons.chunked(500).forEach { collectionDao.deletePersonsByIds(it) }
                    }
                    if (deletedCrops.isNotEmpty()) {
                        val affected = existingPersons.values.filter { it.faceCropId in deletedCrops }
                        affected.forEach { p ->
                            collectionDao.updatePersonFaceCrop(p.id, null, null, 0L)
                            existingPersons[p.id] = p.copy(faceCropId = null, faceCropUrl = null, faceCropUpdatedAt = 0L)
                        }
                    }
                    for (crop in crops) {
                        val existingP = existingPersons[crop.personId]
                        if (existingP != null) {
                            collectionDao.updatePersonFaceCrop(crop.personId, crop.id, crop.thumbUrl, now)
                            existingPersons[crop.personId] = existingP.copy(
                                faceCropId = crop.id,
                                faceCropUrl = crop.thumbUrl,
                                faceCropUpdatedAt = now
                            )
                        }
                    }

                    val memIdsToClearAssets = (memories.map { it.id } + deletedMemories).distinct()
                    if (memIdsToClearAssets.isNotEmpty()) {
                        memIdsToClearAssets.chunked(500).forEach { collectionDao.deleteMemoryAssetsByMemoryIds(it) }
                    }
                    if (deletedMemories.isNotEmpty()) {
                        deletedMemories.chunked(500).forEach { collectionDao.deleteMemoriesByIds(it) }
                    }
                    if (memories.isNotEmpty()) collectionDao.upsertMemories(memories)
                    if (memoryAssets.isNotEmpty()) collectionDao.upsertMemoryAssets(memoryAssets)

                    upsertAssetFaceLinksBatch(faceLinks, clearedAssetFaces)
                }
            }

            totalAlbums += albums.size
            totalPersons += persons.size
            totalMemories += memories.size

            val nextToken = json.optString("syncToken", "")
            moreComing = json.optBoolean("moreComing", false) && nextToken.isNotBlank() && nextToken != token
            if (nextToken.isNotBlank() && (hasMutation || !moreComing || pages % 10 == 0)) {
                token = nextToken
                syncStateDao.setSyncState(
                    SyncStateEntity(
                        key = SYNC_KEY_COLLECTIONS,
                        syncToken = token,
                        hasMore = moreComing,
                        lastSyncTime = now
                    )
                )
            } else if (nextToken.isNotBlank()) {
                token = nextToken
            }
            onProgress?.invoke(CollectionsSyncProgress(pages, totalAlbums, totalPersons, totalMemories))
        }

        // Apply buffered face crops (covering crops delivered before their CPLPerson) & flatten merge chains.
        if (wipeGeneration.value == startWipe) {
            finalizePeopleMergeAndCrops(bestCropByPerson)
        }
        if (hadAnyMutation && wipeGeneration.value == startWipe) {
            onPickerDataChanged()
        }

        val summary = CollectionsSyncProgress(pages, totalAlbums, totalPersons, totalMemories)
        Log.i(TAG, "Collections sync finished: $summary")
        Result.success(summary)
    }

    private suspend fun finalizePeopleMergeAndCrops(
        bestCropByPerson: Map<String, Pair<PhotoFaceCropParsed, Long>>
    ) {
        val now = System.currentTimeMillis()
        val all = collectionDao.getAllPersons()
        if (all.isEmpty()) return
        val byId = all.associateBy { it.id }

        // Resolve transitive merge chains: A -> B -> C becomes A -> C so SQL joins are single-hop.
        fun resolveRootTarget(startId: String?): String? {
            var cur = startId?.takeIf { it.isNotBlank() } ?: return null
            val visited = mutableSetOf(cur)
            while (true) {
                val target = byId[cur]?.mergeTargetId?.takeIf { it.isNotBlank() } ?: break
                if (!visited.add(target)) break
                cur = target
            }
            return cur
        }

        val updated = all.mapNotNull { person ->
            val rootTarget = resolveRootTarget(person.mergeTargetId)
            val crop = bestCropByPerson[person.id]?.first
            val targetCrop = crop?.let { it }
            val needsTargetUpdate = rootTarget != person.mergeTargetId
            val needsCropUpdate = targetCrop != null && targetCrop.id != person.faceCropId
            if (!needsTargetUpdate && !needsCropUpdate) return@mapNotNull null
            person.copy(
                mergeTargetId = rootTarget,
                faceCropId = targetCrop?.id ?: person.faceCropId,
                faceCropUrl = targetCrop?.thumbUrl ?: person.faceCropUrl,
                faceCropUpdatedAt = if (targetCrop != null) now else person.faceCropUpdatedAt
            )
        }
        if (updated.isNotEmpty()) {
            collectionDao.upsertPersons(updated)
        }
    }

    /**
     * Refreshes 12-minute signed CDN URLs for verified People (`CPLFaceCrop.resFaceCropRes`).
     */
    suspend fun ensureFaceCropUrlsFresh(): Result<Unit> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val verifiedWithCrop = collectionDao.getVerifiedPersonsWithCrop()
        val staleCropIds = verifiedWithCrop
            .filter {
                !it.faceCropId.isNullOrBlank() &&
                    (it.faceCropUrl.isNullOrBlank() || (now - it.faceCropUpdatedAt) > URL_MAX_AGE_MS)
            }
            .mapNotNull { it.faceCropId }

        if (staleCropIds.isEmpty()) return@withContext Result.success(Unit)

        val payload = JSONArray(staleCropIds).toString()
        val res = executeGoWithAuthRetry { Icloudcore.refreshFaceCropUrls(payload) }
        if (res.isFailure) return@withContext Result.failure(res.exceptionOrNull()!!)

        val crops = parseFaceCropsArray(res.getOrThrow().optJSONArray("faceCrops"))
        val refreshTime = System.currentTimeMillis()
        database.withTransaction {
            for (crop in crops) {
                collectionDao.updatePersonFaceCrop(crop.personId, crop.id, crop.thumbUrl, refreshTime)
            }
        }
        Result.success(Unit)
    }

    /**
     * Fetches any missing Memory member photos that were never synced into `photo_assets`,
     * by refreshing URLs for their `CPLMemory.assetList` `masterId`s when clicked into Detail.
     */
    suspend fun hydrateMemoryAssets(memoryId: String): Result<List<PhotoAssetEntity>> = withContext(Dispatchers.IO) {
        val refs = collectionDao.getMemoryAssetRefs(memoryId)
        if (refs.isEmpty()) return@withContext Result.success(emptyList())

        val assetIds = refs.map { it.assetId }
        val existingById = photoDao.getPhotosByIdsChunked(assetIds).associateBy { it.id }
        val missingRefs = refs.filter { !existingById.containsKey(it.assetId) && it.masterId.isNotBlank() }

        if (missingRefs.isNotEmpty()) {
            // Hydrate minimal PhotoAssetEntity placeholders backed by live RefreshAssetUrls so
            // ICloudPhotoInterceptor & PhotoViewer can load Memory photos from older years too.
            val masterIds = missingRefs.map { it.masterId }.distinct()
            val refreshed = refreshMastersFn(masterIds).getOrDefault(emptyMap())
            val now = System.currentTimeMillis()
            val gen = currentSessionGeneration()
            val placeholders = missingRefs.mapNotNull { ref ->
                val urls = refreshed[ref.masterId]
                PhotoAssetEntity(
                    id = ref.assetId,
                    masterId = ref.masterId,
                    filename = "${ref.assetId}.JPG",
                    assetDate = now - (ref.position * 1000L),
                    addedDate = now,
                    isFavorite = false,
                    isHidden = false,
                    duration = 0L,
                    mediaType = "IMAGE",
                    thumbUrl = urls?.thumbUrl,
                    medUrl = urls?.medUrl,
                    originalUrl = urls?.originalUrl,
                    videoComplUrl = urls?.videoComplUrl,
                    videoComplSize = urls?.videoComplSize ?: 0L,
                    urlFetchedAt = now,
                    sessionGeneration = gen,
                    yearMonth = 0 // Deliberately 0 so un-scanned placeholder stays out of main timeline month scan until synced cleanly.
                )
            }
            if (placeholders.isNotEmpty()) {
                upsertPhotosFn(placeholders)
            }
        }

        // Refresh any stale URLs among visible photos in this memory
        val resolved = photoDao.getPhotosByIdsChunked(assetIds)
        val now = System.currentTimeMillis()
        val gen = currentSessionGeneration()
        val staleMasters = resolved.filter {
            it.thumbUrl.isNullOrBlank() || it.sessionGeneration != gen || (now - it.urlFetchedAt) > URL_MAX_AGE_MS
        }.map { it.masterId }.distinct()
        if (staleMasters.isNotEmpty()) {
            refreshMastersFn(staleMasters)
        }
        Result.success(photoDao.getPhotosByIdsChunked(assetIds))
    }

    // ---- Write-backs ----

    suspend fun setPhotoFavorite(photoId: String, targetFavorite: Boolean): Result<PhotoAssetEntity> =
        withContext(Dispatchers.IO) {
            dataMutationLock.withLock {
                val existing = photoDao.getPhotoById(photoId)
                    ?: return@withLock Result.failure(IllegalArgumentException("Photo not found: $photoId"))

                var res = executeGoWithAuthRetry {
                    Icloudcore.setPhotoFavorite(photoId, existing.recordChangeTag.orEmpty(), targetFavorite)
                }
                if (res.isFailure) {
                    val failure = res.exceptionOrNull()
                    if (failure is CoreFetchFailure && failure.kind == CoreErrorKind.CONFLICT) {
                        // Retry once with empty changeTag so Go resolves fresh server tag via lookup.
                        res = executeGoWithAuthRetry { Icloudcore.setPhotoFavorite(photoId, "", targetFavorite) }
                    }
                }
                if (res.isFailure) {
                    return@withLock Result.failure(res.exceptionOrNull()!!)
                }

                val newTag = res.getOrThrow().optString("recordChangeTag", "").ifBlank { existing.recordChangeTag }
                database.withTransaction {
                    photoDao.updateFavoriteState(photoId, targetFavorite, newTag)
                    val favAlbumId = SmartAlbumType.FAVORITE.virtualAlbumId
                    if (targetFavorite) {
                        collectionDao.upsertRelations(
                            listOf(
                                PhotoAlbumRelationEntity(
                                    albumId = favAlbumId,
                                    assetId = photoId,
                                    relationRecordName = "$photoId-IN-$favAlbumId",
                                    position = System.currentTimeMillis()
                                )
                            )
                        )
                    } else {
                        collectionDao.deleteAlbumAssetLinks(favAlbumId, listOf(photoId))
                    }
                }
                val updated = photoDao.getPhotoById(photoId) ?: existing.copy(
                    isFavorite = targetFavorite,
                    recordChangeTag = newTag
                )
                onPickerDataChanged()
                Result.success(updated)
            }
        }

    suspend fun createAlbum(
        name: String,
        parentFolderId: String = "",
        isFolder: Boolean = false
    ): Result<PhotoAlbumEntity> = withContext(Dispatchers.IO) {
        dataMutationLock.withLock {
            val res = executeGoWithAuthRetry {
                Icloudcore.createPhotoAlbum(name.trim(), parentFolderId, isFolder)
            }
            if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)

            val albumObj = res.getOrThrow().optJSONObject("album")
                ?: return@withLock Result.failure(IllegalStateException("Missing album payload"))
            val entity = parseAlbumJson(albumObj, existing = null)
                ?: return@withLock Result.failure(IllegalStateException("Invalid album payload"))

            collectionDao.upsertAlbums(listOf(entity))
            onPickerDataChanged()
            Result.success(entity)
        }
    }

    suspend fun renameAlbum(albumId: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        dataMutationLock.withLock {
            val trimmed = newName.trim()
            if (trimmed.isEmpty()) return@withLock Result.failure(IllegalArgumentException("Empty album name"))
            val existing = collectionDao.getAlbumById(albumId)

            var res = executeGoWithAuthRetry {
                Icloudcore.renamePhotoAlbum(albumId, existing?.recordChangeTag.orEmpty(), trimmed)
            }
            if (res.isFailure) {
                val err = res.exceptionOrNull()
                if (err is CoreFetchFailure && err.kind == CoreErrorKind.CONFLICT) {
                    res = executeGoWithAuthRetry { Icloudcore.renamePhotoAlbum(albumId, "", trimmed) }
                }
            }
            if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)

            val newTag = res.getOrThrow().optString("recordChangeTag", "").ifBlank { null }
            collectionDao.updateAlbumName(albumId, trimmed, newTag, System.currentTimeMillis())
            onPickerDataChanged()
            Result.success(Unit)
        }
    }

    suspend fun deleteAlbum(albumId: String): Result<Unit> = withContext(Dispatchers.IO) {
        dataMutationLock.withLock {
            val existing = collectionDao.getAlbumById(albumId)
            var res = executeGoWithAuthRetry {
                Icloudcore.deletePhotoAlbum(albumId, existing?.recordChangeTag.orEmpty())
            }
            if (res.isFailure) {
                val err = res.exceptionOrNull()
                if (err is CoreFetchFailure && err.kind == CoreErrorKind.CONFLICT) {
                    res = executeGoWithAuthRetry { Icloudcore.deletePhotoAlbum(albumId, "") }
                }
            }
            if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)

            database.withTransaction {
                collectionDao.deleteRelationsForAlbum(albumId)
                collectionDao.deleteAlbumsByIds(listOf(albumId))
            }
            onPickerDataChanged()
            Result.success(Unit)
        }
    }

    suspend fun addPhotosToAlbum(albumId: String, assetIds: List<String>): Result<Int> =
        withContext(Dispatchers.IO) {
            if (assetIds.isEmpty()) return@withContext Result.success(0)
            dataMutationLock.withLock {
                val payload = JSONArray(assetIds).toString()
                val res = executeGoWithAuthRetry { Icloudcore.addAssetsToAlbum(albumId, payload) }
                if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)

                val rels = parseRelationsArray(res.getOrThrow().optJSONArray("addedRelations"))
                database.withTransaction {
                    if (rels.isNotEmpty()) {
                        collectionDao.upsertRelations(rels)
                        val remainingCount = collectionDao.getAssetIdsInAlbum(albumId).size
                        collectionDao.updateAlbumCoverAndCount(
                            albumId = albumId,
                            coverMasterId = null,
                            coverThumbUrl = null,
                            coverUrlGen = currentSessionGeneration(),
                            cachedItemCount = remainingCount,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                }
                if (rels.isNotEmpty()) {
                    onPickerDataChanged()
                }
                Result.success(rels.size)
            }
        }

    suspend fun removePhotosFromAlbum(albumId: String, assetIds: List<String>): Result<Int> =
        withContext(Dispatchers.IO) {
            if (assetIds.isEmpty()) return@withContext Result.success(0)
            dataMutationLock.withLock {
                val payload = JSONArray(assetIds).toString()
                val res = executeGoWithAuthRetry { Icloudcore.removeAssetsFromAlbum(albumId, payload) }
                if (res.isFailure) return@withLock Result.failure(res.exceptionOrNull()!!)

                val removedIds = parseStringArrayFn(res.getOrThrow().optJSONArray("removedIds"))
                database.withTransaction {
                    if (removedIds.isNotEmpty()) {
                        collectionDao.deleteAlbumAssetLinks(albumId, removedIds)
                        val remainingIds = collectionDao.getAssetIdsInAlbum(albumId)
                        collectionDao.updateAlbumCoverAndCount(
                            albumId = albumId,
                            coverMasterId = null,
                            coverThumbUrl = null,
                            coverUrlGen = currentSessionGeneration(),
                            cachedItemCount = remainingIds.size,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                }
                if (removedIds.isNotEmpty()) {
                    onPickerDataChanged()
                }
                Result.success(removedIds.size)
            }
        }

    /**
     * Queries local synced photos/videos inside the app using the same multi-dimensional engine
     * as [app.acloudroid.qwq.provider.ICloudMediaProvider] (smart shortcuts, date ranges, and
     * filename/album/memory/person matching) with keyset pagination.
     */
    suspend fun searchInAppPhotosPage(
        rawQuery: String,
        typeFilter: PhotoSearchMediaTypeFilter = PhotoSearchMediaTypeFilter.ALL,
        after: Pair<Long, String>? = null,
        limit: Int = 180
    ): PhotoSearchPageResult = withContext(Dispatchers.IO) {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) {
            return@withContext PhotoSearchPageResult(emptyList(), SearchQueryKind.EMPTY, hasMore = false)
        }
        val sqlCode = typeFilter.sqlFilter.sqlCode
        val pageLimit = limit.coerceIn(1, 500)
        when (val parsed = PickerQueryHelper.parseSearchQuery(trimmed)) {
            is ParsedPickerSearch.MediaSetShortcut -> {
                val target = PickerQueryHelper.resolveSetTarget(parsed.mediaSetId)
                var rows = querySearchTargetPage(target, typeFilter, after, pageLimit)
                if (after == null && rows.isEmpty() && target is ResolvedSetTarget.AlbumOrSmart) {
                    val smartType = SmartAlbumType.entries.firstOrNull { it.virtualAlbumId == target.albumId }
                    if (smartType != null) {
                        // Hydrate first page on demand if user searches e.g. "截屏" before opening it in Albums tab.
                        runCatching { syncSmartAlbumPage(smartType, continuationMarker = null, limit = pageLimit) }
                        rows = querySearchTargetPage(target, typeFilter, null, pageLimit)
                    }
                }
                PhotoSearchPageResult(
                    photos = rows,
                    queryKind = SearchQueryKind.SHORTCUT,
                    hasMore = rows.size == pageLimit
                )
            }

            is ParsedPickerSearch.DateQuery -> {
                val rows = if (after == null) {
                    photoDao.getPickerMediaInDateRangeFirst(sqlCode, parsed.range.startMs, parsed.range.endMs, pageLimit)
                } else {
                    photoDao.getPickerMediaInDateRangeAfter(
                        sqlCode, parsed.range.startMs, parsed.range.endMs, after.first, after.second, pageLimit
                    )
                }
                PhotoSearchPageResult(
                    photos = rows,
                    queryKind = SearchQueryKind.DATE,
                    hasMore = rows.size == pageLimit
                )
            }

            is ParsedPickerSearch.TextQuery -> {
                val rows = if (after == null) {
                    photoDao.searchPickerMediaFirst(sqlCode, parsed.text, pageLimit)
                } else {
                    photoDao.searchPickerMediaAfter(sqlCode, parsed.text, after.first, after.second, pageLimit)
                }
                PhotoSearchPageResult(
                    photos = rows,
                    queryKind = SearchQueryKind.TEXT,
                    hasMore = rows.size == pageLimit
                )
            }
        }
    }

    private suspend fun querySearchTargetPage(
        target: ResolvedSetTarget,
        typeFilter: PhotoSearchMediaTypeFilter,
        after: Pair<Long, String>?,
        limit: Int
    ): List<PhotoAssetEntity> {
        val sqlCode = typeFilter.sqlFilter.sqlCode
        return when (target) {
            is ResolvedSetTarget.Favorite -> if (after == null) {
                photoDao.getPickerMediaFirst(sqlCode, onlyFavorite = 1, onlyLive = 0, limit = limit)
            } else {
                photoDao.getPickerMediaAfter(sqlCode, 1, 0, after.first, after.second, limit)
            }

            is ResolvedSetTarget.Video -> {
                if (typeFilter == PhotoSearchMediaTypeFilter.IMAGES) {
                    emptyList()
                } else if (after == null) {
                    photoDao.getPickerMediaFirst(PickerMediaFilter.VIDEOS.sqlCode, 0, 0, limit)
                } else {
                    photoDao.getPickerMediaAfter(PickerMediaFilter.VIDEOS.sqlCode, 0, 0, after.first, after.second, limit)
                }
            }

            is ResolvedSetTarget.Live -> {
                if (typeFilter == PhotoSearchMediaTypeFilter.VIDEOS) {
                    emptyList()
                } else if (after == null) {
                    photoDao.getPickerMediaFirst(sqlCode, 0, onlyLive = 1, limit = limit)
                } else {
                    photoDao.getPickerMediaAfter(sqlCode, 0, 1, after.first, after.second, limit)
                }
            }

            is ResolvedSetTarget.AlbumOrSmart -> if (after == null) {
                collectionDao.getPickerAlbumMediaFirst(target.albumId, sqlCode, limit)
            } else {
                collectionDao.getPickerAlbumMediaAfter(target.albumId, sqlCode, after.first, after.second, limit)
            }

            is ResolvedSetTarget.Person -> if (after == null) {
                collectionDao.getPickerPersonMediaFirst(target.personId, sqlCode, limit)
            } else {
                collectionDao.getPickerPersonMediaAfter(target.personId, sqlCode, after.first, after.second, limit)
            }

            is ResolvedSetTarget.Memory -> if (after == null) {
                collectionDao.getPickerMemoryMediaFirst(target.memoryId, sqlCode, limit)
            } else {
                collectionDao.getPickerMemoryMediaAfter(target.memoryId, sqlCode, after.first, after.second, limit)
            }

            is ResolvedSetTarget.DateWindow -> if (after == null) {
                photoDao.getPickerMediaInDateRangeFirst(sqlCode, target.startMs, target.endMs, limit)
            } else {
                photoDao.getPickerMediaInDateRangeAfter(sqlCode, target.startMs, target.endMs, after.first, after.second, limit)
            }
        }
    }

    // ---- JSON parsers ----

    private data class PhotoFaceCropParsed(
        val id: String,
        val personId: String,
        val cropType: Int,
        val thumbUrl: String?
    )

    private fun parseAlbumsArray(
        arr: JSONArray?,
        existingById: Map<String, PhotoAlbumEntity>
    ): List<PhotoAlbumEntity> {
        if (arr == null) return emptyList()
        val list = mutableListOf<PhotoAlbumEntity>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            parseAlbumJson(obj, existingById[obj.optString("id")])?.let { list.add(it) }
        }
        return list
    }

    private fun parseAlbumJson(obj: JSONObject, existing: PhotoAlbumEntity?): PhotoAlbumEntity? {
        val id = obj.optString("id", "").trim()
        if (id.isEmpty()) return null
        val name = obj.optString("name", "")
        return PhotoAlbumEntity(
            id = id,
            name = name.ifBlank { existing?.name ?: id },
            albumType = obj.optInt("albumType", 0),
            parentId = obj.optString("parentId", ""),
            position = obj.optLong("position", 0L),
            sortType = obj.optInt("sortType", 0),
            sortAscending = obj.optBoolean("sortAscending", true),
            importedByBundle = obj.optString("importedByBundle", ""),
            recordChangeTag = obj.optString("recordChangeTag").ifBlank { existing?.recordChangeTag },
            coverMasterId = existing?.coverMasterId,
            coverThumbUrl = existing?.coverThumbUrl,
            coverUrlGen = existing?.coverUrlGen ?: 0,
            cachedItemCount = existing?.cachedItemCount ?: 0,
            updatedAt = System.currentTimeMillis()
        )
    }

    private fun parseRelationsArray(arr: JSONArray?): List<PhotoAlbumRelationEntity> {
        if (arr == null) return emptyList()
        val list = mutableListOf<PhotoAlbumRelationEntity>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val albumId = obj.optString("albumId", "").trim()
            val assetId = obj.optString("assetId", "").trim()
            if (albumId.isEmpty() || assetId.isEmpty()) continue
            list.add(
                PhotoAlbumRelationEntity(
                    albumId = albumId,
                    assetId = assetId,
                    relationRecordName = obj.optString("recordName", "$assetId-IN-$albumId"),
                    position = obj.optLong("position", 0L),
                    isKeyAsset = obj.optBoolean("isKeyAsset", false),
                    recordChangeTag = obj.optString("recordChangeTag").ifBlank { null }
                )
            )
        }
        return list
    }

    private fun parsePersonsArray(
        arr: JSONArray?,
        existingById: Map<String, PhotoPersonEntity>
    ): List<PhotoPersonEntity> {
        if (arr == null) return emptyList()
        val list = mutableListOf<PhotoPersonEntity>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            if (id.isEmpty()) continue
            val existing = existingById[id]
            list.add(
                PhotoPersonEntity(
                    id = id,
                    displayName = obj.optString("displayName", ""),
                    fullName = obj.optString("fullName", ""),
                    verifiedType = obj.optInt("verifiedType", 0),
                    detectionType = obj.optInt("detectionType", 0),
                    manualSortOrder = obj.optLong("manualSortOrder", 0L),
                    mergeTargetId = obj.optString("mergeTargetId").ifBlank { null },
                    faceCropId = existing?.faceCropId,
                    faceCropUrl = existing?.faceCropUrl,
                    faceCropUpdatedAt = existing?.faceCropUpdatedAt ?: 0L,
                    recordChangeTag = obj.optString("recordChangeTag").ifBlank { existing?.recordChangeTag },
                    localAvatarPath = existing?.localAvatarPath
                )
            )
        }
        return list
    }

    private fun parseFaceCropsArray(arr: JSONArray?): List<PhotoFaceCropParsed> {
        if (arr == null) return emptyList()
        val list = mutableListOf<PhotoFaceCropParsed>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val personId = obj.optString("personId", "").trim()
            if (id.isEmpty() || personId.isEmpty()) continue
            list.add(
                PhotoFaceCropParsed(
                    id = id,
                    personId = personId,
                    cropType = obj.optInt("cropType", 0),
                    thumbUrl = obj.optString("thumbUrl").ifBlank { null }
                )
            )
        }
        return list
    }

    private fun parseMemoriesArray(
        arr: JSONArray?
    ): Pair<List<PhotoMemoryEntity>, List<PhotoMemoryAssetEntity>> {
        if (arr == null) return emptyList<PhotoMemoryEntity>() to emptyList()
        val memories = mutableListOf<PhotoMemoryEntity>()
        val memAssets = mutableListOf<PhotoMemoryAssetEntity>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            if (id.isEmpty()) continue
            val assetsArr = obj.optJSONArray("assets")
            val assetCount = assetsArr?.length() ?: 0
            memories.add(
                PhotoMemoryEntity(
                    id = id,
                    title = obj.optString("title", ""),
                    subtitle = obj.optString("subtitle", ""),
                    createDate = obj.optLong("createDate", 0L),
                    keyAssetId = obj.optString("keyAssetId").ifBlank { null },
                    storyTitleCategory = obj.optString("storyTitleCategory", ""),
                    storyColorCategory = obj.optString("storyColorCategory", ""),
                    memoryType = obj.optInt("memoryType", 0),
                    subtype = obj.optInt("subtype", 0),
                    score = obj.optDouble("score", 0.0),
                    isFavorite = obj.optBoolean("isFavorite", false),
                    isRejected = obj.optBoolean("isRejected", false),
                    isUserCreated = obj.optBoolean("isUserCreated", false),
                    remappedId = obj.optString("remappedId").ifBlank { null },
                    assetCount = assetCount,
                    recordChangeTag = obj.optString("recordChangeTag").ifBlank { null }
                )
            )
            if (assetsArr != null) {
                for (j in 0 until assetsArr.length()) {
                    val aObj = assetsArr.optJSONObject(j) ?: continue
                    val assetId = aObj.optString("assetId", "").trim()
                    if (assetId.isEmpty()) continue
                    memAssets.add(
                        PhotoMemoryAssetEntity(
                            memoryId = id,
                            assetId = assetId,
                            masterId = aObj.optString("masterId", ""),
                            position = aObj.optInt("position", j),
                            isRepresentative = aObj.optBoolean("isRepresentative", false),
                            isCurated = aObj.optBoolean("isCurated", false),
                            isKeyAsset = aObj.optBoolean("isKeyAsset", false)
                        )
                    )
                }
            }
        }
        return memories to memAssets
    }

    private fun parseAssetFaceLinksArray(arr: JSONArray?): List<Pair<String, List<String>>> {
        if (arr == null) return emptyList()
        val list = mutableListOf<Pair<String, List<String>>>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val assetId = obj.optString("assetId", "").trim()
            val personIds = parseStringArrayFn(obj.optJSONArray("personIds"))
            if (assetId.isNotEmpty() && personIds.isNotEmpty()) {
                list.add(assetId to personIds)
            }
        }
        return list
    }

    private fun extractPersonLinksFromPhotoArray(arr: JSONArray?): List<Pair<String, List<String>>> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Pair<String, List<String>>>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val pIds = parseStringArrayFn(obj.optJSONArray("personIds"))
            if (id.isNotEmpty() && pIds.isNotEmpty()) {
                out.add(id to pIds)
            }
        }
        return out
    }

    private suspend fun upsertAssetFaceLinksBatch(
        links: List<Pair<String, List<String>>>,
        clearedAssetIds: List<String>
    ) {
        val idsToClear = (links.map { it.first } + clearedAssetIds).distinct()
        if (idsToClear.isNotEmpty()) {
            idsToClear.chunked(500).forEach { chunk ->
                collectionDao.deletePersonLinksForAssets(chunk)
            }
        }
        if (links.isNotEmpty()) {
            val rejectionsByAsset = mutableMapOf<String, MutableSet<String>>()
            links.map { it.first }.distinct().chunked(500).forEach { chunk ->
                database.photoAiDao().getRejectionsForAssets(chunk).forEach { r ->
                    rejectionsByAsset.getOrPut(r.assetId) { mutableSetOf() }.add(r.personId)
                }
            }
            val entities = mutableListOf<PhotoPersonAssetEntity>()
            for ((assetId, personIds) in links) {
                val blocked = rejectionsByAsset[assetId]
                for (pid in personIds.distinct()) {
                    if (blocked != null && blocked.contains(pid)) continue
                    entities.add(
                        PhotoPersonAssetEntity(
                            personId = pid,
                            assetId = assetId,
                            sourceKind = app.acloudroid.qwq.feature.photos.data.db.PERSON_SOURCE_CLOUDKIT
                        )
                    )
                }
            }
            if (entities.isNotEmpty()) {
                collectionDao.upsertPersonAssetLinks(entities)
            }
        }
    }

    /**
     * Retroactively backfills `CPLAsset.assetSubtypeV2 = 3` and `CPLMaster.mediaMetaDataEnc`
     * Screenshot markers for historical Android screenshots already in iCloud that are missing
     * from `__SMART_SCREENSHOT__` (e.g. uploaded before ISS-100 or via v0.3.2 `photosupload`).
     */
    suspend fun repairMissedScreenshotTags(
        onlyAppUploaded: Boolean = false,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<ScreenshotRepairResult> = withContext(Dispatchers.IO) {
        wipeBlockedCheck()?.let { blocked ->
            return@withContext Result.failure(blocked.exceptionOrNull() ?: IllegalStateException("Session busy"))
        }
        val sessionOk = ensureSession(false)
        if (sessionOk.isFailure) {
            return@withContext Result.failure(sessionOk.exceptionOrNull() ?: IllegalStateException("No session"))
        }

        val virtualId = SmartAlbumType.SCREENSHOT.virtualAlbumId
        val rawCandidates = if (onlyAppUploaded) {
            photoDao.getAppUploadedScreenshotRepairCandidates(virtualId)
        } else {
            photoDao.getScreenshotRepairCandidates(virtualId)
        }
        val candidates = rawCandidates.filter { c ->
            UploadMediaClassifier.hasScreenshotNamePrefix(c.filename) && !hasCameraExif(c.exifJson)
        }
        if (candidates.isEmpty()) {
            return@withContext Result.success(ScreenshotRepairResult(0, 0, 0, 0, 0))
        }

        val total = candidates.size
        var processed = 0
        var patched = 0
        var alreadyTagged = 0
        var skipped = 0
        var failed = 0
        var firstError: String? = null
        val startWipe = wipeGeneration.value
        val basePos = collectionDao.getAssetIdsInAlbum(virtualId).size.toLong()
        var addedPos = 0L

        onProgress(0, total)
        for (chunk in candidates.chunked(40)) {
            currentCoroutineContext().ensureActive()
            val payload = JSONArray()
            for (c in chunk) {
                payload.put(
                    JSONObject().apply {
                        put("assetId", c.id)
                        put("masterId", c.masterId)
                        put("assetSubtypeV2", UploadMediaClassifier.SUBTYPE_V2_SCREENSHOT)
                        put("isScreenshot", true)
                        if (c.width > 0) put("width", c.width)
                        if (c.height > 0) put("height", c.height)
                        if (c.itemType.isNotBlank()) put("itemType", c.itemType)
                    }
                )
            }

            val raw = Icloudcore.batchPatchAssetSubtype(payload.toString())
            val obj = runCatching { JSONObject(raw) }.getOrNull()
            if (obj == null) {
                failed += chunk.size
                if (firstError == null) firstError = "Invalid response from Go core"
            } else {
                patched += obj.optInt("patched", 0)
                alreadyTagged += obj.optInt("alreadyTagged", 0)
                skipped += obj.optInt("skipped", 0)
                failed += obj.optInt("failed", 0)
                val errMsg = obj.optString("errorMsg", "").takeIf { it.isNotBlank() }
                if (errMsg != null && firstError == null) firstError = errMsg

                val confirmedIds = parseStringArrayFn(obj.optJSONArray("patchedIds")) +
                    parseStringArrayFn(obj.optJSONArray("alreadyTaggedIds"))
                if (confirmedIds.isNotEmpty() && wipeGeneration.value == startWipe) {
                    val rels = confirmedIds.distinct().map { aid ->
                        PhotoAlbumRelationEntity(
                            albumId = virtualId,
                            assetId = aid,
                            relationRecordName = "$aid-IN-$virtualId",
                            position = basePos + (addedPos++)
                        )
                    }
                    collectionDao.upsertRelations(rels)
                }
            }
            processed += chunk.size
            onProgress(processed, total)
        }

        Log.i(
            TAG,
            "repairMissedScreenshotTags done: total=$total patched=$patched already=$alreadyTagged skipped=$skipped failed=$failed err=$firstError"
        )
        Result.success(
            ScreenshotRepairResult(
                totalCandidates = total,
                patched = patched,
                alreadyTagged = alreadyTagged,
                skipped = skipped,
                failed = failed,
                errorMsg = firstError
            )
        )
    }

    private fun hasCameraExif(exifJson: String?): Boolean {
        if (exifJson.isNullOrBlank()) return false
        return runCatching {
            val obj = JSONObject(exifJson)
            obj.optString("make", "").isNotBlank() || obj.optString("model", "").isNotBlank()
        }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "PhotoCollectionsRepo"
        const val SYNC_KEY_COLLECTIONS = "photos_collections"
        const val SYNC_KEY_SCREENSHOTS_AI = "photos_screenshots_ai_index"
        private const val SCREENSHOT_SYNC_COMPLETE = "COMPLETE"
        const val SMART_ALBUM_PREFIX = "__SMART_"
        private const val URL_MAX_AGE_MS = 12L * 60 * 1000L
        private const val MAX_COLLECTIONS_PAGES = 500
    }
}
