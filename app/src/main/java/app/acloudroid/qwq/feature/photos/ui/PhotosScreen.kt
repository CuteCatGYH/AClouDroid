package app.acloudroid.qwq.feature.photos.ui

import app.acloudroid.qwq.R
import androidx.compose.ui.res.stringResource

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import app.acloudroid.qwq.data.settings.GalleryViewMode
import app.acloudroid.qwq.feature.photos.data.DayBucketing
import app.acloudroid.qwq.feature.photos.data.MonthBucketing
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoMonthIndexEntity
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppBackdropHolder
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppFloatingActionButton
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppLargeTopBar
import app.acloudroid.qwq.ui.design.AppScaffold
import app.acloudroid.qwq.ui.design.AppSegmentedTabs
import app.acloudroid.qwq.ui.design.AppSmallTopBar
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.LocalAppMaterialConfig
import app.acloudroid.qwq.ui.design.LocalPageBackdrop
import app.acloudroid.qwq.ui.design.appBackdropSource
import app.acloudroid.qwq.ui.design.rememberAppBackdrop
import app.acloudroid.qwq.ui.design.rememberAppTopBarScrollBehavior
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import coil.ImageLoader
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Modern Glimpse-style Photo Gallery screen.
 *
 * Emits flat rows into a single LazyColumn to prevent nested lazy layout measurement cycles
 * and scroll clamp/jump (ISS-027). Supports Day and Month view modes seamlessly.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PhotosScreen(
    viewModel: PhotosViewModel,
    onOpenAccountInfo: () -> Unit,
    onOpenEdgeAiSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
    isViewerOpen: Boolean = false,
    isOverlayCovering: Boolean = false,
    onViewerOpenChange: (Boolean) -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    thumbnailBounds: ThumbnailBoundsTracker = rememberThumbnailBoundsTracker(),
    viewerTransition: ViewerTransitionState = rememberViewerTransitionState(),
    viewerRootCoords: LayoutCoordinates? = null,
    sharedBackdrop: AppBackdropHolder? = null
) {
    val context = LocalContext.current
    val monthIndex by viewModel.monthIndex.collectAsStateWithLifecycle()
    val totalCount by viewModel.totalCount.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val syncMessage by viewModel.syncMessage.collectAsStateWithLifecycle()
    val monthPhotos by viewModel.monthPhotos.collectAsStateWithLifecycle()
    val monthDaysMap by viewModel.monthDaysMap.collectAsStateWithLifecycle()
    val viewMode by viewModel.galleryViewMode.collectAsStateWithLifecycle()
    val monthCoverEnabled by viewModel.monthCoverEnabled.collectAsStateWithLifecycle()

    val subTab by viewModel.subTab.collectAsStateWithLifecycle()
    val currentFolderId by viewModel.currentFolderId.collectAsStateWithLifecycle()
    val detailRoute by viewModel.detailRoute.collectAsStateWithLifecycle()
    val detailPhotos by viewModel.detailPhotos.collectAsStateWithLifecycle()
    val collectionsSyncing by viewModel.collectionsSyncing.collectAsStateWithLifecycle()
    val detailRefreshing by viewModel.detailRefreshing.collectAsStateWithLifecycle()
    val detailHasMore by viewModel.detailHasMore.collectAsStateWithLifecycle()
    val isMutating by viewModel.isMutating.collectAsStateWithLifecycle()
    val aiIndexStats by viewModel.aiIndexStats.collectAsStateWithLifecycle()
    val aiProgress by viewModel.aiProgress.collectAsStateWithLifecycle()
    val edgeAiEnabled by viewModel.edgeAiEnabled.collectAsStateWithLifecycle()
    val showWebMemoryTarget by viewModel.showWebMemoryTarget.collectAsStateWithLifecycle()
    val pickerLibraryPhotos by viewModel.pickerLibraryPhotos.collectAsStateWithLifecycle()
    val searchOpen by viewModel.searchOpen.collectAsStateWithLifecycle()
    val mapOpen by viewModel.mapOpen.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchMediaFilter by viewModel.searchMediaFilter.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val searchMatchOrigins by viewModel.searchMatchOrigins.collectAsStateWithLifecycle()
    val searchAiWarming by viewModel.searchAiWarming.collectAsStateWithLifecycle()
    val recentSearchQueries by viewModel.recentSearchQueries.collectAsStateWithLifecycle()
    val searchLoading by viewModel.searchLoading.collectAsStateWithLifecycle()
    val searchLoadingMore by viewModel.searchLoadingMore.collectAsStateWithLifecycle()
    val searchHasMore by viewModel.searchHasMore.collectAsStateWithLifecycle()
    val recentlyDeletedState by viewModel.recentlyDeletedState.collectAsStateWithLifecycle()
    val recentlyDeletedCount by viewModel.recentlyDeletedCount.collectAsStateWithLifecycle()
    val batchProgressMessage by viewModel.batchProgressMessage.collectAsStateWithLifecycle()
    var showCreateAlbumDialog by remember { mutableStateOf(false) }
    var showAiSetupSheet by remember { mutableStateOf(false) }
    var gallerySelectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var galleryTrashConfirmIds by remember { mutableStateOf<List<String>>(emptyList()) }
    val isGallerySelectionMode = subTab == PhotosSubTab.LIBRARY && gallerySelectedIds.isNotEmpty()
    LaunchedEffect(subTab) {
        if (subTab != PhotosSubTab.LIBRARY && gallerySelectedIds.isNotEmpty()) {
            gallerySelectedIds = emptySet()
        }
    }

    val container = remember(context) { (context.applicationContext as app.acloudroid.qwq.IClouDroidApp).container }
    val settings = container.appSettings
    val showAccountAvatar by settings.showAccountAvatar.collectAsStateWithLifecycle()
    val avatarVersion by container.sessionManager.avatarVersion.collectAsStateWithLifecycle()

    var accountDetails by remember { mutableStateOf(app.acloudroid.qwq.ui.auth.UserAccountDetails.EMPTY) }

    LaunchedEffect(isSyncing, avatarVersion) {
        // Native API fetch (getFamilyMemberPhoto / Contacts MeCard) with WebView fallback
        app.acloudroid.qwq.ui.auth.SilentAvatarExtractor.extractIfDue(context, container.sessionManager)

        val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                com.getup.icloudcore.Icloudcore.getAccountInfoJSON()
            } catch (_: Exception) {
                ""
            }
        }
        val localPath = container.sessionManager.getLocalAvatarPath(context)
        val storedAvatarUrl = localPath ?: container.sessionManager.getUserAvatarUrl()
        var parsed = app.acloudroid.qwq.ui.auth.UserAccountDetails.fromAccountInfoJson(json, storedAvatarUrl)
        if (parsed == app.acloudroid.qwq.ui.auth.UserAccountDetails.EMPTY) {
            val dsid = container.sessionManager.getDsid() ?: ""
            if (dsid.isNotBlank()) {
                parsed = app.acloudroid.qwq.ui.auth.UserAccountDetails(dsid = dsid, photoUrl = storedAvatarUrl ?: "")
            }
        }
        accountDetails = parsed
    }

    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp

    val savedDayCols by viewModel.dayGridColumns.collectAsStateWithLifecycle()
    val savedMonthCols by viewModel.monthGridColumns.collectAsStateWithLifecycle()

    val defaultDayCols = when {
        screenWidthDp > 840 -> 5
        screenWidthDp >= 600 -> 4
        else -> 3
    }

    val defaultMonthCols = when {
        screenWidthDp > 840 -> 9
        screenWidthDp >= 600 -> 7
        else -> 5
    }

    val minDayCols = 2
    val maxDayCols = when {
        screenWidthDp > 840 -> 10
        screenWidthDp >= 600 -> 8
        else -> 6
    }

    val minMonthCols = 3
    val maxMonthCols = when {
        screenWidthDp > 840 -> 14
        screenWidthDp >= 600 -> 12
        else -> 10
    }

    val effectiveDayCols = if (savedDayCols in minDayCols..maxDayCols) savedDayCols else defaultDayCols
    val effectiveMonthCols = if (savedMonthCols in minMonthCols..maxMonthCols) savedMonthCols else defaultMonthCols

    val gridColumns = if (viewMode == GalleryViewMode.DAY) effectiveDayCols else effectiveMonthCols
    val minColumns = if (viewMode == GalleryViewMode.DAY) minDayCols else minMonthCols
    val maxColumns = if (viewMode == GalleryViewMode.DAY) maxDayCols else maxMonthCols

    val listState = rememberLazyListState()
    val albumsListState = rememberLazyListState()
    val smartAlbumsListState = rememberLazyListState()
    val peopleListState = rememberLazyListState()
    val memoriesListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var isPinching by remember { mutableStateOf(false) }
    // Suppresses uncached thumbnail loads while a programmatic year/month jump animates past
    // intermediate months, so the directional scroll animation stays 120fps on Monet placeholders
    // and only the destination viewport loads once the scroll lands.
    var isProgrammaticJump by remember { mutableStateOf(false) }
    var jumpSeq by remember { mutableIntStateOf(0) }
    var jumpJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Tracks whether the gallery viewport is anchored at the very top (0, 0).
    // Set to false only on user/programmatic scroll away from top so cold-start month arrival,
    // top-prepended sync updates, or top banner height changes keep the viewport at (0, 0)
    // across OneUI / Miuix / Material1 without Compose LazyListState anchor-hijacking downward.
    var stickToTop by remember {
        mutableStateOf(listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0)
    }

    val monthKeys = remember(monthIndex) { monthIndex.map { it.yearMonth } }

    val currentMonth by remember(listState, monthKeys) {
        derivedStateOf { monthKeyAt(listState, monthKeys) }
    }

    val showScrollToTop by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 3 }
    }

    LaunchedEffect(monthKeys) {
        if (monthKeys.isNotEmpty()) {
            viewModel.subscribeToAllMonths(monthKeys)
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                viewModel.onScreenLeaving()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isMiuix = LocalUiStyle.current == UiStyle.MIUIX
    val isOneUi = LocalUiStyle.current == UiStyle.ONE_UI
    val isMaterial1 = LocalUiStyle.current == UiStyle.MATERIAL1
    val useStyledHeader = isMiuix || isOneUi

    val canNavigatePhotosBack = !isViewerOpen && !searchOpen && !mapOpen && !recentlyDeletedState.isOpen &&
        detailRoute == null && showWebMemoryTarget == null &&
        (isGallerySelectionMode || (subTab == PhotosSubTab.ALBUMS && currentFolderId.isNotEmpty()) || subTab != PhotosSubTab.LIBRARY)
    var subNavBackProgress by remember { mutableStateOf(0f) }
    var subNavBackEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var subNavRestoreJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    PredictiveBackHandler(enabled = canNavigatePhotosBack) { flow ->
        var lastP = 0f
        try {
            flow.collect { ev ->
                lastP = ev.progress.coerceIn(0f, 1f)
                subNavBackEdge = ev.swipeEdge
                if (!isGallerySelectionMode) {
                    subNavBackProgress = lastP
                }
            }
            subNavBackProgress = 0f
            if (isGallerySelectionMode) {
                gallerySelectedIds = emptySet()
            } else if (subTab == PhotosSubTab.ALBUMS && currentFolderId.isNotEmpty()) {
                viewModel.navigateUpFolder()
            } else if (subTab != PhotosSubTab.LIBRARY) {
                viewModel.selectSubTab(PhotosSubTab.LIBRARY)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            val from = subNavBackProgress.takeIf { it > 0f } ?: lastP
            subNavRestoreJob?.cancel()
            subNavRestoreJob = scope.launch {
                val restore = Animatable(from)
                restore.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 480f
                    )
                ) { subNavBackProgress = value }
            }
            throw e
        }
    }

    // Deferred scroll synchronization: run scrollToItem AFTER LazyColumn recomposes with the
    // new viewMode / gridColumns so row counts & keys match and pinching 3->4 never jumps years.
    var pendingAnchorSync by remember {
        mutableStateOf<Triple<VisibleAnchor, GalleryViewMode, Int>?>(null)
    }

    LaunchedEffect(viewMode, gridColumns, pendingAnchorSync) {
        val pending = pendingAnchorSync ?: return@LaunchedEffect
        val (anchor, targetMode, targetCols) = pending
        if (viewMode != targetMode || gridColumns != targetCols) return@LaunchedEffect
        pendingAnchorSync = null

        val targetIdx = if (targetMode == GalleryViewMode.MONTH) {
            GalleryViewModeSync.listIndexOfMonthView(
                months = monthIndex,
                columns = targetCols,
                targetYearMonth = anchor.yearMonth,
                targetPhotoIndexInMonth = anchor.photoIndexInMonth ?: 0
            )
        } else {
            GalleryViewModeSync.listIndexOfDayView(
                months = monthIndex,
                monthDaysMap = monthDaysMap,
                columns = targetCols,
                targetYearMonth = anchor.yearMonth,
                targetDayKey = anchor.dayKey,
                targetPhotoIndexInDay = anchor.photoIndexInDay
            )
        }
        if (targetIdx >= 0) {
            stickToTop = targetIdx == 0 && anchor.firstVisibleItemScrollOffset == 0
            listState.scrollToItem(targetIdx, 0)
        }
    }

    val onViewModeSelected: (GalleryViewMode) -> Unit = { newMode ->
        if (newMode != viewMode) {
            val anchor = GalleryViewModeSync.currentVisibleAnchor(
                state = listState,
                months = monthIndex,
                monthPhotos = monthPhotos,
                monthDaysMap = monthDaysMap,
                viewMode = viewMode,
                columns = gridColumns
            )
            val newColumns = if (newMode == GalleryViewMode.DAY) effectiveDayCols else effectiveMonthCols
            pendingAnchorSync = Triple(anchor, newMode, newColumns)
            viewModel.setGalleryViewMode(newMode)
        }
    }

    val statusSubtitle = when {
        totalCount > 0 && scanProgress.isScanning -> stringResource(R.string.photos_title_scanning)
        totalCount > 0 -> stringResource(R.string.photos_title_all)
        else -> stringResource(R.string.photos_title_syncing)
    }

    val oneUiScrollBehavior = rememberAppTopBarScrollBehavior()
    val subTabQuickReturn = rememberSubTabQuickReturnState()
    LaunchedEffect(listState) {
        snapshotFlow {
            Triple(
                listState.isScrollInProgress,
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset
            )
        }.collect { (scrolling, idx, offset) ->
            if (isProgrammaticJump) return@collect
            if (scrolling) {
                stickToTop = idx == 0 && offset == 0
            } else if (idx == 0 && offset == 0) {
                stickToTop = true
            } else if (stickToTop && !isPinching) {
                listState.scrollToItem(0, 0)
                if (isOneUi) {
                    oneUiScrollBehavior.oneUi?.heightOffset = 0f
                }
                subTabQuickReturn.snapAfterGesture(forceShow = true)
            }
        }
    }
    val activeTabListState = when (subTab) {
        PhotosSubTab.LIBRARY -> listState
        PhotosSubTab.ALBUMS -> albumsListState
        PhotosSubTab.PEOPLE -> peopleListState
        PhotosSubTab.MEMORIES -> memoriesListState
    }
    LaunchedEffect(currentFolderId) {
        albumsListState.scrollToItem(0)
        subTabQuickReturn.animateTo(0f)
    }
    LaunchedEffect(subTab) {
        subTabQuickReturn.animateTo(0f)
    }
    val isScrolledPastTop by remember(
        subTab,
        listState,
        albumsListState,
        smartAlbumsListState,
        peopleListState,
        memoriesListState
    ) {
        derivedStateOf {
            when (subTab) {
                PhotosSubTab.LIBRARY -> listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
                PhotosSubTab.ALBUMS -> albumsListState.firstVisibleItemIndex > 0 ||
                    albumsListState.firstVisibleItemScrollOffset > 0 ||
                    smartAlbumsListState.firstVisibleItemIndex > 0 ||
                    smartAlbumsListState.firstVisibleItemScrollOffset > 0
                PhotosSubTab.PEOPLE -> peopleListState.firstVisibleItemIndex > 0 || peopleListState.firstVisibleItemScrollOffset > 0
                PhotosSubTab.MEMORIES -> memoriesListState.firstVisibleItemIndex > 0 || memoriesListState.firstVisibleItemScrollOffset > 0
            }
        }
    }
    LaunchedEffect(subTab, activeTabListState, smartAlbumsListState, subTabQuickReturn) {
        var wasScrolling = false
        snapshotFlow {
            val scrolling = activeTabListState.isScrollInProgress ||
                (subTab == PhotosSubTab.ALBUMS && smartAlbumsListState.isScrollInProgress)
            val atTop = when (subTab) {
                PhotosSubTab.ALBUMS -> albumsListState.firstVisibleItemIndex == 0 &&
                    albumsListState.firstVisibleItemScrollOffset == 0 &&
                    smartAlbumsListState.firstVisibleItemIndex == 0 &&
                    smartAlbumsListState.firstVisibleItemScrollOffset == 0
                else -> activeTabListState.firstVisibleItemIndex == 0 &&
                    activeTabListState.firstVisibleItemScrollOffset == 0
            }
            scrolling to atTop
        }
            .distinctUntilChanged()
            .collect { (scrolling, atTop) ->
                if (scrolling) {
                    wasScrolling = true
                    return@collect
                }
                if (atTop && subTabQuickReturn.offsetPx < -0.5f) {
                    wasScrolling = false
                    subTabQuickReturn.snapAfterGesture(forceShow = true)
                    return@collect
                }
                if (wasScrolling) {
                    wasScrolling = false
                    subTabQuickReturn.snapAfterGesture(forceShow = atTop)
                }
            }
    }
    // Keep the OneUI collapsing header state unified across all 4 tabs; only settle-snap when an
    // active user scroll ends so switching between tabs never forces the header open or shut.
    LaunchedEffect(isOneUi, subTab, activeTabListState, smartAlbumsListState, oneUiScrollBehavior) {
        if (!isOneUi) return@LaunchedEffect
        var wasScrolling = false
        snapshotFlow {
            activeTabListState.isScrollInProgress ||
                (subTab == PhotosSubTab.ALBUMS && smartAlbumsListState.isScrollInProgress)
        }
            .distinctUntilChanged()
            .collect { scrolling ->
                if (scrolling) {
                    wasScrolling = true
                    return@collect
                }
                if (!wasScrolling) return@collect
                wasScrolling = false
                val header = oneUiScrollBehavior.oneUi ?: return@collect
                if (header.heightOffsetLimit >= 0f) return@collect
                val scrolledDown = activeTabListState.firstVisibleItemIndex > 0 ||
                    activeTabListState.firstVisibleItemScrollOffset > 0 ||
                    (subTab == PhotosSubTab.ALBUMS &&
                        (smartAlbumsListState.firstVisibleItemIndex > 0 ||
                            smartAlbumsListState.firstVisibleItemScrollOffset > 0))
                if (scrolledDown && header.collapsedFraction < 0.99f) {
                    header.heightOffset = header.heightOffsetLimit
                }
            }
    }
    // Reuse AppShell's sharedBackdrop when supplied so the photo stream is only recorded into ONE
    // offscreen LayerBackdrop instead of two nested full-screen recordings.
    // Derive blurScrollUnder from static material config so pausing the backdrop while the viewer
    // is open never changes topInset/bottomInset or jumps the underlying grid.
    val ownBackdrop = rememberAppBackdrop(active = sharedBackdrop == null && !isViewerOpen)
    val pageBackdrop = sharedBackdrop ?: ownBackdrop
    val blurScrollUnder = useStyledHeader && LocalAppMaterialConfig.current.isBlurActiveNow
    val photoImageLoader = remember(context, container) { ICloudImageLoaderFactory.get(context, container) }
    val tileSizeDp = remember(screenWidthDp, gridColumns) { screenWidthDp.dp / gridColumns }
    var localRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val effectiveRootCoords = viewerRootCoords ?: localRootCoords
    val onOpenPhoto: (PhotoAssetEntity) -> Unit = remember(viewModel, thumbnailBounds, viewerTransition, effectiveRootCoords) {
        { photo ->
            viewerTransition.prepareOpen(
                photoId = photo.id,
                anchorRect = thumbnailBounds.boundsIn(photo.id, effectiveRootCoords)
            )
            viewModel.openViewer(photo)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { localRootCoords = it }
    ) {
        CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop) {
            AppScaffold(
                topBar = {
                    val m1Colors = app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current
                    val topTitle = when {
                        isGallerySelectionMode -> stringResource(R.string.photos_selected_count, gallerySelectedIds.size)
                        subTab == PhotosSubTab.LIBRARY -> "Photo"
                        subTab == PhotosSubTab.ALBUMS -> stringResource(R.string.photos_subtab_albums)
                        subTab == PhotosSubTab.PEOPLE -> stringResource(R.string.photos_subtab_people)
                        else -> stringResource(R.string.photos_subtab_memories)
                    }
                    val effectiveSubtitle = when {
                        isGallerySelectionMode -> ""
                        subTab == PhotosSubTab.LIBRARY -> statusSubtitle
                        else -> if (collectionsSyncing) stringResource(R.string.photos_title_syncing) else ""
                    }
                    val badgeText = when {
                        isGallerySelectionMode -> null
                        subTab != PhotosSubTab.LIBRARY -> null
                        scanProgress.isScanning && scanProgress.estimatedTotal > totalCount ->
                            "$totalCount / ${scanProgress.estimatedTotal}"
                        totalCount > 0 -> "$totalCount"
                        scanProgress.estimatedTotal > 0 -> "0 / ${scanProgress.estimatedTotal}"
                        else -> null
                    }
                    // Easter egg #3: 5 rapid taps on "Photo" title OR count badge opens Random Memory blind box
                    val memoryHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                    val memoryStreak = remember { app.acloudroid.qwq.ui.easteregg.TapStreakTracker(windowMs = 2_500L) }
                    var randomMemoryPhoto by remember { mutableStateOf<PhotoAssetEntity?>(null) }
                    var isRollingMemory by remember { mutableStateOf(false) }
                    var showMemoryOnboardingTooltip by remember { mutableStateOf(false) }
                    var memoryTooltipInitialized by remember { mutableStateOf(false) }
                    val memoryHeaderCollapsed = (oneUiScrollBehavior.oneUi?.collapsedFraction ?: 0f) > 0.35f
                    val canShowMemoryHint = subTab == PhotosSubTab.LIBRARY &&
                        !isGallerySelectionMode &&
                        totalCount > 0 &&
                        !isViewerOpen &&
                        !isOverlayCovering &&
                        !searchOpen &&
                        !mapOpen &&
                        !recentlyDeletedState.isOpen &&
                        detailRoute == null &&
                        showWebMemoryTarget == null &&
                        randomMemoryPhoto == null &&
                        !memoryHeaderCollapsed

                    // Match PhotoInfoCard's onboarding map tooltip: show up to 3 app visits and stay
                    // visible (no timed auto-hide that races with launch auto-refresh) until the user
                    // triggers the 5-tap Random Memory or navigates away.
                    LaunchedEffect(subTab == PhotosSubTab.LIBRARY && totalCount > 0) {
                        if (subTab != PhotosSubTab.LIBRARY || totalCount <= 0 || memoryTooltipInitialized) {
                            return@LaunchedEffect
                        }
                        memoryTooltipInitialized = true
                        val prefs = context.getSharedPreferences(PHOTOS_UI_HINTS_PREFS, android.content.Context.MODE_PRIVATE)
                        val dismissed = prefs.getBoolean(KEY_MEMORY_TAP_TOOLTIP_DISMISSED, false)
                        val shownCount = prefs.getInt(KEY_MEMORY_TAP_TOOLTIP_SHOWN_COUNT, 0)
                        if (!dismissed && shownCount < 3) {
                            kotlinx.coroutines.delay(350L)
                            showMemoryOnboardingTooltip = true
                            prefs.edit().putInt(KEY_MEMORY_TAP_TOOLTIP_SHOWN_COUNT, shownCount + 1).apply()
                        }
                    }

                    val onHeaderMemoryTap: (() -> Unit)? = if (subTab == PhotosSubTab.LIBRARY && totalCount > 0) {
                        {
                            if (showMemoryOnboardingTooltip) {
                                showMemoryOnboardingTooltip = false
                            }
                            if (memoryStreak.recordTap() >= 5 && !isRollingMemory && randomMemoryPhoto == null) {
                                context.getSharedPreferences(PHOTOS_UI_HINTS_PREFS, android.content.Context.MODE_PRIVATE)
                                    .edit()
                                    .putBoolean(KEY_MEMORY_TAP_TOOLTIP_DISMISSED, true)
                                    .apply()
                                memoryHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                memoryStreak.reset()
                                isRollingMemory = true
                                scope.launch {
                                    randomMemoryPhoto = viewModel.pickRandomMemory()
                                    isRollingMemory = false
                                }
                            }
                        }
                    } else {
                        null
                    }

                    val countBadge: (@Composable () -> Unit)? = if (badgeText != null) {
                        {
                            val badgeDensity = LocalDensity.current
                            Box(contentAlignment = Alignment.Center) {
                                Surface(
                                    shape = if (isMaterial1) RoundedCornerShape(2.dp) else CircleShape,
                                    color = if (isMaterial1) {
                                        m1Colors.appBarContent.copy(alpha = 0.22f)
                                    } else {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    }
                                ) {
                                    Text(
                                        text = badgeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isMaterial1) {
                                            m1Colors.appBarContent
                                        } else {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        },
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }

                                if (showMemoryOnboardingTooltip && canShowMemoryHint) {
                                    // One UI expanded header has generous space above the title (and a subtitle right below it),
                                    // while compact top bars sit under the status bar so the bubble drops below cleanly.
                                    val showAbove = isOneUi
                                    val popupOffsetY = if (showAbove) {
                                        -with(badgeDensity) { 42.dp.roundToPx() }
                                    } else {
                                        with(badgeDensity) { 28.dp.roundToPx() }
                                    }
                                    Popup(
                                        alignment = Alignment.TopCenter,
                                        offset = IntOffset(0, popupOffsetY),
                                        properties = PopupProperties(focusable = false)
                                    ) {
                                        val bubbleColor = MaterialTheme.colorScheme.inverseSurface
                                        val bubbleTextColor = MaterialTheme.colorScheme.inverseOnSurface
                                        androidx.compose.animation.AnimatedVisibility(
                                            visible = showMemoryOnboardingTooltip,
                                            enter = fadeIn(),
                                            exit = fadeOut()
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.clickable { onHeaderMemoryTap?.invoke() }
                                            ) {
                                                if (!showAbove) {
                                                    Canvas(
                                                        modifier = Modifier
                                                            .width(10.dp)
                                                            .height(6.dp)
                                                    ) {
                                                        val path = Path().apply {
                                                            moveTo(size.width * 0.5f, 0f)
                                                            lineTo(size.width, size.height)
                                                            lineTo(0f, size.height)
                                                            close()
                                                        }
                                                        drawPath(path = path, color = bubbleColor)
                                                    }
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = bubbleColor,
                                                    shadowElevation = 6.dp
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.photos_memory_tap_hint),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = bubbleTextColor,
                                                        maxLines = 1,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                    )
                                                }
                                                if (showAbove) {
                                                    Canvas(
                                                        modifier = Modifier
                                                            .width(10.dp)
                                                            .height(6.dp)
                                                    ) {
                                                        val path = Path().apply {
                                                            moveTo(0f, 0f)
                                                            lineTo(size.width, 0f)
                                                            lineTo(size.width * 0.5f, size.height)
                                                            close()
                                                        }
                                                        drawPath(path = path, color = bubbleColor)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        null
                    }

                    randomMemoryPhoto?.let { picked ->
                        app.acloudroid.qwq.ui.easteregg.RandomMemoryDialog(
                            photo = picked,
                            imageLoader = photoImageLoader,
                            isRolling = isRollingMemory,
                            onRollAnother = {
                                if (!isRollingMemory) {
                                    memoryHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                    isRollingMemory = true
                                    scope.launch {
                                        randomMemoryPhoto = viewModel.pickRandomMemory() ?: picked
                                        isRollingMemory = false
                                    }
                                }
                            },
                            onOpenPhoto = { photo -> viewModel.openViewer(photo) },
                            onDismiss = { randomMemoryPhoto = null }
                        )
                    }
                    val navIcon: @Composable () -> Unit = if (isGallerySelectionMode) {
                        {
                            AppIconButton(
                                onClick = { gallerySelectedIds = emptySet() },
                                tooltip = stringResource(R.string.photos_action_cancel)
                            ) {
                                Icon(
                                    imageVector = AppIcons.close(),
                                    contentDescription = stringResource(R.string.photos_action_cancel)
                                )
                            }
                        }
                    } else if (subTab == PhotosSubTab.ALBUMS && currentFolderId.isNotEmpty()) {
                        {
                            AppIconButton(onClick = { viewModel.navigateUpFolder() }) {
                                Icon(
                                    imageVector = AppIcons.back(),
                                    contentDescription = stringResource(R.string.photos_back_cd)
                                )
                            }
                        }
                    } else {
                        {}
                    }
                    val selectionTopBarActions: @Composable () -> Unit = {
                        AppTextActionButton(
                            text = stringResource(R.string.photos_action_cancel),
                            onClick = { gallerySelectedIds = emptySet() }
                        )
                    }
                    if (isOneUi) {
                        val actionTint = MaterialTheme.colorScheme.onSurface
                        AppLargeTopBar(
                            title = topTitle,
                            subtitle = effectiveSubtitle,
                            titleBadge = countBadge,
                            onTitleClick = if (isGallerySelectionMode) null else onHeaderMemoryTap,
                            navigationIcon = navIcon,
                            scrollBehavior = oneUiScrollBehavior,
                            actions = {
                                if (isGallerySelectionMode) {
                                    selectionTopBarActions()
                                } else {
                                    PhotosTopBarActions(
                                        subTab = subTab,
                                        viewMode = viewMode,
                                        onViewModeSelected = onViewModeSelected,
                                        onCreateAlbum = { showCreateAlbumDialog = true },
                                        onOpenSearch = viewModel::openSearch,
                                        onOpenAccountInfo = onOpenAccountInfo,
                                        showAccountAvatar = showAccountAvatar,
                                        accountDetails = accountDetails,
                                        avatarVersion = avatarVersion,
                                        actionTint = actionTint
                                    )
                                }
                            }
                        )
                    } else {
                        val actionTint = when {
                            isMaterial1 -> m1Colors.appBarContent
                            isMiuix -> MiuixTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        AppSmallTopBar(
                            title = topTitle,
                            subtitle = effectiveSubtitle,
                            titleBadge = countBadge,
                            onTitleClick = if (isGallerySelectionMode) null else onHeaderMemoryTap,
                            navigationIcon = navIcon,
                            actions = {
                                if (isGallerySelectionMode) {
                                    selectionTopBarActions()
                                } else {
                                    PhotosTopBarActions(
                                        subTab = subTab,
                                        viewMode = viewMode,
                                        onViewModeSelected = onViewModeSelected,
                                        onCreateAlbum = { showCreateAlbumDialog = true },
                                        onOpenSearch = viewModel::openSearch,
                                        onOpenAccountInfo = onOpenAccountInfo,
                                        showAccountAvatar = showAccountAvatar,
                                        accountDetails = accountDetails,
                                        avatarVersion = avatarVersion,
                                        actionTint = actionTint
                                    )
                                }
                            }
                        )
                    }
            },
            modifier = Modifier.fillMaxSize()
        ) { innerPadding ->
            val topInset = innerPadding.calculateTopPadding()
            val bottomInset = contentPadding.calculateBottomPadding()
            val density = LocalDensity.current
            var bannerHeightPx by remember { mutableIntStateOf(0) }
            LaunchedEffect(subTab) {
                if (subTab != PhotosSubTab.LIBRARY) {
                    bannerHeightPx = 0
                }
            }
            val bannerHeightDp = with(density) { bannerHeightPx.toDp() }
            val defaultSubTabHeightDp = if (LocalUiStyle.current == UiStyle.MATERIAL) 56.dp else 54.dp
            var subTabHeightPx by remember { mutableIntStateOf(0) }
            val subTabHeightDp = if (subTabHeightPx > 0) {
                with(density) { subTabHeightPx.toDp() }
            } else {
                defaultSubTabHeightDp
            }
            LaunchedEffect(subTabHeightPx, defaultSubTabHeightDp, density) {
                subTabQuickReturn.heightPx = if (subTabHeightPx > 0) {
                    subTabHeightPx.toFloat()
                } else {
                    with(density) { defaultSubTabHeightDp.toPx() }
                }
            }
            val contentTopOffset = (if (blurScrollUnder) topInset else 0.dp) + bannerHeightDp
            val contentBottomOffset = if (blurScrollUnder) bottomInset else 0.dp
            // Reserve initial sub-tab strip height so item 0 sits directly below it; as content
            // scrolls up, `subTabQuickReturn` translates the strip off the top edge 1:1 with the list.
            val streamTopPadding = (if (blurScrollUnder) contentTopOffset else 0.dp) + subTabHeightDp
            val streamScrollModifier = remember(oneUiScrollBehavior, subTabQuickReturn) {
                oneUiScrollBehavior
                    .attachScrollModifier(Modifier)
                    .nestedScroll(subTabQuickReturn.nestedScrollConnection)
            }

            val ptrRefreshing = if (subTab == PhotosSubTab.LIBRARY) isSyncing else collectionsSyncing
            val pullToRefreshState = rememberPullToRefreshState()
            val thresholdPx = with(density) { PullToRefreshDefaults.PositionalThreshold.toPx() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (blurScrollUnder) {
                            Modifier
                        } else {
                            Modifier.padding(top = topInset, bottom = bottomInset)
                        }
                    )
            ) {
                PullToRefreshBox(
                    isRefreshing = ptrRefreshing,
                    onRefresh = {
                        if (!isViewerOpen) {
                            if (subTab == PhotosSubTab.LIBRARY) {
                                if (!scanProgress.isScanning) viewModel.syncPhotos()
                            } else {
                                viewModel.refreshCollections()
                            }
                        }
                    },
                    state = pullToRefreshState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (blurScrollUnder) Modifier else Modifier.padding(top = bannerHeightDp))
                        .appBackdropSource(pageBackdrop),
                    indicator = {
                        // Rendered in the top-most PullToRefreshBox indicator slot so it is
                        // always above Library, Albums, People, and Memories content.
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = streamTopPadding)
                                .fillMaxWidth()
                                .height(PullToRefreshDefaults.PositionalThreshold)
                                .graphicsLayer {
                                    val fraction = pullToRefreshState.distanceFraction
                                    translationY = (fraction * thresholdPx - thresholdPx) * 0.45f
                                    alpha = (fraction * 1.5f).coerceIn(0f, 1f)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                if (ptrRefreshing) {
                                    AppCircularProgressIndicator(size = 24.dp)
                                } else if (isOneUi) {
                                    app.acloudroid.qwq.ui.design.OneUILoadingIndicator(
                                        size = 24.dp,
                                        progress = pullToRefreshState.distanceFraction.coerceIn(0f, 1f)
                                    )
                                } else if (LocalUiStyle.current == UiStyle.MATERIAL) {
                                    @OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
                                    androidx.compose.material3.LoadingIndicator(
                                        progress = { pullToRefreshState.distanceFraction.coerceIn(0f, 1f) },
                                        modifier = Modifier.size(32.dp),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        progress = { pullToRefreshState.distanceFraction.coerceIn(0f, 1f) },
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.4.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = when {
                                        ptrRefreshing -> stringResource(R.string.photos_ptr_syncing)
                                        pullToRefreshState.distanceFraction >= 1f -> stringResource(R.string.photos_ptr_release)
                                        else -> stringResource(R.string.photos_ptr_pull)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                ) {
                // Main content (photo stream / collections), translated downward following the pull gesture
                val latestViewMode by androidx.compose.runtime.rememberUpdatedState(viewMode)
                val latestGridColumns by androidx.compose.runtime.rememberUpdatedState(gridColumns)
                val latestMinColumns by androidx.compose.runtime.rememberUpdatedState(minColumns)
                val latestMaxColumns by androidx.compose.runtime.rememberUpdatedState(maxColumns)
                val latestMonthIndex by androidx.compose.runtime.rememberUpdatedState(monthIndex)
                val latestMonthPhotos by androidx.compose.runtime.rememberUpdatedState(monthPhotos)
                val latestMonthDaysMap by androidx.compose.runtime.rememberUpdatedState(monthDaysMap)

                // Key on Unit so gridColumns / monthPhotos updates NEVER cancel an active pinch gesture.
                val pinchGestureModifier = Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        var accumulatedZoom = 1.0f
                        var pinchingStarted = false

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val activePointers = event.changes.filter { it.pressed }
                                if (activePointers.size >= 2) {
                                    if (!pinchingStarted) {
                                        pinchingStarted = true
                                        isPinching = true
                                    }
                                    val zoomChange = event.calculateZoom()
                                    accumulatedZoom *= zoomChange
                                    // Consume multi-touch movement so LazyColumn never flings mid-pinch.
                                    event.changes.forEach { change ->
                                        if (change.position != change.previousPosition) {
                                            change.consume()
                                        }
                                    }

                                    val curMode = latestViewMode
                                    val curCols = latestGridColumns
                                    val newCols = when {
                                        accumulatedZoom > 1.22f && curCols > latestMinColumns -> curCols - 1
                                        accumulatedZoom < 0.80f && curCols < latestMaxColumns -> curCols + 1
                                        else -> null
                                    }

                                    if (newCols != null) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val anchor = GalleryViewModeSync.currentVisibleAnchor(
                                            state = listState,
                                            months = latestMonthIndex,
                                            monthPhotos = latestMonthPhotos,
                                            monthDaysMap = latestMonthDaysMap,
                                            viewMode = curMode,
                                            columns = curCols
                                        )
                                        pendingAnchorSync = Triple(anchor, curMode, newCols)
                                        if (curMode == GalleryViewMode.DAY) {
                                            viewModel.setDayGridColumns(newCols)
                                        } else {
                                            viewModel.setMonthGridColumns(newCols)
                                        }
                                        accumulatedZoom = 1.0f
                                    }
                                } else if (pinchingStarted && activePointers.size < 2) {
                                    break
                                } else if (activePointers.isEmpty()) {
                                    break
                                }
                            }
                        } finally {
                            if (pinchingStarted) {
                                isPinching = false
                            }
                        }
                    }
                }

                if (subTab == PhotosSubTab.LIBRARY) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(pinchGestureModifier)
                        .graphicsLayer {
                            translationY = pullToRefreshState.distanceFraction * thresholdPx
                        }
                ) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = !isPinching,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(streamScrollModifier),
                    contentPadding = PaddingValues(
                        start = 2.dp,
                        end = 2.dp,
                        top = streamTopPadding + 4.dp,
                        bottom = contentBottomOffset + 8.dp
                    )
                ) {
                    if (viewMode == GalleryViewMode.MONTH) {
                        // Month View: Sectioned by Month
                        monthIndex.forEach { month ->
                            val headerContent: @Composable androidx.compose.foundation.lazy.LazyItemScope.() -> Unit = {
                                MonthHeader(
                                    label = MonthBucketing.labelOf(month.yearMonth),
                                    itemCount = month.itemCount,
                                    isComplete = month.isComplete || scanProgress.isComplete
                                )
                            }
                            if (blurScrollUnder) {
                                // Under live blur-scroll-under, LazyColumn starts at y=0 behind the
                                // TopBar, so a stickyHeader would pin behind the TopBar/banner.
                                item(
                                    key = "h_${month.yearMonth}",
                                    contentType = "month_header"
                                ) { headerContent() }
                            } else {
                                stickyHeader(
                                    key = "h_${month.yearMonth}",
                                    contentType = "month_header"
                                ) { headerContent() }
                            }

                            items(
                                count = rowsFor(month.itemCount, gridColumns),
                                key = { row -> "r_${month.yearMonth}_$row" },
                                contentType = { "photo_row" }
                            ) { row ->
                                MonthRow(
                                    photos = monthPhotos[month.yearMonth].orEmpty(),
                                    row = row,
                                    columns = gridColumns,
                                    tileSize = tileSizeDp,
                                    imageLoader = photoImageLoader,
                                    suppressImageLoad = isProgrammaticJump,
                                    selectionMode = isGallerySelectionMode,
                                    selectedIds = gallerySelectedIds,
                                    onPhotoClick = { photo ->
                                        if (isGallerySelectionMode) {
                                            gallerySelectedIds = if (photo.id in gallerySelectedIds) {
                                                gallerySelectedIds - photo.id
                                            } else {
                                                gallerySelectedIds + photo.id
                                            }
                                        } else {
                                            onOpenPhoto(photo)
                                        }
                                    },
                                    onPhotoLongClick = { photo ->
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        gallerySelectedIds = gallerySelectedIds + photo.id
                                    },
                                    boundsTracker = thumbnailBounds,
                                    viewerTransition = viewerTransition
                                )
                            }
                        }
                    } else {
                        // Day View: Sectioned by Day inside months (ISS-027 compliant single LazyColumn)
                        val firstNonEmptyYm = monthIndex.firstOrNull { it.itemCount > 0 }?.yearMonth
                        val waitingForHeadMonth = firstNonEmptyYm != null &&
                            !monthDaysMap.containsKey(firstNonEmptyYm) &&
                            stickToTop &&
                            listState.firstVisibleItemIndex == 0
                        if (!waitingForHeadMonth) {
                        monthIndex.forEach { month ->
                            val dayGroups = monthDaysMap[month.yearMonth].orEmpty()
                            dayGroups.forEach { dayGroup ->
                                val dayHeaderContent: @Composable androidx.compose.foundation.lazy.LazyItemScope.() -> Unit = {
                                    DayHeader(
                                        label = dayGroup.label,
                                        itemCount = dayGroup.photos.size
                                    )
                                }
                                if (blurScrollUnder) {
                                    item(
                                        key = "dh_${dayGroup.dayKey}",
                                        contentType = "day_header"
                                    ) { dayHeaderContent() }
                                } else {
                                    stickyHeader(
                                        key = "dh_${dayGroup.dayKey}",
                                        contentType = "day_header"
                                    ) { dayHeaderContent() }
                                }

                                items(
                                    count = rowsFor(dayGroup.photos.size, gridColumns),
                                    key = { row -> "dr_${dayGroup.dayKey}_$row" },
                                    contentType = { "photo_row" }
                                ) { row ->
                                    MonthRow(
                                        photos = dayGroup.photos,
                                        row = row,
                                        columns = gridColumns,
                                        tileSize = tileSizeDp,
                                        imageLoader = photoImageLoader,
                                        suppressImageLoad = isProgrammaticJump,
                                        selectionMode = isGallerySelectionMode,
                                        selectedIds = gallerySelectedIds,
                                        onPhotoClick = { photo ->
                                            if (isGallerySelectionMode) {
                                                gallerySelectedIds = if (photo.id in gallerySelectedIds) {
                                                    gallerySelectedIds - photo.id
                                                } else {
                                                    gallerySelectedIds + photo.id
                                                }
                                            } else {
                                                onOpenPhoto(photo)
                                            }
                                        },
                                        onPhotoLongClick = { photo ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            gallerySelectedIds = gallerySelectedIds + photo.id
                                        },
                                        boundsTracker = thumbnailBounds,
                                        viewerTransition = viewerTransition
                                    )
                                }
                            }
                        }
                        }
                    }
                }

                if (monthIndex.isEmpty()) {
                    when {
                        scanProgress.isScanning -> EmptyStateOverlay {
                            AppCircularProgressIndicator(size = 32.dp)
                            Spacer(Modifier.height(16.dp))
                            Text(stringResource(R.string.photos_empty_syncing))
                        }
                        else -> EmptyStateOverlay {
                            Text(
                                text = stringResource(R.string.photos_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.photos_empty_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
            } else {
                val subNavShiftPx = with(LocalDensity.current) { 32.dp.toPx() }
                val subNavEdgeSign = if (subNavBackEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                val subNavMod = if (subNavBackProgress > 0.001f) {
                    val p = subNavBackProgress
                    Modifier.graphicsLayer {
                        val s = 1f - 0.05f * p
                        scaleX = s
                        scaleY = s
                        translationX = subNavEdgeSign * p * subNavShiftPx
                        alpha = (1f - 0.18f * p).coerceIn(0f, 1f)
                    }
                } else {
                    Modifier
                }
                val collectionScrollModifier = streamScrollModifier.then(subNavMod)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationY = pullToRefreshState.distanceFraction * thresholdPx
                        }
                ) {
                when (subTab) {
                    PhotosSubTab.ALBUMS -> {
                        val albumsWithStats by viewModel.albumsWithStats.collectAsStateWithLifecycle()
                        val smartAlbumCounts by viewModel.smartAlbumCounts.collectAsStateWithLifecycle()
                        val geoPhotoCount by viewModel.geoPhotoCount.collectAsStateWithLifecycle()
                        PhotosAlbumsTabContent(
                            albumsWithStats = albumsWithStats,
                            currentFolderId = currentFolderId,
                            smartCounts = smartAlbumCounts,
                            geoPhotoCount = geoPhotoCount,
                            recentlyDeletedCount = recentlyDeletedCount,
                            isSyncing = collectionsSyncing,
                            imageLoader = photoImageLoader,
                            topPadding = streamTopPadding,
                            bottomPadding = contentBottomOffset,
                            listState = albumsListState,
                            smartListState = smartAlbumsListState,
                            scrollModifier = collectionScrollModifier,
                            onOpenSmartAlbum = { type -> viewModel.openDetail(PhotosDetailRoute.SmartAlbum(type)) },
                            onOpenPhotoMap = viewModel::openPhotoMap,
                            onOpenRecentlyDeleted = viewModel::openRecentlyDeleted,
                            onOpenAlbum = { albumId -> viewModel.openDetail(PhotosDetailRoute.UserAlbum(albumId)) },
                            onOpenFolder = viewModel::openFolder,
                            onNavigateUpFolder = { viewModel.navigateUpFolder() },
                            onRequestCreateAlbum = { showCreateAlbumDialog = true },
                            onRenameAlbum = viewModel::renameAlbumOrFolder,
                            onDeleteAlbum = viewModel::deleteAlbumOrFolder
                        )
                    }
                    PhotosSubTab.PEOPLE -> {
                        val verifiedPeople by viewModel.verifiedPeople.collectAsStateWithLifecycle()
                        val unnamedLocalPeople by viewModel.unnamedLocalPeople.collectAsStateWithLifecycle()
                        PhotosPeopleTabContent(
                            people = verifiedPeople,
                            unnamedPeople = unnamedLocalPeople,
                            edgeAiEnabled = edgeAiEnabled,
                            aiStats = aiIndexStats,
                            aiProgress = aiProgress,
                            isSyncing = collectionsSyncing,
                            imageLoader = photoImageLoader,
                            topPadding = streamTopPadding,
                            bottomPadding = contentBottomOffset,
                            listState = peopleListState,
                            scrollModifier = collectionScrollModifier,
                            onOpenAiSetup = { showAiSetupSheet = true },
                            onOpenEdgeAiSettings = onOpenEdgeAiSettings,
                            onOpenPerson = { personId -> viewModel.openDetail(PhotosDetailRoute.Person(personId)) }
                        )
                    }
                    PhotosSubTab.MEMORIES -> {
                        val memoriesWithCover by viewModel.memoriesWithCover.collectAsStateWithLifecycle()
                        PhotosMemoriesTabContent(
                            memories = memoriesWithCover,
                            isSyncing = collectionsSyncing,
                            imageLoader = photoImageLoader,
                            topPadding = streamTopPadding,
                            bottomPadding = contentBottomOffset,
                            listState = memoriesListState,
                            scrollModifier = collectionScrollModifier,
                            onOpenMemory = { memoryId -> viewModel.openDetail(PhotosDetailRoute.Memory(memoryId)) },
                            onPlayMemoryMovie = viewModel::openMemoryWebPlayer
                        )
                    }
                    PhotosSubTab.LIBRARY -> Unit
                }
                }
            }
            }

                val subTabLabels = listOf(
                    stringResource(R.string.photos_subtab_library),
                    stringResource(R.string.photos_subtab_albums),
                    stringResource(R.string.photos_subtab_people),
                    stringResource(R.string.photos_subtab_memories)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(top = contentTopOffset)
                        .clipToBounds()
                ) {
                    PhotosSubTabQuickReturnBar(
                        tabs = subTabLabels,
                        selectedIndex = subTab.ordinal,
                        screenWidthDp = screenWidthDp,
                        isFloatingOverContent = isScrolledPastTop || subTabQuickReturn.offsetPx < -1f,
                        onSelect = { idx -> viewModel.selectSubTab(PhotosSubTab.entries[idx]) },
                        modifier = Modifier
                            .onSizeChanged { size ->
                                if (size.height > 0 && size.height != subTabHeightPx) {
                                    subTabHeightPx = size.height
                                }
                            }
                            .graphicsLayer {
                                translationY = subTabQuickReturn.offsetPx
                                alpha = if (subTabQuickReturn.hiddenFraction >= 0.99f) 0f else 1f
                            }
                    )
                }

                // Floating banners & glass overlays live ABOVE PullToRefreshBox (outside appBackdropSource)
                // so MonthIndexBar and the scroll-to-top FAB refract live scrolling photos underneath them.
                if (subTab == PhotosSubTab.LIBRARY) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .then(if (blurScrollUnder) Modifier.padding(top = topInset) else Modifier)
                        .onSizeChanged { bannerHeightPx = it.height }
                ) {
                    ScanProgressBar(progress = scanProgress)

                    AnimatedVisibility(visible = syncMessage != null && !scanProgress.isScanning) {
                        if (useStyledHeader) {
                            AppGroupedCard(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = if (isOneUi) 20.dp else 12.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = syncMessage ?: "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = syncMessage ?: "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                val animateJumpTo: (Int) -> Unit = { idx ->
                    val token = ++jumpSeq
                    jumpJob?.cancel()
                    stickToTop = idx == 0
                    jumpJob = scope.launch {
                        isProgrammaticJump = true
                        try {
                            listState.animateScrollToItem(idx)
                            oneUiScrollBehavior.oneUi?.let { header ->
                                header.heightOffset = if (idx == 0) 0f else header.heightOffsetLimit
                            }
                            subTabQuickReturn.animateTo(if (idx == 0) 0f else -subTabQuickReturn.heightPx)
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            stickToTop = listState.firstVisibleItemIndex == 0 &&
                                listState.firstVisibleItemScrollOffset == 0
                            throw ce
                        } finally {
                            if (jumpSeq == token) {
                                isProgrammaticJump = false
                            }
                        }
                    }
                }

                if (monthIndex.isNotEmpty()) {
                    // The jump panel takes the full height (its year column scrolls) but only its
                    // own width — `fillMaxSize()` here would make the tap-outside barrier cover the
                    // whole gallery and swallow every thumbnail tap.
                    MonthIndexBar(
                        currentYearMonth = currentMonth,
                        months = monthIndex,
                        onJumpToMonth = { yearMonth ->
                            val idx = if (viewMode == GalleryViewMode.MONTH) {
                                GalleryViewModeSync.listIndexOfMonthView(monthIndex, gridColumns, yearMonth, 0)
                            } else {
                                GalleryViewModeSync.listIndexOfDayView(monthIndex, monthDaysMap, gridColumns, yearMonth, null)
                            }
                            if (idx >= 0) {
                                animateJumpTo(idx)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = contentTopOffset + 12.dp, bottom = contentBottomOffset + 12.dp),
                        // null = the user switched month covers off. Passing null rather than an
                        // empty flow is what stops the card subscribing to the cover query at all,
                        // so a disabled feature costs nothing.
                        coverRowsOf = if (monthCoverEnabled) viewModel::coverRows else null
                    )
                }

                PinchColumnIndicator(
                    columns = gridColumns,
                    visible = isPinching,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = contentTopOffset + subTabHeightDp + 16.dp)
                )

                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToTop && !isGallerySelectionMode,
                    enter = fadeIn(animationSpec = tween(durationMillis = 180)) + scaleIn(
                        initialScale = 0.7f,
                        animationSpec = tween(durationMillis = 200)
                    ),
                    exit = fadeOut(animationSpec = tween(durationMillis = 150)) + scaleOut(
                        targetScale = 0.7f,
                        animationSpec = tween(durationMillis = 150)
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = contentBottomOffset + 24.dp)
                ) {
                    AppFloatingActionButton(
                        onClick = { animateJumpTo(0) },
                        minSize = 44.dp,
                        // Avoid a separate live RuntimeShader blur pass for this small scrolling FAB;
                        // translucent surfaceContainer keeps a clean frosted look at 0 GPU blur cost.
                        useGlass = false,
                        tooltip = stringResource(R.string.photos_action_scroll_to_top),
                        tooltipPreferAbove = true,
                        containerColor = when {
                            isMiuix -> MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f)
                            isOneUi -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
                            else -> MaterialTheme.colorScheme.primaryContainer
                        },
                        contentColor = when {
                            isMiuix -> MiuixTheme.colorScheme.onSurface
                            isOneUi -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    ) {
                        Icon(
                            imageVector = ScrollToTopIcon,
                            contentDescription = stringResource(R.string.photos_action_scroll_to_top)
                        )
                    }
                }

                // Floating multi-select batch action bar for main Library grid
                val loadedSelectedPhotos = remember(gallerySelectedIds, monthPhotos) {
                    if (gallerySelectedIds.isEmpty()) {
                        emptyList()
                    } else {
                        val byId = LinkedHashMap<String, PhotoAssetEntity>()
                        monthPhotos.values.forEach { list ->
                            for (p in list) {
                                if (p.id in gallerySelectedIds) byId[p.id] = p
                            }
                        }
                        gallerySelectedIds.mapNotNull { byId[it] }
                    }
                }
                val allSelectedFav = loadedSelectedPhotos.isNotEmpty() && loadedSelectedPhotos.all { it.isFavorite }
                AnimatedVisibility(
                    visible = isGallerySelectionMode,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .padding(bottom = contentBottomOffset)
                ) {
                    PhotosBatchActionBar(
                        selectedCount = gallerySelectedIds.size,
                        allFavorited = allSelectedFav,
                        enabled = !isMutating && batchProgressMessage == null,
                        onShare = {
                            val ids = gallerySelectedIds.toList()
                            scope.launch {
                                val resolved = viewModel.getPhotosByIds(ids)
                                if (resolved.isNotEmpty()) {
                                    viewModel.batchSharePhotos(context, resolved)
                                }
                            }
                        },
                        onDownload = {
                            val ids = gallerySelectedIds.toList()
                            gallerySelectedIds = emptySet()
                            scope.launch {
                                val resolved = viewModel.getPhotosByIds(ids)
                                if (resolved.isNotEmpty()) {
                                    viewModel.batchDownloadPhotos(context, resolved)
                                }
                            }
                        },
                        onAddToAlbum = {
                            val ids = gallerySelectedIds.toList()
                            gallerySelectedIds = emptySet()
                            viewModel.openAlbumPickerForPhotos(ids)
                        },
                        onToggleFavorite = {
                            val ids = gallerySelectedIds.toList()
                            val targetFav = !allSelectedFav
                            gallerySelectedIds = emptySet()
                            scope.launch {
                                val resolved = viewModel.getPhotosByIds(ids)
                                if (resolved.isNotEmpty()) {
                                    viewModel.batchSetFavorite(resolved, targetFav)
                                }
                            }
                        },
                        onDelete = {
                            galleryTrashConfirmIds = gallerySelectedIds.toList()
                        }
                    )
                }
                } // end if (subTab == PhotosSubTab.LIBRARY) banner & overlay scope

                batchProgressMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.92f),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = contentTopOffset + subTabHeightDp + 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            AppCircularProgressIndicator(
                                size = 14.dp,
                                color = MaterialTheme.colorScheme.inverseOnSurface
                            )
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.inverseOnSurface
                            )
                        }
                    }
                }
            }
        }
        }

        if (searchOpen) {
            val searchSuggestions by viewModel.searchSuggestions.collectAsStateWithLifecycle()
            val smartAlbumCounts by viewModel.smartAlbumCounts.collectAsStateWithLifecycle()
            PhotosSearchOverlay(
                query = searchQuery,
                mediaFilter = searchMediaFilter,
                suggestions = searchSuggestions,
                smartCounts = smartAlbumCounts,
                results = searchResults,
                searchMatchOrigins = searchMatchOrigins,
                isAiWarming = searchAiWarming,
                recentQueries = recentSearchQueries,
                isLoading = searchLoading,
                isLoadingMore = searchLoadingMore,
                hasMore = searchHasMore,
                isChildOverlayOpen = isViewerOpen || detailRoute != null || mapOpen || recentlyDeletedState.isOpen || showWebMemoryTarget != null,
                imageLoader = photoImageLoader,
                thumbnailBounds = thumbnailBounds,
                rootCoords = effectiveRootCoords,
                contentPadding = contentPadding,
                onQueryChange = viewModel::setSearchQuery,
                onSubmitQuery = viewModel::submitSearchQuery,
                onFilterChange = viewModel::setSearchMediaFilter,
                onClearRecentQueries = viewModel::clearRecentSearchQueries,
                onLoadMore = viewModel::loadMoreSearchResults,
                onClose = viewModel::closeSearch,
                onOpenPhoto = { photo, list ->
                    viewerTransition.prepareOpen(
                        photoId = photo.id,
                        anchorRect = thumbnailBounds.boundsIn(photo.id, effectiveRootCoords)
                    )
                    viewModel.openViewerFromList(photo, list)
                },
                onOpenAlbum = { albumId -> viewModel.openDetail(PhotosDetailRoute.UserAlbum(albumId)) },
                onOpenPerson = { personId -> viewModel.openDetail(PhotosDetailRoute.Person(personId)) },
                onOpenMemory = { memoryId -> viewModel.openDetail(PhotosDetailRoute.Memory(memoryId)) },
                onPlayMemoryWeb = viewModel::openMemoryWebPlayer
            )
        }

        detailRoute?.let { route ->
            val albumsWithStats by viewModel.albumsWithStats.collectAsStateWithLifecycle()
            val verifiedPeople by viewModel.verifiedPeople.collectAsStateWithLifecycle()
            val unnamedLocalPeople by viewModel.unnamedLocalPeople.collectAsStateWithLifecycle()
            val memoriesWithCover by viewModel.memoriesWithCover.collectAsStateWithLifecycle()
            val personReferences by viewModel.personReferences.collectAsStateWithLifecycle()
            val personReviewCandidates by viewModel.personReviewCandidates.collectAsStateWithLifecycle()
            PhotosCollectionDetailScreen(
                route = route,
                photos = detailPhotos,
                albumsWithStats = albumsWithStats,
                people = verifiedPeople,
                unnamedPeople = unnamedLocalPeople,
                memories = memoriesWithCover,
                isRefreshing = detailRefreshing,
                hasMore = detailHasMore,
                isMutating = isMutating,
                isViewerOpen = isViewerOpen || mapOpen || showWebMemoryTarget != null,
                pickerLibraryPhotos = pickerLibraryPhotos,
                imageLoader = photoImageLoader,
                thumbnailBounds = thumbnailBounds,
                rootCoords = effectiveRootCoords,
                contentPadding = contentPadding,
                onBack = viewModel::closeDetail,
                onRefresh = viewModel::refreshActiveDetail,
                onLoadMore = viewModel::loadMoreAlbumPhotos,
                onOpenPhoto = { photo, list ->
                    viewerTransition.prepareOpen(
                        photoId = photo.id,
                        anchorRect = thumbnailBounds.boundsIn(photo.id, effectiveRootCoords)
                    )
                    viewModel.openViewerFromList(photo, list)
                },
                onLoadPickerPhotos = viewModel::loadRecentPhotosForPicker,
                onAddPhotosToAlbum = viewModel::addPhotosToAlbum,
                onRemovePhotosFromAlbum = viewModel::removePhotosFromAlbum,
                onBatchShare = { selected -> viewModel.batchSharePhotos(context, selected) },
                onBatchDownload = { selected -> viewModel.batchDownloadPhotos(context, selected) },
                onBatchAddToAlbum = viewModel::openAlbumPickerForPhotos,
                onBatchSetFavorite = viewModel::batchSetFavorite,
                onBatchTrash = viewModel::trashPhotos,
                onPlayMemoryWeb = viewModel::openMemoryWebPlayer,
                onRenamePerson = viewModel::renamePerson,
                onMergePersons = viewModel::mergePersonsLocally,
                onRejectAssetsFromPerson = viewModel::rejectAssetsFromPerson,
                onReassignAssetsToPerson = viewModel::reassignAssetsToPerson,
                onDismissUnnamedPerson = viewModel::dismissUnnamedPerson,
                personReferences = personReferences,
                onLoadPersonReferences = viewModel::loadPersonReferences,
                onAddPersonReferenceAssets = viewModel::addPersonReferenceAssets,
                onRemovePersonReferenceFace = viewModel::removePersonReferenceFace,
                onRestorePersonCloudSeed = viewModel::restorePersonCloudSeed,
                onReconcilePersonByReferences = viewModel::reconcilePersonByReferences,
                personReviewCandidates = personReviewCandidates,
                onLoadPersonReviewCandidates = viewModel::loadPersonReviewCandidates,
                onConfirmReviewCandidate = viewModel::confirmPersonReviewCandidate,
                onRejectReviewCandidate = viewModel::rejectPersonReviewCandidate,
                onSkipReviewCandidate = viewModel::skipPersonReviewCandidate,
                onSetPersonCover = viewModel::setPersonCoverFromAsset,
                onResetPersonCover = viewModel::resetPersonCoverToDefault
            )
        }

        // Render PhotoMapOverlay above Search & CollectionDetail when opened normally (from Albums).
        // When opened from PhotoInfoCard over an active viewer (mapOpenedFromViewer == true),
        // AppShell renders it above PhotoViewerScreen so back returns seamlessly to the viewer.
        val mapOpenedFromViewer by viewModel.mapOpenedFromViewer.collectAsStateWithLifecycle()
        if (mapOpen && !mapOpenedFromViewer) {
            val geoPhotos by viewModel.geoPhotos.collectAsStateWithLifecycle()
            val mapFocusTarget by viewModel.mapFocusTarget.collectAsStateWithLifecycle()
            val mapTileProvider by settings.mapTileProvider.collectAsStateWithLifecycle()
            app.acloudroid.qwq.feature.photos.ui.map.PhotosMapOverlay(
                geoPhotos = geoPhotos,
                isChildOverlayOpen = isViewerOpen || showWebMemoryTarget != null,
                imageLoader = photoImageLoader,
                thumbnailBounds = thumbnailBounds,
                rootCoords = effectiveRootCoords,
                bottomInset = contentPadding.calculateBottomPadding(),
                providerPreference = mapTileProvider,
                isChinaMainlandAccount = container.sessionManager.isChinaMainland(),
                onSelectProvider = settings::setMapTileProvider,
                focusLatitude = mapFocusTarget?.latitude,
                focusLongitude = mapFocusTarget?.longitude,
                focusZoom = mapFocusTarget?.zoom ?: 15.0,
                focusRequestId = mapFocusTarget?.requestId ?: 0L,
                onResolvePhotosByIds = viewModel::getPhotosByIds,
                onOpenPhoto = { photo, list ->
                    viewerTransition.prepareOpen(
                        photoId = photo.id,
                        anchorRect = thumbnailBounds.boundsIn(photo.id, effectiveRootCoords)
                    )
                    viewModel.openViewerFromList(photo, list)
                },
                onClose = viewModel::closePhotoMap
            )
        }

        if (showAiSetupSheet) {
            app.acloudroid.qwq.ui.settings.AiModelManagerSheet(
                coordinator = container.aiPhotoCoordinator,
                settings = settings,
                onDismiss = { showAiSetupSheet = false }
            )
        }

        if (recentlyDeletedState.isOpen) {
            PhotosRecentlyDeletedOverlay(
                state = recentlyDeletedState,
                isChildOverlayOpen = isViewerOpen || mapOpen || showWebMemoryTarget != null,
                imageLoader = photoImageLoader,
                thumbnailBounds = thumbnailBounds,
                rootCoords = effectiveRootCoords,
                contentPadding = contentPadding,
                onClose = viewModel::closeRecentlyDeleted,
                onRefresh = viewModel::refreshRecentlyDeleted,
                onLoadMore = viewModel::loadMoreRecentlyDeleted,
                onOpenPhoto = { photo, list ->
                    viewerTransition.prepareOpen(
                        photoId = photo.id,
                        anchorRect = thumbnailBounds.boundsIn(photo.id, effectiveRootCoords)
                    )
                    viewModel.openViewerFromList(photo, list, isRecentlyDeletedMode = true)
                },
                onToggleSelect = viewModel::toggleRecentlyDeletedSelection,
                onSelectAll = viewModel::selectAllRecentlyDeleted,
                onClearSelection = viewModel::clearRecentlyDeletedSelection,
                onRecoverItems = viewModel::recoverRecentlyDeletedPhotos,
                onExpungeItems = viewModel::expungeRecentlyDeletedPhotos,
                onDismissError = viewModel::dismissRecentlyDeletedError
            )
        }

        if (galleryTrashConfirmIds.isNotEmpty()) {
            val targets = galleryTrashConfirmIds
            AppAlertDialog(
                onDismissRequest = { galleryTrashConfirmIds = emptyList() },
                title = stringResource(R.string.photos_delete_confirm_title),
                summary = stringResource(R.string.photos_delete_confirm_message, targets.size),
                confirmText = stringResource(R.string.photos_action_delete),
                isDestructive = true,
                onConfirm = {
                    galleryTrashConfirmIds = emptyList()
                    gallerySelectedIds = emptySet()
                    viewModel.trashPhotos(targets)
                },
                dismissText = stringResource(R.string.photos_action_cancel),
                onDismiss = { galleryTrashConfirmIds = emptyList() }
            )
        }

        if (showCreateAlbumDialog) {
            CreateAlbumDialog(
                onDismiss = { showCreateAlbumDialog = false },
                onCreate = { name, isFolder ->
                    showCreateAlbumDialog = false
                    viewModel.createAlbumOrFolder(name, isFolder)
                }
            )
        }
    }
}

