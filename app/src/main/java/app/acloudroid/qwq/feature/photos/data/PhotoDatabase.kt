package app.acloudroid.qwq.feature.photos.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.acloudroid.qwq.feature.photos.data.db.PhotoAiDao
import app.acloudroid.qwq.feature.photos.data.db.PhotoAiStateEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoAlbumRelationEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoCollectionDao
import app.acloudroid.qwq.feature.photos.data.db.PhotoDao
import app.acloudroid.qwq.feature.photos.data.db.PhotoDetectedFaceEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMemoryAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMemoryEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMonthIndexDao
import app.acloudroid.qwq.feature.photos.data.db.PhotoMonthIndexEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoOcrTextEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonRejectionEntity
import app.acloudroid.qwq.feature.photos.data.db.PurgedIdDao
import app.acloudroid.qwq.feature.photos.data.db.PurgedIdEntity
import app.acloudroid.qwq.feature.photos.data.db.ScanSeenIdDao
import app.acloudroid.qwq.feature.photos.data.db.ScanSeenIdEntity
import app.acloudroid.qwq.feature.photos.data.db.ScanStateDao
import app.acloudroid.qwq.feature.photos.data.db.ScanStateEntity
import app.acloudroid.qwq.feature.photos.data.db.SyncStateDao
import app.acloudroid.qwq.feature.photos.data.db.BatchDownloadDao
import app.acloudroid.qwq.feature.photos.data.db.BatchDownloadItemEntity
import app.acloudroid.qwq.feature.photos.data.db.BatchDownloadTaskEntity
import app.acloudroid.qwq.feature.photos.data.db.SyncStateEntity
import app.acloudroid.qwq.feature.photos.data.db.UploadQueueDao
import app.acloudroid.qwq.feature.photos.data.db.UploadQueueEntity
import app.acloudroid.qwq.feature.photos.data.db.UploadedFingerprintDao
import app.acloudroid.qwq.feature.photos.data.db.UploadedFingerprintEntity

/**
 * Photos-only database.
 *
 * Deliberately separate from any future feature database (drive, notes): bundling every feature's
 * tables into one Room database forces them to share a schema version, so adding a Drive table
 * would mean bumping (and, with a destructive fallback, wiping) the photo cache too.
 */
@Database(
    entities = [
        PhotoAssetEntity::class,
        SyncStateEntity::class,
        PhotoMonthIndexEntity::class,
        ScanStateEntity::class,
        ScanSeenIdEntity::class,
        PurgedIdEntity::class,
        UploadQueueEntity::class,
        UploadedFingerprintEntity::class,
        BatchDownloadTaskEntity::class,
        BatchDownloadItemEntity::class,
        PhotoAlbumEntity::class,
        PhotoAlbumRelationEntity::class,
        PhotoPersonEntity::class,
        PhotoPersonAssetEntity::class,
        PhotoMemoryEntity::class,
        PhotoMemoryAssetEntity::class,
        PhotoAiStateEntity::class,
        PhotoDetectedFaceEntity::class,
        PhotoOcrTextEntity::class,
        PhotoPersonRejectionEntity::class
    ],
    version = 19,
    exportSchema = false
)
abstract class PhotoDatabase : RoomDatabase() {

    abstract fun photoDao(): PhotoDao
    abstract fun syncStateDao(): SyncStateDao
    abstract fun photoMonthIndexDao(): PhotoMonthIndexDao
    abstract fun scanStateDao(): ScanStateDao
    abstract fun scanSeenIdDao(): ScanSeenIdDao
    abstract fun purgedIdDao(): PurgedIdDao
    abstract fun uploadQueueDao(): UploadQueueDao
    abstract fun uploadedFingerprintDao(): UploadedFingerprintDao
    abstract fun batchDownloadDao(): BatchDownloadDao
    abstract fun photoCollectionDao(): PhotoCollectionDao
    abstract fun photoAiDao(): PhotoAiDao

