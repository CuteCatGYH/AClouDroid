package app.acloudroid.qwq.feature.photos.data

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.regex.Pattern

/**
 * Output container metadata format when packing an iCloud Live Photo into a single JPEG + video file.
 */
enum class MotionPhotoPackMode {
    /**
     * Spec-compliant Google Motion Photo v2 (`<Container:Item .../>`) + MicroVideo v1 attributes +
     * Xiaomi EXIF `0x8897=1`, merged into a single XMP APP1 segment (preserving UltraHDR GainMap).
     * Compatible with HyperOS Gallery (`isGoogleMotionPhoto`), legacy MIUI, Samsung Gallery,
     * Google Photos, and Android System Photo Picker (`ICloudMediaProvider`).
     */
    UNIVERSAL,

    /**
     * Xiaomi native Dynamic Photo format (`GCamera:MicroVideo="1"` + `GCamera:MicroVideoOffset` +
     * EXIF `0x8897=1`, without `GCamera:MotionPhoto="1"`), matching Xiaomi Camera `MVIMG_*.jpg`.
     * Triggers Xiaomi HyperOS / MIUI Gallery's full native Dynamic Photo toolbar.
     */
    XIAOMI_NATIVE
}

/**
 * Pure-JVM Motion Photo / Xiaomi Dynamic Photo JPEG packer and EXIF `0x8897` injector.
 *
 * Key invariants (verified empirically on Xiaomi Pad 5 HyperOS 3 and Samsung One UI, see ISS-087):
 * 1. Never displace `APP1 Exif` from immediately after `SOI` (prevents Skia partial decode black bars).
 * 2. Never emit duplicate `http://ns.adobe.com/xap/1.0/\0` APP1 segments (merges or replaces cleanly).
 * 3. Always emit spec-compliant `<rdf:li rdf:parseType="Resource"><Container:Item .../></rdf:li>` in v2.
 * 4. Inject EXIF SubIFD tag `0x8897=1` using append-only TIFF IFD relocation so existing MakerNote,
 *    GPS, Interop, and thumbnail offsets remain byte-for-byte intact.
 */
