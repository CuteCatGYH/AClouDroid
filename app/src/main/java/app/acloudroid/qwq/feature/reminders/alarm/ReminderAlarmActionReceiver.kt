package app.acloudroid.qwq.feature.reminders.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.acloudroid.qwq.IClouDroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles quick actions from reminder notifications and the full-screen alarm screen
 * (Complete / Snooze 15m / Snooze 1h / Snooze Tomorrow / Dismiss) without opening the main UI.
 */
class ReminderAlarmActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val recordName = intent.getStringExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME).orEmpty()
        val triggerAtMs = intent.getLongExtra(ReminderAlarmScheduler.EXTRA_TRIGGER_AT_MS, System.currentTimeMillis())
        if (recordName.isBlank()) return

        Log.i(TAG, "Reminder action=$action for $recordName")

        // Immediately stop ringing & dismiss notification for snappy UX
        ReminderAlarmService.stopIfMatching(context.applicationContext, recordName)
        ReminderNotificationHelper.cancelNotification(context.applicationContext, recordName)

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? IClouDroidApp ?: return@launch
                val repo = app.container.remindersRepository
                val settings = app.container.appSettings

                when (action) {
                    ACTION_COMPLETE -> {
                        val res = repo.toggleComplete(recordName, true)
                        if (res.isFailure) {
                            Log.w(TAG, "Cloud complete failed for $recordName: ${res.exceptionOrNull()?.message}")
                        }
                    }
                    ACTION_SNOOZE_15M -> {
                        repo.snoozeReminder(recordName, 15)
                    }
                    ACTION_SNOOZE_1H -> {
                        repo.snoozeReminder(recordName, 60)
                    }
                    ACTION_SNOOZE_TOMORROW -> {
                        repo.snoozeReminderToTomorrowMorning(
                            recordName,
                            settings.remindersAllDayHour.value,
                            settings.remindersAllDayMinute.value
                        )
                    }
                    ACTION_DISMISS -> {
                        repo.markAlarmDismissed(recordName, triggerAtMs)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling reminder action=$action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ReminderAlarmAction"
        const val ACTION_COMPLETE = "app.acloudroid.qwq.action.REMINDER_COMPLETE"
        const val ACTION_SNOOZE_15M = "app.acloudroid.qwq.action.REMINDER_SNOOZE_15M"
        const val ACTION_SNOOZE_1H = "app.acloudroid.qwq.action.REMINDER_SNOOZE_1H"
        const val ACTION_SNOOZE_TOMORROW = "app.acloudroid.qwq.action.REMINDER_SNOOZE_TOMORROW"
        const val ACTION_DISMISS = "app.acloudroid.qwq.action.REMINDER_DISMISS"
    }
}
