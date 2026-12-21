package app.acloudroid.qwq.feature.photos.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import app.acloudroid.qwq.data.settings.LivePhotoDownloadFormat
import app.acloudroid.qwq.di.appContainer
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.util.AppleUrlPolicy
import app.acloudroid.qwq.util.BoundedBitmapDecoder
import app.acloudroid.qwq.util.SafeFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection

object MediaStoreDownloader {
    private const val TAG = "MediaStoreDownloader"
    /** Align with AGENTS.md §6.1.1 (CDN signed URLs expire in 15~18 min). */
    private const val URL_MAX_AGE_MS = 12 * 60 * 1000L
    private const val MAX_LIVE_COMPONENT_BYTES = 128L * 1024L * 1024L
    private const val MAX_MOTION_STILL_LONG_EDGE = 4096
    private const val SHARE_CACHE_DIR_NAME = "photo_share"
    private const val SHARE_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private const val SHARE_CACHE_MAX_BYTES = 250L * 1024L * 1024L
    private const val SHARE_CACHE_MAX_FILES = 30
    private const val PUBLIC_DOWNLOAD_FOLDER = "AClouDroid"

    fun pruneExpiredShareCache(context: Context) {
        val shareRoot = File(context.cacheDir, SHARE_CACHE_DIR_NAME)
        if (!shareRoot.exists()) return
        pruneShareCache(shareRoot, keepFile = null)
    }

    fun clearShareCache(context: Context) {
        runCatching {
            val shareRoot = File(context.cacheDir, SHARE_CACHE_DIR_NAME)
            if (shareRoot.exists()) {
                shareRoot.deleteRecursively()
            }
        }
    }

