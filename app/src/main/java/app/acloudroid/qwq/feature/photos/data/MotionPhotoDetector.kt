package app.acloudroid.qwq.feature.photos.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.regex.Pattern

/**
 * Detected container/metadata dialect of a local Android Motion Photo / Dynamic Photo.
 */
enum class MotionPhotoFormat {
    NONE,
    /** Google / Samsung Motion Photo v2 (`Container:Directory` / `Item:Semantic="MotionPhoto"`). */
    MOTION_PHOTO_V2,
    /** Google legacy MicroVideo v1 (`GCamera:MotionPhoto="1"` or `GCamera:MicroVideo="1"` + `MicroVideoOffset`). */
    MICRO_VIDEO_V1,
    /** Xiaomi Dynamic Photo (`GCamera:MicroVideo="1"` / `MiCamera:MicroVideo="1"` and/or EXIF `0x8897=1`). */
    XIAOMI_MICRO_VIDEO,
    /** Binary EOI + ISO-BMFF `ftyp` fallback triggered by Xiaomi EXIF `0x8897=1` or stripped-offset XMP. */
    XIAOMI_EXIF_FALLBACK
}

/**
 * Information about a detected Android Motion Photo / Xiaomi Dynamic Photo.
 */
data class MotionPhotoInfo(
    val isMotionPhoto: Boolean = false,
    val videoOffset: Long = 0L,
    val videoSize: Long = 0L,
    val presentationTimestampUs: Long = 0L,
    val format: MotionPhotoFormat = MotionPhotoFormat.NONE
)

/**
 * Utility for detecting Google / Samsung Motion Photo and Xiaomi Dynamic Photo (MicroVideo v1,
 * `MiCamera`, EXIF `0x8897`) metadata in local image files (JPEG, HEIC, &c.).
 */
object MotionPhotoDetector {
    private const val TAG = "MotionPhotoDetector"

    private const val HEADER_SCAN_LIMIT_BYTES = 2 * 1024 * 1024L
    private const val XIAOMI_EXIF_TAG_MICRO_VIDEO = 0x8897
    private const val EXIF_TAG_SUB_IFD = 0x8769

    // Standard Google Motion Photo / MicroVideo & Xiaomi MiCamera attribute & element patterns
    private val MOTION_PHOTO_FLAG_PATTERN = Pattern.compile(
        "(?:GCamera|Camera|MiCamera):MotionPhoto\\s*=\\s*[\"']?1[\"']?" +
            "|<(?:GCamera|Camera|MiCamera):MotionPhoto>\\s*1\\s*</(?:GCamera|Camera|MiCamera):MotionPhoto>",
        Pattern.CASE_INSENSITIVE
    )
    private val MICRO_VIDEO_FLAG_PATTERN = Pattern.compile(
        "(?:GCamera|Camera|MiCamera):MicroVideo\\s*=\\s*[\"']?1[\"']?" +
            "|<(?:GCamera|Camera|MiCamera):MicroVideo>\\s*1\\s*</(?:GCamera|Camera|MiCamera):MicroVideo>",
        Pattern.CASE_INSENSITIVE
    )
    private val MICAMERA_NAMESPACE_PATTERN = Pattern.compile(
        "MiCamera:(?:MicroVideo|MotionPhoto|MicroVideoOffset)",
        Pattern.CASE_INSENSITIVE
    )
    private val MICRO_VIDEO_OFFSET_PATTERN = Pattern.compile(
        "(?:GCamera|Camera|MiCamera):MicroVideoOffset\\s*=\\s*[\"']?(\\d+)[\"']?" +
            "|<(?:GCamera|Camera|MiCamera):MicroVideoOffset>\\s*(\\d+)\\s*</(?:GCamera|Camera|MiCamera):MicroVideoOffset>",
        Pattern.CASE_INSENSITIVE
    )
    private val PRESENTATION_TIMESTAMP_PATTERN = Pattern.compile(
        "(?:GCamera|Camera|MiCamera):(?:MicroVideoPresentationTimestampUs|MotionPhotoPresentationTimestampUs)\\s*=\\s*[\"']?(-?\\d+)[\"']?" +
            "|<(?:GCamera|Camera|MiCamera):(?:MicroVideoPresentationTimestampUs|MotionPhotoPresentationTimestampUs)>\\s*(-?\\d+)\\s*</(?:GCamera|Camera|MiCamera):(?:MicroVideoPresentationTimestampUs|MotionPhotoPresentationTimestampUs)>",
        Pattern.CASE_INSENSITIVE
    )