/**
 * Quick-return sub-tab bar placed at the top of the active Photos content viewport.
 * Scrolls upward with initial content and slides back down cleanly on light upward scroll.
 */
@Composable
private fun PhotosSubTabQuickReturnBar(
    tabs: List<String>,
    selectedIndex: Int,
    screenWidthDp: Int,
    isFloatingOverContent: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val style = LocalUiStyle.current
    val horizontalPad = if (style == UiStyle.ONE_UI) 20.dp else 14.dp
    val maxWidthModifier = Modifier
        .widthIn(max = if (screenWidthDp >= 600) 560.dp else Dp.Unspecified)
        .fillMaxWidth()

    when (style) {
        UiStyle.MATERIAL1 -> {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
                modifier = modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    app.acloudroid.qwq.ui.design.Material1SegmentedTabs(
                        tabs = tabs,
                        selectedIndex = selectedIndex,
                        onSelect = onSelect,
                        modifier = maxWidthModifier,
                        height = 42.dp,
                        onColoredBar = false
                    )
                }
            }
        }

        UiStyle.MATERIAL -> {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = if (isFloatingOverContent) 3.dp else 0.dp,
                shadowElevation = if (isFloatingOverContent) 3.dp else 0.dp,
                modifier = modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPad, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        AppSegmentedTabs(
                            tabs = tabs,
                            selectedIndex = selectedIndex,
                            onSelect = onSelect,
                            modifier = maxWidthModifier,
                            height = 44.dp,
                            compact = true
                        )
                    }
                    if (isFloatingOverContent) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                    }
                }
            }
        }

        UiStyle.ONE_UI, UiStyle.MIUIX -> {
            val pillShape = if (style == UiStyle.ONE_UI) CircleShape else RoundedCornerShape(8.dp)
            val elevation = if (isFloatingOverContent) 6.dp else 0.dp
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                AppSegmentedTabs(
                    tabs = tabs,
                    selectedIndex = selectedIndex,
                    onSelect = onSelect,
                    modifier = maxWidthModifier.then(
                        if (elevation > 0.dp) Modifier.shadow(elevation, shape = pillShape) else Modifier
                    ),
                    height = 42.dp,
                    compact = true
                )
            }
        }
    }
}

