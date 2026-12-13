package app.acloudroid.qwq.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PickerQueryHelperTest {

    private val testZone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun `parseMimeFilter classifies null, wildcard, image, video, and exact subtypes`() {
        assertTrue(PickerQueryHelper.parseMimeFilter(null).isUnfiltered)
        assertTrue(PickerQueryHelper.parseMimeFilter(emptyArray()).isUnfiltered)
        assertTrue(PickerQueryHelper.parseMimeFilter(arrayOf("*/*")).isUnfiltered)

        val imagesOnly = PickerQueryHelper.parseMimeFilter(arrayOf("image/*"))
        assertEquals(PickerMediaFilter.IMAGES, imagesOnly.sqlFilter)
        assertTrue(imagesOnly.allowAnyImage)
        assertFalse(imagesOnly.hasExactConstraints)
        assertTrue(imagesOnly.matches("image/jpeg"))
        assertFalse(imagesOnly.matches("video/mp4"))

        val videosOnly = PickerQueryHelper.parseMimeFilter(arrayOf("VIDEO/*"))
        assertEquals(PickerMediaFilter.VIDEOS, videosOnly.sqlFilter)
        assertTrue(videosOnly.allowAnyVideo)
        assertFalse(videosOnly.hasExactConstraints)
        assertTrue(videosOnly.matches("video/quicktime"))
        assertFalse(videosOnly.matches("image/png"))

        val both = PickerQueryHelper.parseMimeFilter(arrayOf("image/*", "video/*"))
        assertEquals(PickerMediaFilter.ALL, both.sqlFilter)
        assertFalse(both.hasExactConstraints)
        assertTrue(both.matches("image/jpeg"))
        assertTrue(both.matches("video/mp4"))

        val pngOnly = PickerQueryHelper.parseMimeFilter(arrayOf("image/png"))
        assertEquals(PickerMediaFilter.IMAGES, pngOnly.sqlFilter)
        assertTrue(pngOnly.hasExactConstraints)
        assertTrue(pngOnly.matches("image/png"))
        assertFalse(pngOnly.matches("image/jpeg"))

        val redundantWildcard = PickerQueryHelper.parseMimeFilter(arrayOf("image/*", "image/png"))
        assertEquals(PickerMediaFilter.IMAGES, redundantWildcard.sqlFilter)
        assertFalse(redundantWildcard.hasExactConstraints)
        assertTrue(redundantWildcard.matches("image/jpeg"))
    }

    @Test
    fun `parseSearchQuery detects smart keywords, date windows, and fallback text`() {
        assertEquals(
            ParsedPickerSearch.MediaSetShortcut(PickerQueryHelper.SET_FAVORITE),
            PickerQueryHelper.parseSearchQuery(" 已收藏 ", testZone)
        )
        assertEquals(
            ParsedPickerSearch.MediaSetShortcut(PickerQueryHelper.SET_FAVORITE),
            PickerQueryHelper.parseSearchQuery("Favorites", testZone)
        )
        assertEquals(
            ParsedPickerSearch.MediaSetShortcut(PickerQueryHelper.SET_VIDEO),
            PickerQueryHelper.parseSearchQuery("视频", testZone)
        )
        assertEquals(
            ParsedPickerSearch.MediaSetShortcut(PickerQueryHelper.SET_LIVE),
            PickerQueryHelper.parseSearchQuery("Live Photos", testZone)
        )
        assertEquals(
            ParsedPickerSearch.MediaSetShortcut("__SMART_DEPTH__"),
            PickerQueryHelper.parseSearchQuery("人像", testZone)
        )
        assertEquals(
            ParsedPickerSearch.MediaSetShortcut("__SMART_SCREENSHOT__"),
            PickerQueryHelper.parseSearchQuery("截屏", testZone)
        )

        val yearParsed = PickerQueryHelper.parseSearchQuery("2025年", testZone)
        assertTrue(yearParsed is ParsedPickerSearch.DateQuery)
        yearParsed as ParsedPickerSearch.DateQuery
        assertEquals("2025", yearParsed.range.displayLabel)
        assertEquals(
            LocalDate.of(2025, 1, 1).atStartOfDay(testZone).toInstant().toEpochMilli(),
            yearParsed.range.startMs
        )
        assertEquals(
            LocalDate.of(2026, 1, 1).atStartOfDay(testZone).toInstant().toEpochMilli(),
            yearParsed.range.endMs
        )

        val monthParsed = PickerQueryHelper.parseSearchQuery("2025年5月", testZone)
        assertTrue(monthParsed is ParsedPickerSearch.DateQuery)
        monthParsed as ParsedPickerSearch.DateQuery
        assertEquals("2025-05", monthParsed.range.displayLabel)
        assertEquals(
            LocalDate.of(2025, 5, 1).atStartOfDay(testZone).toInstant().toEpochMilli(),
            monthParsed.range.startMs
        )
        assertEquals(
            LocalDate.of(2025, 6, 1).atStartOfDay(testZone).toInstant().toEpochMilli(),
            monthParsed.range.endMs
        )

        val dayParsed = PickerQueryHelper.parseSearchQuery("2025/10/03", testZone)
        assertTrue(dayParsed is ParsedPickerSearch.DateQuery)
        dayParsed as ParsedPickerSearch.DateQuery
        assertEquals("2025-10-03", dayParsed.range.displayLabel)

        assertNull(PickerQueryHelper.parseDateRange("2025-13", testZone))

        assertEquals(
            ParsedPickerSearch.TextQuery("IMG_8077"),
            PickerQueryHelper.parseSearchQuery("  IMG_8077 ", testZone)
        )
    }

    @Test
    fun `resolveSetTarget routes albums, smart albums, people, memories, and date ranges`() {
        assertEquals(ResolvedSetTarget.Favorite, PickerQueryHelper.resolveSetTarget(PickerQueryHelper.SET_FAVORITE))
        assertEquals(ResolvedSetTarget.Video, PickerQueryHelper.resolveSetTarget(PickerQueryHelper.SET_VIDEO))
        assertEquals(ResolvedSetTarget.Live, PickerQueryHelper.resolveSetTarget(PickerQueryHelper.SET_LIVE))
        assertEquals(
            ResolvedSetTarget.AlbumOrSmart("__SMART_DEPTH__"),
            PickerQueryHelper.resolveSetTarget("__SMART_DEPTH__")
        )
        assertEquals(
            ResolvedSetTarget.AlbumOrSmart("album-uuid-1"),
            PickerQueryHelper.resolveSetTarget("album-uuid-1")
        )
        assertEquals(
            ResolvedSetTarget.Person("person-uuid-2"),
            PickerQueryHelper.resolveSetTarget(PickerQueryHelper.personSetId("person-uuid-2"))
        )
        assertEquals(
            ResolvedSetTarget.Memory("mem-uuid-3"),
            PickerQueryHelper.resolveSetTarget(PickerQueryHelper.memorySetId("mem-uuid-3"))
        )
        assertEquals(
            ResolvedSetTarget.DateWindow(1000L, 2000L),
            PickerQueryHelper.resolveSetTarget(PickerQueryHelper.dateSetId(1000L, 2000L))
        )
    }

    @Test
    fun `keyset and offset token round-trip and tolerate malformed inputs`() {
        val tok = PickerQueryHelper.encodeKeysetToken(1734000000000L, "Asset-ABC_123")
        assertEquals(1734000000000L to "Asset-ABC_123", PickerQueryHelper.parseKeysetToken(tok))
        assertNull(PickerQueryHelper.parseKeysetToken(null))
        assertNull(PickerQueryHelper.parseKeysetToken("42"))
        assertNull(PickerQueryHelper.parseKeysetToken(":onlyId"))
        assertNull(PickerQueryHelper.parseKeysetToken("123:"))

        val offTok = PickerQueryHelper.encodeOffsetToken(25)
        assertEquals(25, PickerQueryHelper.parseOffsetToken(offTok))
        assertEquals(0, PickerQueryHelper.parseOffsetToken("offset:-5"))
        assertEquals(0, PickerQueryHelper.parseOffsetToken(null))
    }
}
