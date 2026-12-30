package app.acloudroid.qwq.data.demo

import android.content.Context
import app.acloudroid.qwq.di.AppContainer
import app.acloudroid.qwq.feature.drive.data.db.DriveItemEntity
import app.acloudroid.qwq.feature.notes.data.NoteAttachmentEntity
import app.acloudroid.qwq.feature.notes.data.NoteDocumentModel
import app.acloudroid.qwq.feature.notes.data.NoteEntity
import app.acloudroid.qwq.feature.notes.data.NoteFolderEntity
import app.acloudroid.qwq.feature.notes.data.NoteMediaEntity
import app.acloudroid.qwq.feature.notes.data.NoteParagraphModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphStyles
import app.acloudroid.qwq.feature.notes.data.NoteSpanModel
import app.acloudroid.qwq.feature.notes.data.NotesRichDocumentSerializer
import app.acloudroid.qwq.feature.photos.data.db.PERSON_SOURCE_LOCAL_AI
import app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumRelationEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMemoryAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMemoryEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMonthIndexEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonEntity
import app.acloudroid.qwq.feature.photos.data.db.ScanStateEntity
import app.acloudroid.qwq.feature.photos.data.geo.OfflineGeocoder
import app.acloudroid.qwq.feature.reminders.data.ReminderEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderHashtagEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderListEntity
import app.acloudroid.qwq.feature.storage.data.FamilyMemberUsage
import app.acloudroid.qwq.feature.storage.data.FamilyStorageSummary
import app.acloudroid.qwq.feature.storage.data.StorageMediaCategory
import app.acloudroid.qwq.feature.storage.data.StorageQuotaStatus
import app.acloudroid.qwq.feature.storage.data.StorageUsageSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

internal object DemoIds {
    const val DRIVE_FOLDER_TRAVEL = "FOLDER::com.apple.CloudDocs::demo_folder_travel"
    const val DRIVE_FOLDER_MEDIA = "FOLDER::com.apple.CloudDocs::demo_folder_media"
    const val DRIVE_FILE_XINJIANG_MD = "FILE::com.apple.CloudDocs::demo_xinjiang_guide"
    const val DRIVE_FILE_QINGGAN_MD = "FILE::com.apple.CloudDocs::demo_qinggan_guide"
    const val DRIVE_FILE_GEAR_JSON = "FILE::com.apple.CloudDocs::demo_gear_json"
    const val DRIVE_FILE_ABOUT_TXT = "FILE::com.apple.CloudDocs::demo_about_txt"
    const val DRIVE_FILE_EMERALD_JPG = "FILE::com.apple.CloudDocs::demo_emerald_aerial"
    const val DRIVE_FILE_HEMU_MP4 = "FILE::com.apple.CloudDocs::demo_hemu_clip"

    const val ALBUM_NORTHWEST = "demo_album_northwest"
    const val ALBUM_COAST_CITY = "demo_album_coast_city"
}

/**
 * Seeds completely offline, cohesive travel-photography sample data across Photos (including a real
 * Live Photo and 5-second video), Drive, Notes, Reminders, and iCloud Storage Overview.
 *
 * All primary keys carry the `demo_` prefix, and all data is wiped automatically when exiting Demo
 * Mode or on cold start if the process was killed before exiting.
 */
object DemoModeSeeder {

    private data class DemoPhotoSpec(
        val id: String,
        val filename: String,
        val assetFile: String,
        val videoFile: String? = null,
        val mediaType: String = "IMAGE",
        val itemType: String = "public.jpeg",
        val durationMs: Long = 0L,
        val width: Int,
        val height: Int,
        val year: Int,
        val month: Int,
        val day: Int,
        val hour: Int,
        val minute: Int,
        val second: Int = 0,
        val isFavorite: Boolean = false,
        val albumId: String,
        val lat: Double,
        val lon: Double,
        val fallbackLocationZh: String,
        val fallbackLocationEn: String,
        val cameraMake: String,
        val cameraModel: String,
        val fNumber: Double,
        val exposureTime: Double,
        val iso: Int,
        val focalLength: Double,
    )

