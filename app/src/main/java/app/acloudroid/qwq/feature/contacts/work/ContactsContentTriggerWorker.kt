package app.acloudroid.qwq.feature.contacts.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome

/**
 * Kernel-level JobScheduler `ContentUriTrigger` worker that wakes up within 1–4 seconds after
 * any ContactsProvider edit/create/delete (even when AClouDroid has been swiped away from recents),
 * pushes dirty local mutations to iCloud, and immediately re-arms itself.
 */
class ContactsContentTriggerWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? IClouDroidApp ?: return Result.success()
        val settings = app.container.appSettings
        if (!settings.contactsSyncEnabled.value) return Result.success()

        try {
            if (app.container.sessionManager.isLoggedIn()) {
                val repo = app.container.contactsSyncRepository
                if (repo.hasPendingLocalMutations()) {
                    Log.i(TAG, "ContentUriTrigger detected local contacts change; pushing uplink now")
                    val outcome = repo.syncDirtyOnly()
                    Log.i(TAG, "ContentUriTrigger contacts uplink finished: $outcome")
                    if (outcome is ContactsSyncOutcome.NetworkError) {
                        return Result.retry()
                    }
                }
            }
        } finally {
            if (settings.contactsSyncEnabled.value) {
                ContactsSyncScheduler.scheduleContentTrigger(applicationContext, replace = true)
            }
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "ContactsTriggerWorker"
    }
}
