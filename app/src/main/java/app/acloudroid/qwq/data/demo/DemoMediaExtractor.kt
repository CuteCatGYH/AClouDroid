package app.acloudroid.qwq.data.demo

import android.content.Context
import android.util.Log
import app.acloudroid.qwq.feature.drive.data.DrivePreviewCache
import java.io.File

/**
 * Extracts bundled author-captured demo media (`assets/demo/`) into `cacheDir/demo_media/` and
 * populates [DrivePreviewCache] with offline sample documents so Photos, Live Photos, Videos, and
 * Drive document previews work identically to real cloud assets without any network traffic.
 */
object DemoMediaExtractor {

    private const val TAG = "DemoMediaExtractor"
    private const val ASSET_DIR = "demo"
    private const val CACHE_DIR_NAME = "demo_media"

    val ASSET_FILES = listOf(
        "photo_01_ili_cloud.jpg",
        "photo_02_ili_sheep.jpg",
        "photo_03_tianshan.jpg",
        "photo_04_duku_pano.jpg",
        "photo_05_zhangye.jpg",
        "photo_06_qingdao_sunset.jpg",
        "photo_07_qingdao_skyline.jpg",
        "photo_08_dezhou_turbines.jpg",
        "photo_09_emerald_lake.jpg",
        "photo_10_emerald_aerial.jpg",
        "photo_11_canton_tower.jpg",
        "photo_12_hemu_panorama.jpg",
        "photo_13_huangling.jpg",
        "live_14_weihai_seagulls.jpg",
        "live_14_weihai_seagulls.mp4",
        "video_15_hemu_poster.jpg",
        "video_15_hemu.mp4",
        "photo_16_harbin_villas.jpg",
        "photo_17_harbin_ice.jpg",
        "video_18_ili_flock_poster.jpg",
        "video_18_ili_flock.mp4",
        "video_19_qingdao_flight_poster.jpg",
        "video_19_qingdao_flight.mp4",
        "video_20_sheep_closeup_poster.jpg",
        "video_20_sheep_closeup.mp4",
        "avatar_pet_seagull.jpg",
        "avatar_pet_sheep.jpg",
    )

    data class ExtractedDemoFiles(
        val mediaDir: File,
        val driveFileSizes: Map<String, Long>,
    ) {
        fun fileFor(assetName: String): File = File(mediaDir, assetName)
        fun uriFor(assetName: String): String = "file://${fileFor(assetName).absolutePath}"
        fun sizeFor(assetName: String): Long = fileFor(assetName).length().coerceAtLeast(1L)
    }

