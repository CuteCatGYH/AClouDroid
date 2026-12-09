package app.acloudroid.qwq.feature.calendar.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager
import app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome

/**
 * Kernel-level ContentUriTrigger worker (`CalendarContract.Events` + `Reminders`).
 *
 * Fires within ~1–4 seconds whenever ANY calendar app (Samsung Calendar, Xiaomi Calendar,
 * Google Calendar, etc.) creates, edits, or deletes an event — even when AClouDroid has been
 * swiped away or killed by the system.
 *
 * Strictly re-arms itself in `finally` because `OneTimeWorkRequest` content triggers are
 * single-shot once consumed. Never shares a unique work name with periodic sync (AGENTS §12).
 */
class CalendarContentTriggerWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? IClouDroidApp ?: return Result.success()
        val settings = app.container.appSettings
        val loggedIn = app.container.sessionManager.isLoggedIn()
        val enabled = settings.calendarSyncEnabled.value

        if (!enabled || !loggedIn) {
            Log.d(TAG, "Trigger skipped (enabled=$enabled, loggedIn=$loggedIn)")
            return Result.success()
        }

        val repo = app.container.calendarSyncRepository
        return try {
            if (!ICloudCalendarAccountManager.hasCalendarPermissions(applicationContext)) {
                Log.w(TAG, "Trigger skipped: missing READ/WRITE_CALENDAR permission")
                Result.success()
            } else if (!repo.hasPendingLocalMutations()) {
                // Triggered by our own downlink write or another account's calendar change — zero network cost.
                Log.d(TAG, "ContentUriTrigger fired with 0 pending local iCloud mutations; re-arming")
                Result.success()
            } else {
                Log.i(TAG, "ContentUriTrigger detected local iCloud calendar mutation; syncing immediately")
                when (val outcome = repo.syncNow(forceFull = false)) {
                    is CalendarSyncOutcome.Success -> {
                        Log.i(
                            TAG,
                            "Instant uplink complete: pushed=${outcome.eventsPushed} events=${outcome.totalEvents}"
                        )
                        Result.success()
                    }
                    is CalendarSyncOutcome.AuthError,
                    is CalendarSyncOutcome.PermissionMissing -> {
                        Log.w(TAG, "Instant uplink terminal outcome: $outcome")
                        Result.success()
                    }
                    is CalendarSyncOutcome.Error -> {
                        Log.w(TAG, "Instant uplink transient error: ${outcome.message}")
                        Result.success()
                    }
                }
            }
        } finally {
            // Re-arm for the next local edit/create/delete if calendar sync is still enabled.
            if (settings.calendarSyncEnabled.value && app.container.sessionManager.isLoggedIn()) {
                CalendarSyncScheduler.scheduleContentTrigger(applicationContext, replace = true)
            }
        }
    }

    companion object {
        private const val TAG = "CalContentTriggerWkr"
    }
}
