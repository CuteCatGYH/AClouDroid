package app.acloudroid.qwq.feature.reminders.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.lock.DataMutationLock
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler
import app.acloudroid.qwq.feature.reminders.widget.RemindersAppWidgetProvider
import com.getup.icloudcore.Icloudcore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class RemindersSyncSummary(
    val totalRecords: Int,
    val listsUpdated: Int,
    val remindersUpdated: Int,
)

data class ReminderDraft(
    val recordName: String? = null,
    val listRecordName: String,
    val parentReminderId: String = "",
    val title: String,
    val notes: String = "",
    val completed: Boolean = false,
    val allDay: Boolean = false,
    val hasDueDate: Boolean = false,
    val dueDateMs: Long = 0L,
    val dueYear: Int = 0,
    val dueMonth: Int = 0,
    val dueDay: Int = 0,
    val dueHour: Int = 9,
    val dueMinute: Int = 0,
    val timeZone: String = TimeZone.getDefault().id,
    val earlyAlertMinutes: Int = 0,
    val flagged: Boolean = false,
    val priority: Int = ReminderEntity.PRIORITY_NONE,
    val urlString: String = "",
    val hashtagNames: List<String> = emptyList(),
    val manageHashtags: Boolean = false,
    val hasRecurrence: Boolean = false,
    val recurrenceFrequency: Int = RecurrenceCalculator.FREQ_DAILY,
    val recurrenceInterval: Int = 1,
    val recurrenceEndDateMs: Long = 0L,
    val strongAlarmOverride: Int = ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT,
)

