package app.acloudroid.qwq.feature.photos.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoDao {

    // P2-016: `assetDate` alone is NOT a stable ordering key — many photos share the same second,
    // so ties resolve non-deterministically and the same row can land in a different position on
    // each query. Adding the unique primary key as a tiebreaker makes the ordering total.
    @Query("SELECT * FROM photo_assets WHERE isHidden = 0 ORDER BY assetDate DESC, id ASC")
    fun getAllPhotos(): Flow<List<PhotoAssetEntity>>

    @Query("SELECT * FROM photo_assets WHERE isHidden = 0 ORDER BY assetDate DESC, id ASC")
    suspend fun getAllPhotosList(): List<PhotoAssetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(photos: List<PhotoAssetEntity>)

    @Query("SELECT DISTINCT yearMonth FROM photo_assets WHERE (id IN (:ids) OR masterId IN (:ids)) AND yearMonth != 0")
    suspend fun getYearMonthsForIds(ids: List<String>): List<Int>

    @androidx.room.Transaction
    suspend fun getYearMonthsForIdsChunked(ids: List<String>): List<Int> {
        if (ids.isEmpty()) return emptyList()
        // Query binds `:ids` twice (`id IN` + `masterId IN`), so keep chunks <= 450 (< 999 SQLite limit).
        return ids.chunked(450).flatMap { getYearMonthsForIds(it) }.distinct()
    }

    @Query("DELETE FROM photo_assets WHERE id IN (:ids) OR masterId IN (:ids)")
    suspend fun deleteByIds(ids: List<String>): Int

    @androidx.room.Transaction
    suspend fun deleteByIdsChunked(ids: List<String>): Int {
        if (ids.isEmpty()) return 0
        return ids.chunked(450).sumOf { deleteByIds(it) }
    }

    @Query("DELETE FROM photo_assets WHERE assetDate <= 0 OR id = masterId")
    suspend fun deleteOrphanRows(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM photo_assets GROUP BY masterId HAVING COUNT(*) > 1)")
    suspend fun hasDuplicateMasterRows(): Boolean

    /**
     * Deletes duplicate rows that share one `masterId`, keeping the oldest.
     *
     * A `CPLMaster.recordName` **is** the MMCS content fingerprint, so two rows pointing at the
     * same master are the same photo. They arise from uploading one file twice: each upload minted
     * a fresh `CPLAsset` record name while CloudKit collapsed the masters, so Apple's clients
     * showed one item and our grid (keyed on the asset record name) showed two.
     *
     * Keep the smallest `id`: rows arrive in `assetDate DESC, id ASC` order, so the earliest id is
     * the one the grid has already been rendering.
     */
    @Query(
        """
        DELETE FROM photo_assets
        WHERE masterId IN (
            SELECT masterId FROM photo_assets GROUP BY masterId HAVING COUNT(*) > 1
        )
        AND id NOT IN (
            SELECT MIN(id) FROM photo_assets GROUP BY masterId
        )
        """
    )
    suspend fun deleteDuplicateMasterRows(): Int

    // ------------------------------------------------------------------------------------
    // Reconciliation (ISS-031)
    // ------------------------------------------------------------------------------------

    /**
     * Just the identity columns, for diffing against the ids CloudKit returned in this walk.
     *
     * Deliberately not `SELECT *`: a 16k-row library would materialise every column of every row
     * (including four URLs each) just to compare two strings.
     */
    @Query("SELECT id, masterId FROM photo_assets")
    suspend fun getAllIdentities(): List<PhotoIdentity>

    /**
     * First page for the system photo picker's cloud sync.
     *
     * ## Why keyset and not OFFSET (ISS-035)
     *
     * `photo_assets` is not frozen while the picker is open: incremental sync, the month scanner
     * and the periodic worker all `upsertAll` / `deleteByIds` on it. `LIMIT n OFFSET m` anchors on
     * a *row number*, so a single inserted or deleted row shifts every later page by one — one row
     * gets skipped (a photo that never appears) and one gets duplicated (the picker drops it as a
     * duplicate `ID`). The picker walks the whole library in pages, so the drift accumulates and is
     * worst exactly where the user notices it: the last pages, i.e. the earliest years.
     *
     * Keyset pagination anchors on `(assetDate, id)` *values* instead, so it is immune to any
     * insert or delete. It also still matches the `(isHidden, assetDate, id)` index.
     *
     * Ordered exactly like [observeMonth] so the picker's incremental sync sees a stable sequence.
     */
    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getMediaPageFirst(limit: Int): List<PhotoAssetEntity>

    /**
     * Next page after the `(lastDate, lastId)` cursor handed out by the previous page.
     *
     * The `id > :lastId` arm is the tiebreaker for the many rows that share one second — without
     * it the page boundary would be non-deterministic and rows could repeat or vanish.
     */
    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0
          AND (assetDate < :lastDate OR (assetDate = :lastDate AND id > :lastId))
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getMediaPageAfter(
        limit: Int,
        lastDate: Long,
        lastId: String
    ): List<PhotoAssetEntity>

    /**
     * Legacy OFFSET page, kept only so a picker holding a pre-keyset token keeps working.
     *
     * `ICloudMediaProvider` encodes the cursor as `"<assetDate>:<id>"`; a bare integer token can
     * only have come from the previous (offset-based) release, because the picker persists page
     * tokens across provider restarts. It is subject to the drift described on [getMediaPageFirst],
     * so it is used for at most one page and never emitted again.
     */
    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun getMediaPage(limit: Int, offset: Int): List<PhotoAssetEntity>

    /**
     * Ids of assets whose stored URL is older than [olderThan], newest first.
     *
     * Used by the system photo picker to renew a whole page of URLs up-front, instead of paying
     * one `/records/lookup` per tile on its first scroll.
     */
    @Query(
        """
        SELECT id, masterId FROM photo_assets
        WHERE isHidden = 0 AND urlFetchedAt < :olderThan
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getStaleUrlAssetIds(olderThan: Long, limit: Int): List<PhotoIdentity>

    /**
     * Deletes only exact asset ids.
     *
     * Distinct from [deleteByIds], which also matches `masterId` and is used when CloudKit has told
     * us a specific record is gone. Reconciliation must be narrower: it has already applied the
     * conservative "master still alive → keep" rule in memory, so widening the SQL again would
     * undo that decision.
     */
    @Query("DELETE FROM photo_assets WHERE id IN (:ids)")
    suspend fun deleteByAssetIds(ids: List<String>): Int

    @Query("DELETE FROM photo_assets")
    suspend fun clearAll()

    @Query("SELECT * FROM photo_assets WHERE id = :id LIMIT 1")
    suspend fun getPhotoById(id: String): PhotoAssetEntity?

    /**
     * All rows sharing one `CPLMaster`.
     *
     * The same underlying media can be exposed by several `CPLAsset` records (edits, re-imports,
     * server-side remaps) — the measured library had 155 such rows. A single-asset lookup with
     * `LIMIT 1` therefore returns an arbitrary member of the group, which is why the refresh paths
     * below work per asset id instead.
     */
    @Query("SELECT * FROM photo_assets WHERE masterId = :masterId")
    suspend fun getPhotosByMasterId(masterId: String): List<PhotoAssetEntity>

    /**
     * Stores freshly minted URLs on exactly one asset.
     *
     * Keyed on `id`, not `masterId`: several assets can share a master, and writing to all of them
     * from one asset's refresh made three different photos share a single signature (and a single
     * `urlFetchedAt`, so the staleness detector could not tell them apart either).
     */
    @Query(
        """
        UPDATE photo_assets
        SET thumbUrl = :thumbUrl, medUrl = :medUrl, originalUrl = :originalUrl,
            videoComplUrl = :videoComplUrl,
            videoComplSize = CASE WHEN :videoComplSize > 0 THEN :videoComplSize ELSE videoComplSize END,
            urlFetchedAt = :fetchedAt,
            sessionGeneration = :sessionGeneration
        WHERE id = :assetId
        """
    )
    suspend fun updateUrls(
        assetId: String,
        thumbUrl: String?,
        medUrl: String?,
        originalUrl: String?,
        videoComplUrl: String?,
        fetchedAt: Long,
        sessionGeneration: Int,
        videoComplSize: Long = 0L
    )

    @Query("SELECT COUNT(*) FROM photo_assets WHERE isHidden = 0")
    fun getCount(): Flow<Int>

    // ------------------------------------------------------------------------------------
    // Month sections (P2-016)
    // ------------------------------------------------------------------------------------

    /**
     * Photos belonging to one month, newest first.
     *
     * Each month is subscribed separately by the UI, so only the months actually on screen are
     * ever materialised — subscribing to the whole library instead would pin every entity in
     * memory for a 16k-item account.
     *
     * `id ASC` is the tiebreaker: many photos share an `assetDate` second, and without a total
     * order the same row can land in a different position on each query (ISS-021).
     */
    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0 AND yearMonth = :yearMonth
        ORDER BY assetDate DESC, id ASC
        """
    )
    fun observeMonth(yearMonth: Int): Flow<List<PhotoAssetEntity>>

    /**
     * Lightweight single-row change detector for a month (24 bytes per emission — never overflows
     * Android's 2 MB [android.database.CursorWindow] even when a month has thousands of rows).
     */
    @Query(
        """
        SELECT COUNT(*) AS count,
               COALESCE(MAX(urlFetchedAt), 0) AS maxUrlFetchedAt,
               COALESCE(MAX(assetDate), 0) AS maxAssetDate
        FROM photo_assets
        WHERE isHidden = 0 AND yearMonth = :yearMonth
        """
    )
    fun observeMonthStamp(yearMonth: Int): Flow<MonthChangeStamp>

    /** Keyset-paginated first chunk of one month (keeps each SQLite CursorWindow well under 2 MB). */
    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0 AND yearMonth = :yearMonth
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getMonthPageFirst(yearMonth: Int, limit: Int): List<PhotoAssetEntity>

    /** Keyset-paginated subsequent chunk of one month using the `(yearMonth, assetDate, id)` index. */
    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0 AND yearMonth = :yearMonth
          AND (assetDate < :lastAssetDate OR (assetDate = :lastAssetDate AND id > :lastId))
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getMonthPageAfter(
        yearMonth: Int,
        lastAssetDate: Long,
        lastId: String,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query("SELECT COUNT(*) FROM photo_assets WHERE isHidden = 0 AND yearMonth = :yearMonth")
    suspend fun countMonth(yearMonth: Int): Int

    /** Picks one random visible library item for the Photos header "Random Memory" Easter egg. */
    @Query("SELECT * FROM photo_assets WHERE isHidden = 0 ORDER BY RANDOM() LIMIT 1")
    suspend fun getRandomPhoto(): PhotoAssetEntity?

    /**
     * Aggregate needed to rebuild one month's index row.
     *
     * Room cannot express an `INSERT ... SELECT` with aggregates, so the caller reads this and
     * then upserts the resulting [PhotoMonthIndexEntity].
     */
    @Query(
        """
        SELECT COUNT(*) AS itemCount, MAX(assetDate) AS firstAssetDate, MIN(assetDate) AS lastAssetDate
        FROM photo_assets
        WHERE isHidden = 0 AND yearMonth = :yearMonth
        """
    )
    suspend fun monthAggregate(yearMonth: Int): MonthAggregate?

    /**
     * The single asset that represents a month: newest by `assetDate`, ties broken by id.
     *
     * This is what the gallery's jump card shows as the month's cover. "Newest" rather than
     * "last day of the month" because they are the same thing for any month that has photos on its
     * final day, and this form is one indexed query instead of two — it also matches the first
     * photo the user sees when they scroll into that month, so the cover is recognisable.
     *
     * Uses the `(yearMonth, assetDate, id)` index added in v4.
     */
    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0 AND yearMonth = :yearMonth
        ORDER BY assetDate DESC, id ASC
        LIMIT 1
        """
    )
    suspend fun newestInMonth(yearMonth: Int): PhotoAssetEntity?

    /** Distinct months currently present, so the index can be rebuilt wholesale after a backfill. */
    @Query("SELECT DISTINCT yearMonth FROM photo_assets WHERE isHidden = 0 AND yearMonth != 0 ORDER BY yearMonth DESC")
    suspend fun distinctYearMonths(): List<Int>

    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0 AND yearMonth = :yearMonth
        ORDER BY assetDate DESC, id ASC
        """
    )
    suspend fun getPhotosInMonth(yearMonth: Int): List<PhotoAssetEntity>

    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0 AND yearMonth = 0
        ORDER BY assetDate DESC, id ASC
        """
    )
    suspend fun getUnbucketedPhotos(): List<PhotoAssetEntity>

    /** Rows written before the v4 migration (and not yet reached by the scanner). */
    @Query("SELECT id, assetDate FROM photo_assets WHERE yearMonth = 0")
    suspend fun getUnbucketed(): List<PhotoIdWithDate>

    @Query("UPDATE photo_assets SET yearMonth = :yearMonth WHERE id = :id")
    suspend fun setYearMonth(id: String, yearMonth: Int)

    @Query("SELECT COUNT(*) FROM photo_assets WHERE yearMonth = 0")
    suspend fun countUnbucketed(): Int

    // ------------------------------------------------------------------------------------
    // EXIF / GPS cache (info panel)
    // ------------------------------------------------------------------------------------

    /**
     * Stores the resolved metadata for one asset.
     *
     * An empty [json] is a legitimate value ("fetched, and the record has none"), which is why
     * the column is nullable and the timestamp, not the payload, is the cache marker.
     */
    @Query(
        "UPDATE photo_assets SET exifJson = :json, exifFetchedAt = :fetchedAt WHERE masterId = :masterId"
    )
    suspend fun setExif(masterId: String, json: String?, fetchedAt: Long)

    /**
     * Reads the cached metadata for one asset without observing it.
     *
     * Returns the entity rather than just the two metadata columns because callers also need
     * `yearMonth`/`assetDate` to render the file-info fallback when metadata is absent.
     */
    @Query("SELECT * FROM photo_assets WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PhotoAssetEntity?

    @Query("SELECT COUNT(*) FROM photo_assets WHERE isHidden = 0")
    suspend fun countActivePhotos(): Int

    @Query("SELECT COALESCE(SUM(size), 0) FROM photo_assets WHERE isHidden = 0")
    suspend fun sumActivePhotosSize(): Long

    @Query("SELECT id, masterId, filename, mediaType, size, assetDate FROM photo_assets WHERE isHidden = 0 ORDER BY assetDate DESC, id ASC LIMIT :limit OFFSET :offset")
    suspend fun getDownloadCandidatesPage(limit: Int, offset: Int): List<PhotoDownloadCandidate>

    @Query("UPDATE photo_assets SET isFavorite = :isFavorite, recordChangeTag = COALESCE(:changeTag, recordChangeTag) WHERE id = :id")
    suspend fun updateFavoriteState(id: String, isFavorite: Boolean, changeTag: String?)

    @Query("SELECT * FROM photo_assets WHERE isHidden = 0 AND isFavorite = 1 ORDER BY assetDate DESC, id ASC")
    fun observeFavoritePhotos(): Flow<List<PhotoAssetEntity>>

    @Query("SELECT * FROM photo_assets WHERE isHidden = 0 AND mediaType = :mediaType ORDER BY assetDate DESC, id ASC")
    fun observePhotosByMediaType(mediaType: String): Flow<List<PhotoAssetEntity>>

    @Query("SELECT COUNT(*) FROM photo_assets WHERE isHidden = 0 AND isFavorite = 1")
    fun observeFavoriteCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photo_assets WHERE isHidden = 0 AND mediaType = :mediaType")
    fun observeMediaTypeCount(mediaType: String): Flow<Int>

    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND mediaType = 'VIDEO'))
          AND (:onlyFavorite = 0 OR isFavorite = 1)
          AND (:onlyLive = 0 OR mediaType = 'LIVE_PHOTO')
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getPickerMediaFirst(
        mediaFilter: String,
        onlyFavorite: Int,
        onlyLive: Int,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND mediaType = 'VIDEO'))
          AND (:onlyFavorite = 0 OR isFavorite = 1)
          AND (:onlyLive = 0 OR mediaType = 'LIVE_PHOTO')
          AND (assetDate < :lastDate OR (assetDate = :lastDate AND id > :lastId))
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getPickerMediaAfter(
        mediaFilter: String,
        onlyFavorite: Int,
        onlyLive: Int,
        lastDate: Long,
        lastId: String,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND mediaType = 'VIDEO'))
          AND assetDate >= :startMs AND assetDate < :endMs
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getPickerMediaInDateRangeFirst(
        mediaFilter: String,
        startMs: Long,
        endMs: Long,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND mediaType = 'VIDEO'))
          AND assetDate >= :startMs AND assetDate < :endMs
          AND (assetDate < :lastDate OR (assetDate = :lastDate AND id > :lastId))
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getPickerMediaInDateRangeAfter(
        mediaFilter: String,
        startMs: Long,
        endMs: Long,
        lastDate: Long,
        lastId: String,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND mediaType = 'VIDEO'))
          AND (
              filename LIKE '%' || :query || '%'
              OR locationSearchText LIKE '%' || :query || '%'
              OR locationSearchText LIKE '%' || REPLACE(:query, ' ', '%') || '%'
              OR id IN (
                  SELECT r.assetId FROM photo_album_relations r
                  INNER JOIN photo_albums a ON a.id = r.albumId
                  WHERE a.albumType = 0 AND a.name LIKE '%' || :query || '%'
              )
              OR id IN (
                  SELECT ma.assetId FROM photo_memory_assets ma
                  INNER JOIN photo_memories m ON m.id = ma.memoryId
                  WHERE m.isRejected = 0 AND (m.title LIKE '%' || :query || '%' OR m.subtitle LIKE '%' || :query || '%')
              )
              OR id IN (
                  SELECT pa.assetId FROM photo_person_assets pa
                  INNER JOIN photo_persons src ON src.id = pa.personId
                  INNER JOIN photo_persons per ON per.id = COALESCE(src.mergeTargetId, src.id)
                  WHERE per.displayName LIKE '%' || :query || '%' OR per.fullName LIKE '%' || :query || '%'
              )
          )
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun searchPickerMediaFirst(
        mediaFilter: String,
        query: String,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query(
        """
        SELECT * FROM photo_assets
        WHERE isHidden = 0
          AND (:mediaFilter = 'ALL'
               OR (:mediaFilter = 'IMAGES' AND mediaType != 'VIDEO')
               OR (:mediaFilter = 'VIDEOS' AND mediaType = 'VIDEO'))
          AND (assetDate < :lastDate OR (assetDate = :lastDate AND id > :lastId))
          AND (
              filename LIKE '%' || :query || '%'
              OR locationSearchText LIKE '%' || :query || '%'
              OR locationSearchText LIKE '%' || REPLACE(:query, ' ', '%') || '%'
              OR id IN (
                  SELECT r.assetId FROM photo_album_relations r
                  INNER JOIN photo_albums a ON a.id = r.albumId
                  WHERE a.albumType = 0 AND a.name LIKE '%' || :query || '%'
              )
              OR id IN (
                  SELECT ma.assetId FROM photo_memory_assets ma
                  INNER JOIN photo_memories m ON m.id = ma.memoryId
                  WHERE m.isRejected = 0 AND (m.title LIKE '%' || :query || '%' OR m.subtitle LIKE '%' || :query || '%')
              )
              OR id IN (
                  SELECT pa.assetId FROM photo_person_assets pa
                  INNER JOIN photo_persons src ON src.id = pa.personId
                  INNER JOIN photo_persons per ON per.id = COALESCE(src.mergeTargetId, src.id)
                  WHERE per.displayName LIKE '%' || :query || '%' OR per.fullName LIKE '%' || :query || '%'
              )
          )
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun searchPickerMediaAfter(
        mediaFilter: String,
        query: String,
        lastDate: Long,
        lastId: String,
        limit: Int
    ): List<PhotoAssetEntity>

    @Query("SELECT COUNT(*) FROM photo_assets WHERE isHidden = 0 AND mediaType = 'LIVE_PHOTO'")
    suspend fun countLivePhotos(): Int

    @Query("SELECT * FROM photo_assets WHERE isHidden = 0 AND mediaType = 'LIVE_PHOTO' ORDER BY assetDate DESC, id ASC LIMIT 1")
    suspend fun getNewestLivePhoto(): PhotoAssetEntity?

    @Query("SELECT * FROM photo_assets WHERE isHidden = 0 AND assetDate >= :startMs AND assetDate < :endMs ORDER BY assetDate DESC, id ASC LIMIT 1")
    suspend fun getNewestAssetInDateRange(startMs: Long, endMs: Long): PhotoAssetEntity?

    @Query("SELECT * FROM photo_assets WHERE id IN (:ids)")
    suspend fun getPhotosByIds(ids: List<String>): List<PhotoAssetEntity>

    @androidx.room.Transaction
    suspend fun getPhotosByIdsChunked(ids: List<String>): List<PhotoAssetEntity> {
        if (ids.isEmpty()) return emptyList()
        return ids.chunked(500).flatMap { getPhotosByIds(it) }
    }

    @Query("SELECT * FROM photo_assets WHERE masterId IN (:masterIds)")
    suspend fun getPhotosByMasterIds(masterIds: List<String>): List<PhotoAssetEntity>

    @Query(
        """
        SELECT p.id, p.masterId, p.filename, p.width, p.height, p.itemType, p.exifJson
        FROM photo_assets p
        WHERE p.isHidden = 0
          AND p.mediaType = 'IMAGE'
          AND (
            LOWER(p.filename) LIKE 'screenshot%'
            OR LOWER(p.filename) LIKE 'screen_shot%'
            OR LOWER(p.filename) LIKE 'screencap%'
            OR p.filename LIKE '截屏%'
            OR p.filename LIKE '截图%'
          )
          AND NOT EXISTS (
            SELECT 1 FROM photo_album_relations r
            WHERE r.assetId = p.id AND r.albumId = :screenshotAlbumId
          )
        ORDER BY p.assetDate DESC, p.id ASC
        """
    )
    suspend fun getScreenshotRepairCandidates(
        screenshotAlbumId: String = "__SMART_SCREENSHOT__"
    ): List<ScreenshotRepairCandidate>

    @Query(
        """
        SELECT DISTINCT p.id, p.masterId, p.filename, p.width, p.height, p.itemType, p.exifJson
        FROM photo_assets p
        INNER JOIN uploaded_fingerprints f ON f.masterId = p.masterId
        WHERE f.masterId != ''
          AND p.isHidden = 0
          AND p.mediaType = 'IMAGE'
          AND (
            LOWER(p.filename) LIKE 'screenshot%'
            OR LOWER(p.filename) LIKE 'screen_shot%'
            OR LOWER(p.filename) LIKE 'screencap%'
            OR p.filename LIKE '截屏%'
            OR p.filename LIKE '截图%'
          )
          AND NOT EXISTS (
            SELECT 1 FROM photo_album_relations r
            WHERE r.assetId = p.id AND r.albumId = :screenshotAlbumId
          )
        ORDER BY p.assetDate DESC, p.id ASC
        """
    )
    suspend fun getAppUploadedScreenshotRepairCandidates(
        screenshotAlbumId: String = "__SMART_SCREENSHOT__"
    ): List<ScreenshotRepairCandidate>

    // ------------------------------------------------------------------------------------
    // Offline geographic location indexing & backfill
    // ------------------------------------------------------------------------------------

    @Query(
        """
        SELECT COUNT(*) FROM photo_assets
        WHERE latitude IS NOT NULL AND longitude IS NOT NULL AND locationSearchText IS NULL
        """
    )
    suspend fun countUnresolvedCoordinates(): Int

    @Query(
        """
        SELECT id, latitude, longitude FROM photo_assets
        WHERE latitude IS NOT NULL AND longitude IS NOT NULL AND locationSearchText IS NULL
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getUnresolvedCoordinatesBatch(limit: Int): List<PhotoCoordRow>

    @Query(
        """
        SELECT COUNT(*) FROM photo_assets
        WHERE locationCheckedAt = 0 AND latitude IS NULL
        """
    )
    suspend fun countUncheckedLegacyLocations(): Int

    @Query(
        """
        SELECT id, masterId, exifJson FROM photo_assets
        WHERE locationCheckedAt = 0 AND latitude IS NULL
        ORDER BY assetDate DESC, id ASC
        LIMIT :limit
        """
    )
    suspend fun getUncheckedLegacyLocationsBatch(limit: Int): List<PhotoLocationBackfillRow>

    @Query(
        """
        UPDATE photo_assets
        SET latitude = :latitude,
            longitude = :longitude,
            locationName = :locationName,
            locationSearchText = :locationSearchText,
            locationCheckedAt = :checkedAt
        WHERE id = :id
        """
    )
    suspend fun updateLocation(
        id: String,
        latitude: Double?,
        longitude: Double?,
        locationName: String?,
        locationSearchText: String?,
        checkedAt: Long
    )

    @Query(
        """
        UPDATE photo_assets
        SET latitude = :latitude,
            longitude = :longitude,
            locationName = :locationName,
            locationSearchText = :locationSearchText,
            locationCheckedAt = :checkedAt
        WHERE masterId = :masterId AND (locationSearchText IS NULL OR locationSearchText = '')
        """
    )
    suspend fun updateLocationByMasterIfMissing(
        masterId: String,
        latitude: Double,
        longitude: Double,
        locationName: String?,
        locationSearchText: String?,
        checkedAt: Long
    )

    @Query("UPDATE photo_assets SET locationCheckedAt = :checkedAt WHERE id IN (:ids) AND locationCheckedAt = 0")
    suspend fun markLocationsChecked(ids: List<String>, checkedAt: Long)

    @Query("UPDATE photo_assets SET locationName = NULL, locationSearchText = NULL WHERE latitude IS NOT NULL")
    suspend fun clearResolvedLocationNames()

    @Query(
        """
        SELECT COUNT(*) FROM photo_assets
        WHERE isHidden = 0
          AND latitude IS NOT NULL AND longitude IS NOT NULL
          AND NOT (ABS(latitude) < 0.0001 AND ABS(longitude) < 0.0001)
        """
    )
    fun observeGeoPhotoCount(): Flow<Int>

    @Query(
        """
        SELECT id, masterId, filename, assetDate, mediaType, duration,
               thumbUrl, urlFetchedAt, sessionGeneration,
               latitude, longitude, locationName, locationSearchText
        FROM photo_assets
        WHERE isHidden = 0
          AND latitude IS NOT NULL AND longitude IS NOT NULL
          AND NOT (ABS(latitude) < 0.0001 AND ABS(longitude) < 0.0001)
        ORDER BY assetDate DESC, id ASC
        """
    )
    fun observeGeoPhotos(): Flow<List<PhotoGeoPointRow>>

    @Query(
        """
        SELECT COUNT(*) AS totalCount,
               COALESCE(SUM(CASE
                   WHEN longitude BETWEEN 72.004 AND 137.8347
                    AND latitude BETWEEN 0.8293 AND 55.8271
                    AND NOT (latitude BETWEEN 21.8 AND 25.4 AND longitude BETWEEN 119.9 AND 122.1)
                   THEN 1 ELSE 0 END), 0) AS chinaMainlandCount
        FROM photo_assets
        WHERE isHidden = 0
          AND latitude IS NOT NULL AND longitude IS NOT NULL
          AND NOT (ABS(latitude) < 0.0001 AND ABS(longitude) < 0.0001)
        """
    )
    suspend fun getGeoRegionStats(): GeoRegionStats

    @Query(
        """
        SELECT COALESCE(SUM(CASE WHEN mediaType != 'VIDEO' THEN 1 ELSE 0 END), 0) AS photoCount,
               COALESCE(SUM(CASE WHEN mediaType = 'VIDEO' THEN 1 ELSE 0 END), 0) AS videoCount
        FROM photo_assets
        WHERE isHidden = 0
        """
    )
    suspend fun getPhotoVideoCounts(): PhotoVideoCounts

    @androidx.room.Transaction
    suspend fun applyLocationUpdates(
        updates: List<LocationUpdatePayload>,
        checkedIds: List<String>,
        checkedAt: Long
    ) {
        for (u in updates) {
            updateLocation(
                id = u.id,
                latitude = u.latitude,
                longitude = u.longitude,
                locationName = u.locationName,
                locationSearchText = u.locationSearchText,
                checkedAt = checkedAt
            )
        }
        if (checkedIds.isNotEmpty()) {
            for (chunk in checkedIds.chunked(500)) {
                markLocationsChecked(chunk, checkedAt)
            }
        }
    }
}

data class PhotoCoordRow(
    val id: String,
    val latitude: Double,
    val longitude: Double
)

data class PhotoLocationBackfillRow(
    val id: String,
    val masterId: String,
    val exifJson: String?
)

data class LocationUpdatePayload(
    val id: String,
    val latitude: Double?,
    val longitude: Double?,
    val locationName: String?,
    val locationSearchText: String?
)

/** Aggregate counts for China mainland vs total geotagged photos (matches [GeoCoordinateTransform.isInChinaMainland]). */
data class GeoRegionStats(
    val totalCount: Int,
    val chinaMainlandCount: Int
)

/** Aggregate counts of non-hidden photos (including Live Photos) and videos for Storage Management. */
data class PhotoVideoCounts(
    val photoCount: Int,
    val videoCount: Int
)

/** Lightweight projection for the Photo Map screen (avoids materializing exifJson/full URLs). */
data class PhotoGeoPointRow(
    val id: String,
    val masterId: String,
    val filename: String,
    val assetDate: Long,
    val mediaType: String,
    val duration: Long,
    val thumbUrl: String?,
    val urlFetchedAt: Long,
    val sessionGeneration: Int,
    val latitude: Double,
    val longitude: Double,
    val locationName: String?,
    val locationSearchText: String?
)

/** Projection for repairing historical screenshots missing `assetSubtypeV2 = 3` in CloudKit. */
data class ScreenshotRepairCandidate(
    val id: String,
    val masterId: String,
    val filename: String,
    val width: Int,
    val height: Int,
    val itemType: String,
    val exifJson: String?
)

/** Projection for batch download candidate ingestion. */
data class PhotoDownloadCandidate(
    val id: String,
    val masterId: String,
    val filename: String,
    val mediaType: String,
    val size: Long,
    val assetDate: Long
)

/** Projection for [PhotoDao.observeMonthStamp]. */
data class MonthChangeStamp(
    val count: Int,
    val maxUrlFetchedAt: Long,
    val maxAssetDate: Long
)

/** Projection for [PhotoDao.monthAggregate]. */
data class MonthAggregate(
    val itemCount: Int,
    val firstAssetDate: Long?,
    val lastAssetDate: Long?
)

/** Projection for [PhotoDao.getUnbucketed]. */
data class PhotoIdWithDate(
    val id: String,
    val assetDate: Long
)

/** Projection for [PhotoDao.getAllIdentities] — the minimum needed to reconcile. */
data class PhotoIdentity(
    val id: String,
    val masterId: String
)