/**
 * Capsule switcher for Day vs Month view.
 */
@Composable
private fun ViewModeToggleCapsule(
    currentMode: GalleryViewMode,
    onModeSelected: (GalleryViewMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val style = LocalUiStyle.current
    if (style == UiStyle.MATERIAL1) {
        val labels = GalleryViewMode.entries.map { stringResource(it.labelRes) }
        app.acloudroid.qwq.ui.design.Material1SegmentedTabs(
            tabs = labels,
            selectedIndex = GalleryViewMode.entries.indexOf(currentMode).coerceAtLeast(0),
            onSelect = { idx -> GalleryViewMode.entries.getOrNull(idx)?.let(onModeSelected) },
            height = 36.dp,
            onColoredBar = true,
            modifier = modifier.width(86.dp)
        )
        return
    }
    if (style == UiStyle.MIUIX || style == UiStyle.ONE_UI) {
        val labels = GalleryViewMode.entries.map { stringResource(it.labelRes) }
        val isOneUi = style == UiStyle.ONE_UI
        AppSegmentedTabs(
            tabs = labels,
            selectedIndex = GalleryViewMode.entries.indexOf(currentMode).coerceAtLeast(0),
            onSelect = { idx -> GalleryViewMode.entries.getOrNull(idx)?.let(onModeSelected) },
            height = if (isOneUi) 32.dp else 36.dp,
            compact = true,
            modifier = modifier.width(if (isOneUi) 82.dp else 92.dp)
        )
        return
    }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        modifier = modifier.height(34.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(3.dp)
        ) {
            GalleryViewMode.entries.forEach { mode ->
                val selected = currentMode == mode
                val targetBg = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent
                val targetText = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant

                val bg by animateColorAsState(targetBg, label = "toggleBg")
                val textColor by animateColorAsState(targetText, label = "toggleText")

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(bg)
                        .clickable { onModeSelected(mode) }
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(mode.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = textColor
                    )
                }
            }
        }
    }
}

