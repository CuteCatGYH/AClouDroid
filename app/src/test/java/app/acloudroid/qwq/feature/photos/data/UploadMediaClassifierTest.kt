package app.acloudroid.qwq.feature.photos.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadMediaClassifierTest {

    @Test
    fun resolveItemTypeUti_mapsRawVideosAndImagesAccurately() {
        assertEquals("com.adobe.raw-image", UploadMediaClassifier.resolveItemTypeUti("image/x-adobe-dng", "DJI_0001.DNG"))
        assertEquals("com.adobe.raw-image", UploadMediaClassifier.resolveItemTypeUti("application/octet-stream", "photo.dng"))
        assertEquals("com.sony.arw-raw-image", UploadMediaClassifier.resolveItemTypeUti("image/x-sony-arw", "DSC001.ARW"))
        assertEquals("com.canon.cr3-raw-image", UploadMediaClassifier.resolveItemTypeUti("image/x-canon-cr3", "IMG_001.CR3"))
        assertEquals("com.nikon.raw-image", UploadMediaClassifier.resolveItemTypeUti("image/x-nikon-nef", "DSC_001.NEF"))
        assertEquals("public.png", UploadMediaClassifier.resolveItemTypeUti("image/png", "Screenshot_1.png"))
        assertEquals("public.heic", UploadMediaClassifier.resolveItemTypeUti("image/heic", "IMG_1.HEIC"))
        assertEquals("com.apple.quicktime-movie", UploadMediaClassifier.resolveItemTypeUti("video/quicktime", "IMG_1.MOV"))
        assertEquals("public.mpeg-4", UploadMediaClassifier.resolveItemTypeUti("video/mp4", "VID_1.mp4"))
    }

    @Test
    fun classify_screenshots_recognizedByFolderOrFilenameAndNotMisclassifiedAsPanorama() {
        // Wide Android screenshot (2003x865, aspect 2.31) must be Screenshot (v2=3), NEVER Panorama (1)!
        val wideShot = UploadMediaClassifier.classify(
            isVideo = false,
            isLivePhoto = false,
            filename = "Screenshot_20261209_144728_KernelSU.png",
            relativePath = "DCIM/Screenshots/",
            width = 2003,
            height = 865
        )
        assertEquals(0, wideShot.assetSubtype)
        assertEquals(UploadMediaClassifier.SUBTYPE_V2_SCREENSHOT, wideShot.assetSubtypeV2)
        assertTrue(wideShot.isScreenshot)

        val sharedShot = UploadMediaClassifier.classify(
            isVideo = false,
            isLivePhoto = false,
            filename = "Screenshot_20261210_140431_Google Play Store.png",
            relativePath = null,
            cameraMake = null,
            cameraModel = null
        )
        assertEquals(UploadMediaClassifier.SUBTYPE_V2_SCREENSHOT, sharedShot.assetSubtypeV2)
        assertTrue(sharedShot.isScreenshot)

        // Regular camera photo in DCIM/Camera must NOT be marked as screenshot
        val cameraPhoto = UploadMediaClassifier.classify(
            isVideo = false,
            isLivePhoto = false,
            filename = "IMG_20261210_120000.jpg",
            relativePath = "DCIM/Camera/",
            cameraMake = "Xiaomi",
            cameraModel = "Xiaomi Pad 5"
        )
        assertEquals(0, cameraPhoto.assetSubtype)
        assertEquals(0, cameraPhoto.assetSubtypeV2)
        assertFalse(cameraPhoto.isScreenshot)
    }

    @Test
    fun classify_screenRecordingsSlomoTimelapseAndPanorama() {
        val screenRec = UploadMediaClassifier.classify(
            isVideo = true,
            isLivePhoto = false,
            filename = "Screenrecorder-2026-12-10-15-00-00.mp4",
            relativePath = "DCIM/ScreenRecorder/",
            videoFrameRate = 60.0
        )
        assertEquals(0, screenRec.assetSubtype)
        assertEquals(UploadMediaClassifier.SUBTYPE_V2_SCREEN_RECORDING, screenRec.assetSubtypeV2)

        val slomo = UploadMediaClassifier.classify(
            isVideo = true,
            isLivePhoto = false,
            filename = "VID_20261210_120fps.mp4",
            relativePath = "DCIM/Camera/",
            videoFrameRate = 120.0
        )
        assertEquals(UploadMediaClassifier.SUBTYPE_SLOMO, slomo.assetSubtype)
        assertEquals(UploadMediaClassifier.SUBTYPE_SLOMO, slomo.assetSubtypeV2)

        val timelapse = UploadMediaClassifier.classify(
            isVideo = true,
            isLivePhoto = false,
            filename = "20261210_Hyperlapse_01.mp4",
            relativePath = "DCIM/Camera/",
            videoFrameRate = 30.0
        )
        assertEquals(UploadMediaClassifier.SUBTYPE_TIMELAPSE, timelapse.assetSubtype)
        assertEquals(UploadMediaClassifier.SUBTYPE_TIMELAPSE, timelapse.assetSubtypeV2)

        val pano = UploadMediaClassifier.classify(
            isVideo = false,
            isLivePhoto = false,
            filename = "PANO_20261210_120000.jpg",
            relativePath = "DCIM/Camera/",
            width = 9000,
            height = 3000,
            cameraMake = "samsung",
            cameraModel = "Galaxy Z Fold8 Ultra"
        )
        assertEquals(UploadMediaClassifier.SUBTYPE_PANORAMA, pano.assetSubtype)
        assertEquals(UploadMediaClassifier.SUBTYPE_PANORAMA, pano.assetSubtypeV2)

        val gpano = UploadMediaClassifier.classify(
            isVideo = false,
            isLivePhoto = false,
            filename = "IMG_20261210_120000.jpg",
            relativePath = "DCIM/Camera/",
            hasGpanoXmp = true
        )
        assertEquals(UploadMediaClassifier.SUBTYPE_PANORAMA, gpano.assetSubtype)
        assertEquals(UploadMediaClassifier.SUBTYPE_PANORAMA, gpano.assetSubtypeV2)
    }
}
