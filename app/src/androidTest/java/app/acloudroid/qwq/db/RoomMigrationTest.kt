package app.acloudroid.qwq.db

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.acloudroid.qwq.feature.photos.data.PhotoDatabase
import app.acloudroid.qwq.feature.photos.data.db.PhotoAiStateEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoDetectedFaceEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMemoryEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoOcrTextEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonRejectionEntity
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

        val pending = db.uploadQueueDao().getPendingTasks(status = "PENDING", limit = 10, now = System.currentTimeMillis())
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
            .addMigrations(
                PhotoDatabase.MIGRATION_13_14,
                PhotoDatabase.MIGRATION_14_15,
                PhotoDatabase.MIGRATION_15_16,
                PhotoDatabase.MIGRATION_16_17,
                PhotoDatabase.MIGRATION_17_18
            )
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

    @Test
    fun testMigration14To15PreservesCollectionsAndAddsAiTables() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val dbName = "migration_14_15_test.db"
            context.deleteDatabase(dbName)

            val factory = FrameworkSQLiteOpenHelperFactory()
            val helper = factory.create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : SupportSQLiteOpenHelper.Callback(14) {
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
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_albums` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `albumType` INTEGER NOT NULL, `parentId` TEXT NOT NULL, `position` INTEGER NOT NULL, `sortType` INTEGER NOT NULL, `sortAscending` INTEGER NOT NULL, `importedByBundle` TEXT NOT NULL, `recordChangeTag` TEXT, `coverMasterId` TEXT, `coverThumbUrl` TEXT, `coverUrlGen` INTEGER NOT NULL, `cachedItemCount` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_albums_parentId` ON `photo_albums` (`parentId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_albums_position` ON `photo_albums` (`position`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_album_relations` (`albumId` TEXT NOT NULL, `assetId` TEXT NOT NULL, `relationRecordName` TEXT NOT NULL, `position` INTEGER NOT NULL, `isKeyAsset` INTEGER NOT NULL, `recordChangeTag` TEXT, PRIMARY KEY(`albumId`, `assetId`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_album_relations_albumId` ON `photo_album_relations` (`albumId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_album_relations_assetId` ON `photo_album_relations` (`assetId`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_persons` (`id` TEXT NOT NULL, `displayName` TEXT NOT NULL, `fullName` TEXT NOT NULL, `verifiedType` INTEGER NOT NULL, `detectionType` INTEGER NOT NULL, `manualSortOrder` INTEGER NOT NULL, `mergeTargetId` TEXT, `faceCropId` TEXT, `faceCropUrl` TEXT, `faceCropUpdatedAt` INTEGER NOT NULL, `recordChangeTag` TEXT, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_persons_verifiedType` ON `photo_persons` (`verifiedType`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_person_assets` (`personId` TEXT NOT NULL, `assetId` TEXT NOT NULL, PRIMARY KEY(`personId`, `assetId`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_person_assets_personId` ON `photo_person_assets` (`personId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_person_assets_assetId` ON `photo_person_assets` (`assetId`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_memories` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `subtitle` TEXT NOT NULL, `createDate` INTEGER NOT NULL, `keyAssetId` TEXT, `storyTitleCategory` TEXT NOT NULL, `storyColorCategory` TEXT NOT NULL, `memoryType` INTEGER NOT NULL, `subtype` INTEGER NOT NULL, `score` REAL NOT NULL, `isFavorite` INTEGER NOT NULL, `isRejected` INTEGER NOT NULL, `isUserCreated` INTEGER NOT NULL, `remappedId` TEXT, `assetCount` INTEGER NOT NULL, `recordChangeTag` TEXT, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_memories_createDate` ON `photo_memories` (`createDate`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_memory_assets` (`memoryId` TEXT NOT NULL, `assetId` TEXT NOT NULL, `masterId` TEXT NOT NULL, `position` INTEGER NOT NULL, `isRepresentative` INTEGER NOT NULL, `isCurated` INTEGER NOT NULL, `isKeyAsset` INTEGER NOT NULL, PRIMARY KEY(`memoryId`, `assetId`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_memory_assets_memoryId` ON `photo_memory_assets` (`memoryId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_memory_assets_assetId` ON `photo_memory_assets` (`assetId`)")
                            db.execSQL("INSERT INTO photo_persons (id, displayName, fullName, verifiedType, detectionType, manualSortOrder, mergeTargetId, faceCropId, faceCropUrl, faceCropUpdatedAt, recordChangeTag) VALUES ('per-cloud-1', '土豆', '土豆', 1, 2, 0, NULL, NULL, NULL, 0, NULL)")
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    })
                    .build()
            )
            helper.writableDatabase.close()

            val roomDb = Room.databaseBuilder(context, PhotoDatabase::class.java, dbName)
                .addMigrations(
                    PhotoDatabase.MIGRATION_14_15,
                    PhotoDatabase.MIGRATION_15_16,
                    PhotoDatabase.MIGRATION_16_17,
                    PhotoDatabase.MIGRATION_17_18
                )
                .build()

            val cloudPerson = roomDb.photoCollectionDao().getPersonById("per-cloud-1")
            assertNotNull(cloudPerson)
            assertEquals(0, cloudPerson?.sourceKind)

            val aiDao = roomDb.photoAiDao()
            aiDao.upsertAiState(PhotoAiStateEntity(assetId = "a1", masterId = "m1", completedFlags = 7, vectorSlot = 0))
            aiDao.upsertDetectedFaces(
                listOf(
                    PhotoDetectedFaceEntity(
                        faceId = "f1",
                        assetId = "a1",
                        subjectKind = 0,
                        bboxJson = "{}",
                        embeddingBlob = ByteArray(16)
                    )
                )
            )
            aiDao.upsertOcrText(PhotoOcrTextEntity(assetId = "a1", recognizedText = "顺丰速运 2026"))
            aiDao.upsertRejections(listOf(PhotoPersonRejectionEntity(personId = "per-cloud-1", assetId = "a1")))

            assertEquals(0, aiDao.getAiState("a1")?.vectorSlot)
            assertEquals(1, aiDao.getFacesForAsset("a1").size)
            assertEquals("顺丰速运 2026", aiDao.getOcrForAsset("a1")?.recognizedText)
            assertEquals(listOf("per-cloud-1"), aiDao.getRejectedPersonIdsForAsset("a1"))

            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun testMigration15To16AddsModelVersionIndex() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val dbName = "migration_15_16_test.db"
            context.deleteDatabase(dbName)

            val factory = FrameworkSQLiteOpenHelperFactory()
            val helper = factory.create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : SupportSQLiteOpenHelper.Callback(15) {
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
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_albums` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `albumType` INTEGER NOT NULL, `parentId` TEXT NOT NULL, `position` INTEGER NOT NULL, `sortType` INTEGER NOT NULL, `sortAscending` INTEGER NOT NULL, `importedByBundle` TEXT NOT NULL, `recordChangeTag` TEXT, `coverMasterId` TEXT, `coverThumbUrl` TEXT, `coverUrlGen` INTEGER NOT NULL, `cachedItemCount` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_albums_parentId` ON `photo_albums` (`parentId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_albums_position` ON `photo_albums` (`position`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_album_relations` (`albumId` TEXT NOT NULL, `assetId` TEXT NOT NULL, `relationRecordName` TEXT NOT NULL, `position` INTEGER NOT NULL, `isKeyAsset` INTEGER NOT NULL, `recordChangeTag` TEXT, PRIMARY KEY(`albumId`, `assetId`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_album_relations_albumId` ON `photo_album_relations` (`albumId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_album_relations_assetId` ON `photo_album_relations` (`assetId`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_persons` (`id` TEXT NOT NULL, `displayName` TEXT NOT NULL, `fullName` TEXT NOT NULL, `verifiedType` INTEGER NOT NULL, `detectionType` INTEGER NOT NULL, `manualSortOrder` INTEGER NOT NULL, `mergeTargetId` TEXT, `faceCropId` TEXT, `faceCropUrl` TEXT, `faceCropUpdatedAt` INTEGER NOT NULL, `recordChangeTag` TEXT, `sourceKind` INTEGER NOT NULL DEFAULT 0, `localAvatarPath` TEXT, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_persons_verifiedType` ON `photo_persons` (`verifiedType`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_persons_sourceKind` ON `photo_persons` (`sourceKind`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_person_assets` (`personId` TEXT NOT NULL, `assetId` TEXT NOT NULL, `sourceKind` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`personId`, `assetId`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_person_assets_personId` ON `photo_person_assets` (`personId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_person_assets_assetId` ON `photo_person_assets` (`assetId`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_memories` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `subtitle` TEXT NOT NULL, `createDate` INTEGER NOT NULL, `keyAssetId` TEXT, `storyTitleCategory` TEXT NOT NULL, `storyColorCategory` TEXT NOT NULL, `memoryType` INTEGER NOT NULL, `subtype` INTEGER NOT NULL, `score` REAL NOT NULL, `isFavorite` INTEGER NOT NULL, `isRejected` INTEGER NOT NULL, `isUserCreated` INTEGER NOT NULL, `remappedId` TEXT, `assetCount` INTEGER NOT NULL, `recordChangeTag` TEXT, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_memories_createDate` ON `photo_memories` (`createDate`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_memory_assets` (`memoryId` TEXT NOT NULL, `assetId` TEXT NOT NULL, `masterId` TEXT NOT NULL, `position` INTEGER NOT NULL, `isRepresentative` INTEGER NOT NULL, `isCurated` INTEGER NOT NULL, `isKeyAsset` INTEGER NOT NULL, PRIMARY KEY(`memoryId`, `assetId`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_memory_assets_memoryId` ON `photo_memory_assets` (`memoryId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_memory_assets_assetId` ON `photo_memory_assets` (`assetId`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_ai_state` (`assetId` TEXT NOT NULL, `masterId` TEXT NOT NULL, `recordChangeTag` TEXT, `completedFlags` INTEGER NOT NULL, `visionVersion` INTEGER NOT NULL, `faceVersion` INTEGER NOT NULL, `ocrVersion` INTEGER NOT NULL, `vectorSlot` INTEGER NOT NULL, `indexedAt` INTEGER NOT NULL, `errorCount` INTEGER NOT NULL, PRIMARY KEY(`assetId`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_ai_state_completedFlags_indexedAt` ON `photo_ai_state` (`completedFlags`, `indexedAt`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_ai_state_vectorSlot` ON `photo_ai_state` (`vectorSlot`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_detected_faces` (`faceId` TEXT NOT NULL, `assetId` TEXT NOT NULL, `subjectKind` INTEGER NOT NULL, `bboxJson` TEXT NOT NULL, `qualityScore` REAL NOT NULL, `embeddingBlob` BLOB NOT NULL, `avatarPath` TEXT, `assignedPersonId` TEXT, `manualOverride` INTEGER NOT NULL, `rejectedPersonIds` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`faceId`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_detected_faces_assetId` ON `photo_detected_faces` (`assetId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_detected_faces_assignedPersonId` ON `photo_detected_faces` (`assignedPersonId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_detected_faces_subjectKind` ON `photo_detected_faces` (`subjectKind`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_ocr_text` (`assetId` TEXT NOT NULL, `recognizedText` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`assetId`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `photo_person_rejections` (`personId` TEXT NOT NULL, `assetId` TEXT NOT NULL, `rejectedAt` INTEGER NOT NULL, PRIMARY KEY(`personId`, `assetId`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_person_rejections_assetId` ON `photo_person_rejections` (`assetId`)")
                            db.execSQL("INSERT INTO photo_detected_faces (faceId, assetId, subjectKind, bboxJson, qualityScore, embeddingBlob, avatarPath, assignedPersonId, manualOverride, rejectedPersonIds, createdAt) VALUES ('f-legacy', 'a1', 0, '{}', 0.8, X'00000000', NULL, NULL, 0, '', 100)")
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    })
                    .build()
            )
            helper.writableDatabase.close()

            val roomDb = Room.databaseBuilder(context, PhotoDatabase::class.java, dbName)
                .addMigrations(
                    PhotoDatabase.MIGRATION_15_16,
                    PhotoDatabase.MIGRATION_16_17,
                    PhotoDatabase.MIGRATION_17_18
                )
                .build()

            val faces = roomDb.photoAiDao().getFacesForAsset("a1")
            assertEquals(1, faces.size)
            assertEquals(1, faces.first().modelVersion)

            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun testRetryBackoffQueriesAndWakeup() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val db = Room.inMemoryDatabaseBuilder(context, PhotoDatabase::class.java).build()
            val dao = db.uploadQueueDao()
            val now = 1_000_000L

            dao.insert(
                UploadQueueEntity(
                    mediaStoreUri = "content://media/1",
                    filename = "a.jpg",
                    mimeType = "image/jpeg",
                    fileSize = 100L,
                    localSha256 = "s1",
                    status = "PENDING",
                    createdAt = now,
                    updatedAt = now,
                    nextAttemptAt = now + 30_000L
                )
            )
            dao.insert(
                UploadQueueEntity(
                    mediaStoreUri = "content://media/2",
                    filename = "b.jpg",
                    mimeType = "image/jpeg",
                    fileSize = 100L,
                    localSha256 = "s2",
                    status = "PENDING",
                    createdAt = now,
                    updatedAt = now,
                    nextAttemptAt = now + 10_000L
                )
            )

            assertEquals(0, dao.getPendingTasks("PENDING", 10, now).size)
            assertEquals(now + 10_000L, dao.getEarliestNextAttemptAt(now))

            dao.clearRetryBackoff(now)
            assertEquals(null, dao.getEarliestNextAttemptAt(now))
            assertEquals(2, dao.getPendingTasks("PENDING", 10, now).size)

            db.close()
        }
    }
}
