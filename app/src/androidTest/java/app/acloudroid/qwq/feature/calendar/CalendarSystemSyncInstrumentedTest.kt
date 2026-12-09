package app.acloudroid.qwq.feature.calendar

import android.content.ContentUris
import android.content.ContentValues
import android.provider.CalendarContract
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager
import app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome
import com.getup.icloudcore.Icloudcore
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/**
 * End-to-end instrumented verification of C1 + C2 bidirectional iCloud Calendar sync:
 * - Downlink: Calendars (`CAL_ACCESS_OWNER`), Events, Reminders, Attendees, Attachment summaries.
 * - Uplink: Local create -> edit -> delete via standard non-SyncAdapter CalendarContract URIs
 *   (identical to Samsung Calendar / Xiaomi Calendar / Google Calendar) verified against iCloud.
 */
@RunWith(AndroidJUnit4::class)
class CalendarSystemSyncInstrumentedTest {

    private val tag = "CalendarSyncE2E"

    @Test
    fun syncRealICloudCalendarsIntoSystemProvider() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as IClouDroidApp
        assumeTrue("Device must have an active signed-in session", app.container.sessionManager.isLoggedIn())
        assumeTrue(
            "READ_CALENDAR / WRITE_CALENDAR must be granted",
            ICloudCalendarAccountManager.hasCalendarPermissions(context)
        )

        val settings = app.container.appSettings
        val repo = app.container.calendarSyncRepository
        settings.setCalendarSyncRangeMonths(36, 60)

        // 1. Full downlink sync
        val first = repo.setEnabled(true)
        Log.i(tag, "First sync outcome: $first")
        assertTrue("Expected Success, got $first", first is CalendarSyncOutcome.Success)
        val firstOk = first as CalendarSyncOutcome.Success
        assertTrue("Expected at least 1 synced calendar", firstOk.collectionsCount >= 1)

        val acct = ICloudCalendarAccountManager.getActiveAccount(context)
        assertNotNull("Android system calendar account should exist", acct)