    // Container / Item format patterns (Pixel / Samsung / HyperOS Motion Photo v2 + legacy <rdf:li Item:...>)
    private val ITEM_BLOCK_PATTERN = Pattern.compile(
        "<(?:Container|Directory):Item\\b[^>]*>|<rdf:li\\b[^>]*Item:Semantic\\s*=[^>]*>",
        Pattern.CASE_INSENSITIVE or Pattern.DOTALL
    )
    private val ITEM_SEMANTIC_PATTERN = Pattern.compile(
        "Item:Semantic\\s*=\\s*[\"']([^\"']+)[\"']",
        Pattern.CASE_INSENSITIVE
    )
    private val ITEM_MIME_PATTERN = Pattern.compile(
        "Item:Mime\\s*=\\s*[\"']([^\"']+)[\"']",
        Pattern.CASE_INSENSITIVE
    )
    private val ITEM_LENGTH_PATTERN = Pattern.compile(
        "Item:Length\\s*=\\s*[\"']?(\\d+)[\"']?",
        Pattern.CASE_INSENSITIVE
    )
    private val ITEM_PADDING_PATTERN = Pattern.compile(
        "Item:Padding\\s*=\\s*[\"']?(\\d+)[\"']?",
        Pattern.CASE_INSENSITIVE
    )

    private val VIDEO_FTYP_BRANDS = setOf(
        "mp41", "mp42", "isom", "iso2", "iso5", "iso6",
        "qt  ", "M4V ", "M4VH", "M4VP", "3gp4", "3gp5", "avc1", "mp71"
    )

    /**
     * Detects Motion Photo / Xiaomi Dynamic Photo metadata from a local [Uri] and its file size.
     */
    fun detect(context: Context, uri: Uri, fileSize: Long): MotionPhotoInfo {
        if (fileSize <= 0) return MotionPhotoInfo()

        val opener: () -> InputStream? = {
            if (uri.scheme == "file" && uri.path != null) {
                try {
                    java.io.FileInputStream(java.io.File(uri.path!!))
                } catch (_: Exception) {
                    context.contentResolver.openInputStream(uri)
                }
            } else {
                context.contentResolver.openInputStream(uri)
            }
        }

        return try {
            val readLimit = minOf(fileSize, HEADER_SCAN_LIMIT_BYTES).toInt()
            val headerBytes = opener()?.use { stream -> readUpTo(stream, readLimit) }
                ?: return MotionPhotoInfo()

            val fromHeader = detectFromHeaderBytes(headerBytes, fileSize)
            if (fromHeader.isMotionPhoto) {
                return fromHeader
            }

            // Xiaomi binary fallback: if EXIF 0x8897==1 or XMP asserted MicroVideo without offset,
            // scan the full file stream for the trailing MP4/MOV `ftyp` container after JPEG EOI.
            val hasXiaomiExif = hasXiaomiMicroVideoExifTag(headerBytes)
            val hasMicroFlagWithoutOffset = extractAllXmpStrings(headerBytes).any {
                MICRO_VIDEO_FLAG_PATTERN.matcher(it).find()
            }
            if (hasXiaomiExif || hasMicroFlagWithoutOffset) {
                opener()?.use { fullStream ->
                    return detectByXiaomiBinaryFallback(fullStream, fileSize)
                }
            }

            MotionPhotoInfo()
        } catch (e: Exception) {
            Log.w(TAG, "Error detecting Motion Photo for $uri: ${e.message}")
            MotionPhotoInfo()
        }
    }

    /**
     * Detects Motion Photo metadata from an [InputStream] and total file size.
     */
    fun detectFromStream(inputStream: InputStream, fileSize: Long): MotionPhotoInfo {
        if (fileSize <= 0) return MotionPhotoInfo()

        return try {
            val readLimit = minOf(fileSize, HEADER_SCAN_LIMIT_BYTES).toInt()
            val headerBytes = readUpTo(inputStream, readLimit)
            val fromHeader = detectFromHeaderBytes(headerBytes, fileSize)
            if (fromHeader.isMotionPhoto) return fromHeader

            // If entire file fit in headerBytes and Xiaomi EXIF 0x8897==1 is present, run binary fallback in memory.
            if (headerBytes.size.toLong() == fileSize && hasXiaomiMicroVideoExifTag(headerBytes)) {
                return detectByXiaomiBinaryFallback(ByteArrayInputStream(headerBytes), fileSize)
            }
            MotionPhotoInfo()
        } catch (e: Exception) {
            Log.w(TAG, "Error detecting Motion Photo from stream: ${e.message}")
            MotionPhotoInfo()
        }
    }

