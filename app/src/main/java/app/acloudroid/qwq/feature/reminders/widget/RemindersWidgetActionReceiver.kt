package app.acloudroid.qwq.feature.reminders.widget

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
 * Non-exported receiver for Reminders AppWidget write/refresh actions triggered exclusively
 * by explicit PendingIntents owned by this app.
 */
class RemindersWidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        when (action) {
            RemindersAppWidgetProvider.ACTION_WIDGET_COMPLETE -> {
                val recordName = intent.getStringExtra(RemindersAppWidgetProvider.EXTRA_RECORD_NAME).orEmpty()
                if (recordName.isBlank()) return
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val app = context.applicationContext as? IClouDroidApp
                        app?.container?.remindersRepository?.toggleComplete(recordName, true)
                        RemindersAppWidgetProvider.requestUpdate(context)
                    } catch (e: Exception) {
                        Log.e(TAG, "Widget complete failed for $recordName", e)
                    } finally {
                        pending.finish()
                    }
                }
            }
            RemindersAppWidgetProvider.ACTION_WIDGET_REFRESH -> {
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val app = context.applicationContext as? IClouDroidApp
                        app?.container?.remindersRepository?.syncIncremental(forceFull = false)
                        RemindersAppWidgetProvider.requestUpdate(context)
                    } catch (e: Exception) {
                        Log.e(TAG, "Widget refresh failed", e)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "RemindersWidgetAction"
    }
}
