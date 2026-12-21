package app.acloudroid.qwq.feature.local.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.local.data.LocalAlbum
import app.acloudroid.qwq.feature.photos.work.PhotoBackupWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal fun filterLocalAlbums(
    albums: List<LocalAlbum>,
    query: String,
    onlyEnabled: Boolean
): List<LocalAlbum> {
    val trimmed = query.trim()
    return albums.filter { album ->
        val matchesToggle = !onlyEnabled || album.isBackupEnabled
        val matchesQuery = trimmed.isEmpty() ||
            album.name.contains(trimmed, ignoreCase = true) ||
            album.bucketId.contains(trimmed, ignoreCase = true)
        matchesToggle && matchesQuery
    }
}

class LocalAlbumsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as IClouDroidApp
    private val repository = app.container.localAlbumRepository
    private val settings = app.container.appSettings
    private val db = app.container.photoDatabase
    val uploadProgress = app.container.photoRepository.uploadProgress

    private val _albums = MutableStateFlow<List<LocalAlbum>>(emptyList())
    val albums: StateFlow<List<LocalAlbum>> = _albums.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _onlyEnabledFilter = MutableStateFlow(false)
    val onlyEnabledFilter: StateFlow<Boolean> = _onlyEnabledFilter.asStateFlow()

    val filteredAlbums: StateFlow<List<LocalAlbum>> = combine(
        _albums,
        _searchQuery,
        _onlyEnabledFilter
    ) { list, query, onlyEnabled ->
        filterLocalAlbums(list, query, onlyEnabled)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setOnlyEnabledFilter(onlyEnabled: Boolean) {
        _onlyEnabledFilter.value = onlyEnabled
    }

    /** Active per-bucket scan jobs so rapid on/off toggles cancel stale scans instead of duplicating them. */
    private val bucketScanJobs = mutableMapOf<String, Job>()

    val queueTasks: StateFlow<List<app.acloudroid.qwq.feature.photos.data.db.UploadQueueEntity>> =
        db.uploadQueueDao().observeAllTasks()
            .stateIn(
                scope = viewModelScope,
                started = kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    fun loadAlbums() {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val queried = repository.queryLocalAlbums(settings.enabledBackupBucketIds.value)
                // Re-apply the latest persisted toggle state in case the user flipped a switch
                // while MediaStore was being queried.
                val latestEnabled = settings.enabledBackupBucketIds.value
                _albums.value = queried.map { album ->
                    album.copy(isBackupEnabled = album.bucketId in latestEnabled)
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun toggleAlbumBackup(bucketId: String, enabled: Boolean) {
        // Flip persisted setting and UI state immediately on the calling frame so large folders
        // never leave the switch visibly stuck OFF while MediaStore scanning runs.
        settings.toggleBackupBucketId(bucketId, enabled)
        _albums.value = _albums.value.map { album ->
            if (album.bucketId == bucketId) album.copy(isBackupEnabled = enabled) else album
        }

        bucketScanJobs.remove(bucketId)?.cancel()
        if (!enabled) return

        val job = viewModelScope.launch {
            val newlyEnqueued = repository.scanAndEnqueueBucket(
                bucketId,
                db.uploadQueueDao(),
                db.uploadedFingerprintDao()
            )
            if (newlyEnqueued > 0 && bucketId in settings.enabledBackupBucketIds.value) {
                PhotoBackupWorker.scheduleBackup(getApplication())
            }
        }
        bucketScanJobs[bucketId] = job
        job.invokeOnCompletion {
            if (bucketScanJobs[bucketId] === job) {
                bucketScanJobs.remove(bucketId)
            }
        }
    }

    fun retryFailedTasks() {
        viewModelScope.launch {
            db.uploadQueueDao().retryFailedTasks()
            PhotoBackupWorker.scheduleBackup(getApplication())
        }
    }

    fun clearCompletedTasks() {
        viewModelScope.launch {
            db.uploadQueueDao().clearCompleted()
        }
    }

    val forceUploadUntilTimestamp: StateFlow<Long> = settings.forceUploadUntilTimestamp

    fun triggerForceUploadForOneHour() {
        viewModelScope.launch {
            settings.enableForceUploadForOneHour()
            db.uploadQueueDao().clearRetryBackoff(System.currentTimeMillis())
            PhotoBackupWorker.scheduleBackup(getApplication())
        }
    }

    fun removeTask(taskId: Long) {
        val snapshot = queueTasks.value.firstOrNull { it.id == taskId }
        viewModelScope.launch {
            db.uploadQueueDao().deleteById(taskId)
            if (snapshot != null) {
                app.container.undoBannerController.show(
                    message = app.getString(R.string.undo_msg_backup_task_removed),
                    actionLabel = app.getString(R.string.action_undo),
                    onUndo = {
                        viewModelScope.launch {
                            db.uploadQueueDao().insert(snapshot)
                        }
                    }
                )
            }
        }
    }

    fun clearAllTasks() {
        val snapshot = queueTasks.value
        viewModelScope.launch {
            db.uploadQueueDao().clearAll()
            if (snapshot.isNotEmpty()) {
                app.container.undoBannerController.show(
                    message = app.getString(R.string.undo_msg_backup_tasks_cleared, snapshot.size),
                    actionLabel = app.getString(R.string.action_undo),
                    onUndo = {
                        viewModelScope.launch {
                            db.uploadQueueDao().insertAll(snapshot)
                        }
                    }
                )
            }
        }
    }
}
