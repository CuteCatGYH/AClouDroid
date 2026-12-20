package app.acloudroid.qwq.feature.photos.data.geo

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.lang.ref.SoftReference
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Resolved offline geographic label for a photo's GPS coordinate.
 *
 * @param displayName Concise human-readable location for UI (e.g. "新疆 · 乌鲁木齐", "日本 · 东京").
 * @param searchText Space-separated normalized keywords across country/province/city/district
 *   including common Chinese abbreviations and English names for SQLite `LIKE` search.
 */
data class GeoPlace(
    val displayName: String,
    val searchText: String
)

/**
 * Pure-JVM offline reverse-geocoding index backed by `assets/geo/world_geo.bin.gz`.
 *
 * Two-layer lookup guarantees border accuracy:
 *  1. Point-in-polygon against simplified China prefecture/SAR/Taiwan polygons and global
 *     country polygons (prevents large western counties like Xinjiang/Tibet from snapping to
 *     smaller neighbouring-province cities).
 *  2. Within-region nearest sub-place/city lookup for richer county/city display and search tokens.
 *  3. Coastal fallback (<= 35 km) for seaside piers or tiny islands outside simplified borders.
 */
internal class OfflineGeoIndex private constructor(
    private val regions: Array<GeoRegion>,
    private val regionByGroup: Map<String, GeoRegion>,
    private val places: Array<GeoPlacePoint>,
    private val placesByGroup: Map<String, List<GeoPlacePoint>>
) {
    internal class GeoRegion(
        val kind: Int, // 1 = CN_SUB, 2 = CN_PROV (Taiwan), 3 = COUNTRY
        val displayName: String,
        val searchText: String,
        val groupCode: String,
        val minLatE4: Int,
        val maxLatE4: Int,
        val minLonE4: Int,
        val maxLonE4: Int,
        // Packed rings: each ring is flat [lat0, lon0, lat1, lon1, ...] in 1e-4 degrees.
        val rings: Array<IntArray>
    )

    internal class GeoPlacePoint(
        val kind: Int, // 1 = CN_PLACE, 2 = TW_PLACE, 3 = WORLD_CITY
        val groupCode: String,
        val latE4: Int,
        val lonE4: Int,
        val displayName: String,
        val searchTokens: String
    )

    fun resolve(latitude: Double, longitude: Double): GeoPlace? {
        if (!isValidCoordinate(latitude, longitude)) return null
        val latE4 = (latitude * 10000.0).toInt()
        val lonE4 = (longitude * 10000.0).toInt()

        // Layer 1: Polygon hit (CN regions come first in the binary, followed by global countries).
        var matchedRegion: GeoRegion? = null
        for (region in regions) {
            if (latE4 < region.minLatE4 || latE4 > region.maxLatE4 ||
                lonE4 < region.minLonE4 || lonE4 > region.maxLonE4
            ) {
                continue
            }
            if (containsPoint(region, latE4, lonE4)) {
                matchedRegion = region
                break
            }
        }

        if (matchedRegion != null) {
            return formatMatchedRegion(matchedRegion, latitude, longitude)
        }

        // Layer 2: Coastal / small-island fallback within 35 km of any indexed place.
        var bestPlace: GeoPlacePoint? = null
        var bestDistKm = COASTAL_FALLBACK_MAX_KM
        for (p in places) {
            // Fast bounding-box rejection (~0.4 deg > 35 km in latitude)
            val dLatDeg = kotlin.math.abs(p.latE4 - latE4) * 1e-4
            if (dLatDeg > 0.4) continue
            val d = haversineKm(latitude, longitude, p.latE4 * 1e-4, p.lonE4 * 1e-4)
            if (d < bestDistKm) {
                bestDistKm = d
                bestPlace = p
            }
        }

        if (bestPlace != null) {
            val parent = regionByGroup[bestPlace.groupCode]
            if (parent != null) {
                return combineRegionAndPlace(parent, bestPlace)
            }
            return GeoPlace(
                displayName = bestPlace.displayName,
                searchText = bestPlace.searchTokens
            )
        }

        return null
    }

    private fun formatMatchedRegion(region: GeoRegion, lat: Double, lon: Double): GeoPlace {
        // China mainland/SAR regions are already indexed at county/district polygon granularity,
        // so return them directly without a secondary nearest-point scan.
        if (region.kind == KIND_CN_SUB) {
            return GeoPlace(
                displayName = region.displayName,
                searchText = region.searchText
            )
        }
        val groupPlaces = placesByGroup[region.groupCode]
        if (groupPlaces.isNullOrEmpty()) {
            return GeoPlace(
                displayName = region.displayName,
                searchText = region.searchText
            )
        }

        val maxRadiusKm = when (region.kind) {
            KIND_CN_PROV -> 120.0
            else -> 160.0
        }

        var nearest: GeoPlacePoint? = null
        var nearestDist = maxRadiusKm
        for (p in groupPlaces) {
            val d = haversineKm(lat, lon, p.latE4 * 1e-4, p.lonE4 * 1e-4)
            if (d < nearestDist) {
                nearestDist = d
                nearest = p
            }
        }

        return if (nearest != null) {
            combineRegionAndPlace(region, nearest)
        } else {
            GeoPlace(
                displayName = region.displayName,
                searchText = region.searchText
            )
        }
    }

    private fun combineRegionAndPlace(region: GeoRegion, place: GeoPlacePoint): GeoPlace {
        val display = when (region.kind) {
            KIND_CN_SUB -> {
                // Region already has "省 · 市" (or "香港"/"澳门"). Keep it crisp for UI,
                // while appending county/district names into searchText below.
                region.displayName
            }
            else -> {
                if (place.displayName.isBlank() ||
                    place.displayName.equals(region.displayName, ignoreCase = true)
                ) {
                    region.displayName
                } else {
                    "${region.displayName} · ${place.displayName}"
                }
            }
        }

        val search = mergeTokens(region.searchText, place.searchTokens)
        return GeoPlace(displayName = display, searchText = search)
    }

    private fun containsPoint(region: GeoRegion, latE4: Int, lonE4: Int): Boolean {
        for (ring in region.rings) {
            if (pointInRing(latE4, lonE4, ring)) return true
        }
        return false
    }

    private fun pointInRing(latE4: Int, lonE4: Int, ring: IntArray): Boolean {
        val n = ring.size / 2
        if (n < 3) return false
        var inside = false
        var j = n - 1
        val py = latE4.toDouble()
        val px = lonE4.toDouble()
        for (i in 0 until n) {
            val yi = ring[i * 2].toDouble()
            val xi = ring[i * 2 + 1].toDouble()
            val yj = ring[j * 2].toDouble()
            val xj = ring[j * 2 + 1].toDouble()
            val intersects = ((yi > py) != (yj > py)) &&
                (px < (xj - xi) * (py - yi) / (yj - yi) + xi)
            if (intersects) {
                inside = !inside
            }
            j = i
        }
        return inside
    }

    companion object {
        private const val KIND_CN_SUB = 1
        private const val KIND_CN_PROV = 2
        private const val COASTAL_FALLBACK_MAX_KM = 35.0
        private const val EARTH_RADIUS_KM = 6371.0

        fun isValidCoordinate(lat: Double, lon: Double): Boolean {
            if (lat.isNaN() || lat.isInfinite() || lon.isNaN() || lon.isInfinite()) return false
            if (lat == 0.0 && lon == 0.0) return false
            return lat in -90.0..90.0 && lon in -180.0..180.0
        }

        fun loadFromGzipStream(stream: InputStream): OfflineGeoIndex {
            DataInputStream(BufferedInputStream(GZIPInputStream(stream), 32 * 1024)).use { dis ->
                val magic = ByteArray(4)
                dis.readFully(magic)
                require(String(magic, Charsets.US_ASCII) == "ACLG") {
                    "Invalid offline geo index magic"
                }
                val version = dis.readUnsignedShort()
                require(version == 1) { "Unsupported offline geo index version: $version" }

                val regionCount = dis.readUnsignedShort()
                val regions = ArrayList<GeoRegion>(regionCount)
                val regionByGroup = HashMap<String, GeoRegion>(regionCount * 2)
                for (i in 0 until regionCount) {
                    val kind = dis.readUnsignedByte()
                    val displayName = readUtf16Len(dis)
                    val searchText = readUtf16Len(dis)
                    val groupCode = readUtf16Len(dis)
                    val minLatE4 = dis.readInt()
                    val maxLatE4 = dis.readInt()
                    val minLonE4 = dis.readInt()
                    val maxLonE4 = dis.readInt()
                    val ringCount = dis.readUnsignedShort()
                    val rings = Array(ringCount) {
                        val vertCount = dis.readUnsignedShort()
                        val flat = IntArray(vertCount * 2)
                        for (v in 0 until vertCount) {
                            flat[v * 2] = dis.readInt()
                            flat[v * 2 + 1] = dis.readInt()
                        }
                        flat
                    }
                    val region = GeoRegion(
                        kind = kind,
                        displayName = displayName,
                        searchText = searchText,
                        groupCode = groupCode,
                        minLatE4 = minLatE4,
                        maxLatE4 = maxLatE4,
                        minLonE4 = minLonE4,
                        maxLonE4 = maxLonE4,
                        rings = rings
                    )
                    regions.add(region)
                    if (groupCode.isNotEmpty() && !regionByGroup.containsKey(groupCode)) {
                        regionByGroup[groupCode] = region
                    }
                }

                val placeCount = dis.readUnsignedShort()
                val places = ArrayList<GeoPlacePoint>(placeCount)
                val placesByGroup = HashMap<String, MutableList<GeoPlacePoint>>()
                for (i in 0 until placeCount) {
                    val kind = dis.readUnsignedByte()
                    val groupCode = readUtf16Len(dis)
                    val latE4 = dis.readInt()
                    val lonE4 = dis.readInt()
                    val displayName = readUtf16Len(dis)
                    val searchTokens = readUtf16Len(dis)
                    val pt = GeoPlacePoint(
                        kind = kind,
                        groupCode = groupCode,
                        latE4 = latE4,
                        lonE4 = lonE4,
                        displayName = displayName,
                        searchTokens = searchTokens
                    )
                    places.add(pt)
                    placesByGroup.getOrPut(groupCode) { mutableListOf() }.add(pt)
                }

                return OfflineGeoIndex(
                    regions = regions.toTypedArray(),
                    regionByGroup = regionByGroup,
                    places = places.toTypedArray(),
                    placesByGroup = placesByGroup
                )
            }
        }

        private fun readUtf16Len(dis: DataInputStream): String {
            val len = dis.readUnsignedShort()
            if (len == 0) return ""
            val bytes = ByteArray(len)
            dis.readFully(bytes)
            return String(bytes, Charsets.UTF_8)
        }

        private fun mergeTokens(a: String, b: String): String {
            if (b.isBlank()) return a
            if (a.isBlank()) return b
            val seen = HashSet<String>(16)
            val sb = StringBuilder(a.length + b.length + 1)
            for (part in listOf(a, b)) {
                for (tok in part.split(' ')) {
                    if (tok.isEmpty()) continue
                    if (seen.add(tok.lowercase())) {
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append(tok)
                    }
                }
            }
            return sb.toString()
        }

        internal fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = (lat2 - lat1) * PI / 180.0
            val dLon = (lon2 - lon1) * PI / 180.0
            val rLat1 = lat1 * PI / 180.0
            val rLat2 = lat2 * PI / 180.0
            val a = sin(dLat / 2.0).let { it * it } +
                cos(rLat1) * cos(rLat2) * sin(dLon / 2.0).let { it * it }
            return 2.0 * EARTH_RADIUS_KM * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        }
    }
}

