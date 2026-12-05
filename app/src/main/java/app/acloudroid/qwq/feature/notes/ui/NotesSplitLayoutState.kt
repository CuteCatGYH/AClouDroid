package app.acloudroid.qwq.feature.notes.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.Saver
import app.acloudroid.qwq.feature.notes.data.NoteEntity
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

enum class NotesSplitMode {
    ONE_COLUMN,
    TWO_COLUMN,
    THREE_COLUMN,
}

enum class NotesSidebarBehavior {
    /** Foldable / narrower multi-pane widths: column 1 overlaps column 2 instead of squeezing columns 2 & 3. */
    OVERLAY,

    /** Ultra-wide tablet / desktop widths: column 1 pushes columns 2 & 3 side-by-side cleanly. */
    PUSH_INLINE,
}

object NotesLayoutBreakpoints {
    const val INLINE_SIDEBAR_MIN_DP = 860f
    const val INLINE_SIDEBAR_MIN_PX = 2400
}

/**
 * Three-state progressive split-pane controller:
 * - [toggleSidebar] opens/closes column 1 cleanly (overlapping col 2 on foldables, inline-pushing on wide tablets).
 * - [toggleFullscreen] collapses straight to ONE_COLUMN, and exits to TWO_COLUMN by default.
 */
@Immutable
data class NotesSplitPaneState(
    val isSidebarOpen: Boolean = false,
    val isFullscreenDetail: Boolean = false,
) {
    val mode: NotesSplitMode
        get() = when {
            isFullscreenDetail -> NotesSplitMode.ONE_COLUMN
            isSidebarOpen -> NotesSplitMode.THREE_COLUMN
            else -> NotesSplitMode.TWO_COLUMN
        }

    fun toggleFullscreen(): NotesSplitPaneState =
        if (isFullscreenDetail) {
            NotesSplitPaneState(isSidebarOpen = false, isFullscreenDetail = false)
        } else {
            copy(isFullscreenDetail = true)
        }

    fun toggleSidebar(): NotesSplitPaneState =
        NotesSplitPaneState(
            isSidebarOpen = !isSidebarOpen,
            isFullscreenDetail = false,
        )

    fun dismissOverlaySidebar(): NotesSplitPaneState =
        if (isSidebarOpen) copy(isSidebarOpen = false) else this

    companion object {
        val Saver: Saver<NotesSplitPaneState, List<Boolean>> = Saver(
            save = { listOf(it.isSidebarOpen, it.isFullscreenDetail) },
            restore = { saved ->
                NotesSplitPaneState(
                    isSidebarOpen = saved.getOrNull(0) ?: false,
                    isFullscreenDetail = saved.getOrNull(1) ?: false,
                )
            },
        )
    }
}

@Immutable
data class NotesAdaptiveMetrics(
    val sidebarBehavior: NotesSidebarBehavior,
    val sidebarWidthDp: Float,
    val listWidthDp: Float,
    val detailWidthDp: Float,
    val compressFormatToAa: Boolean,
    val compressSearchToIcon: Boolean,
)

internal fun resolveNotesSidebarBehavior(
    availableWidthPx: Int,
    availableWidthDp: Float,
): NotesSidebarBehavior =
    if (availableWidthPx >= NotesLayoutBreakpoints.INLINE_SIDEBAR_MIN_PX &&
        availableWidthDp >= NotesLayoutBreakpoints.INLINE_SIDEBAR_MIN_DP
    ) {
        NotesSidebarBehavior.PUSH_INLINE
    } else {
        NotesSidebarBehavior.OVERLAY
    }