    private val PHOTO_SPECS = listOf(
        // 2026-12: Weihai Seagulls real Samsung Motion Photo -> LIVE_PHOTO
        DemoPhotoSpec(
            id = "demo_photo_14_weihai_live",
            filename = "IMG_20261223_Weihai_Seagulls.HEIC",
            assetFile = "live_14_weihai_seagulls.jpg",
            videoFile = "live_14_weihai_seagulls.mp4",
            mediaType = "LIVE_PHOTO",
            itemType = "public.heic",
            durationMs = 3000L,
            width = 1200,
            height = 1600,
            year = 2026, month = 12, day = 23, hour = 15, minute = 54, second = 15,
            isFavorite = true,
            albumId = DemoIds.ALBUM_COAST_CITY,
            lat = 37.5011, lon = 122.1228,
            fallbackLocationZh = "山东 · 威海", fallbackLocationEn = "Weihai, Shandong",
            cameraMake = "samsung", cameraModel = "Galaxy Z Fold8 Ultra",
            fNumber = 2.4, exposureTime = 0.01, iso = 25, focalLength = 7.0,
        ),
        // 2025-10: Wuyuan Huangling Shaiqiu (Autumn harvest)
        DemoPhotoSpec(
            id = "demo_photo_13_huangling",
            filename = "IMG_20251018_Wuyuan_Huangling.JPG",
            assetFile = "photo_13_huangling.jpg",
            width = 1200, height = 1600,
            year = 2025, month = 10, day = 18, hour = 10, minute = 26,
            isFavorite = true,
            albumId = DemoIds.ALBUM_COAST_CITY,
            lat = 29.3278, lon = 118.1280,
            fallbackLocationZh = "江西 · 婺源", fallbackLocationEn = "Wuyuan, Jiangxi",
            cameraMake = "Apple", cameraModel = "iPhone 16 Pro",
            fNumber = 2.8, exposureTime = 0.004, iso = 64, focalLength = 15.66,
        ),
        // 2025-02: Guangzhou Canton Tower
        DemoPhotoSpec(
            id = "demo_photo_11_canton_tower",
            filename = "IMG_20250214_Canton_Tower.JPG",
            assetFile = "photo_11_canton_tower.jpg",
            width = 1200, height = 1600,
            year = 2025, month = 2, day = 14, hour = 16, minute = 12,
            albumId = DemoIds.ALBUM_COAST_CITY,
            lat = 23.1064, lon = 113.3245,
            fallbackLocationZh = "广东 · 广州", fallbackLocationEn = "Guangzhou, Guangdong",
            cameraMake = "Google", cameraModel = "Pixel 8 Pro",
            fNumber = 1.68, exposureTime = 0.001, iso = 42, focalLength = 6.9,
        ),
        // 2025-01: Harbin Ice and Snow World (Nano Banana tourist-cleaned)
        DemoPhotoSpec(
            id = "demo_photo_17_harbin_ice",
            filename = "PXL_20250123_Harbin_Ice_World.JPG",
            assetFile = "photo_17_harbin_ice.jpg",
            width = 1600, height = 1200,
            year = 2025, month = 1, day = 23, hour = 13, minute = 59, second = 7,
            isFavorite = true,
            albumId = DemoIds.ALBUM_COAST_CITY,
            lat = 45.7770, lon = 126.5557,
            fallbackLocationZh = "黑龙江 · 哈尔滨", fallbackLocationEn = "Harbin, Heilongjiang",
            cameraMake = "Google", cameraModel = "Pixel 6",
            fNumber = 2.2, exposureTime = 0.000176, iso = 50, focalLength = 2.35,
        ),
        // 2025-01: Harbin Sun Island snow-covered European cottages
        DemoPhotoSpec(
            id = "demo_photo_16_harbin_villas",
            filename = "DJI_20250122_Harbin_Snow_Villas.JPG",
            assetFile = "photo_16_harbin_villas.jpg",
            width = 1600, height = 900,
            year = 2025, month = 1, day = 22, hour = 13, minute = 17, second = 0,
            isFavorite = true,
            albumId = DemoIds.ALBUM_COAST_CITY,
            lat = 45.7865, lon = 126.5940,
            fallbackLocationZh = "黑龙江 · 哈尔滨", fallbackLocationEn = "Harbin, Heilongjiang",
            cameraMake = "DJI", cameraModel = "FC4382",
            fNumber = 2.8, exposureTime = 0.0125, iso = 100, focalLength = 19.35,
        ),
        // 2024-11: Qingdao bay coastline seen from aircraft window (5.0s video)
        DemoPhotoSpec(
            id = "demo_video_19_qingdao_flight",
            filename = "IMG_2958_Qingdao_Aerial_Coast.MP4",
            assetFile = "video_19_qingdao_flight_poster.jpg",
            videoFile = "video_19_qingdao_flight.mp4",
            mediaType = "VIDEO",
            itemType = "public.mpeg-4",
            durationMs = 5010L,
            width = 1280, height = 720,
            year = 2024, month = 11, day = 27, hour = 8, minute = 21, second = 39,
            albumId = DemoIds.ALBUM_COAST_CITY,
            lat = 35.9804, lon = 120.2653,
            fallbackLocationZh = "山东 · 青岛", fallbackLocationEn = "Qingdao, Shandong",
            cameraMake = "Apple", cameraModel = "iPhone SE (3rd generation)",
            fNumber = 1.8, exposureTime = 0.002, iso = 32, focalLength = 3.99,
        ),
        // 2024-10: Dezhou autumn farm sheep close-up (5.0s video)
        DemoPhotoSpec(
            id = "demo_video_20_sheep_closeup",
            filename = "IMG_2299_Autumn_Flock.MP4",
            assetFile = "video_20_sheep_closeup_poster.jpg",
            videoFile = "video_20_sheep_closeup.mp4",
            mediaType = "VIDEO",
            itemType = "public.mpeg-4",
            durationMs = 5000L,
            width = 1280, height = 720,
            year = 2024, month = 10, day = 4, hour = 16, minute = 6, second = 32,
            albumId = DemoIds.ALBUM_COAST_CITY,
            lat = 37.2221, lon = 115.9545,
            fallbackLocationZh = "山东 · 德州", fallbackLocationEn = "Dezhou, Shandong",
            cameraMake = "Apple", cameraModel = "iPhone SE (3rd generation)",
            fNumber = 1.8, exposureTime = 0.004, iso = 40, focalLength = 3.99,
        ),
        // 2024-10: Dezhou autumn wind turbines
        DemoPhotoSpec(
            id = "demo_photo_08_dezhou_turbines",
            filename = "DJI_20241002_Dezhou_Turbines.JPG",
            assetFile = "photo_08_dezhou_turbines.jpg",
            width = 1600, height = 900,
            year = 2024, month = 10, day = 2, hour = 16, minute = 18, second = 50,
            albumId = DemoIds.ALBUM_COAST_CITY,
            lat = 37.2059, lon = 115.9153,
            fallbackLocationZh = "山东 · 德州", fallbackLocationEn = "Dezhou, Shandong",
            cameraMake = "DJI", cameraModel = "FC4382",
            fNumber = 2.8, exposureTime = 0.008333, iso = 100, focalLength = 19.35,
        ),
        // 2024-09: Qingdao twilight skyline
        DemoPhotoSpec(
            id = "demo_photo_07_qingdao_skyline",
            filename = "DJI_20240915_Qingdao_Skyline.JPG",
            assetFile = "photo_07_qingdao_skyline.jpg",
            width = 1600, height = 900,
            year = 2024, month = 9, day = 15, hour = 18, minute = 33, second = 36,
            isFavorite = true,
            albumId = DemoIds.ALBUM_COAST_CITY,
            lat = 35.9450, lon = 120.1916,
            fallbackLocationZh = "山东 · 青岛", fallbackLocationEn = "Qingdao, Shandong",
            cameraMake = "DJI", cameraModel = "FC4382",
            fNumber = 2.8, exposureTime = 0.066667, iso = 300, focalLength = 19.35,
        ),
        // 2024-07: Xinjiang trip (7 items including 2 videos & Duku panorama)
        DemoPhotoSpec(
            id = "demo_photo_02_ili_sheep",
            filename = "DJI_20240715_Ili_Cloud_Flock.JPG",
            assetFile = "photo_02_ili_sheep.jpg",
            width = 1600, height = 900,
            year = 2024, month = 7, day = 15, hour = 17, minute = 42, second = 58,
            isFavorite = true,
            albumId = DemoIds.ALBUM_NORTHWEST,
            lat = 43.4116, lon = 84.3727,
            fallbackLocationZh = "新疆 · 伊犁", fallbackLocationEn = "Ili, Xinjiang",
            cameraMake = "DJI", cameraModel = "FC4382",
            fNumber = 2.8, exposureTime = 0.066667, iso = 100, focalLength = 19.35,
        ),
        DemoPhotoSpec(
            id = "demo_video_18_ili_flock",
            filename = "DJI_20240715_Ili_Ridge_Aerial.MP4",
            assetFile = "video_18_ili_flock_poster.jpg",
            videoFile = "video_18_ili_flock.mp4",
            mediaType = "VIDEO",
            itemType = "public.mpeg-4",
            durationMs = 3060L,
            width = 1280, height = 720,
            year = 2024, month = 7, day = 15, hour = 17, minute = 41, second = 16,
            albumId = DemoIds.ALBUM_NORTHWEST,
            lat = 43.4122, lon = 84.3735,
            fallbackLocationZh = "新疆 · 伊犁", fallbackLocationEn = "Ili, Xinjiang",
            cameraMake = "DJI", cameraModel = "Mavic 3 Pro",
            fNumber = 2.8, exposureTime = 0.016, iso = 100, focalLength = 19.35,
        ),
        DemoPhotoSpec(
            id = "demo_photo_01_ili_cloud",
            filename = "DJI_20240715_Ili_Misty_Pass.JPG",
            assetFile = "photo_01_ili_cloud.jpg",
            width = 1600, height = 900,
            year = 2024, month = 7, day = 15, hour = 17, minute = 37, second = 28,
            albumId = DemoIds.ALBUM_NORTHWEST,
            lat = 43.4236, lon = 84.3809,
            fallbackLocationZh = "新疆 · 伊犁", fallbackLocationEn = "Ili, Xinjiang",
            cameraMake = "DJI", cameraModel = "FC4382",
            fNumber = 2.8, exposureTime = 0.066667, iso = 140, focalLength = 19.35,
        ),
        DemoPhotoSpec(
            id = "demo_photo_04_duku_pano",
            filename = "DJI_20240715_Duku_Highway_Pano.JPG",
            assetFile = "photo_04_duku_pano.jpg",
            width = 833, height = 2000,
            year = 2024, month = 7, day = 15, hour = 14, minute = 54, second = 5,
            isFavorite = true,
            albumId = DemoIds.ALBUM_NORTHWEST,
            lat = 43.7384, lon = 84.4137,
            fallbackLocationZh = "新疆 · 塔城", fallbackLocationEn = "Tacheng, Xinjiang",
            cameraMake = "Hasselblad", cameraModel = "L2D-20c",
            fNumber = 2.8, exposureTime = 0.033333, iso = 100, focalLength = 12.29,
        ),
        DemoPhotoSpec(
            id = "demo_photo_03_tianshan",
            filename = "DJI_20240715_Tianshan_Peak.JPG",
            assetFile = "photo_03_tianshan.jpg",
            width = 1600, height = 900,
            year = 2024, month = 7, day = 15, hour = 13, minute = 44, second = 25,
            albumId = DemoIds.ALBUM_NORTHWEST,
            lat = 43.8365, lon = 84.4683,
            fallbackLocationZh = "新疆 · 伊犁", fallbackLocationEn = "Ili, Xinjiang",
            cameraMake = "DJI", cameraModel = "FC4382",
            fNumber = 2.8, exposureTime = 0.02, iso = 100, focalLength = 19.35,
        ),
        DemoPhotoSpec(
            id = "demo_photo_12_hemu_panorama",
            filename = "DJI_20240714_Hemu_Village.JPG",
            assetFile = "photo_12_hemu_panorama.jpg",
            width = 1600, height = 900,
            year = 2024, month = 7, day = 14, hour = 16, minute = 25,
            isFavorite = true,
            albumId = DemoIds.ALBUM_NORTHWEST,
            lat = 48.5672, lon = 87.4328,
            fallbackLocationZh = "新疆 · 阿勒泰 · 布尔津县", fallbackLocationEn = "Altay, Xinjiang",
            cameraMake = "Hasselblad", cameraModel = "L2D-20c",
            fNumber = 2.8, exposureTime = 0.0125, iso = 100, focalLength = 12.29,
        ),
        DemoPhotoSpec(
            id = "demo_video_15_hemu",
            filename = "IMG_1393_Hemu_Cabins.MP4",
            assetFile = "video_15_hemu_poster.jpg",
            videoFile = "video_15_hemu.mp4",
            mediaType = "VIDEO",
            itemType = "public.mpeg-4",
            durationMs = 5130L,
            width = 1280, height = 720,
            year = 2024, month = 7, day = 14, hour = 15, minute = 50, second = 41,
            albumId = DemoIds.ALBUM_NORTHWEST,
            lat = 48.5699, lon = 87.4310,
            fallbackLocationZh = "新疆 · 阿勒泰 · 布尔津县", fallbackLocationEn = "Altay, Xinjiang",
            cameraMake = "Apple", cameraModel = "iPhone SE (3rd generation)",
            fNumber = 1.8, exposureTime = 0.008, iso = 40, focalLength = 3.99,
        ),
        // 2023-07: Qinghai-Gansu Loop & Qingdao sunset (4 items)
        DemoPhotoSpec(
            id = "demo_photo_06_qingdao_sunset",
            filename = "DJI_20230716_Qingdao_Sunset.JPG",
            assetFile = "photo_06_qingdao_sunset.jpg",
            width = 1600, height = 900,
            year = 2023, month = 7, day = 16, hour = 18, minute = 34, second = 20,
            albumId = DemoIds.ALBUM_COAST_CITY,
            lat = 35.9247, lon = 120.2173,
            fallbackLocationZh = "山东 · 青岛", fallbackLocationEn = "Qingdao, Shandong",
            cameraMake = "DJI", cameraModel = "FC220",
            fNumber = 2.2, exposureTime = 0.000842, iso = 100, focalLength = 4.73,
        ),
        DemoPhotoSpec(
            id = "demo_photo_10_emerald_aerial",
            filename = "DJI_20230709_Emerald_Lake_TopDown.JPG",
            assetFile = "photo_10_emerald_aerial.jpg",
            width = 1600, height = 1152,
            year = 2023, month = 7, day = 9, hour = 14, minute = 15,
            isFavorite = true,
            albumId = DemoIds.ALBUM_NORTHWEST,
            lat = 37.8492, lon = 95.3185,
            fallbackLocationZh = "青海 · 海西", fallbackLocationEn = "Haixi, Qinghai",
            cameraMake = "Hasselblad", cameraModel = "L2D-20c",
            fNumber = 2.8, exposureTime = 0.002, iso = 100, focalLength = 12.29,
        ),
        DemoPhotoSpec(
            id = "demo_photo_09_emerald_lake",
            filename = "DJI_20230709_Emerald_Lake_Pools.JPG",
            assetFile = "photo_09_emerald_lake.jpg",
            width = 1600, height = 900,
            year = 2023, month = 7, day = 9, hour = 13, minute = 48,
            albumId = DemoIds.ALBUM_NORTHWEST,
            lat = 37.8475, lon = 95.3208,
            fallbackLocationZh = "青海 · 海西", fallbackLocationEn = "Haixi, Qinghai",
            cameraMake = "Hasselblad", cameraModel = "L2D-20c",
            fNumber = 2.8, exposureTime = 0.0016, iso = 100, focalLength = 12.29,
        ),
        DemoPhotoSpec(
            id = "demo_photo_05_zhangye",
            filename = "PXL_20230706_Zhangye_Danxia.JPG",
            assetFile = "photo_05_zhangye.jpg",
            width = 1600, height = 1200,
            year = 2023, month = 7, day = 6, hour = 15, minute = 30, second = 8,
            albumId = DemoIds.ALBUM_NORTHWEST,
            lat = 38.9576, lon = 100.0504,
            fallbackLocationZh = "甘肃 · 张掖", fallbackLocationEn = "Zhangye, Gansu",
            cameraMake = "Google", cameraModel = "Pixel 5",
            fNumber = 2.2, exposureTime = 0.000591, iso = 38, focalLength = 2.22,
        ),
    )

