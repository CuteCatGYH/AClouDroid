package app.acloudroid.qwq.feature.photos.ui

import android.app.Application
import app.acloudroid.qwq.R
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.util.AppErrorFormatter
import app.acloudroid.qwq.feature.photos.ai.work.AiIndexScheduler
import app.acloudroid.qwq.feature.photos.ai.work.HybridSearchFusion
import app.acloudroid.qwq.feature.photos.ai.work.SearchMatchOrigin
import app.acloudroid.qwq.feature.photos.data.MediaStoreDownloader
import app.acloudroid.qwq.feature.photos.data.MonthScanEngine
import app.acloudroid.qwq.feature.photos.data.PhotoSearchMediaTypeFilter
import app.acloudroid.qwq.feature.photos.data.ScanProgress
import app.acloudroid.qwq.feature.photos.data.SearchQueryKind
import app.acloudroid.qwq.feature.photos.data.SmartAlbumType
import app.acloudroid.qwq.feature.photos.data.db.AiIndexStatsRow
import app.acloudroid.qwq.feature.photos.data.db.AlbumWithStats
import app.acloudroid.qwq.feature.photos.data.db.MemoryWithCover
import app.acloudroid.qwq.feature.photos.data.db.PersonWithStats
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMonthIndexEntity
import app.acloudroid.qwq.provider.ParsedPickerSearch
import app.acloudroid.qwq.provider.PickerDateRange
import app.acloudroid.qwq.provider.PickerQueryHelper
import app.acloudroid.qwq.feature.photos.work.ScanNotificationHelper
import app.acloudroid.qwq.feature.photos.work.ScanScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

enum class PhotosSubTab {
    LIBRARY,
    ALBUMS,
    PEOPLE,
    MEMORIES
}

sealed interface PhotosDetailRoute {
    data class SmartAlbum(val type: SmartAlbumType) : PhotosDetailRoute
    data class UserAlbum(val albumId: String) : PhotosDetailRoute
    data class Person(val personId: String) : PhotosDetailRoute
    data class Memory(val memoryId: String) : PhotosDetailRoute
}

data class MemoryWebTarget(
    val url: String,
    val title: String? = null
)

data class PhotosSearchSuggestions(
    val dateRange: PickerDateRange? = null,
    val smartAlbums: List<SmartAlbumType> = emptyList(),
    val people: List<PersonWithStats> = emptyList(),
    val memories: List<MemoryWithCover> = emptyList(),
    val albums: List<AlbumWithStats> = emptyList()
)

data class PhotosRecentlyDeletedUiState(
    val isOpen: Boolean = false,
    val items: List<app.acloudroid.qwq.feature.photos.data.PhotoRepository.RecentlyDeletedPhotoItem> = emptyList(),
    val isLoading: Boolean = false,
    val isOperating: Boolean = false,
    val hasMore: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val errorMessage: String? = null
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
}

internal fun buildInAppSearchSuggestions(
    rawQuery: String,
    typeFilter: PhotoSearchMediaTypeFilter,
    smartCounts: Map<SmartAlbumType, Int>,
    smartLabelProvider: (SmartAlbumType) -> String,
    albumsWithStats: List<AlbumWithStats>,
    verifiedPeople: List<PersonWithStats>,
    memoriesWithCover: List<MemoryWithCover>
): PhotosSearchSuggestions {
    val q = rawQuery.trim()
    if (typeFilter == PhotoSearchMediaTypeFilter.OCR_TEXT) {
        return PhotosSearchSuggestions()
    }
    val dateRange = if (q.isNotEmpty()) PickerQueryHelper.parseDateRange(q) else null

    val quickOrder = listOf(
        SmartAlbumType.FAVORITE,
        SmartAlbumType.LIVE,
        SmartAlbumType.VIDEO,
        SmartAlbumType.DEPTH,
        SmartAlbumType.SCREENSHOT,
        SmartAlbumType.PANORAMA,
        SmartAlbumType.SLOMO,
        SmartAlbumType.TIMELAPSE
    )
    val smartAlbums = quickOrder.filter { type ->
        val count = smartCounts[type] ?: 0
        if (count <= 0) return@filter false
        when (typeFilter) {
            PhotoSearchMediaTypeFilter.VIDEOS -> type != SmartAlbumType.LIVE && type != SmartAlbumType.DEPTH && type != SmartAlbumType.PANORAMA
            PhotoSearchMediaTypeFilter.IMAGES -> type != SmartAlbumType.VIDEO && type != SmartAlbumType.SLOMO && type != SmartAlbumType.TIMELAPSE
            PhotoSearchMediaTypeFilter.ALL, PhotoSearchMediaTypeFilter.OCR_TEXT -> true
        } && (q.isEmpty() || smartLabelProvider(type).contains(q, ignoreCase = true) ||
            type.name.contains(q, ignoreCase = true))
    }

    val people = if (typeFilter == PhotoSearchMediaTypeFilter.VIDEOS) {
        emptyList()
    } else {
        val candidates = verifiedPeople
        if (q.isEmpty()) {
            candidates.take(10)
        } else {
            candidates.filter { p ->
                p.person.displayName.contains(q, ignoreCase = true) ||
                    p.person.fullName.contains(q, ignoreCase = true)
            }.take(8)
        }
    }

    val memories = if (q.isEmpty()) {
        memoriesWithCover.filter { it.memory.title.isNotBlank() || it.memory.subtitle.isNotBlank() }.take(8)
    } else {
        memoriesWithCover.filter { m ->
            m.memory.title.contains(q, ignoreCase = true) || m.memory.subtitle.contains(q, ignoreCase = true)
        }.take(8)
    }

    val visibleAlbums = albumsWithStats.filter { it.album.albumType == 0 && it.itemCount > 0 }
    val albums = if (q.isEmpty()) {
        visibleAlbums.take(10)
    } else {
        visibleAlbums.filter { it.album.name.contains(q, ignoreCase = true) }.take(8)
    }

    return PhotosSearchSuggestions(
        dateRange = dateRange,
        smartAlbums = smartAlbums,
        people = people,
        memories = memories,
        albums = albums
    )
}

internal fun buildMemoryWebUrl(
    isChinaMainland: Boolean,
    memoryId: String?,
    remappedId: String? = null
): String {
    val host = if (isChinaMainland) "https://www.icloud.com.cn" else "https://www.icloud.com"
    val canonicalId = remappedId?.trim()?.trim('/').orEmpty()
        .ifEmpty { memoryId?.trim()?.trim('/').orEmpty() }
    return if (canonicalId.isNotEmpty()) {
        "$host/photos/#/memories/$canonicalId/"
    } else {
        "$host/photos/"
    }
}

sealed interface DownloadState {
    data object Idle : DownloadState
    data object Downloading : DownloadState
    data class Success(val uri: Uri, val filename: String) : DownloadState
    data class Error(val message: String) : DownloadState
}

/**
 * State of the gallery as a whole.
 *
 * [months] is the *index* — a few hundred rows at most — not the photos. Each month's contents are
 * subscribed separately by the UI so a 16k-item library never materialises at once.
 */
data class GalleryUiState(
    val months: List<PhotoMonthIndexEntity> = emptyList(),
    val totalCount: Int = 0,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null
)

class PhotosViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as IClouDroidApp).container

    /**
     * Exposed for the full-screen viewer, which needs URL re-minting and metadata lookups.
     *
     * The UI layer must not call `Icloudcore.*` directly (AGENTS §10); handing over the repository
     * keeps every Go call funnelled through it.
     */
    val repository = container.photoRepository
    private val scanEngine = container.monthScanEngine
    private val aiCoordinator = container.aiPhotoCoordinator

    /**
     * Month sections, newest first.
     *
     * P2-016: this is the scroll anchor. Previously the grid was driven by `PagingData`, whose
     * `PagingSource` was invalidated after every APPEND — collapsing `itemCount` and clamping the
     * scroll position. A month key does not change when rows are appended, so there is nothing to
     * clamp.
     */
    private val _monthPhotos = MutableStateFlow<Map<Int, List<PhotoAssetEntity>>>(emptyMap())
    private val _pendingTrashedPhotoIds = MutableStateFlow<Set<String>>(emptySet())
    private val _pendingRemovedFromAlbum = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    private var pendingTrashCommitJob: Job? = null

    val monthIndex: StateFlow<List<PhotoMonthIndexEntity>> = combine(
        repository.monthIndexFlow,
        _monthPhotos,
        _pendingTrashedPhotoIds
    ) { index, rawMonths, pending ->
        if (pending.isEmpty()) {
            index
        } else {
            index.mapNotNull { entry ->
                val hiddenInMonth = rawMonths[entry.yearMonth]?.count { it.id in pending } ?: 0
                if (hiddenInMonth <= 0) {
                    entry
                } else {
                    val remaining = (entry.itemCount - hiddenInMonth).coerceAtLeast(0)
                    if (remaining == 0) null else entry.copy(itemCount = remaining)
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val totalCount: StateFlow<Int> = combine(
        repository.totalCountFlow,
        _pendingTrashedPhotoIds
    ) { total, pending ->
        (total - pending.size).coerceAtLeast(0)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Live scan progress: drives the bar and the "scanned so far" text. */
    val scanProgress: StateFlow<ScanProgress> = scanEngine.progress

    val galleryState: StateFlow<GalleryUiState> = monthIndex
        .map { GalleryUiState(months = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GalleryUiState())

    val galleryViewMode: StateFlow<app.acloudroid.qwq.data.settings.GalleryViewMode> =
        container.appSettings.galleryViewMode

    fun setGalleryViewMode(mode: app.acloudroid.qwq.data.settings.GalleryViewMode) {
        container.appSettings.setGalleryViewMode(mode)
    }

    /**
     * Whether the jump card shows month cover thumbnails.
     *
     * Read by the UI to decide which of the two month grids to render. The *downloading* half of
     * the same switch lives in [app.acloudroid.qwq.feature.photos.data.PhotoRepository]; both read
     * this one preference so the two can never disagree.
     */
    val monthCoverEnabled: StateFlow<Boolean> = container.appSettings.monthCoverEnabled

    /**
     * Cover rows for one year, subscribed by the jump card while it is open.
     *
     * Returns an empty list flow when covers are switched off, so the card's collector has nothing
     * to observe and the plain text grid is used instead.
     */
    fun coverRows(year: Int): Flow<List<app.acloudroid.qwq.feature.photos.data.db.MonthCoverRow>> =
        if (monthCoverEnabled.value) repository.observeMonthCovers(year)
        else kotlinx.coroutines.flow.flowOf(emptyList())

    val dayGridColumns: StateFlow<Int> = container.appSettings.dayGridColumns
    val monthGridColumns: StateFlow<Int> = container.appSettings.monthGridColumns

    fun setDayGridColumns(columns: Int) {
        container.appSettings.setDayGridColumns(columns)
    }

    fun setMonthGridColumns(columns: Int) {
        container.appSettings.setMonthGridColumns(columns)
    }

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    /**
     * Which photo the full-screen viewer is showing, and the ordered list it came from.
     *
     * Replaces the old single `selectedPhoto`. Two things drove that:
     *  - **One source of truth.** `selectedPhoto` plus a pager index would be two overlapping
     *    truths about "which photo is open", exactly the duplication PITFALLS §7 warns about.
     *  - **Paging needs the list.** Swiping left/right requires the surrounding photos, and the
     *    grid only holds them per-month.
     *
     * [photos] tracks the month's Flow while the viewer is open (see [openViewer]), so a month
     * that is still being scanned can grow underneath the viewer instead of leaving the user
     * stuck on a stale snapshot at the end of the list.
     */
    data class ViewerState(
        val photos: List<PhotoAssetEntity>,
        val index: Int,
        val sessionId: Long = System.nanoTime(),
        val isRecentlyDeletedMode: Boolean = false
    ) {
        val current: PhotoAssetEntity? get() = photos.getOrNull(index)
    }

    private val _viewer = MutableStateFlow<ViewerState?>(null)
    val viewer: StateFlow<ViewerState?> = _viewer.asStateFlow()

    /**
     * The currently open photo, kept for the surrounding UI (download button, download state).
     *
     * Derived rather than stored so it can never disagree with [viewer].
     */
    val selectedPhoto: StateFlow<PhotoAssetEntity?> = _viewer
        .map { it?.current }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var viewerMonthJob: Job? = null

    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    private val _isSharing = MutableStateFlow(false)
    val isSharing: StateFlow<Boolean> = _isSharing.asStateFlow()

    // ---- Phase P3-P4: Albums, Smart Albums, People & Memories state ----

    private val _subTab = MutableStateFlow(PhotosSubTab.LIBRARY)
    val subTab: StateFlow<PhotosSubTab> = _subTab.asStateFlow()

    private val _currentFolderId = MutableStateFlow("")
    val currentFolderId: StateFlow<String> = _currentFolderId.asStateFlow()

    private val _detailRoute = MutableStateFlow<PhotosDetailRoute?>(null)
    val detailRoute: StateFlow<PhotosDetailRoute?> = _detailRoute.asStateFlow()

    private val _collectionsSyncing = MutableStateFlow(false)
    val collectionsSyncing: StateFlow<Boolean> = _collectionsSyncing.asStateFlow()

    private val _detailRefreshing = MutableStateFlow(false)
    val detailRefreshing: StateFlow<Boolean> = _detailRefreshing.asStateFlow()

    private val _detailHasMore = MutableStateFlow(false)
    val detailHasMore: StateFlow<Boolean> = _detailHasMore.asStateFlow()

    private var detailContinuationMarker: String? = null

    private val _isMutating = MutableStateFlow(false)
    val isMutating: StateFlow<Boolean> = _isMutating.asStateFlow()

    private val _showWebMemoryTarget = MutableStateFlow<MemoryWebTarget?>(null)
    val showWebMemoryTarget: StateFlow<MemoryWebTarget?> = _showWebMemoryTarget.asStateFlow()

    // ---- In-app multi-dimensional search state ----

    private val _searchOpen = MutableStateFlow(false)
    val searchOpen: StateFlow<Boolean> = _searchOpen.asStateFlow()

    private val _mapOpen = MutableStateFlow(false)
    val mapOpen: StateFlow<Boolean> = _mapOpen.asStateFlow()

    /** True when Photo Map was opened from PhotoInfoCard over an active full-screen viewer. */
    private val _mapOpenedFromViewer = MutableStateFlow(false)
    val mapOpenedFromViewer: StateFlow<Boolean> = _mapOpenedFromViewer.asStateFlow()

    data class PhotoMapFocusTarget(
        val latitude: Double,
        val longitude: Double,
        val zoom: Double = 15.0,
        val requestId: Long = System.nanoTime()
    )

    private val _mapFocusTarget = MutableStateFlow<PhotoMapFocusTarget?>(null)
    val mapFocusTarget: StateFlow<PhotoMapFocusTarget?> = _mapFocusTarget.asStateFlow()

    val geoPhotoCount: StateFlow<Int> = repository.observeGeoPhotoCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val geoPhotos: StateFlow<List<app.acloudroid.qwq.feature.photos.data.db.PhotoGeoPointRow>> =
        repository.observeGeoPhotos()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchMediaFilter = MutableStateFlow(PhotoSearchMediaTypeFilter.ALL)
    val searchMediaFilter: StateFlow<PhotoSearchMediaTypeFilter> = _searchMediaFilter.asStateFlow()

    private val _searchResults = MutableStateFlow<List<PhotoAssetEntity>>(emptyList())
    val searchResults: StateFlow<List<PhotoAssetEntity>> = combine(
        _searchResults,
        _pendingTrashedPhotoIds
    ) { list, pending ->
        if (pending.isEmpty()) list else list.filterNot { it.id in pending }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _searchLoading = MutableStateFlow(false)
    val searchLoading: StateFlow<Boolean> = _searchLoading.asStateFlow()

    private val _searchLoadingMore = MutableStateFlow(false)
    val searchLoadingMore: StateFlow<Boolean> = _searchLoadingMore.asStateFlow()

    private val _searchHasMore = MutableStateFlow(false)
    val searchHasMore: StateFlow<Boolean> = _searchHasMore.asStateFlow()

    private val _searchQueryKind = MutableStateFlow(SearchQueryKind.EMPTY)
    val searchQueryKind: StateFlow<SearchQueryKind> = _searchQueryKind.asStateFlow()

    private val _recentSearchQueries = MutableStateFlow<List<String>>(emptyList())
    val recentSearchQueries: StateFlow<List<String>> = _recentSearchQueries.asStateFlow()

    private val _searchMatchOrigins = MutableStateFlow<Map<String, SearchMatchOrigin>>(emptyMap())
    val searchMatchOrigins: StateFlow<Map<String, SearchMatchOrigin>> = _searchMatchOrigins.asStateFlow()

    private val _searchAiWarming = MutableStateFlow(false)
    val searchAiWarming: StateFlow<Boolean> = _searchAiWarming.asStateFlow()

    private var cachedHybridResults: List<PhotoAssetEntity> = emptyList()
    private var searchJob: Job? = null

    private val _albumPickerPhoto = MutableStateFlow<PhotoAssetEntity?>(null)
    val albumPickerPhoto: StateFlow<PhotoAssetEntity?> = _albumPickerPhoto.asStateFlow()

    private val _albumPickerPhotoIds = MutableStateFlow<List<String>>(emptyList())
    val albumPickerPhotoIds: StateFlow<List<String>> = _albumPickerPhotoIds.asStateFlow()

    private val _recentlyDeletedState = MutableStateFlow(PhotosRecentlyDeletedUiState())
    val recentlyDeletedState: StateFlow<PhotosRecentlyDeletedUiState> = _recentlyDeletedState.asStateFlow()

    private val _recentlyDeletedCount = MutableStateFlow<Int?>(null)
    val recentlyDeletedCount: StateFlow<Int?> = _recentlyDeletedCount.asStateFlow()

    private val _batchProgressMessage = MutableStateFlow<String?>(null)
    val batchProgressMessage: StateFlow<String?> = _batchProgressMessage.asStateFlow()

    private var recentlyDeletedContinuationMarker: String? = null
    private var recentlyDeletedLoadJob: Job? = null
    private var batchOpJob: Job? = null

    private val _pickerLibraryPhotos = MutableStateFlow<List<PhotoAssetEntity>>(emptyList())
    val pickerLibraryPhotos: StateFlow<List<PhotoAssetEntity>> = _pickerLibraryPhotos.asStateFlow()

    private val _smartAlbumCloudCounts = MutableStateFlow<Map<SmartAlbumType, Int>>(emptyMap())

    private val _pendingDeletedAlbumIds = MutableStateFlow<Set<String>>(emptySet())

    val albumsWithStats: StateFlow<List<AlbumWithStats>> =
        combine(
            repository.observeAllAlbumsWithStats(),
            _pendingDeletedAlbumIds
        ) { list, hiddenIds ->
            if (hiddenIds.isEmpty()) list else list.filterNot { it.album.id in hiddenIds }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val verifiedPeople: StateFlow<List<PersonWithStats>> =
        repository.observeVerifiedPeopleWithStats()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val unnamedLocalPeople: StateFlow<List<PersonWithStats>> =
        repository.observeUnnamedLocalPeopleWithStats()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allPeopleForSelection: StateFlow<List<PersonWithStats>> =
        combine(verifiedPeople, unnamedLocalPeople) { named, unnamed -> named + unnamed }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val aiIndexStats: StateFlow<AiIndexStatsRow> =
        aiCoordinator.observeAiStats()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AiIndexStatsRow(0, 0, 0, 0))

    val aiProgress: StateFlow<app.acloudroid.qwq.feature.photos.ai.work.AiIndexingProgress> =
        aiCoordinator.indexingProgress

    val edgeAiEnabled: StateFlow<Boolean> = container.appSettings.edgeAiEnabled

    val memoriesWithCover: StateFlow<List<MemoryWithCover>> =
        repository.observeMemoriesWithCover()
            .map { list ->
                // Collapse CloudKit daily remapped duplicates sharing identical (title, subtitle),
                // keeping the newest/highest-scoring revision ordered by the DAO query.
                val seen = HashSet<String>(list.size)
                list.filter { entry ->
                    val normTitle = entry.memory.title.trim().replace("\n", "")
                    val normSub = entry.memory.subtitle.trim()
                    val dedupKey = if (normTitle.isNotEmpty() || normSub.isNotEmpty()) {
                        "$normTitle\u0000$normSub"
                    } else {
                        entry.memory.id
                    }
                    seen.add(dedupKey)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteCount: StateFlow<Int> =
        repository.observeFavoriteCount()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val videoCount: StateFlow<Int> =
        repository.observeMediaTypeCount("VIDEO")
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val liveCount: StateFlow<Int> =
        repository.observeMediaTypeCount("LIVE_PHOTO")
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val smartAlbumCounts: StateFlow<Map<SmartAlbumType, Int>> = combine(
        _smartAlbumCloudCounts,
        favoriteCount,
        videoCount,
        liveCount,
        repository.observeSmartAlbumRelationCounts()
    ) { cloud, fav, vid, live, cachedRows ->
        val cachedByVirtualId = cachedRows.associate { it.albumId to it.itemCount }
        buildMap {
            for (type in SmartAlbumType.entries) {
                val count = cloud[type] ?: when (type) {
                    SmartAlbumType.FAVORITE -> fav
                    SmartAlbumType.VIDEO -> vid
                    SmartAlbumType.LIVE -> live
                    else -> cachedByVirtualId[type.virtualAlbumId]
                }
                if (count != null) put(type, count)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val searchSuggestions: StateFlow<PhotosSearchSuggestions> = combine(
        _searchQuery,
        _searchMediaFilter,
        smartAlbumCounts,
        albumsWithStats,
        verifiedPeople,
        memoriesWithCover
    ) { values ->
        val query = values[0] as String
        val filter = values[1] as PhotoSearchMediaTypeFilter
        @Suppress("UNCHECKED_CAST")
        val counts = values[2] as Map<SmartAlbumType, Int>
        @Suppress("UNCHECKED_CAST")
        val albums = values[3] as List<AlbumWithStats>
        @Suppress("UNCHECKED_CAST")
        val people = values[4] as List<PersonWithStats>
        @Suppress("UNCHECKED_CAST")
        val memories = values[5] as List<MemoryWithCover>
        val ctx = getApplication<Application>()
        buildInAppSearchSuggestions(
            rawQuery = query,
            typeFilter = filter,
            smartCounts = counts,
            smartLabelProvider = { type -> ctx.getString(smartAlbumLabelRes(type)) },
            albumsWithStats = albums,
            verifiedPeople = people,
            memoriesWithCover = memories
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PhotosSearchSuggestions())

    @OptIn(ExperimentalCoroutinesApi::class)
    val detailPhotos: StateFlow<List<PhotoAssetEntity>> = combine(
        _detailRoute.flatMapLatest { route ->
            when (route) {
                null -> flowOf(emptyList())
                is PhotosDetailRoute.SmartAlbum -> when (route.type) {
                    SmartAlbumType.FAVORITE -> repository.observeFavoritePhotos()
                    SmartAlbumType.VIDEO -> repository.observeMediaTypePhotos("VIDEO")
                    SmartAlbumType.LIVE -> repository.observeMediaTypePhotos("LIVE_PHOTO")
                    SmartAlbumType.HIDDEN -> repository.observeAlbumPhotos(route.type.virtualAlbumId, includeHidden = true)
                    else -> repository.observeAlbumPhotos(route.type.virtualAlbumId, includeHidden = false)
                }
                is PhotosDetailRoute.UserAlbum -> repository.observeAlbumPhotos(route.albumId, includeHidden = false)
                is PhotosDetailRoute.Person -> repository.observePersonPhotos(route.personId)
                is PhotosDetailRoute.Memory -> repository.observeMemoryPhotos(route.memoryId)
            }
        },
        _detailRoute,
        _pendingTrashedPhotoIds,
        _pendingRemovedFromAlbum
    ) { list, route, pendingTrash, pendingRemoved ->
        val albumRemoved = (route as? PhotosDetailRoute.UserAlbum)?.let { pendingRemoved[it.albumId] }.orEmpty()
        if (pendingTrash.isEmpty() && albumRemoved.isEmpty()) {
            list
        } else {
            list.filterNot { it.id in pendingTrash || it.id in albumRemoved }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var hasBootstrappedCollections = false
    private var collectionsSyncJob: Job? = null
    private var detailLoadJob: Job? = null

    private var hasAutoStarted = false
    private var scanJob: Job? = null

    init {
        // Continuously observe scanEngine.progress across the whole ViewModel lifecycle so
        // progress messages, cover caching state, and status notifications stay live everywhere.
        viewModelScope.launch {
            scanEngine.progress.collect { progress ->
                if (repository.sessionManager.isDemoMode) {
                    _syncMessage.value = null
                    return@collect
                }
                val context = getApplication<Application>()
                if (progress.isScanning) {
                    _syncMessage.value = buildProgressMessage(progress)
                    ScanNotificationHelper.showOngoing(context, progress)
                } else if (progress.isCachingCovers) {
                    _syncMessage.value = context.getString(R.string.photos_msg_caching_covers)
                    ScanNotificationHelper.showOngoing(context, progress)
                } else if (progress.isIndexingLocations) {
                    _syncMessage.value = context.getString(R.string.photos_msg_indexing_locations)
                    ScanNotificationHelper.showOngoing(context, progress)
                } else if (progress.isComplete) {
                    _syncMessage.value = context.getString(R.string.photos_msg_scan_done, totalCount.value)
                    if (progress.scanned > 0) {
                        ScanNotificationHelper.showFinished(context, progress.scanned)
                    } else {
                        ScanNotificationHelper.cancel(context)
                    }
                    ensureCollectionsLoaded()
                    if (container.appSettings.edgeAiEnabled.value) {
                        AiIndexScheduler.scheduleIncremental(context, container.appSettings)
                    }
                } else if (progress.scanned > 0) {
                    _syncMessage.value = context.getString(R.string.photos_msg_scanned_partial, progress.scanned)
                    ScanNotificationHelper.cancel(context)
                }
            }
        }

        viewModelScope.launch {
            var lastSeenWipe = repository.wipeGeneration.value
            repository.wipeGeneration.collect { gen ->
                if (gen != lastSeenWipe) {
                    lastSeenWipe = gen
                    resetForLogout()
                }
            }
        }

        viewModelScope.launch {
            if (!repository.sessionManager.isLoggedIn() || repository.isWipeInProgress()) {
                return@launch
            }
            // One-shot upgrade from older AI face versions: immediately re-select clean references,
            // evict drifted auto-assigned photos/videos, and enqueue background frontal-score rescan.
            if (container.appSettings.edgeAiEnabled.value) {
                launch {
                    runCatching {
                        val upgraded = aiCoordinator.runLegacyFaceClusterUpgradeIfNeeded(scheduleRescan = true)
                        if (!upgraded && container.appSettings.edgeAiFaceRescanFinalizedEpoch < app.acloudroid.qwq.feature.photos.ai.work.AiPhotoCoordinator.FACE_PIPELINE_EPOCH) {
                            AiIndexScheduler.scheduleIncremental(getApplication(), container.appSettings)
                        }
                    }
                }
            }
            // Restore the persisted estimate first so the progress bar has a denominator even
            // before this run produces any progress of its own.
            scanEngine.restoreProgress()

            // Bucket any rows left over from a v3→v4 upgrade (or an interrupted scan) before the
            // UI reads the index. Without this an upgraded install shows a populated count but an
            // empty gallery, because `photo_assets` has rows while `photo_month_index` has none.
            scanEngine.ensureMonthIndexUpToDate()

            // Start the scan whenever it is not already finished — NOT only when the library is
            // empty.
            repository.totalCountFlow.collect { _ ->
                if (repository.sessionManager.isLoggedIn() && !repository.isWipeInProgress() && !hasAutoStarted && !_isSyncing.value) {
                    hasAutoStarted = true
                    startInitialLoad()
                }
            }
        }
    }

    /**
     * Resets all in-memory gallery state after a logout wipe so the next login starts from a
     * completely fresh state (as if the app were newly installed).
     */
    fun resetForLogout() {
        scanJob?.cancel()
        scanJob = null
        collectionsSyncJob?.cancel()
        collectionsSyncJob = null
        detailLoadJob?.cancel()
        detailLoadJob = null
        viewerMonthJob?.cancel()
        viewerMonthJob = null
        monthJobs.values.forEach { it.cancel() }
        monthJobs.clear()
        _monthPhotos.value = emptyMap()
        _monthDaysMap.value = emptyMap()
        prewarmDedup.clear()
        _viewer.value = null
        _downloadState.value = DownloadState.Idle
        _isSyncing.value = false
        _syncMessage.value = null
        _subTab.value = PhotosSubTab.LIBRARY
        _currentFolderId.value = ""
        _detailRoute.value = null
        _collectionsSyncing.value = false
        _detailRefreshing.value = false
        _detailHasMore.value = false
        detailContinuationMarker = null
        _showWebMemoryTarget.value = null
        _albumPickerPhoto.value = null
        _albumPickerPhotoIds.value = emptyList()
        recentlyDeletedLoadJob?.cancel()
        recentlyDeletedLoadJob = null
        recentlyDeletedContinuationMarker = null
        _recentlyDeletedState.value = PhotosRecentlyDeletedUiState()
        _recentlyDeletedCount.value = null
        batchOpJob?.cancel()
        batchOpJob = null
        _batchProgressMessage.value = null
        _pendingDeletedAlbumIds.value = emptySet()
        _pendingTrashedPhotoIds.value = emptySet()
        _pendingRemovedFromAlbum.value = emptyMap()
        pendingTrashCommitJob = null
        _pickerLibraryPhotos.value = emptyList()
        _smartAlbumCloudCounts.value = emptyMap()
        searchJob?.cancel()
        searchJob = null
        _searchOpen.value = false
        _mapOpen.value = false
        _searchQuery.value = ""
        _searchMediaFilter.value = PhotoSearchMediaTypeFilter.ALL
        _searchResults.value = emptyList()
        _searchLoading.value = false
        _searchLoadingMore.value = false
        _searchHasMore.value = false
        _searchQueryKind.value = SearchQueryKind.EMPTY
        _recentSearchQueries.value = emptyList()
        _searchMatchOrigins.value = emptyMap()
        _searchAiWarming.value = false
        cachedHybridResults = emptyList()
        hasBootstrappedCollections = false
        hasAutoStarted = false
        scanEngine.resetProgress()
        Log.i(TAG, "PhotosViewModel state reset after logout")
    }

    /**
     * Called when [app.acloudroid.qwq.ui.AppShell] enters composition for an authenticated session.
     * Re-triggers the initial full library scan after a logout → re-login cycle.
     */
    fun onSessionStarted() {
        if (repository.isWipeInProgress()) return
        if (repository.sessionManager.isDemoMode) {
            if (hasAutoStarted) return
            hasAutoStarted = true
            viewModelScope.launch {
                scanEngine.restoreProgress()
                scanEngine.ensureMonthIndexUpToDate()
            }
            return
        }
        if (!repository.sessionManager.isLoggedIn()) return
        if (hasAutoStarted || _isSyncing.value) return
        hasAutoStarted = true
        viewModelScope.launch {
            scanEngine.restoreProgress()
            scanEngine.ensureMonthIndexUpToDate()
            startInitialLoad()
        }
    }

    /**
     * Hands the scan off to WorkManager when the screen goes away.
     *
     * The foreground scan runs in `viewModelScope`, which is cancelled with the screen. Leaving it
     * at that means a user who switches apps mid-scan comes back to a partially populated gallery
     * and no indication anything is still pending. `ScanScheduler` uses `KEEP`, so this never
     * duplicates an already-queued job, and the engine's mutex stops it from racing the foreground
     * path.
     */
    fun onScreenLeaving() {
        repository.flushPendingDbUpdatesAsync()
        if (repository.sessionManager.isDemoMode) return
        if (scanEngine.progress.value.isComplete) {
            ScanScheduler.cancel(getApplication<Application>())
            return
        }
        ScanScheduler.ensureScheduled(getApplication<Application>())
    }

    /** Photos of one month, newest first. Consumers subscribe per month as it scrolls into view. */
    fun observeMonth(yearMonth: Int): Flow<List<PhotoAssetEntity>> =
        repository.observeMonth(yearMonth)

    /**
     * Photos of every month currently on screen, keyed by `yyyyMM`.
     *
     * The gallery emits one row per `columns` photos so that every cell is a direct child of the
     * single `LazyColumn` — nesting a `LazyVerticalGrid` per month meant the inner grid owned its
     * own measurement, and after a fast fling it came back with a single row and dropped the rest.
     *
     * Rows look their data up here rather than each starting its own query: a month with forty rows
     * would otherwise open forty cursors for identical data. Subscriptions are added as months
     * become visible and dropped once the list no longer needs them.
     */
    val monthPhotos: StateFlow<Map<Int, List<PhotoAssetEntity>>> = combine(
        _monthPhotos,
        _pendingTrashedPhotoIds
    ) { map, pending ->
        if (pending.isEmpty()) {
            map
        } else {
            map.mapValues { (_, list) ->
                if (list.any { it.id in pending }) list.filterNot { it.id in pending } else list
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _monthDaysMap = MutableStateFlow<Map<Int, List<app.acloudroid.qwq.feature.photos.data.DayBucketing.DayGroup>>>(emptyMap())
    /**
     * Day-level groupings per month, memoized for the Day View.
     */
    val monthDaysMap: StateFlow<Map<Int, List<app.acloudroid.qwq.feature.photos.data.DayBucketing.DayGroup>>> = combine(
        _monthDaysMap,
        _pendingTrashedPhotoIds
    ) { map, pending ->
        if (pending.isEmpty()) {
            map
        } else {
            map.mapValues { (_, groups) ->
                if (groups.any { g -> g.photos.any { it.id in pending } }) {
                    groups.mapNotNull { g ->
                        val filtered = g.photos.filterNot { it.id in pending }
                        if (filtered.isEmpty()) null else g.copy(photos = filtered)
                    }
                } else {
                    groups
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val monthJobs = mutableMapOf<Int, Job>()
    private val prewarmDedup = ConcurrentHashMap<String, Long>()

    /**
     * Subscribes to every month in the library.
     *
     * Deliberately **not** driven by viewport visibility. An earlier version subscribed only to the
     * months near the viewport and evicted the rest, which broke under fast flinging: the visible
     * window is rewritten several times per second during a fling, so months were torn down a frame
     * after being created and came back on screen before their query had emitted — rows found no
     * data and painted empty. Deferring the eviction only narrowed the window in which that could
     * happen.
     *
     * Subscribing to everything is affordable here precisely because of the row-based layout: every
     * month is a handful of `PhotoAssetEntity` objects (no bitmaps — Coil holds those), and a
     * 16k-item library across 108 months is a few thousand small objects. Correctness under
     * flinging is worth far more than trimming that.
     *
     * Each collector runs on [Dispatchers.Default] with [distinctUntilChanged] so Room's
     * table-level `photo_assets` invalidations drop untouched months off the main thread and never
     * re-run `DayBucketing` or recompose the gallery for unchanged months.
     */
    fun subscribeToAllMonths(yearMonths: Collection<Int>) {
        val topRecentMonths = yearMonths.take(3).toSet()
        for (ym in yearMonths) {
            if (monthJobs[ym] != null) continue
            monthJobs[ym] = viewModelScope.launch(Dispatchers.Default) {
                repository.observeMonth(ym)
                    .distinctUntilChanged()
                    .collect { photos ->
                        val dayGroups = app.acloudroid.qwq.feature.photos.data.DayBucketing.groupPhotosByDay(photos)
                        _monthPhotos.update { it + (ym to photos) }
                        _monthDaysMap.update { it + (ym to dayGroups) }
                        if (ym in topRecentMonths) {
                            prewarmUrlsIfNeeded(photos)
                        }
                    }
            }
        }

        // Drop subscriptions for months that no longer exist at all (after a re-scan or a wipe).
        val known = yearMonths.toSet()
        val gone = monthJobs.keys - known
        for (ym in gone) {
            monthJobs.remove(ym)?.cancel()
            _monthPhotos.update { it - ym }
            _monthDaysMap.update { it - ym }
        }
    }

    private fun prewarmUrlsIfNeeded(photos: List<PhotoAssetEntity>) {
        if (photos.isEmpty()) return
        val now = System.currentTimeMillis()
        val urlMaxAgeMs = 12 * 60 * 1000L
        val dedupWindowMs = 5 * 60 * 1000L

        val staleMasters = photos
            .filter { photo ->
                val lastAttempt = prewarmDedup[photo.masterId] ?: 0L
                val isStale = photo.thumbUrl.isNullOrBlank() || (now - photo.urlFetchedAt > urlMaxAgeMs)
                isStale && (now - lastAttempt > dedupWindowMs)
            }
            .map { it.masterId }
            .distinct()
            .filter { it.isNotBlank() }

        if (staleMasters.isNotEmpty()) {
            staleMasters.forEach { prewarmDedup[it] = now }
            viewModelScope.launch(Dispatchers.IO) {
                repository.refreshUrlsForMasters(staleMasters)
            }
        }
    }

    fun setGridColumns(columns: Int) {
        val mode = galleryViewMode.value
        if (mode == app.acloudroid.qwq.data.settings.GalleryViewMode.MONTH) {
            setMonthGridColumns(columns)
        } else {
            setDayGridColumns(columns)
        }
    }

    /**
     * Opens the full-screen viewer on [photo].
     *
     * The list is taken from the photo's own month, so swirling left/right walks the month the user
     * tapped in — no extra query, and it stays consistent with the grid they came from.
     */
    fun openViewer(photo: PhotoAssetEntity) {
        val month = monthPhotos.value[photo.yearMonth].orEmpty()
        // The tapped photo may not be in the map yet (a month whose Flow has not emitted). Fall
        // back to a single-item list rather than refusing to open.
        val list = if (month.isEmpty()) listOf(photo) else month
        val index = list.indexOfFirst { it.id == photo.id }.coerceAtLeast(0)

        _downloadState.value = DownloadState.Idle
        _viewer.value = ViewerState(photos = list, index = index)

        // Keep the list live while the viewer is open: a month still being scanned grows, and the
        // user should be able to keep swiping into the newly arrived photos.
        viewerMonthJob?.cancel()
        viewerMonthJob = viewModelScope.launch {
            repository.observeMonth(photo.yearMonth)
                .distinctUntilChanged()
                .collect { rawRows ->
                val pending = _pendingTrashedPhotoIds.value
                val rows = if (pending.isEmpty()) rawRows else rawRows.filterNot { it.id in pending }
                if (rows.isEmpty()) return@collect
                _viewer.update { state ->
                    state ?: return@update null
                    // Preserve identity across emissions: keep the viewer on the same *photo* even
                    // if rows were inserted ahead of it, but never jump if it was removed.
                    val currentId = state.photos.getOrNull(state.index)?.id
                    val restored = currentId?.let { id -> rows.indexOfFirst { it.id == id } }
                        ?.takeIf { it >= 0 }
                    state.copy(
                        photos = rows,
                        index = restored ?: state.index.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
                    )
                }
            }
        }
    }

    /** Called as the pager settles, so the surrounding UI (download, title) tracks the page. */
    fun setViewerIndex(index: Int) {
        _viewer.update { state ->
            state ?: return@update null
            if (index !in state.photos.indices) state
            else state.copy(index = index).also { _downloadState.value = DownloadState.Idle }
        }
    }

    fun closeViewer() {
        viewerMonthJob?.cancel()
        viewerMonthJob = null
        _viewer.value = null
        _downloadState.value = DownloadState.Idle
    }

    /**
     * First load: verify the zone, then walk the library into month sections.
     *
     * The walk is resumable and idempotent, so calling this after an interruption picks up where
     * it stopped rather than starting over.
     */
    private fun formatError(raw: String?): String {
        val app = getApplication<Application>()
        val isChina = repository.sessionManager.isChinaMainland()
        return AppErrorFormatter.formatError(raw, app, isChina)
    }

    private fun startInitialLoad() {
        if (repository.sessionManager.isDemoMode) {
            _syncMessage.value = null
            return
        }
        val app = getApplication<Application>()
        if (_isSyncing.value) return
        _isSyncing.value = true
        _syncMessage.value = app.getString(R.string.photos_msg_connecting)

        scanJob = viewModelScope.launch {
            try {
                val zoneReady = repository.checkZoneReady()
                if (zoneReady.isFailure) {
                    val err = formatError(zoneReady.exceptionOrNull()?.message ?: app.getString(R.string.photos_msg_zone_not_ready))
                    _syncMessage.value = app.getString(R.string.photos_msg_err_prefix, err)
                    Log.w(TAG, "checkZoneReady failed: $err")
                    return@launch
                }

                _syncMessage.value = app.getString(R.string.photos_msg_scanning)

                val result = scanEngine.scanAll()

                if (result.isSuccess) {
                    val progress = scanEngine.progress.value
                    if (progress.isComplete) {
                        _syncMessage.value = app.getString(R.string.photos_msg_syncing)
                        repository.purgeRecentlyDeleted()
                        val incRes = repository.syncIncremental(limit = 100)
                        if (incRes.isSuccess) {
                            viewModelScope.launch {
                                repository.runOneTimeAppUploadedScreenshotMigrationIfNeeded(container.appSettings)
                            }
                        }
                        _syncMessage.value = app.getString(R.string.photos_msg_scan_done, totalCount.value)
                    } else {
                        _syncMessage.value = app.getString(R.string.photos_msg_scanned_partial, progress.scanned)
                    }
                    Log.i(TAG, "Scan finished, complete=${progress.isComplete}, scanned=${progress.scanned}")
                } else {
                    val err = formatError(result.exceptionOrNull()?.message)
                    _syncMessage.value = app.getString(R.string.photos_msg_scan_failed, err)
                    Log.w(TAG, "scanAll failed: $err")
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    _syncMessage.value = null
                    throw e
                }
                Log.e(TAG, "initial load exception", e)
                _syncMessage.value = app.getString(R.string.photos_msg_err_prefix, formatError(e.message))
            } finally {
                _isSyncing.value = false
            }
        }
    }

    /**
     * Toolbar refresh: incremental only.
     *
     * Deliberately **never** starts a full walk. A full walk is hundreds of CloudKit round trips
     * and several minutes of work; putting it behind a one-tap toolbar button meant a user could
     * accidentally kick one off (and then swipe the app away, leaving `seen` incomplete). It now
     * lives in Settings, behind an explicit warning. See [startFullScan].
     */
    fun syncPhotos() {
        if (repository.sessionManager.isDemoMode) {
            _syncMessage.value = null
            return
        }
        val app = getApplication<Application>()
        if (_isSyncing.value) return
        _isSyncing.value = true
        _syncMessage.value = app.getString(R.string.photos_msg_checking_update)

        viewModelScope.launch {
            try {
                val zoneReady = repository.checkZoneReady()
                if (zoneReady.isFailure) {
                    val err = formatError(zoneReady.exceptionOrNull()?.message ?: app.getString(R.string.photos_msg_zone_not_ready))
                    _syncMessage.value = app.getString(R.string.photos_msg_err_prefix, err)
                    return@launch
                }

                _syncMessage.value = app.getString(R.string.photos_msg_syncing)
                repository.purgeRecentlyDeleted()
                val result = repository.syncIncremental(limit = INCREMENTAL_PAGE_LIMIT)

                if (result.isSuccess) {
                    val count = result.getOrDefault(0)
                    _syncMessage.value = if (count > 0) {
                        app.getString(R.string.photos_msg_sync_changed, count)
                    } else {
                        app.getString(R.string.photos_msg_already_latest)
                    }
                    Log.i(TAG, "Incremental sync finished, count=$count")
                    viewModelScope.launch {
                        repository.runOneTimeAppUploadedScreenshotMigrationIfNeeded(container.appSettings)
                    }
                } else {
                    val err = formatError(result.exceptionOrNull()?.message)
                    _syncMessage.value = app.getString(R.string.photos_msg_sync_failed, err)
                }
            } catch (e: Exception) {
                Log.e(TAG, "syncPhotos exception", e)
                _syncMessage.value = app.getString(R.string.photos_msg_err_prefix, formatError(e.message))
            } finally {
                _isSyncing.value = false
            }
        }
    }

    /**
     * Settings screen: start (or resume) a full-library walk.
     *
     * Runs in `viewModelScope`, and [onScreenLeaving] hands it to WorkManager if the user navigates
     * away — the walk is resumable, so a background hand-off continues from the same cursor rather
     * than restarting.
     */
    fun startFullScan() {
        if (repository.sessionManager.isDemoMode) {
            _syncMessage.value = null
            return
        }
        val app = getApplication<Application>()
        if (_isSyncing.value) return
        _isSyncing.value = true
        _syncMessage.value = "正在扫描照片库..."

        scanJob = viewModelScope.launch {
            try {
                val zoneReady = repository.checkZoneReady()
                if (zoneReady.isFailure) {
                    val err = formatError(zoneReady.exceptionOrNull()?.message ?: "PrimarySync 分区未就绪")
                    _syncMessage.value = app.getString(R.string.photos_msg_err_prefix, err)
                    return@launch
                }

                val result = scanEngine.scanAll(force = true)

                if (result.isSuccess) {
                    val progress = scanEngine.progress.value
                    if (progress.isComplete) {
                        _syncMessage.value = "全盘扫描完成，共 ${totalCount.value} 项"
                    } else {
                        _syncMessage.value = "已扫描 ${progress.scanned} 项，稍后自动继续"
                    }
                } else {
                    _syncMessage.value = "扫描失败: ${formatError(result.exceptionOrNull()?.message)}"
                }
            } catch (e: Exception) {
                Log.e(TAG, "startFullScan exception", e)
                _syncMessage.value = app.getString(R.string.photos_msg_err_prefix, formatError(e.message))
            } finally {
                _isSyncing.value = false
            }
        }
    }

    /**
     * Banner text for a running scan.
     *
     * Shows both the concrete position ("3,847 项") and the month currently being written, because
     * a bare percentage is meaningless while `estimatedTotal` is unknown — and it frequently is,
     * since CloudKit's cursor never reports a total.
     */
    private fun buildProgressMessage(progress: ScanProgress): String {
        val appCtx = getApplication<Application>()
        val monthLabel = app.acloudroid.qwq.feature.photos.data.MonthBucketing.labelOf(appCtx, progress.currentYearMonth)
        val where = if (progress.currentYearMonth > 0) " · $monthLabel" else ""
        return if (progress.estimatedTotal > 0) {
            appCtx.getString(R.string.photos_msg_scanning_progress, progress.scanned, progress.estimatedTotal, where)
        } else {
            appCtx.getString(R.string.photos_msg_scanning_progress_unk, progress.scanned, where)
        }
    }

    fun downloadPhoto(context: Context, photo: PhotoAssetEntity) {
        if (_downloadState.value is DownloadState.Downloading) return
        _downloadState.value = DownloadState.Downloading

        viewModelScope.launch {
            val result = MediaStoreDownloader.downloadAsset(context, photo, repository)
            if (result.isSuccess) {
                val uri = result.getOrThrow()
                _downloadState.value = DownloadState.Success(uri, photo.filename)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, context.getString(R.string.photos_toast_downloaded, photo.filename), Toast.LENGTH_SHORT).show()
                }
            } else {
                val err = result.exceptionOrNull()?.message ?: context.getString(R.string.drive_err_dl_generic)
                _downloadState.value = DownloadState.Error(err)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, context.getString(R.string.photos_toast_download_failed, err), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun sharePhoto(context: Context, photo: PhotoAssetEntity) {
        if (_isSharing.value) return
        _isSharing.value = true

        viewModelScope.launch {
            try {
                val result = MediaStoreDownloader.prepareShareFile(context, photo, repository)
                if (result.isSuccess) {
                    val (uri, mimeType) = result.getOrThrow()
                    withContext(Dispatchers.Main) {
                        launchShareIntent(context, uri, photo, mimeType)
                    }
                } else {
                    val err = result.exceptionOrNull()?.message ?: context.getString(R.string.drive_err_dl_generic)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.photos_toast_share_prep_failed, err), Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, context.getString(R.string.photos_toast_share_err, e.message ?: ""), Toast.LENGTH_SHORT).show()
                }
            } finally {
                _isSharing.value = false
            }
        }
    }

    private fun launchShareIntent(context: Context, uri: Uri, photo: PhotoAssetEntity, resolvedMimeType: String? = null) {
        val mimeType = resolvedMimeType ?: context.contentResolver.getType(uri) ?: when {
            photo.filename.endsWith(".mov", ignoreCase = true) -> "video/quicktime"
            photo.filename.endsWith(".mp4", ignoreCase = true) -> "video/mp4"
            photo.filename.endsWith(".heic", ignoreCase = true) -> "image/heic"
            photo.filename.endsWith(".png", ignoreCase = true) -> "image/png"
            else -> "image/*"
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(photo.filename, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(shareIntent, context.getString(R.string.photos_share_chooser_title))
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(chooser)
        } catch (e: Exception) {
            Toast.makeText(context, context.getString(R.string.photos_toast_share_launch_failed, e.message ?: ""), Toast.LENGTH_SHORT).show()
        }
    }

    // ---- Albums, People, Memories & Write-Back actions ----

    fun selectSubTab(tab: PhotosSubTab) {
        if (_subTab.value == tab) return
        _subTab.value = tab
        if (tab != PhotosSubTab.LIBRARY) {
            ensureCollectionsLoaded()
        }
        if (tab == PhotosSubTab.PEOPLE) {
            viewModelScope.launch { repository.ensureFaceCropUrlsFresh() }
        }
    }

    fun openFolder(folderId: String) {
        _currentFolderId.value = folderId
    }

    fun navigateUpFolder(): Boolean {
        val currentId = _currentFolderId.value
        if (currentId.isEmpty()) return false
        val parent = albumsWithStats.value.firstOrNull { it.album.id == currentId }?.album?.parentId.orEmpty()
        _currentFolderId.value = parent
        return true
    }

    fun openDetail(route: PhotosDetailRoute) {
        _detailRoute.value = route
        _detailHasMore.value = false
        detailContinuationMarker = null
        refreshActiveDetail()
    }

    fun closeDetail() {
        detailLoadJob?.cancel()
        detailLoadJob = null
        _detailRoute.value = null
        _detailRefreshing.value = false
        _detailHasMore.value = false
        detailContinuationMarker = null
    }

    fun returnToLibraryRoot() {
        if (_viewer.value != null) closeViewer()
        if (_searchOpen.value) closeSearch()
        if (_mapOpen.value) closePhotoMap()
        if (_recentlyDeletedState.value.isOpen) closeRecentlyDeleted()
        if (_detailRoute.value != null) closeDetail()
        _currentFolderId.value = ""
        _subTab.value = PhotosSubTab.LIBRARY
    }

    fun openViewerFromList(
        photo: PhotoAssetEntity,
        list: List<PhotoAssetEntity>,
        isRecentlyDeletedMode: Boolean = false
    ) {
        val effective = if (list.isEmpty()) listOf(photo) else list
        val index = effective.indexOfFirst { it.id == photo.id }.coerceAtLeast(0)
        _downloadState.value = DownloadState.Idle
        _viewer.value = ViewerState(
            photos = effective,
            index = index,
            isRecentlyDeletedMode = isRecentlyDeletedMode
        )
        viewerMonthJob?.cancel()
        viewerMonthJob = null
    }

    /** Picks a random historical photo from local storage for the "Random Memory" Easter egg. */
    suspend fun pickRandomMemory(): PhotoAssetEntity? = repository.getRandomPhoto()

    fun ensureCollectionsLoaded() {
        if (hasBootstrappedCollections || collectionsSyncJob?.isActive == true) return
        hasBootstrappedCollections = true
        refreshCollections(forceFull = false)
    }

    fun refreshCollections(forceFull: Boolean = false) {
        if (collectionsSyncJob?.isActive == true) return
        collectionsSyncJob = viewModelScope.launch {
            _collectionsSyncing.value = true
            try {
                // Fast first paint for albums & folders before the full changes walk finishes.
                repository.syncAlbumsList()
                val (smartCounts, trashCount) = repository.fetchSmartAlbumCountsAndTrash()
                if (smartCounts.isNotEmpty()) {
                    _smartAlbumCloudCounts.value = smartCounts
                }
                if (trashCount != null) {
                    _recentlyDeletedCount.value = trashCount
                }
                repository.syncCollections(forceFull = forceFull)
                repository.ensureFaceCropUrlsFresh()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "refreshCollections error", e)
            } finally {
                _collectionsSyncing.value = false
            }
        }
    }

    fun refreshActiveDetail() {
        val route = _detailRoute.value ?: return
        detailLoadJob?.cancel()
        detailLoadJob = viewModelScope.launch {
            _detailRefreshing.value = true
            try {
                var syncedHasPhotos = false
                when (route) {
                    is PhotosDetailRoute.SmartAlbum -> {
                        val res = repository.syncSmartAlbumPage(route.type, continuationMarker = null)
                        res.onSuccess { page ->
                            detailContinuationMarker = page.continuationMarker
                            _detailHasMore.value = page.hasMore
                            syncedHasPhotos = page.photos.isNotEmpty()
                        }.onFailure { err ->
                            Log.w(TAG, "SmartAlbum sync failed for ${route.type}: ${err.message}", err)
                        }
                    }
                    is PhotosDetailRoute.UserAlbum -> {
                        val res = repository.syncAlbumAssetsPage(route.albumId, continuationMarker = null)
                        res.getOrNull()?.let { page ->
                            detailContinuationMarker = page.continuationMarker
                            _detailHasMore.value = page.hasMore
                            syncedHasPhotos = page.photos.isNotEmpty()
                        }
                    }
                    is PhotosDetailRoute.Person -> repository.ensureFaceCropUrlsFresh()
                    is PhotosDetailRoute.Memory -> repository.hydrateMemoryAssets(route.memoryId)
                }
                if (syncedHasPhotos && detailPhotos.value.isEmpty()) {
                    // Wait for Room's async invalidation emission so non-empty collections never
                    // flash the empty-album placeholder between spinner stop and grid render.
                    withTimeoutOrNull(1000L) {
                        detailPhotos.first { it.isNotEmpty() }
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "refreshActiveDetail failed", e)
            } finally {
                _detailRefreshing.value = false
            }
        }
    }

    fun loadMoreAlbumPhotos() {
        val route = _detailRoute.value ?: return
        if (route !is PhotosDetailRoute.UserAlbum && route !is PhotosDetailRoute.SmartAlbum) return
        val marker = detailContinuationMarker?.takeIf { it.isNotBlank() } ?: return
        if (_detailRefreshing.value) return
        detailLoadJob?.cancel()
        detailLoadJob = viewModelScope.launch {
            _detailRefreshing.value = true
            try {
                val res = when (route) {
                    is PhotosDetailRoute.UserAlbum ->
                        repository.syncAlbumAssetsPage(route.albumId, continuationMarker = marker)
                    is PhotosDetailRoute.SmartAlbum ->
                        repository.syncSmartAlbumPage(route.type, continuationMarker = marker)
                }
                res.getOrNull()?.let { page ->
                    detailContinuationMarker = page.continuationMarker
                    _detailHasMore.value = page.hasMore
                }
            } finally {
                _detailRefreshing.value = false
            }
        }
    }

    private fun showMutationFailure(context: Application, op: String, err: Throwable) {
        Log.w(TAG, "$op failed: ${err.message}", err)
        val msg = formatError(err.message)
        Toast.makeText(context, context.getString(R.string.photos_toast_op_failed, msg), Toast.LENGTH_SHORT).show()
    }

    fun toggleFavorite(photo: PhotoAssetEntity) {
        if (_isMutating.value) return
        val target = !photo.isFavorite
        viewModelScope.launch {
            _isMutating.value = true
            val context = getApplication<Application>()
            try {
                val res = repository.setPhotoFavorite(photo.id, target)
                res.onSuccess { updated ->
                    // Update open viewer list in-place so the heart icon flips immediately without pager jumps.
                    _viewer.update { st ->
                        st ?: return@update null
                        st.copy(photos = st.photos.map { if (it.id == updated.id) updated else it })
                    }
                    _searchResults.update { list ->
                        if (list.isEmpty()) list else list.map { if (it.id == updated.id) updated else it }
                    }
                    if (updated.isFavorite != photo.isFavorite) {
                        _smartAlbumCloudCounts.update { map ->
                            val cur = map[SmartAlbumType.FAVORITE] ?: return@update map
                            val delta = if (updated.isFavorite) 1 else -1
                            map + (SmartAlbumType.FAVORITE to (cur + delta).coerceAtLeast(0))
                        }
                    }
                    val toastId = if (updated.isFavorite) R.string.photos_toast_fav_added else R.string.photos_toast_fav_removed
                    Toast.makeText(context, context.getString(toastId), Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    showMutationFailure(context, "setPhotoFavorite", err)
                }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun createAlbumOrFolder(name: String, isFolder: Boolean) {
        if (_isMutating.value || name.isBlank()) return
        val parentId = _currentFolderId.value
        viewModelScope.launch {
            _isMutating.value = true
            val context = getApplication<Application>()
            try {
                repository.createAlbum(name = name.trim(), parentFolderId = parentId, isFolder = isFolder)
                    .onSuccess { created ->
                        Toast.makeText(
                            context,
                            context.getString(R.string.photos_toast_album_created, created.name),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .onFailure { err ->
                        showMutationFailure(context, "createAlbumOrFolder", err)
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun renameAlbumOrFolder(albumId: String, newName: String) {
        if (_isMutating.value || newName.isBlank()) return
        viewModelScope.launch {
            _isMutating.value = true
            val context = getApplication<Application>()
            try {
                repository.renameAlbum(albumId, newName.trim())
                    .onSuccess {
                        Toast.makeText(context, context.getString(R.string.photos_toast_album_renamed), Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { err ->
                        showMutationFailure(context, "renameAlbumOrFolder", err)
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun deleteAlbumOrFolder(albumId: String) {
        if (_isMutating.value || albumId in _pendingDeletedAlbumIds.value) return
        val context = getApplication<Application>()
        _pendingDeletedAlbumIds.update { it + albumId }
        if ((_detailRoute.value as? PhotosDetailRoute.UserAlbum)?.albumId == albumId) {
            closeDetail()
        }
        if (_currentFolderId.value == albumId) {
            _currentFolderId.value = ""
        }
        container.undoBannerController.show(
            message = context.getString(R.string.photos_toast_album_deleted),
            actionLabel = context.getString(R.string.action_undo),
            onUndo = {
                _pendingDeletedAlbumIds.update { it - albumId }
            },
            onCommit = {
                viewModelScope.launch {
                    _isMutating.value = true
                    try {
                        repository.deleteAlbum(albumId)
                            .onFailure { err ->
                                showMutationFailure(context, "deleteAlbumOrFolder", err)
                            }
                    } finally {
                        _pendingDeletedAlbumIds.update { it - albumId }
                        _isMutating.value = false
                    }
                }
            }
        )
    }

    fun addPhotosToAlbum(albumId: String, assetIds: List<String>) {
        if (_isMutating.value || assetIds.isEmpty()) return
        viewModelScope.launch {
            _isMutating.value = true
            val context = getApplication<Application>()
            try {
                repository.addPhotosToAlbum(albumId, assetIds)
                    .onSuccess { added ->
                        Toast.makeText(
                            context,
                            context.getString(R.string.photos_toast_added_to_album, added),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .onFailure { err ->
                        showMutationFailure(context, "addPhotosToAlbum", err)
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun removePhotosFromAlbum(albumId: String, assetIds: List<String>) {
        val unique = assetIds.distinct().filter { it.isNotBlank() }
        if (unique.isEmpty()) return
        val context = getApplication<Application>()
        val removeSet = unique.toSet()
        _pendingRemovedFromAlbum.update { cur ->
            val merged = (cur[albumId].orEmpty()) + removeSet
            cur + (albumId to merged)
        }
        container.undoBannerController.show(
            message = context.getString(R.string.photos_toast_removed_from_album, unique.size),
            actionLabel = context.getString(R.string.action_undo),
            onUndo = {
                _pendingRemovedFromAlbum.update { cur ->
                    val next = (cur[albumId].orEmpty()) - removeSet
                    if (next.isEmpty()) cur - albumId else cur + (albumId to next)
                }
            },
            onCommit = {
                viewModelScope.launch {
                    _isMutating.value = true
                    try {
                        repository.removePhotosFromAlbum(albumId, unique)
                            .onFailure { err ->
                                showMutationFailure(context, "removePhotosFromAlbum", err)
                            }
                    } finally {
                        _pendingRemovedFromAlbum.update { cur ->
                            val next = (cur[albumId].orEmpty()) - removeSet
                            if (next.isEmpty()) cur - albumId else cur + (albumId to next)
                        }
                        _isMutating.value = false
                    }
                }
            }
        )
    }

    fun openAlbumPickerForPhoto(photo: PhotoAssetEntity) {
        _albumPickerPhoto.value = photo
        _albumPickerPhotoIds.value = listOf(photo.id)
        ensureCollectionsLoaded()
    }

    fun openAlbumPickerForPhotos(photoIds: List<String>) {
        val unique = photoIds.distinct().filter { it.isNotBlank() }
        if (unique.isEmpty()) return
        _albumPickerPhoto.value = null
        _albumPickerPhotoIds.value = unique
        ensureCollectionsLoaded()
    }

    fun dismissAlbumPicker() {
        _albumPickerPhoto.value = null
        _albumPickerPhotoIds.value = emptyList()
    }

    // ---- Batch gallery & album actions ----

    fun batchDownloadPhotos(context: Context, photos: List<PhotoAssetEntity>) {
        val unique = photos.distinctBy { it.id }
        if (unique.isEmpty() || batchOpJob?.isActive == true) return
        val appCtx = context.applicationContext
        batchOpJob = viewModelScope.launch {
            var succeeded = 0
            var failed = 0
            try {
                unique.forEachIndexed { idx, photo ->
                    _batchProgressMessage.value = appCtx.getString(
                        R.string.photos_batch_downloading_progress,
                        idx + 1,
                        unique.size
                    )
                    val res = MediaStoreDownloader.downloadAsset(appCtx, photo, repository)
                    if (res.isSuccess) succeeded++ else failed++
                }
                withContext(Dispatchers.Main) {
                    val msg = if (failed == 0) {
                        appCtx.getString(R.string.photos_batch_download_done, succeeded)
                    } else {
                        appCtx.getString(R.string.photos_batch_download_partial, succeeded, failed)
                    }
                    Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
                }
            } finally {
                _batchProgressMessage.value = null
            }
        }
    }

    fun batchSharePhotos(context: Context, photos: List<PhotoAssetEntity>) {
        val unique = photos.distinctBy { it.id }
        if (unique.isEmpty() || _isSharing.value || batchOpJob?.isActive == true) return
        if (unique.size > MAX_BATCH_SHARE_COUNT) {
            Toast.makeText(
                context,
                context.getString(R.string.photos_batch_share_limit_exceeded, MAX_BATCH_SHARE_COUNT),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        if (unique.size == 1) {
            sharePhoto(context, unique.first())
            return
        }
        val appCtx = context.applicationContext
        _isSharing.value = true
        batchOpJob = viewModelScope.launch {
            try {
                val uris = ArrayList<Uri>(unique.size)
                val mimeTypes = HashSet<String>()
                var firstName = unique.first().filename
                unique.forEachIndexed { idx, photo ->
                    _batchProgressMessage.value = appCtx.getString(
                        R.string.photos_batch_preparing_share_progress,
                        idx + 1,
                        unique.size
                    )
                    val res = MediaStoreDownloader.prepareShareFile(appCtx, photo, repository)
                    res.getOrNull()?.let { (uri, mime) ->
                        uris.add(uri)
                        mimeTypes.add(mime)
                        if (uris.size == 1) firstName = photo.filename
                    }
                }
                if (uris.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            appCtx,
                            appCtx.getString(R.string.photos_toast_share_prep_failed, appCtx.getString(R.string.drive_err_dl_generic)),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    return@launch
                }
                val combinedMime = when {
                    mimeTypes.size == 1 -> mimeTypes.first()
                    mimeTypes.all { it.startsWith("image/") } -> "image/*"
                    mimeTypes.all { it.startsWith("video/") } -> "video/*"
                    else -> "*/*"
                }
                withContext(Dispatchers.Main) {
                    if (uris.size == 1) {
                        launchShareIntent(context, uris.first(), unique.first(), combinedMime)
                    } else {
                        val clip = android.content.ClipData.newRawUri(firstName, uris.first())
                        for (i in 1 until uris.size) {
                            clip.addItem(android.content.ClipData.Item(uris[i]))
                        }
                        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                            type = combinedMime
                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                            clipData = clip
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        val chooser = Intent.createChooser(intent, context.getString(R.string.photos_share_chooser_title)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        try {
                            context.startActivity(chooser)
                        } catch (e: Exception) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.photos_toast_share_launch_failed, e.message ?: ""),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            } finally {
                _isSharing.value = false
                _batchProgressMessage.value = null
            }
        }
    }

    fun batchSetFavorite(photos: List<PhotoAssetEntity>, favorite: Boolean) {
        val unique = photos.distinctBy { it.id }
        if (unique.isEmpty() || _isMutating.value) return
        viewModelScope.launch {
            _isMutating.value = true
            val context = getApplication<Application>()
            var changed = 0
            try {
                for (photo in unique) {
                    val res = repository.setPhotoFavorite(photo.id, favorite)
                    res.onSuccess { updated ->
                        if (updated.isFavorite != photo.isFavorite) changed++
                        _viewer.update { st ->
                            st ?: return@update null
                            st.copy(photos = st.photos.map { if (it.id == updated.id) updated else it })
                        }
                        _searchResults.update { list ->
                            if (list.isEmpty()) list else list.map { if (it.id == updated.id) updated else it }
                        }
                    }
                }
                if (changed > 0) {
                    _smartAlbumCloudCounts.update { map ->
                        val cur = map[SmartAlbumType.FAVORITE] ?: return@update map
                        val delta = if (favorite) changed else -changed
                        map + (SmartAlbumType.FAVORITE to (cur + delta).coerceAtLeast(0))
                    }
                }
                val toastRes = if (favorite) R.string.photos_toast_fav_added else R.string.photos_toast_fav_removed
                Toast.makeText(context, context.getString(toastRes), Toast.LENGTH_SHORT).show()
            } finally {
                _isMutating.value = false
            }
        }
    }

    // ---- Native Photos Recently Deleted (Global & China CloudKit) ----

    fun openRecentlyDeleted() {
        // Flush any pending optimistic photo deletions so newly deleted items appear immediately.
        container.undoBannerController.flushPending()
        _recentlyDeletedState.update { it.copy(isOpen = true, selectedIds = emptySet(), errorMessage = null) }
        refreshRecentlyDeleted()
    }

    fun closeRecentlyDeleted() {
        recentlyDeletedLoadJob?.cancel()
        recentlyDeletedLoadJob = null
        recentlyDeletedContinuationMarker = null
        _recentlyDeletedState.value = PhotosRecentlyDeletedUiState(isOpen = false)
    }

    fun refreshRecentlyDeleted() {
        recentlyDeletedLoadJob?.cancel()
        recentlyDeletedContinuationMarker = null
        recentlyDeletedLoadJob = viewModelScope.launch {
            _recentlyDeletedState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                pendingTrashCommitJob?.join()
                val res = repository.fetchRecentlyDeletedPhotosPage(continuationMarker = null, limit = 100)
                res.onSuccess { page ->
                    recentlyDeletedContinuationMarker = page.continuationMarker
                    _recentlyDeletedState.update { cur ->
                        cur.copy(
                            items = page.items,
                            isLoading = false,
                            hasMore = page.hasMore,
                            selectedIds = cur.selectedIds.intersect(page.items.map { it.photo.id }.toSet())
                        )
                    }
                    if (!page.hasMore) {
                        _recentlyDeletedCount.value = page.items.size
                    } else if ((_recentlyDeletedCount.value ?: 0) < page.items.size) {
                        _recentlyDeletedCount.value = page.items.size
                    }
                }.onFailure { err ->
                    Log.w(TAG, "refreshRecentlyDeleted failed", err)
                    _recentlyDeletedState.update {
                        it.copy(isLoading = false, errorMessage = formatError(err.message))
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _recentlyDeletedState.update {
                    it.copy(isLoading = false, errorMessage = formatError(e.message))
                }
            }
        }
    }

    fun loadMoreRecentlyDeleted() {
        val marker = recentlyDeletedContinuationMarker?.takeIf { it.isNotBlank() } ?: return
        if (_recentlyDeletedState.value.isLoading) return
        recentlyDeletedLoadJob?.cancel()
        recentlyDeletedLoadJob = viewModelScope.launch {
            _recentlyDeletedState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val res = repository.fetchRecentlyDeletedPhotosPage(continuationMarker = marker, limit = 100)
                res.onSuccess { page ->
                    recentlyDeletedContinuationMarker = page.continuationMarker
                    _recentlyDeletedState.update { cur ->
                        val existingIds = cur.items.mapTo(HashSet()) { it.photo.id }
                        val merged = cur.items + page.items.filter { it.photo.id !in existingIds }
                        cur.copy(
                            items = merged,
                            isLoading = false,
                            hasMore = page.hasMore
                        )
                    }
                    if (!page.hasMore) {
                        _recentlyDeletedCount.value = _recentlyDeletedState.value.items.size
                    }
                }.onFailure { err ->
                    Log.w(TAG, "loadMoreRecentlyDeleted failed", err)
                    _recentlyDeletedState.update {
                        it.copy(isLoading = false, errorMessage = formatError(err.message))
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _recentlyDeletedState.update {
                    it.copy(isLoading = false, errorMessage = formatError(e.message))
                }
            }
        }
    }

    fun toggleRecentlyDeletedSelection(photoId: String) {
        _recentlyDeletedState.update { cur ->
            val next = if (photoId in cur.selectedIds) cur.selectedIds - photoId else cur.selectedIds + photoId
            cur.copy(selectedIds = next)
        }
    }

    fun selectAllRecentlyDeleted() {
        _recentlyDeletedState.update { cur ->
            val allIds = cur.items.mapTo(LinkedHashSet()) { it.photo.id }
            val next = if (cur.selectedIds.size >= allIds.size) emptySet() else allIds
            cur.copy(selectedIds = next)
        }
    }

    fun clearRecentlyDeletedSelection() {
        _recentlyDeletedState.update { it.copy(selectedIds = emptySet()) }
    }

    fun dismissRecentlyDeletedError() {
        _recentlyDeletedState.update { it.copy(errorMessage = null) }
    }

    private fun removeIdsFromViewer(removedIds: Set<String>) {
        if (removedIds.isEmpty()) return
        val cur = _viewer.value ?: return
        val remaining = cur.photos.filterNot { it.id in removedIds }
        if (remaining.isEmpty()) {
            closeViewer()
        } else {
            val nextIndex = cur.index.coerceIn(0, remaining.lastIndex)
            _viewer.value = cur.copy(photos = remaining, index = nextIndex)
        }
    }

    fun trashPhotos(assetIds: List<String>) {
        val unique = assetIds.distinct().filter { it.isNotBlank() }
        if (unique.isEmpty()) return
        val pendingSet = unique.toSet()
        val context = getApplication<Application>()
        val viewerSnapshot = _viewer.value

        // UI-first optimistic delete: hide photos immediately and display the Undo banner on
        // the same frame, committing the CloudKit mutation only after the 5s undo window closes.
        _pendingTrashedPhotoIds.update { it + pendingSet }
        removeIdsFromViewer(pendingSet)

        container.undoBannerController.show(
            message = context.getString(R.string.photos_toast_trashed, pendingSet.size),
            actionLabel = context.getString(R.string.action_undo),
            onUndo = {
                _pendingTrashedPhotoIds.update { it - pendingSet }
                if (viewerSnapshot != null && (_viewer.value == null || _viewer.value?.sessionId == viewerSnapshot.sessionId)) {
                    _viewer.value = viewerSnapshot
                }
            },
            onCommit = {
                pendingTrashCommitJob = viewModelScope.launch {
                    _isMutating.value = true
                    try {
                        repository.trashPhotos(unique)
                            .onSuccess { succeeded ->
                                val removedSet = succeeded.toSet()
                                if (removedSet.isNotEmpty()) {
                                    _searchResults.update { list ->
                                        if (list.isEmpty()) list else list.filterNot { it.id in removedSet }
                                    }
                                    _recentlyDeletedCount.update { cur -> (cur ?: 0) + removedSet.size }
                                }
                            }
                            .onFailure { err ->
                                showMutationFailure(context, "trashPhotos", err)
                            }
                    } finally {
                        _pendingTrashedPhotoIds.update { it - pendingSet }
                        _isMutating.value = false
                    }
                }
            }
        )
    }

    fun recoverRecentlyDeletedPhotos(items: List<app.acloudroid.qwq.feature.photos.data.PhotoRepository.RecentlyDeletedPhotoItem>) {
        val unique = items.distinctBy { it.photo.id }
        if (unique.isEmpty() || _recentlyDeletedState.value.isOperating) return
        viewModelScope.launch {
            _recentlyDeletedState.update { it.copy(isOperating = true, errorMessage = null) }
            val context = getApplication<Application>()
            try {
                repository.recoverPhotos(unique.map { it.photo })
                    .onSuccess { succeeded ->
                        val restoredSet = succeeded.toSet()
                        if (restoredSet.isNotEmpty()) {
                            removeIdsFromViewer(restoredSet)
                            _recentlyDeletedState.update { cur ->
                                cur.copy(
                                    items = cur.items.filterNot { it.photo.id in restoredSet },
                                    selectedIds = cur.selectedIds - restoredSet
                                )
                            }
                            _recentlyDeletedCount.update { cur ->
                                cur?.let { (it - restoredSet.size).coerceAtLeast(0) }
                            }
                            Toast.makeText(
                                context,
                                context.getString(R.string.photos_toast_recovered, restoredSet.size),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    .onFailure { err ->
                        val msg = formatError(err.message)
                        _recentlyDeletedState.update { it.copy(errorMessage = msg) }
                        Toast.makeText(context, context.getString(R.string.photos_toast_op_failed, msg), Toast.LENGTH_SHORT).show()
                    }
            } finally {
                _recentlyDeletedState.update { it.copy(isOperating = false) }
            }
        }
    }

    fun expungeRecentlyDeletedPhotos(items: List<app.acloudroid.qwq.feature.photos.data.PhotoRepository.RecentlyDeletedPhotoItem>) {
        val unique = items.distinctBy { it.photo.id }
        if (unique.isEmpty() || _recentlyDeletedState.value.isOperating) return
        viewModelScope.launch {
            _recentlyDeletedState.update { it.copy(isOperating = true, errorMessage = null) }
            val context = getApplication<Application>()
            try {
                repository.expungePhotos(unique.map { it.photo.id })
                    .onSuccess { succeeded ->
                        val deletedSet = succeeded.toSet()
                        if (deletedSet.isNotEmpty()) {
                            removeIdsFromViewer(deletedSet)
                            _recentlyDeletedState.update { cur ->
                                cur.copy(
                                    items = cur.items.filterNot { it.photo.id in deletedSet },
                                    selectedIds = cur.selectedIds - deletedSet
                                )
                            }
                            _recentlyDeletedCount.update { cur ->
                                cur?.let { (it - deletedSet.size).coerceAtLeast(0) }
                            }
                            Toast.makeText(
                                context,
                                context.getString(R.string.photos_toast_expunged, deletedSet.size),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    .onFailure { err ->
                        val msg = formatError(err.message)
                        _recentlyDeletedState.update { it.copy(errorMessage = msg) }
                        Toast.makeText(context, context.getString(R.string.photos_toast_op_failed, msg), Toast.LENGTH_SHORT).show()
                    }
            } finally {
                _recentlyDeletedState.update { it.copy(isOperating = false) }
            }
        }
    }

    fun loadRecentPhotosForPicker() {
        viewModelScope.launch {
            _pickerLibraryPhotos.value = repository.getRecentPhotosForPicker(200)
        }
    }

    fun openMemoryWebPlayer(memoryId: String) {
        val trimmed = memoryId.trim()
        val match = memoriesWithCover.value.firstOrNull {
            it.memory.id == trimmed || it.memory.remappedId == trimmed
        }?.memory
        val url = buildMemoryWebUrl(
            isChinaMainland = repository.sessionManager.isChinaMainland(),
            memoryId = match?.id ?: trimmed,
            remappedId = match?.remappedId
        )
        val title = match?.let { (it.title.ifBlank { it.subtitle }).replace("\n", "") }?.takeIf { it.isNotBlank() }
        Log.d(TAG, "Opening memory web player: $url")
        _showWebMemoryTarget.value = MemoryWebTarget(url = url, title = title)
    }

    fun closeMemoryWebPlayer() {
        _showWebMemoryTarget.value = null
    }

    // ---- Local AI person corrections ----

    fun renamePerson(personId: String, newName: String) {
        if (_isMutating.value || newName.isBlank()) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.renameLocalOrCloudPerson(personId, newName)
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun rejectAssetsFromPerson(personId: String, assetIds: List<String>, personName: String) {
        if (_isMutating.value || assetIds.isEmpty()) return
        val context = getApplication<Application>()
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.rejectAssetFromPerson(personId, assetIds)
                    .onSuccess {
                        Toast.makeText(
                            context,
                            context.getString(R.string.photos_person_not_this_done, personName),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun reassignAssetsToPerson(assetIds: List<String>, sourcePersonId: String?, targetPersonId: String) {
        if (_isMutating.value || assetIds.isEmpty()) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.reassignAssetsToPerson(assetIds, sourcePersonId, targetPersonId)
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun mergePersonsLocally(sourcePersonId: String, targetPersonId: String) {
        if (_isMutating.value || sourcePersonId == targetPersonId) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.mergePersonsLocally(sourcePersonId, targetPersonId)
                if ((_detailRoute.value as? PhotosDetailRoute.Person)?.personId == sourcePersonId) {
                    _detailRoute.value = PhotosDetailRoute.Person(targetPersonId)
                }
            } finally {
                _isMutating.value = false
            }
        }
    }

    private val _personReferences = MutableStateFlow<app.acloudroid.qwq.feature.photos.ai.cluster.PersonReferenceSnapshot?>(null)
    val personReferences: StateFlow<app.acloudroid.qwq.feature.photos.ai.cluster.PersonReferenceSnapshot?> = _personReferences.asStateFlow()

    private val _personReviewCandidates = MutableStateFlow<List<app.acloudroid.qwq.feature.photos.ai.cluster.PersonReviewCandidate>>(emptyList())
    val personReviewCandidates: StateFlow<List<app.acloudroid.qwq.feature.photos.ai.cluster.PersonReviewCandidate>> = _personReviewCandidates.asStateFlow()

    private var reviewOwnerPersonId: String? = null

    fun loadPersonReviewCandidates(personId: String) {
        reviewOwnerPersonId = personId
        _personReviewCandidates.value = emptyList()
        viewModelScope.launch {
            val list = runCatching {
                aiCoordinator.clusterer.getReviewCandidatesForPerson(personId)
            }.getOrDefault(emptyList())
            if (reviewOwnerPersonId == personId) {
                _personReviewCandidates.value = list
            }
        }
    }

    fun confirmPersonReviewCandidate(
        personId: String,
        candidate: app.acloudroid.qwq.feature.photos.ai.cluster.PersonReviewCandidate
    ) {
        _personReviewCandidates.value = _personReviewCandidates.value.filterNot { it.faceId == candidate.faceId }
        viewModelScope.launch {
            runCatching { aiCoordinator.clusterer.confirmReviewCandidate(personId, candidate) }
        }
    }

    fun rejectPersonReviewCandidate(
        personId: String,
        candidate: app.acloudroid.qwq.feature.photos.ai.cluster.PersonReviewCandidate
    ) {
        _personReviewCandidates.value = _personReviewCandidates.value.filterNot { it.faceId == candidate.faceId }
        viewModelScope.launch {
            runCatching { aiCoordinator.clusterer.rejectReviewCandidate(personId, candidate) }
        }
    }

    fun skipPersonReviewCandidate(
        candidate: app.acloudroid.qwq.feature.photos.ai.cluster.PersonReviewCandidate
    ) {
        _personReviewCandidates.value = _personReviewCandidates.value.filterNot { it.faceId == candidate.faceId }
    }

    fun loadPersonReferences(personId: String) {
        viewModelScope.launch {
            // Immediately display current DB references (instant open, zero network stall).
            _personReferences.value = runCatching {
                aiCoordinator.clusterer.getPersonReferences(personId)
            }.getOrNull()
            // If background worker hasn't upgraded this person's thumbnail refs to full-original
            // crops yet, prioritize them silently in the background and refresh the grid once done.
            val upgraded = runCatching {
                aiCoordinator.clusterer.upgradePersonReferencesToOriginalIfNeeded(personId)
            }.getOrDefault(false)
            if (upgraded && _personReferences.value?.personId == personId) {
                _personReferences.value = runCatching {
                    aiCoordinator.clusterer.getPersonReferences(personId)
                }.getOrNull()
            }
        }
    }

    fun addPersonReferenceAssets(personId: String, assetIds: List<String>) {
        if (_isMutating.value || assetIds.isEmpty()) return
        val context = getApplication<Application>()
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.addReferenceAssets(personId, assetIds)
                    .onSuccess { count ->
                        val msg = if (count > 0) {
                            context.getString(R.string.photos_person_ref_added_toast, count)
                        } else {
                            context.getString(R.string.photos_person_ref_none_found_toast)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        _personReferences.value = runCatching {
                            aiCoordinator.clusterer.getPersonReferences(personId)
                        }.getOrNull()
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun removePersonReferenceFace(personId: String, faceId: String) {
        if (_isMutating.value) return
        val context = getApplication<Application>()
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.removeReferenceFace(personId, faceId)
                    .onSuccess {
                        Toast.makeText(
                            context,
                            context.getString(R.string.photos_person_ref_removed_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                        _personReferences.value = runCatching {
                            aiCoordinator.clusterer.getPersonReferences(personId)
                        }.getOrNull()
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun restorePersonCloudSeed(personId: String) {
        if (_isMutating.value) return
        val context = getApplication<Application>()
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.restoreCloudSeedReference(personId)
                    .onSuccess {
                        Toast.makeText(
                            context,
                            context.getString(R.string.photos_person_ref_restored_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                        _personReferences.value = runCatching {
                            aiCoordinator.clusterer.getPersonReferences(personId)
                        }.getOrNull()
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun reconcilePersonByReferences(personId: String) {
        if (_isMutating.value) return
        val context = getApplication<Application>()
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.reconcilePersonAutoFaces(personId)
                    .onSuccess {
                        Toast.makeText(
                            context,
                            context.getString(R.string.photos_person_ref_reconciled_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                        _personReferences.value = runCatching {
                            aiCoordinator.clusterer.getPersonReferences(personId)
                        }.getOrNull()
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun setPersonCoverFromAsset(personId: String, assetId: String) {
        if (_isMutating.value) return
        val context = getApplication<Application>()
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.setPersonCoverFromAsset(personId, assetId)
                    .onSuccess {
                        Toast.makeText(
                            context,
                            context.getString(R.string.photos_person_cover_updated_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .onFailure {
                        Toast.makeText(
                            context,
                            context.getString(R.string.photos_person_cover_failed_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun resetPersonCoverToDefault(personId: String) {
        if (_isMutating.value) return
        val context = getApplication<Application>()
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.resetPersonCoverToDefault(personId)
                    .onSuccess {
                        Toast.makeText(
                            context,
                            context.getString(R.string.photos_person_cover_reset_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun dismissUnnamedPerson(personId: String) {
        if (_isMutating.value) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                aiCoordinator.clusterer.dismissPersonAsNonPerson(personId)
                if ((_detailRoute.value as? PhotosDetailRoute.Person)?.personId == personId) {
                    closeDetail()
                }
            } finally {
                _isMutating.value = false
            }
        }
    }

    // ---- In-app search actions ----

    fun openSearch() {
        _searchOpen.value = true
        ensureCollectionsLoaded()
        viewModelScope.launch { repository.ensureFaceCropUrlsFresh() }
        if (aiCoordinator.isSemanticReady()) {
            viewModelScope.launch {
                _searchAiWarming.value = true
                try {
                    aiCoordinator.warmupTextSearchModel()
                } finally {
                    _searchAiWarming.value = false
                }
            }
        }
    }

    fun closeSearch() {
        searchJob?.cancel()
        searchJob = null
        _searchOpen.value = false
        _mapOpen.value = false
        _searchQuery.value = ""
        _searchResults.value = emptyList()
        _searchHasMore.value = false
        _searchLoading.value = false
        _searchLoadingMore.value = false
        _searchQueryKind.value = SearchQueryKind.EMPTY
        _searchMatchOrigins.value = emptyMap()
        _searchAiWarming.value = false
        cachedHybridResults = emptyList()
        viewModelScope.launch { aiCoordinator.onSearchClosed() }
    }

    fun openPhotoMap(focusLat: Double? = null, focusLon: Double? = null) {
        _mapOpenedFromViewer.value = false
        _mapFocusTarget.value = if (focusLat != null && focusLon != null) {
            PhotoMapFocusTarget(latitude = focusLat, longitude = focusLon)
        } else {
            null
        }
        _mapOpen.value = true
    }

    /**
     * Opens Photo Map directly from a photo's info card inside the full-screen viewer.
     *
     * - If the Photo Map was ALREADY open beneath the viewer (e.g. Albums -> Map -> Photo),
     *   closes the viewer and smoothly flies the underlying map to the photo's coordinates.
     * - Otherwise keeps the viewer mounted underneath and overlays the map above it so exiting
     *   the map returns seamlessly to the exact same full-screen preview (with predictive back!).
     */
    fun openPhotoMapFromViewer(focusLat: Double, focusLon: Double) {
        _mapFocusTarget.value = PhotoMapFocusTarget(latitude = focusLat, longitude = focusLon)
        if (_mapOpen.value && !_mapOpenedFromViewer.value) {
            closeViewer()
        } else {
            _mapOpenedFromViewer.value = true
            _mapOpen.value = true
        }
    }

    fun closePhotoMap() {
        _mapOpen.value = false
        _mapOpenedFromViewer.value = false
        _mapFocusTarget.value = null
    }

    suspend fun getPhotosByIds(ids: List<String>): List<PhotoAssetEntity> =
        repository.getPhotosByIds(ids)

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        runSearchDebounced(query, _searchMediaFilter.value, immediate = query.isBlank())
    }

    fun submitSearchQuery(query: String = _searchQuery.value) {
        val trimmed = query.trim()
        _searchQuery.value = query
        if (trimmed.isNotEmpty()) {
            _recentSearchQueries.update { prev ->
                (listOf(trimmed) + prev.filterNot { it.equals(trimmed, ignoreCase = true) }).take(8)
            }
        }
        runSearchDebounced(query, _searchMediaFilter.value, immediate = true)
    }

    fun setSearchMediaFilter(filter: PhotoSearchMediaTypeFilter) {
        if (_searchMediaFilter.value == filter) return
        _searchMediaFilter.value = filter
        if (_searchQuery.value.isNotBlank()) {
            runSearchDebounced(_searchQuery.value, filter, immediate = true)
        }
    }

    fun clearRecentSearchQueries() {
        _recentSearchQueries.value = emptyList()
    }

    fun loadMoreSearchResults() {
        if (_searchLoading.value || _searchLoadingMore.value || !_searchHasMore.value) return
        if (cachedHybridResults.isNotEmpty()) {
            val shown = _searchResults.value.size
            val nextSlice = cachedHybridResults.drop(shown).take(SEARCH_PAGE_SIZE)
            if (nextSlice.isNotEmpty()) {
                _searchResults.value = _searchResults.value + nextSlice
                _searchHasMore.value = shown + nextSlice.size < cachedHybridResults.size
            } else {
                _searchHasMore.value = false
            }
            return
        }
        val q = _searchQuery.value
        val tail = _searchResults.value.lastOrNull() ?: return
        val filter = _searchMediaFilter.value
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _searchLoadingMore.value = true
            try {
                val page = repository.searchInAppPhotosPage(
                    rawQuery = q,
                    typeFilter = filter,
                    after = tail.assetDate to tail.id,
                    limit = SEARCH_PAGE_SIZE
                )
                val existingIds = _searchResults.value.mapTo(HashSet()) { it.id }
                val merged = _searchResults.value + page.photos.filter { existingIds.add(it.id) }
                _searchResults.value = merged
                _searchHasMore.value = page.hasMore
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "loadMoreSearchResults failed", e)
            } finally {
                _searchLoadingMore.value = false
            }
        }
    }

    private fun runSearchDebounced(
        query: String,
        filter: PhotoSearchMediaTypeFilter,
        immediate: Boolean
    ) {
        searchJob?.cancel()
        cachedHybridResults = emptyList()
        _searchMatchOrigins.value = emptyMap()
        if (query.isBlank()) {
            _searchResults.value = emptyList()
            _searchHasMore.value = false
            _searchLoading.value = false
            _searchLoadingMore.value = false
            _searchQueryKind.value = SearchQueryKind.EMPTY
            return
        }
        searchJob = viewModelScope.launch {
            _searchLoading.value = true
            if (!immediate) delay(160L)
            try {
                if (filter == PhotoSearchMediaTypeFilter.OCR_TEXT) {
                    val ocrIds = aiCoordinator.searchOcrOnly(query.trim(), limit = 300)
                    val extraMap = if (ocrIds.isNotEmpty()) {
                        repository.getPhotosByIds(ocrIds).associateBy { it.id }
                    } else {
                        emptyMap()
                    }
                    val fused = HybridSearchFusion.fuse(
                        sqlRows = emptyList(),
                        ocrOrderedIds = ocrIds,
                        semanticOrderedIds = emptyList(),
                        extraEntitiesById = extraMap,
                        allowedTypeFilter = { true }
                    )
                    cachedHybridResults = fused.photos
                    _searchMatchOrigins.value = fused.originByAssetId
                    _searchResults.value = fused.photos.take(SEARCH_PAGE_SIZE)
                    _searchHasMore.value = fused.photos.size > SEARCH_PAGE_SIZE
                    _searchQueryKind.value = SearchQueryKind.TEXT
                } else {
                    val parsed = PickerQueryHelper.parseSearchQuery(query)
                    if (parsed is ParsedPickerSearch.TextQuery && aiCoordinator.isAiActiveAndReady()) {
                        coroutineScope {
                            val sqlDeferred = async {
                                repository.searchInAppPhotosPage(
                                    rawQuery = query,
                                    typeFilter = filter,
                                    after = null,
                                    limit = 300
                                )
                            }
                            val aiDeferred = async {
                                aiCoordinator.searchSemanticAndOcr(
                                    query = parsed.text,
                                    mediaFilterSqlCode = filter.sqlFilter.sqlCode,
                                    topSemanticK = 200
                                )
                            }
                            val sqlPage = sqlDeferred.await()
                            val (ocrIds, semIds) = aiDeferred.await()
                            val extraIds = (ocrIds + semIds).distinct()
                            val extraMap = if (extraIds.isNotEmpty()) {
                                repository.getPhotosByIds(extraIds).associateBy { it.id }
                            } else {
                                emptyMap()
                            }
                            val fused = HybridSearchFusion.fuse(
                                sqlRows = sqlPage.photos,
                                ocrOrderedIds = ocrIds,
                                semanticOrderedIds = semIds,
                                extraEntitiesById = extraMap,
                                allowedTypeFilter = { photo ->
                                    when (filter) {
                                        PhotoSearchMediaTypeFilter.ALL, PhotoSearchMediaTypeFilter.OCR_TEXT -> true
                                        PhotoSearchMediaTypeFilter.IMAGES -> photo.mediaType != "VIDEO"
                                        PhotoSearchMediaTypeFilter.VIDEOS -> photo.mediaType == "VIDEO"
                                    }
                                }
                            )
                            cachedHybridResults = fused.photos
                            _searchMatchOrigins.value = fused.originByAssetId
                            _searchResults.value = fused.photos.take(SEARCH_PAGE_SIZE)
                            _searchHasMore.value = fused.photos.size > SEARCH_PAGE_SIZE
                            _searchQueryKind.value = SearchQueryKind.TEXT
                        }
                    } else {
                        val page = repository.searchInAppPhotosPage(
                            rawQuery = query,
                            typeFilter = filter,
                            after = null,
                            limit = SEARCH_PAGE_SIZE
                        )
                        _searchResults.value = page.photos
                        _searchHasMore.value = page.hasMore
                        _searchQueryKind.value = page.queryKind
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "searchInAppPhotosPage failed", e)
            } finally {
                _searchLoading.value = false
            }
        }
    }

    private fun smartAlbumLabelRes(type: SmartAlbumType): Int = when (type) {
        SmartAlbumType.FAVORITE -> R.string.photos_smart_favorite
        SmartAlbumType.VIDEO -> R.string.photos_smart_video
        SmartAlbumType.LIVE -> R.string.photos_smart_live
        SmartAlbumType.DEPTH -> R.string.photos_smart_portrait
        SmartAlbumType.SCREENSHOT -> R.string.photos_smart_screenshot
        SmartAlbumType.SELFIE -> R.string.photos_smart_selfie
        SmartAlbumType.PANORAMA -> R.string.photos_smart_panorama
        SmartAlbumType.SLOMO -> R.string.photos_smart_slomo
        SmartAlbumType.TIMELAPSE -> R.string.photos_smart_timelapse
        SmartAlbumType.ANIMATED -> R.string.photos_smart_animated
        SmartAlbumType.HIDDEN -> R.string.photos_smart_hidden
    }

    companion object {
        private const val TAG = "PhotosViewModel"
        private const val SEARCH_PAGE_SIZE = 180
        const val MAX_BATCH_SHARE_COUNT = 20

        /** Change-feed page size for the toolbar refresh (`/records/changes` caps at 200). */
        private const val INCREMENTAL_PAGE_LIMIT = 100

        /**
         * How long a month stays subscribed after leaving the viewport.
         *
         * Long enough to survive the visible-window churn of a fast fling (which can rewrite the
         * window several times per second) but short enough that memory still tracks the viewport
         * rather than the whole library.
         */
        private const val MONTH_EVICTION_GRACE_MS = 4_000L
    }
}