internal fun computeNotesAdaptiveMetrics(
    availableWidthPx: Int,
    availableWidthDp: Float,
    mode: NotesSplitMode,
): NotesAdaptiveMetrics {
    val behavior = resolveNotesSidebarBehavior(availableWidthPx, availableWidthDp)
    val sidebarWidthDp: Float
    val listWidthDp: Float
    val occupiedDp: Float

    if (behavior == NotesSidebarBehavior.PUSH_INLINE) {
        sidebarWidthDp = (availableWidthDp * 0.21f).coerceIn(216f, 260f)
        listWidthDp = (availableWidthDp * 0.26f).coerceIn(256f, 320f)
        occupiedDp = when (mode) {
            NotesSplitMode.THREE_COLUMN -> sidebarWidthDp + listWidthDp
            NotesSplitMode.TWO_COLUMN -> listWidthDp
            NotesSplitMode.ONE_COLUMN -> 0f
        }
    } else {
        // Overlay mode keeps column 2 & column 3 generous; column 1 overlaps column 2 cleanly when shown.
        listWidthDp = (availableWidthDp * 0.36f).coerceIn(232f, 296f)
        sidebarWidthDp = (listWidthDp + 12f).coerceIn(236f, 288f)
        occupiedDp = if (mode == NotesSplitMode.ONE_COLUMN) 0f else listWidthDp
    }

    val detailWidthDp = (availableWidthDp - occupiedDp).coerceAtLeast(260f)
    return NotesAdaptiveMetrics(
        sidebarBehavior = behavior,
        sidebarWidthDp = sidebarWidthDp,
        listWidthDp = listWidthDp,
        detailWidthDp = detailWidthDp,
        compressFormatToAa = detailWidthDp < 460f,
        compressSearchToIcon = detailWidthDp < 460f,
    )
}

internal sealed interface NoteTimeBucketKey {
    data object Pinned : NoteTimeBucketKey
    data object Today : NoteTimeBucketKey
    data object Past7Days : NoteTimeBucketKey
    data object Past30Days : NoteTimeBucketKey
    data class YearMonth(val year: Int, val monthZeroBased: Int) : NoteTimeBucketKey
}

internal data class NoteTimeSection(
    val key: NoteTimeBucketKey,
    val notes: List<NoteEntity>,
)

internal fun groupNotesByTimeSection(
    notes: List<NoteEntity>,
    isTrash: Boolean,
    nowMs: Long = System.currentTimeMillis(),
): List<NoteTimeSection> {
    if (notes.isEmpty()) return emptyList()

    val sections = ArrayList<NoteTimeSection>()
    val remaining = if (!isTrash) {
        val pinned = notes.filter { it.isPinned }
        if (pinned.isNotEmpty()) {
            sections += NoteTimeSection(NoteTimeBucketKey.Pinned, pinned)
        }
        notes.filter { !it.isPinned }
    } else {
        notes
    }

    if (remaining.isEmpty()) return sections

    val cal = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val todayStartMs = cal.timeInMillis
    val dayMs = 24L * 60L * 60L * 1000L
    val sevenDaysStartMs = todayStartMs - 7L * dayMs
    val thirtyDaysStartMs = todayStartMs - 30L * dayMs
    val currentYear = cal.get(Calendar.YEAR)

    val noteCal = Calendar.getInstance()
    val orderedMap = LinkedHashMap<NoteTimeBucketKey, MutableList<NoteEntity>>()
    for (note in remaining) {
        val ts = note.modTime.takeIf { it > 0L } ?: note.creationTime
        val key: NoteTimeBucketKey = when {
            ts >= todayStartMs -> NoteTimeBucketKey.Today
            ts >= sevenDaysStartMs -> NoteTimeBucketKey.Past7Days
            ts >= thirtyDaysStartMs -> NoteTimeBucketKey.Past30Days
            else -> {
                noteCal.timeInMillis = ts.coerceAtLeast(0L)
                val yr = if (ts > 0L) noteCal.get(Calendar.YEAR) else currentYear
                val mo = if (ts > 0L) noteCal.get(Calendar.MONTH) else 0
                NoteTimeBucketKey.YearMonth(yr, mo)
            }
        }
        orderedMap.getOrPut(key) { ArrayList() }.add(note)
    }
    for ((key, bucket) in orderedMap) {
        sections += NoteTimeSection(key, bucket)
    }
    return sections
}

internal fun formatYearMonthHeading(year: Int, monthZeroBased: Int, locale: Locale = Locale.getDefault()): String {
    val safeMonth = monthZeroBased.coerceIn(0, 11)
    if (locale.language.equals("zh", ignoreCase = true)) {
        val monthNum = safeMonth + 1
        return "${year}年${monthNum}月"
    }
    val monthNames = DateFormatSymbols(locale).months
    val monthLabel = monthNames.getOrNull(safeMonth)?.takeIf { it.isNotBlank() } ?: "${safeMonth + 1}"
    return "$monthLabel $year"
}
