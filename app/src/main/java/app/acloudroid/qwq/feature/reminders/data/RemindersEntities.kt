package app.acloudroid.qwq.feature.reminders.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "reminder_lists",
    indices = [Index(value = ["deletedFlag"])]
)
data class ReminderListEntity(
    @PrimaryKey val recordName: String,
    val uuid: String,
    val changeTag: String = "",
    val scope: String = "private",
    val zoneName: String = "Reminders",
    val ownerRecordName: String = "",
    val name: String = "",
    val colorHex: String = "#007AFF",
    val symbolicColor: String = "blue",
    val colorJson: String = "",
    val badgeEmblem: String = "",
    val badgeEmoji: String = "",
    val isGroup: Boolean = false,
    val isGroceryList: Boolean = false,
    val parentListId: String = "",
    val reminderIdsJson: String = "[]",
    val sortingStyle: String = "manual",
    val shareRecordName: String = "",
    val shareUrl: String = "",
    val deletedFlag: Boolean = false,
    val resolutionTokenMapJson: String = "",
    val creationTime: Long = 0L,
    val modTime: Long = 0L,
)

@Entity(
    tableName = "reminders",
    indices = [
        Index(value = ["listRecordName", "deletedFlag"]),
        Index(value = ["completed", "deletedFlag", "dueDate"]),
        Index(value = ["flagged", "deletedFlag"]),
        Index(value = ["parentReminderId"])
    ]
)
data class ReminderEntity(
    @PrimaryKey val recordName: String,
    val uuid: String,
    val changeTag: String = "",
    val scope: String = "private",
    val zoneName: String = "Reminders",
    val ownerRecordName: String = "",
    val listRecordName: String = "",
    val parentReminderId: String = "",
    val title: String = "",
    val notes: String = "",
    val titleRawBase64: String = "",
    val notesRawBase64: String = "",
    val completed: Boolean = false,
    val completionDate: Long = 0L,
    val allDay: Boolean = false,
    val startDate: Long = 0L,
    val dueDate: Long = 0L,
    val timeZone: String = "",
    val flagged: Boolean = false,
    val priority: Int = 0, // 0=none, 1=high, 5=medium, 9=low
    val alarmIdsJson: String = "[]",
    val attachmentIdsJson: String = "[]",
    val recurrenceRuleIdsJson: String = "[]",
    val hashtagIdsJson: String = "[]",
    val assignmentIdsJson: String = "[]",
    val earlyAlertMinutes: Int = 0,
    val earlyAlertUnit: Int = 0,
    val earlyAlertCount: Int = 0,
    val dueDateDeltaAlertsJson: String = "",
    val contactHandlesJson: String = "",
    val prefersUrgentAlarm: Boolean = false,
    val urgentAlarmsJson: String = "",
    val creationDate: Long = 0L,
    val lastModifiedDate: Long = 0L,
    val deletedFlag: Boolean = false,
    val resolutionTokenMapJson: String = "",
    // Local Android alarm preferences (preserved across server merges unless dueDate changes)
    /** -1 = follow global/priority rule, 0 = normal notification, 1 = strong alarm clock */
    val strongAlarmOverride: Int = STRONG_ALARM_FOLLOW_DEFAULT,
    /** If > System.currentTimeMillis(), overrides next local alarm fire time (snooze). */
    val snoozedUntilMs: Long = 0L,
    /** Records the trigger timestamp already fired/dismissed so reboot won't re-ring it. */
    val alarmDismissedForMs: Long = 0L,
) {
    companion object {
        const val STRONG_ALARM_FOLLOW_DEFAULT = -1
        const val STRONG_ALARM_OFF = 0
        const val STRONG_ALARM_ON = 1

        const val PRIORITY_NONE = 0
        const val PRIORITY_HIGH = 1
        const val PRIORITY_MEDIUM = 5
        const val PRIORITY_LOW = 9
    }
}

@Entity(
    tableName = "reminder_alarms",
    indices = [Index(value = ["reminderRecordName"])]
)
data class ReminderAlarmEntity(
    @PrimaryKey val recordName: String,
    val uuid: String,
    val changeTag: String = "",
    val reminderRecordName: String = "",
    val alarmUid: String = "",
    val triggerId: String = "",
    val dueDateResolutionTokenAsNonce: Double = 0.0,
    val deletedFlag: Boolean = false,
)

