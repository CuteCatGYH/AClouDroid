package app.acloudroid.qwq.ui.settings

import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.BackEventCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.util.lerp
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.settings.AppLanguage
import app.acloudroid.qwq.data.settings.LivePhotoDownloadFormat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import app.acloudroid.qwq.feature.photos.data.LibraryEstimate
import app.acloudroid.qwq.feature.photos.data.db.BatchDownloadStatus
import app.acloudroid.qwq.feature.photos.data.db.BatchDownloadTaskEntity
import kotlinx.coroutines.delay
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.data.settings.DriveDisplayMode
import app.acloudroid.qwq.data.settings.DriveSortField
import app.acloudroid.qwq.data.settings.DriveSortOrder
import app.acloudroid.qwq.data.settings.ScanCadence
import app.acloudroid.qwq.data.settings.ScanFrequency
import app.acloudroid.qwq.ui.design.AppActionPreference
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppDropdownPreference
import app.acloudroid.qwq.ui.design.AppGroupDivider
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppLargeTopBar
import app.acloudroid.qwq.ui.design.AppLinearProgressIndicator
import app.acloudroid.qwq.ui.design.AppScaffold
import app.acloudroid.qwq.ui.design.AppSectionHeader
import app.acloudroid.qwq.ui.design.AppSmallTopBar
import app.acloudroid.qwq.ui.design.AppSwitch
import app.acloudroid.qwq.ui.design.AppSwitchPreference
import app.acloudroid.qwq.ui.design.AppTextField
import app.acloudroid.qwq.ui.design.LocalPageBackdrop
import app.acloudroid.qwq.ui.design.appBackdropSource
import app.acloudroid.qwq.ui.design.appScreenPadding
import app.acloudroid.qwq.ui.design.rememberAppBackdrop
import app.acloudroid.qwq.ui.design.rememberAppTopBarScrollBehavior
import app.acloudroid.qwq.ui.theme.ThemeMode
import app.acloudroid.qwq.ui.theme.UiStyle
import androidx.compose.runtime.CompositionLocalProvider

