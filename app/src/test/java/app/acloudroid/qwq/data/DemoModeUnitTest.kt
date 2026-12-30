package app.acloudroid.qwq.data

import app.acloudroid.qwq.data.demo.DemoMediaExtractor
import app.acloudroid.qwq.data.demo.DemoModeSeeder
import app.acloudroid.qwq.feature.photos.data.PhotoExifParser
import app.acloudroid.qwq.feature.photos.data.image.ICloudPhotoInterceptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DemoModeUnitTest {

    @Test
    fun demoStorageSnapshot_hasValidTotalsAndFamilyBreakdown() {
        val snapZh = DemoModeSeeder.buildDemoStorageSnapshot(isZh = true)
        val snapEn = DemoModeSeeder.buildDemoStorageSnapshot(isZh = false)

        assertEquals(200L * 1_073_741_824L, snapZh.totalBytes)
        assertTrue(snapZh.usedBytes in 1 until snapZh.totalBytes)
        assertTrue(snapZh.availableBytes > 0L)
        assertEquals(5, snapZh.mediaCategories.size)
        assertNotNull(snapZh.familyStorage)
        assertEquals(2, snapZh.familyStorage!!.members.size)
        assertEquals(
            snapZh.personalUsedBytes + snapZh.familyStorage!!.usageInBytes,
            snapZh.usedBytes
        )
        assertEquals("Photos", snapEn.mediaCategories.first().displayLabel)
    }

    @Test
    fun buildExifJson_parsesCleanlyWithPhotoExifParser() {
        val raw = DemoModeSeeder.buildExifJson(
            cameraMake = "samsung",
            cameraModel = "Galaxy Z Fold8 Ultra",
            fNumber = 2.4,
            exposureTime = 0.01,
            iso = 25,
            focalLength = 7.0,
            dateTimeOriginal = "2026:12:23 15:54:15",
            pixelWidth = 1200,
            pixelHeight = 1600,
            lat = 37.5011,
            lon = 122.1228,
        )
        val parsed = PhotoExifParser.parse(raw)
        assertNotNull(parsed)
        assertTrue(parsed!!.hasMetadata)
        assertEquals("samsung", parsed.cameraMake)
        assertEquals("Galaxy Z Fold8 Ultra", parsed.cameraModel)
        assertEquals(25, parsed.iso)
        assertNotNull(parsed.gps)
        assertEquals(37.5011, parsed.gps!!.latitude, 0.0001)
        assertEquals(122.1228, parsed.gps!!.longitude, 0.0001)
    }

    @Test
    fun yearMonthFromEpoch_computesExpectedBuckets() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 23, 15, 54, 15)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals(202612, DemoModeSeeder.yearMonthFromEpoch(cal.timeInMillis, tz))
    }

    @Test
    fun localFileUrl_detectionShortCircuitsOnlyLocalFiles() {
        assertTrue(ICloudPhotoInterceptor.isLocalFileUrl("file:///data/user/0/app/cache/demo_media/photo.jpg"))
        assertTrue(ICloudPhotoInterceptor.isLocalFileUrl("FILE:///tmp/test.jpg"))
        assertFalse(ICloudPhotoInterceptor.isLocalFileUrl("https://cvws.icloud-content.com.cn/p/abc"))
        assertFalse(ICloudPhotoInterceptor.isLocalFileUrl(""))
        assertFalse(ICloudPhotoInterceptor.isLocalFileUrl(null))
    }

    @Test
    fun demoAssetManifest_containsLivePhotoAndVideoPairs() {
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("live_14_weihai_seagulls.jpg"))
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("live_14_weihai_seagulls.mp4"))
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("video_15_hemu_poster.jpg"))
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("video_15_hemu.mp4"))
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("photo_16_harbin_villas.jpg"))
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("photo_17_harbin_ice.jpg"))
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("video_18_ili_flock.mp4"))
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("video_19_qingdao_flight.mp4"))
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("video_20_sheep_closeup.mp4"))
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("avatar_pet_seagull.jpg"))
        assertTrue(DemoMediaExtractor.ASSET_FILES.contains("avatar_pet_sheep.jpg"))
        assertEquals(27, DemoMediaExtractor.ASSET_FILES.size)
    }
}
