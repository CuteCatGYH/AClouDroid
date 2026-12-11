package app.acloudroid.qwq.feature.reminders.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SubdirectoryArrowRight
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.settings.RemindersPriorityAlarmBinding
import app.acloudroid.qwq.feature.reminders.data.RecurrenceCalculator
import app.acloudroid.qwq.feature.reminders.data.ReminderAlarmTimeResolver
import app.acloudroid.qwq.feature.reminders.data.ReminderDraft
import app.acloudroid.qwq.feature.reminders.data.ReminderEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderListEntity
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppBottomSheet
import app.acloudroid.qwq.ui.design.AppGroupDivider
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppSwitch
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.AppTextField
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReminderEditorSheet(
    editingItem: ReminderUiItem?,
    parentReminder: ReminderUiItem? = null,
    lists: List<ReminderListEntity>,
    shareInfoByList: Map<String, ReminderListShareInfo> = emptyMap(),
    defaultListRecordName: String,
    defaultTagName: String? = null,
    defaultFlagged: Boolean,
    defaultToday: Boolean,
    defaultUrgent: Boolean = false,
    defaultAllDayHour: Int,
    defaultAllDayMinute: Int,
    globalStrongAlarmDefault: Boolean,
    priorityAlarmBinding: RemindersPriorityAlarmBinding = RemindersPriorityAlarmBinding.OFF,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (ReminderDraft) -> Unit,
    onDelete: (String) -> Unit,
    onUploadImage: (String, Uri) -> Unit,
    onTestRing: (ReminderUiItem) -> Unit,
    onAddSubtask: ((ReminderUiItem) -> Unit)? = null,
    onToggleSubtaskComplete: ((ReminderUiItem) -> Unit)? = null,
    onClickSubtask: ((ReminderUiItem) -> Unit)? = null,
) {
    val context = LocalContext.current
    val initialCal = remember(editingItem, defaultToday) {
        Calendar.getInstance().apply {
            val entity = editingItem?.entity
            val trig = editingItem?.dateTrigger
            when {
                trig != null && trig.year > 0 -> {
                    set(Calendar.YEAR, trig.year)
                    set(Calendar.MONTH, (trig.month - 1).coerceIn(0, 11))
                    set(Calendar.DAY_OF_MONTH, trig.day.coerceIn(1, 31))
                    set(Calendar.HOUR_OF_DAY, trig.hour.coerceIn(0, 23))
                    set(Calendar.MINUTE, trig.minute.coerceIn(0, 59))
                }
                entity != null && entity.dueDate > 0L && entity.allDay -> {
                    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = entity.dueDate }
                    set(Calendar.YEAR, utc.get(Calendar.YEAR))
                    set(Calendar.MONTH, utc.get(Calendar.MONTH))
                    set(Calendar.DAY_OF_MONTH, utc.get(Calendar.DAY_OF_MONTH))
                    set(Calendar.HOUR_OF_DAY, defaultAllDayHour)
                    set(Calendar.MINUTE, defaultAllDayMinute)
                }
                entity != null && entity.dueDate > 0L -> {
                    timeInMillis = entity.dueDate
                }
                else -> {
                    add(Calendar.HOUR_OF_DAY, 1)
                    set(Calendar.MINUTE, 0)
                }
            }
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    var title by remember(editingItem, parentReminder) { mutableStateOf(editingItem?.entity?.title.orEmpty()) }
    var notes by remember(editingItem, parentReminder) { mutableStateOf(editingItem?.entity?.notes.orEmpty()) }
    var urlString by remember(editingItem, parentReminder) {
        mutableStateOf(editingItem?.urlAttachment?.urlString.orEmpty())
    }
    var selectedListId by remember(editingItem, parentReminder, defaultListRecordName) {
        mutableStateOf(
            parentReminder?.entity?.listRecordName?.takeIf { it.isNotBlank() }
                ?: editingItem?.entity?.listRecordName?.takeIf { it.isNotBlank() }
                ?: defaultListRecordName.ifBlank { lists.firstOrNull()?.recordName.orEmpty() }
        )
    }
    var hasDueDate by remember(editingItem, defaultToday, defaultUrgent) {
        mutableStateOf(editingItem?.entity?.dueDate?.let { it > 0L } ?: (defaultToday || defaultUrgent))
    }
    var allDay by remember(editingItem) { mutableStateOf(editingItem?.entity?.allDay ?: false) }
    var dueYear by remember(editingItem) { mutableIntStateOf(initialCal.get(Calendar.YEAR)) }
    var dueMonth by remember(editingItem) { mutableIntStateOf(initialCal.get(Calendar.MONTH) + 1) }
    var dueDay by remember(editingItem) { mutableIntStateOf(initialCal.get(Calendar.DAY_OF_MONTH)) }
    var dueHour by remember(editingItem) { mutableIntStateOf(initialCal.get(Calendar.HOUR_OF_DAY)) }
    var dueMinute by remember(editingItem) { mutableIntStateOf(initialCal.get(Calendar.MINUTE)) }

    var earlyAlertMinutes by remember(editingItem) {
        mutableIntStateOf(editingItem?.entity?.earlyAlertMinutes ?: 0)
    }

    var flagged by remember(editingItem, defaultFlagged) {
        mutableStateOf(editingItem?.entity?.flagged ?: defaultFlagged)
    }
    var priority by remember(editingItem) {
        mutableIntStateOf(editingItem?.entity?.priority ?: ReminderEntity.PRIORITY_NONE)
    }
    var urgentEnabled by remember(editingItem, defaultUrgent) {
        mutableStateOf(editingItem?.prefersUrgentAlarm ?: defaultUrgent)
    }
    var strongAlarmOverride by remember(editingItem) {
        mutableIntStateOf(editingItem?.entity?.strongAlarmOverride ?: ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT)
    }
    val initialAssigneeId = remember(editingItem) {
        editingItem?.assignment?.assigneeParticipantId.orEmpty()
    }
    var selectedAssigneeId by remember(editingItem) { mutableStateOf(initialAssigneeId) }
    val activeShareInfo = shareInfoByList[selectedListId]
    val isReadOnly = editingItem?.isReadOnlyShared == true || activeShareInfo?.isReadOnly == true
    var recurrenceFreq by remember(editingItem) {
        mutableIntStateOf(editingItem?.recurrenceRule?.frequency ?: -1) // -1 = none
    }
    var recurrenceInterval by remember(editingItem) {
        mutableIntStateOf((editingItem?.recurrenceRule?.interval ?: 1).coerceAtLeast(1))
    }
    var recurrenceEndDateMs by remember(editingItem) {
        mutableLongStateOf(editingItem?.recurrenceRule?.endDate ?: 0L)
    }

    val initialTags = remember(editingItem, defaultTagName) {
        val existing = editingItem?.hashtags?.map { it.name.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        if (existing.isNotEmpty() || editingItem != null) {
            existing
        } else {
            listOfNotNull(defaultTagName?.trim()?.takeIf { it.isNotEmpty() })
        }
    }
    var tags by remember(editingItem, defaultTagName) { mutableStateOf(initialTags) }
    var tagInput by remember { mutableStateOf("") }

    var showDeleteConfirm by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null && editingItem != null) {
            onUploadImage(editingItem.entity.recordName, uri)
        }
    }

    val sheetTitle = when {
        parentReminder != null -> stringResource(R.string.reminders_new_subtask_title)
        editingItem == null -> stringResource(R.string.reminders_new_title)
        else -> stringResource(R.string.reminders_edit_title)
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = sheetTitle,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isReadOnly) {
                AppGroupedCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)) {
                    Text(
                        text = stringResource(R.string.reminders_shared_readonly_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                    )
                }
            }

            if (parentReminder != null) {
                AppGroupedCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.SubdirectoryArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.reminders_subtask_of, parentReminder.entity.title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            AppTextField(
                value = title,
                onValueChange = { title = it },
                label = stringResource(R.string.reminders_field_title),
                placeholder = stringResource(R.string.reminders_field_title_hint),
                singleLine = true,
            )

            AppTextField(
                value = notes,
                onValueChange = { notes = it },
                label = stringResource(R.string.reminders_field_notes),
                placeholder = stringResource(R.string.reminders_field_notes_hint),
                singleLine = false,
            )

            // URL attachment field
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    AppTextField(
                        value = urlString,
                        onValueChange = { urlString = it },
                        label = stringResource(R.string.reminders_field_url),
                        placeholder = stringResource(R.string.reminders_field_url_hint),
                        singleLine = true,
                    )
                }
                if (urlString.isNotBlank()) {
                    AppTextActionButton(
                        text = stringResource(R.string.reminders_open_url),
                        onClick = { openExternalUrl(context, urlString) },
                    )
                }
            }

            // Target List selector (hidden when creating a subtask, which inherits parent's list)
            if (lists.isNotEmpty() && parentReminder == null) {
                Text(
                    text = stringResource(R.string.reminders_field_list),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    lists.forEach { list ->
                        val dotColor = parseHexColorOrDefault(list.colorHex)
                        FilterChip(
                            selected = selectedListId == list.recordName,
                            onClick = { selectedListId = list.recordName },
                            leadingIcon = {
                                if (list.badgeEmoji.isNotBlank()) {
                                    Text(list.badgeEmoji, style = MaterialTheme.typography.labelMedium)
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                }
                            },
                            label = { Text(list.name.ifBlank { stringResource(R.string.reminders_default_list) }) }
                        )
                    }
                }
            }

            // Date, Time, Early Alert, Alarm Mode & Recurrence card
            AppGroupedCard {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.reminders_field_due_date), style = MaterialTheme.typography.bodyLarge)
                        }
                        AppSwitch(checked = hasDueDate, onCheckedChange = { hasDueDate = it })
                    }

                    if (hasDueDate) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppSecondaryButton(
                                onClick = {
                                    DatePickerDialog(
                                        context,
                                        { _, y, m, d ->
                                            dueYear = y
                                            dueMonth = m + 1
                                            dueDay = d
                                        },
                                        dueYear,
                                        dueMonth - 1,
                                        dueDay
                                    ).show()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(String.format(Locale.getDefault(), "%04d-%02d-%02d", dueYear, dueMonth, dueDay))
                            }
                            if (!allDay) {
                                AppSecondaryButton(
                                    onClick = {
                                        TimePickerDialog(
                                            context,
                                            { _, h, min ->
                                                dueHour = h
                                                dueMinute = min
                                            },
                                            dueHour,
                                            dueMinute,
                                            true
                                        ).show()
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(String.format(Locale.getDefault(), "%02d:%02d", dueHour, dueMinute))
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(10.dp))
                                Text(stringResource(R.string.reminders_field_all_day), style = MaterialTheme.typography.bodyMedium)
                            }
                            AppSwitch(checked = allDay, onCheckedChange = { if (!isReadOnly) allDay = it })
                        }

                        // Apple iOS 26 / macOS 26 Urgent toggle (available for both personal & shared timed reminders)
                        if (!allDay) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Alarm,
                                        contentDescription = null,
                                        tint = if (urgentEnabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = stringResource(R.string.reminders_field_urgent),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (urgentEnabled) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                        Text(
                                            text = stringResource(R.string.reminders_field_urgent_desc),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                AppSwitch(
                                    checked = urgentEnabled,
                                    onCheckedChange = { if (!isReadOnly) urgentEnabled = it },
                                )
                            }
                        }

                        AppGroupDivider(Modifier.padding(vertical = 8.dp))

                        // Early Reminder selector (DueDateDeltaAlertsData)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.reminders_field_early_alert),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val earlyPresets = buildList {
                                add(0 to stringResource(R.string.reminders_early_none))
                                add(5 to stringResource(R.string.reminders_early_5m))
                                add(15 to stringResource(R.string.reminders_early_15m))
                                add(30 to stringResource(R.string.reminders_early_30m))
                                add(60 to stringResource(R.string.reminders_early_1h))
                                add(1440 to stringResource(R.string.reminders_early_1d))
                                val presetVals = setOf(0, 5, 15, 30, 60, 1440)
                                if (earlyAlertMinutes > 0 && earlyAlertMinutes !in presetVals) {
                                    add(earlyAlertMinutes to stringResource(R.string.reminders_early_custom, earlyAlertMinutes))
                                }
                            }
                            earlyPresets.forEach { (mins, label) ->
                                FilterChip(
                                    selected = earlyAlertMinutes == mins,
                                    onClick = { earlyAlertMinutes = mins },
                                    label = { Text(label) }
                                )
                            }
                        }

                        AppGroupDivider(Modifier.padding(vertical = 8.dp))

                        // Alarm Mode (Normal Notification vs Strong Alarm / Apple Urgent)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.reminders_field_alarm_mode),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val defaultResolvedStrong = ReminderAlarmTimeResolver.resolveStrongAlarm(
                                priority = priority,
                                strongAlarmOverride = ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT,
                                globalStrongAlarmDefault = globalStrongAlarmDefault,
                                priorityAlarmBinding = priorityAlarmBinding,
                                prefersUrgentAlarm = urgentEnabled && !allDay,
                            )
                            val defaultLabel = if (priorityAlarmBinding != RemindersPriorityAlarmBinding.OFF) {
                                if (defaultResolvedStrong) {
                                    stringResource(R.string.reminders_alarm_mode_by_priority_strong)
                                } else {
                                    stringResource(R.string.reminders_alarm_mode_by_priority_normal)
                                }
                            } else if (defaultResolvedStrong) {
                                stringResource(R.string.reminders_alarm_mode_default_strong)
                            } else {
                                stringResource(R.string.reminders_alarm_mode_default_normal)
                            }
                            FilterChip(
                                selected = strongAlarmOverride == ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT,
                                onClick = { strongAlarmOverride = ReminderEntity.STRONG_ALARM_FOLLOW_DEFAULT },
                                label = { Text(defaultLabel) }
                            )
                            FilterChip(
                                selected = strongAlarmOverride == ReminderEntity.STRONG_ALARM_OFF,
                                onClick = { strongAlarmOverride = ReminderEntity.STRONG_ALARM_OFF },
                                label = { Text(stringResource(R.string.reminders_alarm_mode_normal)) }
                            )
                            FilterChip(
                                selected = strongAlarmOverride == ReminderEntity.STRONG_ALARM_ON,
                                onClick = { strongAlarmOverride = ReminderEntity.STRONG_ALARM_ON },
                                label = { Text(stringResource(R.string.reminders_alarm_mode_strong)) }
                            )
                        }

                        AppGroupDivider(Modifier.padding(vertical = 8.dp))

                        // Recurrence selector (frequency + interval + end date)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Repeat, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.reminders_field_repeat),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val options = listOf(
                                -1 to stringResource(R.string.reminders_repeat_none),
                                RecurrenceCalculator.FREQ_DAILY to stringResource(R.string.reminders_repeat_daily),
                                RecurrenceCalculator.FREQ_WEEKLY to stringResource(R.string.reminders_repeat_weekly),
                                RecurrenceCalculator.FREQ_MONTHLY to stringResource(R.string.reminders_repeat_monthly),
                                RecurrenceCalculator.FREQ_YEARLY to stringResource(R.string.reminders_repeat_yearly),
                            )
                            options.forEach { (freq, label) ->
                                FilterChip(
                                    selected = recurrenceFreq == freq,
                                    onClick = { recurrenceFreq = freq },
                                    label = { Text(label) }
                                )
                            }
                        }

                        if (recurrenceFreq >= 0) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.reminders_repeat_interval),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val intervals = buildList {
                                    addAll(listOf(1, 2, 3, 4))
                                    if (recurrenceInterval > 4) add(recurrenceInterval)
                                }
                                intervals.forEach { iv ->
                                    FilterChip(
                                        selected = recurrenceInterval == iv,
                                        onClick = { recurrenceInterval = iv },
                                        label = { Text(stringResource(R.string.reminders_repeat_every_n, iv)) }
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.reminders_repeat_end_date),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AppTextActionButton(
                                        text = if (recurrenceEndDateMs > 0L) {
                                            SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(recurrenceEndDateMs))
                                        } else {
                                            stringResource(R.string.reminders_repeat_end_never)
                                        },
                                        onClick = {
                                            val endCal = Calendar.getInstance().apply {
                                                if (recurrenceEndDateMs > 0L) {
                                                    timeInMillis = recurrenceEndDateMs
                                                } else {
                                                    set(Calendar.YEAR, dueYear)
                                                    set(Calendar.MONTH, dueMonth - 1)
                                                    set(Calendar.DAY_OF_MONTH, dueDay)
                                                    add(Calendar.MONTH, 1)
                                                }
                                            }
                                            DatePickerDialog(
                                                context,
                                                { _, y, m, d ->
                                                    val picked = Calendar.getInstance().apply {
                                                        clear()
                                                        set(Calendar.YEAR, y)
                                                        set(Calendar.MONTH, m)
                                                        set(Calendar.DAY_OF_MONTH, d)
                                                        set(Calendar.HOUR_OF_DAY, 23)
                                                        set(Calendar.MINUTE, 59)
                                                        set(Calendar.SECOND, 59)
                                                    }
                                                    recurrenceEndDateMs = picked.timeInMillis
                                                },
                                                endCal.get(Calendar.YEAR),
                                                endCal.get(Calendar.MONTH),
                                                endCal.get(Calendar.DAY_OF_MONTH),
                                            ).show()
                                        }
                                    )
                                    if (recurrenceEndDateMs > 0L) {
                                        AppTextActionButton(
                                            text = stringResource(R.string.reminders_repeat_end_clear),
                                            onClick = { recurrenceEndDateMs = 0L },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Hashtags (#标签) card
            AppGroupedCard {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Tag, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.reminders_field_tags),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    if (tags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            tags.forEach { tag ->
                                InputChip(
                                    selected = true,
                                    onClick = { tags = tags.filterNot { it.equals(tag, ignoreCase = true) } },
                                    label = { Text("#$tag") },
                                    trailingIcon = {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            AppTextField(
                                value = tagInput,
                                onValueChange = { tagInput = it },
                                placeholder = stringResource(R.string.reminders_tags_hint),
                                singleLine = true,
                            )
                        }
                        AppTextActionButton(
                            text = stringResource(R.string.reminders_tag_add),
                            onClick = {
                                val cleaned = tagInput.trim().removePrefix("#").trim()
                                if (cleaned.isNotEmpty() && tags.none { it.equals(cleaned, ignoreCase = true) }) {
                                    tags = tags + cleaned
                                }
                                tagInput = ""
                            },
                        )
                    }
                }
            }

            // Assignee selector (for shared lists with participants)
            if (activeShareInfo != null && activeShareInfo.participants.isNotEmpty()) {
                AppGroupedCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PersonOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.reminders_field_assignee),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = selectedAssigneeId.isBlank(),
                                onClick = { if (!isReadOnly) selectedAssigneeId = "" },
                                label = { Text(stringResource(R.string.reminders_assignee_none)) }
                            )
                            activeShareInfo.participants.forEach { p ->
                                val pid = p.participantId
                                if (pid.isNotBlank()) {
                                    FilterChip(
                                        selected = selectedAssigneeId.equals(pid, ignoreCase = true),
                                        onClick = { if (!isReadOnly) selectedAssigneeId = pid },
                                        label = { Text(p.displayName.ifBlank { pid.take(8) }) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Flagged & Priority card
            AppGroupedCard {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Flag, contentDescription = null, tint = Color(0xFFFF9500))
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.reminders_field_flagged), style = MaterialTheme.typography.bodyLarge)
                        }
                        AppSwitch(checked = flagged, onCheckedChange = { flagged = it })
                    }

                    AppGroupDivider(Modifier.padding(vertical = 8.dp))

                    Text(
                        text = stringResource(R.string.reminders_field_priority),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val priorities = listOf(
                            ReminderEntity.PRIORITY_NONE to stringResource(R.string.reminders_priority_none),
                            ReminderEntity.PRIORITY_LOW to stringResource(R.string.reminders_priority_low),
                            ReminderEntity.PRIORITY_MEDIUM to stringResource(R.string.reminders_priority_medium),
                            ReminderEntity.PRIORITY_HIGH to stringResource(R.string.reminders_priority_high),
                        )
                        priorities.forEach { (pVal, label) ->
                            FilterChip(
                                selected = priority == pVal,
                                onClick = { priority = pVal },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            // Subtasks section (for existing top-level reminders)
            if (editingItem != null && editingItem.entity.parentReminderId.isBlank()) {
                AppGroupedCard {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.SubdirectoryArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.reminders_subtasks_title, editingItem.subtasks.size),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                            if (onAddSubtask != null) {
                                AppTextActionButton(
                                    text = stringResource(R.string.reminders_add_subtask),
                                    onClick = { onAddSubtask(editingItem) },
                                )
                            }
                        }
                        if (editingItem.subtasks.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                editingItem.subtasks.forEach { sub ->
                                    val subDone = sub.entity.completed
                                    val subColor = parseHexColorOrDefault(sub.listColorHex)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onClickSubtask?.invoke(sub) }
                                            .padding(vertical = 4.dp, horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(if (subDone) subColor else Color.Transparent)
                                                .border(
                                                    width = 1.8.dp,
                                                    color = if (subDone) subColor else MaterialTheme.colorScheme.outline,
                                                    shape = CircleShape,
                                                )
                                                .clickable { onToggleSubtaskComplete?.invoke(sub) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (subDone) {
                                                Icon(
                                                    Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = sub.entity.title.ifBlank { stringResource(R.string.reminders_untitled) },
                                            style = MaterialTheme.typography.bodyMedium,
                                            textDecoration = if (subDone) TextDecoration.LineThrough else TextDecoration.None,
                                            color = if (subDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Read-only Location trigger display (geofencing deferred per user request)
            val locTrig = editingItem?.locationTrigger
            if (locTrig != null) {
                val placeName = locTrig.locationTitle.ifBlank {
                    locTrig.locationAddress.ifBlank { stringResource(R.string.reminders_location_readonly_title) }
                }
                val locHeadline = when (locTrig.proximity) {
                    1 -> stringResource(R.string.reminders_location_arrive, placeName)
                    2 -> stringResource(R.string.reminders_location_leave, placeName)
                    else -> placeName
                }
                AppGroupedCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = locHeadline,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(R.string.reminders_location_readonly_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Read-only Vehicle trigger display
            val vehTrig = editingItem?.vehicleTrigger
            if (vehTrig != null) {
                val vehHeadline = when (vehTrig.vehicleEvent) {
                    1 -> stringResource(R.string.reminders_vehicle_in)
                    2 -> stringResource(R.string.reminders_vehicle_out)
                    else -> stringResource(R.string.reminders_vehicle_in)
                }
                AppGroupedCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = vehHeadline,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(R.string.reminders_vehicle_readonly_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Read-only Contact Handles display ("When Messaging")
            if (editingItem?.hasContactHandles == true) {
                AppGroupedCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.reminders_contact_readonly_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(R.string.reminders_contact_readonly_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Image attachments section (when editing existing reminder)
            if (editingItem != null) {
                AppGroupedCard {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.reminders_field_attachments, editingItem.imageAttachments.size),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            AppTextActionButton(
                                text = stringResource(R.string.reminders_add_image),
                                onClick = {
                                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            )
                        }
                        if (editingItem.imageAttachments.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                editingItem.imageAttachments.forEach { att ->
                                    AsyncImage(
                                        model = att.downloadUrl,
                                        contentDescription = att.fileName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick alarm test button & delete button for existing reminders
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasDueDate) {
                        AppTextActionButton(
                            text = stringResource(R.string.reminders_test_alarm),
                            onClick = { onTestRing(editingItem) },
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    if (!isReadOnly) {
                        AppTextActionButton(
                            text = stringResource(R.string.action_delete),
                            onClick = { showDeleteConfirm = true },
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppSecondaryButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                if (!isReadOnly) {
                    AppPrimaryButton(
                        enabled = !isSaving && title.isNotBlank() && selectedListId.isNotBlank(),
                        onClick = {
                            val dueMs = if (!hasDueDate) {
                                0L
                            } else if (allDay) {
                                ReminderAlarmTimeResolver.allDayUtcMillis(dueYear, dueMonth, dueDay)
                            } else {
                                Calendar.getInstance().apply {
                                    clear()
                                    set(Calendar.YEAR, dueYear)
                                    set(Calendar.MONTH, dueMonth - 1)
                                    set(Calendar.DAY_OF_MONTH, dueDay)
                                    set(Calendar.HOUR_OF_DAY, dueHour)
                                    set(Calendar.MINUTE, dueMinute)
                                    set(Calendar.SECOND, 0)
                                    set(Calendar.MILLISECOND, 0)
                                }.timeInMillis
                            }
                            val tagsChanged = tags.map { it.lowercase() } != initialTags.map { it.lowercase() }
                            val shouldManageTags = tagsChanged || (editingItem == null && tags.isNotEmpty())
                            val assigneeChanged = !selectedAssigneeId.equals(initialAssigneeId, ignoreCase = true)
                            val shouldManageAssignment = activeShareInfo != null && (assigneeChanged || (editingItem == null && selectedAssigneeId.isNotBlank()))
                            val effectiveUrgent = hasDueDate && !allDay && urgentEnabled
                            val prevUrgent = editingItem?.prefersUrgentAlarm == true
                            val shouldManageUrgent = (effectiveUrgent != prevUrgent) || (editingItem == null && effectiveUrgent)
                            onSave(
                                ReminderDraft(
                                    recordName = editingItem?.entity?.recordName,
                                    listRecordName = selectedListId,
                                    parentReminderId = parentReminder?.entity?.recordName
                                        ?: editingItem?.entity?.parentReminderId.orEmpty(),
                                    title = title.trim(),
                                    notes = notes.trim(),
                                    completed = editingItem?.entity?.completed ?: false,
                                    allDay = allDay,
                                    hasDueDate = hasDueDate,
                                    dueDateMs = dueMs,
                                    dueYear = dueYear,
                                    dueMonth = dueMonth,
                                    dueDay = dueDay,
                                    dueHour = dueHour,
                                    dueMinute = dueMinute,
                                    timeZone = TimeZone.getDefault().id,
                                    earlyAlertMinutes = if (hasDueDate) earlyAlertMinutes else 0,
                                    flagged = flagged,
                                    priority = priority,
                                    urlString = urlString.trim(),
                                    hashtagNames = tags,
                                    manageHashtags = shouldManageTags,
                                    manageAssignment = shouldManageAssignment,
                                    assigneeParticipantId = selectedAssigneeId,
                                    originatorParticipantId = activeShareInfo?.myParticipantId.orEmpty(),
                                    manageUrgent = shouldManageUrgent,
                                    urgentEnabled = effectiveUrgent,
                                    hasRecurrence = hasDueDate && recurrenceFreq >= 0,
                                    recurrenceFrequency = recurrenceFreq.coerceAtLeast(0),
                                    recurrenceInterval = recurrenceInterval.coerceAtLeast(1),
                                    recurrenceEndDateMs = if (hasDueDate && recurrenceFreq >= 0) recurrenceEndDateMs else 0L,
                                    strongAlarmOverride = strongAlarmOverride,
                                )
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (isSaving) stringResource(R.string.reminders_saving) else stringResource(R.string.action_save))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showDeleteConfirm && editingItem != null) {
        AppAlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = stringResource(R.string.reminders_delete_confirm_title),
            summary = stringResource(R.string.reminders_delete_confirm_desc, editingItem.entity.title),
            confirmText = stringResource(R.string.action_delete),
            isDestructive = true,
            onConfirm = {
                showDeleteConfirm = false
                onDelete(editingItem.entity.recordName)
            },
            dismissText = stringResource(R.string.action_cancel),
        )
    }
}

internal fun openExternalUrl(context: android.content.Context, rawUrl: String) {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return
    val normalized = if (trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        trimmed
    } else {
        "https://$trimmed"
    }
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

internal fun parseHexColorOrDefault(hex: String?, defaultColor: Color = Color(0xFF007AFF)): Color {
    if (hex.isNullOrBlank()) return defaultColor
    val clean = hex.trim().removePrefix("#")
    return runCatching {
        val rgb = when (clean.length) {
            6 -> clean
            8 -> if (clean.endsWith("FF", ignoreCase = true)) clean.substring(0, 6) else clean.substring(2, 8)
            else -> return defaultColor
        }
        Color(android.graphics.Color.parseColor("#$rgb"))
    }.getOrDefault(defaultColor)
}
