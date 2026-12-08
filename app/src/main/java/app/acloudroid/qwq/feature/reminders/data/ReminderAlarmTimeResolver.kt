package app.acloudroid.qwq.feature.reminders.data

import app.acloudroid.qwq.data.settings.RemindersPriorityAlarmBinding
import java.util.Calendar
import java.util.TimeZone

data class ResolvedReminderTrigger(
    val reminderRecordName: String,
    val triggerAtMs: Long,
    val isStrongAlarm: Boolean,
    val isSnooze: Boolean,
    val isEarlyAlert: Boolean = false,
)

/**
 * Pure scheduling logic mapping a [ReminderEntity] and its CloudKit [ReminderAlarmTriggerEntity]
 * into the next local Android [AlarmManager] trigger timestamp (supporting Early Reminders,
 * Snooze, All-Day default hour, Priority-Alarm binding, and iOS 26 Urgent reminders).
 */
object ReminderAlarmTimeResolver {

    /** Ignore overdue reminders older than 5 minutes so initial cloud sync never blasts historical tasks. */
    const val PAST_GRACE_WINDOW_MS = 5 * 60_000L

    /**
     * Resolves whether a reminder should ring in Strong Alarm mode.
     *
     * Precedence (highest first):
     * 1. Explicit per-reminder override ([ReminderEntity.STRONG_ALARM_ON] / [ReminderEntity.STRONG_ALARM_OFF])
     * 2. iOS 26 Urgent flag ([prefersUrgentAlarm])
     * 3. Priority binding rule when enabled ([RemindersPriorityAlarmBinding.HIGH_ONLY] or [MEDIUM_AND_HIGH])
     * 4. Global default ([globalStrongAlarmDefault])
     */
    fun resolveStrongAlarm(
        priority: Int,
        strongAlarmOverride: Int,
        globalStrongAlarmDefault: Boolean,
        priorityAlarmBinding: RemindersPriorityAlarmBinding = RemindersPriorityAlarmBinding.OFF,
        prefersUrgentAlarm: Boolean = false,
    ): Boolean {
        return when (strongAlarmOverride) {
            ReminderEntity.STRONG_ALARM_ON -> true
            ReminderEntity.STRONG_ALARM_OFF -> false
            else -> {
                if (prefersUrgentAlarm) return true
                when (priorityAlarmBinding) {
                    RemindersPriorityAlarmBinding.OFF -> globalStrongAlarmDefault
                    RemindersPriorityAlarmBinding.HIGH_ONLY -> priority == ReminderEntity.PRIORITY_HIGH
                    RemindersPriorityAlarmBinding.MEDIUM_AND_HIGH ->
                        priority == ReminderEntity.PRIORITY_HIGH || priority == ReminderEntity.PRIORITY_MEDIUM
                }
            }
        }
    }

    fun resolveNextTrigger(
        reminder: ReminderEntity,
        dateTrigger: ReminderAlarmTriggerEntity?,
        defaultAllDayHour: Int,
        defaultAllDayMinute: Int,
        globalStrongAlarmDefault: Boolean,
        priorityAlarmBinding: RemindersPriorityAlarmBinding = RemindersPriorityAlarmBinding.OFF,
        nowMs: Long = System.currentTimeMillis(),
        deviceTimeZone: TimeZone = TimeZone.getDefault(),
    ): ResolvedReminderTrigger? {
        if (reminder.deletedFlag || reminder.completed) return null

        val isStrong = resolveStrongAlarm(
            priority = reminder.priority,
            strongAlarmOverride = reminder.strongAlarmOverride,
            globalStrongAlarmDefault = globalStrongAlarmDefault,
            priorityAlarmBinding = priorityAlarmBinding,
            prefersUrgentAlarm = reminder.prefersUrgentAlarm,
        )

        // 1. Local snooze takes precedence until it fires or is dismissed
        if (reminder.snoozedUntilMs > 0L && reminder.snoozedUntilMs != reminder.alarmDismissedForMs) {
            if (reminder.snoozedUntilMs >= nowMs - PAST_GRACE_WINDOW_MS) {
                return ResolvedReminderTrigger(
                    reminderRecordName = reminder.recordName,
                    triggerAtMs = reminder.snoozedUntilMs,
                    isStrongAlarm = isStrong,
                    isSnooze = true,
                    isEarlyAlert = false,
                )
            }
        }

        // 2. Compute canonical due trigger timestamp
        val dueTriggerMs: Long = when {
            dateTrigger != null &&
                !dateTrigger.deletedFlag &&
                dateTrigger.triggerType.equals("Date", ignoreCase = true) &&
                dateTrigger.year > 0 &&
                dateTrigger.month in 1..12 &&
                dateTrigger.day in 1..31 -> {
                val tz = if (dateTrigger.timeZone.isNotBlank()) {
                    TimeZone.getTimeZone(dateTrigger.timeZone)
                } else {
                    deviceTimeZone
                }
                Calendar.getInstance(tz).apply {
                    clear()
                    set(Calendar.YEAR, dateTrigger.year)
                    set(Calendar.MONTH, dateTrigger.month - 1)
                    set(Calendar.DAY_OF_MONTH, dateTrigger.day)
                    set(Calendar.HOUR_OF_DAY, dateTrigger.hour)
                    set(Calendar.MINUTE, dateTrigger.minute)
                    set(Calendar.SECOND, dateTrigger.second)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            }

            reminder.dueDate > 0L && !reminder.allDay -> reminder.dueDate

            reminder.dueDate > 0L && reminder.allDay -> {
                val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                    timeInMillis = reminder.dueDate
                }
                Calendar.getInstance(deviceTimeZone).apply {
                    clear()
                    set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
                    set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
                    set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
                    set(Calendar.HOUR_OF_DAY, defaultAllDayHour.coerceIn(0, 23))
                    set(Calendar.MINUTE, defaultAllDayMinute.coerceIn(0, 59))
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            }

            else -> 0L
        }

        if (dueTriggerMs <= 0L) return null

        // 3. Check Early Reminder (DueDateDeltaAlertsData) first if it has not yet fired/been dismissed
        if (reminder.earlyAlertMinutes > 0) {
            val earlyTriggerMs = dueTriggerMs - reminder.earlyAlertMinutes * 60_000L
            if (earlyTriggerMs > 0L &&
                earlyTriggerMs != reminder.alarmDismissedForMs &&
                reminder.alarmDismissedForMs < earlyTriggerMs &&
                earlyTriggerMs >= nowMs - PAST_GRACE_WINDOW_MS
            ) {
                return ResolvedReminderTrigger(
                    reminderRecordName = reminder.recordName,
                    triggerAtMs = earlyTriggerMs,
                    isStrongAlarm = isStrong,
                    isSnooze = false,
                    isEarlyAlert = true,
                )
            }
        }

        // 4. Regular due trigger
        if (dueTriggerMs == reminder.alarmDismissedForMs || reminder.alarmDismissedForMs >= dueTriggerMs) return null
        if (dueTriggerMs < nowMs - PAST_GRACE_WINDOW_MS) return null

        return ResolvedReminderTrigger(
            reminderRecordName = reminder.recordName,
            triggerAtMs = dueTriggerMs,
            isStrongAlarm = isStrong,
            isSnooze = false,
            isEarlyAlert = false,
        )
    }

    /**
     * Converts a local wall-clock calendar date for an All-Day reminder into Apple's canonical
     * midnight-UTC timestamp (YYYY-MM-DDT00:00:00Z).
     */
    fun allDayUtcMillis(year: Int, month: Int, day: Int): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}