@Composable
fun DayHeader(
    label: String,
    itemCount: Int,
    modifier: Modifier = Modifier
) {
    val isMaterial1 = LocalUiStyle.current == UiStyle.MATERIAL1
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                if (isMaterial1) MaterialTheme.colorScheme.background
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isMaterial1) FontWeight.Medium else FontWeight.Bold,
                color = if (isMaterial1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.photos_count_suffix, itemCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (isMaterial1) {
            androidx.compose.material3.HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }
    }
}

private val PhotoCellShape = RoundedCornerShape(8.dp)
private val PhotoCellShapeMaterial1 = androidx.compose.ui.graphics.RectangleShape

private fun rowsFor(itemCount: Int, columns: Int): Int = GalleryViewModeSync.rowsFor(itemCount, columns)

@Composable
private fun MonthRow(
    photos: List<PhotoAssetEntity>,
    row: Int,
    columns: Int,
    tileSize: androidx.compose.ui.unit.Dp,
    imageLoader: ImageLoader,
    suppressImageLoad: Boolean = false,
    selectionMode: Boolean = false,
    selectedIds: Set<String> = emptySet(),
    onPhotoClick: (PhotoAssetEntity) -> Unit,
    onPhotoLongClick: ((PhotoAssetEntity) -> Unit)? = null,
    boundsTracker: ThumbnailBoundsTracker? = null,
    viewerTransition: ViewerTransitionState? = null
) {
    val start = row * columns
    val end = (start + columns).coerceAtMost(photos.size)

    if (start >= photos.size) {
        Spacer(modifier = Modifier.height(tileSize))
        return
    }

    val isMaterial1 = LocalUiStyle.current == UiStyle.MATERIAL1
    val cellShape = if (isMaterial1) PhotoCellShapeMaterial1 else PhotoCellShape
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (isMaterial1) 1.dp else 1.5.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isMaterial1) 2.dp else 3.dp)
    ) {
        for (i in start until end) {
            val photo = photos[i]
            Box(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        // Combine draw-time active-cell hiding and rounded clip into one layer node.
                        alpha = if (viewerTransition?.activePhotoId == photo.id) 0f else 1f
                        shape = cellShape
                        clip = true
                    }
            ) {
                PhotoGridItem(
                    photo = photo,
                    onClick = { onPhotoClick(photo) },
                    modifier = Modifier.fillMaxWidth(),
                    imageLoader = imageLoader,
                    suppressImageLoad = suppressImageLoad,
                    selectionMode = selectionMode,
                    isSelected = photo.id in selectedIds,
                    onLongClick = onPhotoLongClick?.let { cb -> { cb(photo) } },
                    onBoundsChanged = { coords -> boundsTracker?.update(photo.id, coords) }
                )
            }
        }
        repeat(columns - (end - start)) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun PhotosBatchActionBar(
    selectedCount: Int,
    allFavorited: Boolean,
    enabled: Boolean,
    onShare: () -> Unit,
    onDownload: () -> Unit,
    onAddToAlbum: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
    onRemoveFromAlbum: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiStyle = LocalUiStyle.current
    val containerColor = when (uiStyle) {
        UiStyle.MIUIX -> MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f)
        UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f)
        UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surfaceContainer
        UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val shape = when (uiStyle) {
        UiStyle.MATERIAL1 -> RoundedCornerShape(4.dp)
        UiStyle.ONE_UI -> RoundedCornerShape(26.dp)
        else -> RoundedCornerShape(28.dp)
    }
    Surface(
        shape = shape,
        color = containerColor,
        tonalElevation = 6.dp,
        shadowElevation = 10.dp,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            val canAct = enabled && selectedCount > 0
            AppIconButton(
                onClick = onShare,
                enabled = canAct,
                tooltip = stringResource(R.string.photos_batch_action_share),
                tooltipPreferAbove = true
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = stringResource(R.string.photos_batch_action_share)
                )
            }
            AppIconButton(
                onClick = onDownload,
                enabled = canAct,
                tooltip = stringResource(R.string.photos_batch_action_download),
                tooltipPreferAbove = true
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = stringResource(R.string.photos_batch_action_download)
                )
            }
            AppIconButton(
                onClick = onAddToAlbum,
                enabled = canAct,
                tooltip = stringResource(R.string.photos_batch_action_add_album),
                tooltipPreferAbove = true
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                    contentDescription = stringResource(R.string.photos_batch_action_add_album)
                )
            }
            AppIconButton(
                onClick = onToggleFavorite,
                enabled = canAct,
                tooltip = stringResource(
                    if (allFavorited) R.string.photos_action_unfavorite else R.string.photos_action_favorite
                ),
                tooltipPreferAbove = true
            ) {
                Icon(
                    imageVector = if (allFavorited) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = stringResource(
                        if (allFavorited) R.string.photos_action_unfavorite else R.string.photos_action_favorite
                    ),
                    tint = if (allFavorited) Color(0xFFFF3B5C) else MaterialTheme.colorScheme.onSurface
                )
            }
            if (onRemoveFromAlbum != null) {
                AppIconButton(
                    onClick = onRemoveFromAlbum,
                    enabled = canAct,
                    tooltip = stringResource(R.string.photos_action_remove_selected),
                    tooltipPreferAbove = true
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOff,
                        contentDescription = stringResource(R.string.photos_action_remove_selected)
                    )
                }
            }
            AppIconButton(
                onClick = onDelete,
                enabled = canAct,
                tooltip = stringResource(R.string.photos_action_delete),
                tooltipPreferAbove = true
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = stringResource(R.string.photos_action_delete),
                    tint = if (canAct) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                )
            }
        }
    }
}