@Entity(
    tableName = "reminder_alarm_triggers",
    indices = [Index(value = ["alarmRecordName"])]
)
data class ReminderAlarmTriggerEntity(
    @PrimaryKey val recordName: String,
    val uuid: String,
    val changeTag: String = "",
    val alarmRecordName: String = "",
    val triggerType: String = "Date",
    val dateComponentsJson: String = "",
    val year: Int = 0,
    val month: Int = 0,
    val day: Int = 0,
    val hour: Int = 0,
    val minute: Int = 0,
    val second: Int = 0,
    val timeZone: String = "",
    val locationTitle: String = "",
    val locationAddress: String = "",
    val locationLat: Double = 0.0,
    val locationLon: Double = 0.0,
    val locationRadius: Double = 0.0,
    val proximity: Int = 0,
    val vehicleEvent: Int = 0, // 1=getting in, 2=getting out
    val deletedFlag: Boolean = false,
)

@Entity(
    tableName = "reminder_attachments",
    indices = [Index(value = ["reminderRecordName"])]
)
data class ReminderAttachmentEntity(
    @PrimaryKey val recordName: String,
    val uuid: String,
    val changeTag: String = "",
    val reminderRecordName: String = "",
    val attachmentType: String = "",
    val fileName: String = "",
    val uti: String = "",
    val fileSize: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val downloadUrl: String = "",
    val urlString: String = "",
    val deletedFlag: Boolean = false,
)

@Entity(
    tableName = "reminder_recurrence_rules",
    indices = [Index(value = ["reminderRecordName"])]
)
data class ReminderRecurrenceRuleEntity(
    @PrimaryKey val recordName: String,
    val uuid: String,
    val changeTag: String = "",
    val reminderRecordName: String = "",
    /** 0=daily, 1=weekly, 2=monthly, 3=yearly */
    val frequency: Int = 0,
    val interval: Int = 1,
    val endDate: Long = 0L,
    val occurrenceCount: Int = 0,
    val daysOfWeekJson: String = "",
    val daysOfMonthJson: String = "",
    val monthsOfYearJson: String = "",
    val deletedFlag: Boolean = false,
)

@Entity(
    tableName = "reminder_hashtags",
    indices = [
        Index(value = ["reminderRecordName"]),
        Index(value = ["name"])
    ]
)
data class ReminderHashtagEntity(
    @PrimaryKey val recordName: String,
    val uuid: String,
    val changeTag: String = "",
    val reminderRecordName: String = "",
    val name: String = "",
    val type: Int = 0,
    val creationDate: Long = 0L,
    val isSharedToMe: Boolean = false,
    val deletedFlag: Boolean = false,
)

@Entity(
    tableName = "reminder_shares",
    indices = [Index(value = ["rootRecordName"])]
)
data class ReminderShareEntity(
    @PrimaryKey val recordName: String,
    val changeTag: String = "",
    val scope: String = "shared",
    val zoneName: String = "Reminders",
    val ownerRecordName: String = "",
    val rootRecordName: String = "",
    val rootRecordType: String = "",
    val title: String = "",
    val sharePermission: String = "",
    val publicPermission: String = "",
    val ownerDisplayName: String = "",
    val ownerUserRecordName: String = "",
    val participantCount: Int = 0,
    val participantsSummary: String = "",
    val participantsJson: String = "[]",
    val shortGuid: String = "",
    val shareUrl: String = "",
    val deletedFlag: Boolean = false,
)

@Entity(
    tableName = "reminder_assignments",
    indices = [Index(value = ["reminderRecordName"])]
)
data class ReminderAssignmentEntity(
    @PrimaryKey val recordName: String,
    val uuid: String,
    val changeTag: String = "",
    val reminderRecordName: String = "",
    val assigneeParticipantId: String = "",
    val originatorParticipantId: String = "",
    val status: Int = 0,
    val assignedDate: Long = 0L,
    val deletedFlag: Boolean = false,
)

@Entity(tableName = "reminder_sync_state")
data class ReminderSyncStateEntity(
    @PrimaryKey val zoneKey: String,
    val scope: String = "private",
    val zoneName: String = "Reminders",
    val ownerRecordName: String = "",
    val syncToken: String = "",
    val clientReplicaUuid: String = "",
    val personIdSalt: String = "",
    val personId: String = "",
    val lastSyncedAt: Long = 0L,
)
