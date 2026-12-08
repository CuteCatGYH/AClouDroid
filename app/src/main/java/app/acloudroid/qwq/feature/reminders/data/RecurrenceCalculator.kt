package app.acloudroid.qwq.feature.reminders.data

import java.util.Calendar
import java.util.TimeZone

data class RecurrenceOccurrence(
    val dueDateMs: Long,
    val year: Int,
    val month: Int, // 1..12
    val day: Int,
    val hour: Int,
    val minute: Int,
)

/**
 * Computes the next occurrence for recurring iCloud reminders (Apple REMRecurrenceFrequency:
 * 0 = daily, 1 = weekly, 2 = monthly, 3 = yearly).
 */
object RecurrenceCalculator {
    const val FREQ_DAILY = 0
    const val FREQ_WEEKLY = 1
    const val FREQ_MONTHLY = 2
    const val FREQ_YEARLY = 3

    fun nextOccurrence(
        currentDueDateMs: Long,
        allDay: Boolean,
        timeZoneId: String,
        frequency: Int,
        interval: Int,
        endDateMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): RecurrenceOccurrence? {
        if (currentDueDateMs <= 0L) return null
        val step = interval.coerceAtLeast(1)
        val tz = if (allDay) {
            TimeZone.getTimeZone("UTC")
        } else if (timeZoneId.isNotBlank()) {
            TimeZone.getTimeZone(timeZoneId)
        } else {
            TimeZone.getDefault()
        }

        val cal = Calendar.getInstance(tz).apply { timeInMillis = currentDueDateMs }

        fun advanceOneStep() {
            when (frequency) {
                FREQ_DAILY -> cal.add(Calendar.DAY_OF_YEAR, step)
                FREQ_WEEKLY -> cal.add(Calendar.WEEK_OF_YEAR, step)
                FREQ_MONTHLY -> cal.add(Calendar.MONTH, step)
                FREQ_YEARLY -> cal.add(Calendar.YEAR, step)
                else -> cal.add(Calendar.DAY_OF_YEAR, step)
            }
        }

        // Advance at least once; if the reminder was overdue, keep advancing until it lands after nowMs
        // (capped to avoid pathological loops on very old reminders).
        var guard = 0
        do {
            advanceOneStep()
            guard++
        } while (cal.timeInMillis <= nowMs && guard < 1000)

        val nextMs = cal.timeInMillis
        if (endDateMs > 0L && nextMs > endDateMs) {
            return null
        }

        return RecurrenceOccurrence(
            dueDateMs = nextMs,
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH),
            hour = if (allDay) 0 else cal.get(Calendar.HOUR_OF_DAY),
            minute = if (allDay) 0 else cal.get(Calendar.MINUTE),
        )
    }
}
