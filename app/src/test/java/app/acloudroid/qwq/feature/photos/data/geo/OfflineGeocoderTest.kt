package app.acloudroid.qwq.feature.photos.data.geo

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

class OfflineGeocoderTest {

    companion object {
        private lateinit var index: OfflineGeoIndex

        @JvmStatic
        @BeforeClass
        fun setUp() {
            val candidates = listOf(
                File("src/main/assets/geo/world_geo.aclg"),
                File("app/src/main/assets/geo/world_geo.aclg")
            )
            val assetFile = candidates.firstOrNull { it.exists() }
                ?: error("world_geo.aclg not found from cwd=${File(".").absolutePath}")
            index = assetFile.inputStream().use { OfflineGeoIndex.loadFromGzipStream(it) }
        }
    }

    @Test
    fun resolvesXinjiangCitiesAndRemoteDesertCorrectly() {
        // Urumqi
        val urumqi = index.resolve(43.8256, 87.6168)
        assertNotNull(urumqi)
        assertTrue("expected 新疆 in ${urumqi!!.searchText}", urumqi.searchText.contains("新疆"))
        assertTrue("expected 乌鲁木齐 in ${urumqi.displayName}", urumqi.displayName.contains("乌鲁木齐"))

        // Kashgar
        val kashgar = index.resolve(39.4704, 75.9898)
        assertNotNull(kashgar)
        assertTrue(kashgar!!.searchText.contains("新疆"))
        assertTrue(kashgar.searchText.contains("喀什"))

        // Ili (Yining)
        val ili = index.resolve(43.9169, 81.3242)
        assertNotNull(ili)
        assertTrue(ili!!.searchText.contains("新疆"))
        assertTrue(ili.searchText.contains("伊犁"))

        // Remote Lop Nur / Ruoqiang inside Bayingol, Xinjiang (far from city centers, tests polygon border accuracy)
        val ruoqiang = index.resolve(39.023, 88.168)
        assertNotNull(ruoqiang)
        assertTrue("expected 新疆 for remote Ruoqiang, got $ruoqiang", ruoqiang!!.searchText.contains("新疆"))
        assertTrue("expected 巴音郭楞 for remote Ruoqiang, got $ruoqiang", ruoqiang.searchText.contains("巴音郭楞"))
    }

    @Test
    fun resolvesMajorChinaCitiesAndSarAndTaiwan() {
        val beijing = index.resolve(39.9042, 116.4074)
        assertNotNull(beijing)
        assertTrue(beijing!!.searchText.contains("北京"))
        assertTrue(beijing.searchText.contains("Beijing"))

        val shanghai = index.resolve(31.2304, 121.4737)
        assertNotNull(shanghai)
        assertTrue(shanghai!!.searchText.contains("上海"))

        val hongKong = index.resolve(22.3193, 114.1694)
        assertNotNull(hongKong)
        assertTrue(hongKong!!.searchText.contains("香港"))

        val taipei = index.resolve(25.0330, 121.5654)
        assertNotNull(taipei)
        assertTrue(taipei!!.searchText.contains("台湾"))
        assertTrue(taipei.searchText.contains("台北"))
    }

    @Test
    fun resolvesChinaCountiesAndDistrictsAccurately() {
        // Qingdao Huangdao District (West Coast)
        val huangdao = index.resolve(35.960, 120.197)
        assertNotNull(huangdao)
        assertTrue("expected 黄岛区 in $huangdao", huangdao!!.displayName.contains("黄岛区"))
        assertTrue(huangdao.searchText.contains("黄岛"))
        assertTrue(huangdao.searchText.contains("西海岸"))
        assertTrue(huangdao.searchText.contains("青岛"))

        // Weifang Gaomi City
        val gaomi = index.resolve(36.383, 119.756)
        assertNotNull(gaomi)
        assertTrue("expected 高密市 in $gaomi", gaomi!!.displayName.contains("高密市"))
        assertTrue(gaomi.searchText.contains("高密"))
        assertTrue(gaomi.searchText.contains("潍坊"))

        // Dezhou Wucheng County
        val wucheng = index.resolve(37.210, 116.070)
        assertNotNull(wucheng)
        assertTrue("expected 武城县 in $wucheng", wucheng!!.displayName.contains("武城县"))
        assertTrue(wucheng.searchText.contains("武城"))
        assertTrue(wucheng.searchText.contains("德州"))

        // Shanghai Pudong New Area
        val pudong = index.resolve(31.221, 121.544)
        assertNotNull(pudong)
        assertTrue("expected 浦东新区 in $pudong", pudong!!.displayName.contains("浦东新区"))
        assertTrue(pudong.searchText.contains("浦东"))
    }

    @Test
    fun resolvesOverseasDestinationsBilingually() {
        val tokyo = index.resolve(35.6762, 139.6503)
        assertNotNull(tokyo)
        assertTrue(tokyo!!.searchText.contains("日本"))
        assertTrue(tokyo.searchText.contains("东京"))
        assertTrue(tokyo.searchText.contains("Tokyo"))

        val nyc = index.resolve(40.7128, -74.0060)
        assertNotNull(nyc)
        assertTrue(nyc!!.searchText.contains("美国"))
        assertTrue(nyc.searchText.contains("纽约"))
        assertTrue(nyc.searchText.contains("New York"))

        val paris = index.resolve(48.8566, 2.3522)
        assertNotNull(paris)
        assertTrue(paris!!.searchText.contains("法国"))
        assertTrue(paris.searchText.contains("巴黎"))

        val bangkok = index.resolve(13.7563, 100.5018)
        assertNotNull(bangkok)
        assertTrue(bangkok!!.searchText.contains("泰国"))
        assertTrue(bangkok.searchText.contains("曼谷"))
    }

    @Test
    fun returnsNullForInvalidAndMidOceanCoordinates() {
        assertNull(index.resolve(0.0, 0.0))
        assertNull(index.resolve(Double.NaN, 120.0))
        assertNull(index.resolve(91.0, 120.0))
        // Middle of Pacific Ocean
        assertNull(index.resolve(10.0, -140.0))
    }
}