    suspend fun seedAll(context: Context, container: AppContainer) = withContext(Dispatchers.IO) {
        val isZh = isChineseLocale(context)
        val extracted = DemoMediaExtractor.extractAll(context, isZh)
        val geocoder = OfflineGeocoder(context)
        val now = System.currentTimeMillis()

        seedPhotos(container, extracted, geocoder, isZh, now)
        seedDrive(container, extracted, isZh, now)
        seedNotes(container, extracted, isZh)
        seedReminders(container, isZh, now)
        container.storageRepository.setDemoSnapshot(buildDemoStorageSnapshot(isZh))
    }

    private suspend fun seedPhotos(
        container: AppContainer,
        extracted: DemoMediaExtractor.ExtractedDemoFiles,
        geocoder: OfflineGeocoder,
        isZh: Boolean,
        now: Long,
    ) {
        val db = container.photoDatabase
        val assets = PHOTO_SPECS.map { spec ->
            val epochMs = localEpochMs(spec.year, spec.month, spec.day, spec.hour, spec.minute, spec.second)
            val ym = yearMonthFromEpoch(epochMs)
            val imgUri = extracted.uriFor(spec.assetFile)
            val imgSize = extracted.sizeFor(spec.assetFile)
            val vidUri = spec.videoFile?.let { extracted.uriFor(it) }
            val vidSize = spec.videoFile?.let { extracted.sizeFor(it) } ?: 0L

            val resolvedPlace = runCatching { geocoder.resolve(spec.lat, spec.lon) }.getOrNull()
            val locName = resolvedPlace?.displayName?.takeIf { it.isNotBlank() }
                ?: if (isZh) spec.fallbackLocationZh else spec.fallbackLocationEn
            val locSearch = buildString {
                if (resolvedPlace != null) append(resolvedPlace.searchText).append(' ')
                append(spec.fallbackLocationZh).append(' ').append(spec.fallbackLocationEn)
            }.trim()

            val dtStr = String.format(
                Locale.US,
                "%04d:%02d:%02d %02d:%02d:%02d",
                spec.year, spec.month, spec.day, spec.hour, spec.minute, spec.second
            )
            val exifJson = buildExifJson(
                cameraMake = spec.cameraMake,
                cameraModel = spec.cameraModel,
                fNumber = spec.fNumber,
                exposureTime = spec.exposureTime,
                iso = spec.iso,
                focalLength = spec.focalLength,
                dateTimeOriginal = dtStr,
                pixelWidth = spec.width,
                pixelHeight = spec.height,
                lat = spec.lat,
                lon = spec.lon,
            )

            PhotoAssetEntity(
                id = spec.id,
                masterId = "master_${spec.id}",
                filename = spec.filename,
                assetDate = epochMs,
                addedDate = epochMs,
                isFavorite = spec.isFavorite,
                isHidden = false,
                duration = spec.durationMs,
                mediaType = spec.mediaType,
                itemType = spec.itemType,
                width = spec.width,
                height = spec.height,
                size = if (spec.mediaType == "VIDEO") vidSize else imgSize,
                videoComplSize = if (spec.mediaType == "LIVE_PHOTO") vidSize else 0L,
                thumbUrl = imgUri,
                medUrl = imgUri,
                originalUrl = if (spec.mediaType == "VIDEO") vidUri else imgUri,
                videoComplUrl = if (spec.mediaType == "LIVE_PHOTO") vidUri else null,
                recordChangeTag = "demo-tag-1",
                urlFetchedAt = now,
                sessionGeneration = container.sessionManager.getSessionGeneration(),
                yearMonth = ym,
                exifJson = exifJson,
                exifFetchedAt = now,
                latitude = spec.lat,
                longitude = spec.lon,
                locationName = locName,
                locationSearchText = locSearch,
                locationCheckedAt = now,
            )
        }

        db.photoDao().upsertAll(assets)

        // Build exact month index matching the seeded rows (with coverAssetId = newest per month)
        val monthEntries = assets
            .groupBy { it.yearMonth }
            .map { (ym, list) ->
                val sorted = list.sortedWith(compareByDescending<PhotoAssetEntity> { it.assetDate }.thenBy { it.id })
                PhotoMonthIndexEntity(
                    yearMonth = ym,
                    itemCount = sorted.size,
                    firstAssetDate = sorted.first().assetDate,
                    lastAssetDate = sorted.last().assetDate,
                    isComplete = true,
                    coverAssetId = sorted.first().id,
                )
            }
        db.photoMonthIndexDao().upsertAll(monthEntries)

        db.scanStateDao().set(
            ScanStateEntity(
                key = ScanStateEntity.KEY_MONTH_SCAN,
                lastMarker = null,
                isComplete = true,
                scannedCount = assets.size,
                estimatedTotal = assets.size,
                updatedAt = now,
            )
        )

        // Curated albums linked to the exact seeded photos
        val nwPhotos = assets.filter { a ->
            PHOTO_SPECS.first { it.id == a.id }.albumId == DemoIds.ALBUM_NORTHWEST
        }
        val coastPhotos = assets.filter { a ->
            PHOTO_SPECS.first { it.id == a.id }.albumId == DemoIds.ALBUM_COAST_CITY
        }
        val albums = listOf(
            PhotoAlbumEntity(
                id = DemoIds.ALBUM_NORTHWEST,
                name = if (isZh) "西北与疆北纪行" else "Xinjiang & Northwest",
                albumType = 0,
                position = 1L,
                coverMasterId = nwPhotos.firstOrNull()?.masterId,
                coverThumbUrl = nwPhotos.firstOrNull()?.thumbUrl,
                cachedItemCount = nwPhotos.size,
                updatedAt = now,
            ),
            PhotoAlbumEntity(
                id = DemoIds.ALBUM_COAST_CITY,
                name = if (isZh) "山海与城市光影" else "Coasts & Skylines",
                albumType = 0,
                position = 2L,
                coverMasterId = coastPhotos.firstOrNull()?.masterId,
                coverThumbUrl = coastPhotos.firstOrNull()?.thumbUrl,
                cachedItemCount = coastPhotos.size,
                updatedAt = now,
            ),
        )
        db.photoCollectionDao().upsertAlbums(albums)

        val relations = buildList {
            nwPhotos.forEachIndexed { idx, p ->
                add(
                    PhotoAlbumRelationEntity(
                        albumId = DemoIds.ALBUM_NORTHWEST,
                        assetId = p.id,
                        relationRecordName = "demo_rel_nw_$idx",
                        position = idx.toLong(),
                        isKeyAsset = idx == 0,
                    )
                )
            }
            coastPhotos.forEachIndexed { idx, p ->
                add(
                    PhotoAlbumRelationEntity(
                        albumId = DemoIds.ALBUM_COAST_CITY,
                        assetId = p.id,
                        relationRecordName = "demo_rel_cc_$idx",
                        position = idx.toLong(),
                        isKeyAsset = idx == 0,
                    )
                )
            }
        }
        db.photoCollectionDao().upsertRelations(relations)

        // Seed People & Pets (2 charming wildlife/pet clusters with crisp cropped local avatars)
        val personSeagullId = "demo_person_seagull"
        val personSheepId = "demo_person_sheep"
        db.photoCollectionDao().upsertPersons(
            listOf(
                PhotoPersonEntity(
                    id = personSeagullId,
                    displayName = if (isZh) "威海海鸥" else "Weihai Seagulls",
                    fullName = if (isZh) "威海海鸥" else "Weihai Seagulls",
                    verifiedType = 1,
                    detectionType = 2,
                    manualSortOrder = 1L,
                    sourceKind = PERSON_SOURCE_LOCAL_AI,
                    localAvatarPath = extracted.fileFor("avatar_pet_seagull.jpg").absolutePath,
                ),
                PhotoPersonEntity(
                    id = personSheepId,
                    displayName = if (isZh) "山坡小羊" else "Pasture Sheep",
                    fullName = if (isZh) "山坡小羊" else "Pasture Sheep",
                    verifiedType = 1,
                    detectionType = 2,
                    manualSortOrder = 2L,
                    sourceKind = PERSON_SOURCE_LOCAL_AI,
                    localAvatarPath = extracted.fileFor("avatar_pet_sheep.jpg").absolutePath,
                ),
            )
        )
        db.photoCollectionDao().upsertPersonAssetLinks(
            listOf(
                PhotoPersonAssetEntity(personSeagullId, "demo_photo_14_weihai_live", PERSON_SOURCE_LOCAL_AI),
                PhotoPersonAssetEntity(personSheepId, "demo_photo_02_ili_sheep", PERSON_SOURCE_LOCAL_AI),
                PhotoPersonAssetEntity(personSheepId, "demo_video_18_ili_flock", PERSON_SOURCE_LOCAL_AI),
                PhotoPersonAssetEntity(personSheepId, "demo_video_20_sheep_closeup", PERSON_SOURCE_LOCAL_AI),
            )
        )

        // Seed Memories (3 curated trip/seasonal memories linked to our seeded assets)
        val memXinjiangIds = listOf(
            "demo_photo_04_duku_pano",
            "demo_photo_02_ili_sheep",
            "demo_video_18_ili_flock",
            "demo_photo_01_ili_cloud",
            "demo_photo_03_tianshan",
            "demo_photo_12_hemu_panorama",
            "demo_video_15_hemu",
        )
        val memQingGanIds = listOf(
            "demo_photo_10_emerald_aerial",
            "demo_photo_09_emerald_lake",
            "demo_photo_05_zhangye",
        )
        val memSeasonsIds = listOf(
            "demo_photo_17_harbin_ice",
            "demo_photo_16_harbin_villas",
            "demo_photo_14_weihai_live",
            "demo_photo_13_huangling",
            "demo_photo_11_canton_tower",
            "demo_video_19_qingdao_flight",
            "demo_photo_07_qingdao_skyline",
            "demo_photo_06_qingdao_sunset",
            "demo_photo_08_dezhou_turbines",
            "demo_video_20_sheep_closeup",
        )
        db.photoCollectionDao().upsertMemories(
            listOf(
                PhotoMemoryEntity(
                    id = "demo_memory_xinjiang",
                    title = if (isZh) "北疆云海与独库" else "Northern Xinjiang",
                    subtitle = if (isZh) "2024 年 7 月 · 伊犁与阿勒泰" else "July 2024 · Ili & Altay",
                    createDate = localEpochMs(2024, 7, 16, 12, 0),
                    keyAssetId = "demo_photo_04_duku_pano",
                    isFavorite = true,
                    assetCount = memXinjiangIds.size,
                ),
                PhotoMemoryEntity(
                    id = "demo_memory_seasons",
                    title = if (isZh) "冬雪与山海光影" else "Snow, Coasts & Skylines",
                    subtitle = if (isZh) "2024–2026 · 跨越四季的旅途" else "2024–2026 · Across Four Seasons",
                    createDate = localEpochMs(2025, 1, 24, 18, 0),
                    keyAssetId = "demo_photo_16_harbin_villas",
                    isFavorite = true,
                    assetCount = memSeasonsIds.size,
                ),
                PhotoMemoryEntity(
                    id = "demo_memory_qinggan",
                    title = if (isZh) "青甘翡翠与丹霞" else "Emerald Lake & Danxia",
                    subtitle = if (isZh) "2023 年 7 月 · 青海与甘肃" else "July 2023 · Qinghai & Gansu",
                    createDate = localEpochMs(2023, 7, 10, 18, 0),
                    keyAssetId = "demo_photo_10_emerald_aerial",
                    assetCount = memQingGanIds.size,
                ),
            )
        )
        val assetById = assets.associateBy { it.id }
        val memoryAssets = buildList {
            listOf(
                "demo_memory_xinjiang" to memXinjiangIds,
                "demo_memory_seasons" to memSeasonsIds,
                "demo_memory_qinggan" to memQingGanIds,
            ).forEach { (memId, ids) ->
                ids.forEachIndexed { idx, aId ->
                    val master = assetById[aId]?.masterId ?: "master_$aId"
                    add(
                        PhotoMemoryAssetEntity(
                            memoryId = memId,
                            assetId = aId,
                            masterId = master,
                            position = idx,
                            isRepresentative = idx == 0,
                            isCurated = true,
                            isKeyAsset = idx == 0,
                        )
                    )
                }
            }
        }
        db.photoCollectionDao().upsertMemoryAssets(memoryAssets)
    }

