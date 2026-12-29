package app.acloudroid.qwq.feature.photos.ui.map

import app.acloudroid.qwq.data.settings.MapTileProviderPreference
import app.acloudroid.qwq.data.settings.ResolvedMapProvider
import app.acloudroid.qwq.data.settings.resolveMapProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.abs

class MapProviderResolverTest {

    @Test
    fun `explicit preferences override account region and locale`() {
        assertEquals(
            ResolvedMapProvider.AMAP,
            resolveMapProvider(MapTileProviderPreference.AMAP, isChinaMainlandAccount = false, locale = Locale.US)
        )
        assertEquals(
            ResolvedMapProvider.OPENSTREETMAP,
            resolveMapProvider(MapTileProviderPreference.OPENSTREETMAP, isChinaMainlandAccount = true, locale = Locale.SIMPLIFIED_CHINESE)
        )
        assertEquals(
            ResolvedMapProvider.OPENTOPOMAP,
            resolveMapProvider(MapTileProviderPreference.OPENTOPOMAP, isChinaMainlandAccount = true, locale = Locale.SIMPLIFIED_CHINESE)
        )
    }

    @Test
    fun `auto weights account region, language, and photo GPS distribution`() {
        val zhHans = Locale.Builder().setLanguage("zh").setScript("Hans").build()
        val zhHansHk = Locale.Builder().setLanguage("zh").setScript("Hans").setRegion("HK").build()
        val zhTw = Locale.Builder().setLanguage("zh").setRegion("TW").build()
        val zhHk = Locale.Builder().setLanguage("zh").setRegion("HK").build()
        val zhBare = Locale.Builder().setLanguage("zh").build()

        // 1. China mainland account + Simplified Chinese (+3 +2 = +5) -> AMap
        assertEquals(ResolvedMapProvider.AMAP, resolveMapProvider(MapTileProviderPreference.AUTO, true, Locale.SIMPLIFIED_CHINESE))
        assertEquals(ResolvedMapProvider.AMAP, resolveMapProvider(MapTileProviderPreference.AUTO, true, zhHans))
        assertEquals(ResolvedMapProvider.AMAP, resolveMapProvider(MapTileProviderPreference.AUTO, true, zhBare))
        assertEquals(ResolvedMapProvider.AMAP, resolveMapProvider(MapTileProviderPreference.AUTO, true, Locale.SIMPLIFIED_CHINESE, 0.10f)) // +3 +2 -2 = +3

        // 2. China mainland account + English: no photos (+3 -1 = +2 -> AMap), mostly overseas (+3 -1 -2 = 0 -> OSM)
        assertEquals(ResolvedMapProvider.AMAP, resolveMapProvider(MapTileProviderPreference.AUTO, true, Locale.US))
        assertEquals(ResolvedMapProvider.OPENSTREETMAP, resolveMapProvider(MapTileProviderPreference.AUTO, true, Locale.US, 0.10f))

        // 3. Global account + Simplified Chinese + no photos (-1 +2 = +1) -> AMap
        assertEquals(ResolvedMapProvider.AMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, Locale.SIMPLIFIED_CHINESE))

