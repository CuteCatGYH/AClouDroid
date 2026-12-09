package app.acloudroid.qwq.feature.calendar.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.provider.CalendarContract
import android.util.Log

/**
 * Bidirectional Android [CalendarContract] sync adapter writer/reader:
 * - Downlink: reconciles Calendars (`CAL_ACCESS_OWNER` for writable personal calendars, `CAL_ACCESS_READ`
 *   for read-only/subscribed calendars), Events (with native `RRULE` + `DURATION` for recurring
 *   masters and UTC exclusive ranges for all-day events), Reminders, and Attendees.
 * - Uplink: queries locally created/modified (`DIRTY = 1`) and deleted (`DELETED = 1`) rows so
 *   [CalendarSyncRepository] can push them to iCloud and clear dirty flags with server etags.
 */
class CalendarProviderWriter(
    private val contentResolver: ContentResolver,
) {
    data class LocalCalendarRow(
        val id: Long,
        val syncId: String,
        val displayName: String,
        val color: Int,
        val ctag: String,
        val etag: String,
        val accessLevel: Int,
    )

    data class LocalEventRow(
        val id: Long,
        val syncId: String,
        val etag: String,
        val dirty: Boolean,
    )

    data class CollectionSyncResult(
        val guidToLocalCalendarId: Map<String, Long>,
        val anyCollectionChanged: Boolean,
    )

    data class EventsSyncStats(
        val inserted: Int,
        val updated: Int,
        val deleted: Int,
        val totalRemoteEvents: Int,
    )

    // -------------------------------------------------------------------------
    // Uplink: Read Local Pending Mutations & Mark Clean
    // -------------------------------------------------------------------------

    fun queryPendingLocalMutations(
        accountName: String,
        accountType: String,
    ): List<LocalDirtyEvent> {
        val localCalendars = queryLocalCalendars(accountName, accountType)
        if (localCalendars.isEmpty()) return emptyList()

        val result = ArrayList<LocalDirtyEvent>()
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events._SYNC_ID,
            CalendarContract.Events.SYNC_DATA1, // etag
            CalendarContract.Events.SYNC_DATA2, // raw guid
            CalendarContract.Events.DELETED,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.DURATION,
            CalendarContract.Events.RRULE,
            CalendarContract.Events.EVENT_TIMEZONE,
            CalendarContract.Events.AVAILABILITY,
        )

        for (cal in localCalendars) {
            val isReadOnly = cal.accessLevel < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
            contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                "${CalendarContract.Events.CALENDAR_ID} = ? AND (${CalendarContract.Events.DIRTY} = 1 OR ${CalendarContract.Events.DELETED} = 1)",
                arrayOf(cal.id.toString()),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val eventId = c.getLong(0)
                    val syncId = c.getString(1).orEmpty()
                    val etag = c.getString(2).orEmpty()
                    val rawGuid = c.getString(3).orEmpty().ifBlank {
                        syncId.substringBefore('#')
                    }
                    val deleted = c.getInt(4) != 0
                    val reminders = if (deleted) emptyList() else queryRemindersForEvent(eventId)
                    result.add(
                        LocalDirtyEvent(
                            localEventId = eventId,
                            localCalendarId = cal.id,
                            collectionGuid = cal.syncId,
                            collectionReadOnly = isReadOnly,
                            syncId = syncId,
                            guid = rawGuid,
                            etag = etag,
                            deleted = deleted,
                            title = c.getString(5).orEmpty(),
                            location = c.getString(6).orEmpty(),
                            description = c.getString(7).orEmpty(),
                            allDay = c.getInt(8) != 0,
                            dtStartMs = c.getLong(9),
                            dtEndMs = if (c.isNull(10)) 0L else c.getLong(10),
                            rfcDuration = c.getString(11).orEmpty(),
                            rrule = c.getString(12).orEmpty(),
                            eventTimezone = c.getString(13).orEmpty(),
                            availabilityFree = c.getInt(14) == CalendarContract.Events.AVAILABILITY_FREE,
                            reminderMinutes = reminders,
                        )
                    )
                }
            }
        }
        return result
    }

    fun hasPendingLocalMutations(accountName: String, accountType: String): Boolean =
        queryPendingLocalMutations(accountName, accountType).isNotEmpty()

    fun markEventSynced(
        accountName: String,
        accountType: String,
        localEventId: Long,
        syncKey: String,
        guid: String,
        etag: String,
    ) {
        val eventsUri = asSyncAdapterUri(CalendarContract.Events.CONTENT_URI, accountName, accountType)
        val updUri = ContentUris.withAppendedId(eventsUri, localEventId)
        val values = ContentValues().apply {
            put(CalendarContract.Events._SYNC_ID, syncKey)
            put(CalendarContract.Events.SYNC_DATA1, etag)
            put(CalendarContract.Events.SYNC_DATA2, guid)
            put(CalendarContract.Events.DIRTY, 0)
        }
        contentResolver.update(updUri, values, null, null)
    }

    fun purgeDeletedEventRow(
        accountName: String,
        accountType: String,
        localEventId: Long,
    ) {
        val eventsUri = asSyncAdapterUri(CalendarContract.Events.CONTENT_URI, accountName, accountType)
        val delUri = ContentUris.withAppendedId(eventsUri, localEventId)
        contentResolver.delete(delUri, null, null)
    }

    // -------------------------------------------------------------------------
    // Downlink: Reconcile Collections, Events, Reminders, Attendees
    // -------------------------------------------------------------------------

    fun syncCollections(
        accountName: String,
        accountType: String,
        remoteCollections: List<RemoteCalendarCollection>,
    ): CollectionSyncResult {
        val localByGuid = queryLocalCalendars(accountName, accountType).associateBy { it.syncId }
        val activeRemote = remoteCollections.filter { it.enabled }
        val remoteGuids = activeRemote.map { it.guid }.toSet()

        val guidToLocalId = LinkedHashMap<String, Long>(activeRemote.size)
        var anyChanged = false

        for ((localGuid, row) in localByGuid) {
            if (localGuid !in remoteGuids) {
                val delUri = ContentUris.withAppendedId(
                    asSyncAdapterUri(CalendarContract.Calendars.CONTENT_URI, accountName, accountType),
                    row.id,
                )
                contentResolver.delete(delUri, null, null)
                anyChanged = true
                Log.i(TAG, "Deleted removed iCloud calendar id=${row.id} guid=$localGuid")
            }
        }

        val calendarsUri = asSyncAdapterUri(CalendarContract.Calendars.CONTENT_URI, accountName, accountType)

        for (col in activeRemote) {
            val argbColor = CalendarEventMapper.parseCalendarColor(col.colorHex)
            val accessLevel = if (col.readOnly) {
                CalendarContract.Calendars.CAL_ACCESS_READ
            } else {
                CalendarContract.Calendars.CAL_ACCESS_OWNER
            }
            val existing = localByGuid[col.guid]

            if (existing == null) {
                val values = ContentValues().apply {
                    put(CalendarContract.Calendars.ACCOUNT_NAME, accountName)
                    put(CalendarContract.Calendars.ACCOUNT_TYPE, accountType)
                    put(CalendarContract.Calendars.OWNER_ACCOUNT, accountName)
                    put(CalendarContract.Calendars.NAME, col.guid)
                    put(CalendarContract.Calendars._SYNC_ID, col.guid)
                    put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, col.title)
                    put(CalendarContract.Calendars.CALENDAR_COLOR, argbColor)
                    put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, accessLevel)
                    put(CalendarContract.Calendars.VISIBLE, 1)
                    put(CalendarContract.Calendars.SYNC_EVENTS, 1)
                    put(
                        CalendarContract.Calendars.ALLOWED_REMINDERS,
                        "${CalendarContract.Reminders.METHOD_DEFAULT},${CalendarContract.Reminders.METHOD_ALERT}",
                    )
                    put(
                        CalendarContract.Calendars.ALLOWED_AVAILABILITY,
                        "${CalendarContract.Events.AVAILABILITY_BUSY},${CalendarContract.Events.AVAILABILITY_FREE}",
                    )
                    put(
                        CalendarContract.Calendars.ALLOWED_ATTENDEE_TYPES,
                        "${CalendarContract.Attendees.TYPE_NONE},${CalendarContract.Attendees.TYPE_REQUIRED},${CalendarContract.Attendees.TYPE_OPTIONAL}",
                    )
                    // Avoid CAL_SYNC1: AOSP CalendarProvider treats CAL_SYNC1 as a legacy Google
                    // feed URL and enqueues a spurious FEED sync job per calendar whenever it changes.
                    put(CalendarContract.Calendars.CAL_SYNC2, col.ctag)
                    put(CalendarContract.Calendars.CAL_SYNC3, col.etag)
                }
                val insertedUri = contentResolver.insert(calendarsUri, values)
                val newId = insertedUri?.let { ContentUris.parseId(it) } ?: -1L
                if (newId > 0L) {
                    guidToLocalId[col.guid] = newId
                    anyChanged = true
                    Log.i(TAG, "Inserted calendar id=$newId guid=${col.guid} title=${col.title} access=$accessLevel")
                }
            } else {
                guidToLocalId[col.guid] = existing.id
                val ctagChanged = col.ctag.isNotBlank() && col.ctag != existing.ctag
                val metaChanged = existing.displayName != col.title ||
                    existing.color != argbColor ||
                    existing.etag != col.etag ||
                    existing.accessLevel != accessLevel
                if (ctagChanged || metaChanged) {
                    val values = ContentValues().apply {
                        put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, col.title)
                        put(CalendarContract.Calendars.CALENDAR_COLOR, argbColor)
                        put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, accessLevel)
                        put(
                            CalendarContract.Calendars.ALLOWED_ATTENDEE_TYPES,
                            "${CalendarContract.Attendees.TYPE_NONE},${CalendarContract.Attendees.TYPE_REQUIRED},${CalendarContract.Attendees.TYPE_OPTIONAL}",
                        )
                        put(CalendarContract.Calendars.CAL_SYNC2, col.ctag)
                        put(CalendarContract.Calendars.CAL_SYNC3, col.etag)
                    }
                    val updUri = ContentUris.withAppendedId(calendarsUri, existing.id)
                    contentResolver.update(updUri, values, null, null)
                    if (ctagChanged) anyChanged = true
                }
            }
        }

        return CollectionSyncResult(
            guidToLocalCalendarId = guidToLocalId,
            anyCollectionChanged = anyChanged,
        )
    }

    /**
     * Queries current `(syncId -> etag)` map for all synced events of this account so the
     * repository knows which events changed and need `/ca/eventdetail` enrichment.
     */
    fun queryExistingEventEtags(accountName: String, accountType: String): Map<String, String> {
        val cals = queryLocalCalendars(accountName, accountType)
        val out = HashMap<String, String>()
        for (c in cals) {
            for (row in queryLocalEventsForCalendar(c.id)) {
                out[row.syncId] = row.etag
            }
        }
        return out
    }

    fun syncEvents(
        accountName: String,
        accountType: String,
        guidToLocalCalendarId: Map<String, Long>,
        remoteEvents: List<MappedCalendarEvent>,
        forceUpdateAll: Boolean = false,
    ): EventsSyncStats {
        val eventsUri = asSyncAdapterUri(CalendarContract.Events.CONTENT_URI, accountName, accountType)
        val remindersUri = asSyncAdapterUri(CalendarContract.Reminders.CONTENT_URI, accountName, accountType)
        val attendeesUri = asSyncAdapterUri(CalendarContract.Attendees.CONTENT_URI, accountName, accountType)

        val remoteByCalendarId = HashMap<Long, MutableList<MappedCalendarEvent>>()
        for (ev in remoteEvents) {
            val localCalId = guidToLocalCalendarId[ev.collectionGuid] ?: continue
            remoteByCalendarId.getOrPut(localCalId) { ArrayList() }.add(ev)
        }

        var inserted = 0
        var updated = 0
        var deleted = 0

        for (localCalId in guidToLocalCalendarId.values) {
            val localBySyncId = queryLocalEventsForCalendar(localCalId).associateBy { it.syncId }
            val desiredEvents = remoteByCalendarId[localCalId].orEmpty()
            val desiredSyncIds = desiredEvents.map { it.syncKey }.toSet()

            // 1. Delete local clean events removed from iCloud (never delete un-pushed DIRTY rows).
            for ((syncId, localRow) in localBySyncId) {
                if (syncId !in desiredSyncIds && !localRow.dirty) {
                    val delUri = ContentUris.withAppendedId(eventsUri, localRow.id)
                    contentResolver.delete(delUri, null, null)
                    deleted++
                }
            }

            // 2. Insert new or update changed clean events.
            for (ev in desiredEvents) {
                val existing = localBySyncId[ev.syncKey]
                if (existing == null) {
                    val values = buildEventValues(localCalId, ev)
                    val newUri = contentResolver.insert(eventsUri, values)
                    val eventId = newUri?.let { ContentUris.parseId(it) } ?: -1L
                    if (eventId > 0L) {
                        replaceEventReminders(remindersUri, eventId, ev.reminderMinutes)
                        replaceEventAttendees(attendeesUri, eventId, ev.invitees)
                        inserted++
                    }
                } else if (!existing.dirty) {
                    val etagChanged = forceUpdateAll || ev.etag.isBlank() || existing.etag != ev.etag
                    if (etagChanged) {
                        val values = buildEventValues(localCalId, ev)
                        val updUri = ContentUris.withAppendedId(eventsUri, existing.id)
                        contentResolver.update(updUri, values, null, null)
                        replaceEventReminders(remindersUri, existing.id, ev.reminderMinutes)
                        replaceEventAttendees(attendeesUri, existing.id, ev.invitees)
                        updated++
                    }
                }
            }
        }

        return EventsSyncStats(
            inserted = inserted,
            updated = updated,
            deleted = deleted,
            totalRemoteEvents = remoteEvents.count { it.collectionGuid in guidToLocalCalendarId },
        )
    }

    fun countSyncedCalendarsAndEvents(accountName: String, accountType: String): Pair<Int, Int> {
        val cals = queryLocalCalendars(accountName, accountType)
        var totalEvents = 0
        for (c in cals) {
            totalEvents += queryLocalEventsForCalendar(c.id).size
        }
        return cals.size to totalEvents
    }

    private fun buildEventValues(localCalendarId: Long, ev: MappedCalendarEvent): ContentValues =
        ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, localCalendarId)
            put(CalendarContract.Events._SYNC_ID, ev.syncKey)
            put(CalendarContract.Events.SYNC_DATA1, ev.etag)
            put(CalendarContract.Events.SYNC_DATA2, ev.guid)
            put(CalendarContract.Events.TITLE, ev.title)
            put(CalendarContract.Events.EVENT_LOCATION, ev.location ?: "")
            put(CalendarContract.Events.DESCRIPTION, ev.description ?: "")
            if (!ev.organizer.isNullOrBlank()) {
                put(CalendarContract.Events.ORGANIZER, ev.organizer)
            }
            put(CalendarContract.Events.ALL_DAY, if (ev.allDay) 1 else 0)
            put(CalendarContract.Events.DTSTART, ev.dtStartMs)
            if (!ev.rrule.isNullOrBlank() && !ev.rfcDuration.isNullOrBlank()) {
                // Android CalendarContract requires RRULE events to use DURATION with null DTEND.
                putNull(CalendarContract.Events.DTEND)
                put(CalendarContract.Events.DURATION, ev.rfcDuration)
                put(CalendarContract.Events.RRULE, ev.rrule)
            } else {
                put(CalendarContract.Events.DTEND, ev.dtEndMs)
                putNull(CalendarContract.Events.DURATION)
                putNull(CalendarContract.Events.RRULE)
            }
            put(CalendarContract.Events.EVENT_TIMEZONE, ev.eventTimezone)
            put(CalendarContract.Events.EVENT_END_TIMEZONE, ev.eventTimezone)
            put(
                CalendarContract.Events.AVAILABILITY,
                if (ev.availabilityFree) CalendarContract.Events.AVAILABILITY_FREE
                else CalendarContract.Events.AVAILABILITY_BUSY,
            )
            put(CalendarContract.Events.HAS_ALARM, if (ev.reminderMinutes.isNotEmpty()) 1 else 0)
            put(CalendarContract.Events.HAS_ATTENDEE_DATA, if (ev.invitees.isNotEmpty()) 1 else 0)
            put(CalendarContract.Events.DIRTY, 0)
        }

    private fun replaceEventReminders(remindersUri: Uri, eventId: Long, reminderMinutes: List<Int>) {
        contentResolver.delete(
            remindersUri,
            "${CalendarContract.Reminders.EVENT_ID} = ?",
            arrayOf(eventId.toString()),
        )
        for (mins in reminderMinutes) {
            val rv = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, mins)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            }
            contentResolver.insert(remindersUri, rv)
        }
    }

    private fun replaceEventAttendees(
        attendeesUri: Uri,
        eventId: Long,
        invitees: List<RemoteCalendarInvitee>,
    ) {
        contentResolver.delete(
            attendeesUri,
            "${CalendarContract.Attendees.EVENT_ID} = ?",
            arrayOf(eventId.toString()),
        )
        for (inv in invitees) {
            val av = ContentValues().apply {
                put(CalendarContract.Attendees.EVENT_ID, eventId)
                put(CalendarContract.Attendees.ATTENDEE_NAME, inv.commonName.ifBlank { inv.email })
                put(CalendarContract.Attendees.ATTENDEE_EMAIL, inv.email)
                put(
                    CalendarContract.Attendees.ATTENDEE_RELATIONSHIP,
                    if (inv.isOrganizer) CalendarContract.Attendees.RELATIONSHIP_ORGANIZER
                    else CalendarContract.Attendees.RELATIONSHIP_ATTENDEE,
                )
                put(CalendarContract.Attendees.ATTENDEE_TYPE, CalendarContract.Attendees.TYPE_REQUIRED)
                put(
                    CalendarContract.Attendees.ATTENDEE_STATUS,
                    when (inv.status.uppercase()) {
                        "ACCEPTED" -> CalendarContract.Attendees.ATTENDEE_STATUS_ACCEPTED
                        "DECLINED" -> CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED
                        "TENTATIVE" -> CalendarContract.Attendees.ATTENDEE_STATUS_TENTATIVE
                        "NEEDS-ACTION" -> CalendarContract.Attendees.ATTENDEE_STATUS_INVITED
                        else -> CalendarContract.Attendees.ATTENDEE_STATUS_NONE
                    },
                )
            }
            contentResolver.insert(attendeesUri, av)
        }
    }

    private fun queryRemindersForEvent(eventId: Long): List<Int> {
        val out = ArrayList<Int>()
        contentResolver.query(
            CalendarContract.Reminders.CONTENT_URI,
            arrayOf(CalendarContract.Reminders.MINUTES),
            "${CalendarContract.Reminders.EVENT_ID} = ?",
            arrayOf(eventId.toString()),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val m = c.getInt(0)
                if (m >= 0) out.add(m)
            }
        }
        return out.distinct().sorted()
    }

    private fun queryLocalCalendars(accountName: String, accountType: String): List<LocalCalendarRow> {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars._SYNC_ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR,
            CalendarContract.Calendars.CAL_SYNC2,
            CalendarContract.Calendars.CAL_SYNC3,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        val out = ArrayList<LocalCalendarRow>()
        contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            "${CalendarContract.Calendars.ACCOUNT_NAME} = ? AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = ?",
            arrayOf(accountName, accountType),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val syncId = cursor.getString(1) ?: ""
                if (syncId.isBlank()) continue
                out.add(
                    LocalCalendarRow(
                        id = id,
                        syncId = syncId,
                        displayName = cursor.getString(2) ?: "",
                        color = cursor.getInt(3),
                        ctag = cursor.getString(4) ?: "",
                        etag = cursor.getString(5) ?: "",
                        accessLevel = cursor.getInt(6),
                    )
                )
            }
        }
        return out
    }

    private fun queryLocalEventsForCalendar(localCalendarId: Long): List<LocalEventRow> {
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events._SYNC_ID,
            CalendarContract.Events.SYNC_DATA1,
            CalendarContract.Events.DIRTY,
        )
        val out = ArrayList<LocalEventRow>()
        contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            projection,
            "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DELETED} = 0",
            arrayOf(localCalendarId.toString()),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val syncId = cursor.getString(1) ?: ""
                if (syncId.isBlank()) continue
                out.add(
                    LocalEventRow(
                        id = id,
                        syncId = syncId,
                        etag = cursor.getString(2) ?: "",
                        dirty = cursor.getInt(3) != 0,
                    )
                )
            }
        }
        return out
    }

    /**
     * Deletes all calendars (and cascades their events/reminders/attendees) belonging to the given
     * unified system account. Used when Calendar sync is turned off while Contacts sync stays ON.
     */
    fun deleteAllCalendarsForAccount(accountName: String, accountType: String): Int {
        val uri = asSyncAdapterUri(CalendarContract.Calendars.CONTENT_URI, accountName, accountType)
        return runCatching {
            contentResolver.delete(
                uri,
                "${CalendarContract.Calendars.ACCOUNT_NAME} = ? AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = ?",
                arrayOf(accountName, accountType),
            )
        }.onFailure {
            Log.w(TAG, "deleteAllCalendarsForAccount failed: ${it.message}")
        }.getOrDefault(0)
    }

    companion object {
        private const val TAG = "CalendarProviderWriter"

        fun asSyncAdapterUri(uri: Uri, accountName: String, accountType: String): Uri =
            uri.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, accountName)
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, accountType)
                .build()
    }
}