    /**
     * Detects Motion Photo metadata from a byte buffer (full file or leading header slice).
     */
    fun detectFromBytes(bytes: ByteArray, fileSize: Long = bytes.size.toLong()): MotionPhotoInfo {
        if (bytes.isEmpty() || fileSize <= 0) return MotionPhotoInfo()
        val fromHeader = detectFromHeaderBytes(bytes, fileSize)
        if (fromHeader.isMotionPhoto) return fromHeader
        if (bytes.size.toLong() == fileSize && hasXiaomiMicroVideoExifTag(bytes)) {
            return detectByXiaomiBinaryFallback(ByteArrayInputStream(bytes), fileSize)
        }
        return MotionPhotoInfo()
    }

    private fun detectFromHeaderBytes(headerBytes: ByteArray, fileSize: Long): MotionPhotoInfo {
        val hasXiaomiExif = hasXiaomiMicroVideoExifTag(headerBytes)
        val xmpBlocks = extractAllXmpStrings(headerBytes)
        for (xmp in xmpBlocks) {
            val parsed = parseXmpString(xmp, fileSize, hasXiaomiExif)
            if (parsed.isMotionPhoto) {
                return parsed
            }
        }
        return MotionPhotoInfo()
    }

    /**
     * Extracts the first XMP string from the initial file header bytes.
     * Kept for backwards compatibility; internal detection uses [extractAllXmpStrings] so multi-XMP
     * JPEGs (e.g. UltraHDR GainMap + Motion Photo) never miss a secondary XMP packet.
     */
    fun extractXmpFromBytes(bytes: ByteArray): String? {
        return extractAllXmpStrings(bytes).firstOrNull()
    }

    /**
     * Extracts all XMP XML blocks present in [bytes].
     * Tries ExifInterface first (JPEG), then scans every `<x:xmpmeta>` and `<rdf:RDF>` block
     * directly (required for HEIC and multi-XMP JPEGs such as UltraHDR).
     */
    fun extractAllXmpStrings(bytes: ByteArray): List<String> {
        val blocks = LinkedHashSet<String>()

        // 1. Try ExifInterface (works for JPEG on device, returns primary XMP segment)
        try {
            ByteArrayInputStream(bytes).use { stream ->
                val exifInterface = ExifInterface(stream)
                val xmp = exifInterface.getAttribute(ExifInterface.TAG_XMP)
                if (!xmp.isNullOrBlank()) {
                    blocks.add(xmp)
                }
            }
        } catch (_: Throwable) {
            // Catches Throwable (e.g. unmocked android.util.Log in JVM unit tests)
        }

        // 2. Direct string scan for every <x:xmpmeta ... </x:xmpmeta> block (ISO-8859-1 keeps 1:1 byte indices)
        val str = String(bytes, Charsets.ISO_8859_1)
        var searchFrom = 0
        while (searchFrom < str.length) {
            val startIdx = str.indexOf("<x:xmpmeta", searchFrom)
            if (startIdx == -1) break
            val endIdx = str.indexOf("</x:xmpmeta>", startIdx)
            if (endIdx == -1) break
            val blockEnd = endIdx + "</x:xmpmeta>".length
            blocks.add(String(bytes, startIdx, blockEnd - startIdx, Charsets.UTF_8))
            searchFrom = blockEnd
        }

        // 3. Fallback scan for standalone <rdf:RDF ... </rdf:RDF> blocks outside x:xmpmeta
        if (blocks.isEmpty()) {
            var rdfFrom = 0
            while (rdfFrom < str.length) {
                val rdfStart = str.indexOf("<rdf:RDF", rdfFrom)
                if (rdfStart == -1) break
                val rdfEnd = str.indexOf("</rdf:RDF>", rdfStart)
                if (rdfEnd == -1) break
                val blockEnd = rdfEnd + "</rdf:RDF>".length
                blocks.add(String(bytes, rdfStart, blockEnd - rdfStart, Charsets.UTF_8))
                rdfFrom = blockEnd
            }
        }

        return blocks.toList()
    }

