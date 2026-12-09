package app.acloudroid.qwq.feature.calendar.data

/**
 * Normalized iCloud Calendar collection ("Collection" in calendarws).
 */
data class RemoteCalendarCollection(
    val guid: String,
    val title: String,
    val colorHex: String,
    val symbolicColor: String,
    val ctag: String,
    val etag: String,
    val order: Int,
    val isDefault: Boolean,
    val isFamily: Boolean,
    val isPrivatelyShared: Boolean,
    val isPublished: Boolean,
    val readOnly: Boolean,
    val enabled: Boolean,
    val objectType: String,
    val supportedType: String,
)

data class CalendarDateParts(
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int,
    val minute: Int,
)

data class RemoteCalendarAlarm(
    val guid: String,
    val isLocationBased: Boolean,
    val messageType: String,
    val offsetMinutes: Int,
    val isAfterStart: Boolean,
)

data class RemoteCalendarInvitee(
    val guid: String,
    val email: String,
    val commonName: String,
    val role: String,
    val status: String, // ACCEPTED, DECLINED, TENTATIVE, NEEDS-ACTION
    val isOrganizer: Boolean,
    val isMe: Boolean,
)

data class RemoteCalendarAttachment(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val url: String,
)

data class RemoteCalendarEvent(
    val syncKey: String,
    val guid: String,
    val pGuid: String,
    val etag: String,
    val title: String,
    val location: String,
    val description: String,
    val url: String,
    val organizer: String,
    val allDay: Boolean,
    val timezone: String,
    val startDateTzOffset: String,
    val durationMinutes: Int,
    val start: CalendarDateParts,
    val end: CalendarDateParts,
    val readOnly: Boolean,
    val transparent: Boolean,
    val recurrenceMaster: Boolean,
    val recurrenceException: Boolean,
    val rrule: String,
    val hasAttachments: Boolean,
    val alarms: List<RemoteCalendarAlarm>,
    val invitees: List<RemoteCalendarInvitee>,
    val attachments: List<RemoteCalendarAttachment>,
)

/**
 * Mapped values ready to write into Android CalendarContract.Events + Reminders + Attendees.
 */
data class MappedCalendarEvent(
    val syncKey: String,
    val guid: String,
    val collectionGuid: String,
    val etag: String,
    val title: String,
    val location: String?,
    val description: String?,
    val organizer: String?,
    val allDay: Boolean,
    val dtStartMs: Long,
    val dtEndMs: Long,
    /** RFC 5545 duration string used instead of DTEND when [rrule] is non-null (Android requirement). */
    val rfcDuration: String?,
    val rrule: String?,
    val eventTimezone: String,
    val availabilityFree: Boolean,
    val reminderMinutes: List<Int>,
    val invitees: List<RemoteCalendarInvitee>,
)

/**
 * A locally created, edited, or deleted row read from Android CalendarContract.Events
 * (`DIRTY = 1` or `DELETED = 1`) awaiting push to iCloud calendarws.
 */
data class LocalDirtyEvent(
    val localEventId: Long,
    val localCalendarId: Long,
    val collectionGuid: String,
    val collectionReadOnly: Boolean,
    val syncId: String,
    val guid: String,
    val etag: String,
    val deleted: Boolean,
    val title: String,
    val location: String,
    val description: String,
    val allDay: Boolean,
    val dtStartMs: Long,
    val dtEndMs: Long,
    val rfcDuration: String,
    val rrule: String,
    val eventTimezone: String,
    val availabilityFree: Boolean,
    val reminderMinutes: List<Int>,
)

sealed interface CalendarSyncOutcome {
    data class Success(
        val collectionsCount: Int,
        val totalEvents: Int,
        val eventsInserted: Int,
        val eventsUpdated: Int,
        val eventsDeleted: Int,
        val eventsPushed: Int = 0,
        val skippedUnchanged: Boolean = false,
    ) : CalendarSyncOutcome

    data class AuthError(val message: String) : CalendarSyncOutcome
    data object PermissionMissing : CalendarSyncOutcome
    data class Error(val message: String) : CalendarSyncOutcome
}

data class CalendarSyncUiState(
    val isSyncing: Boolean = false,
    val lastSyncTimeMs: Long = 0L,
    val syncedCalendarsCount: Int = 0,
    val syncedEventsCount: Int = 0,
    val accountName: String = "",
    val lastError: String? = null,
)