    private suspend fun seedDrive(
        container: AppContainer,
        extracted: DemoMediaExtractor.ExtractedDemoFiles,
        isZh: Boolean,
        now: Long,
    ) {
        val dao = container.driveDatabase.driveItemDao()
        val items = listOf(
            DriveItemEntity(
                drivewsid = DriveItemEntity.ROOT_DRIVEWSID,
                docwsid = "root",
                parentDrivewsid = "",
                name = "iCloud Drive",
                type = DriveItemEntity.TYPE_FOLDER,
                zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                size = 0L,
                dateModified = "2026-12-23T08:00:00Z",
                dateChanged = "2026-12-23T08:00:00Z",
                dateCreated = "2023-07-06T07:30:00Z",
                etag = "demo-root",
                extension = null,
                directChildrenCount = 3,
                itemId = "CKH_demo_root",
                iconUrl = null,
                childrenFetched = true,
                lastSyncedAt = now,
            ),
            DriveItemEntity(
                drivewsid = DemoIds.DRIVE_FOLDER_TRAVEL,
                docwsid = "demo_folder_travel",
                parentDrivewsid = DriveItemEntity.ROOT_DRIVEWSID,
                name = if (isZh) "旅行路书与摄影" else "Travel & Photography",
                type = DriveItemEntity.TYPE_FOLDER,
                zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                size = 0L,
                dateModified = "2026-12-23T07:54:00Z",
                dateChanged = "2026-12-23T07:54:00Z",
                dateCreated = "2024-07-14T08:00:00Z",
                etag = "demo-f1",
                extension = null,
                directChildrenCount = 3,
                itemId = "CKH_demo_f1",
                iconUrl = null,
                childrenFetched = true,
                lastSyncedAt = now,
            ),
            DriveItemEntity(
                drivewsid = DemoIds.DRIVE_FOLDER_MEDIA,
                docwsid = "demo_folder_media",
                parentDrivewsid = DriveItemEntity.ROOT_DRIVEWSID,
                name = if (isZh) "精选素材原片" else "Featured Media Samples",
                type = DriveItemEntity.TYPE_FOLDER,
                zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                size = 0L,
                dateModified = "2026-12-23T07:30:00Z",
                dateChanged = "2026-12-23T07:30:00Z",
                dateCreated = "2024-07-15T06:00:00Z",
                etag = "demo-f2",
                extension = null,
                directChildrenCount = 2,
                itemId = "CKH_demo_f2",
                iconUrl = null,
                childrenFetched = true,
                lastSyncedAt = now,
            ),
            DriveItemEntity(
                drivewsid = DemoIds.DRIVE_FILE_ABOUT_TXT,
                docwsid = "demo_about_txt",
                parentDrivewsid = DriveItemEntity.ROOT_DRIVEWSID,
                name = if (isZh) "关于 AClouDroid 演示模式" else "About AClouDroid Demo Mode",
                type = DriveItemEntity.TYPE_FILE,
                zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                size = extracted.driveFileSizes[DemoIds.DRIVE_FILE_ABOUT_TXT] ?: 512L,
                dateModified = "2026-12-30T06:00:00Z",
                dateChanged = "2026-12-30T06:00:00Z",
                dateCreated = "2026-12-30T06:00:00Z",
                etag = "demo-about",
                extension = "txt",
                directChildrenCount = 0,
                itemId = "CKH_demo_about",
                iconUrl = null,
                childrenFetched = true,
                lastSyncedAt = now,
            ),
            DriveItemEntity(
                drivewsid = DemoIds.DRIVE_FILE_XINJIANG_MD,
                docwsid = "demo_xinjiang_guide",
                parentDrivewsid = DemoIds.DRIVE_FOLDER_TRAVEL,
                name = if (isZh) "新疆独库与阿勒泰路书" else "Xinjiang Duku & Altay Roadtrip Guide",
                type = DriveItemEntity.TYPE_FILE,
                zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                size = extracted.driveFileSizes[DemoIds.DRIVE_FILE_XINJIANG_MD] ?: 1024L,
                dateModified = "2024-07-16T09:15:00Z",
                dateChanged = "2024-07-16T09:15:00Z",
                dateCreated = "2024-07-14T10:00:00Z",
                etag = "demo-xj",
                extension = "md",
                directChildrenCount = 0,
                itemId = "CKH_demo_xj",
                iconUrl = null,
                childrenFetched = true,
                lastSyncedAt = now,
            ),
            DriveItemEntity(
                drivewsid = DemoIds.DRIVE_FILE_QINGGAN_MD,
                docwsid = "demo_qinggan_guide",
                parentDrivewsid = DemoIds.DRIVE_FOLDER_TRAVEL,
                name = if (isZh) "青甘大环线摄影攻略" else "Qinghai-Gansu Photography Itinerary",
                type = DriveItemEntity.TYPE_FILE,
                zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                size = extracted.driveFileSizes[DemoIds.DRIVE_FILE_QINGGAN_MD] ?: 768L,
                dateModified = "2023-07-10T11:20:00Z",
                dateChanged = "2023-07-10T11:20:00Z",
                dateCreated = "2023-07-06T08:00:00Z",
                etag = "demo-qg",
                extension = "md",
                directChildrenCount = 0,
                itemId = "CKH_demo_qg",
                iconUrl = null,
                childrenFetched = true,
                lastSyncedAt = now,
            ),
            DriveItemEntity(
                drivewsid = DemoIds.DRIVE_FILE_GEAR_JSON,
                docwsid = "demo_gear_json",
                parentDrivewsid = DemoIds.DRIVE_FOLDER_TRAVEL,
                name = if (isZh) "摄影器材与参数记录" else "Camera Gear & EXIF Notes",
                type = DriveItemEntity.TYPE_FILE,
                zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                size = extracted.driveFileSizes[DemoIds.DRIVE_FILE_GEAR_JSON] ?: 640L,
                dateModified = "2026-12-23T08:10:00Z",
                dateChanged = "2026-12-23T08:10:00Z",
                dateCreated = "2024-09-15T12:00:00Z",
                etag = "demo-gear",
                extension = "json",
                directChildrenCount = 0,
                itemId = "CKH_demo_gear",
                iconUrl = null,
                childrenFetched = true,
                lastSyncedAt = now,
            ),
            DriveItemEntity(
                drivewsid = DemoIds.DRIVE_FILE_EMERALD_JPG,
                docwsid = "demo_emerald_aerial",
                parentDrivewsid = DemoIds.DRIVE_FOLDER_MEDIA,
                name = if (isZh) "大柴旦翡翠湖航拍" else "Dachaidan Emerald Lake Aerial",
                type = DriveItemEntity.TYPE_FILE,
                zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                size = extracted.driveFileSizes[DemoIds.DRIVE_FILE_EMERALD_JPG] ?: 762_050L,
                dateModified = "2023-07-09T06:15:00Z",
                dateChanged = "2023-07-09T06:15:00Z",
                dateCreated = "2023-07-09T06:15:00Z",
                etag = "demo-emerald",
                extension = "jpg",
                directChildrenCount = 0,
                itemId = "CKH_demo_emerald",
                iconUrl = null,
                childrenFetched = true,
                lastSyncedAt = now,
            ),
            DriveItemEntity(
                drivewsid = DemoIds.DRIVE_FILE_HEMU_MP4,
                docwsid = "demo_hemu_clip",
                parentDrivewsid = DemoIds.DRIVE_FOLDER_MEDIA,
                name = if (isZh) "禾木村木屋实拍片段" else "Hemu Village Cabins Clip",
                type = DriveItemEntity.TYPE_FILE,
                zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                size = extracted.driveFileSizes[DemoIds.DRIVE_FILE_HEMU_MP4] ?: 605_469L,
                dateModified = "2024-07-14T07:50:41Z",
                dateChanged = "2024-07-14T07:50:41Z",
                dateCreated = "2024-07-14T07:50:41Z",
                etag = "demo-hemu-mp4",
                extension = "mp4",
                directChildrenCount = 0,
                itemId = "CKH_demo_hemu_mp4",
                iconUrl = null,
                childrenFetched = true,
                lastSyncedAt = now,
            ),
        )
        dao.upsertAll(items)
    }