    /**
     * Prepares a shareable [FileProvider] URI for [photo] inside `cacheDir/photo_share/` without
     * inserting duplicate copies into the user's system gallery (MediaStore).
     *
     * Re-sharing the same asset immediately reuses the cached file (zero network / zero re-pack).
     */
    suspend fun prepareShareFile(
        context: Context,
        photo: PhotoAssetEntity,
        repository: PhotoRepository
    ): Result<Pair<Uri, String>> = withContext(Dispatchers.IO) {
        try {
            val latestPhoto = runCatching {
                repository.getPhotosByIds(listOf(photo.id)).firstOrNull()
            }.getOrNull() ?: photo

            val isVideo = latestPhoto.mediaType == "VIDEO" ||
                latestPhoto.filename.endsWith(".mp4", ignoreCase = true) ||
                latestPhoto.filename.endsWith(".mov", ignoreCase = true)
            val isLivePhoto = !isVideo && (
                latestPhoto.mediaType == "LIVE_PHOTO" || !latestPhoto.videoComplUrl.isNullOrBlank()
                )
            val packMode = if (isLivePhoto) resolveDownloadPackMode(context) else null

            val shareDisplayName = if (isLivePhoto && packMode != null) {
                MotionPhotoPacker.suggestedFilename(latestPhoto.filename, packMode)
            } else {
                latestPhoto.filename
            }
            val safeDisplayName = SafeFileName.sanitizeFileName(shareDisplayName, "media")
            val cacheKeyRaw = buildString {
                append(latestPhoto.id)
                if (packMode != null) append("_").append(packMode.name)
                if (!latestPhoto.recordChangeTag.isNullOrBlank()) {
                    append("_").append(latestPhoto.recordChangeTag.hashCode())
                }
            }
            val safeKeyDirName = SafeFileName.sanitizeFileName(cacheKeyRaw, latestPhoto.id.hashCode().toString())
            val shareRoot = File(context.cacheDir, SHARE_CACHE_DIR_NAME).apply { mkdirs() }
            val itemDir = SafeFileName.resolveChildSafely(shareRoot, safeKeyDirName).apply { mkdirs() }
            val targetFile = SafeFileName.resolveChildSafely(itemDir, safeDisplayName)

            val resolvedMime = when {
                isVideo -> if (safeDisplayName.endsWith(".mov", ignoreCase = true)) "video/quicktime" else "video/mp4"
                isLivePhoto -> "image/jpeg"
                safeDisplayName.endsWith(".heic", ignoreCase = true) -> "image/heic"
                safeDisplayName.endsWith(".png", ignoreCase = true) -> "image/png"
                else -> "image/jpeg"
            }

            val nowMs = System.currentTimeMillis()
            if (targetFile.isFile && targetFile.length() > 0L) {
                val ageMs = nowMs - targetFile.lastModified()
                if (ageMs <= SHARE_CACHE_TTL_MS) {
                    targetFile.setLastModified(nowMs)
                    pruneShareCache(shareRoot, keepFile = targetFile)
                    Log.i(TAG, "Reusing cached share file for ${latestPhoto.filename}: ${targetFile.absolutePath} (${targetFile.length()}B)")
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", targetFile, targetFile.name)
                    return@withContext Result.success(uri to resolvedMime)
                } else {
                    runCatching { targetFile.delete() }
                }
            }

            // Use existing URLs directly whenever present; HTTP 403/410 triggers automatic force-refresh
            // inside fetchUrlBytes / downloadUrlToTempFile, avoiding unnecessary 20s stalls on stale snapshots.
            var downloadUrl = latestPhoto.originalUrl ?: latestPhoto.medUrl ?: latestPhoto.thumbUrl
            var videoComplUrl = latestPhoto.videoComplUrl
            if (downloadUrl.isNullOrBlank() || (isLivePhoto && videoComplUrl.isNullOrBlank())) {
                val refreshed = repository.refreshUrlsForMaster(latestPhoto.masterId, force = true).getOrNull()
                if (refreshed != null) {
                    downloadUrl = refreshed.originalUrl ?: refreshed.medUrl ?: refreshed.thumbUrl ?: downloadUrl
                    if (!refreshed.videoComplUrl.isNullOrBlank()) {
                        videoComplUrl = refreshed.videoComplUrl
                    }
                }
            }
            if (downloadUrl.isNullOrBlank()) {
                return@withContext Result.failure(Exception("无法获取有效的照片/视频下载链接"))
            }

            val tmpFile = File(itemDir, ".tmp_${System.nanoTime()}_$safeDisplayName")
            var finalFile = targetFile
            var finalMime = resolvedMime
            try {
                var prepared = false
                if (isLivePhoto && !videoComplUrl.isNullOrBlank() && packMode != null) {
                    val packed = downloadMotionPhotoToFile(
                        context = context,
                        photo = latestPhoto,
                        repository = repository,
                        destFile = tmpFile,
                        photoUrl = downloadUrl,
                        videoUrl = videoComplUrl,
                        refreshIfStale = false,
                        packMode = packMode
                    )
                    if (packed.isSuccess && tmpFile.length() > 0L) {
                        prepared = true
                    } else {
                        Log.w(TAG, "Share motion photo packing failed, falling back to static photo", packed.exceptionOrNull())
                        tmpFile.delete()
                        val fallbackName = SafeFileName.sanitizeFileName(latestPhoto.filename, "photo.jpg")
                        finalFile = SafeFileName.resolveChildSafely(itemDir, fallbackName)
                        finalMime = when {
                            fallbackName.endsWith(".heic", ignoreCase = true) -> "image/heic"
                            fallbackName.endsWith(".png", ignoreCase = true) -> "image/png"
                            else -> "image/jpeg"
                        }
                    }
                }

                if (!prepared) {
                    val dl = downloadUrlToFile(
                        initialUrl = downloadUrl,
                        destFile = tmpFile,
                        filename = latestPhoto.filename,
                        isVideo = isVideo,
                        masterId = latestPhoto.masterId,
                        repository = repository
                    )
                    if (dl.isFailure) {
                        return@withContext Result.failure(dl.exceptionOrNull() ?: Exception("准备分享文件失败"))
                    }
                    if (isVideo) {
                        try {
                            ParcelFileDescriptor.open(tmpFile, ParcelFileDescriptor.MODE_READ_WRITE).use { pfd ->
                                val report = com.getup.icloudcore.Icloudcore
                                    .injectAndroidVideoMetadataFD(pfd.detachFd().toLong())
                                Log.i(TAG, "android metadata for shared video ${latestPhoto.filename}: $report")
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "android metadata injection failed for shared video ${latestPhoto.filename}", e)
                        }
                    }
                }

                if (finalFile.exists()) finalFile.delete()
                if (!tmpFile.renameTo(finalFile)) {
                    tmpFile.copyTo(finalFile, overwrite = true)
                    tmpFile.delete()
                }
                finalFile.setLastModified(System.currentTimeMillis())
                pruneShareCache(shareRoot, keepFile = finalFile)

                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", finalFile, finalFile.name)
                Log.i(TAG, "Prepared share file for ${latestPhoto.filename}: ${finalFile.absolutePath} (${finalFile.length()}B)")
                Result.success(uri to finalMime)
            } finally {
                if (tmpFile.exists()) runCatching { tmpFile.delete() }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to prepare share file for ${photo.filename}", e)
            Result.failure(e)
        }
    }

    private suspend fun downloadUrlToFile(
        initialUrl: String,
        destFile: File,
        filename: String,
        isVideo: Boolean,
        masterId: String,
        repository: PhotoRepository
    ): Result<File> {
        var currentUrl = initialUrl
        var connection = AppleUrlPolicy.openValidatedConnection(
            initialUrl = currentUrl,
            connectTimeoutMs = 30000,
            readTimeoutMs = 60000,
            userAgent = "Mozilla/5.0"
        )
        try {
            val firstCode = connection.responseCode
            if (firstCode == HttpURLConnection.HTTP_GONE || firstCode == HttpURLConnection.HTTP_FORBIDDEN) {
                Log.w(TAG, "Share URL returned $firstCode, refreshing URL for master=$masterId...")
                connection.disconnect()
                val refreshed = repository.refreshUrlsForMaster(masterId, force = true).getOrNull()
                val newUrl = if (isVideo) {
                    refreshed?.originalUrl ?: refreshed?.videoComplUrl
                } else {
                    refreshed?.originalUrl ?: refreshed?.medUrl ?: refreshed?.thumbUrl
                }
                if (newUrl.isNullOrBlank()) {
                    return Result.failure(Exception("HTTP $firstCode 下载 $filename 失败"))
                }
                currentUrl = newUrl
                connection = AppleUrlPolicy.openValidatedConnection(
                    initialUrl = currentUrl,
                    connectTimeoutMs = 30000,
                    readTimeoutMs = 60000,
                    userAgent = "Mozilla/5.0"
                )
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return Result.failure(Exception("HTTP ${connection.responseCode} 下载 $filename 失败"))
            }

            connection.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            return Result.success(destFile)
        } finally {
            connection.disconnect()
        }
    }

    private fun pruneShareCache(shareRoot: File, keepFile: File?) {
        runCatching {
            val nowMs = System.currentTimeMillis()
            val allFiles = shareRoot.walkTopDown()
                .filter { it.isFile }
                .sortedByDescending { it.lastModified() }
                .toList()
            var totalBytes = 0L
            var keptCount = 0
            for (file in allFiles) {
                val isKeep = keepFile != null && file.absolutePath == keepFile.absolutePath
                val isStaleTemp = file.name.startsWith(".tmp_") && (nowMs - file.lastModified() > 60L * 60L * 1000L)
                val isExpired = !isKeep && (nowMs - file.lastModified() > SHARE_CACHE_TTL_MS)
                val len = file.length()
                if (isKeep || (!isStaleTemp && !isExpired && !file.name.startsWith(".tmp_") && keptCount < SHARE_CACHE_MAX_FILES && totalBytes + len <= SHARE_CACHE_MAX_BYTES)) {
                    totalBytes += len
                    keptCount++
                } else if (!file.name.startsWith(".tmp_") || isStaleTemp) {
                    val parent = file.parentFile
                    file.delete()
                    if (parent != null && parent != shareRoot && parent.listFiles().isNullOrEmpty()) {
                        parent.delete()
                    }
                }
            }
            // Remove any leftover empty subdirectories
            shareRoot.listFiles()?.forEach { child ->
                if (child.isDirectory && child.listFiles().isNullOrEmpty()) {
                    child.delete()
                }
            }
        }
    }

    suspend fun downloadAsset(
        context: Context,
        photo: PhotoAssetEntity,
        repository: PhotoRepository,
        customRelativePath: String? = null,
        showNotification: Boolean = true,
        onProgress: ((progressPercent: Int, downloadedBytes: Long) -> Unit)? = null
    ): Result<Uri> = withContext(Dispatchers.IO) {
        val notificationId = photo.id.hashCode()
        if (showNotification) {
            app.acloudroid.qwq.feature.photos.work.DownloadNotificationHelper.showProgress(
                context,
                notificationId,
                photo.filename,
                -1,
                0L
            )
        }

        val progressHandler: (Int, Long) -> Unit = { percent, bytes ->
            onProgress?.invoke(percent, bytes)
            if (showNotification) {
                app.acloudroid.qwq.feature.photos.work.DownloadNotificationHelper.showProgress(
                    context,
                    notificationId,
                    photo.filename,
                    percent,
                    bytes
                )
            }
        }

        try {
            val latestPhoto = runCatching {
                repository.getPhotosByIds(listOf(photo.id)).firstOrNull()
            }.getOrNull() ?: photo
            var downloadUrl = latestPhoto.originalUrl ?: latestPhoto.medUrl ?: latestPhoto.thumbUrl
            var videoComplUrl = latestPhoto.videoComplUrl
            val isLivePhoto = latestPhoto.mediaType == "LIVE_PHOTO" || !videoComplUrl.isNullOrBlank()

            // Only pre-refresh URLs when a required URL is missing; otherwise try existing URLs
            // directly and let HTTP 403/410 trigger automatic force-refresh without stalling.
            if (downloadUrl.isNullOrBlank() || (isLivePhoto && videoComplUrl.isNullOrBlank())) {
                Log.i(TAG, "Download URL missing for master=${latestPhoto.masterId}, refreshing URLs...")
                val refreshed = repository.refreshUrlsForMaster(latestPhoto.masterId, force = true)
                if (refreshed.isSuccess) {
                    val urls = refreshed.getOrNull()
                    downloadUrl = urls?.originalUrl ?: urls?.medUrl ?: urls?.thumbUrl ?: downloadUrl
                    if (urls != null && !urls.videoComplUrl.isNullOrBlank()) {
                        videoComplUrl = urls.videoComplUrl
                    }
                }
            }

            if (downloadUrl.isNullOrBlank()) {
                val err = Exception("无法获取有效的照片/视频下载链接")
                app.acloudroid.qwq.feature.photos.work.DownloadNotificationHelper.showFailed(
                    context,
                    notificationId,
                    photo.filename,
                    err.message
                )
                return@withContext Result.failure(err)
            }

            val isVideo = photo.mediaType == "VIDEO" ||
                photo.filename.endsWith(".mp4", ignoreCase = true) ||
                photo.filename.endsWith(".mov", ignoreCase = true)

            // If it is a Live Photo and we have videoComplUrl, save as a single Motion Photo file!
            if (!isVideo && isLivePhoto && !videoComplUrl.isNullOrBlank()) {
                Log.i(TAG, "Downloading Live Photo as single Motion Photo for ${photo.filename}...")
                val motionResult = downloadLivePhotoMotionPhoto(
                    context = context,
                    photoUrl = downloadUrl,
                    videoUrl = videoComplUrl,
                    photo = photo,
                    repository = repository,
                    customRelativePath = customRelativePath,
                    onProgress = progressHandler
                )
                if (motionResult.isSuccess) {
                    val uri = motionResult.getOrThrow()
                    if (showNotification) {
                        app.acloudroid.qwq.feature.photos.work.DownloadNotificationHelper.showFinished(
                            context,
                            notificationId,
                            photo.filename,
                            uri
                        )
                    }
                    return@withContext motionResult
                } else {
                    Log.w(TAG, "Motion photo packing failed, falling back to static photo download", motionResult.exceptionOrNull())
                }
            }

            val photoMimeType = when {
                isVideo -> if (photo.filename.endsWith(".mov", ignoreCase = true)) "video/quicktime" else "video/mp4"
                photo.filename.endsWith(".heic", ignoreCase = true) -> "image/heic"
                photo.filename.endsWith(".png", ignoreCase = true) -> "image/png"
                else -> "image/jpeg"
            }

            val relativePhotoPath = if (!customRelativePath.isNullOrBlank()) {
                if (isVideo && customRelativePath.startsWith(Environment.DIRECTORY_PICTURES)) {
                    customRelativePath.replaceFirst(Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_MOVIES)
                } else {
                    customRelativePath
                }
            } else if (isVideo) {
                Environment.DIRECTORY_MOVIES + "/$PUBLIC_DOWNLOAD_FOLDER"
            } else {
                Environment.DIRECTORY_PICTURES + "/$PUBLIC_DOWNLOAD_FOLDER"
            }

            val downloadResult = downloadSingleFile(
                context = context,
                url = downloadUrl,
                filename = photo.filename,
                mimeType = photoMimeType,
                relativePath = relativePhotoPath,
                isVideo = isVideo,
                assetDate = photo.assetDate,
                masterId = photo.masterId,
                repository = repository,
                expectedSize = photo.size,
                onProgress = progressHandler
            )

            if (downloadResult.isSuccess) {
                val uri = downloadResult.getOrThrow()
                if (showNotification) {
                    app.acloudroid.qwq.feature.photos.work.DownloadNotificationHelper.showFinished(
                        context,
                        notificationId,
                        photo.filename,
                        uri
                    )
                }
            } else if (showNotification) {
                app.acloudroid.qwq.feature.photos.work.DownloadNotificationHelper.showFailed(
                    context,
                    notificationId,
                    photo.filename,
                    downloadResult.exceptionOrNull()?.message
                )
            }

            downloadResult
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download asset", e)
            if (showNotification) {
                app.acloudroid.qwq.feature.photos.work.DownloadNotificationHelper.showFailed(
                    context,
                    notificationId,
                    photo.filename,
                    e.message
                )
            }
            Result.failure(e)
        }
    }

    /**
     * Resolves the effective [MotionPhotoPackMode] for user-initiated gallery downloads based on
     * user preference (`LivePhotoDownloadFormat`) and device manufacturer / MIUI-HyperOS detection.
     */
    internal fun resolveDownloadPackMode(context: Context): MotionPhotoPackMode {
        val pref = runCatching {
            context.applicationContext.appContainer().appSettings.livePhotoDownloadFormat.value
        }.getOrDefault(LivePhotoDownloadFormat.AUTO)
        return when (pref) {
            LivePhotoDownloadFormat.UNIVERSAL -> MotionPhotoPackMode.UNIVERSAL
            LivePhotoDownloadFormat.XIAOMI_NATIVE -> MotionPhotoPackMode.XIAOMI_NATIVE
            LivePhotoDownloadFormat.AUTO -> {
                val miuiVersion = readMiuiVersionName()
                if (MotionPhotoPacker.isXiaomiFamilyDevice(Build.MANUFACTURER, Build.BRAND, miuiVersion)) {
                    MotionPhotoPackMode.XIAOMI_NATIVE
                } else {
                    MotionPhotoPackMode.UNIVERSAL
                }
            }
        }
    }

    private fun readMiuiVersionName(): String? = runCatching {
        val sp = Class.forName("android.os.SystemProperties")
        val get = sp.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, "ro.miui.ui.version.name", "") as? String)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /**
     * Downloads the still image and paired companion video for a Live Photo and packs them into
     * [destFile] as a single Motion Photo / Xiaomi Dynamic Photo JPEG (pixels rotated upright,
     * EXIF preserved, `0x8897=1` injected, unified XMP written, and companion video appended).
     */
    internal suspend fun downloadMotionPhotoToFile(
        context: Context,
        photo: PhotoAssetEntity,
        repository: PhotoRepository,
        destFile: File,
        photoUrl: String? = photo.originalUrl ?: photo.medUrl ?: photo.thumbUrl,
        videoUrl: String? = photo.videoComplUrl,
        refreshIfStale: Boolean = true,
        packMode: MotionPhotoPackMode = MotionPhotoPackMode.UNIVERSAL,
        onProgress: ((progressPercent: Int, downloadedBytes: Long) -> Unit)? = null,
        isCanceled: (() -> Boolean)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        var resolvedPhotoUrl = photoUrl
        var resolvedVideoUrl = videoUrl
        val isStale = refreshIfStale && (
            resolvedPhotoUrl.isNullOrBlank() ||
                resolvedVideoUrl.isNullOrBlank() ||
                photo.sessionGeneration != repository.currentSessionGeneration() ||
                (System.currentTimeMillis() - photo.urlFetchedAt > URL_MAX_AGE_MS)
            )
        if (isStale) {
            val refreshed = repository.refreshUrlsForMaster(photo.masterId, force = true).getOrNull()
            if (refreshed != null) {
                resolvedPhotoUrl = refreshed.originalUrl ?: refreshed.medUrl ?: refreshed.thumbUrl ?: resolvedPhotoUrl
                if (!refreshed.videoComplUrl.isNullOrBlank()) {
                    resolvedVideoUrl = refreshed.videoComplUrl
                }
            }
        }
        if (resolvedPhotoUrl.isNullOrBlank() || resolvedVideoUrl.isNullOrBlank()) {
            return@withContext Result.failure(Exception("实况照片缺少原图或伴随视频链接"))
        }
        if (isCanceled?.invoke() == true) {
            return@withContext Result.failure(Exception("下载已取消"))
        }

        val photoBytes = fetchUrlBytes(
            initialUrl = resolvedPhotoUrl,
            masterId = photo.masterId,
            repository = repository,
            isVideo = false,
            fallbackSize = if (photo.size > 0) photo.size / 4 else 0L,
            onProgress = { p, bytes ->
                val calcPercent = if (p >= 0) (p * 0.3).toInt().coerceIn(0, 30) else -1
                onProgress?.invoke(calcPercent, bytes)
            },
            isCanceled = isCanceled
        ) ?: return@withContext Result.failure(Exception("无法获取静态原图数据"))

        val videoBytes = fetchUrlBytes(
            initialUrl = resolvedVideoUrl,
            masterId = photo.masterId,
            repository = repository,
            isVideo = true,
            fallbackSize = photo.size,
            onProgress = { p, bytes ->
                val calcPercent = if (p >= 0) (30 + p * 0.7).toInt().coerceIn(30, 100) else -1
                onProgress?.invoke(calcPercent, photoBytes.size.toLong() + bytes)
            },
            isCanceled = isCanceled
        ) ?: return@withContext Result.failure(Exception("无法获取实况视频数据"))

        if (!MotionPhotoPacker.isValidVideoContainer(videoBytes)) {
            val headHex = videoBytes.take(16).joinToString("") { "%02x".format(it) }
            Log.w(
                TAG,
                "Companion video bytes failed container validation for master=${photo.masterId}: size=${videoBytes.size}, head=$headHex"
            )
            return@withContext Result.failure(Exception("实况伴生视频格式无效"))
        }

        packLivePhotoBytesToFile(photoBytes, videoBytes, destFile, context.cacheDir, packMode)
    }

