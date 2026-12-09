package app.acloudroid.qwq.feature.reminders.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.calendar.work.CalendarSyncScheduler
import app.acloudroid.qwq.feature.contacts.work.ContactsSyncScheduler
import app.acloudroid.qwq.feature.photos.work.KeepAliveBackupService
import app.acloudroid.qwq.feature.reminders.work.RemindersSyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Rebuilds all upcoming reminder alarms and background sync schedules after device reboot,
 * app update, system time/timezone change, or exact-alarm permission state change.
 */
class ReminderBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        Log.i(TAG, "Received $action; rebuilding reminder alarms & sync schedules")
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val appContext = context.applicationContext
                val app = appContext as? IClouDroidApp ?: return@launch
                val settings = app.container.appSettings

                if (app.container.sessionManager.isLoggedIn()) {
                    ReminderAlarmScheduler.rescheduleAll(appContext)
                    RemindersSyncScheduler.apply(appContext, settings)
                    CalendarSyncScheduler.apply(appContext, settings)
                    ContactsSyncScheduler.apply(appContext, settings)
                    if (action == Intent.ACTION_BOOT_COMPLETED && settings.keepBackgroundAlive.value) {
                        KeepAliveBackupService.start(appContext)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to rebuild reminder alarms on $action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ReminderBootReceiver"
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
