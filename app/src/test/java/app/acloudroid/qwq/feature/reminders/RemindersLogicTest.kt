package app.acloudroid.qwq.feature.reminders

import app.acloudroid.qwq.data.settings.RemindersPriorityAlarmBinding
import app.acloudroid.qwq.feature.reminders.data.RecurrenceCalculator
import app.acloudroid.qwq.feature.reminders.data.ReminderAlarmTimeResolver
import app.acloudroid.qwq.feature.reminders.data.ReminderAlarmTriggerEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderEntity
import app.acloudroid.qwq.feature.reminders.data.RemindersJsonParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RemindersLogicTest {

    @Test
    fun `resolveNextTrigger resolves CloudKit Date trigger with timezone and strong alarm override`() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val nowMs = Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.DECEMBER, 8, 10, 0, 0)
        }.timeInMillis

        val reminder = ReminderEntity(
            recordName = "Reminder/R1",
            uuid = "R1",
            title = "开会",
            completed = false,
            allDay = false,
            dueDate = nowMs + 3_600_000L,
            strongAlarmOverride = ReminderEntity.STRONG_ALARM_ON,
        )
        val trigger = ReminderAlarmTriggerEntity(
            recordName = "AlarmTrigger/T1",
            uuid = "T1",
            alarmRecordName = "Alarm/A1",
            triggerType = "Date",
            year = 2026,
            month = 12,
            day = 8,
            hour = 11,
            minute = 30,
            second = 0,
            timeZone = "Asia/Shanghai",
        )

        val resolved = ReminderAlarmTimeResolver.resolveNextTrigger(
            reminder = reminder,
            dateTrigger = trigger,
            defaultAllDayHour = 9,
            defaultAllDayMinute = 0,
            globalStrongAlarmDefault = false,
            nowMs = nowMs,
            deviceTimeZone = tz,
        )
        assertNotNull(resolved)
        assertTrue(resolved!!.isStrongAlarm)
        assertFalse(resolved.isSnooze)

        val cal = Calendar.getInstance(tz).apply { timeInMillis = resolved.triggerAtMs }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(8, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(11, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(Calendar.MINUTE))
    }

    @Test
    fun `resolveNextTrigger converts Apple AllDay UTC midnight to local default hour`() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val nowMs = Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.DECEMBER, 8, 8, 0, 0)
        }.timeInMillis

        val allDayUtc = ReminderAlarmTimeResolver.allDayUtcMillis(2026, 12, 8)
        val reminder = ReminderEntity(
            recordName = "Reminder/ALLDAY",
            uuid = "ALLDAY",
            title = "交房租",
            completed = false,
            allDay = true,
            dueDate = allDayUtc,
            strongAlarmOverride = ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT,
        )

        val resolved = ReminderAlarmTimeResolver.resolveNextTrigger(
            reminder = reminder,
            dateTrigger = null,
            defaultAllDayHour = 9,
            defaultAllDayMinute = 15,
            globalStrongAlarmDefault = true,
            nowMs = nowMs,
            deviceTimeZone = tz,
        )
        assertNotNull(resolved)
        assertTrue(resolved!!.isStrongAlarm)
        val cal = Calendar.getInstance(tz).apply { timeInMillis = resolved.triggerAtMs }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(8, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(15, cal.get(Calendar.MINUTE))
    }

    @Test
    fun `resolveNextTrigger ignores historical overdue reminders and respects snooze`() {
        val nowMs = 1_796_700_000_000L
        val oldOverdue = ReminderEntity(
            recordName = "Reminder/OLD",
            uuid = "OLD",
            dueDate = nowMs - 2 * 3_600_000L, // 2h ago
        )
        assertNull(
            ReminderAlarmTimeResolver.resolveNextTrigger(
                reminder = oldOverdue,
                dateTrigger = null,
                defaultAllDayHour = 9,
                defaultAllDayMinute = 0,
                globalStrongAlarmDefault = false,
                nowMs = nowMs,
            )
        )

        val snoozed = oldOverdue.copy(snoozedUntilMs = nowMs + 15 * 60_000L)
        val resolved = ReminderAlarmTimeResolver.resolveNextTrigger(
            reminder = snoozed,
            dateTrigger = null,
            defaultAllDayHour = 9,
            defaultAllDayMinute = 0,
            globalStrongAlarmDefault = false,
            nowMs = nowMs,
        )
        assertNotNull(resolved)
        assertTrue(resolved!!.isSnooze)
        assertEquals(nowMs + 15 * 60_000L, resolved.triggerAtMs)
    }

    @Test
    fun `recurrence calculator advances weekly and respects endDate`() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val base = Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.DECEMBER, 8, 9, 0, 0)
        }.timeInMillis

        val next = RecurrenceCalculator.nextOccurrence(
            currentDueDateMs = base,
            allDay = false,
            timeZoneId = "Asia/Shanghai",
            frequency = RecurrenceCalculator.FREQ_WEEKLY,
            interval = 1,
            nowMs = base + 1_000L,
        )
        assertNotNull(next)
        assertEquals(2026, next!!.year)
        assertEquals(12, next.month)
        assertEquals(15, next.day)
        assertEquals(9, next.hour)
        assertEquals(0, next.minute)

        // End date before next occurrence returns null
        val expired = RecurrenceCalculator.nextOccurrence(
            currentDueDateMs = base,
            allDay = false,
            timeZoneId = "Asia/Shanghai",
            frequency = RecurrenceCalculator.FREQ_WEEKLY,
            interval = 1,
            endDateMs = base + 3 * 86_400_000L,
            nowMs = base + 1_000L,
        )
        assertNull(expired)
    }

    @Test
    fun `json parser parses full changes batch cleanly`() {
        val sample = JSONObject(
            """
            {
              "success": true,
              "syncToken": "tok-1",
              "moreComing": false,
              "lists": [{"recordName":"List/L1","uuid":"L1","name":"工作","colorHex":"#FF9500"}],
              "reminders": [{"recordName":"Reminder/R1","uuid":"R1","listRecordName":"List/L1","title":"测试","priority":1,"flagged":true}],
              "alarms": [{"recordName":"Alarm/A1","uuid":"A1","reminderRecordName":"Reminder/R1","triggerId":"T1"}],
              "alarmTriggers": [{"recordName":"AlarmTrigger/T1","uuid":"T1","alarmRecordName":"Alarm/A1","triggerType":"Date","year":2026,"month":12,"day":9,"hour":10,"minute":0}],
              "deletedRecords": ["Reminder/DEL1"]
            }
            """.trimIndent()
        )
        val parsed = RemindersJsonParser.parseChanges(sample)
        assertEquals("tok-1", parsed.syncToken)
        assertEquals(1, parsed.lists.size)
        assertEquals("工作", parsed.lists[0].name)
        assertEquals(1, parsed.reminders.size)
        assertEquals("测试", parsed.reminders[0].title)
        assertEquals(1, parsed.alarms.size)
        assertEquals(1, parsed.triggers.size)
        assertEquals(listOf("Reminder/DEL1"), parsed.deletedRecords)
    }

    @Test
    fun `resolveStrongAlarm respects override over priority binding over global default`() {
        // 1. HIGH_ONLY: high=strong, medium/low/none=normal (even if global default is true)
        assertTrue(
            ReminderAlarmTimeResolver.resolveStrongAlarm(
                priority = ReminderEntity.PRIORITY_HIGH,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT,
                globalStrongAlarmDefault = false,
                priorityAlarmBinding = RemindersPriorityAlarmBinding.HIGH_ONLY,
            )
        )
        assertFalse(
            ReminderAlarmTimeResolver.resolveStrongAlarm(
                priority = ReminderEntity.PRIORITY_MEDIUM,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT,
                globalStrongAlarmDefault = true,
                priorityAlarmBinding = RemindersPriorityAlarmBinding.HIGH_ONLY,
            )
        )

        // 2. MEDIUM_AND_HIGH: medium & high=strong, low=normal
        assertTrue(
            ReminderAlarmTimeResolver.resolveStrongAlarm(
                priority = ReminderEntity.PRIORITY_MEDIUM,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT,
                globalStrongAlarmDefault = false,
                priorityAlarmBinding = RemindersPriorityAlarmBinding.MEDIUM_AND_HIGH,
            )
        )
        assertFalse(
            ReminderAlarmTimeResolver.resolveStrongAlarm(
                priority = ReminderEntity.PRIORITY_LOW,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT,
                globalStrongAlarmDefault = true,
                priorityAlarmBinding = RemindersPriorityAlarmBinding.MEDIUM_AND_HIGH,
            )
        )

        // 3. Per-reminder explicit override always wins over priority binding
        assertFalse(
            ReminderAlarmTimeResolver.resolveStrongAlarm(
                priority = ReminderEntity.PRIORITY_HIGH,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_OFF,
                globalStrongAlarmDefault = true,
                priorityAlarmBinding = RemindersPriorityAlarmBinding.HIGH_ONLY,
            )
        )
        assertTrue(
            ReminderAlarmTimeResolver.resolveStrongAlarm(
                priority = ReminderEntity.PRIORITY_NONE,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_ON,
                globalStrongAlarmDefault = false,
                priorityAlarmBinding = RemindersPriorityAlarmBinding.HIGH_ONLY,
            )
        )

        // 4. iOS 26 Urgent flag auto-enables strong alarm unless explicitly overridden OFF
        assertTrue(
            ReminderAlarmTimeResolver.resolveStrongAlarm(
                priority = ReminderEntity.PRIORITY_NONE,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT,
                globalStrongAlarmDefault = false,
                priorityAlarmBinding = RemindersPriorityAlarmBinding.OFF,
                prefersUrgentAlarm = true,
            )
        )
        assertFalse(
            ReminderAlarmTimeResolver.resolveStrongAlarm(
                priority = ReminderEntity.PRIORITY_HIGH,
                strongAlarmOverride = ReminderEntity.STRONG_ALARM_OFF,
                globalStrongAlarmDefault = true,
                priorityAlarmBinding = RemindersPriorityAlarmBinding.HIGH_ONLY,
                prefersUrgentAlarm = true,
            )
        )
    }

    @Test
    fun `resolveNextTrigger fires Early Reminder first then advances to Due Time`() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val dueMs = Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.DECEMBER, 8, 12, 0, 0)
        }.timeInMillis
        val nowBeforeEarly = dueMs - 60 * 60_000L // 11:00
        val earlyMs = dueMs - 30 * 60_000L // 11:30

        val reminder = ReminderEntity(
            recordName = "Reminder/EARLY",
            uuid = "EARLY",
            title = "提前30分钟开会",
            dueDate = dueMs,
            earlyAlertMinutes = 30,
        )

        // Step 1: Before early alert -> schedules early alert (11:30)
        val first = ReminderAlarmTimeResolver.resolveNextTrigger(
            reminder = reminder,
            dateTrigger = null,
            defaultAllDayHour = 9,
            defaultAllDayMinute = 0,
            globalStrongAlarmDefault = false,
            nowMs = nowBeforeEarly,
            deviceTimeZone = tz,
        )
        assertNotNull(first)
        assertTrue(first!!.isEarlyAlert)
        assertEquals(earlyMs, first.triggerAtMs)

        // Step 2: After early alert fired/dismissed -> schedules canonical due time (12:00)
        val afterEarly = reminder.copy(alarmDismissedForMs = earlyMs)
        val second = ReminderAlarmTimeResolver.resolveNextTrigger(
            reminder = afterEarly,
            dateTrigger = null,
            defaultAllDayHour = 9,
            defaultAllDayMinute = 0,
            globalStrongAlarmDefault = false,
            nowMs = earlyMs + 1_000L,
            deviceTimeZone = tz,
        )
        assertNotNull(second)
        assertFalse(second!!.isEarlyAlert)
        assertEquals(dueMs, second.triggerAtMs)
    }

    @Test
    fun `json parser parses R3 hashtags early alerts emoji and vehicle triggers`() {
        val sample = JSONObject(
            """
            {
              "success": true,
              "syncToken": "tok-r3",
              "moreComing": false,
              "lists": [{"recordName":"List/L2","uuid":"L2","name":"智能列表","colorHex":"#AF52DE","badgeEmoji":"🤪","isGroceryList":true}],
              "reminders": [{
                "recordName":"Reminder/R2","uuid":"R2","listRecordName":"List/L2",
                "parentReminderId":"P1","title":"带标签任务","earlyAlertMinutes":30,
                "earlyAlertUnit":0,"earlyAlertCount":-30,"prefersUrgentAlarm":true,
                "contactHandlesJson":"{\"phones\":[\"13800000000\"]}"
              }],
              "alarmTriggers": [{
                "recordName":"AlarmTrigger/V1","uuid":"V1","alarmRecordName":"Alarm/AV1",
                "triggerType":"Vehicle","vehicleEvent":1
              }],
              "hashtags": [{
                "recordName":"Hashtag/H1","uuid":"H1","reminderRecordName":"Reminder/R2",
                "name":"阿巴巴","type":0,"creationDate":1796700000000
              }]
            }
            """.trimIndent()
        )
        val parsed = RemindersJsonParser.parseChanges(sample)
        assertEquals("🤪", parsed.lists[0].badgeEmoji)
        assertTrue(parsed.lists[0].isGroceryList)
        assertEquals("P1", parsed.reminders[0].parentReminderId)
        assertEquals(30, parsed.reminders[0].earlyAlertMinutes)
        assertTrue(parsed.reminders[0].prefersUrgentAlarm)
        assertEquals(1, parsed.triggers[0].vehicleEvent)
        assertEquals(1, parsed.hashtags.size)
        assertEquals("阿巴巴", parsed.hashtags[0].name)
    }

    @Test
    fun `json parser parses shared list cloudkit share participants and assignments`() {
        val sample = JSONObject(
            """
            {
              "success": true,
              "syncToken": "tok-shared",
              "moreComing": false,
              "lists": [{"recordName":"List/L-S","uuid":"L-S","scope":"shared","zoneName":"Reminders","ownerRecordName":"_ownerA","name":"雨","shareRecordName":"Share-1","shareUrl":"https://www.icloud.com.cn/reminders/abc"}],
              "reminders": [{"recordName":"Reminder/R-S","uuid":"R-S","scope":"shared","zoneName":"Reminders","ownerRecordName":"_ownerA","listRecordName":"List/L-S","title":"我思考","prefersUrgentAlarm":true,"assignmentIds":["A1"]}],
              "shares": [{
                "recordName":"Share-1","scope":"shared","zoneName":"Reminders","ownerRecordName":"_ownerA",
                "rootRecordName":"List/L-S","rootRecordType":"List","title":"雨","ownerDisplayName":"喵浣",
                "participantCount":2,"shareUrl":"https://www.icloud.com.cn/reminders/abc",
                "participantsJson":"[{\"participantId\":\"P1\",\"userRecordName\":\"_ownerA\",\"displayName\":\"喵浣\",\"type\":\"OWNER\",\"permission\":\"READ_WRITE\"},{\"participantId\":\"P2\",\"userRecordName\":\"_me\",\"displayName\":\"雨雨\",\"type\":\"USER\",\"permission\":\"READ_WRITE\"}]"
              }],
              "assignments": [{
                "recordName":"Assignment/A1","uuid":"A1","reminderRecordName":"Reminder/R-S",
                "assigneeParticipantId":"P2","originatorParticipantId":"P2","status":1
              }],
              "hashtags": [{
                "recordName":"Hashtag/H-S","uuid":"H-S","reminderRecordName":"Reminder/R-S",
                "name":"阿巴巴","isSharedToMe":true
              }]
            }
            """.trimIndent()
        )
        val parsed = RemindersJsonParser.parseChanges(sample)
        assertEquals(1, parsed.shares.size)
        assertEquals("https://www.icloud.com.cn/reminders/abc", parsed.shares[0].shareUrl)
        val participants = RemindersJsonParser.parseParticipants(parsed.shares[0].participantsJson)
        assertEquals(2, participants.size)
        assertEquals("雨雨", participants[1].displayName)
        assertEquals(1, parsed.assignments.size)
        assertEquals("P2", parsed.assignments[0].assigneeParticipantId)
        assertTrue(parsed.hashtags[0].isSharedToMe)
        assertTrue(parsed.reminders[0].prefersUrgentAlarm)
    }

    @Test
    fun `computePersonId and resolveUrgentForPerson match Apple iOS 26 Urgent wire format`() {
        val myPid = RemindersJsonParser.computePersonId(
            personIdSaltB64 = "5Ww/31J7qcYldTGpsGtxKQ==",
            ownerRecordName = "_91656a06d7cb26d31970b419c2046928",
        )
        assertEquals("c+UQgZCGKna2Dca9w3I6Xr/Bxaknh/3IIZHZkHjdJd0=", myPid)

        val sharedJson = """
            {"account":[
              {"modifiedOn":818666993.65,"personID":"d57nSvouS2W+3qvJ5Rbo0c6xC8HgLiPuHTIuPJy4e0w=","isEnabled":false},
              {"modifiedOn":818667383.13,"personID":"$myPid","isEnabled":true}
            ],"minimumSupportedVersion":20251103}
        """.trimIndent()
        assertTrue(RemindersJsonParser.resolveUrgentForPerson(sharedJson, myPid, fallbackFlag = false))
        assertFalse(
            RemindersJsonParser.resolveUrgentForPerson(
                sharedJson,
                "d57nSvouS2W+3qvJ5Rbo0c6xC8HgLiPuHTIuPJy4e0w=",
                fallbackFlag = true,
            )
        )
    }
}
