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
        ReminderSyncStateEntity::class,
    ],
    version = 2,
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

        fun build(context: Context): RemindersDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                RemindersDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
