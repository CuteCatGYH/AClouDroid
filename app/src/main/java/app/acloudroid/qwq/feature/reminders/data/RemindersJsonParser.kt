package app.acloudroid.qwq.feature.reminders.data

import org.json.JSONArray
import org.json.JSONObject

data class ParsedRemindersBatch(
    val syncToken: String,
    val moreComing: Boolean,
    val lists: List<ReminderListEntity>,
    val reminders: List<ReminderEntity>,
    val alarms: List<ReminderAlarmEntity>,
    val triggers: List<ReminderAlarmTriggerEntity>,
    val attachments: List<ReminderAttachmentEntity>,
    val recurrenceRules: List<ReminderRecurrenceRuleEntity>,
    val hashtags: List<ReminderHashtagEntity>,
    val deletedRecords: List<String>,
)

object RemindersJsonParser {

    fun parseChanges(json: JSONObject): ParsedRemindersBatch {
        val lists = mutableListOf<ReminderListEntity>()
        val listsArr = json.optJSONArray("lists")
        if (listsArr != null) {
            for (i in 0 until listsArr.length()) {
                listsArr.optJSONObject(i)?.let { lists.add(parseList(it)) }
            }
        }

        val reminders = mutableListOf<ReminderEntity>()
        val remArr = json.optJSONArray("reminders")
        if (remArr != null) {
            for (i in 0 until remArr.length()) {
                remArr.optJSONObject(i)?.let { reminders.add(parseReminder(it)) }
            }
        }

        val alarms = mutableListOf<ReminderAlarmEntity>()
        val alarmsArr = json.optJSONArray("alarms")
        if (alarmsArr != null) {
            for (i in 0 until alarmsArr.length()) {
                alarmsArr.optJSONObject(i)?.let { alarms.add(parseAlarm(it)) }
            }
        }

        val triggers = mutableListOf<ReminderAlarmTriggerEntity>()
        val trigArr = json.optJSONArray("alarmTriggers")
        if (trigArr != null) {
            for (i in 0 until trigArr.length()) {
                trigArr.optJSONObject(i)?.let { triggers.add(parseTrigger(it)) }
            }
        }

        val attachments = mutableListOf<ReminderAttachmentEntity>()
        val attArr = json.optJSONArray("attachments")
        if (attArr != null) {
            for (i in 0 until attArr.length()) {
                attArr.optJSONObject(i)?.let { attachments.add(parseAttachment(it)) }
            }
        }

        val rules = mutableListOf<ReminderRecurrenceRuleEntity>()
        val ruleArr = json.optJSONArray("recurrenceRules")
        if (ruleArr != null) {
            for (i in 0 until ruleArr.length()) {
                ruleArr.optJSONObject(i)?.let { rules.add(parseRecurrenceRule(it)) }
            }
        }

        val hashtags = mutableListOf<ReminderHashtagEntity>()
        val tagArr = json.optJSONArray("hashtags")
        if (tagArr != null) {
            for (i in 0 until tagArr.length()) {
                tagArr.optJSONObject(i)?.let { hashtags.add(parseHashtag(it)) }
            }
        }

        val deleted = mutableListOf<String>()
        val delArr = json.optJSONArray("deletedRecords")
        if (delArr != null) {
            for (i in 0 until delArr.length()) {
                val rn = delArr.optString(i)
                if (rn.isNotBlank()) deleted.add(rn)
            }
        }

        return ParsedRemindersBatch(
            syncToken = json.optString("syncToken", ""),
            moreComing = json.optBoolean("moreComing", false),
            lists = lists,
            reminders = reminders,
            alarms = alarms,
            triggers = triggers,
            attachments = attachments,
            recurrenceRules = rules,
            hashtags = hashtags,
            deletedRecords = deleted,
        )
    }