    /**
     * Parses an XMP XML string payload to extract Motion Photo / Xiaomi Dynamic Photo video offset and size.
     */
    fun parseXmpString(
        xmp: String,
        fileSize: Long,
        hasXiaomiExifHint: Boolean = false
    ): MotionPhotoInfo {
        if (xmp.isBlank() || fileSize <= 0) return MotionPhotoInfo()

        val hasMotionPhotoFlag = MOTION_PHOTO_FLAG_PATTERN.matcher(xmp).find()
        val hasMicroVideoFlag = MICRO_VIDEO_FLAG_PATTERN.matcher(xmp).find()
        val hasMiCameraNs = MICAMERA_NAMESPACE_PATTERN.matcher(xmp).find()
        val timestampUs = extractPresentationTimestampUs(xmp)

        // 1. Check MicroVideo v1 / Xiaomi Dynamic Photo:
        //    GCamera:MicroVideo="1" / MiCamera:MicroVideo="1" / GCamera:MotionPhoto="1" + MicroVideoOffset
        val offsetMatcher = MICRO_VIDEO_OFFSET_PATTERN.matcher(xmp)
        if ((hasMotionPhotoFlag || hasMicroVideoFlag) && offsetMatcher.find()) {
            val rawOffset = offsetMatcher.group(1) ?: offsetMatcher.group(2)
            val microVideoOffset = rawOffset?.toLongOrNull() ?: 0L
            if (microVideoOffset > 0 && microVideoOffset < fileSize) {
                val format = when {
                    hasMiCameraNs || hasXiaomiExifHint -> MotionPhotoFormat.XIAOMI_MICRO_VIDEO
                    hasMicroVideoFlag && !hasMotionPhotoFlag -> MotionPhotoFormat.XIAOMI_MICRO_VIDEO
                    else -> MotionPhotoFormat.MICRO_VIDEO_V1
                }
                return MotionPhotoInfo(
                    isMotionPhoto = true,
                    videoOffset = fileSize - microVideoOffset,
                    videoSize = microVideoOffset,
                    presentationTimestampUs = timestampUs,
                    format = format
                )
            }
        }

        // 2. Check Container / Item format (Pixel / Samsung / HyperOS Motion Photo v2)
        if (xmp.contains("MotionPhoto", ignoreCase = true) ||
            (hasMicroVideoFlag && xmp.contains("Item:Length", ignoreCase = true))
        ) {
            data class ContainerItemEntry(
                val semantic: String,
                val mime: String,
                val length: Long,
                val padding: Long
            )

            val items = mutableListOf<ContainerItemEntry>()
            val matcher = ITEM_BLOCK_PATTERN.matcher(xmp)
            while (matcher.find()) {
                val block = matcher.group(0) ?: continue
                val semantic = ITEM_SEMANTIC_PATTERN.matcher(block).let {
                    if (it.find()) it.group(1).orEmpty() else ""
                }
                val mime = ITEM_MIME_PATTERN.matcher(block).let {
                    if (it.find()) it.group(1).orEmpty() else ""
                }
                val length = ITEM_LENGTH_PATTERN.matcher(block).let {
                    if (it.find()) it.group(1)?.toLongOrNull() ?: 0L else 0L
                }
                val padding = ITEM_PADDING_PATTERN.matcher(block).let {
                    if (it.find()) it.group(1)?.toLongOrNull() ?: 0L else 0L
                }
                items.add(ContainerItemEntry(semantic, mime, length, padding))
            }

            val videoIndex = items.indexOfFirst { entry ->
                entry.semantic.equals("MotionPhoto", ignoreCase = true) ||
                    ((hasMotionPhotoFlag || hasMicroVideoFlag) &&
                        entry.mime.startsWith("video/", ignoreCase = true) &&
                        entry.length > 0)
            }

            if (videoIndex >= 0) {
                val target = items[videoIndex]
                val trailingBytes = items.drop(videoIndex + 1).sumOf { it.length + it.padding }
                val totalFromVideoStart = target.length + target.padding + trailingBytes
                if (target.length > 0 && totalFromVideoStart > 0 && totalFromVideoStart < fileSize) {
                    val videoOffset = fileSize - totalFromVideoStart
                    // Preserve legacy behavior when MotionPhoto is the final item (videoSize includes padding);
                    // exclude trailing sibling items (e.g. GainMap placed after video) when trailingBytes > 0.
                    val videoSize = if (trailingBytes == 0L) target.length + target.padding else target.length
                    return MotionPhotoInfo(
                        isMotionPhoto = true,
                        videoOffset = videoOffset,
                        videoSize = videoSize,
                        presentationTimestampUs = timestampUs,
                        format = MotionPhotoFormat.MOTION_PHOTO_V2
                    )
                }
            }
        }

        return MotionPhotoInfo()
    }