object MotionPhotoPacker {
    private val XMP_HEADER_BYTES = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.UTF_8)
    private const val EXIF_TAG_SUB_IFD = 0x8769
    private const val XIAOMI_EXIF_TAG_MICRO_VIDEO = 0x8897
    private const val MAX_JPEG_SEGMENT_LEN = 65535

    private val HDRGM_VERSION_PATTERN = Pattern.compile(
        "hdrgm:Version\\s*=\\s*[\"']([^\"']+)[\"']",
        Pattern.CASE_INSENSITIVE
    )
    private val CONTAINER_ITEM_PATTERN = Pattern.compile(
        "<(?:Container|Directory):Item\\b[^>]*/>",
        Pattern.CASE_INSENSITIVE or Pattern.DOTALL
    )
    private val ITEM_SEMANTIC_PATTERN = Pattern.compile(
        "Item:Semantic\\s*=\\s*[\"']([^\"']+)[\"']",
        Pattern.CASE_INSENSITIVE
    )

    private val XIAOMI_BRANDS = setOf("xiaomi", "redmi", "poco", "blackshark")
    private val VIDEO_FTYP_BRANDS = setOf(
        "mp41", "mp42", "isom", "iso2", "iso5", "iso6",
        "qt  ", "M4V ", "M4VH", "M4VP", "3gp4", "3gp5", "avc1", "mp71"
    )

    /**
     * Validates that [bytes] begins with an ISO-BMFF video container (`ftyp` with a video major brand
     * such as `mp42`/`isom`/`qt  `, explicitly rejecting `ftypheic`/`mif1`, JPEG, or HTML error bodies).
     */
    fun isValidVideoContainer(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        val boxSize = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        val isFtyp = bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()
        if (!isFtyp || boxSize < 16 || boxSize > bytes.size) return false
        val brand = String(bytes, 8, 4, Charsets.ISO_8859_1)
        return brand in VIDEO_FTYP_BRANDS
    }

    /**
     * Pure helper deciding whether the current device belongs to the Xiaomi / HyperOS / MIUI ecosystem.
     */
    fun isXiaomiFamilyDevice(
        manufacturer: String?,
        brand: String?,
        miuiVersionName: String? = null
    ): Boolean {
        val m = manufacturer?.trim()?.lowercase().orEmpty()
        val b = brand?.trim()?.lowercase().orEmpty()
        if (m in XIAOMI_BRANDS || b in XIAOMI_BRANDS) return true
        return !miuiVersionName.isNullOrBlank()
    }

    /**
     * Computes the saved filename for a packed Live Photo according to [mode].
     */
    fun suggestedFilename(originalFilename: String, mode: MotionPhotoPackMode): String {
        val baseName = originalFilename.substringBeforeLast('.').ifBlank { "LIVE_PHOTO" }
        return if (mode == MotionPhotoPackMode.XIAOMI_NATIVE &&
            !baseName.startsWith("MVIMG_", ignoreCase = true)
        ) {
            "MVIMG_$baseName.jpg"
        } else {
            "$baseName.jpg"
        }
    }

    /**
     * Packs [jpegBytes] and [videoBytes] into [outStream] according to [mode].
     */
    fun pack(
        jpegBytes: ByteArray,
        videoBytes: ByteArray,
        outStream: OutputStream,
        mode: MotionPhotoPackMode = MotionPhotoPackMode.UNIVERSAL,
        presentationTimestampUs: Long = 0L
    ) {
        if (!isJpegBytes(jpegBytes)) {
            outStream.write(jpegBytes)
            outStream.write(videoBytes)
            return
        }

        // Step 1: Inject Xiaomi EXIF SubIFD tag 0x8897 = 1 (safe no-op fallback if EXIF cannot be modified).
        val exifReadyJpeg = injectXiaomiMicroVideoExifTag(jpegBytes)

        // Step 2: Walk APPn headers, separating non-XMP headers from any pre-existing XMP APP1 blocks
        // so we emit exactly ONE unified XMP APP1 block after EXIF & other APPn markers (ISS-087).
        val preservedHeaderSegments = ByteArrayOutputStream()
        val existingXmpBlocks = mutableListOf<String>()

        var pos = 2
        while (pos + 2 <= exifReadyJpeg.size) {
            if (exifReadyJpeg[pos] != 0xFF.toByte()) break
            var markerPos = pos
            while (markerPos < exifReadyJpeg.size && exifReadyJpeg[markerPos] == 0xFF.toByte()) {
                markerPos++
            }
            if (markerPos >= exifReadyJpeg.size) break
            val marker = exifReadyJpeg[markerPos].toInt() and 0xFF

            // Stop header scan at image tables / frame / scan data
            if (marker !in 0xE0..0xEF && marker != 0xFE) {
                break
            }
            if (markerPos + 3 > exifReadyJpeg.size) break
            val segLen = ((exifReadyJpeg[markerPos + 1].toInt() and 0xFF) shl 8) or
                (exifReadyJpeg[markerPos + 2].toInt() and 0xFF)
            val segEnd = markerPos + 1 + segLen
            if (segLen < 2 || segEnd > exifReadyJpeg.size) break

            val isStandardXmp = marker == 0xE1 &&
                segLen >= 2 + XMP_HEADER_BYTES.size &&
                matchesPrefix(exifReadyJpeg, markerPos + 3, XMP_HEADER_BYTES)

            if (isStandardXmp) {
                val xmlStart = markerPos + 3 + XMP_HEADER_BYTES.size
                val xmlLen = segEnd - xmlStart
                if (xmlLen > 0) {
                    existingXmpBlocks.add(String(exifReadyJpeg, xmlStart, xmlLen, Charsets.UTF_8))
                }
            } else {
                preservedHeaderSegments.write(exifReadyJpeg, pos, segEnd - pos)
            }
            pos = segEnd
        }

        // Step 3: Build single unified XMP segment.
        val xmpXml = when (mode) {
            MotionPhotoPackMode.XIAOMI_NATIVE -> buildXiaomiNativeXmp(
                videoSize = videoBytes.size.toLong(),
                presentationTimestampUs = presentationTimestampUs
            )
            MotionPhotoPackMode.UNIVERSAL -> buildUniversalXmp(
                videoSize = videoBytes.size.toLong(),
                presentationTimestampUs = presentationTimestampUs,
                existingXmp = existingXmpBlocks.firstOrNull()
            )
        }
        val xmlBytes = xmpXml.toByteArray(Charsets.UTF_8)
        val segmentLength = XMP_HEADER_BYTES.size + xmlBytes.size + 2

        // Step 4: Write SOI -> preserved APPn (EXIF first) -> single XMP APP1 -> rest of JPEG -> video.
        outStream.write(0xFF)
        outStream.write(0xD8)
        outStream.write(preservedHeaderSegments.toByteArray())
        if (segmentLength <= MAX_JPEG_SEGMENT_LEN) {
            outStream.write(0xFF)
            outStream.write(0xE1)
            outStream.write((segmentLength shr 8) and 0xFF)
            outStream.write(segmentLength and 0xFF)
            outStream.write(XMP_HEADER_BYTES)
            outStream.write(xmlBytes)
        }
        outStream.write(exifReadyJpeg, pos, exifReadyJpeg.size - pos)
        outStream.write(videoBytes)
    }

    /**
     * Builds pure Xiaomi MicroVideo v1 XMP (verified on Xiaomi Pad 5 HyperOS 3 `com.miui.gallery`).
     */
    internal fun buildXiaomiNativeXmp(
        videoSize: Long,
        presentationTimestampUs: Long = 0L
    ): String {
        val pts = presentationTimestampUs.coerceAtLeast(0L)
        return """
            <x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Adobe XMP Core 5.1.0-jc003">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                    xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                  GCamera:MicroVideoVersion="1"
                  GCamera:MicroVideo="1"
                  GCamera:MicroVideoOffset="$videoSize"
                  GCamera:MicroVideoPresentationTimestampUs="$pts"/>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
    }

    /**
     * Builds a spec-compliant unified Motion Photo v2 + MicroVideo v1 XMP packet.
     * If [existingXmp] carries UltraHDR `hdrgm` / `GainMap` items, preserves them in front of
     * the appended `MotionPhoto` item so HDR GainMap + Motion Photo coexist in one XMP packet.
     */
    internal fun buildUniversalXmp(
        videoSize: Long,
        presentationTimestampUs: Long = 0L,
        existingXmp: String? = null
    ): String {
        val pts = presentationTimestampUs.coerceAtLeast(0L)
        val hdrgmVersion = existingXmp?.let { xmp ->
            HDRGM_VERSION_PATTERN.matcher(xmp).let { m ->
                if (m.find()) m.group(1) else null
            }
        }

        val preservedItems = mutableListOf<String>()
        if (!existingXmp.isNullOrBlank()) {
            val matcher = CONTAINER_ITEM_PATTERN.matcher(existingXmp)
            while (matcher.find()) {
                val itemTag = matcher.group(0) ?: continue
                val semantic = ITEM_SEMANTIC_PATTERN.matcher(itemTag).let { m ->
                    if (m.find()) m.group(1).orEmpty() else ""
                }
                if (!semantic.equals("MotionPhoto", ignoreCase = true)) {
                    preservedItems.add(itemTag.trim())
                }
            }
        }

        val hasPrimaryPreserved = preservedItems.any { item ->
            ITEM_SEMANTIC_PATTERN.matcher(item).let { m ->
                m.find() && m.group(1).equals("Primary", ignoreCase = true)
            }
        }

        val itemEntries = buildString {
            if (!hasPrimaryPreserved) {
                append(
                    """
                          <rdf:li rdf:parseType="Resource">
                            <Container:Item
                                Item:Mime="image/jpeg"
                                Item:Semantic="Primary"/>
                          </rdf:li>
                    """.trimIndent()
                )
                append('\n')
            }
            for (item in preservedItems) {
                append("          <rdf:li rdf:parseType=\"Resource\">\n")
                append("            ").append(item).append('\n')
                append("          </rdf:li>\n")
            }
            append(
                """
                      <rdf:li rdf:parseType="Resource">
                        <Container:Item
                            Item:Mime="video/mp4"
                            Item:Semantic="MotionPhoto"
                            Item:Length="$videoSize"
                            Item:Padding="0"/>
                      </rdf:li>
                """.trimIndent()
            )
        }

        val hdrgmAttrs = if (!hdrgmVersion.isNullOrBlank()) {
            "\n        xmlns:hdrgm=\"http://ns.adobe.com/hdr-gain-map/1.0/\"\n        hdrgm:Version=\"$hdrgmVersion\""
        } else {
            ""
        }

        return """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about=""
                    xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                    xmlns:Container="http://ns.google.com/photos/1.0/container/"
                    xmlns:Item="http://ns.google.com/photos/1.0/container/item/"$hdrgmAttrs
                    GCamera:MotionPhoto="1"
                    GCamera:MotionPhotoVersion="1"
                    GCamera:MotionPhotoPresentationTimestampUs="$pts"
                    GCamera:MicroVideo="1"
                    GCamera:MicroVideoVersion="1"
                    GCamera:MicroVideoOffset="$videoSize"
                    GCamera:MicroVideoPresentationTimestampUs="$pts">
                  <Container:Directory>
                    <rdf:Seq>
            $itemEntries
                    </rdf:Seq>
                  </Container:Directory>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
    }

    /**
     * Injects or updates Xiaomi's proprietary EXIF SubIFD tag `0x8897` (`BYTE`, count=1, value=1)
     * in a JPEG byte array using append-only TIFF IFD relocation so no existing EXIF/MakerNote/
     * GPS/thumbnail offsets are ever shifted.
     *
     * Fails safe: returns [jpegBytes] unchanged if input is not a JPEG, EXIF is malformed, or the
     * updated EXIF APP1 segment would exceed 65,535 bytes.
     */
    fun injectXiaomiMicroVideoExifTag(jpegBytes: ByteArray): ByteArray {
        if (!isJpegBytes(jpegBytes)) return jpegBytes

        // Locate existing APP1 Exif segment (or first non-APP0 insert position if absent)
        var pos = 2
        var exifSegStart = -1
        var exifSegEnd = -1
        var insertAfterApp0Pos = 2

        while (pos + 2 <= jpegBytes.size) {
            if (jpegBytes[pos] != 0xFF.toByte()) break
            var markerPos = pos
            while (markerPos < jpegBytes.size && jpegBytes[markerPos] == 0xFF.toByte()) markerPos++
            if (markerPos >= jpegBytes.size) break
            val marker = jpegBytes[markerPos].toInt() and 0xFF
            if (marker !in 0xE0..0xEF && marker != 0xFE) break
            if (markerPos + 3 > jpegBytes.size) break
            val segLen = ((jpegBytes[markerPos + 1].toInt() and 0xFF) shl 8) or
                (jpegBytes[markerPos + 2].toInt() and 0xFF)
            val segEnd = markerPos + 1 + segLen
            if (segLen < 2 || segEnd > jpegBytes.size) break

            if (marker == 0xE0 && pos == 2) {
                insertAfterApp0Pos = segEnd
            }
            if (marker == 0xE1 && segLen >= 16 && isExifPrefix(jpegBytes, markerPos + 3)) {
                exifSegStart = pos
                exifSegEnd = segEnd
                break
            }
            pos = segEnd
        }

        if (exifSegStart == -1) {
            // No EXIF APP1 exists yet: insert a minimal valid EXIF APP1 containing IFD0 -> 0x8769 -> 0x8897=1.
            val minimalExifSeg = buildMinimalXiaomiExifApp1()
            val out = ByteArrayOutputStream(jpegBytes.size + minimalExifSeg.size)
            out.write(jpegBytes, 0, insertAfterApp0Pos)
            out.write(minimalExifSeg)
            out.write(jpegBytes, insertAfterApp0Pos, jpegBytes.size - insertAfterApp0Pos)
            return out.toByteArray()
        }

        // Extract TIFF payload inside existing APP1 Exif segment
        var markerPos = exifSegStart
        while (markerPos < exifSegEnd && jpegBytes[markerPos] == 0xFF.toByte()) markerPos++
        val tiffStart = markerPos + 3 + 6 // marker + 2-byte len + "Exif\0\0"
        if (tiffStart + 8 > exifSegEnd) return jpegBytes
        val oldTiff = jpegBytes.copyOfRange(tiffStart, exifSegEnd)

        val newTiff = patchTiffWithXiaomiTag(oldTiff) ?: return jpegBytes
        if (newTiff === oldTiff) return jpegBytes

        val newSegLen = 2 + 6 + newTiff.size
        if (newSegLen > MAX_JPEG_SEGMENT_LEN) return jpegBytes

        val out = ByteArrayOutputStream(jpegBytes.size + (newTiff.size - oldTiff.size))
        out.write(jpegBytes, 0, exifSegStart)
        out.write(0xFF)
        out.write(0xE1)
        out.write((newSegLen shr 8) and 0xFF)
        out.write(newSegLen and 0xFF)
        out.write('E'.code)
        out.write('x'.code)
        out.write('i'.code)
        out.write('f'.code)
        out.write(0)
        out.write(0)
        out.write(newTiff)
        out.write(jpegBytes, exifSegEnd, jpegBytes.size - exifSegEnd)
        return out.toByteArray()
    }

    private fun patchTiffWithXiaomiTag(tiff: ByteArray): ByteArray? {
        if (tiff.size < 8) return null
        val bigEndian = when {
            tiff[0] == 'M'.code.toByte() && tiff[1] == 'M'.code.toByte() -> true
            tiff[0] == 'I'.code.toByte() && tiff[1] == 'I'.code.toByte() -> false
            else -> return null
        }
        if (readU16(tiff, 2, bigEndian) != 0x002A) return null
        val ifd0Off = readU32(tiff, 4, bigEndian).toInt()
        if (ifd0Off < 8 || ifd0Off + 2 > tiff.size) return null

        val ifd0Count = readU16(tiff, ifd0Off, bigEndian)
        val ifd0EntriesEnd = ifd0Off + 2 + ifd0Count * 12
        if (ifd0EntriesEnd + 4 > tiff.size) return null

        // Locate 0x8769 (Exif SubIFD) pointer in IFD0
        var exifPtrEntryPos = -1
        var exifSubIfdOff = -1
        for (i in 0 until ifd0Count) {
            val ePos = ifd0Off + 2 + i * 12
            val tag = readU16(tiff, ePos, bigEndian)
            if (tag == EXIF_TAG_SUB_IFD) {
                exifPtrEntryPos = ePos
                exifSubIfdOff = readU32(tiff, ePos + 8, bigEndian).toInt()
                break
            }
        }

        val xiaomiEntry = makeIfdEntry(
            tag = XIAOMI_EXIF_TAG_MICRO_VIDEO,
            type = 1, // BYTE
            count = 1,
            valueBytes = byteArrayOf(1, 0, 0, 0),
            bigEndian = bigEndian
        )

        if (exifPtrEntryPos != -1 && exifSubIfdOff >= 8 && exifSubIfdOff + 2 <= tiff.size) {
            val subCount = readU16(tiff, exifSubIfdOff, bigEndian)
            val subEntriesEnd = exifSubIfdOff + 2 + subCount * 12
            if (subEntriesEnd + 4 > tiff.size) return null

            val existingEntries = ArrayList<Pair<Int, ByteArray>>(subCount + 1)
            for (i in 0 until subCount) {
                val ePos = exifSubIfdOff + 2 + i * 12
                val tag = readU16(tiff, ePos, bigEndian)
                if (tag == XIAOMI_EXIF_TAG_MICRO_VIDEO) {
                    // Tag already exists: update in-place cleanly.
                    val patched = tiff.copyOf()
                    System.arraycopy(xiaomiEntry, 0, patched, ePos, 12)
                    return patched
                }
                existingEntries.add(tag to tiff.copyOfRange(ePos, ePos + 12))
            }

            val subNextIfd = readU32(tiff, subEntriesEnd, bigEndian)
            existingEntries.add(XIAOMI_EXIF_TAG_MICRO_VIDEO to xiaomiEntry)
            existingEntries.sortBy { it.first }

            // Append relocated Exif SubIFD at end of TIFF (2-byte aligned) and update IFD0's 0x8769 pointer.
            val pad = tiff.size and 1
            val newSubIfdOff = tiff.size + pad
            val newSubIfdBytes = encodeIfd(existingEntries.map { it.second }, subNextIfd, bigEndian)
            val patched = ByteArray(newSubIfdOff + newSubIfdBytes.size)
            System.arraycopy(tiff, 0, patched, 0, tiff.size)
            System.arraycopy(newSubIfdBytes, 0, patched, newSubIfdOff, newSubIfdBytes.size)
            writeU32(patched, exifPtrEntryPos + 8, newSubIfdOff.toLong(), bigEndian)
            return patched
        }

        // IFD0 exists without Exif SubIFD: append new 1-entry Exif SubIFD + relocated IFD0 at end of TIFF.
        val ifd0Entries = ArrayList<Pair<Int, ByteArray>>(ifd0Count + 1)
        for (i in 0 until ifd0Count) {
            val ePos = ifd0Off + 2 + i * 12
            val tag = readU16(tiff, ePos, bigEndian)
            if (tag != EXIF_TAG_SUB_IFD) {
                ifd0Entries.add(tag to tiff.copyOfRange(ePos, ePos + 12))
            }
        }
        val ifd0NextIfd = readU32(tiff, ifd0EntriesEnd, bigEndian)

        val pad = tiff.size and 1
        val newSubIfdOff = tiff.size + pad
        val newSubIfdBytes = encodeIfd(listOf(xiaomiEntry), 0L, bigEndian)
        val newIfd0Off = newSubIfdOff + newSubIfdBytes.size

        val subPtrBytes = ByteArray(4)
        writeU32(subPtrBytes, 0, newSubIfdOff.toLong(), bigEndian)
        val exifPtrEntry = makeIfdEntry(
            tag = EXIF_TAG_SUB_IFD,
            type = 4, // LONG
            count = 1,
            valueBytes = subPtrBytes,
            bigEndian = bigEndian
        )
        ifd0Entries.add(EXIF_TAG_SUB_IFD to exifPtrEntry)
        ifd0Entries.sortBy { it.first }
        val newIfd0Bytes = encodeIfd(ifd0Entries.map { it.second }, ifd0NextIfd, bigEndian)

        val patched = ByteArray(newIfd0Off + newIfd0Bytes.size)
        System.arraycopy(tiff, 0, patched, 0, tiff.size)
        System.arraycopy(newSubIfdBytes, 0, patched, newSubIfdOff, newSubIfdBytes.size)
        System.arraycopy(newIfd0Bytes, 0, patched, newIfd0Off, newIfd0Bytes.size)
        writeU32(patched, 4, newIfd0Off.toLong(), bigEndian)
        return patched
    }

    private fun buildMinimalXiaomiExifApp1(): ByteArray {
        // Big-endian TIFF: header(8) + IFD0(2+12+4=18) + ExifSubIFD(2+12+4=18) = 44 bytes
        val tiff = ByteArray(44)
        tiff[0] = 'M'.code.toByte()
        tiff[1] = 'M'.code.toByte()
        writeU16(tiff, 2, 0x002A, true)
        writeU32(tiff, 4, 8L, true) // IFD0 offset = 8

        val subPtr = ByteArray(4)
        writeU32(subPtr, 0, 26L, true) // ExifSubIFD offset = 8 + 18 = 26
        val ifd0 = encodeIfd(
            listOf(makeIfdEntry(EXIF_TAG_SUB_IFD, 4, 1, subPtr, true)),
            nextIfd = 0L,
            bigEndian = true
        )
        val subIfd = encodeIfd(
            listOf(makeIfdEntry(XIAOMI_EXIF_TAG_MICRO_VIDEO, 1, 1, byteArrayOf(1, 0, 0, 0), true)),
            nextIfd = 0L,
            bigEndian = true
        )
        System.arraycopy(ifd0, 0, tiff, 8, ifd0.size)
        System.arraycopy(subIfd, 0, tiff, 26, subIfd.size)

        val segLen = 2 + 6 + tiff.size
        val seg = ByteArray(2 + segLen)
        seg[0] = 0xFF.toByte()
        seg[1] = 0xE1.toByte()
        seg[2] = ((segLen shr 8) and 0xFF).toByte()
        seg[3] = (segLen and 0xFF).toByte()
        seg[4] = 'E'.code.toByte()
        seg[5] = 'x'.code.toByte()
        seg[6] = 'i'.code.toByte()
        seg[7] = 'f'.code.toByte()
        seg[8] = 0
        seg[9] = 0
        System.arraycopy(tiff, 0, seg, 10, tiff.size)
        return seg
    }

    private fun makeIfdEntry(
        tag: Int,
        type: Int,
        count: Int,
        valueBytes: ByteArray,
        bigEndian: Boolean
    ): ByteArray {
        val entry = ByteArray(12)
        writeU16(entry, 0, tag, bigEndian)
        writeU16(entry, 2, type, bigEndian)
        writeU32(entry, 4, count.toLong(), bigEndian)
        System.arraycopy(valueBytes, 0, entry, 8, minOf(4, valueBytes.size))
        return entry
    }

    private fun encodeIfd(entries: List<ByteArray>, nextIfd: Long, bigEndian: Boolean): ByteArray {
        val out = ByteArray(2 + entries.size * 12 + 4)
        writeU16(out, 0, entries.size, bigEndian)
        var off = 2
        for (e in entries) {
            System.arraycopy(e, 0, out, off, 12)
            off += 12
        }
        writeU32(out, off, nextIfd, bigEndian)
        return out
    }

    private fun isJpegBytes(bytes: ByteArray): Boolean {
        return bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
    }

    private fun isExifPrefix(bytes: ByteArray, off: Int): Boolean {
        return off + 6 <= bytes.size &&
            bytes[off] == 'E'.code.toByte() &&
            bytes[off + 1] == 'x'.code.toByte() &&
            bytes[off + 2] == 'i'.code.toByte() &&
            bytes[off + 3] == 'f'.code.toByte() &&
            bytes[off + 4] == 0.toByte() &&
            bytes[off + 5] == 0.toByte()
    }

    private fun matchesPrefix(bytes: ByteArray, off: Int, prefix: ByteArray): Boolean {
        if (off + prefix.size > bytes.size) return false
        for (i in prefix.indices) {
            if (bytes[off + i] != prefix[i]) return false
        }
        return true
    }

    private fun readU16(bytes: ByteArray, off: Int, bigEndian: Boolean): Int {
        return if (bigEndian) {
            ((bytes[off].toInt() and 0xFF) shl 8) or (bytes[off + 1].toInt() and 0xFF)
        } else {
            (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
        }
    }

    private fun readU32(bytes: ByteArray, off: Int, bigEndian: Boolean): Long {
        return if (bigEndian) {
            (((bytes[off].toInt() and 0xFF).toLong() shl 24) or
                ((bytes[off + 1].toInt() and 0xFF).toLong() shl 16) or
                ((bytes[off + 2].toInt() and 0xFF).toLong() shl 8) or
                (bytes[off + 3].toInt() and 0xFF).toLong())
        } else {
            ((bytes[off].toInt() and 0xFF).toLong() or
                ((bytes[off + 1].toInt() and 0xFF).toLong() shl 8) or
                ((bytes[off + 2].toInt() and 0xFF).toLong() shl 16) or
                ((bytes[off + 3].toInt() and 0xFF).toLong() shl 24))
        }
    }

    private fun writeU16(bytes: ByteArray, off: Int, value: Int, bigEndian: Boolean) {
        if (bigEndian) {
            bytes[off] = ((value shr 8) and 0xFF).toByte()
            bytes[off + 1] = (value and 0xFF).toByte()
        } else {
            bytes[off] = (value and 0xFF).toByte()
            bytes[off + 1] = ((value shr 8) and 0xFF).toByte()
        }
    }

    private fun writeU32(bytes: ByteArray, off: Int, value: Long, bigEndian: Boolean) {
        if (bigEndian) {
            bytes[off] = ((value shr 24) and 0xFF).toByte()
            bytes[off + 1] = ((value shr 16) and 0xFF).toByte()
            bytes[off + 2] = ((value shr 8) and 0xFF).toByte()
            bytes[off + 3] = (value and 0xFF).toByte()
        } else {
            bytes[off] = (value and 0xFF).toByte()
            bytes[off + 1] = ((value shr 8) and 0xFF).toByte()
            bytes[off + 2] = ((value shr 16) and 0xFF).toByte()
            bytes[off + 3] = ((value shr 24) and 0xFF).toByte()
        }
    }
}
