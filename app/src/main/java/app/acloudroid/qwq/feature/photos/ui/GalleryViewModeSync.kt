package app.acloudroid.qwq.feature.photos.ui

import androidx.compose.foundation.lazy.LazyListState
import app.acloudroid.qwq.data.settings.GalleryViewMode
import app.acloudroid.qwq.feature.photos.data.DayBucketing
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMonthIndexEntity

/**
 * Anchor representation of the top visible items in the gallery list.
 */
data class VisibleAnchor(
    val yearMonth: Int,
    val dayKey: Int? = null,
    val photoIndexInMonth: Int? = null,
    val photoIndexInDay: Int = 0,
    val firstVisibleItemScrollOffset: Int = 0
)

/**
 * Utility functions to calculate LazyColumn item indices across Month and Day view modes
 * to ensure smooth scroll position synchronization on view mode toggles and pinch column changes.
 */
object GalleryViewModeSync {

    fun rowsFor(itemCount: Int, columns: Int): Int {
        if (itemCount <= 0 || columns <= 0) return 0
        return (itemCount + columns - 1) / columns
    }

    /**
     * Finds the LazyColumn item index in Month View corresponding to the target month and photo position.
     */
    fun listIndexOfMonthView(
        months: List<PhotoMonthIndexEntity>,
        columns: Int = 5,
        targetYearMonth: Int,
        targetPhotoIndexInMonth: Int = 0
    ): Int {
        var index = 0
        for (month in months) {
            if (month.yearMonth == targetYearMonth) {
                if (targetPhotoIndexInMonth <= 0) {
                    return index
                }
                val targetRow = targetPhotoIndexInMonth / columns
                val maxRow = (rowsFor(month.itemCount, columns) - 1).coerceAtLeast(0)
                val rowOffset = targetRow.coerceIn(0, maxRow)
                return index + 1 + rowOffset
            }
            index += 1 + rowsFor(month.itemCount, columns)
        }
        return -1
    }

    /**
     * Finds the LazyColumn item index in Day View corresponding to the target month and day.
     */
    fun listIndexOfDayView(
        months: List<PhotoMonthIndexEntity>,
        monthDaysMap: Map<Int, List<DayBucketing.DayGroup>>,
        columns: Int = 3,
        targetYearMonth: Int,
        targetDayKey: Int? = null,
        targetPhotoIndexInDay: Int = 0
    ): Int {
        var index = 0
        for (month in months) {
            val days = monthDaysMap[month.yearMonth].orEmpty()
            if (month.yearMonth == targetYearMonth) {
                if (targetDayKey != null) {
                    var dayIndex = index
                    for (day in days) {
                        if (day.dayKey == targetDayKey) {
                            if (targetPhotoIndexInDay <= 0) {
                                return dayIndex
                            }
                            val targetRow = targetPhotoIndexInDay / columns
                            val maxRow = (rowsFor(day.photos.size, columns) - 1).coerceAtLeast(0)
                            return dayIndex + 1 + targetRow.coerceIn(0, maxRow)
                        }
                        dayIndex += 1 + rowsFor(day.photos.size, columns)
                    }
                }
                return index
            }
            for (day in days) {
                index += 1 + rowsFor(day.photos.size, columns)
            }
        }
        return -1
    }