    companion object {
        /**
         * v3 → v4 (P2-016): month sections.
         *
         * Adds `photo_assets.yearMonth` plus the month index and scan-state tables. Deliberately
         * DDL-only: computing `yearMonth` for existing rows means a local-timezone conversion
         * (Joda/`java.util.Calendar`), which SQLite cannot do in an `ALTER`. Existing rows are
         * inserted with the `0` default and backfilled by [MonthScanEngine] on first run, so the
         * migration itself stays a fast, fixed-cost operation.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE photo_assets ADD COLUMN yearMonth INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_month_index` (
                        `yearMonth` INTEGER NOT NULL,
                        `itemCount` INTEGER NOT NULL,
                        `firstAssetDate` INTEGER NOT NULL,
                        `lastAssetDate` INTEGER NOT NULL,
                        `isComplete` INTEGER NOT NULL,
                        PRIMARY KEY(`yearMonth`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `scan_state` (
                        `key` TEXT NOT NULL,
                        `lastMarker` TEXT,
                        `isComplete` INTEGER NOT NULL,
                        `scannedCount` INTEGER NOT NULL,
                        `estimatedTotal` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`key`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_photo_assets_yearMonth_assetDate_id` " +
                        "ON `photo_assets` (`yearMonth`, `assetDate`, `id`)"
                )
            }
        }

        /**
         * v4 → v5: cached EXIF/GPS for the info panel.
         *
         * Additive and DDL-only: the metadata is filled lazily per asset when the user opens the
         * info card, so there is nothing to backfill here. `exifJson` stays NULL for every existing
         * row ("never fetched"), which is exactly the correct state.
         *
         * `exifFetchedAt` needs an explicit `DEFAULT 0` because the column is NOT NULL and existing
         * rows have no value to derive it from.
         *
         * NOTE: do not replace this with `fallbackToDestructiveMigration()`. Since v4 a schema bump
         * must be a real migration — a destructive fallback would wipe the photo cache and force a
         * full re-scan of the account (hundreds of CloudKit round trips) for what is one new column
         * (AGENTS.md §12).
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_assets ADD COLUMN exifJson TEXT")
                db.execSQL(
                    "ALTER TABLE photo_assets ADD COLUMN exifFetchedAt INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /**
         * v5 → v6: reconciliation scratch space (ISS-031).
         *
         * Purely additive. `scan_seen_ids` is derived data that the scan clears before each walk
         * and repopulates as it goes, so an empty table is the correct starting state and there is
         * nothing to backfill.
         *
         * Consequence worth stating: on the first walk after this upgrade, the pre-v6 cached rows
         * are subject to reconciliation for the first time. Rows whose ids CloudKit still returns
         * are untouched; ones deleted and expunged long ago are finally dropped.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `scan_seen_ids` (
                        `id` TEXT NOT NULL,
                        `masterId` TEXT NOT NULL,
                        `scannedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_scan_seen_ids_masterId` " +
                        "ON `scan_seen_ids` (`masterId`)"
                )
            }
        }

        /**
         * v6 → v7: persistent "CloudKit says this is gone" memory (ISS-031).
         *
         * Replaces an in-memory set that was lost on every cold start — precisely when a stale
         * `syncToken` replay is most likely to re-deliver a purged record as a create.
         * Starts empty; there is nothing to backfill.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `purged_ids` (
                        `id` TEXT NOT NULL,
                        `purgedAt` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v7 → v8: month cover asset for the gallery's jump card.
         *
         * Additive and DDL-only. The column is nullable with no default and nothing is backfilled:
         * the correct value depends on `photo_assets` (the newest asset per month), and computing
         * it here would mean a correlated subquery over a 15k-row table inside the migration's
         * transaction. A NULL cover simply renders as a text cell until the next scan fills it in,
         * which is a graceful state rather than a broken one.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_month_index ADD COLUMN coverAssetId TEXT")
            }
        }

        /**
         * v8 → v9: background upload queue table (Phase 3).
         *
         * Purely additive. Starts empty.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `upload_queue` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `mediaStoreUri` TEXT NOT NULL,
                        `filename` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `fileSize` INTEGER NOT NULL,
                        `localSha256` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL DEFAULT 0,
                        `lastError` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_upload_queue_mediaStoreUri` ON `upload_queue` (`mediaStoreUri`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_upload_queue_localSha256` ON `upload_queue` (`localSha256`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_upload_queue_status` ON `upload_queue` (`status`)")
            }
        }

        /**
         * v9 → v10: Motion Photo metadata columns for upload_queue (Phase 3.2).
         *
         * Additive columns for Live Photo / Motion Photo backup offset tracking.
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE upload_queue ADD COLUMN isMotionPhoto INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE upload_queue ADD COLUMN videoOffset INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE upload_queue ADD COLUMN videoSize INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v10 → v11: durable "already uploaded" fingerprints (Phase 3.2).
         *
         * Two additive changes:
         *
         * 1. `uploaded_fingerprints` -- the new source of truth for de-duplication. Until now the
         *    only memory of an upload lived on the `upload_queue` row, so the queue sheet's
         *    "clear completed" / "clear all" buttons erased it and every already-backed-up file
         *    was re-enqueued and re-streamed on the next scan. CloudKit caught the duplicate at
         *    `masterRecordExists()`, but only *after* the bytes had been uploaded, so the traffic
         *    was wasted (see the entity's KDoc).
         * 2. `upload_queue.dateModified` -- needed to build the fingerprint key, which is
         *    `"<displayName>|<size>|<dateModified>"`. The scan already reads this column from
         *    MediaStore, so it is free to carry; the upload path would otherwise have to re-query
         *    MediaStore just to reconstruct the key the scan used.
         *
         * Both DDL-only and nothing is backfilled. Existing `upload_queue` rows get
         * `dateModified = 0`, which means their keys cannot match a scan-time key -- correct, since
         * a wrong key on a `SUCCESS` row would silently suppress a legitimately new upload. The
         * consequence is that the first scan after upgrading re-checks every enabled album once;
         * Go's `masterRecordExists()` still prevents any duplicate record, so the cost is one
         * wasted upload per file, paid exactly once. `uploaded_fingerprints` starts empty for the
         * same reason: `upload_queue` never stored `masterId`, so there is nothing to seed from.
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `uploaded_fingerprints` (
                        `contentKey` TEXT NOT NULL,
                        `masterId` TEXT NOT NULL,
                        `localSha256` TEXT,
                        `sizeBytes` INTEGER NOT NULL,
                        `uploadedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`contentKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_uploaded_fingerprints_masterId` ON `uploaded_fingerprints` (`masterId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_uploaded_fingerprints_localSha256` ON `uploaded_fingerprints` (`localSha256`)")

                db.execSQL("ALTER TABLE upload_queue ADD COLUMN dateModified INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v11 → v12: batch download queue and task tracking.
         *
         * Purely additive. Tracks full-library downloads, progress, selected target directory,
         * and written MediaStore URIs for rollback support.
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `batch_download_tasks` (
                        `batchId` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `targetRelativePath` TEXT NOT NULL,
                        `totalCount` INTEGER NOT NULL,
                        `successCount` INTEGER NOT NULL,
                        `failedCount` INTEGER NOT NULL,
                        `skippedCount` INTEGER NOT NULL,
                        `totalBytes` INTEGER NOT NULL,
                        `downloadedBytes` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`batchId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `batch_download_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `batchId` TEXT NOT NULL,
                        `assetId` TEXT NOT NULL,
                        `masterId` TEXT NOT NULL,
                        `filename` TEXT NOT NULL,
                        `mediaType` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `assetDate` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `mediaStoreUri` TEXT,
                        `errorMessage` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_batch_download_items_batchId` ON `batch_download_items` (`batchId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_batch_download_items_assetId` ON `batch_download_items` (`assetId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_batch_download_items_status` ON `batch_download_items` (`status`)")
            }
        }

        /**
         * v12 → v13: companion video byte size for Live Photos (`resOriginalVidComplRes.size`).
         *
         * Additive DDL-only migration. Existing rows default to `0`, which the CloudMediaProvider
         * treats as "unknown companion size" and guards with a safe upper bound until refreshed.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_assets ADD COLUMN videoComplSize INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v13 -> v14: CloudKit Albums, Folder hierarchy relations, People & FaceCrops, Memories.
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_albums` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `albumType` INTEGER NOT NULL,
                        `parentId` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        `sortType` INTEGER NOT NULL,
                        `sortAscending` INTEGER NOT NULL,
                        `importedByBundle` TEXT NOT NULL,
                        `recordChangeTag` TEXT,
                        `coverMasterId` TEXT,
                        `coverThumbUrl` TEXT,
                        `coverUrlGen` INTEGER NOT NULL,
                        `cachedItemCount` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_albums_parentId` ON `photo_albums` (`parentId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_albums_position` ON `photo_albums` (`position`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_album_relations` (
                        `albumId` TEXT NOT NULL,
                        `assetId` TEXT NOT NULL,
                        `relationRecordName` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        `isKeyAsset` INTEGER NOT NULL,
                        `recordChangeTag` TEXT,
                        PRIMARY KEY(`albumId`, `assetId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_album_relations_albumId` ON `photo_album_relations` (`albumId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_album_relations_assetId` ON `photo_album_relations` (`assetId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_persons` (
                        `id` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `fullName` TEXT NOT NULL,
                        `verifiedType` INTEGER NOT NULL,
                        `detectionType` INTEGER NOT NULL,
                        `manualSortOrder` INTEGER NOT NULL,
                        `mergeTargetId` TEXT,
                        `faceCropId` TEXT,
                        `faceCropUrl` TEXT,
                        `faceCropUpdatedAt` INTEGER NOT NULL,
                        `recordChangeTag` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_persons_verifiedType` ON `photo_persons` (`verifiedType`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_person_assets` (
                        `personId` TEXT NOT NULL,
                        `assetId` TEXT NOT NULL,
                        PRIMARY KEY(`personId`, `assetId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_person_assets_personId` ON `photo_person_assets` (`personId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_person_assets_assetId` ON `photo_person_assets` (`assetId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_memories` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtitle` TEXT NOT NULL,
                        `createDate` INTEGER NOT NULL,
                        `keyAssetId` TEXT,
                        `storyTitleCategory` TEXT NOT NULL,
                        `storyColorCategory` TEXT NOT NULL,
                        `memoryType` INTEGER NOT NULL,
                        `subtype` INTEGER NOT NULL,
                        `score` REAL NOT NULL,
                        `isFavorite` INTEGER NOT NULL,
                        `isRejected` INTEGER NOT NULL,
                        `isUserCreated` INTEGER NOT NULL,
                        `remappedId` TEXT,
                        `assetCount` INTEGER NOT NULL,
                        `recordChangeTag` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_memories_createDate` ON `photo_memories` (`createDate`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_memory_assets` (
                        `memoryId` TEXT NOT NULL,
                        `assetId` TEXT NOT NULL,
                        `masterId` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        `isRepresentative` INTEGER NOT NULL,
                        `isCurated` INTEGER NOT NULL,
                        `isKeyAsset` INTEGER NOT NULL,
                        PRIMARY KEY(`memoryId`, `assetId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_memory_assets_memoryId` ON `photo_memory_assets` (`memoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_memory_assets_assetId` ON `photo_memory_assets` (`assetId`)")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_persons ADD COLUMN sourceKind INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE photo_persons ADD COLUMN localAvatarPath TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_persons_sourceKind` ON `photo_persons` (`sourceKind`)")
                db.execSQL("ALTER TABLE photo_person_assets ADD COLUMN sourceKind INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_ai_state` (
                        `assetId` TEXT NOT NULL,
                        `masterId` TEXT NOT NULL,
                        `recordChangeTag` TEXT,
                        `completedFlags` INTEGER NOT NULL,
                        `visionVersion` INTEGER NOT NULL,
                        `faceVersion` INTEGER NOT NULL,
                        `ocrVersion` INTEGER NOT NULL,
                        `vectorSlot` INTEGER NOT NULL,
                        `indexedAt` INTEGER NOT NULL,
                        `errorCount` INTEGER NOT NULL,
                        PRIMARY KEY(`assetId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_ai_state_completedFlags_indexedAt` ON `photo_ai_state` (`completedFlags`, `indexedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_ai_state_vectorSlot` ON `photo_ai_state` (`vectorSlot`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_detected_faces` (
                        `faceId` TEXT NOT NULL,
                        `assetId` TEXT NOT NULL,
                        `subjectKind` INTEGER NOT NULL,
                        `bboxJson` TEXT NOT NULL,
                        `qualityScore` REAL NOT NULL,
                        `embeddingBlob` BLOB NOT NULL,
                        `avatarPath` TEXT,
                        `assignedPersonId` TEXT,
                        `manualOverride` INTEGER NOT NULL,
                        `rejectedPersonIds` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`faceId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_detected_faces_assetId` ON `photo_detected_faces` (`assetId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_detected_faces_assignedPersonId` ON `photo_detected_faces` (`assignedPersonId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_detected_faces_subjectKind` ON `photo_detected_faces` (`subjectKind`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_ocr_text` (
                        `assetId` TEXT NOT NULL,
                        `recognizedText` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`assetId`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_person_rejections` (
                        `personId` TEXT NOT NULL,
                        `assetId` TEXT NOT NULL,
                        `rejectedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`personId`, `assetId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_person_rejections_assetId` ON `photo_person_rejections` (`assetId`)")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_detected_faces ADD COLUMN modelVersion INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_detected_faces_subjectKind_modelVersion` ON `photo_detected_faces` (`subjectKind`, `modelVersion`)")
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_persons_mergeTargetId` ON `photo_persons` (`mergeTargetId`)")
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Backoff gate for upload retries: see UploadQueueEntity.nextAttemptAt.
                db.execSQL("ALTER TABLE upload_queue ADD COLUMN nextAttemptAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Offline geographic search & display columns on photo_assets.
                // DDL-only: existing rows stay at locationCheckedAt = 0 so background location
                // backfill fetches `CPLAsset.locationEnc` lazily once without forcing a full rescan.
                db.execSQL("ALTER TABLE photo_assets ADD COLUMN latitude REAL")
                db.execSQL("ALTER TABLE photo_assets ADD COLUMN longitude REAL")
                db.execSQL("ALTER TABLE photo_assets ADD COLUMN locationName TEXT")
                db.execSQL("ALTER TABLE photo_assets ADD COLUMN locationSearchText TEXT")
                db.execSQL("ALTER TABLE photo_assets ADD COLUMN locationCheckedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile
        private var INSTANCE: PhotoDatabase? = null

        /**
         * Kept as a convenience entry point for [app.acloudroid.qwq.di.AppContainer]; the
         * container is the only thing that should call it.
         *
         * NOTE: `fallbackToDestructiveMigration()` was removed alongside v4. Wiping the photo
         * cache on every schema bump meant a full re-scan of the account (hundreds of CloudKit
         * round trips) for something as routine as adding a column, so from v4 onwards a real
         * migration must be written. See AGENTS.md §12.
         */
        fun getInstance(context: Context): PhotoDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    PhotoDatabase::class.java,
                    "icloud_photos.db"
                )
                    .addMigrations(
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16,
                        MIGRATION_16_17,
                        MIGRATION_17_18,
                        MIGRATION_18_19
                    )
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