    private suspend fun seedNotes(
        container: AppContainer,
        extracted: DemoMediaExtractor.ExtractedDemoFiles,
        isZh: Boolean,
    ) {
        val dao = container.notesDatabase.notesDao()
        val mediaCache = container.notesMediaCache
        val travelFolderId = "demo_note_folder_travel"
        val photoFolderId = "demo_note_folder_photo"

        val xinjiangTime = localEpochMs(2024, 7, 16, 21, 30)
        val qingGanTime = localEpochMs(2023, 7, 10, 20, 15)
        val winterSeasonsTime = localEpochMs(2025, 1, 24, 19, 40)

        dao.insertFolder(
            NoteFolderEntity(
                recordName = NoteFolderEntity.DEFAULT_FOLDER_ID,
                title = if (isZh) "备忘录" else "Notes",
                folderRole = "default",
                sortOrder = 0L,
                modTime = winterSeasonsTime,
                hasFolderRecord = true,
            )
        )
        dao.insertFolder(
            NoteFolderEntity(
                recordName = travelFolderId,
                title = if (isZh) "旅行手记" else "Travel Journal",
                sortOrder = 1L,
                modTime = xinjiangTime,
                hasFolderRecord = true,
            )
        )
        dao.insertFolder(
            NoteFolderEntity(
                recordName = photoFolderId,
                title = if (isZh) "摄影选片" else "Photo Culling",
                sortOrder = 2L,
                modTime = winterSeasonsTime,
                hasFolderRecord = true,
            )
        )

        val mediaList = mutableListOf<NoteMediaEntity>()
        val attachmentList = mutableListOf<NoteAttachmentEntity>()

        fun registerImageAttachment(
            noteId: String,
            attId: String,
            assetFileName: String,
            width: Double,
            height: Double,
            isFirstThumbForNote: Boolean = false,
        ): NoteParagraphModel {
            val src = extracted.fileFor(assetFileName)
            val mediaId = "media_$attId"
            val target = mediaCache.fileForKey("media:$mediaId", "jpg")
            if (src.exists()) {
                src.copyTo(target, overwrite = true)
                if (isFirstThumbForNote) {
                    val thumbTarget = mediaCache.fileForKey("thumb:$noteId", "jpg")
                    src.copyTo(thumbTarget, overwrite = true)
                }
            }
            val size = target.length().coerceAtLeast(1L)
            mediaList += NoteMediaEntity(
                recordName = mediaId,
                filename = assetFileName,
                assetUrl = "",
                assetSize = size,
            )
            attachmentList += NoteAttachmentEntity(
                recordName = attId,
                noteId = noteId,
                mediaId = mediaId,
                uti = "public.jpeg",
                title = assetFileName,
                width = width,
                height = height,
                fileSize = size,
            )
            return NoteParagraphModel(
                styleType = NoteParagraphStyles.BODY,
                spans = listOf(
                    NoteSpanModel(
                        text = "\uFFFC",
                        attachmentId = attId,
                        attachmentUti = "public.jpeg",
                    )
                ),
            )
        }

        fun buildNote(
            recordName: String,
            folderId: String,
            isPinned: Boolean,
            creationTime: Long,
            modTime: Long,
            hasThumb: Boolean,
            paragraphs: List<NoteParagraphModel>,
        ): NoteEntity {
            val doc = NoteDocumentModel(paragraphs = paragraphs)
            val plain = NotesRichDocumentSerializer.buildPlainText(doc)
            val (title, snippet) = NotesRichDocumentSerializer.deriveTitleAndSnippet(doc)
            return NoteEntity(
                recordName = recordName,
                title = title,
                snippet = snippet,
                plainText = plain,
                documentJson = NotesRichDocumentSerializer.toJsonString(doc),
                folderId = folderId,
                isPinned = isPinned,
                creationTime = creationTime,
                modTime = modTime,
                firstAttachmentThumbUrl = if (hasThumb) "file://demo/$recordName" else "",
                firstAttachmentUti = if (hasThumb) "public.jpeg" else "",
                hasNoteBody = true,
            )
        }

        val note1Id = "demo_note_xinjiang"
        val attDuku = registerImageAttachment(note1Id, "demo_att_duku", "photo_04_duku_pano.jpg", 833.0, 2000.0, isFirstThumbForNote = true)
        val attIliSheep = registerImageAttachment(note1Id, "demo_att_ili_sheep", "photo_02_ili_sheep.jpg", 1600.0, 900.0)
        val note1 = buildNote(
            recordName = note1Id,
            folderId = travelFolderId,
            isPinned = true,
            creationTime = localEpochMs(2024, 7, 14, 19, 10),
            modTime = xinjiangTime,
            hasThumb = true,
            paragraphs = if (isZh) listOf(
                p(NoteParagraphStyles.TITLE, "独库公路与禾木村自驾手记"),
                p(NoteParagraphStyles.BODY, "2024 年 7 月沿北疆一路向西，从阿勒泰禾木村的晨雾木屋翻越 G217 独库公路进入伊犁草原。"),
                attDuku,
                p(NoteParagraphStyles.HEADING, "难忘瞬间"),
                p(NoteParagraphStyles.BULLET_LIST, "禾木村河谷全景：清晨薄雾退去后，原木屋顶与青翠山坡形成绝佳层次。"),
                p(NoteParagraphStyles.BULLET_LIST, "独库公路竖幅全景：哈苏 L2D-20c 高空俯拍碧蓝高山湖与蜿蜒公路。"),
                p(NoteParagraphStyles.BULLET_LIST, "伊犁云海垭口：下午五点云层翻过山脊，羊群正在云海之上悠闲吃草。"),
                attIliSheep,
                p(NoteParagraphStyles.HEADING, "行前装备核对"),
                todo("demo-todo-1", true, "无人机 3 块电池 + 偏振镜与 ND 滤镜"),
                todo("demo-todo-2", true, "提前缓存离线地图与地理索引"),
                todo("demo-todo-3", false, "挑选 7 条北疆原片与视频整理进「西北与疆北纪行」相簿"),
            ) else listOf(
                p(NoteParagraphStyles.TITLE, "Duku Highway & Hemu Roadtrip Notes"),
                p(NoteParagraphStyles.BODY, "Driving across Northern Xinjiang in July 2024—from wooden cabins in Hemu Valley over G217 Duku Highway into Ili."),
                attDuku,
                p(NoteParagraphStyles.HEADING, "Highlights"),
                p(NoteParagraphStyles.BULLET_LIST, "Hemu Village Panorama: Wooden roofs nestled along the emerald river valley."),
                p(NoteParagraphStyles.BULLET_LIST, "Duku Highway Vertical Pano: Turquoise alpine lake framed by winding switchbacks."),
                p(NoteParagraphStyles.BULLET_LIST, "Ili Misty Ridge: A flock of sheep grazing right above a rolling sea of clouds."),
                attIliSheep,
                p(NoteParagraphStyles.HEADING, "Field Gear Checklist"),
                todo("demo-todo-1", true, "3 drone batteries + CPL & ND filters"),
                todo("demo-todo-2", true, "Preload offline maps & geo index"),
                todo("demo-todo-3", false, "Curate top 7 Xinjiang shots into the Northwest album"),
            ),
        )

        val note2Id = "demo_note_qinggan"
        val attEmerald = registerImageAttachment(note2Id, "demo_att_emerald", "photo_10_emerald_aerial.jpg", 1600.0, 1152.0, isFirstThumbForNote = true)
        val attDanxia = registerImageAttachment(note2Id, "demo_att_danxia", "photo_05_zhangye.jpg", 1600.0, 1200.0)
        val note2 = buildNote(
            recordName = note2Id,
            folderId = travelFolderId,
            isPinned = false,
            creationTime = localEpochMs(2023, 7, 6, 18, 40),
            modTime = qingGanTime,
            hasThumb = true,
            paragraphs = if (isZh) listOf(
                p(NoteParagraphStyles.TITLE, "大柴旦翡翠湖 & 张掖七彩丹霞拍摄笔记"),
                p(NoteParagraphStyles.HEADING, "青海 · 大柴旦翡翠湖"),
                p(NoteParagraphStyles.BODY, "正午光线直射盐池时通透度最高：高空垂直俯拍呈现出翡翠绿、湖蓝与明黄交织的抽象纹理；低角度则可带入红顶小屋与远方祁连雪山。"),
                attEmerald,
                p(NoteParagraphStyles.HEADING, "甘肃 · 张掖七彩丹霞"),
                p(NoteParagraphStyles.BODY, "下午三点半以后侧逆光最容易拍出赭红与浅灰相间的地层褶皱，色彩饱满且不过曝。"),
                attDanxia,
            ) else listOf(
                p(NoteParagraphStyles.TITLE, "Emerald Lake & Zhangye Danxia Photo Guide"),
                p(NoteParagraphStyles.HEADING, "Qinghai · Dachaidan Emerald Lake"),
                p(NoteParagraphStyles.BODY, "High midday sun makes the mineral pools glow: top-down drone shots reveal jade, cobalt, and lime mosaics, while oblique angles frame the red-roofed cabin against distant peaks."),
                attEmerald,
                p(NoteParagraphStyles.HEADING, "Gansu · Zhangye Danxia"),
                p(NoteParagraphStyles.BODY, "Late-afternoon side light after 15:30 emphasizes crimson and ochre sandstone ridges with natural depth."),
                attDanxia,
            ),
        )

        val note3Id = "demo_note_culling"
        val attHarbin = registerImageAttachment(note3Id, "demo_att_harbin", "photo_16_harbin_villas.jpg", 1600.0, 900.0, isFirstThumbForNote = true)
        val attHuangling = registerImageAttachment(note3Id, "demo_att_huangling", "photo_13_huangling.jpg", 1200.0, 1600.0)
        val note3 = buildNote(
            recordName = note3Id,
            folderId = photoFolderId,
            isPinned = false,
            creationTime = localEpochMs(2024, 10, 5, 20, 0),
            modTime = winterSeasonsTime,
            hasThumb = true,
            paragraphs = if (isZh) listOf(
                p(NoteParagraphStyles.TITLE, "四季山海与冬雪选片清单"),
                p(NoteParagraphStyles.BODY, "整理不同季节拍下的冬雪木屋、海滨落日、古村晒秋与城市地标，方便对比四套界面风格下的看图效果："),
                attHarbin,
                todo("demo-todo-4", true, "威海海滨海鸥（实况照片 3 秒动态，长按播放海浪与海鸥）"),
                todo("demo-todo-5", true, "哈尔滨雪覆欧式木屋 & 青岛上空海湾航拍视频"),
                todo("demo-todo-6", true, "江西婺源篁岭晒秋（红辣椒簸箕与徽派白墙）"),
                attHuangling,
                todo("demo-todo-7", false, "广州塔晴空仰拍 & 德州秋日风电原野调色归档"),
            ) else listOf(
                p(NoteParagraphStyles.TITLE, "Four Seasons & Winter Snow Culling List"),
                p(NoteParagraphStyles.BODY, "Curated seasonal snow cottages, coastal sunsets, heritage villages, and skylines to preview across all four UI themes:"),
                attHarbin,
                todo("demo-todo-4", true, "Weihai Seagulls Live Photo (3s motion clip by the seawall)"),
                todo("demo-todo-5", true, "Harbin Snow-Covered Cottages & Qingdao Flight Coastline Clip"),
                todo("demo-todo-6", true, "Wuyuan Huangling Autumn Harvest (red chili trays & Hui rooftops)"),
                attHuangling,
                todo("demo-todo-7", false, "Finalize grading for Canton Tower & Dezhou Wind Turbines"),
            ),
        )

        dao.insertMedia(mediaList)
        dao.insertAttachments(attachmentList)
        dao.insertNote(note1)
        dao.insertNote(note2)
        dao.insertNote(note3)
    }

