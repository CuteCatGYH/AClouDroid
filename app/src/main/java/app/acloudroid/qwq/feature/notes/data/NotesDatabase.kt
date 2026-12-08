package app.acloudroid.qwq.feature.notes.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Isolated Room database for iCloud Notes (`icloud_notes.db`).
 *
 * Intentionally excludes destructive migration fallbacks; schema changes must add explicit
 * Room `Migration` objects.
 */
@Database(
    entities = [
        NoteFolderEntity::class,
        NoteEntity::class,
        NoteAttachmentEntity::class,
        NoteMediaEntity::class,
        NoteInlineAttachmentEntity::class,
        NoteSyncStateEntity::class,
    ],
    version = 6,
    exportSchema = false,
)
abstract class NotesDatabase : RoomDatabase() {
    abstract fun notesDao(): NotesDao

    companion object {
        private const val DB_NAME = "icloud_notes.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE note_folders ADD COLUMN ownerUserRecordName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN ownerUserRecordName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN textDataRawBase64 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN foldersModTime INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE notes ADD COLUMN userSpecificRecordName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN userSpecificChangeTag TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN localDirty INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE note_sync_state ADD COLUMN clientReplicaUuid TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE note_folders ADD COLUMN ownerRecordName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN lockedNotesMode INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE notes ADD COLUMN cryptoSaltB64 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN cryptoIvB64 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN cryptoTagB64 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN cryptoWrappedKeyB64 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN cryptoIterations INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE notes ADD COLUMN lockedTextDataB64 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN minSupportedNotesVersion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE note_attachments ADD COLUMN ownerRecordName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE note_attachments ADD COLUMN mergeableDataRawBase64 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE note_attachments ADD COLUMN tableJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE note_media ADD COLUMN ownerRecordName TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE note_attachments ADD COLUMN deletedFlag INTEGER NOT NULL DEFAULT 0")
                // Reset incremental sync cursors once so existing attachments backfill deletedFlag & tableJson.
                db.execSQL("UPDATE note_sync_state SET syncToken = '' WHERE scope IN ('private', 'shared')")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE note_folders ADD COLUMN shareRecordName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE note_folders ADD COLUMN shareOwnerName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE note_folders ADD COLUMN sharePermission TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE note_folders ADD COLUMN shareParticipantsSummary TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN shareRecordName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN shareOwnerName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN sharePermission TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN shareParticipantsSummary TEXT NOT NULL DEFAULT ''")
                // Reset incremental sync cursors once so existing records capture shareRecordName & share metadata.
                db.execSQL("UPDATE note_sync_state SET syncToken = '' WHERE scope IN ('private', 'shared')")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE note_folders ADD COLUMN shareUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN shareUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE note_sync_state SET syncToken = '' WHERE scope IN ('private', 'shared')")
            }
        }

        fun build(context: Context): NotesDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                NotesDatabase::class.java,
                DB_NAME,
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()
    }
}
