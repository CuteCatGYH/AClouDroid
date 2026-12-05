package app.acloudroid.qwq.feature.notes.ui

import app.acloudroid.qwq.feature.notes.data.NoteEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class NotesSplitLayoutStateTest {

    @Test
    fun splitPaneStateTransitionsFollowThreeStateSpec() {
        val defaults = NotesSplitPaneState()
        assertFalse(defaults.isSidebarOpen)
        assertEquals(NotesSplitMode.TWO_COLUMN, defaults.mode)

        val initial = NotesSplitPaneState(isSidebarOpen = true, isFullscreenDetail = false)
        assertEquals(NotesSplitMode.THREE_COLUMN, initial.mode)

        // Sidebar collapse -> TWO_COLUMN
        val twoCol = initial.toggleSidebar()
        assertEquals(NotesSplitMode.TWO_COLUMN, twoCol.mode)
        assertFalse(twoCol.isSidebarOpen)

        // Sidebar expand -> THREE_COLUMN
        val backToThree = twoCol.toggleSidebar()
        assertEquals(NotesSplitMode.THREE_COLUMN, backToThree.mode)
        assertTrue(backToThree.isSidebarOpen)

        // Fullscreen straight from THREE_COLUMN -> ONE_COLUMN
        val oneFromThree = backToThree.toggleFullscreen()
        assertEquals(NotesSplitMode.ONE_COLUMN, oneFromThree.mode)

        // Exiting fullscreen defaults back to TWO_COLUMN (list + detail)
        val exitedToTwo = oneFromThree.toggleFullscreen()
        assertEquals(NotesSplitMode.TWO_COLUMN, exitedToTwo.mode)
        assertFalse(exitedToTwo.isSidebarOpen)

        // Overlay dismissal closes only sidebar
        val overlayDismissed = backToThree.dismissOverlaySidebar()
        assertEquals(NotesSplitMode.TWO_COLUMN, overlayDismissed.mode)
    }

    @Test
    fun pixelAndDpBreakpointsSelectOverlayForFoldablesAndPushInlineForTablets() {
        // SM-F9760 portrait unfolded (~2064px, ~688dp) -> OVERLAY without squeezing detail
        val foldPortrait = computeNotesAdaptiveMetrics(2064, 688f, NotesSplitMode.THREE_COLUMN)
        assertEquals(NotesSidebarBehavior.OVERLAY, foldPortrait.sidebarBehavior)
        assertTrue(foldPortrait.detailWidthDp >= 435f)
        assertTrue(foldPortrait.compressSearchToIcon)
        assertTrue(foldPortrait.compressFormatToAa)

        // SM-F9760 landscape unfolded (~2312px, ~770dp) -> OVERLAY, wider detail shows full format + search capsules
        val foldLandscape = computeNotesAdaptiveMetrics(2312, 770f, NotesSplitMode.TWO_COLUMN)
        assertEquals(NotesSidebarBehavior.OVERLAY, foldLandscape.sidebarBehavior)
        assertTrue(foldLandscape.detailWidthDp >= 490f)
        assertFalse(foldLandscape.compressSearchToIcon)
        assertFalse(foldLandscape.compressFormatToAa)

        // Even if density lowered so dp >= 880 but hardware px < 2400 -> still OVERLAY
        assertEquals(NotesSidebarBehavior.OVERLAY, resolveNotesSidebarBehavior(2064, 920f))

        // Large tablet (>= 2400px & >= 860dp) -> PUSH_INLINE 3-column cleanly
        val tabletThree = computeNotesAdaptiveMetrics(2560, 1024f, NotesSplitMode.THREE_COLUMN)
        assertEquals(NotesSidebarBehavior.PUSH_INLINE, tabletThree.sidebarBehavior)
        assertFalse(tabletThree.compressSearchToIcon)
        assertFalse(tabletThree.compressFormatToAa)
    }

    @Test
    fun timeBucketingGroupsPinnedTodayPastWindowsAndMonths() {
        val baseCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 4, 15, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = baseCal.timeInMillis
        val day = 24L * 60L * 60L * 1000L

        val notes = listOf(
            NoteEntity(recordName = "pin", title = "Pinned", isPinned = true, modTime = now - 40L * day),
            NoteEntity(recordName = "today", title = "Today", modTime = now - 60_000L),
            NoteEntity(recordName = "p7", title = "Week", modTime = now - 3L * day),
            NoteEntity(recordName = "p30", title = "Month", modTime = now - 18L * day),
            NoteEntity(recordName = "older", title = "May", modTime = now - 200L * day),
        )

        val sections = groupNotesByTimeSection(notes, isTrash = false, nowMs = now)
        assertEquals(
            listOf(
                NoteTimeBucketKey.Pinned,
                NoteTimeBucketKey.Today,
                NoteTimeBucketKey.Past7Days,
                NoteTimeBucketKey.Past30Days,
            ),
            sections.take(4).map { it.key },
        )
        assertTrue(sections[4].key is NoteTimeBucketKey.YearMonth)
        assertEquals("2026年5月", formatYearMonthHeading(2026, Calendar.MAY, Locale.SIMPLIFIED_CHINESE))
    }

    @Test
    fun focusBlockCornerRadiiRoundOuterCornersAndFlattenSharedEdges() {
        assertEquals(0f to 0f, computeNoteGroupCornerRadiiDp(0, 0, 26f))
        // Single item gets full rounded corners top & bottom
        assertEquals(26f to 26f, computeNoteGroupCornerRadiiDp(0, 1, 26f))
        // Multi-item Focus Block keeps rounded ends and sharp inner seams
        assertEquals(26f to 0f, computeNoteGroupCornerRadiiDp(0, 3, 26f))
        assertEquals(0f to 0f, computeNoteGroupCornerRadiiDp(1, 3, 26f))
        assertEquals(0f to 26f, computeNoteGroupCornerRadiiDp(2, 3, 26f))
    }
}
