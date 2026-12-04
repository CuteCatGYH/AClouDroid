package app.acloudroid.qwq.feature.drive.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveScrollPositionTest {

    @Test
    fun resolveForItemCount_preservesValidIndexOffsetAndCollapsedState() {
        val saved = DriveScrollPosition(index = 12, offset = 48, headerCollapsed = true)
        val resolved = saved.resolveForItemCount(30)
        assertEquals(12, resolved.index)
        assertEquals(48, resolved.offset)
        assertTrue(resolved.headerCollapsed)
    }

    @Test
    fun resolveForItemCount_clampsIndexWhenFolderShrunkAndKeepsHeaderCollapsed() {
        val saved = DriveScrollPosition(index = 20, offset = 60, headerCollapsed = true)
        val resolved = saved.resolveForItemCount(5)
        assertEquals(4, resolved.index)
        assertEquals(0, resolved.offset)
        assertTrue(resolved.headerCollapsed)
    }

    @Test
    fun resolveForItemCount_preservesTopExpandedState() {
        val saved = DriveScrollPosition(index = 0, offset = 0, headerCollapsed = false)
        val resolved = saved.resolveForItemCount(10)
        assertEquals(0, resolved.index)
        assertEquals(0, resolved.offset)
        assertFalse(resolved.headerCollapsed)
    }

    @Test
    fun resolveForItemCount_preservesCollapsedHeaderAtIndexZero() {
        val saved = DriveScrollPosition(index = 0, offset = 0, headerCollapsed = true)
        val resolved = saved.resolveForItemCount(10)
        assertEquals(0, resolved.index)
        assertEquals(0, resolved.offset)
        assertTrue(resolved.headerCollapsed)
    }

    @Test
    fun resolveForItemCount_expandsHeaderWhenFolderBecomesEmpty() {
        val saved = DriveScrollPosition(index = 8, offset = 24, headerCollapsed = true)
        val resolved = saved.resolveForItemCount(0)
        assertEquals(0, resolved.index)
        assertEquals(0, resolved.offset)
        assertFalse(resolved.headerCollapsed)
    }

    @Test
    fun resolveForItemCount_forcesCollapsedWhenRestoredBelowTopEvenIfFlagFalse() {
        val saved = DriveScrollPosition(index = 3, offset = 10, headerCollapsed = false)
        val resolved = saved.resolveForItemCount(10)
        assertEquals(3, resolved.index)
        assertEquals(10, resolved.offset)
        assertTrue(resolved.headerCollapsed)
    }
}
