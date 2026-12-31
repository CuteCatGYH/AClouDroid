package app.acloudroid.qwq.feature.reminders.alarm

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.MainActivity
import app.acloudroid.qwq.feature.reminders.data.ReminderAlarmTimeResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Schedules and cancels Android [AlarmManager] triggers for upcoming iCloud Reminders.
 *
 * - Normal reminders use [AlarmManager.setExactAndAllowWhileIdle] (graceful fallback to
 *   [AlarmManager.setAndAllowWhileIdle] when exact alarm permission is revoked).
 * - Strong alarm reminders use [AlarmManager.setAlarmClock], which holds the highest system
 *   priority, penetrates deep Doze, and reliably wakes the device to ring.
 */
object ReminderAlarmScheduler {

    private const val TAG = "ReminderAlarmScheduler"
    private const val PREFS_NAME = "reminder_alarm_schedule_state"
    private const val KEY_SCHEDULED_IDS = "scheduled_record_names"
    private const val MAX_SCHEDULED_ALARMS = 64
    private val HORIZON_MS = TimeUnit.DAYS.toMillis(30)

    const val ACTION_FIRE_REMINDER_ALARM = "app.acloudroid.qwq.action.FIRE_REMINDER_ALARM"
    const val EXTRA_REMINDER_RECORD_NAME = "extra_reminder_record_name"
    const val EXTRA_TRIGGER_AT_MS = "extra_trigger_at_ms"
    const val EXTRA_IS_STRONG_ALARM = "extra_is_strong_alarm"