        // Verify writable calendars have CAL_ACCESS_OWNER (700)
        var writableCalId = -1L
        var writableCalGuid = ""
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars._SYNC_ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            ),
            "${CalendarContract.Calendars.ACCOUNT_NAME} = ? AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = ?",
            arrayOf(acct!!.name, acct.type),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val guid = c.getString(1).orEmpty()
                val name = c.getString(2).orEmpty()
                val access = c.getInt(3)
                Log.i(tag, "Calendar id=$id name=$name access=$access")
                if (access == CalendarContract.Calendars.CAL_ACCESS_OWNER && writableCalId < 0) {
                    writableCalId = id
                    writableCalGuid = guid
                }
            }
        }
        assertTrue("Expected at least one CAL_ACCESS_OWNER calendar", writableCalId > 0L)

        // Check Attendees & Attachments on existing synced events (e.g. Mac '测试' event)
        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.TITLE,
                CalendarContract.Events.DESCRIPTION,
                CalendarContract.Events.HAS_ATTENDEE_DATA,
            ),
            "${CalendarContract.Events.ACCOUNT_NAME} = ? AND ${CalendarContract.Events.ACCOUNT_TYPE} = ? AND ${CalendarContract.Events.DELETED} = 0",
            arrayOf(acct.name, acct.type),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val title = c.getString(1).orEmpty()
                val desc = c.getString(2).orEmpty()
                val hasAtt = c.getInt(3)
                if (hasAtt == 1 || desc.contains("📎")) {
                    val attendees = mutableListOf<String>()
                    context.contentResolver.query(
                        CalendarContract.Attendees.CONTENT_URI,
                        arrayOf(
                            CalendarContract.Attendees.ATTENDEE_NAME,
                            CalendarContract.Attendees.ATTENDEE_EMAIL,
                            CalendarContract.Attendees.ATTENDEE_STATUS,
                        ),
                        "${CalendarContract.Attendees.EVENT_ID} = ?",
                        arrayOf(id.toString()),
                        null,
                    )?.use { ac ->
                        while (ac.moveToNext()) {
                            attendees.add("${ac.getString(0)}<${ac.getString(1)}>(status=${ac.getInt(2)})")
                        }
                    }
                    Log.i(tag, "Enriched Event id=$id title=$title hasAtt=$hasAtt attendees=$attendees descSnippet=${desc.replace("\n", " | ").take(140)}")
                }
            }
        }

        // 2. Verify ctag short-circuit when nothing changed
        val second = repo.syncNow(forceFull = false)
        assertTrue("Expected Success, got $second", second is CalendarSyncOutcome.Success)
        assertTrue("Expected ctag short-circuit", (second as CalendarSyncOutcome.Success).skippedUnchanged)
    }

    @Test
    fun bidirectionalCreateUpdateDeleteRoundTrip() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as IClouDroidApp
        assumeTrue("Device must have an active signed-in session", app.container.sessionManager.isLoggedIn())
        assumeTrue(
            "READ_CALENDAR / WRITE_CALENDAR must be granted",
            ICloudCalendarAccountManager.hasCalendarPermissions(context)
        )

        val repo = app.container.calendarSyncRepository
        val acct = ICloudCalendarAccountManager.getActiveAccount(context)
        assertNotNull("Run downlink sync first to create system account", acct)

        var calId = -1L
        var calGuid = ""
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars._SYNC_ID, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL),
            "${CalendarContract.Calendars.ACCOUNT_NAME} = ? AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = ?",
            arrayOf(acct!!.name, acct.type),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getInt(2) >= CalendarContract.Calendars.CAL_ACCESS_OWNER) {
                    calId = c.getLong(0)
                    calGuid = c.getString(1).orEmpty()
                    break
                }
            }
        }
        assertTrue("Need a writable calendar", calId > 0L && calGuid.isNotBlank())

        // A. Simulate user creating an event in Samsung/Xiaomi/Google Calendar (plain URI -> DIRTY=1)
        val startMs = Instant.parse("2026-12-26T02:00:00Z").toEpochMilli() // 10:00 CST
        val endMs = Instant.parse("2026-12-26T03:00:00Z").toEpochMilli()   // 11:00 CST
        val insertedUri = context.contentResolver.insert(
            CalendarContract.Events.CONTENT_URI,
            ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calId)
                put(CalendarContract.Events.TITLE, "C2 TwoWay AutoTest")
                put(CalendarContract.Events.EVENT_LOCATION, "Test Hall")
                put(CalendarContract.Events.DESCRIPTION, "Created from Android CalendarProvider")
                put(CalendarContract.Events.DTSTART, startMs)
                put(CalendarContract.Events.DTEND, endMs)
                put(CalendarContract.Events.EVENT_TIMEZONE, "Asia/Shanghai")
            }
        )
        assertNotNull("Local insert failed", insertedUri)
        val localEventId = ContentUris.parseId(insertedUri!!)
        context.contentResolver.insert(
            CalendarContract.Reminders.CONTENT_URI,
            ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, localEventId)
                put(CalendarContract.Reminders.MINUTES, 15)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            }
        )

        var remoteGuid = ""
        try {
            // Sync -> should push CREATE to iCloud
            val createSync = repo.syncNow(forceFull = false) as CalendarSyncOutcome.Success
            Log.i(tag, "After CREATE sync: $createSync")
            assertTrue("Expected eventsPushed >= 1 on create, got ${createSync.eventsPushed}", createSync.eventsPushed >= 1)

            // Verify DIRTY cleared and _SYNC_ID populated
            context.contentResolver.query(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, localEventId),
                arrayOf(CalendarContract.Events._SYNC_ID, CalendarContract.Events.SYNC_DATA1, CalendarContract.Events.DIRTY),
                null, null, null,
            )?.use { c ->
                assertTrue(c.moveToFirst())
                remoteGuid = c.getString(0).orEmpty()
                val etag = c.getString(1).orEmpty()
                val dirty = c.getInt(2)
                Log.i(tag, "Post-CREATE local row: guid=$remoteGuid etag=$etag dirty=$dirty")
                assertTrue("Remote guid should be populated", remoteGuid.isNotBlank())
                assertTrue("Server etag should be populated", etag.isNotBlank())
                assertEquals("DIRTY should be cleared to 0", 0, dirty)
            }

            // B. Simulate user editing title in system Calendar app -> DIRTY=1 -> push UPDATE
            context.contentResolver.update(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, localEventId),
                ContentValues().apply { put(CalendarContract.Events.TITLE, "C2 TwoWay EDITED") },
                null, null,
            )
            val editSync = repo.syncNow(forceFull = false) as CalendarSyncOutcome.Success
            Log.i(tag, "After EDIT sync: $editSync")
            assertTrue("Expected eventsPushed >= 1 on edit", editSync.eventsPushed >= 1)

            // Confirm updated title on iCloud server directly
            val serverDetail = JSONObject(Icloudcore.fetchCalendarEventDetail(calGuid, remoteGuid, "Asia/Shanghai", "zh-cn"))
            val serverTitle = serverDetail.optJSONArray("events")?.optJSONObject(0)?.optString("title", "")
            Log.i(tag, "Verified server title after EDIT: $serverTitle")
            assertEquals("C2 TwoWay EDITED", serverTitle)
        } finally {
            // C. Simulate user deleting event in system Calendar app -> DELETED=1 -> push DELETE
            context.contentResolver.delete(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, localEventId),
                null, null,
            )
            val delSync = repo.syncNow(forceFull = false)
            Log.i(tag, "After DELETE sync: $delSync")
            if (delSync is CalendarSyncOutcome.Success) {
                assertTrue("Expected eventsPushed >= 1 on delete", delSync.eventsPushed >= 1)
            }
        }
    }

    /**
     * Hands-off verification (AGENTS §9.1): performs plain CalendarProvider insert/update/delete
     * WITHOUT calling repo.syncNow(), and asserts that the observer/trigger automatically pushes
     * every change to iCloud within seconds.
     */
    @Test
    fun instantAutoSyncWithoutManualTrigger() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as IClouDroidApp
        assumeTrue("Device must have an active signed-in session", app.container.sessionManager.isLoggedIn())
        assumeTrue(
            "READ_CALENDAR / WRITE_CALENDAR must be granted",
            ICloudCalendarAccountManager.hasCalendarPermissions(context)
        )

        val repo = app.container.calendarSyncRepository
        repo.registerLocalChangeObserver()
        val acct = ICloudCalendarAccountManager.getActiveAccount(context)
        assertNotNull("Active system calendar account required", acct)

        var calId = -1L
        var calGuid = ""
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars._SYNC_ID, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL),
            "${CalendarContract.Calendars.ACCOUNT_NAME} = ? AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = ?",
            arrayOf(acct!!.name, acct.type),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getInt(2) >= CalendarContract.Calendars.CAL_ACCESS_OWNER) {
                    calId = c.getLong(0)
                    calGuid = c.getString(1).orEmpty()
                    break
                }
            }
        }
        assertTrue("Need a writable calendar", calId > 0L)

        // 1. Plain insert (NO manual sync call!)
        val t0 = System.currentTimeMillis()
        val insertedUri = context.contentResolver.insert(
            CalendarContract.Events.CONTENT_URI,
            ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calId)
                put(CalendarContract.Events.TITLE, "Instant AutoSync Test")
                put(CalendarContract.Events.DTSTART, Instant.parse("2026-12-28T02:00:00Z").toEpochMilli())
                put(CalendarContract.Events.DTEND, Instant.parse("2026-12-28T03:00:00Z").toEpochMilli())
                put(CalendarContract.Events.EVENT_TIMEZONE, "Asia/Shanghai")
            }
        )!!
        val localEventId = ContentUris.parseId(insertedUri)

        var remoteGuid = ""
        var etag1 = ""
        try {
            // Wait up to 12s for automatic uplink
            val deadline1 = System.currentTimeMillis() + 12_000L
            while (System.currentTimeMillis() < deadline1) {
                context.contentResolver.query(
                    ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, localEventId),
                    arrayOf(CalendarContract.Events._SYNC_ID, CalendarContract.Events.SYNC_DATA1, CalendarContract.Events.DIRTY),
                    null, null, null,
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val g = c.getString(0).orEmpty()
                        val e = c.getString(1).orEmpty()
                        val d = c.getInt(2)
                        if (g.isNotBlank() && e.isNotBlank() && d == 0) {
                            remoteGuid = g
                            etag1 = e
                        }
                    }
                }
                if (remoteGuid.isNotBlank()) break
                kotlinx.coroutines.delay(300L)
            }
            Log.i(tag, "Hands-off CREATE auto-synced in ${System.currentTimeMillis() - t0}ms guid=$remoteGuid etag=$etag1")
            assertTrue("Expected automatic uplink on CREATE without manual trigger", remoteGuid.isNotBlank())

            // 2. Plain update (NO manual sync call!)
            val t1 = System.currentTimeMillis()
            context.contentResolver.update(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, localEventId),
                ContentValues().apply { put(CalendarContract.Events.TITLE, "Instant AutoSync EDITED") },
                null, null,
            )
            var etag2 = ""
            val deadline2 = System.currentTimeMillis() + 12_000L
            while (System.currentTimeMillis() < deadline2) {
                context.contentResolver.query(
                    ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, localEventId),
                    arrayOf(CalendarContract.Events.SYNC_DATA1, CalendarContract.Events.DIRTY),
                    null, null, null,
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val e = c.getString(0).orEmpty()
                        val d = c.getInt(1)
                        if (e.isNotBlank() && e != etag1 && d == 0) {
                            etag2 = e
                        }
                    }
                }
                if (etag2.isNotBlank()) break
                kotlinx.coroutines.delay(300L)
            }
            Log.i(tag, "Hands-off EDIT auto-synced in ${System.currentTimeMillis() - t1}ms etag=$etag1->$etag2")
            assertTrue("Expected automatic uplink on EDIT without manual trigger", etag2.isNotBlank())

            val serverDetail = JSONObject(Icloudcore.fetchCalendarEventDetail(calGuid, remoteGuid, "Asia/Shanghai", "zh-cn"))
            val serverTitle = serverDetail.optJSONArray("events")?.optJSONObject(0)?.optString("title", "")
            assertEquals("Instant AutoSync EDITED", serverTitle)
        } finally {
            // 3. Plain delete (NO manual sync call!) and wait for auto-purge
            val t2 = System.currentTimeMillis()
            context.contentResolver.delete(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, localEventId),
                null, null,
            )
            var purged = false
            val deadline3 = System.currentTimeMillis() + 12_000L
            while (System.currentTimeMillis() < deadline3) {
                var exists = false
                context.contentResolver.query(
                    ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, localEventId),
                    arrayOf(CalendarContract.Events._ID),
                    null, null, null,
                )?.use { c -> exists = c.moveToFirst() }
                if (!exists) {
                    purged = true
                    break
                }
                kotlinx.coroutines.delay(300L)
            }
            Log.i(tag, "Hands-off DELETE auto-synced in ${System.currentTimeMillis() - t2}ms purged=$purged")
            if (!purged) {
                repo.syncNow(forceFull = false)
            }
            assertTrue("Expected automatic uplink & purge on DELETE", purged)
        }
    }
}
