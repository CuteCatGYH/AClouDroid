package app.acloudroid.qwq.feature.reminders.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import app.acloudroid.qwq.IClouDroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fires when a scheduled Android [AlarmManager] trigger goes off for an iCloud Reminder.
 * Checks Room to verify the reminder is still active & incomplete before ringing or notifying.
 */
class ReminderAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ReminderAlarmScheduler.ACTION_FIRE_REMINDER_ALARM) return
        val recordName = intent.getStringExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME).orEmpty()
        val triggerAtMs = intent.getLongExtra(ReminderAlarmScheduler.EXTRA_TRIGGER_AT_MS, System.currentTimeMillis())
        val isStrongAlarm = intent.getBooleanExtra(ReminderAlarmScheduler.EXTRA_IS_STRONG_ALARM, false)
        if (recordName.isBlank()) return

        Log.i(TAG, "Alarm fired for $recordName (strong=$isStrongAlarm, triggerAtMs=$triggerAtMs)")

        val pendingResult = goAsync()
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = pm?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "iClouDroid:ReminderAlarmWakeLock"
        )?.apply { acquire(20_000L) }

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? IClouDroidApp ?: return@launch
                val dao = app.container.remindersDatabase.remindersDao()
                val reminder = dao.getReminderById(recordName)
                if (reminder == null || reminder.deletedFlag || reminder.completed) {
                    Log.i(TAG, "Skipping alarm for $recordName (missing/deleted/completed)")
                    return@launch
                }
                val listName = dao.getListById(reminder.listRecordName)?.name.orEmpty()

                if (isStrongAlarm) {
                    ReminderAlarmService.start(
                        context = context.applicationContext,
                        recordName = reminder.recordName,
                        title = reminder.title,
                        notes = reminder.notes,
                        listName = listName,
                        triggerAtMs = triggerAtMs,
                    )
                } else {
                    ReminderNotificationHelper.showNormalReminderNotification(
                        context = context.applicationContext,
                        recordName = reminder.recordName,
                        title = reminder.title,
                        notes = reminder.notes,
                        listName = listName,
                        triggerAtMs = triggerAtMs,
                    )
                }

                // Mark fired timestamp so reboot doesn't immediately re-ring the exact same instance,
                // and reschedule so a due-time alarm is queued right after an early reminder fires.
                dao.markAlarmDismissed(recordName, triggerAtMs)
                ReminderAlarmScheduler.rescheduleAll(context.applicationContext)
            } catch (e: Exception) {
                Log.e(TAG, "Error handling reminder alarm", e)
            } finally {
                wakeLock?.let { if (it.isHeld) runCatching { it.release() } }
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ReminderAlarmReceiver"
    }
}
