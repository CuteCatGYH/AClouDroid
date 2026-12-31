package app.acloudroid.qwq.feature.reminders.alarm

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.acloudroid.qwq.MainActivity
import app.acloudroid.qwq.R

object ReminderNotificationHelper {

    const val CHANNEL_NORMAL = "icloud_reminders_normal"
    const val CHANNEL_ALARM = "icloud_reminders_strong_alarm"

    fun notificationIdFor(recordName: String): Int =
        60_000 + (recordName.hashCode() and 0x7FFF)

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val normalChannel = NotificationChannel(
            CHANNEL_NORMAL,
            context.getString(R.string.reminders_channel_normal_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.reminders_channel_normal_desc)
            enableVibration(true)
            enableLights(true)
        }
        nm.createNotificationChannel(normalChannel)

        val alarmChannel = NotificationChannel(
            CHANNEL_ALARM,
            context.getString(R.string.reminders_channel_alarm_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.reminders_channel_alarm_desc)
            enableVibration(true)
            enableLights(true)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            // Ringtone is played directly by ReminderAlarmService with USAGE_ALARM so it loops reliably
            setSound(null, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
        nm.createNotificationChannel(alarmChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showNormalReminderNotification(
        context: Context,
        recordName: String,
        title: String,
        notes: String,
        listName: String,
        triggerAtMs: Long,
    ) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return

        val contentText = buildString {
            if (listName.isNotBlank()) append("[$listName] ")
            if (notes.isNotBlank()) append(notes) else append(context.getString(R.string.reminders_notif_due_now))
        }

        val openPi = buildOpenAppIntent(context, recordName)
        val completePi = buildActionPendingIntent(context, ReminderAlarmActionReceiver.ACTION_COMPLETE, recordName, triggerAtMs, 1)
        val snooze15Pi = buildActionPendingIntent(context, ReminderAlarmActionReceiver.ACTION_SNOOZE_15M, recordName, triggerAtMs, 2)
        val snooze1hPi = buildActionPendingIntent(context, ReminderAlarmActionReceiver.ACTION_SNOOZE_1H, recordName, triggerAtMs, 3)

        val notif = NotificationCompat.Builder(context, CHANNEL_NORMAL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title.ifBlank { context.getString(R.string.reminders_untitled) })
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(0, context.getString(R.string.reminders_action_complete), completePi)
            .addAction(0, context.getString(R.string.reminders_action_snooze_15m), snooze15Pi)
            .addAction(0, context.getString(R.string.reminders_action_snooze_1h), snooze1hPi)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notificationIdFor(recordName), notif)
    }

    fun buildStrongAlarmForegroundNotification(
        context: Context,
        recordName: String,
        title: String,
        notes: String,
        listName: String,
        triggerAtMs: Long,
    ): Notification {
        ensureChannels(context)

        val fullScreenIntent = Intent(context, ReminderAlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
            putExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME, recordName)
            putExtra(ReminderAlarmScheduler.EXTRA_TRIGGER_AT_MS, triggerAtMs)
            putExtra(ReminderAlarmActivity.EXTRA_TITLE, title)
            putExtra(ReminderAlarmActivity.EXTRA_NOTES, notes)
            putExtra(ReminderAlarmActivity.EXTRA_LIST_NAME, listName)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            notificationIdFor(recordName),
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val completePi = buildActionPendingIntent(context, ReminderAlarmActionReceiver.ACTION_COMPLETE, recordName, triggerAtMs, 11)
        val snooze15Pi = buildActionPendingIntent(context, ReminderAlarmActionReceiver.ACTION_SNOOZE_15M, recordName, triggerAtMs, 12)
        val dismissPi = buildActionPendingIntent(context, ReminderAlarmActionReceiver.ACTION_DISMISS, recordName, triggerAtMs, 13)

        val bodyText = buildString {
            if (listName.isNotBlank()) append("[$listName] ")
            if (notes.isNotBlank()) append(notes) else append(context.getString(R.string.reminders_alarm_ringing))
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ALARM)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title.ifBlank { context.getString(R.string.reminders_untitled) })
            .setContentText(bodyText)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(fullScreenPi)
            .addAction(0, context.getString(R.string.reminders_action_complete), completePi)
            .addAction(0, context.getString(R.string.reminders_action_snooze_15m), snooze15Pi)
            .addAction(0, context.getString(R.string.reminders_action_dismiss), dismissPi)

        if (app.acloudroid.qwq.BuildConfig.ENABLE_FULL_SCREEN_INTENT) {
            builder.setFullScreenIntent(fullScreenPi, true)
        }

        // If full screen intent is disabled on Android 14+, ensure sound/heads-up still alerts user
        if (!ReminderAlarmScheduler.canUseFullScreenIntent(context)) {
            val defaultAlarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            builder.setSound(defaultAlarm)
        }
        return builder.build()
    }

    fun cancelNotification(context: Context, recordName: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.cancel(notificationIdFor(recordName))
    }

    private fun buildOpenAppIntent(context: Context, recordName: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_REMINDERS
            putExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME, recordName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            notificationIdFor(recordName) + 1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildActionPendingIntent(
        context: Context,
        action: String,
        recordName: String,
        triggerAtMs: Long,
        salt: Int,
    ): PendingIntent {
        val intent = Intent(context, ReminderAlarmActionReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME, recordName)
            putExtra(ReminderAlarmScheduler.EXTRA_TRIGGER_AT_MS, triggerAtMs)
        }
        return PendingIntent.getBroadcast(
            context,
            notificationIdFor(recordName) * 31 + salt,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
