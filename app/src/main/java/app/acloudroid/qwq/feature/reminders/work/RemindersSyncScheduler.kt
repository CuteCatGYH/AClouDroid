package app.acloudroid.qwq.feature.reminders.work

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.feature.photos.work.KeepAliveBackupService
import java.util.concurrent.TimeUnit

/**
 * Coordinates dual-mode background Reminders sync:
 * - When "保持后台常驻" (`keepBackgroundAlive`) is ON, reuses [KeepAliveBackupService] for
 *   lightweight in-process periodic sync and cancels the redundant WorkManager job.
 * - When `keepBackgroundAlive` is OFF, schedules a [WorkManager] periodic job (`RemindersSyncWorker`)
 *   at the user-selected interval (minimum 15 minutes per WorkManager constraints; 0 = off).
 */
object RemindersSyncScheduler {

    private const val TAG = "RemindersSyncScheduler"
    private const val UNIQUE_WORK_NAME = "icloud_reminders_periodic_sync"

    fun apply(context: Context, settings: AppSettings) {
        val appContext = context.applicationContext
        val intervalMinutes = settings.remindersSyncIntervalMinutes.value
        val keepAlive = settings.keepBackgroundAlive.value
        val wm = WorkManager.getInstance(appContext)

        if (intervalMinutes <= 0L) {
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            Log.i(TAG, "Reminders background sync disabled (interval=0)")
            return
        }

        if (keepAlive) {
            // Reuse existing KeepAliveBackupService; cancel redundant WorkManager periodic job
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            KeepAliveBackupService.notifyConfigChanged(appContext)
            Log.i(TAG, "Reminders background sync delegated to KeepAliveBackupService (interval=${intervalMinutes}m)")
            return
        }

        val effectiveMinutes = intervalMinutes.coerceAtLeast(15L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<RemindersSyncWorker>(
            effectiveMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        wm.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
        Log.i(TAG, "Scheduled WorkManager Reminders sync every ${effectiveMinutes}m")
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}
