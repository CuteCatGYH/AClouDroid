package app.acloudroid.qwq.ui

import app.acloudroid.qwq.R
import androidx.compose.ui.res.stringResource

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.photos.ui.PhotosScreen
import app.acloudroid.qwq.feature.photos.ui.PhotosViewModel
import app.acloudroid.qwq.feature.photos.work.PeriodicScanScheduler
import app.acloudroid.qwq.feature.update.data.UpdateState
import app.acloudroid.qwq.ui.design.AppBottomNavBar
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppNavItem
import app.acloudroid.qwq.ui.design.AppSideNavRail
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.LocalAppMaterialConfig
import app.acloudroid.qwq.ui.design.OneUICollapsedSideRailWidth
import app.acloudroid.qwq.ui.design.appBackdropSource
import app.acloudroid.qwq.ui.design.rememberAppBackdrop
import app.acloudroid.qwq.ui.navigation.AppDestination
import app.acloudroid.qwq.ui.settings.SettingsContainer
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle

/**
 * Root container for every authenticated section.
 *
 * Authentication lives *above* this shell ([app.acloudroid.qwq.MainActivity]), so a feature
 * composable here can assume a valid session exists. Switching sections is plain Compose state
 * rather than a nav graph — with a handful of top-level tabs that is simpler and keeps each
 * feature's back stack out of the shell's concerns. Swap in Navigation Compose if nested
 * per-feature routes become necessary.
 *
 * Settings is a *full-screen overlay* rather than a fourth tab: it is not a place you browse to and
 * from, and giving it a permanent slot would dilute the three real sections while the set of
 * settings is still small.
 */
