package app.acloudroid.qwq.feature.reminders.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ReminderListEntity::class,
        ReminderEntity::class,
        ReminderAlarmEntity::class,
        ReminderAlarmTriggerEntity::class,
        ReminderAttachmentEntity::class,
        ReminderRecurrenceRuleEntity::class,
        ReminderHashtagEntity::class,
        ReminderShareEntity::class,
        ReminderAssignmentEntity::class,
        ReminderSyncStateEntity::class,
    ],
    version = 4,
    exportSchema = false
)
abstract class RemindersDatabase : RoomDatabase() {
    abstract fun remindersDao(): RemindersDao

    companion object {
        private const val DB_NAME = "icloud_reminders.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminder_lists ADD COLUMN badgeEmoji TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE reminder_lists ADD COLUMN isGroceryList INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE reminders ADD COLUMN earlyAlertMinutes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE reminders ADD COLUMN earlyAlertUnit INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE reminders ADD COLUMN earlyAlertCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE reminders ADD COLUMN dueDateDeltaAlertsJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE reminders ADD COLUMN contactHandlesJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE reminders ADD COLUMN prefersUrgentAlarm INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE reminder_alarm_triggers ADD COLUMN vehicleEvent INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reminder_hashtags (
                        recordName TEXT NOT NULL PRIMARY KEY,
                        uuid TEXT NOT NULL,
                        changeTag TEXT NOT NULL DEFAULT '',
                        reminderRecordName TEXT NOT NULL DEFAULT '',
                        name TEXT NOT NULL DEFAULT '',
                        type INTEGER NOT NULL DEFAULT 0,
                        creationDate INTEGER NOT NULL DEFAULT 0,
                        deletedFlag INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reminder_hashtags_reminderRecordName ON reminder_hashtags (reminderRecordName)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reminder_hashtags_name ON reminder_hashtags (name)")
                // Reset syncToken once on v1->v2 upgrade so existing installs backfill R3 fields
                // (hashtags, badgeEmoji, earlyAlertMinutes, vehicleEvent, prefersUrgentAlarm) cleanly.
                db.execSQL("UPDATE reminder_sync_state SET syncToken = '', lastSyncedAt = 0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminder_lists ADD COLUMN shareRecordName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE reminder_lists ADD COLUMN shareUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE reminders ADD COLUMN assignmentIdsJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE reminder_hashtags ADD COLUMN isSharedToMe INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reminder_shares (
                        recordName TEXT NOT NULL PRIMARY KEY,
                        changeTag TEXT NOT NULL DEFAULT '',
                        scope TEXT NOT NULL DEFAULT 'shared',
                        zoneName TEXT NOT NULL DEFAULT 'Reminders',
                        ownerRecordName TEXT NOT NULL DEFAULT '',
                        rootRecordName TEXT NOT NULL DEFAULT '',
                        rootRecordType TEXT NOT NULL DEFAULT '',
                        title TEXT NOT NULL DEFAULT '',
                        sharePermission TEXT NOT NULL DEFAULT '',
                        publicPermission TEXT NOT NULL DEFAULT '',
                        ownerDisplayName TEXT NOT NULL DEFAULT '',
                        ownerUserRecordName TEXT NOT NULL DEFAULT '',
                        participantCount INTEGER NOT NULL DEFAULT 0,
                        participantsSummary TEXT NOT NULL DEFAULT '',
                        participantsJson TEXT NOT NULL DEFAULT '[]',
                        shortGuid TEXT NOT NULL DEFAULT '',
                        shareUrl TEXT NOT NULL DEFAULT '',
                        deletedFlag INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reminder_shares_rootRecordName ON reminder_shares (rootRecordName)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reminder_assignments (
                        recordName TEXT NOT NULL PRIMARY KEY,
                        uuid TEXT NOT NULL,
                        changeTag TEXT NOT NULL DEFAULT '',
                        reminderRecordName TEXT NOT NULL DEFAULT '',
                        assigneeParticipantId TEXT NOT NULL DEFAULT '',
                        originatorParticipantId TEXT NOT NULL DEFAULT '',
                        status INTEGER NOT NULL DEFAULT 0,
                        assignedDate INTEGER NOT NULL DEFAULT 0,
                        deletedFlag INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reminder_assignments_reminderRecordName ON reminder_assignments (reminderRecordName)")

                // Reset syncToken once on v2->v3 upgrade to backfill shared zones, urgent checksums & shared hashtags
                db.execSQL("UPDATE reminder_sync_state SET syncToken = '', lastSyncedAt = 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminders ADD COLUMN urgentAlarmsJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE reminder_sync_state ADD COLUMN personIdSalt TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE reminder_sync_state ADD COLUMN personId TEXT NOT NULL DEFAULT ''")
                // Reset syncToken once on v3->v4 upgrade to backfill Account.PersonIDSalt and UrgentPresentationAlarmsAsData JSON
                db.execSQL("UPDATE reminder_sync_state SET syncToken = '', lastSyncedAt = 0")
            }
        }

        fun build(context: Context): RemindersDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                RemindersDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
        }
    }
}
