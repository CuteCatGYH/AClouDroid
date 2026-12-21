package app.acloudroid.qwq.feature.local.ui

import app.acloudroid.qwq.feature.local.data.LocalAlbum
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalAlbumsFilterTest {

    private val sampleAlbums = listOf(
        LocalAlbum(bucketId = "b1", name = "Camera", coverUri = null, itemCount = 120, isBackupEnabled = true),
        LocalAlbum(bucketId = "b2", name = "Screenshots", coverUri = null, itemCount = 45, isBackupEnabled = false),
        LocalAlbum(bucketId = "b3", name = "微信图片", coverUri = null, itemCount = 300, isBackupEnabled = true),
        LocalAlbum(bucketId = "b4", name = "Download", coverUri = null, itemCount = 12, isBackupEnabled = false)
    )

    @Test
    fun `empty query and onlyEnabled false returns all albums`() {
        val result = filterLocalAlbums(sampleAlbums, query = "", onlyEnabled = false)
        assertEquals(listOf("b1", "b2", "b3", "b4"), result.map { it.bucketId })
    }

    @Test
    fun `onlyEnabled true filters out disabled albums`() {
        val result = filterLocalAlbums(sampleAlbums, query = "", onlyEnabled = true)
        assertEquals(listOf("b1", "b3"), result.map { it.bucketId })
    }

    @Test
    fun `query matches album name case insensitively and trims whitespace`() {
        val result = filterLocalAlbums(sampleAlbums, query = "  cam ", onlyEnabled = false)
        assertEquals(listOf("b1"), result.map { it.bucketId })
    }

    @Test
    fun `query and onlyEnabled combine cleanly`() {
        val disabledMatch = filterLocalAlbums(sampleAlbums, query = "screen", onlyEnabled = true)
        assertEquals(emptyList<String>(), disabledMatch.map { it.bucketId })

        val enabledMatch = filterLocalAlbums(sampleAlbums, query = "微信", onlyEnabled = true)
        assertEquals(listOf("b3"), enabledMatch.map { it.bucketId })
    }
}