    fun extractAll(context: Context, isZh: Boolean): ExtractedDemoFiles {
        val dir = File(context.cacheDir, CACHE_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

        for (name in ASSET_FILES) {
            val target = File(dir, name)
            if (!target.exists() || target.length() == 0L) {
                runCatching {
                    context.assets.open("$ASSET_DIR/$name").use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                }.onFailure { e ->
                    Log.w(TAG, "Failed to extract demo asset $name: ${e.message}")
                }
            }
        }

        val previewCache = DrivePreviewCache(context)
        val driveSizes = linkedMapOf<String, Long>()

        fun writeTextDoc(drivewsid: String, ext: String, displayName: String, content: String) {
            val file = previewCache.getPreviewFile(drivewsid, ext, displayName)
            file.writeText(content, Charsets.UTF_8)
            driveSizes[drivewsid] = file.length().coerceAtLeast(1L)
        }

        fun copyMediaDoc(drivewsid: String, ext: String, displayName: String, assetName: String) {
            val src = File(dir, assetName)
            val dst = previewCache.getPreviewFile(drivewsid, ext, displayName)
            if (src.exists()) {
                src.copyTo(dst, overwrite = true)
            }
            driveSizes[drivewsid] = dst.length().coerceAtLeast(1L)
        }

        writeTextDoc(
            drivewsid = DemoIds.DRIVE_FILE_XINJIANG_MD,
            ext = "md",
            displayName = if (isZh) "新疆独库与阿勒泰路书.md" else "Xinjiang Duku & Altay Roadtrip Guide.md",
            content = buildXinjiangGuideMarkdown(isZh),
        )
        writeTextDoc(
            drivewsid = DemoIds.DRIVE_FILE_QINGGAN_MD,
            ext = "md",
            displayName = if (isZh) "青甘大环线摄影攻略.md" else "Qinghai-Gansu Photography Itinerary.md",
            content = buildQingGanMarkdown(isZh),
        )
        writeTextDoc(
            drivewsid = DemoIds.DRIVE_FILE_GEAR_JSON,
            ext = "json",
            displayName = if (isZh) "摄影器材与参数记录.json" else "Camera Gear & EXIF Notes.json",
            content = buildCameraGearJson(),
        )
        writeTextDoc(
            drivewsid = DemoIds.DRIVE_FILE_ABOUT_TXT,
            ext = "txt",
            displayName = if (isZh) "关于 AClouDroid 演示模式.txt" else "About AClouDroid Demo Mode.txt",
            content = buildAboutDemoText(isZh),
        )
        copyMediaDoc(
            drivewsid = DemoIds.DRIVE_FILE_EMERALD_JPG,
            ext = "jpg",
            displayName = if (isZh) "大柴旦翡翠湖航拍.jpg" else "Dachaidan Emerald Lake Aerial.jpg",
            assetName = "photo_10_emerald_aerial.jpg",
        )
        copyMediaDoc(
            drivewsid = DemoIds.DRIVE_FILE_HEMU_MP4,
            ext = "mp4",
            displayName = if (isZh) "禾木村木屋实拍片段.mp4" else "Hemu Village Cabins Clip.mp4",
            assetName = "video_15_hemu.mp4",
        )

        return ExtractedDemoFiles(mediaDir = dir, driveFileSizes = driveSizes)
    }

    fun clearDemoFiles(context: Context) {
        runCatching {
            File(context.cacheDir, CACHE_DIR_NAME).deleteRecursively()
        }
        runCatching {
            File(context.cacheDir, "drive_preview").deleteRecursively()
        }
    }

    private fun buildXinjiangGuideMarkdown(isZh: Boolean): String = if (isZh) {
        """
        # 新疆独库公路与阿勒泰路书（2024 夏）

        > 记录 2024 年 7 月北疆自驾沿线的核心机位、海拔变化与航拍参数。

        ## 核心打卡机位
        | 日期 | 地点 | 推荐视角 | 对应成片 |
        | :--- | :--- | :--- | :--- |
        | 7 月 14 日 | 阿勒泰 · 禾木村 | 山坡木屋村落全景 + 河谷晨雾 | 禾木村全景 / 5 秒实拍视频 |
        | 7 月 15 日 | 塔城 · G217 独库公路 | 竖幅无人机全景俯拍峡谷与蓝湖 | 独库全景（Hasselblad L2D-20c） |
        | 7 月 15 日 | 伊犁 · 天山高海拔垭口 | 云海盘山路与山脊羊群 | 伊犁云海 / 草原羊群 |

        ## 行前检查清单
        - [x] 无人机 3 块电池满电 + 车载快充
        - [x] ND8 / ND16 滤镜与偏振镜（应对高原强光）
        - [x] 下载离线地图与地理索引
        - [ ] 回程后统一整理原片并备份至 iCloud 照片

        ## 航拍提示
        高原垭口午后易起云雾与阵风，建议在 **14:00–18:00** 光线斜射时起飞，可同时捕捉山体层次与流动云海。
        """.trimIndent()
    } else {
        """
        # Xinjiang Duku Highway & Altay Roadtrip Guide (Summer 2024)

        > Field notes from our July 2024 Northern Xinjiang drive covering viewpoints, altitude shifts, and drone settings.

        ## Featured Photo Spots
        | Date | Location | Recommended Angle | Featured Shot |
        | :--- | :--- | :--- | :--- |
        | Jul 14 | Altay · Hemu Village | Valley panorama over wooden cabins & river | Hemu Panorama / 5s Video |
        | Jul 15 | Tacheng · G217 Duku Hwy | Vertical drone panorama over turquoise alpine lake | Duku Pano (Hasselblad L2D-20c) |
        | Jul 15 | Ili · Tianshan Ridge | Misty switchbacks & sheep ridge above clouds | Ili Cloud Peak / Sheep Ridge |

        ## Packing Checklist
        - [x] 3 drone batteries charged + car fast charger
        - [x] ND8 / ND16 & CPL filters for high-altitude glare
        - [x] Offline map tiles & geocoding index ready
        - [ ] Organize RAW/JPG originals and back up to iCloud Photos

        ## Flight Tips
        Afternoon winds and fast-moving clouds build around mountain passes. Flying between **14:00 and 18:00** delivers dramatic side light and rolling cloud layers.
        """.trimIndent()
    }

    private fun buildQingGanMarkdown(isZh: Boolean): String = if (isZh) {
        """
        # 青甘大环线摄影攻略

        ## 1. 青海 · 大柴旦翡翠湖
        - **俯拍构图**：拉高至 120–180 米垂直俯拍，可同时收入翡翠绿、蒂芙尼蓝与明黄盐池的天然色块拼接。
        - **平视机位**：前景保留红顶小屋与蜿蜒盐堤，远景以祁连山脉收尾。

        ## 2. 甘肃 · 张掖七彩丹霞
        - **最佳时段**：雨后初晴或下午 15:30 之后，砂岩红、赭石、浅灰纹理层次最立体。
        - **注意事项**：景区内禁飞无人机，适合广角与中焦段手机/相机拍摄。
        """.trimIndent()
    } else {
        """
        # Qinghai–Gansu Loop Photography Guide

        ## 1. Qinghai · Dachaidan Emerald Lake
        - **Top-down Aerial**: Climb to 120–180 m for abstract turquoise, jade, and lime mineral pool mosaics.
        - **Scenic Overlook**: Frame the red-roofed cabin and salt causeways in the foreground against distant desert peaks.

        ## 2. Gansu · Zhangye Danxia Rainbow Mountains
        - **Best Light**: After light rain or post-15:30 when low-angle sunlight brings out crimson and ochre strata.
        - **Note**: Drones are prohibited inside the geopark; wide and medium handheld lenses work best.
        """.trimIndent()
    }

    private fun buildCameraGearJson(): String = """
        {
          "demoProfile": "AClouDroid Field Kit",
          "cameras": [
            {
              "name": "DJI Mavic 3 Pro (Hasselblad L2D-20c / FC4382)",
              "highlights": ["Ili Cloud Peak", "Duku Highway Panorama", "Qingdao Twilight", "Emerald Lake Aerial"]
            },
            {
              "name": "Samsung Galaxy Z Fold8 Ultra",
              "highlights": ["Weihai Seagulls Live Photo (f/2.4, 1/100s, ISO 25)"]
            },
            {
              "name": "iPhone SE (3rd generation)",
              "highlights": ["Hemu Village Cabins 4K Clip (5.13s)"]
            },
            {
              "name": "Google Pixel 5",
              "highlights": ["Zhangye Danxia Rainbow Mountains"]
            }
          ],
          "offlineDemo": true
        }
    """.trimIndent()

    private fun buildAboutDemoText(isZh: Boolean): String = if (isZh) {
        """
        欢迎体验 AClouDroid 演示模式！

        当前页面中的所有照片、实况照片、视频、云盘文档、备忘录、提醒事项与储存空间数据均完全离线保存在本机临时沙盒中：
        - 不会连接 Apple iCloud 或任何第三方服务器；
        - 不会修改系统日历、联系人或启动后台备份任务；
        - 你可以自由体验照片时间线、双指缩放、照片地图、实况照片播放、视频播放、文档预览以及 4 套界面设计风格（Material 3 Expressive / One UI / Miuix / Material）。

        如需连接你的真实 Apple 账号，点击右上角头像或前往「设置」选择「登录 iCloud 账号」，所有演示数据将自动彻底清除。
        """.trimIndent()
    } else {
        """
        Welcome to AClouDroid Demo Mode!

        All photos, Live Photos, videos, Drive documents, Notes, Reminders, and Storage metrics shown here run 100% offline inside a temporary local sandbox:
        - Zero connections to Apple iCloud or any third-party backend;
        - No system Calendar/Contacts sync or background backup jobs are scheduled;
        - Feel free to explore the timeline gallery, pinch-to-zoom, Photo Map, Live Photo & video playback, Drive document previews, and all 4 UI design styles (Material 3 Expressive, One UI, Miuix, Material).

        Tap the top-right account avatar or open Settings -> "Sign in to iCloud" anytime to clear all demo data and connect your own Apple Account.
        """.trimIndent()
    }
}
