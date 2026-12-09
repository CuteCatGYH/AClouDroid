package app.acloudroid.qwq.feature.contacts.account

import android.accounts.Account
import android.app.Service
import android.content.AbstractThreadedSyncAdapter
import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.content.SyncResult
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome
import kotlinx.coroutines.runBlocking

/**
 * System Contacts SyncAdapter service (`com.android.contacts`). Runs in the main process so it
 * shares the Go core Session and EncryptedSharedPreferences without multi-process races.
 */
class ICloudContactsSyncService : Service() {

    override fun onCreate() {
        super.onCreate()
        synchronized(adapterLock) {
            if (syncAdapter == null) {
                syncAdapter = ICloudContactsSyncAdapter(applicationContext, autoInitialize = true)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = syncAdapter?.syncAdapterBinder

    companion object {
        private val adapterLock = Any()
        @Volatile
        private var syncAdapter: ICloudContactsSyncAdapter? = null
    }
}

private class ICloudContactsSyncAdapter(
    context: Context,
    autoInitialize: Boolean,
) : AbstractThreadedSyncAdapter(context, autoInitialize) {

    override fun onPerformSync(
        account: Account,
        extras: Bundle,
        authority: String,
        provider: ContentProviderClient,
        syncResult: SyncResult,
    ) {
        val app = context.applicationContext as? IClouDroidApp ?: return
        val container = app.container
        if (!container.appSettings.contactsSyncEnabled.value) {
            Log.d(TAG, "System contacts sync skipped: feature disabled in settings")
            return
        }
        if (!container.sessionManager.isLoggedIn()) {
            Log.d(TAG, "System contacts sync skipped: not logged in")
            syncResult.stats.numAuthExceptions++
            return
        }

        val isManual = extras.getBoolean(android.content.ContentResolver.SYNC_EXTRAS_MANUAL, false)
        val isUploadOnly = extras.getBoolean(android.content.ContentResolver.SYNC_EXTRAS_UPLOAD, false)
        Log.i(TAG, "onPerformSync triggered for ${account.name} (manual=$isManual, uploadOnly=$isUploadOnly)")

        try {
            runBlocking {
                val outcome = if (isUploadOnly) {
                    container.contactsSyncRepository.syncDirtyOnly()
                } else {
                    container.contactsSyncRepository.syncNow(forceFull = isManual)
                }
                when (outcome) {
                    is ContactsSyncOutcome.Success -> {
                        syncResult.stats.numEntries = outcome.contactsCount.toLong()
                        syncResult.stats.numUpdates = outcome.uplinkedCount.toLong()
                    }
                    is ContactsSyncOutcome.AuthExpired -> syncResult.stats.numAuthExceptions++
                    is ContactsSyncOutcome.NetworkError -> syncResult.stats.numIoExceptions++
                    is ContactsSyncOutcome.PermissionMissing -> syncResult.stats.numAuthExceptions++
                    is ContactsSyncOutcome.Disabled -> Unit
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            Log.i(TAG, "System contacts sync interrupted by SyncManager")
        }
    }

    companion object {
        private const val TAG = "ICloudContactsSync"
    }
}
