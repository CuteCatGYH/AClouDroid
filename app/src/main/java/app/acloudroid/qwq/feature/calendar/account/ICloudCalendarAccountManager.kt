package app.acloudroid.qwq.feature.calendar.account

import android.Manifest
import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.session.SessionManager
import com.getup.icloudcore.Icloudcore
import org.json.JSONObject

/**
 * Manages the Android system [Account] used to expose iCloud Calendars to the system Calendar
 * Provider (小米日历, 三星日历, Google Calendar, etc.).
 */
object ICloudCalendarAccountManager {

    private const val TAG = "ICloudCalendarAcct"

    fun accountType(context: Context): String =
        context.applicationContext.getString(R.string.calendar_account_type)

    fun hasCalendarPermissions(context: Context): Boolean {
        val read = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
        val write = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
        return read && write
    }

    /**
     * Opens the system App Info page so the user can grant Calendar permissions when runtime
     * prompts were previously denied or reset by OEM installers (e.g. MIUI/HyperOS).
     */
    fun openAppPermissionSettings(context: Context) {
        val intent = android.content.Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.fromParts("package", context.packageName, null),
        ).apply {
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "Failed to open app settings: ${it.message}") }
    }

    /**
     * Resolves a human-readable account name (Apple ID / primary email, falling back to DSID).
     */
    fun resolveAccountName(sessionManager: SessionManager): String {
        val infoStr = runCatching { Icloudcore.getAccountInfoJSON() }.getOrNull().orEmpty()
        if (infoStr.isNotBlank() && infoStr != "{}") {
            runCatching {
                val dsInfo = JSONObject(infoStr).optJSONObject("dsInfo")
                val appleId = dsInfo?.optString("appleId", "")?.trim().orEmpty()
                if (appleId.isNotBlank()) return appleId
                val primaryEmail = dsInfo?.optString("primaryEmail", "")?.trim().orEmpty()
                if (primaryEmail.isNotBlank()) return primaryEmail
                val dsid = dsInfo?.optString("dsid", "")?.trim().orEmpty()
                if (dsid.isNotBlank()) return "iCloud ($dsid)"
            }
        }
        val storedDsid = sessionManager.getDsid()?.trim().orEmpty()
        return if (storedDsid.isNotBlank()) "iCloud ($storedDsid)" else "iCloud"
    }

    fun getExistingAccounts(context: Context): List<Account> {
        val am = AccountManager.get(context.applicationContext)
        val type = accountType(context)
        return runCatching { am.getAccountsByType(type).toList() }.getOrDefault(emptyList())
    }

    fun getActiveAccount(context: Context): Account? = getExistingAccounts(context).firstOrNull()

    /**
     * Creates (or migrates if the Apple ID changed) the Android system account for iCloud Calendar
     * and configures its system SyncAdapter state.
     */
    fun ensureAccount(
        context: Context,
        accountName: String,
        syncIntervalMinutes: Long,
    ): Account? {
        val appContext = context.applicationContext
        val am = AccountManager.get(appContext)
        val type = accountType(appContext)
        val cleanName = accountName.trim().ifBlank { "iCloud" }

        val existing = getExistingAccounts(appContext)
        // If switching Apple IDs, remove any stale accounts first so CalendarProvider cascades deletion.
        existing.filter { it.name != cleanName }.forEach { stale ->
            runCatching {
                val removed = am.removeAccountExplicitly(stale)
                Log.i(TAG, "Removed stale calendar account ${stale.name} (removed=$removed)")
            }.onFailure {
                Log.w(TAG, "Failed to remove stale calendar account: ${it.message}")
            }
        }

        val target = existing.firstOrNull { it.name == cleanName } ?: run {
            val acc = Account(cleanName, type)
            val added = runCatching { am.addAccountExplicitly(acc, null, null) }.getOrElse { e ->
                Log.e(TAG, "addAccountExplicitly failed", e)
                false
            }
            if (!added) {
                Log.w(TAG, "addAccountExplicitly returned false for $cleanName")
                return getExistingAccounts(appContext).firstOrNull { it.name == cleanName }
            }
            Log.i(TAG, "Created system calendar account: $cleanName (type=$type)")
            acc
        }

        configureSystemSync(target, syncIntervalMinutes)
        return target
    }

    fun configureSystemSync(account: Account, syncIntervalMinutes: Long) {
        runCatching {
            ContentResolver.setIsSyncable(account, CalendarContract.AUTHORITY, 1)
            ContentResolver.setSyncAutomatically(account, CalendarContract.AUTHORITY, true)
            ContentResolver.removePeriodicSync(account, CalendarContract.AUTHORITY, Bundle.EMPTY)
            if (syncIntervalMinutes > 0L) {
                // Android system periodic sync minimum is 1 hour on modern builds, but we pass the
                // requested interval in seconds and also back it with WorkManager / KeepAlive.
                val pollSeconds = (syncIntervalMinutes.coerceAtLeast(15L)) * 60L
                ContentResolver.addPeriodicSync(account, CalendarContract.AUTHORITY, Bundle.EMPTY, pollSeconds)
            }
        }.onFailure {
            Log.w(TAG, "configureSystemSync failed: ${it.message}")
        }
    }

    /**
     * Triggers an immediate manual sync via the system SyncManager (used by "Sync now" in
     * system Settings or when wanting the system sync badge to update).
     */
    fun requestSystemSync(context: Context) {
        val account = getActiveAccount(context) ?: return
        val extras = Bundle().apply {
            putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
            putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
        }
        runCatching {
            ContentResolver.requestSync(account, CalendarContract.AUTHORITY, extras)
        }.onFailure {
            Log.w(TAG, "requestSystemSync failed: ${it.message}")
        }
    }

    /**
     * Removes all Android system calendar accounts owned by this app.
     * Android's CalendarProvider automatically cascades deletion of all calendars and events
     * belonging to the removed account.
     */
    fun removeAllAccounts(context: Context): Boolean {
        val appContext = context.applicationContext
        val am = AccountManager.get(appContext)
        val accounts = getExistingAccounts(appContext)
        if (accounts.isEmpty()) return true
        var allOk = true
        for (acc in accounts) {
            runCatching {
                ContentResolver.cancelSync(acc, CalendarContract.AUTHORITY)
                val removed = am.removeAccountExplicitly(acc)
                Log.i(TAG, "Removed system calendar account ${acc.name} (removed=$removed)")
                if (!removed) allOk = false
            }.onFailure {
                Log.e(TAG, "Failed to remove calendar account ${acc.name}", it)
                allOk = false
            }
        }
        return allOk
    }
}
