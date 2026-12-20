package app.acloudroid.qwq.feature.photos.ui.map

import app.acloudroid.qwq.feature.photos.data.db.PhotoGeoPointRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PhotoMapMathTest {

    @Test
    fun gcj02OffsetsChinaMainlandOnly() {
        // Beijing Tiananmen WGS-84 -> GCJ-02 should shift east & slightly north
        val (gLat, gLon) = GeoCoordinateTransform.wgs84ToGcj02(39.9087, 116.3975)
        assertTrue("Expected positive lat shift in China", gLat > 39.9087)
        assertTrue("Expected positive lon shift in China", gLon > 116.3975)
        assertTrue(abs(gLat - 39.9087) < 0.01)
        assertTrue(abs(gLon - 116.3975) < 0.01)

        // Tokyo (overseas) should remain untouched
        val (tLat, tLon) = GeoCoordinateTransform.wgs84ToGcj02(35.6762, 139.6503)
        assertEquals(35.6762, tLat, 1e-9)
        assertEquals(139.6503, tLon, 1e-9)

        // Taipei (Taiwan) should remain untouched
        assertFalse(GeoCoordinateTransform.isInChinaMainland(25.0330, 121.5654))
    }

    @Test
    fun mercatorRoundTripsCoordinates() {
        val samples = listOf(
            35.96 to 120.197,
            43.8256 to 87.6168,
            -33.8688 to 151.2093,
            40.7128 to -74.0060
        )
        for ((lat, lon) in samples) {
            val wx = WebMercatorProjection.lonToWorldX(lon)
            val wy = WebMercatorProjection.latToWorldY(lat)
            assertEquals(lat, WebMercatorProjection.worldYToLat(wy), 1e-6)
            assertEquals(lon, WebMercatorProjection.worldXToLon(wx), 1e-6)
        }
    }

    @Test
    fun clustererGroupsNearbyPointsAndSplitsDistantRegions() {
        val photos = listOf(
            samplePhoto("qd1", 35.96, 120.19, 1000L, "山东 · 青岛 · 黄岛区"),
            samplePhoto("qd2", 35.97, 120.20, 2000L, "山东 · 青岛 · 黄岛区"),
            samplePhoto("xj1", 43.82, 87.61, 3000L, "新疆 · 乌鲁木齐")
        )
        val result = PhotoMapClusterer.clusterInViewport(
            photos = photos,
            centerLat = 39.5,
            centerLon = 104.0,
            zoom = 4.0,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1920f,
            tileSizePx = 512.0,
            cellSizePx = 180f,
            useGcj02 = true
        )
        assertEquals(3, result.visiblePhotoIds.size)
        assertEquals(2, result.clusters.size)
        val qdCluster = result.clusters.first { it.count == 2 }
        assertEquals("qd2", qdCluster.coverPhoto.id) // newest photo is cover
        assertEquals("山东 · 青岛 · 黄岛区", qdCluster.primaryLocationLabel)
    }

    @Test
    fun worldClustersRemainInvariantAcrossMapPanning() {
        val photos = (1..25).map { idx ->
            samplePhoto(
                id = "p$idx",
                lat = 35.90 + (idx % 5) * 0.03,
                lon = 120.10 + (idx / 5) * 0.03,
                date = idx * 1000L,
                loc = "山东 · 青岛 · 黄岛区"
            )
        }
        val first = PhotoMapClusterer.clusterInViewport(
            photos = photos,
            centerLat = 35.96,
            centerLon = 120.16,
            zoom = 10.4,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1920f,
            tileSizePx = 512.0,
            cellSizePx = 180f,
            useGcj02 = true
        )
        val panned = PhotoMapClusterer.clusterInViewport(
            photos = photos,
            centerLat = 35.991,
            centerLon = 120.193,
            zoom = 10.4,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1920f,
            tileSizePx = 512.0,
            cellSizePx = 180f,
            useGcj02 = true
        )
        assertEquals(
            first.clusters.map { it.id to it.count },
            panned.clusters.map { it.id to it.count }
        )
    }

    private fun samplePhoto(
        id: String,
        lat: Double,
        lon: Double,
        date: Long,
        loc: String
    ) = PhotoGeoPointRow(
        id = id,
        masterId = "m_$id",
        filename = "$id.jpg",
        assetDate = date,
        mediaType = "IMAGE",
        duration = 0L,
        thumbUrl = null,
        urlFetchedAt = 0L,
        sessionGeneration = 0,
        latitude = lat,
        longitude = lon,
        locationName = loc,
        locationSearchText = loc
    )
}
