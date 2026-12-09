package app.acloudroid.qwq.feature.contacts.work

import android.content.Context
import android.os.Build
import android.provider.ContactsContract
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.feature.account.ICloudSystemAccountManager
import app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager
import app.acloudroid.qwq.feature.photos.work.KeepAliveBackupService
import java.util.concurrent.TimeUnit

/**
 * Coordinates three complementary contacts sync triggers:
 * 1. Instant local-edit uplink: dedicated WorkManager `ContentUriTrigger` job
 *    (`ContactsContentTriggerWorker`) watching `ContactsContract.RawContacts` and `Groups`
 *    (fires in 1–4s even when the app process is killed).
 * 2. Periodic downlink/reconcile: delegates to [KeepAliveBackupService] when `keepBackgroundAlive`
 *    is ON, or schedules [ContactsSyncWorker] via WorkManager when OFF.
 * 3. System SyncAdapter cadence: configures `ContentResolver.addPeriodicSync` on the unified account.
 *
 * NOTE: `UNIQUE_CONTENT_TRIGGER_WORK` and `UNIQUE_PERIODIC_WORK` are strictly separated per
 * AGENTS §12 so `addContentUriTrigger` never blocks regular periodic or manual syncs.
 */
object ContactsSyncScheduler {

    private const val TAG = "ContactsSyncScheduler"
    private const val UNIQUE_PERIODIC_WORK = "icloud_contacts_periodic_sync"
    private const val UNIQUE_CONTENT_TRIGGER_WORK = "icloud_contacts_content_trigger_sync"

    fun apply(context: Context, settings: AppSettings) {
        val appContext = context.applicationContext
        val enabled = settings.contactsSyncEnabled.value
        val intervalMinutes = settings.contactsSyncIntervalMinutes.value
        val keepAlive = settings.keepBackgroundAlive.value
        val wm = WorkManager.getInstance(appContext)

        ICloudContactsAccountManager.getActiveAccount(appContext)?.let { acct ->
            if (enabled) {
                ICloudContactsAccountManager.configureSystemSync(acct, intervalMinutes)
            } else {
                ICloudSystemAccountManager.configureAuthoritySync(
                    account = acct,
                    authority = ContactsContract.AUTHORITY,
                    enabled = false,
                    syncIntervalMinutes = 0L,
                )
            }
        }

        if (!enabled) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
            wm.cancelUniqueWork(UNIQUE_CONTENT_TRIGGER_WORK)
            Log.i(TAG, "Contacts sync disabled; cancelled periodic & content-trigger work")
            return
        }

        scheduleContentTrigger(appContext, replace = false)

        if (intervalMinutes <= 0L) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
            Log.i(TAG, "Contacts periodic sync disabled (interval=0); instant uplink trigger stays active")
            return
        }

        if (keepAlive) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
            KeepAliveBackupService.notifyConfigChanged(appContext)
            Log.i(TAG, "Contacts periodic sync delegated to KeepAliveBackupService (interval=${intervalMinutes}m)")
            return
        }

        val effectiveMinutes = intervalMinutes.coerceAtLeast(15L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<ContactsSyncWorker>(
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
        Log.i(TAG, "Scheduled WorkManager Contacts periodic sync every ${effectiveMinutes}m")
    }

    fun scheduleContentTrigger(context: Context, replace: Boolean) {
        val appContext = context.applicationContext
        val builder = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            builder
                .addContentUriTrigger(ContactsContract.RawContacts.CONTENT_URI, true)
                .addContentUriTrigger(ContactsContract.Groups.CONTENT_URI, true)
                .setTriggerContentUpdateDelay(1, TimeUnit.SECONDS)
                .setTriggerContentMaxDelay(4, TimeUnit.SECONDS)
        }
        val request = OneTimeWorkRequestBuilder<ContactsContentTriggerWorker>()
            .setConstraints(builder.build())
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            UNIQUE_CONTENT_TRIGGER_WORK,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
        Log.d(TAG, "Armed Contacts ContentUriTrigger (replace=$replace)")
    }

    fun cancel(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
        wm.cancelUniqueWork(UNIQUE_CONTENT_TRIGGER_WORK)
    }
}
