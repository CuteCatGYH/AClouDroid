package app.acloudroid.qwq.feature.photos.ui.map

import app.acloudroid.qwq.feature.photos.data.db.PhotoGeoPointRow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Standard WGS-84 -> GCJ-02 coordinate offset for China mainland map tiles (e.g. AMap).
 * Overseas and Taiwan coordinates are returned unchanged.
 */
object GeoCoordinateTransform {
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323

    fun isInChinaMainland(lat: Double, lon: Double): Boolean {
        if (lon < 72.004 || lon > 137.8347) return false
        if (lat < 0.8293 || lat > 55.8271) return false
        // Exclude Taiwan main island (uses WGS-84 on AMap / standard tiles or minimal offset)
        if (lat in 21.8..25.4 && lon in 119.9..122.1) return false
        return true
    }

    fun wgs84ToGcj02(lat: Double, lon: Double): Pair<Double, Double> {
        if (!isInChinaMainland(lat, lon)) return lat to lon
        var dLat = transformLat(lon - 105.0, lat - 35.0)
        var dLon = transformLon(lon - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1.0 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((A * (1.0 - EE)) / (magic * sqrtMagic) * PI)
        dLon = (dLon * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return (lat + dLat) to (lon + dLon)
    }

    /** Inverse GCJ-02 -> WGS-84 via 2-step iterative refinement (< 0.01 m round-trip error). */
    fun gcj02ToWgs84(lat: Double, lon: Double): Pair<Double, Double> {
        if (!isInChinaMainland(lat, lon)) return lat to lon
        var wLat = lat
        var wLon = lon
        repeat(2) {
            val (estLat, estLon) = wgs84ToGcj02(wLat, wLon)
            wLat += lat - estLat
            wLon += lon - estLon
        }
        return wLat to wLon
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLon(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}

/**
 * Web-Mercator (EPSG:3857) projection utilities in normalized world coordinates [0, 1].
 */
object WebMercatorProjection {
    const val MIN_LAT = -85.05112878
    const val MAX_LAT = 85.05112878
    const val MIN_ZOOM = 1.5
    const val MAX_ZOOM = 18.0
    const val BASE_TILE_PX = 256.0

    fun clampLat(lat: Double): Double = lat.coerceIn(MIN_LAT, MAX_LAT)

    fun wrapLon(lon: Double): Double {
        var l = lon
        while (l < -180.0) l += 360.0
        while (l > 180.0) l -= 360.0
        return l
    }

    /** Normalized world X in [0, 1]. */
    fun lonToWorldX(lon: Double): Double = (wrapLon(lon) + 180.0) / 360.0

    /** Normalized world Y in [0, 1] (0 = north pole, 1 = south pole). */
    fun latToWorldY(lat: Double): Double {
        val rad = clampLat(lat) * PI / 180.0
        val merc = ln(tan(rad) + 1.0 / cos(rad))
        return (1.0 - merc / PI) * 0.5
    }

    fun worldXToLon(wx: Double): Double = wrapLon(wx * 360.0 - 180.0)

    fun worldYToLat(wy: Double): Double {
        val n = PI - 2.0 * PI * wy.coerceIn(0.0, 1.0)
        return clampLat(180.0 / PI * atan(sinh(n)))
    }

    /** World size in logical pixels for a given continuous zoom and tile pixel size. */
    fun worldSizePx(zoom: Double, tileSizePx: Double): Double = tileSizePx * 2.0.pow(zoom)

    /**
     * Computes camera center + zoom that comfortably frames a collection of lat/lon points.
     *
     * When [trimOutliers] is true and a large library spans a huge geographic range (> 70° lon
     * or > 50° lat), trims the outermost 0.5% on each side so a few stray or far-away photos
     * don't pull the initial overview camera into an empty ocean.
     */
    fun fitBounds(
        lats: DoubleArray,
        lons: DoubleArray,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        tileSizePx: Double,
        paddingFraction: Double = 0.14,
        trimOutliers: Boolean = false
    ): Triple<Double, Double, Double> {
        if (lats.isEmpty() || viewportWidthPx <= 1f || viewportHeightPx <= 1f) {
            return Triple(35.86, 104.19, 3.6) // China overview default
        }
        val n = lats.size
        val wxs = DoubleArray(n) { lonToWorldX(lons[it]) }
        val wys = DoubleArray(n) { latToWorldY(lats[it]) }

        var minWx: Double
        var maxWx: Double
        var minWy: Double
        var maxWy: Double

        if (trimOutliers && n >= 40) {
            wxs.sort()
            wys.sort()
            val rawSpanLon = (wxs[n - 1] - wxs[0]) * 360.0
            val rawSpanLat = abs(worldYToLat(wys[0]) - worldYToLat(wys[n - 1]))
            if (rawSpanLon > 70.0 || rawSpanLat > 50.0) {
                val trim = (n * 0.005).toInt().coerceIn(1, n / 10)
                minWx = wxs[trim]
                maxWx = wxs[n - 1 - trim]
                minWy = wys[trim]
                maxWy = wys[n - 1 - trim]
            } else {
                minWx = wxs[0]
                maxWx = wxs[n - 1]
                minWy = wys[0]
                maxWy = wys[n - 1]
            }
        } else {
            minWx = Double.POSITIVE_INFINITY
            maxWx = Double.NEGATIVE_INFINITY
            minWy = Double.POSITIVE_INFINITY
            maxWy = Double.NEGATIVE_INFINITY
            for (i in 0 until n) {
                val wx = wxs[i]
                val wy = wys[i]
                if (wx < minWx) minWx = wx
                if (wx > maxWx) maxWx = wx
                if (wy < minWy) minWy = wy
                if (wy > maxWy) maxWy = wy
            }
        }

        val centerWx = (minWx + maxWx) * 0.5
        val centerWy = (minWy + maxWy) * 0.5
        val spanWx = (maxWx - minWx).coerceAtLeast(1e-5)
        val spanWy = (maxWy - minWy).coerceAtLeast(1e-5)

        val usableW = viewportWidthPx.toDouble() * (1.0 - paddingFraction * 2.0).coerceAtLeast(0.2)
        val usableH = viewportHeightPx.toDouble() * (1.0 - paddingFraction * 2.0).coerceAtLeast(0.2)

        val zoomX = ln(usableW / (spanWx * tileSizePx)) / ln(2.0)
        val zoomY = ln(usableH / (spanWy * tileSizePx)) / ln(2.0)
        val zoom = min(zoomX, zoomY).coerceIn(1.8, 14.5)
        return Triple(worldYToLat(centerWy), worldXToLon(centerWx), zoom)
    }
}

/**
 * A viewport-independent world-space cluster precomputed at a discrete integer zoom level.
 *
 * Because world binning never depends on camera pan position or viewport bounds, panning the map
 * keeps every cluster's membership, count, cover photo, and geographic anchor 100% stable.
 */
data class WorldPhotoCluster(
    val id: String,
    val worldXNorm: Double,
    val worldYNorm: Double,
    val centerLat: Double,
    val centerLon: Double,
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
    val coverPhoto: PhotoGeoPointRow,
    val photoIds: List<String>,
    val primaryLocationLabel: String?
) {
    val count: Int get() = photoIds.size

    /** True if the photos inside span a meaningful distance and zooming in can split them further. */
    val canSplitFurther: Boolean
        get() = count > 1 && ((maxLat - minLat) > 0.0008 || (maxLon - minLon) > 0.0008)
}

/**
 * A cluster projected onto current screen coordinates for rendering as a thumbnail pin.
 */
data class PhotoMapCluster(
    val id: String,
    val screenX: Float,
    val screenY: Float,
    val centerLat: Double,
    val centerLon: Double,
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
    val coverPhoto: PhotoGeoPointRow,
    val photoIds: List<String>,
    val primaryLocationLabel: String?
) {
    val count: Int get() = photoIds.size

    val canSplitFurther: Boolean
        get() = count > 1 && ((maxLat - minLat) > 0.0008 || (maxLon - minLon) > 0.0008)
}

data class MapViewportClusteringResult(
    val clusters: List<PhotoMapCluster>,
    val visiblePhotoIds: List<String>
)

/**
 * Fast O(N) world-space spatial clusterer for up to tens of thousands of geotagged photos.
 *
 * Clustering is computed in fixed Web-Mercator world coordinates at discrete integer zoom levels
 * and cached per zoom level. Panning or fractional pinch-zooming simply reprojects the cached
 * world clusters onto the live camera — eliminating pin jumping, cover flickering, and spurious
 * merging/splitting during map interaction.
 */
object PhotoMapClusterer {

    /**
     * Builds deterministic, viewport-independent clusters in world space for a quantized
     * [clusterZoom] (e.g. 0.5-zoom steps).
     */
    fun buildWorldClusters(
        photos: List<PhotoGeoPointRow>,
        clusterZoom: Double,
        tileSizePx: Double,
        cellSizePx: Float,
        useGcj02: Boolean
    ): List<WorldPhotoCluster> {
        if (photos.isEmpty() || cellSizePx <= 1f || tileSizePx <= 1.0) {
            return emptyList()
        }

        val clampedZ = clusterZoom.coerceIn(1.0, 18.0)
        val worldPx = WebMercatorProjection.worldSizePx(clampedZ, tileSizePx)
        val cellPxD = cellSizePx.toDouble()

        class Bucket {
            var sumWx = 0.0
            var sumWy = 0.0
            var sumLat = 0.0
            var sumLon = 0.0
            var minLat = Double.POSITIVE_INFINITY
            var maxLat = Double.NEGATIVE_INFINITY
            var minLon = Double.POSITIVE_INFINITY
            var maxLon = Double.NEGATIVE_INFINITY
            lateinit var cover: PhotoGeoPointRow
            val ids = ArrayList<String>()
            var bestLocation: String? = null
        }

        val buckets = HashMap<Long, Bucket>(min(photos.size, 512))

        for (p in photos) {
            val dispLat: Double
            val dispLon: Double
            if (useGcj02) {
                val (gLat, gLon) = GeoCoordinateTransform.wgs84ToGcj02(p.latitude, p.longitude)
                dispLat = gLat
                dispLon = gLon
            } else {
                dispLat = p.latitude
                dispLon = p.longitude
            }

            val wx = WebMercatorProjection.lonToWorldX(dispLon) * worldPx
            val wy = WebMercatorProjection.latToWorldY(dispLat) * worldPx
            val gx = floor(wx / cellPxD).toInt()
            val gy = floor(wy / cellPxD).toInt()
            val key = (gx.toLong() shl 32) xor (gy.toLong() and 0xffffffffL)

            val bucket = buckets.getOrPut(key) {
                Bucket().apply {
                    cover = p
                    bestLocation = p.locationName
                }
            }
            bucket.sumWx += wx
            bucket.sumWy += wy
            bucket.sumLat += dispLat
            bucket.sumLon += dispLon
            if (dispLat < bucket.minLat) bucket.minLat = dispLat
            if (dispLat > bucket.maxLat) bucket.maxLat = dispLat
            if (dispLon < bucket.minLon) bucket.minLon = dispLon
            if (dispLon > bucket.maxLon) bucket.maxLon = dispLon
            bucket.ids.add(p.id)
            if (p.assetDate > bucket.cover.assetDate ||
                (p.assetDate == bucket.cover.assetDate && p.id < bucket.cover.id)
            ) {
                bucket.cover = p
                if (!p.locationName.isNullOrBlank()) bucket.bestLocation = p.locationName
            } else if (bucket.bestLocation.isNullOrBlank() && !p.locationName.isNullOrBlank()) {
                bucket.bestLocation = p.locationName
            }
        }

        // Deterministic sort so merge order never varies across frames or viewport positions.
        val sortedBuckets = buckets.values.sortedWith(
            compareByDescending<Bucket> { it.ids.size }
                .thenByDescending { it.cover.assetDate }
                .thenBy { it.cover.id }
        )

        // O(M) spatial-hash collision merge in world pixels at clusterZoom.
        val mergeDist = cellPxD * 0.96
        val mergeDistSq = mergeDist * mergeDist
        val spatialIndex = HashMap<Long, ArrayList<Bucket>>(sortedBuckets.size)
        val merged = ArrayList<Bucket>(sortedBuckets.size)

        fun cellKey(cx: Int, cy: Int): Long = (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)

        for (b in sortedBuckets) {
            val bx = b.sumWx / b.ids.size
            val by = b.sumWy / b.ids.size
            val cx = floor(bx / mergeDist).toInt()
            val cy = floor(by / mergeDist).toInt()

            var nearestTarget: Bucket? = null
            var nearestDistSq = mergeDistSq

            for (dxCell in -1..1) {
                for (dyCell in -1..1) {
                    val candidates = spatialIndex[cellKey(cx + dxCell, cy + dyCell)] ?: continue
                    for (target in candidates) {
                        val tx = target.sumWx / target.ids.size
                        val ty = target.sumWy / target.ids.size
                        var ddx = bx - tx
                        if (ddx > worldPx * 0.5) ddx -= worldPx
                        if (ddx < -worldPx * 0.5) ddx += worldPx
                        val ddy = by - ty
                        val dSq = ddx * ddx + ddy * ddy
                        if (dSq < nearestDistSq) {
                            nearestDistSq = dSq
                            nearestTarget = target
                        }
                    }
                }
            }

            if (nearestTarget != null) {
                nearestTarget.sumWx += b.sumWx
                nearestTarget.sumWy += b.sumWy
                nearestTarget.sumLat += b.sumLat
                nearestTarget.sumLon += b.sumLon
                nearestTarget.minLat = min(nearestTarget.minLat, b.minLat)
                nearestTarget.maxLat = max(nearestTarget.maxLat, b.maxLat)
                nearestTarget.minLon = min(nearestTarget.minLon, b.minLon)
                nearestTarget.maxLon = max(nearestTarget.maxLon, b.maxLon)
                nearestTarget.ids.addAll(b.ids)
                if (b.cover.assetDate > nearestTarget.cover.assetDate) {
                    nearestTarget.cover = b.cover
                }
                if (nearestTarget.bestLocation.isNullOrBlank() && !b.bestLocation.isNullOrBlank()) {
                    nearestTarget.bestLocation = b.bestLocation
                }
            } else {
                merged.add(b)
                spatialIndex.getOrPut(cellKey(cx, cy)) { ArrayList(2) }.add(b)
            }
        }

        // Draw smaller clusters first so high-count hero pins render cleanly on top.
        return merged
            .sortedWith(compareBy<Bucket> { it.ids.size }.thenBy { it.cover.id })
            .map { b ->
                val n = b.ids.size.toDouble()
                val avgWxNorm = ((b.sumWx / n) / worldPx).coerceIn(0.0, 1.0)
                val avgWyNorm = ((b.sumWy / n) / worldPx).coerceIn(0.0, 1.0)
                WorldPhotoCluster(
                    id = b.cover.id,
                    worldXNorm = avgWxNorm,
                    worldYNorm = avgWyNorm,
                    centerLat = b.sumLat / n,
                    centerLon = b.sumLon / n,
                    minLat = b.minLat,
                    maxLat = b.maxLat,
                    minLon = b.minLon,
                    maxLon = b.maxLon,
                    coverPhoto = b.cover,
                    photoIds = b.ids,
                    primaryLocationLabel = b.bestLocation
                )
            }
    }

    /**
     * Projects precomputed [worldClusters] onto the current live camera viewport.
     */
    fun projectVisibleClusters(
        worldClusters: List<WorldPhotoCluster>,
        centerLat: Double,
        centerLon: Double,
        zoom: Double,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        tileSizePx: Double,
        marginPx: Float
    ): List<PhotoMapCluster> {
        if (worldClusters.isEmpty() || viewportWidthPx <= 1f || viewportHeightPx <= 1f) {
            return emptyList()
        }
        val worldPx = WebMercatorProjection.worldSizePx(zoom, tileSizePx)
        val centerWx = WebMercatorProjection.lonToWorldX(centerLon) * worldPx
        val centerWy = WebMercatorProjection.latToWorldY(centerLat) * worldPx
        val halfW = viewportWidthPx * 0.5
        val halfH = viewportHeightPx * 0.5
        val m = marginPx.toDouble()

        val result = ArrayList<PhotoMapCluster>(min(worldClusters.size, 64))
        for (wc in worldClusters) {
            var dx = wc.worldXNorm * worldPx - centerWx
            if (dx > worldPx * 0.5) dx -= worldPx
            if (dx < -worldPx * 0.5) dx += worldPx
            val dy = wc.worldYNorm * worldPx - centerWy

            val sx = halfW + dx
            val sy = halfH + dy
            if (sx < -m || sx > viewportWidthPx + m || sy < -m || sy > viewportHeightPx + m) {
                continue
            }
            result.add(
                PhotoMapCluster(
                    id = wc.id,
                    screenX = sx.toFloat(),
                    screenY = sy.toFloat(),
                    centerLat = wc.centerLat,
                    centerLon = wc.centerLon,
                    minLat = wc.minLat,
                    maxLat = wc.maxLat,
                    minLon = wc.minLon,
                    maxLon = wc.maxLon,
                    coverPhoto = wc.coverPhoto,
                    photoIds = wc.photoIds,
                    primaryLocationLabel = wc.primaryLocationLabel
                )
            )
        }
        return result
    }

    /**
     * Collects IDs of all photos currently inside the visible map viewport (used for Grid mode).
     */
    fun findVisiblePhotoIds(
        photos: List<PhotoGeoPointRow>,
        centerLat: Double,
        centerLon: Double,
        zoom: Double,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        tileSizePx: Double,
        useGcj02: Boolean
    ): List<String> {
        if (photos.isEmpty() || viewportWidthPx <= 1f || viewportHeightPx <= 1f) {
            return emptyList()
        }
        val worldPx = WebMercatorProjection.worldSizePx(zoom, tileSizePx)
        val centerWx = WebMercatorProjection.lonToWorldX(centerLon) * worldPx
        val centerWy = WebMercatorProjection.latToWorldY(centerLat) * worldPx
        val halfW = viewportWidthPx * 0.5
        val halfH = viewportHeightPx * 0.5

        val visibleIds = ArrayList<String>(min(photos.size, 256))
        for (p in photos) {
            val dispLat: Double
            val dispLon: Double
            if (useGcj02) {
                val (gLat, gLon) = GeoCoordinateTransform.wgs84ToGcj02(p.latitude, p.longitude)
                dispLat = gLat
                dispLon = gLon
            } else {
                dispLat = p.latitude
                dispLon = p.longitude
            }
            var dx = WebMercatorProjection.lonToWorldX(dispLon) * worldPx - centerWx
            if (dx > worldPx * 0.5) dx -= worldPx
            if (dx < -worldPx * 0.5) dx += worldPx
            val dy = WebMercatorProjection.latToWorldY(dispLat) * worldPx - centerWy
            val sx = halfW + dx
            val sy = halfH + dy
            if (sx >= 0.0 && sx <= viewportWidthPx && sy >= 0.0 && sy <= viewportHeightPx) {
                visibleIds.add(p.id)
            }
        }
        return visibleIds
    }

    /** Convenience helper combining world clustering + projection + visible IDs (for tests). */
    fun clusterInViewport(
        photos: List<PhotoGeoPointRow>,
        centerLat: Double,
        centerLon: Double,
        zoom: Double,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        tileSizePx: Double,
        cellSizePx: Float,
        useGcj02: Boolean
    ): MapViewportClusteringResult {
        val worldClusters = buildWorldClusters(
            photos = photos,
            clusterZoom = kotlin.math.round(zoom * 2.0) * 0.5,
            tileSizePx = tileSizePx,
            cellSizePx = cellSizePx,
            useGcj02 = useGcj02
        )
        val visible = projectVisibleClusters(
            worldClusters = worldClusters,
            centerLat = centerLat,
            centerLon = centerLon,
            zoom = zoom,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx,
            tileSizePx = tileSizePx,
            marginPx = cellSizePx
        )
        val ids = findVisiblePhotoIds(
            photos = photos,
            centerLat = centerLat,
            centerLon = centerLon,
            zoom = zoom,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx,
            tileSizePx = tileSizePx,
            useGcj02 = useGcj02
        )
        return MapViewportClusteringResult(clusters = visible, visiblePhotoIds = ids)
    }
}