private fun monthKeyAt(state: LazyListState, monthKeys: List<Int>): Int? {
    if (monthKeys.isEmpty()) return null

    val layout = state.layoutInfo
    if (layout.visibleItemsInfo.isEmpty()) return monthKeys.firstOrNull()

    // Find the first item visible below `contentPadding.top` (offset >= 0), ignoring items
    // already scrolled behind the blurred TopBar / Banner (`offset < 0`).
    val contentStart = 0
    val contentEnd = (layout.viewportEndOffset - layout.afterContentPadding).coerceAtLeast(contentStart)
    val firstVisible = layout.visibleItemsInfo.firstOrNull { info ->
        val top = maxOf(info.offset, contentStart)
        val bottom = minOf(info.offset + info.size, contentEnd)
        bottom - top >= 24
    } ?: return monthKeys.firstOrNull()

    val key = firstVisible.key.toString()
    val raw = when {
        key.startsWith("h_") -> key.removePrefix("h_")
        key.startsWith("r_") -> key.removePrefix("r_").substringBefore('_')
        key.startsWith("dh_") -> key.removePrefix("dh_").substring(0, 6)
        key.startsWith("dr_") -> key.removePrefix("dr_").substring(0, 6)
        else -> return monthKeys.firstOrNull()
    }
    return raw.toIntOrNull() ?: monthKeys.firstOrNull()
}

