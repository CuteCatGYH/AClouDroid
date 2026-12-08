package app.acloudroid.qwq.feature.reminders.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.RemoteViews
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.MainActivity
import app.acloudroid.qwq.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Native Android Home Screen AppWidget for iCloud Reminders.
 * Displays upcoming incomplete reminders with tap-to-complete (syncs to iCloud in background),
 * quick-add, and manual refresh actions.
 */
class RemindersAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        when (action) {
            ACTION_WIDGET_COMPLETE -> {
                val recordName = intent.getStringExtra(EXTRA_RECORD_NAME).orEmpty()
                if (recordName.isBlank()) return
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val app = context.applicationContext as? IClouDroidApp
                        app?.container?.remindersRepository?.toggleComplete(recordName, true)
                        requestUpdate(context)
                    } catch (e: Exception) {
                        Log.e(TAG, "Widget complete failed for $recordName", e)
                    } finally {
                        pending.finish()
                    }
                }
            }
            ACTION_WIDGET_REFRESH -> {
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val app = context.applicationContext as? IClouDroidApp
                        app?.container?.remindersRepository?.syncIncremental(forceFull = false)
                        requestUpdate(context)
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
        private const val TAG = "RemindersWidget"
        const val ACTION_WIDGET_COMPLETE = "app.acloudroid.qwq.action.WIDGET_REMINDER_COMPLETE"
        const val ACTION_WIDGET_REFRESH = "app.acloudroid.qwq.action.WIDGET_REMINDER_REFRESH"
        const val EXTRA_RECORD_NAME = "extra_widget_reminder_record_name"

        fun requestUpdate(context: Context) {
            runCatching {
                val appContext = context.applicationContext
                val mgr = AppWidgetManager.getInstance(appContext)
                val cn = ComponentName(appContext, RemindersAppWidgetProvider::class.java)
                val ids = mgr.getAppWidgetIds(cn)
                if (ids.isEmpty()) return
                mgr.notifyAppWidgetViewDataChanged(ids, R.id.widget_reminders_list)
                for (id in ids) {
                    updateWidget(appContext, mgr, id)
                }
            }
        }

        internal fun updateWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_reminders)

            val serviceIntent = Intent(context, RemindersWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_reminders_list, serviceIntent)
            views.setEmptyView(R.id.widget_reminders_list, R.id.widget_reminders_empty)

            // Header click -> open Reminders tab
            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_REMINDERS
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            views.setOnClickPendingIntent(
                R.id.widget_reminders_title,
                PendingIntent.getActivity(context, 70_001, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )

            // "+" button -> open Reminders & trigger new reminder sheet
            val newIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_NEW_REMINDER
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            views.setOnClickPendingIntent(
                R.id.widget_reminders_add,
                PendingIntent.getActivity(context, 70_002, newIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )

            // Refresh button -> background incremental sync
            val refreshIntent = Intent(context, RemindersAppWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_REFRESH
            }
            views.setOnClickPendingIntent(
                R.id.widget_reminders_refresh,
                PendingIntent.getBroadcast(context, 70_003, refreshIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )

            // Item click template -> complete reminder in background
            val itemTemplate = Intent(context, RemindersAppWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_COMPLETE
            }
            views.setPendingIntentTemplate(
                R.id.widget_reminders_list,
                PendingIntent.getBroadcast(
                    context,
                    70_004,
                    itemTemplate,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
