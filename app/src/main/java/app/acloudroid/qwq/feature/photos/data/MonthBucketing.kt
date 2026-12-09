package app.acloudroid.qwq.feature.photos.data

import android.content.Context
import app.acloudroid.qwq.R
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Month bucketing for the gallery sections (P2-016).
 *
 * Kept as top-level pure functions so they can be unit tested without Room, the Go core or a
 * device — the timezone edge cases are the part most likely to be wrong.
 */
internal object MonthBucketing {

    /** Sentinel for "no date, do not group". Sorts last and never moves (ISS-024). */
    const val UNBUCKETED = 0

    /**
     * Converts an epoch-millis asset date into a `yyyyMM` bucket key.
     *
     * Uses the **device's local timezone**, matching what the iCloud web gallery shows the same
     * user: a photo taken at 23:30 on 31 January shows under January, not February, because the
     * phone and the browser share a zone.
     *
     * Non-positive timestamps return [UNBUCKETED] rather than "today". A photos library can
     * contain orphaned masters with no `CPLAsset` date at all; stamping them with the current
     * time gives the same row a different sort key on every fetch, which made photos drift
     * through the list on each refresh (ISS-024).
     */
    fun yearMonthOf(assetDateMs: Long, timeZone: TimeZone = TimeZone.getDefault()): Int {
        if (assetDateMs <= 0L) return UNBUCKETED
        val cal = Calendar.getInstance(timeZone)
        cal.timeInMillis = assetDateMs
        return cal.get(Calendar.YEAR) * 100 + (cal.get(Calendar.MONTH) + 1)
    }

    /** Extracts the year (`yyyyMM` → `yyyy`); 0 for [UNBUCKETED]. */
    fun yearOf(yearMonth: Int): Int = if (yearMonth <= 0) 0 else yearMonth / 100

    /** Extracts the month (`yyyyMM` → `MM`); 0 for [UNBUCKETED]. */
    fun monthOf(yearMonth: Int): Int = if (yearMonth <= 0) 0 else yearMonth % 100

    /** Label shown in the sticky header, e.g. `2026年8月` or `August 2026`. */
    fun labelOf(yearMonth: Int, locale: Locale = Locale.getDefault()): String {
        if (yearMonth <= 0) return if (locale.language.equals("zh", ignoreCase = true)) "未分组" else "Unorganized"
        val year = yearOf(yearMonth)
        val month = monthOf(yearMonth)
        return when {
            locale.language.equals("zh", ignoreCase = true) || locale.language.equals("ja", ignoreCase = true) -> "${year}年${month}月"
            locale.language.equals("ko", ignoreCase = true) -> "${year}년 ${month}월"
            else -> {
                val monthName = try {
                    java.text.DateFormatSymbols.getInstance(locale).months.getOrNull(month - 1)
                } catch (_: Exception) { null } ?: month.toString()
                "$monthName $year"
            }
        }
    }

    fun labelOf(context: Context, yearMonth: Int): String {
        if (yearMonth <= 0) return context.getString(R.string.month_unorganized)
        val year = yearOf(yearMonth)
        val month = monthOf(yearMonth)
        val locale = context.resources.configuration.locales[0]
        return when {
            locale.language.equals("zh", ignoreCase = true) || locale.language.equals("ja", ignoreCase = true) -> "${year}年${month}月"
            locale.language.equals("ko", ignoreCase = true) -> "${year}년 ${month}월"
            else -> {
                val monthName = try {
                    java.text.DateFormatSymbols.getInstance(locale).months.getOrNull(month - 1)
                } catch (_: Exception) { null } ?: month.toString()
                "$monthName $year"
            }
        }
    }

    /** Label shown in the year jump bar, e.g. `2026`. */
    fun yearLabelOf(yearMonth: Int, locale: Locale = Locale.getDefault()): String {
        if (yearMonth <= 0) return if (locale.language.equals("zh", ignoreCase = true)) "未分组" else "Unorganized"
        return yearOf(yearMonth).toString()
    }

    fun yearLabelOf(yearMonth: Int, context: Context?): String {
        if (yearMonth <= 0) return context?.getString(R.string.month_unorganized) ?: "Unorganized"
        return yearOf(yearMonth).toString()
    }

    /** Label shown in the month grid of the jump panel, e.g. `8月` or `Aug`. */
    fun monthLabelOf(yearMonth: Int, locale: Locale = Locale.getDefault()): String {
        if (yearMonth <= 0) return if (locale.language.equals("zh", ignoreCase = true)) "未分组" else "Unorganized"
        return monthNumberLabelOf(monthOf(yearMonth), locale)
    }

    fun monthLabelOf(yearMonth: Int, context: Context?): String {
        if (yearMonth <= 0) return context?.getString(R.string.month_unorganized) ?: "Unorganized"
        return monthNumberLabelOf(monthOf(yearMonth), context)
    }

    /** Label for a bare month number (1..12), used by the grid's placeholder cells. */
    fun monthNumberLabelOf(month: Int, locale: Locale = Locale.getDefault()): String {
        if (locale.language.equals("zh", ignoreCase = true) || locale.language.equals("ja", ignoreCase = true)) {
            return "${month}月"
        }
        if (locale.language.equals("ko", ignoreCase = true)) {
            return "${month}월"
        }
        val shortMonth = try {
            java.text.DateFormatSymbols.getInstance(locale).shortMonths.getOrNull(month - 1)
        } catch (_: Exception) { null } ?: month.toString()
        return shortMonth
    }

    fun monthNumberLabelOf(month: Int, context: Context?): String {
        val locale = context?.resources?.configuration?.locales?.get(0) ?: Locale.getDefault()
        if (locale.language.equals("zh", ignoreCase = true) || locale.language.equals("ja", ignoreCase = true)) {
            return context?.getString(R.string.month_label_zh_short, month) ?: "${month}月"
        }
        if (locale.language.equals("ko", ignoreCase = true)) {
            return "${month}월"
        }
        val shortMonth = try {
            java.text.DateFormatSymbols.getInstance(locale).shortMonths.getOrNull(month - 1)
        } catch (_: Exception) { null } ?: month.toString()
        return shortMonth
    }
}
