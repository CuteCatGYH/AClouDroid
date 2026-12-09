package app.acloudroid.qwq.feature.calendar.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome

/**
 * Periodic background worker for iCloud Calendar sync when "保持后台常驻" is disabled.
 */
class CalendarSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? IClouDroidApp ?: return Result.success()
        val settings = app.container.appSettings
        if (!settings.calendarSyncEnabled.value) {
            Log.d(TAG, "Calendar sync disabled; skipping worker")
            return Result.success()
        }
        if (!app.container.sessionManager.isLoggedIn()) {
            Log.d(TAG, "Skipping CalendarSyncWorker: user not logged in")
            return Result.success()
        }
        if (settings.keepBackgroundAlive.value) {
            Log.d(TAG, "KeepAliveBackupService is active; skipping redundant WorkManager calendar sync")
            return Result.success()
        }

        return when (val outcome = app.container.calendarSyncRepository.syncNow(forceFull = false)) {
            is CalendarSyncOutcome.Success -> Result.success()
            is CalendarSyncOutcome.AuthError,
            is CalendarSyncOutcome.PermissionMissing -> {
                Log.w(TAG, "CalendarSyncWorker terminal outcome: $outcome")
                Result.success()
            }
            is CalendarSyncOutcome.Error -> {
                Log.w(TAG, "CalendarSyncWorker failed: ${outcome.message}")
                if (runAttemptCount < 2) Result.retry() else Result.success()
            }
        }
    }

    companion object {
        private const val TAG = "CalendarSyncWorker"
    }
}
