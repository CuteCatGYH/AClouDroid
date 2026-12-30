package app.acloudroid.qwq.ui

import app.acloudroid.qwq.R
import androidx.activity.compose.BackHandler
import androidx.compose.ui.res.stringResource

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.photos.ui.PhotoViewerScreen
import app.acloudroid.qwq.feature.photos.ui.PhotosScreen
import app.acloudroid.qwq.feature.photos.ui.PhotosViewModel
import app.acloudroid.qwq.feature.photos.ui.ThumbnailBoundsTracker
import app.acloudroid.qwq.feature.photos.ui.ViewerTransitionState
import app.acloudroid.qwq.feature.photos.ui.rememberThumbnailBoundsTracker
import app.acloudroid.qwq.feature.photos.ui.rememberViewerTransitionState
import app.acloudroid.qwq.feature.photos.work.PeriodicScanScheduler
import app.acloudroid.qwq.feature.update.data.UpdateState
import app.acloudroid.qwq.ui.design.AppBackdropHolder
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
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
sealed interface ExternalNoteLaunchRequest {
    val nonce: Long

    data class CreateNewNote(override val nonce: Long) : ExternalNoteLaunchRequest
    data class OpenNote(val recordName: String, override val nonce: Long) : ExternalNoteLaunchRequest
}