@Composable
private fun EmptyStateOverlay(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(32.dp)
        ) {
            content()
        }
    }
}

private var _scrollToTopIcon: ImageVector? = null

private val ScrollToTopIcon: ImageVector
    get() {
        if (_scrollToTopIcon != null) return _scrollToTopIcon!!
        _scrollToTopIcon = ImageVector.Builder(
            name = "ScrollToTop",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Horizontal bar on top
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 3.2f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(6.5f, 7.5f)
                lineTo(17.5f, 7.5f)
            }
            // Upward chevron without stem
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7.5f, 15f)
                lineTo(12f, 10.5f)
                lineTo(16.5f, 15f)
            }
        }.build()
        return _scrollToTopIcon!!
    }

@Composable
private fun PinchColumnIndicator(
    columns: Int,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(120)) + scaleIn(initialScale = 0.85f),
        exit = fadeOut(animationSpec = tween(150)) + scaleOut(targetScale = 0.85f),
        modifier = modifier
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.95f),
            tonalElevation = 6.dp,
            shadowElevation = 4.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.GridView,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.photos_grid_columns_count, columns),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

@Composable
private fun AccountAvatarContent(
    accountDetails: app.acloudroid.qwq.ui.auth.UserAccountDetails,
    avatarVersion: Long = 0L,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageRequest = remember(accountDetails.photoUrl, avatarVersion) {
        val raw = accountDetails.photoUrl.trim()
        if (raw.isNotBlank()) {
            val isLocalFile = raw.startsWith("/")
            val builder = coil.request.ImageRequest.Builder(context)
                .data(if (isLocalFile) java.io.File(raw) else raw)
                .memoryCacheKey("account_avatar_${raw}_$avatarVersion")
                .crossfade(true)
            if (isLocalFile) {
                builder.diskCachePolicy(coil.request.CachePolicy.DISABLED)
            } else {
                builder.addHeader(
                    "User-Agent",
                    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
                )
            }
            builder.build()
        } else null
    }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.size(28.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            // Keep initials underneath so there is never an empty circle while loading or on fetch miss.
            Text(
                text = accountDetails.getInitials(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            if (imageRequest != null) {
                coil.compose.AsyncImage(
                    model = imageRequest,
                    contentDescription = stringResource(R.string.photos_action_account),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            }
        }
    }
}

@Composable
private fun PhotosTopBarActions(
    subTab: PhotosSubTab,
    viewMode: GalleryViewMode,
    onViewModeSelected: (GalleryViewMode) -> Unit,
    onCreateAlbum: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenAccountInfo: () -> Unit,
    showAccountAvatar: Boolean,
    accountDetails: app.acloudroid.qwq.ui.auth.UserAccountDetails,
    avatarVersion: Long,
    actionTint: Color
) {
    if (subTab == PhotosSubTab.LIBRARY) {
        ViewModeToggleCapsule(
            currentMode = viewMode,
            onModeSelected = onViewModeSelected
        )
        Spacer(Modifier.width(4.dp))
    } else if (subTab == PhotosSubTab.ALBUMS) {
        AppIconButton(
            onClick = onCreateAlbum,
            tooltip = stringResource(R.string.photos_action_new_album)
        ) {
            Icon(
                imageVector = AppIcons.add(),
                contentDescription = stringResource(R.string.photos_action_new_album),
                tint = actionTint
            )
        }
    }
    AppIconButton(
        onClick = onOpenSearch,
        tooltip = stringResource(R.string.photos_action_search)
    ) {
        Icon(
            imageVector = AppIcons.search(),
            contentDescription = stringResource(R.string.photos_action_search),
            tint = actionTint
        )
    }
    AppIconButton(
        onClick = onOpenAccountInfo,
        tooltip = stringResource(R.string.photos_action_account)
    ) {
        if (showAccountAvatar) {
            AccountAvatarContent(
                accountDetails = accountDetails,
                avatarVersion = avatarVersion
            )
        } else {
            Icon(
                imageVector = AppIcons.account(),
                contentDescription = stringResource(R.string.photos_action_account),
                tint = actionTint
            )
        }
    }
}

private const val PHOTOS_UI_HINTS_PREFS = "photos_ui_hints"
private const val KEY_MEMORY_TAP_TOOLTIP_DISMISSED = "memory_tap_tooltip_dismissed"
private const val KEY_MEMORY_TAP_TOOLTIP_SHOWN_COUNT = "memory_tap_tooltip_shown_count"