    fun parseList(obj: JSONObject): ReminderListEntity {
        val idsArr = obj.optJSONArray("reminderIds") ?: JSONArray()
        return ReminderListEntity(
            recordName = obj.optString("recordName"),
            uuid = obj.optString("uuid"),
            changeTag = obj.optString("changeTag", ""),
            scope = obj.optString("scope", "private"),
            zoneName = obj.optString("zoneName", "Reminders"),
            ownerRecordName = obj.optString("ownerRecordName", ""),
            name = obj.optString("name", ""),
            colorHex = obj.optString("colorHex", "").ifBlank { "#007AFF" },
            symbolicColor = obj.optString("symbolicColor", "blue"),
            colorJson = obj.optString("colorJson", ""),
            badgeEmblem = obj.optString("badgeEmblem", ""),
            badgeEmoji = obj.optString("badgeEmoji", ""),
            isGroup = obj.optBoolean("isGroup", false),
            isGroceryList = obj.optBoolean("isGroceryList", false),
            parentListId = obj.optString("parentListId", ""),
            reminderIdsJson = idsArr.toString(),
            sortingStyle = obj.optString("sortingStyle", "manual"),
            deletedFlag = obj.optBoolean("deletedFlag", false),
            resolutionTokenMapJson = obj.optString("resolutionTokenMapJson", ""),
            creationTime = obj.optLong("creationTime", 0L),
            modTime = obj.optLong("modTime", 0L),
        )
    }

    fun parseReminder(obj: JSONObject): ReminderEntity {
        return ReminderEntity(
            recordName = obj.optString("recordName"),
            uuid = obj.optString("uuid"),
            changeTag = obj.optString("changeTag", ""),
            scope = obj.optString("scope", "private"),
            zoneName = obj.optString("zoneName", "Reminders"),
            ownerRecordName = obj.optString("ownerRecordName", ""),
            listRecordName = obj.optString("listRecordName", ""),
            parentReminderId = obj.optString("parentReminderId", ""),
            title = obj.optString("title", ""),
            notes = obj.optString("notes", ""),
            titleRawBase64 = obj.optString("titleRawBase64", ""),
            notesRawBase64 = obj.optString("notesRawBase64", ""),
            completed = obj.optBoolean("completed", false),
            completionDate = obj.optLong("completionDate", 0L),
            allDay = obj.optBoolean("allDay", false),
            startDate = obj.optLong("startDate", 0L),
            dueDate = obj.optLong("dueDate", 0L),
            timeZone = obj.optString("timeZone", ""),
            flagged = obj.optBoolean("flagged", false),
            priority = obj.optInt("priority", 0),
            alarmIdsJson = (obj.optJSONArray("alarmIds") ?: JSONArray()).toString(),
            attachmentIdsJson = (obj.optJSONArray("attachmentIds") ?: JSONArray()).toString(),
            recurrenceRuleIdsJson = (obj.optJSONArray("recurrenceRuleIds") ?: JSONArray()).toString(),
            hashtagIdsJson = (obj.optJSONArray("hashtagIds") ?: JSONArray()).toString(),
            earlyAlertMinutes = obj.optInt("earlyAlertMinutes", 0),
            earlyAlertUnit = obj.optInt("earlyAlertUnit", 0),
            earlyAlertCount = obj.optInt("earlyAlertCount", 0),
            dueDateDeltaAlertsJson = obj.optString("dueDateDeltaAlertsJson", ""),
            contactHandlesJson = obj.optString("contactHandlesJson", ""),
            prefersUrgentAlarm = obj.optBoolean("prefersUrgentAlarm", false),
            creationDate = obj.optLong("creationDate", 0L),
            lastModifiedDate = obj.optLong("lastModifiedDate", 0L),
            deletedFlag = obj.optBoolean("deletedFlag", false),
            resolutionTokenMapJson = obj.optString("resolutionTokenMapJson", ""),
        )
    }

    fun parseAlarm(obj: JSONObject): ReminderAlarmEntity {
        return ReminderAlarmEntity(
            recordName = obj.optString("recordName"),
            uuid = obj.optString("uuid"),
            changeTag = obj.optString("changeTag", ""),
            reminderRecordName = obj.optString("reminderRecordName", ""),
            alarmUid = obj.optString("alarmUid", ""),
            triggerId = obj.optString("triggerId", ""),
            dueDateResolutionTokenAsNonce = obj.optDouble("dueDateResolutionTokenAsNonce", 0.0),
            deletedFlag = obj.optBoolean("deletedFlag", false),
        )
    }