    private suspend fun seedReminders(container: AppContainer, isZh: Boolean, now: Long) {
        val dao = container.remindersDatabase.remindersDao()
        val listTravelId = "demo_rem_list_travel"
        val listPostId = "demo_rem_list_post"

        dao.upsertLists(
            listOf(
                ReminderListEntity(
                    recordName = listTravelId,
                    uuid = "demo-uuid-list-travel",
                    name = if (isZh) "旅行与拍摄" else "Travel & Photo",
                    colorHex = "#FF9500",
                    symbolicColor = "orange",
                    creationTime = now - 7 * 86_400_000L,
                    modTime = now,
                ),
                ReminderListEntity(
                    recordName = listPostId,
                    uuid = "demo-uuid-list-post",
                    name = if (isZh) "后期与整理" else "Post-Processing",
                    colorHex = "#007AFF",
                    symbolicColor = "blue",
                    creationTime = now - 5 * 86_400_000L,
                    modTime = now,
                ),
            )
        )

        val todayDue = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 18)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val tomorrowDue = todayDue + 86_400_000L
        val nextWeekDue = todayDue + 5 * 86_400_000L

        val reminders = listOf(
            ReminderEntity(
                recordName = "demo_rem_1",
                uuid = "demo-rem-uuid-1",
                listRecordName = listPostId,
                title = if (isZh) "导出威海海鸥实况照片并设为动态封面" else "Export Weihai seagulls Live Photo & cover",
                notes = if (isZh) "在照片页打开 2026 年 12 月威海海鸥，测试动态播放与实况导出" else "Open Dec 2026 Weihai seagulls to preview Live Photo playback",
                dueDate = todayDue,
                flagged = true,
                priority = ReminderEntity.PRIORITY_HIGH,
                creationDate = now - 7_200_000L,
                lastModifiedDate = now,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_OFF,
            ),
            ReminderEntity(
                recordName = "demo_rem_2",
                uuid = "demo-rem-uuid-2",
                listRecordName = listPostId,
                title = if (isZh) "整理 2024 独库公路全景与伊犁云海原片" else "Organize 2024 Duku Highway pano & Ili drone shots",
                notes = if (isZh) "共 6 条新疆素材（含禾木村 5 秒实拍视频）" else "6 Northern Xinjiang items including the 5s Hemu cabins clip",
                dueDate = todayDue,
                flagged = false,
                priority = ReminderEntity.PRIORITY_MEDIUM,
                creationDate = now - 14_400_000L,
                lastModifiedDate = now,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_OFF,
            ),
            ReminderEntity(
                recordName = "demo_rem_3",
                uuid = "demo-rem-uuid-3",
                listRecordName = listPostId,
                title = if (isZh) "核对青岛落日与暮色天际线调色预设" else "Review Qingdao sunset & twilight color presets",
                dueDate = tomorrowDue,
                allDay = true,
                flagged = true,
                priority = ReminderEntity.PRIORITY_NONE,
                creationDate = now - 86_400_000L,
                lastModifiedDate = now,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_OFF,
            ),
            ReminderEntity(
                recordName = "demo_rem_4",
                uuid = "demo-rem-uuid-4",
                listRecordName = listTravelId,
                title = if (isZh) "给无人机与相机电池充满电，备好 ND 滤镜" else "Charge drone & camera batteries, pack ND filters",
                notes = if (isZh) "下次海滨与秋景航拍使用" else "Ready for the next coastal and autumn aerial shoot",
                dueDate = nextWeekDue,
                allDay = true,
                flagged = false,
                priority = ReminderEntity.PRIORITY_LOW,
                creationDate = now - 2 * 86_400_000L,
                lastModifiedDate = now,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_OFF,
            ),
            ReminderEntity(
                recordName = "demo_rem_5",
                uuid = "demo-rem-uuid-5",
                listRecordName = listTravelId,
                title = if (isZh) "备份婺源篁岭晒秋与大柴旦翡翠湖原图" else "Back up Wuyuan Huangling & Emerald Lake originals",
                completed = true,
                completionDate = now - 43_200_000L,
                creationDate = now - 4 * 86_400_000L,
                lastModifiedDate = now - 43_200_000L,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_OFF,
            ),
        )
        reminders.forEach { dao.upsertReminder(it) }

