package app.acloudroid.qwq.feature.reminders.widget

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.reminders.data.ReminderEntity
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class RemindersWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return RemindersWidgetFactory(applicationContext)
    }
}

private class RemindersWidgetFactory(
    private val context: Context,
) : RemoteViewsService.RemoteViewsFactory {

    private data class WidgetRow(
        val recordName: String,
        val title: String,
        val subtitle: String,
    )

    private var rows: List<WidgetRow> = emptyList()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        val app = context.applicationContext as? IClouDroidApp ?: return
        val dao = app.container.remindersDatabase.remindersDao()
        rows = runBlocking {
            val listsById = dao.getActiveLists().associateBy { it.recordName }
            dao.getIncompleteRemindersSync()
                .filter { it.parentReminderId.isBlank() }
                .take(25)
                .map { rem ->
                    val prefix = when (rem.priority) {
                        ReminderEntity.PRIORITY_HIGH -> "!!! "
                        ReminderEntity.PRIORITY_MEDIUM -> "!! "
                        ReminderEntity.PRIORITY_LOW -> "! "
                        else -> ""
                    }
                    val listName = listsById[rem.listRecordName]?.name.orEmpty()
                    val dateStr = formatWidgetDue(rem)
                    val sub = listOfNotNull(
                        dateStr?.takeIf { it.isNotBlank() },
                        listName.takeIf { it.isNotBlank() }
                    ).joinToString(" · ")
                    WidgetRow(
                        recordName = rem.recordName,
                        title = prefix + rem.title.ifBlank { context.getString(R.string.reminders_untitled) },
                        subtitle = sub,
                    )
                }
        }
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_reminders_item)
        val item = rows.getOrNull(position) ?: return rv
        rv.setTextViewText(R.id.widget_item_title, item.title)
        if (item.subtitle.isNotBlank()) {
            rv.setTextViewText(R.id.widget_item_subtitle, item.subtitle)
            rv.setViewVisibility(R.id.widget_item_subtitle, View.VISIBLE)
        } else {
            rv.setViewVisibility(R.id.widget_item_subtitle, View.GONE)
        }

        val fillIn = Intent().apply {
            putExtra(RemindersAppWidgetProvider.EXTRA_RECORD_NAME, item.recordName)
        }
        rv.setOnClickFillInIntent(R.id.widget_item_root, fillIn)
        return rv
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long =
        rows.getOrNull(position)?.recordName?.hashCode()?.toLong() ?: position.toLong()

    override fun hasStableIds(): Boolean = true

    private fun formatWidgetDue(rem: ReminderEntity): String? {
        if (rem.dueDate <= 0L) return null
        return if (rem.allDay) {
            val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = rem.dueDate }
            String.format(Locale.getDefault(), "%d/%d", utc.get(Calendar.MONTH) + 1, utc.get(Calendar.DAY_OF_MONTH))
        } else {
            SimpleDateFormat("M/d HH:mm", Locale.getDefault()).format(Date(rem.dueDate))
        }
    }
}