class RemindersRepository(
    private val appContext: Context,
    private val db: RemindersDatabase,
    private val sessionManager: SessionManager,
    private val dataMutationLock: DataMutationLock,
) {
    private val dao = db.remindersDao()
    private val isWiping = AtomicBoolean(false)
    private val lastSyncCompletedMs = AtomicLong(0L)

    private val _wipeGeneration = MutableStateFlow(0L)
    val wipeGeneration: StateFlow<Long> = _wipeGeneration.asStateFlow()

    val isChinaMainland: Boolean
        get() = sessionManager.isChinaMainland()

    // -------------------------------------------------------------------------
    // Reactive Room Flows
    // -------------------------------------------------------------------------

    fun observeActiveLists(): Flow<List<ReminderListEntity>> = dao.observeActiveLists()

    fun observeAllActiveReminders(): Flow<List<ReminderEntity>> = dao.observeAllActiveReminders()

    fun observeReminderById(recordName: String): Flow<ReminderEntity?> = dao.observeReminderById(recordName)

    fun observeActiveAlarms(): Flow<List<ReminderAlarmEntity>> = dao.observeActiveAlarms()

    fun observeActiveTriggers(): Flow<List<ReminderAlarmTriggerEntity>> = dao.observeActiveTriggers()

    fun observeAllActiveAttachments(): Flow<List<ReminderAttachmentEntity>> = dao.observeAllActiveAttachments()

    fun observeAttachmentsForReminder(reminderRecordName: String): Flow<List<ReminderAttachmentEntity>> =
        dao.observeAttachmentsForReminder(reminderRecordName)

    fun observeAllActiveRecurrenceRules(): Flow<List<ReminderRecurrenceRuleEntity>> =
        dao.observeAllActiveRecurrenceRules()

    fun observeAllActiveHashtags(): Flow<List<ReminderHashtagEntity>> =
        dao.observeAllActiveHashtags()

    // -------------------------------------------------------------------------
    // Logout / Wipe Lifecycle
    // -------------------------------------------------------------------------

    fun beginWipe() {
        isWiping.set(true)
        lastSyncCompletedMs.set(0L)
        _wipeGeneration.value += 1L
    }

    fun endWipe() {
        isWiping.set(false)
    }

    suspend fun wipeAllData(): Boolean = withContext(Dispatchers.IO) {
        try {
            ReminderAlarmScheduler.cancelAll(appContext)
            dataMutationLock.withLock {
                db.clearAllTables()
            }
            RemindersAppWidgetProvider.requestUpdate(appContext)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "wipeAllData failed", e)
            false
        }
    }

    // -------------------------------------------------------------------------
    // Session Guarantee
    // -------------------------------------------------------------------------

    suspend fun ensureGoSession(force: Boolean = false): Result<Unit> =
        withContext(Dispatchers.IO) {
            sessionManager.sessionMutex.withLock {
                if (isWiping.get()) {
                    return@withLock Result.failure(IllegalStateException("Logout wipe in progress"))
                }
                try {
                    if (!force) {
                        val summaryJson = runCatching {
                            JSONObject(Icloudcore.getSessionStateSummary())
                        }.getOrNull()
                        val hasActiveSession = summaryJson != null &&
                            summaryJson.optBoolean("hasAuthToken", false) &&
                            summaryJson.optString("ckDatabaseURL", "").isNotBlank()
                        if (hasActiveSession) {
                            return@withLock Result.success(Unit)
                        }
                    }

                    Log.i(TAG, "Initializing Go session for Reminders (force=$force)...")
                    var cookieStr = sessionManager.getCookieString()
                    if (cookieStr.isNullOrBlank()) {
                        cookieStr = sessionManager.trySyncFreshCookiesFromWeb()
                    }
                    if (cookieStr.isNullOrBlank()) {
                        return@withLock Result.failure(
                            Exception(appContext.getString(R.string.auth_err_missing_cookie))
                        )
                    }

                    var jsonResult = Icloudcore.initSession(cookieStr, sessionManager.isChinaMainland())
                    var json = JSONObject(jsonResult)
                    if (!json.optBoolean("success", false)) {
                        val freshWebCookie = sessionManager.trySyncFreshCookiesFromWeb()
                        if (!freshWebCookie.isNullOrBlank() && freshWebCookie != cookieStr) {
                            jsonResult = Icloudcore.initSession(freshWebCookie, sessionManager.isChinaMainland())
                            json = JSONObject(jsonResult)
                        }
                    }

                    if (!json.optBoolean("success", false)) {
                        val code = json.optString("errorCode", "")
                        val rawErr = json.optString("errorMessage", "")
                        val errMsg = if (code == "AUTH_EXPIRED" || rawErr.contains("401")) {
                            val deadToken = sessionManager.extractAuthTokenValue(cookieStr)
                            sessionManager.invalidateToken(deadToken)
                            appContext.getString(R.string.auth_err_expired)
                        } else {
                            rawErr.ifBlank { appContext.getString(R.string.auth_err_session_init_failed) }
                        }
                        return@withLock Result.failure(Exception(errMsg))
                    }

                    val dsid = json.optString("dsid", "")
                    val ckUrl = json.optString("ckDatabaseUrl", "")
                    if (dsid.isNotBlank() && ckUrl.isNotBlank()) {
                        sessionManager.updateRouteInfo(dsid, ckUrl)
                    }
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "ensureGoSession error", e)
                    Result.failure(e)
                }
            }
        }

    // -------------------------------------------------------------------------
    // Incremental Sync
    // -------------------------------------------------------------------------

    suspend fun syncIncrementalIfStale(minIntervalMs: Long = 20_000L): Result<RemindersSyncSummary> {
        val now = System.currentTimeMillis()
        if (now - lastSyncCompletedMs.get() < minIntervalMs) {
            return Result.success(RemindersSyncSummary(0, 0, 0))
        }
        return syncIncremental(forceFull = false)
    }

    suspend fun syncIncremental(forceFull: Boolean = false): Result<RemindersSyncSummary> =
        withContext(Dispatchers.IO) {
            if (isWiping.get()) {
                return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
            }
            val sessionOk = ensureGoSession(force = false)
            if (sessionOk.isFailure) {
                return@withContext Result.failure(sessionOk.exceptionOrNull()!!)
            }

            dataMutationLock.withLock {
                if (isWiping.get()) {
                    return@withLock Result.failure(IllegalStateException("Logout wipe in progress"))
                }
                try {
                    val existingState = dao.getSyncState(PRIVATE_ZONE_KEY)
                    var ownerRecordName = existingState?.ownerRecordName.orEmpty()
                    val replicaUuid = existingState?.clientReplicaUuid?.takeIf { it.isNotBlank() }
                        ?: UUID.randomUUID().toString().uppercase()

                    if (ownerRecordName.isBlank()) {
                        val zoneRaw = callWithAuthRetry { Icloudcore.checkRemindersZone() }
                        val zoneJson = JSONObject(zoneRaw)
                        if (!zoneJson.optBoolean("success", false)) {
                            return@withLock Result.failure(
                                Exception(zoneJson.optString("errorMessage").ifBlank { "Reminders zone unavailable" })
                            )
                        }
                        val zonesArr = zoneJson.optJSONArray("zones")
                        if (zonesArr != null) {
                            for (i in 0 until zonesArr.length()) {
                                val z = zonesArr.optJSONObject(i) ?: continue
                                if (z.optString("zoneName") == DEFAULT_ZONE) {
                                    ownerRecordName = z.optString("ownerRecordName", "")
                                    break
                                }
                            }
                        }
                    }

                    var syncToken = if (forceFull) "" else existingState?.syncToken.orEmpty()
                    var totalRecords = 0
                    var listsUpdated = 0
                    var remindersUpdated = 0
                    var pages = 0

                    while (pages < 30) {
                        if (isWiping.get()) {
                            return@withLock Result.failure(IllegalStateException("Logout wipe in progress"))
                        }
                        val raw = callWithAuthRetry {
                            Icloudcore.fetchRemindersChanges(
                                "private",
                                DEFAULT_ZONE,
                                ownerRecordName,
                                syncToken,
                                100L
                            )
                        }
                        val json = JSONObject(raw)
                        if (!json.optBoolean("success", false)) {
                            val errMsg = json.optString("errorMessage", "Reminders sync failed")
                            if (syncToken.isNotBlank() && (errMsg.contains("CHANGE_TOKEN_EXPIRED", true) || errMsg.contains("410"))) {
                                Log.w(TAG, "Reminders syncToken expired; resetting for full sync")
                                syncToken = ""
                                continue
                            }
                            return@withLock Result.failure(Exception(errMsg))
                        }

                        val batch = RemindersJsonParser.parseChanges(json)
                        if (batch.lists.isNotEmpty()) {
                            dao.upsertLists(batch.lists)
                            listsUpdated += batch.lists.size
                        }
                        if (batch.reminders.isNotEmpty()) {
                            dao.mergeServerReminders(batch.reminders)
                            remindersUpdated += batch.reminders.size
                        }
                        if (batch.alarms.isNotEmpty()) {
                            dao.upsertAlarms(batch.alarms)
                        }
                        if (batch.triggers.isNotEmpty()) {
                            dao.upsertTriggers(batch.triggers)
                        }
                        if (batch.attachments.isNotEmpty()) {
                            dao.upsertAttachments(batch.attachments)
                        }
                        if (batch.recurrenceRules.isNotEmpty()) {
                            dao.upsertRecurrenceRules(batch.recurrenceRules)
                        }
                        if (batch.hashtags.isNotEmpty()) {
                            dao.upsertHashtags(batch.hashtags)
                        }
                        if (batch.deletedRecords.isNotEmpty()) {
                            dao.purgeDeletedRecordNames(batch.deletedRecords)
                        }

                        totalRecords += batch.lists.size + batch.reminders.size + batch.alarms.size +
                            batch.triggers.size + batch.attachments.size + batch.recurrenceRules.size +
                            batch.hashtags.size

                        if (batch.syncToken.isNotBlank()) {
                            syncToken = batch.syncToken
                        }
                        pages++
                        if (!batch.moreComing) break
                    }

                    dao.upsertSyncState(
                        ReminderSyncStateEntity(
                            zoneKey = PRIVATE_ZONE_KEY,
                            scope = "private",
                            zoneName = DEFAULT_ZONE,
                            ownerRecordName = ownerRecordName,
                            syncToken = syncToken,
                            clientReplicaUuid = replicaUuid,
                            lastSyncedAt = System.currentTimeMillis(),
                        )
                    )
                    lastSyncCompletedMs.set(System.currentTimeMillis())

                    ReminderAlarmScheduler.rescheduleAll(appContext)
                    RemindersAppWidgetProvider.requestUpdate(appContext)

                    Log.i(TAG, "Reminders sync ok: lists=$listsUpdated reminders=$remindersUpdated total=$totalRecords")
                    Result.success(RemindersSyncSummary(totalRecords, listsUpdated, remindersUpdated))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "syncIncremental failed", e)
                    Result.failure(e)
                }
            }
        }

    // -------------------------------------------------------------------------
    // CRUD Operations (with CONFLICT auto-retry & immediate alarm/widget sync)
    // -------------------------------------------------------------------------

    suspend fun saveReminder(draft: ReminderDraft): Result<ReminderEntity> =
        withContext(Dispatchers.IO) {
            val sessionOk = ensureGoSession(force = false)
            if (sessionOk.isFailure) return@withContext Result.failure(sessionOk.exceptionOrNull()!!)

            dataMutationLock.withLock {
                try {
                    val syncState = ensureSyncStateLocked()
                    var result = executeSaveReminderOnce(draft, syncState)
                    if (result.isFailure && result.exceptionOrNull()?.message == ERR_CONFLICT) {
                        val toRefresh = buildList {
                            if (draft.listRecordName.isNotBlank()) add(draft.listRecordName)
                            if (!draft.recordName.isNullOrBlank()) {
                                add(draft.recordName)
                                val alarms = dao.getAlarmsForReminder(draft.recordName)
                                alarms.forEach { al ->
                                    add(al.recordName)
                                    dao.getTriggerForAlarm(al.recordName)?.let { add(it.recordName) }
                                }
                                dao.getRecurrenceRuleForReminder(draft.recordName)?.let { add(it.recordName) }
                                dao.getAttachmentsForReminder(draft.recordName).forEach { add(it.recordName) }
                                dao.getHashtagsForReminder(draft.recordName).forEach { add(it.recordName) }
                            }
                        }.distinct()
                        Log.w(TAG, "saveReminder hit CONFLICT; refreshing ${toRefresh.size} record(s) and retrying once")
                        refreshRecordsLocked(toRefresh, syncState.ownerRecordName)
                        result = executeSaveReminderOnce(draft, syncState)
                    }
                    if (result.isSuccess) {
                        ReminderAlarmScheduler.rescheduleAll(appContext)
                        RemindersAppWidgetProvider.requestUpdate(appContext)
                    }
                    result
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "saveReminder failed", e)
                    Result.failure(e)
                }
            }
        }

    private suspend fun executeSaveReminderOnce(
        draft: ReminderDraft,
        syncState: ReminderSyncStateEntity,
    ): Result<ReminderEntity> {
        val existing = draft.recordName?.let { dao.getReminderById(it) }
        val existingAlarms = existing?.let { dao.getAlarmsForReminder(it.recordName) }.orEmpty()
        var existingDateAlarm: ReminderAlarmEntity? = null
        var existingDateTrigger: ReminderAlarmTriggerEntity? = null
        val otherAlarmUUIDs = mutableListOf<String>()

        for (al in existingAlarms) {
            val trig = dao.getTriggerForAlarm(al.recordName)
            if (trig == null || trig.triggerType.equals("Date", ignoreCase = true)) {
                if (existingDateAlarm == null) {
                    existingDateAlarm = al
                    existingDateTrigger = trig
                }
            } else {
                // Preserve non-Date alarms (Location / Vehicle) so date edits never wipe them
                otherAlarmUUIDs.add(al.uuid)
            }
        }

        val existingRule = existing?.let { dao.getRecurrenceRuleForReminder(it.recordName) }
        val existingAttachments = existing?.let { dao.getAttachmentsForReminder(it.recordName) }.orEmpty()
        val existingUrlAtt = existingAttachments.firstOrNull { it.attachmentType.equals("URL", ignoreCase = true) }
        val existingHashtags = existing?.let { dao.getHashtagsForReminder(it.recordName) }.orEmpty()
        val targetList = dao.getListById(draft.listRecordName)

        val payload = JSONObject().apply {
            if (existing != null) {
                put("recordName", existing.recordName)
                put("changeTag", existing.changeTag)
                put("existingTitleRawB64", existing.titleRawBase64)
                put("existingNotesRawB64", existing.notesRawBase64)
                put("existingResolutionTokenMapJson", existing.resolutionTokenMapJson)
                put("existingAttachmentIds", JSONArray(RemindersJsonParser.parseJsonStringList(existing.attachmentIdsJson)))
                put("existingRecurrenceIds", JSONArray(RemindersJsonParser.parseJsonStringList(existing.recurrenceRuleIdsJson)))
            } else if (!draft.recordName.isNullOrBlank()) {
                put("recordName", draft.recordName)
            }
            put("listRecordName", draft.listRecordName)
            if (draft.parentReminderId.isNotBlank()) put("parentReminderId", draft.parentReminderId)
            put("title", draft.title)
            put("notes", draft.notes)
            put("completed", draft.completed)
            if (draft.completed) put("completionDate", System.currentTimeMillis())
            put("allDay", draft.allDay)
            put("hasDueDate", draft.hasDueDate)
            put("dueDate", draft.dueDateMs)
            put("dueYear", draft.dueYear)
            put("dueMonth", draft.dueMonth)
            put("dueDay", draft.dueDay)
            put("dueHour", draft.dueHour)
            put("dueMinute", draft.dueMinute)
            put("timeZone", if (draft.allDay) "" else draft.timeZone)
            put("earlyAlertMinutes", if (draft.hasDueDate) draft.earlyAlertMinutes.coerceAtLeast(0) else 0)
            put("flagged", draft.flagged)
            put("priority", draft.priority)
            put("replicaUuid", syncState.clientReplicaUuid)

            if (existingDateAlarm != null) {
                put("existingAlarmRecordName", existingDateAlarm.recordName)
                put("existingAlarmChangeTag", existingDateAlarm.changeTag)
            }
            if (existingDateTrigger != null) {
                put("existingTriggerRecordName", existingDateTrigger.recordName)
                put("existingTriggerChangeTag", existingDateTrigger.changeTag)
            }
            if (otherAlarmUUIDs.isNotEmpty()) {
                put("existingOtherAlarmIds", JSONArray(otherAlarmUUIDs))
            }

            // URL attachment
            put("urlString", draft.urlString.trim())
            if (existingUrlAtt != null) {
                put("existingUrlAttachmentRecordName", existingUrlAtt.recordName)
                put("existingUrlAttachmentChangeTag", existingUrlAtt.changeTag)
            }

            // Hashtags
            put("manageHashtags", draft.manageHashtags)
            if (draft.manageHashtags) {
                put("hashtagNames", JSONArray(draft.hashtagNames))
                val ehArr = JSONArray()
                existingHashtags.forEach { h ->
                    ehArr.put(
                        JSONObject()
                            .put("recordName", h.recordName)
                            .put("uuid", h.uuid)
                            .put("changeTag", h.changeTag)
                            .put("name", h.name)
                    )
                }
                put("existingHashtags", ehArr)
            }

            // Recurrence
            put("hasRecurrence", draft.hasRecurrence && draft.hasDueDate)
            put("recurrenceFrequency", draft.recurrenceFrequency)
            put("recurrenceInterval", draft.recurrenceInterval.coerceAtLeast(1))
            put("recurrenceEndDate", draft.recurrenceEndDateMs)
            if (existingRule != null) {
                put("existingRuleRecordName", existingRule.recordName)
                put("existingRuleChangeTag", existingRule.changeTag)
            }

            if (existing == null && targetList != null && targetList.changeTag.isNotBlank()) {
                put("listChangeTag", targetList.changeTag)
                put("listReminderIds", JSONArray(RemindersJsonParser.parseJsonStringList(targetList.reminderIdsJson)))
                put("listResolutionTokenMapJson", targetList.resolutionTokenMapJson)
            }
        }

        val raw = callWithAuthRetry {
            Icloudcore.saveReminder("private", DEFAULT_ZONE, syncState.ownerRecordName, payload.toString())
        }
        val json = JSONObject(raw)
        if (!json.optBoolean("success", false)) {
            val code = json.optString("errorCode")
            val msg = json.optString("errorMessage").ifBlank { "Save reminder failed" }
            Log.e(TAG, "saveReminder Go error: code=$code msg=$msg")
            if (code == "CONFLICT") return Result.failure(Exception(ERR_CONFLICT))
            return Result.failure(Exception(msg))
        }

        val remObj = json.optJSONObject("reminder")
            ?: return Result.failure(Exception("Missing reminder in save response"))
        val saved = RemindersJsonParser.parseReminder(remObj).copy(
            strongAlarmOverride = draft.strongAlarmOverride,
            snoozedUntilMs = 0L,
            alarmDismissedForMs = 0L,
        )
        dao.upsertReminder(saved)

        json.optJSONObject("alarm")?.let { dao.upsertAlarms(listOf(RemindersJsonParser.parseAlarm(it))) }
        json.optJSONObject("alarmTrigger")?.let { dao.upsertTriggers(listOf(RemindersJsonParser.parseTrigger(it))) }
        json.optJSONObject("recurrenceRule")?.let { dao.upsertRecurrenceRules(listOf(RemindersJsonParser.parseRecurrenceRule(it))) }
        json.optJSONObject("urlAttachment")?.let { dao.upsertAttachments(listOf(RemindersJsonParser.parseAttachment(it))) }
        json.optJSONArray("hashtags")?.let { arr ->
            val tags = mutableListOf<ReminderHashtagEntity>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { tags.add(RemindersJsonParser.parseHashtag(it)) }
            }
            if (tags.isNotEmpty()) dao.upsertHashtags(tags)
        }
        json.optJSONObject("list")?.let { dao.upsertList(RemindersJsonParser.parseList(it)) }

        // Reflect soft-deletes locally when removed
        if ((!draft.hasDueDate || draft.allDay) && existingDateAlarm != null) {
            dao.upsertAlarms(listOf(existingDateAlarm.copy(deletedFlag = true)))
            if (existingDateTrigger != null) {
                dao.upsertTriggers(listOf(existingDateTrigger.copy(deletedFlag = true)))
            }
        }
        if ((!draft.hasRecurrence || !draft.hasDueDate) && existingRule != null) {
            dao.upsertRecurrenceRules(listOf(existingRule.copy(deletedFlag = true)))
        }
        if (draft.urlString.isBlank() && existingUrlAtt != null) {
            dao.upsertAttachments(listOf(existingUrlAtt.copy(deletedFlag = true)))
        }

        return Result.success(saved)
    }

    suspend fun toggleComplete(recordName: String, completed: Boolean): Result<ReminderEntity> =
        withContext(Dispatchers.IO) {
            val existing = dao.getReminderById(recordName)
                ?: return@withContext Result.failure(Exception("Reminder not found"))

            if (completed) {
                ReminderAlarmScheduler.cancelForReminder(appContext, recordName)
            }

            if (completed) {
                val rule = dao.getRecurrenceRuleForReminder(recordName)
                if (rule != null && !rule.deletedFlag && existing.dueDate > 0L) {
                    val next = RecurrenceCalculator.nextOccurrence(
                        currentDueDateMs = existing.dueDate,
                        allDay = existing.allDay,
                        timeZoneId = existing.timeZone,
                        frequency = rule.frequency,
                        interval = rule.interval,
                        endDateMs = rule.endDate,
                    )
                    if (next != null) {
                        val existingUrl = dao.getAttachmentsForReminder(recordName)
                            .firstOrNull { it.attachmentType.equals("URL", ignoreCase = true) }?.urlString.orEmpty()
                        val draft = ReminderDraft(
                            recordName = existing.recordName,
                            listRecordName = existing.listRecordName,
                            parentReminderId = existing.parentReminderId,
                            title = existing.title,
                            notes = existing.notes,
                            completed = false,
                            allDay = existing.allDay,
                            hasDueDate = true,
                            dueDateMs = next.dueDateMs,
                            dueYear = next.year,
                            dueMonth = next.month,
                            dueDay = next.day,
                            dueHour = next.hour,
                            dueMinute = next.minute,
                            timeZone = existing.timeZone.ifBlank { TimeZone.getDefault().id },
                            earlyAlertMinutes = existing.earlyAlertMinutes,
                            flagged = existing.flagged,
                            priority = existing.priority,
                            urlString = existingUrl,
                            hasRecurrence = true,
                            recurrenceFrequency = rule.frequency,
                            recurrenceInterval = rule.interval,
                            recurrenceEndDateMs = rule.endDate,
                            strongAlarmOverride = existing.strongAlarmOverride,
                        )
                        return@withContext saveReminder(draft)
                    }
                }
            }

            val sessionOk = ensureGoSession(force = false)
            if (sessionOk.isFailure) return@withContext Result.failure(sessionOk.exceptionOrNull()!!)

            dataMutationLock.withLock {
                try {
                    val syncState = ensureSyncStateLocked()
                    var res = executeToggleCompleteOnce(recordName, completed, syncState)
                    if (res.isFailure && res.exceptionOrNull()?.message == ERR_CONFLICT) {
                        refreshRecordsLocked(listOf(recordName), syncState.ownerRecordName)
                        res = executeToggleCompleteOnce(recordName, completed, syncState)
                    }
                    if (res.isSuccess) {
                        ReminderAlarmScheduler.rescheduleAll(appContext)
                        RemindersAppWidgetProvider.requestUpdate(appContext)
                    }
                    res
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "toggleComplete failed", e)
                    Result.failure(e)
                }
            }
        }

    private suspend fun executeToggleCompleteOnce(
        recordName: String,
        completed: Boolean,
        syncState: ReminderSyncStateEntity,
    ): Result<ReminderEntity> {
        val current = dao.getReminderById(recordName)
            ?: return Result.failure(Exception("Reminder not found"))
        val payload = JSONObject().apply {
            put("recordName", current.recordName)
            put("changeTag", current.changeTag)
            put("completed", completed)
            put("existingResolutionTokenMapJson", current.resolutionTokenMapJson)
            put("replicaUuid", syncState.clientReplicaUuid)
        }
        val raw = callWithAuthRetry {
            Icloudcore.toggleReminderComplete("private", DEFAULT_ZONE, syncState.ownerRecordName, payload.toString())
        }
        val json = JSONObject(raw)
        if (!json.optBoolean("success", false)) {
            if (json.optString("errorCode") == "CONFLICT") return Result.failure(Exception(ERR_CONFLICT))
            return Result.failure(Exception(json.optString("errorMessage").ifBlank { "Toggle complete failed" }))
        }
        val remObj = json.optJSONObject("reminder")
        val updated = if (remObj != null) {
            RemindersJsonParser.parseReminder(remObj).copy(
                title = current.title,
                notes = current.notes,
                titleRawBase64 = current.titleRawBase64,
                notesRawBase64 = current.notesRawBase64,
                strongAlarmOverride = current.strongAlarmOverride,
                snoozedUntilMs = if (completed) 0L else current.snoozedUntilMs,
                alarmDismissedForMs = if (completed) current.dueDate else 0L,
            )
        } else {
            current.copy(
                completed = completed,
                completionDate = if (completed) System.currentTimeMillis() else 0L,
                snoozedUntilMs = if (completed) 0L else current.snoozedUntilMs,
            )
        }
        dao.upsertReminder(updated)
        return Result.success(updated)
    }

    suspend fun snoozeReminder(recordName: String, snoozeMinutes: Int): Result<Long> =
        withContext(Dispatchers.IO) {
            val targetMs = System.currentTimeMillis() + snoozeMinutes * 60_000L
            dao.updateSnoozedUntil(recordName, targetMs)
            ReminderAlarmScheduler.rescheduleAll(appContext)
            Result.success(targetMs)
        }

    suspend fun snoozeReminderToTomorrowMorning(recordName: String, hour: Int, minute: Int): Result<Long> =
        withContext(Dispatchers.IO) {
            val cal = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(Calendar.MINUTE, minute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val targetMs = cal.timeInMillis
            dao.updateSnoozedUntil(recordName, targetMs)
            ReminderAlarmScheduler.rescheduleAll(appContext)
            Result.success(targetMs)
        }

    suspend fun markAlarmDismissed(recordName: String, triggerMs: Long) = withContext(Dispatchers.IO) {
        dao.markAlarmDismissed(recordName, triggerMs)
        ReminderAlarmScheduler.rescheduleAll(appContext)
    }

    suspend fun setReminderStrongAlarmOverride(recordName: String, overrideVal: Int) =
        withContext(Dispatchers.IO) {
            dao.updateStrongAlarmOverride(recordName, overrideVal)
            ReminderAlarmScheduler.rescheduleAll(appContext)
        }

    suspend fun deleteReminder(recordName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val sessionOk = ensureGoSession(force = false)
            if (sessionOk.isFailure) return@withContext Result.failure(sessionOk.exceptionOrNull()!!)

            dataMutationLock.withLock {
                try {
                    val syncState = ensureSyncStateLocked()
                    val existing = dao.getReminderById(recordName)
                    val payload = JSONObject().apply {
                        put("recordName", recordName)
                        put("changeTag", existing?.changeTag.orEmpty())
                        put("forceDelete", false)
                        put("existingResolutionTokenMapJson", existing?.resolutionTokenMapJson.orEmpty())
                        put("replicaUuid", syncState.clientReplicaUuid)
                    }
                    val raw = callWithAuthRetry {
                        Icloudcore.deleteReminder("private", DEFAULT_ZONE, syncState.ownerRecordName, payload.toString())
                    }
                    val json = JSONObject(raw)
                    if (!json.optBoolean("success", false)) {
                        return@withLock Result.failure(Exception(json.optString("errorMessage").ifBlank { "Delete failed" }))
                    }
                    ReminderAlarmScheduler.cancelForReminder(appContext, recordName)
                    dao.deleteReminderById(recordName)
                    RemindersAppWidgetProvider.requestUpdate(appContext)
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "deleteReminder failed", e)
                    Result.failure(e)
                }
            }
        }

    suspend fun upsertList(
        recordName: String? = null,
        name: String,
        colorHex: String,
        symbolicColor: String,
        badgeEmoji: String = "",
    ): Result<ReminderListEntity> = withContext(Dispatchers.IO) {
        val sessionOk = ensureGoSession(force = false)
        if (sessionOk.isFailure) return@withContext Result.failure(sessionOk.exceptionOrNull()!!)

        dataMutationLock.withLock {
            try {
                val syncState = ensureSyncStateLocked()
                val existing = recordName?.let { dao.getListById(it) }
                val payload = JSONObject().apply {
                    if (existing != null) {
                        put("recordName", existing.recordName)
                        put("changeTag", existing.changeTag)
                        put("operation", "update")
                        put("existingResolutionTokenMapJson", existing.resolutionTokenMapJson)
                    } else {
                        put("operation", "create")
                    }
                    put("name", name)
                    put("colorHex", colorHex)
                    put("symbolicColor", symbolicColor)
                    put("badgeEmoji", badgeEmoji.trim())
                    put("sortingStyle", existing?.sortingStyle?.ifBlank { "manual" } ?: "manual")
                    put("replicaUuid", syncState.clientReplicaUuid)
                }
                val raw = callWithAuthRetry {
                    Icloudcore.upsertReminderList("private", DEFAULT_ZONE, syncState.ownerRecordName, payload.toString())
                }
                val json = JSONObject(raw)
                if (!json.optBoolean("success", false)) {
                    return@withLock Result.failure(Exception(json.optString("errorMessage").ifBlank { "List save failed" }))
                }
                val listObj = json.optJSONObject("list")
                    ?: return@withLock Result.failure(Exception("Missing list in save response"))
                val saved = RemindersJsonParser.parseList(listObj)
                dao.upsertList(saved)
                Result.success(saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "upsertList failed", e)
                Result.failure(e)
            }
        }
    }

    suspend fun reorderRemindersInList(listRecordName: String, orderedUuids: List<String>): Result<Unit> =
        withContext(Dispatchers.IO) {
            val sessionOk = ensureGoSession(force = false)
            if (sessionOk.isFailure) return@withContext Result.failure(sessionOk.exceptionOrNull()!!)

            dataMutationLock.withLock {
                try {
                    val syncState = ensureSyncStateLocked()
                    val list = dao.getListById(listRecordName)
                        ?: return@withLock Result.failure(Exception("List not found"))
                    val payload = JSONObject().apply {
                        put("listRecordName", list.recordName)
                        put("listChangeTag", list.changeTag)
                        put("reminderIds", JSONArray(orderedUuids))
                        put("existingResolutionTokenMapJson", list.resolutionTokenMapJson)
                        put("replicaUuid", syncState.clientReplicaUuid)
                    }
                    val raw = callWithAuthRetry {
                        Icloudcore.reorderRemindersInList("private", DEFAULT_ZONE, syncState.ownerRecordName, payload.toString())
                    }
                    val json = JSONObject(raw)
                    if (!json.optBoolean("success", false)) {
                        return@withLock Result.failure(Exception(json.optString("errorMessage").ifBlank { "Reorder failed" }))
                    }
                    json.optJSONObject("list")?.let { dao.upsertList(RemindersJsonParser.parseList(it)) }
                        ?: dao.upsertList(list.copy(reminderIdsJson = JSONArray(orderedUuids).toString()))
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "reorderRemindersInList failed", e)
                    Result.failure(e)
                }
            }
        }

    suspend fun deleteList(recordName: String): Result<Unit> = withContext(Dispatchers.IO) {
        val sessionOk = ensureGoSession(force = false)
        if (sessionOk.isFailure) return@withContext Result.failure(sessionOk.exceptionOrNull()!!)

        dataMutationLock.withLock {
            try {
                val syncState = ensureSyncStateLocked()
                val existing = dao.getListById(recordName)
                val payload = JSONObject().apply {
                    put("recordName", recordName)
                    put("changeTag", existing?.changeTag.orEmpty())
                    put("operation", "delete")
                }
                val raw = callWithAuthRetry {
                    Icloudcore.upsertReminderList("private", DEFAULT_ZONE, syncState.ownerRecordName, payload.toString())
                }
                val json = JSONObject(raw)
                if (!json.optBoolean("success", false)) {
                    return@withLock Result.failure(Exception(json.optString("errorMessage").ifBlank { "Delete list failed" }))
                }
                dao.deleteListById(recordName)
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "deleteList failed", e)
                Result.failure(e)
            }
        }
    }

    suspend fun uploadImageAttachment(reminderRecordName: String, uri: Uri): Result<ReminderAttachmentEntity> =
        withContext(Dispatchers.IO) {
            val sessionOk = ensureGoSession(force = false)
            if (sessionOk.isFailure) return@withContext Result.failure(sessionOk.exceptionOrNull()!!)

            var tempFile: File? = null
            dataMutationLock.withLock {
                try {
                    val syncState = ensureSyncStateLocked()
                    val reminder = dao.getReminderById(reminderRecordName)
                        ?: return@withLock Result.failure(Exception("Reminder not found"))

                    val mimeType = appContext.contentResolver.getType(uri) ?: "image/jpeg"
                    val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "jpg"
                    val fileName = resolveDisplayName(uri) ?: "reminder_${System.currentTimeMillis()}.$ext"
                    val uti = when (mimeType.lowercase()) {
                        "image/png" -> "public.png"
                        "image/heic", "image/heif" -> "public.heic"
                        else -> "public.jpeg"
                    }

                    tempFile = File(appContext.cacheDir, "rem_att_${UUID.randomUUID()}.$ext")
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        tempFile!!.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@withLock Result.failure(Exception("Cannot read image"))

                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(tempFile!!.absolutePath, opts)

                    val payload = JSONObject().apply {
                        put("reminderRecordName", reminder.recordName)
                        put("reminderChangeTag", reminder.changeTag)
                        put("existingAttachmentIds", JSONArray(RemindersJsonParser.parseJsonStringList(reminder.attachmentIdsJson)))
                        put("filePath", tempFile!!.absolutePath)
                        put("fileName", fileName)
                        put("uti", uti)
                        put("width", opts.outWidth.coerceAtLeast(0))
                        put("height", opts.outHeight.coerceAtLeast(0))
                    }

                    val raw = callWithAuthRetry {
                        Icloudcore.uploadReminderAttachment("private", DEFAULT_ZONE, syncState.ownerRecordName, payload.toString())
                    }
                    val json = JSONObject(raw)
                    if (!json.optBoolean("success", false)) {
                        return@withLock Result.failure(Exception(json.optString("errorMessage").ifBlank { "Upload attachment failed" }))
                    }
                    val attObj = json.optJSONObject("attachment")
                        ?: return@withLock Result.failure(Exception("Missing attachment in upload response"))
                    val att = RemindersJsonParser.parseAttachment(attObj)
                    dao.upsertAttachments(listOf(att))
                    json.optJSONObject("reminder")?.let {
                        dao.mergeServerReminders(listOf(RemindersJsonParser.parseReminder(it)))
                    }
                    Result.success(att)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "uploadImageAttachment failed", e)
                    Result.failure(e)
                } finally {
                    tempFile?.delete()
                }
            }
        }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private suspend fun ensureSyncStateLocked(): ReminderSyncStateEntity {
        val existing = dao.getSyncState(PRIVATE_ZONE_KEY)
        if (existing != null) return existing
        val fresh = ReminderSyncStateEntity(
            zoneKey = PRIVATE_ZONE_KEY,
            scope = "private",
            zoneName = DEFAULT_ZONE,
            ownerRecordName = "",
            syncToken = "",
            clientReplicaUuid = UUID.randomUUID().toString().uppercase(),
            lastSyncedAt = 0L,
        )
        dao.upsertSyncState(fresh)
        return fresh
    }

    private suspend fun refreshRecordsLocked(recordNames: List<String>, ownerRecordName: String) {
        if (recordNames.isEmpty()) return
        val raw = callWithAuthRetry {
            Icloudcore.lookupRemindersRecords(
                "private",
                DEFAULT_ZONE,
                ownerRecordName,
                JSONArray(recordNames).toString()
            )
        }
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (!json.optBoolean("success", false)) return
        val batch = RemindersJsonParser.parseChanges(json)
        if (batch.reminders.isNotEmpty()) dao.mergeServerReminders(batch.reminders)
        if (batch.lists.isNotEmpty()) dao.upsertLists(batch.lists)
        if (batch.alarms.isNotEmpty()) dao.upsertAlarms(batch.alarms)
        if (batch.triggers.isNotEmpty()) dao.upsertTriggers(batch.triggers)
        if (batch.attachments.isNotEmpty()) dao.upsertAttachments(batch.attachments)
        if (batch.recurrenceRules.isNotEmpty()) dao.upsertRecurrenceRules(batch.recurrenceRules)
        if (batch.hashtags.isNotEmpty()) dao.upsertHashtags(batch.hashtags)
    }

    private suspend fun callWithAuthRetry(block: () -> String): String {
        val first = block()
        val json = runCatching { JSONObject(first) }.getOrNull()
        if (json != null && !json.optBoolean("success", true)) {
            val code = json.optString("errorCode")
            val httpStatus = json.optInt("httpStatus", 0)
            if (code == "AUTH_EXPIRED" || httpStatus == 401 || httpStatus == 421) {
                Log.w(TAG, "Reminders Go call returned auth error ($code/$httpStatus); rebuilding session once")
                val rebuilt = ensureGoSession(force = true)
                if (rebuilt.isSuccess) {
                    return block()
                }
            }
        }
        return first
    }

    companion object {
        private const val TAG = "RemindersRepository"
        const val DEFAULT_ZONE = "Reminders"
        const val PRIVATE_ZONE_KEY = "private:Reminders"
        private const val ERR_CONFLICT = "CONFLICT"
    }
}