        dao.upsertHashtags(
            listOf(
                ReminderHashtagEntity(
                    recordName = "demo_tag_1",
                    uuid = "demo-tag-uuid-1",
                    reminderRecordName = "demo_rem_1",
                    name = if (isZh) "摄影" else "photo",
                    creationDate = now,
                ),
                ReminderHashtagEntity(
                    recordName = "demo_tag_2",
                    uuid = "demo-tag-uuid-2",
                    reminderRecordName = "demo_rem_2",
                    name = if (isZh) "新疆" else "xinjiang",
                    creationDate = now,
                ),
                ReminderHashtagEntity(
                    recordName = "demo_tag_3",
                    uuid = "demo-tag-uuid-3",
                    reminderRecordName = "demo_rem_4",
                    name = if (isZh) "出行" else "travel",
                    creationDate = now,
                ),
            )
        )
    }

    fun buildDemoStorageSnapshot(isZh: Boolean): StorageUsageSnapshot {
        val gb = 1_073_741_824L
        val total = 200L * gb
        val photos = (68.4 * gb).toLong()
        val docs = (31.2 * gb).toLong()
        val backup = (24.5 * gb).toLong()
        val messages = (8.7 * gb).toLong()
        val mail = (4.1 * gb).toLong()
        val familyMember1 = (22.6 * gb).toLong()
        val familyMember2 = (14.8 * gb).toLong()
        val familyTotal = familyMember1 + familyMember2
        val personalUsed = photos + docs + backup + messages + mail
        val totalUsed = personalUsed + familyTotal

        return StorageUsageSnapshot(
            totalBytes = total,
            usedBytes = totalUsed,
            commerceBytes = total,
            compBytes = 0L,
            mediaCategories = listOf(
                StorageMediaCategory("photos", if (isZh) "照片" else "Photos", "#FFCC00", photos),
                StorageMediaCategory("docs", if (isZh) "iCloud 云盘" else "iCloud Drive", "#007AFF", docs),
                StorageMediaCategory("backup", if (isZh) "云备份" else "Backups", "#5856D6", backup),
                StorageMediaCategory("messages", if (isZh) "信息" else "Messages", "#34C759", messages),
                StorageMediaCategory("mail", if (isZh) "邮件" else "Mail", "#5AC8FA", mail),
            ),
            quotaStatus = StorageQuotaStatus(
                overQuota = false,
                almostFull = false,
                haveMaxQuotaTier = false,
                paidQuota = true,
            ),
            familyStorage = FamilyStorageSummary(
                displayLabel = if (isZh) "家人共享" else "Family",
                displayColorHex = "#AF52DE",
                usageInBytes = familyTotal,
                members = listOf(
                    FamilyMemberUsage(
                        dsid = "demo_fam_1",
                        appleId = "alex@demo.local",
                        fullName = if (isZh) "林溪" else "Alex Chen",
                        firstName = if (isZh) "溪" else "Alex",
                        lastName = if (isZh) "林" else "Chen",
                        usageInBytes = familyMember1,
                    ),
                    FamilyMemberUsage(
                        dsid = "demo_fam_2",
                        appleId = "maya@demo.local",
                        fullName = if (isZh) "苏晴" else "Maya Lin",
                        firstName = if (isZh) "晴" else "Maya",
                        lastName = if (isZh) "苏" else "Lin",
                        usageInBytes = familyMember2,
                    ),
                ),
            ),
        )
    }

    internal fun buildExifJson(
        cameraMake: String,
        cameraModel: String,
        fNumber: Double,
        exposureTime: Double,
        iso: Int,
        focalLength: Double,
        dateTimeOriginal: String,
        pixelWidth: Int,
        pixelHeight: Int,
        lat: Double,
        lon: Double,
    ): String {
        return JSONObject().apply {
            put("hasMetadata", true)
            put("cameraMake", cameraMake)
            put("cameraModel", cameraModel)
            put("fNumber", fNumber)
            put("exposureTime", exposureTime)
            put("iso", iso)
            put("focalLength", focalLength)
            put("dateTimeOriginal", dateTimeOriginal)
            put("pixelWidth", pixelWidth)
            put("pixelHeight", pixelHeight)
            put("colorModel", "RGB")
            put("profileName", "Display P3")
            put(
                "gps",
                JSONObject().apply {
                    put("latitude", lat)
                    put("longitude", lon)
                }
            )
        }.toString()
    }

    internal fun yearMonthFromEpoch(epochMs: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        val cal = Calendar.getInstance(tz).apply { timeInMillis = epochMs }
        return cal.get(Calendar.YEAR) * 100 + (cal.get(Calendar.MONTH) + 1)
    }

    private fun localEpochMs(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun p(styleType: Int, text: String): NoteParagraphModel =
        NoteParagraphModel(styleType = styleType, spans = listOf(NoteSpanModel(text = text)))

    private fun todo(uuid: String, done: Boolean, text: String): NoteParagraphModel =
        NoteParagraphModel(
            styleType = NoteParagraphStyles.CHECKLIST,
            todoUuid = uuid,
            todoDone = done,
            spans = listOf(NoteSpanModel(text = text)),
        )

    private fun isChineseLocale(context: Context): Boolean {
        val lang = context.resources.configuration.locales[0]?.language ?: Locale.getDefault().language
        return lang.startsWith("zh", ignoreCase = true)
    }
}