    fun parseTrigger(obj: JSONObject): ReminderAlarmTriggerEntity {
        return ReminderAlarmTriggerEntity(
            recordName = obj.optString("recordName"),
            uuid = obj.optString("uuid"),
            changeTag = obj.optString("changeTag", ""),
            alarmRecordName = obj.optString("alarmRecordName", ""),
            triggerType = obj.optString("triggerType", "Date"),
            dateComponentsJson = obj.optString("dateComponentsJson", ""),
            year = obj.optInt("year", 0),
            month = obj.optInt("month", 0),
            day = obj.optInt("day", 0),
            hour = obj.optInt("hour", 0),
            minute = obj.optInt("minute", 0),
            second = obj.optInt("second", 0),
            timeZone = obj.optString("timeZone", ""),
            locationTitle = obj.optString("locationTitle", ""),
            locationAddress = obj.optString("locationAddress", ""),
            locationLat = obj.optDouble("locationLat", 0.0),
            locationLon = obj.optDouble("locationLon", 0.0),
            locationRadius = obj.optDouble("locationRadius", 0.0),
            proximity = obj.optInt("proximity", 0),
            vehicleEvent = obj.optInt("vehicleEvent", 0),
            deletedFlag = obj.optBoolean("deletedFlag", false),
        )
    }

    fun parseAttachment(obj: JSONObject): ReminderAttachmentEntity {
        return ReminderAttachmentEntity(
            recordName = obj.optString("recordName"),
            uuid = obj.optString("uuid"),
            changeTag = obj.optString("changeTag", ""),
            reminderRecordName = obj.optString("reminderRecordName", ""),
            attachmentType = obj.optString("attachmentType", ""),
            fileName = obj.optString("fileName", ""),
            uti = obj.optString("uti", ""),
            fileSize = obj.optLong("fileSize", 0L),
            width = obj.optInt("width", 0),
            height = obj.optInt("height", 0),
            downloadUrl = obj.optString("downloadUrl", ""),
            urlString = obj.optString("urlString", ""),
            deletedFlag = obj.optBoolean("deletedFlag", false),
        )
    }

    fun parseRecurrenceRule(obj: JSONObject): ReminderRecurrenceRuleEntity {
        return ReminderRecurrenceRuleEntity(
            recordName = obj.optString("recordName"),
            uuid = obj.optString("uuid"),
            changeTag = obj.optString("changeTag", ""),
            reminderRecordName = obj.optString("reminderRecordName", ""),
            frequency = obj.optInt("frequency", 0),
            interval = obj.optInt("interval", 1).coerceAtLeast(1),
            endDate = obj.optLong("endDate", 0L),
            occurrenceCount = obj.optInt("occurrenceCount", 0),
            daysOfWeekJson = obj.optString("daysOfWeekJson", ""),
            daysOfMonthJson = obj.optString("daysOfMonthJson", ""),
            monthsOfYearJson = obj.optString("monthsOfYearJson", ""),
            deletedFlag = obj.optBoolean("deletedFlag", false),
        )
    }

    fun parseHashtag(obj: JSONObject): ReminderHashtagEntity {
        return ReminderHashtagEntity(
            recordName = obj.optString("recordName"),
            uuid = obj.optString("uuid"),
            changeTag = obj.optString("changeTag", ""),
            reminderRecordName = obj.optString("reminderRecordName", ""),
            name = obj.optString("name", ""),
            type = obj.optInt("type", 0),
            creationDate = obj.optLong("creationDate", 0L),
            deletedFlag = obj.optBoolean("deletedFlag", false),
        )
    }

    fun parseJsonStringList(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i)
                    if (s.isNotBlank()) add(s)
                }
            }
        }.getOrDefault(emptyList())
    }
}