    internal fun packLivePhotoBytesToFile(
        photoBytes: ByteArray,
        videoBytes: ByteArray,
        destFile: File,
        tempDir: File,
        packMode: MotionPhotoPackMode = MotionPhotoPackMode.UNIVERSAL
    ): Result<File> {
        val isJpeg = isJpegBytes(photoBytes)
        var jpegBytes = if (isJpeg) {
            // When photoBytes is already a valid JPEG, pass it through directly to preserve original resolution,
            // avoid BitmapFactory decode truncation (which fills bottom half with black), and eliminate re-compression overhead.
            photoBytes
        } else {
            val srcExif = try {
                ExifInterface(ByteArrayInputStream(photoBytes))
            } catch (e: Exception) {
                Log.w(TAG, "Failed to parse EXIF from photoBytes", e)
                null
            }

            val orientation = srcExif?.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            ) ?: ExifInterface.ORIENTATION_NORMAL

            // Decode Bitmap with bounded long edge and physically rotate pixels so image is upright.
            var bitmap = BoundedBitmapDecoder.decodeSampledBitmap(photoBytes, MAX_MOTION_STILL_LONG_EDGE)
                ?: return Result.failure(Exception("静态图解码失败"))

            val degrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }

            if (degrees != 0f) {
                val matrix = Matrix().apply { postRotate(degrees) }
                val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                if (rotated != bitmap) {
                    bitmap.recycle()
                    bitmap = rotated
                }
            }

