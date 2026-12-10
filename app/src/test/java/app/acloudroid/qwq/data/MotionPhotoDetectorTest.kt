package app.acloudroid.qwq.data

import app.acloudroid.qwq.feature.photos.data.MotionPhotoDetector
import app.acloudroid.qwq.feature.photos.data.MotionPhotoFormat
import app.acloudroid.qwq.feature.photos.data.MotionPhotoPackMode
import app.acloudroid.qwq.feature.photos.data.MotionPhotoPacker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class MotionPhotoDetectorTest {

    @Test
    fun parseXmpString_standardGCameraMotionPhoto_returnsValidOffset() {
        val xmp = """
            <?xpacket begin="﻿" id="W5M0MpCehiHzreSzNTczkc9d"?>
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description rdf:about=""
                xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                GCamera:MotionPhoto="1"
                GCamera:MicroVideoOffset="3500000"
                GCamera:MicroVideoPresentationTimestampUs="1500000"/>
             </rdf:RDF>
            </x:xmpmeta>
            <?xpacket end="w"?>
        """.trimIndent()

        val fileSize = 10_000_000L
        val result = MotionPhotoDetector.parseXmpString(xmp, fileSize)

        assertTrue(result.isMotionPhoto)
        assertEquals(6_500_000L, result.videoOffset)
        assertEquals(3_500_000L, result.videoSize)
        assertEquals(1_500_000L, result.presentationTimestampUs)
    }

    @Test
    fun parseXmpString_noMotionPhotoFlag_returnsFalse() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description rdf:about=""
                xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                GCamera:MotionPhoto="0"
                GCamera:MicroVideoOffset="3500000"/>
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val fileSize = 10_000_000L
        val result = MotionPhotoDetector.parseXmpString(xmp, fileSize)

        assertFalse(result.isMotionPhoto)
        assertEquals(0L, result.videoOffset)
        assertEquals(0L, result.videoSize)
    }

    @Test
    fun parseXmpString_containerItemFormat_returnsValidOffset() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description rdf:about="" xmlns:Container="http://ns.google.com/photos/1.0/container/">
               <Container:Directory>
                <rdf:Seq>
                 <rdf:li><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0"/></rdf:li>
                 <rdf:li><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="2500000" Item:Padding="0"/></rdf:li>
                </rdf:Seq>
               </Container:Directory>
              </rdf:Description>
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val fileSize = 10_000_000L
        val result = MotionPhotoDetector.parseXmpString(xmp, fileSize)

        assertTrue(result.isMotionPhoto)
        assertEquals(7_500_000L, result.videoOffset)
        assertEquals(2_500_000L, result.videoSize)
    }

    @Test
    fun parseXmpString_containerItemFormatWithPadding_includesPaddingInVideoSize() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description rdf:about="" xmlns:Container="http://ns.google.com/photos/1.0/container/">
               <Container:Directory>
                <rdf:Seq>
                 <rdf:li><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0"/></rdf:li>
                 <rdf:li><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="2000000" Item:Padding="500000"/></rdf:li>
                </rdf:Seq>
               </Container:Directory>
              </rdf:Description>
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val fileSize = 10_000_000L
        val result = MotionPhotoDetector.parseXmpString(xmp, fileSize)

        assertTrue(result.isMotionPhoto)
        assertEquals(7_500_000L, result.videoOffset)
        assertEquals(2_500_000L, result.videoSize)
    }

    @Test
    fun parseXmpString_offsetExceedsFileSize_returnsFalse() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description rdf:about=""
                xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                GCamera:MotionPhoto="1"
                GCamera:MicroVideoOffset="15000000"/>
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val fileSize = 10_000_000L
        val result = MotionPhotoDetector.parseXmpString(xmp, fileSize)

        assertFalse(result.isMotionPhoto)
    }

    @Test
    fun parseXmpString_samsungMultilineHeic_returnsValidOffset() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Adobe XMP Core Test.SNAPSHOT">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                    xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
                    xmlns:Container="http://ns.google.com/photos/1.0/container/"
                    xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
                    xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                  hdrgm:Version="1.0"
                  GCamera:MotionPhoto="1"
                  GCamera:MotionPhotoVersion="1"
                  GCamera:MotionPhotoPresentationTimestampUs="1466901">
                  <Container:Directory>
                    <rdf:Seq>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item
                          Item:Semantic="Primary"
                          Item:Mime="image/heic"
                          Item:Padding="8"/>
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item
                          Item:Semantic="GainMap"
                          Item:Mime="image/heic"
                          Item:Length="0"/>
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item
                          Item:Mime="video/mp4"
                          Item:Semantic="MotionPhoto"
                          Item:Length="5096414"
                          Item:Padding="0"/>
                      </rdf:li>
                    </rdf:Seq>
                  </Container:Directory>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val fileSize = 5561654L
        val result = MotionPhotoDetector.parseXmpString(xmp, fileSize)

        assertTrue(result.isMotionPhoto)
        assertEquals(465240L, result.videoOffset)
        assertEquals(5096414L, result.videoSize)
    }

    @Test
    fun extractXmpFromBytes_scansHeicDirectXml_returnsXmpString() {
        val xmpPayload = "<x:xmpmeta>hello xmp</x:xmpmeta>"
        val dummyBytes = "some_heic_prefix".toByteArray() + xmpPayload.toByteArray() + "some_heic_suffix".toByteArray()

        val extracted = MotionPhotoDetector.extractXmpFromBytes(dummyBytes)
        assertEquals("<x:xmpmeta>hello xmp</x:xmpmeta>", extracted)
    }

    @Test
    fun parseXmpString_xiaomiPad5MicroVideoV1_returnsValidOffsetAndTimestamp() {
        // Exact XMP payload captured from Xiaomi Pad 5 HyperOS 3 MVIMG_20261210_221252.jpg
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Adobe XMP Core 5.1.0-jc003">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                    xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                  GCamera:MicroVideoVersion="1"
                  GCamera:MicroVideo="1"
                  GCamera:MicroVideoOffset="5143416"
                  GCamera:MicroVideoPresentationTimestampUs="1237362"/>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val fileSize = 9_364_209L
        val result = MotionPhotoDetector.parseXmpString(xmp, fileSize)

        assertTrue(result.isMotionPhoto)
        assertEquals(4_220_793L, result.videoOffset)
        assertEquals(5_143_416L, result.videoSize)
        assertEquals(1_237_362L, result.presentationTimestampUs)
        assertEquals(MotionPhotoFormat.XIAOMI_MICRO_VIDEO, result.format)
    }

    @Test
    fun parseXmpString_xiaomiMiCameraNamespace_returnsValidOffset() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                    xmlns:MiCamera="http://ns.xiaomi.com/photos/1.0/camera/"
                    MiCamera:MicroVideo="1"
                    MiCamera:MicroVideoVersion="1"
                    MiCamera:MicroVideoOffset="2345678"
                    MiCamera:MicroVideoPresentationTimestampUs="850000"/>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val result = MotionPhotoDetector.parseXmpString(xmp, 6_000_000L)

        assertTrue(result.isMotionPhoto)
        assertEquals(3_654_322L, result.videoOffset)
        assertEquals(2_345_678L, result.videoSize)
        assertEquals(850_000L, result.presentationTimestampUs)
        assertEquals(MotionPhotoFormat.XIAOMI_MICRO_VIDEO, result.format)
    }

    @Test
    fun parseXmpString_xmlChildElementSyntax_returnsValidOffset() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about="" xmlns:GCamera="http://ns.google.com/photos/1.0/camera/">
                  <GCamera:MicroVideo>1</GCamera:MicroVideo>
                  <GCamera:MicroVideoOffset>1234567</GCamera:MicroVideoOffset>
                  <GCamera:MicroVideoPresentationTimestampUs>-1</GCamera:MicroVideoPresentationTimestampUs>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val result = MotionPhotoDetector.parseXmpString(xmp, 5_000_000L)

        assertTrue(result.isMotionPhoto)
        assertEquals(3_765_433L, result.videoOffset)
        assertEquals(1_234_567L, result.videoSize)
        assertEquals(0L, result.presentationTimestampUs)
    }

    @Test
    fun parseXmpString_containerWithTrailingGainMap_excludesTrailingBytesFromVideoSize() {
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                    xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                    xmlns:Container="http://ns.google.com/photos/1.0/container/"
                    xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
                    GCamera:MotionPhoto="1"
                    GCamera:MotionPhotoPresentationTimestampUs="900000">
                  <Container:Directory>
                    <rdf:Seq>
                      <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary"/></rdf:li>
                      <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="2000000" Item:Padding="0"/></rdf:li>
                      <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="GainMap" Item:Length="50000"/></rdf:li>
                    </rdf:Seq>
                  </Container:Directory>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val result = MotionPhotoDetector.parseXmpString(xmp, 10_000_000L)

        assertTrue(result.isMotionPhoto)
        assertEquals(7_950_000L, result.videoOffset)
        assertEquals(2_000_000L, result.videoSize)
        assertEquals(900_000L, result.presentationTimestampUs)
        assertEquals(MotionPhotoFormat.MOTION_PHOTO_V2, result.format)
    }

    @Test
    fun detectFromBytes_multipleXmpSegments_findsMotionPhotoInSecondBlock() {
        val gainMapXmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/" hdrgm:Version="1.0"/>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val motionXmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                    GCamera:MicroVideo="1"
                    GCamera:MicroVideoOffset="3000000"/>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) +
            gainMapXmp.toByteArray() +
            byteArrayOf(0x00, 0x01, 0x02) +
            motionXmp.toByteArray()

        val result = MotionPhotoDetector.detectFromBytes(bytes, fileSize = 8_000_000L)

        assertTrue(result.isMotionPhoto)
        assertEquals(5_000_000L, result.videoOffset)
        assertEquals(3_000_000L, result.videoSize)
    }

    @Test
    fun detectFromBytes_xiaomiExif8897WithoutXmp_fallsBackToEoiFtypScan() {
        // Build a JPEG with Xiaomi EXIF 0x8897=1 (no XMP at all) followed by EOI + MP4 ftyp box.
        val minimalJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00,
            0x11, 0x22, 0x33, 0x44,
            0xFF.toByte(), 0xD9.toByte()
        )
        val jpegWith8897 = MotionPhotoPacker.injectXiaomiMicroVideoExifTag(minimalJpeg)
        assertTrue(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(jpegWith8897))

        val fakeMp4 = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte(),
            0x00, 0x00, 0x00, 0x00,
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte()
        ) + ByteArray(64) { 0x55 }

        val full = jpegWith8897 + fakeMp4
        val result = MotionPhotoDetector.detectFromBytes(full)

        assertTrue(result.isMotionPhoto)
        assertEquals(jpegWith8897.size.toLong(), result.videoOffset)
        assertEquals(fakeMp4.size.toLong(), result.videoSize)
        assertEquals(MotionPhotoFormat.XIAOMI_EXIF_FALLBACK, result.format)
    }

    @Test
    fun packAndDetectRoundTrip_bothUniversalAndXiaomiNativeModes() {
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00,
            0xAA.toByte(), 0xBB.toByte(),
            0xFF.toByte(), 0xD9.toByte()
        )
        val video = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte()
        ) + ByteArray(100) { 0x22 }

        for (mode in listOf(MotionPhotoPackMode.UNIVERSAL, MotionPhotoPackMode.XIAOMI_NATIVE)) {
            val out = ByteArrayOutputStream()
            MotionPhotoPacker.pack(jpeg, video, out, mode = mode, presentationTimestampUs = 500_000L)
            val packed = out.toByteArray()

            val detected = MotionPhotoDetector.detectFromBytes(packed)
            assertTrue("Expected mode=$mode to be detected", detected.isMotionPhoto)
            assertEquals(video.size.toLong(), detected.videoSize)
            assertEquals((packed.size - video.size).toLong(), detected.videoOffset)
            assertEquals(500_000L, detected.presentationTimestampUs)
        }
    }
}
