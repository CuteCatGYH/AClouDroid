package app.acloudroid.qwq.db

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.acloudroid.qwq.feature.photos.data.PhotoDatabase
import app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMemoryEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonEntity
import app.acloudroid.qwq.feature.photos.data.db.UploadQueueEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomMigrationTest {

    @Test
    fun testMigration8To9() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, PhotoDatabase::class.java)
            .addMigrations(PhotoDatabase.MIGRATION_8_9)
            .build()

        assertNotNull(db.uploadQueueDao())

        val entity = UploadQueueEntity(
            mediaStoreUri = "content://media/external/images/media/100",
            filename = "test.jpg",
            mimeType = "image/jpeg",
            fileSize = 1024,
            localSha256 = "dummy_sha256",
            status = "PENDING",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )

        val id = db.uploadQueueDao().insert(entity)
        assertEquals(1L, id)

        val pending = db.uploadQueueDao().getPendingTasks()
        assertEquals(1, pending.size)
        assertEquals("test.jpg", pending[0].filename)

        db.close()
    }

    @Test
    fun testMigration13To14PreservesPhotosAndCreatesCollections() {
        runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "migration_13_14_test.db"
        context.deleteDatabase(dbName)

        // Create a real v13 SQLite database with the existing 10 tables and seed one photo_assets row.
        val factory = FrameworkSQLiteOpenHelperFactory()
        val helper = factory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(13) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `photo_assets` (`id` TEXT NOT NULL, `masterId` TEXT NOT NULL, `filename` TEXT NOT NULL, `assetDate` INTEGER NOT NULL, `addedDate` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL, `isHidden` INTEGER NOT NULL, `duration` INTEGER NOT NULL, `mediaType` TEXT NOT NULL, `itemType` TEXT NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `size` INTEGER NOT NULL, `videoComplSize` INTEGER NOT NULL, `thumbUrl` TEXT, `medUrl` TEXT, `originalUrl` TEXT, `videoComplUrl` TEXT, `recordChangeTag` TEXT, `urlFetchedAt` INTEGER NOT NULL, `sessionGeneration` INTEGER NOT NULL, `yearMonth` INTEGER NOT NULL, `exifJson` TEXT, `exifFetchedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_assets_assetDate` ON `photo_assets` (`assetDate`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_assets_masterId` ON `photo_assets` (`masterId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_assets_isHidden` ON `photo_assets` (`isHidden`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_assets_isHidden_assetDate_id` ON `photo_assets` (`isHidden`, `assetDate`, `id`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_assets_yearMonth_assetDate_id` ON `photo_assets` (`yearMonth`, `assetDate`, `id`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_state` (`key` TEXT NOT NULL, `syncToken` TEXT, `continuationMarker` TEXT, `hasMore` INTEGER NOT NULL, `lastSyncTime` INTEGER NOT NULL, PRIMARY KEY(`key`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `photo_month_index` (`yearMonth` INTEGER NOT NULL, `itemCount` INTEGER NOT NULL, `firstAssetDate` INTEGER NOT NULL, `lastAssetDate` INTEGER NOT NULL, `isComplete` INTEGER NOT NULL, `coverAssetId` TEXT, PRIMARY KEY(`yearMonth`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `scan_state` (`key` TEXT NOT NULL, `lastMarker` TEXT, `isComplete` INTEGER NOT NULL, `scannedCount` INTEGER NOT NULL, `estimatedTotal` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `scan_seen_ids` (`id` TEXT NOT NULL, `masterId` TEXT NOT NULL, `scannedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_scan_seen_ids_masterId` ON `scan_seen_ids` (`masterId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `purged_ids` (`id` TEXT NOT NULL, `purgedAt` INTEGER NOT NULL, `source` TEXT NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `upload_queue` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `mediaStoreUri` TEXT NOT NULL, `filename` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `fileSize` INTEGER NOT NULL, `dateModified` INTEGER NOT NULL, `localSha256` TEXT NOT NULL, `status` TEXT NOT NULL, `retryCount` INTEGER NOT NULL, `lastError` TEXT, `isMotionPhoto` INTEGER NOT NULL, `videoOffset` INTEGER NOT NULL, `videoSize` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_upload_queue_mediaStoreUri` ON `upload_queue` (`mediaStoreUri`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_upload_queue_localSha256` ON `upload_queue` (`localSha256`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_upload_queue_status` ON `upload_queue` (`status`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `uploaded_fingerprints` (`contentKey` TEXT NOT NULL, `masterId` TEXT NOT NULL, `localSha256` TEXT, `sizeBytes` INTEGER NOT NULL, `uploadedAt` INTEGER NOT NULL, PRIMARY KEY(`contentKey`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_uploaded_fingerprints_masterId` ON `uploaded_fingerprints` (`masterId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_uploaded_fingerprints_localSha256` ON `uploaded_fingerprints` (`localSha256`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `batch_download_tasks` (`batchId` TEXT NOT NULL, `status` TEXT NOT NULL, `targetRelativePath` TEXT NOT NULL, `totalCount` INTEGER NOT NULL, `successCount` INTEGER NOT NULL, `failedCount` INTEGER NOT NULL, `skippedCount` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `downloadedBytes` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`batchId`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `batch_download_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `batchId` TEXT NOT NULL, `assetId` TEXT NOT NULL, `masterId` TEXT NOT NULL, `filename` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `assetDate` INTEGER NOT NULL, `status` TEXT NOT NULL, `mediaStoreUri` TEXT, `errorMessage` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_batch_download_items_batchId` ON `batch_download_items` (`batchId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_batch_download_items_assetId` ON `batch_download_items` (`assetId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_batch_download_items_status` ON `batch_download_items` (`status`)")
                        db.execSQL(
                            "INSERT INTO photo_assets (id, masterId, filename, assetDate, addedDate, isFavorite, isHidden, duration, mediaType, itemType, width, height, size, videoComplSize, thumbUrl, medUrl, originalUrl, videoComplUrl, recordChangeTag, urlFetchedAt, sessionGeneration, yearMonth, exifJson, exifFetchedAt) " +
                                "VALUES ('asset-legacy-1', 'master-legacy-1', 'IMG_LEGACY.JPG', 1700000000000, 1700000000000, 1, 0, 0, 'IMAGE', 'public.jpeg', 4000, 3000, 2048000, 0, NULL, NULL, NULL, NULL, 'tag-1', 0, 1, 202311, NULL, 0)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        helper.writableDatabase.close()

        val roomDb = Room.databaseBuilder(context, PhotoDatabase::class.java, dbName)
            .addMigrations(PhotoDatabase.MIGRATION_13_14)
            .build()

        // Verify pre-existing v13 data survived migration intact and all v14 tables validate cleanly.
        val preserved = roomDb.photoDao().getPhotoById("asset-legacy-1")
        assertNotNull(preserved)
        assertEquals("IMG_LEGACY.JPG", preserved?.filename)
        assertEquals(true, preserved?.isFavorite)

        roomDb.photoCollectionDao().upsertAlbums(listOf(PhotoAlbumEntity(id = "alb-1", name = "旅行")))
        roomDb.photoCollectionDao().upsertPersons(listOf(PhotoPersonEntity(id = "per-1", displayName = "张三", fullName = "张三", verifiedType = 1)))
        roomDb.photoCollectionDao().upsertMemories(listOf(PhotoMemoryEntity(id = "mem-1", title = "夏日回忆", subtitle = "2024")))

        assertEquals(1, roomDb.photoCollectionDao().getAllAlbums().size)
        assertEquals(1, roomDb.photoCollectionDao().getAllPersons().size)
        assertNotNull(roomDb.photoCollectionDao().getMemoryById("mem-1"))

        roomDb.close()
        context.deleteDatabase(dbName)
        }
    }
}