    /**
     * Checks whether a JPEG's EXIF APP1 block contains Xiaomi's proprietary MicroVideo tag
     * (`0x8897 == 1`) in either IFD0 or Exif SubIFD (`0x8769`).
     */
    fun hasXiaomiMicroVideoExifTag(bytes: ByteArray): Boolean {
        if (bytes.size < 16 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) {
            return false
        }
        var pos = 2
        while (pos + 4 <= bytes.size) {
            if (bytes[pos] != 0xFF.toByte()) break
            while (pos < bytes.size && bytes[pos] == 0xFF.toByte()) pos++
            if (pos >= bytes.size) break
            val marker = bytes[pos].toInt() and 0xFF
            pos++
            if (marker == 0xDA || marker == 0xD9) break
            if (marker in 0xD0..0xD7 || marker == 0x01) continue
            if (pos + 2 > bytes.size) break
            val segLen = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > bytes.size) break

            if (marker == 0xE1 && segLen >= 16) {
                val payloadStart = pos + 2
                if (bytes[payloadStart] == 'E'.code.toByte() &&
                    bytes[payloadStart + 1] == 'x'.code.toByte() &&
                    bytes[payloadStart + 2] == 'i'.code.toByte() &&
                    bytes[payloadStart + 3] == 'f'.code.toByte() &&
                    bytes[payloadStart + 4] == 0.toByte() &&
                    bytes[payloadStart + 5] == 0.toByte()
                ) {
                    val tiffStart = payloadStart + 6
                    val tiffEnd = pos + segLen
                    if (checkTiffForXiaomiMicroVideo(bytes, tiffStart, tiffEnd)) {
                        return true
                    }
                }
            }
            pos += segLen
        }
        return false
    }

    private fun checkTiffForXiaomiMicroVideo(bytes: ByteArray, tiffStart: Int, tiffEnd: Int): Boolean {
        if (tiffEnd - tiffStart < 8) return false
        val bigEndian = when {
            bytes[tiffStart] == 'M'.code.toByte() && bytes[tiffStart + 1] == 'M'.code.toByte() -> true
            bytes[tiffStart] == 'I'.code.toByte() && bytes[tiffStart + 1] == 'I'.code.toByte() -> false
            else -> return false
        }
        if (readU16(bytes, tiffStart + 2, bigEndian) != 0x002A) return false
        val ifd0Rel = readU32(bytes, tiffStart + 4, bigEndian)
        if (ifd0Rel < 8L) return false

        val ifd0Result = scanIfdForXiaomiTag(bytes, tiffStart, tiffEnd, ifd0Rel, bigEndian)
        if (ifd0Result.foundXiaomiMicroVideo) return true
        val exifSubIfdRel = ifd0Result.exifSubIfdOffset
        if (exifSubIfdRel >= 8L) {
            return scanIfdForXiaomiTag(bytes, tiffStart, tiffEnd, exifSubIfdRel, bigEndian).foundXiaomiMicroVideo
        }
        return false
    }

    private data class IfdScanResult(
        val foundXiaomiMicroVideo: Boolean,
        val exifSubIfdOffset: Long
    )

    private fun scanIfdForXiaomiTag(
        bytes: ByteArray,
        tiffStart: Int,
        tiffEnd: Int,
        ifdRelOffset: Long,
        bigEndian: Boolean
    ): IfdScanResult {
        val ifdPosLong = tiffStart.toLong() + ifdRelOffset
        if (ifdPosLong < tiffStart || ifdPosLong + 2 > tiffEnd) {
            return IfdScanResult(false, -1L)
        }
        val ifdPos = ifdPosLong.toInt()
        val count = readU16(bytes, ifdPos, bigEndian)
        var exifSubIfd = -1L
        for (i in 0 until count) {
            val entryPos = ifdPos + 2 + i * 12
            if (entryPos + 12 > tiffEnd) break
            val tag = readU16(bytes, entryPos, bigEndian)
            val type = readU16(bytes, entryPos + 2, bigEndian)
            val cnt = readU32(bytes, entryPos + 4, bigEndian)
            if (tag == EXIF_TAG_SUB_IFD && cnt == 1L) {
                exifSubIfd = readU32(bytes, entryPos + 8, bigEndian)
            } else if (tag == XIAOMI_EXIF_TAG_MICRO_VIDEO && cnt == 1L) {
                val value = when (type) {
                    1, 6, 7 -> bytes[entryPos + 8].toInt() and 0xFF
                    3, 8 -> readU16(bytes, entryPos + 8, bigEndian)
                    4, 9 -> readU32(bytes, entryPos + 8, bigEndian).toInt()
                    else -> 0
                }
                if (value == 1) {
                    return IfdScanResult(true, exifSubIfd)
                }
            }
        }
        return IfdScanResult(false, exifSubIfd)
    }

    /**
     * Streaming fallback for Xiaomi files whose EXIF `0x8897=1` is set but XMP offset is missing.
     * Scans for a valid MP4/MOV `ftyp` box immediately following a JPEG EOI (`FF D9`), or the last
     * valid video `ftyp` box in the stream.
     */
    internal fun detectByXiaomiBinaryFallback(inputStream: InputStream, fileSize: Long): MotionPhotoInfo {
        if (fileSize <= 32) return MotionPhotoInfo()
        val chunkSize = 64 * 1024
        val overlap = 32
        val buf = ByteArray(chunkSize + overlap)
        var validLen = 0
        var filePos = 0L
        var bestEoiOffset = -1L
        var fallbackOffset = -1L

        while (true) {
            val read = inputStream.read(buf, validLen, chunkSize)
            if (read <= 0) break
            val total = validLen + read
            val searchLimit = total - 12
            var i = 4
            while (i <= searchLimit) {
                if (buf[i] == 'f'.code.toByte() &&
                    buf[i + 1] == 't'.code.toByte() &&
                    buf[i + 2] == 'y'.code.toByte() &&
                    buf[i + 3] == 'p'.code.toByte()
                ) {
                    val boxStart = i - 4
                    val boxSize = ((buf[boxStart].toInt() and 0xFF) shl 24) or
                        ((buf[boxStart + 1].toInt() and 0xFF) shl 16) or
                        ((buf[boxStart + 2].toInt() and 0xFF) shl 8) or
                        (buf[boxStart + 3].toInt() and 0xFF)
                    val brand = String(buf, i + 4, 4, Charsets.ISO_8859_1)
                    val absStart = filePos + boxStart
                    if (boxSize in 16..64 &&
                        brand in VIDEO_FTYP_BRANDS &&
                        absStart > 0L &&
                        absStart + boxSize < fileSize
                    ) {
                        val precededByEoi = boxStart >= 2 &&
                            buf[boxStart - 2] == 0xFF.toByte() &&
                            buf[boxStart - 1] == 0xD9.toByte()
                        if (precededByEoi && bestEoiOffset < 0L) {
                            bestEoiOffset = absStart
                        } else if (fallbackOffset < 0L) {
                            fallbackOffset = absStart
                        }
                    }
                }
                i++
            }

            if (bestEoiOffset > 0L) break

            val keep = minOf(overlap, total)
            System.arraycopy(buf, total - keep, buf, 0, keep)
            filePos += (total - keep)
            validLen = keep
        }

        val chosen = if (bestEoiOffset > 0L) bestEoiOffset else fallbackOffset
        if (chosen in 1L until fileSize) {
            return MotionPhotoInfo(
                isMotionPhoto = true,
                videoOffset = chosen,
                videoSize = fileSize - chosen,
                presentationTimestampUs = 0L,
                format = MotionPhotoFormat.XIAOMI_EXIF_FALLBACK
            )
        }
        return MotionPhotoInfo()
    }

    private fun extractPresentationTimestampUs(xmp: String): Long {
        val matcher = PRESENTATION_TIMESTAMP_PATTERN.matcher(xmp)
        if (matcher.find()) {
            val raw = matcher.group(1) ?: matcher.group(2)
            val parsed = raw?.toLongOrNull() ?: 0L
            if (parsed > 0L) return parsed
        }
        return 0L
    }

    private fun readUpTo(stream: InputStream, limit: Int): ByteArray {
        val buf = ByteArray(limit)
        var bytesRead = 0
        while (bytesRead < limit) {
            val read = stream.read(buf, bytesRead, limit - bytesRead)
            if (read <= 0) break
            bytesRead += read
        }
        return if (bytesRead < limit) buf.copyOf(bytesRead) else buf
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
}