@Composable
fun AppShell(
    photosViewModel: PhotosViewModel,
    localAlbumsViewModel: app.acloudroid.qwq.feature.local.ui.LocalAlbumsViewModel,
    driveViewModel: app.acloudroid.qwq.feature.drive.ui.DriveViewModel,
    onOpenAccountInfo: () -> Unit,
    onReLogin: () -> Unit = {},
    modifier: Modifier = Modifier,
    windowSizeClass: WindowSizeClass? = null,
    settingsOpen: Boolean = false,
    onSettingsOpenChange: (Boolean) -> Unit = {}
) {
    var selected by rememberSaveable { mutableStateOf(AppDestination.Photos) }

    // True while the photo viewer is full-screen. The bottom/side navigation is removed then:
    // the viewer is only "full screen" if nothing else is drawing below or beside it.
    var viewerOpen by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val container = remember(context) { (context.applicationContext as IClouDroidApp).container }
    val settings = container.appSettings

    // Settings live here, not inside `SettingsScreen`, because they outlive it: scheduling must be
    // applied even if the user navigates straight back out.
    val frequency by settings.scanFrequency.collectAsStateWithLifecycle()
    val syncMessage by photosViewModel.syncMessage.collectAsStateWithLifecycle()
    val isSyncing by photosViewModel.isSyncing.collectAsStateWithLifecycle()
    val scanProgress by photosViewModel.scanProgress.collectAsStateWithLifecycle()
    val navBarDestinations by settings.navBarDestinations.collectAsStateWithLifecycle()

    // If the currently selected destination is no longer enabled, switch to the first enabled one
    androidx.compose.runtime.LaunchedEffect(navBarDestinations) {
        if (selected !in navBarDestinations && navBarDestinations.isNotEmpty()) {
            selected = navBarDestinations.first()
        }
    }

    val isCompact = windowSizeClass == null || windowSizeClass.widthSizeClass == WindowWidthSizeClass.Compact

    val activeDestinations = remember(navBarDestinations) {
        AppDestination.entries.filter { it in navBarDestinations }
    }

    val updateRepository = container.updateRepository
    val autoCheckUpdate by settings.autoCheckUpdate.collectAsStateWithLifecycle()
    val updateState by updateRepository.updateState.collectAsStateWithLifecycle()

    var showUpdateDialog by rememberSaveable { mutableStateOf(false) }
    val activeUpdate = (updateState as? UpdateState.UpdateAvailable)?.releaseInfo

    // Automatic update check on launch (protected by 24-hour rate limit)
    androidx.compose.runtime.LaunchedEffect(autoCheckUpdate) {
        if (autoCheckUpdate) {
            val versionName = try {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
            } catch (_: Exception) {
                "1.0"
            }
            updateRepository.checkLatestReleaseIfDue(currentVersion = versionName, force = false)
        }
    }

    val navItems = activeDestinations.map { destination ->
        AppNavItem(
            label = stringResource(destination.labelRes),
            icon = AppIcons.forDestination(destination)
        )
    }
    val selectedIndex = activeDestinations.indexOf(selected).coerceAtLeast(0)

    Box(modifier = modifier.fillMaxSize()) {
        if (isCompact) {
            // Compact Mode (e.g. phones in portrait): Bottom NavigationBar (floating glass or docked)
            val style = LocalUiStyle.current
            val materialConfig = LocalAppMaterialConfig.current
            val floatingActive = (style == UiStyle.MIUIX || style == UiStyle.ONE_UI) &&
                materialConfig.isFloatingNavBarActiveNow
            val navBarHeight = when {
                floatingActive && style == UiStyle.ONE_UI -> 84.dp
                floatingActive -> 96.dp
                else -> 80.dp
            }
            val navBarPadding = if (viewerOpen || settingsOpen) 0.dp else navBarHeight
            val shellBackdrop = rememberAppBackdrop(active = !viewerOpen && !settingsOpen)

            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .appBackdropSource(shellBackdrop)
                ) {
                    MainContentArea(
                        selected = selected,
                        photosViewModel = photosViewModel,
                        localAlbumsViewModel = localAlbumsViewModel,
                        driveViewModel = driveViewModel,
                        onOpenAccountInfo = onOpenAccountInfo,
                        viewerOpen = viewerOpen,
                        onViewerOpenChange = { viewerOpen = it },
                        contentPadding = PaddingValues(bottom = navBarPadding)
                    )
                }

                if (!viewerOpen && !settingsOpen) {
                    AppBottomNavBar(
                        items = navItems,
                        selectedIndex = selectedIndex,
                        onSelect = { idx -> activeDestinations.getOrNull(idx)?.let { selected = it } },
                        backdrop = shellBackdrop,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        } else if (LocalUiStyle.current == UiStyle.ONE_UI) {
            // Samsung One UI 8.5 foldable/tablet expandable rail: main content stays anchored next
            // to the 64dp collapsed icon rail while the expanded 264dp frosted drawer floats over it.
            var railExpanded by remember { mutableStateOf(false) }
            val railVisible = !viewerOpen && !settingsOpen
            val shellBackdrop = rememberAppBackdrop(active = railVisible)
            val scrimAlpha by animateFloatAsState(
                targetValue = if (railExpanded && railVisible) 0.38f else 0f,
                animationSpec = tween(durationMillis = 220),
                label = "oneUiRailScrim"
            )
            val scrimInteraction = remember { MutableInteractionSource() }

            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .appBackdropSource(shellBackdrop)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = if (railVisible) OneUICollapsedSideRailWidth else 0.dp)
                    ) {
                        MainContentArea(
                            selected = selected,
                            photosViewModel = photosViewModel,
                            localAlbumsViewModel = localAlbumsViewModel,
                            driveViewModel = driveViewModel,
                            onOpenAccountInfo = onOpenAccountInfo,
                            viewerOpen = viewerOpen,
                            onViewerOpenChange = { viewerOpen = it },
                            contentPadding = PaddingValues()
                        )
                    }
                }

                if (scrimAlpha > 0.005f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = scrimAlpha))
                            .clickable(
                                interactionSource = scrimInteraction,
                                indication = null,
                                onClick = { railExpanded = false }
                            )
                    )
                }

                if (railVisible) {
                    AppSideNavRail(
                        items = navItems,
                        selectedIndex = selectedIndex,
                        onSelect = { idx -> activeDestinations.getOrNull(idx)?.let { selected = it } },
                        expanded = railExpanded,
                        onExpandedChange = { railExpanded = it },
                        onOpenSettings = { onSettingsOpenChange(true) },
                        backdrop = shellBackdrop,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxHeight()
                    )
                }
            }
        } else {
            // Medium / Expanded Mode (Material 3 / Miuix): Side NavigationRail
            Row(modifier = Modifier.fillMaxSize()) {
                if (!viewerOpen && !settingsOpen) {
                    AppSideNavRail(
                        items = navItems,
                        selectedIndex = selectedIndex,
                        onSelect = { idx -> activeDestinations.getOrNull(idx)?.let { selected = it } },
                        modifier = Modifier.fillMaxHeight()
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    MainContentArea(
                        selected = selected,
                        photosViewModel = photosViewModel,
                        localAlbumsViewModel = localAlbumsViewModel,
                        driveViewModel = driveViewModel,
                        onOpenAccountInfo = onOpenAccountInfo,
                        viewerOpen = viewerOpen,
                        onViewerOpenChange = { viewerOpen = it },
                        contentPadding = PaddingValues()
                    )
                }
            }
        }

        // Home screen update prompt banner
        if (activeUpdate != null && !viewerOpen && !settingsOpen) {
            UpdateBanner(
                releaseInfo = activeUpdate,
                onViewUpdate = { showUpdateDialog = true },
                onDismiss = { updateRepository.dismissUpdatePrompt() },
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }

        if (showUpdateDialog && activeUpdate != null) {
            app.acloudroid.qwq.feature.update.ui.UpdateDialog(
                releaseInfo = activeUpdate,
                onDismiss = { showUpdateDialog = false },
                onConfirmUpdate = {
                    updateRepository.openReleasePage(context, activeUpdate.releaseUrl)
                }
            )
        }

        if (settingsOpen) {
            SettingsContainer(
                onClose = { onSettingsOpenChange(false) },
                onReLogin = onReLogin,
                onStartFullScan = { photosViewModel.startFullScan() },
                settings = settings,
                fullScanMessage = syncMessage,
                isFullScanRunning = isSyncing || scanProgress.isScanning || scanProgress.isCachingCovers,
                onFrequencyChanged = { newFrequency ->
                    settings.setScanFrequency(newFrequency)
                    PeriodicScanScheduler.apply(context, settings)
                },
                onCustomIntervalChanged = { days ->
                    settings.setCustomIntervalDays(days)
                    if (frequency == app.acloudroid.qwq.data.settings.ScanFrequency.CUSTOM) {
                        PeriodicScanScheduler.apply(context, settings)
                    }
                },
                windowSizeClass = windowSizeClass
            )
        }
    }

    /**
     * Keeps WorkManager in step with the stored preference.
     *
     * Runs on first composition so a schedule set in a previous session is re-asserted even if the
     * app was reinstalled or WorkManager dropped the job; the `UPDATE` policy makes this idempotent.
     */
    androidx.compose.runtime.LaunchedEffect(Unit) {
        PeriodicScanScheduler.apply(context, settings)
    }
}

