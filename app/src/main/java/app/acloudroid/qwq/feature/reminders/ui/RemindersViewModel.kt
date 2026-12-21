package app.acloudroid.qwq.feature.reminders.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.data.settings.RemindersPriorityAlarmBinding
import app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler
import app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmService
import app.acloudroid.qwq.feature.reminders.data.ReminderAlarmEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderAlarmTimeResolver
import app.acloudroid.qwq.feature.reminders.data.ReminderAlarmTriggerEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderAssignmentEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderAttachmentEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderDraft
import app.acloudroid.qwq.feature.reminders.data.ReminderEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderHashtagEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderListEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderRecurrenceRuleEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderShareEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderShareParticipant
import app.acloudroid.qwq.feature.reminders.data.RemindersJsonParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone

sealed interface ReminderFilter {
    data object Today : ReminderFilter
    data object Scheduled : ReminderFilter
    data object All : ReminderFilter
    data object Flagged : ReminderFilter
    data object Urgent : ReminderFilter
    data object AssignedToMe : ReminderFilter
    data object Completed : ReminderFilter
    data class CustomList(val recordName: String) : ReminderFilter
    data class Tag(val tagName: String) : ReminderFilter
}

data class ReminderListShareInfo(
    val listRecordName: String,
    val isShared: Boolean,
    val isIncomingShared: Boolean,
    val ownerDisplayName: String,
    val shareUrl: String,
    val isReadOnly: Boolean,
    val participants: List<ReminderShareParticipant>,
    val myParticipantId: String,
)

data class ReminderUiItem(
    val entity: ReminderEntity,
    val listName: String,
    val listColorHex: String,
    val isSharedList: Boolean,
    val isReadOnlyShared: Boolean,
    val dateTrigger: ReminderAlarmTriggerEntity?,
    val locationTrigger: ReminderAlarmTriggerEntity?,
    val vehicleTrigger: ReminderAlarmTriggerEntity?,
    val recurrenceRule: ReminderRecurrenceRuleEntity?,
    val attachments: List<ReminderAttachmentEntity>,
    val urlAttachment: ReminderAttachmentEntity?,
    val imageAttachments: List<ReminderAttachmentEntity>,
    val hashtags: List<ReminderHashtagEntity>,
    val assignment: ReminderAssignmentEntity?,
    val assigneeDisplayName: String,
    val isAssignedToMe: Boolean,
    val subtasks: List<ReminderUiItem>,
    val hasContactHandles: Boolean,
    val prefersUrgentAlarm: Boolean,
    val effectiveStrongAlarm: Boolean,
    val isOverdue: Boolean,
    val isDueToday: Boolean,
)

data class RemindersDashboardState(
    val lists: List<ReminderListEntity> = emptyList(),
    val allItems: List<ReminderUiItem> = emptyList(),
    val todayCount: Int = 0,
    val scheduledCount: Int = 0,
    val allIncompleteCount: Int = 0,
    val flaggedCount: Int = 0,
    val urgentCount: Int = 0,
    val assignedToMeCount: Int = 0,
    val completedCount: Int = 0,
    val listIncompleteCounts: Map<String, Int> = emptyMap(),
    val shareInfoByList: Map<String, ReminderListShareInfo> = emptyMap(),
    val tagsWithCounts: List<Pair<String, Int>> = emptyList(),
    val globalStrongAlarmDefault: Boolean = false,
    val priorityAlarmBinding: RemindersPriorityAlarmBinding = RemindersPriorityAlarmBinding.OFF,
    val defaultAllDayHour: Int = 9,
    val defaultAllDayMinute: Int = 0,
)

class RemindersViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as IClouDroidApp).container
    private val repository = container.remindersRepository
    private val settings = container.appSettings

    val isChinaMainland: Boolean
        get() = repository.isChinaMainland

    private val _selectedFilter = MutableStateFlow<ReminderFilter>(ReminderFilter.Today)
    val selectedFilter: StateFlow<ReminderFilter> = _selectedFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _showCompleted = MutableStateFlow(false)
    val showCompleted: StateFlow<Boolean> = _showCompleted.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _pendingDeletedReminderIds = MutableStateFlow<Set<String>>(emptySet())
    private val _pendingDeletedListIds = MutableStateFlow<Set<String>>(emptySet())

    private val rawBaseDataFlow = combine(
        repository.observeActiveLists(),
        repository.observeAllActiveReminders(),
        repository.observeActiveAlarms(),
        repository.observeActiveTriggers(),
        repository.observeAllActiveAttachments(),
    ) { lists, reminders, alarms, triggers, attachments ->
        RawRemindersBundle(lists, reminders, alarms, triggers, attachments)
    }

    private val baseDataFlow = combine(
        rawBaseDataFlow,
        _pendingDeletedReminderIds,
        _pendingDeletedListIds,
    ) { bundle, hiddenReminders, hiddenLists ->
        if (hiddenReminders.isEmpty() && hiddenLists.isEmpty()) {
            bundle
        } else {
            bundle.copy(
                lists = bundle.lists.filterNot { it.recordName in hiddenLists },
                reminders = bundle.reminders.filterNot {
                    it.recordName in hiddenReminders || it.listRecordName in hiddenLists
                },
            )
        }
    }

    private val secondaryDataFlow = combine(
        repository.observeAllActiveRecurrenceRules(),
        repository.observeAllActiveHashtags(),
        repository.observeActiveShares(),
        repository.observeActiveAssignments(),
        repository.myOwnerRecordName,
    ) { rules, hashtags, shares, assignments, myOwner ->
        SecondaryRemindersBundle(rules, hashtags, shares, assignments, myOwner)
    }

    private val settingsFlow = combine(
        settings.remindersDefaultStrongAlarm,
        settings.remindersPriorityAlarmBinding,
        settings.remindersAllDayHour,
        settings.remindersAllDayMinute,
    ) { strong, binding, hour, minute ->
        RemindersSettingsSnapshot(strong, binding, hour, minute)
    }

    val dashboardState: StateFlow<RemindersDashboardState> = combine(
        baseDataFlow,
        secondaryDataFlow,
        settingsFlow,
    ) { bundle, secondary, cfg ->
        buildDashboardState(
            bundle = bundle,
            secondary = secondary,
            globalStrong = cfg.globalStrong,
            priorityBinding = cfg.priorityBinding,
            allDayHour = cfg.allDayHour,
            allDayMinute = cfg.allDayMinute,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RemindersDashboardState()
    )

    val filteredItems: StateFlow<List<ReminderUiItem>> = combine(
        dashboardState,
        selectedFilter,
        searchQuery,
        showCompleted,
    ) { dash, filter, query, includeCompleted ->
        val q = query.trim().lowercase()
        val matched = dash.allItems.filter { item ->
            val matchesFilter = when (filter) {
                ReminderFilter.Today -> !item.entity.completed && (item.isDueToday || item.isOverdue)
                ReminderFilter.Scheduled -> !item.entity.completed && item.entity.dueDate > 0L
                ReminderFilter.All -> includeCompleted || !item.entity.completed
                ReminderFilter.Flagged -> !item.entity.completed && item.entity.flagged
                ReminderFilter.Urgent -> !item.entity.completed && isUrgentItem(item)
                ReminderFilter.AssignedToMe -> !item.entity.completed && item.isAssignedToMe
                ReminderFilter.Completed -> item.entity.completed
                is ReminderFilter.CustomList ->
                    item.entity.listRecordName == filter.recordName && (includeCompleted || !item.entity.completed)
                is ReminderFilter.Tag ->
                    (includeCompleted || !item.entity.completed) &&
                        item.hashtags.any { it.name.equals(filter.tagName, ignoreCase = true) }
            }
            if (!matchesFilter) return@filter false
            if (q.isEmpty()) return@filter true
            item.entity.title.lowercase().contains(q) ||
                item.entity.notes.lowercase().contains(q) ||
                item.listName.lowercase().contains(q) ||
                item.assigneeDisplayName.lowercase().contains(q) ||
                item.hashtags.any { it.name.lowercase().contains(q) } ||
                item.urlAttachment?.urlString?.lowercase()?.contains(q) == true ||
                item.subtasks.any { it.entity.title.lowercase().contains(q) }
        }

        // Hide subtasks whose parent is already shown in the same result set so they render nested
        val visibleUuids = matched.map { normalizeUuid(it.entity.uuid) }.toSet()
        val deduped = matched.filter { item ->
            val parentUuid = normalizeUuid(item.entity.parentReminderId)
            parentUuid.isEmpty() || parentUuid !in visibleUuids
        }

        if (filter is ReminderFilter.CustomList) {
            val list = dash.lists.firstOrNull { it.recordName == filter.recordName }
            val orderIds = RemindersJsonParser.parseJsonStringList(list?.reminderIdsJson.orEmpty())
            val orderMap = orderIds.mapIndexed { idx, id -> normalizeUuid(id) to idx }.toMap()
            deduped.sortedWith(
                compareBy<ReminderUiItem> { it.entity.completed }
                    .thenBy { orderMap[normalizeUuid(it.entity.uuid)] ?: Int.MAX_VALUE }
                    .thenBy { it.entity.creationDate }
            )
        } else {
            deduped
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    init {
        viewModelScope.launch {
            repository.wipeGeneration.collect { gen ->
                if (gen > 0L) {
                    _selectedFilter.value = ReminderFilter.Today
                    _searchQuery.value = ""
                    _statusMessage.value = null
                }
            }
        }
    }

    fun selectFilter(filter: ReminderFilter) {
        _selectedFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleShowCompleted() {
        _showCompleted.value = !_showCompleted.value
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun syncIfStale() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val res = repository.syncIncrementalIfStale()
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.message
            }
            _isSyncing.value = false
        }
    }

    fun syncNow(forceFull: Boolean = false) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val res = repository.syncIncremental(forceFull = forceFull)
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.message
            }
            _isSyncing.value = false
        }
    }

    fun toggleComplete(recordName: String, completed: Boolean) {
        viewModelScope.launch {
            val res = repository.toggleComplete(recordName, completed)
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.message
            }
        }
    }

    fun saveReminder(draft: ReminderDraft, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _isSaving.value = true
            val res = repository.saveReminder(draft)
            _isSaving.value = false
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.message
                onDone(false)
            } else {
                onDone(true)
            }
        }
    }

    fun deleteReminder(recordName: String, onDone: () -> Unit = {}) {
        if (recordName in _pendingDeletedReminderIds.value) {
            onDone()
            return
        }
        val appCtx = getApplication<Application>()
        _pendingDeletedReminderIds.value = _pendingDeletedReminderIds.value + recordName
        onDone()
        container.undoBannerController.show(
            message = appCtx.getString(app.acloudroid.qwq.R.string.undo_msg_reminder_deleted),
            actionLabel = appCtx.getString(app.acloudroid.qwq.R.string.action_undo),
            onUndo = {
                _pendingDeletedReminderIds.value = _pendingDeletedReminderIds.value - recordName
            },
            onCommit = {
                viewModelScope.launch {
                    _isSaving.value = true
                    val res = repository.deleteReminder(recordName)
                    _isSaving.value = false
                    _pendingDeletedReminderIds.value = _pendingDeletedReminderIds.value - recordName
                    if (res.isFailure) {
                        _statusMessage.value = res.exceptionOrNull()?.message
                    }
                }
            }
        )
    }

    fun snoozeReminder(recordName: String, minutes: Int) {
        viewModelScope.launch {
            repository.snoozeReminder(recordName, minutes)
        }
    }

    fun upsertList(
        recordName: String?,
        name: String,
        colorHex: String,
        symbolicColor: String,
        badgeEmoji: String = "",
        onDone: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            _isSaving.value = true
            val res = repository.upsertList(recordName, name, colorHex, symbolicColor, badgeEmoji)
            _isSaving.value = false
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.message
                onDone(false)
            } else {
                onDone(true)
            }
        }
    }

    fun reorderInList(listRecordName: String, orderedUuids: List<String>) {
        viewModelScope.launch {
            val res = repository.reorderRemindersInList(listRecordName, orderedUuids)
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.message
            }
        }
    }

    fun deleteList(recordName: String) {
        if (recordName in _pendingDeletedListIds.value) return
        val appCtx = getApplication<Application>()
        _pendingDeletedListIds.value = _pendingDeletedListIds.value + recordName
        if ((_selectedFilter.value as? ReminderFilter.CustomList)?.recordName == recordName) {
            _selectedFilter.value = ReminderFilter.All
        }
        container.undoBannerController.show(
            message = appCtx.getString(app.acloudroid.qwq.R.string.undo_msg_reminder_list_deleted),
            actionLabel = appCtx.getString(app.acloudroid.qwq.R.string.action_undo),
            onUndo = {
                _pendingDeletedListIds.value = _pendingDeletedListIds.value - recordName
            },
            onCommit = {
                viewModelScope.launch {
                    val res = repository.deleteList(recordName)
                    _pendingDeletedListIds.value = _pendingDeletedListIds.value - recordName
                    if (res.isFailure) {
                        _statusMessage.value = res.exceptionOrNull()?.message
                    }
                }
            }
        )
    }

    fun uploadAttachment(reminderRecordName: String, uri: Uri, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _isSaving.value = true
            val res = repository.uploadImageAttachment(reminderRecordName, uri)
            _isSaving.value = false
            if (res.isFailure) {
                _statusMessage.value = res.exceptionOrNull()?.message
                onDone(false)
            } else {
                onDone(true)
            }
        }
    }

    fun testRingAlarm(item: ReminderUiItem) {
        val ctx = getApplication<Application>()
        val nowMs = System.currentTimeMillis()
        ReminderAlarmService.start(
            context = ctx,
            recordName = item.entity.recordName,
            title = item.entity.title,
            notes = item.entity.notes,
            listName = item.listName,
            triggerAtMs = nowMs,
        )
        val intent = android.content.Intent(ctx, app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmActivity::class.java).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME, item.entity.recordName)
            putExtra(ReminderAlarmScheduler.EXTRA_TRIGGER_AT_MS, nowMs)
            putExtra(app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmActivity.EXTRA_TITLE, item.entity.title)
            putExtra(app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmActivity.EXTRA_NOTES, item.entity.notes)
            putExtra(app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmActivity.EXTRA_LIST_NAME, item.listName)
        }
        ctx.startActivity(intent)
    }

    fun rescheduleAlarmsNow() {
        viewModelScope.launch {
            ReminderAlarmScheduler.rescheduleAll(getApplication())
        }
    }

    private fun isUrgentItem(item: ReminderUiItem): Boolean {
        return item.prefersUrgentAlarm || (item.entity.dueDate > 0L && item.effectiveStrongAlarm)
    }

    private fun buildDashboardState(
        bundle: RawRemindersBundle,
        secondary: SecondaryRemindersBundle,
        globalStrong: Boolean,
        priorityBinding: RemindersPriorityAlarmBinding,
        allDayHour: Int,
        allDayMinute: Int,
    ): RemindersDashboardState {
        val listById = bundle.lists.associateBy { it.recordName }
        val alarmsByReminder = bundle.alarms.groupBy { it.reminderRecordName }
        val triggerByAlarm = bundle.triggers.associateBy { it.alarmRecordName }
        val attachmentsByReminder = bundle.attachments.groupBy { it.reminderRecordName }
        val ruleByReminder = secondary.rules.associateBy { it.reminderRecordName }
        val hashtagsByReminder = secondary.hashtags.groupBy { it.reminderRecordName }
        val assignmentByReminder = secondary.assignments.associateBy { it.reminderRecordName }
        val shareByRootList = secondary.shares.associateBy { it.rootRecordName }
        val shareByRecordName = secondary.shares.associateBy { it.recordName }

        // Build per-list share info
        val shareInfoByList = mutableMapOf<String, ReminderListShareInfo>()
        for (list in bundle.lists) {
            val share = shareByRootList[list.recordName]
                ?: list.shareRecordName.takeIf { it.isNotBlank() }?.let { shareByRecordName[it] }
            val isShared = list.scope == "shared" || share != null || list.shareRecordName.isNotBlank()
            if (isShared) {
                val participants = share?.let { RemindersJsonParser.parseParticipants(it.participantsJson) }.orEmpty()
                val myOwner = secondary.myOwnerRecordName
                val me = participants.firstOrNull {
                    myOwner.isNotBlank() && it.userRecordName.equals(myOwner, ignoreCase = true)
                } ?: if (list.scope == "shared") {
                    participants.firstOrNull { !it.type.equals("OWNER", ignoreCase = true) }
                } else {
                    participants.firstOrNull { it.type.equals("OWNER", ignoreCase = true) }
                }
                val isReadOnly = list.scope == "shared" && (
                    share?.sharePermission.equals("READ_ONLY", ignoreCase = true) ||
                        me?.permission.equals("READ_ONLY", ignoreCase = true) == true
                    )
                val ownerName = share?.ownerDisplayName?.takeIf { it.isNotBlank() }
                    ?: participants.firstOrNull { it.type.equals("OWNER", ignoreCase = true) }?.displayName.orEmpty()
                val shareUrl = share?.shareUrl?.takeIf { it.isNotBlank() } ?: list.shareUrl
                shareInfoByList[list.recordName] = ReminderListShareInfo(
                    listRecordName = list.recordName,
                    isShared = true,
                    isIncomingShared = list.scope == "shared",
                    ownerDisplayName = ownerName,
                    shareUrl = shareUrl,
                    isReadOnly = isReadOnly,
                    participants = participants,
                    myParticipantId = me?.participantId.orEmpty(),
                )
            }
        }

        val nowMs = System.currentTimeMillis()
        val todayCal = Calendar.getInstance()
        val todayYear = todayCal.get(Calendar.YEAR)
        val todayDayOfYear = todayCal.get(Calendar.DAY_OF_YEAR)
        val startOfTodayMs = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val flatItems = bundle.reminders.map { rem ->
            val list = listById[rem.listRecordName]
            val listShare = shareInfoByList[rem.listRecordName]
            val remAlarms = alarmsByReminder[rem.recordName].orEmpty()
            val remTriggers = remAlarms.mapNotNull { triggerByAlarm[it.recordName] }
            val dateTrigger = remTriggers.firstOrNull { it.triggerType.equals("Date", ignoreCase = true) }
            val locationTrigger = remTriggers.firstOrNull { it.triggerType.equals("Location", ignoreCase = true) }
            val vehicleTrigger = remTriggers.firstOrNull { it.triggerType.equals("Vehicle", ignoreCase = true) }
            val remAttachments = attachmentsByReminder[rem.recordName].orEmpty()
            val urlAttachment = remAttachments.firstOrNull {
                it.attachmentType.equals("URL", ignoreCase = true) ||
                    (it.urlString.isNotBlank() && it.downloadUrl.isBlank())
            }
            val imageAttachments = remAttachments.filter { it.downloadUrl.isNotBlank() }
            val remHashtags = hashtagsByReminder[rem.recordName].orEmpty()
            val assignment = assignmentByReminder[rem.recordName]
            val assigneeName = if (assignment != null && assignment.assigneeParticipantId.isNotBlank()) {
                listShare?.participants
                    ?.firstOrNull { it.participantId.equals(assignment.assigneeParticipantId, ignoreCase = true) }
                    ?.displayName
                    .orEmpty()
            } else {
                ""
            }
            val isAssignedToMe = assignment != null &&
                assignment.assigneeParticipantId.isNotBlank() &&
                listShare != null &&
                listShare.myParticipantId.isNotBlank() &&
                assignment.assigneeParticipantId.equals(listShare.myParticipantId, ignoreCase = true)
            val hasContacts = rem.contactHandlesJson.isNotBlank() &&
                rem.contactHandlesJson != "{}" &&
                rem.contactHandlesJson != "null"

            val effectiveStrong = ReminderAlarmTimeResolver.resolveStrongAlarm(
                priority = rem.priority,
                strongAlarmOverride = rem.strongAlarmOverride,
                globalStrongAlarmDefault = globalStrong,
                priorityAlarmBinding = priorityBinding,
                prefersUrgentAlarm = rem.prefersUrgentAlarm,
            )

            var isToday = false
            var isOverdue = false
            if (!rem.completed && rem.dueDate > 0L) {
                if (rem.allDay) {
                    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = rem.dueDate }
                    val localCal = Calendar.getInstance().apply {
                        clear()
                        set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
                        set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
                        set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
                    }
                    isToday = localCal.get(Calendar.YEAR) == todayYear &&
                        localCal.get(Calendar.DAY_OF_YEAR) == todayDayOfYear
                    isOverdue = localCal.timeInMillis < startOfTodayMs
                } else {
                    val dueCal = Calendar.getInstance().apply { timeInMillis = rem.dueDate }
                    isToday = dueCal.get(Calendar.YEAR) == todayYear &&
                        dueCal.get(Calendar.DAY_OF_YEAR) == todayDayOfYear
                    isOverdue = rem.dueDate < nowMs
                }
            }

            ReminderUiItem(
                entity = rem,
                listName = list?.name.orEmpty(),
                listColorHex = list?.colorHex ?: "#007AFF",
                isSharedList = listShare != null,
                isReadOnlyShared = listShare?.isReadOnly == true,
                dateTrigger = dateTrigger,
                locationTrigger = locationTrigger,
                vehicleTrigger = vehicleTrigger,
                recurrenceRule = ruleByReminder[rem.recordName],
                attachments = remAttachments,
                urlAttachment = urlAttachment,
                imageAttachments = imageAttachments,
                hashtags = remHashtags,
                assignment = assignment,
                assigneeDisplayName = assigneeName,
                isAssignedToMe = isAssignedToMe,
                subtasks = emptyList(),
                hasContactHandles = hasContacts,
                prefersUrgentAlarm = rem.prefersUrgentAlarm,
                effectiveStrongAlarm = effectiveStrong,
                isOverdue = isOverdue,
                isDueToday = isToday,
            )
        }

        // Attach subtasks to their parent reminder
        val childrenByParent = flatItems
            .filter { it.entity.parentReminderId.isNotBlank() }
            .groupBy { normalizeUuid(it.entity.parentReminderId) }

        val uiItems = flatItems.map { item ->
            val children = childrenByParent[normalizeUuid(item.entity.uuid)].orEmpty()
                .sortedWith(compareBy<ReminderUiItem> { it.entity.completed }.thenBy { it.entity.creationDate })
            if (children.isEmpty()) item else item.copy(subtasks = children)
        }

        val incomplete = uiItems.filter { !it.entity.completed }
        val countsByList = incomplete.groupingBy { it.entity.listRecordName }.eachCount()

        // Aggregate unique hashtag names with incomplete reminder counts
        val activeReminderByRecord = uiItems.associateBy { it.entity.recordName }
        val tagDisplayNames = linkedMapOf<String, String>()
        val tagCounts = mutableMapOf<String, Int>()
        secondary.hashtags.forEach { tag ->
            val clean = tag.name.trim()
            if (clean.isEmpty()) return@forEach
            val rem = activeReminderByRecord[tag.reminderRecordName] ?: return@forEach
            val key = clean.lowercase()
            tagDisplayNames.putIfAbsent(key, clean)
            val prev = tagCounts[key] ?: 0
            tagCounts[key] = if (!rem.entity.completed) prev + 1 else prev
        }
        val tagsWithCounts = tagDisplayNames.entries
            .map { (k, display) -> display to (tagCounts[k] ?: 0) }
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase() })

        // Sort lists: private lists first, shared lists cleanly grouped at the end
        val sortedLists = bundle.lists
            .filter { !it.isGroup }
            .sortedWith(compareBy<ReminderListEntity> { it.scope == "shared" }.thenBy { it.creationTime }.thenBy { it.name })

        return RemindersDashboardState(
            lists = sortedLists,
            allItems = uiItems,
            todayCount = incomplete.count { it.isDueToday || it.isOverdue },
            scheduledCount = incomplete.count { it.entity.dueDate > 0L },
            allIncompleteCount = incomplete.size,
            flaggedCount = incomplete.count { it.entity.flagged },
            urgentCount = incomplete.count { isUrgentItem(it) },
            assignedToMeCount = incomplete.count { it.isAssignedToMe },
            completedCount = uiItems.count { it.entity.completed },
            listIncompleteCounts = countsByList,
            shareInfoByList = shareInfoByList,
            tagsWithCounts = tagsWithCounts,
            globalStrongAlarmDefault = globalStrong,
            priorityAlarmBinding = priorityBinding,
            defaultAllDayHour = allDayHour,
            defaultAllDayMinute = allDayMinute,
        )
    }

    private fun normalizeUuid(id: String): String =
        id.trim().removePrefix("Reminder/").uppercase()

    private data class RemindersSettingsSnapshot(
        val globalStrong: Boolean,
        val priorityBinding: RemindersPriorityAlarmBinding,
        val allDayHour: Int,
        val allDayMinute: Int,
    )

    private data class RawRemindersBundle(
        val lists: List<ReminderListEntity>,
        val reminders: List<ReminderEntity>,
        val alarms: List<ReminderAlarmEntity>,
        val triggers: List<ReminderAlarmTriggerEntity>,
        val attachments: List<ReminderAttachmentEntity>,
    )

    private data class SecondaryRemindersBundle(
        val rules: List<ReminderRecurrenceRuleEntity>,
        val hashtags: List<ReminderHashtagEntity>,
        val shares: List<ReminderShareEntity>,
        val assignments: List<ReminderAssignmentEntity>,
        val myOwnerRecordName: String,
    )
}
