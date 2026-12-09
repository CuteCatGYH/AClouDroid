package app.acloudroid.qwq.feature.account

import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.util.Log
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.session.SessionManager
import com.getup.icloudcore.Icloudcore
import org.json.JSONObject

/**
 * Unified Android system account manager for AClouDroid (Option B: single iCloud system account
 * hosting both [CalendarContract.AUTHORITY] and [ContactsContract.AUTHORITY] SyncAdapters, just
 * like Google accounts).
 *
 * Uses the existing `calendar_account_type` string resource as the shared account type identifier
 * so already-synced calendar accounts upgrade seamlessly without losing local data or requiring
 * account recreation.
 */
object ICloudSystemAccountManager {

    private const val TAG = "ICloudSystemAcct"

    fun accountType(context: Context): String =
        context.applicationContext.getString(R.string.calendar_account_type)

    fun openAppPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
     * Ensures the unified system account exists for [accountName]. If the user switched Apple IDs,
     * stale accounts under this app's accountType are removed first so providers cascade deletion.
     */
    fun ensureAccount(context: Context, accountName: String): Account? {
        val appContext = context.applicationContext
        val am = AccountManager.get(appContext)
        val type = accountType(appContext)
        val cleanName = accountName.trim().ifBlank { "iCloud" }

        val existing = getExistingAccounts(appContext)
        existing.filter { it.name != cleanName }.forEach { stale ->
            runCatching {
                ContentResolver.cancelSync(stale, CalendarContract.AUTHORITY)
                ContentResolver.cancelSync(stale, ContactsContract.AUTHORITY)
                val removed = am.removeAccountExplicitly(stale)
                Log.i(TAG, "Removed stale unified iCloud account ${stale.name} (removed=$removed)")
            }.onFailure {
                Log.w(TAG, "Failed to remove stale unified iCloud account: ${it.message}")
            }
        }

        val account = existing.firstOrNull { it.name == cleanName } ?: run {
            val acc = Account(cleanName, type)
            val added = runCatching { am.addAccountExplicitly(acc, null, null) }.getOrElse { e ->
                Log.e(TAG, "addAccountExplicitly failed", e)
                false
            }
            if (!added) {
                Log.w(TAG, "addAccountExplicitly returned false for $cleanName")
                getExistingAccounts(appContext).firstOrNull { it.name == cleanName }
            } else {
                Log.i(TAG, "Created unified system iCloud account: $cleanName (type=$type)")
                acc
            }
        }
        if (account != null) {
            ensureAccountVisibility(appContext, account)
        }
        return account
    }

    /**
     * Grants account visibility on Android 8+ (API 26+) so non-privileged third-party Contacts /
     * Calendar apps (such as Play Store Google Contacts `com.google.android.contacts` and Google
     * Calendar) can discover the iCloud system account via `AccountManager.getAccounts()`, list it
     * in account filters, and open contacts in `EditorActivity` instead of failing with
     * "contact or account was not found".
     */
    fun ensureAccountVisibility(context: Context, account: Account) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val am = AccountManager.get(context.applicationContext)
        runCatching {
            if (am.getAccountVisibility(account, AccountManager.PACKAGE_NAME_KEY_LEGACY_VISIBLE) != AccountManager.VISIBILITY_VISIBLE) {
                am.setAccountVisibility(
                    account,
                    AccountManager.PACKAGE_NAME_KEY_LEGACY_VISIBLE,
                    AccountManager.VISIBILITY_VISIBLE,
                )
                Log.i(TAG, "Set PACKAGE_NAME_KEY_LEGACY_VISIBLE=VISIBILITY_VISIBLE for ${account.name}")
            }
            if (am.getAccountVisibility(account, AccountManager.PACKAGE_NAME_KEY_LEGACY_NOT_VISIBLE) != AccountManager.VISIBILITY_VISIBLE) {
                am.setAccountVisibility(
                    account,
                    AccountManager.PACKAGE_NAME_KEY_LEGACY_NOT_VISIBLE,
                    AccountManager.VISIBILITY_VISIBLE,
                )
                Log.i(TAG, "Set PACKAGE_NAME_KEY_LEGACY_NOT_VISIBLE=VISIBILITY_VISIBLE for ${account.name}")
            }
        }.onFailure {
            Log.w(TAG, "ensureAccountVisibility failed: ${it.message}")
        }
    }

    /**
     * Configures one authority (`com.android.calendar` or `com.android.contacts`) on [account]
     * without disturbing the other authority.
     */
    fun configureAuthoritySync(
        account: Account,
        authority: String,
        enabled: Boolean,
        syncIntervalMinutes: Long,
    ) {
        runCatching {
            if (!enabled) {
                ContentResolver.cancelSync(account, authority)
                ContentResolver.removePeriodicSync(account, authority, Bundle.EMPTY)
                ContentResolver.setSyncAutomatically(account, authority, false)
                ContentResolver.setIsSyncable(account, authority, 0)
                return
            }
            ContentResolver.setIsSyncable(account, authority, 1)
            ContentResolver.setSyncAutomatically(account, authority, true)
            ContentResolver.removePeriodicSync(account, authority, Bundle.EMPTY)
            if (syncIntervalMinutes > 0L) {
                val pollSeconds = (syncIntervalMinutes.coerceAtLeast(15L)) * 60L
                ContentResolver.addPeriodicSync(account, authority, Bundle.EMPTY, pollSeconds)
            }
        }.onFailure {
            Log.w(TAG, "configureAuthoritySync($authority, enabled=$enabled) failed: ${it.message}")
        }
    }

    fun requestAuthoritySync(context: Context, authority: String) {
        val account = getActiveAccount(context) ?: return
        val extras = Bundle().apply {
            putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
            putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
        }
        runCatching {
            ContentResolver.requestSync(account, authority, extras)
        }.onFailure {
            Log.w(TAG, "requestAuthoritySync($authority) failed: ${it.message}")
        }
    }

    /**
     * Disables sync for a single [authority]. Only removes the underlying system account when
     * [anyOtherAuthorityEnabled] is false, preserving the sibling authority's synced data.
     */
    fun disableAuthorityAndCleanupAccount(
        context: Context,
        authority: String,
        anyOtherAuthorityEnabled: Boolean,
    ): Boolean {
        val accounts = getExistingAccounts(context)
        for (acc in accounts) {
            configureAuthoritySync(acc, authority, enabled = false, syncIntervalMinutes = 0L)
        }
        return if (!anyOtherAuthorityEnabled) {
            removeAllAccounts(context)
        } else {
            Log.i(TAG, "Disabled $authority on unified account (keeping account for sibling authority)")
            true
        }
    }

    /**
     * Removes all unified iCloud system accounts owned by this app (called on logout or when
     * both Calendar and Contacts sync are disabled). Android cascades deletion of all synced
     * calendars and contacts belonging to the removed account.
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
                ContentResolver.cancelSync(acc, ContactsContract.AUTHORITY)
                val removed = am.removeAccountExplicitly(acc)
                Log.i(TAG, "Removed unified system iCloud account ${acc.name} (removed=$removed)")
                if (!removed) allOk = false
            }.onFailure {
                Log.e(TAG, "Failed to remove unified iCloud account ${acc.name}", it)
                allOk = false
            }
        }
        return allOk
    }
}
