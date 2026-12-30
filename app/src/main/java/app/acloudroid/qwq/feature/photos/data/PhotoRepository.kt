package app.acloudroid.qwq.feature.photos.data

import android.content.Context
import android.util.Log
import app.acloudroid.qwq.BuildConfig
import app.acloudroid.qwq.data.lock.DataMutationLock
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.feature.photos.data.db.LocationUpdatePayload
import app.acloudroid.qwq.feature.photos.data.db.MonthCoverRow
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMonthIndexEntity
import app.acloudroid.qwq.feature.photos.data.db.PurgedIdDao
import app.acloudroid.qwq.feature.photos.data.db.PurgedIdEntity
import app.acloudroid.qwq.feature.photos.data.db.ScanSeenIdEntity
import app.acloudroid.qwq.feature.photos.data.db.ScanStateEntity
import app.acloudroid.qwq.feature.photos.data.db.SyncStateEntity
import app.acloudroid.qwq.feature.photos.data.geo.OfflineGeoIndex
import app.acloudroid.qwq.feature.photos.data.geo.OfflineGeocoder
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageModel
import com.getup.icloudcore.Icloudcore
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

data class RefreshedUrls(
    val thumbUrl: String?,
    val medUrl: String?,
    val originalUrl: String?,
    val videoComplUrl: String?,
    val videoComplSize: Long = 0L
)

/**
 * What a Go core failure actually means (P2-015).
 *
 * Names mirror the `errorCode` values emitted by `go-core/errors.go` so the mapping is a plain
 * name lookup. [NONE] means the response reported success.
 */
internal enum class CoreErrorKind {
    NONE,
    AUTH_EXPIRED,
    NOT_FOUND,
    RATE_LIMITED,
    TIMEOUT,
    NETWORK,
    PARSE,
    ZONE_MISSING,
    CONFLICT,
    QUOTA_EXCEEDED,
    UNKNOWN
}

/**
 * A classified Go core response.
 *
 * @param kind what the failure means; drives retry-vs-rebuild decisions.
 * @param httpStatus raw HTTP status when Go reported one, otherwise 0.
 * @param message human-readable detail, already safe to log (no signed URLs).
 */
internal data class CoreError(
    val kind: CoreErrorKind,
    val httpStatus: Int,
    val message: String
)

/**
 * One raw page of the photo library, as consumed by `MonthScanEngine` (P2-016).
 *
 * [hasMore] is already collapsed to `false` when the cursor is blank, so callers never have to
 * guard against "hasMore but no way to continue".
 *
 * [trashedIds] carries assets CloudKit returned in this page while flagged `isDeleted` (still
 * inside the 30-day "Recently Deleted" window). They are deliberately absent from [entities]:
 * caching one would show a deleted photo, and *silently* dropping one would make a page that
 * contained it indistinguishable from a page that never did (ISS-031).
 */
internal data class ScanPage(
    val entities: List<PhotoAssetEntity>,
    val nextMarker: String,
    val hasMore: Boolean,
    val syncToken: String = "",
    val trashedIds: Set<String> = emptySet()
)

/**
 * A failed page fetch, carrying the raw JSON so the caller can classify it.
 *
 * The scan needs the *kind* of failure, not just the fact of one: a 429 must be retried against
 * the same cursor, while a 401 means the cursor is dead and the walk must restart (ISS-020).
 */
internal class CoreFetchFailure(
    val rawJson: String,
    val kind: CoreErrorKind,
    cause: Throwable? = null
) : Exception(cause?.message ?: "core fetch failed", cause)

internal class UploadFailedException(
    val errorCode: String,
    message: String
) : Exception(message)

/**
 * Matches an explicit HTTP status token such as `HTTP 401`, `status:421`, `StatusCode=401`.
 * The `\b` word boundary prevents accidental hits inside longer digit/base64 runs.
 */
private val AUTH_STATUS_TOKEN_REGEX =
    Regex("""(?:HTTP|status|StatusCode)\s*[:=]?\s*(?:401|421)\b""", RegexOption.IGNORE_CASE)

/**
 * Classifies a Go core response JSON into a [CoreError] (P2-015).
 *
 * Pure and free of Android/Room/Go dependencies so it can be unit tested directly. This is the
 * single place that decides what a failure *means*, which matters far more once the month scan
 * issues a long chain of `/records/query` calls: a transient timeout or a 429 must be retried
 * with backoff, **not** mistaken for an expired session (a rebuild costs a `/validate` round trip
 * and re-signs every cached URL).
 *
 * Order of preference:
 *  1. `errorCode` from Go — a closed set, never invented locally.
 *  2. `httpStatus` — used when the errorCode is absent (e.g. an older AAR).
 *  3. `errorMessage` regex — last-resort compatibility shim.
 *
 * Any parse failure returns [CoreErrorKind.UNKNOWN] rather than throwing: failing open is what
 * keeps a malformed response from ever triggering an expensive rebuild.
 *
 * History this guards: ISS-013 / ISS-015 (a `jsonStr.contains("401")` check matched base64
 * `continuationMarker` payloads), ISS-020 (a dead cursor must be dropped, but only on a confirmed
 * 401).
 */
internal fun classifyCoreResponse(jsonStr: String): CoreError {
    if (jsonStr.isBlank()) {
        return CoreError(CoreErrorKind.UNKNOWN, 0, "Empty response")
    }

    return try {
        val json = JSONObject(jsonStr)
        val success = json.optBoolean("success", false)
        val errorCode = json.optString("errorCode", "")
        val httpStatus = json.optInt("httpStatus", 0)
        val message = json.optString("errorMessage", "")

        if (success) {
            return CoreError(CoreErrorKind.NONE, httpStatus, "")
        }

        // 1. Structured error code straight from the Go core.
        if (errorCode.isNotBlank()) {
            val kind = CoreErrorKind.entries.firstOrNull { it.name == errorCode }
                ?: CoreErrorKind.UNKNOWN
            return CoreError(kind, httpStatus, message)
        }

        // 2. Raw status code, for responses produced by an older AAR.
        when (httpStatus) {
            401, 421 -> return CoreError(CoreErrorKind.AUTH_EXPIRED, httpStatus, message)
            404 -> return CoreError(CoreErrorKind.NOT_FOUND, httpStatus, message)
            429 -> return CoreError(CoreErrorKind.RATE_LIMITED, httpStatus, message)
        }

        // 3. Last-resort text match. Only ever applied to `errorMessage` — never the whole
        // document — and only with a word boundary, so base64 payloads cannot hit it.
        if (message.isBlank()) {
            return CoreError(CoreErrorKind.UNKNOWN, httpStatus, "")
        }
        if (message.contains("AUTH_EXPIRED") ||
            message.contains("No active session") ||
            message.contains("CloudKit database URL is not set") ||
            AUTH_STATUS_TOKEN_REGEX.containsMatchIn(message)
        ) {
            return CoreError(CoreErrorKind.AUTH_EXPIRED, httpStatus, message)
        }
        if (message.contains("PrimarySync zone not found")) {
            return CoreError(CoreErrorKind.ZONE_MISSING, httpStatus, message)
        }
        if (message.contains("context deadline exceeded", ignoreCase = true) ||
            message.contains("Client.Timeout", ignoreCase = true) ||
            message.contains("timeout", ignoreCase = true) ||
            message.contains("connection refused", ignoreCase = true) ||
            message.contains("dial tcp", ignoreCase = true) ||
            message.contains("no such host", ignoreCase = true) ||
            message.contains("network is unreachable", ignoreCase = true)
        ) {
            return CoreError(CoreErrorKind.TIMEOUT, httpStatus, message)
        }

        CoreError(CoreErrorKind.UNKNOWN, httpStatus, message)
    } catch (e: Exception) {
        CoreError(CoreErrorKind.UNKNOWN, 0, e.message ?: "")
    }
}

/**
 * Parses a `k1=v1; k2=v2` cookie header into its unordered key/value pairs (P2-019).
 *
 * Order-insensitive by construction, so serialisation jitter can never masquerade as a credential
 * change. Values may legitimately contain `=` (base64), hence the split is limited to the first
 * separator. Blank parts and RFC 2965 `$`-prefixed attributes are skipped.
 *
 * Top-level and `internal` rather than private to the repository, purely so it can be unit tested
 * without standing up Room or the Go core.
 */
internal fun parseCookiePairs(cookieStr: String?): Set<Pair<String, String>> {
    if (cookieStr.isNullOrBlank()) return emptySet()
    return cookieStr.split(';')
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("$") }
        .mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) {
                null
            } else {
                part.substring(0, idx).trim() to part.substring(idx + 1).trim()
            }
        }
        .toSet()
}

data class LocalUploadResult(
    val success: Boolean,
    val masterId: String,
    val assetId: String,
    val fileChecksum: String
)