/**
 * Lazy-loaded, GC-reclaimable Android wrapper around [OfflineGeoIndex].
 *
 * Keeps zero permanent RAM footprint: the ~630 KB index is held via [SoftReference] and loaded on
 * demand when indexing coordinates or resolving a photo's metadata.
 */
class OfflineGeocoder(private val context: Context) {

    @Volatile
    private var cachedIndex: SoftReference<OfflineGeoIndex>? = null

    private val loadLock = Any()

    fun isReady(): Boolean = getOrLoadIndex() != null

    fun resolve(latitude: Double, longitude: Double): GeoPlace? {
        if (!OfflineGeoIndex.isValidCoordinate(latitude, longitude)) return null
        val index = getOrLoadIndex() ?: return null
        return index.resolve(latitude, longitude)
    }

    private fun getOrLoadIndex(): OfflineGeoIndex? {
        cachedIndex?.get()?.let { return it }
        synchronized(loadLock) {
            cachedIndex?.get()?.let { return it }
            return try {
                val t0 = System.nanoTime()
                val loaded = context.assets.open(ASSET_PATH).use {
                    OfflineGeoIndex.loadFromGzipStream(it)
                }
                cachedIndex = SoftReference(loaded)
                val ms = (System.nanoTime() - t0) / 1_000_000L
                Log.d(TAG, "Loaded offline geo index in ${ms}ms")
                loaded
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load offline geo index: ${e.message}", e)
                null
            }
        }
    }

    companion object {
        private const val TAG = "OfflineGeocoder"
        const val ASSET_PATH = "geo/world_geo.aclg"
    }
}
