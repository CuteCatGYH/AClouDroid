package app.acloudroid.qwq.feature.photos.ai.work

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.Log
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.feature.photos.data.PhotoRepository
import app.acloudroid.qwq.feature.photos.data.RefreshedUrls
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Provides bounded (`<= 768px`) bitmaps for on-device AI analysis without downloading full originals.
 * Always checks Coil's disk cache first, and throttles batch URL re-mints + downloads behind its own
 * low-concurrency gate so interactive gallery scrolling stays responsive.
 */
class AiInputImageProvider(
    private val context: Context,
    private val photoRepository: PhotoRepository,
    private val sessionManager: SessionManager
) {
    private val networkGate = Semaphore(permits = 2)

    suspend fun prefetchUrlsIfMissingFromCache(assets: List<PhotoAssetEntity>): Map<String, RefreshedUrls> =
        withContext(Dispatchers.IO) {
            val diskCache = ICloudImageLoaderFactory.peek()?.diskCache
            val now = System.currentTimeMillis()
            val gen = sessionManager.getSessionGeneration()
            val needRefresh = assets.filter { asset ->
                val hasMed = diskCache?.openSnapshot("icloud_${asset.id}_med")?.use { true } == true
                val hasThumb = diskCache?.openSnapshot("icloud_${asset.id}_thumb")?.use { true } == true
                if (hasMed || hasThumb) return@filter false
                val ageOk = !asset.medUrl.isNullOrBlank() || !asset.thumbUrl.isNullOrBlank()
                !ageOk || asset.sessionGeneration != gen || (now - asset.urlFetchedAt) > URL_MAX_AGE_MS
            }.map { it.masterId }.distinct()

            if (needRefresh.isEmpty()) return@withContext emptyMap()
            photoRepository.refreshUrlsForMasters(needRefresh).getOrDefault(emptyMap())
        }

    suspend fun loadBoundedBitmap(
        asset: PhotoAssetEntity,
        refreshedMap: Map<String, RefreshedUrls>
    ): Bitmap? = withContext(Dispatchers.IO) {
        val diskCache = ICloudImageLoaderFactory.peek()?.diskCache
        for (q in listOf("med", "thumb")) {
            val key = "icloud_${asset.id}_$q"
            diskCache?.openSnapshot(key)?.use { snap ->
                decodeBoundedFile(snap.data.toFile())?.let { return@withContext it }
            }
        }

        val fresh = refreshedMap[asset.masterId]
        val url = fresh?.medUrl ?: fresh?.thumbUrl ?: asset.medUrl ?: asset.thumbUrl ?: return@withContext null

        networkGate.withPermit {
            downloadAndDecodeBounded(url)
        }
    }

    suspend fun loadHighResBitmap(asset: PhotoAssetEntity): Pair<Bitmap, Boolean>? =
        withContext(Dispatchers.IO) {
            // 1. Reuse already-decoded HD bitmap from Coil memory cache if high enough resolution.
            // Coil defaults to Config.HARDWARE on Android O+, which cannot be read via getPixels();
            // copy to a software ARGB_8888 bitmap (owned by caller) or fall through to disk decode.
            val memBmp = ICloudImageLoaderFactory.peekCachedBitmap(asset.id)
            if (memBmp != null && !memBmp.isRecycled && maxOf(memBmp.width, memBmp.height) >= 1200) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && memBmp.config == Bitmap.Config.HARDWARE) {
                    val swCopy = runCatching { memBmp.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                    if (swCopy != null) {
                        return@withContext swCopy to true
                    }
                } else {
                    return@withContext memBmp to false
                }
            }

            // 2. Check Coil disk cache preferring full original (for images) or medium preview (for videos).
            val isVideo = asset.mediaType.equals("VIDEO", ignoreCase = true)
            val diskCache = ICloudImageLoaderFactory.peek()?.diskCache
            val cacheKeys = if (isVideo) listOf("med", "thumb") else listOf("original", "med")
            for (q in cacheKeys) {
                val key = "icloud_${asset.id}_$q"
                diskCache?.openSnapshot(key)?.use { snap ->
                    decodeBoundedFile(snap.data.toFile(), HD_MAX_SIDE)?.let { return@withContext it to true }
                }
            }

            // 3. Download full/medium image URL bounded to HD_MAX_SIDE.
            // Never download originalUrl for videos (it points to the full multi-hundred-MB MP4/MOV).
            val refreshed = photoRepository.refreshUrlsForMasters(listOf(asset.masterId)).getOrNull()?.get(asset.masterId)
            val url = if (isVideo) {
                refreshed?.medUrl ?: asset.medUrl ?: refreshed?.thumbUrl ?: asset.thumbUrl
            } else {
                refreshed?.originalUrl ?: refreshed?.medUrl ?: asset.originalUrl ?: asset.medUrl ?: asset.thumbUrl
            } ?: return@withContext null
            networkGate.withPermit {
                downloadAndDecodeBounded(url, HD_MAX_SIDE)?.let { it to true }
            }
        }

    /**
     * Loads the full original image (decoded to [HD_MAX_SIDE] with EXIF orientation & HEIC support)
     * for high-precision face/pet reference crops and low-confidence re-verification.
     * Videos fall back to their highest available preview frame (`medUrl` / `thumbUrl`).
     */
    suspend fun loadOriginalBitmapForAi(asset: PhotoAssetEntity): Bitmap? =
        withContext(Dispatchers.IO) {
            val isVideo = asset.mediaType.equals("VIDEO", ignoreCase = true)
            val diskCache = ICloudImageLoaderFactory.peek()?.diskCache
            val cacheKeys = if (isVideo) listOf("med", "thumb") else listOf("original")
            for (q in cacheKeys) {
                val key = "icloud_${asset.id}_$q"
                diskCache?.openSnapshot(key)?.use { snap ->
                    decodeBoundedFile(snap.data.toFile(), HD_MAX_SIDE)?.let { return@withContext it }
                }
            }

            val refreshed = photoRepository.refreshUrlsForMasters(listOf(asset.masterId)).getOrNull()?.get(asset.masterId)
            val url = if (isVideo) {
                refreshed?.medUrl ?: asset.medUrl ?: refreshed?.thumbUrl ?: asset.thumbUrl
            } else {
                refreshed?.originalUrl ?: asset.originalUrl ?: refreshed?.medUrl ?: asset.medUrl
            } ?: return@withContext null

            networkGate.withPermit {
                downloadAndDecodeBounded(url, HD_MAX_SIDE)
            }
        }

    private suspend fun downloadAndDecodeBounded(urlStr: String, maxSide: Int = MAX_SIDE): Bitmap? {
        var conn: HttpURLConnection? = null
        var tmpFile: File? = null
        return try {
            currentCoroutineContext().ensureActive()
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "AClouDroid")
            }
            if (conn.responseCode !in 200..299) return null
            val contentType = conn.contentType?.lowercase().orEmpty()
            if (contentType.startsWith("video/") || contentType.startsWith("audio/")) {
                Log.w(TAG, "Refusing non-image stream for AI bitmap: contentType=$contentType")
                return null
            }
            val declaredLength = conn.contentLengthLong
            if (declaredLength > MAX_IMAGE_BYTES) {
                Log.w(TAG, "Refusing oversized stream for AI bitmap: length=$declaredLength")
                return null
            }

            val dir = File(context.cacheDir, "ai_img_tmp").apply { mkdirs() }
            val target = File.createTempFile("ai_dl_", ".tmp", dir)
            tmpFile = target

            var totalBytes = 0L
            val buf = ByteArray(32 * 1024)
            conn.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n <= 0) break
                        totalBytes += n
                        if (totalBytes > MAX_IMAGE_BYTES) {
                            Log.w(TAG, "Aborting oversized AI bitmap download after $totalBytes bytes")
                            return null
                        }
                        output.write(buf, 0, n)
                    }
                }
            }
            if (totalBytes <= 0L) return null
            decodeBoundedFile(target, maxSide)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "AI bitmap fetch error: ${t.message}")
            null
        } finally {
            conn?.disconnect()
            runCatching { tmpFile?.delete() }
        }
    }

    private fun decodeBoundedFile(file: File, maxSide: Int = MAX_SIDE): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val src = ImageDecoder.createSource(file)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width.coerceAtLeast(1)
                val h = info.size.height.coerceAtLeast(1)
                val scale = minOf(1f, maxSide.toFloat() / maxOf(w, h))
                decoder.setTargetSize(
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1)
                )
            }
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            opts.inSampleSize = computeInSampleSize(opts.outWidth, opts.outHeight, maxSide)
            opts.inJustDecodeBounds = false
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }
    }.getOrNull()

    private fun computeInSampleSize(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        var curMax = maxOf(width, height)
        while (curMax / 2 >= maxSide) {
            curMax /= 2
            sample *= 2
        }
        return sample
    }

    companion object {
        private const val TAG = "AiInputImageProvider"
        private const val MAX_SIDE = 768
        private const val HD_MAX_SIDE = 2048
        private const val MAX_IMAGE_BYTES = 40L * 1024L * 1024L
        private const val URL_MAX_AGE_MS = 12 * 60 * 1000L
    }
}
