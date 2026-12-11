package app.acloudroid.qwq.feature.reminders.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface RemindersDao {

    // -------------------------------------------------------------------------
    // Lists
    // -------------------------------------------------------------------------

    @Query("SELECT * FROM reminder_lists WHERE deletedFlag = 0 ORDER BY isGroup DESC, creationTime ASC, name ASC")
    fun observeActiveLists(): Flow<List<ReminderListEntity>>

    @Query("SELECT * FROM reminder_lists WHERE deletedFlag = 0 ORDER BY isGroup DESC, creationTime ASC, name ASC")
    suspend fun getActiveLists(): List<ReminderListEntity>

    @Query("SELECT * FROM reminder_lists WHERE recordName = :recordName LIMIT 1")
    suspend fun getListById(recordName: String): ReminderListEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLists(lists: List<ReminderListEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertList(list: ReminderListEntity)

    @Query("DELETE FROM reminder_lists WHERE recordName = :recordName")
    suspend fun deleteListById(recordName: String)

    // -------------------------------------------------------------------------
    // Reminders
    // -------------------------------------------------------------------------

    @Query("SELECT * FROM reminders WHERE deletedFlag = 0 ORDER BY completed ASC, CASE WHEN dueDate > 0 THEN 0 ELSE 1 END, dueDate ASC, creationDate DESC")
    fun observeAllActiveReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE deletedFlag = 0 AND completed = 0 ORDER BY CASE WHEN dueDate > 0 THEN 0 ELSE 1 END, dueDate ASC, creationDate DESC")
    suspend fun getIncompleteRemindersSync(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE deletedFlag = 0 AND completed = 0 AND (dueDate > 0 OR snoozedUntilMs > 0)")
    suspend fun getSchedulableReminders(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE recordName = :recordName LIMIT 1")
    suspend fun getReminderById(recordName: String): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE recordName = :recordName LIMIT 1")
    fun observeReminderById(recordName: String): Flow<ReminderEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminder(reminder: ReminderEntity)

    @Transaction
    suspend fun mergeServerReminders(incoming: List<ReminderEntity>) {
        for (item in incoming) {
            val existing = getReminderById(item.recordName)
            val merged = if (existing != null) {
                val dueChanged = existing.dueDate != item.dueDate || existing.allDay != item.allDay
                item.copy(
                    strongAlarmOverride = existing.strongAlarmOverride,
                    snoozedUntilMs = if (dueChanged || item.completed) 0L else existing.snoozedUntilMs,
                    alarmDismissedForMs = if (dueChanged) 0L else existing.alarmDismissedForMs,
                    title = item.title.ifBlank { existing.title },
                    titleRawBase64 = item.titleRawBase64.ifBlank { existing.titleRawBase64 },
                    notes = if (item.notesRawBase64.isBlank() && existing.notes.isNotBlank() && item.changeTag == existing.changeTag) existing.notes else item.notes,
                )
            } else {
                item
            }
            upsertReminder(merged)
        }
    }

    @Query("UPDATE reminders SET strongAlarmOverride = :overrideVal WHERE recordName = :recordName")
    suspend fun updateStrongAlarmOverride(recordName: String, overrideVal: Int)

    @Query("UPDATE reminders SET snoozedUntilMs = :snoozedUntilMs, alarmDismissedForMs = 0 WHERE recordName = :recordName")
    suspend fun updateSnoozedUntil(recordName: String, snoozedUntilMs: Long)

    @Query("UPDATE reminders SET alarmDismissedForMs = :dismissedForMs, snoozedUntilMs = 0 WHERE recordName = :recordName")
    suspend fun markAlarmDismissed(recordName: String, dismissedForMs: Long)

    @Query("DELETE FROM reminders WHERE recordName = :recordName")
    suspend fun deleteReminderById(recordName: String)

    // -------------------------------------------------------------------------
    // Alarms & Triggers
    // -------------------------------------------------------------------------

    @Query("SELECT * FROM reminder_alarms WHERE deletedFlag = 0")
    fun observeActiveAlarms(): Flow<List<ReminderAlarmEntity>>

    @Query("SELECT * FROM reminder_alarms WHERE reminderRecordName = :reminderRecordName AND deletedFlag = 0")
    suspend fun getAlarmsForReminder(reminderRecordName: String): List<ReminderAlarmEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlarms(alarms: List<ReminderAlarmEntity>)

    @Query("DELETE FROM reminder_alarms WHERE recordName = :recordName")
    suspend fun deleteAlarmById(recordName: String)

    @Query("SELECT * FROM reminder_alarm_triggers WHERE deletedFlag = 0")
    fun observeActiveTriggers(): Flow<List<ReminderAlarmTriggerEntity>>

    @Query("SELECT * FROM reminder_alarm_triggers WHERE alarmRecordName = :alarmRecordName AND deletedFlag = 0 LIMIT 1")
    suspend fun getTriggerForAlarm(alarmRecordName: String): ReminderAlarmTriggerEntity?

    @Query("SELECT * FROM reminder_alarm_triggers WHERE deletedFlag = 0")
    suspend fun getAllActiveTriggers(): List<ReminderAlarmTriggerEntity>

    @Query("SELECT * FROM reminder_alarms WHERE deletedFlag = 0")
    suspend fun getAllActiveAlarms(): List<ReminderAlarmEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTriggers(triggers: List<ReminderAlarmTriggerEntity>)

    @Query("DELETE FROM reminder_alarm_triggers WHERE recordName = :recordName")
    suspend fun deleteTriggerById(recordName: String)

    // -------------------------------------------------------------------------
    // Attachments & Recurrence Rules
    // -------------------------------------------------------------------------

    @Query("SELECT * FROM reminder_attachments WHERE deletedFlag = 0")
    fun observeAllActiveAttachments(): Flow<List<ReminderAttachmentEntity>>

    @Query("SELECT * FROM reminder_attachments WHERE reminderRecordName = :reminderRecordName AND deletedFlag = 0")
    fun observeAttachmentsForReminder(reminderRecordName: String): Flow<List<ReminderAttachmentEntity>>

    @Query("SELECT * FROM reminder_attachments WHERE reminderRecordName = :reminderRecordName AND deletedFlag = 0")
    suspend fun getAttachmentsForReminder(reminderRecordName: String): List<ReminderAttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttachments(attachments: List<ReminderAttachmentEntity>)

    @Query("DELETE FROM reminder_attachments WHERE recordName = :recordName")
    suspend fun deleteAttachmentById(recordName: String)

    @Query("SELECT * FROM reminder_recurrence_rules WHERE deletedFlag = 0")
    fun observeAllActiveRecurrenceRules(): Flow<List<ReminderRecurrenceRuleEntity>>

    @Query("SELECT * FROM reminder_recurrence_rules WHERE reminderRecordName = :reminderRecordName AND deletedFlag = 0 LIMIT 1")
    suspend fun getRecurrenceRuleForReminder(reminderRecordName: String): ReminderRecurrenceRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecurrenceRules(rules: List<ReminderRecurrenceRuleEntity>)

    @Query("DELETE FROM reminder_recurrence_rules WHERE recordName = :recordName")
    suspend fun deleteRecurrenceRuleById(recordName: String)

    // -------------------------------------------------------------------------
    // Hashtags
    // -------------------------------------------------------------------------

    @Query("SELECT * FROM reminder_hashtags WHERE deletedFlag = 0 ORDER BY name ASC")
    fun observeAllActiveHashtags(): Flow<List<ReminderHashtagEntity>>

    @Query("SELECT * FROM reminder_hashtags WHERE reminderRecordName = :reminderRecordName AND deletedFlag = 0")
    suspend fun getHashtagsForReminder(reminderRecordName: String): List<ReminderHashtagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHashtags(hashtags: List<ReminderHashtagEntity>)

    @Query("DELETE FROM reminder_hashtags WHERE recordName = :recordName")
    suspend fun deleteHashtagById(recordName: String)

    // -------------------------------------------------------------------------
    // Shares & Assignments (Shared Lists)
    // -------------------------------------------------------------------------

    @Query("SELECT * FROM reminder_shares WHERE deletedFlag = 0")
    fun observeActiveShares(): Flow<List<ReminderShareEntity>>

    @Query("SELECT * FROM reminder_shares WHERE rootRecordName = :listRecordName AND deletedFlag = 0 LIMIT 1")
    suspend fun getShareForList(listRecordName: String): ReminderShareEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShares(shares: List<ReminderShareEntity>)

    @Query("DELETE FROM reminder_shares WHERE recordName = :recordName")
    suspend fun deleteShareById(recordName: String)

    @Query("SELECT * FROM reminder_assignments WHERE deletedFlag = 0")
    fun observeActiveAssignments(): Flow<List<ReminderAssignmentEntity>>

    @Query("SELECT * FROM reminder_assignments WHERE reminderRecordName = :reminderRecordName AND deletedFlag = 0 LIMIT 1")
    suspend fun getAssignmentForReminder(reminderRecordName: String): ReminderAssignmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssignments(assignments: List<ReminderAssignmentEntity>)

    @Query("DELETE FROM reminder_assignments WHERE recordName = :recordName")
    suspend fun deleteAssignmentById(recordName: String)

    // -------------------------------------------------------------------------
    // Sync State & Shared Zone Pruning
    // -------------------------------------------------------------------------

    @Query("SELECT * FROM reminder_sync_state WHERE zoneKey = :zoneKey LIMIT 1")
    suspend fun getSyncState(zoneKey: String): ReminderSyncStateEntity?

    @Query("SELECT * FROM reminder_sync_state WHERE scope = :scope")
    suspend fun getSyncStatesByScope(scope: String): List<ReminderSyncStateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: ReminderSyncStateEntity)

    @Query("DELETE FROM reminder_sync_state WHERE zoneKey = :zoneKey")
    suspend fun deleteSyncState(zoneKey: String)

    @Query("DELETE FROM reminder_lists WHERE scope = 'shared' AND zoneName = :zoneName AND ownerRecordName = :ownerRecordName")
    suspend fun deleteSharedListsForZone(zoneName: String, ownerRecordName: String)

    @Query("DELETE FROM reminders WHERE scope = 'shared' AND zoneName = :zoneName AND ownerRecordName = :ownerRecordName")
    suspend fun deleteSharedRemindersForZone(zoneName: String, ownerRecordName: String)

    @Query("DELETE FROM reminder_shares WHERE scope = 'shared' AND zoneName = :zoneName AND ownerRecordName = :ownerRecordName")
    suspend fun deleteSharedSharesForZone(zoneName: String, ownerRecordName: String)

    @Transaction
    suspend fun pruneSharedZone(zoneKey: String, zoneName: String, ownerRecordName: String) {
        deleteSharedListsForZone(zoneName, ownerRecordName)
        deleteSharedRemindersForZone(zoneName, ownerRecordName)
        deleteSharedSharesForZone(zoneName, ownerRecordName)
        deleteSyncState(zoneKey)
    }

    @Transaction
    suspend fun purgeDeletedRecordNames(recordNames: List<String>) {
        for (rn in recordNames) {
            when {
                rn.startsWith("Reminder/") -> deleteReminderById(rn)
                rn.startsWith("List/") -> deleteListById(rn)
                rn.startsWith("Alarm/") -> deleteAlarmById(rn)
                rn.startsWith("AlarmTrigger/") -> deleteTriggerById(rn)
                rn.startsWith("Attachment/") -> deleteAttachmentById(rn)
                rn.startsWith("RecurrenceRule/") -> deleteRecurrenceRuleById(rn)
                rn.startsWith("Hashtag/") -> deleteHashtagById(rn)
                rn.startsWith("Assignment/") -> deleteAssignmentById(rn)
                rn.startsWith("Share-") -> deleteShareById(rn)
                else -> {
                    deleteReminderById(rn)
                    deleteListById(rn)
                    deleteAlarmById(rn)
                    deleteTriggerById(rn)
                    deleteAttachmentById(rn)
                    deleteRecurrenceRuleById(rn)
                    deleteHashtagById(rn)
                    deleteAssignmentById(rn)
                    deleteShareById(rn)
                }
            }
        }
    }
}
