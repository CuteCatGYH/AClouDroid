package app.acloudroid.qwq.feature.drive.ui

import android.app.Application
import app.acloudroid.qwq.R
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.data.settings.DriveDisplayMode
import app.acloudroid.qwq.data.settings.DriveSortField
import app.acloudroid.qwq.data.settings.DriveSortOrder
import app.acloudroid.qwq.feature.drive.data.DriveDeltaPlanner
import app.acloudroid.qwq.feature.drive.data.DriveDownloadTaskState
import app.acloudroid.qwq.feature.drive.data.DriveDownloader
import app.acloudroid.qwq.feature.drive.data.DriveRepository
import app.acloudroid.qwq.feature.drive.data.DriveTrashItem
import app.acloudroid.qwq.feature.drive.data.db.DriveItemEntity
import app.acloudroid.qwq.feature.drive.data.db.DriveUploadEntity
import app.acloudroid.qwq.feature.drive.work.DriveUploadWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * One level of the folder stack.
 */
data class DriveCrumb(
    val drivewsid: String,
    val name: String
)

/**
 * Saved scroll anchor for a Drive folder, including whether the One UI Viewing Area header
 * was collapsed so returning to a scrolled folder restores both position and header state.
 */
data class DriveScrollPosition(
    val index: Int,
    val offset: Int,
    val headerCollapsed: Boolean = index > 0 || offset > 0
) {
    /**
     * Clamps the saved anchor to the currently loaded [itemCount] without losing the collapsed
     * header requirement when the restored position is still below the top.
     */
    fun resolveForItemCount(itemCount: Int): DriveScrollPosition {
        if (itemCount <= 0) return DriveScrollPosition(0, 0, headerCollapsed = false)
        val safeIndex = index.coerceIn(0, itemCount - 1)
        val safeOffset = if (safeIndex == index) offset.coerceAtLeast(0) else 0
        val shouldCollapse = headerCollapsed || safeIndex > 0 || safeOffset > 0
        return DriveScrollPosition(
            index = safeIndex,
            offset = safeOffset,
            headerCollapsed = shouldCollapse
        )
    }
}

data class DriveUiState(
    /** Trail from the root to the folder currently shown. Never empty once the root is known. */
    val trail: List<DriveCrumb> = emptyList(),
    val items: List<DriveItemEntity> = emptyList(),
    /**
     * `drivewsid` that [items] actually belong to. During folder transitions [currentDrivewsid]
     * updates immediately while Room emits the target folder's children asynchronously; UI
     * scroll restoration waits until `itemsDrivewsid == currentDrivewsid` so `scrollToItem`
     * never clamps against the previous folder's items.
     */
    val itemsDrivewsid: String = "",
    val displayMode: DriveDisplayMode = DriveDisplayMode.LIST,
    val sortField: DriveSortField = DriveSortField.NAME,
    val sortOrder: DriveSortOrder = DriveSortOrder.ASCENDING,
    val previewingItem: DriveItemEntity? = null,
    val documentPreviewItem: DriveItemEntity? = null,
    val webIWorkItem: DriveItemEntity? = null,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    /** True until the first listing completes, so the screen shows a spinner not "empty". */
    val isInitialLoading: Boolean = true,
    /** True while the D3 incremental walk runs; drives a subtle strip under the header. */
    val isSyncing: Boolean = false,
    /** Result of the last incremental walk, for the "上次检查…" line. Null until one runs. */
    val lastSyncSummary: String? = null,
    /** Map of active and queued download tasks. */
    val downloadTasks: Map<String, DriveDownloadTaskState> = emptyMap(),
    /** Transient confirmation shown as a snackbar-like line after a finished download. */
    val downloadMessage: String? = null,
    /** Active and queued upload tasks. */
    val activeUploads: List<DriveUploadEntity> = emptyList(),
    /** Local instant search state across cached Drive items. */
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<DriveRepository.DriveSearchHit> = emptyList(),
    /** Selected item drivewsids in multi-select batch mode. */
    val selectedIds: Set<String> = emptySet()
) {
    val currentDrivewsid: String
        get() = trail.lastOrNull()?.drivewsid ?: DriveItemEntity.ROOT_DRIVEWSID

    val currentFolderPath: String
        get() {
            val crumbs = trail.drop(1)
            if (crumbs.isEmpty()) return "/"
            return "/" + crumbs.joinToString("/") { it.name }
        }

    val currentName: String
        get() = trail.lastOrNull()?.name ?: "Drive"

    val canGoUp: Boolean get() = trail.size > 1
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
}

/**
 * UI state for the native iCloud Drive Recently Deleted (`TRASH_ROOT`) overlay.
 */
data class DriveTrashUiState(
    val isOpen: Boolean = false,
    val trail: List<DriveCrumb> = emptyList(),
    val items: List<DriveTrashItem> = emptyList(),
    val isLoading: Boolean = false,
    val isOperating: Boolean = false,
    val errorMessage: String? = null,
    val noticeMessage: String? = null,
    val selectedIds: Set<String> = emptySet()
) {
    val currentDrivewsid: String
        get() = trail.lastOrNull()?.drivewsid ?: DriveItemEntity.TRASH_ROOT_DRIVEWSID

    val currentName: String
        get() = trail.lastOrNull()?.name ?: ""

    val isAtTrashRoot: Boolean get() = trail.size <= 1
    val canGoUp: Boolean get() = trail.size > 1
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
}

