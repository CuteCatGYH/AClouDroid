package app.acloudroid.qwq.feature.photos.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.FileInputStream
import java.util.Locale

/**
 * CloudKit `CPLAsset` subtype metadata derived from local Android media properties.
 *
 * Verified empirically against real iCloud records via all-fields `/records/lookup` (ISS-100):
 * - Plain photo / plain video: `assetSubtype = 0`, `assetSubtypeV2 = 0`
 * - Panorama:                  `assetSubtype = 1`, `assetSubtypeV2 = 1`
 * - Live Photo:                `assetSubtype = 0`, `assetSubtypeV2 = 2` (set when companion video present)
 * - Screenshot:                `assetSubtype = 0`, `assetSubtypeV2 = 3`
 * - Slo-mo video:              `assetSubtype = 100`, `assetSubtypeV2 = 100`
 * - Time-lapse video:          `assetSubtype = 101`, `assetSubtypeV2 = 101`
 * - Screen recording video:    `assetSubtype = 0`, `assetSubtypeV2 = 102`
 */
data class UploadAssetSubtype(
    val assetSubtype: Int = 0,
    val assetSubtypeV2: Int = 0,
    val isScreenshot: Boolean = false
)

/**
 * Classifies local Android media into Apple CloudKit `itemType` UTIs (including RAW) and
 * `CPLAsset` smart-album subtypes (Screenshot, Screen Recording, Panorama, Slo-mo, Time-lapse).
 */
object UploadMediaClassifier {
    const val SUBTYPE_PANORAMA = 1
    const val SUBTYPE_V2_LIVE_PHOTO = 2
    const val SUBTYPE_V2_SCREENSHOT = 3
    const val SUBTYPE_SLOMO = 100
    const val SUBTYPE_TIMELAPSE = 101
    const val SUBTYPE_V2_SCREEN_RECORDING = 102

    private val SCREENSHOT_NAME_PREFIXES = listOf(
        "screenshot_", "screenshot-", "screenshots_", "screen_shot", "screencap", "截屏", "截图"
    )
    private val SCREEN_REC_NAME_PREFIXES = listOf(
        "screenrecorder", "screen_recording", "screenrecording",
        "screen-", "svid_", "rpreplay", "录屏", "屏幕录制"
    )
    private val SCREEN_REC_FOLDER_TOKENS = setOf(
        "screenrecords", "screenrecordings", "screen_recordings",
        "screen recordings", "screenrecorder", "screen recorder", "screenshots"
    )
    private val SLOMO_NAME_TOKENS = listOf("slow_", "slomo", "slo_mo", "ssm_")
    private val TIMELAPSE_NAME_TOKENS = listOf("timelapse", "time_lapse", "hyperlapse")

    fun hasScreenshotNamePrefix(filename: String): Boolean {
        val lower = filename.trim().lowercase(Locale.US)
        return SCREENSHOT_NAME_PREFIXES.any { lower.startsWith(it) }
    }

    fun hasScreenRecordingNamePrefix(filename: String): Boolean {
        val lower = filename.trim().lowercase(Locale.US)
        return SCREEN_REC_NAME_PREFIXES.any { lower.startsWith(it) }
    }

    /**
     * Resolves the Apple Uniform Type Identifier (UTI) written to `CPLMaster.itemType` and
     * `resOriginalFileType` (never a MIME type, see ISS-040). Supports RAW formats so Apple Photos
     * automatically places `.dng` / camera RAW uploads into the native "RAW" smart album.
     */
    fun resolveItemTypeUti(mimeType: String, filename: String): String {
        val mime = mimeType.trim().lowercase(Locale.US)
        val ext = filename.substringAfterLast('.', "").lowercase(Locale.US)

        if (mime == "video/quicktime" || ext == "mov") return "com.apple.quicktime-movie"
        if (mime.startsWith("video/") || ext in setOf("mp4", "m4v", "3gp", "mkv", "webm")) {
            return "public.mpeg-4"
        }

        // Camera RAW UTIs (verified `dji_fly_*.DNG` -> `com.adobe.raw-image` on CloudKit).
        when (ext) {
            "dng" -> return "com.adobe.raw-image"
            "arw" -> return "com.sony.arw-raw-image"
            "cr2" -> return "com.canon.cr2-raw-image"
            "cr3" -> return "com.canon.cr3-raw-image"
            "nef" -> return "com.nikon.raw-image"
            "orf" -> return "com.olympus.raw-image"
            "raf" -> return "com.fuji.raw-image"
            "rw2" -> return "com.panasonic.rw2-raw-image"
        }
        if (mime == "image/x-adobe-dng" || mime == "image/dng") return "com.adobe.raw-image"

        return when {
            mime == "image/png" || ext == "png" -> "public.png"
            mime == "image/gif" || ext == "gif" -> "com.compuserve.gif"
            mime == "image/webp" || ext == "webp" -> "org.webmproject.webp"
            mime == "image/heic" || mime == "image/heif" || ext == "heic" || ext == "heif" -> "public.heic"
            else -> "public.jpeg"
        }
    }

