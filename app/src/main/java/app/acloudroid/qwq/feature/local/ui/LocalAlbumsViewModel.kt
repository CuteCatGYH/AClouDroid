package app.acloudroid.qwq.feature.local.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.local.data.LocalAlbum
import app.acloudroid.qwq.feature.photos.work.PhotoBackupWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LocalAlbumsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as IClouDroidApp
    private val repository = app.container.localAlbumRepository
    private val settings = app.container.appSettings
    private val db = app.container.photoDatabase
    val uploadProgress = app.container.photoRepository.uploadProgress

    private val _albums = MutableStateFlow<List<LocalAlbum>>(emptyList())
    val albums: StateFlow<List<LocalAlbum>> = _albums.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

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
        viewModelScope.launch {
            db.uploadQueueDao().deleteById(taskId)
        }
    }

    fun clearAllTasks() {
        viewModelScope.launch {
            db.uploadQueueDao().clearAll()
        }
    }
}