        // 4. Global account + English + mostly China mainland photos (-1 -1 +3 = +1) -> AMap
        assertEquals(ResolvedMapProvider.AMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, Locale.US, 0.80f))

        // 5. Global account + Simplified Chinese + mostly overseas photos (-1 +2 -2 = -1) -> OSM
        assertEquals(ResolvedMapProvider.OPENSTREETMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, Locale.SIMPLIFIED_CHINESE, 0.05f))

        // 6. Global account + Traditional Chinese (-1 -1 = -2) -> OSM
        assertEquals(ResolvedMapProvider.OPENSTREETMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, zhTw))
        assertEquals(ResolvedMapProvider.OPENSTREETMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, zhHk))
        assertEquals(ResolvedMapProvider.OPENSTREETMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, zhHansHk))
        assertEquals(ResolvedMapProvider.OPENSTREETMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, zhTw, 0.10f))

        // 7. Global account + English/Japanese (-1 -1 = -2) -> OSM
        assertEquals(ResolvedMapProvider.OPENSTREETMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, Locale.US))
        assertEquals(ResolvedMapProvider.OPENSTREETMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, Locale.JAPAN, 0.10f))

        // 8. Mixed photo ratio (0.40f -> 0) falls back to account + language
        assertEquals(ResolvedMapProvider.AMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, Locale.SIMPLIFIED_CHINESE, 0.40f))
        assertEquals(ResolvedMapProvider.OPENSTREETMAP, resolveMapProvider(MapTileProviderPreference.AUTO, false, Locale.US, 0.40f))
    }

    @Test
    fun `gcj02ToWgs84 round trips accurately in China mainland and is identity overseas`() {
        val chinaPoints = listOf(
            39.9042 to 116.4074, // Beijing
            36.0671 to 120.3826  // Qingdao
        )
        for ((lat, lon) in chinaPoints) {
            val (gLat, gLon) = GeoCoordinateTransform.wgs84ToGcj02(lat, lon)
            assertTrue("Expected China mainland GCJ-02 offset", abs(gLat - lat) > 0.0005 || abs(gLon - lon) > 0.0005)
            val (rLat, rLon) = GeoCoordinateTransform.gcj02ToWgs84(gLat, gLon)
            assertTrue("Round-trip lat error too large: ${abs(rLat - lat)}", abs(rLat - lat) < 1e-5)
            assertTrue("Round-trip lon error too large: ${abs(rLon - lon)}", abs(rLon - lon) < 1e-5)
        }

        val outsidePoints = listOf(
            35.6762 to 139.6503,  // Tokyo
            37.3346 to -122.0090, // Cupertino
            25.0330 to 121.5654   // Taipei
        )
        for ((lat, lon) in outsidePoints) {
            assertEquals(lat to lon, GeoCoordinateTransform.wgs84ToGcj02(lat, lon))
            assertEquals(lat to lon, GeoCoordinateTransform.gcj02ToWgs84(lat, lon))
        }
    }

    @Test
    fun `buildMapTileUrl produces expected URLs for AMap, OSM, OpenTopoMap and EOX satellite`() {
        assertEquals(
            "https://webrd02.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=2&style=8&x=10&y=3&z=5",
            buildMapTileUrl(TileKey(ResolvedMapProvider.AMAP, MapBaseStyle.STANDARD, TileLayer.BASE, 5, 10, 3))
        )
        assertNull(
            buildMapTileUrl(TileKey(ResolvedMapProvider.AMAP, MapBaseStyle.STANDARD, TileLayer.LABEL_OVERLAY, 5, 10, 3))
        )
        assertEquals(
            "https://tile.openstreetmap.org/5/10/3.png",
            buildMapTileUrl(TileKey(ResolvedMapProvider.OPENSTREETMAP, MapBaseStyle.STANDARD, TileLayer.BASE, 5, 10, 3))
        )
        assertEquals(
            "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2021_3857/default/g/5/3/10.jpg",
            buildMapTileUrl(TileKey(ResolvedMapProvider.OPENSTREETMAP, MapBaseStyle.SATELLITE, TileLayer.BASE, 5, 10, 3))
        )
        assertEquals(
            "https://tiles.maps.eox.at/wmts/1.0.0/overlay_base_bright_3857/default/g/5/3/10.png",
            buildMapTileUrl(TileKey(ResolvedMapProvider.OPENTOPOMAP, MapBaseStyle.SATELLITE, TileLayer.LABEL_OVERLAY, 5, 10, 3))
        )
        assertEquals(
            "https://b.tile.opentopomap.org/5/10/3.png",
            buildMapTileUrl(TileKey(ResolvedMapProvider.OPENTOPOMAP, MapBaseStyle.STANDARD, TileLayer.BASE, 5, 10, 3))
        )
        assertEquals(
            "https://b.tile.opentopomap.org/5/10/3.png",
            buildMapTileUrl(TileKey(ResolvedMapProvider.OPENTOPOMAP, MapBaseStyle.DARK, TileLayer.BASE, 5, 10, 3))
        )
        assertEquals(14, MapBaseStyle.SATELLITE.maxNativeZoom(ResolvedMapProvider.OPENSTREETMAP))
        assertEquals(14, MapBaseStyle.SATELLITE.maxNativeZoom(ResolvedMapProvider.OPENTOPOMAP))
        assertEquals(19, MapBaseStyle.STANDARD.maxNativeZoom(ResolvedMapProvider.OPENSTREETMAP))
        assertEquals(17, MapBaseStyle.STANDARD.maxNativeZoom(ResolvedMapProvider.OPENTOPOMAP))
    }
}
