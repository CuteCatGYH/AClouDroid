package app.acloudroid.qwq.ui.easteregg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EasterEggsTest {

    @Test
    fun `tap streak increments within window and resets after gap`() {
        var now = 1_000L
        val tracker = TapStreakTracker(windowMs = 2_000L, clock = { now })

        assertEquals(1, tracker.recordTap())
        now += 500L
        assertEquals(2, tracker.recordTap())
        now += 1_999L
        assertEquals(3, tracker.recordTap())

        // Beyond window -> restarts cleanly at 1
        now += 2_001L
        assertEquals(1, tracker.recordTap())

        tracker.reset()
        assertEquals(0, tracker.count)
    }

    @Test
    fun `formatMemoryDaysAgo handles today, yesterday, months, and years`() {
        val now = 1_765_600_000_000L
        assertTrue(formatMemoryDaysAgo(now - 3_600_000L, now).contains("今天"))
        assertTrue(formatMemoryDaysAgo(now - 86_400_000L, now).contains("昨天"))
        assertTrue(formatMemoryDaysAgo(now - 90L * 86_400_000L, now).contains("3 个月前"))
        assertTrue(formatMemoryDaysAgo(now - 740L * 86_400_000L, now).contains("2 年前"))
        assertEquals("", formatMemoryDaysAgo(0L, now))
    }
}