class PhotoRepository(
    private val database: PhotoDatabase,
    val sessionManager: SessionManager,
    /**
     * Read for [monthCoverEnabled] only.
     *
     * The repository — not the UI — has to consult this, because the two expensive halves of the
     * cover feature live here: the per-month `newestInMonth` lookup during a scan, and the
     * download pass afterwards. Hiding the images while still paying both costs would be the
     * worst of both outcomes (see AGENTS §10.0).
     */
    private val appSettings: app.acloudroid.qwq.data.settings.AppSettings,
    /**
     * Only used to build the Coil `ImageRequest` for [prefetchMonthCovers].
     *
     * Held as the application context, so this is not a leak and does not tie the repository to
     * any Activity.
     */
    private val appContext: Context,
    /**
     * The app-wide mutation lock (see [DataMutationLock]).
     *
     * Injected rather than owned because Drive's sync/upload workers write concurrently with
     * photos' reconcile walk. Two separate locks would each look correct and still let the two
     * features interleave — AGENTS §12 requires one shared lock.
     */
    private val dataMutationLock: DataMutationLock = DataMutationLock(),
    /**
     * "大文件上传" login. Only consulted to make sure its credentials are installed in the Go core
     * before a > 1 GiB upload; the Go core decides whether the file goes native.
     */
    private val nativeUploadRepository: NativeUploadRepository? = null
) {
    private val photoDao = database.photoDao()
    private val syncStateDao = database.syncStateDao()
    private val photoMonthIndexDao = database.photoMonthIndexDao()
    private val scanStateDao = database.scanStateDao()
    internal val scanSeenIdDao = database.scanSeenIdDao()
    private val purgedIdDao = database.purgedIdDao()
    private val offlineGeocoder = OfflineGeocoder(appContext)
    private val sessionMutex get() = sessionManager.sessionMutex

    private val collectionsRepo by lazy {
        PhotoCollectionsRepo(
            database = database,
            photoDao = photoDao,
            collectionDao = database.photoCollectionDao(),
            syncStateDao = syncStateDao,
            dataMutationLock = dataMutationLock,
            wipeGeneration = _wipeGeneration,
            currentSessionGeneration = { currentSessionGeneration() },
            ensureSession = { force -> ensureGoSession(force) },
            wipeBlockedCheck = { wipeBlocked() },
            parsePhotoItemsFn = { arr, trashed -> parsePhotoItems(arr, trashed) },
            parseStringArrayFn = { arr -> parseStringArray(arr) },
            upsertPhotosFn = { list -> upsertPhotosWithMerge(list) },
            purgeDeletedFn = { ids -> purgeTrashed(ids) },
            refreshMastersFn = { ids -> refreshUrlsForMasters(ids) },
            onPickerDataChanged = {
                appSettings.bumpPickerCollectionRevision()
                app.acloudroid.qwq.provider.ICloudMediaProvider.notifyCloudMediaChanged(appContext)
            }
        )
    }

    val uploadProgressTracker = PhotoUploadProgressTracker()
    val uploadProgress: StateFlow<Map<Long, PhotoUploadProgressState>>
        get() = uploadProgressTracker.progress

    // ----------------------------------------------------------------------------------------
    // URL refresh de-duplication (P2-008)
    // ----------------------------------------------------------------------------------------

    private val refreshMutex = Mutex()

    /** Limits concurrent batch URL lookup requests across the app to prevent network & DB starvation. */
    private val batchRefreshGate = Semaphore(permits = 3)

    /** Dedicated scope for sharing in-flight refreshes across concurrent API + Coil callers. */
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** masterId -> epoch millis of the last *successful* URL refresh. */
    private val recentRefreshes = mutableMapOf<String, Long>()

    private data class PendingUrlUpdate(
        val thumb: String?,
        val med: String?,
        val orig: String?,
        val vid: String?,
        val videoComplSize: Long,
        val fetchedAt: Long,
        val generation: Int
    )

    data class CachedRefreshedUrls(
        val urls: RefreshedUrls,
        val fetchedAt: Long,
        val generation: Int
    )

    private val memoryUrlCache = java.util.concurrent.ConcurrentHashMap<String, CachedRefreshedUrls>()
    private val pendingUrlUpdates = java.util.concurrent.ConcurrentHashMap<String, PendingUrlUpdate>()
    private val dbUpdateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var dbUpdateJob: kotlinx.coroutines.Job? = null

    /**
     * O(1) in-memory lookup for recently minted CDN URLs, avoiding both redundant `/records/lookup`
     * calls and frequent SQLite writes to `photo_assets` while the user is actively scrolling.
     */
    fun peekMemoryUrls(masterId: String): CachedRefreshedUrls? = memoryUrlCache[masterId]

    /** masterId -> in-flight refresh, so N concurrent failures share a single /records/lookup. */
    private val inFlightRefreshes = mutableMapOf<String, Deferred<Result<RefreshedUrls>>>()

    /**
     * Coalesces grid thumbnail refreshes into one `/records/lookup` per burst.
     *
     * Each thumbnail used to call [refreshUrlsForMaster] on its own, so one scroll of a 14 901
     * photo library issued 150+ separate lookups (AGENTS §6.2 forbids exactly this). The batched
     * variant [refreshUrlsForMasters] already existed — the grid just was not using it.
     *
     * The batching logic lives in [UrlRefreshCoalescer] so it can be unit-tested without a Room
     * database.
     */
    private val gridRefresher = UrlRefreshCoalescer(
        scope = refreshScope,
        coalesceMs = GRID_REFRESH_COALESCE_MS,
        maxBatch = GRID_REFRESH_MAX_BATCH
    ) { masterIds -> refreshUrlsForMasters(masterIds) }

    /**
     * Grid-only entry point: ask for [masterId]'s URLs to be re-minted, coalesced with every other
     * grid item that needs the same thing within [GRID_REFRESH_COALESCE_MS].
     *
     * Behaviourally equivalent to [refreshUrlsForMaster] from the caller's point of view — it
     * returns the master's URLs or a failure — but N concurrent cells become one
     * `/records/lookup` instead of N (AGENTS §6.2).
     *
     * Kept separate from [refreshUrlsForMaster] rather than replacing it: the detail viewer, video
     * playback and user-driven "retry" taps are one-shot, single-asset, and must not be delayed by
     * a 200 ms coalescing window.
     */
    suspend fun requestUrlRefresh(masterId: String): Result<RefreshedUrls> {
        wipeBlocked()?.let { return Result.failure(it.exceptionOrNull()!!) }
        if (masterId.isBlank()) {
            return Result.failure(IllegalArgumentException("blank masterId"))
        }

        // Layer 2 first: a recent success is served straight from the DB, so a cell that was
        // already refreshed never enters the batch at all.
        refreshMutex.withLock {
            val last = recentRefreshes[masterId] ?: 0L
            if (System.currentTimeMillis() - last < REFRESH_DEDUP_WINDOW_MS) {
                return withContext(Dispatchers.IO) { readUrlsFromDb(masterId) }
            }
        }

        val waiter = gridRefresher.request(masterId)
        return withTimeoutOrNull(REFRESH_INFLIGHT_TIMEOUT_MS) { waiter.await() }
            ?: run {
                // Never leave a waiter stranded: if this caller is abandoned, the next request for
                // the same master must be able to create a fresh one.
                gridRefresher.abandon(masterId, waiter)
                Log.w(TAG, "grid refresh timed out for master=$masterId")
                Result.failure(
                    Exception("URL refresh timed out after ${REFRESH_INFLIGHT_TIMEOUT_MS}ms")
                )
            }
    }

    // EXIF lookups get their own mutex/map rather than sharing the URL-refresh ones: the two are
    // unrelated requests and must be able to proceed independently.
    private val metadataMutex = Mutex()

    /** masterId -> in-flight metadata lookup, so tapping "info" twice sends one request. */
    private val inFlightMetadata = mutableMapOf<String, Deferred<Result<String>>>()

    /** Timestamp of the last session rebuild (used to join the "everything just expired" storm). */
    @Volatile
    private var sessionUrlRefreshedAt: Long = 0L

    /**
     * Serialises every operation that mutates [photo_assets] outside of a single upsert.
     *
     * Today that is the full reconciliation walk, the incremental sync and the "Recently Deleted"
     * sweep. They all read-then-delete, so letting two of them interleave would let one delete rows
     * the other just proved alive. The same lock is what a future user-initiated delete must take
     * (see the delete note below).
     *
     * Now the *shared* [DataMutationLock] rather than a private `Mutex`: Drive writes to its own
     * database but contends for the same session and the same account, so it has to wait behind
     * a photo reconcile — and vice versa.
     */
    private val dataMutationMutex: DataMutationLock get() = dataMutationLock

    /**
     * Assets CloudKit has confirmed are gone, remembered across restarts.
     *
     * `/records/changes` does **not** report a soft-deleted (trashed) asset as a tombstone: the
     * record still exists, it is merely flagged `isDeleted`. So a photo deleted on another device
     * can be re-delivered as an ordinary *create* whenever the change feed is replayed from a
     * `syncToken` older than the deletion. Vetoing such upserts is what stops a purged photo from
     * reappearing.
     *
     * Persisted (not an in-memory set) because the replay usually happens on a cold start, which is
     * exactly when process memory has been thrown away. See [PurgedIdEntity] for the expiry rule
     * that keeps a genuine "restore from Recently Deleted" from being vetoed forever.
     */
    @Volatile
    private var purgedCache: Set<String> = emptySet()

    private suspend fun refreshPurgedCache() {
        val notBefore = System.currentTimeMillis() - PurgedIdDao.RETENTION_MS
        purgedCache = runCatching { purgedIdDao.getActiveIds(notBefore).toSet() }
            .getOrDefault(emptySet())
    }

    /** True when CloudKit has recently confirmed this id is no longer part of the gallery. */
    internal fun isPurged(id: String): Boolean = id in purgedCache

    suspend fun rememberPurged(ids: Collection<String>, source: String = "purge") {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        val rows = ids.distinct().map { PurgedIdEntity(id = it, purgedAt = now, source = source) }
        runCatching {
            purgedIdDao.upsertAll(rows)
            purgedIdDao.deleteOlderThan(now - PurgedIdDao.RETENTION_MS)
            val total = purgedIdDao.count()
            val overflow = total - PurgedIdDao.MAX_ROWS
            if (overflow > 0) {
                purgedIdDao.deleteOldest(overflow)
            }
            refreshPurgedCache()
        }.onFailure { Log.w(TAG, "rememberPurged failed: ${it.message}") }
    }

    /** Removes [ids] from the purged veto set when recovered from Recently Deleted. */
    suspend fun forgetPurged(ids: Collection<String>) {
        if (ids.isEmpty()) return
        runCatching {
            ids.distinct().chunked(500).forEach { chunk ->
                purgedIdDao.deleteByIds(chunk)
            }
            refreshPurgedCache()
        }.onFailure { Log.w(TAG, "forgetPurged failed: ${it.message}") }
    }

    val totalCountFlow: Flow<Int> = photoDao.getCount()

    /**
     * Month sections for the gallery (P2-016).
     *
     * Replaces the old `photoPagingFlow`. Paging 3 is gone entirely: `RemoteMediator` invalidated
     * its `PagingSource` after every APPEND, which collapsed `itemCount` to `initialLoadSize` and
     * clamped the scroll position — the jump-to-top of ISS-021. There is no tunable for that; the
     * only fix is to stop paging.
     */
    val monthIndexFlow: Flow<List<PhotoMonthIndexEntity>> = photoMonthIndexDao.observeAll()

    /**
     * Photos of a single month, newest first. Subscribed per visible month by the UI.
     *
     * Observes a tiny 1-row [app.acloudroid.qwq.feature.photos.data.db.MonthChangeStamp] and loads
     * the actual rows in 150-item keyset chunks so a busy month with 300+ signed-URL rows never
     * overflows Android's 2 MB `CursorWindow` (or fails mid-window refill during concurrent scan writes).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeMonth(yearMonth: Int): Flow<List<PhotoAssetEntity>> =
        photoDao.observeMonthStamp(yearMonth)
            .distinctUntilChanged()
            .mapLatest { loadMonthChunked(yearMonth) }
            .flowOn(Dispatchers.IO)

    private suspend fun loadMonthChunked(
        yearMonth: Int,
        pageSize: Int = 150
    ): List<PhotoAssetEntity> {
        val result = ArrayList<PhotoAssetEntity>()
        var page = photoDao.getMonthPageFirst(yearMonth, pageSize)
        while (page.isNotEmpty()) {
            result.addAll(page)
            if (page.size < pageSize) break
            val last = page.last()
            page = photoDao.getMonthPageAfter(yearMonth, last.assetDate, last.id, pageSize)
        }
        return result
    }

    /**
     * Queries CloudKit Photos `HyperionIndexCountLookup` for the exact live library count.
     * Works natively after direct SRP login without opening any WebView.
     */
    suspend fun fetchCloudLibraryCount(): Int? =
        ICloudLibraryMetaFetcher.fetchLibraryPhotoCount(sessionManager)

    /** Returns one random visible photo from the local Room index (zero network cost). */
    suspend fun getRandomPhoto(): PhotoAssetEntity? = withContext(Dispatchers.IO) {
        photoDao.getRandomPhoto()
    }

    suspend fun fetchSmartAlbumCounts(): Map<SmartAlbumType, Int> =
        fetchSmartAlbumCountsAndTrash().first

    /** Fetches both Smart Album counts and the cloud Recently Deleted count in a single Hyperion lookup. */
    suspend fun fetchSmartAlbumCountsAndTrash(): Pair<Map<SmartAlbumType, Int>, Int?> {
        val raw = ICloudLibraryMetaFetcher.fetchSmartAlbumCounts(sessionManager)
        if (raw.isEmpty()) return emptyMap<SmartAlbumType, Int>() to null
        val byKey = SmartAlbumType.entries.associateBy { it.remoteKey }
        val smartMap = buildMap {
            for ((key, count) in raw) {
                byKey[key]?.let { put(it, count) }
            }
        }
        return smartMap to raw["RECENTLY_DELETED"]
    }

    /**
     * Recomputes the index rows for the given months from the photo table.
     *
     * Room cannot express `INSERT ... SELECT` with aggregates, so this is a read-then-upsert per
     * month. Only called for months that were actually touched, so it stays cheap.
     *
     * ## Why the cover backfill lives here
     *
     * Every write path — the full walk, incremental sync, the periodic worker, a manual refresh —
     * ends up in this function. Putting the cover selection here therefore covers all of them
     * without touching a single line of scan scheduling, and it costs one extra indexed query per
     * *month* rather than per photo (a 15k-item library is ~200 months, not 15k queries).
     */
    private suspend fun rebuildMonthIndexFor(yearMonths: List<Int>) {
        val coversWanted = appSettings.monthCoverEnabled.value
        val walkFinished = scanStateDao.get(ScanStateEntity.KEY_MONTH_SCAN)?.isComplete == true
        for (ym in yearMonths) {
            if (ym <= 0) continue
            val aggregate = photoDao.monthAggregate(ym) ?: continue
            if (aggregate.itemCount <= 0) {
                photoMonthIndexDao.deleteMonth(ym)
            } else {
                // Skipped entirely when the user has cover previews off: the column stays null and
                // the jump card renders text cells, with no lookup and no download.
                val cover = if (coversWanted) photoDao.newestInMonth(ym)?.id else null
                photoMonthIndexDao.upsert(
                    PhotoMonthIndexEntity(
                        yearMonth = ym,
                        itemCount = aggregate.itemCount,
                        firstAssetDate = aggregate.firstAssetDate ?: 0L,
                        lastAssetDate = aggregate.lastAssetDate ?: 0L,
                        isComplete = walkFinished,
                        coverAssetId = cover
                    )
                )
            }
        }
    }

    /**
     * Month rows for [year], each joined with its cover asset, newest month first.
     *
     * Subscribed by the gallery's jump card only while it is open, so a closed card costs nothing.
     */
    fun observeMonthCovers(year: Int): Flow<List<MonthCoverRow>> =
        if (year <= 0) {
            kotlinx.coroutines.flow.flowOf(emptyList())
        } else {
            photoMonthIndexDao.observeCoversInRange(
                fromYearMonth = year * 100 + 1,
                toYearMonth = year * 100 + 12
            )
        }

    /**
     * Downloads the cover thumbnails for [yearMonths] so the jump card opens pre-populated.
     *
     * ## Cost control
     *
     * A full walk touches ~200 months. Firing 200 CDN requests at once is exactly the burst
     * AGENTS §6.2 warns about, so the months are processed in bounded shards, and each shard's
     * URLs are re-minted with ONE batched `/records/lookup` rather than one per image.
     *
     * Downloads are sequential within a shard on purpose: the whole point is to fill a cache that
     * nobody is waiting on, so there is no reason to compete with foreground thumbnail loads for
     * the loader's bandwidth.
     *
     * ## Failure policy
     *
     * Every failure is swallowed and logged at debug level. A missing cover degrades to a text cell
     * in the card; it must never fail a scan or block the walk's completion.
     *
     * @return how many covers were successfully brought into the Coil cache.
     */
    suspend fun prefetchMonthCovers(yearMonths: List<Int>): Int = withContext(Dispatchers.IO) {
        if (!appSettings.monthCoverEnabled.value) return@withContext 0

        val months = yearMonths.distinct().filter { it > 0 }
        if (months.isEmpty()) return@withContext 0

        // Reuse the app-scoped loader so covers land in the SAME cache the grid reads from.
        // Null means nothing has rendered a thumbnail yet, so there is no cache to warm.
        val loader = ICloudImageLoaderFactory.peek() ?: return@withContext 0
        var done = 0

        for (shard in months.chunked(COVER_PREFETCH_BATCH)) {
            // Re-check per shard: the user may flip the switch while a long walk is still running.
            if (!appSettings.monthCoverEnabled.value) return@withContext done

            val covers = shard.mapNotNull { ym ->
                runCatching { photoDao.newestInMonth(ym) }.getOrNull()
            }
            if (covers.isEmpty()) continue

            // One lookup for the whole shard. A failure here is tolerable: the rows may still
            // carry a live signature from when they were last synced.
            runCatching { refreshUrlsForMasters(covers.map { it.masterId }) }

            // Refresh first, THEN re-read: the lookup above may have just written fresh URLs, and
            // loading the stale entity would throw those away.
            for (asset in covers) {
                if (!appSettings.monthCoverEnabled.value) return@withContext done
                val fresh = runCatching { photoDao.getById(asset.id) }.getOrNull() ?: asset
                val ok = runCatching {
                    val request = coil.request.ImageRequest.Builder(appContext)
                        .data(ICloudImageModel.fromEntity(fresh, ICloudImageModel.Quality.THUMB))
                        .build()
                    loader.execute(request)
                }.onFailure {
                    Log.d(TAG, "cover prefetch failed ym=${fresh.yearMonth}: ${it.message}")
                }.getOrNull()
                if (ok is coil.request.SuccessResult) done++
            }
        }
        Log.i(TAG, "cover prefetch finished: $done/${months.size} months")
        done
    }

    /**
     * Session Guard: Verifies that Go core has an active session.
     * Rebuilds session transparently using stored cookies if Go core's session is missing or expired.
     */
    suspend fun ensureGoSession(force: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) {
            return@withContext Result.failure(IllegalStateException("Offline Demo Mode"))
        }
        val lockStart = System.currentTimeMillis()
        sessionMutex.withLock {
            val lockWaitMs = System.currentTimeMillis() - lockStart
            if (lockWaitMs > 2000) {
                Log.w(TAG, "ensureGoSession waited ${lockWaitMs}ms for sessionMutex (force=$force)")
            }
            try {
                if (!force) {
                    val summaryStr = Icloudcore.getSessionStateSummary()
                    val summaryJson = if (summaryStr.startsWith("{")) JSONObject(summaryStr) else null
                    val hasActiveSession = summaryJson != null &&
                        summaryJson.optBoolean("hasAuthToken", false) &&
                        summaryJson.optString("ckDatabaseURL", "").isNotBlank()
                    val hasStoredRoute = !sessionManager.getDsid().isNullOrBlank() &&
                        !sessionManager.getCkDatabaseUrl().isNullOrBlank()

                    if (hasActiveSession && hasStoredRoute) {
                        // NOTE: deliberately do NOT bump the generation here. This path runs on every
                        // API entry point; bumping would invalidate every stored URL dozens of times
                        // per second and force a `/records/lookup` per grid cell (P2-008 storm).
                        return@withContext Result.success(Unit)
                    }
                }

                Log.i(TAG, "Rebuilding Go core session (force=$force)...")
                app.acloudroid.qwq.util.AppLogger.i(TAG, "Rebuilding Go core session (force=$force)...")
                var cookieStr = sessionManager.getCookieString()
                if (cookieStr.isNullOrBlank()) {
                    // Try to auto-heal from WebView's CookieManager if local stored cookies are missing
                    cookieStr = sessionManager.trySyncFreshCookiesFromWeb()
                }
                if (cookieStr.isNullOrBlank()) {
                    return@withContext Result.failure(
                        Exception(appContext.getString(app.acloudroid.qwq.R.string.auth_err_missing_cookie))
                    )
                }

                val isChina = sessionManager.isChinaMainland()
                var jsonResult = Icloudcore.initSession(cookieStr, isChina)
                var json = JSONObject(jsonResult)
                var success = json.optBoolean("success", false)
                Log.d(
                    TAG,
                    "Rebuilt Go session: success=$success, errorCode=${json.optString("errorCode", "")}, httpStatus=${json.optInt("httpStatus", 0)}"
                )

                if (!success) {
                    // Self-healing fallback: probe Android's CookieManager to see if WebKit holds updated valid cookies
                    val freshWebCookie = sessionManager.trySyncFreshCookiesFromWeb()
                    if (!freshWebCookie.isNullOrBlank() && freshWebCookie != cookieStr) {
                        Log.i(TAG, "Retrying Go session init with fresh cookies auto-synced from CookieManager...")
                        jsonResult = Icloudcore.initSession(freshWebCookie, isChina)
                        json = JSONObject(jsonResult)
                        success = json.optBoolean("success", false)
                        Log.d(
                            TAG,
                            "Retried Go session: success=$success, errorCode=${json.optString("errorCode", "")}, httpStatus=${json.optInt("httpStatus", 0)}"
                        )
                    }
                }

                if (!success) {
                    val rawErr = json.optString("errorMessage", "")
                    val errMsg = if (rawErr.contains("AUTH_EXPIRED") || rawErr.contains("401")) {
                        val deadToken = sessionManager.extractAuthTokenValue(cookieStr)
                        sessionManager.invalidateToken(deadToken)
                        appContext.getString(app.acloudroid.qwq.R.string.auth_err_expired)
                    } else {
                        rawErr.ifBlank { appContext.getString(app.acloudroid.qwq.R.string.auth_err_session_init_failed) }
                    }
                    return@withContext Result.failure(Exception(errMsg))
                }

                val dsid = json.optString("dsid", "")
                val ckUrl = json.optString("ckDatabaseUrl", "")

                // Detect an account switch that did NOT go through logout().
                //
                // `wipeAllData()` clears the photo cache on sign-out (P2-018), but logging in as a
                // *different* Apple ID without signing out first bypasses that entirely: the
                // local rows, the sync cursor and — critically — the month-scan cursor still
                // belong to the previous account. The previous state was catastrophic in a subtle
                // way: `scan_state.isComplete` stayed 1, so the new account's scan either refused
                // to run or ran without bucketing, and its photos sat at `yearMonth = 0` where the
                // gallery cannot see them, behind a count that looked plausible.
                val previousDsid = sessionManager.getDsid()
                if (dsid.isNotBlank() && previousDsid != null && previousDsid.isNotBlank() &&
                    previousDsid != dsid
                ) {
                    Log.w(TAG, "Account changed ($previousDsid -> $dsid) - discarding cached library")
                    runCatching { wipeAllData() }
                        .onFailure { Log.e(TAG, "Wipe on account change failed", it) }
                }

                if (dsid.isNotBlank() && ckUrl.isNotBlank()) {
                    sessionManager.updateRouteInfo(dsid, ckUrl)
                }

                // Persist whatever cookie material Go handed back. This does NOT bump the
                // session generation any more (P2-019).
                //
                // Measured on device (SM-F9760): a URL minted under generation N still returns
                // 206 after the session is fully rebuilt into generation N+1 — the CDN signature
                // is bound to the record, not to the session that handed it out. Meanwhile
                // Apple rotates `X-APPLE-WEBAUTH-TOKEN` and `X-APPLE-WEBAUTH-VALIDATE` on *every*
                // `/validate` handshake (3/3 trials), so keying the generation bump off cookie
                // values meant every genuine rebuild re-marked the whole library stale and fired
                // one `/records/lookup` per visible thumbnail. That is the real source of the
                // P2-008 refresh storm, not the ordering jitter alone.
                //
                // Generation is now bumped only by an explicit `force` rebuild or by the
                // 401/421 recovery paths (see [markSessionReady] callers), which is exactly the
                // "credentials are dead" signal. Expiry itself is handled by age, see
                // [ICloudPhotoInterceptor.URL_MAX_AGE_MS].
                applyRefreshedCookies(isChina, dsid, ckUrl)
                markSessionReady(bumpGeneration = force)

                // NOTE (P2-014): deliberately do NOT drop the continuationMarker here. This
                // method also runs on the plain cold-start path (force=false) where we are
                // merely re-attaching to a cached DB — the persisted cursor is still valid and
                // is our only way to keep paginating. It is dropped only on the auth-error
                // recovery path, see [invalidateContinuationCursor].

                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "ensureGoSession error", e)
                Result.failure(e)
            }
        }
    }

    /**
     * Persists any cookie material Go handed back during the handshake.
     *
     * "Changed" means the actual **key/value pairs** differ — not that the serialised string
     * differs. Comparing raw strings was a bug (P2-019): Go iterated its `CookieMap` in
     * randomised order, so the same cookie set serialised to a different string on every call and
     * every cold start looked like a rotation (`Cookies rotated (len 2893 -> 2893)` in the logs).
     * The Go side now sorts its keys ([go-core/session.go] `BuildCookieHeader`); this set-based
     * check is the defence in depth against any future ordering jitter.
     *
     * IMPORTANT: the return value is **no longer used to bump the session generation**. It did
     * once, on the theory that rotated credentials invalidate every previously issued URL. That
     * theory was measured and disproved (see `.artifacts/url_lifetime_experiment.md`): a URL
     * minted under generation N still returns `206` after a rebuild into N+1, while Apple rotates
     * `X-APPLE-WEBAUTH-TOKEN` / `X-APPLE-WEBAUTH-VALIDATE` on *every* `/validate`. So the old
     * wiring bumped the generation on every genuine rebuild for no reason. The flag is kept for
     * logging/diagnostics only; URL expiry is handled by age in the Coil interceptor.
     *
     * @return true when the stored cookie set actually changed (diagnostics only).
     */
    private fun applyRefreshedCookies(isChina: Boolean, dsid: String, ckUrl: String): Boolean {
        if (!Icloudcore.hasCookieUpdates()) return false

        val updatedCookies = Icloudcore.getCurrentCookieString()
        if (updatedCookies.isNullOrBlank()) return false

        val oldCookies = sessionManager.getCookieString()
        val updatedPairs = parseCookiePairs(updatedCookies)
        val oldPairs = parseCookiePairs(oldCookies)
        if (updatedPairs == oldPairs) {
            // Same cookie material, merely re-serialised. Do NOT persist and do NOT count as a
            // rotation: the stored URLs are still signed by these very keys.
            Log.d(TAG, "Cookie updates reported but set is unchanged (order-only jitter)")
            return false
        }

        // Name which pairs changed. Cookie *values* are never logged (they are live credentials,
        // AGENTS §8.2) — only names and counts. `valueChanged` is what made P2-019 diagnosable:
        // it revealed that only the short-lived `VALIDATE` / `TOKEN` pair actually rotates on
        // every `/validate`, while the rest of the set is stable.
        if (BuildConfig.DEBUG) {
            val oldByName = oldPairs.toMap()
            val newByName = updatedPairs.toMap()
            Log.d(
                TAG,
                "Cookie diff: added=${newByName.keys - oldByName.keys} " +
                    "removed=${oldByName.keys - newByName.keys} " +
                    "valueChanged=${
                        oldByName.keys.intersect(newByName.keys)
                            .filter { oldByName[it] != newByName[it] }
                    }"
            )
        }

        Log.d(TAG, "Cookies rotated (pairs ${oldPairs.size} -> ${updatedPairs.size})")
        sessionManager.saveSession(updatedCookies, isChina, dsid, ckUrl)
        return true
    }



    /**
     * Records that a Go session is now active.
     *
     * @param bumpGeneration true only for an explicit `force` rebuild (auth-error recovery).
     *   Cookie-value changes during a normal handshake deliberately no longer bump: measurement
     *   showed a URL stays valid across a full session rebuild, and Apple rotates two cookies on
     *   every `/validate`, so the old cookie-driven bump fired on every rebuild and marked the
     *   whole cached library stale (`.artifacts/url_lifetime_experiment.md`).
     *
     *   The generation still serves the account-switch case: after a logout/login the rows are
     *   cleared anyway (P2-018), but any that survive carry a stale stamp that lets the Coil
     *   interceptor treat them as suspicious sooner.
     */
    private fun markSessionReady(bumpGeneration: Boolean) {
        if (bumpGeneration) {
            val next = sessionManager.bumpSessionGeneration()
            Log.i(TAG, "Session generation -> $next (URLs previously minted are now stale)")
        }
        sessionUrlRefreshedAt = System.currentTimeMillis()
    }

    /**
     * Drops the persisted `continuationMarker` (P2-014).
     *
     * The marker is a CloudKit cursor bound to the session that produced it. Once a fetch has
     * come back `401` and we have rebuilt the session, that cursor is known-dead: replaying it
     * just earns another `401`, another rebuild, and another dead cursor — the 17s / 4-rebuild
     * loop of P2-014.
     *
     * IMPORTANT: this must only be called on the **auth-error recovery path**, never from
     * [ensureGoSession] itself. `ensureGoSession(force = false)` also runs on plain cold start
     * while we are re-attaching to a cached DB, where the stored cursor is still perfectly
     * good — wiping it there silently stops all further pagination ("No more photos to fetch
     * via continuationMarker").
     *
     * After clearing, the caller should re-fetch with an empty marker. Results are keyed by
     * `id`, so the overlap de-duplicates on upsert.
     */
    private suspend fun invalidateContinuationCursor() {
        val state = runCatching { syncStateDao.getSyncState(KEY_PRIMARY_SYNC) }.getOrNull() ?: return
        if (state.continuationMarker.isNullOrBlank()) return
        Log.d(TAG, "Auth recovery - dropping dead continuationMarker")
        syncStateDao.setSyncState(state.copy(continuationMarker = null, hasMore = true))
    }

    /**
     * Structured auth-error detection.
     *
     * IMPORTANT: never do plain `jsonStr.contains("401")` on the raw response — CloudKit's
     * base64 `continuationMarker` / `syncToken` / record UUIDs routinely contain the literal
     * digits `401` / `421`, which used to make every other page look like an auth failure and
     * trigger a full session rebuild (see ISS-015 / P2-001).
     *
     * Kept as a thin wrapper over [classifyCoreResponse] so every call site reads the same way it
     * always has; the classification itself now comes from the Go core layer (P2-015).
     */
    private fun isAuthError(jsonStr: String): Boolean =
        classifyCoreResponse(jsonStr).kind == CoreErrorKind.AUTH_EXPIRED

    private fun parseHttpStatus(jsonStr: String): Int {
        return try {
            JSONObject(jsonStr).optInt("httpStatus", 0)
        } catch (e: Exception) {
            0
        }
    }

    private fun parseErrorMessage(jsonStr: String): String {
        return try {
            JSONObject(jsonStr).optString("errorMessage", "")
        } catch (e: Exception) {
            ""
        }
    }

    suspend fun checkZoneReady(): Result<Boolean> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it.exceptionOrNull()!!) }
        var sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        try {
            var jsonStr = Icloudcore.checkPrimaryZone()
            if (isAuthError(jsonStr)) {
                Log.w(TAG, "checkZoneReady returned auth error, forcing session refresh...")
                sessionCheck = ensureGoSession(force = true)
                if (sessionCheck.isFailure) {
                    return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话重建失败"))
                }
                jsonStr = Icloudcore.checkPrimaryZone()
            }

            val json = JSONObject(jsonStr)
            val success = json.optBoolean("success", false)
            val ready = json.optBoolean("ready", false)
            val syncToken = json.optString("syncToken", "")
            if (success && ready) {
                if (syncToken.isNotBlank()) {
                    val existing = syncStateDao.getSyncState(KEY_PRIMARY_SYNC)
                    if (existing == null || existing.syncToken.isNullOrBlank()) {
                        syncStateDao.setSyncState(
                            SyncStateEntity(
                                key = KEY_PRIMARY_SYNC,
                                syncToken = syncToken,
                                continuationMarker = null,
                                hasMore = true,
                                lastSyncTime = System.currentTimeMillis()
                            )
                        )
                    }
                }
                Result.success(true)
            } else {
                val err = json.optString("errorMessage", "PrimarySync 分区尚未就绪")
                Result.failure(Exception(err))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchInitialPage(limit: Int = 100): Result<Int> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it.exceptionOrNull()!!) }
        var sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        try {
            Log.d(TAG, "Fetching initial photo page (limit=$limit)...")
            var jsonStr = Icloudcore.fetchPhotoPage("", limit.toLong())
            if (isAuthError(jsonStr)) {
                Log.w(TAG, "fetchInitialPage returned auth error, forcing session refresh...")
                sessionCheck = ensureGoSession(force = true)
                if (sessionCheck.isFailure) {
                    return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话重建失败"))
                }
                jsonStr = Icloudcore.fetchPhotoPage("", limit.toLong())
            }

            val json = JSONObject(jsonStr)
            val success = json.optBoolean("success", false)

            if (!success) {
                val err = json.optString("errorMessage", "拉取首屏照片失败")
                return@withContext Result.failure(Exception(err))
            }

            val initialTrashed = mutableSetOf<String>()
            val photos = parsePhotoItems(json.optJSONArray("photos"), initialTrashed)
            if (initialTrashed.isNotEmpty()) purgeTrashed(initialTrashed)
            val marker = json.optString("continuationMarker", "")
            val hasMore = json.optBoolean("hasMore", false)
            val syncToken = json.optString("syncToken", "")

            Log.d(TAG, "Initial page fetched: ${photos.size} photos, hasMore=$hasMore")

            upsertPhotosWithMerge(photos)
            syncStateDao.setSyncState(
                SyncStateEntity(
                    key = KEY_PRIMARY_SYNC,
                    syncToken = syncToken.ifBlank { null },
                    continuationMarker = marker.ifBlank { null },
                    hasMore = hasMore,
                    lastSyncTime = System.currentTimeMillis()
                )
            )

            Result.success(photos.size)
        } catch (e: Exception) {
            Log.e(TAG, "fetchInitialPage error", e)
            Result.failure(e)
        }
    }

    suspend fun fetchNextPage(limit: Int = 100): Result<Int> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it.exceptionOrNull()!!) }
        var sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        try {
            val state = syncStateDao.getSyncState(KEY_PRIMARY_SYNC)
            val marker = state?.continuationMarker
            if (marker.isNullOrBlank() || state.hasMore == false) {
                Log.d(TAG, "No more photos to fetch via continuationMarker")
                return@withContext Result.success(0)
            }

            Log.d(TAG, "Fetching next photo page (limit=$limit)")
            var jsonStr = Icloudcore.fetchPhotoPage(marker, limit.toLong())
            if (isAuthError(jsonStr)) {
                Log.w(
                    TAG,
                    "fetchNextPage auth error (status=${parseHttpStatus(jsonStr)}), forcing session refresh. " +
                        "detail=${parseErrorMessage(jsonStr).take(200)}"
                )
                sessionCheck = ensureGoSession(force = true)
                if (sessionCheck.isFailure) {
                    return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话重建失败"))
                }
                // P2-014: `marker` belonged to the dead session and is now guaranteed invalid.
                // Replaying it is what produced the endless 401 -> rebuild -> 401 loop.
                // Drop the persisted cursor and restart from the live end; rows are keyed by
                // `id`, so the overlap de-duplicates on the upsert below.
                invalidateContinuationCursor()
                jsonStr = Icloudcore.fetchPhotoPage("", limit.toLong())
            }

            val json = JSONObject(jsonStr)
            val success = json.optBoolean("success", false)

            if (!success) {
                val err = json.optString("errorMessage", "分页拉取照片失败")
                return@withContext Result.failure(Exception(err))
            }

            val nextTrashed = mutableSetOf<String>()
            val photos = parsePhotoItems(json.optJSONArray("photos"), nextTrashed)
            if (nextTrashed.isNotEmpty()) purgeTrashed(nextTrashed)
            val nextMarker = json.optString("continuationMarker", "")
            val hasMore = json.optBoolean("hasMore", false)
            val syncToken = json.optString("syncToken", state.syncToken ?: "")

            Log.d(TAG, "Next page returned: ${photos.size} photos, hasMore=$hasMore")
            upsertPhotosWithMerge(photos)

            syncStateDao.setSyncState(
                SyncStateEntity(
                    key = KEY_PRIMARY_SYNC,
                    syncToken = syncToken.ifBlank { null },
                    continuationMarker = nextMarker.ifBlank { null },
                    hasMore = hasMore,
                    lastSyncTime = System.currentTimeMillis()
                )
            )

            Result.success(photos.size)
        } catch (e: Exception) {
            Log.e(TAG, "fetchNextPage error", e)
            Result.failure(e)
        }
    }

    /**
     * One raw page for the month scan (P2-016).
     *
     * Unlike [fetchInitialPage] / [fetchNextPage] this neither persists a cursor nor writes to
     * Room — the scan owns its own cursor (`scan_state`) and decides what a failure means, because
     * it must distinguish "back off and retry" from "the session is dead" (P2-015).
     *
     * Only **confirmed** auth failures trigger a rebuild here, and the caller is responsible for
     * dropping its cursor when that happens (ISS-020).
     */
    internal suspend fun fetchScanPage(
        marker: String,
        limit: Int
    ): Result<ScanPage> = withContext(Dispatchers.IO) {
        if (isWiping) {
            return@withContext Result.failure(Exception("正在退出登录，已暂停照片同步"))
        }

        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(
                sessionCheck.exceptionOrNull() ?: Exception("会话建立失败")
            )
        }

        try {
            val jsonStr = Icloudcore.fetchPhotoPage(marker, limit.toLong())
            val error = classifyCoreResponse(jsonStr)

            if (error.kind != CoreErrorKind.NONE) {
                Log.w(TAG, "fetchScanPage failed (${error.kind}, HTTP ${error.httpStatus})")
                return@withContext Result.failure(
                    CoreFetchFailure(jsonStr, error.kind, Exception(error.message))
                )
            }

            val json = JSONObject(jsonStr)
            val trashedIds = mutableSetOf<String>()
            val photos = parsePhotoItems(json.optJSONArray("photos"), trashedIds)
            val nextMarker = json.optString("continuationMarker", "")
            val hasMore = json.optBoolean("hasMore", false)
            val syncToken = json.optString("syncToken", "")

            // Purging happens in `recordScanPage`, under the mutation lock — doing it here would
            // delete rows from a background thread racing the walk.
            Result.success(
                ScanPage(
                    entities = photos,
                    nextMarker = nextMarker,
                    hasMore = hasMore && nextMarker.isNotBlank(),
                    syncToken = syncToken,
                    trashedIds = trashedIds
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "fetchScanPage error", e)
            Result.failure(e)
        }
    }

    /**
     * Drops the local copies of assets CloudKit reported as trashed (`isDeleted = 1`).
     *
     * Shared by the scan and the incremental sync. Everything it removes is also remembered in
     * [recentlyPurgedIds], so a replay of an old `syncToken` cannot put the row back.
     *
     * @return how many identities were purged (0 when nothing was local to begin with).
     */
    private suspend fun purgeTrashed(ids: Set<String>): Int {
        if (ids.isEmpty()) return 0
        rememberPurged(ids, source = "trashed")
        val affectedMonths = photoDao.getYearMonthsForIdsChunked(ids.toList())
        if (affectedMonths.isEmpty()) return 0
        Log.d(TAG, "Purging ${ids.size} trashed assets (months=$affectedMonths)")
        val deletedCount = photoDao.deleteByIdsChunked(ids.toList())
        rebuildMonthIndexFor(affectedMonths)
        ICloudImageLoaderFactory.evictAssets(ids)
        val effectiveCount = if (deletedCount > 0) deletedCount else (ids.size + 1) / 2
        return effectiveCount
    }

    /**
     * Applies an in-progress walk's page to the local cache (ISS-031).
     *
     * Two things happen here that plain [fetchScanPage] does not do:
     *
     *  1. Every live asset is recorded in `scan_seen_ids`, so the walk can later prove what still
     *     exists in the account.
     *  2. Assets CloudKit flagged `isDeleted` are purged immediately instead of being cached.
     *
     * Caller must already hold [dataMutationMutex] (the scan engine does).
     */
    internal suspend fun recordScanPage(page: ScanPage): Int {
        val now = System.currentTimeMillis()
        if (page.entities.isNotEmpty()) {
            upsertPhotosWithMerge(page.entities)
            scanSeenIdDao.upsertAll(
                page.entities.map { ScanSeenIdEntity(it.id, it.masterId, now) }
            )
            rebuildMonthIndexFor(page.entities.map { it.yearMonth }.distinct())
        }
        if (page.trashedIds.isNotEmpty()) {
            purgeTrashed(page.trashedIds)
        }
        return page.entities.size
    }

    /** Clears the walk's scratch table. Called before a new walk starts. */
    internal suspend fun resetSeenIds() {
        runCatching { scanSeenIdDao.clearAll() }
            .onFailure { Log.w(TAG, "resetSeenIds failed: ${it.message}") }
    }

    /**
     * Diff the cached library against everything the cloud still returned, and delete the extras.
     *
     * This is the only code path that can remove a photo the cloud deleted *and* expunged long
     * ago, because it is the only one that can positively prove absence.
     *
     * ### Safety gates (all must pass)
     *
     * 1. The caller guarantees the walk was declared finished by CloudKit. A partial walk would
     *    make almost every row look deleted.
     * 2. [Reconcile.isSafeToApply] — refuses a run whose seen-id count is implausibly small, which
     *    is what a server answering `200` with an empty page looks like.
     * 3. Conservative master rule — implemented in [Reconcile.decide].
     *
     * Deletion is limited to `photo_assets` (a cache). Files already written into the user's
     * gallery by `MediaStoreDownloader` are never touched.
     *
     * @return number of rows removed, or a failure describing which gate refused the run.
     */
    internal suspend fun reconcileWithSeenIds(): Result<Int> = dataMutationMutex.withLock {
        withContext(Dispatchers.IO) {
            if (isWiping) {
                return@withContext Result.failure(Exception("正在退出登录，已暂停照片同步"))
            }

            val local = photoDao.getAllIdentities()
            if (local.isEmpty()) {
                scanSeenIdDao.clearAll()
                return@withContext Result.success(0)
            }

            val seenIds = scanSeenIdDao.getSeenIds().toSet()
            if (!Reconcile.isSafeToApply(localCount = local.size, seenIdCount = seenIds.size)) {
                Log.w(
                    TAG,
                    "reconcile aborted: seen too small (seen=${seenIds.size}, local=${local.size}) - " +
                        "refusing to delete on an implausible walk"
                )
                scanSeenIdDao.clearAll()
                return@withContext Result.failure(
                    Exception("对账中止：本轮仅看到 ${seenIds.size} 项，远少于本地 ${local.size} 项")
                )
            }

            val decision = Reconcile.decide(local, seenIds)
            Log.i(
                TAG,
                "reconcile: seen=${seenIds.size} local=${local.size} purged=${decision.toDelete.size} " +
                    "keptByMaster=${decision.keptByMaster} keptBySeen=${decision.keptBySeen}"
            )

            if (decision.toDelete.isEmpty()) {
                scanSeenIdDao.clearAll()
                return@withContext Result.success(0)
            }

            // Auditable before it happens: this run is the only place a live row can disappear.
            Log.w(
                TAG,
                "reconcile will purge ${decision.toDelete.size} cached rows that CloudKit no " +
                    "longer returns: ${decision.toDelete.take(PURGE_LOG_SAMPLE)}"
            )

            val affectedMonths = photoDao.getYearMonthsForIds(decision.toDelete)
            val removed = photoDao.deleteByAssetIds(decision.toDelete)
            if (affectedMonths.isNotEmpty()) {
                rebuildMonthIndexFor(affectedMonths)
            }
            ICloudImageLoaderFactory.evictAssets(decision.toDelete)
            rememberPurged(decision.toDelete, source = "reconcile")
            scanSeenIdDao.clearAll()

            Result.success(removed)
        }
    }

    /**
     * Pulls incremental changes on top of the already-scanned library.
     *
     * Serialised against the other mutation paths: it appends rows while the reconcile walk and the
     * expunge sweep delete them, and those two read-then-act.
     */
    suspend fun syncIncremental(limit: Int = 100): Result<Int> = dataMutationMutex.withLock {
        if (sessionManager.isDemoMode) return@withLock Result.success(0)
        withContext(Dispatchers.IO) { syncIncrementalLocked(limit) }
    }

    private suspend fun syncIncrementalLocked(limit: Int): Result<Int> {
        wipeBlocked()?.let { return Result.failure(it.exceptionOrNull()!!) }
        var sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        try {
            val state = syncStateDao.getSyncState(KEY_PRIMARY_SYNC)
            var currentSyncToken = state?.syncToken ?: ""
            if (currentSyncToken.isBlank()) {
                Log.d(TAG, "No syncToken found, falling back to fetchInitialPage")
                return fetchInitialPage(limit)
            }

            Log.d(TAG, "Starting incremental sync with token: ${currentSyncToken.take(15)}...")
            app.acloudroid.qwq.util.AppLogger.i(TAG, "Starting photo incremental sync")
            var totalChanged = 0
            var pageCount = 0
            val maxPages = 10

            while (pageCount < maxPages) {
                pageCount++
                var jsonStr = Icloudcore.fetchChanges(currentSyncToken, limit.toLong())
                if (isAuthError(jsonStr)) {
                    Log.w(TAG, "syncIncremental returned auth error, forcing session refresh...")
                    sessionCheck = ensureGoSession(force = true)
                    if (sessionCheck.isFailure) {
                        return Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话重建失败"))
                    }
                    jsonStr = Icloudcore.fetchChanges(currentSyncToken, limit.toLong())
                }

                val json = JSONObject(jsonStr)
                val success = json.optBoolean("success", false)

                if (!success) {
                    val err = json.optString("errorMessage", "增量同步失败")
                    return Result.failure(Exception(err))
                }

                val trashedIds = mutableSetOf<String>()
                val newPhotos = parsePhotoItems(
                    json.optJSONArray("photos"),
                    trashedIds,
                    resolveGeoInline = true
                )
                val deletedIds = parseStringArray(json.optJSONArray("deletedIds"))
                val nextToken = json.optString("syncToken", currentSyncToken)
                val moreComing = json.optBoolean("moreComing", false)

                // Trashed records come back in the change feed as ordinary updates (the record
                // still exists, only `isDeleted` flipped). Treat them exactly like tombstones.
                val removedIds = (deletedIds + trashedIds).distinct()
                if (removedIds.isNotEmpty()) {
                    val affectedMonths = photoDao.getYearMonthsForIdsChunked(removedIds)
                    Log.d(TAG, "Deleting ${removedIds.size} removed assets from local db (affected months: $affectedMonths)")
                    val deletedCount = photoDao.deleteByIdsChunked(removedIds)
                    if (affectedMonths.isNotEmpty()) {
                        rebuildMonthIndexFor(affectedMonths)
                    }
                    ICloudImageLoaderFactory.evictAssets(removedIds)
                    // Authoritative: never let the same record come back.
                    rememberPurged(removedIds, source = "changes")
                    val effectiveRemovedCount = if (deletedCount > 0) deletedCount else (removedIds.size + 1) / 2
                    totalChanged += effectiveRemovedCount
                }

                if (newPhotos.isNotEmpty()) {
                    // A change feed replayed from an older `syncToken` can re-deliver an asset whose
                    // CPLAsset still exists but carries `isDeleted = 1` ("Recently Deleted"). The
                    // record is not a tombstone, so it arrives as a normal create. We already know
                    // from the expunge sweep that it is gone — drop it instead of resurrecting it.
                    val resurrected = newPhotos.filter { isPurged(it.id) || isPurged(it.masterId) }
                    val upsertable = if (resurrected.isEmpty()) {
                        newPhotos
                    } else {
                        Log.d(
                            TAG,
                            "Skipping ${resurrected.size} change entries that are already purged: " +
                                resurrected.take(5).map { it.filename }
                        )
                        newPhotos - resurrected.toSet()
                    }

                    if (upsertable.isNotEmpty()) {
                        Log.d(TAG, "Upserting ${upsertable.size} new/modified photos to local db")
                        upsertPhotosWithMerge(upsertable)
                        // Keep the month sections in step, or the synced photos stay stranded at
                        // yearMonth = 0 and never appear in the gallery (P2-016).
                        rebuildMonthIndexFor(upsertable.map { it.yearMonth }.distinct())

                        // Protect newly synced records against reconciliation deletion if scan is in progress (ISS-031 / 修正 2)
                        val scanState = scanStateDao.get(ScanStateEntity.KEY_MONTH_SCAN)
                        if (scanState != null && !scanState.isComplete) {
                            val now = System.currentTimeMillis()
                            val seenEntities = upsertable.map {
                                ScanSeenIdEntity(id = it.id, masterId = it.masterId, scannedAt = now)
                            }
                            scanSeenIdDao.upsertAll(seenEntities)
                            Log.d(TAG, "Inserted ${seenEntities.size} newly synced items into scan_seen_ids for active scan")
                        }

                        totalChanged += upsertable.size
                    }
                }

                currentSyncToken = nextToken
                syncStateDao.setSyncState(
                    SyncStateEntity(
                        key = KEY_PRIMARY_SYNC,
                        syncToken = nextToken,
                        continuationMarker = state?.continuationMarker,
                        hasMore = state?.hasMore ?: false,
                        lastSyncTime = System.currentTimeMillis()
                    )
                )

                if (!moreComing) {
                    break
                }
            }

            if (totalChanged > 0 && appSettings.edgeAiEnabled.value) {
                app.acloudroid.qwq.feature.photos.ai.work.AiIndexScheduler.scheduleIncremental(
                    appContext,
                    appSettings
                )
            }
            return Result.success(totalChanged)
        } catch (e: Exception) {
            Log.e(TAG, "syncIncremental error", e)
            return Result.failure(e)
        }
    }

    /**
     * Purges assets currently in the cloud "Recently Deleted" album from local storage.
     *
     * Queries CloudKit's `CPLAssetAndMasterDeletedByExpungedDate` view, identifies matching local
     * assets, deletes them, refreshes affected month sections, and evicts Coil caches.
     *
     * Takes [dataMutationMutex] like the other mutation paths, because it reads month ids and then
     * deletes rows — interleaving with an incremental sync would let one of them act on stale data.
     */
    suspend fun purgeRecentlyDeleted(): Result<Int> = dataMutationMutex.withLock {
        withContext(Dispatchers.IO) {
            purgeRecentlyDeletedLocked()
        }
    }

    private suspend fun purgeRecentlyDeletedLocked(): Result<Int> {
        wipeBlocked()?.let { return Result.failure(it.exceptionOrNull()!!) }
        var sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        try {
            var jsonStr = Icloudcore.fetchRecentlyDeleted()
            if (isAuthError(jsonStr)) {
                Log.w(TAG, "fetchRecentlyDeleted returned auth error, forcing session refresh...")
                sessionCheck = ensureGoSession(force = true)
                if (sessionCheck.isFailure) {
                    return Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话重建失败"))
                }
                jsonStr = Icloudcore.fetchRecentlyDeleted()
            }

            val error = classifyCoreResponse(jsonStr)
            if (error.kind != CoreErrorKind.NONE) {
                return Result.failure(Exception(error.message))
            }

            val json = JSONObject(jsonStr)
            val deletedIds = parseStringArray(json.optJSONArray("deletedIds")).distinct()
            Log.d(TAG, "purgeRecentlyDeleted - cloud reported ${deletedIds.size} recently-deleted ids")
            if (deletedIds.isEmpty()) {
                return Result.success(0)
            }

            val affectedMonths = photoDao.getYearMonthsForIdsChunked(deletedIds)
            if (affectedMonths.isEmpty()) {
                // None of the deleted ids match a cached row, but they must still be remembered:
                // a stale syncToken replay would otherwise re-insert them.
                rememberPurged(deletedIds, source = "expunge")
                return Result.success(0)
            }

            Log.d(
                TAG,
                "Purging recently deleted assets: ${deletedIds.size} cloud ids, " +
                    "months=$affectedMonths"
            )
            val deletedCount = photoDao.deleteByIdsChunked(deletedIds)
            rebuildMonthIndexFor(affectedMonths)
            ICloudImageLoaderFactory.evictAssets(deletedIds)
            rememberPurged(deletedIds, source = "expunge")

            val effectiveCount = if (deletedCount > 0) deletedCount else (deletedIds.size + 1) / 2
            return Result.success(effectiveCount)
        } catch (e: Exception) {
            Log.e(TAG, "purgeRecentlyDeleted error", e)
            return Result.failure(e)
        }
    }

    /**
     * Single entry point for URL refresh used by every consumer (Coil interceptor, image/video
     * detail viewer, MediaStore downloader).
     *
     * De-duplicates aggressively (P2-008): when a session rebuild invalidates every cached
     * signature at once, dozens of grid items fail simultaneously. Without de-duplication each
     * failure would fire its own `/records/lookup` and get the account rate-limited.
     *
     * Protection layers:
     *  1. If a refresh for this master is already in flight, await it instead of firing a new one.
     *  2. If this master was successfully refreshed within [REFRESH_DEDUP_WINDOW_MS], reuse the DB
     *     values without any network call.
     *  3. If the whole session was just rebuilt within [REFRESH_DEDUP_WINDOW_MS], collapse the
     *     resulting thundering herd into a short randomized delay so lookups are spread out.
     *
     * [force] bypasses layer 2 only (P2-011). It exists for explicit, user-driven, single-asset
     * recovery — a tap on "retry" / opening the detail viewer. Those are one-shot actions for one
     * master, so they can never form a burst, but they *must* be able to override the window: a
     * grid thumbnail that refreshed 30s ago would otherwise silently veto the detail page's
     * attempt to re-mint a dead URL, leaving it permanently broken. Layer 1 still applies, so a
     * forced call joins any genuinely concurrent refresh instead of duplicating it.
     */
    suspend fun refreshUrlsForMaster(
        masterId: String,
        force: Boolean = false
    ): Result<RefreshedUrls> {
        // A logout is tearing the DB down; minting URLs for rows that are about to disappear only
        // burns a `/records/lookup` and can race the wipe.
        wipeBlocked()?.let { return Result.failure(it.exceptionOrNull()!!) }

        // Layer 2: recent successful refresh -> serve from DB (unless the caller forces a re-mint).
        if (!force) {
            refreshMutex.withLock {
                val last = recentRefreshes[masterId] ?: 0L
                if (System.currentTimeMillis() - last < REFRESH_DEDUP_WINDOW_MS) {
                    Log.d(TAG, "refreshUrlsForMaster skipped (deduped within window) master=$masterId")
                    return withContext(Dispatchers.IO) { readUrlsFromDb(masterId) }
                }
            }
        }

        // Layer 1: join an in-flight refresh for the same master.
        //
        // ## Why the join has a timeout (ISS: "所有缩略图同时卡死")
        //
        // [inFlightRefreshes] is a process-local map and the only thing that ever removed an entry
        // was the Deferred's own `finally`. [refreshScope] is a `SupervisorJob`, so a
        // `doRefreshUrlsForMaster` that never returns (blocking JNI call, socket with no read
        // deadline) left its entry in the map *forever*. Every later caller then awaited a dead
        // Deferred and hung with it — one gate, permanently closed, for that master.
        //
        // Observed on device: scrolling a 14 901-photo library produced 150+ consecutive
        // `joining in-flight request` lines, zero `fail` lines and zero completed lookups, and not
        // a single thumbnail ever rendered. Killing the process "fixed" it because the map was
        // rebuilt — i.e. the only recovery was a cold start.
        //
        // `refreshGate` (Semaphore(3)) sits *inside* `doRefreshUrlsForMaster`, so a wedged refresh
        // never even reached the log that would have shown it failing. That is why the symptom
        // presented as a silent freeze rather than an error.
        val existing = refreshMutex.withLock { inFlightRefreshes[masterId] }
        if (existing != null) {
            Log.d(TAG, "refreshUrlsForMaster joining in-flight request master=$masterId")
            val joined = withTimeoutOrNull(REFRESH_INFLIGHT_TIMEOUT_MS) { existing.await() }
            if (joined != null) return joined

            // The shared refresh is wedged. Drop *our* claim on it rather than the whole entry:
            // `remove(key, value)` only removes when the map still holds the exact Deferred we
            // waited on, so a refresh someone else installed in the meantime is left alone.
            refreshMutex.withLock { inFlightRefreshes.remove(masterId, existing) }
            Log.w(
                TAG,
                "in-flight refresh timed out after ${REFRESH_INFLIGHT_TIMEOUT_MS}ms; " +
                    "re-issuing master=$masterId"
            )
            return withContext(Dispatchers.IO) { doRefreshUrlsForMaster(masterId) }
        }

        // The Deferred is created, then published into the map by the coroutine itself once it has
        // a reference to itself. `CoroutineStart.LAZY` is what makes that ordering possible: the
        // body cannot run before `deferred` is assigned, so the self-reference below is safe.
        //
        // This indirection exists purely so the `finally` can do an IDENTITY check
        // (`=== self`) instead of a blind `remove(masterId)`. A blind remove would delete a fresh
        // refresh that a concurrent caller had already installed at the same key, reopening the
        // very "map entry outlives its usefulness" hole this change is closing.
        lateinit var deferred: Deferred<Result<RefreshedUrls>>
        deferred = refreshScope.async(start = CoroutineStart.LAZY) {
            try {
                // Publish ourselves so callers can join. Done before the first suspension point
                // so there is no window where the refresh runs but nobody can see it.
                refreshMutex.withLock { inFlightRefreshes[masterId] = deferred }

                // Layer 3: spread out the burst that follows a session rebuild.
                val sinceSession = System.currentTimeMillis() - sessionUrlRefreshedAt
                if (sinceSession in 0 until REFRESH_DEDUP_WINDOW_MS) {
                    delay((20L..120L).random())
                }

                // Second half of the timeout guard: the producer itself gives up on time, so the
                // `finally` below always runs and the map entry is always released even when no
                // caller is waiting to notice. Belt and braces on purpose — the bug being fixed
                // here was precisely "nobody ever cleaned up".
                val result = withTimeoutOrNull(REFRESH_INFLIGHT_TIMEOUT_MS) {
                    doRefreshUrlsForMaster(masterId)
                } ?: Result.failure(
                    Exception("URL refresh timed out after ${REFRESH_INFLIGHT_TIMEOUT_MS}ms")
                )

                if (result.isSuccess) {
                    refreshMutex.withLock {
                        recentRefreshes[masterId] = System.currentTimeMillis()
                    }
                }
                result
            } finally {
                // Remove by identity, so a newer Deferred that replaced ours survives.
                refreshMutex.withLock {
                    if (inFlightRefreshes[masterId] === deferred) {
                        inFlightRefreshes.remove(masterId)
                    }
                }
            }
        }

        deferred.start()
        return deferred.await()
    }

    /**
     * Batched variant — one `/records/lookup` for many masters.
     * Go's [Icloudcore.refreshAssetUrls] already accepts a JSON array of record names.
     */
    suspend fun refreshUrlsForMasters(masterIds: List<String>): Result<Map<String, RefreshedUrls>> =
        withContext(Dispatchers.IO) {
            val unique = masterIds.distinct().filter { it.isNotBlank() }
            if (unique.isEmpty()) {
                return@withContext Result.success(emptyMap())
            }

            wipeBlocked()?.let { return@withContext Result.failure(it.exceptionOrNull()!!) }

            val out = mutableMapOf<String, RefreshedUrls>()
            // Chunk into batches of max 80 to prevent oversized JSON payloads
            val chunks = unique.chunked(80)

            for (chunk in chunks) {
                val chunkResult = batchRefreshGate.withPermit {
                    ensureGoSession().onFailure { return@withPermit Result.failure<Map<String, RefreshedUrls>>(it) }

                    try {
                        val payload = JSONArray().apply { chunk.forEach { put(it) } }.toString()
                        Log.d(TAG, "refreshUrlsForMasters batch size=${chunk.size}")

                        var jsonStr = Icloudcore.refreshAssetUrls(payload)
                        if (isAuthError(jsonStr)) {
                            ensureGoSession(force = true).onFailure { return@withPermit Result.failure<Map<String, RefreshedUrls>>(it) }
                            jsonStr = Icloudcore.refreshAssetUrls(payload)
                        }

                        val json = JSONObject(jsonStr)
                        if (!json.optBoolean("success", false)) {
                            val err = json.optString("errorMessage", "批量刷新直链失败")
                            return@withPermit Result.failure<Map<String, RefreshedUrls>>(Exception(err))
                        }

                        val urlsObj = json.optJSONObject("urls")
                        val now = System.currentTimeMillis()
                        val generation = sessionManager.getSessionGeneration()
                        val batchOut = mutableMapOf<String, RefreshedUrls>()

                        for (masterId in chunk) {
                            val masterUrls = urlsObj?.optJSONObject(masterId) ?: continue
                            val thumb = masterUrls.optString("thumbUrl").ifBlank { null }
                            val med = masterUrls.optString("medUrl").ifBlank { null }
                            val orig = masterUrls.optString("originalUrl").ifBlank { null }
                            val vid = masterUrls.optString("videoComplUrl").ifBlank { null }
                            val vidSize = masterUrls.optLong("videoComplSize", 0L)

                            val refreshed = RefreshedUrls(thumb, med, orig, vid, vidSize)
                            batchOut[masterId] = refreshed
                            memoryUrlCache[masterId] = CachedRefreshedUrls(refreshed, now, generation)
                            pendingUrlUpdates[masterId] = PendingUrlUpdate(thumb, med, orig, vid, vidSize, now, generation)
                        }

                        refreshMutex.withLock {
                            batchOut.keys.forEach { recentRefreshes[it] = now }
                        }

                        schedulePendingDbUpdates()

                        Result.success(batchOut)
                    } catch (e: Exception) {
                        Log.e(TAG, "refreshUrlsForMasters chunk error", e)
                        Result.failure(e)
                    }
                }

                chunkResult.onSuccess { out.putAll(it) }
            }

            Result.success(out)
        }

    private fun schedulePendingDbUpdates() {
        synchronized(this) {
            dbUpdateJob?.cancel()
            dbUpdateJob = dbUpdateScope.launch {
                // Keep URL flushes out of active scroll bursts: freshly minted URLs are already
                // served directly from `memoryUrlCache` in O(1), and flushing to `photo_assets`
                // invalidates Room's table tracker. Waiting for 15s of quiet (or screen exit)
                // prevents scroll-time Room re-query storms.
                delay(15_000L)
                flushPendingDbUpdates()
            }
        }
    }

    /** Flushes any deferred URL updates immediately in the background (e.g., on screen leave). */
    fun flushPendingDbUpdatesAsync() {
        if (pendingUrlUpdates.isEmpty()) return
        synchronized(this) {
            dbUpdateJob?.cancel()
            dbUpdateJob = dbUpdateScope.launch {
                flushPendingDbUpdates()
            }
        }
    }

    suspend fun flushPendingDbUpdates() = withContext(Dispatchers.IO) {
        if (pendingUrlUpdates.isEmpty()) return@withContext
        val snapshot = pendingUrlUpdates.toMap()
        pendingUrlUpdates.clear()

        try {
            database.withTransaction {
                for ((masterId, update) in snapshot) {
                    val rows = photoDao.getPhotosByMasterId(masterId)
                    for (row in rows) {
                        photoDao.updateUrls(
                            row.id,
                            update.thumb,
                            update.med,
                            update.orig,
                            update.vid,
                            update.fetchedAt,
                            update.generation,
                            update.videoComplSize
                        )
                    }
                }
            }
            Log.d(TAG, "Flushed ${snapshot.size} pending URL updates to DB")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to flush pending url updates to DB: ${e.message}")
        }
    }

    private suspend fun readUrlsFromDb(masterId: String): Result<RefreshedUrls> {
        memoryUrlCache[masterId]?.let { return Result.success(it.urls) }
        val row = photoDao.getPhotosByMasterId(masterId).firstOrNull()
            ?: return Result.failure(Exception("Master $masterId not found in local db"))
        val urls = RefreshedUrls(row.thumbUrl, row.medUrl, row.originalUrl, row.videoComplUrl, row.videoComplSize)
        memoryUrlCache[masterId] = CachedRefreshedUrls(urls, row.urlFetchedAt, row.sessionGeneration)
        return Result.success(urls)
    }

    // ----------------------------------------------------------------------------------------
    // EXIF / GPS metadata (info panel)
    // ----------------------------------------------------------------------------------------

    /**
     * Resolves EXIF/GPS for one asset, caching the result in Room.
     *
     * Returns the raw JSON emitted by `icloudcore.FetchPhotoMetadata`. An **empty string is a
     * success**, meaning "fetched, and this record has no embedded metadata" (third-party imports,
     * plain screenshots). Callers rely on that distinction to fall back to file-info rendering
     * instead of showing an error.
     *
     * Caching:
     *  - `exifFetchedAt > 0` and inside [METADATA_TTL_MS] returns the stored value without any
     *    network call, including cached negatives.
     *  - [force] re-fetches regardless, for an explicit "retry" affordance.
     *
     * De-duplication mirrors [refreshUrlsForMaster]: opening the info card twice in quick
     * succession, or tapping it while the first request is in flight, must not fire two lookups.
     *
     * Error policy follows AGENTS.md §7.1: only `AUTH_EXPIRED` is worth rebuilding the session for.
     * A timeout or a throttle is surfaced to the caller for a plain retry, because a rebuild costs
     * a `/validate` round trip and re-signs every cached URL.
     */
    suspend fun fetchMetadata(masterId: String, force: Boolean = false): Result<String> {
        wipeBlocked()?.let { return Result.failure(it.exceptionOrNull()!!) }

        if (masterId.isBlank()) {
            return Result.failure(Exception("缺少 masterId，无法获取元数据"))
        }

        if (!force) {
            val cached = readMetadataFromDb(masterId)
            if (cached != null) return Result.success(cached)
        }

        val existing = metadataMutex.withLock { inFlightMetadata[masterId] }
        if (existing != null) {
            Log.d(TAG, "fetchMetadata joining in-flight request master=$masterId")
            return existing.await()
        }

        val deferred = refreshScope.async {
            try {
                doFetchMetadata(masterId)
            } finally {
                metadataMutex.withLock { inFlightMetadata.remove(masterId) }
            }
        }

        metadataMutex.withLock { inFlightMetadata[masterId] = deferred }
        return deferred.await()
    }

    /**
     * Returns the cached metadata JSON, or null when it has never been fetched or has aged out.
     *
     * Empty string is returned as-is: it is the cached negative result.
     */
    private suspend fun readMetadataFromDb(masterId: String): String? = withContext(Dispatchers.IO) {
        // EXIF describes the master (the file), so any asset of the group shares the cached answer.
        val row = runCatching { photoDao.getPhotosByMasterId(masterId).firstOrNull() }
            .getOrNull()
            ?: return@withContext null
        val json = row.exifJson ?: return@withContext null
        val age = System.currentTimeMillis() - row.exifFetchedAt
        // A cached *negative* is kept forever: a record that has no EXIF today will not grow one.
        // A cached *positive* expires, because metadata can legitimately be re-written server-side.
        if (json.isEmpty()) return@withContext json
        if (row.exifFetchedAt <= 0 || age > METADATA_TTL_MS) return@withContext null
        json
    }

    private suspend fun doFetchMetadata(masterId: String): Result<String> = withContext(Dispatchers.IO) {
        var sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(
                sessionCheck.exceptionOrNull() ?: Exception("会话建立失败")
            )
        }

        try {
            val payload = JSONArray().apply { put(masterId) }.toString()
            var jsonStr = Icloudcore.fetchPhotoMetadata(payload)
            var classified = classifyCoreResponse(jsonStr)

            if (classified.kind == CoreErrorKind.AUTH_EXPIRED) {
                Log.w(TAG, "fetchMetadata auth expired, forcing session refresh master=$masterId")
                sessionCheck = ensureGoSession(force = true)
                if (sessionCheck.isFailure) {
                    return@withContext Result.failure(
                        sessionCheck.exceptionOrNull() ?: Exception("会话重建失败")
                    )
                }
                jsonStr = Icloudcore.fetchPhotoMetadata(payload)
                classified = classifyCoreResponse(jsonStr)
            }

            if (classified.kind != CoreErrorKind.NONE) {
                Log.w(TAG, "fetchMetadata failed (${classified.kind}): ${classified.message}")
                return@withContext Result.failure(
                    Exception(
                        app.acloudroid.qwq.util.AppErrorFormatter.formatError(
                            classified.message,
                            appContext,
                            sessionManager.isChinaMainland()
                        )
                    )
                )
            }

            val json = JSONObject(jsonStr)
            val items = json.optJSONObject("items")
            val entry = items?.optJSONObject(masterId)

            // No entry at all: the record vanished server-side. Treat as a cached negative rather
            // than an error, so the panel degrades to file info instead of showing a failure.
            val metadataJson = entry?.toString() ?: ""

            val now = System.currentTimeMillis()
            photoDao.setExif(masterId, metadataJson, now)
            // Opportunistically backfill offline location from EXIF {GPS} when asset lacked locationEnc.
            PhotoExifParser.parse(metadataJson)?.gps?.let { gps ->
                if (OfflineGeoIndex.isValidCoordinate(gps.latitude, gps.longitude)) {
                    val place = offlineGeocoder.resolve(gps.latitude, gps.longitude)
                    photoDao.updateLocationByMasterIfMissing(
                        masterId = masterId,
                        latitude = gps.latitude,
                        longitude = gps.longitude,
                        locationName = place?.displayName,
                        locationSearchText = place?.searchText ?: "",
                        checkedAt = now
                    )
                }
            }
            Log.d(
                TAG,
                "fetchMetadata ok master=$masterId bytes=${metadataJson.length} " +
                    "hasMetadata=${entry?.optBoolean("hasMetadata", false) == true}"
            )

            Result.success(metadataJson)
        } catch (e: Exception) {
            Log.e(TAG, "fetchMetadata error", e)
            Result.failure(e)
        }
    }

    private suspend fun doRefreshUrlsForMaster(masterId: String): Result<RefreshedUrls> = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        var sessionCheck = ensureGoSession()
        val tSession = System.currentTimeMillis()
        if (tSession - t0 > 1000) {
            Log.w(TAG, "doRefreshUrls ensureGoSession slow (${tSession - t0}ms) master=$masterId")
        }
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        try {
            val payload = JSONArray().apply { put(masterId) }.toString()
            val tGo0 = System.currentTimeMillis()
            var jsonStr = Icloudcore.refreshAssetUrls(payload)
            val tGo1 = System.currentTimeMillis()
            if (tGo1 - tGo0 > 2000) {
                Log.w(TAG, "doRefreshUrls Go call slow (${tGo1 - tGo0}ms) master=$masterId ok=${!jsonStr.contains("\"success\":false")}")
            }
            if (isAuthError(jsonStr)) {
                Log.w(
                    TAG,
                    "refreshUrlsForMaster auth error (status=${parseHttpStatus(jsonStr)}), forcing session refresh"
                )
                sessionCheck = ensureGoSession(force = true)
                if (sessionCheck.isFailure) {
                    return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话重建失败"))
                }
                jsonStr = Icloudcore.refreshAssetUrls(payload)
            }

            val json = JSONObject(jsonStr)
            val success = json.optBoolean("success", false)

            if (!success) {
                val err = json.optString("errorMessage", "刷新直链失败")
                Log.w(TAG, "doRefreshUrls server/go failure master=$masterId err=$err")
                return@withContext Result.failure(Exception(err))
            }

            val urlsObj = json.optJSONObject("urls")
            val masterUrls = urlsObj?.optJSONObject(masterId)
            if (masterUrls != null) {
                val thumb = masterUrls.optString("thumbUrl").ifBlank { null }
                val med = masterUrls.optString("medUrl").ifBlank { null }
                val orig = masterUrls.optString("originalUrl").ifBlank { null }
                val vid = masterUrls.optString("videoComplUrl").ifBlank { null }
                val vidSize = masterUrls.optLong("videoComplSize", 0L)

                val fetchedAt = System.currentTimeMillis()
                val generation = sessionManager.getSessionGeneration()
                // One master can back several assets; give each row the fresh signature so its own
                // `urlFetchedAt` (and therefore its staleness verdict) is correct.
                val rows = photoDao.getPhotosByMasterId(masterId)
                for (row in rows) {
                    photoDao.updateUrls(
                        assetId = row.id,
                        thumbUrl = thumb,
                        medUrl = med,
                        originalUrl = orig,
                        videoComplUrl = vid,
                        fetchedAt = fetchedAt,
                        sessionGeneration = generation,
                        videoComplSize = vidSize
                    )
                }

                val refreshed = RefreshedUrls(thumb, med, orig, vid, vidSize)
                memoryUrlCache[masterId] = CachedRefreshedUrls(refreshed, fetchedAt, generation)
                Result.success(refreshed)
            } else {
                Result.failure(Exception("Master $masterId not found in refresh response"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "refreshUrlsForMaster error", e)
            Result.failure(e)
        }
    }

    private fun parsePhotoItems(arr: JSONArray?): List<PhotoAssetEntity> =
        parsePhotoItems(arr, mutableSetOf())

    /**
     * Parses Go photo items into rows, dropping anything flagged `isDeleted`.
     *
     * [trashedIds] receives the identities of the skipped rows (asset id and master id), so the
     * caller can delete any stale copy already sitting in Room. That is what stops a photo the
     * user deleted on another device from surviving here: CloudKit keeps the record (marked
     * deleted) for 30 days, so it arrives in every query just like a live one.
     */
    private fun parsePhotoItems(
        arr: JSONArray?,
        trashedIds: MutableSet<String>,
        resolveGeoInline: Boolean = false
    ): List<PhotoAssetEntity> {
        if (arr == null) return emptyList()
        val list = mutableListOf<PhotoAssetEntity>()
        val now = System.currentTimeMillis()
        // Stamp rows with the generation that actually minted these URLs.
        val generation = sessionManager.getSessionGeneration()

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "")
            if (id.isBlank()) continue

            val masterId = obj.optString("masterId", id)
            val filename = obj.optString("filename", id)
            val rawAssetDate = obj.optLong("assetDate", 0L)
            // P2-016: never fall back to `now` for a missing assetDate. Doing so gives the same
            // row a different sort key on every page fetch, which re-pins it to the top of the
            // `ORDER BY assetDate DESC` list and makes the grid jump on each APPEND. A stable 0
            // sorts to the bottom and stays put.
            val assetDate = if (rawAssetDate > 0L) rawAssetDate else 0L
            val addedDate = obj.optLong("addedDate", 0L).takeIf { it > 0L } ?: assetDate
            val isFavorite = obj.optBoolean("isFavorite", false)
            val isHidden = obj.optBoolean("isHidden", false)
            // `isDeleted` means the asset sits in "Recently Deleted". It is not a tombstone: the
            // record still exists and would otherwise be written into the gallery as a normal
            // photo. Rows flagged here are dropped before they ever reach Room.
            val isDeleted = obj.optBoolean("isDeleted", false)
            val duration = obj.optLong("duration", 0)
            val mediaType = obj.optString("mediaType", "IMAGE")
            val itemType = obj.optString("itemType", "")
            val width = obj.optInt("width", 0)
            val height = obj.optInt("height", 0)
            val size = obj.optLong("size", 0)
            val videoComplSize = obj.optLong("videoComplSize", 0L)
            val thumbUrl = obj.optString("thumbUrl").ifBlank { null }
            val medUrl = obj.optString("medUrl").ifBlank { null }
            val originalUrl = obj.optString("originalUrl").ifBlank { null }
            val videoComplUrl = obj.optString("videoComplUrl").ifBlank { null }
            val changeTag = obj.optString("recordChangeTag").ifBlank { null }

            val rawLat = if (obj.has("latitude") && !obj.isNull("latitude")) obj.optDouble("latitude", Double.NaN) else Double.NaN
            val rawLon = if (obj.has("longitude") && !obj.isNull("longitude")) obj.optDouble("longitude", Double.NaN) else Double.NaN
            val hasValidCoord = OfflineGeoIndex.isValidCoordinate(rawLat, rawLon)
            val lat: Double? = if (hasValidCoord) rawLat else null
            val lon: Double? = if (hasValidCoord) rawLon else null

            val resolvedPlace = if (hasValidCoord && resolveGeoInline) {
                offlineGeocoder.resolve(rawLat, rawLon)
            } else {
                null
            }
            val locationName = resolvedPlace?.displayName
            val locationSearchText = if (hasValidCoord && resolveGeoInline) {
                resolvedPlace?.searchText ?: ""
            } else {
                null
            }
            // If no coordinate came back from a full CloudKit record, mark checked now so legacy
            // backfill does not re-query it. If a coordinate is present and deferred (scan path),
            // keep locationCheckedAt = 0 so the post-cover pass resolves it locally in bulk.
            val locationCheckedAt = when {
                !hasValidCoord -> now
                resolveGeoInline -> now
                else -> 0L
            }

            if (isDeleted) {
                // Counted by the caller so the sweep can delete whatever stale copy still exists.
                trashedIds.add(id)
                if (masterId != id) trashedIds.add(masterId)
                continue
            }

            list.add(
                PhotoAssetEntity(
                    id = id,
                    masterId = masterId,
                    filename = filename,
                    assetDate = assetDate,
                    addedDate = addedDate,
                    isFavorite = isFavorite,
                    isHidden = isHidden,
                    duration = duration,
                    mediaType = mediaType,
                    itemType = itemType,
                    width = width,
                    height = height,
                    size = size,
                    videoComplSize = videoComplSize,
                    thumbUrl = thumbUrl,
                    medUrl = medUrl,
                    originalUrl = originalUrl,
                    videoComplUrl = videoComplUrl,
                    recordChangeTag = changeTag,
                    urlFetchedAt = now,
                    sessionGeneration = generation,
                    // Bucket on the way in. Without this every row lands at `yearMonth = 0`, which
                    // the gallery's month queries never select — the photos exist and are counted,
                    // but are invisible. The scan used to fix them up afterwards; `syncIncremental`
                    // did not, so incrementally-synced photos silently disappeared from the grid.
                    yearMonth = MonthBucketing.yearMonthOf(assetDate),
                    latitude = lat,
                    longitude = lon,
                    locationName = locationName,
                    locationSearchText = locationSearchText,
                    locationCheckedAt = locationCheckedAt
                )
            )
        }
        return list
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (s.isNotBlank()) {
                list.add(s)
            }
        }
        return list
    }

    /**
     * Merges incoming photo entities with existing DB rows before upserting.
     *
     * Protects master-level metadata (such as `mediaType == "LIVE_PHOTO"`, `videoComplUrl`, URLs,
     * filename, dimensions) from being overwritten by incremental change feeds (`/records/changes`)
     * that only deliver updated `CPLAsset` fields (e.g. `isFavorite`) without a `CPLMaster` payload.
     */
    private suspend fun mergeWithExistingAssets(incoming: List<PhotoAssetEntity>): List<PhotoAssetEntity> {
        if (incoming.isEmpty()) return emptyList()
        return incoming.map { item ->
            val existing = photoDao.getPhotoById(item.id) ?: return@map item
            val effectiveMediaType = if (item.mediaType.isBlank() || (item.mediaType == "IMAGE" && (existing.mediaType == "LIVE_PHOTO" || existing.mediaType == "VIDEO"))) {
                existing.mediaType
            } else {
                item.mediaType
            }
            val keepExistingLoc = existing.latitude != null && item.latitude == null
            val sameCoordsAlreadyResolved = existing.latitude != null && item.latitude != null &&
                kotlin.math.abs(existing.latitude - item.latitude) < 1e-6 &&
                kotlin.math.abs((existing.longitude ?: 0.0) - (item.longitude ?: 0.0)) < 1e-6 &&
                existing.locationSearchText != null
            val mergedLat: Double?
            val mergedLon: Double?
            val mergedLocName: String?
            val mergedLocSearch: String?
            val mergedLocCheckedAt: Long
            when {
                keepExistingLoc || sameCoordsAlreadyResolved -> {
                    mergedLat = existing.latitude
                    mergedLon = existing.longitude
                    mergedLocName = existing.locationName
                    mergedLocSearch = existing.locationSearchText
                    mergedLocCheckedAt = maxOf(existing.locationCheckedAt, item.locationCheckedAt)
                }
                item.latitude != null -> {
                    mergedLat = item.latitude
                    mergedLon = item.longitude
                    mergedLocName = item.locationName
                    mergedLocSearch = item.locationSearchText
                    mergedLocCheckedAt = item.locationCheckedAt
                }
                else -> {
                    mergedLat = null
                    mergedLon = null
                    mergedLocName = existing.locationName
                    mergedLocSearch = existing.locationSearchText
                    mergedLocCheckedAt = maxOf(existing.locationCheckedAt, item.locationCheckedAt)
                }
            }
            item.copy(
                mediaType = effectiveMediaType,
                videoComplUrl = item.videoComplUrl ?: existing.videoComplUrl,
                thumbUrl = item.thumbUrl ?: existing.thumbUrl,
                medUrl = item.medUrl ?: existing.medUrl,
                originalUrl = item.originalUrl ?: existing.originalUrl,
                filename = if (item.filename == item.id && existing.filename != existing.id) existing.filename else item.filename,
                itemType = if (item.itemType.isBlank()) existing.itemType else item.itemType,
                width = if (item.width == 0) existing.width else item.width,
                height = if (item.height == 0) existing.height else item.height,
                size = if (item.size == 0L) existing.size else item.size,
                videoComplSize = if (item.videoComplSize == 0L) existing.videoComplSize else item.videoComplSize,
                yearMonth = if (item.yearMonth == 0) existing.yearMonth else item.yearMonth,
                exifJson = existing.exifJson,
                exifFetchedAt = existing.exifFetchedAt,
                latitude = mergedLat,
                longitude = mergedLon,
                locationName = mergedLocName,
                locationSearchText = mergedLocSearch,
                locationCheckedAt = mergedLocCheckedAt
            )
        }
    }

    /** Returns true if any cached asset needs offline reverse-geocoding or legacy `locationEnc` backfill. */
    suspend fun hasPendingLocationIndexing(): Boolean = withContext(Dispatchers.IO) {
        if (isWiping) return@withContext false
        val geoVersionMismatch =
            syncStateDao.getSyncState(KEY_GEO_INDEX_VERSION)?.syncToken != CURRENT_GEO_INDEX_VERSION
        geoVersionMismatch ||
            photoDao.countUnresolvedCoordinates() > 0 ||
            photoDao.countUncheckedLegacyLocations() > 0
    }

    /**
     * Resolves offline geographic names for all photos with pending coordinates, and performs a
     * lightweight one-time `locationEnc` lookup backfill for legacy rows upgraded from schema < v19.
     *
     * For fresh full-library scans, coordinates arrive inline during the walk, so Step B finds zero
     * legacy rows and Step A completes in < 0.5 s with zero network traffic.
     */
    suspend fun indexPendingLocations(): Int = withContext(Dispatchers.IO) {
        if (isWiping) return@withContext 0
        if (!offlineGeocoder.isReady()) {
            Log.e(TAG, "indexPendingLocations aborted: offline geo index failed to load")
            return@withContext 0
        }
        val t0 = System.currentTimeMillis()
        var resolvedCount = 0
        var localCoordCount = 0
        var backfillBatches = 0

        // If the bundled offline geo dictionary was upgraded, re-resolve local coordinates in bulk
        // (zero network requests, < 0.5s for thousands of photos).
        val storedGeoVer = syncStateDao.getSyncState(KEY_GEO_INDEX_VERSION)?.syncToken
        if (storedGeoVer != CURRENT_GEO_INDEX_VERSION) {
            photoDao.clearResolvedLocationNames()
        }

        // Phase A: Pure offline reverse-geocoding for rows that already have lat/lon on disk.
        while (!isWiping) {
            val batch = photoDao.getUnresolvedCoordinatesBatch(500)
            if (batch.isEmpty()) break
            val now = System.currentTimeMillis()
            val updates = ArrayList<LocationUpdatePayload>(batch.size)
            for (row in batch) {
                val place = offlineGeocoder.resolve(row.latitude, row.longitude)
                if (place != null) resolvedCount++
                updates.add(
                    LocationUpdatePayload(
                        id = row.id,
                        latitude = row.latitude,
                        longitude = row.longitude,
                        locationName = place?.displayName,
                        locationSearchText = place?.searchText ?: ""
                    )
                )
            }
            photoDao.applyLocationUpdates(updates, emptyList(), now)
            localCoordCount += batch.size
        }

        // Phase B: One-time lightweight `locationEnc` lookup for legacy rows (locationCheckedAt == 0).
        if (!isWiping && photoDao.countUncheckedLegacyLocations() > 0) {
            var sessionReady = false
            var consecutiveTransientErrors = 0
            while (!isWiping) {
                val legacyBatch = photoDao.getUncheckedLegacyLocationsBatch(LOCATION_BACKFILL_BATCH_SIZE)
                if (legacyBatch.isEmpty()) break

                val now = System.currentTimeMillis()
                val updates = ArrayList<LocationUpdatePayload>(legacyBatch.size)
                val needRemoteIds = ArrayList<String>(legacyBatch.size)
                val checkedIds = ArrayList<String>(legacyBatch.size)

                // Reuse already-cached local EXIF GPS first (zero network).
                for (row in legacyBatch) {
                    val exifGps = PhotoExifParser.parse(row.exifJson)?.gps
                    if (exifGps != null && OfflineGeoIndex.isValidCoordinate(exifGps.latitude, exifGps.longitude)) {
                        val place = offlineGeocoder.resolve(exifGps.latitude, exifGps.longitude)
                        if (place != null) resolvedCount++
                        updates.add(
                            LocationUpdatePayload(
                                id = row.id,
                                latitude = exifGps.latitude,
                                longitude = exifGps.longitude,
                                locationName = place?.displayName,
                                locationSearchText = place?.searchText ?: ""
                            )
                        )
                    } else {
                        needRemoteIds.add(row.id)
                    }
                }

                if (needRemoteIds.isNotEmpty()) {
                    if (!sessionReady) {
                        val sCheck = ensureGoSession()
                        if (sCheck.isFailure) {
                            // Still persist whatever we resolved locally from EXIF.
                            if (updates.isNotEmpty()) {
                                photoDao.applyLocationUpdates(updates, emptyList(), now)
                            }
                            Log.w(TAG, "location backfill stopped: session unavailable")
                            break
                        }
                        sessionReady = true
                    }

                    val payload = JSONArray(needRemoteIds).toString()
                    var jsonStr = Icloudcore.fetchPhotoLocations(payload)
                    var classified = classifyCoreResponse(jsonStr)
                    if (classified.kind == CoreErrorKind.AUTH_EXPIRED) {
                        val rebuilt = ensureGoSession(force = true)
                        if (rebuilt.isFailure) {
                            if (updates.isNotEmpty()) {
                                photoDao.applyLocationUpdates(updates, emptyList(), now)
                            }
                            Log.w(TAG, "location backfill stopped: auth rebuild failed")
                            break
                        }
                        jsonStr = Icloudcore.fetchPhotoLocations(payload)
                        classified = classifyCoreResponse(jsonStr)
                    }

                    if (classified.kind != CoreErrorKind.NONE) {
                        if (updates.isNotEmpty()) {
                            photoDao.applyLocationUpdates(updates, emptyList(), now)
                        }
                        if (classified.kind == CoreErrorKind.RATE_LIMITED ||
                            classified.kind == CoreErrorKind.TIMEOUT ||
                            classified.kind == CoreErrorKind.NETWORK
                        ) {
                            consecutiveTransientErrors++
                            if (consecutiveTransientErrors <= 3) {
                                delay(1000L * consecutiveTransientErrors)
                                continue
                            }
                        }
                        Log.w(TAG, "location backfill paused (${classified.kind}): ${classified.message}")
                        break
                    }

                    consecutiveTransientErrors = 0
                    backfillBatches++
                    val itemsObj = JSONObject(jsonStr).optJSONObject("items")
                    for (assetId in needRemoteIds) {
                        val loc = itemsObj?.optJSONObject(assetId)
                        if (loc != null) {
                            val lat = loc.optDouble("latitude", Double.NaN)
                            val lon = loc.optDouble("longitude", Double.NaN)
                            if (OfflineGeoIndex.isValidCoordinate(lat, lon)) {
                                val place = offlineGeocoder.resolve(lat, lon)
                                if (place != null) resolvedCount++
                                updates.add(
                                    LocationUpdatePayload(
                                        id = assetId,
                                        latitude = lat,
                                        longitude = lon,
                                        locationName = place?.displayName,
                                        locationSearchText = place?.searchText ?: ""
                                    )
                                )
                                continue
                            }
                        }
                        // Server returned successfully with no locationEnc for this asset -> mark checked.
                        checkedIds.add(assetId)
                    }
                }

                photoDao.applyLocationUpdates(updates, checkedIds, now)
            }
        }

        if (!isWiping && photoDao.countUnresolvedCoordinates() == 0) {
            syncStateDao.setSyncState(
                SyncStateEntity(
                    key = KEY_GEO_INDEX_VERSION,
                    syncToken = CURRENT_GEO_INDEX_VERSION,
                    lastSyncTime = System.currentTimeMillis()
                )
            )
        }

        val elapsed = System.currentTimeMillis() - t0
        if (localCoordCount > 0 || backfillBatches > 0 || resolvedCount > 0) {
            Log.i(
                TAG,
                "indexPendingLocations finished in ${elapsed}ms: localCoords=$localCoordCount " +
                    "backfillBatches=$backfillBatches resolvedPlaces=$resolvedCount"
            )
        }
        resolvedCount
    }

    private suspend fun upsertPhotosWithMerge(photos: List<PhotoAssetEntity>) {
        if (photos.isEmpty()) return
        val merged = mergeWithExistingAssets(photos)
        photoDao.upsertAll(merged)
        if (photoDao.hasDuplicateMasterRows()) {
            photoDao.deleteDuplicateMasterRows()
        }
    }

    /**
     * Current Go core session generation. Rows stamped with a different value carry dead URLs.
     */
    fun currentSessionGeneration(): Int = sessionManager.getSessionGeneration()

    // ----------------------------------------------------------------------------------------
    // Logout / account-switch teardown (P2-018)
    // ----------------------------------------------------------------------------------------

    /**
     * True while a logout wipe is running.
     *
     * Every network entry point in this class checks this and bails out immediately. Without it,
     * a [PhotoRemoteMediator] APPEND that is already mid-flight can complete its `upsertAll()`
     * *after* the tables were cleared, leaving the previous account's rows behind — the exact
     * "list shows the old account's photos" symptom of P2-018.
     *
     * The flag is deliberately a plain [Volatile] boolean rather than a suspending/flow-based
     * guard: it is only ever set from `logout()` on the main thread, and the entry points read it
     * synchronously before doing any work, so there is no window where a stale value could leak
     * through. See docs/PITFALLS.md §7 ("synchronous sentinel > async state machine").
     */
    /**
     * Enqueues local photo for background upload (Phase 3).
     */
    suspend fun enqueuePhotoForUpload(
        contentUri: android.net.Uri,
        filename: String,
        mimeType: String,
        fileSize: Long,
        localSha256: String
    ): Result<Long> = dataMutationMutex.withLock {
        withContext(Dispatchers.IO) {
            wipeBlocked()?.let { return@withContext Result.failure(it.exceptionOrNull()!!) }

            val existingBySha = if (localSha256.isNotBlank()) database.uploadQueueDao().findBySha256(localSha256) else null
            val existingInQueue = existingBySha?.takeIf { it.status != "FAILED" }
                ?: if (fileSize > 0L) {
                    val activeMatches = database.uploadQueueDao().findActiveByFilenameAndSize(filename, fileSize)
                    val resolvedCandidateSha = localSha256.ifBlank {
                        UploadQueueGuards.computeSha256Base64(appContext, contentUri).orEmpty()
                    }
                    if (resolvedCandidateSha.isNotBlank()) {
                        activeMatches.firstOrNull { row ->
                            val rowSha = row.localSha256.takeIf { it.isNotBlank() }
                                ?: UploadQueueGuards.computeSha256Base64(appContext, android.net.Uri.parse(row.mediaStoreUri))
                            rowSha == resolvedCandidateSha
                        }
                    } else {
                        null
                    }
                } else {
                    null
                }
            if (existingInQueue != null) {
                Log.d(TAG, "Photo already in upload queue: $filename (id=${existingInQueue.id})")
                return@withContext Result.success(existingInQueue.id)
            }

            val motionInfo = if (mimeType.startsWith("image/")) {
                MotionPhotoDetector.detect(appContext, contentUri, fileSize)
            } else {
                MotionPhotoInfo()
            }

            val entity = app.acloudroid.qwq.feature.photos.data.db.UploadQueueEntity(
                mediaStoreUri = contentUri.toString(),
                filename = filename,
                mimeType = mimeType,
                fileSize = fileSize,
                localSha256 = localSha256,
                status = "PENDING",
                isMotionPhoto = motionInfo.isMotionPhoto,
                videoOffset = motionInfo.videoOffset,
                videoSize = motionInfo.videoSize,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            val queueId = database.uploadQueueDao().insert(entity)
            Log.d(TAG, "Enqueued photo for upload: $filename (queueId: $queueId, motionPhoto=${motionInfo.isMotionPhoto})")
            Result.success(queueId)
        }
    }

    /**
     * Executes single photo upload using file descriptor (FD) via Go core.
     */
    suspend fun uploadPhotoFromQueue(queueItem: app.acloudroid.qwq.feature.photos.data.db.UploadQueueEntity, context: Context): Result<LocalUploadResult> =
        withContext(Dispatchers.IO) {
            wipeBlocked()?.let { return@withContext Result.failure(it.exceptionOrNull()!!) }

            val sessionCheck = ensureGoSession()
            if (sessionCheck.isFailure) {
                return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话无法建立"))
            }

            val cookieValidation = app.acloudroid.qwq.ui.auth.CookieValidationResult.validate(sessionManager.getCookieString())
            if (!cookieValidation.hasPcsPhotos) {
                return@withContext Result.failure(Exception("缺少 X-APPLE-WEBAUTH-PCS-Photos Cookie，拒绝上传"))
            }

            val uri = android.net.Uri.parse(queueItem.mediaStoreUri)

            // Whether we ended up reading the untouched original stream. When this is false the
            // platform has redacted location, so the record will carry no GPS - worth a log line,
            // because the upload otherwise succeeds and the loss is invisible.
            var openedOriginal = false

            // The URI to read *content* from. `requireOriginal` is what un-redacts GPS, so the
            // EXIF reader has to be handed this one too - not the plain [uri]. Passing the plain
            // URI here was a second, independent reason GPS never made it into a photo record,
            // even on a device that already had the permission.
            var contentUri = uri

            // Whether the bytes are *permanently* unreadable, as opposed to a transient failure.
            // A `SecurityException` here means the read grant is gone (the share Activity that
            // held it was destroyed) or the provider never granted access to this process at all.
            // Neither condition can be fixed by trying again, so retrying only burns work cycles
            // and -- because the failure path used to write `PENDING` back -- let a second worker
            // coroutine pick the row up in the same batch, so `retryCount` never accumulated and
            // the row stayed on "uploading" forever. `PhotoRepository` logging showed exactly that:
            // two "Processing upload for: <file> (id=N)" lines inside 50 ms, both failing.
            var permanentlyUnreadable = false
            var openFailure: Throwable? = null

            val pfd = try {
                // `requireOriginal` is only meaningful for MediaProvider's own URIs. Adding it to a
                // third-party `FileProvider` URI rewrites it into one the share grant does not
                // cover, which the provider then rejects.
                val requireOriginalUri = if (
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q &&
                    app.acloudroid.qwq.feature.photos.data.ShareUploadHandler
                        .looksLikeMediaStoreUri(uri)
                ) {
                    try {
                        android.provider.MediaStore.setRequireOriginal(uri)
                    } catch (e: Exception) {
                        uri
                    }
                } else {
                    uri
                }

                try {
                    val fd = context.contentResolver.openFileDescriptor(requireOriginalUri, "r")
                    if (fd != null) {
                        openedOriginal = true
                        contentUri = requireOriginalUri
                    }
                    fd
                } catch (e: SecurityException) {
                    // The un-granted case. Retrying the redacted URI is still worth one attempt
                    // (some providers grant the base URI but reject the rewritten one), but if
                    // that fails too the row is finished - no amount of retries will help.
                    Log.w(
                        TAG,
                        "Original stream denied for $uri (${e.message}); retrying the plain uri"
                    )
                    try {
                        context.contentResolver.openFileDescriptor(uri, "r")
                    } catch (second: Exception) {
                        Log.e(TAG, "FileDescriptor denied for $uri as well", second)
                        openFailure = second
                        permanentlyUnreadable = true
                        null
                    }
                } catch (e: Exception) {
                    if (UploadQueueGuards.classifyOpenFailure(e) == OpenFailureKind.SOURCE_DELETED) {
                        // Deleted local media (`FileNotFoundException: No item at ...`): never
                        // fall back or burn automatic retries.
                        Log.w(TAG, "Source file missing for $uri (${e.message}); marking FAILED")
                        openFailure = e
                        null
                    } else {
                        // `UnsupportedOperationException: Caller must hold ACCESS_MEDIA_LOCATION
                        // permission to access original` lands here. The retry below keeps the upload
                        // working; only GPS is lost.
                        Log.w(
                            TAG,
                            "Original stream unavailable for $uri (${e.javaClass.simpleName}: ${e.message}); " +
                                "falling back to the redacted stream - GPS will be dropped"
                        )
                        try {
                            context.contentResolver.openFileDescriptor(uri, "r")
                        } catch (second: Exception) {
                            if (second is SecurityException) permanentlyUnreadable = true
                            throw second
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is SecurityException) permanentlyUnreadable = true
                openFailure = e
                Log.e(TAG, "Failed to open FileDescriptor for $uri", e)
                null
            }

            if (pfd == null) {
                val failureKind = if (permanentlyUnreadable) {
                    OpenFailureKind.PERMISSION_DENIED
                } else {
                    UploadQueueGuards.classifyOpenFailure(openFailure)
                }
                val isPermanentFailure = failureKind != OpenFailureKind.TRANSIENT
                val nextRetry = queueItem.retryCount + 1
                // Permanently missing or unreadable files must land on `FAILED` immediately.
                // Leaving them on `PENDING` burns auto-retries or leaves phantom "uploading" rows.
                val nextStatus = if (!isPermanentFailure && nextRetry <= MAX_AUTO_RETRIES) {
                    "PENDING"
                } else {
                    "FAILED"
                }
                val errorMsg = when (failureKind) {
                    OpenFailureKind.SOURCE_DELETED -> "原文件已删，无法上传"
                    OpenFailureKind.PERMISSION_DENIED -> "无法读取文件（授权已失效），请重新分享"
                    OpenFailureKind.TRANSIENT -> "Unable to open FileDescriptor" +
                        if (nextStatus == "PENDING") " (自动重试 $nextRetry/$MAX_AUTO_RETRIES)" else ""
                }

                val now = System.currentTimeMillis()
                database.uploadQueueDao().update(
                    queueItem.copy(
                        status = nextStatus,
                        retryCount = nextRetry,
                        lastError = errorMsg,
                        updatedAt = now,
                        nextAttemptAt = if (nextStatus == "PENDING") now + uploadRetryDelayMs(nextRetry, 0) else 0L
                    )
                )
                return@withContext Result.failure(Exception(errorMsg))
            }

            val itemType = UploadMediaClassifier.resolveItemTypeUti(
                mimeType = queueItem.mimeType,
                filename = queueItem.filename
            )

            val isVideo = itemType == "public.mpeg-4" || itemType == "com.apple.quicktime-movie"

            val exifData = if (!isVideo) {
                // [contentUri] carries `requireOriginal`, without which MediaProvider strips the
                // GPS tags out of the EXIF before we ever see them.
                LocalExifExtractor.extract(context, contentUri)
            } else {
                null
            }
            val videoInfo = if (isVideo) {
                LocalExifExtractor.extractVideoInfo(context, contentUri)
            } else {
                null
            }

            // Apple's `photosupload/putAsset` generates derivatives server-side; skip local
            // 320px/2048px bitmap decoding & JPEG re-encoding unless using native MMCS (>1 GiB on
            // Mainland China) or legacy fallback (ISS-104).
            val needLocalDerivatives = Icloudcore.needsLocalUploadDerivatives(queueItem.fileSize)
            val derivatives = if (!needLocalDerivatives) {
                LocalExifExtractor.DerivativeResult()
            } else if (isVideo) {
                LocalExifExtractor.generateVideoDerivatives(
                    context, contentUri, videoInfo?.rotation ?: 0
                )
            } else {
                // Pass the orientation already parsed above so the derivatives cannot disagree
                // with the `originalOrientation` this same upload writes into the record.
                LocalExifExtractor.generateDerivatives(
                    context, contentUri, exifData?.orientation ?: 1
                )
            }

            val assetDate = exifData?.assetDate
                ?: videoInfo?.creationDateMillis?.takeIf { it > 0 }
                ?: System.currentTimeMillis()

            var isMotionPhoto = queueItem.isMotionPhoto
            var videoOffset = queueItem.videoOffset
            var videoSize = queueItem.videoSize
            var presentationTimestampUs = 0L

            if (!isVideo && queueItem.mimeType.startsWith("image/")) {
                val motionInfo = MotionPhotoDetector.detect(context, contentUri, queueItem.fileSize)
                if (motionInfo.isMotionPhoto) {
                    presentationTimestampUs = motionInfo.presentationTimestampUs
                    if (!isMotionPhoto || videoOffset <= 0L) {
                        isMotionPhoto = true
                        videoOffset = motionInfo.videoOffset
                        videoSize = motionInfo.videoSize
                        Log.i(
                            TAG,
                            "On-the-fly MotionPhoto detected for ${queueItem.filename}: format=${motionInfo.format}, offset=$videoOffset, size=$videoSize, ptsUs=$presentationTimestampUs"
                        )
                        database.uploadQueueDao().update(
                            queueItem.copy(
                                isMotionPhoto = true,
                                videoOffset = videoOffset,
                                videoSize = videoSize,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }

            var motionComponents: LocalExifExtractor.MotionPhotoComponents? = null
            if (isMotionPhoto && videoOffset > 0) {
                try {
                    val extracted = LocalExifExtractor.extractMotionPhotoComponents(
                        context, contentUri, videoOffset, videoSize
                    )
                    if (!extracted.stillFile.exists() || extracted.stillFile.length() <= 0L ||
                        !extracted.videoFile.exists() || extracted.videoFile.length() <= 0L
                    ) {
                        extracted.stillFile.delete()
                        extracted.videoFile.delete()
                        throw IllegalStateException("Extracted motion photo component is empty")
                    }
                    motionComponents = extracted
                    Log.i(
                        TAG,
                        "Extracted Motion Photo components for ${queueItem.filename}: still=${extracted.stillFile.length()}B, vid=${extracted.videoFile.length()}B, dur=${extracted.videoInfo.durationMs}ms, ptsUs=$presentationTimestampUs"
                    )
                } catch (e: Exception) {
                    // Never silently degrade a confirmed Motion Photo into a plain still upload (ISS-104).
                    Log.w(TAG, "Failed to extract Motion Photo components for ${queueItem.mediaStoreUri}: ${e.message}")
                    runCatching { pfd.close() }
                    derivatives.thumbPath?.let { java.io.File(it).delete() }
                    derivatives.medPath?.let { java.io.File(it).delete() }
                    val nextRetry = queueItem.retryCount + 1
                    val nextStatus = if (nextRetry <= MAX_AUTO_RETRIES) "PENDING" else "FAILED"
                    val now = System.currentTimeMillis()
                    val errMsg = "LIVE_PHOTO_VIDEO_EXTRACT_FAILED: ${e.message ?: "motion photo extract failed"}" +
                        if (nextStatus == "PENDING") " (自动重试 $nextRetry/$MAX_AUTO_RETRIES)" else ""
                    database.uploadQueueDao().update(
                        queueItem.copy(
                            status = nextStatus,
                            retryCount = nextRetry,
                            lastError = errMsg,
                            updatedAt = now,
                            nextAttemptAt = if (nextStatus == "PENDING") now + uploadRetryDelayMs(nextRetry, 0) else 0L
                        )
                    )
                    return@withContext Result.failure(
                        UploadFailedException("LIVE_PHOTO_VIDEO_EXTRACT_FAILED", errMsg)
                    )
                }
            }

            val (relativePathHint, bucketHint) = UploadMediaClassifier.queryPathHints(context, contentUri)
            val resolvedWidth = videoInfo?.width ?: exifData?.width ?: 0
            val resolvedHeight = videoInfo?.height ?: exifData?.height ?: 0
            val mightBePanorama = !isVideo && motionComponents == null && (
                queueItem.filename.contains("pano", ignoreCase = true) ||
                    (resolvedWidth > 0 && resolvedHeight > 0 &&
                        maxOf(resolvedWidth, resolvedHeight).toDouble() / minOf(resolvedWidth, resolvedHeight).toDouble() >= 1.8)
                )
            val hasGpano = if (mightBePanorama) {
                UploadMediaClassifier.hasGpanoXmp(context, contentUri)
            } else {
                false
            }
            val uploadSubtype = UploadMediaClassifier.classify(
                isVideo = isVideo,
                isLivePhoto = motionComponents != null,
                filename = queueItem.filename,
                relativePath = relativePathHint,
                bucketName = bucketHint,
                width = resolvedWidth,
                height = resolvedHeight,
                cameraMake = exifData?.make,
                cameraModel = exifData?.model,
                videoFrameRate = videoInfo?.frameRate,
                hasGpanoXmp = hasGpano
            )

            val metadataJson = JSONObject().apply {
                put("assetDate", assetDate)
                put("originalCreationDate", assetDate)
                put("width", resolvedWidth)
                put("height", resolvedHeight)
                put("orientation", exifData?.orientation ?: 1)
                put("itemType", itemType)
                // NOTE: `fileType` is intentionally overwritten in the Go core with `itemType`.
                // Apple stores a UTI there, never a MIME type (ISS-040).
                put("fileType", queueItem.mimeType)
                if (uploadSubtype.assetSubtype > 0) put("assetSubtype", uploadSubtype.assetSubtype)
                if (uploadSubtype.assetSubtypeV2 > 0) put("assetSubtypeV2", uploadSubtype.assetSubtypeV2)
                if (uploadSubtype.isScreenshot) put("isScreenshot", true)

                // Detailed Camera EXIF (photos only)
                exifData?.make?.let { put("make", it) }
                exifData?.model?.let { put("model", it) }
                exifData?.software?.let { put("software", it) }
                exifData?.lensModel?.let { put("lensModel", it) }
                exifData?.fNumber?.let { put("fNumber", it) }
                exifData?.exposureTime?.let { put("exposureTime", it) }
                exifData?.iso?.let { put("iso", it) }
                exifData?.focalLength?.let { put("focalLength", it) }
                exifData?.focalLength35?.let { put("focalLength35", it) }
                exifData?.altitude?.let { put("altitude", it) }
                exifData?.dateTimeOriginal?.let { put("dateTimeOriginal", it) }
                exifData?.offsetTimeOriginal?.let { put("offsetTimeOriginal", it) }
                val tzOffsetSeconds = exifData?.timeZoneOffsetSeconds
                    ?: (java.util.TimeZone.getDefault().getOffset(assetDate) / 1000)
                put("timeZoneOffsetSeconds", tzOffsetSeconds)
                put("localTimeZoneId", java.util.TimeZone.getDefault().id)
                exifData?.lat?.let { put("lat", it) }
                exifData?.lon?.let { put("lon", it) }

                // Motion Photo (Live Photo) attributes
                motionComponents?.let { mc ->
                    val mediaGroupId = java.util.UUID.randomUUID().toString()
                    val vidInfo = mc.videoInfo
                    val durNs = vidInfo.durationMs * 1_000_000L
                    val dispNs = if (presentationTimestampUs > 0L &&
                        (vidInfo.durationMs <= 0L || presentationTimestampUs < vidInfo.durationMs * 1_000L)
                    ) {
                        presentationTimestampUs * 1_000L
                    } else {
                        (vidInfo.durationMs / 2) * 1_000_000L
                    }

                    put("isLivePhoto", true)
                    put("livePhotoVideoPath", mc.videoFile.absolutePath)
                    put("mediaGroupId", mediaGroupId)
                    put("vidComplDurValue", durNs)
                    put("vidComplDurScale", 1_000_000_000L)
                    put("vidComplDispValue", dispNs)
                    put("vidComplDispScale", 1_000_000_000L)
                    put("vidComplWidth", vidInfo.width)
                    put("vidComplHeight", vidInfo.height)
                }

                // Videos carry no EXIF, so their coordinates come from MediaStore instead.
                // `lat`/`lon` are shared with the photo path: the Go core turns either into the
                // QuickTime ISO-6709 field for video and into the `{GPS}` plist for photos.
                if (isVideo) {
                    videoInfo?.latitude?.let { put("lat", it) }
                    videoInfo?.longitude?.let { put("lon", it) }
                }

                // Video attributes (videos only).
                //
                // `videoMake`/`videoModel`/`videoSoftware`/`lat`/`lon` are what the Go core writes
                // into the QuickTime `moov/meta` block. Apple renders a video's camera-info panel
                // from those atoms, not from EXIF, so without them the upload shows a duration and
                // no camera information (ISS-040).
                videoInfo?.codec?.let { put("codec", it) }
                videoInfo?.frameRate?.let { put("videoFrameRate", it) }
                if ((videoInfo?.durationMs ?: 0L) > 0) put("durationMs", videoInfo!!.durationMs)
                videoInfo?.make?.let { put("videoMake", it) }
                videoInfo?.model?.let { put("videoModel", it) }
                videoInfo?.software?.let { put("videoSoftware", it) }

                // Derivatives
                derivatives.thumbPath?.let { put("thumbPath", it) }
                if (derivatives.thumbWidth > 0) put("thumbWidth", derivatives.thumbWidth)
                if (derivatives.thumbHeight > 0) put("thumbHeight", derivatives.thumbHeight)
                derivatives.medPath?.let { put("medPath", it) }
                if (derivatives.medWidth > 0) put("medWidth", derivatives.medWidth)
                if (derivatives.medHeight > 0) put("medHeight", derivatives.medHeight)
            }.toString()

            val uploadPfd = if (motionComponents != null) {
                try {
                    pfd.close()
                    android.os.ParcelFileDescriptor.open(motionComponents.stillFile, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                } catch (e: Exception) {
                    pfd
                }
            } else {
                pfd
            }

            val rawFd = uploadPfd.detachFd()
            database.uploadQueueDao().update(queueItem.copy(status = "UPLOADING", updatedAt = System.currentTimeMillis()))

            // Claim the file *before* the bytes go out.
            //
            // The scan path skips anything with a fingerprint row, and this insert is what makes
            // that true. Writing it here rather than on success closes the window where a scan
            // running while this upload is in flight would enqueue the same file again. If the
            // upload then fails, the row stays with an empty `masterId`, meaning "attempted, never
            // confirmed" -- still invisible to the scan, and still retried, because the retry comes
            // from this queue row and not from a fresh scan.
            //
            // Must use the shared key builder: a locally-formatted key here would not match the one
            // the scan computed and the whole table would go unused.
            val fingerprintKey = app.acloudroid.qwq.feature.local.data.LocalAlbumRepository
                .buildFingerprintKey(
                    displayName = queueItem.filename,
                    size = queueItem.fileSize,
                    dateModifiedSeconds = queueItem.dateModified
                )
            try {
                database.uploadedFingerprintDao().insert(
                    app.acloudroid.qwq.feature.photos.data.db.UploadedFingerprintEntity(
                        contentKey = fingerprintKey,
                        masterId = "",
                        localSha256 = null,
                        sizeBytes = queueItem.fileSize,
                        uploadedAt = System.currentTimeMillis()
                    )
                )
            } catch (e: Exception) {
                // A bookkeeping failure must never abort an otherwise good upload; the only cost is
                // that this one file may be re-checked by the next scan.
                Log.w(TAG, "Failed to record upload fingerprint for ${queueItem.filename}: ${e.message}")
            }

            val progressKey = "photo_${queueItem.id}"
            uploadProgressTracker.setPreparing(queueItem.id, queueItem.filename, queueItem.fileSize)
            val jsonResultStr = try {
                // Large originals on 云上贵州 go through native MMCS inside the Go core, which
                // needs the "大文件上传" credentials installed first (they live only in memory
                // there and are lost on every process start).
                if (queueItem.fileSize > NativeUploadRepository.WEB_SINGLE_FILE_LIMIT_BYTES) {
                    nativeUploadRepository?.ensureRestored()
                }
                coroutineScope {
                    var prevSample: UploadSpeedSample? = null
                    val pollJob = launch {
                        while (isActive) {
                            val raw = Icloudcore.getPhotoUploadProgress(progressKey)
                            if (raw.isNotBlank()) {
                                val (parsed, nextSample) = PhotoProgressCodec.parse(
                                    taskId = queueItem.id,
                                    filename = queueItem.filename,
                                    rawJson = raw,
                                    fallbackTotalBytes = queueItem.fileSize,
                                    nowMs = System.currentTimeMillis(),
                                    prevSample = prevSample
                                )
                                prevSample = nextSample
                                if (parsed != null) {
                                    uploadProgressTracker.update(parsed)
                                }
                            }
                            delay(250L)
                        }
                    }
                    try {
                        Icloudcore.uploadPhotoAssetTracked(
                            progressKey,
                            rawFd.toLong(),
                            queueItem.filename,
                            queueItem.mimeType,
                            metadataJson
                        )
                    } finally {
                        pollJob.cancel()
                    }
                }
            } finally {
                Icloudcore.clearPhotoUploadProgress(progressKey)
                uploadProgressTracker.clear(queueItem.id)
                derivatives.thumbPath?.let { java.io.File(it).delete() }
                derivatives.medPath?.let { java.io.File(it).delete() }
                motionComponents?.stillFile?.delete()
                motionComponents?.videoFile?.delete()
            }

            val jsonResult = JSONObject(jsonResultStr)
            val success = jsonResult.optBoolean("success", false)

            if (success) {
                val masterId = jsonResult.optString("masterId", "")
                val assetId = jsonResult.optString("assetId", "")
                // True when the Go core found an existing `CPLMaster` for these exact bytes and
                // skipped the record creation. Still a success - just nothing new to fetch.
                val duplicate = jsonResult.optBoolean("duplicate", false)
                // Persist the SHA-256 the Go core used to sign `/assets/upload`. Without this the
                // first dedupe layer (`findBySha256`) never matched anything, because the column
                // stayed empty on every row.
                val localSha256 = jsonResult.optString("localSha256", "")
                database.uploadQueueDao().update(
                    queueItem.copy(
                        status = "SUCCESS",
                        localSha256 = localSha256.ifBlank { queueItem.localSha256 },
                        updatedAt = System.currentTimeMillis()
                    )
                )

                // Backfill the identifiers that only exist after a successful upload. `masterId`
                // is the record that makes this row useful beyond "don't upload again": it lets a
                // future reconcile pass tie local bytes back to the CloudKit record.
                //
                // DELIBERATELY NOT rolled back on failure above -- see the placeholder insert.
                try {
                    database.uploadedFingerprintDao().markConfirmed(
                        key = fingerprintKey,
                        masterId = masterId,
                        sha256 = localSha256.ifBlank { null }
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to confirm upload fingerprint for ${queueItem.filename}: ${e.message}")
                }

                if (queueItem.mediaStoreUri.contains("/cache/share_uploads/")) {
                    try {
                        val file = java.io.File(android.net.Uri.parse(queueItem.mediaStoreUri).path ?: "")
                        if (file.exists()) {
                            file.delete()
                            Log.d(TAG, "Cleaned up temporary share upload file: ${file.absolutePath}")
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to clean up temp share upload file: ${e.message}")
                    }
                }

                val warningsArr = jsonResult.optJSONArray("warnings")
                val warningsText = buildString {
                    if (warningsArr != null) {
                        for (i in 0 until warningsArr.length()) {
                            val w = warningsArr.optString(i).trim()
                            if (w.isNotEmpty()) {
                                if (isNotEmpty()) append("; ")
                                append(w)
                            }
                        }
                    }
                }
                // Attribution for the next time an upload renders grey / exclamation or drops
                // subtype metadata on Apple's side. Never log signed URLs (AGENTS 8.2).
                val okMsg = "upload ok master=$masterId asset=$assetId duplicate=$duplicate itemType=$itemType " +
                    "subtype=${uploadSubtype.assetSubtype}/${uploadSubtype.assetSubtypeV2} isSS=${uploadSubtype.isScreenshot} " +
                    "thumb=${derivatives.thumbPath != null} med=${derivatives.medPath != null} " +
                    "w=${videoInfo?.width ?: exifData?.width ?: 0} h=${videoInfo?.height ?: exifData?.height ?: 0} " +
                    "gps=${exifData?.lat != null || videoInfo?.latitude != null} original=$openedOriginal"
                Log.i(TAG, okMsg)
                if (warningsText.isNotEmpty()) {
                    val warnMsg = "upload warnings master=$masterId asset=$assetId file=${queueItem.filename}: $warningsText"
                    Log.w(TAG, warnMsg)
                    app.acloudroid.qwq.util.AppLogger.w(TAG, warnMsg)
                }

                if (!duplicate) {
                    // Post-upload idempotency guard: Trigger syncIncremental to pull asset back into local photo_assets
                    dataMutationMutex.withLock {
                        syncIncrementalLocked(100)
                    }
                }

                Result.success(
                    LocalUploadResult(
                        success = true,
                        masterId = masterId,
                        assetId = assetId,
                        fileChecksum = masterId
                    )
                )
            } else {
                val errCode = jsonResult.optString("errorCode", "UPLOAD_FAILED")
                val errMsg = jsonResult.optString("errorMsg", "Upload failed")
                // CloudKit business errors (e.g. HTTP 413 QUOTA_EXCEEDED) carry a suggested wait in
                // seconds; missing/0 means "use our own exponential backoff".
                val retryAfterSec = jsonResult.optInt("retryAfter", 0)
                val nextRetry = queueItem.retryCount + 1
                // Retrying cannot fix these: the user has to log in under 设置 → 大文件上传
                // (REGION_UPLOAD_LIMIT/NATIVE_*) or free up iCloud storage (QUOTA_EXCEEDED).
                val needsUser = errCode in NON_RETRYABLE_UPLOAD_CODES
                val nextStatus = if (!needsUser && nextRetry <= MAX_AUTO_RETRIES) "PENDING" else "FAILED"
                val now = System.currentTimeMillis()
                // Gate the next attempt: the worker's while-loop re-selects PENDING rows on every
                // iteration, so without this a 301-second retryAfter was burned through in seconds.
                val nextAttemptAt = if (nextStatus == "PENDING") {
                    now + uploadRetryDelayMs(nextRetry, retryAfterSec)
                } else 0L
                val errorMsg = if (errCode == "QUOTA_EXCEEDED") {
                    errMsg.ifBlank { "iCloud 储存空间已满，请清理空间或升级 iCloud+" }
                } else {
                    "$errCode: $errMsg" + if (nextStatus == "PENDING") " (自动重试 $nextRetry/$MAX_AUTO_RETRIES)" else ""
                }

                // Withdraw the pre-upload claim: these bytes are NOT in the cloud.
                //
                // The placeholder is written before the call for one reason only -- to stop a
                // concurrent scan from enqueueing the same file twice. It was never proof that the
                // upload landed, and leaving it behind after a failure made it exactly that: the
                // claim outlived the queue row, so after MAX_AUTO_RETRIES the file sat in the queue
                // as FAILED *and* was skipped by every later scan. Weak-network uploads (a 6 MB
                // HEIC times out easily outdoors) hit the ceiling in one session and were stranded
                // permanently (ISS-069).
                //
                // Done unconditionally, not just on the FAILED transition: while the queue row
                // still exists `findByUri` is what prevents double-enqueue, so dropping the claim
                // early costs nothing and keeps the table honest at all times.
                try {
                    database.uploadedFingerprintDao().withdrawUnconfirmed(fingerprintKey)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to withdraw upload fingerprint for ${queueItem.filename}: ${e.message}")
                }

                database.uploadQueueDao().update(
                    queueItem.copy(
                        status = nextStatus,
                        retryCount = nextRetry,
                        lastError = errorMsg,
                        updatedAt = now,
                        nextAttemptAt = nextAttemptAt
                    )
                )
                Log.w(
                    TAG,
                    "Upload failed for ${queueItem.filename} ($errCode: $errMsg). Retry $nextRetry/$MAX_AUTO_RETRIES -> status=$nextStatus" +
                        if (nextAttemptAt > 0) " nextAttemptIn=${(nextAttemptAt - now) / 1000}s" else ""
                )
                Result.failure(UploadFailedException(errCode, "$errCode: $errMsg"))
            }
        }

    /**
     * Releases fingerprints that were claimed for an upload that never landed.
     *
     * ## Why this exists
     *
     * A claim (`masterId = ''`) is written before the Go call purely to stop a concurrent scan from
     * enqueueing the same file twice. [uploadPhotoFromQueue] withdraws it on failure, so in a
     * correct build this has nothing to do. It stays because the bug it repairs was **silent and
     * permanent**: a placeholder outliving its queue row made every later scan skip the file, so an
     * already-affected install would keep a photo un-backed-up forever with no error anywhere
     * (ISS-069).
     *
     * ## Rule
     *
     * A claim is only released when **no** queue row proves it is still alive:
     *
     * | Queue row for the file | Action |
     * | --- | --- |
     * | none | withdraw -- nothing is working on it |
     * | `PENDING` / `UPLOADING` | keep -- a live attempt will confirm or withdraw it itself |
     * | `FAILED` | withdraw -- it burned every retry and is not in the cloud |
     *
     * Erring towards withdrawal matters more than erring towards keeping: a wrongly withdrawn claim
     * costs at most one wasted upload (Go's `masterRecordExists()` still prevents a duplicate
     * record), whereas a wrongly kept one strands a file indefinitely.
     *
     * @return how many claims were released, for logging.
     */
    suspend fun healUnconfirmedFingerprints(): Int = withContext(Dispatchers.IO) {
        if (isWiping) return@withContext 0

        val dao = database.uploadedFingerprintDao()
        val unconfirmed = dao.countUnconfirmed()
        if (unconfirmed == 0) return@withContext 0

        // `key -> status` for every known queue row. A key absent from this map has no queue row.
        val queueStatusByKey = HashMap<String, String>()
        for (task in database.uploadQueueDao().getAllTasks()) {
            val key = app.acloudroid.qwq.feature.local.data.LocalAlbumRepository
                .buildFingerprintKey(task.filename, task.fileSize, task.dateModified)
            queueStatusByKey[key] = task.status
        }

        // Unconfirmed fingerprints are rare (normally zero), so an unfiltered scan is cheap.
        var healed = 0
        for (contentKey in FingerprintHealing.keysToWithdraw(
            unconfirmedKeys = dao.getAllUnconfirmed().map { it.contentKey },
            queueStatusByKey = queueStatusByKey
        )) {
            try {
                dao.withdrawUnconfirmed(contentKey)
                healed++
            } catch (e: Exception) {
                Log.w(TAG, "heal: withdraw failed for $contentKey: ${e.message}")
            }
        }

        if (healed > 0) {
            Log.i(
                TAG,
                "healUnconfirmedFingerprints: released $healed/$unconfirmed stale claims " +
                    "(queued rows were left alone) - these files are eligible for upload again"
            )
        } else {
            Log.d(TAG, "healUnconfirmedFingerprints: $unconfirmed claim(s) still backed by a live queue row")
        }
        healed
    }

    @Volatile
    var isWiping: Boolean = false
        private set

    /**
     * Blocks all further network work ahead of a wipe. Must be called before [wipeAllData].
     *
     * Setting this first is what makes the teardown race-free: `RemoteMediator` checks it at the
     * top of every `load()`, so once it is true no new page can be requested, and any APPEND
     * already past that check will be awaited by the caller's `stopSync()` before the tables are
     * dropped.
     */
    private val _wipeGeneration = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val wipeGeneration: kotlinx.coroutines.flow.StateFlow<Long> = _wipeGeneration

    fun beginWipe() {
        isWiping = true
        Log.i(TAG, "Session teardown started - blocking all photo network entry points")
    }

    /** Re-enables network work once the wipe is finished (including on the failure path). */
    fun endWipe() {
        isWiping = false
        Log.i(TAG, "Session teardown finished - photo network entry points re-enabled")
    }

    /**
     * Rejects network work while [isWiping] is set.
     *
     * Callers return this as a *failure* rather than silently succeeding: a silent success would
     * look like "0 photos" and let the UI render an empty-but-healthy grid.
     */
    private fun wipeBlocked(): Result<Unit>?
        = if (isWiping) Result.failure(Exception("正在退出登录，已暂停照片同步")) else null

    /**
     * Public read-only view of the wipe guard for [MonthScanEngine].
     *
     * The scan must abort mid-walk when a logout teardown starts, otherwise it would keep writing
     * rows for an account that is being wiped from underneath it (P2-018).
     */
    internal fun isWipeInProgress(): Boolean = isWiping

    /**
     * Clears everything this feature owns locally so the next login starts from a clean slate.
     *
     * Photo rows are keyed by CloudKit `recordName` and `sync_state` holds a `syncToken` /
     * `continuationMarker` minted by a specific account — neither is meaningful for a different
     * Apple ID or region. Leaving them behind makes the fresh session look "already synced" and
     * then fail every URL refresh against records it cannot see (P2-018).
     *
     * Only the data layer is touched here; WebView cookies and the credential vault stay with the
     * caller so the teardown order remains explicit. The caller must set [isWiping] *before*
     * calling this.
     *
     * @return true when the wipe completed without an exception.
     */
    suspend fun wipeAllData(): Boolean = withContext(Dispatchers.IO) {
        try {
            // Clear the sync cursor first: if the second statement fails we have at worst lost the
            // cursor (a full re-fetch) rather than kept a token pointing at deleted rows.
            syncStateDao.clearAll()
            scanStateDao.clearAll()
            photoMonthIndexDao.clearAll()
            photoDao.clearAll()
            database.scanSeenIdDao().clearAll()
            database.purgedIdDao().clearAll()
            database.uploadQueueDao().clearAll()
            database.uploadedFingerprintDao().clearAll()
            database.batchDownloadDao().clearAll()
            database.photoCollectionDao().clearAllCollections()
            database.photoAiDao().clearAllAiTables()
            runCatching {
                java.io.File(appContext.filesDir, "ai_index").deleteRecursively()
                java.io.File(appContext.filesDir, "ai_avatars").deleteRecursively()
                MediaStoreDownloader.clearShareCache(appContext)
            }

            // In-memory refresh bookkeeping refers to masters that no longer exist.
            memoryUrlCache.clear()
            pendingUrlUpdates.clear()
            refreshMutex.withLock {
                recentRefreshes.clear()
                inFlightRefreshes.clear()
            }

            // Same for the grid refresher: any waiter still parked here belongs to the account
            // that was just wiped, and its masterId will never resolve. Complete them with a
            // failure instead of dropping the map entry, so no caller waits out the 30 s timeout.
            gridRefresher.abortAll(Exception("Session wiped while refreshing URLs"))

            _wipeGeneration.value += 1L
            Log.i(TAG, "Photo database wiped (all tables + scan/purge/upload state)")
            app.acloudroid.qwq.util.AppLogger.i(TAG, "Photo database wiped")
            true
        } catch (e: Exception) {
            Log.e(TAG, "wipeAllData failed", e)
            false
        }
    }

    // ----------------------------------------------------------------------------------------
    // Albums, Folders, Smart Albums, People & Memories (Phase P2)
    // ----------------------------------------------------------------------------------------

    internal fun collectionsRepoForAi(): PhotoCollectionsRepo = collectionsRepo

    fun observeAllAlbumsWithStats() = collectionsRepo.observeAllAlbumsWithStats()

    fun observeAlbumPhotos(albumId: String, includeHidden: Boolean = false) =
        collectionsRepo.observeAlbumPhotos(albumId, includeHidden)

    fun observeVerifiedPeopleWithStats() = collectionsRepo.observeVerifiedPeopleWithStats()

    fun observeUnnamedLocalPeopleWithStats() = collectionsRepo.observeUnnamedLocalPeopleWithStats()

    fun observeAiFaceSummaries(assetId: String) = database.photoAiDao().observeFaceSummariesForAsset(assetId)

    fun observeOcrText(assetId: String) = database.photoAiDao().observeOcrForAsset(assetId)

    suspend fun getPhotosByIds(ids: List<String>): List<PhotoAssetEntity> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        ids.chunked(500).flatMap { photoDao.getPhotosByIds(it) }
    }

    fun observePersonPhotos(personId: String) = collectionsRepo.observePersonPhotos(personId)

    fun observeMemoriesWithCover() = collectionsRepo.observeMemoriesWithCover()

    fun observeMemoryPhotos(memoryId: String) = collectionsRepo.observeMemoryPhotos(memoryId)

    fun observeFavoritePhotos() = collectionsRepo.observeFavoritePhotos()

    fun observeGeoPhotoCount(): Flow<Int> = photoDao.observeGeoPhotoCount()

    fun observeGeoPhotos(): Flow<List<app.acloudroid.qwq.feature.photos.data.db.PhotoGeoPointRow>> =
        photoDao.observeGeoPhotos()

    fun observeMediaTypePhotos(mediaType: String) = collectionsRepo.observeMediaTypePhotos(mediaType)

    fun observeSmartAlbumRelationCounts() = collectionsRepo.observeSmartAlbumRelationCounts()

    fun observeFavoriteCount() = collectionsRepo.observeFavoriteCount()

    fun observeMediaTypeCount(mediaType: String) = collectionsRepo.observeMediaTypeCount(mediaType)

    suspend fun getMemoryById(memoryId: String) = collectionsRepo.getMemoryById(memoryId)

    suspend fun getAlbumById(albumId: String) = collectionsRepo.getAlbumById(albumId)

    suspend fun getPersonById(personId: String) = collectionsRepo.getPersonById(personId)

    suspend fun getRecentPhotosForPicker(limit: Int = 200) = collectionsRepo.getRecentPhotosForPicker(limit)

    suspend fun syncAlbumsList() = collectionsRepo.syncAlbumsList()

    suspend fun syncAlbumAssetsPage(albumId: String, continuationMarker: String? = null, limit: Int = 100) =
        collectionsRepo.syncAlbumAssetsPage(albumId, continuationMarker, limit)

    suspend fun syncSmartAlbumPage(type: SmartAlbumType, continuationMarker: String? = null, limit: Int = 200) =
        collectionsRepo.syncSmartAlbumPage(type, continuationMarker, limit)

    private val screenshotMigrationInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    suspend fun repairMissedScreenshotTags(
        onlyAppUploaded: Boolean = false,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<ScreenshotRepairResult> =
        collectionsRepo.repairMissedScreenshotTags(
            onlyAppUploaded = onlyAppUploaded,
            onProgress = onProgress
        )

    /**
     * Silent one-time upgrade migration (ISS-103): backfills `assetSubtypeV2 = 3` and Screenshot
     * EXIF/TIFF/PNG markers exclusively for screenshots uploaded by this app (`uploaded_fingerprints`).
     *
     * Marks migration done only when every candidate succeeds (or none exist); transient failures
     * automatically retry on the next sync. Users wanting a full-library backfill (e.g. screenshots
     * from other devices) can still trigger [repairMissedScreenshotTags] manually in Settings.
     */
    suspend fun runOneTimeAppUploadedScreenshotMigrationIfNeeded(
        appSettings: app.acloudroid.qwq.data.settings.AppSettings
    ) {
        val targetVersion = app.acloudroid.qwq.data.settings.AppSettings.CURRENT_SCREENSHOT_SUBTYPE_MIGRATION_VERSION
        if (appSettings.screenshotSubtypeMigrationVersion >= targetVersion) return
        if (!sessionManager.isLoggedIn() || isWipeInProgress()) return
        if (!screenshotMigrationInFlight.compareAndSet(false, true)) return
        try {
            if (appSettings.screenshotSubtypeMigrationVersion >= targetVersion) return
            val res = repairMissedScreenshotTags(onlyAppUploaded = true)
            res.onSuccess { summary ->
                if (summary.failed == 0) {
                    appSettings.markScreenshotSubtypeMigrationDone(targetVersion)
                    Log.i(
                        TAG,
                        "One-time screenshot subtype migration v$targetVersion done: " +
                            "total=${summary.totalCandidates} patched=${summary.patched} already=${summary.alreadyTagged}"
                    )
                } else {
                    Log.w(
                        TAG,
                        "One-time screenshot subtype migration partial failure (${summary.failed}/${summary.totalCandidates}); will retry on next sync"
                    )
                }
            }.onFailure { err ->
                Log.w(TAG, "One-time screenshot subtype migration deferred: ${err.message}")
            }
        } finally {
            screenshotMigrationInFlight.set(false)
        }
    }

    suspend fun syncScreenshotAssetIdsForAi(
        maxPages: Int = 80,
        coverDownToAssetDateMs: Long? = null,
        refreshHeadIfComplete: Boolean = true,
        onPageProgress: ((cachedTotal: Int) -> Unit)? = null
    ) = collectionsRepo.syncScreenshotAssetIdsForAi(
        maxPages = maxPages,
        coverDownToAssetDateMs = coverDownToAssetDateMs,
        refreshHeadIfComplete = refreshHeadIfComplete,
        onPageProgress = onPageProgress
    )

    suspend fun syncCollections(forceFull: Boolean = false, onProgress: ((CollectionsSyncProgress) -> Unit)? = null) =
        if (sessionManager.isDemoMode) {
            Result.success(CollectionsSyncProgress(pagesFetched = 1, albumsCount = 2, personsCount = 0, memoriesCount = 0))
        } else {
            collectionsRepo.syncCollections(forceFull, onProgress)
        }

    suspend fun ensureFaceCropUrlsFresh() =
        if (sessionManager.isDemoMode) Unit else collectionsRepo.ensureFaceCropUrlsFresh()

    suspend fun hydrateMemoryAssets(memoryId: String) =
        if (sessionManager.isDemoMode) Unit else collectionsRepo.hydrateMemoryAssets(memoryId)

    suspend fun setPhotoFavorite(photoId: String, targetFavorite: Boolean): Result<PhotoAssetEntity> =
        if (sessionManager.isDemoMode) {
            withContext(Dispatchers.IO) {
                dataMutationMutex.withLock {
                    val existing = photoDao.getPhotoById(photoId)
                        ?: return@withLock Result.failure(IllegalArgumentException("Photo not found: $photoId"))
                    photoDao.updateFavoriteState(photoId, targetFavorite, existing.recordChangeTag)
                    val favAlbumId = SmartAlbumType.FAVORITE.virtualAlbumId
                    if (targetFavorite) {
                        database.photoCollectionDao().upsertRelations(
                            listOf(
                                app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumRelationEntity(
                                    albumId = favAlbumId,
                                    assetId = photoId,
                                    relationRecordName = "$photoId-IN-$favAlbumId",
                                    position = System.currentTimeMillis()
                                )
                            )
                        )
                    } else {
                        database.photoCollectionDao().deleteAlbumAssetLinks(favAlbumId, listOf(photoId))
                    }
                    Result.success(existing.copy(isFavorite = targetFavorite))
                }
            }
        } else {
            collectionsRepo.setPhotoFavorite(photoId, targetFavorite)
        }

    suspend fun createAlbum(name: String, parentFolderId: String = "", isFolder: Boolean = false) =
        if (sessionManager.isDemoMode) {
            withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val entity = app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumEntity(
                    id = "demo_album_$now",
                    name = name.trim().ifBlank { "Album" },
                    albumType = if (isFolder) 3 else 0,
                    parentId = parentFolderId,
                    position = now,
                    updatedAt = now
                )
                database.photoCollectionDao().upsertAlbums(listOf(entity))
                Result.success(entity)
            }
        } else {
            collectionsRepo.createAlbum(name, parentFolderId, isFolder)
        }

    suspend fun renameAlbum(albumId: String, newName: String) =
        collectionsRepo.renameAlbum(albumId, newName)

    suspend fun deleteAlbum(albumId: String) = collectionsRepo.deleteAlbum(albumId)

    suspend fun addPhotosToAlbum(albumId: String, assetIds: List<String>) =
        if (sessionManager.isDemoMode) {
            withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val rels = assetIds.mapIndexed { idx, id ->
                    app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumRelationEntity(
                        albumId = albumId,
                        assetId = id,
                        relationRecordName = "demo_rel_${albumId}_${id}_$now",
                        position = now + idx
                    )
                }
                database.photoCollectionDao().upsertRelations(rels)
                Result.success(rels.size)
            }
        } else {
            collectionsRepo.addPhotosToAlbum(albumId, assetIds)
        }

    suspend fun removePhotosFromAlbum(albumId: String, assetIds: List<String>) =
        collectionsRepo.removePhotosFromAlbum(albumId, assetIds)

    suspend fun searchInAppPhotosPage(
        rawQuery: String,
        typeFilter: PhotoSearchMediaTypeFilter = PhotoSearchMediaTypeFilter.ALL,
        after: Pair<Long, String>? = null,
        limit: Int = 180
    ) = collectionsRepo.searchInAppPhotosPage(rawQuery, typeFilter, after, limit)

    /** One item currently in CloudKit Photos "Recently Deleted" with its server expunge timestamp. */
    data class RecentlyDeletedPhotoItem(
        val photo: PhotoAssetEntity,
        val dateExpunged: Long
    )

    data class RecentlyDeletedPage(
        val items: List<RecentlyDeletedPhotoItem>,
        val continuationMarker: String?,
        val hasMore: Boolean
    )

    /**
     * Fetches one page of photos in iCloud Photos "Recently Deleted" without inserting them into
     * the live gallery Room table. Works for both Global (`icloud.com`) and China (`icloud.com.cn`).
     */
    suspend fun fetchRecentlyDeletedPhotosPage(
        continuationMarker: String? = null,
        limit: Int = 100
    ): Result<RecentlyDeletedPage> = withContext(Dispatchers.IO) {
        if (isWiping) return@withContext Result.failure(Exception("Account wipe in progress"))
        if (sessionManager.isDemoMode) {
            return@withContext Result.success(RecentlyDeletedPage(emptyList(), null, false))
        }
        ensureGoSession().onFailure { return@withContext Result.failure(it) }
        try {
            val marker = continuationMarker.orEmpty()
            var jsonStr = Icloudcore.fetchRecentlyDeletedPhotos(marker, limit.toLong())
            if (isAuthError(jsonStr)) {
                ensureGoSession(force = true).onFailure { return@withContext Result.failure(it) }
                jsonStr = Icloudcore.fetchRecentlyDeletedPhotos(marker, limit.toLong())
            }
            val json = JSONObject(jsonStr)
            if (!json.optBoolean("success", false)) {
                return@withContext Result.failure(Exception(json.optString("errorMessage", "获取最近删除失败")))
            }
            val arr = json.optJSONArray("photos")
            val now = System.currentTimeMillis()
            val generation = sessionManager.getSessionGeneration()
            val items = mutableListOf<RecentlyDeletedPhotoItem>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { continue }
                    val masterId = obj.optString("masterId").ifBlank { id }
                    val filename = obj.optString("filename").ifBlank { id }
                    val assetDate = obj.optLong("assetDate", 0L)
                    val addedDate = obj.optLong("addedDate", assetDate)
                    val dateExpunged = obj.optLong("dateExpunged", 0L)
                    val thumbUrl = obj.optString("thumbUrl").ifBlank { null }
                    val medUrl = obj.optString("medUrl").ifBlank { null }
                    val origUrl = obj.optString("originalUrl").ifBlank { null }
                    val vidUrl = obj.optString("videoComplUrl").ifBlank { null }
                    val entity = PhotoAssetEntity(
                        id = id,
                        masterId = masterId,
                        filename = filename,
                        assetDate = assetDate,
                        addedDate = addedDate,
                        isFavorite = obj.optBoolean("isFavorite", false),
                        isHidden = obj.optBoolean("isHidden", false),
                        duration = obj.optLong("duration", 0L),
                        mediaType = obj.optString("mediaType", "IMAGE").ifBlank { "IMAGE" },
                        itemType = obj.optString("itemType", ""),
                        width = obj.optInt("width", 0),
                        height = obj.optInt("height", 0),
                        size = obj.optLong("size", 0L),
                        videoComplSize = obj.optLong("videoComplSize", 0L),
                        thumbUrl = thumbUrl,
                        medUrl = medUrl,
                        originalUrl = origUrl,
                        videoComplUrl = vidUrl,
                        urlFetchedAt = now,
                        sessionGeneration = generation,
                        recordChangeTag = obj.optString("recordChangeTag").ifBlank { null }
                    )
                    // Seed in-memory URL cache so Coil can display trashed thumbnails immediately
                    // without writing trashed rows into Room's live photo_assets table.
                    if (thumbUrl != null || medUrl != null || origUrl != null || vidUrl != null) {
                        memoryUrlCache[masterId] = CachedRefreshedUrls(
                            RefreshedUrls(thumbUrl, medUrl, origUrl, vidUrl, entity.videoComplSize),
                            now,
                            generation
                        )
                    }
                    items += RecentlyDeletedPhotoItem(photo = entity, dateExpunged = dateExpunged)
                }
            }
            val nextMarker = json.optString("continuationMarker").ifBlank { null }
            val hasMore = json.optBoolean("hasMore", !nextMarker.isNullOrBlank())
            Result.success(RecentlyDeletedPage(items = items, continuationMarker = nextMarker, hasMore = hasMore))
        } catch (e: Exception) {
            Log.e(TAG, "fetchRecentlyDeletedPhotosPage error", e)
            Result.failure(e)
        }
    }

    /** Moves [assetIds] to iCloud Photos Recently Deleted (`isDeleted = 1`) and purges them from local Room. */
    suspend fun trashPhotos(assetIds: List<String>): Result<List<String>> = withContext(Dispatchers.IO) {
        val unique = assetIds.distinct().filter { it.isNotBlank() }
        if (unique.isEmpty()) return@withContext Result.success(emptyList())
        if (isWiping) return@withContext Result.failure(Exception("Account wipe in progress"))
        if (sessionManager.isDemoMode) {
            dataMutationMutex.withLock { purgeTrashed(unique.toSet()) }
            return@withContext Result.success(unique)
        }
        ensureGoSession().onFailure { return@withContext Result.failure(it) }
        try {
            val payload = JSONArray().apply { unique.forEach { put(it) } }.toString()
            var jsonStr = Icloudcore.trashPhotos(payload)
            if (isAuthError(jsonStr)) {
                ensureGoSession(force = true).onFailure { return@withContext Result.failure(it) }
                jsonStr = Icloudcore.trashPhotos(payload)
            }
            val json = JSONObject(jsonStr)
            val succeeded = parseJsonStringList(json.optJSONArray("succeededIds"))
            if (!json.optBoolean("success", false) && succeeded.isEmpty()) {
                return@withContext Result.failure(Exception(json.optString("errorMessage", "移入最近删除失败")))
            }
            if (succeeded.isNotEmpty()) {
                dataMutationMutex.withLock {
                    purgeTrashed(succeeded.toSet())
                }
            }
            Result.success(succeeded)
        } catch (e: Exception) {
            Log.e(TAG, "trashPhotos error", e)
            Result.failure(e)
        }
    }

    /** Restores [items] from Recently Deleted (`isDeleted = 0`) and re-inserts them cleanly into Room. */
    suspend fun recoverPhotos(items: List<PhotoAssetEntity>): Result<List<String>> = withContext(Dispatchers.IO) {
        val unique = items.distinctBy { it.id }.filter { it.id.isNotBlank() }
        if (unique.isEmpty()) return@withContext Result.success(emptyList())
        if (isWiping) return@withContext Result.failure(Exception("Account wipe in progress"))
        ensureGoSession().onFailure { return@withContext Result.failure(it) }
        try {
            val payload = JSONArray().apply { unique.forEach { put(it.id) } }.toString()
            var jsonStr = Icloudcore.recoverPhotos(payload)
            if (isAuthError(jsonStr)) {
                ensureGoSession(force = true).onFailure { return@withContext Result.failure(it) }
                jsonStr = Icloudcore.recoverPhotos(payload)
            }
            val json = JSONObject(jsonStr)
            val succeeded = parseJsonStringList(json.optJSONArray("succeededIds"))
            if (!json.optBoolean("success", false) && succeeded.isEmpty()) {
                return@withContext Result.failure(Exception(json.optString("errorMessage", "恢复照片失败")))
            }
            if (succeeded.isNotEmpty()) {
                val succeededSet = succeeded.toSet()
                val restoredRows = unique.filter { it.id in succeededSet }
                val idsToForget = buildList {
                    restoredRows.forEach {
                        add(it.id)
                        add(it.masterId)
                    }
                }
                dataMutationMutex.withLock {
                    forgetPurged(idsToForget)
                    if (restoredRows.isNotEmpty()) {
                        photoDao.upsertAll(restoredRows)
                        val touchedMonths = restoredRows.map { it.yearMonth }.distinct()
                        rebuildMonthIndexFor(touchedMonths)
                    }
                }
            }
            Result.success(succeeded)
        } catch (e: Exception) {
            Log.e(TAG, "recoverPhotos error", e)
            Result.failure(e)
        }
    }

    /** Permanently deletes [assetIds] from iCloud Photos (`isExpunged = 1`). Cannot be undone. */
    suspend fun expungePhotos(assetIds: List<String>): Result<List<String>> = withContext(Dispatchers.IO) {
        val unique = assetIds.distinct().filter { it.isNotBlank() }
        if (unique.isEmpty()) return@withContext Result.success(emptyList())
        if (isWiping) return@withContext Result.failure(Exception("Account wipe in progress"))
        ensureGoSession().onFailure { return@withContext Result.failure(it) }
        try {
            val payload = JSONArray().apply { unique.forEach { put(it) } }.toString()
            var jsonStr = Icloudcore.expungePhotos(payload)
            if (isAuthError(jsonStr)) {
                ensureGoSession(force = true).onFailure { return@withContext Result.failure(it) }
                jsonStr = Icloudcore.expungePhotos(payload)
            }
            val json = JSONObject(jsonStr)
            val succeeded = parseJsonStringList(json.optJSONArray("succeededIds"))
            if (!json.optBoolean("success", false) && succeeded.isEmpty()) {
                return@withContext Result.failure(Exception(json.optString("errorMessage", "永久删除失败")))
            }
            Result.success(succeeded)
        } catch (e: Exception) {
            Log.e(TAG, "expungePhotos error", e)
            Result.failure(e)
        }
    }

    private fun parseJsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optString(i).trim()
            if (v.isNotEmpty()) out += v
        }
        return out
    }

    companion object {
        private const val TAG = "PhotoRepository"
        const val KEY_PRIMARY_SYNC = "PRIMARY_SYNC"

        /**
         * How many ids of a pending purge are printed before the deletion runs.
         *
         * The reconcile pass is the only place a live row can disappear, so the ids are logged
         * beforehand. Printing thousands of 36-character ids would drown the log, and the count is
         * enough to correlate with the database afterwards.
         */
        private const val PURGE_LOG_SAMPLE = 10

        /**
         * Window within which a successful URL refresh for a given master is reused instead of
         * hitting `/records/lookup` again (P2-008).
         */
        private const val REFRESH_DEDUP_WINDOW_MS = 5 * 60 * 1000L

        /**
         * Hard ceiling on a single in-flight URL refresh.
         *
         * A normal `/records/lookup` completes in 1–2 s; 30 s is ~15x that, so a healthy request is
         * never cut short. What it does catch is the pathological case that used to require killing
         * the app: `inFlightRefreshes` is process-local, and before this timeout a refresh that
         * never returned kept its map entry forever, so every later caller for that master awaited
         * a dead `Deferred` and the whole thumbnail grid stopped rendering. See the comment on the
         * Layer 1 join in [refreshUrlsForMaster].
         */
        private const val REFRESH_INFLIGHT_TIMEOUT_MS = 30_000L

        /**
         * How long the grid-refresh consumer waits for more work before firing a batch.
         *
         * Short on purpose. The first screen of the grid is ~24 cells, so a burst normally closes
         * on [GRID_REFRESH_MAX_BATCH] well before this fires; the timeout only bounds the latency
         * of a caller that arrives alone.
         */
        private const val GRID_REFRESH_COALESCE_MS = 200L

        /**
         * Most masters sent in one grid refresh batch.
         *
         * Matches the first screen of the grid: large enough that a normal scroll is one
         * `/records/lookup`, small enough that the response stays small.
         */
        private const val GRID_REFRESH_MAX_BATCH = 20

        /**
         * How many months' cover URLs are re-minted per batched `/records/lookup`.
         *
         * Covers are fetched one image at a time (sequentially) within a batch, so this does not
         * control download parallelism — it controls how many signatures are refreshed together.
         * Go's `refreshAssetUrls` already accepts a JSON array, so a batch is one round trip.
         * 50 keeps each lookup's response small while still covering a 200-month library in four
         * calls instead of two hundred (AGENTS §6.2).
         */
        private const val COVER_PREFETCH_BATCH = 50
        private const val LOCATION_BACKFILL_BATCH_SIZE = 200
        private const val KEY_GEO_INDEX_VERSION = "geo_index_version"
        private const val CURRENT_GEO_INDEX_VERSION = "3"

        /**
         * How long a fetched EXIF payload stays authoritative.
         *
         * Long on purpose: EXIF describes the capture itself, which never changes. A day only
         * exists so that metadata Apple re-writes server-side (e.g. after an edit) eventually
         * refreshes. Cached *negatives* ignore this value entirely — see `readMetadataFromDb`.
         */
        private const val METADATA_TTL_MS: Long = 24L * 60 * 60 * 1000

        private const val MAX_AUTO_RETRIES = 3

        /** Go-core upload error codes (errors.go) that only the user can resolve. */
        private val NON_RETRYABLE_UPLOAD_CODES = setOf(
            "REGION_UPLOAD_LIMIT",
            "NATIVE_AUTH_EXPIRED",
            "NATIVE_ACCOUNT_MISMATCH",
            // CloudKit answers /assets/upload with HTTP 413 + serverErrorCode=QUOTA_EXCEEDED when the
            // iCloud storage quota is exhausted. No number of retries frees space.
            "QUOTA_EXCEEDED",
            // photosupload/putAsset explicitly answered isRetryable=false (e.g. unsupported media).
            "PUT_ASSET_REJECTED"
        )

        /**
         * Wait before the next automatic upload retry.
         *
         * Honours CloudKit's `retryAfter` seconds when present (clamped to 5s..1h so a bogus value
         * cannot strand the row); otherwise 30s, 60s, 120s by retry number.
         */
        private fun uploadRetryDelayMs(retryNumber: Int, retryAfterSec: Int): Long {
            if (retryAfterSec > 0) {
                return retryAfterSec.coerceIn(5, 3600) * 1000L
            }
            return (30_000L shl (retryNumber - 1).coerceIn(0, 4)).coerceAtMost(30L * 60 * 1000)
        }
        /**
         * Matches an explicit HTTP status token such as `HTTP 401`, `status:421`, `StatusCode=401`.
         * The `\b` word boundary prevents accidental hits inside longer digit/base64 runs.
         */
        private val AUTH_STATUS_REGEX =
            Regex("""(?:HTTP|status|StatusCode)\s*[:=]?\s*(?:401|421)\b""", RegexOption.IGNORE_CASE)
    }
}
