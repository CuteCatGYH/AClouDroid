package app.acloudroid.qwq.feature.calendar

import app.acloudroid.qwq.feature.calendar.data.CalendarDateParts
import app.acloudroid.qwq.feature.calendar.data.CalendarEventMapper
import app.acloudroid.qwq.feature.calendar.data.LocalDirtyEvent
import app.acloudroid.qwq.feature.calendar.data.RemoteCalendarAlarm
import app.acloudroid.qwq.feature.calendar.data.RemoteCalendarAttachment
import app.acloudroid.qwq.feature.calendar.data.RemoteCalendarEvent
import app.acloudroid.qwq.feature.calendar.data.RemoteCalendarInvitee
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class CalendarEventMapperTest {

    @Test
    fun `single-day all-day event converts inclusive iCloud range to UTC exclusive Android range`() {
        val ev = RemoteCalendarEvent(
            syncKey = "ALLDAY-1",
            guid = "ALLDAY-1",
            pGuid = "CAL-1",
            etag = "mxfsw90f",
            title = "AllDay Probe",
            location = "Room 101",
            description = "Desc",
            url = "https://example.com",
            organizer = "",
            allDay = true,
            timezone = "",
            startDateTzOffset = "08:00",
            durationMinutes = 0,
            start = CalendarDateParts(2026, 12, 20, 0, 0),
            end = CalendarDateParts(2026, 12, 20, 0, 0),
            readOnly = false,
            transparent = false,
            recurrenceMaster = false,
            recurrenceException = false,
            rrule = "",
            hasAttachments = false,
            alarms = emptyList(),
            invitees = emptyList(),
            attachments = emptyList(),
        )

        val mapped = CalendarEventMapper.mapEvent(ev, ZoneId.of("Asia/Shanghai"))
        assertTrue(mapped.allDay)
        assertEquals("UTC", mapped.eventTimezone)
        assertEquals(
            LocalDate.of(2026, 12, 20).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            mapped.dtStartMs,
        )
        assertEquals(
            LocalDate.of(2026, 12, 21).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            mapped.dtEndMs,
        )
        assertEquals("Desc\n\n--- iCloud 链接 ---\nhttps://example.com", mapped.description)
        assertEquals("Desc", CalendarEventMapper.stripReadOnlySyntheticBlocks(mapped.description!!))
    }

    @Test
    fun `multi-day all-day event adds one day to inclusive endDate and attaches summary`() {
        val ev = RemoteCalendarEvent(
            syncKey = "ALLDAY-MULTI",
            guid = "ALLDAY-MULTI",
            pGuid = "CAL-1",
            etag = "mxfsxffd",
            title = "Trip",
            location = "",
            description = "Notes",
            url = "",
            organizer = "owner@icloud.com",
            allDay = true,
            timezone = "",
            startDateTzOffset = "08:00",
            durationMinutes = 2880,
            start = CalendarDateParts(2026, 12, 20, 0, 0),
            end = CalendarDateParts(2026, 12, 22, 0, 0),
            readOnly = false,
            transparent = true,
            recurrenceMaster = false,
            recurrenceException = false,
            rrule = "",
            hasAttachments = true,
            alarms = emptyList(),
            invitees = listOf(
                RemoteCalendarInvitee("g1", "guest@icloud.com", "莫华泽", "", "NEEDS-ACTION", false, false)
            ),
            attachments = listOf(
                RemoteCalendarAttachment("a1", "shot.heic", 386976L, "image/heic", "https://example.com/a")
            ),
        )

        val mapped = CalendarEventMapper.mapEvent(ev, ZoneId.of("Asia/Shanghai"))
        assertEquals(
            LocalDate.of(2026, 12, 23).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            mapped.dtEndMs,
        )
        assertTrue(mapped.description!!.contains("📎 shot.heic (377 KB)"))
        assertEquals("Notes", CalendarEventMapper.stripReadOnlySyntheticBlocks(mapped.description!!))
        assertEquals("owner@icloud.com", mapped.organizer)
        assertEquals(1, mapped.invitees.size)
    }

    @Test
    fun `recurring master produces RRULE and RFC DURATION`() {
        val ev = RemoteCalendarEvent(
            syncKey = "REC-1",
            guid = "REC-1",
            pGuid = "CAL-1",
            etag = "e1",
            title = "Weekly",
            location = "",
            description = "",
            url = "",
            organizer = "",
            allDay = false,
            timezone = "Asia/Shanghai",
            startDateTzOffset = "08:00",
            durationMinutes = 60,
            start = CalendarDateParts(2026, 12, 15, 10, 0),
            end = CalendarDateParts(2026, 12, 15, 11, 0),
            readOnly = false,
            transparent = false,
            recurrenceMaster = true,
            recurrenceException = false,
            rrule = "FREQ=WEEKLY;COUNT=3",
            hasAttachments = false,
            alarms = listOf(
                RemoteCalendarAlarm("a1", false, "message", 60, false),
                RemoteCalendarAlarm("a2", false, "message", 0, false),
                RemoteCalendarAlarm("a3", false, "message", 60, false),
                RemoteCalendarAlarm("a4", true, "message", 15, false),
                RemoteCalendarAlarm("a5", false, "message", 10, true),
            ),
            invitees = emptyList(),
            attachments = emptyList(),
        )

        val mapped = CalendarEventMapper.mapEvent(ev, ZoneId.of("UTC"))
        assertEquals("FREQ=WEEKLY;COUNT=3", mapped.rrule)
        assertEquals("PT3600S", mapped.rfcDuration)
        assertEquals(listOf(0, 60), mapped.reminderMinutes)
    }

    @Test
    fun `uplink buildUpsertRequestJson reverses Android all-day exclusive range and strips attachment block`() {
        val startMs = LocalDate.of(2026, 12, 20).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val endMs = LocalDate.of(2026, 12, 23).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dirty = LocalDirtyEvent(
            localEventId = 10L,
            localCalendarId = 2L,
            collectionGuid = "CAL-1",
            collectionReadOnly = false,
            syncId = "EV-1",
            guid = "EV-1",
            etag = "et1",
            deleted = false,
            title = "Edited Trip",
            location = "Qingdao",
            description = "Real note\n\n--- iCloud 链接 ---\nGoogle.com\n\n--- iCloud 附件 ---\n📎 shot.heic (377 KB)",
            allDay = true,
            dtStartMs = startMs,
            dtEndMs = endMs,
            rfcDuration = "",
            rrule = "",
            eventTimezone = "UTC",
            availabilityFree = true,
            reminderMinutes = listOf(30),
        )

        val req = JSONObject(CalendarEventMapper.buildUpsertRequestJson(dirty, ZoneId.of("Asia/Shanghai"), "zh-cn"))
        assertEquals("CAL-1", req.getString("pGuid"))
        assertEquals("Real note", req.getString("description"))
        assertEquals(20, req.getJSONObject("start").getInt("day"))
        // Exclusive Dec 23 -> Inclusive Dec 22
        assertEquals(22, req.getJSONObject("end").getInt("day"))
        assertEquals(2880, req.getInt("duration"))
        assertEquals(30, req.getJSONArray("reminderMinutes").getInt(0))
    }

    @Test
    fun `uplink buildUpsertRequestJson resolves DTEND from RFC DURATION for recurring event`() {
        val startMs = Instant.parse("2026-12-16T06:00:00Z").toEpochMilli() // 14:00 Asia/Shanghai
        val dirty = LocalDirtyEvent(
            localEventId = 11L,
            localCalendarId = 2L,
            collectionGuid = "CAL-1",
            collectionReadOnly = false,
            syncId = "",
            guid = "",
            etag = "",
            deleted = false,
            title = "Recurring Standup",
            location = "",
            description = "",
            allDay = false,
            dtStartMs = startMs,
            dtEndMs = 0L,
            rfcDuration = "PT3600S",
            rrule = "FREQ=WEEKLY;COUNT=4",
            eventTimezone = "Asia/Shanghai",
            availabilityFree = false,
            reminderMinutes = listOf(15),
        )
        val req = JSONObject(CalendarEventMapper.buildUpsertRequestJson(dirty, ZoneId.of("Asia/Shanghai"), "zh-cn"))
        assertEquals(14, req.getJSONObject("start").getInt("hour"))
        assertEquals(15, req.getJSONObject("end").getInt("hour"))
        assertEquals(60, req.getInt("duration"))
        assertEquals("FREQ=WEEKLY;COUNT=4", req.getString("rrule"))
    }

    @Test
    fun `parseCalendarColor forces opaque alpha and handles invalid input`() {
        assertEquals(0xFFFF9500.toInt(), CalendarEventMapper.parseCalendarColor("#ff9500"))
        assertEquals(0xFFCC73E1.toInt(), CalendarEventMapper.parseCalendarColor("#00cc73e1"))
        assertEquals(CalendarEventMapper.DEFAULT_CALENDAR_COLOR, CalendarEventMapper.parseCalendarColor("invalid"))
        assertEquals(CalendarEventMapper.DEFAULT_CALENDAR_COLOR, CalendarEventMapper.parseCalendarColor(null))
    }

    @Test
    fun `parseEventsJson decodes invitees, attachments, and rrule`() {
        val evJson = """
            {"success":true,"events":[
                {
                    "syncKey":"EV1","guid":"EV1","pGuid":"G1","etag":"et1","title":"测试",
                    "organizer":"owner@icloud.com","allDay":false,"tz":"Asia/Shanghai","duration":60,
                    "rrule":"FREQ=DAILY;COUNT=2",
                    "start":{"year":2026,"month":12,"day":9,"hour":15,"minute":0},
                    "end":{"year":2026,"month":12,"day":9,"hour":16,"minute":0},
                    "alarms":[{"guid":"a1","offsetMinutes":15,"isAfterStart":false}],
                    "invitees":[{"guid":"i1","email":"guest@icloud.com","commonName":"莫华泽","status":"NEEDS-ACTION","isOrganizer":false}],
                    "attachments":[{"id":"att1","name":"shot.heic","size":386976,"type":"image/heic"}]
                }
            ]}
        """.trimIndent()
        val evs = CalendarEventMapper.parseEventsJson(evJson)
        assertEquals(1, evs.size)
        assertEquals("莫华泽", evs[0].invitees[0].commonName)
        assertEquals("shot.heic", evs[0].attachments[0].name)
        assertEquals("FREQ=DAILY;COUNT=2", evs[0].rrule)
    }
}
