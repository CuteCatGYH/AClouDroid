package app.acloudroid.qwq.feature.contacts.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome

/**
 * Periodic WorkManager worker for iCloud Contacts sync when KeepAliveBackupService is OFF.
 */
class ContactsSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? IClouDroidApp ?: return Result.success()
        val settings = app.container.appSettings
        if (!settings.contactsSyncEnabled.value) return Result.success()
        if (!app.container.sessionManager.isLoggedIn()) return Result.success()

        Log.i(TAG, "Running scheduled ContactsSyncWorker")
        return when (val outcome = app.container.contactsSyncRepository.syncNow(forceFull = false)) {
            is ContactsSyncOutcome.Success -> Result.success()
            is ContactsSyncOutcome.NetworkError -> Result.retry()
            is ContactsSyncOutcome.AuthExpired,
            is ContactsSyncOutcome.PermissionMissing,
            is ContactsSyncOutcome.Disabled -> Result.success()
        }
    }

    companion object {
        private const val TAG = "ContactsSyncWorker"
    }
}
