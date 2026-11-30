package app.acloudroid.qwq.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaProviderSizeTest {

    @Test
    fun `plain image and video use original size and clamp non-positive values to 1`() {
        assertEquals(
            2_500_000L,
            ICloudMediaProvider.reportedSizeBytesFor(
                mediaType = "IMAGE",
                filename = "IMG_0001.HEIC",
                size = 2_500_000L
            )
        )
        assertEquals(
            15_000_000L,
            ICloudMediaProvider.reportedSizeBytesFor(
                mediaType = "VIDEO",
                filename = "IMG_0002.MOV",
                size = 15_000_000L,
                videoComplUrl = "https://example.com/ignored.mov",
                videoComplSize = 1_000_000L
            )
        )
        assertEquals(
            1L,
            ICloudMediaProvider.reportedSizeBytesFor(
                mediaType = "",
                filename = "missing-size",
                size = 0L
            )
        )
    }

    @Test
    fun `cached motion file returns exact on-disk size`() {
        val reported = ICloudMediaProvider.reportedSizeBytesFor(
            mediaType = "LIVE_PHOTO",
            filename = "IMG_4814.HEIC",
            itemType = "public.heic",
            size = 1_924_548L,
            videoComplUrl = "https://example.com/compl.mov",
            videoComplSize = 4_365_364L,
            width = 4032,
            height = 3024,
            cachedMotionBytes = 7_894_368L
        )
        assertEquals(7_894_368L, reported)
    }

    @Test
    fun `uncached heic live photo exceeds packed motion photo size with or without videoComplSize`() {
        val actualPackedBytes = 7_894_368L

        val withComplSize = ICloudMediaProvider.reportedSizeBytesFor(
            mediaType = "LIVE_PHOTO",
            filename = "IMG_4814.HEIC",
            itemType = "public.heic",
            size = 1_924_548L,
            videoComplUrl = "https://example.com/compl.mov",
            videoComplSize = 4_365_364L,
            width = 4032,
            height = 3024
        )
        assertTrue(
            "Expected withComplSize=$withComplSize >= $actualPackedBytes",
            withComplSize >= actualPackedBytes
        )

        val legacyWithoutComplSize = ICloudMediaProvider.reportedSizeBytesFor(
            mediaType = "LIVE_PHOTO",
            filename = "IMG_4814.HEIC",
            itemType = "public.heic",
            size = 1_924_548L,
            videoComplUrl = "https://example.com/compl.mov",
            videoComplSize = 0L,
            width = 4032,
            height = 3024
        )
        assertTrue(
            "Expected legacyWithoutComplSize=$legacyWithoutComplSize >= $actualPackedBytes",
            legacyWithoutComplSize >= actualPackedBytes
        )
    }

    @Test
    fun `small heic live photo still reserves enough space for companion mov`() {
        val reported = ICloudMediaProvider.reportedSizeBytesFor(
            mediaType = "LIVE_PHOTO",
            filename = "IMG_DARK.HEIC",
            itemType = "public.heic",
            size = 76_035L,
            videoComplUrl = "https://example.com/compl.mov",
            videoComplSize = 0L,
            width = 4032,
            height = 3024
        )
        assertTrue(
            "Expected small HEIC Live Photo bound=$reported >= 15MB",
            reported >= 15L * 1024L * 1024L
        )
    }

    @Test
    fun `jpg live photo includes companion video and xmp overhead`() {
        val reportedWithSize = ICloudMediaProvider.reportedSizeBytesFor(
            mediaType = "LIVE_PHOTO",
            filename = "IMG_1000.JPG",
            itemType = "public.jpeg",
            size = 3_500_000L,
            videoComplUrl = "https://example.com/compl.mov",
            videoComplSize = 4_200_000L,
            width = 4032,
            height = 3024
        )
        assertTrue(reportedWithSize >= 3_500_000L + 4_200_000L + 1024L)

        val imageWithComplUrl = ICloudMediaProvider.reportedSizeBytesFor(
            mediaType = "IMAGE",
            filename = "IMG_1001.JPG",
            itemType = "public.jpeg",
            size = 2_000_000L,
            videoComplUrl = "https://example.com/compl.mov",
            videoComplSize = 0L
        )
        assertTrue(
            "Expected imageWithComplUrl=$imageWithComplUrl >= 2MB + 20MiB",
            imageWithComplUrl >= 2_000_000L + 20L * 1024L * 1024L + 8192L
        )
    }
}
