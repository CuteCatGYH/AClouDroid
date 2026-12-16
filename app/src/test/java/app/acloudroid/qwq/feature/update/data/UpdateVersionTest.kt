package app.acloudroid.qwq.feature.update.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class UpdateVersionTest {

    @Test
    fun testIsNewerVersion_newerMajorVersion() {
        assertTrue(UpdateRepository.isNewerVersion("v1.0", "0.1"))
        assertTrue(UpdateRepository.isNewerVersion("2.0.0", "1.9.9"))
    }

    @Test
    fun testIsNewerVersion_newerMinorVersion() {
        assertTrue(UpdateRepository.isNewerVersion("v0.2", "0.1"))
        assertTrue(UpdateRepository.isNewerVersion("0.10", "0.9"))
        assertTrue(UpdateRepository.isNewerVersion("v0.2.0", "0.1"))
    }

    @Test
    fun testIsNewerVersion_newerPatchVersion() {
        assertTrue(UpdateRepository.isNewerVersion("v0.1.1", "0.1"))
        assertTrue(UpdateRepository.isNewerVersion("0.1.2", "0.1.1"))
    }

    @Test
    fun testIsNewerVersion_sameVersion() {
        assertFalse(UpdateRepository.isNewerVersion("v0.1", "0.1"))
        assertFalse(UpdateRepository.isNewerVersion("0.1.0", "0.1"))
        assertFalse(UpdateRepository.isNewerVersion("v1.0.0", "1.0.0"))
    }

    @Test
    fun testIsNewerVersion_olderVersion() {
        assertFalse(UpdateRepository.isNewerVersion("v0.1", "0.2"))
        assertFalse(UpdateRepository.isNewerVersion("0.0.9", "0.1"))
    }

    @Test
    fun testIsNewerVersion_withBuildMetadataSuffix() {
        assertTrue(UpdateRepository.isNewerVersion("v0.2-debug", "0.1"))
        assertFalse(UpdateRepository.isNewerVersion("v0.1-release", "0.1-debug"))
    }

    @Test
    fun testIsNewerVersion_invalidOrEmptyStrings() {
        assertFalse(UpdateRepository.isNewerVersion("", "0.1"))
        assertFalse(UpdateRepository.isNewerVersion("v0.2", ""))
        assertFalse(UpdateRepository.isNewerVersion("abc", "0.1"))
    }

    private fun at(
        tz: TimeZone,
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0
    ): Long = Calendar.getInstance(tz).apply {
        clear()
        set(year, month - 1, day, hour, minute, second)
    }.timeInMillis

    @Test
    fun testIsSameLocalDay_unsetTimestampReturnsFalse() {
        val utc = TimeZone.getTimeZone("UTC")
        val now = at(utc, 2026, 12, 16, 10, 0)
        assertFalse(UpdateRepository.isSameLocalDay(0L, now, utc))
        assertFalse(UpdateRepository.isSameLocalDay(-1L, now, utc))
    }

    @Test
    fun testIsSameLocalDay_sameCalendarDayReturnsTrue() {
        val shanghai = TimeZone.getTimeZone("Asia/Shanghai")
        val early = at(shanghai, 2026, 12, 16, 0, 5)
        val late = at(shanghai, 2026, 12, 16, 23, 55)
        assertTrue(UpdateRepository.isSameLocalDay(early, late, shanghai))
    }

    @Test
    fun testIsSameLocalDay_acrossMidnightReturnsFalse() {
        val shanghai = TimeZone.getTimeZone("Asia/Shanghai")
        val beforeMidnight = at(shanghai, 2026, 12, 16, 23, 59, 59)
        val afterMidnight = at(shanghai, 2026, 12, 17, 0, 0, 1)
        assertFalse(UpdateRepository.isSameLocalDay(beforeMidnight, afterMidnight, shanghai))
    }

    @Test
    fun testIsSameLocalDay_acrossYearOrSameDateDifferentYearReturnsFalse() {
        val utc = TimeZone.getTimeZone("UTC")
        assertFalse(
            UpdateRepository.isSameLocalDay(
                at(utc, 2026, 12, 31, 23, 50),
                at(utc, 2027, 1, 1, 0, 10),
                utc
            )
        )
        assertFalse(
            UpdateRepository.isSameLocalDay(
                at(utc, 2025, 12, 16, 12, 0),
                at(utc, 2026, 12, 16, 12, 0),
                utc
            )
        )
    }

    @Test
    fun testIsSameLocalDay_respectsLocalTimeZone() {
        val utc = TimeZone.getTimeZone("UTC")
        val shanghai = TimeZone.getTimeZone("Asia/Shanghai")
        val t1 = at(utc, 2026, 12, 16, 15, 0) // 23:00 in Asia/Shanghai (Dec 16)
        val t2 = at(utc, 2026, 12, 16, 16, 30) // 00:30 in Asia/Shanghai (Dec 17)
        assertTrue(UpdateRepository.isSameLocalDay(t1, t2, utc))
        assertFalse(UpdateRepository.isSameLocalDay(t1, t2, shanghai))
    }
}
