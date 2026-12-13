package app.acloudroid.qwq.feature.photos.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class MotionPhotoPackerTest {

    @Test
    fun injectXiaomiMicroVideoExifTag_noExifPresent_createsValidExifWith8897() {
        val bareJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(),
            0xFF.toByte(), 0xDB.toByte(), 0x00, 0x04, 0x00, 0x01,
            0xFF.toByte(), 0xD9.toByte()
        )
        val patched = MotionPhotoPacker.injectXiaomiMicroVideoExifTag(bareJpeg)

        assertTrue(patched.size > bareJpeg.size)
        assertTrue(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(patched))
        // APP1 Exif must sit immediately after SOI
        assertEquals(0xFF.toByte(), patched[2])
        assertEquals(0xE1.toByte(), patched[3])
    }

    @Test
    fun injectXiaomiMicroVideoExifTag_existingBigEndianExifSubIfd_preservesExistingTagsAndAdds8897() {
        val jpeg = buildSyntheticExifJpeg(bigEndian = true, includeSubIfd = true, existing8897Value = null)
        assertFalse(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(jpeg))

        val patched = MotionPhotoPacker.injectXiaomiMicroVideoExifTag(jpeg)

        assertTrue(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(patched))
        // Verify original Make string ("Apple\0") is still intact at its original TIFF offset
        val ascii = String(patched, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("Apple"))
    }

    @Test
    fun injectXiaomiMicroVideoExifTag_existingLittleEndianExifSubIfd_preservesExistingTagsAndAdds8897() {
        val jpeg = buildSyntheticExifJpeg(bigEndian = false, includeSubIfd = true, existing8897Value = null)
        assertFalse(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(jpeg))

        val patched = MotionPhotoPacker.injectXiaomiMicroVideoExifTag(jpeg)

        assertTrue(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(patched))
        val ascii = String(patched, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("Apple"))
    }

    @Test
    fun injectXiaomiMicroVideoExifTag_ifd0WithoutSubIfd_createsSubIfdAndAdds8897() {
        val jpeg = buildSyntheticExifJpeg(bigEndian = true, includeSubIfd = false, existing8897Value = null)
        assertFalse(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(jpeg))

        val patched = MotionPhotoPacker.injectXiaomiMicroVideoExifTag(jpeg)

        assertTrue(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(patched))
    }

    @Test
    fun injectXiaomiMicroVideoExifTag_existing8897Zero_updatesInPlaceWithoutGrowingFile() {
        val jpeg = buildSyntheticExifJpeg(bigEndian = true, includeSubIfd = true, existing8897Value = 0)
        assertFalse(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(jpeg))

        val patched = MotionPhotoPacker.injectXiaomiMicroVideoExifTag(jpeg)

        assertEquals(jpeg.size, patched.size)
        assertTrue(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(patched))
    }

    @Test
    fun packUniversal_mergesExistingUltraHdrXmpIntoSingleXmpSegment() {
        val ultraHdrXmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description
                    xmlns:Container="http://ns.google.com/photos/1.0/container/"
                    xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
                    xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/"
                    hdrgm:Version="1.0">
                  <Container:Directory>
                    <rdf:Seq>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg"/>
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item Item:Semantic="GainMap" Item:Mime="image/jpeg" Item:Length="47614"/>
                      </rdf:li>
                    </rdf:Seq>
                  </Container:Directory>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val jpegWithUltraHdr = buildJpegWithXmp(
            baseJpeg = buildSyntheticExifJpeg(bigEndian = true, includeSubIfd = true, existing8897Value = null),
            xmpXml = ultraHdrXmp
        )
        val video = ByteArray(1024) { 0x33 }

        val out = ByteArrayOutputStream()
        MotionPhotoPacker.pack(jpegWithUltraHdr, video, out, mode = MotionPhotoPackMode.UNIVERSAL)
        val packed = out.toByteArray()

        // Must have EXIF immediately after SOI (ISS-087)
        assertEquals(0xFF.toByte(), packed[2])
        assertEquals(0xE1.toByte(), packed[3])
        assertEquals("Exif", String(packed, 6, 4, Charsets.ISO_8859_1))

        // Must have EXACTLY ONE XMP block (no duplicate APP1 XMP)
        val allXmp = MotionPhotoDetector.extractAllXmpStrings(packed)
        assertEquals(1, allXmp.size)
        val xmp = allXmp.single()
        assertTrue(xmp.contains("hdrgm:Version=\"1.0\""))
        assertTrue(xmp.contains("Item:Semantic=\"GainMap\""))
        assertTrue(xmp.contains("<Container:Item"))
        assertTrue(xmp.contains("Item:Semantic=\"MotionPhoto\""))
        assertTrue(xmp.contains("Item:Length=\"1024\""))
        assertTrue(xmp.contains("GCamera:MotionPhoto=\"1\""))
        assertTrue(xmp.contains("GCamera:MicroVideo=\"1\""))
        assertTrue(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(packed))
    }

    @Test
    fun packXiaomiNative_emitsPureMicroVideoV1AndExif8897WithoutMotionPhotoFlag() {
        val jpeg = buildSyntheticExifJpeg(bigEndian = true, includeSubIfd = true, existing8897Value = null)
        val video = ByteArray(2048) { 0x44 }

        val out = ByteArrayOutputStream()
        MotionPhotoPacker.pack(jpeg, video, out, mode = MotionPhotoPackMode.XIAOMI_NATIVE, presentationTimestampUs = 750_000L)
        val packed = out.toByteArray()

        assertTrue(MotionPhotoDetector.hasXiaomiMicroVideoExifTag(packed))
        val allXmp = MotionPhotoDetector.extractAllXmpStrings(packed)
        assertEquals(1, allXmp.size)
        val xmp = allXmp.single()
        assertTrue(xmp.contains("GCamera:MicroVideo=\"1\""))
        assertTrue(xmp.contains("GCamera:MicroVideoOffset=\"2048\""))
        assertTrue(xmp.contains("GCamera:MicroVideoPresentationTimestampUs=\"750000\""))
        assertFalse(xmp.contains("GCamera:MotionPhoto=\"1\""))
    }

    @Test
    fun suggestedFilename_and_isXiaomiFamilyDevice_behaveAsExpected() {
        assertEquals("IMG_1234.jpg", MotionPhotoPacker.suggestedFilename("IMG_1234.HEIC", MotionPhotoPackMode.UNIVERSAL))
        assertEquals("MVIMG_IMG_1234.jpg", MotionPhotoPacker.suggestedFilename("IMG_1234.HEIC", MotionPhotoPackMode.XIAOMI_NATIVE))
        assertEquals("MVIMG_20261210.jpg", MotionPhotoPacker.suggestedFilename("MVIMG_20261210.jpg", MotionPhotoPackMode.XIAOMI_NATIVE))

        assertTrue(MotionPhotoPacker.isXiaomiFamilyDevice("Xiaomi", "Xiaomi", null))
        assertTrue(MotionPhotoPacker.isXiaomiFamilyDevice("Xiaomi", "Redmi", "V816"))
        assertTrue(MotionPhotoPacker.isXiaomiFamilyDevice("POCO", "POCO", null))
        assertTrue(MotionPhotoPacker.isXiaomiFamilyDevice("Unknown", "Unknown", "V816"))
        assertFalse(MotionPhotoPacker.isXiaomiFamilyDevice("samsung", "samsung", null))
        assertFalse(MotionPhotoPacker.isXiaomiFamilyDevice("Google", "google", ""))
    }

    @Test
    fun isValidVideoContainer_acceptsMp4AndMov_rejectsHeicJpegAndHtml() {
        val mp4 = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte(),
            0x00, 0x00, 0x00, 0x00,
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte()
        )
        val mov = byteArrayOf(
            0x00, 0x00, 0x00, 0x14,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'q'.code.toByte(), 't'.code.toByte(), ' '.code.toByte(), ' '.code.toByte(),
            0x00, 0x00, 0x00, 0x00,
            'q'.code.toByte(), 't'.code.toByte(), ' '.code.toByte(), ' '.code.toByte()
        )
        val heicStill = byteArrayOf(
            0x00, 0x00, 0x00, 0x1C,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'h'.code.toByte(), 'e'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte(),
            0x00, 0x00, 0x00, 0x00,
            'm'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), '1'.code.toByte(),
            'h'.code.toByte(), 'e'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte(),
            't'.code.toByte(), 'm'.code.toByte(), 'a'.code.toByte(), 'p'.code.toByte()
        )
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte()) + ByteArray(20)
        val html = "<html><body>410 Gone</body></html>".toByteArray()

        assertTrue(MotionPhotoPacker.isValidVideoContainer(mp4))
        assertTrue(MotionPhotoPacker.isValidVideoContainer(mov))
        assertFalse(MotionPhotoPacker.isValidVideoContainer(heicStill))
        assertFalse(MotionPhotoPacker.isValidVideoContainer(jpeg))
        assertFalse(MotionPhotoPacker.isValidVideoContainer(html))
    }

    @Test
    fun parseExifOffsetSeconds_and_parseExifDate_honorExplicitOffset() {
        assertEquals(28800, LocalExifExtractor.parseExifOffsetSeconds("+08:00"))
        assertEquals(28800, LocalExifExtractor.parseExifOffsetSeconds("+0800"))
        assertEquals(-18000, LocalExifExtractor.parseExifOffsetSeconds("-05:00"))
        assertEquals(19800, LocalExifExtractor.parseExifOffsetSeconds("+05:30"))
        assertEquals(0, LocalExifExtractor.parseExifOffsetSeconds("Z"))
        assertEquals(null, LocalExifExtractor.parseExifOffsetSeconds("invalid"))

        // 2026:12:10 22:12:52 +08:00 == 2026-12-10T14:12:52Z == 1796911972000L
        val epochMs = LocalExifExtractor.parseExifDate("2026:12:10 22:12:52", 28800)
        assertEquals(1796911972000L, epochMs)
    }

    private fun buildJpegWithXmp(baseJpeg: ByteArray, xmpXml: String): ByteArray {
        val hdr = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.UTF_8)
        val payload = hdr + xmpXml.toByteArray(Charsets.UTF_8)
        val segLen = payload.size + 2
        val xmpSeg = byteArrayOf(
            0xFF.toByte(), 0xE1.toByte(),
            ((segLen shr 8) and 0xFF).toByte(),
            (segLen and 0xFF).toByte()
        ) + payload
        // Insert after EXIF APP1 (right before FFDB/FFDA)
        val exifLen = ((baseJpeg[4].toInt() and 0xFF) shl 8) or (baseJpeg[5].toInt() and 0xFF)
        val afterExif = 4 + exifLen
        return baseJpeg.copyOfRange(0, afterExif) + xmpSeg + baseJpeg.copyOfRange(afterExif, baseJpeg.size)
    }

    private fun buildSyntheticExifJpeg(
        bigEndian: Boolean,
        includeSubIfd: Boolean,
        existing8897Value: Int?
    ): ByteArray {
        val tiff = ByteArrayOutputStream()
        fun u16(v: Int) {
            if (bigEndian) {
                tiff.write((v shr 8) and 0xFF)
                tiff.write(v and 0xFF)
            } else {
                tiff.write(v and 0xFF)
                tiff.write((v shr 8) and 0xFF)
            }
        }
        fun u32(v: Int) {
            if (bigEndian) {
                tiff.write((v shr 24) and 0xFF)
                tiff.write((v shr 16) and 0xFF)
                tiff.write((v shr 8) and 0xFF)
                tiff.write(v and 0xFF)
            } else {
                tiff.write(v and 0xFF)
                tiff.write((v shr 8) and 0xFF)
                tiff.write((v shr 16) and 0xFF)
                tiff.write((v shr 24) and 0xFF)
            }
        }

        // Header: 8 bytes
        if (bigEndian) {
            tiff.write('M'.code); tiff.write('M'.code)
        } else {
            tiff.write('I'.code); tiff.write('I'.code)
        }
        u16(0x002A)
        u32(8) // IFD0 at offset 8

        val ifd0EntryCount = if (includeSubIfd) 2 else 1
        val makeValueOff = 8 + 2 + ifd0EntryCount * 12 + 4
        val makeBytes = "Apple\u0000".toByteArray(Charsets.US_ASCII) // 6 bytes
        val subIfdOff = makeValueOff + makeBytes.size

        u16(ifd0EntryCount)
        // Tag 0x010F Make (ASCII, count=6, offset=makeValueOff)
        u16(0x010F); u16(2); u32(6); u32(makeValueOff)
        if (includeSubIfd) {
            // Tag 0x8769 Exif SubIFD pointer
            u16(0x8769); u16(4); u32(1); u32(subIfdOff)
        }
        u32(0) // next IFD
        tiff.write(makeBytes)

        if (includeSubIfd) {
            val subCount = if (existing8897Value != null) 2 else 1
            u16(subCount)
            // Tag 0x8827 ISO (SHORT, count=1, value=100)
            u16(0x8827); u16(3); u32(1)
            if (bigEndian) {
                u16(100); u16(0)
            } else {
                u16(100); u16(0)
            }
            if (existing8897Value != null) {
                u16(0x8897); u16(1); u32(1)
                tiff.write(existing8897Value and 0xFF); tiff.write(0); tiff.write(0); tiff.write(0)
            }
            u32(0) // next IFD
        }

        val tiffBytes = tiff.toByteArray()
        val segLen = 2 + 6 + tiffBytes.size
        val out = ByteArrayOutputStream()
        out.write(0xFF); out.write(0xD8)
        out.write(0xFF); out.write(0xE1)
        out.write((segLen shr 8) and 0xFF); out.write(segLen and 0xFF)
        out.write("Exif\u0000\u0000".toByteArray(Charsets.US_ASCII))
        out.write(tiffBytes)
        out.write(byteArrayOf(0xFF.toByte(), 0xDB.toByte(), 0x00, 0x04, 0x00, 0x01))
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x04, 0x00, 0x00, 0x12, 0x34))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }
}
