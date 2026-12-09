package app.acloudroid.qwq.feature.calendar.account

import android.accounts.Account
import android.app.Service
import android.content.AbstractThreadedSyncAdapter
import android.content.ContentProviderClient
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SyncResult
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome
import kotlinx.coroutines.runBlocking

/**
 * Android SyncAdapter Service bound by the system SyncManager for `com.android.calendar`.
 * Invoked when the user triggers "Sync now" in System Settings / Google Calendar or on
 * periodic system sync ticks.
 */
class ICloudCalendarSyncService : Service() {

    override fun onCreate() {
        super.onCreate()
        synchronized(syncAdapterLock) {
            if (syncAdapter == null) {
                syncAdapter = ICloudCalendarSyncAdapter(applicationContext, true)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = syncAdapter?.syncAdapterBinder

    companion object {
        private val syncAdapterLock = Any()
        private var syncAdapter: ICloudCalendarSyncAdapter? = null
    }
}

private class ICloudCalendarSyncAdapter(
    context: Context,
    autoInitialize: Boolean,
) : AbstractThreadedSyncAdapter(context, autoInitialize, false) {

    override fun onPerformSync(
        account: Account,
        extras: Bundle,
        authority: String,
        provider: ContentProviderClient,
        syncResult: SyncResult,
    ) {
        val app = context.applicationContext as? IClouDroidApp ?: return
        val repo = app.container.calendarSyncRepository
        val settings = app.container.appSettings

        if (!settings.calendarSyncEnabled.value) {
            Log.i(TAG, "onPerformSync skipped: calendarSyncEnabled=false")
            return
        }
        if (!app.container.sessionManager.isLoggedIn()) {
            Log.w(TAG, "onPerformSync skipped: not logged in")
            syncResult.stats.numAuthExceptions++
            return
        }

        val isManual = extras.getBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, false)
        Log.i(TAG, "onPerformSync start account=${account.name} manual=$isManual")

        val outcome = try {
            runBlocking {
                repo.syncNow(forceFull = isManual)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            Log.i(TAG, "onPerformSync interrupted by SyncManager")
            return
        }
        when (outcome) {
            is CalendarSyncOutcome.Success -> {
                syncResult.stats.numInserts += outcome.eventsInserted.toLong()
                syncResult.stats.numUpdates += outcome.eventsUpdated.toLong()
                syncResult.stats.numDeletes += outcome.eventsDeleted.toLong()
                syncResult.stats.numEntries += outcome.totalEvents.toLong()
                Log.i(
                    TAG,
                    "onPerformSync done cols=${outcome.collectionsCount} totalEvents=${outcome.totalEvents} " +
                        "pushed=${outcome.eventsPushed} ins=${outcome.eventsInserted} upd=${outcome.eventsUpdated} del=${outcome.eventsDeleted} skipped=${outcome.skippedUnchanged}"
                )
            }
            is CalendarSyncOutcome.AuthError -> {
                Log.w(TAG, "onPerformSync auth error: ${outcome.message}")
                syncResult.stats.numAuthExceptions++
            }
            is CalendarSyncOutcome.PermissionMissing -> {
                Log.w(TAG, "onPerformSync missing READ/WRITE_CALENDAR permission")
                syncResult.stats.numAuthExceptions++
            }
            is CalendarSyncOutcome.Error -> {
                Log.w(TAG, "onPerformSync IO/transient error: ${outcome.message}")
                syncResult.stats.numIoExceptions++
            }
        }
    }

    companion object {
        private const val TAG = "ICloudCalendarSync"
    }
}