    /**
     * Inspects the current LazyListState to determine the top visible anchor (yearMonth, dayKey, photoIndex).
     */
    fun currentVisibleAnchor(
        state: LazyListState,
        months: List<PhotoMonthIndexEntity>,
        monthPhotos: Map<Int, List<PhotoAssetEntity>>,
        monthDaysMap: Map<Int, List<DayBucketing.DayGroup>>,
        viewMode: GalleryViewMode,
        columns: Int = if (viewMode == GalleryViewMode.MONTH) 5 else 3
    ): VisibleAnchor {
        val fallbackYearMonth = months.firstOrNull()?.yearMonth ?: 0
        if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) {
            val firstDayKey = monthDaysMap[fallbackYearMonth]?.firstOrNull()?.dayKey
            return VisibleAnchor(
                yearMonth = fallbackYearMonth,
                dayKey = firstDayKey,
                photoIndexInMonth = 0,
                firstVisibleItemScrollOffset = 0
            )
        }
        val layout = state.layoutInfo
        // `info.offset == 0` is the visual top below `contentPadding.top` (TopBar + Banner).
        // `layout.viewportStartOffset` is `-beforeContentPadding` (items blurred *behind* the TopBar),
        // so clamping at `0` prevents repeated Day <-> Month toggles from climbing upward by `beforeContentPadding`.
        val contentStart = 0
        val contentEnd = (layout.viewportEndOffset - layout.afterContentPadding).coerceAtLeast(contentStart)
        val visibleInContent = layout.visibleItemsInfo.filter { info ->
            val top = maxOf(info.offset, contentStart)
            val bottom = minOf(info.offset + info.size, contentEnd)
            bottom - top >= 24
        }
        // Prefer the first visible photo row over a pinned stickyHeader so switching Month -> Day
        // mid-month lands on the actual visible date instead of snapping to the start of the month.
        val firstVisible = visibleInContent.firstOrNull { info ->
            val k = info.key.toString()
            k.startsWith("r_") || k.startsWith("dr_")
        } ?: visibleInContent.firstOrNull()
            ?: return VisibleAnchor(yearMonth = fallbackYearMonth, firstVisibleItemScrollOffset = 0)

        val scrollOffset = (-firstVisible.offset).coerceAtLeast(0)
        val key = firstVisible.key.toString()

        return if (viewMode == GalleryViewMode.MONTH) {
            when {
                key.startsWith("h_") -> {
                    val ym = key.removePrefix("h_").toIntOrNull() ?: fallbackYearMonth
                    VisibleAnchor(yearMonth = ym, photoIndexInMonth = 0, firstVisibleItemScrollOffset = scrollOffset)
                }
                key.startsWith("r_") -> {
                    val parts = key.removePrefix("r_").split('_')
                    val ym = parts.getOrNull(0)?.toIntOrNull() ?: fallbackYearMonth
                    val row = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    val photoIndex = row * columns
                    val photos = monthPhotos[ym].orEmpty()
                    val photo = photos.getOrNull(photoIndex)
                    val dayKey = if (photo != null && photo.assetDate > 0) {
                        DayBucketing.dayKeyOf(photo.assetDate)
                    } else null
                    VisibleAnchor(
                        yearMonth = ym,
                        dayKey = dayKey,
                        photoIndexInMonth = photoIndex,
                        firstVisibleItemScrollOffset = scrollOffset
                    )
                }
                else -> VisibleAnchor(yearMonth = fallbackYearMonth, firstVisibleItemScrollOffset = scrollOffset)
            }
        } else {
            when {
                key.startsWith("dh_") -> {
                    val dayKey = key.removePrefix("dh_").toIntOrNull() ?: 0
                    val ym = if (dayKey > 0) dayKey / 100 else fallbackYearMonth
                    VisibleAnchor(yearMonth = ym, dayKey = if (dayKey > 0) dayKey else null, firstVisibleItemScrollOffset = scrollOffset)
                }
                key.startsWith("dr_") -> {
                    val parts = key.removePrefix("dr_").split('_')
                    val dayKey = parts.getOrNull(0)?.toIntOrNull() ?: 0
                    val row = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    val ym = if (dayKey > 0) dayKey / 100 else fallbackYearMonth

                    val dayGroups = monthDaysMap[ym].orEmpty()
                    val targetGroup = dayGroups.find { it.dayKey == dayKey }
                    val firstPhotoInRow = targetGroup?.photos?.getOrNull(row * columns)

                    val photoIndex = if (firstPhotoInRow != null) {
                        val allPhotos = monthPhotos[ym].orEmpty()
                        val idx = allPhotos.indexOfFirst { it.id == firstPhotoInRow.id }
                        if (idx >= 0) idx else null
                    } else null

                    VisibleAnchor(
                        yearMonth = ym,
                        dayKey = if (dayKey > 0) dayKey else null,
                        photoIndexInMonth = photoIndex,
                        photoIndexInDay = row * columns,
                        firstVisibleItemScrollOffset = scrollOffset
                    )
                }
                else -> VisibleAnchor(yearMonth = fallbackYearMonth, firstVisibleItemScrollOffset = scrollOffset)
            }
        }
    }
}
