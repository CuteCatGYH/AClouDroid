package app.acloudroid.qwq.feature.reminders.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.SubdirectoryArrowRight
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler
import app.acloudroid.qwq.feature.reminders.alarm.ReminderNotificationHelper
import app.acloudroid.qwq.feature.reminders.data.ReminderEntity
import app.acloudroid.qwq.feature.reminders.data.ReminderListEntity
import app.acloudroid.qwq.ui.FeatureWebViewScreen
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppFloatingActionButton
import app.acloudroid.qwq.ui.design.AppGroupDivider
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppLargeTopBar
import app.acloudroid.qwq.ui.design.AppPopupMenu
import app.acloudroid.qwq.ui.design.AppPopupMenuItem
import app.acloudroid.qwq.ui.design.AppPullToRefreshBox
import app.acloudroid.qwq.ui.design.AppScaffold
import app.acloudroid.qwq.ui.design.AppSectionHeader
import app.acloudroid.qwq.ui.design.AppSmallTopBar
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.AppTextField
import app.acloudroid.qwq.ui.design.rememberAppTopBarScrollBehavior
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val LIST_PRESET_COLORS = listOf(
    "#007AFF" to "blue",
    "#FF3B30" to "red",
    "#FF9500" to "orange",
    "#FFCC00" to "yellow",
    "#34C759" to "green",
    "#5AC8FA" to "lightBlue",
    "#AF52DE" to "purple",
    "#FF2D55" to "pink",
)

private val LIST_PRESET_EMOJIS = listOf("", "📋", "🛒", "💼", "🏠", "🎯", "💡", "✈️", "🤪")