/**
 * Settings, reachable from the account sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    settings: AppSettings,
    fullScanMessage: String?,
    isFullScanRunning: Boolean,
    onStartFullScan: () -> Unit,
    onFrequencyChanged: (ScanFrequency) -> Unit,
    onCustomIntervalChanged: (Int) -> Unit,
    onReLogin: () -> Unit = {},
    onOpenOobe: () -> Unit = {},
    isCompact: Boolean = true,
    selectedSubmenu: SettingsSubmenu? = null,
    onSelectSubmenu: (SettingsSubmenu?) -> Unit = {},
    compactTransition: CompactSubmenuTransition? = null,
    scrollToItem: SettingsItem? = null,
    contentPadding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(),
    modifier: Modifier = Modifier
) {
    val frequency by settings.scanFrequency.collectAsStateWithLifecycle()
    val customDays by settings.customIntervalDays.collectAsStateWithLifecycle()
    val uiStyle by settings.uiStyle.collectAsStateWithLifecycle()
    val miuixBlurEnabled by settings.miuixBlurEnabled.collectAsStateWithLifecycle()
    val miuixFloatingNavBar by settings.miuixFloatingNavBar.collectAsStateWithLifecycle()
    val miuixTiltHighlight by settings.miuixTiltHighlight.collectAsStateWithLifecycle()
    val themeMode by settings.themeMode.collectAsStateWithLifecycle()
    val useDynamicColor by settings.useDynamicColor.collectAsStateWithLifecycle()
    val colorPalette by settings.colorPalette.collectAsStateWithLifecycle()
    val customThemeColor by settings.customThemeColor.collectAsStateWithLifecycle()
    val showAccountAvatar by settings.showAccountAvatar.collectAsStateWithLifecycle()
    val dynamicIconBackground by settings.dynamicIconBackground.collectAsStateWithLifecycle()
    val monthCoverEnabled by settings.monthCoverEnabled.collectAsStateWithLifecycle()
    val navBarDestinations by settings.navBarDestinations.collectAsStateWithLifecycle()
    val allowCellularUpload by settings.allowCellularUpload.collectAsStateWithLifecycle()
    val requireCharging by settings.requireCharging.collectAsStateWithLifecycle()
    val requireBatteryNotLow by settings.requireBatteryNotLow.collectAsStateWithLifecycle()
    val maxConcurrentUploads by settings.maxConcurrentUploads.collectAsStateWithLifecycle()
    val showBackupNotification by settings.showBackupNotification.collectAsStateWithLifecycle()
    val periodicBackupInterval by settings.periodicBackupInterval.collectAsStateWithLifecycle()
    val appLanguage by settings.appLanguage.collectAsStateWithLifecycle()

    // Easter egg #5a: process-scoped event bus survives theme-root branch switches
    // (Material 3 / Miuix / One UI -> Material 1) so the retro Lollipop banner always appears.
    val material1BannerNonce by app.acloudroid.qwq.ui.easteregg.EasterEggBus.material1BannerNonce.collectAsStateWithLifecycle()
    val showMaterial1LollipopBanner = material1BannerNonce != 0L
    androidx.compose.runtime.LaunchedEffect(material1BannerNonce) {
        if (material1BannerNonce != 0L) {
            delay(3_200L)
            app.acloudroid.qwq.ui.easteregg.EasterEggBus.consumeMaterial1Banner()
        }
    }

    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(lifecycleState) {
        if (lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            settings.syncAppLanguageFromSystem()
        }
    }
    val powerManager = remember(context) {
        context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
    }
    val isIgnoringBatteryOptimizations = remember(lifecycleState) {
        powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }
    val isChinaMainland = remember(context) {
        (context.applicationContext as? IClouDroidApp)
            ?.container?.sessionManager?.isChinaMainland() ?: true
    }
    val icloudWebUrl = if (isChinaMainland) "https://www.icloud.com.cn" else "https://www.icloud.com"

    val batchDownloadManager = remember(context) {
        (context.applicationContext as IClouDroidApp).container.batchDownloadManager
    }
    val activeDownloadTask by batchDownloadManager.observeActiveTask().collectAsStateWithLifecycle(initialValue = null)

    var searchQuery by remember { mutableStateOf("") }
    var showScanWarning by remember { mutableStateOf(false) }
    var showDownloadDialog by remember { mutableStateOf(false) }
    var showCancelDownloadDialog by remember { mutableStateOf(false) }
    var showReloginDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showRepairScreenshotsDialog by remember { mutableStateOf(false) }
    var isRepairingScreenshots by remember { mutableStateOf(false) }
    var repairScreenshotsProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var showCloudMediaDialog by remember { mutableStateOf(false) }
    var showICloudWebDialog by remember { mutableStateOf(false) }
    var libraryEstimate by remember { mutableStateOf<LibraryEstimate?>(null) }
    var showNativeUploadDialog by remember { mutableStateOf(false) }
    var showAiModelsSheet by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val pageBackdrop = rememberAppBackdrop()
    val blurScrollUnder = pageBackdrop.isActive
    val supportsBlurStyle = uiStyle == UiStyle.MIUIX || uiStyle == UiStyle.ONE_UI

    val searchCandidates = buildSettingsSearchCandidates(
        supportsBlurStyle = supportsBlurStyle,
        miuixBlurEnabled = miuixBlurEnabled,
        isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
        icloudWebUrl = icloudWebUrl
    )
    val searchResults = remember(searchQuery, searchCandidates) {
        SettingsCatalog.filterSearchCandidates(searchQuery, searchCandidates)
    }

    val storageRepo = remember(context) {
        (context.applicationContext as? IClouDroidApp)?.container?.storageRepository
    }
    val cachedStorageSnapshot by (storageRepo?.cachedSnapshot?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(null) })
    androidx.compose.runtime.LaunchedEffect(storageRepo) {
        if (storageRepo != null && storageRepo.cachedSnapshot.value == null) {
            storageRepo.fetchStorageUsage()
        }
    }
    val storageSummarySubtitle = cachedStorageSnapshot?.let { snap ->
        stringResource(
            R.string.storage_free_used_summary,
            app.acloudroid.qwq.feature.storage.data.StorageApiFormatters.formatAppleStorageSize(snap.availableBytes),
            app.acloudroid.qwq.feature.storage.data.StorageApiFormatters.formatAppleStorageSize(snap.usedBytes)
        )
    }

    val sessionManager = remember(context) {
        (context.applicationContext as? IClouDroidApp)?.container?.sessionManager
    }
    val isDemoMode = sessionManager?.isDemoMode == true
    val showDemoUnavailableToast: () -> Unit = {
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.demo_feature_requires_login),
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    var storageRefreshNonce by remember { mutableLongStateOf(0L) }
    val invokeDirectItem: (SettingsItem) -> Unit = { item ->
        when (item) {
            SettingsItem.CLOUD_MEDIA_PROVIDER -> {
                if (isDemoMode) {
                    showDemoUnavailableToast()
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    showCloudMediaDialog = true
                }
            }
            SettingsItem.ICLOUD_WEB -> {
                if (isDemoMode) showDemoUnavailableToast() else showICloudWebDialog = true
            }
            SettingsItem.REPLAY_OOBE -> onOpenOobe()
            else -> Unit
        }
    }

    val topBarTitle = if (isCompact && selectedSubmenu != null) {
        stringResource(selectedSubmenu.titleRes)
    } else {
        stringResource(R.string.settings_title)
    }

    val renderDetailPane: @Composable (SettingsSubmenu, androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp, Modifier) -> Unit = { submenu, topPad, bottomPad, scrollModifier ->
        if (submenu == SettingsSubmenu.ICLOUD_STORAGE) {
            app.acloudroid.qwq.feature.storage.ui.StorageManagementPane(
                refreshNonce = storageRefreshNonce,
                topPad = topPad,
                bottomPad = bottomPad,
                scrollModifier = scrollModifier,
                isCompact = isCompact
            )
        } else {
        val scrollState = remember(submenu) { androidx.compose.foundation.ScrollState(0) }
        var scrollColumnCoords by remember(submenu) { mutableStateOf<LayoutCoordinates?>(null) }
        var targetHeaderCoords by remember(submenu, scrollToItem) { mutableStateOf<LayoutCoordinates?>(null) }
        var didAutoScroll by remember(submenu, scrollToItem) { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(scrollColumnCoords, targetHeaderCoords, didAutoScroll) {
            val parent = scrollColumnCoords
            val target = targetHeaderCoords
            if (!didAutoScroll && parent != null && target != null && parent.isAttached && target.isAttached) {
                didAutoScroll = true
                val y = parent.localPositionOf(target, Offset.Zero).y.toInt()
                scrollState.animateScrollTo((y - 96).coerceAtLeast(0))
            }
        }
        Column(
            modifier = scrollModifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .onGloballyPositioned { scrollColumnCoords = it }
                .appScreenPadding()
        ) {
            if (topPad > 0.dp) {
                Spacer(Modifier.height(topPad))
            }
            Spacer(Modifier.height(8.dp))

            if (submenu == SettingsSubmenu.ADVANCED || submenu == SettingsSubmenu.PHOTOS_LIBRARY) {
                activeDownloadTask?.takeIf {
                    it.status == BatchDownloadStatus.DOWNLOADING ||
                        it.status == BatchDownloadStatus.PAUSED ||
                        it.status == BatchDownloadStatus.PREPARING
                }?.let { task ->
                    BatchDownloadProgressCard(
                        task = task,
                        onPause = { scope.launch { batchDownloadManager.pause(task.batchId) } },
                        onResume = { scope.launch { batchDownloadManager.startOrResume(task.batchId) } },
                        onCancel = { showCancelDownloadDialog = true }
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }

            if (submenu != SettingsSubmenu.ABOUT) {
                submenu.groups.forEach { group ->
                    val visibleItems = group.items.filter { item ->
                        when (item) {
                            SettingsItem.ABOUT -> false
                            SettingsItem.AUTO_CHECK_UPDATE -> app.acloudroid.qwq.BuildConfig.ENABLE_SELF_UPDATE
                            SettingsItem.REMINDERS_FULL_SCREEN -> app.acloudroid.qwq.BuildConfig.ENABLE_FULL_SCREEN_INTENT
                            SettingsItem.KEEP_BACKGROUND_ALIVE -> isIgnoringBatteryOptimizations
                            SettingsItem.MIUIX_BLUR,
                            SettingsItem.MIUIX_FLOATING_NAV_BAR -> supportsBlurStyle
                            SettingsItem.MIUIX_TILT_HIGHLIGHT ->
                                supportsBlurStyle &&
                                    miuixBlurEnabled &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            else -> true
                        }
                    }
                    if (visibleItems.isEmpty()) return@forEach

                    if (submenu.groups.size > 1 || group.descriptionRes != null) {
                        val groupContainsTarget = scrollToItem != null && scrollToItem in visibleItems
                        AppSectionHeader(
                            title = stringResource(group.titleRes),
                            description = group.descriptionRes?.let { stringResource(it) },
                            modifier = if (groupContainsTarget) {
                                Modifier.onGloballyPositioned { coords ->
                                    targetHeaderCoords = coords
                                }
                            } else {
                                Modifier
                            }
                        )
                    }

                    AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            visibleItems.forEachIndexed { index, item ->
                                if (index > 0 && item != SettingsItem.COLOR_PALETTE) {
                                    AppGroupDivider()
                                }
                                SettingsRow(
                                    item = item,
                                    settings = settings,
                                    appLanguage = appLanguage,
                                    uiStyle = uiStyle,
                                    miuixBlurEnabled = miuixBlurEnabled,
                                    miuixFloatingNavBar = miuixFloatingNavBar,
                                    miuixTiltHighlight = miuixTiltHighlight,
                                    themeMode = themeMode,
                                    useDynamicColor = useDynamicColor,
                                    colorPalette = colorPalette,
                                    customThemeColor = customThemeColor,
                                    showAccountAvatar = showAccountAvatar,
                                    dynamicIconBackground = dynamicIconBackground,
                                    onMaterial1Selected = {
                                        app.acloudroid.qwq.ui.easteregg.EasterEggBus.triggerMaterial1Banner()
                                    },
                                    monthCoverEnabled = monthCoverEnabled,
                                    navBarDestinations = navBarDestinations,
                                    allowCellularUpload = allowCellularUpload,
                                    requireCharging = requireCharging,
                                    requireBatteryNotLow = requireBatteryNotLow,
                                    maxConcurrentUploads = maxConcurrentUploads,
                                    showBackupNotification = showBackupNotification,
                                    periodicBackupInterval = periodicBackupInterval,
                                    frequency = frequency,
                                    customDays = customDays,
                                    isFullScanRunning = isFullScanRunning,
                                    activeDownloadTask = activeDownloadTask,
                                    onRequestFullScan = {
                                        if (isDemoMode) showDemoUnavailableToast() else showScanWarning = true
                                    },
                                    onRequestDownloadAll = {
                                        if (isDemoMode) {
                                            showDemoUnavailableToast()
                                        } else {
                                            val cur = activeDownloadTask
                                            if (cur != null && (cur.status == BatchDownloadStatus.DOWNLOADING || cur.status == BatchDownloadStatus.PAUSED)) {
                                                showCancelDownloadDialog = true
                                            } else {
                                                scope.launch {
                                                    libraryEstimate = batchDownloadManager.estimateLibrary()
                                                    showDownloadDialog = true
                                                }
                                            }
                                        }
                                    },
                                    onFrequencyChanged = onFrequencyChanged,
                                    onCustomIntervalChanged = onCustomIntervalChanged,
                                    onRequestRelogin = {
                                        if (isDemoMode) onReLogin() else showReloginDialog = true
                                    },
                                    isRepairingScreenshots = isRepairingScreenshots,
                                    repairScreenshotsProgress = repairScreenshotsProgress,
                                    onRequestRepairScreenshots = {
                                        if (isDemoMode) showDemoUnavailableToast() else showRepairScreenshotsDialog = true
                                    },
                                    onRequestClearCache = { showClearCacheDialog = true },
                                    onOpenAbout = { onSelectSubmenu(SettingsSubmenu.ABOUT) },
                                    onOpenNativeUpload = {
                                        if (isDemoMode) showDemoUnavailableToast() else showNativeUploadDialog = true
                                    },
                                    onOpenAiModels = {
                                        if (isDemoMode) showDemoUnavailableToast() else showAiModelsSheet = true
                                    },
                                    onOpenCloudMedia = {
                                        if (isDemoMode) showDemoUnavailableToast() else showCloudMediaDialog = true
                                    },
                                    onOpenICloudWeb = {
                                        if (isDemoMode) showDemoUnavailableToast() else showICloudWebDialog = true
                                    },
                                    onOpenOobe = onOpenOobe
                                )
                            }
                        }
                    }
                }
            }

            if (submenu == SettingsSubmenu.PHOTOS_LIBRARY && fullScanMessage != null) {
                Spacer(Modifier.height(16.dp))
                AppGroupedCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = fullScanMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if (submenu == SettingsSubmenu.ABOUT) {
                AboutDetailContent(settings = settings)
            }

            Spacer(Modifier.height(32.dp + bottomPad))
        }
        }
    }

    val renderDirectoryPane: @Composable (Boolean, Boolean, androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp, Modifier) -> Unit = { highlightSelection, showTopSearchBar, topPad, bottomPad, scrollModifier ->
        Column(
            modifier = scrollModifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            if (topPad > 0.dp) {
                Spacer(Modifier.height(topPad))
            }
            Spacer(Modifier.height(6.dp))

            if (showTopSearchBar) {
                SettingsSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            // Ongoing batch download banner stays visible on top-level directory
            activeDownloadTask?.takeIf {
                it.status == BatchDownloadStatus.DOWNLOADING ||
                    it.status == BatchDownloadStatus.PAUSED ||
                    it.status == BatchDownloadStatus.PREPARING
            }?.let { task ->
                Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    BatchDownloadProgressCard(
                        task = task,
                        onPause = { scope.launch { batchDownloadManager.pause(task.batchId) } },
                        onResume = { scope.launch { batchDownloadManager.startOrResume(task.batchId) } },
                        onCancel = { showCancelDownloadDialog = true }
                    )
                }
            }

            if (searchQuery.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                SettingsSearchResults(
                    results = searchResults,
                    onSelectResult = { hit ->
                        searchQuery = ""
                        if (hit.targetSubmenu != null) {
                            onSelectSubmenu(hit.targetSubmenu)
                        } else {
                            invokeDirectItem(hit.item)
                        }
                    }
                )
            } else {
                SettingsTopLevelDirectory(
                    selectedSubmenu = selectedSubmenu,
                    highlightSelection = highlightSelection,
                    icloudWebUrl = icloudWebUrl,
                    storageSummarySubtitle = storageSummarySubtitle,
                    onSelectSubmenu = { onSelectSubmenu(it) },
                    onInvokeDirectItem = invokeDirectItem
                )
            }

            if (fullScanMessage != null && isCompact) {
                Spacer(Modifier.height(14.dp))
                Box(modifier = Modifier.padding(horizontal = 14.dp)) {
                    AppGroupedCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = fullScanMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(32.dp + bottomPad))
        }
    }

    val isOneUI = uiStyle == UiStyle.ONE_UI

    Box(modifier = modifier.fillMaxSize()) {
        val isOneUI = uiStyle == UiStyle.ONE_UI
        val isMaterial = uiStyle == UiStyle.MATERIAL

        val m3BackIcon: @Composable () -> Unit = {
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .size(40.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .clickable(onClick = onBack)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = AppIcons.back(),
                        contentDescription = stringResource(R.string.action_back),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (isOneUI && !isCompact) {
            // Samsung One UI 8/9 native split-pane Settings:
            // - Left pane owns its own OneUILargeTopBar (28% Viewing Area collapsing "设置" title)
            //   plus a floating frosted-glass search capsule pinned at the bottom.
            // - Right pane starts immediately beneath the status bar with a compact left-aligned
            //   category header (never pushed down by the left pane's large title).
            val leftBackdrop = rememberAppBackdrop()
            val rightBackdrop = rememberAppBackdrop()
            val leftScrollBehavior = rememberAppTopBarScrollBehavior()

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.38f)
                        .widthIn(min = 280.dp, max = 380.dp)
                        .fillMaxHeight()
                ) {
                    CompositionLocalProvider(LocalPageBackdrop provides leftBackdrop) {
                        AppScaffold(
                            modifier = Modifier.fillMaxSize(),
                            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                            topBar = {
                                AppLargeTopBar(
                                    title = stringResource(R.string.settings_title),
                                    navigationIcon = {
                                        AppIconButton(onClick = onBack) {
                                            Icon(AppIcons.back(), contentDescription = stringResource(R.string.action_back))
                                        }
                                    },
                                    scrollBehavior = leftScrollBehavior,
                                    backdrop = leftBackdrop
                                )
                            }
                        ) { leftInnerPadding ->
                            // Always keep the scrollable pane pinned at fillMaxSize() and pass
                            // topPad into internal content so collapsing the header never shifts
                            // the pointer-tracking viewport origin (eliminates One UI twitching).
                            val leftTopPad = leftInnerPadding.calculateTopPadding() + contentPadding.calculateTopPadding()
                            val leftBottomPad = 84.dp + leftInnerPadding.calculateBottomPadding() +
                                contentPadding.calculateBottomPadding()
                            Box(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .appBackdropSource(leftBackdrop)
                                ) {
                                    renderDirectoryPane(
                                        true,
                                        false,
                                        leftTopPad,
                                        leftBottomPad,
                                        leftScrollBehavior.attachScrollModifier(Modifier)
                                    )
                                }
                                SettingsSearchBar(
                                    query = searchQuery,
                                    onQueryChange = { searchQuery = it },
                                    glassBackdrop = leftBackdrop,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                                        .padding(horizontal = 16.dp, vertical = 14.dp)
                                )
                            }
                        }
                    }
                }

                VerticalDivider(
                    modifier = Modifier.fillMaxHeight(),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                )

                Box(
                    modifier = Modifier
                        .weight(0.62f)
                        .fillMaxHeight()
                ) {
                    CompositionLocalProvider(LocalPageBackdrop provides rightBackdrop) {
                        val rightBlurUnder = rightBackdrop.isActive
                        AppScaffold(
                            modifier = Modifier.fillMaxSize(),
                            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                            topBar = {
                                AppSmallTopBar(
                                    title = selectedSubmenu?.let { stringResource(it.titleRes) } ?: "",
                                    centerTitle = false,
                                    actions = {
                                        if (selectedSubmenu == SettingsSubmenu.ICLOUD_STORAGE) {
                                            AppIconButton(
                                                onClick = { storageRefreshNonce++ },
                                                tooltip = stringResource(R.string.storage_action_refresh)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Refresh,
                                                    contentDescription = stringResource(R.string.storage_action_refresh)
                                                )
                                            }
                                        }
                                    },
                                    backdrop = rightBackdrop
                                )
                            }
                        ) { rightInnerPadding ->
                            val rightTopPad = if (rightBlurUnder) {
                                rightInnerPadding.calculateTopPadding() + contentPadding.calculateTopPadding()
                            } else {
                                0.dp
                            }
                            val rightBottomPad = if (rightBlurUnder) {
                                rightInnerPadding.calculateBottomPadding() + contentPadding.calculateBottomPadding()
                            } else {
                                0.dp
                            }
                            val rightBodyModifier = Modifier
                                .fillMaxSize()
                                .appBackdropSource(rightBackdrop)
                                .then(
                                    if (rightBlurUnder) {
                                        Modifier
                                    } else {
                                        Modifier
                                            .padding(rightInnerPadding)
                                            .padding(contentPadding)
                                    }
                                )
                            Box(modifier = rightBodyModifier) {
                                AnimatedContent(
                                    targetState = selectedSubmenu,
                                    transitionSpec = {
                                        (fadeIn(tween(200)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 28 })
                                            .togetherWith(fadeOut(tween(120)))
                                    },
                                    label = "oneUiWideDetail"
                                ) { activeSubmenu ->
                                    if (activeSubmenu == null) {
                                        SettingsDetailEmptyPlaceholder()
                                    } else {
                                        renderDetailPane(activeSubmenu, rightTopPad, rightBottomPad, Modifier)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (isCompact) {
            // Compact single-pane (One UI, Miuix, and Material 3):
            // Layered 2-pane stack so the directory stays mounted underneath (preserving scroll
            // position) and reveals smoothly with parallax during live predictive-back gestures.
            val effectiveTransition = compactTransition ?: CompactSubmenuTransition(
                displayedSubmenu = selectedSubmenu,
                pushProgress = if (selectedSubmenu != null) 1f else 0f,
                predictiveBackProgress = null,
                predictiveBackEdge = BackEventCompat.EDGE_LEFT,
                backCommitExitProgress = 0f,
                backCommitStartProgress = 0f
            )
            val displayedSubmenu = effectiveTransition.displayedSubmenu
            val density = LocalDensity.current
            val gestureShiftPx = with(density) { 28.dp.toPx() }
            val commitSlidePx = with(density) { 84.dp.toPx() }
            val maxCornerPx = with(density) { 28.dp.toPx() }
            val maxShadowPx = with(density) { 18.dp.toPx() }
            val surfaceBg = MaterialTheme.colorScheme.background

            val submenuPresence = when {
                displayedSubmenu == null -> 0f
                effectiveTransition.backCommitExitProgress > 0f -> {
                    val base = (1f - effectiveTransition.backCommitStartProgress).coerceIn(0f, 1f)
                    base * (1f - effectiveTransition.backCommitExitProgress)
                }
                effectiveTransition.predictiveBackProgress != null -> {
                    (1f - effectiveTransition.predictiveBackProgress).coerceIn(0f, 1f)
                }
                else -> effectiveTransition.pushProgress.coerceIn(0f, 1f)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(surfaceBg)
            ) {
                // ---- Base layer: Settings Top-Level Directory (always mounted underneath) ----
                val dirBackdrop = rememberAppBackdrop()
                val dirBlurUnder = dirBackdrop.isActive
                val dirScrollBehavior = rememberAppTopBarScrollBehavior()

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = -size.width * 0.14f * submenuPresence
                        }
                ) {
                    CompositionLocalProvider(LocalPageBackdrop provides dirBackdrop) {
                        AppScaffold(
                            modifier = Modifier.fillMaxSize(),
                            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                            topBar = {
                                if (isOneUI || isMaterial) {
                                    AppLargeTopBar(
                                        title = stringResource(R.string.settings_title),
                                        navigationIcon = {
                                            if (isMaterial) {
                                                m3BackIcon()
                                            } else {
                                                AppIconButton(onClick = onBack) {
                                                    Icon(AppIcons.back(), contentDescription = stringResource(R.string.action_back))
                                                }
                                            }
                                        },
                                        scrollBehavior = dirScrollBehavior,
                                        backdrop = dirBackdrop
                                    )
                                } else {
                                    AppSmallTopBar(
                                        title = stringResource(R.string.settings_title),
                                        centerTitle = true,
                                        navigationIcon = {
                                            AppIconButton(onClick = onBack) {
                                                Icon(AppIcons.back(), contentDescription = stringResource(R.string.action_back))
                                            }
                                        }
                                    )
                                }
                            }
                        ) { innerPadding ->
                            val topPad = if (isOneUI || isMaterial || dirBlurUnder) {
                                innerPadding.calculateTopPadding() + contentPadding.calculateTopPadding()
                            } else {
                                0.dp
                            }
                            val bottomPad = if (dirBlurUnder || isOneUI || isMaterial) {
                                innerPadding.calculateBottomPadding() + contentPadding.calculateBottomPadding()
                            } else {
                                0.dp
                            }
                            val dirBodyModifier = Modifier
                                .fillMaxSize()
                                .appBackdropSource(dirBackdrop)
                                .then(
                                    if (dirBlurUnder || isOneUI || isMaterial) {
                                        Modifier
                                    } else {
                                        Modifier
                                            .padding(innerPadding)
                                            .padding(contentPadding)
                                    }
                                )
                            Box(modifier = Modifier.fillMaxSize()) {
                                Box(modifier = dirBodyModifier) {
                                    renderDirectoryPane(
                                        false,
                                        !isOneUI,
                                        topPad,
                                        if (isOneUI) bottomPad + 84.dp else bottomPad,
                                        dirScrollBehavior.attachScrollModifier(Modifier)
                                    )
                                }
                                if (isOneUI) {
                                    SettingsSearchBar(
                                        query = searchQuery,
                                        onQueryChange = { searchQuery = it },
                                        glassBackdrop = dirBackdrop,
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                                            .padding(horizontal = 20.dp, vertical = 14.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Dimming scrim over the directory while a submenu sits in front of it.
                    if (submenuPresence > 0.005f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.14f * submenuPresence))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {}
                        )
                    }
                }

                // ---- Foreground layer: Active Submenu (with live predictive-back card physics) ----
                if (displayedSubmenu != null) {
                    androidx.compose.runtime.key(displayedSubmenu) {
                        val subBackdrop = rememberAppBackdrop()
                        val subBlurUnder = subBackdrop.isActive
                        val subScrollBehavior = rememberAppTopBarScrollBehavior()
                        val subEdgeSign = if (effectiveTransition.predictiveBackEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin.Center
                                    val commitT = effectiveTransition.backCommitExitProgress
                                    val backP = effectiveTransition.predictiveBackProgress
                                    val pushP = effectiveTransition.pushProgress
                                    when {
                                        commitT > 0f -> {
                                            val startP = effectiveTransition.backCommitStartProgress
                                            val startScale = lerp(1f, 0.90f, startP)
                                            val startTx = subEdgeSign * startP * gestureShiftPx
                                            val startCorner = lerp(0f, maxCornerPx, startP)
                                            val s = lerp(startScale, 0.85f, commitT)
                                            scaleX = s
                                            scaleY = s
                                            translationX = startTx + subEdgeSign * commitSlidePx * commitT
                                            alpha = (1f - commitT).coerceIn(0f, 1f)
                                            clip = true
                                            shape = RoundedCornerShape(startCorner.coerceAtLeast(maxCornerPx * 0.75f))
                                            shadowElevation = maxShadowPx * (1f - commitT)
                                        }

                                        backP != null -> {
                                            val s = lerp(1f, 0.90f, backP)
                                            scaleX = s
                                            scaleY = s
                                            translationX = subEdgeSign * backP * gestureShiftPx
                                            alpha = 1f
                                            val corner = lerp(0f, maxCornerPx, backP)
                                            clip = corner > 0.5f
                                            if (clip) shape = RoundedCornerShape(corner)
                                            shadowElevation = maxShadowPx * backP
                                        }

                                        pushP < 0.999f -> {
                                            scaleX = 1f
                                            scaleY = 1f
                                            translationX = size.width * (1f - pushP)
                                            alpha = (pushP * 2.5f).coerceIn(0f, 1f)
                                            clip = false
                                            shadowElevation = maxShadowPx * 0.6f * (1f - pushP)
                                        }

                                        else -> {
                                            scaleX = 1f
                                            scaleY = 1f
                                            translationX = 0f
                                            alpha = 1f
                                            clip = false
                                            shadowElevation = 0f
                                        }
                                    }
                                }
                                .background(surfaceBg)
                        ) {
                            CompositionLocalProvider(LocalPageBackdrop provides subBackdrop) {
                                val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                val compactSubBg = if (isMaterial && displayedSubmenu == SettingsSubmenu.ICLOUD_STORAGE && !isDarkSurface) {
                                    MaterialTheme.colorScheme.surfaceContainer
                                } else {
                                    null
                                }
                                AppScaffold(
                                    modifier = Modifier.fillMaxSize(),
                                    containerColor = compactSubBg,
                                    contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                                    topBar = {
                                        if (isOneUI || isMaterial) {
                                            AppLargeTopBar(
                                                title = stringResource(displayedSubmenu.titleRes),
                                                navigationIcon = {
                                                    if (isMaterial) {
                                                        m3BackIcon()
                                                    } else {
                                                        AppIconButton(onClick = onBack) {
                                                            Icon(AppIcons.back(), contentDescription = stringResource(R.string.action_back))
                                                        }
                                                    }
                                                },
                                                actions = {
                                                    if (displayedSubmenu == SettingsSubmenu.ICLOUD_STORAGE) {
                                                        AppIconButton(
                                                            onClick = { storageRefreshNonce++ },
                                                            tooltip = stringResource(R.string.storage_action_refresh)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Outlined.Refresh,
                                                                contentDescription = stringResource(R.string.storage_action_refresh)
                                                            )
                                                        }
                                                    }
                                                },
                                                scrollBehavior = subScrollBehavior,
                                                expandedContainerColor = compactSubBg,
                                                backdrop = subBackdrop
                                            )
                                        } else {
                                            AppSmallTopBar(
                                                title = stringResource(displayedSubmenu.titleRes),
                                                centerTitle = true,
                                                navigationIcon = {
                                                    AppIconButton(onClick = onBack) {
                                                        Icon(AppIcons.back(), contentDescription = stringResource(R.string.action_back))
                                                    }
                                                },
                                                actions = {
                                                    if (displayedSubmenu == SettingsSubmenu.ICLOUD_STORAGE) {
                                                        AppIconButton(
                                                            onClick = { storageRefreshNonce++ },
                                                            tooltip = stringResource(R.string.storage_action_refresh)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Outlined.Refresh,
                                                                contentDescription = stringResource(R.string.storage_action_refresh)
                                                            )
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                ) { innerPadding ->
                                    val topPad = if (subBlurUnder || isOneUI || isMaterial) {
                                        innerPadding.calculateTopPadding() + contentPadding.calculateTopPadding()
                                    } else {
                                        0.dp
                                    }
                                    val bottomPad = if (subBlurUnder || isOneUI || isMaterial) {
                                        innerPadding.calculateBottomPadding() + contentPadding.calculateBottomPadding()
                                    } else {
                                        0.dp
                                    }
                                    val subBodyModifier = Modifier
                                        .fillMaxSize()
                                        .appBackdropSource(subBackdrop)
                                        .then(
                                            if (subBlurUnder || isOneUI || isMaterial) {
                                                Modifier
                                            } else {
                                                Modifier
                                                    .padding(innerPadding)
                                                    .padding(contentPadding)
                                            }
                                        )
                                    Box(modifier = subBodyModifier) {
                                        renderDetailPane(
                                            displayedSubmenu,
                                            topPad,
                                            bottomPad,
                                            subScrollBehavior.attachScrollModifier(Modifier)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (isMaterial) {
            // Wide / tablet / Surface Pro 9 Android 16 Material 3 Expressive split-pane Settings:
            // - Left pane: compact "← 设置" bar + search + category list on surfaceContainerLow.
            // - Right pane: own AppScaffold with collapsing Material3LargeTopBar for the active
            //   submenu (keyed by submenu so switching categories resets header to expanded).
            val wideDirScrollBehavior = rememberAppTopBarScrollBehavior()
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.38f)
                        .widthIn(min = 280.dp, max = 380.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    AppScaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                        topBar = {
                            AppSmallTopBar(
                                title = stringResource(R.string.settings_title),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                navigationIcon = {
                                    AppIconButton(onClick = onBack) {
                                        Icon(AppIcons.back(), contentDescription = stringResource(R.string.action_back))
                                    }
                                }
                            )
                        }
                    ) { leftInnerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(leftInnerPadding)
                                .padding(contentPadding)
                        ) {
                            renderDirectoryPane(
                                true,
                                true,
                                0.dp,
                                0.dp,
                                wideDirScrollBehavior.attachScrollModifier(Modifier)
                            )
                        }
                    }
                }

                VerticalDivider(
                    modifier = Modifier.fillMaxHeight(),
                    thickness = 0.8.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                )

                Box(
                    modifier = Modifier
                        .weight(0.62f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    AnimatedContent(
                        targetState = selectedSubmenu,
                        transitionSpec = {
                            (fadeIn(tween(200)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 28 })
                                .togetherWith(fadeOut(tween(120)))
                        },
                        label = "m3WideDetail"
                    ) { activeSubmenu ->
                        if (activeSubmenu == null) {
                            SettingsDetailEmptyPlaceholder()
                        } else {
                            androidx.compose.runtime.key(activeSubmenu) {
                                val rightScrollBehavior = rememberAppTopBarScrollBehavior()
                                val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                val rightPaneBg = if (activeSubmenu == SettingsSubmenu.ICLOUD_STORAGE && !isDarkSurface) {
                                    MaterialTheme.colorScheme.surfaceContainer
                                } else {
                                    MaterialTheme.colorScheme.background
                                }
                                AppScaffold(
                                    modifier = Modifier.fillMaxSize(),
                                    containerColor = rightPaneBg,
                                    contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                                    topBar = {
                                        AppLargeTopBar(
                                            title = stringResource(activeSubmenu.titleRes),
                                            actions = {
                                                if (activeSubmenu == SettingsSubmenu.ICLOUD_STORAGE) {
                                                    AppIconButton(
                                                        onClick = { storageRefreshNonce++ },
                                                        tooltip = stringResource(R.string.storage_action_refresh)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.Refresh,
                                                            contentDescription = stringResource(R.string.storage_action_refresh)
                                                        )
                                                    }
                                                }
                                            },
                                            scrollBehavior = rightScrollBehavior,
                                            expandedContainerColor = rightPaneBg
                                        )
                                    }
                                ) { rightInnerPadding ->
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        renderDetailPane(
                                            activeSubmenu,
                                            rightInnerPadding.calculateTopPadding() + contentPadding.calculateTopPadding(),
                                            rightInnerPadding.calculateBottomPadding() + contentPadding.calculateBottomPadding(),
                                            rightScrollBehavior.attachScrollModifier(Modifier)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val wideDirScrollBehavior = rememberAppTopBarScrollBehavior()
            val wideSubScrollBehavior = rememberAppTopBarScrollBehavior()
            CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop) {
                AppScaffold(
                    modifier = Modifier.fillMaxSize(),
                    contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                    topBar = {
                        AppSmallTopBar(
                            title = selectedSubmenu?.let { stringResource(it.titleRes) } ?: topBarTitle,
                            centerTitle = true,
                            navigationIcon = {
                                AppIconButton(onClick = onBack) {
                                    Icon(AppIcons.back(), contentDescription = stringResource(R.string.action_back))
                                }
                            },
                            actions = {
                                if (selectedSubmenu == SettingsSubmenu.ICLOUD_STORAGE) {
                                    AppIconButton(
                                        onClick = { storageRefreshNonce++ },
                                        tooltip = stringResource(R.string.storage_action_refresh)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = stringResource(R.string.storage_action_refresh)
                                        )
                                    }
                                }
                            }
                        )
                    }
                ) { innerPadding ->
                    val topPad = if (blurScrollUnder) {
                        innerPadding.calculateTopPadding() + contentPadding.calculateTopPadding()
                    } else {
                        0.dp
                    }
                    val bottomPad = if (blurScrollUnder) {
                        innerPadding.calculateBottomPadding() + contentPadding.calculateBottomPadding()
                    } else {
                        0.dp
                    }
                    val bodyModifier = Modifier
                        .fillMaxSize()
                        .appBackdropSource(pageBackdrop)
                        .then(
                            if (blurScrollUnder) {
                                Modifier
                            } else {
                                Modifier
                                    .padding(innerPadding)
                                    .padding(contentPadding)
                            }
                        )

                    // Wide / foldable unfolded / tablet (Material 3 / Miuix): persistent dual-pane Master-Detail
                    Row(modifier = bodyModifier) {
                        Box(
                            modifier = Modifier
                                .weight(0.38f)
                                .widthIn(min = 280.dp, max = 380.dp)
                                .fillMaxHeight()
                                .then(
                                    if (uiStyle == UiStyle.MATERIAL) {
                                        Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            renderDirectoryPane(
                                true,
                                true,
                                topPad,
                                bottomPad,
                                wideDirScrollBehavior.attachScrollModifier(Modifier)
                            )
                        }

                        VerticalDivider(
                            modifier = Modifier.fillMaxHeight(),
                            thickness = if (uiStyle == UiStyle.MATERIAL) 0.8.dp else 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                        )

                        Box(
                            modifier = Modifier
                                .weight(0.62f)
                                .fillMaxHeight()
                        ) {
                            AnimatedContent(
                                targetState = selectedSubmenu,
                                transitionSpec = {
                                    (fadeIn(tween(200)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 28 })
                                        .togetherWith(fadeOut(tween(120)))
                                },
                                label = "settingsWideDetail"
                            ) { activeSubmenu ->
                                if (activeSubmenu == null) {
                                    SettingsDetailEmptyPlaceholder()
                                } else {
                                    renderDetailPane(
                                        activeSubmenu,
                                        topPad,
                                        bottomPad,
                                        wideSubScrollBehavior.attachScrollModifier(Modifier)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        app.acloudroid.qwq.ui.easteregg.Material1LollipopBanner(
            visible = showMaterial1LollipopBanner,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
        )

        if (showScanWarning) {
            FullScanWarningDialog(
                frequency = frequency,
                customDays = customDays,
                onConfirm = {
                    showScanWarning = false
                    onStartFullScan()
                },
                onDismiss = { showScanWarning = false }
            )
        }

        if (showDownloadDialog) {
            BatchDownloadPrecheckDialog(
                estimate = libraryEstimate,
                onConfirm = { chosenPath ->
                    showDownloadDialog = false
                    scope.launch {
                        batchDownloadManager.prepareAndStartBatch(chosenPath)
                    }
                },
                onDismiss = { showDownloadDialog = false }
            )
        }

        if (showCancelDownloadDialog) {
            val currentTask = activeDownloadTask
            BatchDownloadCancelDialog(
                completedCount = currentTask?.successCount ?: 0,
                targetPath = currentTask?.targetRelativePath ?: "DCIM/Camera",
                onKeepAndCancel = {
                    showCancelDownloadDialog = false
                    currentTask?.let { t ->
                        scope.launch { batchDownloadManager.cancelAndRollback(t.batchId, deleteDownloaded = false) }
                    }
                },
                onDeleteAndCancel = {
                    showCancelDownloadDialog = false
                    currentTask?.let { t ->
                        scope.launch { batchDownloadManager.cancelAndRollback(t.batchId, deleteDownloaded = true) }
                    }
                },
                onDismiss = { showCancelDownloadDialog = false }
            )
        }

        if (showReloginDialog) {
            AppAlertDialog(
                onDismissRequest = { showReloginDialog = false },
                title = stringResource(R.string.settings_dialog_re_login_title),
                summary = stringResource(R.string.settings_dialog_re_login_msg),
                confirmText = stringResource(R.string.settings_dialog_re_login_confirm),
                isDestructive = true,
                onConfirm = {
                    showReloginDialog = false
                    onReLogin()
                },
                dismissText = stringResource(R.string.action_cancel)
            )
        }

        if (showRepairScreenshotsDialog) {
            val container = remember(context) { (context.applicationContext as IClouDroidApp).container }
            AppAlertDialog(
                onDismissRequest = { showRepairScreenshotsDialog = false },
                title = stringResource(R.string.settings_dialog_repair_screenshots_title),
                summary = stringResource(R.string.settings_dialog_repair_screenshots_msg),
                confirmText = stringResource(R.string.action_confirm),
                onConfirm = {
                    showRepairScreenshotsDialog = false
                    if (!isRepairingScreenshots) {
                        isRepairingScreenshots = true
                        repairScreenshotsProgress = 0 to 0
                        scope.launch {
                            val result = container.photoRepository.repairMissedScreenshotTags { done, total ->
                                repairScreenshotsProgress = done to total
                            }
                            isRepairingScreenshots = false
                            repairScreenshotsProgress = null
                            val msg = result.fold(
                                onSuccess = { r ->
                                    when {
                                        r.totalCandidates == 0 ->
                                            context.getString(R.string.settings_toast_repair_screenshots_none)
                                        r.failed > 0 ->
                                            context.getString(
                                                R.string.settings_toast_repair_screenshots_partial,
                                                r.patched,
                                                r.alreadyTagged,
                                                r.failed
                                            )
                                        else ->
                                            context.getString(
                                                R.string.settings_toast_repair_screenshots_done,
                                                r.patched,
                                                r.alreadyTagged
                                            )
                                    }
                                },
                                onFailure = { e ->
                                    context.getString(
                                        R.string.settings_toast_repair_screenshots_failed,
                                        e.message ?: "unknown"
                                    )
                                }
                            )
                            android.widget.Toast.makeText(
                                context,
                                msg,
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                },
                dismissText = stringResource(R.string.action_cancel)
            )
        }

        if (showClearCacheDialog) {
            val container = remember(context) { (context.applicationContext as IClouDroidApp).container }
            AppAlertDialog(
                onDismissRequest = { showClearCacheDialog = false },
                title = stringResource(R.string.settings_dialog_clear_cache_title),
                summary = stringResource(R.string.settings_dialog_clear_cache_msg),
                confirmText = stringResource(R.string.action_confirm),
                isDestructive = true,
                onConfirm = {
                    showClearCacheDialog = false
                    scope.launch {
                        val success = app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory.clearCaches(context, container)
                        if (success) {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.settings_toast_cache_cleared),
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                },
                dismissText = stringResource(R.string.action_cancel)
            )
        }

        if (showNativeUploadDialog) {
            NativeUploadDialog(
                repository = remember(context) {
                    (context.applicationContext as IClouDroidApp).container.nativeUploadRepository
                },
                onDismiss = { showNativeUploadDialog = false }
            )
        }

        if (showCloudMediaDialog) {
            CloudMediaActivationDialog(
                onDismiss = { showCloudMediaDialog = false },
                onOpenSystemSettings = {
                    showCloudMediaDialog = false
                    try {
                        val intent = Intent(MediaStore.ACTION_PICK_IMAGES_SETTINGS)
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = android.net.Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    }
                }
            )
        }

        if (showICloudWebDialog) {
            ICloudWebDialog(
                url = icloudWebUrl,
                onDismiss = { showICloudWebDialog = false }
            )
        }

        if (showAiModelsSheet) {
            val coordinator = remember(context) {
                (context.applicationContext as IClouDroidApp).container.aiPhotoCoordinator
            }
            AiModelManagerSheet(
                coordinator = coordinator,
                settings = settings,
                onDismiss = { showAiModelsSheet = false }
            )
        }
    }
}

@Composable
private fun buildSettingsSearchCandidates(
    supportsBlurStyle: Boolean,
    miuixBlurEnabled: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    icloudWebUrl: String
): List<SettingsSearchCandidate> {
    val result = mutableListOf<SettingsSearchCandidate>()
    for (item in SettingsItem.entries) {
        val visible = when (item) {
            SettingsItem.AUTO_CHECK_UPDATE -> app.acloudroid.qwq.BuildConfig.ENABLE_SELF_UPDATE
            SettingsItem.REMINDERS_FULL_SCREEN -> app.acloudroid.qwq.BuildConfig.ENABLE_FULL_SCREEN_INTENT
            SettingsItem.KEEP_BACKGROUND_ALIVE -> isIgnoringBatteryOptimizations
            SettingsItem.MIUIX_BLUR,
            SettingsItem.MIUIX_FLOATING_NAV_BAR -> supportsBlurStyle
            SettingsItem.MIUIX_TILT_HIGHLIGHT ->
                supportsBlurStyle && miuixBlurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            else -> true
        }
        if (!visible) continue

        val submenu = SettingsCatalog.itemToSubmenu[item]
        val categoryLabel = when {
            submenu != null -> stringResource(submenu.titleRes)
            item == SettingsItem.ICLOUD_STORAGE -> stringResource(R.string.settings_section_system_services)
            item == SettingsItem.CLOUD_MEDIA_PROVIDER -> stringResource(R.string.settings_group_system_integration)
            item == SettingsItem.ICLOUD_WEB -> stringResource(R.string.settings_group_quick_access)
            else -> ""
        }
        val (title, subtitle) = when (item) {
            SettingsItem.ICLOUD_STORAGE -> stringResource(R.string.settings_item_icloud_storage) to stringResource(R.string.settings_item_icloud_storage_desc)
            SettingsItem.ICLOUD_WEB -> stringResource(R.string.settings_group_quick_access) to icloudWebUrl
            SettingsItem.APP_LANGUAGE -> stringResource(R.string.settings_item_language) to ""
            SettingsItem.UI_STYLE -> stringResource(R.string.settings_item_ui_style) to stringResource(R.string.settings_item_ui_style_desc)
            SettingsItem.MIUIX_BLUR -> stringResource(R.string.settings_item_miuix_blur) to stringResource(R.string.settings_item_miuix_blur_desc)
            SettingsItem.MIUIX_FLOATING_NAV_BAR -> stringResource(R.string.settings_item_miuix_floating_nav) to stringResource(R.string.settings_item_miuix_floating_nav_desc)
            SettingsItem.MIUIX_TILT_HIGHLIGHT -> stringResource(R.string.settings_item_miuix_tilt_highlight) to stringResource(R.string.settings_item_miuix_tilt_highlight_desc)
            SettingsItem.THEME_MODE -> stringResource(R.string.theme_title) to stringResource(R.string.theme_subtitle)
            SettingsItem.DYNAMIC_COLOR -> stringResource(R.string.theme_dynamic_color) to stringResource(R.string.theme_dynamic_color_desc)
            SettingsItem.COLOR_PALETTE -> stringResource(R.string.settings_item_color_palette_title) to stringResource(R.string.settings_item_color_palette_desc)
            SettingsItem.DYNAMIC_ICON_BACKGROUND -> stringResource(R.string.settings_item_dynamic_icon_bg) to stringResource(R.string.settings_item_dynamic_icon_bg_desc)
            SettingsItem.SHOW_ACCOUNT_AVATAR -> stringResource(R.string.settings_item_show_account_avatar) to stringResource(R.string.settings_item_show_account_avatar_desc_on)
            SettingsItem.CLOUD_MEDIA_PROVIDER -> stringResource(R.string.settings_item_cloud_media) to stringResource(
                if (app.acloudroid.qwq.BuildConfig.ENABLE_SHIZUKU) {
                    R.string.settings_item_cloud_media_desc_shizuku
                } else {
                    R.string.settings_item_cloud_media_desc_play
                }
            )
            SettingsItem.FULL_SCAN -> stringResource(R.string.settings_group_photos_library) to stringResource(R.string.settings_item_full_scan_desc_idle)
            SettingsItem.DOWNLOAD_ALL -> stringResource(R.string.settings_item_download_all) to stringResource(R.string.settings_item_download_all_desc_idle)
            SettingsItem.RE_LOGIN -> stringResource(R.string.settings_item_re_login) to stringResource(R.string.settings_item_re_login_desc)
            SettingsItem.MONTH_COVER_PREVIEW -> stringResource(R.string.settings_item_month_cover) to stringResource(R.string.settings_item_month_cover_desc_on)
            SettingsItem.LIVE_PHOTO_DOWNLOAD_FORMAT -> stringResource(R.string.settings_item_live_photo_format) to stringResource(R.string.settings_item_live_photo_format_desc)
            SettingsItem.MAP_TILE_PROVIDER -> stringResource(R.string.settings_item_map_provider) to stringResource(R.string.settings_item_map_provider_desc)
            SettingsItem.SCAN_FREQUENCY -> stringResource(R.string.settings_item_scan_freq_title_short) to stringResource(R.string.settings_group_auto_scan_desc)
            SettingsItem.CUSTOM_INTERVAL -> stringResource(R.string.settings_item_custom_interval) to stringResource(R.string.settings_item_custom_interval_desc_off)
            SettingsItem.NAV_BAR_ITEMS -> stringResource(R.string.settings_group_navigation) to stringResource(R.string.settings_group_navigation_desc)
            SettingsItem.BACKUP_CELLULAR_DATA -> stringResource(R.string.settings_item_backup_cellular) to stringResource(R.string.settings_item_backup_cellular_desc_on)
            SettingsItem.BACKUP_REQUIRE_CHARGING -> stringResource(R.string.settings_item_backup_charging) to stringResource(R.string.settings_item_backup_charging_desc_on)
            SettingsItem.BACKUP_BATTERY_NOT_LOW -> stringResource(R.string.settings_item_backup_battery) to stringResource(R.string.settings_item_backup_battery_desc_on)
            SettingsItem.BACKUP_CONCURRENT_LIMIT -> stringResource(R.string.settings_item_backup_concurrent) to stringResource(R.string.settings_item_backup_concurrent_desc, 3)
            SettingsItem.BACKUP_NOTIFICATION -> stringResource(R.string.settings_item_backup_notification) to stringResource(R.string.settings_item_backup_notification_desc_on)
            SettingsItem.NATIVE_LARGE_UPLOAD -> stringResource(R.string.settings_item_native_upload) to stringResource(R.string.settings_item_native_upload_desc_off)
            SettingsItem.EDGE_AI_ENABLED -> stringResource(R.string.settings_item_edge_ai_enabled) to stringResource(R.string.settings_subgroup_edge_ai_desc)
            SettingsItem.EDGE_AI_MODELS -> stringResource(R.string.settings_item_edge_ai_models) to stringResource(R.string.settings_item_edge_ai_models_none)
            SettingsItem.EDGE_AI_SKIP_SCREENSHOTS -> stringResource(R.string.settings_item_edge_ai_skip_screenshots) to stringResource(R.string.settings_item_edge_ai_skip_screenshots_desc)
            SettingsItem.EDGE_AI_REQUIRE_CHARGING_WIFI -> stringResource(R.string.settings_item_edge_ai_charging_wifi) to ""
            SettingsItem.EDGE_AI_INDEX_CONTROL -> stringResource(R.string.settings_item_edge_ai_index) to stringResource(R.string.settings_item_edge_ai_index_desc, 0, 0)
            SettingsItem.BATTERY_OPTIMIZATION -> stringResource(R.string.settings_item_battery_opt) to stringResource(R.string.settings_item_battery_opt_desc_off)
            SettingsItem.KEEP_BACKGROUND_ALIVE -> stringResource(R.string.settings_item_keep_alive) to stringResource(R.string.settings_item_keep_alive_desc_off)
            SettingsItem.PERIODIC_BACKUP_INTERVAL -> stringResource(R.string.settings_item_backup_interval) to stringResource(R.string.settings_item_backup_interval_desc)
            SettingsItem.DRIVE_DISPLAY_MODE -> stringResource(R.string.settings_item_drive_mode_title) to stringResource(R.string.settings_item_drive_mode_desc)
            SettingsItem.DRIVE_SORT_FIELD -> stringResource(R.string.settings_item_drive_sort_field_title) to stringResource(R.string.settings_item_drive_sort_field_desc)
            SettingsItem.DRIVE_SORT_ORDER -> stringResource(R.string.settings_item_drive_sort_order_title) to stringResource(R.string.settings_item_drive_sort_order_desc)
            SettingsItem.REMINDERS_EXACT_ALARM -> stringResource(R.string.settings_item_reminders_exact_alarm) to stringResource(R.string.settings_item_reminders_exact_alarm_desc_off)
            SettingsItem.REMINDERS_FULL_SCREEN -> stringResource(R.string.settings_item_reminders_fullscreen) to stringResource(R.string.settings_item_reminders_fullscreen_desc_off)
            SettingsItem.REMINDERS_DEFAULT_STRONG_ALARM -> stringResource(R.string.settings_item_reminders_strong_default) to stringResource(R.string.settings_item_reminders_strong_default_desc)
            SettingsItem.REMINDERS_PRIORITY_ALARM_BINDING -> stringResource(R.string.settings_item_reminders_priority_binding) to stringResource(R.string.settings_item_reminders_priority_binding_desc)
            SettingsItem.REMINDERS_ALL_DAY_TIME -> stringResource(R.string.settings_item_reminders_allday_time) to stringResource(R.string.settings_item_reminders_allday_time_desc)
            SettingsItem.REMINDERS_SYNC_INTERVAL -> stringResource(R.string.settings_item_reminders_sync_interval) to stringResource(R.string.settings_item_reminders_sync_interval_desc_wm)
            SettingsItem.CALENDAR_SYNC_ENABLED -> stringResource(R.string.settings_item_calendar_sync_enabled) to stringResource(R.string.settings_submenu_calendar_sync_sub)
            SettingsItem.CALENDAR_SYNC_NOW -> stringResource(R.string.settings_item_calendar_sync_now) to stringResource(R.string.settings_item_calendar_sync_now_never)
            SettingsItem.CALENDAR_SYNC_RANGE -> stringResource(R.string.settings_item_calendar_sync_range) to stringResource(R.string.settings_item_calendar_sync_range_desc)
            SettingsItem.CALENDAR_SYNC_INTERVAL -> stringResource(R.string.settings_item_calendar_sync_interval) to stringResource(R.string.settings_item_calendar_sync_interval_desc_wm)
            SettingsItem.CONTACTS_SYNC_ENABLED -> stringResource(R.string.settings_item_contacts_sync_enabled) to stringResource(R.string.settings_submenu_contacts_sync_sub)
            SettingsItem.CONTACTS_SYNC_NOW -> stringResource(R.string.settings_item_contacts_sync_now) to stringResource(R.string.settings_item_contacts_sync_now_never)
            SettingsItem.CONTACTS_SYNC_PHOTOS -> stringResource(R.string.settings_item_contacts_sync_photos) to stringResource(R.string.settings_item_contacts_sync_photos_desc)
            SettingsItem.CONTACTS_SYNC_INTERVAL -> stringResource(R.string.settings_item_contacts_sync_interval) to stringResource(R.string.settings_item_contacts_sync_interval_desc_wm)
            SettingsItem.AUTO_CHECK_UPDATE -> stringResource(R.string.settings_item_auto_update_title) to stringResource(R.string.settings_item_auto_update_desc)
            SettingsItem.REPAIR_SCREENSHOT_TAGS -> stringResource(R.string.settings_item_repair_screenshots) to stringResource(R.string.settings_item_repair_screenshots_desc)
            SettingsItem.CLEAR_THUMBNAIL_CACHE -> stringResource(R.string.settings_item_clear_thumbnail_cache) to stringResource(R.string.settings_item_clear_thumbnail_cache_desc)
            SettingsItem.REPLAY_OOBE -> stringResource(R.string.settings_item_replay_oobe) to stringResource(R.string.settings_item_replay_oobe_desc)
            SettingsItem.ABOUT -> stringResource(R.string.settings_item_about_title) to stringResource(R.string.settings_item_about_desc)
        }
        result.add(
            SettingsSearchCandidate(
                item = item,
                title = title,
                subtitle = subtitle,
                categoryLabel = categoryLabel,
                targetSubmenu = submenu,
                aliases = SettingsCatalog.aliasesFor(item)
            )
        )
    }
    return result
}

@Composable
private fun FullScanWarningDialog(
    frequency: ScanFrequency,
    customDays: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_full_scan_dialog_title),
        confirmText = stringResource(R.string.settings_full_scan_start),
        onConfirm = onConfirm,
        dismissText = stringResource(R.string.action_cancel)
    ) {
        Text(stringResource(R.string.settings_full_scan_dialog_desc_1))
        Spacer(Modifier.height(8.dp))
        if (frequency != ScanFrequency.OFF) {
            val cadenceDesc = when (frequency) {
                ScanFrequency.DAILY -> stringResource(R.string.settings_scan_freq_daily)
                ScanFrequency.WEEKLY -> stringResource(R.string.settings_scan_freq_weekly)
                ScanFrequency.MONTHLY -> stringResource(R.string.settings_scan_freq_monthly)
                ScanFrequency.CUSTOM -> stringResource(R.string.settings_scan_freq_custom, customDays)
                ScanFrequency.OFF -> ""
            }
            Text(
                stringResource(R.string.settings_full_scan_dialog_desc_2_on, cadenceDesc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
        }
        Text(
            stringResource(R.string.settings_full_scan_dialog_desc_3),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsRow(
    item: SettingsItem,
    settings: AppSettings,
    appLanguage: AppLanguage,
    uiStyle: UiStyle,
    miuixBlurEnabled: Boolean,
    miuixFloatingNavBar: Boolean,
    miuixTiltHighlight: Boolean,
    themeMode: ThemeMode,
    useDynamicColor: Boolean,
    colorPalette: app.acloudroid.qwq.ui.theme.AppColorPalette,
    customThemeColor: Int,
    showAccountAvatar: Boolean,
    dynamicIconBackground: Boolean,
    onMaterial1Selected: () -> Unit,
    monthCoverEnabled: Boolean,
    navBarDestinations: Set<app.acloudroid.qwq.ui.navigation.AppDestination>,
    allowCellularUpload: Boolean,
    requireCharging: Boolean,
    requireBatteryNotLow: Boolean,
    maxConcurrentUploads: Int,
    showBackupNotification: Boolean,
    periodicBackupInterval: Long,
    frequency: ScanFrequency,
    customDays: Int,
    isFullScanRunning: Boolean,
    activeDownloadTask: BatchDownloadTaskEntity?,
    onRequestFullScan: () -> Unit,
    onRequestDownloadAll: () -> Unit,
    onFrequencyChanged: (ScanFrequency) -> Unit,
    onCustomIntervalChanged: (Int) -> Unit,
    onRequestRelogin: () -> Unit,
    isRepairingScreenshots: Boolean = false,
    repairScreenshotsProgress: Pair<Int, Int>? = null,
    onRequestRepairScreenshots: () -> Unit = {},
    onRequestClearCache: () -> Unit = {},
    onOpenAbout: () -> Unit,
    onOpenNativeUpload: () -> Unit = {},
    onOpenAiModels: () -> Unit = {},
    onOpenCloudMedia: () -> Unit = {},
    onOpenICloudWeb: () -> Unit = {},
    onOpenOobe: () -> Unit = {}
) {
    val context = LocalContext.current

    when (item) {
        SettingsItem.NATIVE_LARGE_UPLOAD -> {
            val repo = remember(context) {
                (context.applicationContext as IClouDroidApp).container.nativeUploadRepository
            }
            val nativeStatus by repo.status.collectAsStateWithLifecycle()
            ActionRow(
                title = stringResource(R.string.settings_item_native_upload),
                subtitle = if (nativeStatus.loggedIn) {
                    stringResource(R.string.settings_item_native_upload_desc_on, nativeStatus.appleId.orEmpty())
                } else {
                    stringResource(R.string.settings_item_native_upload_desc_off)
                },
                showArrow = true,
                onClick = onOpenNativeUpload
            )
        }
        SettingsItem.EDGE_AI_ENABLED -> {
            val coordinator = remember(context) {
                (context.applicationContext as IClouDroidApp).container.aiPhotoCoordinator
            }
            val enabled by settings.edgeAiEnabled.collectAsStateWithLifecycle()
            val privacyAccepted by settings.edgeAiPrivacyNoticeAccepted.collectAsStateWithLifecycle()
            val models by coordinator.modelManager.state.collectAsStateWithLifecycle()
            val visionTier by settings.edgeAiVisionTier.collectAsStateWithLifecycle()
            val facePetEnabled by settings.edgeAiFacePetEnabled.collectAsStateWithLifecycle()
            val flagshipPetEnabled by settings.edgeAiFlagshipPetEnabled.collectAsStateWithLifecycle()
            val ocrEnabled by settings.edgeAiOcrEnabled.collectAsStateWithLifecycle()
            val semanticEnabled by settings.edgeAiSemanticEnabled.collectAsStateWithLifecycle()
            val allEnabledModelsReady = models.areAllEnabledReady(
                visionTier = visionTier,
                facePetEnabled = facePetEnabled,
                flagshipPetEnabled = flagshipPetEnabled,
                ocrEnabled = ocrEnabled,
                semanticEnabled = semanticEnabled
            )
            var showPrivacyDialog by remember { mutableStateOf(false) }

            fun activateEdgeAi() {
                settings.setEdgeAiEnabled(true)
                if (!allEnabledModelsReady) {
                    onOpenAiModels()
                } else {
                    app.acloudroid.qwq.feature.photos.ai.work.AiIndexScheduler.scheduleIncremental(
                        context,
                        settings
                    )
                }
            }

            val demoBlocked = (context.applicationContext as? IClouDroidApp)?.container?.sessionManager?.isDemoMode == true
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_edge_ai_enabled),
                summary = if (demoBlocked) stringResource(R.string.demo_feature_requires_login) else null,
                checked = if (demoBlocked) false else enabled,
                onCheckedChange = { checked ->
                    if (demoBlocked) {
                        android.widget.Toast.makeText(context, context.getString(R.string.demo_feature_requires_login), android.widget.Toast.LENGTH_SHORT).show()
                        return@AppSwitchPreference
                    }
                    if (checked) {
                        if (!privacyAccepted) {
                            showPrivacyDialog = true
                        } else {
                            activateEdgeAi()
                        }
                    } else {
                        settings.setEdgeAiEnabled(false)
                        app.acloudroid.qwq.feature.photos.ai.work.AiIndexScheduler.cancel(context)
                    }
                }
            )
            if (showPrivacyDialog) {
                EdgeAiPrivacyNoticeDialog(
                    onConfirm = {
                        showPrivacyDialog = false
                        settings.setEdgeAiPrivacyNoticeAccepted(true)
                        activateEdgeAi()
                    },
                    onDismiss = { showPrivacyDialog = false }
                )
            }
        }
        SettingsItem.EDGE_AI_MODELS -> {
            val coordinator = remember(context) {
                (context.applicationContext as IClouDroidApp).container.aiPhotoCoordinator
            }
            val models by coordinator.modelManager.state.collectAsStateWithLifecycle()
            val visionTier by settings.edgeAiVisionTier.collectAsStateWithLifecycle()
            val subtitle = if (!models.hasAnyPackReady) {
                stringResource(R.string.settings_item_edge_ai_models_none)
            } else {
                stringResource(
                    R.string.settings_item_edge_ai_models_desc,
                    stringResource(visionTier.labelRes),
                    android.text.format.Formatter.formatShortFileSize(context, models.totalStorageBytes)
                )
            }
            ActionRow(
                title = stringResource(R.string.settings_item_edge_ai_models),
                subtitle = subtitle,
                showArrow = true,
                onClick = onOpenAiModels
            )
        }
        SettingsItem.EDGE_AI_SKIP_SCREENSHOTS -> {
            val checked by settings.edgeAiSkipScreenshots.collectAsStateWithLifecycle()
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_edge_ai_skip_screenshots),
                summary = stringResource(R.string.settings_item_edge_ai_skip_screenshots_desc),
                checked = checked,
                onCheckedChange = { settings.setEdgeAiSkipScreenshots(it) }
            )
        }
        SettingsItem.EDGE_AI_REQUIRE_CHARGING_WIFI -> {
            val checked by settings.edgeAiRequireChargingWifi.collectAsStateWithLifecycle()
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_edge_ai_charging_wifi),
                summary = null,
                checked = checked,
                onCheckedChange = { enabled ->
                    settings.setEdgeAiRequireChargingWifi(enabled)
                    app.acloudroid.qwq.feature.photos.ai.work.AiIndexScheduler.rescheduleForConstraintChange(
                        context,
                        settings
                    )
                }
            )
        }
        SettingsItem.EDGE_AI_INDEX_CONTROL -> {
            val coordinator = remember(context) {
                (context.applicationContext as IClouDroidApp).container.aiPhotoCoordinator
            }
            val enabled by settings.edgeAiEnabled.collectAsStateWithLifecycle()
            val visionTier by settings.edgeAiVisionTier.collectAsStateWithLifecycle()
            val facePetEnabled by settings.edgeAiFacePetEnabled.collectAsStateWithLifecycle()
            val flagshipPetEnabled by settings.edgeAiFlagshipPetEnabled.collectAsStateWithLifecycle()
            val ocrEnabled by settings.edgeAiOcrEnabled.collectAsStateWithLifecycle()
            val semanticEnabled by settings.edgeAiSemanticEnabled.collectAsStateWithLifecycle()
            val models by coordinator.modelManager.state.collectAsStateWithLifecycle()
            val prog by coordinator.indexingProgress.collectAsStateWithLifecycle()
            val stats by coordinator.observeAiStats().collectAsStateWithLifecycle(
                initialValue = app.acloudroid.qwq.feature.photos.data.db.AiIndexStatsRow(0, 0, 0, 0)
            )
            val activeModelsReady = !models.isAnyDownloading && models.areAllEnabledReady(
                visionTier = visionTier,
                facePetEnabled = facePetEnabled,
                flagshipPetEnabled = flagshipPetEnabled,
                ocrEnabled = ocrEnabled,
                semanticEnabled = semanticEnabled
            )
            val subtitle = when {
                prog.isRunning -> prog.formatRunningText(context)
                prog.pausedThermal -> stringResource(
                    R.string.settings_item_edge_ai_index_paused_thermal,
                    maxOf(stats.facePetCount, stats.semanticCount),
                    stats.visibleTotal
                )
                else -> stringResource(
                    R.string.settings_item_edge_ai_index_desc,
                    maxOf(stats.facePetCount, stats.semanticCount),
                    stats.visibleTotal
                )
            }
            ActionRow(
                title = stringResource(R.string.settings_item_edge_ai_index),
                subtitle = subtitle,
                enabled = enabled && activeModelsReady && !prog.isRunning,
                trailing = if (prog.isRunning) {
                    { AppCircularProgressIndicator(size = 20.dp) }
                } else null,
                onClick = {
                    if (activeModelsReady) {
                        app.acloudroid.qwq.feature.photos.ai.work.AiIndexScheduler.scheduleIncremental(
                            context,
                            settings,
                            immediateUserTriggered = true
                        )
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.ai_index_started_toast),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        onOpenAiModels()
                    }
                }
            )
        }
        SettingsItem.BATTERY_OPTIMIZATION -> {
            val powerManager = remember { context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager }
            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
            val isIgnoring = remember(lifecycleState) {
                powerManager.isIgnoringBatteryOptimizations(context.packageName)
            }
            val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current

            AppSwitchPreference(
                title = stringResource(R.string.settings_item_battery_opt),
                summary = if (isIgnoring) stringResource(R.string.settings_item_battery_opt_desc_on) else stringResource(R.string.settings_item_battery_opt_desc_off),
                checked = isIgnoring,
                onCheckedChange = {
                    val opened = app.acloudroid.qwq.util.SystemSettingsIntents.openBatteryOptimizationSettings(
                        context = context,
                        requestDirectExemption = !isIgnoring
                    )
                    if (!opened && !isIgnoring) {
                        android.util.Log.e("SettingsScreen", "Failed to launch battery optimization intent")
                        android.widget.Toast.makeText(context, context.getString(R.string.settings_item_cloud_media_toast_manual), android.widget.Toast.LENGTH_SHORT).show()
                    }
                },
                bottomAction = {
                    Text(
                        text = stringResource(R.string.settings_item_battery_opt_help),
                        style = MaterialTheme.typography.bodySmall.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clickable { uriHandler.openUri("https://dontkillmyapp.com/") }
                    )
                }
            )
        }

        SettingsItem.KEEP_BACKGROUND_ALIVE -> {
            val keepBackgroundAlive by settings.keepBackgroundAlive.collectAsStateWithLifecycle()
            val demoBlocked = (context.applicationContext as? IClouDroidApp)?.container?.sessionManager?.isDemoMode == true

            AppSwitchPreference(
                title = stringResource(R.string.settings_item_keep_alive),
                summary = when {
                    demoBlocked -> stringResource(R.string.demo_feature_requires_login)
                    keepBackgroundAlive -> stringResource(R.string.settings_item_keep_alive_desc_on)
                    else -> stringResource(R.string.settings_item_keep_alive_desc_off)
                },
                checked = if (demoBlocked) false else keepBackgroundAlive,
                onCheckedChange = { newValue ->
                    if (demoBlocked) {
                        android.widget.Toast.makeText(context, context.getString(R.string.demo_feature_requires_login), android.widget.Toast.LENGTH_SHORT).show()
                        return@AppSwitchPreference
                    }
                    settings.setKeepBackgroundAlive(newValue)
                    if (newValue) {
                        app.acloudroid.qwq.feature.photos.work.KeepAliveBackupService.start(context)
                    } else {
                        app.acloudroid.qwq.feature.photos.work.KeepAliveBackupService.stop(context)
                    }
                    app.acloudroid.qwq.feature.reminders.work.RemindersSyncScheduler.apply(context, settings)
                    app.acloudroid.qwq.feature.calendar.work.CalendarSyncScheduler.apply(context, settings)
                    app.acloudroid.qwq.feature.contacts.work.ContactsSyncScheduler.apply(context, settings)
                }
            )
        }

        SettingsItem.PERIODIC_BACKUP_INTERVAL -> {
            var showCustomIntervalDialog by remember { mutableStateOf(false) }
            val demoBlocked = (context.applicationContext as? IClouDroidApp)?.container?.sessionManager?.isDemoMode == true

            DropdownRow(
                title = stringResource(R.string.settings_item_backup_interval),
                subtitle = if (demoBlocked) stringResource(R.string.demo_feature_requires_login) else if (periodicBackupInterval == 0L) stringResource(R.string.settings_item_backup_interval_desc_immediate) else stringResource(R.string.settings_item_backup_interval_desc),
                current = when (periodicBackupInterval) {
                    0L -> stringResource(R.string.settings_backup_interval_immediate_short)
                    15L -> stringResource(R.string.settings_backup_interval_15m)
                    30L -> stringResource(R.string.settings_backup_interval_30m)
                    60L -> stringResource(R.string.settings_backup_interval_1h)
                    else -> stringResource(R.string.settings_backup_interval_custom_val, periodicBackupInterval)
                },
                options = listOf(
                    0L to stringResource(R.string.settings_backup_interval_immediate),
                    15L to stringResource(R.string.settings_backup_interval_15m),
                    30L to stringResource(R.string.settings_backup_interval_30m),
                    60L to stringResource(R.string.settings_backup_interval_1h),
                    -1L to stringResource(R.string.settings_backup_interval_custom)
                ) + (if (listOf(0L, 15L, 30L, 60L, -1L).contains(periodicBackupInterval)) emptyList() else listOf(periodicBackupInterval to stringResource(R.string.settings_backup_interval_custom_val, periodicBackupInterval))),
                selectedValue = periodicBackupInterval,
                onSelect = {
                    if (demoBlocked) {
                        android.widget.Toast.makeText(context, context.getString(R.string.demo_feature_requires_login), android.widget.Toast.LENGTH_SHORT).show()
                        return@DropdownRow
                    }
                    if (it == -1L) {
                        showCustomIntervalDialog = true
                    } else {
                        settings.setPeriodicBackupInterval(it)
                        app.acloudroid.qwq.feature.photos.work.PhotoBackupWorker.scheduleBackup(context)
                    }
                }
            )

            if (showCustomIntervalDialog) {
                var customInput by remember { mutableStateOf(periodicBackupInterval.toString()) }
                AppAlertDialog(
                    onDismissRequest = { showCustomIntervalDialog = false },
                    title = stringResource(R.string.settings_item_backup_interval),
                    confirmText = stringResource(R.string.action_confirm),
                    onConfirm = {
                        val value = customInput.toLongOrNull() ?: 15L
                        settings.setPeriodicBackupInterval(value)
                        app.acloudroid.qwq.feature.photos.work.PhotoBackupWorker.scheduleBackup(context)
                        showCustomIntervalDialog = false
                    },
                    dismissText = stringResource(R.string.action_cancel)
                ) {
                    Text(stringResource(R.string.settings_item_backup_interval), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    AppTextField(
                        value = customInput,
                        onValueChange = { customInput = it },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        singleLine = true
                    )
                }
            }
        }

        SettingsItem.BACKUP_CELLULAR_DATA -> {
            val demoBlocked = (context.applicationContext as? IClouDroidApp)?.container?.sessionManager?.isDemoMode == true
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_backup_cellular),
                summary = if (demoBlocked) stringResource(R.string.demo_feature_requires_login) else if (allowCellularUpload) stringResource(R.string.settings_item_backup_cellular_desc_on) else stringResource(R.string.settings_item_backup_cellular_desc_off),
                checked = if (demoBlocked) false else allowCellularUpload,
                onCheckedChange = {
                    if (demoBlocked) {
                        android.widget.Toast.makeText(context, context.getString(R.string.demo_feature_requires_login), android.widget.Toast.LENGTH_SHORT).show()
                        return@AppSwitchPreference
                    }
                    settings.setAllowCellularUpload(it)
                    app.acloudroid.qwq.feature.photos.work.PhotoBackupWorker.scheduleBackup(context)
                }
            )
        }

        SettingsItem.BACKUP_REQUIRE_CHARGING -> {
            val demoBlocked = (context.applicationContext as? IClouDroidApp)?.container?.sessionManager?.isDemoMode == true
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_backup_charging),
                summary = if (demoBlocked) stringResource(R.string.demo_feature_requires_login) else if (requireCharging) stringResource(R.string.settings_item_backup_charging_desc_on) else stringResource(R.string.settings_item_backup_charging_desc_off),
                checked = if (demoBlocked) false else requireCharging,
                onCheckedChange = {
                    if (demoBlocked) {
                        android.widget.Toast.makeText(context, context.getString(R.string.demo_feature_requires_login), android.widget.Toast.LENGTH_SHORT).show()
                        return@AppSwitchPreference
                    }
                    settings.setRequireCharging(it)
                    app.acloudroid.qwq.feature.photos.work.PhotoBackupWorker.scheduleBackup(context)
                }
            )
        }

        SettingsItem.BACKUP_BATTERY_NOT_LOW -> {
            val demoBlocked = (context.applicationContext as? IClouDroidApp)?.container?.sessionManager?.isDemoMode == true
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_backup_battery),
                summary = if (demoBlocked) stringResource(R.string.demo_feature_requires_login) else if (requireBatteryNotLow) stringResource(R.string.settings_item_backup_battery_desc_on) else stringResource(R.string.settings_item_backup_battery_desc_off),
                checked = if (demoBlocked) false else requireBatteryNotLow,
                onCheckedChange = {
                    if (demoBlocked) {
                        android.widget.Toast.makeText(context, context.getString(R.string.demo_feature_requires_login), android.widget.Toast.LENGTH_SHORT).show()
                        return@AppSwitchPreference
                    }
                    settings.setRequireBatteryNotLow(it)
                    app.acloudroid.qwq.feature.photos.work.PhotoBackupWorker.scheduleBackup(context)
                }
            )
        }

        SettingsItem.BACKUP_CONCURRENT_LIMIT -> DropdownRow(
            title = stringResource(R.string.settings_item_backup_concurrent),
            subtitle = stringResource(R.string.settings_item_backup_concurrent_desc, 3),
            current = stringResource(R.string.settings_item_backup_concurrent_val, maxConcurrentUploads) + when (maxConcurrentUploads) {
                1 -> " " + stringResource(R.string.settings_item_backup_concurrent_val_1)
                2 -> " " + stringResource(R.string.settings_item_backup_concurrent_val_2)
                3 -> " " + stringResource(R.string.settings_item_backup_concurrent_val_3)
                else -> ""
            },
            options = listOf(
                1 to stringResource(R.string.settings_item_backup_concurrent_val_1_full),
                2 to stringResource(R.string.settings_item_backup_concurrent_val_2_full),
                3 to stringResource(R.string.settings_item_backup_concurrent_val_3_full)
            ),
            selectedValue = maxConcurrentUploads,
            onSelect = { settings.setMaxConcurrentUploads(it) }
        )

        SettingsItem.BACKUP_NOTIFICATION -> AppSwitchPreference(
            title = stringResource(R.string.settings_item_backup_notification),
            summary = if (showBackupNotification) stringResource(R.string.settings_item_backup_notification_desc_on) else stringResource(R.string.settings_item_backup_notification_desc_off),
            checked = showBackupNotification,
            onCheckedChange = { settings.setShowBackupNotification(it) }
        )

        SettingsItem.ICLOUD_STORAGE -> Unit

        SettingsItem.ICLOUD_WEB -> {
            val isChinaMainland = remember(context) {
                (context.applicationContext as? IClouDroidApp)
                    ?.container?.sessionManager?.isChinaMainland() ?: true
            }
            ActionRow(
                title = stringResource(R.string.settings_group_quick_access),
                subtitle = if (isChinaMainland) "https://www.icloud.com.cn" else "https://www.icloud.com",
                trailing = {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                onClick = onOpenICloudWeb
            )
        }

        SettingsItem.NAV_BAR_ITEMS -> {
            Column(modifier = Modifier.fillMaxWidth()) {
                app.acloudroid.qwq.ui.navigation.AppDestination.entries.forEach { dest ->
                    val isPhotos = dest == app.acloudroid.qwq.ui.navigation.AppDestination.Photos
                    AppSwitchPreference(
                        title = stringResource(dest.labelRes),
                        checked = isPhotos || dest in navBarDestinations,
                        enabled = !isPhotos,
                        startAction = {
                            Icon(
                                imageVector = AppIcons.forDestination(dest),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                        },
                        onCheckedChange = { checked ->
                            val newSet = if (checked) {
                                navBarDestinations + dest
                            } else {
                                navBarDestinations - dest
                            }
                            if (newSet.isNotEmpty()) {
                                settings.setNavBarDestinations(newSet)
                            }
                        }
                    )
                }
            }
        }

        SettingsItem.APP_LANGUAGE -> {
            val systemDefaultLabel = stringResource(R.string.language_system_default)
            DropdownRow(
                title = stringResource(R.string.settings_item_language),
                subtitle = "",
                current = if (appLanguage == AppLanguage.SYSTEM) systemDefaultLabel else appLanguage.nativeName,
                options = AppLanguage.entries.map {
                    it to (if (it == AppLanguage.SYSTEM) systemDefaultLabel else it.nativeName)
                },
                selectedValue = appLanguage,
                onSelect = { settings.setAppLanguage(it) }
            )
        }

        SettingsItem.UI_STYLE -> DropdownRow(
            title = stringResource(R.string.settings_item_ui_style),
            subtitle = stringResource(R.string.settings_item_ui_style_desc),
            current = stringResource(uiStyle.labelRes),
            options = UiStyle.selectableEntries.map { it to stringResource(it.labelRes) },
            selectedValue = uiStyle,
            onSelect = { chosen ->
                val wasM1 = uiStyle == UiStyle.MATERIAL1
                settings.setUiStyle(chosen)
                if (chosen == UiStyle.MATERIAL1 && !wasM1) {
                    onMaterial1Selected()
                }
            }
        )

        SettingsItem.MIUIX_BLUR -> {
            val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_miuix_blur),
                summary = if (supported) {
                    stringResource(R.string.settings_item_miuix_blur_desc)
                } else {
                    stringResource(R.string.settings_item_miuix_blur_unsupported)
                },
                checked = miuixBlurEnabled && supported,
                enabled = supported,
                onCheckedChange = { settings.setMiuixBlurEnabled(it) }
            )
        }

        SettingsItem.MIUIX_FLOATING_NAV_BAR -> {
            val blurActive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && miuixBlurEnabled
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_miuix_floating_nav),
                summary = stringResource(R.string.settings_item_miuix_floating_nav_desc),
                checked = miuixFloatingNavBar && blurActive,
                enabled = blurActive,
                onCheckedChange = { settings.setMiuixFloatingNavBar(it) }
            )
        }

        SettingsItem.MIUIX_TILT_HIGHLIGHT -> {
            val blurActive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && miuixBlurEnabled
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_miuix_tilt_highlight),
                summary = stringResource(R.string.settings_item_miuix_tilt_highlight_desc),
                checked = miuixTiltHighlight && blurActive,
                enabled = blurActive,
                onCheckedChange = { settings.setMiuixTiltHighlight(it) }
            )
        }

        SettingsItem.THEME_MODE -> DropdownRow(
            title = stringResource(R.string.theme_title),
            subtitle = "",
            current = stringResource(themeMode.labelRes),
            options = ThemeMode.entries.map { it to stringResource(it.labelRes) },
            selectedValue = themeMode,
            onSelect = { settings.setThemeMode(it) }
        )

        SettingsItem.DYNAMIC_COLOR -> {
            val isM1 = uiStyle == UiStyle.MATERIAL1
            val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isM1
            AppSwitchPreference(
                title = stringResource(R.string.theme_dynamic_color),
                summary = when {
                    isM1 -> stringResource(R.string.theme_dynamic_color_m1_hint)
                    supported -> stringResource(R.string.theme_dynamic_color_desc)
                    else -> stringResource(R.string.theme_dynamic_color_unsupported)
                },
                checked = useDynamicColor && supported,
                enabled = supported,
                onCheckedChange = { settings.setUseDynamicColor(it) }
            )
        }

        SettingsItem.COLOR_PALETTE -> {
            val isM1 = uiStyle == UiStyle.MATERIAL1
            val dynamicActive = isM1 || (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            AnimatedVisibility(
                visible = !dynamicActive,
                enter = expandVertically(
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Top
                ) + fadeIn(animationSpec = tween(durationMillis = 220)),
                exit = shrinkVertically(
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Top
                ) + fadeOut(animationSpec = tween(durationMillis = 160))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AppGroupDivider()
                    ColorPalettePicker(
                        selectedPalette = colorPalette,
                        customSeedArgb = customThemeColor,
                        themeMode = themeMode,
                        onSelect = { chosen ->
                            settings.setColorPalette(chosen)
                            if (useDynamicColor) {
                                settings.setUseDynamicColor(false)
                            }
                        },
                        onSelectCustomColor = { argb ->
                            settings.setCustomThemeColor(argb)
                            settings.setColorPalette(app.acloudroid.qwq.ui.theme.AppColorPalette.CUSTOM)
                            if (useDynamicColor) {
                                settings.setUseDynamicColor(false)
                            }
                            settings.setCustomThemeColorPreview(null)
                        },
                        onPreviewCustomColor = { previewArgb ->
                            settings.setCustomThemeColorPreview(previewArgb)
                        }
                    )
                }
            }
        }

        SettingsItem.DYNAMIC_ICON_BACKGROUND -> {
            val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_dynamic_icon_bg),
                summary = if (supported) {
                    stringResource(R.string.settings_item_dynamic_icon_bg_desc)
                } else {
                    stringResource(R.string.theme_dynamic_color_unsupported)
                },
                checked = dynamicIconBackground && supported,
                enabled = supported,
                onCheckedChange = { enabled ->
                    settings.setDynamicIconBackground(enabled)
                    app.acloudroid.qwq.ui.theme.AppIconManager.applyDynamicIconBackground(context, enabled)
                }
            )
        }

        SettingsItem.SHOW_ACCOUNT_AVATAR -> AppSwitchPreference(
            title = stringResource(R.string.settings_item_show_account_avatar),
            summary = if (showAccountAvatar) stringResource(R.string.settings_item_show_account_avatar_desc_on) else stringResource(R.string.settings_item_show_account_avatar_desc_off),
            checked = showAccountAvatar,
            onCheckedChange = { settings.setShowAccountAvatar(it) }
        )

        SettingsItem.MONTH_COVER_PREVIEW -> AppSwitchPreference(
            title = stringResource(R.string.settings_item_month_cover),
            summary = if (monthCoverEnabled) {
                stringResource(R.string.settings_item_month_cover_desc_on)
            } else {
                stringResource(R.string.settings_item_month_cover_desc_off)
            },
            checked = monthCoverEnabled,
            onCheckedChange = { settings.setMonthCoverEnabled(it) }
        )

        SettingsItem.CLOUD_MEDIA_PROVIDER -> {
            val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            val descRes = when {
                !supported -> R.string.settings_item_cloud_media_desc_req
                app.acloudroid.qwq.BuildConfig.ENABLE_SHIZUKU -> R.string.settings_item_cloud_media_desc_shizuku
                else -> R.string.settings_item_cloud_media_desc_play
            }
            ActionRow(
                title = stringResource(R.string.settings_item_cloud_media),
                subtitle = stringResource(descRes),
                enabled = supported,
                trailing = {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                onClick = onOpenCloudMedia
            )
        }

        SettingsItem.FULL_SCAN -> ActionRow(
            title = stringResource(R.string.settings_group_photos_library),
            subtitle = if (isFullScanRunning) stringResource(R.string.settings_item_full_scan_desc_scanning) else stringResource(R.string.settings_item_full_scan_desc_idle),
            enabled = !isFullScanRunning,
            trailing = {
                if (isFullScanRunning) {
                    AppCircularProgressIndicator(size = 20.dp)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                }
            },
            onClick = onRequestFullScan
        )

        SettingsItem.REPAIR_SCREENSHOT_TAGS -> ActionRow(
            title = stringResource(R.string.settings_item_repair_screenshots),
            subtitle = if (isRepairingScreenshots) {
                val prog = repairScreenshotsProgress
                if (prog != null && prog.second > 0) {
                    stringResource(R.string.settings_item_repair_screenshots_running, prog.first, prog.second)
                } else {
                    stringResource(R.string.settings_item_repair_screenshots_scanning)
                }
            } else {
                stringResource(R.string.settings_item_repair_screenshots_desc)
            },
            enabled = !isRepairingScreenshots,
            showArrow = !isRepairingScreenshots,
            trailing = if (isRepairingScreenshots) {
                { AppCircularProgressIndicator(size = 20.dp) }
            } else {
                null
            },
            onClick = onRequestRepairScreenshots
        )

        SettingsItem.CLEAR_THUMBNAIL_CACHE -> ActionRow(
            title = stringResource(R.string.settings_item_clear_thumbnail_cache),
            subtitle = stringResource(R.string.settings_item_clear_thumbnail_cache_desc),
            showArrow = true,
            onClick = onRequestClearCache
        )

        SettingsItem.DOWNLOAD_ALL -> {
            val isDownloading = activeDownloadTask?.status == BatchDownloadStatus.DOWNLOADING
            val isPaused = activeDownloadTask?.status == BatchDownloadStatus.PAUSED
            val isPreparing = activeDownloadTask?.status == BatchDownloadStatus.PREPARING

            ActionRow(
                title = stringResource(R.string.settings_item_download_all),
                subtitle = when {
                    isPreparing -> stringResource(R.string.settings_item_download_all_desc_prep)
                    isDownloading && activeDownloadTask != null -> stringResource(R.string.settings_item_download_all_desc_dl, activeDownloadTask.targetRelativePath, activeDownloadTask.successCount, activeDownloadTask.totalCount)
                    isPaused && activeDownloadTask != null -> stringResource(R.string.settings_item_download_all_desc_pause, activeDownloadTask.successCount, activeDownloadTask.totalCount)
                    else -> stringResource(R.string.settings_item_download_all_desc_idle)
                },
                enabled = true,
                showArrow = !(isDownloading || isPreparing),
                trailing = if (isDownloading || isPreparing) {
                    { AppCircularProgressIndicator(size = 20.dp) }
                } else {
                    null
                },
                onClick = onRequestDownloadAll
            )
        }

        SettingsItem.RE_LOGIN -> {
            ActionRow(
                title = stringResource(R.string.settings_item_re_login),
                subtitle = stringResource(R.string.settings_item_re_login_desc),
                enabled = true,
                showArrow = true,
                onClick = onRequestRelogin
            )
        }

        SettingsItem.SCAN_FREQUENCY -> DropdownRow(
            title = stringResource(R.string.settings_item_scan_freq_title_short),
            subtitle = stringResource(R.string.settings_item_scan_freq_desc_off),
            current = stringResource(frequency.labelRes),
            options = ScanFrequency.entries.map { it to stringResource(it.labelRes) },
            onSelect = onFrequencyChanged
        )

        SettingsItem.LIVE_PHOTO_DOWNLOAD_FORMAT -> {
            val format by settings.livePhotoDownloadFormat.collectAsStateWithLifecycle()
            DropdownRow(
                title = stringResource(R.string.settings_item_live_photo_format),
                subtitle = stringResource(R.string.settings_item_live_photo_format_desc),
                current = stringResource(format.labelRes),
                options = LivePhotoDownloadFormat.entries.map { it to stringResource(it.labelRes) },
                onSelect = { settings.setLivePhotoDownloadFormat(it) }
            )
        }

        SettingsItem.MAP_TILE_PROVIDER -> {
            val pref by settings.mapTileProvider.collectAsStateWithLifecycle()
            val isChinaAccount = remember(context) {
                (context.applicationContext as? app.acloudroid.qwq.IClouDroidApp)
                    ?.container?.sessionManager?.isChinaMainland() ?: true
            }
            val chinaPhotoRatio by produceState<Float?>(initialValue = null, context) {
                val dao = (context.applicationContext as? app.acloudroid.qwq.IClouDroidApp)
                    ?.container?.photoDatabase?.photoDao() ?: return@produceState
                val stats = runCatching {
                    withContext(Dispatchers.IO) { dao.getGeoRegionStats() }
                }.getOrNull() ?: return@produceState
                value = if (stats.totalCount >= app.acloudroid.qwq.data.settings.MIN_GEO_PHOTOS_FOR_AUTO_MAP) {
                    stats.chinaMainlandCount.toFloat() / stats.totalCount.toFloat()
                } else {
                    null
                }
            }
            val currentLocale = androidx.compose.ui.platform.LocalConfiguration.current.locales.get(0)
                ?: java.util.Locale.getDefault()
            val resolved = remember(pref, isChinaAccount, currentLocale, chinaPhotoRatio) {
                app.acloudroid.qwq.data.settings.resolveMapProvider(pref, isChinaAccount, currentLocale, chinaPhotoRatio)
            }
            val isAuto = pref == app.acloudroid.qwq.data.settings.MapTileProviderPreference.AUTO
            val subtitle = if (isAuto) {
                stringResource(R.string.settings_item_map_provider_desc_resolved, stringResource(resolved.labelRes))
            } else {
                stringResource(R.string.settings_item_map_provider_desc)
            }
            DropdownRow(
                title = stringResource(R.string.settings_item_map_provider),
                subtitle = subtitle,
                current = stringResource(pref.labelRes),
                options = app.acloudroid.qwq.data.settings.MapTileProviderPreference.entries.map {
                    it to stringResource(it.labelRes)
                },
                onSelect = { settings.setMapTileProvider(it) }
            )
        }

        SettingsItem.CUSTOM_INTERVAL -> DropdownRow(
            title = stringResource(R.string.settings_item_custom_interval),
            subtitle = if (frequency == ScanFrequency.CUSTOM) {
                stringResource(R.string.settings_item_custom_interval_desc_on, customDays)
            } else {
                stringResource(R.string.settings_item_custom_interval_desc_off)
            },
            enabled = frequency == ScanFrequency.CUSTOM,
            current = stringResource(R.string.settings_item_custom_interval_val, customDays),
            options = CUSTOM_DAY_OPTIONS.map { it to stringResource(R.string.settings_item_custom_interval_val, it) },
            onSelect = { onCustomIntervalChanged(it) }
        )

        SettingsItem.DRIVE_DISPLAY_MODE -> {
            val displayMode by settings.driveDisplayMode.collectAsStateWithLifecycle()
            DropdownRow(
                title = stringResource(R.string.settings_item_drive_mode_title),
                subtitle = stringResource(R.string.settings_item_drive_mode_desc),
                current = stringResource(displayMode.labelRes),
                options = DriveDisplayMode.entries.map { it to stringResource(it.labelRes) },
                onSelect = { settings.setDriveDisplayMode(it) }
            )
        }

        SettingsItem.DRIVE_SORT_FIELD -> {
            val sortField by settings.driveSortField.collectAsStateWithLifecycle()
            DropdownRow(
                title = stringResource(R.string.settings_item_drive_sort_field_title),
                subtitle = stringResource(R.string.settings_item_drive_sort_field_desc),
                current = stringResource(sortField.labelRes),
                options = DriveSortField.entries.map { it to stringResource(it.labelRes) },
                onSelect = { settings.setDriveSortField(it) }
            )
        }

        SettingsItem.DRIVE_SORT_ORDER -> {
            val sortOrder by settings.driveSortOrder.collectAsStateWithLifecycle()
            DropdownRow(
                title = stringResource(R.string.settings_item_drive_sort_order_title),
                subtitle = stringResource(R.string.settings_item_drive_sort_order_desc),
                current = stringResource(sortOrder.labelRes),
                options = DriveSortOrder.entries.map { it to stringResource(it.labelRes) },
                onSelect = { settings.setDriveSortOrder(it) }
            )
        }

        SettingsItem.REMINDERS_EXACT_ALARM -> {
            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            var granted by remember {
                mutableStateOf(app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler.canScheduleExactAlarms(context))
            }
            androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        granted = app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler.canScheduleExactAlarms(context)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }
            ActionRow(
                title = stringResource(R.string.settings_item_reminders_exact_alarm),
                subtitle = if (granted) {
                    stringResource(R.string.settings_item_reminders_exact_alarm_desc_on)
                } else {
                    stringResource(R.string.settings_item_reminders_exact_alarm_desc_off)
                },
                showArrow = true,
                onClick = {
                    app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler.openExactAlarmSettings(context)
                }
            )
        }

        SettingsItem.REMINDERS_FULL_SCREEN -> {
            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            var granted by remember {
                mutableStateOf(app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler.canUseFullScreenIntent(context))
            }
            androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        granted = app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler.canUseFullScreenIntent(context)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }
            val isMiui = app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler.isMiuiOrHyperOs()
            ActionRow(
                title = stringResource(R.string.settings_item_reminders_fullscreen),
                subtitle = when {
                    granted -> stringResource(R.string.settings_item_reminders_fullscreen_desc_on)
                    isMiui -> stringResource(R.string.settings_item_reminders_fullscreen_desc_miui)
                    else -> stringResource(R.string.settings_item_reminders_fullscreen_desc_off)
                },
                showArrow = true,
                onClick = {
                    app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler.openFullScreenIntentSettings(context)
                }
            )
        }

        SettingsItem.REMINDERS_PRIORITY_ALARM_BINDING -> {
            val binding by settings.remindersPriorityAlarmBinding.collectAsStateWithLifecycle()
            val remScope = rememberCoroutineScope()
            DropdownRow(
                title = stringResource(R.string.settings_item_reminders_priority_binding),
                subtitle = stringResource(R.string.settings_item_reminders_priority_binding_desc),
                current = stringResource(binding.labelRes),
                options = app.acloudroid.qwq.data.settings.RemindersPriorityAlarmBinding.entries.map {
                    it to stringResource(it.labelRes)
                },
                selectedValue = binding,
                onSelect = { selectedBinding ->
                    settings.setRemindersPriorityAlarmBinding(selectedBinding)
                    remScope.launch {
                        app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler.rescheduleAll(context)
                    }
                }
            )
        }

        SettingsItem.REMINDERS_DEFAULT_STRONG_ALARM -> {
            val strongDefault by settings.remindersDefaultStrongAlarm.collectAsStateWithLifecycle()
            val remScope = rememberCoroutineScope()
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_reminders_strong_default),
                summary = stringResource(R.string.settings_item_reminders_strong_default_desc),
                checked = strongDefault,
                onCheckedChange = { enabled ->
                    settings.setRemindersDefaultStrongAlarm(enabled)
                    remScope.launch {
                        app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler.rescheduleAll(context)
                    }
                }
            )
        }

        SettingsItem.REMINDERS_ALL_DAY_TIME -> {
            val allDayHour by settings.remindersAllDayHour.collectAsStateWithLifecycle()
            val allDayMinute by settings.remindersAllDayMinute.collectAsStateWithLifecycle()
            val remScope = rememberCoroutineScope()
            val formatted = String.format(java.util.Locale.getDefault(), "%02d:%02d", allDayHour, allDayMinute)
            ActionRow(
                title = stringResource(R.string.settings_item_reminders_allday_time),
                subtitle = stringResource(R.string.settings_item_reminders_allday_time_value, formatted),
                showArrow = true,
                onClick = {
                    android.app.TimePickerDialog(
                        context,
                        { _, h, min ->
                            settings.setRemindersAllDayTime(h, min)
                            remScope.launch {
                                app.acloudroid.qwq.feature.reminders.alarm.ReminderAlarmScheduler.rescheduleAll(context)
                            }
                        },
                        allDayHour,
                        allDayMinute,
                        true
                    ).show()
                }
            )
        }

        SettingsItem.REMINDERS_SYNC_INTERVAL -> {
            val keepAlive by settings.keepBackgroundAlive.collectAsStateWithLifecycle()
            val syncInterval by settings.remindersSyncIntervalMinutes.collectAsStateWithLifecycle()
            val options = buildList {
                add(0L to stringResource(R.string.enum_freq_off))
                if (keepAlive) {
                    add(5L to stringResource(R.string.settings_reminders_sync_5m))
                }
                add(15L to stringResource(R.string.settings_backup_interval_15m))
                add(30L to stringResource(R.string.settings_backup_interval_30m))
                add(60L to stringResource(R.string.settings_backup_interval_1h))
                add(120L to stringResource(R.string.settings_reminders_sync_2h))
                add(360L to stringResource(R.string.settings_reminders_sync_6h))
            }
            val currentLabel = options.firstOrNull { it.first == syncInterval }?.second
                ?: if (syncInterval <= 0L) stringResource(R.string.enum_freq_off)
                else stringResource(R.string.settings_backup_interval_custom_val, syncInterval)
            DropdownRow(
                title = stringResource(R.string.settings_item_reminders_sync_interval),
                subtitle = if (keepAlive) {
                    stringResource(R.string.settings_item_reminders_sync_interval_desc_keepalive)
                } else {
                    stringResource(R.string.settings_item_reminders_sync_interval_desc_wm)
                },
                current = currentLabel,
                options = options,
                selectedValue = syncInterval,
                onSelect = { minutes ->
                    settings.setRemindersSyncIntervalMinutes(minutes)
                    app.acloudroid.qwq.feature.reminders.work.RemindersSyncScheduler.apply(context, settings)
                }
            )
        }

        SettingsItem.CALENDAR_SYNC_ENABLED -> {
            val calEnabled by settings.calendarSyncEnabled.collectAsStateWithLifecycle()
            val calRepo = (context.applicationContext as IClouDroidApp).container.calendarSyncRepository
            val calState by calRepo.uiState.collectAsStateWithLifecycle()
            val calScope = rememberCoroutineScope()
            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            var enablePermLaunchMs by remember { mutableStateOf(0L) }

            val permLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                val allGranted = grants.isNotEmpty() && grants.values.all { it }
                if (allGranted) {
                    calScope.launch {
                        val outcome = calRepo.setEnabled(true)
                        when (outcome) {
                            is app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome.Success -> {
                                android.widget.Toast.makeText(
                                    context,
                                    context.getString(
                                        R.string.settings_calendar_sync_toast_ok,
                                        outcome.collectionsCount,
                                        outcome.totalEvents,
                                    ),
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                            is app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome.Error -> {
                                android.widget.Toast.makeText(
                                    context,
                                    context.getString(R.string.settings_calendar_sync_toast_fail, outcome.message),
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                            is app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome.AuthError -> {
                                android.widget.Toast.makeText(
                                    context,
                                    context.getString(R.string.settings_calendar_sync_toast_fail, outcome.message),
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                            else -> Unit
                        }
                    }
                } else {
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.settings_calendar_permission_missing),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    // If the system suppressed the dialog (permanently denied), jump straight to App Settings.
                    if (System.currentTimeMillis() - enablePermLaunchMs < 400L) {
                        app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager.openAppPermissionSettings(context)
                    }
                }
            }

            androidx.compose.runtime.LaunchedEffect(calEnabled) {
                calRepo.refreshAccountStatusFromSystem()
            }
            androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        calRepo.refreshAccountStatusFromSystem()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }

            val demoBlocked = (context.applicationContext as? IClouDroidApp)?.container?.sessionManager?.isDemoMode == true
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_calendar_sync_enabled),
                summary = when {
                    demoBlocked -> stringResource(R.string.demo_feature_requires_login)
                    calEnabled -> {
                        val acctLabel = calState.accountName.ifBlank { "iCloud" }
                        stringResource(R.string.settings_item_calendar_sync_enabled_desc_on, acctLabel)
                    }
                    else -> stringResource(R.string.settings_item_calendar_sync_enabled_desc_off)
                },
                checked = if (demoBlocked) false else calEnabled,
                onCheckedChange = { wantEnable ->
                    if (demoBlocked) {
                        android.widget.Toast.makeText(context, context.getString(R.string.demo_feature_requires_login), android.widget.Toast.LENGTH_SHORT).show()
                        return@AppSwitchPreference
                    }
                    if (!wantEnable) {
                        calScope.launch { calRepo.setEnabled(false) }
                    } else if (!app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager.hasCalendarPermissions(context)) {
                        enablePermLaunchMs = System.currentTimeMillis()
                        permLauncher.launch(
                            arrayOf(
                                android.Manifest.permission.READ_CALENDAR,
                                android.Manifest.permission.WRITE_CALENDAR,
                            )
                        )
                    } else {
                        calScope.launch {
                            val outcome = calRepo.setEnabled(true)
                            when (outcome) {
                                is app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome.Success -> {
                                    android.widget.Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.settings_calendar_sync_toast_ok,
                                            outcome.collectionsCount,
                                            outcome.totalEvents,
                                        ),
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                                is app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome.Error -> {
                                    android.widget.Toast.makeText(
                                        context,
                                        context.getString(R.string.settings_calendar_sync_toast_fail, outcome.message),
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                                is app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome.AuthError -> {
                                    android.widget.Toast.makeText(
                                        context,
                                        context.getString(R.string.settings_calendar_sync_toast_fail, outcome.message),
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            )
        }

        SettingsItem.CALENDAR_SYNC_NOW -> {
            val calEnabled by settings.calendarSyncEnabled.collectAsStateWithLifecycle()
            val calRepo = (context.applicationContext as IClouDroidApp).container.calendarSyncRepository
            val calState by calRepo.uiState.collectAsStateWithLifecycle()
            val calScope = rememberCoroutineScope()
            var syncNowPermLaunchMs by remember { mutableStateOf(0L) }

            fun runSyncNow() {
                calScope.launch {
                    val outcome = calRepo.syncNow(forceFull = true)
                    when (outcome) {
                        is app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome.Success -> {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(
                                    R.string.settings_calendar_sync_toast_ok,
                                    outcome.collectionsCount,
                                    outcome.totalEvents,
                                ),
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                        is app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome.PermissionMissing -> {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.settings_calendar_permission_missing),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                            app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager.openAppPermissionSettings(context)
                        }
                        is app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome.AuthError -> {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.settings_calendar_sync_toast_fail, outcome.message),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                        is app.acloudroid.qwq.feature.calendar.data.CalendarSyncOutcome.Error -> {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.settings_calendar_sync_toast_fail, outcome.message),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }

            val syncNowPermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                val allGranted = grants.isNotEmpty() && grants.values.all { it }
                if (allGranted) {
                    calRepo.refreshAccountStatusFromSystem()
                    runSyncNow()
                } else {
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.settings_calendar_permission_missing),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    if (System.currentTimeMillis() - syncNowPermLaunchMs < 400L) {
                        app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager.openAppPermissionSettings(context)
                    }
                }
            }

            val subtitleText = when {
                !calEnabled -> stringResource(R.string.settings_item_calendar_sync_now_disabled)
                calState.isSyncing -> stringResource(R.string.settings_item_calendar_sync_now_syncing)
                !calState.lastError.isNullOrBlank() -> calState.lastError!!
                calState.lastSyncTimeMs > 0L -> {
                    val timeFmt = android.text.format.DateFormat.format("MM-dd HH:mm", calState.lastSyncTimeMs).toString()
                    stringResource(
                        R.string.settings_item_calendar_sync_now_summary,
                        calState.syncedCalendarsCount,
                        calState.syncedEventsCount,
                        timeFmt,
                    )
                }
                else -> stringResource(R.string.settings_item_calendar_sync_now_never)
            }

            ActionRow(
                title = stringResource(R.string.settings_item_calendar_sync_now),
                subtitle = subtitleText,
                enabled = calEnabled && !calState.isSyncing,
                showArrow = false,
                onClick = {
                    if (!app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager.hasCalendarPermissions(context)) {
                        syncNowPermLaunchMs = System.currentTimeMillis()
                        syncNowPermLauncher.launch(
                            arrayOf(
                                android.Manifest.permission.READ_CALENDAR,
                                android.Manifest.permission.WRITE_CALENDAR,
                            )
                        )
                    } else {
                        runSyncNow()
                    }
                }
            )
        }

        SettingsItem.CALENDAR_SYNC_RANGE -> {
            val pastMonths by settings.calendarSyncPastMonths.collectAsStateWithLifecycle()
            val futureMonths by settings.calendarSyncFutureMonths.collectAsStateWithLifecycle()
            val currentPair = pastMonths to futureMonths
            val options = listOf(
                (6 to 12) to stringResource(R.string.settings_calendar_range_6m_1y),
                (12 to 24) to stringResource(R.string.settings_calendar_range_1y_2y),
                (36 to 60) to stringResource(R.string.settings_calendar_range_3y_5y),
                (60 to 60) to stringResource(R.string.settings_calendar_range_5y_5y),
            )
            val currentLabel = options.firstOrNull { it.first == currentPair }?.second
                ?: stringResource(R.string.settings_calendar_range_1y_2y)
            DropdownRow(
                title = stringResource(R.string.settings_item_calendar_sync_range),
                subtitle = stringResource(R.string.settings_item_calendar_sync_range_desc),
                current = currentLabel,
                options = options,
                selectedValue = currentPair,
                onSelect = { (p, f) ->
                    settings.setCalendarSyncRangeMonths(p, f)
                }
            )
        }

        SettingsItem.CALENDAR_SYNC_INTERVAL -> {
            val keepAlive by settings.keepBackgroundAlive.collectAsStateWithLifecycle()
            val syncInterval by settings.calendarSyncIntervalMinutes.collectAsStateWithLifecycle()
            val options = buildList {
                add(0L to stringResource(R.string.enum_freq_off))
                if (keepAlive) {
                    add(5L to stringResource(R.string.settings_reminders_sync_5m))
                }
                add(15L to stringResource(R.string.settings_backup_interval_15m))
                add(30L to stringResource(R.string.settings_backup_interval_30m))
                add(60L to stringResource(R.string.settings_backup_interval_1h))
                add(120L to stringResource(R.string.settings_reminders_sync_2h))
                add(360L to stringResource(R.string.settings_reminders_sync_6h))
            }
            val currentLabel = options.firstOrNull { it.first == syncInterval }?.second
                ?: if (syncInterval <= 0L) stringResource(R.string.enum_freq_off)
                else stringResource(R.string.settings_backup_interval_custom_val, syncInterval)
            DropdownRow(
                title = stringResource(R.string.settings_item_calendar_sync_interval),
                subtitle = if (keepAlive) {
                    stringResource(R.string.settings_item_calendar_sync_interval_desc_keepalive)
                } else {
                    stringResource(R.string.settings_item_calendar_sync_interval_desc_wm)
                },
                current = currentLabel,
                options = options,
                selectedValue = syncInterval,
                onSelect = { minutes ->
                    settings.setCalendarSyncIntervalMinutes(minutes)
                    app.acloudroid.qwq.feature.calendar.work.CalendarSyncScheduler.apply(context, settings)
                }
            )
        }

        SettingsItem.CONTACTS_SYNC_ENABLED -> {
            val contactsEnabled by settings.contactsSyncEnabled.collectAsStateWithLifecycle()
            val contactsRepo = (context.applicationContext as IClouDroidApp).container.contactsSyncRepository
            val contactsState by contactsRepo.uiState.collectAsStateWithLifecycle()
            val contactsScope = rememberCoroutineScope()
            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            var enablePermLaunchMs by remember { mutableStateOf(0L) }

            fun showContactsOutcomeToast(outcome: app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome) {
                when (outcome) {
                    is app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome.Success -> {
                        android.widget.Toast.makeText(
                            context,
                            context.getString(
                                R.string.settings_contacts_sync_toast_ok,
                                outcome.contactsCount,
                                outcome.groupsCount,
                            ),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                    is app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome.AuthExpired -> {
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.settings_contacts_sync_toast_fail, outcome.message),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                    is app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome.NetworkError -> {
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.settings_contacts_sync_toast_fail, outcome.message),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                    else -> Unit
                }
            }

            val permLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                val allGranted = grants.isNotEmpty() && grants.values.all { it }
                if (allGranted) {
                    contactsScope.launch {
                        showContactsOutcomeToast(contactsRepo.setEnabled(true))
                    }
                } else {
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.settings_contacts_permission_missing),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    if (System.currentTimeMillis() - enablePermLaunchMs < 400L) {
                        app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager.openAppPermissionSettings(context)
                    }
                }
            }

            androidx.compose.runtime.LaunchedEffect(contactsEnabled) {
                contactsRepo.refreshAccountStatusFromSystem()
            }
            androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        contactsRepo.refreshAccountStatusFromSystem()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }

            val demoBlocked = (context.applicationContext as? IClouDroidApp)?.container?.sessionManager?.isDemoMode == true
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_contacts_sync_enabled),
                summary = when {
                    demoBlocked -> stringResource(R.string.demo_feature_requires_login)
                    contactsEnabled -> {
                        val acctLabel = contactsState.accountName.ifBlank { "iCloud" }
                        stringResource(R.string.settings_item_contacts_sync_enabled_desc_on, acctLabel)
                    }
                    else -> stringResource(R.string.settings_item_contacts_sync_enabled_desc_off)
                },
                checked = if (demoBlocked) false else contactsEnabled,
                onCheckedChange = { wantEnable ->
                    if (demoBlocked) {
                        android.widget.Toast.makeText(context, context.getString(R.string.demo_feature_requires_login), android.widget.Toast.LENGTH_SHORT).show()
                        return@AppSwitchPreference
                    }
                    if (!wantEnable) {
                        contactsScope.launch { contactsRepo.setEnabled(false) }
                    } else if (!app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager.hasContactsPermissions(context)) {
                        enablePermLaunchMs = System.currentTimeMillis()
                        permLauncher.launch(
                            arrayOf(
                                android.Manifest.permission.READ_CONTACTS,
                                android.Manifest.permission.WRITE_CONTACTS,
                            )
                        )
                    } else {
                        contactsScope.launch {
                            showContactsOutcomeToast(contactsRepo.setEnabled(true))
                        }
                    }
                }
            )
        }

        SettingsItem.CONTACTS_SYNC_NOW -> {
            val contactsEnabled by settings.contactsSyncEnabled.collectAsStateWithLifecycle()
            val contactsRepo = (context.applicationContext as IClouDroidApp).container.contactsSyncRepository
            val contactsState by contactsRepo.uiState.collectAsStateWithLifecycle()
            val contactsScope = rememberCoroutineScope()
            var syncNowPermLaunchMs by remember { mutableStateOf(0L) }

            fun runSyncNow() {
                contactsScope.launch {
                    val outcome = contactsRepo.syncNow(forceFull = true)
                    when (outcome) {
                        is app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome.Success -> {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(
                                    R.string.settings_contacts_sync_toast_ok,
                                    outcome.contactsCount,
                                    outcome.groupsCount,
                                ),
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                        is app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome.PermissionMissing -> {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.settings_contacts_permission_missing),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                            app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager.openAppPermissionSettings(context)
                        }
                        is app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome.AuthExpired -> {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.settings_contacts_sync_toast_fail, outcome.message),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                        is app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome.NetworkError -> {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.settings_contacts_sync_toast_fail, outcome.message),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                        is app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome.Disabled -> Unit
                    }
                }
            }

            val syncNowPermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                val allGranted = grants.isNotEmpty() && grants.values.all { it }
                if (allGranted) {
                    contactsRepo.refreshAccountStatusFromSystem()
                    runSyncNow()
                } else {
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.settings_contacts_permission_missing),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    if (System.currentTimeMillis() - syncNowPermLaunchMs < 400L) {
                        app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager.openAppPermissionSettings(context)
                    }
                }
            }

            val subtitleText = when {
                !contactsEnabled -> stringResource(R.string.settings_item_contacts_sync_now_disabled)
                contactsState.isSyncing -> stringResource(R.string.settings_item_contacts_sync_now_syncing)
                !contactsState.lastError.isNullOrBlank() -> contactsState.lastError!!
                contactsState.lastSyncTimeMs > 0L -> {
                    val timeFmt = android.text.format.DateFormat.format("MM-dd HH:mm", contactsState.lastSyncTimeMs).toString()
                    stringResource(
                        R.string.settings_item_contacts_sync_now_summary,
                        contactsState.syncedContactsCount,
                        contactsState.syncedGroupsCount,
                        timeFmt,
                    )
                }
                else -> stringResource(R.string.settings_item_contacts_sync_now_never)
            }

            ActionRow(
                title = stringResource(R.string.settings_item_contacts_sync_now),
                subtitle = subtitleText,
                enabled = contactsEnabled && !contactsState.isSyncing,
                showArrow = false,
                onClick = {
                    if (!app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager.hasContactsPermissions(context)) {
                        syncNowPermLaunchMs = System.currentTimeMillis()
                        syncNowPermLauncher.launch(
                            arrayOf(
                                android.Manifest.permission.READ_CONTACTS,
                                android.Manifest.permission.WRITE_CONTACTS,
                            )
                        )
                    } else {
                        runSyncNow()
                    }
                }
            )
        }

        SettingsItem.CONTACTS_SYNC_PHOTOS -> {
            val syncPhotos by settings.contactsSyncPhotos.collectAsStateWithLifecycle()
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_contacts_sync_photos),
                summary = stringResource(R.string.settings_item_contacts_sync_photos_desc),
                checked = syncPhotos,
                onCheckedChange = { settings.setContactsSyncPhotos(it) }
            )
        }

        SettingsItem.CONTACTS_SYNC_INTERVAL -> {
            val keepAlive by settings.keepBackgroundAlive.collectAsStateWithLifecycle()
            val syncInterval by settings.contactsSyncIntervalMinutes.collectAsStateWithLifecycle()
            val options = buildList {
                add(0L to stringResource(R.string.enum_freq_off))
                if (keepAlive) {
                    add(5L to stringResource(R.string.settings_reminders_sync_5m))
                }
                add(15L to stringResource(R.string.settings_backup_interval_15m))
                add(30L to stringResource(R.string.settings_backup_interval_30m))
                add(60L to stringResource(R.string.settings_backup_interval_1h))
                add(120L to stringResource(R.string.settings_reminders_sync_2h))
                add(360L to stringResource(R.string.settings_reminders_sync_6h))
            }
            val currentLabel = options.firstOrNull { it.first == syncInterval }?.second
                ?: if (syncInterval <= 0L) stringResource(R.string.enum_freq_off)
                else stringResource(R.string.settings_backup_interval_custom_val, syncInterval)
            DropdownRow(
                title = stringResource(R.string.settings_item_contacts_sync_interval),
                subtitle = if (keepAlive) {
                    stringResource(R.string.settings_item_contacts_sync_interval_desc_keepalive)
                } else {
                    stringResource(R.string.settings_item_contacts_sync_interval_desc_wm)
                },
                current = currentLabel,
                options = options,
                selectedValue = syncInterval,
                onSelect = { minutes ->
                    settings.setContactsSyncIntervalMinutes(minutes)
                    app.acloudroid.qwq.feature.contacts.work.ContactsSyncScheduler.apply(context, settings)
                }
            )
        }

        SettingsItem.AUTO_CHECK_UPDATE -> {
            val autoCheck by settings.autoCheckUpdate.collectAsStateWithLifecycle()
            AppSwitchPreference(
                title = stringResource(R.string.settings_item_auto_update_title),
                summary = stringResource(R.string.settings_item_auto_update_desc),
                checked = autoCheck,
                onCheckedChange = { settings.setAutoCheckUpdate(it) }
            )
        }

        SettingsItem.REPLAY_OOBE -> ActionRow(
            title = stringResource(R.string.settings_item_replay_oobe),
            subtitle = stringResource(R.string.settings_item_replay_oobe_desc),
            showArrow = true,
            onClick = onOpenOobe
        )

        SettingsItem.ABOUT -> ActionRow(
            title = stringResource(R.string.settings_item_about_title),
            subtitle = stringResource(R.string.settings_item_about_desc),
            showArrow = true,
            onClick = onOpenAbout
        )
    }
}

/** Offered intervals. Free-form entry adds a text field for two days a year of use cases. */
private val CUSTOM_DAY_OPTIONS = listOf(1, 2, 3, 7, 14, 30, 60, 90, 180)