/**
 * Sorts drive items according to [field], [order], keeping containers (folders/app libraries) at the top.
 */
fun sortDriveItems(
    items: List<DriveItemEntity>,
    field: DriveSortField,
    order: DriveSortOrder,
    foldersFirst: Boolean = true
): List<DriveItemEntity> {
    val comparator = Comparator<DriveItemEntity> { a, b ->
        if (foldersFirst && a.isContainer != b.isContainer) {
            return@Comparator if (a.isContainer) -1 else 1
        }
        val result = when (field) {
            DriveSortField.NAME -> a.name.lowercase().compareTo(b.name.lowercase())
            DriveSortField.DATE_MODIFIED -> a.dateModified.orEmpty().compareTo(b.dateModified.orEmpty())
            DriveSortField.SIZE -> a.size.compareTo(b.size)
            DriveSortField.TYPE -> (a.extension ?: a.type).lowercase().compareTo((b.extension ?: b.type).lowercase())
        }
        if (order == DriveSortOrder.DESCENDING) -result else result
    }
    return items.sortedWith(comparator)
}

/**
 * Drives one directory-browsing screen with preview, display mode & custom sorting.
 */
class DriveViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    private val repository: DriveRepository =
        (application as IClouDroidApp).container.driveRepository

    private val appSettings: AppSettings =
        (application as IClouDroidApp).container.appSettings

    private val _uiState = MutableStateFlow(DriveUiState())
    val uiState: StateFlow<DriveUiState> = _uiState.asStateFlow()

    val driveGridColumns: StateFlow<Int> = appSettings.driveGridColumns

    fun setDriveGridColumns(columns: Int) {
        appSettings.setDriveGridColumns(columns)
    }

    private val _trashState = MutableStateFlow(DriveTrashUiState())
    val trashState: StateFlow<DriveTrashUiState> = _trashState.asStateFlow()

    private var trashLoadJob: Job? = null

    private var rawChildren: List<DriveItemEntity> = emptyList()
    private var observedDrivewsid: String = ""
    private var pendingDeletedIds: Set<String> = emptySet()
    private var pendingDeleteCommitJob: Job? = null

    /**
     * Observes sub-folders under [parentDrivewsid] for hierarchical folder picking.
     */
    fun observeFolderContainers(parentDrivewsid: String): Flow<List<DriveItemEntity>> {
        return repository.observeChildren(parentDrivewsid).map { items ->
            items.filter { it.isContainer }
        }
    }

    private var observeJob: Job? = null
    private var refreshJob: Job? = null
    private var syncJob: Job? = null
    private var searchJob: Job? = null
    private var hasLoadedSession: Boolean = false

    private val sessionManager = (application as IClouDroidApp).container.sessionManager

    init {
        viewModelScope.launch { repository.sweepOrphanedUploadCache() }

        viewModelScope.launch {
            var lastSeenWipe = repository.wipeGeneration.value
            repository.wipeGeneration.collect { gen ->
                if (gen != lastSeenWipe) {
                    lastSeenWipe = gen
                    resetForLogout()
                }
            }
        }

        // Collect download queue task states into UI state
        viewModelScope.launch {
            repository.downloadQueueTasks.collect { queueTasks ->
                _uiState.value = _uiState.value.copy(downloadTasks = queueTasks)
            }
        }

        // Collect active + recently-failed upload tasks into UI state
        viewModelScope.launch {
            var previousActiveCount = 0
            repository.uploadQueue.observeVisible().collect { uploads ->
                val activeCount = uploads.count {
                    it.status == app.acloudroid.qwq.feature.drive.data.db.DriveUploadStatus.PREPARING ||
                        it.status == app.acloudroid.qwq.feature.drive.data.db.DriveUploadStatus.QUEUED ||
                        it.status == app.acloudroid.qwq.feature.drive.data.db.DriveUploadStatus.UPLOADING
                }
                val previousCount = previousActiveCount
                previousActiveCount = activeCount
                _uiState.value = _uiState.value.copy(activeUploads = uploads)

                if (previousCount > 0 && activeCount < previousCount) {
                    Log.i(TAG, "Upload finished (active $previousCount -> $activeCount), refreshing")
                    refresh()
                }
            }
        }

        // Observe settings flows to auto-apply sorting and view mode
        viewModelScope.launch {
            combine(
                appSettings.driveDisplayMode,
                appSettings.driveSortField,
                appSettings.driveSortOrder
            ) { mode, field, order ->
                Triple(mode, field, order)
            }.collect {
                applySortingAndPublish()
            }
        }

        if (sessionManager.isLoggedIn()) {
            onSessionStarted()
        }
    }

    /**
     * Resets Drive folder navigation, cached children, and sync status on logout so a subsequent
     * login fetches the root directory from scratch.
     */
    fun resetForLogout() {
        observeJob?.cancel()
        observeJob = null
        refreshJob?.cancel()
        refreshJob = null
        syncJob?.cancel()
        syncJob = null
        trashLoadJob?.cancel()
        trashLoadJob = null
        searchJob?.cancel()
        searchJob = null
        _trashState.value = DriveTrashUiState()
        hasLoadedSession = false
        rawChildren = emptyList()
        observedDrivewsid = ""
        pendingDeletedIds = emptySet()
        pendingDeleteCommitJob = null
        scrollPositions.clear()
        savedStateHandle.remove<ArrayList<String>>(KEY_TRAIL_IDS)
        savedStateHandle.remove<ArrayList<String>>(KEY_TRAIL_NAMES)
        _uiState.value = DriveUiState(
            displayMode = appSettings.driveDisplayMode.value,
            sortField = appSettings.driveSortField.value,
            sortOrder = appSettings.driveSortOrder.value,
            isInitialLoading = true
        )
        Log.i(TAG, "DriveViewModel state reset after logout")
    }

    /**
     * Bootstraps the root folder listing and incremental sync when an authenticated session starts.
     */
    fun onSessionStarted() {
        if ((!sessionManager.isLoggedIn() && !sessionManager.isDemoMode) || hasLoadedSession) return
        hasLoadedSession = true
        viewModelScope.launch {
            repository.ensureRoot()
            val restoredTrail = restoreTrailFromSavedState()
            val root = repository.getItem(DriveItemEntity.ROOT_DRIVEWSID)
            val rootName = root?.name?.takeIf { it.isNotBlank() && it != "iCloud Drive" } ?: "Drive"
            val rootCrumb = DriveCrumb(
                drivewsid = DriveItemEntity.ROOT_DRIVEWSID,
                name = rootName
            )
            val currentTrail = if (!restoredTrail.isNullOrEmpty()) {
                restoredTrail.mapIndexed { index, crumb ->
                    if (index == 0 && crumb.drivewsid == DriveItemEntity.ROOT_DRIVEWSID) {
                        crumb.copy(name = rootName)
                    } else {
                        crumb
                    }
                }
            } else {
                listOf(rootCrumb)
            }
            _uiState.value = _uiState.value.copy(trail = currentTrail)
            currentTrail.lastOrNull()?.let { observeAndRefresh(it) }
            if (!sessionManager.isDemoMode) {
                // Let the foreground folder listing, APP_LIBRARY icons, and visible thumbnails settle
                // before launching the background incremental tree walk on the same Drive host.
                viewModelScope.launch {
                    kotlinx.coroutines.delay(2_500L)
                    syncIncrementalIfStale()
                }
            }
        }
    }

    private fun applySortingAndPublish() {
        val visibleRaw = if (pendingDeletedIds.isEmpty()) {
            rawChildren
        } else {
            rawChildren.filterNot { it.drivewsid in pendingDeletedIds }
        }
        val sorted = sortDriveItems(
            visibleRaw,
            appSettings.driveSortField.value,
            appSettings.driveSortOrder.value
        )
        _uiState.value = _uiState.value.copy(
            items = sorted,
            itemsDrivewsid = observedDrivewsid,
            displayMode = appSettings.driveDisplayMode.value,
            sortField = appSettings.driveSortField.value,
            sortOrder = appSettings.driveSortOrder.value
        )
    }

    fun setDisplayMode(mode: DriveDisplayMode) {
        appSettings.setDriveDisplayMode(mode)
    }

    fun setSortField(field: DriveSortField) {
        appSettings.setDriveSortField(field)
    }

    fun toggleSortOrder() {
        val nextOrder = if (appSettings.driveSortOrder.value == DriveSortOrder.ASCENDING) {
            DriveSortOrder.DESCENDING
        } else {
            DriveSortOrder.ASCENDING
        }
        appSettings.setDriveSortOrder(nextOrder)
    }

    private val scrollPositions = mutableMapOf<String, DriveScrollPosition>()

    fun saveScrollPosition(
        drivewsid: String,
        index: Int,
        offset: Int,
        headerCollapsed: Boolean = index > 0 || offset > 0
    ) {
        if (drivewsid.isBlank()) return
        val safeIndex = index.coerceAtLeast(0)
        val safeOffset = offset.coerceAtLeast(0)
        scrollPositions[drivewsid] = DriveScrollPosition(
            index = safeIndex,
            offset = safeOffset,
            headerCollapsed = headerCollapsed || safeIndex > 0 || safeOffset > 0
        )
    }

    fun getScrollPosition(drivewsid: String): DriveScrollPosition? {
        return scrollPositions[drivewsid]
    }

    private fun saveTrailToSavedState(trail: List<DriveCrumb>) {
        savedStateHandle[KEY_TRAIL_IDS] = ArrayList(trail.map { it.drivewsid })
        savedStateHandle[KEY_TRAIL_NAMES] = ArrayList(trail.map { it.name })
    }

    private fun restoreTrailFromSavedState(): List<DriveCrumb>? {
        val ids = savedStateHandle.get<ArrayList<String>>(KEY_TRAIL_IDS) ?: return null
        val names = savedStateHandle.get<ArrayList<String>>(KEY_TRAIL_NAMES) ?: return null
        if (ids.isEmpty() || ids.size != names.size) return null
        return ids.zip(names) { id, name -> DriveCrumb(id, name) }
    }

    /** Jumps to a crumb by index, truncating everything below it. */
    fun navigateTo(index: Int) {
        val trail = _uiState.value.trail
        if (index !in trail.indices) return
        val newTrail = trail.subList(0, index + 1)
        _uiState.value = _uiState.value.copy(trail = newTrail, selectedIds = emptySet())
        saveTrailToSavedState(newTrail)
        observeAndRefresh(trail[index])
    }

    /** Descends into a container. A `FILE` is not descendable and is ignored. */
    fun enter(item: DriveItemEntity) {
        if (!item.isContainer) return
        val currentTrail = _uiState.value.trail
        if (currentTrail.any { it.drivewsid == item.drivewsid }) return
        val newTrail = currentTrail + DriveCrumb(item.drivewsid, item.name)
        _uiState.value = _uiState.value.copy(trail = newTrail, selectedIds = emptySet())
        saveTrailToSavedState(newTrail)
        observeAndRefresh(DriveCrumb(item.drivewsid, item.name))
    }

    /** Pops the top crumb. Returns false if already at the root. */
    fun goUp(): Boolean {
        val currentTrail = _uiState.value.trail
        if (currentTrail.size <= 1) return false
        val newTrail = currentTrail.dropLast(1)
        _uiState.value = _uiState.value.copy(trail = newTrail, selectedIds = emptySet())
        saveTrailToSavedState(newTrail)
        observeAndRefresh(newTrail.last())
        return true
    }

    // ----------------------------------------------------------------------------------------
    // Search & Batch Multi-Select
    // ----------------------------------------------------------------------------------------

    fun openSearch() {
        _uiState.value = _uiState.value.copy(
            isSearchActive = true,
            selectedIds = emptySet()
        )
    }

    fun closeSearch() {
        searchJob?.cancel()
        searchJob = null
        _uiState.value = _uiState.value.copy(
            isSearchActive = false,
            searchQuery = "",
            searchResults = emptyList()
        )
    }

    fun updateSearchQuery(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
        searchJob?.cancel()
        if (query.isBlank()) {
            _uiState.value = _uiState.value.copy(searchResults = emptyList())
            return
        }
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(120)
            val hits = repository.searchLocalItems(query).let { raw ->
                if (pendingDeletedIds.isEmpty()) raw else raw.filterNot { it.item.drivewsid in pendingDeletedIds }
            }
            if (_uiState.value.searchQuery == query) {
                _uiState.value = _uiState.value.copy(searchResults = hits)
            }
        }
    }

    /** Closes search and jumps directly into a searched folder with its full ancestor trail. */
    fun enterSearchFolder(item: DriveItemEntity) {
        if (!item.isContainer) return
        viewModelScope.launch {
            val rootName = _uiState.value.trail.firstOrNull()?.name ?: "Drive"
            val pairs = repository.resolveTrailToFolder(item, rootName)
            val newTrail = pairs.map { (id, name) -> DriveCrumb(id, name) }
            searchJob?.cancel()
            _uiState.value = _uiState.value.copy(
                trail = newTrail,
                isSearchActive = false,
                searchQuery = "",
                searchResults = emptyList(),
                selectedIds = emptySet()
            )
            saveTrailToSavedState(newTrail)
            observeAndRefresh(newTrail.last())
        }
    }

    fun toggleSelection(drivewsid: String) {
        val current = _uiState.value
        val next = current.selectedIds.toMutableSet()
        if (!next.add(drivewsid)) {
            next.remove(drivewsid)
        }
        _uiState.value = current.copy(selectedIds = next)
    }

    fun selectAllVisible() {
        val current = _uiState.value
        val selectableIds = current.items
            .filter { it.type != DriveItemEntity.TYPE_APP_LIBRARY }
            .map { it.drivewsid }
            .toSet()
        _uiState.value = current.copy(selectedIds = selectableIds)
    }

    fun clearSelection() {
        if (_uiState.value.selectedIds.isNotEmpty()) {
            _uiState.value = _uiState.value.copy(selectedIds = emptySet())
        }
    }

    fun downloadItemsToDownloads(items: List<DriveItemEntity>) {
        val downloadable = items.filter { it.isDownloadable }
        if (downloadable.isEmpty()) return
        viewModelScope.launch {
            downloadable.forEach { repository.enqueueDownload(it.drivewsid) }
            _uiState.value = _uiState.value.copy(
                selectedIds = emptySet(),
                downloadMessage = getApplication<Application>().getString(
                    R.string.drive_batch_download_queued,
                    downloadable.size
                )
            )
        }
    }

    /** User triggered pull-to-refresh / swipe on current directory. */
    fun refresh() {
        val current = _uiState.value.trail.lastOrNull() ?: return
        observeAndRefresh(current)
    }

    /** Manually triggers an incremental D3 walk. */
    /**
     * Manually triggers an incremental D3 walk. Always runs, ignoring the freshness window —
     * pressing the button is an explicit "check now".
     */
    fun syncIncremental() = runSync(force = true)

    /**
     * The automatic pass fired when the screen first observes the current folder.
     *
     * Throttled on purpose. This used to call [syncIncremental] unconditionally, so *every* visit
     * to the Drive tab re-probed the entire cached tree — up to 200 containers, one request each,
     * behind an indeterminate progress strip. Tabbing away and back re-ran the whole thing.
     */
    private fun syncIncrementalIfStale() = runSync(force = false)

    private fun runSync(force: Boolean) {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true)
            try {
                val reportResult = if (force) {
                    repository.syncIncremental()
                } else {
                    repository.syncIncrementalIfStale()
                }

                // A throttled skip is not an error and must not clear the existing summary —
                // "已是最新（检查 37 个文件夹）" from the previous pass is still accurate.
                if (reportResult.exceptionOrNull() is DriveRepository.SyncThrottledException) {
                    Log.d(TAG, "sync skipped: a recent pass is still fresh")
                    return@launch
                }

                _uiState.value = _uiState.value.copy(
                    lastSyncSummary = reportResult.getOrNull()?.let { summarize(it) }
                )
            } catch (e: Exception) {
                Log.w(TAG, "syncIncremental failed", e)
            } finally {
                _uiState.value = _uiState.value.copy(isSyncing = false)
            }
        }
    }

    private fun summarize(report: DriveDeltaPlanner.SyncReport): String {
        val app = getApplication<Application>()
        val base = if (report.listed == 0) {
            app.getString(R.string.drive_walk_latest, report.containersConsidered)
        } else {
            app.getString(R.string.drive_walk_updated, report.listed, report.containersConsidered)
        }
        val abortMsg = report.abortReason ?: app.getString(R.string.drive_walk_unfinished)
        return if (report.walkCompleted) base else "$base · $abortMsg"
    }

    fun dismissError() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }

    fun dismissDownloadMessage() {
        _uiState.value = _uiState.value.copy(downloadMessage = null)
    }

    /** Enqueues files for upload into current folder. */
    fun uploadFiles(uris: List<android.net.Uri>, context: Context) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val folderId = _uiState.value.currentDrivewsid
            val folderPath = _uiState.value.currentFolderPath

            // Outcome counts, aggregated per selection.
            //
            // `GetMultipleContents()` lets one pick return dozens of files, so reporting per file
            // would queue up dozens of toasts. One summary at the end is the only readable option.
            var deduped = 0
            var revived = 0
            var renamed = 0
            var renamedSample: String? = null

            for (uri in uris) {
                repository.enqueueUpload(uri, folderId, folderPath) { outcome ->
                    when (outcome) {
                        is DriveRepository.EnqueueOutcome.Deduped -> deduped++
                        is DriveRepository.EnqueueOutcome.Revived -> revived++
                        is DriveRepository.EnqueueOutcome.Renamed -> {
                            renamed++
                            if (renamedSample == null) renamedSample = outcome.filename
                        }
                        is DriveRepository.EnqueueOutcome.Queued -> Unit
                    }
                }
            }

            val parts = buildList {
                val app = getApplication<Application>()
                if (deduped > 0) add(app.getString(R.string.drive_queue_deduped, deduped))
                if (revived > 0) add(app.getString(R.string.drive_queue_revived, revived))
                if (renamed > 0) add(app.getString(R.string.drive_queue_renamed, renamed, renamedSample ?: ""))
            }
            if (parts.isNotEmpty()) {
                android.widget.Toast.makeText(
                    context,
                    parts.joinToString("；"),
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }

            // NOTE: no second `DriveUploadWorker.enqueue(context)` here — `enqueueUpload` already
            // schedules one per file. Calling it again per selection only gave KEEP more chances
            // to be misjudged.

            // Fast recheck for the "KEEP dropped us because the slot was not released yet" case.
            // The slow one lives in DriveRepository.scheduleStuckRecheck() and covers the case this
            // delay is far too short to see: a work JobScheduler deferred by tens of minutes.
            kotlinx.coroutines.delay(ENQUEUE_RECOVERY_DELAY_MS)
            val stillQueued = repository.uploadQueue.hasPendingWork()
            if (stillQueued && (!DriveUploadWorker.isWorkActive(context) ||
                    DriveUploadWorker.isOutOfWindow(context))
            ) {
                android.util.Log.w(
                    TAG,
                    "No usable upload work after enqueue; forcing a drain pass"
                )
                DriveUploadWorker.forceEnqueue(context)
            }
        }
    }

    /** Cancels an active or queued upload task by ID. */
    fun cancelUpload(uploadId: Long) {
        viewModelScope.launch {
            repository.cancelUpload(uploadId)
        }
    }

    /** Retries a failed upload task by ID. */
    fun retryUpload(uploadId: Long) {
        viewModelScope.launch {
            repository.retryUpload(uploadId)
        }
    }

    /** Preview action triggered by direct click on a file. */
    fun previewItem(item: DriveItemEntity, context: Context) {
        if (!item.isDownloadable) return
        val ext = item.extension?.lowercase()?.trim() ?: ""

        when {
            isMediaDriveItem(ext) -> {
                _uiState.value = _uiState.value.copy(previewingItem = item)
            }
            ext == "pages" || ext == "numbers" || ext == "key" || ext == "keynote" ||
                item.name.contains("Pages", ignoreCase = true) ||
                item.name.contains("Numbers", ignoreCase = true) ||
                item.name.contains("Keynote", ignoreCase = true) -> {
                _uiState.value = _uiState.value.copy(webIWorkItem = item)
            }
            app.acloudroid.qwq.feature.drive.preview.isPreviewableDocument(ext, item.name) -> {
                _uiState.value = _uiState.value.copy(documentPreviewItem = item)
            }
            else -> {
                openItemExternally(item, context)
            }
        }
    }

    /** Opens a file in an installed external Android app (reusing an already-cached preview file if available). */
    fun openItemExternally(item: DriveItemEntity, context: Context, cachedFile: java.io.File? = null) {
        if (!item.isDownloadable) return
        if (cachedFile != null && cachedFile.exists() && cachedFile.length() > 0L) {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context,
                "${app.acloudroid.qwq.BuildConfig.APPLICATION_ID}.fileprovider",
                cachedFile,
                item.displayName
            )
            launchIntentView(context, uri, item.extension)
            return
        }
        viewModelScope.launch {
            val localFile = repository.checkDownloadedFile(item)
            if (localFile?.uri != null) {
                launchIntentView(context, localFile.uri, item.extension)
                return@launch
            }

            _uiState.value = _uiState.value.copy(downloadMessage = "正在准备 ${item.displayName} 预览...")
            val result = repository.fetchFileToPreviewCache(item)
            result.fold(
                onSuccess = { file ->
                    _uiState.value = _uiState.value.copy(downloadMessage = null)
                    val uri = androidx.core.content.FileProvider.getUriForFile(
                        context,
                        "${app.acloudroid.qwq.BuildConfig.APPLICATION_ID}.fileprovider",
                        file,
                        item.displayName
                    )
                    launchIntentView(context, uri, item.extension)
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(downloadMessage = "预览失败: ${err.message}")
                }
            )
        }
    }

    private fun launchIntentView(context: Context, uri: android.net.Uri, extension: String?) {
        val mime = DriveDownloader.mimeTypeFor(extension)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure {
                _uiState.value = _uiState.value.copy(downloadMessage = "无法找到能打开该文件的应用")
            }
    }

    fun openIWorkWebSuite(item: DriveItemEntity) {
        _uiState.value = _uiState.value.copy(webIWorkItem = item)
    }

    fun closePreview() {
        _uiState.value = _uiState.value.copy(
            previewingItem = null,
            documentPreviewItem = null,
            webIWorkItem = null
        )
    }

    /** Explicit download action triggered by the download button to the left of the ⁝ button. */
    fun downloadItemToDownloads(item: DriveItemEntity) {
        if (!item.isDownloadable) return
        viewModelScope.launch {
            repository.enqueueDownload(item.drivewsid)
        }
    }

    fun shareItem(item: DriveItemEntity, context: Context) {
        if (!item.isDownloadable) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(downloadMessage = "正在准备 ${item.displayName} 分享文件...")
            val result = repository.getShareableUri(item, context)
            result.fold(
                onSuccess = { uri ->
                    _uiState.value = _uiState.value.copy(downloadMessage = null)
                    val mime = DriveDownloader.mimeTypeFor(item.extension)
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_TITLE, item.displayName)
                        putExtra(Intent.EXTRA_SUBJECT, item.displayName)
                        clipData = android.content.ClipData.newRawUri(item.displayName, uri)
                        type = mime.ifBlank { "*/*" }
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(shareIntent, "分享 ${item.displayName}").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(chooser) }
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(downloadMessage = "分享准备失败: ${err.message}")
                }
            )
        }
    }

    /** Cancels an active or queued download task for [drivewsid]. */
    fun cancelDownload(drivewsid: String) {
        viewModelScope.launch {
            repository.cancelDownload(drivewsid)
        }
    }

    // ----------------------------------------------------------------------------------------
    // D6 — Directory Operations (Create, Rename, Move, Delete)
    // ----------------------------------------------------------------------------------------

    private val _allContainers = MutableStateFlow<List<DriveItemEntity>>(emptyList())
    val allContainers: StateFlow<List<DriveItemEntity>> = _allContainers.asStateFlow()

    fun loadContainersForMove() {
        viewModelScope.launch {
            _allContainers.value = repository.getAllContainers()
        }
    }

    /** Creates a new folder under current directory with [folderName]. */
    fun createFolder(folderName: String) {
        val trimmed = folderName.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val parentId = _uiState.value.currentDrivewsid
            repository.createFolder(parentId, trimmed).fold(
                onSuccess = { newFolder ->
                    Log.i(TAG, "Created folder ${newFolder.name}")
                    refresh()
                },
                onFailure = { e ->
                    Log.w(TAG, "createFolder failed", e)
                    _uiState.value = _uiState.value.copy(
                        errorMessage = "新建文件夹失败: ${e.message}"
                    )
                }
            )
        }
    }

    /** Renames [item] to [newName]. */
    fun renameItem(item: DriveItemEntity, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isBlank() || trimmed == item.name) return
        viewModelScope.launch {
            repository.renameItem(item.drivewsid, trimmed).fold(
                onSuccess = {
                    Log.i(TAG, "Renamed ${item.name} -> $trimmed")
                    refresh()
                },
                onFailure = { e ->
                    Log.w(TAG, "renameItem failed", e)
                    _uiState.value = _uiState.value.copy(
                        errorMessage = "重命名失败: ${e.message}"
                    )
                }
            )
        }
    }

    /** Moves [items] into [targetDrivewsId]. */
    fun moveItems(items: List<DriveItemEntity>, targetDrivewsId: String) {
        if (items.isEmpty() || targetDrivewsId.isBlank()) return
        viewModelScope.launch {
            repository.moveItems(items, targetDrivewsId).fold(
                onSuccess = {
                    Log.i(TAG, "Moved ${items.size} items to $targetDrivewsId")
                    _uiState.value = _uiState.value.copy(selectedIds = emptySet())
                    refresh()
                },
                onFailure = { e ->
                    Log.w(TAG, "moveItems failed", e)
                    _uiState.value = _uiState.value.copy(
                        errorMessage = "移动失败: ${e.message}"
                    )
                }
            )
        }
    }

    /** UI-first optimistic move to Trash with instant Undo banner and delayed cloud commit. */
    fun deleteItems(items: List<DriveItemEntity>) {
        if (items.isEmpty()) return
        val appCtx = getApplication<Application>() as IClouDroidApp
        val targetIds = items.map { it.drivewsid }.toSet()
        pendingDeletedIds = pendingDeletedIds + targetIds
        _uiState.value = _uiState.value.copy(
            selectedIds = _uiState.value.selectedIds - targetIds,
            searchResults = _uiState.value.searchResults.filterNot { it.item.drivewsid in targetIds }
        )
        applySortingAndPublish()

        appCtx.container.undoBannerController.show(
            message = appCtx.getString(app.acloudroid.qwq.R.string.undo_msg_drive_trashed, items.size),
            actionLabel = appCtx.getString(app.acloudroid.qwq.R.string.action_undo),
            onUndo = {
                pendingDeletedIds = pendingDeletedIds - targetIds
                applySortingAndPublish()
                if (_uiState.value.isSearchActive && _uiState.value.searchQuery.isNotBlank()) {
                    updateSearchQuery(_uiState.value.searchQuery)
                }
            },
            onCommit = {
                pendingDeleteCommitJob = viewModelScope.launch {
                    repository.deleteItems(items).fold(
                        onSuccess = {
                            Log.i(TAG, "Deleted/Trashed ${items.size} items")
                            pendingDeletedIds = pendingDeletedIds - targetIds
                            refresh()
                        },
                        onFailure = { e ->
                            Log.w(TAG, "deleteItems failed", e)
                            pendingDeletedIds = pendingDeletedIds - targetIds
                            applySortingAndPublish()
                            _uiState.value = _uiState.value.copy(
                                errorMessage = "删除失败: ${e.message}"
                            )
                        }
                    )
                }
            }
        )
    }

    // ----------------------------------------------------------------------------------------
    // Native Recently Deleted (`TRASH_ROOT`)
    // ----------------------------------------------------------------------------------------

    /** Opens the native Recently Deleted overlay at `TRASH_ROOT` and loads its items. */
    fun openTrash(rootTitle: String) {
        (getApplication<Application>() as IClouDroidApp).container.undoBannerController.flushPending()
        val rootCrumb = DriveCrumb(
            drivewsid = DriveItemEntity.TRASH_ROOT_DRIVEWSID,
            name = rootTitle
        )
        _trashState.value = DriveTrashUiState(
            isOpen = true,
            trail = listOf(rootCrumb),
            isLoading = true
        )
        loadTrashFolder(rootCrumb.drivewsid)
    }

    /** Closes the Recently Deleted overlay and cancels any in-flight trash listing. */
    fun closeTrash() {
        trashLoadJob?.cancel()
        trashLoadJob = null
        searchJob?.cancel()
        searchJob = null
        _trashState.value = DriveTrashUiState(isOpen = false)
    }

    /** Refreshes the currently visible Trash folder. */
    fun refreshTrash() {
        val st = _trashState.value
        if (!st.isOpen) return
        loadTrashFolder(st.currentDrivewsid)
    }

    /** Drills into a trashed folder to inspect its contents. */
    fun enterTrashFolder(item: DriveTrashItem) {
        if (!item.isContainer) return
        val current = _trashState.value
        if (current.trail.any { it.drivewsid == item.drivewsid }) return
        val nextTrail = current.trail + DriveCrumb(item.drivewsid, item.displayName)
        _trashState.value = current.copy(
            trail = nextTrail,
            items = emptyList(),
            isLoading = true,
            errorMessage = null,
            selectedIds = emptySet()
        )
        loadTrashFolder(item.drivewsid)
    }

    /** Pops one level inside Trash; returns false when already at `TRASH_ROOT`. */
    fun goUpTrash(): Boolean {
        val current = _trashState.value
        if (current.trail.size <= 1) return false
        val nextTrail = current.trail.dropLast(1)
        _trashState.value = current.copy(
            trail = nextTrail,
            items = emptyList(),
            isLoading = true,
            errorMessage = null,
            selectedIds = emptySet()
        )
        loadTrashFolder(nextTrail.last().drivewsid)
        return true
    }

    /** Navigates to a Trash breadcrumb index. */
    fun navigateToTrashCrumb(index: Int) {
        val current = _trashState.value
        if (index !in current.trail.indices || index == current.trail.lastIndex) return
        val nextTrail = current.trail.subList(0, index + 1)
        _trashState.value = current.copy(
            trail = nextTrail,
            items = emptyList(),
            isLoading = true,
            errorMessage = null,
            selectedIds = emptySet()
        )
        loadTrashFolder(nextTrail.last().drivewsid)
    }

    fun toggleTrashSelection(drivewsid: String) {
        val current = _trashState.value
        val next = current.selectedIds.toMutableSet()
        if (!next.add(drivewsid)) {
            next.remove(drivewsid)
        }
        _trashState.value = current.copy(selectedIds = next)
    }

    fun selectAllTrash() {
        val current = _trashState.value
        _trashState.value = current.copy(
            selectedIds = current.items.map { it.drivewsid }.toSet()
        )
    }

    fun clearTrashSelection() {
        _trashState.value = _trashState.value.copy(selectedIds = emptySet())
    }

    fun dismissTrashError() {
        _trashState.value = _trashState.value.copy(errorMessage = null)
    }

    fun dismissTrashNotice() {
        _trashState.value = _trashState.value.copy(noticeMessage = null)
    }

    /** Restores [items] from Trash back to their original Drive folder(s). */
    fun recoverTrashItems(items: List<DriveTrashItem>) {
        if (items.isEmpty() || _trashState.value.isOperating) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _trashState.value = _trashState.value.copy(
                isOperating = true,
                errorMessage = null,
                noticeMessage = null
            )
            repository.recoverFromTrash(items).fold(
                onSuccess = {
                    val recoveredIds = items.map { it.drivewsid }.toSet()
                    val notice = if (items.size == 1) {
                        ctx.getString(R.string.drive_trash_recovered_single, items.first().displayName)
                    } else {
                        ctx.getString(R.string.drive_trash_recovered_multi, items.size)
                    }
                    _trashState.value = _trashState.value.copy(
                        items = _trashState.value.items.filterNot { it.drivewsid in recoveredIds },
                        selectedIds = _trashState.value.selectedIds - recoveredIds,
                        isOperating = false,
                        noticeMessage = notice
                    )
                    // Refresh current Drive directory too in case an item returned to it
                    refresh()
                    // Re-sync Trash list in background so server state stays authoritative
                    loadTrashFolder(_trashState.value.currentDrivewsid, showSpinner = false)
                },
                onFailure = { e ->
                    Log.w(TAG, "recoverTrashItems failed", e)
                    _trashState.value = _trashState.value.copy(
                        isOperating = false,
                        errorMessage = ctx.getString(R.string.drive_trash_recover_failed, e.message ?: "")
                    )
                }
            )
        }
    }

    /** Permanently deletes [items] from Trash (cannot be undone). */
    fun permanentlyDeleteTrashItems(items: List<DriveTrashItem>) {
        if (items.isEmpty() || _trashState.value.isOperating) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _trashState.value = _trashState.value.copy(
                isOperating = true,
                errorMessage = null,
                noticeMessage = null
            )
            repository.permanentlyDeleteFromTrash(items).fold(
                onSuccess = {
                    val deletedIds = items.map { it.drivewsid }.toSet()
                    val notice = if (items.size == 1) {
                        ctx.getString(R.string.drive_trash_deleted_single, items.first().displayName)
                    } else {
                        ctx.getString(R.string.drive_trash_deleted_multi, items.size)
                    }
                    _trashState.value = _trashState.value.copy(
                        items = _trashState.value.items.filterNot { it.drivewsid in deletedIds },
                        selectedIds = _trashState.value.selectedIds - deletedIds,
                        isOperating = false,
                        noticeMessage = notice
                    )
                    loadTrashFolder(_trashState.value.currentDrivewsid, showSpinner = false)
                },
                onFailure = { e ->
                    Log.w(TAG, "permanentlyDeleteTrashItems failed", e)
                    _trashState.value = _trashState.value.copy(
                        isOperating = false,
                        errorMessage = ctx.getString(R.string.drive_trash_delete_failed, e.message ?: "")
                    )
                }
            )
        }
    }

    private fun loadTrashFolder(drivewsid: String, showSpinner: Boolean = true) {
        trashLoadJob?.cancel()
        trashLoadJob = viewModelScope.launch {
            if (showSpinner) {
                _trashState.value = _trashState.value.copy(isLoading = true, errorMessage = null)
            }
            pendingDeleteCommitJob?.join()
            repository.listTrashFolder(drivewsid).fold(
                onSuccess = { items ->
                    if (_trashState.value.isOpen && _trashState.value.currentDrivewsid == drivewsid) {
                        _trashState.value = _trashState.value.copy(
                            items = items,
                            isLoading = false,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { e ->
                    Log.w(TAG, "loadTrashFolder failed for $drivewsid", e)
                    if (_trashState.value.isOpen && _trashState.value.currentDrivewsid == drivewsid) {
                        _trashState.value = _trashState.value.copy(
                            isLoading = false,
                            errorMessage = e.message ?: getApplication<Application>().getString(R.string.drive_trash_load_failed)
                        )
                    }
                }
            )
        }
    }

    private fun observeAndRefresh(crumb: DriveCrumb) {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            repository.observeChildren(crumb.drivewsid)
                .distinctUntilChanged()
                .collect { children ->
                    observedDrivewsid = crumb.drivewsid
                    rawChildren = children
                    applySortingAndPublish()
                }
        }

        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isRefreshing = true, errorMessage = null)
            try {
                repository.refreshFolder(crumb.drivewsid).onFailure { e ->
                    Log.w(TAG, "refreshFolder failed for ${crumb.drivewsid}", e)
                    _uiState.value = _uiState.value.copy(
                        errorMessage = e.message ?: "目录读取失败"
                    )
                }
            } finally {
                _uiState.value = _uiState.value.copy(
                    isRefreshing = false,
                    isInitialLoading = false
                )
            }
        }
    }

    companion object {
        private const val TAG = "DriveViewModel"
        private const val KEY_TRAIL_IDS = "drive_trail_ids"
        private const val KEY_TRAIL_NAMES = "drive_trail_names"
        private const val ENQUEUE_RECOVERY_DELAY_MS = 800L
    }
}
