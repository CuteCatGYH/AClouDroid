package app.acloudroid.qwq.feature.reminders.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.acloudroid.qwq.IClouDroidApp

/**
 * WorkManager periodic worker for syncing iCloud Reminders and refreshing local system alarms
 * when persistent background Keep-Alive service is disabled.
 */
class RemindersSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? IClouDroidApp ?: return Result.success()
        if (!app.container.sessionManager.isLoggedIn()) {
            return Result.success()
        }
        // If Keep-Alive service is now active, it owns the sync ticker directly
        if (app.container.appSettings.keepBackgroundAlive.value) {
            Log.d(TAG, "KeepAliveBackupService is active; skipping redundant WorkManager sync")
            return Result.success()
        }

        Log.i(TAG, "Running scheduled Reminders incremental sync")
        val syncResult = app.container.remindersRepository.syncIncremental(forceFull = false)
        return if (syncResult.isSuccess) {
            Result.success()
        } else {
            val msg = syncResult.exceptionOrNull()?.message.orEmpty()
            Log.w(TAG, "Reminders periodic sync failed: $msg")
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val TAG = "RemindersSyncWorker"
    }
}
