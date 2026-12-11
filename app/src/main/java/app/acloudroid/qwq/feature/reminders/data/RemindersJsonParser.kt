package app.acloudroid.qwq.feature.reminders.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class ReminderShareParticipant(
    val participantId: String,
    val userRecordName: String,
    val displayName: String,
    val type: String,
    val permission: String,
    val acceptanceStatus: String,
)

data class ParsedRemindersBatch(
    val syncToken: String,
    val moreComing: Boolean,
    val accountPersonIdSalt: String = "",
    val lists: List<ReminderListEntity>,
    val reminders: List<ReminderEntity>,
    val alarms: List<ReminderAlarmEntity>,
    val triggers: List<ReminderAlarmTriggerEntity>,
    val attachments: List<ReminderAttachmentEntity>,
    val recurrenceRules: List<ReminderRecurrenceRuleEntity>,
    val hashtags: List<ReminderHashtagEntity>,
    val shares: List<ReminderShareEntity>,
    val assignments: List<ReminderAssignmentEntity>,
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

        val shares = mutableListOf<ReminderShareEntity>()
        val shareArr = json.optJSONArray("shares")
        if (shareArr != null) {
            for (i in 0 until shareArr.length()) {
                shareArr.optJSONObject(i)?.let { shares.add(parseShare(it)) }
            }
        }

        val assignments = mutableListOf<ReminderAssignmentEntity>()
        val assignArr = json.optJSONArray("assignments")
        if (assignArr != null) {
            for (i in 0 until assignArr.length()) {
                assignArr.optJSONObject(i)?.let { assignments.add(parseAssignment(it)) }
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
            accountPersonIdSalt = json.optJSONObject("account")?.optString("personIdSalt", "").orEmpty(),
            lists = lists,
            reminders = reminders,
            alarms = alarms,
            triggers = triggers,
            attachments = attachments,
            recurrenceRules = rules,
            hashtags = hashtags,
            shares = shares,
            assignments = assignments,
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
            shareRecordName = obj.optString("shareRecordName", ""),
            shareUrl = obj.optString("shareUrl", ""),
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
            assignmentIdsJson = (obj.optJSONArray("assignmentIds") ?: JSONArray()).toString(),
            earlyAlertMinutes = obj.optInt("earlyAlertMinutes", 0),
            earlyAlertUnit = obj.optInt("earlyAlertUnit", 0),
            earlyAlertCount = obj.optInt("earlyAlertCount", 0),
            dueDateDeltaAlertsJson = obj.optString("dueDateDeltaAlertsJson", ""),
            contactHandlesJson = obj.optString("contactHandlesJson", ""),
            prefersUrgentAlarm = obj.optBoolean("prefersUrgentAlarm", false),
            urgentAlarmsJson = obj.optString("urgentAlarmsJson", ""),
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
            isSharedToMe = obj.optBoolean("isSharedToMe", false),
            deletedFlag = obj.optBoolean("deletedFlag", false),
        )
    }

    fun parseShare(obj: JSONObject): ReminderShareEntity {
        return ReminderShareEntity(
            recordName = obj.optString("recordName"),
            changeTag = obj.optString("changeTag", ""),
            scope = obj.optString("scope", "shared"),
            zoneName = obj.optString("zoneName", "Reminders"),
            ownerRecordName = obj.optString("ownerRecordName", ""),
            rootRecordName = obj.optString("rootRecordName", ""),
            rootRecordType = obj.optString("rootRecordType", ""),
            title = obj.optString("title", ""),
            sharePermission = obj.optString("sharePermission", ""),
            publicPermission = obj.optString("publicPermission", ""),
            ownerDisplayName = obj.optString("ownerDisplayName", ""),
            ownerUserRecordName = obj.optString("ownerUserRecordName", ""),
            participantCount = obj.optInt("participantCount", 0),
            participantsSummary = obj.optString("participantsSummary", ""),
            participantsJson = obj.optString("participantsJson", "[]").ifBlank { "[]" },
            shortGuid = obj.optString("shortGUID", ""),
            shareUrl = obj.optString("shareUrl", ""),
            deletedFlag = obj.optBoolean("deletedFlag", false),
        )
    }

    fun parseAssignment(obj: JSONObject): ReminderAssignmentEntity {
        return ReminderAssignmentEntity(
            recordName = obj.optString("recordName"),
            uuid = obj.optString("uuid"),
            changeTag = obj.optString("changeTag", ""),
            reminderRecordName = obj.optString("reminderRecordName", ""),
            assigneeParticipantId = obj.optString("assigneeParticipantId", ""),
            originatorParticipantId = obj.optString("originatorParticipantId", ""),
            status = obj.optInt("status", 0),
            assignedDate = obj.optLong("assignedDate", 0L),
            deletedFlag = obj.optBoolean("deletedFlag", false),
        )
    }

    fun parseParticipants(rawJson: String): List<ReminderShareParticipant> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ReminderShareParticipant(
                            participantId = o.optString("participantId", ""),
                            userRecordName = o.optString("userRecordName", ""),
                            displayName = o.optString("displayName", ""),
                            type = o.optString("type", ""),
                            permission = o.optString("permission", ""),
                            acceptanceStatus = o.optString("acceptanceStatus", ""),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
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

    /**
     * Derives Apple Reminders' per-account personID for `UrgentPresentationAlarmsAsData`:
     * `Base64(HMAC-SHA256(key = Base64Decode(personIdSalt), msg = ownerRecordName))`.
     */
    fun computePersonId(personIdSaltB64: String, ownerRecordName: String): String {
        val salt = personIdSaltB64.trim()
        val owner = ownerRecordName.trim()
        if (salt.isEmpty() || owner.isEmpty()) return ""
        return runCatching {
            val saltBytes = Base64.getDecoder().decode(salt)
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(saltBytes, "HmacSHA256"))
            Base64.getEncoder().encodeToString(mac.doFinal(owner.toByteArray(Charsets.UTF_8)))
        }.getOrDefault("")
    }

    /**
     * Resolves whether the given user (`myPersonId`) has Apple Reminders Urgent enabled inside
     * `UrgentPresentationAlarmsAsData` JSON (`{"account":[{"personID":...,"isEnabled":true/false}]}`).
     */
    fun resolveUrgentForPerson(
        urgentAlarmsJson: String,
        myPersonId: String,
        fallbackFlag: Boolean,
    ): Boolean {
        if (urgentAlarmsJson.isBlank()) return fallbackFlag
        return runCatching {
            val arr = JSONObject(urgentAlarmsJson).optJSONArray("account") ?: return fallbackFlag
            if (myPersonId.isNotBlank()) {
                for (i in 0 until arr.length()) {
                    val entry = arr.optJSONObject(i) ?: continue
                    if (entry.optString("personID") == myPersonId) {
                        return entry.optBoolean("isEnabled", false)
                    }
                }
                return false
            }
            for (i in 0 until arr.length()) {
                val entry = arr.optJSONObject(i) ?: continue
                if (entry.optBoolean("isEnabled", false)) return true
            }
            false
        }.getOrDefault(fallbackFlag)
    }
}
