package app.acloudroid.qwq.feature.calendar.work

import android.content.Context
import android.os.Build
import android.provider.CalendarContract
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager
import app.acloudroid.qwq.feature.photos.work.KeepAliveBackupService
import java.util.concurrent.TimeUnit

/**
 * Coordinates three complementary calendar sync triggers:
 * 1. Instant local-edit uplink: dedicated WorkManager `ContentUriTrigger` job
 *    (`CalendarContentTriggerWorker`) watching `CalendarContract.Events` and `Reminders`
 *    (fires in 1–4s even when the app process is killed).
 * 2. Periodic downlink/reconcile: delegates to [KeepAliveBackupService] when `keepBackgroundAlive`
 *    is ON, or schedules [CalendarSyncWorker] via WorkManager when OFF.
 * 3. System SyncAdapter cadence: configures `ContentResolver.addPeriodicSync` on the Android account.
 *
 * NOTE: `UNIQUE_CONTENT_TRIGGER_WORK` and `UNIQUE_PERIODIC_WORK` are strictly separated per
 * AGENTS §12 so `addContentUriTrigger` never blocks regular periodic or manual syncs.
 */
object CalendarSyncScheduler {

    private const val TAG = "CalendarSyncScheduler"
    private const val UNIQUE_PERIODIC_WORK = "icloud_calendar_periodic_sync"
    private const val UNIQUE_CONTENT_TRIGGER_WORK = "icloud_calendar_content_trigger_sync"

    fun apply(context: Context, settings: AppSettings) {
        val appContext = context.applicationContext
        val enabled = settings.calendarSyncEnabled.value
        val intervalMinutes = settings.calendarSyncIntervalMinutes.value
        val keepAlive = settings.keepBackgroundAlive.value
        val wm = WorkManager.getInstance(appContext)

        ICloudCalendarAccountManager.getActiveAccount(appContext)?.let { acct ->
            if (enabled) {
                ICloudCalendarAccountManager.configureSystemSync(acct, intervalMinutes)
            } else {
                app.acloudroid.qwq.feature.account.ICloudSystemAccountManager.configureAuthoritySync(
                    account = acct,
                    authority = CalendarContract.AUTHORITY,
                    enabled = false,
                    syncIntervalMinutes = 0L,
                )
            }
        }

        if (!enabled) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
            wm.cancelUniqueWork(UNIQUE_CONTENT_TRIGGER_WORK)
            Log.i(TAG, "Calendar sync disabled; cancelled periodic & content-trigger work")
            return
        }

        // Always arm kernel-level ContentUriTrigger so creating/editing/deleting an event in
        // Samsung/Xiaomi/Google Calendar pushes to iCloud immediately even if our app is killed.
        scheduleContentTrigger(appContext, replace = false)

        if (intervalMinutes <= 0L) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
            Log.i(TAG, "Calendar periodic sync disabled (interval=0); instant uplink trigger stays active")
            return
        }

        if (keepAlive) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
            KeepAliveBackupService.notifyConfigChanged(appContext)
            Log.i(TAG, "Calendar periodic sync delegated to KeepAliveBackupService (interval=${intervalMinutes}m)")
            return
        }

        val effectiveMinutes = intervalMinutes.coerceAtLeast(15L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<CalendarSyncWorker>(
            effectiveMinutes,
            TimeUnit.MINUTES,
        )
            .setConstraints(constraints)
            .build()

        wm.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
        Log.i(TAG, "Scheduled WorkManager Calendar periodic sync every ${effectiveMinutes}m")
    }

    /**
     * Enqueues a dedicated `ContentUriTrigger` watcher for `CalendarContract.Events` and
     * `CalendarContract.Reminders`. Use `replace = true` when re-arming after a trigger fires,
     * and `replace = false` (`KEEP`) on routine startup/settings refresh to avoid resetting an
     * already-armed trigger.
     */
    fun scheduleContentTrigger(context: Context, replace: Boolean) {
        val appContext = context.applicationContext
        val builder = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            builder
                .addContentUriTrigger(CalendarContract.Events.CONTENT_URI, true)
                .addContentUriTrigger(CalendarContract.Reminders.CONTENT_URI, true)
                .setTriggerContentUpdateDelay(1, TimeUnit.SECONDS)
                .setTriggerContentMaxDelay(4, TimeUnit.SECONDS)
        }
        val request = OneTimeWorkRequestBuilder<CalendarContentTriggerWorker>()
            .setConstraints(builder.build())
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            UNIQUE_CONTENT_TRIGGER_WORK,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
        Log.d(TAG, "Armed Calendar ContentUriTrigger (replace=$replace)")
    }

    fun cancel(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
        wm.cancelUniqueWork(UNIQUE_CONTENT_TRIGGER_WORK)
    }
}