@Composable
fun RemindersScreen(
    viewModel: RemindersViewModel,
    windowSizeClass: WindowSizeClass?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    externalNewReminderNonce: Long = 0L,
    onConsumeExternalNewReminder: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isWide = windowSizeClass != null && windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact

    val dashboard by viewModel.dashboardState.collectAsStateWithLifecycle()
    val filteredItems by viewModel.filteredItems.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val showCompleted by viewModel.showCompleted.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    // Compact phone 2-level navigation: false = Dashboard overview, true = Selected filter/list detail
    var inCompactDetail by rememberSaveable { mutableStateOf(false) }

    // Editor / List dialog / Web fallback / Reorder states
    var showEditorSheet by remember { mutableStateOf(false) }
    var editingRecordName by remember { mutableStateOf<String?>(null) }
    var creatingSubtaskForRecordName by remember { mutableStateOf<String?>(null) }
    var editingList by remember { mutableStateOf<ReminderListEntity?>(null) }
    var showListDialog by remember { mutableStateOf(false) }
    var shareInfoDialogListId by remember { mutableStateOf<String?>(null) }
    var showWebFallback by remember { mutableStateOf(false) }
    var reorderMode by remember { mutableStateOf(false) }

    // Reset reorder mode whenever filter changes
    LaunchedEffect(selectedFilter) {
        reorderMode = false
    }

    // Consume external "New Reminder" shortcut / widget launch
    LaunchedEffect(externalNewReminderNonce) {
        if (externalNewReminderNonce != 0L) {
            editingRecordName = null
            creatingSubtaskForRecordName = null
            showEditorSheet = true
            onConsumeExternalNewReminder()
        }
    }

    // Track permission statuses dynamically on resume
    var hasNotifPerm by remember { mutableStateOf(ReminderNotificationHelper.hasNotificationPermission(context)) }
    var hasExactAlarm by remember { mutableStateOf(ReminderAlarmScheduler.canScheduleExactAlarms(context)) }
    var hasFullScreen by remember { mutableStateOf(ReminderAlarmScheduler.canUseFullScreenIntent(context)) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPerm = ReminderNotificationHelper.hasNotificationPermission(context)
                hasExactAlarm = ReminderAlarmScheduler.canScheduleExactAlarms(context)
                hasFullScreen = ReminderAlarmScheduler.canUseFullScreenIntent(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(Unit) {
        viewModel.syncIfStale()
    }

    if (showWebFallback) {
        BackHandler { showWebFallback = false }
        val webHost = if (viewModel.isChinaMainland) "www.icloud.com.cn" else "www.icloud.com"
        AppScaffold(
            modifier = modifier.fillMaxSize(),
            topBar = {
                AppSmallTopBar(
                    title = stringResource(R.string.reminders_web_fallback_title),
                    navigationIcon = {
                        AppIconButton(
                            onClick = {
                                showWebFallback = false
                                viewModel.syncNow()
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    }
                )
            }
        ) { innerPadding ->
            FeatureWebViewScreen(
                url = "https://$webHost/reminders/",
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding(),
                    bottom = contentPadding.calculateBottomPadding()
                )
            )
        }
        return
    }

    val openFilter: (ReminderFilter) -> Unit = { filter ->
        viewModel.selectFilter(filter)
        if (!isWide) inCompactDetail = true
    }

    val openNewReminder: () -> Unit = {
        editingRecordName = null
        creatingSubtaskForRecordName = null
        showEditorSheet = true
    }

    val openEditReminder: (ReminderUiItem) -> Unit = { item ->
        editingRecordName = item.entity.recordName
        creatingSubtaskForRecordName = null
        showEditorSheet = true
    }

    val openNewSubtask: (ReminderUiItem) -> Unit = { parent ->
        editingRecordName = null
        creatingSubtaskForRecordName = parent.entity.recordName
        showEditorSheet = true
    }

    val openNewList: () -> Unit = {
        editingList = null
        showListDialog = true
    }

    val openEditList: (ReminderListEntity) -> Unit = { list ->
        editingList = list
        showListDialog = true
    }

    val handleMoveItem: (Int, Int) -> Unit = { fromIndex, toIndex ->
        val listId = (selectedFilter as? ReminderFilter.CustomList)?.recordName
        if (listId != null && fromIndex in filteredItems.indices && toIndex in filteredItems.indices) {
            val reorderedTop = filteredItems.toMutableList()
            val moved = reorderedTop.removeAt(fromIndex)
            reorderedTop.add(toIndex, moved)
            // Flatten top-level reminders + their subtasks (preserving all UUIDs in the list)
            val orderedUuids = buildList {
                reorderedTop.forEach { top ->
                    add(top.entity.uuid)
                    top.subtasks.forEach { sub -> add(sub.entity.uuid) }
                }
                // Append any hidden (e.g. completed) reminders in this list so none are dropped
                val seen = toSet()
                dashboard.allItems
                    .filter { it.entity.listRecordName == listId && it.entity.uuid !in seen }
                    .forEach { add(it.entity.uuid) }
            }
            viewModel.reorderInList(listId, orderedUuids)
        }
    }

    val hasFullScreenReady = !app.acloudroid.qwq.BuildConfig.ENABLE_FULL_SCREEN_INTENT || hasFullScreen
    val needsPermBanner = (!hasNotifPerm || !hasExactAlarm || !hasFullScreenReady)

    if (isWide) {
        // Wide tablet / foldable split-pane layout
        Row(modifier = modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .width(330.dp)
                    .fillMaxHeight()
            ) {
                RemindersDashboardPane(
                    dashboard = dashboard,
                    selectedFilter = selectedFilter,
                    isWide = true,
                    isSyncing = isSyncing,
                    needsPermBanner = needsPermBanner,
                    hasNotifPerm = hasNotifPerm,
                    hasExactAlarm = hasExactAlarm,
                    hasFullScreen = hasFullScreenReady,
                    onRequestNotifPerm = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onOpenExactAlarmSettings = { ReminderAlarmScheduler.openExactAlarmSettings(context) },
                    onOpenFullScreenSettings = { ReminderAlarmScheduler.openFullScreenIntentSettings(context) },
                    onSelectFilter = openFilter,
                    onSync = { viewModel.syncNow() },
                    onCreateList = openNewList,
                    onEditList = openEditList,
                    onOpenWebFallback = { showWebFallback = true },
                    bottomPadding = contentPadding.calculateBottomPadding(),
                )
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            )
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                RemindersListDetailPane(
                    filter = selectedFilter,
                    dashboard = dashboard,
                    items = filteredItems,
                    searchQuery = searchQuery,
                    showCompleted = showCompleted,
                    reorderMode = reorderMode,
                    isSyncing = isSyncing,
                    statusMessage = statusMessage,
                    showBackButton = false,
                    onBack = {},
                    onSearchQueryChange = viewModel::setSearchQuery,
                    onToggleShowCompleted = viewModel::toggleShowCompleted,
                    onToggleReorderMode = { reorderMode = !reorderMode },
                    onMoveItem = handleMoveItem,
                    onRefresh = { viewModel.syncNow() },
                    onDismissStatus = viewModel::clearStatusMessage,
                    onToggleComplete = { item -> viewModel.toggleComplete(item.entity.recordName, !item.entity.completed) },
                    onClickReminder = openEditReminder,
                    onAddSubtask = openNewSubtask,
                    onSelectTag = { tagName -> openFilter(ReminderFilter.Tag(tagName)) },
                    onSnooze15m = { item -> viewModel.snoozeReminder(item.entity.recordName, 15) },
                    onAddReminder = openNewReminder,
                    onEditCurrentList = {
                        val listId = (selectedFilter as? ReminderFilter.CustomList)?.recordName
                        dashboard.lists.firstOrNull { it.recordName == listId }?.let(openEditList)
                    },
                    onOpenShareInfo = { listId -> shareInfoDialogListId = listId },
                    onOpenWebFallback = { showWebFallback = true },
                    bottomPadding = contentPadding.calculateBottomPadding(),
                )
            }
        }
    } else {
        // Compact phone two-level navigation
        if (inCompactDetail) {
            BackHandler {
                if (reorderMode) {
                    reorderMode = false
                } else {
                    inCompactDetail = false
                }
            }
            RemindersListDetailPane(
                filter = selectedFilter,
                dashboard = dashboard,
                items = filteredItems,
                searchQuery = searchQuery,
                showCompleted = showCompleted,
                reorderMode = reorderMode,
                isSyncing = isSyncing,
                statusMessage = statusMessage,
                showBackButton = true,
                onBack = {
                    reorderMode = false
                    inCompactDetail = false
                },
                onSearchQueryChange = viewModel::setSearchQuery,
                onToggleShowCompleted = viewModel::toggleShowCompleted,
                onToggleReorderMode = { reorderMode = !reorderMode },
                onMoveItem = handleMoveItem,
                onRefresh = { viewModel.syncNow() },
                onDismissStatus = viewModel::clearStatusMessage,
                onToggleComplete = { item -> viewModel.toggleComplete(item.entity.recordName, !item.entity.completed) },
                onClickReminder = openEditReminder,
                onAddSubtask = openNewSubtask,
                onSelectTag = { tagName -> openFilter(ReminderFilter.Tag(tagName)) },
                onSnooze15m = { item -> viewModel.snoozeReminder(item.entity.recordName, 15) },
                onAddReminder = openNewReminder,
                onEditCurrentList = {
                    val listId = (selectedFilter as? ReminderFilter.CustomList)?.recordName
                    dashboard.lists.firstOrNull { it.recordName == listId }?.let(openEditList)
                },
                onOpenShareInfo = { listId -> shareInfoDialogListId = listId },
                onOpenWebFallback = { showWebFallback = true },
                bottomPadding = contentPadding.calculateBottomPadding(),
            )
        } else {
            RemindersDashboardPane(
                dashboard = dashboard,
                selectedFilter = null,
                isWide = false,
                isSyncing = isSyncing,
                needsPermBanner = needsPermBanner,
                hasNotifPerm = hasNotifPerm,
                hasExactAlarm = hasExactAlarm,
                hasFullScreen = hasFullScreenReady,
                onRequestNotifPerm = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                onOpenExactAlarmSettings = { ReminderAlarmScheduler.openExactAlarmSettings(context) },
                onOpenFullScreenSettings = { ReminderAlarmScheduler.openFullScreenIntentSettings(context) },
                onSelectFilter = openFilter,
                onSync = { viewModel.syncNow() },
                onCreateList = openNewList,
                onEditList = openEditList,
                onOpenWebFallback = { showWebFallback = true },
                onQuickAddReminder = openNewReminder,
                bottomPadding = contentPadding.calculateBottomPadding(),
            )
        }
    }

    // Reminder Create / Edit Bottom Sheet
    if (showEditorSheet) {
        val liveEditingItem = editingRecordName?.let { id ->
            dashboard.allItems.firstOrNull { it.entity.recordName == id }
        }
        val liveParentItem = creatingSubtaskForRecordName?.let { id ->
            dashboard.allItems.firstOrNull { it.entity.recordName == id }
        }
        val defaultListId = liveParentItem?.entity?.listRecordName
            ?: (selectedFilter as? ReminderFilter.CustomList)?.recordName
            ?: dashboard.lists.firstOrNull()?.recordName.orEmpty()
        val defaultTag = (selectedFilter as? ReminderFilter.Tag)?.tagName

        ReminderEditorSheet(
            editingItem = liveEditingItem,
            parentReminder = liveParentItem,
            lists = dashboard.lists,
            shareInfoByList = dashboard.shareInfoByList,
            defaultListRecordName = defaultListId,
            defaultTagName = defaultTag,
            defaultFlagged = selectedFilter == ReminderFilter.Flagged,
            defaultToday = selectedFilter == ReminderFilter.Today || selectedFilter == ReminderFilter.Scheduled,
            defaultUrgent = selectedFilter == ReminderFilter.Urgent,
            defaultAllDayHour = dashboard.defaultAllDayHour,
            defaultAllDayMinute = dashboard.defaultAllDayMinute,
            globalStrongAlarmDefault = dashboard.globalStrongAlarmDefault,
            priorityAlarmBinding = dashboard.priorityAlarmBinding,
            isSaving = isSaving,
            onDismiss = {
                showEditorSheet = false
                editingRecordName = null
                creatingSubtaskForRecordName = null
            },
            onSave = { draft ->
                viewModel.saveReminder(draft) { ok ->
                    if (ok) {
                        showEditorSheet = false
                        editingRecordName = null
                        creatingSubtaskForRecordName = null
                    }
                }
            },
            onDelete = { recordName ->
                viewModel.deleteReminder(recordName) {
                    showEditorSheet = false
                    editingRecordName = null
                    creatingSubtaskForRecordName = null
                }
            },
            onUploadImage = { remId, uri ->
                viewModel.uploadAttachment(remId, uri)
            },
            onTestRing = { item ->
                viewModel.testRingAlarm(item)
            },
            onAddSubtask = { parent ->
                editingRecordName = null
                creatingSubtaskForRecordName = parent.entity.recordName
            },
            onToggleSubtaskComplete = { sub ->
                viewModel.toggleComplete(sub.entity.recordName, !sub.entity.completed)
            },
            onClickSubtask = { sub ->
                creatingSubtaskForRecordName = null
                editingRecordName = sub.entity.recordName
            },
        )
    }

    // List Create / Edit Dialog
    if (showListDialog) {
        val isIncomingShared = editingList?.scope == "shared"
        ReminderListEditDialog(
            existing = editingList,
            isSaving = isSaving,
            onDismiss = { showListDialog = false },
            onSave = { name, hex, sym, emoji ->
                viewModel.upsertList(editingList?.recordName, name, hex, sym, emoji) { ok ->
                    if (ok) showListDialog = false
                }
            },
            onDelete = if (editingList != null && !isIncomingShared) {
                {
                    val target = editingList!!
                    showListDialog = false
                    viewModel.deleteList(target.recordName)
                }
            } else null
        )
    }

    // Shared List Collaboration Info Dialog
    val activeShareDialogInfo = shareInfoDialogListId?.let { dashboard.shareInfoByList[it] }
    if (activeShareDialogInfo != null) {
        val listTitle = dashboard.lists.firstOrNull { it.recordName == activeShareDialogInfo.listRecordName }?.name.orEmpty()
        ReminderShareInfoDialog(
            listName = listTitle,
            shareInfo = activeShareDialogInfo,
            onDismiss = { shareInfoDialogListId = null },
            onOpenWebManage = {
                shareInfoDialogListId = null
                showWebFallback = true
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemindersDashboardPane(
    dashboard: RemindersDashboardState,
    selectedFilter: ReminderFilter?,
    isWide: Boolean,
    isSyncing: Boolean,
    needsPermBanner: Boolean,
    hasNotifPerm: Boolean,
    hasExactAlarm: Boolean,
    hasFullScreen: Boolean,
    onRequestNotifPerm: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenFullScreenSettings: () -> Unit,
    onSelectFilter: (ReminderFilter) -> Unit,
    onSync: () -> Unit,
    onCreateList: () -> Unit,
    onEditList: (ReminderListEntity) -> Unit,
    onOpenWebFallback: () -> Unit,
    onQuickAddReminder: (() -> Unit)? = null,
    bottomPadding: androidx.compose.ui.unit.Dp,
) {
    val scrollBehavior = rememberAppTopBarScrollBehavior()
    var menuExpanded by remember { mutableStateOf(false) }

    AppScaffold(
        topBar = {
            AppLargeTopBar(
                title = stringResource(R.string.nav_reminders),
                scrollBehavior = scrollBehavior,
                actions = {
                    if (isSyncing) {
                        AppCircularProgressIndicator(modifier = Modifier.padding(horizontal = 8.dp).size(20.dp))
                    } else {
                        AppIconButton(
                            onClick = onSync,
                            tooltip = stringResource(R.string.action_refresh)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.action_refresh))
                        }
                    }
                    Box {
                        AppIconButton(
                            onClick = { menuExpanded = true },
                            tooltip = stringResource(R.string.drive_action_more)
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.drive_action_more))
                        }
                        AppPopupMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            items = listOf(
                                AppPopupMenuItem(
                                    label = stringResource(R.string.reminders_new_list),
                                    onClick = onCreateList
                                ),
                                AppPopupMenuItem(
                                    label = stringResource(R.string.reminders_open_web),
                                    onClick = onOpenWebFallback
                                ),
                            )
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            if (onQuickAddReminder != null && dashboard.lists.isNotEmpty()) {
                AppFloatingActionButton(
                    onClick = onQuickAddReminder,
                    tooltip = stringResource(R.string.reminders_new_title),
                    tooltipPreferAbove = true,
                    modifier = Modifier.padding(bottom = bottomPadding)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.reminders_new_title))
                }
            }
        }
    ) { innerPadding ->
        val topInset = innerPadding.calculateTopPadding()
        AppPullToRefreshBox(
            isRefreshing = isSyncing,
            onRefresh = onSync,
            indicatorTopOffset = topInset,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = scrollBehavior.attachScrollModifier(Modifier.fillMaxSize()),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = topInset + 8.dp,
                    bottom = bottomPadding + 92.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // System alarm & notification permission guide banner
                if (needsPermBanner) {
                    item(key = "perm_banner") {
                        AppGroupedCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.NotificationsOff,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.reminders_perm_banner_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.reminders_perm_banner_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!hasNotifPerm) {
                                        AppTextActionButton(
                                            text = stringResource(R.string.reminders_grant_notif),
                                            onClick = onRequestNotifPerm,
                                        )
                                    }
                                    if (!hasExactAlarm) {
                                        AppTextActionButton(
                                            text = stringResource(R.string.reminders_grant_exact_alarm),
                                            onClick = onOpenExactAlarmSettings,
                                        )
                                    }
                                    if (!hasFullScreen) {
                                        AppTextActionButton(
                                            text = stringResource(R.string.reminders_grant_fullscreen),
                                            onClick = onOpenFullScreenSettings,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2x2 Smart summary grid + Completed pill
                item(key = "smart_grid") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SmartCategoryCard(
                                title = stringResource(R.string.reminders_smart_today),
                                count = dashboard.todayCount,
                                icon = Icons.Rounded.Today,
                                accentColor = Color(0xFF007AFF),
                                selected = isWide && selectedFilter == ReminderFilter.Today,
                                onClick = { onSelectFilter(ReminderFilter.Today) },
                                modifier = Modifier.weight(1f),
                            )
                            SmartCategoryCard(
                                title = stringResource(R.string.reminders_smart_scheduled),
                                count = dashboard.scheduledCount,
                                icon = Icons.Rounded.CalendarMonth,
                                accentColor = Color(0xFFFF3B30),
                                selected = isWide && selectedFilter == ReminderFilter.Scheduled,
                                onClick = { onSelectFilter(ReminderFilter.Scheduled) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SmartCategoryCard(
                                title = stringResource(R.string.reminders_smart_all),
                                count = dashboard.allIncompleteCount,
                                icon = Icons.Rounded.Inbox,
                                accentColor = Color(0xFF5856D6),
                                selected = isWide && selectedFilter == ReminderFilter.All,
                                onClick = { onSelectFilter(ReminderFilter.All) },
                                modifier = Modifier.weight(1f),
                            )
                            SmartCategoryCard(
                                title = stringResource(R.string.reminders_smart_flagged),
                                count = dashboard.flaggedCount,
                                icon = Icons.Rounded.Flag,
                                accentColor = Color(0xFFFF9500),
                                selected = isWide && selectedFilter == ReminderFilter.Flagged,
                                onClick = { onSelectFilter(ReminderFilter.Flagged) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SmartCategoryCard(
                                title = stringResource(R.string.reminders_smart_urgent),
                                count = dashboard.urgentCount,
                                icon = Icons.Rounded.Alarm,
                                accentColor = Color(0xFFE53935),
                                selected = isWide && selectedFilter == ReminderFilter.Urgent,
                                onClick = { onSelectFilter(ReminderFilter.Urgent) },
                                modifier = Modifier.weight(1f),
                            )
                            SmartCategoryCard(
                                title = stringResource(R.string.reminders_smart_completed),
                                count = dashboard.completedCount,
                                icon = Icons.Rounded.DoneAll,
                                accentColor = Color(0xFF8E8E93),
                                selected = isWide && selectedFilter == ReminderFilter.Completed,
                                onClick = { onSelectFilter(ReminderFilter.Completed) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (dashboard.assignedToMeCount > 0) {
                            SmartCategoryCard(
                                title = stringResource(R.string.reminders_smart_assigned),
                                count = dashboard.assignedToMeCount,
                                icon = Icons.Rounded.PersonOutline,
                                accentColor = Color(0xFF34C759),
                                selected = isWide && selectedFilter == ReminderFilter.AssignedToMe,
                                onClick = { onSelectFilter(ReminderFilter.AssignedToMe) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // My Lists header + Add List button
                item(key = "my_lists_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        AppSectionHeader(title = stringResource(R.string.reminders_my_lists))
                        AppTextActionButton(
                            text = stringResource(R.string.reminders_new_list),
                            onClick = onCreateList,
                        )
                    }
                }

                // My Lists grouped card
                item(key = "my_lists_card") {
                    if (dashboard.lists.isEmpty()) {
                        AppGroupedCard {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (isSyncing) {
                                        stringResource(R.string.reminders_syncing)
                                    } else {
                                        stringResource(R.string.reminders_empty_lists)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        AppGroupedCard {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                dashboard.lists.forEachIndexed { idx, list ->
                                    val isSelected = isWide && (selectedFilter as? ReminderFilter.CustomList)?.recordName == list.recordName
                                    val dotColor = parseHexColorOrDefault(list.colorHex)
                                    val count = dashboard.listIncompleteCounts[list.recordName] ?: 0
                                    val shareInfo = dashboard.shareInfoByList[list.recordName]
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                                else Color.Transparent
                                            )
                                            .clickable { onSelectFilter(ReminderFilter.CustomList(list.recordName)) }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(dotColor),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (list.badgeEmoji.isNotBlank()) {
                                                Text(
                                                    text = list.badgeEmoji,
                                                    fontSize = 17.sp,
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                Text(
                                                    text = list.name.ifBlank { stringResource(R.string.reminders_default_list) },
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (shareInfo != null) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Group,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(15.dp),
                                                    )
                                                }
                                            }
                                            if (shareInfo != null) {
                                                val shareSub = when {
                                                    shareInfo.isIncomingShared && shareInfo.ownerDisplayName.isNotBlank() ->
                                                        stringResource(R.string.reminders_shared_from, shareInfo.ownerDisplayName)
                                                    shareInfo.participants.isNotEmpty() ->
                                                        stringResource(R.string.reminders_shared_members_count, shareInfo.participants.size)
                                                    else -> stringResource(R.string.reminders_shared_info_action)
                                                }
                                                Text(
                                                    text = shareSub,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Text(
                                            text = count.toString(),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (shareInfo?.isReadOnly != true) {
                                            AppIconButton(
                                                onClick = { onEditList(list) },
                                                tooltip = stringResource(R.string.reminders_edit_list)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.MoreVert,
                                                    contentDescription = stringResource(R.string.reminders_edit_list),
                                                    modifier = Modifier.size(18.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    if (idx < dashboard.lists.lastIndex) {
                                        AppGroupDivider(Modifier.padding(start = 58.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // Hashtags (#标签) Browser section
                if (dashboard.tagsWithCounts.isNotEmpty()) {
                    item(key = "tags_header") {
                        AppSectionHeader(
                            title = stringResource(R.string.reminders_tags_section),
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    item(key = "tags_card") {
                        AppGroupedCard {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                dashboard.tagsWithCounts.forEach { (tagName, count) ->
                                    val isSelected = isWide &&
                                        (selectedFilter as? ReminderFilter.Tag)?.tagName.equals(tagName, ignoreCase = true)
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { onSelectFilter(ReminderFilter.Tag(tagName)) },
                                        label = {
                                            Text(
                                                text = if (count > 0) "#$tagName ($count)" else "#$tagName",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartCategoryCard(
    title: String,
    count: Int,
    icon: ImageVector,
    accentColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppGroupedCard(
        modifier = modifier.clickable(onClick = onClick),
        containerColor = if (selected) {
            accentColor.copy(alpha = 0.16f)
        } else {
            null
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RemindersListDetailPane(
    filter: ReminderFilter,
    dashboard: RemindersDashboardState,
    items: List<ReminderUiItem>,
    searchQuery: String,
    showCompleted: Boolean,
    reorderMode: Boolean,
    isSyncing: Boolean,
    statusMessage: String?,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleShowCompleted: () -> Unit,
    onToggleReorderMode: () -> Unit,
    onMoveItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onRefresh: () -> Unit,
    onDismissStatus: () -> Unit,
    onToggleComplete: (ReminderUiItem) -> Unit,
    onClickReminder: (ReminderUiItem) -> Unit,
    onAddSubtask: (ReminderUiItem) -> Unit,
    onSelectTag: (String) -> Unit,
    onSnooze15m: (ReminderUiItem) -> Unit,
    onAddReminder: () -> Unit,
    onEditCurrentList: () -> Unit,
    onOpenShareInfo: (String) -> Unit,
    onOpenWebFallback: () -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp,
) {
    val currentListShare = (filter as? ReminderFilter.CustomList)?.let { dashboard.shareInfoByList[it.recordName] }
    val isCurrentListReadOnly = currentListShare?.isReadOnly == true

    val title = when (filter) {
        ReminderFilter.Today -> stringResource(R.string.reminders_smart_today)
        ReminderFilter.Scheduled -> stringResource(R.string.reminders_smart_scheduled)
        ReminderFilter.All -> stringResource(R.string.reminders_smart_all)
        ReminderFilter.Flagged -> stringResource(R.string.reminders_smart_flagged)
        ReminderFilter.Urgent -> stringResource(R.string.reminders_smart_urgent)
        ReminderFilter.AssignedToMe -> stringResource(R.string.reminders_smart_assigned)
        ReminderFilter.Completed -> stringResource(R.string.reminders_smart_completed)
        is ReminderFilter.CustomList ->
            dashboard.lists.firstOrNull { it.recordName == filter.recordName }?.name
                ?: stringResource(R.string.reminders_default_list)
        is ReminderFilter.Tag -> "#${filter.tagName}"
    }

    var menuExpanded by remember { mutableStateOf(false) }

    AppScaffold(
        topBar = {
            AppSmallTopBar(
                title = title,
                navigationIcon = {
                    if (showBackButton) {
                        AppIconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    }
                },
                actions = {
                    if (reorderMode && filter is ReminderFilter.CustomList) {
                        AppTextActionButton(
                            text = stringResource(R.string.reminders_reorder_done),
                            onClick = onToggleReorderMode,
                        )
                    } else {
                        if (isSyncing) {
                            AppCircularProgressIndicator(modifier = Modifier.padding(horizontal = 8.dp).size(20.dp))
                        } else {
                            AppIconButton(
                                onClick = onRefresh,
                                tooltip = stringResource(R.string.action_refresh)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.action_refresh))
                            }
                        }
                        Box {
                            AppIconButton(
                                onClick = { menuExpanded = true },
                                tooltip = stringResource(R.string.drive_action_more)
                            ) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.drive_action_more))
                            }
                            val menuItems = buildList {
                                if (filter is ReminderFilter.CustomList || filter == ReminderFilter.All || filter is ReminderFilter.Tag) {
                                    add(
                                        AppPopupMenuItem(
                                            label = if (showCompleted) {
                                                stringResource(R.string.reminders_hide_completed)
                                            } else {
                                                stringResource(R.string.reminders_show_completed)
                                            },
                                            onClick = onToggleShowCompleted
                                        )
                                    )
                                }
                                if (filter is ReminderFilter.CustomList && items.size >= 2 && !isCurrentListReadOnly) {
                                    add(
                                        AppPopupMenuItem(
                                            label = stringResource(R.string.reminders_reorder_start),
                                            onClick = onToggleReorderMode
                                        )
                                    )
                                }
                                if (currentListShare != null && filter is ReminderFilter.CustomList) {
                                    add(
                                        AppPopupMenuItem(
                                            label = stringResource(R.string.reminders_shared_info_action),
                                            onClick = { onOpenShareInfo(filter.recordName) }
                                        )
                                    )
                                }
                                if (filter is ReminderFilter.CustomList && !isCurrentListReadOnly) {
                                    add(
                                        AppPopupMenuItem(
                                            label = stringResource(R.string.reminders_edit_list),
                                            onClick = onEditCurrentList
                                        )
                                    )
                                }
                                add(
                                    AppPopupMenuItem(
                                        label = stringResource(R.string.reminders_open_web),
                                        onClick = onOpenWebFallback
                                    )
                                )
                            }
                            AppPopupMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                items = menuItems,
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (dashboard.lists.isNotEmpty() && filter != ReminderFilter.Completed && !reorderMode && !isCurrentListReadOnly) {
                AppFloatingActionButton(
                    onClick = onAddReminder,
                    tooltip = stringResource(R.string.reminders_new_title),
                    tooltipPreferAbove = true,
                    modifier = Modifier.padding(bottom = bottomPadding),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.reminders_new_title))
                }
            }
        }
    ) { innerPadding ->
        AppPullToRefreshBox(
            isRefreshing = isSyncing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding()),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = bottomPadding + 92.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!statusMessage.isNullOrBlank()) {
                    item(key = "status_msg") {
                        AppGroupedCard(containerColor = MaterialTheme.colorScheme.errorContainer) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = statusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                AppIconButton(onClick = onDismissStatus) {
                                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                if (currentListShare != null && filter is ReminderFilter.CustomList) {
                    item(key = "shared_banner") {
                        val summaryLabel = when {
                            currentListShare.ownerDisplayName.isNotBlank() && currentListShare.participants.size > 1 ->
                                "${currentListShare.ownerDisplayName} · ${currentListShare.participants.size}"
                            currentListShare.ownerDisplayName.isNotBlank() -> currentListShare.ownerDisplayName
                            else -> stringResource(R.string.reminders_shared_members_count, currentListShare.participants.size.coerceAtLeast(1))
                        }
                        AppGroupedCard(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.clickable { onOpenShareInfo(filter.recordName) }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Group,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.reminders_shared_banner_title, summaryLabel),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (currentListShare.isReadOnly) {
                                        Text(
                                            text = stringResource(R.string.reminders_shared_readonly_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                        )
                                    }
                                }
                                AppTextActionButton(
                                    text = stringResource(R.string.reminders_shared_info_action),
                                    onClick = { onOpenShareInfo(filter.recordName) },
                                )
                            }
                        }
                    }
                }

                item(key = "search_box") {
                    AppTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = stringResource(R.string.reminders_search_hint),
                        singleLine = true,
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                AppIconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                        } else null,
                    )
                }

                if (items.isEmpty()) {
                    item(key = "empty_state") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            app.acloudroid.qwq.ui.easteregg.EasterEggEmptyText(
                                defaultText = stringResource(R.string.reminders_empty_items),
                                quips = app.acloudroid.qwq.ui.easteregg.REMINDERS_EMPTY_QUIPS,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    itemsIndexed(items = items, key = { _, it -> it.entity.recordName }) { index, item ->
                        ReminderRowCard(
                            item = item,
                            showListBadge = filter !is ReminderFilter.CustomList,
                            reorderMode = reorderMode && filter is ReminderFilter.CustomList,
                            canMoveUp = index > 0,
                            canMoveDown = index < items.lastIndex,
                            onMoveUp = { onMoveItem(index, index - 1) },
                            onMoveDown = { onMoveItem(index, index + 1) },
                            onToggleComplete = { onToggleComplete(item) },
                            onToggleSubtaskComplete = { sub -> onToggleComplete(sub) },
                            onClick = { onClickReminder(item) },
                            onClickSubtask = { sub -> onClickReminder(sub) },
                            onAddSubtask = { onAddSubtask(item) },
                            onSelectTag = onSelectTag,
                            onSnooze15m = { onSnooze15m(item) },
                        )
                    }
                    item(key = "reminders_footer_egg") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            app.acloudroid.qwq.ui.easteregg.EasterEggEmptyText(
                                defaultText = "— 共 ${items.size} 条提醒 —",
                                quips = app.acloudroid.qwq.ui.easteregg.REMINDERS_FOOTER_QUIPS,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderRowCard(
    item: ReminderUiItem,
    showListBadge: Boolean,
    reorderMode: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleComplete: () -> Unit,
    onToggleSubtaskComplete: (ReminderUiItem) -> Unit,
    onClick: () -> Unit,
    onClickSubtask: (ReminderUiItem) -> Unit,
    onAddSubtask: () -> Unit,
    onSelectTag: (String) -> Unit,
    onSnooze15m: () -> Unit,
) {
    val context = LocalContext.current
    val entity = item.entity
    val accentColor = parseHexColorOrDefault(item.listColorHex)
    val priorityPrefix = when (entity.priority) {
        ReminderEntity.PRIORITY_HIGH -> "!!! "
        ReminderEntity.PRIORITY_MEDIUM -> "!! "
        ReminderEntity.PRIORITY_LOW -> "! "
        else -> ""
    }
    var subtasksExpanded by remember(entity.recordName, item.subtasks.size) {
        mutableStateOf(item.subtasks.size <= 4)
    }

    AppGroupedCard(modifier = Modifier.fillMaxWidth().clickable(enabled = !reorderMode, onClick = onClick)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                // Circular completion toggle
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (entity.completed) accentColor else Color.Transparent)
                        .border(
                            width = 2.dp,
                            color = if (entity.completed) accentColor else MaterialTheme.colorScheme.outline,
                            shape = CircleShape,
                        )
                        .clickable(enabled = !reorderMode && !item.isReadOnlyShared, onClick = onToggleComplete),
                    contentAlignment = Alignment.Center,
                ) {
                    if (entity.completed) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = priorityPrefix + entity.title.ifBlank { stringResource(R.string.reminders_untitled) },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        textDecoration = if (entity.completed) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (entity.completed) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (entity.notes.isNotBlank()) {
                        Text(
                            text = entity.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // Metadata badges row (FlowRow so badges never clip on narrow screens)
                    val dueLabel = formatDueDateLabel(entity)
                    val earlyLabel = formatEarlyAlertShortLabel(entity.earlyAlertMinutes)
                    val hasBadges = dueLabel != null || earlyLabel != null ||
                        (showListBadge && item.listName.isNotBlank()) ||
                        item.assigneeDisplayName.isNotBlank() ||
                        item.recurrenceRule != null || item.imageAttachments.isNotEmpty() ||
                        item.locationTrigger != null || item.vehicleTrigger != null ||
                        item.hasContactHandles || item.prefersUrgentAlarm ||
                        entity.snoozedUntilMs > System.currentTimeMillis() ||
                        item.subtasks.isNotEmpty()

                    if (hasBadges) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (dueLabel != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (item.effectiveStrongAlarm && !entity.completed) {
                                        Icon(
                                            imageVector = Icons.Rounded.Alarm,
                                            contentDescription = null,
                                            tint = if (item.isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Spacer(Modifier.width(3.dp))
                                    }
                                    Text(
                                        text = dueLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (item.isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }

                            if (earlyLabel != null && !entity.completed) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.NotificationsActive,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Spacer(Modifier.width(2.dp))
                                    Text(
                                        text = earlyLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            if (item.prefersUrgentAlarm && !entity.completed) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                ) {
                                    Text(
                                        text = stringResource(R.string.reminders_urgent_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                            }

                            if (entity.snoozedUntilMs > System.currentTimeMillis()) {
                                Icon(
                                    imageVector = Icons.Rounded.Snooze,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }

                            if (item.recurrenceRule != null) {
                                Icon(
                                    imageVector = Icons.Rounded.Repeat,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }

                            if (item.imageAttachments.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }

                            if (item.locationTrigger != null) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }

                            if (item.vehicleTrigger != null) {
                                Icon(
                                    imageVector = Icons.Rounded.DirectionsCar,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }

                            if (item.hasContactHandles) {
                                Icon(
                                    imageVector = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }

                            if (item.subtasks.isNotEmpty()) {
                                val doneCount = item.subtasks.count { it.entity.completed }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.clickable { subtasksExpanded = !subtasksExpanded },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SubdirectoryArrowRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Spacer(Modifier.width(2.dp))
                                        Text(
                                            text = stringResource(R.string.reminders_subtasks_count, doneCount, item.subtasks.size),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            if (item.assigneeDisplayName.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PersonOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            text = stringResource(R.string.reminders_assigned_to_badge, item.assigneeDisplayName),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            if (showListBadge && item.listName.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = accentColor.copy(alpha = 0.14f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (item.isSharedList) {
                                            Icon(
                                                imageVector = Icons.Rounded.Group,
                                                contentDescription = null,
                                                tint = accentColor,
                                                modifier = Modifier.size(11.dp),
                                            )
                                            Spacer(Modifier.width(3.dp))
                                        }
                                        Text(
                                            text = item.listName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accentColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Clickable URL chip & #Hashtags row
                    val urlStr = item.urlAttachment?.urlString.orEmpty()
                    if (urlStr.isNotBlank() || item.hashtags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (urlStr.isNotBlank()) {
                                val displayHost = remember(urlStr) {
                                    runCatching {
                                        val norm = if (urlStr.startsWith("http", ignoreCase = true)) urlStr else "https://$urlStr"
                                        Uri.parse(norm).host?.removePrefix("www.") ?: urlStr
                                    }.getOrDefault(urlStr)
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    modifier = Modifier.clickable { openExternalUrl(context, urlStr) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Link,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = displayHost,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            item.hashtags.forEach { tag ->
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                    modifier = Modifier.clickable { onSelectTag(tag.name) },
                                ) {
                                    Text(
                                        text = "#${tag.name}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (reorderMode) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIconButton(
                            onClick = onMoveUp,
                            enabled = canMoveUp,
                            tooltip = stringResource(R.string.reminders_action_move_up)
                        ) {
                            Icon(
                                Icons.Rounded.KeyboardArrowUp,
                                contentDescription = stringResource(R.string.reminders_action_move_up),
                                tint = if (canMoveUp) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                        AppIconButton(
                            onClick = onMoveDown,
                            enabled = canMoveDown,
                            tooltip = stringResource(R.string.reminders_action_move_down)
                        ) {
                            Icon(
                                Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.reminders_action_move_down),
                                tint = if (canMoveDown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }
                } else {
                    if (entity.flagged) {
                        Icon(
                            imageVector = Icons.Rounded.Flag,
                            contentDescription = null,
                            tint = Color(0xFFFF9500),
                            modifier = Modifier.padding(start = 6.dp, top = 2.dp).size(18.dp),
                        )
                    }
                    if (!entity.completed && item.isOverdue) {
                        AppIconButton(
                            onClick = onSnooze15m,
                            tooltip = stringResource(R.string.reminders_action_snooze_15m)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Snooze,
                                contentDescription = stringResource(R.string.reminders_action_snooze_15m),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Nested Subtasks rows
            if (item.subtasks.isNotEmpty() && subtasksExpanded && !reorderMode) {
                AppGroupDivider(Modifier.padding(start = 50.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 46.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item.subtasks.forEach { sub ->
                        val subDone = sub.entity.completed
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onClickSubtask(sub) }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(19.dp)
                                    .clip(CircleShape)
                                    .background(if (subDone) accentColor else Color.Transparent)
                                    .border(
                                        width = 1.6.dp,
                                        color = if (subDone) accentColor else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape,
                                    )
                                    .clickable { onToggleSubtaskComplete(sub) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (subDone) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(12.dp),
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
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onAddSubtask)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.reminders_add_subtask),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReminderListEditDialog(
    existing: ReminderListEntity?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, colorHex: String, symbolicColor: String, badgeEmoji: String) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var selectedHex by remember(existing) {
        mutableStateOf(existing?.colorHex?.takeIf { it.isNotBlank() } ?: LIST_PRESET_COLORS.first().first)
    }
    var selectedSym by remember(existing) {
        mutableStateOf(existing?.symbolicColor?.takeIf { it.isNotBlank() } ?: LIST_PRESET_COLORS.first().second)
    }
    var badgeEmoji by remember(existing) { mutableStateOf(existing?.badgeEmoji.orEmpty()) }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = if (existing == null) {
            stringResource(R.string.reminders_new_list)
        } else {
            stringResource(R.string.reminders_edit_list)
        },
        confirmText = stringResource(R.string.action_save),
        confirmEnabled = !isSaving && name.isNotBlank(),
        onConfirm = { onSave(name.trim(), selectedHex, selectedSym, badgeEmoji.trim()) },
        dismissText = stringResource(R.string.action_cancel),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppTextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(R.string.reminders_list_name_label),
                placeholder = stringResource(R.string.reminders_list_name_hint),
                singleLine = true,
            )
            AppTextField(
                value = badgeEmoji,
                onValueChange = { badgeEmoji = it.take(4) },
                label = stringResource(R.string.reminders_list_emoji_label),
                placeholder = stringResource(R.string.reminders_list_emoji_hint),
                singleLine = true,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LIST_PRESET_EMOJIS.forEach { preset ->
                    val isSel = badgeEmoji == preset
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSel) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .clickable { badgeEmoji = preset },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (preset.isEmpty()) {
                            Icon(
                                Icons.AutoMirrored.Rounded.FormatListBulleted,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Text(text = preset, fontSize = 17.sp)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                LIST_PRESET_COLORS.forEach { (hex, sym) ->
                    val color = parseHexColorOrDefault(hex)
                    val isSel = selectedHex.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(color)
                            .then(
                                if (isSel) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                else Modifier
                            )
                            .clickable {
                                selectedHex = hex
                                selectedSym = sym
                            }
                    )
                }
            }
            if (onDelete != null) {
                AppTextActionButton(
                    text = stringResource(R.string.reminders_delete_list),
                    onClick = onDelete,
                )
            }
        }
    }
}

@Composable
private fun ReminderShareInfoDialog(
    listName: String,
    shareInfo: ReminderListShareInfo,
    onDismiss: () -> Unit,
    onOpenWebManage: () -> Unit,
) {
    val context = LocalContext.current
    val copiedToast = stringResource(R.string.reminders_shared_link_copied)

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = if (listName.isNotBlank()) {
            "${stringResource(R.string.reminders_shared_info_title)} · $listName"
        } else {
            stringResource(R.string.reminders_shared_info_title)
        },
        confirmText = stringResource(R.string.reminders_action_dismiss),
        onConfirm = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (shareInfo.participants.isNotEmpty()) {
                shareInfo.participants.forEach { p ->
                    val roleLabel = if (p.type.equals("OWNER", ignoreCase = true)) {
                        stringResource(R.string.reminders_shared_role_owner)
                    } else {
                        stringResource(R.string.reminders_shared_role_member)
                    }
                    val permLabel = if (p.permission.equals("READ_ONLY", ignoreCase = true)) {
                        stringResource(R.string.reminders_shared_perm_ro)
                    } else {
                        stringResource(R.string.reminders_shared_perm_rw)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                Icons.Rounded.PersonOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = p.displayName.ifBlank { p.userRecordName.take(12) },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "$roleLabel · $permLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (shareInfo.shareUrl.isNotBlank()) {
                AppGroupDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppTextActionButton(
                        text = stringResource(R.string.reminders_shared_copy_link),
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("iCloud Reminders Share", shareInfo.shareUrl))
                            Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                        },
                    )
                    AppTextActionButton(
                        text = stringResource(R.string.reminders_shared_share_link),
                        onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareInfo.shareUrl)
                            }
                            runCatching { context.startActivity(Intent.createChooser(send, null)) }
                        },
                    )
                }
            }

            AppTextActionButton(
                text = stringResource(R.string.reminders_shared_manage_web),
                onClick = onOpenWebManage,
            )
        }
    }
}

@Composable
private fun formatEarlyAlertShortLabel(minutes: Int): String? {
    if (minutes <= 0) return null
    return when (minutes) {
        5 -> stringResource(R.string.reminders_early_5m)
        15 -> stringResource(R.string.reminders_early_15m)
        30 -> stringResource(R.string.reminders_early_30m)
        60 -> stringResource(R.string.reminders_early_1h)
        1440 -> stringResource(R.string.reminders_early_1d)
        else -> stringResource(R.string.reminders_early_custom, minutes)
    }
}

private fun formatDueDateLabel(entity: ReminderEntity): String? {
    if (entity.dueDate <= 0L) return null
    return if (entity.allDay) {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = entity.dueDate }
        String.format(
            Locale.getDefault(),
            "%d/%d/%d",
            utcCal.get(Calendar.YEAR),
            utcCal.get(Calendar.MONTH) + 1,
            utcCal.get(Calendar.DAY_OF_MONTH),
        )
    } else {
        SimpleDateFormat("M/d HH:mm", Locale.getDefault()).format(Date(entity.dueDate))
    }
}