    /**
     * Pure classification logic (JVM unit-testable) mapping Android media signals to CloudKit subtypes.
     */
    fun classify(
        isVideo: Boolean,
        isLivePhoto: Boolean,
        filename: String,
        relativePath: String? = null,
        bucketName: String? = null,
        width: Int = 0,
        height: Int = 0,
        cameraMake: String? = null,
        cameraModel: String? = null,
        videoFrameRate: Double? = null,
        hasGpanoXmp: Boolean = false
    ): UploadAssetSubtype {
        val lowerName = filename.trim().lowercase(Locale.US)
        val pathSegments = buildPathSegments(relativePath, bucketName)

        if (isVideo) {
            val isScreenRecFolder = pathSegments.any { it in SCREEN_REC_FOLDER_TOKENS }
            val isScreenRecName = SCREEN_REC_NAME_PREFIXES.any { lowerName.startsWith(it) }
            if (isScreenRecFolder || isScreenRecName) {
                return UploadAssetSubtype(
                    assetSubtype = 0,
                    assetSubtypeV2 = SUBTYPE_V2_SCREEN_RECORDING
                )
            }

            val fps = videoFrameRate ?: 0.0
            val isSlomoName = SLOMO_NAME_TOKENS.any { lowerName.contains(it) }
            if (fps >= 100.0 || (isSlomoName && fps >= 60.0)) {
                return UploadAssetSubtype(
                    assetSubtype = SUBTYPE_SLOMO,
                    assetSubtypeV2 = SUBTYPE_SLOMO
                )
            }

            if (TIMELAPSE_NAME_TOKENS.any { lowerName.contains(it) }) {
                return UploadAssetSubtype(
                    assetSubtype = SUBTYPE_TIMELAPSE,
                    assetSubtypeV2 = SUBTYPE_TIMELAPSE
                )
            }

            return UploadAssetSubtype()
        }

        if (isLivePhoto) {
            // Live Photo uses `assetSubtypeV2 = 2` (assigned in Go when companion video uploads).
            return UploadAssetSubtype()
        }

        val inScreenshotFolder = pathSegments.any { it == "screenshots" }
        val hasScreenshotName = SCREENSHOT_NAME_PREFIXES.any { lowerName.startsWith(it) }
        val noCameraExif = cameraMake.isNullOrBlank() && cameraModel.isNullOrBlank()
        if (inScreenshotFolder || (hasScreenshotName && noCameraExif)) {
            return UploadAssetSubtype(
                assetSubtype = 0,
                assetSubtypeV2 = SUBTYPE_V2_SCREENSHOT,
                isScreenshot = true
            )
        }

        val aspectRatio = if (width > 0 && height > 0) {
            maxOf(width, height).toDouble() / minOf(width, height).toDouble()
        } else {
            0.0
        }
        val isPanoName = lowerName.contains("pano")
        if (hasGpanoXmp || (isPanoName && aspectRatio >= 2.0)) {
            return UploadAssetSubtype(
                assetSubtype = SUBTYPE_PANORAMA,
                assetSubtypeV2 = SUBTYPE_PANORAMA
            )
        }

        return UploadAssetSubtype()
    }

    /**
     * Queries MediaStore `RELATIVE_PATH` and `BUCKET_DISPLAY_NAME` for a local URI, returning
     * `(relativePath, bucketDisplayName)` (both nullable on non-MediaStore URIs).
     */
    fun queryPathHints(context: Context, uri: Uri): Pair<String?, String?> {
        if (uri.scheme == "file") {
            val parent = uri.path?.substringBeforeLast('/', "")
            val bucket = parent?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            return parent to bucket
        }
        if (uri.scheme != "content") return null to null

        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        } else {
            arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        }
        return try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return null to null
                val relOrData = cursor.getString(0)
                val bucket = cursor.getString(1)
                relOrData to bucket
            } ?: (null to null)
        } catch (_: Exception) {
            null to null
        }
    }

    /**
     * Fast header check (<= 64 KiB) for Google Photo Sphere / Panorama XMP tags (`GPano:`).
     * Only meant to be called on wide-aspect non-screenshot images to keep normal uploads zero-cost.
     */
    fun hasGpanoXmp(context: Context, uri: Uri): Boolean {
        val stream = try {
            if (uri.scheme == "file" && uri.path != null) {
                FileInputStream(uri.path!!)
            } else {
                context.contentResolver.openInputStream(uri)
            }
        } catch (_: Exception) {
            null
        } ?: return false

        return try {
            stream.use { input ->
                val buf = ByteArray(64 * 1024)
                var total = 0
                while (total < buf.size) {
                    val n = input.read(buf, total, buf.size - total)
                    if (n <= 0) break
                    total += n
                }
                if (total <= 0) return false
                val text = String(buf, 0, total, Charsets.ISO_8859_1)
                text.contains("GPano:UsePanoramaViewer", ignoreCase = true) ||
                    text.contains("GPano:ProjectionType", ignoreCase = true)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun buildPathSegments(relativePath: String?, bucketName: String?): List<String> {
        val out = mutableListOf<String>()
        if (!relativePath.isNullOrBlank()) {
            relativePath.split('/', '\\').forEach { seg ->
                val cleaned = seg.trim().lowercase(Locale.US)
                if (cleaned.isNotEmpty()) out.add(cleaned)
            }
        }
        if (!bucketName.isNullOrBlank()) {
            out.add(bucketName.trim().lowercase(Locale.US))
        }
        return out
    }
}