@Composable
private fun MainContentArea(
    selected: AppDestination,
    photosViewModel: PhotosViewModel,
    localAlbumsViewModel: app.acloudroid.qwq.feature.local.ui.LocalAlbumsViewModel,
    driveViewModel: app.acloudroid.qwq.feature.drive.ui.DriveViewModel,
    onOpenAccountInfo: () -> Unit,
    viewerOpen: Boolean,
    onViewerOpenChange: (Boolean) -> Unit,
    contentPadding: PaddingValues
) {
    when (selected) {
        AppDestination.Photos -> PhotosScreen(
            viewModel = photosViewModel,
            onOpenAccountInfo = onOpenAccountInfo,
            isViewerOpen = viewerOpen,
            onViewerOpenChange = onViewerOpenChange,
            contentPadding = contentPadding
        )
        AppDestination.Albums -> {
            app.acloudroid.qwq.feature.local.ui.LocalAlbumsScreen(
                viewModel = localAlbumsViewModel,
                contentPadding = contentPadding
            )
        }
        // Native browser (D2). Replaces the old WebView placeholder: a real directory tree
        // cannot be rendered usefully through the web UI, and the point of the Drive work is
        // to stop relying on it.
        AppDestination.Drive -> app.acloudroid.qwq.feature.drive.ui.DriveEntry(
            viewModel = driveViewModel,
            contentPadding = contentPadding
        )
        AppDestination.Notes -> FeatureWebViewScreen(url = "https://www.icloud.com.cn/notes/")
        AppDestination.Reminders -> FeatureWebViewScreen(url = "https://www.icloud.com.cn/reminders/")
        AppDestination.FindMy -> FeatureWebViewScreen(url = "https://www.icloud.com.cn/find/")
    }
}

@Composable
private fun UpdateBanner(
    releaseInfo: app.acloudroid.qwq.feature.update.data.ReleaseInfo,
    onViewUpdate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppGroupedCard(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        containerColor = MaterialTheme.colorScheme.primaryContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.update_banner_title, releaseInfo.tagName),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = stringResource(R.string.update_banner_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
            AppTextActionButton(
                text = stringResource(R.string.update_banner_view),
                onClick = onViewUpdate
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.update_banner_ignore),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}