    fun requestCodeFor(recordName: String): Int {
        // Keep in a dedicated range [40000, 99999] so it never collides with BackupAlarmScheduler (9981)
        return 40_000 + (recordName.hashCode() and 0x7FFF)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (!app.acloudroid.qwq.BuildConfig.ENABLE_FULL_SCREEN_INTENT) return false
        val aospGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.canUseFullScreenIntent() == true
        } else {
            true
        }
        if (!aospGranted) return false
        // MIUI / HyperOS NotificationManagerServiceImpl additionally requires OEM AppOps
        // 10020 (OP_SHOW_WHEN_LOCKED) and 10021 (OP_BACKGROUND_START_ACTIVITY) before allowing
        // a notification's fullScreenIntent to launch an Activity.
        if (isMiuiOrHyperOs()) {
            return isMiuiOpAllowed(context, MIUI_OP_SHOW_WHEN_LOCKED) &&
                isMiuiOpAllowed(context, MIUI_OP_BACKGROUND_START_ACTIVITY)
        }
        return true
    }

    fun isMiuiOrHyperOs(): Boolean {
        return runCatching {
            val propClass = Class.forName("android.os.SystemProperties")
            val getMethod = propClass.getMethod("get", String::class.java)
            val miuiVer = (getMethod.invoke(null, "ro.miui.ui.version.name") as? String).orEmpty()
            miuiVer.isNotBlank()
        }.getOrDefault(false) ||
            Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true) ||
            Build.BRAND.equals("Redmi", ignoreCase = true) ||
            Build.BRAND.equals("POCO", ignoreCase = true)
    }

    fun hasMiuiLockScreenAndBgPopupPermission(context: Context): Boolean {
        if (!isMiuiOrHyperOs()) return true
        return isMiuiOpAllowed(context, MIUI_OP_SHOW_WHEN_LOCKED) &&
            isMiuiOpAllowed(context, MIUI_OP_BACKGROUND_START_ACTIVITY)
    }

    private fun isMiuiOpAllowed(context: Context, opCode: Int): Boolean {
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val method = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            )
            val mode = method.invoke(appOps, opCode, Process.myUid(), context.packageName) as Int
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(true)
    }

    private const val MIUI_OP_SHOW_WHEN_LOCKED = 10020
    private const val MIUI_OP_BACKGROUND_START_ACTIVITY = 10021

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        }
    }

    fun openFullScreenIntentSettings(context: Context) {
        val aospGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.canUseFullScreenIntent() == true
        } else {
            true
        }

        // On MIUI / HyperOS, if AOSP FSI is already allowed (or below API 34) and OEM 10020/10021
        // are still denied, jump straight into MIUI's Permission Editor ("锁屏显示" & "后台弹出界面").
        if (isMiuiOrHyperOs() && aospGranted && !hasMiuiLockScreenAndBgPopupPermission(context)) {
            val openedMiui = runCatching {
                val miuiIntent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                    putExtra("extra_pkgname", context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(miuiIntent)
            }.isSuccess
            if (openedMiui) return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !aospGranted) {
            val openedAosp = runCatching {
                val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }.isSuccess
            if (openedAosp) return
        }

        // Fallback: MIUI perm editor or standard App Details
        if (isMiuiOrHyperOs()) {
            val openedMiui = runCatching {
                val miuiIntent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                    putExtra("extra_pkgname", context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(miuiIntent)
            }.isSuccess
            if (openedMiui) return
        }

        runCatching {
            val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(details)
        }
    }

    suspend fun rescheduleAll(context: Context) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val app = appContext as? IClouDroidApp ?: return@withContext
        val container = app.container
        val dao = container.remindersDatabase.remindersDao()
        val settings = container.appSettings

        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return@withContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val previouslyScheduled = prefs.getStringSet(KEY_SCHEDULED_IDS, emptySet()).orEmpty()

        val nowMs = System.currentTimeMillis()
        val horizonMs = nowMs + HORIZON_MS
        val defaultHour = settings.remindersAllDayHour.value
        val defaultMinute = settings.remindersAllDayMinute.value
        val globalStrong = settings.remindersDefaultStrongAlarm.value
        val priorityBinding = settings.remindersPriorityAlarmBinding.value

        val reminders = dao.getSchedulableReminders()
        val alarmsByReminder = dao.getAllActiveAlarms().groupBy { it.reminderRecordName }
        val triggersByAlarm = dao.getAllActiveTriggers().associateBy { it.alarmRecordName }

        val resolved = reminders.mapNotNull { rem ->
            val remAlarms = alarmsByReminder[rem.recordName].orEmpty()
            val dateTrigger = remAlarms.firstNotNullOfOrNull { al ->
                triggersByAlarm[al.recordName]?.takeIf { it.triggerType.equals("Date", ignoreCase = true) }
            }
            ReminderAlarmTimeResolver.resolveNextTrigger(
                reminder = rem,
                dateTrigger = dateTrigger,
                defaultAllDayHour = defaultHour,
                defaultAllDayMinute = defaultMinute,
                globalStrongAlarmDefault = globalStrong,
                priorityAlarmBinding = priorityBinding,
                nowMs = nowMs,
            )
        }
            .filter { it.triggerAtMs <= horizonMs }
            .sortedBy { it.triggerAtMs }
            .take(MAX_SCHEDULED_ALARMS)

        val nextIds = resolved.map { it.reminderRecordName }.toSet()

        // Cancel stale alarms that are no longer pending
        for (oldId in previouslyScheduled) {
            if (oldId !in nextIds) {
                cancelPendingIntent(appContext, alarmManager, oldId)
            }
        }

        val exactAllowed = canScheduleExactAlarms(appContext)
        for (item in resolved) {
            // If trigger is within the 5-minute past grace window, schedule ~2 seconds from now
            val fireAt = item.triggerAtMs.coerceAtLeast(nowMs + 2_000L)
            val pi = buildTriggerPendingIntent(
                context = appContext,
                recordName = item.reminderRecordName,
                triggerAtMs = item.triggerAtMs,
                isStrongAlarm = item.isStrongAlarm,
            )
            try {
                if (item.isStrongAlarm && exactAllowed) {
                    val showIntent = Intent(appContext, MainActivity::class.java).apply {
                        action = MainActivity.ACTION_OPEN_REMINDERS
                        putExtra(EXTRA_REMINDER_RECORD_NAME, item.reminderRecordName)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                    val showPi = PendingIntent.getActivity(
                        appContext,
                        requestCodeFor(item.reminderRecordName),
                        showIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    alarmManager.setAlarmClock(
                        AlarmManager.AlarmClockInfo(fireAt, showPi),
                        pi
                    )
                } else if (exactAllowed) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        fireAt,
                        pi
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        fireAt,
                        pi
                    )
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "Exact alarm rejected by OS, falling back to inexact for ${item.reminderRecordName}", e)
                runCatching {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to schedule alarm for ${item.reminderRecordName}", e)
            }
        }

        prefs.edit { putStringSet(KEY_SCHEDULED_IDS, nextIds) }
        Log.i(TAG, "Rescheduled ${resolved.size} reminder alarms (exactAllowed=$exactAllowed)")
    }

    fun cancelForReminder(context: Context, recordName: String) {
        val appContext = context.applicationContext
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (am != null) {
            cancelPendingIntent(appContext, am, recordName)
        }
        ReminderNotificationHelper.cancelNotification(appContext, recordName)
        ReminderAlarmService.stopIfMatching(appContext, recordName)
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getStringSet(KEY_SCHEDULED_IDS, emptySet()).orEmpty()
        if (recordName in existing) {
            prefs.edit { putStringSet(KEY_SCHEDULED_IDS, existing - recordName) }
        }
    }

    fun cancelAll(context: Context) {
        val appContext = context.applicationContext
        val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getStringSet(KEY_SCHEDULED_IDS, emptySet()).orEmpty()
        for (id in existing) {
            if (am != null) cancelPendingIntent(appContext, am, id)
            ReminderNotificationHelper.cancelNotification(appContext, id)
        }
        ReminderAlarmService.stop(appContext)
        prefs.edit { remove(KEY_SCHEDULED_IDS) }
        Log.i(TAG, "Cancelled all ${existing.size} scheduled reminder alarms")
    }

    private fun buildTriggerPendingIntent(
        context: Context,
        recordName: String,
        triggerAtMs: Long,
        isStrongAlarm: Boolean,
    ): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER_ALARM
            putExtra(EXTRA_REMINDER_RECORD_NAME, recordName)
            putExtra(EXTRA_TRIGGER_AT_MS, triggerAtMs)
            putExtra(EXTRA_IS_STRONG_ALARM, isStrongAlarm)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(recordName),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelPendingIntent(context: Context, alarmManager: AlarmManager, recordName: String) {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER_ALARM
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCodeFor(recordName),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }
}
