package app.acloudroid.qwq.feature.photos.ui

import app.acloudroid.qwq.feature.photos.data.PhotoSearchMediaTypeFilter
import app.acloudroid.qwq.feature.photos.data.SmartAlbumType
import app.acloudroid.qwq.feature.photos.data.db.AlbumWithStats
import app.acloudroid.qwq.feature.photos.data.db.MemoryWithCover
import app.acloudroid.qwq.feature.photos.data.db.PersonWithStats
import app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMemoryEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InAppSearchSuggestionsTest {

    private val sampleSmartCounts = mapOf(
        SmartAlbumType.FAVORITE to 12,
        SmartAlbumType.LIVE to 500,
        SmartAlbumType.VIDEO to 200,
        SmartAlbumType.DEPTH to 8,
        SmartAlbumType.SCREENSHOT to 40,
        SmartAlbumType.PANORAMA to 4,
        SmartAlbumType.SLOMO to 3,
        SmartAlbumType.TIMELAPSE to 0
    )

    private val sampleAlbums = listOf(
        AlbumWithStats(
            album = PhotoAlbumEntity(id = "a1", name = "DJI Album", albumType = 0),
            itemCount = 24,
            resolvedCoverMasterId = "m1",
            resolvedCoverThumbUrl = null,
            resolvedCoverUrlFetchedAt = 0L,
            resolvedCoverSessionGen = 0
        ),
        AlbumWithStats(
            album = PhotoAlbumEntity(id = "f1", name = "Folder", albumType = 3),
            itemCount = 0,
            resolvedCoverMasterId = null,
            resolvedCoverThumbUrl = null,
            resolvedCoverUrlFetchedAt = 0L,
            resolvedCoverSessionGen = 0
        ),
        AlbumWithStats(
            album = PhotoAlbumEntity(id = "a2", name = "Empty Album", albumType = 0),
            itemCount = 0,
            resolvedCoverMasterId = null,
            resolvedCoverThumbUrl = null,
            resolvedCoverUrlFetchedAt = 0L,
            resolvedCoverSessionGen = 0
        )
    )

    private val samplePeople = listOf(
        PersonWithStats(PhotoPersonEntity(id = "p1", displayName = "姥娘", fullName = ""), photoCount = 12),
        PersonWithStats(PhotoPersonEntity(id = "p2", displayName = "土豆", fullName = "", detectionType = 2), photoCount = 2)
    )

    private val sampleMemories = listOf(
        MemoryWithCover(
            memory = PhotoMemoryEntity(id = "mem1", title = "土豆", subtitle = "2024"),
            resolvedCoverMasterId = "cm1",
            resolvedCoverThumbUrl = null,
            resolvedCoverUrlFetchedAt = 0L,
            resolvedCoverSessionGen = 0
        ),
        MemoryWithCover(
            memory = PhotoMemoryEntity(id = "mem2", title = "渭南市与西安市", subtitle = "2024年秋"),
            resolvedCoverMasterId = "cm2",
            resolvedCoverThumbUrl = null,
            resolvedCoverUrlFetchedAt = 0L,
            resolvedCoverSessionGen = 0
        )
    )

    private fun labelFor(type: SmartAlbumType): String = when (type) {
        SmartAlbumType.FAVORITE -> "已收藏"
        SmartAlbumType.LIVE -> "实况照片"
        SmartAlbumType.VIDEO -> "视频"
        SmartAlbumType.DEPTH -> "人像"
        SmartAlbumType.SCREENSHOT -> "截屏"
        SmartAlbumType.PANORAMA -> "全景照片"
        SmartAlbumType.SLOMO -> "慢动作"
        SmartAlbumType.TIMELAPSE -> "延时摄影"
        else -> type.name
    }

    @Test
    fun zeroPrefixShowsActiveSmartCategoriesPeopleMemoriesAndNonEmptyUserAlbums() {
        val result = buildInAppSearchSuggestions(
            rawQuery = "",
            typeFilter = PhotoSearchMediaTypeFilter.ALL,
            smartCounts = sampleSmartCounts,
            smartLabelProvider = ::labelFor,
            albumsWithStats = sampleAlbums,
            verifiedPeople = samplePeople,
            memoriesWithCover = sampleMemories
        )

        assertNull(result.dateRange)
        assertTrue(SmartAlbumType.FAVORITE in result.smartAlbums)
        assertTrue(SmartAlbumType.TIMELAPSE !in result.smartAlbums)
        assertEquals(listOf("p1", "p2"), result.people.map { it.person.id })
        assertEquals(listOf("mem1", "mem2"), result.memories.map { it.memory.id })
        assertEquals(listOf("a1"), result.albums.map { it.album.id })
    }

    @Test
    fun videoFilterHidesPeopleAndPhotoOnlySmartCategories() {
        val result = buildInAppSearchSuggestions(
            rawQuery = "",
            typeFilter = PhotoSearchMediaTypeFilter.VIDEOS,
            smartCounts = sampleSmartCounts,
            smartLabelProvider = ::labelFor,
            albumsWithStats = sampleAlbums,
            verifiedPeople = samplePeople,
            memoriesWithCover = sampleMemories
        )

        assertTrue(result.people.isEmpty())
        assertTrue(SmartAlbumType.LIVE !in result.smartAlbums)
        assertTrue(SmartAlbumType.DEPTH !in result.smartAlbums)
        assertTrue(SmartAlbumType.VIDEO in result.smartAlbums)
    }

    @Test
    fun textAndDateQueryFilterSuggestionsAccurately() {
        val dateRes = buildInAppSearchSuggestions(
            rawQuery = "2024",
            typeFilter = PhotoSearchMediaTypeFilter.ALL,
            smartCounts = sampleSmartCounts,
            smartLabelProvider = ::labelFor,
            albumsWithStats = sampleAlbums,
            verifiedPeople = samplePeople,
            memoriesWithCover = sampleMemories
        )
        assertNotNull(dateRes.dateRange)
        assertEquals("2024", dateRes.dateRange?.displayLabel)
        assertEquals(listOf("mem1", "mem2"), dateRes.memories.map { it.memory.id })

        val petRes = buildInAppSearchSuggestions(
            rawQuery = "土豆",
            typeFilter = PhotoSearchMediaTypeFilter.ALL,
            smartCounts = sampleSmartCounts,
            smartLabelProvider = ::labelFor,
            albumsWithStats = sampleAlbums,
            verifiedPeople = samplePeople,
            memoriesWithCover = sampleMemories
        )
        assertEquals(listOf("p2"), petRes.people.map { it.person.id })
        assertEquals(listOf("mem1"), petRes.memories.map { it.memory.id })
        assertTrue(petRes.albums.isEmpty())
    }

    @Test
    fun ocrTextFilterSuppressesNonOcrCollectionSuggestions() {
        val result = buildInAppSearchSuggestions(
            rawQuery = "2024",
            typeFilter = PhotoSearchMediaTypeFilter.OCR_TEXT,
            smartCounts = sampleSmartCounts,
            smartLabelProvider = ::labelFor,
            albumsWithStats = sampleAlbums,
            verifiedPeople = samplePeople,
            memoriesWithCover = sampleMemories
        )

        assertNull(result.dateRange)
        assertTrue(result.smartAlbums.isEmpty())
        assertTrue(result.people.isEmpty())
        assertTrue(result.memories.isEmpty())
        assertTrue(result.albums.isEmpty())
    }
}
