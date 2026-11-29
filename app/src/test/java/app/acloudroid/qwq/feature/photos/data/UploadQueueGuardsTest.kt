package app.acloudroid.qwq.feature.photos.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class UploadQueueGuardsTest {

    @Test
    fun `no item at FileNotFoundException is classified as SOURCE_DELETED`() {
        val err = FileNotFoundException("No item at content://media/external/video/media/4135")
        assertEquals(OpenFailureKind.SOURCE_DELETED, UploadQueueGuards.classifyOpenFailure(err))
    }

    @Test
    fun `wrapped ENOENT or No item at error is classified as SOURCE_DELETED`() {
        val wrapped = IllegalStateException(
            "open failed",
            RuntimeException("open failed: ENOENT (No such file or directory)")
        )
        assertEquals(OpenFailureKind.SOURCE_DELETED, UploadQueueGuards.classifyOpenFailure(wrapped))
    }

    @Test
    fun `SecurityException is classified as PERMISSION_DENIED`() {
        val err = SecurityException("Permission Denial: reading provider")
        assertEquals(OpenFailureKind.PERMISSION_DENIED, UploadQueueGuards.classifyOpenFailure(err))
    }

    @Test
    fun `generic IOException remains TRANSIENT`() {
        val err = IOException("temporary I/O hiccup")
        assertEquals(OpenFailureKind.TRANSIENT, UploadQueueGuards.classifyOpenFailure(err))
        assertEquals(OpenFailureKind.TRANSIENT, UploadQueueGuards.classifyOpenFailure(null))
    }

    @Test
    fun `nameSizeKey deduplicates valid name and positive size only`() {
        assertEquals("vid.mp4|1480000000", UploadQueueGuards.nameSizeKey("vid.mp4", 1_480_000_000L))
        assertNull(UploadQueueGuards.nameSizeKey("", 100L))
        assertNull(UploadQueueGuards.nameSizeKey("   ", 100L))
        assertNull(UploadQueueGuards.nameSizeKey("vid.mp4", 0L))
        assertNull(UploadQueueGuards.nameSizeKey("vid.mp4", -1L))
    }

    @Test
    fun `matchesConfirmedFingerprintKey compares exact filename and size without wildcard bugs`() {
        assertTrue(
            UploadQueueGuards.matchesConfirmedFingerprintKey(
                contentKey = "IMG_0001.jpg|12345|1700000000",
                filename = "IMG_0001.jpg",
                fileSize = 12345L
            )
        )
        // Underscore in SQL LIKE would match 'IMGx0001.jpg'; prefix matching must not.
        assertFalse(
            UploadQueueGuards.matchesConfirmedFingerprintKey(
                contentKey = "IMGx0001.jpg|12345|1700000000",
                filename = "IMG_0001.jpg",
                fileSize = 12345L
            )
        )
        assertFalse(
            UploadQueueGuards.matchesConfirmedFingerprintKey(
                contentKey = "IMG_0001.jpg|123456|1700000000",
                filename = "IMG_0001.jpg",
                fileSize = 12345L
            )
        )
    }
}
