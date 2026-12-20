package app.acloudroid.qwq.feature.photos.ui.map

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class MapBaseStyle(
    val usesGcj02: Boolean,
    val minNativeZoom: Int,
    val maxNativeZoom: Int
) {
    /** AMap crisp Chinese/global standard map (direct access in China mainland; tiles start at z=3). */
    STANDARD(usesGcj02 = true, minNativeZoom = 3, maxNativeZoom = 18),
    /** AMap satellite imagery + transparent Chinese/border label overlay (Apple Photos look). */
    SATELLITE(usesGcj02 = true, minNativeZoom = 2, maxNativeZoom = 18),
    /** Dark-mode vector map sharing AMap's China-direct GCJ-02 tiles rendered with a dark color filter. */
    DARK(usesGcj02 = true, minNativeZoom = 3, maxNativeZoom = 18)
}

internal enum class TileLayer {
    BASE,
    LABEL_OVERLAY
}

internal data class TileKey(
    val style: MapBaseStyle,
    val layer: TileLayer,
    val z: Int,
    val x: Int,
    val y: Int
)

/**
 * Lightweight OkHttp + in-memory LRU tile loader for the Compose Mercator photo map.
 *
 * Uses a 64 MB disk cache in `cacheDir/map_tiles` and an in-memory [LruCache] of decoded
 * [ImageBitmap]s so panning and zooming stay smooth without heavy native SDKs or WebViews.
 */
internal class PhotoMapTileLoader(
    context: Context,
    private val onTileLoaded: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val concurrency = Semaphore(8)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .cache(Cache(File(context.cacheDir, "map_tiles"), 64L * 1024L * 1024L))
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    // Up to ~120 decoded tiles (~30 MB worst case at 512x512 RGB_565/ARGB_8888).
    private val memoryCache = object : LruCache<TileKey, ImageBitmap>(110) {}
    private val inFlight = ConcurrentHashMap.newKeySet<TileKey>()
    private val failedUntilMs = ConcurrentHashMap<TileKey, Long>()

    private fun normalizeKey(key: TileKey): TileKey =
        if (key.style == MapBaseStyle.DARK) key.copy(style = MapBaseStyle.STANDARD) else key

    fun getOrRequest(rawKey: TileKey): ImageBitmap? {
        val key = normalizeKey(rawKey)
        memoryCache.get(key)?.let { return it }
        val now = System.currentTimeMillis()
        val retryAfter = failedUntilMs[key]
        if (retryAfter != null && now < retryAfter) return null
        if (!inFlight.add(key)) return null

        scope.launch {
            try {
                val bmp = concurrency.withPermit { fetchTileBitmap(key) }
                if (bmp != null) {
                    memoryCache.put(key, bmp)
                    failedUntilMs.remove(key)
                    onTileLoaded()
                } else {
                    failedUntilMs[key] = System.currentTimeMillis() + 15_000L
                }
            } finally {
                inFlight.remove(key)
            }
        }
        return null
    }

    /** Looks up a cached ancestor tile (up to 4 zoom levels up) to avoid white flashes while zooming. */
    fun findCachedAncestor(rawKey: TileKey): Pair<TileKey, ImageBitmap>? {
        val key = normalizeKey(rawKey)
        var cz = key.z - 1
        var cx = key.x shr 1
        var cy = key.y shr 1
        var steps = 0
        while (cz >= key.style.minNativeZoom && steps < 4) {
            val ancestor = TileKey(key.style, key.layer, cz, cx, cy)
            val bmp = memoryCache.get(ancestor)
            if (bmp != null) return ancestor to bmp
            cz -= 1
            cx = cx shr 1
            cy = cy shr 1
            steps++
        }
        return null
    }

    fun close() {
        scope.cancel()
        memoryCache.evictAll()
        inFlight.clear()
        failedUntilMs.clear()
    }

    private fun fetchTileBitmap(key: TileKey): ImageBitmap? {
        val url = buildTileUrl(key) ?: return null
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "AClouDroid/1.0 (Android)")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.isEmpty()) return@use null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }.getOrNull()
    }

    private fun buildTileUrl(key: TileKey): String? {
        val server = ((key.x + key.y) and 3) + 1 // 1..4 load balancing
        return when (key.style) {
            MapBaseStyle.STANDARD, MapBaseStyle.DARK -> {
                if (key.layer != TileLayer.BASE) return null
                "https://webrd0$server.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=2&style=8&x=${key.x}&y=${key.y}&z=${key.z}"
            }
            MapBaseStyle.SATELLITE -> when (key.layer) {
                TileLayer.BASE ->
                    "https://webst0$server.is.autonavi.com/appmaptile?style=6&x=${key.x}&y=${key.y}&z=${key.z}"
                TileLayer.LABEL_OVERLAY ->
                    "https://webst0$server.is.autonavi.com/appmaptile?style=8&x=${key.x}&y=${key.y}&z=${key.z}"
            }
        }
    }
}
