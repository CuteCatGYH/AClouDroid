package app.acloudroid.qwq.feature.local.ui

import app.acloudroid.qwq.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import app.acloudroid.qwq.feature.local.data.LocalAlbum
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppLargeTopBar
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppPullToRefreshBox
import app.acloudroid.qwq.ui.design.AppScaffold
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppSegmentedTabs
import app.acloudroid.qwq.ui.design.AppSwitch
import app.acloudroid.qwq.ui.design.AppTextField
import app.acloudroid.qwq.ui.design.LocalPageBackdrop
import app.acloudroid.qwq.ui.design.appBackdropSource
import app.acloudroid.qwq.ui.design.rememberAppBackdrop
import app.acloudroid.qwq.ui.design.rememberAppTopBarScrollBehavior
import androidx.compose.foundation.lazy.grid.GridItemSpan

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalAlbumsScreen(
    viewModel: LocalAlbumsViewModel,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues()
) {
    val context = LocalContext.current
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val filteredAlbums by viewModel.filteredAlbums.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val onlyEnabledFilter by viewModel.onlyEnabledFilter.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val queueTasks by viewModel.queueTasks.collectAsStateWithLifecycle()
    val uploadProgress by viewModel.uploadProgress.collectAsStateWithLifecycle()
    val forceUploadUntil by viewModel.forceUploadUntilTimestamp.collectAsStateWithLifecycle()
    var isSearchActive by remember { mutableStateOf(false) }

    PredictiveBackHandler(enabled = isSearchActive) { flow ->
        try {
            flow.collect { }
            isSearchActive = false
            viewModel.setSearchQuery("")
        } catch (_: kotlin.coroutines.cancellation.CancellationException) {
            // Cancelled back gesture
        }
    }

    val isDemoMode = viewModel.isDemoMode
    var hasMediaPermission by remember(isDemoMode) {
        mutableStateOf(isDemoMode || checkMediaPermissions(context))
    }
    // Tracked separately from [hasMediaPermission]: losing this one must not block the album
    // list, it only means location is redacted from the files we read.
    var hasLocationPermission by remember {
        mutableStateOf(hasMediaLocationPermission(context))
    }
    var showQueueSheet by remember { mutableStateOf(false) }

    // Set when the user switches a folder on while location permission is missing. Holds the
    // bucketId so the decision can be applied once they answer.
    var pendingLocationBucket by remember { mutableStateOf<String?>(null) }
    // Carried across the system dialog. Kept apart from [pendingLocationBucket] so our explanation
    // closes before the platform one opens, instead of stacking two dialogs.
    var awaitingLocationBucket by remember { mutableStateOf<String?>(null) }
    // Once a request has come back refused, the system will not show the dialog again.
    // `ACCESS_MEDIA_LOCATION` is tied to the "Photos and videos" permission in App Settings,
    // so guide the user to App Info -> Permissions -> Photos and videos instead of a dead prompt.
    var locationPermanentlyDenied by remember { mutableStateOf(false) }
    // Whether the "re-grant via App Settings" explanation dialog is on screen.
    var locationDeniedDialog by remember { mutableStateOf(false) }

    // Refresh media & location permissions whenever returning from System Settings so re-granting
    // "Photos and videos" immediately clears the missing-location banner.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    LaunchedEffect(lifecycleState, isDemoMode) {
        if (lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            val mediaGranted = isDemoMode || checkMediaPermissions(context)
            val locGranted = hasMediaLocationPermission(context)
            hasMediaPermission = mediaGranted
            hasLocationPermission = locGranted
            if (locGranted) {
                locationPermanentlyDenied = false
                locationDeniedDialog = false
            }
        }
    }

    // Battery optimization prompt state
    var showBatteryOptimizationPrompt by remember { mutableStateOf(false) }
    var pendingBatteryBucket by remember { mutableStateOf<String?>(null) }
    var hasPromptedBattery by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val granted = checkMediaPermissions(context)
        hasMediaPermission = granted
        hasLocationPermission = hasMediaLocationPermission(context)
        if (granted) {
            viewModel.loadAlbums()
        }
    }

    // Separate launcher: location is requested on its own so a refusal cannot be confused with a
    // media-read refusal, and so the dialog copy can explain just this one.
    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasLocationPermission = granted
        val bucket = awaitingLocationBucket
        awaitingLocationBucket = null
        if (!granted) {
            locationPermanentlyDenied = true
            // Say so immediately. On a second refusal the platform returns denied without
            // showing anything at all - no dialog, no error - so without this the user taps
            // 允许 and simply nothing happens.
            locationDeniedDialog = true
        }

        val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        if (!hasPromptedBattery && !powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
            pendingBatteryBucket = bucket
            showBatteryOptimizationPrompt = true
            hasPromptedBattery = true
        } else {
            bucket?.let { viewModel.toggleAlbumBackup(it, true) }
        }
    }

    LaunchedEffect(hasMediaPermission) {
        if (hasMediaPermission) {
            viewModel.loadAlbums()
        }
    }

    val uiStyle = app.acloudroid.qwq.ui.theme.LocalUiStyle.current
    val scrollBehavior = rememberAppTopBarScrollBehavior()
    val pageBackdrop = rememberAppBackdrop()
    val blurScrollUnder = pageBackdrop.isActive

    CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop) {
        AppScaffold(
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            topBar = {
                val backupSubtitle = if (hasMediaPermission) {
                    stringResource(R.string.backup_count_folder, albums.size)
                } else {
                    stringResource(R.string.backup_permission_waiting)
                }
                val searchToggleAction: @Composable () -> Unit = {
                    if (hasMediaPermission && albums.isNotEmpty()) {
                        AppIconButton(
                            onClick = {
                                if (isSearchActive) {
                                    isSearchActive = false
                                    viewModel.setSearchQuery("")
                                } else {
                                    isSearchActive = true
                                }
                            },
                            tooltip = stringResource(
                                if (isSearchActive) R.string.common_close else R.string.backup_search_cd
                            )
                        ) {
                            Icon(
                                imageVector = if (isSearchActive) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = stringResource(
                                    if (isSearchActive) R.string.common_close else R.string.backup_search_cd
                                )
                            )
                        }
                    }
                }
                if (uiStyle == app.acloudroid.qwq.ui.theme.UiStyle.ONE_UI) {
                    AppLargeTopBar(
                        title = stringResource(R.string.backup_title),
                        subtitle = backupSubtitle,
                        scrollBehavior = scrollBehavior,
                        actions = { searchToggleAction() }
                    )
                } else {
                    app.acloudroid.qwq.ui.design.AppSmallTopBar(
                        title = stringResource(R.string.backup_title),
                        subtitle = backupSubtitle,
                        actions = { searchToggleAction() }
                    )
                }
            },
            modifier = modifier.fillMaxSize()
        ) { innerPadding ->
            val topInset = innerPadding.calculateTopPadding()
            val bottomInset = contentPadding.calculateBottomPadding()
            // Asked at the moment backup is enabled rather than at app start: the reason is only
            // meaningful once the user is actually about to upload something.
            pendingLocationBucket?.let { bucket ->
                LocationPermissionDialog(
                    onAllow = {
                        // Close our explanation first, then let the platform dialog take the screen.
                        pendingLocationBucket = null
                        awaitingLocationBucket = bucket
                        locationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
                    },
                    onAllowWithout = {
                        pendingLocationBucket = null
                        val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                        if (!hasPromptedBattery && !powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
                            pendingBatteryBucket = bucket
                            showBatteryOptimizationPrompt = true
                            hasPromptedBattery = true
                        } else {
                            viewModel.toggleAlbumBackup(bucket, true)
                        }
                    },
                    onDismiss = { pendingLocationBucket = null }
                )
            }

            if (locationDeniedDialog) {
                LocationPermanentlyDeniedDialog(
                    onOpenSettings = {
                        locationDeniedDialog = false
                        runCatching {
                            val intent = android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.fromParts("package", context.packageName, null)
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        }
                    },
                    onDismiss = { locationDeniedDialog = false }
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .appBackdropSource(pageBackdrop)
                    .then(
                        if (blurScrollUnder) {
                            Modifier
                        } else {
                            Modifier.padding(top = topInset, bottom = bottomInset)
                        }
                    )
            ) {
            if (!hasMediaPermission) {
                PermissionRequestBanner(
                    onRequestPermission = {
                        // `ACCESS_MEDIA_LOCATION` is requested alongside the media reads.
                        //
                        // It is what makes `MediaStore.setRequireOriginal()` usable and what lets
                        // MediaProvider return the LATITUDE/LONGITUDE columns. Without it the
                        // platform hands back a redacted stream and blanks the location columns,
                        // so photos upload with no `{GPS}` and videos with no ISO-6709 - while
                        // everything else looks fine, which is why the loss went unnoticed.
                        //
                        // Declared in the manifest since the beginning but never *requested*:
                        // a runtime permission that is only declared is never granted.
                        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            arrayOf(
                                Manifest.permission.READ_MEDIA_IMAGES,
                                Manifest.permission.READ_MEDIA_VIDEO,
                                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                                Manifest.permission.ACCESS_MEDIA_LOCATION
                            )
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            arrayOf(
                                Manifest.permission.READ_MEDIA_IMAGES,
                                Manifest.permission.READ_MEDIA_VIDEO,
                                Manifest.permission.ACCESS_MEDIA_LOCATION
                            )
                        } else {
                            arrayOf(
                                Manifest.permission.READ_EXTERNAL_STORAGE,
                                Manifest.permission.ACCESS_MEDIA_LOCATION
                            )
                        }
                        permissionLauncher.launch(permissions)
                    },
                    onOpenSettings = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    }
                )
            } else if (isLoading && albums.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AppCircularProgressIndicator()
                }
            } else {
                val enabledCount = remember(albums) { albums.count { it.isBackupEnabled } }
                AppPullToRefreshBox(
                    isRefreshing = isLoading && albums.isNotEmpty(),
                    onRefresh = viewModel::loadAlbums,
                    indicatorTopOffset = if (blurScrollUnder) topInset else 0.dp,
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (albums.isEmpty()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(
                                    top = if (blurScrollUnder) topInset else 0.dp,
                                    bottom = if (blurScrollUnder) bottomInset else 0.dp
                                )
                        ) {
                            Icon(
                                Icons.Default.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(64.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.backup_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 140.dp),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = (if (blurScrollUnder) topInset else 0.dp) + 8.dp,
                                bottom = (if (blurScrollUnder) bottomInset else 0.dp) + 16.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = scrollBehavior.attachScrollModifier(Modifier.fillMaxSize())
                        ) {
                            if (isSearchActive) {
                                item(
                                    key = "backup_search_bar",
                                    span = { GridItemSpan(maxLineSpan) }
                                ) {
                                    AppTextField(
                                        value = searchQuery,
                                        onValueChange = viewModel::setSearchQuery,
                                        placeholder = stringResource(R.string.backup_search_placeholder),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            item(
                                key = "backup_filter_tabs",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                AppSegmentedTabs(
                                    tabs = listOf(
                                        stringResource(R.string.backup_filter_all, albums.size),
                                        stringResource(R.string.backup_filter_enabled, enabledCount)
                                    ),
                                    selectedIndex = if (onlyEnabledFilter) 1 else 0,
                                    onSelect = { idx -> viewModel.setOnlyEnabledFilter(idx == 1) },
                                    compact = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            if (!hasLocationPermission) {
                                item(
                                    key = "location_permission_hint",
                                    span = { GridItemSpan(maxLineSpan) }
                                ) {
                                    LocationPermissionHint(
                                        onRequest = {
                                            if (locationPermanentlyDenied) {
                                                // No system dialog and no Settings entry exist any more.
                                                locationDeniedDialog = true
                                            } else {
                                                locationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
                                            }
                                        }
                                    )
                                }
                            }

                            if (queueTasks.isNotEmpty() || albums.any { it.isBackupEnabled }) {
                                item(
                                    key = "backup_status_card",
                                    span = { GridItemSpan(maxLineSpan) }
                                ) {
                                    BackupStatusCard(
                                        tasks = queueTasks,
                                        forceUploadUntil = forceUploadUntil,
                                        onOpenQueue = { showQueueSheet = true }
                                    )
                                }
                            }

                            if (filteredAlbums.isEmpty()) {
                                item(
                                    key = "backup_filtered_empty",
                                    span = { GridItemSpan(maxLineSpan) }
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 48.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Folder,
                                            contentDescription = null,
                                            modifier = Modifier.size(48.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        Text(
                                            text = stringResource(R.string.backup_filter_empty),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.height(12.dp))
                                        AppSecondaryButton(
                                            onClick = {
                                                viewModel.setSearchQuery("")
                                                viewModel.setOnlyEnabledFilter(false)
                                                isSearchActive = false
                                            }
                                        ) {
                                            Text(stringResource(R.string.backup_filter_reset))
                                        }
                                    }
                                }
                            } else {
                                items(filteredAlbums, key = { it.bucketId }) { album ->
                                    AlbumCard(
                                        album = album,
                                        onToggleBackup = { enabled ->
                                            if (isDemoMode) {
                                                viewModel.toggleAlbumBackup(album.bucketId, enabled)
                                                return@AlbumCard
                                            }
                                            // First time an album is switched on, ask for location before
                                            // anything is queued. Asking here rather than at app start means
                                            // the user sees the reason at the moment it matters, and a
                                            // refusal costs nothing yet.
                                            if (enabled && !hasLocationPermission && !locationPermanentlyDenied) {
                                                pendingLocationBucket = album.bucketId
                                            } else {
                                                val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                                                if (enabled && !hasPromptedBattery && !powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
                                                    pendingBatteryBucket = album.bucketId
                                                    showBatteryOptimizationPrompt = true
                                                    hasPromptedBattery = true
                                                } else {
                                                    viewModel.toggleAlbumBackup(album.bucketId, enabled)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showQueueSheet) {
                BackupQueueSheet(
                    tasks = queueTasks,
                    progressByTaskId = uploadProgress,
                    onDismiss = { showQueueSheet = false },
                    onRetryFailed = { viewModel.retryFailedTasks() },
                    onClearCompleted = { viewModel.clearCompletedTasks() },
                    onRemoveTask = { id -> viewModel.removeTask(id) },
                    onClearAll = { viewModel.clearAllTasks() },
                    forceUploadUntil = forceUploadUntil,
                    onForceUpload = { viewModel.triggerForceUploadForOneHour() }
                )
            }

            if (showBatteryOptimizationPrompt) {
                val completeToggle = {
                    showBatteryOptimizationPrompt = false
                    pendingBatteryBucket?.let { viewModel.toggleAlbumBackup(it, true) }
                    pendingBatteryBucket = null
                }
                AppAlertDialog(
                    onDismissRequest = completeToggle,
                    title = stringResource(R.string.backup_perm_bg_title),
                    summary = stringResource(R.string.backup_perm_bg_desc),
                    confirmText = stringResource(R.string.backup_perm_bg_btn_enable),
                    onConfirm = {
                        try {
                            val intent = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = android.net.Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            android.util.Log.e("LocalAlbumsScreen", "Failed to launch battery optimization intent", e)
                            android.widget.Toast.makeText(context, context.getString(R.string.backup_perm_bg_toast_unsupported), android.widget.Toast.LENGTH_SHORT).show()
                        }
                        completeToggle()
                    },
                    dismissText = stringResource(R.string.backup_perm_bg_btn_skip),
                    onDismiss = completeToggle
                )
            }
        }
    }
    }
}

@Composable
private fun BackupStatusCard(
    tasks: List<app.acloudroid.qwq.feature.photos.data.db.UploadQueueEntity>,
    forceUploadUntil: Long,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pendingCount = tasks.count { it.status == "PENDING" }
    val uploadingCount = tasks.count { it.status == "UPLOADING" }
    val failedCount = tasks.count { it.status == "FAILED" }
    val hasQuotaPaused = tasks.any {
        it.status == "FAILED" &&
            app.acloudroid.qwq.util.UploadErrorFormatter.isQuotaExceeded(it.lastError)
    }
    val activeCount = pendingCount + uploadingCount
    val isForceActive = forceUploadUntil > System.currentTimeMillis()

    AppGroupedCard(
        containerColor = if (hasQuotaPaused) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
        },
        modifier = modifier.fillMaxWidth()
    ) {
        val statusContentColor = if (hasQuotaPaused) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                if (uploadingCount > 0) {
                    AppCircularProgressIndicator(size = 24.dp)
                } else {
                    Icon(
                        if (hasQuotaPaused) Icons.Default.Error else Icons.Default.Check,
                        contentDescription = null,
                        tint = statusContentColor,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column {
                    Text(
                        text = when {
                            hasQuotaPaused -> "相册备份已暂停（iCloud 空间已满）"
                            isForceActive -> stringResource(R.string.backup_status_active_force)
                            activeCount > 0 -> stringResource(R.string.backup_status_active)
                            else -> stringResource(R.string.backup_status_synced)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusContentColor
                    )
                    Text(
                        text = when {
                            hasQuotaPaused -> "清理或扩容 iCloud+ 后，点击管理队列重试"
                            activeCount > 0 -> stringResource(R.string.backup_status_desc_active, activeCount) +
                                if (failedCount > 0) stringResource(R.string.backup_status_desc_failed, failedCount) else ""
                            else -> stringResource(R.string.backup_status_desc_synced)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = statusContentColor.copy(alpha = 0.85f)
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            AppPrimaryButton(onClick = onOpenQueue) {
                Text(stringResource(R.string.backup_action_manage))
            }
        }
    }
}

@Composable
private fun AlbumCard(
    album: LocalAlbum,
    onToggleBackup: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiStyle = app.acloudroid.qwq.ui.theme.LocalUiStyle.current
    val outerShape = when (uiStyle) {
        app.acloudroid.qwq.ui.theme.UiStyle.ONE_UI -> RoundedCornerShape(app.acloudroid.qwq.ui.theme.OneUITokens.CardCornerRadius)
        app.acloudroid.qwq.ui.theme.UiStyle.MIUIX -> RoundedCornerShape(18.dp)
        app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL1 -> RoundedCornerShape(2.dp)
        app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL -> RoundedCornerShape(14.dp)
    }
    val thumbCorner = when (uiStyle) {
        app.acloudroid.qwq.ui.theme.UiStyle.ONE_UI -> 18.dp
        app.acloudroid.qwq.ui.theme.UiStyle.MIUIX -> 14.dp
        app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL1 -> 2.dp
        app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL -> 10.dp
    }
    val thumbShape = RoundedCornerShape(thumbCorner)
    val badgeShape = when (uiStyle) {
        app.acloudroid.qwq.ui.theme.UiStyle.ONE_UI -> androidx.compose.foundation.shape.CircleShape
        app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL1 -> RoundedCornerShape(2.dp)
        else -> RoundedCornerShape(bottomStart = 10.dp, topEnd = thumbCorner)
    }
    val outerColor = when (uiStyle) {
        app.acloudroid.qwq.ui.theme.UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainerLow
        app.acloudroid.qwq.ui.theme.UiStyle.MIUIX -> top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.surfaceContainer
        app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surfaceContainer
        app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val outerBorder = when (uiStyle) {
        app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL -> androidx.compose.foundation.BorderStroke(
            0.8.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
        else -> null
    }

    Surface(
        shape = outerShape,
        color = outerColor,
        border = outerBorder,
        shadowElevation = if (uiStyle == app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL1) 2.dp else 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(outerShape)
            .clickable { onToggleBackup(!album.isBackupEnabled) }
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box {
                Card(
                    shape = thumbShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                ) {
                    if (album.coverUri != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(album.coverUri)
                                .crossfade(true)
                                .build(),
                            contentDescription = album.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                        }
                    }
                }

                Surface(
                    shape = badgeShape,
                    color = if (album.isBackupEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    modifier = if (uiStyle == app.acloudroid.qwq.ui.theme.UiStyle.ONE_UI) {
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    } else {
                        Modifier.align(Alignment.TopEnd)
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (album.isBackupEnabled) Icons.Default.CloudUpload else Icons.Default.Folder,
                            contentDescription = null,
                            tint = if (album.isBackupEnabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (album.isBackupEnabled) stringResource(R.string.backup_album_enabled) else stringResource(R.string.backup_album_disabled),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (album.isBackupEnabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = album.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = stringResource(R.string.backup_count_items, album.itemCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AppSwitch(
                    checked = album.isBackupEnabled,
                    onCheckedChange = onToggleBackup,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PermissionRequestBanner(
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Default.Security,
                    contentDescription = null,
                    modifier = Modifier.size(52.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.backup_perm_media_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.backup_perm_media_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppPrimaryButton(onClick = onRequestPermission) {
                        Text(stringResource(R.string.backup_perm_media_btn_allow))
                    }
                    AppSecondaryButton(onClick = onOpenSettings) {
                        Text(stringResource(R.string.backup_perm_media_btn_settings))
                    }
                }
            }
        }
    }
}

/**
 * Explains `ACCESS_MEDIA_LOCATION` before it is requested, when the user first enables backup.
 *
 * Two things make an explanation necessary rather than optional:
 *
 *  - the permission has a misleading name. It cannot locate the device; it only lets an app read
 *    a photo or video's **already-recorded** position. Users reasonably assume otherwise.
 *  - it belongs to the undefined permission group, so it never appears in the system Settings
 *    list. A refusal is therefore close to irreversible, and must be presented as a real choice
 *    with a stated cost rather than a checkbox to click past.
 */
@Composable
private fun LocationPermissionDialog(
    onAllow: () -> Unit,
    onAllowWithout: () -> Unit,
    onDismiss: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.backup_perm_location_title),
        confirmText = stringResource(R.string.backup_perm_location_btn_allow),
        onConfirm = onAllow,
        dismissText = stringResource(R.string.backup_perm_location_btn_cancel),
        onDismiss = onDismiss
    ) {
        Text(
            stringResource(R.string.backup_perm_location_desc_1),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.backup_perm_location_desc_2),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.backup_perm_location_desc_3),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        TextButton(
            onClick = onAllowWithout,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.backup_perm_location_btn_without))
        }
    }
}

/**
 * Shown instead of the system dialog once `ACCESS_MEDIA_LOCATION` has been refused.
 *
 * `ACCESS_MEDIA_LOCATION` is tied to the "Photos and videos" (or Storage) permission and has no
 * standalone toggle in System Settings. Re-granting "Photos and videos" in App Settings restores it
 * without needing to reinstall the app.
 */
@Composable
private fun LocationPermanentlyDeniedDialog(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.backup_perm_location_denied_title),
        summary = stringResource(R.string.backup_perm_location_denied_desc),
        confirmText = stringResource(R.string.backup_perm_location_denied_open_settings),
        onConfirm = onOpenSettings,
        dismissText = stringResource(R.string.backup_perm_location_denied_confirm),
        onDismiss = onDismiss,
        useFilledConfirmInMaterial = true
    )
}

/**
 * A compact, non-blocking prompt for `ACCESS_MEDIA_LOCATION`.
 *
 * Deliberately not a full banner: the album grid must stay usable without it, because media
 * reading works fine on its own. This only affects whether GPS travels with the upload.
 */
@Composable
private fun LocationPermissionHint(
    onRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppGroupedCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.primaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.LocationOff,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.backup_perm_location_banner),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onRequest) { Text(stringResource(R.string.backup_perm_location_banner_btn)) }
        }
    }
}

private fun checkMediaPermissions(context: android.content.Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_VIDEO
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }
}

/**
 * Whether GPS can be read out of MediaStore and the original file stream.
 *
 * Without this permission the platform redacts location: `setRequireOriginal()` throws
 * `UnsupportedOperationException` and the LATITUDE / LONGITUDE columns come back null, so backed-up
 * photos upload with no `{GPS}` block and videos with no ISO-6709 atom. Everything else still
 * works, which is exactly why the loss is easy to miss.
 */
internal fun hasMediaLocationPermission(context: android.content.Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_MEDIA_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
}