@Composable
private fun ActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    showArrow: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    AppActionPreference(
        title = title,
        summary = subtitle,
        onClick = onClick,
        enabled = enabled,
        showArrow = showArrow,
        trailing = trailing?.let { t -> { t() } }
    )
}

@Composable
internal fun <T> DropdownRow(
    title: String,
    subtitle: String = "",
    current: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    enabled: Boolean = true,
    selectedValue: T? = null
) {
    AppDropdownPreference(
        title = title,
        summary = subtitle,
        currentLabel = current,
        options = options,
        onSelect = onSelect,
        enabled = enabled,
        selectedValue = selectedValue
    )
}

private fun isXiaomiDevice(): Boolean {
    val manufacturer = Build.MANUFACTURER.lowercase()
    val brand = Build.BRAND.lowercase()
    return manufacturer.contains("xiaomi") || brand.contains("xiaomi") ||
           brand.contains("redmi") || brand.contains("poco")
}

@Composable
private fun XiaomiPhotoPickerNoticeDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val rootCommand = stringResource(R.string.xiaomi_privacy_root_cmd)

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.xiaomi_privacy_dialog_title),
        confirmText = stringResource(R.string.xiaomi_privacy_btn_confirm),
        onConfirm = onDismiss,
        useFilledConfirmInMaterial = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            app.acloudroid.qwq.ui.component.MarkdownText(
                markdown = stringResource(R.string.xiaomi_privacy_dialog_desc)
            )

            Spacer(Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.xiaomi_privacy_step1_desc),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Image(
                painter = painterResource(R.drawable.xiaomi_privacy_step1),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = androidx.compose.ui.layout.ContentScale.FillWidth
            )

            Spacer(Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.xiaomi_privacy_step2_desc),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Image(
                painter = painterResource(R.drawable.xiaomi_privacy_step2),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = androidx.compose.ui.layout.ContentScale.FillWidth
            )

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            app.acloudroid.qwq.ui.component.MarkdownText(
                markdown = stringResource(R.string.xiaomi_privacy_root_notice_desc)
            )

            Spacer(Modifier.height(6.dp))

            app.acloudroid.qwq.ui.component.MarkdownText(
                markdown = "```bash\n$rootCommand\n```"
            )

            Spacer(Modifier.height(6.dp))

            TextButton(
                onClick = {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("Root Command", rootCommand)
                    clipboard.setPrimaryClip(clip)
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.xiaomi_privacy_cmd_copied),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.xiaomi_privacy_btn_copy_cmd))
            }
        }
    }
}