@Composable
fun AppShell(
    photosViewModel: PhotosViewModel,
    localAlbumsViewModel: app.acloudroid.qwq.feature.local.ui.LocalAlbumsViewModel,
    driveViewModel: app.acloudroid.qwq.feature.drive.ui.DriveViewModel,
    notesViewModel: app.acloudroid.qwq.feature.notes.ui.NotesViewModel,
    remindersViewModel: app.acloudroid.qwq.feature.reminders.ui.RemindersViewModel,
    onOpenAccountInfo: () -> Unit,
    onReLogin: () -> Unit = {},
    onOpenOobe: () -> Unit = {},
    modifier: Modifier = Modifier,
    windowSizeClass: WindowSizeClass? = null,
    isDemoMode: Boolean = false,
    settingsOpen: Boolean = false,
    onSettingsOpenChange: (Boolean) -> Unit = {},
    accountInfoOpen: Boolean = false,
    externalNoteLaunch: ExternalNoteLaunchRequest? = null,
    onConsumeExternalNoteLaunch: () -> Unit = {},
    openRemindersNonce: Long = 0L,
    onConsumeOpenReminders: () -> Unit = {},
    newReminderNonce: Long = 0L,
    onConsumeNewReminder: () -> Unit = {},
) {
    var selected by rememberSaveable { mutableStateOf(AppDestination.Photos) }

    // True while the photo viewer is full-screen. The bottom/side navigation is removed then:
    // the viewer is only "full screen" if nothing else is drawing below or beside it.
    var viewerOpen by rememberSaveable { mutableStateOf(false) }
    var noteDetailOpen by rememberSaveable { mutableStateOf(false) }
    var pendingNewReminderNonce by rememberSaveable { mutableStateOf(0L) }

    // Trigger fresh initial loading whenever AppShell enters composition for an authenticated
    // session (covers both cold start and logout → re-login within the same Activity process).
    LaunchedEffect(Unit) {
        photosViewModel.onSessionStarted()
        driveViewModel.onSessionStarted()
    }

    LaunchedEffect(externalNoteLaunch) {
        val req = externalNoteLaunch ?: return@LaunchedEffect
        selected = AppDestination.Notes
        noteDetailOpen = false
        onSettingsOpenChange(false)
        when (req) {
            is ExternalNoteLaunchRequest.CreateNewNote -> notesViewModel.createAndEditNewNote()
            is ExternalNoteLaunchRequest.OpenNote -> notesViewModel.selectNoteFromExternalEntry(req.recordName)
        }
        onConsumeExternalNoteLaunch()
    }

    LaunchedEffect(openRemindersNonce) {
        if (openRemindersNonce != 0L) {
            selected = AppDestination.Reminders
            noteDetailOpen = false
            onSettingsOpenChange(false)
            remindersViewModel.syncIfStale()
            onConsumeOpenReminders()
        }
    }

    LaunchedEffect(newReminderNonce) {
        if (newReminderNonce != 0L) {
            selected = AppDestination.Reminders
            noteDetailOpen = false
            onSettingsOpenChange(false)
            pendingNewReminderNonce = newReminderNonce
            remindersViewModel.syncIfStale()
            onConsumeNewReminder()
        }
    }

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

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val updateCheckScope = androidx.compose.runtime.rememberCoroutineScope()

    // Automatic update check on the first foreground open of each local calendar day
    androidx.compose.runtime.DisposableEffect(lifecycleOwner, autoCheckUpdate, isDemoMode) {
        if (isDemoMode || !app.acloudroid.qwq.BuildConfig.ENABLE_SELF_UPDATE || !autoCheckUpdate) {
            onDispose {}
        } else {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                    val versionName = try {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
                    } catch (_: Exception) {
                        "1.0"
                    }
                    updateCheckScope.launch {
                        updateRepository.checkLatestReleaseIfDue(
                            currentVersion = versionName,
                            force = false
                        )
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                container.undoBannerController.flushPending()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val navItems = activeDestinations.map { destination ->
        AppNavItem(
            label = stringResource(destination.labelRes),
            icon = AppIcons.forDestination(destination)
        )
    }
    val selectedIndex = activeDestinations.indexOf(selected).coerceAtLeast(0)

    // Hoisted photo viewer state so PhotoViewerScreen draws full-screen ABOVE side/bottom nav bars
    // without ever changing MainContentArea's width or reflowing the underlying photo grid.
    val thumbnailBounds = rememberThumbnailBoundsTracker()
    val viewerTransition = rememberViewerTransitionState()
    var shellRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var shellRootSize by remember { mutableStateOf(Size.Zero) }
    val viewer by photosViewModel.viewer.collectAsStateWithLifecycle()
    val downloadState by photosViewModel.downloadState.collectAsStateWithLifecycle()
    val isSharing by photosViewModel.isSharing.collectAsStateWithLifecycle()
    val isMutating by photosViewModel.isMutating.collectAsStateWithLifecycle()
    val albumPickerPhoto by photosViewModel.albumPickerPhoto.collectAsStateWithLifecycle()
    val albumPickerPhotoIds by photosViewModel.albumPickerPhotoIds.collectAsStateWithLifecycle()
    val recentlyDeletedState by photosViewModel.recentlyDeletedState.collectAsStateWithLifecycle()
    val albumsWithStats by photosViewModel.albumsWithStats.collectAsStateWithLifecycle()
    val allPeopleForSelection by photosViewModel.allPeopleForSelection.collectAsStateWithLifecycle()
    val webMemoryTarget by photosViewModel.showWebMemoryTarget.collectAsStateWithLifecycle()
    val mapOpen by photosViewModel.mapOpen.collectAsStateWithLifecycle()
    val mapOpenedFromViewer by photosViewModel.mapOpenedFromViewer.collectAsStateWithLifecycle()
    val mapFocusTarget by photosViewModel.mapFocusTarget.collectAsStateWithLifecycle()
    val geoPhotos by photosViewModel.geoPhotos.collectAsStateWithLifecycle()
    val memoryPlayerOpen = webMemoryTarget != null

    val shellBg = if (LocalUiStyle.current == UiStyle.MIUIX) {
        MiuixTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.background
    }
    val railEnter = slideInHorizontally(
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 380f),
        initialOffsetX = { -it }
    ) + fadeIn(animationSpec = tween(durationMillis = 220))
    val railExit = slideOutHorizontally(
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 460f),
        targetOffsetX = { -it }
    ) + fadeOut(animationSpec = tween(durationMillis = 150))

    // True while SettingsContainer is running its exit animation so the side rail / bottom bar
    // starts gliding back in immediately as Settings fades away.
    var settingsClosing by remember { mutableStateOf(false) }
    var pendingSettingsSubmenu by remember { mutableStateOf<app.acloudroid.qwq.ui.settings.SettingsSubmenu?>(null) }
    var pendingSettingsScrollItem by remember { mutableStateOf<app.acloudroid.qwq.ui.settings.SettingsItem?>(null) }
    LaunchedEffect(settingsOpen) {
        if (!settingsOpen) {
            settingsClosing = false
            pendingSettingsSubmenu = null
            pendingSettingsScrollItem = null
        }
    }

    val openEdgeAiSettings: () -> Unit = {
        pendingSettingsSubmenu = app.acloudroid.qwq.ui.settings.SettingsSubmenu.ADVANCED
        pendingSettingsScrollItem = app.acloudroid.qwq.ui.settings.SettingsItem.EDGE_AI_ENABLED
        onSettingsOpenChange(true)
    }

    val navBarVisible = !viewerOpen && !memoryPlayerOpen && !noteDetailOpen && (!settingsOpen || settingsClosing)
    val railVisible = !viewerOpen && !memoryPlayerOpen && !noteDetailOpen && (!settingsOpen || settingsClosing)

    val activeMaterial1Module = when (selected) {
        AppDestination.Photos -> app.acloudroid.qwq.ui.theme.Material1Module.PHOTOS
        AppDestination.Albums -> app.acloudroid.qwq.ui.theme.Material1Module.ALBUMS
        AppDestination.Drive -> app.acloudroid.qwq.ui.theme.Material1Module.DRIVE
        AppDestination.Notes -> app.acloudroid.qwq.ui.theme.Material1Module.NOTES
        AppDestination.Reminders -> app.acloudroid.qwq.ui.theme.Material1Module.REMINDERS
        AppDestination.FindMy -> app.acloudroid.qwq.ui.theme.Material1Module.FIND_MY
    }

    val homeDestination = if (AppDestination.Photos in activeDestinations) {
        AppDestination.Photos
    } else {
        activeDestinations.firstOrNull() ?: AppDestination.Photos
    }
    BackHandler(
        enabled = selected != homeDestination && !settingsOpen && !viewerOpen && !memoryPlayerOpen && !noteDetailOpen
    ) {
        selected = homeDestination
        if (homeDestination == AppDestination.Photos) {
            photosViewModel.returnToLibraryRoot()
        }
    }

    val onSelectNavIndex: (Int) -> Unit = { idx ->
        activeDestinations.getOrNull(idx)?.let { dest ->
            if (dest == AppDestination.Photos && selected == AppDestination.Photos) {
                photosViewModel.returnToLibraryRoot()
            }
            selected = dest
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(shellBg)
            .onGloballyPositioned { shellRootCoords = it }
            .onSizeChanged { shellRootSize = Size(it.width.toFloat(), it.height.toFloat()) }
    ) {
        app.acloudroid.qwq.ui.theme.Material1ModuleTheme(module = activeMaterial1Module) {
        val compactStyle = LocalUiStyle.current
        val compactMaterialConfig = LocalAppMaterialConfig.current
        val compactFloatingActive = (compactStyle == UiStyle.MIUIX || compactStyle == UiStyle.ONE_UI) &&
            compactMaterialConfig.isFloatingNavBarActiveNow
        val compactNavBarHeight = when {
            compactFloatingActive && compactStyle == UiStyle.ONE_UI -> 84.dp
            compactFloatingActive -> 96.dp
            compactStyle == UiStyle.MATERIAL -> 72.dp
            else -> 80.dp
        }
        if (isCompact) {
            // Compact Mode (e.g. phones in portrait): Bottom NavigationBar (floating glass or docked)
            // Keep bottom content padding steady when the viewer or Settings overlays are open so
            // grids never shift vertically mid-transition while AppBottomNavBar slides out/in.
            val navBarPadding = compactNavBarHeight
            val shellBackdrop = rememberAppBackdrop(active = navBarVisible)
            // PhotosScreen records its own LazyColumn directly into shellBackdrop so we avoid
            // double-recording the entire scrolling photo stream into two nested offscreen layers.
            val photosOwnsBackdrop = selected == AppDestination.Photos

            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (photosOwnsBackdrop) Modifier else Modifier.appBackdropSource(shellBackdrop))
                ) {
                    MainContentArea(
                        selected = selected,
                        photosViewModel = photosViewModel,
                        localAlbumsViewModel = localAlbumsViewModel,
                        driveViewModel = driveViewModel,
                        notesViewModel = notesViewModel,
                        remindersViewModel = remindersViewModel,
                        windowSizeClass = windowSizeClass,
                        isDemoMode = isDemoMode,
                        onReLogin = onReLogin,
                        onNoteDetailOpenChange = { noteDetailOpen = it },
                        onOpenAccountInfo = onOpenAccountInfo,
                        onOpenEdgeAiSettings = openEdgeAiSettings,
                        viewerOpen = viewerOpen,
                        isOverlayCovering = settingsOpen || memoryPlayerOpen || viewerOpen || accountInfoOpen,
                        onViewerOpenChange = { viewerOpen = it },
                        contentPadding = PaddingValues(bottom = navBarPadding),
                        thumbnailBounds = thumbnailBounds,
                        viewerTransition = viewerTransition,
                        viewerRootCoords = shellRootCoords,
                        sharedPhotosBackdrop = if (photosOwnsBackdrop) shellBackdrop else null,
                        externalNewReminderNonce = pendingNewReminderNonce,
                        onConsumeExternalNewReminder = { pendingNewReminderNonce = 0L }
                    )
                }

                AnimatedVisibility(
                    visible = navBarVisible,
                    enter = slideInVertically(
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 400f),
                        initialOffsetY = { it }
                    ) + fadeIn(animationSpec = tween(durationMillis = 200)),
                    exit = slideOutVertically(
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 480f),
                        targetOffsetY = { it }
                    ) + fadeOut(animationSpec = tween(durationMillis = 140)),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    AppBottomNavBar(
                        items = navItems,
                        selectedIndex = selectedIndex,
                        onSelect = onSelectNavIndex,
                        backdrop = shellBackdrop
                    )
                }
            }
        } else if (LocalUiStyle.current == UiStyle.ONE_UI) {
            // Samsung One UI 8.5 foldable/tablet expandable rail: main content stays permanently
            // anchored next to the 64dp rail slot so opening/closing Photos or Settings never
            // reflows the grid, while the rail glides smoothly in/out from the left.
            var railExpanded by remember { mutableStateOf(false) }
            LaunchedEffect(railVisible) {
                if (!railVisible && railExpanded) railExpanded = false
            }
            val scrimAlpha by animateFloatAsState(
                targetValue = if (railExpanded && railVisible) 0.38f else 0f,
                animationSpec = tween(durationMillis = 220),
                label = "oneUiRailScrim"
            )
            // Only allocate/record the full-screen shellBackdrop while the frosted drawer is
            // actually expanding or open; when collapsed the 64dp rail is solid and needs 0 blur.
            val shellBackdrop = rememberAppBackdrop(active = railVisible && (railExpanded || scrimAlpha > 0.005f))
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
                            .padding(start = OneUICollapsedSideRailWidth)
                    ) {
                        MainContentArea(
                            selected = selected,
                            photosViewModel = photosViewModel,
                            localAlbumsViewModel = localAlbumsViewModel,
                            driveViewModel = driveViewModel,
                            notesViewModel = notesViewModel,
                            remindersViewModel = remindersViewModel,
                            windowSizeClass = windowSizeClass,
                            onNoteDetailOpenChange = { noteDetailOpen = it },
                            onOpenAccountInfo = onOpenAccountInfo,
                            onOpenEdgeAiSettings = openEdgeAiSettings,
                            viewerOpen = viewerOpen,
                            isOverlayCovering = settingsOpen || memoryPlayerOpen || viewerOpen || accountInfoOpen,
                            onViewerOpenChange = { viewerOpen = it },
                            contentPadding = PaddingValues(),
                            thumbnailBounds = thumbnailBounds,
                            viewerTransition = viewerTransition,
                            viewerRootCoords = shellRootCoords,
                            externalNewReminderNonce = pendingNewReminderNonce,
                            onConsumeExternalNewReminder = { pendingNewReminderNonce = 0L }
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

                AnimatedVisibility(
                    visible = railVisible,
                    enter = railEnter,
                    exit = railExit,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxHeight()
                ) {
                    AppSideNavRail(
                        items = navItems,
                        selectedIndex = selectedIndex,
                        onSelect = onSelectNavIndex,
                        expanded = railExpanded,
                        onExpandedChange = { railExpanded = it },
                        onOpenSettings = { onSettingsOpenChange(true) },
                        backdrop = shellBackdrop,
                        modifier = Modifier.fillMaxHeight()
                    )
                }
            }
        } else {
            // Medium / Expanded Mode (Material 3 / Miuix): keep main content steadily padded by
            // the measured rail width so opening/closing Photos or Settings never jumps the layout,
            // while AppSideNavRail slides and fades smoothly.
            val density = LocalDensity.current
            var measuredRailWidthPx by remember { mutableIntStateOf(0) }
            val railWidthDp = if (measuredRailWidthPx > 0) {
                with(density) { measuredRailWidthPx.toDp() }
            } else {
                80.dp
            }

            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = railWidthDp)
                ) {
                    MainContentArea(
                        selected = selected,
                        photosViewModel = photosViewModel,
                        localAlbumsViewModel = localAlbumsViewModel,
                        driveViewModel = driveViewModel,
                        notesViewModel = notesViewModel,
                        remindersViewModel = remindersViewModel,
                        windowSizeClass = windowSizeClass,
                        isDemoMode = isDemoMode,
                        onReLogin = onReLogin,
                        onNoteDetailOpenChange = { noteDetailOpen = it },
                        onOpenAccountInfo = onOpenAccountInfo,
                        onOpenEdgeAiSettings = openEdgeAiSettings,
                        viewerOpen = viewerOpen,
                        isOverlayCovering = settingsOpen || memoryPlayerOpen || viewerOpen || accountInfoOpen,
                        onViewerOpenChange = { viewerOpen = it },
                        contentPadding = PaddingValues(),
                        thumbnailBounds = thumbnailBounds,
                        viewerTransition = viewerTransition,
                        viewerRootCoords = shellRootCoords,
                        externalNewReminderNonce = pendingNewReminderNonce,
                        onConsumeExternalNewReminder = { pendingNewReminderNonce = 0L }
                    )
                }

                AnimatedVisibility(
                    visible = railVisible,
                    enter = railEnter,
                    exit = railExit,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxHeight()
                ) {
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .onSizeChanged { size ->
                                if (size.width > 0) measuredRailWidthPx = size.width
                            }
                    ) {
                        AppSideNavRail(
                            items = navItems,
                            selectedIndex = selectedIndex,
                            onSelect = onSelectNavIndex,
                            modifier = Modifier.fillMaxHeight()
                        )
                        if (LocalUiStyle.current == UiStyle.MATERIAL) {
                            androidx.compose.material3.VerticalDivider(
                                thickness = 0.8.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        }
                    }
                }
            }
        }

        // Home screen update prompt banner (disabled in F-Droid & Demo Mode builds)
        if (!isDemoMode && app.acloudroid.qwq.BuildConfig.ENABLE_SELF_UPDATE && activeUpdate != null && !viewerOpen && !settingsOpen) {
            UpdateBanner(
                releaseInfo = activeUpdate,
                onViewUpdate = { showUpdateDialog = true },
                onDismiss = { updateRepository.dismissUpdatePrompt() },
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }

        if (app.acloudroid.qwq.BuildConfig.ENABLE_SELF_UPDATE && showUpdateDialog && activeUpdate != null) {
            app.acloudroid.qwq.feature.update.ui.UpdateDialog(
                releaseInfo = activeUpdate,
                onDismiss = { showUpdateDialog = false },
                onConfirmUpdate = {
                    updateRepository.openReleasePage(context, activeUpdate.releaseUrl)
                }
            )
        }

        val viewerState = viewer
        if (viewerState != null) {
            val currentPhotoId = viewerState.photos.getOrNull(viewerState.index)?.id
            // Key by sessionId (not currentPhotoId) so swiping between photos in HorizontalPager
            // never tears down and rebuilds the viewer or re-runs the open animation.
            androidx.compose.runtime.key(viewerState.sessionId) {
                PhotoViewerScreen(
                    photos = viewerState.photos,
                    initialIndex = viewerState.index,
                    repository = photosViewModel.repository,
                    downloadState = downloadState,
                    onDismiss = photosViewModel::closeViewer,
                    onDownload = { photo -> photosViewModel.downloadPhoto(context, photo) },
                    onShare = { photo -> photosViewModel.sharePhoto(context, photo) },
                    isSharing = isSharing,
                    onToggleFavorite = photosViewModel::toggleFavorite,
                    isFavoriteMutating = isMutating,
                    onAddToAlbum = photosViewModel::openAlbumPickerForPhoto,
                    onDelete = { photo -> photosViewModel.trashPhotos(listOf(photo.id)) },
                    isRecentlyDeletedMode = viewerState.isRecentlyDeletedMode,
                    onRecoverFromTrash = { photo ->
                        val item = recentlyDeletedState.items.firstOrNull { it.photo.id == photo.id }
                            ?: app.acloudroid.qwq.feature.photos.data.PhotoRepository.RecentlyDeletedPhotoItem(photo, 0L)
                        photosViewModel.recoverRecentlyDeletedPhotos(listOf(item))
                    },
                    onExpungeFromTrash = { photo ->
                        val item = recentlyDeletedState.items.firstOrNull { it.photo.id == photo.id }
                            ?: app.acloudroid.qwq.feature.photos.data.PhotoRepository.RecentlyDeletedPhotoItem(photo, 0L)
                        photosViewModel.expungeRecentlyDeletedPhotos(listOf(item))
                    },
                    allPeople = allPeopleForSelection,
                    onOpenPersonFromInfo = { personId ->
                        photosViewModel.closeViewer()
                        photosViewModel.openDetail(app.acloudroid.qwq.feature.photos.ui.PhotosDetailRoute.Person(personId))
                    },
                    onRejectPersonFromInfo = { personId, assetId, name ->
                        photosViewModel.rejectAssetsFromPerson(personId, listOf(assetId), name)
                    },
                    onReassignPersonFromInfo = { assetId, oldPersonId, targetPersonId ->
                        photosViewModel.reassignAssetsToPerson(listOf(assetId), oldPersonId, targetPersonId)
                    },
                    onOpenLocationFromInfo = { lat, lon ->
                        photosViewModel.openPhotoMapFromViewer(focusLat = lat, focusLon = lon)
                    },
                    isOverlayAbove = mapOpen && mapOpenedFromViewer,
                    onIndexChange = photosViewModel::setViewerIndex,
                    anchorBounds = currentPhotoId?.let { thumbnailBounds.boundsIn(it, shellRootCoords) },
                    boundsTracker = thumbnailBounds,
                    rootCoordinates = shellRootCoords,
                    initialViewportSize = shellRootSize,
                    transition = viewerTransition,
                    onTransitionSettled = { open -> viewerOpen = open },
                    onClosingStart = { viewerOpen = false }
                )
            }
        }

        // When Photo Map is opened from PhotoInfoCard over an active full-screen viewer, render
        // it directly above PhotoViewerScreen so predictive back & close return to the exact photo.
        if (mapOpen && mapOpenedFromViewer) {
            val mapImageLoader = remember(context, container) {
                app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory.get(
                    context,
                    container
                )
            }
            val mapTileProvider by settings.mapTileProvider.collectAsStateWithLifecycle()
            app.acloudroid.qwq.feature.photos.ui.map.PhotosMapOverlay(
                geoPhotos = geoPhotos,
                isChildOverlayOpen = webMemoryTarget != null,
                imageLoader = mapImageLoader,
                thumbnailBounds = thumbnailBounds,
                rootCoords = shellRootCoords,
                bottomInset = 0.dp,
                providerPreference = mapTileProvider,
                isChinaMainlandAccount = container.sessionManager.isChinaMainland(),
                onSelectProvider = settings::setMapTileProvider,
                focusLatitude = mapFocusTarget?.latitude,
                focusLongitude = mapFocusTarget?.longitude,
                focusZoom = mapFocusTarget?.zoom ?: 15.0,
                focusRequestId = mapFocusTarget?.requestId ?: 0L,
                onResolvePhotosByIds = photosViewModel::getPhotosByIds,
                onOpenPhoto = { photo, list ->
                    photosViewModel.closePhotoMap()
                    photosViewModel.openViewerFromList(photo, list)
                },
                onClose = photosViewModel::closePhotoMap
            )
        }

        app.acloudroid.qwq.feature.photos.ui.AlbumPickerSheet(
            show = albumPickerPhoto != null || albumPickerPhotoIds.isNotEmpty(),
            albumsWithStats = albumsWithStats,
            isMutating = isMutating,
            onDismiss = photosViewModel::dismissAlbumPicker,
            onSelectAlbum = { albumId ->
                val targetIds = albumPickerPhotoIds.ifEmpty {
                    albumPickerPhoto?.id?.let { listOf(it) }.orEmpty()
                }
                photosViewModel.dismissAlbumPicker()
                if (targetIds.isNotEmpty()) {
                    photosViewModel.addPhotosToAlbum(albumId, targetIds)
                }
            }
        )

        webMemoryTarget?.let { target ->
            app.acloudroid.qwq.ui.theme.Material1ModuleTheme(
                module = app.acloudroid.qwq.ui.theme.Material1Module.PHOTOS
            ) {
                app.acloudroid.qwq.feature.photos.ui.MemoryWebPlayerOverlay(
                    url = target.url,
                    title = target.title,
                    onDismiss = photosViewModel::closeMemoryWebPlayer
                )
            }
        }

        if (settingsOpen) {
            app.acloudroid.qwq.ui.theme.Material1ModuleTheme(
                module = app.acloudroid.qwq.ui.theme.Material1Module.SETTINGS
            ) {
                SettingsContainer(
                    onClose = {
                        settingsClosing = false
                        pendingSettingsSubmenu = null
                        pendingSettingsScrollItem = null
                        onSettingsOpenChange(false)
                    },
                    onClosingStart = { settingsClosing = true },
                    initialSubmenu = pendingSettingsSubmenu,
                    initialScrollToItem = pendingSettingsScrollItem,
                    onReLogin = onReLogin,
                    onOpenOobe = onOpenOobe,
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

        // Global Gmail-style Undo banner anchored directly above the bottom navigation bar
        // (or above system navigation bar when inside full-screen overlays / tablet side-rail).
        app.acloudroid.qwq.ui.design.AppUndoBannerHost(
            controller = container.undoBannerController,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .then(
                    if (isCompact && navBarVisible) {
                        Modifier.padding(bottom = compactNavBarHeight + 10.dp)
                    } else {
                        Modifier
                            .padding(bottom = 28.dp)
                    }
                )
        )
        }
    }

    /**
     * Keeps WorkManager in step with the stored preference.
     *
     * Runs on first composition so a schedule set in a previous session is re-asserted even if the
     * app was reinstalled or WorkManager dropped the job; the `UPDATE` policy makes this idempotent.
     */
    androidx.compose.runtime.LaunchedEffect(isDemoMode) {
        if (isDemoMode) {
            val demoHint = context.getString(R.string.demo_mode_entered_hint)
            android.widget.Toast.makeText(context, demoHint, android.widget.Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        PeriodicScanScheduler.apply(context, settings)
        app.acloudroid.qwq.feature.reminders.work.RemindersSyncScheduler.apply(context, settings)

        val application = context.applicationContext as IClouDroidApp
        if (settings.calendarSyncEnabled.value &&
            app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager.hasCalendarPermissions(context)
        ) {
            val needsInitialCalSetup =
                app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager.getActiveAccount(context) == null ||
                    settings.calendarLastSyncMs.value == 0L
            if (needsInitialCalSetup) {
                application.appScope.launch { container.calendarSyncRepository.setEnabled(true) }
            } else {
                app.acloudroid.qwq.feature.calendar.work.CalendarSyncScheduler.apply(context, settings)
                container.calendarSyncRepository.registerLocalChangeObserver()
            }
        }

        if (settings.contactsSyncEnabled.value &&
            app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager.hasContactsPermissions(context)
        ) {
            val needsInitialContactsSetup =
                app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager.getActiveAccount(context) == null ||
                    settings.contactsLastSyncMs.value == 0L
            if (needsInitialContactsSetup) {
                application.appScope.launch { container.contactsSyncRepository.setEnabled(true) }
            } else {
                app.acloudroid.qwq.feature.contacts.work.ContactsSyncScheduler.apply(context, settings)
                container.contactsSyncRepository.registerLocalChangeObserver()
            }
        }
    }
}

@Composable
private fun MainContentArea(
    selected: AppDestination,
    photosViewModel: PhotosViewModel,
    localAlbumsViewModel: app.acloudroid.qwq.feature.local.ui.LocalAlbumsViewModel,
    driveViewModel: app.acloudroid.qwq.feature.drive.ui.DriveViewModel,
    notesViewModel: app.acloudroid.qwq.feature.notes.ui.NotesViewModel,
    remindersViewModel: app.acloudroid.qwq.feature.reminders.ui.RemindersViewModel,
    windowSizeClass: WindowSizeClass?,
    isDemoMode: Boolean = false,
    onReLogin: () -> Unit = {},
    onNoteDetailOpenChange: (Boolean) -> Unit,
    onOpenAccountInfo: () -> Unit,
    onOpenEdgeAiSettings: () -> Unit = {},
    viewerOpen: Boolean,
    isOverlayCovering: Boolean = false,
    onViewerOpenChange: (Boolean) -> Unit,
    contentPadding: PaddingValues,
    thumbnailBounds: ThumbnailBoundsTracker,
    viewerTransition: ViewerTransitionState,
    viewerRootCoords: LayoutCoordinates?,
    sharedPhotosBackdrop: AppBackdropHolder? = null,
    externalNewReminderNonce: Long = 0L,
    onConsumeExternalNewReminder: () -> Unit = {}
) {
    when (selected) {
        AppDestination.Photos -> PhotosScreen(
            viewModel = photosViewModel,
            onOpenAccountInfo = onOpenAccountInfo,
            onOpenEdgeAiSettings = onOpenEdgeAiSettings,
            isViewerOpen = viewerOpen,
            isOverlayCovering = isOverlayCovering,
            onViewerOpenChange = onViewerOpenChange,
            contentPadding = contentPadding,
            thumbnailBounds = thumbnailBounds,
            viewerTransition = viewerTransition,
            viewerRootCoords = viewerRootCoords,
            sharedBackdrop = sharedPhotosBackdrop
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
        AppDestination.Notes -> app.acloudroid.qwq.feature.notes.ui.NotesScreen(
            notesViewModel = notesViewModel,
            windowSizeClass = windowSizeClass,
            contentPadding = contentPadding,
            onDetailOpenChange = onNoteDetailOpenChange,
        )
        AppDestination.Reminders -> {
            app.acloudroid.qwq.feature.reminders.ui.RemindersScreen(
                viewModel = remindersViewModel,
                windowSizeClass = windowSizeClass,
                contentPadding = contentPadding,
                externalNewReminderNonce = externalNewReminderNonce,
                onConsumeExternalNewReminder = onConsumeExternalNewReminder,
            )
        }
        AppDestination.FindMy -> {
            if (isDemoMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding)
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AppGroupedCard(
                        modifier = Modifier.fillMaxWidth(),
                        insideMargin = PaddingValues(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Explore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.size(12.dp))
                            Text(
                                text = stringResource(R.string.demo_findmy_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = stringResource(R.string.demo_findmy_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(modifier = Modifier.size(18.dp))
                            app.acloudroid.qwq.ui.design.AppPrimaryButton(onClick = onReLogin) {
                                Text(stringResource(R.string.demo_action_sign_in_icloud))
                            }
                        }
                    }
                }
            } else {
                val webHost = if (notesViewModel.isChinaMainland) "www.icloud.com.cn" else "www.icloud.com"
                FeatureWebViewScreen(url = "https://$webHost/find/", contentPadding = contentPadding)
            }
        }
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
