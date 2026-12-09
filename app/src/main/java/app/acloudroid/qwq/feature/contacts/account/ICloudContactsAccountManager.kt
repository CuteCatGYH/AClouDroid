package app.acloudroid.qwq.feature.contacts.account

import android.Manifest
import android.accounts.Account
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.feature.account.ICloudSystemAccountManager

/**
 * Contacts-scoped facade over [ICloudSystemAccountManager] for the unified AClouDroid iCloud
 * system account (`com.android.contacts` authority).
 */
object ICloudContactsAccountManager {

    fun accountType(context: Context): String = ICloudSystemAccountManager.accountType(context)

    fun hasContactsPermissions(context: Context): Boolean {
        val read = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        val write = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        return read && write
    }

    fun openAppPermissionSettings(context: Context) =
        ICloudSystemAccountManager.openAppPermissionSettings(context)

    fun resolveAccountName(sessionManager: SessionManager): String =
        ICloudSystemAccountManager.resolveAccountName(sessionManager)

    fun getActiveAccount(context: Context): Account? =
        ICloudSystemAccountManager.getActiveAccount(context)

    fun ensureAccount(
        context: Context,
        accountName: String,
        syncIntervalMinutes: Long,
        calendarEnabled: Boolean,
    ): Account? {
        val account = ICloudSystemAccountManager.ensureAccount(context, accountName) ?: return null
        configureSystemSync(account, syncIntervalMinutes)
        if (!calendarEnabled) {
            ICloudSystemAccountManager.configureAuthoritySync(
                account = account,
                authority = android.provider.CalendarContract.AUTHORITY,
                enabled = false,
                syncIntervalMinutes = 0L,
            )
        }
        return account
    }

    fun configureSystemSync(account: Account, syncIntervalMinutes: Long) {
        ICloudSystemAccountManager.configureAuthoritySync(
            account = account,
            authority = ContactsContract.AUTHORITY,
            enabled = true,
            syncIntervalMinutes = syncIntervalMinutes,
        )
    }

    fun requestSystemSync(context: Context) {
        ICloudSystemAccountManager.requestAuthoritySync(context, ContactsContract.AUTHORITY)
    }

    fun disableContactsSync(context: Context, calendarStillEnabled: Boolean): Boolean {
        return ICloudSystemAccountManager.disableAuthorityAndCleanupAccount(
            context = context,
            authority = ContactsContract.AUTHORITY,
            anyOtherAuthorityEnabled = calendarStillEnabled,
        )
    }

    fun removeAllAccounts(context: Context): Boolean =
        ICloudSystemAccountManager.removeAllAccounts(context)
}