@Composable
private fun CloudMediaActivationDialog(
    onDismiss: () -> Unit,
    onOpenSystemSettings: () -> Unit
) {
    if (!app.acloudroid.qwq.BuildConfig.ENABLE_SHIZUKU) {
        AppAlertDialog(
            onDismissRequest = onDismiss,
            title = stringResource(R.string.settings_cloud_media_dialog_title),
            confirmText = stringResource(R.string.settings_cloud_media_go_settings_btn),
            useFilledConfirmInMaterial = true,
            onConfirm = onOpenSystemSettings,
            dismissText = stringResource(R.string.action_close)
        ) {
            Text(
                text = stringResource(R.string.settings_cloud_media_dialog_desc_play),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        return
    }

    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    var isActivating by remember { mutableStateOf(false) }
    var activationStatus by remember { mutableStateOf<String?>(null) }
    var isShizukuRunning by remember { mutableStateOf(app.acloudroid.qwq.provider.ShizukuMediaHelper.isShizukuAvailable()) }
    var hasPermission by remember { mutableStateOf(app.acloudroid.qwq.provider.ShizukuMediaHelper.hasShizukuPermission()) }
    var showXiaomiNoticeDialog by remember { mutableStateOf(false) }

    if (showXiaomiNoticeDialog) {
        XiaomiPhotoPickerNoticeDialog(
            onDismiss = {
                showXiaomiNoticeDialog = false
                onDismiss()
            }
        )
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        val dispose = app.acloudroid.qwq.provider.ShizukuMediaHelper.observeState(
            permissionRequestCode = 1001
        ) { running, granted ->
            isShizukuRunning = running
            hasPermission = granted
        }
        onDispose { dispose() }
    }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_cloud_media_dialog_title),
        confirmText = if (isShizukuRunning) {
            if (!hasPermission) stringResource(R.string.settings_cloud_media_req_btn) else stringResource(R.string.settings_cloud_media_activate_btn)
        } else {
            stringResource(R.string.settings_cloud_media_go_settings_btn)
        },
        confirmEnabled = !isActivating,
        useFilledConfirmInMaterial = true,
        onConfirm = {
            if (isShizukuRunning) {
                if (!hasPermission) {
                    app.acloudroid.qwq.provider.ShizukuMediaHelper.requestShizukuPermission()
                } else {
                    isActivating = true
                    activationStatus = context.getString(R.string.settings_cloud_media_writing)
                    scope.launch {
                        val result = app.acloudroid.qwq.provider.ShizukuMediaHelper.executeActivation()
                        isActivating = false
                        result.fold(
                            onSuccess = { msg ->
                                activationStatus = msg
                                if (isXiaomiDevice()) {
                                    showXiaomiNoticeDialog = true
                                }
                            },
                            onFailure = { err ->
                                activationStatus = context.getString(R.string.settings_cloud_media_failed, err.message)
                            }
                        )
                    }
                }
            } else {
                onOpenSystemSettings()
            }
        },
        dismissText = stringResource(R.string.action_close)
    ) {
        Text(
            text = stringResource(R.string.settings_cloud_media_dialog_desc),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(12.dp))

        if (isShizukuRunning) {
            Text(
                text = if (hasPermission) stringResource(R.string.settings_cloud_media_shizuku_auth) else stringResource(R.string.settings_cloud_media_shizuku_req),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        } else {
            Text(
                text = stringResource(R.string.settings_cloud_media_shizuku_missing),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (isActivating) {
            Spacer(Modifier.height(8.dp))
            AppCircularProgressIndicator(size = 18.dp)
        }

        if (activationStatus != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = activationStatus ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        Spacer(Modifier.height(12.dp))

        // Copy ADB command
        TextButton(
            onClick = {
                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val clip = android.content.ClipData.newPlainText("ADB Command", app.acloudroid.qwq.provider.ShizukuMediaHelper.adbCommand)
                clipboard.setPrimaryClip(clip)
                android.widget.Toast.makeText(context, context.getString(R.string.settings_cloud_media_adb_copied), android.widget.Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.settings_cloud_media_adb_copy_btn))
        }

        if (isShizukuRunning) {
            TextButton(
                onClick = onOpenSystemSettings,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.settings_cloud_media_go_settings_btn))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ICloudWebDialog(
    url: String,
    onDismiss: () -> Unit
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false
        )
    ) {
        AppScaffold(
            topBar = {
                AppSmallTopBar(
                    title = stringResource(R.string.settings_icloud_web_title),
                    subtitle = url,
                    centerTitle = true,
                    navigationIcon = {
                        AppIconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = AppIcons.close(),
                                contentDescription = stringResource(R.string.action_close)
                            )
                        }
                    }
                )
            },
            modifier = Modifier.fillMaxSize()
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                app.acloudroid.qwq.ui.FeatureWebViewScreen(url = url)
            }
        }
    }
}

private const val REPOSITORY_URL = "https://github.com/CuteCatGYH/AClouDroid"
private const val PRIVACY_POLICY_URL = "https://app.baka.ltd/privacy-policy"

private fun getAppIconBitmap(context: android.content.Context): androidx.compose.ui.graphics.ImageBitmap? {
    return try {
        val drawable = context.packageManager.getApplicationIcon(context.packageName)
        val bitmap = if (drawable is android.graphics.drawable.BitmapDrawable && drawable.bitmap != null) {
            drawable.bitmap
        } else {
            val width = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 192
            val height = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 192
            val bmp = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp
        }
        bitmap.asImageBitmap()
    } catch (e: Exception) {
        null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AboutDetailContent(
    settings: AppSettings,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val container = remember(context) { (context.applicationContext as IClouDroidApp).container }
    val updateRepository = container.updateRepository
    val autoCheckUpdate by settings.autoCheckUpdate.collectAsStateWithLifecycle()

    var isCheckingUpdate by remember { androidx.compose.runtime.mutableStateOf(false) }
    var updateDialogReleaseInfo by remember { androidx.compose.runtime.mutableStateOf<app.acloudroid.qwq.feature.update.data.ReleaseInfo?>(null) }

    val versionName = remember(context) {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.versionName ?: "1.0"
        } catch (e: Exception) {
            "1.0"
        }
    }

    val versionCode = remember(context) {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
        } catch (e: Exception) {
            1L
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))

        val useDynamicIconBg by settings.dynamicIconBackground.collectAsStateWithLifecycle()
        app.acloudroid.qwq.ui.easteregg.AboutIconEasterEggHost(
            useDynamicIconBg = useDynamicIconBg && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        )

        Spacer(Modifier.height(14.dp))

        Text(
            text = stringResource(id = app.acloudroid.qwq.R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(4.dp))

        Text(
            text = stringResource(R.string.settings_about_slogan),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(24.dp))

        AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                val selfUpdateEnabled = app.acloudroid.qwq.BuildConfig.ENABLE_SELF_UPDATE
                val channelBadge = when (app.acloudroid.qwq.BuildConfig.DISTRIBUTION_CHANNEL) {
                    "fdroid" -> "F-Droid"
                    "play" -> "Google Play"
                    else -> null
                }
                val versionSummary = when {
                    isCheckingUpdate -> stringResource(R.string.settings_about_check_update)
                    channelBadge != null -> "v$versionName (Build $versionCode) · $channelBadge"
                    else -> "v$versionName (Build $versionCode)"
                }
                AppActionPreference(
                    title = stringResource(R.string.settings_about_version),
                    summary = versionSummary,
                    enabled = selfUpdateEnabled && !isCheckingUpdate,
                    onClick = {
                        if (!selfUpdateEnabled) return@AppActionPreference
                        scope.launch {
                            isCheckingUpdate = true
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.settings_about_check_update),
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                            val result = updateRepository.checkLatestReleaseIfDue(
                                currentVersion = versionName,
                                force = true
                            )
                            isCheckingUpdate = false
                            result.fold(
                                onSuccess = { releaseInfo ->
                                    if (releaseInfo != null) {
                                        updateDialogReleaseInfo = releaseInfo
                                    } else {
                                        android.widget.Toast.makeText(
                                            context,
                                            context.getString(R.string.settings_about_up_to_date, versionName),
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onFailure = { error ->
                                    android.widget.Toast.makeText(
                                        context,
                                        error.localizedMessage ?: context.getString(R.string.settings_about_update_failed),
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            )
                        }
                    },
                    trailing = if (selfUpdateEnabled) {
                        {
                            if (isCheckingUpdate) {
                                AppCircularProgressIndicator(size = 20.dp)
                            } else {
                                Text(
                                    text = stringResource(R.string.settings_about_check_btn),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    } else {
                        null
                    }
                )

                if (selfUpdateEnabled) {
                    AppGroupDivider()

                    AppSwitchPreference(
                        title = stringResource(R.string.settings_item_auto_update_title),
                        summary = stringResource(R.string.settings_item_auto_update_desc),
                        checked = autoCheckUpdate,
                        onCheckedChange = { settings.setAutoCheckUpdate(it) }
                    )
                }

                AppGroupDivider()

                AppActionPreference(
                    title = stringResource(R.string.settings_about_repo_btn),
                    summary = REPOSITORY_URL,
                    onClick = {
                        try {
                            uriHandler.openUri(REPOSITORY_URL)
                        } catch (e: Exception) {
                            try {
                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("Repository URL", REPOSITORY_URL)
                                clipboard.setPrimaryClip(clip)
                                android.widget.Toast.makeText(context, context.getString(R.string.settings_about_repo_copied), android.widget.Toast.LENGTH_SHORT).show()
                            } catch (ex: Exception) {
                                android.widget.Toast.makeText(context, context.getString(R.string.settings_about_repo_failed, REPOSITORY_URL), android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    trailing = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.settings_about_repo_icon),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                )

                AppGroupDivider()

                AppActionPreference(
                    title = stringResource(R.string.settings_about_privacy_btn),
                    summary = PRIVACY_POLICY_URL,
                    onClick = {
                        try {
                            uriHandler.openUri(PRIVACY_POLICY_URL)
                        } catch (e: Exception) {
                            try {
                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("Privacy Policy URL", PRIVACY_POLICY_URL)
                                clipboard.setPrimaryClip(clip)
                                android.widget.Toast.makeText(context, context.getString(R.string.settings_about_privacy_copied), android.widget.Toast.LENGTH_SHORT).show()
                            } catch (ex: Exception) {
                                android.widget.Toast.makeText(context, context.getString(R.string.settings_about_repo_failed, PRIVACY_POLICY_URL), android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    trailing = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.settings_about_privacy_btn),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        AppSectionHeader(
            title = stringResource(R.string.settings_diag_title),
            modifier = Modifier.fillMaxWidth()
        )

        val diagScope = rememberCoroutineScope()
        var isExportingLog by remember { mutableStateOf(false) }

        AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                AppActionPreference(
                    title = stringResource(R.string.settings_diag_export_btn),
                    summary = stringResource(R.string.settings_diag_export_desc),
                    enabled = !isExportingLog,
                    onClick = {
                        isExportingLog = true
                        diagScope.launch {
                            try {
                                app.acloudroid.qwq.util.DiagnosticLogExporter.exportAndShareDiagnosticZip(context)
                            } catch (e: Exception) {
                                android.widget.Toast.makeText(
                                    context,
                                    context.getString(R.string.settings_diag_export_failed, e.message),
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            } finally {
                                isExportingLog = false
                            }
                        }
                    },
                    trailing = {
                        if (isExportingLog) {
                            AppCircularProgressIndicator(size = 20.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = stringResource(R.string.settings_diag_export_icon),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                )

                AppGroupDivider()

                AppActionPreference(
                    title = stringResource(R.string.settings_diag_clear_btn),
                    summary = stringResource(R.string.settings_diag_clear_desc),
                    onClick = {
                        app.acloudroid.qwq.util.DiagnosticLogExporter.clearAllLogs(context)
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.settings_diag_clear_toast),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    },
                    trailing = {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = stringResource(R.string.settings_diag_clear_icon),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        app.acloudroid.qwq.ui.easteregg.AboutFooterEasterEgg(
            text = "AClouDroid • CuteCatGYH"
        )
    }

    updateDialogReleaseInfo?.let { releaseInfo ->
        app.acloudroid.qwq.feature.update.ui.UpdateDialog(
            releaseInfo = releaseInfo,
            onDismiss = { updateDialogReleaseInfo = null },
            onConfirmUpdate = {
                updateRepository.openReleasePage(context, releaseInfo.releaseUrl)
            }
        )
    }
}

@Composable
private fun BatchDownloadProgressCard(
    task: BatchDownloadTaskEntity,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit
) {
    val isPaused = task.status == BatchDownloadStatus.PAUSED
    val isPreparing = task.status == BatchDownloadStatus.PREPARING
    val progress = if (task.totalCount > 0) {
        task.successCount.toFloat() / task.totalCount.toFloat()
    } else {
        0f
    }
    val percent = (progress * 100).toInt().coerceIn(0, 100)

    AppGroupedCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.FileDownload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isPreparing) stringResource(R.string.settings_dl_progress_prep) else if (isPaused) stringResource(R.string.settings_dl_progress_pause) else stringResource(R.string.settings_dl_progress_active, percent),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.settings_dl_progress_loc, task.targetRelativePath, task.successCount, task.totalCount) +
                    (if (task.failedCount > 0) stringResource(R.string.settings_dl_progress_loc_failed, task.failedCount) else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
            )

            Spacer(Modifier.height(8.dp))

            AppLinearProgressIndicator(
                progress = if (isPreparing) null else progress,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isPreparing) {
                    if (isPaused) {
                        TextButton(onClick = onResume) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.settings_dl_resume))
                        }
                    } else {
                        TextButton(onClick = onPause) {
                            Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.settings_dl_pause))
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                }

                TextButton(
                    onClick = onCancel,
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.settings_dl_stop))
                }
            }
        }
    }
}

@Composable
private fun BatchDownloadPrecheckDialog(
    estimate: LibraryEstimate?,
    onConfirm: (selectedPath: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedPathOption by remember { mutableStateOf("DCIM/Camera") }
    var customPickedPath by remember { mutableStateOf<String?>(null) }
    var isCustomSelected by remember { mutableStateOf(false) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val extractedPath = if (docId != null && docId.startsWith("primary:")) {
                docId.removePrefix("primary:")
            } else {
                treeUri.lastPathSegment?.substringAfterLast(":")
            }?.trim()?.trim('/')

            if (!extractedPath.isNullOrBlank()) {
                customPickedPath = extractedPath
                isCustomSelected = true
            }
        }
    }

    var countdownSeconds by remember { mutableStateOf(5) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (countdownSeconds > 0) {
            delay(1000L)
            countdownSeconds -= 1
        }
    }

    val finalPath = if (isCustomSelected && !customPickedPath.isNullOrBlank()) {
        customPickedPath!!
    } else {
        selectedPathOption
    }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_dl_title),
        confirmText = if (countdownSeconds > 0) stringResource(R.string.settings_dl_start_countdown, countdownSeconds) else stringResource(R.string.settings_dl_start),
        confirmEnabled = countdownSeconds == 0 && (estimate == null || estimate.totalCount > 0) && (!isCustomSelected || !customPickedPath.isNullOrBlank()),
        useFilledConfirmInMaterial = true,
        onConfirm = { onConfirm(finalPath) },
        dismissText = stringResource(R.string.action_cancel)
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            if (estimate != null) {
                Text(
                    text = stringResource(R.string.settings_dl_est_count, estimate.totalCount, formatDownloadSize(estimate.totalBytes)),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.settings_dl_est_avail, formatDownloadSize(estimate.availableBytes)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (estimate.availableBytes < estimate.totalBytes) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                if (estimate.availableBytes < estimate.totalBytes) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.settings_dl_est_warn),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            } else {
                Text(stringResource(R.string.settings_dl_est_calc), style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.settings_dl_loc_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(Modifier.height(4.dp))

            // Option 1: DCIM/Camera (Default)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        isCustomSelected = false
                        selectedPathOption = "DCIM/Camera"
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = !isCustomSelected && selectedPathOption == "DCIM/Camera",
                    onClick = {
                        isCustomSelected = false
                        selectedPathOption = "DCIM/Camera"
                    }
                )
                Column(modifier = Modifier.padding(start = 8.dp)) {
                    Text(stringResource(R.string.settings_dl_loc_dcim_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.settings_dl_loc_dcim_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Option 2: DCIM/iCloud
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        isCustomSelected = false
                        selectedPathOption = "DCIM/iCloud"
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = !isCustomSelected && selectedPathOption == "DCIM/iCloud",
                    onClick = {
                        isCustomSelected = false
                        selectedPathOption = "DCIM/iCloud"
                    }
                )
                Column(modifier = Modifier.padding(start = 8.dp)) {
                    Text("DCIM/iCloud", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.settings_dl_loc_pic_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Option 3: Pictures/iCloud
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        isCustomSelected = false
                        selectedPathOption = "Pictures/iCloud"
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = !isCustomSelected && selectedPathOption == "Pictures/iCloud",
                    onClick = {
                        isCustomSelected = false
                        selectedPathOption = "Pictures/iCloud"
                    }
                )
                Column(modifier = Modifier.padding(start = 8.dp)) {
                    Text("Pictures/iCloud", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.settings_dl_loc_pic_desc_2), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Option 4: Pick via system file picker
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (customPickedPath.isNullOrBlank()) {
                            folderPickerLauncher.launch(null)
                        } else {
                            isCustomSelected = true
                        }
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = isCustomSelected && !customPickedPath.isNullOrBlank(),
                    onClick = {
                        if (customPickedPath.isNullOrBlank()) {
                            folderPickerLauncher.launch(null)
                        } else {
                            isCustomSelected = true
                        }
                    }
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                ) {
                    val pathStr = customPickedPath.orEmpty()
                    Text(
                        text = if (customPickedPath.isNullOrBlank()) stringResource(R.string.settings_dl_loc_custom_title_empty) else stringResource(R.string.settings_dl_loc_custom_title_picked, pathStr),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isCustomSelected && !customPickedPath.isNullOrBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (customPickedPath.isNullOrBlank()) stringResource(R.string.settings_dl_loc_custom_desc_empty) else stringResource(R.string.settings_dl_loc_custom_desc_picked),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!customPickedPath.isNullOrBlank()) {
                    TextButton(onClick = { folderPickerLauncher.launch(null) }) {
                        Text(stringResource(R.string.settings_dl_loc_custom_change))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.settings_dl_meta_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.settings_dl_wifi_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun BatchDownloadCancelDialog(
    completedCount: Int,
    targetPath: String,
    onKeepAndCancel: () -> Unit,
    onDeleteAndCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_dl_stop_title),
        confirmText = stringResource(R.string.settings_dl_stop_back),
        onConfirm = onDismiss
    ) {
        Text(
            text = stringResource(R.string.settings_dl_stop_desc, completedCount, targetPath),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))

        AppGroupedCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            onClick = onKeepAndCancel
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(stringResource(R.string.settings_dl_stop_keep_title), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.settings_dl_stop_keep_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(Modifier.height(8.dp))

        AppGroupedCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
            onClick = onDeleteAndCancel
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(stringResource(R.string.settings_dl_stop_delete_title), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.settings_dl_stop_delete_desc, completedCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

private fun formatDownloadSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(java.util.Locale.getDefault(), "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(java.util.Locale.getDefault(), "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(java.util.Locale.getDefault(), "%.2f GB", gb)
}

