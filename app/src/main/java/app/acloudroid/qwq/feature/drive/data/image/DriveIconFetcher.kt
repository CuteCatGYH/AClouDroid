package app.acloudroid.qwq.feature.drive.data.image

import android.content.Context
import android.util.Log
import app.acloudroid.qwq.di.AppContainer
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.getup.icloudcore.Icloudcore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath
import org.json.JSONObject
import java.io.File

import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/**
 * Coil Fetcher that delegates iCloud Drive icon requests (`/getIcons`) to Go core.
 *
 * Go core (`Icloudcore.fetchDriveIconToPath`) handles session authentication, cross-domain
 * redirects (from `drivews` to `cvws`), and CDN header stripping natively without triggering
 * OkHttp HTTP/2 connection pooling issues.
 */
class DriveIconFetcher(
    private val context: Context,
    private val container: AppContainer,
    private val url: String
) : Fetcher {

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val iconDir = context.cacheDir.resolve("drive_icons")
        if (!iconDir.exists()) {
            iconDir.mkdirs()
        }

        val stableKey = stableCacheKey(url)
        val targetFile = File(iconDir, "$stableKey.png")

        // Backwards-compatible migration: reuse previously cached hash-named icon immediately
        if (!targetFile.exists() || targetFile.length() == 0L) {
            val legacyFile = File(iconDir, "${url.hashCode()}.png")
            if (legacyFile.exists() && legacyFile.length() > 0L) {
                legacyFile.renameTo(targetFile)
            }
        }

        if (targetFile.exists() && targetFile.length() > 0L) {
            return@withContext SourceResult(
                source = ImageSource(
                    file = targetFile.toOkioPath(),
                    diskCacheKey = "drive_icon_$stableKey"
                ),
                mimeType = "image/png",
                dataSource = DataSource.DISK
            )
        }

        // Deduplicate concurrent network fetches for the same APP_LIBRARY icon
        val existing = inFlight[stableKey]
        if (existing != null) {
            val ok = existing.await()
            return@withContext if (ok && targetFile.exists() && targetFile.length() > 0L) {
                SourceResult(
                    source = ImageSource(
                        file = targetFile.toOkioPath(),
                        diskCacheKey = "drive_icon_$stableKey"
                    ),
                    mimeType = "image/png",
                    dataSource = DataSource.DISK
                )
            } else {
                null
            }
        }

        val deferred = CompletableDeferred<Boolean>()
        val prev = inFlight.putIfAbsent(stableKey, deferred)
        if (prev != null) {
            val ok = prev.await()
            return@withContext if (ok && targetFile.exists() && targetFile.length() > 0L) {
                SourceResult(
                    source = ImageSource(
                        file = targetFile.toOkioPath(),
                        diskCacheKey = "drive_icon_$stableKey"
                    ),
                    mimeType = "image/png",
                    dataSource = DataSource.DISK
                )
            } else {
                null
            }
        }

        try {
            // Ensure Go core session is initialized before requesting the icon
            val sessionCheck = container.driveRepository.ensureGoSession()
            if (sessionCheck.isFailure) {
                Log.w(TAG, "Drive session not ready for icon fetch $url: ${sessionCheck.exceptionOrNull()?.message}")
                deferred.complete(false)
                return@withContext null
            }

            val tempFile = File(iconDir, "$stableKey.tmp")
            val jsonResult = Icloudcore.fetchDriveIconToPath(url, tempFile.absolutePath)
            Log.d(TAG, "Icloudcore.fetchDriveIconToPath for $url -> $jsonResult")
            val json = JSONObject(jsonResult)
            if (!json.optBoolean("success", false)) {
                Log.w(TAG, "Failed to download icon for $url: ${json.optString("errorMessage")}")
                tempFile.delete()
                deferred.complete(false)
                return@withContext null
            }

            if (!tempFile.exists() || tempFile.length() == 0L) {
                Log.w(TAG, "Temp icon file missing or empty: ${tempFile.absolutePath}")
                tempFile.delete()
                deferred.complete(false)
                return@withContext null
            }

            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            Log.d(TAG, "DriveIconFetcher.fetch succeeded for $url -> file len=${targetFile.length()}")
            deferred.complete(true)

            return@withContext SourceResult(
                source = ImageSource(
                    file = targetFile.toOkioPath(),
                    diskCacheKey = "drive_icon_$stableKey"
                ),
                mimeType = "image/png",
                dataSource = DataSource.NETWORK
            )
        } catch (e: Exception) {
            deferred.complete(false)
            throw e
        } finally {
            inFlight.remove(stableKey, deferred)
        }
    }

    class Factory(private val container: AppContainer) : Fetcher.Factory<Any> {
        override fun create(data: Any, options: Options, imageLoader: ImageLoader): Fetcher? {
            val urlString = when (data) {
                is String -> data
                is Uri -> data.toString()
                is okhttp3.HttpUrl -> data.toString()
                else -> null
            } ?: return null

            if (urlString.contains("getIcons")) {
                return DriveIconFetcher(options.context, container, urlString)
            }
            return null
        }
    }

    companion object {
        private const val TAG = "DriveIconFetcher"
        private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

        /**
         * Derives a partition-independent cache key from `/getIcons?id=...&field=...`
         * so host rotation (`p203-drivews` -> `p204-drivews`) never invalidates cached APP icons.
         */
        fun stableCacheKey(url: String): String {
            val parsed = runCatching { Uri.parse(url) }.getOrNull()
            val id = parsed?.getQueryParameter("id")?.trim().orEmpty()
            val field = parsed?.getQueryParameter("field")?.trim().orEmpty()
            if (id.isNotBlank()) {
                val raw = if (field.isNotBlank()) "${id}_$field" else id
                return raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(120)
            }
            return url.hashCode().toString()
        }
    }
}
