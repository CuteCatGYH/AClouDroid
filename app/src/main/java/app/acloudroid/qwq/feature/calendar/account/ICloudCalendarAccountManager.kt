package app.acloudroid.qwq.feature.calendar.account

import android.Manifest
import android.accounts.Account
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.feature.account.ICloudSystemAccountManager

/**
 * Calendar-scoped facade over [ICloudSystemAccountManager] for the unified AClouDroid iCloud
 * system account (`com.android.calendar` authority).
 */
object ICloudCalendarAccountManager {

    fun accountType(context: Context): String = ICloudSystemAccountManager.accountType(context)

    fun hasCalendarPermissions(context: Context): Boolean {
        val read = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
        val write = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
        return read && write
    }

    fun openAppPermissionSettings(context: Context) =
        ICloudSystemAccountManager.openAppPermissionSettings(context)

    fun resolveAccountName(sessionManager: SessionManager): String =
        ICloudSystemAccountManager.resolveAccountName(sessionManager)

    fun getExistingAccounts(context: Context): List<Account> =
        ICloudSystemAccountManager.getExistingAccounts(context)

    fun getActiveAccount(context: Context): Account? =
        ICloudSystemAccountManager.getActiveAccount(context)

    fun ensureAccount(
        context: Context,
        accountName: String,
        syncIntervalMinutes: Long,
        contactsEnabled: Boolean = false,
    ): Account? {
        val target = ICloudSystemAccountManager.ensureAccount(context, accountName) ?: return null
        configureSystemSync(target, syncIntervalMinutes)
        if (!contactsEnabled) {
            ICloudSystemAccountManager.configureAuthoritySync(
                account = target,
                authority = ContactsContract.AUTHORITY,
                enabled = false,
                syncIntervalMinutes = 0L,
            )
        }
        return target
    }

    fun configureSystemSync(account: Account, syncIntervalMinutes: Long) {
        ICloudSystemAccountManager.configureAuthoritySync(
            account = account,
            authority = CalendarContract.AUTHORITY,
            enabled = true,
            syncIntervalMinutes = syncIntervalMinutes,
        )
    }

    fun requestSystemSync(context: Context) {
        ICloudSystemAccountManager.requestAuthoritySync(context, CalendarContract.AUTHORITY)
    }

    /**
     * Disables Calendar sync on the unified system account. Removes the system account only if
     * Contacts sync is also disabled so turning off Calendar never wipes synced Contacts.
     */
    fun disableCalendarSync(context: Context, contactsStillEnabled: Boolean): Boolean {
        return ICloudSystemAccountManager.disableAuthorityAndCleanupAccount(
            context = context,
            authority = CalendarContract.AUTHORITY,
            anyOtherAuthorityEnabled = contactsStillEnabled,
        )
    }

    fun removeAllAccounts(context: Context): Boolean =
        ICloudSystemAccountManager.removeAllAccounts(context)
}