            if (srcExif != null) {
                tempDir.mkdirs()
                val exifTemp = File.createTempFile("mp_exif_", ".jpg", tempDir)
                try {
                    FileOutputStream(exifTemp).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                    }
                    bitmap.recycle()
                    val dstExif = ExifInterface(exifTemp.absolutePath)
                    copyExifAttributes(srcExif, dstExif)
                    exifTemp.readBytes()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to copy EXIF attributes to Motion Photo JPEG", e)
                    exifTemp.takeIf { it.exists() && it.length() > 0L }?.readBytes()
                        ?: ByteArrayOutputStream().also { out ->
                            if (!bitmap.isRecycled) {
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                                bitmap.recycle()
                            }
                        }.toByteArray()
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    exifTemp.delete()
                }
            } else {
                val baos = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, baos)
                bitmap.recycle()
                baos.toByteArray()
            }
        }

        destFile.parentFile?.mkdirs()
        val destTemp = File(destFile.parentFile, "${destFile.name}.tmp")
        return try {
            FileOutputStream(destTemp).use { out ->
                MotionPhotoPacker.pack(jpegBytes, videoBytes, out, mode = packMode)
                out.flush()
            }
            if (!destTemp.renameTo(destFile)) {
                destTemp.copyTo(destFile, overwrite = true)
                destTemp.delete()
            }
            Result.success(destFile)
        } catch (e: Exception) {
            destTemp.delete()
            Result.failure(e)
        }
    }

    private suspend fun downloadLivePhotoMotionPhoto(
        context: Context,
        photoUrl: String,
        videoUrl: String,
        photo: PhotoAssetEntity,
        repository: PhotoRepository,
        customRelativePath: String? = null,
        onProgress: ((progressPercent: Int, downloadedBytes: Long) -> Unit)? = null
    ): Result<Uri> {
        val tempMotionFile = File.createTempFile("mp_media_", ".jpg", context.cacheDir)
        try {
            val packMode = resolveDownloadPackMode(context)
            val packed = downloadMotionPhotoToFile(
                context = context,
                photo = photo,
                repository = repository,
                destFile = tempMotionFile,
                photoUrl = photoUrl,
                videoUrl = videoUrl,
                refreshIfStale = false,
                packMode = packMode,
                onProgress = onProgress
            )
            if (packed.isFailure) {
                return Result.failure(packed.exceptionOrNull() ?: Exception("打包 Motion Photo 失败"))
            }

            val motionFilename = MotionPhotoPacker.suggestedFilename(photo.filename, packMode)
            val relativePath = customRelativePath?.takeIf { it.isNotBlank() }
                ?: (Environment.DIRECTORY_PICTURES + "/$PUBLIC_DOWNLOAD_FOLDER")

            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, motionFilename)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                if (photo.assetDate > 0) {
                    put(MediaStore.MediaColumns.DATE_TAKEN, photo.assetDate)
                    put(MediaStore.MediaColumns.DATE_ADDED, photo.assetDate / 1000)
                    put(MediaStore.MediaColumns.DATE_MODIFIED, photo.assetDate / 1000)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(collection, contentValues)
                ?: return Result.failure(Exception("创建 Motion Photo MediaStore 记录失败"))

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    tempMotionFile.inputStream().use { input -> input.copyTo(out) }
                } ?: return Result.failure(Exception("无法打开 Motion Photo 输出流"))
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                return Result.failure(e)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }

            Log.i(TAG, "Successfully saved Live Photo ($packMode) as $motionFilename to $uri")
            return Result.success(uri)
        } finally {
            tempMotionFile.delete()
        }
    }

    private fun copyExifAttributes(srcExif: ExifInterface, dstExif: ExifInterface) {
        val exifTags = arrayOf(
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_SOFTWARE,
            ExifInterface.TAG_LENS_MAKE,
            ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_LENS_SPECIFICATION,
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME,
            ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
            ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
            ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
            ExifInterface.TAG_FLASH,
            ExifInterface.TAG_WHITE_BALANCE,
            ExifInterface.TAG_EXPOSURE_PROGRAM,
            ExifInterface.TAG_METERING_MODE,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_PROCESSING_METHOD,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP
        )

        for (tag in exifTags) {
            val value = srcExif.getAttribute(tag)
            if (!value.isNullOrBlank()) {
                dstExif.setAttribute(tag, value)
            }
        }

        // Reset Orientation to NORMAL (1) because we physically rotated the bitmap pixels upright
        dstExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        try {
            dstExif.saveAttributes()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save EXIF attributes", e)
        }
    }

    private fun isJpegBytes(bytes: ByteArray): Boolean {
        return bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
    }

    private suspend fun fetchUrlBytes(
        initialUrl: String,
        masterId: String,
        repository: PhotoRepository,
        isVideo: Boolean,
        fallbackSize: Long = 0L,
        onProgress: ((progressPercent: Int, downloadedBytes: Long) -> Unit)? = null,
        isCanceled: (() -> Boolean)? = null
    ): ByteArray? {
        var currentUrl = initialUrl
        var connection = AppleUrlPolicy.openValidatedConnection(
            initialUrl = currentUrl,
            connectTimeoutMs = 30000,
            readTimeoutMs = 60000,
            userAgent = "Mozilla/5.0"
        )

        if (connection.responseCode == HttpURLConnection.HTTP_GONE ||
            connection.responseCode == HttpURLConnection.HTTP_FORBIDDEN
        ) {
            Log.w(
                TAG,
                "fetchUrlBytes HTTP ${connection.responseCode} (isLivePhotoVideo=$isVideo) for master=$masterId, refreshing URLs..."
            )
            connection.disconnect()
            val refreshed = repository.refreshUrlsForMaster(masterId, force = true).getOrNull()
            // `fetchUrlBytes` is exclusively used for Live Photo components: companion video MUST
            // retry with `videoComplUrl`, NEVER `originalUrl` (which is the still HEIC/JPEG image!).
            val newUrl = if (isVideo) {
                refreshed?.videoComplUrl
            } else {
                refreshed?.originalUrl ?: refreshed?.medUrl
            }
            if (!newUrl.isNullOrBlank()) {
                currentUrl = newUrl
                connection = AppleUrlPolicy.openValidatedConnection(
                    initialUrl = currentUrl,
                    connectTimeoutMs = 30000,
                    readTimeoutMs = 60000,
                    userAgent = "Mozilla/5.0"
                )
            }
        }

        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            connection.disconnect()
            return null
        }

        val totalLength = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            connection.contentLengthLong.takeIf { it > 0 } ?: fallbackSize
        } else {
            connection.contentLength.toLong().takeIf { it > 0 } ?: fallbackSize
        }
        if (totalLength > MAX_LIVE_COMPONENT_BYTES) {
            Log.w(TAG, "Refusing oversized Live Photo component: bytes=$totalLength")
            connection.disconnect()
            return null
        }

        return try {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var bytesRead: Int
            var downloadedBytes = 0L
            var lastReportTime = 0L
            var lastReportedPercent = -1

            connection.inputStream.use { inStream ->
                while (inStream.read(buffer).also { bytesRead = it } != -1) {
                    if (isCanceled?.invoke() == true) {
                        return null
                    }
                    downloadedBytes += bytesRead
                    if (downloadedBytes > MAX_LIVE_COMPONENT_BYTES) {
                        Log.w(TAG, "Aborted oversized Live Photo component after $downloadedBytes bytes")
                        return null
                    }
                    out.write(buffer, 0, bytesRead)
                    downloadedBytes += bytesRead

                    if (onProgress != null) {
                        val percent = if (totalLength > 0) {
                            ((downloadedBytes * 100) / totalLength).toInt().coerceIn(0, 100)
                        } else {
                            -1
                        }
                        val now = System.currentTimeMillis()
                        if (percent != lastReportedPercent && (now - lastReportTime >= 250 || percent == 100 || (percent > 0 && percent - lastReportedPercent >= 2))) {
                            lastReportedPercent = percent
                            lastReportTime = now
                            onProgress(percent, downloadedBytes)
                        } else if (percent == -1 && now - lastReportTime >= 250) {
                            lastReportTime = now
                            onProgress(-1, downloadedBytes)
                        }
                    }
                }
            }
            out.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    private fun packJpegMotionPhoto(
        jpegBytes: ByteArray,
        videoBytes: ByteArray,
        outStream: OutputStream,
        packMode: MotionPhotoPackMode = MotionPhotoPackMode.UNIVERSAL
    ) {
        MotionPhotoPacker.pack(jpegBytes, videoBytes, outStream, mode = packMode)
    }

    private suspend fun downloadSingleFile(
        context: Context,
        url: String,
        filename: String,
        mimeType: String,
        relativePath: String,
        isVideo: Boolean,
        assetDate: Long,
        masterId: String,
        repository: PhotoRepository,
        expectedSize: Long = 0L,
        onProgress: ((progressPercent: Int, downloadedBytes: Long) -> Unit)? = null
    ): Result<Uri> {
        var currentUrl = url
        val collection = if (isVideo) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
        }

        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            if (assetDate > 0) {
                put(MediaStore.MediaColumns.DATE_TAKEN, assetDate)
                put(MediaStore.MediaColumns.DATE_ADDED, assetDate / 1000)
                put(MediaStore.MediaColumns.DATE_MODIFIED, assetDate / 1000)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(collection, contentValues)
            ?: return Result.failure(Exception("创建 MediaStore 记录失败 ($filename)"))

        var connection = try {
            val firstConn = AppleUrlPolicy.openValidatedConnection(
                initialUrl = currentUrl,
                connectTimeoutMs = 30000,
                readTimeoutMs = 60000,
                userAgent = "Mozilla/5.0"
            )
            val firstCode = firstConn.responseCode
            if (firstCode == HttpURLConnection.HTTP_GONE ||
                firstCode == HttpURLConnection.HTTP_FORBIDDEN
            ) {
                Log.w(TAG, "URL returned $firstCode, refreshing URL for master=$masterId...")
                firstConn.disconnect()
                val refreshed = repository.refreshUrlsForMaster(masterId, force = true).getOrNull()
                val newUrl = if (isVideo) {
                    refreshed?.originalUrl ?: refreshed?.videoComplUrl
                } else {
                    refreshed?.originalUrl ?: refreshed?.medUrl ?: refreshed?.thumbUrl
                }
                if (!newUrl.isNullOrBlank()) {
                    currentUrl = newUrl
                    AppleUrlPolicy.openValidatedConnection(
                        initialUrl = currentUrl,
                        connectTimeoutMs = 30000,
                        readTimeoutMs = 60000,
                        userAgent = "Mozilla/5.0"
                    )
                } else {
                    resolver.delete(uri, null, null)
                    return Result.failure(Exception("HTTP $firstCode 下载 $filename 失败"))
                }
            } else {
                firstConn
            }
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }

        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            resolver.delete(uri, null, null)
            return Result.failure(Exception("HTTP ${connection.responseCode} 下载 $filename 失败"))
        }

        var inStream: InputStream? = null
        var outStream: OutputStream? = null
        try {
            inStream = connection.inputStream
            outStream = resolver.openOutputStream(uri)
                ?: throw Exception("无法打开 MediaStore 输出流 ($filename)")

            val totalLength = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                connection.contentLengthLong.takeIf { it > 0 } ?: expectedSize
            } else {
                connection.contentLength.toLong().takeIf { it > 0 } ?: expectedSize
            }
            var downloadedBytes = 0L
            var lastReportTime = 0L
            var lastReportedPercent = -1

            val buffer = ByteArray(64 * 1024)
            var bytesRead: Int
            while (inStream.read(buffer).also { bytesRead = it } != -1) {
                outStream.write(buffer, 0, bytesRead)
                downloadedBytes += bytesRead

                if (onProgress != null) {
                    val percent = if (totalLength > 0) {
                        ((downloadedBytes * 100) / totalLength).toInt().coerceIn(0, 100)
                    } else {
                        -1
                    }
                    val now = System.currentTimeMillis()
                    if (percent != lastReportedPercent && (now - lastReportTime >= 250 || percent == 100 || (percent > 0 && percent - lastReportedPercent >= 2))) {
                        lastReportedPercent = percent
                        lastReportTime = now
                        onProgress(percent, downloadedBytes)
                    } else if (percent == -1 && now - lastReportTime >= 250) {
                        lastReportTime = now
                        onProgress(-1, downloadedBytes)
                    }
                }
            }
            outStream.flush()
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        } finally {
            inStream?.close()
            outStream?.close()
            connection.disconnect()
        }

        // Translate Apple's QuickTime metadata into Android-readable `udta` atoms.
        //
        // An iPhone clip round-trips byte-identically (verified against `resOriginalFileSize`), so
        // nothing was ever lost - it is just in a form Android does not read. Apple keeps capture
        // info in `moov/meta` (`hdlr`+`keys`+`ilst`); Samsung Gallery and MediaStore look at
        // `udta` atoms instead, which is why a perfectly intact clip shows no camera and no
        // location after download.
        //
        // Done while `IS_PENDING` is still 1: the file is on disk but hidden from other apps, so
        // the first reader to see it already sees the patched bytes.
        //
        // Failure is logged and swallowed. A missing `auth` atom shows an empty camera field,
        // whereas aborting the download would lose the user's video.
        if (isVideo) {
            try {
                resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                    val report = com.getup.icloudcore.Icloudcore
                        .injectAndroidVideoMetadataFD(pfd.detachFd().toLong())
                    Log.i(TAG, "android metadata for $filename: $report")
                }
            } catch (e: Exception) {
                Log.w(TAG, "android metadata injection failed for $filename", e)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            contentValues.clear()
            contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, contentValues, null, null)
        }

        Log.i(TAG, "Successfully saved $filename to $uri")
        return Result.success(uri)
    }
}
